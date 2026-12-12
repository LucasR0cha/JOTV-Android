package com.joabtv.app.data.local

import com.joabtv.app.data.remote.AddonCatalog
import com.joabtv.app.data.remote.AddonLinks

/**
 * Fileiras próprias do app. [catalog] marca as que vêm do catálogo JOTV (TMDB) e somem quando
 * o catálogo JOTV está desligado. As outras são do progresso de quem assiste.
 */
enum class SystemRow(val key: String, val label: String, val catalog: Boolean) {
    CONTINUE("sys:continue", "Continuar assistindo", false),
    NEW_EPISODES("sys:new_episodes", "Novos episódios", false),
    RECOMMENDED("sys:recommended", "Porque você assistiu", true),
    TRAILERS("sys:trailers", "Últimos trailers", true),
    TRENDING_MOVIES("sys:trending_movies", "Tops do Momento Filmes", true),
    TRENDING_TV("sys:trending_tv", "Tops do Momento Séries de TV", true),
    NOW_PLAYING("sys:now_playing", "Filmes nos cinemas", true),
    RELEASES("sys:releases", "Lançamentos do ano", true),
    GENRES("sys:genres", "Gêneros", true);

    companion object {
        fun of(key: String): SystemRow? = entries.firstOrNull { it.key == key }
        /** Antes das fileiras de addon, igual à Início de antes da personalização. */
        val HEAD = listOf(CONTINUE, NEW_EPISODES)
        val TAIL = listOf(RECOMMENDED, TRAILERS, TRENDING_MOVIES, TRENDING_TV, NOW_PLAYING, RELEASES, GENRES)
    }
}

/**
 * Uma fileira da Início. [ref] só existe nas fileiras de addon. [title] vazio usa o nome original.
 * [collection] é o título da coleção (chave "col:<id>"), preenchido a cada normalize e não salvo.
 */
data class HomeRowPref(
    val key: String,
    val enabled: Boolean = true,
    val title: String = "",
    val ref: HomeCatalogRef? = null,
    val collection: String = "",
) {
    val system: SystemRow? get() = SystemRow.of(key)
    val collectionId: String? get() = if (key.startsWith(HomeLayout.COL_PREFIX)) key.removePrefix(HomeLayout.COL_PREFIX) else null
    val defaultTitle: String get() = system?.label ?: ref?.name ?: collection
    val displayTitle: String get() = title.ifBlank { defaultTitle }
}

/** O que o app guarda do manifest de um addon para montar a Início sem ir na rede. [id] é o id do manifest. */
data class CachedAddon(val name: String, val catalogs: List<AddonCatalog>, val id: String = "")

/** Addon com fileiras demais ligadas no perfil. [n] é quantas aparecem agora. */
data class BigAddon(val base: String, val name: String, val n: Int)

object HomeLayout {

    /** Chave das fileiras de coleção ("col:<id da coleção>"). */
    const val COL_PREFIX = "col:"

    /** Teto de fileiras que um addon liga sozinho. Do 11º catálogo em diante ele chega escondido. */
    const val AUTO_ROWS = 10

    /** Acima disso o perfil recebe a pergunta "Deixar só as 10 primeiras?". */
    const val BIG_ADDON = 40

    /** Layout de quem nunca personalizou. [legacy] são as fileiras de addon marcadas no formato antigo. */
    fun default(legacy: List<HomeCatalogRef>): List<HomeRowPref> =
        SystemRow.HEAD.map { HomeRowPref(it.key) } +
            legacy.map { HomeRowPref(it.key, true, "", it) } +
            SystemRow.TAIL.map { HomeRowPref(it.key) }

