package com.joabtv.app.ui.tv

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.joabtv.app.data.calendar.CalEvent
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
import com.joabtv.app.ui.calendar.CalendarButtonViewModel
import com.joabtv.app.ui.calendar.CalendarUi
import com.joabtv.app.ui.calendar.CalendarViewModel
import com.joabtv.app.ui.calendar.toMovieItem
import com.joabtv.app.ui.common.SpinningIcon
import com.joabtv.app.ui.settings.CatalogToastHost
import com.joabtv.app.ui.settings.rememberCatalogToast
import com.joabtv.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Cartões por dia na Semana. Passou disso, o último vira "+N mais" e o painel do dia mostra tudo (igual ao webOS). */
private const val WEEK_CAP = 4
private const val HINT_WEEK = "Filmes e séries da sua Minha Lista e do que você está assistindo aparecem aqui quando têm data de lançamento."
private const val HINT_EMPTY = "Salve filmes e séries na Minha Lista ou comece a assistir. Também dá para usar Adicionar ao calendário no detalhe."

/**
 * Calendário de lançamentos da TV no desenho do webOS (screens/calendar.js). Semana em sete colunas e Mês em grade de dias,
 * tudo pelo controle. Segurar OK ou a tecla de opções abre Ver detalhes e Remover do calendário, e o OK logo depois desfaz.
 * Sem o sino, porque a TV não mostra aviso do sistema. Regras e motor são os do celular ([CalendarViewModel]).
 */
@Composable
fun TvCalendarScreen(onItemClick: (MovieItem) -> Unit, vm: CalendarViewModel = hiltViewModel()) {
    TvText { TvCalendarBody(onItemClick, vm) }
}

