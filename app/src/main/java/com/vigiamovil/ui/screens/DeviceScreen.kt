package com.vigiamovil.ui.screens

import android.os.SystemClock
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.model.ConnectionDay
import com.vigiamovil.core.model.DeviceDay
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.data.AppBattery
import com.vigiamovil.data.AppMemory
import com.vigiamovil.data.DeviceSample
import com.vigiamovil.data.Grants
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Formats
import com.vigiamovil.ui.common.InfoRow
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.MissingPermissionsCard
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.SectionTitle
import com.vigiamovil.ui.common.ShowAll
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.unavailableText
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val SAMPLE_MILLIS = 3_000L
private const val SHORT_LIST = 8
private const val HISTORY_DAYS = 7

/** Pasado este tiempo, volver a la pantalla relee los informes lentos. */
private const val STALE_MILLIS = 60_000L

/** Un dato lento y la hora a la que llegó. */
data class Timed<T>(val value: T, val atMillis: Long)

class DeviceViewModel(
    private val repository: VigiaRepository,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {
    private val mutableSample = MutableStateFlow<Load<DeviceSample>>(Load.Loading)
    val sample = mutableSample.asStateFlow()
    private val mutableTemperatures = MutableStateFlow<Load<Timed<Reading<List<Temperature>>>>>(Load.Loading)
    val temperatures = mutableTemperatures.asStateFlow()
    private val mutableMemory = MutableStateFlow<Load<Timed<Reading<List<AppMemory>>>>>(Load.Loading)
    val memory = mutableMemory.asStateFlow()
    private val mutableBattery = MutableStateFlow<Load<Timed<Reading<List<AppBattery>>>>>(Load.Loading)
    val battery = mutableBattery.asStateFlow()

    private val mutableHistory = MutableStateFlow<Load<List<DeviceDay>>>(Load.Loading)
    val history = mutableHistory.asStateFlow()

    private var heavy: List<Job> = emptyList()
    private var heavyGrants: Grants? = null
    private var heavyStarted = 0L

    suspend fun readSample() {
        mutableSample.value = load { repository.deviceSample() }
    }

    /** Una consulta corta a la base de Vigía. */
    fun readHistory() {
        viewModelScope.launch { mutableHistory.value = load { repository.deviceHistory() } }
    }

    fun retrySample() {
        viewModelScope.launch { readSample() }
    }

    /**
     * Al entrar en la pantalla o volver a ella: lee los informes lentos si cambiaron los permisos o si
     * tienen más de un minuto. Si solo son viejos, siguen a la vista con su hora hasta que llegan los nuevos.
     */
    fun openHeavy(grants: Grants) {
        if (grants != heavyGrants) {
            reloadHeavy(grants)
        } else if (clock() - heavyStarted > STALE_MILLIS && heavy.none { it.isActive }) {
            readHeavy(grants)
        }
    }

    /** Releer a petición: tardan unos segundos, que se note que se están releyendo. */
    fun reloadHeavy(grants: Grants) {
        mutableTemperatures.value = Load.Loading
        mutableMemory.value = Load.Loading
        mutableBattery.value = Load.Loading
        readHeavy(grants)
    }

    private fun readHeavy(grants: Grants) {
        heavyGrants = grants
        heavyStarted = clock()
        heavy.forEach(Job::cancel)
        heavy = listOf(
            read(mutableTemperatures) { repository.temperatures() },
            read(mutableMemory) { repository.memoryByApp() },
            read(mutableBattery) { repository.batteryByApp() },
        )
    }

    private fun <T> read(into: MutableStateFlow<Load<Timed<T>>>, block: suspend () -> T): Job =
        viewModelScope.launch { into.value = load { Timed(block(), System.currentTimeMillis()) } }
}

@Composable
fun DeviceScreen(
    viewModel: DeviceViewModel,
    main: MainState,
    onApp: (String) -> Unit,
    onPermissions: () -> Unit,
    onShizuku: () -> Unit,
) {
    val sample by viewModel.sample.collectAsStateWithLifecycle()
    val temperatures by viewModel.temperatures.collectAsStateWithLifecycle()
    val memory by viewModel.memory.collectAsStateWithLifecycle()
    val battery by viewModel.battery.collectAsStateWithLifecycle()
    var allTemperatures by rememberSaveable { mutableStateOf(false) }
    var allMemory by rememberSaveable { mutableStateOf(false) }
    var allBattery by rememberSaveable { mutableStateOf(false) }
    var allHistory by rememberSaveable { mutableStateOf(false) }
    val history by viewModel.history.collectAsStateWithLifecycle()
    val formats = rememberFormats()

    val owner = LocalLifecycleOwner.current
    // Solo con la pantalla visible: al salir o apagarla, se detiene.
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.readSample()
                delay(SAMPLE_MILLIS)
            }
        }
    }
    // Al entrar y al volver a la app; no hay bucle.
    LifecycleResumeEffect(main.grants) {
        viewModel.openHeavy(main.grants)
        onPauseOrDispose {}
    }
    // Al entrar, al volver y cuando una lectura nueva guarda otra muestra.
    LifecycleResumeEffect(main.version) {
        viewModel.readHistory()
        onPauseOrDispose {}
    }
    val retry = {
        viewModel.reloadHeavy(main.grants)
        viewModel.readHistory()
    }

    ScreenList(title = stringResource(R.string.title_device), actions = { RefreshAction(retry) }) {
        if (!main.grants.complete) {
            item(key = "permissions") { MissingPermissionsCard(onPermissions) }
        }
        loadItems(sample, "sample", viewModel::retrySample) { now -> sampleCards(now) }
        item(key = "cpu") { CpuCard(onApp, onShizuku) }
        item(key = "history") {
            SectionCard(stringResource(R.string.history_title), R.drawable.ic_calendar) {
                LoadContent(history, viewModel::readHistory) { days ->
                    if (days.isEmpty()) Text(stringResource(R.string.history_empty))
                    (if (allHistory) days else days.take(HISTORY_DAYS)).forEach { HistoryDay(it, formats) }
                    if (days.size > HISTORY_DAYS) ShowAll(days.size, allHistory) { allHistory = !allHistory }
                    Note(stringResource(R.string.history_note))
                }
            }
        }
        item(key = "temperatures") {
            SectionCard(stringResource(R.string.temperatures_title), R.drawable.ic_activity) {
                (sample as? Load.Ready)?.value?.let {
                    Text(stringResource(thermalText(it.thermalStatus)), style = MaterialTheme.typography.headlineSmall)
                }
                LoadContent(temperatures, retry) { (reading, atMillis) ->
                    when (reading) {
                        is Reading.Unavailable -> Text(unavailableText(reading))
                        is Reading.Available -> {
                            Temperatures(reading.value, allTemperatures) { allTemperatures = !allTemperatures }
                            ReadAt(atMillis)
                        }
                    }
                }
            }
        }

        item(key = "memory-title") {
            SectionTitle(stringResource(R.string.memory_by_app))
            Note(stringResource(R.string.memory_by_app_note))
        }
        appRanking(memory, "memory", retry, allMemory, { allMemory = !allMemory }, onApp) {
            Triple(it.packageName, it.label, rememberFormats().bytes(it.pssBytes))
        }

        item(key = "battery-title") {
            SectionTitle(stringResource(R.string.battery_by_app))
            Note(stringResource(R.string.battery_by_app_note))
        }
        appRanking(battery, "battery", retry, allBattery, { allBattery = !allBattery }, onApp) {
            Triple(it.packageName, it.label, rememberFormats().milliampHours(it.milliampHours))
        }
    }
}

