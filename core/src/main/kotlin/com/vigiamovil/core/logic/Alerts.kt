package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.ProtectionState
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.time.ZoneId

private const val DAY_MILLIS = 86_400_000L

private val WATCHED_IN_BACKGROUND =
    setOf(SensitiveResource.CAMERA, SensitiveResource.MICROPHONE, SensitiveResource.LOCATION)

/** Los permisos que, al recibirlos una app que ya estaba, dan aviso. */
private val WATCHED_WHEN_GAINED = setOf(SensitiveResource.CAMERA, SensitiveResource.MICROPHONE)

/**
 * De los accesos recién guardados, los que pueden avisar: los posteriores a la recolección anterior,
 * con el minuto de margen que redondea la línea de tiempo. En la primera recolección, ninguno, para no
 * avisar de golpe de todo lo que ya había pasado.
 */
fun eventsSince(events: List<AccessEvent>, previousCollectionMillis: Long?): List<AccessEvent> {
    if (previousCollectionMillis == null) return emptyList()
    return events.filter { it.timeMillis >= previousCollectionMillis - 60_000 }
}

/**
 * Cámara, micrófono o ubicación usados en segundo plano por apps que no son del sistema: una alerta
 * por app, recurso y día, con la hora del acceso más reciente. `detail` es el nombre del recurso.
 */
fun backgroundAlerts(events: List<AccessEvent>, isSystem: (String) -> Boolean, zone: ZoneId): List<Alert> =
    events
        .filter {
            !it.rejected && it.visibility == Visibility.BACKGROUND && it.resource in WATCHED_IN_BACKGROUND &&
                !isSystem(it.packageName)
        }
        .sortedByDescending { it.timeMillis }
        .map {
            val kind = AlertKind.BACKGROUND_ACCESS
            val key = backgroundKey(it.packageName, it.resource.name, epochDay(it.timeMillis, zone))
            Alert(key, kind, it.packageName, it.timeMillis, it.resource.name)
        }
        .distinctBy { it.key }

/**
 * Apps que no estaban en [before] (ver [knownPackages]) y tienen algún recurso sensible. `detail` son los
 * nombres de los recursos separados por comas. La primera vez (`before == null`) no hay alertas.
 *
 * Las que ya estaban instaladas en la lectura anterior ([installedBefore]) no son nuevas: no tenían ninguno y
 * ahora los reciben, así que el aviso es de permiso recibido. Sin ese dato, se avisan como nuevas.
 */
fun newAppAlerts(
    before: Set<String>?,
    now: Map<String, Set<SensitiveResource>>,
    timeMillis: Long,
    installedBefore: Set<String>?,
): List<Alert> {
    if (before == null) return emptyList()
    return now
        .filter { (packageName, resources) -> packageName !in before && resources.isNotEmpty() }
        .map { (packageName, resources) ->
            val detail = resources.sorted().joinToString(",") { it.name }
            // La hora va en la clave para volver a avisar si la app se reinstala.
            if (installedBefore != null && packageName in installedBefore) {
                val key = permissionKey(packageName, timeMillis)
                Alert(key, AlertKind.PERMISSION_GAINED, packageName, timeMillis, detail)
            } else {
                val key = newAppKey(packageName, timeMillis)
                Alert(key, AlertKind.NEW_APP_SENSITIVE, packageName, timeMillis, detail)
            }
        }
}

/** Lo que hay que recordar para [permissionAlerts]: un "paquete|RECURSO" por cada permiso que se vigila. */
fun watchedGrants(now: Map<String, Set<SensitiveResource>>): Set<String> =
    now.flatMapTo(mutableSetOf()) { (packageName, resources) ->
        resources.filter { it in WATCHED_WHEN_GAINED }.map { grantKey(packageName, it) }
    }

private fun grantKey(packageName: String, resource: SensitiveResource) = "$packageName|${resource.name}"

/**
 * Apps que ya se conocían ([known], ver [knownPackages]) y reciben cámara o micrófono que no tenían en
 * [before] (de [watchedGrants]): una alerta por app y lectura, con los recursos separados por comas en
 * `detail`. Sin lectura anterior no hay alertas, y de una app nueva ya avisa [newAppAlerts].
 */
fun permissionAlerts(
    known: Set<String>?,
    before: Set<String>?,
    now: Map<String, Set<SensitiveResource>>,
    timeMillis: Long,
): List<Alert> {
    if (known == null || before == null) return emptyList()
    return now.filterKeys { it in known }.mapNotNull { (packageName, resources) ->
        val gained = resources.filter { it in WATCHED_WHEN_GAINED && grantKey(packageName, it) !in before }
        if (gained.isEmpty()) return@mapNotNull null
        val detail = gained.sorted().joinToString(",") { it.name }
        val key = permissionKey(packageName, timeMillis)
        Alert(key, AlertKind.PERMISSION_GAINED, packageName, timeMillis, detail)
    }
}

/** Servicios de accesibilidad y administradores que antes no estaban. `detail` es el componente. */
fun protectionAlerts(before: ProtectionState?, now: ProtectionState, timeMillis: Long): List<Alert> {
    if (before == null) return emptyList()
    fun alerts(added: Set<String>, kind: AlertKind) = added.map { component ->
        Alert(componentKey(kind, component, timeMillis), kind, component.substringBefore('/'), timeMillis, component)
    }
    return alerts(now.accessibilityServices - before.accessibilityServices, AlertKind.NEW_ACCESSIBILITY) +
        alerts(now.deviceAdmins - before.deviceAdmins, AlertKind.NEW_DEVICE_ADMIN)
}

private fun backgroundKey(packageName: String, resource: String, day: Long) =
    "${AlertKind.BACKGROUND_ACCESS}|$packageName|$resource|$day"

private fun newAppKey(packageName: String, timeMillis: Long) =
    "${AlertKind.NEW_APP_SENSITIVE}|$packageName|$timeMillis"

private fun permissionKey(packageName: String, timeMillis: Long) =
    "${AlertKind.PERMISSION_GAINED}|$packageName|$timeMillis"

private fun componentKey(kind: AlertKind, component: String, timeMillis: Long) = "$kind|$component|$timeMillis"

/** `true` si la clave es la que Vigía habría puesto a esa alerta: en una copia puede venir cualquier texto. */
fun Alert.hasOwnKey(): Boolean {
    val name = packageName
    val what = detail
    return when (kind) {
        AlertKind.BACKGROUND_ACCESS -> {
            // El día es el local de donde se creó: puede no coincidir con el de UTC.
            val utcDay = Math.floorDiv(timeMillis, DAY_MILLIS)
            name != null && what != null && (utcDay - 1..utcDay + 1).any { key == backgroundKey(name, what, it) }
        }
        AlertKind.NEW_APP_SENSITIVE -> name != null && key == newAppKey(name, timeMillis)
        AlertKind.NEW_ACCESSIBILITY, AlertKind.NEW_DEVICE_ADMIN ->
            what != null && name == what.substringBefore('/') && key == componentKey(kind, what, timeMillis)
        AlertKind.PERMISSION_GAINED -> name != null && key == permissionKey(name, timeMillis)
    }
}
