package com.vigiamovil.core.model

/** Recurso sensible del teléfono y las operaciones de Android (app-ops) que lo representan. */
enum class SensitiveResource(vararg val ops: String) {
    CAMERA("CAMERA", "PHONE_CALL_CAMERA"),
    MICROPHONE("RECORD_AUDIO", "PHONE_CALL_MICROPHONE"),
    LOCATION("FINE_LOCATION", "COARSE_LOCATION"),
    PHOTOS_VIDEOS("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"),
    FILES("READ_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "READ_MEDIA_AUDIO"),
    CONTACTS("READ_CONTACTS"),
    CALL_LOG("READ_CALL_LOG"),
    SMS("READ_SMS", "RECEIVE_SMS"),
    CALENDAR("READ_CALENDAR"),
    CLIPBOARD("READ_CLIPBOARD"),
    BODY_SENSORS("BODY_SENSORS", "ACTIVITY_RECOGNITION");

    companion object {
        private val byOp: Map<String, SensitiveResource> =
            entries.flatMap { resource -> resource.ops.map { it to resource } }.toMap()

        /** `null` si la operación no es de un recurso que Vigía siga. */
        fun fromOp(op: String): SensitiveResource? = byOp[op]
    }
}

/** En qué situación estaba la app al acceder, según el estado que anota Android. */
enum class Visibility {
    /** Proceso del sistema (`pers`). */
    SYSTEM,

    /** La app estaba en pantalla (`top`). */
    IN_USE,

    /** En primer plano sin ser la pantalla activa (`fg`). */
    FOREGROUND,

    /** Con un servicio en primer plano, es decir, con notificación (`fgsvc`). */
    FOREGROUND_SERVICE,

    /** En segundo plano (`bg`, `cch`). */
    BACKGROUND;

    companion object {
        fun fromStateCode(code: String): Visibility? = when (code) {
            "pers" -> SYSTEM
            "top" -> IN_USE
            "fg" -> FOREGROUND
            "fgsvc" -> FOREGROUND_SERVICE
            "bg", "cch" -> BACKGROUND
            else -> null
        }
    }
}

/** Un acceso (o intento rechazado) de una app a un recurso. */
data class AccessEvent(
    val uid: Int,
    val packageName: String,
    val op: String,
    val resource: SensitiveResource,
    val timeMillis: Long,
    val durationMillis: Long?,
    val visibility: Visibility,
    val rejected: Boolean,
    /** App que hizo de intermediaria (por ejemplo los servicios de Google), si la hubo. */
    val proxyPackage: String?,
    /** `true` si viene de la línea de tiempo de 7 días, con la hora redondeada al minuto. */
    val fromTimeline: Boolean,
)

/** Resultado de leer el informe de accesos de Android. */
data class AccessReport(
    val events: List<AccessEvent>,
    /** `false` si el informe no traía la sección de línea de tiempo. */
    val hasTimeline: Boolean,
)

/** Un dato del sistema: o está disponible o se sabe por qué no. Nunca se sustituye por un cero. */
sealed interface Reading<out T> {
    data class Available<T>(val value: T) : Reading<T>
    data class Unavailable(val reason: UnavailableReason) : Reading<Nothing>
}

enum class UnavailableReason {
    /** Falta conceder un permiso. */
    MISSING_PERMISSION,

    /** El sistema respondió con un formato que Vigía no reconoce. */
    UNKNOWN_FORMAT,

