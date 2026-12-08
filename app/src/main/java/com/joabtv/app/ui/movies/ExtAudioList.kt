package com.joabtv.app.ui.movies

import com.joabtv.app.data.remote.StremioStream
import com.joabtv.app.data.remote.langOf
import com.joabtv.app.data.remote.qualityRankOf
import java.util.IdentityHashMap

/** Uma versão da lista do som de outra fonte. [src] é o membro que toca ao escolher e [header] o título da seção. */
internal class ExtAudioRow(val src: MoviePlayerSource, val header: String)

/**
 * A lista pronta. [more] são as versões atrás do Mostrar mais, [blocked] as fontes que não servem como som e
 * [summary] o resumo dos motivos delas ("Usenet do app 12 · torrent sem debrid 5").
 */
internal class ExtAudioList(val rows: List<ExtAudioRow>, val more: Int, val blocked: Int, val summary: String)

/**
 * Monta a lista do som de outra fonte, sem tela. Só entra versão que serve ([block] devolve vazio), e a versão que
 * toca ([playingUrl]) fica de fora com as cópias dela. Grupo misto toca o primeiro membro que serve. Mesma ordem do
 * painel de Fontes (por addon, na ordem da configuração) com o dublado no alto de cada addon, e a fonte do som atual
 * ([ext]) antes dos títulos. [limit] é o tamanho da página.
 */
internal fun extAudioRows(
    sources: List<MoviePlayerSource>,
    playingUrl: String?,
    ext: MoviePlayerSource?,
    limit: Int,
    block: (MoviePlayerSource) -> String,
): ExtAudioList {
    val owner = IdentityHashMap<StremioStream, MoviePlayerSource>()
    val streams = sources.map { s ->
        (s.stream ?: StremioStream(s.label, s.url, s.addon, qualityRank = qualityRankOf(s.label))).also { owner[it] = s }
    }
    val groups = groupReleases(streams)
    val ranks = addonRanks(groups)
    fun isExt(s: MoviePlayerSource) = ext != null && s.url == ext.url && s.addon == ext.addon && s.stream?.headers == ext.stream?.headers
    class Pick(val group: ReleaseGroup, val src: MoviePlayerSource, val dub: Boolean, val section: String, val at: Int)

    val reasons = LinkedHashMap<String, Int>()
    var blocked = 0
    // Só os membros que servem formam a versão. A seção, a ordem e o limite por addon saem deles.
    val served = ArrayList<Pair<ReleaseGroup, List<MoviePlayerSource>>>()
    groups.forEach { g ->
        if (playingUrl != null && g.members.any { it.url == playingUrl }) return@forEach
        val all = g.members.map { owner.getValue(it) }
        val ok = g.members.filter { block(owner.getValue(it)).isEmpty() }
        if (ok.isEmpty()) {
            all.forEach { reasons.merge(extAudioShort(block(it)), 1, Int::plus) }
            blocked += all.size
            return@forEach
        }
        served.add(ReleaseGroup(ok) to ok.map { owner.getValue(it) })
    }
    val picks = ArrayList<Pick>()
    byAddon(served.map { it.first }, ranks).forEachIndexed { at, g ->
        val ok = served.first { it.first === g }.second
        val src = ok.firstOrNull { isExt(it) } ?: ok.first()
        // Mesmo critério do selo Dublado do cartão e do filtro Dublado das Fontes.
        val dub = src.stream?.ptAudio == true || langOf(src.stream?.releaseText?.ifBlank { null } ?: src.label) == "dub"
        picks.add(Pick(g, src, dub, sectionOf(g, ranks), at))
    }
    // O índice de chegada desempata, para a ordem não depender de a ordenação ser estável.
    picks.sortWith(compareBy({ ranks[it.section] ?: Int.MAX_VALUE }, { if (it.dub) 0 else 1 }, { it.at }))

    val now = picks.firstOrNull { isExt(it.src) }
    val rest = picks.filter { it !== now }
    val byGroup = IdentityHashMap<ReleaseGroup, Pick>().also { m -> rest.forEach { m[it.group] = it } }
    val page = pageOf(rest.map { it.group }, (limit - (if (now != null) 1 else 0)).coerceAtLeast(1)).map { byGroup.getValue(it) }

    val names = picks.map { it.section }.distinct().sortedBy { ranks[it] ?: Int.MAX_VALUE }
    val rows = ArrayList<ExtAudioRow>()
    now?.let { rows.add(ExtAudioRow(it.src, "")) }
    if (names.size > 1) names.forEach { name ->
        val mine = page.filter { it.section == name }
        if (mine.isEmpty()) return@forEach
        val total = picks.count { it.section == name }
        val seen = mine.size + (if (now?.section == name) 1 else 0)
        mine.forEachIndexed { i, p ->
            rows.add(ExtAudioRow(p.src, if (i == 0) "${name.ifBlank { "Outras fontes" }} · ${sectionCount(seen, total)}" else ""))
        }
    } else page.forEach { rows.add(ExtAudioRow(it.src, "")) }

    val summary = reasons.entries.sortedByDescending { it.value }.joinToString(" · ") { "${it.key} ${it.value}" }
    return ExtAudioList(rows, rest.size - page.size, blocked, summary)
}

/** O título geral da função fica sempre no alto da lista. Havendo título de addon na mesma linha, ele vem logo abaixo. */
internal fun extRowHeader(index: Int, header: String): String =
    if (index != 0) header else listOf("Som de outra fonte (a imagem continua a atual)", header).filter { it.isNotBlank() }.joinToString("\n")
