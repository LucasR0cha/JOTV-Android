package com.joabtv.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private val progressiveExtensions = setOf("mp4", "mkv", "webm", "avi", "ts", "mov", "m4v")

internal fun isProgressiveMediaUrl(url: String): Boolean =
    url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()?.substringAfterLast('.', "")
        ?.lowercase() in progressiveExtensions

internal fun playbackHeaders(headers: Map<String, String>): Map<String, String> =
    if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) headers
    else mapOf("User-Agent" to STREAM_UA) + headers

internal val playbackRequestInterceptor = Interceptor { chain ->
    val original = chain.request()
    // Alguns redirecionadores só entregam a mídia sem compressão HTTP. Media3 já usa identity em alguns pedidos.
    val request = if (original.header("Accept-Encoding") == null) {
        original.newBuilder().header("Accept-Encoding", "identity").build()
    } else {
        original
    }
    val response = chain.proceed(request)
    // Alguns arquivos diretos antigos exigem o Referer legado. Só tenta depois de uma recusa.
    if (response.code == 403 && request.header("Referer") == null &&
        isProgressiveMediaUrl(response.request.url.toString())
    ) {
        response.close()
        chain.proceed(request.newBuilder().header("Referer", STREAM_REFERER).build())
    } else {
        response
    }
}

internal val playbackHttpClient by lazy {
    AppDns.mediaClient.newBuilder().addInterceptor(playbackRequestInterceptor).build()
}

internal fun nzbLink(url: String): String? {
    val prefixed = url.startsWith("nzb:", true) || url.startsWith("usenet:", true)
    val direct = if (prefixed) url.substringAfter(':').removePrefix("//") else url
    return direct.takeIf { it.startsWith("http", true) && (prefixed || it.substringBefore('?').endsWith(".nzb", true)) }
}

internal fun playbackMimeType(url: String, contentType: String = "", prefix: String = ""): String? {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    val mime = contentType.substringBefore(';').trim().lowercase()
    return when {
        path.endsWith(".m3u8") || "mpegurl" in mime || prefix.trimStart('\uFEFF', ' ', '\n', '\r').startsWith("#EXTM3U") -> "application/x-mpegURL"
        path.endsWith(".mpd") || mime == "application/dash+xml" || Regex("<(?:\\w+:)?MPD[\\s>]").containsMatchIn(prefix) -> "application/dash+xml"
        else -> null
    }
}

/** Alguns addons usam links sem extensão para HLS e DASH. */
internal suspend fun resolvePlaybackMimeType(url: String, headers: Map<String, String>): String? {
    playbackMimeType(url)?.let { return it }
    if (!url.startsWith("http", ignoreCase = true) || isProgressiveMediaUrl(url)) return null
    return withContext(Dispatchers.IO) {
        runCatching {
            val client = playbackHttpClient.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
            sniffPlaybackMimeType(client, url, headers)
        }.getOrNull()
    }
}

// Alguns redirecionadores de playlists recusam Range. A leitura do corpo continua limitada a 1 KB.
internal fun sniffPlaybackMimeType(client: OkHttpClient, url: String, headers: Map<String, String>): String? {
    val request = Request.Builder().url(url)
        .apply { playbackHeaders(headers).forEach { (key, value) -> header(key, value) } }
        .build()
    return client.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use null
        val finalUrl = response.request.url.toString()
        val contentType = response.header("Content-Type").orEmpty()
        playbackMimeType(finalUrl, contentType)
            ?: if (contentType.startsWith("video/", ignoreCase = true)) null
            else playbackMimeType(finalUrl, contentType, response.peekBody(1024).string())
    }
}
