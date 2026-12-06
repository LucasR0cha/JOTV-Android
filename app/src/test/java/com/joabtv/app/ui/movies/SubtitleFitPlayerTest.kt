package com.joabtv.app.ui.movies

import com.joabtv.app.data.local.SubSyncPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Parte do player da sincronia automática da legenda de fora. A conta mora no SubtitleSyncTest, aqui ficam a linha
// do atraso, os avisos, a chave do par, o arredondamento dos botões e o desenho com a velocidade corrigida.
class SubtitleFitPlayerTest {

    @Test
    fun `linha do atraso com velocidade corrigida`() {
        assertEquals("Sincronia original", subDelayLabel(0.0))
        assertEquals("Sincronia original", subDelayLabel(0.004))
        assertEquals("Velocidade corrigida", subDelayLabel(0.004, 1))
        // Abaixo de 0,05 s agora aparece, porque a conta acha atraso fino.
        assertEquals("Legenda atrasada 0,01 s", subDelayLabel(0.01))
        assertEquals("Legenda atrasada 2 s", subDelayLabel(2.0))
        assertEquals("Legenda adiantada 3,2 s", subDelayLabel(-3.2))
        assertEquals("Legenda atrasada 2,4 s", subDelayLabel(2.4))
        assertEquals("Legenda adiantada 1,25 s", subDelayLabel(-1.25))
        assertEquals("Legenda atrasada 0,8 s · velocidade corrigida", subDelayLabel(0.8, 4))
    }

    @Test
    fun `parentese dos avisos`() {
        assertEquals("atrasada 2,4 s", subSyncNote(2.4, 0))
        assertEquals("adiantada 1,25 s", subSyncNote(-1.25, 0))
        assertEquals("velocidade corrigida, atrasada 0,8 s", subSyncNote(0.8, 3))
        assertEquals("velocidade corrigida", subSyncNote(0.001, 1))
        assertEquals("sincronia original", subSyncNote(0.0, 0))
    }

    @Test
    fun `chave do par ignora o codigo do link da legenda`() {
        val sig = "FrostStream|Servidor Neon|1080p|Dublado"
        assertEquals("MOVIE:550:0:0|$sig|https://x/sub.srt", subPairKey("MOVIE", 550, 3, 7, sig, "https://x/sub.srt?token=abc#t"))
        assertEquals("SERIES:1399:2:5|s|https://y/a.vtt", subPairKey("SERIES", 1399, 2, 5, "s", "https://y/a.vtt#x"))
        assertEquals(subPairKey("MOVIE", 1, 0, 0, sig, "https://x/a.srt?t=1"), subPairKey("MOVIE", 1, 0, 0, sig, "https://x/a.srt?t=2"))
        assertNotEquals(subPairKey("SERIES", 1, 1, 1, sig, "u"), subPairKey("SERIES", 1, 1, 2, sig, "u"))
        assertNotEquals(subPairKey("MOVIE", 1, 0, 0, sig, "u"), subPairKey("MOVIE", 1, 0, 0, "outra", "u"))
    }

    @Test
    fun `botoes arredondam a centesimos`() {
        var d = 2.4
        repeat(3) { d = addDelay(d, 0.1) }
        assertEquals(2.7, d, 0.0)
        // Valor achado pela conta vem em milésimos, e o primeiro toque passa para centésimos.
        assertEquals(1.9, addDelay(1.803, 0.1), 0.0)
        assertEquals(-0.5, addDelay(-0.003, -0.5), 0.0)
        assertEquals(0.15, addDelay(0.25, -0.1), 0.0)
    }

    @Test
    fun `guarda no maximo 200 pares, os mais recentes`() {
        val all = (1..205).associate { "MOVIE:$it:0:0|s|u" to SubSyncPick(1.0, 0, it.toLong()) }
        val kept = keepNewest(all, 200) { it.at }
        assertEquals(200, kept.size)
        assertTrue("MOVIE:205:0:0|s|u" in kept && "MOVIE:5:0:0|s|u" !in kept && "MOVIE:6:0:0|s|u" in kept)
    }

    @Test
    fun `desenho com atraso e velocidade`() {
        // Caso 1 do contrato. Com atraso 2, a fala de horário 100,0 da legenda aparece em 102,0.
        val b = listOf(SubCue(100_000, 101_000, "B"))
        assertEquals("", cueAt(b, 101_999, 2_000))
        assertEquals("B", cueAt(b, 102_000, 2_000))
        // Legenda de 24 num vídeo de 23,976. A fala de 100,0 s aparece em 100,1 s.
        val a = listOf(SubCue(100_000, 102_000, "A"))
        val r1 = SubtitleSync.ratio(1)
        assertEquals("", cueAt(a, 100_050, 0, r1))
        assertEquals("A", cueAt(a, 100_150, 0, r1))
        assertEquals("", cueAt(a, 102_050, 2_000, r1))
        assertEquals("A", cueAt(a, 102_150, 2_000, r1))
        // Legenda de 25 num vídeo de 23,976. A fala de 3600 s aparece em 3753,75 s.
        val c = listOf(SubCue(3_600_000, 3_602_000, "C"))
        val r4 = SubtitleSync.ratio(4)
        assertEquals("", cueAt(c, 3_600_500, 0, r4))
        assertEquals("C", cueAt(c, 3_754_000, 0, r4))
        // Velocidade da lista desconhecida vale como a do vídeo.
        assertEquals(1.0, SubtitleSync.ratio(99), 0.0)
    }
}
