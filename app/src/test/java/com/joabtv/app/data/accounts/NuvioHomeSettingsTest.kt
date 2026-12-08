package com.joabtv.app.data.accounts

import com.joabtv.app.data.local.HomeCatalogRef
import com.joabtv.app.data.local.HomeLayout
import com.joabtv.app.data.local.HomeRowPref
import com.joabtv.app.data.local.SystemRow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Casos 1 a 9, 13 e 14 do contrato da Início e pôsteres da Nuvio (docs/superpowers/specs/2026-11-28). */
class NuvioHomeSettingsTest {
    private val a = "https://a.example"
    private val b = "https://b.example"
    private val c = "https://c.example"
    // O id do addon c tem dois-pontos, como alguns manifests de verdade.
    private val ids = mapOf(a to "org.a", b to "org.b", c to "com.exemplo:app")

    private fun ref(base: String, id: String, type: String = "movie") = HomeCatalogRef(base, type, id, "Cat $id", "Addon")
    private fun cat(base: String, id: String, type: String = "movie", on: Boolean = true) = ref(base, id, type).let { HomeRowPref(it.key, on, "", it) }
    private fun col(id: String) = HomeRowPref(HomeLayout.COL_PREFIX + id, true, "", null, "Coleção $id")

    /** Layout como o JOTV monta. Fixas no topo, 9 catálogos, 10 coleções e as prontas do JOTV no fim. */
    private fun layout(): List<HomeRowPref> =
        SystemRow.HEAD.map { HomeRowPref(it.key) } +
            listOf(cat(a, "a1"), cat(a, "a2"), cat(a, "a3", "series"), cat(b, "b1"), cat(b, "b2", "series"), cat(b, "b3"),
                cat(c, "c1"), cat(c, "c2", "series"), cat(c, "c3")) +
            (1..10).map { col("k$it") } +
            SystemRow.TAIL.map { HomeRowPref(it.key) }

    private fun catItem(addon: String, type: String, id: String, order: Int, enabled: Boolean = true, title: String = "", withKey: Boolean = true) =
        JSONObject().put("addon_id", addon).put("type", type).put("catalog_id", id).put("enabled", enabled).put("order", order)
            .put("custom_title", title).put("is_collection", false).put("collection_id", "")
            .put("key", if (withKey) "$addon:$type:$id" else "")

    private fun colItem(id: String, order: Int, enabled: Boolean = true, title: String = "", withKey: Boolean = true) =
        JSONObject().put("addon_id", "").put("type", "").put("catalog_id", "").put("enabled", enabled).put("order", order)
            .put("custom_title", title).put("is_collection", true).put("collection_id", id).put("key", if (withKey) "collection_$id" else "")

    private fun settings(items: List<JSONObject>, showType: Boolean = false) =
        JSONObject().put("show_catalog_type", showType).put("hide_unreleased_content", false).put("items", JSONArray(items))

    /** 19 itens em ordem misturada no vetor. A ordem de verdade é o campo order. */
    private fun payload19(): JSONObject {
        val items = listOf(
            colItem("k3", 4), catItem("org.b", "movie", "b1", 0, title = "  Em alta no B  "), colItem("k1", 2, enabled = false),
            catItem("com.exemplo:app", "series", "c2", 1), colItem("k10", 18), catItem("org.a", "movie", "a1", 3, enabled = false),
            colItem("k2", 5, title = "Marvel"), catItem("org.a", "series", "a3", 6), colItem("k4", 7), catItem("org.b", "movie", "b3", 8),
            colItem("k5", 9), catItem("org.c", "movie", "nada", 10), colItem("k6", 11), catItem("com.exemplo:app", "movie", "c1", 12),
            colItem("k7", 13), catItem("org.a", "movie", "a2", 14), colItem("k8", 15), catItem("org.b", "series", "b2", 16), colItem("k9", 17),
        )
        return settings(items.filter { it.optString("catalog_id") != "nada" } + catItem("com.exemplo:app", "movie", "c3", 19))
    }

