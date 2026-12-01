package com.joabtv.app.ui.movies

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoverYearRangeTest {
    @Test fun `primeiro toque escolhe o ano e o segundo fecha o intervalo`() {
        assertEquals(2020 to 2020, yearAfterPick(null, null, 2020))
        assertEquals(2020 to 2025, yearAfterPick(2020, 2020, 2025))
        // Tocar num ano anterior também fecha, em ordem.
        assertEquals(2018 to 2020, yearAfterPick(2020, 2020, 2018))
    }

    @Test fun `tocar no mesmo ano limpa e com intervalo aberto comeca de novo`() {
        assertEquals(null to null, yearAfterPick(2020, 2020, 2020))
        assertEquals(2010 to 2010, yearAfterPick(2020, 2025, 2010))
    }

    @Test fun `rotulo sem pontuacao proibida`() {
        assertEquals("2020", yearLabel(2020, 2020))
        assertEquals("2020 a 2025", yearLabel(2020, 2025))
        assertEquals("De 2020", yearLabel(2020, null))
        assertEquals("Até 2025", yearLabel(null, 2025))
        assertEquals("", yearLabel(null, null))
    }
}
