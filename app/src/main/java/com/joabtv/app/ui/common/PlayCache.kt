package com.joabtv.app.ui.common

import android.content.Context
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

private const val MIB = 1024L * 1024
private const val GIB = 1024 * MIB

/**
 * Teto do cache da sessão pelo espaço livre. O menor entre 1 GiB e metade do que sobra depois de 1 GiB de reserva.
 * Abaixo de 256 MiB (menos de 1,5 GiB livres) dá 0 e a sessão roda sem cache.
 */
internal fun playCacheBytes(free: Long): Long {
    val cap = minOf(GIB, (free - GIB) / 2)
    return if (cap < 256 * MIB) 0 else cap
}

/**
 * Por que a fonte fica fora do cache. Vazio entra. local é o motor P2P (já grava as peças), arquivo é o que já está no
 * aparelho e formato é HLS ou DASH (a playlist sairia velha do cache) e usenet é o motor NNTP do app, que nesta versão
 * não passa pelo cache porque esse caminho ainda não rodou de verdade. Lê o texto sem java.net.URI, que recusa colchete,
 * espaço e barra vertical no caminho, comuns em nome de arquivo de debrid.
 */
internal fun playCacheSkip(uri: String, mime: String?): String {
    val scheme = uri.substringBefore("://", "").lowercase()
    if (scheme == "nntp" || scheme == "usenet") return "usenet"
    if (scheme != "http" && scheme != "https") return "arquivo"
    val rest = uri.substringAfter("://")
    val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
    val host = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
    if (host.lowercase() in LOCAL_HOSTS) return "local"
    val path = rest.substringBefore('?').substringBefore('#').lowercase()
    return if (mime != null || path.endsWith(".m3u8") || path.endsWith(".mpd")) "formato" else ""
}

private val LOCAL_HOSTS = setOf("127.0.0.1", "localhost", "[::1]")

/** Chave de cada abertura de fonte. O número da abertura impede que dois links do mesmo endereço misturem bytes. */
internal fun playCacheKey(seq: Int, uri: String): String = "$seq|$uri"

/**
 * Quanto um pulo leva até o primeiro quadro, para a linha seek do registro. Pulo antes do primeiro quadro da fonte (a
 * retomada) não conta, e pulo trocado por outro antes do quadro sai com -1.
 */
internal class SeekClock {
    private var framed = false
    private var from = 0L
    private var to = 0L
    private var at = -1L

    /** Fonte nova. Volta a esperar o primeiro quadro dela. */
    fun reset() { framed = false; at = -1 }

    /** Devolve a linha do pulo anterior que ficou sem quadro, ou null. */
    fun seek(fromMs: Long, toMs: Long, now: Long): String? {
        if (!framed) return null
        val lost = if (at >= 0) line(-1) else null
        from = fromMs; to = toMs; at = now
        return lost
    }

    /** Devolve a linha do pulo que acabou de mostrar o quadro, ou null. */
    fun frame(now: Long): String? {
        framed = true
        if (at < 0) return null
        return line(now - at).also { at = -1 }
    }

    private fun line(ready: Long) = "seek de=$from para=$to pronto=$ready"
}

/**
 * Cache em disco da sessão do player. Guarda o que já tocou para voltar no vídeo sem rede, só enquanto o player está
 * aberto. Uma instância por vez na pasta play-cache, apagada ao sair do player e ao abrir o app. Nada aqui lança
 * exceção para quem chama, e qualquer falha deixa a sessão sem cache, igual a antes.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object PlayCache {
    private const val TAG = "PlayCache"
    private const val DIR = "play-cache"

    // Fora do escopo da tela, para o apagar terminar depois que o player some.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = ReentrantLock()
    private var current: SimpleCache? = null
    private var currentDb: StandaloneDatabaseProvider? = null

    fun log(line: String) { Log.i(TAG, line) }

    /**
     * Chave da tela. Sem escolha salva vale ligada no celular, pedido do dono em 12/12, e desligada na TV, porque a porta de
     * desempenho do contrato reprovou no AVD de TV.
     */
    fun enabled(context: Context, tv: Boolean): Boolean =
        com.joabtv.app.data.local.PlatformPrefs.playCacheOf(context) ?: !tv

    /**
     * Abre o cache da sessão. O resultado é guardado fora da tela, então sair do player no meio não perde a instância.
     * O mesmo valor vai para [close], que só fecha o que esta abertura criou. Nulo quer dizer sessão sem cache.
     */
    fun open(context: Context, enabled: Boolean): Deferred<SimpleCache?> {
        val app = context.applicationContext
        return scope.async {
            runCatching { start(app, enabled) }.getOrElse { log("off motivo=erro ${it.javaClass.simpleName}"); null }
        }
    }

    private fun start(context: Context, enabled: Boolean): SimpleCache? {
        if (!enabled) { log("off motivo=chave"); return null }
        val free = runCatching { context.cacheDir.usableSpace }.getOrDefault(-1L)
        val cap = playCacheBytes(free)
        if (cap <= 0) { log("off motivo=espaco livre=$free"); return null }
        // O fechamento anterior pode estar apagando. Espera até 2 s e depois segue sem cache.
        if (!lock.tryLock(2, TimeUnit.SECONDS)) { log("off motivo=trava"); return null }
        try {
            // Outro player ainda aberto. Um segundo SimpleCache na mesma pasta lança exceção.
            if (current != null) { log("off motivo=trava"); return null }
            val db = StandaloneDatabaseProvider(context)
            val cache = try {
                SimpleCache(File(context.cacheDir, DIR), LeastRecentlyUsedCacheEvictor(cap), db)
            } catch (e: Exception) {
                runCatching { db.close() }
                log("off motivo=erro ${e.javaClass.simpleName}")
                return null
            }
            current = cache; currentDb = db
            log("open teto=$cap livre=$free")
            return cache
        } finally {
            lock.unlock()
        }
    }

    /** Fecha e apaga o que [opened] abriu. Roda depois do release do player, fora da tela. */
    fun close(context: Context, opened: Deferred<SimpleCache?>) {
        val dir = File(context.applicationContext.cacheDir, DIR)
        scope.launch {
            val cache = runCatching { opened.await() }.getOrNull() ?: return@launch
            lock.lock()
            try {
                if (current !== cache) return@launch
                runCatching { cache.release() }
                val bytes = sizeOf(dir)
                runCatching { SimpleCache.delete(dir, currentDb) }
                runCatching { currentDb?.close() }
                current = null; currentDb = null
                log("close apagou=$bytes")
            } finally {
                lock.unlock()
            }
        }
    }

    /** Apaga a sobra de um processo que morreu com o player aberto. Chamado ao abrir o app. */
    fun clearLeftover(context: Context) {
        val app = context.applicationContext
        val dir = File(app.cacheDir, DIR)
        scope.launch {
            lock.lock()
            try {
                if (current != null || !dir.exists()) return@launch
                val bytes = sizeOf(dir)
                val db = StandaloneDatabaseProvider(app)
                runCatching { SimpleCache.delete(dir, db) }
                runCatching { db.close() }
                log("sobra apagou=$bytes")
            } catch (_: Exception) {
            } finally {
                lock.unlock()
            }
        }
    }

    private fun sizeOf(dir: File): Long =
        runCatching { dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
}
