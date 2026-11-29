package com.joabtv.app.ui.movies

import androidx.annotation.MainThread
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

@MainThread
internal suspend fun <Input, Result : Any> resolveHomeBatches(
    items: List<Input>,
    resolve: suspend (Input) -> Result?,
    publish: (List<Result>) -> Unit,
) = coroutineScope {
    val owner = this
    val pending = ArrayList<Result>()
    var cursor = 0
    var scheduled: Job? = null
    fun flush() {
        if (pending.isEmpty()) return
        val batch = pending.toList()
        pending.clear()
        publish(batch)
    }
    List(minOf(4, items.size)) {
        launch {
            while (cursor < items.size) {
                val result = resolve(items[cursor++]) ?: continue
                currentCoroutineContext().ensureActive()
                pending.add(result)
                if (scheduled?.isActive != true) {
                    scheduled = owner.launch {
                        delay(80)
                        flush()
                    }
                }
            }
        }
    }.joinAll()
    scheduled?.cancel()
    flush()
}
