package com.joabtv.app.data.usenet

import java.util.zip.CRC32

/**
 * Uma parte decodificada. [begin] é a posição (começando em 0) da parte dentro do arquivo e [totalSize] é o
 * tamanho do arquivo inteiro, os dois vindos do =ybegin e do =ypart.
 */
class YEncPart(val name: String, val totalSize: Long, val begin: Long, val data: ByteArray)

object YEnc {
    private const val CR = '\r'.code.toByte()
    private const val LF = '\n'.code.toByte()
    private const val EQ = '='.code.toByte()

    /**
     * Decodifica o corpo de um artigo (linhas com CRLF, já sem o dot-stuffing). Confere o pcrc32 da parte, ou o
     * crc32 quando o arquivo tem uma parte só. Trabalha direto no ByteArray, sem String por byte.
     */
    fun decode(body: ByteArray): YEncPart {
        var i = 0
        var begin: Map<String, String>? = null
        var part: Map<String, String>? = null
        var end: Map<String, String>? = null
        var out: ByteArray? = null
        var o = 0
        val n = body.size
        while (i < n && end == null) {
            var e = i
            while (e < n && body[e] != LF) e++
            var lineEnd = e
            if (lineEnd > i && body[lineEnd - 1] == CR) lineEnd--
            if (lineEnd - i >= 2 && body[i] == EQ && body[i + 1] == 'y'.code.toByte()) {
                val line = String(body, i, lineEnd - i, Charsets.ISO_8859_1)
                when {
                    line.startsWith("=ybegin ") -> begin = params(line)
                    line.startsWith("=ypart ") -> part = params(line)
                    line.startsWith("=yend") -> end = params(line)
                }
            } else if (begin != null) {
                if (out == null) out = ByteArray(expectedSize(begin, part))
                var j = i
                while (j < lineEnd) {
                    var c = body[j].toInt() and 0xFF
                    if (c == 0x3D) { // '=' escapa o byte seguinte
                        j++
                        if (j >= lineEnd) break
                        c = (body[j].toInt() and 0xFF) - 64
                    }
                    if (o >= out.size) throw YEncException("Parte maior que o tamanho declarado")
                    out[o++] = (c - 42).toByte()
                    j++
                }
            }
            i = e + 1
        }
        begin ?: throw YEncException("Artigo sem =ybegin")
        end ?: throw YEncException("Artigo sem =yend")
        val data = out ?: ByteArray(0)
        if (o != data.size) throw YEncException("Parte com $o bytes, esperados ${data.size}")
        val expectedCrc = end["pcrc32"] ?: end["crc32"]?.takeIf { part == null }
        if (expectedCrc != null) {
            val crc = CRC32().apply { update(data, 0, data.size) }.value
            if (crc != expectedCrc.toLong(16)) throw YEncException("CRC da parte não confere")
        }
        val total = begin["size"]?.toLongOrNull() ?: throw YEncException("=ybegin sem size")
        val start = part?.get("begin")?.toLongOrNull()?.minus(1) ?: 0L
        return YEncPart(begin["name"].orEmpty(), total, start, data)
    }

    private fun expectedSize(begin: Map<String, String>, part: Map<String, String>?): Int {
        val size = if (part != null) {
            val b = part["begin"]?.toLongOrNull() ?: throw YEncException("=ypart sem begin")
            val e = part["end"]?.toLongOrNull() ?: throw YEncException("=ypart sem end")
            e - b + 1
        } else begin["size"]?.toLongOrNull() ?: throw YEncException("=ybegin sem size")
        if (size < 0 || size > 64L * 1024 * 1024) throw YEncException("Tamanho de parte fora do normal")
        return size.toInt()
    }

    /** chave=valor de uma linha =y. O name vai até o fim da linha, porque pode ter espaço. */
    private fun params(line: String): Map<String, String> {
        val m = HashMap<String, String>()
        val nameAt = line.indexOf(" name=")
        val head = if (nameAt >= 0) line.substring(0, nameAt) else line
        if (nameAt >= 0) m["name"] = line.substring(nameAt + 6).trim()
        head.split(' ').forEach { tok ->
            val eq = tok.indexOf('=')
            if (eq > 0) m[tok.substring(0, eq)] = tok.substring(eq + 1).trim()
        }
        return m
    }
}

class YEncException(message: String) : UsenetException(message)
