package com.joabtv.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.joabtv.app.ui.theme.Accent
import com.joabtv.app.ui.theme.Background
import com.joabtv.app.ui.theme.BackgroundCard2
import com.joabtv.app.ui.theme.DisplayFont
import com.joabtv.app.ui.theme.Gold
import com.joabtv.app.ui.theme.Inter
import com.joabtv.app.ui.theme.TextPrimary
import com.joabtv.app.ui.theme.TextSecondary
import com.joabtv.app.ui.theme.TextTertiary
import com.joabtv.app.ui.tv.TvButton
import com.joabtv.app.ui.tv.TvChip
import com.joabtv.app.ui.tv.TvEyebrow
import com.joabtv.app.ui.tv.TvRow
import com.joabtv.app.ui.tv.TvScaled
import com.joabtv.app.ui.tv.TvScrollArea
import com.joabtv.app.ui.tv.r
import com.joabtv.app.ui.tv.rs
import com.joabtv.app.ui.tv.tvClick
import com.joabtv.app.ui.tv.tvColumns
import com.joabtv.app.ui.tv.tvFocusLayer
import com.joabtv.app.ui.tv.tvFocusScaleState
import com.joabtv.app.ui.tv.tvPad

/**
 * Aba Ao vivo da TV, no desenho do webOS. Botões e filtros em fileiras soltas e os canais em cartões de 16 por 9 com o logo (ou as iniciais),
 * o que passa agora e a barra de progresso. OK toca, segurar OK favorita, e o botão Guia de TV abre a grade de horários.
 */
