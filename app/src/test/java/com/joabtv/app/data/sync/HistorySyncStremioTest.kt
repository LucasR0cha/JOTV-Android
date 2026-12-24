package com.joabtv.app.data.sync

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.google.gson.Gson
import com.joabtv.app.data.accounts.Account
import com.joabtv.app.data.accounts.AccountImporter
import com.joabtv.app.data.accounts.NuvioAccountService
import com.joabtv.app.data.accounts.StremioAccountService
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.dao.MovieHistoryDao
import com.joabtv.app.data.local.dao.WatchedEpisodeDao
import com.joabtv.app.data.local.dao.WatchlistDao
import com.joabtv.app.data.local.entity.MovieHistoryEntity
import com.joabtv.app.data.remote.StremioAddonService
import com.joabtv.app.data.remote.TmdbApiService
import com.joabtv.app.data.remote.dto.TmdbFindResponse
import com.joabtv.app.data.repository.LibraryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** O motor de verdade com uma conta Stremio na memória. De mentira são só o Context, o banco, o TMDB e o servidor. */
class HistorySyncStremioTest {
    private val account = ConcurrentHashMap<String, JSONObject>()
    private val calls = java.util.Collections.synchronizedList(ArrayList<String>())

    /** O que o TMDB faz com a busca. Responder a série, responder vazio (título que ele não conhece) ou falhar. */
    @Volatile private var tmdbAnswer: String? = FOUND

    private val context = FakeContext().apply {
        getSharedPreferences("joabtv_accounts", 0).edit().putString("stremio_auth", "CHAVE").putString("stremio_email", "pessoa@example.test").apply()
        getSharedPreferences("joabtv_sync", 0).edit().putBoolean("main.stremio.on", true).apply()
        getSharedPreferences("joabtv_prefs", 0).edit().putString("tmdb_api_key", "chave-de-teste").apply()
    }
    private val prefs = PlatformPrefs(context)
    private val tmdb = fake(TmdbApiService::class.java) { name ->
        if (name != "findByImdb") error(name)
        Gson().fromJson(tmdbAnswer ?: throw java.io.IOException("TMDB fora do ar"), TmdbFindResponse::class.java)
    }
    private val library = LibraryRepository(
        fake(WatchlistDao::class.java) { error(it) }, MemHistory(), fake(WatchedEpisodeDao::class.java) { if (it == "getAll") emptyList<Any>() else error(it) },
        prefs, bare(Class.forName("com.joabtv.app.data.local.AppDatabase_Impl")),
    )
    private val store = SyncStore(context)
    private val ids = SyncIds(store, tmdb, prefs)
    private val stremio = StremioAccountService(context).also { s ->
        val http = OkHttpClient.Builder().addInterceptor { c ->
            val body = Buffer().also { c.request().body!!.writeTo(it) }.readUtf8()
            val out = JSONObject().put("result", answer(c.request().url.pathSegments.last(), JSONObject(body))).toString()
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(out.toResponseBody("application/json".toMediaType())).build()
        }.build()
        StremioAccountService::class.java.getDeclaredField("client").apply { isAccessible = true }.set(s, http)
    }
    private val sync = HistorySync(
        NuvioAccountService(context), stremio, library, AccountImporter(prefs, tmdb, library, bare(StremioAddonService::class.java), ids), ids, store, prefs,
    )

    private fun answer(method: String, body: JSONObject): Any {
        calls += method
        return when (method) {
            "datastoreMeta" -> JSONArray(account.map { (id, o) -> JSONArray().put(id).put(Instant.parse(o.getString("_mtime")).toEpochMilli()) })
            "datastoreGet" -> {
                val asked = body.optJSONArray("ids")?.let { a -> (0 until a.length()).map(a::getString) }
                JSONArray(account.filterKeys { body.optBoolean("all") || it in asked.orEmpty() }.values)
            }
            "datastorePut" -> body.getJSONArray("changes").let { c -> (0 until c.length()).map(c::getJSONObject).forEach { account[it.getString("_id")] = it }; JSONObject() }
            else -> error(method)
        }
    }

    private suspend fun until(what: String, seconds: Int = 20, ok: suspend () -> Boolean) {
        repeat(seconds * 20) { if (ok()) return; delay(50) }
        throw AssertionError("não aconteceu em $seconds s. $what")
    }

    /** Pede uma rodada com a conta e espera ela acabar. */
    private suspend fun round(ask: () -> Unit = { sync.syncNow(Account.STREMIO) }) {
        val before = store.lastOk("main", "stremio")
        delay(5)
        ask()
        until("a rodada terminar") { store.lastOk("main", "stremio") > before }
    }

    private suspend fun here() = library.getPlayback(SERIES, "SERIES", "main")?.positionMs

    private suspend fun save(positionMs: Long, stopped: Boolean) =
        library.saveProgress(SERIES, "SERIES", "Série", "", positionMs, 2_700_000, "T1:E1", "https://fonte.test/v.mkv", "Addon", "main", stopped)

    @Test fun tituloQueOTmdbNaoRespondeuVoltaNaProximaPuxada() = runBlocking {
        account[IMDB] = item(637_000)
        tmdbAnswer = null
        round()
        assertNull(here())
        tmdbAnswer = FOUND
        round()
        assertEquals(637_000L, here())
    }

