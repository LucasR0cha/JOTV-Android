package com.joabtv.app.data.live

import org.json.JSONArray
import org.json.JSONObject

data class LiveAddonCatalog(
    val type: String,
    val id: String,
    val name: String,
    val genres: List<String> = emptyList(),
    val genreRequired: Boolean = false,
    val paginated: Boolean = false,
    /** Gêneros opcionais que o manifest declara (Futebol, NBA, UFC). São os grupos que valem para os itens do catálogo. */
    val tags: List<String> = emptyList(),
    /** O catálogo aceita o parâmetro date, que é o guia nativo do Stremio, com a programação do dia de todos os canais em lote. */
    val date: Boolean = false,
)

/** [sub] é a linha de cima do title ("descrição do canal"), quando o addon manda a opção na de baixo. */
data class LiveStream(val url: String, val headers: Map<String, String> = emptyMap(), val label: String = "Transmissão", val sub: String = "")

/** Leitura do contrato de canais sem depender do Android. */
object LiveAddonParser {
    private val liveTypes = setOf("tv", "channel", "live")

    fun catalogs(manifest: JSONObject): List<LiveAddonCatalog> {
        val resources = manifest.optJSONArray("resources") ?: return emptyList()
        val streamTypes = (0 until resources.length()).flatMap { i ->
            when (val r = resources.opt(i)) {
                "stream" -> liveTypes.toList()
                is JSONObject -> if (r.optString("name") == "stream") strings(r.optJSONArray("types")).ifEmpty { liveTypes.toList() } else emptyList()
                else -> emptyList()
            }
        }.toSet()
        val cats = manifest.optJSONArray("catalogs") ?: return emptyList()
        return (0 until cats.length()).mapNotNull { i ->
            val c = cats.optJSONObject(i) ?: return@mapNotNull null
            val type = c.optString("type")
            val id = c.optString("id")
            if (type !in liveTypes || type !in streamTypes || id.isBlank()) return@mapNotNull null
            val extra = c.optJSONArray("extra")
            val fields = (0 until (extra?.length() ?: 0)).mapNotNull { extra?.optJSONObject(it) }
            val required = strings(c.optJSONArray("extraRequired")) + fields.filter { it.optBoolean("isRequired") }.map { it.optString("name") }
            val genres = strings(fields.firstOrNull { it.optString("name") == "genre" }?.optJSONArray("options"))
                .ifEmpty { strings(c.optJSONArray("genres")) }
            if (required.any { it != "genre" } || ("genre" in required && genres.isEmpty())) return@mapNotNull null
            // Gênero opcional vira a lista de grupos do catálogo. "Todos" não é grupo.
            val tags = if ("genre" in required) emptyList<String>() else genres.filterNot { it.trim().lowercase() in ALL_WORDS }
            LiveAddonCatalog(type, id, c.optString("name").ifBlank { id }, genres, "genre" in required, fields.any { it.optString("name") == "skip" }, tags,
                date = fields.any { it.optString("name") == "date" })
        }
    }

    private val ALL_WORDS = setOf("todos", "all", "tudo")