@Composable
private fun TvCalendarBody(onItemClick: (MovieItem) -> Unit, vm: CalendarViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Sair da tela cancela a fila de atualização.
    LaunchedEffect(Unit) { vm.refresh() }
    val toast = rememberCatalogToast()
    val list = rememberLazyListState()
    var options by remember { mutableStateOf<CalEvent?>(null) }
    var dayOpen by remember { mutableStateOf<Long?>(null) }
    var filtersOpen by remember { mutableStateOf(false) }
    var hiddenOpen by remember { mutableStateOf(false) }
    // Coluna da semana ou célula do mês de cada dia. O foco volta para lá quando o cartão focado some.
    val dayFocus = remember { mutableMapOf<Long, FocusRequester>() }
    fun dayReq(d: Long) = dayFocus.getOrPut(d) { FocusRequester() }
    val todayFocus = remember { FocusRequester() }
    var refocus by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var touched by remember { mutableStateOf(false) }

    val open: (CalEvent) -> Unit = { onItemClick(it.toMovieItem()) }
    fun hide(e: CalEvent) {
        vm.hide(e.key)
        refocus = e.day to e.key
        toast.show("Removido do calendário", 3600) { vm.unhide(e.key) }
    }
    // Espera o título sumir do índice e então devolve o foco ao dia (ou ao Hoje, se a coluna ficou vazia).
    LaunchedEffect(refocus, ui.index) {
        val (d, key) = refocus ?: return@LaunchedEffect
        if (ui.index[d].orEmpty().any { it.key == key }) return@LaunchedEffect
        delay(60)
        val target = if (ui.month || !ui.index[d].isNullOrEmpty()) dayReq(d) else todayFocus
        runCatching { target.requestFocus() }
        refocus = null
    }
    // Primeiro foco no primeiro dia de hoje em diante com lançamento (o pickCard do webOS). Uma vez só, e nunca depois de uma tecla.
    val inWindow = ui.window.any { !ui.index[it].isNullOrEmpty() }
    LaunchedEffect(ui.ready, inWindow) {
        if (touched || !ui.ready || !inWindow) return@LaunchedEffect
        val days = ui.window
        val target = if (ui.month) ui.today.takeIf { it in days } ?: days.first()
        else days.firstOrNull { it >= ui.today && !ui.index[it].isNullOrEmpty() } ?: days.first { !ui.index[it].isNullOrEmpty() }
        delay(150)
        if (!touched) runCatching { dayReq(target).requestFocus() }
        touched = true
    }

    Box(
        Modifier.fillMaxSize().background(Background)
            // O OK desfaz enquanto o aviso estiver à mostra. Qualquer outra tecla solta o Desfazer e segue.
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                touched = true
                val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                if (ok && toast.armed && ev.nativeKeyEvent.repeatCount == 0) return@onPreviewKeyEvent toast.undoNow()
                toast.armed = false
                false
            },
    ) {
        TvScrollArea(inset = 2.r) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 5.r)) {
                item(key = "head") {
                    Column(Modifier.padding(start = tvPad, end = tvPad, top = 2.6.r, bottom = 1.4.r).tvScrollTop { list.animateScrollToItem(0) }) {
                        TvEyebrow("Lançamentos")
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(1.4.r)) {
                            Text("Calendário", color = TextPrimary, fontSize = 2.6.rs, fontWeight = FontWeight.ExtraBold)
                            Text(ui.period, color = TextSecondary, fontSize = 1.3.rs, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 0.35.r))
                        }
                        Controls(ui, vm, todayFocus, { filtersOpen = true }, { hiddenOpen = true })
                        when {
                            ui.refreshing && ui.index.isNotEmpty() -> StatusLine("Atualizando datas…") { SpinningIcon(tint = TextTertiary, size = 1.1.r) }
                            ui.offline -> StatusLine("Sem conexão. Mostrando as datas guardadas.") {
                                Icon(Icons.Default.CloudOff, null, tint = TextTertiary, modifier = Modifier.size(1.1.r))
                            }
                        }
                    }
                }
                item(key = "body") {
                    when {
                        !ui.ready || (ui.refreshing && ui.index.isEmpty() && ui.hasTitles) -> TvSpinner("Buscando datas de lançamento…")
                        !ui.hasTitles -> Empty(Icons.Default.CalendarMonth, "Seu calendário está vazio", HINT_EMPTY)
                        !inWindow -> Empty(Icons.Default.EventAvailable, if (ui.month) "Nada para mostrar neste mês" else "Nada para mostrar nesta semana", HINT_WEEK)
                        ui.month -> MonthView(ui, ::dayReq) { d -> if (!ui.index[d].isNullOrEmpty()) dayOpen = d }
                        else -> WeekView(ui, ::dayReq, open, { options = it }, { dayOpen = it })
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.r)) { TvScaled { CatalogToastHost(toast) } }
    }

    dayOpen?.let { d ->
        val events = ui.index[d].orEmpty()
        LaunchedEffect(events.isEmpty()) { if (events.isEmpty()) dayOpen = null }
        DayPanel(d, events, onOpen = { dayOpen = null; open(it) }, onOptions = { options = it }, onDismiss = { dayOpen = null })
    }
    options?.let { e ->
        OptionsPanel(
            e,
            onDetails = { options = null; dayOpen = null; open(e) },
            // O aviso com Desfazer fica na tela de baixo, então o painel do dia fecha junto.
            onRemove = { options = null; dayOpen = null; hide(e) },
            onDismiss = { options = null },
        )
    }
    if (filtersOpen) FiltersPanel(ui, vm) { filtersOpen = false }
    if (hiddenOpen) HiddenPanel(ui, vm) { hiddenOpen = false }
}

// ── Cabeçalho ───────────────────────────────────────────────────────────────

@Composable
private fun Controls(ui: CalendarUi, vm: CalendarViewModel, todayFocus: FocusRequester, onFilters: () -> Unit, onHidden: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 1.4.r).tvRow(),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.75.r),
    ) {
        TvChip("Semana", !ui.month, { vm.setView(false) })
        TvChip("Mês", ui.month, { vm.setView(true) })
        Spacer(Modifier.width(1.r))
        TvChip(if (ui.month) "Mês anterior" else "Semana anterior", false, { vm.step(-1) }, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft)
        TvChip("Hoje", false, vm::goToday, Modifier.focusRequester(todayFocus), icon = Icons.Default.EventAvailable)
        TvChip(if (ui.month) "Próximo mês" else "Próxima semana", false, { vm.step(1) }, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight)
        Spacer(Modifier.weight(1f))
        TvChip("O que mostrar", false, onFilters, icon = Icons.Default.Tune)
        TvChip("Itens ocultos (${ui.hidden.size})", false, onHidden, icon = Icons.Default.VisibilityOff)
    }
}

@Composable
private fun StatusLine(text: String, icon: @Composable () -> Unit) {
    Row(Modifier.padding(top = 1.r), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.6.r)) {
        icon()
        Text(text, color = TextTertiary, fontSize = 1.rs)
    }
}

