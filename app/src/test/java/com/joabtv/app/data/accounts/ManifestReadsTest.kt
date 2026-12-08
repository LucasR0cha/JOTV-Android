package com.joabtv.app.data.accounts

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import com.joabtv.app.data.remote.AddonCatalog
import com.joabtv.app.data.remote.AddonManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

/** Caso 35 do contrato dos catálogos do BingeCat. Custo da leitura dos manifests na conferência da conta. */
class ManifestReadsTest {
    private var clock = 1_000_000L
    private val reads = ManifestReads { clock }
    private val asked = ConcurrentLinkedQueue<String>()
    private val running = AtomicInteger()
    private val peak = AtomicInteger()
    private val down = HashSet<String>()

    private fun urls(n: Int) = (1..n).map { "https://addon$it.test/manifest.json" }

    /** Serviço de manifest falso. Conta os pedidos e quantos andam juntos. */
    private suspend fun fetch(url: String): Boolean {
        asked += url
        val now = running.incrementAndGet()
        peak.accumulateAndGet(now) { a, b -> maxOf(a, b) }
        delay(30)
        running.decrementAndGet()
        return url !in down
    }

    private fun run(list: List<String>, all: Boolean, target: String = "A"): Int = runBlocking { reads.run(target, list, all) { fetch(it) } }

    @Test fun `cinco addons cinco pedidos nunca mais de tres juntos e nenhum antes de 10 minutos`() {
        val five = urls(5)
        assertEquals(0, run(five, all = false))
        assertEquals(5, asked.size)
        assertTrue("andaram ${peak.get()} juntos", peak.get() <= 3)
        asked.clear()
        clock += 9 * 60_000L
        assertEquals(0, run(five, all = false))
        assertEquals(0, asked.size)
        // Sincronizar agora logo depois lê os cinco de novo, sem a janela de 10 minutos.
        assertEquals(0, run(five, all = true))
        assertEquals(5, asked.size)
        asked.clear()
        clock += 11 * 60_000L
        run(five, all = false)
        assertEquals(5, asked.size)
    }

    @Test fun `addon fora do ar conta como falha e e pedido de novo na proxima conferencia`() {
        val five = urls(5)
        down += five[2]
        assertEquals(1, run(five, all = false))
        asked.clear()
        clock += 60_000L
        assertEquals(1, run(five, all = false))
        assertEquals(listOf(five[2]), asked.toList())
    }

    @Test fun `com 45 addons o automatico le os 40 primeiros e o Sincronizar agora le os 45`() {
        val many = urls(45)
        run(many, all = false)
        assertEquals(40, asked.size)
        assertEquals(many.take(40).toSet(), asked.toSet())
        asked.clear()
        run(many, all = true)
        assertEquals(45, asked.size)
        assertTrue(peak.get() <= 3)
    }

    @Test fun `perfil B com o mesmo addon de A nao pula a leitura por causa da hora de A`() {
        val one = urls(1)
        run(one, all = false, target = "A")
        asked.clear()
        clock += 60_000L
        assertEquals(0, run(one, all = false, target = "B"))
        assertEquals(one, asked.toList())
        asked.clear()
        run(one, all = false, target = "A")
        assertEquals(0, asked.size)
    }

    @Test fun `ler para outro perfil nao grava no cache do ativo e grava so no alvo`() {
        val flags = ArrayList<Boolean>()
        val saved = ArrayList<String>()
        val m = AddonManifest(id = "x", name = "X", catalogs = emptyList<AddonCatalog>())
        val got = runBlocking {
            ManifestReads.load("https://a.test/manifest.json", "B", { _, cache -> flags += cache; m }) { _, _, _, _, p -> saved += p }
        }
        assertEquals(m, got)
        assertEquals(listOf(false), flags)
        assertEquals(listOf("B"), saved)
    }
}
