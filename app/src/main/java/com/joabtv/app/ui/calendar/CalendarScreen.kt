package com.joabtv.app.ui.calendar

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.joabtv.app.data.calendar.CalEvent
import com.joabtv.app.data.calendar.CalendarAlerts
import com.joabtv.app.data.calendar.CalendarEngine as E
import com.joabtv.app.data.calendar.K_CINEMA
import com.joabtv.app.data.calendar.K_DIGITAL
import com.joabtv.app.data.calendar.K_EPISODE
import com.joabtv.app.data.calendar.K_PREMIERE
import com.joabtv.app.data.calendar.K_SEASON
import com.joabtv.app.data.calendar.SRC_EXTRA
import com.joabtv.app.data.calendar.SRC_LIST
import com.joabtv.app.data.calendar.SRC_WATCHING
import com.joabtv.app.data.calendar.T_MOVIE
import com.joabtv.app.data.calendar.T_SERIES
import com.joabtv.app.domain.model.MovieItem
import com.joabtv.app.ui.common.Badge
import com.joabtv.app.ui.common.ContentWithSummary
import com.joabtv.app.ui.common.FilterChipPill
import com.joabtv.app.ui.common.GlassCircleButton
import com.joabtv.app.ui.common.JoabButton
import com.joabtv.app.ui.common.JoabEmptyState
import com.joabtv.app.ui.common.PageHeader
import com.joabtv.app.ui.common.SettingsSection
import com.joabtv.app.ui.common.SkeletonBox
import com.joabtv.app.ui.common.SpinningIcon
import com.joabtv.app.ui.common.SummaryCard
import com.joabtv.app.ui.common.SummaryRow
import com.joabtv.app.ui.common.pagePadding
import com.joabtv.app.ui.common.rememberShimmer
import com.joabtv.app.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Calendário de lançamentos no celular. Semana como agenda vertical com a tira de dias no topo, Mês em grade com
 * miniaturas. O primeiro desenho sai do cache e a atualização corre enquanto a tela está aberta.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(onItemClick: (MovieItem) -> Unit, vm: CalendarViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var filtersOpen by remember { mutableStateOf(false) }
    var hiddenOpen by remember { mutableStateOf(false) }
    var dayOpen by remember { mutableStateOf<Long?>(null) }
    var notifyBusy by remember { mutableStateOf(false) }

    // Sair da tela cancela a fila de atualização.
    LaunchedEffect(Unit) { vm.refresh() }

    fun notifyResult(on: Boolean) {
        notifyBusy = false
        if (on) vm.setNotify(true)
        else scope.launch { snack.showSnackbar("Ative as notificações do JOTV nos ajustes do aparelho.") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifyResult(granted && CalendarAlerts.canNotify(ctx))
    }
    val onBell: () -> Unit = {
        if (ui.state.notifyOn) vm.setNotify(false)
        else if (CalendarAlerts.canNotify(ctx)) vm.setNotify(true)
        else if (Build.VERSION.SDK_INT >= 33) { notifyBusy = true; permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        else notifyResult(false)
    }
    val open: (CalEvent) -> Unit = { onItemClick(it.toMovieItem()) }
    val hide: (CalEvent) -> Unit = { e ->
        vm.hide(e.key)
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            val r = snack.showSnackbar("Removido do calendário", actionLabel = "Desfazer", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) vm.unhide(e.key)
        }
    }

    Box(Modifier.fillMaxSize().background(Background)) {
        ContentWithSummary(summary = { UpcomingSummary(ui, open) }) { below ->
            val header: LazyGridScope.() -> Unit = {
                full("head") {
                    // A grade já tem a margem lateral, e o cabeçalho e os controles trazem a deles.
                    Column(Modifier.bleed(pagePadding())) {
                        PageHeader("Calendário", sub = ui.period, trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GlassCircleButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, { vm.step(-1) }, contentDescription = if (ui.month) "Mês anterior" else "Semana anterior")
                                GlassCircleButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, { vm.step(1) }, contentDescription = if (ui.month) "Próximo mês" else "Próxima semana")
                            }
                        })
                        Controls(ui, vm, notifyBusy, onBell, { filtersOpen = true }, { hiddenOpen = true })
                    }
                }
            }
            if (ui.month) MonthView(ui, header, below, onDay = { dayOpen = it })
            else WeekAgenda(ui, header, below, open, hide)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }

    if (filtersOpen) Sheet("O que mostrar", { filtersOpen = false }) { FiltersPanel(ui, vm) }
    if (hiddenOpen) Sheet("Itens ocultos", { hiddenOpen = false }) { HiddenPanel(ui, vm) }
    dayOpen?.let { day ->
        Sheet("${E.weekdayName(day)}, ${E.dayLabel(day)}", { dayOpen = null }) {
            ui.index[day].orEmpty().forEach { e ->
                EventCard(e, ui.today, { dayOpen = null; open(e) }, { hide(e) }, Modifier.padding(bottom = 12.dp))
            }
        }
    }
    LaunchedEffect(dayOpen, ui.index) { dayOpen?.let { if (ui.index[it].isNullOrEmpty()) dayOpen = null } }
}

