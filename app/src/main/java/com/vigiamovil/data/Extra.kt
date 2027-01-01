package com.vigiamovil.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Una lectura que acompaña a otra principal sin retenerla más de un tope. Si no llega a tiempo, esta vez falta y
 * sigue en marcha: mientras no termine no se lanza otra, porque un informe no se puede cortar. [scope] no debe
 * ser el de quien pide, o habría que esperarla igual.
 */
class Extra<T>(private val scope: CoroutineScope, private val read: suspend () -> T) {
    private var running: Deferred<T>? = null

    /** Lee las dos a la vez. La extra es `null` si [waitMillis] después de [main] todavía no está. */
    suspend fun <R> alongside(waitMillis: Long, main: suspend () -> R): Pair<R, T?> {
        val extra = start()
        val result = main()
        return result to withTimeoutOrNull(waitMillis) { extra.await() }
    }

    @Synchronized
    private fun start(): Deferred<T> = running?.takeIf { it.isActive } ?: scope.async { read() }.also { running = it }
}
