package com.joabtv.app.data.poster

import com.joabtv.app.data.poster.PosterTemplate.Ctx
import com.joabtv.app.domain.model.MediaType
import com.joabtv.app.domain.model.MovieItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mesmos casos do web e do Roku. Se mudar aqui, mudar lá. */
class PosterTemplateTest {
    private val full = "https://pp.example/poster?tmdb_id={tmdb_id?}&imdb_id={imdb_id?}&stremio_id={id}&type={type}&shape={shape}"
    private val short = "https://pp.example/poster?tmdb_id={tmdb_id}&type={type}"

    @Test fun filme_com_todos_os_ids() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=603&imdb_id=tt0133093&stremio_id=tt0133093&type=movie&shape=poster",
            PosterTemplate.resolve(full, Ctx("603", "tt0133093", "tt0133093", "movie", "poster")),
        )
    }

    @Test fun serie_so_com_id_tmdb_opcional_vazio_e_id_codificado() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=1399&imdb_id=&stremio_id=tmdb%3A1399&type=series&shape=poster",
            PosterTemplate.resolve(full, Ctx("1399", "", "tmdb:1399", "series", "poster")),
        )
    }

    @Test fun tipo_tv_e_anime_viram_series() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=1&imdb_id=&stremio_id=tmdb%3A1&type=series&shape=poster",
            PosterTemplate.resolve(full, Ctx("1", "", "tmdb:1", "tv", "poster")),
        )
        assertEquals(
            "https://pp.example/poster?tmdb_id=&imdb_id=&stremio_id=kitsu%3A7442&type=series&shape=poster",
            PosterTemplate.resolve(full, Ctx("", "", "kitsu:7442", "anime", "poster")),
        )
    }

    @Test fun paisagem_usa_shape_landscape() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=603&imdb_id=tt0133093&stremio_id=tt0133093&type=movie&shape=landscape",
            PosterTemplate.resolve(full, Ctx("603", "tt0133093", "tt0133093", "movie", "landscape")),
        )
    }

    @Test fun quadrado_nao_aplica_o_modelo() {
        assertNull(PosterTemplate.resolve(full, Ctx("603", "tt0133093", "tt0133093", "movie", "square")))
    }

    @Test fun obrigatorio_sem_valor_descarta_a_url() {
        assertNull(PosterTemplate.resolve(full, Ctx("603", "tt0133093", "", "movie", "poster")))
        assertNull(PosterTemplate.resolve(full, Ctx("603", "tt0133093", "tt0133093", null, "poster")))
        assertNull(PosterTemplate.resolve(short, Ctx("", "tt0133093", "tt0133093", "movie", "poster")))
    }

    @Test fun id_com_varios_dois_pontos() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=&imdb_id=tt13491734&stremio_id=had%3Aepisode%3Att13491734%3A6%3A6&type=series&shape=poster",
            PosterTemplate.resolve(full, Ctx("", "tt13491734", "had:episode:tt13491734:6:6", "series", "poster")),
        )
    }

    @Test fun modelo_sem_shape_troca_so_o_retrato() {
        assertEquals(
            "https://pp.example/poster?tmdb_id=603&type=movie",
            PosterTemplate.resolve(short, Ctx("603", null, "tt0133093", "movie", "poster")),
        )
        assertNull(PosterTemplate.resolve(short, Ctx("603", null, "tt0133093", "movie", "landscape")))
        assertFalse(PosterTemplate.hasShape(short))
        assertTrue(PosterTemplate.hasShape(full))
    }

    @Test fun marcador_desconhecido_e_chave_em_maiuscula() {
        val c = Ctx("7", null, "a", "movie", "poster")
        assertNull(PosterTemplate.resolve("https://pp.example/p?x={foo}", c))
        assertEquals("https://pp.example/p?x=&t=movie", PosterTemplate.resolve("https://pp.example/p?x={foo?}&t={type}", c))
        assertEquals("https://pp.example/p?t=7", PosterTemplate.resolve("https://pp.example/p?t={TMDB_ID?}", c))
    }

    @Test fun modelo_vazio_ou_com_esquema_que_nao_e_http() {
        val c = Ctx("1", null, "a", "movie", "poster")
        assertNull(PosterTemplate.resolve("", c))
        assertNull(PosterTemplate.resolve(null, c))
        assertNull(PosterTemplate.resolve("javascript:alert({id})", c))
        assertNull(PosterTemplate.resolve("file:///c:/x/{id}.png", c))
    }

    @Test fun forma_do_addon() {
        assertEquals("landscape", PosterTemplate.shapeOf("landscape"))
        assertEquals("landscape", PosterTemplate.shapeOf(" Wide "))
        assertEquals("square", PosterTemplate.shapeOf("SQUARE"))
        assertEquals("poster", PosterTemplate.shapeOf("poster"))
        assertEquals("poster", PosterTemplate.shapeOf(null))
        assertEquals("poster", PosterTemplate.shapeOf("regular"))
    }

    @Test fun detecta_poster_que_ja_vem_com_selos() {
        assertTrue(PosterTemplate.isCustomUrl("https://postersplus.slokker.cc/poster?tmdb_id=1&type=movie"))
        assertTrue(PosterTemplate.isCustomUrl("HTTPS://PostersPlus.Example/poster?imdb_id=tt1&type=series&shape=poster"))
        assertTrue(PosterTemplate.isCustomUrl("https://meu-servidor.example/poster?stremio_id=tt1&type=series"))
        assertTrue(PosterTemplate.isCustomUrl("https://api.ratingposterdb.com/CHAVE/imdb/poster-default/tt1.jpg?fallback=true"))
        assertFalse(PosterTemplate.isCustomUrl("https://image.tmdb.org/t/p/w500/abc.jpg"))
        assertFalse(PosterTemplate.isCustomUrl("https://images.metahub.space/poster/small/tt0111161/img"))
        assertFalse(PosterTemplate.isCustomUrl("https://theposterdb.com/api/assets/123"))
        assertFalse(PosterTemplate.isCustomUrl("https://exemplo.com/poster"))
        assertFalse(PosterTemplate.isCustomUrl(""))
        assertFalse(PosterTemplate.isCustomUrl(null))
    }

    private val tmdbPoster = "https://image.tmdb.org/t/p/w500/a.jpg"
    private fun item(
        tmdbId: Int = 603, poster: String = tmdbPoster, backdrop: String = "https://image.tmdb.org/t/p/w1280/b.jpg",
        type: MediaType = MediaType.MOVIE, sourceId: String = "", imdbId: String = "",
    ) = MovieItem(
        tmdbId = tmdbId, embedId = tmdbId.toString(), title = "Matrix", overview = "", posterUrl = poster, backdropUrl = backdrop,
        year = "1999", rating = 8.0, type = type, sourceId = sourceId, imdbId = imdbId,
    )

    @Test fun arte_do_modelo_vence_a_do_tmdb_e_guarda_a_propria_para_a_falha() {
        val art = PosterTemplate.artFor(item(), full, "poster")
        assertEquals("https://pp.example/poster?tmdb_id=603&imdb_id=&stremio_id=tmdb%3A603&type=movie&shape=poster", art.url)
        assertTrue(art.plain)
        assertEquals(tmdbPoster, art.fallback)
    }

    @Test fun sem_modelo_a_arte_e_a_propria_e_leva_os_selos_do_app() {
        val art = PosterTemplate.artFor(item(), "", "poster")
        assertEquals(PosterTemplate.Art(tmdbPoster, plain = false), art)
        assertEquals(PosterTemplate.Art(tmdbPoster, plain = false), PosterTemplate.artFor(item(), null, "poster"))
    }

    @Test fun arte_que_o_addon_ja_personalizou_vale_mais_que_o_modelo() {
        val own = "https://postersplus.cc/poster?tmdb_id=603&type=movie&rv=1"
        val art = PosterTemplate.artFor(item(poster = own), full, "poster")
        assertEquals(PosterTemplate.Art(own, plain = true), art)
    }

    @Test fun modelo_que_nao_se_aplica_deixa_a_arte_propria_com_selos() {
        // Modelo curto pede o id do TMDB e o título não tem. Quadrado nunca usa o modelo. Paisagem pede {shape} no modelo.
        assertEquals(PosterTemplate.Art(tmdbPoster, plain = false), PosterTemplate.artFor(item(tmdbId = 0), short, "poster"))
        assertEquals(PosterTemplate.Art(tmdbPoster, plain = false), PosterTemplate.artFor(item(), full, "square"))
        assertEquals(PosterTemplate.Art(tmdbPoster, plain = false), PosterTemplate.artFor(item(), short, "landscape"))
    }

    @Test fun arte_paisagem_sem_poster_cai_no_fundo() {
        val own = "https://image.tmdb.org/t/p/w780/land.jpg"
        val art = PosterTemplate.artFor(item(poster = "", backdrop = own), short, "landscape")
        assertEquals(PosterTemplate.Art(own, plain = false), art)
    }

    @Test fun id_do_addon_e_o_imdb_chegam_no_modelo() {
        val ctx = PosterTemplate.ctxOf(item(tmdbId = 7442, type = MediaType.SERIES, sourceId = "kitsu:7442"), "poster")
        assertEquals(Ctx("7442", null, "kitsu:7442", "series", "poster"), ctx)
        val imdb = PosterTemplate.ctxOf(item(sourceId = "tt0133093"), "landscape")
        assertEquals(Ctx("603", "tt0133093", "tt0133093", "movie", "landscape"), imdb)
        val fromMeta = PosterTemplate.ctxOf(item(sourceId = "tmdb:603", imdbId = "tt0133093"), "poster")
        assertEquals("tt0133093", fromMeta.imdbId)
        assertEquals("tmdb:603", fromMeta.id)
    }

    @Test fun modelo_so_vale_se_for_link_http() {
        assertTrue(PosterTemplate.isValid(""))
        assertTrue(PosterTemplate.isValid("  "))
        assertTrue(PosterTemplate.isValid(PosterTemplate.PRESET_PUBLIC))
        assertTrue(PosterTemplate.isValid(" HTTP://x.example/p?id={id} "))
        assertFalse(PosterTemplate.isValid("postersplus.cc/poster"))
        assertFalse(PosterTemplate.isValid("https://x.example/p com espaco"))
        assertFalse(PosterTemplate.isValid("javascript:alert(1)"))
        // O modelo pronto do servidor público resolve para um link de pôster de verdade.
        assertEquals(
            "https://postersplus.cc/poster?tmdb_id=603&imdb_id=tt0133093&stremio_id=tt0133093&type=movie&shape=poster",
            PosterTemplate.resolve(PosterTemplate.PRESET_PUBLIC, Ctx("603", "tt0133093", "tt0133093", "movie", "poster")),
        )
    }

    @Test fun largura_e_proporcao_por_forma() {
        assertEquals(1f, PosterTemplate.widthFactor("poster"), 0f)
        assertEquals(1.72f, PosterTemplate.widthFactor("landscape"), 0f)
        assertEquals(1.17f, PosterTemplate.widthFactor("square"), 0f)
        assertEquals(16f / 9f, PosterTemplate.aspectOf("landscape"), 0f)
        assertEquals(1f, PosterTemplate.aspectOf("square"), 0f)
        assertEquals(2f / 3f, PosterTemplate.aspectOf("poster"), 0f)
        assertEquals(2f / 3f, PosterTemplate.aspectOf("qualquer"), 0f)
    }

    // ── Gramática do Nuvio (caso 10 do contrato de 28/11) ──

    @Test fun alternativas_com_barra_usam_a_primeira_com_valor() {
        val t = "https://p.example/{imdb_id|tmdb_id}.jpg"
        assertEquals("https://p.example/tt1.jpg", PosterTemplate.resolve(t, Ctx("603", "tt1", "tt1", "movie", "poster")))
        assertEquals("https://p.example/603.jpg", PosterTemplate.resolve(t, Ctx("603", null, "tmdb:603", "movie", "poster")))
        // Sem nenhuma, o modelo todo não se aplica, mesmo com o ponto de interrogação.
        assertNull(PosterTemplate.resolve(t, Ctx(null, null, "kitsu:1", "series", "poster")))
        assertNull(PosterTemplate.resolve("https://p.example/{imdb_id|tmdb_id?}", Ctx(null, null, "kitsu:1", "series", "poster")))
        // Nome desconhecido dentro das alternativas é pulado.
        assertEquals("https://p.example/1", PosterTemplate.resolve("https://p.example/{foo|kitsu_id}", Ctx(null, null, "kitsu:1", "series", "poster")))
    }

    @Test fun typed_id_e_id_type() {
        val t = "https://p.example/{id_type}/{typed_id}"
        assertEquals("https://p.example/imdb/tt1", PosterTemplate.resolve(t, Ctx("5", "tt1", "tt1", "movie", "poster")))
        assertEquals("https://p.example/tmdb/movie-603", PosterTemplate.resolve(t, Ctx("603", null, "tmdb:603", "movie", "poster")))
        assertEquals("https://p.example/tvdb/series-81189", PosterTemplate.resolve(t, Ctx(null, null, "tvdb:81189", "series", "poster")))
        assertEquals("https://p.example/kitsu/7442", PosterTemplate.resolve(t, Ctx(null, null, "kitsu:7442", "series", "poster")))
        assertEquals("https://p.example/unknown/episode", PosterTemplate.resolve(t, Ctx(null, null, "had:episode", "series", "poster")))
    }

    @Test fun ids_de_outros_servicos_saem_do_prefixo() {
        val c = Ctx(null, null, "anilist:21", "series", "poster")
        assertEquals("https://p.example/21", PosterTemplate.resolve("https://p.example/{anilist_id}", c))
        assertNull(PosterTemplate.resolve("https://p.example/{mal_id}", c))
        assertEquals("https://p.example/m5", PosterTemplate.resolve("https://p.example/m{mal_id}", Ctx(null, null, "mal:5", "series", "poster")))
    }

    @Test fun chaves_e_barra_codificadas_valem() {
        assertEquals(
            "https://p.example/603?t=movie",
            PosterTemplate.resolve("https://p.example/%7Bimdb_id%7cTMDB_ID%7D?t=%7btype%7D", Ctx("603", null, "tmdb:603", "movie", "poster")),
        )
        assertTrue(PosterTemplate.hasShape("https://p.example/x?s=%7Bshape%7D"))
    }

    @Test fun marcador_desconhecido_opcional_e_obrigatorio() {
        val c = Ctx("7", null, "tt9", "movie", "poster")
        assertNull(PosterTemplate.resolve("https://p.example/{nada}", c))
        assertEquals("https://p.example/?t=tt9", PosterTemplate.resolve("https://p.example/{nada?}?t={imdb_id}", c))
        assertNull(PosterTemplate.resolve("https://p.example/{tvdb_id}", c))
        assertEquals("https://p.example/", PosterTemplate.resolve("https://p.example/{tvdb_id?}", c))
    }

    @Test fun rpdb_cai_de_imdb_para_tmdb_e_tvdb() {
        val t = "https://api.ratingposterdb.com/CHAVE/imdb/poster-default/{imdb_id}.jpg"
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/imdb/poster-default/tt1.jpg",
            PosterTemplate.resolve(t, Ctx("603", "tt1", "tt1", "movie", "poster")),
        )
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/tmdb/poster-default/movie-603.jpg",
            PosterTemplate.resolve(t, Ctx("603", null, "tmdb:603", "movie", "poster")),
        )
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/tvdb/poster-default/series-81189.jpg",
            PosterTemplate.resolve(t, Ctx(null, null, "tvdb:81189", "series", "poster")),
        )
        assertNull(PosterTemplate.resolve(t, Ctx(null, null, "kitsu:1", "series", "poster")))
        // Modelo com {type}- antes do marcador. O trecho inteiro vira o valor certo (o Nuvio erra este caso).
        val typed = "https://api.ratingposterdb.com/CHAVE/tmdb/poster-default/{type}-{tmdb_id}.jpg"
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/tmdb/poster-default/series-1399.jpg",
            PosterTemplate.resolve(typed, Ctx("1399", null, "tmdb:1399", "series", "poster")),
        )
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/imdb/poster-default/tt1.jpg",
            PosterTemplate.resolve(typed, Ctx(null, "tt1", "tt1", "movie", "poster")),
        )
        assertEquals(
            "https://api.ratingposterdb.com/CHAVE/tvdb/poster-default/series-81189.jpg",
            PosterTemplate.resolve(typed, Ctx(null, null, "tvdb:81189", "series", "poster")),
        )
        // Fora da família RPDB não existe a queda.
        assertNull(PosterTemplate.resolve("https://outro.example/imdb/{imdb_id}.jpg", Ctx("603", null, "tmdb:603", "movie", "poster")))
    }

    // ── Telas e estilo (casos 11 e 12) ──

    @Test fun telas_do_modelo() {
        val semHome = PosterLook(screens = PosterLook.parseScreens("library, search"))
        assertFalse(semHome.templateOn(PosterLook.HOME))
        assertTrue(semHome.templateOn(PosterLook.LIBRARY))
        val todas = PosterLook(screens = PosterLook.parseScreens(""))
        listOf(PosterLook.HOME, PosterLook.LIBRARY, PosterLook.SEARCH, PosterLook.DETAILS, PosterLook.COLLECTIONS).forEach { assertTrue(todas.templateOn(it)) }
        assertFalse(todas.templateOn(PosterLook.CONTINUE))
        assertFalse(PosterLook(screens = setOf(PosterLook.CONTINUE)).templateOn(PosterLook.CONTINUE))
        assertEquals(setOf("home", "details"), PosterLook.parseScreens("HOME,,qualquer, details"))
    }

    private fun features(style: String?, screens: String? = null, pattern: String? = null) = org.json.JSONObject().apply {
        if (style != null) put("poster_card_style_settings_payload", style)
        if (screens != null) put("custom_poster_enabled_screens", screens)
        if (pattern != null) put("custom_poster_url_pattern", pattern)
    }

    @Test fun estilo_do_cartao_muda_so_o_que_diz() {
        assertEquals(PosterLook(), PosterLook.fromFeatures(features(null)))
        assertEquals(PosterLook(hideLabels = true), PosterLook.fromFeatures(features("""{"hideLabelsEnabled":true}""")))
        assertEquals(PosterLook(landscape = true), PosterLook.fromFeatures(features("""{"catalogLandscapeModeEnabled":true}""")))
        assertEquals(PosterLook(radius = 12), PosterLook.fromFeatures(features("""{"cornerRadiusDp":12,"widthDp":300,"heightDp":450}""")))
        assertEquals(28, PosterLook.fromFeatures(features("""{"cornerRadiusDp":90}""")).radius)
        assertEquals(0, PosterLook.fromFeatures(features("""{"cornerRadiusDp":-4}""")).radius)
        assertEquals(PosterLook(), PosterLook.fromFeatures(features("isso nao e json")))
        val look = PosterLook(setOf("home"), hideLabels = true, landscape = false, radius = 8)
        assertEquals(look, PosterLook.decode(look.encode()))
        assertEquals("https://x.example/{tmdb_id}", PosterLook.templateOf(features(null, pattern = "  https://x.example/{tmdb_id} ")))
        assertEquals("", PosterLook.templateOf(features(null)))
    }
}
