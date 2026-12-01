package com.joabtv.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.joabtv.app.data.format.StreamFormat
import com.joabtv.app.data.format.StreamFormatDefaults
import com.joabtv.app.data.format.StreamFormatPrefs
import com.joabtv.app.data.format.StreamFormatValues
import com.joabtv.app.data.format.StreamTemplateEngine
import com.joabtv.app.ui.common.*
import com.joabtv.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class StreamFormatViewModel @Inject constructor(private val prefs: StreamFormatPrefs) : ViewModel() {
    data class Ui(val saving: Boolean = false, val message: String? = null)

    private val _ui = MutableStateFlow(Ui())
    val ui = _ui.asStateFlow()
    val format = prefs.format

    /** Grava fora da tela principal. Com [Ui.saving] ligado o botão fica travado até acabar. */
    fun save(name: String, description: String) {
        if (_ui.value.saving) return
        _ui.value = Ui(saving = true)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { prefs.save(name, description) }
            delay(250) // dá tempo de ver o "Salvando" mesmo com a gravação instantânea
            _ui.value = Ui(message = "Modelo salvo neste perfil.")
        }
    }

    fun reset() { prefs.reset(); _ui.value = Ui(message = "Voltou ao padrão de fábrica.") }
    fun setMode(mode: String) = prefs.setMode(mode)
    fun message(text: String) { _ui.value = Ui(message = text) }
}

@Composable
fun StreamFormatScreen(onBack: () -> Unit, viewModel: StreamFormatViewModel = hiltViewModel()) {
    val saved by viewModel.format.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    // Texto em edição. Recarrega quando o perfil ativo ou o padrão mudam o que está salvo.
    var name by remember(saved.name) { mutableStateOf(saved.name) }
    var description by remember(saved.description) { mutableStateOf(saved.description) }
    val clipboard = LocalClipboardManager.current
    var importError by remember { mutableStateOf<String?>(null) }
    val sample = remember { StreamFormatValues.sample() }
    val nameOut = remember(name) { StreamTemplateEngine.renderResult(name, sample) }
    val descOut = remember(description) { StreamTemplateEngine.renderResult(description, sample) }
    val dirty = name != saved.name || description != saved.description
    val hasError = nameOut.error != null || descOut.error != null

    Column(Modifier.fillMaxSize().background(Background).topInsetsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = pagePadding(), vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!LocalIsTv.current) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", tint = TextPrimary) }
            PageHeader("Formatador das fontes", Modifier.weight(1f), sub = "Escolha como cada fonte aparece na lista. O visual do JOTV é o padrão.")
        }
        val preview: @Composable () -> Unit = {
            SummaryCard {
                Eyebrow("Prévia com uma fonte de exemplo")
                Spacer(Modifier.height(10.dp))
                Text("Nome", color = TextTertiary, fontSize = 12.sp)
                PreviewText(nameOut.text, nameOut.error)
                Spacer(Modifier.height(12.dp))
                Text("Descrição", color = TextTertiary, fontSize = 12.sp)
                PreviewText(descOut.text, descOut.error)
            }
        }
        val custom = saved.mode == StreamFormat.MODE_CUSTOM
        ContentWithSummary(if (custom) preview else ({ ModeHelp(saved.mode) })) { below ->
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = pagePadding()), contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { SettingsSection("Visual das fontes") }
                MODES.forEach { (mode, title, sub) ->
                    item {
                        SettingsRow(
                            icon = if (saved.mode == mode) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            iconTint = if (saved.mode == mode) Accent else TextTertiary,
                            title = title, sub = sub, trailing = null,
                            onClick = { viewModel.setMode(mode) },
                        )
                    }
                }
                if (custom) {
                                item {
                    TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(
                        name, { name = it.take(StreamTemplateEngine.MAX_TEMPLATE) }, label = { Text("Nome") },
                        modifier = gate, minLines = 3, maxLines = 8, colors = formatTextColors(),
                        isError = nameOut.error != null, supportingText = nameOut.error?.let { { Text(it, color = Danger) } },
                    ) }
                }
                item {
                    TvTextFieldGate(Modifier.fillMaxWidth()) { gate -> OutlinedTextField(
                        description, { description = it.take(StreamTemplateEngine.MAX_TEMPLATE) }, label = { Text("Descrição") },
                        modifier = gate, minLines = 6, maxLines = 16, colors = formatTextColors(),
                        isError = descOut.error != null, supportingText = descOut.error?.let { { Text(it, color = Danger) } },
                    ) }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JoabButton(
                            "Salvar", { viewModel.save(name, description) }, Modifier.weight(1f), icon = Icons.Default.Save,
                            tone = ButtonTone.PRIMARY, enabled = dirty && !hasError && !ui.saving, busy = ui.saving, compact = true,
                        )
                        JoabButton(
                            "Importar JSON", {
                                val text = clipboard.getText()?.text.orEmpty()
                                StreamFormatPrefs.parseImport(text)
                                    .onSuccess { (n, d) -> name = n; description = d; importError = null; viewModel.message("Importado. Confira a prévia e toque em Salvar.") }
                                    .onFailure { importError = it.message }
                            }, Modifier.weight(1f), icon = Icons.Default.ContentPaste, compact = true,
                        )
                    }
                }
                item {
                    Text("Importar lê da área de transferência um JSON no formato {\"name\": \"...\", \"description\": \"...\"}.", color = TextSecondary, fontSize = 13.sp)
                    importError?.let { Text(it, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                    ui.message?.let { Text(it, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                }
                item {
                    JoabButton("Restaurar modelo de fábrica", {
                        viewModel.reset(); name = StreamFormatDefaults.NAME; description = StreamFormatDefaults.DESCRIPTION; importError = null
                    }, icon = Icons.Default.RestartAlt, compact = true)
                }
                }
                below?.let { item { it() } }
            }
        }
    }
}

@Composable
private fun PreviewText(text: String, error: String?) {
    val shown = when {
        error != null -> "Modelo com erro, a prévia fica vazia."
        text.isBlank() -> "Nada para mostrar com este modelo."
        else -> text
    }
    Text(shown, color = if (error != null) Danger else TextPrimary, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun formatTextColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
    focusedBorderColor = Accent, unfocusedBorderColor = Border, cursorColor = Accent,
)

/** Os três jeitos de mostrar a fonte. Título e explicação curta para a lista de escolha. */
private val MODES = listOf(
    Triple(StreamFormat.MODE_JOTV, "Visual do JOTV", "O cartão do app, com qualidade, selos, idioma e tamanho organizados."),
    Triple(StreamFormat.MODE_ADDON, "Texto do addon", "Mostra o nome e a descrição como o addon mandou, por exemplo o formatador do AIOStreams."),
    Triple(StreamFormat.MODE_CUSTOM, "Meu modelo", "Aplica um modelo no estilo do AIOStreams a todas as fontes. Cole o JSON e salve."),
)

@Composable
private fun ModeHelp(mode: String) {
    SummaryCard {
        Eyebrow(if (mode == StreamFormat.MODE_ADDON) "Texto do addon" else "Visual do JOTV")
        Spacer(Modifier.height(8.dp))
        Text(
            if (mode == StreamFormat.MODE_ADDON) "Cada fonte aparece com o texto que o addon escreveu, linha por linha. Fonte sem texto do addon (plugins e Usenet direto) continua no visual do JOTV."
            else "Cada fonte aparece no cartão do JOTV. Os selos de Debrid, Usenet, NNTP e P2P aparecem nos três jeitos.",
            color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
        )
    }
}