    /**
     * Junta o que o perfil salvou com o que existe agora.
     * Fileira de addon removido sai. Fileira de addon desligado fica guardada (só não aparece).
     * Catálogo que o perfil ainda não viu entra no fim, ligado só quando o addon foi instalado
     * depois da Início personalizável ([autoOnBases]) e só até o teto [AUTO_ROWS] por addon. Assim
     * quem já usava o app não ganha uma enxurrada de fileiras, e addon novo aparece sozinho como
     * no Stremio sem inundar a Início. Com [keepOrphans] a fileira de addon removido fica na lista
     * (a tela Minha Início mostra "foi removido" e deixa a pessoa tirar).
     */
    fun normalize(
        saved: List<HomeRowPref>,
        installedBases: Set<String>,
        available: List<HomeCatalogRef>,
        autoOnBases: Set<String>,
        collections: List<com.joabtv.app.data.collections.MediaCollection> = emptyList(),
        keepOrphans: Boolean = false,
    ): List<HomeRowPref> {
        val avail = available.associateBy { it.key }
        val cols = collections.associateBy { COL_PREFIX + it.id }
        val out = ArrayList<HomeRowPref>()
        val seen = HashSet<String>()
        for (r in saved) {
            if (r.key in seen) continue
            if (r.system != null) { out += r; seen += r.key; continue }
            // Coleção apagada sai. O título acompanha a coleção, o nome dado pela pessoa fica.
            if (r.collectionId != null) { cols[r.key]?.let { out += r.copy(collection = it.title); seen += r.key }; continue }
            val ref = r.ref ?: continue
            if (ref.base !in installedBases) {
                if (keepOrphans) { out += r; seen += r.key }
                continue
            }
            // Nome do catálogo e do addon acompanham o manifest. O nome dado pela pessoa fica.
            out += avail[r.key]?.let { r.copy(ref = it) } ?: r
            seen += r.key
        }
        SystemRow.entries.filter { it.key !in seen }.forEach { out += HomeRowPref(it.key); seen += it.key }
        val perBase = HashMap<String, Int>()
        out.forEach { r -> r.ref?.let { perBase.merge(it.base, 1, Int::plus) } }
        available.filter { seen.add(it.key) }.forEach {
            val have = perBase[it.base] ?: 0
            perBase[it.base] = have + 1
            out += HomeRowPref(it.key, it.base in autoOnBases && have < AUTO_ROWS, "", it)
        }
        // Coleção nova entra ligada, no fim (a fixada sobe logo abaixo).
        collections.filter { seen.add(COL_PREFIX + it.id) }.forEach { out += HomeRowPref(COL_PREFIX + it.id, true, "", null, it.title) }
        val pinned = collections.filter { it.pinToTop }.mapTo(HashSet()) { COL_PREFIX + it.id }
        val ordered = genresLast(out)
        // Fixada no topo vem antes de tudo, como no Nuvio.
        return if (pinned.isEmpty()) ordered else ordered.filter { it.key in pinned } + ordered.filter { it.key !in pinned }
    }

    /** Gêneros carrega sem fim, então o que viesse depois dele nunca apareceria. */
    private fun genresLast(list: List<HomeRowPref>): List<HomeRowPref> {
        val g = list.firstOrNull { it.key == SystemRow.GENRES.key } ?: return list
        return list.filter { it.key != SystemRow.GENRES.key } + g
    }

    /**
     * Sobe ([delta] negativo) ou desce a fileira, trocando com a vizinha mais próxima que
     * [visible] mostra na tela. Gêneros não sai do fim.
     */
    fun move(list: List<HomeRowPref>, key: String, delta: Int, visible: (HomeRowPref) -> Boolean = { true }): List<HomeRowPref> {
        val i = list.indexOfFirst { it.key == key }
        if (i < 0 || delta == 0 || list[i].key == SystemRow.GENRES.key) return list
        var j = i + if (delta > 0) 1 else -1
        while (j in list.indices && !visible(list[j])) j += if (delta > 0) 1 else -1
        if (j !in list.indices || list[j].key == SystemRow.GENRES.key) return list
        val m = list.toMutableList()
        val t = m[i]; m[i] = m[j]; m[j] = t
        return m
    }

    /** Pode subir ou descer na lista que a tela mostra. */
    fun canMove(list: List<HomeRowPref>, key: String, delta: Int, visible: (HomeRowPref) -> Boolean = { true }): Boolean =
        move(list, key, delta, visible) !== list

    /**
     * Leva a fileira [key] para a posição [to], contada na lista sem ela. Fica abaixo das coleções
     * fixadas ([pinned]) e acima de Gêneros. Devolve a mesma lista quando a fileira não se move.
     */
    fun moveTo(list: List<HomeRowPref>, key: String, to: Int, pinned: Set<String> = emptySet()): List<HomeRowPref> {
        val from = list.indexOfFirst { it.key == key }
        if (from < 0 || key == SystemRow.GENRES.key || key in pinned) return list
        val rest = list.toMutableList().also { it.removeAt(from) }
        // Coleção fixada vem no topo e Gêneros no fim, então o miolo é o que sobra entre os dois.
        val lo = rest.count { it.key in pinned }
        val hi = rest.size - if (rest.any { it.key == SystemRow.GENRES.key }) 1 else 0
        val at = to.coerceIn(lo, maxOf(lo, hi))
        if (at == from) return list
        rest.add(at, list[from])
        return rest
    }

