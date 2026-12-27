package com.joabtv.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.remote.CommunityAddon
import com.joabtv.app.data.remote.StremioAddonService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Explorar addons. Lê o catálogo da comunidade, filtra e instala ou remove. */
@HiltViewModel
class AddonStoreViewModel @Inject constructor(
    private val prefs: PlatformPrefs,
    private val stremio: StremioAddonService,
) : ViewModel() {

    enum class Show(val label: String) {
        ALL("Todos"), WORKS("Funcionam no JOTV"), INSTALLED("Instalados"), EASY("Sem configuração"),
    }

    data class UiState(
        val all: List<CommunityAddon> = emptyList(),
        val loading: Boolean = true,
        val failed: Boolean = false,
        val query: String = "",
        val show: Show = Show.ALL,
        val selectedUrl: String? = null,
        val installed: List<AddonEntry> = emptyList(),
        /** URL do addon com instalação ou remoção em andamento. Trava o segundo clique. */
        val busy: String? = null,
        val message: String? = null,
        /** URL do addon recém instalado. A ficha leva o foco a Escolher fileiras e depois solta. */
        val justInstalled: String? = null,
        /** Por base de addon, quantas fileiras dele aparecem na Início do perfil e quantas ele tem. */
        val rowCounts: Map<String, AddonsViewModel.RowCount> = emptyMap(),
    ) {
        fun entryOf(a: CommunityAddon): AddonEntry? =
            installed.firstOrNull { it.url.equals(a.url, true) || (a.id.isNotBlank() && it.id == a.id) }

        /** Fileiras do addon instalado, ou null quando ele não tem catálogo guardado. */
        fun rowsOf(a: CommunityAddon): AddonsViewModel.RowCount? =
            entryOf(a)?.let { rowCounts[com.joabtv.app.data.remote.AddonLinks.baseOf(it.url)] }?.takeIf { it.all > 0 }

        fun isInstalled(a: CommunityAddon) =
            installed.any { it.url.equals(a.url, true) || (a.id.isNotBlank() && it.id == a.id) }

        val filtered: List<CommunityAddon>
            get() {
                val q = query.trim().lowercase()
                return all.filter { a ->
                    !a.adult &&
                        (q.isBlank() || "${a.name} ${a.description}".lowercase().contains(q)) &&
                        when (show) {
                            Show.ALL -> true
                            Show.WORKS -> worksHere(a)
                            Show.INSTALLED -> isInstalled(a)
                            Show.EASY -> !(a.configRequired && a.config.isEmpty())
                        }
                }
            }

        val selected: CommunityAddon? get() = all.firstOrNull { it.url == selectedUrl }
    }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    init {
        load(false)
        viewModelScope.launch { prefs.addons.collect { l -> _ui.update { it.copy(installed = l) } } }
        viewModelScope.launch {
            // O total vem do cache do manifest, que conta também os catálogos fora da Início.
            kotlinx.coroutines.flow.combine(prefs.homeLayoutFlow, prefs.addonMetaFlow, ::Pair).collect { (l, meta) ->
                _ui.update {
                    it.copy(
                        rowCounts = com.joabtv.app.data.local.HomeLayout.rowCounts(l, meta)
                            .mapValues { (_, n) -> AddonsViewModel.RowCount(n.first, n.second) },
                    )
                }
            }
        }
    }

    fun load(force: Boolean) {
        _ui.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            val list = stremio.communityCatalog(force)
            _ui.update {
                it.copy(
                    loading = false,
                    failed = list == null,
                    all = list ?: it.all,
                )
            }
        }
    }

    fun setQuery(q: String) = _ui.update { it.copy(query = q) }
    fun setShow(s: Show) = _ui.update { it.copy(show = s) }
    fun select(a: CommunityAddon?) = _ui.update { it.copy(selectedUrl = if (it.selectedUrl == a?.url) null else a?.url) }
    fun clearMessage() = _ui.update { it.copy(message = null) }
    fun clearJustInstalled() = _ui.update { it.copy(justInstalled = null) }

    /** Ver minha Início abre na primeira fileira nova. */
    fun markHomeNew() { prefs.homeFocusNew = true }

    /** Lê o manifest antes de gravar. Addon que não responde não entra na lista. */
    fun install(a: CommunityAddon, url: String = a.url) {
        if (_ui.value.busy != null) return
        _ui.update { it.copy(busy = a.url, message = null) }
        val profile = prefs.profileId.value
        viewModelScope.launch {
            val m = stremio.getManifest(url)
            // Trocou de perfil com o manifesto a caminho. O addon era para o outro.
            if (m == null || prefs.profileId.value != profile) {
                _ui.update { it.copy(busy = null, message = if (m == null) "${a.name} não respondeu. Tente de novo em instantes." else "O perfil mudou. ${a.name} não foi instalado.") }
                return@launch
            }
            val real = stremio.normalizeManifestUrl(url)
            prefs.installAddon(real, a.id.ifBlank { m.id })
            // Mesma frase do link e da importação, com quantas fileiras entraram na Início.
            _ui.update { it.copy(busy = null, message = prefs.installText(a.name, real), justInstalled = a.url) }
        }
    }

    fun remove(a: CommunityAddon) {
        prefs.removeAddon(a.url, a.id)
        _ui.update { it.copy(message = "${a.name} removido.") }
    }

    companion object {
        fun worksHere(a: CommunityAddon) = "stream" in a.resources || "subtitles" in a.resources || "catalog" in a.resources
    }
}
