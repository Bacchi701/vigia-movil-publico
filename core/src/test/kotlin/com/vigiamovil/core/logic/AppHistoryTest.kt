package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AppDay
import com.vigiamovil.core.model.AppSample
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.UidBattery
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L

class AppHistoryTest {
    private val zone = ZoneOffset.ofHours(-3)
    private val today = LocalDate.of(2026, 12, 24).toEpochDay()

    private fun at(day: Int, hour: Int) =
        LocalDateTime.of(2026, 12, day, hour, 0).toInstant(zone).toEpochMilli()

    private fun sample(memory: Long?, battery: Double?, time: Long, day: Long = today) =
        AppSample(day, "com.ejemplo.a", memory, battery, time)

    @Test
    fun `apps are sampled at most every twelve hours`() {
        val now = at(24, 12)

        assertTrue(appSampleDue(null, now, 12 * HOUR))
        assertFalse(appSampleDue(now - 12 * HOUR + 1, now, 12 * HOUR))
        assertTrue(appSampleDue(now - 12 * HOUR, now, 12 * HOUR))
    }

    @Test
    fun `a sample from the future does not block the next ones`() {
        // Si se atrasa la hora del teléfono no hay que esperar a alcanzar la antigua.
        assertTrue(appSampleDue(at(25, 0), at(24, 0), 12 * HOUR))
    }

    @Test
    fun `each app uid gives one sample under its main package on the local day`() {
        val apps = mapOf("com.ejemplo.servicios" to 10001, "com.ejemplo.gms" to 10001, "com.ejemplo.b" to 10002)
        // Las 23:00 del 23 en la hora local ya son del 24 en UTC.
        val now = at(23, 23)
        val samples = appSamples(
            memory = mapOf(10001 to UidMemory(100, 200), 1066 to UidMemory(5, 6)),
            battery = listOf(UidBattery(10001, 1.5), UidBattery(10002, 0.25), UidBattery(2000, 9.0)),
            uidByPackage = apps,
            nowMillis = now,
            zone = zone,
        )

        assertEquals(
            setOf(
                AppSample(today - 1, "com.ejemplo.gms", 100, 1.5, now),
                AppSample(today - 1, "com.ejemplo.b", null, 0.25, now),
            ),
            samples.toSet(),
        )
    }

    @Test
    fun `without reports there are no samples, not zeros`() {
        assertEquals(emptyList<AppSample>(), appSamples(emptyMap(), emptyList(), mapOf("com.ejemplo.a" to 10001), 1, zone))
    }

    @Test
    fun `two samples of a day keep the larger values and the newer time`() {
        val merged = mergeAppSample(sample(200, 1.0, at(24, 1)), sample(100, 3.0, at(24, 14)))

        assertEquals(sample(200, 3.0, at(24, 14)), merged)
    }

    @Test
    fun `an unknown value never replaces a known one`() {
        assertEquals(sample(200, 3.0, 2), mergeAppSample(sample(200, null, 1), sample(null, 3.0, 2)))
        assertNull(mergeAppSample(sample(null, null, 1), sample(5, null, 2)).batteryMah)
        assertEquals(sample(5, null, 2), mergeAppSample(null, sample(5, null, 2)))
    }

    @Test
    fun `history joins samples and data by day, newest first, within what is kept`() {
        val days = appDays(
            samples = listOf(sample(1, null, 1, today - 2), sample(2, null, 2, today), sample(3, null, 3, today + 1)),
            usage = mapOf(today - 1 to DataUsage(10, 0), today to DataUsage(0, 5), today - 90 to DataUsage(9, 9)),
            sinceDay = today - 89,
            today = today,
        )

        assertEquals(
            listOf(
                AppDay(today, sample(2, null, 2, today), DataUsage(0, 5)),
                AppDay(today - 1, null, DataUsage(10, 0)),
                AppDay(today - 2, sample(1, null, 1, today - 2), null),
            ),
            days,
        )
    }
}
