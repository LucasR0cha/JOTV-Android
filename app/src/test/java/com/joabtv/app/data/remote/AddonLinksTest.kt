package com.joabtv.app.data.remote

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonLinksTest {

    @Test fun normaliza_stremio_e_sem_manifest() {
        assertEquals("https://torrentio.strem.fun/manifest.json", AddonLinks.normalizeManifestUrl("stremio://torrentio.strem.fun"))
        assertEquals("https://a.com/x/manifest.json", AddonLinks.normalizeManifestUrl("  a.com/x/ "))
        assertEquals("http://a.com/manifest.json", AddonLinks.normalizeManifestUrl("http://a.com/manifest.json"))
        assertEquals("https://a.com/Canais%20|%2024h/manifest.json", AddonLinks.normalizeManifestUrl("https://a.com/Canais | 24h"))
        assertEquals("https://a.com/a%7Cb/manifest.json", AddonLinks.normalizeManifestUrl("https://a.com/a%7Cb"))
        assertEquals("", AddonLinks.normalizeManifestUrl("   "))
    }

    @Test fun configuredUrl_igual_ao_webos() {
        // encodeURIComponent(JSON.stringify({"token":"a b","hd":"on","n":"5"})) no navegador.
        val url = AddonLinks.configuredUrl(
            "https://x.dev/manifest.json",
            linkedMapOf("token" to "a b", "hd" to "on", "n" to "5"),
        )
        assertEquals("https://x.dev/%7B%22token%22%3A%22a%20b%22%2C%22hd%22%3A%22on%22%2C%22n%22%3A%225%22%7D/manifest.json", url)
        // Sem escape de HTML do Gson ("=" continuaria "=" no JSON, e vira %3D no link).
        assertTrue(AddonLinks.configuredUrl("https://x.dev", mapOf("k" to "a=b")).contains("%22a%3Db%22"))
    }

    @Test fun catalogos_so_filme_e_serie_sem_extra_obrigatorio() {
        val m = JsonParser.parseString(
            """{"catalogs":[
              {"type":"movie","id":"top","name":"Populares"},
              {"type":"series","id":"s1"},
              {"type":"tv","id":"canais","name":"Canais"},
              {"type":"movie","id":"busca","extra":[{"name":"search","isRequired":true}]},
              {"type":"movie","id":"genero","extraRequired":["genre"]},
              {"type":"movie","id":"opcional","name":"Opc","extra":[{"name":"skip"}]},
              {"type":"movie","name":"sem id"}
            ]}""",
        ).asJsonObject
        val c = AddonLinks.homeCatalogs(m)
        assertEquals(listOf("top", "s1", "opcional"), c.map { it.id })
        assertEquals("s1", c[1].name) // sem nome usa o id
    }

    @Test fun nome_do_catalogo_vem_do_manifest_inteiro() {
        val m = JsonParser.parseString(
            """{"id":"org.x","catalogs":[
              {"type":"movie","id":"snoak_netflix_top10_movies","name":"Netflix · Top 10","extra":[{"name":"genre","isRequired":true,"options":["BR"]}]},
              {"type":"series","id":"snoak_netflix_top10_series","name":"Netflix · Top 10"},
              {"type":"anime","id":"kitsu","name":"Kitsu"},
              {"type":"movie","id":"sem_nome"},
              {"type":"movie","id":"nome_branco","name":"  "}
            ]}""",
        ).asJsonObject
        // Catálogo que exige gênero e tipo fora de filme e série ficam fora do cache da Início, mas o nome existe.
        assertEquals("Netflix · Top 10", AddonLinks.catalogName(m, "movie", "snoak_netflix_top10_movies"))
        assertEquals("Netflix · Top 10", AddonLinks.catalogName(m, "series", "snoak_netflix_top10_series"))
        assertEquals("Kitsu", AddonLinks.catalogName(m, "anime", "kitsu"))
        // O tipo conta, o mesmo id de outro tipo não é este catálogo.
        assertNull(AddonLinks.catalogName(m, "series", "snoak_netflix_top10_movies"))
        assertNull(AddonLinks.catalogName(m, "movie", "sem_nome"))
        assertNull(AddonLinks.catalogName(m, "movie", "nome_branco"))
        assertNull(AddonLinks.catalogName(m, "movie", "nao_existe"))
        assertNull(AddonLinks.catalogName(JsonParser.parseString("""{"id":"org.y"}""").asJsonObject, "movie", "x"))
    }

    @Test fun catalogos_do_descobrir_trazem_os_filtros_do_manifest() {
        val m = JsonParser.parseString(
            """{"id":"org.x","name":"Streaming","catalogs":[
              {"type":"movie","id":"top","name":"Top 10","extra":[{"name":"genre","options":["Ação","Drama"]},{"name":"skip"}]},
              {"type":"movie","id":"ano","name":"Por ano","extra":[{"name":"year","options":["2025","2024"],"isRequired":true},{"name":"genre","options":["Ação"]}]},
              {"type":"series","id":"antigo","name":"Antigo","extraSupported":["genre","skip"],"extraRequired":["genre"],"genres":["Anime","Comédia"]},
              {"type":"movie","id":"busca","extra":[{"name":"search","isRequired":true}]},
              {"type":"movie","id":"sem-opcoes","extra":[{"name":"studio","isRequired":true}]},
              {"type":"tv","id":"canais"},
              {"type":"series","id":"simples"}
            ]}""",
        ).asJsonObject
        val c = AddonLinks.discoverCatalogs(m, "https://x.dev")
        // Busca obrigatória, filtro obrigatório sem opções e tipo tv ficam de fora.
        assertEquals(listOf("top", "ano", "antigo", "simples"), c.map { it.id })
        assertEquals("https://x.dev", c[0].base)
        assertEquals(listOf("Ação", "Drama"), c[0].genres)
        assertFalse(c[0].extras.single().required)
        // Filtro obrigatório com opções entra e fica sem a escolha "Todos".
        assertEquals(listOf("year", "genre"), c[1].extras.map { it.name })
        assertTrue(c[1].extras[0].required)
        // Formato antigo, com genres solto no catálogo e extraRequired.
        assertEquals(listOf("Anime", "Comédia"), c[2].genres)
        assertTrue(c[2].genreRequired)
        assertTrue(c[3].extras.isEmpty())
    }

    @Test fun manifest_do_cinemeta_no_descobrir() {
        // Estrutura do manifest real do Cinemeta (listas encurtadas). O genre do catálogo New são anos e é obrigatório.
        val m = JsonParser.parseString(
            """{"id":"com.linvo.cinemeta","name":"Cinemeta","catalogs":[
              {"id":"top","type":"movie","name":"Popular","genres":["Action","Drama"],"extra":[{"name":"genre","options":["Action","Drama"]},{"name":"search"},{"name":"skip"}]},
              {"id":"year","type":"movie","name":"New","genres":["2026","2025"],"extra":[{"name":"genre","options":["2026","2025"],"isRequired":true},{"name":"skip"}],"extraRequired":["genre"]},
              {"id":"last-videos","type":"series","name":"Last videos","extra":[{"name":"lastVideosIds","isRequired":true}],"extraRequired":["lastVideosIds"]}
            ]}""",
        ).asJsonObject
        val c = AddonLinks.discoverCatalogs(m, "https://v3-cinemeta.strem.io")
        assertEquals(listOf("top", "year"), c.map { it.id })
        // Busca sem opções não vira filtro, e o gênero opcional fica com a lista do extra.
        assertEquals(listOf("genre"), c[0].extras.map { it.name })
        assertEquals(listOf("Action", "Drama"), c[0].extras[0].options)
        assertFalse(c[0].extras[0].required)
        assertTrue(c[1].extras[0].required)
        assertEquals("2026", c[1].extras[0].options.first())
        assertEquals("Cinemeta", c[0].addonName)
    }

    @Test fun filtro_do_catalogo_tem_teto_de_opcoes() {
        val many = (1..1500).joinToString(",") { "\"o$it\"" }
        val m = JsonParser.parseString(
            """{"id":"org.x","name":"X","catalogs":[
              {"type":"movie","id":"a","extra":[{"name":"genre","options":[$many]}]},
              {"type":"series","id":"b","genres":[$many]}
            ]}""",
        ).asJsonObject
        val c = AddonLinks.discoverCatalogs(m, "https://x.dev")
        assertEquals(1000, c[0].extras.single().options.size)
        assertEquals("o1", c[0].extras.single().options.first())
        // O formato antigo tem o mesmo teto.
        assertEquals(1000, c[1].extras.single().options.size)
    }

    @Test fun endereco_do_catalogo_com_filtros_e_skip() {
        assertEquals("https://x.dev/catalog/movie/top.json", AddonLinks.catalogUrl("https://x.dev/manifest.json", "movie", "top"))
        assertEquals(
            "https://x.dev/catalog/movie/top/genre=A%C3%A7%C3%A3o&year=2024&skip=40.json",
            AddonLinks.catalogUrl("https://x.dev/", "movie", "top", linkedMapOf("genre" to "Ação", "year" to "2024", "skip" to "9", "vazio" to ""), 40),
        )
        assertEquals("https://x.dev/catalog/series/a%2Fb.json", AddonLinks.catalogUrl("https://x.dev", "series", "a/b"))
    }

    @Test fun link_capturado_valido() {
        assertEquals(
            "https://torrentio.strem.fun/providers=yts%7Csort=qualitysize/manifest.json",
            AddonLinks.capturedLink("stremio://torrentio.strem.fun/providers=yts%7Csort=qualitysize/manifest.json"),
        )
        assertEquals(
            "https://x.dev/abc/manifest.json",
            AddonLinks.capturedLink("Copie o link: https://x.dev/abc/manifest.json e cole no Stremio"),
        )
    }

    @Test fun link_capturado_invalido() {
        assertNull(AddonLinks.capturedLink(null))
        assertNull(AddonLinks.capturedLink("https://x.dev/configure"))
        assertNull(AddonLinks.capturedLink("javascript:alert(1)//manifest.json"))
        assertNull(AddonLinks.capturedLink("file:///sdcard/manifest.json"))
        assertNull(AddonLinks.capturedLink("intent://x.dev/manifest.json#Intent;end"))
        assertNull(AddonLinks.capturedLink("https://user@evil/manifest.json"))
        assertNull(AddonLinks.capturedLink("texto sem link"))
    }

    @Test fun esquemas_permitidos() {
        assertTrue(AddonLinks.allowedScheme("https://a.com"))
        assertTrue(AddonLinks.allowedScheme("stremio://a.com/manifest.json"))
        assertFalse(AddonLinks.allowedScheme("intent://x"))
        assertFalse(AddonLinks.allowedScheme("file:///etc"))
    }

    @Test fun catalogo_da_comunidade() {
        val json = """{"addons":[
          {"transportUrl":"https://a.dev/manifest.json","manifest":{"id":"a","name":"A","types":["movie"],
            "resources":["stream",{"name":"subtitles"}],"behaviorHints":{"configurationRequired":true},
            "config":[{"key":"token","type":"password","required":true},{"key":"q","type":"select","options":["1080p","720p"]}]}},
          {"transportUrl":"stremio://b.dev/manifest.json","manifest":{"id":"b"}},
          {"transportUrl":"https://c.dev/manifest.json"}
        ]}"""
        val l = AddonLinks.parseCommunity(json)
        assertEquals(1, l.size)
        val a = l[0]
        assertEquals(listOf("stream", "subtitles"), a.resources)
        assertTrue(a.configRequired && a.configurable)
        assertEquals(listOf("token", "q"), a.config.map { it.key })
        assertEquals("token", a.config[0].title)
        assertEquals(listOf("1080p", "720p"), a.config[1].options)
    }

    @Test
    fun siteOfIgnoraSubdominio() {
        assertEquals("strem.fun", AddonLinks.siteOf("https://torrentio.strem.fun/configure"))
        assertEquals("strem.fun", AddonLinks.siteOf("stremio://torrentio.strem.fun/abc/manifest.json"))
        assertEquals("exemplo.com.br", AddonLinks.siteOf("https://a.b.exemplo.com.br/manifest.json"))
        assertEquals("localhost", AddonLinks.siteOf("http://localhost:7000/manifest.json"))
        assertEquals("", AddonLinks.siteOf("javascript:alert(1)"))
    }

    @Test
    fun capturedLinkRecusaHostEstranho() {
        assertNull(AddonLinks.capturedLink("""https://strem.fun\.evil.com/manifest.json"""))
        assertNull(AddonLinks.capturedLink("https://evil.com%2Fstrem.fun/manifest.json"))
        org.junit.Assert.assertNotNull(AddonLinks.capturedLink("stremio://torrentio.strem.fun:443/x/manifest.json"))
    }

    // ── Catálogos do BingeCat. addon-catalogs.json e bingecat-manifest.json são os mesmos arquivos do teste da web. ──

    private fun fixture(name: String) = JsonParser.parseString(javaClass.getResource("/fixtures/$name")!!.readText()).asJsonObject
    private val common by lazy { fixture("addon-catalogs.json") }
    private val bingecat by lazy { fixture("bingecat-manifest.json") }

    private fun expected(e: com.google.gson.JsonElement): AddonCatalog? = if (e.isJsonNull) null else e.asJsonObject.let { o ->
        AddonCatalog(
            o["type"].asString, o["id"].asString, o["name"].asString, o["home"].asBoolean,
            o.getAsJsonObject("extra").entrySet().associate { it.key to it.value.asString },
        )
    }

    @Test fun `casos 1 a 14 a regra de cada catalogo e a mesma da web`() {
        val cases = common.getAsJsonArray("catalogs")
        assertTrue(cases.size() >= 17)
        cases.forEach { el ->
            val c = el.asJsonObject
            assertEquals("caso ${c["case"]} ${c["title"]}", expected(c["android"]), AddonLinks.catalogRule(c.getAsJsonObject("catalog")))
        }
    }

    @Test fun `caso 8 o filtro obrigatorio vai no pedido na ordem do manifest e o None nao vai`() {
        val c = JsonParser.parseString(
            """{"type":"movie","id":"top_only","name":"Top","extra":[
              {"name":"year","isRequired":true,"options":["2026"]},
              {"name":"genre","isRequired":true,"default":"Top","options":["Top","Ação"]},
              {"name":"region","isRequired":true,"default":"None"},{"name":"skip"}]}""",
        ).asJsonObject
        val r = AddonLinks.catalogRule(c)!!
        assertEquals(listOf("year", "genre"), r.extra.keys.toList())
        val base = "https://addon.test"
        assertEquals("$base/catalog/movie/top_only/year=2026&genre=Top.json", AddonLinks.catalogUrl(base, r.type, r.id, r.extra))
        // Tabela do pedido da Regra 1.
        val top = AddonLinks.catalogRule(common.getAsJsonArray("catalogs").map { it.asJsonObject }.first { it["case"].asInt == 8 }.getAsJsonObject("catalog"))!!
        assertEquals("$base/catalog/movie/top_only/genre=Top.json", AddonLinks.catalogUrl(base, top.type, top.id, top.extra))
        assertEquals("$base/catalog/movie/top_only/genre=Top&skip=20.json", AddonLinks.catalogUrl(base, top.type, top.id, top.extra, 20))
        val byId = AddonLinks.homeCatalogs(bingecat).associateBy { it.id }
        val cs = byId.getValue("aicat_cs_34429242")
        assertEquals("$base/catalog/movie/aicat_cs_34429242.json", AddonLinks.catalogUrl(base, cs.type, cs.id, cs.extra))
        assertEquals("$base/catalog/movie/aicat_cs_34429242/skip=20.json", AddonLinks.catalogUrl(base, cs.type, cs.id, cs.extra, 20))
        val all = byId.getValue("aicat_cs_34430951")
        assertEquals("$base/catalog/all/aicat_cs_34430951.json", AddonLinks.catalogUrl(base, all.type, all.id, all.extra))
        assertEquals("$base/catalog/all/aicat_cs_34430951/skip=20.json", AddonLinks.catalogUrl(base, all.type, all.id, all.extra, 20))
    }

    @Test fun `caso 15 o manifest inteiro do BingeCat da 426 aceitos no Android`() {
        val want = common.getAsJsonObject("manifest").getAsJsonObject("android")
        val c = AddonLinks.homeCatalogs(bingecat)
        assertEquals(431, bingecat.getAsJsonArray("catalogs").size())
        assertEquals(want["accepted"].asInt, c.size)
        assertEquals(426, c.size)
        assertEquals(want["movie"].asInt, c.count { it.type == "movie" })
        assertEquals(want["series"].asInt, c.count { it.type == "series" })
        assertEquals(want["all"].asInt, c.count { it.type == "all" })
        assertEquals(0, c.count { it.type.startsWith("anime") })
        assertEquals(want["home"].asInt, c.count { it.home })
        assertEquals(want["withExtra"].asInt, c.count { it.extra.isNotEmpty() })
        assertEquals(
            listOf("aicat_list_217823", "aicat_list_217824", "aicat_list_217825", "aicat_list_217826", "aicat_random_public_movie", "aicat_random_public_series"),
            c.filter { it.home }.map { it.id },
        )
        assertTrue(c.none { it.id.startsWith("aicat_search_dummy") || it.id.startsWith("aicat_external") })
    }

    @Test fun `casos 16 a 20 o tipo de cada item e o mesmo da web`() {
        val metas = common.getAsJsonArray("metas")
        assertTrue(metas.size() >= 13)
        metas.forEach { el ->
            val m = el.asJsonObject
            val meta = m.getAsJsonObject("meta")
            fun s(k: String) = meta[k]?.asString.orEmpty()
            assertEquals("caso ${m["case"]} ${meta}", m["kind"].asString, AddonLinks.metaKind(s("type"), s("id"), s("imdb_id"), m["catalogType"].asString))
        }
    }

    @Test fun `casos 18 e 20 o par no TMDB de cada id`() {
        assertNull(AddonLinks.tmdbOf("tmdb:73361", "", "drop"))
        assertEquals(TmdbLink(tmdb = 73361), AddonLinks.tmdbOf("tmdb:series:73361", "", "series"))
        assertEquals(TmdbLink(tmdb = 73361), AddonLinks.tmdbOf("tmdb:tv:73361", "", "series"))
        assertEquals(TmdbLink(tmdb = 73361), AddonLinks.tmdbOf("tmdb:movie:73361", "", "movie"))
        // Em catálogo de série o tmdb sem tipo vale, como antes.
        assertEquals(TmdbLink(tmdb = 73361), AddonLinks.tmdbOf("tmdb:73361", "", "series"))
        assertEquals(TmdbLink(lookup = "tt0388629"), AddonLinks.tmdbOf("tt0388629", "", "find"))
        assertEquals(TmdbLink(lookup = "81189", source = "tvdb_id"), AddonLinks.tmdbOf("tvdb:81189", "", "find"))
        // kitsu sem imdb_id não acha par e o item fica de fora. Com o imdb_id acha.
        assertNull(AddonLinks.tmdbOf("kitsu:856", "", "series"))
        assertNull(AddonLinks.tmdbOf("mal:21", "", "movie"))
        assertEquals(TmdbLink(lookup = "tt0388629"), AddonLinks.tmdbOf("kitsu:856", "tt0388629", "series"))
        assertEquals("find", AddonLinks.metaKind("", "kitsu:856", "tt0388629", "all"))
    }

    @Test fun `caso 41 a regra passa pelo manifest inteiro em menos de 50 ms`() {
        AddonLinks.homeCatalogs(bingecat)
        val t0 = System.nanoTime()
        val c = AddonLinks.homeCatalogs(bingecat)
        val ms = (System.nanoTime() - t0) / 1_000_000.0
        assertEquals(426, c.size)
        assertTrue("levou $ms ms", ms < 50)
    }
}
