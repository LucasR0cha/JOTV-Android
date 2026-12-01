package com.joabtv.app.ui.movies

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerTestedNoteTest {
    private val tried = setOf("a", "b", "c")
    private val played = setOf("b")
    private val wrong = setOf("c")

    @Test fun fonteNuncaTentadaFicaSemMarca() = assertEquals("", testedNoteOf(listOf("x"), tried, played, wrong))

    @Test fun tentadaSemTocarDizQueNaoCarregou() = assertEquals("Testada · não carregou", testedNoteOf(listOf("a"), tried, played, wrong))

    @Test fun tocouGanhaDeNaoCarregouNaMesmaVersao() = assertEquals("Testada · tocou", testedNoteOf(listOf("a", "b"), tried, played, wrong))

    @Test fun outroTituloAparecePrimeiro() = assertEquals("Testada · era de outro título", testedNoteOf(listOf("b", "c"), tried, played, wrong))
}
