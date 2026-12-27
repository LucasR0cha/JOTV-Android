package com.joabtv.app.data.remote

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Catálogo do manifest aceito pela [AddonLinks.catalogRule]. [home] falso é o catálogo com showInHome falso, que só entra
 * na Início quando a pessoa liga em Fileiras ou a conta Nuvio lista. [extra] é o valor de cada filtro obrigatório que vai
 * no pedido, na ordem do manifest (o None fica de fora).
 */
data class AddonCatalog(
    val type: String,
    val id: String,
    val name: String,
    val home: Boolean = true,
    val extra: Map<String, String> = emptyMap(),
)

/** Par de um item de catálogo no TMDB. [tmdb] já pronto, ou [lookup] a procurar no find do TMDB pela fonte [source]. */
data class TmdbLink(val tmdb: Int = 0, val lookup: String = "", val source: String = "imdb_id")

/** Addon ligado que a pasta de coleção pode usar. [manifestId] vazio quando não se sabe, [catalogs] null sem cache. */
data class PickAddon(val base: String, val manifestId: String, val catalogs: List<AddonCatalog>?)

/** Catálogo que pode ser fonte de coleção. [genres] vem do extra "genre" do manifest. */
data class AddonCatalogOption(
    val addonId: String,
    val addonName: String,
    val type: String,
    val id: String,
    val name: String,
    val genres: List<String> = emptyList(),
    val genreRequired: Boolean = false,
    /** Base do addon. Só o Descobrir preenche, a pasta da coleção guarda o id do addon. */
    val base: String = "",
    /** Todos os filtros com lista de opções que o manifest declara, o gênero entre eles. */
    val extras: List<AddonCatalogExtra> = emptyList(),
)

/** Filtro de catálogo (extra com opções do manifest), como gênero ou ano. Com [required] não existe "Todos". */
data class AddonCatalogExtra(val name: String, val options: List<String>, val required: Boolean)

/** Campo do formulário de configuração que o manifest declara em `config`. */
data class AddonConfigField(
    val key: String,
    val type: String,
    val title: String,
    val default: String?,
    val options: List<String>,
    val required: Boolean,
)

/** Addon do catálogo da comunidade (stremio-addons.net). */
data class CommunityAddon(
    val rank: Int,
    val url: String,
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val logo: String,
    val types: List<String>,
    val resources: List<String>,
    val config: List<AddonConfigField>,
    val configurable: Boolean,
    val configRequired: Boolean,
    val p2p: Boolean,
    val adult: Boolean,
)

/**
 * Regras puras de link de addon. Sem Android e sem rede, por isso tem teste em app/src/test.
 * Espelha as funções do webOS em webos/src/js/sources.js.
 */
object AddonLinks {

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    /** Teto de opções por filtro de catálogo. Um manifest sem limite poderia travar a tela do Descobrir. */
    private const val MAX_OPTIONS = 1000

    /**
     * Normaliza o que o usuário colar, igual o Stremio aceita.
     * stremio://host/... vira https://host/..., sem /manifest.json no fim ganha o sufixo,
     * espaços e barra final saem. Retorna "" se não der para montar uma URL http(s).
     */
    fun normalizeManifestUrl(input: String): String {
        var u = input.trim()
        if (u.isBlank()) return ""
        if (u.startsWith("stremio://", true)) u = "https://" + u.substring("stremio://".length)
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "https://$u"
        u = u.trimEnd('/')
        if (!u.endsWith("/manifest.json", true)) u = "$u/manifest.json"
        return encodePath(u)
    }

    /**
     * Percent-encoda o que o OkHttp recusa no path. Addon com configuração embutida na URL
     * (BestCine) traz espaço e acento em "Canais | 24h", e sem isso o HttpUrl nem constrói.
     * Só mexe no path, o host fica intacto, e não re-encoda o que já veio como %XX.
     */
    fun encodePath(url: String): String {
        val cut = url.indexOf("://").let { if (it < 0) return url else it + 3 }
        val hostEnd = url.indexOf('/', cut).let { if (it < 0) return url else it }
        val head = url.substring(0, hostEnd)
        val path = url.substring(hostEnd)
        val sb = StringBuilder(path.length + 32)
        var i = 0
        while (i < path.length) {
            val c = path[i]
            val alreadyEscaped = c == '%' && i + 2 < path.length &&
                path[i + 1].isHex() && path[i + 2].isHex()
            when {
                alreadyEscaped -> { sb.append(path, i, i + 3); i += 2 }
                c.code in 33..126 && c != '%' -> sb.append(c)
                else -> c.toString().toByteArray(Charsets.UTF_8)
                    .forEach { b -> sb.append('%').append("%02X".format(b.toInt() and 0xFF)) }
            }
            i++
        }
        return head + sb
    }