private fun LazyListScope.sampleCards(now: DeviceSample) {
    item(key = "battery-now") {
        val formats = rememberFormats()
        val unknown = stringResource(R.string.not_reported)
        SectionCard(stringResource(R.string.battery_title), R.drawable.ic_activity) {
            Text(
                now.batteryPercent?.let { stringResource(R.string.value_percent, it) } ?: unknown,
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(stringResource(if (now.charging) R.string.charging else R.string.not_charging))
            InfoRow(
                stringResource(R.string.battery_temperature),
                now.batteryCelsius?.let(formats::celsius) ?: unknown,
            )
            // El signo cambia según el teléfono: se muestra la intensidad.
            InfoRow(
                stringResource(R.string.battery_current),
                now.batteryMicroAmps?.let { stringResource(R.string.value_milliamps, abs(it / 1000)) } ?: unknown,
            )
            InfoRow(stringResource(R.string.battery_cycles), now.chargeCycles?.toString() ?: unknown)
        }
    }
    item(key = "ram") {
        UsedOfTotal(R.string.ram_title, now.ramTotalBytes, now.ramAvailableBytes)
    }
    item(key = "storage") {
        UsedOfTotal(R.string.storage_title, now.storageTotalBytes, now.storageFreeBytes)
    }
}

@Composable
private fun UsedOfTotal(@StringRes title: Int, total: Long, free: Long) {
    val formats = rememberFormats()
    val used = total - free
    SectionCard(stringResource(title), R.drawable.ic_phone) {
        Text(stringResource(R.string.used_of_total, formats.bytes(used), formats.bytes(total)))
        LinearProgressIndicator(
            progress = { if (total > 0) used.toFloat() / total else 0f },
            modifier = Modifier.fillMaxWidth(),
            drawStopIndicator = {},
        )
        Note(stringResource(R.string.free_space, formats.bytes(free)))
    }
}

@Composable
private fun Temperatures(all: List<Temperature>, expanded: Boolean, onToggle: () -> Unit) {
    val formats = rememberFormats()
    val sorted = all.sortedByDescending { it.celsius }
    (if (expanded) sorted else sorted.take(SHORT_LIST)).forEach {
        InfoRow(
            stringResource(R.string.sensor, stringResource(temperatureType(it.type)), it.name),
            formats.celsius(it.celsius),
        )
    }
    if (all.size > SHORT_LIST) ShowAll(all.size, expanded, onToggle)
}

@Composable
private fun ReadAt(atMillis: Long) {
    Note(stringResource(R.string.read_at, rememberFormats().dateTime(atMillis)))
}

/** Una lista "por app" ordenada, recortada hasta que se pide entera. [row] da paquete, nombre y valor. */
private fun <T> LazyListScope.appRanking(
    state: Load<Timed<Reading<List<T>>>>,
    key: String,
    onRetry: () -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
    onApp: (String) -> Unit,
    row: @Composable (T) -> Triple<String, String, String>,
) {
    loadItems(state, key, onRetry) { (reading, atMillis) ->
        when (reading) {
            is Reading.Unavailable -> item(key = "$key:unavailable") { Text(unavailableText(reading)) }
            is Reading.Available -> {
                item(key = "$key:read-at") { ReadAt(atMillis) }
                val all = reading.value
                if (all.isEmpty()) item(key = "$key:empty") { Text(stringResource(R.string.ranking_empty)) }
                // La clave es la posición: un UID repetido en un informe no debe cerrar la app.
                items(if (expanded) all.size else minOf(all.size, SHORT_LIST), key = { "$key:$it" }) { index ->
                    val (packageName, label, value) = row(all[index])
                    var modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    if (!packageName.startsWith("uid:")) modifier = modifier.clickable { onApp(packageName) }
                    Row(
                        modifier.padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(packageName, size = 32.dp)
                        Column(Modifier.weight(1f)) {
                            Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(value, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
                if (all.size > SHORT_LIST) item(key = "$key:toggle") { ShowAll(all.size, expanded, onToggle) }
            }
        }
    }
}

/** Códigos de `PowerManager.getCurrentThermalStatus`. */
@StringRes
private fun thermalText(status: Int): Int = when (status) {
    0 -> R.string.thermal_none
    1 -> R.string.thermal_light
    2 -> R.string.thermal_moderate
    3 -> R.string.thermal_severe
    4 -> R.string.thermal_critical
    5 -> R.string.thermal_emergency
    6 -> R.string.thermal_shutdown
    else -> R.string.thermal_unknown
}

/** Códigos de tipo de sensor de Android. */
@StringRes
private fun temperatureType(type: Int): Int = when (type) {
    0 -> R.string.sensor_cpu
    1 -> R.string.sensor_gpu
    2 -> R.string.sensor_battery
    3 -> R.string.sensor_skin
    4 -> R.string.sensor_usb
    5 -> R.string.sensor_amplifier
    9 -> R.string.sensor_npu
    else -> R.string.sensor_other
}

/** Un día del historial: entre qué valores se movió lo que las muestras anotaron. */
@Composable
private fun HistoryDay(day: DeviceDay, formats: Formats) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(
            stringResource(
                R.string.history_day,
                formats.day(day.epochDay),
                pluralStringResource(R.plurals.history_readings, day.readings, day.readings),
            ),
            style = MaterialTheme.typography.titleSmall,
        )
        val low = day.batteryMin
        val high = day.batteryMax
        if (low != null && high != null) {
            Text(
                if (low == high) {
                    stringResource(R.string.history_battery_same, low)
                } else {
                    stringResource(R.string.history_battery, low, high)
                },
            )
        }
        day.maxCelsius?.let { Text(stringResource(R.string.history_temperature, formats.celsius(it))) }
        Text(stringResource(R.string.history_ram, formats.bytes(day.maxRamUsedBytes)))
        Text(stringResource(R.string.history_storage, formats.bytes(day.storageUsedBytes)))
        Connections(day.connection)
    }
}

/** En cuántas lecturas del día se vio cada cosa. Las muestras antiguas no lo anotaron. */
@Composable
private fun Connections(seen: ConnectionDay?) {
    if (seen == null) {
        Text(stringResource(R.string.history_connection_unknown))
        return
    }
    if (seen.wifi > 0) Seen(R.plurals.seen_wifi, seen.wifi, seen.readings)
    if (seen.mobile > 0) Seen(R.plurals.seen_mobile, seen.mobile, seen.readings)
    if (seen.offline > 0) Seen(R.plurals.seen_offline, seen.offline, seen.readings)
    // La VPN y el DNS privado se dicen también cuando son cero: ahí el cero sí se vio.
    Seen(R.plurals.seen_vpn, seen.vpn, seen.readings)
    if (seen.privateDnsReadings > 0) Seen(R.plurals.seen_private_dns, seen.privateDns, seen.privateDnsReadings)
}

@Composable
private fun Seen(@PluralsRes text: Int, times: Int, readings: Int) {
    Text(pluralStringResource(text, readings, times, readings))
}
