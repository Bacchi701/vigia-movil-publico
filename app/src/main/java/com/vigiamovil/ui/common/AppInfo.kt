package com.vigiamovil.ui.common

import android.content.pm.PackageManager
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.vigiamovil.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Iconos y nombres de apps: se leen solo al ir a verlos y se guardan en una memoria acotada. */
private object AppCache {
    val icons = object : LruCache<String, ImageBitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    val labels = LruCache<String, String>(300)
}

/** Decorativo: el nombre de la app va siempre al lado. */
@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val packageManager = LocalContext.current.packageManager
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val key = "$packageName:$pixels"
    val icon by produceState(AppCache.icons.get(key), key) {
        value = AppCache.icons.get(key) ?: withContext(Dispatchers.IO) {
            runCatching { packageManager.getApplicationIcon(packageName).toBitmap(pixels, pixels).asImageBitmap() }
                .getOrNull()
                ?.also { AppCache.icons.put(key, it) }
        }
    }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = modifier.size(size))
    } else {
        Icon(
            painterResource(R.drawable.ic_apps),
            contentDescription = null,
            modifier = modifier.size(size),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** El nombre visible de una app; si ya no está instalada, el nombre del paquete. */
@Composable
fun rememberAppLabel(packageName: String): String {
    val packageManager = LocalContext.current.packageManager
    val label by produceState(AppCache.labels.get(packageName) ?: packageName, packageName) {
        value = AppCache.labels.get(packageName) ?: withContext(Dispatchers.IO) {
            runCatching {
                packageManager.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                    .loadLabel(packageManager)
                    .toString()
                    .also { AppCache.labels.put(packageName, it) }
            }.getOrDefault(packageName)
        }
    }
    return label
}
