package com.joabtv.app.data.backup

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.joabtv.app.data.debrid.DebridService
import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.InterfaceMotion
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.SubLangs
import com.joabtv.app.data.local.entity.MovieHistoryEntity
import com.joabtv.app.data.plugins.PluginRepository
import com.joabtv.app.data.repository.LibraryRepository
import com.joabtv.app.data.live.LiveCredentials
import com.joabtv.app.data.usenet.NewznabClient
import com.joabtv.app.data.usenet.UsenetConfig
import com.joabtv.app.data.usenet.UsenetConfigRepository
import com.joabtv.app.data.usenet.cleanUsenetHost
import com.joabtv.app.data.usenet.UsenetIndexer
import com.joabtv.app.data.usenet.UsenetServer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class BackupPreview(
    val platform: String,
    val profileName: String,
    val exportedAt: Long,
    val addons: Int,
    val pluginRepos: Int,
    val watchlist: Int,
    val history: Int,
    val watchedSeries: Int,
    val watchedEpisodes: Int,
    val recentSearches: Int,
    val collections: Int,
    val hasSecrets: Boolean,
    val rawText: String,
    /** O que veio sem o link e este aparelho não tem (ver [BackupLinks]). */
    val missing: Linkless = Linkless(),
)

data class BackupSummary(
    val addons: Int,
    val watchlist: Int,
    val history: Int,
    val watchedEpisodes: Int,
    val collections: Int,
    val pluginErrors: Int,
    val secretsRestored: Boolean,
    /** O que a pessoa precisa adicionar de novo. */
    val missing: Linkless = Linkless(),
)

