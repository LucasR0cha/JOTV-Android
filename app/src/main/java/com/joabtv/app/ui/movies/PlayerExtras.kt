package com.joabtv.app.ui.movies

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.TrackOutput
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

/** Texto do atraso da legenda. Positivo é legenda atrasada (aparece depois). [scale] diferente de 0 é velocidade corrigida. */
internal fun subDelayLabel(d: Double, scale: Int = 0): String {
    val speed = if (scale != 0) " · velocidade corrigida" else ""
    return when {
        abs(d) < 0.005 -> if (scale != 0) "Velocidade corrigida" else "Sincronia original"
        d > 0 -> "Legenda atrasada ${fmtSec(d)} s$speed"
        else -> "Legenda adiantada ${fmtSec(d)} s$speed"
    }
}

/**
 * Parêntese dos avisos da sincronia da legenda ("velocidade corrigida, atrasada 0,8 s"). Sem atraso e sem escala é
 * "sincronia original", o caso do botão que tira um ajuste que estava errado.
 */
internal fun subSyncNote(d: Double, scale: Int): String = listOfNotNull(
    "velocidade corrigida".takeIf { scale != 0 },
    if (abs(d) < 0.005) null else (if (d > 0) "atrasada " else "adiantada ") + fmtSec(d) + " s",
).joinToString(", ").ifEmpty { "sincronia original" }

/**
 * Chave do ajuste à mão salvo da legenda de fora. Temporada e episódio ficam 0 em filme. [sig] é a assinatura da fonte
 * (o link muda a cada vez) e a legenda vale sem o que vem depois de ? ou #.
 */