@Composable
private fun Empty(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(top = 4.r, start = tvPad, end = tvPad), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = TextTertiary, modifier = Modifier.size(3.6.r))
        Text(title, color = TextSecondary, fontSize = 1.5.rs, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 1.r))
        Text(hint, color = TextTertiary, fontSize = 1.1.rs, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 0.6.r).widthIn(max = 42.r))
    }
}

/** Tecla Info ou Menu do controle abre as opções do cartão focado (a tecla de opções do contrato). */
private fun Modifier.optionsKey(onOptions: () -> Unit): Modifier = onPreviewKeyEvent { ev ->
    val kc = ev.nativeKeyEvent.keyCode
    if (kc != android.view.KeyEvent.KEYCODE_INFO && kc != android.view.KeyEvent.KEYCODE_MENU) return@onPreviewKeyEvent false
    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) onOptions()
    true
}

// ── Semana ──────────────────────────────────────────────────────────────────

@Composable
private fun WeekView(ui: CalendarUi, dayReq: (Long) -> FocusRequester, open: (CalEvent) -> Unit, onOptions: (CalEvent) -> Unit, onDay: (Long) -> Unit) {
    val start = E.weekStart(ui.anchor)
    Row(Modifier.fillMaxWidth().padding(horizontal = tvPad).tvRow(), horizontalArrangement = Arrangement.spacedBy(1.r)) {
        for (d in start..start + 6) {
            val events = ui.index[d].orEmpty()
            Column(Modifier.weight(1f).focusRequester(dayReq(d)).focusGroup(), verticalArrangement = Arrangement.spacedBy(1.2.r)) {
                DayHead(d, d == ui.today)
                val many = events.size > WEEK_CAP
                val count = if (many) WEEK_CAP - 1 else events.size
                events.take(count).forEach { e ->
                    key(e.eventKey) {
                        TvWideCard(
                            image = e.backdropUrl.ifBlank { e.posterUrl }, title = e.title, onClick = { open(e) },
                            modifier = Modifier.fillMaxWidth().optionsKey { onOptions(e) },
                            subtitle = E.episodeLine(e).ifBlank { null },
                            badges = listOfNotNull(TvBadge(E.kindLabel(e.kind, e.region)), if (e.popular) TvBadge("Popular", PopularBadge) else null),
                            width = Dp.Unspecified,
                            onLongClick = { onOptions(e) },
                        )
                    }
                }
                if (many) TvButton("+${events.size - count} mais", { onDay(d) }, Modifier.fillMaxWidth())
                if (events.isEmpty()) Text("Sem lançamentos", color = TextTertiary.copy(alpha = .7f), fontSize = 0.9.rs, modifier = Modifier.padding(top = 0.4.r))
            }
        }
    }
}

private val PopularBadge = Color(0xFF8A6400)

@Composable
private fun DayHead(day: Long, today: Boolean) {
    val shape = RoundedCornerShape(0.8.r)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(if (today) AccentFill else Color(0x0DFFFFFF)).padding(horizontal = 0.9.r, vertical = 0.6.r),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(0.7.r),
    ) {
        Text(E.WEEKDAYS_SHORT[E.dow(day)], color = if (today) Color.White else TextTertiary, fontSize = 0.95.rs, fontWeight = FontWeight.Bold)
        Text(E.civil(day)[2].toString(), color = if (today) Color.White else TextPrimary, fontSize = 1.5.rs, fontWeight = FontWeight.ExtraBold)
        if (today) Text("Hoje", color = Color.White, fontSize = 0.9.rs, fontWeight = FontWeight.SemiBold)
    }
}

// ── Mês ─────────────────────────────────────────────────────────────────────

@Composable
private fun MonthView(ui: CalendarUi, dayReq: (Long) -> FocusRequester, onDay: (Long) -> Unit) {
    val month = E.civil(ui.anchor)[1]
    Column(Modifier.fillMaxWidth().padding(horizontal = tvPad), verticalArrangement = Arrangement.spacedBy(0.6.r)) {
        Row(horizontalArrangement = Arrangement.spacedBy(0.6.r)) {
            E.WEEKDAYS_SHORT.forEach { Text(it, color = TextTertiary, fontSize = 0.9.rs, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f)) }
        }
        ui.window.chunked(7).forEach { week ->
            // Cada semana entra inteira na tela quando um dia dela ganha foco.
            Row(Modifier.tvRow(), horizontalArrangement = Arrangement.spacedBy(0.6.r)) {
                week.forEach { d ->
                    MonthCell(d, E.civil(d)[1] == month, d == ui.today, ui.index[d].orEmpty(), Modifier.weight(1f).focusRequester(dayReq(d))) { onDay(d) }
                }
            }
        }
        Text("OK num dia mostra os lançamentos dele", color = TextTertiary, fontSize = 0.85.rs, modifier = Modifier.padding(top = 0.6.r))
    }
}

