package com.joabtv.app.ui.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joabtv.app.ui.common.Eyebrow
import com.joabtv.app.ui.common.SpinningIcon
import com.joabtv.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Barra de sincronia do som (.pl-sync), fixa embaixo com o filme tocando. Segurar um botão
 * acelera. Em tela larga o valor fica no meio dos botões, em tela estreita fica acima deles.
 */
@Composable
internal fun SyncBar(
    delaySec: Double,
    onShift: (Double) -> Unit,
    onBack5: () -> Unit,
    onZero: () -> Unit,
    onClose: () -> Unit,
    autoBusy: Boolean,
    autoText: String,
    onAuto: () -> Unit,
    television: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).padding(12.dp)
            .shadow(16.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xE60C0C10))
            .focusProperties { canFocus = false }
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        val wide = maxWidth >= 600.dp
        val value = @Composable { m: Modifier ->
            Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(syncValue(delaySec), color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, fontFamily = Inter)
                Text(audioDelayLabel(delaySec), color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Eyebrow("Sincronia do som", Modifier.align(Alignment.CenterHorizontally), color = Color(0xFF4EA1FF))
            if (!wide) value(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SyncKey("−10 s", -10.0, onShift, Modifier.weight(1f))
                SyncKey("−1 s", -1.0, onShift, Modifier.weight(1f))
                SyncKey("−0,05 s", -0.05, onShift, Modifier.weight(1f))
                if (wide) value(Modifier.weight(2f))
                SyncKey("+0,05 s", 0.05, onShift, Modifier.weight(1f))
                SyncKey("+1 s", 1.0, onShift, Modifier.weight(1f))
                SyncKey("+10 s", 10.0, onShift, Modifier.weight(1f))
            }
            AutoSyncButton(autoBusy, autoText, television, onAuto)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SyncAction("Voltar 5 s e conferir", Modifier.weight(1.4f), onBack5)
                SyncAction("Zerar", Modifier.weight(1f), onZero)
                SyncAction("Fechar", Modifier.weight(1f), onClose)
            }
            Text(
                "Voz antes da boca mexer, aumente (+). Voz depois, diminua (−). Segure para ir mais rápido.",
                color = TextSecondary, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}

/** Botão de passo da sincronia. Toque dá um passo, segurar repete e acelera. */
@Composable
private fun SyncKey(label: String, base: Double, onShift: (Double) -> Unit, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val shift by rememberUpdatedState(onShift)
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = 0.14f))
            .pointerInput(base) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        shift(base)
                        delay(400)
                        var rep = 1
                        while (true) { shift(syncStep(base, rep++)); delay(90) }
                    }
                    tryAwaitRelease()
                    job.cancel()
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Ajuste sozinho. Ouvindo, gira e não aceita outro toque. Embaixo fica o resultado (o atraso achado
 * ou o motivo de não ter achado). Na TV a barra não recebe foco, então o botão mostra a tecla.
 */
@Composable
private fun AutoSyncButton(busy: Boolean, text: String, television: Boolean, onClick: () -> Unit) {
    val accent = Color(0xFF4EA1FF)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp))
                .background(accent.copy(alpha = if (busy) 0.12f else 0.22f))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                .clickable(enabled = !busy, role = Role.Button) { onClick() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (busy) SpinningIcon(tint = Color.White, size = 18.dp)
            else Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (busy) "Ouvindo os dois áudios…" else if (television) "Ajustar sozinho (tecla verde)" else "Ajustar sozinho",
                color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
        // Durante a escuta o botão já diz o que acontece. A linha só aparece com outra coisa a dizer.
        val line = if (busy && text == "Ouvindo os dois áudios…") "" else text
        if (line.isNotBlank()) Text(line, color = TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SyncAction(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(999.dp)).background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp)).clickable(role = Role.Button) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
