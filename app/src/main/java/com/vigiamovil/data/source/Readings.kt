package com.vigiamovil.data.source

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason

/** Lee solo si [allowed]; un fallo del sistema se convierte en "no disponible", nunca en un cero. */
inline fun <T> readIf(allowed: Boolean, read: () -> Reading<T>): Reading<T> {
    if (!allowed) return Reading.Unavailable(UnavailableReason.MISSING_PERMISSION)
    return try {
        read()
    } catch (_: SecurityException) {
        Reading.Unavailable(UnavailableReason.MISSING_PERMISSION)
    } catch (_: Exception) {
        Reading.Unavailable(UnavailableReason.FAILED)
    }
}

/** Un dato que puede faltar: `null` significa que el teléfono no lo informa. */
fun <T : Any> readingOf(value: T?): Reading<T> =
    if (value == null) Reading.Unavailable(UnavailableReason.FAILED) else Reading.Available(value)

/** Saca un dato de otro; si el primero no está, conserva su motivo. */
inline fun <T, R> Reading<T>.flatMap(transform: (T) -> Reading<R>): Reading<R> = when (this) {
    is Reading.Available -> transform(value)
    is Reading.Unavailable -> this
}

/** Transforma el dato si lo hay. */
inline fun <T, R> Reading<T>.map(transform: (T) -> R): Reading<R> = flatMap { Reading.Available(transform(it)) }
