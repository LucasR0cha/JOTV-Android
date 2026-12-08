package com.joabtv.app.ui.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.remote.TmdbApiService
import com.joabtv.app.data.remote.dto.TmdbGenreDto
import com.joabtv.app.data.remote.dto.bestLogoUrl
import com.joabtv.app.data.remote.dto.bestTrailer
import com.joabtv.app.data.remote.dto.certBR
import com.joabtv.app.data.remote.dto.trailerKeys
import com.joabtv.app.data.remote.dto.TmdbEpisodeDto
import com.joabtv.app.data.remote.dto.TmdbNextEpisodeDto
import com.joabtv.app.data.remote.dto.toMovieItem
import com.joabtv.app.data.remote.dto.toSeriesItem
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MoviesHomeViewModel @Inject constructor(
    private val tmdb: TmdbApiService,
    private val prefs: PlatformPrefs,
    private val library: com.joabtv.app.data.repository.LibraryRepository,
    private val youtubeTrailer: com.joabtv.app.data.remote.YoutubeTrailer,
    private val stremio: com.joabtv.app.data.remote.StremioAddonService,
    trakt: com.joabtv.app.data.remote.TraktService,
    private val addonMetas: com.joabtv.app.data.remote.AddonMetaResolver,
    collections: com.joabtv.app.data.collections.CollectionsRepository,
    private val posterInfo: com.joabtv.app.data.local.PosterInfo,
    private val continueArt: com.joabtv.app.data.repository.ContinueArtworkRepository,
    trackerSync: com.joabtv.app.data.remote.TrackerSyncService,
    private val nuvioLook: com.joabtv.app.data.accounts.NuvioLookSync,
) : ViewModel() {
    /** A Início apareceu. Com o Manter igual à Nuvio ligado, o sync confere a conta sozinho. */
    fun nuvioHomeShown() = nuvioLook.homeShown()
    /** "Início atualizada pela Nuvio", quando o sync automático aplicou alguma coisa. */
    val nuvioNotices = nuvioLook.notices

    /** Coleções do perfil, para as fileiras de pastas da Início. */
    val collectionsFlow: StateFlow<List<com.joabtv.app.data.collections.MediaCollection>> = collections.flow

    init {
        // Abrir a Início (e trocar de perfil, que reabre o app) sincroniza com o Trakt.
        // ponytail: sem o intervalo de 30 min do webOS, a sincronia roda a cada abertura da Início.
        trakt.syncInBackground()
        trackerSync.syncInBackground()
    }


    /** Stream do trailer (YouTube extraído) p/ tocar no ExoPlayer. null se falhar. */
    suspend fun trailerStream(key: String): com.joabtv.app.data.remote.YoutubeTrailer.TrailerStream? =
        if (key.isBlank()) null else youtubeTrailer.stream(key)

    enum class CatalogType { MOVIE, SERIES }

    /** De onde o "Ver Tudo" busca os itens. */
    enum class CatalogEndpoint { DISCOVER, TRENDING, NOW_PLAYING }

    /**
     * Descreve COMPLETAMENTE uma fileira/catálogo — fonte única de verdade do "Ver Tudo".
     * A fileira passa este objeto inteiro; o grid pagina exatamente o mesmo conteúdo.
     */
    data class CatalogQuery(
        val title: String,
        val type: CatalogType,
        val endpoint: CatalogEndpoint = CatalogEndpoint.DISCOVER,
        val genreId: Int? = null,
        val sort: String = SORT_POPULAR,
        val year: Int? = null,
        /** Gêneros combinados ("16,12" ou "16|10751"). Usado pelas fileiras do perfil infantil. */
        val genres: String? = null,
    )

    companion object {
        const val SORT_POPULAR = "popularity.desc"
        const val SORT_TOP_RATED = "vote_average.desc"
        const val SORT_RELEASE_MOVIE = "primary_release_date.desc"
        const val SORT_RELEASE_TV = "first_air_date.desc"
        // mínimo de votos para "Melhor nota" não trazer obscuridades com 1 voto 10/10
        private const val TOP_RATED_MIN_VOTES = 200

        /** Junta a página nova na fileira. Filme e série de mesmo número no TMDB são cartões diferentes (fileira do tipo all). */
        fun mergeRowItems(old: List<MovieItem>, page: List<MovieItem>): List<MovieItem> =
            (old + page).distinctBy { "${it.type}:${it.tmdbId}" }
    }

    data class UiState(
        val trendingMovies: List<MovieItem> = emptyList(),
        val trendingTv: List<MovieItem> = emptyList(),
        // Logo-art (título estilizado) dos itens do hero: tmdbId -> url. Vazio = usa texto.
        val heroLogos: Map<Int, String> = emptyMap(),
        // Backdrop real do hero p/ itens sem backdrop (ex: "Continuar assistindo"): tmdbId -> url.
        val heroBackdrops: Map<Int, String> = emptyMap(),
        // Classificação indicativa do hero (catálogo não traz): tmdbId -> "L"/"10".../"18".
        val heroCerts: Map<Int, String> = emptyMap(),
        val movieGenres: List<TmdbGenreDto> = emptyList(),
        val tvGenres: List<TmdbGenreDto> = emptyList(),
        val selectedTab: Int = 0,
        val isLoading: Boolean = true,
        val error: String? = null,
        val hasTmdbKey: Boolean = false,
        // ── Catálogo paginado (scroll infinito) ──
        val catalogType: CatalogType = CatalogType.MOVIE,
        val selectedGenreId: Int? = null,        // null = Todos
        val sortBy: String = SORT_POPULAR,
        val catalogItems: List<MovieItem> = emptyList(),
        val catalogPage: Int = 1,
        val catalogTotalPages: Int = 1,
        val isLoadingCatalog: Boolean = false,
        val isLoadingMore: Boolean = false,
        // ── Grid "Ver Tudo" do celular (estado próprio, independente do catálogo da TV) ──
        val gridQuery: CatalogQuery? = null,
        val gridItems: List<MovieItem> = emptyList(),
        val gridPage: Int = 1,
        val gridTotalPages: Int = 1,
        val gridLoading: Boolean = false,
        val gridLoadingMore: Boolean = false,
        // ── Continuar assistindo (home TV/Cinema) ──
        val continueWatching: List<MovieItem> = emptyList(),
        val continueProgress: Map<Int, Float> = emptyMap(),  // tmdbId -> fração assistida
        val continueRemaining: Map<Int, Int> = emptyMap(),   // tmdbId -> minutos restantes
        val continueEpisode: Map<Int, String> = emptyMap(),  // tmdbId -> selo do episódio ("T2 E5")
        val continueArtwork: Map<String, com.joabtv.app.data.repository.ContinueArtwork> = emptyMap(),
        // ── Fileiras fixas da home estilo Netflix ──
        val nowPlaying: List<MovieItem> = emptyList(),     // Filmes nos cinemas
        val releases2026: List<MovieItem> = emptyList(),   // Lançamentos 2026
        // ── Seções estilo Netflix (carregam mais conforme rola) ──
        val homeSections: List<HomeSection> = emptyList(),
        val isLoadingSections: Boolean = false,
        // ── Últimos Trailers ──
        val trailerTab: TrailerTab = TrailerTab.POPULAR,
        val latestTrailers: List<TrailerCard> = emptyList(),
        val trailersLoading: Boolean = false,
        // ── Recomendações montadas a partir do histórico ──
        val recommended: List<MovieItem> = emptyList(),
        /** Título que puxou a recomendação, pro cabeçalho da fileira. "" = esconde a fileira. */
        val recommendedBecause: String = "",
        // ── Fileiras de catálogo de addon, marcadas em Addons > Na Início ──
        val addonRows: List<AddonRow> = emptyList(),
        // ── Novos episódios das séries do histórico e da Minha Lista ──
        val newEpisodes: List<NewEpisode> = emptyList(),
        /** Trailer mudo no destaque, conforme a preferência do perfil. */
        val heroTrailer: Boolean = true,
        /** Fileiras que aparecem, na ordem do perfil (Personalizar Início). Já sem as desligadas. */
        val layout: List<com.joabtv.app.data.local.HomeRowPref> = emptyList(),
        /** Catálogo JOTV ligado (fileiras do TMDB). */
        val catalogOn: Boolean = true,
        /** Chave da fileira que alimenta o destaque. Vazio = automático. */
        val heroSource: String = "",
        val releasesYear: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR),
    )

    /** Fileira de um catálogo de addon. [skip] é quanto já foi lido do catálogo. */
    data class AddonRow(
        val ref: com.joabtv.app.data.local.HomeCatalogRef,
        val items: List<MovieItem> = emptyList(),
        val skip: Int = 0,
        val more: Boolean = true,
        val loading: Boolean = true,
        /** Nome na Início (o que a pessoa escolheu ou o do catálogo). */
        val title: String = ref.name,
        /** Ids que o addon já mandou e páginas seguidas sem título aproveitável (ver CatalogPaging). */
        val seen: Set<String> = emptySet(),
        val empty: Int = 0,
    )

    // ── Últimos Trailers ──────────────────────────────────────────────────────
    /** Abas da fileira de trailers (mesma divisão do site do TMDB). */
    enum class TrailerTab(val label: String) {
        POPULAR("Popular"), STREAMING("Streaming"), ON_TV("Na TV"),
        RENT("Para Alugar"), THEATERS("Nos Cinemas"),
    }

    /** Um card da fileira de trailers. [videoName] é o nome do vídeo no TMDB. */
    data class TrailerCard(
        val tmdbId: Int,
        val type: MediaType,
        val title: String,
        val videoKey: String,
        val videoName: String,
        val backdropUrl: String,
        val posterUrl: String,
    )

    /** Uma fileira do catálogo. [query] descreve exatamente o que a fileira mostra (usado no "Ver Tudo"). */
    data class HomeSection(
        val id: String,
        val title: String,
        val items: List<MovieItem>,
        val query: CatalogQuery,
    )
    private data class SectionSpec(val id: String, val query: CatalogQuery)
    private var sectionSpecs: List<SectionSpec> = emptyList()
    private var nextSpecIndex: Int = 0
    private val SECTIONS_PER_BATCH = 4

    // Cache por aba: trocar de aba de novo não refaz as ~15 chamadas de vídeo.
    private val trailerCache = mutableMapOf<TrailerTab, List<TrailerCard>>()

    private val _uiState = MutableStateFlow(UiState())

    /** Perfil infantil. Fixo durante a vida da tela, a troca de perfil reabre o app. */
    private val kids = prefs.isKids

    // ── Trailer mudo do destaque ─────────────────────────────────────────────
    private val heroTrailerCache = HashMap<String, com.joabtv.app.data.remote.YoutubeTrailer.TrailerStream?>()

    /** Stream do trailer de um título do destaque (os 2 melhores do TMDB). null quando não há. */
    suspend fun heroTrailerStream(item: MovieItem, background: Boolean = false): com.joabtv.app.data.remote.YoutubeTrailer.TrailerStream? {
        // O trailer mudo do fundo (background) é uma versão leve, 720p em H.264. O botão Trailer segue pela banda medida.
        val k = "${item.type}:${item.tmdbId}:${if (background) "fundo" else "cheio"}"
        if (heroTrailerCache.containsKey(k)) return heroTrailerCache[k]
        val apiKey = prefs.tmdbApiKey
        val keys = runCatching {
            if (item.type == MediaType.SERIES) tmdb.getTvVideos(item.tmdbId, apiKey = apiKey) else tmdb.getMovieVideos(item.tmdbId, apiKey = apiKey)
        }.getOrNull().trailerKeys().take(2)
        val st = keys.firstNotNullOfOrNull { runCatching { youtubeTrailer.stream(it, background) }.getOrNull() }
        heroTrailerCache[k] = st
        return st
    }

    // ── Novos episódios ──────────────────────────────────────────────────────
    private var lastNewEpKey = ""

    /** Busca o detalhe de cada série (até 15) e monta a fileira "Novos episódios". */
    private fun buildNewEpisodes(series: List<Triple<Int, String, String>>) {
        val key = series.joinToString(",") { it.first.toString() }
        if (key == lastNewEpKey) return
        lastNewEpKey = key
        val apiKey = prefs.tmdbApiKey
        if (series.isEmpty() || apiKey.isBlank()) { _uiState.update { it.copy(newEpisodes = emptyList()) }; return }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val out = series.map { (id, title, poster) ->
                async {
                    val d = runCatching { tmdb.getSeriesDetail(id, append = "", apiKey = apiKey) }.getOrNull() ?: return@async null
                    val last = d.lastEpisodeToAir
                    val seen = last != null && library.isEpisodeWatched(id, last.season, last.episode)
                    val item = MovieItem(
                        tmdbId = id, embedId = id.toString(), title = title.ifBlank { d.name }, overview = d.overview.orEmpty(),
                        posterUrl = poster.ifBlank { d.posterPath?.let { "https://image.tmdb.org/t/p/w500$it" }.orEmpty() },
                        backdropUrl = d.backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" }.orEmpty(),
                        year = "", rating = d.voteAverage, type = MediaType.SERIES,
                    )
                    newEpisodeOf(item, last, d.nextEpisodeToAir, seen, now)
                }
            }.awaitAll().filterNotNull()
            _uiState.update { it.copy(newEpisodes = sortNewEpisodes(out)) }
        }
    }
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** Assinatura do histórico já processado — evita refazer a busca a cada tick do Flow. */
    private var lastRecKey: String = ""

    /**
     * Recomendações a partir do que o usuário JÁ ASSISTIU.
     *
     * Pega os títulos mais recentes do histórico e junta as recomendações do TMDB de cada um.
     * O que aparece em MAIS de uma origem sobe (gostou de dois filmes que apontam pro mesmo
     * título = sinal forte), e tudo que ele já viu sai da lista.
     */
    private fun buildRecommendations(history: List<com.joabtv.app.data.local.entity.MovieHistoryEntity>) {
        lastHistory = history
        // Recomendação é do catálogo JOTV (TMDB). Desligado, nem chama a rede.
        if (!prefs.catalogOn) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank() || history.isEmpty()) {
            if (history.isEmpty()) _uiState.update { it.copy(recommended = emptyList(), recommendedBecause = "") }
            return
        }
        // Base: os 5 mais recentes. Chave evita refazer quando só o progresso mudou.
        val seeds = history.take(5)
        val key = seeds.joinToString(",") { "${it.tmdbId}:${it.type}" }
        if (key == lastRecKey) return
        lastRecKey = key

        viewModelScope.launch {
            val watched = history.mapTo(HashSet()) { it.tmdbId }
            val lists = seeds.map { h ->
                async {
                    val isSeries = h.type == MediaType.SERIES.name
                    runCatching {
                        if (isSeries) tmdb.getTvRecommendations(h.tmdbId, apiKey = apiKey).results
                        else tmdb.getMovieRecommendations(h.tmdbId, apiKey = apiKey).results
                    }.getOrDefault(emptyList())
                }
            }.awaitAll()

            // Conta em quantas origens cada título apareceu.
            val hits = HashMap<Int, Int>()
            val byId = LinkedHashMap<Int, MovieItem>()
            lists.forEach { list ->
                list.asSequence()
                    .filterNot { it.adult }
                    .filter { !it.posterPath.isNullOrBlank() }
                    .map { it.toMovieItem() }
                    .filter { it.tmdbId !in watched && it.title.isNotBlank() }
                    .forEach { item ->
                        hits[item.tmdbId] = (hits[item.tmdbId] ?: 0) + 1
                        byId.putIfAbsent(item.tmdbId, item)
                    }
            }
            val ranked = byId.values
                .sortedWith(compareByDescending<MovieItem> { hits[it.tmdbId] ?: 0 }.thenByDescending { it.rating })
                .take(20)

            _uiState.update {
                it.copy(
                    recommended = ranked,
                    recommendedBecause = if (ranked.isEmpty()) "" else seeds.first().title,
                )
            }
        }
    }

    /**
     * Resolve um item do histórico p/ o "Continuar assistindo": filme 90%+ assistido sai da
     * lista (retorna null). Série 90%+ no episódio atual troca pelo PRÓXIMO episódio (mesma
     * temporada, ou E1 da seguinte), mas só se ele já saiu ([nextUpEpisode]). Sem próximo lançado,
     * sai. A linha continua salva, então a série volta sozinha quando sai episódio ou temporada
     * nova. Erro de rede mantém o item como está, p/ não sumir da lista por uma falha passageira do TMDB.
     */
    private suspend fun resolveHistoryItem(h: com.joabtv.app.data.local.entity.MovieHistoryEntity, now: Long, watched: Set<String>):
        com.joabtv.app.data.local.entity.MovieHistoryEntity? {
        val finished = (h.durationMs > 0 && h.positionMs >= h.durationMs * 0.9) || h.lastEpisode in watched
        if (!finished) return h
        if (h.type != MediaType.SERIES.name) return null
        val m = Regex("T(\\d+):E(\\d+)").find(h.lastEpisode) ?: return null
        val season = m.groupValues[1].toIntOrNull() ?: return null
        val episode = m.groupValues[2].toIntOrNull() ?: return null
        if (season <= 0 || episode <= 0) return null
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return null
        val thisSeason = runCatching { tmdb.getSeason(h.tmdbId, season, apiKey = apiKey).episodes }.getOrNull() ?: return null
        // A temporada seguinte só é buscada no fim desta. 404 é "não existe", outro erro mantém o item.
        val nextSeason: List<TmdbEpisodeDto> = if (thisSeason.any { it.episodeNumber > episode && "T$season:E${it.episodeNumber}" !in watched }) emptyList() else {
            val r = runCatching { tmdb.getSeason(h.tmdbId, season + 1, apiKey = apiKey).episodes }
            r.getOrNull() ?: emptyList()
        }
        var next = nextUpEpisode(season, episode, thisSeason, nextSeason, now, watched)
        var n = season + 1
        var eps = nextSeason
        while (next == null && eps.isNotEmpty() && eps.all { "T$n:E${it.episodeNumber}" in watched } && n < 200) {
            n++
            eps = runCatching { tmdb.getSeason(h.tmdbId, n, apiKey = apiKey).episodes }.getOrNull().orEmpty()
            next = eps.sortedBy { it.episodeNumber }.firstOrNull { "T$n:E${it.episodeNumber}" !in watched && episodeReleased(it.airDate, now) }?.let { "T$n:E${it.episodeNumber}" }
        }
        if (next == null) return null
        return h.copy(lastEpisode = next, positionMs = 0, durationMs = 0)
    }

    /** Troca a aba de trailers (usa cache quando já carregou). */
    fun selectTrailerTab(tab: TrailerTab) {
        val cached = trailerCache[tab]
        if (cached != null) {
            _uiState.update { it.copy(trailerTab = tab, latestTrailers = cached, trailersLoading = false) }
            return
        }
        _uiState.update { it.copy(trailerTab = tab, latestTrailers = emptyList(), trailersLoading = true) }
        viewModelScope.launch {
            val cards = runCatching { fetchTrailers(tab) }.getOrDefault(emptyList())
            trailerCache[tab] = cards
            _uiState.update {
                if (it.trailerTab != tab) it // usuário já trocou de aba, descarta
                else it.copy(latestTrailers = cards, trailersLoading = false)
            }
        }
    }

    /**
     * Monta a fileira de trailers. O TMDB não tem endpoint de "últimos trailers", então pega a
     * lista da aba e busca /videos de cada título EM PARALELO, ficando só com quem tem trailer.
     */
    private suspend fun fetchTrailers(tab: TrailerTab): List<TrailerCard> = coroutineScope {
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return@coroutineScope emptyList()
        val isSeries = tab == TrailerTab.ON_TV
        val raw = runCatching {
            when (tab) {
                TrailerTab.POPULAR   -> tmdb.getTrendingMovies(apiKey = apiKey).results
                TrailerTab.STREAMING -> tmdb.discoverMovies(monetization = "flatrate", apiKey = apiKey).results
                TrailerTab.ON_TV     -> tmdb.getOnTheAir(apiKey = apiKey).results
                TrailerTab.RENT      -> tmdb.discoverMovies(monetization = "rent", apiKey = apiKey).results
                TrailerTab.THEATERS  -> tmdb.getNowPlaying(apiKey = apiKey).results
            }
        }.getOrDefault(emptyList())
        raw.asSequence()
            .filterNot { it.adult }
            .filter { !it.backdropPath.isNullOrBlank() }
            .take(14)
            .toList()
            .map { dto ->
                async {
                    val vids = runCatching {
                        if (isSeries) tmdb.getTvVideos(dto.id, apiKey = apiKey)
                        else tmdb.getMovieVideos(dto.id, apiKey = apiKey)
                    }.getOrNull()
                    val v = vids.bestTrailer() ?: return@async null
                    val item = dto.toMovieItem()
                    TrailerCard(
                        tmdbId = dto.id,
                        type = if (isSeries) MediaType.SERIES else MediaType.MOVIE,
                        title = item.title,
                        videoKey = v.key,
                        videoName = v.name,
                        backdropUrl = "https://image.tmdb.org/t/p/w780${dto.backdropPath}",
                        posterUrl = item.posterUrl,
                    )
                }
            }
            .awaitAll()
            .filterNotNull()
    }

    // ── Catálogos de addon na Início ──────────────────────────────────────────
    private val addonRowsInFlight = HashSet<String>()

    /** Lê a próxima página da fileira. Chamado ao montar e quando o fim da fileira aparece. */
    fun loadAddonRow(key: String) {
        val row = _uiState.value.addonRows.firstOrNull { it.ref.key == key } ?: return
        if (!row.more || !addonRowsInFlight.add(key)) return
        viewModelScope.launch {
            // Filtro obrigatório com valor certo (o genre=Top de um catálogo) vem do cache do manifest. O None não vai.
            val extra = prefs.addonMetaFlow.value[row.ref.base]?.catalogs
                ?.firstOrNull { it.type == row.ref.type && it.id == row.ref.id }?.extra.orEmpty()
            val metas = stremio.catalogMetas(row.ref.base, row.ref.type, row.ref.id, row.skip, extra = extra)
            val page = com.joabtv.app.data.remote.CatalogPaging.take(metas.orEmpty())
            val items = resolveAddonMetas(page, row.ref.type)
            // Segue enquanto o addon mandar título novo, de qualquer tamanho de página. Falha de rede não anda.
            val next = com.joabtv.app.data.remote.CatalogPaging.advance(
                com.joabtv.app.data.remote.CatalogPaging.Cursor(row.skip, row.seen, row.empty, row.more), metas, page, items.size,
            )
            addonRowsInFlight.remove(key)
            _uiState.update { st ->
                st.copy(addonRows = st.addonRows.map { r ->
                    if (r.ref.key != key) r
                    else r.copy(
                        items = mergeRowItems(r.items, items),
                        skip = next.skip,
                        more = next.more,
                        seen = next.seen,
                        empty = next.empty,
                        loading = false,
                    )
                })
            }
        }
    }

    private suspend fun resolveAddonMetas(metas: List<com.joabtv.app.data.remote.AddonMeta>, catalogType: String): List<MovieItem> =
        addonMetas.resolve(metas, catalogType)

    /** Último histórico visto, para refazer a recomendação quando o catálogo JOTV volta. */
    private var lastHistory: List<com.joabtv.app.data.local.entity.MovieHistoryEntity> = emptyList()

    private data class HomeInputs(
        val layout: List<com.joabtv.app.data.local.HomeRowPref>,
        val catalogOn: Boolean,
        val addons: List<com.joabtv.app.data.local.AddonEntry>,
        val hero: String,
    )
    private var lastCatalogOn: Boolean? = null

    /** Aplica o layout do perfil. Fileira nova de addon começa a carregar, catálogo JOTV liga e desliga. */
    private fun applyLayout(i: HomeInputs) {
        val addonOn = i.addons.associate { com.joabtv.app.data.remote.AddonLinks.baseOf(it.url) to it.enabled }
        val visible = i.layout.filter { r ->
            val sys = r.system
            r.enabled && when {
                sys != null -> !sys.catalog || i.catalogOn
                // Perfil infantil não mostra catálogo de addon nem coleção (não dá pra filtrar por idade).
                r.collectionId != null -> !kids
                else -> !kids && addonOn[r.ref?.base] == true
            }
        }
        val refs = visible.mapNotNull { r -> r.ref?.let { it to r.displayTitle } }
        val old = _uiState.value.addonRows.associateBy { it.ref.key }
        _uiState.update { st ->
            st.copy(
                layout = visible, catalogOn = i.catalogOn, heroSource = i.hero,
                addonRows = refs.map { (ref, title) -> old[ref.key]?.copy(title = title) ?: AddonRow(ref, title = title) },
            )
        }
        refs.filter { old[it.first.key] == null }.forEach { loadAddonRow(it.first.key) }
        val prev = lastCatalogOn
        lastCatalogOn = i.catalogOn
        if (prev == null || prev == i.catalogOn) return
        if (i.catalogOn) {
            load()
            selectTrailerTab(_uiState.value.trailerTab)
            lastRecKey = ""
            buildRecommendations(lastHistory)
        } else {
            _uiState.update {
                it.copy(
                    trendingMovies = emptyList(), trendingTv = emptyList(), nowPlaying = emptyList(),
                    releases2026 = emptyList(), homeSections = emptyList(), latestTrailers = emptyList(),
                    recommended = emptyList(), recommendedBecause = "", heroLogos = emptyMap(),
                )
            }
        }
    }

    init {
        // A Início segue o Personalizar Início e o liga e desliga dos addons, sem reabrir o app.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                prefs.homeLayoutFlow, prefs.catalogOnFlow, prefs.addons, prefs.heroSourceFlow,
            ) { layout, catalogOn, addons, hero -> HomeInputs(layout, catalogOn, addons, hero) }
                .collect { applyLayout(it) }
        }
        // Ligar ou desligar o trailer em Configurações ou em Personalizar Início vale na hora.
        viewModelScope.launch { prefs.heroTrailerFlow.collect { on -> _uiState.update { it.copy(heroTrailer = on) } } }
        load()
        if (prefs.catalogOn) selectTrailerTab(TrailerTab.POPULAR)
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(library.recentlyPlayed(), library.watchlist()) { h, w ->
                (h.filter { it.type == MediaType.SERIES.name }.map { Triple(it.tmdbId, it.title, it.posterUrl) } +
                    w.filter { it.type == MediaType.SERIES.name }.map { Triple(it.tmdbId, it.title, it.posterUrl) })
                    .distinctBy { it.first }.take(15)
            }.collect { buildNewEpisodes(it) }
        }
        // Continuar assistindo: observa o histórico (reproduções recentes) e mapeia p/ MovieItem.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(library.recentlyPlayed(), library.allWatchedEpisodesFlow()) { history, watched -> history to watched }.collectLatest { (list, watchedRows) ->
                // Terminado (90%+) some da lista; série nesse ponto mostra o PRÓXIMO episódio em
                // vez do já visto, só quando ele já saiu (posição >= 90% da duração, próximo = +1 na
                // temporada ou E1 da seguinte). Em paralelo, porque cada série terminada consulta o TMDB.
                // Recomendações abaixo seguem usando o histórico cru (`list`).
                val now = System.currentTimeMillis()
                fun publish(continueList: List<com.joabtv.app.data.local.entity.MovieHistoryEntity>) {
                    val items = continueList.map { h ->
                        MovieItem(
                            tmdbId = h.tmdbId,
                            embedId = h.tmdbId.toString(),
                            title = h.title,
                            overview = "",
                            posterUrl = h.posterUrl,
                            backdropUrl = "",
                            year = "",
                            rating = 0.0,
                            type = runCatching { MediaType.valueOf(h.type) }.getOrDefault(MediaType.MOVIE),
                        )
                    }
                    // Progresso + tempo restante (min) por tmdbId — p/ o "Continuar assistindo".
                    val progress = continueList.filter { it.durationMs > 0 }
                        .associate { it.tmdbId to (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
                    val remaining = continueList.filter { it.durationMs > 0 && it.durationMs > it.positionMs }
                        .associate { it.tmdbId to (((it.durationMs - it.positionMs) / 60000L).toInt()) }
                    // Selo do episódio ("T2:E5" -> "T2 E5"), igual ao que a Minha Lista da TV já mostra.
                    val episode = continueList.filter { it.lastEpisode.isNotBlank() }
                        .associate { it.tmdbId to it.lastEpisode.replace(":", " ") }
                    val posterKeys = items.mapTo(HashSet()) { com.joabtv.app.data.local.posterKey(it) }
                    _uiState.update {
                        it.copy(
                            continueWatching = items, continueProgress = progress,
                            continueRemaining = remaining, continueEpisode = episode,
                            continueArtwork = it.continueArtwork.filterKeys { it in posterKeys },
                        )
                    }
                }
                val slots = arrayOfNulls<com.joabtv.app.data.local.entity.MovieHistoryEntity>(list.size)
                val watchedBySeries = watchedRows.groupBy { it.seriesTmdbId }.mapValues { (_, rows) -> rows.map { "T${it.season}:E${it.episode}" }.toSet() }
                list.forEachIndexed { i, h ->
                    val done = (h.durationMs > 0 && h.positionMs >= h.durationMs * 0.9) || h.lastEpisode in watchedBySeries[h.tmdbId].orEmpty()
                    if (!done) slots[i] = h
                }
                publish(slots.filterNotNull())
                resolveHomeBatches(list.withIndex().toList(), resolve = { (index, entry) ->
                    val resolved = resolveHistoryItem(entry, now, watchedBySeries[entry.tmdbId].orEmpty())
                    if (slots[index] == resolved) null else index to resolved
                }) { updates ->
                    updates.forEach { (index, entry) -> slots[index] = entry }
                    publish(slots.filterNotNull())
                }
                val continueList = slots.filterNotNull()
                val items = _uiState.value.continueWatching.associateBy { it.tmdbId to it.type.name }
                // Toda vez que o histórico muda, a recomendação é refeita. É isso que faz a
                // lista acompanhar o que a pessoa anda assistindo.
                buildRecommendations(list)
                resolveHomeBatches(continueList.take(20), resolve = { entry ->
                    items[entry.tmdbId to entry.type]?.let { item ->
                        com.joabtv.app.data.local.posterKey(item) to continueArt.resolve(item, entry.lastEpisode)
                    }
                }) { updates ->
                    val artwork = updates.toMap()
                    _uiState.update { current -> current.copy(
                        continueArtwork = current.continueArtwork + artwork,
                        continueWatching = current.continueWatching.map { item ->
                            val art = artwork[com.joabtv.app.data.local.posterKey(item)] ?: return@map item
                            item.copy(
                                title = item.title.ifBlank { art.title }, posterUrl = item.posterUrl.ifBlank { art.posterUrl },
                                backdropUrl = item.backdropUrl.ifBlank { art.imageUrl },
                            )
                        },
                    ) }
                }
            }
        }
    }

    fun selectTab(tab: Int) { _uiState.update { it.copy(selectedTab = tab) } }

    /** Busca a logo-art de um item sob demanda (hero da TV) e cacheia em heroLogos. */
    fun ensureHeroLogo(tmdbId: Int, isSeries: Boolean) {
        if (_uiState.value.heroLogos.containsKey(tmdbId)) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        // marca como "em busca" (evita refetch em foco rápido)
        _uiState.update { it.copy(heroLogos = it.heroLogos + (tmdbId to "")) }
        viewModelScope.launch {
            val url = runCatching {
                if (isSeries) tmdb.getSeriesImages(tmdbId, apiKey = apiKey).bestLogoUrl()
                else tmdb.getMovieImages(tmdbId, apiKey = apiKey).bestLogoUrl()
            }.getOrNull().orEmpty()
            if (url.isNotBlank()) _uiState.update { it.copy(heroLogos = it.heroLogos + (tmdbId to url)) }
        }
    }

    /** Backdrop real p/ hero de itens sem backdrop (ex: Continuar assistindo). Cacheia em heroBackdrops. */
    fun ensureHeroBackdrop(tmdbId: Int, isSeries: Boolean) {
        if (_uiState.value.heroBackdrops.containsKey(tmdbId)) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        _uiState.update { it.copy(heroBackdrops = it.heroBackdrops + (tmdbId to "")) }
        viewModelScope.launch {
            val base = "https://image.tmdb.org/t/p/w1280"
            val url = runCatching {
                if (isSeries) tmdb.getSeriesDetail(tmdbId, apiKey = apiKey).backdropPath?.let { "$base$it" }
                else tmdb.getMovieDetail(tmdbId, apiKey = apiKey).backdropPath?.let { "$base$it" }
            }.getOrNull().orEmpty()
            if (url.isNotBlank()) _uiState.update { it.copy(heroBackdrops = it.heroBackdrops + (tmdbId to url)) }
        }
    }

    /** Classificação indicativa do hero (catálogo não traz) — busca no detalhe e cacheia. */
    fun ensureHeroCert(tmdbId: Int, isSeries: Boolean) {
        if (_uiState.value.heroCerts.containsKey(tmdbId)) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        _uiState.update { it.copy(heroCerts = it.heroCerts + (tmdbId to "")) }
        viewModelScope.launch {
            val cert = runCatching {
                if (isSeries) tmdb.getSeriesDetail(tmdbId, apiKey = apiKey).contentRatings.certBR()
                else tmdb.getMovieDetail(tmdbId, apiKey = apiKey).releaseDates.certBR()
            }.getOrNull().orEmpty()
            if (cert.isNotBlank()) _uiState.update { it.copy(heroCerts = it.heroCerts + (tmdbId to cert)) }
        }
    }

    // ── Catálogo: controles ────────────────────────────────────────────────
    fun setCatalogType(type: CatalogType) {
        if (_uiState.value.catalogType == type) return
        // ao trocar de tipo, reseta gênero e ajusta sort de lançamento conforme tipo
        val current = _uiState.value
        val newSort = when (current.sortBy) {
            SORT_RELEASE_MOVIE, SORT_RELEASE_TV ->
                if (type == CatalogType.MOVIE) SORT_RELEASE_MOVIE else SORT_RELEASE_TV
            else -> current.sortBy
        }
        _uiState.update { it.copy(catalogType = type, selectedGenreId = null, sortBy = newSort) }
        reloadCatalog()
    }

    fun selectGenre(genreId: Int?) {
        if (_uiState.value.selectedGenreId == genreId) return
        _uiState.update { it.copy(selectedGenreId = genreId) }
        reloadCatalog()
    }

    fun setSort(sort: String) {
        if (_uiState.value.sortBy == sort) return
        _uiState.update { it.copy(sortBy = sort) }
        reloadCatalog()
    }

    /** Recarrega o catálogo do zero (page = 1) com os filtros atuais. */
    fun reloadCatalog() {
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) {
            _uiState.update {
                it.copy(catalogItems = emptyList(), catalogPage = 1, catalogTotalPages = 1, isLoadingCatalog = false)
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingCatalog = true, catalogItems = emptyList(), catalogPage = 1) }
            val s = _uiState.value
            val resp = fetchCatalogPage(apiKey, s.catalogType, s.selectedGenreId, s.sortBy, page = 1)
            _uiState.update {
                if (resp == null) {
                    it.copy(isLoadingCatalog = false, catalogItems = emptyList(), catalogPage = 1, catalogTotalPages = 1)
                } else {
                    it.copy(
                        isLoadingCatalog = false,
                        catalogItems = resp.first,
                        catalogPage = 1,
                        catalogTotalPages = resp.second,
                    )
                }
            }
        }
    }

    /** Carrega a próxima página e ANEXA aos itens atuais (scroll infinito). */
    fun loadMoreCatalog() {
        val s = _uiState.value
        if (s.isLoadingMore || s.isLoadingCatalog) return
        if (s.catalogPage >= s.catalogTotalPages) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        val nextPage = s.catalogPage + 1
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val resp = fetchCatalogPage(apiKey, s.catalogType, s.selectedGenreId, s.sortBy, page = nextPage)
            _uiState.update { cur ->
                if (resp == null) {
                    cur.copy(isLoadingMore = false)
                } else {
                    val existingIds = cur.catalogItems.mapTo(HashSet()) { it.tmdbId }
                    val appended = cur.catalogItems + resp.first.filter { it.tmdbId !in existingIds }
                    cur.copy(
                        isLoadingMore = false,
                        catalogItems = appended,
                        catalogPage = nextPage,
                        catalogTotalPages = resp.second,
                    )
                }
            }
        }
    }

    /** Busca uma página do discover. Retorna (itens, totalPages) ou null em erro. */
    private suspend fun fetchCatalogPage(
        apiKey: String,
        type: CatalogType,
        genreId: Int?,
        sort: String,
        page: Int,
    ): Pair<List<MovieItem>, Int>? {
        val voteGte = if (sort == SORT_TOP_RATED) TOP_RATED_MIN_VOTES else null
        return runCatching {
            val resp = if (type == CatalogType.MOVIE) {
                tmdb.discoverMovies(
                    genreId = genreId,
                    sort = sort,
                    page = page,
                    voteCountGte = voteGte,
                    apiKey = apiKey,
                )
            } else {
                tmdb.discoverTv(
                    genreId = genreId,
                    sort = sort,
                    page = page,
                    voteCountGte = voteGte,
                    apiKey = apiKey,
                )
            }
            resp.results.map { it.toMovieItem() } to resp.totalPages
        }.getOrNull()
    }

    /** Busca uma página conforme o [CatalogQuery] — discover (com gênero/sort/ano), trending ou nos cinemas. */
    private suspend fun fetchQueryPage(
        apiKey: String,
        q: CatalogQuery,
        page: Int,
    ): Pair<List<MovieItem>, Int>? = runCatching {
        val voteGte = if (q.sort == SORT_TOP_RATED) TOP_RATED_MIN_VOTES else null
        val resp = when (q.endpoint) {
            // No infantil os "Tops" da Início são o discover de animação e família.
            CatalogEndpoint.TRENDING ->
                if (kids && q.type == CatalogType.MOVIE) tmdb.discoverMovies(genres = KIDS_MOVIES, page = page, apiKey = apiKey)
                else if (kids) tmdb.discoverTv(genres = KIDS_SERIES, page = page, apiKey = apiKey)
                else if (q.type == CatalogType.MOVIE) tmdb.getTrendingMovies(apiKey = apiKey)
                else tmdb.getTrendingTv(apiKey = apiKey)
            CatalogEndpoint.NOW_PLAYING ->
                tmdb.getNowPlaying(page = page, apiKey = apiKey)
            CatalogEndpoint.DISCOVER ->
                if (q.type == CatalogType.MOVIE)
                    tmdb.discoverMovies(genreId = q.genreId, sort = q.sort, page = page, voteCountGte = voteGte, year = q.year, apiKey = apiKey, genres = q.genres)
                else
                    tmdb.discoverTv(genreId = q.genreId, sort = q.sort, page = page, voteCountGte = voteGte, year = q.year, apiKey = apiKey, genres = q.genres)
        }
        // trending não aceita page na API → só há a 1ª página.
        val totalPages = if (q.endpoint == CatalogEndpoint.TRENDING && !kids) 1 else resp.totalPages
        resp.results.filterNot { it.adult }.map { it.toMovieItem() } to totalPages
    }.getOrNull()

    /** Abre o grid "Ver Tudo" para [query]. Carrega EXATAMENTE o conteúdo que a fileira mostra. */
    /** Esconde a fileira da Início neste perfil (segurar OK num cartão da TV). Volta em Minha Início. */
    fun hideRow(key: String) = prefs.setHomeRowEnabled(key, false)

    /** Fecha o grid "Ver Tudo" e volta pras fileiras da home. */
    fun closeCatalog() {
        _uiState.update { it.copy(gridQuery = null, gridItems = emptyList(), gridPage = 1, gridTotalPages = 1) }
    }

    fun openCatalog(query: CatalogQuery) {
        // Já aberto nessa mesma query (voltando do detalhe) → mantém itens e página carregados.
        if (_uiState.value.gridQuery == query && _uiState.value.gridItems.isNotEmpty()) return
        val apiKey = prefs.tmdbApiKey
        _uiState.update {
            it.copy(gridQuery = query, gridItems = emptyList(), gridPage = 1, gridTotalPages = 1, gridLoading = true, gridLoadingMore = false)
        }
        if (apiKey.isBlank()) { _uiState.update { it.copy(gridLoading = false) }; return }
        viewModelScope.launch {
            val resp = fetchQueryPage(apiKey, query, page = 1)
            _uiState.update {
                if (resp == null) it.copy(gridLoading = false)
                else it.copy(gridLoading = false, gridItems = resp.first, gridPage = 1, gridTotalPages = resp.second)
            }
        }
    }

    /** Próxima página do grid "Ver Tudo" (scroll infinito). Trending não pagina. */
    fun loadMoreGrid() {
        val s = _uiState.value
        val q = s.gridQuery ?: return
        if (s.gridLoading || s.gridLoadingMore) return
        if (s.gridPage >= s.gridTotalPages) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        val next = s.gridPage + 1
        viewModelScope.launch {
            _uiState.update { it.copy(gridLoadingMore = true) }
            val resp = fetchQueryPage(apiKey, q, page = next)
            _uiState.update { cur ->
                if (resp == null) cur.copy(gridLoadingMore = false)
                else {
                    val ids = cur.gridItems.mapTo(HashSet()) { it.tmdbId }
                    cur.copy(
                        gridLoadingMore = false,
                        gridItems = cur.gridItems + resp.first.filter { it.tmdbId !in ids },
                        gridPage = next,
                        gridTotalPages = resp.second,
                    )
                }
            }
        }
    }

    fun load() {
        // Ranking de hoje para a etiqueta "#3 Hoje" dos pôsteres (vale também para fileira de addon).
        posterInfo.loadRanks()
        viewModelScope.launch {
            val apiKey = prefs.tmdbApiKey
            // Catálogo JOTV desligado. A Início fica com o progresso e as fileiras de addon.
            if (!prefs.catalogOn) {
                _uiState.update { it.copy(isLoading = false, error = null, hasTmdbKey = apiKey.isNotBlank()) }
                return@launch
            }
            _uiState.update { it.copy(isLoading = true, error = null) }

            // Somente catálogo TMDB. As 6 chamadas rodam EM PARALELO (async/await) — antes eram
            // em série (6 round-trips somados = segundos de "Carregando" em rede/CPU fraca).
            val trendingMoviesD = async {
                if (apiKey.isBlank()) emptyList()
                else runCatching {
                    (if (kids) tmdb.discoverMovies(genres = KIDS_MOVIES, apiKey = apiKey) else tmdb.getTrendingMovies(apiKey = apiKey))
                        .results.filterNot { it.adult }.map { it.toMovieItem() }
                }.getOrDefault(emptyList())
            }
            val trendingTvD = async {
                if (apiKey.isBlank()) emptyList()
                else runCatching {
                    (if (kids) tmdb.discoverTv(genres = KIDS_SERIES, apiKey = apiKey) else tmdb.getTrendingTv(apiKey = apiKey))
                        .results.filterNot { it.adult }.map { it.toMovieItem() }
                }.getOrDefault(emptyList())
            }
            val genresD = async {
                if (apiKey.isBlank()) emptyList() else runCatching { tmdb.getMovieGenres(apiKey = apiKey).genres }.getOrDefault(emptyList())
            }
            val tvGenresD = async {
                if (apiKey.isBlank()) emptyList() else runCatching { tmdb.getTvGenres(apiKey = apiKey).genres }.getOrDefault(emptyList())
            }
            val nowPlayingD = async {
                if (apiKey.isBlank()) emptyList()
                else runCatching { tmdb.getNowPlaying(apiKey = apiKey).results.filterNot { it.adult }.map { it.toMovieItem() } }.getOrDefault(emptyList())
            }
            val releases2026D = async {
                if (apiKey.isBlank()) emptyList()
                else runCatching { tmdb.discoverMovies(sort = SORT_RELEASE_MOVIE, year = _uiState.value.releasesYear, apiKey = apiKey).results.filterNot { it.adult }.map { it.toMovieItem() } }.getOrDefault(emptyList())
            }
            val trendingMovies = trendingMoviesD.await()
            val trendingTv = trendingTvD.await()
            val genres = genresD.await()
            val tvGenres = tvGenresD.await()
            val nowPlaying = nowPlayingD.await()
            val releases2026 = releases2026D.await()

            _uiState.update {
                it.copy(
                    trendingMovies = trendingMovies,
                    trendingTv = trendingTv,
                    movieGenres = genres,
                    tvGenres = tvGenres,
                    nowPlaying = nowPlaying,
                    releases2026 = releases2026,
                    isLoading = false,
                    hasTmdbKey = apiKey.isNotBlank(),
                )
            }

            // Logo-art do hero (estilo Nuvio): busca em paralelo os logos dos até 8 destaques.
            if (apiKey.isNotBlank()) {
                val candidates =
                    (trendingMovies.filter { it.backdropUrl.isNotBlank() }.map { it to true } +
                        trendingTv.filter { it.backdropUrl.isNotBlank() }.map { it to false }).take(8)
                runCatching {
                    val logos = coroutineScope {
                        candidates.map { (item, isMovie) ->
                            async {
                                val url = runCatching {
                                    if (isMovie) tmdb.getMovieImages(item.tmdbId, apiKey = apiKey).bestLogoUrl()
                                    else tmdb.getSeriesImages(item.tmdbId, apiKey = apiKey).bestLogoUrl()
                                }.getOrNull().orEmpty()
                                item.tmdbId to url
                            }
                        }.awaitAll()
                    }.filter { it.second.isNotBlank() }.toMap()
                    // Soma ao que já tinha (o destaque de outra fileira busca logo sob demanda).
                    _uiState.update { it.copy(heroLogos = it.heroLogos + logos) }
                }
            }

            // carrega a primeira página do catálogo com os filtros atuais
            reloadCatalog()

            // Monta as specs das seções (estilo Netflix) e carrega o 1º lote
            sectionSpecs = buildSectionSpecs(genres, tvGenres)
            nextSpecIndex = 0
            _uiState.update { it.copy(homeSections = emptyList()) }
            loadMoreSections()
        }
    }

    /** Gera a lista (grande) de seções: gênero × tipo × ordenação. Intercala filmes/séries. */
    private fun buildSectionSpecs(
        movieGenres: List<TmdbGenreDto>,
        tvGenres: List<TmdbGenreDto>,
    ): List<SectionSpec> {
        val out = mutableListOf<SectionSpec>()
        if (kids) {
            // Infantil cruza cada gênero com Animação, que é o que o filtro do perfil deixa passar.
            movieGenres.filter { it.id in listOf(12, 14, 35, 10402, 10751) }.forEach {
                out += SectionSpec("kid_${it.id}", CatalogQuery("Animação · ${it.name}", CatalogType.MOVIE, genres = "16,${it.id}"))
            }
            out += SectionSpec("kid_top", CatalogQuery("Desenhos mais votados", CatalogType.MOVIE, genreId = 16, sort = SORT_TOP_RATED))
            out += SectionSpec("kid_tv", CatalogQuery("Séries infantis aclamadas", CatalogType.SERIES, genreId = 10762, sort = SORT_TOP_RATED))
            return out
        }
        val maxLen = maxOf(movieGenres.size, tvGenres.size)
        // Intercala "Gênero (filme popular)" com "Gênero · Séries"
        for (i in 0 until maxLen) {
            movieGenres.getOrNull(i)?.let {
                out += SectionSpec("mv_${it.id}", CatalogQuery(it.name, CatalogType.MOVIE, genreId = it.id, sort = SORT_POPULAR))
            }
            tvGenres.getOrNull(i)?.let {
                out += SectionSpec("tv_${it.id}", CatalogQuery("${it.name} · Séries", CatalogType.SERIES, genreId = it.id, sort = SORT_POPULAR))
            }
        }
        // Segunda passada: "Mais votados" por gênero (mais variedade = catálogo "infinito")
        movieGenres.forEach {
            out += SectionSpec("mvtop_${it.id}", CatalogQuery("${it.name} · Mais votados", CatalogType.MOVIE, genreId = it.id, sort = SORT_TOP_RATED))
        }
        tvGenres.forEach {
            out += SectionSpec("tvtop_${it.id}", CatalogQuery("${it.name} · Séries aclamadas", CatalogType.SERIES, genreId = it.id, sort = SORT_TOP_RATED))
        }
        return out
    }

    /** Fileira Gêneros ligada no Personalizar Início (e catálogo JOTV ligado). */
    private fun genresOn() = prefs.catalogOn &&
        prefs.homeLayout.any { it.key == com.joabtv.app.data.local.SystemRow.GENRES.key && it.enabled }

    /** Carrega o próximo lote de seções (chamado ao rolar perto do fim). */
    fun loadMoreSections() {
        val s = _uiState.value
        if (s.isLoadingSections || !genresOn()) return
        if (nextSpecIndex >= sectionSpecs.size) return
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        val batch = sectionSpecs.subList(nextSpecIndex, minOf(nextSpecIndex + SECTIONS_PER_BATCH, sectionSpecs.size))
        nextSpecIndex += batch.size
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSections = true) }
            // As 4 seções do lote buscadas EM PARALELO (antes: uma a uma → engasgo ao rolar).
            val newSections = batch.map { spec ->
                async {
                    val resp = fetchQueryPage(apiKey, spec.query, page = 1)
                    val items = resp?.first?.filter { it.posterUrl.isNotBlank() } ?: emptyList()
                    if (items.size >= 6) HomeSection(spec.id, spec.query.title, items, spec.query) else null
                }
            }.awaitAll().filterNotNull()
            _uiState.update { it.copy(homeSections = it.homeSections + newSections, isLoadingSections = false) }
        }
    }

    // Paginação HORIZONTAL por fileira (TV): ao chegar no fim de um gênero, carrega a próxima
    // página e anexa — deixa o catálogo TV tão profundo quanto o grid "Ver Tudo" do celular.
    private val sectionPages = mutableMapOf<String, Int>()
    private val sectionLoadingMore = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    fun loadMoreSectionItems(sectionId: String) {
        val apiKey = prefs.tmdbApiKey
        if (apiKey.isBlank()) return
        if (!sectionLoadingMore.add(sectionId)) return
        viewModelScope.launch {
            val section = _uiState.value.homeSections.firstOrNull { it.id == sectionId }
            // Trending não pagina (API só tem 1 página).
            if (section == null || (section.query.endpoint == CatalogEndpoint.TRENDING && !kids)) {
                sectionLoadingMore.remove(sectionId); return@launch
            }
            val nextPage = (sectionPages[sectionId] ?: 1) + 1
            val resp = fetchQueryPage(apiKey, section.query, nextPage)
            if (resp != null && nextPage <= resp.second) {
                sectionPages[sectionId] = nextPage
                _uiState.update { st ->
                    st.copy(homeSections = st.homeSections.map { s ->
                        if (s.id == sectionId) {
                            val ids = s.items.mapTo(HashSet()) { it.tmdbId }
                            s.copy(items = s.items + resp.first.filter { it.posterUrl.isNotBlank() && it.tmdbId !in ids })
                        } else s
                    })
                }
            }
            sectionLoadingMore.remove(sectionId)
        }
    }

    /** Remove um título de Continuar assistindo no histórico do perfil atual. */
    fun removeFromContinue(tmdbId: Int, type: MediaType) {
        viewModelScope.launch { library.removePlayback(tmdbId, type.name) }
    }

    fun completeContinue(item: MovieItem, episode: String) {
        viewModelScope.launch { library.completePlayback(item.tmdbId, item.type.name, episode) }
    }
}

