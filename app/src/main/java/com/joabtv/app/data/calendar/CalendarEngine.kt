package com.joabtv.app.data.calendar

import com.joabtv.app.data.remote.dto.TmdbMovieDto
import com.joabtv.app.data.remote.dto.TmdbNextEpisodeDto
import com.joabtv.app.data.remote.dto.TmdbSeasonDto
import com.joabtv.app.data.remote.dto.TmdbSeriesDetailDto

/*
 * Motor do calendário de lançamentos. Kotlin puro, sem Android, testado na JVM (CalendarEngineTest).
 * Segue o contrato em docs/superpowers/specs/2026-11-28-calendario-design.md.
 * Datas viajam como texto AAAA-MM-DD e viram dia corrido (dias desde 1970-01-01) para contas.
 * Nada de java.time, que não existe no Android 7 sem desugaring.
 */

const val SRC_LIST = "list"
const val SRC_WATCHING = "watching"
const val SRC_EXTRA = "extra"

const val K_EPISODE = "episode"
const val K_SEASON = "season"
const val K_PREMIERE = "premiere"
const val K_CINEMA = "cinema"
const val K_DIGITAL = "digital"

const val T_SERIES = "series"
const val T_MOVIE = "movie"

/** Episódio guardado no cache. [date] em AAAA-MM-DD. */
data class CalEp(val season: Int, val episode: Int, val date: String, val name: String = "")

/** Lançamento de filme guardado no cache. [region] vazio quando não se sabe o país. */
data class CalRel(val kind: String, val date: String, val region: String)

/**
 * Fatos de um título (o que o cache guarda). [kidsBlocked] é true quando o filtro infantil esconde o título e
 * null quando ainda não se sabe. É um campo a mais em relação ao contrato, para o perfil infantil.
 */
data class CalFacts(
    val type: String,
    val id: Int,
    val name: String,
    val pop: Double = 0.0,
    val status: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val eps: List<CalEp> = emptyList(),
    val rel: List<CalRel> = emptyList(),
    val at: Long = 0,
    val kidsBlocked: Boolean? = null,
) {
    val key: String get() = "$type:$id"
}

/** Evento do calendário (campos do item 4 do contrato). */
data class CalEvent(
    val key: String,
    val type: String,
    val tmdbId: Int,
    val title: String,
    val kind: String,
    val date: String,
    val day: Long,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeTo: Int = 0,
    val count: Int = 1,
    val name: String = "",
    val region: String = "",
    val popular: Boolean = false,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val sources: Set<String> = emptySet(),
) {
    /** Chave usada nos avisos, `tipo:tmdbId|data|kind|temporada|episódio`. */
    val eventKey: String get() = "$key|$date|$kind|$season|$episode"
}

/** Semente de um título que vem da lista ou do histórico. [finished] só vale para filme do histórico. */
data class CalSeed(
    val key: String,
    val title: String,
    val posterUrl: String = "",
    val year: String = "",
    val usedAt: Long = 0,
    val finished: Boolean = false,
)

/** Título que entra no calendário, com as fontes ativas dele. */
data class CalTitle(
    val key: String,
    val sources: Set<String>,
    val title: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val usedAt: Long = 0,
)

/** Adicionado à mão pelo detalhe. */
data class CalExtra(
    val title: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val addedAt: Long = 0,
)

/** O que mostrar. Cada conjunto guarda o que está ligado. */
data class CalFilters(
    val sources: Set<String> = ALL_SOURCES,
    val types: Set<String> = ALL_TYPES,
    val kinds: Set<String> = ALL_KINDS,
) {
    companion object {
        val ALL_SOURCES = setOf(SRC_LIST, SRC_WATCHING, SRC_EXTRA)
        val ALL_TYPES = setOf(T_SERIES, T_MOVIE)
        val ALL_KINDS = setOf(K_EPISODE, K_SEASON, K_PREMIERE, K_CINEMA, K_DIGITAL)
    }
}

