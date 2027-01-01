package com.vigiamovil.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.AppSummary
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Choices
import com.vigiamovil.ui.common.ErrorState
import com.vigiamovil.ui.common.IconAction
import com.vigiamovil.ui.common.KeepPosition
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.MessageState
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SwitchRow
import com.vigiamovil.ui.common.heldWhileScrolling
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.repositoryViewModel
import com.vigiamovil.ui.common.unavailableText
import java.util.concurrent.TimeUnit

private const val ACCESS_DAYS = 30L

/**
 * El último acceso de cada app en los últimos 30 días. [collected] es `false` si en ese periodo no se ha
 * leído nada: entonces no se sabe si hubo accesos.
 */
data class LastAccesses(val byPackage: Map<String, Long>, val lastCollectionMillis: Long?, val sinceMillis: Long) {
    val collected: Boolean get() = (lastCollectionMillis ?: 0) >= sinceMillis
}

private suspend fun VigiaRepository.lastAccesses(): LastAccesses {
    val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(ACCESS_DAYS)
    val timeline = timeline(since, null, null)
    // Vienen del más reciente al más antiguo: el primero de cada app es el último que hizo.
    val latest = timeline.events.asSequence()
        .filterNot { it.rejected }
        .distinctBy { it.packageName }
        .associate { it.packageName to it.timeMillis }
    return LastAccesses(latest, timeline.lastCollectionMillis, since)
}

/** Las dos vistas de Apps. */
enum class AppsView(@StringRes val label: Int) {
    RUNNING(R.string.view_running),
    INSTALLED(R.string.view_installed),
}

/** Lo elegido en Apps. Vive por encima de las dos vistas: cambiar de una a otra no lo pierde. */
internal class AppsControls(
    view: MutableState<AppsView>,
    query: MutableState<String>,
    showSystem: MutableState<Boolean>,
    sort: MutableState<AppSort>,
    onlyNotOpened: MutableState<Boolean>,
) {
    var view by view
    var query by query
    var showSystem by showSystem
    var sort by sort
    var onlyNotOpened by onlyNotOpened
}

@Composable
fun AppsScreen(main: MainState, onApp: (String) -> Unit, onPermissions: () -> Unit) {
    val view = rememberSaveable { mutableStateOf(AppsView.RUNNING) }
    val query = rememberSaveable { mutableStateOf("") }
    val showSystem = rememberSaveable { mutableStateOf(false) }
    val sort = rememberSaveable { mutableStateOf(AppSort.NAME) }
    val onlyNotOpened = rememberSaveable { mutableStateOf(false) }
    val controls = remember(view, query, showSystem, sort, onlyNotOpened) {
        AppsControls(view, query, showSystem, sort, onlyNotOpened)
    }
    when (controls.view) {
        AppsView.RUNNING -> RunningApps(controls, onApp, onPermissions)
        AppsView.INSTALLED -> InstalledApps(main, controls, onApp, onPermissions)
    }
}

