package com.joabtv.app.data.calendar

import com.joabtv.app.data.calendar.CalendarEngine as E
import com.joabtv.app.data.remote.dto.TmdbEpisodeDto
import com.joabtv.app.data.remote.dto.TmdbMovieDto
import com.joabtv.app.data.remote.dto.TmdbNextEpisodeDto
import com.joabtv.app.data.remote.dto.TmdbReleaseCountryDto
import com.joabtv.app.data.remote.dto.TmdbReleaseDatesDto
import com.joabtv.app.data.remote.dto.TmdbReleaseEntryDto
import com.joabtv.app.data.remote.dto.TmdbSeasonDto
import com.joabtv.app.data.remote.dto.TmdbSeriesDetailDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Os 12 casos do contrato do calendário (seção 11), com hoje em 2026-11-28 (sábado). */
class CalendarEngineTest {
    private val today = E.parse("2026-11-28")!!
    private val now = 1_790_000_000_000L

    private fun d(s: String) = E.parse(s)!!
    private fun series(id: Int, vararg eps: CalEp, pop: Double = 10.0, name: String = "Série $id") =
        CalFacts(T_SERIES, id, name, pop, "Returning Series", eps = eps.toList(), at = now)
    private fun movie(id: Int, vararg rel: CalRel, pop: Double = 10.0, name: String = "Filme $id") =
        CalFacts(T_MOVIE, id, name, pop, "Released", rel = rel.toList(), at = now)
    private fun title(f: CalFacts, vararg src: String) = CalTitle(f.key, src.toSet(), f.name)

    @Test fun caso1_serieSemanal() {
        val f = series(1, CalEp(6, 3, "2026-11-15"), CalEp(6, 4, "2026-11-22"), CalEp(6, 5, "2026-11-29"))
        val ev = E.events(f)
        assertEquals(listOf("2026-11-15", "2026-11-22", "2026-11-29"), ev.map { it.date })
        assertTrue(ev.all { it.kind == K_EPISODE })
        val idx = E.index(mapOf(f.key to f), mapOf(f.key to title(f, SRC_LIST)), CalState())
        val start = E.weekStart(today)
        val week = (start..start + 6).flatMap { idx[it].orEmpty() }
        assertEquals(1, week.size)
        assertEquals("2026-11-22", week[0].date)
        assertEquals("T6 E4", E.episodeCode(week[0]))
    }

    @Test fun caso2_estreiaDeTemporada() {
        val ev = E.events(series(2, CalEp(2, 1, "2026-11-26"), CalEp(2, 2, "2026-12-03"))).associateBy { it.date }
        assertEquals(K_SEASON, ev["2026-11-26"]!!.kind)
        assertEquals(K_EPISODE, ev["2026-12-03"]!!.kind)
    }

    @Test fun caso3_estreiaDeSerie() {
        assertEquals(K_PREMIERE, E.events(series(3, CalEp(1, 1, "2026-12-05"))).single().kind)
    }

    @Test fun caso4_lote() {
        fun batch(s: Int, r: IntRange) = series(4, *r.map { CalEp(s, it, "2026-12-05") }.toTypedArray())
        val p = E.events(batch(1, 1..8)).single()
        assertEquals(K_PREMIERE, p.kind); assertEquals(8, p.count); assertEquals(1, p.episode); assertEquals(8, p.episodeTo)
        assertEquals("T1 E1 a E8", E.episodeCode(p))
        assertEquals(K_SEASON, E.events(batch(2, 1..8)).single().kind)
        val e = E.events(batch(2, 3..6)).single()
        assertEquals(K_EPISODE, e.kind); assertEquals(4, e.count)
    }

    private fun entry(type: Int, date: String) = TmdbReleaseEntryDto(type = type, releaseDate = date + "T00:00:00.000Z")

