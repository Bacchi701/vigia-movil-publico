package com.vigiamovil.collect

import android.util.Log
import com.vigiamovil.core.logic.appSampleDue
import com.vigiamovil.core.logic.appSamples
import com.vigiamovil.core.logic.backgroundAlerts
import com.vigiamovil.core.logic.dedupe
import com.vigiamovil.core.logic.eventsSince
import com.vigiamovil.core.logic.knownPackages
import com.vigiamovil.core.logic.newAppAlerts
import com.vigiamovil.core.logic.permissionAlerts
import com.vigiamovil.core.logic.protectionAlerts
import com.vigiamovil.core.logic.watchedGrants
import com.vigiamovil.core.model.AccessReport
import com.vigiamovil.core.model.DeviceReading
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.ProtectionState
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.core.parse.parseAccessReport
import com.vigiamovil.data.CollectResult
import com.vigiamovil.data.db.VigiaDatabase
import com.vigiamovil.data.source.AppsSource
import com.vigiamovil.data.source.ConnectionSource
import com.vigiamovil.data.source.DeviceSource
import com.vigiamovil.data.source.InstalledApp
import com.vigiamovil.data.source.ProcessSource
import com.vigiamovil.data.source.ProtectionSource
import com.vigiamovil.data.source.readIf
import com.vigiamovil.data.source.uidByPackage
import com.vigiamovil.data.system.GrantsReader
import com.vigiamovil.data.system.SystemDump
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Cuánto historial se guarda. */
val RETENTION_MILLIS = TimeUnit.DAYS.toMillis(90)
/** Cada cuánto, como mucho, se anotan memoria y batería por app: sus informes gastan CPU. */
private val APP_SAMPLE_MILLIS = TimeUnit.HOURS.toMillis(12)
private const val KNOWN_PACKAGES = "packages"
/** Todo lo instalado en la lectura anterior: lo que ya estaba no es una app nueva. */
private const val INSTALLED_PACKAGES = "installed"
/** Los permisos de cámara y micrófono de la lectura anterior, para avisar de los nuevos. */
private const val WATCHED_GRANTS = "grants"
private const val ACCESSIBILITY = "accessibility"
private const val ADMINS = "admins"
/** Cuándo se pidieron por última vez los informes por app, salieran bien o no. */
private const val APP_SAMPLE_ATTEMPT = "app_sample"

