package com.joabtv.app.data.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.joabtv.app.BuildConfig
import com.joabtv.app.data.remote.AppDns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class AppUpdateState(
    val checking: Boolean = false,
    val release: AppRelease? = null,
    val show: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val ready: Boolean = false,
    val message: String = "",
    /** A última tentativa de baixar falhou. A janela troca o botão por Tentar de novo. */
    val failed: Boolean = false,
)

@Singleton
class AppUpdateRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("jotv_updates", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // O download não tem teto de tempo total. Um teto fixo derrubava a atualização em conexão lenta de TV, e quem manda é o tempo
    // sem receber nada (30 s). A lista de versões é pequena e tem o próprio teto.
    private val client = OkHttpClient.Builder().dns(AppDns.cloudflare).connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).followRedirects(false).build()
    private val listClient = client.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow(AppUpdateState())
    val state = _state.asStateFlow()
    private val prefix = BuildConfig.UPDATE_REPOSITORY + "."
    private var promptGeneration = 0

    /** "Agora não" vale só para este uso do app. Na próxima abertura o aviso volta, até a pessoa atualizar. */
    @Volatile private var skippedVersion: String? = null

    /** O debug não consulta sozinho. Só a cena de revisão liga, para provar a consulta automática no emulador. */
    @Volatile internal var debugAuto = false
    private val autoEnabled get() = !BuildConfig.DEBUG || debugAuto
    private val target get() = File(context.cacheDir, "updates/JOTV-update.apk")
    private val part get() = File(context.cacheDir, "updates/JOTV-update-download.apk")

    init {
        // Versões antigas guardavam o "Agora não" para sempre. Isso escondia a atualização de quem tinha recusado uma vez.
        prefs.edit().remove(prefix + "skipped").apply()
        if (!BuildConfig.DEBUG) {
            val cached = cachedAppRelease(prefs.getString(prefix + "release", "").orEmpty(), BuildConfig.VERSION_NAME, BuildConfig.UPDATE_REPOSITORY)
            _state.value = AppUpdateState(release = cached, show = cached != null)
            // Sem versão nova conhecida, o arquivo que sobrou de uma atualização já instalada não serve para mais nada.
            scope.launch { if (cached != null) adoptDownloaded() else runCatching { target.delete(); part.delete() } }
        }
    }

    private suspend fun releases(): AppRelease? = withContext(Dispatchers.IO) {
        val all = JSONArray()
        for (page in 1..3) {
            currentCoroutineContext().ensureActive()
            val request = Request.Builder().url("https://api.github.com/repos/${BuildConfig.UPDATE_REPOSITORY}/releases?per_page=100&page=$page")
                .header("Accept", "application/vnd.github+json").header("User-Agent", "JOTV/${BuildConfig.VERSION_NAME}").build()
            val data = listClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { if (response.code in listOf(403, 429)) "O GitHub limitou as consultas. Tente mais tarde" else "Não foi possível consultar as atualizações" }
                val bytes = response.body?.byteStream()?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) { val n = input.read(buffer); if (n < 0) break; check(output.size() + n <= 3 * 1024 * 1024); output.write(buffer, 0, n) }
                    output.toByteArray()
                } ?: error("O GitHub devolveu uma resposta vazia")
                JSONArray(String(bytes, Charsets.UTF_8))
            }
            for (i in 0 until data.length()) all.put(data.get(i))
            if (data.length() < 100) break
        }
        selectAndroidRelease(all, BuildConfig.VERSION_NAME, BuildConfig.UPDATE_REPOSITORY)
    }

    suspend fun check(manual: Boolean) {
        if (!lock.tryLock()) return
        val generation = promptGeneration
        try {
            // Arquivo já baixado e conferido (de uma abertura anterior) vira "pronto" sem baixar de novo.
            adoptDownloaded()
            if (!manual && (!autoEnabled || !autoCheckDue(prefs.getLong(prefix + "checked", 0), System.currentTimeMillis()))) return
            _state.update { it.copy(checking = true, message = "", failed = false, show = manual || it.show) }
            val release = releases()
            prefs.edit().putLong(prefix + "checked", System.currentTimeMillis()).putString(prefix + "release", release?.toJson()?.toString().orEmpty()).apply()
            if (release == null) { target.delete(); part.delete() }
            _state.update {
                val same = release != null && it.release?.assetId == release.assetId
                it.copy(checking = false, release = release, ready = same && it.ready,
                    show = if (it.downloading) it.show else generation == promptGeneration && (manual || release != null && skippedVersion != release.version),
                    message = if (release == null) "O JOTV já está na versão mais recente para este aparelho" else if (same && it.ready) it.message else "")
            }
            adoptDownloaded()
        } catch (cancelled: CancellationException) { _state.update { it.copy(checking = false) }; throw cancelled }
        catch (error: Exception) { _state.update { it.copy(checking = false, show = manual && generation == promptGeneration || it.show && it.release != null, message = error.message?.takeIf { !it.contains("http", true) } ?: "Não foi possível consultar as atualizações. Tente novamente") } }
        finally { lock.unlock() }
    }

    /** Fecha o aviso com Agora não. Só dura até o app fechar, e o aviso volta na próxima abertura. */
    fun dismiss() {
        if (_state.value.downloading) return
        promptGeneration++
        skippedVersion = _state.value.release?.version
        _state.update { it.copy(show = false) }
    }

    /** Esconde a janela sem parar o download. Quando o arquivo fica pronto a janela volta sozinha. */
    fun hide() { _state.update { it.copy(show = false) } }

    fun cancelDownload() {
        promptGeneration++
        skippedVersion = _state.value.release?.version
        client.dispatcher.cancelAll()
        _state.update { it.copy(show = false, downloading = false, message = "", failed = false) }
        runCatching { part.delete() }
    }

    suspend fun download() = withContext(Dispatchers.IO) {
        lock.withLock {
            val expected = _state.value.release ?: return@withLock
            if (_state.value.downloading || expected.sha256.isBlank()) return@withLock
            val generation = promptGeneration
            _state.update { it.copy(downloading = true, failed = false, progress = 0f, message = "Baixando e verificando a atualização…", ready = false) }
            try {
                part.parentFile!!.mkdirs()
                // O arquivo, a cópia que o instalador faz e uma folga. TV com pouca memória interna é comum.
                val have = part.length().takeIf { it in 1 until expected.size } ?: 0L
                val needed = (expected.size - have) + expected.size + 16L * 1024 * 1024
                check(context.cacheDir.usableSpace >= needed) { "Pouco espaço livre no aparelho. Libere uns ${needed / (1024 * 1024) + 1} MB e tente de novo" }
                val latest = releases()
                check(latest != null && latest.assetId == expected.assetId && latest.url == expected.url && latest.size == expected.size && latest.sha256 == expected.sha256) { "A versão publicada mudou. Verifique as atualizações novamente" }
                var attempt = 0
                while (true) {
                    attempt++
                    try { fetchWithResume(client, expected.url, part, expected.size, "JOTV/${BuildConfig.VERSION_NAME}", ::isGithubDownloadHost) { progress -> _state.update { it.copy(progress = progress) } }; break }
                    catch (error: IOException) {
                        // Cancelar o download também derruba a chamada com IOException. Isso não é falha de rede e não pode tentar de novo.
                        currentCoroutineContext().ensureActive()
                        if (generation != promptGeneration) throw CancellationException("Download cancelado")
                        if (attempt >= 3) throw error
                        _state.update { it.copy(message = "A conexão falhou. Tentando de novo ($attempt de 2)…") }
                        delay(2_000L * attempt)
                    }
                }
                val ok = sha256(part) == expected.sha256 && part.length() == expected.size
                if (!ok) { part.delete(); error("A verificação do arquivo falhou. Baixe novamente") }
                try { verifyPackage(part, expected) } catch (error: Exception) { part.delete(); throw error }
                if (target.exists()) check(target.delete())
                check(part.renameTo(target))
                _state.update { it.copy(downloading = false, ready = true, failed = false, progress = 1f, show = generation == promptGeneration || it.show, message = "Download verificado. Confirme a instalação no Android") }
            } catch (cancelled: CancellationException) { _state.update { it.copy(downloading = false) }; throw cancelled }
            catch (error: Exception) {
                // O arquivo parcial fica para a próxima tentativa continuar de onde parou. Só some quando a verificação reprova.
                _state.update { it.copy(downloading = false, ready = false, failed = true, show = generation == promptGeneration || it.show,
                    message = error.message?.takeIf { !it.contains("http", true) } ?: "Não foi possível baixar a atualização. Tente novamente") }
            }
        }
    }

    /** Arquivo da atualização que já está no aparelho, do mesmo tamanho, hash e assinatura, vira pronto sem baixar de novo. */
    private suspend fun adoptDownloaded() = withContext(Dispatchers.IO) {
        val now = _state.value
        val release = now.release ?: return@withContext
        if (now.ready || now.downloading || release.sha256.isBlank()) return@withContext
        val file = target
        if (!file.isFile || file.length() != release.size) return@withContext
        try {
            check(sha256(file) == release.sha256)
            verifyPackage(file, release)
            _state.update { if (it.release?.assetId == release.assetId && !it.downloading && !it.ready) it.copy(ready = true, failed = false, progress = 1f, message = "Download verificado. Confirme a instalação no Android") else it }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { file.delete() }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, release: AppRelease) {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val incoming = manager.getPackageArchiveInfo(file.path, flags) ?: error("APK de atualização inválido")
        val installed = manager.getPackageInfo(context.packageName, flags)
        check(incoming.packageName == context.packageName && incoming.versionName == release.version) { "O pacote não corresponde a esta atualização" }
        val next = if (Build.VERSION.SDK_INT >= 28) incoming.longVersionCode else incoming.versionCode.toLong()
        val current = if (Build.VERSION.SDK_INT >= 28) installed.longVersionCode else installed.versionCode.toLong()
        check(next > current) { "A atualização não é mais recente que o aplicativo instalado" }
        fun signatures(info: android.content.pm.PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val before = signatures(installed).orEmpty().map { it.toCharsString() }.toSet()
        val after = signatures(incoming).orEmpty().map { it.toCharsString() }.toSet()
        check(before.isNotEmpty() && before == after) { "A assinatura da atualização é diferente do JOTV instalado" }
    }

    fun packageFile(): File? = target.takeIf { state.value.ready && it.isFile }
}
