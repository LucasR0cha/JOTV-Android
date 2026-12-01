package com.joabtv.app.ui.movies

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem

/**
 * Botão principal do detalhe (Assistir, Continuar, Próximo episódio, Próxima temporada).
 * Mesma regra no celular e na TV, só o desenho muda.
 */
internal class DetailPrimary(
    val label: String,
    /** Fontes e histórico prontos. Antes disso o clique não faz nada. */
    val ready: Boolean,
    /** Pode tocar agora (pronto, com fonte e não é só outro filme). */
    val enabled: Boolean,
    val play: () -> Unit,
    /** Todas as fontes do filme, na ordem, para o seletor do player. */
    val playerSources: List<MoviePlayerSource>,
    /** Série terminada e a primeira série relacionada, para o "Próximo seriado". */
    val nextSeries: MovieItem?,
    val numberOfSeasons: Int,
)

/**
 * Há progresso salvo para retomar? A posição fica entre 10 s e 95% da duração. Na série a fonte salva não é exigida, desde
 * que o episódio esteja gravado. Progresso que veio de outro aparelho (Nuvio, Stremio, Trakt) chega sem fonte e o card do
 * episódio já mostra Vendo, então o botão tem de dizer Continuar do mesmo jeito.
 */
internal fun canResumePlayback(
    isSeries: Boolean, hasSavedSource: Boolean, season: Int, episode: Int, positionMs: Long, durationMs: Long,
): Boolean = positionMs > 10_000 && (durationMs <= 0 || positionMs < durationMs * 0.95) &&
    (hasSavedSource || (isSeries && season > 0 && episode > 0))

/**
 * A página do filme mostra a lista de fontes? Com "Fontes só no player" ([sourcesInPlayer]) a lista some e a troca
 * fica no painel do player. Ela volta quando as fontes chegaram e o Assistir não tem nenhuma para escolher sozinho
 * (debrid só com cache, todas de outro filme), senão a pessoa ficaria sem como assistir. Tocar a primeira à força
 * pularia a trava do debrid e poderia pôr torrent na conta. [canPlay] é o [DetailPrimary.enabled].
 */
internal fun showDetailSources(sourcesInPlayer: Boolean, ready: Boolean, hasSources: Boolean, canPlay: Boolean): Boolean =
    !sourcesInPlayer || (ready && hasSources && !canPlay)

@Composable
internal fun rememberDetailPrimary(
    item: MovieItem,
    state: MovieDetailViewModel.UiState,
    viewModel: MovieDetailViewModel,
    onPlayEpisode: (Int, Int, Int, Int) -> Unit,
    onPlayDirect: (String, Long, String, List<MoviePlayerSource>, Int, Int, Int, Boolean) -> Unit,
): DetailPrimary {
    val isSeries = item.type == MediaType.SERIES
    val playerSources = state.stremioStreams.map { MoviePlayerSource(it.label, it.url, addon = it.addon, stream = it) }
    val numberOfSeasons = state.series?.numberOfSeasons ?: 1
    val seriesFinished = isSeries && state.resumeDurationMs > 0 && state.resumePositionMs >= state.resumeDurationMs * 0.9
    val hasAnySource = if (isSeries) state.seasons.values.any { it.isNotEmpty() } else playerSources.isNotEmpty()

    // Episódio terminado leva ao PRÓXIMO episódio, ou à próxima temporada no fim dela.
    val histMatch = Regex("T(\\d+):E(\\d+)").find(state.resumeLastEpisode)
    val histSeason = histMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val histEpisode = histMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0

    // Há progresso salvo para retomar? Ver canResumePlayback.
    val hasSavedSource = state.resumeSourceUrl.isNotBlank()
    val canResume = canResumePlayback(isSeries, hasSavedSource, histSeason, histEpisode, state.resumePositionMs, state.resumeDurationMs)
    val episodeFinished = isSeries && histSeason > 0 &&
        state.resumeDurationMs > 0 && state.resumePositionMs >= state.resumeDurationMs * 0.9
    val epsInHistSeason = state.seasons[histSeason]?.size ?: 0
    val nextEpisodeInSeason = if (episodeFinished && epsInHistSeason > 0 && histEpisode in 1 until epsInHistSeason)
        histEpisode + 1 else 0
    val nextSeasonNumber = if (episodeFinished && nextEpisodeInSeason == 0 && histSeason in 1 until numberOfSeasons)
        histSeason + 1 else 0

    // Abre os episódios na temporada que a pessoa está vendo (antes abria sempre na 1ª).
    LaunchedEffect(state.watchingSeason) {
        val w = state.watchingSeason
        if (w > 1 && state.seasons[w] == null) viewModel.loadSeason(item.tmdbId, w)
    }

    val loading = state.sourcesLoading || state.stremioLoading
    val movieIndex = if (isSeries || !state.resumeLoaded) -1
        else viewModel.bestSourceIndex(state, if (canResume) state.resumeSourceUrl else "", early = loading)
    val ready = state.resumeLoaded && (!loading || movieIndex >= 0)
    val enabled = ready && hasAnySource && (isSeries || movieIndex >= 0)

    val label = when {
        !ready -> "Carregando fontes…"
        !hasAnySource -> "Indisponível"
        !isSeries && movieIndex < 0 -> if (state.allWrongTitle) "Só achei outro filme" else "Escolha uma fonte"
        nextEpisodeInSeason > 0 -> "Próximo episódio · T$histSeason:E$nextEpisodeInSeason"
        nextSeasonNumber > 0 -> "Próxima temporada · T$nextSeasonNumber"
        canResume -> {
            val s = state.resumePositionMs / 1000
            val ep = if (state.resumeLastEpisode.isNotBlank()) "${state.resumeLastEpisode} · " else ""
            "Continuar · $ep%d:%02d".format(s / 60, s % 60)
        }
        else -> "Assistir"
    }

    fun play() {
        if (!enabled) return
        viewModel.recordPlayback()
        if (nextEpisodeInSeason > 0) {
            onPlayEpisode(item.tmdbId, histSeason, nextEpisodeInSeason, epsInHistSeason)
            return
        }
        if (nextSeasonNumber > 0) {
            val eps = state.seasons[nextSeasonNumber]
            if (eps == null) { viewModel.loadSeason(item.tmdbId, nextSeasonNumber); return }
            val ep = eps.firstOrNull() ?: return
            onPlayEpisode(item.tmdbId, nextSeasonNumber, ep.episodeNumber, eps.size)
            return
        }
        if (canResume && isSeries) {
            onPlayDirect(
                state.resumeSourceUrl, state.resumePositionMs, state.resumeLastEpisode, emptyList(),
                histSeason, histEpisode, epsInHistSeason, false,
            )
            return
        }
        if (isSeries) {
            // Série sem progresso toca o 1º episódio da temporada escolhida.
            val ep = state.seasons[state.selectedSeason]?.firstOrNull()
            if (ep != null) onPlayEpisode(item.tmdbId, ep.seasonNumber, ep.episodeNumber, state.seasons[ep.seasonNumber]?.size ?: 0)
            return
        }
        val first = playerSources.getOrNull(movieIndex) ?: return
        onPlayDirect(first.url, if (canResume) state.resumePositionMs else 0, "", playerSources, 0, 0, 0, false)
    }

    return DetailPrimary(
        label = label, ready = ready, enabled = enabled, play = ::play,
        playerSources = playerSources,
        nextSeries = if (seriesFinished) state.related.firstOrNull { it.type == MediaType.SERIES } else null,
        numberOfSeasons = numberOfSeasons,
    )
}
