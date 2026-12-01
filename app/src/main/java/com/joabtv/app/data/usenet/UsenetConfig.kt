package com.joabtv.app.data.usenet

import android.content.Context
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.local.ProfileCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** Provedor Usenet. Menor [priority] é tentado primeiro, os outros ficam de reserva. */
data class UsenetServer(
    val host: String,
    val port: Int = 563,
    val tls: Boolean = true,
    val user: String = "",
    val password: String = "",
    val connections: Int = 8,
    val priority: Int = 0,
    val enabled: Boolean = true,
) {
    override fun toString() = "UsenetServer(host=$host, port=$port, tls=$tls, user=$user, connections=$connections, priority=$priority)"
}

data class UsenetIndexer(val name: String, val url: String, val apiKey: String, val enabled: Boolean = true) {
    override fun toString() = "UsenetIndexer(name=$name, url=${NewznabClient.redact(url)})"
}

data class UsenetConfig(
    val servers: List<UsenetServer> = emptyList(),
    val indexers: List<UsenetIndexer> = emptyList(),
    /** User agent dos pedidos HTTP ao indexador (busca e NZB). Vazio usa o padrão. O NNTP não tem user agent. */
    val userAgent: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("servers", JSONArray().apply {
            servers.forEach {
                put(JSONObject().put("h", it.host).put("p", it.port).put("tls", it.tls).put("u", it.user).put("pw", it.password)
                    .put("c", it.connections).put("pr", it.priority).put("on", it.enabled))
            }
        })
        .put("indexers", JSONArray().apply {
            indexers.forEach { put(JSONObject().put("n", it.name).put("url", it.url).put("k", it.apiKey).put("on", it.enabled)) }
        })
        .put("ua", userAgent)

    companion object {
        fun fromJson(raw: String?): UsenetConfig = runCatching {
            val o = JSONObject(raw ?: return UsenetConfig())
            val s = o.optJSONArray("servers") ?: JSONArray()
            val i = o.optJSONArray("indexers") ?: JSONArray()
            UsenetConfig(
                (0 until s.length()).mapNotNull { n ->
                    val x = s.optJSONObject(n) ?: return@mapNotNull null
                    UsenetServer(
                        x.optString("h"), x.optInt("p", 563), x.optBoolean("tls", true), x.optString("u"), x.optString("pw"),
                        x.optInt("c", 8).coerceIn(1, 100), x.optInt("pr"), x.optBoolean("on", true),
                    ).takeIf { it.host.isNotBlank() }
                },
                (0 until i.length()).mapNotNull { n ->
                    val x = i.optJSONObject(n) ?: return@mapNotNull null
                    UsenetIndexer(x.optString("n"), x.optString("url"), x.optString("k"), x.optBoolean("on", true)).takeIf { it.url.isNotBlank() }
                },
                NewznabClient.cleanUserAgent(o.optString("ua")),
            )
        }.getOrDefault(UsenetConfig())
    }
}

/**
 * Guarda a configuração da Usenet do mesmo jeito que as contas de debrid. Fica no joabtv_debrid, no espaço do
 * perfil (categoria DEBRID), em SharedPreferences privado do app e sem criptografia, igual aos tokens de debrid.
 */
@Singleton
class UsenetConfigRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val profiles: PlatformPrefs,
) {
    private val prefs = context.getSharedPreferences("joabtv_debrid", Context.MODE_PRIVATE)
    private fun key() = profiles.categoryKey(ProfileCategory.DEBRID, KEY)

    private val _config = MutableStateFlow(read())
    val config: StateFlow<UsenetConfig> = _config.asStateFlow()

    init {
        profiles.onProfileDataChanged { _config.value = read() }
    }

    private fun read() = UsenetConfig.fromJson(prefs.getString(key(), null))

    fun save(config: UsenetConfig) {
        prefs.edit().putString(key(), config.toJson().toString()).apply()
        _config.value = config
    }

    companion object {
        const val KEY = "usenet"
    }
}
