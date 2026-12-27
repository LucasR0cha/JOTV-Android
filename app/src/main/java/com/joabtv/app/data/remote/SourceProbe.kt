package com.joabtv.app.data.remote

import com.joabtv.app.data.torrent.TorrentMagnet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max

/** Referer legado de alguns arquivos diretos. O player só tenta após uma recusa do servidor. */
const val STREAM_REFERER = "https://viewplayer.online/"
const val STREAM_UA = "Mozilla/5.0 (Linux; Android 14; Pixel 9) AppleWebKit/537.36 " +
    "(KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36"

/**
 * Resultado do teste rápido de uma fonte. [ok] falso quando o servidor não respondeu, [ms] é o
 * tempo até os primeiros 64 KB, [sec] a duração do arquivo (0 = não deu pra saber) e [height]
 * a altura real do vídeo (0 = não deu pra saber).
 */
data class ProbeResult(val ok: Boolean, val ms: Long, val sec: Double, val height: Int)

/** Resultado neutro de uma fonte que não se testa. Viva, sem duração, sem resolução e sem passar por rápida. */
internal val PROBE_SKIPPED = ProbeResult(true, 99_999L, 0.0, 0)

/**
 * Link que o próprio addon manda resolver no debrid dele não é aberto para teste, porque abrir esse endereço faz o
 * addon adicionar o torrent na conta (ver [com.joabtv.app.data.debrid.DebridLinks]). null quando pode testar.
 */
internal fun probeSkipped(url: String): ProbeResult? =
    // NNTP também fica de fora, testar baixaria o NZB e gastaria a cota do indexador.
    if (com.joabtv.app.data.debrid.DebridLinks.urlLooksDebrid(url) || com.joabtv.app.data.usenet.UsenetSources.isNntp(url)) PROBE_SKIPPED else null

// ── Leitura do cabeçalho MP4 ──────────────────────────────────────────────────

private fun u32(b: ByteArray, o: Int): Long =
    ((b[o].toLong() and 0xff) shl 24) or ((b[o + 1].toLong() and 0xff) shl 16) or
        ((b[o + 2].toLong() and 0xff) shl 8) or (b[o + 3].toLong() and 0xff)

private fun isBox(b: ByteArray, i: Int, name: String) =
    b[i] == name[0].code.toByte() && b[i + 1] == name[1].code.toByte() &&
        b[i + 2] == name[2].code.toByte() && b[i + 3] == name[3].code.toByte()

/** Duração em segundos achada na caixa mvhd, ou 0. */
fun mvhdSeconds(b: ByteArray): Double {
    var i = 4
    while (i + 24 <= b.size) {
        if (isBox(b, i, "mvhd")) {
            val v1 = b[i + 4].toInt() == 1
            if (v1 && i + 36 > b.size) return 0.0
            val scale = if (v1) u32(b, i + 24) else u32(b, i + 16)
            val dur = if (v1) u32(b, i + 28) * 4294967296L + u32(b, i + 32) else u32(b, i + 20)
            if (scale > 0 && dur > 0) return dur.toDouble() / scale
        }
        i++
    }
    return 0.0
}

/** Altura do vídeo lida nas caixas tkhd (a maior delas), ou 0. Fica no começo do moov. */
fun tkhdHeight(b: ByteArray): Int {
    var best = 0
    var i = 4
    while (i + 4 <= b.size) {
        if (isBox(b, i, "tkhd")) {
            val start = i - 4
            val size = u32(b, start).toInt()
            val end = start + size
            if (size in 84..120 && end <= b.size) {
                // Parte inteira do 16.16 da altura, nos 4 últimos bytes da caixa.
                val h = ((b[end - 4].toInt() and 0xff) shl 8) or (b[end - 3].toInt() and 0xff)
                if (h in (best + 1) until 5000) best = h
            }
        }
        i++
    }
    return best
}

/** Soma do EXTINF de uma lista HLS fechada (com ENDLIST). Lista ao vivo ou aberta dá 0. */
fun hlsSeconds(body: String): Double {
    if (!body.startsWith("#EXTM3U") || "#EXT-X-ENDLIST" !in body) return 0.0
    return Regex("#EXTINF:([\\d.]+)").findAll(body).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }
}

