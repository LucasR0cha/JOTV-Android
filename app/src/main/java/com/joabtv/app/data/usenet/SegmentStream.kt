package com.joabtv.app.data.usenet

import java.io.Closeable
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Leitura com posição. Devolve quantos bytes copiou, ou -1 no fim. Bloqueia, chamar fora da thread principal. */
interface ByteSource {
    val size: Long
    fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int
}

/**
 * Cache dos artigos já decodificados, com teto em bytes (o mais antigo sai primeiro), e a busca em paralelo pelo
 * pool. Pedidos repetidos do mesmo artigo esperam a mesma busca.
 */
class SegmentCache(
    private val pool: NntpPool,
    val maxBytes: Long = 64L * 1024 * 1024,
    threads: Int = pool.totalConnections,
) : Closeable {
    private class Fetch(val task: FutureTask<YEncPart>, var readers: Int = 0)

    private val lock = Any()
    private val lru = LinkedHashMap<String, YEncPart>(64, 0.75f, true)
    private var used = 0L
    private val inflight = HashMap<String, Fetch>()
    private val parts = AtomicLong()
    private val workers = threads.coerceIn(1, 64)
    private val executor = ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "usenet-segment").apply { isDaemon = true }
    }

    /**
     * Vagas de parte pedidas por todos os arquivos desta abertura. O tamanho quem diz é o artigo, então milhares de volumes
     * com tamanho falso acabariam com a memória. O NZB inteiro nunca passa de MAX_SEGMENTS partes de verdade.
     */
    internal fun reserve(count: Long): Boolean = parts.addAndGet(count) <= 2L * NzbParser.MAX_SEGMENTS

    private fun put(id: String, p: YEncPart) {
        if (lru.put(id, p) == null) used += p.data.size
        val it = lru.entries.iterator()
        while (used > maxBytes && it.hasNext()) {
            val e = it.next()
            if (e.key == id) continue
            used -= e.value.data.size
            it.remove()
        }
    }

    /** Só é chamado com [lock] retido para que a busca e seus leitores sejam registrados juntos. */
    private fun submit(id: String): Fetch {
        inflight[id]?.let { return it }
        val task = FutureTask {
            try {
                // O pool confere o artigo ainda dentro da volta dos provedores, para o estragado num vir do de reserva.
                pool.part(id).also { part ->
                    synchronized(lock) { if (!executor.isShutdown) put(id, part) }
                }
            } finally {
                synchronized(lock) { inflight.remove(id) }
            }
        }
        val fetch = Fetch(task)
        inflight[id] = fetch
        try {
            executor.execute(task)
        } catch (e: RejectedExecutionException) {
            inflight.remove(id)
            throw UsenetException("Leitor da Usenet já foi fechado")
        }
        return fetch
    }

    /** Artigo decodificado. Espera a busca quando ele ainda não está no cache. */
    fun get(id: String): YEncPart {
        val fetch = synchronized(lock) {
            lru[id]?.let { return it }
            submit(id).also { it.readers++ }
        }
        try {
            return fetch.task.get()
        } catch (e: CancellationException) {
            throw UsenetException("Leitor da Usenet já foi fechado", e)
        } catch (e: ExecutionException) {
            throw (e.cause as? IOException) ?: UsenetException("Falha ao ler o artigo", e.cause)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Leitura cancelada")
        } finally {
            synchronized(lock) { fetch.readers-- }
        }
    }

    fun prefetch(ids: Collection<String>) {
        synchronized(lock) {
            ids.forEach { if (lru[it] == null) submit(it) }
        }
    }

    /** Descarta apenas antecipações antigas que continuam na fila e não têm leitores. */
    fun cancelExcept(keep: Set<String>) {
        synchronized(lock) {
            val it = inflight.entries.iterator()
            while (it.hasNext()) {
                val (id, fetch) = it.next()
                if (id !in keep && fetch.readers == 0 && executor.remove(fetch.task)) {
                    fetch.task.cancel(false)
                    it.remove()
                }
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            executor.shutdownNow()
            inflight.values.forEach { it.task.cancel(false) }
            inflight.clear()
            lru.clear()
            used = 0
        }
    }
}

