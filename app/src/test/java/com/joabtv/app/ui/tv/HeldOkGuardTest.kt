package com.joabtv.app.ui.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O painel de opções da TV abre quando se segura OK. Controles como o da TCL continuam repetindo o OK depois disso, e
 * as repetições não podem chegar ao primeiro botão ("Ver fontes"), que dispararia ao soltar.
 */
class HeldOkGuardTest {
    @Test
    fun okQueJaVinhaApertadoEngoleAsRepeticoesEASoltura() {
        val g = HeldOkGuard()
        assertTrue(g.consume(down = true, repeatCount = 3))
        assertTrue(g.consume(down = true, repeatCount = 4))
        assertTrue(g.consume(down = true, repeatCount = 12))
        assertTrue(g.consume(down = false, repeatCount = 0))
    }

    @Test
    fun depoisDaSolturaUmOkNovoPassaNormal() {
        val g = HeldOkGuard()
        g.consume(down = true, repeatCount = 5)
        g.consume(down = false, repeatCount = 0)
        assertFalse(g.consume(down = true, repeatCount = 0))
        assertFalse(g.consume(down = false, repeatCount = 0))
    }

    @Test
    fun apertoNovoDentroDoPainelPassaMesmoSeForLongo() {
        val g = HeldOkGuard()
        assertFalse(g.consume(down = true, repeatCount = 0))
        // segurou um pouco mais e a tecla começou a repetir: segue valendo como o aperto que começou aqui
        assertFalse(g.consume(down = true, repeatCount = 1))
        assertFalse(g.consume(down = true, repeatCount = 2))
        assertFalse(g.consume(down = false, repeatCount = 0))
    }

    @Test
    fun solturaSemDescidaNaoEngoleNada() {
        val g = HeldOkGuard()
        assertFalse(g.consume(down = false, repeatCount = 0))
        assertFalse(g.consume(down = true, repeatCount = 0))
    }

    @Test
    fun cadaPainelTemOEstadoDele() {
        val a = HeldOkGuard()
        val b = HeldOkGuard()
        assertTrue(a.consume(down = true, repeatCount = 2))
        assertFalse(b.consume(down = true, repeatCount = 0))
    }
}