/** Primeira variante de uma lista mestre HLS, ou null se não for mestre. */
fun hlsVariant(body: String): String? {
    val lines = body.lines()
    val i = lines.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
    return lines.getOrNull(i + 1)?.trim()?.takeIf { i >= 0 && it.isNotBlank() }
}

// ── Regras de escolha (iguais às do webOS) ────────────────────────────────────

/**
 * Duração do arquivo destoa da duração do filme no TMDB. Addon que busca pelo título em
 * português devolve filme de mesmo nome (Ponto Sem Retorno trazia Rubikon), e a resposta não
 * tem ano nem id. Tolerância de 7 min ou 6%, o que for maior.
 */
fun durationMismatch(runtimeMin: Int, sec: Double): Boolean {
    if (runtimeMin <= 0 || sec.isNaN() || sec < 600) return false
    return abs(sec / 60 - runtimeMin) > max(7.0, runtimeMin * 0.06)
}

/**
 * Vídeo de segundos que o debrid ou o addon manda no lugar do título (ainda baixando, sem acesso, arquivo removido). Ele não
 * grava ponto, não conta como visto e não chega aos serviços. [savedMs] é o ponto em que a pessoa estava no título, e
 * [runtimeMin] a duração do filme no TMDB (0 sem saber e em série).
 */
fun isNotice(durationMs: Long, savedMs: Long, runtimeMin: Int): Boolean {
    val short = if (runtimeMin > 0) runtimeMin * 15_000L else 90_000L
    return durationMs in 1L until 600_000L && (savedMs >= durationMs || durationMs < short)
}

private val LEG = Regex("legendad|\\bleg\\b|\\blegendas?\\b|\\bsub(s|bed)?\\b|\\bsubtitles?\\b", RegexOption.IGNORE_CASE)

/** Idioma da fonte pelo rótulo. "dub", "leg" ou "" quando não dá pra saber. */
fun langOf(label: String): String = when {
    ptAudio(label) -> "dub"
    LEG.containsMatchIn(label) -> "leg"
    else -> ""
}

// ── Texto do addon lido para os selos do pôster (iguais ao webOS) ─────────────────────────────

// Seeds e tamanho saem antes da leitura, senão "👤 1080" virava resolução. Repetições com teto
// porque o texto vem do addon.
private val COUNTS = Regex(
    "(?:👤|👥|🌱|⬆️?|↑)\\s{0,3}\\d[\\d.,]{0,12}|\\bseed(?:er)?s?:?\\s{0,3}\\d[\\d.,]{0,12}" +
        "|\\b\\d[\\d.,]{0,12}\\s{0,3}seed(?:er)?s?\\b|\\b\\d{1,6}(?:[.,]\\d{1,3})?\\s?(?:TB|TiB|GB|GiB|MB|MiB)\\b",
    RegexOption.IGNORE_CASE,
)
private val RANKS = listOf(
    Regex("\\b(2160[pi]?|4k|uhd)\\b", RegexOption.IGNORE_CASE) to 2160,
    Regex("\\b(1440[pi]?|2k|qhd)\\b", RegexOption.IGNORE_CASE) to 1440,
    Regex("\\b(1080[pi]?|fhd)\\b", RegexOption.IGNORE_CASE) to 1080,
    Regex("\\b720[pi]?\\b", RegexOption.IGNORE_CASE) to 720,
    Regex("\\b(576[pi]?|480[pi]?|360p|sd)\\b", RegexOption.IGNORE_CASE) to 480,
    Regex("\\bhd\\b", RegexOption.IGNORE_CASE) to 720,
)

/** Resolução citada no texto. Só palavra inteira, então 4KHDHub, HDR e HDTV não contam. */
fun qualityRankOf(text: String): Int {
    val t = COUNTS.replace(text, " ")
    return RANKS.firstOrNull { it.first.containsMatchIn(t) }?.second ?: 0
}

