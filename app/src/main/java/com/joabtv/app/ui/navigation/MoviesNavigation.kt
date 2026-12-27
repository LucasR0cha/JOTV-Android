package com.joabtv.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.*
import androidx.navigation.compose.*
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import com.joabtv.app.ui.common.vodNavItems
import com.joabtv.app.ui.common.DeviceLayout
import com.joabtv.app.ui.theme.Background
import com.joabtv.app.ui.movies.*
import com.joabtv.app.ui.settings.SettingsScreen

private sealed class MoviesRoute(val route: String) {
    object Home     : MoviesRoute("movies_home")
    object Detail   : MoviesRoute("movies_detail/{embedId}/{tmdbId}/{type}") {
        // embedId vazio (item vindo de Minha Lista/histórico, sem addon de origem) quebra o
        // path do Nav (regex de argumento não casa segmento vazio = IllegalArgumentException
        // ao navegar). Ninguém lê embedId de verdade (tmdbId é a chave real em tudo), então o
        // próprio tmdbId serve de placeholder estável.
        fun create(embedId: String, tmdbId: Int, type: MediaType) =
            "movies_detail/${embedId.ifBlank { tmdbId.toString() }}/$tmdbId/${type.name}"
    }
    // Player usa ID numérico simples. A URL real fica no playerCache (evita problema de encoding)
    object Player   : MoviesRoute("movies_player/{playId}") {
        fun create(playId: Int) = "movies_player/$playId"
    }
    object Search   : MoviesRoute("movies_search")
    object Settings : MoviesRoute("movies_settings")
    object Addons : MoviesRoute("movies_addons")
    object Plugins : MoviesRoute("movies_plugins")
    object StreamFormat : MoviesRoute("movies_stream_format")
    object Usenet : MoviesRoute("movies_usenet")
    object AddonStore : MoviesRoute("movies_addon_store")
    object MinhaLista : MoviesRoute("movies_minha_lista")
    object Descobrir : MoviesRoute("movies_descobrir")
    object Calendar : MoviesRoute("movies_calendar")
    object Downloads : MoviesRoute("movies_downloads")
    object Profiles : MoviesRoute("movies_profiles")
    object HomeCustomize : MoviesRoute("movies_home_customize")
    object Debrid : MoviesRoute("movies_debrid")
    object Accounts : MoviesRoute("movies_accounts")
    object Live : MoviesRoute("movies_live")
    object LiveSources : MoviesRoute("movies_live_sources")
    object LiveGuide : MoviesRoute("movies_live_guide")
    object LivePlayer : MoviesRoute("movies_live_player/{id}") {
        fun create(id: String) = "movies_live_player/" + android.net.Uri.encode(id)
    }
    object Collections : MoviesRoute("movies_collections")
    object CollectionEdit : MoviesRoute("movies_collection_edit/{collectionId}") {
        fun create(id: String?) = "movies_collection_edit/" + android.net.Uri.encode(id ?: "new")
    }
    object CollectionFolder : MoviesRoute("movies_collection_folder/{collectionId}/{folderId}") {
        fun create(collectionId: String, folderId: String) =
            "movies_collection_folder/" + android.net.Uri.encode(collectionId) + "/" + android.net.Uri.encode(folderId)
    }
}

/** Na TV a tela entra na escala do webOS ([com.joabtv.app.ui.tv.TvScaled]). No celular fica igual. */
@Composable
private fun tvScale(isTV: Boolean, content: @Composable () -> Unit) {
    if (isTV) com.joabtv.app.ui.tv.TvScaled(content) else content()
}

