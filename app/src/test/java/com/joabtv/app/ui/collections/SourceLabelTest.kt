package com.joabtv.app.ui.collections

import com.joabtv.app.data.collections.CollectionSource
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Título da aba e da fileira de uma fonte de addon na pasta da coleção. Antes aparecia o id cru do catálogo
 * (snoak_netflix_top10_movies), e o Nuvio mostra o nome do manifest com o tipo.
 */
class SourceLabelTest {
    private fun addon(type: String, id: String, genre: String? = null, title: String? = null) =
        CollectionSource(provider = "addon", addonId = "org.x", type = type, catalogId = id, genre = genre, title = title)

    @Test
    fun nomeDoManifestGanhaOTipoNoFim() {
        val s = addon("movie", "snoak_netflix_top10_movies")
        assertEquals("Netflix · Top 10 · Filmes", sourceLabel(s, { "Netflix · Top 10" }, withKind = true))
        val t = addon("series", "snoak_netflix_top10_series")
        assertEquals("Netflix · Top 10 · Séries", sourceLabel(t, { "Netflix · Top 10" }, withKind = true))
    }

    @Test
    fun nomeQueJaDizOTipoFicaComoEsta() {
        assertEquals("Netflix - Filmes", sourceLabel(addon("movie", "a"), { "Netflix - Filmes" }, withKind = true))
        assertEquals("Séries em alta", sourceLabel(addon("series", "b"), { "Séries em alta" }, withKind = true))
        assertEquals("Top Movies", sourceLabel(addon("movie", "c"), { "Top Movies" }, withKind = true))
    }

    @Test
    fun semNomeODoIdViraTextoLegivel() {
        // O id já traz "movies", então o tipo não entra de novo.
        assertEquals("Snoak netflix top10 movies", sourceLabel(addon("movie", "snoak_netflix_top10_movies"), withKind = true))
        assertEquals("Fp netflix kids top10 · Séries", sourceLabel(addon("series", "fp-netflix.kids_top10"), withKind = true))
        assertEquals("Snoak netflix top10 movies", sourceLabel(addon("movie", "snoak_netflix_top10_movies")))
    }

    @Test
    fun nomeEmBrancoCaiParaOId() {
        assertEquals("Top", sourceLabel(addon("other", "top"), { "  " }, withKind = true))
    }

    @Test
    fun nomeIgualAoIdContaComoSemNome() {
        // O cache da Início grava o id como nome quando o manifest não traz um.
        assertEquals("Em alta · Filmes", sourceLabel(addon("movie", "em_alta"), { "em_alta" }, withKind = true))
    }

    @Test
    fun tipoSemPalavraCertaNaoLevaSufixo() {
        assertEquals("Populares", sourceLabel(addon("anime", "pop"), { "Populares" }, withKind = true))
        assertEquals("Canais", sourceLabel(addon("tv", "canais"), { "Canais" }, withKind = true))
        assertEquals("Populares · Filmes", sourceLabel(addon("anime.movie", "pop"), { "Populares" }, withKind = true))
        assertEquals("Populares · Séries", sourceLabel(addon("anime.series", "pop"), { "Populares" }, withKind = true))
    }

    @Test
    fun generoVaiDepoisDoTipo() {
        assertEquals("Populares · Filmes · Ação", sourceLabel(addon("movie", "pop", genre = "Ação"), { "Populares" }, withKind = true))
    }

    @Test
    fun tituloDaFonteVenceTudo() {
        assertEquals("Meu nome", sourceLabel(addon("movie", "pop", title = "Meu nome"), { "Populares" }, withKind = true))
    }

    @Test
    fun editorSegueSemOTipoNoTitulo() {
        // A linha de baixo do editor já diz o tipo, então o título não repete.
        assertEquals("Populares", sourceLabel(addon("movie", "pop"), { "Populares" }))
        assertEquals("Populares · Ação", sourceLabel(addon("movie", "pop", genre = "Ação"), { "Populares" }))
    }

    @Test
    fun fonteDoTmdbEDoTraktNaoMudam() {
        val tmdb = CollectionSource(provider = "tmdb", tmdbSourceType = "COMPANY", title = "Marvel Studios")
        assertEquals("Marvel Studios", sourceLabel(tmdb, withKind = true))
        assertEquals("Lista do Trakt", sourceLabel(CollectionSource(provider = "trakt"), withKind = true))
    }
}
