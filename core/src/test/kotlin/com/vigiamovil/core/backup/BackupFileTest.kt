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
import java.io.DataOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PASSWORD = "contraseña larga"
private const val HEADER = 37

private val HISTORY = History(
    accesses = listOf(
        AccessEvent(
            10001, "com.ejemplo.a", "CAMERA", SensitiveResource.CAMERA, 2_000, 500, Visibility.BACKGROUND,
            rejected = true, proxyPackage = "com.ejemplo.intermediaria", fromTimeline = true,
        ),
        AccessEvent(
            10002, "com.ejemplo.ñandú", "READ_CONTACTS", SensitiveResource.CONTACTS, 3_000, null,
            Visibility.IN_USE, rejected = false, proxyPackage = null, fromTimeline = false,
        ),
    ),
    collections = listOf(CollectionMark(3_000, true), CollectionMark(4_000, false)),
    alerts = listOf(
        Alert("k1", AlertKind.BACKGROUND_ACCESS, "com.ejemplo.a", 2_000, "CAMERA"),
        Alert("k2", AlertKind.NEW_ACCESSIBILITY, null, 3_000, null),
    ),
    deviceReadings = listOf(
        DeviceReading(5_000, 80, 31.5, 6, 7, ConnectionReading(true, false, false, true, true)),
        DeviceReading(6_000, null, null, 8, 9, ConnectionReading(false, false, true, false, null)),
        DeviceReading(7_000, 1, null, 8, 9, null),
    ),
    appSamples = listOf(
        AppSample(20_000, "com.ejemplo.a", 1_024, null, 8_000),
        AppSample(20_000, "com.ejemplo.b", null, 2.25, 8_000),
    ),
)

private fun password(text: String = PASSWORD) = text.toCharArray()

