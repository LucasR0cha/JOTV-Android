package com.joabtv.app.ui.movies

import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import org.junit.Assert.assertEquals
import org.junit.Test

/** Caso 21 do contrato dos catálogos do BingeCat. A página nova da fileira de addon passa por mergeRowItems. */
class AddonRowMergeTest {
    private fun item(id: Int, type: MediaType) = MovieItem(id, id.toString(), "t$id", "", "", "", "", 0.0, type = type)

    @Test fun `filme e serie de mesmo numero ficam os dois e o repetido some`() {
        val old = listOf(item(603, MediaType.MOVIE))
        val page = listOf(item(603, MediaType.SERIES), item(603, MediaType.MOVIE), item(7, MediaType.MOVIE))
        val out = MoviesHomeViewModel.mergeRowItems(old, page)
        assertEquals(listOf("MOVIE:603", "SERIES:603", "MOVIE:7"), out.map { "${it.type}:${it.tmdbId}" })
    }
}
