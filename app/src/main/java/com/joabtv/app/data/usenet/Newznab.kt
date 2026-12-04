package com.joabtv.app.data.usenet

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.ForwardingSource
import okio.GzipSource
import okio.buffer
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
    /** Anexo (enclosure) e id do item. Só valem até o [NewznabClient.withFallbacks] pôr o que serve de reserva no link. */
    val enclosure: String = "",
    val guid: String = "",
    /** Tempo de resposta do indexador nesta busca. Entre cópias iguais de indexadores de mesma prioridade vale o mais rápido. */
    val ms: Long = 0,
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

    /** O NZB da cópia principal do link. As outras cópias (next) ficam com [copiesOf] e [downloadCopy]. */
    fun downloadNzb(link: String, maxBytes: Long = MAX_NZB_BYTES, indexers: List<UsenetIndexer> = emptyList()): ByteArray =
        downloadCopy(copiesOf(link, indexers)[0], maxBytes)

    /**
     * Baixa o NZB de uma cópia com teto de [maxBytes]. Os endereços vêm do indexador e, se o link não entregar um NZB, vale o
     * anexo (enclosure) e depois o t=get com o id do item (ver [withFallbacks]). Devolve o motivo do primeiro, ou a recusa do
     * indexador quando o t=get explica melhor.
     */
    fun downloadCopy(urls: List<String>, maxBytes: Long = MAX_NZB_BYTES): ByteArray {
        var first: UsenetException? = null
        for ((k, u) in urls.withIndex()) {
            try {
                return fetchNzb(u, maxBytes)
            } catch (e: UsenetException) {
                if (k == urls.lastIndex && e.message.orEmpty().startsWith("O indexador recusou")) throw e
                if (first == null) first = e
            }
        }
        throw first ?: UsenetException("Link do NZB inválido")
    }

    /** Um pedido de NZB, lendo aos poucos em vez de carregar tudo sem limite. Gzip sem cabeçalho é aberto. */
    private fun fetchNzb(url: String, maxBytes: Long): ByteArray {
        val req = Request.Builder().url(url.toHttpUrlOrNull() ?: throw UsenetException("Link do NZB inválido")).header("User-Agent", ua()).build()
        try {
            http.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw UsenetException("Indexador respondeu ${res.code} ao baixar o NZB")
                val body = res.body ?: throw UsenetException("NZB vazio")
                if (body.contentLength() > maxBytes) throw UsenetException("NZB grande demais")
                val source = object : ForwardingSource(body.source()) {
                    private var total = 0L

                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val n = super.read(sink, byteCount)
                        if (n > 0) {
                            total += n
                            if (total > maxBytes) throw UsenetException("NZB grande demais")
                        }
                        return n
                    }
                }.buffer()
                // Alguns indexadores entregam o arquivo gzip sem declarar a codificação de transporte.
                val gzip = source.request(2) && source.buffer[0] == 0x1f.toByte() && source.buffer[1] == 0x8b.toByte()
                val nzb = if (gzip) GzipSource(source).buffer() else source
                return readCapped(nzb.inputStream(), maxBytes).also { checkNzb(it) }
            }
        } catch (e: UsenetException) {
            throw e
        } catch (e: IOException) {
            throw UsenetException("Falha ao baixar o NZB (${redact(e.message)})")
        }
    }

    private fun get(indexer: UsenetIndexer, url: HttpUrl): List<NewznabItem> {
        try {
            val began = System.nanoTime()
            http.newCall(Request.Builder().url(url).header("User-Agent", ua()).build()).execute().use { res ->
                if (!res.isSuccessful) throw UsenetException("${indexer.name} respondeu ${res.code}")
                val body = res.body ?: return emptyList()
                val bytes = readCapped(body.byteStream(), MAX_RSS_BYTES)
                val ms = (System.nanoTime() - began) / 1_000_000
                return parse(bytes.inputStream(), indexer.name).map { withFallbacks(it).copy(ms = ms) }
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

        /** Caminho da API depois do endereço, como o API Path do Sonarr. Sem o campo vale /api, e vazio quer dizer que o endereço já é o da API. */
        fun apiPathOf(indexer: UsenetIndexer): String {
            val p = (indexer.apiPath ?: return "/api").trim().trim('/')
            if (p.isEmpty()) return ""
            if (p.length > 100 || !Regex("[A-Za-z0-9._~-]+(/[A-Za-z0-9._~-]+)*").matches(p) || p.split('/').any { it == "." || it == ".." }) {
                throw UsenetException("Caminho da API do indexador ${indexer.name} inválido")
            }
            return "/$p"
        }

        /** Endereço da API do indexador, com o caminho da API acrescentado quando o endereço ainda não termina nele. */
        private fun apiTarget(indexer: UsenetIndexer): HttpUrl.Builder {
            val u = indexer.url.trim().toHttpUrlOrNull() ?: throw UsenetException("Endereço do indexador ${indexer.name} inválido")
            val b = u.newBuilder()
            val add = apiPathOf(indexer)
            val have = "/" + u.pathSegments.filter { it.isNotEmpty() }.joinToString("/")
            if (add.isNotEmpty() && !have.endsWith(add, ignoreCase = true)) add.trim('/').split('/').forEach { b.addPathSegment(it) }
            return b
        }

        private fun base(indexer: UsenetIndexer): HttpUrl.Builder =
            apiTarget(indexer).addQueryParameter("apikey", indexer.apiKey).addQueryParameter("extended", "1").addQueryParameter("limit", "100")

        /** t=get do Newznab, o pedido padrão de NZB pelo id do item. Mesma base e mesma chave da busca. */
        fun getUrl(indexer: UsenetIndexer, guid: String): HttpUrl =
            apiTarget(indexer).addQueryParameter("apikey", indexer.apiKey).addQueryParameter("t", "get").addQueryParameter("id", guid).build()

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

        /** Id do item para o t=get. O atributo guid do Newznab vale mais que o fim do endereço do <guid>. */
        fun guidOf(attr: String, text: String): String {
            val id = attr.ifEmpty { text.substringAfterLast('/') }
            val ok = id.length in 6..80 && id.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' || it == '-' }
            return if (ok) id else ""
        }

        private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

        /**
         * Põe no link o que serve de reserva quando ele não entrega o NZB, no fragmento (#alt=anexo&guid=id&idx=nome). O fragmento
         * nunca vai ao servidor e não leva chave. A chave do t=get só entra na hora do download, vinda da configuração do indexador.
         */
        fun withFallbacks(item: NewznabItem): NewznabItem {
            val link = item.nzbUrl
            val frag = ArrayList<String>()
            if (!link.contains('#')) {
                val e = item.enclosure
                if (e.isNotEmpty() && e != link && e.length <= 2000 && !e.contains('#')) frag += "alt=" + enc(e)
                if (item.guid.isNotEmpty()) {
                    frag += "guid=" + enc(item.guid)
                    frag += "idx=" + enc(item.indexer)
                }
            }
            return item.copy(nzbUrl = if (frag.isEmpty()) link else link + "#" + frag.joinToString("&"), enclosure = "", guid = "")
        }

        internal class Link(val urls: List<String>, val guid: String, val idx: String, val next: List<String>)

        /** Cópias do mesmo lançamento (uma por indexador) que um link carrega, contando a primeira. */
        const val MAX_COPIES = 5

        /**
         * O link e, no fragmento, o que ele carrega. alt, guid e idx são as reservas da própria cópia (ver [withFallbacks]).
         * next é o link inteiro da mesma versão em outro indexador, na ordem de preferência, montado por quem junta os resultados.
         */
        private fun splitLink(link: String): Link {
            val at = link.indexOf('#')
            if (at < 0) return Link(listOf(link), "", "", emptyList())
            val urls = arrayListOf(link.substring(0, at))
            val next = ArrayList<String>()
            var guid = ""
            var idx = ""
            for (kv in link.substring(at + 1).split('&')) {
                val eq = kv.indexOf('=')
                if (eq < 0) continue
                val v = runCatching { java.net.URLDecoder.decode(kv.substring(eq + 1), "UTF-8") }.getOrNull() ?: continue
                when (kv.substring(0, eq)) {
                    "alt" -> if (urls.size < 3) urls.add(v)
                    "guid" -> guid = v.take(80)
                    "idx" -> idx = v.take(60)
                    "next" -> if (next.size < MAX_COPIES - 1) next.add(v)
                }
            }
            return Link(urls, guid, idx, next)
        }

        /** Endereços de uma cópia, na ordem de tentativa. O t=get entra quando o indexador dela está na configuração. */
        private fun copyUrls(parts: Link, indexers: List<UsenetIndexer>): List<String> {
            val urls = parts.urls.toMutableList()
            val ix = if (parts.guid.isNotEmpty() && parts.idx.isNotEmpty()) indexers.firstOrNull { it.enabled && it.name == parts.idx } else null
            if (ix != null) runCatching { getUrl(ix, parts.guid).toString() }.getOrNull()?.let(urls::add)
            return urls
        }

        /** As cópias do lançamento que o link carrega, a preferida primeiro. Cada uma é a lista de endereços dela. */
        fun copiesOf(link: String, indexers: List<UsenetIndexer>): List<List<String>> {
            val first = splitLink(link.trim())
            // O next de dentro de um next não conta, para o link não virar uma árvore.
            return listOf(copyUrls(first, indexers)) + first.next.filter { Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(it) }
                .map { copyUrls(splitLink(it), indexers) }
        }

        /** Percent-encoding de um link de cópia para o fragmento (next=). */
        fun encodeCopy(link: String): String = enc(link)

        private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

        private fun attrOf(attrs: String, key: String): String? =
            Regex("""\b$key\s*=\s*("([^"]*)"|'([^']*)')""").find(attrs)?.let { it.groups[2]?.value ?: it.groups[3]?.value }?.let(::unescape)

        /** O indexador responde 200 também com erro ou com página da web. Diz o que veio em vez de "NZB incompleto". */
        fun checkNzb(body: ByteArray) {
            val head = String(body, 0, minOf(body.size, 4096), Charsets.UTF_8)
            if (Regex("<nzb[\\s>]", RegexOption.IGNORE_CASE).containsMatchIn(head)) return
            Regex("<error\\b([^>]*)>", RegexOption.IGNORE_CASE).find(head)?.let { m ->
                val why = attrOf(m.groupValues[1], "description") ?: attrOf(m.groupValues[1], "code").orEmpty()
                throw UsenetException("O indexador recusou o NZB" + if (why.isNotBlank()) " (${redact(why).take(160)})" else "")
            }
            if (Regex("<(?:!doctype\\s+html|html)\\b", RegexOption.IGNORE_CASE).containsMatchIn(head)) {
                throw UsenetException("O link do NZB abriu uma página da web em vez do arquivo (login, limite ou bloqueio do indexador)")
            }
            throw UsenetException("A resposta do indexador não é um NZB")
        }

        private fun readCapped(input: InputStream, max: Long): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            input.use {
                while (true) {
                    val n = it.read(buf)
                    if (n < 0) break
                    if (out.size() + n.toLong() > max) throw UsenetException("Resposta grande demais")
                    out.write(buf, 0, n)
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
            var guidText = ""; var guidAttr = ""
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
                                guidText = ""; guidAttr = ""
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
                                    "guid" -> guidAttr = v.orEmpty().trim()
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> text.append(p.text)
                    XmlPullParser.END_TAG -> if (p.name == "rss") closed = true else if (inItem) when (p.name) {
                        "title" -> title = text.toString().trim()
                        "link" -> link = text.toString().trim()
                        "pubDate" -> pub = text.toString().trim()
                        "guid" -> guidText = text.toString().trim()
                        "item" -> {
                            inItem = false
                            val url = link.ifBlank { enclosure }
                            if (title.isNotBlank() && url.isNotBlank()) {
                                out += NewznabItem(title, url, size, grabs, date(usenetDate).takeIf { it > 0 } ?: date(pub), indexer, enclosure, guidOf(guidAttr, guidText))
                            }
                        }
                    }
                }
            }
            return out
        }
    }
}
