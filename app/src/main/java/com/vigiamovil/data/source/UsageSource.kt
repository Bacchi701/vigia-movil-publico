package com.vigiamovil.data.source

import android.app.usage.UsageStatsManager
import android.content.Context
import com.vigiamovil.core.model.Reading

/** Uso de las apps. Necesita "Acceso de uso". */
class UsageSource(context: Context) {
    private val manager = context.getSystemService(UsageStatsManager::class.java)

    /**
     * Android no recorta los tramos al periodo pedido: se piden los de un día (si no, puede sumar semanas
     * enteras) y se cuentan solo los que empiezan dentro, así que falta como mucho el primer día.
     */
    fun foregroundMillis(packageName: String, sinceMillis: Long, untilMillis: Long): Reading<Long> {
        val days = dailyStats(sinceMillis, untilMillis)
        // Sin ninguna app en el periodo es que no se puede leer, no que no se haya usado el teléfono.
        return readingOf(
            if (days.isEmpty()) null else days.filter { it.packageName == packageName }.sumOf { it.totalTimeInForeground },
        )
    }

    /** Lo mismo para todas las apps a la vez; las que no tienen tiempo anotado no salen. */
    fun foregroundByPackage(sinceMillis: Long, untilMillis: Long): Reading<Map<String, Long>> {
        val days = dailyStats(sinceMillis, untilMillis)
        val byPackage = days.groupBy { it.packageName }
            .mapValues { (_, same) -> same.sumOf { it.totalTimeInForeground } }
            .filterValues { it > 0 }
        return readingOf(byPackage.takeIf { days.isNotEmpty() })
    }

    /**
     * La última vez que cada app estuvo en pantalla, según Android, que lo guarda hasta unos dos años. Un
     * teclado, un widget o un servicio pueden trabajar sin que conste.
     */
    fun lastUsed(untilMillis: Long): Reading<Map<String, Long>> {
        val years = manager.queryUsageStats(UsageStatsManager.INTERVAL_YEARLY, 0, untilMillis)
        val last = years.filter { it.lastTimeUsed > 0 }
            .groupBy { it.packageName }
            .mapValues { (_, same) -> same.maxOf { it.lastTimeUsed } }
        return readingOf(last.takeIf { years.isNotEmpty() })
    }

    private fun dailyStats(sinceMillis: Long, untilMillis: Long) =
        manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, sinceMillis, untilMillis)
            .filter { it.firstTimeStamp >= sinceMillis }
}