/** Ocupa também a margem lateral da grade, para quem já traz a própria margem. */
private fun Modifier.bleed(pad: androidx.compose.ui.unit.Dp): Modifier = layout { m, c ->
    val extra = (pad * 2).roundToPx()
    val p = m.measure(c.copy(minWidth = 0, maxWidth = c.maxWidth + extra))
    layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
}

private fun LazyGridScope.full(key: String, content: @androidx.compose.runtime.Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

// ── Barra de controles ──────────────────────────────────────────────────────

@Composable
private fun Controls(
    ui: CalendarUi, vm: CalendarViewModel, notifyBusy: Boolean, onBell: () -> Unit,
    onFilters: () -> Unit, onHidden: () -> Unit,
) {
    val pad = pagePadding()
    Column(Modifier.fillMaxWidth().padding(horizontal = pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChipPill("Semana", selected = !ui.month, onClick = { vm.setView(false) })
            FilterChipPill("Mês", selected = ui.month, onClick = { vm.setView(true) })
            Spacer(Modifier.weight(1f))
            FilterChipPill("Hoje", selected = false, onClick = vm::goToday, icon = Icons.Default.EventAvailable)
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChipPill("O que mostrar", selected = false, onClick = onFilters, icon = Icons.Default.Tune)
            FilterChipPill("Itens ocultos (${ui.hidden.size})", selected = false, onClick = onHidden, icon = Icons.Default.VisibilityOff)
            FilterChipPill(
                if (ui.state.notifyOn) "Avisos ligados" else "Avisos de lançamento",
                selected = ui.state.notifyOn, onClick = onBell, tonal = true, busy = notifyBusy,
                icon = if (ui.state.notifyOn) Icons.Default.NotificationsActive else Icons.Default.NotificationsNone,
            )
        }
        when {
            ui.refreshing && ui.index.isNotEmpty() -> StatusLine("Atualizando datas…") { SpinningIcon(tint = TextTertiary, size = 14.dp) }
            ui.offline -> StatusLine("Sem conexão. Mostrando as datas guardadas.") {
                Icon(Icons.Default.CloudOff, null, tint = TextTertiary, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun StatusLine(text: String, icon: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        icon()
        Text(text, color = TextTertiary, fontSize = 13.sp, fontFamily = Inter)
    }
}

// ── Semana ──────────────────────────────────────────────────────────────────

@Composable
private fun WeekAgenda(
    ui: CalendarUi, header: LazyGridScope.() -> Unit, below: (@Composable () -> Unit)?,
    open: (CalEvent) -> Unit, hide: (CalEvent) -> Unit,
) {
    val pad = pagePadding()
    val start = E.weekStart(ui.anchor)
    val days = (start..start + 6).filter { !ui.index[it].isNullOrEmpty() }
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Posição de cada dia na grade, para a tira levar até ele.
    val headerIndex = remember(days, ui.index) {
        var i = 2
        days.associateWith { d -> i.also { i += 1 + ui.index.getValue(d).size } }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(300.dp), state = grid, modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header()
        full("strip") {
            DayStrip(start, ui.today, ui.index) { d ->
                (headerIndex[d] ?: headerIndex.entries.firstOrNull { it.key > d }?.value)?.let { scope.launch { grid.animateScrollToItem(it) } }
            }
        }
        when {
            !ui.ready || (ui.refreshing && ui.index.isEmpty() && ui.hasTitles) -> full("loading") { Loading() }
            !ui.hasTitles -> full("empty") {
                JoabEmptyState(
                    Icons.Default.CalendarMonth, "Seu calendário está vazio",
                    "Salve filmes e séries na Minha Lista ou comece a assistir. Também dá para usar Adicionar ao calendário no detalhe.",
                )
            }
            days.isEmpty() -> full("none") {
                JoabEmptyState(
                    Icons.Default.EventAvailable, "Nada para mostrar nesta semana",
                    "Filmes e séries da sua Minha Lista e do que você está assistindo aparecem aqui quando têm data de lançamento.",
                )
            }
            else -> days.forEach { d ->
                full("d$d") { DayHeader(d, ui.today) }
                val list = ui.index.getValue(d)
                items(list.size, key = { list[it].eventKey }) { i -> EventCard(list[i], ui.today, { open(list[i]) }, { hide(list[i]) }) }
            }
        }
        if (below != null) full("summary") { Box(Modifier.padding(top = 12.dp)) { below() } }
    }
}

@Composable
private fun DayStrip(start: Long, today: Long, index: Map<Long, List<CalEvent>>, onDay: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (d in start..start + 6) {
            val isToday = d == today
            val has = !index[d].isNullOrEmpty()
            Column(
                Modifier.weight(1f).heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (isToday) AccentFill else BackgroundCard2)
                    .semantics(mergeDescendants = true) { selected = isToday }
                    .clickable(role = Role.Button, onClickLabel = "Ir para o dia") { onDay(d) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(E.WEEKDAYS_SHORT[E.dow(d)], color = if (isToday) Color.White else TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = Inter)
                Text(E.civil(d)[2].toString(), color = if (isToday) Color.White else TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Inter)
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (!has) Color.Transparent else if (isToday) Color.White else Accent))
            }
        }
    }
}

@Composable
private fun DayHeader(day: Long, today: Long) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp).semantics { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${E.weekdayName(day)}, ${E.dayLabel(day)}", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, fontFamily = Inter)
        if (day == today) Badge("Hoje")
    }
}

