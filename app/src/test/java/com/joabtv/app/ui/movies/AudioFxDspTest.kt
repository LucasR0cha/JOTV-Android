package com.joabtv.app.ui.movies

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Ajustes de som do player. Cada regra quebra o teste se o processamento mudar de comportamento. */
class AudioFxDspTest {
    private val sr = 48000

    /** Seno intercalado nos dois canais, amplitude [amp], [sec] segundos. */
    private fun tone(amp: Float, sec: Double = 1.0, freq: Double = 440.0, channels: Int = 2): FloatArray {
        val frames = (sr * sec).toInt()
        return FloatArray(frames * channels) { i -> (amp * sin(2 * PI * freq * (i / channels) / sr)).toFloat() }
    }
    private fun peak(buf: FloatArray, from: Int = 0) = (from until buf.size).maxOf { abs(buf[it]) }
    private fun run(buf: FloatArray, fx: AudioFxSettings, channels: Int = 2) = buf.also { AudioFxDsp(sr, channels).process(it, it.size / channels, fx) }

    @Test
    fun padraoNaoMexeNoSom() {
        val ref = tone(0.3f)
        assertArrayEquals(ref, run(ref.copyOf(), AudioFxSettings()), 0f)
        assertArrayEquals(ref, run(ref.copyOf(), AudioFxSettings(limiter = false)), 0f)
    }

    @Test
    fun amplificacaoSobeOVolume() {
        val out = run(tone(0.2f), AudioFxSettings(boost = 200))
        assertEquals(0.4, peak(out).toDouble(), 0.01)
    }

    @Test
    fun limitadorSeguraOsPicos() {
        val out = run(tone(0.8f), AudioFxSettings(boost = 200))
        assertTrue("pico ${peak(out)}", peak(out) <= AudioFxDsp.CEILING + 1e-3)
        val semLimite = run(tone(0.8f), AudioFxSettings(boost = 200, limiter = false))
        assertEquals("sem limitador o pico corta no teto digital", 1.0, peak(semLimite).toDouble(), 1e-6)
    }

    @Test
    fun modoNoturnoDiminuiADiferencaEntreAltoEBaixo() {
        val fx = AudioFxSettings(night = true, limiter = false)
        val alto = peak(run(tone(0.9f), fx), 2 * sr / 2)
        val baixo = peak(run(tone(0.02f), fx), 2 * sr / 2)
        // Sem processamento a razão é 45. O compressor 4:1 encolhe essa distância.
        assertTrue("razão ${alto / baixo}", alto / baixo < 20)
    }

    @Test
    fun normalizacaoSobeSomBaixoDevagar() {
        val out = run(tone(0.02f, sec = 12.0), AudioFxSettings(normalize = true, limiter = false))
        val inicio = peak(out.copyOfRange(0, 2 * sr / 10))
        val fim = peak(out, out.size - 2 * sr)
        assertTrue("início $inicio", inicio < 0.03)
        assertTrue("fim $fim", fim > 0.06)
    }

    @Test
    fun realceDeDialogosMexeSoNoMeioDoEstereo() {
        // Esquerdo e direito opostos são só lado (nada no meio). O realce não deve mexer.
        val frames = sr / 2
        val lado = FloatArray(frames * 2) { i -> val v = (0.3 * sin(2 * PI * 2200 * (i / 2) / sr)).toFloat(); if (i % 2 == 0) v else -v }
        val out = run(lado.copyOf(), AudioFxSettings(dialog = true, limiter = false))
        assertArrayEquals(lado, out, 1e-5f)
        // Voz no meio, em 2,2 kHz, sobe uns 6 dB.
        val meio = run(tone(0.1f, freq = 2200.0), AudioFxSettings(dialog = true, limiter = false))
        assertEquals(0.2, peak(meio, meio.size / 2).toDouble(), 0.03)
    }

    @Test
    fun escolhaGravadaVoltaIgual() {
        val fx = AudioFxSettings(boost = 175, normalize = true, dialog = false, night = true, limiter = false)
        assertEquals(fx, AudioFxSettings.parse(fx.encode()))
        assertEquals(AudioFxSettings(), AudioFxSettings.parse("{\"boost\":900}"))
        assertEquals(AudioFxSettings(), AudioFxSettings.parse("lixo"))
    }
}