private val DOLBY_VISION = Regex("\\b(dv|dovi|dolby[ .-]?vision)\\b", RegexOption.IGNORE_CASE)
// HDRip é só a origem do arquivo, então HDR precisa ser palavra inteira (ou HDR10, HDR10+).
private val HDR = Regex("\\b(hdr|hlg)\\b|\\bhdr10", RegexOption.IGNORE_CASE)
private val ATMOS = Regex("\\batmos\\b", RegexOption.IGNORE_CASE)
// IGNORE_CASE do Java só junta maiúscula e minúscula no ASCII, então o acento vai nas duas formas.
private val DUBBED = Regex("dublad|dublagem|\\bnacional\\b|\\bdual(?:[\\s.-]?[aáÁ]udio)?\\b", RegexOption.IGNORE_CASE)
private val SUBBED = Regex("legendad", RegexOption.IGNORE_CASE)
private val SUBS = Regex("legendad|legendas?\\b", RegexOption.IGNORE_CASE)
private val PT_WORD = Regex("(?:^|[^a-z0-9])(?:portugu[eêÊ]s|portuguese|pt(?:[ ._-]?(?:br|pt))?|por|port|br)(?=$|[^a-z0-9])", RegexOption.IGNORE_CASE)
private val SUB_SEGMENT = Regex("\\b(?:(?:portugu[eêÊ]s|portuguese|pt(?:[ ._-]?(?:br|pt))?|por|port|br)[ ._-]+)?(?:legendas?|subtitles?|subs?)\\b[^\\n|·]*", RegexOption.IGNORE_CASE)

fun hasDolbyVision(text: String) = DOLBY_VISION.containsMatchIn(text)
fun hasHdr(text: String) = HDR.containsMatchIn(text)
fun hasAtmos(text: String) = ATMOS.containsMatchIn(text)

/**
 * Áudio em português. Dublado ou dual áudio, ou a bandeira e o nome do idioma quando o texto não
 * fala de legenda. "Legendado PT-BR" não conta.
 */
fun ptAudio(text: String): Boolean {
    if (DUBBED.containsMatchIn(text)) return true
    val audio = SUB_SEGMENT.replace(text, " ")
    if (SUBBED.containsMatchIn(audio) || Regex("\\b(?:leg|subbed)\\b", RegexOption.IGNORE_CASE).containsMatchIn(audio)) return false
    return "🇧🇷" in audio || PT_WORD.containsMatchIn(audio) ||
        (Regex("\\bdub\\b", RegexOption.IGNORE_CASE).containsMatchIn(audio) && !Regex("\\b(?:eng|english|rus|russian|jpn|japanese)\\b", RegexOption.IGNORE_CASE).containsMatchIn(audio))
}

/**
 * Ordena as fontes pela preferência do perfil sem perder a ordem dos addons dentro de cada grupo
 * (igual ao sortSources do webOS). Primeiro o idioma pedido, depois quem respeita o limite de
 * qualidade, depois a maior. [audio] é "any", "dub" ou "leg" e [maxQuality] 0 é sem limite.
 */
fun <T> sortByPrefs(list: List<T>, audio: String, maxQuality: Int, label: (T) -> String, rank: (T) -> Int): List<T> {
    if (audio == "any" && maxQuality <= 0) return list
    // sortedWith é estável, então empate mantém a ordem dos addons.
    return list.sortedWith(
        compareBy(
            { s -> if (audio == "any") 0 else langOf(label(s)).let { if (it == audio) 0 else if (it.isEmpty()) 1 else 2 } },
            { s -> if (maxQuality > 0 && rank(s) > maxQuality) 1 else 0 },
            { s -> if (maxQuality > 0) -rank(s) else 0 },
        ),
    )
}

/** "4K" acima de 2000 linhas, senão a altura com p ("800p"). */
fun heightLabel(h: Int): String = if (h >= 2000) "4K" else "${h}p"

/** Faixa (2160, 1440, 1080, 720 ou 480) pela largura e altura reais. A largura resolve recorte de cinema (1920x800 é 1080p). Mesma conta do rankOf da web. */
fun videoRank(width: Int, height: Int): Int = when {
    width > 0 -> if (width >= 3200) 2160 else if (width >= 2200) 1440 else if (width >= 1700) 1080 else if (width >= 1200) 720 else 480
    height > 0 -> if (height >= 1500) 2160 else if (height >= 1200) 1440 else if (height >= 780) 1080 else if (height >= 530) 720 else 480
    else -> 0
}

