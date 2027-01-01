package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AccessGroup
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource.CAMERA
import com.vigiamovil.core.model.SensitiveResource.MICROPHONE
import com.vigiamovil.core.model.Visibility
import com.vigiamovil.core.parse.parseAccessReport
import com.vigiamovil.core.sample
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val utc = ZoneId.of("UTC")
    private val day = 24 * 60 * 60 * 1000L

    @Test
    fun `same app, operation and minute share the key`() {
        assertEquals(
            accessKey(event("2026-12-20T10:15:00Z", fromTimeline = true)),
            accessKey(event("2026-12-20T10:15:59.999Z")),
        )
    }

    @Test
    fun `package, operation, minute and rejection change the key`() {
        val base = accessKey(event())

        assertNotEquals(base, accessKey(event(packageName = "com.ejemplo.otro")))
        assertNotEquals(base, accessKey(event(op = "RECORD_AUDIO")))
        assertNotEquals(base, accessKey(event("2026-12-20T10:16:00Z")))
        assertNotEquals(base, accessKey(event(rejected = true)))
    }

    @Test
    fun `dedupe keeps the exact time over the timeline one`() {
        val timeline = event("2026-12-20T10:15:00Z", fromTimeline = true)
        val exact = event("2026-12-20T10:15:30.123Z")
        val other = event("2026-12-20T11:00:00Z")

        assertEquals(listOf(exact, other), dedupe(listOf(timeline, other, exact)))
        assertEquals(listOf(exact), dedupe(listOf(exact, timeline)))
    }

    @Test
    fun `dedupe does not hide a background access of the same minute`() {
        val inUse = event("2026-12-20T10:15:10Z")
        val background = event("2026-12-20T10:15:40Z", visibility = Visibility.BACKGROUND)

        assertEquals(listOf(background), dedupe(listOf(inUse, background)))
    }

    @Test
    fun `dedupe joins both sections of a parsed report`() {
        val report = (parseAccessReport(sample("appops.txt"), utc) as Reading.Available).value

        assertEquals(9, report.events.size)
        assertEquals(8, dedupe(report.events).size)
    }

    @Test
    fun `finds the periods no collection covers`() {
        val window = 7 * day
        val collections = listOf(30 * day, 0, 5 * day, 12 * day)

        assertEquals(listOf(12 * day..23 * day), findGaps(collections, window))
    }

    @Test
    fun `no gaps with fewer than two collections`() {
        assertEquals(emptyList<LongRange>(), findGaps(emptyList(), 7 * day))
        assertEquals(emptyList<LongRange>(), findGaps(listOf(day), 7 * day))
    }

    @Test
    fun `groups by local day, newest day first and latest group first`() {
        val groups = groupByDay(
            listOf(
                event("2026-12-19T12:00:00Z"),
                event("2026-12-20T08:00:00Z"),
                event("2026-12-20T09:00:00Z", visibility = Visibility.BACKGROUND, proxyPackage = "com.ejemplo.proxy"),
                event("2026-12-20T10:00:00Z", visibility = Visibility.BACKGROUND, rejected = true),
                event("2026-12-20T11:00:00Z", op = "RECORD_AUDIO"),
            ),
            utc,
        )
        val today = LocalDate.of(2026, 12, 20).toEpochDay()

        assertEquals(
            listOf(
                AccessGroup(
                    today, "com.ejemplo.navegador", MICROPHONE, count = 1,
                    firstMillis = millis("2026-12-20T11:00:00Z"), lastMillis = millis("2026-12-20T11:00:00Z"),
                    backgroundCount = 0, rejectedCount = 0, proxyPackages = emptySet(),
                ),
                AccessGroup(
                    today, "com.ejemplo.navegador", CAMERA, count = 3,
                    firstMillis = millis("2026-12-20T08:00:00Z"), lastMillis = millis("2026-12-20T10:00:00Z"),
                    backgroundCount = 1, rejectedCount = 1, proxyPackages = setOf("com.ejemplo.proxy"),
                ),
                AccessGroup(
                    today - 1, "com.ejemplo.navegador", CAMERA, count = 1,
                    firstMillis = millis("2026-12-19T12:00:00Z"), lastMillis = millis("2026-12-19T12:00:00Z"),
                    backgroundCount = 0, rejectedCount = 0, proxyPackages = emptySet(),
                ),
            ),
            groups,
        )
    }

    @Test
    fun `the day is the local one`() {
        val groups = groupByDay(listOf(event("2026-12-21T03:00:00Z")), ZoneId.of("America/Bogota"))

        assertEquals(LocalDate.of(2026, 12, 20).toEpochDay(), groups.single().epochDay)
    }

    @Test
    fun `gaps are cut to the requested range`() {
        val gaps = listOf(10L..20L, 30L..40L, 50L..60L)

        assertEquals(listOf(35L..40L, 50L..60L), clipGaps(gaps, 35))
        assertEquals(gaps, clipGaps(gaps, 0))
        assertEquals(emptyList<LongRange>(), clipGaps(gaps, 60))
    }

    @Test
    fun `two operations of a resource in the same minute are one access`() {
        val group = groupByDay(
            listOf(
                event("2026-12-20T10:15:00Z", op = "FINE_LOCATION", visibility = Visibility.BACKGROUND),
                event("2026-12-20T10:15:40Z", op = "COARSE_LOCATION"),
                event("2026-12-20T11:00:00Z", op = "FINE_LOCATION", rejected = true),
                event("2026-12-20T11:00:00Z", op = "COARSE_LOCATION", rejected = true),
            ),
            utc,
        ).single()

        assertEquals(2, group.count)
        assertEquals(1, group.backgroundCount)
        assertEquals(1, group.rejectedCount)
    }

    @Test
    fun `a rejection and an access of the same minute stay apart`() {
        val group = groupByDay(
            listOf(
                event("2026-12-20T10:15:00Z", op = "FINE_LOCATION", rejected = true),
                event("2026-12-20T10:15:00Z", op = "COARSE_LOCATION"),
            ),
            utc,
        ).single()

        assertEquals(2, group.count)
        assertEquals(1, group.rejectedCount)
    }

    @Test
    fun `history before the first reading is not complete`() {
        val now = 100 * day

        assertEquals(
            listOf(70 * day..83 * day),
            historyGaps(listOf(90 * day, 95 * day), now, 70 * day, 7 * day, 90 * day),
        )
        assertEquals(emptyList<LongRange>(), historyGaps(listOf(90 * day, 95 * day), now, 93 * day, 7 * day, 90 * day))
    }

    @Test
    fun `history gaps include those between readings and start at the retention limit`() {
        assertEquals(
            listOf(10 * day..43 * day, 50 * day..73 * day, 80 * day..93 * day),
            historyGaps(listOf(50 * day, 80 * day), 100 * day, 0, 7 * day, 90 * day),
        )
    }

    @Test
    fun `without a timeline reading nothing is complete`() {
        assertEquals(listOf(93 * day..100 * day), historyGaps(emptyList(), 100 * day, 93 * day, 7 * day, 90 * day))
    }

    @Test
    fun `only timeline resources inside the covered time are complete history`() {
        val gaps = listOf(millis("2026-12-01T00:00:00Z")..millis("2026-12-10T00:00:00Z"))

        assertTrue(isLastKnownOnly(event("2026-12-05T10:00:00Z"), gaps))
        assertFalse(isLastKnownOnly(event("2026-12-05T10:00:00Z", fromTimeline = true), gaps))
        assertFalse(isLastKnownOnly(event("2026-12-20T10:00:00Z"), gaps))
        assertTrue(isLastKnownOnly(event("2026-12-20T10:00:00Z", op = "READ_CONTACTS"), gaps))
    }

    @Test
    fun `counts the minutes used with a foreground service and off screen`() {
        val service = Visibility.FOREGROUND_SERVICE
        val events = listOf(
            event("2026-12-20T10:00:00Z", op = "FINE_LOCATION", visibility = service),
            event("2026-12-20T10:00:00Z", op = "COARSE_LOCATION", visibility = service),
            // En el mismo minuto también estuvo en pantalla: no cuenta aquí.
            event("2026-12-20T11:00:00Z", op = "FINE_LOCATION", visibility = service),
            event("2026-12-20T11:00:00Z", op = "COARSE_LOCATION"),
            event("2026-12-20T12:00:00Z", op = "FINE_LOCATION", visibility = service, rejected = true),
        )

        assertEquals(1, serviceMoments(events))
    }
}
