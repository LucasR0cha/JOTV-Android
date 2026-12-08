package com.joabtv.app.data.accounts

import com.joabtv.app.data.local.HomeRowPref
import org.json.JSONObject

/**
 * Um item da Início da Nuvio (sync_pull_home_catalog_settings). [key] é "<manifest.id>:<tipo>:<catálogo>" no
 * catálogo e "collection_<id>" na coleção. [title] já vem com as pontas cortadas e no máximo 60 letras.
 */
data class NuvioHomeItem(val key: String, val enabled: Boolean, val order: Int, val title: String)

/** Início da Nuvio já lida, com [items] na ordem do order (empate pela posição no vetor). */
data class NuvioHomeSettings(val showType: Boolean = false, val items: List<NuvioHomeItem> = emptyList())

/** Resultado de aplicar a Início da Nuvio. [ordered] fileiras casaram, [hidden] delas escondidas, [ignored] itens sem par. */
data class NuvioHomeApplied(val layout: List<HomeRowPref>, val ordered: Int, val hidden: Int, val ignored: Int)

/**
 * Motor da Início da Nuvio. Kotlin puro, sem Android, para rodar na JVM. As fileiras que casam com a Nuvio passam a
 * ocupar, na ordem dela, os lugares que já ocupavam. Fileiras do JOTV e catálogos que não vieram na Nuvio ficam onde
 * estão e como estão. Aplicar duas vezes dá o mesmo resultado.
 */
object NuvioHome {
    const val TITLE_MAX = 60

