package com.vigiamovil.core.backup

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.AppSample
import com.vigiamovil.core.model.ConnectionReading
import com.vigiamovil.core.model.DeviceReading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/*
 * El contenido de una copia: la fecha y cinco listas, cada una con su cantidad delante. Los textos van como
 * longitud (2 bytes) y UTF-8, y lo que puede faltar, con un sí o no delante.
 */

/* Lo que ocupa como mínimo una fila de cada lista: ninguna cantidad puede pedir más filas de las que caben. */
private const val ACCESS_BYTES = 22
private const val COLLECTION_BYTES = 9
private const val ALERT_BYTES = 14
private const val DEVICE_BYTES = 27
private const val APP_BYTES = 20

internal fun encodeHistory(history: History, createdMillis: Long): ByteArray {
    val bytes = ByteArrayOutputStream()
    DataOutputStream(bytes).run {
        writeLong(createdMillis)
        list(history.accesses) {
            writeInt(it.uid)
            text(it.packageName)
            text(it.op)
            writeLong(it.timeMillis)
            optional(it.durationMillis, ::writeLong)
            text(it.visibility.name)
            writeBoolean(it.rejected)
            optional(it.proxyPackage, ::text)
            writeBoolean(it.fromTimeline)
        }
        list(history.collections) {
            writeLong(it.timeMillis)
            writeBoolean(it.hasTimeline)
        }
        list(history.alerts) {
            text(it.key)
            text(it.kind.name)
            optional(it.packageName, ::text)
            writeLong(it.timeMillis)
            optional(it.detail, ::text)
        }
        list(history.deviceReadings) { reading ->
            writeLong(reading.timeMillis)
            optional(reading.batteryPercent, ::writeInt)
            optional(reading.batteryCelsius, ::writeDouble)
            writeLong(reading.ramUsedBytes)
            writeLong(reading.storageUsedBytes)
            optional(reading.connection) {
                writeBoolean(it.wifi)
                writeBoolean(it.mobile)
                writeBoolean(it.offline)
                writeBoolean(it.vpn)
                optional(it.privateDns, ::writeBoolean)
            }
        }
        list(history.appSamples) {
            writeLong(it.epochDay)
            text(it.packageName)
            optional(it.memoryBytes, ::writeLong)
            optional(it.batteryMah, ::writeDouble)
            writeLong(it.timeMillis)
        }
    }
    return bytes.toByteArray()
}

/**
 * Lanza `IOException` o `IllegalArgumentException` si [payload] no tiene esa forma. Cada cantidad y cada
 * longitud se comprueba contra lo que queda antes de reservar memoria.
 */
internal fun decodeHistory(payload: ByteArray): BackupRead.Ok {
    val input = DataInputStream(ByteArrayInputStream(payload))
    val read = input.run {
        val createdMillis = readLong()
        val accesses = list(ACCESS_BYTES) {
            val uid = readInt()
            val packageName = text()
            val op = text()
            val time = readLong()
            val duration = optional(::readLong)
            val visibility = Visibility.valueOf(text())
            val rejected = readBoolean()
            val proxy = optional(::text)
            val fromTimeline = readBoolean()
            // Una operación que esta versión no sigue no se podría mostrar: se deja fuera.
            SensitiveResource.fromOp(op)?.let {
                AccessEvent(uid, packageName, op, it, time, duration, visibility, rejected, proxy, fromTimeline)
            }
        }.filterNotNull()
        val collections = list(COLLECTION_BYTES) { CollectionMark(readLong(), readBoolean()) }
        val alerts = list(ALERT_BYTES) {
            Alert(text(), AlertKind.valueOf(text()), optional(::text), readLong(), optional(::text))
        }
        val deviceReadings = list(DEVICE_BYTES) {
            DeviceReading(
                timeMillis = readLong(),
                batteryPercent = optional(::readInt),
                batteryCelsius = optional(::readDouble),
                ramUsedBytes = readLong(),
                storageUsedBytes = readLong(),
                connection = optional {
                    ConnectionReading(readBoolean(), readBoolean(), readBoolean(), readBoolean(), optional(::readBoolean))
                },
            )
        }
        val appSamples = list(APP_BYTES) {
            AppSample(readLong(), text(), optional(::readLong), optional(::readDouble), readLong())
        }
        BackupRead.Ok(History(accesses, collections, alerts, deviceReadings, appSamples), createdMillis)
    }
    require(input.available() == 0) { "Sobran datos" }
    return read
}

private fun <T> DataOutputStream.list(items: List<T>, write: (T) -> Unit) {
    writeInt(items.size)
    items.forEach(write)
}

private fun DataOutputStream.text(value: String) {
    val bytes = value.toByteArray(Charsets.UTF_8)
    require(bytes.size <= 0xFFFF) { "Texto demasiado largo" }
    writeShort(bytes.size)
    write(bytes)
}

private fun <T : Any> DataOutputStream.optional(value: T?, write: (T) -> Unit) {
    writeBoolean(value != null)
    if (value != null) write(value)
}

private fun <T> DataInputStream.list(minItemBytes: Int, read: () -> T): List<T> {
    val count = readInt()
    require(count >= 0 && count <= available() / minItemBytes) { "Cantidad imposible" }
    return List(count) { read() }
}

private fun DataInputStream.text(): String {
    val length = readUnsignedShort()
    require(length <= available()) { "Longitud imposible" }
    return String(ByteArray(length).also(::readFully), Charsets.UTF_8)
}

private fun <T> DataInputStream.optional(read: () -> T): T? = if (readBoolean()) read() else null
