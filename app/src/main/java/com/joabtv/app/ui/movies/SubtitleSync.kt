package com.joabtv.app.ui.movies

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Pista da legenda para o ajuste sozinho do som de outra fonte. As regras e as constantes são as mesmas do
// subsync.js das TVs e do computador, e o teste confere caso a caso que os dois respondem igual.
//
// O MKV guarda no índice (Cues) o horário de cada fala da legenda. A mesma fala está no vídeo e na outra fonte, e a
// diferença entre os dois horários é o atraso do som. index lê só o índice (dois ou três pedidos de rede) e find
// compara os horários. O texto da legenda não é lido e nada aparece na tela. Nada aqui depende do Android, por isso
// o teste roda na JVM. As contas usam Double do começo ao fim, como o JavaScript, para o resultado sair igual.
//
// fit usa o mesmo find para a legenda de fora (OpenSubtitles, addons e plugins). A régua é a legenda embutida do
// vídeo, que está no tempo dele, e a conta acha o atraso e a velocidade da legenda de fora.

/** Faixa de legenda de um MKV com o horário de cada fala, em segundos, crescente e sem repetição. */
class SubTrack(val number: Int, val codec: String, val lang: String, val name: String, val forced: Boolean, val times: DoubleArray)

/** Atraso achado pelas legendas. [delaySec] segue a regra da sincronia, positivo é som atrasado. */
data class SubGuess(val delaySec: Double, val z: Double, val gap: Double, val sure: Boolean, val exact: Boolean, val matched: Int)

/**
 * Resultado da conta da legenda de fora. [state] vale apply, same, noref ou none, e [why] diz o motivo do none (few,
 * short, budget, family, unsure ou big). [delaySec] é o horário no vídeo menos o horário na legenda de fora, e
 * [scale] o índice em [SubtitleSync.SCALES]. Em noref e none os números saem zerados.
 */
data class SubFit(val state: String, val why: String, val delaySec: Double, val scale: Int, val z: Double, val gap: Double, val exact: Boolean)

object SubtitleSync {
    /** Começo do arquivo, onde ficam SeekHead, Info e Tracks. */
    private const val HEAD = 262_144
    /** Primeiro pedido do índice. O resto vem num segundo pedido. */
    private const val CUES_FIRST = 1_048_576
    /** Índice maior que isso é arquivo corrompido ou feito para prender o aparelho. */
    private const val MAX_CUES = 16_777_216.0
    /** Tracks e Info buscados pela posição do SeekHead. */
    private const val MAX_HEADER = 8_388_608.0
    private const val MAX_TRACKS = 64
    private const val MAX_EVENTS = 30_000

    /** Maior atraso procurado, 3 min para cada lado, como no som. */
    private const val LAG = 180.0
    /** Casa do histograma, em segundos. */
    private const val BIN = 0.1
    /** Vizinhança do pico que não conta como segundo pico. */
    private const val EXCL = 1.0
    /** Trecho em volta do ponto que está tocando. */
    private const val LOCAL = 600.0
    /** Diferenças que entram na mediana do atraso. */
    private const val NEAR = 0.2
    /** Diferença de duas falas da mesma legenda. */
    private const val TIGHT = 0.03
    private const val MIN_EVENTS = 8
    private const val MIN_PEAK = 12
    private const val MAX_PAIRS = 16
    // Tetos de trabalho. Um filme de verdade dá uns 100 mil pares de falas por comparação e uns milhares em volta do
    // pico. Mais que isso é arquivo feito para prender o aparelho, e a conta para sem resposta.
    /** Diferenças numa comparação. */
    private const val MAX_DIFFS = 2_000_000
    /** Diferenças em volta do pico. */
    private const val MAX_NEAR = 200_000
    /** Diferenças somadas de todos os pares de um find. */
    private const val MAX_TOTAL = 6_000_000L

    /** Diferenças já contadas no find em andamento. */
    internal class Budget { var spent = 0L }

