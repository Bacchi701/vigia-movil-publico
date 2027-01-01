package com.vigiamovil.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.logic.bytesPerSecond
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.TrafficDay
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.AppDataUsage
import com.vigiamovil.data.ConnectionInfo
import com.vigiamovil.data.NetSample
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.MainState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Choices
import com.vigiamovil.ui.common.InfoRow
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.MessageState
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.RefreshAction
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.SectionTitle
import com.vigiamovil.ui.common.ShowAll
import com.vigiamovil.ui.common.WhileResumed
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.loadItems
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.startOfToday
import com.vigiamovil.ui.common.unavailableText
import com.vigiamovil.ui.common.usageText
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val SHORT_DAYS = 7
private const val SPEED_MILLIS = 2_000L

/** La velocidad de todo el teléfono. */
sealed interface Speed {
    /** El teléfono no lleva la cuenta. */
    data object Unsupported : Speed

    /** Solo hay una muestra: hacen falta dos. */
    data object Measuring : Speed

    /** Bytes por segundo; `null` si no se puede saber, que no es cero. */
    data class Measured(val down: Long?, val up: Long?) : Speed
}

fun speedOf(before: NetSample?, now: NetSample?): Speed {
    if (now == null) return Speed.Unsupported
    if (before == null) return Speed.Measuring
    val elapsed = now.elapsedMillis - before.elapsedMillis
    return Speed.Measured(
        down = bytesPerSecond(before.rxBytes, now.rxBytes, elapsed),
        up = bytesPerSecond(before.txBytes, now.txBytes, elapsed),
    )
}

enum class DataPeriod(@StringRes val label: Int) {
    TODAY(R.string.today),
    WEEK(R.string.period_7d),
    MONTH(R.string.period_30d),
    ;

    fun sinceMillis(): Long = when (this) {
        TODAY -> startOfToday()
        WEEK -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7)
        MONTH -> System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
    }
}

class NetworkViewModel(private val repository: VigiaRepository) : ViewModel() {
    private val mutablePeriod = MutableStateFlow(DataPeriod.TODAY)
    val period = mutablePeriod.asStateFlow()
    private val mutableUsage = MutableStateFlow<Load<Reading<List<AppDataUsage>>>>(Load.Loading)
    val usage = mutableUsage.asStateFlow()
    private var job: Job? = null
    private val mutableSpeed = MutableStateFlow<Speed>(Speed.Measuring)
    val speed = mutableSpeed.asStateFlow()

    /** Llamar solo con la pantalla a la vista. La primera muestra de cada vez no se compara con las de antes. */
    suspend fun pollSpeed() {
        var previous: NetSample? = null
        while (true) {
            val now = repository.netSample()
            mutableSpeed.value = speedOf(previous, now)
            previous = now
            delay(SPEED_MILLIS)
        }
    }

    fun setPeriod(period: DataPeriod) {
        if (period == mutablePeriod.value) return
        mutablePeriod.value = period
        mutableUsage.value = Load.Loading
        reload()
    }

    fun reload() {
        job?.cancel()
        job = viewModelScope.launch {
            mutableUsage.value = load { repository.dataUsage(mutablePeriod.value.sinceMillis()) }
        }
    }
}

