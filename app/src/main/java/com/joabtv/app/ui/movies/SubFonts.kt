package com.joabtv.app.ui.movies

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream

/**
 * Fonte própria da legenda (.ttf ou .otf), escolhida em Configurações. Uma por aparelho, copiada para a pasta do app como
 * legenda.ttf ou legenda.otf. Vale para a legenda de fora (Compose) e para a embutida (SubtitleView do Media3).
 */
internal object SubFonts {
    private const val MAX_BYTES = 15 * 1024 * 1024
    private fun dir(ctx: Context) = File(ctx.filesDir, "sub_fonts")
    @Volatile private var cached: Pair<String, Typeface>? = null

    /** Assinatura dos primeiros 4 bytes. TrueType é 00 01 00 00 ou "true", OpenType é "OTTO". */
    fun looksLikeFont(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val b = head.copyOf(4)
        return b.contentEquals(byteArrayOf(0, 1, 0, 0)) || String(b, Charsets.ISO_8859_1).let { it == "OTTO" || it == "true" }
    }

    /** Lê até MAX_BYTES. Arquivo maior que isso não é fonte de legenda. */
    fun readCapped(input: InputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            require(out.size() <= MAX_BYTES) { "A fonte passa de 15 MB" }
        }
        return out.toByteArray()
    }

    private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** Copia o arquivo escolhido e confere se o Android abre. Volta o nome para mostrar, ou a falha com a mensagem. */
    fun import(ctx: Context, uri: Uri): Result<String> = runCatching {
        val name = (displayName(ctx, uri) ?: uri.lastPathSegment ?: "fonte").substringAfterLast('/').take(120)
        val ext = name.substringAfterLast('.', "").lowercase()
        require(ext == "ttf" || ext == "otf") { "Escolha um arquivo .ttf ou .otf" }
        val bytes = ctx.contentResolver.openInputStream(uri)?.use(::readCapped) ?: error("Não deu para ler o arquivo")
        require(looksLikeFont(bytes)) { "Esse arquivo não é uma fonte .ttf ou .otf" }
        val d = dir(ctx).apply { mkdirs() }
        val tmp = File(d, "nova.$ext")
        tmp.writeBytes(bytes)
        // createFromFile lança erro nos Android antigos e devolve a padrão nos novos quando não abre o arquivo.
        val tf = runCatching { Typeface.createFromFile(tmp) }.getOrNull()
        if (tf == null || tf == Typeface.DEFAULT) { tmp.delete(); error("O Android não conseguiu abrir essa fonte") }
        d.listFiles()?.forEach { if (it != tmp) it.delete() }
        check(tmp.renameTo(File(d, "legenda.$ext"))) { "Não deu para guardar a fonte" }
        cached = null
        name
    }

    /** Apaga a fonte própria. A legenda volta à fonte do app. */
    fun clear(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        cached = null
    }

    /** Fonte própria guardada, ou null quando a pessoa usa a padrão ([name] vazio) ou o arquivo sumiu. */
    fun typeface(ctx: Context, name: String): Typeface? {
        if (name.isBlank()) return null
        val file = dir(ctx).listFiles()?.firstOrNull { it.name.startsWith("legenda.") } ?: return null
        val key = file.path + ":" + file.lastModified()
        cached?.let { if (it.first == key) return it.second }
        val tf = runCatching { Typeface.createFromFile(file) }.getOrNull()?.takeIf { it != Typeface.DEFAULT } ?: return null
        cached = key to tf
        return tf
    }
}
