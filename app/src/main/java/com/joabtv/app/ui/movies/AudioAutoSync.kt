package com.joabtv.app.ui.movies

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

// Ajuste sozinho do som de outra fonte. Enquanto o ajuste ouve, cada tocador guarda um histórico curto da energia do som
// em três faixas, um quadro a cada 10 ms do tempo da mídia. O estimador acha em que ponto do vídeo
// o som da outra fonte casa melhor. A fala muda (dublagem contra original), então as faixas evitam
// a da voz (até 150 Hz, de 2 a 5 kHz e acima de 5 kHz) e o centro do 5.1 fica de fora. O que entra
// na conta é o começo de cada batida e efeito (subida da energia), que não depende de ganho,
// codificação, taxa nem canais. Nada aqui depende do Android, por isso o teste roda na JVM.

/** Quadros por segundo do histórico. */
internal const val SYNC_FPS = 100
// Teto de propósito. Os tamanhos cabem numa FFT de 65536 pontos (cerca de 1 s por tentativa numa TV box
// fraca). Corte maior que 3 min, ou som adiantado mais de 1 min e 45 s, pede FFT maior ou busca grossa antes.
/** Histórico do vídeo, 8 min. */
internal const val MAIN_SYNC_FRAMES = 48_000
/** Histórico da outra fonte, 2 min. É o molde procurado no vídeo. */
internal const val EXT_SYNC_FRAMES = 12_000
/** Maior atraso procurado, 3 min para cada lado. */
private const val MAX_LAG = 18_000
/** Trecho em comum mínimo para um atraso valer (15 s). */
private const val MIN_OVERLAP = 1_500
/** Trecho em comum mínimo para um atraso contar como concorrente do melhor (5 s). */
private const val PARTIAL = 500
/** Vizinhança do pico que não conta como segundo pico (0,3 s). */
private const val EXCL = 30
/** Com a pista da legenda, o pico só é procurado a até 2 s dela. */
private const val NEAR_SPAN = 200
/** E o trecho em comum mínimo cai para 8 s. */
private const val NEAR_OVERLAP = 800
private const val BANDS = 3

/**
 * Histórico curto da energia do som de um tocador, por quadro do tempo da mídia. O tocador
 * escreve na thread dele e o estimador lê uma cópia. Quadro tocado de novo (voltar 5 s) vale o
 * mais novo, e o que não tocou fica de fora.
 */
class SyncEnvelope(private val capacity: Int) {
    private val idx = IntArray(capacity)
    private val v = FloatArray(capacity * BANDS)
    private var size = 0
    private var head = 0

    /** Por que não dá para ouvir este tocador (som que vai direto ao receptor), ou null. */
    @Volatile var blocked: String? = null

    /** O ajuste sozinho está ouvindo. Fora disso o tocador não mede nada e o som passa direto, sem custo. */
    @Volatile var listening = false

    /**
     * O ajuste sozinho pediu PCM. O ouvido recusa som codificado, e o tocador que reabrir o som usa o decodificador do
     * aparelho no lugar de mandar direto ao receptor.
     */
    @Volatile var wantPcm = false

    /** Quem cuida do som deste tocador agora (o som de outra fonte em uso). O que já saiu não religa a faixa por cima. */
    @Volatile var owner: Any? = null

    @Synchronized fun put(frame: Int, a: Float, b: Float, c: Float) {
        idx[head] = frame
        v[head * BANDS] = a; v[head * BANDS + 1] = b; v[head * BANDS + 2] = c
        head = (head + 1) % capacity
        if (size < capacity) size++
    }

    @Synchronized fun clear() { size = 0; head = 0 }

    /** Último quadro gravado, ou null sem nada. */
    @Synchronized fun last(): Int? = if (size == 0) null else idx[(head - 1 + capacity) % capacity]

