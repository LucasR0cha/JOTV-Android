package com.joabtv.app.ui.movies

import android.view.KeyEvent
import androidx.core.view.doOnLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.UnrecognizedInputFormatException
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.joabtv.app.data.local.SubLangs
import com.joabtv.app.data.remote.AdaptivePlayback
import com.joabtv.app.data.remote.adaptivePlayback
import com.joabtv.app.data.remote.needsAdaptiveProbe
import com.joabtv.app.data.remote.authOnlyAt
import com.joabtv.app.data.remote.playbackHeaders
import com.joabtv.app.data.remote.playbackHttpClient
import com.joabtv.app.data.remote.resolveAdaptivePlayback
import com.joabtv.app.data.torrent.TorrentMagnet
import com.joabtv.app.data.torrent.Torrents
import com.joabtv.app.ui.common.ImmersiveFullscreen
import com.joabtv.app.ui.common.KeepScreenOn
import com.joabtv.app.ui.theme.*
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.snapshotFlow

import com.joabtv.app.data.remote.SourceFacts
import com.joabtv.app.data.remote.durationMismatch
import com.joabtv.app.data.remote.isNotice
import com.joabtv.app.data.remote.heightLabel
import com.joabtv.app.data.remote.videoRank
import com.joabtv.app.data.remote.langOf
import com.joabtv.app.data.remote.bestIndex

/** Uma fonte do filme/episódio p/ o seletor dentro do player (trocar fonte mantendo o tempo). */
data class MoviePlayerSource(
    val label: String,
    val url: String,
    /** Addon de origem (nome do manifest), mostrado no seletor e no player. */
    val addon: String = "",
    val stream: com.joabtv.app.data.remote.StremioStream? = null,
)

/** Nome amigável de uma faixa de áudio (label do stream → idioma → "Faixa N"). */
@OptIn(UnstableApi::class)
private fun audioTrackLabel(group: androidx.media3.common.Tracks.Group, index: Int): String {
    val f = runCatching { group.mediaTrackGroup.getFormat(0) }.getOrNull()
    val lang = f?.language?.lowercase()
    val byLang = when {
        lang == null -> null
        lang.startsWith("pt") -> "Português"
        lang.startsWith("en") -> "Inglês"
        lang.startsWith("es") -> "Espanhol"
        else -> lang.uppercase()
    }
    return f?.label ?: byLang ?: "Faixa ${index + 1}"
}

/**
 * Caminho de dados do player, com o DNS do app, os cabeçalhos da fonte e arquivos locais. A senha dos cabeçalhos é do servidor de
 * [url]. [metered] põe os bytes na conta da velocidade da tela. A leitura do índice de legendas (embeddedSubs) usa o mesmo caminho,
 * fora dessa conta.
 */
@OptIn(UnstableApi::class)
private fun dataSourceFactory(
    context: android.content.Context, headers: Map<String, String> = emptyMap(), url: String = "", metered: Boolean = true,
): androidx.media3.datasource.DataSource.Factory {
    // O torrent local tem cliente próprio. As fontes remotas usam o DNS do app.
    val calls = object : okhttp3.Call.Factory {
        override fun newCall(request: okhttp3.Request) =
            (if (request.url.host == "127.0.0.1") localMediaClient else vodMediaClient).newCall(request)
    }
    val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(calls.authOnlyAt(url))
        .setDefaultRequestProperties(playbackHeaders(headers))
    if (metered) http.setTransferListener(MediaSpeed.listener)
    // DefaultDataSource delega file://, content:// e asset:// para as fontes locais.
    return androidx.media3.datasource.DefaultDataSource.Factory(context, http)
}

/**
 * Fonte de mídia com o DNS do app, os cabeçalhos da fonte e arquivos locais. [audioOnly] é o tocador do som de outra
 * fonte, que guarda só o som do arquivo (audioOnlyExtractors). Com [cache] o que já tocou fica no disco da sessão (PlayCache).
 */
@OptIn(UnstableApi::class)
private fun mediaSourceFactory(
    context: android.content.Context, headers: Map<String, String> = emptyMap(), url: String = "", audioOnly: Boolean = false,
    cache: androidx.media3.datasource.cache.Cache? = null,
): DefaultMediaSourceFactory {
    val data = withPlayCache(dataSourceFactory(context, headers, url), cache)
    return (if (audioOnly) DefaultMediaSourceFactory(data, audioOnlyExtractors()) else DefaultMediaSourceFactory(data))
        .setLoadErrorHandlingPolicy(SilentLinkPolicy)
}

/**
 * Leitura pelo cache da sessão, com a rede embaixo (os cabeçalhos e a conta de velocidade ficam nela). Erro do disco
 * manda a leitura direto para a rede. Sem [cache] devolve a rede como está.
 */
@OptIn(UnstableApi::class)
private fun withPlayCache(
    upstream: androidx.media3.datasource.DataSource.Factory, cache: androidx.media3.datasource.cache.Cache?,
): androidx.media3.datasource.DataSource.Factory = if (cache == null) upstream
    else androidx.media3.datasource.cache.CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
        .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

/** Nome curto da fonte para avisos ("FrostStream · Servidor Neon · Dublado"). */
private fun extName(src: MoviePlayerSource, title: String) =
    parseSourceLabel(src.label, src.addon, sourceQualityRank(src.label), title)
        .let { listOf(it.addon, it.server, it.language) }.filter { it.isNotBlank() }.joinToString(" · ")

// Link remoto (direto ou do debrid). O torrent passa pelo 127.0.0.1 e usa o localMediaClient, que espera mais.
// Antes eram 65 s de espera aqui, e o ExoPlayer ainda tentava de novo, então um link mudo ficava minutos em 0 KB/s.
private val vodMediaClient by lazy {
    playbackHttpClient.newBuilder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()
}

/**
 * Link que aceita a conexão e não manda nenhum byte até o prazo de leitura acabar não ganha outra tentativa.
 * O erro sobe na hora, e o player passa para a próxima fonte ou mostra a tela de erro. Queda no meio do vídeo
 * (já veio byte) continua com as tentativas de sempre.
 */
@OptIn(UnstableApi::class)
private object SilentLinkPolicy : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val silent = info.loadEventInfo.bytesLoaded == 0L &&
            generateSequence(info.exception as Throwable?) { it.cause }.take(6).any { it is java.net.SocketTimeoutException }
        return if (silent) androidx.media3.common.C.TIME_UNSET else super.getRetryDelayMsFor(info)
    }
}

/** Marca de fonte testada nesta abertura. Tocou ganha de não carregou quando a versão tem mais de um link. */
internal fun testedNoteOf(urls: List<String>, tried: Set<String>, played: Set<String>, wrong: Set<String>): String = when {
    urls.any { it in wrong } -> "Testada · era de outro título"
    urls.any { it in played } -> "Testada · tocou"
    urls.any { it in tried } -> "Testada · não carregou"
    else -> ""
}

/** O ExoPlayer não reconheceu o arquivo. Pode ser HLS ou DASH num link sem extensão, e aí vale olhar o começo dele. */
internal fun unknownFormat(error: androidx.media3.common.PlaybackException) =
    error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
        error.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED

private val localMediaClient by lazy {
    com.joabtv.app.data.remote.AppDns.mediaClient.newBuilder().readTimeout(150, java.util.concurrent.TimeUnit.SECONDS).build()
}

/** Magnet vira o endereço local do motor P2P na hora de tocar, a fonte guardada continua sendo o magnet. */
private fun mediaItemFor(context: android.content.Context, url: String): MediaItem {
    val play = if (TorrentMagnet.isMagnet(url)) Torrents.get(context).playUrl(url) else url
    val b = MediaItem.Builder().setUri(play)
    if (play.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
    return b.build()
}

@OptIn(UnstableApi::class)
@Composable
fun MoviePlayerScreen(
    embedUrl: String,
    title: String,
    onBack: () -> Unit,
    tmdbId: Int = 0,
    type: String = "MOVIE",
    posterUrl: String = "",
    lastEpisode: String = "",
    startPositionMs: Long = 0,
    backdropUrl: String = "",
    season: Int = 0,
    episode: Int = 0,
    episodeTotal: Int = 0,
    sources: List<MoviePlayerSource> = emptyList(),
    television: Boolean = com.joabtv.app.ui.common.LocalIsTv.current,
    manual: Boolean = false,
    movieDetailState: kotlinx.coroutines.flow.StateFlow<MovieDetailViewModel.UiState>? = null,
    progressVm: PlayerProgressViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
    episodeVm: EpisodePlayerViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
) {
    ImmersiveFullscreen()
    KeepScreenOn()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Estado e regra do player moram na sessão. A função de tela ficou pequena e o Android volta
    // a compilar o código (antes passava do limite de instruções e rodava interpretado).
    val forceTv = television
    val s = remember {
        PlayerSession(
            context, scope, progressVm, episodeVm,
            embedUrl, title, tmdbId, type, posterUrl, lastEpisode, startPositionMs,
            backdropUrl, season, episode, episodeTotal, sources,
            forceTv = forceTv,
            manual = manual,
        )
    }
    SideEffect { s.isTv = forceTv }
    // Celular abre o player deitado, sozinho. SENSOR_LANDSCAPE vale mesmo com a rotação automática do sistema desligada.
    // O botão de girar do player devolve ao automático, e ao sair a tela volta ao automático (PlayerPlaybackEffects).
    LaunchedEffect(Unit) {
        if (!forceTv) (context as? android.app.Activity)?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    s.onBack = onBack
    LaunchedEffect(movieDetailState) {
        movieDetailState?.collect { state ->
            s.mergeSources(state.stremioStreams.map { MoviePlayerSource(it.label, it.url, it.addon, it) })
        }
    }
    PlayerSourceEffects(s)
    PlayerPlaybackEffects(s)
    PlayerScreenContent(s)
}

/** Efeitos de carga (fontes, legendas, logo, cast). */
@OptIn(UnstableApi::class)
@Composable
private fun PlayerSourceEffects(s: PlayerSession) = with(s) {
    LaunchedEffect(tmdbId, curSeason) {
        // Re-resolve a contagem de episódios da temporada ATUAL (muda ao trocar de temporada).
        if (type == "SERIES" && curSeason > 0) {
            epTotal = episodeVm.seasonEpisodeCount(tmdbId, curSeason)
        }
    }
    LaunchedEffect(tmdbId, type) {
        if (type == "SERIES") numSeasons = episodeVm.seasonCount(tmdbId)
    }
    LaunchedEffect(tmdbId, type) { if (type != "SERIES") runtimeMin = episodeVm.movieRuntime(tmdbId) }
    LaunchedEffect(tmdbId, type) {
        // Logo: TMDB (PT-BR) principal; metahub como fallback.
        val tmdbLogo = runCatching { episodeVm.tmdbLogoUrl(tmdbId, type) }.getOrDefault("")
        if (tmdbLogo.isNotBlank()) logoUrl = tmdbLogo
        val imdb = episodeVm.imdbId(tmdbId, type) ?: return@LaunchedEffect
        if (logoUrl.isBlank()) logoUrl = "https://images.metahub.space/logo/medium/$imdb/img"
        metaBg = "https://images.metahub.space/background/medium/$imdb/img"
    }


    // Legendas externas do episódio ou filme atual. Episódio novo solta a legenda externa do
    // anterior (ela não serve no outro) e devolve a escolha para o automático.
    LaunchedEffect(tmdbId, type, curSeason, curEpisode) {
        selectedSubUrl = null
        subPicked = false
        baseExternalSubs = runCatching { episodeVm.subtitlesFor(tmdbId, type, curSeason, curEpisode) }.getOrDefault(emptyList())
    }
    LaunchedEffect(baseExternalSubs, currentSources, currentSourceIdx) {
        val selected = currentSources.getOrNull(currentSourceIdx)?.stream?.subtitles.orEmpty()
        val wasPlugin = externalSubs.firstOrNull { it.url == selectedSubUrl }?.let { it !in baseExternalSubs } == true
        externalSubs = (selected + baseExternalSubs).distinctBy { it.url }
        if (wasPlugin && externalSubs.none { it.url == selectedSubUrl }) { selectedSubUrl = null; subPicked = false }
        pickAutoSub()
    }
    val selectedSubtitleHeaders = externalSubs.firstOrNull { it.url == selectedSubUrl }?.headers.orEmpty()
    LaunchedEffect(selectedSubUrl, selectedSubtitleHeaders) {
        externalCues = emptyList()
        val u = selectedSubUrl ?: return@LaunchedEffect
        externalCues = episodeVm.subtitleCues(u, selectedSubtitleHeaders)
        if (externalCues.isEmpty() && selectedSubUrl == u) toastMsg = "Não deu para carregar essa legenda"
    }
    // Sincronia da legenda de fora. Zera a cada legenda ou vídeo novo, e depois entra o ajuste salvo ou a conta sozinha.
    // O par entra na chave porque a lista de fontes pode chegar depois das falas (Continuar assistindo).
    LaunchedEffect(externalCues, streamUrl, currentSubPair()) { subFitAuto() }
    // Legenda externa é desenhada pelo próprio player (ver externalCues), então trocar de
    // legenda não recarrega o vídeo.
    val activeStreamHeaders = (currentSources.getOrNull(currentSourceIdx)?.takeIf { it.url == streamUrl } ?: currentSources.firstOrNull { it.url == streamUrl })?.stream?.headers.orEmpty()
    LaunchedEffect(tmdbId, curSeason, curEpisode, duration) {
        if (duration > 0L && !notice) {
            skipSegs = episodeVm.skipSegments(tmdbId, title, type, curSeason, curEpisode, duration.toDouble() / 1000.0)
            if (skipSegs?.postCredits?.end?.let { position < it } == true) { showNextPrompt = false; nextPromptEp = -1 }
        }
    }
    DisposableEffect(Unit) { onDispose { usenetPlayback?.close(); usenetPlayback = null } }
    LaunchedEffect(streamUrl, activeStreamHeaders, reloadToken) {
        val url = streamUrl ?: return@LaunchedEffect
        // Cache da sessão em disco. Abre na primeira fonte e vale até sair do player.
        val cache = playCache()
        triedUrls += url
        // Outro vídeo tem outro tempo. O que o ajuste sozinho ouviu do anterior não serve mais.
        mainEnvelope.clear(); mainEnvelope.wantPcm = false; stopAutoSync()
        // O vídeo pelo motor NNTP do app fica sem a pista da legenda. Uma segunda leitura no fim do arquivo
        // atrapalharia a antecipação do que está tocando.
        mainData = null
        debridStatus = null
        movieStarted = false
        movieErrored = false
        failReason = null
        readyUrl = null
        playVia = ""
        var play = url
        usenetPlayback?.close(); usenetPlayback = null
        // Usenet direto no provedor da pessoa, pelo motor NNTP do app (sem debrid).
        if (com.joabtv.app.data.usenet.UsenetSources.isNntp(url)) {
            switching = true
            // Cópias da mesma versão (de outros indexadores) que já caíram nesta fonte. Em fonte nova a conta zera.
            if (usenetSkip?.first != url) usenetSkip = null
            val skip = usenetSkip?.second ?: 0
            debridStatus = if (skip > 0) "NNTP · abrindo a cópia de outro indexador" else "NNTP · baixando o NZB"
            val opened = runCatching { episodeVm.openUsenet(url, curSeason, curEpisode.takeIf { type == "SERIES" }, skip) }
            debridStatus = null
            if (streamUrl != url) { opened.getOrNull()?.close(); return@LaunchedEffect }
            val pb = opened.getOrNull()
            if (pb == null) {
                toastMsg = opened.exceptionOrNull()?.message ?: "Não foi possível abrir no provedor Usenet"
                failReason = toastMsg
                movieErrored = true
                return@LaunchedEffect
            }
            usenetPlayback = pb; playVia = "nntp"
            val factory = androidx.media3.datasource.DataSource.Factory {
                com.joabtv.app.data.usenet.UsenetDataSource(pb.media).apply { addTransferListener(MediaSpeed.listener) }
            }
            // O NNTP fica fora do cache da sessão nesta versão (motivo usenet), pois esse caminho nunca rodou de verdade.
            val seq = ++playSeq
            val nntpUri = "usenet://play/" + android.net.Uri.encode(pb.media.name)
            val nntpSkip = com.joabtv.app.ui.common.playCacheSkip(nntpUri, null)
            if (cache != null && nntpSkip.isNotEmpty()) com.joabtv.app.ui.common.PlayCache.log("fonte fora motivo=$nntpSkip")
            val nntpCache = cache?.takeIf { nntpSkip.isEmpty() }
            val nntpItem = MediaItem.Builder().setUri(nntpUri)
                .apply { if (nntpCache != null) setCustomCacheKey(com.joabtv.app.ui.common.playCacheKey(seq, nntpUri)) }.build()
            seekClock.reset()
            exoPlayer.setMediaSource(androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(withPlayCache(factory, nntpCache))
                .createMediaSource(nntpItem))
            exoPlayer.prepare()
            if (!didSeek && pendingSeekMs > 0) { exoPlayer.seekTo(pendingSeekMs); didSeek = true }
            return@LaunchedEffect
        }
        val nzb = currentSources.firstOrNull { it.url == url }?.stream?.nzbUrl?.takeIf { it.isNotBlank() }
            ?: com.joabtv.app.data.remote.nzbLink(url)
        if (nzb != null) {
            debridStatus = "TorBox · preparando o vídeo do NZB"
            val result = episodeVm.debridResolveUsenet(nzb, curSeason, curEpisode)
            debridStatus = null
            if (result is com.joabtv.app.data.debrid.DebridResolve.Ok) { play = result.url; playVia = "debrid" }
            else {
                toastMsg = (result as? com.joabtv.app.data.debrid.DebridResolve.Failed)?.message ?: "O TorBox ainda não tem esse NZB pronto"
                movieErrored = true
                return@LaunchedEffect
            }
        }
        if (TorrentMagnet.isMagnet(url)) {
            // Com conta de debrid, o torrent vira link direto. Sem cache no serviço, toca por P2P.
            val service = episodeVm.debridLabel()
            val r = if (service != null) {
                switching = true
                debridStatus = "$service · preparando o link"
                episodeVm.debridResolve(url, curSeason, curEpisode)
            } else null
            debridStatus = null
            if (streamUrl != url) return@LaunchedEffect
            if (r is com.joabtv.app.data.debrid.DebridResolve.Ok) {
                play = r.url; playVia = "debrid"
            } else {
                playVia = "p2p"
                when (r) {
                    is com.joabtv.app.data.debrid.DebridResolve.NotCached -> toastMsg = "$service não tem esse arquivo pronto. Tocando por P2P."
                    is com.joabtv.app.data.debrid.DebridResolve.Failed -> toastMsg = "${r.message}. Tocando por P2P."
                    else -> Unit
                }
            }
        }
        try {
            val playbackHeaders = if (play == url) activeStreamHeaders else emptyMap()
            // Na primeira abertura o link vai direto para o ExoPlayer. A recuperação reutiliza a playlist que encontrou.
            val recovery = adaptiveRetry?.takeIf { it.first == play }?.second
            adaptiveRetry = null
            adaptiveTried = recovery != null
            val mime = recovery?.mimeType ?: sniffedMime[play]
            playingUri = play; playingHeaders = playbackHeaders
            val base = mediaItemFor(context, recovery?.url ?: play).buildUpon().apply { if (mime != null) setMimeType(mime) }.build()
            // Só arquivo direto remoto entra no cache da sessão, com chave nova a cada abertura (link refeito não mistura bytes).
            val seq = ++playSeq
            val target = base.localConfiguration?.uri?.toString().orEmpty()
            val skip = com.joabtv.app.ui.common.playCacheSkip(target, mime)
            if (cache != null && skip.isNotEmpty()) com.joabtv.app.ui.common.PlayCache.log("fonte fora motivo=$skip")
            val sourceCache = cache?.takeIf { skip.isEmpty() }
            val item = if (sourceCache == null) base
                else base.buildUpon().setCustomCacheKey(com.joabtv.app.ui.common.playCacheKey(seq, target)).build()
            // Arquivo direto. O ajuste sozinho lê os horários da legenda embutida dele pelo mesmo caminho de dados.
            if (mime == null) item.localConfiguration?.uri?.let { mainData = dataSourceFactory(context, playbackHeaders, play, metered = false) to it }
            seekClock.reset()
            exoPlayer.setMediaSource(mediaSourceFactory(context, playbackHeaders, play, cache = sourceCache).createMediaSource(item))
            exoPlayer.prepare()
            if (!didSeek && pendingSeekMs > 0) { exoPlayer.seekTo(pendingSeekMs); didSeek = true }
            // Transmitindo: mantém o player local MUDO (o Cast recebe a fonte em efeito próprio).
            if (casting) exoPlayer.playWhenReady = false
        } catch (_: com.joabtv.app.data.torrent.TorrentUnavailable) {
            // Sem o motor de torrent neste aparelho a fonte magnet não abre. Segue pelo caminho de erro, que tenta a próxima.
            toastMsg = "Este aparelho não toca torrent. Tentando outra fonte."
            movieErrored = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            toastMsg = "Não foi possível abrir essa fonte"
            movieErrored = true
        }
    }

    // Listener: play/pause + buffering + duração + faixas (áudio/legenda)
    DisposableEffect(exoPlayer) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            // O play voltou, aplica a melhoria que a pessoa pediu com o vídeo parado.
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { paused = !playWhenReady; if (playWhenReady) resumeEffects() }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                // Um play do sistema com a fonte ainda abrindo prepara a lista vazia e também chega aqui. Isso não é fim de vídeo.
                val ended = state == Player.STATE_ENDED && exoPlayer.mediaItemCount > 0
                // Com o ponto salvo depois do fim do arquivo, o player acaba sem avisar que abriu.
                val opened = !movieStarted && (state == Player.STATE_READY || ended)
                // Lista que ainda cresce (HLS ao vivo) começa pequena, então a duração dela não prova nada.
                if (opened) notice = !exoPlayer.isCurrentMediaItemDynamic && isNotice(exoPlayer.duration, pendingSeekMs, if (type == "SERIES") 0 else runtimeMin)
                if (state == Player.STATE_READY || opened) {
                    duration = exoPlayer.duration.coerceAtLeast(0L); movieStarted = true
                    readyUrl = streamUrl
                    if (!notice) streamUrl?.let { playedUrls += it }
                    switching = false // novo episódio no ar, tira o loading da troca
                }
                // O ponto salvo é do título. No vídeo de aviso, e no que acaba antes dele, começa do zero.
                if (opened && pendingSeekMs > 0 && (notice || (duration > 0 && pendingSeekMs >= duration))) exoPlayer.seekTo(0)
                else if (ended) playbackEnded = true
            }
            // Linha seek do registro do PlayCache. Sai também com o cache desligado, para comparar.
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK)
                    seekClock.seek(old.positionMs, new.positionMs, android.os.SystemClock.elapsedRealtime())?.let(com.joabtv.app.ui.common.PlayCache::log)
            }
            override fun onRenderedFirstFrame() {
                seekClock.frame(android.os.SystemClock.elapsedRealtime())?.let(com.joabtv.app.ui.common.PlayCache::log)
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // Falha da melhoria de imagem não é falha da fonte. Desliga a melhoria e segue do mesmo ponto.
                if (handleImageEffectError(error)) return
                // Com o som de outra fonte, o som do vídeo só volta para o ajuste sozinho ouvir. Se ele não abrir junto
                // com o de fora, a fonte não falhou. O vídeo segue sem ele.
                if (extSync?.mainAudioFailed(error) == true) return
                val uri = playingUri
                if (uri != null && !movieStarted && !adaptiveTried && needsAdaptiveProbe(uri)) {
                    val causes = generateSequence(error.cause) { it.cause }.take(8).toList()
                    val notFound = causes.filterIsInstance<HttpDataSource.InvalidResponseCodeException>().any { it.responseCode == 404 }
                    if (unknownFormat(error) || notFound) {
                        adaptiveTried = true
                        val headers = playingHeaders
                        val token = reloadToken
                        val source = streamUrl
                        val destination = causes.filterIsInstance<UnrecognizedInputFormatException>().firstOrNull()?.uri
                        scope.launch {
                            // Se o próprio ExoPlayer já chegou à playlist, aproveita o endereço que respondeu.
                            val recovery = destination?.let { adaptivePlayback(uri, it.toString(), headers) }
                                ?: resolveAdaptivePlayback(uri, headers)
                            if (token != reloadToken || playingUri != uri || streamUrl != source) return@launch
                            if (recovery != null) {
                                sniffedMime[uri] = recovery.mimeType
                                adaptiveRetry = uri to recovery
                                pendingSeekMs = maxOf(pendingSeekMs, position); didSeek = false
                                reloadToken++
                            } else movieErrored = true
                        }
                        return
                    }
                }
                // Fonte NNTP que abriu e caiu na leitura. O erro do motor vem embrulhado no do player, então sobe a cadeia até achá-lo.
                if (playVia == "nntp") {
                    failReason = generateSequence(error.cause) { it.cause }
                        .filterIsInstance<com.joabtv.app.data.usenet.UsenetException>().firstOrNull()?.message
                    // A mesma versão em outro indexador entra antes de a fonte ser dada por perdida, do ponto em que o vídeo estava.
                    val pb = usenetPlayback
                    val url = streamUrl
                    if (pb != null && url != null && pb.alt + 1 < pb.alts) {
                        usenetSkip = url to pb.alt + 1
                        toastMsg = (failReason?.let { "$it. Tentando" } ?: "Essa cópia falhou. Tentando") + " a de outro indexador."
                        // O ponto atual manda (a pessoa pode ter voltado no filme). Sem posição ainda, fica o da abertura.
                        pendingSeekMs = if (position > 0) position else pendingSeekMs; didSeek = false
                        reloadToken++
                        return
                    }
                }
                movieErrored = true // fonte direta falhou → tenta a próxima
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // HDR liga e desliga a melhoria sozinho, sem mexer na escolha do perfil.
                val videoGroup = tracks.groups.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO && it.isSelected }
                val videoFormat = videoGroup?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { i -> g.getTrackFormat(i) } }
                hdrVideo = isHdr(videoFormat ?: exoPlayer.videoFormat); syncImageEffect()
                audioGroups = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO && it.length > 0 }
                textGroups = tracks.groups.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT && it.length > 0 }
                // Faixas novas (episódio ou fonte trocados). Com a legenda ligada no perfil, liga a
                // do idioma escolhido. Escolha à mão no vídeo atual não é desfeita.
                pickAutoSub()
            }
            // Resolução real do que está tocando (ex "1080p") — mostrada junto da fonte.
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                // Com o Upscaler ligado o tamanho informado é o da saída ampliada. O rótulo mostra o do arquivo.
                val original = if (upscaleLive) exoPlayer.videoFormat else null
                videoQualityLabel = if (original != null && original.height > 0) videoResolutionLabel(original.width, original.height)
                else videoResolutionLabel(size.width, size.height)
            }
            // O Upscaler decide até onde ampliar pelo tamanho da tela. Sem Upscaler esta função não faz nada.
            override fun onSurfaceSizeChanged(width: Int, height: Int) {
                if (imageEnhance.upscaler != ImageUpscaler.OFF) syncImageEffect()
            }
        }
        // Queda de quadro depois de ligar a melhoria de imagem desliga a melhoria (aparelho que não aguenta).
        val drops = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                watchImageDrops(droppedFrames)
            }
        }
        syncImageEffect() // o perfil pode ter a melhoria ligada desde a última vez
        exoPlayer.addListener(l); exoPlayer.addAnalyticsListener(drops)
        onDispose { exoPlayer.removeListener(l); exoPlayer.removeAnalyticsListener(drops) }
    }

    DisposableEffect(castPlayer, streamUrl) {
        val cp = castPlayer ?: return@DisposableEffect onDispose {}
        val listener = object : androidx.media3.cast.SessionAvailabilityListener {
            // Só alterna o flag; a fonte é enviada pelo efeito abaixo (LaunchedEffect casting).
            override fun onCastSessionAvailable() { casting = true }
            override fun onCastSessionUnavailable() {
                // Volta pro local no ponto onde a TV estava.
                val pos = runCatching { cp.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
                casting = false
                exoPlayer.seekTo(pos); exoPlayer.playWhenReady = true
            }
        }
        cp.setSessionAvailabilityListener(listener)
        onDispose { runCatching { cp.setSessionAvailabilityListener(null) } }
    }
    DisposableEffect(Unit) { onDispose { runCatching { castPlayer?.release() } } }

    // Envia a fonte atual pro Chromecast (ao iniciar cast OU ao trocar de fonte/episódio),
    // começando do ponto onde o local estava, e silencia o player local.
    LaunchedEffect(casting, streamUrl) {
        val cp = castPlayer ?: return@LaunchedEffect
        val src = streamUrl
        // Torrent só vai pro Chromecast pelo link do debrid. O motor P2P roda dentro deste aparelho.
        val nzb = currentSources.firstOrNull { it.url == src }?.stream?.nzbUrl?.takeIf { it.isNotBlank() } ?: src?.let { com.joabtv.app.data.remote.nzbLink(it) }
        val url = when {
            nzb != null -> episodeVm.usenetResolvedNow(nzb, curSeason, curEpisode)
            TorrentMagnet.isMagnet(src) -> src?.let { episodeVm.debridNow(it, curSeason, curEpisode) }
            else -> src
        }
        if (casting && (TorrentMagnet.isMagnet(src) || nzb != null) && url == null) {
            toastMsg = "Fonte P2P não vai pro Chromecast. Escolha outra fonte ou pare de transmitir."
            return@LaunchedEffect
        }
        if (casting && url != null) {
            val start = runCatching { exoPlayer.currentPosition }.getOrDefault(0L)
                .let { if (it > 0) it else pendingSeekMs }.coerceAtLeast(0L)
            val cb = MediaItem.Builder().setUri(url)
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(displayTitle).build())
            cb.setMimeType(if (url.contains(".m3u8")) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP4)
            cp.setMediaItem(cb.build(), start)
            cp.playWhenReady = true
            exoPlayer.playWhenReady = false
        }
    }

    // O som só se reajusta quando a pessoa para de mexer na sincronia (450 ms).
    LaunchedEffect(audioDelay) {
        delay(450)
        extSync?.setDelay(audioDelay)
        if (extUrl != null) saveExt()
    }
    // Transmitindo, o som vai pela TV. Desliga o da outra fonte.
    LaunchedEffect(casting) { if (casting) dropExt() }
    // Ao voltar ao título, religa o som da mesma fonte com o mesmo ajuste. As fontes podem
    // chegar aos poucos (série), por isso tenta de novo a cada lista nova.
    LaunchedEffect(readyUrl, currentSources) {
        if (extRestored || extUrl != null || readyUrl == null || casting || notice) return@LaunchedEffect
        val saved = progressVm.extAudio(extKey) ?: run { extRestored = true; return@LaunchedEffect }
        val s = currentSources.firstOrNull {
            it != currentSources.getOrNull(currentSourceIdx) && extBlock(it).isEmpty() && sourceSig(it, title) == saved.sig
        } ?: return@LaunchedEffect
        extRestored = true
        audioDelay = saved.delaySec
        setExt(s) { ok ->
            if (ok) toastMsg = "Som de ${extName(s, title)} de volta" +
                if (audioDelay != 0.0) " (${audioDelayLabel(audioDelay).lowercase()})" else ""
        }
    }

    // Some o HUD de gesto após 800ms parado
    LaunchedEffect(gestureHud) { if (gestureHud != null) { delay(800); gestureHud = null } }

}

