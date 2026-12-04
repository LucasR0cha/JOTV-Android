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

    /** [want] é o episódio pedido, para pacote de temporada abrir o arquivo certo. Sem ele vale o maior vídeo. */
    fun open(nzb: InputStream, want: EpisodeWant? = null): UsenetMedia = open(NzbParser.parse(nzb), want)

    fun open(files: List<NzbFile>, want: EpisodeWant? = null): UsenetMedia = try {
        NzbParser.pickByName(files, want)?.let { openPick(it, want) } ?: openObfuscated(files, want)
    } catch (e: RuntimeException) {
        // Cabeçalho corrompido não pode escapar como erro de programa.
        throw UsenetException("Lançamento com formato inválido", e)
    }

    private fun openPick(pick: NzbPick, want: EpisodeWant?): UsenetMedia = when (pick) {
        is NzbPick.Direct -> SegmentedFile.open(cache, pick.file, readAhead).let { UsenetMedia(pick.file.name, it) }
        is NzbPick.Rar -> openRar(openAll(pick.volumes), want)
        is NzbPick.Split -> openSplit(pick)
    }

    /** Vídeo cortado em partes sem arquivo compactado. As partes valem uma atrás da outra. */
    private fun openSplit(pick: NzbPick.Split): UsenetMedia {
        val numbers = pick.parts.map { NzbParser.splitOf(it.name)!!.second }
        if (numbers[0] > 1 || numbers.withIndex().any { (i, n) -> n != numbers[0] + i }) throw UsenetException("Partes do vídeo faltando no NZB")
        val extents = openAll(pick.parts).map { RarExtent(it, 0, it.size) }
        return UsenetMedia(pick.name, RarStoredFile(pick.name, extents.sumOf { it.length }, extents))
    }

    private fun openRar(volumes: List<SegmentedFile>, want: EpisodeWant?): UsenetMedia {
        val inner = RarReader.open(volumes, want)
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
     * de todos os volumes. Como no caminho pelo nome, vale o maior entre o vídeo solto e o conjunto de RAR. Com episódio
     * pedido e mais de um vídeo (pacote de temporada embaralhado), olha os outros arquivos do porte de um episódio e escolhe
     * pelo nome do cabeçalho do yEnc, que costuma ser o verdadeiro.
     */
    private fun openObfuscated(files: List<NzbFile>, want: EpisodeWant?): UsenetMedia {
        val cands = files.filter { it.segments.isNotEmpty() && !NzbParser.isJunk(it.name) }
            .sortedByDescending { it.bytes }.take(MAX_PROBE)
        val episode = want != null && want.episode > 0
        var left = cands.sumOf { it.bytes }
        var video: Probe? = null
        val videos = ArrayList<Playable<Probe>>()
        val rars = ArrayList<Probe>()
        var probed = 0
        var last: UsenetException? = null
        fun probe(f: NzbFile) {
            left -= f.bytes
            probed++
            val src = try {
                SegmentedFile.open(cache, f, readAhead)
            } catch (e: UsenetException) {
                last = e // artigo sumido ou corrompido derruba só este candidato
                return
            }
            val kind = Sniff.kind(src.head) ?: return
            if (kind == "rar") { rars += Probe(f, src); return }
            val p = Probe(f, src)
            val name = src.yname.takeIf { it.isNotEmpty() && (NzbParser.isVideo(it) || NzbParser.episodesOf(it).isNotEmpty()) } ?: f.name
            videos += Playable("direct", name, f.bytes, p)
            if (video.let { it == null || f.bytes > it.file.bytes }) video = p
        }
        for (batch in listOf(cands.take(1)) + cands.drop(1).chunked(PROBE_BATCH)) {
            // Com episódio pedido o vídeo só encerra a busca quando domina o que falta olhar, senão dois episódios do mesmo
            // porte passariam por um só.
            val found = video
            if (rars.isEmpty() && (probed > PROBE_BATCH || (found != null && found.file.bytes >= left * (if (episode) 2 else 1)))) break
            cache.prefetch(firsts(batch))
            batch.forEach(::probe)
        }
        val biggest = video
        if (episode && biggest != null && videos.size >= 2 && rars.isEmpty()) {
            // Pacote de temporada com nomes embaralhados. Os outros arquivos do porte de um episódio, em lotes.
            val rest = cands.drop(probed).filter { it.bytes * 4 >= biggest.file.bytes }.take(MAX_EPISODE_PROBE)
            for (batch in rest.chunked(PROBE_BATCH)) {
                cache.prefetch(firsts(batch))
                batch.forEach(::probe)
            }
        }
        val v = video
        if (rars.isNotEmpty() && rars.sumOf { it.file.bytes } > (v?.file?.bytes ?: 0L)) {
            // Ordem pelo cabeçalho de cada volume. Empate (os volumes do meio no RAR 4) fica na ordem do NZB.
            val order = files.withIndex().associate { (i, f) -> f to i }
            return openRar(rars.sortedWith(compareBy({ RarReader.volumeIndex(it.source.head) }, { order[it.file] })).map { it.source }, want)
        }
        if (v != null) {
            val pick = if (episode) NzbParser.choose(videos, want).item else v
            return UsenetMedia(Sniff.named(pick.file.name, pick.source.head), pick.source)
        }
        throw last ?: UsenetException("Nenhum vídeo neste NZB" + describe(files))
    }

    /** O que o NZB tem, por extensão, para a mensagem dizer o que veio quando não há vídeo. */
    private fun describe(files: List<NzbFile>): String {
        if (files.isEmpty()) return " (NZB sem arquivos)"
        val count = files.groupingBy { it.name.substringAfterLast('.', "").lowercase().ifEmpty { "sem extensão" } }.eachCount()
        return count.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(4)
            .joinToString(", ", " (", ")") { "${it.value} ${it.key}" }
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
        /** Teto de arquivos a mais olhados para achar o episódio num pacote de temporada com nomes embaralhados. */
        const val MAX_EPISODE_PROBE = 60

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