// Cache compartilhado — MovieItem e PlayerData sobrevivem à serialização do NavController.
// Chave por tipo+tmdbId: filme e série têm IDs do TMDB em espaços separados e podem repetir.
private val movieCache  = mutableMapOf<String, MovieItem>()
private fun cacheKey(tmdbId: Int, type: MediaType) = "${type.name}:$tmdbId"
private typealias MoviePlayerSource = com.joabtv.app.ui.movies.MoviePlayerSource
private data class PlayerData(
    val embedUrl: String, val title: String,
    val tmdbId: Int = 0, val type: String = "MOVIE", val posterUrl: String = "",
    val lastEpisode: String = "", val startPositionMs: Long = 0,
    val backdropUrl: String = "",
    // Episódio (séries) — p/ o botão "Próximo episódio" no player
    val season: Int = 0, val episode: Int = 0, val episodeTotal: Int = 0,
    // Todas as fontes do filme/episódio — p/ trocar dentro do player
    val sources: List<MoviePlayerSource> = emptyList(),
    val manual: Boolean = false,
)
private val playerCache = mutableMapOf<Int, PlayerData>()
private var playerIdCounter = 0

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MoviesNavigation(
    deviceLayout: DeviceLayout = DeviceLayout.PHONE,
    onRestartApp: () -> Unit,
) {
    val isTV = deviceLayout == DeviceLayout.TV
    val inputModeManager = androidx.compose.ui.platform.LocalInputModeManager.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val isFullscreen = currentRoute?.startsWith("movies_player") == true ||
        currentRoute?.startsWith("movies_detail") == true ||
        currentRoute == MoviesRoute.Search.route ||
        currentRoute == MoviesRoute.Settings.route ||
        currentRoute == MoviesRoute.Profiles.route ||
        currentRoute == MoviesRoute.AddonStore.route ||
        currentRoute == MoviesRoute.HomeCustomize.route ||
        currentRoute == MoviesRoute.Debrid.route ||
        currentRoute == MoviesRoute.Accounts.route ||
        currentRoute == MoviesRoute.LiveSources.route ||
        currentRoute == MoviesRoute.LiveGuide.route ||
        currentRoute?.startsWith("movies_live_player") == true
    val isPlayerRoute = currentRoute?.startsWith("movies_player") == true ||
        currentRoute?.startsWith("movies_live_player") == true
    val showTabletRail = deviceLayout == DeviceLayout.TABLET && !isFullscreen

    fun navigateToPlayer(
        embedUrl: String, title: String,
        tmdbId: Int = 0, type: String = "MOVIE", posterUrl: String = "",
        lastEpisode: String = "", startPositionMs: Long = 0, backdropUrl: String = "",
        season: Int = 0, episode: Int = 0, episodeTotal: Int = 0,
        sources: List<MoviePlayerSource> = emptyList(),
        manual: Boolean = false,
    ) {
        val playId = ++playerIdCounter
        playerCache[playId] = PlayerData(
            embedUrl, title, tmdbId, type, posterUrl, lastEpisode, startPositionMs, backdropUrl,
            season, episode, episodeTotal, sources, manual,
        )
        navController.navigate(MoviesRoute.Player.create(playId))
    }

    // Navegação da barra inferior (mantém único topo e restaura estado)
    fun navTab(route: String) = navController.navigate(route) {
        popUpTo(MoviesRoute.Home.route) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    var menuOpen by remember { mutableStateOf(false) }
    val navHost: @Composable () -> Unit = {
        // Troca de tela de 220 ms com opacidade e deslocamento curto, como o .screen-enter do webOS.
        val reduced = com.joabtv.app.ui.common.rememberReducedMotion()
        val dur = if (reduced) 0 else 220
        NavHost(
            navController, startDestination = MoviesRoute.Home.route,
            enterTransition = {
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) +
                    androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(dur)) { if (reduced) 0 else 48 }
            },
            exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduced) 0 else 150)) },
            popEnterTransition = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(dur)) },
            popExitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (reduced) 0 else 150)) },
        ) {

            composable(MoviesRoute.Home.route) {
                val openDetail: (MovieItem) -> Unit = { item ->
                    movieCache[cacheKey(item.tmdbId, item.type)] = item
                    navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                }
                // TV tem Início própria no desenho do webOS. Celular segue com a dele.
                if (isTV) com.joabtv.app.ui.tv.TvHomeScreen(
                    onItemClick = openDetail, navigationOpen = menuOpen,
                    onFolderClick = { c, f -> navController.navigate(MoviesRoute.CollectionFolder.create(c, f)) },
                    onCustomizeHome = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    onExploreAddons = { navController.navigate(MoviesRoute.AddonStore.route) },
                )
                else MoviesHomeScreen(
                    onItemClick     = openDetail,
                    onSearchClick   = { navController.navigate(MoviesRoute.Search.route) },
                    onSettingsClick = { navController.navigate(MoviesRoute.Settings.route) },
                    onLibraryClick  = { navController.navigate(MoviesRoute.MinhaLista.route) },
                    onCustomize     = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    onFolderClick   = { c, f -> navController.navigate(MoviesRoute.CollectionFolder.create(c, f)) },
                )
            }

            // Coleções no formato do Nuvio (celular primeiro).
            composable(MoviesRoute.Collections.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.collections.CollectionsScreen(
                        onBack = { navController.popBackStack() },
                        onEdit = { id -> navController.navigate(MoviesRoute.CollectionEdit.create(id)) },
                        onOpenHome = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    )
                }
            }
            composable(
                MoviesRoute.CollectionEdit.route,
                arguments = listOf(navArgument("collectionId") { type = NavType.StringType }),
            ) {
                tvScale(isTV) { com.joabtv.app.ui.collections.CollectionEditorScreen(onBack = { navController.popBackStack() }) }
            }
            composable(
                MoviesRoute.CollectionFolder.route,
                arguments = listOf(
                    navArgument("collectionId") { type = NavType.StringType },
                    navArgument("folderId") { type = NavType.StringType },
                ),
            ) {
                tvScale(isTV) { com.joabtv.app.ui.collections.FolderScreen(
                    onBack = { navController.popBackStack() },
                    onItemClick = { item ->
                        movieCache[cacheKey(item.tmdbId, item.type)] = item
                        navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                    },
                ) }
            }

            composable(
                MoviesRoute.Detail.route,
                arguments = listOf(
                    navArgument("embedId") { type = NavType.StringType },
                    navArgument("tmdbId")  { type = NavType.IntType },
                    navArgument("type")    { type = NavType.StringType },
                ),
            ) { entry ->
                val embedId   = entry.arguments?.getString("embedId") ?: return@composable
                val tmdbId    = entry.arguments?.getInt("tmdbId") ?: 0
                val mediaType = runCatching {
                    MediaType.valueOf(entry.arguments?.getString("type") ?: "MOVIE")
                }.getOrDefault(MediaType.MOVIE)
                val stub = movieCache[cacheKey(tmdbId, mediaType)] ?: MovieItem(
                    tmdbId = tmdbId, embedId = embedId, title = "",
                    overview = "", posterUrl = "", backdropUrl = "",
                    year = "", rating = 0.0, type = mediaType,
                )
                val detailVm: com.joabtv.app.ui.movies.MovieDetailViewModel = androidx.hilt.navigation.compose.hiltViewModel()
                // Episódio abre o player sem URL. O player busca as fontes do episódio nos addons.
                val onPlayEpisodeCb: (Int, Int, Int, Int) -> Unit = { tid, season, episode, epTotal ->
                    detailVm.markEpisodeWatched(season, episode)
                    navigateToPlayer(
                        "", stub.title, tmdbId = tid, type = "SERIES",
                        posterUrl = stub.posterUrl, lastEpisode = "T$season:E$episode", backdropUrl = stub.backdropUrl,
                        season = season, episode = episode, episodeTotal = epTotal,
                    )
                }
                val onPlayDirectCb: (String, Long, String, List<MoviePlayerSource>, Int, Int, Int, Boolean) -> Unit = { url, startPos, lastEp, sources, season, episode, epTotal, manual ->
                    navigateToPlayer(
                        url, stub.title, tmdbId = stub.tmdbId, type = stub.type.name,
                        posterUrl = stub.posterUrl, lastEpisode = lastEp, startPositionMs = startPos, backdropUrl = stub.backdropUrl,
                        season = season, episode = episode, episodeTotal = epTotal,
                        sources = sources, manual = manual,
                    )
                }
                val onBackCb: () -> Unit = { navController.popBackStack() }
                val onRelatedCb: (MovieItem) -> Unit = { rel ->
                    movieCache[cacheKey(rel.tmdbId, rel.type)] = rel
                    navController.navigate(MoviesRoute.Detail.create(rel.embedId, rel.tmdbId, rel.type))
                }
                KidsGate(tmdbId, mediaType.name, onBack = onBackCb) {
                    if (isTV) com.joabtv.app.ui.tv.TvDetailScreen(
                        item = stub,
                        onPlayEpisode = onPlayEpisodeCb,
                        onPlayDirect = onPlayDirectCb,
                        onRelatedClick = onRelatedCb,
                        viewModel = detailVm,
                    ) else MovieDetailScreen(
                        item = stub,
                        onPlayEpisode = onPlayEpisodeCb,
                        onPlayDirect = onPlayDirectCb,
                        onBack = onBackCb,
                        onRelatedClick = onRelatedCb,
                        viewModel = detailVm,
                    )
                }
            }

            composable(
                MoviesRoute.Player.route,
                arguments = listOf(navArgument("playId") { type = NavType.IntType }),
            ) { entry ->
                val playId = entry.arguments?.getInt("playId") ?: -1
                val data   = playerCache[playId]
                if (data == null) {
                    Box(
                        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Erro: playId=$playId cache=${playerCache.keys}", color = androidx.compose.ui.graphics.Color.White)
                        TextButton(onClick = { navController.popBackStack() }, modifier = Modifier.align(Alignment.BottomCenter)) {
                            Text("Voltar", color = com.joabtv.app.ui.theme.AccentFocus)
                        }
                    }
                    return@composable
                }
                KidsGate(data.tmdbId, data.type, onBack = { navController.popBackStack() }) {
                val detail = navController.previousBackStackEntry?.takeIf {
                    data.type == "MOVIE" && it.destination.route == MoviesRoute.Detail.route
                }
                val detailVm = detail?.let {
                    androidx.hilt.navigation.compose.hiltViewModel<com.joabtv.app.ui.movies.MovieDetailViewModel>(it)
                }
                MoviePlayerScreen(
                    embedUrl    = data.embedUrl,
                    title       = data.title,
                    tmdbId      = data.tmdbId,
                    type        = data.type,
                    posterUrl   = data.posterUrl,
                    lastEpisode = data.lastEpisode,
                    startPositionMs = data.startPositionMs,
                    backdropUrl = data.backdropUrl,
                    season      = data.season,
                    episode     = data.episode,
                    episodeTotal = data.episodeTotal,
                    sources     = data.sources,
                    manual      = data.manual,
                    movieDetailState = detailVm?.uiState,
                    television = isTV,
                    onBack      = { navController.popBackStack() },
                )
                }
            }

            composable(MoviesRoute.Search.route) {
                val onSearchItem: (MovieItem) -> Unit = { item ->
                    movieCache[cacheKey(item.tmdbId, item.type)] = item
                    navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                }
                tvScale(isTV) {
                    MediaSearchScreen(
                        onItemClick = onSearchItem,
                        onBack = { navController.popBackStack() },
                    )
                }
            }

            composable(MoviesRoute.Descobrir.route) {
                val openItem: (MovieItem) -> Unit = { item ->
                    movieCache[cacheKey(item.tmdbId, item.type)] = item
                    navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                }
                if (isTV) com.joabtv.app.ui.tv.TvDiscoverScreen(onItemClick = openItem, onOpenLive = { navController.navigate(MoviesRoute.Live.route) })
                else DiscoverScreen(
                        onItemClick = openItem,
                        onBack = { navController.popBackStack() },
                        columns = 3,
                        onOpenLive = { navController.navigate(MoviesRoute.Live.route) },
                    )
            }

            composable(MoviesRoute.MinhaLista.route) {
                val onListItem: (MovieItem) -> Unit = { item ->
                    movieCache[cacheKey(item.tmdbId, item.type)] = item
                    navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                }
                if (isTV) com.joabtv.app.ui.tv.TvMyListScreen(onItemClick = { onListItem(movieCache[cacheKey(it.tmdbId, it.type)] ?: it) })
                else MinhaListaScreen(onItemClick = onListItem)
            }

            // Calendário de lançamentos. A TV tem tela própria, pensada para o controle.
            composable(MoviesRoute.Calendar.route) {
                val onCalItem: (MovieItem) -> Unit = { item ->
                    movieCache[cacheKey(item.tmdbId, item.type)] = item
                    navController.navigate(MoviesRoute.Detail.create(item.embedId, item.tmdbId, item.type))
                }
                if (isTV) com.joabtv.app.ui.tv.TvCalendarScreen(onItemClick = onCalItem)
                else com.joabtv.app.ui.calendar.CalendarScreen(onItemClick = onCalItem)
            }

            composable(MoviesRoute.Settings.route) {
                tvScale(isTV) {
                    SettingsScreen(
                        onBack            = { navController.popBackStack() },
                        onPlatformChanged = onRestartApp,
                        onOpenAddons      = { navController.navigate(MoviesRoute.Addons.route) },
                        onOpenPlugins     = { navController.navigate(MoviesRoute.Plugins.route) },
                        onOpenStreamFormat = { navController.navigate(MoviesRoute.StreamFormat.route) },
                        onOpenUsenet = { navController.navigate(MoviesRoute.Usenet.route) },
                        onOpenProfiles    = { navController.navigate(MoviesRoute.Profiles.route) },
                        onOpenHomeCustomize = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                        onOpenDebrid = { navController.navigate(MoviesRoute.Debrid.route) },
                        onOpenAccounts = { navController.navigate(MoviesRoute.Accounts.route) },
                        onOpenLive = { navController.navigate(MoviesRoute.LiveSources.route) },
                        onOpenAddonStore = { navController.navigate(MoviesRoute.AddonStore.route) },
                        onOpenCollections = { navController.navigate(MoviesRoute.Collections.route) },
                    )
                }
            }

            // Quem está assistindo. Escolher outro perfil remonta a navegação (key no MainActivity).
            composable(MoviesRoute.Profiles.route) {
                tvScale(isTV) { com.joabtv.app.ui.settings.ProfilesScreen(onPicked = { navController.popBackStack() }) }
            }

            // Gerenciador de addons (celular) — instala por manifest URL, ordena e ativa/desativa.
            composable(MoviesRoute.Addons.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.settings.AddonManagerScreen(
                        onBack = { navController.popBackStack() },
                        onExplore = { navController.navigate(MoviesRoute.AddonStore.route) },
                        onCustomizeHome = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    )
                }
            }

            composable(MoviesRoute.Usenet.route) {
                tvScale(isTV) { com.joabtv.app.ui.settings.UsenetScreen(onBack = { navController.popBackStack() }) }
            }
            composable(MoviesRoute.StreamFormat.route) {
                tvScale(isTV) { com.joabtv.app.ui.settings.StreamFormatScreen(onBack = { navController.popBackStack() }) }
            }

            composable(MoviesRoute.Plugins.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.settings.PluginsScreen(
                        onBack = { navController.popBackStack() },
                        onAddons = { navController.navigate(MoviesRoute.Addons.route) },
                        onLive = { navController.navigate(MoviesRoute.LiveSources.route) },
                    )
                }
            }

            // TV ao vivo (listas M3U e contas Xtream, com guia).
            composable(MoviesRoute.Live.route) {
                // A TV tem a aba no desenho do webOS, e o celular e o tablet ficam com a lista.
                if (isTV) com.joabtv.app.ui.live.TvLiveScreen(
                    onPlay = { id -> navController.navigate(MoviesRoute.LivePlayer.create(id)) },
                    onSources = { navController.navigate(MoviesRoute.LiveSources.route) },
                    onGuide = { navController.navigate(MoviesRoute.LiveGuide.route) },
                ) else com.joabtv.app.ui.live.LiveTvScreen(
                    onPlay = { id -> navController.navigate(MoviesRoute.LivePlayer.create(id)) },
                    onSources = { navController.navigate(MoviesRoute.LiveSources.route) },
                    onGuide = { navController.navigate(MoviesRoute.LiveGuide.route) },
                )
            }
            composable(MoviesRoute.LiveGuide.route) {
                com.joabtv.app.ui.live.LiveGuideScreen(
                    onBack = { navController.popBackStack() },
                    onPlay = { id -> navController.navigate(MoviesRoute.LivePlayer.create(id)) },
                )
            }
            composable(MoviesRoute.LiveSources.route) {
                tvScale(isTV) { com.joabtv.app.ui.live.LiveSourcesScreen(onBack = { navController.popBackStack() }) }
            }
            composable(
                MoviesRoute.LivePlayer.route,
                arguments = listOf(navArgument("id") { type = NavType.StringType }),
            ) { entry ->
                com.joabtv.app.ui.live.LivePlayerScreen(
                    channelId = entry.arguments?.getString("id").orEmpty(),
                    onBack = { navController.popBackStack() },
                )
            }

            // Contas Stremio e Nuvio (login, importar addons, lista, progresso e debrid).
            composable(MoviesRoute.Accounts.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.settings.AccountsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenHome = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    )
                }
            }

            // Debrid (Real-Debrid, TorBox e Premiumize). Torrent vira link direto.
            composable(MoviesRoute.Debrid.route) {
                tvScale(isTV) { com.joabtv.app.ui.settings.DebridScreen(onBack = { navController.popBackStack() }) }
            }

            // Personalizar Início (fileiras, ordem, nomes, destaque e catálogo JOTV).
            composable(MoviesRoute.HomeCustomize.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.settings.HomeCustomizeScreen(
                        onBack = { navController.popBackStack() },
                        onOpenAddons = { navController.navigate(MoviesRoute.Addons.route) },
                        onOpenStore = { navController.navigate(MoviesRoute.AddonStore.route) },
                        onOpenCollections = { navController.navigate(MoviesRoute.Collections.route) },
                        onOpenFolder = { c, f -> navController.navigate(MoviesRoute.CollectionFolder.create(c, f)) },
                        onOpenAccounts = { navController.navigate(MoviesRoute.Accounts.route) },
                    )
                }
            }

            // Explorar addons do catálogo da comunidade (celular). A tela de TV fica para a etapa 7.
            composable(MoviesRoute.AddonStore.route) {
                tvScale(isTV) {
                    com.joabtv.app.ui.settings.AddonStoreScreen(
                        onBack = { navController.popBackStack() },
                        onOpenHome = { navController.navigate(MoviesRoute.HomeCustomize.route) },
                    )
                }
            }

            composable(MoviesRoute.Downloads.route) {
                Box(Modifier.fillMaxSize()) {
                DownloadsScreen(
                    onPlayLocal = { d ->
                        // Toca o arquivo local (file://...) pelo mesmo player. Extrai season/episode
                        // do "T1:E3" — sem isso o player trata como filme e o progresso embaralha
                        // com o de outro episódio da mesma série.
                        val m = if (d.lastEpisode.isNotBlank()) Regex("T(\\d+):E(\\d+)").find(d.lastEpisode) else null
                        navigateToPlayer(
                            d.localUri, d.title,
                            tmdbId = d.tmdbId, type = d.type, posterUrl = d.posterUrl,
                            lastEpisode = d.lastEpisode,
                            season = m?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                            episode = m?.groupValues?.get(2)?.toIntOrNull() ?: 0,
                        )
                    },
                )
                }
            }
        }
    }

    // Barra inferior do celular (Início, Descobrir, Minha Lista, Downloads, Busca e Configurações).
    // "Cinema" foi removido: apontava para a mesma rota de "Início" (destaque duplo + aba morta).
    val liveBar: com.joabtv.app.ui.live.LiveBarViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val liveOn by liveBar.show.collectAsStateWithLifecycle()
    val baseItems = vodNavItems(
        onInicio     = { navTab(MoviesRoute.Home.route) },
        onMinhaLista = { navTab(MoviesRoute.MinhaLista.route) },
        onBusca      = { navTab(MoviesRoute.Search.route) },
        onDownloads  = { navTab(MoviesRoute.Downloads.route) },
        onDescobrir  = { navTab(MoviesRoute.Descobrir.route) },
        inicioRoute     = MoviesRoute.Home.route,
        minhaListaRoute = MoviesRoute.MinhaLista.route,
        buscaRoute      = MoviesRoute.Search.route,
        downloadsRoute  = MoviesRoute.Downloads.route,
        descobrirRoute  = MoviesRoute.Descobrir.route,
    ).let { l ->
        // Calendário logo depois de Minha Lista. No celular cai em Mais opções, porque a barra mostra 4.
        val at = l.indexOfFirst { it.route == MoviesRoute.MinhaLista.route } + 1
        l.take(at) + com.joabtv.app.ui.common.PhoneNavItem(MoviesRoute.Calendar.route, "Calendário", androidx.compose.material.icons.Icons.Default.CalendarMonth) {
            navTab(MoviesRoute.Calendar.route)
        } + l.drop(at)
    }
    // Abrir o detalhe pelo toque no aviso de lançamento.
    val calendarOpen by com.joabtv.app.data.calendar.CalendarAlerts.pendingOpen.collectAsStateWithLifecycle()
    LaunchedEffect(calendarOpen) {
        val (type, id) = calendarOpen ?: return@LaunchedEffect
        com.joabtv.app.data.calendar.CalendarAlerts.pendingOpen.value = null
        navController.navigate(MoviesRoute.Detail.create(id.toString(), id, runCatching { MediaType.valueOf(type) }.getOrDefault(MediaType.MOVIE)))
    }
    // Aba Ao vivo só existe com fonte de canais, logo depois da Início.
    val vodItems = if (!liveOn) baseItems else baseItems.take(1) +
        com.joabtv.app.ui.common.PhoneNavItem(MoviesRoute.Live.route, "Ao vivo", androidx.compose.material.icons.Icons.Default.LiveTv) { navTab(MoviesRoute.Live.route) } +
        baseItems.drop(1)

    // IMPORTANTE: o NavHost precisa ficar SEMPRE no mesmo slot de composição. Se ele
    // trocar de pai (ex.: dentro do Scaffold vs. direto) quando isFullscreen muda, o
    // Compose descarta e recria o NavHost, reiniciando a back stack no Home — foi a causa
    // de clicar no poster "não abrir" o detalhe (a navegação era cancelada na mesma frame).
    // Mantemos o NavHost como primeiro filho fixo de um Box e apenas sobrepomos a barra.
    // Telas da TV com o menu lateral, como as do webOS. Detalhe, player e loja ficam sem.
    val tvMenuRoutes = setOf(
        MoviesRoute.Home.route, MoviesRoute.Search.route, MoviesRoute.Descobrir.route,
        MoviesRoute.MinhaLista.route, MoviesRoute.Calendar.route, MoviesRoute.Addons.route, MoviesRoute.Profiles.route,
        MoviesRoute.Settings.route,
        MoviesRoute.Live.route,
    )
    val showTvMenu = isTV && currentRoute in tvMenuRoutes
    // Perfis fica de fora porque é centrada e tem fundo próprio até a borda.
    val tvScaledMenuRoutes = setOf(MoviesRoute.Search.route, MoviesRoute.Addons.route, MoviesRoute.Settings.route)
    val menuStyle = com.joabtv.app.ui.theme.LocalMenuStyle.current
    val topMenu = menuStyle == com.joabtv.app.data.local.MenuStyle.TOP
    // Foco na barra do menu Superior (ela não tem estado aberto).
    var barFocused by remember { mutableStateOf(false) }
    val profVm: com.joabtv.app.ui.settings.ProfilesViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val profiles by profVm.profiles.collectAsStateWithLifecycle()
    val pid by profVm.profileId.collectAsStateWithLifecycle()
    val profile = profiles.firstOrNull { it.id == pid } ?: profiles.first()
    // A aba Addons pode ser ocultada do menu da TV nas Configurações, em Aparência. No perfil infantil ela não existe.
    val menuAddons by profVm.menuAddons.collectAsStateWithLifecycle()

    // Foco da TV. Cada tela nova recebe o foco no conteúdo e Voltar na Início vai ao menu e
    // depois pergunta se quer sair, igual ao back() do webOS.
    val menuRequesters = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    fun menuRequester(route: String) = menuRequesters.getOrPut(route) { androidx.compose.ui.focus.FocusRequester() }
    val contentFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // Itens do menu da TV, os mesmos no Lateral, no Oculto e no Superior.
    // Selecionar a própria rota ativa só devolve o foco ao conteúdo (launchSingleTop não muda currentRoute).
    val go: (String) -> () -> Unit = { r -> {
        if (r == currentRoute) runCatching { contentFocus.requestFocus() } else navTab(r)
    } }
    fun tvMainItems() = buildList {
        add(TvMenuItem(MoviesRoute.Home.route, "Início", Icons.Default.Home, go(MoviesRoute.Home.route)))
        if (liveOn) add(TvMenuItem(MoviesRoute.Live.route, "Ao vivo", Icons.Default.LiveTv, go(MoviesRoute.Live.route)))
        add(TvMenuItem(MoviesRoute.Search.route, "Buscar", Icons.Default.Search, go(MoviesRoute.Search.route)))
        add(TvMenuItem(MoviesRoute.Descobrir.route, "Descobrir", Icons.Default.Explore, go(MoviesRoute.Descobrir.route)))
        add(TvMenuItem(MoviesRoute.MinhaLista.route, "Minha Lista", Icons.Default.Bookmark, go(MoviesRoute.MinhaLista.route)))
        add(TvMenuItem(MoviesRoute.Calendar.route, "Calendário", Icons.Default.CalendarMonth, go(MoviesRoute.Calendar.route)))
        if (menuAddons && !profile.kids) add(TvMenuItem(MoviesRoute.Addons.route, "Addons", Icons.Default.Extension, go(MoviesRoute.Addons.route)))
    }
    fun tvBottomItems() = listOf(
        TvMenuItem(MoviesRoute.Profiles.route, profile.name, null, go(MoviesRoute.Profiles.route), avatar = profile),
        TvMenuItem(MoviesRoute.Settings.route, "Configurações", androidx.compose.material.icons.Icons.Default.Settings, go(MoviesRoute.Settings.route)),
    )
    var contentHasFocus by remember { mutableStateOf(false) }
    var askExit by remember { mutableStateOf(false) }
    // Hora da última tecla. O foco automático não briga com quem já está usando o menu.
    var lastKeyAt by remember { mutableLongStateOf(0L) }
    // Última seta para a esquerda ou Voltar. Só essas abrem o menu de propósito.
    var lastMenuKeyAt by remember { mutableLongStateOf(0L) }
    if (isTV) {
        LaunchedEffect(currentRoute) {
            // Tela nova (pelo menu ou pelo Voltar) começa no conteúdo, como o showEntry do webOS.
            // ponytail: vigia por até 20 s (Início espera a rede, e o Compose às vezes devolve o foco
            // ao menu quando a tela de trás some). Para na primeira tecla depois da troca de tela.
            val start = android.os.SystemClock.uptimeMillis()
            repeat(80) {
                kotlinx.coroutines.delay(250)
                if (lastKeyAt > start) return@LaunchedEffect
                if (!contentHasFocus) runCatching { contentFocus.requestFocus() }
            }
        }
        // Só a Início, registrado AQUI (antes do navHost()) de propósito: a Início tem seu
        // próprio BackHandler interno pra fechar a grade do "Ver tudo" (TvHomeScreen.kt), e
        // esse precisa continuar ganhando prioridade sobre este (o dispatcher chama o callback
        // mais recente primeiro, e o da Início é registrado depois do nosso por estar dentro
        // do navHost()). Não dá pra juntar com o handler de "fora da Início" lá embaixo sem
        // quebrar essa ordem.
        androidx.activity.compose.BackHandler(enabled = currentRoute == MoviesRoute.Home.route) {
            lastKeyAt = android.os.SystemClock.uptimeMillis()
            lastMenuKeyAt = lastKeyAt
            if (menuOpen || barFocused) askExit = true
            else {
                inputModeManager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                runCatching { menuRequester(MoviesRoute.Home.route).requestFocus() }
            }
        }
        if (askExit) {
            val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            TvExitDialog(onExit = { activity?.finish() }, onStay = { askExit = false })
        }
    }

    com.joabtv.app.ui.common.ProvideTvMode(isTV) {
    Box(
        Modifier.fillMaxSize().background(Background)
            // Nos players o vídeo vai até a borda, inclusive sob o recorte da câmera. Os controles
            // do player se afastam do recorte sozinhos.
            .then(if (isPlayerRoute) Modifier else Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))
            .then(if (isTV) Modifier.onPreviewKeyEvent {
                if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                    lastKeyAt = android.os.SystemClock.uptimeMillis()
                    val kc = it.nativeKeyEvent.keyCode
                    if (kc == android.view.KeyEvent.KEYCODE_DPAD_LEFT || kc == android.view.KeyEvent.KEYCODE_BACK ||
                        (topMenu && kc == android.view.KeyEvent.KEYCODE_DPAD_UP)) lastMenuKeyAt = lastKeyAt
                    if (menuOpen && kc == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                        runCatching { contentFocus.requestFocus() }
                        return@onPreviewKeyEvent true
                    }
                }
                false
            } else Modifier),
    ) {
        // Reserva p/ a barra: altura do conteúdo (~62dp) + inset da navigation bar do
        // sistema, para a última linha do grid não ficar escondida atrás da barra.
        val barReserve = 88.dp + WindowInsets.navigationBars.asPaddingValues()
            .calculateBottomPadding()
        // Na TV a barra vira o menu lateral próprio (TvSideMenu).
        val hideBar = isFullscreen || isTV || showTabletRail
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    when {
                        showTvMenu && currentRoute != MoviesRoute.Home.route -> {
                            // Sem a faixa do menu, as telas escaladas alinham com a barra em tvPad dos dois lados.
                            val gap = if (menuStyle != com.joabtv.app.data.local.MenuStyle.SIDE && currentRoute in tvScaledMenuRoutes)
                                com.joabtv.app.ui.tv.tvScaledPadGap else 0.dp
                            Modifier.padding(start = TvMenuClosed + gap, end = gap, top = TvMenuTop)
                        }
                        showTabletRail -> Modifier.padding(start = tabletRailWidth())
                        hideBar -> Modifier
                        else -> Modifier.padding(bottom = barReserve)
                    }
                )
                .then(
                    if (isTV) Modifier
                        .onFocusChanged { contentHasFocus = it.hasFocus }
                        .focusRequester(contentFocus)
                        // Baixo na barra Superior volta ao último elemento focado no conteúdo.
                        .then(if (topMenu) Modifier.focusRestorer() else Modifier)
                        .focusGroup()
                    else Modifier
                ),
        ) {
            // Os cartões das Configurações levam a seta esquerda direto ao menu (ver LocalMenuFocus).
            androidx.compose.runtime.CompositionLocalProvider(
                com.joabtv.app.ui.settings.LocalMenuFocus provides (if (showTvMenu && !topMenu) menuRequester(MoviesRoute.Settings.route) else null),
            ) { navHost() }
        }
        if (isTV) {
            // Fora da Início, com o menu aberto. Registrado DEPOIS do navHost() de propósito:
            // o NavHost da navigation-compose 2.8.3 registra o próprio OnBackPressedCallback de
            // pop quando a pilha tem mais de 1 tela (sempre o caso aqui, pilha [Home, X]), e o
            // dispatcher chama o callback mais recente primeiro. Registrado antes do navHost(),
            // o pop dele ganhava do nosso e Voltar saía trocando de tela (ou nada, dependendo da
            // versão) em vez de só fechar o menu e devolver o foco ao conteúdo.
            // No Superior não existe menu aberto. A barra com foco faz o mesmo papel.
            androidx.activity.compose.BackHandler(enabled = currentRoute != MoviesRoute.Home.route && (menuOpen || barFocused)) {
                runCatching { contentFocus.requestFocus() }
            }
        }
        if (showTvMenu && !topMenu) {
            val reduced = com.joabtv.app.ui.common.rememberReducedMotion()
            val scrim by androidx.compose.animation.core.animateFloatAsState(
                if (menuOpen) .4f else 0f,
                com.joabtv.app.ui.common.joabTween(220, reduced), label = "menuScrim",
            )
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = scrim }
                    .background(androidx.compose.ui.graphics.Color.Black)
                    .focusProperties { canFocus = false }
                    .then(if (menuOpen) Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { runCatching { contentFocus.requestFocus() } } else Modifier),
            )
            TvSideMenu(
                main = tvMainItems(),
                bottom = tvBottomItems(),
                currentRoute = currentRoute,
                requesters = tvMenuRoutes.associateWith { menuRequester(it) },
                open = menuOpen,
                onOpenChange = { open ->
                    menuOpen = open
                    // O Compose às vezes joga o foco no menu quando o item focado some (perfil
                    // removido, janela fechada). Sem seta para a esquerda nem Voltar, volta ao conteúdo.
                    if (open && android.os.SystemClock.uptimeMillis() - lastMenuKeyAt > 600)
                        runCatching { contentFocus.requestFocus() }
                },
                hidden = menuStyle == com.joabtv.app.data.local.MenuStyle.HIDDEN,
            )
        }
        if (showTvMenu && topMenu) {
            val (profileItem, settingsItem) = tvBottomItems()
            TvTopMenu(
                main = tvMainItems(),
                profile = profileItem,
                settings = settingsItem,
                currentRoute = currentRoute,
                requesters = tvMenuRoutes.associateWith { menuRequester(it) },
                onFocusChange = { focused ->
                    barFocused = focused
                    // Mesmo cuidado do lateral. Foco jogado na barra sem Cima nem Voltar volta ao conteúdo.
                    if (focused && android.os.SystemClock.uptimeMillis() - lastMenuKeyAt > 600)
                        runCatching { contentFocus.requestFocus() }
                },
                onDown = { runCatching { contentFocus.requestFocus() } },
            )
        }
        if (!hideBar) {
            Box(Modifier.align(Alignment.BottomCenter)) {
                MoviesBottomBar(
                    currentRoute = currentRoute,
                    items = vodItems,
                    onSettings = { navTab(MoviesRoute.Settings.route) },
                    settingsRoute = MoviesRoute.Settings.route,
                    profile = profile,
                    onProfile = { navController.navigate(MoviesRoute.Profiles.route) },
                )
            }
        }
        if (showTabletRail) {
            MoviesTabletRail(
                currentRoute = currentRoute,
                items = vodItems,
                onSettings = { navTab(MoviesRoute.Settings.route) },
                settingsRoute = MoviesRoute.Settings.route,
                profile = profile,
                onProfile = { navController.navigate(MoviesRoute.Profiles.route) },
            )
        }
        // O aviso de atualização aparece em qualquer tela de navegação, e não só na Início. Fica de fora onde há vídeo tocando
        // (filme, canal ao vivo e o trailer da página do título), na escolha de perfil, que é a primeira tela de quem abre o app, e na
        // busca, onde a pessoa está digitando. Sai dali e o aviso aparece.
        com.joabtv.app.ui.settings.AppUpdateHost(allowPrompt = currentRoute != null && currentRoute !in setOf(
            MoviesRoute.Player.route, MoviesRoute.LivePlayer.route, MoviesRoute.Detail.route, MoviesRoute.Profiles.route, MoviesRoute.Search.route))
    }
    }
}