internal fun subPairKey(type: String, tmdbId: Int, season: Int, episode: Int, sig: String, subUrl: String): String {
    val series = type == "SERIES"
    return "$type:$tmdbId:${if (series) season else 0}:${if (series) episode else 0}|$sig|" + subUrl.substringBefore('?').substringBefore('#')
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
internal fun keepNewest(all: Map<String, ExtAudioPick>, max: Int = 60): Map<String, ExtAudioPick> = keepNewest(all, max) { it.at }

internal fun <V> keepNewest(all: Map<String, V>, max: Int, at: (V) -> Long): Map<String, V> =
    if (all.size <= max) all
    else all.entries.sortedByDescending { at(it.value) }.take(max).associate { it.key to it.value }

internal const val EXT_BLOCK_NNTP = "Usenet pelo motor do app só toca como vídeo principal"
internal const val EXT_BLOCK_NZB = "Arquivo NZB precisa do TorBox conectado"
internal const val EXT_BLOCK_P2P = "Torrent sem conta de debrid (P2P) não serve como som"
internal const val EXT_BLOCK_LINK = "Link que não é de vídeo direto, não serve como som"

/** Resumo curto de cada motivo, para a linha final da lista do som de outra fonte. */
internal fun extAudioShort(why: String): String = when (why) {
    EXT_BLOCK_NNTP -> "Usenet do app"
    EXT_BLOCK_NZB -> "NZB sem TorBox"
    EXT_BLOCK_P2P -> "torrent sem debrid"
    EXT_BLOCK_LINK -> "link que não é de vídeo"
    else -> why
}

/**
 * Por que uma fonte não serve como som, ou "" se serve. [usenet] é fonte de NZB e [debrid] o nome do serviço
 * ligado (null sem conta). Magnet e NZB viram link direto pelo debrid antes de tocar, como na fonte principal.
 * Torrent sem debrid fica de fora, porque abrir um segundo torrent só para o som pesa demais no aparelho.
 */
internal fun extAudioBlock(url: String, usenet: Boolean = false, debrid: String? = null): String = when {
    url.startsWith(com.joabtv.app.data.usenet.UsenetSources.PREFIX, true) -> EXT_BLOCK_NNTP
    usenet -> if (debrid.equals("TorBox", true)) "" else EXT_BLOCK_NZB
    url.startsWith("magnet:", true) -> if (debrid != null) "" else EXT_BLOCK_P2P
    !url.startsWith("http://", true) && !url.startsWith("https://", true) -> EXT_BLOCK_LINK
    else -> ""
}

/**
 * Velocidade da imagem para ela acompanhar o som de outra fonte. [errMs] positivo é som adiantado em relação à
 * imagem, e [speed] é a velocidade em que o som toca. Devolve null quando a diferença passa de 1,5 s (aí o som pula
 * para o lugar), senão [speed] com até 4% de correção (8% acima de 0,3 s), em degraus de 0,5%. O som toca intocado e
 * quem corre atrás é a imagem, porque esticar o som custa processador, muda o timbre e não existe em som que vai
 * codificado ao receptor. Pular o som recomeça a saída dele, e o começo da saída varia de um aparelho para outro, então
 * o pulo fica para diferença grande.
 */
internal fun imageSpeed(errMs: Long, speed: Float): Float? {
    if (abs(errMs) > 1_500) return null
    if (abs(errMs) < 25) return speed
    val cap = if (abs(errMs) > 300) 0.08f else 0.04f
    val c = (errMs / 2500f).coerceIn(-cap, cap)
    return Math.round(speed * (1 + c) * 200) / 200f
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
    // Sinal aberto para no seguinte. Milhares deles sem fechar levariam minutos.
    val marks = Regex("<[^<>]+>|\\{[^{}]*\\}")
    fun plain(text: String) = text.replace(marks, "")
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
            // O código \p com número é desenho (placa de anime) e não fala.
            if (Regex("""\\p[1-9]""").containsMatchIn(values.getOrNull(textIndex).orEmpty())) return@forEach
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

/**
 * Fala na tela no instante [posMs] com a legenda atrasada [delayMs]. [ratio] é a velocidade corrigida
 * (SubtitleSync.ratio), e a fala de horário b aparece em b vezes [ratio] mais o atraso.
 */
internal fun cueAt(cues: List<SubCue>, posMs: Long, delayMs: Long, ratio: Double = 1.0): String {
    val t = (posMs - delayMs) / ratio
    val active = cues.filter { it.start <= t && t <= it.end }
    if (active.isEmpty()) return ""
    // O ASS repete a mesma fala em camadas (sombra e brilho), e ela sai uma vez só.
    return active.map { it.text }.distinct().joinToString("\n")
}

// ── Som de outra fonte ────────────────────────────────────────────────────────

/**
 * Faz [ext] (um ExoPlayer só de áudio) tocar o som no lugar do som de [main].
 *
 * O som do vídeo é desligado antes de o outro abrir. Aparelho com um decodificador só (ou com saída direta para o
 * receptor) não abre os dois, e decodificar um som que ninguém ouve é peso à toa. Ele só volta, mudo, enquanto o
 * ajuste sozinho compara os dois ([listen]). O som de fora toca intocado na velocidade escolhida ([baseSpeed]) e quem
 * acerta a diferença é a imagem. A cada 200 ms os dois são comparados, e a decisão sai da mediana do último segundo.
 * Até 1,5 s de diferença a imagem anda poucos por cento mais rápido ou mais devagar, acima disso ela espera o som pular
 * para o lugar. Se o som precisar carregar, a imagem espera ([onHold]).
 */
class ExtAudioSync(
    private val main: ExoPlayer,
    private val ext: ExoPlayer,
    private val scope: CoroutineScope,
    delaySec: Double,
    private val mainEnv: SyncEnvelope,
    private val extEnv: SyncEnvelope,
    private val baseSpeed: () -> Float,
    private val onHold: (Boolean) -> Unit,
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private var delayMs = (delaySec * 1000).roundToLong()
    private var ready = false
    private var held = false
    private var heldAt = 0L
    private var resumeMain = false
    private var dead = false
    private var listening = false
    /** O som do vídeo não abriu junto com o de fora. Neste aparelho o ajuste sozinho não ouve os dois. */
    private var deaf = false
    /** Quando o som voltou a tocar. Nos primeiros 2 s o relógio dele ainda está assentando e nada é medido. */
    private var startedAt = 0L
    /** O som acabou de pular. A primeira medida depois disso acerta [lead]. */
    private var jumped = false
    /** Últimas diferenças entre o som e a imagem (1 s). A decisão sai da mediana, e uma medida torta não corta o som. */
    private val errs = LongArray(5)
    private var errCount = 0
    // O som leva um tempo para voltar a sair depois de um pulo (uns 100 ms, mais em fone sem fio). O pulo mira esse
    // tanto à frente, e o valor se ajusta pelo erro medido depois de cada pulo.
    private var lead = 0L
    // Remux. Os sons que vão codificados direto ao receptor saem decodificados pelo aparelho só enquanto o ajuste
    // ouve ([decode]). mainPcm e extPcm dizem quais dos dois entraram no pedido.
    private var decoding = false
    private var mainPcm = false
    private var extPcm = false
    /** Escolha de faixa da pessoa que o aparelho não decodifica. Sai durante a escuta e volta igual no fim. */
    private var savedOverride: androidx.media3.common.TrackSelectionOverride? = null
    /** O som de fora está reabrindo. A espera dele não para a imagem. */
    private var switching = false
    private var switchJob: Job? = null
    private var switchGen = 0

    private fun now() = android.os.SystemClock.elapsedRealtime()
    private fun target() = main.currentPosition - delayMs

    /** O vídeo vem em HLS ou DASH, com o som em pedaços à parte. */
    private fun adaptive(): Boolean {
        val item = main.currentMediaItem?.localConfiguration ?: return false
        return Util.inferContentTypeForUriAndMimeType(item.uri, item.mimeType) != C.CONTENT_TYPE_OTHER
    }

    /**
     * Liga ou desliga a faixa de som do vídeo. Só em arquivo direto. Em HLS ou DASH o som vem em pedaços à parte, e
     * religar a faixa pararia a imagem enquanto os pedaços de som baixam. Nesses o som do vídeo só fica mudo, como antes.
     */
    private fun mainAudio(on: Boolean) {
        if (!on && adaptive()) return
        main.trackSelectionParameters = main.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !on).build()
    }

    /**
     * Desliga e religa a faixa de som de [p], para o renderer decidir de novo entre mandar direto e decodificar. Uma
     * seleção igual à anterior não reabre o renderer, e duas trocas seguidas viram uma só, então a segunda espera a
     * primeira valer. [still] confere antes de religar se ainda é para religar.
     */
    private suspend fun reopen(p: ExoPlayer, still: () -> Boolean = { true }) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        var waited = 0
        while (p.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) && waited < 1_000) { delay(50); waited += 50 }
        if (still()) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false).build()
    }

    /**
     * Reabre o som de fora. Sem nenhuma faixa ligada o tocador dele solta o que tinha baixado, e ao religar carrega de
     * novo. Essa espera não segura a imagem (até 10 s). O tick acerta a diferença depois.
     */
    private fun switchExt(): Job {
        // Uma reabertura nova toma o lugar da que ainda corria, e só a última solta a imagem no fim.
        switchJob?.cancel()
        val gen = ++switchGen
        switching = true
        return scope.launch {
            try {
                reopen(ext) { !dead }
                val t0 = now()
                while (!dead && now() - t0 < 10_000 &&
                    (ext.playbackState == Player.STATE_BUFFERING || !ext.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO))) delay(100)
            } finally {
                // O relógio do som recomeçou. As medidas de antes não valem e as primeiras de depois esperam ele assentar.
                if (gen == switchGen) { switching = false; errCount = 0; startedAt = now() }
            }
        }.also { switchJob = it }
    }

    /** O som pula para o lugar da imagem, que espera parada até ele ficar pronto. */
    private fun seekExt() {
        hold(true)
        ext.seekTo((target() + lead).coerceAtLeast(0L))
        jumped = true
        errCount = 0
    }

    private fun hold(on: Boolean) {
        if (held == on) return
        if (on && !main.playWhenReady) return
        if (on) { resumeMain = main.playWhenReady; heldAt = now() }
        android.util.Log.i("ExtAudio", if (on) "imagem espera o som (estado do som ${ext.playbackState})" else "imagem solta")
        held = on
        if (on) main.playWhenReady = false
        else if (resumeMain) { resumeMain = false; main.playWhenReady = true }
        onHold(on)
    }

    /** O som toca só com a imagem andando. Devolve true quando ele deve estar tocando. */
    private fun follow(): Boolean {
        val play = main.isPlaying && !held && target() >= 0
        if (ext.playWhenReady != play) {
            ext.playWhenReady = play
            if (play) { startedAt = now(); errCount = 0 }
            android.util.Log.i("ExtAudio", if (play) "som de fora toca" else "som de fora para")
        }
        return play
    }

    private val mainL = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (ready && (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) seekExt()
        }

        // O som começa e para junto com a imagem, sem esperar a próxima volta do laço.
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (ready && !dead) follow() }

        // Play ou pausa da imagem que não veio daqui (controle, sistema, foco de áudio), com o motivo do ExoPlayer.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            android.util.Log.i("ExtAudio", "imagem ${if (playWhenReady) "play" else "pausa"} (motivo $reason, segurada $held)")
        }
    }

    private val extL = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            if (ready) android.util.Log.i("ExtAudio", "som de fora no estado $state")
            if (!ready) {
                // O som acabou antes do ponto em que a imagem está.
                if (state == Player.STATE_ENDED) fail(EXT_AUDIO_FAILED)
                if (state != Player.STATE_READY) return
                if (!ext.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) {
                    fail("Essa fonte não tem som que o aparelho toque. Tente outra.")
                    return
                }
                ready = true
                heldAt = now() // a espera da abertura não conta no prazo de imagem parada
                android.util.Log.i("ExtAudio", "som pronto em ${ext.currentPosition} ms")
                // O lugar mudou enquanto o som abria (atraso que a legenda achou, ou pulo com o vídeo parado).
                if (abs(ext.currentPosition - target().coerceAtLeast(0L)) > 40) seekExt() else hold(false)
                onReady()
            } else when (state) {
                // Som que acabou antes do vídeo não segura a imagem.
                Player.STATE_READY, Player.STATE_ENDED -> hold(false)
                Player.STATE_BUFFERING -> if (main.playWhenReady && !switching) hold(true)
                else -> Unit
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            fail(EXT_AUDIO_FAILED)
        }
    }

    private val loop: Job

    init {
        main.addListener(mainL)
        ext.addListener(extL)
        mainEnv.owner = this
        hold(true) // a imagem espera o som entrar
        main.volume = 0f
        mainAudio(false)
        // O som de fora já é decodificado para tocar, e medir custa pouco. Com o histórico dele pronto, o ajuste pedido
        // depois de um tempo só precisa ouvir o som do vídeo.
        extEnv.listening = true
        ext.seekTo(target().coerceAtLeast(0L))
        ext.playWhenReady = false
        loop = scope.launch {
            // O som do vídeo solta o decodificador e a saída antes de o outro abrir os dele.
            var waited = 0
            while (C.TRACK_TYPE_AUDIO in main.trackSelectionParameters.disabledTrackTypes &&
                main.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO) && waited < 1_000) { delay(50); waited += 50 }
            ext.prepare()
            val t0 = now()
            while (isActive && !dead) {
                if (!ready && now() - t0 > 60_000) {
                    fail(EXT_AUDIO_FAILED)
                    break
                }
                tick()
                delay(200)
            }
        }
    }

    private fun tick() {
        if (!ready) return
        // O som de fora está reabrindo. Nada de medir nem de segurar a imagem até ele voltar.
        if (switching) { follow(); return }
        if (held) {
            follow()
            // O som já está pronto (ou acabou) e o aviso disso se perdeu.
            if (ext.playbackState != Player.STATE_BUFFERING) hold(false)
            // O som não voltou. A imagem não fica parada para sempre.
            else if (now() - heldAt > 30_000) fail(EXT_AUDIO_FAILED)
            return
        }
        // Imagem tocando e o som travou carregando depois de um pulo feito com o vídeo parado.
        if (main.isPlaying && ext.playbackState == Player.STATE_BUFFERING) { hold(true); return }
        if (!follow()) {
            if (target() < 0 && ext.currentPosition > 0) ext.seekTo(0)
            return
        }
        if (!ext.isPlaying || now() - startedAt < 2_000) return
        // Som que vai codificado direto ao receptor não muda de velocidade, e a imagem fica na dele.
        val speed = if (extEnv.blocked != null) 1f else baseSpeed()
        if (ext.playbackParameters.speed != speed) ext.setPlaybackSpeed(speed)
        errs[errCount % errs.size] = ext.currentPosition - target()
        if (++errCount < errs.size) return
        val err = errs.sorted()[errs.size / 2]
        if (jumped) {
            // Primeira medida depois de um pulo. O que faltou é o tempo que o som leva para voltar a sair.
            jumped = false
            if (abs(err) < 600) lead = (lead - err / 2).coerceIn(0L, 1_000L)
        }
        val fix = imageSpeed(err, speed)
        if (fix == null) {
            android.util.Log.i("ExtAudio", "deriva $err ms (medidas de ${errs.min()} a ${errs.max()}), o som pula com $lead ms de antecipação")
            seekExt()
            return
        }
        if (main.playbackParameters.speed != fix) main.setPlaybackSpeed(fix)
    }

    /** Novo atraso. Chamado só depois que a pessoa para de mexer, para não cortar o som a cada toque. */
    fun setDelay(sec: Double) {
        val ms = (sec * 1000).roundToLong()
        if (ms == delayMs) return
        delayMs = ms
        // Ainda abrindo (o atraso veio da legenda). O tocador de fora já vai para o ponto certo e carrega uma vez só.
        if (ready) seekExt() else ext.seekTo(target().coerceAtLeast(0L))
    }

    /**
     * O ajuste sozinho vai comparar os dois sons ([on]) ou terminou. O som do vídeo volta, mudo, só enquanto ele ouve.
     * Não volta quando vai codificado direto ao receptor (o app não ouve esse som, e ele tomaria a saída do outro),
     * nem depois de ter falhado junto com o de fora neste aparelho.
     */
    fun listen(on: Boolean) {
        if (dead) return
        // Fim da escuta (ou do pedido que não chegou a ouvir). O que saía decodificado volta ao normal.
        if (!on && decoding) undoDecode()
        if (listening == on) return
        if (on && (deaf || mainEnv.blocked != null)) return
        listening = on
        mainEnv.listening = on
        mainAudio(on)
    }

    /**
     * Remux. Pede que os sons que vão codificados direto ao receptor saiam decodificados pelo aparelho enquanto o ajuste
     * ouve, e espera os dois lados abrirem em PCM por até [timeoutMs]. Só pede com decodificador no aparelho para a
     * dublagem e para ao menos uma faixa do vídeo, e com o vídeo em arquivo direto quando o som dele é um dos que vão
     * direto (em HLS e DASH religar a faixa pararia a imagem). Devolve false quando não deu, e aí tudo volta como estava.
     * O fim da escuta ([listen] desligando) ou o [release] desfazem o pedido.
     */
    suspend fun decode(timeoutMs: Long = 10_000): Boolean {
        switchJob?.join() // o som de fora ainda voltava de um pedido anterior
        if (dead || deaf) return false
        if (!decoding) { mainPcm = false; extPcm = false }
        // Lado que já está no pedido não reabre de novo. O som que abriu direto ao receptor depois do pedido (o renderer
        // já tinha decidido antes) entra nele agora.
        val mainPass = mainEnv.blocked == SYNC_PASSTHROUGH && !mainPcm
        val extPass = extEnv.blocked == SYNC_PASSTHROUGH && !extPcm
        if (!mainPass && !extPass) return false
        if ((!mainPass && mainEnv.blocked != null) || (!extPass && extEnv.blocked != null) || (mainPass && adaptive())) return false
        val tracks = main.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> List(g.length) { g.getTrackFormat(it) } }
        if (!canDecodeBoth(ext.audioFormat, tracks, ::hasDecoder)) {
            android.util.Log.i("ExtAudio", "sem decodificador para a dublagem (${ext.audioFormat?.sampleMimeType}) ou para o vídeo, fica o aviso")
            return false
        }
        android.util.Log.i("ExtAudio", "pede PCM (vídeo $mainPass, som de fora $extPass)")
        decoding = true; mainPcm = mainPcm || mainPass; extPcm = extPcm || extPass
        mainEnv.wantPcm = true; extEnv.wantPcm = true
        val extJob = if (extPass) switchExt() else null
        if (mainPass) {
            // Faixa escolhida à mão que o aparelho não decodifica sai durante a escuta. O seletor pega uma que decodifica.
            val pick = main.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
            if (pick != null && !decodable(pick.mediaTrackGroup.getFormat(pick.trackIndices.firstOrNull() ?: 0), ::hasDecoder)) {
                savedOverride = pick
                main.trackSelectionParameters = main.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
            }
            reopen(main) { decoding && !dead }
        }
        val t0 = now()
        while (decoding && !dead && now() - t0 < timeoutMs) {
            if (mainEnv.blocked == null && extEnv.blocked == null && extJob?.isActive != true) {
                android.util.Log.i("ExtAudio", "os dois sons saem decodificados em ${now() - t0} ms")
                return true
            }
            delay(100)
        }
        if (decoding && !dead) {
            android.util.Log.i("ExtAudio", "o som não abriu em PCM a tempo (vídeo ${mainEnv.blocked == null}, som de fora ${extEnv.blocked == null})")
            undoDecode()
        }
        return false
    }

    /** Desliga o pedido de PCM. A faixa escolhida à mão volta, e o som do vídeo vai direto ao receptor quando religar. */
    private fun endDecode() {
        if (!decoding) return
        decoding = false
        mainEnv.wantPcm = false; extEnv.wantPcm = false
        savedOverride?.let { main.trackSelectionParameters = main.trackSelectionParameters.buildUpon().setOverrideForType(it).build() }
        savedOverride = null
        // O ouvido do vídeo diria PCM até a faixa religar, e religada ela volta direto ao receptor.
        if (mainPcm) mainEnv.blocked = SYNC_PASSTHROUGH
        android.util.Log.i("ExtAudio", "pedido de PCM desligado")
    }

    /** Fim do pedido com os tocadores vivos. O som de fora reabre para voltar ao receptor e o do vídeo desliga como antes. */
    private fun undoDecode() {
        val extToo = extPcm
        endDecode()
        if (!listening) mainAudio(false)
        if (extToo) switchExt()
    }

    /**
     * Erro do tocador do vídeo. Devolve true quando foi o som dele, que tinha voltado para o ajuste sozinho ouvir e
     * não abriu (aparelho que não toca os dois de uma vez). O som do vídeo sai de novo e a imagem segue do mesmo ponto.
     */
    fun mainAudioFailed(error: androidx.media3.common.PlaybackException): Boolean {
        val renderer = (error as? ExoPlaybackException)?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
        if (dead || !(listening || decoding) || !MimeTypes.isAudio(renderer?.rendererFormat?.sampleMimeType)) return false
        android.util.Log.i("ExtAudio", "o som do vídeo não abriu junto com o de fora (${error.errorCodeName})")
        deaf = true
        listen(false)
        mainEnv.blocked = SYNC_ONE_AUDIO
        main.prepare()
        return true
    }

    private fun fail(msg: String) {
        if (dead) return
        android.util.Log.i("ExtAudio", "falhou $msg")
        release()
        onError(msg)
    }

    /** Desliga o som da outra fonte e devolve o som original, na velocidade escolhida. */
    fun release() {
        if (dead) return
        dead = true
        loop.cancel()
        switchJob?.cancel()
        main.removeListener(mainL)
        ext.removeListener(extL)
        runCatching { ext.release() }
        mainEnv.listening = false
        // O som do vídeo que decodificava para o ajuste ouvir volta a ir direto ao receptor. Religar agora seria uma
        // seleção igual à de agora, então a faixa reabre, e só se nenhum outro som de fora entrou nesse meio tempo.
        val reopenMain = mainPcm && decoding && C.TRACK_TYPE_AUDIO !in main.trackSelectionParameters.disabledTrackTypes
        endDecode()
        if (mainEnv.owner === this) mainEnv.owner = null
        main.setPlaybackSpeed(baseSpeed())
        if (reopenMain) scope.launch { runCatching { reopen(main) { mainEnv.owner == null } } } else mainAudio(true)
        main.volume = 1f
        if (held) { held = false; if (resumeMain) main.playWhenReady = true; resumeMain = false; onHold(false) }
    }
}