@Composable
private fun Loading() {
    val sh = rememberShimmer()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatusLine("Buscando datas de lançamento…") { SpinningIcon(tint = TextTertiary, size = 14.dp) }
        repeat(2) { SkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), shimmer = sh) }
    }
}

// ── Cartão ──────────────────────────────────────────────────────────────────

@Composable
internal fun EventCard(e: CalEvent, today: Long, onOpen: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(BackgroundCard2)
            .clickable(role = Role.Button, onClickLabel = "Ver detalhes", onClick = onOpen),
    ) {
        AsyncImage(
            model = e.backdropUrl.ifBlank { e.posterUrl }, contentDescription = null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(CardScrim))
        Row(Modifier.align(Alignment.TopStart).padding(10.dp).padding(end = 52.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (e.popular) Badge("Popular", Gold)
            Badge(E.kindLabel(e.kind, e.region))
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(48.dp).clip(CircleShape)
                .clickable(role = Role.Button, onClick = onHide)
                .semantics { contentDescription = "Remover do calendário" },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.VisibilityOff, null, tint = TextPrimary, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Text(e.title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Inter, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val line = E.episodeLine(e)
            if (line.isNotBlank()) Text(line, color = TextSecondary, fontSize = 13.sp, fontFamily = Inter, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (e.day == today) "Hoje, ${E.dayLabel(e.day)}" else E.dayLabel(e.day), color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = Inter)
        }
    }
}

private val CardScrim = Brush.verticalGradient(
    colorStops = arrayOf(0f to Color.Black.copy(alpha = .35f), 0.35f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = .88f)),
)

// ── Mês ─────────────────────────────────────────────────────────────────────

@Composable
private fun MonthView(ui: CalendarUi, header: LazyGridScope.() -> Unit, below: (@Composable () -> Unit)?, onDay: (Long) -> Unit) {
    val pad = pagePadding()
    val grid = ui.window
    val month = E.civil(ui.anchor)[1]
    LazyVerticalGrid(
        GridCells.Fixed(7), modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pad, end = pad, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        header()
        items(7, key = { "wd$it" }) { i ->
            Text(E.WEEKDAYS_SHORT[i], color = TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = Inter,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
        }
        val days = grid.toList()
        items(days.size, key = { days[it] }) { i ->
            val d = days[i]
            MonthCell(d, E.civil(d)[1] == month, d == ui.today, ui.index[d].orEmpty(), onDay)
        }
        when {
            !ui.ready -> full("loading") { Loading() }
            !ui.hasTitles -> full("empty") {
                JoabEmptyState(
                    Icons.Default.CalendarMonth, "Seu calendário está vazio",
                    "Salve filmes e séries na Minha Lista ou comece a assistir. Também dá para usar Adicionar ao calendário no detalhe.",
                )
            }
        }
        if (below != null) full("summary") { Box(Modifier.padding(top = 16.dp)) { below() } }
    }
}

@Composable
private fun MonthCell(day: Long, inMonth: Boolean, today: Boolean, events: List<CalEvent>, onDay: (Long) -> Unit) {
    val has = events.isNotEmpty()
    Column(
        Modifier.fillMaxWidth().heightIn(min = 84.dp).clip(RoundedCornerShape(10.dp))
            .background(if (inMonth) BackgroundCard2 else Color.Transparent)
            .then(if (today) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
            .then(if (has) Modifier.clickable(role = Role.Button, onClickLabel = "Ver o dia") { onDay(day) } else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = E.dayLabel(day) + if (has) ", ${events.size} lançamento" + (if (events.size > 1) "s" else "") else ""
            }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            E.civil(day)[2].toString(), fontSize = 13.sp, fontWeight = if (today) FontWeight.ExtraBold else FontWeight.SemiBold, fontFamily = Inter,
            color = when { today -> Accent; inMonth -> TextPrimary; else -> TextTertiary.copy(alpha = .6f) },
        )
        if (has) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                events.take(3).forEach { e ->
                    AsyncImage(
                        model = e.posterUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.weight(1f, fill = false).widthIn(max = 18.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(3.dp)).background(Surface2),
                    )
                }
            }
            if (events.size > 3) Text("+${events.size - 3}", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = Inter)
        }
    }
}

