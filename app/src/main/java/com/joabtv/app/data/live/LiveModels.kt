package com.joabtv.app.data.live

/** De onde vêm os canais. */
enum class LiveSourceType { M3U, XTREAM, ADDON, EPG }

/**
 * Fonte de TV ao vivo. Lista M3U usa [url]. Conta Xtream usa [server], [user] e [pass].
 * Guia EPG avulso usa [url] (XMLTV) e não traz canais, só a programação dos canais das outras fontes.
 * [epgUrl] é o guia XMLTV extra (opcional, a lista e o Xtream já trazem o deles).
 */
data class LiveSource(
    val id: String,
    val name: String,
    val type: LiveSourceType,
    val url: String = "",
    val server: String = "",
    val user: String = "",
    val pass: String = "",
    val epgUrl: String = "",
    val enabled: Boolean = true,
    val catalogs: List<LiveAddonCatalog> = emptyList(),
)

/** Um canal. [id] é estável entre atualizações (fonte + id do canal na fonte). */
data class LiveChannel(
    val id: String,
    val sourceId: String,
    val name: String,
    val url: String,
    val logo: String = "",
    val group: String = "",
    val epgId: String = "",
    val number: Int = 0,
    /** Cabeçalhos que a lista pede (User-Agent, Referer). */
    val headers: Map<String, String> = emptyMap(),
    val addonBase: String = "",
    val addonId: String = "",
    val addonType: String = "tv",
    /** Segunda linha do nome que o addon manda (horário e competição de um jogo, por exemplo). Fica no cartão no lugar dos grupos. */
    val subtitle: String = "",
    /** Catálogo do addon de onde o canal veio. A grade de eventos atualiza só o catálogo dela. */
    val catalogId: String = "",
)

/**
 * Programa do guia. Horários em epoch ms. [approx] vale quando o horário é chute (o addon só mandou o título, ou ninguém informou o
 * fim do último programa), e aí a tela não mostra hora nem barra de progresso.
 */
data class LiveProgram(val start: Long, val stop: Long, val title: String, val desc: String = "", val approx: Boolean = false) {
    fun isNow(now: Long) = now in start until stop
    fun progress(now: Long): Float = if (stop <= start) 0f else ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

/** O que a lista M3U trouxe. [epgUrls] vem do cabeçalho (url-tvg). */
data class M3uResult(val channels: List<LiveChannel>, val epgUrls: List<String>)

/** Conta Xtream. [expiresAt] em epoch ms, 0 sem data (conta vitalícia ou não informada). */
data class XtreamAccount(val status: String, val expiresAt: Long, val maxConnections: Int, val formats: List<String>)
