package com.vigiamovil.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.data.ActionResult
import com.vigiamovil.data.DeviceControl
import com.vigiamovil.data.Grants
import com.vigiamovil.data.SHIZUKU_PACKAGE
import com.vigiamovil.data.ShizukuState
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.openSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val DOWNLOAD_PAGE = "https://github.com/RikkaApps/Shizuku/releases"

class ShizukuViewModel(private val control: DeviceControl) : ViewModel() {
    val state = control.state
    private val mutableResult = MutableStateFlow<ActionResult?>(null)
    val result = mutableResult.asStateFlow()

    fun refresh() = control.refresh()

    fun requestPermission() = control.requestPermission()

    fun grantSelf(onGranted: () -> Unit) {
        viewModelScope.launch {
            val outcome = control.grantSelf()
            mutableResult.value = outcome
            if (outcome == ActionResult.Done) onGranted()
        }
    }
}

@Composable
fun ShizukuScreen(viewModel: ShizukuViewModel, grants: Grants, onBack: () -> Unit, onGranted: () -> Unit) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val result by viewModel.result.collectAsStateWithLifecycle()
    // Al volver de Shizuku o de Ajustes puede haber cambiado.
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    ScreenList(title = stringResource(R.string.title_shizuku), onBack = onBack) {
        item(key = "what") { Text(stringResource(R.string.shizuku_what)) }
        item(key = "status") {
            SectionCard(stringResource(state.titleRes), R.drawable.ic_key, warning = state != ShizukuState.READY) {
                when (state) {
                    ShizukuState.NOT_INSTALLED -> {
                        Text(stringResource(R.string.shizuku_install_steps))
                        Button(onClick = { openPage(context) }) {
                            Text(stringResource(R.string.shizuku_download))
                        }
                    }

                    ShizukuState.NOT_RUNNING -> {
                        Text(stringResource(R.string.shizuku_start_steps))
                        Button(onClick = { openShizuku(context) }) {
                            Text(stringResource(R.string.shizuku_open))
                        }
                        OutlinedButton(
                            onClick = { openSettings(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                        ) { Text(stringResource(R.string.shizuku_developer_options)) }
                    }

                    ShizukuState.NEEDS_PERMISSION ->
                        Button(onClick = viewModel::requestPermission) {
                            Text(stringResource(R.string.shizuku_allow))
                        }

                    ShizukuState.DENIED -> {
                        Text(stringResource(R.string.shizuku_denied_steps))
                        Button(onClick = { openShizuku(context) }) {
                            Text(stringResource(R.string.shizuku_open))
                        }
                    }

                    ShizukuState.READY -> Text(stringResource(R.string.shizuku_ready_text))
                }
            }
        }
        if (state == ShizukuState.READY) {
            item(key = "self") {
                SectionCard(stringResource(R.string.shizuku_self_title), R.drawable.ic_shield) {
                    if (grants.complete) {
                        Text(stringResource(R.string.permissions_ok))
                    } else {
                        Text(stringResource(R.string.shizuku_self_text))
                        Button(onClick = { viewModel.grantSelf(onGranted) }) {
                            Text(stringResource(R.string.shizuku_self_button))
                        }
                    }
                    val failed = result as? ActionResult.Failed
                    if (failed != null) {
                        Text(
                            stringResource(R.string.action_failed, failed.answer.orEmpty()),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        item(key = "note") { Note(stringResource(R.string.shizuku_cost)) }
    }
}

private val ShizukuState.titleRes: Int
    get() = when (this) {
        ShizukuState.NOT_INSTALLED -> R.string.shizuku_not_installed
        ShizukuState.NOT_RUNNING -> R.string.shizuku_not_running
        ShizukuState.NEEDS_PERMISSION -> R.string.shizuku_needs_permission
        ShizukuState.DENIED -> R.string.shizuku_denied
        ShizukuState.READY -> R.string.shizuku_ready
    }

private fun openShizuku(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    if (intent != null) start(context, intent)
}

/** La abre el navegador: Vigía no usa internet. */
private fun openPage(context: Context) = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(DOWNLOAD_PAGE)))

private fun start(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.settings_unavailable, Toast.LENGTH_SHORT).show()
    }
}