@Composable
private fun tabletRailWidth() = (80 + 24 * (androidx.compose.ui.platform.LocalDensity.current.fontScale - 1f).coerceIn(0f, 1f)).dp

@Composable
private fun MoviesTabletRail(
    currentRoute: String?,
    items: List<com.joabtv.app.ui.common.PhoneNavItem>,
    onSettings: () -> Unit,
    settingsRoute: String,
    profile: com.joabtv.app.data.local.Profile,
    onProfile: () -> Unit,
) {
    Column(Modifier.fillMaxHeight().width(tabletRailWidth()).background(com.joabtv.app.ui.theme.BackgroundElevated)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
        .verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            TouchRailItem(item.icon, item.label, currentRoute == item.route, item.onClick)
        }
        TouchRailItem(Icons.Default.Settings, "Configurações", currentRoute == settingsRoute, onSettings)
        TouchRailItem(Icons.Default.Bookmark, "Perfil", false, onProfile, profile)
    }
}

@Composable
private fun TouchRailItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit,
    profile: com.joabtv.app.data.local.Profile? = null,
) {
    Column(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
        .background(if (selected) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent)
        .semantics { this.selected = selected }
        .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick).padding(horizontal = 5.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (profile != null) com.joabtv.app.ui.settings.ProfileAvatar(profile, 28.dp)
        else Icon(icon, null, tint = if (selected) com.joabtv.app.ui.theme.TextOnLight else com.joabtv.app.ui.theme.TextSecondary,
            modifier = Modifier.size(26.dp))
        Text(label, color = if (selected) com.joabtv.app.ui.theme.TextOnLight else com.joabtv.app.ui.theme.TextSecondary,
            fontSize = 11.sp, lineHeight = 15.sp, maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** Cápsula inferior por toque. As ações extras ficam na lista rolável de Mais. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoviesBottomBar(
    currentRoute: String?,
    items: List<com.joabtv.app.ui.common.PhoneNavItem>,
    onSettings: () -> Unit,
    settingsRoute: String,
    profile: com.joabtv.app.data.local.Profile,
    onProfile: () -> Unit,
) {
    var more by remember { mutableStateOf(false) }
    val primaryRoutes = setOf(MoviesRoute.Home.route, MoviesRoute.Descobrir.route, MoviesRoute.MinhaLista.route, MoviesRoute.Search.route)
    val primaryCount = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 300) 3 else 4
    val primary = items.filter { it.route in primaryRoutes }.take(primaryCount)
    val extra = items.filter { it !in primary }
    val moreSelected = currentRoute == settingsRoute || extra.any { it.route == currentRoute }
    Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)
        .clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).background(com.joabtv.app.ui.theme.BackgroundElevated)
        .border(1.dp, com.joabtv.app.ui.theme.BorderSubtle, androidx.compose.foundation.shape.RoundedCornerShape(32.dp))
        .padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        primary.forEach { item ->
            MoviesBottomBarItem(item.icon, item.label, currentRoute == item.route, item.onClick, Modifier.weight(1f))
        }
        MoviesBottomBarItem(Icons.Default.MoreHoriz, "Mais opções", moreSelected || more, { more = true }, Modifier.weight(1f))
    }
    if (more) ModalBottomSheet(onDismissRequest = { more = false }, containerColor = com.joabtv.app.ui.theme.BackgroundElevated,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Navegação", color = com.joabtv.app.ui.theme.TextPrimary, fontSize = 22.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            extra.forEach { item ->
                TouchMenuRow(item.icon, item.label, currentRoute == item.route) { more = false; item.onClick() }
            }
            TouchMenuRow(Icons.Default.Settings, "Configurações", currentRoute == settingsRoute) { more = false; onSettings() }
            TouchMenuRow(Icons.Default.Bookmark, "Perfil · "+profile.name, false) { more = false; onProfile() }
        }
    }
}

