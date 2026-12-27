package com.joabtv.app.data.local

import android.content.Context
import com.joabtv.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class PlatformMode { AUTO, TV, PHONE }

/** Fonte que dá o som de um título ([sig] reconhece a fonte, o link muda) e o atraso em segundos. */
data class ExtAudioPick(val sig: String, val delaySec: Double, val at: Long)

/** Ajuste à mão da legenda de fora para um par de fonte e legenda. [scale] é o índice em SubtitleSync.SCALES. */
data class SubSyncPick(val delaySec: Double, val scale: Int, val at: Long)

/**
 * Um addon Stremio instalado. A ordem da lista é a prioridade (o 1º é tentado primeiro).
 * [id] é o id do manifest, serve para reconhecer o mesmo addon com URL configurada diferente.
 */
data class AddonEntry(val url: String, val enabled: Boolean = true, val id: String = "")

/** Catálogo de addon marcado para virar fileira na Início. */
data class HomeCatalogRef(val base: String, val type: String, val id: String, val name: String, val addon: String) {
    val key get() = "$base|$type|$id"
}

/**
 * Perfil de quem assiste. [color] é o índice em [PROFILE_COLORS]. [avatar] é a foto (ver [ProfilePhotos]) e vazio
 * quer dizer sem foto, com a inicial na cor do perfil.
 */
data class Profile(
    val id: String, val name: String, val color: Int = 0, val kids: Boolean = false, val avatar: String = "",
    /** Categoria (ver [ProfileCategory]) para o id do perfil cujos dados este usa. Sem entrada, a categoria é própria. */
    val links: Map<String, String> = emptyMap(),
)

/** Cores dos perfis, as mesmas do webOS. */
val PROFILE_COLORS = listOf(0xFF2E8BFF, 0xFFE5484D, 0xFF3DDC84, 0xFFF5A524, 0xFFA970FF, 0xFFFF6FB5)

/** Cor do perfil do JOTV mais próxima de uma cor "#RRGGBB" (a do perfil no Nuvio). null quando o texto não é uma cor. */
fun nearestProfileColor(hex: String): Int? {
    val rgb = hex.trim().removePrefix("#").takeIf { it.length == 6 }?.toLongOrNull(16) ?: return null
    fun ch(c: Long, shift: Int) = ((c shr shift) and 0xFF).toInt()
    fun sq(v: Int) = v * v
    return PROFILE_COLORS.indices.minByOrNull { i ->
        val c = PROFILE_COLORS[i]
        sq(ch(c, 16) - ch(rgb, 16)) + sq(ch(c, 8) - ch(rgb, 8)) + sq(ch(c, 0) - ch(rgb, 0))
    }
}
const val MAX_PROFILES = 5
const val MAIN_PROFILE = "main"

/**
 * Chave de preferência de um perfil. O principal usa a chave antiga, então quem já usava o app
 * não perde nada. Os outros ganham o prefixo "p.<id>." (igual ao fullKey do webOS).
 */
fun scopedKey(key: String, profileId: String): String =
    if (profileId == MAIN_PROFILE) key else "p.$profileId.$key"

/** Preferências que são de cada perfil. O resto (modo, chave TMDB, PIN, onboarded) é do aparelho. */
internal val SCOPED_KEYS = listOf(
    "stremio_addons_v2", "addon_meta_v1", "home_auto_on_v1", "jotv_catalog_on", "intro_marks_v1", "pref_forced_subs",
    "pref_tracker_sessions",
    "history_hidden_v1",
    "calendar_v1",
    "watched_movies_v1",
    "recent_searches", "ext_audio_v1", "sub_sync_v1", "pref_sub_auto_sync", "home_catalogs_v1", "sub_size", "sub_bg",
    "pref_audio", "pref_max_quality", "pref_hero_trailer", "trakt_v1",
    "home_layout_v1", "home_hero_v1", "pref_subtitle_on", "pref_sub_lang", "collections_v1",
    "pref_theme", "pref_motion", "pref_menu_style", "pref_menu_addons", "pref_ui_size", "home_keep_v1", "home_seen_v1", "import_log_v1", "pref_auto_switch", "pref_source_timeout", "pref_auto_upgrade_on", "pref_debrid_cached_only", "pref_simkl_token", "pref_mdblist_key", "pref_wetrakr_key", "pref_publicmetadb_key", "pref_poster_template",
    "pref_poster_look", "pref_nuvio_keep", "pref_nuvio_keep_ask", "pref_nuvio_sugg_off", SOURCES_IN_PLAYER_KEY, "pref_auto_skip",
)

/** Fontes só no player, por perfil. Desligada de saída, então quem já usa o app continua vendo a lista no detalhe. */
internal const val SOURCES_IN_PLAYER_KEY = "pref_sources_in_player"
internal const val SOURCES_IN_PLAYER_DEFAULT = false