private const val EXT_AUDIO_FAILED = "Não deu para usar o som dessa fonte. Voltou o som original."

/** Aviso de quando o som sai codificado para o receptor e não passa PCM pelo app. */
internal const val SYNC_PASSTHROUGH = "O som vai codificado direto para o receptor, então não dá para comparar. Ajuste com os botões."

/** O aparelho decodifica [f] ([decodes] olha a lista de decodificadores). PCM não precisa de decodificador. */
internal fun decodable(f: Format?, decodes: (Format) -> Boolean): Boolean =
    f?.sampleMimeType != null && (f.sampleMimeType == MimeTypes.AUDIO_RAW || decodes(f))

/**
 * O aparelho decodifica o som da dublagem ([dub]) e ao menos uma faixa de som do vídeo ([main]). Sem um dos lados o
 * ajuste não pede PCM, e assim a dublagem nunca fica muda por causa dele.
 */
internal fun canDecodeBoth(dub: Format?, main: List<Format>, decodes: (Format) -> Boolean): Boolean =
    decodable(dub, decodes) && main.any { decodable(it, decodes) }

/** Decodificador do aparelho para [f], pela mesma busca do renderer de som (E-AC3 com Atmos cai no de E-AC3). */
@OptIn(UnstableApi::class)
private fun hasDecoder(f: Format): Boolean = runCatching {
    MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, f, false, false).isNotEmpty()
}.getOrDefault(false)

