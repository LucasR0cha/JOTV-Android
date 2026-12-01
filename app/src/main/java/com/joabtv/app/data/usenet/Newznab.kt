package com.joabtv.app.data.usenet

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

/** Um resultado do indexador. [publishedAt] em milissegundos, 0 quando não veio. */
data class NewznabItem(
    val title: String,
    val nzbUrl: String,
    val sizeBytes: Long,
    val grabs: Int,
    val publishedAt: Long,
    val indexer: String,
) {
    override fun toString() = "NewznabItem(title=$title, size=$sizeBytes, indexer=$indexer)"
}

/** Busca no indexador pela API Newznab e baixa o NZB. Chamadas bloqueantes, rodar fora da thread principal. */
class NewznabClient(private val http: OkHttpClient, private val userAgent: () -> String = { "" }) {
    private fun ua() = cleanUserAgent(userAgent()).ifBlank { DEFAULT_USER_AGENT }

    fun searchMovie(indexer: UsenetIndexer, imdbId: String): List<NewznabItem> =
        get(indexer, movieUrl(indexer, imdbId))

    fun searchEpisode(indexer: UsenetIndexer, season: Int, episode: Int, imdbId: String? = null, tvdbId: String? = null): List<NewznabItem> =
        get(indexer, episodeUrl(indexer, season, episode, imdbId, tvdbId))

