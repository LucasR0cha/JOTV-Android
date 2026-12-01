package com.joabtv.app.data.format

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Motor de modelos de texto das fontes, na sintaxe de chaves usada pelos formatadores de addon.
 *
 * Exemplos da sintaxe.
 * - `{stream.resolution}` mostra o valor.
 * - `{stream.resolution::replace('2160p','4K')::upper}` encadeia modificadores.
 * - `{stream.size::exists["tem"||"nao tem"]}` escolhe um texto pelo teste.
 * - `{a::exists::and::b::istrue[...]}` junta testes com and e or.
 * - `{? / {stream.folderSize::sbytes}?}` some inteiro se a variável de dentro não existir.
 *
 * O modelo é lido uma vez e guardado por texto, então formatar 200 fontes só avalia a árvore.
 * Modelo inválido nunca derruba o app. [render] devolve vazio e [check] diz o que está errado.
 */
object StreamTemplateEngine {
    /** Modelo lido. [error] vem preenchido quando o texto não pôde ser lido. */
    class Compiled internal constructor(internal val nodes: List<Node>, val error: String?)

    private val cache = ConcurrentHashMap<String, Compiled>()

    fun compile(template: String): Compiled {
        cache[template]?.let { return it }
        val compiled = try {
            if (template.length > MAX_TEMPLATE) throw ParseError("Modelo grande demais (máximo de $MAX_TEMPLATE caracteres)")
            val p = Parser(template, 0)
            Compiled(p.template(false), null)
        } catch (e: StackOverflowError) {
            Compiled(emptyList(), "Modelo com aninhamento demais")
        } catch (e: ParseError) {
            Compiled(emptyList(), e.message ?: "Modelo inválido")
        } catch (e: RuntimeException) {
            Compiled(emptyList(), "Modelo inválido")
        }
        // Teto simples. Quem digita no editor gera um modelo novo a cada letra.
        if (cache.size >= 256) cache.clear()
        cache[template] = compiled
        return compiled
    }

    /** Mensagem do erro do modelo ou nulo quando está certo. */
    fun check(template: String): String? = compile(template).error

    /** Texto final. Modelo inválido dá vazio. Linhas em branco somem e as pontas são aparadas. */
    fun render(template: String, values: Map<String, Any?>): String = renderResult(template, values).text

    const val MAX_TEMPLATE = 64 * 1024
    const val MAX_DEPTH = 64
    const val MAX_OUTPUT = 8 * 1024

    /** Texto final e o erro do modelo (nulo quando deu certo). Modelo inválido ou saída grande demais dá texto vazio. */
    class Rendered(val text: String, val error: String?)

    fun renderResult(template: String, values: Map<String, Any?>): Rendered {
        val c = compile(template)
        if (c.error != null) return Rendered("", c.error)
        return try {
            val sb = StringBuilder()
            renderNodes(c.nodes, Ctx(values, null), sb)
            Rendered(sb.lineSequence().filter { it.isNotBlank() }.joinToString("\n").trim(), null)
        } catch (e: ParseError) {
            Rendered("", e.message)
        } catch (e: RuntimeException) {
            Rendered("", "Não foi possível formatar com este modelo")
        } catch (e: StackOverflowError) {
            Rendered("", "Modelo com aninhamento demais")
        }
    }

    // ---- árvore ----

    internal sealed interface Node
    internal class Text(val s: String) : Node
    internal class Opt(val body: List<Node>) : Node
    internal class Expr(val chains: List<Chain>, val ands: List<Boolean>, val yes: List<Node>?, val no: List<Node>?) : Node
    internal class Chain(val name: String, val mods: List<Mod>)
    internal class Mod(val name: String, val args: List<String>, val tpl: List<Node>? = null)

    private class ParseError(msg: String) : RuntimeException(msg)

    private val KNOWN = setOf(
        "exists", "istrue", "isfalse", "in", "replace", "remove", "join", "unique", "lsort", "upper", "lower",
        "smallcaps", "string", "translate", "pluck", "each", "default", "sbytes", "sbitrate", "time", "=", "<", ">",
    )

    private class Parser(val s: String, val depth: Int) {
        var i = 0

        init { if (depth > MAX_DEPTH) throw ParseError("Modelo com aninhamento demais (máximo de $MAX_DEPTH níveis)") }

