package com.joabtv.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.joabtv.app.BuildConfig
import com.joabtv.app.data.update.AppUpdateRepository
import com.joabtv.app.data.update.releaseNotesPreview
import com.joabtv.app.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** O que a janela mostra além do download. A permissão de instalar vem antes de baixar, para ninguém baixar à toa. */
data class InstallUi(
    /** O Android ainda não deixou o JOTV instalar aplicativos. */
    val needsPermission: Boolean = false,
    /** A tela de permissão do JOTV não existe neste aparelho. A janela explica o caminho pelas Configurações. */
    val settingsFallback: Boolean = false,
    /** Falha ao abrir o instalador do Android. */
    val note: String = "",
)

@HiltViewModel
class AppUpdateViewModel @Inject constructor(private val repository: AppUpdateRepository) : ViewModel() {
    val state = repository.state
    private val _install = MutableStateFlow(InstallUi())
    val install = _install.asStateFlow()
    private var downloadJob: Job? = null

    /** A pessoa pediu para baixar. Quando o arquivo ficar pronto o instalador abre sozinho. */
    private var installWhenReady = false

    fun check(manual: Boolean) { viewModelScope.launch { repository.check(manual) } }
    fun dismiss() = repository.dismiss()
    fun hide() = repository.hide()
    fun cancel() { installWhenReady = false; downloadJob?.cancel(); repository.cancelDownload() }

    /** Baixar e instalar. Sem a permissão do Android o caminho para antes do download. Arquivo já baixado vai direto para o instalador. */
    fun start(context: Context) {
        if (state.value.ready) { installNow(context); return }
        if (!canInstall(context)) { _install.value = InstallUi(needsPermission = true); return }
        _install.value = InstallUi()
        installWhenReady = true
        if (downloadJob?.isActive != true) downloadJob = viewModelScope.launch { repository.download() }
    }

    fun openPermission(context: Context) {
        val opened = openInstallPermissionSettings(context)
        _install.value = InstallUi(needsPermission = true, settingsFallback = opened != 0)
    }

    /** A pessoa voltou das Configurações. Com a permissão dada, a atualização segue sozinha. */
    fun afterSettings(context: Context) {
        if (!_install.value.needsPermission || !canInstall(context)) return
        _install.value = InstallUi()
        if (state.value.ready) installNow(context) else start(context)
    }

    /** Chamado quando o arquivo fica pronto. Só abre o instalador se a pessoa pediu o download nesta abertura do app. */
    fun installIfRequested(context: Context) {
        if (!installWhenReady) return
        installWhenReady = false
        installNow(context)
    }

    fun installNow(context: Context) {
        val file = repository.packageFile() ?: run { _install.value = InstallUi(note = "Baixe a atualização novamente"); return }
        if (!canInstall(context)) { _install.value = InstallUi(needsPermission = true); return }
        _install.value = InstallUi(note = launchInstaller(context, file).orEmpty())
    }

    private fun canInstall(context: Context) = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    /** Abre a tela de permissão do JOTV. Devolve 0 quando foi essa tela, e outro número quando só abriu uma tela mais geral. */
    private fun openInstallPermissionSettings(context: Context): Int {
        if (Build.VERSION.SDK_INT < 26) return -1
        val attempts = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        attempts.forEachIndexed { index, intent ->
            try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return index }
            catch (_: ActivityNotFoundException) { }
            catch (_: SecurityException) { }
        }
        return -1
    }

    /** Abre o instalador do Android. Devolve o motivo quando não deu. */
    private fun launchInstaller(context: Context, file: File): String? {
        val uri = try { FileProvider.getUriForFile(context, "${context.packageName}.updates", file) }
        catch (_: IllegalArgumentException) { return "Não foi possível preparar o arquivo da atualização. Baixe novamente" }
        val mime = "application/vnd.android.package-archive"
        @Suppress("DEPRECATION")
        val attempts = listOf(Intent(Intent.ACTION_VIEW), Intent(Intent.ACTION_INSTALL_PACKAGE))
        for (intent in attempts) {
            try {
                context.startActivity(intent.setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                return null
            } catch (_: ActivityNotFoundException) { }
            catch (_: SecurityException) { return "O Android não permitiu abrir a instalação. Confira as permissões do JOTV" }
        }
        return "O instalador do Android não abriu neste aparelho. Abra a atualização no GitHub por outro aparelho e instale por lá"
    }
}

@Composable
fun AppUpdateSettingsRow(viewModel: AppUpdateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val release = state.release
    com.joabtv.app.ui.common.SettingsRow(
        icon = Icons.Default.Refresh,
        title = if (state.checking) "Verificando atualizações…" else if (release != null) "Atualizar para a versão ${release.version}" else "Verificar atualizações",
        sub = if (release != null) "JOTV ${BuildConfig.VERSION_NAME} instalado. Toque para baixar e instalar a versão ${release.version}"
        else "JOTV ${BuildConfig.VERSION_NAME}. Consulta as versões publicadas no GitHub e pergunta antes de atualizar",
        busy = state.checking || state.downloading,
        onClick = { viewModel.check(true) },
    )
}

