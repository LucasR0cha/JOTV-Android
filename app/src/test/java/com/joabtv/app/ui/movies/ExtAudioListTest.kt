package com.joabtv.app.ui.movies

import com.joabtv.app.data.remote.StremioStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtAudioListTest {

    private fun src(label: String, url: String, addon: String, file: String = "", size: Long = 0) =
        MoviePlayerSource(label, url, addon, StremioStream(label, url, addon, fileName = file, fileSize = size))

    private val block = { s: MoviePlayerSource -> extAudioBlock(s.url, debrid = null) }
    private fun rows(sources: List<MoviePlayerSource>, playing: String? = null, ext: MoviePlayerSource? = null, limit: Int = 30,
                     block: (MoviePlayerSource) -> String = this.block) =
        extAudioRows(sources, playing, ext, limit, block)

    @Test
    fun `usenet do app, nzb sem torbox e torrent sem debrid saem e entram na contagem`() {
        val l = rows(listOf(
            src("A", "https://a/1.mkv", "X"),
            src("U1", "nntp://nzb/aaa", "Usenet"), src("U2", "nntp://nzb/bbb", "Usenet"),
            src("M", "magnet:?xt=urn:btih:1", "T"),
            src("Z", "https://x/a.nzb", "N"),
        ), block = { s: MoviePlayerSource -> extAudioBlock(s.url, usenet = s.url.endsWith(".nzb"), debrid = null) })
        assertEquals(listOf("A"), l.rows.map { it.src.label })
        assertEquals(4, l.blocked)
        assertEquals("Usenet do app 2 · torrent sem debrid 1 · NZB sem TorBox 1", l.summary)
        assertEquals("Usenet pelo motor do app só toca como vídeo principal", extAudioBlock("nntp://nzb/aaa"))
    }

    @Test
    fun `copias do arquivo que toca nao entram`() {
        val l = rows(listOf(
            src("Toca", "https://a/1.mkv", "X", "f.mkv", 100),
            src("Copia", "https://b/1.mkv", "Y", "f.mkv", 100),
            src("Outro", "https://c/2.mkv", "Y", "g.mkv", 200),
        ), playing = "https://a/1.mkv")
        assertEquals(listOf("Outro"), l.rows.map { it.src.label })
    }

    @Test
    fun `tres addons dao tres titulos na ordem da configuracao com dublado no alto`() {
        val l = rows(listOf(
            src("A1 legendado", "https://a/1", "A"), src("A2 dublado", "https://a/2", "A"),
            src("B1", "https://b/1", "B"),
            src("C1 legendado", "https://c/1", "C"), src("C2 dublado", "https://c/2", "C"),
        ))
        assertEquals(listOf("A2 dublado", "A1 legendado", "B1", "C2 dublado", "C1 legendado"), l.rows.map { it.src.label })
        assertEquals(listOf("A · 2 versões", "", "B · 1 versão", "C · 2 versões", ""), l.rows.map { it.header })
    }

    @Test
    fun `ordem estavel com 40 fontes de mesma chave`() {
        val all = (1..40).map { src(if (it % 2 == 1) "v$it dublado" else "v$it", "https://a/$it", "A") }
        val l = rows(all, limit = 100)
        assertEquals(all.filter { "dublado" in it.label } + all.filter { "dublado" !in it.label }, l.rows.map { it.src })
    }

    @Test
    fun `pagina de 30 e mostrar mais com o resto`() {
        val all = (1..40).map { src("v$it", "https://a/$it", "A") }
        val l = rows(all)
        assertEquals(30, l.rows.size)
        assertEquals(10, l.more)
        val l2 = rows(all, limit = 60)
        assertEquals(40, l2.rows.size)
        assertEquals(0, l2.more)
    }

    @Test
    fun `a fonte do som atual fica no alto alem da primeira pagina`() {
        val all = (1..40).map { src("v$it", "https://a/$it", "A") }
        val l = rows(all, ext = all[38])
        assertEquals("v39", l.rows.first().src.label)
        assertEquals(30, l.rows.size)
        assertEquals(1, l.rows.count { it.src.label == "v39" })
        assertEquals(10, l.more)
    }

    @Test
    fun `grupo misto toca o primeiro membro que serve`() {
        val l = rows(listOf(
            src("torrent", "magnet:?xt=urn:btih:1", "T", "f.mkv", 100),
            src("direto", "https://b/1.mkv", "H", "f.mkv", 100),
            src("direto2", "https://c/1.mkv", "I", "f.mkv", 100),
        ))
        assertEquals(1, l.rows.size)
        assertEquals("direto", l.rows[0].src.label)
        assertEquals(0, l.blocked)
        assertTrue(l.summary.isEmpty())
    }

    @Test
    fun `secao sai do membro que serve e nao de um que nao serve`() {
        // T vem primeiro na configuracao, mas so tem magnet (sem debrid). O cartao toca o addon H.
        val l = rows(listOf(
            src("torrent", "magnet:?xt=urn:btih:1", "T", "f.mkv", 100),
            src("direto", "https://b/1.mkv", "H", "f.mkv", 100),
            src("h2", "https://b/2.mkv", "H", "g.mkv", 200),
            src("i1", "https://c/1.mkv", "I", "k.mkv", 300),
        ))
        assertEquals(listOf("direto", "h2", "i1"), l.rows.map { it.src.label })
        assertEquals(listOf("H · 2 versões", "", "I · 1 versão"), l.rows.map { it.header })
    }

    @Test
    fun `dublado vem da descricao e do ptAudio igual ao selo do cartao`() {
        fun s(label: String, url: String, rel: String = "", pt: Boolean = false) =
            MoviePlayerSource(label, url, "A", StremioStream(label, url, "A", releaseText = rel, ptAudio = pt))
        val l = rows(listOf(
            s("v1", "https://a/1"), s("v2", "https://a/2", rel = "Filme 1080p Dublado"),
            s("v3", "https://a/3"), s("v4", "https://a/4", pt = true),
        ))
        assertEquals(listOf("v2", "v4", "v1", "v3"), l.rows.map { it.src.label })
    }

    @Test
    fun `titulo geral continua na primeira linha com varios addons`() {
        assertEquals("Som de outra fonte (a imagem continua a atual)", extRowHeader(0, ""))
        assertEquals("Som de outra fonte (a imagem continua a atual)\nA · 2 versões", extRowHeader(0, "A · 2 versões"))
        assertEquals("B · 1 versão", extRowHeader(3, "B · 1 versão"))
        assertEquals("", extRowHeader(2, ""))
    }
}
