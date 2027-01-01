package com.vigiamovil.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.logic.FULL_HISTORY
import com.vigiamovil.core.logic.groupByDay
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.data.Timeline
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.Choices
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.MessageState
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionTitle
import com.vigiamovil.ui.common.SwitchRow
import com.vigiamovil.ui.common.iconRes
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.startOfToday
import com.vigiamovil.ui.common.textRes
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Desde cuándo se miran los accesos. */
enum class Period(@StringRes val label: Int) {
    TODAY(R.string.today),
    DAY(R.string.period_24h),
    WEEK(R.string.period_7d),
    MONTH(R.string.period_30d),
    ;

    fun sinceMillis(): Long = when (this) {
        TODAY -> startOfToday()
        DAY -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        WEEK -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        MONTH -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
    }
}

data class TimelineFilter(
    /** `null` es "todos". */
    val resource: SensitiveResource? = null,
    val period: Period = Period.WEEK,
    val showSystem: Boolean = false,
)

data class TimelineContent(
    val rows: List<TimelineRow>,
    val labels: Map<String, String>,
    /** Accesos de apps del sistema que el filtro deja fuera. */
    val hiddenSystem: Int,
    val lastCollectionMillis: Long?,
    /** Comienzo del periodo pedido. */
    val sinceMillis: Long,
)

class SensitiveViewModel(private val repository: VigiaRepository) : ViewModel() {
    private val mutableFilter = MutableStateFlow(TimelineFilter())
    val filter = mutableFilter.asStateFlow()
    private val mutableContent = MutableStateFlow<Load<TimelineContent>>(Load.Loading)
    val content = mutableContent.asStateFlow()
    private var job: Job? = null

    fun setFilter(filter: TimelineFilter) {
        if (filter == mutableFilter.value) return
        mutableFilter.value = filter
        mutableContent.value = Load.Loading
        reload()
    }

    fun reload() {
        job?.cancel()
        job = viewModelScope.launch { mutableContent.value = load { read(mutableFilter.value) } }
    }

    private suspend fun read(filter: TimelineFilter): TimelineContent {
        val since = filter.period.sinceMillis()
        val timeline = repository.timeline(since, filter.resource, null)
        // Pueden ser miles de accesos: se agrupan fuera del hilo principal.
        return withContext(Dispatchers.Default) {
            val visible = if (filter.showSystem) {
                timeline.events
            } else {
                timeline.events.filterNot { it.packageName in timeline.systemPackages }
            }
            val zone = ZoneId.systemDefault()
            TimelineContent(
                rows = timelineRows(visible, timeline.gaps, zone),
                labels = timeline.labels,
                hiddenSystem = hidden(timeline, filter.showSystem, zone),
                lastCollectionMillis = timeline.lastCollectionMillis,
                sinceMillis = since,
            )
        }
    }
}

/** Los accesos de apps del sistema que el filtro deja fuera, contados como en las filas y sin rechazos. */
private fun hidden(timeline: Timeline, showSystem: Boolean, zone: ZoneId): Int {
    if (showSystem) return 0
    val system = timeline.events.filter { it.packageName in timeline.systemPackages }
    return groupByDay(system, zone).sumOf { it.count - it.rejectedCount }
}

