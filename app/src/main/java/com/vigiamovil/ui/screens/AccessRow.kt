package com.vigiamovil.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vigiamovil.R
import com.vigiamovil.core.model.AccessGroup
import com.vigiamovil.ui.common.AppIcon
import com.vigiamovil.ui.common.Note
import com.vigiamovil.ui.common.Tag
import com.vigiamovil.ui.common.iconRes
import com.vigiamovil.ui.common.labelRes
import com.vigiamovil.ui.common.rememberAppLabel
import com.vigiamovil.ui.common.rememberFormats

/**
 * Los accesos de un día a un recurso. Con [appLabel] se muestra la app; sin él (dentro del detalle de
 * una app) el título es el recurso. [lastKnownOnly] y [serviceCount] son los de [TimelineRow.Access].
 */
@Composable
fun AccessRow(
    group: AccessGroup,
    appLabel: String?,
    lastKnownOnly: Boolean,
    serviceCount: Int,
    onClick: (() -> Unit)? = null,
) {
    val formats = rememberFormats()
    val resource = stringResource(group.resource.labelRes)
    // Un intento rechazado no es un acceso: no entra en la cuenta.
    val happened = group.count - group.rejectedCount
    val count = when {
        happened == 0 -> pluralStringResource(R.plurals.rejected_attempts, group.rejectedCount, group.rejectedCount)
        !lastKnownOnly -> pluralStringResource(R.plurals.records, happened, happened)
        happened == 1 -> stringResource(R.string.last_known)
        else -> pluralStringResource(R.plurals.at_least_records, happened, happened)
    }
    val first = formats.time(group.firstMillis)
    val last = formats.time(group.lastMillis)
    val times = if (first == last) last else stringResource(R.string.time_range, first, last)

    var modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
    modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier.semantics(true) {}

    Row(
        modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (appLabel != null) {
            AppIcon(group.packageName)
        } else {
            Icon(painterResource(group.resource.iconRes), contentDescription = null)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                appLabel ?: resource,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // El nombre lo elige la propia app: el paquete dice de verdad cuál es.
            if (appLabel != null && appLabel != group.packageName) Note(group.packageName)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (appLabel != null) {
                    Icon(painterResource(group.resource.iconRes), null, Modifier.size(16.dp))
                }
                Text(
                    if (appLabel != null) stringResource(R.string.joined, resource, count) else count,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(times, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (group.backgroundCount > 0) {
                    Tag(
                        if (group.backgroundCount == happened) {
                            stringResource(R.string.background)
                        } else {
                            stringResource(R.string.background_some, group.backgroundCount)
                        },
                        warning = true,
                    )
                }
                if (serviceCount > 0) {
                    Tag(
                        if (serviceCount == happened) {
                            stringResource(R.string.with_service)
                        } else {
                            stringResource(R.string.with_service_some, serviceCount)
                        },
                    )
                }
                if (group.rejectedCount > 0 && happened > 0) {
                    Tag(pluralStringResource(R.plurals.rejected_attempts, group.rejectedCount, group.rejectedCount))
                }
                group.proxyPackages.forEach { proxy ->
                    Tag(stringResource(R.string.through, rememberAppLabel(proxy)))
                }
            }
        }
    }
}

/** Un hueco del historial, bien visible para que no parezca que no pasó nada. */
@Composable
fun GapRow(range: LongRange) {
    val formats = rememberFormats()
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(12.dp).semantics(true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_warning), contentDescription = null)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.gap_title, formats.dateTime(range.first), formats.dateTime(range.last)),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(stringResource(R.string.gap_text), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
