package com.joabtv.app.data.remote

import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.dao.WatchedEpisodeDao
import com.joabtv.app.data.local.dao.WatchlistDao
import com.joabtv.app.data.local.entity.WatchlistEntity
import com.joabtv.app.data.remote.dto.TmdbEpisodeDto
import com.joabtv.app.data.remote.dto.TmdbSeasonDto
import com.joabtv.app.data.remote.dto.TmdbSeriesDetailDto
import com.joabtv.app.data.repository.LibraryRepository
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.bare
import com.joabtv.app.data.sync.HistorySyncStremioTest.Companion.fake
import com.joabtv.app.data.sync.HistorySyncStremioTest.FakeContext
import com.joabtv.app.data.sync.HistorySyncStremioTest.MemHistory
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import java.lang.reflect.Proxy

/**
 * A puxada do WeTrakr inteira. De mentira são só o Context, o banco, o TMDB e o servidor. A regra é a mesma de
 * tests/trackers-contract.test.cjs e de roku/tests/wetrakr.brs. O 404 do TMDB é resposta, e a falha dele fica para a próxima sincronia.
 */
class TrackerSyncServiceTest {
    private var tmdbDown = false
    private val pages = HashMap<String, String>()
    /** O que a pessoa faz enquanto o servidor responde a renovação do token. */
    private var duringRefresh = {}
    private val saved = ArrayList<WatchlistEntity>()

    private val prefs = PlatformPrefs(FakeContext().apply {
        getSharedPreferences("joabtv_prefs", 0).edit().putString("tmdb_api_key", "chave-de-teste").apply()
    }).apply {
        wetrakrKey = "token-de-teste"
        trackerSessions = """{"WETRAKR":{"client_id":"app-de-teste"}}"""
    }

