package com.joabtv.app.data.poster

import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem

/**
 * Pôster por modelo de URL, no formato do Nuvio (PostersPlus e serviços parecidos).
 * O modelo só vale na hora de desenhar. Nunca vai para o item, para a Minha Lista nem para o
 * histórico, porque costuma levar chaves de API escritas por extenso.
 * O contrato é o mesmo do web e do Roku (os casos de teste são os mesmos nas três versões).
 */
object PosterTemplate {
    /** Dados do título que alimentam os marcadores do modelo. */
    data class Ctx(
        val tmdbId: String?,
        val imdbId: String?,
        val id: String?,
        val type: String?,
        /** poster, landscape ou square. */
        val shape: String,
    )

    /** Modelo do servidor público do PostersPlus, sem chave nenhuma. Serve de ponto de partida. */
    const val PRESET_PUBLIC = "https://postersplus.cc/poster?tmdb_id={tmdb_id?}&imdb_id={imdb_id?}&stremio_id={id}&type={type}&shape={shape}"

    private val VALID = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    /** Modelo que dá para guardar. Link http ou https sem espaço, ou vazio, que desliga. */
    fun isValid(template: String): Boolean = template.trim().let { it.isEmpty() || VALID.matches(it) }

    private val IMDB = Regex("^tt\\d+")
    // Um marcador é {nome}, {nome?} ou {a|b|c}, como no CustomPosterUrlResolver do Nuvio. A caixa não importa.
    private val marker = Regex("\\{([A-Za-z_]+(?:\\|[A-Za-z_]+)*)(\\?)?\\}")
    private val RPDB = listOf("ratingposterdb.com", "aioratings.com", "top-posters.com", "btttr.cc")
    private val SERVICES = listOf("imdb", "tmdb", "tvdb", "kitsu", "anilist", "mal", "anidb")

    /** %7B, %7D e %7C viram chave e barra antes da leitura, como no Nuvio. */
    private fun decoded(t: String) = t.replace("%7B", "{", true).replace("%7D", "}", true).replace("%7C", "|", true)
    private val customQuery = Regex("[?&](tmdb_id|imdb_id|stremio_id|kitsu_id|anilist_id|mal_id)=", RegexOption.IGNORE_CASE)

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** posterShape do addon (poster, landscape, square) para o nome que o app usa. */
    fun shapeOf(raw: String?): String = when (raw?.trim()?.lowercase()) {
        "landscape", "wide" -> "landscape"
        "square" -> "square"
        else -> "poster"
    }

    /**
     * O que o cartão desenha. [plain] diz que a arte já traz nota, selos e faixas, então o app não põe os dele.
     * Com o modelo, [fallback] é a arte própria do título, para o caso de a imagem do modelo falhar (400 do
     * quadrado, 503 de servidor ocupado ou sem rede para ele).
     */
    data class Art(val url: String?, val plain: Boolean, val fallback: String? = null)

    /** Dados do título para os marcadores do modelo. O id é o do addon, ou o do TMDB quando o título veio dele. */
    fun ctxOf(item: MovieItem, shape: String): Ctx {
        val imdb = item.imdbId.ifBlank { IMDB.find(item.sourceId)?.value ?: item.embedId.takeIf { IMDB.matches(it) } }
        return Ctx(
            tmdbId = item.tmdbId.takeIf { it > 0 }?.toString(),
            imdbId = imdb,
            // Sem código do TMDB o id fica vazio. "tmdb:0" virava tmdb_id 0 na leitura dos ids do modelo.
            id = item.sourceId.ifBlank { imdb ?: item.tmdbId.takeIf { it > 0 }?.let { "tmdb:$it" }.orEmpty() },
            type = if (item.type == MediaType.SERIES) "series" else "movie",
            shape = shape,
        )
    }

    /** Arte do cartão. Pôster que o addon já personalizou vale mais que o modelo do perfil. */
    fun artFor(item: MovieItem, template: String?, shape: String): Art {
        val own = item.posterUrl.ifBlank { item.backdropUrl }.ifBlank { null }
        val ownCustom = isCustomUrl(item.posterUrl)
        if (!ownCustom) resolve(template, ctxOf(item, shape))?.let { return Art(it, plain = true, fallback = own) }
        return Art(own, plain = ownCustom)
    }

    /** Quantas vezes a largura do retrato vale a largura de um cartão de forma [shape]. Medidas das pastas de coleção. */
    fun widthFactor(shape: String): Float = when (shape) {
        "landscape" -> 1.72f
        "square" -> 1.17f
        else -> 1f
    }

    /** Proporção largura por altura da arte de um cartão de forma [shape]. */
    fun aspectOf(shape: String): Float = when (shape) {
        "landscape" -> 16f / 9f
        "square" -> 1f
        else -> 2f / 3f
    }

    /** Com {shape} no modelo o Nuvio troca também a arte paisagem e a do Continuar assistindo. */
    fun hasShape(template: String?): Boolean =
        template != null && marker.findAll(decoded(template)).any { m -> m.groupValues[1].lowercase().split('|').any { it == "shape" } }

    private fun typeOf(raw: String?): String? = when {
        raw.isNullOrBlank() -> null
        raw.equals("movie", ignoreCase = true) -> "movie"
        else -> "series"
    }

