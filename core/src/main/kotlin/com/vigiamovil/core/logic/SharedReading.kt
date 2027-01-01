package com.vigiamovil.core.logic

import com.vigiamovil.core.model.Reading

/**
 * Un informe lento que se comparte. Quien lo pide mientras otro lo está leyendo espera y recibe ese
 * mismo resultado, y un dato bueno se reutiliza durante [maxAgeMillis]. Un fallo no se reutiliza
 * después. [get] bloquea: no llamar en el hilo principal.
 */
class SharedReading<T>(
    private val maxAgeMillis: Long,
    private val clock: () -> Long,
    private val read: () -> Reading<T>,
) {
    /** Lecturas terminadas: si cambia mientras se espera, la que acaba de terminar sirve. */
    @Volatile
    private var finished = 0
    private var last: Reading<T>? = null
    private var lastMillis = 0L

    fun get(): Reading<T> {
        val before = finished
        synchronized(this) {
            val previous = last
            if (previous != null) {
                val waited = finished != before
                val recent = previous is Reading.Available && clock() - lastMillis < maxAgeMillis
                if (waited || recent) return previous
            }
            return read().also {
                last = it
                lastMillis = clock()
                finished++
            }
        }
    }
}
