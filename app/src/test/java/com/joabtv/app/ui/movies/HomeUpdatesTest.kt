package com.joabtv.app.ui.movies

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeUpdatesTest {
    @Test
    fun agrupaResultadosDoCacheEIgnoraOsIguais() = runBlocking {
        val updates = mutableListOf<List<Int>>()
        resolveHomeBatches((1..24).toList(), resolve = { it.takeIf { value -> value % 2 == 0 } }) {
            updates.add(it)
        }
        assertEquals(listOf((2..24 step 2).toList()), updates)
    }

    @Test
    fun entregaPrimeiroLoteSemEsperarAFonteLenta() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val updates = mutableListOf<List<Int>>()
        withTimeout(3000) {
            resolveHomeBatches((1..8).toList(), resolve = {
                if (it == 8) gate.await()
                it
            }) {
                updates.add(it)
                gate.complete(Unit)
            }
        }
        assertEquals(listOf((1..7).toList(), listOf(8)), updates)
    }

    @Test
    fun naoAbreTodasAsImagensAoMesmoTempo() = runBlocking {
        var active = 0
        var peak = 0
        val finished = mutableListOf<Int>()
        resolveHomeBatches((1..20).toList(), resolve = {
            peak = maxOf(peak, ++active)
            delay(8)
            active--
            it
        }) { finished.addAll(it) }
        assertEquals(4, peak)
        assertEquals((1..20).toList(), finished.sorted())
    }
}