/** Aviso de quando o aparelho não abre o som do vídeo junto com o de fora, e por isso o ajuste não tem o que comparar. */
internal const val SYNC_ONE_AUDIO = "Este aparelho não toca os dois áudios ao mesmo tempo, então não dá para comparar. Ajuste com os botões."

/**
 * Ouvido do ajuste sozinho. Enquanto o ajuste ouve ([SyncEnvelope.listening]), passa o PCM decodificado pelo
 * [EnvelopeMeter] antes de tocar, com o tempo de mídia de cada pedaço. Fora disso o som passa direto, sem conta
 * nenhuma por amostra. Som que sai codificado para o receptor (AC3 direto pela HDMI) não tem PCM, e aí o histórico
 * fica bloqueado e vale o ajuste à mão.
 */
@OptIn(UnstableApi::class)
internal class EnvelopeSink(sink: AudioSink, private val env: SyncEnvelope) : ForwardingAudioSink(sink) {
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

    // Com o pedido de PCM ([SyncEnvelope.wantPcm]) o som codificado não é aceito. O renderer pergunta aqui ao abrir o
    // som (shouldUseBypass) e, ouvindo não, abre o decodificador do aparelho no lugar de mandar direto ao receptor.
    override fun supportsFormat(format: Format): Boolean = !refuses(format) && super.supportsFormat(format)