/**
 * Um arquivo do NZB visto como bytes decodificados. O tamanho de cada parte sai do =ypart do primeiro artigo,
 * as partes têm o mesmo tamanho e a última é menor.
 */
class SegmentedFile private constructor(
    private val cache: SegmentCache,
    val name: String,
    private val ids: Array<String?>,
    private val partSize: Long,
    override val size: Long,
    readAhead: Int,
    /** Começo do arquivo (até 16 KB). Serve a assinatura e os cabeçalhos do RAR sem segurar o artigo inteiro no cache. */
    val head: ByteArray,
    /** Nome do cabeçalho do yEnc, que costuma ser o verdadeiro mesmo quando o assunto do NZB veio embaralhado. */
    val yname: String = "",
) : ByteSource {
    @Volatile private var lastIndex = -1
    // A janela adiantada cabe em metade do cache, senão o que acabou de chegar expulsa o que ainda vai ser lido.
    private val readAhead = minOf(readAhead.toLong(), cache.maxBytes / 2 / partSize).toInt().coerceAtLeast(1)

    override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
        if (pos >= size) return -1
        if (len == 0) return 0
        if (pos < head.size) {
            val n = minOf(len, head.size - pos.toInt())
            System.arraycopy(head, pos.toInt(), buf, off, n)
            return n
        }
        val idx = (pos / partSize).toInt()
        val inPart = (pos - idx * partSize).toInt()
        val window = (idx..minOf(idx + readAhead, ids.size - 1)).mapNotNull { ids[it] }
        if (lastIndex >= 0 && idx != lastIndex && idx != lastIndex + 1) cache.cancelExcept(window.toSet())
        lastIndex = idx
        cache.prefetch(window.drop(1))
        val id = ids[idx] ?: throw UsenetException("Parte ${idx + 1} de $name falta no NZB")
        val p = cache.get(id)
        // ponytail, só serve para partes de mesmo tamanho (o normal). Parte irregular pede um índice de begin por artigo.
        if (p.begin != idx * partSize) throw UsenetException("Partes de $name com tamanhos diferentes")
        if (inPart >= p.data.size) throw UsenetException("Parte ${idx + 1} de $name menor que o esperado")
        val n = minOf(len, p.data.size - inPart)
        System.arraycopy(p.data, inPart, buf, off, n)
        return n
    }

    companion object {
        /** Abre lendo o primeiro artigo, que diz o tamanho do arquivo e das partes. */
        fun open(cache: SegmentCache, file: NzbFile, readAhead: Int = 8): SegmentedFile {
            val first = file.segments.firstOrNull() ?: throw UsenetException("Arquivo sem partes no NZB")
            val p = cache.get(first.messageId)
            if (p.data.isEmpty()) throw UsenetException("Primeira parte de ${file.name} vazia")
            val partSize = p.data.size.toLong()
            val countL = (p.totalSize + partSize - 1) / partSize
            // Tamanho perto do teto do Long estoura a conta e sai negativo, por isso a faixa e não só o máximo.
            if (p.totalSize <= 0 || countL !in 1..NzbParser.MAX_SEGMENTS || !cache.reserve(countL)) throw UsenetException("Tamanho de ${file.name} fora do normal")
            val count = countL.toInt()
            val ids = arrayOfNulls<String>(count)
            file.segments.forEach { s -> if (s.number in 1..count) ids[s.number - 1] = s.messageId }
            val head = if (p.begin == 0L) p.data.copyOf(minOf(HEAD_BYTES, p.data.size)) else ByteArray(0)
            return SegmentedFile(cache, file.name, ids, partSize, p.totalSize, readAhead, head, p.name.take(300))
        }

        const val HEAD_BYTES = 16 * 1024
    }
}

/** Lê tudo de [pos] até [len] bytes ou o fim. */
internal fun ByteSource.readFully(pos: Long, len: Int): ByteArray {
    val n = minOf(len.toLong(), (size - pos).coerceAtLeast(0)).toInt()
    val out = ByteArray(n)
    var o = 0
    while (o < n) {
        val r = read(pos + o, out, o, n - o)
        if (r <= 0) break
        o += r
    }
    return if (o == n) out else out.copyOf(o)
}
