package com.joabtv.app.ui.movies

import com.joabtv.app.data.local.MAIN_PROFILE
import com.joabtv.app.data.local.SCOPED_KEYS
import com.joabtv.app.data.local.SOURCES_IN_PLAYER_DEFAULT
import com.joabtv.app.data.local.SOURCES_IN_PLAYER_KEY
import com.joabtv.app.data.local.scopedKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fontes só no player. A página do título esconde a lista e o Assistir escolhe sozinho. */
class SourcesInPlayerTest {
    @Test
    fun comecaDesligadaECadaPerfilTemASua() {
        assertFalse(SOURCES_IN_PLAYER_DEFAULT)
        assertTrue(SOURCES_IN_PLAYER_KEY in SCOPED_KEYS)
        assertEquals("pref_sources_in_player", scopedKey(SOURCES_IN_PLAYER_KEY, MAIN_PROFILE))
        assertEquals("p.segundo.pref_sources_in_player", scopedKey(SOURCES_IN_PLAYER_KEY, "segundo"))
    }

    @Test
    fun desligadaALinhaApareceSempreComoAntes() {
        listOf(true, false).forEach { ready ->
            listOf(true, false).forEach { has ->
                listOf(true, false).forEach { canPlay ->
                    assertTrue(showDetailSources(sourcesInPlayer = false, ready = ready, hasSources = has, canPlay = canPlay))
                }
            }
        }
    }

    @Test
    fun ligadaEscondeEnquantoCarregaEQuandoOAssistirEscolheSozinho() {
        // Ainda carregando, o Assistir aceita o toque e abre quando der.
        assertFalse(showDetailSources(true, ready = false, hasSources = false, canPlay = false))
        assertFalse(showDetailSources(true, ready = false, hasSources = true, canPlay = false))
        // Pronto com fonte automática, a troca fica no player.
        assertFalse(showDetailSources(true, ready = true, hasSources = true, canPlay = true))
        // Sem fonte nenhuma não há lista para mostrar (o botão diz Indisponível).
        assertFalse(showDetailSources(true, ready = true, hasSources = false, canPlay = false))
    }

    @Test
    fun ligadaMostraAListaQuandoNaoHaFonteQueOAssistirPossaEscolher() {
        // Debrid só com cache ou todas de outro filme. Sem a lista a pessoa ficaria sem como assistir.
        assertTrue(showDetailSources(true, ready = true, hasSources = true, canPlay = false))
    }
}
