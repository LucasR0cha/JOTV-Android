package com.joabtv.app.data.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Biblioteca do Simkl com status. Antes só o "planejo assistir" vinha para a Minha Lista e o resto da biblioteca nunca aparecia. */
class SimklLibraryTest {
    private val all = JSONObject(
        """{
          "movies":[
            {"status":"completed","movie":{"title":"Duna","year":2021,"ids":{"tmdb":438631}}},
            {"status":"plantowatch","movie":{"title":"Oppenheimer","year":2023,"ids":{"tmdb":872585}}},
            {"status":"dropped","movie":{"title":"Filme Abandonado","year":2010,"ids":{"tmdb":111}}},
            {"status":"completed","movie":{"title":"Sem id do TMDB","year":2000,"ids":{"imdb":"tt0000001"}}}
          ],
          "shows":[
            {"status":"watching","show":{"title":"Severance","year":2022,"ids":{"tmdb":95396}}},
            {"status":"hold","show":{"title":"Série em Pausa","year":2019,"ids":{"tmdb":222}}},
            {"status":"estranho","show":{"title":"Status Desconhecido","year":2024,"ids":{"tmdb":333}}}
          ],
          "anime":[
            {"status":"completed","anime_type":"tv","show":{"title":"Re:Zero","year":2016,"ids":{"tmdb":65942}}},
            {"status":"plantowatch","anime_type":"movie","show":{"title":"Your Name","year":2016,"ids":{"tmdb":372058}}}
          ]
        }""",
    )

    @Test fun `todos os status entram e anime segue o anime_type`() {
        val list = SimklLibrary.parse(all)
        assertEquals(
            listOf(
                Triple("Duna", false, "completed"), Triple("Oppenheimer", false, "plantowatch"), Triple("Filme Abandonado", false, "dropped"),
                Triple("Severance", true, "watching"), Triple("Série em Pausa", true, "hold"),
                Triple("Re:Zero", true, "completed"), Triple("Your Name", false, "plantowatch"),
            ),
            list.map { Triple(it.title, it.series, it.status) },
        )
        assertEquals(SimklEntry(438631, false, "Duna", "2021", "completed"), list[0])
    }

    @Test fun `titulo sem id do TMDB e status desconhecido ficam fora`() {
        val titles = SimklLibrary.parse(all).map { it.title }
        assertTrue("Sem id do TMDB" !in titles)
        assertTrue("Status Desconhecido" !in titles)
    }

    @Test fun `guarda e le de volta e texto quebrado vira lista vazia`() {
        val list = SimklLibrary.parse(all)
        assertEquals(list, SimklLibrary.decode(SimklLibrary.encode(list)))
        assertEquals(emptyList<SimklEntry>(), SimklLibrary.decode(""))
        assertEquals(emptyList<SimklEntry>(), SimklLibrary.decode(null))
        assertEquals(emptyList<SimklEntry>(), SimklLibrary.decode("{não é lista"))
        // Linha com status que o app não conhece não volta.
        assertEquals(1, SimklLibrary.decode("""[{"i":1,"s":false,"t":"A","y":"2020","st":"completed"},{"i":2,"s":false,"t":"B","y":"","st":"outro"},{"i":0,"s":true,"t":"C","y":"","st":"hold"}]""").size)
    }

    @Test fun `nomes e ordem dos status`() {
        assertEquals(listOf("plantowatch", "watching", "completed", "hold", "dropped"), SimklLibrary.STATUSES.map { it.first })
        assertEquals(listOf("Planejo assistir", "Assistindo", "Visto", "Em pausa", "Abandonado"), SimklLibrary.STATUSES.map { it.second })
        // Texto de tela sem travessão, ponto e vírgula nem dois-pontos.
        assertTrue(SimklLibrary.STATUSES.none { Regex("[;:–—]").containsMatchIn(it.second) })
    }
}
