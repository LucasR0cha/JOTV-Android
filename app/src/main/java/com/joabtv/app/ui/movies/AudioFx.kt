package com.joabtv.app.ui.movies

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Ajustes de som do player (sugestão da comunidade de 05/12/2026). Mesmas escolhas e mesmos números da cadeia do Web Audio
 * das TVs (webos/src/js/audiofx.js) e do af do mpv no computador. Vale por perfil (PlatformPrefs.audioFx).
 */
data class AudioFxSettings(
    val boost: Int = 100,
    val normalize: Boolean = false,
    val dialog: Boolean = false,
    val night: Boolean = false,
    val limiter: Boolean = true,
) {
    /** Algum ajuste muda o som. O limitador sozinho só protege o que os outros sobem. */
    val active get() = boost > 100 || normalize || dialog || night

    val label get() = when {
        !active -> "Padrão"
        boost > 100 -> "$boost%"
        night -> "Noturno"
        dialog -> "Diálogos"
        else -> "Normalizado"
    }

    fun encode(): String = org.json.JSONObject().put("boost", boost).put("normalize", normalize).put("dialog", dialog)
        .put("night", night).put("limiter", limiter).toString()

    companion object {
        val BOOSTS = listOf(100, 125, 150, 175, 200)
        fun parse(raw: String?): AudioFxSettings = runCatching {
            val o = org.json.JSONObject(raw.orEmpty())
            AudioFxSettings(
                boost = o.optInt("boost", 100).takeIf { it in BOOSTS } ?: 100,
                normalize = o.optBoolean("normalize"), dialog = o.optBoolean("dialog"), night = o.optBoolean("night"),
                limiter = o.optBoolean("limiter", true),
            )
        }.getOrDefault(AudioFxSettings())
    }
}

/** Escolha em vigor, lida pelos processadores a cada pedaço de som. O player troca na hora pelo painel. */
object AudioFxState {
    @Volatile var settings = AudioFxSettings()
    /** Hora do último pedaço PCM que passou por um processador. Som que vai direto ao receptor (passthrough) não passa. */
    @Volatile var lastPcmAt = 0L
}

/** Filtro biquad (receitas do RBJ), um por canal. */
private class FxBiquad {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var z1 = 0.0; private var z2 = 0.0

    fun peaking(sr: Int, f: Double, q: Double, db: Double) = apply {
        val a = 10.0.pow(db / 40)
        val w = 2 * Math.PI * f / sr
        val alpha = kotlin.math.sin(w) / (2 * q)
        val c = kotlin.math.cos(w)
        set(1 + alpha * a, -2 * c, 1 - alpha * a, 1 + alpha / a, -2 * c, 1 - alpha / a)
    }

    fun lowShelf(sr: Int, f: Double, db: Double) = apply {
        val a = 10.0.pow(db / 40)
        val w = 2 * Math.PI * f / sr
        val c = kotlin.math.cos(w)
        val alpha = kotlin.math.sin(w) / 2 * sqrt(2.0)
        val k = 2 * sqrt(a) * alpha
        set(a * ((a + 1) - (a - 1) * c + k), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - k),
            (a + 1) + (a - 1) * c + k, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - k)
    }

    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0
    }

    fun run(x: Double): Double {
        val y = b0 * x + z1
        z1 = b1 * x - a1 * y + z2
        z2 = b2 * x - a2 * y
        return y
    }
}

/**
 * O processamento em si, sobre som intercalado em float (-1 a 1). Ordem igual à das TVs. Diálogos (graves -4 dB e médios
 * +6 dB em 2,2 kHz, só no centro do som), noturno (compressor 4:1 em -30 dB com +6 dB de compensação), normalização
 * (ganho que leva o volume médio a -20 dBFS devagar, de -6 a +12 dB), amplificação e limitador (teto em -1 dBFS).
 */
