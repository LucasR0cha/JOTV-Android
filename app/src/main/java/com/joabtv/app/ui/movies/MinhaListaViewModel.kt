package com.joabtv.app.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.local.entity.MovieHistoryEntity
import com.joabtv.app.data.local.entity.WatchlistEntity
import com.joabtv.app.data.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import com.joabtv.app.data.local.playbackCompleted
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

/**
 * ViewModel da tela "Minha Lista" do modo Filmes & Séries.
 *
 * Expõe os dois Flows da BIBLIOTECA usados pela tela:
 *  - [watchlist]: itens salvos (B — Minha Lista)
 *  - [recentlyPlayed]: reproduções recentes (C — Continuar assistindo)
 */
@HiltViewModel
class MinhaListaViewModel @Inject constructor(
    private val library: LibraryRepository,
    private val trakt: com.joabtv.app.data.remote.TraktService,
    private val continueArt: com.joabtv.app.data.repository.ContinueArtworkRepository,
    private val prefs: com.joabtv.app.data.local.PlatformPrefs,
    private val trackers: com.joabtv.app.data.remote.MultiTrackerService,
    private val tmdb: com.joabtv.app.data.remote.TmdbApiService,
) : ViewModel() {

    private fun key(type: String, id: Int) = "$type:$id"

    /** Capas dos títulos da biblioteca do Simkl, buscadas no TMDB quando a pessoa abre um status. Só em memória. */
    private val posters = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())
    private val posterGate = kotlinx.coroutines.sync.Semaphore(6)

    /**
     * Biblioteca do Simkl do perfil com o status de cada título (o status vem primeiro no par), no formato da Minha Lista para a
     * tela reaproveitar os cartões. Vazia sem a conta do Simkl conectada.
     */
    val simklLibrary: StateFlow<List<Pair<String, WatchlistEntity>>> =
        kotlinx.coroutines.flow.combine(prefs.simklLibraryFlow, prefs.profileId, posters) { json, _, art ->
            if (trackers.savedToken(com.joabtv.app.data.remote.TrackerProvider.SIMKL).isBlank()) emptyList()
            else com.joabtv.app.data.remote.SimklLibrary.decode(json).map { e ->
                val type = if (e.series) "SERIES" else "MOVIE"
                e.status to WatchlistEntity(tmdbId = e.tmdbId, type = type, title = e.title, posterUrl = art[key(type, e.tmdbId)].orEmpty(), year = e.year)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Busca no TMDB a capa dos títulos do status que ainda não têm, seis por vez, até 150 por abertura. */
    fun loadSimklPosters(status: String) {
        val wanted = simklLibrary.value.filter { it.first == status && it.second.posterUrl.isBlank() }.map { it.second }.take(150)
        val apiKey = prefs.tmdbApiKey
        if (wanted.isEmpty() || apiKey.isBlank()) return
        viewModelScope.launch {
            coroutineScope {
                wanted.map { w -> async {
                    posterOf(w, apiKey)?.let { url -> posters.update { it + (key(w.type, w.tmdbId) to url) } }
                } }.awaitAll()
            }
        }
    }

    /** Capa do título no TMDB. Nulo quando ele não tem ou quando a rede falhou. */
    private suspend fun posterOf(w: WatchlistEntity, apiKey: String): String? = posterGate.withPermit {
        runCatching {
            if (w.type == "SERIES") tmdb.getSeriesDetail(w.tmdbId, apiKey = apiKey).posterPath else tmdb.getMovieDetail(w.tmdbId, apiKey = apiKey).posterPath
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w342$it" }
    }

    /** Títulos salvos sem capa já procurados. Cada capa gravada emite a lista de novo, e a busca não pode se repetir. */
    private val askedPosters = HashSet<String>()

    /**
     * O backup sem chaves deixa para trás a capa que não é do TMDB, porque ela pode levar a chave do serviço de pôster. Aqui ela volta
     * pelo TMDB e fica gravada, como a TV e o computador já fazem. Até 150 por abertura.
     */
    private fun refillPosters(list: List<WatchlistEntity>) {
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        list.filter { it.posterUrl.isBlank() && askedPosters.size < 150 && askedPosters.add("${it.profileId}:${key(it.type, it.tmdbId)}") }.forEach { w ->
            viewModelScope.launch { posterOf(w, apiKey)?.let { library.fillListPoster(w, it) } }
        }
    }

    val watchlist: StateFlow<List<WatchlistEntity>> =
        library.watchlist().onEach { refillPosters(it) }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val recentlyPlayed: StateFlow<List<MovieHistoryEntity>> =
        library.recentlyPlayed().map { rows -> rows.filterNot { playbackCompleted(it.positionMs, it.durationMs) } }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val watchedMovies: StateFlow<Set<Int>> = library.watchedMovies()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val recentArtwork = recentlyPlayed.mapLatest { list ->
        coroutineScope {
            list.take(20).map { h -> async {
                val type = runCatching { com.joabtv.app.domain.model.MediaType.valueOf(h.type) }
                    .getOrDefault(com.joabtv.app.domain.model.MediaType.MOVIE)
                val item = com.joabtv.app.domain.model.MovieItem(h.tmdbId, "", h.title, "", h.posterUrl, "", "", 0.0, type = type)
                com.joabtv.app.data.local.posterKey(item) to continueArt.resolve(item, h.lastEpisode)
            } }.awaitAll().toMap()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Remove um item de "Continuar assistindo". */
    fun removeFromContinue(tmdbId: Int, type: String) {
        viewModelScope.launch { library.removePlayback(tmdbId, type) }
    }

    fun completeContinue(item: MovieHistoryEntity) {
        viewModelScope.launch { library.completePlayback(item.tmdbId, item.type, item.lastEpisode) }
    }

    /** Tira um título salvo da Minha Lista (segurar no card do grid). */
    fun removeFromWatchlist(tmdbId: Int, type: String) {
        viewModelScope.launch { library.removeFromList(tmdbId, type) }
        trakt.watchlistChanged(tmdbId, type, added = false)
    }
}
