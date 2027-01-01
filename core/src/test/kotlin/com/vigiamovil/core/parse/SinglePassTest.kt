package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.sample
import java.time.ZoneId
import org.junit.Assert.assertTrue
import org.junit.Test

/** En el teléfono las líneas llegan por una tubería: cada lector solo puede recorrerlas una vez. */
class SinglePassTest {
    private fun once(name: String) = sample(name).constrainOnce()

    @Test
    fun `every parser reads its report in a single pass`() {
        val readings = listOf(
            parseAccessReport(once("appops.txt"), ZoneId.of("UTC")),
            parseMemory(once("procstats.txt")),
            parseBattery(once("batterystats.txt")),
            parseTemperatures(once("thermal.txt")),
            parseProcesses(once("processes.txt")),
            parseRunningOps(once("running_ops.txt")),
            parseSensorConnections(once("sensorservice.txt")),
        )

        assertTrue(readings.all { it is Reading.Available })
    }
}
