package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.RunningOps

private val KIND_OF_OP: Map<String, LiveUse> = listOf(
    LiveUse.CAMERA to listOf("CAMERA", "PHONE_CALL_CAMERA"),
    LiveUse.MICROPHONE to listOf("RECORD_AUDIO", "PHONE_CALL_MICROPHONE"),
    LiveUse.LOCATION to
        listOf("MONITOR_LOCATION", "MONITOR_HIGH_POWER_LOCATION", "FINE_LOCATION", "COARSE_LOCATION"),
).flatMap { (kind, ops) -> ops.map { it to kind } }.toMap()

private const val RUNNING = "Running start at: "

/**
 * Lee de `dumpsys appops` lo que se está usando ahora y qué UID están en caché (`state=cch`). La sangría dice
 * qué es: 2 = UID, 4 = su estado o un paquete, 6 = operación y más adentro, los accesos. Para decir "nada en
 * uso" el informe tiene que seguir después de los UID: cortado a medias, no se sabe.
 */
fun parseRunningOps(lines: Sequence<String>): Reading<RunningOps> {
    val uses = ArrayList<ActiveUse>()
    val cachedUids = HashSet<Int>()
    var recognised = false
    var uidsSeen = false
    var ended = false
    var denied = false
    var uid: Int? = null
    var packageName: String? = null
    var op: String? = null

    for (line in lines) {
        if (isDenial(line)) denied = true
        val start = line.indexOfFirst { it != ' ' }
        when {
            start < 0 -> continue
            start <= 2 -> {
                uid = if (start == 2 && line.startsWith("Uid ", start)) {
                    parseUid(line.substring(start + 4).trimEnd(' ', ':'))
                } else {
                    null
                }
                if (uid != null) uidsSeen = true
                ended = uid == null && uidsSeen
                packageName = null
                op = null
            }
            start == 4 -> {
                if (line.startsWith("state=cch", start)) uid?.let(cachedUids::add)
                packageName = if (line.startsWith("Package ", start)) {
                    line.substring(start + 8).trimEnd(' ', ':')
                } else {
                    null
                }
                op = null
            }
            start == 6 -> {
                // "NOMBRE (modo): "; las líneas "NOMBRE: mode=..." no abren una operación.
                val end = line.indexOf(" (", start)
                op = if (end < 0) null else line.substring(start, end)
            }
            else -> {
                val currentUid = uid ?: continue
                val currentPackage = packageName ?: continue
                val currentOp = op ?: continue
                if (line.startsWith("Access: [", start) || line.startsWith("Reject: [", start)) {
                    recognised = true
                } else if (line.startsWith(RUNNING, start)) {
                    recognised = true
                    val kind = KIND_OF_OP[currentOp] ?: continue
                    val since = parseDuration(line.substring(start + RUNNING.length).trim().removePrefix("+"))
                    uses += ActiveUse(kind, currentPackage, currentUid, since, sensor = null)
                }
            }
        }
    }

    return if (!recognised || !ended) unrecognised(denied) else Reading.Available(RunningOps(uses, cachedUids))
}