/** Todo dia recebe foco, para as setas andarem na grade sem pular linha. OK só abre dia com lançamento. */
@Composable
private fun MonthCell(day: Long, inMonth: Boolean, today: Boolean, events: List<CalEvent>, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val s = tvFocusScaleState(focused, 1.05f)
    val shape = RoundedCornerShape(0.8.r)
    Column(
        modifier.height(7.2.r).tvFocusLayer(s).clip(shape)
            .background(if (inMonth) BackgroundCard2 else Color.Transparent)
            .then(
                when {
                    focused -> Modifier.border(0.22.r, Color.White, shape)
                    today -> Modifier.border(0.14.r, Accent, shape)
                    else -> Modifier
                }
            )
            .onFocusChanged { focused = it.isFocused }
            .tvClick(onClick)
            .padding(0.6.r),
        verticalArrangement = Arrangement.spacedBy(0.4.r),
    ) {
        Text(
            E.civil(day)[2].toString(), fontSize = 1.05.rs, fontWeight = if (today) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = when { today -> Accent; inMonth -> TextPrimary; else -> TextTertiary.copy(alpha = .6f) },
        )
        if (events.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(0.3.r), verticalAlignment = Alignment.CenterVertically) {
            events.take(3).forEach { e ->
                AsyncImage(
                    e.posterUrl, null, Modifier.width(2.4.r).aspectRatio(2f / 3f).clip(RoundedCornerShape(0.3.r)).background(Surface2),
                    contentScale = ContentScale.Crop,
                )
            }
            if (events.size > 3) Text("+${events.size - 3}", color = TextSecondary, fontSize = 0.9.rs, fontWeight = FontWeight.Bold)
        }
    }
}

// ── Painéis ─────────────────────────────────────────────────────────────────

@Composable
private fun rememberFirstFocus(): FocusRequester {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { first.requestFocus() } }
    return first
}

