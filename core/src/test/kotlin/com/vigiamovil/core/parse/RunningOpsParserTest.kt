package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.RunningOps
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import org.junit.Assert.assertEquals
import org.junit.Test

class RunningOpsParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    private fun report(op: String, vararg lines: String): Sequence<String> = sequenceOf(
        "Current AppOps Service state:",
        "  Uid u0a190:",
        "    Package com.ejemplo.a:",
        "      $op (allow): ",
        "        null=[",
        "          Access: [top-s] 2026-12-25 02:11:20.008 (-37s119ms)",
    ) + lines.asSequence() + sequenceOf("        ]", "", "  AppOps policy location tags:")

    @Test
    fun `reads what is in use right now and since when`() {
        assertEquals(
            listOf(
                ActiveUse(LiveUse.LOCATION, "android", 1000, sinceAgoMillis = 52_960_029, sensor = null),
                ActiveUse(LiveUse.CAMERA, "com.ejemplo.camara", 10190, sinceAgoMillis = 37_119, sensor = null),
                ActiveUse(LiveUse.MICROPHONE, "com.ejemplo.camara", 10190, sinceAgoMillis = 5_001, sensor = null),
            ),
            read(sample("running_ops.txt")).uses,
        )
    }

    private fun read(lines: Sequence<String>): RunningOps =
        (parseRunningOps(lines) as Reading.Available).value

    @Test
    fun `reads which uids Android has cached`() {
        assertEquals(setOf(10191), read(sample("running_ops.txt")).cachedUids)
    }

    @Test
    fun `each operation belongs to one kind of use`() {
        val kinds = mapOf(
            LiveUse.CAMERA to listOf("CAMERA", "PHONE_CALL_CAMERA"),
            LiveUse.MICROPHONE to listOf("RECORD_AUDIO", "PHONE_CALL_MICROPHONE"),
            LiveUse.LOCATION to
                listOf("MONITOR_LOCATION", "MONITOR_HIGH_POWER_LOCATION", "FINE_LOCATION", "COARSE_LOCATION"),
        )

        for ((kind, ops) in kinds) {
            for (op in ops) {
                val uses = read(report(op, "          Running start at: +1s0ms")).uses
                assertEquals(op, listOf(kind), uses.map { it.kind })
            }
        }
    }

    @Test
    fun `a running use whose duration cannot be read is kept without it`() {
        assertEquals(
            listOf(ActiveUse(LiveUse.CAMERA, "com.ejemplo.a", 10190, null, null)),
            read(report("CAMERA", "          Running start at: hace un rato")).uses,
        )
    }

    @Test
    fun `a report with nothing running is an empty list`() {
        assertEquals(RunningOps(emptyList(), emptySet()), read(report("CAMERA")))
    }

    @Test
    fun `a report cut inside the apps is not an empty list`() {
        val lines = sample("running_ops.txt").toList()
        val cut = lines.indexOfFirst { "RECORD_AUDIO" in it }

        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseRunningOps(lines.take(cut).asSequence()),
        )
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf("Permission Denial: can't dump AppOps service from from pid=1, uid=10200")

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseRunningOps(lines))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseRunningOps(emptySequence()))
        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseRunningOps(sequenceOf("Current AppOps Service state:", "  Uid u0a190:", "  Settings:")),
        )
    }
}
