package com.joabtv.app.ui.live

/** Iniciais do canal para quando ele não tem logo. Até duas palavras com letra ou número (as mesmas regras do guia da web). */
internal fun channelInitials(name: String): String {
    val words = name.replace(Regex("[^\\p{L}\\p{N} ]+"), " ").trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "TV"
    val text = if (words.size > 1) "${words[0].first()}${words[1].first()}" else words[0].take(2)
    return text.uppercase()
}

/** Matiz que sai do nome, sempre o mesmo para o mesmo canal (a mesma conta do guia da web). */
internal fun channelHue(name: String): Float {
    var x = 7
    for (ch in name) x = (x * 31 + ch.code) % 360
    return x.toFloat()
}
