package com.vigiamovil.data

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.VpnService
import android.os.IBinder
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.vigiamovil.core.control.ControlBlock
import com.vigiamovil.core.control.CpuSample
import com.vigiamovil.core.control.Socket
import com.vigiamovil.core.control.allowsRestriction
import com.vigiamovil.core.control.controlBlock
import com.vigiamovil.core.control.parseCpuSample
import com.vigiamovil.core.control.parseRestriction
import com.vigiamovil.core.control.parseSockets
import com.vigiamovil.core.control.revocablePermissions
import com.vigiamovil.core.control.selfPermissions
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.source.specialAccess
import com.vigiamovil.shizuku.ControlService
import com.vigiamovil.shizuku.IControlService
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val BIND_MILLIS = 10_000L
private const val EXIT_MILLIS = 2_000L
private const val REQUEST_CODE = 1

/** [context] es el de la aplicación. */
class ShizukuControl(private val context: Context) : DeviceControl {
    private val packageManager = context.packageManager
    private val appOps = context.getSystemService(AppOpsManager::class.java)
    private val mutable = MutableStateFlow(current())
    override val state: StateFlow<ShizukuState> = mutable.asStateFlow()

    /** Una sola conversación con el servicio a la vez, también para soltarlo. */
    private val binding = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var service: IControlService? = null
    @Volatile private var visible = true
    /** `true` desde que se pide arrancar el servicio: puede estar vivo aunque no haya contestado. */
    private var bound = false
    private var waiting: CompletableDeferred<IControlService>? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val connected = IControlService.Stub.asInterface(binder)
            service = connected
            waiting?.complete(connected)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    init {
        Shizuku.addBinderReceivedListenerSticky(::refresh)
        Shizuku.addBinderDeadListener {
            service = null
            refresh()
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
    }

    override fun refresh() {
        mutable.value = current()
    }

    private fun current(): ShizukuState = runCatching {
        when {
            !Shizuku.pingBinder() ->
                if (packageInfo(SHIZUKU_PACKAGE) == null) ShizukuState.NOT_INSTALLED else ShizukuState.NOT_RUNNING
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuState.READY
            Shizuku.shouldShowRequestPermissionRationale() -> ShizukuState.DENIED
            else -> ShizukuState.NEEDS_PERMISSION
        }
    }.getOrDefault(ShizukuState.NOT_RUNNING)

    override fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
        refresh()
    }

    override fun setVisible(visible: Boolean) {
        this.visible = visible
        // Si hay una orden en marcha, se suelta al terminar.
        if (!visible) scope.launch { binding.withLock { if (!this@ShizukuControl.visible) release() } }
    }

    override fun block(packageName: String): ControlBlock? {
        // Una app que no se puede leer se trata como del sistema: no se toca.
        val info = packageInfo(packageName)?.applicationInfo
        val isSystem = info == null || info.flags and ApplicationInfo.FLAG_SYSTEM != 0
        return controlBlock(packageName, SHIZUKU_PACKAGE, isSystem, isVpn(packageName))
    }

    private fun isVpn(packageName: String): Boolean {
        val asked = Intent(VpnService.SERVICE_INTERFACE).setPackage(packageName)
        return packageManager.queryIntentServices(asked, 0).isNotEmpty() ||
            packageInfo(packageName, PackageManager.GET_SERVICES)?.services.orEmpty()
                .any { it.permission == Manifest.permission.BIND_VPN_SERVICE }
    }

    override suspend fun controls(packageName: String): AppControls {
        val (warnings, granted) = withContext(Dispatchers.IO) { stopWarnings(packageName) to revocable(packageName) }
        val answer = call { it.readRestriction(packageName) }
        return AppControls(warnings, granted, answer?.let(::parseRestriction))
    }

    private fun stopWarnings(packageName: String): Set<StopWarning> = buildSet {
        val accessibility = Settings.Secure
            .getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .mapNotNull(ComponentName::unflattenFromString)
        if (accessibility.any { it.packageName == packageName }) add(StopWarning.ACCESSIBILITY)
        val keyboards = context.getSystemService(InputMethodManager::class.java).enabledInputMethodList
        if (keyboards.any { it.packageName == packageName }) add(StopWarning.KEYBOARD)
        // Si Android no deja leer alguno de los dos ajustes, no hay aviso por él.
        val assistants = listOf("assistant", "voice_interaction_service").mapNotNull { key ->
            runCatching { Settings.Secure.getString(context.contentResolver, key) }.getOrNull()
                ?.let(ComponentName::unflattenFromString)
        }
        if (assistants.any { it.packageName == packageName }) add(StopWarning.ASSISTANT)
    }

    override suspend fun forceStop(packageName: String): ActionResult =
        action(packageName) { it.forceStop(packageName) }

    override suspend fun revoke(packageName: String, resource: RevocableResource): ActionResult =
        action(packageName) { service ->
            // Se intentan todos, aunque alguno falle, y se cuenta el primer fallo.
            resource.permissions.mapNotNull { service.revoke(packageName, it) }.firstOrNull()
        }

