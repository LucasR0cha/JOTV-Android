package com.joabtv.app.ui.settings

import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.TextFormat
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.ViewModule
import com.joabtv.app.data.local.SubLangs
import androidx.compose.foundation.background
import com.joabtv.app.ui.common.topInsetsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import com.joabtv.app.data.accounts.Account
import com.joabtv.app.data.remote.TrackerProvider
import com.joabtv.app.data.remote.TrackerStatus
import kotlinx.coroutines.launch
import com.joabtv.app.data.accounts.ImportPart
import com.joabtv.app.ui.collections.CollectionsViewModel
import com.joabtv.app.ui.collections.countOf
import com.joabtv.app.data.local.PlatformMode
import com.joabtv.app.ui.theme.*

@Composable
fun SettingsScreen(
    onOpenAddons: () -> Unit = {},
    onOpenPlugins: () -> Unit = onOpenAddons,
    onOpenStreamFormat: () -> Unit = {},
    onOpenProfiles: () -> Unit = {},
    onOpenHomeCustomize: () -> Unit = {},
    onOpenDebrid: () -> Unit = {},
    onOpenUsenet: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenLive: () -> Unit = {},
    onOpenCollections: () -> Unit = {},
    onOpenAddonStore: () -> Unit = onOpenAddons,
    onBack: () -> Unit,
    onPlatformChanged: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val currentMode by viewModel.platformMode.collectAsStateWithLifecycle()
    val deviceLayout = com.joabtv.app.ui.common.currentDeviceLayout(currentMode)
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val pid by viewModel.profileId.collectAsStateWithLifecycle()
    val me = profiles.firstOrNull { it.id == pid } ?: profiles.first()
    val sourceStatus by viewModel.sourceStatus.collectAsStateWithLifecycle()
    val checkingHealth by viewModel.checkingHealth.collectAsStateWithLifecycle()
    // Verifica automaticamente ao abrir as Configurações (uma vez).
    LaunchedEffect(Unit) { if (sourceStatus.isEmpty()) viewModel.checkSourcesHealth() }
    val pad = com.joabtv.app.ui.common.pagePadding()

    // ── Seu catálogo. Cinco cartões vivos no topo, com o estado e a ação da vez ──
    val accVm: AccountsViewModel = hiltViewModel()
    val colVm: CollectionsViewModel = hiltViewModel()
    val catalog by viewModel.catalog.collectAsStateWithLifecycle()
    val accSt by accVm.ui.collectAsStateWithLifecycle()
    val colSt by colVm.ui.collectAsStateWithLifecycle()
    val isTv = com.joabtv.app.ui.common.LocalIsTv.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var panel by remember { mutableStateOf<AccountPanel?>(null) }
    var heroOpen by remember { mutableStateOf(false) }
    var linkOpen by remember { mutableStateOf(false) }
    // Botão que abriu outra tela ("cartão/botão"). Na volta o foco já nasce nele (regra 1 do foco inicial).
    var opened by rememberSaveable { mutableStateOf("") }
    var lastFocus by remember { mutableStateOf("") }
    val cards = remember(catalog, colSt.busy, accSt.looking) {
        catalogCards(catalog.copy(looking = accSt.looking), linkBusy = colSt.busy == "url" || colSt.busy == "paste")
    }
    val reqs = remember { HashMap<String, FocusRequester>() }
    fun req(card: String, act: String) = reqs.getOrPut("$card/$act") { FocusRequester() }
    /** Foco no botão pedido, ou no primário do mesmo cartão quando o botão sumiu (o estado mudou). */
    fun refocus(key: String) {
        val card = key.substringBefore('/')
        if (runCatching { req(card, key.substringAfter('/')).requestFocus() }.isFailure) runCatching { req(card, "primary").requestFocus() }
    }
    val onCardAct: (String, String) -> Unit = { card, act ->
        lastFocus = "$card/$act"
        fun open(go: () -> Unit) { opened = lastFocus; go() }
        when (card) {
            "home" -> if (act == "hero") heroOpen = true else open(onOpenHomeCustomize)
            Account.NUVIO.key, Account.STREMIO.key -> accountAct(accVm, Account.of(card)!!, act, { panel = it })
            "addons" -> if (act == "explore") open(onOpenAddonStore) else open(onOpenAddons)
            "cols" -> when (act) {
                "open" -> open(onOpenCollections)
                "link" -> linkOpen = true
                "login" -> accountAct(accVm, Account.NUVIO, "login", { panel = it }, ImportPart.COLLECTIONS)
                "pull" -> accVm.runAndTell(Account.NUVIO, listOf(ImportPart.COLLECTIONS))
            }
            "kids" -> open(onOpenProfiles)
        }
    }
    // Foco inicial na TV, na primeira regra que valer (3.1 da especificação). O celular não puxa foco.
    LaunchedEffect(Unit) {
        val key = firstFocusKey(cards, opened)
        android.util.Log.d("JOTVFOCUS", "effect key=$key cards=${cards.map { it.key }} nuvio=${catalog.nuvio.signedIn} t=${System.currentTimeMillis() % 100000}") // DBGTMP
        opened = ""
        if (isTv) {
            lastFocus = key
            // Os botões ainda estão sendo medidos. Tenta de novo por um instante e cai no primário do cartão se o botão não existir mais.
            repeat(40) { i ->
                val act = if (i < 12) key.substringAfter('/') else "primary"
                if (runCatching { req(key.substringBefore('/'), act).requestFocus() }.isSuccess) return@LaunchedEffect
                kotlinx.coroutines.delay(50)
            }
        }
    }
    // Ao voltar de um painel ou diálogo, o foco volta ao botão que abriu. Também puxa de volta quando uma tela
    // aberta daqui acabou e o catálogo mudou (o que ela trouxe aparece nos cartões).
    val overlayOpen = panel != null || accSt.login != null || heroOpen || linkOpen
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(overlayOpen) {
        if (wasOpen && !overlayOpen && isTv && lastFocus.isNotEmpty()) {
            kotlinx.coroutines.delay(120)
            refocus(lastFocus)
        }
        wasOpen = overlayOpen
    }
    // O que o perfil viu em Minha Início muda fora dos fluxos. Ao voltar de outra tela os cartões se refazem.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        viewModel.refreshCatalog()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().background(Background).topInsetsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = pad, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Na TV quem volta é o Voltar do controle. O botão sai do caminho do foco.
            if (!com.joabtv.app.ui.common.LocalIsTv.current) IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = TextPrimary)
            }
            com.joabtv.app.ui.common.PageHeader("Configurações", Modifier.weight(1f), sub = "Sua Início, contas, reprodução e aparelho")
        }
        // Resumo à direita em tela larga, embaixo do conteúdo em tela estreita (.set-summary).
        val summary: @Composable () -> Unit = {
            SettingsSummary(
                profile = me.name + if (me.kids) " (infantil)" else "",
                catalog = catalog,
                tmdbOwn = viewModel.customTmdbApiKey.collectAsStateWithLifecycle().value.isNotBlank(),
                online = sourceStatus.count { it.online },
                total = sourceStatus.size,
                checking = checkingHealth,
                platform = when (currentMode) {
                    PlatformMode.TV -> "TV"
                    PlatformMode.PHONE -> "Toque · ${deviceLayout.label}"
                    PlatformMode.AUTO -> "Automático · ${deviceLayout.label}"
                },
                trakt = if (viewModel.traktConfigured) viewModel.traktUser.collectAsStateWithLifecycle().value else null,
                traktConfigured = viewModel.traktConfigured,
            )
        }
        com.joabtv.app.ui.common.ContentWithSummary(summary) { below ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = pad).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Seu catálogo reúne contas, addons e provedores por perfil.
                SettingsSection("Seu catálogo")
                if (!me.kids && !catalog.nuvio.signedIn && !catalog.stremio.signedIn && catalog.addons.total == 0) Text(
                    "Comece trazendo suas coisas de uma conta ou explore addons.",
                    color = TextSecondary, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 4.dp),
                )
                if (!me.kids) com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Extension,
                    title = "Plugins",
                    sub = "Repositórios Nuvio, provedores JavaScript e configurações por perfil",
                    onClick = onOpenPlugins,
                )
                cards.forEachIndexed { i, c ->
                    LiveCard(
                        c, requesterOf = { req(c.key, it) }, primaryRequester = req(c.key, "primary"),
                        onAct = { onCardAct(c.key, it) },
                        upTo = cards.getOrNull(i - 1)?.let { req(it.key, "primary") },
                        downTo = cards.getOrNull(i + 1)?.let { req(it.key, "primary") },
                        onFocused = { android.util.Log.d("JOTVFOCUS", "focus ${c.key}/$it t=${System.currentTimeMillis() % 100000}"); lastFocus = "${c.key}/$it" }, // DBGTMP
                    )
                }

                // Perfil ativo. Tocar abre o "Quem está assistindo?" para trocar ou editar.
                SettingsSection("Perfil")
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Person,
                    title = me.name,
                    sub = (if (me.kids) "Infantil" else "Perfil") + " · trocar ou editar perfis",
                    // Cima volta ao primário do último cartão, como Baixo saiu dele.
                    modifier = Modifier.focusProperties { up = req(cards.last().key, "primary") },
                    onClick = onOpenProfiles,
                )
                // PIN dos pais. Só mexe quem já está fora do infantil (sair do infantil já pede
                // o PIN quando existe um, então chegar aqui com infantil ativo não rola).
                if (!me.kids) {
                    var showSetPin by remember { mutableStateOf(false) }
                    val hasPin = viewModel.hasParentalPin
                    com.joabtv.app.ui.common.SettingsRow(
                        icon = Icons.Default.Lock,
                        title = if (hasPin) "Trocar PIN dos pais" else "Criar PIN dos pais",
                        sub = "Trava sair do infantil e abrir Addons, TMDB e Aparelho com o infantil ativo",
                        onClick = { showSetPin = true },
                    )
                    if (showSetPin) SetPinDialog(
                        title = if (hasPin) "Trocar PIN dos pais" else "Criar PIN dos pais",
                        onSet = { pin -> viewModel.setParentalPin(pin); showSetPin = false },
                        onDismiss = { showSetPin = false },
                    )
                }

                if (viewModel.traktConfigured) SettingsCard {
                    Text("Trakt", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    TraktSection(viewModel)
                }

                // Reprodução do perfil ativo. Ordena as fontes e limita a qualidade escolhida no Assistir.
                SettingsSection("Reprodução")
                val audio by viewModel.audioPref.collectAsStateWithLifecycle()
                val maxQ by viewModel.maxQuality.collectAsStateWithLifecycle()
                val heroTrailer by viewModel.heroTrailer.collectAsStateWithLifecycle()
                SettingsCard {
                    PrefRow("Áudio preferido", listOf("any" to "Qualquer", "dub" to "Dublado", "leg" to "Legendado"), audio, viewModel::setAudio)
                    Spacer(Modifier.height(14.dp))
                    PrefRow("Qualidade máxima", listOf(0 to "Sem limite", 2160 to "4K", 1080 to "1080p", 720 to "720p"), maxQ, viewModel::setMaxQuality)
                    Spacer(Modifier.height(14.dp))
                    val autoPick by viewModel.autoPick.collectAsStateWithLifecycle()
                    PrefRow("Assistir escolhe por", listOf("quality" to "Melhor qualidade", "addon" to "Ordem dos addons"), autoPick, viewModel::setAutoPick)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (autoPick == "addon") "O primeiro da lista em Addons é o preferido e os seguintes ficam de reserva. A qualidade máxima e o áudio continuam valendo"
                        else "A melhor qualidade entre todos os addons. Em Ordem dos addons o Assistir começa pelo primeiro da lista",
                        color = TextSecondary, fontSize = 13.sp,
                    )
                }
                run {
                    val audioLang by viewModel.audioLang.collectAsStateWithLifecycle()
                    var pickAudio by remember { mutableStateOf(false) }
                    com.joabtv.app.ui.common.SettingsRow(
                        icon = Icons.Default.Translate,
                        title = "Idioma do áudio",
                        sub = (if (audioLang == "orig") "O do arquivo" else SubLangs.label(audioLang)) + ". No arquivo com mais de um idioma, o player já abre nesta faixa",
                        onClick = { pickAudio = true },
                    )
                    if (pickAudio) SubLangDialog(
                        audioLang, title = "Idioma do áudio", extra = listOf("orig" to "O do arquivo"),
                        onPick = { viewModel.setAudioLang(it); pickAudio = false }, onDismiss = { pickAudio = false },
                    )
                }
                // Celular e TV (MovieDetailScreen e TvDetailScreen seguem showDetailSources).
                run {
                    val sourcesInPlayer by viewModel.sourcesInPlayer.collectAsStateWithLifecycle()
                    com.joabtv.app.ui.common.SettingsRow(
                        icon = Icons.Default.PlayCircle,
                        // Ligada mostra a lista. Por dentro é o contrário de sourcesInPlayer (Fontes só no player).
                        title = "Fontes na página do filme e da série",
                        sub = if (!sourcesInPlayer) "Ligada. A página mostra a lista de fontes para escolher"
                            else "Desligada. A página fica com elenco e relacionados, o Assistir escolhe a fonte sozinho e a troca fica no player",
                        trailing = { Switch(checked = !sourcesInPlayer, onCheckedChange = { viewModel.setSourcesInPlayer(!it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                        onClick = { viewModel.setSourcesInPlayer(!sourcesInPlayer) },
                    )
                }
                run {
                    val autoSkip by viewModel.autoSkip.collectAsStateWithLifecycle()
                    com.joabtv.app.ui.common.SettingsRow(
                        icon = Icons.Default.SkipNext,
                        title = "Pular abertura e encerramento sozinho",
                        sub = if (autoSkip) "Em séries e animes o player pula a abertura e, no encerramento, vai para o próximo episódio. Sem marca da internet vale a abertura que você pulou antes"
                            else "Desligada. O botão Pular abertura aparece e você escolhe",
                        trailing = { Switch(checked = autoSkip, onCheckedChange = { viewModel.setAutoSkip(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                        onClick = { viewModel.setAutoSkip(!autoSkip) },
                    )
                }
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Movie,
                    title = "Trailer no destaque",
                    sub = "Toca sem som depois de 5 s parado num título da Início",
                    // A linha liga e desliga. O Switch fica fora do caminho do controle.
                    trailing = { Switch(checked = heroTrailer, onCheckedChange = { viewModel.setHeroTrailer(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setHeroTrailer(!heroTrailer) },
                )
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.TextFormat,
                    title = "Formatador das fontes",
                    sub = "Nome e descrição de cada fonte, com modelo editável",
                    onClick = onOpenStreamFormat,
                )
                // Legenda do perfil. Ligada ao abrir e o idioma em que ela liga sozinha no player.
                val subOn by viewModel.subOn.collectAsStateWithLifecycle()
                val subLang by viewModel.subLang.collectAsStateWithLifecycle()
                var pickLang by remember { mutableStateOf(false) }
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.ClosedCaption,
                    title = "Legenda ao abrir",
                    sub = if (subOn) "Liga sozinha em ${SubLangs.label(subLang)} quando o título tiver" else "Desligada. Dá para ligar no player, em Legendas",
                    trailing = { Switch(checked = subOn, onCheckedChange = { viewModel.setSubOn(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setSubOn(!subOn) },
                )
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Translate,
                    title = "Idioma da legenda",
                    sub = SubLangs.label(subLang) + ". Também aparece primeiro na lista do player",
                    onClick = { pickLang = true },
                )
                if (pickLang) SubLangDialog(subLang, onPick = { viewModel.setSubLang(it); pickLang = false }, onDismiss = { pickLang = false })
                val forcedSubs by viewModel.forcedSubs.collectAsStateWithLifecycle()
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Subtitles,
                    title = "Legenda forçada automática",
                    sub = if (forcedSubs) "Liga sozinha a faixa forçada em ${SubLangs.label(subLang)} (só as falas em outro idioma) quando a legenda completa não liga"
                        else "Desligada. Dá para escolher a faixa forçada no player, em Legendas",
                    trailing = { Switch(checked = forcedSubs, onCheckedChange = { viewModel.setForcedSubs(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setForcedSubs(!forcedSubs) },
                )
                val subAutoSync by viewModel.subAutoSync.collectAsStateWithLifecycle()
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Sync,
                    title = "Sincronia automática da legenda",
                    sub = if (subAutoSync) "Compara a legenda externa com a legenda do próprio vídeo e acerta o atraso. Na dúvida, não mexe"
                        else "Desligada. O botão Ajustar sozinho continua no player, em Legendas",
                    trailing = { Switch(checked = subAutoSync, onCheckedChange = { viewModel.setSubAutoSync(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setSubAutoSync(!subAutoSync) },
                )
                val subSize by viewModel.subSize.collectAsStateWithLifecycle()
                val subBg by viewModel.subBg.collectAsStateWithLifecycle()
                SettingsCard {
                    PrefRow("Tamanho da legenda", com.joabtv.app.ui.movies.SUB_SIZES, subSize, viewModel::setSubSize)
                    Spacer(Modifier.height(14.dp))
                    PrefRow("Fundo da legenda", listOf(true to "Com fundo", false to "Sem fundo"), subBg, viewModel::setSubBg)
                    Text(
                        "Também muda dentro do player, em Legendas.",
                        color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
                    )
                }
                SubFontRow(viewModel)

                val autoSwitch by viewModel.autoSwitch.collectAsStateWithLifecycle()
                val sourceTimeout by viewModel.sourceTimeout.collectAsStateWithLifecycle()
                val autoUpgrade by viewModel.autoUpgrade.collectAsStateWithLifecycle()
                val debridCachedOnly by viewModel.debridCachedOnly.collectAsStateWithLifecycle()
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Refresh,
                    title = "Troca automática de fonte",
                    sub = if (autoSwitch) "Pula para outra fonte caso a atual falhe ou demore para carregar" else "Desativada. O player mantém a fonte escolhida sem trocar sozinho",
                    trailing = { Switch(checked = autoSwitch, onCheckedChange = { viewModel.setAutoSwitch(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setAutoSwitch(!autoSwitch) },
                )
                if (autoSwitch) {
                    SettingsCard {
                        PrefRow(
                            "Tempo de espera de fonte lenta",
                            listOf(8 to "8 s", 12 to "12 s", 20 to "20 s", 30 to "30 s", 45 to "45 s", 60 to "60 s"),
                            sourceTimeout,
                            viewModel::setSourceTimeout,
                        )
                        Text(
                            "Tempo máximo que o player espera antes de buscar outra fonte automaticamente.",
                            color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Bolt,
                    title = "Melhoria de qualidade",
                    sub = if (autoUpgrade) "Abre até 3 fontes de link direto para medir e troca uma vez sem perder o ponto. Addon que esconde o debrid pode pôr o torrent na conta" else "Desativada. Nenhuma outra fonte é aberta para medir",
                    trailing = { Switch(checked = autoUpgrade, onCheckedChange = { viewModel.setAutoUpgrade(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setAutoUpgrade(!autoUpgrade) },
                )
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Extension,
                    title = "Debrid apenas com cache",
                    sub = if (debridCachedOnly) "Evita fontes sem cache que exigiriam baixar no servidor debrid" else "Permite todas as fontes debrid mesmo sem cache imediato",
                    trailing = { Switch(checked = debridCachedOnly, onCheckedChange = { viewModel.setDebridCachedOnly(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setDebridCachedOnly(!debridCachedOnly) },
                )
                // Cache da sessão do player. Sem escolha salva vale ligado no celular e desligado na TV, igual ao PlayCache.enabled.
                // O espaço é lido ao abrir a tela.
                val playCacheSaved by viewModel.playCache.collectAsStateWithLifecycle()
                val playCacheOn = playCacheSaved ?: !isTv
                val playCacheRoom = remember { com.joabtv.app.ui.common.playCacheBytes(runCatching { ctx.cacheDir.usableSpace }.getOrDefault(-1L)) > 0 }
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Replay,
                    title = "Voltar no vídeo sem esperar",
                    sub = when {
                        !playCacheOn -> "Desligada. Voltar no vídeo baixa o trecho de novo. Ligar grava no aparelho o mesmo tanto que o vídeo baixa"
                        playCacheRoom -> "Guarda o trecho que já tocou, até 1 GB, e apaga ao sair do player. Voltar no vídeo fica instantâneo"
                        else -> "Ligada, mas o aparelho tem menos de 1,5 GB livres. Nada é guardado até sobrar espaço"
                    },
                    trailing = { Switch(checked = playCacheOn, onCheckedChange = { viewModel.setPlayCache(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setPlayCache(!playCacheOn) },
                )

                SettingsSection("Trackers e Sincronização")
                val trackerStatus by viewModel.trackerStatus.collectAsStateWithLifecycle()
                var editTracker by remember { mutableStateOf<TrackerProvider?>(null) }
                TrackerProvider.entries.forEach { provider ->
                    val status = trackerStatus[provider] ?: TrackerStatus()
                    com.joabtv.app.ui.common.SettingsRow(
                        icon = Icons.Default.Sync,
                        title = provider.label,
                        sub = if (status.busy) "Verificando conexão…" else status.message,
                        trailing = if (status.connected) ({ Icon(Icons.Default.CheckCircle, "Conexão verificada", tint = Accent) }) else null,
                        onClick = { editTracker = provider },
                    )
                }
                editTracker?.let { provider -> TrackerDialog(provider, viewModel) { editTracker = null } }

                SettingsSection("Aparência")
                val appearance by viewModel.appearance.collectAsStateWithLifecycle()
                val showAddons by viewModel.menuAddons.collectAsStateWithLifecycle()
                AppearanceSettings(
                    appearance, viewModel::setTheme, viewModel::setMotion, viewModel::setMenu, viewModel::setUiSize,
                    showAddons, if (me.kids) null else viewModel::setMenuAddons, // o menu do perfil infantil nunca tem Addons
                )
                PosterTemplateSettings(viewModel)

                // Addons, Aparelho e TMDB somem no perfil infantil — só quem já passou pelo PIN
                // pra sair do infantil mexe nisso (ver ProfilesScreen).
                if (!me.kids) {
                SettingsSection("TV ao vivo")
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.LiveTv,
                    iconTint = Accent,
                    title = "Canais ao vivo",
                    sub = "Listas M3U e contas Xtream, com guia de programação.",
                    onClick = onOpenLive,
                )
                SettingsSection("Fontes de vídeo")
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Bolt,
                    iconTint = Accent,
                    title = "Debrid",
                    sub = "Real-Debrid, TorBox ou Premiumize. Torrent toca na hora por link direto.",
                    onClick = onOpenDebrid,
                )
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Bolt,
                    iconTint = Accent,
                    title = "Usenet (NNTP)",
                    sub = "Seu provedor Usenet e indexador Newznab. Toca direto, sem debrid.",
                    onClick = onOpenUsenet,
                )
                }

                // Status das fontes. Chama a rede, então gira e trava enquanto verifica.
                SettingsSection("Diagnóstico")
                val frameMeter by viewModel.frameMeter.collectAsStateWithLifecycle()
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Refresh,
                    title = "Medidor de quadros",
                    sub = "Mostra no canto da tela os quadros por segundo e de onde vem o tempo, para medir no aparelho",
                    trailing = { Switch(checked = frameMeter, onCheckedChange = { viewModel.setFrameMeter(it) }, modifier = Modifier.focusProperties { canFocus = false }) },
                    onClick = { viewModel.setFrameMeter(!frameMeter) },
                )
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Refresh,
                    title = if (checkingHealth) "Verificando…" else "Verificar fontes agora",
                    sub = "Confere se o TMDB e os addons estão online (DNS Cloudflare)",
                    busy = checkingHealth,
                    trailing = null,
                    onClick = { viewModel.checkSourcesHealth() },
                )
                if (sourceStatus.isNotEmpty()) SettingsCard {
                    sourceStatus.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(Modifier.size(10.dp).clip(RoundedCornerShape(999.dp)).background(if (s.online) Ok else Danger))
                            Text(s.name, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1)
                            Text(
                                if (s.online) "${s.latencyMs} ms" else s.detail,
                                color = if (s.online) TextTertiary else DangerText, fontSize = 13.sp, maxLines = 1,
                            )
                        }
                    }
                }

                // Plataforma
                if (!me.kids) {
                SettingsSection("Aparelho")
                Text(
                    "Layout atual ${deviceLayout.label}. O modo automático reconhece TV e adapta celular e tablet ao espaço disponível.",
                    fontSize = 14.sp, color = TextSecondary, lineHeight = 20.sp,
                )
                PlatformOption(
                    selected = currentMode == PlatformMode.AUTO,
                    title = "Automático",
                    subtitle = "Reconhece TV, tablet e celular e acompanha o tamanho da janela",
                    icon = Icons.Default.Devices,
                    onClick = { viewModel.setPlatformMode(PlatformMode.AUTO); onPlatformChanged() },
                )
                PlatformOption(
                    selected = currentMode == PlatformMode.TV,
                    title = "Forçar TV",
                    subtitle = "Layout de controle remoto com menu lateral",
                    icon = Icons.Default.Tv,
                    onClick = { viewModel.setPlatformMode(PlatformMode.TV); onPlatformChanged() },
                )
                PlatformOption(
                    selected = currentMode == PlatformMode.PHONE,
                    title = "Celular ou tablet",
                    subtitle = "Layout de toque adaptado ao espaço disponível",
                    icon = Icons.Default.PhoneAndroid,
                    onClick = { viewModel.setPlatformMode(PlatformMode.PHONE); onPlatformChanged() },
                )

                SettingsSection("Dados de filmes")
                val customTmdbKey by viewModel.customTmdbApiKey.collectAsStateWithLifecycle()
                var tmdbDraft by remember(customTmdbKey) { mutableStateOf(customTmdbKey) }
                var tmdbVisible by remember(customTmdbKey) { mutableStateOf(false) }
                Text(
                    if (customTmdbKey.isBlank()) "Chave padrão do app em uso. Se preferir, informe sua própria chave abaixo."
                    else "Chave pessoal em uso. Você pode trocar a chave ou restaurar o padrão do app.",
                    fontSize = 14.sp, color = TextSecondary, lineHeight = 20.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.joabtv.app.ui.common.TvTextFieldGate(Modifier.weight(1f)) { gate ->
                        OutlinedTextField(
                            value = tmdbDraft,
                            onValueChange = { tmdbDraft = it },
                            label = { Text("Sua chave TMDB (opcional)") },
                            placeholder = { Text("Cole sua chave aqui", color = TextTertiary) },
                            visualTransformation = if (tmdbVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = gate,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = Border,
                                focusedContainerColor = Surface2,
                                unfocusedContainerColor = Surface2,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedLabelColor = Accent,
                                unfocusedLabelColor = TextTertiary,
                                cursorColor = Accent,
                            ),
                        )
                    }
                    IconButton(
                        onClick = { tmdbVisible = !tmdbVisible }, enabled = tmdbDraft.isNotEmpty(),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            if (tmdbVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (tmdbVisible) "Ocultar chave pessoal" else "Mostrar chave pessoal",
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.joabtv.app.ui.common.JoabButton(
                        "Salvar chave", onClick = {
                            viewModel.setTmdbApiKey(tmdbDraft)
                            tmdbDraft = viewModel.customTmdbApiKey.value
                            tmdbVisible = false
                        },
                        enabled = tmdbDraft.isNotBlank() && tmdbDraft.trim() != customTmdbKey,
                        compact = true, tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY,
                    )
                    if (customTmdbKey.isNotBlank()) com.joabtv.app.ui.common.JoabButton(
                        "Usar chave padrão", onClick = { viewModel.setTmdbApiKey(""); tmdbDraft = ""; tmdbVisible = false },
                        compact = true,
                    )
                }
                } // !me.kids (Aparelho + TMDB)

                SettingsSection("Biblioteca")
                var backupOpen by remember { mutableStateOf(false) }
                if (backupOpen) {
                    BackupDialog(viewModel = viewModel, onDismiss = { backupOpen = false })
                }
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.Sync,
                    title = "Backup e restauração",
                    sub = "Arquivo JSON ou transferência direta pelo Wi-Fi, sem servidor",
                    onClick = { backupOpen = true },
                )
                var confirmClear by remember { mutableStateOf(false) }
                val context = androidx.compose.ui.platform.LocalContext.current
                com.joabtv.app.ui.common.SettingsRow(
                    icon = Icons.Default.History,
                    title = "Limpar Continuar assistindo",
                    sub = "Apaga posições salvas de filmes e séries. Minha Lista continua",
                    onClick = { confirmClear = true },
                )
                if (confirmClear) AlertDialog(
                    onDismissRequest = { confirmClear = false },
                    containerColor = BackgroundCard,
                    title = { Text("Limpar Continuar assistindo?", color = TextPrimary, fontWeight = FontWeight.ExtraBold) },
                    text = { Text("As posições salvas somem. Minha Lista continua.", color = TextSecondary) },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.clearContinueWatching()
                            confirmClear = false
                            android.widget.Toast.makeText(context, "Histórico limpo", android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text("Limpar", color = DangerText) }
                    },
                    dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar", color = TextSecondary) } },
                )
                SettingsSection("Sobre")
                AppUpdateSettingsRow()
                below?.let { Spacer(Modifier.height(18.dp)); it() }
            }
        }
    }

    // Diálogo de entrada, painéis Mais e O que veio, destaque e link das coleções.
    AccountOverlays(accVm, panel, { panel = it }, onOpenHome = { accVm.openHomeOnNew(); opened = "home/organize"; onOpenHomeCustomize() })
    if (heroOpen) {
        val cur by viewModel.heroSource.collectAsStateWithLifecycle()
        val options = remember { listOf("" to "Automático") + viewModel.heroChoices() }
        LiveChoice(
            "Destaque da Início", "O banner grande do topo",
            options.map { (k, label) -> Triple(label, if (k.isEmpty()) "Em alta das sugestões, ou a primeira fileira sem elas" else null, k == cur) },
            onPick = { i -> viewModel.setHeroSource(options[i].first); heroOpen = false },
            onDismiss = { heroOpen = false },
        )
    }
    if (linkOpen) {
        com.joabtv.app.ui.collections.CollectionImportDialog(
            st = colSt, initialMode = "url",
            onPaste = colVm::importText, onUrl = colVm::importUrl,
            onNuvio = {
                linkOpen = false
                if (colSt.nuvioLogged) accVm.runAndTell(Account.NUVIO, listOf(ImportPart.COLLECTIONS))
                else accountAct(accVm, Account.NUVIO, "login", { panel = it }, ImportPart.COLLECTIONS)
            },
            onDismiss = { linkOpen = false },
        )
        // Trouxe, fecha o diálogo e avisa. O erro fica no diálogo.
        LaunchedEffect(colSt.message) {
            colSt.message?.let { android.widget.Toast.makeText(ctx, it, android.widget.Toast.LENGTH_LONG).show(); colVm.clearMessage(); linkOpen = false }
        }
    }
}

/** Resumo das configurações (.set-summary). Logo, versão, o estado do catálogo e do aparelho. */
@Composable
private fun SettingsSummary(
    profile: String,
    catalog: CatalogState,
    tmdbOwn: Boolean,
    online: Int,
    total: Int,
    checking: Boolean,
    platform: String,
    trakt: String?,
    traktConfigured: Boolean,
) {
    fun tone(t: TagTone?) = when (t) { TagTone.ON -> Ok; TagTone.WARN -> Gold; TagTone.BAD -> DangerText; null -> TextPrimary }
    com.joabtv.app.ui.common.SummaryCard {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 16.dp)) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(com.joabtv.app.R.drawable.jotv_logo), "JOTV",
                modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)),
            )
            Column(Modifier.padding(start = 14.dp)) {
                Text("JOTV", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text("Versão ${com.joabtv.app.BuildConfig.VERSION_NAME}", color = TextTertiary, fontSize = 13.sp)
            }
        }
        if (!catalog.kids) {
            com.joabtv.app.ui.common.Eyebrow("Seu catálogo", Modifier.padding(bottom = 6.dp))
            com.joabtv.app.ui.common.SummaryRow("Fileiras na Início", catalog.home.rows.toString())
            Account.entries.forEach { a ->
                val (text, t) = accountShort(a, catalog.snap(a), catalog.log[a], catalog.running[a.key])
                com.joabtv.app.ui.common.SummaryRow(a.label, text, tone(t))
            }
            // Vermelho só quando há addon e todos estão parados.
            val ad = catalog.addons
            com.joabtv.app.ui.common.SummaryRow(
                "Addons", if (ad.total == 0) "Nenhum" else countOf(ad.active, "ativo", "ativos"),
                if (ad.total > 0 && ad.active == 0) DangerText else TextPrimary,
            )
            com.joabtv.app.ui.common.SummaryRow("Coleções", if (catalog.cols.count == 0) "Nenhuma" else catalog.cols.count.toString())
            Spacer(Modifier.height(14.dp))
        }
        com.joabtv.app.ui.common.SummaryRow("Perfil", profile)
        com.joabtv.app.ui.common.SummaryRow(
            "Fontes online",
            if (checking) "Verificando…" else if (total == 0) "Sem teste" else "$online de $total",
            if (checking || total == 0) TextPrimary else if (online == total) Ok else DangerText,
        )
        if (!catalog.kids) com.joabtv.app.ui.common.SummaryRow("Chave TMDB", if (tmdbOwn) "Própria" else "Padrão")
        com.joabtv.app.ui.common.SummaryRow("Aparelho", platform)
        if (traktConfigured) com.joabtv.app.ui.common.SummaryRow("Trakt", trakt?.ifBlank { "Conectado" } ?: "Desconectado", if (trakt != null) Ok else TextPrimary)
        Text(
            "As escolhas de reprodução valem só para o perfil ativo.",
            color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun SettingsSection(text: String) = com.joabtv.app.ui.common.SettingsSection(text)

/** Bloco com fundo de cartão para agrupar controles que não são uma linha só. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(BackgroundCard2).padding(16.dp),
        content = content,
    )
}

@Composable
internal fun AppearanceSettings(
    appearance: com.joabtv.app.data.local.AppearancePreferences,
    onTheme: (com.joabtv.app.data.local.AppTheme) -> Unit,
    onMotion: (com.joabtv.app.data.local.InterfaceMotion) -> Unit,
    onMenu: ((com.joabtv.app.data.local.MenuStyle) -> Unit)? = null,
    onSize: ((com.joabtv.app.data.local.InterfaceSize) -> Unit)? = null,
    showAddons: Boolean = true,
    onShowAddons: ((Boolean) -> Unit)? = null,
) {
    SettingsCard {
        PrefRow("Tema", com.joabtv.app.data.local.AppTheme.entries.map { it to it.label }, appearance.theme, onTheme, tonal = true)
        Spacer(Modifier.height(18.dp))
        PrefRow("Movimento da interface", com.joabtv.app.data.local.InterfaceMotion.entries.map { it to it.label }, appearance.motion, onMotion, tonal = true)
        Text(
            "Suave usa transições curtas. Reduzido torna a navegação mais direta. A opção Remover animações do aparelho tem prioridade.",
            color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
        )
        // Só a TV e o desktop têm menu para escolher. O celular no toque segue com a barra embaixo.
        if (onMenu != null && com.joabtv.app.ui.common.LocalIsTv.current) {
            Spacer(Modifier.height(18.dp))
            PrefRow("Menu", com.joabtv.app.data.local.MenuStyle.entries.map { it to it.label }, appearance.menu, onMenu, tonal = true)
            Text(
                "Cápsula na lateral, barra no topo da tela ou lateral escondida.",
                color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
            )
            if (onShowAddons != null) {
                Spacer(Modifier.height(18.dp))
                PrefRow("Aba Addons no menu", listOf(true to "Mostrar", false to "Ocultar"), showAddons, onShowAddons, tonal = true)
                Text(
                    "Ocultando, os addons continuam em Configurações, em Seu catálogo.",
                    color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        // O tamanho vale só na TV, onde tudo é medido pela largura da tela. A linha da tela ajuda a achar a causa quando alguém relata texto pequeno.
        if (onSize != null && com.joabtv.app.ui.common.LocalIsTv.current) {
            val metrics = androidx.compose.ui.platform.LocalContext.current.resources.displayMetrics
            Spacer(Modifier.height(18.dp))
            PrefRow("Tamanho da interface", com.joabtv.app.data.local.InterfaceSize.entries.map { it to it.label }, appearance.uiSize, onSize, tonal = true)
            Text(
                "Aumenta o texto, os cartões e as margens juntos. Em TV pequena ou vista de longe, use Grande. " +
                    "Esta tela tem ${metrics.widthPixels} x ${metrics.heightPixels} pixels a ${metrics.densityDpi} dpi.",
                color = TextTertiary, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/**
 * Pôster pronto de um serviço como o PostersPlus, com nota, selos e faixas já desenhados na imagem. O modelo é um
 * link com marcadores como {tmdb_id?}, {imdb_id?}, {id}, {type} e {shape}. Com a arte pronta o app tira os selos
 * dele para não sobrepor. O link leva chaves de API, então fica só neste aparelho e fora do backup.
 */
@Composable
internal fun PosterTemplateSettings(viewModel: SettingsViewModel) {
    val template by viewModel.posterTemplate.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    com.joabtv.app.ui.common.SettingsRow(
        icon = Icons.Default.Image,
        title = "Pôster personalizado",
        sub = if (template.isBlank()) "Desligado. Cole o link de um serviço como o PostersPlus para ter pôster com nota e selos já desenhados."
        else "Ligado. O pôster vem do serviço do seu link e o app tira os selos dele para não sobrepor.",
        trailing = if (template.isNotBlank()) ({ Icon(Icons.Default.CheckCircle, "Ligado", tint = Accent) }) else null,
        onClick = { editing = true },
    )
    if (editing) PosterTemplateDialog(
        current = template,
        onSave = { viewModel.setPosterTemplate(it); editing = false },
        onDismiss = { editing = false },
    )
}

@Composable
private fun PosterTemplateDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var draft by remember { mutableStateOf(current) }
    val valid = com.joabtv.app.data.poster.PosterTemplate.isValid(draft)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BackgroundCard,
        title = { Text("Pôster personalizado", color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Cole o link do serviço de pôster, com os marcadores {tmdb_id?}, {imdb_id?}, {id}, {type} e {shape}. " +
                        "Com {shape} no link o pôster também vale para cartões em paisagem. O link fica só neste aparelho e não entra no backup.",
                    color = TextSecondary,
                )
                com.joabtv.app.ui.common.TvTextFieldGate(Modifier.fillMaxWidth()) { gate ->
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Link do modelo") },
                        placeholder = { Text("https://", color = TextTertiary) },
                        singleLine = true,
                        isError = !valid,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, autoCorrectEnabled = false,
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent, unfocusedBorderColor = Border,
                            focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                        ),
                        modifier = gate,
                    )
                }
                if (!valid) Text("O link precisa começar com http:// ou https:// e não ter espaço.", color = Danger)
                TextButton(onClick = { draft = com.joabtv.app.data.poster.PosterTemplate.PRESET_PUBLIC }) {
                    Text("Usar o PostersPlus público")
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(draft.trim()) }) { Text("Salvar") } },
        dismissButton = {
            Row {
                if (current.isNotBlank()) TextButton(onClick = { onSave("") }) { Text("Desligar") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
}

/**
 * Conta do Trakt do perfil ativo. Conectar mostra o código para digitar em trakt.tv/activate.
 * Botão de rede marca na hora, gira "Salvando…" e trava o segundo toque até a resposta.
 */
@Composable
internal fun TraktSection(viewModel: SettingsViewModel) {
    val user by viewModel.traktUser.collectAsStateWithLifecycle()
    val busy by viewModel.traktBusy.collectAsStateWithLifecycle()
    val code by viewModel.traktCode.collectAsStateWithLifecycle()
    var confirmDisconnect by remember { mutableStateOf(false) }
    Text(
        if (user == null) "Junta a Minha Lista, o ponto onde parou e os episódios vistos com o celular, a TV e o site."
        else "Conectado${if (user.isNullOrBlank()) "" else " como $user"}. Sincroniza ao abrir a Início.",
        fontSize = 14.sp, color = TextSecondary, lineHeight = 20.sp,
    )
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BusyButton(
            label = if (user == null) "Conectar" else "Sincronizar agora",
            busyLabel = busy,
            onClick = { if (user == null) viewModel.traktConnect() else viewModel.traktSync() },
        )
        if (user != null && busy == null) {
            com.joabtv.app.ui.common.JoabButton("Desconectar", { confirmDisconnect = true }, compact = true)
        }
    }
    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        containerColor = BackgroundCard,
        title = { Text("Desconectar do Trakt?", color = TextPrimary, fontWeight = FontWeight.ExtraBold) },
        text = { Text("O que já foi sincronizado continua neste aparelho.", color = TextSecondary) },
        confirmButton = {
            TextButton(onClick = { viewModel.traktLogout(); confirmDisconnect = false }) { Text("Desconectar", color = DangerText) }
        },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancelar", color = TextSecondary) } },
    )
    code?.let { c ->
        AlertDialog(
            onDismissRequest = viewModel::traktCancel,
            containerColor = BackgroundCard,
            title = { Text("Conectar ao Trakt", color = TextPrimary) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("Abra no celular ou no computador", color = TextSecondary, fontSize = 13.sp)
                    Text(c.url.removePrefix("https://"), color = Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    Text("e digite o código", color = TextSecondary, fontSize = 13.sp)
                    Text(c.userCode, color = TextPrimary, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 4.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                        Text("Aguardando confirmação…", color = TextTertiary, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = viewModel::traktCancel) { Text("Cancelar", color = TextSecondary) } },
        )
    }
}

/** Botão de chamada de rede. Com [busyLabel] gira, mostra o texto e não aceita outro toque. */
@Composable
private fun BusyButton(label: String, busyLabel: String?, onClick: () -> Unit) {
    com.joabtv.app.ui.common.JoabButton(
        label, onClick, icon = Icons.Default.Sync, tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY,
        busy = busyLabel != null, busyLabel = busyLabel ?: "", compact = true,
    )
}

/** Lista dos idiomas de legenda. Na TV o foco já começa no idioma atual. */
@Composable
private fun SubLangDialog(
    current: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Idioma da legenda",
    /** Opções antes dos idiomas, como "O do arquivo" no idioma do áudio. */
    extra: List<Pair<String, String>> = emptyList(),
) {
    val langs = extra + SubLangs.all.map { it.key to it.label }
    val start = langs.indexOfFirst { it.first == current }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (start - 2).coerceAtLeast(0))
    val isTv = com.joabtv.app.ui.common.LocalIsTv.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BackgroundCard,
        title = { Text(title, color = TextPrimary, fontWeight = FontWeight.ExtraBold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), state = list, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(langs, key = { _, l -> l.first }) { i, l ->
                    val fr = remember { FocusRequester() }
                    LangOption(l.second, l.first == current, Modifier.focusRequester(fr)) { onPick(l.first) }
                    // No celular o toque basta. Foco puxado ali acenderia a borda sem ninguém pedir.
                    if (isTv && i == start) LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar", color = TextSecondary) } },
    )
}

@Composable
private fun LangOption(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (focused || selected) AccentSoft else Color.Transparent)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Default.Check, "Selecionado", tint = Accent)
    }
}

/** Uma preferência de escolha única em pílulas. Salva na hora (é local, sem rede). */
@Composable
internal fun <T> PrefRow(title: String, options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit, tonal: Boolean = false) {
    Text(title, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) ->
            com.joabtv.app.ui.common.FilterChipPill(label, v == value, onClick = { onPick(v) }, tonal = tonal)
        }
    }
}

/** Opção de aparelho. Selecionada em azul suave com a borda azul e o check. */
@Composable
private fun PlatformOption(
    selected: Boolean,
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    com.joabtv.app.ui.common.SettingsRow(
        icon = icon,
        title = title,
        sub = subtitle,
        iconTint = if (selected) Accent else TextSecondary,
        modifier = if (selected) Modifier.border(1.dp, Accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp)) else Modifier,
        trailing = if (selected) ({ Icon(Icons.Default.CheckCircle, "Selecionado", tint = Accent) }) else null,
        onClick = onClick,
    )
}

@Composable
internal fun TrackerDialog(provider: TrackerProvider, viewModel: SettingsViewModel, onDismiss: () -> Unit) {
    val current = remember(provider) { viewModel.trackerToken(provider) }
    // O MDBList aceita código (padrão) ou a chave da API como alternativa.
    val keyField = !provider.needsClientId || provider == TrackerProvider.MDBLIST
    // Token de login por código não aparece no campo da chave, senão seria salvo de novo como chave.
    var text by remember(provider) { mutableStateOf(if (viewModel.trackerUsesCode(provider)) "" else current) }
    var clientId by remember(provider) { mutableStateOf(viewModel.trackerClientId(provider)) }
    val needsSetup = remember(provider) { clientId.isBlank() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var deviceCode by remember { mutableStateOf<com.joabtv.app.data.remote.MultiTrackerService.DeviceCode?>(null) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val states by viewModel.trackerStatus.collectAsStateWithLifecycle()
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val tv = com.joabtv.app.ui.common.LocalIsTv.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BackgroundCard,
        title = { Text(provider.label, color = TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (deviceCode == null) Text(when {
                    provider == TrackerProvider.MDBLIST -> "Entre com um código no celular. Se preferir, cole a chave da API da sua conta mais abaixo. A conexão só é salva depois que o serviço aceitar."
                    provider.needsClientId -> "Entre com um código no celular. A conexão só é salva depois que o serviço aceitar."
                    else -> "Gere uma chave na sua conta e cole abaixo. A conexão só é salva depois que o serviço aceitar."
                }, color = TextSecondary)
                if (provider.needsClientId) {
                    if (needsSetup) {
                    Text(when (provider) {
                        TrackerProvider.SIMKL -> "A integração precisa do ID de um aplicativo Simkl AUTH V2."
                        TrackerProvider.MDBLIST -> "Use o ID do aplicativo Device Code registrado no MDBList."
                        else -> "Use o ID do aplicativo registrado no WeTrakr. A chave de aplicativo e o token de usuário são diferentes."
                    }, color = TextSecondary)
                    OutlinedTextField(value = clientId, onValueChange = { clientId = it }, enabled = !busy,
                        label = { Text("ID do aplicativo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    Button(enabled = !busy && clientId.isNotBlank(), onClick = {
                        busy = true
                        error = null
                        deviceCode = null
                        scope.launch {
                            try {
                                val code = viewModel.startTrackerLogin(provider, clientId)
                                deviceCode = code
                                if (viewModel.waitTrackerLogin(provider, code)) onDismiss()
                                else error = states[provider]?.message ?: "Não foi possível autorizar o código"
                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                            catch (_: Exception) { error = if (needsSetup) "Não foi possível gerar o código. Confira o ID do aplicativo e tente novamente"
                                else "Não foi possível gerar o código. Confira a conexão e tente novamente" }
                            finally { busy = false }
                        }
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (busy) "Aguardando autorização…" else "Entrar com código")
                    }
                }
                deviceCode?.let { code ->
                    if (tv) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        QrCode(code.url, Modifier.size(144.dp), "Código para conectar ${provider.label}")
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Escaneie com o celular", color = TextPrimary)
                            Text(code.code, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                            Text(when (provider) {
                                TrackerProvider.SIMKL -> "Ou abra simkl.com/pin e digite o código"
                                TrackerProvider.MDBLIST -> "Ou abra mdblist.com/oauth/device e digite o código"
                                else -> "Ou abra wetrakr.com/activate e digite o código"
                            }, color = TextSecondary)
                        }
                    } else {
                        Text(code.code, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        TextButton(onClick = { uriHandler.openUri(code.url) }) { Text("Abrir página de autorização") }
                    }
                    Text("Fechar esta janela cancela a espera.", color = TextSecondary)
                }
                if (keyField) OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    enabled = !busy,
                    label = { Text("Chave da API") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Border,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = Danger) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (keyField) TextButton(enabled = !busy && text.isNotBlank(), onClick = {
                busy = true
                error = null
                scope.launch {
                    try {
                        if (viewModel.connectTracker(provider, text, clientId)) onDismiss()
                        else error = states[provider]?.message ?: "A credencial não foi aceita"
                    } finally { busy = false }
                }
            }) { Text(if (busy) "Verificando…" else "Verificar e conectar", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            Row {
                if (current.isNotBlank()) TextButton(enabled = !busy, onClick = { confirmDisconnect = true }) { Text("Desconectar", color = Danger) }
                TextButton(onClick = onDismiss) { Text(if (busy) "Cancelar" else "Fechar", color = TextSecondary) }
            }
        },
    )
    if (confirmDisconnect) AlertDialog(
        onDismissRequest = { confirmDisconnect = false },
        containerColor = BackgroundCard,
        title = { Text("Desconectar?", color = TextPrimary, fontWeight = FontWeight.ExtraBold) },
        text = { Text(if (provider.needsClientId && !keyField) "Será necessário autorizar um novo código para sincronizar."
            else if (provider == TrackerProvider.MDBLIST) "Será necessário entrar com um código ou informar a chave novamente para sincronizar."
            else "Será necessário informar a chave novamente para sincronizar.", color = TextSecondary) },
        confirmButton = {
            TextButton(onClick = { confirmDisconnect = false; viewModel.disconnectTracker(provider); onDismiss() }) { Text("Desconectar", color = Danger) }
        },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancelar", color = TextSecondary) } },
    )
}

/**
 * Fonte da legenda. Sem fonte própria, tocar abre o seletor de arquivos (.ttf ou .otf). Com fonte própria, tocar pergunta se
 * troca ou volta à padrão. O arquivo é copiado e conferido fora da tela, com a linha girando e o segundo toque travado.
 */
@Composable
private fun SubFontRow(viewModel: SettingsViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val name by viewModel.subFont.collectAsStateWithLifecycle()
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    fun say(msg: String) = android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.joabtv.app.ui.movies.SubFonts.import(ctx, uri) }
            busy = false
            r.onSuccess { viewModel.setSubFont(it); say("Legenda com a fonte $it") }
                .onFailure { say(it.message ?: "Não deu para usar essa fonte") }
        }
    }
    fun openPicker() {
        // O tipo de arquivo de fonte varia entre gerenciadores (muitos mandam octet-stream). A extensão e a assinatura são conferidas depois.
        try { pick.launch(arrayOf("font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream")) }
        catch (e: android.content.ActivityNotFoundException) { say("Este aparelho não tem seletor de arquivos") }
    }
    com.joabtv.app.ui.common.SettingsRow(
        icon = Icons.Default.TextFormat,
        title = "Fonte da legenda",
        sub = if (busy) "Salvando…" else if (name.isBlank()) "Fonte do app. Toque para escolher um arquivo .ttf ou .otf" else "$name. Toque para trocar ou voltar à fonte do app",
        trailing = { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) },
        onClick = { if (!busy) { if (name.isBlank()) openPicker() else ask = true } },
    )
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("Fonte da legenda") },
        text = { Text("Agora a legenda usa $name.") },
        confirmButton = { TextButton(onClick = { ask = false; openPicker() }) { Text("Escolher outro arquivo") } },
        dismissButton = { TextButton(onClick = { ask = false; com.joabtv.app.ui.movies.SubFonts.clear(ctx); viewModel.setSubFont(""); say("Legenda com a fonte do app") }) { Text("Voltar à fonte do app") } },
    )
}
