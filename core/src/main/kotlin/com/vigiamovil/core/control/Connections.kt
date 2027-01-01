package com.vigiamovil.core.control

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.parse.unrecognised

enum class Protocol { TCP, UDP }

/** Una conexión abierta, o un puerto a la escucha, de un UID. */
data class Socket(
    val uid: Int,
    val protocol: Protocol,
    val localAddress: String,
    val localPort: Int,
    val remoteAddress: String,
    val remotePort: Int,
    /** `true` si es un puerto TCP esperando que otros se conecten. */
    val listening: Boolean,
)

/** Las conexiones de una app, sin repetir destinos, y los puertos que tiene abiertos hacia fuera. */
data class UidConnections(val uid: Int, val remotes: List<Socket>, val listening: List<Socket>)

private const val LISTEN = 0x0A
private const val ESTABLISHED = 0x01

/** Línea con la que el servicio de consola avisa de que no le cupo todo. */
const val TRUNCATED_REPORT = "== incompleto"

/**
 * Elige las líneas de `/proc/net/<file>` que envía el servicio de consola: las cabeceras, las conexiones
 * establecidas, los puertos TCP a la escucha y el UDP con destino. Lo que no sale del teléfono y los destinos
 * repetidos de una misma app no se envían: así una app no llena el informe conectándose consigo misma.
 */
class SocketFilter {
    private val seen = HashSet<String>()

    fun keeps(file: String, line: String): Boolean {
        val fields = line.trim().split(' ').filter(String::isNotEmpty)
        if (fields.getOrNull(0) == "sl") return true
        val protocol = if (file.startsWith("tcp")) Protocol.TCP else Protocol.UDP
        val socket = socketOf(protocol, fields) ?: return false
        val address = if (socket.listening) socket.localAddress else socket.remoteAddress
        if (isLoopback(address)) return false
        val key = if (socket.listening) {
            "L ${socket.uid} ${socket.localPort}"
        } else {
            "${socket.uid} $protocol ${socket.remoteAddress} ${socket.remotePort}"
        }
        return seen.add(key)
    }
}

/**
 * Lee `/proc/net/{tcp,tcp6,udp,udp6}`, cada uno precedido de una línea `== nombre`. Solo quedan las conexiones
 * establecidas y los puertos a la escucha. Sin ninguna cabecera reconocible es "formato desconocido", para que
 * un informe distinto no parezca un teléfono sin conexiones; uno incompleto no se entrega.
 */
fun parseSockets(lines: Sequence<String>): Reading<List<Socket>> {
    var protocol: Protocol? = null
    var headers = 0
    val sockets = ArrayList<Socket>()
    for (line in lines) {
        if (line == TRUNCATED_REPORT) return Reading.Unavailable(UnavailableReason.FAILED)
        if (line.startsWith("== ")) {
            protocol = if (line.startsWith("== tcp")) Protocol.TCP else Protocol.UDP
            continue
        }
        val fields = line.trim().split(' ').filter(String::isNotEmpty)
        if (fields.getOrNull(0) == "sl" && "uid" in fields) {
            headers++
            continue
        }
        val kind = protocol ?: continue
        socketOf(kind, fields)?.let(sockets::add)
    }
    return if (headers == 0) unrecognised(denied = false) else Reading.Available(sockets)
}

private fun socketOf(protocol: Protocol, fields: List<String>): Socket? {
    if (fields.size < 8 || !fields[0].endsWith(':')) return null
    val (localAddress, localPort) = endpoint(fields[1]) ?: return null
    val (remoteAddress, remotePort) = endpoint(fields[2]) ?: return null
    val state = fields[3].toIntOrNull(16) ?: return null
    val uid = fields[7].toIntOrNull() ?: return null
    val listening = protocol == Protocol.TCP && state == LISTEN
    val open = if (protocol == Protocol.TCP) state == ESTABLISHED else remotePort != 0
    if (!listening && !open) return null
    return Socket(uid, protocol, localAddress, localPort, remoteAddress, remotePort, listening)
}

/** `0100007F:13AD` → 127.0.0.1 y 5037. La dirección viene en palabras de 32 bits con los bytes al revés. */
private fun endpoint(text: String): Pair<String, Int>? {
    val address = text.substringBefore(':')
    val port = text.substringAfter(':', "").toIntOrNull(16) ?: return null
    if (address.length != 8 && address.length != 32) return null
    val bytes = IntArray(address.length / 2)
    for (word in 0 until address.length / 8) {
        for (i in 0 until 4) {
            val at = word * 8 + i * 2
            bytes[word * 4 + 3 - i] = address.substring(at, at + 2).toIntOrNull(16) ?: return null
        }
    }
    return formatAddress(bytes) to port
}

private fun formatAddress(bytes: IntArray): String {
    if (bytes.size == 4) return bytes.joinToString(".")
    // ::ffff:a.b.c.d es una dirección IPv4 usada desde un socket IPv6.
    if ((0 until 10).all { bytes[it] == 0 } && bytes[10] == 0xFF && bytes[11] == 0xFF) {
        return bytes.copyOfRange(12, 16).joinToString(".")
    }
    val groups = IntArray(8) { bytes[it * 2] shl 8 or bytes[it * 2 + 1] }
    // La racha más larga de grupos a cero (de dos o más) se abrevia con "::".
    var start = -1
    var length = 1
    var i = 0
    while (i < 8) {
        var end = i
        while (end < 8 && groups[end] == 0) end++
        if (end - i > length) {
            start = i
            length = end - i
        }
        i = if (end == i) i + 1 else end
    }
    val hex = groups.map { it.toString(16) }
    return if (start < 0) {
        hex.joinToString(":")
    } else {
        hex.take(start).joinToString(":") + "::" + hex.drop(start + length).joinToString(":")
    }
}

/** Dirección que no sale del propio teléfono. */
fun isLoopback(address: String): Boolean = address == "::1" || address.startsWith("127.")

private fun isAnyAddress(address: String): Boolean = address == "::" || address == "0.0.0.0"

/**
 * Agrupa por UID, primero el que más destinos tiene. Deja fuera lo que no sale del teléfono. Un puerto a la
 * escucha cuenta si otros equipos podrían alcanzarlo.
 */
fun connectionsByUid(sockets: List<Socket>): List<UidConnections> =
    sockets.groupBy { it.uid }
        .map { (uid, own) ->
            val remotes = own
                .filter { !it.listening && !isLoopback(it.remoteAddress) && !isAnyAddress(it.remoteAddress) }
                .distinctBy { Triple(it.protocol, it.remoteAddress, it.remotePort) }
                .sortedWith(compareBy<Socket>({ it.remoteAddress }, { it.remotePort }))
            val listening = own
                .filter { it.listening && !isLoopback(it.localAddress) }
                .distinctBy { it.localPort }
                .sortedBy { it.localPort }
            UidConnections(uid, remotes, listening)
        }
        .filter { it.remotes.isNotEmpty() || it.listening.isNotEmpty() }
        .sortedWith(compareByDescending<UidConnections> { it.remotes.size }.thenBy { it.uid })
