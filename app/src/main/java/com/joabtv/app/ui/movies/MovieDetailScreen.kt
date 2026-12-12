package com.joabtv.app.ui.movies

import androidx.compose.ui.focus.focusProperties
import kotlin.math.roundToInt
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Theaters
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.joabtv.app.domain.model.EpisodeItem
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import com.joabtv.app.ui.common.GlassCircleButton
import com.joabtv.app.ui.common.pressScale
import com.joabtv.app.ui.common.topInsetsPadding
import com.joabtv.app.ui.theme.*

/** Data ISO (yyyy-MM-dd) → dd/MM/yyyy (minimalista). "" se vazio/invalido. */
private fun fmtIsoDateMobile(iso: String): String {
    if (iso.isBlank()) return ""
    val p = iso.split("-")
    return if (p.size == 3) "${p[2]}/${p[1]}/${p[0]}" else iso
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun MovieDetailScreen(
    item: MovieItem,
    // (tmdbId, season, episode, episodeTotal). O player busca as fontes do episódio nos addons.
    onPlayEpisode: (Int, Int, Int, Int) -> Unit,
    onBack: () -> Unit,
    onRelatedClick: (MovieItem) -> Unit = {},
    // (url, startPos, lastEp, sources, season, episode, episodeTotal)
    // season/episode/episodeTotal != 0 habilitam os botões anterior/próximo episódio no player.
    onPlayDirect: (String, Long, String, List<MoviePlayerSource>, Int, Int, Int, Boolean) -> Unit = { _, _, _, _, _, _, _, _ -> },
    viewModel: MovieDetailViewModel = hiltViewModel(),
) {
    // Passa o item completo (título/poster/ano/tipo) p/ a ViewModel poder salvar na
    // Minha Lista e registrar reprodução; também abre os coletores reativos da BIBLIOTECA.
    LaunchedEffect(item.tmdbId) { viewModel.load(item) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pad = com.joabtv.app.ui.common.pagePadding()
    val wide = com.joabtv.app.ui.common.isWideLayout()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val fontScale = configuration.fontScale.coerceAtLeast(1f)
    // Trailer: 1º tenta extrair p/ o ExoPlayer (toca até com embed bloqueado); senão IFrame.
    var trailerOpen by remember { mutableStateOf(false) }  // IFrame (fallback)
    var trailerExo by remember { mutableStateOf<com.joabtv.app.data.remote.YoutubeTrailer.TrailerStream?>(null) }
    var trailerLoading by remember { mutableStateOf(false) }
    val detailScope = rememberCoroutineScope()
    var episodeOptions by remember(item.tmdbId) { mutableStateOf<EpisodeItem?>(null) }
    var episodeBusy by remember(item.tmdbId) { mutableStateOf(false) }
    var episodeError by remember(item.tmdbId) { mutableStateOf<String?>(null) }
    var episodeJob by remember(item.tmdbId) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Foco inicial (TV): botão Assistir/Continuar já vem selecionado no D-pad.
    val primaryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val detailList = androidx.compose.foundation.lazy.rememberLazyListState()
    var primaryGotFocus by remember { mutableStateOf(false) }

    val primary = rememberDetailPrimary(item, state, viewModel, onPlayEpisode, onPlayDirect)
    val playerSources = primary.playerSources
    // Fontes só no player (Configurações, Reprodução). Lido ao abrir a página.
    val sourcesInPlayer = remember { viewModel.sourcesInPlayer }
    val showSources = showDetailSources(sourcesInPlayer, primary.ready, playerSources.isNotEmpty(), primary.enabled)
    // Sem a lista o Assistir é o único caminho, então ele aceita o toque enquanto as fontes chegam. O toque fica
    // marcado (ícone girando, segundo toque travado) e o vídeo abre assim que houver o que tocar.
    var playPending by remember(item.tmdbId) { mutableStateOf(false) }
    LaunchedEffect(playPending, primary.ready) {
        if (!playPending || !primary.ready) return@LaunchedEffect
        playPending = false
        if (primary.enabled) primary.play()
    }
    // Clique numa fonte: toca no ExoPlayer.
    fun playStremio(s: com.joabtv.app.data.remote.StremioStream) {
        viewModel.recordPlayback(); onPlayDirect(s.url, 0, "", playerSources.sortedByDescending { it.stream == s }, 0, 0, 0, true)
    }

    val title       = state.item?.title ?: state.series?.title ?: item.title
    val overview    = state.item?.overview ?: state.series?.overview ?: item.overview
    val backdropUrl = state.item?.backdropUrl ?: state.series?.backdropUrl ?: item.backdropUrl
    val year        = state.item?.year ?: state.series?.firstAirYear ?: item.year
    val rating      = state.item?.rating ?: state.series?.rating ?: item.rating
    val genres      = state.item?.genres ?: state.series?.genres ?: item.genres
    val certification = state.item?.certification ?: state.series?.certification ?: ""
    val isSeries    = item.type == MediaType.SERIES
    val tvMode      = com.joabtv.app.ui.common.LocalIsTv.current
    val matchPct    = (rating * 10).toInt()

    // Seasons info
    val numberOfSeasons = primary.numberOfSeasons
    val durationLabel = if (isSeries) "$numberOfSeasons temp." else ""
    // Data de lançamento (completa) + próximo episódio (séries semanais/em produção).
    val releaseDateStr = fmtIsoDateMobile(if (isSeries) state.series?.firstAirDate.orEmpty() else state.item?.releaseDate.orEmpty())
    val nextEpDateStr = fmtIsoDateMobile(state.series?.nextEpisodeDate.orEmpty())
    // Série terminada (último ep ≥90%) → sugere "Próximo seriado" (1ª série relacionada).
    val nextSeries = primary.nextSeries

    // Ken Burns. O valor só é lido na camada gráfica, então a tela não recompõe a cada quadro.
    // Com animação reduzida fica parado.
    val reducedKb = com.joabtv.app.ui.common.rememberReducedMotion()
    val scale: androidx.compose.runtime.State<Float> =
        if (reducedKb) remember { androidx.compose.runtime.mutableFloatStateOf(1.08f) }
        else rememberInfiniteTransition(label = "kenburns").animateFloat(
            initialValue = 1.08f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(16000, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "kenburns_scale",
        )

    // Na TV o botão aceita foco mesmo travado ("Carregando fontes…"), então basta a tela carregar.
    LaunchedEffect(state.isLoading, primary.enabled) {
        if (state.isLoading) return@LaunchedEffect
        repeat(12) {
            if (primaryGotFocus) return@LaunchedEffect
            runCatching { primaryFocus.requestFocus() }
            kotlinx.coroutines.delay(150)
        }
    }

    // Lambda de download p/ SourceRow: só retorna ação se a URL for .mp4 baixável.
    fun dl(url: String): (() -> Unit)? =
        if (viewModel.isDownloadable(url)) ({ viewModel.downloadSource(url) }) else null

    episodeOptions?.let { ep ->
        fun updateEpisode(action: suspend () -> Unit) {
            if (episodeBusy) return
            episodeBusy = true
            episodeError = null
            episodeJob = detailScope.launch {
                try { action(); episodeOptions = null }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { episodeError = "Não foi possível atualizar os episódios. Confira a conexão e tente novamente" }
                finally { episodeBusy = false; episodeJob = null }
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!episodeBusy) { episodeOptions = null; episodeError = null } },
            containerColor = BackgroundCard,
            title = { Text(ep.name.ifBlank { "Episódio ${ep.episodeNumber}" }, color = TextPrimary) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (ep.stillUrl.isNotBlank()) AsyncImage(
                        model = ep.stillUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).padding(bottom = 8.dp),
                    )
                    Text("T${ep.seasonNumber} E${ep.episodeNumber}", color = TextSecondary)
                    @Composable fun Option(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, run: () -> Unit) {
                        androidx.compose.material3.TextButton(onClick = run, enabled = !episodeBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(icon, contentDescription = null, tint = if (episodeBusy) TextSecondary else TextPrimary)
                            Spacer(Modifier.width(12.dp))
                            Text(label, modifier = Modifier.weight(1f), color = if (episodeBusy) TextSecondary else TextPrimary)
                        }
                    }
                    Option("Marcar como assistido", Icons.Default.CheckCircle) {
                        updateEpisode { viewModel.setEpisodeViewed(ep.seasonNumber, ep.episodeNumber) }
                    }
                    Option("Marcar anteriores como assistidos", Icons.Default.DoneAll) { updateEpisode { viewModel.markEpisodeRange(ep, true) } }
                    Option("Marcar temporada como assistida", Icons.Default.PlaylistAddCheck) { updateEpisode { viewModel.markEpisodeRange(ep, false) } }
                    if (episodeBusy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Salvando…", color = TextSecondary)
                    }
                    episodeError?.let { Text(it, color = LiveRed) }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                if (episodeBusy) episodeJob?.cancel() else { episodeOptions = null; episodeError = null }
            }) { Text(if (episodeBusy) "Cancelar" else "Fechar") } },
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Background),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = detailList,
            // Inset inferior = barra de navegação do sistema, p/ a última seção (Fontes /
            // episódios) não ficar escondida atrás da navigation bar no fim da tela.
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            // ── Backdrop hero — Ken-Burns ─────────────────────────────────────
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(((if (wide) (configuration.screenHeightDp * .95f).coerceIn(280f, 400f) else 420f) + (fontScale - 1f) * 180f).dp)
                        // clipToBounds: a imagem com .scale() (Ken Burns) não vaza p/ baixo
                        // do hero (era a "faixa" esverdeada atrás da sinopse).
                        .clipToBounds(),
                ) {
                    // Ken Burns backdrop image
                    if (backdropUrl.isNotBlank()) {
                        AsyncImage(
                            model = backdropUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { scaleX = scale.value; scaleY = scale.value },
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFF1A2840), Color(0xFF0B1422)),
                                    ),
                                ),
                        )
                    }

                    // Radial highlight (topo-esquerda) — assinatura visual TV
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                                    center = Offset(180f, 120f),
                                    radius = 620f,
                                ),
                            ),
                    )

                    // Horizontal scrim p/ contraste do texto
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Background.copy(.62f),
                                        0.55f to Color.Transparent,
                                    ),
                                ),
                            ),
                    )

                    // Top scrim p/ legibilidade dos botões
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Background.copy(.55f), Color.Transparent),
                                ),
                            ),
                    )

                    // Bottom fade vertical to Background
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Transparent,
                                        0.48f to Background.copy(.45f),
                                        0.99f to Background,
                                    ),
                                ),
                            ),
                    )

                    // Barra de cima, voltar e calendário (círculos de vidro) abaixo da barra de status. O marcador da lista fica só na
                    // fileira de ações, e o canto é do calendário, que só aparece com o título ainda por lançar.
                    // Na TV o Voltar do controle e a fileira de ações bastam. A barra sai do caminho do foco e o controle começa no
                    // Assistir, então lá o calendário fica na fileira.
                    Row(
                        Modifier
                            .then(if (tvMode) Modifier.focusProperties { canFocus = false } else Modifier)
                            .fillMaxWidth()
                            .topInsetsPadding()
                            .padding(horizontal = pad, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassCircleButton(
                            icon = Icons.Default.ArrowBack,
                            onClick = onBack,
                            iconTint = TextPrimary,
                            contentDescription = "Voltar",
                        )
                        if (state.calendarOffer && !tvMode) {
                            com.joabtv.app.ui.calendar.CalendarDetailButton(item.copy(title = title, backdropUrl = backdropUrl, year = year), size = 48.dp)
                        }
                    }

                    // Bottom content: eyebrow + título + meta
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .then(if (wide) Modifier.fillMaxWidth(0.62f) else Modifier)
                            .padding(horizontal = pad, vertical = 16.dp),
                    ) {
                        com.joabtv.app.ui.common.Eyebrow(if (isSeries) "Série" else "Filme", Modifier.padding(bottom = 8.dp))
                        // LOGO do título (TMDB PT-BR → metahub) no lugar do texto; texto = fallback.
                        if (state.logoUrl.isNotBlank()) {
                            AsyncImage(
                                model = state.logoUrl,
                                contentDescription = title,
                                contentScale = ContentScale.Fit,
                                alignment = Alignment.BottomStart,
                                modifier = Modifier
                                    .widthIn(max = 360.dp)
                                    .heightIn(min = 60.dp, max = 110.dp),
                            )
                        } else {
                            Text(
                                title,
                                fontFamily = SoraFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 34.sp,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                lineHeight = 37.sp,
                                letterSpacing = (-0.5).sp,
                            )
                        }
                        Spacer(Modifier.height(11.dp))
                        // Meta row: classificação · ★rating · match% · year · duration
                        FlowRow(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (certification.isNotBlank()) {
                                val isAdult = certification.filter { it.isDigit() }.toIntOrNull()?.let { it >= 18 } == true ||
                                    certification.uppercase() in setOf("NC-17", "R", "18", "A")
                                val certColor = if (isAdult) LiveRed else GreenMatch
                                Text(
                                    if (certification.equals("L", true) || certification.isBlank()) "L" else certification,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 11.sp,
                                    color = certColor,
                                    fontFamily = ManropeFontFamily,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .border(1.dp, certColor.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                                MetaDot(Modifier.align(Alignment.CenterVertically))
                            }
                            if (rating > 0) {
                                Text(
                                    "★ %.1f".format(rating),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    color = Gold,
                                    fontFamily = ManropeFontFamily,
                                )
                                MetaDot(Modifier.align(Alignment.CenterVertically))
                            }
                            if (matchPct > 0) {
                                Text(
                                    "${matchPct}% relevante",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                    color = GreenMatch,
                                    fontFamily = ManropeFontFamily,
                                )
                                MetaDot(Modifier.align(Alignment.CenterVertically))
                            }
                            if (year.isNotBlank()) {
                                Text(
                                    year,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = TextSecondary,
                                    fontFamily = ManropeFontFamily,
                                )
                            }
                            if (durationLabel.isNotBlank()) {
                                MetaDot(Modifier.align(Alignment.CenterVertically))
                                Text(
                                    durationLabel,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp,
                                    color = TextSecondary,
                                    fontFamily = ManropeFontFamily,
                                )
                            }
                        }
                        // Data de lançamento (minimalista) + próximo episódio (séries semanais).
                        if (releaseDateStr.isNotBlank() || nextEpDateStr.isNotBlank()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 6.dp),
                            ) {
                                if (releaseDateStr.isNotBlank()) Text("Lançamento · $releaseDateStr", fontSize = 13.sp, color = TextTertiary, fontFamily = ManropeFontFamily, fontWeight = FontWeight.SemiBold)
                                if (nextEpDateStr.isNotBlank()) Text("Novo episódio · $nextEpDateStr", fontSize = 13.sp, color = Accent, fontFamily = ManropeFontFamily, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // ── Content below backdrop ──────────────────────────────────────
            item {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad)
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    // Sinopse curta ACIMA do botão Assistir (séries; filmes também têm SINOPSE abaixo).
                    if (isSeries && overview.isNotBlank()) {
                        // Cortada em 4 linhas, um toque mostra o texto inteiro e outro volta. Sem corte não há toque.
                        var synopsisOpen by remember(overview) { mutableStateOf(false) }
                        var synopsisCut by remember(overview) { mutableStateOf(false) }
                        Text(
                            overview,
                            fontSize = 15.sp,
                            color = TextSecondary,
                            lineHeight = 23.sp,
                            maxLines = if (synopsisOpen) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!synopsisOpen) synopsisCut = it.hasVisualOverflow },
                            modifier = Modifier
                                .padding(bottom = 14.dp)
                                .animateContentSize()
                                .clickable(enabled = synopsisCut || synopsisOpen, onClickLabel = if (synopsisOpen) "Mostrar menos" else "Ler sinopse inteira") {
                                    synopsisOpen = !synopsisOpen
                                },
                        )
                    }
                    // Primary action row: Assistir (CTA branco) + glass actions
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Com a opção desligada fica igual ao JoabPrimaryButton de antes (waiting e playPending sempre falsos).
                        val waiting = sourcesInPlayer && !primary.ready
                        com.joabtv.app.ui.common.JoabButton(
                            text = primary.label,
                            onClick = if (waiting) ({ playPending = true }) else primary.play,
                            icon = if (primary.enabled || waiting) Icons.Default.PlayArrow else null,
                            tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY,
                            enabled = primary.enabled || waiting,
                            busy = playPending,
                            busyLabel = "Abrindo o vídeo…",
                            modifier = Modifier.fillMaxWidth(if (fontScale > 1.3f || configuration.screenWidthDp < 420) 1f else .62f).focusRequester(primaryFocus)
                                .onFocusChanged { if (it.isFocused) primaryGotFocus = true },
                        )
                        // Trailer (YouTube) — extrai e toca no NOSSO ExoPlayer; WebView = fallback.
                        if (state.trailerKey.isNotBlank()) {
                            GlassCircleButton(
                                icon = Icons.Default.Theaters,
                                onClick = {
                                    if (!trailerLoading) detailScope.launch {
                                        trailerLoading = true
                                        val s = viewModel.trailerStream()
                                        trailerLoading = false
                                        if (s != null) trailerExo = s else trailerOpen = true
                                    }
                                },
                                size = 52.dp,
                                iconTint = TextPrimary,
                                contentDescription = if (trailerLoading) "Carregando trailer" else "Trailer",
                                busy = trailerLoading,
                            )
                        }
                        // Botão "Transmitir" removido daqui: era sem ação (o Cast real fica no player).
                        // (B) Botão Minha Lista — reflete estado salvo (preenchido + Accent) /
                        // não salvo (contorno). Liga ao toggleSave da ViewModel.
                        SaveListButton(
                            saved = state.isSaved,
                            onClick = { viewModel.toggleSave() },
                        )
                        // Calendário de lançamentos. No celular fica no canto do herói, aqui só na TV, onde a barra de cima não recebe foco.
                        if (state.calendarOffer && tvMode) {
                            com.joabtv.app.ui.calendar.CalendarDetailButton(item.copy(title = title, backdropUrl = backdropUrl, year = year))
                        }
                    }

                    // Série terminada → "Próximo seriado" (abre a 1ª série relacionada).
                    if (nextSeries != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(BackgroundCard2)
                                .clickable { onRelatedClick(nextSeries) }
                                .padding(horizontal = pad, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Default.SkipNext, null, tint = Accent, modifier = Modifier.size(22.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Próximo seriado", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = SoraFontFamily)
                                Text(nextSeries.title, color = TextTertiary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Genre chips (pill, padrão TV)
                    if (genres.isNotEmpty()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            genres.forEach { genre ->
                                Text(
                                    genre,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary,
                                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(Surface2)
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(22.dp))
                    }

                    // Título da seção de episódios (séries) — sem aba "Sobre" (sinopse já está acima)
                    if (isSeries) {
                        com.joabtv.app.ui.common.Eyebrow("Temporadas", Modifier.padding(bottom = 3.dp))
                        Text(
                            "Episódios",
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                            color = TextPrimary,
                        )
                    }
                }
            }

            // ── Seção "Sobre" (sinopse + fontes) — SÓ filme (série tem sinopse acima) ──
            if (!isSeries) {
                // Synopsis
                item {
                    if (overview.isNotBlank()) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = pad)
                                .padding(top = 22.dp),
                        ) {
                            com.joabtv.app.ui.common.Eyebrow("Sinopse", Modifier.padding(bottom = 8.dp))
                            Text(
                                overview,
                                fontSize = 15.sp,
                                color = TextSecondary,
                                lineHeight = 24.sp,
                                modifier = Modifier.widthIn(max = 760.dp),
                            )
                        }
                    }
                }

                // Fontes do FILME (séries têm fontes por episódio na aba Episódios). Com Fontes só no player a lista
                // e os filtros dela somem (ver showDetailSources).
                if (showSources) {
                // Fontes disponíveis — section header
                item {
                    val sourceCount = state.stremioStreams.size

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = pad)
                            .padding(top = 24.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        Column {
                            com.joabtv.app.ui.common.Eyebrow("Disponível em", Modifier.padding(bottom = 3.dp))
                            Text("Fontes", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = TextPrimary)
                        }
                        if (state.isLoading) {
                            CircularProgressIndicator(
                                color = Accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Text(
                                "$sourceCount encontrada${if (sourceCount != 1) "s" else ""}",
                                fontSize = 13.sp,
                                color = TextTertiary,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = ManropeFontFamily,
                            )
                        }
                    }
                }

                item {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = pad),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SourceList(
                            streams = state.stremioStreams,
                            facts = remember(state.stremioStreams, state.probes, state.debridCached, state.runtimeMin) { state.movieFacts() },
                            debridTag = state.debridTag,
                            mediaTitle = state.item?.title.orEmpty(),
                            onPlay = { playStremio(it) },
                            onDownload = { dl(it.url) },
                            loading = state.stremioLoading,
                            scrolling = detailList.isScrollInProgress,
                        )
                        if (state.stremioLoading) {
                            Text(
                                "Buscando em addons Stremio…",
                                color = TextTertiary, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
                }

                // Spacer before bottom
                item { Spacer(Modifier.height(28.dp)) }
            }

            // ── Episódios tab (series only) ─────────────────────────────────
            if (isSeries) {
                // Season chips (FilterChipPill pattern)
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = pad)
                            .padding(top = 18.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (1..maxOf(1, numberOfSeasons)).forEach { season ->
                            val selected = state.selectedSeason == season
                            SeasonChip(
                                label = "Temporada $season",
                                selected = selected,
                                onClick = { viewModel.loadSeason(item.tmdbId, season) },
                            )
                        }
                    }
                }

                // Episode rows
                val episodes = state.seasons[state.selectedSeason] ?: emptyList()
                if (state.selectedSeason !in state.seasons && state.selectedSeason !in state.seasonErrors) item {
                    Row(Modifier.padding(horizontal = pad, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = TextPrimary)
                        Text("Carregando temporada ${state.selectedSeason}", color = TextSecondary)
                    }
                }
                if (state.selectedSeason in state.seasonErrors) item {
                    androidx.compose.material3.TextButton(onClick = { viewModel.loadSeason(item.tmdbId, state.selectedSeason) }, modifier = Modifier.padding(horizontal = pad)) {
                        Text("Tentar carregar temporada ${state.selectedSeason}", color = TextPrimary)
                    }
                }
                items(episodes, key = { it.episodeNumber }) { ep ->
                    // Fontes só no player. O episódio abre o player sem link, igual ao Próximo episódio, e o player busca e
                    // escolhe a fonte. Vai pelo onPlayDirect porque o onPlayEpisode marcaria o episódio como visto já no toque.
                    val openEpisode = if (sourcesInPlayer) ({
                        onPlayDirect("", 0, "T${ep.seasonNumber}:E${ep.episodeNumber}", emptyList(), ep.seasonNumber, ep.episodeNumber, episodes.size, false)
                    }) else ({ viewModel.selectEpisode(ep.seasonNumber, ep.episodeNumber) })
                    EpisodeRowCard(
                        episode = ep,
                        // (D) visto (≥90%) vs vendo (em andamento)
                        watched = state.watchedEpisodes.contains("${ep.seasonNumber}:${ep.episodeNumber}"),
                        watching = state.watchingEpisode == "${ep.seasonNumber}:${ep.episodeNumber}",
                        modifier = Modifier.padding(horizontal = pad, vertical = 5.dp),
                        onPlay = openEpisode,
                        // (A) tocar o card abre o painel de fontes/servidores do episódio, ou toca direto com Fontes só no player
                        onSelect = openEpisode,
                        onOptions = { episodeOptions = ep },
                    )
                }

                item { Spacer(Modifier.height(28.dp)) }
            }

            // ── Elenco (TMDB credits) ──────────────────────────────────────────
            if (state.cast.isNotEmpty()) {
                item {
                    com.joabtv.app.ui.common.SectionHeader("Elenco", Modifier.padding(top = 14.dp), eyebrow = "Quem está no título")
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = pad),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.cast, key = { it.id }) { c ->
                            CastCard(c, onClick = { viewModel.openPerson(c.id, c.name) })
                        }
                    }
                }
            }

            // ── Coleção/franquia em ordem cronológica ──────────────────────────
            if (state.collectionItems.size > 1) {
                item {
                    Column {
                        com.joabtv.app.ui.common.Eyebrow("Coleção", Modifier.padding(start = pad, top = 22.dp, bottom = 3.dp))
                        Row(
                            Modifier.fillMaxWidth().padding(start = pad, end = pad, bottom = 10.dp),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                state.collectionName,
                                color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Text(
                                "${state.collectionItems.size} filmes",
                                color = TextTertiary, fontSize = 12.sp, fontFamily = ManropeFontFamily,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                        }
                        androidx.compose.foundation.lazy.LazyRow(
                            contentPadding = PaddingValues(horizontal = pad),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(state.collectionItems, key = { _, m -> m.tmdbId }) { idx, movie ->
                                CollectionPoster(
                                    order = idx + 1,
                                    movie = movie,
                                    isCurrent = movie.tmdbId == state.item?.tmdbId,
                                    onClick = { onRelatedClick(movie) },
                                )
                            }
                        }
                    }
                }
            }

            // ── Relacionados (TMDB recommendations) ────────────────────────────
            if (state.related.isNotEmpty()) {
                item {
                    com.joabtv.app.ui.common.SectionHeader("Relacionados", Modifier.padding(top = 18.dp), eyebrow = "Você também pode gostar")
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = pad),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.related, key = { it.tmdbId }) { rel ->
                            com.joabtv.app.ui.common.PosterCard(item = rel, onClick = { onRelatedClick(rel) }, modifier = Modifier.width(com.joabtv.app.ui.common.posterWidth()), screen = com.joabtv.app.data.poster.PosterLook.DETAILS)
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(28.dp)) }
        }

        // ── (A) Painel de FONTES/SERVIDORES do episódio selecionado ────────────
        // Reaproveita o visual do bloco "Fontes" do filme (SourceRow), como bottom sheet.
        state.selectedEpisode?.let { (season, episode) ->
            EpisodeServersSheet(
                season = season,
                episode = episode,
                onReload = { viewModel.selectEpisode(season, episode) },
                stremioStreams = state.episodeStremioStreams,
                facts = remember(state.episodeStremioStreams, state.probes, state.debridCached) { state.episodeFacts() },
                debridTag = state.debridTag,
                stremioLoading = state.episodeStremioLoading,
                onDismiss = { viewModel.clearSelectedEpisode() },
                onPlayStremio = { s ->
                    // Não marca "visto" ao clicar — só ao passar de 90% no player.
                    viewModel.clearSelectedEpisode()
                    onPlayDirect(
                        s.url, 0, "T$season:E$episode",
                        state.episodeStremioStreams.sortedByDescending { it == s }.map { MoviePlayerSource(it.label, it.url, addon = it.addon, stream = it) },
                        season, episode, state.seasons[season]?.size ?: 0, true,
                    )
                },
                isDownloadable = { viewModel.isDownloadable(it) },
                onDownloadStremio = { s -> viewModel.downloadSource(s.url, "T$season:E$episode") },
            )
        }

        // ── Trailer no NOSSO ExoPlayer (stream extraído — toca até com embed bloqueado) ──
        trailerExo?.let { s ->
            com.joabtv.app.ui.common.TrailerExoOverlay(s.videoUrl, s.audioUrl, onClose = { trailerExo = null }, title = title)
        }
        // Fallback: IFrame oficial do YouTube (se a extração falhar).
        if (trailerOpen && state.trailerKey.isNotBlank()) {
            com.joabtv.app.ui.common.TrailerYoutubeOverlay(state.trailerKeys.ifEmpty { listOf(state.trailerKey) }) { trailerOpen = false }
        }

        // ── Filmografia do ATOR (clicou no elenco) ──────────────────────────────
        state.personName?.let { person ->
            PersonFilmographySheet(
                name = person,
                items = state.personCredits,
                loading = state.personLoading,
                onDismiss = { viewModel.closePerson() },
                onItemClick = { rel -> viewModel.closePerson(); onRelatedClick(rel) },
            )
        }

    }
}

