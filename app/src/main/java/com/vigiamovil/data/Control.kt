package com.vigiamovil.data

import com.vigiamovil.core.control.ControlBlock
import com.vigiamovil.core.control.CpuSample
import com.vigiamovil.core.control.Socket
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource
import kotlinx.coroutines.flow.StateFlow

enum class ShizukuState {
    /** La app Shizuku no está en el teléfono. */
    NOT_INSTALLED,

    /** Está instalada pero su servicio no corre: hay que iniciarlo (también tras reiniciar). */
    NOT_RUNNING,

    /** Corre y falta que dé permiso a Vigía. */
    NEEDS_PERMISSION,

    /** Se le negó el permiso y pidió no volver a preguntar: se cambia dentro de Shizuku. */
    DENIED,
    READY,
}

/** Cómo quedó una orden. */
sealed interface ActionResult {
    data object Done : ActionResult

    /** [answer] es lo que respondió el teléfono, si respondió algo. */
    data class Failed(val answer: String?) : ActionResult
}

/** Un permiso sensible que la app tiene y que se le puede quitar. */
data class RevocableResource(val resource: SensitiveResource, val permissions: List<String>)

/** Algo que cerrar la app desactiva y luego hay que volver a activar en Ajustes. */
enum class StopWarning { ACCESSIBILITY, KEYBOARD, ASSISTANT }

/** Lo que se puede hacer con una app. */
data class AppControls(
    val stopWarnings: Set<StopWarning>,
    val revocable: List<RevocableResource>,
    /** Si no puede trabajar en segundo plano; `null` si no se pudo saber. */
    val restricted: Boolean?,
)

/** Lo que solo se puede hacer con los permisos de consola que presta Shizuku. */
interface DeviceControl {
    val state: StateFlow<ShizukuState>

    /** Vuelve a mirar en qué estado está, por ejemplo al regresar a la pantalla. */
    fun refresh()

    fun requestPermission()

    /** Por qué no se actúa sobre una app; `null` si se puede. */
    fun block(packageName: String): ControlBlock?

    /** Vigía dejó de estar a la vista o volvió: fuera de la vista no queda ningún proceso de consola. */
    fun setVisible(visible: Boolean)

    suspend fun controls(packageName: String): AppControls

    suspend fun forceStop(packageName: String): ActionResult

    suspend fun revoke(packageName: String, resource: RevocableResource): ActionResult

    suspend fun setRestricted(packageName: String, restricted: Boolean): ActionResult

    /** Se da a sí misma los permisos que antes se daban desde el PC. */
    suspend fun grantSelf(): ActionResult

    suspend fun sockets(): Reading<List<Socket>>

    suspend fun cpuSample(): Reading<CpuSample>
}
