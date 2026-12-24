package com.joabtv.app.data.backup

import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.HomeLayout
import com.joabtv.app.data.local.SystemRow
import com.joabtv.app.data.remote.AddonLinks
import org.json.JSONArray
import org.json.JSONObject

/** O que vai ou veio sem o link, pelo site. */
data class Linkless(val addons: List<String> = emptyList(), val sources: List<String> = emptyList(), val repos: List<String> = emptyList()) {
    val size: Int get() = addons.size + sources.size + repos.size
}

/**
 * Backup sem chaves. Faz igual ao backup.js das TVs e do computador, e as fixtures addon-links-backup.json e private-links-backup.json
 * valem para os dois.
 *
 * A chave pode estar em qualquer parte do endereço (no caminho, na consulta ou antes do @) e não dá para saber que pedaço é chave.
 * Então só vai o endereço que é o site e mais nada, ou o de arquivo público no GitHub. O resto viaja sem o link e com o site, para
 * o aparelho que recebe usar o endereço que já tem ou avisar o que falta. Vale para addon, fonte de canais, guia e repositório de
 * plugins. Quem decide é o endereço como está guardado, nunca o já limpo, senão o que perdeu a senha passaria por público.
 *
 * Os addons viajam no bloco noLinks, com o id do manifest, e as fileiras deles na Início apontam para a posição na lista ("#2").
 * Versão antiga do app não conhece o bloco e deixa os addons do aparelho como estão.
 */
