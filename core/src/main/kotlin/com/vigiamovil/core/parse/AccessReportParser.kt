package com.vigiamovil.core.parse

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.AccessReport
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

private const val TIMESTAMP_LENGTH = 23
private val TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

/** `s` = acceso propio; `tpd`/`upd` = a través de otra app; `tp`/`up` = hizo de intermediaria. */
private val OWN_OR_PROXIED = setOf("s", "tpd", "upd")
private val KNOWN_FLAGS = OWN_OR_PROXIED + setOf("tp", "up")

/**
 * Lee `dumpsys appops --include-discrete 0` en una sola pasada. La sangría de cada línea dice qué es:
 * 2 = UID, 4 = paquete, 6 = operación y más adentro, los accesos.
 */
fun parseAccessReport(lines: Sequence<String>, zone: ZoneId): Reading<AccessReport> {
    val events = ArrayList<AccessEvent>()
    var inTimeline = false
    var denied = false
    var recognised = false
    var timelineLines = 0
    var timelineRead = 0
    var uid: Int? = null
    var packageName: String? = null
    var op: String? = null

    for (line in lines) {
        val start = line.indexOfFirst { it != ' ' }
        when {
            start < 0 -> continue
            start < 4 -> {
                if (line.startsWith("Discrete accesses:")) inTimeline = true
                if (isDenial(line)) denied = true
                val label = if (inTimeline) "Uid: " else "Uid "
                uid = if (start == 2 && line.startsWith(label, start)) {
                    parseUid(line.substring(start + label.length).trimEnd(' ', ':'))
                } else {
                    null
                }
                packageName = null
                op = null
            }
            start < 6 -> {
                val label = if (inTimeline) "Package: " else "Package "
                packageName = if (line.startsWith(label, start)) {
                    line.substring(start + label.length).trimEnd(' ', ':')
                } else {
                    null
                }
                op = null
            }
            start == 6 -> {
                op = if (inTimeline) {
                    line.substring(start).trimEnd()
                } else {
                    // "NOMBRE (modo): "; las líneas "NOMBRE: mode=..." no abren una operación.
                    val end = line.indexOf(" (", start)
                    if (end < 0) null else line.substring(start, end)
                }
            }
            else -> {
                val rejected = !inTimeline && line.startsWith("Reject: [", start)
                if (!rejected && !line.startsWith(if (inTimeline) "Access [" else "Access: [", start)) continue
                val currentUid = uid ?: continue
                val currentPackage = packageName ?: continue
                val currentOp = op ?: continue
                val resource = SensitiveResource.fromOp(currentOp)
                // De lo que no se sigue basta leer una línea, para saber que el formato es el conocido.
                if (resource == null && recognised) continue
                if (inTimeline && resource != null) timelineLines++

                // "[estado-marca]" seguido de la fecha local.
                val open = line.indexOf('[', start)
                val close = line.indexOf(']', open)
                val dash = line.indexOf('-', open)
                if (dash < 0 || dash > close) continue
                val visibility = Visibility.fromStateCode(line.substring(open + 1, dash)) ?: continue
                val flags = line.substring(dash + 1, close)
                if (flags !in KNOWN_FLAGS) continue
                var at = close + 1
                if (line.startsWith(" at ", at)) at += 4 else if (line.startsWith(" ", at)) at += 1
                val time = parseTime(line, at, zone) ?: continue

                recognised = true
                if (resource == null) continue
                if (inTimeline) timelineRead++
                if (flags !in OWN_OR_PROXIED) continue
                val rest = at + TIMESTAMP_LENGTH
                events += AccessEvent(
                    uid = currentUid,
                    packageName = currentPackage,
                    op = currentOp,
                    resource = resource,
                    timeMillis = time,
                    durationMillis = if (inTimeline) timelineDuration(line, rest) else duration(line, rest),
                    visibility = visibility,
                    rejected = rejected,
                    proxyPackage = if (flags == "s") null else proxyPackage(line, rest),
                    fromTimeline = inTimeline,
                )
            }
        }
    }

    if (!recognised) return unrecognised(denied)
    // Si la sección está pero no se entiende ninguna de sus líneas, no hay línea de tiempo.
    val hasTimeline = inTimeline && (timelineLines == 0 || timelineRead > 0)
    return Reading.Available(AccessReport(events, hasTimeline))
}

private fun parseTime(line: String, at: Int, zone: ZoneId): Long? {
    if (at + TIMESTAMP_LENGTH > line.length) return null
    return try {
        LocalDateTime.parse(line.substring(at, at + TIMESTAMP_LENGTH), TIMESTAMP)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    } catch (_: DateTimeParseException) {
        null
    }
}

/** Texto entre [prefix] y el siguiente [end], buscando desde [from]. */
private fun field(line: String, from: Int, prefix: String, end: Char): String? {
    val found = line.indexOf(prefix, from)
    if (found < 0) return null
    return line.substring(found + prefix.length).substringBefore(end)
}

/** `duration=+1m2s3ms` de la sección principal. */
private fun duration(line: String, from: Int): Long? = field(line, from, " duration=+", ' ')?.let(::parseDuration)

/** `for 60000 milliseconds` de la línea de tiempo. */
private fun timelineDuration(line: String, from: Int): Long? = field(line, from, " for ", ' ')?.toLongOrNull()

/** `proxy[uid=1, pkg=nombre, attributionTag=x]`. */
private fun proxyPackage(line: String, from: Int): String? =
    field(line, from, "pkg=", ',')?.takeIf { it != "null" }
