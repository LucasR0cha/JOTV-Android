package com.joabtv.app.data.usenet

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import java.io.Closeable
import java.io.InputStream

/**
 * Vídeo pronto para tocar. [source] já aponta para os bytes do vídeo, solto ou de dentro do RAR. O Uri do
 * MediaItem fica a critério do player (por exemplo usenet://play/nome), o DataSource devolve o que vier no DataSpec.
 */
class UsenetMedia(val name: String, val source: ByteSource) {
    val size: Long get() = source.size
}

/**
 * Motor de Usenet. Um por reprodução (ou por configuração), fechado quando o player sai.
 * [open] bloqueia lendo o NZB e os primeiros artigos, então roda fora da thread principal.
 */
class UsenetEngine(
    servers: List<UsenetServer>,
    cacheBytes: Long = cacheBytesFor(Runtime.getRuntime().maxMemory()),
    private val readAhead: Int = 8,
    timeoutMs: Int = 20_000,
) : Closeable {
    private val pool = NntpPool(servers, timeoutMs)
    private val cache = SegmentCache(pool, cacheBytes)

    /** Bytes por segundo vindos dos provedores, para o player mostrar a velocidade. */
    fun bytesPerSecond(): Long = pool.speed.bytesPerSecond()

    fun open(nzb: InputStream): UsenetMedia = open(NzbParser.parse(nzb))

    fun open(files: List<NzbFile>): UsenetMedia = try {
        NzbParser.pickByName(files)?.let(::openPick) ?: openObfuscated(files)
    } catch (e: RuntimeException) {
        // Cabeçalho corrompido não pode escapar como erro de programa.
        throw UsenetException("Lançamento com formato inválido", e)
    }

    private fun openPick(pick: NzbPick): UsenetMedia = when (pick) {
        is NzbPick.Direct -> SegmentedFile.open(cache, pick.file, readAhead).let { UsenetMedia(pick.file.name, it) }
        is NzbPick.Rar -> openRar(openAll(pick.volumes))
    }

    private fun openRar(volumes: List<SegmentedFile>): UsenetMedia {
        val inner = RarReader.open(volumes)
        // Dentro do RAR o nome também pode vir sem extensão. O começo do vídeo diz qual é.
        val name = if (NzbParser.isVideo(inner.name)) inner.name else Sniff.named(inner.name, inner.readFully(0, 1024))
        return UsenetMedia(name, inner)
    }

    private fun firsts(files: List<NzbFile>) = files.mapNotNull { it.segments.firstOrNull()?.messageId }

    /** Abre em lotes. O primeiro artigo de cada lote vem em paralelo, e lote pequeno não expulsa o anterior do cache. */
    private fun openAll(files: List<NzbFile>): List<SegmentedFile> = files.chunked(PROBE_BATCH).flatMap { chunk ->
        cache.prefetch(firsts(chunk))
        chunk.map { SegmentedFile.open(cache, it, readAhead) }
    }

    private class Probe(val file: NzbFile, val source: SegmentedFile)

    /**
     * NZB sem nome de vídeo nem de RAR, o normal de indexador que ofusca o lançamento. Olha o primeiro artigo dos
     * maiores arquivos e reconhece pela assinatura. O maior primeiro, sozinho, porque quase sempre é o vídeo. Sem RAR
     * entre os [PROBE_BATCH] seguintes a busca para. Com RAR olha o resto (até [MAX_PROBE]), porque o conjunto precisa
     * de todos os volumes. Como no caminho pelo nome, vale o maior entre o vídeo solto e o conjunto de RAR.
     */
    private fun openObfuscated(files: List<NzbFile>): UsenetMedia {
        val cands = files.filter { it.segments.isNotEmpty() && !NzbParser.isJunk(it.name) }
            .sortedByDescending { it.bytes }.take(MAX_PROBE)
        var left = cands.sumOf { it.bytes }
        var video: Probe? = null
        val rars = ArrayList<Probe>()
        var probed = 0
        var last: UsenetException? = null
        for (batch in listOf(cands.take(1)) + cands.drop(1).chunked(PROBE_BATCH)) {
            if (rars.isEmpty() && (probed > PROBE_BATCH || (video != null && video.file.bytes >= left))) break
            cache.prefetch(firsts(batch))
            for (f in batch) {
                left -= f.bytes
                probed++
                val src = try {
                    SegmentedFile.open(cache, f, readAhead)
                } catch (e: UsenetException) {
                    last = e // artigo sumido ou corrompido derruba só este candidato
                    continue
                }
                val kind = Sniff.kind(src.head) ?: continue
                if (kind == "rar") rars += Probe(f, src)
                else if (video == null || f.bytes > video.file.bytes) video = Probe(f, src)
            }
        }
        val v = video
        if (rars.isNotEmpty() && rars.sumOf { it.file.bytes } > (v?.file?.bytes ?: 0L)) {
            // Ordem pelo cabeçalho de cada volume. Empate (os volumes do meio no RAR 4) fica na ordem do NZB.
            val order = files.withIndex().associate { (i, f) -> f to i }
            return openRar(rars.sortedWith(compareBy({ RarReader.volumeIndex(it.source.head) }, { order[it.file] })).map { it.source })
        }
        if (v != null) return UsenetMedia(Sniff.named(v.file.name, v.source.head), v.source)
        throw last ?: UsenetException("Nenhum vídeo neste NZB")
    }

    override fun close() {
        cache.close()
        pool.close()
    }

    companion object {
        /** Arquivos olhados por vez quando o nome não diz nada. */
        const val PROBE_BATCH = 8
        /** Teto de arquivos olhados num NZB ofuscado. Cada um custa um artigo, e 500 cobre um remux em volumes de 100 MB. */
        const val MAX_PROBE = 500

        /**
         * Cache dos artigos pelo heap do app ([Runtime.maxMemory], o teto que dá OutOfMemoryError). Um oitavo dele, entre
         * 16 e 64 MB. Heap de 192 MB (TV de 3 GB sem largeHeap) fica com 24 MB. O piso cabe a leitura adiantada (9 partes
         * de uns 700 KB) com folga.
         */
        fun cacheBytesFor(heapBytes: Long): Long = (heapBytes / 8).coerceIn(16L shl 20, 64L shl 20)
    }
}

/**
 * DataSource do Media3 em cima de um [UsenetMedia]. Uso no player
 * ProgressiveMediaSource.Factory(UsenetDataSource.Factory(media)).createMediaSource(MediaItem.fromUri(uri qualquer)).
 */
@androidx.annotation.OptIn(UnstableApi::class)
class UsenetDataSource(private val media: UsenetMedia) : BaseDataSource(true) {
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val len = openRange(dataSpec.position, dataSpec.length)
        opened = true
        transferStarted(dataSpec)
        return len
    }

    /** Parte do open que não depende do Uri do Android, separada para o teste em JVM. */
    internal fun openRange(pos: Long, length: Long): Long {
        if (pos < 0 || pos > media.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        position = pos
        remaining = if (length == C.LENGTH_UNSET.toLong()) media.size - pos else minOf(length, media.size - pos)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val n = media.source.read(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (n <= 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val media: UsenetMedia) : DataSource.Factory {
        override fun createDataSource(): DataSource = UsenetDataSource(media)
    }
}
