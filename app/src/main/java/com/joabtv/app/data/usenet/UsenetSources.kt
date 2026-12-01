package com.joabtv.app.data.usenet

import com.joabtv.app.data.remote.StremioStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Uma reprodução aberta pelo motor. O player fecha quando troca de fonte ou sai. */
class UsenetPlayback(val engine: UsenetEngine, val media: UsenetMedia) : java.io.Closeable {
    override fun close() = runCatching { engine.close() }.let { }
}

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
        coroutineScope {
            config.config.value.indexers.filter { it.enabled }.map { idx ->
                async {
                    runCatching {
                        if (type == "series" && season != null && episode != null) newznab.searchEpisode(idx, season, episode, imdbId = imdbId)
                        else newznab.searchMovie(idx, imdbId)
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }.distinctBy { it.nzbUrl }.map(::toStream)
    }

    /** Baixa o NZB e abre o vídeo no provedor. Bloqueia, chamar fora da tela. Erro sai como UsenetException. */
    suspend fun open(url: String): UsenetPlayback = withContext(Dispatchers.IO) {
        val nzbUrl = nzbOf(url) ?: throw UsenetException("Fonte NNTP inválida")
        val servers = config.config.value.servers.filter { it.enabled }
        if (servers.isEmpty()) throw UsenetException("Cadastre um provedor Usenet nas Configurações")
        val bytes = newznab.downloadNzb(nzbUrl)
        val engine = UsenetEngine(servers)
        try { UsenetPlayback(engine, engine.open(bytes.inputStream())) } catch (e: Throwable) { engine.close(); throw e }
    }

    private fun toStream(item: NewznabItem): StremioStream {
        val t = item.title
        return StremioStream(
            label = t.take(80), url = PREFIX + java.net.URLEncoder.encode(item.nzbUrl, "UTF-8"),
            addon = "Usenet · ${item.indexer}", qualityRank = com.joabtv.app.data.remote.qualityRankOf(t),
            hdr = com.joabtv.app.data.remote.hasHdr(t), dolbyVision = com.joabtv.app.data.remote.hasDolbyVision(t),
            atmos = com.joabtv.app.data.remote.hasAtmos(t), ptAudio = com.joabtv.app.data.remote.ptAudio(t),
            releaseText = t, fileName = t.take(512), fileSize = item.sizeBytes.coerceAtLeast(0),
            name = "📰 NNTP ${item.indexer}", kind = "nntp",
        )
    }

    companion object {
        const val PREFIX = "nntp://nzb/"
        const val KEY = "usenet:nntp"
        fun isNntp(url: String?) = url?.startsWith(PREFIX) == true
        fun nzbOf(url: String): String? = if (isNntp(url)) runCatching { java.net.URLDecoder.decode(url.removePrefix(PREFIX), "UTF-8") }.getOrNull() else null
    }
}