@Composable
private fun TouchMenuRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
        .background(if (selected) com.joabtv.app.ui.theme.AccentSoft else com.joabtv.app.ui.theme.BackgroundCard)
        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = com.joabtv.app.ui.theme.TextPrimary, modifier = Modifier.size(24.dp))
        Text(label, color = com.joabtv.app.ui.theme.TextPrimary, fontSize = 16.sp, lineHeight = 22.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    }
}

@Composable
private fun MoviesBottomBarItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.heightIn(min = 52.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(26.dp))
        .background(if (selected) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Transparent)
        .semantics { this.selected = selected }
        .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label,
            tint = if (selected) com.joabtv.app.ui.theme.TextOnLight else com.joabtv.app.ui.theme.TextSecondary,
            modifier = Modifier.size(26.dp))
    }
}

/**
 * Tela "Minha Lista" do modo Filmes & Séries.
 *
 * Duas seções. "Continuar assistindo" (recentlyPlayed) num rail horizontal com barra de
 * progresso, selo do episódio e tempo restante. "Salvos" (watchlist) num grid de 3 colunas
 * com filtro por tipo. Nas duas o título fica ABAIXO da arte, nunca sobre o pôster, então
 * nada some no fundo claro da imagem nem corta no meio da palavra.
 *
 * Clicar reconstrói o [MovieItem] a partir da entidade (mesclando com o movieCache quando
 * houver) e navega ao detalhe via [onItemClick]. Segurar remove, com confirmação.
 */
