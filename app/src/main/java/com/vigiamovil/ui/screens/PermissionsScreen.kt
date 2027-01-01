package com.vigiamovil.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.vigiamovil.R
import com.vigiamovil.data.Grants
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.openSettings

private class Required(val permission: String, @StringRes val purpose: Int, val granted: (Grants) -> Boolean)

private val REQUIRED = listOf(
    Required(Manifest.permission.DUMP, R.string.purpose_dump, Grants::dump),
    Required(Manifest.permission.PACKAGE_USAGE_STATS, R.string.purpose_usage, Grants::usageStats),
    Required(Manifest.permission.BATTERY_STATS, R.string.purpose_battery, Grants::batteryStats),
)

@Composable
fun PermissionsScreen(
    grants: Grants,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    batteryUnrestricted: () -> Boolean,
    onShizuku: () -> Unit,
) {
    val context = LocalContext.current
    // La versión de depuración tiene otro nombre de paquete: se usa el de esta instalación.
    val commands = remember { REQUIRED.joinToString("\n") { "adb shell pm grant ${context.packageName} ${it.permission}" } }

    var notifications by remember { mutableStateOf(notificationsEnabled(context)) }
    var unrestricted by remember { mutableStateOf(batteryUnrestricted()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        notifications = notificationsEnabled(context)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notifications = notificationsEnabled(context)
        unrestricted = batteryUnrestricted()
    }

    ScreenList(title = stringResource(R.string.title_permissions), onBack = onBack) {
        item(key = "status") {
            SectionCard(
                stringResource(if (grants.complete) R.string.permissions_ok else R.string.permissions_pending),
                R.drawable.ic_key,
                warning = !grants.complete,
            ) {
                REQUIRED.forEach { required ->
                    val granted = required.granted(grants)
                    Row(
                        Modifier.semantics(true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(if (granted) R.drawable.ic_check else R.drawable.ic_warning),
                            contentDescription = null,
                        )
                        Text(
                            stringResource(
                                if (granted) R.string.granted else R.string.missing,
                                stringResource(required.purpose),
                            ),
                            Modifier.weight(1f),
                        )
                    }
                }
                OutlinedButton(onClick = onCheck) { Text(stringResource(R.string.check_again)) }
            }
        }
        item(key = "shizuku") {
            SectionCard(stringResource(R.string.title_shizuku), R.drawable.ic_shield, onClick = onShizuku) {
                Text(stringResource(R.string.shizuku_entry))
            }
        }
        item(key = "commands") {
            SectionCard(stringResource(R.string.commands_title), R.drawable.ic_clipboard) {
                Text(stringResource(R.string.commands_steps))
                SelectionContainer {
                    Text(commands, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("adb", commands))
                    },
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_copy), contentDescription = null)
                        Text(stringResource(R.string.copy_commands))
                    }
                }
                Note(stringResource(R.string.commands_after))
            }
        }
        item(key = "notifications") {
            SectionCard(stringResource(R.string.notifications_title), R.drawable.ic_bell) {
                Text(stringResource(if (notifications) R.string.notifications_on else R.string.notifications_off))
                if (!notifications) {
                    // Tras una negativa, o con el permiso dado pero los avisos apagados, Android no pregunta.
                    val onlySettings = denied ||
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        PackageManager.PERMISSION_GRANTED
                    Button(
                        onClick = {
                            if (onlySettings) {
                                openSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS, context.packageName)
                            } else {
                                request.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                    ) { Text(stringResource(if (onlySettings) R.string.open_settings else R.string.allow_notifications)) }
                }
            }
        }
        item(key = "battery") {
            SectionCard(stringResource(R.string.background_reading_title), R.drawable.ic_activity) {
                Text(stringResource(if (unrestricted) R.string.battery_unrestricted else R.string.battery_restricted))
                if (!unrestricted) Text(stringResource(R.string.battery_gaps))
                Text(stringResource(R.string.battery_tip), style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(
                    onClick = {
                        openSettings(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, context.packageName)
                    },
                ) { Text(stringResource(R.string.open_app_settings)) }
            }
        }
    }
}