    /** Cópia densa dos quadros entre [from] e [to], cortada ao que existe. Null sem nada no trecho. */
    @Synchronized internal fun window(from: Int, to: Int): Frames? {
        var lo = Int.MAX_VALUE; var hi = Int.MIN_VALUE
        val first = (head - size + capacity) % capacity
        for (k in 0 until size) {
            val f = idx[(first + k) % capacity]
            if (f in from..to) { lo = min(lo, f); hi = max(hi, f) }
        }
        if (lo > hi) return null
        val n = hi - lo + 1
        val out = Frames(lo, FloatArray(n * BANDS), BooleanArray(n))
        // Na ordem em que foram gravados, então o mais novo vence.
        for (k in 0 until size) {
            val p = (first + k) % capacity
            val f = idx[p]
            if (f < lo || f > hi) continue
            val i = f - lo
            out.mask[i] = true
            for (b in 0 until BANDS) out.v[i * BANDS + b] = v[p * BANDS + b]
        }
        return out
    }
}

/** Trecho denso do histórico. [v] tem três valores por quadro e [mask] diz quais quadros existem. */
internal class Frames(val start: Int, val v: FloatArray, val mask: BooleanArray) {
    val size get() = mask.size
}

/** Filtro de segunda ordem (receitas do RBJ). */
private class Biquad {
    private var b0 = 0.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun set(highPass: Boolean, f0: Double, rate: Int) {
        val w = 2 * PI * f0 / rate
        val al = sin(w) / (2 * 0.7071)
        val c = cos(w)
        val a0 = 1 + al
        if (highPass) { b0 = (1 + c) / 2; b1 = -(1 + c) } else { b0 = (1 - c) / 2; b1 = 1 - c }
        b2 = b0
        b0 /= a0; b1 /= a0; b2 /= a0; a1 = -2 * c / a0; a2 = (1 - al) / a0
        clear()
    }

    fun clear() { x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0 }

    fun run(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }
}

/**
 * Mede a energia por faixa do PCM que o tocador decodifica e grava em [env]. [feed] recebe cada
 * pedaço com o tempo de mídia do primeiro quadro de som. Pedaço que continua o anterior (até 200 ms
 * de diferença, como o próprio tocador faz) segue a contagem de amostras, e salto maior recomeça.
 */
class EnvelopeMeter(private val env: SyncEnvelope) {
    private var rate = 0
    private var channels = 0
    private var bytes = 0
    private var isFloat = false
    private var center = -1
    private val lo = Biquad()
    private val m1 = Biquad()
    private val m2 = Biquad()
    private val hi = Biquad()
    private var next = Long.MIN_VALUE // próxima amostra esperada
    private var frame = 0
    private var boundary = 0L
    private var e0 = 0.0; private var e1 = 0.0; private var e2 = 0.0
    private var count = 0
    private var warm = true

    /** [bytes] por amostra (2, 3 ou 4), [isFloat] para PCM em ponto flutuante, [center] o canal da voz no 5.1 (ou -1). */
    fun configure(rate: Int, channels: Int, bytes: Int, isFloat: Boolean, center: Int) {
        this.rate = rate; this.channels = channels; this.bytes = bytes; this.isFloat = isFloat
        this.center = if (channels >= 6) center else -1
        lo.set(false, 150.0, rate); m1.set(true, 2000.0, rate); m2.set(false, 5000.0, rate); hi.set(true, 5000.0, rate)
        reset()
    }

    /** Desliga até o próximo [configure]. */
    fun off() { rate = 0 }

    /** Pulo ou troca de trilha. O próximo pedaço começa do zero. */
    fun reset() {
        next = Long.MIN_VALUE
        lastBuf = null
        lo.clear(); m1.clear(); m2.clear(); hi.clear()
    }

    private var lastBuf: ByteBuffer? = null
    private var lastUs = 0L

