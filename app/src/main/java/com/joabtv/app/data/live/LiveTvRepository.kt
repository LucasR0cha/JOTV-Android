package com.joabtv.app.data.live

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * TV ao vivo. Guarda as fontes (listas M3U e contas Xtream), baixa os canais e o guia e lembra
 * favoritos e recentes. Canais e guia ficam em arquivo por 12 h, a tela abre sem esperar a rede.
 */
@Singleton
class LiveTvRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val platformPrefs: com.joabtv.app.data.local.PlatformPrefs,
    private val addons: com.joabtv.app.data.remote.StremioAddonService,
) {
    data class State(
        val sources: List<LiveSource> = emptyList(),
        val channels: List<LiveChannel> = emptyList(),
        val epg: Map<String, List<LiveProgram>> = emptyMap(),
        val favorites: Set<String> = emptySet(),
        val recents: List<String> = emptyList(),
        val loading: Boolean = false,
        val epgLoading: Boolean = false,
        val error: String? = null,
        val accounts: Map<String, XtreamAccount> = emptyMap(),
        /** Aba "Ao vivo" na barra de baixo. */
        val showInBar: Boolean = true,
    ) {
        /** Alguma fonte com canais. Só um guia EPG avulso não conta. */
        val hasSources get() = sources.any { it.type != LiveSourceType.EPG }
    }

    private val prefs = context.getSharedPreferences("joabtv_live", Context.MODE_PRIVATE)

    /**
     * Chave no espaço do perfil ativo (ou do perfil cujas fontes ele usa). Os arquivos de canais em filesDir/live
     * seguem pelo id da fonte, que a cópia mantém, então são cache comum e não precisam do perfil no nome.
     */
    private fun k(key: String) = platformPrefs.categoryKey(com.joabtv.app.data.local.ProfileCategory.LIVE, key)
    private val dir = File(context.filesDir, "live").apply { mkdirs() }
    private val client = com.joabtv.app.data.remote.AppDns.mediaClient.newBuilder()
        .callTimeout(90, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    private val discoveryLock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var addonSignature = ""
    private var discoveredAt = 0L
    /** Hora da última atualização da grade de eventos de cada fonte de addon (vem do arquivo de canais). */
    private val eventsAtBySource = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Canais cuja programação veio do próprio addon. O XMLTV não grava por cima deles (ver XmltvParser.fill). */
    private val addonGuided: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val guideTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val guidePending = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val guidePermits = kotlinx.coroutines.sync.Semaphore(4)
    private val guideClient = client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
    /** Página do guia nativo, que traz a programação de muitos canais e demora mais que o meta de um canal só. */
    private val nativeClient = client.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    private val nativeAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val nativeOk = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val nativePending = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    /** Logos que o meta do canal trouxe e o catálogo não. Ficam em arquivo, porque o arquivo dos canais não os tem. */
    private val logoOverlay = java.util.concurrent.ConcurrentHashMap<String, String>().also { map ->
        runCatching {
            val f = File(dir, "logos.json")
            if (f.exists()) JSONObject(f.readText()).let { o -> o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { v -> map[k] = v } } }
        }
    }
    private val pendingLogos = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var logoJob: Job? = null

    private val _state = MutableStateFlow(
        State(
            sources = readSources(),
            favorites = prefs.getStringSet(k("favorites"), emptySet()).orEmpty(),
            recents = prefs.getString(k("recents"), "").orEmpty().split('\n').filter { it.isNotBlank() },
            showInBar = prefs.getBoolean(k("show_in_bar"), true),
        )
    )
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        // Abre com o que estava em arquivo. A atualização pela rede vem quando a tela pede.
        val s = _state.value.sources.filter { it.enabled }
        val chans = s.flatMap { readChannels(it.id)?.first.orEmpty() }
        _state.update { it.copy(channels = chans, epg = readEpg()?.first.orEmpty()) }
        scope.launch { platformPrefs.addons.collectLatest { discoverAddons(false) } }
        // Outro perfil (ou vínculo novo) traz outras fontes, favoritos e recentes.
        platformPrefs.onProfileDataChanged {
            val sources = readSources()
            addonSignature = ""
            addonGuided.clear()
            _state.value = State(
                sources = sources,
                channels = sources.filter { it.enabled }.flatMap { readChannels(it.id)?.first.orEmpty() },
                epg = readEpg()?.first.orEmpty(),
                favorites = prefs.getStringSet(k("favorites"), emptySet()).orEmpty(),
                recents = prefs.getString(k("recents"), "").orEmpty().split('\n').filter { it.isNotBlank() },
                showInBar = prefs.getBoolean(k("show_in_bar"), true),
            )
        }
    }

    private suspend fun discoverAddons(force: Boolean) = discoveryLock.withLock {
        val key = k("sources")
        val active = platformPrefs.stremioAddonList()
        val sig = active.joinToString("|")
        if (!force && sig == addonSignature && System.currentTimeMillis() - discoveredAt < TTL) return@withLock
        var failed = false
        val found = coroutineScope {
            active.map { url -> async {
                val old = _state.value.sources.firstOrNull { it.type == LiveSourceType.ADDON && it.url == url }
                val manifest = addons.getManifest(url) ?: run { failed = true; return@async old }
                if (manifest.tvCatalogs.isEmpty()) return@async null
                val id = "a" + java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(10).joinToString("") { "%02x".format(it) }
                LiveSource(id, manifest.name, LiveSourceType.ADDON, url = url, enabled = old?.enabled ?: (id !in prefs.getStringSet(k("addon_off"), emptySet()).orEmpty()), catalogs = manifest.tvCatalogs)
            } }.awaitAll().filterNotNull()
        }
        // Outro perfil abriu enquanto os addons respondiam. O que veio é do perfil de antes.
        if (key != k("sources")) return@withLock
        addonSignature = sig
        discoveredAt = if (failed) System.currentTimeMillis() - TTL + 60_000 else System.currentTimeMillis()
        val current = _state.value
        writeSources(current.sources.filter { it.type != LiveSourceType.ADDON } + found)
        val allowed = _state.value.sources.filter { it.enabled }.map { it.id }.toSet()
        _state.update { it.copy(channels = it.channels.filter { c -> c.sourceId in allowed }) }
    }

    // ── Fontes ──────────────────────────────────────────────────────────────────

    fun addM3u(name: String, url: String, epgUrl: String): LiveSource {
        val src = LiveSource(newId(), name.trim().ifBlank { hostOf(url) }, LiveSourceType.M3U, url = url.trim(), epgUrl = epgUrl.trim())
        writeSources(_state.value.sources + src)
        return src
    }

    /** Guia EPG avulso (XMLTV). Vale para os canais de todas as fontes, inclusive os de addon que não têm guia próprio. */
    fun addEpg(name: String, url: String): LiveSource {
        // O mesmo endereço de novo devolve o guia que já existe, sem repetir.
        _state.value.sources.firstOrNull { it.type == LiveSourceType.EPG && it.url.equals(url.trim(), true) }?.let { return it }
        val src = LiveSource(newId(), name.trim().ifBlank { hostOf(url) }, LiveSourceType.EPG, url = url.trim())
        writeSources(_state.value.sources + src)
        return src
    }

    /** Confere a conta no servidor antes de guardar. Ela entra no perfil que pediu, mesmo que outro abra enquanto o servidor responde. */
    suspend fun addXtream(name: String, server: String, user: String, pass: String, epgUrl: String = ""): Result<LiveSource> = withContext(Dispatchers.IO) {
        val base = normalizeServer(server) ?: return@withContext Result.failure(IllegalArgumentException("Endereço do servidor inválido"))
        val key = k("sources")
        val acc = getText("$base/player_api.php?username=${enc(user)}&password=${enc(pass)}")?.let(XtreamParser::account)
            ?: return@withContext Result.failure(IllegalStateException("Servidor não aceitou usuário e senha"))
        val src = LiveSource(newId(), name.trim().ifBlank { hostOf(base) }, LiveSourceType.XTREAM, server = base, user = user.trim(), pass = pass, epgUrl = epgUrl.trim())
        writeSources(readSources(key) + src, key)
        if (key == k("sources")) _state.update { it.copy(accounts = it.accounts + (src.id to acc)) }
        Result.success(src)
    }

    fun setEnabled(id: String, on: Boolean) {
        if (_state.value.sources.any { it.id == id && it.type == LiveSourceType.ADDON }) {
            val off = prefs.getStringSet(k("addon_off"), emptySet()).orEmpty().toMutableSet()
            if (on) off.remove(id) else off.add(id)
            prefs.edit().putStringSet(k("addon_off"), off).apply()
        }
        writeSources(_state.value.sources.map { if (it.id == id) it.copy(enabled = on) else it })
        val s = _state.value.sources.filter { it.enabled }
        _state.update { st -> st.copy(channels = s.flatMap { readChannels(it.id)?.first.orEmpty() }) }
    }

    fun remove(id: String) {
        writeSources(_state.value.sources.filterNot { it.id == id })
        // Fonte copiada para outro perfil tem o mesmo id e usa o mesmo arquivo de canais.
        val elsewhere = platformPrefs.profiles.value.any { p ->
            prefs.getString(platformPrefs.categoryKey(com.joabtv.app.data.local.ProfileCategory.LIVE, "sources", p.id), "").orEmpty().contains("\"$id\"")
        }
        if (!elsewhere) File(dir, "ch_$id.json").delete()
        _state.update { st -> st.copy(channels = st.channels.filterNot { it.sourceId == id }, accounts = st.accounts - id) }
    }

    fun setShowInBar(on: Boolean) {
        prefs.edit().putBoolean(k("show_in_bar"), on).apply()
        _state.update { it.copy(showInBar = on) }
    }

    // ── Canais e guia ───────────────────────────────────────────────────────────

    /** Atualiza canais (e depois o guia). [force] ignora o arquivo de 12 h. */
    suspend fun refresh(force: Boolean = false) = lock.withLock {
        withContext(Dispatchers.IO) {
            val key = k("sources")
            _state.update { it.copy(loading = true, error = null) }
            discoverAddons(force)
            val sources = _state.value.sources.filter { it.enabled }
            if (sources.isEmpty()) { _state.update { it.copy(channels = emptyList(), loading = false, error = null) }; return@withContext }
            _state.update { it.copy(loading = true, error = null) }
            val errors = mutableListOf<String>()
            val epgUrls = LinkedHashSet<String>()
            val all = ArrayList<LiveChannel>()
            for (s in sources) {
                val cached = readChannels(s.id)
                val fresh = cached != null && System.currentTimeMillis() - cached.third < TTL
                // A grade de eventos (jogos, lutas) muda de hora em hora, então o catálogo dela se atualiza antes das 12 h dos canais.
                val events = if (s.type == LiveSourceType.ADDON) s.catalogs.filter { EVENT_CATALOG.containsMatchIn("${it.name} ${it.id}") } else emptyList()
                val (chans, urls) = if (!force && fresh && cached != null && events.isNotEmpty() &&
                    System.currentTimeMillis() - (eventsAtBySource[s.id] ?: cached.third) >= EVENT_TTL) refreshEvents(s, cached, events)
                else if (!force && fresh) cached!!.first to cached.second
                // Fonte removida durante a busca não ganha o arquivo de volta, que numa conta Xtream leva a senha no endereço dos canais.
                else runCatching { fetch(s) }.getOrNull()?.also { (c, u) -> if (readSources(key).any { it.id == s.id }) writeChannels(s.id, c, u) } ?: run {
                    errors += s.name
                    (cached?.first.orEmpty()) to (cached?.second.orEmpty())
                }
                all += withLogos(chans)
                epgUrls += urls
                if (s.epgUrl.startsWith("http", true)) epgUrls += s.epgUrl
            }
            // Outro perfil abriu no meio. Os canais são do perfil de antes, e o estado já é o do novo.
            if (key != k("sources")) { _state.update { it.copy(loading = false) }; return@withContext }
            // Vale a lista de fontes de agora. A que saiu ou foi desligada durante a busca não volta, e a que foi ligada traz o que tem salvo.
            val got = all.groupBy { it.sourceId }
            val shown = _state.value.sources.filter { it.enabled }.flatMap { s ->
                if (sources.any { it.id == s.id }) got[s.id].orEmpty() else readChannels(s.id)?.first.orEmpty()
            }
            _state.update {
                it.copy(
                    channels = shown, loading = false,
                    error = if (errors.isEmpty()) null else "Não deu para atualizar ${errors.joinToString(", ")}. Mostrando o que estava salvo.",
                )
            }
            refreshEpg(shown, epgUrls.toList(), force)
            // Addon com guia nativo traz a programação do dia de todos os canais em lote, em segundo plano.
            sources.filter { it.type == LiveSourceType.ADDON }.forEach { nativeGuide(it, force) }
        }
    }

    private fun withLogos(list: List<LiveChannel>): List<LiveChannel> =
        if (logoOverlay.isEmpty()) list else list.map { c -> if (c.logo.isBlank()) logoOverlay[c.id]?.let { c.copy(logo = it) } ?: c else c }

    /** Guarda o logo que o meta do canal trouxe. Vários logos chegam em rajada, então a lista de canais só muda uma vez por rajada. */
    private fun addLogo(id: String, logo: String) {
        logoOverlay[id] = logo
        pendingLogos[id] = logo
        if (logoJob?.isActive == true) return
        logoJob = scope.launch {
            delay(400)
            val batch = HashMap(pendingLogos)
            pendingLogos.keys.removeAll(batch.keys)
            _state.update { st -> st.copy(channels = st.channels.map { c -> if (c.logo.isBlank()) batch[c.id]?.let { c.copy(logo = it) } ?: c else c }) }
            runCatching {
                val o = JSONObject()
                logoOverlay.entries.take(20000).forEach { (k, v) -> o.put(k, v) }
                File(dir, "logos.json").writeText(o.toString())
            }
        }
    }

    /** Datas (UTC, aaaa-mm-dd) que cobrem de 3 h atrás até 24 h à frente, que é o recorte do guia nativo. */
    private fun guideDays(now: Long): List<String> {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val out = ArrayList<String>()
        var t = (now - 3 * 3600000L) / 86400000L * 86400000L
        while (t <= now + 24 * 3600000L) { out += format.format(java.util.Date(t)); t += 86400000L }
        return out
    }

    /**
     * Guia nativo do Stremio. O catálogo com o parâmetro date devolve a programação do dia de todos os canais dele (metasDetailed, com a
     * programação em videos). Um pedido por página e por dia atende centenas de canais, no lugar de um meta por canal. Vale no máximo a
     * cada 15 minutos por fonte. Sem resposta, o guia por canal continua valendo.
     */
    private fun nativeGuide(source: LiveSource, force: Boolean = false) {
        val catalogs = source.catalogs.filter { it.date }
        if (source.type != LiveSourceType.ADDON || catalogs.isEmpty()) return
        if (!force && System.currentTimeMillis() - (nativeAt[source.id] ?: 0L) < NATIVE_TTL) return
        if (nativePending.putIfAbsent(source.id, true) != null) return
        nativeAt[source.id] = System.currentTimeMillis()
        scope.launch {
            try {
                val now = System.currentTimeMillis()
                val got = HashMap<String, List<LiveProgram>>()
                for (day in guideDays(now)) for (catalog in catalogs) {
                    var skip = 0
                    var pages = 0
                    val seen = HashSet<String>()
                    while (pages < 40) {
                        val extras = "date=$day" + if (skip > 0) "&skip=$skip" else ""
                        val body = getText(resourceUrl(source.url, "catalog/${enc(catalog.type)}/${enc(catalog.id)}/$extras.json"), nativeClient) ?: break
                        val response = runCatching { JSONObject(body) }.getOrNull() ?: break
                        val metas = response.optJSONArray("metasDetailed") ?: response.optJSONArray("metas")
                        val count = metas?.length() ?: 0
                        if (metas == null || count == 0) break
                        // Addon que ignora o skip devolve a mesma página. Sem canal novo na página, para.
                        var fresh = 0
                        for (i in 0 until count) if (seen.add(metas.optJSONObject(i)?.optString("id").orEmpty())) fresh++
                        LiveAddonParser.guide(response, now).forEach { (id, list) -> got["${source.id}:$id"] = got["${source.id}:$id"].orEmpty() + list }
                        if (fresh == 0) break
                        skip += count
                        pages++
                    }
                }
                nativeOk[source.id] = got.isNotEmpty()
                if (got.isEmpty()) { nativeAt[source.id] = System.currentTimeMillis() - NATIVE_TTL + 60_000L; return@launch }
                val merged = got.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start } }
                addonGuided += merged.keys
                _state.update { it.copy(epg = it.epg + merged) }
            } finally { nativePending.remove(source.id) }
        }
    }

    private fun fetch(s: LiveSource): Pair<List<LiveChannel>, List<String>>? = when (s.type) {
        LiveSourceType.M3U -> getText(s.url)?.let { M3uParser.parse(it, s.id) }?.takeIf { it.channels.isNotEmpty() }?.let { it.channels to it.epgUrls }
        LiveSourceType.XTREAM -> {
            val base = "${s.server}/player_api.php?username=${enc(s.user)}&password=${enc(s.pass)}"
            val acc = getText(base)?.let(XtreamParser::account)
            if (acc != null) _state.update { it.copy(accounts = it.accounts + (s.id to acc)) }
            val ext = if (acc == null || acc.formats.isEmpty() || "m3u8" in acc.formats) "m3u8" else "ts"
            val groups = getText("$base&action=get_live_categories")?.let(XtreamParser::categories).orEmpty()
            getText("$base&action=get_live_streams")?.let { XtreamParser.live(it, s, groups, ext) }?.takeIf { it.isNotEmpty() }
                ?.let { it to listOf("${s.server}/xmltv.php?username=${enc(s.user)}&password=${enc(s.pass)}") }
        }
        LiveSourceType.ADDON -> fetchAddonChannels(s).takeIf { it.isNotEmpty() }?.let { it to emptyList() }
        // Sem canais de propósito. Nulo aqui contaria como fonte com erro.
        LiveSourceType.EPG -> emptyList<LiveChannel>() to listOf(s.url)
    }

    /**
     * Atualiza só os catálogos de evento de um addon e mantém o resto do arquivo. Sem resposta, fica a grade de antes e
     * tenta de novo em 1 minuto.
     */
    private fun refreshEvents(s: LiveSource, cached: Triple<List<LiveChannel>, List<String>, Long>, events: List<LiveAddonCatalog>): Pair<List<LiveChannel>, List<String>> {
        val fresh = runCatching { fetchAddonChannels(s.copy(catalogs = events)) }.getOrDefault(emptyList())
        if (fresh.isEmpty()) {
            writeChannels(s.id, cached.first, cached.second, at = cached.third, eventsAt = System.currentTimeMillis() - EVENT_TTL + 60_000)
            return cached.first to cached.second
        }
        val ids = events.map { it.id }.toSet()
        val merged = s.catalogs.flatMap { cat -> (if (cat.id in ids) fresh else cached.first).filter { it.catalogId == cat.id } }
        writeChannels(s.id, merged, cached.second, at = cached.third)
        return merged to cached.second
    }

    private fun resourceUrl(base: String, path: String): String {
        val clean = base.substringBefore('#')
        val query = clean.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        return clean.substringBefore('?').removeSuffix("/manifest.json").trimEnd('/') + "/" + path + query
    }

    private fun fetchAddonChannels(source: LiveSource): List<LiveChannel> {
        val out = linkedMapOf<String, LiveChannel>()
        for (catalog in source.catalogs) {
            val genres = if (catalog.genreRequired) catalog.genres else listOf("")
            for (genre in genres) {
                var skip = 0
                while (out.size < 10000) {
                    val extras = buildList {
                        if (genre.isNotEmpty()) add("genre=${enc(genre)}")
                        if (skip > 0) add("skip=$skip")
                    }.joinToString("&").let { if (it.isBlank()) "" else "/$it" }
                    val response = getText(resourceUrl(source.url, "catalog/${catalog.type}/${enc(catalog.id)}$extras.json"))
                        ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: break
                    val channels = LiveAddonParser.channels(response, source, catalog, genre)
                    val metas = response.optJSONArray("metas")
                    val programs = buildMap<String, List<LiveProgram>> {
                        for (i in 0 until minOf(metas?.length() ?: 0, 10000)) {
                            val meta = metas?.optJSONObject(i) ?: continue
                            val p = LiveAddonParser.programs(meta)
                            if (p.isNotEmpty()) put("${source.id}:${meta.optString("id")}", p)
                        }
                    }
                    if (programs.isNotEmpty()) {
                        addonGuided += programs.keys
                        _state.update { it.copy(epg = it.epg + programs) }
                    }
                    val added = channels.count { it.id !in out }
                    channels.forEach { if (out.size < 10000 && it.id !in out) out[it.id] = it }
                    val count = response.optJSONArray("metas")?.length() ?: 0
                    if (!catalog.paginated || count == 0 || added == 0) break
                    skip += count
                }
            }
        }
        return out.values.toList()
    }

    /** Resolve novamente ao abrir e ao tentar outra fonte. URLs de vídeo podem expirar. */
    suspend fun stream(channel: LiveChannel, attempt: Int = 0): LiveStream {
        val options = streams(channel)
        return options[attempt.coerceAtLeast(0) % options.size]
    }

    suspend fun streams(channel: LiveChannel): List<LiveStream> = withContext(Dispatchers.IO) {
        if (channel.addonBase.isBlank()) return@withContext listOf(LiveStream(channel.url, channel.headers, channel.name))
        val body = getText(resourceUrl(channel.addonBase, "stream/${enc(channel.addonType)}/${enc(channel.addonId)}.json"))
            ?: throw IllegalStateException("O addon não respondeu. Tente novamente.")
        val streams = LiveAddonParser.streams(JSONObject(body))
        if (streams.isEmpty()) throw IllegalStateException("O addon não disponibilizou transmissão para este canal agora.")
        streams
    }

    fun playerFilter(): LiveBrowseFilter = runCatching {
        val o = JSONObject(prefs.getString(k("player_filter"), "{}").orEmpty())
        LiveBrowseFilter(o.optString("mode", "all"), o.optString("source"), o.optString("group"), o.optString("query"))
    }.getOrDefault(LiveBrowseFilter())

    fun savePlayerFilter(filter: LiveBrowseFilter) {
        prefs.edit().putString(k("player_filter"), JSONObject().put("mode", filter.mode).put("source", filter.sourceId).put("group", filter.group).put("query", filter.query).toString()).apply()
    }

    private fun refreshEpg(channels: List<LiveChannel>, urls: List<String>, force: Boolean) {
        if (urls.isEmpty() || channels.isEmpty()) return
        val sig = (urls.sorted().joinToString("|") + channels.size).hashCode().toString()
        val cached = readEpg()
        if (!force && cached != null && cached.second == sig && System.currentTimeMillis() - cached.third < TTL) {
            _state.update { it.copy(epg = XmltvParser.fill(it.epg, cached.first, addonGuided)) }
            return
        }
        _state.update { it.copy(epgLoading = true) }
        val wanted = HashMap<String, MutableList<String>>()
        val names = HashMap<String, MutableList<String>>()
        channels.forEach { c ->
            if (c.epgId.isNotBlank()) wanted.getOrPut(c.epgId.lowercase()) { mutableListOf() } += c.id
            names.getOrPut(XmltvParser.norm(c.name)) { mutableListOf() } += c.id
        }
        val merged = HashMap<String, List<LiveProgram>>()
        for (u in urls) {
            runCatching {
                client.newCall(Request.Builder().url(u).header("User-Agent", "JOTV").build()).execute().use { r ->
                    if (!r.isSuccessful) return@use
                    val raw = BufferedInputStream(r.body!!.byteStream())
                    raw.mark(2)
                    val gz = raw.read() == 0x1f && raw.read() == 0x8b
                    raw.reset()
                    val input = if (gz || u.substringBefore('?').endsWith(".gz", true)) GZIPInputStream(raw) else raw
                    XmltvParser.parse(input, wanted, names).forEach { (k, v) -> if ((merged[k]?.size ?: 0) < v.size) merged[k] = v }
                }
            }
        }
        if (merged.isNotEmpty()) writeEpg(merged, sig)
        _state.update { it.copy(epg = XmltvParser.fill(it.epg, if (merged.isNotEmpty()) merged else cached?.first.orEmpty(), addonGuided), epgLoading = false) }
    }

    fun channel(id: String): LiveChannel? = _state.value.channels.firstOrNull { it.id == id }

    /** Programa de agora e o próximo. */
    fun nowNext(id: String, now: Long = System.currentTimeMillis()): Pair<LiveProgram?, LiveProgram?> {
        ensureGuide(id)
        val list = _state.value.epg[id] ?: return null to null
        val i = list.indexOfFirst { it.isNow(now) }
        if (i < 0) return null to list.firstOrNull { it.start > now }
        return list[i] to list.getOrNull(i + 1)
    }

    fun ensureGuide(id: String) {
        val channel = channel(id) ?: return
        if (channel.addonBase.isBlank()) return
        // Fonte com guia nativo traz a programação de todos os canais em lote. Enquanto ele carrega ou deu certo, o canal com logo não pede o
        // meta, que só serve para o logo que faltou. Se o guia nativo não trouxe nada, volta o meta por canal.
        val source = _state.value.sources.firstOrNull { it.id == channel.sourceId }
        if (source != null && source.catalogs.any { it.date }) {
            nativeGuide(source)
            if (nativeOk[source.id] != false && channel.logo.isNotBlank()) return
        }
        if (System.currentTimeMillis() - (guideTimes[id] ?: 0L) < 300000L) return
        if (guidePending.size >= 64 || guidePending.putIfAbsent(id, true) != null) return
        scope.launch {
            try {
                guidePermits.withPermit {
                    val meta = runCatching {
                        val url = resourceUrl(channel.addonBase, "meta/${enc(channel.addonType)}/${enc(channel.addonId)}.json")
                        guideClient.newCall(Request.Builder().url(url).header("User-Agent", "JOTV").build()).execute().use { r ->
                            if (!r.isSuccessful) null else r.body?.source()?.let { input ->
                                if (input.request(2L * 1024 * 1024 + 1)) null else JSONObject(input.readUtf8()).optJSONObject("meta")
                            }
                        }
                    }.getOrNull()
                    guideTimes[id] = System.currentTimeMillis() - if (meta == null) 270000L else 0L
                    if (meta != null) {
                        val programs = LiveAddonParser.programs(meta)
                        if (programs.isNotEmpty()) {
                            addonGuided += id
                            _state.update { it.copy(epg = it.epg + (id to programs)) }
                        }
                        // Canal sem logo no catálogo, e o meta dele traz um (logo, poster, ícone ou fundo).
                        if (channel.logo.isBlank()) LiveAddonParser.image(meta).takeIf { it.isNotEmpty() }?.let { addLogo(id, it) }
                    }
                }
            } finally { guidePending.remove(id) }
        }
    }

    fun toggleFavorite(id: String) {
        val f = _state.value.favorites.let { if (id in it) it - id else it + id }
        prefs.edit().putStringSet(k("favorites"), f).apply()
        _state.update { it.copy(favorites = f) }
    }

    fun markWatched(id: String) {
        val r = (listOf(id) + _state.value.recents.filterNot { it == id }).take(30)
        prefs.edit().putString(k("recents"), r.joinToString("\n")).apply()
        _state.update { it.copy(recents = r) }
    }

    fun clearRecents() {
        prefs.edit().remove(k("recents")).apply()
        _state.update { it.copy(recents = emptyList()) }
    }

    // ── Backup do perfil ────────────────────────────────────────────────────────

    /**
     * Fontes ao vivo do perfil ativo como estão guardadas, com senha e endereço inteiros. As de addon ficam de fora (voltam sozinhas
     * com os addons). No backup sem chaves quem limpa é o BackupLinks.dropLinks, que precisa do endereço inteiro para decidir.
     */
    fun exportBackupJson(): JSONObject {
        val arr = JSONArray()
        _state.value.sources.filter { it.type != LiveSourceType.ADDON }.forEach {
            arr.put(JSONObject().put("name", it.name).put("type", it.type.name).put("url", it.url).put("server", it.server)
                .put("user", it.user).put("pass", it.pass).put("epg", it.epgUrl).put("on", it.enabled).put("id", it.id))
        }
        return JSONObject().put("sources", arr).put("favorites", JSONArray(_state.value.favorites.toList())).put("showInBar", _state.value.showInBar)
    }

    /** Restaura no perfil ativo. Fonte que já existe (mesmo endereço) fica como está. Devolve quantas entraram. */
    fun importBackupJson(o: JSONObject): Int {
        val cur = _state.value.sources
        val keyOf = { s: LiveSource -> (s.url + "|" + s.server + "|" + s.user).lowercase() }
        val byKey = cur.associateByTo(HashMap(), keyOf)
        val used = cur.mapTo(HashSet()) { it.id }
        // O id do canal começa pelo id da fonte, então a fonte mantém o id do backup (como no webOS) e o favorito
        // continua apontando para ela. Fonte que já existe aqui ou id ocupado troca o começo dos favoritos.
        val idMap = HashMap<String, String>()
        val incoming = o.optJSONArray("sources") ?: JSONArray()
        val added = (0 until incoming.length()).mapNotNull { i ->
            val s = incoming.optJSONObject(i) ?: return@mapNotNull null
            val type = runCatching { LiveSourceType.valueOf(s.optString("type").uppercase()) }.getOrNull()?.takeIf { it != LiveSourceType.ADDON } ?: return@mapNotNull null
            val wanted = s.optString("id").trim().takeIf { it.length in 1..40 && it.all { c -> c.isLetterOrDigit() || c == '-' || c == '_' } }
            val src = LiveSource(wanted ?: (newId() + i), s.optString("name"), type, s.optString("url"), s.optString("server"), s.optString("user"), s.optString("pass"), s.optString("epg"), s.optBoolean("on", true))
            if (src.url.isBlank() && src.server.isBlank()) return@mapNotNull null
            byKey[keyOf(src)]?.let { same -> wanted?.let { idMap[it] = same.id }; return@mapNotNull null }
            var id = src.id
            while (id in used) id += "x"
            used += id
            wanted?.let { idMap[it] = id }
            src.copy(id = id).also { byKey[keyOf(it)] = it }
        }
        if (added.isNotEmpty()) writeSources(cur + added)
        o.optJSONArray("favorites")?.let { f ->
            val incomingFav = (0 until f.length()).map { f.optString(it) }.filter { it.isNotBlank() && it.length <= 200 }.map { id ->
                val src = id.substringBefore(':', "")
                idMap[src]?.let { it + id.substring(src.length) } ?: id
            }
            val fav = _state.value.favorites + incomingFav
            prefs.edit().putStringSet(k("favorites"), fav).apply()
            _state.update { it.copy(favorites = fav) }
        }
        if (o.has("showInBar")) setShowInBar(o.optBoolean("showInBar", true))
        return added.size
    }

    // ── Rede e arquivos ─────────────────────────────────────────────────────────

    private fun getText(url: String, http: okhttp3.OkHttpClient = client): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36").header("Accept", "application/json, */*").build()).execute().use {
            if (it.isSuccessful) it.body?.string() else null
        }
    }.getOrNull()

    private fun readSources(key: String = k("sources")): List<LiveSource> = runCatching {
        val a = JSONArray(prefs.getString(key, "[]"))
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            LiveSource(
                o.getString("id"), o.optString("name"), runCatching { LiveSourceType.valueOf(o.optString("type")) }.getOrDefault(LiveSourceType.M3U),
                o.optString("url"), o.optString("server"), o.optString("user"), o.optString("pass"), o.optString("epg"), o.optBoolean("on", true),
                catalogs = o.optJSONArray("catalogs")?.let { a -> (0 until a.length()).map { i ->
                    val c = a.getJSONObject(i)
                    LiveAddonCatalog(
                        c.optString("type", "tv"), c.getString("id"), c.optString("name"), c.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.getString(it) } }.orEmpty(),
                        c.optBoolean("required"), c.optBoolean("skip"), c.optJSONArray("tags")?.let { g -> (0 until g.length()).map { g.getString(it) } }.orEmpty(),
                        date = c.optBoolean("date"),
                    )
                } }.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    private fun writeSources(list: List<LiveSource>, key: String = k("sources")) {
        val a = JSONArray()
        list.forEach {
            a.put(
                JSONObject().put("id", it.id).put("name", it.name).put("type", it.type.name).put("url", it.url)
                    .put("server", it.server).put("user", it.user).put("pass", it.pass).put("epg", it.epgUrl).put("on", it.enabled)
                    .put("catalogs", JSONArray().apply { it.catalogs.forEach { c -> put(JSONObject().put("type", c.type).put("id", c.id).put("name", c.name).put("genres", JSONArray(c.genres)).put("required", c.genreRequired).put("skip", c.paginated).put("tags", JSONArray(c.tags)).put("date", c.date)) } })
            )
        }
        prefs.edit().putString(key, a.toString()).apply()
        if (key == k("sources")) _state.update { it.copy(sources = list) }
    }

    /** [at] é a hora da leitura completa da fonte e [eventsAt] a da última atualização da grade de eventos (só addon). */
    private fun writeChannels(sourceId: String, list: List<LiveChannel>, epgUrls: List<String>, at: Long = System.currentTimeMillis(), eventsAt: Long = at) = runCatching {
        val a = JSONArray()
        list.forEach { c ->
            val h = JSONObject()
            c.headers.forEach { (k, v) -> h.put(k, v) }
            a.put(
                JSONObject().put("i", c.id).put("n", c.name).put("u", c.url).put("l", c.logo).put("g", c.group)
                    .put("e", c.epgId).put("c", c.number).put("h", h)
                    .put("a", c.addonBase).put("m", c.addonId).put("t", c.addonType)
                    .put("s", c.subtitle).put("k", c.catalogId)
            )
        }
        File(dir, "ch_$sourceId.json").writeText(
            JSONObject().put("at", at).put("ev", eventsAt).put("epg", JSONArray(epgUrls)).put("ch", a).toString()
        )
        eventsAtBySource[sourceId] = eventsAt
    }

    /** Canais, guias do cabeçalho e hora da gravação. null sem arquivo. */
    private fun readChannels(sourceId: String): Triple<List<LiveChannel>, List<String>, Long>? = runCatching {
        val f = File(dir, "ch_$sourceId.json")
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        val a = o.getJSONArray("ch")
        val chans = (0 until a.length()).mapNotNull { i ->
            val c = a.optJSONObject(i) ?: return@mapNotNull null
            val h = c.optJSONObject("h")
            LiveChannel(
                c.getString("i"), sourceId, c.optString("n"), c.optString("u"), c.optString("l"), c.optString("g"),
                c.optString("e"), c.optInt("c"), h?.keys()?.asSequence()?.associateWith { k -> h.optString(k) }.orEmpty(),
                c.optString("a"), c.optString("m"), c.optString("t", "tv"),
                subtitle = c.optString("s"), catalogId = c.optString("k"),
            )
        }
        val epg = o.optJSONArray("epg")?.let { e -> (0 until e.length()).map { e.optString(it) } }.orEmpty()
        eventsAtBySource[sourceId] = o.optLong("ev", o.optLong("at"))
        Triple(withLogos(chans), epg, o.optLong("at"))
    }.getOrNull()

    private fun writeEpg(map: Map<String, List<LiveProgram>>, sig: String) = runCatching {
        val root = JSONObject()
        map.forEach { (k, v) ->
            val a = JSONArray()
            v.forEach { p -> a.put(JSONObject().put("s", p.start).put("e", p.stop).put("t", p.title).put("d", p.desc)) }
            root.put(k, a)
        }
        File(dir, "epg.json").writeText(JSONObject().put("at", System.currentTimeMillis()).put("sig", sig).put("p", root).toString())
    }

    private fun readEpg(): Triple<Map<String, List<LiveProgram>>, String, Long>? = runCatching {
        val f = File(dir, "epg.json")
        if (!f.exists()) return null
        val o = JSONObject(f.readText())
        val p = o.getJSONObject("p")
        val map = p.keys().asSequence().associateWith { k ->
            val a = p.getJSONArray(k)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { LiveProgram(it.getLong("s"), it.getLong("e"), it.optString("t"), it.optString("d")) } }
        }
        Triple(map, o.optString("sig"), o.optLong("at"))
    }.getOrNull()

    private fun newId() = "s" + java.lang.Long.toString(System.currentTimeMillis(), 36)

    // Só o servidor. O endereço pode trazer usuário e senha antes do @.
    private fun hostOf(url: String) = Regex("^[a-z]+://(?:[^/?#]*@)?([^/:?#]+)", RegexOption.IGNORE_CASE).find(url.trim())?.groupValues?.get(1) ?: "Lista"

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val TTL = 12 * 3_600_000L
        private const val EVENT_TTL = 10 * 60_000L
        private const val NATIVE_TTL = 15 * 60_000L
        private val EVENT_CATALOG = Regex("event|agenda|jogos|schedule|fixture|match", RegexOption.IGNORE_CASE)

        /** "servidor.com:8080" ou "http://servidor.com:8080/player_api.php" viram a base. */
        fun normalizeServer(input: String): String? {
            val raw = input.trim().ifBlank { return null }
            val withScheme = if ("://" in raw) raw else "http://$raw"
            val base = withScheme.substringBefore("/player_api.php").substringBefore("/get.php").trimEnd('/')
            return base.takeIf { Regex("^https?://[^/\\s]+", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        }
    }
}
