package com.joabtv.app.data.usenet

import androidx.media3.common.C
import com.joabtv.app.data.usenet.UsenetTestKit.FakeNntp
import com.joabtv.app.data.usenet.UsenetTestKit.Mem
import com.joabtv.app.data.usenet.UsenetTestKit.article
import com.joabtv.app.data.usenet.UsenetTestKit.bytes
import com.joabtv.app.data.usenet.UsenetTestKit.rarSet
import com.joabtv.app.data.usenet.UsenetTestKit.yenc
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class UsenetEngineTest {

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try { block() } catch (e: Throwable) { if (e is T) return e; throw AssertionError("Esperava ${T::class.simpleName}, veio $e", e) }
        fail("Esperava ${T::class.simpleName}"); throw IllegalStateException()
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
                assertEquals("Nenhum vídeo neste NZB", e.message)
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
