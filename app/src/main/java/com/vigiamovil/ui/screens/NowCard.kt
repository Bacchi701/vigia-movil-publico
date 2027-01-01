package com.vigiamovil.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vigiamovil.R
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.data.NowUse
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.WhileResumed
import com.vigiamovil.ui.common.iconRes
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.live
import com.vigiamovil.ui.common.rememberFormats
import com.vigiamovil.ui.common.textRes

private const val NOW_MILLIS = 5_000L

/** Lo de hace más de esto no se enseña como "ahora mismo" mientras se relee. */
private const val NOW_KEEP_MILLIS = 10_000L

/**
 * Quién usa ahora la cámara o el micrófono, pide la ubicación o tiene sensores activados. Se relee solo mientras la
 * tarjeta está a la vista: al desplazarla fuera o salir de la pantalla, para.
 */
@Composable
fun NowCard(onApp: (String) -> Unit) {
    val now = live("live:now", NOW_KEEP_MILLIS) { activeUses() }
    WhileResumed(now) { now.poll(NOW_MILLIS) }
    val state by now.state.collectAsStateWithLifecycle()
    var showSystem by rememberSaveable { mutableStateOf(false) }

    SectionCard(stringResource(R.string.now_title), R.drawable.ic_eye) {
        LoadContent(state, { now.refresh() }) { reading ->
            when (reading) {
                is Reading.Unavailable ->
                    Text(stringResource(R.string.now_unavailable, stringResource(reading.reason.textRes)))
                is Reading.Available -> {
                    val kinds = nowKinds(reading.value)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        kinds.forEach { Kind(it, showSystem, onApp) }
                    }
                    val system = kinds.flatMap { it.system }.distinctBy { it.packageName }.size
                    if (system > 0) {
                        TextButton(onClick = { showSystem = !showSystem }) {
                            Text(
                                if (showSystem) {
                                    stringResource(R.string.hide_system_powers)
                                } else {
                                    pluralStringResource(R.plurals.show_system_powers, system, system)
                                },
                            )
                        }
                    }
                }
            }
        }
        Note(stringResource(R.string.now_note))
        // La advertencia sobre los sensores solo hace falta cuando no sale ninguno.
        val reading = (state as? Load.Ready)?.value
        if (reading is Reading.Available && reading.value.none { it.kind == LiveUse.SENSOR }) {
            Note(stringResource(R.string.now_note_no_sensors))
        }
    }
}

/** Una clase de uso con las apps que la tienen ahora; las del sistema, contadas aparte hasta que se piden. */
@Composable
private fun Kind(kind: NowKind, showSystem: Boolean, onApp: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(kind.kind.iconRes), contentDescription = null, Modifier.size(18.dp))
            Text(stringResource(kind.kind.labelRes), style = MaterialTheme.typography.titleSmall)
        }
        val shown = if (showSystem) kind.own + kind.system else kind.own
        if (shown.isEmpty()) {
            Text(stringResource(if (kind.system.isEmpty()) R.string.now_none else R.string.none_installed_by_you))
        }
        shown.forEach { Use(it, onApp) }
        if (!showSystem && kind.system.isNotEmpty()) {
            Note(pluralStringResource(R.plurals.now_system, kind.system.size, kind.system.size))
        }
    }
}

@Composable
private fun Use(use: NowUse, onApp: (String) -> Unit) {
    val formats = rememberFormats()
    var modifier = Modifier.fillMaxWidth()
    // Los UID que no son de ninguna app ("uid:…") no tienen ficha.
    modifier = if (use.packageName.startsWith("uid:")) {
        modifier.semantics(true) {}
    } else {
        modifier.heightIn(min = 48.dp).clickable { onApp(use.packageName) }
    }
    Column(modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
        Text(use.label, style = MaterialTheme.typography.bodyLarge)
        use.sinceMillis?.let { Note(stringResource(R.string.now_since, formats.dateTime(it))) }
        if (use.sensors.isNotEmpty()) Note(use.sensors.map { stringResource(it.labelRes) }.joinToString(", "))
    }
}
