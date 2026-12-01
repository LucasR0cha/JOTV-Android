package com.joabtv.app.data.format

import com.joabtv.app.data.remote.StremioStream
import com.joabtv.app.data.remote.qualityRankOf
import com.joabtv.app.ui.movies.releaseInfo
import java.util.Locale

/**
 * Monta as variáveis do modelo (ver [StreamTemplateEngine]) a partir do que o app já sabe de uma fonte.
 * A leitura de qualidade, codec, HDR, áudio, idioma e tamanho vem de [releaseInfo], a mesma do cartão.
 * Variável sem dado fica fora do mapa, e o motor trata isso como ausente.
 *
 * Unidades. size e folderSize em bytes, bitrate em bits por segundo, duration em milissegundos,
 * ageHours em horas, runtimes em minutos.
 */
object StreamFormatValues {
    private val PT = "Portuguese (Brazil)"
    private val CHANNELS = Regex("""^\d\.\d$""")
    private val SIZE_TEXT = Regex("""^(\d+(?:[.,]\d+)?)\s*(TB|GB|MB)$""", RegexOption.IGNORE_CASE)
    private val GROUP = Regex("""-([A-Za-z0-9]{2,20})(?:\.[A-Za-z0-9]{2,4})?$""")
    private val REPACK = Regex("""\brepack\b""", RegexOption.IGNORE_CASE)
    private val PROPER = Regex("""\bproper\b""", RegexOption.IGNORE_CASE)
    private val TEN_BIT = Regex("""\b10[ .-]?bit\b""", RegexOption.IGNORE_CASE)
    private val IMAX = Regex("""\bIMAX\b""", RegexOption.IGNORE_CASE)
    // Sigla da loja no nome do lançamento. O valor é o que o modelo do AIOStreams costuma trocar (AMZN, ATVP, DSNP).
    private val NETWORKS = listOf(
        "AMZN" to "AMZN", "ATVP" to "ATVP", "NF" to "Netflix", "DSNP" to "DSNP", "HMAX" to "HBO", "MAX" to "MAX",
        "PMTP" to "Paramount+", "HULU" to "Hulu", "PCOK" to "Peacock", "CR" to "Crunchyroll", "GLBO" to "Globoplay",
    ).map { (tag, name) -> Regex("""(?:^|[ ._\-\[(])$tag(?:[ ._\-\])]|$)""") to name }

