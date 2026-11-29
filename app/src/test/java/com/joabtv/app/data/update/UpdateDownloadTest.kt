package com.joabtv.app.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Prova o download da atualização contra um servidor de mentira na própria máquina. Cobre o que derrubava o download na TV
 * (conexão que cai no meio) e o que a retomada precisa para não colar pedaço errado no arquivo. O servidor é um ServerSocket,
 * porque a compilação dos testes do Android só enxerga a API do próprio Android e não traz o servidor HTTP do JDK.
 */
class UpdateDownloadTest {
    private val body = ByteArray(300_000) { (it * 31 + 7).toByte() }
    private val size = body.size.toLong()
    private lateinit var listener: ServerSocket
    private lateinit var base: String
    private lateinit var dir: File
    private lateinit var part: File
    private val client = OkHttpClient.Builder().followRedirects(false).callTimeout(30, TimeUnit.SECONDS).build()

    /** O que o servidor faz a cada pedido de /file, na ordem. Depois do último segue repetindo o último. */
    @Volatile private var script: List<String> = listOf("full")
    @Volatile private var hits = 0
    private val ranges = java.util.Collections.synchronizedList(mutableListOf<String?>())
    private var progress = 0f

    @Before fun start() {
        dir = File.createTempFile("jotv-update", "").apply { delete(); mkdirs() }
        part = File(dir, "parcial.apk")
        listener = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        base = "http://127.0.0.1:${listener.localPort}"
        Thread {
            while (!listener.isClosed) {
                val connection = try { listener.accept() } catch (_: IOException) { break }
                Thread { handle(connection) }.start()
            }
        }.apply { isDaemon = true }.start()
    }

    @After fun stop() { listener.close(); dir.deleteRecursively() }

    private fun handle(connection: Socket) {
        // O cliente fecha a conexão no meio de propósito em alguns testes, e a escrita do servidor falha. Isso não é erro do teste.
        try { handleRequest(connection) } catch (_: IOException) { }
    }

    private fun handleRequest(connection: Socket) {
        connection.use {
            val reader = BufferedReader(InputStreamReader(connection.getInputStream(), Charsets.ISO_8859_1))
            val request = reader.readLine() ?: return
            var range: String? = null
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
            }
            val path = request.split(' ').getOrElse(1) { "/" }
            val out = connection.getOutputStream()
            when (path) {
                "/go" -> out.write("HTTP/1.1 302 Found\r\nLocation: /file\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                "/loop" -> out.write("HTTP/1.1 302 Found\r\nLocation: /loop\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                else -> serve(out, range)
            }
            out.flush()
        }
    }

    private fun serve(out: OutputStream, range: String?) {
        val mode = script[minOf(hits, script.size - 1)]
        hits++
        ranges.add(range)
        val start = range?.removePrefix("bytes=")?.removeSuffix("-")?.toIntOrNull() ?: 0
        when (mode) {
            "full" -> if (range != null) partial(out, start, start) else whole(out, body)
            // Promete o arquivo todo, manda a metade e derruba a conexão, como o Wi-Fi da TV faz.
            "cut" -> {
                out.write("HTTP/1.1 200 OK\r\nContent-Length: $size\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(body, 0, body.size / 2)
            }
            "norange" -> whole(out, body)
            "badrange" -> partial(out, start, start + 1)
            "toobig" -> whole(out, body + ByteArray(10))
        }
    }

    private fun whole(out: OutputStream, data: ByteArray) {
        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(data)
    }

    /** Responde o trecho de [from] até o fim. [claimed] é o início que o cabeçalho Content-Range diz (diferente quando o servidor erra). */
    private fun partial(out: OutputStream, from: Int, claimed: Int) {
        out.write(("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $claimed-${body.size - 1}/${body.size}\r\n" +
            "Content-Length: ${body.size - from}\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(body, from, body.size - from)
    }

    private fun fetch(path: String = "/file", allow: (HttpUrl) -> Boolean = { it.host == "127.0.0.1" }) =
        runBlocking { fetchWithResume(client, base + path, part, size, "teste", allow) { progress = it } }

    private fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    @Test fun baixaTudoDeUmaVezComProgressoAteUm() {
        fetch()
        assertEquals(sha(body), sha(part.readBytes()))
        assertEquals(listOf<String?>(null), ranges.toList())
        assertEquals(1f, progress, 0f)
    }

    @Test fun retomaDoParcialQuandoAConexaoCaiNoMeio() {
        script = listOf("cut", "full")
        assertThrows(IOException::class.java) { fetch() }
        val kept = part.length()
        assertTrue("o parcial fica para a próxima passada, tem $kept", kept in 1 until size)
        fetch()
        assertEquals("bytes=$kept-", ranges[1])
        assertEquals(sha(body), sha(part.readBytes()))
        assertEquals(size, part.length())
    }

    @Test fun servidorQueIgnoraOTrechoRecomecaDoZero() {
        script = listOf("norange", "full")
        part.writeBytes(body.copyOf(1000))
        val error = assertThrows(IOException::class.java) { fetch() }
        assertTrue(error.message.orEmpty().contains("não retomou"))
        assertFalse("parcial que não serve é apagado", part.exists())
        fetch()
        assertEquals(listOf<String?>("bytes=1000-", null), ranges.toList())
        assertEquals(sha(body), sha(part.readBytes()))
    }

    @Test fun trechoComInicioTrocadoNaoSeCola() {
        script = listOf("badrange", "full")
        part.writeBytes(body.copyOf(1000))
        assertThrows(IOException::class.java) { fetch() }
        assertFalse(part.exists())
        fetch()
        assertEquals(sha(body), sha(part.readBytes()))
    }

    @Test fun parcialDoTamanhoDoArquivoOuMaiorRecomecaSemPedirTrecho() {
        part.writeBytes(ByteArray(body.size + 5) { 9 })
        fetch()
        assertEquals(listOf<String?>(null), ranges.toList())
        assertEquals(sha(body), sha(part.readBytes()))
    }

    @Test fun arquivoMaiorQueOEsperadoNaoViraAtualizacao() {
        script = listOf("toobig")
        val error = assertThrows(IllegalStateException::class.java) { fetch() }
        assertTrue(error.message.orEmpty().contains("Tamanho"))
    }

    @Test fun destinoForaDaRegraNaoETocado() {
        val error = assertThrows(IllegalStateException::class.java) { fetch(allow = { false }) }
        assertTrue(error.message.orEmpty().contains("Destino"))
        assertEquals(0, hits)
    }

    @Test fun redirecionamentoEhSeguidoELacoInfinitoPara() {
        fetch("/go")
        assertEquals(sha(body), sha(part.readBytes()))
        part.delete()
        assertThrows(IllegalStateException::class.java) { fetch("/loop") }
    }

    @Test fun soOsServidoresHttpsDoGithubSaoDestinoValido() {
        for (ok in listOf("https://github.com/a/b/releases/download/v1/x.apk", "https://release-assets.githubusercontent.com/a", "https://objects.githubusercontent.com/b"))
            assertTrue(ok, isGithubDownloadHost(ok.toHttpUrl()))
        for (bad in listOf("http://github.com/a", "https://github.com.evil.example/a", "https://127.0.0.1/a", "https://user:pw@github.com/a", "https://github.com:444/a", "https://evilgithub.com/a"))
            assertFalse(bad, isGithubDownloadHost(bad.toHttpUrl()))
    }
}
