package com.joabtv.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.usenet.NewznabClient
import com.joabtv.app.data.usenet.NntpConnection
import com.joabtv.app.data.usenet.UsenetConfigRepository
import com.joabtv.app.data.usenet.UsenetIndexer
import com.joabtv.app.data.usenet.UsenetServer
import com.joabtv.app.data.usenet.cleanUsenetHost
import com.joabtv.app.ui.common.*
import com.joabtv.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class UsenetViewModel @Inject constructor(private val repo: UsenetConfigRepository) : ViewModel() {
    val config = repo.config
    /** Chave do item ocupado ("test:host", "save") e o aviso do último resultado. */
    data class Ui(val busy: String? = null, val message: String? = null)
    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()
    private val newznab by lazy { NewznabClient(com.joabtv.app.data.remote.AppDns.mediaClient) { repo.config.value.userAgent } }

    private fun put(change: (com.joabtv.app.data.usenet.UsenetConfig) -> com.joabtv.app.data.usenet.UsenetConfig, done: String) {
        if (_ui.value.busy != null) return
        _ui.value = Ui(busy = "save")
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { repo.save(change(repo.config.value)) } }
            _ui.value = Ui(message = r.fold({ done }, { it.message ?: "Não foi possível salvar." }))
        }
    }

    fun addServer(s: UsenetServer) = put({ c -> c.copy(servers = c.servers + s.copy(priority = c.servers.size)) }, "Provedor salvo.")
    fun removeServer(i: Int) = put({ c -> c.copy(servers = c.servers.filterIndexed { j, _ -> j != i }) }, "Provedor removido.")
    fun toggleServer(i: Int) = put({ c -> c.copy(servers = c.servers.mapIndexed { j, s -> if (j == i) s.copy(enabled = !s.enabled) else s }) }, "Pronto.")
    fun addIndexer(x: UsenetIndexer) = put({ c -> c.copy(indexers = c.indexers + x) }, "Indexador salvo.")
    fun setUserAgent(ua: String) = put({ c -> c.copy(userAgent = NewznabClient.cleanUserAgent(ua)) },
        if (ua.isBlank()) "Voltou ao user agent padrão." else "User agent salvo.")
    fun removeIndexer(i: Int) = put({ c -> c.copy(indexers = c.indexers.filterIndexed { j, _ -> j != i }) }, "Indexador removido.")
    fun toggleIndexer(i: Int) = put({ c -> c.copy(indexers = c.indexers.mapIndexed { j, x -> if (j == i) x.copy(enabled = !x.enabled) else x }) }, "Pronto.")
    /** Passa para a prioridade seguinte, de 1 (a mais alta) a 5, e volta ao 1. */
    fun nextIndexerPriority(i: Int) = put(
        { c -> c.copy(indexers = c.indexers.mapIndexed { j, x -> if (j == i) x.copy(priority = x.priority.coerceIn(1, 5) % 5 + 1) else x }) },
        "Prioridade salva. Versão repetida sai primeiro do indexador de número menor.",
    )

    /** Conecta e faz o login no provedor, sem baixar nada. */
    fun test(s: UsenetServer) {
        if (_ui.value.busy != null) return
        _ui.value = Ui(busy = "test:${s.host}")
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { NntpConnection(s, 15_000).use { it.connect() } } }
            _ui.value = Ui(message = r.fold({ "Conectou em ${s.host} e o login foi aceito." }, { it.message ?: "Falha ao conectar em ${s.host}." }))
        }
    }

    /** Uma busca no indexador por um filme conhecido. Confere endereço e chave sem baixar NZB. */
    fun testIndexer(x: UsenetIndexer) {
        if (_ui.value.busy != null) return
        _ui.value = Ui(busy = "idx:${x.url}")
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { newznab.searchMovie(x, TEST_IMDB).size } }
            _ui.value = Ui(message = r.fold({ "${x.name} aceitou a chave e achou $it resultados no filme de teste." },
                { NewznabClient.redact(it.message).ifBlank { "Falha ao buscar em ${x.name}." } }))
        }
    }

    private companion object {
        /** Um Sonho de Liberdade. Todo indexador tem, então zero resultado é sinal de problema. */
        const val TEST_IMDB = "tt0111161"
    }
}

