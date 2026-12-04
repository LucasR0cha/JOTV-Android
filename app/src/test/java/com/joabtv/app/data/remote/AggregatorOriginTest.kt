package com.joabtv.app.data.remote

import com.joabtv.app.ui.movies.releaseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AggregatorOriginTest {
    @Test fun `addon de dentro do AIOStreams no formato padrao`() {
        assertEquals("Comet", aggregatorOrigin("[TB⚡] Comet 2160p"))
        assertEquals("Sootio", aggregatorOrigin("[TB⏳] Sootio 2160p"))
        assertEquals("Torrentio", aggregatorOrigin("[RD+] Torrentio\n4k"))
        assertEquals("MediaFusion", aggregatorOrigin("🔰 [TB] MediaFusion 1080p"))
    }

    @Test fun `addon de dentro no formatador com a peca do quebra-cabeca`() {
        assertEquals("Library", aggregatorOrigin("🔰 [TB] ⚡ • 🧩 Library +3 • 🟣 4K UHD"))
        assertEquals("Meteor", aggregatorOrigin("🔰 [TB] ⚡ • 🧩 Meteor +1 • 🟣 4K UHD • ₈₅₅₅₀"))
    }

    @Test fun `filtro junta o agregador numa pilula so e o cartao segue mostrando o addon de dentro`() {
        val aio = StremioStream("x", "https://a", addon = "AIOStreams", aggregator = true, origin = "Comet")
        val plain = StremioStream("x", "https://b", addon = "Torrentio")
        // Pedido de 03/12/2026. O filtro é por addon instalado, e o agregador não se abre nos addons de dentro.
        assertEquals("AIOStreams", aio.filterAddon)
        assertEquals("Torrentio", plain.filterAddon)
        assertEquals("Comet", releaseInfo(aio, "").addon)
        assertEquals("Torrentio", releaseInfo(plain, "").addon)
    }

    @Test fun `canais colados no codec ou com espaco`() {
        fun ch(file: String) = releaseInfo(StremioStream("x", "https://a", releaseText = file, fileName = file), "").tags
        assertTrue(ch("Show.S02E05.2160p.ATV.WEB-DL.DDP5.1.Atmos.mkv").contains("5.1"))
        assertTrue(ch("Show S02E05 2160p ATV WEB-DL DDP5 1 Atmos DV").contains("5.1"))
        // E05 seguido de 1080p não vira canal.
        assertTrue(ch("Show S02E05 1080p WEB").none { it == "5.1" })
    }
}
