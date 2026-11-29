package com.joabtv.app.ui.live

import android.view.KeyEvent as AndroidKey
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joabtv.app.data.live.LiveChannel
import com.joabtv.app.data.live.LiveProgram
import com.joabtv.app.ui.common.LocalIsTv
import com.joabtv.app.ui.theme.AccentSoft
import com.joabtv.app.ui.theme.BackgroundCard2
import com.joabtv.app.ui.theme.Gold
import com.joabtv.app.ui.theme.LiveRed
import com.joabtv.app.ui.theme.Surface2
import com.joabtv.app.ui.theme.TextPrimary
import com.joabtv.app.ui.theme.TextSecondary
import com.joabtv.app.ui.theme.TextTertiary
import com.joabtv.app.ui.tv.r
import com.joabtv.app.ui.tv.rs
import com.joabtv.app.ui.tv.tvClick

private const val HOUR = 3_600_000L
private const val HALF = 1_800_000L

private fun floorHalf(ms: Long): Long = ms / HALF * HALF

/** O programa do canal que contém o horário pedido, ou o mais perto dele, dentro da janela. */
private fun pickProgram(list: List<LiveProgram>, time: Long, from: Long, to: Long): LiveProgram? {
    val inside = list.filter { it.stop > from && it.start < to }
    return inside.firstOrNull { time >= it.start && time < it.stop }
        ?: inside.minByOrNull { minOf(kotlin.math.abs(it.start - time), kotlin.math.abs(it.stop - time)) }
}

/** Onde o foco deve cair depois que a janela de horas anda. */
private class GridFocusTarget(val channelId: String, val time: Long)

/** O programa que está com o foco, para as setas laterais saberem se chegaram à ponta da janela. */
private class FocusedBlock(val key: String, val channelId: String, val start: Long, val end: Long)