object BackupLinks {
    private const val BLOCK = "noLinks"
    private val KEYS = listOf("addons", "homeCatalogs", "homeLayout")
    private val ART = listOf("posterUrl", "backdropUrl")
    private val PLUGIN_PREFS = listOf("enabled", "autoUpdate", "timeout", "concurrency", "performanceVersion")
    private const val HOST_PART = """(?:\[[0-9a-f:.]+\]|[^/?#@\\\s|:\[\]]+)(?::\d+)?"""
    private val OPEN = Regex("""^https?://(?:$HOST_PART(?:/manifest\.json|/)?|(?:raw\.githubusercontent\.com|[a-z0-9-]+\.github\.io)/[^?#@\\\s|]*)$""", RegexOption.IGNORE_CASE)
    private val SITE = Regex("""^https?://(?:[^/?#\\]*@)?($HOST_PART)(?=[/?#\\|\s]|$)""", RegexOption.IGNORE_CASE)
    private val HOST = Regex("""^https?://[^/?#]*""", RegexOption.IGNORE_CASE)
    private val REF = Regex("""#\d+""")
    private val LINK_NAME = Regex("""@\S|\S[?#\\]\S""")
    private val HTTP = Regex("""^https?://.*""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val USER_PART = Regex("""^https?://([^/?#\\]*)@""", RegexOption.IGNORE_CASE)
    private val OPEN_ART = Regex("""^https?://(image\.tmdb\.org|images\.metahub\.space)/[^?#@\\\s]*$""", RegexOption.IGNORE_CASE)
    private val API_PATH = Regex("""^https?://[^/?#\\]+/api/?([?#].*)?$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    /** Link que é só o endereço do site ou de um arquivo público no GitHub, sem nada que possa ser chave. */
    fun open(url: String): Boolean = OPEN.matches(url)

    /** Só o site do link, sem usuário, senha, caminho e consulta. */
    fun site(url: String): String = SITE.find(url)?.groupValues?.get(1)?.lowercase()?.take(100).orEmpty()

    /** Nome que é pedaço de link. Addon sem nome no manifest aparece pelo começo do link, que pode ter usuário, senha ou chave. */
    fun linkName(name: String): Boolean = LINK_NAME.containsMatchIn(name)

    /** Nome de fonte, indexador ou repositório. Sem nome dado pela pessoa o app usa o começo do link, que pode ser o usuário ou a chave. */
    fun sourceName(name: String, url: String): String {
        val who = USER_PART.find(url)?.groupValues?.get(1).orEmpty()
        return if (linkName(name) || HTTP.matches(name) || name.isNotEmpty() && name in who) site(url) else name
    }

    /** Capa que pode ir. As do TMDB e do Metahub. As outras podem levar a chave do serviço de pôster ou o link do addon. */
    fun openArt(url: String): Boolean = url.isEmpty() || OPEN_ART.matches(url)

    /** Endereço do indexador só com o site, e com o /api de sempre quando ele é o caminho inteiro. */
    fun openIndexer(url: String): String {
        val host = site(url)
        return if (host.isEmpty()) "" else url.substringBefore(':').lowercase() + "://" + host + if (API_PATH.matches(url)) "/api" else ""
    }

    /** Tira do backup todo endereço que pode levar chave. */
    fun dropLinks(root: JSONObject) {
        listOf("watchlist", "history").flatMap { root.optJSONArray(it).rows() }.forEach { x ->
            // As duas juntas, porque a TV e o computador só buscam a capa de novo quando não tem nenhuma.
            if (ART.any { !openArt(x.optString(it)) }) ART.forEach { x.put(it, "") }
        }
        root.optJSONObject("live")?.let { l -> l.put("sources", JSONArray(l.optJSONArray("sources").rows().map(::dropSource))) }
        root.optJSONObject("usenet")?.optJSONArray("indexers").rows().forEach { x ->
            val url = x.optString("url")
            x.put("name", sourceName(x.optString("name"), url)).put("url", openIndexer(url))
            if (x.optString("apiPath").let { it.isNotEmpty() && it != "/api" }) x.remove("apiPath")
        }
        root.optJSONObject("plugins")?.let { root.put("plugins", dropRepos(it)) }
        dropAddonLinks(root)
    }

    /** Fonte de canais sem o link que pode levar chave. A conta Xtream vai sempre sem o servidor, porque sem a senha ela não serve. */
    private fun dropSource(s: JSONObject): JSONObject {
        val type = s.optString("type").uppercase()
        val url = s.optString("url")
        val epg = s.optString("epg")
        val link = url.ifEmpty { s.optString("server") }
        val public = type != "XTREAM" && open(url)
        val out = JSONObject().put("id", s.optString("id")).put("name", sourceName(s.optString("name"), link)).put("type", type)
            .put("url", if (public) url else "").put("server", "").put("user", "").put("pass", "")
            .put("epg", if (public && open(epg)) epg else "").put("on", s.optBoolean("on", true))
        if (!public) out.put("host", site(link)) else if (epg.isNotEmpty() && !open(epg)) out.put("noGuide", site(epg))
        return out
    }

    /** Repositório de plugins. Quem recebe baixa a lista de novo, então basta o que está ligado. Logo e endereço de provedor não vão. */
    private fun dropRepo(r: JSONObject, at: Int): JSONObject {
        val url = r.optString("url")
        val out = if (open(url)) JSONObject().put("url", url) else JSONObject().put("host", site(url)).put("at", at)
        // O repositório de um arquivo só tem o nome do arquivo, que pode ser a chave.
        val name = if (out.has("host") && r.optString("kind") == "script") site(url) else sourceName(r.optString("name"), url)
        return out.put("name", name).put("enabled", r.optBoolean("enabled", true))
            .put("providers", JSONArray(r.optJSONArray("providers").rows().map { JSONObject().put("id", it.optString("id")).put("enabled", it.optBoolean("enabled")) }))
    }

    /** Os repositórios sem link vão numa lista à parte. A versão antiga da TV para no meio da restauração se achar um sem endereço em repos. */
    private fun dropRepos(p: JSONObject): JSONObject {
        val (public, hidden) = p.optJSONArray("repos").rows().mapIndexed { i, r -> dropRepo(r, i) }.partition { it.has("url") }
        val out = JSONObject()
        PLUGIN_PREFS.forEach { if (p.has(it)) out.put(it, p.get(it)) }
        out.put("repos", JSONArray(public))
        if (hidden.isNotEmpty()) out.put(BLOCK, JSONArray(hidden))
        return out
    }

    /** O que este aparelho manda sem o link. [sources] e [repos] no formato do backup. */
    fun linkless(addons: List<String>, sources: JSONArray, repos: JSONArray): Linkless = Linkless(
        addons.filterNot(::open).map(::site),
        sources.rows().map(::dropSource).filter { it.has("host") }.map { it.optString("host") },
        repos.rows().map { dropRepo(it, 0) }.filter { it.has("host") }.map { it.optString("host") },
    )

    /** Addon configurado vai sem o link. Na Início fica só fileira conhecida, senão a de addon já removido levaria o link. */
    private fun dropAddonLinks(root: JSONObject) {
        val refs = HashMap<String, String>()
        val addons = JSONArray()
        root.optJSONArray("addons").rows().forEachIndexed { i, a ->
            val url = a.optString("u")
            if (open(url)) { addons.put(a); return@forEachIndexed }
            refs[AddonLinks.baseOf(url)] = "#$i"
            addons.put(entry("", a.optBoolean("e", true), idWithoutLink(url, a.optString("id"))).put("host", site(url)))
        }
        /** Catálogo ou fileira sem o link do addon. Volta null quando ele é de addon configurado que já saiu da lista. */
        fun hide(o: JSONObject): JSONObject? {
            val link = o.optString("b")
            val base = refs[link] ?: link.takeIf(::open) ?: return null
            if (linkName(o.optString("a"))) o.put("a", site(link))
            return o.put("b", base)
        }
        val catalogs = JSONArray()
        root.optJSONArray("homeCatalogs").rows().forEach { c -> hide(c)?.let { catalogs.put(it) } }
        val layout = JSONArray()
        root.optJSONArray("homeLayout").rows().forEach { r ->
            // A chave é remontada e nunca cortada no "|", porque link configurado pode ter "|" dentro.
            if (fixed(r)) layout.put(r)
            else hide(r)?.let { layout.put(it.put("k", "${it.optString("b")}|${it.optString("ty")}|${it.optString("i")}")) }
        }
        if (refs.isEmpty()) { root.put("homeCatalogs", catalogs).put("homeLayout", layout); return }
        KEYS.forEach { root.remove(it) }
        root.put(BLOCK, JSONObject().put("addons", addons).put("homeCatalogs", catalogs).put("homeLayout", layout))
    }

    /** Quantos addons o backup traz, com ou sem link. */
    fun count(root: JSONObject): Int = (root.optJSONObject(BLOCK) ?: root).optJSONArray("addons")?.length() ?: 0

    /** Quantos repositórios de plugins o backup traz, com ou sem link. */
    fun repoCount(root: JSONObject): Int = root.optJSONObject("plugins")?.let { p -> listOf("repos", BLOCK).sumOf { p.optJSONArray(it)?.length() ?: 0 } } ?: 0

    /**
     * Põe de volta no backup os endereços que este aparelho já tem ([sources] e [repos] no formato do backup). Daqui para a frente ele
     * está no formato de sempre. Devolve o que ficou sem endereço.
     */
    fun restoreLinks(
        root: JSONObject, addons: List<AddonEntry>, catalogs: JSONArray, layout: JSONArray,
        sources: JSONArray = JSONArray(), repos: JSONArray = JSONArray(),
    ): Linkless = Linkless(
        restoreAddons(root, addons, catalogs, layout),
        restoreSources(root.optJSONObject("live"), sources),
        restoreRepos(root.optJSONObject("plugins"), repos),
    )

    /** Casa cada item sem link com um daqui, da regra mais certa para a mais larga. Cada um daqui serve uma vez só e sai de [left]. */
    private fun <X> pair(list: List<JSONObject?>, left: MutableList<X>, vararg rules: (JSONObject, X) -> Boolean): Map<Int, X> {
        val hits = HashMap<Int, X>()
        rules.forEach { same ->
            list.forEachIndexed { i, a ->
                if (a == null || i in hits) return@forEachIndexed
                val at = left.indexOfFirst { same(a, it) }
                if (at >= 0) hits[i] = left.removeAt(at)
            }
        }
        return hits
    }

    private fun label(o: JSONObject) = o.optString("host").ifEmpty { o.optString("id") }.ifEmpty { "site desconhecido" }.take(100)

    /** Fonte de canais. Casa por tipo e site, primeiro com o mesmo id. A que não casa sai da lista, senão entraria sem endereço. */
    private fun restoreSources(live: JSONObject?, mine: JSONArray): List<String> {
        val list = live?.optJSONArray("sources")?.rows() ?: return emptyList()
        val left = mine.rows().map { it to dropSource(it) }.filterTo(ArrayList()) { it.second.has("host") }
        fun hidden(s: JSONObject) = s.has("host") && s.optString("url").isEmpty() && s.optString("server").isEmpty()
        fun same(a: JSONObject, k: JSONObject) = k.optString("host") == a.optString("host") && k.optString("type") == a.optString("type").uppercase()
        val hits = pair(list.map { s -> s.takeIf(::hidden) }, left, { a, x -> same(a, x.second) && x.second.optString("id") == a.optString("id") }, { a, x -> same(a, x.second) })
        val missing = ArrayList<String>()
        val out = JSONArray()
        list.forEachIndexed { i, s ->
            if (hidden(s)) {
                val hit = hits[i]?.first
                if (hit == null) { missing += label(s); return@forEachIndexed }
                listOf("url", "server", "user", "epg").forEach { s.put(it, hit.optString(it)) }
            } else s.optString("noGuide").takeIf { it.isNotEmpty() }?.let { guide ->
                // A lista que já está aqui fica como está, com o guia que tiver.
                if (mine.rows().none { it.optString("url").equals(s.optString("url"), ignoreCase = true) }) missing += guide.take(100)
            }
            out.put(s)
        }
        live.put("sources", out)
        return missing
    }

    /** Repositório de plugins. Casa por site e nome e volta para a posição que tinha. */
    private fun restoreRepos(plugins: JSONObject?, mine: JSONArray): List<String> {
        val list = plugins?.optJSONArray(BLOCK).rows().filter { it.has("host") }
        plugins?.remove(BLOCK)
        val repos = plugins?.optJSONArray("repos")?.rows()?.toMutableList()
        if (repos == null || list.isEmpty()) return emptyList()
        val left = mine.rows().map { it.optString("url") to dropRepo(it, 0) }.filterTo(ArrayList()) { it.second.has("host") }
        val hits = pair(list, left, { a, x -> x.second.optString("host") == a.optString("host") && x.second.optString("name") == a.optString("name") })
        val missing = ArrayList<String>()
        list.forEachIndexed { i, a ->
            val hit = hits[i]
            if (hit == null) { missing += label(a); return@forEachIndexed }
            val at = a.optInt("at", -1).let { if (it < 0) repos.size else (it - missing.size).coerceIn(0, repos.size) }
            repos.add(at, JSONObject().put("url", hit.first).put("name", a.optString("name")).put("enabled", a.optBoolean("enabled", true))
                .put("providers", a.optJSONArray("providers") ?: JSONArray()))
        }
        plugins.put("repos", JSONArray(repos))
        return missing
    }

    /**
     * Volta o bloco noLinks ao formato de sempre com os links que este aparelho já tem ([addons], [catalogs] e [layout] do perfil)
     * e devolve os sites que ficaram sem link. Casa pelo id com o site, depois só pelo id (o mesmo addon em outro endereço) e por
     * fim só pelo site quando falta um dos ids. Backup que não traz tudo também não apaga nada, então o que só este aparelho tem
     * fica no fim.
     */
    private fun restoreAddons(root: JSONObject, addons: List<AddonEntry>, catalogs: JSONArray, layout: JSONArray): List<String> {
        val block = root.optJSONObject(BLOCK)
        root.remove(BLOCK)
        val list = block?.optJSONArray("addons")?.let { a -> List(a.length()) { a.optJSONObject(it) } } ?: return emptyList()
        val left = addons.filterTo(ArrayList()) { x -> list.none { it?.optString("u") == x.url } }
        val hits = pair(
            list.map { a -> a?.takeIf { it.optString("u").isEmpty() } }, left,
            { a, x -> a.optString("id").let { it.isNotEmpty() && x.id == it } && site(x.url) == a.optString("host") },
            { a, x -> a.optString("id").let { it.isNotEmpty() && x.id == it } },
            { a, x -> (a.optString("id").isEmpty() || x.id.isEmpty()) && site(x.url) == a.optString("host") },
        )

        val refs = HashMap<String, String>()
        val alive = HashSet<String>()
        val missing = ArrayList<String>()
        val out = JSONArray()
        list.forEachIndexed { i, a ->
            if (a == null) return@forEachIndexed
            if (a.optString("u").isNotEmpty()) { out.put(a); return@forEachIndexed }
            val hit = hits[i]
            // Quando ele existe aqui sem configuração, fica, e a pessoa é avisada do mesmo jeito.
            if (hit == null || open(hit.url)) missing += label(a)
            if (hit == null) return@forEachIndexed
            val base = AddonLinks.baseOf(hit.url)
            refs["#$i"] = base
            alive += base
            out.put(entry(hit.url, a.optBoolean("e", true), hit.id.ifEmpty { a.optString("id") }))
        }
        if (missing.isNotEmpty()) left.forEach { alive += AddonLinks.baseOf(it.url); out.put(entry(it.url, it.enabled, it.id)) }
        root.put("addons", out)

        val cats = JSONArray()
        val byKey = HashMap<String, JSONObject>()
        block.optJSONArray("homeCatalogs").rows().forEach { c ->
            val base = c.optString("b").ifEmpty { c.optString("base") }.let { if (it.startsWith("#")) refs[it] else it } ?: return@forEach
            c.put("b", base)
            byKey[catKey(c)] = c
            cats.put(c)
        }
        catalogs.rows().forEach { c -> if (c.optString("b") in alive && catKey(c) !in byKey) cats.put(c) }
        root.put("homeCatalogs", cats)

        block.optJSONArray("homeLayout")?.let { saved ->
            val rows = JSONArray()
            val seen = HashSet<String>()
            saved.rows().forEach { r ->
                // A TV e o computador gravam "cat:#2|tipo|id" sem o catálogo junto. A fileira já entra no formato daqui, com o
                // catálogo dela, porque a leitura de lá corta a chave no "|" e o link de verdade pode ter "|" dentro.
                val part = r.optString("k").removePrefix("cat:").split('|', limit = 3)
                val base = refs[part[0]]
                if (base != null && part.size == 3) {
                    r.put("k", "$base|${part[1]}|${part[2]}").put("b", base).put("ty", part[1]).put("i", part[2])
                    byKey[r.optString("k")]?.let { c ->
                        if (!r.has("n")) r.put("n", c.optString("n").ifEmpty { c.optString("name") })
                        if (!r.has("a")) r.put("a", c.optString("a").ifEmpty { c.optString("addon") })
                    }
                }
                seen += r.optString("k").removePrefix("cat:")
                rows.put(r)
            }
            layout.rows().forEach { r -> if (r.optString("b") in alive && r.optString("k") !in seen) rows.put(r) }
            root.put("homeLayout", rows)
        }
        return missing
    }

    /** Nada do que o [dropLinks] tira. É a última conferência antes de gravar numa pasta que outros apps leem. */
    fun clean(root: JSONObject): Boolean {
        fun ok(v: String) = v.isEmpty() || open(v)
        fun nameOk(o: JSONObject) = o.optString("name").let { sourceName(it, "") == it }
        fun only(o: JSONObject, vararg keys: String) = o.keys().asSequence().all { it in keys }
        val live = root.optJSONObject("live")?.optJSONArray("sources").rows()
        val indexers = root.optJSONObject("usenet")?.optJSONArray("indexers").rows()
        val plugins = root.optJSONObject("plugins")
        val repos = plugins?.optJSONArray("repos").rows()
        val hidden = plugins?.optJSONArray(BLOCK).rows()
        return addonsClean(root) &&
            listOf("watchlist", "history").all { list -> root.optJSONArray(list).rows().all { x -> ART.all { openArt(x.optString(it)) } } } &&
            live.all { s -> nameOk(s) && ok(s.optString("url")) && ok(s.optString("epg")) && listOf("server", "user", "pass").all { s.optString(it).isEmpty() } } &&
            indexers.all { x -> nameOk(x) && openIndexer(x.optString("url")) == x.optString("url") && x.optString("apiPath") in listOf("", "/api") } &&
            repos.all { r -> open(r.optString("url")) && only(r, "url", "name", "enabled", "providers") } &&
            hidden.all { only(it, "host", "at", "name", "enabled", "providers") } &&
            (repos + hidden).all { r -> nameOk(r) && r.optJSONArray("providers").rows().all { only(it, "id", "enabled") } }
    }

    /** Nenhum link de addon configurado, nem na lista nem nas fileiras da Início, nem pedaço dele no nome do addon. */
    private fun addonsClean(root: JSONObject): Boolean = listOfNotNull(root, root.optJSONObject(BLOCK)).all { o ->
        fun ok(v: String) = v.isEmpty() || REF.matches(v) || open(v)
        o.optJSONArray("addons").rows().all { ok(it.optString("u")) && ok(it.optString("url")) } &&
            listOf("homeCatalogs", "homeLayout").all { key -> o.optJSONArray(key).rows().none { linkName(it.optString("a")) || linkName(it.optString("addon")) } } &&
            o.optJSONArray("homeCatalogs").rows().all { ok(it.optString("b")) && ok(it.optString("base")) } &&
            o.optJSONArray("homeLayout").rows().all { r -> ok(r.optString("b")) && (fixed(r) || ok(r.optString("k").removePrefix("cat:").substringBefore('|'))) }
    }

    private fun join(list: List<String>) = if (list.size > 1) list.dropLast(1).joinToString(", ") + " e " + list.last() else list.joinToString("")

    /** "2 addons e 1 fonte de canais". Com [sites], cada tipo leva até três pelo nome. */
    fun itemsText(m: Linkless, sites: Boolean = false): String = join(
        listOf(
            Triple(m.addons, "addon", "addons"),
            Triple(m.sources, "fonte de canais", "fontes de canais"),
            Triple(m.repos, "repositório de plugins", "repositórios de plugins"),
        ).filter { it.first.isNotEmpty() }.map { (list, one, many) ->
            val all = list.distinct()
            val names = if (all.size > 3) all.take(3) + "mais ${all.size - 3}" else all
            "${list.size} ${if (list.size == 1) one else many}" + if (sites) " (${join(names)})" else ""
        },
    )

    /** Frase da tela sobre o que veio sem o link. */
    fun missingText(m: Linkless): String = if (m.size == 0) ""
        else "${itemsText(m, sites = true)} ${if (m.size == 1) "veio" else "vieram"} sem o link, que pode levar chave. Adicione de novo depois de restaurar."

    /** Id do manifest. Alguns addons repetem nele um pedaço do link (o começo do código da conta), e aí ele sai em branco. */
    private fun idWithoutLink(url: String, id: String): String {
        val tail = url.replace(HOST, "")
        return if (id.split('.', ':', '_').any { p -> p.length > 7 && p.any { it in '0'..'9' } && p in tail }) "" else id
    }

    /** Fileira fixa do app ou coleção, que não leva link. */
    private fun fixed(r: JSONObject): Boolean = r.optString("k").let { SystemRow.of(it) != null || it.startsWith(HomeLayout.COL_PREFIX) }

    private fun entry(url: String, enabled: Boolean, id: String) = JSONObject().put("u", url).put("e", enabled).put("id", id)

    private fun catKey(c: JSONObject) =
        "${c.optString("b")}|${c.optString("t").ifEmpty { c.optString("type") }}|${c.optString("i").ifEmpty { c.optString("id") }}"

    private fun JSONArray?.rows(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
