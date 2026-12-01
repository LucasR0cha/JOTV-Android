package com.joabtv.app.data.format

import com.joabtv.app.data.remote.StremioStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamFormatModeTest {
    private val aio = StremioStream("x", "https://a/b", addon = "AIOStreams", name = "[TB⚡] Comet 2160p", description = "🎥 WEB-DL\n📦 2.58 GB", aggregator = true)
    private val plain = StremioStream("x", "https://a/c", addon = "Plugin", name = "Provedor")

    @Test fun `visual do JOTV e o padrao e nao formata nada`() {
        assertEquals(StreamFormat.MODE_JOTV, StreamFormatDefaults.DEFAULT.mode)
        assertNull(StreamFormatDefaults.DEFAULT.format(aio))
    }

    @Test fun `texto do addon mostra nome e descricao como vieram`() {
        val f = StreamFormatDefaults.DEFAULT.copy(mode = StreamFormat.MODE_ADDON)
        assertEquals("[TB⚡] Comet 2160p" to "🎥 WEB-DL\n📦 2.58 GB", f.format(aio))
        // Sem texto do addon a fonte fica no visual do JOTV.
        assertNull(f.format(plain))
    }

    @Test fun `meu modelo aplica o modelo`() {
        val f = StreamFormat("{addon.name}", "fixo", StreamFormat.MODE_CUSTOM)
        assertEquals("AIOStreams" to "fixo", f.format(aio) { mapOf("addon.name" to "AIOStreams") })
    }
}