@Composable
fun NetworkScreen(
    viewModel: NetworkViewModel,
    main: MainState,
    onApp: (String) -> Unit,
    onPermissions: () -> Unit,
    onShizuku: () -> Unit,
) {
    val connection = loader("connection") { connectionInfo() }
    val connectionState by connection.state.collectAsStateWithLifecycle()
    val period by viewModel.period.collectAsStateWithLifecycle()
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val days = loader("network-days") { dailyTraffic() }
    val daysState by days.state.collectAsStateWithLifecycle()
    var allDays by rememberSaveable { mutableStateOf(false) }
    fun refresh() {
        connection.reload()
        viewModel.reload()
        days.reload()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { connection.reload() }
    // También al volver: "Hoy" cambia a medianoche y el tráfico sigue sumando.
    LifecycleResumeEffect(main.grants) {
        viewModel.reload()
        days.reload()
        onPauseOrDispose {}
    }

    val vpnActive =
        ((connectionState as? Load.Ready)?.value as? Reading.Available)?.value?.vpnActive == true

    ScreenList(title = stringResource(R.string.title_network), actions = { RefreshAction(::refresh) }) {
        item(key = "speed") { SpeedCard(viewModel, vpnActive) }
        item(key = "connection") {
            SectionCard(stringResource(R.string.connection_title), R.drawable.ic_network) {
                LoadContent(connectionState, connection::reload) { reading ->
                    when (reading) {
                        is Reading.Available -> Connection(reading.value)
                        is Reading.Unavailable -> Text(unavailableText(reading))
                    }
                }
            }
        }
        item(key = "privacy") { Note(stringResource(R.string.network_privacy)) }
        item(key = "sockets") { ConnectionsCard(onApp, onShizuku) }
        item(key = "days") {
            SectionCard(stringResource(R.string.days_title), R.drawable.ic_calendar) {
                LoadContent(daysState, days::reload) { reading ->
                    when (reading) {
                        is Reading.Available -> Days(reading.value, allDays) { allDays = !allDays }
                        is Reading.Unavailable -> Text(unavailableText(reading))
                    }
                }
            }
        }
        item(key = "usage-title") { SectionTitle(stringResource(R.string.usage_title)) }
        item(key = "period") {
            Choices(DataPeriod.entries, period, { stringResource(it.label) }, viewModel::setPeriod)
        }
        loadItems(usage, "usage", viewModel::reload) { reading ->
            when (reading) {
                is Reading.Unavailable -> item(key = "unavailable") {
                    val needsPermission = reading.reason == UnavailableReason.MISSING_PERMISSION
                    MessageState(
                        R.drawable.ic_network,
                        unavailableText(reading),
                        action = stringResource(if (needsPermission) R.string.see_permissions else R.string.retry),
                        onAction = if (needsPermission) onPermissions else viewModel::reload,
                    )
                }

                is Reading.Available -> {
                    val apps = reading.value
                    if (apps.isEmpty()) {
                        item(key = "empty") {
                            MessageState(R.drawable.ic_network, stringResource(R.string.usage_empty))
                        }
                    }
                    val max = apps.firstOrNull()?.usage?.totalBytes ?: 1
                    items(apps, key = { it.packageName }) { app ->
                        // Los UID que no son de ninguna app ("uid:…") no tienen detalle.
                        val open = { onApp(app.packageName) }.takeUnless { app.packageName.startsWith("uid:") }
                        UsageRow(app, app.usage.totalBytes.toFloat() / max, open)
                    }
                    item(key = "resolution") { Note(stringResource(R.string.usage_resolution)) }
                }
            }
        }
    }
}

/** Se mide solo mientras la tarjeta está a la vista. */
@Composable
private fun SpeedCard(viewModel: NetworkViewModel, vpnActive: Boolean) {
    WhileResumed(viewModel) { viewModel.pollSpeed() }
    val speed by viewModel.speed.collectAsStateWithLifecycle()

    SectionCard(stringResource(R.string.speed_title), R.drawable.ic_network) {
        when (val current = speed) {
            Speed.Unsupported -> Text(stringResource(R.string.speed_unsupported))
            Speed.Measuring -> Text(stringResource(R.string.speed_measuring))
            is Speed.Measured -> {
                Text(
                    stringResource(R.string.speed_down, perSecond(current.down)),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    stringResource(R.string.speed_up, perSecond(current.up)),
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
        }
        Note(stringResource(R.string.speed_note))
        if (vpnActive) Note(stringResource(R.string.speed_vpn_note))
    }
}

@Composable
private fun perSecond(bytes: Long?): String {
    val formats = rememberFormats()
    return if (bytes == null) {
        stringResource(R.string.speed_unknown)
    } else {
        stringResource(R.string.per_second, formats.bytes(bytes))
    }
}

@Composable
private fun Days(days: List<TrafficDay>, expanded: Boolean, onToggle: () -> Unit) {
    val formats = rememberFormats()
    (if (expanded) days else days.take(SHORT_DAYS)).forEach { day ->
        val used = day.usage
        InfoRow(
            formats.day(day.epochDay),
            if (used == null) stringResource(R.string.day_no_record) else usageText(used),
        )
    }
    if (days.size > SHORT_DAYS) ShowAll(days.size, expanded, onToggle)
    Note(stringResource(R.string.days_note))
}

@Composable
private fun Connection(info: ConnectionInfo) {
    var details by rememberSaveable { mutableStateOf(false) }
    val none = stringResource(R.string.unknown_value)
    Text(
        if (info.transports.isEmpty()) {
            stringResource(R.string.no_connection)
        } else {
            stringResource(R.string.connected_by, info.transports.joinToString(", "))
        },
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(stringResource(if (info.vpnActive) R.string.vpn_on else R.string.vpn_off))
    val server = info.privateDnsServer
    Text(
        when {
            !info.privateDnsActive -> stringResource(R.string.private_dns_off)
            server == null -> stringResource(R.string.private_dns_auto)
            else -> stringResource(R.string.private_dns_server, server)
        },
    )
    TextButton(onClick = { details = !details }) {
        Text(stringResource(if (details) R.string.hide_details else R.string.show_details))
    }
    if (details) {
        InfoRow(stringResource(R.string.ip_addresses), info.addresses.joinToString("\n").ifEmpty { none })
        InfoRow(stringResource(R.string.dns_servers), info.dnsServers.joinToString("\n").ifEmpty { none })
        InfoRow(stringResource(R.string.network_interface), info.interfaceName ?: none)
    }
}

@Composable
private fun UsageRow(app: AppDataUsage, fraction: Float, onClick: (() -> Unit)?) {
    val formats = rememberFormats()
    var modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier.semantics(true) {}

    Row(
        modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app.packageName)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formats.bytes(app.usage.totalBytes), style = MaterialTheme.typography.bodyLarge)
            Note(stringResource(R.string.wifi_mobile, formats.bytes(app.usage.wifiBytes), formats.bytes(app.usage.mobileBytes)))
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
        }
    }
}