    @Test fun caso5_filmeRegioes() {
        val br = TmdbReleaseCountryDto("BR", listOf(entry(3, "2026-12-04")))
        val us = TmdbReleaseCountryDto("US", listOf(entry(3, "2026-12-04"), entry(4, "2027-01-10")))
        val f = E.movieFacts(TmdbMovieDto(id = 5, title = "F", releaseDates = TmdbReleaseDatesDto(listOf(us, br))), now)
        assertEquals(listOf(CalRel(K_CINEMA, "2026-12-04", "BR"), CalRel(K_DIGITAL, "2027-01-10", "US")), f.rel)
        assertEquals("Lançamento digital · EUA", E.kindLabel(K_DIGITAL, "US"))
        val br2 = TmdbReleaseCountryDto("BR", listOf(entry(3, "2026-12-04"), entry(4, "2027-02-01")))
        val f2 = E.movieFacts(TmdbMovieDto(id = 5, title = "F", releaseDates = TmdbReleaseDatesDto(listOf(us, br2))), now)
        assertEquals(CalRel(K_DIGITAL, "2027-02-01", "BR"), f2.rel.single { it.kind == K_DIGITAL })
    }

    @Test fun caso6_filmeSoComReleaseDate() {
        val f = E.movieFacts(TmdbMovieDto(id = 6, title = "F", releaseDate = "2026-12-18"), now)
        assertEquals(listOf(CalRel(K_CINEMA, "2026-12-18", "")), f.rel)
        assertEquals("Estreia nos cinemas", E.kindLabel(K_CINEMA, ""))
    }

    @Test fun caso7_serieDoTmdb() {
        val dto = TmdbSeriesDetailDto(
            id = 7, name = "S",
            nextEpisodeToAir = TmdbNextEpisodeDto("2026-11-29", 6, 5),
            lastEpisodeToAir = TmdbNextEpisodeDto("2026-11-22", 6, 4),
        )
        assertEquals(6, E.seasonToFetch(dto, today))
        val start = d("2026-11-01")
        val season = TmdbSeasonDto(6, (1..8).map { TmdbEpisodeDto(it, 6, "Ep $it", airDate = E.format(start + (it - 1) * 7L)) })
        assertEquals(8, E.events(E.seriesFacts(dto, season, now)).size)
        assertEquals(2, E.events(E.seriesFacts(dto, null, now)).size)
    }

    @Test fun caso8_serieSemProximoComUltimoVelho() {
        val dto = TmdbSeriesDetailDto(id = 8, name = "S", lastEpisodeToAir = TmdbNextEpisodeDto(E.format(today - 60), 3, 10))
        assertNull(E.seasonToFetch(dto, today))
        val f = E.seriesFacts(dto, null, now)
        assertEquals(listOf(CalEp(3, 10, E.format(today - 60))), f.eps)
    }

    private fun mv(date: String? = null, status: String? = null, adult: Boolean = false, countries: List<TmdbReleaseCountryDto> = emptyList()) =
        TmdbMovieDto(id = 1, title = "F", releaseDate = date, status = status, adult = adult, releaseDates = if (countries.isEmpty()) null else TmdbReleaseDatesDto(countries))
    private fun tv(status: String? = null, first: String? = null, next: String? = null, adult: Boolean = false) =
        TmdbSeriesDetailDto(id = 1, name = "S", firstAirDate = first, status = status, adult = adult, nextEpisodeToAir = next?.let { TmdbNextEpisodeDto(it, 1, 1) })

