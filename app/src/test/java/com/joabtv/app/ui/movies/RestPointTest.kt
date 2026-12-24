package com.joabtv.app.ui.movies

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A mesma regra do saveNow dos players da web (tests/player-pause-point-ui.test.cjs). */
class RestPointTest {
    private val rest = RestPoint()
    private fun paused(ms: Long, key: String = "T1:E1") = rest.moved(key, ms, stopped = true)
    private fun playing(ms: Long, key: String = "T1:E1") = rest.moved(key, ms, stopped = false)

    @Test fun paradoNoMesmoPontoSoGravaUmaVez() {
        assertTrue(paused(600_000))
        assertFalse(paused(600_000))
        // A posição ainda anda uns décimos depois da pausa, para a frente ou para trás.
        assertFalse(paused(600_320))
        assertFalse(paused(599_100))
    }

    @Test fun aFolgaContaDoPontoGravadoENaoDoUltimoLido() {
        paused(600_000)
        assertFalse(paused(600_900))
        assertTrue(paused(601_000))
    }

    @Test fun avancarParadoGrava() {
        paused(600_000)
        assertTrue(paused(610_000))
        assertFalse(paused(610_000))
    }

    @Test fun tocandoGravaSempreEEsqueceOPontoParado() {
        paused(600_000)
        assertTrue(playing(610_000))
        assertTrue(playing(610_000))
        assertTrue(paused(610_200))
        assertFalse(paused(610_200))
    }

    @Test fun outroEpisodioOuOutraFonteGrava() {
        paused(600_000)
        assertTrue(paused(600_000, "T1:E2"))
        assertTrue(paused(600_000, "T1:E1"))
    }
}
