package com.vigiamovil.core.backup

import com.vigiamovil.core.model.AlertKind
import java.io.IOException
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

const val MIN_PASSWORD_LENGTH = 8

/** El historial de 90 días ocupa unos pocos MB; más que esto no es una copia de Vigía. */
const val MAX_BACKUP_BYTES = 32 * 1024 * 1024

enum class BackupProblem { NOT_A_BACKUP, UNSUPPORTED_VERSION, TOO_LARGE, WRONG_PASSWORD_OR_DAMAGED }

sealed interface BackupRead {
    data class Ok(val history: History, val createdMillis: Long) : BackupRead
    data class Rejected(val problem: BackupProblem) : BackupRead
}

enum class PasswordIssue { TOO_SHORT, DIFFERENT }

/*
 * El archivo: "VIGIABAK", versión (1 byte), sal (16), vector inicial (12) y el historial cifrado con
 * AES-256-GCM, con su etiqueta. Todo lo anterior al cifrado va autenticado junto con él. La versión fija
 * también cómo se deriva la clave, así que del archivo no sale ningún parámetro de coste.
 */
private val MAGIC = "VIGIABAK".toByteArray(Charsets.US_ASCII)

/*
 * La 2 es la 1 más un tipo de alerta que la 1 no entiende. Solo se usa si la copia trae alguna: así las demás
 * se siguen pudiendo restaurar en una versión anterior, y esta dice "formato que no conozco" en vez de "dañada".
 */
private const val FIRST_VERSION: Byte = 1
private const val PERMISSION_ALERT_VERSION: Byte = 2
private const val SALT_BYTES = 16
private const val IV_BYTES = 12
private const val TAG_BYTES = 16
private val HEADER_BYTES = MAGIC.size + 1 + SALT_BYTES + IV_BYTES

/** PBKDF2-HMAC-SHA256: lo que recomienda la hoja de OWASP sobre contraseñas (diciembre de 2026). */
private const val ITERATIONS = 600_000

fun newPasswordIssue(password: CharSequence, repeated: CharSequence): PasswordIssue? = when {
    password.length < MIN_PASSWORD_LENGTH -> PasswordIssue.TOO_SHORT
    !password.contentEquals(repeated) -> PasswordIssue.DIFFERENT
    else -> null
}

/** El archivo completo. No borra [password]: es cosa de quien la pidió. */
fun writeBackup(history: History, createdMillis: Long, password: CharArray): ByteArray {
    require(password.size >= MIN_PASSWORD_LENGTH) { "Contraseña demasiado corta" }
    val newKind = history.alerts.any { it.kind == AlertKind.PERMISSION_GAINED }
    val version = if (newKind) PERMISSION_ALERT_VERSION else FIRST_VERSION
    val file = seal(encodeHistory(history, createdMillis), password, version)
    // Lo que no se podría restaurar no se escribe.
    check(file.size <= MAX_BACKUP_BYTES) { "El historial no cabe en una copia" }
    return file
}

/** Lee un archivo que puede venir de cualquier sitio. */
fun readBackup(file: ByteArray, password: CharArray): BackupRead {
    fun rejected(problem: BackupProblem) = BackupRead.Rejected(problem)
    if (file.size > MAX_BACKUP_BYTES) return rejected(BackupProblem.TOO_LARGE)
    if (file.size < MAGIC.size || !MAGIC.indices.all { file[it] == MAGIC[it] }) {
        return rejected(BackupProblem.NOT_A_BACKUP)
    }
    if (file.size > MAGIC.size && file[MAGIC.size] !in FIRST_VERSION..PERMISSION_ALERT_VERSION) {
        return rejected(BackupProblem.UNSUPPORTED_VERSION)
    }
    if (file.size < HEADER_BYTES + TAG_BYTES) return rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)

    val payload = try {
        val salt = file.copyOfRange(MAGIC.size + 1, MAGIC.size + 1 + SALT_BYTES)
        val iv = file.copyOfRange(HEADER_BYTES - IV_BYTES, HEADER_BYTES)
        cipher(Cipher.DECRYPT_MODE, password, salt, iv).run {
            updateAAD(file, 0, HEADER_BYTES)
            doFinal(file, HEADER_BYTES, file.size - HEADER_BYTES)
        }
    } catch (_: BadPaddingException) {
        // Con GCM no se distingue una contraseña mala de un archivo alterado.
        return rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
    } catch (_: IllegalBlockSizeException) {
        return rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
    }

    return try {
        decodeHistory(payload)
    } catch (_: IOException) {
        rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
    } catch (_: IllegalArgumentException) {
        rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
    }
}

/** `null` si pasa de [maxBytes]: no se lee más allá. */
fun readCapped(input: InputStream, maxBytes: Int = MAX_BACKUP_BYTES): ByteArray? =
    input.readNBytes(maxBytes + 1).takeIf { it.size <= maxBytes }

/** Cabecera nueva, con sal y vector al azar, y [payload] cifrado detrás. */
internal fun seal(payload: ByteArray, password: CharArray, version: Byte = FIRST_VERSION): ByteArray {
    val random = SecureRandom()
    val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
    val iv = ByteArray(IV_BYTES).also(random::nextBytes)
    val file = ByteArray(HEADER_BYTES + payload.size + TAG_BYTES)
    MAGIC.copyInto(file)
    file[MAGIC.size] = version
    salt.copyInto(file, MAGIC.size + 1)
    iv.copyInto(file, HEADER_BYTES - IV_BYTES)
    cipher(Cipher.ENCRYPT_MODE, password, salt, iv).run {
        updateAAD(file, 0, HEADER_BYTES)
        doFinal(payload, 0, payload.size, file, HEADER_BYTES)
    }
    return file
}

private fun cipher(mode: Int, password: CharArray, salt: ByteArray, iv: ByteArray): Cipher {
    val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
    val derived = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    } finally {
        spec.clearPassword()
    }
    val key = SecretKeySpec(derived, "AES")
    derived.fill(0)
    return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG_BYTES * 8, iv)) }
}
