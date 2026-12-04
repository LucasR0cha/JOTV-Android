package com.joabtv.app.data.usenet

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Erros da Usenet. Todos são IOException, então o ExoPlayer trata como erro de leitura. */
open class UsenetException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 430 (ou 423). O artigo não está neste provedor, vale tentar o de reserva. */
class ArticleNotFoundException(val messageId: String) : UsenetException("Artigo não encontrado no provedor")

/** 481, 482 ou 502 no login. Usuário ou senha errados, ou conta sem acesso. */
class NntpAuthException(host: String) : UsenetException("Usuário ou senha recusados por $host")

class NntpConnectionLostException(host: String, cause: Throwable? = null) : UsenetException("Conexão perdida com $host", cause)

/** O provedor não conectou (nome, porta, TLS ou tempo esgotado). Não é falha do lançamento, e outra cópia do NZB não resolve. */
class NntpDownException(message: String, cause: Throwable? = null) : UsenetException(message, cause)

class NntpProtocolException(message: String) : UsenetException(message)

/**
 * Uma conexão NNTP (RFC 3977, login pela RFC 4643). Lê tudo como bytes crus, nunca por charset, porque o yEnc
 * usa os 256 valores. Não é thread-safe, quem coordena é o [NntpPool].
 */
class NntpConnection(
    private val server: UsenetServer,
    private val timeoutMs: Int = 20_000,
    private val speed: Speedometer? = null,
) : Closeable {
    private var socket: Socket? = null
    private lateinit var input: InputStream
    private lateinit var output: OutputStream
    private val buf = ByteArray(64 * 1024)
    private var pos = 0
    private var lim = 0
    private var out = ByteArray(1024 * 1024)

    fun connect() {
        var raw: Socket? = null
        try {
            raw = Socket()
            raw.connect(InetSocketAddress(server.host, server.port), timeoutMs)
            raw.soTimeout = timeoutMs
            val s = if (server.tls) tls(raw) else raw
            socket = s
            input = s.getInputStream()
            output = s.getOutputStream()
        } catch (e: UsenetException) {
            runCatching { raw?.close() }
            throw e
        } catch (e: IOException) {
            runCatching { raw?.close() }
            close()
            throw NntpConnectionLostException(server.host, e)
        }
        val greet = status()
        if (greet.code != 200 && greet.code != 201) throw NntpProtocolException("Saudação inesperada de ${server.host} (${greet.code})")
        if (server.user.isNotBlank()) login()
    }

    private fun tls(raw: Socket): Socket {
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, server.host, server.port, true) as SSLSocket
        var checked = false
        try {
            // Confere o nome do certificado no próprio handshake (JDK e Android 7 em diante).
            s.sslParameters = s.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            checked = true
        } catch (_: NoSuchMethodError) {
        }
        s.startHandshake()
        if (!checked && !HttpsURLConnection.getDefaultHostnameVerifier().verify(server.host, s.session)) {
            s.close()
            throw UsenetException("Certificado de ${server.host} não confere com o nome")
        }
        return s
    }

    private fun login() {
        send("AUTHINFO USER ${clean(server.user)}")
        var r = status()
        if (r.code == 381) {
            send("AUTHINFO PASS ${clean(server.password)}")
            r = status()
        }
        when (r.code) {
            281 -> Unit
            481, 482, 502 -> throw NntpAuthException(server.host)
            else -> throw NntpProtocolException("Login recusado por ${server.host} (${r.code})")
        }
    }

    /** Corpo do artigo com linhas em CRLF e sem o dot-stuffing. */
    fun body(messageId: String): ByteArray {
        val id = messageId.removePrefix("<").removeSuffix(">")
        if (!NzbParser.isValidMessageId(id)) throw UsenetException("Message-id inválido")
        send("BODY <$id>")
        var r = status()
        if (r.code == 480 && server.user.isNotBlank()) {
            login()
            send("BODY <$id>")
            r = status()
        }
        return when (r.code) {
            222 -> multiline()
            // 451 é artigo retirado do provedor. Vale como ausente, e o de reserva pode ter.
            430, 423, 451 -> throw ArticleNotFoundException(id)
            480, 481, 482, 502 -> throw NntpAuthException(server.host)
            else -> throw NntpProtocolException("Resposta inesperada de ${server.host} ao BODY (${r.code})")
        }
    }

    override fun close() {
        val s = socket ?: return
        socket = null
        runCatching { output.write("QUIT\r\n".toByteArray(Charsets.US_ASCII)); output.flush() }
        runCatching { s.close() }
    }

    /** Usuário e senha sem CR, LF nem NUL, que quebrariam a linha e injetariam outro comando. */
    private fun clean(s: String): String {
        if (s.any { it == '\r' || it == '\n' || it == '\u0000' }) throw UsenetException("Usuário ou senha com caractere inválido")
        return s
    }

    private fun send(line: String) {
        try {
            output.write((line + "\r\n").toByteArray(Charsets.UTF_8))
            output.flush()
        } catch (e: IOException) {
            throw NntpConnectionLostException(server.host, e)
        }
    }

    private class Status(val code: Int)

    private fun status(): Status {
        val sb = StringBuilder()
        while (true) {
            if (pos >= lim) fill()
            val c = buf[pos++]
            if (c == LF) break
            if (c != CR && sb.length < 512) sb.append((c.toInt() and 0xFF).toChar())
        }
        val code = sb.substring(0, minOf(3, sb.length)).toIntOrNull() ?: throw NntpProtocolException("Linha de status inválida de ${server.host}")
        return Status(code)
    }

    private fun fill() {
        val n = try {
            input.read(buf)
        } catch (e: InterruptedIOException) {
            throw NntpConnectionLostException(server.host, e)
        } catch (e: IOException) {
            throw NntpConnectionLostException(server.host, e)
        }
        if (n <= 0) throw NntpConnectionLostException(server.host)
        pos = 0
        lim = n
        speed?.add(n.toLong())
    }

    /** Resposta multilinha até a linha com um ponto só. Linha começando com ponto perde o ponto extra. */
    private fun multiline(): ByteArray {
        var o = 0
        var lineStart = 0
        var atStart = true
        var dotted = false
        while (true) {
            if (pos >= lim) fill()
            val c = buf[pos++]
            if (atStart) {
                atStart = false
                if (c == DOT) { dotted = true; continue }
            }
            if (dotted && o == lineStart && (c == CR || c == LF)) {
                if (c == CR) { if (pos >= lim) fill(); pos++ }
                return out.copyOf(lineStart)
            }
            dotted = false
            if (o == out.size) {
                if (out.size >= MAX_BODY) throw NntpProtocolException("Artigo grande demais vindo de ${server.host}")
                out = out.copyOf(out.size * 2)
            }
            out[o++] = c
            if (c == LF) { atStart = true; lineStart = o }
        }
    }

    private companion object {
        const val CR = '\r'.code.toByte()
        const val LF = '\n'.code.toByte()
        const val DOT = '.'.code.toByte()
        const val MAX_BODY = 64 * 1024 * 1024
    }
}

