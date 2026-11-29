package com.joabtv.app.data.calendar

import org.json.JSONArray
import org.json.JSONObject

/** Texto guardado do calendário. Fatos no formato do item 4.1 e estado no formato do item 7 do contrato. */
object CalendarCodec {

    fun encodeFacts(f: CalFacts): String {
        val o = JSONObject().put("t", f.type).put("id", f.id).put("name", f.name).put("pop", f.pop)
            .put("status", f.status).put("poster", f.poster).put("backdrop", f.backdrop).put("at", f.at)
        if (f.kidsBlocked != null) o.put("kb", f.kidsBlocked)
        if (f.type == T_SERIES) o.put("eps", JSONArray().apply { f.eps.forEach { put(JSONArray().put(it.season).put(it.episode).put(it.date).put(it.name)) } })
        else o.put("rel", JSONArray().apply { f.rel.forEach { put(JSONArray().put(it.kind).put(it.date).put(it.region)) } })
        return o.toString()
    }

    fun decodeFacts(s: String?): CalFacts? = runCatching {
        val o = JSONObject(s ?: return null)
        val eps = o.optJSONArray("eps")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { e -> CalEp(e.optInt(0), e.optInt(1), e.optString(2), e.optString(3)) } }
        }.orEmpty()
        val rel = o.optJSONArray("rel")?.let { a ->
            (0 until a.length()).mapNotNull { i -> a.optJSONArray(i)?.let { e -> CalRel(e.optString(0), e.optString(1), e.optString(2)) } }
        }.orEmpty()
        CalFacts(
            o.getString("t"), o.getInt("id"), o.optString("name"), o.optDouble("pop", 0.0), o.optString("status"),
            o.optString("poster"), o.optString("backdrop"), eps, rel, o.optLong("at"),
            if (o.has("kb")) o.optBoolean("kb") else null,
        )
    }.getOrNull()

    private fun set(o: JSONObject?, all: Set<String>): Set<String> =
        if (o == null) all else all.filterTo(LinkedHashSet()) { o.optBoolean(it, true) }.ifEmpty { all }

    private fun obj(all: Set<String>, on: Set<String>) = JSONObject().apply { all.forEach { put(it, it in on) } }

    fun encodeState(st: CalState): String {
        val extra = JSONObject()
        st.extra.forEach { (k, e) ->
            extra.put(k, JSONObject().put("title", e.title).put("posterUrl", e.posterUrl).put("backdropUrl", e.backdropUrl)
                .put("year", e.year).put("addedAt", e.addedAt))
        }
        val hidden = JSONObject().apply { st.hidden.forEach { (k, v) -> put(k, v) } }
        val sent = JSONObject().apply { st.sent.forEach { (k, v) -> put(k, v) } }
        val f = st.filters
        return JSONObject().put("v", 1).put("view", st.view).put("extra", extra).put("hidden", hidden)
            .put("filters", JSONObject()
                .put("sources", obj(CalFilters.ALL_SOURCES, f.sources))
                .put("types", obj(CalFilters.ALL_TYPES, f.types))
                .put("kinds", obj(CalFilters.ALL_KINDS, f.kinds)))
            .put("notify", JSONObject().put("on", st.notifyOn).put("sent", sent).put("seenDay", st.seenDay))
            .toString()
    }

    fun decodeState(s: String?): CalState = runCatching {
        val o = JSONObject(s ?: return CalState())
        fun longs(x: JSONObject?) = x?.keys()?.asSequence()?.associateWith { x.optLong(it) }.orEmpty()
        val ex = o.optJSONObject("extra")
        val extra = ex?.keys()?.asSequence()?.mapNotNull { k ->
            ex.optJSONObject(k)?.let { e ->
                k to CalExtra(e.optString("title"), e.optString("posterUrl"), e.optString("backdropUrl"), e.optString("year"), e.optLong("addedAt"))
            }
        }?.toMap().orEmpty()
        val fo = o.optJSONObject("filters")
        val n = o.optJSONObject("notify")
        CalState(
            view = o.optString("view", "week").takeIf { it == "month" } ?: "week",
            extra = extra,
            hidden = longs(o.optJSONObject("hidden")),
            filters = CalFilters(
                set(fo?.optJSONObject("sources"), CalFilters.ALL_SOURCES),
                set(fo?.optJSONObject("types"), CalFilters.ALL_TYPES),
                set(fo?.optJSONObject("kinds"), CalFilters.ALL_KINDS),
            ),
            notifyOn = n?.optBoolean("on", false) ?: false,
            sent = longs(n?.optJSONObject("sent")),
            seenDay = n?.optString("seenDay").orEmpty(),
        )
    }.getOrDefault(CalState())
}
