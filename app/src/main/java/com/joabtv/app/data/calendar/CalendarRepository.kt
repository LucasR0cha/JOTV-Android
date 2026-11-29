package com.joabtv.app.data.calendar

import android.content.Context
import com.joabtv.app.data.calendar.CalendarEngine as E
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.playbackCompleted
import com.joabtv.app.data.local.scopedKey
import com.joabtv.app.data.remote.TmdbApiService
import com.joabtv.app.data.remote.dto.TmdbGenreDto
import com.joabtv.app.data.remote.dto.certBR
import com.joabtv.app.data.remote.kidsBlocked
import com.joabtv.app.data.repository.LibraryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dados do calendário. O cache de fatos é do aparelho (arquivo próprio, até 150 títulos) e o estado é de cada perfil
 * (chave `calendar_v1` no arquivo de preferências, com o mesmo [scopedKey] das outras preferências de perfil).
 */
@Singleton
class CalendarRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdb: TmdbApiService,
    private val prefs: PlatformPrefs,
    private val library: LibraryRepository,
) {
    companion object {
        const val KEY_STATE = "calendar_v1"
        private const val PARALLEL = 4

        /** Hoje na data local do aparelho, em dia corrido. */
        fun today(): Long {
            val c = java.util.Calendar.getInstance()
            return E.epochDay(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
        }
    }

    /** Fora da tela (avisos ao abrir o app e no alarme). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cachePrefs = context.getSharedPreferences("jotv_calendar_cache", Context.MODE_PRIVATE)
    private val userPrefs = context.getSharedPreferences("joabtv_prefs", Context.MODE_PRIVATE)

    // ── Fatos (do aparelho) ──────────────────────────────────────────────────

    private val _facts = MutableStateFlow<Map<String, CalFacts>>(emptyMap())
    val facts: StateFlow<Map<String, CalFacts>> = _facts.asStateFlow()
    private val loadLock = Mutex()
    @Volatile private var loaded = false

    /** Lê o cache do disco uma vez. As próximas chamadas voltam na hora. */
    suspend fun loadFacts(): Map<String, CalFacts> {
        if (loaded) return _facts.value
        return loadLock.withLock {
            if (!loaded) withContext(Dispatchers.IO) {
                _facts.value = cachePrefs.all.values.mapNotNull { CalendarCodec.decodeFacts(it as? String) }.associateBy { it.key }
                loaded = true
            }
            _facts.value
        }
    }

    private fun put(f: CalFacts) {
        val before: Map<String, CalFacts>
        val after: Map<String, CalFacts>
        synchronized(_facts) {
            before = _facts.value
            after = E.trimCache(before + (f.key to f))
            _facts.value = after
        }
        val ed = cachePrefs.edit().putString(f.key, CalendarCodec.encodeFacts(f))
        (before.keys - after.keys).forEach { ed.remove(it) }
        ed.apply()
    }

    // ── Estado (por perfil) ──────────────────────────────────────────────────

    private val _state = MutableStateFlow(CalState())
    @Volatile private var statePid: String? = null

    fun readState(profileId: String): CalState = CalendarCodec.decodeState(userPrefs.getString(scopedKey(KEY_STATE, profileId), null))

    /** Estado do perfil ativo, que avisa quem observa (tela e botão do detalhe). */
    fun state(): StateFlow<CalState> {
        val pid = prefs.profileId.value
        if (statePid != pid) synchronized(_state) {
            if (statePid != pid) { _state.value = readState(pid); statePid = pid }
        }
        return _state.asStateFlow()
    }

    @Synchronized
    fun update(profileId: String = prefs.profileId.value, change: (CalState) -> CalState): CalState {
        val next = change(readState(profileId))
        userPrefs.edit().putString(scopedKey(KEY_STATE, profileId), CalendarCodec.encodeState(next)).apply()
        if (profileId == prefs.profileId.value) { statePid = profileId; _state.value = next }
        return next
    }

    fun anyNotifyOn(): Boolean = prefs.profiles.value.any { readState(it.id).notifyOn }

    // ── Quem entra ───────────────────────────────────────────────────────────

    /** Minha Lista e histórico de um perfil como sementes. */
    suspend fun seeds(profileId: String): Pair<List<CalSeed>, List<CalSeed>> {
        val list = library.watchlist(profileId).first().map { CalSeed(E.keyOf(it.type, it.tmdbId), it.title, it.posterUrl, it.year, it.addedAt) }
        val watched = prefs.watchedMovieIds(profileId)
        val hist = library.historyRows(profileId).map {
            val movie = it.type != "SERIES"
            CalSeed(
                E.keyOf(it.type, it.tmdbId), it.title, it.posterUrl, "", it.lastWatchedAt,
                finished = movie && (it.tmdbId in watched || playbackCompleted(it.positionMs, it.durationMs)),
            )
        }
        return list to hist
    }

    suspend fun titlesOf(profileId: String, st: CalState): Map<String, CalTitle> {
        val (list, hist) = seeds(profileId)
        return E.collectTitles(list, hist, st.extra)
    }

    /** Fontes de um título no perfil ativo, sem os adicionados (botão do detalhe). */
    suspend fun baseSources(key: String): Set<String> {
        val (list, hist) = seeds(prefs.profileId.value)
        return E.collectTitles(list, hist, emptyMap())[key]?.sources.orEmpty()
    }

    // ── Atualização ──────────────────────────────────────────────────────────

    /** Busca os fatos de um título e grava. Falha de rede sobe como exceção. */
    suspend fun fetch(key: String, today: Long = today()) {
        val id = E.idOf(key)
        val api = prefs.tmdbApiKey
        val now = System.currentTimeMillis()
        val f = if (E.typeOf(key) == T_SERIES) {
            val d = tmdb.getSeriesDetail(id, append = "content_ratings", apiKey = api)
            val season = E.seasonToFetch(d, today)?.let { s ->
                try { tmdb.getSeason(id, s, apiKey = api) } catch (c: CancellationException) { throw c } catch (e: Exception) { null }
            }
            val genres: List<TmdbGenreDto>? = d.genres
            E.seriesFacts(d, season, now, kidsBlocked(genres.orEmpty().map { it.id }, d.contentRatings.certBR(), d.adult))
        } else {
            val d = tmdb.getMovieDetail(id, append = "release_dates", apiKey = api)
            val genres: List<TmdbGenreDto>? = d.genres
            E.movieFacts(d, now, kidsBlocked(genres.orEmpty().map { it.id }, d.releaseDates.certBR(), d.adult))
        }
        put(f)
    }

    /**
     * Atualiza [keys] com no máximo 4 pedidos ao mesmo tempo. Devolve true quando nada passou por falta de rede
     * (todos os pedidos falharam por conexão). Quem chama de uma tela cancela ao sair.
     */
    suspend fun refresh(keys: List<String>, today: Long = today()): Boolean {
        if (keys.isEmpty()) return false
        loadFacts()
        val ok = AtomicInteger()
        val offline = AtomicInteger()
        val sem = Semaphore(PARALLEL)
        withContext(Dispatchers.IO) {
            coroutineScope {
                keys.map { k ->
                    async {
                        sem.withPermit {
                            try { fetch(k, today); ok.incrementAndGet() }
                            catch (c: CancellationException) { throw c }
                            catch (e: java.io.IOException) { offline.incrementAndGet() }
                            catch (e: Exception) { }
                        }
                    }
                }.awaitAll()
            }
        }
        return ok.get() == 0 && offline.get() > 0
    }

    // ── Avisos ───────────────────────────────────────────────────────────────

    /**
     * Confere os perfis com o sino ligado. Atualiza o que venceu, calcula os avisos e chama [post] para cada um.
     * Só marca como avisado o que [post] conseguiu mostrar.
     */
    suspend fun runAlerts(post: (CalAlert) -> Boolean) {
        val profiles = prefs.profiles.value.map { it to readState(it.id) }.filter { it.second.notifyOn }
        if (profiles.isEmpty()) return
        val today = today()
        val facts = loadFacts()
        val all = profiles.associate { (p, st) -> p.id to titlesOf(p.id, st) }
        val now = System.currentTimeMillis()
        val keys = E.fetchPlan(all.values.flatMap { it.values }.distinctBy { it.key }, facts, now, today, today - 1..today)
        refresh(keys, today)
        for ((p, st) in profiles) {
            val due = E.dueAlerts(_facts.value, all.getValue(p.id), st, today, kids = p.kids)
            val shown = due.filter(post).flatMap { it.eventKeys }
            if (shown.isNotEmpty()) update(p.id) { E.markSent(it, shown, System.currentTimeMillis()) }
        }
    }
}
