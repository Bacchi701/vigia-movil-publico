package com.vigiamovil.ui.screens

import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.AppSummary
import com.vigiamovil.data.RunningApp
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** [metric]: la medida que hay que pedir para ordenar así. */
enum class AppSort(val metric: AppMetric? = null) {
    NAME,
    LAST_ACCESS,
    PERMISSIONS,
    MEMORY(AppMetric.MEMORY),
    BATTERY(AppMetric.BATTERY),
    DATA(AppMetric.DATA),
    STORAGE(AppMetric.STORAGE),
    SCREEN_TIME(AppMetric.SCREEN_TIME),
}

/** [hiddenSystem]: apps del sistema que coinciden con la búsqueda pero el filtro no muestra. */
data class AppList(val apps: List<AppSummary>, val hiddenSystem: Int)

private val MARKS = Regex("\\p{Mn}+")

/** Sin mayúsculas ni tildes: "camara" encuentra "Cámara". */
private fun simplified(text: String) =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

/** [wanted] ya viene simplificado. */
private fun matches(label: String, packageName: String, wanted: String) =
    wanted in simplified(label) || wanted in packageName.lowercase()

/**
 * [apps] llega ordenada por nombre; los demás órdenes conservan ese desempate. [values] es, por paquete, el
 * último acceso o la medida por la que se ordena: las apps sin dato van al final.
 */
fun appList(
    apps: List<AppSummary>,
    query: String,
    sort: AppSort,
    showSystem: Boolean,
    values: Map<String, Long>,
): AppList {
    val wanted = simplified(query.trim())
    val matching = apps.filter { matches(it.label, it.packageName, wanted) }
    val visible = if (showSystem) matching else matching.filterNot { it.isSystem }
    val sorted = when (sort) {
        AppSort.NAME -> visible
        AppSort.PERMISSIONS -> visible.sortedByDescending { it.grantedResources.size }
        else -> visible.sortedByDescending { values[it.packageName] ?: Long.MIN_VALUE }
    }
    return AppList(sorted, matching.size - visible.size)
}

/** [totalApps] y [totalProcesses] cuentan todo lo que hay en marcha, también lo que no se muestra. */
data class RunningList(val apps: List<RunningApp>, val hiddenSystem: Int, val totalApps: Int, val totalProcesses: Int)

/** [all] llega ordenada de la más a la menos importante. */
fun runningList(all: List<RunningApp>, query: String, showSystem: Boolean): RunningList {
    val wanted = simplified(query.trim())
    val matching = all.filter { matches(it.label, it.packageName, wanted) }
    val visible = if (showSystem) matching else matching.filterNot { it.isSystem }
    return RunningList(
        apps = visible,
        hiddenSystem = matching.size - visible.size,
        totalApps = all.count { !it.packageName.startsWith("uid:") },
        totalProcesses = all.sumOf { it.processes },
    )
}

private val NOT_OPENED_MILLIS = TimeUnit.DAYS.toMillis(30)

/**
 * Las que Android no ha visto en pantalla en 30 días: sin registro o con uno más viejo. Las instaladas hace
 * menos no cuentan: todavía no han tenido esos 30 días.
 */
fun notOpened(apps: List<AppSummary>, lastUsed: Map<String, Long>, nowMillis: Long): List<AppSummary> {
    val since = nowMillis - NOT_OPENED_MILLIS
    return apps.filter { it.firstInstallMillis < since && (lastUsed[it.packageName] ?: Long.MIN_VALUE) < since }
}

/** Las que venían con el teléfono no se pueden desinstalar, y Vigía no ofrece quitarse a sí misma. */
fun canUninstall(packageName: String, isSystem: Boolean, ownPackage: String): Boolean =
    !isSystem && packageName != ownPackage
