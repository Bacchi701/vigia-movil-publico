package com.vigiamovil.data.source

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.UserHandle
import android.os.storage.StorageManager
import com.vigiamovil.data.StorageUsage
import java.io.IOException

class StorageSource(context: Context) {
    private val stats = context.getSystemService(StorageStatsManager::class.java)

    fun totalBytes(): Long = stats.getTotalBytes(StorageManager.UUID_DEFAULT)

    fun freeBytes(): Long = stats.getFreeBytes(StorageManager.UUID_DEFAULT)

    /** Lo que ocupa cada app, programa más datos. Las que no se puedan leer no salen. */
    fun bytesByPackage(apps: List<InstalledApp>): Map<String, Long> = apps.mapNotNull { app ->
        try {
            of(app).let { app.packageName to it.appBytes + it.dataBytes }
        } catch (_: PackageManager.NameNotFoundException) {
            null // Se desinstaló mientras se medía.
        } catch (_: IOException) {
            null
        }
    }.toMap()

    /** `dataBytes` ya incluye la caché. Necesita "Acceso de uso" para apps ajenas. */
    fun of(app: InstalledApp): StorageUsage {
        val used = stats.queryStatsForPackage(
            app.storageUuid,
            app.packageName,
            UserHandle.getUserHandleForUid(app.uid),
        )
        return StorageUsage(used.appBytes, used.dataBytes, used.cacheBytes)
    }
}