// Perfil infantil (iguais ao webOS). Animação ou família, e animação ou infantil nas séries.
private const val KIDS_MOVIES = "16|10751"
private const val KIDS_SERIES = "16|10762"

/** Um cartão da fileira "Novos episódios". [badge] é NOVO ou a data da estreia. */
data class NewEpisode(val item: MovieItem, val badge: String, val sub: String, val at: Long, val upcoming: Boolean)

private const val DAY_MS = 86_400_000L

/** "2026-10-20" ao meio-dia UTC, em ms. null quando a data não vem. */
internal fun airDateMs(iso: String?): Long? {
    val p = iso?.split("-")?.mapNotNull { it.toIntOrNull() } ?: return null
    if (p.size != 3) return null
    val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
    c.clear(); c.set(p[0], p[1] - 1, p[2], 12, 0, 0)
    return c.timeInMillis
}

private fun brDate(iso: String) = iso.split("-").let { if (it.size == 3) "${it[2]}/${it[1]}/${it[0]}" else iso }

/**
 * Regra do webOS. Episódio que saiu nas últimas 3 semanas e o perfil ainda não viu ganha NOVO.
 * Senão, episódio que estreia em até 10 dias ganha a data. Fora disso a série não entra.
 */
internal fun newEpisodeOf(item: MovieItem, last: TmdbNextEpisodeDto?, next: TmdbNextEpisodeDto?, lastSeen: Boolean, now: Long): NewEpisode? {
    val lt = airDateMs(last?.airDate)
    if (last != null && lt != null && now >= lt && now - lt <= 21 * DAY_MS && !lastSeen) {
        return NewEpisode(item, "NOVO", "T${last.season} E${last.episode} saiu ${brDate(last.airDate!!)}", lt, false)
    }
    val nt = airDateMs(next?.airDate)
    if (next != null && nt != null && nt - now <= 10 * DAY_MS && nt >= now - DAY_MS) {
        val d = brDate(next.airDate!!)
        return NewEpisode(item, d.take(5), "T${next.season} E${next.episode} estreia $d", nt, true)
    }
    return null
}