    /** Lê o settings_json. Sem campo show_catalog_type vale falso, que é o padrão do JOTV. */
    fun parse(settings: JSONObject?): NuvioHomeSettings {
        if (settings == null) return NuvioHomeSettings()
        val arr = settings.optJSONArray("items") ?: return NuvioHomeSettings(settings.optBoolean("show_catalog_type", false))
        val items = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val key = keyOf(o).ifBlank { return@mapNotNull null }
            Triple(i, o.optInt("order", i), NuvioHomeItem(key, o.optBoolean("enabled", true), o.optInt("order", i), text(o, "custom_title").take(TITLE_MAX)))
        }.sortedWith(compareBy({ it.second }, { it.first })).map { it.third }
        return NuvioHomeSettings(settings.optBoolean("show_catalog_type", false), items)
    }

    /**
     * Chave de um item. O campo key vale quando vem. Sem ele, coleção vira "collection_<id>" e catálogo é montado com
     * addon_id, type e catalog_id. O manifest.id pode ter dois-pontos, então a chave nunca é quebrada.
     */
    fun keyOf(o: JSONObject): String {
        text(o, "key").takeIf { it.isNotEmpty() }?.let { return it }
        if (o.optBoolean("is_collection")) return text(o, "collection_id").takeIf { it.isNotEmpty() }?.let { "collection_$it" }.orEmpty()
        val addon = text(o, "addon_id")
        val type = text(o, "type")
        val cat = text(o, "catalog_id")
        return if (addon.isEmpty() || cat.isEmpty()) "" else "$addon:$type:$cat"
    }

    /** Chave Nuvio de uma fileira do JOTV. [manifestIds] leva a base do addon ao id do manifest. */
    fun rowKey(r: HomeRowPref, manifestIds: Map<String, String>): String? {
        r.collectionId?.let { return "collection_$it" }
        val ref = r.ref ?: return null
        val id = manifestIds[ref.base]?.takeIf { it.isNotBlank() } ?: return null
        return "$id:${ref.type}:${ref.id}"
    }

    /** Nome padrão com o tipo, quando a Nuvio pede ("Top - Filmes"). Hífen comum, nunca travessão. */
    private fun withType(r: HomeRowPref): String {
        val ref = r.ref ?: return ""
        val type = when (ref.type) { "movie" -> "Filmes"; "series" -> "Séries"; "all" -> "Filmes e séries"; else -> return "" }
        return "${ref.name} - $type"
    }

    /**
     * Registra, escondido, o catálogo que a conta lista e o JOTV ainda não tem como fileira, quando ele está no cache do
     * manifest do addon de mesmo id ([cache] por base). O [apply] liga e ordena depois. Catálogo de busca nunca está no
     * cache, então continua sem par. Kotlin puro.
     */
    fun registerMissing(
        layout: List<HomeRowPref>,
        s: NuvioHomeSettings,
        manifestIds: Map<String, String>,
        cache: Map<String, com.joabtv.app.data.local.CachedAddon>,
    ): List<HomeRowPref> {
        val have = layout.mapNotNullTo(HashSet()) { rowKey(it, manifestIds) }
        val known = layout.mapTo(HashSet()) { it.key }
        // A chave da conta é montada e comparada inteira, porque o id do manifest pode ter dois-pontos.
        val offer = HashMap<String, com.joabtv.app.data.local.HomeCatalogRef>()
        manifestIds.forEach { (base, id) ->
            val a = cache[base] ?: return@forEach
            if (id.isBlank()) return@forEach
            a.catalogs.forEach { c -> offer.putIfAbsent("$id:${c.type}:${c.id}", com.joabtv.app.data.local.HomeCatalogRef(base, c.type, c.id, c.name, a.name)) }
        }
        val added = s.items.mapNotNull { item ->
            if (item.key in have) return@mapNotNull null
            val ref = offer[item.key] ?: return@mapNotNull null
            if (!known.add(ref.key)) return@mapNotNull null
            HomeRowPref(ref.key, false, "", ref)
        }
        if (added.isEmpty()) return layout
        // Logo depois da última fileira do mesmo addon, para o apply não levar as dele para baixo das fileiras do JOTV.
        val out = layout.toMutableList()
        added.groupBy { it.ref!!.base }.forEach { (base, rows) ->
            val at = out.indexOfLast { it.ref?.base == base }
            if (at < 0) out.addAll(rows) else out.addAll(at + 1, rows)
        }
        return out
    }

    /**
     * Aplica a Início da Nuvio no layout completo do perfil (já normalizado, com todas as fileiras). Nada some da
     * lista. Catálogo que não casa com fileira (busca, addon sem o catálogo) vai para os ignorados.
     */
    fun apply(layout: List<HomeRowPref>, s: NuvioHomeSettings, manifestIds: Map<String, String>): NuvioHomeApplied {
        val byKey = LinkedHashMap<String, Int>()
        layout.forEachIndexed { i, r -> rowKey(r, manifestIds)?.let { byKey.putIfAbsent(it, i) } }
        val used = LinkedHashSet<Int>()
        val placed = ArrayList<HomeRowPref>()
        var ignored = 0
        for (item in s.items) {
            val i = byKey[item.key]
            if (i == null || !used.add(i)) { ignored++; continue }
            val r = layout[i]
            val title = item.title.ifEmpty { if (s.showType && r.collectionId == null) withType(r) else "" }
            placed += r.copy(enabled = item.enabled, title = title)
        }
        val out = layout.toMutableList()
        used.sorted().forEachIndexed { n, idx -> out[idx] = placed[n] }
        return NuvioHomeApplied(out, placed.size, placed.count { !it.enabled }, ignored)
    }

    /**
     * O sync automático só reaplica quando a conta mudou de verdade, ou quando algum manifest não respondeu na
     * última vez ([failedBefore]). Edição local em Fileiras vale até lá. A importação manual aplica sempre.
     */
    fun shouldApply(previousHash: String, hash: String, failedBefore: Boolean = false): Boolean =
        hash.isNotEmpty() && (hash != previousHash || failedBefore)

    /** Marcador no registro da parte Início. As sugestões do JOTV já foram desligadas uma vez neste perfil. */
    const val SUGGESTIONS_OFF = "sugestoes-off"

    /** Desliga as sugestões do JOTV só na primeira aplicação no perfil e só se alguma fileira casou. */
    fun turnSuggestionsOff(doneBefore: Boolean, ordered: Int): Boolean = !doneBefore && ordered > 0

    /**
     * Bases de addon instalado que podem ter catálogo novo. A conta lista um catálogo do addon (pelo id do manifest)
     * que o JOTV ainda não registrou. Esses manifests são lidos de novo antes de casar.
     */
    fun missingBases(layout: List<HomeRowPref>, s: NuvioHomeSettings, manifestIds: Map<String, String>): Set<String> {
        val have = layout.mapNotNullTo(HashSet()) { rowKey(it, manifestIds) }
        val miss = s.items.filter { it.key !in have && !it.key.startsWith("collection_") }
        return manifestIds.filterTo(LinkedHashMap()) { (_, id) -> id.isNotBlank() && miss.any { it.key.startsWith("$id:") } }.keys
    }

    /**
     * Coleções depois de uma conferência da conta. A de mesmo id é trocada no lugar, a nova entra no fim e a que o
     * JOTV trouxe antes da conta ([fromAccount]) e sumiu dela sai. Coleção criada só no JOTV nunca sai.
     */
    fun mergeCollections(
        local: List<com.joabtv.app.data.collections.MediaCollection>,
        incoming: List<com.joabtv.app.data.collections.MediaCollection>,
        fromAccount: Set<String>,
    ): List<com.joabtv.app.data.collections.MediaCollection> {
        val inc = incoming.associateBy { it.id }
        val kept = local.mapNotNull { c -> inc[c.id] ?: c.takeIf { it.id !in fromAccount } }
        val have = kept.mapTo(HashSet()) { it.id }
        return kept + incoming.filter { have.add(it.id) }
    }

    /** Resumo da parte ("19 fileiras ordenadas e 2 escondidas"). */
    fun summary(ordered: Int, hidden: Int): String =
        (if (ordered == 1) "1 fileira ordenada" else "$ordered fileiras ordenadas") + " e $hidden " + if (hidden == 1) "escondida" else "escondidas"

    /** Hash curto do texto aplicado, para saber se a conta mudou. */
    fun hash(text: String): String = if (text.isEmpty()) "" else
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    /** O settings_json pode vir como objeto ou como texto com JSON dentro. */
    fun objectField(row: JSONObject, name: String): JSONObject? {
        if (row.isNull(name)) return null
        return row.optJSONObject(name) ?: runCatching { JSONObject(row.optString(name)) }.getOrNull()
    }

    /**
     * Pode rodar o sync automático. Precisa do Manter igual ligado, de sessão e de nenhuma importação em andamento.
     * [lastCheck] é a última conferência deste perfil nesta abertura (0 quando ainda não teve). Depois da primeira,
     * só passados 30 minutos (a volta do segundo plano).
     */
    fun autoDue(keepSync: Boolean, signedIn: Boolean, lastCheck: Long, now: Long, importing: Boolean = false): Boolean =
        keepSync && signedIn && !importing && (lastCheck == 0L || now - lastCheck > AUTO_GAP)

    const val AUTO_GAP = 30 * 60_000L

    private fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name).trim()
}