/** Efeitos de reprodução (progresso, troca automática de fonte, fim do vídeo). */
@OptIn(UnstableApi::class)
@Composable
private fun PlayerPlaybackEffects(s: PlayerSession) = with(s) {
    LaunchedEffect(streamUrl) {
        var sinceSave = 0L
        var wasHeld = true // abrir já pausado não conta como pausa
        while (streamUrl != null) {
            val p = currentPlayer()
            position = if (p.playbackState == Player.STATE_ENDED) maxOf(p.currentPosition, duration, 1L) else p.currentPosition.coerceAtLeast(0L)
            duration = p.duration.coerceAtLeast(0L).let { if (it > 0) it else duration }
            isPlaying = p.isPlaying
            if (notice) { delay(500); continue }
            // Pular abertura e encerramento sozinho, só em série. Cada trecho uma vez (skipCurrentSegment anota a abertura e o
            // encerramento leva ao próximo episódio). Com a tela travada ou transmitindo, fica o botão de sempre.
            if (autoSkip && type == "SERIES" && movieStarted && isPlaying && !locked && !casting) {
                val seg = calculateActiveSegment(skipSegs, introMark, type, curEpisode, introSkippedEp, position)
                if (seg?.auto == true && skipCurrentSegment()) toastMsg = if (seg.isIntro) "Abertura pulada" else if (seg.isNext) "Encerramento pulado" else "Indo para a cena pós-créditos"
            }
            sinceSave += 500
            // A pausa grava na hora. Carregando ou no fim não grava, porque o ponto não anda e a hora nova passaria por cima do
            // que a pessoa viu depois em outro aparelho.
            val held = !p.playWhenReady
            if (position > 0 && ((held && !wasHeld) || (sinceSave >= 10_000 && (isPlaying || held)))) {
                saveNow(stopped = held)
                sinceSave = 0
            }
            wasHeld = held
            // VISTO ao passar de 90% da duração (série) — 1x por episódio.
            if (type == "SERIES" && curEpisode > 0 && duration > 0 &&
                position >= duration * 0.9 && markedWatchedEp != curEpisode
            ) {
                progressVm.markWatched(tmdbId, curSeason, curEpisode)
                markedWatchedEp = curEpisode
            }
            // AUTO-PLAY: aviso de próximo episódio só no ÚLTIMO 1 MINUTO (antes aparecia a 90%,
            // cedo demais em episódios longos).
            val waitingPostCredits = skipSegs?.postCredits?.end?.let { position < it } == true
            if (hasNextEpisode && duration > 60_000 && position >= duration - 60_000 && nextPromptEp != curEpisode && !waitingPostCredits) {
                nextPromptEp = curEpisode; promptIsSeason = false; nextCountdown = -1; showNextPrompt = true
            }
            // PRÉ-CARREGA o próximo (ou a próxima temporada) na METADE do episódio atual. Quando
            // o usuário aperta "Próximo", as fontes já estão na memória e a troca é instantânea.
            if (duration > 0 && position >= duration / 2 && prefetchedEp != curEpisode) {
                prefetchedEp = curEpisode
                when {
                    hasNextEpisode -> episodeVm.prefetchEpisode(tmdbId, curSeason, curEpisode + 1)
                    hasNextSeason -> episodeVm.prefetchEpisode(tmdbId, curSeason + 1, 1)
                }
            }
            // Último episódio da temporada com temporada seguinte → oferece a PRÓXIMA TEMPORADA
            // já nos créditos, não só quando o arquivo termina (muita fonte corta antes do fim).
            if (!hasNextEpisode && hasNextSeason && duration > 60_000 && !waitingPostCredits &&
                position >= duration - 60_000 && nextPromptEp != curEpisode
            ) {
                nextPromptEp = curEpisode; promptIsSeason = true; nextCountdown = -1; showNextPrompt = true
            }
            delay(500)
        }
    }
    // Trakt. Avisa quando começa a tocar e quando pausa, e "stop" ao sair (logo abaixo).
    LaunchedEffect(isPlaying, curSeason, curEpisode, duration > 0) {
        tell(if (isPlaying) "start" else "pause")
        // A cada 5 minutos tocando sem parar, salva o ponto nos serviços (pause e, 1,5 s depois, start).
        // Pausar, trocar de episódio ou sair cancela este efeito e o salvamento para junto.
        if (isPlaying && duration > 0) while (true) {
            delay(5 * 60_000L)
            tell("pause")
            delay(1_500L)
            tell("start")
        }
    }
    // Salva ao sair da tela do player. Usa `position` (último poll do currentPlayer, já
    // cast-aware) — NÃO exoPlayer.currentPosition: no onDispose o player já foi liberado
    // (ordem LIFO → release roda antes) e no Cast o player local está congelado.
    DisposableEffect(Unit) {
        onDispose {
            val pos = position.coerceAtLeast(0L)
            saveNow(pos, stopped = true)
            tell("stop", pos)
            // Ao sair do player, volta ao automático (caso o usuário tenha travado paisagem).
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        }
    }
    // Auto-hide dos controles. Vale também com o foco num botão da fileira (antes ficava para sempre), e cada seta entre os
    // botões recomeça a contagem. Pausado continua à vista.
    LaunchedEffect(controlsVisible, isPlaying, streamUrl, chipFocused, chipIdx) {
        if (controlsVisible && (isPlaying || streamUrl == null)) { delay(4500); controlsVisible = false; chipFocused = false }
    }

    // Pausa em background + SALVA o progresso no ON_STOP (app minimizado/morto pelo SO) — senão
    // perde até 10s (ou tudo, se o onDispose não rodar). Cobre o "perde a reprodução do seriado".
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var wasPlayingOnStop = false
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    wasPlayingOnStop = exoPlayer.playWhenReady
                    exoPlayer.playWhenReady = false
                    val pos = runCatching { currentPlayer().currentPosition }.getOrDefault(position).coerceAtLeast(0L)
                    saveNow(pos, stopped = true)
                }
                // Só retoma sozinho se já estava tocando ao sair, e sem Cast ativo (senão duplica
                // o áudio — a TV já está tocando e o player local tomaria o play também).
                androidx.lifecycle.Lifecycle.Event.ON_START -> if (wasPlayingOnStop && !casting) exoPlayer.playWhenReady = true
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    DisposableEffect(Unit) {
        onDispose {
            extSync?.release(); exoPlayer.release(); mediaSession.release(); ScrubThumbnailer.release()
            // Depois do release do player, o cache da sessão é fechado e apagado fora da tela.
            closePlayCache()
            // Saiu do player, o aparelho para de baixar e de compartilhar o torrent.
            Torrents.ifStarted()?.let { e -> Thread { e.stopAll() }.start() }
        }
    }

    // Registra o gatilho de PiP enquanto houver fonte tocando no ExoPlayer.
    DisposableEffect(streamUrl) {
        PipState.enter = if (streamUrl != null) ({ enterPip() }) else null
        onDispose { PipState.enter = null }
    }
    // A contagem só começa depois que o vídeo termina.
    LaunchedEffect(showNextPrompt, nextCountdown >= 0) {
        if (!showNextPrompt || nextCountdown < 0) return@LaunchedEffect
        while (nextCountdown > 0) { delay(1000); nextCountdown -= 1 }
        showNextPrompt = false
        if (promptIsSeason) goToNextSeason() else playNextEpisode()
    }
    // Fim da reprodução: série com próximo → mostra o card "Próximo episódio" (BOTÃO + contagem),
    // não avança/sai sozinho. Filme ou último episódio → salva e volta ao detalhe.
    LaunchedEffect(playbackEnded) {
        if (!playbackEnded) return@LaunchedEffect
        if (notice) { playbackEnded = false; onBack(); return@LaunchedEffect }
        position = maxOf(position, duration, 1L)
        duration = position
        val completedEpisode = if (type == "SERIES" && curEpisode > 0) "T$curSeason:E$curEpisode" else lastEpisode
        progressVm.complete(tmdbId, type, title, posterUrl, duration, completedEpisode, streamUrl ?: activeUrl, preferredAddon)
        playbackEnded = false
        when {
            // Tem próximo episódio na temporada → card "Próximo episódio".
            type == "SERIES" && hasNextEpisode -> { promptIsSeason = false; nextPromptEp = curEpisode; nextCountdown = 10; showNextPrompt = true }
            // Acabou a temporada e existe outra → card "Próxima temporada".
            type == "SERIES" && hasNextSeason -> { promptIsSeason = true; nextCountdown = 10; showNextPrompt = true }
            else -> onBack() // filme ou fim da série
        }
    }
    LaunchedEffect(Unit) {
        if (localPlayback || type != "SERIES" || tmdbId <= 0 || season <= 0 || episode <= 0) return@LaunchedEffect
        if (preferredAddon.isBlank()) preferredAddon = progressVm.lastAddon(tmdbId, type)
        fun merge(sources: List<MoviePlayerSource>, done: Boolean) {
            if (curSeason != season || curEpisode != episode) return
            mergeSources(sources)
            if (streamUrl != null) return
            val index = automaticIndex(currentSources, season, episode, preferUrl = resumeUrl, early = !done)
            if (index >= 0) applyMovieSource(index)
            else if (done) { switching = false; sourceFailed = true }
        }
        val cached = episodeVm.cachedEpisodeSources(tmdbId, season, episode)
        val all = cached ?: episodeVm.stremioEpisodeSourcesProgressive(tmdbId, season, episode) { merge(it, false) }
        merge(all, true)
    }

    LaunchedEffect(Unit) {
        if (startPositionMs > 0) return@LaunchedEffect
        val epKey = if (type == "SERIES" && episode > 0) "T$season:E$episode" else ""
        val salvo = progressVm.savedPosition(tmdbId, type, epKey)
        if (salvo <= 10_000) return@LaunchedEffect
        // Nada tocou ainda (senão seria o usuário já assistindo, não abertura).
        if (didSeek || position > 0) return@LaunchedEffect
        pendingSeekMs = salvo
        // Com a mídia já no player, aplica na hora. Sem ela (debrid e Usenet demoram a abrir) o pulo se perderia, porque o
        // setMediaSource volta ao zero, então quem aplica é a abertura da fonte, pelo pendingSeekMs.
        runCatching { if (exoPlayer.mediaItemCount > 0 && !notice) { exoPlayer.seekTo(salvo); didSeek = true } }
    }

    // Erro confirmado pode avançar imediatamente. Lentidão usa a espera do perfil.
    LaunchedEffect(movieErrored) {
        if (!movieErrored) return@LaunchedEffect
        movieErrored = false
        // switching solto junto, senão Próximo e Anterior ficam mudos depois que todas as fontes falharam.
        if (!nextMovieSource()) { switching = false; sourceFailed = true }
    }

    val stalled = movieStarted && buffering && !paused
    LaunchedEffect(streamUrl, reloadToken, movieStarted, stalled, sourceFailed, casting) {
        if (streamUrl == null || sourceFailed || casting || (movieStarted && !stalled)) return@LaunchedEffect
        val from = position
        delay(progressVm.sourceTimeoutSec.coerceIn(8, 60) * 1000L)
        if (stalled && position > from + 500) return@LaunchedEffect
        if (nextMovieSource()) return@LaunchedEffect
        if (!movieStarted) toastMsg = "A fonte ainda está carregando"
        // A fonte atual continua ativa enquanto os addons que faltam respondem.
        snapshotFlow { Triple(currentSources, autoSwitchSources, pinnedSource) }
            .drop(1)
            .first { nextMovieSource() }
    }

    // Vídeo carregou. Vídeo de aviso dá lugar à próxima fonte, inclusive à que ainda vai chegar de um addon lento.
    // (1) Filme com duração que não bate com o TMDB é outro filme de nome parecido, pula pra próxima. (2) 4 s depois, com a Melhoria de qualidade ligada (desligada de
    // fábrica), mede até 3 fontes de arquivo direto do mesmo idioma com faixa maior e troca uma vez
    // sem perder o ponto. Fonte escolhida à mão ou fixada não troca.
    LaunchedEffect(readyUrl) {
        val u = readyUrl ?: return@LaunchedEffect
        if (u != streamUrl) return@LaunchedEffect
        if (notice) {
            val next = "Essa fonte era só um vídeo curto. Tentando a próxima."
            if (!userLockedSource && nextMovieSource()) { toastMsg = next; return@LaunchedEffect }
            toastMsg = "Esta fonte é só um vídeo curto, não o título inteiro. Escolha outra em Fontes."
            if (userLockedSource) return@LaunchedEffect
            snapshotFlow { Triple(currentSources, autoSwitchSources, pinnedSource) }.drop(1).first { nextMovieSource() }
            toastMsg = next
            return@LaunchedEffect
        }
        val sec = exoPlayer.duration.takeIf { it > 0 }?.div(1000.0) ?: 0.0
        if (type != "SERIES" && autoSwitchSources && !userLockedSource && durationMismatch(runtimeMin, sec)) {
            wrongUrls += u
            if (nextMovieSource()) {
                toastMsg = "Essa fonte era de outro filme com nome parecido. Tentando a próxima."
                return@LaunchedEffect
            }
        }
        if (upgradeDone || userLockedSource || !autoSwitchSources || !progressVm.autoUpgradeQuality) return@LaunchedEffect
        delay(4_000)
        val cur = currentSources.getOrNull(currentSourceIdx) ?: return@LaunchedEffect
        val lang = langOf(cur.label)
        // Faixa do que toca pela largura e altura reais (1920x800 ainda é 1080p).
        val curRank = videoRank(sourceWidth(), sourceHeight())
        val cap = progressVm.maxQuality
        if (curRank <= 0 || upgradeDone || userLockedSource || casting || streamUrl != u) return@LaunchedEffect
        // Só link que parece arquivo direto é aberto para medir (DebridLinks.directFile), no máximo 3 e uma vez por
        // abertura. Link com sinal de debrid nunca, porque abrir faz o addon pôr o torrent na conta.
        val picks = facts().withIndex().filter { (i, f) ->
            i != currentSourceIdx && !f.dead && !f.wrongTitle && f.url !in triedUrls && f.lang == lang &&
                f.labelRank > curRank && (cap <= 0 || f.labelRank <= cap) && autoAllowed(currentSources[i]) &&
                com.joabtv.app.data.debrid.DebridLinks.directFile(f.name, f.url)
        }.sortedByDescending { it.value.labelRank }.take(3)
        if (picks.isEmpty()) return@LaunchedEffect
        upgradeDone = true
        val measured = picks.map { (i, f) ->
            val s = currentSources[i]
            async { Triple(s, f.labelRank, episodeVm.probe(s.url, s.stream?.headers.orEmpty())) }
        }.map { it.await() }
        if (userLockedSource || !autoSwitchSources || casting || streamUrl != u) return@LaunchedEffect
        var best: MoviePlayerSource? = null
        var bestRank = curRank
        measured.forEach { (s, label, r) ->
            if (!r.ok || r.ms >= 6_000) return@forEach
            // A altura lida no MP4 vale mais que o rótulo. MKV e WebM não trazem a altura no começo, aí vale o rótulo.
            val rank = if (r.height > 0) videoRank(0, r.height) else label
            if (rank > bestRank) { best = s; bestRank = rank }
        }
        val pick = best ?: return@LaunchedEffect
        val j = currentSources.indexOf(pick)
        if (j < 0 || pick.url in triedUrls) return@LaunchedEffect
        toastMsg = "Trocando para ${heightLabel(bestRank)} sem perder o ponto"
        applyMovieSource(j)
    }

}

