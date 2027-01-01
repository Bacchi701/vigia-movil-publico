package com.vigiamovil.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vigiamovil.R
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason

/** Barra de título y, debajo, una lista. [pinned] queda fijo entre las dos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenList(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    pinned: @Composable ColumnScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { if (onBack != null) IconAction(R.drawable.ic_back, R.string.back, onBack) },
            actions = actions,
        )
        pinned()
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
fun IconAction(@DrawableRes icon: Int, @StringRes description: Int, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = stringResource(description))
    }
}

@Composable
fun RefreshAction(onClick: () -> Unit, enabled: Boolean = true) =
    IconAction(R.drawable.ic_refresh, R.string.refresh, onClick, enabled)

/** Pone en la lista "cargando", el error con "Reintentar" o lo que dibuje [content] con el dato. */
fun <T> LazyListScope.loadItems(
    state: Load<T>,
    key: String,
    onRetry: () -> Unit,
    content: LazyListScope.(T) -> Unit,
) {
    when (state) {
        Load.Loading -> item(key = "$key:loading") { LoadingState() }
        Load.Failed -> item(key = "$key:failed") { ErrorState(onRetry) }
        is Load.Ready -> content(state.value)
    }
}

/** Lo mismo que [loadItems], dentro de una tarjeta. */
@Composable
fun <T> LoadContent(state: Load<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (state) {
        Load.Loading -> LoadingState()
        Load.Failed -> ErrorState(onRetry)
        is Load.Ready -> content(state.value)
    }
}

@Composable
fun LoadingState() {
    val description = stringResource(R.string.loading)
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = description })
    }
}

@Composable
fun ErrorState(onRetry: () -> Unit) {
    MessageState(
        icon = R.drawable.ic_warning,
        title = stringResource(R.string.error_title),
        action = stringResource(R.string.retry),
        onAction = onRetry,
    )
}

/** Un mensaje centrado para "no hay nada" o "no se pudo". */
@Composable
fun MessageState(
    @DrawableRes icon: Int,
    title: String,
    text: String? = null,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (text != null) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}

/** Tarjeta con título. Con [onClick] toda la tarjeta se puede tocar. */
@Composable
fun SectionCard(
    title: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    warning: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = if (warning) {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
    } else {
        CardDefaults.cardColors()
    }
    val body: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(icon), contentDescription = null)
                Text(
                    title,
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (onClick != null) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null)
            }
            content()
        }
    }
    if (onClick == null) {
        Card(modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    } else {
        Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, content = body)
    }
}

/** La tarjeta destacada cuando faltan los permisos que se dan desde el PC. */
@Composable
fun MissingPermissionsCard(onClick: () -> Unit) {
    SectionCard(stringResource(R.string.missing_title), R.drawable.ic_key, onClick = onClick, warning = true) {
        Text(stringResource(R.string.missing_text))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** Explicación en letra pequeña. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Etiqueta corta, como "En segundo plano". */
@Composable
fun Tag(text: String, warning: Boolean = false) {
    Surface(
        color = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (warning) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        },
        shape = MaterialTheme.shapes.small,
    ) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

/** Nombre del dato arriba y valor debajo: aguanta letras grandes. */
@Composable
fun InfoRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Note(label)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/**
 * El dato formateado o "No disponible" con su motivo. [failedText] sustituye el texto del motivo
 * "fallo" cuando ahí puede querer decir algo más concreto.
 */
@Composable
fun <T> ReadingRow(label: String, reading: Reading<T>, failedText: String? = null, format: @Composable (T) -> String) {
    InfoRow(
        label,
        when (reading) {
            is Reading.Available -> format(reading.value)
            is Reading.Unavailable ->
                failedText.takeIf { reading.reason == UnavailableReason.FAILED } ?: unavailableText(reading)
        },
    )
}

@Composable
fun unavailableText(reading: Reading.Unavailable): String =
    stringResource(R.string.unavailable, stringResource(reading.reason.textRes))

/** "Ver los N" y "Ver menos" de una lista recortada. */
@Composable
fun ShowAll(total: Int, expanded: Boolean, onToggle: () -> Unit) {
    TextButton(onClick = onToggle) {
        Text(if (expanded) stringResource(R.string.show_less) else pluralStringResource(R.plurals.show_all, total, total))
    }
}

/** El total y cuánto fue por cada red. */
@Composable
fun usageText(usage: DataUsage): String {
    val formats = rememberFormats()
    return stringResource(
        R.string.data_split,
        formats.bytes(usage.totalBytes),
        formats.bytes(usage.wifiBytes),
        formats.bytes(usage.mobileBytes),
    )
}

/** Opciones excluyentes que bajan de línea si no caben. */
@Composable
fun <T> Choices(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(selected = option == selected, onClick = { onSelect(option) }, label = { Text(label(option)) })
        }
    }
}

@Composable
fun SwitchRow(text: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            Note(detail)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Abre una pantalla de Ajustes; si el teléfono no la tiene, lo dice. */
fun openSettings(context: Context, action: String, packageName: String? = null) {
    val intent = Intent(action)
    if (packageName != null) {
        if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        } else {
            intent.data = Uri.fromParts("package", packageName, null)
        }
    }
    startOrExplain(context, intent, R.string.settings_unavailable)
}

/** Pide a Android que desinstale la app: es Android quien pregunta antes de hacer nada. */
fun askToUninstall(context: Context, packageName: String) {
    val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
    startOrExplain(context, intent, R.string.uninstall_unavailable)
}

private fun startOrExplain(context: Context, intent: Intent, @StringRes failed: Int) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, failed, Toast.LENGTH_SHORT).show()
    }
}
