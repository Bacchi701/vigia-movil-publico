package com.vigiamovil.core.backup

import com.vigiamovil.core.logic.hasOwnKey
import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AppSample
import com.vigiamovil.core.model.DeviceReading

private const val DAY_MILLIS = 86_400_000L

/** Una recolección: cuándo fue y si el informe traía la línea de tiempo. */
data class CollectionMark(val timeMillis: Long, val hasTimeline: Boolean)

/**
 * Todo lo que Vigía guarda como historial. La referencia para detectar apps y componentes nuevos no lo es:
 * es de cada instalación.
 */
data class History(
    val accesses: List<AccessEvent> = emptyList(),
    val collections: List<CollectionMark> = emptyList(),
    val alerts: List<Alert> = emptyList(),
    val deviceReadings: List<DeviceReading> = emptyList(),
    val appSamples: List<AppSample> = emptyList(),
)

/** Cuántos registros hay de cada clase. Las recolecciones son contabilidad interna y no cuentan. */
data class RecordCounts(val accesses: Int, val alerts: Int, val deviceReadings: Int, val appSamples: Int) {
    val total: Int get() = accesses + alerts + deviceReadings + appSamples
}

fun History.counts(): RecordCounts = RecordCounts(accesses.size, alerts.size, deviceReadings.size, appSamples.size)

/** Lo que cae entre [fromMillis] y [toMillis]: fuera de ahí Vigía no lo guardaría. */
fun History.between(fromMillis: Long, toMillis: Long): History {
    val kept = fromMillis..toMillis
    return History(
        accesses = accesses.filter { it.timeMillis in kept },
        collections = collections.filter { it.timeMillis in kept },
        alerts = alerts.filter { it.timeMillis in kept },
        deviceReadings = deviceReadings.filter { it.timeMillis in kept },
        // El día es el local de la hora: no pueden separarse más de lo que separa una zona horaria.
        appSamples = appSamples.filter {
            it.timeMillis in kept && it.epochDay - Math.floorDiv(it.timeMillis, DAY_MILLIS) in -1L..1L
        },
    )
}

/** Lo que de una copia se puede restaurar y cuántos registros se quedan fuera, por cada motivo. */
data class Restorable(
    val history: History,
    /** Anteriores al tiempo que Vigía guarda. */
    val tooOld: Int,
    /** Con fecha futura o con datos que Vigía no habría escrito. */
    val discarded: Int,
)

/**
 * Nada posterior a [nowMillis]: un registro futuro ocuparía el sitio de uno real. Las alertas, además, solo
 * con su propia clave.
 */
fun History.restorable(fromMillis: Long, nowMillis: Long): Restorable {
    val recent = between(fromMillis, nowMillis)
    val kept = recent.copy(alerts = recent.alerts.filter { it.hasOwnKey() })
    val tooOld = accesses.count { it.timeMillis < fromMillis } +
        alerts.count { it.timeMillis < fromMillis } +
        deviceReadings.count { it.timeMillis < fromMillis } +
        appSamples.count { it.timeMillis < fromMillis }
    return Restorable(kept, tooOld, discarded = counts().total - tooOld - kept.counts().total)
}
