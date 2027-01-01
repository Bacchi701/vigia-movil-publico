package com.vigiamovil.ui.screens

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.model.AppDay
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.AppDetail
import com.vigiamovil.data.AppHistory
import com.vigiamovil.data.ProcessExit
import com.vigiamovil.data.ShizukuState
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.ReadingRow
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.SectionTitle
import com.vigiamovil.ui.common.ShowAll
import com.vigiamovil.ui.common.Tag
import com.vigiamovil.ui.common.askToUninstall
import com.vigiamovil.ui.common.controlViewModel
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.openSettings
import com.vigiamovil.ui.common.rememberAppLabel
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.textRes
import com.vigiamovil.ui.common.unavailableText
import com.vigiamovil.ui.common.usageText
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val HISTORY_DAYS = 7

data class DetailContent(
    val packageName: String,
    /** `null` si la app ya no está instalada: solo queda su historial. */
    val detail: AppDetail?,
    /** Sus accesos por día, con los periodos sin historial completo. */
    val rows: List<TimelineRow>,
    val lastCollectionMillis: Long?,
    val history: AppHistory,
)

class AppDetailViewModel(private val repository: VigiaRepository) : ViewModel() {
    private val mutable = MutableStateFlow<Load<DetailContent>>(Load.Loading)
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var requested: String? = null

    fun load(packageName: String) {
        // Otra app: no dejar en pantalla los datos de la anterior.
        if (packageName != requested) mutable.value = Load.Loading
        requested = packageName
        job?.cancel()
        job = viewModelScope.launch { mutable.value = load { read(packageName) } }
    }

    private suspend fun read(packageName: String): DetailContent {
        val detail = repository.appDetail(packageName)
        // La línea de tiempo trae sus accesos, esté o no instalada, y los huecos del historial.
        val timeline = repository.timeline(0, null, packageName)
        val rows = withContext(Dispatchers.Default) {
            timelineRows(timeline.events, timeline.gaps, ZoneId.systemDefault())
        }
        val history = repository.appHistory(packageName)
        return DetailContent(packageName, detail, rows, timeline.lastCollectionMillis, history)
    }
}

@Composable
fun AppDetailScreen(
    viewModel: AppDetailViewModel,
    packageName: String,
    main: MainState,
    onBack: () -> Unit,
    onPermissions: () -> Unit,
    onShizuku: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val label = rememberAppLabel(packageName)
    val formats = rememberFormats()
    var allHistory by rememberSaveable(packageName) { mutableStateOf(false) }
    // También al volver de Ajustes, donde quizá se acaba de quitar un permiso.
    LifecycleResumeEffect(packageName, main.version, main.grants) {
        viewModel.load(packageName)
        onPauseOrDispose {}
    }
    // Puede quedar un instante el estado de la app anterior.
    val current: Load<DetailContent> =
        state.takeUnless { it is Load.Ready && it.value.packageName != packageName } ?: Load.Loading

    val control = controlViewModel("control:$packageName") { AppControlViewModel(it, packageName) }
    val shizuku by control.shizuku.collectAsStateWithLifecycle()
    // Si Vigía puede cerrarla sola, el atajo a Ajustes pasa a segundo término.
    val canStop = shizuku == ShizukuState.READY && control.block == null

    ScreenList(title = label, onBack = onBack, actions = { RefreshAction({ viewModel.load(packageName) }) }) {
        item(key = "header") { Header(packageName, label, (current as? Load.Ready)?.value?.detail, canStop) }
        if (current == Load.Loading) item(key = "reading") { Note(stringResource(R.string.detail_reading)) }

        loadItems(current, "detail", { viewModel.load(packageName) }) { content ->
            val detail = content.detail
            if (detail == null) {
                item(key = "gone") { Text(stringResource(R.string.app_gone)) }
            } else {
                item(key = "permissions") { GrantedResources(detail) }
                item(key = "control") {
                    AppControlCard(control, label, onShizuku) { viewModel.load(packageName) }
                }
                item(key = "usage") { Consumption(detail, onPermissions) }
            }
            // También de una app desinstalada: lo anotado sigue ahí.
            item(key = "history") {
                HistoryCard(content.history, detail?.summary?.uid, allHistory) { allHistory = !allHistory }
            }
            if (detail != null) item(key = "exits") { Exits(detail.exits) }

            item(key = "accesses-title") {
                SectionTitle(stringResource(R.string.detail_accesses))
                Note(stringResource(R.string.only_last_access))
            }
            if (content.rows.none { it is TimelineRow.Access }) {
                item(key = "accesses-empty") {
                    Text(
                        stringResource(
                            if (content.lastCollectionMillis == null) {
                                R.string.never_collected_title
                            } else {
                                R.string.detail_no_accesses
                            },
                        ),
                    )
                }
            }
            items(content.rows, key = { it.key }, contentType = { it::class }) { row ->
                when (row) {
                    is TimelineRow.Day -> Note(formats.day(row.epochDay))
                    is TimelineRow.Access ->
                        AccessRow(row.group, appLabel = null, row.lastKnownOnly, row.serviceCount)
                    is TimelineRow.Gap -> GapRow(row.range)
                }
            }
        }
    }
}

