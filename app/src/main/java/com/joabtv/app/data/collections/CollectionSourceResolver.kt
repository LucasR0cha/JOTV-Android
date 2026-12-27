package com.joabtv.app.data.collections

import com.joabtv.app.data.local.AddonEntry
import com.joabtv.app.data.local.CachedAddon
import com.joabtv.app.data.local.PlatformPrefs
import com.joabtv.app.data.remote.AddonCatalogOption
import com.joabtv.app.data.remote.AddonLinks
import com.joabtv.app.data.remote.AddonMetaResolver
import com.joabtv.app.data.remote.CatalogPaging
import com.joabtv.app.data.remote.PickAddon
import com.joabtv.app.data.remote.StremioAddonService
import com.joabtv.app.data.remote.TmdbApiService
import com.joabtv.app.data.remote.dto.toMovieItem
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Aviso da fonte sem addon ligado. O id do addon não aparece porque pode levar o token da conta. */
internal fun missingAddonText(addonId: String?, addons: List<AddonEntry>, meta: Map<String, CachedAddon>): String {
    val off = addons.firstOrNull { e ->
        !e.enabled && e.id.ifBlank { meta[AddonLinks.baseOf(e.url)]?.id.orEmpty() }.let { it.isNotBlank() && it == addonId }
    } ?: return "Instale e ligue o addon desta fonte para ver os títulos"
    val name = meta[AddonLinks.baseOf(off.url)]?.name?.ifBlank { null } ?: AddonLinks.hostOf(off.url)
    return "Ligue o addon $name para ver esta fonte"
}

/**
 * Carrega o conteúdo das fontes das pastas e serve o editor (catálogos dos addons, atalhos,
 * buscas e filtros do TMDB). As regras de cada fonte seguem o Nuvio, para a mesma coleção
 * mostrar a mesma coisa nos dois apps.
 */
