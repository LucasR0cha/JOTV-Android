package com.joabtv.app.ui.calendar

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.calendar.CalEvent
import com.joabtv.app.data.calendar.CalExtra
import com.joabtv.app.data.calendar.CalSeed
import com.joabtv.app.data.calendar.CalState
import com.joabtv.app.data.calendar.CalTitle
import com.joabtv.app.data.calendar.CalendarAlerts
import com.joabtv.app.data.calendar.CalendarEngine as E
import com.joabtv.app.data.calendar.CalendarRepository
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.entity.MovieHistoryEntity
import com.joabtv.app.data.local.entity.WatchlistEntity
import com.joabtv.app.data.local.playbackCompleted
import com.joabtv.app.data.repository.LibraryRepository
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Título oculto na folha de Itens ocultos. */
data class HiddenRow(val key: String, val title: String, val posterUrl: String)

/** O que a tela desenha. [index] já vem filtrado e ordenado por dia corrido. */
data class CalendarUi(
    val ready: Boolean = false,
    val today: Long = 0,
    val anchor: Long = 0,
    val state: CalState = CalState(),
    val index: Map<Long, List<CalEvent>> = emptyMap(),
    val upcoming: List<CalEvent> = emptyList(),
    val hasTitles: Boolean = false,
    val hidden: List<HiddenRow> = emptyList(),
    val refreshing: Boolean = false,
    val offline: Boolean = false,
) {
    val month: Boolean get() = state.view == "month"

    /** Dias da janela visível (semana ou grade do mês). */
    val window: LongRange get() =
        if (month) E.civil(anchor).let { E.monthGrid(it[0], it[1]) } else E.weekStart(anchor).let { it..it + 6 }

    val period: String get() =
        if (month) E.civil(anchor).let { E.monthLabel(it[0], it[1]) } else E.weekLabel(E.weekStart(anchor))
}

private data class Indexed(
    val ready: Boolean,
    val index: Map<Long, List<CalEvent>>,
    val upcoming: List<CalEvent>,
    val hasTitles: Boolean,
    val hidden: List<HiddenRow>,
)

/** Só redesenha a cada 250 ms no máximo. O primeiro valor passa na hora. */
private fun <T> Flow<T>.throttle(ms: Long): Flow<T> = conflate().transform { emit(it); delay(ms) }

/** Sementes do perfil ativo, observadas no banco. Compartilhado pela tela e pelo botão do detalhe. */
internal fun seedsFlow(library: LibraryRepository): Flow<Pair<List<CalSeed>, List<CalSeed>>> =
    combine(library.watchlist(), library.recentlyPlayed(), library.watchedMovies()) { list: List<WatchlistEntity>, hist: List<MovieHistoryEntity>, watched: Set<Int> ->
        list.map { CalSeed(E.keyOf(it.type, it.tmdbId), it.title, it.posterUrl, it.year, it.addedAt) } to
            hist.map {
                CalSeed(
                    E.keyOf(it.type, it.tmdbId), it.title, it.posterUrl, "", it.lastWatchedAt,
                    finished = it.type != "SERIES" && (it.tmdbId in watched || playbackCompleted(it.positionMs, it.durationMs)),
                )
            }
    }

