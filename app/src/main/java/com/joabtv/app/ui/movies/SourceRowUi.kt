package com.joabtv.app.ui.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.joabtv.app.ui.common.pressScale
import com.joabtv.app.ui.theme.*

/**
 * Uma fonte já traduzida pro que a tela precisa mostrar. O label cru dos addons Stremio vem
 * cheio de emoji, repete o título do filme e mistura tudo numa linha só. [parseSourceLabel]
 * quebra isso em pedaços e a linha desenha cada pedaço no seu lugar.
 */
data class SourceInfo(
    /** Nome do addon de origem ("FrostStream"). Linha principal. */
    val addon: String,
    /** Servidor/provedor dentro do addon ("Servidor Athena"). "" se não houver. */
    val server: String,
    /** "4K", "1080p", "720p"… "" se desconhecido. */
    val quality: String,
    /** "Dublado", "Legendado", "Original"… "" se desconhecido. */
    val language: String,
    /** Pills técnicas extras (tamanho, MP4, HTTP, verificado…). */
    val tags: List<String>,
    val fileName: String = "",
    val size: String = "",
    val seeds: Int = 0,
    val providers: List<String> = emptyList(),
)

private val EMOJI = Regex(
    "[\\p{So}\\p{Cn}\\uFE0F\\u200D]|[\\uD83C-\\uDBFF\\uDC00-\\uDFFF]+"
)

// Compilados uma vez só. Cada cartão chama clean e chave várias vezes.
private val DOTS = Regex("\\s*·\\s*(·\\s*)+")
private val SPACES = Regex("\\s{2,}")
private val MARKS = Regex("\\p{M}+")
private val YEAR = Regex("\\(\\s*\\d{4}\\s*\\)")
private val NON_ALNUM = Regex("[^A-Za-z0-9]+")

/** Tira emoji e separadores soltos que sobram no meio ("· ·" vira "·"). */
private fun clean(s: String): String = s
    .replace(EMOJI, " ")
    .replace(DOTS, " · ")
    .replace(SPACES, " ")
    .trim()
    .trim('·', '-', '|', ' ')

private val SIZE = Regex("""\b\d+([.,]\d+)?\s?(GB|MB)\b""", RegexOption.IGNORE_CASE)
private val SEEDS = Regex("""\b(\d+)\s*(seeds?|seeders?)\b""", RegexOption.IGNORE_CASE)
private val QUALITY_WORDS = Regex("""\b(4K|2160p?|1440p|1080p|720p|480p|360p|FHD|UHD|HDR|HD)\b""", RegexOption.IGNORE_CASE)
private val CODEC = Regex("""\b(x\.?264|h\.?264|avc|x\.?265|h\.?265|hevc|av1)\b""", RegexOption.IGNORE_CASE)
private val RELEASE = Regex("""\b(blu-?ray|remux|web-?dl|web-?rip|br-?rip|bd-?rip|hdtv|dvd-?rip)\b""", RegexOption.IGNORE_CASE)
private val ONLY_NUMBERS = Regex("""^[\d\s/.,%]+$""")

/**
 * Traduz o label cru de uma fonte em [SourceInfo].
 *
 * [mediaTitle] é o nome do filme/série aberto. Aparece repetido em toda linha de alguns addons,
 * então some daqui: a tela inteira já é sobre esse título.
 */
