package com.joabtv.app.data.backup

import com.joabtv.app.data.usenet.UsenetConfig
import com.joabtv.app.data.usenet.UsenetIndexer
import com.joabtv.app.data.usenet.UsenetServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Usenet no backup. app/src/test/resources/fixtures/usenet-backup.json é o mesmo arquivo que o teste da web
 * (tests/backup-and-history-contract.test.cjs) importa, então o celular e a TV leem o backup um do outro.
 */
class UsenetBackupTest {
    private val fixture = JSONObject(javaClass.getResource("/fixtures/usenet-backup.json")!!.readText())
    private val pub = fixture.getJSONObject("usenet")
    private val sec = fixture.getJSONObject("secrets").getJSONObject("usenet")
    private val full = UsenetConfig(
        listOf(
            UsenetServer("news.provedor.test", 563, true, "ana", "senha-falsa", 20, 0, true),
            UsenetServer("reserva.provedor.test", 119, false, "ana2", "outra-falsa", 8, 1, false),
        ),
        listOf(UsenetIndexer("Indexador", "https://idx.exemplo.test/api", "chave-falsa", true)),
        "Mozilla/5.0 Teste",
    )

    /** JSON em mapa e lista do Kotlin, para comparar sem depender da ordem das chaves. */
    private fun canon(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().toList().sorted().associateWith { canon(v.get(it)) }
        is org.json.JSONArray -> (0 until v.length()).map { canon(v.get(it)) }
        else -> v
    }

    @Test fun exportaSemSegredoNoBlocoPublico() {
        // Chave colada no endereço do indexador também sai do bloco público.
        val cfg = full.copy(indexers = listOf(UsenetIndexer("Indexador", "https://idx.exemplo.test/api?apikey=chave-falsa", "chave-falsa")))
        val open = AppBackupRepository.usenetPublic(cfg)!!
        assertFalse(Regex("senha-falsa|outra-falsa|chave-falsa|\"ana").containsMatchIn(open.toString()))
        assertEquals(canon(pub), canon(open))
        assertTrue(AppBackupRepository.publicSafe(JSONObject().put("usenet", open).toString()))
        assertEquals(canon(sec), canon(AppBackupRepository.usenetSecrets(full)))
        assertNull(AppBackupRepository.usenetPublic(UsenetConfig()))
    }

    @Test fun importaComSegredosNoPerfilVazio() = assertEquals(full, AppBackupRepository.mergeUsenet(UsenetConfig(), pub, sec))

    @Test fun semSegredosEntraDesligado() {
        val r = AppBackupRepository.mergeUsenet(UsenetConfig(), pub, null)
        assertEquals(full.servers.map { it.copy(user = "", password = "", enabled = false) }, r.servers)
        assertEquals(listOf(full.indexers[0].copy(apiKey = "", enabled = false)), r.indexers)
        // A segunda importação, agora com as chaves, não duplica. Só completa o que faltava.
        val again = AppBackupRepository.mergeUsenet(r, pub, sec)
        assertEquals(listOf("ana" to "senha-falsa", "ana2" to "outra-falsa"), again.servers.map { it.user to it.password })
        assertEquals(listOf("chave-falsa"), again.indexers.map { it.apiKey })
    }

    @Test fun naoApagaNemTrocaOQueOPerfilTem() {
        val mine = UsenetConfig(listOf(UsenetServer("news.provedor.test", 563, true, "ana", "minha", 4)), emptyList(), "Meu UA")
        val r = AppBackupRepository.mergeUsenet(mine, pub, sec)
        assertEquals(listOf(Triple("news.provedor.test", "minha", 4), Triple("reserva.provedor.test", "outra-falsa", 8)), r.servers.map { Triple(it.host, it.password, it.connections) })
        assertEquals("Meu UA", r.userAgent)
        assertEquals(1, r.servers[1].priority)
    }
}
