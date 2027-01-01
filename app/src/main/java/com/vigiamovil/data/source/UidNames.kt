package com.vigiamovil.data.source

import android.app.usage.NetworkStats
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.vigiamovil.R
import com.vigiamovil.core.logic.isAppUid
import com.vigiamovil.core.logic.mainPackageByUid

/**
 * Cómo mostrar cada UID en las listas "por app". [packageName] empieza por `uid:` cuando el UID no es
 * de ninguna app instalada.
 */
data class UidName(val packageName: String, val label: String)

class UidNames(private val context: Context, apps: List<InstalledApp>) {
    private val byUid = apps.groupBy { it.uid }
    private val mainByUid = mainPackageByUid(apps.uidByPackage())

    /** Apps que ofrecen una VPN: su tráfico puede repetir el de otras. */
    private val vpnPackages: Set<String> = context.packageManager
        .queryIntentServices(Intent(VpnService.SERVICE_INTERFACE), 0)
        .mapTo(HashSet()) { it.serviceInfo.packageName }

    fun of(uid: Int): UidName {
        val apps = byUid[uid].orEmpty()
        val main = mainByUid[uid]
        if (main == null) {
            val label = when {
                uid == NetworkStats.Bucket.UID_REMOVED -> context.getString(R.string.uid_removed)
                uid == NetworkStats.Bucket.UID_TETHERING -> context.getString(R.string.uid_tethering)
                // Un UID de app que no está aquí no es del sistema: no hay que cargarle su consumo.
                isAppUid(uid) -> context.getString(R.string.uid_gone_app, uid)
                else -> context.getString(R.string.uid_system, uid)
            }
            return UidName("uid:$uid", label)
        }
        var label = apps.first { it.packageName == main }.summary.label
        if (apps.size > 1) label = context.getString(R.string.uid_shared, label, apps.size - 1)
        if (apps.any { it.packageName in vpnPackages }) label = context.getString(R.string.uid_vpn, label)
        return UidName(main, label)
    }
}
