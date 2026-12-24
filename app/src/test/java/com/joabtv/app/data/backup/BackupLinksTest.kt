package com.joabtv.app.data.backup

import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.HomeCatalogRef
import com.joabtv.app.data.local.HomeLayout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backup sem chaves não leva link de addon configurado, que traz a chave dentro do próprio endereço.
 * app/src/test/resources/fixtures/addon-links-backup.json é o mesmo arquivo do teste da web
 * (tests/backup-and-history-contract.test.cjs), então os dois lados escrevem e leem o mesmo bloco.
 */
class BackupLinksTest {
    private fun fixture() = JSONObject(javaClass.getResource("/fixtures/addon-links-backup.json")!!.readText())
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.arrays() = (0 until length()).map { getJSONArray(it) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }
    /** Mapa e lista no lugar do JSON, para comparar sem depender da ordem das chaves. */
    private fun tree(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { tree(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { tree(v.get(it)) }
        else -> v
    }

    private fun addons(d: JSONObject) = d.getJSONArray("addons").objects().map { AddonEntry(it.getString("u"), it.getBoolean("e"), it.getString("id")) }
    private fun catalogs(d: JSONObject) = JSONArray(d.getJSONArray("catalogs").arrays().map { c ->
        JSONObject().put("b", c.getString(0)).put("t", c.getString(1)).put("i", c.getString(2)).put("n", c.getString(3)).put("a", c.getString(4))
    })
    private fun layout(d: JSONObject): JSONArray {
        val byKey = catalogs(d).objects().associateBy { "${it.getString("b")}|${it.getString("t")}|${it.getString("i")}" }
        return JSONArray(d.getJSONArray("rows").arrays().map { r ->
            val c = byKey.getValue(r.getString(0))
            JSONObject().put("k", r.getString(0)).put("e", r.getBoolean(1)).also { if (r.getString(2).isNotEmpty()) it.put("t", r.getString(2)) }
                .put("b", c.getString("b")).put("ty", c.getString("t")).put("i", c.getString("i")).put("n", c.getString("n")).put("a", c.getString("a"))
        })
    }

    /** Backup deste app antes de tirar os links, com a Início inteira. */
    private fun raw(d: JSONObject) = JSONObject().put("format", "jotv.backup").put("version", 2)
        .put("addons", JSONArray(addons(d).map { JSONObject().put("u", it.url).put("e", it.enabled).put("id", it.id) }))
        .put("homeCatalogs", catalogs(d))
        .put("homeLayout", JSONArray(listOf(JSONObject().put("k", "sys:continue").put("e", true)) + layout(d).objects() + JSONObject().put("k", "col:familia").put("e", true)))

    @Test fun soOEnderecoDoSiteELinkAberto() = fixture().getJSONArray("links").arrays().forEach {
        assertEquals(it.getString(0), it.getBoolean(1), BackupLinks.open(it.getString(0)))
    }

    @Test fun oSiteSaiSemUsuarioSenhaENemConsulta() = fixture().getJSONArray("sites").arrays().forEach {
        assertEquals(it.getString(1), BackupLinks.site(it.getString(0)))
    }

    /** Addon sem nome no manifest aparece pelo começo do link, que pode ter usuário, senha ou chave. */
    @Test fun nomeComPedacoDoLinkEReconhecido() = fixture().getJSONArray("names").arrays().forEach {
        assertEquals(it.getString(0), it.getBoolean(1), BackupLinks.linkName(it.getString(0)))
    }

    @Test fun semChavesNaoLevaPedacoDeChave() {
        val f = fixture()
        val root = raw(f.getJSONObject("source"))
        assertFalse("com os links não pode ir para Downloads", AppBackupRepository.publicSafe(root.toString()))
        BackupLinks.dropLinks(root)
        val text = root.toString()
        val plain = java.net.URLDecoder.decode(text.replace(Regex("%(?![0-9a-fA-F]{2})"), "%25").replace("+", "%2B"), "UTF-8")
        f.getJSONArray("secrets").strings().forEach { s ->
            assertFalse(s, s in text)
            assertFalse(s, s in plain)
        }
        assertEquals(tree(f.getJSONObject("android")), tree(root.getJSONObject("noLinks")))
        // As versões antigas não conhecem o bloco. Sem as três chaves de sempre elas deixam addons e Início do aparelho como estão.
        listOf("addons", "homeCatalogs", "homeLayout").forEach { assertFalse(it, root.has(it)) }
        assertEquals(8, BackupLinks.count(root))
        assertTrue(AppBackupRepository.publicSafe(text))
    }

    @Test fun soComAddonAbertoOFormatoContinuaOMesmoEAFileiraOrfaSai() {
        val f = fixture()
        val source = f.getJSONObject("source")
        source.put("addons", JSONArray(listOf(source.getJSONArray("addons").getJSONObject(1))))
        val root = raw(source)
        BackupLinks.dropLinks(root)
        f.getJSONArray("secrets").strings().forEach { assertFalse(it, it in root.toString()) }
        assertFalse(root.has("noLinks"))
        assertEquals(listOf("https://livre.exemplo.test/manifest.json"), root.getJSONArray("addons").objects().map { it.getString("u") })
        assertEquals(listOf("https://livre.exemplo.test", "https://removido.exemplo.test"), root.getJSONArray("homeCatalogs").objects().map { it.getString("b") })
        assertEquals(
            listOf("sys:continue", "https://livre.exemplo.test|series|novas", "https://removido.exemplo.test|movie|top", "col:familia"),
            root.getJSONArray("homeLayout").objects().map { it.getString("k") },
        )
        assertTrue(AppBackupRepository.publicSafe(root.toString()))
    }

    /** O bloco da web e o do Android entram igual. Daqui para a frente a importação é a de sempre. */
    @Test fun restauraComOQueOAparelhoJaTem() {
        val f = fixture()
        for (case in f.getJSONArray("restore").objects()) for (from in listOf("web", "android")) {
            val name = case.getString("case") + " ($from)"
            val local = if (case.get("local") == "source") f.getJSONObject("source") else case.getJSONObject("local")
            val root = JSONObject().put("noLinks", fixture().getJSONObject(from))
            val missing = BackupLinks.restoreLinks(root, addons(local), catalogs(local), layout(local))
            assertEquals(name, Linkless(case.getJSONArray("missing").strings()), missing)
            assertFalse(name, root.has("noLinks"))
            assertEquals(
                name, case.getJSONArray("addons").arrays().map { it.getString(0) to it.getBoolean(1) },
                root.getJSONArray("addons").objects().map { it.getString("u") to it.getBoolean("e") },
            )
            // O mesmo que o importHomeCatalogsJson e o importHomeLayoutJson fazem.
            val refs = root.getJSONArray("homeCatalogs").objects().map { o ->
                fun v(short: String, long: String) = o.optString(short).ifBlank { o.optString(long) }
                HomeCatalogRef(v("b", "base"), v("t", "type"), v("i", "id"), v("n", "name"), v("a", "addon"))
            }
            assertTrue(name, refs.all { it.base.startsWith("http") && it.name.isNotBlank() && it.addon.isNotBlank() })
            // O registro guarda os catálogos das fileiras, sem faltar nem repetir.
            assertEquals(name, case.getJSONArray("rows").arrays().map { it.getString(0) }.sorted(), refs.map { "${it.base}|${it.type}|${it.id}" }.sorted())
            val rows = HomeLayout.fromBackup(root.getJSONArray("homeLayout").toString(), refs)!!
            assertEquals(
                name, case.getJSONArray("rows").arrays().map { Triple(it.getString(0), it.getBoolean(1), it.getString(2)) },
                rows.filter { it.ref != null }.map { Triple(it.key, it.enabled, it.title) },
            )
            assertTrue(name, rows.filter { it.ref != null }.all { it.ref!!.name.isNotBlank() && it.ref!!.addon.isNotBlank() })
            assertTrue(name, rows.any { it.collectionId == "familia" })
        }
    }

    @Test fun blocoEstragadoNaoApagaAddon() {
        val source = fixture().getJSONObject("source")
        val before = addons(source)
        listOf("""{"noLinks":"x"}""", """{"noLinks":{}}""", """{"noLinks":{"addons":"x"}}""", """{"noLinks":[]}""").forEach {
            val root = JSONObject(it)
            assertEquals(Linkless(), BackupLinks.restoreLinks(root, before, catalogs(source), layout(source)))
            assertFalse(it, root.has("addons"))
        }
        val root = JSONObject(
            """{"noLinks":{"addons":[null,3,{"u":"","host":5},{"u":"javascript:x"}],"homeCatalogs":[null,{"base":"#9","id":"x"},{"b":"#x","i":"x"}],"homeLayout":[null,"x",{"k":7},{"k":"cat:#9|movie|x"}]}}""",
        )
        assertEquals(1, BackupLinks.restoreLinks(root, before, catalogs(source), layout(source)).size)
        assertTrue(root.getJSONArray("addons").objects().map { it.getString("u") }.containsAll(before.map { it.url }))
        assertTrue(root.getJSONArray("homeCatalogs").objects().none { it.optString("b").startsWith("#") })
    }

    @Test fun backupDeAntesEntraComoSempre() {
        val source = fixture().getJSONObject("source")
        val root = raw(source)
        val before = root.toString()
        assertEquals(Linkless(), BackupLinks.restoreLinks(root, emptyList(), JSONArray(), JSONArray()))
        assertEquals(tree(JSONObject(before)), tree(root))
        assertEquals(8, BackupLinks.count(root))
    }

    @Test fun linkConfiguradoEmQualquerLugarNaoVaiParaDownloads() {
        val link = "https://site.exemplo.test/CHAVE"
        fun safe(json: String) = AppBackupRepository.publicSafe(json)
        assertTrue(safe("""{"addons":[{"u":"https://livre.exemplo.test/manifest.json"}],"homeLayout":[{"k":"sys:continue"},{"k":"col:a"}]}"""))
        assertFalse(safe("""{"addons":[{"u":"$link/manifest.json"}]}"""))
        assertFalse(safe("""{"addons":[{"url":"$link/manifest.json"}]}"""))
        assertFalse(safe("""{"homeCatalogs":[{"b":"$link","i":"x"}]}"""))
        assertFalse(safe("""{"homeCatalogs":[{"base":"$link","id":"x"}]}"""))
        assertFalse(safe("""{"homeLayout":[{"k":"$link|movie|x"}]}"""))
        assertFalse(safe("""{"homeLayout":[{"k":"cat:$link|movie|x"}]}"""))
        assertFalse(safe("""{"homeLayout":[{"k":"sys:continue","b":"$link"}]}"""))
        assertFalse(safe("""{"noLinks":{"addons":[{"u":"$link/manifest.json"}]}}"""))
        val name = "ana:SENHA@site.exemplo.test"
        assertTrue(safe("""{"homeCatalogs":[{"b":"#0","i":"x","a":"site.exemplo.test"}],"homeLayout":[{"k":"#0|movie|x","a":"site.exemplo.test"}]}"""))
        assertFalse(safe("""{"homeCatalogs":[{"b":"#0","i":"x","a":"$name"}]}"""))
        assertFalse(safe("""{"homeCatalogs":[{"base":"#0","id":"x","addon":"$name"}]}"""))
        assertFalse(safe("""{"homeLayout":[{"k":"#0|movie|x","a":"$name"}]}"""))
    }
}