    @Test fun `caso 1 a Inicio segue a ordem os escondidos e os nomes da Nuvio`() {
        val s = NuvioHome.parse(payload19())
        assertEquals(19, s.items.size)
        val r = NuvioHome.apply(layout(), s, ids)
        assertEquals(19, r.ordered)
        assertEquals(2, r.hidden)
        assertEquals(0, r.ignored)
        val mid = r.layout.drop(2).take(19)
        val expected = listOf(
            ref(b, "b1").key, ref(c, "c2", "series").key, "col:k1", ref(a, "a1").key, "col:k3", "col:k2", ref(a, "a3", "series").key,
            "col:k4", ref(b, "b3").key, "col:k5", "col:k6", ref(c, "c1").key, "col:k7", ref(a, "a2").key, "col:k8",
            ref(b, "b2", "series").key, "col:k9", "col:k10", ref(c, "c3").key,
        )
        assertEquals(expected, mid.map { it.key })
        assertEquals("Em alta no B", r.layout.first { it.key == ref(b, "b1").key }.title)
        assertEquals("Marvel", r.layout.first { it.key == "col:k2" }.displayTitle)
        assertFalse(r.layout.first { it.key == "col:k1" }.enabled)
        assertFalse(r.layout.first { it.key == ref(a, "a1").key }.enabled)
        // Fixas e prontas do JOTV ficam onde estavam.
        assertEquals(SystemRow.HEAD.map { it.key }, r.layout.take(2).map { it.key })
        assertEquals(SystemRow.TAIL.map { it.key }, r.layout.takeLast(SystemRow.TAIL.size).map { it.key })
    }

    @Test fun `caso 2 manifest id com dois pontos casa sem quebrar a chave`() {
        val s = NuvioHome.parse(settings(listOf(catItem("com.exemplo:app", "movie", "c1", 0, title = "Certo"))))
        assertEquals("com.exemplo:app:movie:c1", s.items.single().key)
        val r = NuvioHome.apply(layout(), s, ids)
        assertEquals("Certo", r.layout.first { it.key == ref(c, "c1").key }.title)
        assertEquals(1, r.ordered)
    }

    @Test fun `caso 3 item sem key monta a chave`() {
        val s = NuvioHome.parse(settings(listOf(catItem("org.a", "series", "a3", 0, withKey = false), colItem("k4", 1, withKey = false))))
        assertEquals(listOf("org.a:series:a3", "collection_k4"), s.items.map { it.key })
        assertEquals(2, NuvioHome.apply(layout(), s, ids).ordered)
    }

    @Test fun `caso 4 item sem par fica de fora e e contado`() {
        val s = NuvioHome.parse(settings(listOf(catItem("org.zzz", "movie", "x", 0), colItem("sumiu", 1), catItem("org.a", "movie", "a1", 2))))
        val r = NuvioHome.apply(layout(), s, ids)
        assertEquals(2, r.ignored)
        assertEquals(1, r.ordered)
        assertEquals(layout().map { it.key }, r.layout.map { it.key })
    }

    @Test fun `caso 5 aplicar duas vezes da o mesmo e o mesmo hash nem roda`() {
        val s = NuvioHome.parse(payload19())
        val once = NuvioHome.apply(layout(), s, ids).layout
        val twice = NuvioHome.apply(once, s, ids).layout
        assertEquals(once, twice)
        val h = NuvioHome.hash(payload19().toString())
        assertFalse(NuvioHome.shouldApply(h, h))
        assertTrue(NuvioHome.shouldApply("", h))
        assertTrue(NuvioHome.shouldApply(h, NuvioHome.hash("outro")))
    }

    @Test fun `caso 6 catalogo que nao veio mantem o estado e o lugar`() {
        val base = layout().map { if (it.key == ref(a, "a2").key) it.copy(enabled = false) else it }
        val s = NuvioHome.parse(settings(listOf(catItem("org.a", "movie", "a1", 0), catItem("org.a", "series", "a3", 1))))
        val r = NuvioHome.apply(base, s, ids)
        val a2 = r.layout.indexOfFirst { it.key == ref(a, "a2").key }
        assertEquals(base.indexOfFirst { it.key == ref(a, "a2").key }, a2)
        assertFalse(r.layout[a2].enabled)
        assertTrue(r.layout.first { it.key == ref(b, "b1").key }.enabled)
        assertEquals(base.size, r.layout.size)
    }

    @Test fun `caso 7 catalogo de busca nunca entra`() {
        // Catálogo de busca nunca fica no cache do manifest nem no layout, então o item da busca não acha par.
        val s = NuvioHome.parse(settings(listOf(catItem("org.a", "movie", "search", 0))))
        val r = NuvioHome.apply(layout(), s, ids)
        assertEquals(1, r.ignored)
        assertNull(r.layout.firstOrNull { it.ref?.id == "search" })
    }

