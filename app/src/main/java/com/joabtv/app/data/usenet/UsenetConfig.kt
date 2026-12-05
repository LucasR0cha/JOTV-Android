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

/**
 * Endereço do provedor só com o domínio, como nos outros players. Quem cola com esquema (https://, nntps://), caminho,
 * usuário ou porta fica só com o nome do servidor. A porta vale a do campo próprio. Mesma regra nos quatro motores.
 */
internal fun cleanUsenetHost(raw: String): String {
    var s = raw.trim().replace(Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://"), "")
    s = s.split('/', '?', '#')[0]
    s = s.substring(s.lastIndexOf('@') + 1)
    return Regex("^([^:]+):\\d{1,5}$").find(s)?.groupValues?.get(1) ?: s
}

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

/**
 * [apiPath] é o caminho da API depois do endereço, como o API Path do Sonarr. Nulo vale /api, e vazio quer dizer que o
 * endereço já é o da API (alguns indexadores exigem o caminho e outros não).
 */
data class UsenetIndexer(
    val name: String, val url: String, val apiKey: String, val enabled: Boolean = true, val apiPath: String? = null,
    /** De 1 (a mais alta) a 5. Quando dois indexadores têm a mesma versão, o NZB sai do de número menor e o outro fica de reserva. */
    val priority: Int = 1,
) {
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
            indexers.forEach { x ->
                put(JSONObject().put("n", x.name).put("url", x.url).put("k", x.apiKey).put("on", x.enabled).put("pr", x.priority)
                    .also { o -> x.apiPath?.let { o.put("ap", it) } })
            }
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
                        cleanUsenetHost(x.optString("h")), x.optInt("p", 563), x.optBoolean("tls", true), x.optString("u"), x.optString("pw"),
                        x.optInt("c", 8).coerceIn(1, 100), x.optInt("pr"), x.optBoolean("on", true),
                    ).takeIf { it.host.isNotBlank() }
                },
                (0 until i.length()).mapNotNull { n ->
                    val x = i.optJSONObject(n) ?: return@mapNotNull null
                    UsenetIndexer(x.optString("n"), x.optString("url"), x.optString("k"), x.optBoolean("on", true),
                        if (x.has("ap")) x.optString("ap").trim().take(100) else null, x.optInt("pr", 1).coerceIn(1, 5)).takeIf { it.url.isNotBlank() }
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