// ── Filmografia do ator (grade de títulos em que atuou) ───────────────────────
@Composable
private fun PersonFilmographySheet(
    name: String,
    items: List<MovieItem>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onItemClick: (MovieItem) -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.82f)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Background)
                .border(1.dp, Border, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                .padding(16.dp)
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("FILMOGRAFIA", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, fontFamily = ManropeFontFamily, letterSpacing = 1.2.sp)
                    Text(name, color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, fontFamily = SoraFontFamily, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                GlassCircleButton(icon = Icons.Default.Close, onClick = onDismiss, size = 38.dp, iconTint = TextSecondary, contentDescription = "Fechar")
            }
            Spacer(Modifier.height(14.dp))
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
            } else if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nada encontrado", color = TextTertiary, fontSize = 14.sp)
                }
            } else {
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(com.joabtv.app.ui.common.posterWidth()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    gridItems(items, key = { it.tmdbId }) { m ->
                        com.joabtv.app.ui.common.PosterCard(item = m, onClick = { onItemClick(m) }, typeBadge = true, screen = com.joabtv.app.data.poster.PosterLook.DETAILS)
                    }
                }
            }
        }
    }
}

// ── (A) Bottom sheet de fontes/servidores de um episódio ──────────────────────
@Composable
private fun EpisodeServersSheet(
    season: Int,
    episode: Int,
    stremioStreams: List<com.joabtv.app.data.remote.StremioStream>,
    facts: List<com.joabtv.app.data.remote.SourceFacts>,
    debridTag: String = "",
    stremioLoading: Boolean,
    onDismiss: () -> Unit,
    onPlayStremio: (com.joabtv.app.data.remote.StremioStream) -> Unit,
    isDownloadable: (String) -> Boolean = { false },
    onDownloadStremio: (com.joabtv.app.data.remote.StremioStream) -> Unit = {},
    onReload: () -> Unit = {},
) {
    // Scrim cobre a tela inteira; toque fora fecha.
    val scrimSrc = remember { MutableInteractionSource() }
    val scrollState = rememberScrollState()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(interactionSource = scrimSrc, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Card inferior — não fecha ao tocar dentro.
        val cardSrc = remember { MutableInteractionSource() }
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight * 0.9f)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(BackgroundCard)
                .border(1.dp, Border, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(interactionSource = cardSrc, indication = null, onClick = {})
                .padding(horizontal = 16.dp)
                .padding(top = 12.dp, bottom = 18.dp)
                .navigationBarsPadding(),
        ) {
            // Grabber
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(BorderSubtle),
            )
            Spacer(Modifier.height(14.dp))
            // Header: eyebrow + título + fechar
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        "DISPONÍVEL EM",
                        color = Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = ManropeFontFamily,
                        letterSpacing = 1.2.sp,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                    Text(
                        "Episódio $episode · Fontes",
                        fontFamily = SoraFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        color = TextPrimary,
                        letterSpacing = (-0.3).sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassCircleButton(
                        icon = Icons.Default.Refresh,
                        onClick = onReload,
                        size = 38.dp,
                        iconTint = TextSecondary,
                        contentDescription = "Recarregar fontes",
                    )
                    GlassCircleButton(
                        icon = Icons.Default.Close,
                        onClick = onDismiss,
                        size = 38.dp,
                        iconTint = TextSecondary,
                        contentDescription = "Fechar",
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Fontes dos addons, tocam no ExoPlayer.
                SourceList(
                    streams = stremioStreams,
                    facts = facts,
                    mediaTitle = "",
                    onPlay = onPlayStremio,
                    onDownload = { s -> if (isDownloadable(s.url)) ({ onDownloadStremio(s) }) else null },
                    debridTag = debridTag,
                    loading = stremioLoading,
                    scrolling = scrollState.isScrollInProgress,
                )
                if (stremioLoading) {
                    Text(
                        "Buscando em addons Stremio…",
                        color = TextTertiary, fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                } else if (stremioStreams.isEmpty()) {
                    Text(
                        "Nenhum addon tem este episódio.",
                        color = TextTertiary, fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
        }
    }
}

// ── Lista de fontes com filtros e o resultado do teste ──────────────────────

/**
 * Cartões das fontes (filme e episódio). Chips de filtro com contagem só do que está visível,
 * fonte de outro filme escondida atrás do chip "Mostrar todas", resolução real quando o nome
 * não diz e aviso de fonte que não respondeu no teste.
 */
@Composable
internal fun SourceList(
    streams: List<com.joabtv.app.data.remote.StremioStream>,
    facts: List<com.joabtv.app.data.remote.SourceFacts>,
    mediaTitle: String,
    onPlay: (com.joabtv.app.data.remote.StremioStream) -> Unit,
    onDownload: (com.joabtv.app.data.remote.StremioStream) -> (() -> Unit)?,
    cols: Int = if (com.joabtv.app.ui.common.isWideLayout()) 2 else 1,
    debridTag: String = "",
    television: Boolean = false,
    /** Ainda há addon respondendo. A ordem de prioridade só vale quando vira false. */
    loading: Boolean = false,
    /** A página está rolando agora. Adia a ordem do fim da busca até parar. */
    scrolling: Boolean = false,
) {
    if (television) {
        com.joabtv.app.ui.tv.TvScaled { SourceList(streams, facts, mediaTitle, onPlay, onDownload, cols, debridTag, loading = loading, scrolling = scrolling) }
        return
    }
    var filter by remember { mutableStateOf("all") }
    var addonFilter by remember { mutableStateOf("all") }
    var showWrong by remember { mutableStateOf(false) }
    var limit by remember(filter, addonFilter, showWrong) { mutableIntStateOf(24) }
    // Ordem estável dos cartões e das pílulas (ver StableOrder). gen muda quando a lista recomeça.
    val order = remember { StableOrder() }
    val chipOrder = remember { StableKeys() }
    // Ordem das seções por addon. Seção que já está na tela fica no lugar, a que chega depois entra embaixo.
    val secOrder = remember { StableKeys() }
    var gen by remember { mutableIntStateOf(0) }
    fun touchList() { order.touch(); chipOrder.touch(); secOrder.touch() }
    // Filtro escolhido pela pessoa. A lista recomeça e ela já conta como quem mexeu.
    fun restart() { order.reset(); chipOrder.reset(); secOrder.reset(); touchList(); gen++ }
    // Toque ou foco D-pad em qualquer parte da lista. Só observa, o evento segue para o cartão.
    val touchMod = Modifier
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (e.type == androidx.compose.ui.input.pointer.PointerEventType.Press) touchList()
                }
            }
        }
        .onFocusChanged { if (it.hasFocus) touchList() }
    // Cada addon junto, na ordem da configuração (a lista já chega assim), como no Nuvio.
    val rawGroups = remember(streams) { groupReleases(streams) }
    val streamFormat = rememberStreamFormat()
    val ranks = remember(rawGroups) { addonRanks(rawGroups) }
    val groups = remember(rawGroups, ranks) { byAddon(rawGroups, ranks) }
    val byUrl = remember(facts) { facts.associateBy { it.url } }
    fun fact(s: com.joabtv.app.data.remote.StremioStream) = byUrl[s.url]?.copy(addon = s.addon, label = s.releaseText.ifBlank { s.label })
        ?: com.joabtv.app.data.remote.SourceFacts(s.url, s.addon, s.releaseText.ifBlank { s.label }, s.qualityRank, kind = s.kind, nzb = s.nzbUrl.isNotBlank(), name = s.name)
    fun wrong(g: ReleaseGroup) = g.members.all { fact(it).wrongTitle }
    // Contagens e filtros só refazem quando o dado muda, não a cada recomposição.
    val wrongCount = remember(groups, byUrl) { groups.count(::wrong) }
    val visible = remember(groups, byUrl, showWrong) { groups.filter { g -> showWrong || !wrong(g) } }
    // As de outro filme entram aqui. Quem decide se aparecem é a ordem estável, que deixa no lugar a que já estava na tela.
    val filtered = remember(groups, byUrl, filter, addonFilter) {
        filterReleases(groups, ::fact, filter, addonFilter)
    }
    val res = remember(filtered, byUrl, showWrong, limit, loading, scrolling, gen) {
        // Lista vazia é busca nova (outro episódio ou recarga). Começa do zero.
        if (streams.isEmpty()) { order.reset(); chipOrder.reset(); secOrder.reset() }
        // A versão que o Assistir escolhe. Abre a lista no fim da busca se a pessoa não mexeu.
        val best = if (groups.size > 1) facts.getOrNull(com.joabtv.app.data.remote.bestIndex(facts))?.url else null
        order.update(
            filtered, limit, loading = loading, busy = scrolling,
            hide = { g -> !showWrong && wrong(g) },
            off = { fact(it).dead || fact(it).wrongTitle },
            first = { g -> best != null && g.members.any { it.url == best } },
        )
    }
    val filterOn = filter != "all" || addonFilter != "all"
    val shownCount = filtered.count { g -> showWrong || !wrong(g) }
    if (groups.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(sourceSummary(visible.size, shownCount, streams.size, filterOn), color = TextTertiary, fontSize = 13.sp)
        // Idioma e addon se somam. O resumo diz quais filtros estão valendo, na cor das pílulas ligadas.
        activeFilters(filter, addonFilter).takeIf { it.isNotEmpty() }?.let {
            Text(" · $it", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    // Pílulas na ordem canônica. A ordem estável põe a nova no fim e arruma quando a busca termina.
    val chips = buildList<Triple<String, String, Boolean>> {
        sourceChips(visible, ::fact, filter, addonFilter).forEach { add(Triple(it.key, it.label, it.selected)) }
        if (wrongCount > 0) add(Triple("wrong", if (showWrong) "Ocultar outro filme ($wrongCount)" else "Mostrar todas ($wrongCount de outro filme)", showWrong))
    }
    val chipKeys = chips.map { it.first }
    val chipOrdered = remember(chipKeys, loading, scrolling, gen) { chipOrder.update(chipKeys, loading, scrolling) }
    val chipBy = chips.associateBy { it.first }
    // Uma fileira por grupo, cada uma com o rótulo do que filtra (idioma e qualidade, addon). Os dois grupos valem juntos.
    // A pílula de fonte de outro filme tem a fileira dela, sem rótulo, só quando existe.
    if (groups.isNotEmpty() || wrongCount > 0) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("f" to "Mostrar", "a" to "Addon", "w" to "").forEach { (group, rowLabel) ->
            val keys = chipOrdered.filter { it.startsWith(group) && chipBy.containsKey(it) }
            if (keys.isNotEmpty()) androidx.compose.runtime.key(group) {
                Row(touchMod.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(rowLabel, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(64.dp))
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        keys.forEach { k ->
                            val (_, label, selected) = chipBy[k] ?: return@forEach
                            androidx.compose.runtime.key(k) {
                                SeasonChip(label, selected) {
                                    when {
                                        k.startsWith("f:") -> filter = k.removePrefix("f:")
                                        k.startsWith("a:") -> k.removePrefix("a:").let { adn -> addonFilter = if (addonFilter == adn) "all" else adn }
                                        else -> showWrong = !showWrong
                                    }
                                    restart()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val featured = order.featured
    if (filtered.isEmpty() && visible.isNotEmpty() && (filter != "all" || addonFilter != "all")) {
        androidx.compose.material3.TextButton(onClick = { filter = "all"; addonFilter = "all"; restart() }) {
            Text("Nenhuma fonte nestes filtros. Limpar filtros", color = TextPrimary)
        }
    }
    // Seções por addon quando há mais de um e nenhum está escolhido. Valem a ordem da configuração (a melhor versão do fim da
    // busca não puxa o addon dela para cima), com a ordem estável enquanto os addons respondem. O título leva o nome, a
    // quantidade e um fio fino.
    val sectionRank = res.list.map { sectionOf(it.group, ranks) }.distinct().sortedBy { ranks[it] ?: Int.MAX_VALUE }
    val sectionNames = remember(sectionRank, loading, scrolling, gen) { secOrder.update(sectionRank, loading, scrolling) }
    val sectioned = sectionNames.size > 1 && addonFilter == "all"
    val sectionTotals = filtered.filter { g -> showWrong || !wrong(g) }.groupingBy { sectionOf(it, ranks) }.eachCount()
    val blocks: List<Pair<String?, List<ShownRelease>>> =
        if (sectioned) sectionNames.map { n -> n to res.list.filter { sectionOf(it.group, ranks) == n } } else listOf(null to res.list)
    blocks.forEach { (sectionName, cards) ->
        if (sectionName != null) SourceSectionHead(sectionName, cards.size, sectionTotals[sectionName] ?: cards.size)
        cards.chunked(cols.coerceAtLeast(1)).forEach { row ->
            androidx.compose.runtime.key(row.first().id) {
                Row(touchMod.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { shownRelease ->
                        androidx.compose.runtime.key(shownRelease.id) {
                            val group = shownRelease.group
                            val source = shownRelease.lead
                            val f = fact(source)
                            val height = f.probe?.height ?: 0
                            val providers = group.members.map { it.addon }.distinct()
                            // Texto do cartão só refaz quando a fonte, os addons ou a resolução medida mudam.
                            val info = remember(source, providers, mediaTitle, height) {
                                val i = releaseInfo(source, mediaTitle, providers)
                                if (source.qualityRank == 0 && height > 0) i.copy(quality = com.joabtv.app.data.remote.heightLabel(height)) else i
                            }
                            val note = when { f.wrongTitle -> "Parece ser outro filme com nome parecido"; f.dead -> "Não respondeu no teste agora"; else -> null }
                            val (tag, color) = if (f.wrongTitle) "OUTRO" to LiveRed else "" to TextTertiary
                            val transport = remember(source, debridTag, f.debrid) { transportOf(source, debridTag, f.debrid >= 2) }
                            val formatted = remember(source, streamFormat, debridTag) { sourceFormatted(source, mediaTitle, streamFormat, debridTag) }
                            Box(Modifier.weight(1f)) {
                                SourceCard(info, tag, color, onClick = { onPlay(source) }, onDownload = onDownload(source), note = note,
                                    suggested = shownRelease.id == featured, formatted = formatted, transport = transport)
                            }
                        }
                    }
                    repeat(cols.coerceAtLeast(1) - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    if (res.rest > 0) com.joabtv.app.ui.common.JoabButton("Mostrar mais (${res.rest})", { touchList(); limit += 24 })
    if (res.list.isEmpty() && streams.isNotEmpty()) Text(
        if (wrongCount > 0 && !showWrong) "As fontes encontradas parecem ser de outro filme. Use Mostrar todas para conferir."
        else "Nenhuma versão neste filtro.", color = TextSecondary, fontSize = 13.sp,
    )
}

/** Título de uma seção da lista de fontes. O nome do addon, a quantidade de versões e um fio fino até a borda. */
@Composable
private fun SourceSectionHead(name: String, shown: Int, total: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name.ifBlank { "Outras fontes" }, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = ManropeFontFamily, maxLines = 1)
        Spacer(Modifier.width(10.dp))
        Text(sectionCount(shown, total), color = TextTertiary, fontSize = 13.sp, maxLines = 1)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Border))
    }
}

// ── Meta dot separator ──────────────────────────────────────────────────────
@Composable
private fun MetaDot(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(3.dp)
            .clip(CircleShape)
            .background(TextTertiary),
    )
}

// ── Season chip (pill, padrão FilterChipPill) ────────────────────────────────
@Composable
private fun SeasonChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    com.joabtv.app.ui.common.FilterChipPill(label, selected, onClick)
}

// ── Source row card ─────────────────────────────────────────────────────────
@Composable
private fun SourceRow(
    label: String,
    quality: String,
    tag: String,
    tagColor: Color,
    onClick: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    // Foco D-pad (TV): borda branca + fundo Accent + elevação para mostrar a fonte selecionada.
    val borderColor = if (focused) Color.White else if (pressed) Accent else Border

    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(src)
            .shadow(if (focused) 16.dp else if (pressed) 10.dp else 0.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(if (focused) AccentSoft else BackgroundCard)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(16.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        // Left icon box
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tagColor.copy(.14f))
                .border(1.dp, tagColor.copy(.35f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.PlayArrow,
                null,
                tint = tagColor,
                modifier = Modifier.size(18.dp),
            )
        }
        // Labels
        Column(Modifier.weight(1f)) {
            Text(
                label,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
                color = TextPrimary,
                fontFamily = ManropeFontFamily,
            )
            Text(
                quality,
                fontSize = 11.5.sp,
                color = TextTertiary,
                fontFamily = ManropeFontFamily,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        // Tag pill
        Text(
            tag,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(tagColor.copy(.18f))
                .border(1.dp, tagColor.copy(.35f), RoundedCornerShape(6.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            color = tagColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = ManropeFontFamily,
            letterSpacing = 0.5.sp,
        )
        // Botão de download (só fontes .mp4 baixáveis)
        if (onDownload != null) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(Accent.copy(0.18f))
                    .clickable { onDownload() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Download, "Baixar", tint = Accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

// Mostra qualidade/áudio da fonte Stremio ANTES de tocar (resolução + addon + dub/leg).
private fun stremioQuality(s: com.joabtv.app.data.remote.StremioStream): String {
    val res = when {
        s.qualityRank >= 2160 -> "4K"
        s.qualityRank >= 1080 -> "1080p"
        s.qualityRank >= 720 -> "720p"
        s.qualityRank >= 480 -> "480p"
        else -> "HD"
    }
    val audio = when {
        s.label.contains("legenda", true) || Regex("\\bleg\\b", RegexOption.IGNORE_CASE).containsMatchIn(s.label) -> "Legendado"
        s.label.contains("dubl", true) || s.label.contains("portugu", true) || s.label.contains("nacional", true) ||
            Regex("\\bdub\\b", RegexOption.IGNORE_CASE).containsMatchIn(s.label) -> "Dublado"
        else -> ""
    }
    return listOf(res, audio).filter { it.isNotBlank() }.joinToString(" · ")
        .ifBlank { if (com.joabtv.app.data.torrent.TorrentMagnet.isMagnet(s.url)) "P2P" else "HTTP" }
}

// ── Cartão de ator (elenco) ───────────────────────────────────────────────────
@Composable
private fun CastCard(member: com.joabtv.app.domain.model.CastMember, onClick: () -> Unit = {}) {
    Column(
        Modifier.width(100.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Ver filmes de ${member.name}", onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(92.dp).clip(CircleShape).background(Surface2),
            contentAlignment = Alignment.Center,
        ) {
            if (member.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = member.photoUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            } else {
                Icon(Icons.Default.Person, null, tint = TextTertiary, modifier = Modifier.size(36.dp))
            }
        }
        Text(
            member.name,
            color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        )
        if (member.character.isNotBlank()) {
            Text(
                member.character,
                color = TextTertiary, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
            )
        }
    }
}

// ── Empty state for unavailable sources ───────────────────────────────────────
@Composable
private fun SourceEmptyState() {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BackgroundCard)
            .border(1.dp, Border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(BackgroundCard2)
                .border(1.dp, Border, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.PlayArrow,
                null,
                tint = TextTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                "Indisponível no momento",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = TextPrimary,
                fontFamily = SoraFontFamily,
            )
            Text(
                "Nenhuma fonte encontrada para este título.",
                fontSize = 11.5.sp,
                color = TextTertiary,
                fontFamily = ManropeFontFamily,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

// ── Episode row card ────────────────────────────────────────────────────────
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRowCard(
    episode: EpisodeItem,
    watched: Boolean,
    watching: Boolean = false,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onSelect: () -> Unit,
    onOptions: () -> Unit,
) {
    val rowSrc = remember { MutableInteractionSource() }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val stacked = config.screenHeightDp >= 480 && (config.screenWidthDp < 360 || config.screenWidthDp < 600 && fontScale > 1.3f)
    val watchingColor = Color(0xFFF5A623) // âmbar = "vendo"
    // Visto -> leve dim; vendo -> destaque âmbar sem dim.
    val cardAlpha = if (watched) 0.62f else 1f
    val cardBorder = when {
        watched -> Accent.copy(alpha = 0.35f)
        watching -> watchingColor.copy(alpha = 0.55f)
        else -> Border
    }
    FlowRow(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(BackgroundCard)
            .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
            // (A) tocar o card abre o painel de fontes/servidores do episódio
            .combinedClickable(interactionSource = rowSrc, indication = androidx.compose.foundation.LocalIndication.current, onClick = onSelect, onLongClick = onOptions, onLongClickLabel = "Opções do episódio")
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Thumbnail 16:9 com overlay + play glass
        Box(
            Modifier
                .then(if (stacked) Modifier.fillMaxWidth().aspectRatio(16f / 9f) else Modifier.width(120.dp).height(68.dp))
                .align(Alignment.CenterVertically)
                .clip(RoundedCornerShape(12.dp))
                .background(BackgroundCard2)
                .border(1.dp, Border, RoundedCornerShape(12.dp))
                .alpha(cardAlpha),
            contentAlignment = Alignment.Center,
        ) {
            if (episode.stillUrl.isNotBlank()) {
                AsyncImage(
                    model = episode.stillUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Dark overlay p/ legibilidade do play
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.28f)),
            )
            // Círculo: visto=check(Accent) · vendo=play(âmbar) · não visto=play(glass)
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(when {
                        watched -> Accent.copy(alpha = 0.92f)
                        watching -> watchingColor.copy(alpha = 0.92f)
                        else -> GlassBg
                    })
                    .border(1.dp, when {
                        watched -> Accent
                        watching -> watchingColor
                        else -> BorderSubtle
                    }, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (watched) Icons.Default.Check else Icons.Default.PlayArrow,
                    null,
                    tint = if (watched || watching) Color.White else TextPrimary,
                    modifier = Modifier.size(15.dp),
                )
            }
            // Episode number badge (canto inferior-esquerda)
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    "EP ${episode.episodeNumber}",
                    color = Color.White,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = ManropeFontFamily,
                    letterSpacing = 0.5.sp,
                )
            }
        }

        // Title + overview
        Column(
            Modifier.then(if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f))
                .align(Alignment.CenterVertically).alpha(cardAlpha),
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${episode.episodeNumber}. ${episode.name}",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp,
                    color = TextPrimary,
                    maxLines = 2,
                    lineHeight = 18.sp,
                    overflow = TextOverflow.Ellipsis,
                    fontFamily = SoraFontFamily,
                    modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f, fill = false),
                )
                // Badge: VISTO (≥90%) ou VENDO (em andamento)
                if (watched || watching) {
                    val badgeColor = if (watched) Accent else watchingColor
                    Text(
                        if (watched) "VISTO" else "VENDO",
                        color = badgeColor,
                        fontSize = 8.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = ManropeFontFamily,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(badgeColor.copy(alpha = 0.16f))
                            .border(1.dp, badgeColor.copy(alpha = 0.35f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            // Meta do episódio: data de lançamento · duração · nota (minimalista).
            val epMeta = remember(episode.airDate, episode.runtimeMin, episode.rating) {
                buildList {
                    fmtIsoDateMobile(episode.airDate).takeIf { it.isNotBlank() }?.let { add(it) }
                    if (episode.runtimeMin > 0) add("${episode.runtimeMin} min")
                    if (episode.rating > 0) add("★ %.1f".format(episode.rating))
                }
            }
            if (epMeta.isNotEmpty()) {
                Text(
                    epMeta.joinToString("  ·  "),
                    fontSize = 10.5.sp,
                    lineHeight = 14.sp,
                    color = TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = ManropeFontFamily,
                    modifier = Modifier.padding(top = 3.dp),
                    maxLines = if (stacked) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (episode.overview.isNotBlank()) {
                Text(
                    episode.overview,
                    fontSize = 11.5.sp,
                    color = TextTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontFamily = ManropeFontFamily,
                    modifier = Modifier.padding(top = 3.dp),
                    lineHeight = 15.sp,
                )
            }
        }

        SmallPlayBtn("PLAY", Accent, onPlay, Modifier.align(Alignment.CenterVertically))
    }
}

// ── Small play button (tag pill clicável) ─────────────────────────────────────
@Composable
private fun SmallPlayBtn(label: String, accentColor: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val src = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier.heightIn(min = 48.dp)
            .pressScale(src)
            .clip(RoundedCornerShape(7.dp))
            .background(if (focused) accentColor else accentColor.copy(alpha = 0.16f))
            .border(if (focused) 2.dp else 1.dp, if (focused) Color.White else accentColor.copy(alpha = 0.40f), RoundedCornerShape(7.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val fg = if (focused) Color(0xFF06070A) else accentColor
        Icon(
            Icons.Default.PlayArrow,
            null,
            tint = fg,
            modifier = Modifier.size(11.dp),
        )
        Text(
            label,
            color = fg,
            fontSize = 9.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = ManropeFontFamily,
            letterSpacing = 0.4.sp,
        )
    }
}

// ── (B) Botão "Minha Lista" / "Salvo" (glass circular com estado) ─────────────
@Composable
private fun SaveListButton(saved: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(src)
            .size(52.dp)
            .clip(CircleShape)
            .background(if (saved) AccentSoft else Surface2)
            .border(1.dp, if (saved) Accent.copy(alpha = 0.6f) else Color.Transparent, CircleShape)
            // Indicação do tema. Na TV vira o anel de foco do controle.
            .clickable(interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (saved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
            contentDescription = if (saved) "Salvo na Minha Lista" else "Adicionar à Minha Lista",
            tint = if (saved) Accent else TextPrimary,
            modifier = Modifier.size(21.dp),
        )
    }
}
