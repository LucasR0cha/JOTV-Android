package com.joabtv.app.data.poster

import org.json.JSONObject

/**
 * Telas do modelo de pôster e estilo do cartão de um perfil, como vêm da conta Nuvio
 * (custom_poster_enabled_screens e poster_card_style_settings_payload). [screens] vazio vale todas.
 * [radius] negativo usa o canto padrão do app. Tamanho do cartão não entra, segue o Tamanho da interface.
 */
data class PosterLook(
    val screens: Set<String> = emptySet(),
    val hideLabels: Boolean = false,
    val landscape: Boolean = false,
    val radius: Int = -1,
) {
    /** O modelo vale nesta tela. O Continuar assistindo nunca usa o modelo no JOTV. */
    fun templateOn(screen: String): Boolean = screen != CONTINUE && (screens.isEmpty() || screen in screens)

    fun encode(): String = JSONObject()
        .put("s", screens.joinToString(",")).put("h", hideLabels).put("l", landscape).put("r", radius).toString()

    companion object {
        const val HOME = "home"
        const val CONTINUE = "continue_watching"
        const val COLLECTIONS = "collections"
        const val LIBRARY = "library"
        const val SEARCH = "search"
        const val DETAILS = "details"
        val SCREENS = setOf(HOME, CONTINUE, COLLECTIONS, LIBRARY, SEARCH, DETAILS)
        const val MAX_RADIUS = 28

        /** "home, library" vira o conjunto. Nome desconhecido sai. */
        fun parseScreens(csv: String?): Set<String> =
            csv.orEmpty().split(',').map { it.trim().lowercase() }.filterTo(LinkedHashSet()) { it in SCREENS }

        fun decode(raw: String?): PosterLook = runCatching {
            val o = JSONObject(raw ?: return PosterLook())
            PosterLook(parseScreens(o.optString("s")), o.optBoolean("h"), o.optBoolean("l"), o.optInt("r", -1))
        }.getOrDefault(PosterLook())

        /**
         * Lê o features do blob do perfil. Só os campos do estilo que o JOTV usa. Canto fora da faixa é cortado em
         * 0 a 28, e sem o campo fica o canto do app.
         */
        fun fromFeatures(features: JSONObject): PosterLook {
            val style = runCatching { JSONObject(text(features, "poster_card_style_settings_payload")) }.getOrNull()
            return PosterLook(
                screens = parseScreens(text(features, "custom_poster_enabled_screens")),
                hideLabels = style?.optBoolean("hideLabelsEnabled") == true,
                landscape = style?.optBoolean("catalogLandscapeModeEnabled") == true,
                radius = style?.takeIf { it.has("cornerRadiusDp") && !it.isNull("cornerRadiusDp") }
                    ?.optInt("cornerRadiusDp", -1)?.coerceIn(0, MAX_RADIUS) ?: -1,
            )
        }

        /** Modelo de pôster da conta, com as pontas cortadas. Vazio quando a conta não tem. */
        fun templateOf(features: JSONObject): String = text(features, "custom_poster_url_pattern")

        /** Texto de um campo. No Android, nulo do JSON vira o texto "null" pelo optString, daí o isNull. */
        fun text(o: JSONObject, name: String): String = if (o.isNull(name)) "" else o.optString(name).trim()
    }
}
