package com.joabtv.app.data.usenet

import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.CRC32
import kotlin.concurrent.thread

/** Ferramentas dos testes da Usenet. Geram yEnc, RAR armazenado e um servidor NNTP falso em 127.0.0.1. */
object UsenetTestKit {

    fun bytes(n: Int, seed: Int = 7): ByteArray = ByteArray(n) { ((it * 31 + seed + it / 251) and 0xFF).toByte() }

    /** Codifica uma parte em yEnc. Não escapa ponto no começo da linha, para o servidor ter de fazer dot-stuffing. */
    fun yenc(name: String, total: Long, part: Int, parts: Int, begin: Long, data: ByteArray, crc: Long? = null, lineLen: Int = 128): ByteArray {
        val o = ByteArrayOutputStream()
        o.write("=ybegin part=$part total=$parts line=$lineLen size=$total name=$name\r\n".toByteArray(Charsets.ISO_8859_1))
        o.write("=ypart begin=${begin + 1} end=${begin + data.size}\r\n".toByteArray(Charsets.ISO_8859_1))
        var col = 0
        for (b in data) {
            val c = ((b.toInt() and 0xFF) + 42) and 0xFF
            if (c == 0 || c == 10 || c == 13 || c == 61) {
                o.write(61); o.write((c + 64) and 0xFF); col += 2
            } else {
                o.write(c); col++
            }
            if (col >= lineLen) { o.write(13); o.write(10); col = 0 }
        }
        if (col > 0) { o.write(13); o.write(10) }
        val realCrc = CRC32().apply { update(data) }.value
        o.write("=yend size=${data.size} part=$part pcrc32=${"%08x".format(crc ?: realCrc)}\r\n".toByteArray(Charsets.ISO_8859_1))
        return o.toByteArray()
    }

    /** Parte o arquivo em artigos yEnc e devolve o NzbFile e o mapa message-id para corpo. [yname] é o nome no cabeçalho do yEnc. */
    fun article(name: String, data: ByteArray, partSize: Int, prefix: String = name, yname: String = name): Pair<NzbFile, Map<String, ByteArray>> {
        val parts = (data.size + partSize - 1) / partSize
        val map = HashMap<String, ByteArray>()
        val segs = (0 until parts).map { i ->
            val from = i * partSize
            val chunk = data.copyOfRange(from, minOf(from + partSize, data.size))
            val id = "$prefix.$i@teste"
            val body = yenc(yname, data.size.toLong(), i + 1, parts, from.toLong(), chunk)
            map[id] = body
            NzbSegment(i + 1, body.size.toLong(), id)
        }
        return NzbFile("\"$name\" yEnc (1/$parts)", name, listOf("alt.binaries.teste"), segs) to map
    }

    // ── RAR ─────────────────────────────────────────────────────────────────────

    private fun ByteArrayOutputStream.le(v: Long, n: Int) { repeat(n) { write(((v shr (8 * it)) and 0xFF).toInt()) } }

    fun vint(v: Long): ByteArray {
        val o = ByteArrayOutputStream()
        var x = v
        do {
            var b = (x and 0x7F).toInt()
            x = x ushr 7
            if (x != 0L) b = b or 0x80
            o.write(b)
        } while (x != 0L)
        return o.toByteArray()
    }

    private fun rar5Header(vararg parts: ByteArray): ByteArray {
        val body = parts.fold(ByteArray(0)) { a, b -> a + b }
        val sz = vint(body.size.toLong())
        val crc = CRC32().apply { update(sz); update(body) }.value
        return ByteArrayOutputStream().apply { le(crc, 4); write(sz); write(body) }.toByteArray()
    }