    private val tmdb = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TmdbApiService::class.java)) { _, m, args ->
        when {
            tmdbDown -> throw http(503)
            m.name == "getMovieDetail" || args[0] == UNKNOWN -> throw http(404)
            m.name == "getSeriesDetail" -> TmdbSeriesDetailDto(args[0] as Int, "Série", posterPath = "/p.jpg")
            args[1] != 1 -> throw http(404) // a série existe, a temporada não
            else -> TmdbSeasonDto(1, listOf(TmdbEpisodeDto(episodeNumber = 2, seasonNumber = 1, runtime = 50)))
        }
    } as TmdbApiService

    private val library = LibraryRepository(
        object : WatchlistDao {
            override fun getAll(profileId: String) = flowOf(saved.toList())
            override fun isSaved(profileId: String, tmdbId: Int, type: String) = flowOf(saved.any { it.tmdbId == tmdbId && it.type == type })
            override suspend fun add(entity: WatchlistEntity) { saved += entity }
            override suspend fun remove(profileId: String, tmdbId: Int, type: String) = Unit
            override suspend fun fillPoster(profileId: String, tmdbId: Int, type: String, url: String) = Unit
            override suspend fun dropProfile(profileId: String) = Unit
        },
        MemHistory(), fake(WatchedEpisodeDao::class.java) { if (it == "getAll") emptyList<Any>() else error(it) },
        prefs, bare(Class.forName("com.joabtv.app.data.local.AppDatabase_Impl")),
    )

    private val trackers = MultiTrackerService(prefs).also { t ->
        val http = OkHttpClient.Builder().addInterceptor { c ->
            if (c.request().url.encodedPath == REFRESH) duringRefresh()
            val body = pages[c.request().url.encodedPath.substringAfterLast("/sync/")] ?: "[]"
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        MultiTrackerService::class.java.getDeclaredField("client").apply { isAccessible = true }.set(t, http)
    }
    private val service = TrackerSyncService(trackers, prefs, library, tmdb)

    private suspend fun sync() = service.sync(TrackerProvider.WETRAKR)
    private fun mark(section: String) = trackers.syncMark(TrackerProvider.WETRAKR, section)
    private suspend fun point(show: Int) = library.getPlayback(show, "SERIES", "main")?.positionMs

    @Test fun tituloQueOTmdbNaoConheceNaoTravaAPuxada() = runBlocking {
        pages["last_activities"] = """{"movies":{"last_playback_at":"$AT"},"episodes":{"last_playback_at":"$AT"}}"""
        pages["tracking/playing/movies"] = """[{"type":"movie","title":"Filme","ids":{"tmdb":$UNKNOWN},$PLAYBACK}]"""
        pages["tracking/playing/episodes"] = "[${episode(UNKNOWN)},${episode(OTHER, season = 9)},${episode(KNOWN)}]"
        assertTrue(sync())
        assertEquals(720_000L, point(KNOWN)) // 24 por cento de 50 minutos
        assertNull(point(OTHER))
        assertNotEquals("", mark("playing"))
    }

    @Test fun falhaDoTmdbFicaParaAProximaSincronia() = runBlocking {
        pages["last_activities"] = """{"episodes":{"last_playback_at":"$AT"}}"""
        pages["tracking/playing/episodes"] = "[${episode(KNOWN)}]"
        tmdbDown = true
        assertFalse(sync())
        assertEquals("", mark("playing"))
        tmdbDown = false
        assertTrue(sync())
        assertEquals(720_000L, point(KNOWN))
        assertNotEquals("", mark("playing"))
    }

    @Test fun listaComTituloQueOTmdbNaoConheceTrazOResto() = runBlocking {
        pages["last_activities"] = """{"shows":{"last_tracking_planning_at":"$AT"}}"""
        pages["tracking/planning/shows"] = """[{"title":"Sumida","ids":{"tmdb":$UNKNOWN}},{"title":"Série","ids":{"tmdb":$KNOWN}}]"""
        assertTrue(sync())
        assertEquals(listOf(KNOWN), saved.map { it.tmdbId })
        assertNotEquals("", mark("list"))
    }

    private fun expiring() {
        prefs.trackerSessions = """{"WETRAKR":{"client_id":"app-de-teste","refresh_token":"r1","expires_at":1,"sync":{"list":"carimbo"}}}"""
        pages[REFRESH] = """{"access_token":"novo","expires_in":604800,"new_refresh_token":"r2"}"""
    }

    @Test fun renovacaoComTrocaDePerfilNoMeioFicaNoPerfilQuePediu() = runBlocking {
        val other = prefs.addProfile("Outro", kids = false)!!.id
        expiring()
        duringRefresh = { prefs.selectProfile(other) }
        assertFalse(sync())
        assertEquals("", prefs.wetrakrKey)
        assertEquals("{}", prefs.trackerSessions)
        prefs.selectProfile("main")
        assertEquals("novo", prefs.wetrakrKey)
        val session = org.json.JSONObject(prefs.trackerSessions).getJSONObject("WETRAKR")
        assertEquals("r2", session.getString("refresh_token"))
        assertEquals("app-de-teste", session.getString("client_id"))
        assertEquals("carimbo", mark("list"))
    }

    @Test fun contaQueSaiuNoMeioDaRenovacaoNaoVolta() = runBlocking {
        expiring()
        duringRefresh = { duringRefresh = {}; trackers.disconnect(TrackerProvider.WETRAKR) }
        assertFalse(sync())
        assertEquals("", prefs.wetrakrKey)
        assertEquals("{}", prefs.trackerSessions)
    }

    private fun episode(show: Int, season: Int = 1) =
        """{"type":"episode","season_number":$season,"number":2,"show":{"title":"Série","ids":{"tmdb":$show}},$PLAYBACK}"""

    private companion object {
        const val KNOWN = 1
        const val OTHER = 2
        const val UNKNOWN = 404
        const val REFRESH = "/oauth/token/refresh"
        const val AT = "2026-12-24T10:00:00Z"
        const val PLAYBACK = """"playback":{"progress_percent":24,"tracked_at":"2026-12-24T09:00:00Z"}"""

        fun http(code: Int) = HttpException(retrofit2.Response.error<Any>(code, "".toResponseBody()))
    }
}