    @Test fun `caso 8 tipo no nome so quando a Nuvio pede e o nome dado vence`() {
        val items = listOf(catItem("org.a", "movie", "a1", 0), catItem("org.a", "series", "a3", 1), catItem("org.b", "movie", "b1", 2, title = "Meu"), colItem("k1", 3))
        val on = NuvioHome.apply(layout(), NuvioHome.parse(settings(items, showType = true)), ids).layout
        assertEquals("Cat a1 - Filmes", on.first { it.key == ref(a, "a1").key }.displayTitle)
        assertEquals("Cat a3 - Séries", on.first { it.key == ref(a, "a3", "series").key }.displayTitle)
        assertEquals("Meu", on.first { it.key == ref(b, "b1").key }.displayTitle)
        assertEquals("Coleção k1", on.first { it.key == "col:k1" }.displayTitle)
        val off = NuvioHome.apply(on, NuvioHome.parse(settings(items, showType = false)), ids).layout
        assertEquals("Cat a1", off.first { it.key == ref(a, "a1").key }.displayTitle)
        assertEquals("Meu", off.first { it.key == ref(b, "b1").key }.displayTitle)
        // Sem o campo vale falso, o padrão do JOTV.
        assertFalse(NuvioHome.parse(JSONObject().put("items", JSONArray())).showType)
    }

    @Test fun `caso 9 resposta vazia nao muda nada`() {
        assertTrue(NuvioHome.parse(null).items.isEmpty())
        assertTrue(NuvioHome.parse(JSONObject()).items.isEmpty())
        val r = NuvioHome.apply(layout(), NuvioHome.parse(null), ids)
        assertEquals(layout(), r.layout)
        assertEquals(0, r.ordered)
        assertEquals("", NuvioHome.hash(""))
        assertFalse(NuvioHome.shouldApply("", ""))
    }

    @Test fun `titulo nulo da Nuvio nao vira o texto null e o nome longo e cortado`() {
        val o = catItem("org.a", "movie", "a1", 0)
        o.put("custom_title", JSONObject.NULL)
        assertEquals("", NuvioHome.parse(settings(listOf(o))).items.single().title)
        val long = NuvioHome.parse(settings(listOf(catItem("org.a", "movie", "a1", 0, title = "x".repeat(90))))).items.single()
        assertEquals(NuvioHome.TITLE_MAX, long.title.length)
    }

    @Test fun `settings json pode vir como texto`() {
        val row = JSONObject().put("settings_json", payload19().toString())
        assertEquals(19, NuvioHome.parse(NuvioHome.objectField(row, "settings_json")).items.size)
        assertNull(NuvioHome.objectField(JSONObject().put("settings_json", JSONObject.NULL), "settings_json"))
    }

    @Test fun `caso 13 cada perfil do JOTV aplica so no proprio layout`() {
        val mine = layout()
        val other = layout()
        NuvioHome.apply(mine, NuvioHome.parse(payload19()), ids)
        // A função não mexe na lista recebida nem em outra. Só devolve a nova Início do perfil de destino.
        assertEquals(layout(), mine)
        assertEquals(layout(), other)
        // A Início escolhida usa o índice do perfil Nuvio, mesmo quando ele usa os addons do principal.
        val pick = NuvioPick(3, "Kids", primaryAddons = true)
        assertEquals(3, NuvioProfile(pick.index, pick.name, pick.primaryAddons).index)
    }

    @Test fun `caso 14 sem sessao ou sem Manter igual o sync automatico nao roda`() {
        val now = 10_000_000L
        assertFalse(NuvioHome.autoDue(keepSync = true, signedIn = false, lastCheck = 0L, now = now))
        assertFalse(NuvioHome.autoDue(keepSync = false, signedIn = true, lastCheck = 0L, now = now))
        assertTrue(NuvioHome.autoDue(keepSync = true, signedIn = true, lastCheck = 0L, now = now))
        // Volta do segundo plano. Só confere de novo depois de 30 minutos.
        assertFalse(NuvioHome.autoDue(true, true, now - 10 * 60_000L, now))
        assertTrue(NuvioHome.autoDue(true, true, now - 31 * 60_000L, now))
    }

    private fun mc(id: String, title: String = id) = com.joabtv.app.data.collections.MediaCollection(id, title)

    @Test fun `caso 15 colecoes acompanham a conta`() {
        val local = listOf(mc("minha", "Só do JOTV"), mc("x", "X velha"), mc("sumiu"))
        val incoming = listOf(mc("x", "X nova"), mc("nova"))
        val out = NuvioHome.mergeCollections(local, incoming, fromAccount = setOf("x", "sumiu"))
        assertEquals(listOf("minha", "x", "nova"), out.map { it.id })
        assertEquals("X nova", out.first { it.id == "x" }.title)
        // Coleção criada só no JOTV fica mesmo com a conta vazia.
        assertEquals(listOf("minha"), NuvioHome.mergeCollections(local, emptyList(), setOf("x", "sumiu")).map { it.id })
        assertEquals(local, NuvioHome.mergeCollections(local, emptyList(), emptySet()))
    }