@Composable
private fun Header(packageName: String, label: String, detail: AppDetail?, canStop: Boolean) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(packageName, size = 64.dp)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.headlineSmall)
                Note(packageName)
            }
        }
        if (detail != null) {
            if (detail.summary.isSystem) Tag(stringResource(R.string.system_app))
            val installer = detail.summary.installerPackage
            Text(
                if (installer == null) {
                    stringResource(R.string.installer_unknown)
                } else {
                    stringResource(R.string.installed_from, rememberAppLabel(installer))
                },
            )
            val openInfo = { openSettings(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageName) }
            if (canStop) {
                OutlinedButton(onClick = openInfo, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.open_app_info))
                }
            } else {
                // Sin Shizuku Vigía no puede detenerla: la lleva a la pantalla de Android que sí puede.
                Button(onClick = openInfo, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.force_stop))
                }
                Note(stringResource(R.string.force_stop_note))
            }
            if (canUninstall(packageName, detail.summary.isSystem, context.packageName)) {
                OutlinedButton(
                    onClick = { askToUninstall(context, packageName) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.uninstall)) }
            }
        }
    }
}

@Composable
private fun GrantedResources(detail: AppDetail) {
    SectionCard(stringResource(R.string.detail_permissions), R.drawable.ic_shield) {
        val resources = detail.summary.grantedResources.sorted()
        if (resources.isEmpty()) {
            Text(stringResource(R.string.no_sensitive_permissions))
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                resources.forEach { Tag(stringResource(it.labelRes)) }
            }
        }
    }
}

@Composable
private fun Consumption(detail: AppDetail, onPermissions: () -> Unit) {
    val formats = rememberFormats()
    val sharing = rememberSharing(detail.summary.uid)
    val missing = listOf(
        detail.foregroundMillis7d,
        detail.dataUsage30d,
        detail.storage,
        detail.pssBytes,
        detail.cpuMillisSinceCharge,
        detail.batteryMah,
        detail.exits,
    ).any { it is Reading.Unavailable && it.reason == UnavailableReason.MISSING_PERMISSION }

    SectionCard(stringResource(R.string.detail_consumption), R.drawable.ic_activity) {
        SharedNote(sharing)
        ReadingRow(stringResource(R.string.detail_foreground), detail.foregroundMillis7d) { formats.duration(it) }
        ReadingRow(stringResource(R.string.detail_data), detail.dataUsage30d) { usageText(it) }
        ReadingRow(stringResource(R.string.detail_storage), detail.storage) {
            stringResource(
                R.string.storage_split,
                formats.bytes(it.appBytes),
                formats.bytes(it.dataBytes),
                formats.bytes(it.cacheBytes),
            )
        }
        // Si el informe se leyó pero Android no anotó nada de esta app, el motivo también es "fallo".
        val noRecord = stringResource(R.string.detail_no_record)
        ReadingRow(stringResource(R.string.detail_memory), detail.pssBytes, noRecord) { formats.bytes(it) }
        ReadingRow(stringResource(R.string.detail_cpu), detail.cpuMillisSinceCharge) { formats.duration(it) }
        ReadingRow(stringResource(R.string.detail_battery), detail.batteryMah, noRecord) { formats.milliampHours(it) }
        if (missing) TextButton(onClick = onPermissions) { Text(stringResource(R.string.see_permissions)) }
    }
}

