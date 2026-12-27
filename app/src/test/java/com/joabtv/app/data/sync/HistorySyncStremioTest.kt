package com.joabtv.app.data.sync

import android.content.ContextWrapper
import android.content.SharedPreferences
import com.google.gson.Gson
import com.joabtv.app.data.accounts.Account
import com.joabtv.app.data.accounts.AccountImporter
import com.joabtv.app.data.accounts.NuvioAccountService
import com.joabtv.app.data.accounts.NuvioProfile
import com.joabtv.app.data.accounts.NuvioSession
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

    /** Acontece no meio de um pedido, antes de o servidor responder. Serve para trocar de conta com a rodada andando. */
    @Volatile private var midway: ((method: String, body: JSONObject) -> Unit)? = null

    /** O que o TMDB faz com a busca. Responder a série, responder vazio (título que ele não conhece) ou falhar. */
    @Volatile private var tmdbAnswer: String? = FOUND

    private val context = FakeContext().apply {
        getSharedPreferences("joabtv_accounts", 0).edit().putString("stremio_auth", "CHAVE").putString("stremio_email", "pessoa@example.test")
            .putString("nuvio_session", nuvioSession("TOKEN-A", "pessoa@example.test")).putLong("nuvio_since", 1L).apply()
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
        serve(s) { path, body, _ ->
            val method = path.last()
            midway?.invoke(method, body)
            if (refused != null && body.optString("authKey") == refused) 200 to """{"error":{"code":1,"message":"Session does not exist"}}"""
            else 200 to JSONObject().put("result", answer(method, body)).toString()
        }
    }
    @Volatile private var refused: String? = null

    /** Pedidos que chegaram ao servidor da Nuvio, com o token que veio em cada um. */
    private val nuvioCalls = java.util.Collections.synchronizedList(ArrayList<Pair<String, String>>())
    @Volatile private var nuvioAnswer: (method: String, token: String) -> Pair<Int, String> = { _, _ -> 200 to "[]" }
    private val nuvio = NuvioAccountService(context).also { s ->
        serve(s) { path, _, token -> nuvioCalls += path.last() to token; nuvioAnswer(path.last(), token) }
    }
    private val sync = HistorySync(
        nuvio, stremio, library, AccountImporter(prefs, tmdb, library, bare(StremioAddonService::class.java), ids), ids, store, prefs,
    )

    private fun answer(method: String, body: JSONObject): Any {
        calls += method
        return when (method) {
            "datastoreMeta" -> JSONArray(account.map { (id, o) -> JSONArray().put(id).put(Instant.parse(o.getString("_mtime")).toEpochMilli()) })
            "datastoreGet" -> {
                val asked = body.optJSONArray("ids")?.let { a -> (0 until a.length()).map(a::getString) }
                JSONArray(account.filterKeys { body.optBoolean("all") || it in asked.orEmpty() }.values)
            }
            "login" -> JSONObject("""{"authKey":"CHAVE-B","user":{"email":"outra@example.test"}}""")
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

    /** Entra em outra conta Stremio na hora em que o servidor recebe o primeiro pedido [at]. */
    private fun switchAt(at: String) {
        midway = { method, _ -> if (method == at) { midway = null; runBlocking { stremio.login("outra@example.test", "x").getOrThrow() } } }
    }

    @Test fun trocarDeContaNoMeioDaLeituraNaoTrazOHistoricoDaOutra() = runBlocking {
        account[IMDB] = item(637_000)
        switchAt("datastoreGet")
        sync.syncNow(Account.STREMIO)
        until("a conta nova ser barrada") { store.enabled("main", "stremio") == null }
        delay(300)
        assertNull("o ponto da conta antiga não entra no perfil", here())
        assertEquals("nada sobe para a conta nova", 0, calls.count { it == "datastorePut" })
        assertEquals("outra@example.test", stremio.session.value?.email)
    }

    @Test fun trocarDeContaAntesDoEnvioNaoMandaOHistoricoParaAOutra() = runBlocking {
        ids.remember(IMDB, true, SERIES)
        round()
        save(600_000, stopped = true)
        store.addProgress("main", "stremio", "SERIES|$SERIES", System.currentTimeMillis())
        switchAt("datastoreMeta")
        sync.syncNow(Account.STREMIO)
        until("a conta nova ser barrada") { store.enabled("main", "stremio") == null }
        delay(300)
        assertTrue("nada sobe para a conta nova", account.isEmpty())
    }

    @Test fun desligarNoMeioDaLeituraNaoGravaNada() = runBlocking {
        account[IMDB] = item(637_000)
        midway = { method, _ -> if (method == "datastoreGet") { midway = null; sync.setEnabled(Account.STREMIO, false) } }
        sync.syncNow(Account.STREMIO)
        until("o servidor responder") { calls.contains("datastoreGet") }
        delay(500)
        assertNull(here())
        assertEquals(HistorySync.State.OFF, sync.status.value.getValue(Account.STREMIO).state)
    }

    @Test fun recusaDaChaveAntigaNaoDerrubaAContaNova() = runBlocking {
        refused = "CHAVE"
        switchAt("datastoreMeta")
        assertTrue(stremio.libraryMeta().isFailure)
        assertEquals("CHAVE-B", stremio.session.value?.authKey)
        refused = "CHAVE-B"
        assertTrue(stremio.libraryMeta().isFailure)
        assertNull("a recusa da própria chave derruba", stremio.session.value)
    }

    private fun enterNuvio(token: String, email: String) {
        val s = NuvioSession("https://nuvio.test", "PUBLICA", token, "R-$token", Long.MAX_VALUE, email)
        NuvioAccountService::class.java.getDeclaredMethod("save", NuvioSession::class.java, Boolean::class.java).apply { isAccessible = true }.invoke(nuvio, s, true)
    }

    private val rowsOut = (1..SyncPlan.BATCH + 1).map { PushRow("tmdb:$it", false, 0, 0, 60_000, 600_000, 1L, null) }
    private val main = NuvioProfile(1, "Principal", false)

    @Test fun envioRecusadoNaoSeRepeteNaContaNovaDaNuvio() = runBlocking {
        nuvioAnswer = { method, token ->
            if (method == "sync_push_watch_progress" && token == "TOKEN-A") { enterNuvio("TOKEN-B", "outra@example.test"); 401 to "" } else 200 to "[]"
        }
        assertTrue(nuvio.pushProgress(main, rowsOut.take(1), null).isFailure)
        assertEquals("só o pedido da conta antiga", listOf("sync_push_watch_progress" to "TOKEN-A"), nuvioCalls.toList())
        assertEquals("TOKEN-B", nuvio.session.value?.access)
    }

    @Test fun segundoLoteNaoVaiParaAContaNovaDaNuvio() = runBlocking {
        nuvioAnswer = { _, token -> if (token == "TOKEN-A") enterNuvio("TOKEN-B", "outra@example.test"); 200 to "[]" }
        assertTrue(nuvio.pushProgress(main, rowsOut, null).isFailure)
        assertEquals(listOf("TOKEN-A"), nuvioCalls.map { it.second })
    }

    @Test fun renovacaoAtrasadaNaoVoltaAContaAntigaDaNuvio() = runBlocking {
        nuvioAnswer = { method, token ->
            when {
                method == "token" -> { enterNuvio("TOKEN-B", "outra@example.test"); 200 to """{"access_token":"TOKEN-A2","refresh_token":"R2","expires_in":3600}""" }
                token == "TOKEN-A" -> 401 to ""
                else -> 200 to "[]"
            }
        }
        assertTrue(nuvio.progressRows(main).isFailure)
        assertEquals("TOKEN-B", nuvio.session.value?.access)
        assertEquals("outra@example.test", nuvio.session.value?.email)
    }

    @Test fun tokenVencidoAntesDaHoraRenovaUmaVezESegue() = runBlocking {
        nuvioAnswer = { method, token ->
            when {
                method == "token" -> 200 to """{"access_token":"TOKEN-A2","refresh_token":"R2","expires_in":3600}"""
                token == "TOKEN-A" -> 401 to ""
                else -> 200 to "[]"
            }
        }
        assertEquals(0, nuvio.progressRows(main).getOrThrow().size)
        assertEquals(1, nuvioCalls.count { it.first == "token" })
        assertEquals("TOKEN-A2", nuvio.session.value?.access)
    }

    @Test fun idZeroNaoETitulo() {
        assertNull(ids.tmdbFor("tmdb:0", true))
        assertEquals(7, ids.tmdbFor("tmdb:7:1:2", true))
    }

    /** Troca o cliente de rede do serviço por um servidor de mentira que recebe o caminho, o corpo e o token do pedido. */
    private fun serve(service: Any, reply: (List<String>, JSONObject, String) -> Pair<Int, String>) {
        val http = OkHttpClient.Builder().addInterceptor { c ->
            val body = Buffer().also { b -> c.request().body?.writeTo(b) }.readUtf8()
            val (code, text) = reply(c.request().url.pathSegments, JSONObject(body.ifBlank { "{}" }), c.request().header("Authorization").orEmpty().removePrefix("Bearer "))
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(code).message("R").body(text.toResponseBody("application/json".toMediaType())).build()
        }.build()
        service.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(service, http)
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

        fun nuvioSession(token: String, email: String): String =
            JSONObject().put("s", "https://nuvio.test").put("k", "PUBLICA").put("a", token).put("r", "R-$token").put("x", Long.MAX_VALUE).put("e", email).toString()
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