    private const val ID_EBML = 0x1A45DFA3L
    private const val ID_SEGMENT = 0x18538067L
    private const val ID_SEEKHEAD = 0x114D9B74L
    private const val ID_SEEK = 0x4DBBL
    private const val ID_SEEKID = 0x53ABL
    private const val ID_SEEKPOS = 0x53ACL
    private const val ID_INFO = 0x1549A966L
    private const val ID_SCALE = 0x2AD7B1L
    private const val ID_TRACKS = 0x1654AE6BL
    private const val ID_ENTRY = 0xAEL
    private const val ID_NUMBER = 0xD7L
    private const val ID_TYPE = 0x83L
    private const val ID_CODEC = 0x86L
    private const val ID_LANG = 0x22B59CL
    private const val ID_IETF = 0x22B59DL
    private const val ID_NAME = 0x536EL
    private const val ID_FORCED = 0x55AAL
    private const val ID_CUES = 0x1C53BB6BL
    private const val ID_POINT = 0xBBL
    private const val ID_TIME = 0xB3L
    private const val ID_POSITIONS = 0xB7L
    private const val ID_TRACK = 0xF7L
    private const val ID_CLUSTER = 0x1F43B675L

    // ── EBML ───────────────────────────────────────────────────────────────────
    private class Vint(val len: Int, val value: Double, val unknown: Boolean)

    /** Número de tamanho variável do EBML. [marker] mantém os bits de tamanho (é assim que o ID é lido). */
    private fun vint(b: ByteArray, o: Double, marker: Boolean): Vint? {
        if (o < 0 || o >= b.size) return null
        val at = o.toInt()
        val first = b[at].toInt() and 0xFF
        var len = 1
        var mask = 0x80
        while (len <= 8 && first and mask == 0) { len++; mask = mask shr 1 }
        if (len > 8 || at + len > b.size) return null
        var value = (if (marker) first else first and (mask - 1)).toDouble()
        var ones = first and (mask - 1) == mask - 1
        for (i in 1 until len) {
            val x = b[at + i].toInt() and 0xFF
            value = value * 256 + x
            if (x != 255) ones = false
        }
        return Vint(len, value, !marker && ones)
    }

    private fun uint(b: ByteArray, o: Int, n: Int): Double {
        var v = 0.0
        var i = 0
        while (i < n && i < 8) { v = v * 256 + (b[o + i].toInt() and 0xFF); i++ }
        return v
    }

    /** Texto curto (idioma, codec, nome). Byte fora do ASCII vira interrogação, o nome só serve para o registro. */
    private fun text(b: ByteArray, o: Int, n: Int): String {
        val s = StringBuilder()
        var i = 0
        while (i < n && i < 256) {
            val c = b[o + i].toInt() and 0xFF
            if (c == 0) break
            s.append(if (c < 128) c.toChar() else '?')
            i++
        }
        return s.toString()
    }

    /** Percorre os filhos de um elemento mestre que já está na memória. */
    private inline fun eachChild(b: ByteArray, s: Int, e: Int, cb: (id: Long, ds: Int, de: Int) -> Unit) {
        var o = s
        while (o < e) {
            val id = vint(b, o.toDouble(), true) ?: return
            val sz = vint(b, (o + id.len).toDouble(), false) ?: return
            val ds = o + id.len + sz.len
            val de = if (sz.unknown) e else min(ds + sz.value, e.toDouble()).toInt()
            cb(id.value.toLong(), ds, de)
            o = de
        }
    }

    // ── Índice ─────────────────────────────────────────────────────────────────
    private class RawTrack { var number = 0; var type = 0; var codec = ""; var lang = ""; var ietf = ""; var name = ""; var forced = false }
    private class Element(val id: Long, val b: ByteArray, val s: Int, val e: Int)