fun parseSourceLabel(
    rawLabel: String,
    addonName: String,
    qualityRank: Int,
    mediaTitle: String = "",
): SourceInfo {
    val label = clean(rawLabel)

    // Normaliza pra comparar título: sem acento, sem ano entre parênteses, sem pontuação.
    fun chave(t: String) = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD)
        .replace(MARKS, "")
        .replace(YEAR, " ")
        .replace(NON_ALNUM, " ")
        .trim().lowercase()

    val tituloChave = chave(mediaTitle)
    // Quebra pelos separadores comuns dos addons.
    val parts = label.split("·", "|", "•", "\n")
        .map { clean(it) }
        .filter { it.isNotBlank() }
        // Tira o nome do título. Comparação tolerante porque o addon escreve
        // "Tron O Legado (2010)" e o TMDB "Tron O Legado" — igualdade exata não pegava, e o
        // nome do filme acabava aparecendo como se fosse o servidor.
        .filterNot { p -> tituloChave.isNotBlank() && chave(p).let { it == tituloChave || it.startsWith(tituloChave) } }

    val quality = when {
        qualityRank >= 2160 -> "4K"
        qualityRank >= 1440 -> "1440p"
        qualityRank >= 1080 -> "1080p"
        qualityRank >= 720 -> "720p"
        qualityRank >= 480 -> "480p"
        else -> QUALITY_WORDS.find(label)?.value?.uppercase()?.replace("2160P", "4K") ?: ""
    }

    val language = parts.firstOrNull { p ->
        p.contains("dubl", true) || p.contains("legend", true) || p.contains("dual", true) ||
            p.equals("dub", true) || p.equals("leg", true) || p.contains("nacional", true)
    }?.let {
        when {
            it.contains("dubl", true) || it.equals("dub", true) || it.contains("nacional", true) -> "Dublado"
            it.contains("dual", true) -> "Dual áudio"
            else -> "Legendado"
        }
    } ?: ""

    // Servidor: pedaço que fala de servidor, senão o primeiro que sobrar sem ser qualidade/idioma.
    // Torrent não tem servidor, a origem (Bluray, WEB-DL) é o que diferencia uma da outra.
    val server = parts.firstOrNull { it.contains("servidor", true) || it.contains("sevidor", true) || it.contains("server", true) }
        ?: parts.firstOrNull { RELEASE.containsMatchIn(it) && it.length <= 28 }
        ?: parts.firstOrNull { p ->
            !QUALITY_WORDS.matches(p) && !p.contains("dubl", true) && !p.contains("legend", true) &&
                !ONLY_NUMBERS.matches(p) && !p.contains("dual", true) &&
                !p.contains("filme", true) && !p.contains("série", true) && !p.contains("serie", true) &&
                !SIZE.containsMatchIn(p) && p.length in 3..28 &&
                // Pedaço que começa igual ao título é o nome do filme, não servidor.
                !(tituloChave.isNotBlank() && chave(p).startsWith(tituloChave.take(8)))
        }
        ?: ""

    val tags = buildList {
        // Addon de torrent marca quem compartilha com 👤 (some na limpeza de emoji, então lê do rótulo cru).
        (SEEDS.find(label)?.groupValues?.get(1) ?: com.joabtv.app.data.torrent.TorrentMagnet.seeders(rawLabel).takeIf { it > 0 }?.toString())
            ?.let { add("$it seeds") }
        SIZE.find(label)?.value?.let { add(it.uppercase()) }
        CODEC.find(label)?.value?.lowercase()?.let { c ->
            add(when { "av1" in c -> "AV1"; "265" in c || "hevc" in c -> "HEVC"; else -> "H.264" })
        }
        if (label.contains("HDR", true)) add("HDR")
        if (label.contains("verificad", true)) add("Verificado")
        if (label.contains("mp4", true)) add("MP4")
    }.distinct().take(3)

    return SourceInfo(
        addon = addonName.ifBlank { "Fonte" },
        server = if (server.equals(addonName, true)) "" else server,
        quality = quality,
        language = language,
        tags = tags,
    )
}

/** Cor da faixa de qualidade. 4K em dourado, o resto no azul do app, baixa resolução apagada. */
@Composable
private fun qualityColor(q: String): Color = when {
    q == "4K" || q == "1440p" -> Gold
    q == "1080p" -> Accent
    q == "720p" -> TextSecondary
    else -> TextTertiary
}