@Composable
private fun OptionsPanel(e: CalEvent, onDetails: () -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val first = rememberFirstFocus()
    TvSourcePanel(e.title, listOf(E.kindLabel(e.kind, e.region), E.dayLabel(e.day)).joinToString(" · "), onDismiss) {
        TvButton("Ver detalhes", onDetails, Modifier.fillMaxWidth().focusRequester(first), icon = Icons.Default.Info)
        TvButton("Remover do calendário", onRemove, Modifier.fillMaxWidth(), icon = Icons.Default.VisibilityOff)
        TvButton("Fechar", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DayPanel(day: Long, events: List<CalEvent>, onOpen: (CalEvent) -> Unit, onOptions: (CalEvent) -> Unit, onDismiss: () -> Unit) {
    val first = rememberFirstFocus()
    TvSourcePanel("${E.weekdayName(day)}, ${E.dayLabel(day)}", if (events.size == 1) "1 lançamento" else "${events.size} lançamentos", onDismiss) {
        events.forEachIndexed { i, e ->
            key(e.eventKey) { DayRow(e, if (i == 0) Modifier.focusRequester(first) else Modifier, { onOpen(e) }, { onOptions(e) }) }
        }
        Text("Segure OK para opções", color = TextTertiary, fontSize = 0.9.rs)
        TvButton("Fechar", onDismiss, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DayRow(e: CalEvent, modifier: Modifier, onClick: () -> Unit, onOptions: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(0.8.r)
    Row(
        modifier.fillMaxWidth().clip(shape).background(if (focused) Surface2 else Color.Transparent)
            .then(if (focused) Modifier.border(0.2.r, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .optionsKey(onOptions)
            .tvClick(onClick, onOptions)
            .padding(0.6.r),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.r),
    ) {
        AsyncImage(e.posterUrl, null, Modifier.width(3.4.r).aspectRatio(2f / 3f).clip(RoundedCornerShape(0.4.r)).background(Surface2), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f)) {
            Text(e.title, color = TextPrimary, fontSize = 1.15.rs, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOf(E.kindLabel(e.kind, e.region), E.episodeLine(e)).filter { it.isNotBlank() }.joinToString(" · ")
            Text(sub, color = TextTertiary, fontSize = 0.95.rs, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FiltersPanel(ui: CalendarUi, vm: CalendarViewModel, onDismiss: () -> Unit) {
    val first = rememberFirstFocus()
    val f = ui.state.filters
    @Composable
    fun group(title: String, name: String, items: List<Pair<String, String>>, on: Set<String>, firstFocus: Boolean = false) {
        TvEyebrow(title, Modifier.padding(top = 0.6.r))
        items.forEachIndexed { i, (id, label) ->
            val sel = id in on
            TvButton(
                label, { vm.toggleFilter(name, id) },
                Modifier.fillMaxWidth().then(if (firstFocus && i == 0) Modifier.focusRequester(first) else Modifier),
                icon = if (sel) Icons.Default.Check else null, on = sel,
            )
        }
    }
    TvSourcePanel("O que mostrar", "", onDismiss) {
        group("Fontes", "sources", listOf(SRC_LIST to "Minha Lista", SRC_WATCHING to "Assistindo", SRC_EXTRA to "Adicionados"), f.sources, firstFocus = true)
        group("Tipos", "types", listOf(T_SERIES to "Séries", T_MOVIE to "Filmes"), f.types)
        group(
            "Eventos", "kinds",
            listOf(K_EPISODE to "Novo episódio", K_SEASON to "Nova temporada", K_PREMIERE to "Estreia da série", K_CINEMA to "Estreia nos cinemas", K_DIGITAL to "Lançamento digital"),
            f.kinds,
        )
        TvButton("Fechar", onDismiss, Modifier.fillMaxWidth().padding(top = 0.6.r))
    }
}

@Composable
private fun HiddenPanel(ui: CalendarUi, vm: CalendarViewModel, onDismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val empty = ui.hidden.isEmpty()
    LaunchedEffect(Unit) { delay(100); runCatching { (if (empty) close else first).requestFocus() } }
    // A linha focada some ao mostrar de novo. O foco vai para Fechar em vez de cair no vazio.
    fun after() { scope.launch { delay(150); runCatching { close.requestFocus() } } }
    TvSourcePanel("Itens ocultos", "", onDismiss) {
        if (empty) Text("Nenhum item oculto", color = TextTertiary, fontSize = 1.1.rs, modifier = Modifier.padding(vertical = 1.r))
        if (ui.hidden.size > 1) TvButton("Mostrar todos", { vm.unhideAll(); after() }, Modifier.fillMaxWidth().focusRequester(first), icon = Icons.Default.Visibility)
        ui.hidden.forEachIndexed { i, h ->
            key(h.key) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.r)) {
                    AsyncImage(h.posterUrl, null, Modifier.width(3.r).aspectRatio(2f / 3f).clip(RoundedCornerShape(0.4.r)).background(Surface2), contentScale = ContentScale.Crop)
                    Text(h.title, color = TextPrimary, fontSize = 1.05.rs, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    TvButton(
                        "Mostrar de novo", { vm.unhide(h.key); after() },
                        if (i == 0 && ui.hidden.size == 1) Modifier.focusRequester(first) else Modifier,
                    )
                }
            }
        }
        TvButton("Fechar", onDismiss, Modifier.fillMaxWidth().focusRequester(close))
    }
}

// ── Botão do detalhe ────────────────────────────────────────────────────────

/**
 * Adicionar ao calendário ou No calendário, na fileira de ações do detalhe da TV. Mesma regra e mesmo ViewModel do celular.
 * O clique marca a escolha na hora, gira o ícone com Salvando… e trava outro clique até terminar.
 */
@Composable
fun TvCalendarButton(item: MovieItem) {
    val vm: CalendarButtonViewModel = hiltViewModel(key = "cal_${item.type}_${item.tmdbId}")
    LaunchedEffect(item.tmdbId, item.type) { vm.bind(item) }
    val on by vm.on.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var wanted by remember { mutableStateOf(false) }
    val shown = if (busy) wanted else on == true
    TvButton(
        if (busy) "Salvando…" else if (shown) "No calendário" else "Adicionar ao calendário",
        {
            val cur = on
            if (!busy && cur != null) {
                wanted = !cur
                busy = true
                scope.launch {
                    val now = runCatching { vm.toggle(item) }.getOrNull()
                    busy = false
                    if (now != null) Toast.makeText(ctx, if (now) "Adicionado ao calendário" else "Removido do calendário", Toast.LENGTH_SHORT).show()
                }
            }
        },
        icon = if (shown) Icons.Default.EventAvailable else Icons.Default.CalendarMonth,
        on = shown, busy = busy,
    )
}
