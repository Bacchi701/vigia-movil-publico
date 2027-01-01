package com.vigiamovil.core.parse

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.AccessReport
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource.CAMERA
import com.vigiamovil.core.model.SensitiveResource.CONTACTS
import com.vigiamovil.core.model.SensitiveResource.LOCATION
import com.vigiamovil.core.model.SensitiveResource.MICROPHONE
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.model.Visibility
import com.vigiamovil.core.sample
import com.vigiamovil.core.text
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessReportParserTest {
    private val utc = ZoneId.of("UTC")

    private fun millis(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun report(lines: Sequence<String>, zone: ZoneId = utc): AccessReport =
        (parseAccessReport(lines, zone) as Reading.Available).value

    private fun reason(lines: Sequence<String>) =
        (parseAccessReport(lines, utc) as Reading.Unavailable).reason

    /** Informe mínimo de la sección principal con las líneas de una operación. */
    private fun mainSection(op: String, vararg entries: String): Sequence<String> = sequenceOf(
        "Current AppOps Service state:",
        "  Uid u0a190:",
        "    state=bg",
        "    Package com.ejemplo.navegador:",
        "      $op",
        "        null=[",
        *entries.map { "          $it" }.toTypedArray(),
        "        ]",
    )

    @Test
    fun `reads accesses and rejections of the main section`() {
        val main = report(sample("appops.txt")).events.filter { !it.fromTimeline }

        assertEquals(
            listOf(
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "RECORD_AUDIO", resource = MICROPHONE,
                    timeMillis = millis("2026-12-20T10:15:30.123Z"), durationMillis = 8_012,
                    visibility = Visibility.IN_USE, rejected = false, proxyPackage = null, fromTimeline = false,
                ),
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "RECORD_AUDIO", resource = MICROPHONE,
                    timeMillis = millis("2026-12-19T03:00:00.500Z"), durationMillis = null,
                    visibility = Visibility.BACKGROUND, rejected = true, proxyPackage = null, fromTimeline = false,
                ),
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "READ_CONTACTS", resource = CONTACTS,
                    timeMillis = millis("2026-10-07T04:05:26.029Z"), durationMillis = null,
                    visibility = Visibility.FOREGROUND, rejected = false, proxyPackage = "com.ejemplo.correo",
                    fromTimeline = false,
                ),
                AccessEvent(
                    uid = 1000, packageName = "android", op = "FINE_LOCATION", resource = LOCATION,
                    timeMillis = millis("2026-12-24T11:32:10Z"), durationMillis = null,
                    visibility = Visibility.SYSTEM, rejected = false, proxyPackage = null, fromTimeline = false,
                ),
                AccessEvent(
                    uid = 10163, packageName = "com.ejemplo.servicios", op = "FINE_LOCATION", resource = LOCATION,
                    timeMillis = millis("2026-12-23T17:00:00Z"), durationMillis = null,
                    visibility = Visibility.BACKGROUND, rejected = false, proxyPackage = null, fromTimeline = false,
                ),
            ),
            main,
        )
    }

    @Test
    fun `reads the discrete section as the timeline`() {
        val report = report(sample("appops.txt"))
        val timeline = report.events.filter { it.fromTimeline }

        assertTrue(report.hasTimeline)
        assertEquals(
            listOf(
                AccessEvent(
                    uid = 1000, packageName = "android", op = "FINE_LOCATION", resource = LOCATION,
                    timeMillis = millis("2026-12-19T11:33:00Z"), durationMillis = null,
                    visibility = Visibility.SYSTEM, rejected = false, proxyPackage = null, fromTimeline = true,
                ),
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "CAMERA", resource = CAMERA,
                    timeMillis = millis("2026-12-20T10:15:00Z"), durationMillis = 60_000,
                    visibility = Visibility.IN_USE, rejected = false, proxyPackage = null, fromTimeline = true,
                ),
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "RECORD_AUDIO", resource = MICROPHONE,
                    timeMillis = millis("2026-12-20T10:15:00Z"), durationMillis = null,
                    visibility = Visibility.IN_USE, rejected = false, proxyPackage = null, fromTimeline = true,
                ),
                AccessEvent(
                    uid = 10190, packageName = "com.ejemplo.navegador", op = "RECORD_AUDIO", resource = MICROPHONE,
                    timeMillis = millis("2026-12-21T23:59:00Z"), durationMillis = null,
                    visibility = Visibility.BACKGROUND, rejected = false, proxyPackage = null, fromTimeline = true,
                ),
            ),
            timeline,
        )
    }

    @Test
    fun `discards intermediary entries and attributes proxied ones to the app that asked`() {
        val proxy = "proxy[uid=10111, pkg=com.ejemplo.tienda, attributionTag=etiqueta]"
        val events = report(
            mainSection(
                "FINE_LOCATION (allow): ",
                "Access: [top-tp] 2026-12-20 10:00:00.000 (-1d) $proxy",
                "Access: [fg-up] 2026-12-20 11:00:00.000 (-1d) $proxy",
                "Access: [bg-tpd] 2026-12-20 12:00:00.000 (-1d) duration=+1m2s3ms $proxy",
                "Reject: [cch-upd]2026-12-20 13:00:00.000 (-1d) $proxy",
            ),
        ).events

        assertEquals(listOf("com.ejemplo.tienda", "com.ejemplo.tienda"), events.map { it.proxyPackage })
        assertEquals(listOf("com.ejemplo.navegador", "com.ejemplo.navegador"), events.map { it.packageName })
        assertEquals(listOf(62_003L, null), events.map { it.durationMillis })
        assertEquals(listOf(false, true), events.map { it.rejected })
    }

    @Test
    fun `maps every known state and ignores the others`() {
        val states = listOf("pers", "top", "fgsvc", "fg", "bg", "cch", "raro")
        val events = report(
            mainSection(
                "CAMERA (allow): ",
                *states.map { "Access: [$it-s] 2026-12-20 10:00:00.000 (-1d)" }.toTypedArray(),
            ),
        ).events

        assertEquals(
            listOf(
                Visibility.SYSTEM, Visibility.IN_USE, Visibility.FOREGROUND_SERVICE, Visibility.FOREGROUND,
                Visibility.BACKGROUND, Visibility.BACKGROUND,
            ),
            events.map { it.visibility },
        )
    }

    @Test
    fun `reads the operation name when the line also shows the switch operation`() {
        val events = report(
            mainSection(
                "PHONE_CALL_CAMERA (allow / switch CAMERA=allow): ",
                "Access: [top-s] 2026-12-20 10:00:00.000 (-1d) duration=+1d2h3m4s5ms",
            ),
        ).events

        assertEquals("PHONE_CALL_CAMERA", events.single().op)
        assertEquals(93_784_005L, events.single().durationMillis)
    }

    @Test
    fun `ignores mode lines and watcher sections`() {
        val events = report(
            text(
                """
                Current AppOps Service state:
                  Op mode watchers:
                    Op CAMERA:
                      #0: ModeCallback (watching)
                  Package mode watchers:
                    Pkg com.ejemplo.otro:
                      CAMERA (allow):
                          Access: [top-s] 2026-12-20 09:00:00.000 (-1d)
                  Uid u0a190:
                    foregroundOps:
                      CAMERA: mode=foreground
                          Access: [top-s] 2026-12-20 09:30:00.000 (-1d)
                    Package com.ejemplo.navegador:
                      CAMERA (allow):
                        null=[
                          Access: [top-s] 2026-12-20 10:00:00.000 (-1d)
                          Running start at: +3s
                        ]
                      CAMERA: mode=ignore
                          Access: [top-s] 2026-12-20 11:00:00.000 (-1d)
                """,
            ),
        ).events

        assertEquals(listOf(millis("2026-12-20T10:00:00Z")), events.map { it.timeMillis })
    }

    @Test
    fun `converts local times across daylight saving changes`() {
        val events = report(
            mainSection(
                "CAMERA (allow): ",
                "Access: [top-s] 2026-07-15 12:00:00.000 (-1d)",
                // Hora que se repite al atrasar el reloj: se toma la primera.
                "Access: [bg-s] 2026-10-25 02:30:00.000 (-1d)",
                // Hora que no existe al adelantarlo: se corre una hora.
                "Access: [fg-s] 2026-03-29 02:30:00.000 (-1d)",
            ),
            ZoneId.of("Europe/Madrid"),
        ).events

        assertEquals(
            listOf(
                millis("2026-07-15T10:00:00Z"),
                millis("2026-10-25T00:30:00Z"),
                millis("2026-03-29T01:30:00Z"),
            ),
            events.map { it.timeMillis },
        )
    }

    @Test
    fun `says when the report has no timeline section`() {
        val report = report(mainSection("CAMERA (allow): ", "Access: [top-s] 2026-12-20 10:00:00.000 (-1d)"))

        assertFalse(report.hasTimeline)
        assertEquals(1, report.events.size)
    }

    @Test
    fun `does not claim a timeline it cannot read`() {
        val lines = mainSection("CAMERA (allow): ", "Access: [top-s] 2026-12-20 10:00:00.000 (-1d)") +
            sequenceOf(
                "Discrete accesses: ",
                "  Uid: 10190",
                "    Package: com.ejemplo.navegador",
                "      CAMERA",
                "        Attribution: null",
                "          Access [top-s] at 20/12/2026 10:00",
            )

        assertFalse(report(lines).hasTimeline)
    }

    @Test
    fun `an empty timeline section still counts as a timeline`() {
        val lines = mainSection("CAMERA (allow): ", "Access: [top-s] 2026-12-20 10:00:00.000 (-1d)") +
            sequenceOf("Discrete accesses: ", "  Largest chain id: 0")

        assertTrue(report(lines).hasTimeline)
    }

    @Test
    fun `a readable report without sensitive accesses is empty, not unavailable`() {
        val report = report(mainSection("WAKE_LOCK (allow): ", "Access: [bg-s] 2026-12-20 10:00:00.000 (-1d)"))

        assertTrue(report.events.isEmpty())
    }

    @Test
    fun `permission denial is a missing permission`() {
        val denial = "Permission Denial: can't dump AppOps service from from pid=1, uid=10200 " +
            "due to missing android.permission.DUMP permission"

        assertEquals(UnavailableReason.MISSING_PERMISSION, reason(sequenceOf(denial)))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(UnavailableReason.UNKNOWN_FORMAT, reason(emptySequence()))
        assertEquals(UnavailableReason.UNKNOWN_FORMAT, reason(sequenceOf("")))
        assertEquals(UnavailableReason.UNKNOWN_FORMAT, reason(sequenceOf("Otra cosa", "  Uid u0a1:")))
    }

    @Test
    fun `access lines in another format are an unknown format and not an empty report`() {
        assertEquals(
            UnavailableReason.UNKNOWN_FORMAT,
            reason(mainSection("CAMERA (allow): ", "Access: [top-s] 20/12/2026 10:00 (-1d)")),
        )
        assertEquals(
            UnavailableReason.UNKNOWN_FORMAT,
            reason(mainSection("CAMERA (allow): ", "Access: [nuevo-s] 2026-12-20 10:00:00.000 (-1d)")),
        )
        assertEquals(
            UnavailableReason.UNKNOWN_FORMAT,
            reason(mainSection("CAMERA (allow): ", "Access: top 2026-12-20 10:00:00.000 (-1d)")),
        )
    }
}
