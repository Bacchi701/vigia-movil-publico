package com.vigiamovil.core.logic

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.RunningProcess
import com.vigiamovil.core.model.SensorKind

/** Los procesos de un mismo UID, que es como se muestra una app. */
data class AppProcesses(
    val uid: Int,
    val packages: List<String>,
    /** El más importante de sus procesos. */
    val state: ProcessState,
    /** La suma de los que tienen medida; `null` si ninguno la tiene. */
    val pssBytes: Long?,
    /** La medida más vieja de las sumadas. */
    val pssAgeMillis: Long?,
    val processes: Int,
    val services: Int,
)

/** Una fila por app: primero las más importantes y, a igualdad, las que más memoria usan. */
fun groupByApp(processes: List<RunningProcess>): List<AppProcesses> =
    processes.groupBy { it.uid }
        .map { (uid, same) ->
            val measured = same.filter { it.pssBytes != null }
            AppProcesses(
                uid = uid,
                packages = same.flatMap { it.packages }.distinct(),
                state = same.minOf { it.state },
                pssBytes = if (measured.isEmpty()) null else measured.sumOf { it.pssBytes ?: 0 },
                pssAgeMillis = measured.mapNotNull { it.pssAgeMillis }.maxOrNull(),
                processes = same.size,
                services = same.sumOf { it.services.size },
            )
        }
        .sortedWith(
            compareBy<AppProcesses> { it.state }.thenByDescending { it.pssBytes ?: -1L }.thenBy { it.uid },
        )

/**
 * De las conexiones a sensores, las que no son de una app en caché ([cachedUids]): a esas Android no les
 * entrega datos. Los UID del sistema cuentan siempre: para los sensores están siempre activos.
 */
fun reachableSensorUses(sensors: List<ActiveUse>, cachedUids: Set<Int>): List<ActiveUse> =
    sensors.filterNot { use -> use.uid?.let { isAppUid(it) && it in cachedUids } == true }

/** Todos los usos en curso de una app y una clase. */
data class UseGroup(
    val kind: LiveUse,
    val packageName: String?,
    val uid: Int?,
    /** Desde el que empezó antes; `null` si Android no lo dice de ninguno. */
    val sinceAgoMillis: Long?,
    /** Las clases de sensor, sin repetir. */
    val sensors: List<SensorKind>,
)

/** Junta los usos por clase y paquete o, si no hay paquete, por UID. */
fun groupUses(uses: List<ActiveUse>): List<UseGroup> =
    uses.groupBy { it.kind to (it.packageName ?: it.uid) }
        .map { (_, same) ->
            UseGroup(
                kind = same.first().kind,
                packageName = same.first().packageName,
                uid = same.first().uid,
                sinceAgoMillis = same.mapNotNull { it.sinceAgoMillis }.maxOrNull(),
                sensors = same.mapNotNull { it.sensor }.distinct().sorted(),
            )
        }
