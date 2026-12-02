package com.joabtv.app.data.usenet

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

/** Um artigo do NZB. [bytes] é o tamanho codificado (yEnc), não o do arquivo final. */
data class NzbSegment(val number: Int, val bytes: Long, val messageId: String)

data class NzbFile(val subject: String, val name: String, val groups: List<String>, val segments: List<NzbSegment>) {
    val bytes: Long get() = segments.sumOf { it.bytes }
}

/** O que dá para tocar de um NZB. Um vídeo solto ou um conjunto de volumes RAR já em ordem. */
sealed class NzbPick {
    data class Direct(val file: NzbFile) : NzbPick()
    data class Rar(val volumes: List<NzbFile>) : NzbPick()
}

object NzbParser {
    private val VIDEO = setOf("mkv", "mp4", "avi", "m4v", "ts", "m2ts", "mov", "wmv", "webm", "mpg", "mpeg", "vob")
    private val OLD_VOLUME = Regex("""^[rs]\d{2,3}$""")
    private val PART = Regex("""^(.*)\.part(\d+)\.rar$""", RegexOption.IGNORE_CASE)

    /** Lê o XML do NZB. Os segmentos saem ordenados pelo número. */
    fun parse(input: InputStream): List<NzbFile> = try {
        // NZB de verdade traz DOCTYPE, mas nunca declara ENTITY. Quem declara é recusado antes de qualquer parser.
        val buf = java.io.BufferedInputStream(input, 8192).apply { mark(8192) }
        val head = ByteArray(8192).let { b -> String(b, 0, maxOf(0, buf.read(b)), Charsets.ISO_8859_1) }
        if (head.contains("<!ENTITY", ignoreCase = true)) throw UsenetException("NZB com entidade XML não é aceito")
        buf.reset()
        parseXml(buf)
    } catch (e: org.xmlpull.v1.XmlPullParserException) {
        throw UsenetException("NZB com formato inválido", e)
    }

    private fun parseXml(input: InputStream): List<NzbFile> {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        // DOCTYPE não é processado, então nenhuma entidade externa é lida.
        // O kxml antigo dos testes não conhece a opção e já vem com ela desligada.
        runCatching { p.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        p.setInput(input, null)
        var totalSegs = 0
        val out = ArrayList<NzbFile>()
        var subject = ""
        var groups = ArrayList<String>()
        var segs = ArrayList<NzbSegment>()
        var segNumber = 0
        var segBytes = 0L
        var text = StringBuilder()
        var closed = false
        while (true) {
            when (p.next()) {
                // Sem o </nzb> o download veio cortado. Tocar metade dos arquivos daria erro lá na frente.
                XmlPullParser.END_DOCUMENT -> if (closed) break else throw UsenetException("NZB incompleto")
                XmlPullParser.START_TAG -> {
                    text = StringBuilder()
                    when (p.name) {
                        "file" -> {
                            subject = p.getAttributeValue(null, "subject").orEmpty()
                            groups = ArrayList(); segs = ArrayList()
                        }
                        "segment" -> {
                            segNumber = p.getAttributeValue(null, "number")?.toIntOrNull() ?: 0
                            segBytes = p.getAttributeValue(null, "bytes")?.toLongOrNull() ?: 0L
                        }
                    }
                }
                XmlPullParser.TEXT -> text.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "nzb" -> closed = true
                    "group" -> text.toString().trim().takeIf { it.isNotEmpty() }?.let(groups::add)
                    "segment" -> {
                        val id = text.toString().trim().removePrefix("<").removeSuffix(">")
                        if (id.isNotEmpty() && segNumber > 0) {
                            if (!isValidMessageId(id)) throw UsenetException("NZB com message-id inválido")
                            if (++totalSegs > MAX_SEGMENTS) throw UsenetException("NZB grande demais")
                            segs += NzbSegment(segNumber, segBytes, id)
                        }
                    }
                    "file" -> if (segs.isNotEmpty()) {
                        if (out.size >= MAX_FILES) throw UsenetException("NZB com arquivos demais")
                        out += NzbFile(subject, nameFromSubject(subject), groups, segs.sortedBy { it.number }.distinctBy { it.number })
                    }
                }
            }
        }
        return out
    }

    const val MAX_FILES = 5_000
    const val MAX_SEGMENTS = 500_000

    /** O message-id vai dentro do comando BODY. CR, LF, espaço, NUL e os sinais de menor e maior ficam de fora. */
    fun isValidMessageId(id: String) =
        id.isNotEmpty() && id.length <= 250 && id.none { it <= ' ' || it == '<' || it == '>' || it == '\u007f' }