    /** Baixa o NZB com teto de [maxBytes], lendo aos poucos em vez de carregar tudo sem limite. */
    fun downloadNzb(url: String, maxBytes: Long = MAX_NZB_BYTES): ByteArray {
        val req = Request.Builder().url(url.toHttpUrlOrNull() ?: throw UsenetException("Link do NZB inválido")).header("User-Agent", ua()).build()
        try {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw UsenetException("Indexador respondeu ${res.code} ao baixar o NZB")
                val body = res.body ?: throw UsenetException("NZB vazio")
                if (body.contentLength() > maxBytes) throw UsenetException("NZB grande demais")
                return readCapped(body.byteStream(), maxBytes)
            }
        } catch (e: UsenetException) {
            throw e
        } catch (e: IOException) {
            throw UsenetException("Falha ao baixar o NZB (${redact(e.message)})")
        }
    }

    private fun get(indexer: UsenetIndexer, url: HttpUrl): List<NewznabItem> {
        try {
            http.newCall(Request.Builder().url(url).header("User-Agent", ua()).build()).execute().use { res ->
                if (!res.isSuccessful) throw UsenetException("${indexer.name} respondeu ${res.code}")
                val body = res.body ?: return emptyList()
                return parse(readCapped(body.byteStream(), MAX_RSS_BYTES).inputStream(), indexer.name)
            }
        } catch (e: UsenetException) {
            throw e
        } catch (e: IOException) {
            throw UsenetException("Falha ao buscar em ${indexer.name} (${redact(e.message)})")
        }
    }

    companion object {
        const val MAX_NZB_BYTES = 50L * 1024 * 1024
        /** Padrão neutro, sem nada da máquina. Alguns indexadores bloqueiam o okhttp, então nunca vai o dele. */
        const val DEFAULT_USER_AGENT = "JOTV/1.0"

        /** User agent sem quebra de linha nem caractere de controle, com teto de 200. */
        fun cleanUserAgent(s: String?): String = s.orEmpty().filter { !it.isISOControl() }.trim().take(200)
        private const val MAX_RSS_BYTES = 20L * 1024 * 1024

        private fun base(indexer: UsenetIndexer): HttpUrl.Builder {
            val u = indexer.url.trim().toHttpUrlOrNull() ?: throw UsenetException("Endereço do indexador ${indexer.name} inválido")
            val b = u.newBuilder()
            if (u.pathSegments.lastOrNull { it.isNotEmpty() } != "api") b.addPathSegment("api")
            return b.addQueryParameter("apikey", indexer.apiKey).addQueryParameter("extended", "1").addQueryParameter("limit", "100")
        }

        fun movieUrl(indexer: UsenetIndexer, imdbId: String): HttpUrl =
            base(indexer).addQueryParameter("t", "movie").addQueryParameter("imdbid", imdbId.removePrefix("tt")).build()

        fun episodeUrl(indexer: UsenetIndexer, season: Int, episode: Int, imdbId: String?, tvdbId: String?): HttpUrl {
            val b = base(indexer).addQueryParameter("t", "tvsearch")
            when {
                !tvdbId.isNullOrBlank() -> b.addQueryParameter("tvdbid", tvdbId)
                !imdbId.isNullOrBlank() -> b.addQueryParameter("imdbid", imdbId.removePrefix("tt"))
                else -> throw UsenetException("Busca de episódio sem tvdbid nem imdbid")
            }
            return b.addQueryParameter("season", season.toString()).addQueryParameter("ep", episode.toString()).build()
        }

        /** Tira a apikey de qualquer texto que possa ir para mensagem ou log. */
        fun redact(s: String?): String = s.orEmpty().replace(Regex("(?i)([?&](?:apikey|api_key|r)=)[^&\\s]+"), "$1***")

        private fun readCapped(input: InputStream, max: Long): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw UsenetException("Resposta grande demais")
                }
            }
            return out.toByteArray()
        }

        private fun date(s: String?): Long {
            if (s.isNullOrBlank()) return 0
            return runCatching { SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).parse(s.trim())?.time ?: 0L }.getOrDefault(0L)
        }

        /** Lê o RSS do Newznab. Erro do indexador (por exemplo chave errada) vira [UsenetException]. */
        fun parse(input: InputStream, indexer: String): List<NewznabItem> = try {
            parseXml(input, indexer)
        } catch (e: org.xmlpull.v1.XmlPullParserException) {
            throw UsenetException("Resposta de $indexer com formato inválido", e)
        }

        private fun parseXml(input: InputStream, indexer: String): List<NewznabItem> {
            val p = XmlPullParserFactory.newInstance().newPullParser()
            runCatching { p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
            p.setInput(input, null)
            val out = ArrayList<NewznabItem>()
            var inItem = false
            var title = ""; var link = ""; var enclosure = ""; var size = 0L; var grabs = 0; var pub = ""; var usenetDate = ""
            var text = StringBuilder()
            var closed = false
            while (true) {
                when (p.next()) {
                    // Sem o </rss> a resposta veio cortada.
                    XmlPullParser.END_DOCUMENT -> if (closed) break else throw UsenetException("$indexer mandou uma resposta incompleta")
                    XmlPullParser.START_TAG -> {
                        text = StringBuilder()
                        when (p.name) {
                            "error" -> throw UsenetException("$indexer recusou a busca (${p.getAttributeValue(null, "description") ?: p.getAttributeValue(null, "code")})")
                            "item" -> {
                                inItem = true
                                title = ""; link = ""; enclosure = ""; size = 0; grabs = 0; pub = ""; usenetDate = ""
                            }
                            "enclosure" -> if (inItem) {
                                enclosure = p.getAttributeValue(null, "url").orEmpty()
                                if (size == 0L) size = p.getAttributeValue(null, "length")?.toLongOrNull() ?: 0
                            }
                            "newznab:attr", "attr" -> if (inItem) {
                                val v = p.getAttributeValue(null, "value")
                                when (p.getAttributeValue(null, "name")) {
                                    "size" -> v?.toLongOrNull()?.let { size = it }
                                    "grabs" -> grabs = v?.toIntOrNull() ?: 0
                                    "usenetdate" -> usenetDate = v.orEmpty()
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> text.append(p.text)
                    XmlPullParser.END_TAG -> if (p.name == "rss") closed = true else if (inItem) when (p.name) {
                        "title" -> title = text.toString().trim()
                        "link" -> link = text.toString().trim()
                        "pubDate" -> pub = text.toString().trim()
                        "item" -> {
                            inItem = false
                            val url = link.ifBlank { enclosure }
                            if (title.isNotBlank() && url.isNotBlank()) {
                                out += NewznabItem(title, url, size, grabs, date(usenetDate).takeIf { it > 0 } ?: date(pub), indexer)
                            }
                        }
                    }
                }
            }
            return out
        }
    }
}