    // Botão do detalhe. Só se oferece com algo por vir, então título já lançado fica sem ele. Mesmos casos de tests/calendar-engine.test.cjs.
    @Test fun detalhe_filmeSoOferecePorVir() {
        assertTrue(E.detailOffer(mv("2026-12-10", "Post Production"), today))
        assertTrue("no dia do lançamento ainda oferece", E.detailOffer(mv("2026-11-28", "Released"), today))
        assertFalse("lançado ontem", E.detailOffer(mv("2026-11-27", "Released"), today))
        assertFalse("lançado há meses (o caso da tela do celular)", E.detailOffer(mv("2026-08-26", "Released"), today))
        val digital = TmdbReleaseCountryDto("BR", listOf(entry(4, "2026-12-05")))
        assertTrue("em cartaz com digital por vir", E.detailOffer(mv("2026-08-26", "Released", countries = listOf(digital)), today))
        val past = TmdbReleaseCountryDto("BR", listOf(entry(3, "2026-08-27")))
        assertFalse("cinema no passado e nada por vir", E.detailOffer(mv("2026-08-26", "Released", countries = listOf(past)), today))
        val soon = TmdbReleaseCountryDto("BR", listOf(entry(3, "2026-12-02")))
        assertTrue("estreia no Brasil por vir vale com a data de nível superior no passado", E.detailOffer(mv("2026-08-26", countries = listOf(soon)), today))
        assertTrue("sem data e em produção", E.detailOffer(mv(status = "In Production"), today))
        assertFalse("sem data e lançado", E.detailOffer(mv(status = "Released"), today))
        assertFalse("sem data e cancelado", E.detailOffer(mv(status = "Canceled"), today))
        assertFalse("adulto não entra no calendário", E.detailOffer(mv("2026-12-10", adult = true), today))
        assertFalse("resposta vazia do TMDB", E.detailOffer(TmdbMovieDto(id = 0), today))
    }

    @Test fun detalhe_serieSoOferecePorVirOuNoAr() {
        assertTrue(E.detailOffer(tv("Returning Series", "2019-01-01", next = "2026-11-29"), today))
        assertTrue("episódio de hoje", E.detailOffer(tv("Returning Series", "2019-01-01", next = "2026-11-28"), today))
        assertTrue("ainda vai estrear", E.detailOffer(tv("Planned", first = "2027-01-15"), today))
        assertTrue("no ar sem próxima data", E.detailOffer(tv("Returning Series", "2019-01-01"), today))
        assertTrue("data velha do próximo episódio no TMDB", E.detailOffer(tv("Returning Series", "2019-01-01", next = "2026-11-20"), today))
        assertFalse("terminada", E.detailOffer(tv("Ended", "2019-01-01"), today))
        assertFalse("o status vale em qualquer caixa", E.detailOffer(tv("ended", "2019-01-01"), today))
        assertFalse("cancelada", E.detailOffer(tv("Canceled", "2019-01-01"), today))
        assertFalse("cancelada com a outra grafia", E.detailOffer(tv("Cancelled", "2019-01-01"), today))
        assertTrue("episódio por vir vale mais que o status", E.detailOffer(tv("Ended", "2019-01-01", next = "2026-11-29"), today))
        assertFalse("resposta vazia do TMDB", E.detailOffer(TmdbSeriesDetailDto(id = 0, name = ""), today))
    }

    @Test fun caso9_visibilidade() {
        val onlyList = CalTitle("series:1", setOf(SRC_LIST), "A")
        val both = CalTitle("series:2", setOf(SRC_LIST, SRC_WATCHING), "B")
        val st = CalState(filters = CalFilters(sources = setOf(SRC_WATCHING, SRC_EXTRA)))
        assertFalse(E.visible(onlyList, st))
        assertTrue(E.visible(both, st))
        assertFalse(E.visible(both, CalState(hidden = mapOf(both.key to now))))
        val film = CalTitle("movie:3", setOf(SRC_LIST), "C")
        assertFalse(E.visible(film, CalState(filters = CalFilters(types = setOf(T_SERIES)))))
        assertTrue(E.visible(film, CalState()))
    }