// ── Resumo ──────────────────────────────────────────────────────────────────

@Composable
private fun UpcomingSummary(ui: CalendarUi, open: (CalEvent) -> Unit) {
    if (ui.upcoming.isEmpty()) return
    SummaryCard {
        Text("Próximos lançamentos", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = Inter,
            modifier = Modifier.padding(bottom = 8.dp))
        ui.upcoming.forEach { e ->
            Box(Modifier.clickable(role = Role.Button) { open(e) }) {
                Column { SummaryRow(e.title, if (e.day == ui.today) "Hoje" else E.dayLabel(e.day)) }
            }
        }
    }
}

// ── Folhas ──────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = BackgroundElevated,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Text(title, color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Inter,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() })
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            content = content,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipGroup(title: String, items: List<Pair<String, String>>, on: Set<String>, onToggle: (String) -> Unit) {
    SettingsSection(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (id, label) -> FilterChipPill(label, selected = id in on, onClick = { onToggle(id) }) }
    }
}

@Composable
private fun FiltersPanel(ui: CalendarUi, vm: CalendarViewModel) {
    val f = ui.state.filters
    ChipGroup("Fontes", listOf(SRC_LIST to "Minha Lista", SRC_WATCHING to "Assistindo", SRC_EXTRA to "Adicionados"), f.sources) { vm.toggleFilter("sources", it) }
    ChipGroup("Tipos", listOf(T_SERIES to "Séries", T_MOVIE to "Filmes"), f.types) { vm.toggleFilter("types", it) }
    ChipGroup(
        "Eventos",
        listOf(K_EPISODE to "Novo episódio", K_SEASON to "Nova temporada", K_PREMIERE to "Estreia da série", K_CINEMA to "Estreia nos cinemas", K_DIGITAL to "Lançamento digital"),
        f.kinds,
    ) { vm.toggleFilter("kinds", it) }
}

@Composable
private fun HiddenPanel(ui: CalendarUi, vm: CalendarViewModel) {
    if (ui.hidden.isEmpty()) {
        Text("Nenhum item oculto", color = TextTertiary, fontSize = 15.sp, fontFamily = Inter, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    JoabButton("Mostrar todos", onClick = vm::unhideAll, compact = true, modifier = Modifier.padding(bottom = 12.dp))
    ui.hidden.forEach { h ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AsyncImage(
                model = h.posterUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(Surface2),
            )
            Text(h.title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = Inter,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            JoabButton("Mostrar de novo", onClick = { vm.unhide(h.key) }, compact = true)
        }
    }
}

// ── Botão do detalhe ────────────────────────────────────────────────────────

/** Botão redondo do detalhe, Adicionar ao calendário ou No calendário. O aviso curto sai num Toast. */
@Composable
fun CalendarDetailButton(item: MovieItem, size: androidx.compose.ui.unit.Dp = 52.dp) {
    val vm: CalendarButtonViewModel = hiltViewModel(key = "cal_${item.type}_${item.tmdbId}")
    LaunchedEffect(item.tmdbId, item.type) { vm.bind(item) }
    val on by vm.on.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val isOn = on == true
    GlassCircleButton(
        icon = if (isOn) Icons.Default.EventAvailable else Icons.Default.CalendarMonth,
        onClick = {
            if (!busy && on != null) {
                busy = true
                scope.launch {
                    val now = runCatching { vm.toggle(item) }.getOrNull()
                    busy = false
                    if (now != null) Toast.makeText(ctx, if (now) "Adicionado ao calendário" else "Removido do calendário", Toast.LENGTH_SHORT).show()
                }
            }
        },
        size = size,
        iconTint = if (isOn) Accent else TextPrimary,
        contentDescription = if (busy) "Salvando…" else if (isOn) "No calendário" else "Adicionar ao calendário",
        busy = busy,
    )
}
