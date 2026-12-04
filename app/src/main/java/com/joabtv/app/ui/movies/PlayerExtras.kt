package com.joabtv.app.ui.movies

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.joabtv.app.data.local.ExtAudioPick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlin.math.abs
import kotlin.math.roundToLong

// Ajustes do player (legenda, relógio, som de outra fonte). Tudo que dá para testar sem
// aparelho fica aqui em funções puras. O sincronizador do som está no fim do arquivo.

/** Tamanhos de legenda, na ordem em que o toque passa por eles. */
internal val SUB_SIZES = listOf(0.8f to "Pequena", 1f to "Média", 1.25f to "Grande", 1.5f to "Muito grande")

internal fun subSizeLabel(v: Float) = SUB_SIZES.firstOrNull { it.first == v }?.second ?: "Média"
internal fun nextSubSize(v: Float) = SUB_SIZES[(SUB_SIZES.indexOfFirst { it.first == v } + 1) % SUB_SIZES.size].first

/** 1,35 e 2 e 0,05. Valor absoluto com até duas casas e vírgula. */
internal fun fmtSec(x: Double): String {
    val c = (abs(x) * 100).roundToLong()
    val i = c / 100
    val f = c % 100
    return when {
        f == 0L -> "$i"
        f % 10 == 0L -> "$i,${f / 10}"
        else -> "$i," + "%02d".format(f)
    }
}

/** Texto do atraso do som. Positivo é som atrasado. */
internal fun audioDelayLabel(d: Double) = when {
    abs(d) < 0.005 -> "Sincronia original"
    d > 0 -> "Som atrasado ${fmtSec(d)} s"
    else -> "Som adiantado ${fmtSec(d)} s"
}

/** Valor grande da barra de sincronia, sempre com centésimos (+1,35 s). */
internal fun syncValue(d: Double): String {
    val c = (abs(d) * 100).roundToLong()
    val sign = if (c == 0L) "" else if (d > 0) "+" else "−"
    return sign + "${c / 100}," + "%02d".format(c % 100) + " s"
}

/** Texto do atraso da legenda. Positivo é legenda atrasada (aparece depois). */
internal fun subDelayLabel(d: Double) = when {
    abs(d) < 0.05 -> "Sincronia original"
    d > 0 -> "Legenda atrasada ${fmtSec(d)} s"
    else -> "Legenda adiantada ${fmtSec(d)} s"
}

/** Soma um passo e arredonda em centésimos, para não acumular 0,30000000004. */
internal fun addDelay(d: Double, step: Double) = Math.round((d + step) * 100) / 100.0

/**
 * Passo de quem segura o botão (ou a seta). [rep] conta as repetições. O fino passa a 0,25 s
 * depois de 5 e a 1 s depois de 15. O de 1 s passa a 5 s depois de 6. O de 10 s não muda.
 */
internal fun syncStep(base: Double, rep: Int): Double {
    val s = if (base < 0) -1.0 else 1.0
    return when (abs(base)) {
        0.05 -> s * if (rep > 15) 1.0 else if (rep > 5) 0.25 else 0.05
        1.0 -> s * if (rep > 6) 5.0 else 1.0
        else -> base
    }
}

/** 21h04 no fuso dado. */
internal fun hhmm(epochMs: Long, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
    val c = java.util.Calendar.getInstance(tz).apply { timeInMillis = epochMs }
    return "%02dh%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
}

/** Hora atual e, com duração conhecida, a hora em que o vídeo acaba na velocidade atual. */
internal val PLAYBACK_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

/** Largura preserva a classificação do vídeo quando o filme tem barras de cinema. */
internal fun videoResolutionLabel(width: Int, height: Int): String = when {
    width <= 0 || height <= 0 -> ""
    width >= 3800 -> "4K"
    width >= 2500 -> "2K"
    width >= 1900 -> "1080p"
    width >= 1200 -> "720p"
    else -> "${height}p"
}

internal fun playbackSpeedText(speed: Float): String = (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()).replace('.', ',') + "x"

internal fun clockLine(nowMs: Long, posMs: Long, durMs: Long, speed: Float, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
    val now = hhmm(nowMs, tz)
    if (durMs <= 0 || posMs >= durMs) return now
    val left = ((durMs - posMs) / speed.coerceAtLeast(0.1f)).toLong()
    return "$now  ·  termina às ${hhmm(nowMs + left, tz)}"
}