/** Cuántas apps tienen la misma identidad que [uid]: sus datos de consumo van juntos. */
@Composable
private fun rememberSharing(uid: Int): Int {
    val context = LocalContext.current
    return remember(uid) { context.packageManager.getPackagesForUid(uid)?.size ?: 1 }
}

@Composable
private fun SharedNote(sharing: Int) {
    if (sharing > 1) Note(pluralStringResource(R.plurals.shared_uid, sharing - 1, sharing - 1))
}

/** Día por día: memoria y batería que anotó Vigía y los datos de red que anotó Android. */
@Composable
private fun HistoryCard(history: AppHistory, uid: Int?, expanded: Boolean, onToggle: () -> Unit) {
    SectionCard(stringResource(R.string.detail_history), R.drawable.ic_calendar) {
        if (uid != null) SharedNote(rememberSharing(uid))
        if (!history.installed) Note(stringResource(R.string.history_app_gone_data))
        history.usageIssue?.let { Text(stringResource(R.string.history_app_data_issue, stringResource(it.textRes))) }
        val showUsage = history.installed && history.usageIssue == null
        if (history.days.isEmpty()) Text(stringResource(R.string.history_app_empty))
        (if (expanded) history.days else history.days.take(HISTORY_DAYS)).forEach { AppHistoryDay(it, showUsage) }
        if (history.days.size > HISTORY_DAYS) ShowAll(history.days.size, expanded, onToggle)
        Note(stringResource(R.string.history_app_note))
    }
}

@Composable
private fun AppHistoryDay(day: AppDay, showUsage: Boolean) {
    val formats = rememberFormats()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(formats.day(day.epochDay), style = MaterialTheme.typography.titleSmall)
        val sample = day.sample
        if (sample == null) {
            Text(stringResource(R.string.history_app_no_sample))
        } else {
            val memory = sample.memoryBytes
            Text(
                if (memory == null) {
                    stringResource(R.string.history_app_memory_none)
                } else {
                    stringResource(R.string.history_app_memory, formats.bytes(memory))
                },
            )
            val battery = sample.batteryMah
            Text(
                if (battery == null) {
                    stringResource(R.string.history_app_battery_none)
                } else {
                    stringResource(R.string.history_app_battery, formats.milliampHours(battery))
                },
            )
            Note(stringResource(R.string.history_app_sampled, formats.time(sample.timeMillis)))
        }
        if (showUsage) {
            val used = day.usage
            Text(
                if (used == null) {
                    stringResource(R.string.history_app_data_none)
                } else {
                    stringResource(R.string.history_app_data, usageText(used))
                },
            )
        }
    }
}

@Composable
private fun Exits(exits: Reading<List<ProcessExit>>) {
    val formats = rememberFormats()
    SectionCard(stringResource(R.string.detail_exits), R.drawable.ic_close) {
        when (exits) {
            is Reading.Unavailable -> Text(unavailableText(exits))
            is Reading.Available ->
                if (exits.value.isEmpty()) {
                    Text(stringResource(R.string.no_exits))
                } else {
                    exits.value.take(5).forEach { exit ->
                        Column {
                            Note(formats.dateTime(exit.timeMillis))
                            Text(exit.reason)
                            // Android da este texto en inglés: se presenta como lo que es.
                            exit.description?.let { Note(stringResource(R.string.exit_detail, it)) }
                        }
                    }
                }
        }
    }
}
