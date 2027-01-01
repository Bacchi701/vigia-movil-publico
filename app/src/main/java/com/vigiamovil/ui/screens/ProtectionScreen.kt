package com.vigiamovil.ui.screens

import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.data.ProtectionReport
import com.vigiamovil.ui.common.Formats
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.openSettings
import com.vigiamovil.ui.common.rememberFormats
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A partir de estos meses sin parche se avisa. */
private const val OLD_PATCH_MONTHS = 6

/** "2026-01-01" como fecha en español; si viene en otro formato, tal cual. */
fun patchDate(patch: String, formats: Formats): String =
    runCatching { formats.date(LocalDate.parse(patch)) }.getOrDefault(patch)

private fun monthsOld(patch: String): Long? =
    runCatching { ChronoUnit.MONTHS.between(LocalDate.parse(patch), LocalDate.now()) }.getOrNull()

@Composable
fun ProtectionScreen(onBack: () -> Unit) {
    val protection = loader("protection") { protection() }
    val state by protection.state.collectAsStateWithLifecycle()
    // Al volver de Ajustes se vuelve a mirar.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { protection.reload() }

    ScreenList(
        title = stringResource(R.string.title_protection),
        onBack = onBack,
        actions = { RefreshAction(protection::reload) },
    ) {
        loadItems(state, "protection", protection::reload) { report -> sections(report) }
    }
}

private fun LazyListScope.sections(report: ProtectionReport) {
    item(key = "patch") {
        val formats = rememberFormats()
        val months = monthsOld(report.securityPatch)
        val old = months != null && months >= OLD_PATCH_MONTHS
        SectionCard(stringResource(R.string.patch_title), R.drawable.ic_shield, warning = old) {
            Text(patchDate(report.securityPatch, formats), style = MaterialTheme.typography.headlineSmall)
            if (months != null && old) {
                Text(pluralStringResource(R.plurals.patch_old, months.toInt(), months.toInt()))
            } else {
                Text(stringResource(R.string.patch_text))
            }
        }
    }
    item(key = "lock") {
        Setting(
            R.string.lock_title,
            stringResource(if (report.screenLock) R.string.lock_on else R.string.lock_off),
            stringResource(R.string.lock_text),
            warning = !report.screenLock,
            action = Settings.ACTION_SECURITY_SETTINGS,
        )
    }
    item(key = "usb") {
        Setting(
            R.string.usb_title,
            stringResource(if (report.usbDebugging) R.string.usb_on else R.string.usb_off),
            stringResource(R.string.usb_text),
            warning = report.usbDebugging,
            action = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        )
    }
    item(key = "wireless") {
        Setting(
            R.string.wireless_title,
            stringResource(
                when (report.wirelessDebugging) {
                    true -> R.string.wireless_on
                    false -> R.string.wireless_off
                    null -> R.string.wireless_unknown
                },
            ),
            stringResource(R.string.wireless_text),
            warning = report.wirelessDebugging == true,
            action = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        )
    }
    powers(
        "accessibility",
        R.string.accessibility_title,
        R.string.accessibility_text,
        report.accessibilityServices,
        Settings.ACTION_ACCESSIBILITY_SETTINGS,
    )
    powers("admins", R.string.admins_title, R.string.admins_text, report.deviceAdmins, Settings.ACTION_SECURITY_SETTINGS)
    powers(
        "listeners",
        R.string.listeners_title,
        R.string.listeners_text,
        report.notificationListeners,
        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
    )
    powers(
        "keyboards",
        R.string.keyboards_title,
        R.string.keyboards_text,
        report.keyboards,
        Settings.ACTION_INPUT_METHOD_SETTINGS,
    )
    powers(
        "overlay",
        R.string.overlay_title,
        R.string.overlay_text,
        report.overlayApps,
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        report.overlaySystemApps,
    )
    powers(
        "usage-access",
        R.string.usage_access_title,
        R.string.usage_access_text,
        report.usageAccessApps,
        Settings.ACTION_USAGE_ACCESS_SETTINGS,
        report.usageAccessSystemApps,
    )
}

private fun LazyListScope.powers(
    key: String,
    @StringRes title: Int,
    @StringRes explanation: Int,
    names: List<String>,
    action: String,
    systemNames: List<String> = emptyList(),
) {
    item(key = key) {
        var showSystem by rememberSaveable { mutableStateOf(false) }
        val shown = if (showSystem) names + systemNames else names
        Setting(
            title,
            when {
                shown.isNotEmpty() -> shown.joinToString("\n") { "• $it" }
                systemNames.isNotEmpty() -> stringResource(R.string.none_installed_by_you)
                else -> stringResource(R.string.none)
            },
            stringResource(explanation),
            warning = false,
            action = action,
        ) {
            if (systemNames.isNotEmpty()) {
                TextButton(onClick = { showSystem = !showSystem }) {
                    Text(
                        if (showSystem) {
                            stringResource(R.string.hide_system_powers)
                        } else {
                            pluralStringResource(R.plurals.show_system_powers, systemNames.size, systemNames.size)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Setting(
    @StringRes title: Int,
    value: String,
    explanation: String,
    warning: Boolean,
    action: String,
    extra: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    SectionCard(stringResource(title), if (warning) R.drawable.ic_warning else R.drawable.ic_shield, warning = warning) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(explanation, style = MaterialTheme.typography.bodyMedium)
        extra()
        TextButton(onClick = { openSettings(context, action) }) { Text(stringResource(R.string.open_settings)) }
    }
}
