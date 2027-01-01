package com.vigiamovil.core.control

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.parse.unrecognised

/** Un proceso en un momento: el tiempo de procesador que lleva gastado y la memoria que ocupa ahora. */
data class ProcessTicks(
    val pid: Int,
    val uid: Int,
    /** Cuándo arrancó: distingue dos procesos que reutilizan el mismo número. */
    val startTicks: Long,
    val cpuTicks: Long,
    val rssBytes: Long,
    val name: String,
)

data class CpuSample(val totalTicks: Long, val idleTicks: Long, val processes: List<ProcessTicks>)

private const val MAX_NAME = 100

/** Un nombre de proceso no puede añadir líneas al informe ni alargarlo sin límite: lo elige cada app. */
fun cleanProcessName(name: String): String =
    String(CharArray(minOf(name.length, MAX_NAME)) { if (name[it] < ' ') ' ' else name[it] })

/** UID de un proceso aislado, de la zygote común o de la de una app. */
fun isIsolatedUid(uid: Int): Boolean = uid % 100_000 >= 90_000

/** Lo de un UID entre dos muestras. [percent] es sobre todo el procesador, con todos sus núcleos. */
data class UidCpu(val uid: Int, val percent: Double, val rssBytes: Long, val processes: Int)

data class CpuUsage(val totalPercent: Double, val byUid: List<UidCpu>)

/**
 * Lee las líneas `cpu <total> <parado>`, `p <pid> <uid> <arranque> <gastado> <memoria> <nombre>` y `h <pid> <uid>`
 * que escribe el servicio de consola. Sin la línea del total o sin procesos es "formato desconocido".
 *
 * `h` dice qué app pidió un proceso aislado, según Android, y su gasto pasa a ella. Sin esa línea queda aparte:
 * el nombre del proceso lo elige la app y no sirve para atribuirlo.
 */
fun parseCpuSample(lines: Sequence<String>): Reading<CpuSample> {
    var total: Long? = null
    var idle: Long? = null
    val processes = ArrayList<ProcessTicks>()
    val hosts = HashMap<Int, Int>()
    for (line in lines) {
        if (line.startsWith(TRUNCATED_REPORT)) return Reading.Unavailable(UnavailableReason.FAILED)
        val fields = line.split(' ', limit = 7)
        when (fields[0]) {
            "cpu" -> {
                total = fields.getOrNull(1)?.toLongOrNull()
                idle = fields.getOrNull(2)?.toLongOrNull()
            }
            "p" -> if (fields.size == 7) {
                val pid = fields[1].toIntOrNull() ?: continue
                val uid = fields[2].toIntOrNull() ?: continue
                val start = fields[3].toLongOrNull() ?: continue
                val ticks = fields[4].toLongOrNull() ?: continue
                val rss = fields[5].toLongOrNull() ?: continue
                processes += ProcessTicks(pid, uid, start, ticks, rss, fields[6])
            }
            "h" -> {
                val pid = fields.getOrNull(1)?.toIntOrNull() ?: continue
                hosts[pid] = fields.getOrNull(2)?.toIntOrNull() ?: continue
            }
        }
    }
    val totalTicks = total
    val idleTicks = idle
    return if (totalTicks == null || idleTicks == null || processes.isEmpty()) {
        unrecognised(denied = false)
    } else {
        val attributed = processes.map { process ->
            val host = hosts[process.pid]
            if (host != null && isIsolatedUid(process.uid)) process.copy(uid = host) else process
        }
        Reading.Available(CpuSample(totalTicks, idleTicks, attributed))
    }
}

/**
 * El reparto del procesador entre dos muestras, primero el que más gastó. `null` si no pasó tiempo. Un proceso
 * que no estaba en la primera cuenta desde cero: arrancó entre las dos.
 */
fun cpuUsage(before: CpuSample, after: CpuSample): CpuUsage? {
    val elapsed = after.totalTicks - before.totalTicks
    if (elapsed <= 0) return null
    val previous = before.processes.associateBy { it.pid to it.startTicks }
    val idle = (after.idleTicks - before.idleTicks).coerceIn(0, elapsed)
    val byUid = after.processes.groupBy { it.uid }.map { (uid, own) ->
        val spent = own.sumOf { (it.cpuTicks - (previous[it.pid to it.startTicks]?.cpuTicks ?: 0)).coerceAtLeast(0) }
        UidCpu(uid, (spent * 100.0 / elapsed).coerceAtMost(100.0), own.sumOf { it.rssBytes }, own.size)
    }
    return CpuUsage(
        totalPercent = (elapsed - idle) * 100.0 / elapsed,
        byUid = byUid.sortedWith(compareByDescending<UidCpu> { it.percent }.thenByDescending { it.rssBytes }),
    )
}
