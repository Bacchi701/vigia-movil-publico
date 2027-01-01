package com.vigiamovil.core.control

import org.junit.Assert.assertEquals
import org.junit.Test

class IsolatedHostsTest {
    private val process = ProcessKey(20, 1)

    @Test
    fun `lo que no se encuentra la primera vez se vuelve a preguntar`() {
        var asked = 0
        val hosts = IsolatedHosts { if (++asked == 1) null else mapOf(20 to 10190) }
        assertEquals(emptyMap<Int, Int>(), hosts.hostsOf(listOf(process)))
        assertEquals(mapOf(20 to 10190), hosts.hostsOf(listOf(process)))
        // Ya se sabe: no se pregunta más.
        hosts.hostsOf(listOf(process))
        assertEquals(2, asked)
    }

    @Test
    fun `lo que Android no dice se pregunta cada vez menos`() {
        var asked = 0
        val hosts = IsolatedHosts {
            asked++
            emptyMap()
        }
        repeat(21) { hosts.hostsOf(listOf(process)) }
        // Las tres primeras muestras y luego una de cada diez.
        assertEquals(5, asked)
    }

    @Test
    fun `un numero reutilizado es otro proceso`() {
        var host = 10190
        val hosts = IsolatedHosts { mapOf(20 to host) }
        hosts.hostsOf(listOf(process))
        host = 10200
        assertEquals(mapOf(20 to 10200), hosts.hostsOf(listOf(ProcessKey(20, 2))))
    }
}