@Composable
private fun MinhaListaScreen(
    onItemClick: (MovieItem) -> Unit,
) {
    val vm: com.joabtv.app.ui.movies.MinhaListaViewModel =
        androidx.hilt.navigation.compose.hiltViewModel()
    val watchlist by vm.watchlist.collectAsStateWithLifecycle()
    val watchedMovies by vm.watchedMovies.collectAsStateWithLifecycle()
    val recent by vm.recentlyPlayed.collectAsStateWithLifecycle()
    val recentArtwork by vm.recentArtwork.collectAsStateWithLifecycle()
    // Biblioteca do Simkl com o status de cada título. O status escolhido troca a grade dos Salvos por ela (só leitura).
    val simkl by vm.simklLibrary.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf("") }
    val simklCounts = remember(simkl) { simkl.groupingBy { it.first }.eachCount() }
    val statuses = remember(simklCounts) { com.joabtv.app.data.remote.SimklLibrary.STATUSES.filter { it.first in simklCounts } }
    if (status.isNotBlank() && status !in simklCounts) status = ""
    LaunchedEffect(status, simkl.size) { if (status.isNotBlank()) vm.loadSimklPosters(status) }

    // Itens pendentes de remoção (segurar → confirma), um por seção.
    var pendingRemove by remember { mutableStateOf<com.joabtv.app.data.local.entity.MovieHistoryEntity?>(null) }
    var continueOptions by remember { mutableStateOf<com.joabtv.app.data.local.entity.MovieHistoryEntity?>(null) }
    var pendingUnsave by remember { mutableStateOf<com.joabtv.app.data.local.entity.WatchlistEntity?>(null) }
    // Filtro do grid de salvos. "" = tudo.
    var filter by remember { mutableStateOf("") }

    pendingRemove?.let { h ->
        ConfirmRemoveDialog(
            title = "Remover de Continuar assistindo?",
            body = h.title,
            onConfirm = { vm.removeFromContinue(h.tmdbId, h.type); pendingRemove = null },
            onDismiss = { pendingRemove = null },
        )
    }
    pendingUnsave?.let { w ->
        ConfirmRemoveDialog(
            title = "Tirar da Minha Lista?",
            body = w.title,
            onConfirm = { vm.removeFromWatchlist(w.tmdbId, w.type); pendingUnsave = null },
            onDismiss = { pendingUnsave = null },
        )
    }

    // Reconstrói um MovieItem completo: usa o do cache (tem embedId/backdrop/overview)
    // quando existir; senão monta um stub mínimo a partir da entidade salva.
    fun rebuild(tmdbId: Int, type: MediaType, title: String, posterUrl: String, year: String): MovieItem =
        movieCache[cacheKey(tmdbId, type)] ?: MovieItem(
            tmdbId = tmdbId,
            embedId = "",
            title = title,
            overview = "",
            posterUrl = posterUrl,
            backdropUrl = "",
            year = year,
            rating = 0.0,
            type = type,
        )

    fun typeOf(raw: String): MediaType =
        runCatching { MediaType.valueOf(raw) }.getOrDefault(MediaType.MOVIE)

    continueOptions?.let { h ->
        val item = rebuild(h.tmdbId, typeOf(h.type), h.title, h.posterUrl, "")
        com.joabtv.app.ui.common.ContinueOptionsDialog(
            title = h.title, episode = h.lastEpisode,
            imageUrl = recentArtwork[com.joabtv.app.data.local.posterKey(item)]?.imageUrl.orEmpty().ifBlank { item.backdropUrl },
            canMark = h.type != MediaType.SERIES.name || Regex("T\\d+:E\\d+", RegexOption.IGNORE_CASE).matches(h.lastEpisode),
            onDetails = { continueOptions = null; onItemClick(item) },
            onMark = { continueOptions = null; vm.completeContinue(h) },
            onRemove = { continueOptions = null; pendingRemove = h },
            onDismiss = { continueOptions = null },
        )
    }

    // Com um status do Simkl escolhido a base é a biblioteca dele. Sem status são os Salvos de sempre.
    val base = remember(watchlist, simkl, status) {
        if (status.isBlank()) watchlist else simkl.filter { it.first == status }.map { it.second }
    }
    val hasBothTypes = remember(base) {
        base.any { it.type == "MOVIE" } && base.any { it.type == "SERIES" }
    }
    val saved = remember(base, filter) {
        if (filter.isBlank()) base else base.filter { it.type == filter }
    }

    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background),
    ) {
        com.joabtv.app.ui.common.PageHeader(
            title = "Minha Lista",
            sub = if (watchlist.isEmpty() && recent.isEmpty()) null else "${watchlist.size} salvos  ·  ${recent.size} em andamento",
        )
        val pad = com.joabtv.app.ui.common.pagePadding()
        val config = androidx.compose.ui.platform.LocalConfiguration.current
        val availableWidth = config.screenWidthDp - if (config.screenWidthDp >= 600 && config.screenHeightDp >= 480) tabletRailWidth().value.toInt() else 0
        val perRow = com.joabtv.app.ui.common.posterColumns(availableWidth, config.fontScale)

        if (watchlist.isEmpty() && recent.isEmpty() && simkl.isEmpty()) {
            // Estado vazio premium centralizado.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                com.joabtv.app.ui.common.JoabEmptyState(
                    icon = androidx.compose.material.icons.Icons.Default.BookmarkBorder,
                    title = "Sua lista está vazia",
                    message = "Salve filmes e séries no detalhe para vê-los aqui. Os títulos que você começar a assistir aparecem em \"Continuar assistindo\".",
                )
            }
            return@Column
        }

        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            // ── (C) Continuar assistindo — rail horizontal ───────────────────
            if (recent.isNotEmpty()) {
                item {
                    com.joabtv.app.ui.common.SectionHeader(
                        title = "Continuar assistindo",
                        action = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Segure para opções", color = com.joabtv.app.ui.theme.TextTertiary, fontSize = 12.sp)
                                CountPill(recent.size)
                            }
                        },
                    )
                }
                item {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = pad),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(
                            recent,
                            key = { "${it.tmdbId}:${it.type}" },
                        ) { h ->
                            val pct = if (h.durationMs > 0L)
                                (h.positionMs.toFloat() / h.durationMs).coerceIn(0f, 1f) else null
                            val item = rebuild(h.tmdbId, typeOf(h.type), h.title, h.posterUrl, "")
                            com.joabtv.app.ui.common.ContinueCard(
                                item = item,
                                onClick = { onItemClick(item) },
                                artwork = recentArtwork[com.joabtv.app.data.local.posterKey(item)],
                                remaining = if (h.durationMs > h.positionMs) ((h.durationMs - h.positionMs + 59_999) / 60_000).toInt() else null,
                                episode = h.lastEpisode,
                                progress = pct,
                                onLongClick = { continueOptions = h },
                            )
                        }
                    }
                }
            }

            // ── (B) Minha Lista — grid 3 colunas ─────────────────────────────
            item {
                com.joabtv.app.ui.common.SectionHeader(
                    title = com.joabtv.app.data.remote.SimklLibrary.STATUSES.firstOrNull { it.first == status }?.second ?: "Salvos",
                    eyebrow = if (status.isBlank()) "Minha Lista" else "Simkl",
                    action = { CountPill(base.size) },
                )
            }
            if (statuses.isNotEmpty()) {
                item {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(start = pad, end = pad, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { com.joabtv.app.ui.common.FilterChipPill("Salvos", status.isBlank(), onClick = { status = ""; filter = "" }) }
                        items(statuses, key = { it.first }) { s ->
                            com.joabtv.app.ui.common.FilterChipPill("${s.second} (${simklCounts[s.first]})", status == s.first, onClick = { status = s.first; filter = "" })
                        }
                    }
                }
            }
            // Filtro só aparece quando há os dois tipos, senão é chip inútil na tela.
            if (hasBothTypes) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = pad, end = pad, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        com.joabtv.app.ui.common.FilterChipPill("Tudo", filter.isBlank(), onClick = { filter = "" })
                        com.joabtv.app.ui.common.FilterChipPill("Filmes", filter == "MOVIE", onClick = { filter = "MOVIE" })
                        com.joabtv.app.ui.common.FilterChipPill("Séries", filter == "SERIES", onClick = { filter = "SERIES" })
                    }
                }
            }
            if (saved.isEmpty()) {
                item {
                    EmptySavedHint(
                        if (watchlist.isEmpty())
                            "Nada salvo ainda. Abra um título e toque no marcador para guardá-lo aqui."
                        else
                            "Nenhum título salvo nesse filtro."
                    )
                }
            }
            // Linhas de 3 colunas dentro da LazyColumn (evita aninhar grid rolável).
            val rows = saved.chunked(perRow)
            items(rows) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    row.forEach { w ->
                        val item = rebuild(w.tmdbId, typeOf(w.type), w.title, w.posterUrl, w.year)
                        com.joabtv.app.ui.common.PosterCard(
                            item = item,
                            onClick = { onItemClick(item) },
                            modifier = Modifier.weight(1f),
                            screen = com.joabtv.app.data.poster.PosterLook.LIBRARY,
                            badge = if (w.type == "MOVIE" && w.tmdbId in watchedMovies) "Assistido" else null,
                            // Segurar tira da lista, menos na biblioteca do Simkl, onde o status muda no próprio Simkl.
                            onLongClick = { if (status.isBlank()) pendingUnsave = w },
                        )
                    }
                    // Preenche colunas faltantes p/ manter o alinhamento da última linha.
                    repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/** Contador da seção (pílula discreta ao lado do título). */
