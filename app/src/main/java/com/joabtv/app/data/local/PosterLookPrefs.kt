package com.joabtv.app.data.local

import android.content.Context
import com.joabtv.app.data.poster.PosterLook
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Telas do modelo de pôster, estilo do cartão e o Manter igual à Nuvio, por perfil (mesmo arquivo e mesmo escopo
 * das outras preferências de perfil). Fica fora do PlatformPrefs para não crescer o arquivo compartilhado.
 */
@Singleton
class PosterLookPrefs @Inject constructor(
    @ApplicationContext context: Context,
    private val prefs: PlatformPrefs,
) {
    private val sp = context.getSharedPreferences("joabtv_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val version = MutableStateFlow(0)

    /** Estilo do perfil ativo. Troca junto com o perfil. */
    val look: StateFlow<PosterLook> = combine(prefs.profileId, version) { id, _ -> lookOf(id) }
        .stateIn(scope, SharingStarted.Eagerly, lookOf(prefs.profileId.value))

    /** Manter a Início e os pôsteres iguais à Nuvio, no perfil ativo. */
    val keepSync: StateFlow<Boolean> = combine(prefs.profileId, version) { id, _ -> keepSyncOf(id) }
        .stateIn(scope, SharingStarted.Eagerly, keepSyncOf(prefs.profileId.value))

    /** A pergunta do Manter igual está esperando resposta no perfil ativo. */
    val keepAsk: StateFlow<Boolean> = combine(prefs.profileId, version) { id, _ -> keepAskOf(id) }
        .stateIn(scope, SharingStarted.Eagerly, keepAskOf(prefs.profileId.value))

    fun lookOf(profileId: String): PosterLook = PosterLook.decode(sp.getString(scopedKey(KEY_LOOK, profileId), null))

    /** Com [live] falso grava sem avisar a tela (o sync automático). [reload] mostra depois. */
    fun setLook(v: PosterLook, profileId: String, live: Boolean = true) =
        write(profileId, live) { putString(scopedKey(KEY_LOOK, it), v.encode()) }

    /** As sugestões do JOTV já saíram uma vez da Início deste perfil pela Início da Nuvio. */
    fun suggestionsOffDone(profileId: String): Boolean = sp.getBoolean(scopedKey(KEY_SUGG, profileId), false)

    fun markSuggestionsOff(profileId: String) = sp.edit().putBoolean(scopedKey(KEY_SUGG, profileId), true).apply()

    /** Mostra o que o sync automático gravou sem avisar (modelo e estilo do perfil ativo). */
    fun reload() {
        prefs.posterTemplate = sp.getString(scopedKey("pref_poster_template", prefs.profileId.value), "").orEmpty()
        version.update { it + 1 }
    }

    fun keepSyncOf(profileId: String): Boolean = sp.getBoolean(scopedKey(KEY_KEEP, profileId), false)

    /** Ligar ou desligar responde a pergunta, que não volta. */
    fun setKeepSync(on: Boolean, profileId: String = prefs.profileId.value) =
        write(profileId) { putBoolean(scopedKey(KEY_KEEP, it), on).putInt(scopedKey(KEY_ASK, it), ASKED) }

    private fun keepAskOf(profileId: String) = sp.getInt(scopedKey(KEY_ASK, profileId), 0) == PENDING

    /** Depois da primeira importação boa, a pergunta fica pendente. Quem já respondeu não ouve de novo. */
    fun askKeepOnce(profileId: String) {
        if (sp.getInt(scopedKey(KEY_ASK, profileId), 0) == 0) write(profileId) { putInt(scopedKey(KEY_ASK, it), PENDING) }
    }

    /** Agora não. Guarda a resposta e deixa o Manter igual desligado. */
    fun dismissKeepAsk(profileId: String = prefs.profileId.value) = write(profileId) { putInt(scopedKey(KEY_ASK, it), ASKED) }

    /** Modelo de pôster de um perfil. O ativo passa pelo PlatformPrefs, que avisa a tela. */
    fun setTemplate(v: String, profileId: String, live: Boolean = true) {
        if (live && profileId == prefs.profileId.value) prefs.posterTemplate = v
        else sp.edit().putString(scopedKey("pref_poster_template", profileId), v.trim().take(1200)).apply()
    }

    private fun write(
        profileId: String, live: Boolean = true,
        block: android.content.SharedPreferences.Editor.(String) -> android.content.SharedPreferences.Editor,
    ) {
        sp.edit().block(profileId).apply()
        if (live) version.update { it + 1 }
    }

    companion object {
        const val KEY_LOOK = "pref_poster_look"
        const val KEY_KEEP = "pref_nuvio_keep"
        const val KEY_ASK = "pref_nuvio_keep_ask"
        const val KEY_SUGG = "pref_nuvio_sugg_off"
        private const val PENDING = 1
        private const val ASKED = 2
    }
}
