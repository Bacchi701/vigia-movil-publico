package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ProcessMemory
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import com.vigiamovil.core.text
import org.junit.Assert.assertEquals
import org.junit.Test

class MemoryParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    @Test
    fun `reads average PSS and RSS with decimal commas and skips processes without them`() {
        assertEquals(
            Reading.Available(
                listOf(
                    ProcessMemory("com.ejemplo.navegador", 10190, pssBytes = 123_731_968, rssBytes = 137_363_456),
                    ProcessMemory(".procesosistema", 1001, pssBytes = 15_728_640, rssBytes = 52_428_800),
                    ProcessMemory("com.ejemplo.enorme", 10200, pssBytes = 1_181_116_006, rssBytes = 39_845_888),
                ),
            ),
            parseMemory(sample("procstats.txt")),
        )
    }

    @Test
    fun `reads kilobytes, plain bytes and processes with a colon in the name`() {
        val lines = text(
            """
            AGGREGATED OVER LAST 24 HOURS:
              * com.ejemplo.app:remoto / u10a5 / v1:
                     TOTAL: *100% (700KB-812KB-900KB/1KB-2KB-3KB/0,00-512-900 over 1)
            """,
        )

        assertEquals(
            Reading.Available(
                listOf(ProcessMemory("com.ejemplo.app:remoto", 1_010_005, pssBytes = 831_488, rssBytes = 512)),
            ),
            parseMemory(lines),
        )
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf("Permission Denial: can't dump ProcessStats from from pid=1, uid=10200")

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseMemory(lines))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseMemory(emptySequence()))
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseMemory(sequenceOf("Otra cosa")))
    }

    @Test
    fun `totals outside a process are not memory`() {
        val lines = text(
            """
            AGGREGATED OVER LAST 24 HOURS:
              * com.ejemplo.sinmemoria / u0a158 / v1:
                     TOTAL: 3,2%
            Run time Stats:
                  TOTAL: +1d0h0m0s0ms (1MB-2MB-3MB/1MB-2MB-3MB/1MB-2MB-3MB over 1)
            """,
        )

        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseMemory(lines))
    }
}
