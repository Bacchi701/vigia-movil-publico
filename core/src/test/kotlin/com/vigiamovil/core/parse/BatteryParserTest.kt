package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UidBattery
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import com.vigiamovil.core.text
import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    @Test
    fun `reads the estimated use of each UID`() {
        assertEquals(
            Reading.Available(listOf(UidBattery(10195, 400.0), UidBattery(1000, 15.5), UidBattery(10190, 0.0625))),
            parseBattery(sample("batterystats.txt")),
        )
    }

    @Test
    fun `ignores UID lines outside the estimated power section`() {
        val lines = text(
            """
            Statistics since last charge:
                UID 1000: 99
              Estimated power use (mAh):
                Capacity: 4000, Computed drain: 1600
                UID u0a1: 1,5 ( cpu=1,5 )

              All kernel wake locks:
                UID 1000: 42
            """,
        )

        assertEquals(Reading.Available(listOf(UidBattery(10001, 1.5))), parseBattery(lines))
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf("Permission Denial: can't dump BatteryStats from from pid=1, uid=10200")

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseBattery(lines))
    }

    @Test
    fun `no estimated power section or no UIDs is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseBattery(emptySequence()))
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseBattery(sequenceOf("    UID 1000: 3")))
        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseBattery(sequenceOf("  Estimated power use (mAh):", "    Capacity: 4000")),
        )
    }
}
