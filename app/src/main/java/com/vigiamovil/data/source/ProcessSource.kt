package com.vigiamovil.data.source

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.SystemClock
import android.os.health.SystemHealthManager
import android.os.health.UidHealthStats
import com.vigiamovil.R
import com.vigiamovil.core.logic.SharedReading
import com.vigiamovil.core.logic.UidMemory
import com.vigiamovil.core.logic.memoryByUid
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UidBattery
import com.vigiamovil.core.parse.parseBattery
import com.vigiamovil.core.parse.parseMemory
import com.vigiamovil.data.Grants
import com.vigiamovil.data.ProcessExit
import com.vigiamovil.data.system.SystemDump

/**
 * La media de memoria de 24 h y la batería desde la última carga apenas cambian en un minuto: abrir
 * varias apps seguidas no vuelve a pedir los informes.
 */
private const val REUSE_MILLIS = 60_000L

/** Memoria, batería, CPU y cierres de las apps. */
class ProcessSource(private val context: Context, private val dump: SystemDump) {
    private val health = context.getSystemService(SystemHealthManager::class.java)
    private val activity = context.getSystemService(ActivityManager::class.java)

    private val memoryReport = SharedReading(REUSE_MILLIS, SystemClock::elapsedRealtime) {
        dump.read("procstats", "--hours", "24") { parseMemory(it) }
    }
    private val batteryReport = SharedReading(REUSE_MILLIS, SystemClock::elapsedRealtime) {
        dump.read("batterystats", "--charged") { parseBattery(it) }
    }

    /** Media de las últimas 24 horas por UID. */
    fun memory(grants: Grants): Reading<Map<Int, UidMemory>> =
        readIf(grants.dump && grants.usageStats) { memoryReport.get() }
            .map(::memoryByUid)

    /** Estimación desde la última carga completa, por UID. */
    fun battery(grants: Grants): Reading<List<UidBattery>> =
        readIf(grants.dump && grants.usageStats) { batteryReport.get() }

    /** CPU (usuario y sistema) desde la última carga completa. */
    fun cpuMillis(uid: Int): Reading<Long> {
        val stats = health.takeUidSnapshot(uid)
        val keys = intArrayOf(
            UidHealthStats.MEASUREMENT_USER_CPU_TIME_MS,
            UidHealthStats.MEASUREMENT_SYSTEM_CPU_TIME_MS,
        ).filter(stats::hasMeasurement)
        return readingOf(if (keys.isEmpty()) null else keys.sumOf(stats::getMeasurement))
    }

    /** Los cierres que Android recuerda, del más reciente al más antiguo. Necesita DUMP. */
    fun exits(packageName: String): List<ProcessExit> =
        activity.getHistoricalProcessExitReasons(packageName, 0, 0)
            .map { ProcessExit(it.timestamp, context.getString(reasonText(it.reason)), it.description) }

    private fun reasonText(reason: Int): Int = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> R.string.exit_self
        ApplicationExitInfo.REASON_SIGNALED -> R.string.exit_signaled
        ApplicationExitInfo.REASON_LOW_MEMORY -> R.string.exit_low_memory
        ApplicationExitInfo.REASON_CRASH -> R.string.exit_crash
        ApplicationExitInfo.REASON_CRASH_NATIVE -> R.string.exit_crash_native
        ApplicationExitInfo.REASON_ANR -> R.string.exit_anr
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> R.string.exit_initialization
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> R.string.exit_permission_change
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> R.string.exit_resources
        ApplicationExitInfo.REASON_USER_REQUESTED -> R.string.exit_user_requested
        ApplicationExitInfo.REASON_USER_STOPPED -> R.string.exit_user_stopped
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> R.string.exit_dependency
        ApplicationExitInfo.REASON_OTHER -> R.string.exit_other
        ApplicationExitInfo.REASON_FREEZER -> R.string.exit_freezer
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> R.string.exit_package_state
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> R.string.exit_package_updated
        else -> R.string.exit_unknown
    }
}