    /** O tocador manda de novo o mesmo pedaço enquanto a saída está cheia. Só a primeira vez conta. */
    fun feed(buf: ByteBuffer, mediaUs: Long) {
        if (buf === lastBuf && mediaUs == lastUs) return
        lastBuf = buf; lastUs = mediaUs
        if (rate <= 0 || mediaUs < 0 || mediaUs > 86_400_000_000L) return
        val step = bytes * channels
        val n = (buf.limit() - buf.position()) / step
        if (n <= 0) return
        val start = mediaUs * rate / 1_000_000
        if (next == Long.MIN_VALUE || abs(start - next) > rate / 5) {
            // Começo novo. O quadro pela metade fica de fora e o primeiro serve para o filtro assentar.
            lo.clear(); m1.clear(); m2.clear(); hi.clear()
            next = start
            frame = (start * SYNC_FPS / rate).toInt()
            boundary = ((frame + 1).toLong() * rate + SYNC_FPS - 1) / SYNC_FPS
            e0 = 0.0; e1 = 0.0; e2 = 0.0; count = 0
            warm = true
        }
        val b = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        var p = b.position()
        val used = if (center >= 0) channels - 1 else channels
        for (k in 0 until n) {
            var s = 0.0
            for (c in 0 until channels) {
                if (c != center) s += sample(b, p + c * bytes)
            }
            p += step
            s /= used
            val l = lo.run(s)
            val m = m2.run(m1.run(s))
            val h = hi.run(s)
            if (next >= boundary) {
                if (!warm && count > 0) {
                    env.put(frame, ln(e0 / count + 1e-10).toFloat(), ln(e1 / count + 1e-10).toFloat(), ln(e2 / count + 1e-10).toFloat())
                }
                warm = false
                frame++
                boundary = ((frame + 1).toLong() * rate + SYNC_FPS - 1) / SYNC_FPS
                e0 = 0.0; e1 = 0.0; e2 = 0.0; count = 0
            }
            e0 += l * l; e1 += m * m; e2 += h * h; count++
            next++
        }
    }

    private fun sample(b: ByteBuffer, at: Int): Double = when {
        isFloat -> b.getFloat(at).toDouble()
        bytes == 2 -> b.getShort(at) / 32768.0
        bytes == 3 -> ((b.get(at).toInt() and 0xFF) or ((b.get(at + 1).toInt() and 0xFF) shl 8) or (b.get(at + 2).toInt() shl 16)) / 8388608.0
        else -> b.getInt(at) / 2147483648.0
    }
}

/** Atraso achado. [delaySec] segue a regra da sincronia, positivo é som atrasado. */
data class SyncGuess(val delaySec: Double, val z: Double, val gap: Double) {
    /** Pico alto, bem acima do segundo melhor e destacado (música em loop dá picos parecidos a cada compasso). */
    val sure: Boolean get() = z >= 10 && gap >= 4 && gap >= 0.1 * z
}

/**
 * Procura o som da outra fonte no do vídeo por correlação cruzada normalizada, feita com FFT. A
 * nota do atraso pesa pelo trecho em comum, para um encaixe curto não vencer um longo. As listas
 * da FFT ficam guardadas entre uma tentativa e outra.
 */
class AudioDelayFinder {
    private var re = DoubleArray(0); private var im = DoubleArray(0)
    private var xr = DoubleArray(0); private var xi = DoubleArray(0)
    private var yr = DoubleArray(0); private var yi = DoubleArray(0)

    /**
     * Atraso entre o que já tocou de [ext] e de [main], ou null sem histórico que dê para comparar. [near] é a pista
     * da legenda (SubtitleSync), o atraso em segundos em volta do qual o pico é procurado. Sem ela vale a busca inteira.
     */
    fun find(main: SyncEnvelope, ext: SyncEnvelope, near: Double? = null): SyncGuess? {
        val last = ext.last() ?: return null
        val e = ext.window(last - EXT_SYNC_FRAMES + 1, last) ?: return null
        val m = main.window(e.start - MAX_LAG, last + MAX_LAG) ?: return null
        return find(m, e, near)
    }