    /**
     * Faixas de legenda do MKV com o horário de cada fala. [read] devolve os bytes pedidos (menos no fim do arquivo).
     * Lista vazia quando o arquivo não é MKV, não tem legenda ou o índice não traz as falas.
     */
    suspend fun index(read: suspend (from: Long, len: Int) -> ByteArray): List<SubTrack> {
        val head = read(0, HEAD)
        val hdr = vint(head, 0.0, true) ?: return emptyList()
        val hsz = vint(head, hdr.len.toDouble(), false) ?: return emptyList()
        if (hdr.value.toLong() != ID_EBML) return emptyList()
        val seg = hdr.len + hsz.len + hsz.value
        val sid = vint(head, seg, true) ?: return emptyList()
        val ssz = vint(head, seg + sid.len, false) ?: return emptyList()
        if (sid.value.toLong() != ID_SEGMENT) return emptyList()
        val segStart = seg + sid.len + ssz.len
        var scale = 0.0
        var tracks: ArrayList<RawTrack>? = null
        val seeks = HashMap<Long, Double>()

        fun parseInfo(b: ByteArray, s: Int, e: Int) {
            scale = 1_000_000.0
            eachChild(b, s, e) { id, ds, de -> if (id == ID_SCALE) scale = uint(b, ds, de - ds).let { if (it == 0.0) 1_000_000.0 else it } }
        }
        fun parseTracks(b: ByteArray, s: Int, e: Int) {
            val list = ArrayList<RawTrack>()
            eachChild(b, s, e) { id, ds, de ->
                if (id == ID_ENTRY) {
                    val t = RawTrack()
                    eachChild(b, ds, de) { i2, s2, e2 ->
                        when (i2) {
                            ID_NUMBER -> t.number = uint(b, s2, e2 - s2).toInt()
                            ID_TYPE -> t.type = uint(b, s2, e2 - s2).toInt()
                            ID_CODEC -> t.codec = text(b, s2, e2 - s2)
                            ID_LANG -> t.lang = text(b, s2, e2 - s2)
                            ID_IETF -> t.ietf = text(b, s2, e2 - s2)
                            ID_NAME -> t.name = text(b, s2, e2 - s2)
                            ID_FORCED -> t.forced = uint(b, s2, e2 - s2) != 0.0
                        }
                    }
                    list.add(t)
                }
            }
            tracks = list
        }
        fun parseSeek(b: ByteArray, s: Int, e: Int) {
            eachChild(b, s, e) { id, ds, de ->
                if (id == ID_SEEK) {
                    var sid2 = 0.0
                    var pos = -1.0
                    eachChild(b, ds, de) { i2, s2, e2 ->
                        if (i2 == ID_SEEKID) sid2 = uint(b, s2, e2 - s2) else if (i2 == ID_SEEKPOS) pos = uint(b, s2, e2 - s2)
                    }
                    if (sid2 != 0.0 && pos >= 0 && !seeks.containsKey(sid2.toLong())) seeks[sid2.toLong()] = pos
                }
            }
        }
        /** Horários crus por número de faixa, só das faixas pedidas. */
        fun parseCues(b: ByteArray, s: Int, e: Int, want: Set<Int>): Map<Int, ArrayList<Double>> {
            val by = HashMap<Int, ArrayList<Double>>()
            val list = ArrayList<Int>()
            eachChild(b, s, e) { id, ds, de ->
                if (id == ID_POINT) {
                    var time = -1.0
                    list.clear()
                    eachChild(b, ds, de) { i2, s2, e2 ->
                        if (i2 == ID_TIME) time = uint(b, s2, e2 - s2)
                        else if (i2 == ID_POSITIONS) eachChild(b, s2, e2) { i3, s3, e3 -> if (i3 == ID_TRACK) list.add(uint(b, s3, e3 - s3).toInt()) }
                    }
                    if (time >= 0) for (n in list) {
                        if (n !in want) continue
                        val arr = by.getOrPut(n) { ArrayList() }
                        if (arr.size < MAX_EVENTS) arr.add(time)
                    }
                }
            }
            return by
        }
        /** Elemento inteiro que começa em [pos]. [first] é o tamanho do primeiro pedido, e o resto vem num segundo. */
        suspend fun element(pos: Double, maxSize: Double, first: Int): Element? {
            val b = read(pos.toLong(), first)
            val id = vint(b, 0.0, true) ?: return null
            val sz = vint(b, id.len.toDouble(), false) ?: return null
            if (sz.unknown || sz.value > maxSize) return null
            val hl = id.len + sz.len
            val need = (hl + sz.value).toInt()
            if (b.size >= need) return Element(id.value.toLong(), b, hl, need)
            val rest = read(pos.toLong() + b.size, need - b.size)
            if (b.size + rest.size < need) return null
            val all = ByteArray(need)
            System.arraycopy(b, 0, all, 0, b.size)
            System.arraycopy(rest, 0, all, b.size, need - b.size)
            return Element(id.value.toLong(), all, hl, need)
        }

        // Elementos do começo que couberem no que já foi lido. cuesIn é o índice quando ele mesmo vem no começo.
        var cuesIn: IntArray? = null
        var at = segStart
        var hops = 0
        while (hops < 64) {
            hops++
            val id = vint(head, at, true) ?: break
            val sz = vint(head, at + id.len, false) ?: break
            if (sz.unknown || id.value.toLong() == ID_CLUSTER) break
            val ds = at + id.len + sz.len
            val de = ds + sz.value
            if (de > head.size) break
            when (id.value.toLong()) {
                ID_SEEKHEAD -> parseSeek(head, ds.toInt(), de.toInt())
                ID_INFO -> parseInfo(head, ds.toInt(), de.toInt())
                ID_TRACKS -> parseTracks(head, ds.toInt(), de.toInt())
                ID_CUES -> cuesIn = intArrayOf(ds.toInt(), de.toInt())
            }
            at = de
        }

        if (tracks == null) seeks[ID_TRACKS]?.let { pos ->
            element(segStart + pos, MAX_HEADER, HEAD)?.let { el -> if (el.id == ID_TRACKS) parseTracks(el.b, el.s, el.e) }
        }
        if (scale == 0.0) seeks[ID_INFO]?.let { pos ->
            element(segStart + pos, MAX_HEADER, 65_536)?.let { el -> if (el.id == ID_INFO) parseInfo(el.b, el.s, el.e) }
        }
        val subs = tracks.orEmpty().filter { it.type == 17 && it.number > 0 }.take(MAX_TRACKS)
        // Sem faixa de legenda o índice nem é buscado.
        if (subs.isEmpty()) return emptyList()
        val want = subs.map { it.number }.toSet()
        val inHead = cuesIn
        val by = if (inHead != null) parseCues(head, inHead[0], inHead[1], want) else {
            val pos = seeks[ID_CUES] ?: return emptyList()
            val el = element(segStart + pos, MAX_CUES, CUES_FIRST)
            if (el != null && el.id == ID_CUES) parseCues(el.b, el.s, el.e, want) else return emptyList()
        }
        val k = (if (scale == 0.0) 1_000_000.0 else scale) / 1e9
        val out = ArrayList<SubTrack>()
        for (t in subs) {
            val raw = by[t.number]
            if (raw.isNullOrEmpty()) continue
            raw.sort()
            val times = ArrayList<Double>(raw.size)
            for (i in raw.indices) if (i == 0 || raw[i] != raw[i - 1]) times.add(raw[i] * k)
            out.add(SubTrack(t.number, t.codec, t.ietf.ifEmpty { t.lang.ifEmpty { "eng" } }.lowercase(), t.name, t.forced, times.toDoubleArray()))
        }
        return out
    }