/** Uma fonte com o que se sabe dela, na forma que as regras abaixo precisam. */
data class SourceFacts(
    val url: String,
    val addon: String,
    val label: String,
    /** Qualidade lida no nome da fonte (2160, 1080...). 0 = o nome não diz. */
    val labelRank: Int,
    val probe: ProbeResult? = null,
    val wrongTitle: Boolean = false,
    /** Torrent no debrid. 2 = o serviço tem pronto (toca por link direto), 0 = não se sabe ou não tem. */
    val debrid: Int = 0,
    /** Tipo que o addon deu à fonte (StremioStream.kind). "usenet" diz o que a fonte é (nzbUrl ou o texto), não por onde toca. */
    val kind: String = "",
    /** Posição do addon em Gerenciar addons (StremioStream.addonRank). */
    val addonRank: Int = 0,
    /** Os addons de cima já responderam (StremioStream.addonSettled). */
    val addonSettled: Boolean = true,
    /** O app manda um NZB ao debrid para tocar (StremioStream.nzbUrl). */
    val nzb: Boolean = false,
    /** Nome que o addon deu à fonte (StremioStream.name), onde fica a sigla do debrid. Sem ele vale o texto todo. */
    val name: String = label,
) {
    val dead get() = probe?.ok == false
    /** Resolução real quando o teste achou, senão a do nome. */
    val rank get() = probe?.height?.takeIf { it > 0 } ?: labelRank
    val lang get() = langOf(label)
    /** Torrent que vai tocar pelo motor do aparelho (com cache no debrid ele vira link direto). */
    val p2p get() = TorrentMagnet.isMagnet(url) && debrid < 2
    /** Usenet direto no provedor da pessoa, pelo motor NNTP do app (UsenetSources). */
    val nntp get() = url.startsWith(NNTP_PREFIX)
    /** O que a fonte é, para o filtro Usenet. Pode vir só do texto e não muda por onde ela toca. */
    val isUsenet get() = nntp || kind == "usenet" || USENET_TEXT.containsMatchIn(label) || USENET_URL.containsMatchIn(url)
    /**
     * Usenet que passa pelo debrid. É o NZB que o app manda ao TorBox ou a fonte Usenet que o addon marca com a sigla do debrid
     * ([TB⚡] do AIOStreams). Indexador contra debrid bloqueia a conta por isso. Easynews direto não leva sigla de debrid e
     * conta como link pronto. A sigla só vale no nome da fonte. Mesma regra do debridUsenet da web (sources.js).
     */
    val debridUsenet get() = !nntp && (nzb || USENET_URL.containsMatchIn(url) || isUsenet && com.joabtv.app.data.debrid.DebridLinks.tagged(name))
}

private const val NNTP_PREFIX = "nntp://nzb/"

// Fora da classe para compilar uma vez só. O filtro Usenet lê isto de toda fonte.
private val USENET_TEXT = Regex("""\busenet\b|\beasynews\b|\bnzb\b""", RegexOption.IGNORE_CASE)
private val USENET_URL = NZB_LINK