    internal fun find(main: Frames, ext: Frames, near: Double? = null): SyncGuess? {
        val (x, mx) = flux(ext)
        val (y, my) = flux(main)
        val tx = ext.size; val ty = main.size
        val len = tx + ty - 1
        var n = 1
        while (n < len) n = n shl 1
        if (re.size != n) {
            re = DoubleArray(n); im = DoubleArray(n); xr = DoubleArray(n); xi = DoubleArray(n); yr = DoubleArray(n); yi = DoubleArray(n)
        }
        // Soma das três faixas numa conta só.
        re.fill(0.0); im.fill(0.0)
        for (b in 0 until BANDS) {
            load(xr, xi, tx) { x[it * BANDS + b] }
            load(yr, yi, ty) { y[it * BANDS + b] }
            fft(xr, xi, false); fft(yr, yi, false)
            for (i in 0 until n) {
                re[i] += xr[i] * yr[i] + xi[i] * yi[i]
                im[i] += xr[i] * yi[i] - xi[i] * yr[i]
            }
        }
        val num = lags(tx, ty)
        load(xr, xi, tx) { if (mx[it]) 1.0 else 0.0 }; fft(xr, xi, false)
        load(yr, yi, ty) { if (my[it]) 1.0 else 0.0 }; fft(yr, yi, false)
        cross(xr, xi, yr, yi)
        val cnt = lags(tx, ty)
        load(re, im, tx) { var s = 0.0; for (b in 0 until BANDS) s += x[it * BANDS + b] * x[it * BANDS + b]; s }; fft(re, im, false)
        cross(re, im, yr, yi)
        val sx2 = lags(tx, ty)
        load(re, im, ty) { var s = 0.0; for (b in 0 until BANDS) s += y[it * BANDS + b] * y[it * BANDS + b]; s }; fft(re, im, false)
        cross(xr, xi, re, im)
        val sy2 = lags(tx, ty)

        var cmax = 1.0
        for (c in cnt) cmax = max(cmax, c)
        val score = DoubleArray(len)
        val valid = BooleanArray(len)
        val loose = BooleanArray(len)
        var nValid = 0
        // Com a pista, só os atrasos a até NEAR_SPAN dela disputam o pico e o segundo pico. j0 é o atraso da pista.
        val hinted = near != null && near.isFinite()
        val overlap = if (hinted) NEAR_OVERLAP else MIN_OVERLAP
        val j0 = if (hinted) Math.round(near!! * SYNC_FPS).toInt() - (main.start - ext.start) + (tx - 1) else 0
        fun inside(q: Int) = !hinted || abs(q - j0) <= NEAR_SPAN
        for (j in 0 until len) {
            loose[j] = cnt[j] >= PARTIAL - 0.5
            valid[j] = cnt[j] >= overlap - 0.5
            if (valid[j]) nValid++
            if (loose[j]) score[j] = num[j] / sqrt(max(sx2[j] * sy2[j], 1e-12)) * sqrt(max(cnt[j], 0.0) / cmax)
        }
        if (nValid < 3 * EXCL) return null
        val vals = DoubleArray(nValid)
        var p = -1
        run {
            var k = 0
            for (j in 0 until len) if (valid[j]) {
                vals[k++] = score[j]
                if (inside(j) && (p < 0 || score[j] > score[p])) p = j
            }
        }
        if (p < 0) return null
        vals.sort()
        val med = median(vals)
        for (i in vals.indices) vals[i] = abs(vals[i] - med)
        vals.sort()
        val mad = median(vals) * 1.4826 + 1e-9
        var frac = 0.0
        if (p in 1 until len - 1 && valid[p - 1] && valid[p + 1]) {
            val a = score[p - 1]; val b = score[p]; val c = score[p + 1]
            val den = a - 2 * b + c
            if (den < 0) frac = (0.5 * (a - c) / den).coerceIn(-0.5, 0.5)
        }
        var second = -9.0
        for (j in 0 until len) if (loose[j] && inside(j) && abs(j - p) > EXCL && score[j] > second) second = score[j]
        // Quadro i da outra fonte casa com o quadro i+k do vídeo, com k = j-(tx-1).
        val k = p - (tx - 1) + frac
        val delay = (main.start + k - ext.start) / SYNC_FPS
        return SyncGuess(delay, (score[p] - med) / mad, (score[p] - second) / mad)
    }

