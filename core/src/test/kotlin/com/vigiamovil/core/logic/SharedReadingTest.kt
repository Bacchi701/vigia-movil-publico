package com.vigiamovil.core.logic

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedReadingTest {
    private var now = 1_000L
    private var reads = 0

    private fun shared(maxAge: Long, result: () -> Reading<Int> = { Reading.Available(reads) }) =
        SharedReading(maxAge, { now }) {
            reads++
            result()
        }

    @Test
    fun `a good reading is reused while it is recent`() {
        val shared = shared(60_000)

        assertEquals(Reading.Available(1), shared.get())
        now += 59_999
        assertEquals(Reading.Available(1), shared.get())
        now += 1
        assertEquals(Reading.Available(2), shared.get())
    }

    @Test
    fun `without a maximum age every later request reads again`() {
        val shared = shared(0)

        shared.get()
        shared.get()

        assertEquals(2, reads)
    }

    @Test
    fun `a failure is not reused`() {
        val shared = shared(60_000) { Reading.Unavailable(UnavailableReason.FAILED) }

        shared.get()
        shared.get()

        assertEquals(2, reads)
    }

    @Test
    fun `who asks during a reading waits for it instead of starting another`() {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val shared = shared(0) {
            started.countDown()
            finish.await()
            Reading.Available(reads)
        }
        val results = arrayOfNulls<Reading<Int>>(2)

        val first = thread { results[0] = shared.get() }
        started.await()
        val second = thread { results[1] = shared.get() }
        while (second.state != Thread.State.BLOCKED) Thread.yield()
        finish.countDown()
        first.join()
        second.join()

        assertEquals(1, reads)
        assertEquals(listOf(Reading.Available(1), Reading.Available(1)), results.toList())
    }
}