/**
 * Assinatura de uma fonte para lembrar dela depois. O link muda a cada vez (token), então vale
 * o addon com o nome do espelho, a qualidade e o idioma.
 */
internal fun sourceSig(src: MoviePlayerSource, title: String): String {
    val v = parseSourceLabel(src.label, src.addon, sourceQualityRank(src.label), title)
    return listOf(src.addon, v.server, v.quality, v.language).joinToString("|")
}

/** Fica com as [max] escolhas mais recentes. */
internal fun keepNewest(all: Map<String, ExtAudioPick>, max: Int = 60): Map<String, ExtAudioPick> =
    if (all.size <= max) all
    else all.entries.sortedByDescending { it.value.at }.take(max).associate { it.key to it.value }

/**
 * Por que uma fonte não serve como som, ou "" se serve. [usenet] é fonte de NZB e [debrid] o nome do serviço
 * ligado (null sem conta). Magnet e NZB viram link direto pelo debrid antes de tocar, como na fonte principal.
 * Torrent sem debrid fica de fora, porque abrir um segundo torrent só para o som pesa demais no aparelho.
 */
internal fun extAudioBlock(url: String, usenet: Boolean = false, debrid: String? = null): String = when {
    usenet -> if (debrid.equals("TorBox", true)) "" else "Arquivo NZB precisa do TorBox conectado"
    url.startsWith("magnet:", true) -> if (debrid != null) "" else "Torrent sem conta de debrid (P2P) não serve como som"
    !url.startsWith("http://", true) && !url.startsWith("https://", true) -> "Link que não é de vídeo direto, não serve como som"
    else -> ""
}

/**
 * Correção de deriva do som. [errMs] positivo é som adiantado em relação à imagem.
 * Devolve null quando a diferença passa de 0,3 s (aí pula direto), senão a velocidade do som
 * com até 4% de correção, em degraus de 0,5%.
 */
internal fun driftSpeed(errMs: Long, speed: Float): Float? {
    if (abs(errMs) > 300) return null
    if (abs(errMs) < 25) return speed
    val c = (errMs / 2500f).coerceIn(-0.04f, 0.04f)
    return Math.round(speed * (1 - c) * 200) / 200f
}

// ── Legenda externa ───────────────────────────────────────────────────────────

/** Uma fala da legenda, em ms. */
data class SubCue(val start: Long, val end: Long, val text: String)

