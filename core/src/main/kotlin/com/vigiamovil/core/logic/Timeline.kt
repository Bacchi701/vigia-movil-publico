package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.AccessGroup
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.time.Instant
import java.time.ZoneId

/** Identidad de un acceso: paquete, operación, minuto y si fue rechazado. */
fun accessKey(event: AccessEvent): String =
    "${event.packageName}|${event.op}|${event.timeMillis / 60_000}|${event.rejected}"

/**
 * Deja un acceso por [accessKey]. Prefiere la hora exacta a la de la línea de tiempo y, a igualdad,
 * el que fue en segundo plano, para no ocultarlo.
 */
fun dedupe(events: List<AccessEvent>): List<AccessEvent> =
    events.groupBy(::accessKey).values.map { same ->
        same.maxBy { (if (it.fromTimeline) 0 else 2) + (if (it.visibility == Visibility.BACKGROUND) 1 else 0) }
    }

/**
 * Periodos sin datos. Cada recolección alcanza hasta [windowMillis] hacia atrás: si entre dos pasó
 * más tiempo, lo que va de la primera al comienzo del alcance de la segunda se perdió.
 */
fun findGaps(collections: List<Long>, windowMillis: Long): List<LongRange> =
    collections.sorted()
        .zipWithNext()
        .filter { (previous, next) -> next - previous > windowMillis }
        .map { (previous, next) -> previous..(next - windowMillis) }

/** Los huecos que caen desde [sinceMillis], recortados a ese comienzo. */
fun clipGaps(gaps: List<LongRange>, sinceMillis: Long): List<LongRange> =
    gaps.filter { it.last > sinceMillis }.map { maxOf(it.first, sinceMillis)..it.last }

/**
 * Lo que no está completo desde [sinceMillis]: lo anterior al alcance de la primera lectura con línea
 * de tiempo ([collections]) y los huecos entre lecturas. Antes de [nowMillis] menos [retentionMillis]
 * no se guarda nada, así que ahí no empieza ningún hueco.
 */
fun historyGaps(
    collections: List<Long>,
    nowMillis: Long,
    sinceMillis: Long,
    windowMillis: Long,
    retentionMillis: Long,
): List<LongRange> {
    val since = maxOf(sinceMillis, nowMillis - retentionMillis)
    // Sin ninguna línea de tiempo no hay ningún tramo completo.
    val coveredFrom = collections.minOrNull()?.let { it - windowMillis } ?: nowMillis
    val beforeFirst = if (since < coveredFrom) listOf(since..coveredFrom) else emptyList()
    // "Ahora" cuenta como la próxima lectura: si la última es vieja, lo de en medio ya se perdió.
    return beforeFirst + clipGaps(findGaps(collections + nowMillis, windowMillis), since)
}

/** Los recursos de los que Android guarda cada acceso (7 días); de los demás, solo el último. */
val FULL_HISTORY: Set<SensitiveResource> =
    setOf(SensitiveResource.CAMERA, SensitiveResource.MICROPHONE, SensitiveResource.LOCATION)

/**
 * `true` si de ese momento solo se sabe que [event] fue el último acceso de la app: es de un recurso
 * sin historial, o no viene de la línea de tiempo y cae en uno de los [gaps] de [historyGaps].
 */
fun isLastKnownOnly(event: AccessEvent, gaps: List<LongRange>): Boolean =
    event.resource !in FULL_HISTORY || (!event.fromTimeline && gaps.any { event.timeMillis in it })

/**
 * Los accesos agrupados por app, minuto y rechazo. Android puede anotar un mismo momento con dos
 * operaciones de un recurso (ubicación exacta y aproximada): [events] deben ser de un solo recurso.
 */
fun moments(events: List<AccessEvent>): Collection<List<AccessEvent>> =
    events.groupBy { Triple(it.packageName, it.timeMillis / 60_000, it.rejected) }.values

/** Momentos en los que se usó el recurso solo con un servicio en primer plano, sin estar en pantalla. */
fun serviceMoments(events: List<AccessEvent>): Int = moments(events).count { same ->
    !same.first().rejected && same.all { it.visibility == Visibility.FOREGROUND_SERVICE }
}

/** Día local como número de días desde 1970-01-01. */
internal fun epochDay(millis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

/**
 * Una fila por día, app y recurso: del día más reciente al más antiguo y, dentro del día, por el
 * último acceso. Las cuentas son de [moments]: `count` incluye los rechazados y `backgroundCount` solo
 * cuenta los que sí ocurrieron.
 */
fun groupByDay(events: List<AccessEvent>, zone: ZoneId): List<AccessGroup> =
    events.groupBy { Triple(epochDay(it.timeMillis, zone), it.packageName, it.resource) }
        .map { (key, group) ->
            val (day, packageName, resource) = key
            val moments = moments(group)
            AccessGroup(
                epochDay = day,
                packageName = packageName,
                resource = resource,
                count = moments.size,
                firstMillis = group.minOf { it.timeMillis },
                lastMillis = group.maxOf { it.timeMillis },
                backgroundCount = moments.count { same ->
                    !same.first().rejected && same.any { it.visibility == Visibility.BACKGROUND }
                },
                rejectedCount = moments.count { it.first().rejected },
                proxyPackages = group.mapNotNullTo(mutableSetOf()) { it.proxyPackage },
            )
        }
        .sortedWith(compareByDescending<AccessGroup> { it.epochDay }.thenByDescending { it.lastMillis })