        fun fail(msg: String): Nothing = throw ParseError("$msg (posição $i do modelo)")

        fun template(inOpt: Boolean): List<Node> {
            val out = ArrayList<Node>()
            val sb = StringBuilder()
            fun flush() { if (sb.isNotEmpty()) { out += Text(sb.toString()); sb.setLength(0) } }
            while (i < s.length) {
                val c = s[i]
                if (inOpt && c == '?' && s.startsWith("?}", i)) break
                if (c == '{') {
                    flush()
                    if (s.startsWith("{?", i)) {
                        i += 2
                        val sub = Parser(s, depth + 1)
                        sub.i = i
                        val body = sub.template(true)
                        i = sub.i
                        if (!s.startsWith("?}", i)) fail("Falta fechar o trecho opcional com ?}")
                        i += 2
                        out += Opt(body)
                    } else {
                        i++
                        out += expr()
                    }
                } else { sb.append(c); i++ }
            }
            flush()
            return out
        }

        private fun expr(): Expr {
            val chains = arrayListOf(chain())
            val ands = ArrayList<Boolean>()
            while (true) {
                if (s.startsWith("::and::", i)) { i += 7; ands += true; chains += chain() }
                else if (s.startsWith("::or::", i)) { i += 6; ands += false; chains += chain() }
                else break
            }
            var yes: List<Node>? = null
            var no: List<Node>? = null
            if (i < s.length && s[i] == '[') {
                i++
                yes = branch()
                if (s.startsWith("||", i)) { i += 2; no = branch() }
                if (i >= s.length || s[i] != ']') fail("Esperava ] no fim da condição")
                i++
            }
            if (i >= s.length || s[i] != '}') fail("Esperava } no fim da variável")
            i++
            return Expr(chains, ands, yes, no)
        }

        private fun branch(): List<Node> {
            if (i >= s.length || s[i] != '"') fail("Esperava um texto entre aspas")
            val inner = Parser(quoted(), depth + 1)
            return try { inner.template(false) } catch (e: ParseError) { throw ParseError(e.message ?: "Modelo inválido") }
        }