@Singleton
class AppBackupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: PlatformPrefs,
    private val library: LibraryRepository,
    private val debrid: DebridService,
    private val plugins: PluginRepository,
    private val live: com.joabtv.app.data.live.LiveTvRepository,
    private val usenet: UsenetConfigRepository,
) {

    fun suggestedFilename(): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        return "joabtv-backup-${fmt.format(Date())}.json"
    }

    suspend fun exportJson(includeSecrets: Boolean): String = withContext(Dispatchers.IO) {
        val profile = prefs.profileId.value
        val currentProfile = prefs.profiles.value.firstOrNull { it.id == prefs.profileId.value }
            ?: prefs.profiles.value.firstOrNull()

        val root = JSONObject().apply {
            put("format", FORMAT)
            put("version", VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("platform", "android")
            put("profile", JSONObject().apply {
                put("id", currentProfile?.id ?: "main")
                put("name", currentProfile?.name ?: "Principal")
            })
        }

        val addonsArr = JSONArray()
        prefs.addonEntries.forEach { a ->
            addonsArr.put(
                JSONObject()
                    .put("u", a.url)
                    .put("e", a.enabled)
                    .put("id", a.id)
            )
        }
        root.put("addons", addonsArr)

        val pluginState = runCatching {
            JSONObject(plugins.backup()).optJSONObject("state")
        }.getOrNull()
        root.put("plugins", pluginState ?: JSONObject.NULL)

        val wlArr = JSONArray()
        library.watchlist().first().forEach { w ->
            wlArr.put(
                JSONObject()
                    .put("tmdbId", w.tmdbId)
                    .put("type", toWebMediaType(w.type))
                    .put("title", w.title)
                    .put("posterUrl", w.posterUrl)
                    .put("backdropUrl", "")
                    .put("year", w.year)
                    .put("addedAt", w.addedAt)
            )
        }
        root.put("watchlist", wlArr)

        val histArr = JSONArray()
        library.recentlyPlayed().first().forEach { histArr.put(historyItem(it, includeSecrets)) }
        root.put("history", histArr)

        val watchedObj = JSONObject()
        library.allWatchedEpisodes().groupBy { it.seriesTmdbId }.forEach { (seriesId, eps) ->
            val arr = JSONArray()
            eps.forEach { arr.put("${it.season}:${it.episode}") }
            watchedObj.put(seriesId.toString(), arr)
        }
        root.put("watched", watchedObj)
        root.put("watchedMovies", JSONArray(library.watchedMovies().first().toList()))

        val searchesArr = JSONArray()
        prefs.recentSearches.forEach { searchesArr.put(it) }
        root.put("recentSearches", searchesArr)

        root.put("introMarks", prefs.exportIntroMarksJson())
        root.put("historyHidden", runCatching { JSONObject(prefs.historyHidden()) }.getOrElse { JSONObject() })
        root.put("collections", prefs.exportCollectionsJson())
        root.put("homeCatalogs", prefs.exportHomeCatalogsJson())
        root.put("homeLayout", prefs.exportHomeLayoutJson())
        // Versão 2. Fontes ao vivo e catálogo JOTV passaram a ser do perfil e vão com ele.
        root.put("live", live.exportBackupJson())
        root.put("catalogOn", prefs.catalogOn)
        // Usenet (NNTP) do perfil, no formato que a web também lê. Usuário, senha e chave só vão no bloco de chaves.
        val usenetCfg = usenet.config.value
        usenetPublic(usenetCfg, raw = !includeSecrets)?.let { root.put("usenet", it) }

        val app = prefs.appearance
        root.put("prefs", JSONObject().apply {
            put("audio", prefs.audioPref)
            put("maxQuality", prefs.maxQuality)
            put("autoPick", prefs.autoPick)
            put("audioLang", prefs.audioLang)
            // Objeto, como na web, para o backup ir e voltar entre o celular, as TVs e o computador.
            put("audioFx", JSONObject(com.joabtv.app.ui.movies.AudioFxSettings.parse(prefs.audioFx).encode()))
            put("subSize", prefs.subSize.toDouble())
            put("subBg", prefs.subBg)
            put("subOn", prefs.subtitleOn)
            put("subLang", prefs.subLang)
            put("forcedSubs", prefs.forcedSubs)
            put("subAutoSync", prefs.subAutoSync)
            put("heroTrailer", prefs.heroTrailer)
            put("autoSwitch", prefs.autoSwitchSources)
            put("sourcesInPlayer", prefs.sourcesInPlayer)
            put("autoSkip", prefs.autoSkipSegments)
            put("switchTimeout", prefs.sourceTimeoutSec)
            put("autoUpgradeOn", prefs.autoUpgradeQuality)
            put("debridCachedOnly", prefs.debridCachedOnly)
            put("motion", if (app.motion == InterfaceMotion.REDUCED) "reduced" else "full")
            put("theme", app.theme.key)
            put("menuStyle", app.menu.key)
            put("uiSize", app.uiSize.key)
            put("menuAddons", prefs.menuAddons)
        })

        if (includeSecrets) {
            val trackersObj = portableTrackers(mapOf("simkl" to prefs.simklToken, "mdblist" to prefs.mdblistKey,
                "wetrakr" to prefs.wetrakrKey, "publicmetadb" to prefs.publicmetadbKey), prefs.trackerSessions)
            val traktObj = portableTraktSession(prefs.traktSession)
            root.put("secrets", JSONObject().apply {
                put("tmdbKey", prefs.customTmdbApiKey)
                put("trakt", traktObj ?: JSONObject.NULL)
                put("trackers", trackersObj)
                put("debrid", debrid.exportBackupJson())
                usenetSecrets(usenetCfg)?.let { put("usenet", it) }
            })
        } else BackupLinks.dropLinks(root)

        check(prefs.profileId.value == profile) { "O perfil mudou. Exporte novamente" }
        root.toString(2)
    }

    fun inspect(text: String): Result<BackupPreview> = runCatching {
        require(text.isNotBlank()) { "Arquivo vazio." }
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_JSON_BYTES) { "Backup grande demais (limite de 8 MB)." }
        val root = JSONObject(text)
        require(root.optString("format") == FORMAT) { "Este arquivo não é um backup do JoabTV." }
        val version = root.optInt("version", 0)
        require(version in 1..VERSION) { "Backup de versão mais nova. Atualize o app." }
        val addons = BackupLinks.count(root)
        val pluginRepos = BackupLinks.repoCount(root)
        val missing = restoreLinks(root)

        val watchedObj = root.optJSONObject("watched")
        var watchedSeries = 0
        var watchedEpisodes = 0
        if (watchedObj != null) {
            val keys = watchedObj.keys()
            while (keys.hasNext()) {
                val arr = watchedObj.optJSONArray(keys.next())
                if (arr != null && arr.length() > 0) {
                    watchedSeries++
                    watchedEpisodes += arr.length()
                }
            }
        }

        val sec = root.optJSONObject("secrets")
        val hasSecrets = sec != null && (
            sec.optString("tmdbKey").isNotBlank() ||
                sec.optJSONObject("trakt")?.optString("access_token")?.isNotBlank() == true ||
                (sec.optJSONObject("debrid")?.optJSONArray("accounts")?.length() ?: 0) > 0 ||
                sec.optJSONObject("usenet")?.let { (it.optJSONArray("servers")?.length() ?: 0) + (it.optJSONArray("indexers")?.length() ?: 0) > 0 } == true ||
                hasAnyTrackerKey(sec.optJSONObject("trackers"))
            )

        BackupPreview(
            platform = root.optString("platform"),
            profileName = root.optJSONObject("profile")?.optString("name")?.ifBlank { "Principal" } ?: "Principal",
            exportedAt = root.optLong("exportedAt", 0L),
            addons = addons,
            pluginRepos = pluginRepos,
            watchlist = root.optJSONArray("watchlist")?.length() ?: 0,
            history = root.optJSONArray("history")?.length() ?: 0,
            watchedSeries = watchedSeries,
            watchedEpisodes = watchedEpisodes,
            recentSearches = root.optJSONArray("recentSearches")?.length() ?: 0,
            collections = root.optJSONArray("collections")?.length() ?: 0,
            hasSecrets = hasSecrets,
            rawText = text,
            missing = missing,
        )
    }

    /** O que veio sem o link volta com o que este aparelho tem. Daqui em diante o backup está no formato de sempre. */
    private fun restoreLinks(root: JSONObject): Linkless =
        BackupLinks.restoreLinks(root, prefs.addonEntries, prefs.exportHomeCatalogsJson(), prefs.exportHomeLayoutJson(), localSources(), localRepos())

    private fun localSources(): JSONArray = live.exportBackupJson().getJSONArray("sources")

    /** Só o que reconhece o repositório. O plugins.backup() leva todos os provedores e é pesado para a tela esperar. */
    private fun localRepos(): JSONArray =
        JSONArray(plugins.state.value.repos.map { JSONObject().put("url", it.url).put("name", it.name).put("kind", it.kind) })

    /** O que o backup deste perfil leva sem o link quando as chaves ficam de fora. */
    fun linkless(): Linkless = BackupLinks.linkless(prefs.addonEntries.map { it.url }, localSources(), localRepos())

    suspend fun importJson(text: String, restoreSecrets: Boolean = true): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                inspect(text).getOrThrow()
                val profile = prefs.profileId.value
                fun checkProfile() = check(prefs.profileId.value == profile) { "O perfil mudou. Restaure novamente no perfil desejado" }
                val root = JSONObject(text)
                val missing = restoreLinks(root)
                // Perfil que usa os dados de outro deixa de usar (vira cópia) nas categorias que o backup grava,
                // senão a restauração sobrescreveria o dono.
                val writes = buildList {
                    if (root.has("addons")) add(com.joabtv.app.data.local.ProfileCategory.ADDONS)
                    if (root.has("collections") || root.has("homeCatalogs") || root.has("homeLayout") || root.has("catalogOn")) add(com.joabtv.app.data.local.ProfileCategory.CATALOG)
                    if (root.has("live")) add(com.joabtv.app.data.local.ProfileCategory.LIVE)
                    // A Usenet mora no espaço do debrid do perfil.
                    if (restoreSecrets && root.optJSONObject("secrets")?.has("debrid") == true || root.optJSONObject("usenet") != null) add(com.joabtv.app.data.local.ProfileCategory.DEBRID)
                    if (root.optJSONObject("plugins")?.optJSONArray("repos") != null) add(com.joabtv.app.data.local.ProfileCategory.PLUGINS)
                }
                prefs.detachForWrite(profile, writes)
                root.optJSONObject("historyHidden")?.let { incoming ->
                    prefs.setHistoryHidden(com.joabtv.app.data.local.mergePlaybackVisibility(prefs.historyHidden(), incoming.toString()))
                }

                var addonsCount = 0
                root.optJSONArray("addons")?.let { arr ->
                    val list = (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val u = o.optString("u").ifBlank { o.optString("url") }.trim()
                        if (!u.startsWith("http")) return@mapNotNull null
                        val enabled = if (o.has("e")) o.optBoolean("e", true) else o.optBoolean("enabled", true)
                        AddonEntry(u, enabled, o.optString("id"))
                    }
                    prefs.addonEntries = list
                    addonsCount = list.size
                }

                var wlCount = 0
                root.optJSONArray("watchlist")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        checkProfile()
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optInt("tmdbId", 0)
                        if (id <= 0) continue
                        val type = toAndroidMediaType(o.optString("type"))
                        val added = library.importToList(
                            tmdbId = id,
                            type = type,
                            title = o.optString("title"),
                            posterUrl = o.optString("posterUrl"),
                            year = o.optString("year"),
                            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                            profileId = profile,
                        )
                        if (added) wlCount++
                    }
                }

                var histCount = 0
                root.optJSONArray("history")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        checkProfile()
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optInt("tmdbId", 0)
                        if (id <= 0) continue
                        val type = toAndroidMediaType(o.optString("type"))
                        val updated = library.importPlayback(
                            tmdbId = id,
                            type = type,
                            title = o.optString("title"),
                            posterUrl = o.optString("posterUrl"),
                            positionMs = o.optLong("positionMs", 0L),
                            durationMs = o.optLong("durationMs", 0L),
                            lastEpisode = o.optString("lastEpisode"),
                            watchedAt = o.optLong("lastWatchedAt", System.currentTimeMillis()),
                            profileId = profile,
                            // Backup sem chaves vem sem o link. Nulo mantém o que este aparelho já tem para o mesmo episódio.
                            lastSourceUrl = o.optString("lastSourceUrl").ifBlank { null },
                            lastAddon = o.optString("lastAddon").ifBlank { null },
                        )
                        if (updated) histCount++
                    }
                }

                var epCount = 0
                root.optJSONArray("watchedMovies")?.let { movies ->
                    checkProfile()
                    val ids = (0 until movies.length()).mapNotNull { movies.optInt(it).takeIf { id -> id > 0 } }.toSet()
                    library.markMoviesWatched(ids, profile)
                }
                root.optJSONObject("watched")?.let { wObj ->
                    val keys = wObj.keys()
                    while (keys.hasNext()) {
                        val sid = keys.next().toIntOrNull() ?: continue
                        if (sid <= 0) continue
                        val eps = wObj.optJSONArray(sid.toString()) ?: continue
                        for (i in 0 until eps.length()) {
                            checkProfile()
                            val parts = eps.optString(i).split(":")
                            val season = parts.getOrNull(0)?.toIntOrNull() ?: continue
                            val episode = parts.getOrNull(1)?.toIntOrNull() ?: continue
                            if (season > 0 && episode > 0) {
                                library.markEpisodeWatched(sid, season, episode, profile)
                                epCount++
                            }
                        }
                    }
                }

                checkProfile()
                root.optJSONArray("recentSearches")?.let { arr ->
                    val incoming = (0 until arr.length()).mapNotNull { i ->
                        arr.optString(i).trim().takeIf { it.length >= 2 }
                    }
                    if (incoming.isNotEmpty()) {
                        val merged = (incoming + prefs.recentSearches)
                            .distinctBy { it.lowercase() }
                            .take(10)
                        prefs.recentSearches = merged
                    }
                }

                root.optJSONObject("introMarks")?.let { prefs.importIntroMarksJson(it) }

                var collectionsCount = 0
                root.optJSONArray("collections")?.let { arr ->
                    prefs.importCollectionsJson(arr)
                    collectionsCount = arr.length()
                }

                root.optJSONArray("homeCatalogs")?.let { prefs.importHomeCatalogsJson(it) }
                root.optJSONArray("homeLayout")?.let { prefs.importHomeLayoutJson(it) }
                // Só a versão 2 traz estes. A 1 segue entrando sem eles.
                root.optJSONObject("live")?.let { live.importBackupJson(it) }
                if (root.has("catalogOn")) prefs.catalogOn = root.optBoolean("catalogOn", true)
                root.optJSONObject("usenet")?.let { pub ->
                    checkProfile()
                    usenet.save(mergeUsenet(usenet.config.value, pub, if (restoreSecrets) root.optJSONObject("secrets")?.optJSONObject("usenet") else null))
                }

                root.optJSONObject("prefs")?.let { p ->
                    if (p.has("audio")) prefs.audioPref = p.optString("audio", prefs.audioPref)
                    if (p.has("maxQuality")) prefs.maxQuality = p.optInt("maxQuality", prefs.maxQuality)
                    if (p.has("autoPick")) prefs.autoPick = p.optString("autoPick")
                    // Lido e regravado pelo próprio formato, então valor estranho vira o padrão.
                    if (p.has("audioFx")) prefs.audioFx = com.joabtv.app.ui.movies.AudioFxSettings.parse(p.optJSONObject("audioFx")?.toString() ?: p.optString("audioFx")).encode()
                    if (p.has("audioLang")) p.optString("audioLang").takeIf { it == "orig" || SubLangs.of(it) != null }?.let { prefs.audioLang = it }
                    if (p.has("subSize")) prefs.subSize = p.optDouble("subSize", prefs.subSize.toDouble()).toFloat()
                    if (p.has("subBg")) prefs.subBg = p.optBoolean("subBg", prefs.subBg)
                    if (p.has("subOn")) prefs.subtitleOn = p.optBoolean("subOn", prefs.subtitleOn)
                    if (p.has("forcedSubs")) prefs.forcedSubs = p.optBoolean("forcedSubs", prefs.forcedSubs)
                    if (p.has("subAutoSync")) prefs.subAutoSync = p.optBoolean("subAutoSync", prefs.subAutoSync)
                    if (p.has("subLang")) {
                        val lang = p.optString("subLang")
                        if (SubLangs.of(lang) != null) prefs.subLang = lang
                    }
                    if (p.has("heroTrailer")) prefs.heroTrailer = p.optBoolean("heroTrailer", prefs.heroTrailer)
                    if (p.has("autoSwitch")) prefs.autoSwitchSources = p.optBoolean("autoSwitch", prefs.autoSwitchSources)
                    if (p.has("sourcesInPlayer")) prefs.sourcesInPlayer = p.optBoolean("sourcesInPlayer", prefs.sourcesInPlayer)
                    if (p.has("autoSkip")) prefs.autoSkipSegments = p.optBoolean("autoSkip", false)
                    if (p.has("switchTimeout")) prefs.sourceTimeoutSec = p.optInt("switchTimeout", prefs.sourceTimeoutSec)
                    if (p.has("autoUpgradeOn")) prefs.autoUpgradeQuality = p.optBoolean("autoUpgradeOn", false)
                    if (p.has("debridCachedOnly")) prefs.debridCachedOnly = p.optBoolean("debridCachedOnly", prefs.debridCachedOnly)
                    if (p.has("motion")) {
                        val m = InterfaceMotion.fromKey(p.optString("motion"))
                        prefs.appearance = prefs.appearance.copy(motion = m)
                    }
                    if (p.has("theme")) prefs.appearance = prefs.appearance.copy(theme = com.joabtv.app.data.local.AppTheme.fromKey(p.optString("theme")))
                    if (p.has("menuStyle")) prefs.appearance = prefs.appearance.copy(menu = com.joabtv.app.data.local.MenuStyle.fromKey(p.optString("menuStyle")))
                    if (p.has("uiSize")) prefs.appearance = prefs.appearance.copy(uiSize = com.joabtv.app.data.local.InterfaceSize.fromKey(p.optString("uiSize")))
                    if (p.has("menuAddons")) prefs.menuAddons = p.optBoolean("menuAddons", true)
                }

                var secretsRestored = false
                if (restoreSecrets) {
                    root.optJSONObject("secrets")?.let { sec ->
                        val tmdb = sec.optString("tmdbKey").trim()
                        if (tmdb.isNotEmpty()) prefs.customTmdbApiKey = tmdb
                        sec.optJSONObject("trakt")?.let { tr ->
                            androidTraktSession(tr)?.let { prefs.traktSession = it }
                        }
                        sec.optJSONObject("trackers")?.let { trk ->
                            backupTrackerToken(trk.optJSONObject("simkl")).takeIf { it.isNotBlank() }?.let { prefs.simklToken = it }
                            backupTrackerToken(trk.optJSONObject("mdblist")).takeIf { it.isNotBlank() }?.let { prefs.mdblistKey = it }
                            backupTrackerToken(trk.optJSONObject("wetrakr")).takeIf { it.isNotBlank() }?.let { prefs.wetrakrKey = it }
                            backupTrackerToken(trk.optJSONObject("publicmetadb")).takeIf { it.isNotBlank() }?.let { prefs.publicmetadbKey = it }
                            prefs.trackerSessions = androidTrackerSessions(trk, prefs.trackerSessions)
                        }
                        sec.optJSONObject("debrid")?.let { deb -> debrid.importBackupJson(deb) }
                        secretsRestored = true
                    }
                }

                var pluginErrors = 0
                val pluginState = root.optJSONObject("plugins")
                if (pluginState != null && pluginState.optJSONArray("repos") != null) {
                    val wrapped = JSONObject()
                        .put("format", "jotv.plugins")
                        .put("version", 1)
                        .put("state", pluginState)
                    pluginErrors = runCatching { plugins.restore(wrapped.toString()) }.getOrDefault(0)
                }

                BackupSummary(
                    addons = addonsCount,
                    watchlist = wlCount,
                    history = histCount,
                    watchedEpisodes = epCount,
                    collections = collectionsCount,
                    pluginErrors = pluginErrors,
                    secretsRestored = secretsRestored,
                    missing = missing,
                )
            }
        }

    /**
     * Grava em Downloads, pasta que outros apps leem. Por isso só aceita backup sem chaves e sessões. Backup com chaves
     * sai pelo seletor de arquivos (a pessoa escolhe o lugar) ou pelo Wi-Fi direto.
     */
    suspend fun saveToDownloads(filename: String, content: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(publicSafe(content)) { "Backup com chaves não vai para Downloads. Use o seletor de arquivos ou o Wi-Fi direto" }
                val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/json")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Não foi possível criar arquivo em Downloads.")
                    resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                        ?: error("Falha ao gravar arquivo em Downloads.")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/$safeName"
                } else {
                    @Suppress("DEPRECATION")
                    val publicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    require(publicDir != null && (publicDir.exists() || publicDir.mkdirs()) && publicDir.canWrite()) {
                        "Permita salvar em Downloads ou use o backup pelo Wi-Fi"
                    }
                    val dir = publicDir
                    val file = File(dir, safeName)
                    file.writeText(content, Charsets.UTF_8)
                    file.absolutePath
                }
            }
        }

    private fun hasAnyTrackerKey(obj: JSONObject?): Boolean {
        if (obj == null) return false
        val keys = obj.keys()
        while (keys.hasNext()) {
            val child = obj.optJSONObject(keys.next()) ?: continue
            if (backupTrackerToken(child).isNotBlank()) return true
        }
        return false
    }

    private fun toAndroidMediaType(type: String): String =
        if (type.equals("series", ignoreCase = true) || type.equals("tv", ignoreCase = true)) "SERIES" else "MOVIE"

    companion object {
        /**
         * Backup que pode ir para uma pasta que outros apps leem. Sem o bloco de chaves (Trakt, debrid, trackers, TMDB, Usenet),
         * sem usuário, senha ou chave da Usenet fora dele, sem link de fonte no histórico e sem nenhum endereço que possa levar chave
         * (ver [BackupLinks.clean]). JSON que não se lê também fica de fora.
         */
        fun publicSafe(content: String): Boolean = runCatching {
            val root = JSONObject(content)
            if (root.has("secrets") || !BackupLinks.clean(root)) return@runCatching false
            val history = root.optJSONArray("history") ?: JSONArray()
            if ((0 until history.length()).any { i ->
                    history.optJSONObject(i)?.let { it.optString("lastSourceUrl").isNotEmpty() || BackupLinks.linkName(it.optString("lastAddon")) } == true
                }) return@runCatching false
            root.optJSONObject("usenet")?.let { u ->
                val servers = u.optJSONArray("servers") ?: JSONArray()
                val indexers = u.optJSONArray("indexers") ?: JSONArray()
                if ((0 until servers.length()).any { i -> servers.optJSONObject(i)?.let { s -> SERVER_SECRETS.any { s.optString(it).isNotEmpty() } } == true }) return@runCatching false
                if ((0 until indexers.length()).any { i -> indexers.optJSONObject(i)?.let { x -> INDEXER_SECRETS.any { x.optString(it).isNotEmpty() } } == true }) return@runCatching false
            }
            true
        }.getOrDefault(false)

        // Campos de segredo da Usenet, no formato do backup e no interno (UsenetConfig.toJson).
        private val SERVER_SECRETS = listOf("user", "password", "u", "pw")
        private val INDEXER_SECRETS = listOf("apiKey", "k")

        private fun toWebMediaType(type: String): String =
            if (type.equals("SERIES", ignoreCase = true) || type.equals("tv", ignoreCase = true)) "series" else "movie"

        /**
         * Um título do Continuar assistindo. O link da última fonte leva a chave do indexador (nntp://nzb guarda o endereço do NZB)
         * ou a do debrid, então só vai junto com as chaves. Sem ele a pessoa continua do mesmo ponto e o app escolhe a fonte.
         * O nome do addon segue a mesma regra quando é pedaço do link dele.
         */
        fun historyItem(h: MovieHistoryEntity, includeSecrets: Boolean): JSONObject = JSONObject()
            .put("tmdbId", h.tmdbId)
            .put("type", toWebMediaType(h.type))
            .put("title", h.title)
            .put("posterUrl", h.posterUrl)
            .put("backdropUrl", "")
            .put("lastWatchedAt", h.lastWatchedAt)
            .put("positionMs", h.positionMs)
            .put("durationMs", h.durationMs)
            .put("lastEpisode", h.lastEpisode)
            .put("lastSourceUrl", if (includeSecrets) h.lastSourceUrl else "")
            .put("lastAddon", if (includeSecrets || !BackupLinks.linkName(h.lastAddon)) h.lastAddon else "")

        /**
         * Usenet sem segredo, no formato que a web também lê (servidor, porta, TLS, conexões, nome e endereço do indexador).
         * No backup sem chaves o endereço sai daqui inteiro ([raw]) e quem limpa é o [BackupLinks.dropLinks].
         */
        fun usenetPublic(c: UsenetConfig, raw: Boolean = false): JSONObject? {
            if (c.servers.isEmpty() && c.indexers.isEmpty() && c.userAgent.isBlank()) return null
            return JSONObject()
                .put("servers", JSONArray(c.servers.map {
                    JSONObject().put("host", it.host).put("port", it.port).put("tls", it.tls).put("connections", it.connections).put("enabled", it.enabled)
                }))
                .put("indexers", JSONArray(c.indexers.map { x ->
                    JSONObject().put("name", x.name).put("url", if (raw) x.url else LiveCredentials.strip(x.url)).put("enabled", x.enabled).also { o ->
                        x.apiPath?.let { o.put("apiPath", it) }
                        if (x.priority > 1) o.put("priority", x.priority)
                    }
                }))
                .put("userAgent", c.userAgent)
        }

        /** Usuário e senha dos provedores e chave dos indexadores, na mesma ordem do bloco público, que é como a importação junta. */
        fun usenetSecrets(c: UsenetConfig): JSONObject? {
            if (c.servers.isEmpty() && c.indexers.isEmpty()) return null
            return JSONObject()
                .put("servers", JSONArray(c.servers.map { JSONObject().put("host", it.host).put("port", it.port).put("user", it.user).put("password", it.password) }))
                .put("indexers", JSONArray(c.indexers.map { JSONObject().put("url", it.url).put("apiKey", it.apiKey) }))
        }

        private fun sameUrl(a: String, b: String) = LiveCredentials.strip(a).equals(LiveCredentials.strip(b), ignoreCase = true)
        /** Indexador que veio de um backup sem chaves, só com o site. Vale por qualquer um do mesmo site, porque o caminho dele ficou para trás. */
        private fun onlySite(url: String, apiKey: String) = apiKey.isEmpty() && BackupLinks.openIndexer(url) == url

        /**
         * Usenet do backup sobre a do perfil. Soma o que falta e não apaga nada. Provedor igual (servidor e porta, e o mesmo usuário
         * quando os dois têm) e indexador igual (endereço sem a chave, ou o mesmo site quando um deles veio só com o site) só ganham a
         * senha ou a chave que faltava. Sem [sec] o que entra fica desligado, porque provedor sem senha e indexador sem chave só dariam erro.
         */
        fun mergeUsenet(cur: UsenetConfig, pub: JSONObject, sec: JSONObject?): UsenetConfig {
            val servers = cur.servers.toMutableList()
            val indexers = cur.indexers.toMutableList()
            val ps = pub.optJSONArray("servers") ?: JSONArray()
            for (i in 0 until ps.length()) {
                val p = ps.optJSONObject(i) ?: continue
                val host = cleanUsenetHost(p.optString("host")).take(253)
                if (host.isEmpty()) continue
                val port = p.optInt("port", 563).takeIf { it in 1..65535 } ?: 563
                val k = sec?.optJSONArray("servers")?.optJSONObject(i)?.takeIf { it.optString("host") == host }
                val user = k?.optString("user").orEmpty().take(200)
                val password = k?.optString("password").orEmpty().take(200)
                val same = servers.indexOfFirst { it.host.equals(host, true) && it.port == port && (user.isEmpty() || it.user.isEmpty() || it.user == user) }
                if (same >= 0) {
                    val s = servers[same]
                    servers[same] = s.copy(user = s.user.ifEmpty { user }, password = s.password.ifEmpty { password })
                    continue
                }
                servers += UsenetServer(host, port, p.optBoolean("tls", true), user, password, p.optInt("connections", 8).coerceIn(1, 50),
                    servers.size, p.optBoolean("enabled", true) && k != null)
            }
            val pi = pub.optJSONArray("indexers") ?: JSONArray()
            for (i in 0 until pi.length()) {
                val p = pi.optJSONObject(i) ?: continue
                val k = sec?.optJSONArray("indexers")?.optJSONObject(i)?.takeIf { sameUrl(it.optString("url"), p.optString("url")) }
                val url = (k?.optString("url")?.takeIf { it.isNotBlank() } ?: p.optString("url")).trim().take(300)
                if (!Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(url)) continue
                val apiKey = k?.optString("apiKey").orEmpty().trim().take(200)
                val apiPath = if (p.has("apiPath")) p.optString("apiPath").trim().take(100) else null
                val bare = onlySite(url, apiKey)
                val same = indexers.indexOfFirst { sameUrl(it.url, url) }.takeIf { it >= 0 }
                    ?: indexers.indexOfFirst { (bare || onlySite(it.url, it.apiKey)) && BackupLinks.site(it.url) == BackupLinks.site(url) }
                if (same >= 0) {
                    val x = indexers[same]
                    if (x.apiKey.isEmpty() && apiKey.isNotEmpty()) indexers[same] = x.copy(apiKey = apiKey, url = url, apiPath = apiPath ?: x.apiPath)
                    continue
                }
                indexers += UsenetIndexer(p.optString("name").take(60).ifBlank { url.take(60) }, url, apiKey, p.optBoolean("enabled", true) && apiKey.isNotEmpty(),
                    apiPath, p.optInt("priority", 1).coerceIn(1, 5))
            }
            return UsenetConfig(servers, indexers, cur.userAgent.ifBlank { NewznabClient.cleanUserAgent(pub.optString("userAgent")) })
        }

        const val FORMAT = "jotv.backup"
        /** 2 leva fontes ao vivo e o catálogo JOTV do perfil. O leitor aceita de 1 até esta. */
        const val VERSION = 2
        const val MAX_JSON_BYTES = 8 * 1024 * 1024
    }
}
