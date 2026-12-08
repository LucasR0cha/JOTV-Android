package com.joabtv.app.ui.movies

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ajuste sozinho em remux. O ouvido pede PCM durante a escuta e só pede quando o aparelho decodifica os dois lados. */
class RemuxPcmTest {

    /** Saída falsa que aceita tudo direto, como um aparelho ligado a receptor. */
    private fun receiver(): AudioSink = java.lang.reflect.Proxy.newProxyInstance(
        AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "supportsFormat" -> true
            "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            else -> null
        }
    } as AudioSink

    private fun coded(mime: String) = Format.Builder().setSampleMimeType(mime).setChannelCount(6).setSampleRate(48_000).build()
    private val pcm = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
        .setChannelCount(2).setSampleRate(48_000).build()

    @Test
    fun comPedidoDePcmOOuvidoRecusaSomCodificado() {
        val env = SyncEnvelope(10)
        val sink = EnvelopeSink(receiver(), env)
        env.wantPcm = true
        for (mime in listOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS_HD)) {
            assertFalse(mime, sink.supportsFormat(coded(mime)))
            assertEquals(mime, AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(coded(mime)))
        }
        assertTrue(sink.supportsFormat(pcm))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(pcm))
    }

    @Test
    fun semPedidoOSomCodificadoPassaDireto() {
        val env = SyncEnvelope(10)
        val sink = EnvelopeSink(receiver(), env)
        assertTrue(sink.supportsFormat(coded(MimeTypes.AUDIO_AC3)))
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(coded(MimeTypes.AUDIO_AC3)))
        // O pedido desligado depois da escuta devolve o modo normal.
        env.wantPcm = true
        env.wantPcm = false
        assertTrue(sink.supportsFormat(coded(MimeTypes.AUDIO_E_AC3)))
    }

    /** Aparelho com AC3, E-AC3 e AAC, sem TrueHD e sem DTS. */
    private val decoders = setOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AAC)
    private val decodes = { f: Format -> f.sampleMimeType in decoders }

    @Test
    fun videoComFaixaAc3ExtraAlemDoTrueHdPedePcm() {
        assertTrue(canDecodeBoth(coded(MimeTypes.AUDIO_AC3), listOf(coded(MimeTypes.AUDIO_TRUEHD), coded(MimeTypes.AUDIO_AC3)), decodes))
    }

    @Test
    fun videoSoComTrueHdNaoPedePcm() {
        assertFalse(canDecodeBoth(coded(MimeTypes.AUDIO_E_AC3), listOf(coded(MimeTypes.AUDIO_TRUEHD)), decodes))
    }

    @Test
    fun dublagemDtsSemDecodificadorNaoPedePcm() {
        assertFalse(canDecodeBoth(coded(MimeTypes.AUDIO_DTS), listOf(coded(MimeTypes.AUDIO_AC3)), decodes))
        // Sem saber o som da dublagem também não pede.
        assertFalse(canDecodeBoth(null, listOf(coded(MimeTypes.AUDIO_AC3)), decodes))
    }

    @Test
    fun pcmNoArquivoNaoPrecisaDeDecodificador() {
        assertTrue(canDecodeBoth(pcm, listOf(coded(MimeTypes.AUDIO_TRUEHD), pcm), decodes))
        assertFalse(canDecodeBoth(coded(MimeTypes.AUDIO_AC3), emptyList(), decodes))
    }
}
