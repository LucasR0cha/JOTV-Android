package com.joabtv.app.data.live

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

/**
 * Programação e imagem de canal que os addons de TV mandam no meta, nos formatos dos addons de verdade. Os exemplos ficam em
 * tests/fixtures/live-addon-guide.json, o mesmo arquivo que o teste da web (tests/live-guide-detection.test.cjs) lê, então o leitor do
 * Android e o da web têm de dar o mesmo resultado.
 */
class LiveAddonGuideTest {
    private val fixture: JSONObject = JSONObject(
        listOf("../tests/fixtures/live-addon-guide.json", "tests/fixtures/live-addon-guide.json").map(::File).first { it.exists() }.readText(),
    )

    private val nowLocal: Long = Regex("\\d+").findAll(fixture.getString("nowLocal")).map { it.value.toInt() }.toList().let { (y, mo, d, h, mi) ->
        Calendar.getInstance().apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis
    }

    private fun day(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    private fun clock(ms: Long): String {
        val diff = Math.round((day(ms) - day(nowLocal)) / 86400000.0).toInt()
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) + if (diff != 0) (if (diff > 0) "+" else "") + diff else ""
    }

    private fun iso(ms: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    @Test fun `programacao dos addons segue os exemplos compartilhados`() {
        val cases = fixture.getJSONArray("programas")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = c.getString("nome")
            val now = if (c.has("nowIso")) java.time.Instant.parse(c.getString("nowIso")).toEpochMilli() else nowLocal
            val got = LiveAddonParser.programs(c.getJSONObject("meta"), now)
            val expected = c.getJSONArray("esperado")
            assertEquals("$name, quantidade de programas (veio ${got.map { it.title }})", expected.length(), got.size)
            for (j in 0 until expected.length()) {
                val e = expected.getJSONObject(j)
                val p = got[j]
                val at = "$name, programa ${j + 1}"
                assertEquals("$at, título", e.getString("titulo"), p.title)
                if (e.has("inicio")) assertEquals("$at, início", e.getString("inicio"), clock(p.start))
                if (e.has("fim")) assertEquals("$at, fim", e.getString("fim"), clock(p.stop))
                if (e.has("inicioIso")) assertEquals("$at, início", e.getString("inicioIso"), iso(p.start))
                if (e.has("fimIso")) assertEquals("$at, fim", e.getString("fimIso"), iso(p.stop))
                if (e.has("resumo")) assertEquals("$at, resumo", e.getString("resumo"), p.desc)
                assertEquals("$at, horário ${if (e.optBoolean("chute")) "deveria ser chute" else "deveria ser firme"}", e.optBoolean("chute"), p.approx)
                assertTrue("$at, o fim vem depois do começo", p.stop > p.start)
            }
            for (j in 1 until got.size) assertTrue("$name, ordem", got[j].start > got[j - 1].start)
        }
    }

    @Test fun `imagem do canal segue os exemplos compartilhados`() {
        val cases = fixture.getJSONArray("imagens")
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            assertEquals("imagem, ${c.getString("nome")}", c.getString("esperado"), LiveAddonParser.image(c.getJSONObject("meta")))
        }
    }

    @Test fun `entrada torta nao derruba`() {
        assertTrue(LiveAddonParser.programs(JSONObject("""{"videos":"x"}"""), nowLocal).isEmpty())
        assertTrue(LiveAddonParser.programs(JSONObject("""{"videos":[null,1,{}],"description":7}"""), nowLocal).isEmpty())
        assertEquals("", LiveAddonParser.image(null))
        assertEquals("", LiveAddonParser.image(JSONObject("""{"logo":null,"poster":"null"}""")))
    }

    @Test fun `guia nativo le metasDetailed e ignora canal sem programacao`() {
        val response = JSONObject(
            """{"metasDetailed":[
                {"id":"a","behaviorHints":{"hasScheduledVideos":true},"videos":[
                    {"title":"Agora","startTime":"2026-11-28T12:00:00.000Z","endTime":"2026-11-28T13:00:00.000Z"},
                    {"title":"Depois","released":"2026-11-28T13:00:00.000Z","runtime":"30 min"}]},
                {"id":"b","videos":[]},
                {"name":"sem id","videos":[{"title":"X","startTime":"2026-11-28T12:00:00.000Z","endTime":"2026-11-28T13:00:00.000Z"}]}
            ]}""",
        )
        val now = java.time.Instant.parse("2026-11-28T12:30:00Z").toEpochMilli()
        val map = LiveAddonParser.guide(response, now)
        assertEquals(setOf("a"), map.keys)
        assertEquals(listOf("Agora", "Depois"), map.getValue("a").map { it.title })
        assertEquals(listOf("2026-11-28T13:00:00.000Z", "2026-11-28T13:30:00.000Z"), map.getValue("a").map { iso(it.stop) })
        // Sem metasDetailed vale metas, que é a resposta do catálogo comum.
        assertEquals(setOf("c"), LiveAddonParser.guide(JSONObject("""{"metas":[{"id":"c","videos":[{"title":"Y","startTime":"2026-11-28T12:00:00.000Z","endTime":"2026-11-28T13:00:00.000Z"}]}]}"""), now).keys)
        assertTrue(LiveAddonParser.guide(JSONObject("""{"metasDetailed":[]}"""), now).isEmpty())
    }

    @Test fun `catalogo com o parametro date marca o guia nativo`() {
        val manifest = JSONObject("""{"resources":["catalog","stream","meta"],"behaviorHints":{"epgProvider":true},"catalogs":[
            {"type":"tv","id":"canais","extra":[{"name":"skip"},{"name":"date","isRequired":false}]},
            {"type":"tv","id":"outro"}]}""")
        val catalogs = LiveAddonParser.catalogs(manifest)
        assertEquals(2, catalogs.size)
        assertTrue(catalogs.first { it.id == "canais" }.date)
        assertTrue(!catalogs.first { it.id == "outro" }.date)
    }
}
