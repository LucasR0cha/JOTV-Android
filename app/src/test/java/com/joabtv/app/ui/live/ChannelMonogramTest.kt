package com.joabtv.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As iniciais e a cor dos canais sem logo seguem as mesmas contas do guia da web (webos/src/js/screens/liveguide.js). */
class ChannelMonogramTest {
    @Test fun iniciaisDeUmaPalavraSaoAsDuasPrimeirasLetras() {
        assertEquals("SP", channelInitials("SporTV"))
        assertEquals("HB", channelInitials("HBO"))
    }

    @Test fun iniciaisDeVariasPalavrasSaoAPrimeiraDeCadaUma() {
        assertEquals("CB", channelInitials("CNN Brasil"))
        assertEquals("TP", channelInitials("Telecine Pipoca"))
        assertEquals("GS", channelInitials("Globo SP"))
    }

    @Test fun simboloEPontuacaoNaoViramIniciais() {
        assertEquals("LX", channelInitials("⚽ Leeds x Coventry"))
        assertEquals("RE", channelInitials("RedeTV!"))
        assertEquals("TC", channelInitials("  TV   Cultura "))
    }

    @Test fun nomeSemLetraVira() {
        assertEquals("TV", channelInitials(""))
        assertEquals("TV", channelInitials("★ ✦"))
    }

    @Test fun acentoContaComoLetra() {
        assertEquals("ÁV", channelInitials("Água Viva"))
    }

    @Test fun corSaiDoNomeSemMudar() {
        assertEquals(channelHue("Globo SP"), channelHue("Globo SP"), 0f)
        assertTrue(channelHue("Globo SP") in 0f..359f)
        // Mesma conta do JavaScript. x = (x * 31 + código) % 360, começando em 7.
        var x = 7
        for (ch in "SBT") x = (x * 31 + ch.code) % 360
        assertEquals(x.toFloat(), channelHue("SBT"), 0f)
    }
}
