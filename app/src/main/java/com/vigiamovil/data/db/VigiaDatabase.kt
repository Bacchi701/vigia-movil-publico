package com.vigiamovil.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.getDoubleOrNull
import androidx.core.database.getIntOrNull
import androidx.core.database.getLongOrNull
import androidx.core.database.getStringOrNull
import androidx.core.database.sqlite.transaction
import com.vigiamovil.core.backup.CollectionMark
import com.vigiamovil.core.backup.History
import com.vigiamovil.core.backup.RecordCounts
import com.vigiamovil.core.logic.accessKey
import com.vigiamovil.core.logic.mergeAppSample
import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.AppSample
import com.vigiamovil.core.model.ConnectionReading
import com.vigiamovil.core.model.DeviceReading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility

/** Delante de la clave de las alertas que llegan de una copia: así no callan los avisos de este teléfono. */
private const val RESTORED_KEY = "copy|"

/** Historial de Vigía, dentro del almacenamiento privado de la app. */
class VigiaDatabase(context: Context) : SQLiteOpenHelper(context, "vigia.db", null, 4) {
    init {
        // Las pantallas pueden leer mientras la tarea periódica escribe.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE access (key TEXT PRIMARY KEY, uid INTEGER NOT NULL, package TEXT NOT NULL, " +
                "op TEXT NOT NULL, time INTEGER NOT NULL, duration INTEGER, visibility TEXT NOT NULL, " +
                "rejected INTEGER NOT NULL, proxy TEXT, timeline INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX access_time ON access (time)")
        db.execSQL("CREATE TABLE collection (time INTEGER PRIMARY KEY, timeline INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE alert (key TEXT PRIMARY KEY, kind TEXT NOT NULL, package TEXT, " +
                "time INTEGER NOT NULL, detail TEXT)",
        )
        db.execSQL("CREATE TABLE state (name TEXT PRIMARY KEY, value TEXT NOT NULL)")
        createDeviceTable(db)
        addVersion3(db)
        addVersion4(db)
    }

    // La versión 2 añade las muestras del teléfono; la 3, su conexión y el historial por app; la 4, de dónde
    // vino cada lectura. Lo ya guardado no se toca.
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createDeviceTable(db)
        if (oldVersion < 3) addVersion3(db)
        if (oldVersion < 4) addVersion4(db)
    }

    private fun createDeviceTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE device (time INTEGER PRIMARY KEY, battery INTEGER, celsius REAL, " +
                "ram INTEGER NOT NULL, storage INTEGER NOT NULL)",
        )
    }

    private fun addVersion3(db: SQLiteDatabase) {
        // Las muestras antiguas quedan sin valor en estas columnas: de ellas no se sabe la conexión.
        for (column in listOf("wifi", "mobile", "offline", "vpn", "private_dns")) {
            db.execSQL("ALTER TABLE device ADD COLUMN $column INTEGER")
        }
        db.execSQL(
            "CREATE TABLE app_day (package TEXT NOT NULL, day INTEGER NOT NULL, memory INTEGER, " +
                "battery REAL, time INTEGER NOT NULL, PRIMARY KEY (package, day)) WITHOUT ROWID",
        )
    }

    // 1: la lectura llegó al restaurar una copia. No cuenta como hecha por este teléfono.
    private fun addVersion4(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE collection ADD COLUMN restored INTEGER NOT NULL DEFAULT 0")
    }

    fun insertDevice(reading: DeviceReading) {
        writableDatabase.insertWithOnConflict("device", null, values(reading), SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun values(reading: DeviceReading): ContentValues {
        val values = ContentValues()
        values.put("time", reading.timeMillis)
        values.put("battery", reading.batteryPercent)
        values.put("celsius", reading.batteryCelsius)
        values.put("ram", reading.ramUsedBytes)
        values.put("storage", reading.storageUsedBytes)
        reading.connection?.let {
            values.put("wifi", it.wifi)
            values.put("mobile", it.mobile)
            values.put("offline", it.offline)
            values.put("vpn", it.vpn)
            values.put("private_dns", it.privateDns)
        }
        return values
    }

    fun deviceReadings(): List<DeviceReading> =
        rows(
            "SELECT time, battery, celsius, ram, storage, wifi, mobile, offline, vpn, private_dns FROM device",
        ) { row ->
            DeviceReading(
                timeMillis = row.getLong(0),
                batteryPercent = row.getIntOrNull(1),
                batteryCelsius = row.getDoubleOrNull(2),
                ramUsedBytes = row.getLong(3),
                storageUsedBytes = row.getLong(4),
                connection = if (row.isNull(5)) {
                    null
                } else {
                    ConnectionReading(
                        wifi = row.getInt(5) != 0,
                        mobile = row.getInt(6) != 0,
                        offline = row.getInt(7) != 0,
                        vpn = row.getInt(8) != 0,
                        privateDns = row.getIntOrNull(9)?.let { it != 0 },
                    )
                },
            )
        }

    /** Lo anotado de [packageName], un día por muestra. */
    fun appSamples(packageName: String): List<AppSample> = readSamples("package = ?", listOf(packageName))

    /** Junta [samples], que son de un mismo día, con lo ya anotado ese día. */
    fun saveAppSamples(samples: List<AppSample>) {
        val day = samples.firstOrNull()?.epochDay ?: return
        write {
            val stored = readSamples("day = ?", listOf(day.toString())).associateBy { it.packageName }
            for (sample in samples) {
                val values = values(mergeAppSample(stored[sample.packageName], sample))
                writableDatabase.insertWithOnConflict("app_day", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    private fun values(sample: AppSample): ContentValues {
        val values = ContentValues()
        values.put("package", sample.packageName)
        values.put("day", sample.epochDay)
        values.put("memory", sample.memoryBytes)
        values.put("battery", sample.batteryMah)
        values.put("time", sample.timeMillis)
        return values
    }

    private fun readSamples(where: String, arguments: List<String> = emptyList()): List<AppSample> =
        rows("SELECT day, package, memory, battery, time FROM app_day WHERE $where", arguments) {
            AppSample(it.getLong(0), it.getString(1), it.getLongOrNull(2), it.getDoubleOrNull(3), it.getLong(4))
        }

    /** Todo el historial para la copia, leído en una transacción para que sea de un mismo momento. */
    fun history(): History = write {
        History(
            accesses = accesses(0),
            collections = rows("SELECT time, timeline FROM collection") {
                CollectionMark(it.getLong(0), it.getInt(1) != 0)
            },
            alerts = alerts().map { it.copy(key = it.key.removePrefix(RESTORED_KEY)) },
            deviceReadings = deviceReadings(),
            appSamples = readSamples("1"),
        )
    }

    /**
     * Añade lo que falte de [history] en una sola transacción: lo ya guardado no se cambia ni se borra.
     * No crea avisos: las alertas de la copia solo se anotan. Devuelve cuánto era nuevo.
     */
    fun merge(history: History): RecordCounts = write {
        for (mark in history.collections) {
            val values = values(mark.timeMillis, mark.hasTimeline)
            values.put("restored", 1)
            insertMissing("collection", values)
        }
        RecordCounts(
            accesses = insertAccesses(history.accesses).size,
            alerts = insertRestoredAlerts(history.alerts).size,
            deviceReadings = history.deviceReadings.count { insertMissing("device", values(it)) },
            appSamples = history.appSamples.count { insertMissing("app_day", values(it)) },
        )
    }

    /** `false` si ya había una fila con esa clave, que se queda como estaba. */
    private fun insertMissing(table: String, values: ContentValues): Boolean =
        writableDatabase.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L

    /** Todo lo que [block] escriba se guarda junto o no se guarda. */
    fun <T> write(block: () -> T): T = writableDatabase.transaction(exclusive = false) { block() }

    /** Guarda los accesos que no estaban (misma [accessKey]) y devuelve solo esos. */
    fun insertAccesses(events: List<AccessEvent>): List<AccessEvent> =
        writableDatabase.compileStatement("INSERT OR IGNORE INTO access VALUES (?,?,?,?,?,?,?,?,?,?)").use { insert ->
            events.filter { event ->
                insert.clearBindings()
                insert.bindString(1, accessKey(event))
                insert.bindLong(2, event.uid.toLong())
                insert.bindString(3, event.packageName)
                insert.bindString(4, event.op)
                insert.bindLong(5, event.timeMillis)
                event.durationMillis?.let { insert.bindLong(6, it) }
                insert.bindString(7, event.visibility.name)
                insert.bindLong(8, if (event.rejected) 1 else 0)
                event.proxyPackage?.let { insert.bindString(9, it) }
                insert.bindLong(10, if (event.fromTimeline) 1 else 0)
                insert.executeInsert() != -1L
            }
        }

    /** Del más reciente al más antiguo. Sin [ops] o sin [packageName] no se filtra por ellos. */
    fun accesses(sinceMillis: Long, ops: List<String>? = null, packageName: String? = null): List<AccessEvent> {
        val where = StringBuilder("time >= ?")
        val arguments = mutableListOf(sinceMillis.toString())
        if (ops != null) {
            where.append(" AND op IN (${ops.joinToString(",") { "?" }})")
            arguments += ops
        }
        if (packageName != null) {
            where.append(" AND package = ?")
            arguments += packageName
        }
        val sql = "SELECT uid, package, op, time, duration, visibility, rejected, proxy, timeline " +
            "FROM access WHERE $where ORDER BY time DESC"
        return rows(sql, arguments) { row ->
            val op = row.getString(2)
            AccessEvent(
                uid = row.getInt(0),
                packageName = row.getString(1),
                op = op,
                resource = SensitiveResource.fromOp(op) ?: return@rows null,
                timeMillis = row.getLong(3),
                durationMillis = row.getLongOrNull(4),
                visibility = Visibility.valueOf(row.getString(5)),
                rejected = row.getInt(6) != 0,
                proxyPackage = row.getStringOrNull(7),
                fromTimeline = row.getInt(8) != 0,
            )
        }
    }

    /** [hasTimeline]: si el informe traía la línea de tiempo, que es la que cubre los días anteriores. */
    fun insertCollection(timeMillis: Long, hasTimeline: Boolean) {
        val values = values(timeMillis, hasTimeline)
        writableDatabase.insertWithOnConflict("collection", null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun values(timeMillis: Long, hasTimeline: Boolean): ContentValues {
        val values = ContentValues()
        values.put("time", timeMillis)
        values.put("timeline", hasTimeline)
        return values
    }

    /* Las lecturas restauradas no cuentan en estas dos: este teléfono no las hizo. */

    fun lastCollectionMillis(): Long? =
        rows("SELECT MAX(time) FROM collection WHERE restored = 0") { it.getLongOrNull(0) }.firstOrNull()

    fun timelineCollections(): List<Long> =
        rows("SELECT time FROM collection WHERE timeline = 1 AND restored = 0") { it.getLong(0) }

    /** Devuelve las alertas cuya clave no se había avisado nunca. */
    fun insertAlerts(alerts: List<Alert>): List<Alert> = alerts.filter { alert ->
        val values = ContentValues()
        values.put("key", alert.key)
        values.put("kind", alert.kind.name)
        values.put("package", alert.packageName)
        values.put("time", alert.timeMillis)
        values.put("detail", alert.detail)
        writableDatabase.insertWithOnConflict("alert", null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** Las de una copia, salvo las que este teléfono ya tiene. */
    private fun insertRestoredAlerts(alerts: List<Alert>): List<Alert> = insertAlerts(
        alerts.filter { rows("SELECT 1 FROM alert WHERE key = ?", listOf(it.key)) { 1 }.isEmpty() }
            .map { it.copy(key = RESTORED_KEY + it.key) },
    )

    /** De la más reciente a la más antigua. */
    fun alerts(): List<Alert> = rows("SELECT key, kind, package, time, detail FROM alert ORDER BY time DESC") {
        Alert(it.getString(0), AlertKind.valueOf(it.getString(1)), it.getStringOrNull(2), it.getLong(3), it.getStringOrNull(4))
    }

    /** Un conjunto de nombres guardado, o `null` si nunca se guardó. */
    fun state(name: String): Set<String>? =
        rows("SELECT value FROM state WHERE name = ?", listOf(name)) { row ->
            row.getString(0).split('\n').filterTo(mutableSetOf()) { it.isNotEmpty() }
        }.firstOrNull()

    fun saveState(name: String, values: Set<String>) {
        val row = ContentValues()
        row.put("name", name)
        row.put("value", values.joinToString("\n"))
        writableDatabase.insertWithOnConflict("state", null, row, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Borra lo anterior a [beforeMillis]. La última recolección de este teléfono se conserva. */
    fun purge(beforeMillis: Long) {
        val arguments = arrayOf(beforeMillis.toString())
        writableDatabase.delete("access", "time < ?", arguments)
        writableDatabase.delete("alert", "time < ?", arguments)
        writableDatabase.delete("device", "time < ?", arguments)
        writableDatabase.delete("app_day", "time < ?", arguments)
        writableDatabase.delete("collection", "time < ? AND time < (SELECT MAX(time) FROM collection WHERE restored = 0)", arguments)
    }

    private fun <T : Any> rows(sql: String, arguments: List<String> = emptyList(), read: (Cursor) -> T?): List<T> =
        readableDatabase.rawQuery(sql, arguments.toTypedArray()).use { cursor ->
            val result = ArrayList<T>(cursor.count)
            while (cursor.moveToNext()) read(cursor)?.let(result::add)
            result
        }
}
