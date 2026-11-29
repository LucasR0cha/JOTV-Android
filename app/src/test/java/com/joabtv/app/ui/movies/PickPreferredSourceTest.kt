package com.joabtv.app.ui.movies

import com.joabtv.app.data.remote.SourceFacts
import com.joabtv.app.data.remote.bestIndex

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Escolha da fonte ao trocar de episódio ou temporada.
 *
 * O que quebrou na prática: o player casava a fonte pelo RÓTULO, e o rótulo muda a cada
 * episódio (tamanho do arquivo, servidor sorteado). Nunca batia, caía no índice 0, e a fonte
 * escolhida ou fixada não acompanhava o episódio seguinte.
 */
class PickPreferredSourceTest {

    private fun src(addon: String, label: String) =
        SourceFacts("https://example.test/$addon/$label", addon, label, sourceQualityRank(label))

    private val novoEpisodio = listOf(
        src("Alfa", "1080p Dublado"),
        src("Beta", "720p Dublado"),
        src("Beta", "4K Dublado"),
        src("Gama", "1080p Legendado"),
    )

    @Test
    fun respeitaPreferenciaDeAddonMesmoComRotuloDiferente() {
        assertEquals(2, bestIndex(novoEpisodio, preferredAddon = "Beta", preferredQuality = 2160))
        assertEquals(2, bestIndex(novoEpisodio, preferredAddon = "Beta", preferredQuality = 1440))
        assertEquals(0, bestIndex(novoEpisodio, preferredAddon = "Outro", preferredQuality = 1080))
    }

    @Test
    fun limiteEIdiomaTambemValemNoProximoEpisodio() {
        assertEquals(1, bestIndex(novoEpisodio, 1080, "dub", preferredAddon = "Beta", preferredQuality = 2160))
        assertEquals(3, bestIndex(novoEpisodio, 1080, "leg", preferredAddon = "Beta"))
    }

    @Test
    fun `faixa de qualidade sai do rotulo`() {
        assertEquals(2160, sourceQualityRank("FrostStream 4K · Dublado"))
        assertEquals(2160, sourceQualityRank("UHD 2160p"))
        assertEquals(1080, sourceQualityRank("BestCine 1080p"))
        assertEquals(720, sourceQualityRank("Fonte HD"))
        assertEquals(0, sourceQualityRank("Servidor Athena"))
    }
}
