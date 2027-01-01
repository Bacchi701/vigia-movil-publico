package com.vigiamovil.data

import com.vigiamovil.core.backup.BackupProblem
import com.vigiamovil.core.backup.RecordCounts
import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AppDay
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.DeviceDay
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.SensorKind
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.core.model.TrafficDay
import com.vigiamovil.core.model.UnavailableReason

/** Permisos concedidos desde el PC. */
data class Grants(val dump: Boolean, val usageStats: Boolean, val batteryStats: Boolean) {
    val complete: Boolean get() = dump && usageStats && batteryStats
}

data class AppSummary(
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    /** Paquete que la instaló, si Android lo sabe. */
    val installerPackage: String?,
    /** Recursos sensibles para los que tiene permiso concedido. */
    val grantedResources: Set<SensitiveResource>,
    /** Cuándo se instaló por primera vez. Una app recién instalada no tiene uso anotado. */
    val firstInstallMillis: Long = 0,
)

/** Una app con procesos en marcha; una sola fila para las que comparten identidad. */
data class RunningApp(
    /** Empieza por `uid:` si no es de ninguna app instalada. */
    val packageName: String,
    val label: String,
    val uid: Int,
    val isSystem: Boolean,
    val state: ProcessState,
    /** La suma de la última medida de sus procesos; `null` si Android no midió ninguno. */
    val pssBytes: Long?,
    /** Antigüedad mínima de la medida más vieja: no cuenta el tiempo que el teléfono pasó dormido. */
    val pssAgeMillis: Long?,
    val processes: Int,
    val services: Int,
)

/** Una app usando ahora cámara o micrófono, pidiendo la ubicación o con sensores activados. */
data class NowUse(
    val kind: LiveUse,
    /** Empieza por `uid:` si no es de ninguna app instalada. */
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    /** Desde cuándo (hora del reloj), si Android lo dice; de los sensores no lo dice. */
    val sinceMillis: Long?,
    /** Las clases de sensor que tiene activados; vacío en lo demás. */
    val sensors: List<SensorKind>,
)

/** La memoria del teléfono ahora. */
data class RamSample(val totalBytes: Long, val availableBytes: Long)

enum class AppMetric { MEMORY, BATTERY, DATA, STORAGE, SCREEN_TIME }

/** Los bytes recibidos y enviados por el teléfono desde que arrancó, en un momento. */
data class NetSample(val rxBytes: Long, val txBytes: Long, val elapsedMillis: Long)

data class AppDataUsage(val packageName: String, val label: String, val usage: DataUsage)

data class StorageUsage(val appBytes: Long, val dataBytes: Long, val cacheBytes: Long)

data class ProcessExit(val timeMillis: Long, val reason: String, val description: String?)

data class AppDetail(
    val summary: AppSummary,
    val foregroundMillis7d: Reading<Long>,
    val dataUsage30d: Reading<DataUsage>,
    val storage: Reading<StorageUsage>,
    val pssBytes: Reading<Long>,
    val cpuMillisSinceCharge: Reading<Long>,
    val batteryMah: Reading<Double>,
    val exits: Reading<List<ProcessExit>>,
    /** Accesos guardados de esta app, del más reciente al más antiguo. */
    val accesses: List<AccessEvent>,
)

data class AppHistory(
    /** Del día más reciente al más antiguo. */
    val days: List<AppDay>,
    /** `false` si la app ya no está: Android no da sus datos de red. */
    val installed: Boolean,
    /** Por qué faltan los datos de red por día; `null` si se leyeron. */
    val usageIssue: UnavailableReason?,
)

data class DeviceSample(
    val batteryPercent: Int?,
    val batteryCelsius: Double?,
    val batteryMicroAmps: Int?,
    val chargeCycles: Int?,
    val charging: Boolean,
    val ramTotalBytes: Long,
    val ramAvailableBytes: Long,
    val storageTotalBytes: Long,
    val storageFreeBytes: Long,
    /** Código de `PowerManager.getCurrentThermalStatus` (0 = normal). */
    val thermalStatus: Int,
)

data class AppMemory(val packageName: String, val label: String, val pssBytes: Long, val rssBytes: Long)

data class AppBattery(val packageName: String, val label: String, val milliampHours: Double)

data class ConnectionInfo(
    /** Nombres de los transportes activos: "Wi-Fi", "Datos móviles", "VPN", "Ethernet". */
    val transports: List<String>,
    val vpnActive: Boolean,
    val privateDnsActive: Boolean,
    val privateDnsServer: String?,
    val dnsServers: List<String>,
    val addresses: List<String>,
    val interfaceName: String?,
)

data class ProtectionReport(
    val securityPatch: String,
    val screenLock: Boolean,
    val usbDebugging: Boolean,
    val wirelessDebugging: Boolean?,
    val accessibilityServices: List<String>,
    val deviceAdmins: List<String>,
    val keyboards: List<String>,
    val notificationListeners: List<String>,
    /** Etiquetas de las apps instaladas por el usuario que pueden dibujar sobre otras. */
    val overlayApps: List<String>,
    /** Etiquetas de las apps instaladas por el usuario con "Acceso de uso". */
    val usageAccessApps: List<String>,
    /** Lo mismo para las que venían con el teléfono, aparte para que no tapen a las demás. */
    val overlaySystemApps: List<String>,
    val usageAccessSystemApps: List<String>,
)