/**
 * Linha de fonte do detalhe. Faixa de qualidade à esquerda, addon em destaque, servidor e
 * idioma embaixo, pills técnicas e os botões de tocar e baixar à direita.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceCard(
    info: SourceInfo,
    tag: String,
    tagColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onDownload: (() -> Unit)? = null,
    note: String? = null,
    selected: Boolean = false,
    suggested: Boolean = false,
    focusedByDpad: Boolean = false,
    manualFocus: Boolean = false,
    /** Nome e descrição já formatados (formatador do perfil ou texto do AIOStreams). Null usa a leitura do app. */
    formatted: Pair<String, String>? = null,
    /** Por onde a fonte toca (Debrid, HTTP, P2P, Usenet, NNTP). */
    transport: SourceTransport? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val focus = focused || focusedByDpad
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().pressScale(interaction).clip(shape)
            .background(if (focus || selected) AccentSoft else BackgroundCard2)
            .border(if (focus) 2.dp else 1.dp, if (focus) Color.White else if (selected) Accent else Border, shape)
            .onFocusChanged { focused = it.isFocused }
            .then(if (manualFocus) Modifier.focusProperties { canFocus = false } else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        if (selected || suggested) Text(if (selected) "Tocando agora" else "Melhor opção", color = Accent,
            fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)

        // Linha 1. Por onde toca, de qual addon e o tamanho.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (transport != null) TransportChip(transport, info.seeds)
            Text(
                if (formatted != null) "" else info.addon,
                color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (info.size.isNotBlank()) Text(info.size, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }

        if (formatted != null) {
            // Texto do addon ou do modelo do perfil, linha por linha (emoji, versalete e as linhas de caixa).
            Text(formatted.first.ifBlank { info.addon }, color = TextPrimary, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (formatted.second.isNotBlank()) Text(formatted.second.trimEnd(), color = TextSecondary, fontSize = 12.sp,
                lineHeight = 17.sp, maxLines = 10, overflow = TextOverflow.Ellipsis)
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Linha 2. Resolução, imagem, som e idioma em selos compactos.
            if (info.quality.isNotBlank()) QualityChip(info.quality)
            // Origem e codec ("WEB-DL · HEVC") como selo discreto, logo depois da resolução.
            if (info.server.isNotBlank() && info.server != info.addon) SourcePill(info.server)
            // Usenet já aparece no selo de transporte.
            info.tags.filter { transport == null || it != "Usenet" }.take(8).forEach { SourcePill(it) }
            if (info.language.isNotBlank()) LanguageChip(info.language)
            if (tag.isNotBlank()) com.joabtv.app.ui.common.Badge(tag, tagColor)
        }

        // Linha 3. Arquivo e os botões.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (formatted == null) info.fileName else "", color = TextTertiary, fontSize = 11.sp, lineHeight = 15.sp,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (onDownload != null) Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onDownload), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Download, "Baixar", tint = TextPrimary, modifier = Modifier.size(20.dp))
            }
            Box(Modifier.size(44.dp).clip(CircleShape).background(if (focus) Color.White else Color.White.copy(alpha = .1f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PlayArrow, null, tint = if (focus) TextOnLight else TextPrimary, modifier = Modifier.size(24.dp))
            }
        }
        if (note != null) Text(note, color = Gold, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Por onde a fonte toca. A cor sai do [tone] na hora de desenhar, porque o acento muda com o tema do perfil. */
data class SourceTransport(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val tone: Tone) {
    enum class Tone { READY, WAITING, NEUTRAL, ACCENT, P2P }
}

/**
 * Transporte da fonte. Torrent com conta de debrid conectada toca pelo debrid. [debridShort] é a sigla do serviço
 * conectado ("RD"), vazia sem conta. [knownCached] diz que o debrid já confirmou o arquivo pronto.
 */
internal fun transportOf(s: com.joabtv.app.data.remote.StremioStream, debridShort: String, knownCached: Boolean = false): SourceTransport {
    // Sigla no selo (TB, RD, PM). O nome inteiro esmagava o do addon na mesma linha.
    fun nameOf(short: String) = short.uppercase(java.util.Locale.ROOT)
    // Torrent toca pelo debrid conectado, e NZB de addon só pelo TorBox. Easynews direto (sem nzbUrl) não passa pelo TorBox.
    val viaAccount = s.kind == "p2p" || (s.kind == "usenet" && s.nzbUrl.isNotBlank() && debridShort.equals("TB", true))
    val svc = s.service.ifBlank { if (viaAccount) debridShort else "" }.takeIf { it.isNotBlank() }?.let(::nameOf)
    val I = androidx.compose.material.icons.Icons.Default
    return when {
        s.kind == "nntp" -> SourceTransport("NNTP", I.Dns, SourceTransport.Tone.ACCENT)
        s.kind == "usenet" -> SourceTransport(listOfNotNull("Usenet", svc).joinToString(" · "), I.Newspaper, SourceTransport.Tone.ACCENT)
        s.kind == "debrid" || (s.kind == "p2p" && debridShort.isNotBlank()) -> {
            val ready = s.cached == true || knownCached
            val waiting = !ready && s.cached == false
            val base = listOfNotNull("Debrid", svc).joinToString(" · ")
            when {
                ready -> SourceTransport("$base · pronto", I.Bolt, SourceTransport.Tone.READY)
                waiting -> SourceTransport("$base · baixa antes", I.HourglassTop, SourceTransport.Tone.WAITING)
                else -> SourceTransport(base, I.Bolt, SourceTransport.Tone.NEUTRAL)
            }
        }
        s.kind == "p2p" -> SourceTransport("P2P", I.Hub, SourceTransport.Tone.P2P)
        else -> SourceTransport("HTTP", I.Link, SourceTransport.Tone.NEUTRAL)
    }
}

@Composable
private fun TransportChip(t: SourceTransport, seeds: Int) {
    val tint = when (t.tone) {
        SourceTransport.Tone.READY -> Ok
        SourceTransport.Tone.WAITING -> Gold
        SourceTransport.Tone.ACCENT -> Accent
        SourceTransport.Tone.P2P -> Color(0xFFC3B1F5)
        SourceTransport.Tone.NEUTRAL -> TextPrimary
    }
    val label = if (t.tone == SourceTransport.Tone.P2P && seeds > 0) "${t.label} · $seeds seeds" else t.label
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(tint.copy(alpha = .14f)).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(t.icon, null, tint = tint, modifier = Modifier.size(14.dp))
        Text(label, color = tint, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Resolução. 4K e 2K em dourado cheio, 1080p contornado, o resto discreto. */
@Composable
private fun QualityChip(q: String) {
    val shape = RoundedCornerShape(5.dp)
    val premium = q == "4K" || q == "2K"
    Text(
        q, color = if (premium) TextOnLight else if (q == "1080p") TextPrimary else TextSecondary,
        fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
        modifier = Modifier.clip(shape)
            .then(if (premium) Modifier.background(Gold) else if (q == "1080p") Modifier.border(1.dp, TextPrimary.copy(alpha = .7f), shape) else Modifier.background(Color(0x14FFFFFF)))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Idioma com ícone, para não depender só da cor. */
@Composable
private fun LanguageChip(lang: String) {
    val I = androidx.compose.material.icons.Icons.Default
    val icon = when (lang) { "Dublado" -> I.RecordVoiceOver; "Legendado" -> I.Subtitles; else -> I.Translate }
    Row(
        Modifier.clip(RoundedCornerShape(5.dp)).background(AccentSoft).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(12.dp))
        Text(lang, color = Accent, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Nome e descrição do cartão quando o perfil escolheu o texto do addon ou um modelo próprio. Ponto único do
 * formatador. Null deixa o cartão com o visual do JOTV.
 */
internal fun sourceFormatted(
    s: com.joabtv.app.data.remote.StremioStream,
    mediaTitle: String,
    format: com.joabtv.app.data.format.StreamFormat?,
    debridShort: String = "",
): Pair<String, String>? {
    // Visual do JOTV (padrão) devolve null. Texto do addon e modelo próprio só quando a pessoa escolhe.
    return format?.let { runCatching { it.format(s) { com.joabtv.app.data.format.StreamFormatValues.of(s, title = mediaTitle, debrid = debridShort) } }.getOrNull() }
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
internal interface StreamFormatEntry {
    fun streamFormatPrefs(): com.joabtv.app.data.format.StreamFormatPrefs
    fun debridForCards(): com.joabtv.app.data.debrid.DebridService
}

/** Sigla do debrid conectado no perfil ("RD", "TB"), vazia sem conta. Torrent com conta toca pelo debrid. */
@Composable
internal fun rememberDebridShort(): String {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return remember { dagger.hilt.android.EntryPointAccessors.fromApplication(ctx, StreamFormatEntry::class.java).debridForCards().active()?.provider?.short.orEmpty() }
}

/** Modelo do formatador do perfil em uso. Muda na hora quando a pessoa salva outro. */
@Composable
internal fun rememberStreamFormat(): com.joabtv.app.data.format.StreamFormat {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val prefs = remember { dagger.hilt.android.EntryPointAccessors.fromApplication(ctx, StreamFormatEntry::class.java).streamFormatPrefs() }
    return prefs.format.collectAsState().value
}

@Composable
private fun SourceIdentity(info: SourceInfo, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(info.addon.ifBlank { "Fonte" }, color = TextPrimary, fontSize = 16.sp, lineHeight = 21.sp,
            fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (info.server.isNotBlank()) Text(info.server, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SourceStats(info: SourceInfo) {
    if (info.size.isBlank() && info.seeds <= 0) return
    Column(horizontalAlignment = Alignment.End) {
        if (info.size.isNotBlank()) Text(info.size, color = TextPrimary, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        if (info.seeds > 0) Text("${info.seeds} seeds", color = TextTertiary, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun SourcePill(text: String) {
    Text(
        text,
        color = TextSecondary,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = ManropeFontFamily,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Color(0x12FFFFFF))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * Pôster de um filme da coleção. Traz o NÚMERO da ordem cronológica no canto e marca o
 * título que está aberto agora, pra pessoa se localizar dentro da franquia.
 */
@Composable
fun CollectionPoster(
    order: Int,
    movie: com.joabtv.app.domain.model.MovieItem,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    // O número da ordem ocupa o canto, então o pôster sai sem etiqueta (igual ao webOS).
    Box(Modifier.width(128.dp)) {
        com.joabtv.app.ui.common.PosterCard(
            item = movie, onClick = onClick, modifier = Modifier.fillMaxWidth(), showTag = false, screen = com.joabtv.app.data.poster.PosterLook.DETAILS,
            caption = movie.title, sub = if (isCurrent) "Assistindo" else movie.year.ifBlank { "Sem data" }, highlight = isCurrent,
        )
        // Selo da ordem. Accent no filme atual, escuro nos outros.
        Box(
            Modifier
                .padding(8.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (isCurrent) Accent else Color.Black.copy(alpha = 0.72f))
                .border(1.dp, if (isCurrent) Accent else Color.White.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                order.toString(),
                color = if (isCurrent) Color(0xFF06070A) else Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = SoraFontFamily,
            )
        }
    }
}