private val CUE_TIME = Regex("""(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(?:(\d{1,3}):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")

/** Lê SRT ou VTT. Marcação (<i>, {\an8}) sai. */
internal fun parseSubs(body: String): List<SubCue> {
    val out = mutableListOf<SubCue>()
    val normalized = body.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
    val lines = normalized.lines()
    val times = lines.mapIndexedNotNull { index, line -> CUE_TIME.find(line)?.let { index to it.groupValues } }
    fun ms(h: String, m: String, s: String, f: String) =
        ((h.ifBlank { "0" }.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + f.padEnd(3, '0').toLong()
    fun plain(text: String) = text.replace(Regex("<[^>]+>|\\{[^}]*\\}"), "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()
    times.forEachIndexed { index, (line, g) ->
        val next = times.getOrNull(index + 1)?.first ?: lines.size
        val textLines = lines.subList(line + 1, next).takeWhile { it.isNotBlank() }.toMutableList()
        if (next < lines.size && textLines.lastOrNull()?.trim()?.toIntOrNull() != null) textLines.removeAt(textLines.lastIndex)
        val text = plain(textLines.joinToString("\n"))
        val start = ms(g[1], g[2], g[3], g[4])
        val end = ms(g[5], g[6], g[7], g[8])
        if (text.isNotEmpty() && end > start) out += SubCue(start, end, text)
    }
    if (times.isEmpty()) {
        val format = lines.firstOrNull { it.startsWith("Format:", true) && "Text" in it && "Start" in it }
            ?.substringAfter(':')?.split(',')?.map { it.trim().lowercase() }
            ?: listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
        val startIndex = format.indexOf("start")
        val endIndex = format.indexOf("end")
        val textIndex = format.indexOf("text")
        val assTime = Regex("""(\d{1,3}):(\d{2}):(\d{2})\.(\d{1,3})""")
        if (startIndex >= 0 && endIndex >= 0 && textIndex == format.lastIndex) lines.filter { it.startsWith("Dialogue:", true) }.forEach { line ->
            val values = line.substringAfter(':').split(',', limit = format.size)
            val a = values.getOrNull(startIndex)?.trim()?.let { assTime.matchEntire(it)?.groupValues }
            val b = values.getOrNull(endIndex)?.trim()?.let { assTime.matchEntire(it)?.groupValues }
            val text = plain(values.getOrNull(textIndex).orEmpty().replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " "))
            if (a != null && b != null && text.isNotEmpty()) {
                val start = ms(a[1], a[2], a[3], a[4])
                val end = ms(b[1], b[2], b[3], b[4])
                if (end > start) out += SubCue(start, end, text)
            }
        }
    }
    return out.sortedBy { it.start }
}

/** Fala na tela no instante [posMs] com a legenda atrasada [delayMs]. */
internal fun cueAt(cues: List<SubCue>, posMs: Long, delayMs: Long): String {
    val t = posMs - delayMs
    val active = cues.filter { it.start <= t && t <= it.end }
    if (active.isEmpty()) return ""
    return active.joinToString("\n") { it.text }
}

// ── Som de outra fonte ────────────────────────────────────────────────────────

/**
 * Faz [ext] (um ExoPlayer só de áudio) acompanhar [main] pelo relógio do vídeo.
 *
 * O som sai de [ext] no tempo da imagem menos o atraso. A cada 200 ms compara os dois. Acima
 * de 0,3 s de diferença pula, abaixo muda a velocidade do som em poucos por cento até alinhar.
 * Se o som precisar carregar, a imagem espera ([onHold]). O principal fica mudo depois que
 * o som da outra fonte entra.
 */
class ExtAudioSync(
    private val main: ExoPlayer,
    private val ext: ExoPlayer,
    scope: CoroutineScope,
    delaySec: Double,
    private val onHold: (Boolean) -> Unit,
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private var delayMs = (delaySec * 1000).roundToLong()
    private var ready = false
    private var held = false
    private var resumeMain = false
    private var dead = false
    private var lastSeekAt = 0L
    // O som leva uns 300 ms para voltar a sair depois de um pulo com a imagem andando. O pulo
    // mira esse tanto à frente, e o valor se ajusta pelo erro medido depois de cada pulo.
    private var lead = 0L

    private fun target() = main.currentPosition - delayMs

    private fun seekExt() {
        ext.seekTo((target() + if (main.isPlaying) lead else 0L).coerceAtLeast(0L))
        lastSeekAt = System.currentTimeMillis()
    }

    private fun hold(on: Boolean) {
        if (held == on) return
        if (on && !main.playWhenReady) return
        if (on) resumeMain = main.playWhenReady
        held = on
        if (on) main.playWhenReady = false
        else if (resumeMain) { resumeMain = false; main.playWhenReady = true }
        onHold(on)
    }

    private val mainL = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (ready && (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) seekExt()
        }
    }

    private val extL = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY && !ready) {
                if (!ext.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                    fail("Essa fonte não tem som que o aparelho toque. Tente outra.")
                    return
                }
                ready = true
                android.util.Log.i("ExtAudio", "som pronto em ${ext.currentPosition} ms")
                main.volume = 0f
                seekExt()
                hold(false)
                onReady()
            } else if (state == Player.STATE_READY) hold(false)
            else if (state == Player.STATE_BUFFERING && ready && main.playWhenReady) hold(true)
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            fail("Não deu para usar o som dessa fonte. Voltou o som original.")
        }
    }

    private val loop: Job

    init {
        main.addListener(mainL)
        ext.addListener(extL)
        ext.seekTo(target().coerceAtLeast(0L))
        ext.playWhenReady = false
        ext.prepare()
        hold(true) // a imagem espera o som entrar
        loop = scope.launch {
            val t0 = System.currentTimeMillis()
            while (isActive && !dead) {
                if (!ready && System.currentTimeMillis() - t0 > 60_000) {
                    fail("Não deu para usar o som dessa fonte. Voltou o som original.")
                    break
                }
                tick()
                delay(200)
            }
        }
    }

    private fun tick() {
        if (!ready) return
        val t = target()
        val speed = main.playbackParameters.speed
        // Imagem tocando e o som travou carregando depois de um pulo feito com o vídeo parado.
        if (main.isPlaying && !held && ext.playbackState == Player.STATE_BUFFERING) { hold(true); return }
        val play = main.isPlaying && !held && t >= 0
        if (ext.playWhenReady != play) ext.playWhenReady = play
        if (!play) {
            if (t < 0 && ext.currentPosition > 0) ext.seekTo(0)
            return
        }
        if (!ext.isPlaying || System.currentTimeMillis() - lastSeekAt < 1_000) return
        val fix = driftSpeed(ext.currentPosition - t, speed)
        if (fix == null) {
            val err = ext.currentPosition - t
            // Meio passo por vez, um pulo que caiu em dado já baixado não desfaz o aprendizado.
            if (abs(err) < 1_500) lead = (lead - err / 2).coerceIn(0L, 1_500L)
            android.util.Log.i("ExtAudio", "deriva $err ms, pulando com $lead ms de antecipação")
            seekExt()
            return
        }
        if (ext.playbackParameters.speed != fix) ext.playbackParameters = PlaybackParameters(fix)
    }

    /** Novo atraso. Chamado só depois que a pessoa para de mexer, para não cortar o som a cada toque. */
    fun setDelay(sec: Double) {
        val ms = (sec * 1000).roundToLong()
        if (ms == delayMs) return
        delayMs = ms
        if (ready) seekExt()
    }

    private fun fail(msg: String) {
        if (dead) return
        android.util.Log.i("ExtAudio", "falhou $msg")
        release()
        onError(msg)
    }

    /** Desliga o som da outra fonte e devolve o som original. */
    fun release() {
        if (dead) return
        dead = true
        loop.cancel()
        main.removeListener(mainL)
        ext.removeListener(extL)
        runCatching { ext.release() }
        main.volume = 1f
        if (held) { held = false; if (resumeMain) main.playWhenReady = true; resumeMain = false; onHold(false) }
    }
}

/** Aviso de quando o som sai codificado para o receptor e não passa PCM pelo app. */
internal const val SYNC_PASSTHROUGH = "O som vai codificado direto para o receptor, então não dá para comparar. Ajuste com os botões."

/**
 * Ouvido do ajuste sozinho. Passa o PCM decodificado pelo [EnvelopeMeter] antes de tocar, com o
 * tempo de mídia de cada pedaço. Som que sai codificado para o receptor (AC3 direto pela HDMI) não
 * tem PCM, e aí o histórico fica bloqueado e vale o ajuste à mão.
 */
@OptIn(UnstableApi::class)
private class EnvelopeSink(sink: AudioSink, private val env: SyncEnvelope) : ForwardingAudioSink(sink) {
    private val meter = EnvelopeMeter(env)
    private var offsetUs = 0L
    private var logNext = true
    private var frameBytes = 0
    // O tocador corta o começo do codificador (o atraso do AAC, 1024 amostras) depois deste ponto, só no
    // primeiro trecho de cada formato. Sem tirar aqui, o tempo deste lado sai uns 21 ms adiantado (medido no emulador).
    private var pendingTrim = 0
    private var trimStartUs = -1L
    private var fresh = true
    private var lastBuf: java.nio.ByteBuffer? = null
    private var lastPts = 0L

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        val bytes = if (inputFormat.sampleMimeType != MimeTypes.AUDIO_RAW) 0 else when (inputFormat.pcmEncoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> 0
        }
        if (bytes == 0) {
            meter.off()
            env.blocked = SYNC_PASSTHROUGH
        } else {
            env.blocked = null
            // A troca da ordem dos canais vem depois deste ponto. O centro do 5.1 é o canal que vai para a saída 2.
            meter.configure(inputFormat.sampleRate, inputFormat.channelCount, bytes, inputFormat.pcmEncoding == C.ENCODING_PCM_FLOAT, outputChannels?.getOrNull(2) ?: 2)
        }
        frameBytes = bytes * inputFormat.channelCount
        pendingTrim = if (bytes > 0) inputFormat.encoderDelay else 0
        trimStartUs = -1L; fresh = true; lastBuf = null
        logNext = true
        android.util.Log.i("ExtAudio", "ouvido ${inputFormat.sampleMimeType} pcm ${inputFormat.pcmEncoding} ${inputFormat.sampleRate} Hz " +
            "${inputFormat.channelCount} canais, atraso do codificador ${inputFormat.encoderDelay}")
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        offsetUs = outputStreamOffsetUs
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun handleBuffer(buffer: java.nio.ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // Com a saída cheia o mesmo pedaço volta. Só a primeira vez conta.
        // Pedaço vazio o tocador também ignora (o decodificador do AAC às vezes manda um no começo).
        if (buffer.hasRemaining() && (buffer !== lastBuf || presentationTimeUs != lastPts)) {
            lastBuf = buffer; lastPts = presentationTimeUs
            fresh = false
            val us = presentationTimeUs - offsetUs
            if (logNext) { logNext = false; android.util.Log.i("ExtAudio", "ouvido começa em ${us / 1000} ms, corte do codificador $pendingTrim") }
            if (pendingTrim > 0 && frameBytes > 0) {
                // O que sobra depois do corte toca no tempo do primeiro pedaço com som.
                if (trimStartUs < 0) trimStartUs = us
                val frames = buffer.remaining() / frameBytes
                val skip = minOf(pendingTrim, frames)
                pendingTrim -= skip
                if (skip < frames) {
                    meter.feed(buffer.duplicate().apply { position(position() + skip * frameBytes) }.slice(), trimStartUs)
                    trimStartUs = -1L
                }
            } else if (trimStartUs >= 0) {
                // O corte acabou junto com um pedaço. Este é o primeiro que toca, no tempo do começo.
                meter.feed(buffer, trimStartUs)
                trimStartUs = -1L
            } else meter.feed(buffer, us)
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    // Pulo depois do começo não tem corte do codificador, o tocador só corta o primeiro trecho de cada formato.
    override fun flush() {
        meter.reset(); logNext = true; lastBuf = null
        if (!fresh) { pendingTrim = 0; trimStartUs = -1L }
        super.flush()
    }

    override fun reset() { meter.reset(); super.reset() }
}

/** Fábrica do tocador com o ouvido do ajuste sozinho, gravando em [env]. */
@OptIn(UnstableApi::class)
internal fun envelopeRenderers(context: android.content.Context, env: SyncEnvelope): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
            super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let { EnvelopeSink(it, env) }
    }.setEnableDecoderFallback(true)

/**
 * Legendas embutidas de um arquivo com o horário de cada fala (SubtitleSync), lidas em pedaços pelo mesmo caminho de
 * dados do player. Só o índice do MKV é lido, o player não é tocado e nada vai para a tela. Lista vazia quando não há
 * o que ler. O cancelamento da corrotina interrompe a leitura em andamento.
 */
@OptIn(UnstableApi::class)
internal suspend fun embeddedSubs(factory: DataSource.Factory, uri: android.net.Uri): List<SubTrack> {
    // Servidor que ignora o pedido de um pedaço manda o arquivo desde o começo, e o caminho de dados leria tudo até
    // chegar ao índice. A primeira leitura diz se ele atende por pedaço, e só então o índice é buscado.
    var ranged = uri.scheme?.lowercase() !in setOf("http", "https")
    return SubtitleSync.index { from, len ->
        if (from > 0 && !ranged) throw java.io.IOException("Servidor sem leitura por pedaço")
        runInterruptible(Dispatchers.IO) {
            val source = factory.createDataSource()
            try {
                source.open(DataSpec.Builder().setUri(uri).setPosition(from).setLength(len.toLong()).build())
                if (source.responseHeaders.keys.any { it.equals("Content-Range", ignoreCase = true) }) ranged = true
                val out = ByteArray(len)
                var got = 0
                while (got < len) {
                    val n = source.read(out, got, len - got)
                    if (n == C.RESULT_END_OF_INPUT) break
                    got += n
                }
                if (got == len) out else out.copyOf(got)
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                // Pedaço além do fim do arquivo vale como leitura vazia.
                if (e.responseCode == 416) ByteArray(0) else throw e
            } finally {
                runCatching { source.close() }
            }
        }
    }
}
