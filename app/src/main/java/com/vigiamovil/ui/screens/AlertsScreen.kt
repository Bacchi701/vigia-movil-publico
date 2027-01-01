package com.vigiamovil.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.MessageState
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.rememberAppLabel
import com.vigiamovil.ui.common.rememberFormats

/** Las alertas y cuándo se leyó por última vez: sin lectura, "no hay alertas" no querría decir nada. */
data class AlertsData(val alerts: List<Alert>, val lastCollectionMillis: Long?)

suspend fun VigiaRepository.alertsData() = AlertsData(alerts(), lastCollectionMillis())

@Composable
fun AlertsScreen(
    main: MainState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onApp: (String) -> Unit,
    onPermissions: () -> Unit,
) {
    val alerts = loader("alerts") { alertsData() }
    val state by alerts.state.collectAsStateWithLifecycle()
    // También al volver: la tarea periódica pudo guardar alertas.
    LifecycleResumeEffect(main.version) {
        alerts.reload()
        onPauseOrDispose {}
    }
    val formats = rememberFormats()

    ScreenList(
        title = stringResource(R.string.title_alerts),
        onBack = onBack,
        actions = { RefreshAction(onRefresh, enabled = !main.collecting) },
    ) {
        item(key = "note") { Note(stringResource(R.string.alerts_note)) }
        // Sin permisos no se revisan los accesos: "no hay alertas" no lo diría todo.
        if (!main.grants.complete) {
            item(key = "permissions") { MissingPermissionsCard(onPermissions) }
        }
        loadItems(state, "alerts", alerts::reload) { data ->
            data.lastCollectionMillis?.let { last ->
                item(key = "read-until") { Note(stringResource(R.string.read_until, formats.dateTime(last))) }
            }
            if (data.alerts.isEmpty()) {
                item(key = "empty") {
                    MessageState(
                        R.drawable.ic_bell,
                        stringResource(
                            if (data.lastCollectionMillis == null) R.string.never_collected_title else R.string.no_alerts,
                        ),
                        stringResource(R.string.no_alerts_text),
                    )
                }
            }
            // Con prefijo: una clave guardada no puede coincidir con las de las otras filas.
            items(data.alerts, key = { "alert:${it.key}" }) { alert ->
                AlertRow(alert, alert.packageName?.let { name -> { onApp(name) } })
            }
        }
    }
}

@Composable
fun AlertRow(alert: Alert, onClick: (() -> Unit)? = null) {
    val formats = rememberFormats()
    val packageName = alert.packageName
    var modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier.semantics(true) {}

    Row(modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppIcon(packageName.orEmpty())
        Column(Modifier.weight(1f)) {
            val label = if (packageName != null) rememberAppLabel(packageName) else alert.detail.orEmpty()
            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // El nombre lo elige la propia app: el paquete dice de verdad cuál es.
            if (packageName != null && label != packageName) Note(packageName)
            Text(alertText(alert), style = MaterialTheme.typography.bodyMedium)
            val time = formats.dateTime(alert.timeMillis)
            Note(
                // Solo en los accesos es la hora en que pasó; en lo demás, cuando Vigía lo vio.
                if (alert.kind == AlertKind.BACKGROUND_ACCESS) time else stringResource(R.string.alert_detected, time),
            )
        }
    }
}

@Composable
private fun alertText(alert: Alert): String {
    // En los accesos y en los permisos, `detail` son nombres de recursos separados por comas.
    val names = alert.detail.orEmpty().split(',')
    val resources = SensitiveResource.entries.filter { it.name in names }
        .map { stringResource(it.labelRes) }
        .joinToString(", ")
    return when (alert.kind) {
        AlertKind.BACKGROUND_ACCESS -> stringResource(R.string.alert_row_background, resources)
        AlertKind.NEW_APP_SENSITIVE -> stringResource(R.string.alert_row_new_app, resources)
        AlertKind.NEW_ACCESSIBILITY -> stringResource(R.string.alert_row_accessibility)
        AlertKind.NEW_DEVICE_ADMIN -> stringResource(R.string.alert_row_device_admin)
        AlertKind.PERMISSION_GAINED -> stringResource(R.string.alert_row_permission_gained, resources)
    }
}
