package com.joabtv.app.data.collections

import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.CachedAddon
import com.joabtv.app.data.remote.AddonCatalog
import com.joabtv.app.data.remote.AddonLinks
import com.joabtv.app.data.remote.PickAddon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Casos 36 a 38 do contrato dos catálogos do BingeCat. Escolha do addon da pasta de coleção, com o plano B do token. */
class CollectionPickTest {
    private val netflix = AddonCatalog("movie", "aicat_cs_34429242", "Netflix", home = false)
    private val teste = PickAddon("https://binge.test/TESTE", "com.aicat.TESTE.nuvio", listOf(netflix))
    private val outro = PickAddon("https://binge.test/OUTRO", "com.aicat.OUTRO.nuvio", listOf(netflix))

    @Test fun `caso 36 sem o addon do id a pasta usa o mesmo addon com outro token`() {
        assertEquals(teste.base, AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(teste)))
    }

    @Test fun `caso 37 o addon de mesmo id ganha mesmo atras na prioridade`() {
        assertEquals(outro.base, AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(teste, outro)))
        // O de mesmo id ganha mesmo sem o catálogo no cache (é o caminho de antes).
        assertEquals(outro.base, AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(teste, outro.copy(catalogs = null))))
    }

    @Test fun `caso 38 nenhum addon tem o catalogo`() {
        val semCatalogo = teste.copy(catalogs = listOf(AddonCatalog("movie", "aicat_list_217823", "Lista")))
        assertNull(AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(semCatalogo)))
        // Mesmo id de catálogo com outro tipo não serve.
        assertNull(AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "series", "aicat_cs_34429242", listOf(teste)))
        // Addon sem cache não tem catálogo conhecido.
        assertNull(AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(teste.copy(catalogs = null))))
        assertNull(AddonLinks.pickAddon("", "movie", "aicat_cs_34429242", listOf(teste)))
    }

    @Test fun `trava do token o catalogo top de outro addon nao abre`() {
        val cinemeta = PickAddon("https://cinemeta.test", "com.linvo.cinemeta", listOf(AddonCatalog("movie", "top", "Popular")))
        assertNull(AddonLinks.pickAddon("org.outro.catalogos", "movie", "top", listOf(cinemeta)))
        assertFalse(AddonLinks.sameAddonOtherToken("org.outro.catalogos", "com.linvo.cinemeta"))
        // Duas partes diferentes, número de partes diferente e id curto também não passam.
        assertFalse(AddonLinks.sameAddonOtherToken("com.aicat.A.B.nuvio", "com.aicat.C.D.nuvio"))
        assertFalse(AddonLinks.sameAddonOtherToken("com.aicat.TESTE.nuvio", "com.aicat.TESTE.x.nuvio"))
        assertFalse(AddonLinks.sameAddonOtherToken("aicat.nuvio", "aicat.nuvio"))
        assertTrue(AddonLinks.sameAddonOtherToken("com.aicat.OUTRO.nuvio", "com.aicat.TESTE.nuvio"))
    }

    @Test fun `o aviso da fonte sem addon nunca mostra o id que leva o token`() {
        val meta = mapOf(teste.base to CachedAddon("AI Lists", emptyList(), teste.manifestId))
        val off = AddonEntry("${teste.base}/manifest.json", enabled = false)
        assertEquals("Ligue o addon AI Lists para ver esta fonte", missingAddonText(teste.manifestId, listOf(off), meta))
        // Sem nome guardado vale o servidor, sem usuário e senha.
        val comSenha = AddonEntry("https://ana:segredo@binge.test/manifest.json", enabled = false, id = teste.manifestId)
        assertEquals("Ligue o addon binge.test para ver esta fonte", missingAddonText(teste.manifestId, listOf(comSenha), emptyMap()))
        val falta = "Instale e ligue o addon desta fonte para ver os títulos"
        assertEquals(falta, missingAddonText(outro.manifestId, listOf(off), meta))
        assertEquals(falta, missingAddonText(null, listOf(off), emptyMap()))
        assertEquals(falta, missingAddonText("", listOf(off), emptyMap()))
    }

    @Test fun `plano B segue a ordem de prioridade`() {
        val outroToken = PickAddon("https://binge.test/TERCEIRO", "com.aicat.TERCEIRO.nuvio", listOf(netflix))
        assertEquals(outroToken.base, AddonLinks.pickAddon("com.aicat.OUTRO.nuvio", "movie", "aicat_cs_34429242", listOf(outroToken, teste)))
    }
}