    @Test fun caso10_avisos() {
        val a = series(10, CalEp(1, 3, "2026-11-28"), name = "A")
        val b = series(11, CalEp(1, 4, "2026-11-27"), name = "B")
        val c = series(12, CalEp(1, 5, "2026-11-26"), name = "C")
        val h = series(13, CalEp(1, 6, "2026-11-28"), name = "H")
        val facts = listOf(a, b, c, h).associateBy { it.key }
        val titles = facts.values.associate { it.key to title(it, SRC_LIST) }
        val st = CalState(notifyOn = true, hidden = mapOf(h.key to now))
        val due = E.dueAlerts(facts, titles, st, today)
        assertEquals(setOf(a.key, b.key), due.map { it.key }.toSet())
        val alertA = due.single { it.key == a.key }
        assertEquals("Novo episódio hoje", alertA.headline)
        assertEquals("A · T1 E3", alertA.body)
        val sent = E.markSent(st, due.flatMap { it.eventKeys }, now)
        assertTrue(E.dueAlerts(facts, titles, sent, today).isEmpty())
        assertTrue(E.dueAlerts(facts, titles, st.copy(notifyOn = false), today).isEmpty())
        assertEquals("series:10|2026-11-28|episode|1|3", alertA.eventKeys.single())
    }

    @Test fun caso11_janelas() {
        assertEquals(d("2026-11-22"), E.weekStart(today))
        assertEquals("22 a 28 de novembro de 2026", E.weekLabel(E.weekStart(today)))
        val w2 = E.weekStart(d("2026-11-30"))
        assertEquals(d("2026-11-29"), w2)
        assertEquals("29 de nov a 5 de dez de 2026", E.weekLabel(w2))
        assertEquals("27 de dez de 2026 a 2 de jan de 2027", E.weekLabel(E.weekStart(d("2026-12-28"))))
        val grid = E.monthGrid(2026, 11)
        assertEquals(d("2026-11-01"), grid.first)
        assertEquals(d("2026-12-05"), grid.last)
        assertEquals("novembro de 2026", E.monthLabel(2026, 11))
        assertEquals(6, E.dow(today))
        assertEquals("2026-11-28", E.format(today))
        assertEquals(d("2026-12-01"), E.shiftMonth(today, 1))
        assertEquals(d("2026-01-01"), E.shiftMonth(d("2026-02-10"), -1))
    }

    @Test fun caso12_ordem() {
        val mk = { kind: String, title: String, pop: Boolean ->
            CalEvent("k:$title", T_SERIES, 1, title, kind, "2026-11-28", today, popular = pop)
        }
        val list = listOf(
            mk(K_EPISODE, "Zeta", false), mk(K_DIGITAL, "Y", false), mk(K_CINEMA, "X", false),
            mk(K_SEASON, "W", false), mk(K_PREMIERE, "V", false),
            mk(K_EPISODE, "Ébano", false), mk(K_EPISODE, "Beta", true),
        ).sortedWith(E.ORDER)
        assertEquals(listOf("V", "W", "X", "Y", "Beta", "Ébano", "Zeta"), list.map { it.title })
    }

    // ── Além do contrato ──

    @Test fun filtroNaoDesligaOUltimo() {
        var f = CalFilters(types = setOf(T_MOVIE))
        f = E.toggleFilter(f, "types", T_MOVIE)
        assertEquals(setOf(T_MOVIE), f.types)
        assertEquals(setOf(T_MOVIE, T_SERIES), E.toggleFilter(f, "types", T_SERIES).types)
    }

    @Test fun botaoDoDetalhe() {
        val key = "series:9"
        val extra = CalExtra("Nove")
        // Fora e sem fonte grava nos adicionados.
        val added = E.toggleDetail(CalState(), key, emptySet(), extra, now)
        assertTrue(key in added.extra)
        // Só adicionado e aparecendo, tira dos adicionados.
        assertFalse(key in E.toggleDetail(added, key, emptySet(), extra, now).extra)
        // Na lista e aparecendo, oculta. De novo, mostra.
        val hidden = E.toggleDetail(CalState(), key, setOf(SRC_LIST), extra, now)
        assertTrue(key in hidden.hidden)
        val back = E.toggleDetail(hidden, key, setOf(SRC_LIST), extra, now)
        assertFalse(key in back.hidden); assertTrue(back.extra.isEmpty())
    }

