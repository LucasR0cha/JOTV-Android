package com.joabtv.app.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Easynews direto pelo AIOStreams (relato de 07/12). Mesmos casos do tests/easynews-direct.test.cjs da web.
 * O AIOStreams entrega o Easynews como link http comum. A palavra Easynews marcava a fonte como Usenet do debrid, e ela
 * esperava o indexador NNTP, saía depois de falha NNTP e ficava atrás de tudo.
 * Regra. Por onde a fonte toca sai do link. Usenet do debrid é o NZB que o app manda ao TorBox ou a fonte Usenet que o addon
 * marca com a sigla do debrid ([TB⚡]). O filtro Usenet segue achando o Easynews pelo texto.
 */
class EasynewsDirectTest {
    private val file = "Filme.2024.1080p.WEB-DL.DDP5.1.H264-GRP"
    private fun playback(code: String) = "https://aio.test/api/v1/debrid/playback/AUTH/-/$code/tt1234567/$file"
    private fun nntp(id: String) =
        SourceFacts("nntp://nzb/" + java.net.URLEncoder.encode("https://idx-$id.test/getnzb/$id.nzb?r=X", "UTF-8"), "Usenet · ${id.uppercase()}", file, 1080)

    // Como o detalhe e o player montam a fonte. kind "usenet" vem da palavra Easynews no nome (StremioAddonService).
    private val easynews = SourceFacts(playback("en"), "AIOStreams", "[EN ⚡] Easynews Search \n$file\n\n🔍 Easynews 🕒 21d\n$file.mkv", 1080, kind = "usenet")
    private val easynewsPlus = SourceFacts(
        "https://usuario:senha@members-dl.easynews.test/dl/farm-12/443/ab12cd34ef56.mkv/$file.mkv", "Easynews+",
        "Easynews+\n1080p\n$file.mkv", 1080, probe = ProbeResult(true, 800, 0.0, 0), kind = "usenet",
    )
    // Easynews Search como indexador do TorBox. A etiqueta [TB ⚡] marca o debrid pronto.
    private val torbox = SourceFacts(playback("tb"), "AIOStreams", "[TB ⚡] Easynews Search \n$file", 1080, debrid = 2, kind = "usenet")

    @Test fun easynewsDiretoEntraNaEscolhaAntecipadaComMotorAtivo() {
        assertEquals(0, bestIndex(listOf(easynews), early = true, nntpActive = true))
        assertEquals(-1, bestIndex(listOf(torbox), early = true, nntpActive = true))
    }

    @Test fun depoisDeFalhaNntpEasynewsDiretoEntraETorBoxNao() {
        val failed = setOf("Usenet · A")
        assertEquals(2, bestIndex(listOf(nntp("a"), torbox, easynews), failedAddons = failed) { it != 0 })
        assertEquals(-1, bestIndex(listOf(nntp("a"), torbox), failedAddons = failed) { it != 0 })
        // Outra NNTP ainda vem antes.
        assertEquals(2, bestIndex(listOf(nntp("a"), easynews, nntp("b")), failedAddons = failed) { it != 0 })
    }

    @Test fun easynewsTestadoNaoFicaAtrasDaNntpPorSerUsenet() {
        assertEquals(1, bestIndex(listOf(nntp("a"), easynewsPlus)))
        assertEquals(0, bestIndex(listOf(nntp("a"), torbox)))
    }

    @Test fun nzbDeVerdadeSegueComoUsenetDoDebrid() {
        val nzbUrl = "https://aio.test/builtins/easynews/nzb/A/B/$file.mkv.nzb"
        // Easynews Search para o Usenet nativo (UN). Só nzbUrl, que o app manda ao TorBox.
        val onlyNzb = SourceFacts(nzbUrl, "AIOStreams", "Usenet\n[UN ⚡] Easynews Search \n$file", 1080, kind = "usenet", nzb = true)
        assertEquals(-1, bestIndex(listOf(onlyNzb), early = true, nntpActive = true))
        assertEquals(-1, bestIndex(listOf(nntp("a"), onlyNzb), failedAddons = setOf("Usenet · A")) { it != 0 })
        assertEquals(0, bestIndex(listOf(nntp("a"), onlyNzb)))
        // Link .nzb conta como NZB pelo próprio endereço.
        val link = SourceFacts("https://idx.test/get/abc.nzb?key=1", "Indexador", "Indexador 1080p\n$file", 1080, kind = "usenet")
        assertTrue(link.debridUsenet)
    }