/** Já saiu? Mesma régua da fileira Novos episódios. Sem data o TMDB ainda não marcou, e conta como não lançado. */
internal fun episodeReleased(airDate: String?, now: Long): Boolean = airDateMs(airDate)?.let { now >= it } == true

/**
 * Episódio que o Continuar mostra depois de terminar T[season]:E[episode], ou null enquanto o próximo
 * não saiu (a série some até sair). [nextSeason] só importa no fim da temporada e vem vazia quando não existe.
 */
internal fun nextUpEpisode(season: Int, episode: Int, thisSeason: List<TmdbEpisodeDto>, nextSeason: List<TmdbEpisodeDto>, now: Long, watched: Set<String> = emptySet()): String? {
    val next = thisSeason.sortedBy { it.episodeNumber }.firstOrNull { it.episodeNumber > episode && "T$season:E${it.episodeNumber}" !in watched }
    if (next != null) return "T$season:E${next.episodeNumber}".takeIf { episodeReleased(next.airDate, now) }
    if (nextSeason.none { it.episodeNumber == 1 }) return null
    val first = nextSeason.sortedBy { it.episodeNumber }.firstOrNull { "T${season + 1}:E${it.episodeNumber}" !in watched } ?: return null
    return "T${season + 1}:E${first.episodeNumber}".takeIf { episodeReleased(first.airDate, now) }
}

/** Os que já saíram primeiro (o mais recente na frente), depois as estreias pela mais próxima. */
internal fun sortNewEpisodes(list: List<NewEpisode>) =
    list.sortedWith(compareBy<NewEpisode> { it.upcoming }.thenBy { if (it.upcoming) it.at else -it.at })
