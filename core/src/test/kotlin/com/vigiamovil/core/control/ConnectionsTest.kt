package com.vigiamovil.core.control

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HEADER = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode"
private const val HEADER6 =
    "  sl  local_address                         remote_address                        st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode"

/** Direcciones inventadas, con el formato de Linux. */
private val REPORT = """
== tcp
$HEADER
   0: 0100007F:13AD 00000000:0000 0A 00000000:00000000 00:00000000 00000000  2000        0 11 1
   1: 00000000:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000 10200        0 12 1
   2: 0201A8C0:C350 0A0200C0:01BB 01 00000000:00000000 00:00000000 00000000 10190        0 13 1
   3: 0201A8C0:C351 0A0200C0:01BB 01 00000000:00000000 00:00000000 00000000 10190        0 14 1
   4: 0201A8C0:C352 0A0200C0:01BB 06 00000000:00000000 00:00000000 00000000     0        0 15 1
   5: 0201A8C0:C355 0B0200C0:01BB 08 00000000:00000000 00:00000000 00000000 10200        0 20 1
   6: 0201A8C0:C356 0C0200C0:01BB 02 00000000:00000000 00:00000000 00000000 10200        0 21 1
== tcp6
$HEADER6
   0: 0000000000000000FFFF00000201A8C0:C353 0000000000000000FFFF0000010300C6:146C 01 00000000:00000000 00:00000000 00000000 10190        0 16 1
   1: B80D0120000000000000000001000000:C354 B80D0120000000000000000002000000:01BB 01 00000000:00000000 00:00000000 00000000 10300        0 17 1
== udp
$HEADER
   0: 0201A8C0:9C40 08080808:0035 01 00000000:00000000 00:00000000 00000000 10300        0 18 1
   1: 00000000:14E9 00000000:0000 07 00000000:00000000 00:00000000 00000000 10300        0 19 1
""".trimIndent()

class ConnectionsTest {
    private val sockets = (parseSockets(REPORT.lineSequence()) as Reading.Available).value

    @Test
    fun `lee direcciones IPv4, IPv6 y IPv4 dentro de IPv6`() {
        val remotes = sockets.filter { !it.listening }.map { "${it.remoteAddress} ${it.remotePort}" }
        assertEquals(
            listOf("192.0.2.10 443", "192.0.2.10 443", "198.0.3.1 5228", "2001:db8::2 443", "8.8.8.8 53"),
            remotes,
        )
    }

    @Test
    fun `agrupa por app sin repetir destinos ni contar lo que no sale del telefono`() {
        val byUid = connectionsByUid(sockets)
        assertEquals(listOf(10190, 10300, 10200), byUid.map { it.uid })
        assertEquals(2, byUid[0].remotes.size)
        assertEquals(listOf(8080), byUid[2].listening.map { it.localPort })
    }

    @Test
    fun `el servicio solo envia lo que se va a contar`() {
        val sent = REPORT.lines().filter { it.startsWith("   ") }
        val filter = SocketFilter()
        // Fuera la escucha en 127.0.0.1, el destino repetido y las conexiones cerrándose o sin abrir.
        val tcp = sent.take(7).filter { filter.keeps("tcp", it) }
        assertEquals(listOf("1:", "2:"), tcp.map { it.trim().substringBefore(' ') })
        assertTrue(filter.keeps("tcp", HEADER))
        assertTrue(filter.keeps("udp", sent[sent.size - 2]))
        assertFalse(filter.keeps("udp", sent.last()))
    }

    @Test
    fun `las conexiones al propio telefono no llenan el informe`() {
        val filter = SocketFilter()
        val own = "   0: 0100007F:C350 0100007F:1F90 01 00000000:00000000 00:00000000 00000000 10200        0 12 1"
        assertFalse(filter.keeps("tcp", own))
        assertFalse(filter.keeps("udp", own))
    }

    @Test
    fun `un informe incompleto no se entrega`() {
        val reading = parseSockets((REPORT + "\n" + TRUNCATED_REPORT).lineSequence())
        assertEquals(Reading.Unavailable(UnavailableReason.FAILED), reading)
    }

    @Test
    fun `un informe que no se reconoce no parece un telefono sin conexiones`() {
        val reading = parseSockets(sequenceOf("== tcp", "Permission denied"))
        assertEquals(Reading.Unavailable(UnavailableReason.UNKNOWN_FORMAT), reading)
    }
}