    /**
     * [failovers] é quantas fontes extras o cartão junta com esta. [title] é o nome do título aberto
     * (ajuda a limpar o rótulo). [runtime] e [episodeRuntime] são a duração do título, em minutos.
     */
    fun of(
        stream: StremioStream,
        failovers: Int = 0,
        title: String = "",
        runtime: Int? = null,
        episodeRuntime: Int? = null,
        /** Sigla do debrid conectado ("RD"). Com ele o torrent toca pelo debrid e conta como debrid. */
        debrid: String? = null,
    ): Map<String, Any?> {
        val info = releaseInfo(stream, title)
        val text = stream.releaseText.ifBlank { stream.label }
        val m = HashMap<String, Any?>(48)
        fun put(k: String, v: Any?) { if (v != null && !(v is String && v.isBlank()) && !(v is Collection<*> && v.isEmpty())) m[k] = v }

        val viaDebrid = stream.kind.lowercase(Locale.ROOT) in setOf("p2p", "torrent") && !debrid.isNullOrBlank()
        val type = when (stream.kind.lowercase(Locale.ROOT)) {
            "debrid" -> "debrid"
            "usenet", "nntp" -> "usenet"
            "p2p", "torrent" -> if (viaDebrid) "debrid" else "p2p"
            else -> "http"
        }
        put("stream.type", type)
        val rank = stream.qualityRank.takeIf { it > 0 } ?: qualityRankOf(text)
        put("stream.resolution", if (rank > 0) "${rank}p" else null)

        // server vem como "WEB-DL · HEVC", cada pedaço é a origem ou o codec.
        val parts = info.server.split(" · ").map { it.trim() }
        val codecs = setOf("HEVC", "H.264", "AV1")
        val codec = parts.firstOrNull { it in codecs }
        put("stream.quality", parts.firstOrNull { it !in codecs && it.isNotBlank() && it.length <= 12 && !it.contains(' ') })
        put("stream.encode", codec?.let { if (it == "H.264") "AVC" else it })

        val tags = info.tags
        put("stream.visualTags", buildList {
            if ("Dolby Vision" in tags) add("DV")
            tags.firstOrNull { it.startsWith("HDR") }?.let(::add)
            if (IMAX.containsMatchIn(text)) add("IMAX")
            if (TEN_BIT.containsMatchIn(text)) add("10bit")
        })
        val release = info.fileName.ifBlank { text }
        put("stream.network", NETWORKS.firstOrNull { it.first.containsMatchIn(release) }?.second)
        put("stream.audioTags", buildList {
            if ("Atmos" in tags) add("Atmos")
            if ("TrueHD" in tags) add("TrueHD")
            if ("DD+" in tags) add("DDP")
            if ("DTS" in tags) add("DTS")
        })
        put("stream.audioChannels", tags.filter { CHANNELS.matches(it) })
        val dubbed = stream.ptAudio || info.language == "Dublado"
        if (dubbed) put("stream.languages", listOf(PT))
        if (info.language == "Legendado") put("stream.subtitles", listOf(PT))

        val bytes = if (stream.fileSize > 0) stream.fileSize.toDouble() else sizeFromText(info.size)
        put("stream.size", bytes)
        put("stream.seeders", info.seeds.takeIf { it > 0 })
        put("stream.filename", info.fileName)
        put("stream.releaseGroup", info.fileName.takeIf { it.isNotBlank() }?.let { GROUP.find(it)?.groupValues?.get(1) })
        m["stream.repack"] = REPACK.containsMatchIn(text)
        m["stream.proper"] = PROPER.containsMatchIn(text)
        m["stream.failovers"] = failovers
        // No AIOStreams o modelo quer o addon de dentro ("Comet"), não o agregador.
        put("addon.name", stream.origin.ifBlank { stream.addon })
        put("service.shortName", stream.service.ifBlank { if (viaDebrid) debrid.orEmpty() else "" })
        // Torrent sem debrid nunca está "pronto", então o modelo pode mostrar as sementes.
        (stream.cached ?: if (type == "p2p") false else null)?.let { m["service.cached"] = it }
        put("metadata.runtime", runtime)
        put("metadata.episodeRuntime", episodeRuntime)
        return m
    }

    private fun sizeFromText(s: String): Double? {
        val g = SIZE_TEXT.find(s.trim()) ?: return null
        val n = g.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = when (g.groupValues[2].uppercase(Locale.ROOT)) { "TB" -> 4; "GB" -> 3; else -> 2 }
        return n * Math.pow(1024.0, unit.toDouble())
    }

    /** Fonte de exemplo da tela do formatador. Traz também o que o app ainda não lê (bitrate, rede). */
    fun sample(): Map<String, Any?> {
        val s = StremioStream(
            label = "Library",
            url = "https://exemplo.invalido/video",
            addon = "Library",
            qualityRank = 2160,
            hdr = true,
            dolbyVision = true,
            atmos = true,
            ptAudio = true,
            releaseText = "Dexter Resurrection S02E05 2160p ATV WEB-DL DDP5 1 Atmos DV HDR H 265 DUAL-BiOMA.mkv",
            fileName = "Dexter Resurrection S02E05 2160p ATV WEB-DL DDP5 1 Atmos DV HDR H 265 DUAL-BiOMA.mkv",
            fileSize = 11_166_914_970L,
            kind = "debrid",
            cached = true,
            service = "TB",
        )
        return of(s, failovers = 3) + mapOf(
            "stream.bitrate" to 25_800_000L,
            "stream.network" to "Apple TV+",
            "stream.audioChannels" to listOf("5.1"),
            "stream.audioTags" to listOf("DDP", "Atmos"),
            "stream.encode" to "HEVC",
            "stream.quality" to "WEB-DL",
        )
    }
}
