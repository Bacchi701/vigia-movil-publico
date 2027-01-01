package com.vigiamovil.ui.screens

import com.vigiamovil.core.logic.FULL_HISTORY
import com.vigiamovil.core.logic.groupByDay
import com.vigiamovil.core.logic.isLastKnownOnly
import com.vigiamovil.core.logic.moments
import com.vigiamovil.core.logic.serviceMoments
import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.AccessGroup
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.time.Instant
import java.time.ZoneId

/** Una fila de la línea de tiempo. */
sealed interface TimelineRow {
    val key: String

    data class Day(val epochDay: Long) : TimelineRow {
        override val key get() = "d:$epochDay"
    }

    data class Access(
        val group: AccessGroup,
        /** De parte de estos accesos solo se conoce el último: la cuenta es un mínimo. */
        val lastKnownOnly: Boolean = false,
        /** Cuántos fueron con un servicio activo y sin estar en pantalla. */
        val serviceCount: Int = 0,
    ) : TimelineRow {
        override val key get() = "a:${group.epochDay}|${group.packageName}|${group.resource}"
    }

    /** Periodo sin historial completo: que falten filas no significa que no pasara nada. */
    data class Gap(val range: LongRange) : TimelineRow {
        override val key get() = "g:${range.first}"
    }
}

private fun epochDayOf(millis: Long, zone: ZoneId) =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

/**
 * Agrupa los accesos como `groupByDay` e intercala los huecos. Cada hueco va donde termina y ninguno se
 * pierde, haya o no accesos.
 */
fun timelineRows(events: List<AccessEvent>, gaps: List<LongRange>, zone: ZoneId): List<TimelineRow> {
    val byRow = events.groupBy { Triple(epochDayOf(it.timeMillis, zone), it.packageName, it.resource) }
    val groups = groupByDay(events, zone)
    val pending = ArrayDeque(gaps.sortedByDescending { it.last })
    val rows = ArrayList<TimelineRow>(groups.size + pending.size)
    var day: Long? = null

    fun header(epochDay: Long) {
        if (day != epochDay) rows.add(TimelineRow.Day(epochDay))
        day = epochDay
    }

    for (group in groups) {
        while (pending.isNotEmpty() && pending.first().last >= group.lastMillis) {
            val gap = pending.removeFirst()
            if (epochDayOf(gap.last, zone) == group.epochDay) header(group.epochDay)
            rows.add(TimelineRow.Gap(gap))
        }
        header(group.epochDay)
        val own = byRow.getValue(Triple(group.epochDay, group.packageName, group.resource))
        val lastKnownOnly = own.any { !it.rejected && isLastKnownOnly(it, gaps) }
        rows.add(TimelineRow.Access(group, lastKnownOnly, serviceMoments(own)))
    }
    pending.forEach { rows.add(TimelineRow.Gap(it)) }
    return rows
}

/** Lo que se ha usado hoy de un recurso. Las apps del sistema se cuentan aparte; los rechazos no cuentan. */
data class ResourceToday(
    val resource: SensitiveResource,
    val accesses: Int,
    /** De la que accedió más recientemente a la que menos. */
    val packages: List<String>,
    val backgroundAccesses: Int,
    /** Con un servicio activo y sin estar en pantalla. */
    val serviceAccesses: Int,
    val systemAccesses: Int,
    val systemBackgroundAccesses: Int,
)

private fun backgroundMoments(events: List<AccessEvent>): Int =
    moments(events).count { same -> same.any { it.visibility == Visibility.BACKGROUND } }

/** [events] son los de hoy, del más reciente al más antiguo. */
fun todayByResource(events: List<AccessEvent>, systemPackages: Set<String>): List<ResourceToday> =
    FULL_HISTORY.map { resource ->
        val (system, own) = events
            .filter { it.resource == resource && !it.rejected }
            .partition { it.packageName in systemPackages }
        ResourceToday(
            resource = resource,
            accesses = moments(own).size,
            packages = own.map { it.packageName }.distinct(),
            backgroundAccesses = backgroundMoments(own),
            serviceAccesses = serviceMoments(own),
            systemAccesses = moments(system).size,
            systemBackgroundAccesses = backgroundMoments(system),
        )
    }