@Composable
fun TvLiveScreen(
    onPlay: (String) -> Unit,
    onSources: () -> Unit,
    onGuide: () -> Unit,
    viewModel: LiveTvViewModel = hiltViewModel(),
) {
    val v by viewModel.view.collectAsStateWithLifecycle()
    var pickingSource by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    val firstCard = remember { FocusRequester() }
    var seeded by remember { mutableStateOf(false) }
    // O foco entra no primeiro canal quando a lista chega, uma vez só, para uma atualização não puxar o foco de quem está nos botões.
    LaunchedEffect(v.rows.isNotEmpty()) {
        if (!seeded && v.rows.isNotEmpty()) { seeded = true; withFrameNanos { }; runCatching { firstCard.requestFocus() } }
    }

    if (pickingSource) TvScaled {
        com.joabtv.app.ui.settings.LiveChoice(
            title = "Fonte dos canais", sub = null,
            choices = listOf(Triple("Todas as fontes", null, v.sourceId.isBlank())) + v.sources.map { (id, name) -> Triple(name, null, id == v.sourceId) },
            onPick = { index -> viewModel.setSource(if (index == 0) "" else v.sources.getOrNull(index - 1)?.first.orEmpty()); pickingSource = false },
            onDismiss = { pickingSource = false },
        )
    }
    if (searching) TvScaled {
        com.joabtv.app.ui.common.TvTextPrompt(
            title = "Buscar canal", initial = v.query, maxLength = 40, okLabel = "Buscar", placeholder = "Nome do canal ou grupo",
            onDone = { viewModel.setQuery(it); searching = false }, onDismiss = { searching = false },
        )
    }

    val columns = tvColumns(4)
    TvScrollArea(inset = 2.r) {
        LazyColumn(Modifier.fillMaxSize().background(Background), contentPadding = PaddingValues(bottom = 4.r)) {
            item {
                Column(Modifier.padding(horizontal = tvPad).padding(top = 2.4.r, bottom = .6.r)) {
                    TvEyebrow("TV ao vivo")
                    Text("Ao vivo", color = TextPrimary, fontSize = 3.6.rs, lineHeight = 4.rs, letterSpacing = (-.08).rs, fontWeight = FontWeight.ExtraBold, fontFamily = DisplayFont)
                    Text(
                        when {
                            !v.hasSources -> "Listas M3U, contas Xtream e addons com canais"
                            v.loading && v.total == 0 -> "Carregando canais"
                            v.epgLoading -> "${v.total} canais · carregando o guia"
                            else -> "${v.total} canais"
                        },
                        color = TextTertiary, fontSize = 1.2.rs, modifier = Modifier.padding(top = .3.r),
                    )
                }
            }
            if (!v.hasSources) {
                item {
                    Column(Modifier.padding(horizontal = tvPad, vertical = 2.r)) {
                        Text("Nenhuma fonte de canais", color = TextPrimary, fontSize = 1.8.rs, fontWeight = FontWeight.Bold)
                        Text(
                            "Adicione uma lista M3U ou uma conta Xtream, ou instale um addon com canais ao vivo, para ver os canais aqui com o guia de programação.",
                            color = TextSecondary, fontSize = 1.2.rs, modifier = Modifier.padding(top = .6.r, bottom = 1.4.r),
                        )
                        TvButton("Adicionar fonte", onSources, icon = Icons.Default.Add, primary = true)
                    }
                }
                return@LazyColumn
            }
            item {
                TvRow(gap = .8.r, vertical = .3.r) {
                    item { TvButton("Guia de TV", onGuide, icon = Icons.Default.GridView) }
                    item { TvButton("Fonte · ${v.sources.firstOrNull { it.first == v.sourceId }?.second ?: "Todas as fontes"}", { pickingSource = true }, icon = Icons.Default.LiveTv) }
                    item { TvButton(if (v.loading) "Atualizando" else "Atualizar", { if (!v.loading) viewModel.reload() }, icon = Icons.Default.Refresh, busy = v.loading) }
                    item {
                        TvButton(
                            if (v.query.isBlank()) "Buscar canal" else "Limpar busca",
                            { if (v.query.isBlank()) searching = true else viewModel.setQuery("") }, icon = Icons.Default.Search,
                        )
                    }
                    item { TvButton("Fontes", onSources, icon = Icons.Default.Layers) }
                }
            }
            item {
                TvRow(gap = .6.r, vertical = .2.r) {
                    item { TvChip("Todos ${v.total}", v.filter == LiveTvViewModel.ALL, { viewModel.setFilter(LiveTvViewModel.ALL) }) }
                    if (v.favoriteCount > 0) item { TvChip("Favoritos ${v.favoriteCount}", v.filter == LiveTvViewModel.FAV, { viewModel.setFilter(LiveTvViewModel.FAV) }, icon = Icons.Default.Star) }
                    if (v.recentCount > 0) item { TvChip("Recentes ${v.recentCount}", v.filter == LiveTvViewModel.RECENT, { viewModel.setFilter(LiveTvViewModel.RECENT) }) }
                    if (v.groups.size > 1) v.groups.forEach { (g, n) -> item(key = "g:$g") { TvChip("$g $n", v.filter == "g:$g", { viewModel.setFilter("g:$g") }) } }
                }
            }
            v.error?.let { message -> item { Text(message, color = TextSecondary, fontSize = 1.1.rs, modifier = Modifier.padding(horizontal = tvPad, vertical = .6.r)) } }
            if (v.rows.isEmpty()) {
                item { Text(if (v.loading) "Carregando canais…" else "Nenhum canal aqui.", color = TextTertiary, fontSize = 1.3.rs, modifier = Modifier.padding(tvPad)) }
                return@LazyColumn
            }
            itemsIndexed(v.rows.chunked(columns), key = { _, line -> line.first().channel.id }) { lineIndex, line ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = tvPad).padding(top = if (lineIndex == 0) 1.r else 0.dp, bottom = 1.6.r),
                    horizontalArrangement = Arrangement.spacedBy(1.5.r),
                ) {
                    line.forEachIndexed { column, row ->
                        Box(Modifier.weight(1f)) {
                            LaunchedEffect(row.channel.id, v.now / 300_000L) { viewModel.ensureGuide(row.channel.id) }
                            TvChannelCard(
                                row, v.now, onClick = { onPlay(row.channel.id) }, onLongClick = { viewModel.toggleFavorite(row.channel.id) },
                                requester = if (lineIndex == 0 && column == 0) firstCard else null,
                            )
                        }
                    }
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Cartão de canal da TV. O logo fica num quadrado no meio (ou as iniciais), a barra mostra quanto do programa já passou. */
@Composable
private fun TvChannelCard(row: LiveRow, now: Long, onClick: () -> Unit, onLongClick: () -> Unit, requester: FocusRequester?) {
    val c = row.channel
    var focused by remember { mutableStateOf(false) }
    val scale = tvFocusScaleState(focused, 1.05f)
    val shape = RoundedCornerShape(.9.r)
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).tvFocusLayer(scale, cached = true)
                .shadow(if (focused) 1.2.r else 0.dp, shape).clip(shape).background(BackgroundCard2)
                .then(if (focused) Modifier.border(.22.r, Color.White, shape) else Modifier)
                .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
                .onFocusChanged { focused = it.isFocused }
                .tvClick(onClick, onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            LiveLogo(c, Modifier.fillMaxHeight(.66f).aspectRatio(1f), corner = 1.4.r, fontSize = 3.4.rs, pad = .8.r)
            if (row.favorite) Icon(Icons.Default.Star, "Favorito", tint = Gold, modifier = Modifier.align(Alignment.TopEnd).padding(.6.r).size(1.6.r))
            val n = row.now
            if (n != null && !n.approx) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(.32.r).background(Color.Black.copy(alpha = .55f))) {
                Box(Modifier.fillMaxWidth(n.progress(now)).fillMaxHeight().background(Accent))
            }
        }
        Text(
            c.name, color = if (focused) TextPrimary else TextSecondary, fontSize = 1.05.rs, fontWeight = FontWeight.SemiBold, fontFamily = Inter,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = .8.r),
        )
        val sub = row.now?.title
            ?: row.next?.let { "A seguir " + (if (it.approx) "" else hhmm(it.start) + " ") + it.title }
            ?: c.subtitle.ifBlank { LiveTvViewModel.groupLabel(c) }
        if (sub.isNotBlank()) Text(
            sub, color = TextTertiary, fontSize = .85.rs, fontFamily = Inter, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = .2.r),
        )
    }
}