    /** La lectura falló o el teléfono no ofrece el dato. */
    FAILED,
}

/** Memoria media de un proceso en las últimas horas (`procstats`). */
data class ProcessMemory(val processName: String, val uid: Int, val pssBytes: Long, val rssBytes: Long)

/** Temperatura de un sensor. [type] es el código de Android (0 CPU, 1 GPU, 2 batería, 3 superficie...). */
data class Temperature(val name: String, val type: Int, val celsius: Double)

/** Batería estimada por Android para un UID desde la última carga completa. */
data class UidBattery(val uid: Int, val milliampHours: Double)

enum class AlertKind { BACKGROUND_ACCESS, NEW_APP_SENSITIVE, NEW_ACCESSIBILITY, NEW_DEVICE_ADMIN, PERMISSION_GAINED }

data class Alert(
    /** Identidad de la alerta: la misma clave no se avisa dos veces. */
    val key: String,
    val kind: AlertKind,
    val packageName: String?,
    val timeMillis: Long,
    /** Recurso (nombre del enum) o componente implicado. */
    val detail: String?,
)

/** Componentes con poderes especiales, para detectar los nuevos. */
data class ProtectionState(
    val accessibilityServices: Set<String>,
    val deviceAdmins: Set<String>,
)

/** Varios accesos de la misma app al mismo recurso en un día, para mostrarlos en una fila. */
data class AccessGroup(
    /** Día local como número de días desde 1970-01-01. */
    val epochDay: Long,
    val packageName: String,
    val resource: SensitiveResource,
    val count: Int,
    val firstMillis: Long,
    val lastMillis: Long,
    val backgroundCount: Int,
    val rejectedCount: Int,
    val proxyPackages: Set<String>,
)

/** Estado del teléfono anotado en una recolección. */
data class DeviceReading(
    val timeMillis: Long,
    val batteryPercent: Int?,
    val batteryCelsius: Double?,
    val ramUsedBytes: Long,
    val storageUsedBytes: Long,
    /** `null` en las muestras antiguas o si Android no lo dijo. */
    val connection: ConnectionReading? = null,
)

/** La red por la que Android estaba sacando el tráfico. Sin direcciones ni nombres de red. */
data class ActiveNetwork(val wifi: Boolean, val mobile: Boolean, val privateDns: Boolean)

/** La conexión en el momento de una lectura. */
data class ConnectionReading(
    val wifi: Boolean,
    val mobile: Boolean,
    val offline: Boolean,
    val vpn: Boolean,
    /** `null` sin conexión: no hay red de la que saberlo. */
    val privateDns: Boolean?,
)

/** En cuántas lecturas de un día se vio cada cosa, sobre [readings] que anotaron la conexión. */
data class ConnectionDay(
    val readings: Int,
    val wifi: Int,
    val mobile: Int,
    val offline: Int,
    val vpn: Int,
    val privateDns: Int,
    /** Lecturas en las que se supo si había DNS privado. */
    val privateDnsReadings: Int,
)

/** Las muestras de un día. Lo que pasara entre muestra y muestra no se ve. */
data class DeviceDay(
    val epochDay: Long,
    val readings: Int,
    val batteryMin: Int?,
    val batteryMax: Int?,
    val maxCelsius: Double?,
    val maxRamUsedBytes: Long,
    /** El de la última muestra del día. */
    val storageUsedBytes: Long,
    /** `null` si ninguna muestra del día anotó la conexión. */
    val connection: ConnectionDay? = null,
)

/** Memoria y batería de una app anotadas un día. */
data class AppSample(
    val epochDay: Long,
    val packageName: String,
    /** Media de las 24 horas anteriores a la lectura. `null`: Android no la anotó. */
    val memoryBytes: Long?,
    /** Acumulado desde la última carga completa hasta la lectura, no lo gastado ese día. */
    val batteryMah: Double?,
    val timeMillis: Long,
)

data class DataUsage(val wifiBytes: Long, val mobileBytes: Long) {
    val totalBytes: Long get() = wifiBytes + mobileBytes
}

/** Datos que Android anotó en un tramo de unas horas. */
data class TrafficBucket(val startMillis: Long, val endMillis: Long, val wifiBytes: Long, val mobileBytes: Long)

/** Un día local, desde [startMillis] hasta [endMillis] sin incluirlo. */
data class DayRange(val epochDay: Long, val startMillis: Long, val endMillis: Long)

/** El tráfico de un día. [usage] es `null` si Android no tiene nada anotado. */
data class TrafficDay(val epochDay: Long, val usage: DataUsage?)

/** Un día del historial de una app; lo que no se sabe es `null`. */
data class AppDay(val epochDay: Long, val sample: AppSample?, val usage: DataUsage?)

/**
 * Qué importancia le da Android a un proceso, de más a menos. [BOUND]: está arriba porque el sistema u otra app
 * está enlazado a él, sin que eso diga que tenga un servicio en primer plano suyo ni que se vea en pantalla.
 */
enum class ProcessState { PERSISTENT, FOREGROUND, FOREGROUND_SERVICE, BOUND, VISIBLE, BACKGROUND, CACHED }

/** Un proceso en marcha. */
data class RunningProcess(
    val pid: Int,
    /** El de la app a la que pertenece: un proceso aislado cuenta para ella, no para su UID propio. */
    val uid: Int,
    val name: String,
    val packages: List<String>,
    val state: ProcessState,
    /** La última medida que hizo Android; `null` si aún no lo midió. */
    val pssBytes: Long?,
    /**
     * Cuánto hace de esa medida, sin contar el tiempo que el teléfono pasó dormido (es como lo cuenta
     * Android): es lo mínimo que puede tener.
     */
    val pssAgeMillis: Long?,
    /** Componentes de sus servicios. */
    val services: List<String>,
)

/** Lo que se puede saber que está en uso o activado en este momento. */
enum class LiveUse { CAMERA, MICROPHONE, LOCATION, SENSOR }

/** Qué clase de cosa mide un sensor; [OTHER] es cualquier otra o una que no se sabe. */
enum class SensorKind { MOTION, ORIENTATION, COMPASS, PROXIMITY, LIGHT, STEPS, HEART, OTHER }

/** Un uso en curso. [packageName] es `null` cuando Android solo dice el UID (sensores). */
data class ActiveUse(
    val kind: LiveUse,
    val packageName: String?,
    val uid: Int?,
    /** Cuánto hace que empezó, si Android lo dice. */
    val sinceAgoMillis: Long?,
    /** La clase de sensor; `null` en lo demás. */
    val sensor: SensorKind?,
)

/** Lo que dice el informe de accesos sobre este momento. */
data class RunningOps(
    val uses: List<ActiveUse>,
    /** UID que Android tiene en caché: sus sensores pueden seguir activados, pero no les entrega datos. */
    val cachedUids: Set<Int>,
)
