package com.joabtv.app.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.joabtv.app.data.live.LiveChannel
import com.joabtv.app.data.live.LiveProgram
import com.joabtv.app.ui.movies.PlayerChipItem
import com.joabtv.app.ui.movies.TvPlayerActionChip
import com.joabtv.app.ui.theme.Accent
import com.joabtv.app.ui.theme.LiveRed
import com.joabtv.app.ui.theme.TextSecondary
import com.joabtv.app.ui.theme.TextTertiary
import com.joabtv.app.ui.tv.r
import com.joabtv.app.ui.tv.rs

/**
 * Controles do player ao vivo na TV, no desenho do player do webOS. Relógio no canto, o canal com logo grande (ou as iniciais), número e
 * a faixa AO VIVO, o que passa agora com a barra e o que vem depois, e os controles soltos embaixo (só ícones, o nome aparece no que tem
 * o foco). O foco dos controles é do player, que decide o índice pelas setas, como no player de filmes.
 */
@Composable
internal fun LiveTvPlayerControls(
    channel: LiveChannel?,
    number: Int,
    source: String,
    current: LiveProgram?,
    next: LiveProgram?,
    nowMs: Long,
    hint: String,
    actions: List<PlayerChipItem>,
    focusedIndex: Int,
    chipsActive: Boolean,
) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color.Black.copy(alpha = .55f), .2f to Color.Transparent,
        .5f to Color.Transparent, 1f to Color.Black.copy(alpha = .94f),
    ))) {
        Text(hhmm(nowMs), color = Color.White, fontSize = 1.75.rs, lineHeight = 1.95.rs, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.2.r, end = 3.5.r))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 4.r, vertical = 2.4.r)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (channel != null) LiveLogo(channel, Modifier.size(7.6.r), corner = 1.1.r, fontSize = 2.6.rs, pad = .5.r)
                Spacer(Modifier.width(1.8.r))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        if (number > 0) Text("$number", color = TextSecondary, fontSize = 1.7.rs, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(end = 1.1.r), maxLines = 1)
                        Text(channel?.name ?: "Canal", color = Color.White, fontSize = 3.rs, lineHeight = 3.4.rs, letterSpacing = (-.09).rs,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.padding(top = .85.r), verticalAlignment = Alignment.CenterVertically) {
                        Text("AO VIVO", color = Color.White, fontSize = 1.rs, fontWeight = FontWeight.ExtraBold, letterSpacing = .06.rs, maxLines = 1,
                            // Vermelho mais escuro que o do resto do app, para o texto branco passar de 4,5 de contraste.
                            modifier = Modifier.clip(RoundedCornerShape(1.1.r)).background(Color(0xFFC8323A)).padding(horizontal = .9.r, vertical = .3.r))
                        if (source.isNotBlank()) Text(source, color = TextSecondary, fontSize = 1.15.rs, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = .9.r))
                    }
                }
            }
            Column(Modifier.fillMaxWidth(.64f).padding(top = 1.5.r)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(current?.title ?: "Sem guia para este canal", color = Color.White, fontSize = 1.75.rs, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    // Programa de horário chute (o addon só mandou o título) fica sem hora e sem barra.
                    if (current != null && !current.approx) Text("${hhmm(current.start)} até ${hhmm(current.stop)}", color = TextSecondary,
                        fontSize = 1.2.rs, maxLines = 1, modifier = Modifier.padding(start = 1.3.r))
                }
                Box(Modifier.padding(vertical = .85.r).fillMaxWidth().height(.32.r).background(Color.White.copy(alpha = .24f), CircleShape)) {
                    if (current != null && !current.approx) Box(Modifier.fillMaxWidth(current.progress(nowMs)).height(.32.r).background(Accent, CircleShape))
                }
                if (next != null) Text("A seguir " + (if (next.approx) "" else hhmm(next.start) + " ") + next.title, color = TextSecondary,
                    fontSize = 1.15.rs, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (hint.isNotBlank()) Text(hint, color = TextTertiary, fontSize = 1.rs, maxLines = 1, modifier = Modifier.padding(top = 1.r))
            val row = rememberLazyListState()
            LaunchedEffect(focusedIndex, actions.size, chipsActive) {
                if (chipsActive && focusedIndex in actions.indices && row.layoutInfo.visibleItemsInfo.none { it.index == focusedIndex }) {
                    row.animateScrollToItem((focusedIndex - 2).coerceAtLeast(0))
                }
            }
            LazyRow(Modifier.fillMaxWidth().padding(top = 1.7.r), state = row, horizontalArrangement = Arrangement.spacedBy(.6.r),
                verticalAlignment = Alignment.CenterVertically) {
                itemsIndexed(actions) { i, action ->
                    TvPlayerActionChip(action, chipsActive && focusedIndex == i)
                    if (action.main) Spacer(Modifier.width(.7.r))
                }
            }
        }
    }
}