/** Ordena as fontes elegíveis sem consultar a rede ou abrir arquivos no debrid. */
fun bestIndex(
    list: List<SourceFacts>,
    maxQuality: Int = 0,
    audio: String = "any",
    preferUrl: String = "",
    preferredAddon: String = "",
    preferredQuality: Int = 0,
    failedAddons: Set<String> = emptySet(),
    early: Boolean = false,
    /** Motor NNTP ligado (provedor e indexador). A escolha antecipada espera o indexador em vez de pegar a Usenet do debrid. */
    nntpActive: Boolean = false,
    /**
     * Assistir pela ordem dos addons (PlatformPrefs.autoPick "addon"). A ordem vem antes da qualidade, com o preferido na
     * frente entre as que tocam já, e a escolha antecipada espera os addons de cima responderem.
     */
    byAddon: Boolean = false,
    allow: (Int) -> Boolean = { true },
): Int {
    fun qualityScore(s: SourceFacts) = when {
        maxQuality <= 0 -> 0
        s.rank > maxQuality -> 2
        s.rank == 0 -> 1
        else -> 0
    }
    fun audioScore(s: SourceFacts) = when {
        audio == "any" || s.lang == audio -> 0
        s.lang.isBlank() -> 1
        else -> 2
    }
    val hasNntp = list.any { it.nntp }
    // A troca põe o addon da fonte que caiu em failedAddons, e o addon da NNTP é o indexador. Indexador NNTP ali é falha NNTP.
    val afterNntp = list.any { it.nntp && it.addon in failedAddons }
    // NNTP toca direto do provedor, pronta como torrent que o debrid já tem.
    fun speed(s: SourceFacts) = if (s.nntp || s.debrid >= 2 || (s.probe != null && s.probe.ms <= 2500)) 0 else if (s.p2p || s.debridUsenet) 2 else 1
    val byKey = compareBy<SourceFacts>(
        // Falhou NNTP, outra NNTP (outro indexador ou release) vem antes de qualquer outra.
        { if (afterNntp && !it.nntp) 1 else 0 },
        ::qualityScore,
        ::audioScore,
        { if (it.url == preferUrl) 0 else 1 },
        { if (it.addon in failedAddons) 1 else 0 },
        // Pela ordem dos addons, o preferido vence entre as que tocam já. Torrent ainda não pronto fica atrás de todas.
        { if (byAddon && speed(it) == 2) 1 else 0 },
        { if (byAddon) it.addonRank else 0 },
        ::speed,
        // Atalho de propósito (ponytail). Release igual não tem chave confiável (NZB e arquivo do addon têm nome e tamanho
        // diferentes), então com NNTP na lista a Usenet do debrid fica atrás de tudo que é tão rápido quanto ela.
        { if (hasNntp && it.debridUsenet) 1 else 0 },
        { if (preferredAddon.isNotBlank() && it.addon.equals(preferredAddon, true)) 0 else 1 },
        { if (preferredQuality > 0 && it.rank == preferredQuality) 0 else 1 },
        { if (it.p2p && it.rank > 1080) -1 else -it.rank },
        { if (it.p2p) -TorrentMagnet.seeders(it.label) else 0 },
        { it.probe?.ms ?: 99_999L },
    )
    return list.indices.asSequence().filter { i ->
        val s = list[i]
        !s.dead && !s.wrongTitle && allow(i) &&
            // Depois de falha NNTP o NZB não vai ao debrid. Com o motor ativo, a escolha antecipada espera o indexador responder.
            !(s.debridUsenet && (afterNntp || (early && nntpActive))) &&
            (!early || (qualityScore(s) == 0 && audioScore(s) == 0 && (s.nntp || !s.p2p && !s.debridUsenet || s.debrid >= 2) &&
                (!byAddon || s.addonSettled)))
    }.minWithOrNull { i, j -> byKey.compare(list[i], list[j]) } ?: -1
}

// ── Teste das fontes pela rede ────────────────────────────────────────────────

/**
 * Testa fontes sem tocar o vídeo. Baixa só 64 KB com Range e lê ali duração e resolução.
 * Resultado fica em cache por URL (10 min, link de addon expira), e no máximo 4 testes rodam
 * ao mesmo tempo no app inteiro. O detalhe e o player compartilham o mesmo cache.
 */
@Singleton
class SourceProber @Inject constructor() {
    private val client = playbackHttpClient.newBuilder()
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(4)

    private class Done(val at: Long, val r: ProbeResult)
    private val done = ConcurrentHashMap<String, Done>()
    private val running = ConcurrentHashMap<String, Deferred<ProbeResult>>()

    /** Resultado já pronto, sem esperar. null = ainda não testou. */
    private fun cacheKey(url: String, headers: Map<String, String>): String = if (headers.isEmpty()) url else url + "\n" + java.security.MessageDigest.getInstance("SHA-256").digest(headers.entries.sortedBy { it.key.lowercase() }.joinToString("\n") { it.key.lowercase() + "=" + it.value }.toByteArray()).joinToString("") { "%02x".format(it) }
    fun cached(url: String, headers: Map<String, String> = emptyMap()): ProbeResult? =
        done[cacheKey(url, headers)]?.takeIf { System.currentTimeMillis() - it.at < TTL_MS }?.r

