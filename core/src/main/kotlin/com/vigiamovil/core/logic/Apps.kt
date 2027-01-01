package com.vigiamovil.core.logic

import com.vigiamovil.core.model.ProcessMemory
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.SensitiveResource.BODY_SENSORS
import com.vigiamovil.core.model.SensitiveResource.CALENDAR
import com.vigiamovil.core.model.SensitiveResource.CALL_LOG
import com.vigiamovil.core.model.SensitiveResource.CAMERA
import com.vigiamovil.core.model.SensitiveResource.CONTACTS
import com.vigiamovil.core.model.SensitiveResource.FILES
import com.vigiamovil.core.model.SensitiveResource.LOCATION
import com.vigiamovil.core.model.SensitiveResource.MICROPHONE
import com.vigiamovil.core.model.SensitiveResource.PHOTOS_VIDEOS
import com.vigiamovil.core.model.SensitiveResource.SMS

/** Permisos de Android que dan acceso a cada recurso. El portapapeles no tiene ninguno. */
private val RESOURCE_OF_PERMISSION: Map<String, SensitiveResource> = listOf(
    CAMERA to listOf("CAMERA"),
    MICROPHONE to listOf("RECORD_AUDIO"),
    LOCATION to listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"),
    PHOTOS_VIDEOS to listOf("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_VISUAL_USER_SELECTED"),
    FILES to listOf("READ_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_MEDIA_AUDIO"),
    CONTACTS to listOf("READ_CONTACTS"),
    CALL_LOG to listOf("READ_CALL_LOG"),
    SMS to listOf("READ_SMS", "RECEIVE_SMS"),
    CALENDAR to listOf("READ_CALENDAR"),
    BODY_SENSORS to listOf("BODY_SENSORS", "ACTIVITY_RECOGNITION"),
).flatMap { (resource, names) -> names.map { "android.permission.$it" to resource } }.toMap()

/** Los permisos que interesan para saber a qué recursos llega una app. */
val resourcePermissions: Set<String> get() = RESOURCE_OF_PERMISSION.keys

/** Recursos a los que llega una app con los permisos [granted]. */
fun resourcesFromPermissions(granted: Set<String>): Set<SensitiveResource> =
    granted.mapNotNullTo(mutableSetOf()) { RESOURCE_OF_PERMISSION[it] }

/** Paquete con el que se muestra un UID compartido: "android" y, si no está, el de nombre más corto. */
fun mainPackage(packages: Collection<String>): String? =
    packages.minWithOrNull(compareBy<String>({ it != "android" }, { it.length }).thenBy { it })

/** `true` si el UID es de una app (o de un proceso aislado suyo), de cualquier usuario; no del sistema. */
fun isAppUid(uid: Int): Boolean = uid % 100_000 >= 10_000

/** Memoria de todos los procesos de un UID. */
data class UidMemory(val pssBytes: Long, val rssBytes: Long)

/**
 * Suma por UID la memoria de sus procesos, contando cada uno una vez. Android ya anota los aislados con el UID de
 * la app que los pidió; nada se atribuye por el nombre del proceso, que lo elige cada app.
 */
fun memoryByUid(processes: List<ProcessMemory>): Map<Int, UidMemory> =
    processes
        .distinctBy { it.processName to it.uid }
        .groupBy { it.uid }
        .mapValues { (_, same) -> UidMemory(same.sumOf { it.pssBytes }, same.sumOf { it.rssBytes }) }

/**
 * Paquetes que ya no cuentan como "app nueva". La primera vez, todos los instalados; después, los que
 * ya contaban y siguen instalados más los que ya tienen algún recurso sensible. Así una app recién
 * instalada, que aún no tiene permisos, se avisa cuando los reciba.
 */
fun knownPackages(before: Set<String>?, now: Map<String, Set<SensitiveResource>>): Set<String> =
    if (before == null) {
        now.keys.toSet()
    } else {
        now.entries.filter { it.key in before || it.value.isNotEmpty() }.mapTo(mutableSetOf()) { it.key }
    }

/** El paquete con que se muestra cada UID de [uidByPackage] (ver [mainPackage]). */
fun mainPackageByUid(uidByPackage: Map<String, Int>): Map<Int, String> =
    uidByPackage.entries
        .groupBy({ it.value }, { it.key })
        .mapValues { (_, packages) -> checkNotNull(mainPackage(packages)) }

/**
 * De un valor que Android mide por UID, el de cada paquete. Con identidad compartida es el de todo el grupo y
 * se anota solo al paquete principal: repetido en cada uno parecería gastado varias veces.
 */
fun valuesByPackage(byUid: Map<Int, Long>, uidByPackage: Map<String, Int>): Map<String, Long> =
    mainPackageByUid(uidByPackage).mapNotNull { (uid, packageName) -> byUid[uid]?.let { packageName to it } }.toMap()
