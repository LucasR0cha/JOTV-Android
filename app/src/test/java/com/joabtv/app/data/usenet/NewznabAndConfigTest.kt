package com.joabtv.app.data.usenet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class NewznabAndConfigTest {

    private val rss = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom" xmlns:newznab="http://www.newznab.com/DTD/2010/feeds/attributes/">
<channel>
  <title>Indexador</title>
  <newznab:response offset="0" total="2"/>
  <item>
    <title>Filme.2024.1080p.WEB-DL.DDP5.1.H.264-GRP</title>
    <guid isPermaLink="true">https://idx.example/details/abc</guid>
    <link>https://idx.example/getnzb/abc.nzb&amp;i=1&amp;r=SEGREDO</link>
    <pubDate>Sat, 28 Nov 2026 10:00:00 +0000</pubDate>
    <enclosure url="https://idx.example/getnzb/abc.nzb" length="4500000000" type="application/x-nzb"/>
    <newznab:attr name="category" value="2040"/>
    <newznab:attr name="size" value="4567890123"/>
    <newznab:attr name="grabs" value="321"/>
    <newznab:attr name="usenetdate" value="Fri, 27 Nov 2026 08:30:00 +0000"/>
  </item>
  <item>
    <title>Filme.2024.720p</title>
    <enclosure url="https://idx.example/getnzb/def.nzb" length="1200" type="application/x-nzb"/>
    <pubDate>Sat, 28 Nov 2026 10:00:00 +0000</pubDate>
  </item>
</channel>
</rss>"""

    @Test(timeout = 5_000) fun `nome do arquivo no assunto da postagem`() {
        assertEquals("filme.mkv", NzbParser.nameFromSubject("Grupo [1/3] - \"filme.mkv\" yEnc (1/50)"))
        assertEquals("Filme.S01E02.mkv", NzbParser.nameFromSubject("sem aspas Filme.S01E02.mkv yEnc"))
        assertEquals("nada aqui", NzbParser.nameFromSubject(" nada aqui "))
        val gigante = "a.".repeat(500_000)
        assertEquals(gigante, NzbParser.nameFromSubject(gigante))
    }

    @Test fun `newznab le o rss com atributos`() {
        val items = NewznabClient.parse(rss.byteInputStream(), "Idx")
        assertEquals(2, items.size)
        val a = items[0]
        assertEquals("Filme.2024.1080p.WEB-DL.DDP5.1.H.264-GRP", a.title)
        assertEquals("https://idx.example/getnzb/abc.nzb&i=1&r=SEGREDO", a.nzbUrl)
        assertEquals(4_567_890_123L, a.sizeBytes)
        assertEquals(321, a.grabs)
        assertEquals(1_795_768_200_000L, a.publishedAt) // 27/11/2026 08:30 UTC, do usenetdate
        assertFalse(a.toString().contains("SEGREDO"))
        val b = items[1]
        assertEquals("https://idx.example/getnzb/def.nzb", b.nzbUrl)
        assertEquals(1_200L, b.sizeBytes)
        assertEquals(1_795_860_000_000L, b.publishedAt)
    }

    @Test fun `erro do indexador vira excecao`() {
        val err = """<?xml version="1.0" encoding="UTF-8"?><error code="100" description="Incorrect user credentials"/>"""
        try {
            NewznabClient.parse(err.byteInputStream(), "Idx")
            fail()
        } catch (e: UsenetException) {
            assertTrue(e.message!!.contains("Incorrect user credentials"))
        }
    }

    @Test fun `urls de busca e apikey escondida`() {
        val idx = UsenetIndexer("Idx", "https://idx.example", "CHAVE123")
        val m = NewznabClient.movieUrl(idx, "tt0111161")
        assertEquals("/api", m.encodedPath)
        assertEquals("movie", m.queryParameter("t"))
        assertEquals("0111161", m.queryParameter("imdbid"))
        assertEquals("CHAVE123", m.queryParameter("apikey"))
        val e = NewznabClient.episodeUrl(UsenetIndexer("Idx", "https://idx.example/api", "K"), 2, 5, "tt1", "81189")
        assertEquals("/api", e.encodedPath)
        assertEquals("tvsearch", e.queryParameter("t"))
        assertEquals("81189", e.queryParameter("tvdbid"))
        assertEquals(null, e.queryParameter("imdbid"))
        assertEquals("2", e.queryParameter("season"))
        assertEquals("5", e.queryParameter("ep"))
        val red = NewznabClient.redact(m.toString())
        assertFalse(red.contains("CHAVE123"))
        assertTrue(red.contains("apikey=***"))
        assertEquals("user=fulano", NewznabClient.redact("user=fulano"))
    }

    @Test fun `config vai e volta em json e nao mostra senha`() {
        val c = UsenetConfig(
            listOf(UsenetServer("news.a.com", 563, true, "eu", "s3nh4", 20, 0), UsenetServer("news.b.com", 119, false, priority = 1, enabled = false)),
            listOf(UsenetIndexer("Idx", "https://idx.example", "CHAVE")),
        )
        assertEquals(c, UsenetConfig.fromJson(c.toJson().toString()))
        assertFalse(c.toString().contains("s3nh4"))
        assertFalse(c.toString().contains("CHAVE"))
        assertEquals(UsenetConfig(), UsenetConfig.fromJson("lixo"))
        assertEquals(UsenetConfig(), UsenetConfig.fromJson(null))
    }

    // Relato de 04/12. O provedor colado com https:// falhava, e os outros players pedem só o domínio.
    @Test fun `endereco do provedor fica so com o dominio`() {
        val cases = listOf(
            "news.provedor.com" to "news.provedor.com", "https://news.provedor.com" to "news.provedor.com",
            "https://news.provedor.com/" to "news.provedor.com", " nntps://news.provedor.com:563 " to "news.provedor.com",
            "HTTPS://News.Provedor.com/caminho?x=1" to "News.Provedor.com", "eu:senha@news.provedor.com" to "news.provedor.com",
            "news-beta.torbox.app:443" to "news-beta.torbox.app", "" to "", "https://" to "",
        )
        cases.forEach { (raw, host) -> assertEquals("endereço \"$raw\"", host, cleanUsenetHost(raw)) }
        // Configuração já salva com https:// também passa a funcionar.
        val saved = """{"servers":[{"h":"https://news.provedor.com/","p":563}],"indexers":[]}"""
        assertEquals("news.provedor.com", UsenetConfig.fromJson(saved).servers.single().host)
        assertTrue(UsenetConfig.fromJson("""{"servers":[{"h":"https://"}]}""").servers.isEmpty())
    }
}
