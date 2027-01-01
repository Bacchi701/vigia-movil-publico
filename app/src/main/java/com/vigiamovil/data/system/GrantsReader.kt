package com.vigiamovil.data.system

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.vigiamovil.data.Grants

/** Qué permisos de los que se conceden desde el PC tiene la app ahora. */
class GrantsReader(private val context: Context) {
    fun read() = Grants(
        dump = granted(Manifest.permission.DUMP),
        usageStats = granted(Manifest.permission.PACKAGE_USAGE_STATS),
        batteryStats = granted(Manifest.permission.BATTERY_STATS),
    )

    private fun granted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}
