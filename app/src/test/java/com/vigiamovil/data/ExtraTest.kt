package com.vigiamovil.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** El informe de sensores acompaña al de accesos sin retenerlo ni repetirse mientras siga en marcha. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExtraTest {
    @Test
    fun `both arrive when the extra one is quick enough`() = runTest {
        val extra = Extra(backgroundScope) {
            delay(1_500)
            "sensores"
        }

        val result = extra.alongside(2_000) {
            delay(100)
            "accesos"
        }

        assertEquals("accesos" to "sensores", result)
        // Se piden a la vez: no se suman las dos esperas.
        assertEquals(1_500, testScheduler.currentTime)
    }

    @Test
    fun `a slow extra one is left out and not started again while it runs`() = runTest {
        var started = 0
        val extra = Extra(backgroundScope) {
            started++
            delay(20_000)
            "sensores"
        }
        suspend fun read() = extra.alongside(2_000) { "accesos" }

        assertEquals("accesos" to null, read())
        assertEquals(2_000, testScheduler.currentTime)
        assertEquals("accesos" to null, read())
        assertEquals(1, started)

        // Terminada la atascada, la siguiente vez se vuelve a pedir.
        testScheduler.advanceTimeBy(20_000)
        assertEquals("accesos" to null, read())
        assertEquals(2, started)
    }
}
