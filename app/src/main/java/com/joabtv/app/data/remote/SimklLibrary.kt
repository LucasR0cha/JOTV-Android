package com.joabtv.app.data.remote

import org.json.JSONArray
import org.json.JSONObject

/** Um título da biblioteca do Simkl com o status dele ([SimklLibrary.STATUSES]). */
data class SimklEntry(val tmdbId: Int, val series: Boolean, val title: String, val year: String, val status: String)

/**
 * Biblioteca do Simkl com o status de cada título. Fica à parte da Minha Lista, porque a lista daqui é "salvos" e volta
 * para os serviços como "planejo assistir". Visto, assistindo, em pausa e abandonado do Simkl nunca podem voltar assim.
 */
object SimklLibrary {
    /** Status do Simkl e o nome de cada um na tela, na ordem em que aparecem. */
    val STATUSES = listOf(
        "plantowatch" to "Planejo assistir", "watching" to "Assistindo", "completed" to "Visto", "hold" to "Em pausa", "dropped" to "Abandonado",
    )
    private const val MAX = 6000

    /** Lê a resposta de /sync/all-items (movies, shows e anime). Título sem id do TMDB e status desconhecido ficam de fora. */
    fun parse(root: JSONObject): List<SimklEntry> {
        val out = ArrayList<SimklEntry>()
        // O anime vem em lista própria, e o anime_type diz se é filme ou série.
        for ((key, fixed) in listOf<Pair<String, Boolean?>>("movies" to false, "shows" to true, "anime" to null)) {
            val rows = root.optJSONArray(key) ?: continue
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val status = row.optString("status")
                if (STATUSES.none { it.first == status }) continue
                val series = fixed ?: (row.optString("anime_type") != "movie")
                val media = row.optJSONObject("movie") ?: row.optJSONObject("show") ?: row
                val tmdb = media.optJSONObject("ids")?.optInt("tmdb") ?: 0
                if (tmdb <= 0) continue
                val title = media.optString("title").ifBlank { media.optString("name") }
                out += SimklEntry(tmdb, series, title, media.optInt("year").takeIf { it > 0 }?.toString().orEmpty(), status)
                if (out.size >= MAX) return out
            }
        }
        return out
    }

    fun encode(list: List<SimklEntry>): String {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("i", it.tmdbId).put("s", it.series).put("t", it.title).put("y", it.year).put("st", it.status)) }
        return a.toString()
    }

    /** Lê o que [encode] guardou. Texto vazio ou quebrado vira lista vazia. */
    fun decode(raw: String?): List<SimklEntry> = runCatching {
        val a = JSONArray(raw.orEmpty())
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            SimklEntry(o.getInt("i"), o.optBoolean("s"), o.optString("t"), o.optString("y"), o.optString("st"))
                .takeIf { it.tmdbId > 0 && STATUSES.any { s -> s.first == it.status } }
        }
    }.getOrDefault(emptyList())
}
