package com.vigiamovil.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.R
import com.vigiamovil.core.backup.BackupProblem
import com.vigiamovil.core.backup.MIN_PASSWORD_LENGTH
import com.vigiamovil.core.backup.PasswordIssue
import com.vigiamovil.core.backup.RecordCounts
import com.vigiamovil.core.backup.newPasswordIssue
import com.vigiamovil.data.BackupResult
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.ScreenList
import com.vigiamovil.ui.common.SectionCard
import com.vigiamovil.ui.common.load
import com.vigiamovil.ui.common.rememberFormats
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BackupMode { EXPORT, RESTORE }

/** Un archivo ya elegido al que solo le falta la contraseña. */
data class PendingFile(val mode: BackupMode, val uri: String, val name: String? = null)

data class BackupState(
    val pending: PendingFile? = null,
    /** Lo que se está haciendo ahora, si algo. */
    val working: BackupMode? = null,
    /** Cómo acabó lo último, si terminó. */
    val result: BackupResult? = null,
    /** Lo último que falló al leer o escribir. */
    val failed: BackupMode? = null,
)

private const val SAVED_MODE = "mode"
private const val SAVED_URI = "uri"

/** Solo lo que da el selector del sistema: una ruta de archivo podría ser la propia base de datos. */
private fun isPickerUri(uri: String) = uri.startsWith("content://")

/**
 * Primero se elige el archivo y después se pide la contraseña: así ninguna contraseña tiene que esperar
 * mientras está el selector. Del archivo elegido se acuerda [saved] aunque Android cierre la app.
 */
class BackupViewModel(private val repository: VigiaRepository, private val saved: SavedStateHandle) : ViewModel() {
    private val mutable = MutableStateFlow(BackupState(pending = savedFile()))
    val state = mutable.asStateFlow()

    init {
        mutable.value.pending?.let { readName(it.uri) }
    }

    private fun savedFile(): PendingFile? {
        val mode = BackupMode.entries.find { it.name == saved.get<String>(SAVED_MODE) } ?: return null
        val uri = saved.get<String>(SAVED_URI)?.takeIf(::isPickerUri) ?: return null
        return PendingFile(mode, uri)
    }

    private fun readName(uri: String) {
        viewModelScope.launch {
            val name = (load { repository.fileName(uri) } as? Load.Ready)?.value
            mutable.update {
                if (it.pending?.uri == uri) it.copy(pending = it.pending.copy(name = name)) else it
            }
        }
    }

    private fun show(next: BackupState) {
        saved[SAVED_MODE] = next.pending?.mode?.name
        saved[SAVED_URI] = next.pending?.uri
        mutable.value = next
    }

    fun choose(mode: BackupMode, uri: String) {
        if (mutable.value.working != null || !isPickerUri(uri)) return
        show(BackupState(pending = PendingFile(mode, uri)))
        readName(uri)
    }

    fun cancel() {
        val current = mutable.value
        val pending = current.pending ?: return
        if (current.working != null) return
        show(BackupState())
        if (pending.mode == BackupMode.EXPORT) viewModelScope.launch { repository.discardEmptyFile(pending.uri) }
    }

    /** Hace la copia o la restauración del archivo elegido. [password] queda borrada. */
    fun submit(password: CharArray) {
        val current = mutable.value
        val pending = current.pending
        if (pending == null || current.working != null) {
            password.fill('\u0000')
            return
        }
        show(BackupState(pending = pending, working = pending.mode))
        viewModelScope.launch {
            val done = try {
                load {
                    when (pending.mode) {
                        BackupMode.EXPORT -> repository.exportHistory(pending.uri, password)
                        BackupMode.RESTORE -> repository.restoreHistory(pending.uri, password)
                    }
                }
            } finally {
                password.fill('\u0000')
            }
            show(
                if (done is Load.Ready) {
                    // Con la contraseña mal escrita no hay que volver a elegir el archivo.
                    val retry = done.value == BackupResult.Rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
                    BackupState(pending = mutable.value.pending.takeIf { retry }, result = done.value)
                } else {
                    BackupState(failed = pending.mode)
                },
            )
        }
    }
}

