package com.joabtv.app.data.live

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveAddonParserTest {
    @Test fun `detecta Meu Futebol NTC e catalogo misto do Veyra`() {
        val manifest = JSONObject("""{"resources":["catalog",{"name":"stream","types":["movie","series","tv"]}],"catalogs":[{"type":"movie","id":"filmes"},{"type":"tv","id":"canais","extra":[{"name":"skip"},{"name":"genre","options":["Esportes"]}]}]}""")
        val catalogs = LiveAddonParser.catalogs(manifest)
        assertEquals(1, catalogs.size)
        assertEquals("tv", catalogs.single().type)
        assertTrue(catalogs.single().paginated)
        assertFalse(catalogs.single().genreRequired)
        for (id in listOf("meufutebol_channels", "ntctv-live")) {
            assertEquals(id, LiveAddonParser.catalogs(JSONObject("""{"resources":["catalog","stream"],"catalogs":[{"type":"tv","id":"$id"}]}""")).single().id)
        }
    }

    @Test fun `respeita tipo do recurso e filtros obrigatorios`() {
        assertTrue(LiveAddonParser.catalogs(JSONObject("""{"resources":[{"name":"stream","types":["movie"]}],"catalogs":[{"type":"tv","id":"tv"}]}""")).isEmpty())
        assertTrue(LiveAddonParser.catalogs(JSONObject("""{"resources":["stream"],"catalogs":[{"type":"tv","id":"tv","extraRequired":["search"]}]}""")).isEmpty())
        assertTrue(LiveAddonParser.catalogs(JSONObject("""{"resources":["stream"],"catalogs":[{"type":"tv","id":"tv","extraRequired":["genre"]}]}""")).isEmpty())
        val catalog = LiveAddonParser.catalogs(JSONObject("""{"resources":["stream"],"catalogs":[{"type":"channel","id":"tv","extra":[{"name":"genre","isRequired":true,"options":["Brasil","Esportes"]}]}]}""")).single()
        assertTrue(catalog.genreRequired)
        assertEquals(listOf("Brasil", "Esportes"), catalog.genres)
    }

    @Test fun `preserva identificadores e separa canal de URL expirada`() {
        val source = LiveSource("addon", "Veyra", LiveSourceType.ADDON, "https://addon.example/config/manifest.json")
        val catalog = LiveAddonCatalog("tv", "canais", "Canais")
        val channel = LiveAddonParser.channels(JSONObject("""{"metas":[null,{"id":"veyra:5:c:519","name":"SporTV 2","type":"tv","genres":["Esportes"],"logo":"javascript:alert(1)","poster":"https://example.com/logo.png"}]}"""), source, catalog).single()
        assertEquals("addon:veyra:5:c:519", channel.id)
        assertEquals("veyra:5:c:519", channel.addonId)
        assertEquals(source.url, channel.addonBase)
        assertEquals("", channel.url)
        assertEquals("https://example.com/logo.png", channel.logo)
        assertEquals("Esportes", channel.group)
    }

    @Test fun `preserva cabecalhos do Meu Futebol mesmo com notWebReady falso`() {
        val streams = LiveAddonParser.streams(JSONObject("""{"streams":[{"url":"https://cdn.example/live.m3u8","behaviorHints":{"notWebReady":false,"proxyHeaders":{"request":{"User-Agent":"Firefox","Referer":"https://player.example","Origin":"https://player.example"}}}}]}"""))
        assertEquals(mapOf("User-Agent" to "Firefox", "Referer" to "https://player.example", "Origin" to "https://player.example"), streams.single().headers)
    }

    @Test fun `ignora transmissao vazia protocolo invalido e injecao de cabecalho`() {
        assertTrue(LiveAddonParser.streams(JSONObject("""{"streams":[]}""")).isEmpty())
        val streams = LiveAddonParser.streams(JSONObject("""{"streams":[null,{"url":"file:///etc/passwd"},{"url":"https://cdn.example/live","headers":{"Host":"localhost","Origin":"x\r\nInjected: y","X-Token":"safe","Other":true}},{"url":"https://cdn.example/backup"}]}"""))
        assertEquals(2, streams.size)
        assertEquals(mapOf("X-Token" to "safe"), streams.first().headers)
    }

    private val fenixManifest = JSONObject(
        """{"resources":["stream","catalog","meta"],"catalogs":[
            {"type":"tv","id":"tv_eventos","name":"Eventos Ao Vivo (SP)","extra":[{"name":"search","isRequired":false},{"name":"genre","isRequired":false,"options":["Todos","Futebol","NBA","UFC","Uptv"]},{"name":"skip","isRequired":false}]},
            {"type":"tv","id":"tv_fenix","name":"Fenix TV (SP)","extra":[{"name":"genre","isRequired":false,"options":["Todos","Abertos","Esportes"]},{"name":"skip"}]}]}""",
    )

    @Test fun `grade de eventos guarda os generos opcionais do manifest como grupos`() {
        val c = LiveAddonParser.catalogs(fenixManifest)
        assertEquals(listOf("tv_eventos", "tv_fenix"), c.map { it.id })
        assertEquals(listOf("Futebol", "NBA", "UFC", "Uptv"), c[0].tags)
        assertEquals(listOf("Abertos", "Esportes"), c[1].tags)
        // Gênero obrigatório já vira um pedido por gênero, sem tags.
        val req = LiveAddonParser.catalogs(JSONObject("""{"resources":["stream"],"catalogs":[{"type":"tv","id":"g","extra":[{"name":"genre","isRequired":true,"options":["Brasil"]}]}]}""")).single()
        assertTrue(req.tags.isEmpty())
    }

    @Test fun `nome em duas linhas vira titulo e subtitulo e os grupos seguem o manifest`() {
        val source = LiveSource("addon", "Fenix", LiveSourceType.ADDON, "https://fenix.example/estado=SP/manifest.json")
        val catalog = LiveAddonParser.catalogs(fenixManifest).first()
        val chans = LiveAddonParser.channels(
            JSONObject(
                """{"metas":[
                {"id":"tv:event:leeds","name":"⚽ Leeds United x Coventry City\n⏰ 12:00 • Premier League","genres":["Eventos","Esportes","Futebol","Premier League","Uptv","Cinegardem"]},
                {"id":"tv:event:misc","name":"Sem etiqueta da lista","genres":["Outros"]}]}""",
            ),
            source, catalog,
        )
        assertEquals("⚽ Leeds United x Coventry City", chans[0].name)
        assertEquals("⏰ 12:00 • Premier League", chans[0].subtitle)
        assertEquals("Futebol;Uptv", chans[0].group)
        assertEquals("tv_eventos", chans[0].catalogId)
        // Sem nenhuma etiqueta da lista ficam todas.
        assertEquals("Outros", chans[1].group)
        assertEquals("", chans[1].subtitle)
    }

    @Test fun `fontes do evento ganham rotulo pela opcao da ultima linha do title`() {
        val streams = LiveAddonParser.streams(
            JSONObject(
                """{"streams":[
                {"name":"Fenix TV","title":"📺 ⏰ 12h00 Leeds x Coventry\nUptv (Opção 1 - Conexão Direta)","url":"https://hub.example/a.m3u8","behaviorHints":{"proxyHeaders":{"request":{"User-Agent":"VLC/3.0.18"}}}},
                {"name":"Fenix TV","title":"📺 ⏰ 12h00 Leeds x Coventry\nUptv (Opção 2 - Pelo Servidor)","url":"https://hub.example/b.m3u8"},
                {"name":"Fenix TV","title":"📺 ⏰ 12h00 Leeds x Coventry\nUptv (Opção 2 - Pelo Servidor)","url":"https://hub.example/c.m3u8"},
                {"url":"https://hub.example/d.m3u8"}]}""",
            ),
        )
        assertEquals(listOf("Uptv (Opção 1 - Conexão Direta)", "Uptv (Opção 2 - Pelo Servidor)", "Uptv (Opção 2 - Pelo Servidor) 2", "Fonte 4"), streams.map { it.label })
        assertEquals("📺 ⏰ 12h00 Leeds x Coventry", streams[0].sub)
        assertEquals("", streams[3].sub)
        assertEquals(mapOf("User-Agent" to "VLC/3.0.18"), streams[0].headers)
    }

    @Test fun `guia do Fenix le o programa do ar na linha de baixo do cabecalho`() {
        val now = java.util.Calendar.getInstance().apply { set(2026, 10, 28, 10, 45, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        val description = "🟢• NO AR ⏰10:30 - 11:00:\n📆 28/11- Brasil Verde - Apresentado por Evaristo de Miranda, o programa recebe especialistas para debates.\n\n" +
            "━━━ ⏭️ • A SEGUIR (11:00 - 11:30): Energia Agro - Apresentado por Donizete Tokarski, o programa convida empresários.\n\n━━━ • Nicho: Abertos"
        val p = LiveAddonParser.programs(JSONObject().put("description", description), now)
        assertEquals(2, p.size)
        assertEquals("Brasil Verde", p[0].title)
        assertTrue(p[0].desc.startsWith("Apresentado por Evaristo de Miranda"))
        assertTrue(p[0].isNow(now))
        assertEquals("Energia Agro", p[1].title)
        // Jogo com um horário só não vira programa, e subtítulo curto depois do traço fica no título.
        assertTrue(LiveAddonParser.programs(JSONObject().put("description", "⏰• EM BREVE ⏰12:00:\n📆 28/11- Leeds United x Coventry City - 📡 Formato: HLS"), now).isEmpty())
        assertEquals("Jornal Nacional - Edição Extra", LiveAddonParser.programs(JSONObject().put("description", "AGORA (10:00 - 11:00): Jornal Nacional - Edição Extra"), now).single().title)
    }
}
