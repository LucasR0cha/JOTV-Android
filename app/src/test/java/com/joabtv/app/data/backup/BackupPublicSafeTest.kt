package com.joabtv.app.data.backup

import com.joabtv.app.data.local.entity.MovieHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Só backup sem chaves e sem senha de fonte ao vivo pode ir para Downloads, que outros apps leem. */
class BackupPublicSafeTest {
    private val base = """{"format":"jotv.backup","version":2,"live":{"sources":[{"name":"Lista","user":"","pass":""}]}}"""

    @Test fun semChavesPode() = assertTrue(AppBackupRepository.publicSafe(base))

    @Test fun semBlocoAoVivoPode() = assertTrue(AppBackupRepository.publicSafe("""{"format":"jotv.backup"}"""))

    @Test fun blocoDeChavesNaoPode() =
        assertFalse(AppBackupRepository.publicSafe("""{"format":"jotv.backup","secrets":{"tmdbKey":"x"}}"""))

    @Test fun usuarioOuSenhaDeFonteAoVivoNaoPode() = listOf("user", "pass").forEach {
        assertFalse(it, AppBackupRepository.publicSafe(base.replace("\"$it\":\"\"", "\"$it\":\"segredo\"")))
    }

    @Test fun jsonQuebradoNaoPode() = assertFalse(AppBackupRepository.publicSafe("{nao é json"))

    private val usenet = """{"format":"jotv.backup","version":2,"usenet":{"servers":[{"host":"news.test","port":563}],"indexers":[{"name":"Idx","url":"https://idx.test"}]}}"""

    @Test fun usenetSemSegredoPode() = assertTrue(AppBackupRepository.publicSafe(usenet))

    @Test fun senhaDeUsenetNaoPode() {
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"port\":563", "\"port\":563,\"password\":\"segredo\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"port\":563", "\"port\":563,\"user\":\"ana\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"url\":\"https://idx.test\"", "\"url\":\"https://idx.test\",\"apiKey\":\"k\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("https://idx.test", "https://idx.test/api?apikey=k")))
    }

    // O link da fonte Usenet guarda o endereço do NZB em base64, então procurar a chave no texto não a acha. Vale o campo vazio.
    private val seen = MovieHistoryEntity(
        tmdbId = 12, type = "MOVIE", title = "Filme", posterUrl = "", lastWatchedAt = 1_000, positionMs = 2_400_000, durationMs = 7_200_000,
        lastSourceUrl = "nntp://nzb/aHR0cHM6Ly9pZHguZXhlbXBsby50ZXN0L2FwaT9hcGlrZXk9Y2hhdmUtZmFsc2E", lastAddon = "Usenet",
    )

    @Test fun linkDaUltimaFonteSoVaiComAsChaves() {
        val open = AppBackupRepository.historyItem(seen, includeSecrets = false)
        assertEquals("", open.getString("lastSourceUrl"))
        // O resto do Continuar segue igual.
        assertEquals(listOf(12, "movie", 2_400_000L, 7_200_000L, "Usenet"), listOf(open.getInt("tmdbId"), open.getString("type"), open.getLong("positionMs"), open.getLong("durationMs"), open.getString("lastAddon")))
        assertEquals(seen.lastSourceUrl, AppBackupRepository.historyItem(seen, includeSecrets = true).getString("lastSourceUrl"))
    }

    /** Addon sem nome no manifest fica gravado com o começo do link, que pode ter usuário e senha. */
    @Test fun nomeDoAddonComSenhaSoVaiComAsChaves() {
        val nameless = seen.copy(lastAddon = "ana:SENHA@privado.exemplo.test")
        assertEquals("", AppBackupRepository.historyItem(nameless, includeSecrets = false).getString("lastAddon"))
        assertEquals(nameless.lastAddon, AppBackupRepository.historyItem(nameless, includeSecrets = true).getString("lastAddon"))
        val item = AppBackupRepository.historyItem(seen, includeSecrets = false).put("lastAddon", nameless.lastAddon)
        assertFalse(AppBackupRepository.publicSafe(org.json.JSONObject(base).put("history", org.json.JSONArray().put(item)).toString()))
    }

    @Test fun linkDaUltimaFonteNaoVaiParaDownloads() {
        fun backup(chaves: Boolean) = org.json.JSONObject(base).put("history", org.json.JSONArray().put(AppBackupRepository.historyItem(seen, chaves))).toString()
        assertTrue(AppBackupRepository.publicSafe(backup(false)))
        assertFalse(AppBackupRepository.publicSafe(backup(true)))
    }
}
