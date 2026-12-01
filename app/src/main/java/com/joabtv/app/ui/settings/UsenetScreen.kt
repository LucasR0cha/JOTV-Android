package com.joabtv.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.usenet.NntpConnection
import com.joabtv.app.data.usenet.UsenetConfigRepository
import com.joabtv.app.data.usenet.UsenetIndexer
import com.joabtv.app.data.usenet.UsenetServer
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
    fun setUserAgent(ua: String) = put({ c -> c.copy(userAgent = com.joabtv.app.data.usenet.NewznabClient.cleanUserAgent(ua)) },
        if (ua.isBlank()) "Voltou ao user agent padrão." else "User agent salvo.")
    fun removeIndexer(i: Int) = put({ c -> c.copy(indexers = c.indexers.filterIndexed { j, _ -> j != i }) }, "Indexador removido.")

    /** Conecta e faz o login no provedor, sem baixar nada. */
    fun test(s: UsenetServer) {
        if (_ui.value.busy != null) return
        _ui.value = Ui(busy = "test:${s.host}")
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { NntpConnection(s, 15_000).use { it.connect() } } }
            _ui.value = Ui(message = r.fold({ "Conectou em ${s.host} e o login foi aceito." }, { it.message ?: "Falha ao conectar em ${s.host}." }))
        }
    }
}

@Composable
fun UsenetScreen(onBack: () -> Unit, vm: UsenetViewModel = hiltViewModel()) {
    val cfg by vm.config.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("563") }
    var tls by remember { mutableStateOf(true) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var conns by remember { mutableStateOf("8") }
    var idxName by remember { mutableStateOf("") }
    var idxUrl by remember { mutableStateOf("") }
    var idxKey by remember { mutableStateOf("") }
    var ua by remember(cfg.userAgent) { mutableStateOf(cfg.userAgent) }
    val saving = ui.busy == "save"

    Column(Modifier.fillMaxSize().background(Background).topInsetsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = pagePadding(), vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!LocalIsTv.current) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = TextPrimary) }
            PageHeader("Usenet (NNTP)", Modifier.weight(1f), sub = "Toca direto do seu provedor Usenet, sem debrid. Precisa de um provedor e de um indexador Newznab.")
        }
        val summary: @Composable () -> Unit = {
            SummaryCard {
                Eyebrow("Como funciona")
                Spacer(Modifier.height(8.dp))
                Text("1. Cadastre o provedor (servidor, usuário e senha) e toque em Testar.", color = TextSecondary, fontSize = 13.sp)
                Text("2. Cadastre o indexador com o endereço e a chave da API.", color = TextSecondary, fontSize = 13.sp)
                Text("3. Abra um filme ou episódio. As fontes aparecem com o selo NNTP.", color = TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text("Lançamento em RAR compactado ou com senha não toca direto. A senha fica só neste aparelho.", color = TextTertiary, fontSize = 12.sp)
            }
        }
        ContentWithSummary(summary) { below ->
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = pagePadding()), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { SettingsSection("Provedores") }
                items(cfg.servers.size) { i ->
                    val s = cfg.servers[i]
                    val testing = ui.busy == "test:${s.host}"
                    SettingsRow(
                        icon = Icons.Default.Storage, iconTint = if (s.enabled) Accent else TextTertiary,
                        title = "${s.host}:${s.port}" + if (i > 0) " · reserva" else "",
                        sub = listOf(s.user, "${s.connections} conexões", if (s.tls) "TLS" else "sem TLS").filter { it.isNotBlank() }.joinToString(" · "),
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                JoabButton(if (testing) "Testando…" else "Testar", { vm.test(s) }, icon = Icons.Default.NetworkCheck,
                                    compact = true, busy = testing, enabled = ui.busy == null)
                                IconButton(onClick = { vm.removeServer(i) }, enabled = ui.busy == null) { Icon(Icons.Default.Delete, "Remover", tint = TextSecondary) }
                                Switch(checked = s.enabled, onCheckedChange = { vm.toggleServer(i) }, modifier = Modifier.focusProperties { canFocus = false })
                            }
                        },
                        onClick = { vm.toggleServer(i) },
                    )
                }
                item {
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
                        val okServer = host.isNotBlank() && (port.toIntOrNull() ?: 0) in 1..65535
                        JoabButton(if (saving) "Salvando…" else "Salvar provedor", {
                            vm.addServer(UsenetServer(host = host, port = port.toInt(), tls = tls, user = user, password = pass,
                                connections = (conns.toIntOrNull() ?: 8).coerceIn(1, 50)))
                            host = ""; user = ""; pass = ""
                        }, icon = Icons.Default.Add, tone = ButtonTone.PRIMARY, compact = true, busy = saving, enabled = okServer && ui.busy == null)
                    }
                }
                item { SettingsSection("Indexadores") }
                items(cfg.indexers.size) { i ->
                    val x = cfg.indexers[i]
                    SettingsRow(
                        icon = Icons.Default.Search, iconTint = Accent, title = x.name, sub = x.url,
                        trailing = { IconButton(onClick = { vm.removeIndexer(i) }, enabled = ui.busy == null) { Icon(Icons.Default.Delete, "Remover", tint = TextSecondary) } },
                        onClick = {},
                    )
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Adicionar indexador Newznab", color = TextPrimary, fontSize = 15.sp)
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxName, { idxName = it.take(60) }, label = { Text("Nome") }, singleLine = true, modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxUrl, { idxUrl = it.trim().take(300) }, label = { Text("Endereço (ex. https://api.indexador.com)") }, singleLine = true, modifier = gate) }
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(idxKey, { idxKey = it.trim().take(200) }, label = { Text("Chave da API") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(), modifier = gate) }
                        val okIdx = idxName.isNotBlank() && idxUrl.startsWith("http") && idxKey.isNotBlank()
                        JoabButton(if (saving) "Salvando…" else "Salvar indexador", {
                            vm.addIndexer(UsenetIndexer(idxName, idxUrl, idxKey)); idxName = ""; idxUrl = ""; idxKey = ""
                        }, icon = Icons.Default.Add, tone = ButtonTone.PRIMARY, compact = true, busy = saving, enabled = okIdx && ui.busy == null)
                    }
                }
                item { SettingsSection("Avançado") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Alguns indexadores recusam o pedido sem um user agent de navegador. Vale para a busca e o download do NZB. Vazio usa o padrão do JOTV.",
                            color = TextSecondary, fontSize = 13.sp)
                        TvTextFieldGate(Modifier.fillMaxWidth()) { gate ->
                            OutlinedTextField(ua, { ua = it.take(200) }, label = { Text("User agent dos pedidos ao indexador") },
                                placeholder = { Text(com.joabtv.app.data.usenet.NewznabClient.DEFAULT_USER_AGENT) }, singleLine = true, modifier = gate)
                        }
                        JoabButton(if (saving) "Salvando…" else "Salvar user agent", { vm.setUserAgent(ua) }, compact = true,
                            busy = saving, enabled = ua != cfg.userAgent && ui.busy == null)
                    }
                }
                ui.message?.let { m -> item { Text(m, color = TextPrimary, fontSize = 13.sp) } }
                below?.let { item { it() } }
            }
        }
    }
}