    @Test fun tituloQueOTmdbNaoConheceNaoEBaixadoDeNovo() = runBlocking {
        account[IMDB] = item(637_000)
        tmdbAnswer = """{"movie_results":[],"tv_results":[]}"""
        round()
        val downloads = calls.count { it == "datastoreGet" }
        round()
        round()
        assertEquals(downloads, calls.count { it == "datastoreGet" })
    }

    @Test fun pontoDeQuemParouSobeSemOPisoDeQuemEstaTocando() = runBlocking {
        ids.remember(IMDB, true, SERIES)
        sync.start()
        round()
        // O envio logo antes é o que segura o próximo por 45 s quando a pessoa ainda está tocando.
        round { sync.onBackground() }
        save(600_000, stopped = false)
        delay(3_000)
        assertTrue("tocando, o envio espera", account.isEmpty())
        save(637_000, stopped = true)
        until("o ponto da pausa subir") { account[IMDB]?.getJSONObject("state")?.getLong("timeOffset") == 637_000L }
    }

    private fun item(positionMs: Long): JSONObject = Instant.now().toString().let { now ->
        JSONObject("""{"_id":"$IMDB","type":"series","name":"Série","poster":"https://img.test/p.jpg","_ctime":"$now","_mtime":"$now",
            "state":{"lastWatched":"$now","timeOffset":$positionMs,"duration":2700000,"video_id":"$IMDB:1:1","season":1,"episode":1}}""")
    }

    internal class MemHistory : MovieHistoryDao {
        private val rows = ConcurrentHashMap<String, MovieHistoryEntity>()
        private fun key(p: String, id: Int, t: String) = "$p|$t|$id"
        override fun getAll(profileId: String): Flow<List<MovieHistoryEntity>> = flowOf(rows.values.filter { it.profileId == profileId })
        override fun getWatchedMovies(profileId: String): Flow<List<Int>> = flowOf(emptyList())
        override suspend fun get(profileId: String, tmdbId: Int, type: String) = rows[key(profileId, tmdbId, type)]
        override suspend fun upsert(entity: MovieHistoryEntity) { rows[key(entity.profileId, entity.tmdbId, entity.type)] = entity }
        override suspend fun delete(profileId: String, tmdbId: Int, type: String) { rows.remove(key(profileId, tmdbId, type)) }
        override suspend fun clear(profileId: String) { rows.values.removeAll { it.profileId == profileId } }
        override suspend fun allOf(profileId: String) = rows.values.filter { it.profileId == profileId }
    }

    internal class FakeContext : ContextWrapper(null) {
        private val all = ConcurrentHashMap<String, SharedPreferences>()
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = all.getOrPut(name) { MemPrefs() }
        override fun getApplicationContext() = this
    }

    private class MemPrefs : SharedPreferences {
        private val m = ConcurrentHashMap<String, Any>()
        override fun getAll(): MutableMap<String, *> = HashMap(m)
        override fun getString(k: String, d: String?) = m[k] as? String ?: d
        @Suppress("UNCHECKED_CAST") override fun getStringSet(k: String, d: MutableSet<String>?) = m[k] as? MutableSet<String> ?: d
        override fun getInt(k: String, d: Int) = m[k] as? Int ?: d
        override fun getLong(k: String, d: Long) = m[k] as? Long ?: d
        override fun getFloat(k: String, d: Float) = m[k] as? Float ?: d
        override fun getBoolean(k: String, d: Boolean) = m[k] as? Boolean ?: d
        override fun contains(k: String) = m.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val put = LinkedHashMap<String, Any?>()
            private var wipe = false
            private fun set(k: String, v: Any?) = apply { put[k] = v }
            override fun putString(k: String, v: String?) = set(k, v)
            override fun putStringSet(k: String, v: MutableSet<String>?) = set(k, v)
            override fun putInt(k: String, v: Int) = set(k, v)
            override fun putLong(k: String, v: Long) = set(k, v)
            override fun putFloat(k: String, v: Float) = set(k, v)
            override fun putBoolean(k: String, v: Boolean) = set(k, v)
            override fun remove(k: String) = set(k, null)
            override fun clear() = apply { wipe = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { synchronized(m) { if (wipe) m.clear(); put.forEach { (k, v) -> if (v == null) m.remove(k) else m[k] = v } } }
        }
    }

    internal companion object {
        const val SERIES = 900001
        const val IMDB = "tt9000001"
        const val FOUND = """{"movie_results":[],"tv_results":[{"id":900001,"name":"Série","poster_path":"/p.jpg"}]}"""

        @Suppress("UNCHECKED_CAST")
        fun <T> fake(type: Class<T>, answer: (String) -> Any?): T =
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, _ -> answer(m.name) } as T

        /** Objeto sem passar pelo construtor, para o que estes caminhos não usam. */
        @Suppress("UNCHECKED_CAST")
        fun <T> bare(type: Class<*>): T {
            val unsafe = Class.forName("sun.misc.Unsafe")
            val instance = unsafe.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
            return unsafe.getMethod("allocateInstance", Class::class.java).invoke(instance, type) as T
        }
    }
}