    @Test fun filmeAssistidoNaoEntraPeloHistorico() {
        val t = E.collectTitles(
            list = emptyList(),
            watching = listOf(CalSeed("movie:1", "A", finished = true), CalSeed("movie:2", "B"), CalSeed("series:3", "C", finished = true)),
            extra = emptyMap(),
        )
        assertEquals(setOf("movie:2", "series:3"), t.keys)
    }

    @Test fun infantilEscondeBloqueadoEDesconhecido() {
        val ok = series(20, CalEp(1, 2, "2026-11-28")).copy(kidsBlocked = false)
        val no = series(21, CalEp(1, 2, "2026-11-28")).copy(kidsBlocked = true)
        val unk = series(22, CalEp(1, 2, "2026-11-28"))
        val facts = listOf(ok, no, unk).associateBy { it.key }
        val titles = facts.values.associate { it.key to title(it, SRC_LIST) }
        assertEquals(listOf(ok.key), E.index(facts, titles, CalState(), kids = true)[today]!!.map { it.key })
        assertEquals(3, E.index(facts, titles, CalState())[today]!!.size)
    }

    @Test fun validadeEPlano() {
        val soon = series(30, CalEp(1, 2, "2026-12-01"))
        assertEquals(6 * E.HOUR_MS, E.ttl(soon, today))
        assertEquals(7 * E.DAY_MS, E.ttl(soon.copy(status = "Ended", eps = listOf(CalEp(1, 2, "2025-01-01"))), today))
        val old = movie(31, CalRel(K_CINEMA, "2025-01-01", "BR"), CalRel(K_DIGITAL, "2025-03-01", "BR"))
        assertEquals(14 * E.DAY_MS, E.ttl(old, today))
        assertEquals(12 * E.HOUR_MS, E.ttl(movie(32, CalRel(K_CINEMA, "2026-12-20", "BR")), today))
        val titles = (1..80).map { CalTitle("movie:$it", setOf(SRC_LIST), "T$it", usedAt = it.toLong()) } +
            CalTitle("series:999", setOf(SRC_EXTRA), "X", usedAt = 0)
        val plan = E.fetchPlan(titles, emptyMap(), now, today)
        assertEquals(E.MAX_FETCH, plan.size)
        assertEquals("series:999", plan.first())
        assertEquals("movie:80", plan[1])
    }

    @Test fun codecIdaEVolta() {
        val st = CalState(
            view = "month", extra = mapOf("series:1" to CalExtra("A", "p", "b", "2024", 5)), hidden = mapOf("movie:2" to 7L),
            filters = CalFilters(sources = setOf(SRC_LIST), kinds = setOf(K_EPISODE, K_DIGITAL)), notifyOn = true,
            sent = mapOf("series:1|2026-11-22|episode|6|4" to 9L), seenDay = "2026-11-28",
        )
        assertEquals(st, CalendarCodec.decodeState(CalendarCodec.encodeState(st)))
        assertEquals(CalState(), CalendarCodec.decodeState("lixo"))
        val f = series(1, CalEp(6, 4, "2026-11-22", "Nome")).copy(kidsBlocked = false)
        assertEquals(f, CalendarCodec.decodeFacts(CalendarCodec.encodeFacts(f)))
        val m = movie(2, CalRel(K_CINEMA, "2026-12-04", "BR"))
        assertEquals(m, CalendarCodec.decodeFacts(CalendarCodec.encodeFacts(m)))
    }

    @Test fun datas() {
        for (s in listOf("1970-01-01", "2000-02-29", "2026-11-28", "2027-01-10", "1999-12-31")) assertEquals(s, E.format(E.parse(s)!!))
        assertEquals(0L, E.parse("1970-01-01"))
        assertNull(E.parse("2026-13-01"))
        assertNull(E.parse(""))
    }
}
