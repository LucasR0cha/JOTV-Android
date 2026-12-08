package com.joabtv.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayCacheTest {
    private val mib = 1024L * 1024
    private val gib = 1024 * mib

    @Test fun tetoSegueOEspacoLivreComReservaDeUmGiga() {
        assertEquals(gib, playCacheBytes(20 * gib))
        assertEquals(gib, playCacheBytes(3 * gib))
        assertEquals(768 * mib, playCacheBytes(5 * gib / 2))
        assertEquals(512 * mib, playCacheBytes(2 * gib))
        assertEquals(256 * mib, playCacheBytes(3 * gib / 2))
        assertEquals(0L, playCacheBytes(3 * gib / 2 - 1))
        assertEquals(0L, playCacheBytes(0))
        // Leitura do espaço que falhou.
        assertEquals(0L, playCacheBytes(-1))
    }

    @Test fun arquivoDiretoEntraELocalArquivoEFormatoFicamDeFora() {
        assertEquals("", playCacheSkip("https://x.real-debrid.com/d/ABC/filme.mkv", null))
        assertEquals("", playCacheSkip("http://10.0.2.2:8080/v.mkv", null))
        assertEquals("local", playCacheSkip("http://127.0.0.1:8090/stream/0", null))
        assertEquals("local", playCacheSkip("http://localhost:8090/x", null))
        assertEquals("local", playCacheSkip("http://[::1]:8090/x", null))
        assertEquals("arquivo", playCacheSkip("file:///sdcard/Download/x.mkv", null))
        assertEquals("arquivo", playCacheSkip("content://media/1", null))
        assertEquals("usenet", playCacheSkip("nntp://nzb/abc", null))
        assertEquals("usenet", playCacheSkip("usenet://play/Filme.mkv", null))
        assertEquals("formato", playCacheSkip("https://x/master.m3u8", null))
        assertEquals("formato", playCacheSkip("https://x/manifest.mpd", null))
        assertEquals("formato", playCacheSkip("https://x/play?id=1", "application/x-mpegURL"))
        assertEquals("formato", playCacheSkip("https://x/play?id=1", "application/dash+xml"))
        // Colchete, espaço e barra vertical sem codificar, que o java.net.URI recusa.
        assertEquals("", playCacheSkip("https://x.real-debrid.com/d/ABC/Filme [YTS] 1080p|x.mkv", null))
    }

    @Test fun chaveLevaONumeroDaAbertura() {
        assertEquals("1|https://a/b?t=1", playCacheKey(1, "https://a/b?t=1"))
        assertNotEquals(playCacheKey(1, "https://a/b?t=1"), playCacheKey(2, "https://a/b?t=1"))
        assertEquals("3|usenet://play/Filme.mkv", playCacheKey(3, "usenet://play/Filme.mkv"))
    }

    @Test fun pulosContamAtePrimeiroQuadroMenosARetomada() {
        val clock = SeekClock()
        // A retomada da fonte acontece antes do primeiro quadro e não gera linha.
        assertNull(clock.seek(0, 50_000, 100))
        assertNull(clock.frame(400))
        assertNull(clock.seek(90_000, 80_000, 1_000))
        assertEquals("seek de=90000 para=80000 pronto=120", clock.frame(1_120))
        // Pulo trocado por outro antes do quadro sai com -1.
        assertNull(clock.seek(83_000, 73_000, 2_000))
        assertEquals("seek de=83000 para=73000 pronto=-1", clock.seek(73_000, 63_000, 2_050))
        assertEquals("seek de=73000 para=63000 pronto=30", clock.frame(2_080))
        // Fonte nova volta a esperar o primeiro quadro dela.
        clock.reset()
        assertNull(clock.seek(10_000, 0, 3_000))
        assertNull(clock.frame(3_500))
    }
}