    override fun getFormatSupport(format: Format): Int =
        if (refuses(format)) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)

    private fun refuses(format: Format) = env.wantPcm && format.sampleMimeType != MimeTypes.AUDIO_RAW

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
                    if (env.listening) meter.feed(buffer.duplicate().apply { position(position() + skip * frameBytes) }.slice(), trimStartUs)
                    trimStartUs = -1L
                }
            } else if (trimStartUs >= 0) {
                // O corte acabou junto com um pedaço. Este é o primeiro que toca, no tempo do começo.
                if (env.listening) meter.feed(buffer, trimStartUs)
                trimStartUs = -1L
            } else if (env.listening) meter.feed(buffer, us)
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

/**
 * Fábrica do tocador com o ouvido do ajuste sozinho, gravando em [env], e os ajustes de som (AudioFxProcessor). O som que vai
 * direto ao receptor (passthrough de AC3, E-AC3, DTS) não passa pelo processador, e o painel avisa. Forçar a decodificação
 * deixaria mudo o DTS e o TrueHD nos aparelhos sem decodificador para eles (o app não leva decodificador de software).
 */
@OptIn(UnstableApi::class)
internal fun envelopeRenderers(context: android.content.Context, env: SyncEnvelope): DefaultRenderersFactory =
    object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(AudioFxProcessor()))
                .build().let { testSinkWrap?.invoke(it) ?: it }.let { EnvelopeSink(it, env) }
    }.setEnableDecoderFallback(true)