    private fun Char.isHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    fun baseOf(url: String) = url.trim().removeSuffix("/manifest.json").trimEnd('/')

    /** Servidor do endereço, sem usuário e senha. É o nome mostrado de um addon sem nome. */
    fun hostOf(url: String): String =
        Regex("^https?://([^/]+)", RegexOption.IGNORE_CASE).find(url.trim())?.groupValues?.get(1)?.substringAfterLast('@')
            ?: url.take(40)

    /**
     * URL do addon configurado no padrão do stremio-addon-sdk. A página de configuração dele
     * monta {base}/{JSON da config codificado}/manifest.json. Igual ao configuredUrl do webOS.
     */
    fun configuredUrl(manifestUrl: String, values: Map<String, Any>): String =
        baseOf(manifestUrl) + "/" + encodeURIComponent(gson.toJson(values)) + "/manifest.json"

    /** Mesmo resultado do encodeURIComponent do JavaScript. */
    fun encodeURIComponent(s: String): String {
        val keep = "-_.!~*'()"
        val sb = StringBuilder()
        s.toByteArray(Charsets.UTF_8).forEach { b ->
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in keep) sb.append(c)
            else sb.append('%').append("%02X".format(b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    /** Catálogos do manifest aceitos pela [catalogRule], na ordem do manifest. É o que o cache da Início guarda. */
    fun homeCatalogs(manifest: JsonObject): List<AddonCatalog> =
        manifest.arr("catalogs")?.mapNotNull { it.obj()?.let(::catalogRule) }.orEmpty()

    /** Tipos de catálogo que o Android aceita. Anime fica de fora até a decisão sobre o Kitsu. */
    private val CATALOG_TYPES = setOf("movie", "series", "all")

    /**
     * Decide um catálogo do manifest. Recusa tipo fora de filme, série e all, busca obrigatória e filtro obrigatório sem
     * valor usável (o padrão em texto, ou a única opção). O None é o sem filtro e não vai no pedido. Igual ao catalogRule
     * do sources.js da web.
     */
    fun catalogRule(c: JsonObject): AddonCatalog? {
        val type = c.str("type")
        val id = c.str("id")
        if (id.isBlank() || type !in CATALOG_TYPES) return null
        val declared = c.arr("extra")?.mapNotNull { it.obj() }.orEmpty()
        // Só o verdadeiro de JSON conta. O asBoolean do Gson leria o texto "true" como verdadeiro.
        val required = LinkedHashSet<String>()
        declared.forEach { e ->
            val r = e.get("isRequired")
            if (r != null && r.isJsonPrimitive && r.asJsonPrimitive.isBoolean && r.asBoolean) required += e.str("name")
        }
        required += c.strings("extraRequired")
        if (required.any { it.equals("search", true) }) return null
        val extra = LinkedHashMap<String, String>()
        for (name in required) {
            val e = declared.firstOrNull { it.str("name") == name } ?: return null
            val value = textOf(e.get("default"))
                ?: e.arr("options")?.takeIf { it.size() == 1 }?.let { textOf(it[0]) }
                ?: return null
            if (!value.trim().equals("none", true)) extra[name] = value
        }
        val home = c.get("showInHome")?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && !it.asBoolean } != true
        return AddonCatalog(type, id, c.str("name").ifBlank { id }, home, extra)
    }

    /** Texto com algo além de espaço, ou null. */
    private fun textOf(el: JsonElement?): String? =
        el?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { it.isNotBlank() }

    /**
     * Tipo do cartão de um item de catálogo. Devolve movie, series, find (procurar no TMDB e usar a lista que achou) ou
     * drop (fica de fora). O type do item vale primeiro, depois o tipo do catálogo, e no catálogo all o formato do id.
     */
    fun metaKind(metaType: String, id: String, imdbId: String, catalogType: String): String {
        if (metaType == "movie" || metaType == "series") return metaType
        when (catalogType) {
            "movie", "anime.movie" -> return "movie"
            "series", "anime", "anime.series" -> return "series"
            "all" -> Unit
            else -> return "drop"
        }
        return when {
            id.startsWith("tmdb:movie:") -> "movie"
            id.startsWith("tmdb:series:") || id.startsWith("tmdb:tv:") -> "series"
            TT.containsMatchIn(id) || id.startsWith("tvdb:") || imdbId.startsWith("tt") -> "find"
            // tmdb:N sem tipo existe como filme e como série no TMDB.
            else -> "drop"
        }
    }

    private val TT = Regex("""^tt\d+""")
    private val TMDB = Regex("""^tmdb:(?:(?:movie|series|tv):)?(\d+)""")
    private val TVDB = Regex("""^tvdb:(\d+)""")

    /**
     * Par do item no TMDB. Id tmdb (com ou sem o tipo) já vem pronto. Id tt, o imdb_id e o tvdb vão para o find. Item de
     * [kind] drop, e id kitsu, mal, anilist e anidb sem imdb_id, não acham par.
     */
    fun tmdbOf(id: String, imdbId: String, kind: String): TmdbLink? {
        if (kind == "drop") return null
        TMDB.find(id)?.groupValues?.get(1)?.toIntOrNull()?.let { return TmdbLink(tmdb = it) }
        TT.find(id)?.value?.let { return TmdbLink(lookup = it) }
        if (imdbId.startsWith("tt")) return TmdbLink(lookup = imdbId)
        TVDB.find(id)?.groupValues?.get(1)?.let { return TmdbLink(lookup = it, source = "tvdb_id") }
        return null
    }

    /**
     * Addon que a pasta de coleção usa. O de mesmo id de manifest ganha. Sem ele, o primeiro addon (na ordem de
     * prioridade de [addons]) que é o mesmo addon com outro token e tem o catálogo. Null quando nenhum serve.
     */
    fun pickAddon(addonId: String, type: String, catalogId: String, addons: List<PickAddon>): String? {
        if (addonId.isBlank()) return null
        addons.firstOrNull { it.manifestId == addonId }?.let { return it.base }
        return addons.firstOrNull { a ->
            sameAddonOtherToken(addonId, a.manifestId) && a.catalogs.orEmpty().any { it.type == type && it.id == catalogId }
        }?.base
    }

    /**
     * Mesmo addon com outro token no meio do id (com.aicat.OUTRO.nuvio e com.aicat.TESTE.nuvio). Pelo menos três partes
     * separadas por ponto, o mesmo número de partes, a primeira e a última iguais e no máximo uma diferente.
     */
    fun sameAddonOtherToken(a: String, b: String): Boolean {
        val pa = a.split('.')
        val pb = b.split('.')
        if (pa.size < 3 || pa.size != pb.size || pa.first() != pb.first() || pa.last() != pb.last()) return false
        return pa.indices.count { pa[it] != pb[it] } <= 1
    }

    /**
     * Catálogos de filme e série que podem ser fonte de coleção. Diferente de [homeCatalogs],
     * aceita catálogo que exige gênero (a pasta guarda o gênero escolhido). Catálogo que exige
     * outro filtro, como busca, fica de fora.
     */
    fun collectionCatalogs(manifest: JsonObject): List<AddonCatalogOption> {
        val addonId = manifest.str("id")
        if (addonId.isBlank()) return emptyList()
        val addonName = manifest.str("name").ifBlank { addonId }
        val arr = manifest.arr("catalogs") ?: return emptyList()
        return arr.mapNotNull { el ->
            val c = el.obj() ?: return@mapNotNull null
            val type = c.str("type")
            val id = c.str("id")
            if (id.isBlank() || (type != "movie" && type != "series")) return@mapNotNull null
            val extras = c.arr("extra")?.mapNotNull { it.obj() }.orEmpty()
            val required = extras.filter { e -> e.get("isRequired")?.let { it.isJsonPrimitive && it.asBoolean } == true }.map { it.str("name") } +
                c.arr("extraRequired")?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString }.orEmpty()
            if (required.any { it != "genre" }) return@mapNotNull null
            val genres = extras.firstOrNull { it.str("name") == "genre" }?.arr("options")
                ?.mapNotNull { o -> o.takeIf { it.isJsonPrimitive }?.asString?.takeIf { s -> s.isNotBlank() } }.orEmpty()
            AddonCatalogOption(addonId, addonName, type, id, c.str("name").ifBlank { id }, genres, "genre" in required)
        }
    }

    /**
     * Nome de um catálogo do manifest, de qualquer tipo e com qualquer filtro. O cache da Início só guarda os
     * catálogos que abrem sem filtro, e a fileira de uma pasta de coleção pode apontar para um que ficou de fora.
     * Null quando o manifest não tem o catálogo ou ele não tem nome.
     */
    fun catalogName(manifest: JsonObject, type: String, id: String): String? =
        manifest.arr("catalogs")?.firstNotNullOfOrNull { el -> el.obj()?.takeIf { it.str("id") == id && it.str("type") == type } }
            ?.str("name")?.ifBlank { null }

    /**
     * Catálogos de filme e série da aba Descobrir, com os filtros que o manifest declara. Cada extra
     * com lista de opções (gênero, ano, o que o addon inventar) vira um filtro. Catálogo que exige um
     * extra sem opções, como a busca, fica de fora. Aceita também o formato antigo do manifest
     * (extraRequired e a lista genres solta no catálogo).
     */
    fun discoverCatalogs(manifest: JsonObject, base: String): List<AddonCatalogOption> {
        val addonId = manifest.str("id")
        if (addonId.isBlank()) return emptyList()
        val addonName = manifest.str("name").ifBlank { addonId }
        val arr = manifest.arr("catalogs") ?: return emptyList()
        return arr.mapNotNull { el ->
            val c = el.obj() ?: return@mapNotNull null
            val type = c.str("type")
            val id = c.str("id")
            if (id.isBlank() || (type != "movie" && type != "series")) return@mapNotNull null
            val declared = c.arr("extra")?.mapNotNull { it.obj() }.orEmpty()
            val required = declared.filter { it.bool("isRequired") }.map { it.str("name") }.toMutableSet()
            required += c.strings("extraRequired")
            val extras = declared.mapNotNull { e ->
                val name = e.str("name")
                val options = e.strings("options").distinct().take(MAX_OPTIONS)
                if (name.isBlank() || name == "skip" || name == "search" || options.isEmpty()) null
                else AddonCatalogExtra(name, options, name in required)
            }.distinctBy { it.name }.toMutableList()
            if (extras.none { it.name == "genre" }) {
                val legacy = c.strings("genres").distinct().take(MAX_OPTIONS)
                if (legacy.isNotEmpty()) extras += AddonCatalogExtra("genre", legacy, "genre" in required)
            }
            // Exige um filtro que o Descobrir não sabe preencher.
            if (required.any { r -> r.isNotBlank() && extras.none { it.name == r } }) return@mapNotNull null
            val genre = extras.firstOrNull { it.name == "genre" }
            AddonCatalogOption(
                addonId, addonName, type, id, c.str("name").ifBlank { id },
                genres = genre?.options.orEmpty(), genreRequired = genre?.required == true,
                base = base, extras = extras,
            )
        }
    }

    /**
     * Endereço de uma página do catálogo. Os filtros vão no trecho extra do Stremio, na ordem em que
     * chegam e com o skip no fim (genre=Ação&skip=40). Filtro sem valor e o nome skip são ignorados.
     */
    fun catalogUrl(base: String, type: String, id: String, extra: Map<String, String> = emptyMap(), skip: Int = 0): String {
        val parts = extra.filter { (k, v) -> k.isNotBlank() && v.isNotBlank() && k != "skip" }
            .map { (k, v) -> encodeURIComponent(k) + "=" + encodeURIComponent(v) } +
            (if (skip > 0) listOf("skip=$skip") else emptyList())
        return baseOf(base) + "/catalog/" + encodeURIComponent(type) + "/" + encodeURIComponent(id) +
            (if (parts.isEmpty()) "" else "/" + parts.joinToString("&")) + ".json"
    }

    private val linkRegex = Regex("""(?i)(stremio|https?)://[^\s"'<>`]+?/manifest\.json""")

    /**
     * Valida um texto capturado da página de configuração (cópia, navegação ou varredura).
     * Só aceita URL http(s) ou stremio:// que aponta para manifest.json, com host de verdade.
     * Devolve a URL https normalizada, ou null se o texto não traz link de addon.
     */
    fun capturedLink(text: String?): String? {
        if (text.isNullOrBlank() || text.length > 8000) return null
        val raw = linkRegex.find(text)?.value ?: return null
        val host = Regex("^(?i)(?:stremio|https?)://([^/?#]+)").find(raw)?.groupValues?.get(1) ?: return null
        // Host só com letras, números, ponto, hífen e porta. Barra invertida, %, @ e afins ficam de fora,
        // porque parsers diferentes leem esses casos de jeitos diferentes.
        if (!Regex("""^[A-Za-z0-9.-]+(:\d{1,5})?$""").matches(host)) return null
        if (!host.contains('.') && !host.startsWith("localhost")) return null
        return normalizeManifestUrl(raw).takeIf { it.isNotBlank() }
    }

    /**
     * Site de um link, sem subdomínio (torrentio.strem.fun e strem.fun dão strem.fun). Usa o mesmo
     * parser do OkHttp que baixa o manifest e a lista pública de sufixos, para não divergir dele.
     * Serve para avisar quando o link capturado vem de outro site que não o do addon.
     */
    fun siteOf(url: String): String {
        var u = url.trim()
        if (u.startsWith("stremio://", true)) u = "https://" + u.substring("stremio://".length)
        val http = u.toHttpUrlOrNull() ?: return ""
        return http.topPrivateDomain() ?: http.host
    }

    /** Esquemas que a página de configuração pode abrir. O resto é bloqueado. */
    fun allowedScheme(url: String): Boolean {
        val s = url.substringBefore(':').lowercase()
        return s == "http" || s == "https" || s == "stremio"
    }

    /** Lê a resposta do catálogo da comunidade. Ignora addon sem manifest ou sem URL http(s). */
    fun parseCommunity(json: String): List<CommunityAddon> {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return emptyList()
        val list = root.arr("addons") ?: return emptyList()
        return list.mapIndexedNotNull { i, el ->
            val a = el.obj() ?: return@mapIndexedNotNull null
            val m = a.obj("manifest") ?: return@mapIndexedNotNull null
            val url = a.str("transportUrl")
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return@mapIndexedNotNull null
            val hints = m.obj("behaviorHints")
            CommunityAddon(
                rank = i,
                url = url,
                id = m.str("id"),
                name = m.str("name").ifBlank { hostOf(url) },
                version = m.str("version"),
                description = m.str("description"),
                logo = m.str("logo").takeIf { it.startsWith("http", true) }.orEmpty(),
                types = m.strings("types"),
                resources = resourcesOf(m),
                config = m.arr("config")?.mapNotNull { configField(it) }.orEmpty(),
                configurable = hints.bool("configurable") || hints.bool("configurationRequired"),
                configRequired = hints.bool("configurationRequired"),
                p2p = hints.bool("p2p"),
                adult = hints.bool("adult"),
            )
        }
    }

    /** "resources" aceita string ("stream") ou objeto ({name:"stream", types:[...]}). */
    fun resourcesOf(m: JsonObject): List<String> = m.arr("resources")?.mapNotNull { r ->
        when {
            r.isJsonPrimitive -> r.asString
            r.isJsonObject -> r.asJsonObject.str("name")
            else -> null
        }?.takeIf { it.isNotBlank() }
    }.orEmpty()

    private fun configField(el: JsonElement): AddonConfigField? {
        val c = el.obj() ?: return null
        val key = c.str("key").ifBlank { return null }
        val def = c.get("default")?.takeIf { it.isJsonPrimitive }?.asString
        return AddonConfigField(
            key = key,
            type = c.str("type").ifBlank { "text" },
            title = c.str("title").ifBlank { key },
            default = def,
            options = c.strings("options"),
            required = c.bool("required"),
        )
    }

    // ── atalhos de leitura tolerante (manifest de comunidade vem de tudo que é jeito) ──
    private fun JsonElement.obj(): JsonObject? = if (isJsonObject) asJsonObject else null
    private fun JsonObject.obj(k: String): JsonObject? = get(k)?.obj()
    private fun JsonObject.arr(k: String): JsonArray? = get(k)?.takeIf { it.isJsonArray }?.asJsonArray
    private fun JsonObject.str(k: String): String =
        get(k)?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
    private fun JsonObject.strings(k: String): List<String> =
        arr(k)?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() } }.orEmpty()
    private fun JsonObject?.bool(k: String): Boolean =
        this?.get(k)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrDefault(false) } ?: false
}