/** auto marca abertura e encerramento, os trechos que a chave Pular abertura e encerramento sozinho pula. */
internal data class ActiveSegment(val label: String, val targetMs: Long, val isIntro: Boolean = false, val isNext: Boolean = false, val auto: Boolean = false)

internal fun calculateActiveSegment(
    segs: com.joabtv.app.data.remote.SkipSegments?,
    introMark: Pair<Long, Long>?,
    type: String,
    curEpisode: Int,
    introSkippedEp: Int,
    pos: Long,
): ActiveSegment? {
    if (segs == null && introMark == null) return null
    segs?.recap?.let { r ->
        if (pos >= (r.start - 2000L).coerceAtLeast(0L) && pos < (r.end - 1000L)) {
            return ActiveSegment("Pular resumo", r.end)
        }
    }
    val intro = segs?.intro ?: (if (type == "SERIES" && introMark != null) com.joabtv.app.data.remote.SkipSegment(introMark.first, introMark.second) else null)
    if (intro != null && introSkippedEp != curEpisode) {
        if (pos >= (intro.start - 2000L).coerceAtLeast(0L) && pos < (intro.end - 1000L)) {
            return ActiveSegment("Pular abertura", intro.end, isIntro = true, auto = true)
        }
    }
    segs?.postCredits?.let { p ->
        if (pos >= p.start && pos < p.end) {
            return ActiveSegment("Pular pós-créditos", p.end, isNext = type == "SERIES")
        }
    }
    segs?.outro?.let { o ->
        if (pos >= (o.start - 2000L).coerceAtLeast(0L) && pos < o.end) {
            if (segs.postCredits != null && segs.postCredits.start > pos) {
                return ActiveSegment("Ir para pós-créditos", segs.postCredits.start, auto = true)
            }
            return ActiveSegment("Pular encerramento", o.end, isNext = type == "SERIES", auto = true)
        }
    }
    return null
}

/** Tela do player. Vídeo, camadas por cima e painel. */
@OptIn(UnstableApi::class)
@Composable
private fun PlayerScreenContent(s: PlayerSession) = with(s) {
    val tapInteraction = remember { MutableInteractionSource() }
    val focusRequester = remember { FocusRequester() }
    // Root é dono do foco (D-pad), inclusive enquanto a fonte ainda está sendo resolvida.
    LaunchedEffect(activeUrl, streamUrl, sourceFailed) { if (!sourceFailed && !showNextPrompt) runCatching { focusRequester.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester).focusable()
            .onKeyEvent { ev ->
                // Play, Pause, Play e pausa e Parar do controle valem em qualquer estado, com painel, barra de chips ou barra de sincronia
                // abertos. A tecla para aqui (descida e subida), senão a sessão de mídia do sistema recebe e para o ExoPlayer sem sair da tela.
                val mediaKey = ev.nativeKeyEvent.keyCode
                if (mediaKey == KeyEvent.KEYCODE_MEDIA_PLAY || mediaKey == KeyEvent.KEYCODE_MEDIA_PAUSE ||
                    mediaKey == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || mediaKey == KeyEvent.KEYCODE_MEDIA_STOP) {
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                        when (mediaKey) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> applyPlaying(true)
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> applyPlaying(false)
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> togglePlay()
                            else -> onBack() // Parar sai do player como Voltar, uma vez só por aperto
                        }
                        if (syncBarOpen) controlsVisible = false
                    }
                    return@onKeyEvent true
                }
                if (sourceFailed) return@onKeyEvent false
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                val kc = ev.nativeKeyEvent.keyCode
                // Tela travada. O volume vai para o sistema sem mostrar os controles (antes ele abria os controles e o cadeado
                // perdia o efeito). Qualquer outra tecla só mostra o cadeado.
                if (locked) {
                    if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN || kc == KeyEvent.KEYCODE_VOLUME_MUTE) return@onKeyEvent false
                    lockHintVisible = true
                    return@onKeyEvent true
                }
                if (showNextPrompt) {
                    return@onKeyEvent when (kc) {
                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                            showNextPrompt = false
                            runCatching { focusRequester.requestFocus() }
                            true
                        }
                        else -> false
                    }
                }
                // Barra de sincronia do som. Setas mudam o atraso e segurar acelera.
                if (syncBarOpen) {
                    val r = ev.nativeKeyEvent.repeatCount
                    fun shift(base: Double) { audioDelay = addDelay(audioDelay, syncStep(base, r)) }
                    when (kc) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> shift(-0.05)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> shift(0.05)
                        KeyEvent.KEYCODE_DPAD_UP -> shift(1.0)
                        KeyEvent.KEYCODE_DPAD_DOWN -> shift(-1.0)
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> shift(10.0)
                        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> shift(-10.0)
                        KeyEvent.KEYCODE_PROG_YELLOW -> seekBy(-5_000)
                        KeyEvent.KEYCODE_PROG_RED -> audioDelay = 0.0
                        KeyEvent.KEYCODE_PROG_GREEN -> autoSync(manual = true)
                        KeyEvent.KEYCODE_SPACE -> togglePlay()
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                            syncBarOpen = false; saveExt()
                        }
                    }
                    controlsVisible = false
                    return@onKeyEvent true
                }
                // Teclas coloridas como no webOS. Vermelho Fontes, verde Legendas, amarelo Áudio.
                // A mesma cor de novo fecha o painel.
                val colorKind = when (kc) {
                    KeyEvent.KEYCODE_PROG_RED -> "sources"
                    KeyEvent.KEYCODE_PROG_GREEN -> "subs"
                    KeyEvent.KEYCODE_PROG_YELLOW -> "audio"
                    else -> null
                }
                if (colorKind != null) {
                    val list = when (colorKind) { "subs" -> subActions; "audio" -> audioActions; else -> sourceActions }
                    when {
                        list.isEmpty() -> toastMsg = if (colorKind == "subs") "Sem legendas para este vídeo" else "Nada para trocar neste vídeo"
                        sourcePanelOpen && panelKind == colorKind -> sourcePanelOpen = false
                        else -> openDpadPanel(colorKind)
                    }
                    return@onKeyEvent true
                }
                // Painel de Fontes/Episódios aberto: ↑↓ navega, OK executa, ←/Back fecha.
                if (sourcePanelOpen) {
                    val n = panelActions.size
                    return@onKeyEvent when (kc) {
                        KeyEvent.KEYCODE_DPAD_UP -> { if (n > 0) sourcePanelIdx = (sourcePanelIdx - 1 + n) % n; true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (n > 0) sourcePanelIdx = (sourcePanelIdx + 1) % n; true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            panelActions.getOrNull(sourcePanelIdx)?.let { it.onRun(); if (!it.keepOpen) sourcePanelOpen = false }; true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (panelKind == "episodes" && sourcePanelIdx == 0 && numSeasons > 1) {
                                val step = if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                                selectPanelSeason((panelSeason + step - 1 + numSeasons) % numSeasons + 1)
                            } else if (panelKind == "sources" && (panelActions.getOrNull(sourcePanelIdx)?.chips?.size ?: 0) > 1) {
                                moveSourceChip(if (kc == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, sourcePanelIdx)
                            } else if (kc == KeyEvent.KEYCODE_DPAD_LEFT) sourcePanelOpen = false
                            true
                        }
                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { sourcePanelOpen = false; true }
                        else -> true
                    }
                }
                // Fonte ainda sendo resolvida: só CIMA abre o painel de fontes e BACK volta.
                if (streamUrl == null) {
                    return@onKeyEvent when (kc) {
                        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { onBack(); true }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (sourceActions.size > 1) { openDpadPanel("sources"); true } else false
                        }
                        else -> false
                    }
                }
                // Barra de chips focada (D-pad): ←→ navega, OK executa, ↑/Back sai.
                if (chipFocused) {
                    val n = tvChips.size
                    return@onKeyEvent when (kc) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> { if (n > 0) chipIdx = (chipIdx - 1 + n) % n; controlsVisible = true; true }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> { if (n > 0) chipIdx = (chipIdx + 1) % n; controlsVisible = true; true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { tvChips.getOrNull(chipIdx)?.onRun?.invoke(); controlsVisible = true; true }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { chipFocused = false; true }
                        else -> true
                    }
                }
                when (kc) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (controlsVisible || !skipCurrentSegment()) togglePlay()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(10_000); true }
                    // CIMA abre o painel de Fontes + Episódios (D-pad navegável).
                    KeyEvent.KEYCODE_DPAD_UP -> { if (sourceActions.size > 1) openDpadPanel("sources"); true }
                    // BAIXO foca a barra de chips (Zoom/Velocidade/Legendas/Áudio/Fontes).
                    KeyEvent.KEYCODE_DPAD_DOWN -> { controlsVisible = true; if (tvChips.isNotEmpty()) { chipFocused = true; chipIdx = 0 }; true }
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> { playNextEpisode(); true }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> { playPrevEpisode(); true }
                    KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { onBack(); true }
                    else -> { controlsVisible = true; false }
                }
            }
            .clickable(interactionSource = tapInteraction, indication = null) {
                if (locked) lockHintVisible = !lockHintVisible
                else controlsVisible = !controlsVisible
            }
            // Gestos (celular): metade direita = volume, metade esquerda = brilho. (off se travado)
            .then(
                if (streamUrl != null && !locked) Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { gestureHud = null },
                        onVerticalDrag = { change, dragAmount ->
                            val frac = -dragAmount / size.height.toFloat()
                            if (change.position.x > size.width / 2f) changeVolume(frac)
                            else changeBrightness(frac)
                            change.consume()
                        },
                    )
                } else Modifier
            ),
    ) {
        when {
            // ── Player custom (ExoPlayer) ──
            streamUrl != null -> {
                var playerViewInstance by remember { mutableStateOf<PlayerView?>(null) }
                val subtitleDensity = LocalDensity.current
                val subtitleTextPx = with(subtitleDensity) { (if (isTv) 24.sp else 18.sp).toPx() } * subSize
                val subtitleBottomPx = with(subtitleDensity) { (if (controlsVisible) controlsHeight + 12.dp else if (syncBarOpen) 250.dp else 32.dp).roundToPx() }
                // Com os controles à vista o play fica no centro. Se entre ele e a barra de baixo não sobra altura para uma linha de legenda
                // (celular deitado), a legenda espera os controles sumirem, em vez de passar por baixo dos botões.
                // O painel de Melhorar imagem também esconde a legenda, que passaria por baixo dele.
                val subsHidden = imagePanelOpen || (controlsVisible && !isTv && !inPip &&
                    (LocalConfiguration.current.screenHeightDp.dp / 2 - CenterClearance - controlsHeight) < with(subtitleDensity) { (subtitleTextPx * 1.6f).toDp() })
                fun configureSubtitle(view: PlayerView) {
                    view.subtitleView?.apply {
                        setApplyEmbeddedStyles(false)
                        setApplyEmbeddedFontSizes(false)
                        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, subtitleTextPx)
                        setBottomPaddingFraction(0f)
                        val playerLocation = IntArray(2).also(view::getLocationInWindow)
                        val subtitleLocation = IntArray(2).also(::getLocationInWindow)
                        val targetBottom = playerLocation[1] + view.height - subtitleBottomPx
                        val padding = (subtitleLocation[1] + height - targetBottom).coerceAtLeast(0)
                            .coerceAtMost((height - subtitleTextPx * 2).toInt().coerceAtLeast(0))
                        setPadding(paddingLeft, paddingTop, paddingRight, padding)
                        setStyle(androidx.media3.ui.CaptionStyleCompat(
                            android.graphics.Color.WHITE,
                            if (subBg) 0xB3000000.toInt() else android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                            if (subBg) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK, subTypeface,
                        ))
                    }
                }
                LaunchedEffect(subtitleTextPx, subBg, subtitleBottomPx, playerViewInstance) { playerViewInstance?.let(::configureSubtitle) }
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false // controles custom (Compose)
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            playerViewInstance = this
                        }
                    },
                    update = {
                        playerViewInstance = it
                        it.resizeMode = screenModes[screenModeIdx].second
                        it.scaleX = if (screenModeIdx == 2) 1.33f else 1f
                        it.scaleY = if (screenModeIdx == 2) 1.33f else 1f
                        it.subtitleView?.visibility = if (subsHidden) android.view.View.INVISIBLE else android.view.View.VISIBLE
                        it.subtitleView?.doOnLayout { _ -> configureSubtitle(it) }
                    },
                    modifier = Modifier.fillMaxSize().clipToBounds(),
                )

                // Legenda externa desenhada aqui, com o atraso escolhido.
                if (selectedSubUrl != null && externalCues.isNotEmpty() && !sourcePanelOpen && !sourceFailed && !subsHidden) {
                    ExternalSubtitle(externalCues, exoPlayer, Math.round(subDelay * 1000), SubtitleSync.ratio(subScale), subSize, subBg, isTv, controlsVisible || syncBarOpen,
                        bottomInset = if (controlsVisible) controlsHeight + 12.dp else if (syncBarOpen) 250.dp else 32.dp, typeface = subTypeface)
                }

                // Transmitindo p/ Chromecast: a mídia roda na TV; celular vira controle.
                if (casting) CastingOverlay(title)

                // PULAR ABERTURA / RESUMO / ENCERRAMENTO / PÓS-CRÉDITOS
                val curActiveSeg = remember(skipSegs, introMark, type, curEpisode, introSkippedEp, position) {
                    calculateActiveSegment(skipSegs, introMark, type, curEpisode, introSkippedEp, position)
                }
                AnimatedVisibility(
                    visible = movieStarted && curActiveSeg != null && !inPip && !locked && !sourcePanelOpen && !syncBarOpen && !sourceFailed,
                    enter = fadeIn(), exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomEnd).zIndex(3f),
                ) {
                    curActiveSeg?.let { seg ->
                        val density = LocalDensity.current
                        val subtitles = selectedSubUrl != null || subtitleOn && textGroups.isNotEmpty()
                        val captionGap = if (subtitles) 56.dp * subSize.coerceIn(.75f, 2f) * density.fontScale + 12.dp else 0.dp
                        val height = LocalConfiguration.current.screenHeightDp.dp
                        val inset = ((if (controlsVisible) controlsHeight + 12.dp else 34.dp) + captionGap)
                            .coerceAtMost((height - 144.dp).coerceAtLeast(16.dp))
                        SkipIntroButton(raised = controlsVisible, label = seg.label, bottomInset = inset) { skipCurrentSegment() }
                    }
                }

                // Aviso curto no rodapé (ex "Abertura marcada"). Com o painel do celular aberto ele sai da frente do painel.
                if (toastMsg.isNotBlank()) PlayerToast(
                    toastMsg, endInset = if (imagePanelOpen && !isTv && LocalConfiguration.current.screenWidthDp >= 720) ImagePanelWidth else 0.dp,
                ) { toastMsg = "" }

                // HUD de gesto: volume / brilho
                gestureHud?.let { (label, frac) -> GestureHud(label, frac) }

                // TELA TRAVADA: cadeado central aparece ao tocar; clicar destrava.
                if (locked && lockHintVisible) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CtlButton(Icons.Default.Lock, "Destravar", 60.dp, big = true, onClick = {
                            locked = false; lockHintVisible = false; controlsVisible = true
                        })
                    }
                }

                val p2pText = rememberP2pStatus(if (playVia == "p2p") streamUrl else null, buffering || switching)
                // Tipo da fonte e velocidade da conexão, no carregamento e na linha de baixo do título.
                val linkBps = rememberLinkSpeed(playVia != "p2p" && streamUrl != null && (buffering || switching || controlsVisible))
                val kindLine = remember(currentSourceIdx, currentSources, playVia) {
                    sourceKindLabel(currentSources.getOrNull(currentSourceIdx)?.stream, playVia, episodeVm.debridLabel())
                }
                val speedLine = linkBps?.let { "$kindLine · ${speedLabel(it)}" } ?: kindLine
                val p2pStatus = debridStatus ?: p2pText ?: speedLine.takeIf { linkBps != null }
                if (buffering || switching) {
                    PlayerLoadingOverlay(
                        bannerUrl = metaBg.ifBlank { backdropUrl }, logoUrl = logoUrl, posterUrl = posterUrl, title = title,
                        episodeLine = if (type == "SERIES" && curEpisode > 0) "T$curSeason · E$curEpisode" else null,
                        status = p2pStatus,
                    )
                }

                // Som de outra fonte carregando. A imagem espera parada.
                if (extHeld && !buffering && !switching) ExtAudioLoading()

                // AUTO-PLAY: card "próximo episódio em Ns" (canto inferior-direito).
                if (showNextPrompt && !inPip && !locked) {
                    NextEpisodeCard(
                        isSeason = promptIsSeason,
                        line = if (promptIsSeason) "Temporada ${curSeason + 1}" else "T$curSeason · E${curEpisode + 1}",
                        countdown = nextCountdown,
                        onPlay = { if (promptIsSeason) goToNextSeason() else playNextEpisode() },
                        onCancel = { showNextPrompt = false; runCatching { focusRequester.requestFocus() } },
                    )
                }

                AnimatedVisibility(controlsVisible && !locked && !inPip && !syncBarOpen && !showNextPrompt, enter = fadeIn(), exit = fadeOut()) {
                    CustomPlayerControls(
                        title = displayTitle,
                        clock = clockLine(System.currentTimeMillis(), position, duration, speeds[speedIdx]),
                        // Info da fonte no player: ADDON · fonte · qualidade detectada.
                        subtitle = remember(currentSourceIdx, currentSourceLabel, currentSources, title, speedLine, p2pText) {
                            val src = currentSources.getOrNull(currentSourceIdx)
                            if (src != null) {
                                val info = releaseInfo(src.stream ?: com.joabtv.app.data.remote.StremioStream(src.label, src.url, src.addon), title)
                                listOf(src.addon, info.server, p2pText ?: speedLine).filter { it.isNotBlank() }.distinct().joinToString("  ·  ")
                            } else
                            currentSourceLabel
                        },
                        isPlaying = isPlaying,
                        position = position,
                        duration = duration,
                        onToggle = ::togglePlay,
                        onSeekBack = { seekBy(-10_000) },
                        onSeekFwd = { seekBy(10_000) },
                        onSeekTo = { ms ->
                            val from = position
                            currentPlayer().seekTo(ms); position = ms; controlsVisible = true
                            // Pulo pra frente no começo do episódio = abertura. Grava e reusa depois.
                            if (type == "SERIES" && progressVm.learnIntro(tmdbId, from, ms)) {
                                introMark = from to ms
                                introSkippedEp = curEpisode
                                toastMsg = "Abertura marcada. Nos próximos episódios aparece o botão Pular abertura."
                            }
                        },
                        videoUrl = streamUrl ?: activeUrl,
                        // Barra de chips por D-pad: realçada na TV OU sempre que estiver focada
                        // (controle em device comum). Só volta pros chips de toque fora do modo chip.
                        isTv = isTv,
                        tvChips = tvChips,
                        tvChipIdx = if (chipFocused) chipIdx else -1,
                        resolution = videoQualityLabel,
                        formatTags = currentSources.getOrNull(currentSourceIdx)?.let { source ->
                            releaseInfo(source.stream ?: com.joabtv.app.data.remote.StremioStream(source.label, source.url, source.addon), title).tags
                        }.orEmpty(),
                        playbackInfo = listOf(
                            if (extUrl != null) "Som de outra fonte" else audioGroups.indexOfFirst { it.isSelected }
                                .takeIf { it >= 0 }?.let { audioTrackLabel(audioGroups[it], it) }
                                .orEmpty().takeUnless { it.equals("UND", true) }.orEmpty(),
                            screenModes[screenModeIdx].first, playbackSpeedText(speeds[speedIdx]),
                        ).filter { it.isNotBlank() }.joinToString("  ·  "),
                        buffered = currentPlayer().bufferedPosition,
                        onControlsHeight = { controlsHeight = it },
                        loading = buffering || switching,
                        episodeBusy = switching,
                    )
                }

                // Topo-direito: círculos pequenos (Transmitir · Girar · Travar · Voltar) — estilo print.
                AnimatedVisibility(
                    controlsVisible && !locked && !inPip, enter = fadeIn(), exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    PlayerTopActions(
                        isTv = isTv,
                        onCast = {
                            runCatching {
                                val themed = android.view.ContextThemeWrapper(
                                    context, androidx.appcompat.R.style.Theme_AppCompat_DayNight
                                )
                                val selector = androidx.mediarouter.media.MediaRouteSelector.Builder()
                                    .addControlCategory(
                                        com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(
                                            com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                                        )
                                    ).build()
                                androidx.mediarouter.app.MediaRouteChooserDialog(themed).apply {
                                    routeSelector = selector
                                }.show()
                            }
                        },
                        onRotate = {
                            val cur = activity?.requestedOrientation
                            activity?.requestedOrientation =
                                if (cur == android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
                                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                                else
                                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        },
                        onLock = { locked = true; controlsVisible = false },
                        onBack = onBack,
                    )
                }
            }

            // ── Fonte ainda sendo resolvida nos addons ──
            else -> {
                CircularProgressIndicator(color = Accent, strokeWidth = 4.dp, modifier = Modifier.align(Alignment.Center))

                AnimatedVisibility(controlsVisible && !locked && !inPip, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
                    Row(
                        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)))
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CtlButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", 48.dp, onClick = onBack)
                        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // As ações continuam acessíveis quando a fonte falha.
        if (sourceFailed) SourceFailedOverlay(
            onSources = { sourceFailed = false; openDpadPanel("sources") },
            // Nenhuma fonte tocou, position é 0 e o ponto do Continuar assistindo continua valendo.
            onRetry = { sourceFailed = false; usenetSkip = null; if (position > 0) pendingSeekMs = position; didSeek = false; reloadToken++ },
            onBack = onBack,
            reason = failReason,
        )

        if (syncBarOpen && extUrl != null && !inPip) {
            SyncBar(
                delaySec = audioDelay,
                onShift = { audioDelay = addDelay(audioDelay, it) },
                onBack5 = { seekBy(-5_000); controlsVisible = false },
                onZero = { audioDelay = 0.0 },
                onClose = { syncBarOpen = false; saveExt() },
                autoBusy = autoBusy,
                autoText = when {
                    !autoBusy -> autoNote
                    paused -> "Dê play para eu ouvir os dois áudios"
                    else -> listeningText()
                },
                onAuto = { autoSync(manual = true) },
                television = isTv,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // ── Seletor de FONTE (dentro do player) — troca mantendo o tempo ──
        if (sourcePanelOpen) {
            PlayerActionPanel(
                title = panelTitle,
                showCount = panelKind == "sources",
                actions = panelActions,
                focusIdx = sourcePanelIdx,
                pinned = pinnedSource,
                movieTitle = title,
                onPick = { act -> act.onRun(); if (!act.keepOpen) sourcePanelOpen = false },
                onDismiss = { sourcePanelOpen = false },
                television = isTv,
            )
        }

        // Melhorar imagem no celular, com barras. Na TV é a lista do controle (imageActions), pelo painel das fontes e legendas.
        if (imagePanelOpen && !isTv && !inPip) PlayerImagePanel(
            config = imageEnhance, hdr = hdrVideo, upscaleStatus = upscaleStatus(), onChange = ::previewImage, onCommit = ::commitImage,
            onClose = { commitImage(); imagePanelOpen = false },
        )
    }
}

