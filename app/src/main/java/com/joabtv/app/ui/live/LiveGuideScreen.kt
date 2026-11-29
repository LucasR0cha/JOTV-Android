package com.joabtv.app.ui.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.joabtv.app.data.live.LiveBrowseFilter
import com.joabtv.app.data.live.LiveChannelBrowser
import com.joabtv.app.ui.common.LocalIsTv
import com.joabtv.app.ui.common.topInsetsPadding
import com.joabtv.app.ui.theme.Background
import com.joabtv.app.ui.theme.DisplayFont
import com.joabtv.app.ui.theme.TextPrimary
import com.joabtv.app.ui.theme.TextTertiary
import com.joabtv.app.ui.tv.TvButton
import com.joabtv.app.ui.tv.TvChip
import com.joabtv.app.ui.tv.r
import com.joabtv.app.ui.tv.rs
import com.joabtv.app.ui.tv.tvPad
import kotlinx.coroutines.delay

/**
 * Guia de TV da aba Ao vivo. A grade de horários com os canais das fontes ligadas, filtrada por Todos, Favoritos ou Recentes. OK num canal
 * ou programa abre o player naquele canal.
 */
@Composable
fun LiveGuideScreen(onBack: () -> Unit, onPlay: (String) -> Unit, viewModel: LivePlayerViewModel = hiltViewModel()) {
    val st by viewModel.state.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    var filter by remember { mutableStateOf(LiveBrowseFilter()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val rows = remember(st.channels, st.sources, st.epg, st.favorites, st.recents, filter, now / 60_000L) {
        LiveChannelBrowser.filter(st.channels, st.sources.filter { it.enabled }, st.epg, st.favorites, st.recents, filter, System.currentTimeMillis())
    }
    val numbers = remember(st.channels) { LiveChannelBrowser.numbers(st.channels) }
    val names = remember(st.sources) { st.sources.associate { it.id to it.name } }
    BackHandler(onBack = onBack)

    Column(
        Modifier.fillMaxSize().background(Background)
            .then(if (tv) Modifier.padding(horizontal = tvPad, vertical = 2.2.r) else Modifier.topInsetsPadding().padding(horizontal = 12.dp, vertical = 8.dp)),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = if (tv) 1.r else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Guia de TV", color = TextPrimary, fontSize = if (tv) 2.6.rs else 22.sp, fontWeight = FontWeight.ExtraBold, fontFamily = DisplayFont)
            Text("${rows.size} canais", color = TextTertiary, fontSize = if (tv) 1.2.rs else 13.sp, modifier = Modifier.padding(start = if (tv) 1.4.r else 10.dp))
            Spacer(Modifier.weight(1f))
            if (tv) TvButton("Voltar", onBack, icon = Icons.AutoMirrored.Filled.ArrowBack)
            else com.joabtv.app.ui.common.JoabButton("Voltar", onBack, icon = Icons.AutoMirrored.Filled.ArrowBack, compact = true)
        }
        if (tv) LazyRow(Modifier.padding(bottom = 1.r), horizontalArrangement = Arrangement.spacedBy(.6.r)) {
            item { TvChip("Todos", filter.mode == "all", { filter = filter.copy(mode = "all") }) }
            item { TvChip("Favoritos", filter.mode == "fav", { filter = filter.copy(mode = "fav") }, icon = Icons.Default.Star) }
            item { TvChip("Recentes", filter.mode == "recent", { filter = filter.copy(mode = "recent") }) }
        } else LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { com.joabtv.app.ui.common.FilterChipPill("Todos", filter.mode == "all", { filter = filter.copy(mode = "all") }) }
            item { com.joabtv.app.ui.common.FilterChipPill("Favoritos", filter.mode == "fav", { filter = filter.copy(mode = "fav") }, icon = Icons.Default.Star) }
            item { com.joabtv.app.ui.common.FilterChipPill("Recentes", filter.mode == "recent", { filter = filter.copy(mode = "recent") }) }
        }
        LiveGuideGrid(
            channels = rows, epg = st.epg, favorites = st.favorites, numbers = numbers, sourceNames = names, currentId = "", now = now,
            onTune = onPlay, onFavorite = viewModel::toggleFavorite, onGuide = viewModel::ensureGuide, modifier = Modifier.weight(1f),
        )
    }
}