@Singleton
class CollectionSourceResolver @Inject constructor(
    private val tmdb: TmdbApiService,
    private val prefs: PlatformPrefs,
    private val stremio: StremioAddonService,
    private val addonMetas: AddonMetaResolver,
) {
    /**
     * Uma página. [next] é o cursor da próxima (página do TMDB ou skip do addon), null quando acabou.
     * [paging] é o estado da leitura de um catálogo de addon, que quem chama devolve no pedido seguinte.
     */
    data class Page(
        val items: List<MovieItem>,
        val next: Int?,
        val error: String? = null,
        val paging: CatalogPaging.Cursor? = null,
    )

    /** Atalho do editor (estúdio ou canal conhecido), os mesmos do Nuvio. */
    data class Preset(val label: String, val source: CollectionSource)

    /** Resultado de busca do editor. [image] é logo, pôster ou foto. */
    data class SearchHit(val id: Int, val name: String, val image: String?, val sub: String = "")

    suspend fun load(
        source: CollectionSource,
        cursor: Int? = null,
        paging: CatalogPaging.Cursor = CatalogPaging.Cursor(),
    ): Page = withContext(Dispatchers.IO) {
        try {
            when {
                source.isTrakt -> Page(emptyList(), null, "Lista do Trakt precisa da conta do Trakt, que esta versão ainda não tem")
                source.isAddon -> loadAddon(source, cursor ?: 0, paging)
                else -> loadTmdb(source, cursor ?: 1)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Page(emptyList(), null, "Não deu para carregar agora")
        }
    }

    private suspend fun loadAddon(s: CollectionSource, skip: Int, paging: CatalogPaging.Cursor): Page {
        val base = addonBase(s)
            ?: return Page(emptyList(), null, missingAddonText(s.addonId, prefs.addons.value, prefs.addonMetaFlow.value))
        val type = s.type.orEmpty()
        val id = s.catalogId.orEmpty()
        // O gênero da pasta vale primeiro. Sem ele, o filtro obrigatório do catálogo pela regra do manifest (o None não vai).
        val extra = prefs.addonMetaFlow.value[base]?.catalogs?.firstOrNull { it.type == type && it.id == id }?.extra.orEmpty()
        val metas = stremio.catalogMetas(base, type, id, skip, s.genre, extra)
            ?: return Page(emptyList(), null, "O addon não respondeu")
        val page = CatalogPaging.take(metas)
        val items = addonMetas.resolve(page, type)
        // Segue enquanto o addon mandar título novo, de qualquer tamanho de página (vários mandam 20 ou 30).
        val next = CatalogPaging.advance(paging.copy(skip = skip), metas, page, items.size)
        return Page(items, next.skip.takeIf { next.more }, paging = next)
    }

    /**
     * Nome do catálogo de uma fonte de addon, para a aba e a fileira da pasta. Vale o cache da Início e, quando ele não
     * sabe (cache antigo sem id, catálogo que exige gênero), o manifest inteiro. Null quando não acha.
     */
    suspend fun catalogName(s: CollectionSource): String? {
        val base = addonBase(s) ?: return null
        val type = s.type.orEmpty()
        val id = s.catalogId.orEmpty()
        prefs.addonMetaFlow.value[base]?.catalogs?.firstOrNull { it.id == id && it.type == type }?.let { return it.name }
        val url = prefs.addons.value.firstOrNull { AddonLinks.baseOf(it.url) == base }?.url ?: return null
        return stremio.catalogName(url, type, id)
    }

    /**
     * Base do addon da fonte, pela escolha do [AddonLinks.pickAddon]. O de mesmo id de manifest (é o que o JSON do Nuvio
     * guarda) ganha. Sem ele, o mesmo addon com outro token que tenha o catálogo. Lê o manifest só do addon ligado que
     * ainda não tem cache e pode servir (sem id conhecido, ou com o id parecido).
     */
    private suspend fun addonBase(s: CollectionSource): String? {
        val addonId = s.addonId.orEmpty()
        if (addonId.isBlank()) return null
        val installed = prefs.addons.value.filter { it.enabled }
        fun list(): List<PickAddon> {
            val meta = prefs.addonMetaFlow.value
            return installed.map { e ->
                val base = AddonLinks.baseOf(e.url)
                PickAddon(base, e.id.ifBlank { meta[base]?.id.orEmpty() }, meta[base]?.catalogs)
            }
        }
        fun pick(l: List<PickAddon>) = AddonLinks.pickAddon(addonId, s.type.orEmpty(), s.catalogId.orEmpty(), l)
        val known = list()
        // O de mesmo id já conhecido abre sem ler nada.
        if (known.any { it.manifestId == addonId }) return pick(known)
        // Cache antigo ou ausente. Ler o manifest grava o id e os catálogos para a próxima vez.
        val toRead = installed.zip(known).filter { (_, p) ->
            p.manifestId.isBlank() || (p.catalogs == null && AddonLinks.sameAddonOtherToken(addonId, p.manifestId))
        }
        if (toRead.isEmpty()) return pick(known)
        toRead.forEach { (e, _) -> stremio.getManifest(e.url) }
        return pick(list())
    }

    private suspend fun loadTmdb(s: CollectionSource, page: Int): Page {
        val key = prefs.tmdbApiKey
        val type = s.tmdbType ?: return Page(emptyList(), null, "Fonte do TMDB desconhecida")
        val id = s.tmdbId
        if (type != TmdbSourceType.DISCOVER && id == null) return Page(emptyList(), null, "Fonte do TMDB sem id")
        return when (type) {
            TmdbSourceType.LIST -> {
                val r = tmdb.getList(id!!, page, apiKey = key)
                Page(sorted(r.items.filterNot { it.adult }.map { it.toMovieItem() }.withPoster(), s.sortBy), if (r.page < r.totalPages && r.items.isNotEmpty()) page + 1 else null)
            }
            TmdbSourceType.COLLECTION -> {
                val r = tmdb.getCollection(id!!, apiKey = key)
                Page(sorted(r.parts.filterNot { it.adult }.map { it.toMovieItem().copy(type = MediaType.MOVIE) }.withPoster(), s.sortBy), null)
            }
            TmdbSourceType.PERSON, TmdbSourceType.DIRECTOR -> {
                val r = tmdb.getPersonCredits(id!!, apiKey = key)
                val credits = if (type == TmdbSourceType.DIRECTOR) r.crew.filter { it.job.equals("Director", true) } else r.cast
                // Com tipo escolhido, fica só filme ou só série (o Nuvio troca o tipo, aqui filtra).
                val want = s.mediaType?.trim()?.lowercase()
                val items = credits.filterNot { it.adult }
                    .filter { c -> want.isNullOrBlank() || ((want == "tv" || want == "series") == (c.mediaType == "tv")) }
                    .map { it.toMovieItem() }
                    .distinctBy { "${it.type}:${it.tmdbId}" }
                Page(sorted(items.withPoster(), s.sortBy), null)
            }
            TmdbSourceType.COMPANY, TmdbSourceType.NETWORK, TmdbSourceType.DISCOVER -> {
                val r = tmdb.discoverRaw(if (s.tv) "tv" else "movie", TmdbCollectionRules.discoverQuery(s, page), apiKey = key)
                val items = r.results.filterNot { it.adult }
                    .map { it.toMovieItem().copy(type = if (s.tv) MediaType.SERIES else MediaType.MOVIE) }
                Page(items.withPoster(), if (r.page < r.totalPages && r.results.isNotEmpty()) page + 1 else null)
            }
        }
    }

    private fun List<MovieItem>.withPoster() = filter { it.posterUrl.isNotBlank() }

    /** Ordem das fontes que vêm inteiras (lista, franquia e pessoa), como o sortedFor do Nuvio. */
    private fun sorted(items: List<MovieItem>, sortBy: String?): List<MovieItem> = when (sortBy) {
        TmdbCollectionRules.SORT_RATING -> items.sortedWith(compareByDescending<MovieItem> { it.rating }.thenByDescending { it.releaseDate })
        TmdbCollectionRules.SORT_RELEASE, TmdbCollectionRules.SORT_FIRST_AIR -> items.sortedByDescending { it.releaseDate.ifBlank { it.year } }
        else -> items
    }

    // ── Editor ──────────────────────────────────────────────────────────────

    /** Catálogos de filme e série de todos os addons ligados. */
    suspend fun catalogOptions(): List<AddonCatalogOption> = coroutineScope {
        prefs.addons.value.filter { it.enabled }.map { e -> async { stremio.collectionCatalogs(e.url) } }.awaitAll().flatten()
    }

    fun presets(): List<Preset> = listOf(
        company("Marvel Studios", 420), company("Walt Disney Pictures", 2), company("Pixar", 3),
        company("Lucasfilm", 1), company("Warner Bros.", 174),
        network("Netflix", 213), network("HBO", 49), network("Disney+", 2739),
        network("Prime Video", 1024), network("Hulu", 453), network("Apple TV+", 2552),
    )

    private fun company(label: String, id: Int) = Preset(label, CollectionSource(
        provider = "tmdb", tmdbSourceType = TmdbSourceType.COMPANY.name, title = label, tmdbId = id, mediaType = "MOVIE", sortBy = TmdbCollectionRules.SORT_POPULAR,
    ))

    private fun network(label: String, id: Int) = Preset(label, CollectionSource(
        provider = "tmdb", tmdbSourceType = TmdbSourceType.NETWORK.name, title = label, tmdbId = id, mediaType = "TV", sortBy = TmdbCollectionRules.SORT_POPULAR,
    ))

    suspend fun searchCompanies(q: String): List<SearchHit> = safe {
        tmdb.searchCompanies(q, apiKey = prefs.tmdbApiKey).results.map { SearchHit(it.id, it.name, img(it.logoPath), it.originCountry.orEmpty()) }
    }

    suspend fun searchCollections(q: String): List<SearchHit> = safe {
        tmdb.searchCollections(q, apiKey = prefs.tmdbApiKey).results.map { SearchHit(it.id, it.name, img(it.posterPath)) }
    }

    suspend fun searchPeople(q: String): List<SearchHit> = safe {
        tmdb.searchPeople(q, apiKey = prefs.tmdbApiKey).results.map { p ->
            SearchHit(p.id, p.name, img(p.profilePath), when (p.department) { "Acting" -> "Atuação"; "Directing" -> "Direção"; null -> ""; else -> p.department })
        }
    }

    suspend fun searchKeywords(q: String): List<SearchHit> = safe {
        tmdb.searchKeywords(q, apiKey = prefs.tmdbApiKey).results.map { SearchHit(it.id, it.name, null) }
    }

    suspend fun genres(tv: Boolean): List<SearchHit> = safe {
        (if (tv) tmdb.getTvGenres(apiKey = prefs.tmdbApiKey) else tmdb.getMovieGenres(apiKey = prefs.tmdbApiKey)).genres.map { SearchHit(it.id, it.name, null) }
    }

    suspend fun providers(region: String, tv: Boolean): List<SearchHit> = safe {
        tmdb.getWatchProviders(if (tv) "tv" else "movie", region, apiKey = prefs.tmdbApiKey).results
            .sortedBy { it.priority }.map { SearchHit(it.id, it.name, img(it.logoPath)) }
    }

    /** Nome e imagem de uma fonte colada por id ou link. Null quando o TMDB não acha. */
    suspend fun describe(type: TmdbSourceType, id: Int): SearchHit? = withContext(Dispatchers.IO) {
        val key = prefs.tmdbApiKey
        runCatching {
            when (type) {
                TmdbSourceType.LIST -> tmdb.getList(id, apiKey = key).let { SearchHit(id, it.name.orEmpty(), img(it.posterPath)) }
                TmdbSourceType.COLLECTION -> tmdb.getCollection(id, apiKey = key).let { SearchHit(id, it.name, img(it.posterPath)) }
                TmdbSourceType.COMPANY -> tmdb.getCompany(id, key).let { SearchHit(id, it.name, img(it.logoPath)) }
                TmdbSourceType.NETWORK -> tmdb.getNetwork(id, key).let { SearchHit(id, it.name, img(it.logoPath)) }
                TmdbSourceType.PERSON, TmdbSourceType.DIRECTOR -> tmdb.getPerson(id, apiKey = key).let { SearchHit(id, it.name, img(it.profilePath)) }
                TmdbSourceType.DISCOVER -> null
            }
        }.getOrNull()?.takeIf { it.name.isNotBlank() }
    }

    private suspend fun safe(block: suspend () -> List<SearchHit>): List<SearchHit> = withContext(Dispatchers.IO) {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
    }

    private fun img(path: String?) = path?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w500$it" }

}
