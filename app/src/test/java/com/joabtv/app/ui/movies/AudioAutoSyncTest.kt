package com.joabtv.app.ui.movies

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Ajuste sozinho do som de outra fonte com sinais feitos aqui. A trilha de música e efeitos é a
 * mesma nos dois lados e a fala muda (dublagem contra original). A bateria maior, com ffmpeg,
 * AC3, E-AC3, MP3 e Opus, ficou fora do repositório por causa do tamanho dos arquivos.
 */
class AudioAutoSyncTest {

    /** Batidas graves e estalos com ruído em tempos sorteados, como efeitos de um filme. */
    private class Effects(seed: Int, seconds: Double) {
        val events = Random(seed).let { r ->
            val out = mutableListOf<DoubleArray>()
            var t = 0.0
            while (t < seconds) {
                t += 0.1 + r.nextDouble() * 0.6
                out += doubleArrayOf(t, if (r.nextBoolean()) 1.0 else 0.0, 0.2 + r.nextDouble() * 0.8)
            }
            out
        }

        /** Trilha em [rate] Hz a partir de [from] s. O ruído muda com a taxa, só a energia fica igual. */
        fun render(rate: Int, from: Double, seconds: Double, seed: Int): DoubleArray {
            val out = DoubleArray((seconds * rate).toInt())
            val noise = Random(seed)
            for (e in events) {
                val start = ((e[0] - from) * rate).toInt()
                val len = (0.4 * rate).toInt()
                for (i in 0 until len) {
                    val at = start + i
                    if (at < 0 || at >= out.size) continue
                    val t = i.toDouble() / rate
                    out[at] += if (e[1] > 0) e[2] * 0.5 * sin(2 * PI * 55 * t) * exp(-t * 9)
                    else e[2] * 0.3 * (noise.nextDouble() * 2 - 1) * exp(-t * 35)
                }
            }
            return out
        }
    }

    /** Fala inventada. Sílabas de tons entre 200 e 2500 Hz e um chiado de vez em quando. */
    private fun speech(rate: Int, seconds: Double, seed: Int): DoubleArray {
        val r = Random(seed)
        val out = DoubleArray((seconds * rate).toInt())
        var t = 0.0
        while (t < seconds) {
            val len = 0.12 + r.nextDouble() * 0.2
            val f = 200 + r.nextDouble() * 2300
            val hiss = r.nextDouble() < 0.2
            val a = (t * rate).toInt()
            for (i in 0 until (len * rate).toInt()) {
                val at = a + i
                if (at >= out.size) break
                val x = i.toDouble() / rate
                val env = sin(PI * x / len)
                out[at] += env * 0.25 * (if (hiss) (r.nextDouble() * 2 - 1) * 0.3 else sin(2 * PI * f * x) + 0.5 * sin(4 * PI * f * x))
            }
            t += len + if (r.nextDouble() < 0.3) 0.4 + r.nextDouble() else 0.05
        }
        return out
    }

