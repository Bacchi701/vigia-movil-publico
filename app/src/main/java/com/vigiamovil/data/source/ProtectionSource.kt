package com.vigiamovil.data.source

import android.Manifest
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.app.NotificationManagerCompat
import com.vigiamovil.core.model.ProtectionState
import com.vigiamovil.data.ProtectionReport

/** Ajustes de seguridad y apps con poderes especiales. No necesita ningún permiso. */
class ProtectionSource(private val context: Context, private val apps: AppsSource) {
    private val packageManager = context.packageManager
    private val resolver = context.contentResolver

    /** Componentes activos, para avisar de los nuevos. */
    fun state() = ProtectionState(
        accessibilityServices = accessibilityServices().mapTo(mutableSetOf()) { it.flattenToShortString() },
        deviceAdmins = deviceAdmins().mapTo(mutableSetOf()) { it.flattenToShortString() },
    )

    fun report(): ProtectionReport {
        // Sin releer todos los paquetes: los accesos especiales se preguntan a AppOps en el momento.
        val installed = apps.all()
        val byPackage = installed.associateBy { it.packageName }
        fun label(packageName: String) = byPackage[packageName]?.summary?.label ?: packageName

        /** Nombre propio del componente y, si no se puede leer, el de su app. */
        fun componentLabel(component: ComponentName, read: () -> CharSequence) =
            runCatching { read().toString() }.getOrElse { label(component.packageName) }

        /** Nombres de las apps con [permission]: primero las del usuario, después las del sistema. */
        fun withAccess(permission: String): Pair<List<String>, List<String>> {
            val (system, user) = installed
                .filter { apps.hasSpecialAccess(it, permission) }
                .partition { it.isSystem }
            return user.map { it.summary.label }.sorted() to system.map { it.summary.label }.sorted()
        }

        val (overlay, overlaySystem) = withAccess(Manifest.permission.SYSTEM_ALERT_WINDOW)
        val (usageAccess, usageAccessSystem) = withAccess(Manifest.permission.PACKAGE_USAGE_STATS)

        return ProtectionReport(
            securityPatch = Build.VERSION.SECURITY_PATCH,
            screenLock = context.getSystemService(KeyguardManager::class.java).isDeviceSecure,
            usbDebugging = Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) == 1,
            // Ajuste no público: si Android no deja leerlo, no se sabe.
            wirelessDebugging = runCatching { Settings.Global.getInt(resolver, "adb_wifi_enabled") == 1 }.getOrNull(),
            accessibilityServices = accessibilityServices().map { component ->
                componentLabel(component) { packageManager.getServiceInfo(component, 0).loadLabel(packageManager) }
            },
            deviceAdmins = deviceAdmins().map { component ->
                componentLabel(component) { packageManager.getReceiverInfo(component, 0).loadLabel(packageManager) }
            },
            keyboards = context.getSystemService(InputMethodManager::class.java).enabledInputMethodList
                .map { it.loadLabel(packageManager).toString() },
            notificationListeners = NotificationManagerCompat.getEnabledListenerPackages(context)
                .map(::label)
                .sorted(),
            overlayApps = overlay,
            usageAccessApps = usageAccess,
            overlaySystemApps = overlaySystem,
            usageAccessSystemApps = usageAccessSystem,
        )
    }

    /** Los que Android tiene marcados como activados, estén o no funcionando en este momento. */
    private fun accessibilityServices(): List<ComponentName> =
        Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .mapNotNull(ComponentName::unflattenFromString)

    private fun deviceAdmins(): List<ComponentName> =
        context.getSystemService(DevicePolicyManager::class.java).activeAdmins.orEmpty()
}