    @Test fun `caso 16 catalogo novo de addon instalado e registrado na ordem e visivel`() {
        val s = NuvioHome.parse(settings(listOf(catItem("org.a", "movie", "a4", 0), catItem("org.b", "movie", "b1", 1))))
        val before = layout()
        assertEquals(setOf(a), NuvioHome.missingBases(before, s, ids))
        // Depois de reler o manifest, o normalize põe o catálogo no fim (desligado, pelo teto) e o apply ordena e liga.
        val registered = HomeLayout.normalize(before, setOf(a, b, c), listOf(ref(a, "a4")), autoOnBases = emptySet(), keepOrphans = true)
        assertFalse(registered.first { it.key == ref(a, "a4").key }.enabled)
        assertTrue(NuvioHome.missingBases(registered, s, ids).isEmpty())
        val r = NuvioHome.apply(registered, s, ids)
        assertEquals(2, r.ordered)
        val a4 = r.layout.indexOfFirst { it.key == ref(a, "a4").key }
        assertTrue(r.layout[a4].enabled)
        assertTrue(a4 < r.layout.indexOfFirst { it.key == ref(b, "b1").key })
    }

    @Test fun `caso 17 sync automatico confere uma vez e nao roda durante importacao`() {
        val now = 10_000_000L
        assertFalse(NuvioHome.autoDue(true, true, 0L, now, importing = true))
        assertTrue(NuvioHome.autoDue(true, true, 0L, now, importing = false))
        // Mesma abertura e mesmo perfil, logo depois. Não confere de novo.
        assertFalse(NuvioHome.autoDue(true, true, now, now + 1_000L))
        // Mesmo hash não aplica, a não ser que um manifest tenha falhado da última vez.
        assertFalse(NuvioHome.shouldApply("abc", "abc"))
        assertTrue(NuvioHome.shouldApply("abc", "abc", failedBefore = true))
    }

    @Test fun `caso 18 sugestoes do JOTV saem so na primeira aplicacao com fileira casada`() {
        assertTrue(NuvioHome.turnSuggestionsOff(doneBefore = false, ordered = 3))
        assertFalse(NuvioHome.turnSuggestionsOff(doneBefore = false, ordered = 0))
        assertFalse(NuvioHome.turnSuggestionsOff(doneBefore = true, ordered = 19))
    }

    // ── Catálogos do BingeCat (casos 31 a 33 do contrato de 07/12) ──

    private val binge = "https://binge.test/TESTE"
    private val bingeId = "com.aicat.TESTE.nuvio"
    private val bingeIds = mapOf(binge to bingeId)
    private val homeSix = listOf(
        "movie" to "aicat_list_217823", "series" to "aicat_list_217824", "movie" to "aicat_list_217825",
        "series" to "aicat_list_217826", "movie" to "aicat_random_public_movie", "series" to "aicat_random_public_series",
    )

    private fun bingeManifest(extra: String? = null): com.google.gson.JsonObject =
        com.google.gson.JsonParser.parseString(javaClass.getResource("/fixtures/bingecat-manifest.json")!!.readText()).asJsonObject.also { m ->
            if (extra != null) m.getAsJsonArray("catalogs").add(com.google.gson.JsonParser.parseString(extra))
        }

    private fun bingeCache(m: com.google.gson.JsonObject = bingeManifest()) =
        mapOf(binge to com.joabtv.app.data.local.CachedAddon(m["name"].asString, com.joabtv.app.data.remote.AddonLinks.homeCatalogs(m), m["id"].asString))

    /** Layout de quem instalou o BingeCat. Só as 6 fileiras de showInHome verdadeiro, ligadas. */
    private fun bingeLayout(cache: Map<String, com.joabtv.app.data.local.CachedAddon> = bingeCache()) = HomeLayout.normalize(
        HomeLayout.default(emptyList()), setOf(binge),
        HomeLayout.available(listOf(com.joabtv.app.data.local.AddonEntry("$binge/manifest.json")), cache), autoOnBases = setOf(binge),
    )

