package com.vigiamovil.data

import android.content.Context
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.vigiamovil.collect.Collector
import com.vigiamovil.collect.RETENTION_MILLIS
import com.vigiamovil.core.backup.BackupProblem
import com.vigiamovil.core.backup.BackupRead
import com.vigiamovil.core.backup.counts
import com.vigiamovil.core.backup.readBackup
import com.vigiamovil.core.backup.readCapped
import com.vigiamovil.core.backup.restorable
import com.vigiamovil.core.backup.writeBackup
import com.vigiamovil.core.logic.SharedReading
import com.vigiamovil.core.logic.appDays
import com.vigiamovil.core.logic.groupByApp
import com.vigiamovil.core.logic.groupUses
import com.vigiamovil.core.logic.historyGaps
import com.vigiamovil.core.logic.isAppUid
import com.vigiamovil.core.logic.lastDays
import com.vigiamovil.core.logic.mainPackageByUid
import com.vigiamovil.core.logic.reachableSensorUses
import com.vigiamovil.core.logic.recordedUsage
import com.vigiamovil.core.logic.usageByDay
import com.vigiamovil.core.logic.valuesByPackage
import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.DeviceDay
import com.vigiamovil.core.logic.dailyDevice
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.core.model.TrafficDay
import com.vigiamovil.core.parse.parseTemperatures
import com.vigiamovil.data.db.VigiaDatabase
import com.vigiamovil.data.source.AppsSource
import com.vigiamovil.data.source.ConnectionSource
import com.vigiamovil.data.source.DeviceSource
import com.vigiamovil.data.source.InstalledApp
import com.vigiamovil.data.source.LiveSource
import com.vigiamovil.data.source.NetworkSource
import com.vigiamovil.data.source.ProcessSource
import com.vigiamovil.data.source.ProtectionSource
import com.vigiamovil.data.source.StorageSource
import com.vigiamovil.data.source.UidName
import com.vigiamovil.data.source.UidNames
import com.vigiamovil.data.source.UsageSource
import com.vigiamovil.data.source.flatMap
import com.vigiamovil.data.source.map
import com.vigiamovil.data.source.readIf
import com.vigiamovil.data.source.readingOf
import com.vigiamovil.data.source.uidByPackage
import com.vigiamovil.data.system.GrantsReader
import com.vigiamovil.data.system.SystemDump
import java.time.Instant
import java.time.ZoneId
import java.text.Collator
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Los días que Android guarda la línea de tiempo de cámara, micrófono y ubicación. */
private val TIMELINE_WINDOW_MILLIS = TimeUnit.DAYS.toMillis(7)

/** Los días de tráfico del teléfono que se muestran. */
private const val TRAFFIC_DAYS = 30

/** Cuánto se espera a los sensores una vez leído lo demás de "Ahora mismo". */
private const val SENSOR_WAIT_MILLIS = 2_000L

