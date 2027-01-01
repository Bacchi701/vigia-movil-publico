package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AppDay
import com.vigiamovil.core.model.AppSample
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.UidBattery
import java.time.ZoneId

/**
 * `true` si toca anotar la memoria y la batería por app: nunca se hizo o la última tiene al menos
 * [intervalMillis]. Una "última" posterior a [nowMillis] (se atrasó la hora) no bloquea las siguientes.
 */
fun appSampleDue(lastMillis: Long?, nowMillis: Long, intervalMillis: Long): Boolean =
    lastMillis == null || nowMillis < lastMillis || nowMillis - lastMillis >= intervalMillis

/**
 * Una muestra por cada UID de app de [uidByPackage] que salga en algún informe, con el nombre de su paquete
 * principal. Los UID sin app instalada no se anotan, y lo que un informe no trae queda en `null`.
 */
fun appSamples(
    memory: Map<Int, UidMemory>,
    battery: List<UidBattery>,
    uidByPackage: Map<String, Int>,
    nowMillis: Long,
    zone: ZoneId,
): List<AppSample> {
    val day = epochDay(nowMillis, zone)
    val batteryByUid = battery.groupBy { it.uid }
    return mainPackageByUid(uidByPackage).mapNotNull { (uid, packageName) ->
        val pss = memory[uid]?.pssBytes
        val mah = batteryByUid[uid]?.maxOf { it.milliampHours }
        if (pss == null && mah == null) null else AppSample(day, packageName, pss, mah, nowMillis)
    }
}

private fun <T : Comparable<T>> larger(a: T?, b: T?): T? = if (a == null || (b != null && b > a)) b else a

/** Dos muestras del mismo día y app: el valor mayor de cada dato y la hora más nueva. */
fun mergeAppSample(stored: AppSample?, new: AppSample): AppSample =
    if (stored == null) {
        new
    } else {
        new.copy(
            memoryBytes = larger(stored.memoryBytes, new.memoryBytes),
            batteryMah = larger(stored.batteryMah, new.batteryMah),
            timeMillis = maxOf(stored.timeMillis, new.timeMillis),
        )
    }

/**
 * Los días de [sinceDay] a [today] con alguna muestra o algún dato de red, del más reciente al más antiguo.
 * Una muestra posterior a hoy (se atrasó la hora) no se muestra.
 */
fun appDays(samples: List<AppSample>, usage: Map<Long, DataUsage>, sinceDay: Long, today: Long): List<AppDay> {
    val byDay = samples.associateBy { it.epochDay }
    return (byDay.keys + usage.keys)
        .filter { it in sinceDay..today }
        .sortedDescending()
        .map { AppDay(it, byDay[it], usage[it]) }
}