    private fun bingeItems(): List<JSONObject> =
        listOf(
            catItem(bingeId, "movie", "aicat_cs_34429242", 0),
            catItem(bingeId, "all", "aicat_cs_34430951", 1, enabled = false),
            catItem(bingeId, "movie", "aicat_search_dummy_movie", 2),
        ) + homeSix.mapIndexed { i, (t, id) -> catItem(bingeId, t, id, 3 + i) }

    private fun bingeApply(layout: List<HomeRowPref>, s: NuvioHomeSettings, cache: Map<String, com.joabtv.app.data.local.CachedAddon> = bingeCache()) =
        NuvioHome.apply(NuvioHome.registerMissing(layout, s, bingeIds, cache), s, bingeIds)

    @Test fun `caso 31 a Inicio da conta registra e liga a lista fora da Inicio`() {
        val before = bingeLayout()
        assertEquals(6, before.count { it.ref != null })
        val s = NuvioHome.parse(settings(bingeItems()))
        val r = bingeApply(before, s)
        val rows = r.layout.filter { it.ref?.base == binge }
        assertEquals(8, rows.size)
        // A primeira entra registrada, visível e na frente das outras fileiras do addon.
        assertEquals("aicat_cs_34429242", rows.first().ref!!.id)
        assertTrue(rows.first().enabled)
        // A segunda entra registrada e escondida. A de busca vai para os ignorados.
        val airing = rows.first { it.ref!!.id == "aicat_cs_34430951" }
        assertFalse(airing.enabled)
        assertEquals("all", airing.ref!!.type)
        assertNull(r.layout.firstOrNull { it.ref?.id == "aicat_search_dummy_movie" })
        assertEquals(1, r.ignored)
        assertEquals(8, r.ordered)
        // As fileiras do addon continuam juntas, na ordem da conta.
        val idx = r.layout.indices.filter { r.layout[it].ref?.base == binge }
        assertEquals((idx.first()..idx.last()).toList(), idx)
        assertEquals(listOf("aicat_cs_34429242", "aicat_cs_34430951") + homeSix.map { it.second }, rows.map { it.ref!!.id })
        // Aplicar de novo dá o mesmo resultado, e a Início salva segue igual depois do normalize.
        assertEquals(r.layout, bingeApply(r.layout, s).layout)
        val again = HomeLayout.normalize(r.layout, setOf(binge), HomeLayout.available(listOf(com.joabtv.app.data.local.AddonEntry("$binge/manifest.json")), bingeCache()), setOf(binge))
        assertEquals(rows, again.filter { it.ref?.base == binge })
    }

    @Test fun `caso 32 o nome com o tipo da fileira all`() {
        val s = NuvioHome.parse(settings(bingeItems().map { if (it.optString("catalog_id") == "aicat_cs_34430951") it.put("enabled", true) else it }, showType = true))
        val r = bingeApply(bingeLayout(), s)
        assertEquals("🍥 Airing Now - Filmes e séries", r.layout.first { it.ref?.id == "aicat_cs_34430951" }.displayTitle)
        assertEquals("Netflix - Filmes", r.layout.first { it.ref?.id == "aicat_cs_34429242" }.displayTitle)
    }

    @Test fun `caso 33 lista nova que a conta lista entra quando o manifest relido traz`() {
        val novo = """{"type":"movie","id":"aicat_list_217900","name":"Lista nova","showInHome":false,"extra":[{"name":"skip"}]}"""
        val s = NuvioHome.parse(settings(listOf(catItem(bingeId, "movie", "aicat_list_217900", 0)) + homeSix.mapIndexed { i, (t, id) -> catItem(bingeId, t, id, 1 + i) }))
        // Manifest antigo sem a lista. Nada muda e a lista fica nos ignorados.
        val v1 = bingeApply(bingeLayout(), s)
        assertNull(v1.layout.firstOrNull { it.ref?.id == "aicat_list_217900" })
        assertEquals(1, v1.ignored)
        // Manifest relido com a lista (mesmo com showInHome falso). Ela entra ligada e na frente.
        val cache2 = bingeCache(bingeManifest(novo))
        val v2 = bingeApply(bingeLayout(cache2), s, cache2)
        val rows = v2.layout.filter { it.ref?.base == binge }
        assertEquals("aicat_list_217900", rows.first().ref!!.id)
        assertTrue(rows.first().enabled)
        assertEquals(0, v2.ignored)
    }

    @Test fun `resumo da parte sem os sinais proibidos`() {
        assertEquals("19 fileiras ordenadas e 2 escondidas", NuvioHome.summary(19, 2))
        assertEquals("1 fileira ordenada e 1 escondida", NuvioHome.summary(1, 1))
    }
}