    /** Tira da lista as fileiras de um addon (a remoção do addon limpa o que era dele). */
    fun dropBase(list: List<HomeRowPref>, base: String): List<HomeRowPref> = list.filter { it.ref?.base != base }

    /** Deixa ligadas só as [keep] primeiras fileiras do addon [base] e esconde o resto, na ordem da lista. */
    fun keepFirst(list: List<HomeRowPref>, base: String, keep: Int = AUTO_ROWS): List<HomeRowPref> {
        var n = 0
        return list.map { r ->
            if (r.enabled && r.ref?.base == base && ++n > keep) r.copy(enabled = false) else r
        }
    }

    /**
     * Primeiro addon instalado com mais de [BIG_ADDON] fileiras aparecendo que ainda não ouviu a
     * pergunta (o perfil guarda em [keep] os que responderam "Manter todas").
     */
    fun bigAddon(list: List<HomeRowPref>, installedBases: Set<String>, keep: Set<String>): BigAddon? {
        val count = LinkedHashMap<String, BigAddon>()
        for (r in list) {
            val ref = r.ref ?: continue
            if (!r.enabled || ref.base !in installedBases) continue
            val cur = count[ref.base] ?: BigAddon(ref.base, ref.addon.ifBlank { "Um addon" }, 0)
            count[ref.base] = cur.copy(n = cur.n + 1)
        }
        return count.values.firstOrNull { it.n > BIG_ADDON && it.base !in keep }
    }

    /** "10 fileiras novas na Início." ou "10 de 40 fileiras na Início. Escolha outras em Fileiras." */
    fun rowsText(on: Int, all: Int): String =
        if (on >= all) (if (all == 1) "1 fileira nova" else "$all fileiras novas") + " na Início."
        else "$on de $all fileiras na Início. Escolha outras em Fileiras."

    /** Mensagem de addon instalado, a mesma na loja, no link e na importação. */
    fun installText(name: String, on: Int, all: Int): String =
        "$name instalado." + if (all > 0) " " + rowsText(on, all) else ""

    /** Fileiras que entraram desde a última visita à Minha Início. Sem registro ainda, nada é novo. */
    fun fresh(seen: Set<String>?, keys: List<String>): Set<String> =
        if (seen == null) emptySet() else keys.filterTo(LinkedHashSet()) { it !in seen }

    /**
     * Volta à ordem padrão. Fileiras fixas ligadas, nomes originais. As de addon mantêm o
     * liga e desliga de cada uma e seguem a prioridade dos addons.
     */
    fun reset(current: List<HomeRowPref>): List<HomeRowPref> {
        val addonRows = current.filter { it.system == null }.map { it.copy(title = "") }
        return SystemRow.HEAD.map { HomeRowPref(it.key) } + addonRows + SystemRow.TAIL.map { HomeRowPref(it.key) }
    }

    fun encode(list: List<HomeRowPref>): String {
        val arr = org.json.JSONArray()
        list.forEach { r ->
            val o = org.json.JSONObject().put("k", r.key).put("e", r.enabled)
            if (r.title.isNotBlank()) o.put("t", r.title)
            r.ref?.let { o.put("b", it.base).put("ty", it.type).put("i", it.id).put("n", it.name).put("a", it.addon) }
            arr.put(o)
        }
        return arr.toString()
    }

    /** Fileiras fixas como o webOS, o Tizen e o computador gravam ("popular" não existe aqui e cai). */
    private val WEB_KEYS = mapOf(
        "cw" to SystemRow.CONTINUE, "newEps" to SystemRow.NEW_EPISODES, "rec" to SystemRow.RECOMMENDED,
        "trendMovies" to SystemRow.TRENDING_MOVIES, "trendSeries" to SystemRow.TRENDING_TV, "theaters" to SystemRow.NOW_PLAYING,
        "releases" to SystemRow.RELEASES, "trailers" to SystemRow.TRAILERS, "genres" to SystemRow.GENRES,
    )