@Composable
fun BackupScreen(viewModel: BackupViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Fuera de la lista: tienen que existir cuando el selector responda, aunque la actividad sea otra.
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> if (uri != null) viewModel.choose(BackupMode.EXPORT, uri.toString()) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.choose(BackupMode.RESTORE, uri.toString())
    }
    // Con `remember` y no `rememberSaveable`: la contraseña no se guarda en ningún sitio.
    val password = remember(state.pending, state.working) { TextFieldState() }
    val repeated = remember(state.pending, state.working) { TextFieldState() }

    // Salir con "atrás" es cancelar: el selector ya creó el archivo y no debe quedar vacío.
    val leave = {
        viewModel.cancel()
        onBack()
    }
    BackHandler(enabled = state.pending != null && state.working == null, onBack = leave)

    // El teclado no puede tapar los campos.
    ScreenList(title = stringResource(R.string.title_backup), modifier = Modifier.imePadding(), onBack = leave) {
        val working = state.working
        val pending = state.pending
        state.result?.let { item(key = "result") { ResultCard(it) } }
        state.failed?.let { item(key = "failed") { FailedCard(it) } }
        when {
            working != null -> item(key = "working") { WorkingCard(working) }
            pending != null -> item(key = "password") {
                PasswordCard(pending, password, repeated, viewModel::cancel) {
                    val text = password.text
                    val chars = CharArray(text.length) { text[it] }
                    password.clearText()
                    repeated.clearText()
                    viewModel.submit(chars)
                }
            }
            else -> {
                item(key = "export") {
                    SectionCard(stringResource(R.string.backup_export), R.drawable.ic_files) {
                        Text(stringResource(R.string.backup_export_text))
                        Note(stringResource(R.string.backup_no_automatic))
                        Note(stringResource(R.string.backup_cloud))
                        Button(onClick = { create.launch("vigia-${LocalDate.now()}.vigia") }) {
                            Text(stringResource(R.string.backup_export_choose))
                        }
                    }
                }
                item(key = "restore") {
                    SectionCard(stringResource(R.string.backup_restore), R.drawable.ic_refresh) {
                        Text(stringResource(R.string.backup_restore_text))
                        Note(stringResource(R.string.backup_other_phone))
                        // Android no conoce la extensión: hay que dejar elegir cualquier archivo.
                        Button(onClick = { open.launch(arrayOf("*/*")) }) {
                            Text(stringResource(R.string.backup_restore_choose))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordCard(
    file: PendingFile,
    password: TextFieldState,
    repeated: TextFieldState,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
) {
    val export = file.mode == BackupMode.EXPORT
    val issue = if (export) newPasswordIssue(password.text, repeated.text) else null
    val different = issue == PasswordIssue.DIFFERENT && repeated.text.isNotEmpty()
    SectionCard(
        stringResource(if (export) R.string.backup_new_password else R.string.backup_password_title),
        R.drawable.ic_key,
    ) {
        file.name?.let { Text(stringResource(R.string.backup_file, it)) }
        if (export) {
            Text(stringResource(R.string.backup_pending))
            Text(stringResource(R.string.backup_password_warning))
        }
        OutlinedSecureTextField(
            state = password,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.backup_password)) },
            supportingText = if (export) {
                { Text(stringResource(R.string.backup_password_minimum, MIN_PASSWORD_LENGTH)) }
            } else {
                null
            },
        )
        if (export) {
            OutlinedSecureTextField(
                state = repeated,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.backup_password_repeat)) },
                isError = different,
                supportingText = if (different) {
                    { Text(stringResource(R.string.backup_password_different)) }
                } else {
                    null
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onSubmit, enabled = if (export) issue == null else password.text.isNotEmpty()) {
                Text(stringResource(if (export) R.string.backup_export_run else R.string.backup_restore_run))
            }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun WorkingCard(mode: BackupMode) {
    val title = if (mode == BackupMode.EXPORT) R.string.backup_exporting else R.string.backup_restoring
    SectionCard(stringResource(title), R.drawable.ic_key, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator()
            Text(stringResource(R.string.backup_wait), Modifier.weight(1f))
        }
    }
}

@Composable
private fun ResultCard(result: BackupResult) {
    val announced = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (result) {
        is BackupResult.Exported ->
            SectionCard(stringResource(R.string.backup_saved), R.drawable.ic_check, announced) {
                Text(pluralStringResource(R.plurals.backup_records, result.counts.total, result.counts.total))
                Note(countsText(result.counts))
                Note(stringResource(R.string.backup_saved_on, rememberFormats().dateTime(result.createdMillis)))
            }

        is BackupResult.Restored -> {
            val added = result.added.total
            val leftOut = result.outsideRetention + result.discarded
            // Si todo se quedó fuera, no es una restauración que haya salido bien.
            val nothing = added == 0 && result.alreadyThere == 0 && leftOut > 0
            SectionCard(
                stringResource(if (nothing) R.string.backup_not_restored else R.string.backup_restored),
                if (nothing) R.drawable.ic_warning else R.drawable.ic_check,
                announced,
                warning = nothing,
            ) {
                if (added == 0) {
                    if (leftOut == 0) Text(stringResource(R.string.backup_nothing_added))
                } else {
                    Text(pluralStringResource(R.plurals.backup_added, added, added))
                    Note(countsText(result.added))
                }
                if (result.alreadyThere > 0) {
                    Text(
                        pluralStringResource(R.plurals.backup_already, result.alreadyThere, result.alreadyThere),
                    )
                }
                val outside = result.outsideRetention
                if (outside > 0) Text(pluralStringResource(R.plurals.backup_outside, outside, outside))
                val discarded = result.discarded
                if (discarded > 0) Text(pluralStringResource(R.plurals.backup_discarded, discarded, discarded))
                val made = Instant.ofEpochMilli(result.createdMillis).atZone(ZoneId.systemDefault()).toLocalDate()
                Note(stringResource(R.string.backup_made, rememberFormats().date(made)))
            }
        }

        is BackupResult.Rejected ->
            SectionCard(stringResource(R.string.backup_not_restored), R.drawable.ic_warning, announced, warning = true) {
                Text(
                    stringResource(
                        when (result.problem) {
                            BackupProblem.NOT_A_BACKUP -> R.string.backup_not_a_copy
                            BackupProblem.UNSUPPORTED_VERSION -> R.string.backup_unknown_version
                            BackupProblem.TOO_LARGE -> R.string.backup_too_large
                            BackupProblem.WRONG_PASSWORD_OR_DAMAGED -> R.string.backup_wrong_password
                        },
                    ),
                )
            }
    }
}

@Composable
private fun FailedCard(mode: BackupMode) {
    val export = mode == BackupMode.EXPORT
    SectionCard(
        stringResource(if (export) R.string.backup_not_saved else R.string.backup_not_restored),
        R.drawable.ic_warning,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        warning = true,
    ) {
        Text(stringResource(if (export) R.string.backup_export_failed else R.string.backup_restore_failed))
    }
}

@Composable
private fun countsText(counts: RecordCounts): String = stringResource(
    R.string.backup_counts,
    counts.accesses,
    counts.alerts,
    counts.deviceReadings,
    counts.appSamples,
)