@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val repo: CalendarRepository,
    library: LibraryRepository,
    private val prefs: PlatformPrefs,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val today = CalendarRepository.today()
    private val anchor = MutableStateFlow(today)
    private val loaded = MutableStateFlow(false)
    private val net = MutableStateFlow(false to false)
    private val kids = prefs.isKids

    private val titles: Flow<Map<String, CalTitle>> =
        combine(seedsFlow(library), repo.state()) { (list, hist), st -> E.collectTitles(list, hist, st.extra) }

    private val indexed: Flow<Indexed> =
        combine(titles, repo.facts.throttle(250), repo.state(), loaded) { t, facts, st, ok ->
            val idx = E.index(facts, t, st, kids)
            val upcoming = idx.keys.filter { it >= today }.sorted().asSequence().flatMap { idx.getValue(it).asSequence() }.take(6).toList()
            val hidden = st.hidden.entries.sortedByDescending { it.value }.map { (k, _) ->
                val f = facts[k]
                HiddenRow(k, t[k]?.title ?: f?.name ?: st.extra[k]?.title ?: k, t[k]?.posterUrl?.ifBlank { null } ?: E.posterUrl(f?.poster.orEmpty()))
            }
            Indexed(ok, idx, upcoming, t.isNotEmpty(), hidden)
        }.flowOn(Dispatchers.Default)

    val ui: StateFlow<CalendarUi> = combine(indexed, repo.state(), anchor, net) { i, st, a, n ->
        CalendarUi(i.ready, today, a, st, i.index, i.upcoming, i.hasTitles, i.hidden, n.first, n.second)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalendarUi(today = today, anchor = today))

    init {
        viewModelScope.launch { repo.loadFacts(); loaded.value = true }
    }

    /**
     * Atualiza o que venceu, com os títulos da janela visível primeiro. Chamada pela tela num LaunchedEffect, então
     * sair da tela cancela a fila.
     */
    suspend fun refresh() {
        repo.loadFacts()
        val t = titles.first()
        val window = ui.value.window
        val plan = E.fetchPlan(t.values, repo.facts.value, System.currentTimeMillis(), today, window)
        if (plan.isEmpty()) return
        net.value = true to false
        try {
            val offline = repo.refresh(plan, today)
            net.value = false to offline
        } finally {
            if (net.value.first) net.value = false to false
        }
    }

    fun setView(month: Boolean) { repo.update { it.copy(view = if (month) "month" else "week") } }

    fun step(delta: Int) {
        anchor.value = if (ui.value.month) E.shiftMonth(anchor.value, delta) else anchor.value + 7L * delta
    }

    fun goToday() { anchor.value = today }

    fun toggleFilter(group: String, id: String) { repo.update { it.copy(filters = E.toggleFilter(it.filters, group, id)) } }

    fun hide(key: String) { repo.update { E.hide(it, key, System.currentTimeMillis()) } }
    fun unhide(key: String) { repo.update { E.unhide(it, key) } }
    fun unhideAll() { repo.update { it.copy(hidden = emptyMap()) } }

    /** Liga ou desliga o sino. Ligado, arma o alarme e já confere os avisos de hoje. */
    fun setNotify(on: Boolean) {
        repo.update { it.copy(notifyOn = on) }
        CalendarAlerts.onAppOpen(context)
    }
}

/** Botão do detalhe. Estado Adicionar ao calendário ou No calendário, do perfil ativo. */
@HiltViewModel
class CalendarButtonViewModel @Inject constructor(
    private val repo: CalendarRepository,
    library: LibraryRepository,
) : ViewModel() {
    private val key = MutableStateFlow<String?>(null)
    private val seeds = seedsFlow(library)

    val on: StateFlow<Boolean?> = combine(key, seeds, repo.state()) { k, (list, hist), st ->
        if (k == null) null
        else E.isOn(st, k, E.collectTitles(list, hist, emptyMap())[k]?.sources.orEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun bind(item: MovieItem) { key.value = E.keyOf(item.type.name, item.tmdbId) }

    /** Alterna e devolve se ficou no calendário. Busca as datas do título em seguida, sem prender a tela. */
    suspend fun toggle(item: MovieItem): Boolean {
        val k = E.keyOf(item.type.name, item.tmdbId)
        val base = repo.baseSources(k)
        val extra = CalExtra(item.title, item.posterUrl, item.backdropUrl, item.year)
        val st = repo.update { E.toggleDetail(it, k, base, extra, System.currentTimeMillis()) }
        val now = E.isOn(st, k, base)
        if (now) repo.scope.launch { runCatching { repo.loadFacts(); if (E.stale(repo.facts.value[k], System.currentTimeMillis(), CalendarRepository.today())) repo.fetch(k) } }
        return now
    }
}

/** Item do detalhe a partir de um evento. */
internal fun CalEvent.toMovieItem() = MovieItem(
    tmdbId = tmdbId, embedId = tmdbId.toString(), title = title, overview = "",
    posterUrl = posterUrl, backdropUrl = backdropUrl, year = date.take(4), rating = 0.0,
    type = if (type == com.joabtv.app.data.calendar.T_SERIES) MediaType.SERIES else MediaType.MOVIE,
)
