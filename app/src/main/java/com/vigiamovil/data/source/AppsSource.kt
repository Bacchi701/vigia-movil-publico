package com.vigiamovil.data.source

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.vigiamovil.core.logic.resourcePermissions
import com.vigiamovil.core.logic.resourcesFromPermissions
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.data.AppSummary
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Una app instalada. [requested] y [granted] solo traen los permisos que a Vigía le interesan.
 * [summary] lee el nombre y el instalador, que es lo caro: solo se hace para las apps que lo piden.
 */
class InstalledApp(
    val packageName: String,
    val uid: Int,
    val isSystem: Boolean,
    val grantedResources: Set<SensitiveResource>,
    val requested: Set<String>,
    val granted: Set<String>,
    val storageUuid: UUID,
    describe: () -> AppSummary,
) {
    val summary: AppSummary by lazy(describe)
}

fun List<InstalledApp>.uidByPackage(): Map<String, Int> = associate { it.packageName to it.uid }

private val WATCHED_PERMISSIONS = resourcePermissions +
    Manifest.permission.SYSTEM_ALERT_WINDOW +
    Manifest.permission.PACKAGE_USAGE_STATS

/** Acceso especial de un paquete: lo que diga AppOps y, si está por defecto, [granted]. */
internal fun AppOpsManager.specialAccess(permission: String, uid: Int, packageName: String, granted: Boolean): Boolean {
    // Para "Acceso de uso", permissionToOp devuelve null (visto en Android 14): hay que nombrar la operación.
    val op = when (permission) {
        Manifest.permission.PACKAGE_USAGE_STATS -> AppOpsManager.OPSTR_GET_USAGE_STATS
        else -> AppOpsManager.permissionToOp(permission) ?: return false
    }
    // Marcado como obsoleto, pero es el que da el modo tal como está puesto, sin anotar un acceso.
    @Suppress("DEPRECATION")
    val mode = unsafeCheckOpRawNoThrow(op, uid, packageName)
    return when (mode) {
        AppOpsManager.MODE_ALLOWED -> true
        AppOpsManager.MODE_DEFAULT -> granted
        else -> false
    }
}

/** Las apps instaladas y sus permisos. Guarda la lista en memoria hasta que cambian los paquetes. */
class AppsSource(context: Context) {
    private val packageManager = context.packageManager
    private val appOps = context.getSystemService(AppOpsManager::class.java)

    /** Nombre e instalador: solo cambian al instalar o actualizar. */
    private class Details(val updatedMillis: Long, val label: String, val installer: String?)

    private val details = ConcurrentHashMap<String, Details>()
    private var cache = emptyList<InstalledApp>()
    private var sequence = 0

    /**
     * Con [fresh] se vuelven a leer los permisos aunque no haya cambiado ningún paquete: concederlos o
     * quitarlos no cuenta como cambio para Android.
     */
    @Synchronized
    fun all(fresh: Boolean = false): List<InstalledApp> {
        val changed = packageManager.getChangedPackages(sequence)
        if (changed != null) sequence = changed.sequenceNumber
        if (fresh || changed != null || cache.isEmpty()) cache = load()
        return cache
    }

    /** Acceso especial de una app: lo que diga AppOps y, si está por defecto, el permiso. */
    fun hasSpecialAccess(app: InstalledApp, permission: String): Boolean =
        permission in app.requested &&
            appOps.specialAccess(permission, app.uid, app.packageName, permission in app.granted)

    private fun load(): List<InstalledApp> {
        val packages = packageManager.getInstalledPackages(
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        )
        details.keys.retainAll(packages.mapTo(HashSet()) { it.packageName })
        return packages.mapNotNull(::toApp)
    }

    private fun toApp(info: PackageInfo): InstalledApp? {
        val application = info.applicationInfo ?: return null
        val name = info.packageName
        val updated = info.lastUpdateTime
        val installed = info.firstInstallTime

        val requested = mutableSetOf<String>()
        val granted = mutableSetOf<String>()
        info.requestedPermissions?.forEachIndexed { index, permission ->
            if (permission !in WATCHED_PERMISSIONS) return@forEachIndexed
            requested += permission
            val flags = info.requestedPermissionsFlags?.get(index) ?: 0
            if (flags and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) granted += permission
        }
        // "Acceso a todos los archivos" no es un permiso normal sino un acceso especial.
        val allFiles = Manifest.permission.MANAGE_EXTERNAL_STORAGE
        if (allFiles in requested && appOps.specialAccess(allFiles, application.uid, name, allFiles in granted)) {
            granted += allFiles
        }

        val isSystem = application.flags and ApplicationInfo.FLAG_SYSTEM != 0
        val resources = resourcesFromPermissions(granted)
        return InstalledApp(name, application.uid, isSystem, resources, requested, granted, application.storageUuid) {
            val known = describe(name, updated, application)
            AppSummary(name, known.label, application.uid, isSystem, known.installer, resources, installed)
        }
    }

    private fun describe(packageName: String, updatedMillis: Long, application: ApplicationInfo): Details =
        details[packageName]?.takeIf { it.updatedMillis == updatedMillis }
            ?: Details(
                updatedMillis,
                application.loadLabel(packageManager).toString(),
                runCatching { packageManager.getInstallSourceInfo(packageName).installingPackageName }.getOrNull(),
            ).also { details[packageName] = it }
}
