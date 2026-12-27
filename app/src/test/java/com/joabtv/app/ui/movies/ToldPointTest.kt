package com.joabtv.app.ui.movies

import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.remote.MultiTrackerService
import com.joabtv.app.data.remote.TmdbApiService
import com.joabtv.app.data.remote.TraktService
import com.joabtv.app.data.repository.LibraryRepository
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.bare
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.fake
import com.joabtv.app.data.sync.HistorySyncStremioTest.FakeContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A mesma regra do traktSay dos players da web (tests/player-pause-point-ui.test.cjs). */
class ToldPointTest {
    private val told = ToldPoint()
    private fun say(action: String, ms: Long, at: Long, key: String = "T1:E1") = told.news(action, key, ms, HOUR, at)
    init { say("start", 0, at = -60_000) }

    /** Fonte que abriu o arquivo e não tocou. A duração já é conhecida, e sair mandaria o ponto velho com hora nova. */
    @Test fun semTerTocadoNaoAvisa() {
        val quiet = ToldPoint()
        assertFalse(quiet.news("pause", "T1:E1", 600_000, HOUR, 0))
        assertFalse(quiet.news("stop", "T1:E1", 3_000_000, HOUR, 1_000)) // nem conta como visto
        assertTrue(quiet.news("start", "T1:E1", 600_000, HOUR, 2_000))
        assertTrue(quiet.news("stop", "T1:E1", 700_000, HOUR, 100_000))
        assertFalse(quiet.news("stop", "T1:E2", 700_000, HOUR, 101_000)) // o que tocou foi o outro episódio
    }

    @Test fun sairDoVideoParadoNaoRepeteOMesmoPonto() {
        assertTrue(say("pause", 600_000, at = 0))
        assertFalse(say("stop", 600_000, at = 60_000))
        // A posição ainda anda uns décimos depois da pausa.
        assertFalse(say("pause", 600_320, at = 60_000))
    }

    /** É esse aviso que solta a pausa que o WeTrakr ainda segura por 3 s. */
    @Test fun sairLogoDepoisDaPausaAvisaNaHora() {
        say("pause", 600_000, at = 0)
        assertTrue(say("stop", 600_000, at = 4_000))
    }

    @Test fun avancarParadoAvisaOLugarNovo() {
        say("pause", 600_000, at = 0)
        assertTrue(say("stop", 610_000, at = 60_000))
    }

    @Test fun sairParadoNosCreditosContaComoVisto() {
        say("pause", 2_900_000, at = 0)
        assertTrue(say("stop", 2_900_000, at = 60_000))
        say("pause", 2_870_000, at = 60_000)
        assertFalse(say("stop", 2_870_000, at = 120_000)) // antes dos 80 por cento é só uma pausa
    }

    @Test fun voltarATocarSempreAvisaEEsqueceAPausa() {
        say("pause", 600_000, at = 0)
        assertTrue(say("start", 600_000, at = 60_000))
        assertTrue(say("pause", 600_000, at = 120_000))
    }

    @Test fun outroEpisodioAvisa() {
        say("pause", 600_000, at = 0)
        say("start", 0, at = 50_000, key = "T1:E2")
        assertTrue(say("pause", 600_000, at = 60_000, key = "T1:E2"))
    }

    /** Do player até o servidor do Simkl, que aqui é de mentira. */
    @Test fun oAvisoRepetidoNaoChegaAoServico() {
        val sent = LinkedBlockingQueue<String>()
        // O ID do app vai na sessão, porque quem baixa o código público não tem o shared/tracker-apps.json e o serviço não envia sem ele.
        val prefs = PlatformPrefs(FakeContext()).apply { simklToken = "token-de-teste"; trackerSessions = """{"SIMKL":{"client_id":"app-de-teste"}}""" }
        val trackers = MultiTrackerService(prefs)
        MultiTrackerService::class.java.getDeclaredField("client").apply { isAccessible = true }.set(trackers, OkHttpClient.Builder().addInterceptor { c ->
            sent += c.request().url.encodedPath.substringAfterLast('/')
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("{}".toResponseBody("application/json".toMediaType())).build()
        }.build())
        val library = bare<LibraryRepository>(LibraryRepository::class.java)
        val vm = PlayerProgressViewModel(library, prefs, TraktService(OkHttpClient(), prefs, library, fake(TmdbApiService::class.java) { error(it) }, trackers))
        fun say(action: String) = vm.scrobble(action, 1, "SERIES", 1, 1, 600_000, HOUR)
        say("start"); say("pause")
        // Faz de conta que a pessoa ficou um minuto no outro aparelho.
        val told = PlayerProgressViewModel::class.java.getDeclaredField("told").apply { isAccessible = true }.get(vm)
        ToldPoint::class.java.getDeclaredField("at").apply { isAccessible = true }.let { it.setLong(told, it.getLong(told) - 60_000) }
        say("stop"); say("start")
        assertEquals(listOf("start", "pause", "start"), List(3) { sent.poll(5, TimeUnit.SECONDS) })
    }

    private companion object { const val HOUR = 3_600_000L }
}
