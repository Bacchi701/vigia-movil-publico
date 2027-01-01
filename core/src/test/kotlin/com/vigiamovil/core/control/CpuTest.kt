package com.vigiamovil.core.control

import com.vigiamovil.core.model.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun sample(vararg lines: String) = (parseCpuSample(lines.asSequence()) as Reading.Available).value

class CpuTest {
    private val before = sample(
        "cpu 1000 800",
        "p 10 10190 5 40 1000 com.ejemplo.a",
        "p 11 10190 6 10 500 com.ejemplo.a:fondo",
        "p 12 1000 1 100 200 system_server",
    )
    private val after = sample(
        "cpu 2000 1500",
        "p 10 10190 5 140 1100 com.ejemplo.a",
        "p 11 10190 6 60 500 com.ejemplo.a:fondo",
        "p 12 1000 9 30 200 otro con espacios",
    )

    @Test
    fun `reparte el procesador por app entre las dos muestras`() {
        val usage = cpuUsage(before, after)!!
        assertEquals(30.0, usage.totalPercent, 0.001)
        val app = usage.byUid.first()
        assertEquals(10190, app.uid)
        assertEquals(15.0, app.percent, 0.001)
        assertEquals(1600L, app.rssBytes)
        assertEquals(2, app.processes)
        // El proceso 12 es otro (arrancó después): cuenta lo suyo desde cero.
        assertEquals(3.0, usage.byUid[1].percent, 0.001)
    }

    @Test
    fun `un proceso aislado cuenta para la app que lo pidio, no para la que dice su nombre`() {
        val sample = sample(
            "cpu 1000 800",
            "p 20 99012 1 1 10 com.google.android.webview:sandboxed_process0",
            "p 21 90001 1 1 10 com.ejemplo.victima:x",
            "p 22 10500 1 1 10 com.ejemplo.a:otro",
            "h 20 10190",
            // Un proceso que no es aislado no cambia de dueño.
            "h 22 10190",
        )
        assertEquals(listOf(10190, 90001, 10500), sample.processes.map { it.uid })
    }

    @Test
    fun `el nombre de un proceso no puede anadir lineas ni alargar el informe`() {
        assertEquals("a p 1 0 b", cleanProcessName("a\rp 1\n0\tb"))
        assertEquals(100, cleanProcessName("x".repeat(500)).length)
        assertTrue(parseCpuSample(sequenceOf("cpu 1 1", "p 1 0 1 1 1 init", TRUNCATED_REPORT)) is Reading.Unavailable)
    }

    @Test
    fun `un informe cortado no se entrega aunque la marca llegue pegada a otra linea`() {
        val glued = sequenceOf("cpu 1 1", "p 1 0 1 1 1 init", TRUNCATED_REPORT + "h 20 10190")
        assertTrue(parseCpuSample(glued) is Reading.Unavailable)
    }

    @Test
    fun `sin tiempo entre muestras o sin datos no hay cifra`() {
        assertNull(cpuUsage(before, before))
        assertTrue(parseCpuSample(sequenceOf("cpu 1 1")) is Reading.Unavailable)
        assertTrue(parseCpuSample(sequenceOf("p 1 0 1 1 1 init")) is Reading.Unavailable)
    }
}
