package com.joabtv.app.data.usenet

import androidx.media3.common.C
import com.joabtv.app.data.usenet.UsenetTestKit.FakeNntp
import com.joabtv.app.data.usenet.UsenetTestKit.Mem
import com.joabtv.app.data.usenet.UsenetTestKit.article
import com.joabtv.app.data.usenet.UsenetTestKit.bytes
import com.joabtv.app.data.usenet.UsenetTestKit.rarSet
import com.joabtv.app.data.usenet.UsenetTestKit.yenc
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

class UsenetEngineTest {

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw AssertionError("Esperava ${T::class.simpleName}, veio $e", e) }
        fail("Esperava ${T::class.simpleName}"); throw IllegalStateException()
    }

    /**
     * Servidor HTTP mínimo em 127.0.0.1 para os testes de download. O com.sun.net.httpserver não existe no JDK que o Gradle usa aqui,
     * então o teste nunca compilava. O handler recebe caminho e consulta e devolve código, cabeçalhos e corpo.
     */
    private class TinyHttp(private val handler: (path: String, query: String) -> Triple<Int, Map<String, String>, ByteArray>) : java.io.Closeable {
        private val server = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort

        init {
            Thread {
                while (!server.isClosed) {
                    val sock = try { server.accept() } catch (e: java.io.IOException) { break }
                    Thread {
                        sock.use { s ->
                            val reader = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                            val line = reader.readLine() ?: return@use
                            while (true) { val h = reader.readLine() ?: break; if (h.isEmpty()) break }
                            val target = line.split(' ').getOrElse(1) { "/" }
                            val (code, headers, body) = handler(target.substringBefore('?'), target.substringAfter('?', ""))
                            val head = StringBuilder("HTTP/1.1 $code OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n")
                            headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
                            head.append("\r\n")
                            val out = s.getOutputStream()
                            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
                            out.write(body)
                            out.flush()
                        }
                    }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        override fun close() { server.close() }
    }

    // ── NZB ────────────────────────────────────────────────────────────────────

    private val nzbXml = """<?xml version="1.0" encoding="utf-8"?>
<!DOCTYPE nzb PUBLIC "-//newzBin//DTD NZB 1.1//EN" "http://www.newzbin.com/DTD/nzb/nzb-1.1.dtd">
<nzb xmlns="http://www.newzbin.com/DTD/2003/nzb">
  <head><meta type="title">Filme</meta></head>
  <file poster="a@b" date="1700000000" subject="Filme [1/3] - &quot;Filme.2024.1080p.mkv&quot; yEnc (1/2)">
    <groups><group>alt.binaries.movies</group><group>alt.binaries.hdtv</group></groups>
    <segments>
      <segment bytes="790000" number="2">parte2@host</segment>
      <segment bytes="800000" number="1">&lt;parte1@host&gt;</segment>
    </segments>
  </file>
  <file poster="a@b" date="1700000000" subject="Filme [2/3] - &quot;Filme.2024.1080p.par2&quot; yEnc (1/1)">
    <groups><group>alt.binaries.movies</group></groups>
    <segments><segment bytes="5000" number="1">par@host</segment></segments>
  </file>
  <file poster="a@b" date="1700000000" subject="Filme [3/3] - &quot;Filme.2024.1080p.nfo&quot; yEnc (1/1)">
    <groups><group>alt.binaries.movies</group></groups>
    <segments><segment bytes="900" number="1">nfo@host</segment></segments>
  </file>
</nzb>"""

    @Test fun `nzb lido com nomes, grupos e segmentos em ordem`() {
        val files = NzbParser.parse(nzbXml.byteInputStream())
        assertEquals(3, files.size)
        val mkv = files[0]
        assertEquals("Filme.2024.1080p.mkv", mkv.name)
        assertEquals(listOf("alt.binaries.movies", "alt.binaries.hdtv"), mkv.groups)
        assertEquals(listOf(1, 2), mkv.segments.map { it.number })
        assertEquals("parte1@host", mkv.segments[0].messageId)
        assertEquals(1_590_000L, mkv.bytes)
        val pick = NzbParser.pick(files)
        assertTrue(pick is NzbPick.Direct && pick.file.name.endsWith(".mkv"))
    }

    @Test fun `download aceita NZB gzip com ou sem cabecalho e mantem os limites`() {
        val xml = nzbXml.toByteArray()
        val compressed = ByteArrayOutputStream().also { buffer -> GZIPOutputStream(buffer).use { it.write(xml) } }.toByteArray()
        TinyHttp { path, _ ->
            val headers = mutableMapOf("Content-Type" to "application/gzip")
            if (path == "/gzip-http") headers["Content-Encoding"] = "gzip"
            Triple(200, headers, compressed)
        }.use { server ->
            val client = NewznabClient(OkHttpClient())
            val base = "http://127.0.0.1:${server.port}"
            assertArrayEquals(xml, client.downloadNzb("$base/arquivo.nzb.gz"))
            assertArrayEquals(xml, client.downloadNzb("$base/gzip-http"))
            assertEquals("NZB grande demais", assertThrows<UsenetException> {
                client.downloadNzb("$base/arquivo.nzb.gz", compressed.size.toLong() - 1)
            }.message)
            assertEquals("Resposta grande demais", assertThrows<UsenetException> {
                client.downloadNzb("$base/arquivo.nzb.gz", xml.size.toLong() - 1)
            }.message)
        }
    }

    @Test fun `download explica o que nao e NZB e cai no anexo e no t get sem chave no link`() {
        val xml = nzbXml
        val seen = ConcurrentLinkedQueue<String>()
        TinyHttp { path, q ->
            seen += "$path?$q"
            val body = when {
                path == "/pagina" -> "<!DOCTYPE html><html><body>Entrar</body></html>"
                path == "/limite" -> """<?xml version="1.0"?><error code="500" description="Request limit reached ?apikey=CHAVE"/>"""
                path == "/alt/api" && !q.contains("apikey=CHAVE") -> """<error code="100" description="Incorrect user credentials"/>"""
                path == "/alt/api" && q.contains("id=GUID1234") -> xml
                path == "/alt/api" -> """<error code="500" description="Request limit reached"/>"""
                path == "/anexo.nzb" -> xml
                else -> ""
            }
            Triple(200, emptyMap(), body.toByteArray())
        }.use { server ->
            val client = NewznabClient(OkHttpClient())
            val base = "http://127.0.0.1:${server.port}"
            val ix = UsenetIndexer("Alt", "$base/alt", "CHAVE")
            assertTrue(assertThrows<UsenetException> { client.downloadNzb("$base/pagina") }.message!!
                .startsWith("O link do NZB abriu uma página da web em vez do arquivo"))
            assertEquals("O indexador recusou o NZB (Request limit reached ?apikey=***)",
                assertThrows<UsenetException> { client.downloadNzb("$base/limite") }.message)
            val anexo = "$base/anexo.nzb"
            val a = NewznabClient.withFallbacks(NewznabItem("A", "$base/pagina", 1L, 0, 0L, "Alt", enclosure = anexo, guid = "GUID1234"))
            assertEquals("$base/pagina#alt=${java.net.URLEncoder.encode(anexo, "UTF-8")}&guid=GUID1234&idx=Alt", a.nzbUrl)
            assertEquals("", a.enclosure + a.guid)
            assertFalse("a chave não vai no link", a.nzbUrl.contains("CHAVE"))
            val gets = { seen.count { it.startsWith("/alt/api?") } }
            val before = gets()
            assertEquals(nzbXml, String(client.downloadNzb(a.nzbUrl, indexers = listOf(ix))))
            assertEquals("o anexo resolveu, o t=get não foi pedido", before, gets())
            val b = NewznabClient.withFallbacks(NewznabItem("B", "$base/pagina", 1L, 0, 0L, "Alt", guid = "GUID1234"))
            assertEquals("$base/pagina#guid=GUID1234&idx=Alt", b.nzbUrl)
            assertEquals(nzbXml, String(client.downloadNzb(b.nzbUrl, indexers = listOf(ix))))
            assertTrue(seen.last().let { it.startsWith("/alt/api?") && it.contains("t=get") && it.contains("id=GUID1234") && it.contains("apikey=CHAVE") })
            val c = NewznabClient.withFallbacks(NewznabItem("C", "$base/pagina", 1L, 0, 0L, "Alt", guid = "GUID9999"))
            assertEquals("O indexador recusou o NZB (Request limit reached)",
                assertThrows<UsenetException> { client.downloadNzb(c.nzbUrl, indexers = listOf(ix)) }.message)
            assertTrue("sem o indexador na configuração não há t=get", assertThrows<UsenetException> { client.downloadNzb(b.nzbUrl) }.message!!
                .startsWith("O link do NZB abriu uma página da web"))
        }
    }

    @Test fun `rss guarda anexo e id do item e t get usa a base e a chave da configuracao`() {
        val rss = """<?xml version="1.0"?><rss version="2.0" xmlns:newznab="http://www.newznab.com/DTD/2010/feeds/attributes/"><channel>
<item><title>A</title><guid isPermaLink="true">https://x.example/details/GUID1234</guid><link>https://x.example/detalhes</link><enclosure url="https://x.example/getnzb/abc.nzb" length="1"/></item>
<item><title>B</title><link>https://x.example/detalhes</link><newznab:attr name="guid" value="GUID5678"/></item>
</channel></rss>"""
        val items = NewznabClient.parse(rss.byteInputStream(), "Alt")
        assertEquals(2, items.size)
        assertEquals("GUID1234", items[0].guid)
        assertEquals("https://x.example/getnzb/abc.nzb", items[0].enclosure)
        assertEquals("GUID5678", items[1].guid)
        assertEquals("", items[1].enclosure)
        val u = NewznabClient.getUrl(UsenetIndexer("Alt", "https://x.example/", "CHAVE"), "GUID1234")
        assertEquals("https://x.example/api?apikey=CHAVE&t=get&id=GUID1234", u.toString())
    }

    @Test fun `caminho da API acrescenta, respeita o que ja termina nele e aceita vazio`() {
        fun path(u: String, p: String? = null) = NewznabClient.movieUrl(UsenetIndexer("I", u, "K", apiPath = p), "tt0111161").encodedPath
        assertEquals("/api", path("https://x.example"))
        assertEquals("/api", path("https://x.example/"))
        assertEquals("/api", path("https://x.example/api"))
        assertEquals("/newznab/api", path("https://x.example/newznab"))
        assertEquals("/api", path("https://x.example", "/api"))
        assertEquals("/api/v1/newznab", path("https://x.example", "api/v1/newznab/"))
        assertEquals("/api/v1/newznab", path("https://x.example/api/v1/newznab", "/api/v1/newznab"))
        assertEquals("/custom", path("https://x.example/custom", ""))
        assertEquals("/", path("https://x.example", ""))
        assertThrows<UsenetException> { path("https://x.example", "../etc") }
        assertThrows<UsenetException> { path("https://x.example", "/api?x=1") }
        assertEquals("/api/v1/newznab", NewznabClient.getUrl(UsenetIndexer("I", "https://x.example", "K", apiPath = "/api/v1/newznab"), "GUID1234").encodedPath)
    }

    @Test fun `config guarda o caminho da API e le config antiga sem ele`() {
        val c = UsenetConfig(indexers = listOf(
            UsenetIndexer("A", "https://a.example", "K1", true, "/api/v1"),
            UsenetIndexer("B", "https://b.example", "K2"),
            UsenetIndexer("C", "https://c.example", "K3", apiPath = ""),
        ))
        val back = UsenetConfig.fromJson(c.toJson().toString())
        assertEquals(listOf<String?>("/api/v1", null, ""), back.indexers.map { it.apiPath })
    }

    // ── Episódio pedido, partes, robustez e cópias (contrato de 03/12/2026) ─────────

    private fun eps(name: String) = NzbParser.episodesOf(name).joinToString(" ") { "${it.first}x${it.second}" }
    private fun plain(name: String, bytes: Long) = NzbFile("\"$name\"", name, emptyList(), listOf(NzbSegment(1, bytes, "$name@x")))
    private val mkvHead = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())

    @Test fun `episodios lidos do nome do arquivo`() {
        assertEquals("1x5", eps("Serie.S01E05.1080p.WEB-DL.mkv"))
        assertEquals("1x5 1x6", eps("serie.s01e05e06.mkv"))
        assertEquals("2x1 2x2 2x3", eps("Serie.S02E01-E03.720p.mkv"))
        assertEquals("2x1 2x2 2x3", eps("Serie.S02E01-03.720p.mkv"))
        assertEquals("1x5 1x6", eps("Serie.S01E05.E06.mkv"))
        assertEquals("1x5", eps("Serie.S01E05-720p.mkv"))
        assertEquals("1x5", eps("Serie.S01E05-10bit.mkv"))
        assertEquals("1x5", eps("Serie.S01E05.Episode.Six.mkv"))
        assertEquals("1x5", eps("Serie - S01 E05 - Titulo.mkv"))
        assertEquals("1x5", eps("Serie.1x05.HDTV.avi"))
        assertEquals("2024x117", eps("Serie.S2024E117.mkv"))
        assertEquals("", eps("Filme.2016.1080p.x264.1920x1080.mkv"))
        assertEquals("", eps("Greys.Anatomy.2160p.sample.mkv"))
        assertEquals("", eps(""))
    }

    @Test fun `escolha pelo nome com episodio pedido, conjuntos por episodio e video que domina`() {
        val pack = listOf(plain("Serie.S01E01.mkv", 900), plain("Serie.S01E02.mkv", 700), plain("Serie.S01E03.mkv", 950), plain("Serie.S01.par2", 50), plain("Serie.S01E02.sample.mkv", 20))
        assertEquals("Serie.S01E03.mkv", (NzbParser.pick(pack) as NzbPick.Direct).file.name)
        assertEquals("Serie.S01E02.mkv", (NzbParser.pick(pack, EpisodeWant(1, 2)) as NzbPick.Direct).file.name)
        assertEquals("Não achei o episódio 2 neste lançamento (3 vídeos)", assertThrows<EpisodeNotFoundException> { NzbParser.pick(pack, EpisodeWant(2, 2)) }.message)
        assertEquals("Não achei o episódio 4 neste lançamento (1 vídeo)", assertThrows<EpisodeNotFoundException> { NzbParser.pick(listOf(pack[0]), EpisodeWant(1, 4)) }.message)
        assertEquals("k3j4h5.mkv", (NzbParser.pick(listOf(plain("k3j4h5.mkv", 900)), EpisodeWant(1, 4)) as NzbPick.Direct).file.name)
        assertEquals("principal.mkv", (NzbParser.pick(listOf(plain("principal.mkv", 900), plain("extra.mkv", 300)), EpisodeWant(1, 4)) as NzbPick.Direct).file.name)
        assertThrows<EpisodeNotFoundException> { NzbParser.pick(listOf(plain("a.mkv", 900), plain("b.mkv", 800)), EpisodeWant(1, 4)) }
        // Cada episódio no seu conjunto de RAR.
        val sets = listOf(plain("Serie.S01E01.part02.rar", 500), plain("Serie.S01E02.part02.rar", 400), plain("Serie.S01E01.part01.rar", 500), plain("Serie.S01E02.part01.rar", 400))
        assertEquals(listOf("Serie.S01E02.part01.rar", "Serie.S01E02.part02.rar"), (NzbParser.pick(sets, EpisodeWant(1, 2)) as NzbPick.Rar).volumes.map { it.name })
        assertEquals("Serie.S01E01.part01.rar", (NzbParser.pick(sets) as NzbPick.Rar).volumes[0].name)
        // Vídeo cortado em partes, fora de ordem no NZB.
        val cut = NzbParser.pick(listOf(plain("Filme.2020.mkv.002", 400), plain("Filme.2020.mkv.001", 400), plain("Filme.2020.nfo", 5))) as NzbPick.Split
        assertEquals("Filme.2020.mkv", cut.name)
        assertEquals(listOf("Filme.2020.mkv.001", "Filme.2020.mkv.002"), cut.parts.map { it.name })
    }

    @Test fun `pacote de temporada toca o episodio pedido, pelo nome do NZB ou do yEnc`() {
        val arts = HashMap<String, ByteArray>()
        val data = HashMap<Int, ByteArray>()
        val files = (1..4).map { e ->
            data[e] = bytes(5000 + e * 400, seed = e)
            val (f, a) = article("Serie.S01E0$e.1080p.mkv", data[e]!!, 2000)
            arts += a
            f
        }
        // Os mesmos episódios com nome embaralhado no NZB e o nome de verdade só no cabeçalho do yEnc. Onze, para passar do primeiro lote.
        val hdata = HashMap<Int, ByteArray>()
        val hidden = (1..11).map { h ->
            hdata[h] = mkvHead + bytes(4000 - h * 10, seed = h)
            val (f, a) = article("a9f${h}c7e2b$h", hdata[h]!!, 1500, yname = "Serie.S01E%02d.mkv".format(h))
            arts += a
            f
        }
        val blind = (1..2).map { n ->
            val (f, a) = article("zz${n}qq", mkvHead + bytes(3000, seed = 4), 1500)
            arts += a
            f
        }
        FakeNntp(arts).use { srv ->
            fun engine() = UsenetEngine(listOf(srv.server(connections = 4)))
            engine().use { eng ->
                val media = eng.open(files, EpisodeWant(1, 2))
                assertEquals("Serie.S01E02.1080p.mkv", media.name)
                assertArrayEquals(data[2], media.source.all())
            }
            engine().use { eng ->
                assertEquals("Não achei o episódio 9 neste lançamento (4 vídeos)", assertThrows<EpisodeNotFoundException> { eng.open(files, EpisodeWant(1, 9)) }.message)
            }
            engine().use { eng -> assertArrayEquals(hdata[11], eng.open(hidden, EpisodeWant(1, 11)).source.all()) }
            engine().use { eng -> assertEquals(hdata[1]!!.size.toLong(), eng.open(hidden).size) }
            engine().use { eng ->
                assertEquals("Não achei o episódio 2 neste lançamento (2 vídeos)", assertThrows<EpisodeNotFoundException> { eng.open(blind, EpisodeWant(1, 2)) }.message)
            }
        }
    }

    @Test fun `rar com outro episodio dentro e recusado e com o pedido toca`() {
        val video = bytes(30000, seed = 6)
        val arts = HashMap<String, ByteArray>()
        val files = rarSet("Serie.S01E01.720p.mkv", video, 3, rar5 = true).mapIndexed { i, v ->
            val (f, a) = article("f.part0${i + 1}.rar", v, 4000)
            arts += a
            f
        }.reversed()
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 3))).use { eng ->
                assertEquals("Não achei o episódio 5 neste lançamento (1 vídeo)", assertThrows<EpisodeNotFoundException> { eng.open(files, EpisodeWant(1, 5)) }.message)
            }
            UsenetEngine(listOf(srv.server(connections = 3))).use { eng ->
                val media = eng.open(files, EpisodeWant(1, 1))
                assertEquals("Serie.S01E01.720p.mkv", media.name)
                assertEquals(30000L, media.size)
            }
        }
    }

    @Test fun `video cortado em partes toca inteiro e parte faltando e recusada`() {
        val data = bytes(9000, seed = 5)
        val arts = HashMap<String, ByteArray>()
        val files = listOf(0 to 4000, 4000 to 8000, 8000 to 9000).mapIndexed { i, (from, to) ->
            val (f, a) = article("Filme.2020.mkv.00${i + 1}", data.copyOfRange(from, to), 1500)
            arts += a
            f
        }.reversed() + article("Filme.2020.par2", bytes(300, seed = 1), 300).also { arts += it.second }.first
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 3))).use { eng ->
                val media = eng.open(files)
                assertEquals("Filme.2020.mkv", media.name)
                assertEquals(9000L, media.size)
                assertArrayEquals(data.copyOfRange(3500, 8500), media.source.all(3500, 5000))
                assertArrayEquals(data, media.source.all())
            }
            UsenetEngine(listOf(srv.server(connections = 3))).use { eng ->
                assertEquals("Partes do vídeo faltando no NZB", assertThrows<UsenetException> { eng.open(listOf(files[0], files[2])) }.message)
            }
        }
    }

    @Test fun `artigo estragado vem do provedor de reserva e 451 vale como ausente`() {
        val data = bytes(6000, seed = 3)
        val (file, good) = article("c.mkv", data, 2000)
        val second = file.segments[1].messageId
        val third = file.segments[2].messageId
        // CRC errado só no primeiro provedor.
        val bad = HashMap(good).also { it[second] = yenc("c.mkv", 6000, 2, 3, 2000, data.copyOfRange(2000, 4000), crc = 12345) }
        FakeNntp(bad, gone = setOf(third)).use { a ->
            FakeNntp(good).use { b ->
                UsenetEngine(listOf(a.server(priority = 0), b.server(priority = 1))).use { eng ->
                    assertArrayEquals(data, eng.open(listOf(file)).source.all())
                    assertEquals("o reserva só entregou os dois que faltavam", 2, b.bodyCalls.get())
                }
            }
            UsenetEngine(listOf(a.server())).use { eng ->
                val media = eng.open(listOf(file))
                val buf = ByteArray(10)
                assertEquals("CRC da parte não confere", assertThrows<YEncException> { media.source.read(2500, buf, 0, 10) }.message)
                assertEquals("Artigo não encontrado no provedor", assertThrows<ArticleNotFoundException> { media.source.read(4500, buf, 0, 10) }.message)
            }
        }
    }

    @Test fun `conexao que cai no meio do artigo tenta de novo antes de desistir`() {
        val data = bytes(4000, seed = 8)
        val (file, arts) = article("q.mkv", data, 2000)
        FakeNntp(arts).use { srv ->
            srv.drop.set(2)
            UsenetEngine(listOf(srv.server(connections = 1))).use { eng ->
                val media = eng.open(listOf(file))
                assertEquals("duas quedas e a terceira conexão entregou", 3, srv.connections.get())
                assertArrayEquals(data, media.source.all())
            }
            srv.drop.set(9)
            UsenetEngine(listOf(srv.server(connections = 1))).use { eng ->
                assertEquals("Conexão perdida com 127.0.0.1", assertThrows<NntpConnectionLostException> { eng.open(listOf(file)) }.message)
            }
        }
    }

    @Test fun `provedor que nao conecta da erro proprio e nao pede outra copia`() {
        val port = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val (file, _) = article("p.mkv", bytes(1000), 500)
        UsenetEngine(listOf(UsenetServer("127.0.0.1", port, tls = false, connections = 1)), timeoutMs = 3000).use { eng ->
            val e = assertThrows<NntpDownException> { eng.open(listOf(file)) }
            assertTrue(UsenetSources.copyWontHelp(e))
        }
        assertTrue(UsenetSources.copyWontHelp(NntpAuthException("h")))
        assertTrue(UsenetSources.copyWontHelp(NntpConnectionLostException("h")))
        assertFalse(UsenetSources.copyWontHelp(ArticleNotFoundException("x")))
        assertFalse(UsenetSources.copyWontHelp(EpisodeNotFoundException(1, 2)))
        assertFalse(UsenetSources.copyWontHelp(UsenetException("O indexador respondeu 403 ao baixar o NZB")))
    }

    @Test fun `copias do link em ordem, sem arvore e sem esquema estranho`() {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        val link = "http://i/a.nzb#alt=${enc("http://i/b.nzb")}&next=${enc("http://j/c.nzb#next=" + enc("http://k/d.nzb"))}&next=${enc("file:///etc/passwd")}"
        assertEquals(listOf(listOf("http://i/a.nzb", "http://i/b.nzb"), listOf("http://j/c.nzb")), NewznabClient.copiesOf(link, emptyList()))
        assertEquals(listOf(listOf("http://i/a.nzb")), NewznabClient.copiesOf("http://i/a.nzb", emptyList()))
        val many = "http://i/a.nzb#" + (1..9).joinToString("&") { "next=" + enc("http://n$it/x.nzb") }
        assertEquals(NewznabClient.MAX_COPIES, NewznabClient.copiesOf(many, emptyList()).size)
        // O t=get de cada cópia usa a chave do indexador dela, que vem da configuração.
        val ix = UsenetIndexer("Alt", "https://x.example", "CHAVE")
        val withGet = NewznabClient.copiesOf("http://i/a.nzb#next=" + enc("https://x.example/d#guid=GUID1234&idx=Alt"), listOf(ix))
        assertEquals(listOf("https://x.example/d", "https://x.example/api?apikey=CHAVE&t=get&id=GUID1234"), withGet[1])
    }

    @Test fun `juncao da mesma versao por prioridade do indexador e depois pelo mais rapido`() {
        fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
        fun item(title: String, url: String, size: Long, indexer: String, ms: Long) = NewznabItem(title, url, size, 0, 0L, indexer, ms = ms)
        val items = listOf(
            item("Filme.2024.1080p.WEB-DL-GRP", "https://lento.test/a.nzb", 1000, "Lento", 900),
            item("Filme 2024 1080p WEB-DL GRP", "https://rapido.test/a.nzb#guid=abcdef&idx=Rapido", 1040, "Rapido", 120),
            item("Filme.2024.1080p.WEB-DL-GRP", "https://vip.test/a.nzb", 990, "Vip", 5000),
            item("Filme.2024.1080p.WEB-DL-GRP", "https://rapido.test/outro.nzb", 1000, "Rapido", 120),
            item("Filme.2024.1080p.WEB-DL-GRP", "https://lento.test/remux.nzb", 9000, "Lento", 900),
            item("Outro.Filme.720p", "https://lento.test/b.nzb", 500, "Lento", 900),
        )
        val cfg = listOf(UsenetIndexer("Lento", "https://lento.test", "k", priority = 2), UsenetIndexer("Rapido", "https://rapido.test", "k", priority = 2), UsenetIndexer("Vip", "https://vip.test", "k", priority = 1))
        val merged = UsenetSources.merge(items, cfg)
        assertEquals(listOf("Vip+Rapido+Lento", "Rapido", "Lento", "Lento"), merged.map { it.indexers.joinToString("+") })
        assertEquals("https://vip.test/a.nzb#next=" + enc("https://rapido.test/a.nzb#guid=abcdef&idx=Rapido") + "&next=" + enc("https://lento.test/a.nzb"), merged[0].item.nzbUrl)
        assertEquals("Vip", merged[0].item.indexer)
        // Sem prioridade diferente vale o que respondeu mais rápido.
        val same = UsenetSources.merge(items.take(2), emptyList())
        assertEquals(listOf("Rapido+Lento"), same.map { it.indexers.joinToString("+") })
    }

    @Test fun `config guarda a prioridade do indexador e le config antiga sem ela`() {
        val c = UsenetConfig(indexers = listOf(UsenetIndexer("A", "https://a.example", "K1", priority = 3), UsenetIndexer("B", "https://b.example", "K2")))
        assertEquals(listOf(3, 1), UsenetConfig.fromJson(c.toJson().toString()).indexers.map { it.priority })
        val old = """{"indexers":[{"n":"A","url":"https://a.example","k":"K","on":true,"pr":9}]}"""
        assertEquals(5, UsenetConfig.fromJson(old).indexers[0].priority)
        assertEquals(1, UsenetConfig.fromJson("""{"indexers":[{"n":"A","url":"https://a.example","k":"K"}]}""").indexers[0].priority)
    }

    @Test fun `nzb escolhe o conjunto de rar em ordem quando ele e maior que a amostra`() {
        fun f(name: String, bytes: Long) = NzbFile("\"$name\"", name, emptyList(), listOf(NzbSegment(1, bytes, "$name@x")))
        val old = NzbParser.pick(listOf(f("x.r01", 100), f("x.sample.mkv", 50), f("x.rar", 100), f("x.r00", 100), f("x.par2", 10), f("x.vol01+02.par2", 900)))
        assertEquals(listOf("x.rar", "x.r00", "x.r01"), (old as NzbPick.Rar).volumes.map { it.name })
        val parts = NzbParser.pick(listOf(f("y.part10.rar", 1), f("y.part02.rar", 1), f("y.part01.rar", 1)))
        assertEquals(listOf("y.part01.rar", "y.part02.rar", "y.part10.rar"), (parts as NzbPick.Rar).volumes.map { it.name })
    }

    @Test fun `message-id com CRLF no nzb ou no BODY e recusado`() {
        val evil = nzbXml.replace("parte2@host", "x@y&#13;&#10;QUIT")
        assertThrows<UsenetException> { NzbParser.parse(evil.byteInputStream()) }
        assertFalse(NzbParser.isValidMessageId("a@b\r\nAUTHINFO USER x"))
        assertFalse(NzbParser.isValidMessageId("a b@c"))
        assertTrue(NzbParser.isValidMessageId("abc.123@news.host"))
        val conn = NntpConnection(UsenetServer("127.0.0.1", 1, tls = false))
        assertThrows<UsenetException> { conn.body("a@b\r\nQUIT") }
    }

    @Test fun `nzb quebrado ou com entidade externa vira UsenetException`() {
        val cut = runCatching { NzbParser.parse(nzbXml.take(400).byteInputStream()) }.exceptionOrNull()
        assertTrue("NZB cortado devia falhar, veio $cut", cut is UsenetException)
        val xxe = """<?xml version="1.0"?><!DOCTYPE nzb [<!ENTITY x SYSTEM "file:///etc/passwd">]>
<nzb><file subject="&quot;a.mkv&quot;"><segments><segment bytes="1" number="1">&x;</segment></segments></file></nzb>"""
        val ent = runCatching { NzbParser.parse(xxe.byteInputStream()) }.exceptionOrNull()
        assertTrue("NZB com ENTITY devia falhar, veio $ent", ent is UsenetException)
        val rss = runCatching { NewznabClient.parse("<rss><channel><item>".byteInputStream(), "Idx") }.exceptionOrNull()
        assertTrue("RSS cortado devia falhar, veio $rss", rss is UsenetException)
    }

    // ── yEnc ───────────────────────────────────────────────────────────────────

    @Test fun `yenc decodifica com crc certo e recusa crc errado`() {
        val data = ByteArray(1000) { it.toByte() } // passa por todos os bytes que precisam de escape
        val part = YEnc.decode(yenc("a.bin", 5000, 2, 5, 1000, data))
        assertArrayEquals(data, part.data)
        assertEquals(1000L, part.begin)
        assertEquals(5000L, part.totalSize)
        assertEquals("a.bin", part.name)
        assertThrows<YEncException> { YEnc.decode(yenc("a.bin", 5000, 2, 5, 1000, data, crc = 0x12345678)) }
    }

    // ── NNTP ───────────────────────────────────────────────────────────────────

    @Test fun `dot-stuffing desfeito, inclusive linha com um ponto so`() {
        // Byte 4 vira '.' no yEnc, então toda linha começa com ponto. 257 bytes deixam a última linha com um ponto só.
        val data = ByteArray(257) { 4 }
        val body = yenc("d.bin", 257, 1, 1, 0, data)
        FakeNntp(mapOf("d@x" to body), user = "eu", pass = "segredo").use { srv ->
            NntpPool(listOf(srv.server())).use { pool ->
                val raw = pool.body("d@x")
                assertArrayEquals(body, raw)
                assertArrayEquals(data, YEnc.decode(raw).data)
                assertTrue(pool.speed.totalBytes > raw.size)
            }
        }
    }

    @Test fun `430 no principal busca na reserva, login recusado tambem cai para a reserva`() {
        val body = yenc("r.bin", 10, 1, 1, 0, bytes(10))
        FakeNntp(emptyMap()).use { a ->
            FakeNntp(mapOf("r@x" to body)).use { b ->
                NntpPool(listOf(b.server(priority = 1), a.server(priority = 0))).use { pool ->
                    assertArrayEquals(body, pool.body("r@x"))
                    assertEquals(1, a.bodyCalls.get())
                    assertEquals(1, b.bodyCalls.get())
                    assertThrows<ArticleNotFoundException> { pool.body("nao-existe@x") }
                }
            }
        }
        FakeNntp(mapOf("r@x" to body), user = "eu", pass = "certa").use { a ->
            FakeNntp(mapOf("r@x" to body)).use { b ->
                NntpPool(listOf(a.server(priority = 0, password = "errada"), b.server(priority = 1))).use { pool ->
                    assertArrayEquals(body, pool.body("r@x"))
                    assertArrayEquals(body, pool.body("r@x"))
                    assertEquals(0, a.bodyCalls.get())
                    assertEquals("provedor com login recusado sai da roda", 1, a.connections.get())
                }
                NntpPool(listOf(a.server(password = "errada"))).use { pool ->
                    assertThrows<NntpAuthException> { pool.body("r@x") }
                }
            }
        }
    }

    @Test fun `conexoes sao reaproveitadas`() {
        val (file, arts) = article("v.mkv", bytes(50_000), 5_000)
        FakeNntp(arts).use { srv ->
            NntpPool(listOf(srv.server(connections = 1))).use { pool ->
                file.segments.forEach { pool.body(it.messageId) }
                assertEquals(1, srv.connections.get())
            }
        }
    }

    // ── Mapa de bytes, RAR e DataSource ────────────────────────────────────────

    private fun ByteSource.all(pos: Long = 0, len: Int = (size - pos).toInt()) = readFully(pos, len)

    @Test fun `mapa de bytes le no meio de um segmento e atravessa partes`() {
        val data = bytes(10_000)
        val (file, arts) = article("m.mkv", data, 3_000)
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server())).use { eng ->
                val media = eng.open(listOf(file))
                assertEquals(10_000L, media.size)
                assertArrayEquals(data.copyOfRange(4_500, 6_500), media.source.all(4_500, 2_000))
                assertArrayEquals(data.copyOfRange(9_000, 10_000), media.source.all(9_000))
                assertEquals(-1, media.source.read(10_000, ByteArray(10), 0, 10))
            }
        }
    }

    @Test fun `novo salto preserva os artigos em leitura e descarta a antecipacao antiga`() {
        val data = bytes(500)
        val (file, articles) = article("Video.mkv", data, 100)
        val (runningId, demandedId, keptId, obsoleteId, barrierId) = file.segments.map { it.messageId }
        val began = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = ConcurrentLinkedQueue<String>()
        FakeNntp(articles, beforeBody = { id ->
            requests.add(id)
            if (id == runningId) {
                began.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
        }).use { fake ->
            NntpPool(listOf(fake.server(connections = 1))).use { pool ->
                SegmentCache(pool).use { cache ->
                    cache.prefetch(listOf(runningId))
                    val request = FutureTask { cache.get(demandedId) }
                    val reader = thread(isDaemon = true, start = false) { request.run() }
                    try {
                        assertTrue(began.await(2, TimeUnit.SECONDS))
                        reader.start()
                        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                        while (reader.state != Thread.State.WAITING && System.nanoTime() < deadline) Thread.sleep(1)
                        assertEquals(Thread.State.WAITING, reader.state)
                        cache.prefetch(listOf(keptId, obsoleteId))
                        cache.cancelExcept(setOf(keptId))
                        cache.prefetch(listOf(runningId))
                        release.countDown()
                        assertArrayEquals(data.copyOfRange(100, 200), request.get(2, TimeUnit.SECONDS).data)
                        cache.get(barrierId)
                        assertEquals(listOf(runningId, demandedId, keptId, barrierId), requests.toList())
                    } finally {
                        release.countDown()
                        reader.interrupt()
                    }
                }
            }
        }
    }

    @Test fun `volumes com tamanho falso nao acabam com a memoria`() {
        // Cada volume tem poucos bytes e diz ter 500 mil partes, o máximo de um arquivo só. Na soma da abertura cabem dois.
        val arts = HashMap<String, ByteArray>()
        fun fake(name: String, total: Long) = NzbFile(name, name, emptyList(), listOf(NzbSegment(1, 1, "$name@x"))).also {
            arts["$name@x"] = yenc(name, total, 1, 1, 0, bytes(3))
        }
        val volumes = (1..4).map { fake("Filme.part$it.rar", 3L * NzbParser.MAX_SEGMENTS) }
        val huge = fake("Enorme.mkv", Long.MAX_VALUE)
        FakeNntp(arts).use { srv ->
            fun reason(files: List<NzbFile>) = UsenetEngine(listOf(srv.server(connections = 2))).use { eng ->
                assertThrows<UsenetException> { eng.open(files) }.message
            }
            assertEquals("Tamanho de Filme.part3.rar fora do normal", reason(volumes))
            assertEquals("Tamanho de Enorme.mkv fora do normal", reason(listOf(huge)))
        }
    }

    @Test fun `rar 5 armazenado em 3 volumes pelo servidor`() {
        val video = bytes(40_000, seed = 3)
        val vols = rarSet("pasta/Filme.mkv", video, 3, rar5 = true)
        val arts = HashMap<String, ByteArray>()
        val files = vols.mapIndexed { i, v ->
            val (f, a) = article("f.part0${i + 1}.rar", v, 4_000)
            arts += a
            f
        }.reversed() // fora de ordem de propósito
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 4))).use { eng ->
                val media = eng.open(files)
                assertEquals("pasta/Filme.mkv", media.name)
                assertEquals(40_000L, media.size)
                assertArrayEquals(video, media.source.all())
                assertArrayEquals(video.copyOfRange(13_000, 27_000), media.source.all(13_000, 14_000))
            }
        }
    }

    @Test fun `rar 4 armazenado em 3 volumes`() {
        val video = bytes(9_001, seed = 5)
        val f = RarReader.open(rarSet("Serie.S01E01.mkv", video, 3, rar5 = false).map(::Mem))
        assertEquals("Serie.S01E01.mkv", f.name)
        assertEquals(3, f.extents.size)
        assertArrayEquals(video, f.all())
        assertArrayEquals(video.copyOfRange(2_999, 3_002), f.all(2_999, 3))
    }

    @Test fun `rar comprimido ou com senha e recusado com mensagem clara`() {
        val video = bytes(3_000)
        val c5 = assertThrows<RarCompressedException> { RarReader.open(rarSet("a.mkv", video, 3, rar5 = true, method = 3).map(::Mem)) }
        assertEquals("Este lançamento está compactado e não pode tocar direto", c5.message)
        assertThrows<RarCompressedException> { RarReader.open(rarSet("a.mkv", video, 2, rar5 = false, method = 0x33).map(::Mem)) }
        val enc = UsenetTestKit.rar4Volume("a.mkv", 3_000, video, before = false, after = false, encrypted = true)
        assertThrows<RarEncryptedException> { RarReader.open(listOf(Mem(enc))) }
        assertThrows<UsenetException> { RarReader.open(rarSet("a.mkv", video, 3, rar5 = true).take(2).map(::Mem)) }
    }

    @Test fun `datasource le do comeco, do meio e do fim`() {
        val data = bytes(25_000, seed = 11)
        val (file, arts) = article("d.mkv", data, 4_096)
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 3)), readAhead = 2).use { eng ->
                val media = eng.open(listOf(file))
                fun readAll(ds: UsenetDataSource): ByteArray {
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(3_333)
                    while (true) {
                        val n = ds.read(buf, 0, buf.size)
                        if (n == C.RESULT_END_OF_INPUT) break
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
                val ds = UsenetDataSource(media)
                assertEquals(25_000L, ds.openRange(0, C.LENGTH_UNSET.toLong()))
                assertArrayEquals(data, readAll(ds))
                assertEquals(1_000L, ds.openRange(12_345, 1_000))
                assertArrayEquals(data.copyOfRange(12_345, 13_345), readAll(ds))
                assertEquals(10L, ds.openRange(24_990, C.LENGTH_UNSET.toLong()))
                assertArrayEquals(data.copyOfRange(24_990, 25_000), readAll(ds))
                assertEquals(0L, ds.openRange(25_000, C.LENGTH_UNSET.toLong()))
                assertEquals(C.RESULT_END_OF_INPUT, ds.read(ByteArray(8), 0, 8))
                assertThrows<java.io.IOException> { ds.openRange(25_001, 1) }
                ds.close()
                assertTrue(eng.bytesPerSecond() >= 0)
            }
        }
    }

    // ── NZB ofuscado ───────────────────────────────────────────────────────────

    private val ebml = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())

    @Test fun `assinatura reconhece cada formato e deixa par2 e lixo de fora`() {
        val tail = bytes(2_000)
        fun at(off: Int, vararg b: Int) = tail.copyOf().also { t -> b.forEachIndexed { i, v -> t[off + i] = v.toByte() } }
        assertEquals("mkv", Sniff.kind(ebml + tail))
        assertEquals("mp4", Sniff.kind(at(4, 'f'.code, 't'.code, 'y'.code, 'p'.code)))
        assertEquals("avi", Sniff.kind(at(0, 'R'.code, 'I'.code, 'F'.code, 'F'.code).also { t -> "AVI ".forEachIndexed { i, c -> t[8 + i] = c.code.toByte() } }))
        assertEquals("ts", Sniff.kind(tail.copyOf().also { t -> (0..3).forEach { t[it * 188] = 0x47 } }))
        assertEquals("m2ts", Sniff.kind(tail.copyOf().also { t -> (0..3).forEach { t[4 + it * 192] = 0x47 } }))
        assertEquals(null, Sniff.kind(tail.copyOf().also { t -> (0..2).forEach { t[it * 188] = 0x47 } }))
        assertEquals("rar", Sniff.kind(rarSet("a.mkv", tail, 2, rar5 = true)[0]))
        assertEquals("rar", Sniff.kind(rarSet("a.mkv", tail, 2, rar5 = false)[0]))
        assertEquals(null, Sniff.kind("PAR2\u0000PKT".toByteArray() + tail))
        assertEquals(null, Sniff.kind(tail))
        assertEquals(null, Sniff.kind(ByteArray(0)))
        assertEquals("x9y8.mkv", Sniff.named("x9y8", ebml + tail))
        assertEquals("Filme.mp4", Sniff.named("Filme.mp4", ebml + tail))
        assertEquals("x9y8", Sniff.named("x9y8", tail))
        val five = rarSet("a.mkv", tail, 3, rar5 = true)
        assertEquals(listOf(0L, 1L, 2L), five.map(RarReader::volumeIndex))
        val four = rarSet("a.mkv", tail, 3, rar5 = false)
        assertEquals(listOf(0L, 1L, 1L), four.map(RarReader::volumeIndex))
    }

    @Test fun `nzb ofuscado com video solto e achado pela assinatura sem buscar par2 nem nfo`() {
        val video = ebml + bytes(30_000, seed = 9)
        val (file, arts) = article("a8f7d6e5c4b3", video, 4_000)
        val par2 = article("a8f7d6e5c4b3.vol00+01.par2", bytes(9_000), 4_000, prefix = "par")
        val nfo = article("a8f7d6e5c4b3.nfo", bytes(500), 4_000, prefix = "nfo")
        // Maior que o vídeo e com o artigo sumido do provedor. É pulado sem derrubar a abertura.
        val gone = NzbFile("\"zz11yy22\" yEnc (1/1)", "zz11yy22", emptyList(), listOf(NzbSegment(1, 900_000, "sumiu@teste")))
        FakeNntp(arts + par2.second + nfo.second).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 4))).use { eng ->
                val media = eng.open(listOf(par2.first, nfo.first, file, gone))
                assertEquals("a8f7d6e5c4b3.mkv", media.name)
                assertEquals("só o artigo sumido e o primeiro do vídeo", 2, srv.bodyCalls.get())
                assertArrayEquals(video, media.source.all())
            }
        }
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server())).use { eng ->
                // O nome sozinho não diz nada, e o vídeo é maior que todo o resto. Um artigo basta.
                eng.open(listOf(file, par2.first, nfo.first))
                assertEquals(1, srv.bodyCalls.get())
            }
        }
    }

    @Test fun `rar 5 ofuscado em volumes fora de ordem`() {
        val video = bytes(40_000, seed = 3)
        val vols = rarSet("pasta/Filme.mkv", video, 4, rar5 = true)
        val arts = HashMap<String, ByteArray>()
        val files = vols.mapIndexed { i, v ->
            val (f, a) = article("q${i}w8e7r6t5y4", v, 4_000)
            arts += a
            f
        }
        val par2 = article("q0w8e7r6t5y4.par2", bytes(3_000), 4_000, prefix = "par")
        FakeNntp(arts + par2.second).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 4))).use { eng ->
                val media = eng.open(listOf(files[2], par2.first, files[0], files[3], files[1]))
                assertEquals("pasta/Filme.mkv", media.name)
                assertArrayEquals(video, media.source.all())
            }
        }
    }

    @Test fun `rar 4 ofuscado com o primeiro volume fora do lugar e nome de dentro sem extensao`() {
        val video = ebml + bytes(12_000, seed = 5)
        val vols = rarSet("k3j4h5g6", video, 3, rar5 = false)
        val arts = HashMap<String, ByteArray>()
        val files = vols.mapIndexed { i, v ->
            val (f, a) = article("p${i}o9i8u7", v, 2_000)
            arts += a
            f
        }
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 4))).use { eng ->
                // O primeiro volume aparece no meio. Os outros seguem a ordem do NZB.
                val media = eng.open(listOf(files[1], files[0], files[2]))
                assertEquals("k3j4h5g6.mkv", media.name)
                assertArrayEquals(video, media.source.all())
            }
        }
    }

    @Test fun `nzb ofuscado so com lixo para no teto e diz que nao tem video`() {
        val arts = HashMap<String, ByteArray>()
        val files = (0 until 20).map { i ->
            val (f, a) = article("lixo$i", bytes(5_000 + i * 100, seed = i), 4_000)
            arts += a
            f
        }
        FakeNntp(arts).use { srv ->
            UsenetEngine(listOf(srv.server(connections = 4))).use { eng ->
                val e = assertThrows<UsenetException> { eng.open(files) }
                assertEquals("Nenhum vídeo neste NZB (20 sem extensão)", e.message)
                assertTrue("olhou ${srv.bodyCalls.get()} arquivos", srv.bodyCalls.get() <= 1 + UsenetEngine.PROBE_BATCH)
            }
        }
    }

    @Test fun `parte faltando no servidor vira erro de leitura`() {
        val (file, arts) = article("x.mkv", bytes(9_000), 3_000)
        FakeNntp(arts - file.segments[1].messageId).use { srv ->
            UsenetEngine(listOf(srv.server())).use { eng ->
                val media = eng.open(listOf(file))
                assertThrows<ArticleNotFoundException> { media.source.all(3_500, 10) }
            }
        }
    }
}
