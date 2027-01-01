package com.vigiamovil.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.core.control.CpuSample
import com.vigiamovil.core.control.CpuUsage
import com.vigiamovil.core.control.Protocol
import com.vigiamovil.core.control.Socket
import com.vigiamovil.core.control.UidConnections
import com.vigiamovil.core.control.connectionsByUid
import com.vigiamovil.core.control.cpuUsage
import com.vigiamovil.core.logic.isAppUid
import com.vigiamovil.core.logic.mainPackageByUid
import com.vigiamovil.core.model.Reading
import com.vigiamovil.data.AppSummary
import com.vigiamovil.data.DeviceControl
import com.vigiamovil.data.ShizukuState
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Live
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.ShowAll
import com.vigiamovil.ui.common.WhileResumed
import com.vigiamovil.ui.common.controlViewModel
import com.vigiamovil.ui.common.loader
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.unavailableText
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val SOCKETS_MILLIS = 3_000L
private const val CPU_MILLIS = 3_000L
private const val KEEP_MILLIS = 10_000L
private const val SHORT_APPS = 8
private const val SHORT_REMOTES = 3

/** El estado de Shizuku para las tarjetas en vivo. */
class ShizukuGateViewModel(private val control: DeviceControl) : ViewModel() {
    val state = control.state

    fun refresh() = control.refresh()
}

class CpuViewModel(private val control: DeviceControl) : ViewModel() {
    private val mutable = MutableStateFlow<Load<Reading<CpuUsage>>>(Load.Loading)
    val state = mutable.asStateFlow()
    private var readAt = 0L

    /** Llamar solo con la pantalla a la vista. La primera muestra de cada vez no se compara con las de antes. */
    suspend fun poll() {
        var previous: CpuSample? = null
        // Al desplazarse se conserva lo de hace un momento; lo de hace rato no pasa por lo de ahora.
        if (SystemClock.elapsedRealtime() - readAt > KEEP_MILLIS) mutable.value = Load.Loading
        while (true) {
            // Solo una cifra nueva renueva [readAt]: la que se conservó de antes sigue envejeciendo.
            when (val sample = control.cpuSample()) {
                is Reading.Unavailable -> {
                    mutable.value = Load.Ready(sample)
                    readAt = SystemClock.elapsedRealtime()
                }
                is Reading.Available -> {
                    val usage = previous?.let { cpuUsage(it, sample.value) }
                    if (usage != null) {
                        mutable.value = Load.Ready(Reading.Available(usage))
                        readAt = SystemClock.elapsedRealtime()
                    }
                    previous = sample.value
                }
            }
            // La segunda muestra se pide pronto, para no esperar de más la primera cifra.
            delay(if (mutable.value == Load.Loading) 1_000L else CPU_MILLIS)
        }
    }
}

private data class UidLabel(val packageName: String?, val label: String)

/** Nombre y paquete con que mostrar cada UID. */
@Composable
private fun uidLabels(apps: List<AppSummary>): (Int) -> UidLabel {
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }
    val main = remember(apps) { mainPackageByUid(apps.associate { it.packageName to it.uid }) }
    val gone = stringResource(R.string.uid_gone_app)
    val system = stringResource(R.string.uid_system)
    return { uid ->
        val packageName = main[uid]
        UidLabel(
            packageName,
            byPackage[packageName]?.label ?: String.format(Locale.ROOT, if (isAppUid(uid)) gone else system, uid),
        )
    }
}

/** Muestra [content] solo si Shizuku está listo; si no, explica qué falta. */
@Composable
private fun ShizukuGate(title: Int, icon: Int, hint: Int, onShizuku: () -> Unit, content: @Composable () -> Unit) {
    val gate = controlViewModel("gate") { ShizukuGateViewModel(it) }
    val state by gate.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(Unit) {
        gate.refresh()
        onPauseOrDispose {}
    }
    SectionCard(stringResource(title), icon) {
        if (state == ShizukuState.READY) {
            content()
        } else {
            Text(stringResource(hint))
            OutlinedButton(onClick = onShizuku) { Text(stringResource(R.string.see_shizuku)) }
        }
    }
}