@Composable
fun AppUpdateHost(allowPrompt: Boolean, viewModel: AppUpdateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val install by viewModel.install.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(Unit) { viewModel.check(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { viewModel.afterSettings(context); viewModel.check(false) }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // O instalador abre sozinho quando o arquivo fica pronto, porque a pessoa já pediu para baixar. Em tela que não aceita aviso (o
    // player) espera a pessoa sair de lá, para não pôr a instalação por cima de um filme.
    LaunchedEffect(state.ready, allowPrompt) { if (state.ready && allowPrompt) viewModel.installIfRequested(context) }
    if (!state.show || !allowPrompt) return
    val cancelFocus = remember { FocusRequester() }
    val television = com.joabtv.app.ui.common.LocalIsTv.current
    val height = LocalConfiguration.current.screenHeightDp.dp * .65f
    val release = state.release
    var actionMessage by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (state.downloading) viewModel.hide() else viewModel.dismiss() },
        containerColor = BackgroundCard,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(.9f),
        title = { Text(if (release == null) "Atualizações do JOTV" else "Atualizar JOTV para ${release.version}", color = TextPrimary) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Versão instalada ${BuildConfig.VERSION_NAME}", color = TextSecondary)
                // O estado vem sempre antes das notas. O controle remoto não rola a janela, e o que está embaixo das notas ninguém vê.
                if (state.checking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Consultando as versões no GitHub…", color = TextPrimary)
                } else if (install.needsPermission) {
                    Text("Falta uma permissão do Android", color = TextPrimary, fontWeight = FontWeight.Bold)
                    Text("Para instalar a atualização o Android precisa da sua autorização. Escolha Abrir permissão, ative Permitir desta fonte para o JOTV e volte com o botão Voltar. A atualização continua sozinha.", color = TextPrimary)
                    if (install.settingsFallback) Text("Esta tela de permissão não existe neste aparelho. Abra as Configurações do Android, entre em Segurança e restrições (ou em Aplicativos e Acesso especial) e ative Fontes desconhecidas para o JOTV. Depois volte ao JOTV.", color = TextSecondary)
                } else if (state.downloading) {
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                    Text("Baixando… ${(state.progress * 100).toInt()}%", color = TextPrimary)
                    if (state.message.isNotBlank()) Text(state.message, color = TextSecondary)
                    TextButton(onClick = { viewModel.cancel() }, colors = ButtonDefaults.textButtonColors(contentColor = TextPrimary),
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancelar download") }
                } else if (state.ready) {
                    Text("Download concluído e verificado. A tela de instalação do Android vai abrir. Se ela não abrir, escolha Instalar.", color = TextPrimary)
                } else if (state.failed) {
                    Text(state.message, color = TextPrimary, fontWeight = FontWeight.Bold)
                } else if (release != null) {
                    Text("Uma nova versão está disponível para celular e Android TV. Quer baixar e instalar agora? O Android vai pedir a sua confirmação para instalar.", color = TextPrimary)
                } else if (state.message.isNotBlank()) {
                    Text(state.message, color = TextPrimary)
                }
                if (install.note.isNotBlank()) Text(install.note, color = TextPrimary, fontWeight = FontWeight.Bold)
                actionMessage?.let { Text(it, color = TextPrimary) }
                if (release != null && !state.downloading && !state.checking && release.notes.isNotBlank()) {
                    Text("O que mudou", color = TextPrimary, fontWeight = FontWeight.Bold)
                    Text(releaseNotesPreview(release.notes), color = TextSecondary)
                }
                if (release != null && !state.downloading) TextButton(onClick = {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (_: ActivityNotFoundException) { actionMessage = "Abra github.com/${BuildConfig.UPDATE_REPOSITORY}/releases em outro aparelho para ver as notas completas" }
                }, colors = ButtonDefaults.textButtonColors(contentColor = TextPrimary), modifier = Modifier.heightIn(min = 48.dp)) { Text("Abrir no GitHub") }
            }
        },
        confirmButton = {
            if (release == null) return@AlertDialog
            if (install.needsPermission) com.joabtv.app.ui.common.JoabButton("Abrir permissão", { viewModel.openPermission(context) },
                tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY, compact = true)
            else if (state.ready) com.joabtv.app.ui.common.JoabButton("Instalar", { actionMessage = null; viewModel.installNow(context) },
                tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY, compact = true)
            else if (release.sha256.isNotBlank()) com.joabtv.app.ui.common.JoabButton(if (state.failed) "Tentar de novo" else "Baixar e instalar",
                { actionMessage = null; viewModel.start(context) }, tone = com.joabtv.app.ui.common.ButtonTone.PRIMARY,
                enabled = !state.checking, busy = state.downloading, busyLabel = "Baixando… ${(state.progress * 100).toInt()}%", compact = true)
        },
        dismissButton = {
            val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
            // Durante o download o botão que fica com o foco só esconde a janela. Cancelar é outro botão, para um OK sem querer
            // no controle remoto não jogar fora o download.
            com.joabtv.app.ui.common.JoabButton(if (state.downloading) "Continuar em segundo plano" else if (release == null || state.ready) "Fechar" else "Agora não",
                { if (state.downloading) viewModel.hide() else viewModel.dismiss() },
                modifier = Modifier.focusRequester(cancelFocus), compact = true)
            LaunchedEffect(Unit) {
                if (television) {
                    inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                    withFrameNanos { }
                    runCatching { cancelFocus.requestFocus() }
                }
            }
        },
    )
}
