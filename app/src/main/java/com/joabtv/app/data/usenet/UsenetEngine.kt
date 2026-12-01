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
    cacheBytes: Long = 64L * 1024 * 1024,
    private val readAhead: Int = 8,
    timeoutMs: Int = 20_000,
) : Closeable {
    private val pool = NntpPool(servers, timeoutMs)
    private val cache = SegmentCache(pool, cacheBytes)

    /** Bytes por segundo vindos dos provedores, para o player mostrar a velocidade. */
    fun bytesPerSecond(): Long = pool.speed.bytesPerSecond()

    fun open(nzb: InputStream): UsenetMedia = open(NzbParser.parse(nzb))

    fun open(files: List<NzbFile>): UsenetMedia = try {
        openPick(NzbParser.pick(files))
    } catch (e: RuntimeException) {
        // Cabeçalho corrompido não pode escapar como erro de programa.
        throw UsenetException("Lançamento com formato inválido", e)
    }

    private fun openPick(pick: NzbPick): UsenetMedia = when (pick) {
        is NzbPick.Direct -> SegmentedFile.open(cache, pick.file, readAhead).let { UsenetMedia(pick.file.name, it) }
        is NzbPick.Rar -> {
            // O primeiro artigo de cada volume tem os cabeçalhos do RAR e o tamanho das partes. Todos de uma vez.
            cache.prefetch(pick.volumes.mapNotNull { it.segments.firstOrNull()?.messageId })
            val volumes = pick.volumes.map { SegmentedFile.open(cache, it, readAhead) }
            val inner = RarReader.open(volumes)
            UsenetMedia(inner.name, inner)
        }
    }

    override fun close() {
        cache.close()
        pool.close()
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