    override suspend fun setRestricted(packageName: String, restricted: Boolean): ActionResult =
        if (allowsRestriction(block(packageName), restricted)) {
            result { it.restrict(packageName, restricted) }
        } else {
            ActionResult.Failed(null)
        }

    override suspend fun grantSelf(): ActionResult = result { service ->
        selfPermissions.firstNotNullOfOrNull { service.grantSelf(context.packageName, it) }
    }

    override suspend fun sockets(): Reading<List<Socket>> = read({ it.sockets() }, ::parseSockets)

    override suspend fun cpuSample(): Reading<CpuSample> = read({ it.cpuSample() }, ::parseCpuSample)

    private suspend fun <T> read(
        ask: (IControlService) -> String,
        parse: (Sequence<String>) -> Reading<T>,
    ): Reading<T> {
        if (mutable.value != ShizukuState.READY) return Reading.Unavailable(UnavailableReason.MISSING_PERMISSION)
        val text = call(ask) ?: return Reading.Unavailable(UnavailableReason.FAILED)
        return withContext(Dispatchers.Default) { parse(text.lineSequence()) }
    }

    /** La regla de "no tocar el sistema" se comprueba aquí, no solo en la pantalla. */
    private suspend fun action(packageName: String, ask: (IControlService) -> String?): ActionResult =
        if (block(packageName) == null) result(ask) else ActionResult.Failed(null)

    private suspend fun result(ask: (IControlService) -> String?): ActionResult {
        // `null` del servicio es éxito: hay que distinguirlo de no haber podido preguntar.
        val answer = call { ask(it) ?: "" } ?: return ActionResult.Failed(null)
        return if (answer.isEmpty()) ActionResult.Done else ActionResult.Failed(answer)
    }

    /** `null` si Shizuku no está listo, el servicio no arranca o la llamada falla. */
    private suspend fun <T> call(ask: (IControlService) -> T?): T? = withContext(Dispatchers.IO) {
        binding.withLock {
            try {
                connect()?.let(ask)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Shizuku se detuvo o el proceso del servicio murió: se vuelve a conectar la próxima vez.
                service = null
                refresh()
                null
            } finally {
                if (!visible) withContext(NonCancellable) { release() }
            }
        }
    }

    /** Con [binding] tomado. */
    private suspend fun connect(): IControlService? {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        refresh()
        if (!visible || mutable.value != ShizukuState.READY) return null
        val connected = CompletableDeferred<IControlService>()
        waiting = connected
        bound = true
        val started = runCatching { Shizuku.bindUserService(serviceArgs(), connection) }.isSuccess
        if (!started) return null
        return withTimeoutOrNull(BIND_MILLIS) { connected.await() }
    }

    /** Cierra el proceso de consola y espera a que muera, para no reconectar con él. Con [binding] tomado. */
    private suspend fun release() {
        if (!bound) return
        val dead = CompletableDeferred<Unit>()
        val binder = service?.asBinder()
        val watching = binder != null && runCatching { binder.linkToDeath({ dead.complete(Unit) }, 0) }.isSuccess
        val asked = runCatching { Shizuku.unbindUserService(serviceArgs(), connection, true) }.isSuccess
        service = null
        bound = false
        if (watching && asked) withTimeoutOrNull(EXIT_MILLIS) { dead.await() }
    }

    private fun serviceArgs(): Shizuku.UserServiceArgs {
        val version = packageInfo(context.packageName)?.longVersionCode?.toInt() ?: 1
        return Shizuku.UserServiceArgs(ComponentName(context.packageName, ControlService::class.java.name))
            // Sin quedarse vivo: muere cuando Android cierra Vigía.
            .daemon(false)
            .tag("control")
            .processNameSuffix("control")
            .debuggable(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            .version(version)
    }

    /** Los permisos de ejecución concedidos que dan acceso a un recurso sensible, agrupados por recurso. */
    private fun revocable(packageName: String): List<RevocableResource> {
        val info = packageInfo(packageName, PackageManager.GET_PERMISSIONS) ?: return emptyList()
        val requested = info.requestedPermissions ?: return emptyList()
        val flags = info.requestedPermissionsFlags ?: return emptyList()
        val granted = requested.indices
            .filter { flags[it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
            .map { requested[it] }
            .filterTo(mutableSetOf(), ::isRuntime)
        // "Todos los archivos" es un acceso especial: no aparece como permiso concedido.
        val allFiles = Manifest.permission.MANAGE_EXTERNAL_STORAGE
        val uid = info.applicationInfo?.uid
        val index = requested.indexOf(allFiles)
        if (uid != null && index >= 0) {
            val flagged = flags[index] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            if (appOps.specialAccess(allFiles, uid, packageName, flagged)) granted += allFiles
        }
        return revocablePermissions(granted).map { (resource, permissions) -> RevocableResource(resource, permissions) }
            .sortedBy { it.resource }
    }

    private fun isRuntime(permission: String): Boolean = runCatching {
        packageManager.getPermissionInfo(permission, 0).protection == PermissionInfo.PROTECTION_DANGEROUS
    }.getOrDefault(false)

    private fun packageInfo(packageName: String, flags: Int = 0): PackageInfo? = runCatching {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
    }.getOrNull()
}