    /**
     * Ids de um título para os marcadores. Os de outros serviços saem do prefixo do id ("kitsu:7442"), e o imdb e o
     * tmdb que o app já sabe valem mais. [idType] e [typedId] seguem o Nuvio.
     */
    private class Ids(ctx: Ctx) {
        val id = ctx.id.orEmpty()
        private fun pre(p: String) = id.takeIf { it.startsWith("$p:") }?.removePrefix("$p:")?.ifBlank { null }
        val imdb = ctx.imdbId?.ifBlank { null } ?: id.takeIf { it.startsWith("tt") }
        val tmdb = ctx.tmdbId?.ifBlank { null } ?: pre("tmdb")
        val tvdb = pre("tvdb")
        val kitsu = pre("kitsu")
        val anilist = pre("anilist")
        val mal = pre("mal")
        val anidb = pre("anidb")
        val type = typeOf(ctx.type).orEmpty()
        val shape = ctx.shape
        val idType = when {
            id.startsWith("tt") -> "imdb"
            ':' in id -> id.substringBefore(':').lowercase().takeIf { it in SERVICES } ?: "unknown"
            else -> "unknown"
        }
        private val rawId = if (':' in id && !id.startsWith("tt")) id.substringAfter(':') else id
        val typedId = if (idType == "tmdb" || idType == "tvdb") "${if (type == "movie") "movie" else "series"}-$rawId" else rawId

        /** Valor do marcador. null quando o nome não é conhecido. */
        fun of(name: String): String? = when (name) {
            "id" -> id
            "id_type" -> idType
            "typed_id" -> typedId
            "type" -> type
            "shape" -> shape
            "imdb_id" -> imdb.orEmpty()
            "tmdb_id" -> tmdb.orEmpty()
            "tvdb_id" -> tvdb.orEmpty()
            "kitsu_id" -> kitsu.orEmpty()
            "anilist_id" -> anilist.orEmpty()
            "mal_id" -> mal.orEmpty()
            "anidb_id" -> anidb.orEmpty()
            else -> null
        }
    }

    /**
     * Uma passada pelos marcadores. Obrigatório sem valor (ou de nome desconhecido) descarta o modelo, opcional vira
     * vazio. Nas alternativas vale a primeira com valor, nome desconhecido é pulado e sem nenhuma o modelo é descartado.
     */
    private fun fill(t: String, ids: Ids): String? {
        var missing = false
        val out = marker.replace(t) { m ->
            val names = m.groupValues[1].lowercase().split('|')
            val optional = m.groupValues[2] == "?" && names.size == 1
            val value = if (names.size > 1) names.firstNotNullOfOrNull { ids.of(it)?.ifEmpty { null } }.orEmpty()
            else ids.of(names[0]).orEmpty()
            if (value.isEmpty()) {
                if (!optional) missing = true
                ""
            } else enc(value)
        }
        return if (missing) null else out
    }

    /** Família RPDB. Sem o id que o modelo pede, troca o trecho do serviço e o marcador, na ordem do Nuvio. */
    // O trecho inteiro ({type}-, movie- ou series- mais o marcador) vira o valor certo. O Kotlin do Nuvio erra o {type}-.
    private fun rpdbFallbacks(t: String, ids: Ids): List<String> {
        val tp = if (ids.type == "movie") "movie" else "series"
        val order = listOf("imdb", "tmdb", "tvdb")
        val from = order.firstOrNull { "{${it}_id}" in t } ?: return emptyList()
        val value = mapOf("imdb" to ids.imdb, "tmdb" to ids.tmdb?.let { "$tp-$it" }, "tvdb" to ids.tvdb?.let { "$tp-$it" })
        val m = "{${from}_id}"
        return order.filter { it != from }.mapNotNull { to ->
            val v = value[to] ?: return@mapNotNull null
            t.replace("/$from/", "/$to/").replace("{type}-$m", v).replace("movie-$m", v).replace("series-$m", v).replace(m, v)
        }
    }

    /**
     * Devolve a URL pronta, ou null quando o modelo não se aplica e o cartão fica com o pôster dele.
     * Gramática do Nuvio (alternativas com barra, id_type, typed_id, ids de outros serviços e a queda do RPDB).
     */
    fun resolve(template: String?, ctx: Ctx): String? {
        val t = decoded(template?.trim().orEmpty())
        if (t.isEmpty() || ctx.shape == "square") return null
        if (ctx.shape == "landscape" && !hasShape(t)) return null
        val ids = Ids(ctx)
        val out = fill(t, ids)
            ?: if (RPDB.any { it in t.lowercase() }) rpdbFallbacks(t, ids).firstNotNullOfOrNull { fill(it, ids) } else null
        return out?.takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }
    }

    /**
     * Verdadeiro quando o pôster já vem com nota, selos e faixas desenhados na imagem (PostersPlus,
     * RPDB). Só lista positiva, para não esconder os selos do app em arte limpa de outro servidor.
     */
    fun isCustomUrl(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        if (!u.startsWith("http", ignoreCase = true)) return false
        val bare = u.substringBefore('#').substringBefore('?').substringAfter("://")
        val host = bare.substringBefore('/').lowercase()
        if (host.contains("postersplus") || host == "ratingposterdb.com" || host.endsWith(".ratingposterdb.com")) return true
        val last = bare.substringAfter('/', "").trimEnd('/').substringAfterLast('/')
        return last.equals("poster", ignoreCase = true) && customQuery.containsMatchIn(u)
    }
}