data class Timeline(
    /** Del más reciente al más antiguo. */
    val events: List<AccessEvent>,
    /** Periodos sin datos: Vigía no recolectó a tiempo. */
    val gaps: List<LongRange>,
    /** Paquetes de [events] que son del sistema. */
    val systemPackages: Set<String>,
    /** Nombre visible de cada paquete de [events]. */
    val labels: Map<String, String>,
    val lastCollectionMillis: Long?,
)

data class CollectResult(val newEvents: Int, val newAlerts: Int, val issue: UnavailableReason?)

/** Cómo acabó guardar o restaurar una copia. Un fallo de lectura o escritura llega como excepción. */
sealed interface BackupResult {
    data class Exported(val counts: RecordCounts, val createdMillis: Long) : BackupResult

    data class Restored(
        val added: RecordCounts,
        /** Los que ya estaban y se quedan como estaban. */
        val alreadyThere: Int,
        /** Los que caen fuera del tiempo que Vigía guarda. */
        val outsideRetention: Int,
        /** Los que tienen fecha futura o datos que Vigía no habría escrito. */
        val discarded: Int,
        /** Cuándo se hizo la copia. */
        val createdMillis: Long,
    ) : BackupResult

    data class Rejected(val problem: BackupProblem) : BackupResult
}

/**
 * Todo lo que las pantallas pueden pedir. Las funciones `suspend` se pueden llamar desde el hilo
 * principal: hacen su trabajo en otro hilo.
 */
interface VigiaRepository {
    fun grants(): Grants

    /**
     * Lee lo que Android guarda, lo añade al historial y calcula alertas. [onSaved] se llama solo si, ya guardado
     * eso, queda una parte lenta: así las pantallas no la esperan para mostrarlo.
     */
    suspend fun collectNow(onSaved: () -> Unit = {}): CollectResult

    suspend fun timeline(sinceMillis: Long, resource: SensitiveResource?, packageName: String?): Timeline

    suspend fun apps(): List<AppSummary>

    suspend fun appDetail(packageName: String): AppDetail?

    /** Las apps en marcha, de la más a la menos importante. */
    suspend fun runningApps(): Reading<List<RunningApp>>

    /**
     * Quién usa ahora cámara o micrófono, pide la ubicación o tiene sensores activados. Si el informe de sensores
     * falla o tarda, llega lo demás: que no venga ningún sensor no demuestra que nadie los lea.
     */
    suspend fun activeUses(): Reading<List<NowUse>>

    /** Solo la memoria RAM: es lo único de [deviceSample] que no hace trabajar al sistema. */
    suspend fun ramSample(): RamSample

    /**
     * Valor por paquete: bytes, microamperios hora o milisegundos según la medida. La memoria es la media de
     * 24 horas mientras estaba en marcha, la batería la gastada desde la última carga completa, los datos los de
     * 30 días y el tiempo en pantalla el de 7. Sin entrada = sin dato; con identidad compartida, lo del grupo va
     * en el paquete principal.
     */
    suspend fun appMetric(metric: AppMetric): Reading<Map<String, Long>>

    /** Última vez que se usó cada app, según Android. Sin entrada = sin registro. */
    suspend fun lastUsed(): Reading<Map<String, Long>>

    /** Barato y sin permisos. `null` si el teléfono no lleva la cuenta. */
    fun netSample(): NetSample?

    fun batteryUnrestricted(): Boolean

    suspend fun dataUsage(sinceMillis: Long): Reading<List<AppDataUsage>>

    /** Memoria, batería y datos de red de una app por día, esté o no instalada. */
    suspend fun appHistory(packageName: String): AppHistory

    /** Todo el tráfico del teléfono en cada uno de los últimos 30 días, el de hoy primero. */
    suspend fun dailyTraffic(): Reading<List<TrafficDay>>

    suspend fun connectionInfo(): Reading<ConnectionInfo>

    /** Barato: se puede llamar cada pocos segundos mientras la pantalla está visible. */
    suspend fun deviceSample(): DeviceSample

    /** Las muestras que guardó cada lectura, resumidas por día, el más reciente primero. */
    suspend fun deviceHistory(): List<DeviceDay>

    suspend fun temperatures(): Reading<List<Temperature>>

    suspend fun memoryByApp(): Reading<List<AppMemory>>

    suspend fun batteryByApp(): Reading<List<AppBattery>>

    suspend fun protection(): ProtectionReport

    suspend fun alerts(): List<Alert>

    suspend fun lastCollectionMillis(): Long?

    /** Escribe el historial cifrado en [uri], elegido con el selector del sistema. Borra [password]. */
    suspend fun exportHistory(uri: String, password: CharArray): BackupResult

    /** Añade lo que falte de la copia de [uri], sin cambiar lo guardado ni avisar. Borra [password]. */
    suspend fun restoreHistory(uri: String, password: CharArray): BackupResult

    /** El nombre del archivo elegido con el selector, o `null` si no se sabe. */
    suspend fun fileName(uri: String): String?

    /** Quita el archivo que el selector creó para una copia que no se llegó a hacer, si está vacío. */
    suspend fun discardEmptyFile(uri: String)
}