    /** Um volume RAR 5 com um arquivo. method 0 é store, qualquer outro é compressão. Do segundo em diante o cabeçalho principal leva o número. */
    fun rar5Volume(name: String, unpacked: Long, chunk: ByteArray, before: Boolean, after: Boolean, method: Int = 0, volume: Int = 0): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00))
        o.write(if (volume > 0) rar5Header(vint(1), vint(0), vint(3), vint(volume.toLong())) else rar5Header(vint(1), vint(0), vint(1)))
        val flags = 0x02L or (if (before) 0x08L else 0) or (if (after) 0x10L else 0)
        val n = name.toByteArray()
        o.write(
            rar5Header(
                vint(2), vint(flags), vint(chunk.size.toLong()), vint(0), vint(unpacked), vint(0),
                vint(method.toLong() shl 7), vint(0), vint(n.size.toLong()), n,
            )
        )
        o.write(chunk)
        o.write(rar5Header(vint(5), vint(0), vint(0)))
        return o.toByteArray()
    }

    /** Um volume RAR 4 com um arquivo. */
    fun rar4Volume(name: String, unpacked: Long, chunk: ByteArray, before: Boolean, after: Boolean, method: Int = 0x30, encrypted: Boolean = false): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00))
        o.le(0, 2); o.write(0x73); o.le(0x0001, 2); o.le(13, 2); o.le(0, 6)
        val n = name.toByteArray()
        val flags = 0x8000 or (if (before) 1 else 0) or (if (after) 2 else 0) or (if (encrypted) 4 else 0)
        o.le(0, 2); o.write(0x74); o.le(flags.toLong(), 2); o.le((32 + n.size).toLong(), 2)
        o.le(chunk.size.toLong(), 4); o.le(unpacked, 4); o.write(2); o.le(0, 4); o.le(0, 4); o.write(29); o.write(method)
        o.le(n.size.toLong(), 2); o.le(0x20, 4); o.write(n)
        o.write(chunk)
        o.le(0, 2); o.write(0x7B); o.le(0x4000, 2); o.le(7, 2)
        return o.toByteArray()
    }

    /** Divide [data] em [count] volumes. */
    fun rarSet(name: String, data: ByteArray, count: Int, rar5: Boolean, method: Int? = null): List<ByteArray> {
        val per = (data.size + count - 1) / count
        return (0 until count).map { i ->
            val chunk = data.copyOfRange(i * per, minOf((i + 1) * per, data.size))
            if (rar5) rar5Volume(name, data.size.toLong(), chunk, i > 0, i < count - 1, method ?: 0, volume = i)
            else rar4Volume(name, data.size.toLong(), chunk, i > 0, i < count - 1, method ?: 0x30)
        }
    }

    class Mem(private val b: ByteArray) : ByteSource {
        override val size = b.size.toLong()
        override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
            if (pos >= size) return -1
            val n = minOf(len.toLong(), size - pos).toInt()
            System.arraycopy(b, pos.toInt(), buf, off, n)
            return n
        }
    }

    // ── Servidor NNTP falso ─────────────────────────────────────────────────────

    class FakeNntp(
        private val articles: Map<String, ByteArray>,
        private val user: String? = null,
        private val pass: String? = null,
        private val beforeBody: (String) -> Unit = {},
        /** Ids que respondem 451 (artigo retirado). */
        private val gone: Set<String> = emptySet(),
        /** Quantos BODY cortam a conexão no meio do artigo antes de o servidor voltar a entregar. */
        val drop: AtomicInteger = AtomicInteger(0),
    ) : Closeable {
        private val ss = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = ss.localPort
        val bodyCalls = AtomicInteger()
        val connections = AtomicInteger()
        @Volatile private var closed = false

        init {
            thread(isDaemon = true, name = "fake-nntp") {
                while (!closed) {
                    val s = runCatching { ss.accept() }.getOrNull() ?: break
                    connections.incrementAndGet()
                    thread(isDaemon = true) { runCatching { handle(s) }; runCatching { s.close() } }
                }
            }
        }

        fun server(priority: Int = 0, password: String? = pass, connections: Int = 2) =
            UsenetServer("127.0.0.1", port, tls = false, user = user.orEmpty(), password = password.orEmpty(), connections = connections, priority = priority)

        private fun handle(s: Socket) {
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val out = s.getOutputStream()
            fun say(line: String) { out.write("$line\r\n".toByteArray(Charsets.ISO_8859_1)); out.flush() }
            say("200 servidor falso")
            var givenUser: String? = null
            var authed = user == null
            while (true) {
                val line = r.readLine() ?: return
                when {
                    line.startsWith("AUTHINFO USER ") -> { givenUser = line.removePrefix("AUTHINFO USER "); say("381 senha") }
                    line.startsWith("AUTHINFO PASS ") -> {
                        if (givenUser == user && line.removePrefix("AUTHINFO PASS ") == pass) { authed = true; say("281 ok") } else say("481 recusado")
                    }
                    line.startsWith("BODY ") -> {
                        bodyCalls.incrementAndGet()
                        val id = line.removePrefix("BODY ").trim().removePrefix("<").removeSuffix(">")
                        val art = articles[id]
                        when {
                            !authed -> say("480 login")
                            id in gone -> say("451 retirado")
                            art == null -> say("430 sem artigo")
                            drop.get() > 0 && drop.getAndDecrement() > 0 -> {
                                out.write("222 0 <$id>\r\n".toByteArray(Charsets.ISO_8859_1))
                                out.write(art, 0, art.size / 2)
                                out.flush()
                                return
                            }
                            else -> {
                                beforeBody(id)
                                val o = ByteArrayOutputStream()
                                o.write("222 0 <$id>\r\n".toByteArray(Charsets.ISO_8859_1))
                                var start = 0
                                for (i in art.indices) {
                                    if (i == start && art[i] == '.'.code.toByte()) o.write('.'.code)
                                    o.write(art[i].toInt())
                                    if (art[i] == '\n'.code.toByte()) start = i + 1
                                }
                                o.write(".\r\n".toByteArray(Charsets.ISO_8859_1))
                                out.write(o.toByteArray()); out.flush()
                            }
                        }
                    }
                    line == "QUIT" -> { say("205 tchau"); return }
                    else -> say("500 comando desconhecido")
                }
            }
        }

        override fun close() {
            closed = true
            runCatching { ss.close() }
        }
    }
}