/** Lee lo que Android guarda, lo añade al historial y avisa de lo nuevo. */
class Collector(
    private val grants: GrantsReader,
    private val dump: SystemDump,
    private val apps: AppsSource,
    private val protection: ProtectionSource,
    private val database: VigiaDatabase,
    private val notifier: Notifier,
    private val device: DeviceSource,
    private val processes: ProcessSource,
    private val connection: ConnectionSource,
) {
    /** Abrir la app y la tarea periódica pueden coincidir: una recolección cada vez. */
    private val mutex = Mutex()

    /** [onSaved]: ver `VigiaRepository.collectNow`. */
    suspend fun collect(onSaved: () -> Unit = {}): CollectResult = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                run(onSaved)
            } catch (e: Exception) {
                // Solo la clase del error: el mensaje podría llevar datos del informe.
                Log.w("Vigia", "La recolección falló: ${e.javaClass.name}")
                CollectResult(newEvents = 0, newAlerts = 0, issue = UnavailableReason.FAILED)
            }
        }
    }

    private suspend fun run(onSaved: () -> Unit): CollectResult {
        val now = System.currentTimeMillis()
        val report = readAccesses()
        val installed = apps.all(fresh = true)
        // No pide permisos: se anota aunque falte alguno.
        val phone = device.sample()
        val connected = runCatching { connection.sample() }.getOrNull()
        var newEvents = 0
        val newAlerts = database.write {
            val alerts = mutableListOf<Alert>()
            if (report is Reading.Available) {
                // Las lecturas restauradas no cuentan: restaurar no puede acabar en avisos.
                val previous = database.lastCollectionMillis()
                val recent = report.value.events.filter { it.timeMillis >= now - RETENTION_MILLIS }
                val added = database.insertAccesses(dedupe(recent))
                newEvents = added.size
                database.insertCollection(now, report.value.hasTimeline)

                val system = installed.filter { it.isSystem }.mapTo(hashSetOf("android")) { it.packageName }
                alerts += backgroundAlerts(eventsSince(added, previous), system::contains, ZoneId.systemDefault())
            }
            alerts += appAlerts(installed, now)
            alerts += componentAlerts(now)
            database.insertDevice(
                DeviceReading(
                    timeMillis = now,
                    batteryPercent = phone.batteryPercent,
                    batteryCelsius = phone.batteryCelsius,
                    ramUsedBytes = phone.ramTotalBytes - phone.ramAvailableBytes,
                    storageUsedBytes = phone.storageTotalBytes - phone.storageFreeBytes,
                    connection = connected,
                ),
            )
            database.purge(now - RETENTION_MILLIS)
            database.insertAlerts(alerts)
        }
        if (newAlerts.isNotEmpty()) {
            // El nombre visible es caro de leer: solo el de las apps del aviso.
            val alerted = newAlerts.mapNotNullTo(HashSet()) { it.packageName }
            val labels = installed.filter { it.packageName in alerted }.associate { it.packageName to it.summary.label }
            notifier.notify(newAlerts, labels)
        }
        sampleApps(installed, now, onSaved)
        val issue = when (report) {
            is Reading.Unavailable -> report.reason
            // Sin línea de tiempo se guardó solo el último acceso de cada app.
            is Reading.Available -> UnavailableReason.UNKNOWN_FORMAT.takeUnless { report.value.hasTimeline }
        }
        return CollectResult(newEvents, newAlerts.size, issue)
    }

    /** Va después y aparte: si sus informes tardan o fallan, lo demás ya está guardado y avisado. */
    private suspend fun sampleApps(installed: List<InstalledApp>, now: Long, onSaved: () -> Unit) {
        val last = database.state(APP_SAMPLE_ATTEMPT)?.firstOrNull()?.toLongOrNull()
        if (!appSampleDue(last, now, APP_SAMPLE_MILLIS)) return
        val granted = grants.read()
        // Sin permisos no hay intento que anotar: en cuanto se den, se muestrea.
        if (!granted.dump || !granted.usageStats) return
        onSaved()
        // Los dos informes tardan: se piden a la vez.
        val (memory, battery) = coroutineScope {
            val memory = async { processes.memory(granted) }
            val battery = async { processes.battery(granted) }
            memory.await() to battery.await()
        }
        database.saveAppSamples(
            appSamples(
                (memory as? Reading.Available)?.value.orEmpty(),
                (battery as? Reading.Available)?.value.orEmpty(),
                installed.uidByPackage(),
                now,
                ZoneId.systemDefault(),
            ),
        )
        // Aunque fallen: un informe que no sirve en este teléfono no se repite en cada lectura.
        database.saveState(APP_SAMPLE_ATTEMPT, setOf(now.toString()))
    }

    private fun readAccesses(): Reading<AccessReport> {
        val granted = grants.read()
        return readIf(granted.dump && granted.usageStats) {
            dump.read("appops", "--include-discrete", "0") { parseAccessReport(it, ZoneId.systemDefault()) }
        }
    }

    private fun appAlerts(installed: List<InstalledApp>, now: Long): List<Alert> {
        val known = database.state(KNOWN_PACKAGES)
        val granted = database.state(WATCHED_GRANTS)
        val installedBefore = database.state(INSTALLED_PACKAGES)
        val current = installed.associate { it.packageName to it.grantedResources }
        database.saveState(KNOWN_PACKAGES, knownPackages(known, current))
        database.saveState(WATCHED_GRANTS, watchedGrants(current))
        database.saveState(INSTALLED_PACKAGES, current.keys)
        return newAppAlerts(known, current, now, installedBefore) + permissionAlerts(known, granted, current, now)
    }

    private fun componentAlerts(now: Long): List<Alert> {
        val services = database.state(ACCESSIBILITY)
        val admins = database.state(ADMINS)
        val before = if (services != null && admins != null) ProtectionState(services, admins) else null
        val current = protection.state()
        database.saveState(ACCESSIBILITY, current.accessibilityServices)
        database.saveState(ADMINS, current.deviceAdmins)
        return protectionAlerts(before, current, now)
    }
}
