package com.joabtv.app.ui.tv

import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Segurar OK abre o painel com a tecla ainda apertada, e controles como o da TCL seguem repetindo o OK. Essas repetições caem
 * no primeiro botão do painel, que as conta como um aperto novo e dispara quando a tecla sobe. Foi assim que "Ver fontes"
 * abria sozinho e ninguém chegava em "Marcar como assistido". Esta classe decide o que engolir.
 *
 * Só vale o OK que o painel vê começar por uma repetição, que é o que sobra de uma tecla apertada antes de ele abrir. Um aperto
 * novo, que começa na primeira descida, passa normal, mesmo se for longo.
 */
internal class HeldOkGuard {
    private enum class State { IDLE, HELD, PRESSED }
    private var state = State.IDLE

    /** Devolve true quando o evento de OK deve ser engolido e não chegar ao botão. */
    fun consume(down: Boolean, repeatCount: Int): Boolean {
        return if (down) {
            if (state == State.IDLE) state = if (repeatCount > 0) State.HELD else State.PRESSED
            state == State.HELD
        } else {
            val swallow = state == State.HELD
            state = State.IDLE
            swallow
        }
    }
}

/** Faz o painel ignorar o OK que já vinha apertado quando ele abriu, até a primeira soltura. Ver [HeldOkGuard]. */
fun Modifier.ignoreHeldOk(): Modifier = composed {
    val guard = remember { HeldOkGuard() }
    onPreviewKeyEvent { event ->
        val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        when {
            !ok -> false
            event.type == KeyEventType.KeyDown -> guard.consume(down = true, repeatCount = event.nativeKeyEvent.repeatCount)
            event.type == KeyEventType.KeyUp -> guard.consume(down = false, repeatCount = 0)
            else -> false
        }
    }
}
