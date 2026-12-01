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
}
