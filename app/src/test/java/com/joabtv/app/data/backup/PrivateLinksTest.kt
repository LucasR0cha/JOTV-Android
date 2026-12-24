package com.joabtv.app.data.backup

import com.joabtv.app.data.usenet.UsenetConfig
import com.joabtv.app.data.usenet.UsenetIndexer
import com.joabtv.app.data.usenet.UsenetServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O resto do que pode levar chave no backup sem chaves (fontes de canais, capas, indexadores da Usenet e repositórios de plugins).
 * app/src/test/resources/fixtures/private-links-backup.json é o mesmo arquivo do teste da web
 * (tests/backup-and-history-contract.test.cjs), então os dois lados escrevem e leem igual.
 */
class PrivateLinksTest {
    private val fixture = read()
    private fun read() = JSONObject(javaClass.getResource("/fixtures/private-links-backup.json")!!.readText())
    private fun raw() = read().getJSONObject("raw")
    private fun clean() = read().getJSONObject("clean")
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.arrays() = (0 until length()).map { getJSONArray(it) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }
    /** Mapa e lista no lugar do JSON, para comparar sem depender da ordem das chaves. */
    private fun tree(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { tree(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { tree(v.get(it)) }
        else -> v
    }
    private fun linkless(o: JSONObject) = Linkless(o.optJSONArray("addons")?.strings().orEmpty(), o.getJSONArray("sources").strings(), o.getJSONArray("repos").strings())
    private fun restore(root: JSONObject, sources: JSONArray, repos: JSONArray) =
        BackupLinks.restoreLinks(root, emptyList(), JSONArray(), JSONArray(), sources, repos)

    @Test fun nomeCapaEIndexadorPelaTabela() {
        fixture.getJSONArray("names").arrays().forEach { assertEquals(it.toString(), it.getString(2), BackupLinks.sourceName(it.getString(0), it.getString(1))) }
        fixture.getJSONArray("art").arrays().forEach { assertEquals(it.toString(), it.getBoolean(1), BackupLinks.openArt(it.getString(0))) }
        fixture.getJSONArray("indexers").arrays().forEach { assertEquals(it.toString(), it.getString(1), BackupLinks.openIndexer(it.getString(0))) }
    }

    @Test fun frasesDaTelaIguaisAsDaWeb() = fixture.getJSONArray("texts").objects().forEach {
        val missing = linkless(it.getJSONObject("missing"))
        assertEquals(it.getString("items"), BackupLinks.itemsText(missing))
        assertEquals(it.getString("text"), BackupLinks.missingText(missing))
    }

    @Test fun semChavesNaoLevaPedacoDeChave() {
        val root = raw()
        assertFalse("com os links não pode ir para Downloads", AppBackupRepository.publicSafe(root.toString()))
        BackupLinks.dropLinks(root)
        val text = root.toString()
        val plain = java.net.URLDecoder.decode(text.replace(Regex("%(?![0-9a-fA-F]{2})"), "%25").replace("+", "%2B"), "UTF-8")
        assertFalse(Regex("SENHA|CHAVE", RegexOption.IGNORE_CASE).containsMatchIn(text + plain))
        listOf("watchlist", "history", "live", "usenet", "plugins").forEach { assertEquals(it, tree(clean().get(it)), tree(root.get(it))) }
        assertTrue(AppBackupRepository.publicSafe(text))
    }

    @Test fun aTelaAvisaOMesmoQueSaiSemLink() = assertEquals(
        linkless(fixture.getJSONObject("linkless")),
        BackupLinks.linkless(emptyList(), raw().getJSONObject("live").getJSONArray("sources"), raw().getJSONObject("plugins").getJSONArray("repos")),
    )

    /** Cada lugar por onde a chave passava volta a reprovar o arquivo quando reaparece. */
    @Test fun qualquerUmDelesDeVoltaNaoVaiParaDownloads() {
        val link = "https://site.exemplo.test/CHAVE"
        fun refused(where: String, change: (JSONObject) -> Unit) = assertFalse(where, AppBackupRepository.publicSafe(clean().also(change).toString()))
        fun JSONObject.list(block: String, name: String) = getJSONObject(block).getJSONArray(name).objects()
        assertTrue(AppBackupRepository.publicSafe(clean().toString()))
        listOf("url", "server", "epg").forEach { k -> refused("fonte $k") { it.list("live", "sources")[0].put(k, link) } }
        listOf("user", "pass").forEach { k -> refused("fonte $k") { it.list("live", "sources")[6].put(k, "ana") } }
        listOf("ana:SENHA@site.exemplo.test", link).forEach { n -> refused("fonte nome $n") { it.list("live", "sources")[0].put("name", n) } }
        listOf("watchlist", "history").forEach { list ->
            listOf("posterUrl", "backdropUrl").forEach { k -> refused("$list $k") { it.getJSONArray(list).getJSONObject(0).put(k, link) } }
        }
        listOf("https://idx.exemplo.test/api?r=CHAVE", "https://idx.exemplo.test/CHAVE/api", "https://ana:SENHA@idx.exemplo.test").forEach { u ->
            refused("indexador $u") { it.list("usenet", "indexers")[0].put("url", u) }
        }
        refused("caminho da API") { it.list("usenet", "indexers")[0].put("apiPath", "/CHAVE/api") }
        refused("nome do indexador") { it.list("usenet", "indexers")[0].put("name", link) }
        refused("repositório") { it.list("plugins", "repos")[0].put("url", "$link/manifest.json") }
        refused("logo do repositório") { it.list("plugins", "repos")[0].put("logo", link) }
        refused("nome do repositório") { it.list("plugins", "repos")[0].put("name", link) }
        refused("endereço do provedor") { it.list("plugins", "repos")[0].getJSONArray("providers").getJSONObject(0).put("url", link) }
        refused("repositório sem link") { it.list("plugins", "noLinks")[0].put("url", link) }
        refused("provedor do repositório sem link") { it.list("plugins", "noLinks")[0].getJSONArray("providers").getJSONObject(0).put("url", link) }
    }

    /** O que casa volta com o endereço daqui e o que não casa sai da lista e aparece como faltando. */
    @Test fun restauraComOQueOAparelhoJaTem() = fixture.getJSONArray("restore").objects().forEach { case ->
        val name = case.getString("case")
        val mine = case.optJSONObject("mine")
        val sources = mine?.getJSONArray("sources") ?: raw().getJSONObject("live").getJSONArray("sources")
        val repos = mine?.getJSONArray("repos") ?: raw().getJSONObject("plugins").getJSONArray("repos")
        val root = case.optJSONObject("file") ?: clean()
        val missing = restore(root, sources, repos)
        val expected = linkless(case.getJSONObject("missing"))
        // Só o Android tem onde pôr guia, então só ele cobra o que falta.
        assertEquals(name, (expected.sources + case.getJSONArray("guides").strings()).sorted(), missing.sources.sorted())
        assertEquals(name, expected.repos, missing.repos)
        assertEquals(name, case.getJSONArray("sources").arrays().map { it.strings() },
            root.getJSONObject("live").getJSONArray("sources").objects().map { s -> listOf("id", "url", "server", "user", "epg").map { s.optString(it) } })
        root.optJSONObject("plugins")?.let { p ->
            assertFalse(name, p.has("noLinks"))
            assertEquals(name, case.getJSONArray("repos").arrays().map { it.getString(0) to it.getBoolean(1) }, p.getJSONArray("repos").objects().map { it.getString("url") to it.getBoolean("enabled") })
            // O PluginRepository.restore lê estes dois de todo repositório.
            assertTrue(name, p.getJSONArray("repos").objects().all { r -> r.getJSONArray("providers").objects().all { it.has("id") && it.has("enabled") } })
        }
    }

    private fun usenet(d: JSONObject, keys: Boolean) = d.getJSONObject("usenet").let { u ->
        UsenetConfig(
            u.getJSONArray("servers").objects().map { UsenetServer(it.getString("host"), it.getInt("port"), true, "ana", "SENHA-NNTP", 20, 0, true) },
            u.getJSONArray("indexers").objects().mapIndexed { i, x ->
                UsenetIndexer(x.getString("name"), x.getString("url"), if (keys) "CHAVE-API-$i" else "", x.getBoolean("enabled"), if (x.has("apiPath")) x.getString("apiPath") else null, x.optInt("priority", 1))
            },
            u.getString("userAgent"),
        )
    }

    /** O bloco público sai daqui com o endereço inteiro e quem limpa é o dropLinks, que decide pelo endereço como está guardado. */
    private fun keyless(c: UsenetConfig) = JSONObject().put("usenet", AppBackupRepository.usenetPublic(c, raw = true)).also(BackupLinks::dropLinks).getJSONObject("usenet")

    @Test fun indexadorVoltaParaOMesmoSemRepetir() {
        val mine = usenet(raw(), keys = true)
        val open = keyless(mine)
        assertEquals(tree(clean().getJSONObject("usenet")), tree(open))
        assertEquals("no mesmo aparelho nada muda", mine, AppBackupRepository.mergeUsenet(mine, open, null))
        // Em outro aparelho entra desligado e só com o site. O backup com as chaves completa o mesmo, com o caminho dele.
        val other = AppBackupRepository.mergeUsenet(UsenetConfig(), open, null)
        assertEquals(clean().getJSONObject("usenet").getJSONArray("indexers").objects().map { Triple(it.getString("url"), "", false) }, other.indexers.map { Triple(it.url, it.apiKey, it.enabled) })
        val done = AppBackupRepository.mergeUsenet(other, AppBackupRepository.usenetPublic(mine)!!, AppBackupRepository.usenetSecrets(mine))
        assertEquals(mine.indexers.map { Triple(it.url, it.apiKey, it.apiPath) }, done.indexers.map { Triple(it.url, it.apiKey, it.apiPath) })
    }

    /** Prowlarr e parecidos servem vários indexadores no mesmo endereço, cada um num caminho. */
    @Test fun variosIndexadoresNoMesmoSiteContinuamSendoVarios() {
        fun idx(n: Int, key: String) = UsenetIndexer("Idx $n", "http://192.168.1.10:9696/$n/api", key)
        val hub = UsenetConfig(emptyList(), listOf(idx(1, "K1"), idx(2, "K2")), "")
        val pub = AppBackupRepository.usenetPublic(hub)!!
        val sec = AppBackupRepository.usenetSecrets(hub)
        assertEquals(hub, AppBackupRepository.mergeUsenet(hub, keyless(hub), null))
        val fresh = AppBackupRepository.mergeUsenet(AppBackupRepository.mergeUsenet(UsenetConfig(), keyless(hub), null), pub, sec)
        assertEquals(hub.indexers.map { it.url to it.apiKey }, fresh.indexers.map { it.url to it.apiKey })
        // O que já está aqui com outro caminho não é trocado, nem sem chave.
        val kept = AppBackupRepository.mergeUsenet(UsenetConfig(emptyList(), listOf(idx(3, "")), ""), pub, sec)
        assertEquals(listOf(idx(3, "")) + hub.indexers, kept.indexers.map { it.copy(enabled = true) })
        // O que é só o site mas já tem a chave dele não vira o do outro caminho.
        val own = UsenetConfig(emptyList(), listOf(UsenetIndexer("Idx 0", "http://192.168.1.10:9696/api", "K0"), idx(1, "K1")), "")
        val bare = AppBackupRepository.mergeUsenet(UsenetConfig(), AppBackupRepository.usenetPublic(own)!!, AppBackupRepository.usenetSecrets(own))
        assertEquals(own.indexers.map { it.url to it.apiKey }, bare.indexers.map { it.url to it.apiKey })
    }

    @Test fun blocoEstragadoNaoDerruba() {
        listOf(
            """{"live":7}""", """{"live":{"sources":"x"}}""", """{"live":{"sources":[null,3,{},{"host":5,"type":7},{"host":"a.test","type":"M3U","id":{}}]}}""",
            """{"plugins":"x"}""", """{"plugins":{"noLinks":[{}]}}""", """{"plugins":{"repos":[null,3,{}],"noLinks":[null,3,{},{"host":"a.test","at":"x"},{"host":"a.test","at":-5}]}}""",
            """{"plugins":{"repos":[],"noLinks":"x"}}""", """{"plugins":null,"live":null,"usenet":null}""",
        ).forEach { text ->
            val root = JSONObject(text)
            restore(root, raw().getJSONObject("live").getJSONArray("sources"), raw().getJSONObject("plugins").getJSONArray("repos"))
            assertFalse(text, root.optJSONObject("plugins")?.has("noLinks") == true)
            BackupLinks.dropLinks(JSONObject(text))
        }
    }
}
