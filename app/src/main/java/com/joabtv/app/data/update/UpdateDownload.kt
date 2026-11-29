package com.joabtv.app.data.update

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Destinos que o download da atualização pode seguir. Só HTTPS na porta 443, sem senha no endereço e só nos servidores do GitHub. */
internal fun isGithubDownloadHost(url: HttpUrl): Boolean =
    url.scheme == "https" && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
        url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

/**
 * Uma passada do download de [url] para [part], continuando do que já estiver no arquivo quando o servidor aceita o pedido de trecho.
 * O [client] não segue redirecionamento sozinho. Cada salto passa por [hostAllowed], e o endereço assinado do CDN muda a cada tentativa,
 * então parte sempre do [url] original. Falha de rede, servidor que não retoma e trecho trocado saem como IOException, e quem chama
 * tenta de novo. Destino inválido e arquivo maior que o esperado saem como IllegalStateException, e não se tenta de novo.
 * [onProgress] recebe de 0 a 1.
 */
internal suspend fun fetchWithResume(
    client: OkHttpClient,
    url: String,
    part: File,
    expectedSize: Long,
    userAgent: String,
    hostAllowed: (HttpUrl) -> Boolean,
    onProgress: (Float) -> Unit,
) {
    val offset = resumeOffset(part.length(), expectedSize)
    if (offset == 0L && part.exists()) part.delete()
    var next = url
    var response: Response? = null
    for (redirect in 0..5) {
        currentCoroutineContext().ensureActive()
        val parsed = next.toHttpUrl()
        check(hostAllowed(parsed)) { "Destino de atualização inválido" }
        val builder = Request.Builder().url(parsed).header("User-Agent", userAgent)
        if (offset > 0) builder.header("Range", "bytes=$offset-")
        val got = client.newCall(builder.build()).execute()
        if (got.isRedirect) {
            val location = got.header("Location"); got.close()
            check(redirect < 5 && location != null) { "Não foi possível baixar a atualização" }
            next = parsed.resolve(location)!!.toString()
        } else { response = got; break }
    }
    checkNotNull(response).use { result ->
        check(result.isSuccessful) { "O download não foi concluído" }
        // Pediu um trecho e o servidor mandou o arquivo inteiro (200) ou outro trecho. Apaga o parcial e a próxima passada recomeça do zero.
        val resumed = offset > 0 && result.code == 206
        if (offset > 0 && !resumed) { part.delete(); throw IOException("O servidor não retomou o download") }
        if (resumed) {
            val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(result.header("Content-Range").orEmpty())?.groupValues
            if (range == null || range[1].toLong() != offset || range[3].toLong() != expectedSize) { part.delete(); throw IOException("Trecho de download inválido") }
        }
        var total = if (resumed) offset else 0L
        result.body!!.byteStream().use { input -> FileOutputStream(part, resumed).use { output ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer); if (n < 0) break
                total += n; check(total <= expectedSize) { "Tamanho de atualização inválido" }
                output.write(buffer, 0, n)
                onProgress(total.toFloat() / expectedSize)
            }
            output.flush(); output.fd.sync()
        } }
        if (total < expectedSize) throw IOException("Download incompleto")
    }
}