class LocalVigiaRepository(
    private val context: Context,
    private val grantsReader: GrantsReader,
    private val dump: SystemDump,
    private val appsSource: AppsSource,
    private val protectionSource: ProtectionSource,
    private val database: VigiaDatabase,
    private val collector: Collector,
    private val device: DeviceSource,
    private val processes: ProcessSource,
    private val connection: ConnectionSource,
) : VigiaRepository {
    private val usage = UsageSource(context)
    private val network = NetworkSource(context)
    private val storage = StorageSource(context)
    private val live = LiveSource(dump)

    /** Fuera de quien pide: si tarda, sigue sola. */
    private val sensorReading =
        Extra(CoroutineScope(SupervisorJob() + Dispatchers.IO)) { live.sensors(grantsReader.read()) }

    /** Los nombres por UID de la última lista de apps: la vista en marcha los pide cada pocos segundos. */
    @Volatile
    private var uidNames: Pair<List<InstalledApp>, UidNames>? = null

    /** Las temperaturas son de ahora: solo se comparte la lectura que ya esté en marcha. */
    private val thermal = SharedReading(0, SystemClock::elapsedRealtime) {
        dump.read("thermalservice") { parseTemperatures(it) }
    }

    override fun grants(): Grants = grantsReader.read()

    override suspend fun collectNow(onSaved: () -> Unit): CollectResult = collector.collect(onSaved)

    override suspend fun timeline(sinceMillis: Long, resource: SensitiveResource?, packageName: String?): Timeline =
        io {
            val events = database.accesses(sinceMillis, resource?.ops?.toList(), packageName)
            val installed = appsSource.all().associateBy { it.packageName }
            val names = events.mapTo(HashSet()) { it.packageName }
            val last = database.lastCollectionMillis()
            Timeline(
                events = events,
                // Sin nada leído ni restaurado no hay historial del que señalar huecos.
                gaps = if (last == null && events.isEmpty()) {
                    emptyList()
                } else {
                    historyGaps(
                        database.timelineCollections(),
                        System.currentTimeMillis(),
                        sinceMillis,
                        TIMELINE_WINDOW_MILLIS,
                        RETENTION_MILLIS,
                    )
                },
                systemPackages = names.filterTo(HashSet()) { it == "android" || installed[it]?.isSystem == true },
                labels = names.associateWith { installed[it]?.summary?.label ?: it },
                lastCollectionMillis = last,
            )
        }

    override suspend fun apps(): List<AppSummary> = io {
        val collator = Collator.getInstance()
        appsSource.all(fresh = true).map { it.summary }.sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    override suspend fun appDetail(packageName: String): AppDetail? = io {
        val installed = appsSource.all(fresh = true)
        installed.find { it.packageName == packageName }?.let { detail(it, installed) }
    }

    private suspend fun detail(app: InstalledApp, installed: List<InstalledApp>): AppDetail = coroutineScope {
        val grants = grantsReader.read()
        val uid = app.uid
        val name = app.packageName
        val now = System.currentTimeMillis()
        // Los dos informes tardan: se piden a la vez.
        val memory = async { processes.memory(grants) }
        val battery = async { processes.battery(grants) }

        AppDetail(
            summary = app.summary,
            foregroundMillis7d = readIf(grants.usageStats) {
                usage.foregroundMillis(name, now - TimeUnit.DAYS.toMillis(7), now)
            },
            // Si el UID es compartido, la red, la memoria, la CPU y la batería son las de todo el grupo.
            dataUsage30d = readIf(grants.usageStats) {
                val all = network.usageByUid(now - TimeUnit.DAYS.toMillis(30), now)
                Reading.Available(all[uid] ?: DataUsage(0, 0))
            },
            storage = readIf(grants.usageStats) { Reading.Available(storage.of(app)) },
            pssBytes = memory.await().flatMap { readingOf(it[uid]?.pssBytes) },
            cpuMillisSinceCharge = readIf(grants.batteryStats) { processes.cpuMillis(uid) },
            batteryMah = battery.await().flatMap { uses -> readingOf(uses.find { it.uid == uid }?.milliampHours) },
            exits = readIf(grants.dump) { Reading.Available(processes.exits(name)) },
            accesses = database.accesses(0, packageName = name),
        )
    }

    override suspend fun runningApps(): Reading<List<RunningApp>> = io {
        live.processes(grantsReader.read()).map { running ->
            val installed = appsSource.all()
            val names = namesFor(installed)
            val byPackage = installed.associateBy { it.packageName }
            groupByApp(running).map { app ->
                val name = names.of(app.uid)
                RunningApp(
                    packageName = name.packageName,
                    label = name.label,
                    uid = app.uid,
                    isSystem = byPackage[name.packageName]?.isSystem ?: !isAppUid(app.uid),
                    state = app.state,
                    pssBytes = app.pssBytes,
                    pssAgeMillis = app.pssAgeMillis,
                    processes = app.processes,
                    services = app.services,
                )
            }
        }
    }

    override suspend fun activeUses(): Reading<List<NowUse>> = io {
        val grants = grantsReader.read()
        var opsMillis = 0L
        // Los dos informes se piden a la vez, pero el de sensores no retiene al de accesos.
        val (ops, sensors) = sensorReading.alongside(SENSOR_WAIT_MILLIS) {
            live.runningOps(grants).also { opsMillis = System.currentTimeMillis() }
        }
        // Sin el de accesos no se entrega nada: una lista solo de sensores diría que nadie usa la cámara.
        ops.map { read ->
            val connected = (sensors as? Reading.Available)?.value.orEmpty()
            named(read.uses + reachableSensorUses(connected, read.cachedUids), opsMillis)
        }
    }

    /** Los usos con el nombre de su app: primero cámara, y dentro de cada clase las instaladas por ti. */
    private fun named(uses: List<ActiveUse>, readMillis: Long): List<NowUse> {
        val installed = appsSource.all()
        val names = namesFor(installed)
        val byPackage = installed.associateBy { it.packageName }
        val collator = Collator.getInstance()
        return groupUses(uses).map { use ->
            // De los sensores Android solo dice el UID.
            val name = use.packageName?.let { UidName(it, byPackage[it]?.summary?.label ?: it) }
                ?: names.of(checkNotNull(use.uid))
            NowUse(
                kind = use.kind,
                packageName = name.packageName,
                label = name.label,
                isSystem = byPackage[name.packageName]?.isSystem ?: (use.uid?.let(::isAppUid) == false),
                sinceMillis = use.sinceAgoMillis?.let { readMillis - it },
                sensors = use.sensors,
            )
        }.sortedWith(
            compareBy<NowUse> { it.kind }.thenBy { it.isSystem }.thenBy(collator) { it.label }.thenBy { it.packageName },
        )
    }

    private fun namesFor(installed: List<InstalledApp>): UidNames =
        uidNames?.takeIf { it.first === installed }?.second
            ?: UidNames(context, installed).also { uidNames = installed to it }

    override suspend fun appMetric(metric: AppMetric): Reading<Map<String, Long>> = io {
        val grants = grantsReader.read()
        val installed = appsSource.all()
        val uids = installed.uidByPackage()
        val now = System.currentTimeMillis()
        when (metric) {
            AppMetric.MEMORY -> processes.memory(grants)
                .map { byUid -> valuesByPackage(byUid.mapValues { it.value.pssBytes }, uids) }
            AppMetric.BATTERY -> processes.battery(grants).map { used ->
                val microAmpHours = used.groupBy { it.uid }
                    .mapValues { (_, same) -> (same.maxOf { it.milliampHours } * 1000).toLong() }
                valuesByPackage(microAmpHours, uids)
            }
            AppMetric.DATA -> readIf(grants.usageStats) {
                val bytes = network.usageByUid(now - TimeUnit.DAYS.toMillis(30), now)
                    .filterValues { it.totalBytes > 0 }
                    .mapValues { it.value.totalBytes }
                Reading.Available(valuesByPackage(bytes, uids))
            }
            AppMetric.STORAGE -> readIf(grants.usageStats) {
                readingOf(storage.bytesByPackage(installed).takeIf { it.isNotEmpty() })
            }
            AppMetric.SCREEN_TIME -> readIf(grants.usageStats) {
                usage.foregroundByPackage(now - TimeUnit.DAYS.toMillis(7), now)
            }
        }
    }

    override suspend fun lastUsed(): Reading<Map<String, Long>> = io {
        readIf(grantsReader.read().usageStats) { usage.lastUsed(System.currentTimeMillis()) }
    }

    override fun netSample(): NetSample? = network.sample()

    override fun batteryUnrestricted(): Boolean = device.batteryUnrestricted()

    override suspend fun dataUsage(sinceMillis: Long): Reading<List<AppDataUsage>> = io {
        readIf(grantsReader.read().usageStats) {
            val byUid = network.usageByUid(sinceMillis, System.currentTimeMillis())
            val names = UidNames(context, appsSource.all())
            Reading.Available(
                byUid.filterValues { it.totalBytes > 0 }
                    .map { (uid, used) -> names.of(uid).let { AppDataUsage(it.packageName, it.label, used) } }
                    .sortedByDescending { it.usage.totalBytes },
            )
        }
    }

    override suspend fun appHistory(packageName: String): AppHistory = io {
        val installed = appsSource.all()
        val uid = installed.find { it.packageName == packageName }?.uid
        // Con identidad compartida las muestras van a nombre del paquete principal del grupo.
        val name = uid?.let { mainPackageByUid(installed.uidByPackage())[it] } ?: packageName
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        // Desde la medianoche del primer día que se muestra, para que ese día no quede a medias.
        val first = Instant.ofEpochMilli(now - RETENTION_MILLIS).atZone(zone).toLocalDate().plusDays(1)
        val since = first.atStartOfDay(zone).toInstant().toEpochMilli()
        // Android guarda el tráfico por día: se le pide cada vez y Vigía no lo copia.
        val usage = uid?.let {
            readIf(grantsReader.read().usageStats) {
                Reading.Available(usageByDay(network.historyOfUid(it, since, now), zone, now))
            }
        }
        AppHistory(
            days = appDays(
                database.appSamples(name),
                (usage as? Reading.Available)?.value.orEmpty(),
                sinceDay = first.toEpochDay(),
                today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay(),
            ),
            installed = uid != null,
            usageIssue = (usage as? Reading.Unavailable)?.reason,
        )
    }

    override suspend fun dailyTraffic(): Reading<List<TrafficDay>> = io {
        readIf(grantsReader.read().usageStats) {
            val days = lastDays(System.currentTimeMillis(), TRAFFIC_DAYS, ZoneId.systemDefault())
            Reading.Available(
                days.map { day ->
                    val used = network.deviceUsage(day.startMillis, day.endMillis)
                    TrafficDay(day.epochDay, recordedUsage(used.wifiBytes, used.mobileBytes))
                },
            )
        }
    }

    override suspend fun connectionInfo(): Reading<ConnectionInfo> = io {
        readIf(allowed = true) { Reading.Available(connection.info()) }
    }

    override suspend fun deviceSample(): DeviceSample = io { device.sample() }

    override suspend fun ramSample(): RamSample = io { device.ram() }

    override suspend fun deviceHistory(): List<DeviceDay> =
        io { dailyDevice(database.deviceReadings(), ZoneId.systemDefault()) }

    override suspend fun temperatures(): Reading<List<Temperature>> = io {
        readIf(grantsReader.read().dump) { thermal.get() }
    }

    override suspend fun memoryByApp(): Reading<List<AppMemory>> = io {
        val installed = appsSource.all()
        processes.memory(grantsReader.read()).map { byUid ->
            val names = UidNames(context, installed)
            byUid.map { (uid, memory) ->
                names.of(uid).let { AppMemory(it.packageName, it.label, memory.pssBytes, memory.rssBytes) }
            }.sortedByDescending { it.pssBytes }
        }
    }

    override suspend fun batteryByApp(): Reading<List<AppBattery>> = io {
        processes.battery(grantsReader.read()).map { uses ->
            val names = UidNames(context, appsSource.all())
            uses.map { use -> names.of(use.uid).let { AppBattery(it.packageName, it.label, use.milliampHours) } }
                .sortedByDescending { it.milliampHours }
        }
    }

    override suspend fun protection(): ProtectionReport = io { protectionSource.report() }

    override suspend fun alerts(): List<Alert> = io { database.alerts() }

    override suspend fun lastCollectionMillis(): Long? = io { database.lastCollectionMillis() }

    override suspend fun exportHistory(uri: String, password: CharArray): BackupResult = io {
        try {
            val history = database.history()
            val now = System.currentTimeMillis()
            val file = writeBackup(history, now, password)
            // "wt" vacía antes el archivo: al sobrescribir uno más largo no puede quedar su cola.
            checkNotNull(context.contentResolver.openOutputStream(uri.toUri(), "wt")).use { it.write(file) }
            BackupResult.Exported(history.counts(), now)
        } finally {
            password.fill('\u0000')
        }
    }

    override suspend fun restoreHistory(uri: String, password: CharArray): BackupResult = io {
        try {
            val file = checkNotNull(context.contentResolver.openInputStream(uri.toUri())).use { readCapped(it) }
            if (file == null) BackupResult.Rejected(BackupProblem.TOO_LARGE) else restore(file, password)
        } finally {
            password.fill('\u0000')
        }
    }

    private fun restore(file: ByteArray, password: CharArray): BackupResult =
        when (val read = readBackup(file, password)) {
            is BackupRead.Rejected -> BackupResult.Rejected(read.problem)
            is BackupRead.Ok -> {
                val now = System.currentTimeMillis()
                // Lo más viejo que esto se borraría en la siguiente lectura: no se dice que se restauró.
                val restorable = read.history.restorable(now - RETENTION_MILLIS, now)
                val added = database.merge(restorable.history)
                BackupResult.Restored(
                    added = added,
                    alreadyThere = restorable.history.counts().total - added.total,
                    outsideRetention = restorable.tooOld,
                    discarded = restorable.discarded,
                    createdMillis = read.createdMillis,
                )
            }
        }

    override suspend fun fileName(uri: String): String? = io {
        // Es solo para enseñarlo: si el proveedor no lo dice, no se muestra.
        runCatching {
            context.contentResolver.query(uri.toUri(), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }

    override suspend fun discardEmptyFile(uri: String): Unit = io {
        // Si no se puede, queda un archivo vacío: no es un error que haya que contar.
        runCatching {
            val file = uri.toUri()
            val resolver = context.contentResolver
            val empty = resolver.openFileDescriptor(file, "r")?.use { it.statSize == 0L } == true
            // Si se eligió sobrescribir una copia anterior, tiene contenido y no se toca.
            if (empty) DocumentsContract.deleteDocument(resolver, file)
        }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}
