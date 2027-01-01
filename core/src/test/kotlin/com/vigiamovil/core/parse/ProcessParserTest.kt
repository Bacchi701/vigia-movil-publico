package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.RunningProcess
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.sample
import com.vigiamovil.core.text
import org.junit.Assert.assertEquals
import org.junit.Test

class ProcessParserTest {
    private fun unavailable(reason: UnavailableReason) = Reading.Unavailable(reason)

    private fun read(lines: Sequence<String>): List<RunningProcess> =
        (parseProcesses(lines) as Reading.Available).value

    /** Un informe de un solo proceso, con su sección de cierre. */
    private fun report(vararg lines: String): Sequence<String> = sequenceOf(
        "  All known processes:",
        "  *APP* UID 10190 ProcessRecord{9c4ed1f 4669:com.ejemplo.a/u0a190}",
        "    user #0 uid=10190 gids={}",
        "    packageList={com.ejemplo.a}",
    ) + lines.asSequence() + sequenceOf("", "  OOM levels:")

    @Test
    fun `reads every process with its app, state, memory and services`() {
        assertEquals(
            listOf(
                RunningProcess(
                    pid = 4669, uid = 10190, name = "com.ejemplo.navegador",
                    packages = listOf("com.ejemplo.navegador"), state = ProcessState.FOREGROUND,
                    pssBytes = 276_824_064, pssAgeMillis = 2_190_374,
                    services = listOf(
                        "com.ejemplo.navegador/.DescargaService",
                        "com.ejemplo.navegador/com.ejemplo.lib.SyncService",
                    ),
                ),
                RunningProcess(
                    pid = 1316, uid = 1000, name = "system",
                    packages = listOf("android", "com.ejemplo.ajustes"), state = ProcessState.PERSISTENT,
                    pssBytes = 1_610_612_736, pssAgeMillis = 3_723_004, services = emptyList(),
                ),
                RunningProcess(
                    pid = 5001, uid = 10201, name = "com.ejemplo.reciente:remoto",
                    packages = listOf("com.ejemplo.reciente"), state = ProcessState.CACHED,
                    pssBytes = null, pssAgeMillis = null, services = emptyList(),
                ),
                // El proceso aislado cuenta para la app que lo pidió.
                RunningProcess(
                    pid = 30829, uid = 10202,
                    name = "com.ejemplo.visor:sandboxed_process0:org.ejemplo.SandboxService0:0",
                    packages = listOf("com.ejemplo.lector"), state = ProcessState.BOUND,
                    pssBytes = 5_347_737, pssAgeMillis = 2_834_454,
                    services = listOf("com.ejemplo.lector/org.ejemplo.SandboxService0:0"),
                ),
            ),
            read(sample("processes.txt")),
        )
    }

    @Test
    fun `the state follows Android's process states`() {
        fun state(code: Int): ProcessState? =
            read(report("    curProcState=$code mRepProcState=$code") + report("    curProcState=19").drop(1))
                .let { if (it.size == 2) it.first().state else null }

        val expected = mapOf(
            ProcessState.PERSISTENT to listOf(0, 1),
            ProcessState.FOREGROUND to listOf(2, 12),
            // Solo el 4 es un servicio en primer plano de la propia app; 3 y 5 vienen de un enlace ajeno.
            ProcessState.FOREGROUND_SERVICE to listOf(4),
            ProcessState.BOUND to listOf(3, 5),
            ProcessState.VISIBLE to listOf(6),
            ProcessState.BACKGROUND to listOf(7, 8, 9, 10, 11, 13, 14, 15),
            ProcessState.CACHED to listOf(16, 17, 18, 19),
        )
        for ((wanted, codes) in expected) {
            for (code in codes) assertEquals("estado $code", wanted, state(code))
        }
        // Desconocido (-1) o ya inexistente (20): no se inventa uno.
        for (code in listOf(-1, 20)) assertEquals("estado $code", null, state(code))
    }

    @Test
    fun `memory measured in another language or without a unit is still read`() {
        fun memory(line: String) = read(report("    lastPssTime=-1s0ms x=0", "    $line", "    curProcState=2")).single()

        assertEquals(5_347_737L, memory("lastPss=5.1MB lastSwapPss=0.00").pssBytes)
        assertEquals(800L, memory("lastPss=800 lastSwapPss=0,00").pssBytes)
        assertEquals(null, memory("lastPss=0,00 lastSwapPss=0,00").pssBytes)
        // Sin medida no hay antigüedad que dar.
        assertEquals(null, memory("lastPss=0,00 lastSwapPss=0,00").pssAgeMillis)
    }

    @Test
    fun `a report cut before the end of the process list is not available`() {
        val lines = sample("processes.txt").toList()
        val cut = lines.indexOfFirst { "com.ejemplo.reciente:remoto" in it } + 6

        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseProcesses(lines.take(cut).asSequence()),
        )
    }

    @Test
    fun `a process that cannot be read makes the whole list unavailable`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseProcesses(report("    otroEstado=2")))
        val badHeader = report("    curProcState=2") +
            sequenceOf("  *APP* UID 10191 OtroRegistro{x}", "    curProcState=2", "  OOM levels:")
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseProcesses(badHeader))
    }

    @Test
    fun `permission denial is a missing permission`() {
        val lines = sequenceOf(
            "Permission Denial: can't dump ActivityManager from from pid=1, uid=10200 due to missing " +
                "android.permission.PACKAGE_USAGE_STATS permission",
        )

        assertEquals(unavailable(UnavailableReason.MISSING_PERMISSION), parseProcesses(lines))
    }

    @Test
    fun `empty or unrecognised text is an unknown format`() {
        assertEquals(unavailable(UnavailableReason.UNKNOWN_FORMAT), parseProcesses(emptySequence()))
        assertEquals(
            unavailable(UnavailableReason.UNKNOWN_FORMAT),
            parseProcesses(text("ACTIVITY MANAGER RUNNING PROCESSES\n  All known processes:\n  OOM levels:")),
        )
    }
}
