package com.joabtv.app.data.accounts

import com.joabtv.app.data.collections.CollectionsJson
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.PosterLookPrefs
import com.joabtv.app.data.local.ProfileCategory
import com.joabtv.app.data.poster.PosterLook
import com.joabtv.app.data.poster.PosterTemplate
import com.joabtv.app.data.remote.AddonLinks
import com.joabtv.app.data.remote.StremioAddonService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Início, modelo de pôster e estilo do cartão que vêm da conta Nuvio (o BingeCat grava lá). Só lê da conta.
 * A importação chama [importHome] e [importPosters] e aplica sempre. Com o Manter igual ligado, [homeShown] confere
 * coleções, Início e ajustes do perfil uns 6 segundos depois de a Início aparecer (uma vez por abertura e por perfil,
 * e de novo só depois de 30 minutos), sem refazer a tela que a pessoa está vendo.
 */
@Singleton
class NuvioLookSync @Inject constructor(
    private val nuvio: NuvioAccountService,
    private val prefs: PlatformPrefs,
    private val look: PosterLookPrefs,
    private val stremio: StremioAddonService,
    // Provider porque o AccountsHub também depende desta classe. Serve só para saber se há importação andando.
    private val hub: Provider<AccountsHub>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Id do manifest por URL, para não ler o mesmo manifest a cada conferência. */
    private val manifestIds = ConcurrentHashMap<String, String>()
    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 2)
    /** Aviso curto quando o sync automático mudou alguma coisa. */
    val notices: SharedFlow<String> = _notices

    /** Última conferência de cada perfil nesta abertura do app. */
    private val lastCheck = ConcurrentHashMap<String, Long>()
    /** O sync gravou sem mostrar. A Início relê na próxima vez que aparecer. */
    @Volatile private var pendingReload = false
    private var job: Job? = null

    /**
     * Aplica a Início da Nuvio no perfil [target]. Sem [force] (o automático), devolve null quando a conta não mudou
     * e nenhum manifest falhou da última vez. Conta sem Início não muda nada e não é erro. Com [live] falso grava sem
     * avisar a tela.
     */
    suspend fun importHome(profile: NuvioProfile, target: String, force: Boolean = true, live: Boolean = true): PartRecord? {
        val settings = nuvio.homeSettings(profile).getOrThrow() ?: return if (force) PartRecord(ok = true) else null
        val hash = NuvioHome.hash(settings.toString())
        val prev = prefs.importLogOf(target)[Account.NUVIO]?.part(ImportPart.HOME)
        if (!force && !NuvioHome.shouldApply(prev?.hash.orEmpty(), hash, (prev?.failed ?: 0) > 0)) return null
        val s = NuvioHome.parse(settings)
        if (s.items.isEmpty()) return PartRecord(ok = true, hash = hash)
        prefs.detachForWrite(target, listOf(ProfileCategory.CATALOG))
        val (ids, failedIds) = manifestIdsOf(target)
        // Catálogo que a conta lista e o JOTV ainda não registrou (o addon ganhou fileira depois de instalado).
        val miss = NuvioHome.missingBases(prefs.homeLayoutOf(target, fresh = !live), s, ids)
        val failedAgain = if (miss.isEmpty()) 0 else registerAgain(target, miss)
        val r = NuvioHome.apply(prefs.homeLayoutOf(target, fresh = !live), s, ids)
        prefs.saveHomeLayoutOf(r.layout, target, live)
        // As sugestões do JOTV saem só na primeira vez neste perfil. Quem religou em Fileiras não perde de novo.
        val kids = prefs.profiles.value.firstOrNull { it.id == target }?.kids == true
        if (NuvioHome.turnSuggestionsOff(look.suggestionsOffDone(target), r.ordered)) {
            if (!kids) prefs.setCatalogOnOf(false, target, live)
            look.markSuggestionsOff(target)
        }
        return PartRecord(ok = true, n = r.ordered, rows = r.hidden, skip = r.ignored, failed = failedIds + failedAgain, hash = hash)
    }

    /**
     * Modelo de pôster, telas e estilo do cartão. Conta sem modelo deixa o modelo que a pessoa colou aqui.
     * O modelo nunca vai para o registro (costuma levar chave de API).
     */
    suspend fun importPosters(profile: NuvioProfile, target: String, force: Boolean = true, live: Boolean = true): PartRecord? {
        val f = nuvio.profileFeatures(profile).getOrThrow() ?: return if (force) PartRecord(ok = true) else null
        val template = PosterLook.templateOf(f).takeIf { PosterTemplate.isValid(it) }.orEmpty()
        val style = PosterLook.fromFeatures(f)
        val hash = NuvioHome.hash(template + "\n" + style.encode())
        val prev = prefs.importLogOf(target)[Account.NUVIO]?.part(ImportPart.POSTERS)?.hash.orEmpty()
        if (!force && !NuvioHome.shouldApply(prev, hash)) return null
        if (template.isNotEmpty()) look.setTemplate(template, target, live)
        look.setLook(style, target, live)
        return PartRecord(ok = true, n = if (template.isNotEmpty()) 1 else 0, hash = hash)
    }

    /**
     * Coleções no sync automático. A de mesmo id é trocada, a nova entra e a que o JOTV trouxe da conta e sumiu dela
     * sai. Null quando a conta não mudou.
     */
    private suspend fun syncCollections(profile: NuvioProfile, target: String): Pair<PartRecord, Boolean>? {
        val json = nuvio.collectionsJson(profile).getOrThrow()
        val text = json ?: "[]"
        val hash = NuvioHome.hash(text)
        val prev = prefs.importLogOf(target)[Account.NUVIO]?.part(ImportPart.COLLECTIONS)
        if (!NuvioHome.shouldApply(prev?.hash.orEmpty(), hash)) return null
        val incoming = if (json == null) emptyList() else CollectionsJson.parse(json).getOrThrow()
        val local = prefs.collectionsOf(target)
        val merged = NuvioHome.mergeCollections(local, incoming, prev?.ids.orEmpty().split(',').filterTo(HashSet()) { it.isNotBlank() })
        if (merged != local) {
            prefs.detachForWrite(target, listOf(ProfileCategory.CATALOG))
            prefs.saveCollections(merged, target, live = false)
        }
        return PartRecord(ok = true, n = incoming.size, hash = hash, ids = incoming.joinToString(",") { it.id }) to (merged != local)
    }

    /** Base do addon para o id do manifest, e quantos manifests não responderam. Addon sem id guardado lê o manifest uma vez. */
    private suspend fun manifestIdsOf(target: String): Pair<Map<String, String>, Int> {
        val out = HashMap<String, String>()
        var failed = 0
        for (e in prefs.addonEntriesOf(target)) {
            val id = e.id.ifBlank { manifestIds[e.url] }
                ?: stremio.getManifest(e.url)?.let { m ->
                    prefs.cacheManifest(e.url, m.name, m.catalogs, m.id, target)
                    m.id.also { manifestIds[e.url] = it }
                }
            if (id == null) failed++
            if (!id.isNullOrBlank()) out[AddonLinks.baseOf(e.url)] = id
        }
        return out to failed
    }

    /** Relê o manifest dos addons de [bases] (3 por vez) e registra os catálogos novos. Devolve quantos falharam. */
    private suspend fun registerAgain(target: String, bases: Set<String>): Int = coroutineScope {
        val gate = Semaphore(3)
        prefs.addonEntriesOf(target).filter { AddonLinks.baseOf(it.url) in bases }.map { e ->
            async {
                gate.withPermit {
                    val m = stremio.getManifest(e.url) ?: return@withPermit 1
                    prefs.cacheManifest(e.url, m.name, m.catalogs, m.id, target)
                    manifestIds[e.url] = m.id
                    0
                }
            }
        }.awaitAll().sum()
    }

    /**
     * A Início apareceu (abertura, volta à aba ou do segundo plano). Primeiro relê o que o sync gravou da última vez.
     * Sem sessão, sem Manter igual, com importação andando ou cedo demais, não confere nada.
     */
    @Synchronized
    fun homeShown() {
        if (pendingReload) {
            pendingReload = false
            prefs.reloadProfileData()
            look.reload()
        }
        val now = System.currentTimeMillis()
        val target = prefs.profileId.value
        if (job?.isActive == true) return
        val h = hub.get()
        val importing = h.running.value.isNotEmpty() || h.batch.value?.running == true
        if (!NuvioHome.autoDue(look.keepSyncOf(target), nuvio.session.value != null, lastCheck[target] ?: 0L, now, importing)) return
        lastCheck[target] = now
        job = scope.launch {
            delay(6_000)
            // Falha de rede ou de sessão não mostra nada e não grava nada. Tenta na próxima abertura.
            if (runCatching { autoRun(target) }.getOrDefault(false)) {
                pendingReload = true
                _notices.tryEmit("Início atualizada pela Nuvio")
            }
        }
    }

    /** Coleções, Início e ajustes do perfil, nessa ordem. Cada parte só entra no registro quando deu certo. */
    private suspend fun autoRun(target: String): Boolean {
        val email = nuvio.session.value?.email ?: return false
        val pick = prefs.importLogOf(target).pick ?: return false
        val h = hub.get()
        if (h.running.value.isNotEmpty() || h.batch.value?.running == true) return false
        val np = NuvioProfile(pick.index, pick.name, pick.primaryAddons, usesPrimaryPlugins = pick.primaryPlugins)
        fun record(p: ImportPart, r: PartRecord) = prefs.recordImport(Account.NUVIO.key, p.key, r, email, pick.name, profileId = target)
        var changed = false
        syncCollections(np, target)?.let { (r, moved) -> record(ImportPart.COLLECTIONS, r); if (moved) changed = true }
        importHome(np, target, force = false, live = false)?.let { record(ImportPart.HOME, it); if (it.n > 0) changed = true }
        importPosters(np, target, force = false, live = false)?.let { record(ImportPart.POSTERS, it); changed = true }
        return changed
    }

    companion object {
        /** Ids das coleções de um collections_json, separados por vírgula. Vazio quando o JSON não abre. */
        fun idsOf(json: String): String = CollectionsJson.parse(json).getOrNull().orEmpty().joinToString(",") { it.id }
    }
}