@Composable
fun SensitiveScreen(
    viewModel: SensitiveViewModel,
    main: MainState,
    onRefresh: () -> Unit,
    onApp: (String) -> Unit,
    onPermissions: () -> Unit,
) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val content by viewModel.content.collectAsStateWithLifecycle()
    val formats = rememberFormats()
    // También al volver: la tarea periódica pudo guardar algo y "Hoy" cambia a medianoche.
    LifecycleResumeEffect(main.version) {
        viewModel.reload()
        onPauseOrDispose {}
    }

    ScreenList(
        title = stringResource(R.string.title_sensitive),
        actions = { RefreshAction(onRefresh, enabled = !main.collecting) },
    ) {
        item(key = "period") {
            Choices(Period.entries, filter.period, { stringResource(it.label) }) {
                viewModel.setFilter(filter.copy(period = it))
            }
        }
        item(key = "resources") {
            ResourceChips(filter.resource) { viewModel.setFilter(filter.copy(resource = it)) }
        }
        item(key = "system") {
            SwitchRow(
                stringResource(R.string.show_system),
                stringResource(R.string.show_system_detail),
                filter.showSystem,
            ) { viewModel.setFilter(filter.copy(showSystem = it)) }
        }
        if (!main.grants.complete) {
            item(key = "permissions") { MissingPermissionsCard(onPermissions) }
        }
        if (filter.resource !in FULL_HISTORY) {
            item(key = "last-only") { Note(stringResource(R.string.only_last_access)) }
        }
        if (filter.period == Period.MONTH) {
            item(key = "month") { Note(stringResource(R.string.before_first_read)) }
        }
        val issue = main.lastResult?.issue
        if (issue != null && !main.collecting) {
            item(key = "issue") { Note(stringResource(R.string.read_issue, stringResource(issue.textRes))) }
        }

        loadItems(content, "timeline", viewModel::reload) { data ->
            val last = data.lastCollectionMillis
            val empty = data.rows.none { it is TimelineRow.Access }
            // Sin lecturas propias todavía puede haber accesos traídos de una copia.
            if (last == null && empty) {
                item(key = "never") {
                    MessageState(
                        R.drawable.ic_eye,
                        stringResource(R.string.never_collected_title),
                        stringResource(R.string.never_collected_text),
                        action = if (main.collecting) null else stringResource(R.string.read_now),
                        onAction = onRefresh,
                    )
                }
            } else {
                item(key = "read-until") {
                    Note(
                        if (last == null) {
                            stringResource(R.string.only_restored)
                        } else {
                            stringResource(R.string.read_until, formats.dateTime(last))
                        },
                    )
                }
                if (last != null && empty) {
                    item(key = "empty") {
                        // Si la última lectura es anterior al periodo, no se sabe qué pasó en él.
                        if (last < data.sinceMillis) {
                            MessageState(
                                R.drawable.ic_eye,
                                stringResource(R.string.period_not_read_title),
                                stringResource(R.string.period_not_read_text),
                                action = if (main.collecting) null else stringResource(R.string.read_now),
                                onAction = onRefresh,
                            )
                        } else {
                            MessageState(
                                R.drawable.ic_eye,
                                stringResource(R.string.timeline_empty_title),
                                stringResource(R.string.timeline_empty_text),
                            )
                        }
                    }
                }
                items(data.rows, key = { it.key }, contentType = { it::class }) { row ->
                    when (row) {
                        is TimelineRow.Day -> SectionTitle(formats.day(row.epochDay))
                        is TimelineRow.Access -> {
                            val name = row.group.packageName
                            AccessRow(row.group, data.labels[name] ?: name, row.lastKnownOnly, row.serviceCount) {
                                onApp(name)
                            }
                        }
                        is TimelineRow.Gap -> GapRow(row.range)
                    }
                }
            }
            if (data.hiddenSystem > 0) {
                item(key = "hidden") {
                    Note(pluralStringResource(R.plurals.hidden_system_records, data.hiddenSystem, data.hiddenSystem))
                }
            }
        }
    }
}

@Composable
private fun ResourceChips(selected: SensitiveResource?, onSelect: (SensitiveResource?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "all") {
            FilterChip(selected == null, { onSelect(null) }, { Text(stringResource(R.string.all)) })
        }
        items(SensitiveResource.entries, key = { it.name }) { resource ->
            FilterChip(
                selected = selected == resource,
                onClick = { onSelect(resource) },
                label = { Text(stringResource(resource.labelRes)) },
                leadingIcon = {
                    Icon(painterResource(resource.iconRes), null, Modifier.size(FilterChipDefaults.IconSize))
                },
            )
        }
    }
}