    // ── Comparação ─────────────────────────────────────────────────────────────
    private fun median(sorted: DoubleArray): Double {
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
    }

    /** Primeiro índice de [list] com valor maior ou igual a [x]. */
    private fun lowerBound(list: DoubleArray, x: Double): Int {
        var lo = 0
        var hi = list.size
        while (lo < hi) { val mid = (lo + hi) ushr 1; if (list[mid] < x) lo = mid + 1 else hi = mid }
        return lo
    }

    private fun langKey(l: String): String = when (val k = l.lowercase().split('-', '_')[0]) {
        "por", "pob", "ptb" -> "pt"
        "eng" -> "en"
        "spa" -> "es"
        else -> k
    }

    /**
     * Atraso entre as falas [a] (vídeo) e [b] (outra fonte), as duas listas em segundos e crescentes. Null quando
     * não há falas perto o bastante para comparar.
     */
    internal fun score(a: DoubleArray, b: DoubleArray, budget: Budget? = null): SubGuess? {
        val nb = Math.round(2 * LAG / BIN).toInt() + 1
        val h = IntArray(nb)
        var lo = 0
        var pairs = 0
        for (i in a.indices) {
            while (lo < b.size && b[lo] < a[i] - LAG) lo++
            var j = lo
            while (j < b.size && b[j] <= a[i] + LAG) { h[Math.round((a[i] - b[j] + LAG) / BIN).toInt()]++; pairs++; j++ }
            if (pairs > MAX_DIFFS) { budget?.let { it.spent += pairs }; return null }
        }
        budget?.let { it.spent += pairs }
        if (pairs < MIN_EVENTS) return null
        // Nota de cada casa com as duas vizinhas, para o pico não se dividir entre duas casas.
        val w = IntArray(nb)
        var p = 0
        for (i in 0 until nb) {
            w[i] = h[i] + (if (i > 0) h[i - 1] else 0) + (if (i + 1 < nb) h[i + 1] else 0)
            if (w[i] > w[p]) p = i
        }
        val vals = DoubleArray(nb) { w[it].toDouble() }
        vals.sort()
        val med = median(vals)
        for (i in 0 until nb) vals[i] = abs(vals[i] - med)
        vals.sort()
        val mad = max(1.4826 * median(vals), 1.0)
        val excl = Math.round(EXCL / BIN).toInt()
        var second = 0
        for (i in 0 until nb) if (abs(i - p) > excl && w[i] > second) second = w[i]
        val z = (w[p] - med) / mad
        val gap = (w[p] - second) / mad
        val sure = z >= 10 && gap >= 4 && gap >= 0.1 * z && w[p] >= MIN_PEAK

        // Atraso fino pela mediana das diferenças em volta do pico.
        val d0 = p * BIN - LAG
        val near = ArrayList<Double>()
        lo = 0
        for (i in a.indices) {
            while (lo < b.size && b[lo] < a[i] - d0 - NEAR) lo++
            var j = lo
            while (j < b.size && b[j] <= a[i] - d0 + NEAR) { near.add(a[i] - b[j]); j++ }
            if (near.size > MAX_NEAR) return null
        }
        if (near.isEmpty()) return null
        var delay = median(near.toDoubleArray().also { it.sort() })

        // Falas do vídeo com uma fala da outra fonte no mesmo lugar. Muitas assim quer dizer a mesma legenda nos dois.
        val tight = ArrayList<Double>()
        lo = 0
        for (i in a.indices) {
            val want = a[i] - delay
            while (lo < b.size && b[lo] < want - TIGHT) lo++
            if (lo < b.size && b[lo] <= want + TIGHT) tight.add(a[i] - b[lo])
        }
        val from = max(a[0], b[0] + delay) - 1
        val to = min(a[a.size - 1], b[b.size - 1] + delay) + 1
        val na = lowerBound(a, to + 1e-9) - lowerBound(a, from)
        val nbv = lowerBound(b, to - delay + 1e-9) - lowerBound(b, from - delay)
        val exact = sure && tight.size >= 10 && tight.size >= 0.5 * min(na, nbv)
        if (exact) delay = median(tight.toDoubleArray().also { it.sort() })
        return SubGuess(Math.round(delay * 1000) / 1000.0, z, gap, sure, exact, tight.size)
    }