    /**
     * Layout de um backup, no formato daqui ou no das outras versões. Lá a fileira de addon é "cat:" mais a chave e não
     * leva o catálogo junto, então [catalogs] (o homeCatalogs do mesmo backup) dá o nome e o addon. Sem ele a chave basta.
     * Devolve null quando nada se aproveita, para o backup não apagar a Início que já existe.
     */
    fun fromBackup(raw: String, catalogs: List<HomeCatalogRef>): List<HomeRowPref>? {
        val byKey = catalogs.associateBy { it.key }
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val k = o.optString("k")
            WEB_KEYS[k]?.let { o.put("k", it.key) }
            if (!k.startsWith("cat:") || o.has("b")) continue
            val key = k.removePrefix("cat:")
            val parts = key.split('|', limit = 3)
            val ref = byKey[key] ?: if (parts.size == 3) HomeCatalogRef(parts[0], parts[1], parts[2], "", "") else continue
            o.put("k", ref.key).put("b", ref.base).put("ty", ref.type).put("i", ref.id).put("n", ref.name).put("a", ref.addon)
        }
        return decode(arr.toString())?.takeIf { it.isNotEmpty() }
    }

    fun decode(raw: String?): List<HomeRowPref>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val arr = org.json.JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val key = o.optString("k")
                val ref = if (o.has("b")) HomeCatalogRef(o.optString("b"), o.optString("ty"), o.optString("i"), o.optString("n"), o.optString("a"))
                    .takeIf { it.base.startsWith("http") && it.id.isNotBlank() } else null
                when {
                    SystemRow.of(key) != null -> HomeRowPref(key, o.optBoolean("e", true), o.optString("t"))
                    key.startsWith(COL_PREFIX) && key.length > COL_PREFIX.length -> HomeRowPref(key, o.optBoolean("e", true), o.optString("t"))
                    ref != null && ref.key == key -> HomeRowPref(key, o.optBoolean("e", true), o.optString("t"), ref)
                    else -> null
                }
            }
        }.getOrNull()
    }

    /**
     * Catálogos que entram sozinhos na Início, os de [AddonCatalog.home] verdadeiro dos addons instalados. Os outros
     * ficam no cache e só entram no layout pelo painel Fileiras ou pela Início da conta Nuvio.
     */
    fun available(entries: List<AddonEntry>, meta: Map<String, CachedAddon>): List<HomeCatalogRef> = entries.flatMap { e ->
        val base = AddonLinks.baseOf(e.url)
        val m = meta[base] ?: return@flatMap emptyList()
        m.catalogs.filter { it.home }.map { c -> HomeCatalogRef(base, c.type, c.id, c.name, m.name) }
    }

    /**
     * Fileiras de cada addon, ligadas e o total. O total é o de catálogos aceitos do cache do manifest e, sem cache, o de
     * fileiras do layout. Assim o addon só com catálogos fora da Início continua com o botão Fileiras.
     */
    fun rowCounts(layout: List<HomeRowPref>, meta: Map<String, CachedAddon>): Map<String, Pair<Int, Int>> {
        val rows = layout.filter { it.ref != null }.groupBy { it.ref!!.base }
        return (rows.keys + meta.keys).associateWith { base ->
            val mine = rows[base].orEmpty()
            mine.count { it.enabled } to (meta[base]?.catalogs?.size ?: mine.size)
        }
    }

    fun encodeAddons(map: Map<String, CachedAddon>): String {
        val root = org.json.JSONObject()
        map.forEach { (base, a) ->
            val cats = org.json.JSONArray()
            a.catalogs.forEach { c ->
                val o = org.json.JSONObject().put("t", c.type).put("i", c.id).put("n", c.name)
                if (!c.home) o.put("h", false)
                // Pares em vetor, porque o objeto do org.json não guarda a ordem dos filtros.
                if (c.extra.isNotEmpty()) o.put("x", org.json.JSONArray().apply { c.extra.forEach { (k, v) -> put(org.json.JSONArray().put(k).put(v)) } })
                cats.put(o)
            }
            root.put(base, org.json.JSONObject().put("n", a.name).put("c", cats).put("id", a.id))
        }
        return root.toString()
    }

    fun decodeAddons(raw: String?): Map<String, CachedAddon> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = org.json.JSONObject(raw)
            root.keys().asSequence().associateWith { base ->
                val o = root.getJSONObject(base)
                val cats = o.optJSONArray("c") ?: org.json.JSONArray()
                CachedAddon(
                    o.optString("n"),
                    (0 until cats.length()).mapNotNull { i ->
                        val c = cats.optJSONObject(i) ?: return@mapNotNull null
                        val x = c.optJSONArray("x")
                        val extra = LinkedHashMap<String, String>()
                        if (x != null) for (j in 0 until x.length()) x.optJSONArray(j)?.takeIf { it.length() == 2 }?.let { extra[it.optString(0)] = it.optString(1) }
                        AddonCatalog(c.optString("t"), c.optString("i"), c.optString("n"), c.optBoolean("h", true), extra).takeIf { it.id.isNotBlank() }
                    },
                    o.optString("id"),
                )
            }
        }.getOrDefault(emptyMap())
    }
}
