package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import com.vigiamovil.core.text
import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    @Test
    fun `prefers the current HAL temperatures and drops zeros`() {
        assertEquals(
            Reading.Available(listOf(Temperature("battery", 2, 26.5), Temperature("CPU0", 0, 41.5))),
            parseTemperatures(sample("thermal.txt")),
        )
    }

    @Test
    fun `falls back to cached temperatures and drops what is not a temperature`() {
        val lines = sample("thermal.txt").takeWhile { !it.startsWith("Current temperatures") } +
            sequenceOf("\tTemperature{mValue=12.0, mType=7, mName=ibat, mStatus=0}")

        assertEquals(Reading.Available(listOf(Temperature("battery", 2, 23.0))), parseTemperatures(lines))
    }

    @Test
    fun `sensors without any usable value are unavailable`() {
        val lines = text(
            """
            Current temperatures from HAL:
            	Temperature{mValue=0.0, mType=3, mName=skin, mStatus=0}
            	Temperature{mValue=NaN, mType=0, mName=CPU0, mStatus=0}
            	Temperature{mValue=80.0, mType=8, mName=socd, mStatus=0}
            """,
        )

        assertEquals(unavailable(UnavailableReason.FAILED), parseTemperatures(lines))
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf("Permission Denial: can't dump ThermalManagerService from from pid=1, uid=10200")

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseTemperatures(lines))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseTemperatures(emptySequence()))
        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseTemperatures(sequenceOf("Thermal Status: 0", "Current temperatures from HAL:")),
        )
    }
}
