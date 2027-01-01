package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensorKind
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import org.junit.Assert.assertEquals
import org.junit.Test

class SensorParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    private fun use(uid: Int, sensor: SensorKind) = ActiveUse(LiveUse.SENSOR, null, uid, null, sensor)

    private fun lines() = sample("sensorservice.txt").toList()

    @Test
    fun `reads the active sensors of each connection with their kind`() {
        assertEquals(
            Reading.Available(listOf(use(10190, SensorKind.MOTION), use(10190, SensorKind.STEPS))),
            parseSensorConnections(lines().asSequence()),
        )
    }

    @Test
    fun `a sensor that is not listed or is the maker's own is another sensor`() {
        val changed = lines().map { it.replace("accelerometer(1)", "propio(65541)") }
            .filterNot { it.startsWith("0x000000bf") }

        assertEquals(
            Reading.Available(listOf(use(10190, SensorKind.OTHER), use(10190, SensorKind.OTHER))),
            parseSensorConnections(changed.asSequence()),
        )
    }

    @Test
    fun `with sensors turned off for privacy nobody is given data`() {
        val off = lines().map { it.replace("Sensor Privacy: disabled", "Sensor Privacy: enabled") }

        assertEquals(Reading.Available(emptyList<ActiveUse>()), parseSensorConnections(off.asSequence()))
    }

    @Test
    fun `no connections is an empty list`() {
        val lines = sequenceOf("Sensor Privacy: disabled", "0 active connections", "0 direct connections")

        assertEquals(Reading.Available(emptyList<ActiveUse>()), parseSensorConnections(lines))
    }

    @Test
    fun `a cut report is not available`() {
        val beforeTheEnd = lines().takeWhile { "direct connections" !in it }
        val oneConnectionMissing = lines().takeWhile { "Connection Number: 2" !in it } + "0 direct connections"

        for (cut in listOf(beforeTheEnd, oneConnectionMissing)) {
            assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseSensorConnections(cut.asSequence()))
        }
    }

    @Test
    fun `a connection whose app cannot be read is not available`() {
        val changed = lines().map { it.replace("uid 10191", "user 10191") }

        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseSensorConnections(changed.asSequence()))
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf("Permission Denial: can't dump SensorService from pid=1, uid=10200")

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseSensorConnections(lines))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseSensorConnections(emptySequence()))
        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseSensorConnections(sequenceOf("Sensor List:", "0 direct connections")),
        )
    }
}