/**
 * Guia de TV em grade. Canais nas linhas, horas nas colunas, uma janela que anda de hora em hora quando a seta lateral passa da ponta.
 * Os programas vêm do guia do addon (nativo, descrição ou meta), da lista XMLTV ou da conta Xtream. Canal sem programação ganha uma faixa
 * única que ainda toca o canal com OK. Segurar OK favorita o canal. Na TV as medidas seguem o rem do webOS, no celular são dp.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LiveGuideGrid(
    channels: List<LiveChannel>,
    epg: Map<String, List<LiveProgram>>,
    favorites: Set<String>,
    numbers: Map<String, Int>,
    sourceNames: Map<String, String>,
    currentId: String,
    now: Long,
    onTune: (String) -> Unit,
    onFavorite: (String) -> Unit,
    onGuide: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tv = LocalIsTv.current
    val windowMs = if (tv) 3 * HOUR else 2 * HOUR
    val channelWidth = if (tv) 24.r else 124.dp
    val rowHeight = if (tv) 6.4.r else 60.dp
    val gap = if (tv) .45.r else 4.dp
    val inner = if (tv) 1.r else 8.dp
    val corner = if (tv) .9.r else 10.dp
    val titleSize = if (tv) 1.15.rs else 13.sp
    val smallSize = if (tv) .95.rs else 11.sp
    val shape = RoundedCornerShape(corner)

    var start by remember { mutableLongStateOf(floorHalf(now) - HALF) }
    val lo = floorHalf(now) - 3 * HOUR
    val hi = now + 24 * HOUR - windowMs
    val shown = remember { mutableStateOf<Pair<LiveChannel, LiveProgram?>?>(null) }
    var focusedBlock by remember { mutableStateOf<FocusedBlock?>(null) }
    var pending by remember { mutableStateOf<GridFocusTarget?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    val listState = rememberLazyListState()
    val end = start + windowMs

    // Na primeira vez o foco vai para o programa de agora do canal no ar, ou do primeiro canal.
    LaunchedEffect(Unit) {
        val index = channels.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        listState.scrollToItem(index)
        withFrameNanos { }
        withFrameNanos { }
        val c = channels.getOrNull(index) ?: return@LaunchedEffect
        val p = epg[c.id].orEmpty().firstOrNull { it.isNow(now) }
        runCatching { requesters[if (p != null) "${c.id}|${p.start}" else "${c.id}|0"]?.requestFocus() }
    }
    // Depois que a janela anda, o foco segue o programa vizinho do mesmo canal.
    LaunchedEffect(pending, start) {
        val target = pending ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        val p = pickProgram(epg[target.channelId].orEmpty(), target.time, start, start + windowMs)
        runCatching { requesters[if (p != null) "${target.channelId}|${p.start}" else "${target.channelId}|0"]?.requestFocus() }
        pending = null
    }

    Column(modifier.fillMaxSize()) {
        // O detalhe lê o foco num composable à parte, então trocar de programa não refaz as linhas da grade.
        GuideDetail(shown, now, sourceNames, tv)
        // Régua de horas.
        Row(Modifier.fillMaxWidth().height(if (tv) 2.6.r else 24.dp)) {
            Spacer(Modifier.width(channelWidth + gap))
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val w = maxWidth
                var t = start
                while (t < end) {
                    val hour = t % HOUR == 0L
                    Text(hhmm(t), color = if (hour) TextSecondary else TextTertiary, fontSize = if (tv) 1.rs else 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.offset(x = w * ((t - start).toFloat() / windowMs)).padding(start = if (tv) .5.r else 3.dp))
                    t += HALF
                }
                if (now in start until end) Box(Modifier.offset(x = w * ((now - start).toFloat() / windowMs)).width(if (tv) .15.r else 2.dp).fillMaxHeight().background(LiveRed))
            }
        }
        LazyColumn(
            state = listState, modifier = Modifier.fillMaxWidth().weight(1f).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val fb = focusedBlock ?: return@onPreviewKeyEvent false
                val k = e.nativeKeyEvent.keyCode
                when {
                    k == AndroidKey.KEYCODE_DPAD_RIGHT && fb.end >= end - 1000 && start < hi -> {
                        start = minOf(hi, start + HOUR)
                        pending = GridFocusTarget(fb.channelId, maxOf(fb.end, start + windowMs - HOUR) + 1000)
                        true
                    }
                    k == AndroidKey.KEYCODE_DPAD_LEFT && fb.start <= start + 1000 && start > lo -> {
                        start = maxOf(lo, start - HOUR)
                        pending = GridFocusTarget(fb.channelId, minOf(fb.start, start + HOUR) - 1000)
                        true
                    }
                    else -> false
                }
            },
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            if (channels.isEmpty()) item { Text("Nenhum canal neste filtro.", color = TextSecondary, fontSize = titleSize, modifier = Modifier.padding(16.dp)) }
            items(channels, key = { it.id }) { c ->
                LaunchedEffect(c.id, now / 300_000L) { onGuide(c.id) }
                val playing = c.id == currentId
                val favorite = c.id in favorites
                val programs = epg[c.id].orEmpty().filter { it.stop > start && it.start < end }
                Row(Modifier.fillMaxWidth().height(rowHeight)) {
                    // Célula do canal.
                    var cellFocused by remember(c.id) { mutableStateOf(false) }
                    val cellKey = "${c.id}|cell"
                    Row(
                        Modifier.width(channelWidth).fillMaxHeight().clip(shape).background(if (playing) AccentSoft else BackgroundCard2)
                            .then(if (cellFocused) Modifier.border(if (tv) .2.r else 2.dp, androidx.compose.ui.graphics.Color.White, shape) else Modifier)
                            .focusRequester(requesters.getOrPut(cellKey) { FocusRequester() })
                            .onFocusChanged { cellFocused = it.isFocused; if (it.isFocused) shown.value = c to null }
                            .then(if (tv) Modifier.tvClick({ onTune(c.id) }, { onFavorite(c.id) }) else Modifier.combinedClickable(onClick = { onTune(c.id) }, onLongClick = { onFavorite(c.id) }))
                            .padding(horizontal = if (tv) .9.r else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${numbers[c.id] ?: ""}", color = TextSecondary, fontSize = smallSize, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(if (tv) 2.6.r else 22.dp))
                        LiveLogo(c, Modifier.size(if (tv) 4.r else 34.dp), corner = if (tv) .7.r else 8.dp, fontSize = if (tv) 1.35.rs else 12.sp, pad = if (tv) .4.r else 3.dp)
                        Column(Modifier.weight(1f).padding(start = if (tv) .9.r else 6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(c.name, color = TextPrimary, fontSize = if (tv) 1.2.rs else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (favorite) Icon(Icons.Default.Star, "Favorito", tint = Gold, modifier = Modifier.padding(start = if (tv) .4.r else 2.dp).size(if (tv) 1.2.r else 12.dp))
                            }
                            Text(if (playing) "No ar" else sourceNames[c.sourceId].orEmpty(), color = if (playing) com.joabtv.app.ui.theme.Accent else TextTertiary, fontSize = if (tv) .95.rs else 10.sp,
                                fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(Modifier.width(gap))
                    // Programas do canal, cada um com a largura do tempo que dura dentro da janela.
                    BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                        val w = maxWidth
                        if (programs.isEmpty()) {
                            val key = "${c.id}|0"
                            GridBlock(
                                Modifier.width(w).fillMaxHeight(), shape, tv, live = false, empty = true,
                                title = c.subtitle.ifBlank { "Programação não informada" }, time = "", titleSize = titleSize, smallSize = smallSize, inner = inner,
                                requester = requesters.getOrPut(key) { FocusRequester() },
                                onFocus = { shown.value = c to null; focusedBlock = FocusedBlock(key, c.id, start, end) },
                                onBlur = { if (focusedBlock?.key == key) focusedBlock = null },
                                onTune = { onTune(c.id) }, onFavorite = { onFavorite(c.id) },
                            )
                        }
                        programs.forEach { p ->
                            val from = maxOf(p.start, start)
                            val to = minOf(p.stop, end)
                            val key = "${c.id}|${p.start}"
                            GridBlock(
                                Modifier.offset(x = w * ((from - start).toFloat() / windowMs)).width(w * ((to - from).toFloat() / windowMs)).fillMaxHeight(),
                                shape, tv, live = p.isNow(now), empty = false,
                                title = p.title.ifBlank { "Programa sem título" },
                                // Bloco estreito (celular) não cabe "22:00 a 22:30", então mostra só a hora do começo.
                                time = if (p.approx) "" else if (w * ((to - from).toFloat() / windowMs) >= (if (tv) 12.r else 104.dp)) "${hhmm(p.start)} a ${hhmm(p.stop)}" else hhmm(p.start),
                                titleSize = titleSize, smallSize = smallSize, inner = inner,
                                requester = requesters.getOrPut(key) { FocusRequester() },
                                onFocus = { shown.value = c to p; focusedBlock = FocusedBlock(key, c.id, p.start, p.stop) },
                                onBlur = { if (focusedBlock?.key == key) focusedBlock = null },
                                onTune = { onTune(c.id) }, onFavorite = { onFavorite(c.id) },
                            )
                        }
                        if (now in start until end) Box(Modifier.offset(x = w * ((now - start).toFloat() / windowMs)).width(if (tv) .12.r else 1.5.dp).fillMaxHeight().background(LiveRed.copy(alpha = .45f)))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = if (tv) .9.r else 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${hhmm(start)} às ${hhmm(end)}", color = TextTertiary, fontSize = if (tv) 1.rs else 11.sp, maxLines = 1)
            Spacer(Modifier.weight(1f))
            // No celular não há setas, então dois botões andam a janela de hora em hora.
            if (!tv) {
                com.joabtv.app.ui.common.FilterChipPill("Hora anterior", false, { start = maxOf(lo, start - HOUR) }, icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft)
                Spacer(Modifier.width(6.dp))
                com.joabtv.app.ui.common.FilterChipPill("Próxima hora", false, { start = minOf(maxOf(lo, hi), start + HOUR) }, icon = Icons.AutoMirrored.Filled.KeyboardArrowRight)
            }
            if (tv) Text("Setas andam pela grade. OK assiste o canal. Segurar OK favorita.", color = TextTertiary, fontSize = 1.rs, maxLines = 1)
        }
    }
}

/** Um programa na grade. Com foco ganha o contorno branco, e o programa no ar tem o fundo azul suave. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridBlock(
    modifier: Modifier,
    shape: RoundedCornerShape,
    tv: Boolean,
    live: Boolean,
    empty: Boolean,
    title: String,
    time: String,
    titleSize: androidx.compose.ui.unit.TextUnit,
    smallSize: androidx.compose.ui.unit.TextUnit,
    inner: androidx.compose.ui.unit.Dp,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onBlur: () -> Unit,
    onTune: () -> Unit,
    onFavorite: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Uma folga à esquerda separa os blocos vizinhos sem desenhar linha.
    Box(modifier.padding(start = if (tv) .2.r else 2.dp)) {
        Column(
            Modifier.fillMaxSize().clip(shape)
                .background(if (live) AccentSoft else if (empty) androidx.compose.ui.graphics.Color.White.copy(alpha = .05f) else BackgroundCard2)
                .then(if (focused) Modifier.border(if (tv) .2.r else 2.dp, androidx.compose.ui.graphics.Color.White, shape) else Modifier)
                .focusRequester(requester)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() else onBlur() }
                .then(if (tv) Modifier.tvClick(onTune, onFavorite) else Modifier.combinedClickable(onClick = onTune, onLongClick = onFavorite))
                .padding(horizontal = inner),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(title, color = if (empty) TextTertiary else TextPrimary, fontSize = titleSize, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (time.isNotBlank()) Text(time, color = TextSecondary, fontSize = smallSize, maxLines = 1, modifier = Modifier.padding(top = if (tv) .3.r else 1.dp))
        }
    }
}

/** Detalhe do programa em foco, no alto da grade. Título, canal, hora, quanto falta e a descrição. */
@Composable
private fun GuideDetail(shown: State<Pair<LiveChannel, LiveProgram?>?>, now: Long, sourceNames: Map<String, String>, tv: Boolean) {
    Column(Modifier.fillMaxWidth().heightIn(min = if (tv) 9.r else 64.dp).padding(horizontal = if (tv) .4.r else 4.dp, vertical = if (tv) .4.r else 4.dp)) {
        val (c, p) = shown.value ?: (null to null)
        if (c != null) {
            Text(p?.title ?: c.name, color = TextPrimary, fontSize = if (tv) 2.2.rs else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = buildList {
                if (p != null) add(c.name) else sourceNames[c.sourceId]?.takeIf { it.isNotBlank() }?.let { add(it) }
                if (p != null && !p.approx) add("${hhmm(p.start)} até ${hhmm(p.stop)}")
                if (p != null && p.isNow(now)) add("No ar agora") else if (p != null && p.start > now) add("Em ${maxOf(1L, (p.start - now) / 60_000)} min")
            }
            Text(meta.joinToString(" · "), color = TextSecondary, fontSize = if (tv) 1.15.rs else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (tv) .35.r else 2.dp))
            Text(
                p?.desc?.takeIf { it.isNotBlank() } ?: if (p != null) "Sem descrição da fonte." else c.subtitle.ifBlank { "Programação não informada" },
                color = TextTertiary, fontSize = if (tv) 1.1.rs else 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = if (tv) .45.r else 2.dp),
            )
        }
    }
}