    /** Linhas de um texto do addon, sem espaço repetido nem linha vazia. */
    private fun textLines(raw: String) = raw.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() }

    fun channels(body: JSONObject, source: LiveSource, catalog: LiveAddonCatalog, genre: String = ""): List<LiveChannel> {
        val metas = body.optJSONArray("metas") ?: return emptyList()
        return (0 until metas.length()).mapNotNull { i ->
            val m = metas.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            // O nome pode vir em duas linhas ("⚽ Leeds x Coventry" e "⏰ 12:00 • Premier League"). Elas viram título e subtítulo do cartão.
            val name = textLines(m.optString("name"))
            // Com a lista de gêneros do manifest, ficam só as etiquetas dela (sem o provedor e a competição que o addon junta).
            val tags = strings(m.optJSONArray("genres")).let { all -> if (catalog.tags.isEmpty()) all else all.filter { it in catalog.tags }.ifEmpty { all } }
            LiveChannel(
                id = "${source.id}:$id", sourceId = source.id, name = name.firstOrNull() ?: id, url = "",
                logo = image(m),
                group = tags.joinToString(";").ifBlank { genre.ifBlank { catalog.name } },
                addonBase = source.url, addonId = id, addonType = catalog.type,
                subtitle = name.drop(1).joinToString(" · "), catalogId = catalog.id,
            )
        }
    }

    /** Linhas do texto no formato "horário – horário · título" (AGORA, NO AR, A SEGUIR), o jeito do Fenix TV. */
    private fun rangeTextPrograms(text: String, now: Long): List<LiveProgram> {
        val pattern = Regex("(?:AGORA\\s*\\()?([0-2]?\\d):([0-5]\\d)\\s*[–—-]\\s*([0-2]?\\d):([0-5]\\d)\\)?\\s*[:·|]\\s*(.+)", RegexOption.IGNORE_CASE)
        var last = 0L
        val lines = text.take(30000).lines().toMutableList()
        // Cabeçalho só com o horário ("NO AR ⏰10:30 - 11:00:") e o título na linha de baixo ("📆 28/11- Brasil Verde - Apresentado por...").
        for (i in 0 until lines.size - 1) {
            val head = HEAD_ONLY.find(lines[i]) ?: continue
            val below = lines[i + 1].replace(DATE_LEAD, "").trim()
            if (below.isNotEmpty()) { lines[i] = head.groupValues[1] + ": " + below; lines[i + 1] = "" }
        }
        return lines.asSequence().mapNotNull { line ->
            val m = pattern.find(line) ?: return@mapNotNull null
            val h = m.groupValues[1].toInt(); val endH = m.groupValues[3].toInt()
            if (h > 23 || endH > 23) return@mapNotNull null
            val startMin = h * 60 + m.groupValues[2].toInt()
            val stopMin = endH * 60 + m.groupValues[4].toInt()
            val length = (stopMin - startMin + 1440) % 1440
            if (length == 0) return@mapNotNull null
            val day = java.util.Calendar.getInstance().apply { timeInMillis = if (last > 0) last else now; set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, startMin % 60); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
            var start = day.timeInMillis
            if (last == 0L) {
                while (start > now + 43200000L) start -= 86400000L
                while (start + length * 60000L < now - 43200000L) start += 86400000L
            } else if (start < last) start += 86400000L
            last = start
            // "Título - descrição longa" vira título e descrição. Resto curto depois do traço é subtítulo e fica no título.
            val text = m.groupValues[5].trim()
            val cut = TITLE_DASH.find(text)?.range?.first ?: -1
            val rest = if (cut > 2) text.substring(cut).replaceFirst(TITLE_DASH_LEAD, "") else ""
            if (rest.length >= 30) LiveProgram(start, start + length * 60000L, text.substring(0, cut).take(300), rest.take(2000))
            else LiveProgram(start, start + length * 60000L, text.take(300))
        }.toList()
    }

    // ── Imagem e programação que o addon manda no meta ─────────────────────────────
    // Os addons de TV não combinam entre si. Uns põem o logo em logo, outros em poster, icon ou só no fundo, e a programação vem em
    // videos (startTime e endTime, ou só released, que é o jeito do Stremio) ou escrita na descrição ("NOW: título (09:00-10:00)",
    // "UPCOMING:" com "09:45 - título", "Agora" e "A seguir"). Aqui entra tudo o que dá para entender, do mesmo jeito que o iptvparse.js
    // da web (os dois leem tests/fixtures/live-addon-guide.json). [LiveProgram.approx] vale quando o horário é chute.

    private val BAD_IMAGE = Regex("(?:placehold\\.co|placeholder\\.com|dummyimage\\.com|stremio\\.com/website/wallpapers)", RegexOption.IGNORE_CASE)
    private val IMAGE_KEYS = listOf("logo", "poster", "thumbnail", "icon", "image", "background")
    private const val NO_END = -1L

    /** Endereço de imagem aceito. Começo com // usa https, e imagem de preencher lugar fica de fora, o app faz as iniciais melhor. */
    fun webImage(value: String?): String {
        var u = value.orEmpty().trim()
        if (u.startsWith("//")) u = "https:$u"
        return if (u.length < 2000 && Regex("^https?://[^\\s]+$", RegexOption.IGNORE_CASE).matches(u) && !BAD_IMAGE.containsMatchIn(u)) u else ""
    }

    /** Imagem do canal. Vale o primeiro campo que for endereço de imagem, na ordem do mais provável de ser um logo. */
    fun image(meta: JSONObject?): String {
        if (meta == null) return ""
        for (key in IMAGE_KEYS) webImage(meta.optString(key)).takeIf { it.isNotEmpty() }?.let { return it }
        return webImage(meta.optJSONArray("videos")?.optJSONObject(0)?.optString("thumbnail"))
    }

    private class Entry(val start: Long, val end: Long, val title: String, val desc: String)

    /** Minutos de um runtime como "60 min", "1h 30m", "90" ou 90. */
    private fun minutesOf(value: Any?): Double {
        if (value is Number) return value.toDouble().takeIf { it.isFinite() && it > 0 } ?: 0.0
        val t = value?.toString().orEmpty().lowercase()
        val h = Regex("(\\d+(?:[.,]\\d+)?)\\s*h").find(t)
        val m = Regex("(\\d+)\\s*(?:m|min)").find(t)
        if (h != null || m != null) return (h?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.times(60) ?: 0.0) + (m?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0)
        return Regex("^\\s*(\\d+)\\s*$").find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
    }

    /** Completa o fim dos programas que não trouxeram. Vale o começo do seguinte, e o último chuta uma hora. */
    private fun closeEnds(list: List<Entry>, approxAll: Boolean = false): List<LiveProgram> {
        val sorted = list.sortedBy { it.start }
        val out = ArrayList<LiveProgram>()
        for ((i, p) in sorted.withIndex()) {
            if (out.isNotEmpty() && out.last().start == p.start) continue
            val next = sorted.getOrNull(i + 1)
            var end = p.end
            var guess = approxAll
            if (end <= p.start) {
                if (next != null && next.start > p.start && next.start - p.start <= 43200000L) end = next.start
                else { end = p.start + 3600000L; guess = true }
            }
            out += LiveProgram(p.start, end, p.title, p.desc, guess)
        }
        return out
    }

    private fun firstText(v: JSONObject, vararg keys: String): String = keys.map { v.optString(it) }.firstOrNull { it.isNotBlank() && it != "null" }.orEmpty()

    /** Programas de meta.videos. Aceita startTime e endTime, ou released (o jeito do Stremio) com runtime ou o começo do seguinte. */
    private fun videoPrograms(videos: JSONArray?, now: Long): List<LiveProgram> {
        val list = ArrayList<Entry>()
        for (i in 0 until minOf(videos?.length() ?: 0, 500)) {
            val v = videos?.optJSONObject(i) ?: continue
            val title = v.optString("title").ifBlank { v.optString("name") }.take(300)
            val start = isoTime(firstText(v, "startTime", "start", "released", "airdate")) ?: continue
            if (title.isBlank() || title == "null") continue
            var end = isoTime(firstText(v, "endTime", "end", "stopTime", "stop")) ?: NO_END
            val explicit = end > start
            if (explicit && end - start >= 172800000L) continue
            if (!explicit) {
                // released sozinho também é data de episódio. Programa de verdade fica perto de hoje.
                if (start < now - 3 * 86400000L || start > now + 14 * 86400000L) continue
                val length = (minutesOf(v.opt("runtime") ?: v.opt("duration")) * 60000).toLong()
                end = if (length > 0 && length < 172800000L) start + length else NO_END
            }
            list += Entry(start, end, title, v.optString("overview").ifBlank { v.optString("description") }.takeIf { it != "null" }.orEmpty().take(2000))
        }
        return if (list.isEmpty()) emptyList() else closeEnds(list)
    }

    private const val LEAD = "^[^\\w\\u00C0-\\u024F]*"
    private const val CLOCK = "([0-2]?\\d)[:h]([0-5]\\d)"
    private const val DASH = "[\\u2013\\u2014-]"
    private const val NOW_WORDS = "NOW|AGORA|NO AR|ON AIR|LIVE NOW|AO VIVO|EM EXIBI[\\u00C7C][\\u00C3A]O|PLAYING|CURRENT"
    private const val NEXT_WORDS = "UPCOMING|COMING UP|UP NEXT|NEXT|A SEGUIR|PR[\\u00D3O]XIMOS?|EM BREVE|EM SEGUIDA|DEPOIS|MAIS TARDE|LATER"
    // Só o título, sem horário. Palavras mais firmes que as de cima, para uma frase solta do canal não virar programa.
    private const val NOW_TITLE_WORDS = "NOW|AGORA|NO AR|ON AIR|EM EXIBI[\\u00C7C][\\u00C3A]O"
    // NOW: Título (09:00-10:00), o jeito dos addons de M3U com guia.
    private val RE_NOW_PAREN = Regex("$LEAD(?:$NOW_WORDS)(?:\\s+PLAYING)?\\s*[:\\u2013\\u2014-]\\s*(.+?)\\s*\\(\\s*$CLOCK\\s*$DASH\\s*$CLOCK\\s*\\)\\s*\$", RegexOption.IGNORE_CASE)
    // Linha que abre a lista dos próximos ("UPCOMING:", "A seguir").
    private val RE_NEXT_HEAD = Regex("$LEAD(?:$NEXT_WORDS)\\b[^:\\n]*:?\\s*\$", RegexOption.IGNORE_CASE)
    // 09:45 - Título, só com o começo.
    private val RE_START_ONLY = Regex("$LEAD$CLOCK\\s*$DASH\\s*(?![0-2]?\\d[:h][0-5]\\d)(\\S.*?)\\s*\$")
    // Next: Título, com ou sem horário.
    private val RE_NEXT_TITLE = Regex("$LEAD(?:$NEXT_WORDS)\\s*(?:\\(?\\s*$CLOCK\\s*\\)?)?\\s*[:\\u2013\\u2014-]\\s*(\\S.*)\$", RegexOption.IGNORE_CASE)
    private val RE_NOW_TITLE = Regex("$LEAD(?:$NOW_TITLE_WORDS)\\s*[:\\u2013\\u2014-]\\s*(\\S.*)\$", RegexOption.IGNORE_CASE)

    /** O horário de relógio mais perto de agora, e o dia seguinte quando a ordem do texto volta atrás. */
    private fun clockMs(hour: Int, minute: Int, lengthMin: Int, now: Long, last: Long): Long {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = if (last > 0) last else now
            set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, minute); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        var s = cal.timeInMillis
        if (last <= 0) {
            while (s > now + 43200000L) s -= 86400000L
            while (s + lengthMin * 60000L < now - 43200000L) s += 86400000L
        } else if (s < last) s += 86400000L
        return s
    }

    private fun cleanTitle(text: String) = text.replace(Regex("\\s+"), " ").trim().take(300)

    /** Programação escrita na descrição, nos formatos que não são o de faixa horária. */
    private fun listedTextPrograms(text: String, now: Long): List<LiveProgram> {
        val lines = text.take(30000).lines()
        val list = ArrayList<Entry>()
        var last = 0L
        var anchored = false
        var inNext = false
        for (i in lines.indices) {
            val line = lines[i]
            val m = RE_NOW_PAREN.find(line)
            if (m != null) {
                val g = m.groupValues
                val h1 = g[2].toInt(); val m1 = g[3].toInt(); val h2 = g[4].toInt(); val m2 = g[5].toInt()
                val length = ((h2 * 60 + m2) - (h1 * 60 + m1) + 1440) % 1440
                if (length == 0 || h1 > 23 || h2 > 23) continue
                val start = clockMs(h1, m1, length, now, last)
                // O parágrafo de baixo, até a linha vazia ou o aviso dos próximos, é o resumo do programa.
                val desc = ArrayList<String>()
                var j = i + 1
                while (j < lines.size && j < i + 10) {
                    val below = lines[j].trim()
                    if (below.isEmpty() && desc.isEmpty()) { j++; continue }
                    if (below.isEmpty() || RE_NEXT_HEAD.containsMatchIn(below) || RE_NOW_PAREN.containsMatchIn(below)) break
                    desc += below
                    j++
                }
                list += Entry(start, start + length * 60000L, cleanTitle(g[1]), desc.joinToString(" ").take(2000))
                last = start; anchored = true; inNext = false
                continue
            }
            if (RE_NEXT_HEAD.containsMatchIn(line)) { inNext = true; continue }
            if (anchored || inNext) {
                val s = RE_START_ONLY.find(line)
                if (s != null && s.groupValues[1].toInt() <= 23) {
                    val at = clockMs(s.groupValues[1].toInt(), s.groupValues[2].toInt(), 0, now, last)
                    list += Entry(at, NO_END, cleanTitle(s.groupValues[3]), "")
                    last = at
                    continue
                }
                if (line.isNotBlank()) inNext = false
            }
        }
        return if (list.isEmpty()) emptyList() else closeEnds(list)
    }

    /** Só os títulos ("Now: X" e "Next: Y"). O horário é chute, a partir de quando o texto foi lido. */
    private fun titleOnlyPrograms(text: String, now: Long): List<LiveProgram> {
        var nowTitle = ""
        var nextTitle = ""
        var nextHour = ""
        var nextMinute = ""
        var hasNext = false
        for (line in text.take(30000).lines()) {
            if (nowTitle.isEmpty()) {
                val m = RE_NOW_TITLE.find(line)
                if (m != null) { nowTitle = cleanTitle(m.groupValues[1]); continue }
            }
            if (!hasNext) {
                val m = RE_NEXT_TITLE.find(line)
                if (m != null) { hasNext = true; nextTitle = cleanTitle(m.groupValues[3]); nextHour = m.groupValues[1]; nextMinute = m.groupValues[2] }
            }
        }
        if (nowTitle.length < 3) nowTitle = ""
        if (hasNext && nextTitle.length < 3) hasNext = false
        if (nowTitle.isEmpty() && !hasNext) return emptyList()
        val minute = now / 60000L * 60000L
        val out = ArrayList<LiveProgram>()
        if (nowTitle.isNotEmpty()) out += LiveProgram(minute, minute + 1800000L, nowTitle, "", true)
        if (hasNext) {
            val hour = nextHour.toIntOrNull()
            val from = if (hour != null && hour <= 23) clockMs(hour, nextMinute.toInt(), 0, now, 0L) else minute + 1800000L
            if (from > minute) out += LiveProgram(from, from + 1800000L, nextTitle, "", true)
        }
        return out
    }

    /**
     * Programação de um canal a partir do meta do addon. Tenta, nesta ordem, meta.videos, a descrição em faixa horária (Fenix TV),
     * a descrição em lista (NOW e UPCOMING) e por fim só os títulos.
     */
    fun programs(meta: JSONObject, now: Long = System.currentTimeMillis()): List<LiveProgram> {
        val fromVideos = videoPrograms(meta.optJSONArray("videos"), now)
        if (fromVideos.isNotEmpty()) return fromVideos
        val description = meta.optString("description")
        return rangeTextPrograms(description, now).ifEmpty { listedTextPrograms(description, now) }.ifEmpty { titleOnlyPrograms(description, now) }
    }

    /** Resposta de uma página do guia nativo (catálogo com date). Devolve a programação de cada canal pelo id do meta. */
    fun guide(response: JSONObject, now: Long = System.currentTimeMillis()): Map<String, List<LiveProgram>> {
        val metas = response.optJSONArray("metasDetailed") ?: response.optJSONArray("metas") ?: return emptyMap()
        val out = LinkedHashMap<String, List<LiveProgram>>()
        for (i in 0 until minOf(metas.length(), 10000)) {
            val m = metas.optJSONObject(i) ?: continue
            val id = m.optString("id").takeIf { it.isNotBlank() } ?: continue
            val list = videoPrograms(m.optJSONArray("videos"), now)
            if (list.isNotEmpty()) out[id] = list
        }
        return out
    }

    private val HEAD_ONLY = Regex("^(.*?[0-2]?\\d:[0-5]\\d\\s*[–—-]\\s*[0-2]?\\d:[0-5]\\d)\\)?\\s*:\\s*$")
    private val DATE_LEAD = Regex("^[^\\p{L}\\p{N}_]*(?:\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?\\s*[-–—:]\\s*)?")
    private val TITLE_DASH = Regex("\\s[–—-]\\s")
    private val TITLE_DASH_LEAD = Regex("^\\s[–—-]\\s")

    /**
     * Data do addon. Com fuso (Z ou +hh:mm) vale ele, sem fuso vale o horário do aparelho e só a data sozinha vale UTC, como no
     * Date.parse do JavaScript. As frações de segundo passam de três casas em alguns addons, e o SimpleDateFormat leria 123456 como
     * milissegundos, então elas são cortadas em três.
     */
    private fun isoTime(value: String): Long? {
        val v = value.trim().take(80)
        if (v.isEmpty()) return null
        val normalized = v.replace(Regex("(\\.\\d{3})\\d+"), "$1").replace(Regex("Z$"), "+0000").replace(Regex("([+-]\\d{2}):(\\d{2})$"), "$1$2")
        fun parse(pattern: String, utc: Boolean = false) = runCatching {
            java.text.SimpleDateFormat(pattern, java.util.Locale.ROOT).apply { isLenient = false; if (utc) timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(normalized)?.time
        }.getOrNull()
        for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss.SSSZ", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mmZ")) parse(pattern)?.let { return it }
        for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ss.SSS", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm")) parse(pattern)?.let { return it }
        return parse("yyyy-MM-dd", utc = true)
    }

    fun streams(body: JSONObject): List<LiveStream> {
        val streams = body.optJSONArray("streams") ?: return emptyList()
        return (0 until streams.length()).mapNotNull { i ->
            val s = streams.optJSONObject(i) ?: return@mapNotNull null
            val url = webUrl(s.optString("url")).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val raw = s.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                ?: s.optJSONObject("headers")
            val headers = linkedMapOf<String, String>()
            raw?.keys()?.asSequence()?.take(20)?.forEach { key ->
                val value = raw.opt(key) as? String ?: return@forEach
                if (Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]{1,64}$").matches(key) && value.length <= 4096 && value.none { it == '\r' || it == '\n' || it == '\u0000' } &&
                    key.lowercase() !in setOf("host", "content-length", "connection", "transfer-encoding")) {
                    headers[when (key.lowercase()) { "user-agent" -> "User-Agent"; "referer", "referrer" -> "Referer"; "origin" -> "Origin"; else -> key }] = value
                }
            }
            // Com duas linhas no title, a de baixo é a opção ("Uptv (Opção 1 - Conexão Direta)"), que muda de uma fonte para outra,
            // e a de cima descreve o canal. Senão vale o name, como sempre.
            val title = textLines(s.optString("title"))
            val name = textLines(s.optString("name"))
            val label = if (title.size > 1) title.last() else name.joinToString(" ").ifBlank { title.joinToString(" ") }.ifBlank { "Fonte ${i + 1}" }
            LiveStream(url, headers, label.take(160), if (title.size > 1) title.dropLast(1).joinToString(" · ").take(200) else "")
        }.distinctBy { it.url to it.headers }.let { list ->
            // Duas fontes com o mesmo nome ganham número, senão o menu não mostra qual está tocando.
            val used = HashMap<String, Int>()
            list.map { st ->
                val n = (used[st.label] ?: 0) + 1
                used[st.label] = n
                if (n > 1) st.copy(label = "${st.label} $n".take(160)) else st
            }
        }
    }

    private fun webUrl(value: String) = value.takeIf { Regex("^https?://[^\\s]+$", RegexOption.IGNORE_CASE).matches(it) }.orEmpty()
    private fun strings(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).mapNotNull { (array?.opt(it) as? String)?.takeIf(String::isNotBlank) }
}
