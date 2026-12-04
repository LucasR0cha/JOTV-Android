package com.joabtv.app.data.usenet

/** Pedaço do arquivo de dentro do RAR guardado num volume. */
class RarExtent(val volume: ByteSource, val offset: Long, val length: Long)

/** O arquivo de dentro de um RAR armazenado (sem compressão), lido direto dos volumes. */
class RarStoredFile(val name: String, override val size: Long, val extents: List<RarExtent>) : ByteSource {
    private val starts = LongArray(extents.size).also { a ->
        var acc = 0L
        extents.forEachIndexed { i, e -> a[i] = acc; acc += e.length }
    }

    override fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
        if (pos >= size) return -1
        if (len == 0) return 0
        var i = starts.binarySearch(pos)
        if (i < 0) i = -i - 2
        val e = extents[i]
        val inExtent = pos - starts[i]
        val n = minOf(len.toLong(), e.length - inExtent).toInt()
        return e.volume.read(e.offset + inExtent, buf, off, n)
    }
}

class RarCompressedException : UsenetException("Este lançamento está compactado e não pode tocar direto")
class RarEncryptedException : UsenetException("Este lançamento tem senha e não pode tocar direto")

/**
 * Lê só o bastante dos cabeçalhos de RAR 4 e RAR 5 para achar o vídeo e onde os bytes dele ficam em cada volume.
 * Só serve para o método store (sem compressão), que é como a maior parte dos lançamentos de vídeo sai.
 */
object RarReader {
    private val SIG4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
    private val SIG5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    private val VIDEO = Regex("""\.(mkv|mp4|avi|m4v|ts|m2ts|mov|wmv|webm|mpg|mpeg|vob)$""", RegexOption.IGNORE_CASE)

    private class Entry(
        val name: String,
        val unpackedSize: Long,
        val stored: Boolean,
        val encrypted: Boolean,
        val dataOffset: Long,
        val packedSize: Long,
        val continuesNext: Boolean,
    )

    fun isRar(head: ByteArray) = head.startsWith(SIG4) || head.startsWith(SIG5)

    /**
     * Posição do volume no conjunto pelo começo dele, para RAR com nome ofuscado. O RAR 5 grava o número no cabeçalho
     * principal (o primeiro volume não tem o campo e vale 0). O RAR 4 só diz qual é o primeiro (flag de primeiro volume
     * ou arquivo sem a flag de continuação), que vale 0, e os outros valem 1 e ficam na ordem do NZB.
     */
    fun volumeIndex(head: ByteArray): Long = try {
        when {
            head.startsWith(SIG5) -> {
                val r = VReader(head, 8 + 4) // depois da assinatura e do CRC
                r.vint() // tamanho do cabeçalho
                val type = r.vint()
                val flags = r.vint()
                if (flags and 0x01 != 0L) r.vint() // área extra
                if (flags and 0x02 != 0L) r.vint() // área de dados
                if (type == 1L && r.vint() and 0x02 != 0L) r.vint() else 0L
            }
            head.startsWith(SIG4) -> {
                val mainFlags = u16(head, 10)
                val next = 7 + u16(head, 12)
                val firstFile = head.size >= next + 5 && head[next + 2] == 0x74.toByte() && u16(head, next + 3) and 0x01 == 0
                if (mainFlags and 0x0100 != 0 || firstFile) 0L else 1L
            }
            else -> Long.MAX_VALUE
        }
    } catch (e: UsenetException) {
        Long.MAX_VALUE
    } catch (e: IndexOutOfBoundsException) {
        Long.MAX_VALUE
    }

    /**
     * [volumes] em ordem. Lança [RarCompressedException] ou [RarEncryptedException] quando não dá para tocar. Com episódio
     * pedido ([want]) vale o arquivo de dentro que tem o episódio no nome, e arquivo de outro episódio é recusado em vez
     * de tocar no lugar.
     */
    fun open(volumes: List<ByteSource>, want: EpisodeWant? = null): RarStoredFile {
        if (volumes.isEmpty()) throw UsenetException("RAR sem volumes")
        val first = entries(volumes[0], stopAt = null)
        val inside = first.filter { VIDEO.containsMatchIn(it.name) }.ifEmpty { first }.map { Playable("entry", it.name, it.unpackedSize, it) }
        if (inside.isEmpty()) throw UsenetException("Nenhum arquivo dentro do RAR")
        val target = NzbParser.choose(inside, want).item
        if (target.encrypted) throw RarEncryptedException()
        if (!target.stored) throw RarCompressedException()
        val extents = arrayListOf(RarExtent(volumes[0], target.dataOffset, target.packedSize))
        var last = target
        var v = 1
        while (last.continuesNext) {
            if (v >= volumes.size) throw UsenetException("Volumes do RAR faltando no NZB")
            val e = entries(volumes[v], stopAt = target.name).firstOrNull { it.name == target.name }
                ?: throw UsenetException("Volume ${v + 1} do RAR sem a continuação do vídeo")
            if (e.encrypted) throw RarEncryptedException()
            if (!e.stored) throw RarCompressedException()
            extents += RarExtent(volumes[v], e.dataOffset, e.packedSize)
            last = e
            v++
        }
        val total = extents.sumOf { it.length }
        if (target.unpackedSize > 0 && total != target.unpackedSize) throw UsenetException("Volumes do RAR faltando no NZB")
        return RarStoredFile(target.name, total, extents)
    }