/** Linha do item Ajustar sozinho no noref. O item fica apagado com ela. */
private const val SUBFIT_NOREF = "Este vídeo não traz legenda própria para comparar. Ajuste com os botões."

/**
 * Estado e regra de negócio de uma sessão do player. Antes tudo isso morava dentro do
 * composable e cada lambda capturava dezenas de estados, o que estourava o tamanho do método.
 */
@OptIn(UnstableApi::class)
internal class PlayerSession(
    val context: android.content.Context,
    val scope: kotlinx.coroutines.CoroutineScope,
    val progressVm: PlayerProgressViewModel,
    val episodeVm: EpisodePlayerViewModel,
    val embedUrl: String,
    val title: String,
    val tmdbId: Int,
    val type: String,
    val posterUrl: String,
    val lastEpisode: String,
    val startPositionMs: Long,
    val backdropUrl: String,
    val season: Int,
    val episode: Int,
    val episodeTotal: Int,
    val sources: List<MoviePlayerSource>,
    forceTv: Boolean = false,
    manual: Boolean = false,
) {
    /** Volta para a tela anterior. Atualizado a cada composição. */
    var onBack: () -> Unit = {}

    // A navegação define o modo de entrada também para os controles do player.
    var isTv by mutableStateOf(forceTv)
    // Fonte ATIVA (mutável) — trocada pelo seletor dentro do player.
    // Tudo toca no ExoPlayer. streamUrl null quer dizer que a fonte ainda está sendo resolvida
    // (episódio aberto sem URL, o player busca nos addons).
    val localPlayback = embedUrl.startsWith("file:", true) || embedUrl.startsWith("content:", true)
    val resumeUrl = if (!localPlayback && type == "SERIES" && sources.isEmpty() && startPositionMs > 0) embedUrl else ""
    var activeUrl by run { mutableStateOf(if (resumeUrl.isBlank()) embedUrl else "") }
    var streamUrl by run { mutableStateOf(activeUrl.ifBlank { null }) }
    // Abre LIMPO (sem controles) — mostra logo + animação de carregamento; controles só ao mexer.
    var controlsVisible by run { mutableStateOf(false) }
    // Velocidade de reprodução (chip "1x") — cicla 1x/1.25x/1.5x/2x.
    val speeds get() = PLAYBACK_SPEEDS
    var speedIdx by run { mutableIntStateOf(PLAYBACK_SPEEDS.indexOf(1f)) }
    var didSeek by run { mutableStateOf(false) }
    // Posição a retomar (continuar OU ao trocar de fonte mantém o tempo)
    var pendingSeekMs by run { mutableLongStateOf(startPositionMs) }
    // Seletor de fonte — lista MUTÁVEL (recarregada a cada troca de episódio).
    private var panelOpenState by mutableStateOf(false)
    var sourcePanelOpen: Boolean
        get() = panelOpenState
        set(v) { if (v != panelOpenState) sourcePanelIdx = 0; panelOpenState = v }
    var sourcePanelIdx by mutableIntStateOf(0) // foco D-pad no painel, zera ao abrir ou fechar
    // Barra de chips (Zoom/Velocidade/Legendas/Áudio/Fontes) navegável por D-pad na TV.
    var chipFocused by run { mutableStateOf(false) }
    var chipIdx by run { mutableIntStateOf(0) }
    // Tipo do painel D-pad aberto: "sources" | "subs" | "audio".
    var panelKind by run { mutableStateOf("sources") }
    var panelSeason by mutableIntStateOf(season.coerceAtLeast(1))
    var panelEpisodes by mutableStateOf<List<com.joabtv.app.domain.model.EpisodeItem>>(emptyList())
    var panelEpisodesLoading by mutableStateOf(false)
    private var episodePanelJob: kotlinx.coroutines.Job? = null
    private var sourceLimit by mutableIntStateOf(30)
    // Filtros do painel de fontes (SourceFilters.kt). Voltam a Todas a cada abertura do painel.
    private var sourceFilter by mutableStateOf("all")
    private var sourceAddon by mutableStateOf("all")
    // Pílula em que o foco do controle está na barra de filtros, uma por fileira (Mostrar e Addon). As setas andam e OK escolhe.
    var sourceChipCursor by mutableIntStateOf(0)
    var sourceAddonCursor by mutableIntStateOf(0)
    var currentSources by run { mutableStateOf(sources) }
    var currentSourceLabel by run { mutableStateOf(sources.firstOrNull { it.url == embedUrl }?.label ?: "Fonte") }
    // Preferência de fonte que ATRAVESSA episódio e temporada.
    // O label muda a cada episódio (tamanho do arquivo, servidor sorteado), então casar por
    // label falhava sempre e o player caía na fonte 0 — era por isso que a fonte escolhida
    // ou fixada não acompanhava o próximo episódio. A identidade estável é addon + qualidade.
    var preferredAddon by run {
        mutableStateOf(sources.firstOrNull { it.url == embedUrl }?.addon.orEmpty())
    }
    var preferredQuality by run {
        mutableIntStateOf(sourceQualityRank(sources.firstOrNull { it.url == embedUrl }?.label.orEmpty()))
    }
    // Índice da fonte ativa (identidade estável — labels/urls podem repetir).
    var currentSourceIdx by run { mutableIntStateOf(sources.indexOfFirst { it.url == embedUrl }.coerceAtLeast(0)) }
    // A escolha manual protege a fonte de mudanças de qualidade enquanto ela toca.
    var userLockedSource by run { mutableStateOf(manual) }
    // FIXAR FONTE (escolha explícita do usuário no chip). Diferente do userLockedSource, que
    // é implícito e cai a cada episódio novo. Fixado, o auto-fallback NUNCA troca de fonte,
    // nem por lentidão, nem por erro, e a trava atravessa a troca de episódio/temporada.
    var pinnedSource by run { mutableStateOf(false) }
    // Resolução real em reprodução (ex "1080p") — exibida junto do addon/fonte no player.
    var videoQualityLabel by run { mutableStateOf("") }
    // Episódio + TEMPORADA atuais (séries) — mudam ao avançar ep / próxima temporada.
    var curEpisode by run { mutableIntStateOf(episode) }
    var curSeason by run { mutableIntStateOf(season) }
    // Total de episódios (pode chegar 0 no "Continuar") — resolve pelo TMDB p/ liberar o "próximo".
    var epTotal by run { mutableIntStateOf(episodeTotal) }
    // Nº de temporadas (p/ oferecer "Próxima Temporada" no fim da última). 0 = desconhecido.
    var numSeasons by run { mutableIntStateOf(0) }
    val hasNextEpisode get() = type == "SERIES" && curEpisode in 1 until epTotal
    // Tem PRÓXIMA TEMPORADA? (fim do último episódio da temporada e existe temporada seguinte). Sem o total de
    // episódios não dá para saber se este é o último, e aí não oferece nada.
    val hasNextSeason get() = type == "SERIES" && epTotal > 0 && curEpisode >= epTotal && curSeason in 1 until numSeasons
    // O aviso permite avançar à mão. A contagem automática só vale depois do fim real.
    var nextPromptEp by run { mutableIntStateOf(-1) }
    var showNextPrompt by run { mutableStateOf(false) }
    var nextCountdown by run { mutableIntStateOf(10) }
    // true = o card de aviso é de PRÓXIMA TEMPORADA (não próximo episódio).
    var promptIsSeason by run { mutableStateOf(false) }
    // true quando o ExoPlayer chega ao fim (STATE_ENDED) — dispara próximo ep. ou fecha o player.
    var playbackEnded by run { mutableStateOf(false) }
    // ABERTURA: (inicioMs, fimMs) aprendidos da série. Não há API pública de intro fora do
    // AniSkip (só anime), então o marcador vem do pulo manual do usuário no 1º episódio.
    var introMark by run {
        mutableStateOf(if (type == "SERIES") progressVm.introMarker(tmdbId) else null)
    }
    var introSkippedEp by run { mutableIntStateOf(-1) } // já pulou nesse episódio
    var toastMsg by run { mutableStateOf("") }          // aviso curto (ex "Abertura marcada")
    // Trocando de episódio/temporada: mostra o loading NA HORA, sem ficar preso na cena anterior.
    var switching by run { mutableStateOf(false) }
    // Torrent tocando por onde. "" ainda decidindo, "debrid" link direto do serviço, "p2p" motor do aparelho.
    var playVia by run { mutableStateOf("") }
    // Texto do carregando enquanto o debrid prepara o link.
    var debridStatus by run { mutableStateOf<String?>(null) }
    // Motor NNTP aberto para a fonte atual. Fecha ao trocar de fonte e ao sair do player.
    var usenetPlayback by run { mutableStateOf<com.joabtv.app.data.usenet.UsenetPlayback?>(null) }
    // Fonte NNTP e quantas cópias dela (a mesma versão em outros indexadores) já caíram. A reabertura pula essas.
    var usenetSkip by run { mutableStateOf<Pair<String, Int>?>(null) }
    // Episódio cujo SUCESSOR já foi pré-carregado (1x por episódio).
    var prefetchedEp by run { mutableIntStateOf(-1) }
    // Auto-fallback de FONTE (filme): fonte direta com erro OU que não inicia → tenta a próxima.
    var movieStarted by run { mutableStateOf(false) }
    var movieErrored by run { mutableStateOf(false) }
    // A fonte atual é só um vídeo de aviso (ver isNotice). Nada dela entra no histórico.
    var notice by run { mutableStateOf(false) }
    // Nenhuma fonte tocável (todas falharam/mortas) → overlay + volta ao detalhe (não trava no preto).
    var sourceFailed by run { mutableStateOf(false) }
    // Motivo que o motor NNTP deu para a fonte que falhou. Aparece no aviso de fonte indisponível e zera a cada tentativa nova.
    var failReason by run { mutableStateOf<String?>(null) }
    var reloadToken by run { mutableIntStateOf(0) }
    var autoSwitchSources by run { mutableStateOf(progressVm.autoSwitchSources) }
    val autoSkip = progressVm.autoSkipSegments
    // Fonte própria da legenda (Configurações). null fica com a do app.
    val subTypeface: android.graphics.Typeface? = SubFonts.typeface(context, progressVm.subFontName)
    // URL que chegou em STATE_READY por último. Dispara a checagem de duração e a subida de qualidade.
    var readyUrl by run { mutableStateOf<String?>(null) }
    // Fontes já tentadas, addons que falharam e fontes que o player viu serem de outro filme.
    // Zeram a cada episódio novo.
    val triedUrls = run { mutableSetOf<String>() }
    val failedAddons = run { mutableSetOf<String>() }
    val wrongUrls = run { mutableSetOf<String>() }
    // Fontes que chegaram a tocar nesta abertura. Com triedUrls dá a marca do painel ("Tocou" ou "Não carregou").
    val playedUrls = run { mutableStateSetOf<String>() }
    // Formato descoberto depois que o ExoPlayer não reconheceu o arquivo (HLS ou DASH sem extensão no link).
    val sniffedMime = run { mutableMapOf<String, String>() }
    var adaptiveTried = false
    var adaptiveRetry: Pair<String, AdaptivePlayback>? = null
    // Link que o ExoPlayer está abrindo agora (o do debrid quando a fonte é torrent) e os cabeçalhos dele.
    var playingUri: String? = null
    var playingHeaders: Map<String, String> = emptyMap()
    // A troca automática para qualidade melhor acontece uma vez por vídeo.
    var upgradeDone by run { mutableStateOf(false) }
    var runtimeMin by run { mutableIntStateOf(0) }
    // Título com episódio (séries): "Nome · T1 E3" — mostrado no player.
    val displayTitle get() = if (type == "SERIES" && curEpisode > 0) "$title · T$curSeason E$curEpisode" else title

    // Logo + background (metahub, por IMDB) — tela de loading mostra o banner + a LOGO no lugar do poster.
    var logoUrl by run { mutableStateOf("") }
    var metaBg by run { mutableStateOf("") }
    // Estado de reprodução p/ o player custom
    var isPlaying by run { mutableStateOf(true) }
    // O pedido de tocar está desligado (pausa da pessoa, foco de áudio perdido). Diferente de isPlaying, que também fica falso carregando.
    var paused by run { mutableStateOf(false) }
    var buffering by run { mutableStateOf(false) }
    var duration by run { mutableLongStateOf(0L) }
    var position by run { mutableLongStateOf(0L) }
    // Faixas de áudio/legenda do vídeo atual
    var audioGroups by run { mutableStateOf<List<androidx.media3.common.Tracks.Group>>(emptyList()) }
    var textGroups by run { mutableStateOf<List<androidx.media3.common.Tracks.Group>>(emptyList()) }
    // Faixa de legenda do vídeo ligada agora. Quem decide se a legenda abre ligada é subWanted.
    var subtitleOn by run { mutableStateOf(false) }
    // Preferência do perfil (Ajustes, Legenda ao abrir), lembrada entre episódios e sessões, e o
    // idioma em que a legenda liga sozinha. subPicked marca escolha à mão no vídeo atual.
    var subWanted by run { mutableStateOf(progressVm.subtitleOn) }
    val subLang = progressVm.subLang
    var subPicked by run { mutableStateOf(false) }
    // Legendas externas (OpenSubtitles e addons). Ligam sozinhas quando são a melhor no idioma.
    var externalSubs by run { mutableStateOf<List<com.joabtv.app.data.remote.ExternalSub>>(emptyList()) }
    var skipSegs by run { mutableStateOf<com.joabtv.app.data.remote.SkipSegments?>(null) }
    var baseExternalSubs by run { mutableStateOf<List<com.joabtv.app.data.remote.ExternalSub>>(emptyList()) }
    var selectedSubUrl by run { mutableStateOf<String?>(null) }
    // Falas da legenda externa escolhida. O player desenha a fala por cima do vídeo, o que deixa
    // atrasar ou adiantar sem recarregar nada.
    var externalCues by run { mutableStateOf<List<SubCue>>(emptyList()) }
    // Atraso da legenda em segundos do vídeo, só para o par atual de fonte e legenda. Tamanho e fundo ficam salvos.
    var subDelay by run { mutableDoubleStateOf(0.0) }
    // Velocidade da legenda de fora, índice em SubtitleSync.SCALES (0 é a do vídeo). Só entra no desenho.
    var subScale by run { mutableIntStateOf(0) }
    // Sobe a cada toque no atraso, legenda nova ou vídeo novo. Conta que volta com outro número é jogada fora.
    private var subGen = 0L
    private var subFitJob: kotlinx.coroutines.Job? = null
    /** A conta da legenda de fora está lendo o vídeo. O item gira e não aceita outro toque. */
    var subFitBusy by run { mutableStateOf(false) }
    /** Linha do item Ajustar sozinho para o par atual. Vazia quer dizer pronto, nada rodou. */
    var subFitNote by run { mutableStateOf("") }
    var subSize by run { mutableFloatStateOf(progressVm.subSize) }
    var subBg by run { mutableStateOf(progressVm.subBg) }
    var controlsHeight by run { mutableStateOf(150.dp) }

    // Som de outra fonte. [extSync] segue o player principal, [audioDelay] em segundos.
    var extSync by run { mutableStateOf<ExtAudioSync?>(null) }
    var extSource by run { mutableStateOf<MoviePlayerSource?>(null) }
    private var extGeneration = 0L
    var extUrl by run { mutableStateOf<String?>(null) }
    var extHeld by run { mutableStateOf(false) }
    // Preparando o link da outra fonte (debrid, NZB). A imagem segue tocando com o som original até ele ficar pronto.
    var extPreparing by run { mutableStateOf(false) }
    var audioDelay by run { mutableDoubleStateOf(0.0) }
    var syncBarOpen by run { mutableStateOf(false) }
    var extRestored by run { mutableStateOf(false) }
    val extKey get() = "$type:$tmdbId"
    // Ajuste sozinho. Cada tocador guarda a energia do próprio som enquanto toca, e o estimador
    // procura onde o som da outra fonte casa com o do vídeo.
    val mainEnvelope = SyncEnvelope(MAIN_SYNC_FRAMES)
    private var extEnvelope: SyncEnvelope? = null
    private val delayFinder = AudioDelayFinder()
    private var autoJob: kotlinx.coroutines.Job? = null
    // Pista da legenda. O índice do MKV guarda o horário de cada fala, e a diferença entre o horário da mesma fala no
    // vídeo e na outra fonte é o atraso do som (SubtitleSync). Só os horários são lidos, por fora do player, e a
    // legenda da tela não muda.
    /** Caminho de dados e endereço do vídeo que toca, para ler o índice dele. Null quando não é arquivo direto. */
    var mainData: Pair<androidx.media3.datasource.DataSource.Factory, android.net.Uri>? = null
    private var extData: Pair<androidx.media3.datasource.DataSource.Factory, android.net.Uri>? = null
    /** Legendas do vídeo que toca, guardadas enquanto o vídeo for o mesmo. */
    private var mainSubs: Pair<android.net.Uri, kotlinx.coroutines.Deferred<List<SubTrack>?>>? = null
    /** Comparação das legendas dos dois arquivos. [guess] é o atraso achado com segurança, e [applied] diz que ele já foi usado. */
    private class SubTry(val generation: Long) {
        var guess: SubGuess? = null
        var done = false
        var applied = false
        var job: kotlinx.coroutines.Job? = null
    }
    private var subTry: SubTry? = null
    /** Som de outra fonte que já entrou (a geração dele). Antes disso a legenda põe o atraso sem aviso. */
    private var extReadyGeneration = -1L
    /** O ajuste sozinho está ouvindo. O botão gira e não aceita outro toque. */
    var autoBusy by run { mutableStateOf(false) }
    /** Resultado do último ajuste sozinho, mostrado na barra de sincronia. */
    var autoNote by run { mutableStateOf("") }
    /** Remux. Os sons saem decodificados pelo aparelho enquanto o ajuste ouve. */
    var autoDecoding by run { mutableStateOf(false) }
    fun listeningText() = if (autoDecoding) "Ouvindo os dois áudios (o som sai decodificado enquanto ouço)…" else "Ouvindo os dois áudios…"
    // Transmitindo p/ Chromecast (mídia roda na TV; celular vira controle)
    var casting by run { mutableStateOf(false) }
    // Overlay de gesto (volume/brilho) — null = escondido
    var gestureHud by run { mutableStateOf<Pair<String, Float>?>(null) }
    // Modos de tela (resizeMode do PlayerView)
    val screenModes = run {
        listOf(
            "Ajustar" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
            "Preencher" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            "Zoom" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
            "Esticar" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
        )
    }
    var screenModeIdx by run { mutableIntStateOf(0) }
    // Tela travada (ignora toques até destravar)
    var locked by run { mutableStateOf(false) }
    var lockHintVisible by run { mutableStateOf(false) }

    // Ajustes de som (AudioFx.kt). O processador lê AudioFxState a cada pedaço, então a troca vale na hora. Vem antes do
    // exoPlayer para o processador já nascer com a escolha do perfil.
    var audioFx by run { mutableStateOf(AudioFxSettings.parse(progressVm.audioFx).also { AudioFxState.settings = it }) }
    fun applyAudioFx(next: AudioFxSettings) { audioFx = next; AudioFxState.settings = next; progressVm.audioFx = next.encode() }

    // Melhorar imagem. O perfil guarda a escolha, e enquanto estiver tudo desligado nada entra no player.
    var imageEnhance by run { mutableStateOf(ImageEnhance.decode(progressVm.imageEnhance)) }
    var imagePanelOpen by run { mutableStateOf(false) }
    // O vídeo em uso é HDR. O efeito fica desligado nele para não estragar as cores.
    var hdrVideo by run { mutableStateOf(false) }
    // O efeito só é criado quando a pessoa liga algo. Desligado, nada disso existe e o player toca pelo caminho de sempre.
    private var imageEffect: ImageEnhanceEffect? = null
    /** O Upscaler está montado no player agora. */
    val upscaleLive: Boolean get() = imageEffect?.upscale == true
    private var effectTargetW = 0
    private var effectTargetH = 0
    private var imageEffectLive = false
    private var imageEffectSince = 0L
    // O renderer de vídeo já montou o caminho com efeitos. Depois disso a lista troca ao vivo, e desligar só esvazia a lista.
    private var effectPathBuilt = false
    // Parado, mexer no renderer de vídeo com efeitos (trocar a lista, reabrir a mídia ou pedir o mesmo ponto de novo) deixava o player em
    // carregando para sempre, e nem o play recuperava. Então parado só se anota o pedido, e resumeEffects aplica quando o play volta.
    private var effectSyncPending = false

    val exoPlayer = run {
        // Foco de áudio do sistema: pausa sozinho numa ligação ou quando outro app toca som, e
        // para ao tirar o fone (sem isso o filme seguia tocando mudo pro alto-falante).
        val audioAttrs = androidx.media3.common.AudioAttributes.Builder()
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
            .setUsage(androidx.media3.common.C.USAGE_MEDIA)
            .build()
        try {
            ExoPlayer.Builder(context)
                .setRenderersFactory(envelopeRenderers(context, mainEnvelope))
                .setLoadControl(com.joabtv.app.ui.common.playbackLoadControl(context))
                .setMediaSourceFactory(mediaSourceFactory(context))
                .setAudioAttributes(audioAttrs, true)
                .setHandleAudioBecomingNoisy(true)
                .build().apply {
                    playWhenReady = true
                    // Legenda: começa desligada e pickAutoSub liga a do idioma do perfil quando
                    // ele deixou a legenda ligada (subWanted).
                    // Áudio: o idioma do perfil (Idioma do áudio) quando o arquivo trouxer mais de uma faixa. "orig" deixa a do arquivo.
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, !subtitleOn)
                        .setPreferredAudioLanguage(progressVm.audioLang.takeIf { it != "orig" }?.let { com.joabtv.app.data.local.SubLangs.of(it)?.family })
                        .build()
                }
        } catch (_: Exception) {
            ExoPlayer.Builder(context).setLoadControl(com.joabtv.app.ui.common.playbackLoadControl(context))
                .setAudioAttributes(audioAttrs, true).setHandleAudioBecomingNoisy(true)
                .build().apply { playWhenReady = true }
        }
    }
    // Controle pela tela bloqueada, fone Bluetooth e Google Assistant. Só o player LOCAL —
    // o Cast tem a própria sessão separada via Google Cast framework.
    val mediaSession = androidx.media3.session.MediaSession.Builder(context, exoPlayer).build()

    // Cache da sessão em disco (PlayCache). A abertura corre fora da tela, então sair do player no meio não perde a
    // instância, e closePlayCache fecha só o que esta sessão abriu.
    private var playCacheOpen: kotlinx.coroutines.Deferred<androidx.media3.datasource.cache.SimpleCache?>? = null
    /** Número de cada abertura de fonte nesta sessão, que entra na chave do cache. */
    var playSeq = 0
    val seekClock = com.joabtv.app.ui.common.SeekClock()
    suspend fun playCache(): androidx.media3.datasource.cache.SimpleCache? =
        (playCacheOpen ?: com.joabtv.app.ui.common.PlayCache.open(context, com.joabtv.app.ui.common.PlayCache.enabled(context, isTv))
            .also { playCacheOpen = it }).await()
    fun closePlayCache() { playCacheOpen?.let { com.joabtv.app.ui.common.PlayCache.close(context, it) } }

    // ── CAST: ao conectar uma sessão Chromecast, transfere a reprodução p/ a TV ──
    val castContext = run {
        runCatching { com.google.android.gms.cast.framework.CastContext.getSharedInstance(context) }.getOrNull()
    }
    val castPlayer = run { castContext?.let { androidx.media3.cast.CastPlayer(it) } }
    // Player ATIVO: quando transmitindo, os controles (play/pause/seek) e o progresso
    // operam no Chromecast (castPlayer), não no player local — senão o áudio sai dobrado
    // (celular + TV) e o app não controla a TV.
    fun currentPlayer(): androidx.media3.common.Player =
        if (casting && castPlayer != null) castPlayer else exoPlayer

    // Seleciona uma faixa de ÁUDIO específica (índice no audioGroups)
    fun selectAudio(index: Int) {
        val g = audioGroups.getOrNull(index) ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, 0))
            .build()
    }
    fun enableTextGroup(g: androidx.media3.common.Tracks.Group) {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, 0))
            .build()
    }
    fun disableText() {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
            .build()
    }
    // Legenda que liga sozinha. Com a legenda ligada no perfil (subWanted) é a completa, na ordem de
    // SubLangs.choose (faixa do vídeo e externa no idioma do perfil, depois o idioma vizinho). Sem completa,
    // ou com a legenda desligada, é a forçada do mesmo idioma quando "Legenda forçada automática" está
    // ligada. Escolha à mão no vídeo atual manda, e idioma que a pessoa não escolheu não liga.
    fun pickAutoSub() {
        val forcedOn = progressVm.forcedSubs
        if (subPicked || (!subWanted && !forcedOn)) return
        val formats = textGroups.map { it.getTrackFormat(0) }
        val embeddedLang = formats.map { it.language }
        val embeddedForced = formats.map { SubLangs.isForced((it.selectionFlags and androidx.media3.common.C.SELECTION_FLAG_FORCED) != 0, it.label) }
        val externalLang = externalSubs.map { it.lang }
        val externalForced = externalSubs.map { SubLangs.isForced(false, it.label) }
        val pick = (if (subWanted) SubLangs.choose(embeddedLang, externalLang, subLang, embeddedForced, externalForced) else null)
            ?: (if (forcedOn) SubLangs.chooseForced(embeddedLang, externalLang, subLang, embeddedForced, externalForced) else null)
            ?: return
        if (pick.embedded) {
            selectedSubUrl = null
            enableTextGroup(textGroups[pick.index])
            subtitleOn = true
        } else {
            if (subtitleOn) disableText()
            subtitleOn = false
            selectedSubUrl = externalSubs[pick.index].url
        }
    }
    // Escolha à mão. Vale para o vídeo atual e vira a preferência do perfil (ligada ou não), para
    // o próximo episódio e a próxima sessão abrirem do mesmo jeito.
    fun pickSub(g: androidx.media3.common.Tracks.Group?, ext: com.joabtv.app.data.remote.ExternalSub?) {
        subPicked = true
        when {
            g != null -> { selectedSubUrl = null; enableTextGroup(g); subtitleOn = true }
            ext != null -> { if (subtitleOn) disableText(); subtitleOn = false; selectedSubUrl = ext.url }
            else -> { disableText(); subtitleOn = false; selectedSubUrl = null }
        }
        subWanted = g != null || ext != null
        progressVm.subtitleOn = subWanted
    }

    // ── Som de outra fonte ──
    fun saveExt() {
        val src = extSource
        progressVm.saveExtAudio(extKey, src?.let { sourceSig(it, title) }, audioDelay)
    }
    fun dropExt() {
        extGeneration++
        stopAutoSync()
        extSync?.release()
        extSync = null; extSource = null; extUrl = null; extHeld = false; extPreparing = false; syncBarOpen = false
        extEnvelope = null
        extData = null
        subTry?.job?.cancel(); subTry = null
    }
    fun stopAutoSync() { autoJob?.cancel(); autoJob = null; autoBusy = false; autoDecoding = false; autoNote = "" }

    /** Legendas do vídeo que toca. Ficam guardadas enquanto o vídeo for o mesmo, e leitura que falhou é tentada de novo. */
    private fun mainSubsAsync(): kotlinx.coroutines.Deferred<List<SubTrack>?>? {
        val (factory, uri) = mainData ?: return null
        mainSubs?.takeIf { it.first == uri }?.let { return it.second }
        lateinit var job: kotlinx.coroutines.Deferred<List<SubTrack>?>
        job = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val tracks = runCatching { embeddedSubs(factory, uri) }.getOrNull()
            if (tracks == null && mainSubs?.second === job) mainSubs = null
            tracks
        }
        mainSubs = uri to job
        job.start()
        return job
    }

    /**
     * Começa a comparar as legendas do vídeo e da outra fonte, em paralelo com o que estiver acontecendo. Null quando
     * um dos dois não é arquivo direto. [fresh] é a escolha de uma fonte nova como som. Nela, resposta que chega antes
     * de o som entrar já põe o som no lugar.
     */
    private fun startSubTry(generation: Long, fresh: Boolean): SubTry? {
        val (factory, uri) = extData ?: return null
        val main = mainSubsAsync() ?: return null
        val st = SubTry(generation)
        subTry = st
        st.job = scope.launch {
            val g = runCatching {
                kotlinx.coroutines.withTimeout(20_000) {
                    val other = async { embeddedSubs(factory, uri) }
                    val mine = main.await().orEmpty()
                    val theirs = other.await()
                    val around = exoPlayer.currentPosition / 1000.0
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SubtitleSync.find(mine, theirs, around) }
                }
            }.getOrNull()
            ensureActive()
            android.util.Log.i("ExtAudio", "pista da legenda $g")
            st.guess = g?.takeIf { it.sure }
            st.done = true
            val sure = st.guess ?: return@launch
            if (fresh && subTry === st && generation == extGeneration && extReadyGeneration != generation &&
                audioDelay == 0.0 && kotlin.math.abs(sure.delaySec) > 0.04) {
                audioDelay = sure.delaySec
                st.applied = true
            }
        }
        return st
    }
    fun extSelected(src: MoviePlayerSource): Boolean = extUrl == src.url && extSource?.addon == src.addon && extSource?.stream?.headers == src.stream?.headers
    /** Por que [src] não serve como som de outra fonte, ou "" se serve. Magnet e NZB viram link direto pelo debrid. */
    fun extBlock(src: MoviePlayerSource): String =
        extAudioBlock(src.url, !src.stream?.nzbUrl.isNullOrBlank() || com.joabtv.app.data.remote.nzbLink(src.url) != null, episodeVm.debridLabel())
    /**
     * Liga o som de [src] com a imagem atual. [onDone] diz se deu certo. [sync] é a escolha de uma fonte nova, e aí as
     * legendas dos dois arquivos já são comparadas enquanto o som abre.
     */
    fun setExt(src: MoviePlayerSource, sync: Boolean = false, onDone: (Boolean) -> Unit) {
        dropExt()
        val generation = extGeneration
        extSource = src
        extUrl = src.url // aparece marcada na hora, e o segundo toque não faz nada enquanto abre
        extPreparing = true
        fun giveUp(message: String) {
            if (generation != extGeneration || extUrl != src.url) return
            dropExt()
            toastMsg = message
            onDone(false)
        }
        scope.launch {
            // Mesmo caminho da fonte principal. Magnet e NZB viram link direto pelo debrid, e o link próprio da fonte leva os cabeçalhos dela.
            var play = src.url
            val nzb = src.stream?.nzbUrl?.takeIf { it.isNotBlank() } ?: com.joabtv.app.data.remote.nzbLink(src.url)
            if (nzb != null || TorrentMagnet.isMagnet(src.url)) {
                val result = if (nzb != null) episodeVm.debridResolveUsenet(nzb, curSeason, curEpisode)
                else episodeVm.debridResolve(src.url, curSeason, curEpisode)
                if (result is com.joabtv.app.data.debrid.DebridResolve.Ok) play = result.url
                else return@launch giveUp(
                    ((result as? com.joabtv.app.data.debrid.DebridResolve.Failed)?.message
                        ?: if (nzb != null) "O TorBox ainda não tem esse NZB pronto" else "${episodeVm.debridLabel()} não tem esse arquivo pronto") + ". Voltou o som original."
                )
            }
            if (generation != extGeneration || extUrl != src.url) return@launch
            val headers = if (play == src.url) src.stream?.headers.orEmpty() else emptyMap()
            val resolved = resolveAdaptivePlayback(play, headers)
            val item = try {
                mediaItemFor(context, resolved?.url ?: play).buildUpon().apply { if (resolved != null) setMimeType(resolved.mimeType) }.build()
            } catch (_: com.joabtv.app.data.torrent.TorrentUnavailable) {
                return@launch giveUp("Este aparelho não toca torrent.")
            }
            if (generation != extGeneration || extUrl != src.url) return@launch
            // Arquivo direto. O ajuste sozinho lê os horários da legenda embutida dele pelo mesmo caminho de dados.
            if (resolved == null) item.localConfiguration?.uri?.let { extData = dataSourceFactory(context, headers, play, metered = false) to it }
            if (sync) startSubTry(generation, fresh = true)
            val envelope = SyncEnvelope(EXT_SYNC_FRAMES)
            val ext = ExoPlayer.Builder(context)
                .setRenderersFactory(envelopeRenderers(context, envelope))
                .setLoadControl(extAudioLoadControl())
                .setMediaSourceFactory(mediaSourceFactory(context, headers, play, audioOnly = true)).build().apply {
                // Só o som. Sem decodificar nem guardar imagem e legenda.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
                    .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true)
                    .setPreferredAudioLanguage("pt")
                    .build()
                setMediaItem(item)
            }
            extPreparing = false
            extEnvelope = envelope
            extSync = ExtAudioSync(
                exoPlayer, ext, scope, audioDelay, mainEnvelope, envelope,
                baseSpeed = { speeds[speedIdx] },
                onHold = { if (generation == extGeneration) extHeld = it },
                onReady = { if (generation == extGeneration && extSelected(src)) { extReadyGeneration = generation; saveExt(); onDone(true) } },
                onError = { msg ->
                    if (generation == extGeneration && extSelected(src)) { extSync = null; dropExt(); toastMsg = msg; onDone(false) }
                },
            )
        }
    }
    /**
     * Ajuste sozinho. Primeiro a legenda. A diferença entre o horário da mesma fala no vídeo e na outra fonte é o
     * atraso do som (SubtitleSync), e a mesma legenda nos dois arquivos resolve na hora, sem ouvir nada. Depois o
     * som. Compara o som do vídeo com o da outra fonte e aplica o atraso achado. Com a pista da legenda vale a
     * primeira resposta segura. Sem ela, só duas respostas seguras iguais (até 30 ms), com 5 s de som entre uma e
     * outra. Desiste se a pessoa mexer na sincronia no meio. [manual] veio do botão, senão é a tentativa de quando o
     * som entra. Com o som de outra fonte o som do vídeo fica desligado, e só volta, mudo, enquanto esta comparação
     * pelo som ouve os dois.
     */
    fun autoSync(manual: Boolean) {
        if (autoJob?.isActive == true) return
        val ext = extEnvelope ?: return
        val sync = extSync ?: return
        val generation = extGeneration
        autoBusy = true; autoNote = ""
        autoJob = scope.launch {
            // Acabou de ouvir (achou, desistiu ou foi cancelado). O som do vídeo sai de novo e os tocadores param de medir.
            try {
                var mine = audioDelay
                // A comparação das legendas (a da escolha da fonte, ou uma nova). prior é o atraso que ela achou, e moved
                // diz que ela já mudou a sincronia nesta tentativa.
                val st = subTry?.takeIf { it.generation == generation } ?: startSubTry(generation, fresh = false)
                var prior: Double? = null
                var moved = st?.applied == true
                /** Usa o atraso que a legenda achou. Devolve true quando o ajuste acaba ali. */
                fun useSub(g: SubGuess): Boolean {
                    prior = g.delaySec
                    // No botão quem decide o valor fino é o som. A legenda só mexe quando a diferença é grande.
                    if (kotlin.math.abs(g.delaySec - audioDelay) > 0.04) {
                        audioDelay = g.delaySec; mine = g.delaySec; moved = true
                    }
                    // Legenda igual nos dois arquivos, na tentativa de quando o som entra. Não precisa ouvir.
                    return g.exact && !manual
                }
                // A legenda tem até 3 s para responder antes de a escuta começar. Resposta que chega depois é conferida a cada tentativa.
                if (st != null && !st.done) kotlinx.coroutines.withTimeoutOrNull(3_000) { st.job?.join() }
                var prev: Double? = null
                var heard = 0L
                val limit = if (manual) 120_000L else 180_000L
                var found: Double? = null
                var note = ""
                var hinted = 0
                while (true) {
                    // A pessoa mexeu na sincronia ou trocou o som. Vale o que ela fez.
                    if (generation != extGeneration || audioDelay != mine) { autoBusy = false; return@launch }
                    val sub = st?.guess
                    if (prior == null && sub != null && useSub(sub)) { found = sub.delaySec; break }
                    // A pista da legenda vale nas quatro primeiras tentativas. Se o som não confirma perto dela, a legenda de
                    // um dos arquivos pode estar fora de sincronia, e a busca volta a ser a inteira, com a regra das duas respostas.
                    val near = prior?.takeIf { hinted < 4 }
                    if (prior != null) hinted++
                    val blocked = mainEnvelope.blocked ?: ext.blocked
                    if (blocked != null) {
                        // Remux. O som vai codificado direto ao receptor. Os dois passam a sair decodificados pelo aparelho
                        // enquanto o ajuste ouve, quando ele tem decodificador para os dois lados. Senão fica o aviso.
                        if (!sync.decode()) { note = mainEnvelope.blocked ?: ext.blocked ?: blocked; break }
                        autoDecoding = true
                    }
                    // Daqui em diante a resposta vem do som, e os dois tocadores passam a medir o que tocam.
                    sync.listen(true)
                    val g = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { delayFinder.find(mainEnvelope, ext, near) }
                    android.util.Log.i("ExtAudio", "ajuste sozinho depois de ${heard / 1000} s, pista $near, $g")
                    if (g != null && g.sure) {
                        val p = prev
                        // Com a pista a primeira resposta segura vale. Sem ela, duas iguais.
                        if (near != null || (p != null && kotlin.math.abs(p - g.delaySec) <= 0.03)) { found = Math.round(g.delaySec * 1000) / 1000.0; break }
                        prev = g.delaySec
                    } else prev = null
                    // Na tentativa de quando o som entra, com a legenda já aplicada, 45 s de escuta bastam.
                    if (heard >= (if (prior != null && !manual) 45_000L else limit)) { note = "Não achei com segurança. Ajuste com os botões."; break }
                    // Só conta o tempo com o vídeo tocando. Parado não chega som novo. Som que o app descobre que não ouve
                    // (vai direto ao receptor) encerra a espera na hora.
                    var waited = 0L
                    while (waited < 5_000 && mainEnvelope.blocked == null && ext.blocked == null) { delay(500); if (exoPlayer.isPlaying) waited += 500 }
                    heard += waited
                }
                if (generation != extGeneration || audioDelay != mine) { autoBusy = false; return@launch }
                // Sem resposta do som (ou som que o app não ouve), fica o atraso da legenda.
                val d = found ?: prior
                if (d != null) {
                    // Na tentativa de quando o som entra, diferença pequena não vale um corte no som. Também não vale um
                    // segundo corte depois que a legenda já pôs o som no lugar.
                    val worth = manual || kotlin.math.abs(d - audioDelay) > 0.04
                    val changed = worth || moved
                    if (worth) audioDelay = d
                    note = if (changed) "Achei. " + audioDelayLabel(audioDelay) + "." else "Os dois já estavam juntos."
                    android.util.Log.i("ExtAudio", "ajuste sozinho achou, atraso $audioDelay s")
                }
                autoBusy = false
                autoNote = note
                if (!syncBarOpen) toastMsg = when {
                    d != null -> "Sincronia do som acertada sozinha (${audioDelayLabel(audioDelay).lowercase()})"
                    manual || mainEnvelope.blocked != null || ext.blocked != null -> note
                    else -> "Não deu para acertar a sincronia sozinho. Se a voz não bater, use Ajustar sincronia."
                }
            } finally {
                sync.listen(false)
                autoDecoding = false
            }
        }
    }

    // ── Sincronia da legenda de fora ──
    // A régua é a legenda embutida do vídeo, que está no tempo dele (SubtitleSync.fit). A conta só lê o índice do vídeo
    // que já toca, pelo mesmo leitor do som de outra fonte, e só os horários entram nela.

    /** Joga fora a conta em andamento e a linha dela. Vale para toque no atraso, legenda nova e vídeo novo. */
    private fun subBump() {
        subGen++
        subFitJob?.cancel(); subFitJob = null
        subFitBusy = false; subFitNote = ""
    }

    /** Legenda ou vídeo novo. Nada do par anterior passa para o novo. */
    fun subReset() { subBump(); subDelay = 0.0; subScale = 0 }

    /** Chave do par de fonte e legenda que toca. Null sem legenda de fora ou sem a fonte na lista. */
    fun currentSubPair(): String? {
        val url = selectedSubUrl ?: return null
        val src = currentSources.getOrNull(currentSourceIdx)?.takeIf { it.url == streamUrl }
            ?: currentSources.firstOrNull { it.url == streamUrl } ?: return null
        return subPairKey(type, tmdbId, curSeason, curEpisode, sourceSig(src, title), url)
    }

    /** O tipo do vídeo deixa comparar. P2P, NNTP do app, HLS e DASH ficam de fora. */
    fun subFitApt(): Boolean {
        val (_, uri) = mainData ?: return false
        if (playVia == "p2p") return false
        // Link .m3u8 ou .mpd chega aqui com mainData, porque o tipo vem do nome. O índice dele não é de MKV.
        val mime = exoPlayer.currentMediaItem?.localConfiguration?.mimeType
        return androidx.media3.common.util.Util.inferContentTypeForUriAndMimeType(uri, mime) == androidx.media3.common.C.CONTENT_TYPE_OTHER
    }

    /** Vídeo apto para a conta. Legenda de fora com as falas carregadas e vídeo que dá para ler por pedaço. */
    fun subFitReady(): Boolean = selectedSubUrl != null && externalCues.isNotEmpty() && subFitApt()

    /**
     * Camadas 1 e 2, a cada legenda de fora ou vídeo novo. Zera o par, aplica o ajuste à mão salvo assim que as falas
     * carregam e, sem ele, faz a conta sozinha 3 s depois do último destes dois eventos, falas carregadas e vídeo pronto.
     */
    suspend fun subFitAuto() {
        subReset()
        if (selectedSubUrl == null || externalCues.isEmpty()) return
        val saved = currentSubPair()?.let { progressVm.subPick(it) }
        if (saved != null) {
            subDelay = saved.delaySec
            subScale = saved.scale.takeIf { it in SubtitleSync.SCALES.indices } ?: 0
            subFitNote = "Usando o seu ajuste salvo"
            if (kotlin.math.abs(subDelay) >= 0.005 || subScale != 0) toastMsg = "Legenda com o seu ajuste salvo (${subSyncNote(subDelay, subScale)})"
            return
        }
        if (!progressVm.subAutoSync) return
        val gen = subGen
        // Espera o vídeo atual ficar pronto, para não disputar a rede com o começo dele.
        snapshotFlow { readyUrl }.first { it != null && it == streamUrl }
        delay(3_000)
        // Toque no atraso ou o botão no meio da espera mandam.
        if (gen == subGen && subFitNote.isEmpty()) subFitRun(manual = false)
    }

    /**
     * Conta da legenda de fora, sozinha ou pelo botão Ajustar sozinho ([manual]). Lê as faixas do vídeo com prazo de
     * 20 s, compara em Dispatchers.Default e aplica só o apply. Resultado de outro subGen é jogado fora.
     */
    fun subFitRun(manual: Boolean) {
        if (subFitBusy || !subFitReady()) return
        val key = currentSubPair()
        // A conta sozinha não roda para par com ajuste à mão salvo.
        if (!manual && key != null && progressVm.subPick(key) != null) return
        val gen = subGen
        val cues = externalCues
        val lang = externalSubs.firstOrNull { it.url == selectedSubUrl }?.lang.orEmpty()
        val curDelay = subDelay
        val curScale = subScale
        subFitBusy = true; subFitNote = ""
        subFitJob = scope.launch {
            val tracks = runCatching { kotlinx.coroutines.withTimeout(20_000) { mainSubsAsync()?.await() } }.getOrNull()
            ensureActive()
            if (gen != subGen) return@launch
            if (tracks == null) {
                android.util.Log.i("SubFit", "leitura do vídeo falhou ou passou de 20 s")
                subFitBusy = false; subFitNote = "Não deu para ler o vídeo agora. Tente de novo."
                return@launch
            }
            val ext = LongArray(cues.size) { cues[it].start }
            val around = exoPlayer.currentPosition / 1000.0
            // Erro na conta vira o mesmo aviso de leitura, sem derrubar o player. Cancelamento passa direto.
            val r = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { SubtitleSync.fit(tracks, ext, lang, around, curDelay, curScale) }
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
            if (r == null) {
                android.util.Log.i("SubFit", "${if (manual) "botão" else "sozinha"} erro na conta")
                if (gen == subGen) { subFitBusy = false; subFitNote = "Não deu para ler o vídeo agora. Tente de novo." }
                return@launch
            }
            android.util.Log.i("SubFit", "${if (manual) "botão" else "sozinha"} ${r.state} ${r.why} z ${r.z} escala ${r.scale} atraso ${r.delaySec}")
            if (gen != subGen) return@launch
            subFitBusy = false
            subFitNote = when (r.state) {
                "apply" -> {
                    subDelay = r.delaySec; subScale = r.scale
                    // No botão o valor achado toma o lugar do par salvo, e a conta sozinha volta a cuidar dele.
                    if (manual && key != null) progressVm.saveSubPick(key, null)
                    if (!manual || !(sourcePanelOpen && panelKind == "subs")) toastMsg = "Legenda ajustada sozinha (${subSyncNote(r.delaySec, r.scale)})"
                    "Ajustada sozinha. " + subDelayLabel(r.delaySec, r.scale)
                }
                "same" -> "A legenda já estava no tempo"
                "noref" -> SUBFIT_NOREF
                else -> "Não achei com segurança. Ajuste com os botões."
            }
        }
    }

    /** Botões de atraso. Somam em segundos do vídeo, arredondam a centésimos e gravam o par. Mexer à mão sempre manda. */
    fun subStep(step: Double) { subBump(); subDelay = addDelay(subDelay, step); saveSubPick() }

    /** Voltar ao tempo original. Grava atraso 0 e escala 0, e a conta sozinha deixa de rodar para o par. */
    fun subOriginal() { subBump(); subDelay = 0.0; subScale = 0; saveSubPick() }

    private fun saveSubPick() {
        val key = currentSubPair() ?: return
        progressVm.saveSubPick(key, com.joabtv.app.data.local.SubSyncPick(subDelay, subScale, System.currentTimeMillis()))
    }
    // ── Gestos de volume (direita) e brilho (esquerda) — só celular (toque) ──
    val audioManager = run { context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val activity = run { context as? android.app.Activity }
    val maxVol = run { audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) }
    var volLevel by run {
        mutableFloatStateOf(audioManager.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / maxVol)
    }
    var brightLevel by run {
        mutableFloatStateOf((activity?.window?.attributes?.screenBrightness ?: 0.5f).let { if (it < 0f) 0.5f else it })
    }
    fun changeVolume(deltaFrac: Float) {
        volLevel = (volLevel + deltaFrac).coerceIn(0f, 1f)
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (volLevel * maxVol).toInt(), 0)
        gestureHud = "Volume" to volLevel
    }
    fun changeBrightness(deltaFrac: Float) {
        val a = activity ?: return
        brightLevel = (brightLevel + deltaFrac).coerceIn(0.02f, 1f)
        a.window.attributes = a.window.attributes.apply { screenBrightness = brightLevel }
        gestureHud = "Brilho" to brightLevel
    }
    // Poll de posição + salva progresso a cada ~10s (Continuar assistindo)
    var markedWatchedEp by run { mutableIntStateOf(-1) }
    fun seekBy(deltaMs: Long) {
        val p = currentPlayer()
        // Fonte ainda abrindo, não há o que pular. O tempo inventado aqui passaria por cima do ponto salvo na saída ou na troca de fonte.
        if (p.mediaItemCount == 0) { controlsVisible = true; return }
        val d = if (duration > 0) duration else p.duration.coerceAtLeast(0L)
        val target = (p.currentPosition + deltaMs).coerceIn(0L, if (d > 0) d else Long.MAX_VALUE)
        p.seekTo(target); position = target; controlsVisible = true
    }
    fun togglePlay() { currentPlayer().let { it.playWhenReady = !it.playWhenReady }; controlsVisible = true }
    fun applyPlaying(play: Boolean) { currentPlayer().playWhenReady = play; controlsVisible = true }

    // ── Melhorar imagem ──
    /** Põe o efeito no player ou tira, pelo que o perfil escolheu e pelo vídeo em uso. Mexer só nos números não passa pelo setVideoEffects. */
    fun syncImageEffect() {
        val want = imageEnhance.isOn && !hdrVideo && !casting
        val wantUp = want && imageEnhance.upscaler != ImageUpscaler.OFF
        val current = imageEffect
        current?.params = if (want) imageEnhance.shaderParams() else ImageShaderParams.NONE
        // O tamanho de saída do efeito só é decidido quando o caminho é montado. Ligar ou desligar o Upscaler, ou a tela mudar muito
        // de tamanho, pede um efeito novo.
        val surface = if (wantUp) exoPlayer.surfaceSize else androidx.media3.common.util.Size.UNKNOWN
        val stale = current != null && (current.upscale != wantUp || (wantUp && surfaceMoved(surface.width, surface.height)))
        if (want == imageEffectLive && !stale) return
        // Parado nada mexe no renderer. O pedido fica anotado e o play aplica. Os números dos ajustes já entraram no efeito que existe.
        if (exoPlayer.mediaItemCount > 0 && !exoPlayer.playWhenReady) { effectSyncPending = true; return }
        effectSyncPending = false
        // O renderer de vídeo só monta o caminho dos efeitos quando é ligado, e o player ainda sem mídia vai ligá-lo já com a lista.
        val beforeFirstOpen = exoPlayer.mediaItemCount == 0
        val next = if (want) ImageEnhanceEffect(wantUp, surface.width.coerceAtLeast(0), surface.height.coerceAtLeast(0))
            .also { it.params = imageEnhance.shaderParams() } else null
        val done = runCatching { exoPlayer.setVideoEffects(if (next != null) listOf(next) else emptyList()) }.isSuccess
        imageEffect = if (done) next else null
        imageEffectLive = want && done
        if (imageEffectLive) {
            effectTargetW = next?.targetWidth ?: 0; effectTargetH = next?.targetHeight ?: 0
            imageEffectSince = android.os.SystemClock.elapsedRealtime()
            // Ligado no meio do vídeo, o renderer já foi ligado sem o caminho. Reabrir a mesma mídia no mesmo ponto faz ele montar.
            if (!effectPathBuilt && !beforeFirstOpen) reopenForEffects()
            effectPathBuilt = true
        }
        if (want && !done) turnOffImage("Este aparelho não aceitou melhorar a imagem. Voltei ao normal.")
    }
    /** O play voltou. Aplica o que ficou anotado enquanto o vídeo estava parado. */
    fun resumeEffects() { if (effectSyncPending) syncImageEffect() }
    /** A superfície de vídeo mudou o bastante (mais de 15%) em relação à que o efeito atual usou para decidir a ampliação. */
    private fun surfaceMoved(w: Int, h: Int): Boolean =
        w > 0 && h > 0 && (effectTargetW <= 0 || kotlin.math.abs(w - effectTargetW) > effectTargetW * 0.15f || kotlin.math.abs(h - effectTargetH) > effectTargetH * 0.15f)
    /** O que o Upscaler está fazendo com o vídeo de agora, em poucas palavras para o painel. Vazio quando ele está desligado. */
    fun upscaleStatus(): String {
        if (imageEnhance.upscaler == ImageUpscaler.OFF) return ""
        // Parado, o Upscaler pedido só entra quando o vídeo voltar a tocar, e a conta de tamanho ainda não vale.
        if (paused && !upscaleLive && !hdrVideo) return "Amplia ao tocar"
        val src = exoPlayer.videoFormat
        if (src == null || src.height <= 0) return "Amplia ao tocar"
        val surface = exoPlayer.surfaceSize
        val out = upscaleOutput(src.width, src.height, surface.width, surface.height) ?: return "Só afia a imagem"
        return "${src.height}p para ${(out.second + 5) / 10 * 10}p"
    }
    /** Altura do vídeo que vem do arquivo. Com o Upscaler ligado o player informa a altura já ampliada, e as contas de fonte olham a original. */
    fun sourceHeight(): Int {
        val original = if (upscaleLive) exoPlayer.videoFormat?.height ?: 0 else 0
        return if (original > 0) original else exoPlayer.videoSize.height
    }
    /** Largura do vídeo que vem do arquivo, com a mesma regra da altura. */
    fun sourceWidth(): Int {
        val original = if (upscaleLive) exoPlayer.videoFormat?.width ?: 0 else 0
        return if (original > 0) original else exoPlayer.videoSize.width
    }
    /** Para e prepara de novo a mesma mídia, no mesmo ponto e com o mesmo play ou pausa. O renderer de vídeo se reinicia e lê os efeitos. */
    private fun reopenForEffects() {
        val at = exoPlayer.currentPosition
        val play = exoPlayer.playWhenReady
        exoPlayer.stop()
        exoPlayer.prepare()
        exoPlayer.seekTo(at)
        exoPlayer.playWhenReady = play
    }
    /** O que a pessoa está vendo no painel. Vale na hora, e [commitImage] grava no perfil quando ela solta o dedo. */
    fun previewImage(next: ImageEnhance) {
        imageEnhance = next.normalized()
        syncImageEffect()
        // Parado a imagem não muda na hora, e sem o aviso parece que o ajuste não pegou.
        if (paused) toastMsg = "Vídeo parado. A melhoria entra quando ele voltar a tocar."
    }
    fun commitImage() { progressVm.imageEnhance = imageEnhance.encode() }
    fun turnOffImage(message: String) {
        imageEnhance = ImageEnhance.OFF
        progressVm.imageEnhance = ""
        syncImageEffect()
        toastMsg = message
    }
    /** No celular abre o painel com barras. Na TV abre a lista do controle, onde o OK anda um degrau de cada ajuste. */
    fun openImagePanel() {
        if (isTv) { openDpadPanel("image"); return }
        imagePanelOpen = true; controlsVisible = false; chipFocused = false
    }
    /** Falha do processamento de vídeo com a melhoria ligada. Desliga a melhoria e segue do mesmo ponto, sem trocar de fonte. */
    fun handleImageEffectError(error: androidx.media3.common.PlaybackException): Boolean {
        if (!imageEffectLive || error.errorCode != androidx.media3.common.PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED) return false
        val at = exoPlayer.currentPosition
        turnOffImage("Não deu para melhorar a imagem neste aparelho. Voltei ao normal.")
        exoPlayer.prepare()
        exoPlayer.seekTo(at)
        return true
    }
    /** Muita queda de quadro logo depois de ligar é aparelho que não aguenta. Desliga e avisa. */
    fun watchImageDrops(dropped: Int) {
        if (!imageEffectLive || dropped < 24 || !ImageEnhanceGuard.dropGuard) return
        val since = android.os.SystemClock.elapsedRealtime() - imageEffectSince
        if (since !in 3_000L..30_000L) return
        // O Upscaler é a parte mais pesada. Se ele estiver ligado sai primeiro, e os ajustes só caem se o vídeo continuar falhando.
        if (imageEnhance.upscaler != ImageUpscaler.OFF) {
            previewImage(imageEnhance.withUpscaler(ImageUpscaler.OFF)); commitImage()
            toastMsg = "O Upscaler deixou o vídeo pesado neste aparelho. Desliguei só ele."
        } else turnOffImage("A melhoria deixou o vídeo pesado neste aparelho. Desliguei.")
    }
    fun isHdr(format: androidx.media3.common.Format?): Boolean {
        if (format == null) return false
        val transfer = format.colorInfo?.colorTransfer
        return transfer == androidx.media3.common.C.COLOR_TRANSFER_ST2084 || transfer == androidx.media3.common.C.COLOR_TRANSFER_HLG ||
            format.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
    }

    // Picture-in-Picture: mini tela pra continuar assistindo em outros apps (API 26+).
    fun enterPip() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        val act = activity ?: return
        val params = android.app.PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational(16, 9))
            .build()
        runCatching { act.enterPictureInPictureMode(params) }
    }
    val inPip get() = PipState.inPip.value
    // Grava o ponto do episódio ATUAL (não o que abriu a tela), no laço, na pausa, na saída e antes de trocar de fonte ou de episódio.
    // Só vale depois que alguma fonte dele tocou. Quem desistia com a fonte carregando gravava o mesmo ponto com hora nova, por cima do
    // que viu depois em outro aparelho, e sem duração se o arquivo nem respondeu. Transmitindo, quem toca é a TV.
    /** Aviso aos serviços (Trakt, Simkl e outros). */
    fun tell(action: String, pos: Long = position) {
        if (!notice) progressVm.scrobble(action, tmdbId, type, curSeason, curEpisode, pos, duration)
    }
    fun saveNow(pos: Long = position, stopped: Boolean = false) {
        if (notice || pos <= 0 || (playedUrls.isEmpty() && !casting)) return
        val curEp = if (type == "SERIES" && curEpisode > 0) "T$curSeason:E$curEpisode" else lastEpisode
        progressVm.save(tmdbId, type, title, posterUrl, pos, duration, curEp, streamUrl ?: activeUrl, preferredAddon, stopped)
    }
    // Troca de episódio (séries) mantendo a MESMA fonte. Recarrega a lista de fontes
    // do novo episódio e atualiza o seletor — antes ficava preso na fonte do anterior.
    // Coloca no ar a lista de fontes de um episódio já resolvido. Mantém a MESMA fonte (label)
    // do episódio anterior quando ela existe na lista nova; senão pega a de melhor qualidade.
    fun applyEpisodeSources(list: List<MoviePlayerSource>, idx: Int, targetEp: Int, targetSeason: Int) {
        val chosen = list.getOrNull(idx) ?: return
        tell("stop")
        notice = false
        position = 0L
        duration = 0L
        markedWatchedEp = -1
        introSkippedEp = -1
        skipSegs = null
        playbackEnded = false
        currentSources = list
        currentSourceIdx = idx
        currentSourceLabel = chosen.label
        movieStarted = false
        movieErrored = false
        sourceFailed = false
        exoPlayer.stop()
        // Só parado, o player ainda informa o tempo do episódio anterior, e a tela lia esse tempo já com o número do novo. O novo era
        // dado como visto e, se a primeira fonte dele falhasse, a seguinte abria nesse ponto. Sem a mídia o tempo volta a zero.
        exoPlayer.clearMediaItems()
        reloadToken++
        curSeason = targetSeason
        curEpisode = targetEp
        prefetchedEp = -1                   // libera o prefetch do sucessor deste episódio
        triedUrls.clear(); playedUrls.clear()
        triedUrls += chosen.url
        failedAddons.clear(); wrongUrls.clear(); upgradeDone = false
        // Episódio novo desliga o som de outra fonte e a sincronia da legenda. O som salvo
        // volta sozinho quando a mesma fonte aparecer no episódio novo.
        dropExt(); extRestored = false; subReset()
        didSeek = true; pendingSeekMs = 0   // novo episódio começa do início
        activeUrl = chosen.url
        streamUrl = chosen.url
        // switching continua true até o ExoPlayer chegar em STATE_READY (sem piscada da cena velha).
    }

    fun goToEpisode(target: Int, targetSeason: Int = curSeason) {
        if (type != "SERIES" || target < 1 || targetSeason < 1 || switching) return
        // Salva o progresso do episódio ATUAL antes de trocar (senão perde a posição ao avançar).
        saveNow()
        userLockedSource = pinnedSource // novo episódio destrava, a não ser que esteja fixada
        controlsVisible = true
        switching = true         // feedback imediato na tela
        // 0) PRÉ-CARREGADO no meio do episódio anterior → troca sem rede nenhuma.
        val cached = episodeVm.cachedEpisodeSources(tmdbId, targetSeason, target)
        scope.launch {
            var started = false
            fun receive(list: List<MoviePlayerSource>, done: Boolean) {
                if (started) {
                    mergeSources(list)
                    return
                }
                val index = automaticIndex(list, targetSeason, target, early = !done)
                if (index < 0) return
                applyEpisodeSources(list, index, target, targetSeason)
                started = true
            }
            val all = cached ?: episodeVm.stremioEpisodeSourcesProgressive(tmdbId, targetSeason, target) { receive(it, false) }
            receive(all, true)
            if (!started) { switching = false; sourceFailed = true }
        }
    }
    fun skipCurrentSegment(): Boolean {
        if (!movieStarted) return false
        val segment = calculateActiveSegment(skipSegs, introMark, type, curEpisode, introSkippedEp, position) ?: return false
        showNextPrompt = false
        when {
            segment.isNext && hasNextEpisode -> playNextEpisode()
            segment.isNext && hasNextSeason -> goToNextSeason()
            else -> {
                val target = segment.targetMs.coerceIn(0L, duration.coerceAtLeast(0L))
                currentPlayer().seekTo(target)
                position = target
                if (segment.isIntro) introSkippedEp = curEpisode
            }
        }
        return true
    }

    fun playNextEpisode() { showNextPrompt = false; if (hasNextEpisode) goToEpisode(curEpisode + 1) }
    // Próxima TEMPORADA: episódio 1 da temporada seguinte (mesma fonte quando existir).
    fun goToNextSeason() {
        if (type != "SERIES" || !hasNextSeason) return
        showNextPrompt = false
        goToEpisode(1, curSeason + 1)
    }
    // Aplica a fonte no índice dado (identidade por ÍNDICE, não por label — labels se repetem,
    // e resolver por label causava troca infinita / duas fontes "ativas" ao mesmo tempo).
    // manual=true: usuário escolheu no seletor → trava o auto-fallback (não pula, "mantém").
    fun applyMovieSource(idx: Int, manual: Boolean = false) {
        val src = currentSources.getOrNull(idx) ?: return
        sourceFailed = false
        if (movieStarted) saveNow()
        userLockedSource = manual || pinnedSource
        // Escolha à mão vira a preferência levada pros próximos episódios. Troca automática
        // (fallback por erro) NÃO mexe nisso, senão uma falha pontual sequestraria a escolha.
        if (manual) {
            preferredAddon = src.addon
            preferredQuality = sourceQualityRank(src.label)
        }
        // O painel fecha só por quem escolheu (onPick e OK). Troca automática (corrida de espelhos,
        // fonte lenta) não fecha o painel que o controle remoto está usando.
        // A imagem passou a ser a fonte que dava o som. Volta o som da própria fonte.
        if (extSelected(src)) dropExt()
        currentSourceIdx = idx
        currentSourceLabel = src.label
        // Posição a manter na nova fonte. Se o player ainda NÃO tocou nada (troca automática
        // logo na abertura), currentPosition é 0 — nesse caso PRESERVA o pendingSeekMs original
        // (o "continuar assistindo"). Sem isso a troca de fonte zerava o progresso salvo.
        // O tempo do vídeo de aviso não é o do título, então fica o ponto de antes dele.
        val live = runCatching { exoPlayer.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
        val keep = if (notice) 0L else maxOf(live, position.coerceAtLeast(0L))
        pendingSeekMs = if (keep > 0) keep else pendingSeekMs
        didSeek = false
        movieStarted = false
        movieErrored = false
        exoPlayer.stop()
        // Parado, o player ainda informa o tempo do aviso. Sem a mídia ele volta a zero.
        if (notice) { notice = false; position = 0L; exoPlayer.clearMediaItems() }
        // A prévia da barra segurava uma conexão aberta no link da fonte velha até sair do player. Host que aceita
        // uma conexão por vez deixava a fonte nova em 0 KB/s, e só saindo e escolhendo pelo detalhe ela abria.
        ScrubThumbnailer.release()
        activeUrl = src.url
        streamUrl = src.url
        reloadToken++
    }
    // A seleção do painel abre primeiro o item escolhido.
    fun selectMovieSource(src: MoviePlayerSource) = applyMovieSource(currentSources.indexOf(src), manual = true)

    // Fontes com o que se sabe delas (teste do detalhe, outro filme visto aqui).
    fun facts(sources: List<MoviePlayerSource> = currentSources, season: Int = curSeason, episode: Int = curEpisode) = sources.map { s ->
        val p = episodeVm.probeCached(s.url, s.stream?.headers.orEmpty())
        SourceFacts(
            s.url, s.addon, s.stream?.releaseText?.ifBlank { s.label } ?: s.label,
            s.stream?.qualityRank?.takeIf { it > 0 } ?: sourceQualityRank(s.label), p,
            wrongTitle = s.url in wrongUrls || (p != null && durationMismatch(runtimeMin, p.sec)),
            debrid = if (episodeVm.debridCached(s.url) == true || episodeVm.debridNow(s.url, season, episode) != null ||
                com.joabtv.app.data.debrid.DebridLinks.cachedTag(s.stream?.name.orEmpty())
            ) 2 else 0,
            kind = s.stream?.kind.orEmpty(),
            addonRank = s.stream?.addonRank ?: 0, addonSettled = s.stream?.addonSettled ?: true,
            nzb = s.stream?.nzbUrl?.isNotBlank() == true,
            name = s.stream?.name.orEmpty(),
        )
    }

    fun mergeSources(newSources: List<MoviePlayerSource>) {
        if (newSources.isEmpty()) return
        val playing = streamUrl
        val urls = newSources.mapTo(HashSet()) { it.url }
        currentSources = newSources + currentSources.filterNot { it.url in urls }
        currentSourceIdx = currentSources.indexOfFirst { it.url == playing }.coerceAtLeast(0)
    }

    fun automaticIndex(
        sources: List<MoviePlayerSource>,
        season: Int,
        episode: Int,
        preferUrl: String = "",
        early: Boolean = false,
        fallback: Boolean = false,
    ): Int = bestIndex(
        facts(sources, season, episode),
        progressVm.maxQuality, progressVm.audioPref, preferUrl,
        preferredAddon, preferredQuality, if (fallback) failedAddons else emptySet(), early, episodeVm.usenetActive(),
        byAddon = progressVm.autoPick == "addon",
    ) { i ->
        (!fallback || (sources[i].url !in triedUrls && sources[i].url != streamUrl)) &&
            episodeVm.allowsAutomatic(sources[i], season, episode)
    }

    fun nextMovieSource(): Boolean {
        if (!autoSwitchSources || pinnedSource || casting) return false
        val current = currentSources.getOrNull(currentSourceIdx)
        current?.addon?.takeIf { it.isNotBlank() }?.let { failedAddons += it }
        streamUrl?.let { triedUrls += it }
        val next = automaticIndex(currentSources, curSeason, curEpisode, fallback = true)
        if (next < 0) return false
        applyMovieSource(next)
        return true
    }

    fun autoAllowed(source: MoviePlayerSource): Boolean = episodeVm.allowsAutomatic(source, curSeason, curEpisode)
    /**
     * SÉRIE: completa a lista de fontes com as do EPISÓDIO atual.
     *
     * A tela de detalhe monta `playerSources` a partir das fontes do FILME, que numa série é
     * lista vazia. Resultado: ao abrir pelo "Continuar", o player ficava com uma fonte só e,
     * quando ela caía, não tinha pra onde ir e perdia o ponto.
     * Aqui as fontes do episódio entram sem encostar no que já está tocando.
     */
    /**
     * Retoma o tempo salvo quando quem abriu o player NÃO informou posição.
     *
     * Só o botão principal do detalhe passava startPositionMs. Clicar direto numa fonte da
     * lista, ou no dublado/legendado, abria do zero mesmo com progresso salvo. Aqui o próprio
     * player busca no histórico, então todo caminho de abertura passa a retomar.
     */
    // Episódio anterior (séries)
    fun playPrevEpisode() { if (type == "SERIES" && curEpisode > 1) goToEpisode(curEpisode - 1) }

    // Painel D-pad separado por tipo: "sources" (fontes+episódios), "subs" (legendas), "audio".
    val sourceActions: List<TvPlayerAction> get() {
        val playing = currentSources.getOrNull(currentSourceIdx)?.url
        val rawGroups = groupReleases(currentSources.map { it.stream ?: com.joabtv.app.data.remote.StremioStream(it.label, it.url, it.addon,
            qualityRank = com.joabtv.app.data.remote.qualityRankOf(it.label)) })
        // Cada addon junto, na ordem da configuração (a lista chega assim), e a versão que toca no alto.
        val ranks = addonRanks(rawGroups)
        val groups = byAddon(rawGroups, ranks).sortedByDescending { g -> g.members.any { it.url == playing } }
        // Mesma barra do detalhe (SourceFilters.kt), sobre o que se sabe de cada fonte.
        val known = facts().associateBy { it.url }
        val fact = { s: com.joabtv.app.data.remote.StremioStream ->
            known[s.url]?.copy(addon = s.addon, label = s.releaseText.ifBlank { s.label }) ?: com.joabtv.app.data.remote.SourceFacts(s.url, s.addon, s.releaseText.ifBlank { s.label }, s.qualityRank, kind = s.kind, nzb = s.nzbUrl.isNotBlank(), name = s.name)
        }
        val chips = sourceChips(groups, fact, sourceFilter, sourceAddon)
        val filtered = sourceFilter != "all" || sourceAddon != "all"
        val shown = if (filtered) filterReleases(groups, fact, sourceFilter, sourceAddon) else groups
        val page = pageOf(shown, sourceLimit)
        val modeChips = chips.filter { it.key.startsWith("f:") }
        val addonChips = chips.filter { it.key.startsWith("a:") }
        // Com mais de um addon e nenhum escolhido, cada addon ganha o título dele, na ordem da configuração.
        // A versão que toca continua no alto, antes dos títulos.
        val names = shown.map { sectionOf(it, ranks) }.distinct().sortedBy { ranks[it] ?: Int.MAX_VALUE }
        val sectioned = names.size > 1 && sourceAddon == "all"
        return buildList {
            // Duas fileiras com rótulo, uma por grupo de filtro. Os dois grupos valem juntos.
            if (modeChips.isNotEmpty()) add(TvPlayerAction("Mostrar", false, false, keepOpen = true,
                chips = modeChips.map { c -> PanelChip(c.label, c.selected) { pickSourceChip(c.key) } },
                chipCursor = sourceChipCursor.coerceIn(0, modeChips.lastIndex),
                summary = sourceSummary(groups.size, shown.size, currentSources.size, filtered),
                summaryActive = activeFilters(sourceFilter, sourceAddon), chipLabel = "Mostrar") {
                modeChips.getOrNull(sourceChipCursor)?.let { pickSourceChip(it.key) }
            })
            if (addonChips.isNotEmpty()) add(TvPlayerAction("Addon", false, false, keepOpen = true,
                chips = addonChips.map { c -> PanelChip(c.label, c.selected) { pickSourceChip(c.key) } },
                chipCursor = sourceAddonCursor.coerceIn(0, addonChips.lastIndex), chipLabel = "Addon") {
                addonChips.getOrNull(sourceAddonCursor)?.let { pickSourceChip(it.key) }
            })
            fun card(group: ReleaseGroup, header: String = "") {
                val active = group.members.any { it.url == playing }
                val src = group.members.firstOrNull { it.url == playing } ?: group.lead
                add(TvPlayerAction(src.label, true, active, addon = src.addon, stream = src, header = header,
                    providers = group.members.map { it.addon }.distinct(), sub = if (active && !sourceFailed) "" else testedNote(group.members.map { it.url })) {
                    val pick = currentSources.indexOfFirst { it.url == src.url && it.addon == src.addon }
                    // A atual que não abriu pode ser escolhida de novo, e isso tenta outra vez.
                    if (pick >= 0 && (pick != currentSourceIdx || sourceFailed)) applyMovieSource(pick, manual = true)
                })
            }
            val now = page.firstOrNull { g -> g.members.any { it.url == playing } }
            if (sectioned) {
                now?.let { card(it) }
                names.forEach { name ->
                    val mine = page.filter { it !== now && sectionOf(it, ranks) == name }
                    if (mine.isEmpty()) return@forEach
                    val total = shown.count { sectionOf(it, ranks) == name }
                    // A que toca já está no alto, então entra na conta da seção dela.
                    val seen = mine.size + (if (now != null && sectionOf(now, ranks) == name) 1 else 0)
                    mine.forEachIndexed { i, g -> card(g, header = if (i == 0) "${name.ifBlank { "Outras fontes" }} · ${sectionCount(seen, total)}" else "") }
                }
            } else page.forEach { card(it) }
            if (shown.isEmpty() && groups.isNotEmpty()) add(TvPlayerAction("Limpar filtros", false, false, sub = "Nenhuma versão nesta combinação", keepOpen = true) { sourceFilter = "all"; sourceAddon = "all" })
            if (shown.size > page.size) add(TvPlayerAction("Mostrar mais", false, false,
                sub = "${shown.size - page.size} versões", keepOpen = true) { sourceLimit += 30 })
        }
    }

    /** Marca do cartão para a fonte já testada nesta abertura do player. Vazio para a que ninguém tentou. */
    fun testedNote(urls: List<String>): String = testedNoteOf(urls, triedUrls, playedUrls, wrongUrls)

    // Pílula da barra de filtros do painel de fontes. A de addon liga e desliga, as outras trocam o filtro.
    private fun pickSourceChip(key: String) {
        if (key.startsWith("f:")) sourceFilter = key.removePrefix("f:")
        else key.removePrefix("a:").let { adn -> sourceAddon = if (sourceAddon == adn) "all" else adn }
        sourceLimit = 30
    }

    /** Seta do controle numa fileira da barra de filtros (0 Mostrar, 1 Addon). Dá a volta nas pontas, como as temporadas. */
    fun moveSourceChip(step: Int, row: Int = 0) {
        val n = sourceActions.getOrNull(row)?.chips?.size ?: 0
        if (n < 2) return
        if (row == 0) sourceChipCursor = (sourceChipCursor.coerceIn(0, n - 1) + step + n) % n
        else sourceAddonCursor = (sourceAddonCursor.coerceIn(0, n - 1) + step + n) % n
    }
    val subActions: List<TvPlayerAction> get() = buildList {
        add(TvPlayerAction("Desativada", false, selectedSubUrl == null && !subtitleOn) { pickSub(null, null) })
        // Cada faixa do vídeo com o nome do idioma, a do idioma do perfil primeiro.
        if (textGroups.isNotEmpty()) {
            textGroups.sortedBy { SubLangs.rank(it.getTrackFormat(0).language, subLang) }.forEachIndexed { i, g ->
                val f = g.getTrackFormat(0)
                val base = f.label?.takeIf { it.isNotBlank() } ?: SubLangs.label(f.language)
                // A forçada se reconhece na lista, mesmo quando o arquivo não escreve isso no nome.
                val flagged = (f.selectionFlags and androidx.media3.common.C.SELECTION_FLAG_FORCED) != 0
                val name = if (flagged && !SubLangs.isForced(false, base)) "$base (forçada)" else base
                add(TvPlayerAction(name, false, subtitleOn && g.isSelected, header = if (i == 0) "No vídeo" else "") { pickSub(g, null) })
            }
        }
        if (externalSubs.isNotEmpty()) {
            externalSubs.forEachIndexed { i, sub ->
                add(TvPlayerAction(sub.label, false, selectedSubUrl == sub.url, header = if (i == 0) "Legendas externas" else "") { pickSub(null, sub) })
            }
        } else if (textGroups.isEmpty()) {
            add(TvPlayerAction("Nenhuma legenda externa encontrada", false, false, disabled = true) {})
        }
        // Ajustes no fim da lista, sempre na mesma ordem, para nada pular de lugar ao tocar.
        add(TvPlayerAction("Tamanho", false, false, sub = subSizeLabel(subSize), header = "Ajustes", keepOpen = true) {
            subSize = nextSubSize(subSize); progressVm.subSize = subSize
        })
        add(TvPlayerAction("Fundo", false, false, sub = if (subBg) "Com fundo" else "Sem fundo", keepOpen = true) {
            subBg = !subBg; progressVm.subBg = subBg
        })
        // Ajustar sozinho. A linha diz o estado do par atual, e o item fica apagado quando a conta não tem como rodar.
        val fitOff = !subFitReady() || subFitNote == SUBFIT_NOREF
        val fitSub = when {
            selectedSubUrl == null -> "A legenda do vídeo já vem no tempo dele"
            subFitBusy -> "Lendo os horários da legenda do vídeo"
            !subFitApt() -> "Este tipo de vídeo não deixa comparar. Ajuste com os botões."
            subFitNote.isNotEmpty() -> subFitNote
            else -> "Compara com a legenda do próprio vídeo"
        }
        add(TvPlayerAction(if (subFitBusy) "Comparando…" else "Ajustar sozinho", false, false, sub = fitSub, keepOpen = true,
            disabled = fitOff, busy = subFitBusy) { if (!fitOff) subFitRun(manual = true) })
        val onlyExt = if (selectedSubUrl == null) "  ·  vale para legenda externa" else ""
        add(TvPlayerAction("Atrasar 0,5 s", false, false, sub = subDelayLabel(subDelay, subScale) + onlyExt, keepOpen = true) { subStep(0.5) })
        add(TvPlayerAction("Adiantar 0,5 s", false, false, sub = "Use quando a legenda aparece depois da fala", keepOpen = true) { subStep(-0.5) })
        add(TvPlayerAction("Atrasar 0,1 s", false, false, sub = "Ajuste fino", keepOpen = true) { subStep(0.1) })
        add(TvPlayerAction("Adiantar 0,1 s", false, false, sub = "Ajuste fino", keepOpen = true) { subStep(-0.1) })
        if (kotlin.math.abs(subDelay) >= 0.005 || subScale != 0)
            add(TvPlayerAction("Voltar ao tempo original", false, false, sub = "Tira o ajuste desta legenda", keepOpen = true) { subOriginal() })
        add(TvPlayerAction("Recarregar legendas", false, false, keepOpen = true) {
            scope.launch {
                baseExternalSubs = runCatching { episodeVm.subtitlesFor(tmdbId, type, curSeason, curEpisode) }.getOrDefault(emptyList())
                toastMsg = if (baseExternalSubs.isNotEmpty()) "Legendas recarregadas (${baseExternalSubs.size})" else "Nenhuma legenda externa encontrada"
            }
        })
    }
    // Faixas da fonte atual e, abaixo, o som de outra fonte. Serve para ver a imagem boa de uma
    // versão legendada ouvindo a dublagem de outra.
    val audioActions: List<TvPlayerAction> get() = buildList {
        val ext = extUrl
        if (ext != null) add(TvPlayerAction(
            "Ajustar sincronia", false, false, header = "Sincronia do som",
            sub = if (extHeld || extPreparing) "Preparando o som…" else audioDelayLabel(audioDelay),
            fixed = true, disabled = extHeld || extPreparing,
        ) { syncBarOpen = true; controlsVisible = false })
        // Na TV sem teclas coloridas este é o caminho do ajuste sozinho. No celular ele também está na barra.
        if (ext != null) add(TvPlayerAction(
            "Ajustar sozinho", false, false,
            sub = when {
                autoBusy -> if (paused) "Dê play para eu ouvir os dois áudios" else listeningText()
                autoNote.isNotBlank() -> autoNote
                else -> "Ouve os dois áudios e acerta a sincronia"
            },
            fixed = true, disabled = extHeld || extPreparing || autoBusy, keepOpen = true,
        ) { if (!extHeld && !extPreparing) autoSync(manual = true) })
        // Som escolhido que ainda não respondeu. As outras linhas só avisam, porque a lista muda de lugar ao escolher e
        // o segundo toque cairia noutra linha. Vale só até o som entrar ou falhar, a espera de um pulo depois não trava.
        fun opening(): Boolean {
            val s = extSource?.takeIf { extUrl != null && extReadyGeneration != extGeneration } ?: return false
            toastMsg = "O som de ${extName(s, title)} ainda está abrindo"
            return true
        }
        // O toque travado não fecha o painel.
        val waiting = ext != null && extReadyGeneration != extGeneration
        fun backToOwn() { val had = ext != null; dropExt(); if (had) saveExt() }
        if (audioGroups.size > 1) audioGroups.forEachIndexed { i, g ->
            add(TvPlayerAction(audioTrackLabel(g, i), false, ext == null && g.isSelected, header = if (i == 0) "Da fonte atual" else "", keepOpen = waiting) {
                if (!opening()) { backToOwn(); selectAudio(i) }
            })
        } else add(TvPlayerAction("Som da própria fonte", false, ext == null, header = "Da fonte atual", keepOpen = waiting) { if (!opening()) backToOwn() })
        // Só entram as que servem como som, por addon e com o dublado no alto (extAudioRows).
        val list = extList()
        list.rows.forEachIndexed { i, row ->
            val src = row.src
            val sub = when {
                extSelected(src) -> if (extHeld || extPreparing) "Carregando o som…" else "Tocando o som desta fonte"
                src.url in wrongUrls -> "Parece ser outro filme"
                else -> ""
            }
            add(TvPlayerAction(
                src.label, true, extSelected(src), addon = src.addon, sub = sub, keepOpen = true,
                header = extRowHeader(i, row.header), stream = src.stream,
            ) {
                if (extSelected(src) || opening()) return@TvPlayerAction
                audioDelay = 0.0
                toastMsg = "Carregando o som de ${extName(src, title)}…"
                setExt(src, sync = true) { ok ->
                    if (ok) {
                        toastMsg = "Som de ${extName(src, title)}. Ouvindo os dois para acertar a sincronia."
                        autoSync(manual = false)
                    }
                }
                // Na TV o foco vai junto com a escolhida, que sobe para o alto. O segundo OK cai nela e não faz nada.
                if (isTv) audioActions.indexOfFirst { it.isSource && it.active }.takeIf { it >= 0 }?.let { sourcePanelIdx = it }
            })
        }
        if (list.more > 0) add(TvPlayerAction("Mostrar mais", false, false, sub = "${list.more} versões", keepOpen = true) { extLimit += 30 })
        if (list.blocked > 0) add(TvPlayerAction(
            if (list.blocked == 1) "1 fonte não serve como som" else "${list.blocked} fontes não servem como som",
            false, false, sub = list.summary, disabled = true, keepOpen = true,
            // Sem nenhuma que sirva, o título geral da função fica nesta linha.
            header = if (list.rows.isEmpty()) extRowHeader(0, "") else "",
        ) { toastMsg = list.summary })
    }
    private var extLimit by mutableIntStateOf(30)
    private var extListKey: Array<Any?>? = null
    private var extListVal: ExtAudioList? = null
    /** A lista do som de outra fonte só é refeita quando muda a lista de fontes, a fonte do som, o pedido de abertura ou a página. */
    private fun extList(): ExtAudioList {
        val key = arrayOf<Any?>(currentSources, currentSourceIdx, extSource, extLimit, episodeVm.debridLabel())
        val old = extListKey
        extListVal?.let { v -> if (old != null && old[0] === key[0] && old[2] === key[2] && old[1] == key[1] && old[3] == key[3] && old[4] == key[4]) return v }
        val v = extAudioRows(currentSources, currentSources.getOrNull(currentSourceIdx)?.url, extSource, extLimit, ::extBlock)
        extListKey = key; extListVal = v
        return v
    }
    val speedActions get() = speeds.mapIndexed { i, speed ->
        TvPlayerAction(playbackSpeedText(speed), false, i == speedIdx,
            sub = if (speed == 1f) "Velocidade normal" else if (speed < 1f) "Mais devagar" else "Mais rápido") {
            speedIdx = i
            runCatching { currentPlayer().setPlaybackSpeed(speed) }
        }
    }
    val screenActions get() = screenModes.mapIndexed { i, mode ->
        val descriptions = listOf("Mantém a proporção do vídeo", "Ocupa a tela cortando as bordas", "Aproxima a imagem em 33%", "Ocupa a tela alterando a proporção")
        TvPlayerAction(mode.first, false, i == screenModeIdx, sub = descriptions[i]) { screenModeIdx = i }
    }
    /** Melhorar imagem na TV. Escolhas prontas e, abaixo, os quatro ajustes que andam um degrau a cada OK. */
    val imageActions: List<TvPlayerAction> get() = buildList {
        val now = imageEnhance
        if (hdrVideo) add(TvPlayerAction("Vídeo HDR", false, false, sub = "A melhoria fica desligada nele para não estragar as cores.",
            disabled = true, keepOpen = true) {})
        (listOf(ImagePreset.OFF) + ImageEnhance.PRESETS.map { it.preset }).forEachIndexed { i, preset ->
            add(TvPlayerAction(preset.label, false, now.preset == preset, sub = preset.note,
                header = if (i == 0) "Escolhas prontas" else "", disabled = hdrVideo, keepOpen = true) {
                // Lê o estado na hora do OK. A escolha pronta mantém o Upscaler, e Desligado apaga tudo.
                previewImage(imageEnhance.withPreset(preset)); commitImage()
            })
        }
        add(TvPlayerAction("Upscaler", false, now.upscaler != ImageUpscaler.OFF,
            sub = if (now.upscaler == ImageUpscaler.OFF) "Desligado, a tela amplia como sempre"
            else "SGSR, " + upscaleStatus().replaceFirstChar { it.lowercase() },
            header = "Ampliação", disabled = hdrVideo, keepOpen = true) {
            val on = imageEnhance.upscaler == ImageUpscaler.OFF
            previewImage(imageEnhance.withUpscaler(if (on) ImageUpscaler.SGSR else ImageUpscaler.OFF)); commitImage()
        })
        fun adjust(label: String, read: (ImageEnhance) -> Int, suffix: String, steps: List<Int>, write: (ImageEnhance, Int) -> ImageEnhance, header: String = "") {
            val value = read(now)
            add(TvPlayerAction(label, false, false, sub = (if (value > 0 && steps.first() < 0) "+$value" else "$value") + suffix,
                header = header, keepOpen = true, disabled = hdrVideo) {
                // Lê o valor na hora do OK, e não o de quando a lista foi montada.
                previewImage(write(imageEnhance, ImageSteps.next(read(imageEnhance), steps))); commitImage()
            })
        }
        adjust("Nitidez", { it.sharp }, "%", ImageSteps.SHARP, { c, v -> c.withSharp(v) }, header = "Ajustes")
        adjust("Contraste", { it.contrast }, "", ImageSteps.CONTRAST, { c, v -> c.withContrast(v) })
        adjust("Cores", { it.saturation }, "", ImageSteps.SATURATION, { c, v -> c.withSaturation(v) })
        adjust("Brilho", { it.brightness }, "", ImageSteps.BRIGHTNESS, { c, v -> c.withBrightness(v) })
        add(TvPlayerAction("Usa a placa de vídeo", false, false, sub = "Se o vídeo começar a falhar, a melhoria desliga sozinha.",
            disabled = true, keepOpen = true) {})
    }

    /** Ajustes de som. A lista lê o estado na hora do OK, como a de Melhorar imagem. */
    val soundActions: List<TvPlayerAction> get() = buildList {
        val fx = audioFx
        fun onOff(on: Boolean) = if (on) "Ligado" else "Desligado"
        // Som que vai direto ao receptor (passthrough) não passa pelo processador. O painel avisa.
        if (fx.active && isPlaying && System.currentTimeMillis() - AudioFxState.lastPcmAt > 3000)
            add(TvPlayerAction("O som vai direto ao receptor", false, false, sub = "Este vídeo manda o som ao receptor sem passar pelo app (passthrough), então o ajuste não chega nele.", disabled = true, keepOpen = true) {})
        add(TvPlayerAction("Amplificação ${fx.boost}%", false, fx.boost > 100, sub = "Ganho acima do volume normal. OK sobe de 25 em 25 até 200% e volta a 100%", keepOpen = true) {
            val b = AudioFxSettings.BOOSTS
            applyAudioFx(audioFx.copy(boost = b[(b.indexOf(audioFx.boost) + 1) % b.size]))
        })
        add(TvPlayerAction("Normalização automática", false, fx.normalize, sub = onOff(fx.normalize) + ". Equilibra o volume entre fontes e cenas", keepOpen = true) { applyAudioFx(audioFx.copy(normalize = !audioFx.normalize)) })
        add(TvPlayerAction("Realce de diálogos", false, fx.dialog, sub = onOff(fx.dialog) + ". Deixa as vozes mais claras", keepOpen = true) { applyAudioFx(audioFx.copy(dialog = !audioFx.dialog)) })
        add(TvPlayerAction("Modo noturno", false, fx.night, sub = onOff(fx.night) + ". Diminui a diferença entre falas e explosões", keepOpen = true) { applyAudioFx(audioFx.copy(night = !audioFx.night)) })
        add(TvPlayerAction("Limitador de áudio", false, fx.limiter, sub = onOff(fx.limiter) + ". Segura os picos para o som não distorcer", keepOpen = true) { applyAudioFx(audioFx.copy(limiter = !audioFx.limiter)) })
        add(TvPlayerAction("Restaurar padrão", false, false, sub = "A escolha vale para todos os vídeos deste perfil", keepOpen = true) { applyAudioFx(AudioFxSettings()) })
    }

    fun selectPanelSeason(target: Int) {
        if (target < 1 || (numSeasons > 0 && target > numSeasons)) return
        if (target == panelSeason && panelEpisodesLoading) return
        episodePanelJob?.cancel()
        panelSeason = target
        panelEpisodes = emptyList()
        panelEpisodesLoading = true
        sourcePanelIdx = 0
        episodePanelJob = scope.launch {
            val episodes = episodeVm.seasonEpisodes(tmdbId, target)
            coroutineContext.ensureActive()
            if (panelSeason == target) { panelEpisodes = episodes; panelEpisodesLoading = false }
        }
    }

    val episodeActions: List<TvPlayerAction> get() = buildList {
        add(TvPlayerAction("Temporada $panelSeason", false, false, keepOpen = true,
            seasonTabs = (1..numSeasons.coerceAtLeast(panelSeason)).toList(), selectedSeason = panelSeason,
            onSeasonPick = ::selectPanelSeason) {
            selectPanelSeason(panelSeason % numSeasons.coerceAtLeast(1) + 1)
        })
        if (panelEpisodesLoading) add(TvPlayerAction("Carregando episódios…", false, false, keepOpen = true) {})
        else if (panelEpisodes.isEmpty()) add(TvPlayerAction("Não foi possível carregar a temporada", false, false,
            sub = "Selecione para tentar novamente", keepOpen = true) { selectPanelSeason(panelSeason) })
        else panelEpisodes.forEach { ep ->
            val current = panelSeason == curSeason && ep.episodeNumber == curEpisode
            val future = ep.airDate.isNotBlank() && ep.airDate > com.joabtv.app.data.local.dayString()
            add(TvPlayerAction(ep.name.ifBlank { "Episódio ${ep.episodeNumber}" }, false, current,
                sub = listOf("T$panelSeason E${ep.episodeNumber}", ep.runtimeMin.takeIf { it > 0 }?.let { "$it min" },
                    ep.rating.takeIf { it > 0 }?.let { "★ " + com.joabtv.app.ui.common.ratingText(it) },
                    if (future) "Em breve" else if (current) "Tocando agora" else null).filterNotNull().joinToString(" · "),
                image = ep.stillUrl.ifBlank { backdropUrl }.ifBlank { posterUrl }, detail = ep.overview,
                episode = true, disabled = future, keepOpen = future) {
                if (!future && !current) goToEpisode(ep.episodeNumber, panelSeason)
            })
        }
    }

    val panelActions get() = when (panelKind) {
        "subs" -> subActions
        "audio" -> audioActions
        "speed" -> speedActions
        "screen" -> screenActions
        "image" -> imageActions
        "sound" -> soundActions
        "episodes" -> episodeActions
        else -> sourceActions
    }
    val panelTitle get() = when (panelKind) {
        "subs" -> "Legendas"
        "audio" -> "Áudio"
        "speed" -> "Velocidade"
        "screen" -> "Tela"
        "image" -> "Melhorar imagem"
        "sound" -> "Ajustes de som"
        "episodes" -> "Episódios"
        else -> "Fontes"
    }

    fun openDpadPanel(kind: String) {
        panelKind = kind
        chipFocused = false
        sourcePanelIdx = 0
        sourcePanelOpen = true
        if (kind == "sources") {
            sourceLimit = 30; sourceFilter = "all"; sourceAddon = "all"; sourceChipCursor = 0; sourceAddonCursor = 0
            // Na TV o foco abre na versão que toca. As fileiras da barra de filtros ficam acima, e a seta para cima chega nelas.
            if (isTv) sourcePanelIdx = sourceActions.takeWhile { it.chips.isNotEmpty() }.size
        }
        if (kind == "audio") extLimit = 30
        if (kind == "episodes") selectPanelSeason(curSeason.coerceAtLeast(1))
    }
    val tvChips: List<PlayerChipItem> get() = buildList {
        add(PlayerChipItem(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            if (isPlaying) "Pausar" else "Assistir", main = true) { togglePlay() })
        add(PlayerChipItem(WebPlayerIcons.Subtitles, "Legendas", active = subtitleOn || selectedSubUrl != null) { openDpadPanel("subs") })
        if (audioGroups.size > 1 || currentSources.size > 1)
            add(PlayerChipItem(WebPlayerIcons.Audio, if (extUrl != null) "Som de outra fonte" else "Áudio", active = extUrl != null) { openDpadPanel("audio") })
        if (currentSources.size > 1) add(PlayerChipItem(WebPlayerIcons.Sources, "Fontes") { openDpadPanel("sources") })
        if (type == "SERIES") {
            add(PlayerChipItem(WebPlayerIcons.Episodes, "Episódios") { openDpadPanel("episodes") })
            if (curEpisode > 1) add(PlayerChipItem(WebPlayerIcons.Previous, "Anterior", episodeStep = -1) { playPrevEpisode() })
            if (hasNextEpisode || hasNextSeason) add(PlayerChipItem(WebPlayerIcons.Next, "Próximo", episodeStep = 1) {
                if (hasNextEpisode) playNextEpisode() else goToNextSeason()
            })
        }
        add(PlayerChipItem(WebPlayerIcons.Screen, "Tela ${screenModes[screenModeIdx].first.lowercase()}", active = screenModeIdx > 0) { openDpadPanel("screen") })
        add(PlayerChipItem(Icons.Default.AutoAwesome, "Melhorar imagem", active = imageEnhance.isOn,
            value = if (imageEnhance.isOn) imageEnhance.preset.label else "") { openImagePanel() })
        add(PlayerChipItem(Icons.Default.GraphicEq, "Ajustes de som", active = audioFx.active,
            value = if (audioFx.active) audioFx.label else "") { openDpadPanel("sound") })
        val speed = speeds[speedIdx]
        add(PlayerChipItem(WebPlayerIcons.Speed, "Velocidade ${playbackSpeedText(speed)}", active = speed != 1f,
            value = if (speed != 1f) playbackSpeedText(speed) else "") { openDpadPanel("speed") })
        add(PlayerChipItem(WebPlayerIcons.Sources, if (autoSwitchSources) "Troca automática ligada" else "Troca automática desligada", active = autoSwitchSources) {
            autoSwitchSources = !autoSwitchSources
            progressVm.autoSwitchSources = autoSwitchSources
        })
        if (currentSources.size > 1) add(PlayerChipItem(WebPlayerIcons.Pin, if (pinnedSource) "Fonte fixa" else "Fixar fonte", active = pinnedSource) {
            pinnedSource = !pinnedSource
            if (pinnedSource) userLockedSource = true
            toastMsg = if (pinnedSource) "Fonte fixada. O player não troca sozinho." else "Fonte solta. Volta a trocar quando a atual falhar."
        })
        introMark?.let { (_, end) ->
            if (type == "SERIES" && introSkippedEp != curEpisode && position < end - 1_000L)
                add(PlayerChipItem(WebPlayerIcons.Skip, "Pular abertura") {
                    currentPlayer().seekTo(end); position = end; introSkippedEp = curEpisode
                })
        }
    }

}

/** Faixa de qualidade a partir do rótulo da fonte (2160 = 4K). 0 = não dá pra saber. */
internal fun sourceQualityRank(label: String): Int = com.joabtv.app.data.remote.qualityRankOf(label)
