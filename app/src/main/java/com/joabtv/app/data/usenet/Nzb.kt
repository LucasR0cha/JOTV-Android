package com.joabtv.app.data.usenet

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

/** Um artigo do NZB. [bytes] é o tamanho codificado (yEnc), não o do arquivo final. */
data class NzbSegment(val number: Int, val bytes: Long, val messageId: String)

data class NzbFile(val subject: String, val name: String, val groups: List<String>, val segments: List<NzbSegment>) {
    val bytes: Long get() = segments.sumOf { it.bytes }
}

/** O que dá para tocar de um NZB. Um vídeo solto, um conjunto de volumes RAR já em ordem ou um vídeo cortado em partes. */
sealed class NzbPick {
    data class Direct(val file: NzbFile) : NzbPick()
    data class Rar(val volumes: List<NzbFile>) : NzbPick()
    /** Vídeo cortado sem arquivo compactado (Filme.mkv.001, .002). [name] é o nome sem o número. */
    data class Split(val name: String, val parts: List<NzbFile>) : NzbPick()
}

/** Episódio pedido, para pacote de temporada abrir o arquivo certo. [season] nulo aceita qualquer temporada. */
data class EpisodeWant(val season: Int?, val episode: Int)

/** O episódio pedido não está no lançamento, ou os nomes não deixam saber qual arquivo é ele. */
class EpisodeNotFoundException(episode: Int, videos: Int) :
    UsenetException("Não achei o episódio $episode neste lançamento ($videos ${if (videos == 1) "vídeo" else "vídeos"})")

