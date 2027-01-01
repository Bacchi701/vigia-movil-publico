package com.vigiamovil.ui.screens

import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.RamSample
import com.vigiamovil.data.RunningApp
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.KeepPosition
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.MessageState
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.WhileResumed
import com.vigiamovil.ui.common.heldWhileScrolling
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.live
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.openSettings
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.unavailableText

private const val RUNNING_MILLIS = 5_000L

/** Al volver, una lista de hace menos de esto se sigue viendo mientras se relee, sin perder el sitio. */
private const val RUNNING_KEEP_MILLIS = 60_000L

/** Lo que hay en marcha y la memoria del teléfono en ese momento. */
internal data class RunningData(val apps: Reading<List<RunningApp>>, val memory: RamSample?)

private suspend fun VigiaRepository.running(): RunningData {
    val apps = runningApps()
    // La RAM libre solo acompaña a la lista: si no se puede leer, no se dice.
    val memory = if (apps is Reading.Available) (load { ramSample() } as? Load.Ready)?.value else null
    return RunningData(apps, memory)
}

@Composable
internal fun RunningApps(controls: AppsControls, onApp: (String) -> Unit, onPermissions: () -> Unit) {
    val running = live("live:running", RUNNING_KEEP_MILLIS) { running() }
    // Solo con la pantalla visible.
    WhileResumed(running) { running.poll(RUNNING_MILLIS) }
    val latest by running.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val state = heldWhileScrolling(listState, latest)
    KeepPosition(listState, state as? Load.Ready)

    AppsFrame(controls, onRefresh = { running.refresh() }, listState = listState) {
        loadItems(state, "running", { running.refresh() }) { data ->
            when (val apps = data.apps) {
                is Reading.Unavailable -> item(key = "unavailable") {
                    if (apps.reason == UnavailableReason.MISSING_PERMISSION) {
                        MissingPermissionsCard(onPermissions)
                    } else {
                        MessageState(
                            R.drawable.ic_warning,
                            unavailableText(apps),
                            action = stringResource(R.string.retry),
                            onAction = { running.refresh() },
                        )
                    }
                }

                is Reading.Available -> {
                    val list = runningList(apps.value, controls.query, controls.showSystem)
                    item(key = "total") { Totals(list, data.memory) }
                    if (list.apps.isEmpty()) {
                        item(key = "empty") {
                            MessageState(
                                R.drawable.ic_search,
                                stringResource(R.string.apps_empty_title),
                                stringResource(R.string.apps_empty_text),
                            )
                        }
                    }
                    // Una fila por identidad (UID), que no cambia de una lectura a otra.
                    items(list.apps, key = { "run:${it.uid}" }) { RunningRow(it, onApp) }
                    if (list.hiddenSystem > 0) {
                        item(key = "hidden") {
                            Note(pluralStringResource(R.plurals.hidden_system_apps, list.hiddenSystem, list.hiddenSystem))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Totals(list: RunningList, memory: RamSample?) {
    val formats = rememberFormats()
    Column {
        Text(
            stringResource(
                R.string.running_total,
                pluralStringResource(R.plurals.app_count, list.totalApps, list.totalApps),
                pluralStringResource(R.plurals.process_count, list.totalProcesses, list.totalProcesses),
            ),
            style = MaterialTheme.typography.titleMedium,
        )
        if (memory != null) {
            Text(
                stringResource(
                    R.string.ram_free,
                    formats.bytes(memory.availableBytes),
                    formats.bytes(memory.totalBytes),
                ),
            )
        }
        Note(stringResource(R.string.running_note))
    }
}

@Composable
private fun RunningRow(app: RunningApp, onApp: (String) -> Unit) {
    val context = LocalContext.current
    val formats = rememberFormats()
    // Lo que no es de ninguna app instalada ("uid:…") no tiene ficha ni ajustes.
    val installed = !app.packageName.startsWith("uid:")
    var modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    modifier = if (installed) modifier.clickable { onApp(app.packageName) } else modifier.semantics(true) {}

    Row(
        modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName)
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(app.state.labelRes), style = MaterialTheme.typography.bodyMedium)
            val memory = app.pssBytes
            val age = app.pssAgeMillis
            Note(
                when {
                    memory == null -> stringResource(R.string.running_memory_none)
                    age == null || age < 1_000 ->
                        stringResource(R.string.running_memory_no_age, formats.bytes(memory))
                    else -> stringResource(R.string.running_memory, formats.bytes(memory), formats.duration(age))
                },
            )
            val processes = pluralStringResource(R.plurals.process_count, app.processes, app.processes)
            Note(
                if (app.services == 0) {
                    processes
                } else {
                    stringResource(
                        R.string.joined,
                        processes,
                        pluralStringResource(R.plurals.service_count, app.services, app.services),
                    )
                },
            )
        }
        if (installed) {
            val description = stringResource(R.string.running_settings_description, app.label)
            TextButton(
                onClick = { openSettings(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app.packageName) },
                modifier = Modifier.semantics { contentDescription = description },
            ) { Text(stringResource(R.string.running_settings)) }
        }
    }
}