    @Test fun caminhoDeReproducaoSaiDoLink() {
        val plus = "https://usuario:senha@members-dl.easynews.test/dl/farm-12/443/ab12cd34ef56.mkv/$file.mkv"
        val nzbUrl = "https://aio.test/builtins/easynews/nzb/A/B/$file.mkv.nzb"
        // Os formatos do AIOStreams, na mesma ordem do teste da web.
        assertEquals("", nzbOf(plus, null))
        assertEquals("", nzbOf(playback("en"), null))
        assertEquals("", nzbOf(playback("en2"), nzbUrl))
        assertEquals("", nzbOf(playback("tb"), null))
        assertEquals(nzbUrl, nzbOf(null, nzbUrl))
        assertEquals(nzbUrl, nzbOf("", nzbUrl))
        assertEquals("https://idx.test/get/abc.nzb?key=1", nzbOf("https://idx.test/get/abc.nzb?key=1", null))
        assertEquals("https://idx.test/x", nzbOf("nzb:https://idx.test/x", null))
        assertTrue(directLink(plus))
        assertFalse(directLink("https://idx.test/get/abc.nzb?key=1"))
        assertFalse(directLink("magnet:?xt=urn:btih:abc"))
        assertFalse(directLink(null))
    }

    @Test fun senhaDoEnderecoViraAuthorizationESaiDoLink() {
        // Mesmo endereço e mesmo cabeçalho do tests/easynews-direct.test.cjs e do roku/tests/easynews.brs.
        assertEquals(
            "https://members-dl.easynews.test/dl/a.mkv" to mapOf("Authorization" to "Basic dXNAZXI6c8Opbmhh"),
            splitAuth("https://us%40er:s%C3%A9nha@members-dl.easynews.test/dl/a.mkv", emptyMap()),
        )
        assertEquals(
            "https://members-dl.easynews.test/dl/x.mkv" to mapOf("User-Agent" to "UA", "Authorization" to "Basic dXN1YXJpbzpzZW5oYQ=="),
            splitAuth("https://usuario:senha@members-dl.easynews.test/dl/x.mkv", mapOf("User-Agent" to "UA")),
        )
        // Authorization do addon não é trocado, e a senha sai do link do mesmo jeito.
        assertEquals("https://cdn.test/a.mkv" to mapOf("authorization" to "Bearer do-addon"), splitAuth("https://u:p@cdn.test/a.mkv", mapOf("authorization" to "Bearer do-addon")))
        // Sem senha no endereço nada muda.
        assertEquals(playback("en") to emptyMap<String, String>(), splitAuth(playback("en"), emptyMap()))
    }

    @Test fun nzbRepetidoNoUrlENoNzbUrlSegueOCaminhoUsenet() {
        val newznab = "https://idx.test/api?t=get&id=1&apikey=k"
        assertEquals(newznab, nzbOf(newznab, newznab))
        assertFalse(directLink(newznab, newznab))
        // Link http diferente do nzbUrl e que não é NZB toca direto.
        assertEquals("", nzbOf(playback("en2"), newznab))
    }

    @Test fun nzbNoFimDaQueryIgualAWeb() {
        assertEquals("https://idx.test/get?file=abc.nzb", nzbOf("https://idx.test/get?file=abc.nzb", null))
        assertFalse(directLink("https://idx.test/get?file=abc.nzb"))
        assertEquals("https://idx.test/x", nzbOf("usenet://https://idx.test/x", null))
        assertTrue(directLink("https://idx.test/get?file=abc.nzb.mkv"))
    }

    @Test fun siglaDoDebridSoNoNomeDaFonte() {
        // A sigla na descrição não faz a fonte passar pelo debrid. Mesma regra da web (debridUsenet só lê o name).
        val described = SourceFacts(playback("x"), "AIOStreams", "Easynews Search\n$file\n[TB⚡] citado na descrição", 1080, kind = "usenet", name = "Easynews Search")
        assertFalse(described.debridUsenet)
        assertTrue(torbox.copy(name = "[TB ⚡] Easynews Search ").debridUsenet)
    }

    @Test fun filtroUsenetAchaEasynewsPeloTexto() {
        assertTrue(easynews.isUsenet)
        assertTrue(easynewsPlus.isUsenet)
        assertTrue(torbox.isUsenet)
    }
}