    /**
     * Um par de faixas. Primeiro só o trecho em volta do que está tocando, depois o filme inteiro. Com [local] fica só
     * o trecho (a régua inteira quando o trecho já cobre tudo), sem volta para o filme inteiro.
     */
    private fun pairGuess(a: DoubleArray, b: DoubleArray, around: Double?, budget: Budget, local: Boolean): SubGuess? {
        var g: SubGuess? = null
        if (around != null && around >= 0) {
            val lo = lowerBound(a, around - LOCAL)
            val hi = lowerBound(a, around + LOCAL)
            if (hi - lo >= MIN_EVENTS && hi - lo < a.size) g = score(a.copyOfRange(lo, hi), b, budget)
            else if (local && hi - lo == a.size) g = score(a, b, budget)
        }
        if (local) return g
        if (g?.sure != true) g = score(a, b, budget) ?: g
        return g
    }

    private fun rank(g: SubGuess) = if (g.exact) 2 else if (g.sure) 1 else 0

    private class TrackPair(val a: DoubleArray, val b: DoubleArray, val same: Int, val n: Int, val order: Int)

    /**
     * Atraso do som pelas legendas. [main] e [ext] são as faixas do vídeo e da outra fonte ([index]), [around] é o
     * ponto do vídeo que está tocando, em segundos. Null quando não há o que comparar.
     */
    fun find(main: List<SubTrack>, ext: List<SubTrack>, around: Double?): SubGuess? = findIn(main, ext, around, Budget(), false)

