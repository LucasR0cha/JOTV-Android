package com.joabtv.app.ui.common

import android.app.ActivityManager
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl

/**
 * Teto da reserva do player em bytes. O buffer do ExoPlayer mora no heap Java do app (o DefaultAllocator aloca byte[]),
 * e sem teto o Media3 1.6 guarda até 137,6 MB com vídeo e áudio. Acima de uns 23 Mbps (remux 4K passa de 60) esse teto
 * chega antes dos 50 s, e num heap de 192 ou 256 MB (o normal sem largeHeap) sobra pouco para a tela e para o motor
 * da Usenet. Por isso o teto segue o heap ([heapBytes], de Runtime.maxMemory). Um quarto dele, entre 32 e 128 MB,
 * e no máximo 64 MB em aparelho de até 2 GB. A prévia (trailer) tem reserva própria e menor.
 */
internal fun playbackBufferBytes(totalMemory: Long, lowRam: Boolean, preview: Boolean, heapBytes: Long): Int {
    val mb = 1024 * 1024
    val constrained = lowRam || totalMemory in 1..(2L * 1024 * 1024 * 1024)
    if (preview) return (if (constrained) 16 else 32) * mb
    val byHeap = (heapBytes / 4).coerceIn(32L * mb, 128L * mb).toInt()
    return if (constrained) minOf(byHeap, 64 * mb) else byHeap
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun playbackLoadControl(context: Context, preview: Boolean = false): DefaultLoadControl {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    val bytes = playbackBufferBytes(memory.totalMem, manager.isLowRamDevice, preview, Runtime.getRuntime().maxMemory())
    return DefaultLoadControl.Builder().apply {
        if (preview) setBufferDurationsMs(15_000, 50_000, 500, 2_000)
        setTargetBufferBytes(bytes)
    }.build()
}
