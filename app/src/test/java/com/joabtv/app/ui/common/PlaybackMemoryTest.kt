package com.joabtv.app.ui.common

import com.joabtv.app.data.usenet.UsenetEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackMemoryTest {
    private val gb = 1024L * 1024 * 1024
    private val mb = 1024 * 1024
    private val heap256 = 256L * mb

    @Test fun tvDeUmOuDoisGigabytesTemReservaControladaParaVideo() {
        assertEquals(64 * mb, playbackBufferBytes(gb, false, false, heap256))
        assertEquals(64 * mb, playbackBufferBytes(2 * gb, false, false, heap256))
        // Heap de 128 MB não aguenta 64 MB só de buffer.
        assertEquals(32 * mb, playbackBufferBytes(2 * gb, false, false, 128L * mb))
    }

    @Test fun aparelhoComMaisMemoriaSegueOHeapEnaoOPadraoDoPlayer() {
        // TCL de 3 GB com heap de 192 MB. Antes ficava no padrão do Media3 (137,6 MB de buffer).
        assertEquals(48 * mb, playbackBufferBytes(3 * gb, false, false, 192L * mb))
        // Celular de 12 GB com heap de 256 MB.
        assertEquals(64 * mb, playbackBufferBytes(12 * gb, false, false, heap256))
        // largeHeap ou aparelho com heap grande fica no teto de 128 MB.
        assertEquals(128 * mb, playbackBufferBytes(8 * gb, false, false, 1024L * mb))
        assertEquals(128 * mb, playbackBufferBytes(0, false, false, Long.MAX_VALUE))
    }

    @Test fun sinalDePoucaMemoriaDoAndroidTambemControlaOBuffer() {
        assertEquals(64 * mb, playbackBufferBytes(4 * gb, true, false, 512L * mb))
    }

    @Test fun previaTemReservaMenorQueOFilmeSemAlterarFaixas() {
        assertEquals(16 * mb, playbackBufferBytes(gb, false, true, heap256))
        assertEquals(16 * mb, playbackBufferBytes(8 * gb, true, true, heap256))
        assertEquals(32 * mb, playbackBufferBytes(4 * gb, false, true, heap256))
    }

    /** Buffer do player mais cache da Usenet por faixa de heap. Os dois juntos ficam em até 40% do heap. */
    @Test fun bufferMaisCacheDaUsenetCabemNoHeap() {
        val table = mapOf(
            128 to (32 to 16), 192 to (48 to 24), 256 to (64 to 32), 384 to (96 to 48), 512 to (128 to 64), 1024 to (128 to 64),
        )
        table.forEach { (heapMb, want) ->
            val heap = heapMb.toLong() * mb
            val player = playbackBufferBytes(3 * gb, false, false, heap)
            val cache = UsenetEngine.cacheBytesFor(heap)
            assertEquals("player com heap de $heapMb MB", want.first * mb, player)
            assertEquals("cache da Usenet com heap de $heapMb MB", want.second.toLong() * mb, cache)
            assertTrue("heap de $heapMb MB passou de 40%", player + cache <= heap * 4 / 10)
        }
        // Heap pequeno demais ainda deixa o cache no piso, que cabe a leitura adiantada.
        assertEquals(16L * mb, UsenetEngine.cacheBytesFor(64L * mb))
    }
}