    /**
     * O find com o gasto anotado em [budget], que a conta da legenda de fora soma depois de cada chamada. Com [local]
     * olha só o trecho em volta do ponto, como o passo C pede.
     */
    private fun findIn(main: List<SubTrack>, ext: List<SubTrack>, around: Double?, budget: Budget, local: Boolean): SubGuess? {
        val pairs = ArrayList<TrackPair>()
        for (m in main) for (e in ext) {
            if (m.times.size < MIN_EVENTS || e.times.size < MIN_EVENTS) continue
            val lang = langKey(m.lang)
            pairs.add(TrackPair(m.times, e.times, if (lang.isNotEmpty() && lang == langKey(e.lang)) 1 else 0, min(m.times.size, e.times.size), pairs.size))
        }
        pairs.sortWith(compareByDescending<TrackPair> { it.same }.thenByDescending { it.n }.thenBy { it.order })
        var best: SubGuess? = null
        for (i in 0 until min(pairs.size, MAX_PAIRS)) {
            if (budget.spent > MAX_TOTAL) break
            val g = pairGuess(pairs[i].a, pairs[i].b, around, budget, local)
            val b = best
            if (g != null && (b == null || rank(g) > rank(b) || (rank(g) == rank(b) && g.z > b.z))) best = g
            if (best?.exact == true) break
        }
        return best
    }

    // ── Legenda de fora (fit) ──────────────────────────────────────────────────
    /** Menos falas na legenda de fora não dá conta. */
    private const val MIN_EXT = 100
    /** Teto de falas da legenda de fora. */
    private const val MAX_EXT = 30_000
    /** Menos falas na faixa do vídeo não serve de régua. */
    private const val MIN_REF = 100
    /** A régua precisa ter 40% das falas da legenda de fora. */
    private const val REF_SHARE = 0.4
    private const val MAX_REFS = 3
    /** Diferença até isso não mexe. */
    private const val SAME = 0.2
    /** Atraso acima disso pede régua mais dura. */
    private const val BIG = 30.0
    private const val BIG_Z = 15.0
    private const val BIG_GAP = 6.0
    /** Diferenças somadas de todas as chamadas do find de uma conta. */
    private const val FIT_TOTAL = 6_000_000L

    /** Velocidade em fração exata. A família junta as que vêm da mesma troca de quadros por segundo. */
    class Scale(val num: Int, val den: Int, val family: Int)

    val SCALES = listOf(
        Scale(1, 1, 0), Scale(24000, 23976, 0), Scale(23976, 24000, 0),
        Scale(25, 24, 1), Scale(25000, 23976, 1),
        Scale(24, 25, 2), Scale(23976, 25000, 2),
    )

    // Faixa que não serve de régua. O index troca cada byte fora do ASCII por interrogação, e o ç e o ú têm dois.
    private val BAD_NAME = Regex("forc|for.{1,2}ad|sign|placa|letreiro|song|m.{1,2}sica|music|karaok|coment|comment", RegexOption.IGNORE_CASE)

    fun ratio(k: Int): Double = SCALES.getOrElse(k) { SCALES[0] }.let { it.num.toDouble() / it.den }

    /** Começos em ms na velocidade [k], em segundos. A ordem da conta é a do JavaScript, para sair igual. */
    internal fun scaled(ms: LongArray, k: Int): DoubleArray {
        val s = SCALES.getOrElse(k) { SCALES[0] }
        return DoubleArray(ms.size) { Math.round(ms[it].toDouble() * s.num / s.den) / 1000.0 }
    }

    private fun verdict(state: String, why: String) = SubFit(state, why, 0.0, 0, 0.0, 0.0, false)