    /** Nome do arquivo no assunto. O padrão é o nome entre aspas, por exemplo "filme.mkv" yEnc (1/50). */
    fun nameFromSubject(subject: String): String {
        Regex("\"([^\"]+)\"").find(subject)?.let { return it.groupValues[1].trim() }
        Regex("""([^\s"]+\.[A-Za-z0-9]{2,4})(\s|$)""").find(subject)?.let { return it.groupValues[1] }
        return subject.trim()
    }

    /** Arquivos que acompanham o lançamento e nunca são o vídeo. Ficam de fora sem buscar nada deles. */
    private val JUNK = setOf("par2", "nfo", "sfv", "srr", "srs", "nzb", "txt", "jpg", "jpeg", "png", "url", "md5")

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    fun isVideo(name: String) = ext(name) in VIDEO
    fun isRarVolume(name: String) = ext(name) == "rar" || OLD_VOLUME.matches(ext(name))
    fun isJunk(name: String) = ext(name) in JUNK

    /** Nome do conjunto sem a parte do volume, para separar dois RARs no mesmo NZB. */
    private fun rarBase(name: String): String =
        PART.find(name)?.groupValues?.get(1)?.lowercase() ?: name.substringBeforeLast('.').lowercase()

    /** Ordem dos volumes. partNN.rar pelo número, e no estilo antigo .rar primeiro, depois .r00, .r01, depois .s00. */
    private fun volumeOrder(name: String): Int {
        PART.find(name)?.let { return it.groupValues[2].toInt() }
        val e = ext(name)
        return when {
            e == "rar" -> -1
            e.startsWith("r") -> e.drop(1).toInt()
            else -> 1000 + e.drop(1).toInt()
        }
    }

    /**
     * Escolhe o que tocar. Vale o maior entre o vídeo solto e o conjunto de RAR, assim a amostra (sample) perde
     * para o lançamento inteiro. par2, nfo, sfv e o resto ficam de fora.
     */
    fun pick(files: List<NzbFile>): NzbPick = pickByName(files) ?: throw UsenetException("Nenhum vídeo neste NZB")

    /** Igual ao [pick], mas sem nome de vídeo nem de RAR devolve null. Aí o motor olha o conteúdo (NZB ofuscado). */
    fun pickByName(files: List<NzbFile>): NzbPick? {
        val video = files.filter { isVideo(it.name) && !it.name.contains("sample", true) }.maxByOrNull { it.bytes }
            ?: files.filter { isVideo(it.name) }.maxByOrNull { it.bytes }
        val rarSet = files.filter { isRarVolume(it.name) }.groupBy { rarBase(it.name) }.values
            .maxByOrNull { set -> set.sumOf { it.bytes } }
            ?.sortedBy { volumeOrder(it.name) }
        val rarBytes = rarSet?.sumOf { it.bytes } ?: 0L
        return when {
            rarSet != null && rarBytes > (video?.bytes ?: 0L) -> NzbPick.Rar(rarSet)
            video != null -> NzbPick.Direct(video)
            else -> null
        }
    }
}

/**
 * Tipo do arquivo pelos primeiros bytes, para NZB com nome ofuscado (sequência aleatória, sem extensão ou .bin).
 * Devolve a extensão de vídeo, "rar", ou null para o resto (par2, nfo, lixo).
 */
object Sniff {
    fun kind(h: ByteArray): String? = when {
        RarReader.isRar(h) -> "rar"
        h.has(0, 0x1A, 0x45, 0xDF, 0xA3) -> "mkv" // EBML, vale para Matroska e WebM
        h.has(4, 'f'.code, 't'.code, 'y'.code, 'p'.code) -> "mp4" // MP4 e MOV
        h.has(0, 'R'.code, 'I'.code, 'F'.code, 'F'.code) && h.has(8, 'A'.code, 'V'.code, 'I'.code, ' '.code) -> "avi"
        packets(h, 0, 188) -> "ts"
        packets(h, 4, 192) -> "m2ts" // Blu-ray, 4 bytes de relógio antes de cada pacote
        else -> null
    }

    /** Extensão detectada no fim do nome quando ele não tem uma de vídeo. O player e o Content-Type usam o nome. */
    fun named(name: String, h: ByteArray): String {
        if (NzbParser.isVideo(name)) return name
        val k = kind(h)?.takeIf { it != "rar" } ?: return name
        return "$name.$k"
    }

    private fun ByteArray.has(at: Int, vararg b: Int) = size >= at + b.size && b.indices.all { (this[at + it].toInt() and 0xFF) == b[it] }

    /** Byte de sincronia 0x47 no começo de 4 pacotes seguidos. Ao acaso isso sai uma vez em 4 bilhões. */
    private fun packets(h: ByteArray, first: Int, stride: Int) = h.size > first + 3 * stride && (0..3).all { h[first + it * stride] == 0x47.toByte() }
}
