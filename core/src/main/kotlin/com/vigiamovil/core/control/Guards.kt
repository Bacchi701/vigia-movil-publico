package com.vigiamovil.core.control

import com.vigiamovil.core.model.SensitiveResource

/** Por qué Vigía no cierra, restringe ni quita permisos a una app. */
enum class ControlBlock { VIGIA, SHIZUKU, SYSTEM, VPN }

private const val VIGIA = "com.vigiamovil"

/**
 * `null` si se puede actuar. Vigía se protege en todas sus variantes (la de uso y las de prueba), y una VPN no
 * se toca para no dejar el teléfono sin su VPN.
 */
fun controlBlock(packageName: String, shizukuPackage: String, isSystem: Boolean, isVpn: Boolean): ControlBlock? =
    when {
        packageName == VIGIA || packageName.startsWith("$VIGIA.") -> ControlBlock.VIGIA
        packageName == shizukuPackage -> ControlBlock.SHIZUKU
        isSystem -> ControlBlock.SYSTEM
        isVpn -> ControlBlock.VPN
        else -> null
    }

/** Poner una restricción sigue [controlBlock]; quitarla no resta protección, así que en una VPN se puede. */
fun allowsRestriction(block: ControlBlock?, restricted: Boolean): Boolean =
    block == null || (block == ControlBlock.VPN && !restricted)

private const val ALL_FILES = "android.permission.MANAGE_EXTERNAL_STORAGE"

/** Los de almacenamiento, que también abren las fotos: en apps antiguas y con "todos los archivos". */
private val STORAGE = listOf(
    "android.permission.READ_EXTERNAL_STORAGE",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    ALL_FILES,
)

/**
 * Todos los permisos de ejecución de los grupos de Android que dan acceso a cada recurso. Quitar solo el de
 * lectura no sirve: con otro del mismo grupo concedido, Android vuelve a darlo sin preguntar.
 */
private val GROUPS: Map<SensitiveResource, List<String>> = mapOf(
    SensitiveResource.CAMERA to listOf("CAMERA"),
    SensitiveResource.MICROPHONE to listOf("RECORD_AUDIO"),
    // La de segundo plano va primero.
    SensitiveResource.LOCATION to
        listOf("ACCESS_BACKGROUND_LOCATION", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION"),
    SensitiveResource.PHOTOS_VIDEOS to listOf(
        "READ_MEDIA_IMAGES",
        "READ_MEDIA_VIDEO",
        "READ_MEDIA_VISUAL_USER_SELECTED",
        "ACCESS_MEDIA_LOCATION",
    ),
    SensitiveResource.FILES to listOf(
        "READ_EXTERNAL_STORAGE",
        "WRITE_EXTERNAL_STORAGE",
        "MANAGE_EXTERNAL_STORAGE",
        "READ_MEDIA_AUDIO",
    ),
    SensitiveResource.CONTACTS to listOf("READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS"),
    SensitiveResource.CALL_LOG to listOf("READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS"),
    SensitiveResource.SMS to listOf("READ_SMS", "RECEIVE_SMS", "SEND_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH"),
    SensitiveResource.CALENDAR to listOf("READ_CALENDAR", "WRITE_CALENDAR"),
    SensitiveResource.BODY_SENSORS to
        listOf("BODY_SENSORS_BACKGROUND", "BODY_SENSORS", "ACTIVITY_RECOGNITION"),
).mapValues { (_, names) -> names.map { "android.permission.$it" } }

/**
 * De los permisos concedidos, los que hay que quitar para cortar cada recurso, en orden. [granted] incluye
 * `MANAGE_EXTERNAL_STORAGE` si la app tiene el acceso a todos los archivos.
 */
fun revocablePermissions(granted: Set<String>): Map<SensitiveResource, List<String>> =
    GROUPS.mapValues { (resource, group) ->
        val own = group.filter(granted::contains)
        if (resource == SensitiveResource.PHOTOS_VIDEOS && own.isNotEmpty()) {
            own + STORAGE.filter(granted::contains)
        } else {
            own
        }
    }.filterValues { it.isNotEmpty() }

/** Si quitar [permissions] como fotos y videos se lleva también el acceso a los archivos. */
fun alsoRemovesFiles(resource: SensitiveResource, permissions: List<String>): Boolean =
    resource == SensitiveResource.PHOTOS_VIDEOS && permissions.any(STORAGE::contains)