private fun payload(write: DataOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()

class BackupFileTest {
    private val file by lazy { writeBackup(HISTORY, 1_000, password()) }

    private fun problem(bytes: ByteArray, text: String = PASSWORD): BackupProblem =
        (readBackup(bytes, password(text)) as BackupRead.Rejected).problem

    private fun flipped(at: Int) = file.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }

    @Test
    fun `everything comes back as it was written`() {
        assertEquals(BackupRead.Ok(HISTORY, 1_000), readBackup(file, password()))
        assertEquals(
            BackupRead.Ok(History(), 1_000),
            readBackup(writeBackup(History(), 1_000, password()), password()),
        )
    }

    @Test
    fun `each file has its own salt and iv and shows nothing in clear`() {
        val other = writeBackup(HISTORY, 1_000, password())

        assertEquals("VIGIABAK", String(file, 0, 8))
        assertEquals(1, file[8].toInt())
        assertTrue(!file.copyOfRange(9, 25).contentEquals(other.copyOfRange(9, 25)))
        assertTrue(!file.copyOfRange(25, HEADER).contentEquals(other.copyOfRange(25, HEADER)))
        assertTrue("com.ejemplo" !in String(file, Charsets.ISO_8859_1))
    }

    @Test
    fun `a file written by another program following the format is read`() {
        val golden = GOLDEN.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

        val expected = History(
            accesses = listOf(
                AccessEvent(
                    10001, "com.ejemplo.a", "CAMERA", SensitiveResource.CAMERA, 2_000, null, Visibility.IN_USE,
                    rejected = false, proxyPackage = null, fromTimeline = true,
                ),
            ),
            collections = listOf(CollectionMark(3_000, true)),
            alerts = listOf(Alert("k", AlertKind.NEW_DEVICE_ADMIN, "com.ejemplo.a", 4_000, null)),
            deviceReadings = listOf(
                DeviceReading(5_000, 80, null, 6, 7, ConnectionReading(true, false, false, true, null)),
            ),
            appSamples = listOf(AppSample(20_000, "com.ejemplo.ñ", null, 1.5, 8_000)),
        )
        assertEquals(BackupRead.Ok(expected, 1_000), readBackup(golden, password()))
    }

    @Test
    fun `a wrong password is rejected`() {
        assertEquals(BackupProblem.WRONG_PASSWORD_OR_DAMAGED, problem(file, "contraseña largo"))
    }

    @Test
    fun `a flipped byte anywhere after the version is detected`() {
        // Sal, vector inicial, primer byte cifrado y último byte de la etiqueta.
        for (at in listOf(9, 25, HEADER, file.lastIndex)) {
            assertEquals("byte $at", BackupProblem.WRONG_PASSWORD_OR_DAMAGED, problem(flipped(at)))
        }
        assertEquals(BackupProblem.NOT_A_BACKUP, problem(flipped(0)))
    }

    @Test
    fun `a truncated file is rejected`() {
        for (size in listOf(file.size - 1, file.size / 2, HEADER + 15, HEADER, 9, 8)) {
            assertEquals("$size bytes", BackupProblem.WRONG_PASSWORD_OR_DAMAGED, problem(file.copyOf(size)))
        }
        assertEquals(BackupProblem.NOT_A_BACKUP, problem(file.copyOf(7)))
        assertEquals(BackupProblem.NOT_A_BACKUP, problem(ByteArray(0)))
        assertEquals(BackupProblem.NOT_A_BACKUP, problem("esto es otra cosa, no una copia de Vigía".toByteArray()))
    }

    @Test
    fun `an unknown version is rejected without trying the password`() {
        for (version in listOf<Byte>(0, 3)) {
            val other = file.copyOf().also { it[8] = version }

            assertEquals(BackupProblem.UNSUPPORTED_VERSION, problem(other, "cualquier cosa"))
        }
    }

    @Test
    fun `a declared count or length bigger than the file is rejected`() {
        val crafted = listOf(
            payload { writeLong(1); writeInt(Int.MAX_VALUE) },
            payload { writeLong(1); writeInt(-1) },
            // Un acceso cuyo paquete dice medir 65535 bytes.
            payload { writeLong(1); writeInt(1); writeInt(1); writeShort(0xFFFF); write(ByteArray(40)) },
            // Cinco listas vacías y algo más detrás.
            payload { writeLong(1); repeat(5) { writeInt(0) }; writeByte(0) },
            // A medias.
            payload { writeLong(1); writeInt(0) },
        )

        for (bytes in crafted) {
            assertEquals(BackupProblem.WRONG_PASSWORD_OR_DAMAGED, problem(seal(bytes, password())))
        }
    }

    @Test
    fun `a value that this version does not know is rejected, and an unknown operation is skipped`() {
        fun alert(kind: String) = payload {
            writeLong(1); writeInt(0); writeInt(0); writeInt(1)
            text("k"); text(kind); writeBoolean(false); writeLong(2); writeBoolean(false)
            writeInt(0); writeInt(0)
        }
        assertEquals(BackupProblem.WRONG_PASSWORD_OR_DAMAGED, problem(seal(alert("OTRA"), password())))

        val access = payload {
            writeLong(1); writeInt(1)
            writeInt(1); text("p"); text("OPERACION_NUEVA"); writeLong(2); writeBoolean(false)
            text("IN_USE"); writeBoolean(false); writeBoolean(false); writeBoolean(true)
            repeat(4) { writeInt(0) }
        }
        assertEquals(BackupRead.Ok(History(), 1), readBackup(seal(access, password()), password()))
    }

    private fun DataOutputStream.text(value: String) {
        writeShort(value.toByteArray().size)
        write(value.toByteArray())
    }

    @Test
    fun `a file over the limit is neither read nor decrypted`() {
        val bytes = ByteArray(10) { it.toByte() }

        assertArrayEquals(bytes, readCapped(ByteArrayInputStream(bytes), 10))
        assertNull(readCapped(ByteArrayInputStream(bytes), 9))
        assertEquals(BackupProblem.TOO_LARGE, problem(file.copyOf(MAX_BACKUP_BYTES + 1)))
    }

    @Test
    fun `a new password needs eight characters typed the same twice`() {
        assertEquals(PasswordIssue.TOO_SHORT, newPasswordIssue("1234567", "1234567"))
        assertEquals(PasswordIssue.DIFFERENT, newPasswordIssue("12345678", "12345679"))
        assertNull(newPasswordIssue("12345678", "12345678"))
        assertThrows(IllegalArgumentException::class.java) { writeBackup(History(), 1, password("1234567")) }
    }

    @Test
    fun `counts leave collections out`() {
        assertEquals(RecordCounts(2, 2, 3, 2), HISTORY.counts())
        assertEquals(9, HISTORY.counts().total)
    }

    @Test
    fun `permission alerts travel in the copy and are restored with their own key`() {
        val alert = Alert(
            "PERMISSION_GAINED|com.ejemplo.a|2000", AlertKind.PERMISSION_GAINED, "com.ejemplo.a", 2_000, "CAMERA",
        )
        val history = History(alerts = listOf(alert, alert.copy(key = "note")))

        val written = writeBackup(history, 3_000, password())
        val read = readBackup(written, password()) as BackupRead.Ok

        // Una versión anterior no conoce este aviso: que diga que no conoce el formato, no que está dañada.
        assertEquals(2, written[8].toInt())
        assertEquals(history, read.history)
        assertEquals(listOf(alert), read.history.restorable(0, 3_000).history.alerts)
    }

    @Test
    fun `only what Vigia would keep is restored`() {
        val day = 86_400_000L
        val now = 20_000 * day
        fun at(time: Long) = History(
            accesses = listOf(HISTORY.accesses[0].copy(timeMillis = time)),
            collections = listOf(CollectionMark(time, true)),
            alerts = listOf(HISTORY.alerts[0].copy(timeMillis = time)),
            deviceReadings = listOf(HISTORY.deviceReadings[0].copy(timeMillis = time)),
            appSamples = listOf(AppSample(Math.floorDiv(time, day), "p", 1, null, time)),
        )
        val from = now - 90 * day

        for (time in listOf(from, now)) assertEquals(at(time), at(time).between(from, now))
        for (time in listOf(from - 1, now + 1, Long.MAX_VALUE)) assertEquals(History(), at(time).between(from, now))
        // Un día que no corresponde a su hora haría fallar las pantallas de fechas.
        val impossible = History(appSamples = listOf(AppSample(Long.MAX_VALUE, "p", 1, null, now)))
        assertEquals(History(), impossible.between(from, now))
    }
    @Test
    fun `a copy cannot bring records from the future or alerts with a made up key`() {
        val day = 86_400_000L
        val now = 20_000 * day
        val from = now - 90 * day
        val access = HISTORY.accesses[0]
        fun alert(key: String, time: Long) = Alert(key, AlertKind.BACKGROUND_ACCESS, "p", time, "CAMERA")
        val own = alert("BACKGROUND_ACCESS|p|CAMERA|19999", now - 1)
        val history = History(
            accesses = listOf(
                access.copy(timeMillis = now),
                access.copy(timeMillis = now + 1),
                access.copy(timeMillis = from - 1),
            ),
            alerts = listOf(
                own,
                alert("note", now),
                // La de un día que no es el de su hora callaría un aviso futuro.
                alert("BACKGROUND_ACCESS|p|CAMERA|20005", now),
                alert("BACKGROUND_ACCESS|p|CAMERA|20001", now + day),
            ),
        )

        val restorable = history.restorable(from, now)

        assertEquals(History(accesses = listOf(access.copy(timeMillis = now)), alerts = listOf(own)), restorable.history)
        assertEquals(1, restorable.tooOld)
        assertEquals(4, restorable.discarded)
    }
}

/** Generada con Node (`crypto`) siguiendo el formato, con la sal 00..0f y el vector 64..6f. */
private const val GOLDEN =
    "564947494142414b01000102030405060708090a0b0c0d0e0f6465666768696a6b6c6d6e6f9ea7dc2e32ab4968c003d8" +
    "b83b1b3f92c523b9f728f833fe47a5ef3b85ea5e1fc53aeabb6e7dfca3dcd6ed0e76c631ca690dc815d7c4cf653e0dab" +
    "e8f1a9584d98fcc84b28203bc28c58a2813b5942fc0156e8e3e438750b8921bda8b027847c28dabc54786a49bc074e2f" +
    "c0fd227423a3d428bfd02c817f4f5c5532f32dad1e2391a8224583288e8ecd8b58756d57a9e7d0594c45ad286677794f" +
    "888c908fdd3147e899869856fd06c4d824af856072cb4edb18a4e5032548fb88cb643e77a6ebcfc29b84e16f0d5d2e94" +
    "5c541b8bb0e29126ad3414c7439fab268016a1ae46"