    /** Lê a correlação de cada atraso k, de -(tx-1) a ty-1, depois de desfazer a FFT de [re]. */
    private fun lags(tx: Int, ty: Int): DoubleArray {
        fft(re, im, true)
        val n = re.size
        val out = DoubleArray(tx + ty - 1)
        for (j in out.indices) out[j] = re[(j - (tx - 1) + n) % n]
        return out
    }

    /** [re] e [im] recebem conj(a) vezes b. */
    private fun cross(ar: DoubleArray, ai: DoubleArray, br: DoubleArray, bi: DoubleArray) {
        for (i in re.indices) {
            val r = ar[i] * br[i] + ai[i] * bi[i]
            val m = ar[i] * bi[i] - ai[i] * br[i]
            re[i] = r; im[i] = m
        }
    }

    private inline fun load(r: DoubleArray, i: DoubleArray, count: Int, f: (Int) -> Double) {
        for (k in r.indices) { r[k] = if (k < count) f(k) else 0.0; i[k] = 0.0 }
    }
}

private fun median(sorted: DoubleArray): Double {
    val n = sorted.size
    return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2
}

/** Subida da energia de um quadro para o outro, por faixa, em desvios padrão. Quadro sem o anterior fica zero. */
private fun flux(f: Frames): Pair<DoubleArray, BooleanArray> {
    val n = f.size
    val out = DoubleArray(n * BANDS)
    val ok = BooleanArray(n)
    var cnt = 0
    for (i in 1 until n) if (f.mask[i] && f.mask[i - 1]) {
        ok[i] = true; cnt++
        for (b in 0 until BANDS) out[i * BANDS + b] = max(0.0, (f.v[i * BANDS + b] - f.v[(i - 1) * BANDS + b]).toDouble())
    }
    if (cnt < 2) return out to ok
    for (b in 0 until BANDS) {
        var s = 0.0; var s2 = 0.0
        for (i in 0 until n) if (ok[i]) { val q = out[i * BANDS + b]; s += q; s2 += q * q }
        val mu = s / cnt
        val sd = sqrt(max(s2 / cnt - mu * mu, 0.0)) + 1e-9
        for (i in 0 until n) out[i * BANDS + b] = if (ok[i]) (out[i * BANDS + b] - mu) / sd else 0.0
    }
    return out to ok
}

/** FFT de raiz 2 no lugar. [inverse] desfaz e divide por n. */
private fun fft(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
        j = j xor bit
        if (i < j) {
            val tr = re[i]; re[i] = re[j]; re[j] = tr
            val ti = im[i]; im[i] = im[j]; im[j] = ti
        }
    }
    var len = 2
    while (len <= n) {
        val ang = 2 * PI / len * if (inverse) 1 else -1
        val wr = cos(ang); val wi = sin(ang)
        var i = 0
        while (i < n) {
            var cr = 1.0; var ci = 0.0
            val half = len / 2
            for (k in 0 until half) {
                val a = i + k; val b = a + half
                val vr = re[b] * cr - im[b] * ci
                val vi = re[b] * ci + im[b] * cr
                re[b] = re[a] - vr; im[b] = im[a] - vi
                re[a] += vr; im[a] += vi
                val nr = cr * wr - ci * wi
                ci = cr * wi + ci * wr; cr = nr
            }
            i += len
        }
        len = len shl 1
    }
    if (inverse) for (i in 0 until n) { re[i] /= n; im[i] /= n }
}
