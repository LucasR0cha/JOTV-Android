package com.joabtv.app.data.remote

import com.joabtv.app.data.local.entity.MovieHistoryEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O mesmo caso do eco em tests/trackers-contract.test.cjs da versão web. */
class TrackerEchoTest {
    private fun here(positionMs: Long = 637_300, durationMs: Long = 2_700_000, episode: String = "T1:E1", type: String = "SERIES") =
        MovieHistoryEntity(profileId = "main", tmdbId = 1, type = type, title = "", posterUrl = "", lastWatchedAt = 1, positionMs = positionMs, durationMs = durationMs, lastEpisode = episode)

    private fun row(progress: Double, positionMs: Long = 0, series: Boolean = true, episode: Int = 1) =
        TrackerRemoteItem(1, series, "", season = if (series) 1 else 0, episode = if (series) episode else 0, progress = progress, positionMs = positionMs, changedAt = 2)

    // 10:37 de 45 minutos é 23,6 por cento, e o serviço devolve 24.
    @Test fun avisoDoProprioAppEmPorcentagemContaComoEco() {
        assertTrue(trackerEcho(here(), row(24.0)))
        assertTrue(trackerEcho(here(), row(23.0)))
        assertTrue(trackerEcho(here(episode = "", type = "MOVIE"), row(24.0, series = false)))
    }

    @Test fun pontoLongeOuOutroEpisodioNaoContaComoEco() {
        assertFalse(trackerEcho(here(), row(26.0)))
        assertFalse(trackerEcho(here(), row(20.0)))
        assertFalse(trackerEcho(here(), row(24.0, episode = 2)))
    }

    @Test fun servicoComPosicaoExataNaoContaComoEco() = assertFalse(trackerEcho(here(), row(24.0, positionMs = 640_000)))

    @Test fun semDuracaoLocalNaoContaComoEco() = assertFalse(trackerEcho(here(positionMs = 0, durationMs = 0), row(0.0)))
}
