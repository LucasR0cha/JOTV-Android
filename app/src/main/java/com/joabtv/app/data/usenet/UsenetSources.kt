package com.joabtv.app.data.usenet

import com.joabtv.app.data.remote.StremioStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.InterruptedIOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Uma reprodução aberta pelo motor. O player fecha quando troca de fonte ou sai. [alt] é a cópia que abriu (a mesma
 * versão pode vir de vários indexadores) e [alts] quantas o link tem, para o player pedir a seguinte se esta cair.
 */
class UsenetPlayback(val engine: UsenetEngine, val media: UsenetMedia, val alt: Int = 0, val alts: Int = 1) : java.io.Closeable {
    override fun close() = runCatching { engine.close() }.let { }
}

/** A mesma versão junta num resultado só. [item] é a cópia principal, com as outras dentro do link, e [indexers] diz de onde vieram. */
class MergedRelease(val item: NewznabItem, val indexers: List<String>)

/**
 * Liga o motor NNTP ao app. Busca nos indexadores do perfil, entrega cada resultado como fonte da lista
 * (kind "nntp", endereço nntp://) e abre a reprodução direto no provedor Usenet, sem debrid.
 */
@Singleton
class UsenetSources @Inject constructor(private val config: UsenetConfigRepository) {
    private val newznab by lazy { NewznabClient(com.joabtv.app.data.remote.AppDns.mediaClient) { config.config.value.userAgent } }

    /** Tem provedor e indexador ligados. Sem os dois não há o que buscar. */
    fun active(): Boolean = config.config.value.let { c -> c.servers.any { it.enabled } && c.indexers.any { it.enabled } }

