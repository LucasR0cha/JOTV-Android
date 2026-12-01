package com.joabtv.app.data.format

import android.content.Context
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.scopedKey
import com.joabtv.app.data.remote.StremioStream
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
import com.google.gson.JsonParser
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Como o cartão da fonte mostra o texto. [MODE_JOTV] é o visual do próprio app (padrão), [MODE_ADDON] mostra o
 * nome e a descrição como o addon mandou e [MODE_CUSTOM] aplica o modelo de [name] e [description].
 */
data class StreamFormat(
    val name: String,
    val description: String,
    val mode: String = MODE_JOTV,
) {
    /** Nome e descrição do cartão, ou nulo quando vale o visual do JOTV. */
    fun format(stream: StremioStream, values: () -> Map<String, Any?> = { StreamFormatValues.of(stream) }): Pair<String, String>? = when (mode) {
        // Fonte sem texto do addon (plugin, Usenet direto) cai no visual do JOTV.
        MODE_ADDON -> if (stream.description.isBlank()) null else stream.name.ifBlank { stream.addon } to stream.description
        MODE_CUSTOM -> values().let { v -> StreamTemplateEngine.render(name, v) to StreamTemplateEngine.render(description, v) }
        else -> null
    }

    companion object {
        const val MODE_JOTV = "jotv"
        const val MODE_ADDON = "addon"
        const val MODE_CUSTOM = "custom"
    }
}

/** Texto de fábrica, simples e em português. Não depende do modelo de ninguém. */
object StreamFormatDefaults {
    val NAME = """{service.shortName::exists["{service.shortName}"||""]}""" +
        """{stream.type::=p2p["P2P"||""]}{stream.type::=usenet["Usenet"||""]}{stream.type::=http["HTTP"||""]}""" +
        """{service.cached::istrue[" ⚡"||""]}""" +
        """{stream.resolution::exists[" · {stream.resolution::replace('2160p','4K')::replace('1440p','2K')}"||""]}"""

    val DESCRIPTION = """{stream.quality::exists["{stream.quality}"||""]}{stream.encode::exists[" · {stream.encode}"||""]}""" +
        """{stream.visualTags::exists[" · {stream.visualTags::join(' ')}"||""]}
""" +
        """{stream.audioTags::exists["{stream.audioTags::unique::join(' ')}"||""]}{stream.audioChannels::exists[" {stream.audioChannels::join(' ')}"||""]}""" +
        """{stream.languages::in('Portuguese (Brazil)')[" · Dublado"||""]}{stream.subtitles::in('Portuguese (Brazil)')[" · Legendado"||""]}
""" +
        """{stream.size::exists["{stream.size::sbytes}"||""]}{stream.seeders::>0[" · {stream.seeders} seeds"||""]}{service.shortName::exists[" · {service.shortName}"||""]}"""

    val DEFAULT = StreamFormat(NAME, DESCRIPTION)
}

/**
 * Formatador das fontes por perfil. Mesmo arquivo e mesmo escopo das outras preferências de perfil.
 * Nome ou descrição vazios valem o padrão de fábrica.
 */
@Singleton
class StreamFormatPrefs @Inject constructor(
    @ApplicationContext context: Context,
    private val prefs: PlatformPrefs,
) {
    private val sp = context.getSharedPreferences("joabtv_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val version = MutableStateFlow(0)

    /** Formato do perfil ativo. Troca junto com o perfil. */
    val format: StateFlow<StreamFormat> = combine(prefs.profileId, version) { id, _ -> formatOf(id) }
        .stateIn(scope, SharingStarted.Eagerly, formatOf(prefs.profileId.value))

    fun formatOf(profileId: String): StreamFormat = StreamFormat(
        name = sp.getString(scopedKey(KEY_NAME, profileId), null)?.takeIf { it.isNotBlank() } ?: StreamFormatDefaults.NAME,
        description = sp.getString(scopedKey(KEY_DESC, profileId), null)?.takeIf { it.isNotBlank() } ?: StreamFormatDefaults.DESCRIPTION,
        mode = sp.getString(scopedKey(KEY_MODE, profileId), null)
            ?.takeIf { it == StreamFormat.MODE_ADDON || it == StreamFormat.MODE_CUSTOM } ?: StreamFormat.MODE_JOTV,
    )

    /** O perfil ativo usa um modelo próprio e não o de fábrica. */
    fun isCustom(profileId: String = prefs.profileId.value): Boolean =
        sp.contains(scopedKey(KEY_NAME, profileId)) || sp.contains(scopedKey(KEY_DESC, profileId))

    fun save(name: String, description: String, profileId: String = prefs.profileId.value) {
        sp.edit()
            .putString(scopedKey(KEY_NAME, profileId), name.take(StreamTemplateEngine.MAX_TEMPLATE))
            .putString(scopedKey(KEY_DESC, profileId), description.take(StreamTemplateEngine.MAX_TEMPLATE))
            .putString(scopedKey(KEY_MODE, profileId), StreamFormat.MODE_CUSTOM)
            .apply()
        version.update { it + 1 }
    }

    fun setMode(mode: String, profileId: String = prefs.profileId.value) {
        sp.edit().putString(scopedKey(KEY_MODE, profileId), mode).apply()
        version.update { it + 1 }
    }

    fun reset(profileId: String = prefs.profileId.value) {
        sp.edit().remove(scopedKey(KEY_NAME, profileId)).remove(scopedKey(KEY_DESC, profileId)).apply()
        version.update { it + 1 }
    }

    companion object {
        private const val KEY_NAME = "pref_stream_format_name"
        private const val KEY_DESC = "pref_stream_format_desc"
        private const val KEY_MODE = "pref_stream_format_mode"

        /**
         * Lê o JSON colado pela pessoa, no formato {"name": "...", "description": "..."}.
         * Devolve nome e descrição, ou a mensagem do que está errado.
         */
        fun parseImport(text: String): Result<Pair<String, String>> = runCatching {
            if (text.length > 2 * StreamTemplateEngine.MAX_TEMPLATE + 1024) error("O JSON é grande demais")
            val o = JsonParser.parseString(text.trim()).asJsonObject
            if (!o.has("name") && !o.has("description")) error("Faltam os campos name e description")
            fun field(k: String) = o.get(k)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            field("name") to field("description")
        }.recoverCatching { e -> throw IllegalArgumentException(e.message?.takeIf { it.startsWith("O JSON") || it.startsWith("Faltam") } ?: "Isso não parece um JSON com name e description") }
    }
}