/** La barra, la búsqueda y los controles comunes; debajo, lo que ponga cada vista. */
@Composable
internal fun AppsFrame(
    controls: AppsControls,
    onRefresh: () -> Unit,
    listState: LazyListState,
    content: LazyListScope.() -> Unit,
) {
    ScreenList(
        title = stringResource(R.string.title_apps),
        modifier = Modifier.imePadding(),
        actions = { RefreshAction(onRefresh) },
        pinned = {
            OutlinedTextField(
                value = controls.query,
                onValueChange = { controls.query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
                label = { Text(stringResource(R.string.search_apps)) },
                singleLine = true,
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = if (controls.query.isEmpty()) {
                    null
                } else {
                    { IconAction(R.drawable.ic_close, R.string.clear_search, { controls.query = "" }) }
                },
            )
        },
        listState = listState,
    ) {
        item(key = "view") {
            Choices(AppsView.entries, controls.view, { stringResource(it.label) }) { controls.view = it }
        }
        item(key = "system") {
            SwitchRow(
                stringResource(R.string.show_system),
                stringResource(R.string.show_system_detail),
                controls.showSystem,
            ) { controls.showSystem = it }
        }
        content()
    }
}

@Composable
private fun InstalledApps(
    main: MainState,
    controls: AppsControls,
    onApp: (String) -> Unit,
    onPermissions: () -> Unit,
) {
    val apps = loader("apps") { apps() }
    val accesses = loader("last-accesses") { lastAccesses() }
    val lastUsed = loader("last-used") { lastUsed() }
    val metrics = repositoryViewModel { AppMetricViewModel(it) }
    val state by apps.state.collectAsStateWithLifecycle()
    val accessState by accesses.state.collectAsStateWithLifecycle()
    val lastUsedState by lastUsed.state.collectAsStateWithLifecycle()
    val measures by metrics.values.collectAsStateWithLifecycle()
    val sort = controls.sort
    val onlyNotOpened = controls.onlyNotOpened
    val metric = sort.metric

    // Al entrar y al volver de Ajustes o de desinstalar.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { apps.reload() }
    // El historial, la medida y el último uso solo se piden si se eligen.
    LifecycleResumeEffect(sort, main.version) {
        if (sort == AppSort.LAST_ACCESS) accesses.reload()
        onPauseOrDispose {}
    }
    LifecycleResumeEffect(metric, main.grants) {
        if (metric != null) metrics.open(metric)
        onPauseOrDispose {}
    }
    LifecycleResumeEffect(onlyNotOpened, main.grants) {
        if (onlyNotOpened) lastUsed.reload()
        onPauseOrDispose {}
    }

    val latest = (accessState as? Load.Ready)?.value?.takeIf { sort == AppSort.LAST_ACCESS }
    val measure = metric?.let { measures[it] ?: Load.Loading }
    val measured = ((measure as? Load.Ready)?.value as? Reading.Available)?.value
    val opened = ((lastUsedState as? Load.Ready)?.value as? Reading.Available)?.value?.takeIf { onlyNotOpened }
    // Los valores por los que se ordena llegan después que la lista: que no la muevan bajo el dedo ni la salten.
    val listState = rememberLazyListState()
    val values = heldWhileScrolling(listState, if (metric != null) measured else latest?.byPackage, key = sort)
    KeepPosition(listState, values)

    AppsFrame(
        controls,
        onRefresh = {
            apps.reload()
            if (metric != null) metrics.refresh(metric)
            if (onlyNotOpened) lastUsed.reload()
        },
        listState = listState,
    ) {
        item(key = "sort") {
            Note(stringResource(R.string.sort_by))
            Choices(AppSort.entries, sort, { stringResource(it.labelRes) }) { controls.sort = it }
        }
        item(key = "not-opened") {
            SwitchRow(
                stringResource(R.string.not_opened),
                stringResource(R.string.not_opened_detail),
                onlyNotOpened,
            ) { controls.onlyNotOpened = it }
        }
        if (sort == AppSort.LAST_ACCESS) {
            when (val result = accessState) {
                Load.Loading -> item(key = "accesses-loading") { Note(stringResource(R.string.reading)) }
                Load.Failed -> item(key = "accesses-failed") { Note(stringResource(R.string.error_title)) }
                is Load.Ready -> item(key = "accesses-until") {
                    val last = result.value.lastCollectionMillis
                    if (last == null) {
                        Note(stringResource(R.string.never_collected_title))
                    } else {
                        Note(stringResource(R.string.read_until, rememberFormats().dateTime(last)))
                        if (!result.value.collected) Note(stringResource(R.string.period_not_read_title))
                    }
                }
            }
        }
        if (metric != null && measure != null) {
            item(key = "measure") { MeasureState(metric, measure, { metrics.refresh(metric) }, onPermissions) }
        }
        // Sin saber cuándo se abrió cada una no se enseña ninguna lista: parecerían todas sin abrir.
        if (onlyNotOpened && opened == null) {
            item(key = "not-opened-state") {
                LoadContent(lastUsedState, lastUsed::reload) { reading ->
                    if (reading is Reading.Unavailable) Unavailable(reading, lastUsed::reload, onPermissions)
                }
            }
        } else {
            loadItems(state, "apps", apps::reload) { all ->
                val candidates = if (opened == null) all else notOpened(all, opened, System.currentTimeMillis())
                val list = appList(candidates, controls.query, sort, controls.showSystem, values.orEmpty())
                if (list.apps.isEmpty()) {
                    item(key = "empty") {
                        // Sin búsqueda y con el filtro, vacío quiere decir que no queda ninguna sin abrir.
                        if (opened != null && controls.query.isBlank()) {
                            MessageState(
                                R.drawable.ic_search,
                                stringResource(
                                    if (list.hiddenSystem > 0) {
                                        R.string.not_opened_empty_installed
                                    } else {
                                        R.string.not_opened_empty
                                    },
                                ),
                                stringResource(R.string.not_opened_empty_text),
                            )
                        } else {
                            MessageState(
                                R.drawable.ic_search,
                                stringResource(R.string.apps_empty_title),
                                stringResource(R.string.apps_empty_text),
                            )
                        }
                    }
                } else {
                    item(key = "count") {
                        Note(pluralStringResource(R.plurals.app_count, list.apps.size, list.apps.size))
                    }
                }
                items(list.apps, key = { it.packageName }) { app ->
                    // La cifra de la fila es la misma con la que se ordenó.
                    AppRow(app, latest, metric, values.takeIf { metric != null }, opened) { onApp(app.packageName) }
                }
                if (list.hiddenSystem > 0) {
                    item(key = "hidden") {
                        Note(pluralStringResource(R.plurals.hidden_system_apps, list.hiddenSystem, list.hiddenSystem))
                    }
                }
            }
        }
    }
}

/** Qué pasa con la medida elegida: se está midiendo, no se puede o, si está, cómo leerla. */
@Composable
private fun MeasureState(
    metric: AppMetric,
    measure: Load<Reading<Map<String, Long>>>,
    onRetry: () -> Unit,
    onPermissions: () -> Unit,
) {
    when (measure) {
        Load.Loading -> Note(stringResource(R.string.metric_reading))
        Load.Failed -> ErrorState(onRetry)
        is Load.Ready -> when (val reading = measure.value) {
            is Reading.Unavailable -> Unavailable(reading, onRetry, onPermissions)
            is Reading.Available -> Column {
                if (metric == AppMetric.MEMORY) Note(stringResource(R.string.metric_memory_note))
                if (metric == AppMetric.BATTERY) Note(stringResource(R.string.metric_battery_note))
                // Android mide estas tres por identidad, no por app.
                if (metric == AppMetric.MEMORY || metric == AppMetric.BATTERY || metric == AppMetric.DATA) {
                    Note(stringResource(R.string.metric_shared_note))
                }
            }
        }
    }
}

/** Si falta un permiso, la tarjeta que explica cómo darlo; si no, el motivo y "Reintentar". */
@Composable
private fun Unavailable(reading: Reading.Unavailable, onRetry: () -> Unit, onPermissions: () -> Unit) {
    if (reading.reason == UnavailableReason.MISSING_PERMISSION) {
        MissingPermissionsCard(onPermissions)
    } else {
        MessageState(
            R.drawable.ic_warning,
            unavailableText(reading),
            action = stringResource(R.string.retry),
            onAction = onRetry,
        )
    }
}

private val AppSort.labelRes: Int
    get() = when (this) {
        AppSort.NAME -> R.string.sort_name
        AppSort.LAST_ACCESS -> R.string.sort_last_access
        AppSort.PERMISSIONS -> R.string.sort_permissions
        AppSort.MEMORY -> R.string.sort_memory
        AppSort.BATTERY -> R.string.sort_battery
        AppSort.DATA -> R.string.sort_data
        AppSort.STORAGE -> R.string.sort_storage
        AppSort.SCREEN_TIME -> R.string.sort_screen_time
    }

/** El valor de la medida elegida; sin entrada se dice que no hay dato, nunca cero. */
@Composable
private fun measureText(metric: AppMetric, value: Long?): String {
    val formats = rememberFormats()
    return when (metric) {
        AppMetric.MEMORY -> value?.let { stringResource(R.string.value_memory, formats.bytes(it)) }
            ?: stringResource(R.string.value_memory_none)
        // Llega en microamperios hora.
        AppMetric.BATTERY -> value?.let { stringResource(R.string.value_battery, formats.milliampHours(it / 1000.0)) }
            ?: stringResource(R.string.value_battery_none)
        AppMetric.DATA -> value?.let { stringResource(R.string.value_data, formats.bytes(it)) }
            ?: stringResource(R.string.value_data_none)
        AppMetric.STORAGE -> value?.let { stringResource(R.string.value_storage, formats.bytes(it)) }
            ?: stringResource(R.string.value_storage_none)
        AppMetric.SCREEN_TIME -> value?.let { stringResource(R.string.value_screen_time, formats.duration(it)) }
            ?: stringResource(R.string.value_screen_time_none)
    }
}

/**
 * [measured] son los valores de [metric] si ya se leyeron, y [opened] la última vez en pantalla de cada app si
 * está puesto el filtro de las que no se abren.
 */
@Composable
private fun AppRow(
    app: AppSummary,
    latest: LastAccesses?,
    metric: AppMetric?,
    measured: Map<String, Long>?,
    opened: Map<String, Long>?,
    onClick: () -> Unit,
) {
    val formats = rememberFormats()
    val resources = app.grantedResources.sorted().map { stringResource(it.labelRes) }.joinToString(", ")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName)
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (metric != null && measured != null) {
                Text(measureText(metric, measured[app.packageName]), style = MaterialTheme.typography.bodyLarge)
            }
            if (opened != null) {
                val time = opened[app.packageName]
                Text(
                    if (time == null) {
                        stringResource(R.string.never_on_screen)
                    } else {
                        stringResource(R.string.last_on_screen, formats.date(time))
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Note(
                if (app.grantedResources.isEmpty()) {
                    stringResource(R.string.no_sensitive_permissions)
                } else {
                    pluralStringResource(
                        R.plurals.can_use,
                        app.grantedResources.size,
                        app.grantedResources.size,
                        resources,
                    )
                },
            )
            if (latest != null && latest.collected) {
                val time = latest.byPackage[app.packageName]
                Note(
                    if (time == null) {
                        stringResource(R.string.no_access_30d)
                    } else {
                        stringResource(R.string.last_access, formats.dateTime(time))
                    },
                )
            }
        }
    }
}
