package com.joabtv.app.data.format

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamTemplateEngineTest {
    private fun r(t: String, vararg v: Pair<String, Any?>) = StreamTemplateEngine.render(t, mapOf(*v))

    private fun usuario() = JsonParser.parseString(
        javaClass.getResourceAsStream("/format/usuario.json")!!.reader(Charsets.UTF_8).readText(),
    ).asJsonObject

    @Test fun modeloDoUsuarioDaONomeEsperado() {
        val name = StreamTemplateEngine.renderResult(usuario().get("name").asString, StreamFormatValues.sample())
        assertNull(name.error)
        assertEquals("🔰 [TB] ⚡ • 🧩 Library +3 • 🟣 4K UHD", name.text)
    }

    @Test fun modeloDoUsuarioDaDescricao() {
        val d = StreamTemplateEngine.renderResult(usuario().get("description").asString, StreamFormatValues.sample())
        assertNull(d.error)
        val t = d.text
        println(t)
        assertTrue(t, t.startsWith("╭─ ✨ WEB-DL • ⭐ ᴅᴠ"))
        assertTrue(t, t.contains("🎨 🌟 ʜᴅʀ"))
        assertTrue(t, t.contains("⚙️ ʜᴇᴠᴄ (x265)"))
        assertTrue(t, t.contains("🗣️ 🇧🇷 Dublado"))
        assertTrue(t, t.contains("🔊 🎧 ᴅᴅ+ • 🌌 ᴀᴛᴍᴏs"))
        assertTrue(t, t.contains("[👂 5.1ch]"))
        assertTrue(t, t.contains("💾 10.4 GB • 📊 25.8 ᴍʙᴘs"))
        assertTrue(t, t.contains("🍿 Apple TV+ 🍏"))
        assertTrue(t, t.contains("🏷️ ʙɪᴏᴍᴀ"))
        assertTrue(t, t.endsWith("╰─ 📄 Dexter Resurrection S02E05 2160p ATV WEB-DL DDP5 1 Atmos DV HDR H 265 DUAL-BiOMA.mkv"))
    }

    @Test fun padraoDeFabricaRenderiza() {
        val v = StreamFormatValues.sample()
        val n = StreamTemplateEngine.renderResult(StreamFormatDefaults.NAME, v)
        val d = StreamTemplateEngine.renderResult(StreamFormatDefaults.DESCRIPTION, v)
        assertNull(n.error); assertNull(d.error)
        assertEquals("TB ⚡ · 4K", n.text)
        assertTrue(d.text, d.text.contains("Dublado") && d.text.contains("10.4 GB"))
    }

    @Test fun variavelEModificadores() {
        assertEquals("4K", r("{a::replace('2160p','4K')}", "a" to "2160p"))
        assertEquals("a • b", r("{l::join(' • ')}", "l" to listOf("a", "b")))
        assertEquals("a,c", r("{l::remove('b')::join(',')}", "l" to listOf("a", "b", "c")))
        assertEquals("a,b", r("{l::unique::join(',')}", "l" to listOf("a", "b", "a")))
        assertEquals("a,b,c", r("{l::lsort::join(',')}", "l" to listOf("c", "a", "b")))
        assertEquals("ABC", r("{a::upper}", "a" to "abc"))
        assertEquals("abc", r("{a::lower}", "a" to "ABC"))
        assertEquals("ʜᴅʀ", r("{a::smallcaps}", "a" to "HDR"))
        assertEquals("₁₂", r("{a::string::translate('0123456789','₀₁₂₃₄₅₆₇₈₉')}", "a" to 12))
        assertEquals("pt,en", r("{l::pluck('lang')::join(',')}", "l" to listOf(mapOf("lang" to "pt"), mapOf("lang" to "en"))))
        assertEquals("AAC|EAC3", r("{l::each(\"{track.codec::upper}\")::join('|')}", "l" to listOf(mapOf("codec" to "aac"), mapOf("codec" to "eac3"))))
        assertEquals("x", r("{a::default('x')}"))
        assertEquals("10.4 GB", r("{a::sbytes}", "a" to 11_166_914_970L))
        assertEquals("25.8 Mbps", r("{a::sbitrate}", "a" to 25_800_000L))
        assertEquals("2h 5m", r("{a::time('[%-Hh ]%-Mm')}", "a" to 7_500_000L))
        assertEquals("45m", r("{a::time('[%-Hh ]%-Mm')}", "a" to 2_700_000L))
    }

    @Test fun testesECondicionais() {
        assertEquals("sim", r("{a::exists[\"sim\"||\"nao\"]}", "a" to "x"))
        assertEquals("nao", r("{a::exists[\"sim\"||\"nao\"]}"))
        assertEquals("sim", r("{a::istrue[\"sim\"||\"nao\"]}", "a" to true))
        assertEquals("sim", r("{a::isfalse[\"sim\"||\"nao\"]}", "a" to false))
        assertEquals("sim", r("{a::=debrid[\"sim\"||\"nao\"]}", "a" to "debrid"))
        assertEquals("sim", r("{a::>0[\"sim\"||\"nao\"]}", "a" to 3))
        assertEquals("nao", r("{a::<0[\"sim\"||\"nao\"]}", "a" to 3))
        assertEquals("sim", r("{a::in('DV')[\"sim\"||\"nao\"]}", "a" to listOf("HDR", "dv")))
        assertEquals("sim", r("{a::exists::and::b::istrue[\"sim\"||\"nao\"]}", "a" to "x", "b" to true))
        assertEquals("nao", r("{a::exists::and::b::istrue[\"sim\"||\"nao\"]}", "a" to "x", "b" to false))
        assertEquals("sim", r("{a::>0::or::a::<0[\"sim\"||\"nao\"]}", "a" to -2))
        assertEquals("sim", r("{a::exists::isfalse[\"sim\"||\"nao\"]}"))
    }

    @Test fun condicionalAninhadaComAspasEscapadas() {
        val t = "{a::exists[\"x{b::exists[\\\"[{b}]\\\"||\\\"-\\\"]}y\"||\"\"]}"
        assertEquals("x[1]y", r(t, "a" to "a", "b" to 1))
        assertEquals("x-y", r(t, "a" to "a"))
        val t3 = "{a::exists[\"{l::exists[\\\"{l::each(\\\\\\\"{track.codec}\\\\\\\")::join(',')}\\\"||\\\"\\\"]}\"||\"\"]}"
        assertEquals("aac,dts", r(t3, "a" to 1, "l" to listOf(mapOf("codec" to "aac"), mapOf("codec" to "dts"))))
    }

    @Test fun opcionalSomeSeFaltaVariavel() {
        assertEquals("10.4 GB / 20.0 GB", r("{a::sbytes}{? / {f::sbytes}?}", "a" to 11_166_914_970L, "f" to 21_474_836_480L))
        assertEquals("10.4 GB", r("{a::sbytes}{? / {f::sbytes}?}", "a" to 11_166_914_970L))
    }

    @Test fun variavelAusenteNaoDerruba() {
        assertEquals("", r("{nao.existe}"))
        assertEquals("", r("{nao.existe::replace('a','b')::smallcaps::sbytes::time('%M')}"))
        assertEquals("ab", r("a{nao.existe}b"))
    }

    @Test fun modeloInvalidoDaErroEDevolveVazio() {
        for (t in listOf("{a", "{a::foo}", "{a::exists[\"x\"}", "{? x", "{a::replace('x}", "{}")) {
            assertNotNull(t, StreamTemplateEngine.check(t))
            assertEquals("", r(t, "a" to 1))
        }
        assertNull(StreamTemplateEngine.check("texto puro {a}"))
    }

    @Test fun tetoDeTamanhoDoModelo() {
        val big = "a".repeat(StreamTemplateEngine.MAX_TEMPLATE + 1)
        assertNotNull(StreamTemplateEngine.check(big))
        assertEquals("", r(big))
        assertNull(StreamTemplateEngine.check("a".repeat(StreamTemplateEngine.MAX_TEMPLATE)))
    }

    @Test fun tetoDeProfundidade() {
        val fundo = "{? ".repeat(200) + "x" + " ?}".repeat(200)
        assertTrue(StreamTemplateEngine.check(fundo)!!.contains("aninhamento"))
        assertEquals("", r(fundo))
        val ok = "{? ".repeat(30) + "x" + " ?}".repeat(30)
        assertNull(StreamTemplateEngine.check(ok))
        assertEquals("x", r(ok))
    }

    @Test fun tetoDeTamanhoDaSaida() {
        val v = mapOf<String, Any?>("a" to "z".repeat(5000))
        val res = StreamTemplateEngine.renderResult("{a}{a}", v)
        assertEquals("", res.text)
        assertNotNull(res.error)
        assertFalse(StreamTemplateEngine.renderResult("{a}", v).text.isEmpty())
    }

    @Test fun desempenho200Fontes() {
        val name = usuario().get("name").asString
        val desc = usuario().get("description").asString
        val v = StreamFormatValues.sample()
        StreamTemplateEngine.render(name, v); StreamTemplateEngine.render(desc, v)
        // Melhor de 3 rodadas, para uma pausa do coletor de lixo não reprovar o teste.
        val ms = (1..3).minOf {
            val t0 = System.nanoTime()
            repeat(200) { StreamTemplateEngine.render(name, v); StreamTemplateEngine.render(desc, v) }
            (System.nanoTime() - t0) / 1_000_000
        }
        println("200 fontes em $ms ms")
        assertTrue("levou $ms ms", ms < 100)
    }

    @Test fun importaJson() {
        val ok = StreamFormatPrefs.parseImport("""{"name":"a","description":"b"}""")
        assertEquals("a" to "b", ok.getOrThrow())
        assertTrue(StreamFormatPrefs.parseImport("nada").isFailure)
        assertTrue(StreamFormatPrefs.parseImport("{}").isFailure)
    }
}
