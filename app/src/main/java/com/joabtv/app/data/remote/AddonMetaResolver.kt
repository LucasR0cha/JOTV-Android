package com.joabtv.app.data.remote

import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.poster.PosterTemplate
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Troca o id do Stremio (tt, tmdb ou tvdb) pelo do TMDB, para o cartão abrir o detalhe normal. Usado
 * pelas fileiras de addon da Início, pelo Descobrir e pelas pastas das coleções. Item sem pôster ou sem
 * par no TMDB fica de fora. O tipo de cada cartão sai do [AddonLinks.metaKind].
 */
@Singleton
class AddonMetaResolver @Inject constructor(
    private val tmdb: TmdbApiService,
    private val prefs: PlatformPrefs,
) {
    /** Par achado no find, por tipo pedido e id procurado. O segundo valor diz se é série. */
    private val found = java.util.concurrent.ConcurrentHashMap<String, Pair<Int, Boolean>>()

    suspend fun resolve(metas: List<AddonMeta>, catalogType: String): List<MovieItem> = coroutineScope {
        val apiKey = prefs.tmdbApiKey
        metas.map { m ->
            async {
                if (m.poster.isBlank()) return@async null
                val kind = AddonLinks.metaKind(m.type, m.id, m.imdbId, catalogType)
                val link = AddonLinks.tmdbOf(m.id, m.imdbId, kind) ?: return@async null
                val (id, series) = if (link.tmdb > 0) link.tmdb to (kind == "series") else find(link, kind, apiKey) ?: return@async null
                val shape = PosterTemplate.shapeOf(m.posterShape)
                MovieItem(
                    tmdbId = id, embedId = id.toString(), title = m.name, overview = m.description,
                    // Arte paisagem do addon não serve de pôster 2:3 (iria para a Minha Lista e o histórico). Fica como fundo.
                    posterUrl = if (shape == "landscape") "" else m.poster,
                    backdropUrl = if (shape == "landscape") m.background.ifBlank { m.poster } else m.background,
                    year = m.year, rating = m.rating,
                    type = if (series) MediaType.SERIES else MediaType.MOVIE,
                    posterShape = shape, sourceId = m.id, imdbId = Regex("""^tt\d+""").find(m.id)?.value ?: m.imdbId,
                )
            }
        }.awaitAll().filterNotNull()
    }

    /**
     * Procura no find do TMDB. Filme pede a lista de filmes primeiro e série a de séries, e o cartão fica com o tipo do
     * catálogo, como antes. No find (catálogo all) vale a lista em que o TMDB achou, filmes primeiro.
     */
    private suspend fun find(link: TmdbLink, kind: String, apiKey: String): Pair<Int, Boolean>? {
        val key = "$kind|${link.source}|${link.lookup}"
        found[key]?.let { return it }
        val r = runCatching { tmdb.findByImdb(link.lookup, link.source, apiKey) }.getOrNull() ?: return null
        val movie = r.movieResults.firstOrNull()?.id
        val tv = r.tvResults.firstOrNull()?.id
        val hit = when (kind) {
            "series" -> (tv ?: movie)?.let { it to true }
            "movie" -> (movie ?: tv)?.let { it to false }
            else -> movie?.let { it to false } ?: tv?.let { it to true }
        } ?: return null
        found[key] = hit
        return hit
    }
}
