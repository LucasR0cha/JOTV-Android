package com.joabtv.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {

    private val a = "https://a.com"
    private val b = "https://b.com"
    private fun ref(base: String, id: String, type: String = "movie") = HomeCatalogRef(base, type, id, "Cat $id", "Addon")

    @Test
    fun `quem ja usava mantem as fileiras marcadas e o resto do addon antigo entra desligado`() {
        val legacy = listOf(ref(a, "top"))
        val saved = HomeLayout.default(legacy)
        val out = HomeLayout.normalize(saved, setOf(a), listOf(ref(a, "top"), ref(a, "novos")), autoOnBases = emptySet())
        assertEquals(SystemRow.CONTINUE.key, out[0].key)
        assertEquals(SystemRow.NEW_EPISODES.key, out[1].key)
        assertEquals(ref(a, "top").key, out[2].key)
        assertTrue(out[2].enabled)
        val novos = out.first { it.key == ref(a, "novos").key }
        assertFalse(novos.enabled)
        assertEquals(SystemRow.GENRES.key, out.last().key)
    }

    @Test
    fun `addon instalado depois entra ligado no fim antes dos generos`() {
        val saved = HomeLayout.default(emptyList())
        val out = HomeLayout.normalize(saved, setOf(b), listOf(ref(b, "x"), ref(b, "y", "series")), autoOnBases = setOf(b))
        val keys = out.map { it.key }
        assertTrue(out.first { it.key == ref(b, "x").key }.enabled)
        assertTrue(out.first { it.key == ref(b, "y", "series").key }.enabled)
        assertEquals(SystemRow.GENRES.key, keys.last())
        assertEquals(keys.indexOf(ref(b, "x").key) + 1, keys.indexOf(ref(b, "y", "series").key))
    }

    @Test
    fun `addon removido sai e addon sem manifest ainda guarda a escolha`() {
        val saved = HomeLayout.default(listOf(ref(a, "top"), ref(b, "z")))
        // b continua instalado mas o manifest dele ainda não foi lido. a foi removido.
        val out = HomeLayout.normalize(saved, setOf(b), emptyList(), autoOnBases = emptySet())
        assertNull(out.firstOrNull { it.key == ref(a, "top").key })
        assertTrue(out.first { it.key == ref(b, "z").key }.enabled)
    }

    @Test
    fun `nome dado pela pessoa fica e nome do catalogo acompanha o manifest`() {
        val saved = listOf(HomeRowPref(ref(a, "top").key, true, "Meus filmes", ref(a, "top")))
        val renamed = HomeCatalogRef(a, "movie", "top", "Top da semana", "Addon A")
        val out = HomeLayout.normalize(saved, setOf(a), listOf(renamed), emptySet())
        val r = out.first { it.key == renamed.key }
        assertEquals("Meus filmes", r.displayTitle)
        assertEquals("Top da semana", r.defaultTitle)
    }

    @Test
    fun `mover troca com a vizinha visivel e generos nao sai do fim`() {
        val l = HomeLayout.normalize(HomeLayout.default(emptyList()), emptySet(), emptyList(), emptySet())
        val first = l[0].key
        val second = l[1].key
        val down = HomeLayout.move(l, first, 1)
        assertEquals(second, down[0].key)
        assertEquals(first, down[1].key)
        assertTrue(HomeLayout.move(l, first, -1) === l)
        assertTrue(HomeLayout.move(l, SystemRow.GENRES.key, -1) === l)
        val beforeGenres = l[l.size - 2].key
        assertTrue(HomeLayout.move(l, beforeGenres, 1) === l)
        // Com filtro, pula as desligadas.
        val off = l.mapIndexed { i, r -> if (i == 1) r.copy(enabled = false) else r }
        val jumped = HomeLayout.move(off, off[0].key, 1) { it.enabled }
        assertEquals(off[0].key, jumped[2].key)
    }

    @Test
    fun `restaurar liga as fixas, tira nomes e mantem as de addon`() {
        val cur = listOf(
            HomeRowPref(SystemRow.GENRES.key, false),
            HomeRowPref(ref(a, "top").key, false, "Outro nome", ref(a, "top")),
            HomeRowPref(SystemRow.CONTINUE.key, false, "Retomar"),
        )
        val out = HomeLayout.reset(cur)
        assertEquals(SystemRow.CONTINUE.key, out[0].key)
        assertTrue(out[0].enabled)
        assertEquals("", out[0].title)
        val addon = out.first { it.ref != null }
        assertFalse(addon.enabled)
        assertEquals("", addon.title)
        assertEquals(SystemRow.GENRES.key, out.last().key)
    }

    @Test
    fun `salvar e ler devolve o mesmo layout`() {
        val l = listOf(
            HomeRowPref(SystemRow.TRAILERS.key, false, "Trailers novos"),
            HomeRowPref(ref(a, "top").key, true, "", ref(a, "top")),
        )
        assertEquals(l, HomeLayout.decode(HomeLayout.encode(l)))
        assertNull(HomeLayout.decode(""))
        val addons = mapOf(a to CachedAddon("A", listOf(com.joabtv.app.data.remote.AddonCatalog("movie", "top", "Top"))))
        assertEquals(addons, HomeLayout.decodeAddons(HomeLayout.encodeAddons(addons)))
    }

    // ── Catálogos do BingeCat (casos 26, 29 e 33 do contrato de 07/12) ──

    private val binge = "https://binge.test/TESTE"

    private fun manifest(edit: (com.google.gson.JsonObject) -> Unit = {}): com.google.gson.JsonObject =
        com.google.gson.JsonParser.parseString(javaClass.getResource("/fixtures/bingecat-manifest.json")!!.readText()).asJsonObject.also(edit)

    private fun cache(m: com.google.gson.JsonObject, base: String = binge) =
        mapOf(base to CachedAddon(m["name"].asString, com.joabtv.app.data.remote.AddonLinks.homeCatalogs(m), m["id"].asString))

    private fun addonRows(l: List<HomeRowPref>, base: String = binge) = l.filter { it.ref?.base == base }

    @Test fun `caso 26 o BingeCat instalado registra so as 6 fileiras da Inicio`() {
        val meta = cache(manifest())
        val avail = HomeLayout.available(listOf(AddonEntry("$binge/manifest.json")), meta)
        assertEquals(6, avail.size)
        val out = HomeLayout.normalize(HomeLayout.default(emptyList()), setOf(binge), avail, autoOnBases = setOf(binge))
        val rows = addonRows(out)
        assertEquals(6, rows.size)
        assertTrue(rows.all { it.enabled })
        assertEquals(setOf("aicat_list_217823", "aicat_list_217824", "aicat_list_217825", "aicat_list_217826", "aicat_random_public_movie", "aicat_random_public_series"),
            rows.mapTo(HashSet()) { it.ref!!.id })
        assertEquals(6 to 426, HomeLayout.rowCounts(out, meta)[binge])
        val (on, all) = HomeLayout.rowCounts(out, meta).getValue(binge)
        assertEquals(
            "Bingecat AI Assistant - Teste instalado. 6 de 426 fileiras na Início. Escolha outras em Fileiras.",
            HomeLayout.installText(meta.getValue(binge).name, on, all),
        )
    }

    @Test fun `caso 29 addon comum sem showInHome fica como antes`() {
        val c = "https://comum.test"
        val cats = (1..25).map { com.joabtv.app.data.remote.AddonCatalog("movie", "c$it", "Catálogo $it") }
        val meta = mapOf(c to CachedAddon("Comum", cats, "org.comum"))
        val avail = HomeLayout.available(listOf(AddonEntry("$c/manifest.json")), meta)
        assertEquals(25, avail.size)
        val out = HomeLayout.normalize(HomeLayout.default(emptyList()), setOf(c), avail, autoOnBases = setOf(c))
        val rows = addonRows(out, c)
        assertEquals(25, rows.size)
        assertEquals(10, rows.count { it.enabled })
        assertEquals(10 to 25, HomeLayout.rowCounts(out, meta)[c])
        assertEquals("Comum instalado. 10 de 25 fileiras na Início. Escolha outras em Fileiras.", HomeLayout.installText("Comum", 10, 25))
        // Sem cache o total é o do layout, como antes.
        assertEquals(10 to 25, HomeLayout.rowCounts(out, emptyMap())[c])
    }

    @Test fun `caso 33 lista nova do manifest entra na Inicio so com showInHome verdadeiro`() {
        val entries = listOf(AddonEntry("$binge/manifest.json"))
        val v1 = HomeLayout.normalize(HomeLayout.default(emptyList()), setOf(binge), HomeLayout.available(entries, cache(manifest())), setOf(binge))
        fun v2(home: Boolean) = manifest { m ->
            m.getAsJsonArray("catalogs").add(com.google.gson.JsonParser.parseString(
                """{"type":"movie","id":"aicat_list_217900","name":"Lista nova","showInHome":$home,"extra":[{"name":"skip"}]}""",
            ))
        }
        val on = HomeLayout.normalize(v1, setOf(binge), HomeLayout.available(entries, cache(v2(true))), setOf(binge))
        assertEquals(7, addonRows(on).count { it.enabled })
        assertTrue(addonRows(on).first { it.ref!!.id == "aicat_list_217900" }.enabled)
        // Com showInHome falso ela fica só no cache (o painel Fileiras mostra) e a Início não muda.
        val off = HomeLayout.normalize(v1, setOf(binge), HomeLayout.available(entries, cache(v2(false))), setOf(binge))
        assertEquals(v1, off)
        assertEquals(6 to 427, HomeLayout.rowCounts(off, cache(v2(false)))[binge])
    }

    @Test fun `cache do manifest guarda home falso e o filtro na ordem e le o cache antigo`() {
        val cats = listOf(
            com.joabtv.app.data.remote.AddonCatalog("all", "aicat_cs_1", "Airing", home = false),
            com.joabtv.app.data.remote.AddonCatalog("movie", "top_only", "Top", extra = linkedMapOf("year" to "2026", "genre" to "Top")),
        )
        val raw = HomeLayout.encodeAddons(mapOf(a to CachedAddon("A", cats, "org.a")))
        val back = HomeLayout.decodeAddons(raw).getValue(a).catalogs
        assertEquals(cats, back)
        assertEquals(listOf("year", "genre"), back[1].extra.keys.toList())
        assertFalse(raw.contains("\"h\":true"))
        // Cache de antes, sem h e sem x, lê home verdadeiro e sem filtro.
        val old = HomeLayout.decodeAddons("""{"$a":{"n":"A","id":"org.a","c":[{"t":"movie","i":"top","n":"Top"}]}}""").getValue(a).catalogs.single()
        assertTrue(old.home)
        assertTrue(old.extra.isEmpty())
    }

    @Test
    fun `layout do backup do computador vira o daqui na mesma ordem`() {
        val top = ref(a, "top")
        // Como o webOS, o Tizen e o computador gravam. "popular" não tem par aqui.
        val raw = """[{"k":"cat:${top.key}","e":true,"t":"Meus tops"},{"k":"cw","e":true},{"k":"popular","e":true},
            {"k":"cat:$b|series|semnome","e":false},{"k":"rec","e":false},{"k":"col:c1","e":true},{"k":"genres","e":true}]"""
        val out = HomeLayout.fromBackup(raw, listOf(top))!!
        assertEquals(listOf(top.key, SystemRow.CONTINUE.key, "$b|series|semnome", SystemRow.RECOMMENDED.key, "col:c1", SystemRow.GENRES.key), out.map { it.key })
        assertEquals("Meus tops", out[0].title)
        assertEquals(top, out[0].ref)
        // Sem o catálogo no backup a chave basta, e o nome vem do manifest depois.
        assertEquals(HomeCatalogRef(b, "series", "semnome", "", ""), out[2].ref)
        assertFalse(out[2].enabled)
        assertFalse(out[3].enabled)
    }

    @Test
    fun `layout do backup do Android continua igual e o que nao se aproveita nao apaga a Inicio`() {
        val saved = listOf(HomeRowPref(SystemRow.TRAILERS.key, false, "Trailers"), HomeRowPref(ref(a, "top").key, true, "", ref(a, "top")))
        assertEquals(saved, HomeLayout.fromBackup(HomeLayout.encode(saved), emptyList()))
        assertNull(HomeLayout.fromBackup("""[{"k":"popular","e":true},{"k":"cat:sem-barra"}]""", emptyList()))
        assertNull(HomeLayout.fromBackup("nada", emptyList()))
    }
}