/** Só para a prova no emulador (debug). Troca a saída de som por uma que finge receptor. Fora disso fica null. */
@Volatile internal var testSinkWrap: ((AudioSink) -> AudioSink)? = null

/**
 * Extratores do tocador do som de outra fonte. Guardam só o som. A imagem e a legenda do arquivo continuam sendo
 * lidas, porque vêm intercaladas com o som, mas são jogadas fora na hora. Guardadas, elas enchiam a memória do tocador
 * (13 MB dão poucos segundos de um filme), sobrava quase nada de som à frente e a imagem parava a cada soluço da rede.
 */
@OptIn(UnstableApi::class)
internal fun audioOnlyExtractors(): ExtractorsFactory {
    val all = DefaultExtractorsFactory()
    fun only(list: Array<Extractor>): Array<Extractor> = Array(list.size) { AudioOnlyExtractor(list[it]) }
    return object : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = only(all.createExtractors())
        override fun createExtractors(uri: android.net.Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            only(all.createExtractors(uri, responseHeaders))
    }
}

@OptIn(UnstableApi::class)
private class AudioOnlyExtractor(inner: Extractor) : ForwardingExtractor(inner) {
    override fun init(output: ExtractorOutput) = super.init(object : ForwardingExtractorOutput(output) {
        override fun track(id: Int, type: Int): TrackOutput =
            if (type == C.TRACK_TYPE_AUDIO) super.track(id, type) else DiscardingTrackOutput()
    })
}

/** Reserva do tocador do som de outra fonte. Meio minuto de som à frente (poucos MB, já que só o som é guardado). */
@OptIn(UnstableApi::class)
internal fun extAudioLoadControl(): DefaultLoadControl =
    DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 30_000, 1_000, 2_000).build()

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