/**
 * Conexões por provedor. Cada provedor tem no máximo [UsenetServer.connections] abertas, reaproveitadas entre
 * artigos. Os provedores são tentados na ordem de prioridade. 430 passa para o próximo, login recusado tira o
 * provedor da roda até o pool ser recriado.
 */
class NntpPool(
    servers: List<UsenetServer>,
    private val timeoutMs: Int = 20_000,
) : Closeable {
    val speed = Speedometer()

    private class Slot(val server: UsenetServer) {
        val permits = Semaphore(server.connections.coerceIn(1, 100))
        val idle = ConcurrentLinkedDeque<NntpConnection>()
        @Volatile var authFailed = false
    }

    private val slots = servers.filter { it.enabled && it.host.isNotBlank() }.sortedBy { it.priority }.map(::Slot)

    /** Soma das conexões de todos os provedores, para dimensionar a leitura em paralelo. */
    val totalConnections: Int get() = slots.sumOf { it.server.connections.coerceIn(1, 100) }.coerceAtLeast(1)

    /** O corpo cru do artigo, do primeiro provedor que o tem. */
    fun body(messageId: String): ByteArray = fetch(messageId) { it }

    /** O artigo já decodificado e conferido. Estragado num provedor (CRC ou yEnc ruim), vem do de reserva. */
    fun part(messageId: String): YEncPart = fetch(messageId, YEnc::decode)

    /**
     * Pede o artigo aos provedores em ordem. [decode] roda ainda dentro da volta, então artigo que não decodifica ou não
     * fecha o CRC num provedor é procurado no seguinte antes de virar erro.
     */
    private fun <T> fetch(messageId: String, decode: (ByteArray) -> T): T {
        if (slots.isEmpty()) throw UsenetException("Nenhum provedor Usenet configurado")
        var notFound: ArticleNotFoundException? = null
        var last: IOException? = null
        for (s in slots) {
            if (s.authFailed) continue
            try {
                return decode(withConnection(s) { it.body(messageId) })
            } catch (e: ArticleNotFoundException) {
                notFound = e
            } catch (e: NntpAuthException) {
                s.authFailed = true
                last = e
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: notFound ?: UsenetException("Nenhum provedor Usenet disponível")
    }

    private fun <T> withConnection(s: Slot, block: (NntpConnection) -> T): T {
        try {
            s.permits.acquire()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Leitura cancelada")
        }
        try {
            var conn = s.idle.pollFirst()
            var reused = conn != null
            var tries = 0
            if (conn == null) conn = open(s)
            while (true) {
                try {
                    val r = block(conn!!)
                    s.idle.addFirst(conn)
                    return r
                } catch (e: ArticleNotFoundException) {
                    s.idle.addFirst(conn!!)
                    throw e
                } catch (e: NntpAuthException) {
                    conn?.close()
                    throw e
                } catch (e: IOException) {
                    conn?.close()
                    // Conexão parada que caiu pelo lado do servidor ganha uma tentativa na hora. Queda no meio do artigo
                    // ganha mais duas, com conexão nova e espera.
                    val again = reused || (e is NntpConnectionLostException && tries < RETRY_WAITS.size)
                    if (!again) throw e
                    val wait = if (reused) 0L else RETRY_WAITS[tries++]
                    reused = false
                    if (wait > 0) {
                        try {
                            Thread.sleep(wait)
                        } catch (i: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw InterruptedIOException("Leitura cancelada")
                        }
                    }
                    conn = open(s)
                }
            }
        } finally {
            s.permits.release()
        }
    }

    private fun open(s: Slot) = NntpConnection(s.server, timeoutMs, speed).also {
        try {
            it.connect()
        } catch (e: NntpAuthException) {
            it.close()
            throw e
        } catch (e: IOException) {
            it.close()
            throw NntpDownException(e.message ?: "Conexão perdida com ${s.server.host}", e)
        }
    }

    private companion object {
        /** Esperas antes de pedir de novo o artigo cuja conexão caiu no meio. */
        val RETRY_WAITS = longArrayOf(250, 1000)
    }

    override fun close() {
        slots.forEach { s -> while (true) (s.idle.pollFirst() ?: break).close() }
    }
}

/** Bytes por segundo recebidos. A taxa é refeita quando passa um segundo desde a última leitura dela. */
class Speedometer {
    private val total = AtomicLong()
    private var lastAt = System.nanoTime()
    private var lastTotal = 0L
    private var rate = 0L

    fun add(n: Long) { total.addAndGet(n) }
    val totalBytes: Long get() = total.get()

    @Synchronized
    fun bytesPerSecond(): Long {
        val now = System.nanoTime()
        val dt = now - lastAt
        if (dt >= 1_000_000_000L) {
            val t = total.get()
            rate = (t - lastTotal) * 1_000_000_000L / dt
            lastTotal = t
            lastAt = now
        }
        return rate
    }
}
