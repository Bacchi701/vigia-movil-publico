package com.vigiamovil.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.SectionTitle
import com.vigiamovil.ui.common.Tag
import com.vigiamovil.ui.common.iconRes
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.startOfToday
import com.vigiamovil.ui.common.textRes

data class TodayData(
    val lastCollectionMillis: Long?,
    /** `null` si hoy todavía no se ha leído nada: no es lo mismo que "ningún acceso". */
    val resources: List<ResourceToday>?,
    val labels: Map<String, String>,
)

private suspend fun VigiaRepository.today(): TodayData {
    val start = startOfToday()
    val timeline = timeline(start, null, null)
    val readToday = (timeline.lastCollectionMillis ?: 0) >= start
    return TodayData(
        timeline.lastCollectionMillis,
        if (readToday) todayByResource(timeline.events, timeline.systemPackages) else null,
        timeline.labels,
    )
}

fun notificationsEnabled(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

@Composable
fun SummaryScreen(
    main: MainState,
    onRefresh: () -> Unit,
    onResource: (ResourceToday) -> Unit,
    onApp: (String) -> Unit,
    onAlerts: () -> Unit,
    onProtection: () -> Unit,
    onPermissions: () -> Unit,
    onBackup: () -> Unit,
) {
    val context = LocalContext.current
    val today = loader("today") { today() }
    val alerts = loader("summary-alerts") { alertsData() }
    val protection = loader("summary-protection") { protection() }
    val todayState by today.state.collectAsStateWithLifecycle()
    val alertsState by alerts.state.collectAsStateWithLifecycle()
    val protectionState by protection.state.collectAsStateWithLifecycle()
    var notifications by remember { mutableStateOf(notificationsEnabled(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { notifications = notificationsEnabled(context) }
    // También al volver: puede ser otro día o haber cambiado algo en Ajustes.
    LifecycleResumeEffect(main.version) {
        today.reload()
        alerts.reload()
        protection.reload()
        onPauseOrDispose {}
    }

    ScreenList(title = stringResource(R.string.app_name)) {
        if (!main.grants.complete) {
            item(key = "permissions-missing") { MissingPermissionsCard(onPermissions) }
        }
        item(key = "now") { NowCard(onApp) }
        item(key = "last") {
            LoadContent(todayState, today::reload) { LastRead(it.lastCollectionMillis, main, onRefresh) }
        }
        item(key = "today-title") {
            SectionTitle(stringResource(R.string.today))
            Note(stringResource(R.string.today_note))
        }
        item(key = "today") {
            LoadContent(todayState, today::reload) { data ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (data.resources == null) {
                        SectionCard(stringResource(R.string.today_unknown_title), R.drawable.ic_eye) {
                            Text(stringResource(R.string.today_unknown_text))
                        }
                    } else {
                        data.resources.forEach { TodayCard(it, data.labels) { onResource(it) } }
                    }
                }
            }
        }
        item(key = "alerts") {
            SectionCard(stringResource(R.string.title_alerts), R.drawable.ic_bell, onClick = onAlerts) {
                LoadContent(alertsState, alerts::reload) { data ->
                    if (data.alerts.isEmpty()) {
                        Text(
                            stringResource(
                                if (data.lastCollectionMillis == null) {
                                    R.string.never_collected_title
                                } else {
                                    R.string.no_alerts
                                },
                            ),
                        )
                    } else {
                        data.alerts.take(3).forEach { alert ->
                            AlertRow(alert, alert.packageName?.let { name -> { onApp(name) } })
                        }
                        if (data.alerts.size > 3) {
                            Note(pluralStringResource(R.plurals.more_alerts, data.alerts.size - 3, data.alerts.size - 3))
                        }
                    }
                    data.lastCollectionMillis?.let {
                        Note(stringResource(R.string.read_until, rememberFormats().dateTime(it)))
                    }
                    if (!notifications) Note(stringResource(R.string.notifications_off))
                }
            }
        }
        item(key = "protection") {
            SectionCard(stringResource(R.string.title_protection), R.drawable.ic_shield, onClick = onProtection) {
                LoadContent(protectionState, protection::reload) { report ->
                    val formats = rememberFormats()
                    Text(stringResource(R.string.summary_patch, patchDate(report.securityPatch, formats)))
                    Text(stringResource(if (report.screenLock) R.string.lock_on else R.string.lock_off))
                    Text(stringResource(if (report.usbDebugging) R.string.usb_on else R.string.usb_off))
                    val services = report.accessibilityServices.size
                    Text(pluralStringResource(R.plurals.accessibility_count, services, services))
                }
            }
        }
        item(key = "permissions") {
            SectionCard(stringResource(R.string.title_permissions), R.drawable.ic_key, onClick = onPermissions) {
                Text(stringResource(if (main.grants.complete) R.string.permissions_ok else R.string.permissions_pending))
            }
        }
        item(key = "backup") {
            SectionCard(stringResource(R.string.title_backup), R.drawable.ic_files, onClick = onBackup) {
                Text(stringResource(R.string.backup_card))
            }
        }
    }
}

/** Cuándo se leyó, qué salió mal y el botón "Actualizar". */
@Composable
private fun LastRead(lastCollectionMillis: Long?, main: MainState, onRefresh: () -> Unit) {
    val formats = rememberFormats()
    val result = main.lastResult
    SectionCard(stringResource(R.string.last_read_title), R.drawable.ic_refresh) {
        Text(
            if (lastCollectionMillis == null) {
                stringResource(R.string.never_collected_title)
            } else {
                formats.dateTime(lastCollectionMillis).replaceFirstChar { it.uppercase() }
            },
            style = MaterialTheme.typography.headlineSmall,
        )
        if (result != null && !main.collecting) {
            if (result.issue != null) {
                Text(
                    stringResource(R.string.read_issue, stringResource(result.issue.textRes)),
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (result.newEvents > 0) {
                Note(pluralStringResource(R.plurals.new_records, result.newEvents, result.newEvents))
            }
        }
        Button(onClick = onRefresh, enabled = !main.collecting) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (main.collecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(stringResource(if (main.collecting) R.string.reading else R.string.update))
            }
        }
    }
}

@Composable
private fun TodayCard(today: ResourceToday, labels: Map<String, String>, onClick: () -> Unit) {
    SectionCard(stringResource(today.resource.labelRes), today.resource.iconRes, onClick = onClick) {
        if (today.accesses == 0) {
            Text(stringResource(R.string.today_none))
        } else {
            Text(
                pluralStringResource(R.plurals.records, today.accesses, today.accesses),
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                today.packages.joinToString(", ") { labels[it] ?: it },
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (today.backgroundAccesses > 0) {
            Tag(stringResource(R.string.background_some, today.backgroundAccesses), warning = true)
        }
        if (today.serviceAccesses > 0) {
            Tag(stringResource(R.string.with_service_some, today.serviceAccesses))
        }
        if (today.systemAccesses > 0) {
            // Las apps del sistema no generan alertas: que al menos se vea si fue en segundo plano.
            val system = pluralStringResource(R.plurals.system_records, today.systemAccesses, today.systemAccesses)
            val background = today.systemBackgroundAccesses
            Note(
                if (background == 0) {
                    system
                } else {
                    stringResource(R.string.joined, system, stringResource(R.string.background_some, background))
                },
            )
        }
    }
}
