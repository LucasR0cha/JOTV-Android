package com.joabtv.app.data.repository

import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.dao.WatchedEpisodeDao
import com.joabtv.app.data.local.dao.WatchlistDao
import com.joabtv.app.data.local.entity.MovieHistoryEntity
import com.joabtv.app.data.remote.TraktService
import com.joabtv.app.data.sync.HistoryChange
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.bare
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.fake
import com.joabtv.app.data.sync.HistorySyncStremioTest.FakeContext
import com.joabtv.app.data.sync.HistorySyncStremioTest.MemHistory
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import com.joabtv.app.ui.movies.PlayerProgressViewModel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * O toque em Assistir, numa fonte ou num episódio. Nada tocou ainda, então o ponto salvo não pode mudar, nem a hora dele. Entre dois
 * aparelhos vence o mais recente, e a hora nova passaria por cima do que a pessoa viu depois no outro.
 */
class RecordPlaybackTest {
    private val rows = MemHistory()
    private val prefs = PlatformPrefs(FakeContext())
    private val library = LibraryRepository(
        fake(WatchlistDao::class.java) { error(it) }, rows, fake(WatchedEpisodeDao::class.java) { error(it) },
        prefs, bare(Class.forName("com.joabtv.app.data.local.AppDatabase_Impl")),
    )
    private val player = PlayerProgressViewModel(library, prefs, bare(TraktService::class.java))

    private fun saved(type: MediaType, positionMs: Long, lastEpisode: String = "") = MovieHistoryEntity(
        profileId = prefs.profileId.value, tmdbId = ID, type = type.name, title = "Título", posterUrl = "", lastWatchedAt = 1_000,
        positionMs = positionMs, durationMs = HOUR, lastEpisode = lastEpisode, lastSourceUrl = "http://fonte.test/a",
    )

    /** Toca e devolve o que foi avisado à sincronia. */
    private fun tap(type: MediaType, lastEpisode: String = ""): List<HistoryChange> = runBlocking {
        val told = ArrayList<HistoryChange>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) { library.changes.toList(told) }
        library.recordPlayback(MovieItem(ID, "", "Título", "", "", "", "", 0.0, type = type), lastEpisode = lastEpisode)
        yield()
        job.cancel()
        told
    }

    @Test fun oPontoSalvoFicaComAHoraDele() = runBlocking {
        val before = saved(MediaType.MOVIE, 1_800_000)
        rows.upsert(before)
        assertEquals(emptyList<HistoryChange>(), tap(MediaType.MOVIE))
        assertEquals(before, library.getPlayback(ID, "MOVIE"))
    }

    /** Parado no meio, o novo abriria no minuto do anterior. Terminado, o novo já nasceria terminado. */
    @Test fun outroEpisodioNaoHerdaNemApagaOPontoDoAnterior() = runBlocking {
        for (positionMs in listOf(1_800_000L, HOUR)) {
            val before = saved(MediaType.SERIES, positionMs, "T1:E2")
            rows.upsert(before)
            tap(MediaType.SERIES, "T1:E3")
            assertEquals(0L, player.savedPosition(ID, "SERIES", "T1:E3"))
            assertEquals(before, library.getPlayback(ID, "SERIES"))
        }
    }

    @Test fun tituloSemPontoEntraNaLista() = runBlocking {
        tap(MediaType.SERIES, "T1:E1")
        tap(MediaType.SERIES, "T1:E3")
        val row = library.getPlayback(ID, "SERIES")!!
        assertEquals("T1:E3" to 0L, row.lastEpisode to row.positionMs)
    }

    private companion object {
        const val ID = 603
        const val HOUR = 3_600_000L
    }
}