@Composable
private fun CountPill(count: Int) {
    Text(
        if (count == 1) "1 título" else "$count títulos",
        color = com.joabtv.app.ui.theme.TextTertiary,
        fontSize = 13.sp,
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
            .background(androidx.compose.ui.graphics.Color(0x0DFFFFFF))
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

/** Aviso dentro da seção "Salvos" quando ela está vazia (evita meia tela em branco). */
@Composable
private fun EmptySavedHint(message: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = com.joabtv.app.ui.common.pagePadding())
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .background(androidx.compose.ui.graphics.Color(0x08FFFFFF))
            .border(
                1.dp,
                com.joabtv.app.ui.theme.Border,
                androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 18.dp, vertical = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            message,
            color = com.joabtv.app.ui.theme.TextTertiary,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** Diálogo de confirmação de remoção (mesmo visual nas duas seções). */
@Composable
private fun ConfirmRemoveDialog(
    title: String,
    body: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Remover", color = com.joabtv.app.ui.theme.LiveRed)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** "Faltam 42 min" a partir do progresso salvo. null quando não há duração conhecida. */
private fun remainingLabel(positionMs: Long, durationMs: Long): String? {
    if (durationMs <= 0L || positionMs <= 0L) return null
    val left = ((durationMs - positionMs) / 60_000L).toInt()
    return when {
        left <= 0 -> "Quase no fim"
        left < 60 -> "Faltam $left min"
        else -> "Faltam ${left / 60}h ${left % 60}min"
    }
}