        private fun chain(): Chain {
            val start = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '.')) i++
            if (i == start) fail("Esperava o nome de uma variável")
            val name = s.substring(start, i)
            val mods = ArrayList<Mod>()
            while (s.startsWith("::", i) && !s.startsWith("::and::", i) && !s.startsWith("::or::", i)) {
                i += 2
                mods += mod()
            }
            return Chain(name, mods)
        }

        private fun mod(): Mod {
            if (i >= s.length) fail("Modificador faltando")
            val c = s[i]
            if (c == '=' || c == '<' || c == '>') {
                i++
                val start = i
                while (i < s.length && !s.startsWith("::", i) && s[i] != '[' && s[i] != '}') i++
                return Mod(c.toString(), listOf(s.substring(start, i).trim().trim('\'', '"')))
            }
            val start = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
            val name = s.substring(start, i)
            if (name !in KNOWN) fail("Modificador desconhecido ($name)")
            val args = ArrayList<String>()
            if (i < s.length && s[i] == '(') {
                i++
                while (true) {
                    while (i < s.length && s[i] == ' ') i++
                    if (i >= s.length) fail("Falta fechar o parêntese")
                    if (s[i] == ')') { i++; break }
                    if (s[i] == '\'' || s[i] == '"') args += quoted()
                    else {
                        val a = i
                        while (i < s.length && s[i] != ',' && s[i] != ')') i++
                        args += s.substring(a, i).trim()
                    }
                    while (i < s.length && s[i] == ' ') i++
                    if (i < s.length && s[i] == ',') i++
                }
            }
            val tpl = if (name == "each") {
                if (args.isEmpty()) fail("each precisa de um modelo")
                Parser(args[0], depth + 1).template(false)
            } else null
            return Mod(name, args, tpl)
        }

        /** Lê um texto entre aspas simples ou duplas. Barra invertida escapa a aspa e a própria barra. */
        private fun quoted(): String {
            val q = s[i]
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length && (s[i + 1] == q || s[i + 1] == '\\')) { sb.append(s[i + 1]); i += 2; continue }
                if (c == q) { i++; return sb.toString() }
                sb.append(c); i++
            }
            fail("Texto entre aspas sem fechar")
        }
    }

    // ---- avaliação ----

    private class Ctx(val values: Map<String, Any?>, val parent: Ctx?) {
        var missing = false
        fun get(k: String): Any? = if (values.containsKey(k)) values[k] else parent?.get(k)
    }

    private fun renderNodes(nodes: List<Node>, ctx: Ctx, sb: StringBuilder) {
        for (n in nodes) when (n) {
            is Text -> {
                sb.append(n.s)
                if (sb.length > MAX_OUTPUT) throw ParseError("Resultado grande demais (máximo de $MAX_OUTPUT caracteres)")
            }
            is Opt -> {
                val saved = ctx.missing
                ctx.missing = false
                val inner = StringBuilder()
                renderNodes(n.body, ctx, inner)
                if (!ctx.missing) sb.append(inner)
                ctx.missing = saved
            }
            is Expr -> {
                val v = evalExpr(n, ctx)
                if (n.yes == null && n.no == null) {
                    if (isBlank(v)) ctx.missing = true else sb.append(str(v))
                    if (sb.length > MAX_OUTPUT) throw ParseError("Resultado grande demais (máximo de $MAX_OUTPUT caracteres)")
                } else {
                    val branch = if (truthy(v)) n.yes else n.no
                    if (branch != null) renderNodes(branch, ctx, sb)
                }
            }
        }
    }

    private fun evalExpr(e: Expr, ctx: Ctx): Any? {
        if (e.chains.size == 1) return evalChain(e.chains[0], ctx)
        var anyTrue = false
        var cur = truthy(evalChain(e.chains[0], ctx))
        for (k in e.ands.indices) {
            val next = truthy(evalChain(e.chains[k + 1], ctx))
            if (e.ands[k]) cur = cur && next else { anyTrue = anyTrue || cur; cur = next }
        }
        return anyTrue || cur
    }

    private fun evalChain(c: Chain, ctx: Ctx): Any? {
        var v = ctx.get(c.name)
        for (m in c.mods) v = apply(m, v, ctx)
        return v
    }

    private fun isBlank(v: Any?) = v == null || (v is CharSequence && v.isBlank()) || (v is Collection<*> && v.isEmpty())

    private fun truthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        else -> !isBlank(v)
    }

    private fun str(v: Any?): String = when (v) {
        null -> ""
        is Double -> if (v % 1.0 == 0.0 && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
        is Float -> str(v.toDouble())
        is Collection<*> -> v.joinToString(", ") { str(it) }
        else -> v.toString()
    }

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is Collection<*> -> v.size.toDouble()
        is String -> v.trim().toDoubleOrNull()
        else -> null
    }

    private fun each(v: Any?, f: (String) -> String): Any? = when (v) {
        null -> null
        is Collection<*> -> v.map { f(str(it)) }
        else -> f(str(v))
    }

    private fun apply(m: Mod, v: Any?, ctx: Ctx): Any? {
        val a = m.args
        when (m.name) {
            "exists" -> return !isBlank(v)
            "istrue" -> return v == true
            "isfalse" -> return v == false
            "default" -> return if (isBlank(v)) a.getOrNull(0) else v
        }
        if (v == null) return if (m.name == "=" || m.name == "<" || m.name == ">" || m.name == "in") false else null
        return when (m.name) {
            "=" -> {
                val x = num(v); val y = num(a[0])
                if (x != null && y != null && v !is Collection<*>) x == y else str(v).equals(a[0], ignoreCase = true)
            }
            "<" -> num(v)?.let { x -> num(a[0])?.let { y -> x < y } } ?: false
            ">" -> num(v)?.let { x -> num(a[0])?.let { y -> x > y } } ?: false
            "in" -> {
                val t = a.getOrNull(0).orEmpty()
                if (v is Collection<*>) v.any { str(it).equals(t, ignoreCase = true) } else str(v).equals(t, ignoreCase = true)
            }
            "replace" -> each(v) { it.replace(a.getOrElse(0) { "" }, a.getOrElse(1) { "" }) }
            "remove" -> if (v is Collection<*>) v.filterNot { x -> a.any { str(x).equals(it, ignoreCase = true) } }
                else str(v).replace(a.getOrElse(0) { "" }, "")
            "join" -> if (v is Collection<*>) v.joinToString(a.getOrElse(0) { ", " }) { str(it) } else v
            "unique" -> if (v is Collection<*>) v.distinct() else v
            "lsort" -> if (v is Collection<*>) v.sortedBy { str(it) } else v
            "upper" -> each(v) { it.uppercase(Locale.ROOT) }
            "lower" -> each(v) { it.lowercase(Locale.ROOT) }
            "smallcaps" -> each(v, ::smallcaps)
            "string" -> str(v)
            "translate" -> {
                val from = a.getOrElse(0) { "" }; val to = a.getOrElse(1) { "" }
                each(v) { s -> buildString { s.forEach { ch -> val k = from.indexOf(ch); append(if (k in to.indices) to[k] else ch) } } }
            }
            "pluck" -> {
                val key = a.getOrElse(0) { "" }
                if (v is Collection<*>) v.flatMap { item ->
                    when (val x = (item as? Map<*, *>)?.get(key)) { null -> emptyList(); is Collection<*> -> x.toList(); else -> listOf(x) }
                } else null
            }
            "each" -> if (v is Collection<*>) v.map { item ->
                val vals = HashMap<String, Any?>()
                vals["track"] = item
                (item as? Map<*, *>)?.forEach { (k, x) -> vals["track.$k"] = x }
                val sb = StringBuilder()
                val inner = Ctx(vals, ctx)
                renderNodes(m.tpl.orEmpty(), inner, sb)
                sb.toString()
            } else null
            "sbytes" -> num(v)?.let(::bytes)
            "sbitrate" -> num(v)?.let(::bitrate)
            "time" -> num(v)?.let { fmtTime(it, a.getOrElse(0) { "[%-Hh ]%-Mm" }) }
            else -> v
        }
    }

    private const val SMALL_FROM = "abcdefghijklmnopqrstuvwxyz"
    private const val SMALL_TO = "ᴀʙᴄᴅᴇғɢʜɪᴊᴋʟᴍɴᴏᴘǫʀsᴛᴜᴠᴡxʏᴢ"

    /** Letras viram versaletes Unicode. O resto fica como está. */
    internal fun smallcaps(s: String): String = buildString(s.length) {
        for (ch in s) {
            val k = SMALL_FROM.indexOf(ch.lowercaseChar())
            append(if (k >= 0) SMALL_TO[k] else ch)
        }
    }

    internal fun bytes(n: Double): String {
        if (n < 1024) return "${n.toLong()} B"
        var x = n; var u = -1
        val units = arrayOf("KB", "MB", "GB", "TB")
        do { x /= 1024; u++ } while (x >= 1024 && u < units.lastIndex)
        return String.format(Locale.ROOT, "%.1f %s", x, units[u])
    }

    internal fun bitrate(bps: Double): String {
        if (bps < 1000) return "${bps.toLong()} bps"
        var x = bps; var u = -1
        val units = arrayOf("Kbps", "Mbps", "Gbps")
        do { x /= 1000; u++ } while (x >= 1000 && u < units.lastIndex)
        return String.format(Locale.ROOT, "%.1f %s", x, units[u])
    }

    /**
     * Duração em milissegundos. %H horas, %M minutos, %S segundos, com `-` sem zero à esquerda.
     * Trecho entre colchetes só aparece se algum número dentro dele for diferente de zero.
     */
    internal fun fmtTime(ms: Double, f: String): String {
        val total = (ms / 1000).toLong()
        val hasH = f.contains("%H") || f.contains("%-H")
        val h = total / 3600
        val mn = if (hasH) total / 60 % 60 else total / 60
        val sec = total % 60
        val out = StringBuilder()
        var i = 0
        var group: StringBuilder? = null
        var groupNonZero = false
        while (i < f.length) {
            val c = f[i]
            val sink = group ?: out
            when {
                c == '[' && group == null -> { group = StringBuilder(); groupNonZero = false }
                c == ']' && group != null -> { if (groupNonZero) out.append(group); group = null }
                c == '%' && i + 1 < f.length -> {
                    var j = i + 1
                    val pad = if (f[j] == '-') { j++; false } else true
                    val v = when (f.getOrNull(j)) { 'H' -> h; 'M' -> mn; 'S' -> sec; else -> -1L }
                    if (v >= 0) {
                        sink.append(if (pad) v.toString().padStart(2, '0') else v.toString())
                        if (v != 0L) groupNonZero = true
                        i = j
                    } else sink.append(c)
                }
                else -> sink.append(c)
            }
            i++
        }
        return out.toString()
    }
}