    /** PCM intercalado de [channels] canais. No 5.1 a fala vai no centro e a trilha nos outros. */
    private fun pcm(me: DoubleArray, voice: DoubleArray, channels: Int, float: Boolean, gain: Double): ByteBuffer {
        val bytes = if (float) 4 else 2
        val b = ByteBuffer.allocate(me.size * channels * bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (i in me.indices) for (c in 0 until channels) {
            val s = gain * when {
                channels >= 6 && c == 2 -> voice[i]
                channels >= 6 -> me[i]
                else -> me[i] + voice[i]
            }
            if (float) b.putFloat(s.toFloat()) else b.putShort((s.coerceIn(-1.0, 1.0) * 32767).toInt().toShort())
        }
        b.flip()
        return b
    }

    /** Passa o PCM pelo medidor em pedaços, como o tocador faz, a partir do tempo [fromSec]. */
    private fun play(env: SyncEnvelope, buf: ByteBuffer, rate: Int, channels: Int, float: Boolean, fromSec: Double) {
        val meter = EnvelopeMeter(env)
        meter.configure(rate, channels, if (float) 4 else 2, float, 2)
        val step = channels * if (float) 4 else 2
        var i = 0
        val frames = buf.limit() / step
        val startSample = (fromSec * rate).toLong()
        while (i < frames) {
            val n = minOf(1024, frames - i)
            val part = buf.duplicate().apply { position(i * step); limit((i + n) * step) }.slice().order(ByteOrder.LITTLE_ENDIAN)
            val us = (startSample + i) * 1_000_000 / rate
            meter.feed(part, us)
            meter.feed(part, us) // o mesmo pedaço de novo, como quando a saída está cheia
            i += n
        }
    }

    @Test
    fun `acha o corte da dublagem com taxa ganho canais e fala diferentes`() {
        val me = Effects(1, 120.0)
        val main = SyncEnvelope(MAIN_SYNC_FRAMES)
        val ext = SyncEnvelope(EXT_SYNC_FRAMES)
        // Vídeo original em 48 kHz estéreo, 16 bits, tocando de 20 a 80 s.
        play(main, pcm(me.render(48_000, 20.0, 60.0, 5), speech(48_000, 60.0, 7), 2, false, 1.0), 48_000, 2, false, 20.0)
        // Dublagem sem os primeiros 7,35 s, em 44,1 kHz 5.1 com ponto flutuante e 6 dB mais baixa.
        // Ela toca de 20 a 80 s no tempo dela, e o que ela tem em 20 s o vídeo tem em 27,35 s.
        play(ext, pcm(me.render(44_100, 27.35, 60.0, 9), speech(44_100, 60.0, 11), 6, true, 0.5), 44_100, 6, true, 20.0)
        val t = System.nanoTime()
        val g = AudioDelayFinder().find(main, ext)
        println("corte 7,35 s achou ${g?.delaySec} z=${g?.z} gap=${g?.gap} em ${(System.nanoTime() - t) / 1_000_000} ms")
        assertNotNull(g)
        assertTrue("confiança baixa $g", g!!.sure)
        assertEquals(7.35, g.delaySec, 0.005)
        // Positivo é som atrasado, que é o que a barra mostra para esse caso.
        assertEquals("Som atrasado 7,35 s", audioDelayLabel(Math.round(g.delaySec * 100) / 100.0))
    }

    @Test
    fun `abertura a mais na outra fonte da atraso negativo`() {
        val me = Effects(2, 140.0)
        val main = SyncEnvelope(MAIN_SYNC_FRAMES)
        val ext = SyncEnvelope(EXT_SYNC_FRAMES)
        play(main, pcm(me.render(48_000, 30.0, 60.0, 3), speech(48_000, 60.0, 4), 2, false, 1.0), 48_000, 2, false, 30.0)
        // Mono com 12,62 s de vinheta antes do filme. O que ela tem em 40 s o vídeo tem em 27,38 s.
        play(ext, pcm(me.render(48_000, 40.0 - 12.62, 50.0, 6), speech(48_000, 50.0, 8), 1, false, 0.8), 48_000, 1, false, 40.0)
        val g = AudioDelayFinder().find(main, ext)
        println("vinheta 12,62 s achou ${g?.delaySec} z=${g?.z} gap=${g?.gap}")
        assertTrue("confiança baixa $g", g!!.sure)
        assertEquals(-12.62, g.delaySec, 0.005)
    }

    @Test
    fun `recusa quando os dois audios nao tem nada em comum`() {
        val main = SyncEnvelope(MAIN_SYNC_FRAMES)
        val ext = SyncEnvelope(EXT_SYNC_FRAMES)
        play(main, pcm(Effects(1, 100.0).render(48_000, 0.0, 90.0, 5), speech(48_000, 90.0, 7), 2, false, 1.0), 48_000, 2, false, 0.0)
        play(ext, pcm(Effects(99, 100.0).render(48_000, 30.0, 60.0, 9), speech(48_000, 60.0, 13), 2, false, 1.0), 48_000, 2, false, 30.0)
        val g = AudioDelayFinder().find(main, ext)
        println("filmes diferentes z=${g?.z} gap=${g?.gap}")
        assertFalse("aceitou dois áudios diferentes $g", g?.sure == true)
    }

    @Test
    fun `pista da legenda acha com menos som e nao muda o atraso`() {
        val me = Effects(1, 120.0)
        val main = SyncEnvelope(MAIN_SYNC_FRAMES)
        val ext = SyncEnvelope(EXT_SYNC_FRAMES)
        // A legenda já pôs o som no lugar (7,35 s) e os dois lados tocaram os mesmos 12 s.
        play(main, pcm(me.render(48_000, 20.0, 12.0, 5), speech(48_000, 12.0, 7), 2, false, 1.0), 48_000, 2, false, 20.0)
        play(ext, pcm(me.render(44_100, 20.0, 12.0, 9), speech(44_100, 12.0, 11), 6, true, 0.5), 44_100, 6, true, 20.0 - 7.35)
        val finder = AudioDelayFinder()
        // A busca inteira pede 15 s em comum.
        assertNull("sem a pista, 12 s não bastam", finder.find(main, ext))
        val g = finder.find(main, ext, 7.3)
        println("pista da legenda achou ${g?.delaySec} z=${g?.z} gap=${g?.gap}")
        assertTrue("com a pista, 12 s bastam $g", g != null && g.sure)
        assertEquals(7.35, g!!.delaySec, 0.005)
        assertFalse("pista a 3 s do atraso certo não passa", finder.find(main, ext, 10.5)?.sure == true)
        assertNull("pista sem som em comum não responde", finder.find(main, ext, 40.0))
    }

    @Test
    fun `historico guarda o quadro mais novo e deixa buraco no que nao tocou`() {
        val env = SyncEnvelope(10)
        env.put(5, 1f, 1f, 1f); env.put(6, 2f, 2f, 2f); env.put(9, 3f, 3f, 3f)
        env.put(5, 4f, 4f, 4f) // voltou e tocou o quadro 5 de novo
        val w = env.window(0, 100)!!
        assertEquals(5, w.start)
        assertEquals(listOf(true, true, false, false, true), w.mask.toList())
        assertEquals(4f, w.v[0])
        assertEquals(5, env.last()) // o último gravado é onde o tocador está
        // A volta grava por cima dos mais velhos quando enche.
        repeat(10) { env.put(100 + it, 0f, 0f, 0f) }
        assertEquals(100, env.window(0, 1000)!!.start)
    }

    @Test
    fun `pulo no meio recomeca no quadro certo`() {
        val env = SyncEnvelope(1000)
        val meter = EnvelopeMeter(env)
        meter.configure(48_000, 2, 2, false, -1)
        val chunk = ByteBuffer.allocate(4800 * 4).order(ByteOrder.LITTLE_ENDIAN) // 0,1 s de silêncio
        meter.feed(chunk.duplicate(), 1_000_000)
        meter.reset() // pulo para 30 s
        meter.feed(chunk.duplicate(), 30_000_000)
        val w = env.window(0, 10_000)!!
        // O primeiro quadro de cada trecho serve para o filtro assentar e o último ainda espera o resto,
        // então ficam 8 quadros de cada trecho de 10.
        assertEquals(101, w.start)
        assertEquals(16, w.mask.count { it })
        assertEquals(3008, env.last())
    }
}