    suspend fun search(type: String, imdbId: String, season: Int?, episode: Int?): List<StremioStream> = withContext(Dispatchers.IO) {
        if (!active() || imdbId.isBlank()) return@withContext emptyList()
        val indexers = config.config.value.indexers
        val found = coroutineScope {
            indexers.filter { it.enabled }.map { idx ->
                async {
                    runCatching {
                        if (type == "series" && season != null && episode != null) newznab.searchEpisode(idx, season, episode, imdbId = imdbId)
                        else newznab.searchMovie(idx, imdbId)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }
        // A mesma versão em vários indexadores vira um cartão só, com as outras cópias de reserva dentro do link.
        merge(found, indexers).map(::toStream)
    }

    /**
     * Baixa o NZB e abre o vídeo no provedor. Bloqueia, chamar fora da tela. Erro sai como UsenetException.
     *
     * O link pode carregar a mesma versão em outros indexadores. A cópia que não baixa, veio incompleta ou perdeu artigos
     * dá lugar à seguinte. [skip] pula as que já falharam, quando o player pede de novo depois de uma queda no meio do
     * vídeo. [season] e [episode] escolhem o arquivo num pacote de temporada.
     */
    suspend fun open(url: String, season: Int? = null, episode: Int? = null, skip: Int = 0): UsenetPlayback = withContext(Dispatchers.IO) {
        val link = nzbOf(url) ?: throw UsenetException("Fonte NNTP inválida")
        val servers = config.config.value.servers.filter { it.enabled }
        if (servers.isEmpty()) throw UsenetException("Cadastre um provedor Usenet nas Configurações")
        val copies = NewznabClient.copiesOf(link, config.config.value.indexers)
        if (skip >= copies.size) throw UsenetException("Sem outra cópia deste lançamento")
        val want = episode?.takeIf { it > 0 }?.let { EpisodeWant(season, it) }
        var first: Exception? = null
        for (k in skip until copies.size) {
            try {
                val bytes = newznab.downloadCopy(copies[k])
                val engine = UsenetEngine(servers)
                try {
                    return@withContext UsenetPlayback(engine, engine.open(bytes.inputStream(), want), k, copies.size)
                } catch (e: Throwable) {
                    engine.close()
                    throw e
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (first == null) first = e
                if (copyWontHelp(e)) throw e
                // Vale o motivo da primeira cópia tentada, que é a do indexador preferido.
                if (k + 1 >= copies.size) throw first ?: e
            }
        }
        throw first ?: UsenetException("Sem outra cópia deste lançamento")
    }

    private fun toStream(m: MergedRelease): StremioStream {
        val item = m.item
        val t = item.title
        val extra = m.indexers.size - 1
        return StremioStream(
            label = t.take(80), url = PREFIX + java.net.URLEncoder.encode(item.nzbUrl, "UTF-8"),
            // Um addon só para a seção e para a pílula do filtro. O indexador aparece no nome da fonte.
            addon = ADDON, qualityRank = com.joabtv.app.data.remote.qualityRankOf(t),
            hdr = com.joabtv.app.data.remote.hasHdr(t), dolbyVision = com.joabtv.app.data.remote.hasDolbyVision(t),
            atmos = com.joabtv.app.data.remote.hasAtmos(t), ptAudio = com.joabtv.app.data.remote.ptAudio(t),
            releaseText = t, fileName = t.take(512), fileSize = item.sizeBytes.coerceAtLeast(0),
            name = "📰 NNTP ${item.indexer}" + if (extra > 0) " +$extra" else "", kind = "nntp",
        )
    }

    companion object {
        const val PREFIX = "nntp://nzb/"
        const val KEY = "usenet:nntp"
        const val ADDON = "Usenet"
        fun isNntp(url: String?) = url?.startsWith(PREFIX) == true
        fun nzbOf(url: String): String? = if (isNntp(url)) runCatching { java.net.URLDecoder.decode(url.removePrefix(PREFIX), "UTF-8") }.getOrNull() else null

        /** Falha em que outra cópia do NZB não ajuda (leitura cancelada, login recusado ou provedor fora do ar). */
        fun copyWontHelp(e: Throwable): Boolean =
            e is NntpAuthException || e is NntpConnectionLostException || e is NntpDownException || e is InterruptedIOException

        /** Nome do lançamento sem pontuação, para saber se dois indexadores falam da mesma versão. */
        fun releaseKey(title: String): String = title.lowercase().replace(Regex("[^a-z0-9]+"), ".").trim('.')

        /**
         * Junta num resultado só a mesma versão que veio de mais de um indexador. Fica na frente a cópia do indexador de
         * maior prioridade (1 é a mais alta) e, no empate, a do que respondeu mais rápido. As outras seguem dentro do link
         * (next=), e a abertura passa para a seguinte quando uma não baixa ou perdeu os artigos.
         */
        fun merge(items: List<NewznabItem>, indexers: List<UsenetIndexer>): List<MergedRelease> {
            class Group(val first: NewznabItem, var link: String, var size: Long, val names: MutableList<String>)
            val priority = indexers.associate { it.name to it.priority.coerceIn(1, 5) }
            val groups = ArrayList<Group>()
            val byKey = HashMap<String, MutableList<Group>>()
            val ordered = items.withIndex().filter { it.value.nzbUrl.isNotBlank() }
                .sortedWith(compareBy({ priority[it.value.indexer] ?: 1 }, { it.value.ms }, { it.index })).map { it.value }
            for (item in ordered) {
                val key = releaseKey(item.title)
                val size = item.sizeBytes.coerceAtLeast(0)
                // Mesmo nome com tamanho muito diferente é outro envio. Duas vezes no mesmo indexador também são dois envios.
                val hit = if (key.isEmpty()) null else byKey[key]?.firstOrNull { g ->
                    val near = size == 0L || g.size == 0L || abs(size - g.size) * 5 <= maxOf(size, g.size)
                    near && item.indexer !in g.names && g.names.size < NewznabClient.MAX_COPIES
                }
                if (hit != null) {
                    val more = (if ('#' in hit.link) "&" else "#") + "next=" + NewznabClient.encodeCopy(item.nzbUrl)
                    if (hit.link.length + more.length > MAX_LINK) continue
                    hit.link += more
                    hit.names += item.indexer
                    if (hit.size == 0L) hit.size = size
                    continue
                }
                val group = Group(item, item.nzbUrl, size, arrayListOf(item.indexer))
                groups += group
                if (key.isNotEmpty()) byKey.getOrPut(key) { ArrayList() } += group
            }
            return groups.map { g -> MergedRelease(g.first.copy(nzbUrl = g.link, sizeBytes = g.size), g.names) }
        }

        /** Teto do link com as cópias dentro. Cópia que estoura fica de fora. */
        private const val MAX_LINK = 6000
    }
}