@Singleton
class PlatformPrefs @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        // Chave TMDB do app (do usuário, uso pessoal). Prefere BuildConfig (gradle property)
        // se preenchida; senão usa o fallback embutido p/ o app funcionar out-of-the-box.
        private val DEFAULT_TMDB_KEY =
            BuildConfig.TMDB_API_KEY

        /** Chave do formato novo (JSON com ordem + ativo). */
        private const val KEY_ADDONS_V2 = "stremio_addons_v2"

        /** Histórico de busca (uma consulta por linha, mais recente primeiro). */
        private const val KEY_RECENT_SEARCHES = "recent_searches"
        private const val MAX_RECENT_SEARCHES = 10

        /** Aberturas aprendidas por série (JSON tmdbId → [inicioMs, fimMs]). */
        private const val KEY_INTRO_MARKS = "intro_marks_v1"

        /** Catálogos de addon que viram fileira na Início (JSON, na ordem em que foram marcados). */
        private const val KEY_HOME_CATALOGS = "home_catalogs_v1"

        /** Cache da sessão do player (PlayCache). Vale para o aparelho, sem perfil. */
        private const val KEY_PLAY_CACHE = "pref_play_cache"

        private fun playCacheOf(sp: android.content.SharedPreferences): Boolean? =
            if (sp.contains(KEY_PLAY_CACHE)) sp.getBoolean(KEY_PLAY_CACHE, true) else null

        /** Leitura para o player, que não tem o PlatformPrefs à mão. Nulo enquanto ninguém mexeu. */
        fun playCacheOf(context: Context): Boolean? =
            playCacheOf(context.getSharedPreferences("joabtv_prefs", Context.MODE_PRIVATE))
    }

    private val prefs = context.getSharedPreferences("joabtv_prefs", Context.MODE_PRIVATE)

    /** Quem guarda cópia em memória de dado do perfil (debrid, ao vivo, plugins) e recarrega quando ele muda. */
    private val dataListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    // A separação por perfil roda antes de qualquer leitura, então antes de a interface abrir.
    init { migrateProfiles() }

    // ── Perfis ────────────────────────────────────────────────────────────────
    private val _profiles = MutableStateFlow(readProfiles())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _profileId = MutableStateFlow(
        (prefs.getString("profile", MAIN_PROFILE) ?: MAIN_PROFILE).takeIf { id -> _profiles.value.any { it.id == id } }
            ?: _profiles.value.first().id,
    )
    /** Perfil ativo. Quem lê dado de perfil observa isso para trocar junto. */
    val profileId: StateFlow<String> = _profileId.asStateFlow()

    val profile: Profile get() = _profiles.value.firstOrNull { it.id == _profileId.value } ?: _profiles.value.first()
    val isKids: Boolean get() = profile.kids

    /**
     * Chave de [key] no escopo de [profileId]. Chave de categoria vinculável (addons e catálogo) vai para o espaço
     * do dono dos dados (ver [ownerOf]), então o resto do código lê e grava sem saber do vínculo.
     */
    private fun keyFor(key: String, profileId: String) =
        scopedKey(key, ProfileSets.categoryOfKey(key)?.let { ownerOf(profileId, it) } ?: profileId)

    /** Chave já no escopo do perfil ativo. */
    private fun sk(key: String) = keyFor(key, _profileId.value)

    private fun readProfiles(): List<Profile> = runCatching {
        val arr = org.json.JSONArray(prefs.getString("profiles", "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Profile(
                o.getString("id"), o.optString("name", "Perfil"), o.optInt("color", 0), o.optBoolean("kids", false), o.optString("avatar", ""),
                ProfileSets.decodeLinks(o.optJSONObject("links")),
            )
        }
    }.getOrDefault(emptyList()).ifEmpty { listOf(Profile(MAIN_PROFILE, "Principal")) }

    private fun saveProfiles(list: List<Profile>) {
        val arr = org.json.JSONArray()
        list.forEach {
            val o = org.json.JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("kids", it.kids).put("avatar", it.avatar)
            if (it.links.isNotEmpty()) o.put("links", ProfileSets.encodeLinks(it.links))
            arr.put(o)
        }
        prefs.edit().putString("profiles", arr.toString()).apply()
        _profiles.value = list
    }

    /**
     * Cria um perfil, que nasce vazio (sem addons, plugins, ao vivo nem debrid). null quando já tem o máximo.
     * [color] e [avatar] servem para o perfil que vem da Nuvio.
     */
    @Synchronized
    fun addProfile(name: String, kids: Boolean, color: Int? = null, avatar: String = ""): Profile? {
        val list = _profiles.value
        if (list.size >= MAX_PROFILES) return null
        // Vários perfis criados no mesmo milissegundo (Trazer todos) ganhariam o mesmo id.
        var n = System.currentTimeMillis()
        while (list.any { it.id == "p" + java.lang.Long.toString(n, 36) }) n++
        val p = Profile(
            "p" + java.lang.Long.toString(n, 36),
            name.trim().take(20).ifBlank { "Perfil" }, color ?: (list.size % PROFILE_COLORS.size), kids, avatar,
        )
        saveProfiles(list + p)
        return p
    }

    /** Muda nome, cor, foto e infantil. Os vínculos só mudam por [linkProfile] e [unlinkProfile]. */
    @Synchronized
    fun updateProfile(p: Profile) =
        saveProfiles(_profiles.value.map { if (it.id == p.id) p.copy(name = p.name.trim().take(20).ifBlank { "Perfil" }, links = it.links) else it })

    /**
     * Apaga o perfil e as preferências dele. Nunca apaga o último. Quem usava os dados dele recebe uma cópia antes
     * e deixa de estar vinculado. O que fica no banco (lista, histórico) quem apaga é o LibraryRepository. Devolve
     * false quando não pôde remover.
     */
    @Synchronized
    fun removeProfile(id: String): Boolean {
        val list = _profiles.value
        if (list.size <= 1 || list.none { it.id == id }) return false
        ProfileSets.dependentsOf(linksMap(), id).forEach { (dep, cats) ->
            cats.forEach { cat -> writeCat(cat, dep, readCat(cat, ownerOf(id, cat))) }
            setLinks(dep) { l -> l - cats.map { it.key }.toSet() }
        }
        val ed = prefs.edit()
        SCOPED_KEYS.forEach { ed.remove(scopedKey(it, id)) }
        ed.apply()
        listOf(ProfileCategory.LIVE, ProfileCategory.DEBRID).forEach { cat ->
            val e = store(cat).edit()
            keysOf(cat).forEach { e.remove(scopedKey(it, id)) }
            e.apply()
        }
        ProfilePhotos.delete(context, id)
        saveProfiles(_profiles.value.filterNot { it.id == id })
        if (_profileId.value == id) selectProfile(_profiles.value.first().id) else dataChanged()
        return true
    }

    // ── Dados por perfil (addons, plugins, catálogo, ao vivo e debrid) ───────────

    private fun linksMap(): Map<String, Map<String, String>> = _profiles.value.associate { it.id to it.links }

    /** Perfil dono dos dados de [profileId] em [cat], seguindo o vínculo (ver [ProfileSets.ownerOf]). */
    fun ownerOf(profileId: String, cat: ProfileCategory): String = ProfileSets.ownerOf(linksMap(), profileId, cat)

    /**
     * Chave de [key] no arquivo da categoria, no espaço do dono dos dados de [profileId]. É o que DebridService,
     * LiveTvRepository e PluginRepository usam, para seguir o perfil e o vínculo sem saber deles.
     */
    fun categoryKey(cat: ProfileCategory, key: String, profileId: String = _profileId.value): String =
        rawKey(cat, key, ownerOf(profileId, cat))

    /** Avisado quando os dados do perfil ativo mudam (troca de perfil, vínculo, cópia ou remoção). */
    fun onProfileDataChanged(listener: () -> Unit) { dataListeners += listener }

    /**
     * Copia [cats] do que [from] vê (seguindo vínculo) para o espaço próprio de [to] e desfaz o vínculo de [to]
     * nessas categorias. Leva chaves de debrid quando DEBRID vai junto. false quando os perfis não servem.
     */
    @Synchronized
    fun copyProfileData(from: String, to: String, cats: Collection<ProfileCategory>, mode: CopyMode = CopyMode.REPLACE): Boolean {
        val ids = _profiles.value.map { it.id }
        if (from == to || from !in ids || to !in ids) return false
        cats.forEach { cat ->
            val src = readCat(cat, ownerOf(from, cat))
            val dst = readCat(cat, ownerOf(to, cat))
            writeCat(cat, to, ProfileSets.copyValues(cat, src, dst, mode, keysOf(cat)))
        }
        setLinks(to) { l -> l - cats.map { it.key }.toSet() }
        dataChanged()
        return true
    }

    /** [profileId] passa a usar os dados de [target] em [cat] (vínculo vivo). false quando criaria ciclo. */
    @Synchronized
    fun linkProfile(profileId: String, cat: ProfileCategory, target: String): Boolean {
        if (!ProfileSets.canLink(linksMap(), profileId, cat, target)) return false
        setLinks(profileId) { it + (cat.key to target) }
        dataChanged()
        return true
    }

    /** Deixa de usar. Copia os dados do dono para o próprio perfil e limpa o vínculo. false sem vínculo. */
    @Synchronized
    fun unlinkProfile(profileId: String, cat: ProfileCategory): Boolean {
        val p = _profiles.value.firstOrNull { it.id == profileId } ?: return false
        if (cat.key !in p.links) return false
        val owner = ownerOf(profileId, cat)
        if (owner != profileId) writeCat(cat, profileId, readCat(cat, owner))
        setLinks(profileId) { it - cat.key }
        dataChanged()
        return true
    }

    /**
     * Antes de gravar em [cats] por importação ou backup. Cada categoria em que o perfil usa os dados de outro vira
     * cópia, para a gravação não cair no dono. Devolve as categorias que deixaram de ser vinculadas.
     */
    @Synchronized
    fun detachForWrite(profileId: String, cats: Collection<ProfileCategory>): List<ProfileCategory> =
        ProfileSets.linkedCategories(linksMap(), profileId, cats).filter { unlinkProfile(profileId, it) }

    private fun setLinks(profileId: String, change: (Map<String, String>) -> Map<String, String>) =
        saveProfiles(_profiles.value.map { if (it.id == profileId) it.copy(links = change(it.links)) else it })

    private fun store(cat: ProfileCategory): android.content.SharedPreferences = when (cat) {
        ProfileCategory.ADDONS, ProfileCategory.CATALOG -> prefs
        ProfileCategory.LIVE -> context.getSharedPreferences("joabtv_live", Context.MODE_PRIVATE)
        ProfileCategory.DEBRID -> context.getSharedPreferences("joabtv_debrid", Context.MODE_PRIVATE)
        ProfileCategory.PLUGINS -> context.getSharedPreferences("jotv_plugins", Context.MODE_PRIVATE)
    }

    private fun keysOf(cat: ProfileCategory): List<String> = when (cat) {
        ProfileCategory.ADDONS, ProfileCategory.CATALOG -> ProfileSets.PREF_KEYS.getValue(cat)
        ProfileCategory.LIVE -> ProfileSets.LIVE_KEYS
        ProfileCategory.DEBRID -> ProfileSets.DEBRID_KEYS
        ProfileCategory.PLUGINS -> listOf(ProfileSets.PLUGIN_KEY)
    }

    /** Chave gravada no arquivo, no espaço de [owner], sem resolver vínculo. Plugins sempre usaram state.idDoPerfil. */
    private fun rawKey(cat: ProfileCategory, key: String, owner: String) =
        if (cat == ProfileCategory.PLUGINS) "${ProfileSets.PLUGIN_KEY}.$owner" else scopedKey(key, owner)

    private fun readCat(cat: ProfileCategory, owner: String): Map<String, Any?> {
        val all = store(cat).all
        val m = keysOf(cat).associateWith { all[rawKey(cat, it, owner)] }.toMutableMap()
        if (cat == ProfileCategory.ADDONS && m[KEY_ADDONS_V2] == null && owner == MAIN_PROFILE) {
            legacyAddons().takeIf { it.isNotEmpty() }?.let { m[KEY_ADDONS_V2] = encodeEntries(it) }
        }
        return m
    }

    private fun writeCat(cat: ProfileCategory, owner: String, values: Map<String, Any?>) {
        val ed = store(cat).edit()
        values.forEach { (k, v) -> putAny(ed, rawKey(cat, k, owner), v) }
        ed.commit()
    }

    private fun putAny(ed: android.content.SharedPreferences.Editor, key: String, v: Any?) {
        when (v) {
            null -> ed.remove(key)
            is String -> ed.putString(key, v)
            is Boolean -> ed.putBoolean(key, v)
            is Int -> ed.putInt(key, v)
            is Long -> ed.putLong(key, v)
            is Float -> ed.putFloat(key, v)
            is Set<*> -> ed.putStringSet(key, v.mapTo(HashSet()) { it.toString() })
        }
    }

    /** Addons no formato antigo (uma URL por linha), só do perfil main. */
    private fun legacyAddons(): List<AddonEntry> =
        (prefs.getString("stremio_addons", null)?.split("\n", ",") ?: emptyList()).map { it.trim() }
            .filter { it.startsWith("http") }.map { AddonEntry(it, true) }

    /**
     * Migração única (marca no aparelho, num arquivo à parte para não contar como preferência salva no
     * onboarded). Cada perfil que não é o main ganha cópia do que era do aparelho e ele ainda não tem. Nada do
     * main sai. Perfil criado depois nasce vazio, porque a marca já está gravada.
     */
    private fun migrateProfiles() {
        val meta = context.getSharedPreferences("joabtv_profiles_meta", Context.MODE_PRIVATE)
        if (meta.getInt("split_version", 0) >= ProfileSets.MIGRATION_VERSION) return
        val ids = readProfiles().map { it.id }
        if (ids.any { it != MAIN_PROFILE }) {
            val main = prefs.all.toMutableMap()
            if (main[KEY_ADDONS_V2] == null) legacyAddons().takeIf { it.isNotEmpty() }?.let { main[KEY_ADDONS_V2] = encodeEntries(it) }
            fun migrate(sp: android.content.SharedPreferences, keys: List<String>, values: Map<String, Any?>) {
                val ed = sp.edit()
                ProfileSets.migrationCopies(ids, keys, values) { p, k -> sp.contains(scopedKey(k, p)) }
                    .forEach { (p, k, v) -> putAny(ed, scopedKey(k, p), v) }
                ed.commit()
            }
            migrate(prefs, ProfileSets.MIGRATED_PREF_KEYS, main)
            listOf(ProfileCategory.LIVE, ProfileCategory.DEBRID).forEach { cat -> store(cat).let { migrate(it, keysOf(cat), it.all) } }
        }
        meta.edit().putInt("split_version", ProfileSets.MIGRATION_VERSION).commit()
    }

    /** Recarrega o que o perfil ativo guarda em memória e avisa os outros repositórios. */
    private fun dataChanged() {
        _addons.value = addonEntriesOf(_profileId.value)
        _catalogOn.value = prefs.getBoolean(sk("jotv_catalog_on"), true)
        _addonMeta.value = HomeLayout.decodeAddons(prefs.getString(sk("addon_meta_v1"), null))
        _simklLibrary.value = prefs.getString(sk("simkl_library_v1"), "").orEmpty()
        refreshLayout()
        dataListeners.forEach { runCatching { it() } }
    }

    fun selectProfile(id: String) {
        if (_profiles.value.none { it.id == id }) return
        prefs.edit().putString("profile", id).apply()
        _profileId.value = id
        dataChanged()
        _appearance.value = readAppearance()
        _heroTrailer.value = prefs.getBoolean(sk("pref_hero_trailer"), true)
        _menuAddons.value = prefs.getBoolean(sk("pref_menu_addons"), true)
        _posterTemplate.value = prefs.getString(sk("pref_poster_template"), "").orEmpty()
        _importLog.value = readImportLog()
    }

    private fun readAppearance() = AppearancePreferences(
        theme = AppTheme.fromKey(prefs.getString(sk("pref_theme"), null)),
        motion = InterfaceMotion.fromKey(prefs.getString(sk("pref_motion"), null)),
        menu = MenuStyle.fromKey(prefs.getString(sk("pref_menu_style"), null)),
        uiSize = InterfaceSize.fromKey(prefs.getString(sk("pref_ui_size"), null)),
    )

    // Registro do que veio de cada conta (por perfil). Troca junto com o perfil, em selectProfile.
    private fun readImportLog() = com.joabtv.app.data.accounts.ImportLog.decode(prefs.getString(sk("import_log_v1"), null))

    private val _importLog = MutableStateFlow(readImportLog())
    val importLogFlow: StateFlow<com.joabtv.app.data.accounts.ImportLog> = _importLog.asStateFlow()
    val importLog: com.joabtv.app.data.accounts.ImportLog get() = _importLog.value

    /**
     * Registro de importação de um perfil pelo id, sem depender de qual é o ativo agora. O sync lê o do perfil que ele está
     * atendendo. Em selectProfile o id do perfil troca antes do registro, e quem lê o registro ativo logo em seguida
     * pegaria o do perfil anterior (e misturaria o perfil do Nuvio de um com o histórico do outro).
     */
    fun importLogOf(profileId: String): com.joabtv.app.data.accounts.ImportLog =
        com.joabtv.app.data.accounts.ImportLog.decode(prefs.getString(scopedKey("import_log_v1", profileId), null))

    private fun writeImportLog(v: com.joabtv.app.data.accounts.ImportLog, profileId: String = _profileId.value) {
        prefs.edit().putString(scopedKey("import_log_v1", profileId), v.encode()).apply()
        if (profileId == _profileId.value) _importLog.value = v
    }

    /**
     * Grava o resultado de uma parte assim que ela termina. Duas contas podem trazer ao mesmo tempo, daí o synchronized.
     * [profileId] é o perfil de destino da importação (o ativo por padrão).
     */
    @Synchronized
    fun recordImport(
        account: String, part: String, rec: com.joabtv.app.data.accounts.PartRecord,
        email: String, profile: String, now: Long = System.currentTimeMillis(), profileId: String = _profileId.value,
    ) = writeImportLog(importLogOf(profileId).put(account, part, rec, email, profile, now), profileId)

    @Synchronized
    fun setNuvioPick(p: com.joabtv.app.data.accounts.NuvioPick, profileId: String = _profileId.value) =
        writeImportLog(importLogOf(profileId).withPick(p), profileId)

    private val _appearance = MutableStateFlow(readAppearance())
    val appearanceFlow: StateFlow<AppearancePreferences> = _appearance.asStateFlow()

    var appearance: AppearancePreferences
        get() = _appearance.value
        set(value) {
            prefs.edit().putString(sk("pref_theme"), value.theme.key)
                .putString(sk("pref_motion"), value.motion.key)
                .putString(sk("pref_menu_style"), value.menu.key)
                .putString(sk("pref_ui_size"), value.uiSize.key).apply()
            _appearance.value = value
        }

    // ── Diagnóstico (do aparelho) ─────────────────────────────────────────────

    /** Medidor de quadros no canto da tela, para medir o desempenho no aparelho real. */
    private val _frameMeter = MutableStateFlow(prefs.getBoolean("pref_frame_meter", false))
    val frameMeterFlow: StateFlow<Boolean> = _frameMeter.asStateFlow()
    var frameMeter: Boolean
        get() = _frameMeter.value
        set(value) { prefs.edit().putBoolean("pref_frame_meter", value).apply(); _frameMeter.value = value }

    /**
     * Voltar no vídeo sem esperar (cache da sessão do player). Nulo enquanto ninguém mexeu, e quem lê resolve pelo modo
     * TV (ligado no celular, desligado na TV). O padrão nunca é gravado, porque qualquer chave salva conta no [onboarded].
     */
    var playCache: Boolean?
        get() = playCacheOf(prefs)
        set(value) { prefs.edit().apply { if (value == null) remove(KEY_PLAY_CACHE) else putBoolean(KEY_PLAY_CACHE, value) }.apply() }

    // ── Reprodução (por perfil) ───────────────────────────────────────────────

    /** Áudio preferido das fontes. "any", "dub" ou "leg". */
    var audioPref: String
        get() = prefs.getString(sk("pref_audio"), "any") ?: "any"
        set(value) { prefs.edit().putString(sk("pref_audio"), value).apply() }

    /** Qualidade máxima (0 sem limite, 2160, 1080 ou 720). */
    var maxQuality: Int
        get() = prefs.getInt(sk("pref_max_quality"), 0)
        set(value) { prefs.edit().putInt(sk("pref_max_quality"), value).apply() }

    /**
     * Como o Assistir escolhe a fonte. "quality" é a melhor qualidade de qualquer addon (o de sempre) e "addon" segue a
     * ordem de Gerenciar addons, com o primeiro como preferido e os seguintes de reserva.
     */
    var autoPick: String
        get() = if (prefs.getString(sk("pref_auto_pick"), "quality") == "addon") "addon" else "quality"
        set(value) { prefs.edit().putString(sk("pref_auto_pick"), if (value == "addon") "addon" else "quality").apply() }

    /** Idioma da faixa de som que o player escolhe (código do OpenSubtitles, ver [SubLangs]). "orig" deixa a do arquivo. */
    var audioLang: String
        // Sem escolha, quem prefere legendado fica com a faixa do arquivo e o resto com português do Brasil.
        get() = prefs.getString(sk("pref_audio_lang"), null)?.takeIf { it == "orig" || SubLangs.of(it) != null } ?: if (audioPref == "leg") "orig" else "pob"
        set(value) { prefs.edit().putString(sk("pref_audio_lang"), value).apply() }

    /**
     * Trailer mudo no destaque da Início. Observável porque a Início fica viva enquanto a pessoa
     * muda a opção em Configurações ou em Personalizar Início, e antes só via a troca ao reabrir o app.
     */
    // Aba Addons no menu da TV (por perfil). Desligada, os addons seguem em Configurações, em Seu catálogo.
    private val _menuAddons = MutableStateFlow(prefs.getBoolean(sk("pref_menu_addons"), true))
    val menuAddonsFlow: StateFlow<Boolean> = _menuAddons.asStateFlow()
    var menuAddons: Boolean
        get() = _menuAddons.value
        set(value) { prefs.edit().putBoolean(sk("pref_menu_addons"), value).apply(); _menuAddons.value = value }

    private val _heroTrailer = MutableStateFlow(prefs.getBoolean(sk("pref_hero_trailer"), true))
    val heroTrailerFlow: StateFlow<Boolean> = _heroTrailer.asStateFlow()
    var heroTrailer: Boolean
        get() = _heroTrailer.value
        set(value) { prefs.edit().putBoolean(sk("pref_hero_trailer"), value).apply(); _heroTrailer.value = value }

    /**
     * Modelo de URL do pôster (PostersPlus e parecidos), por perfil. Vazio é desligado. Leva chaves de API
     * escritas por extenso, então fica fora do backup e da sincronia e nunca vai para o item nem para o log.
     */
    private val _posterTemplate = MutableStateFlow(prefs.getString(sk("pref_poster_template"), "").orEmpty())
    val posterTemplateFlow: StateFlow<String> = _posterTemplate.asStateFlow()
    var posterTemplate: String
        get() = _posterTemplate.value
        set(value) {
            val v = value.trim().take(1200)
            prefs.edit().putString(sk("pref_poster_template"), v).apply()
            _posterTemplate.value = v
        }

    /** Legenda ligada ou não, lembrada entre episódios e sessões do mesmo perfil. */
    var subtitleOn: Boolean
        get() = prefs.getBoolean(sk("pref_subtitle_on"), false)
        set(value) { prefs.edit().putBoolean(sk("pref_subtitle_on"), value).apply() }

    /** Idioma em que a legenda liga sozinha, código do OpenSubtitles (ver [SubLangs]). */
    var subLang: String
        get() = prefs.getString(sk("pref_sub_lang"), null)?.takeIf { SubLangs.of(it) != null } ?: SubLangs.DEFAULT
        set(value) { prefs.edit().putString(sk("pref_sub_lang"), value).apply() }

    /** Liga sozinha a legenda forçada (só as falas em outro idioma) no idioma do perfil, quando a completa não ligou. */
    var forcedSubs: Boolean
        get() = prefs.getBoolean(sk("pref_forced_subs"), true)
        set(value) { prefs.edit().putBoolean(sk("pref_forced_subs"), value).apply() }

    /** Compara a legenda de fora com a legenda do próprio vídeo e acerta o atraso sozinho. Desligada por padrão (calibração de 06/12). O botão do player vale sempre. */
    var subAutoSync: Boolean
        get() = prefs.getBoolean(sk("pref_sub_auto_sync"), false)
        set(value) { prefs.edit().putBoolean(sk("pref_sub_auto_sync"), value).apply() }

    /** Fontes na ordem da preferência do perfil (estável, igual ao sortSources do webOS). */
    fun sortStreams(list: List<com.joabtv.app.data.remote.StremioStream>) =
        com.joabtv.app.data.remote.sortByPrefs(list, audioPref, maxQuality, { it.label }, { it.qualityRank })

    /** Sessão do Trakt do perfil (JSON cru). Vazio sem login. */
    var traktSession: String
        get() = prefs.getString(sk("trakt_v1"), "") ?: ""
        set(value) { prefs.edit().putString(sk("trakt_v1"), value).apply() }

    var autoSwitchSources: Boolean
        get() = prefs.getBoolean(sk("pref_auto_switch"), true)
        set(value) { prefs.edit().putBoolean(sk("pref_auto_switch"), value).apply() }

    /** Fontes só no player. A página do título fica sem a lista e o Assistir escolhe sozinho (ver showDetailSources). */
    var sourcesInPlayer: Boolean
        get() = prefs.getBoolean(sk(SOURCES_IN_PLAYER_KEY), SOURCES_IN_PLAYER_DEFAULT)
        set(value) { prefs.edit().putBoolean(sk(SOURCES_IN_PLAYER_KEY), value).apply() }

    /** Pula sozinho a abertura e o encerramento de séries e animes (marcas do IntroDB, SkipDB, Anime-Skip ou a marcada). */
    var autoSkipSegments: Boolean
        get() = prefs.getBoolean(sk("pref_auto_skip"), false)
        set(value) { prefs.edit().putBoolean(sk("pref_auto_skip"), value).apply() }

    /** Nome da fonte própria da legenda (ver SubFonts). Vazio é a fonte do app. Do aparelho, porque o arquivo é um só. */
    var subFontName: String
        get() = prefs.getString("pref_sub_font", "") ?: ""
        set(value) { prefs.edit().putString("pref_sub_font", value).apply() }

    var sourceTimeoutSec: Int
        get() = prefs.getInt(sk("pref_source_timeout"), 12)
        set(value) { prefs.edit().putInt(sk("pref_source_timeout"), value).apply() }

    // Chave nova em 19/12. A antiga ("pref_auto_upgrade") nascia ligada e ia no backup, então todo mundo volta para
    // desligado e só liga quem escolher de novo.
    var autoUpgradeQuality: Boolean
        get() = prefs.getBoolean(sk("pref_auto_upgrade_on"), false)
        set(value) { prefs.edit().putBoolean(sk("pref_auto_upgrade_on"), value).apply() }

    var debridCachedOnly: Boolean
        get() = prefs.getBoolean(sk("pref_debrid_cached_only"), true)
        set(value) { prefs.edit().putBoolean(sk("pref_debrid_cached_only"), value).apply() }

    var simklToken: String
        get() = prefs.getString(sk("pref_simkl_token"), "").orEmpty()
        set(value) { prefs.edit().putString(sk("pref_simkl_token"), value).apply() }

    var trackerSessions: String
        get() = prefs.getString(sk("pref_tracker_sessions"), "{}").orEmpty()
        set(value) { prefs.edit().putString(sk("pref_tracker_sessions"), value).apply() }

    fun trackerSessionsOf(profileId: String): String = prefs.getString(scopedKey("pref_tracker_sessions", profileId), "{}").orEmpty()

    /** Sessão renovada de um serviço, no perfil que pediu, que pode não ser mais o aberto. [tokenKey] é a preferência do token dele. */
    fun setTrackerSession(profileId: String, sessions: String, tokenKey: String, token: String) {
        prefs.edit().putString(scopedKey("pref_tracker_sessions", profileId), sessions).putString(scopedKey(tokenKey, profileId), token).apply()
    }

    fun historyHidden(profileId: String = _profileId.value): String =
        prefs.getString(scopedKey("history_hidden_v1", profileId), "{}").orEmpty()

    fun setHistoryHidden(value: String, profileId: String = _profileId.value) {
        prefs.edit().putString(scopedKey("history_hidden_v1", profileId), value).apply()
    }

    fun watchedMovieIds(profileId: String = _profileId.value): Set<Int> =
        prefs.getStringSet(scopedKey("watched_movies_v1", profileId), emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }.toSet()

    fun saveWatchedMovies(ids: Set<Int>, profileId: String = _profileId.value) {
        prefs.edit().putStringSet(scopedKey("watched_movies_v1", profileId), ids.filter { it > 0 }.map(Int::toString).toSet()).apply()
    }

    var mdblistKey: String
        get() = prefs.getString(sk("pref_mdblist_key"), "").orEmpty()
        set(value) { prefs.edit().putString(sk("pref_mdblist_key"), value).apply() }

    var wetrakrKey: String
        get() = prefs.getString(sk("pref_wetrakr_key"), "").orEmpty()
        set(value) { prefs.edit().putString(sk("pref_wetrakr_key"), value).apply() }

    var publicmetadbKey: String
        get() = prefs.getString(sk("pref_publicmetadb_key"), "").orEmpty()
        set(value) { prefs.edit().putString(sk("pref_publicmetadb_key"), value).apply() }

    var platformMode: PlatformMode
        get() = PlatformMode.valueOf(prefs.getString("platform_mode", PlatformMode.AUTO.name)!!)
        set(value) { prefs.edit().putString("platform_mode", value.name).apply() }

    /**
     * Já passou pela tela de nome + plataforma na primeira abertura. Só pergunta uma vez.
     * Sem a chave ainda (app nunca gravou nada), o padrão olha se já existe QUALQUER
     * preferência salva. Instalação zerada = prefs vazio = pergunta. Quem já usa o app
     * (ou restaurou backup) já tem alguma chave salva, então não pergunta de novo.
     */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", prefs.all.isNotEmpty())
        set(value) { prefs.edit().putBoolean("onboarded", value).apply() }

    // ── PIN dos pais ─────────────────────────────────────────────────────────
    // Vale pro aparelho inteiro (não é por perfil): trava sair do infantil e abrir
    // Addons/TMDB/Aparelho nas Configurações enquanto o perfil infantil está ativo.
    // Hash simples (SHA-256 com um sal fixo do app), suficiente pra um gate de uso doméstico,
    // não é cofre contra ataque sério. "" = nenhum PIN definido ainda (gate desligado).
    var parentalPinHash: String
        get() = prefs.getString("parental_pin_hash", "") ?: ""
        set(value) { prefs.edit().putString("parental_pin_hash", value).apply() }

    val hasParentalPin: Boolean get() = parentalPinHash.isNotBlank()

    fun hashPin(pin: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256")
            .digest(("jotv-parental-pin:$pin").toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun setParentalPin(pin: String) { parentalPinHash = hashPin(pin) }
    fun clearParentalPin() { parentalPinHash = "" }
    fun checkParentalPin(pin: String): Boolean = hasParentalPin && parentalPinHash == hashPin(pin)

    var customTmdbApiKey: String
        get() = prefs.getString("tmdb_api_key", "").orEmpty().trim().takeUnless { it == DEFAULT_TMDB_KEY }.orEmpty()
        set(value) {
            val key = value.trim()
            prefs.edit().apply {
                if (key.isBlank() || key == DEFAULT_TMDB_KEY) remove("tmdb_api_key")
                else putString("tmdb_api_key", key)
            }.apply()
        }

    var tmdbApiKey: String
        get() = customTmdbApiKey.ifBlank { DEFAULT_TMDB_KEY }
        set(value) { customTmdbApiKey = value }

    /**
     * Addons Stremio (uma URL de manifest por linha).
     * Ausente (nunca configurado) → padrões. Campo vazio ("") → usuário OPTOU POR NENHUM.
     * Mantido por compatibilidade; a fonte de verdade agora é [addonEntries] (com ordem e ativo).
     */
    var stremioAddons: String
        get() = addonEntries.joinToString("\n") { it.url }
        set(value) {
            val urls = value.split("\n", ",").map { it.trim() }.filter { it.startsWith("http") }
            // Preserva o estado "ativo" dos que já existiam.
            val prev = addonEntries.associateBy { it.url }
            addonEntries = urls.map { AddonEntry(it, prev[it]?.enabled ?: true) }
        }

    /** URLs dos addons ATIVOS, na ordem de prioridade definida pelo usuário. */
    fun stremioAddonList(): List<String> = addonEntries.filter { it.enabled }.map { it.url }

    /** Últimas buscas do usuário, mais recente primeiro. Alimenta a tela de busca vazia. */
    var recentSearches: List<String>
        get() = prefs.getString(sk(KEY_RECENT_SEARCHES), "").orEmpty()
            .split("\n").map { it.trim() }.filter { it.isNotBlank() }
        set(value) {
            val clean = value.map { it.trim() }.filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }.take(MAX_RECENT_SEARCHES)
            prefs.edit().putString(sk(KEY_RECENT_SEARCHES), clean.joinToString("\n")).apply()
        }

    /** Empurra uma consulta para o topo do histórico (sem duplicar). */
    fun pushRecentSearch(query: String) {
        val q = query.trim()
        if (q.length < 2) return
        recentSearches = listOf(q) + recentSearches.filterNot { it.equals(q, ignoreCase = true) }
    }

    // ── Abertura das séries ───────────────────────────────────────────────────
    // Não existe API pública de timestamp de intro fora do AniSkip (só anime). Então o app
    // aprende sozinho: quando o usuário arrasta a barra pra frente no começo do episódio,
    // esse pulo vira o marcador da série e nos próximos episódios vira o botão "Pular abertura".

    /** Abertura aprendida da série (inicioMs, fimMs). null enquanto o usuário nunca pulou. */
    fun introMarker(tmdbId: Int): Pair<Long, Long>? {
        if (tmdbId <= 0) return null
        val raw = prefs.getString(sk(KEY_INTRO_MARKS), null) ?: return null
        val arr = runCatching { org.json.JSONObject(raw).optJSONArray(tmdbId.toString()) }.getOrNull() ?: return null
        if (arr.length() < 2) return null
        val start = arr.optLong(0, -1L)
        val end = arr.optLong(1, -1L)
        return if (start >= 0 && end > start) start to end else null
    }

    /** Grava a abertura da série (sobrescreve a anterior, o último pulo é o mais confiável). */
    fun saveIntroMarker(tmdbId: Int, startMs: Long, endMs: Long) {
        if (tmdbId <= 0 || endMs <= startMs) return
        val root = runCatching { org.json.JSONObject(prefs.getString(sk(KEY_INTRO_MARKS), null) ?: "{}") }
            .getOrDefault(org.json.JSONObject())
        root.put(tmdbId.toString(), org.json.JSONArray().put(startMs).put(endMs))
        prefs.edit().putString(sk(KEY_INTRO_MARKS), root.toString()).apply()
    }

    // ── Legenda e som de outra fonte (player) ─────────────────────────────────

    /** Tamanho da legenda (0,8 pequena, 1 média, 1,25 grande, 1,5 muito grande). */
    var subSize: Float
        get() = prefs.getFloat(sk("sub_size"), 1f)
        set(value) { prefs.edit().putFloat(sk("sub_size"), value).apply() }

    /** Fundo escuro atrás da legenda. */
    var subBg: Boolean
        get() = prefs.getBoolean(sk("sub_bg"), true)
        set(value) { prefs.edit().putBoolean(sk("sub_bg"), value).apply() }

    /** Melhorar imagem do player (nitidez, contraste, cores e brilho) deste perfil. Vazio quer dizer desligado, que é como nasce. */
    var imageEnhance: String
        get() = prefs.getString(sk("image_enhance_v1"), "") ?: ""
        set(value) { prefs.edit().putString(sk("image_enhance_v1"), value).apply() }

    /** Ajustes de som do player deste perfil, no formato de AudioFxSettings.encode. Vazio é o padrão. */
    var audioFx: String
        get() = prefs.getString(sk("audio_fx_v1"), "") ?: ""
        set(value) { prefs.edit().putString(sk("audio_fx_v1"), value).apply() }

    /** Escolhas de som de outra fonte por título, chave "TIPO:tmdbId". */
    var extAudioPicks: Map<String, ExtAudioPick>
        get() = runCatching {
            val o = org.json.JSONObject(prefs.getString(sk("ext_audio_v1"), null) ?: "{}")
            o.keys().asSequence().associateWith { k ->
                val v = o.getJSONObject(k)
                ExtAudioPick(v.getString("s"), v.optDouble("d", 0.0), v.optLong("t", 0L))
            }
        }.getOrDefault(emptyMap())
        set(value) {
            val o = org.json.JSONObject()
            value.forEach { (k, p) -> o.put(k, org.json.JSONObject().put("s", p.sig).put("d", p.delaySec).put("t", p.at)) }
            prefs.edit().putString(sk("ext_audio_v1"), o.toString()).apply()
        }

    /** Ajustes à mão da legenda de fora por par, chave de subPairKey. Fica fora do backup, como o som de outra fonte. */
    var subSyncPicks: Map<String, SubSyncPick>
        get() = runCatching {
            val o = org.json.JSONObject(prefs.getString(sk("sub_sync_v1"), null) ?: "{}")
            o.keys().asSequence().associateWith { k ->
                val v = o.getJSONObject(k)
                SubSyncPick(v.optDouble("d", 0.0), v.optInt("s", 0), v.optLong("at", 0L))
            }
        }.getOrDefault(emptyMap())
        set(value) {
            val o = org.json.JSONObject()
            value.forEach { (k, p) -> o.put(k, org.json.JSONObject().put("d", p.delaySec).put("s", p.scale).put("at", p.at)) }
            prefs.edit().putString(sk("sub_sync_v1"), o.toString()).apply()
        }

    /**
     * Lista completa de addons (ordem = prioridade, 1º é tentado primeiro) com o flag de ativo.
     * Guardada em JSON. Migra automaticamente do formato antigo (uma URL por linha).
     */
    var addonEntries: List<AddonEntry>
        get() = addonEntriesOf(_profileId.value)
        set(value) = setAddonEntries(value, _profileId.value)

    // Escolha do item 7 do contrato. Escrever em outro perfil (importação para um perfil que não é o ativo) é
    // parâmetro explícito profileId nas funções de addon, catálogo e registro, com o ativo como padrão. Nada de
    // estado global trocado por um instante, que a interface poderia pisar no meio.

    /** Addons de um perfil (seguindo o vínculo). Instalação nova entra sem addon nenhum. */
    fun addonEntriesOf(profileId: String): List<AddonEntry> {
        val raw = prefs.getString(keyFor(KEY_ADDONS_V2, profileId), null)
        if (raw != null) return decodeEntries(raw)
        // Formato legado (texto com uma URL por linha), que só o main pode ter.
        return if (ownerOf(profileId, ProfileCategory.ADDONS) == MAIN_PROFILE) legacyAddons() else emptyList()
    }

    fun setAddonEntries(value: List<AddonEntry>, profileId: String = _profileId.value) {
        val clean = value.distinctBy { it.url }
        prefs.edit().putString(keyFor(KEY_ADDONS_V2, profileId), encodeEntries(clean)).apply()
        if (sharesWithActive(profileId, ProfileCategory.ADDONS)) _addons.value = clean
        refreshLayout()
    }

    /** O perfil grava no mesmo lugar que o ativo (é o ativo ou usa os mesmos dados). */
    private fun sharesWithActive(profileId: String, cat: ProfileCategory) = ownerOf(profileId, cat) == ownerOf(_profileId.value, cat)

    private val _addons = MutableStateFlow(addonEntries)
    /** Lista de addons que avisa quem observa. A loja instala e o gerenciador já vê. */
    val addons: StateFlow<List<AddonEntry>> = _addons.asStateFlow()

    /** Posição do addon pela URL ou pelo id do manifest. -1 se não está instalado. */
    fun addonIndex(url: String, id: String = "", profileId: String = _profileId.value): Int = addonEntriesOf(profileId).indexOfFirst {
        it.url.equals(url, true) || (id.isNotBlank() && it.id == id)
    }

    /**
     * Instala no fim da fila, ou troca a URL no lugar quando o mesmo addon já existe.
     * Os catálogos de addon instalado daqui em diante entram ligados na Início.
     */
    fun installAddon(url: String, id: String = "", profileId: String = _profileId.value) {
        // Primeira vez deste perfil. O que já existe não vira Nova em Minha Início, só o que o addon trouxer.
        if (homeSeenOf(profileId) == null) setHomeSeen(computeLayout(profileId).mapTo(HashSet()) { it.key }, profileId)
        val list = addonEntriesOf(profileId).toMutableList()
        val i = addonIndex(url, id, profileId)
        if (i >= 0) list[i] = AddonEntry(url, true, id.ifBlank { list[i].id })
        else list += AddonEntry(url, true, id)
        setAutoOnBases(autoOnBasesOf(profileId) + baseOf(url), profileId)
        setAddonEntries(list, profileId)
    }

    /**
     * Perfis cuja Início segue a lista de addons do ativo (ele e quem usa os addons dele). Cada catálogo
     * guardado entra uma vez só, mesmo com dois perfis usando o mesmo catálogo.
     */
    private fun catalogOwnersOfActiveAddons(): Set<String> {
        val addonOwner = ownerOf(_profileId.value, ProfileCategory.ADDONS)
        return _profiles.value.filter { ownerOf(it.id, ProfileCategory.ADDONS) == addonOwner }
            .mapTo(LinkedHashSet()) { ownerOf(it.id, ProfileCategory.CATALOG) }
    }

    /**
     * Remove o addon do perfil ativo. As fileiras dele saem só da Início dos perfis que usam esta lista de addons
     * (o ativo e quem está vinculado a ela), depois da confirmação da tela.
     */
    fun removeAddon(url: String, id: String = "") {
        val i = addonIndex(url, id)
        if (i < 0) return
        val gone = addonEntries[i]
        val base = baseOf(gone.url)
        autoOnBases = autoOnBases - base
        // Assim uma reinstalação volta com o teto de 10 e não com o liga e desliga de antes.
        val ed = prefs.edit()
        catalogOwnersOfActiveAddons().forEach { owner ->
            val k = scopedKey("home_layout_v1", owner)
            HomeLayout.decode(prefs.getString(k, null))?.let { list -> ed.putString(k, HomeLayout.encode(HomeLayout.dropBase(list, base))) }
        }
        ed.apply()
        addonEntries = addonEntries.filterIndexed { idx, _ -> idx != i }
    }

    private fun baseOf(url: String) = url.trim().removeSuffix("/manifest.json").trimEnd('/')

    /**
     * Addon que mudou de URL (token novo, host novo). As fileiras dele na Início dos perfis que usam esta lista
     * de addons passam para a base nova, com o liga e desliga e o nome que cada perfil escolheu.
     */
    fun rebaseAddon(oldUrl: String, newUrl: String) {
        val old = baseOf(oldUrl)
        val new = baseOf(newUrl)
        if (old == new) return
        val ed = prefs.edit()
        catalogOwnersOfActiveAddons().forEach { owner ->
            val k = scopedKey("home_layout_v1", owner)
            HomeLayout.decode(prefs.getString(k, null))?.let { list ->
                ed.putString(k, HomeLayout.encode(list.map { r ->
                    val ref = r.ref
                    if (ref != null && ref.base == old) ref.copy(base = new).let { nr -> r.copy(key = nr.key, ref = nr) } else r
                }))
            }
            val hk = scopedKey("home_hero_v1", owner)
            val hero = prefs.getString(hk, "").orEmpty()
            if (hero.startsWith("$old|")) ed.putString(hk, new + hero.removePrefix(old))
        }
        ed.apply()
        if (old in autoOnBases) autoOnBases = autoOnBases - old + new
        refreshLayout()
    }

    /**
     * Mensagem de addon instalado, a mesma na loja, no link e na importação das contas. O total é o de catálogos aceitos
     * do manifest, que no addon com catálogos fora da Início passa do total registrado.
     */
    fun installText(name: String, url: String): String {
        val base = baseOf(url)
        val rows = homeLayout.filter { it.ref?.base == base }
        return HomeLayout.installText(name, rows.count { it.enabled }, _addonMeta.value[base]?.catalogs?.size ?: rows.size)
    }

    // ── Catálogo JOTV (o catálogo próprio do app, fixo e desligável como um addon) ──
    private val _catalogOn = MutableStateFlow(prefs.getBoolean(sk("jotv_catalog_on"), true))
    /** Catálogo JOTV ligado (por perfil). Desligado, as fileiras do TMDB somem da Início do perfil. */
    val catalogOnFlow: StateFlow<Boolean> = _catalogOn.asStateFlow()
    var catalogOn: Boolean
        get() = _catalogOn.value
        set(value) { prefs.edit().putBoolean(sk("jotv_catalog_on"), value).apply(); _catalogOn.value = value }

    // ── Manifests guardados (nome e catálogos de cada addon, para a Início abrir sem rede) ──
    private val _addonMeta = MutableStateFlow(HomeLayout.decodeAddons(prefs.getString(sk("addon_meta_v1"), null)))
    val addonMetaFlow: StateFlow<Map<String, CachedAddon>> = _addonMeta.asStateFlow()

    // ── Biblioteca do Simkl (status de cada título), por perfil. SimklLibrary lê e escreve o texto. ──
    private val _simklLibrary = MutableStateFlow(prefs.getString(sk("simkl_library_v1"), "").orEmpty())
    val simklLibraryFlow: StateFlow<String> = _simklLibrary.asStateFlow()

    /** Guarda a biblioteca do perfil. Só o perfil ativo mexe no que a tela vê. */
    fun setSimklLibrary(json: String, profileId: String = _profileId.value) {
        prefs.edit().putString(keyFor("simkl_library_v1", profileId), json).apply()
        if (profileId == _profileId.value) _simklLibrary.value = json
    }

    /** Manifests guardados de um perfil qualquer (a Início da conta Nuvio registra catálogo por aqui). */
    fun addonMetaOf(profileId: String): Map<String, CachedAddon> =
        if (sharesWithActive(profileId, ProfileCategory.ADDONS)) _addonMeta.value
        else HomeLayout.decodeAddons(prefs.getString(keyFor("addon_meta_v1", profileId), null))

    /**
     * Guarda o que o manifest diz. Chamado toda vez que um manifest é lido com sucesso, às vezes
     * vários ao mesmo tempo (o gerenciador lê todos em paralelo), daí o synchronized. [profileId] serve
     * para a importação que instala addon em outro perfil.
     */
    fun cacheManifest(
        url: String, name: String, catalogs: List<com.joabtv.app.data.remote.AddonCatalog>, id: String = "",
        profileId: String = _profileId.value,
    ) {
        val base = baseOf(url)
        val now = CachedAddon(name, catalogs, id)
        synchronized(_addonMeta) {
            val cur = addonMetaOf(profileId)
            if (cur[base] == now) return
            val map = cur + (base to now)
            prefs.edit().putString(keyFor("addon_meta_v1", profileId), HomeLayout.encodeAddons(map)).apply()
            if (sharesWithActive(profileId, ProfileCategory.ADDONS)) _addonMeta.value = map
        }
        refreshLayout()
    }

    /** Bases de addon instalado depois da Início personalizável. Catálogo novo deles entra ligado. */
    private var autoOnBases: Set<String>
        get() = autoOnBasesOf(_profileId.value)
        set(value) = setAutoOnBases(value, _profileId.value)

    private fun autoOnBasesOf(profileId: String): Set<String> =
        prefs.getStringSet(keyFor("home_auto_on_v1", profileId), emptySet()).orEmpty()

    private fun setAutoOnBases(value: Set<String>, profileId: String) {
        prefs.edit().putStringSet(keyFor("home_auto_on_v1", profileId), value.toSet()).apply()
    }

    // ── Início personalizável (por perfil) ────────────────────────────────────
    /** De onde vem o destaque do topo. Vazio = automático (em alta do JOTV ou a 1ª fileira). */
    private val _heroSource = MutableStateFlow(prefs.getString(sk("home_hero_v1"), "").orEmpty())
    val heroSourceFlow: StateFlow<String> = _heroSource.asStateFlow()
    var heroSource: String
        get() = _heroSource.value
        set(value) { prefs.edit().putString(sk("home_hero_v1"), value).apply(); _heroSource.value = value }

    // ── Coleções (formato do Nuvio), por perfil. Antes do layout, que conta com elas. ──
    private fun readCollections(profileId: String = _profileId.value): List<com.joabtv.app.data.collections.MediaCollection> =
        prefs.getString(keyFor("collections_v1", profileId), null)
            ?.let { com.joabtv.app.data.collections.CollectionsJson.parse(it).getOrNull() }
            .orEmpty()

    private val _collections = MutableStateFlow(readCollections())
    val collectionsFlow: StateFlow<List<com.joabtv.app.data.collections.MediaCollection>> = _collections.asStateFlow()

    /** Coleções de um perfil qualquer (a importação para outro perfil lê e grava por aqui). */
    fun collectionsOf(profileId: String): List<com.joabtv.app.data.collections.MediaCollection> = readCollections(profileId)

    fun saveCollections(list: List<com.joabtv.app.data.collections.MediaCollection>, profileId: String = _profileId.value, live: Boolean = true) {
        prefs.edit().putString(keyFor("collections_v1", profileId), com.joabtv.app.data.collections.CollectionsJson.encode(list)).apply()
        if (live) refreshLayout()
    }

    private val _homeLayout = MutableStateFlow(computeLayout())
    /** Todas as fileiras do perfil na ordem escolhida, ligadas ou não. */
    val homeLayoutFlow: StateFlow<List<HomeRowPref>> = _homeLayout.asStateFlow()
    val homeLayout: List<HomeRowPref> get() = _homeLayout.value

    /** Liga ou desliga a fileira. [ref] serve para catálogo que ainda não estava na lista. */
    fun setHomeRowEnabled(key: String, on: Boolean, ref: HomeCatalogRef? = null) {
        val cur = homeLayout
        saveLayout(
            if (cur.any { it.key == key }) cur.map { if (it.key == key) it.copy(enabled = on) else it }
            else if (ref != null) cur + HomeRowPref(key, on, "", ref) else cur
        )
    }

    /** Dá outro nome à fileira. Vazio volta ao nome original. */
    fun renameHomeRow(key: String, title: String) =
        saveLayout(homeLayout.map { if (it.key == key) it.copy(title = title.trim().take(60)) else it })

    fun moveHomeRow(key: String, delta: Int, visible: (HomeRowPref) -> Boolean = { true }) {
        val cur = homeLayout
        val moved = HomeLayout.move(cur, key, delta, visible)
        if (moved !== cur) saveLayout(moved)
    }

    /** Volta ao padrão. Ordem original, nomes e destaque limpos e as sugestões do JOTV religadas. */
    fun resetHomeLayout() {
        saveLayout(HomeLayout.reset(homeLayout))
        heroSource = ""
        catalogOn = true
    }

    /** Foto do que Voltar ao padrão muda, para o Desfazer. */
    class HomeSnapshot internal constructor(val profileId: String, val layout: String?, val hero: String, val catalogOn: Boolean)

    fun homeSnapshot() = HomeSnapshot(_profileId.value, prefs.getString(sk("home_layout_v1"), null), heroSource, catalogOn)

    /** Devolve a foto de [homeSnapshot]. Ignora quando o perfil ativo já é outro. */
    fun restoreHome(s: HomeSnapshot) {
        if (s.profileId != _profileId.value) return
        val ed = prefs.edit()
        if (s.layout == null) ed.remove(sk("home_layout_v1")) else ed.putString(sk("home_layout_v1"), s.layout)
        ed.apply()
        heroSource = s.hero
        catalogOn = s.catalogOn
        refreshLayout()
    }

    /**
     * Liga ou desliga várias fileiras de uma vez, gravando uma vez só. Ao ligar, o catálogo de [refs] que ainda não estava
     * na lista entra registrado. Desligar não registra nada.
     */
    fun setHomeRowsEnabled(keys: Set<String>, on: Boolean, refs: List<HomeCatalogRef> = emptyList()) {
        val cur = homeLayout
        val have = cur.mapTo(HashSet()) { it.key }
        val added = if (on) refs.filter { it.key in keys && have.add(it.key) }.map { HomeRowPref(it.key, true, "", it) } else emptyList()
        saveLayout(cur.map { if (it.key in keys) it.copy(enabled = on) else it } + added)
    }

    /** Tira da lista a fileira de addon removido (a pessoa apertou Tirar). */
    fun dropHomeRow(key: String) = saveLayout(homeLayout.filter { it.key != key })

    /** Grava a ordem que a pessoa escolheu no modo Mover. */
    fun saveHomeOrder(list: List<HomeRowPref>) = saveLayout(list)

    /** Leva uma fileira a uma posição, sem passar das coleções fixadas nem de Gêneros. */
    fun moveHomeRowTo(key: String, to: Int) {
        val cur = homeLayout
        val pinned = _collections.value.filter { it.pinToTop }.mapTo(HashSet()) { HomeLayout.COL_PREFIX + it.id }
        val moved = HomeLayout.moveTo(cur, key, to, pinned)
        if (moved !== cur) saveLayout(moved)
    }

    /** Deixa ligadas só as primeiras fileiras de um addon grande neste perfil. */
    fun keepFirstHomeRows(base: String) = saveLayout(HomeLayout.keepFirst(homeLayout, base))

    /** Addons grandes cuja pergunta Deixar 10 o perfil já respondeu com Manter todas. */
    var homeKeep: Set<String>
        get() = prefs.getStringSet(sk("home_keep_v1"), emptySet()).orEmpty()
        set(value) { prefs.edit().putStringSet(sk("home_keep_v1"), value.toSet()).apply() }

    /** Chaves das fileiras que o perfil já viu em Minha Início. null antes da primeira visita. */
    var homeSeen: Set<String>?
        get() = homeSeenOf(_profileId.value)
        set(value) = setHomeSeen(value, _profileId.value)

    private fun homeSeenOf(profileId: String): Set<String>? = prefs.getStringSet(keyFor("home_seen_v1", profileId), null)

    private fun setHomeSeen(value: Set<String>?, profileId: String) {
        val k = keyFor("home_seen_v1", profileId)
        val ed = prefs.edit()
        if (value == null) ed.remove(k) else ed.putStringSet(k, value.toSet())
        ed.apply()
    }

    /** Pedido de uma vez só, em memória, para a Minha Início abrir na primeira fileira nova. */
    var homeFocusNew = false

    private fun saveLayout(list: List<HomeRowPref>) {
        prefs.edit().putString(sk("home_layout_v1"), HomeLayout.encode(list)).apply()
        refreshLayout()
    }

    private fun refreshLayout() {
        // Proteção para chamada durante a construção, antes do fluxo existir.
        @Suppress("SENSELESS_COMPARISON")
        if (_homeLayout == null) return
        // Coleções são do perfil. Troca de perfil passa por aqui e recarrega as dele.
        _collections.value = readCollections()
        _homeLayout.value = computeLayout()
        _heroSource.value = prefs.getString(sk("home_hero_v1"), "").orEmpty()
    }

    /** Fileiras da Início de um perfil qualquer, na ordem dele (a importação conta as fileiras novas por aqui). */
    fun homeLayoutOf(profileId: String, fresh: Boolean = false): List<HomeRowPref> = if (profileId == _profileId.value && !fresh) homeLayout else computeLayout(profileId, fresh)

    /** Grava a Início inteira de um perfil qualquer (a Início da Nuvio aplica no perfil de destino). */
    fun saveHomeLayoutOf(list: List<HomeRowPref>, profileId: String, live: Boolean = true) { prefs.edit().putString(keyFor("home_layout_v1", profileId), HomeLayout.encode(list)).apply(); if (live) refreshLayout() }

    /** Liga ou desliga o catálogo JOTV fixo de um perfil qualquer. */
    fun setCatalogOnOf(on: Boolean, profileId: String, live: Boolean = true) { prefs.edit().putBoolean(keyFor("jotv_catalog_on", profileId), on).apply(); if (live && sharesWithActive(profileId, ProfileCategory.CATALOG)) _catalogOn.value = on }

    /** Relê o que o perfil ativo guarda (o sync automático grava sem refazer a Início que está na tela). */
    fun reloadProfileData() = dataChanged()

    private fun computeLayout(profileId: String = _profileId.value, fresh: Boolean = false): List<HomeRowPref> {
        val entries = addonEntriesOf(profileId)
        val available = HomeLayout.available(entries, addonMetaOf(profileId))
        val cols = if (profileId == _profileId.value && !fresh) _collections.value else readCollections(profileId)
        val saved = HomeLayout.decode(prefs.getString(keyFor("home_layout_v1", profileId), null)) ?: HomeLayout.default(readHomeCatalogs(profileId))
        return HomeLayout.normalize(saved, entries.mapTo(HashSet()) { baseOf(it.url) }, available, autoOnBasesOf(profileId), cols, keepOrphans = true)
    }

    private fun readHomeCatalogs(profileId: String = _profileId.value): List<HomeCatalogRef> = runCatching {
        val arr = org.json.JSONArray(prefs.getString(keyFor(KEY_HOME_CATALOGS, profileId), "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            HomeCatalogRef(o.optString("b"), o.optString("t"), o.optString("i"), o.optString("n"), o.optString("a"))
                .takeIf { it.base.startsWith("http") && it.id.isNotBlank() }
        }
    }.getOrDefault(emptyList())

    private fun decodeEntries(raw: String): List<AddonEntry> = runCatching {
        val arr = org.json.JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u").trim()
            if (u.startsWith("http")) AddonEntry(u, o.optBoolean("e", true), o.optString("i")) else null
        }
    }.getOrDefault(emptyList())

    private fun encodeEntries(list: List<AddonEntry>): String {
        val arr = org.json.JSONArray()
        list.forEach {
            val o = org.json.JSONObject().put("u", it.url).put("e", it.enabled)
            if (it.id.isNotBlank()) o.put("i", it.id)
            arr.put(o)
        }
        return arr.toString()
    }

    fun exportHomeLayoutJson(): org.json.JSONArray = runCatching {
        org.json.JSONArray(HomeLayout.encode(homeLayout))
    }.getOrDefault(org.json.JSONArray())

    fun importHomeLayoutJson(arr: org.json.JSONArray) {
        // Aceita o layout do computador e das TVs. O homeCatalogs do backup já entrou antes e dá o nome das fileiras de addon.
        val decoded = HomeLayout.fromBackup(arr.toString(), readHomeCatalogs()) ?: return
        saveLayout(decoded)
    }

    fun exportHomeCatalogsJson(): org.json.JSONArray = runCatching {
        org.json.JSONArray(prefs.getString(sk(KEY_HOME_CATALOGS), "[]"))
    }.getOrDefault(org.json.JSONArray())

    fun importHomeCatalogsJson(arr: org.json.JSONArray) {
        val clean = org.json.JSONArray()
        for (idx in 0 until arr.length()) {
            val o = arr.optJSONObject(idx) ?: continue
            val b = o.optString("b").ifBlank { o.optString("base") }
            val i = o.optString("i").ifBlank { o.optString("id") }
            val t = o.optString("t").ifBlank { o.optString("type") }
            val n = o.optString("n").ifBlank { o.optString("name") }
            val a = o.optString("a").ifBlank { o.optString("addon") }
            if (b.startsWith("http") && i.isNotBlank()) {
                clean.put(org.json.JSONObject().put("b", b).put("t", t).put("i", i).put("n", n).put("a", a))
            }
        }
        prefs.edit().putString(sk(KEY_HOME_CATALOGS), clean.toString()).apply()
        refreshLayout()
    }

    fun exportCollectionsJson(): org.json.JSONArray = runCatching {
        org.json.JSONArray(com.joabtv.app.data.collections.CollectionsJson.encode(_collections.value))
    }.getOrDefault(org.json.JSONArray())

    fun importCollectionsJson(arr: org.json.JSONArray) {
        com.joabtv.app.data.collections.CollectionsJson.parse(arr.toString()).getOrNull()?.let { saveCollections(it) }
    }

    fun exportIntroMarksJson(): org.json.JSONObject = runCatching {
        org.json.JSONObject(prefs.getString(sk(KEY_INTRO_MARKS), null) ?: "{}")
    }.getOrDefault(org.json.JSONObject())

    fun importIntroMarksJson(obj: org.json.JSONObject) {
        val cur = exportIntroMarksJson()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val arr = obj.optJSONArray(k) ?: continue
            if (arr.length() >= 2 && arr.optLong(1, -1L) > arr.optLong(0, -1L)) {
                cur.put(k, arr)
            }
        }
        prefs.edit().putString(sk(KEY_INTRO_MARKS), cur.toString()).apply()
    }
}