    suspend fun probe(url: String, headers: Map<String, String> = emptyMap()): ProbeResult {
        probeSkipped(url)?.let { return it }
        cached(url, headers)?.let { return it }
        val key = cacheKey(url, headers)
        val d = running.computeIfAbsent(key) {
            scope.async {
                val r = gate.withPermit { runCatching { measure(url, headers) }.getOrElse { ProbeResult(false, 0, 0.0, 0) } }
                done[key] = Done(System.currentTimeMillis(), r)
                android.util.Log.d("SourceProber", "${r.ms} ms ok=${r.ok} min=${(r.sec / 60).toInt()} alt=${r.height} ${runCatching { java.net.URI(url).host }.getOrNull()}")
                r
            }
        }
        return d.await().also { running.remove(key, d) }
    }

    private class Range(val bytes: ByteArray, val total: Long, val url: String)

    /** GET com Range opcional, lendo até [cap] bytes. null se o servidor não deu 200 ou 206. */
    private fun rangeGet(url: String, range: String?, timeoutSec: Long, cap: Long, headers: Map<String, String>, home: String = url): Range? {
        val req = Request.Builder().url(url)
            .apply { playbackHeaders(headers).forEach { (key, value) -> header(key, value) } }
            .apply { if (range != null) header("Range", range) }
            .build()
        val call = client.newBuilder().callTimeout(timeoutSec, TimeUnit.SECONDS).build().authOnlyAt(home).newCall(req)
        return call.execute().use { r ->
            if (r.code != 200 && r.code != 206) return null
            val total = Regex("/(\\d+)\\s*$").find(r.header("Content-Range").orEmpty())
                ?.groupValues?.get(1)?.toLongOrNull() ?: if (r.code == 200) r.body?.contentLength() ?: 0L else 0L
            // Servidor que ignora o Range manda o arquivo inteiro. Lê só o pedaço que importa.
            val src = r.body?.source() ?: return null
            src.request(cap)
            val buf = src.buffer
            Range(buf.readByteArray(minOf(buf.size, cap)), total, r.request.url.toString())
        }
    }

    private fun measure(url: String, headers: Map<String, String>): ProbeResult {
        val t0 = System.currentTimeMillis()
        val firstRange = if (isProgressiveMediaUrl(url)) "bytes=0-65535" else null
        val r = runCatching { rangeGet(url, firstRange, 10, 65_536, headers) }.getOrNull()
        val ms = System.currentTimeMillis() - t0
        if (r == null || r.bytes.isEmpty()) return ProbeResult(false, ms, 0.0, 0)
        val text = String(r.bytes, Charsets.ISO_8859_1)
        if (text.startsWith("#EXTM3U")) return ProbeResult(true, ms, hlsDuration(text, r.url, headers, url), 0)
        val sec = mvhdSeconds(r.bytes)
        val h = tkhdHeight(r.bytes)
        if (sec > 0 || r.total <= 65_536) return ProbeResult(true, ms, sec, h)
        // moov no fim do arquivo (MP4 sem faststart). Lê os últimos 3 MB.
        val tail = runCatching {
            rangeGet(url, "bytes=${max(0, r.total - TAIL)}-", 15, TAIL, headers)
        }.getOrNull()
        return ProbeResult(true, ms, tail?.let { mvhdSeconds(it.bytes) } ?: 0.0, tail?.let { tkhdHeight(it.bytes) } ?: 0)
    }

    /** Duração do HLS. Lista mestre desce um nível para a primeira variante. */
    private fun hlsDuration(body: String, base: String, headers: Map<String, String>, home: String, depth: Int = 0): Double {
        val variant = hlsVariant(body) ?: return hlsSeconds(body)
        if (depth > 0) return 0.0
        val next = runCatching { java.net.URI(base).resolve(variant).toString() }.getOrNull() ?: return 0.0
        val b = runCatching { rangeGet(next, null, 10, 2_000_000, headers, home) }.getOrNull() ?: return 0.0
        return hlsDuration(String(b.bytes, Charsets.UTF_8), b.url, headers, home, depth + 1)
    }

    private companion object {
        const val TAIL = 3_145_728L
        const val TTL_MS = 10 * 60_000L
    }
}