@Composable
fun UsenetScreen(onBack: () -> Unit, vm: UsenetViewModel = hiltViewModel()) {
    val cfg by vm.config.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tv = LocalIsTv.current
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("563") }
    var tls by remember { mutableStateOf(true) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var conns by remember { mutableStateOf("8") }
    var idxName by remember { mutableStateOf("") }
    var idxUrl by remember { mutableStateOf("") }
    var idxKey by remember { mutableStateOf("") }
    var idxPath by remember { mutableStateOf("/api") }
    var ua by remember(cfg.userAgent) { mutableStateOf(cfg.userAgent) }
    val saving = ui.busy == "save"
    val free = ui.busy == null
    // Remover tira da tela o botão que tinha o foco. Na TV o foco vai para o Salvar da mesma seção, senão o controle ficaria sem foco.
    val saveServerFocus = remember { FocusRequester() }
    val saveIndexerFocus = remember { FocusRequester() }
    fun focusAfterRemove(target: FocusRequester) { if (tv) runCatching { target.requestFocus() } }
    // Na TV o Salvar ocupa a largura toda. A busca de foco do Compose mede pelo centro, e o botão estreito à esquerda perdia
    // para a linha larga logo abaixo (o foco pulava do campo Senha direto para os indexadores e voltava para a Senha).
    fun saveModifier(target: FocusRequester) = if (tv) Modifier.fillMaxWidth().focusRequester(target) else Modifier

    Column(Modifier.fillMaxSize().background(Background).topInsetsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = pagePadding(), vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!tv) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = TextPrimary) }
            PageHeader("Usenet (NNTP)", Modifier.weight(1f), sub = "Toca direto do seu provedor Usenet, sem debrid. Precisa de um provedor e de um indexador Newznab.")
        }
        // O resultado de Testar ficava no fim da lista e saía da vista de quem tocou no alto. Fixo sob o cabeçalho, aparece sempre.
        ui.message?.let { m -> Text(m, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = pagePadding()).padding(bottom = 8.dp)) }
        val summary: @Composable () -> Unit = {
            SummaryCard {
                Eyebrow("Como funciona")
                Spacer(Modifier.height(8.dp))
                Text("1. Cadastre o provedor (servidor, usuário e senha) e toque em Testar.", color = TextSecondary, fontSize = 13.sp)
                Text("2. Cadastre o indexador com o endereço, a chave da API e, se ele pedir outro, o caminho da API (vazio quando o endereço já é o da API).", color = TextSecondary, fontSize = 13.sp)
                Text("3. Abra um filme ou episódio. As fontes aparecem com o selo NNTP.", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text("A mesma versão em dois indexadores vira um resultado só. O NZB sai do de prioridade 1 e o outro fica de reserva.", color = TextTertiary, fontSize = 12.sp)
                Text("Lançamento em RAR compactado ou com senha não toca direto.", color = TextTertiary, fontSize = 12.sp)
                Text("Para levar à TV, use o backup com Incluir chaves e sessões. Sem essa opção senha, usuário e chave ficam de fora.",
                    color = TextTertiary, fontSize = 12.sp)
            }
        }
        ContentWithSummary(summary) { below ->
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = pagePadding()), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Chaves fixas. Sem elas o formulário mudava de posição quando um provedor entrava e o foco da TV se perdia.
                item(key = "servers") { SettingsSection("Provedores") }
                items(cfg.servers.size, key = { "server$it" }) { i ->
                    val s = cfg.servers[i]
                    UsenetItem(
                        Icons.Default.Storage, title = "${s.host}:${s.port}" + if (i > 0) " · reserva" else "",
                        sub = listOf(s.user, "${s.connections} conexões", if (s.tls) "TLS" else "sem TLS").filter { it.isNotBlank() }.joinToString(" · "),
                        on = s.enabled, testing = ui.busy == "test:${s.host}", free = free,
                        onTest = { vm.test(s) }, onToggle = { vm.toggleServer(i) }, onRemove = { vm.removeServer(i); focusAfterRemove(saveServerFocus) },
                    )
                }
                item(key = "serverForm") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (cfg.servers.isEmpty()) "Adicionar provedor" else "Adicionar provedor de reserva", color = TextPrimary, fontSize = 15.sp)
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(host, { host = it.trim().take(253) }, label = { Text("Servidor (ex. news.provedor.com)") }, singleLine = true, modifier = gate) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TvTextFieldGate(Modifier.weight(1f)) { gate -> OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text("Porta") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = gate) }
                            TvTextFieldGate(Modifier.weight(1f)) { gate -> OutlinedTextField(conns, { conns = it.filter(Char::isDigit).take(2) }, label = { Text("Conexões") }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = gate) }
                            Text("TLS", color = TextSecondary, fontSize = 13.sp)
                            Switch(checked = tls, onCheckedChange = { tls = it; port = if (it) "563" else "119" })
                        }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(user, { user = it.take(200) }, label = { Text("Usuário") }, singleLine = true, modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(pass, { pass = it.take(200) }, label = { Text("Senha") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = gate) }
                        // Só o domínio, como nos outros players. https://, caminho, usuário e porta colados saem.
                        val okServer = cleanUsenetHost(host).isNotEmpty() && (port.toIntOrNull() ?: 0) in 1..65535
                        JoabButton("Salvar provedor", {
                            // Usuário e senha colados trazem espaço no fim, e o provedor recusa o login por causa dele.
                            vm.addServer(UsenetServer(host = cleanUsenetHost(host), port = port.toInt(), tls = tls, user = user.trim(), password = pass.trim(),
                                connections = (conns.toIntOrNull() ?: 8).coerceIn(1, 50)))
                            host = ""; user = ""; pass = ""
                        }, saveModifier(saveServerFocus), icon = Icons.Default.Add, tone = ButtonTone.PRIMARY, compact = true, busy = saving, enabled = okServer && free)
                    }
                }
                item(key = "indexers") { SettingsSection("Indexadores") }
                items(cfg.indexers.size, key = { "indexer$it" }) { i ->
                    val x = cfg.indexers[i]
                    UsenetItem(
                        Icons.Default.Search, title = x.name,
                        sub = NewznabClient.redact(x.url) + (x.apiPath?.takeIf { it != "/api" }?.let { " · caminho " + it.ifEmpty { "nenhum" } } ?: ""),
                        on = x.enabled, testing = ui.busy == "idx:${x.url}", free = free,
                        onTest = { vm.testIndexer(x) }, onToggle = { vm.toggleIndexer(i) }, onRemove = { vm.removeIndexer(i); focusAfterRemove(saveIndexerFocus) },
                        priority = x.priority, onPriority = { vm.nextIndexerPriority(i) },
                    )
                }
                item(key = "indexerForm") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Adicionar indexador Newznab", color = TextPrimary, fontSize = 15.sp)
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxName, { idxName = it.take(60) }, label = { Text("Nome") }, singleLine = true, modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxUrl, { idxUrl = it.trim().take(300) }, label = { Text("Endereço (ex. https://api.indexador.com)") }, singleLine = true, modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxKey, { idxKey = it.trim().take(200) }, label = { Text("Chave da API") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxPath, { idxPath = it.trim().take(100) }, label = { Text("Caminho da API (padrão /api)") }, singleLine = true, modifier = gate) }
                        val okIdx = idxName.isNotBlank() && idxUrl.startsWith("http") && idxKey.isNotBlank()
                        JoabButton("Salvar indexador", {
                            vm.addIndexer(UsenetIndexer(idxName, idxUrl, idxKey, apiPath = idxPath)); idxName = ""; idxUrl = ""; idxKey = ""; idxPath = "/api"
                        }, saveModifier(saveIndexerFocus), icon = Icons.Default.Add, tone = ButtonTone.PRIMARY, compact = true, busy = saving, enabled = okIdx && free)
                    }
                }
                item(key = "advanced") { SettingsSection("Avançado") }
                item(key = "userAgent") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Alguns indexadores recusam o pedido sem um user agent de navegador. Vale para a busca e o download do NZB. Vazio usa o padrão do JOTV.",
                            color = TextSecondary, fontSize = 13.sp)
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate ->
                            OutlinedTextField(ua, { ua = it.take(200) }, label = { Text("User agent dos pedidos ao indexador") },
                                placeholder = { Text(NewznabClient.DEFAULT_USER_AGENT) }, singleLine = true, modifier = gate)
                        }
                        JoabButton("Salvar user agent", { vm.setUserAgent(ua) }, if (tv) Modifier.fillMaxWidth() else Modifier, compact = true,
                            busy = saving, enabled = ua != cfg.userAgent && free)
                    }
                }
                below?.let { item(key = "below") { it() } }
            }
        }
    }
}