@Composable
fun ConnectionsCard(onApp: (String) -> Unit, onShizuku: () -> Unit) {
    ShizukuGate(R.string.sockets_title, R.drawable.ic_network, R.string.sockets_needs_shizuku, onShizuku) {
        val live = controlViewModel("sockets") { control ->
            Live<Reading<List<Socket>>>(10_000, SystemClock::elapsedRealtime) { control.sockets() }
        }
        val apps = loader("sockets-apps") { apps() }
        val appsState by apps.state.collectAsStateWithLifecycle()
        val state by live.state.collectAsStateWithLifecycle()
        var all by rememberSaveable { mutableStateOf(false) }
        WhileResumed(live) { live.poll(SOCKETS_MILLIS) }
        LifecycleResumeEffect(Unit) {
            apps.reload()
            onPauseOrDispose {}
        }
        val name = uidLabels((appsState as? Load.Ready)?.value.orEmpty())

        LoadContent(state, { live.refresh() }) { reading ->
            when (reading) {
                is Reading.Unavailable -> Text(unavailableText(reading))
                is Reading.Available -> {
                    val byUid = connectionsByUid(reading.value)
                    if (byUid.isEmpty()) Text(stringResource(R.string.sockets_empty))
                    (if (all) byUid else byUid.take(SHORT_APPS)).forEach { connections ->
                        // La fila desplegada sigue a su app aunque cambie de puesto.
                        key(connections.uid) { ConnectionRow(connections, name(connections.uid), onApp) }
                    }
                    if (byUid.size > SHORT_APPS) ShowAll(byUid.size, all) { all = !all }
                }
            }
        }
        Note(stringResource(R.string.sockets_note))
    }
}

@Composable
private fun ConnectionRow(connections: UidConnections, name: UidLabel, onApp: (String) -> Unit) {
    var expanded by rememberSaveable(connections.uid) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(name.label, style = MaterialTheme.typography.titleSmall)
        val count = connections.remotes.size
        if (count > 0) Note(pluralStringResource(R.plurals.destinations, count, count))
        val remotes = if (expanded) connections.remotes else connections.remotes.take(SHORT_REMOTES)
        remotes.forEach { Text(endpointText(it), style = MaterialTheme.typography.bodyMedium) }
        connections.listening.forEach {
            Text(stringResource(R.string.listening_port, it.localPort), style = MaterialTheme.typography.bodyMedium)
        }
        val packageName = name.packageName
        if (expanded && packageName != null) {
            OutlinedButton(onClick = { onApp(packageName) }) { Text(stringResource(R.string.see_app)) }
        }
    }
}

@Composable
private fun endpointText(socket: Socket): String {
    val address = if (':' in socket.remoteAddress) "[${socket.remoteAddress}]" else socket.remoteAddress
    val protocol = if (socket.protocol == Protocol.TCP) "TCP" else "UDP"
    return "$address:${socket.remotePort} $protocol"
}

@Composable
fun CpuCard(onApp: (String) -> Unit, onShizuku: () -> Unit) {
    ShizukuGate(R.string.cpu_title, R.drawable.ic_activity, R.string.cpu_needs_shizuku, onShizuku) {
        val viewModel = controlViewModel("cpu") { CpuViewModel(it) }
        val state by viewModel.state.collectAsStateWithLifecycle()
        val apps = loader("cpu-apps") { apps() }
        val appsState by apps.state.collectAsStateWithLifecycle()
        val formats = rememberFormats()
        WhileResumed(viewModel) { viewModel.poll() }
        LifecycleResumeEffect(Unit) {
            apps.reload()
            onPauseOrDispose {}
        }
        val name = uidLabels((appsState as? Load.Ready)?.value.orEmpty())

        LoadContent(state, {}) { reading ->
            when (reading) {
                is Reading.Unavailable -> Text(unavailableText(reading))
                is Reading.Available -> {
                    Text(
                        stringResource(R.string.cpu_total, percent(reading.value.totalPercent)),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    reading.value.byUid.take(SHORT_APPS).forEach { app ->
                        val label = name(app.uid)
                        val packageName = label.packageName
                        var modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        if (packageName != null) modifier = modifier.clickable { onApp(packageName) }
                        Row(
                            modifier,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppIcon(packageName.orEmpty(), size = 32.dp)
                            Column(Modifier.weight(1f)) {
                                Text(label.label)
                                Note(stringResource(R.string.cpu_row, percent(app.percent), formats.bytes(app.rssBytes)))
                            }
                        }
                    }
                }
            }
        }
        Note(stringResource(R.string.cpu_note))
    }
}

private fun percent(value: Double): String = String.format(Locale.getDefault(), "%.1f %%", value)