/** Um vídeo do lançamento na hora da escolha. [kind] é direct, rar, split ou entry (arquivo de dentro do RAR). */
class Playable<T>(val kind: String, val name: String, val bytes: Long, val item: T)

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
        val open = subject.indexOf('"')
        val close = if (open < 0) -1 else subject.indexOf('"', open + 1)
        if (close > open + 1) subject.substring(open + 1, close).trim().takeIf { it.isNotEmpty() }?.let { return it }
        // Palavra por palavra, como nos outros motores. Expressão regular levaria minutos num assunto gigante sem espaço.
        return subject.splitToSequence(' ', '\t', '\r', '\n').firstOrNull { w ->
            val e = w.substringAfterLast('.', "")
            '"' !in w && w.lastIndexOf('.') > 0 && e.length in 2..4 && e.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }
        } ?: subject.trim()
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
     * Episódios que o nome diz ter, como pares (temporada, episódio). Lê S01E02, S01E02E03, S01E02-E04, S01E02-04 e 1x02.
     * Varredura à mão, a mesma nos outros motores (contrato em docs/superpowers/specs, Usenet de 03/12/2026).
     */
    fun episodesOf(name: String): List<Pair<Int, Int>> {
        val s = name.lowercase()
        val n = s.length
        val out = ArrayList<Pair<Int, Int>>()
        fun digit(k: Int) = k < n && s[k] in '0'..'9'
        fun alnum(k: Int) = s[k] in '0'..'9' || s[k] in 'a'..'z'
        fun sep(k: Int) = k < n && (s[k] == ' ' || s[k] == '.' || s[k] == '_' || s[k] == '-')
        fun at(k: Int) = if (k < n) s[k] else '\u0000'
        /** Fim dos dígitos que começam em k, com no máximo max. */
        fun digits(k: Int, max: Int): Int { var e = k; while (e - k < max && digit(e)) e++; return e }
        var i = 0
        while (i < n) {
            if (i > 0 && alnum(i - 1)) { i++; continue }
            if (s[i] == 's') {
                val a = digits(i + 1, 4)
                var b = a
                if (a == i + 1) { i++; continue }
                while (sep(b)) b++
                if (at(b) != 'e') { i++; continue }
                var k = digits(b + 1, 4)
                if (k == b + 1 || digit(k)) { i++; continue }
                val season = s.substring(i + 1, a).toInt()
                var ep = s.substring(b + 1, k).toInt()
                out += season to ep
                while (true) {
                    // E03 colado ou depois de um separador que não seja o hífen.
                    var j = if (sep(k) && s[k] != '-') k + 1 else k
                    if (at(j) == 'e') {
                        val e2 = digits(j + 1, 4)
                        if (e2 == j + 1 || digit(e2)) break
                        ep = s.substring(j + 1, e2).toInt()
                        out += season to ep
                        k = e2
                        continue
                    }
                    // Faixa, -E04 ou -04. O número tem de fechar em separador ou no fim, para -720p e -10bit não virarem episódio.
                    if (at(k) != '-') break
                    j = if (at(k + 1) == 'e') k + 2 else k + 1
                    val e2 = digits(j, 3)
                    if (e2 == j || (e2 < n && !sep(e2))) break
                    val last = s.substring(j, e2).toInt()
                    if (last <= ep || last - ep > 60) break
                    while (ep < last) out += season to ++ep
                    k = e2
                }
                i = k
            } else if (digit(i)) {
                val x = digits(i, 2)
                if (at(x) != 'x') { i = digits(i, 12); continue }
                val y = digits(x + 1, 3)
                if (y - x - 1 >= 2 && !digit(y)) out += s.substring(i, x).toInt() to s.substring(x + 1, y).toInt()
                i = y
            } else i++
        }
        return out
    }

    private fun hasEpisode(name: String, want: EpisodeWant) =
        episodesOf(name).any { it.second == want.episode && (want.season == null || it.first == want.season) }

    /** O maior. No empate fica o primeiro tipo da lista (vídeo solto antes de conjunto) e, dentro do tipo, o último. */
    private fun <T> biggestOf(list: List<Playable<T>>): Playable<T> {
        var best = list[0]
        for (p in list) if (p.bytes > best.bytes || (p.bytes == best.bytes && p.kind == best.kind)) best = p
        return best
    }

    /**
     * Entre os vídeos do lançamento, o do episódio pedido. Sem episódio pedido vale o maior. Nome com outro episódio nunca
     * toca no lugar do pedido, para pacote de temporada não abrir o episódio errado. Sem marca nenhuma vale o vídeo que
     * está sozinho ou que domina (o episódio e os extras).
     */
    fun <T> choose(list: List<Playable<T>>, want: EpisodeWant?): Playable<T> {
        if (want == null || want.episode <= 0) return biggestOf(list)
        val hits = list.filter { hasEpisode(it.name, want) }
        if (hits.isNotEmpty()) return biggestOf(hits)
        if (list.none { episodesOf(it.name).isNotEmpty() }) {
            val top = biggestOf(list)
            val second = list.filter { it !== top }.maxOfOrNull { it.bytes } ?: 0L
            if (top.bytes >= 2 * second) return top
        }
        throw EpisodeNotFoundException(want.episode, list.size)
    }

    private fun isSample(name: String) = name.contains("sample", true)

    private val SPLIT = Regex("""^(.+)\.(\d{3})$""")

    /** "Filme.mkv.001" vira ("Filme.mkv", 1), quando o nome sem o número é de vídeo (vídeo cortado sem arquivo compactado). */
    fun splitOf(name: String): Pair<String, Int>? =
        SPLIT.find(name)?.let { m -> m.groupValues[1].takeIf(::isVideo)?.let { it to m.groupValues[2].toInt() } }

    /**
     * Escolhe o que tocar. Sem episódio pedido vale o maior entre o vídeo solto e os conjuntos, assim a amostra (sample)
     * perde para o lançamento inteiro. Com episódio vale o do nome. par2, nfo, sfv e o resto ficam de fora.
     */
    fun pick(files: List<NzbFile>, want: EpisodeWant? = null): NzbPick =
        pickByName(files, want) ?: throw UsenetException("Nenhum vídeo neste NZB")

    /** Igual ao [pick], mas sem nome de vídeo nem de conjunto devolve null. Aí o motor olha o conteúdo (NZB ofuscado). */
    fun pickByName(files: List<NzbFile>, want: EpisodeWant? = null): NzbPick? {
        val list = ArrayList<Playable<NzbPick>>()
        val sets = LinkedHashMap<String, MutableList<NzbFile>>()
        val splits = LinkedHashMap<String, MutableList<NzbFile>>()
        for (f in files) {
            val sp = splitOf(f.name)
            when {
                sp != null -> splits.getOrPut(sp.first.lowercase()) { ArrayList() } += f
                isRarVolume(f.name) -> sets.getOrPut(rarBase(f.name)) { ArrayList() } += f
                isVideo(f.name) -> list += Playable("direct", f.name, f.bytes, NzbPick.Direct(f))
            }
        }
        sets.forEach { (base, set) ->
            val volumes = set.sortedBy { volumeOrder(it.name) }
            list += Playable("rar", base, volumes.sumOf { it.bytes }, NzbPick.Rar(volumes))
        }
        splits.values.forEach { set ->
            val parts = set.sortedBy { splitOf(it.name)!!.second }
            val name = splitOf(parts[0].name)!!.first
            list += Playable("split", name, parts.sumOf { it.bytes }, NzbPick.Split(name, parts))
        }
        if (list.isEmpty()) return null
        val real = list.filter { !isSample(it.name) }
        return choose(real.ifEmpty { list }, want).item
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