    /**
     * Atraso e velocidade da legenda de fora, com a legenda do próprio vídeo como régua. [tracks] são as faixas do
     * vídeo ([index]), [extMs] os começos das falas da legenda de fora em ms, [around] o ponto que está tocando em
     * segundos, [curDelay] e [curScale] o atraso e a escala em uso. Conta pesada, quem chama roda em Dispatchers.Default.
     */
    fun fit(tracks: List<SubTrack>, extMs: LongArray, lang: String, around: Double?, curDelay: Double, curScale: Int): SubFit {
        // ASS vem fora de ordem e com começo repetido.
        val ext = extMs.filter { it >= 0 }.sorted().distinct().take(MAX_EXT).toLongArray()
        if (ext.size < MIN_EXT) return verdict("none", "few")
        val cand = tracks.filter { it.times.size >= MIN_REF && !it.forced && !BAD_NAME.containsMatchIn(it.name) }
        if (cand.isEmpty()) return verdict("noref", "")
        val key = langKey(lang)
        // Ordenação estável, então no empate fica a ordem do índice.
        val refs = cand.filter { it.times.size >= REF_SHARE * ext.size }
            .sortedWith(compareByDescending<SubTrack> { if (key.isNotEmpty() && langKey(it.lang) == key) 1 else 0 }.thenByDescending { it.times.size })
            .take(MAX_REFS)
        // Legenda própria curta demais para comparar. A tela não pode dizer que o vídeo não tem.
        if (refs.isEmpty()) return verdict("none", "short")
        val cur = if (curScale in SCALES.indices) curScale else 0

        var total = 0L
        var best: SubGuess? = null
        var bestK = 0
        val fams = HashSet<Int>()
        /** Uma chamada do find, com o gasto somado logo depois. */
        fun call(k: Int, at: Double?, local: Boolean): SubGuess? {
            val budget = Budget()
            val g = findIn(refs, listOf(SubTrack(0, "", lang, "", false, scaled(ext, k))), at, budget, local)
            total += budget.spent
            return g
        }
        // Passo A no filme inteiro ou passo C só no trecho do ponto que toca (o filme inteiro já não deu nada no passo
        // A). Família marcada por resultado seguro, vale o maior z. False quando o orçamento estoura.
        fun pass(at: Double?, whole: Boolean): Boolean {
            for (k in SCALES.indices) {
                val g = call(k, at, !whole)
                if (total > FIT_TOTAL) return false
                if (g != null && g.sure) {
                    fams.add(SCALES[k].family)
                    val b = best
                    if (b == null || g.z > b.z) { best = g; bestK = k }
                }
                if (whole && k == 0 && g?.exact == true) break
            }
            return true
        }
        /** Trava de atraso grande e tolerância nas duas pontas, que pega também a diferença de velocidade. */
        fun finish(g: SubGuess, k: Int): SubFit {
            if (abs(g.delaySec) > BIG && !(g.z >= BIG_Z && g.gap >= BIG_GAP)) return verdict("none", "big")
            val r = ratio(k)
            val rc = ratio(cur)
            val t0 = ext[0] / 1000.0
            val t1 = ext[ext.size - 1] / 1000.0
            val dev = max(abs(r * t0 + g.delaySec - (rc * t0 + curDelay)), abs(r * t1 + g.delaySec - (rc * t1 + curDelay)))
            return SubFit(if (dev <= SAME) "same" else "apply", "", g.delaySec, k, g.z, g.gap, g.exact)
        }

        if (!pass(null, true)) return verdict("none", "budget")
        if (fams.size > 1) return verdict("none", "family")
        if (best != null) {
            // Passo B, a melhor escala do filme inteiro conferida no ponto que toca.
            val g = call(bestK, around, false)
            if (total > FIT_TOTAL) return verdict("none", "budget")
            return if (g != null && g.sure) finish(g, bestK) else verdict("none", "unsure")
        }
        // Passo C, quando o filme inteiro não deu nada.
        if (!pass(around, false)) return verdict("none", "budget")
        if (fams.size > 1) return verdict("none", "family")
        val b = best ?: return verdict("none", "unsure")
        return finish(b, bestK)
    }
}