class AudioFxDsp(private val sampleRate: Int, private val channels: Int) {
    private val low = FxBiquad().lowShelf(sampleRate, 150.0, -4.0)
    private val mid = FxBiquad().peaking(sampleRate, 2200.0, 0.8, 6.0)
    private fun coef(sec: Double) = exp(-1.0 / (sec * sampleRate))
    private val compAttack = coef(0.01); private val compRelease = coef(0.25)
    private val rmsCoef = coef(3.0); private val agcCoef = coef(1.5); private val limRelease = coef(0.1)
    private var compEnv = 0.0
    private var meanSquare = 0.0
    private var agc = 1.0
    private var limGain = 1.0

    fun process(buf: FloatArray, frames: Int, fx: AudioFxSettings) {
        if (!fx.active || channels <= 0) return
        val boost = fx.boost / 100.0
        for (f in 0 until frames) {
            val at = f * channels
            if (fx.dialog) dialog(buf, at)
            var peak = 0.0
            var square = 0.0
            for (c in 0 until channels) { val x = buf[at + c].toDouble(); peak = max(peak, abs(x)); square += x * x }
            var gain = 1.0
            if (fx.night) {
                compEnv = if (peak > compEnv) compAttack * compEnv + (1 - compAttack) * peak else compRelease * compEnv + (1 - compRelease) * peak
                val level = 20 * log10(max(compEnv, 1e-9))
                if (level > -30.0) gain *= 10.0.pow(((-30.0 + (level + 30.0) / 4.0) - level) / 20)
                gain *= 2.0
            }
            if (fx.normalize) {
                meanSquare = rmsCoef * meanSquare + (1 - rmsCoef) * (square / channels) * gain * gain
                val rms = sqrt(meanSquare)
                // Silêncio não sobe o chiado.
                if (rms > 0.003) agc = agcCoef * agc + (1 - agcCoef) * min(4.0, max(0.5, 0.1 / rms))
                gain *= agc
            }
            gain *= boost
            if (fx.limiter) {
                val out = peak * gain * limGain
                limGain = if (out > CEILING) CEILING / (peak * gain) else min(1.0, limRelease * limGain + (1 - limRelease))
                gain *= limGain
            }
            for (c in 0 until channels) buf[at + c] = (buf[at + c] * gain).toFloat().coerceIn(-1f, 1f)
        }
    }

    /** Estéreo mexe só no meio (onde ficam as vozes), 5.1 só no canal central, mono no próprio canal. */
    private fun dialog(buf: FloatArray, at: Int) {
        when {
            channels == 1 -> buf[at] = mid.run(low.run(buf[at].toDouble())).toFloat()
            channels == 2 -> {
                val m = (buf[at] + buf[at + 1]) / 2.0
                val s = (buf[at] - buf[at + 1]) / 2.0
                val m2 = mid.run(low.run(m))
                buf[at] = (m2 + s).toFloat(); buf[at + 1] = (m2 - s).toFloat()
            }
            else -> buf[at + 2] = (mid.run(low.run(buf[at + 2].toDouble())) * 1.4).toFloat()
        }
    }

    companion object { const val CEILING = 0.89 }
}

/**
 * AudioProcessor do Media3 que aplica o [AudioFxDsp] no PCM de 16 bits ou float, sem mudar o formato. Fica sempre na
 * cadeia e, com tudo no padrão, só copia. Som que vai direto ao receptor (passthrough) não passa por aqui.
 */
@UnstableApi
class AudioFxProcessor : BaseAudioProcessor() {
    private var dsp: AudioFxDsp? = null
    private var work = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        dsp = AudioFxDsp(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        AudioFxState.lastPcmAt = System.currentTimeMillis()
        val out = replaceOutputBuffer(size)
        val fx = AudioFxState.settings
        val d = dsp
        if (!fx.active || d == null) { out.put(inputBuffer); out.flip(); return }
        val float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val n = if (float) size / 4 else size / 2
        if (work.size < n) work = FloatArray(n)
        val src = inputBuffer.order(ByteOrder.nativeOrder())
        for (i in 0 until n) work[i] = if (float) src.getFloat() else src.getShort() / 32768f
        d.process(work, n / inputAudioFormat.channelCount, fx)
        for (i in 0 until n) if (float) out.putFloat(work[i]) else out.putShort((work[i] * 32767f).toInt().toShort())
        out.flip()
    }

    override fun onReset() { dsp = null }
}