/**
 * Provedor ou indexador com Testar, Ligar ou Desligar e Remover. A linha não recebe foco, senão o controle da TV nunca chegava
 * nos botões dentro dela (a busca de foco do Compose não entra num filho do item focado). Na TV são três botões com anel de
 * foco. No celular ficam o Testar, o interruptor e a lixeira, embaixo da linha para o nome não sumir na tela estreita.
 */
@Composable
private fun UsenetItem(
    icon: ImageVector, title: String, sub: String, on: Boolean, testing: Boolean, free: Boolean,
    onTest: () -> Unit, onToggle: () -> Unit, onRemove: () -> Unit,
    priority: Int = 0, onPriority: (() -> Unit)? = null,
) {
    val tv = LocalIsTv.current
    val actions: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            JoabButton("Testar", onTest, icon = Icons.Default.NetworkCheck, compact = true, busy = testing, busyLabel = "Testando…", enabled = free)
            // Só o indexador tem prioridade. O toque passa para a seguinte (de 1 a 5 e volta), sem teclado, para servir ao controle da TV.
            if (onPriority != null) JoabButton("Prioridade $priority", onPriority, compact = true, enabled = free)
            if (tv) {
                // Tom neutro. O azul de ligado sumia no destaque da linha com o foco. O estado aparece no texto e no ícone da linha.
                JoabButton(if (on) "Desligar" else "Ligar", onToggle, compact = true, enabled = free)
                JoabButton("Remover", onRemove, icon = Icons.Default.Delete, compact = true, enabled = free)
            } else {
                Switch(checked = on, onCheckedChange = { onToggle() }, enabled = free)
                IconButton(onClick = onRemove, enabled = free) { Icon(Icons.Default.Delete, "Remover", tint = TextSecondary) }
            }
        }
    }
    if (tv) {
        SettingsRow(icon, title, sub = sub, iconTint = if (on) Accent else TextTertiary, trailing = actions)
    } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingsRow(icon, title, sub = sub, iconTint = if (on) Accent else TextTertiary, trailing = null)
        actions()
    }
}
