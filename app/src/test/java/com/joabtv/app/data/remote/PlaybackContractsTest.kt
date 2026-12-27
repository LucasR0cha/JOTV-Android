package com.joabtv.app.data.remote

import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PlaybackContractsTest {
    @Test fun headersDoAddonChegamSemPerderAutenticacao() {
        val hints = JsonParser.parseString("""{"proxyHeaders":{"request":{"Referer":"https://video.example/","Authorization":"Bearer teste","User-Agent":"customizado"}}}""")
        assertEquals("https://video.example/", streamHeaders(hints)["Referer"])
        assertEquals("Bearer teste", streamHeaders(hints)["Authorization"])
        assertEquals("customizado", streamHeaders(hints)["User-Agent"])
        assertTrue(streamHeaders(JsonParser.parseString("""{"proxyHeaders":"inválido"}""")).isEmpty())
    }

    @Test fun respostaDeLegendaNaoDependeDeNomeDeCampoOfuscado() {
        val subs = parseAddonSubtitles("""{"subtitles":[{"url":"/pt.srt","lang":"pob","headers":{"Cookie":"teste"}},{"url":"javascript:alert(1)","lang":"eng"},null,{"lang":"eng"}]}""", "https://addon.example/manifest.json", "Addon")
        assertEquals(1, subs.size)
        assertEquals("https://addon.example/pt.srt", subs.single().url)
        assertEquals("teste", subs.single().headers["Cookie"])
        assertTrue(subs.single().label.contains("Addon"))
        assertTrue(parseAddonSubtitles("<html>Erro</html>", "https://addon.example").isEmpty())
    }

    @Test fun legendasAnexadasAoStreamAceitamCabecalhosProprios() {
        val raw = JsonParser.parseString("""[{"url":"https://subtitle.example/pt.vtt","language":"pt-BR","label":"Português","behaviorHints":{"proxyHeaders":{"request":{"Referer":"https://addon.example/"}}}}]""")
        val sub = parseStreamSubtitles(raw, "https://video.example/movie", "Addon").single()
        assertEquals("pt-br", sub.lang)
        assertEquals("https://addon.example/", sub.headers["Referer"])
    }

    @Test fun recusaInjecaoDeCabecalho() {
        val headers = requestHeaders(JsonParser.parseString("""{"X-Test":"valor\r\nAuthorization: outro","Normal":"ok"}"""))
        assertEquals(mapOf("Normal" to "ok"), headers)
    }

    @Test fun arquivosComprimidosEUnicodeMantemTexto() {
        val text = "1\n00:00:01,000 --> 00:00:03,000\nAção e coração\n"
        val gzip = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(text.toByteArray()) } }.toByteArray()
        assertEquals(text, decodeSubtitle(gzip))
        val zip = ByteArrayOutputStream().apply { ZipOutputStream(this).use { it.putNextEntry(ZipEntry("sub/pt.srt")); it.write(text.toByteArray()); it.closeEntry() } }.toByteArray()
        assertEquals(text, decodeSubtitle(zip))
        assertEquals(text, decodeSubtitle(byteArrayOf(0xff.toByte(), 0xfe.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, decodeSubtitle(text.toByteArray(java.nio.charset.Charset.forName("windows-1252"))))
    }

    @Test fun zipNaoDescompactaEntradaIgnoradaSemLimite() {
        val zip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use {
                it.putNextEntry(ZipEntry("readme.txt"))
                repeat(6) { _ -> it.write(ByteArray(1024 * 1024)) }
                it.closeEntry()
                it.putNextEntry(ZipEntry("pt.srt"))
                it.write("1\n00:00:01,000 --> 00:00:02,000\nTeste".toByteArray())
                it.closeEntry()
            }
        }.toByteArray()
        assertTrue(zip.size < 10_000)
        assertThrows(IllegalArgumentException::class.java) { decodeSubtitle(zip) }
    }

    @Test fun identificaHlsEDashSemExtensaoNoLink() {
        assertEquals("application/x-mpegURL", playbackMimeType("https://video.example/play/1", "application/octet-stream", "\uFEFF#EXTM3U\n"))
        assertEquals("application/x-mpegURL", playbackMimeType("https://video.example/v?key=teste", "application/vnd.apple.mpegurl"))
        assertEquals("application/dash+xml", playbackMimeType("https://video.example/v", "", "<?xml version=\"1.0\"?><MPD type=\"static\">"))
        assertNull(playbackMimeType("https://video.example/a.mp4"))
    }

    @Test fun abrePlaylistRedirecionadaComGetSimples() {
        val client = OkHttpClient.Builder().addInterceptor(playbackRequestInterceptor).addInterceptor { chain ->
            val request = chain.request()
            when {
                request.header("Referer") != null -> response(request, 403)
                request.header("Range") != null -> response(request, 404)
                request.header("Accept-Encoding") != "identity" -> response(request, 404)
                else -> {
                    val redirected = request.newBuilder().url("https://cdn.example/playlist").build()
                    response(redirected, 200, "#EXTM3U\n#EXTINF:4,\nsegmento.ts\n")
                }
            }
        }.build()
        val url = "https://addon.example/origem"
        assertEquals(AdaptivePlayback("https://cdn.example/playlist", "application/x-mpegURL"), sniffAdaptivePlayback(client, url, emptyMap()))
        assertEquals(AdaptivePlayback(url, "application/x-mpegURL"), sniffAdaptivePlayback(client, url, mapOf("Authorization" to "Bearer exemplo")))
        assertNull(sniffAdaptivePlayback(client, url, mapOf("Referer" to STREAM_REFERER)))
        assertNull(sniffAdaptivePlayback(client, url, mapOf("Range" to "bytes=0-1023")))
        assertNull(sniffAdaptivePlayback(client, url, mapOf("accept-encoding" to "gzip")))
    }

    @Test fun tentaNovamenteQuandoORedirecionamentoRetorna404() {
        val source = "http://addon.example/abrir"
        val finalUrl = "https://cdn.example/assistir.m3u8?token=exemplo"
        var requests = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (++requests == 1) {
                val upgrade = response(request, 301).newBuilder().body(null).build()
                response(request.newBuilder().url("https://addon.example/abrir").build(), 404)
                    .newBuilder().priorResponse(upgrade).build()
            } else {
                response(request.newBuilder().url(finalUrl).build(), 200)
            }
        }.build()
        assertTrue(needsAdaptiveProbe(source))
        assertFalse(needsAdaptiveProbe(finalUrl))
        assertEquals(AdaptivePlayback(finalUrl, "application/x-mpegURL"), sniffAdaptivePlayback(client, source, emptyMap()))
        assertEquals(2, requests)

        requests = 0
        val absent = OkHttpClient.Builder().addInterceptor { chain ->
            requests++
            response(chain.request(), 404)
        }.build()
        assertNull(sniffAdaptivePlayback(absent, source, emptyMap()))
        assertEquals(1, requests)
    }

    @Test fun mp4MantemCompatibilidadeSemTrocarRefererDoAddon() {
        val requests = mutableListOf<String?>()
        val client = OkHttpClient.Builder().addInterceptor(playbackRequestInterceptor).addInterceptor { chain ->
            val request = chain.request()
            val referer = request.header("Referer")
            requests.add(referer)
            response(request, if (referer == STREAM_REFERER) 200 else 403)
        }.build()
        val request = Request.Builder().url("https://video.example/arquivo.mp4?teste=1").build()
        client.newCall(request).execute().use { assertEquals(200, it.code) }
        assertEquals(listOf(null, STREAM_REFERER), requests)
        requests.clear()
        val declared = mapOf("referer" to "https://addon.example/", "user-agent" to "Player do addon", "accept-encoding" to "gzip")
        assertEquals(declared, playbackHeaders(declared))
        val explicit = request.newBuilder().header("referer", declared.getValue("referer")).build()
        client.newCall(explicit).execute().use { assertEquals(403, it.code) }
        assertEquals(listOf(declared.getValue("referer")), requests)
    }

    @Test fun senhaDaFonteSoVaiAoServidorDela() {
        val seen = mutableListOf<Pair<String, String?>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            seen += chain.request().url.host to chain.request().header("Authorization")
            assertEquals("https://addon.example/", chain.request().header("Referer"))
            response(chain.request(), 200)
        }.build()
        fun sent(home: String, to: String): String? {
            seen.clear()
            val request = Request.Builder().url(to).header("Authorization", "Bearer teste").header("Referer", "https://addon.example/").build()
            client.authOnlyAt(home).newCall(request).execute().close()
            return seen.single().second
        }
        val home = "https://video.example/lista.m3u8"
        assertEquals("Bearer teste", sent(home, home))
        assertEquals("Bearer teste", sent(home, "https://VIDEO.example/pedaco1.ts"))
        assertEquals("Bearer teste", sent("http://video.example/lista.m3u8", "https://video.example/pedaco1.ts"))
        assertNull(sent(home, "https://cdn.example/pedaco1.ts"))
        assertNull(sent(home, "https://video.example.outro.example/pedaco1.ts"))
        assertNull(sent(home, "http://video.example/pedaco1.ts"))
        assertNull(sent(home, "https://video.example:8443/chave"))
        assertNull(sent("http://video.example:8080/lista.m3u8", "https://video.example/pedaco1.ts"))
    }

    private fun response(request: Request, code: Int, body: String = ""): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("teste")
            .header("Content-Type", "application/octet-stream").body(body.toResponseBody()).build()

    @Test fun trackersUsamFormatoProprioDeEpisodio() {
        for (provider in listOf(TrackerProvider.SIMKL, TrackerProvider.WETRAKR, TrackerProvider.MDBLIST)) {
            val body = trackerScrobbleBody(provider, 1399, true, 2, 4, 35.5)
            assertEquals(1399, body.getJSONObject("show").getJSONObject("ids").getInt("tmdb"))
            if (provider == TrackerProvider.MDBLIST) assertEquals(4, body.getJSONObject("show").getJSONObject("season").getJSONObject("episode").getInt("number"))
            else assertEquals(4, body.getJSONObject("episode").getInt("number"))
            assertEquals(35.5, body.getDouble("progress"), .001)
            assertFalse(body.has("shows"))
        }
    }

    @Test fun listaNaoUsaRotasInventadasNemApagaHistorico() {
        assertEquals("/watchlist/items/add", trackerWatchlistRequest(TrackerProvider.MDBLIST, 12, false, true)?.path)
        assertEquals("plantowatch", trackerWatchlistRequest(TrackerProvider.SIMKL, 12, false, true)?.body?.getJSONArray("movies")?.getJSONObject(0)?.getString("to"))
        assertEquals("/sync/tracking/remove", trackerWatchlistRequest(TrackerProvider.WETRAKR, 12, true, false)?.path)
        assertNull(trackerWatchlistRequest(TrackerProvider.SIMKL, 12, false, false))
        assertFalse(TrackerStatus().connected)
    }
}