    /** Arquivos listados no volume. Com [stopAt] para no primeiro arquivo com esse nome. */
    private fun entries(src: ByteSource, stopAt: String?): List<Entry> {
        val head = src.readFully(0, 8)
        return when {
            head.startsWith(SIG5) -> entries5(src, 8, stopAt)
            head.startsWith(SIG4) -> entries4(src, 7, stopAt)
            else -> throw UsenetException("Volume não é um RAR")
        }
    }

    private fun entries4(src: ByteSource, start: Long, stopAt: String?): List<Entry> {
        val out = ArrayList<Entry>()
        var pos = start
        var guard = 0
        while (pos + 7 <= src.size && guard++ < 10_000) {
            val h = src.readFully(pos, 7)
            if (h.size < 7) break
            val type = h[2].toInt() and 0xFF
            val flags = u16(h, 3)
            val headSize = u16(h, 5)
            if (headSize < 7) throw UsenetException("Cabeçalho de RAR inválido")
            val full = src.readFully(pos, headSize)
            var dataSize = 0L
            if (flags and 0x8000 != 0 || type == 0x74 || type == 0x7A) dataSize = u32(full, 7)
            when (type) {
                0x73 -> if (flags and 0x0080 != 0) throw RarEncryptedException()
                0x74 -> {
                    if (full.size < 32) throw UsenetException("Cabeçalho de RAR cortado")
                    var unp = u32(full, 11)
                    val method = full[25].toInt() and 0xFF
                    val nameSize = u16(full, 26)
                    var nameAt = 32
                    if (flags and 0x100 != 0) {
                        dataSize += u32(full, 32) shl 32
                        unp += u32(full, 36) shl 32
                        nameAt = 40
                    }
                    val raw = full.copyOfRange(nameAt, minOf(nameAt + nameSize, full.size))
                    val zero = raw.indexOf(0)
                    val name = String(if (zero >= 0) raw.copyOf(zero) else raw, Charsets.UTF_8).replace('\\', '/')
                    out += Entry(name, unp, method == 0x30, flags and 0x04 != 0, pos + headSize, dataSize, flags and 0x02 != 0)
                    if (name == stopAt) return out
                }
                0x7B -> return out
            }
            pos += headSize + dataSize
        }
        return out
    }

    private fun entries5(src: ByteSource, start: Long, stopAt: String?): List<Entry> {
        val out = ArrayList<Entry>()
        var pos = start
        var guard = 0
        while (pos + 7 <= src.size && guard++ < 10_000) {
            val pre = src.readFully(pos + 4, 10)
            val r0 = VReader(pre)
            val headerSize = r0.vint()
            if (headerSize <= 0 || headerSize > 2L * 1024 * 1024) throw UsenetException("Cabeçalho de RAR inválido")
            val bodyAt = pos + 4 + r0.at
            val body = src.readFully(bodyAt, headerSize.toInt())
            val r = VReader(body)
            val type = r.vint().toInt()
            val flags = r.vint()
            val extraSize = if (flags and 0x01 != 0L) r.vint() else 0L
            val dataSize = if (flags and 0x02 != 0L) r.vint() else 0L
            val dataOffset = bodyAt + headerSize
            when (type) {
                4 -> throw RarEncryptedException()
                2 -> {
                    val fileFlags = r.vint()
                    val unp = r.vint()
                    r.vint() // atributos
                    if (fileFlags and 0x02 != 0L) r.skip(4)
                    if (fileFlags and 0x04 != 0L) r.skip(4)
                    val comp = r.vint()
                    r.vint() // sistema de origem
                    val nameLen = r.vint().toInt()
                    val name = String(body, r.at, minOf(nameLen, body.size - r.at), Charsets.UTF_8)
                    val encrypted = extraSize > 0 && hasEncryptionRecord(body, (body.size - extraSize).toInt())
                    val method = (comp shr 7) and 0x07
                    val unknownSize = fileFlags and 0x08 != 0L
                    out += Entry(name, if (unknownSize) 0 else unp, method == 0L, encrypted, dataOffset, dataSize, flags and 0x10 != 0L)
                    if (name == stopAt) return out
                }
                5 -> return out
            }
            pos = dataOffset + dataSize
        }
        return out
    }

    private fun hasEncryptionRecord(body: ByteArray, from: Int): Boolean {
        if (from < 0) return false
        val r = VReader(body, from)
        while (r.at < body.size) {
            val size = r.vint()
            val next = r.at + size.toInt()
            if (size <= 0 || next > body.size) return false
            if (r.vint() == 1L) return true
            r.at = next
        }
        return false
    }

    private class VReader(val b: ByteArray, var at: Int = 0) {
        fun vint(): Long {
            var v = 0L
            var shift = 0
            while (at < b.size && shift < 64) {
                val c = b[at++].toInt() and 0xFF
                v = v or ((c and 0x7F).toLong() shl shift)
                if (c and 0x80 == 0) return v
                shift += 7
            }
            throw UsenetException("Cabeçalho de RAR cortado")
        }
        fun skip(n: Int) { at += n }
    }

    private fun u16(b: ByteArray, i: Int) = (b[i].toInt() and 0xFF) or ((b[i + 1].toInt() and 0xFF) shl 8)
    private fun u32(b: ByteArray, i: Int): Long {
        if (i + 4 > b.size) throw UsenetException("Cabeçalho de RAR cortado")
        return (u16(b, i).toLong()) or (u16(b, i + 2).toLong() shl 16)
    }
    private fun ByteArray.startsWith(p: ByteArray) = size >= p.size && p.indices.all { this[it] == p[it] }
}
