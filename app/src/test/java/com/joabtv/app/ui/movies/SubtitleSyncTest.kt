package com.joabtv.app.ui.movies

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * Pista da legenda para o ajuste sozinho do som de outra fonte. app/src/test/resources/fixtures/subtitle-sync.json é
 * gravado pelo teste da web (tests/subtitle-sync.test.cjs --write) com o que o subsync.js das TVs e do computador
 * responde em cada caso, então aqui o Kotlin tem de dar o mesmo atraso, as mesmas notas e o mesmo índice.
 */
class SubtitleSyncTest {
    private val fixture = JSONObject(javaClass.getResource("/fixtures/subtitle-sync.json")!!.readText())

    private fun doubles(a: JSONArray) = DoubleArray(a.length()) { a.getDouble(it) }
    private fun tracks(a: JSONArray) = (0 until a.length()).map { i ->
        val t = a.getJSONObject(i)
        SubTrack(i + 1, "S_TEXT/UTF8", t.getString("lang"), "", false, doubles(t.getJSONArray("times")))
    }
    /** Leitor de um arquivo na memória, que anota cada pedaço pedido. */
    private class Reader(private val bytes: ByteArray) {
        val calls = mutableListOf<Pair<Long, Int>>()
        val read: suspend (Long, Int) -> ByteArray = { from, len ->
            calls += from to len
            val start = minOf(from, bytes.size.toLong()).toInt()
            bytes.copyOfRange(start, minOf(bytes.size, start + len))
        }
    }

