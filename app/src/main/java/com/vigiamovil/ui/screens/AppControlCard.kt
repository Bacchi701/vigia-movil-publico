package com.vigiamovil.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.control.ControlBlock
import com.vigiamovil.core.control.alsoRemovesFiles
import com.vigiamovil.data.ActionResult
import com.vigiamovil.data.AppControls
import com.vigiamovil.data.DeviceControl
import com.vigiamovil.data.RevocableResource
import com.vigiamovil.data.ShizukuState
import com.vigiamovil.data.StopWarning
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.LoadContent
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.SwitchRow
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.load
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Las órdenes sobre una app. Se crea uno por app. */
class AppControlViewModel(private val control: DeviceControl, private val packageName: String) : ViewModel() {
    val shizuku = control.state
    private val mutable = MutableStateFlow<Load<AppControls>>(Load.Loading)
    val controls = mutable.asStateFlow()
    private val mutableResult = MutableStateFlow<ActionResult?>(null)
    val result = mutableResult.asStateFlow()

    val block: ControlBlock? by lazy { control.block(packageName) }

    fun refresh() {
        // El resultado de una orden anterior no se queda en pantalla al volver.
        mutableResult.value = null
        control.refresh()
        viewModelScope.launch { mutable.value = load { control.controls(packageName) } }
    }

    fun forceStop(onDone: () -> Unit) = perform(onDone) { control.forceStop(packageName) }

    fun revoke(resource: RevocableResource, onDone: () -> Unit) = perform(onDone) { control.revoke(packageName, resource) }

    fun setRestricted(restricted: Boolean) = perform({}) { control.setRestricted(packageName, restricted) }

    private fun perform(onDone: () -> Unit, action: suspend () -> ActionResult) {
        viewModelScope.launch {
            mutableResult.value = null
            mutableResult.value = action()
            // Se relee en vez de suponer: se muestra lo que el teléfono dice que quedó.
            mutable.value = load { control.controls(packageName) }
            onDone()
        }
    }
}

/** Algo que se va a hacer y pide confirmación. */
private sealed interface Pending {
    data object Stop : Pending
    data object Restrict : Pending
    data class Revoke(val resource: RevocableResource) : Pending
}

@Composable
fun AppControlCard(viewModel: AppControlViewModel, label: String, onShizuku: () -> Unit, onChanged: () -> Unit) {
    val block = viewModel.block
    // En apps del sistema, en Vigía y en Shizuku no hay nada que ofrecer; en una VPN se explica por qué.
    if (block != null && block != ControlBlock.VPN) return
    val vpn = block == ControlBlock.VPN
    val state by viewModel.shizuku.collectAsStateWithLifecycle()
    val controls by viewModel.controls.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    var pending by remember { mutableStateOf<Pending?>(null) }
    LifecycleResumeEffect(viewModel, state) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    SectionCard(stringResource(R.string.control_title), R.drawable.ic_shield) {
        if (vpn) Text(stringResource(R.string.control_vpn))
        if (state != ShizukuState.READY) {
            if (vpn) return@SectionCard
            Text(stringResource(R.string.control_needs_shizuku))
            OutlinedButton(onClick = onShizuku) { Text(stringResource(R.string.see_shizuku)) }
            return@SectionCard
        }
        LoadContent(controls, viewModel::refresh) { current ->
            if (vpn) {
                // Lo único que se ofrece: deshacer una restricción puesta antes.
                if (current.restricted == true) {
                    Text(stringResource(R.string.control_vpn_restricted))
                    OutlinedButton(onClick = { viewModel.setRestricted(false) }) {
                        Text(stringResource(R.string.control_unrestrict))
                    }
                }
                return@LoadContent
            }
            Button(onClick = { pending = Pending.Stop }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.control_stop))
            }
            current.revocable.forEach { resource ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(resource.resource.labelRes), Modifier.weight(1f))
                    TextButton(onClick = { pending = Pending.Revoke(resource) }) {
                        Text(stringResource(R.string.control_revoke))
                    }
                }
            }
            val restricted = current.restricted
            if (restricted != null) {
                SwitchRow(
                    stringResource(R.string.control_restrict),
                    stringResource(R.string.control_restrict_detail),
                    restricted,
                ) { restrict ->
                    // Poner la restricción se confirma; quitarla, no.
                    if (restrict) pending = Pending.Restrict else viewModel.setRestricted(false)
                }
            }
        }
        when (val outcome = result) {
            null -> Unit
            ActionResult.Done -> Note(stringResource(R.string.action_done))
            is ActionResult.Failed -> Text(
                stringResource(R.string.action_failed, outcome.answer.orEmpty()),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    val asked = pending ?: return
    val warnings = (controls as? Load.Ready)?.value?.stopWarnings.orEmpty()
    val accessibility = stringResource(R.string.warn_accessibility)
    val keyboard = stringResource(R.string.warn_keyboard)
    val assistant = stringResource(R.string.warn_assistant)
    val alsoFiles = stringResource(R.string.confirm_revoke_files)
    val (title, text) = when (asked) {
        Pending.Stop -> stringResource(R.string.confirm_stop_title, label) to listOfNotNull(
            stringResource(R.string.confirm_stop_text),
            accessibility.takeIf { StopWarning.ACCESSIBILITY in warnings },
            keyboard.takeIf { StopWarning.KEYBOARD in warnings },
            assistant.takeIf { StopWarning.ASSISTANT in warnings },
        ).joinToString("\n\n")
        Pending.Restrict ->
            stringResource(R.string.confirm_restrict_title, label) to stringResource(R.string.confirm_restrict_text)
        is Pending.Revoke ->
            stringResource(R.string.confirm_revoke_title, stringResource(asked.resource.resource.labelRes), label) to
                listOfNotNull(
                    stringResource(R.string.confirm_revoke_text),
                    alsoFiles.takeIf { alsoRemovesFiles(asked.resource.resource, asked.resource.permissions) },
                ).joinToString("\n\n")
    }
    AlertDialog(
        onDismissRequest = { pending = null },
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    pending = null
                    when (asked) {
                        Pending.Stop -> viewModel.forceStop(onChanged)
                        Pending.Restrict -> viewModel.setRestricted(true)
                        is Pending.Revoke -> viewModel.revoke(asked.resource, onChanged)
                    }
                },
            ) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
    )
}
