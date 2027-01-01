package com.vigiamovil.core.logic

import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.DayRange
import com.vigiamovil.core.model.TrafficBucket
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val HOUR = 3_600_000L

class TrafficTest {
    private val zone = ZoneOffset.ofHours(-3)
    private val today = LocalDate.of(2026, 12, 24).toEpochDay()

    private fun at(day: Int, hour: Int, zoneId: ZoneId = zone) =
        LocalDateTime.of(2026, 12, day, hour, 0).atZone(zoneId).toInstant().toEpochMilli()

    @Test
    fun `the last days are local days, newest first, and today ends now`() {
        val now = at(24, 10)

        assertEquals(
            listOf(
                DayRange(today, at(24, 0), now),
                DayRange(today - 1, at(23, 0), at(24, 0)),
                DayRange(today - 2, at(22, 0), at(23, 0)),
            ),
            lastDays(now, 3, zone),
        )
    }

    @Test
    fun `a day with a clock change keeps its real length`() {
        val madrid = ZoneId.of("Europe/Madrid")
        val now = LocalDateTime.of(2026, 3, 30, 12, 0).atZone(madrid).toInstant().toEpochMilli()

        val change = lastDays(now, 2, madrid)[1]

        assertEquals(23 * HOUR, change.endMillis - change.startMillis)
    }

    @Test
    fun `a day with nothing recorded is unknown, not zero`() {
        assertNull(recordedUsage(0, 0))
        assertEquals(DataUsage(0, 7), recordedUsage(0, 7))
    }

    @Test
    fun `buckets add up on the local day where their middle falls`() {
        val buckets = listOf(
            // De 23 a 1: la mitad cae a las 0 del 24.
            TrafficBucket(at(23, 23), at(24, 1), 10, 0),
            TrafficBucket(at(23, 22), at(24, 0), 1, 2),
            TrafficBucket(at(24, 8), at(24, 10), 0, 5),
            TrafficBucket(at(22, 8), at(22, 10), 0, 0),
        )

        assertEquals(
            mapOf(today to DataUsage(10, 5), today - 1 to DataUsage(1, 2)),
            usageByDay(buckets, zone, at(25, 0)),
        )
    }

    @Test
    fun `the bucket in progress never falls on a day that has not started`() {
        // De 23 a 1, leído a las 23:30: la mitad ya sería mañana.
        val running = listOf(TrafficBucket(at(24, 23), at(25, 1), 10, 0))

        assertEquals(mapOf(today to DataUsage(10, 0)), usageByDay(running, zone, at(24, 23) + HOUR / 2))
    }

    @Test
    fun `speed is the bytes between two samples over their time`() {
        assertEquals(1_000L, bytesPerSecond(1_000, 3_000, 2_000))
        assertEquals(0L, bytesPerSecond(3_000, 3_000, 2_000))
        assertEquals(1_500L, bytesPerSecond(0, 3_000, 2_000))
    }

    @Test
    fun `there is no speed without data, time or a counter that only grows`() {
        assertNull(bytesPerSecond(null, 3_000, 2_000))
        assertNull(bytesPerSecond(1_000, null, 2_000))
        // Android responde -1 cuando no tiene el dato.
        assertNull(bytesPerSecond(-1, 3_000, 2_000))
        assertNull(bytesPerSecond(3_000, 1_000, 2_000))
        assertNull(bytesPerSecond(1_000, 3_000, 0))
        assertNull(bytesPerSecond(1_000, 3_000, -5))
    }
}