    @Test
    fun `a comparacao da o mesmo que o javascript em todos os casos`() {
        val cases = fixture.getJSONArray("cases")
        assertTrue("poucos casos no arquivo", cases.length() >= 14)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = c.getString("name")
            val around = if (c.isNull("around")) null else c.getDouble("around")
            val g = SubtitleSync.find(tracks(c.getJSONArray("main")), tracks(c.getJSONArray("ext")), around)
            if (c.isNull("expect")) { assertNull(name, g); continue }
            val e = c.getJSONObject("expect")
            assertEquals("$name atraso", e.getDouble("delaySec"), g!!.delaySec, 0.0)
            assertEquals("$name seguro", e.getBoolean("sure"), g.sure)
            assertEquals("$name exato", e.getBoolean("exact"), g.exact)
            assertEquals("$name falas", e.getInt("matched"), g.matched)
            assertEquals("$name z", e.getDouble("z"), g.z, 1e-9)
            assertEquals("$name gap", e.getDouble("gap"), g.gap, 1e-9)
        }
    }

    @Test
    fun `a conta da legenda de fora da o mesmo que o javascript em todos os casos`() {
        val fit = fixture.getJSONObject("fit")
        fun longs(a: JSONArray) = LongArray(a.length()) { a.getLong(it) }
        // Arredondamento das sete velocidades.
        val rounding = fit.getJSONObject("rounding")
        val scaled = rounding.getJSONArray("scaled")
        assertEquals(SubtitleSync.SCALES.size, scaled.length())
        for (k in SubtitleSync.SCALES.indices) {
            assertEquals("escala $k", doubles(scaled.getJSONArray(k)).toList(), SubtitleSync.scaled(longs(rounding.getJSONArray("ms")), k).toList())
        }
        val cases = fit.getJSONArray("cases")
        assertTrue("poucos casos no bloco fit", cases.length() >= 30)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = c.getString("name")
            val a = c.getJSONArray("tracks")
            val tracks = (0 until a.length()).map { j ->
                val t = a.getJSONObject(j)
                SubTrack(j + 1, "S_TEXT/UTF8", t.getString("lang"), t.getString("name"), t.getBoolean("forced"), doubles(t.getJSONArray("times")))
            }
            val o = c.getJSONObject("opts")
            val g = SubtitleSync.fit(tracks, longs(c.getJSONArray("extMs")), o.getString("lang"), o.getDouble("around"), o.getDouble("delay"), o.getInt("scale"))
            val e = c.getJSONObject("expect")
            assertEquals("$name estado", e.getString("state"), g.state)
            assertEquals("$name motivo", e.getString("why"), g.why)
            assertEquals("$name escala", e.getInt("scale"), g.scale)
            assertEquals("$name atraso", e.getDouble("delaySec"), g.delaySec, 0.0)
            assertEquals("$name exato", e.getBoolean("exact"), g.exact)
            assertEquals("$name z", e.getDouble("z"), g.z, 1e-9)
            assertEquals("$name gap", e.getDouble("gap"), g.gap, 1e-9)
        }
    }

    @Test
    fun `pares pesados na frente gastam o teto da busca`() {
        // O primeiro caso do arquivo é a mesma legenda com corte de 7,35 s.
        val c = fixture.getJSONArray("cases").getJSONObject(0)
        assertTrue(c.getString("name").contains("7,35"))
        val film = doubles(c.getJSONArray("main").getJSONObject(0).getJSONArray("times"))
        val shifted = doubles(c.getJSONArray("ext").getJSONObject(0).getJSONArray("times"))
        // Faixa regular de 1400 falas. Cada par dela com ela mesma dá 1,6 milhão de diferenças e nunca é seguro.
        val regular = DoubleArray(1400) { it * 0.25 }
        fun heavy(n: Int) = List(n) { SubTrack(it + 1, "", "eng", "", false, regular) }
        val ext = listOf(SubTrack(1, "", "eng", "", false, regular), SubTrack(2, "", "por", "", false, shifted))
        val reached = SubtitleSync.find(heavy(2) + SubTrack(9, "", "por", "", false, film), ext, 300.0)!!
        assertTrue("com dois pares pesados na frente a busca chega ao par certo $reached", reached.exact)
        assertEquals(7.35, reached.delaySec, 0.0)
        // No quarto par a conta passa de 6 milhões e a busca para antes de chegar ao par certo.
        val stopped = SubtitleSync.find(heavy(5) + SubTrack(9, "", "por", "", false, film), ext, 300.0)
        assertFalse("com pares pesados demais a busca para no teto $stopped", stopped?.sure == true)
    }

    @Test
    fun `o indice do mkv sai igual ao do javascript em dois pedidos`() = runBlocking {
        val reader = Reader(Base64.getDecoder().decode(fixture.getString("mkv")))
        val got = SubtitleSync.index(reader.read)
        val want = fixture.getJSONArray("index")
        assertEquals(want.length(), got.size)
        for (i in got.indices) {
            val w = want.getJSONObject(i)
            val t = got[i]
            assertEquals(w.getInt("number"), t.number)
            assertEquals(w.getString("codec"), t.codec)
            assertEquals(w.getString("lang"), t.lang)
            assertEquals(w.getBoolean("forced"), t.forced)
            assertEquals("falas da faixa ${t.number}", doubles(w.getJSONArray("times")).toList(), t.times.toList())
        }
        // O começo e o índice, que vem pela posição do SeekHead.
        assertEquals(2, reader.calls.size)
        assertEquals(0L to 262_144, reader.calls[0])
    }

    @Test
    fun `arquivo que nao e mkv ou vem cortado devolve lista vazia`() = runBlocking {
        assertTrue(SubtitleSync.index(Reader("ftypisom0000000000000000".toByteArray()).read).isEmpty())
        assertTrue(SubtitleSync.index(Reader(ByteArray(0)).read).isEmpty())
        // MKV cortado antes do índice. O SeekHead aponta para depois do fim e a leitura volta vazia.
        val whole = Base64.getDecoder().decode(fixture.getString("mkv"))
        val cut = Reader(whole.copyOf(whole.size / 2))
        assertTrue(SubtitleSync.index(cut.read).isEmpty())
        // Erro de rede sobe para quem chamou, que segue pelo som.
        val failed = runCatching { SubtitleSync.index { _, _ -> throw java.io.IOException("rede") } }
        assertTrue(failed.isFailure)
    }

    @Test
    fun `do indice ao atraso com a mesma legenda nos dois arquivos`() = runBlocking {
        // As falas do MKV do arquivo, e as mesmas 2,345 s antes na outra fonte.
        val main = SubtitleSync.index(Reader(Base64.getDecoder().decode(fixture.getString("mkv"))).read)
        val full = main.first { it.times.size >= 30 }
        val ext = listOf(SubTrack(1, full.codec, "por", "", false, DoubleArray(full.times.size) { Math.round((full.times[it] - 2.345) * 1000) / 1000.0 }))
        val g = SubtitleSync.find(main, ext, 30.0)!!
        assertTrue("mesma legenda tem de ser exata $g", g.sure && g.exact)
        assertEquals(2.345, g.delaySec, 0.001)
        assertFalse("legendas sem nada em comum não passam", SubtitleSync.find(main, listOf(SubTrack(1, "", "eng", "", false, DoubleArray(40) { 3.0 + it * it * 0.37 })), 30.0)?.sure == true)
    }
}