/** Estado do calendário de um perfil (item 7 do contrato). */
data class CalState(
    val view: String = "week",
    val extra: Map<String, CalExtra> = emptyMap(),
    val hidden: Map<String, Long> = emptyMap(),
    val filters: CalFilters = CalFilters(),
    val notifyOn: Boolean = false,
    val sent: Map<String, Long> = emptyMap(),
    val seenDay: String = "",
)

/** Um aviso por título. */
data class CalAlert(val key: String, val type: String, val tmdbId: Int, val headline: String, val body: String, val eventKeys: List<String>)

object CalendarEngine {
    const val DAY_MS = 86_400_000L
    const val HOUR_MS = 3_600_000L
    const val MAX_FETCH = 60
    const val MAX_CACHE = 150
    const val SENT_DAYS = 60

    private const val IMG = "https://image.tmdb.org/t/p/"

    // ── Datas ────────────────────────────────────────────────────────────────

    /** Dia corrido de uma data civil (algoritmo de Howard Hinnant). */
    fun epochDay(y: Int, m: Int, d: Int): Long {
        val yy = (if (m <= 2) y - 1 else y).toLong()
        val era = Math.floorDiv(yy, 400L)
        val yoe = yy - era * 400
        val mp = ((m + 9) % 12).toLong()
        val doy = (153 * mp + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    /** Ano, mês e dia de um dia corrido. */
    fun civil(day: Long): IntArray {
        val z = day + 719_468
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era * 400 + if (m <= 2) 1 else 0
        return intArrayOf(y.toInt(), m.toInt(), d.toInt())
    }

    /** Lê AAAA-MM-DD (ou o começo de um texto maior). null quando não é data. */
    fun parse(s: String?): Long? {
        if (s == null || s.length < 10) return null
        if (s[4] != '-' || s[7] != '-') return null
        val y = s.substring(0, 4).toIntOrNull() ?: return null
        val m = s.substring(5, 7).toIntOrNull() ?: return null
        val d = s.substring(8, 10).toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        return epochDay(y, m, d)
    }

    fun format(day: Long): String {
        val (y, m, d) = civil(day).let { Triple(it[0], it[1], it[2]) }
        return String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", y, m, d)
    }

    /** Dia da semana com domingo 0 e sábado 6. */
    fun dow(day: Long): Int = Math.floorMod(day + 4, 7L).toInt()

    fun weekStart(day: Long): Long = day - dow(day)

    /** Grade do mês em semanas completas (domingo a sábado). */
    fun monthGrid(y: Int, m: Int): LongRange {
        val first = epochDay(y, m, 1)
        val next = if (m == 12) epochDay(y + 1, 1, 1) else epochDay(y, m + 1, 1)
        val last = next - 1
        return weekStart(first)..(weekStart(last) + 6)
    }

    /** Primeiro dia do mês seguinte ou anterior a [day] ([delta] em meses). */
    fun shiftMonth(day: Long, delta: Int): Long {
        val c = civil(day)
        val idx = c[0] * 12 + (c[1] - 1) + delta
        return epochDay(Math.floorDiv(idx, 12), Math.floorMod(idx, 12) + 1, 1)
    }

    private val MONTHS = arrayOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho",
        "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )
    private val MONTHS_SHORT = arrayOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
    val WEEKDAYS_SHORT = arrayOf("DOM", "SEG", "TER", "QUA", "QUI", "SEX", "SÁB")
    private val WEEKDAYS = arrayOf("Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado")

    fun monthName(m: Int): String = MONTHS[m - 1]
    fun weekdayName(day: Long): String = WEEKDAYS[dow(day)]

    /** Texto do período da semana que começa em [start]. */
    fun weekLabel(start: Long): String {
        val a = civil(start)
        val b = civil(start + 6)
        val dash = " a "
        return when {
            a[0] != b[0] -> "${a[2]} de ${MONTHS_SHORT[a[1] - 1]} de ${a[0]}$dash${b[2]} de ${MONTHS_SHORT[b[1] - 1]} de ${b[0]}"
            a[1] != b[1] -> "${a[2]} de ${MONTHS_SHORT[a[1] - 1]}$dash${b[2]} de ${MONTHS_SHORT[b[1] - 1]} de ${b[0]}"
            else -> "${a[2]}$dash${b[2]} de ${MONTHS[b[1] - 1]} de ${b[0]}"
        }
    }

    fun monthLabel(y: Int, m: Int): String = "${MONTHS[m - 1]} de $y"

    /** "22 de novembro". */
    fun dayLabel(day: Long): String = civil(day).let { "${it[2]} de ${MONTHS[it[1] - 1]}" }

    // ── Do TMDB para os fatos ────────────────────────────────────────────────

    /**
     * Temporada que vale pedir para a série, ou null quando não vale. Vale com próximo episódio ou com o último
     * há 45 dias ou menos.
     */
    fun seasonToFetch(d: TmdbSeriesDetailDto, today: Long): Int? {
        val next = d.nextEpisodeToAir?.takeIf { it.season > 0 }
        val last = d.lastEpisodeToAir?.takeIf { it.season > 0 }
        if (next != null) return next.season
        val lastDay = parse(last?.airDate) ?: return null
        return if (today - lastDay <= 45) last!!.season else null
    }

    private fun TmdbNextEpisodeDto.toEp(): CalEp? =
        if (season > 0 && parse(airDate) != null) CalEp(season, episode, airDate!!.take(10), name.orEmpty()) else null

    /**
     * Fatos de uma série. [season] é a resposta da temporada pedida (null quando não pediu ou falhou).
     * O último e o próximo episódio entram sempre, sem repetir o que a temporada já trouxe.
     */
    fun seriesFacts(d: TmdbSeriesDetailDto, season: TmdbSeasonDto?, now: Long, kidsBlocked: Boolean? = null): CalFacts {
        // O Gson monta o DTO sem construtor, então lista ausente no JSON chega nula.
        val seasonEps: List<com.joabtv.app.data.remote.dto.TmdbEpisodeDto>? = season?.episodes
        val fromSeason = seasonEps.orEmpty().mapNotNull { e ->
            if (parse(e.airDate) == null) null
            else CalEp(e.seasonNumber.takeIf { it > 0 } ?: season!!.seasonNumber, e.episodeNumber, e.airDate!!.take(10), e.name.orEmpty())
        }
        val edges = listOfNotNull(d.lastEpisodeToAir?.toEp(), d.nextEpisodeToAir?.toEp())
        val eps = (fromSeason + edges).distinctBy { it.season to it.episode }.sortedWith(compareBy({ it.date }, { it.season }, { it.episode }))
        return CalFacts(
            T_SERIES, d.id, d.name.orEmpty(), d.popularity ?: 0.0, d.status.orEmpty(),
            d.posterPath.orEmpty(), d.backdropPath.orEmpty(), eps = eps, at = now, kidsBlocked = kidsBlocked,
        )
    }

    /** Tipo de lançamento do TMDB para o kind. 2 e 3 são cinema, 4 é digital, o resto não entra. */
    fun kindOfReleaseType(t: Int?): String? = when (t) {
        2, 3 -> K_CINEMA
        4 -> K_DIGITAL
        else -> null
    }

    /** Fatos de um filme pedido com append_to_response=release_dates. */
    fun movieFacts(d: TmdbMovieDto, now: Long, kidsBlocked: Boolean? = null): CalFacts {
        val results: List<com.joabtv.app.data.remote.dto.TmdbReleaseCountryDto>? = d.releaseDates?.results
        val countries = results.orEmpty()
        fun datesOf(country: String, kind: String): List<String> = countries.filter { it.country == country }.flatMap { c ->
            val list: List<com.joabtv.app.data.remote.dto.TmdbReleaseEntryDto>? = c.dates
            list.orEmpty().filter { kindOfReleaseType(it.type) == kind }.mapNotNull { e -> e.releaseDate?.take(10)?.takeIf { parse(it) != null } }
        }
        val order = (listOf("BR", "US") + countries.map { it.country }).distinct()
        val rel = ArrayList<CalRel>(2)
        for (kind in listOf(K_CINEMA, K_DIGITAL)) {
            val region = order.firstOrNull { datesOf(it, kind).isNotEmpty() } ?: continue
            rel += CalRel(kind, datesOf(region, kind).min(), region)
        }
        if (rel.none { it.kind == K_CINEMA }) {
            d.releaseDate?.take(10)?.takeIf { parse(it) != null }?.let { rel.add(0, CalRel(K_CINEMA, it, "")) }
        }
        return CalFacts(
            T_MOVIE, d.id, (d.title ?: d.name).orEmpty(), d.popularity ?: 0.0, d.status.orEmpty(),
            d.posterPath.orEmpty(), d.backdropPath.orEmpty(), rel = rel, at = now, kidsBlocked = kidsBlocked,
        )
    }

    private val DONE_STATUS = setOf("released", "ended", "canceled", "cancelled")

    private fun statusDone(status: String?): Boolean = status.orEmpty().lowercase(java.util.Locale.ROOT) in DONE_STATUS

    /**
     * Se o detalhe do filme oferece o botão do calendário. Só enquanto ainda há o que acompanhar, então filme já lançado
     * fica sem o botão. Vale com data de cinema ou digital de hoje em diante (as que o calendário mostra). Sem data nenhuma,
     * vale até o TMDB marcar lançado ou cancelado. [d] vem de /movie/{id} com release_dates e [today] é dia corrido.
     */
    fun detailOffer(d: TmdbMovieDto, today: Long): Boolean {
        if (d.id <= 0 || d.adult) return false
        val days = movieFacts(d, 0).rel.mapNotNull { parse(it.date) } + listOfNotNull(parse(d.releaseDate))
        if (days.any { it >= today }) return true
        return days.isEmpty() && !statusDone(d.status)
    }

    /**
     * Mesma regra para a série. Vale com próximo episódio ou estreia de hoje em diante e, sem isso, até o TMDB marcar
     * terminada ou cancelada, porque série no ar sem data nova pode ganhar uma depois.
     */
    fun detailOffer(d: TmdbSeriesDetailDto, today: Long): Boolean {
        if (d.id <= 0 || d.adult) return false
        val days = listOfNotNull(parse(d.nextEpisodeToAir?.airDate), parse(d.firstAirDate))
        return days.any { it >= today } || !statusDone(d.status)
    }

    fun isPopular(pop: Double) = pop >= 30.0

    // ── Dos fatos para os eventos ────────────────────────────────────────────

    fun posterUrl(path: String) = if (path.isBlank()) "" else IMG + "w185" + path
    fun backdropUrl(path: String) = if (path.isBlank()) "" else IMG + "w300" + path

    /** Eventos de um título, sem filtro. [title] dá as fontes e o nome quando o cache não tem. */
    fun events(f: CalFacts, title: CalTitle? = null): List<CalEvent> {
        val name = f.name.ifBlank { title?.title.orEmpty() }
        val poster = posterUrl(f.poster).ifBlank { title?.posterUrl.orEmpty() }
        val backdrop = backdropUrl(f.backdrop).ifBlank { title?.backdropUrl.orEmpty() }
        val popular = isPopular(f.pop)
        val sources = title?.sources.orEmpty()
        val base = CalEvent(
            key = f.key, type = f.type, tmdbId = f.id, title = name, kind = K_EPISODE, date = "", day = 0,
            popular = popular, posterUrl = poster, backdropUrl = backdrop, sources = sources,
        )
        if (f.type == T_MOVIE) return f.rel.mapNotNull { r ->
            val day = parse(r.date) ?: return@mapNotNull null
            base.copy(kind = r.kind, date = r.date, day = day, region = r.region)
        }
        return f.eps.groupBy { it.date }.mapNotNull { (date, group) ->
            val day = parse(date) ?: return@mapNotNull null
            val g = group.sortedWith(compareBy({ it.season }, { it.episode }))
            val kind = when {
                g.any { it.season == 1 && it.episode == 1 } -> K_PREMIERE
                g.any { it.season > 1 && it.episode == 1 } -> K_SEASON
                else -> K_EPISODE
            }
            val first = g.first()
            base.copy(
                kind = kind, date = date, day = day, season = first.season, episode = first.episode,
                episodeTo = if (g.size > 1) g.last().episode else 0, count = g.size,
                name = if (g.size == 1) first.name else "",
            )
        }
    }

    // ── Quem entra e o que aparece ───────────────────────────────────────────

    fun keyOf(appType: String, tmdbId: Int) = (if (appType == "SERIES" || appType == T_SERIES) T_SERIES else T_MOVIE) + ":" + tmdbId
    fun typeOf(key: String) = key.substringBefore(':')
    fun idOf(key: String) = key.substringAfter(':').toIntOrNull() ?: 0

    /**
     * Junta Minha Lista, histórico e adicionados. Filme do histórico só entra se não foi assistido até o fim.
     * Toda série do histórico entra.
     */
    fun collectTitles(list: List<CalSeed>, watching: List<CalSeed>, extra: Map<String, CalExtra>): Map<String, CalTitle> {
        val out = LinkedHashMap<String, CalTitle>()
        fun add(key: String, src: String, title: String, poster: String, backdrop: String, year: String, used: Long) {
            val cur = out[key]
            out[key] = if (cur == null) CalTitle(key, setOf(src), title, poster, backdrop, year, used)
            else cur.copy(
                sources = cur.sources + src, title = cur.title.ifBlank { title }, posterUrl = cur.posterUrl.ifBlank { poster },
                backdropUrl = cur.backdropUrl.ifBlank { backdrop }, year = cur.year.ifBlank { year }, usedAt = maxOf(cur.usedAt, used),
            )
        }
        extra.forEach { (k, e) -> add(k, SRC_EXTRA, e.title, e.posterUrl, e.backdropUrl, e.year, e.addedAt) }
        watching.forEach { s -> if (!(typeOf(s.key) == T_MOVIE && s.finished)) add(s.key, SRC_WATCHING, s.title, s.posterUrl, "", s.year, s.usedAt) }
        list.forEach { s -> add(s.key, SRC_LIST, s.title, s.posterUrl, "", s.year, s.usedAt) }
        return out
    }

    /** O título aparece com os filtros de fonte e tipo e sem estar oculto. */
    fun visible(t: CalTitle, st: CalState): Boolean =
        t.key !in st.hidden && t.sources.any { it in st.filters.sources } && typeOf(t.key) in st.filters.types

    /** Peso do kind na ordem do dia. */
    fun kindWeight(kind: String) = when (kind) {
        K_PREMIERE -> 0
        K_SEASON -> 1
        K_CINEMA -> 2
        K_DIGITAL -> 3
        else -> 4
    }

    fun plain(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    /** Ordem dentro de um dia. Peso do kind, populares primeiro e título sem acento. */
    val ORDER: Comparator<CalEvent> = compareBy<CalEvent>({ kindWeight(it.kind) }, { if (it.popular) 0 else 1 }, { plain(it.title) })

    /**
     * Eventos que aparecem, já filtrados e ordenados, agrupados por dia corrido. É calculado uma vez quando o cache,
     * as fontes ou o estado mudam, e as janelas só leem daqui. [kids] tira o que o filtro infantil esconde (ou ainda
     * não conferiu).
     */
    fun index(facts: Map<String, CalFacts>, titles: Map<String, CalTitle>, st: CalState, kids: Boolean = false): Map<Long, List<CalEvent>> {
        val out = HashMap<Long, MutableList<CalEvent>>()
        for (t in titles.values) {
            if (!visible(t, st)) continue
            val f = facts[t.key] ?: continue
            if (kids && f.kidsBlocked != false) continue
            for (e in events(f, t)) {
                if (e.kind !in st.filters.kinds) continue
                out.getOrPut(e.day) { ArrayList(2) }.add(e)
            }
        }
        out.values.forEach { it.sortWith(ORDER) }
        return out
    }

    // ── Filtros, ocultos e adicionados ───────────────────────────────────────

    /** Liga ou desliga um item de um grupo. O último ligado de um grupo não desliga. */
    fun toggleFilter(f: CalFilters, group: String, id: String): CalFilters {
        fun flip(set: Set<String>): Set<String> = if (id in set) (if (set.size <= 1) set else set - id) else set + id
        return when (group) {
            "sources" -> f.copy(sources = flip(f.sources))
            "types" -> f.copy(types = flip(f.types))
            else -> f.copy(kinds = flip(f.kinds))
        }
    }

    fun hide(st: CalState, key: String, now: Long) = st.copy(hidden = st.hidden + (key to now))
    fun unhide(st: CalState, key: String) = st.copy(hidden = st.hidden - key)

    /** O título aparece no calendário ([baseSources] são lista e histórico, os adicionados vêm do estado). */
    fun isOn(st: CalState, key: String, baseSources: Set<String>): Boolean =
        (baseSources.isNotEmpty() || key in st.extra) && key !in st.hidden

    /**
     * Botão do detalhe. Aparecendo, oculta (lista ou histórico) ou tira dos adicionados (só adicionado). Fora, tira dos
     * ocultos e, se mesmo assim não tem fonte, grava nos adicionados.
     */
    fun toggleDetail(st: CalState, key: String, baseSources: Set<String>, extra: CalExtra, now: Long): CalState {
        if (isOn(st, key, baseSources)) {
            return if (baseSources.isNotEmpty()) hide(st, key, now) else st.copy(extra = st.extra - key)
        }
        val shown = unhide(st, key)
        return if (isOn(shown, key, baseSources)) shown else shown.copy(extra = shown.extra + (key to extra.copy(addedAt = now)))
    }

    // ── Cache ────────────────────────────────────────────────────────────────

    /** Validade dos fatos em milissegundos. */
    fun ttl(f: CalFacts, today: Long): Long {
        if (f.type == T_SERIES) {
            val next = f.eps.mapNotNull { parse(it.date) }.filter { it >= today }.minOrNull()
            return when {
                next != null && next - today <= 45 -> 6 * HOUR_MS
                f.status == "Ended" || f.status == "Canceled" -> 7 * DAY_MS
                else -> 24 * HOUR_MS
            }
        }
        val days = f.rel.mapNotNull { parse(it.date) }
        return when {
            f.rel.none { it.kind == K_DIGITAL } || days.any { it >= today } -> 12 * HOUR_MS
            days.isNotEmpty() && days.all { today - it > 120 } -> 14 * DAY_MS
            else -> 24 * HOUR_MS
        }
    }

    fun stale(f: CalFacts?, now: Long, today: Long) = f == null || now - f.at >= ttl(f, today)

    /**
     * Fila da atualização. Só o que venceu, na ordem extra e depois histórico e lista por uso mais recente, até
     * [MAX_FETCH]. Dentro do teto vão primeiro os que têm evento em [window].
     */
    fun fetchPlan(titles: Collection<CalTitle>, facts: Map<String, CalFacts>, now: Long, today: Long, window: LongRange? = null): List<String> {
        val ordered = titles.filter { stale(facts[it.key], now, today) }
            .sortedWith(compareBy<CalTitle>({ if (SRC_EXTRA in it.sources) 0 else 1 }, { -it.usedAt }))
            .take(MAX_FETCH)
        if (window == null) return ordered.map { it.key }
        fun inWindow(t: CalTitle) = facts[t.key]?.let { f -> events(f).any { it.day in window } } ?: false
        return ordered.sortedBy { if (inWindow(it)) 0 else 1 }.map { it.key }
    }

    /** Fica com os [MAX_CACHE] fatos mais novos. */
    fun trimCache(facts: Map<String, CalFacts>): Map<String, CalFacts> =
        if (facts.size <= MAX_CACHE) facts else facts.values.sortedByDescending { it.at }.take(MAX_CACHE).associateBy { it.key }

    // ── Textos ───────────────────────────────────────────────────────────────

    fun regionName(r: String) = when (r) {
        "BR" -> "Brasil"
        "US" -> "EUA"
        else -> r
    }

    fun kindLabel(kind: String, region: String = ""): String {
        val reg = regionName(region).let { if (it.isBlank()) "" else " · $it" }
        return when (kind) {
            K_SEASON -> "Nova temporada"
            K_PREMIERE -> "Estreia da série"
            K_CINEMA -> "Estreia nos cinemas$reg"
            K_DIGITAL -> "Lançamento digital$reg"
            else -> "Novo episódio"
        }
    }

    /** "T6 E4" ou "T2 E1 a E8". Vazio em filme. */
    fun episodeCode(e: CalEvent): String = when {
        e.type != T_SERIES || e.season <= 0 -> ""
        e.count > 1 -> "T${e.season} E${e.episode} a E${e.episodeTo}"
        else -> "T${e.season} E${e.episode}"
    }

    /** Linha de episódio do cartão, "T6 E4 · Nome do episódio". */
    fun episodeLine(e: CalEvent): String {
        val code = episodeCode(e)
        return if (code.isNotBlank() && e.name.isNotBlank()) "$code · ${e.name}" else code
    }

    fun alertHeadline(kind: String) = when (kind) {
        K_SEASON -> "Nova temporada hoje"
        K_PREMIERE -> "Estreia hoje"
        K_CINEMA -> "Estreia nos cinemas hoje"
        K_DIGITAL -> "Lançamento digital hoje"
        else -> "Novo episódio hoje"
    }

    fun alertBody(e: CalEvent): String = episodeCode(e).let { if (it.isBlank()) e.title else "${e.title} · $it" }

    // ── Avisos ───────────────────────────────────────────────────────────────

    /**
     * Avisos devidos. Evento de hoje ou de ontem (as últimas 24 horas, para aparelho desligado) de título que aparece
     * agora e ainda fora de `sent`. Um aviso por título, com o primeiro evento na ordem do dia.
     */
    fun dueAlerts(
        facts: Map<String, CalFacts>, titles: Map<String, CalTitle>, st: CalState, today: Long, kids: Boolean = false,
    ): List<CalAlert> {
        if (!st.notifyOn) return emptyList()
        val idx = index(facts, titles, st, kids)
        val due = (idx[today].orEmpty() + idx[today - 1].orEmpty()).filter { it.eventKey !in st.sent }
        return due.groupBy { it.key }.map { (key, list) ->
            val top = list.sortedWith(compareByDescending<CalEvent> { it.day }.then(ORDER)).first()
            CalAlert(key, top.type, top.tmdbId, alertHeadline(top.kind), alertBody(top), list.map { it.eventKey })
        }
    }

    /** Marca como avisado e esquece o que passou de 60 dias. */
    fun markSent(st: CalState, keys: Collection<String>, now: Long): CalState =
        st.copy(sent = (st.sent + keys.associateWith { now }).filterValues { now - it <= SENT_DAYS * DAY_MS })
}
