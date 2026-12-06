package com.joabtv.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Assistir pela ordem dos addons (sugestão da comunidade de 05/12/2026). O primeiro addon de Gerenciar addons é o
 * preferido, os seguintes são a reserva, e a qualidade máxima e o áudio continuam valendo antes da ordem. A escolha
 * antecipada espera os addons de cima responderem. Mesmas regras do tests/auto-pick-addon.test.cjs da web.
 */
class AutoPickByAddonTest {

    private fun src(addon: String, rank: Int, quality: Int, settled: Boolean = true, label: String = "Filme ${quality}p") =
        SourceFacts("https://$addon.test/$quality.mkv", addon, label, quality, addonRank = rank, addonSettled = settled)

    private val fav = src("Favorito", 0, 1080)
    private val second = src("Segundo", 1, 720)
    private val third = src("Terceiro", 2, 2160)

    @Test
    fun melhorQualidadeSegueComoPadrao() {
        assertEquals(2, bestIndex(listOf(fav, second, third)))
    }

    @Test
    fun ordemDosAddonsComecaPeloPreferido() {
        assertEquals(2, bestIndex(listOf(third, second, fav), byAddon = true))
        assertEquals(1, bestIndex(listOf(fav, src("Favorito", 0, 2160), second), byAddon = true))
    }

    @Test
    fun preferidoFalhouVaiParaOSegundoDaLista() {
        assertEquals(1, bestIndex(listOf(fav, second, third), failedAddons = setOf("Favorito"), byAddon = true) { it != 0 })
    }

    @Test
    fun qualidadeEAudioValemAntesDaOrdem() {
        assertEquals(1, bestIndex(listOf(fav, second, third), maxQuality = 720, byAddon = true))
        assertEquals(1, bestIndex(listOf(fav, src("Segundo", 1, 720, label = "Filme 720p Dublado")), audio = "dub", byAddon = true))
    }

    @Test
    fun escolhaAntecipadaEsperaOsAddonsDeCima() {
        assertEquals(-1, bestIndex(listOf(third.copy(addonSettled = false)), early = true, byAddon = true))
        assertEquals(0, bestIndex(listOf(fav.copy(addonSettled = true)), early = true, byAddon = true))
        assertEquals(0, bestIndex(listOf(third.copy(addonSettled = false)), early = true))
    }
}
