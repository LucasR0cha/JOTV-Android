package com.joabtv.app.data.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Só backup sem chaves e sem senha de fonte ao vivo pode ir para Downloads, que outros apps leem. */
class BackupPublicSafeTest {
    private val base = """{"format":"jotv.backup","version":2,"live":{"sources":[{"name":"Lista","user":"ana","pass":""}]}}"""

    @Test fun semChavesPode() = assertTrue(AppBackupRepository.publicSafe(base))

    @Test fun semBlocoAoVivoPode() = assertTrue(AppBackupRepository.publicSafe("""{"format":"jotv.backup"}"""))

    @Test fun blocoDeChavesNaoPode() =
        assertFalse(AppBackupRepository.publicSafe("""{"format":"jotv.backup","secrets":{"tmdbKey":"x"}}"""))

    @Test fun senhaDeFonteAoVivoNaoPode() =
        assertFalse(AppBackupRepository.publicSafe(base.replace("\"pass\":\"\"", "\"pass\":\"segredo\"")))

    @Test fun jsonQuebradoNaoPode() = assertFalse(AppBackupRepository.publicSafe("{nao é json"))

    private val usenet = """{"format":"jotv.backup","version":2,"usenet":{"servers":[{"host":"news.test","port":563}],"indexers":[{"name":"Idx","url":"https://idx.test"}]}}"""

    @Test fun usenetSemSegredoPode() = assertTrue(AppBackupRepository.publicSafe(usenet))

    @Test fun senhaDeUsenetNaoPode() {
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"port\":563", "\"port\":563,\"password\":\"segredo\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"port\":563", "\"port\":563,\"user\":\"ana\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("\"url\":\"https://idx.test\"", "\"url\":\"https://idx.test\",\"apiKey\":\"k\"")))
        assertFalse(AppBackupRepository.publicSafe(usenet.replace("https://idx.test", "https://idx.test/api?apikey=k")))
    }
}
