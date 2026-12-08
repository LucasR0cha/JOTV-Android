package com.joabtv.app

import android.app.Application
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class JotvApplication : Application(), ImageLoaderFactory {

    @javax.inject.Inject
    lateinit var historySync: dagger.Lazy<com.joabtv.app.data.sync.HistorySync>

    override fun onCreate() {
        super.onCreate()
        // Sobra do cache do player de um processo que morreu no meio do filme.
        // A trava do PlayCache é por processo, e o app só tem um. Processo novo no manifesto pede checar o nome aqui.
        com.joabtv.app.ui.common.PlayCache.clearLeftover(this)
        // Sync de histórico com Nuvio e Stremio. Conta as telas à frente para saber quando o app volta para a
        // frente (puxa) e quando sai dela (manda o que estiver pendente antes de o sistema encerrar o processo).
        val sync = historySync
        sync.get().start()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: android.app.Activity) { if (started++ == 0) sync.get().onForeground() }
            override fun onActivityStopped(activity: android.app.Activity) { if (--started <= 0) { started = 0; sync.get().onBackground() } }
            override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
            override fun onActivityResumed(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        })
    }

    // ImageLoader afinado para TV box / aparelhos fracos (Android 9+):
    // - cache de memória limitado (15%) e disco (256MB) evita OOM/jank
    // - RGB_565 corta uso de memória de bitmap pela metade (posters/backdrops)
    // - crossfade leve; sem allowHardware em telas que reusam bitmaps em listas
    override fun newImageLoader(): ImageLoader {
        // Device fraco (TV box / low-RAM): sem crossfade (anima bitmap a cada scroll = jank),
        // sem hardware bitmap (Mali antiga estoura o limite em listas) e cache menor.
        val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        val lowRam = am.isLowRamDevice || am.memoryClass <= 128
        return ImageLoader.Builder(this)
            // As imagens seguem o resolvedor do catálogo para evitar capas vazias por falha de DNS.
            .okHttpClient { com.joabtv.app.data.remote.AppDns.mediaClient }
            .crossfade(if (lowRam) 0 else 150)
            .allowRgb565(true)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(if (lowRam) 0.10 else 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .apply {
                // Sem hardware bitmap em Android < 8 OU device fraco (mais estável em listas longas).
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || lowRam) allowHardware(false)
            }
            // GIF anima (capa das pastas das coleções). Android 9+ usa o decodificador do sistema.
            .components {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(coil.decode.ImageDecoderDecoder.Factory())
                else add(coil.decode.GifDecoder.Factory())
            }
            .build()
    }
}
