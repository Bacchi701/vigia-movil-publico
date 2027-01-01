package com.vigiamovil.data.system

import android.os.Debug
import android.os.ParcelFileDescriptor
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

private const val TIME_LIMIT_SECONDS = 20L

/**
 * Lee informes del sistema (`dumpsys`) desde la propia app. Bloquea: no llamar en el hilo principal.
 * El texto no se guarda ni se escribe en el log. Nunca pasar `--checkin`, `--reset` ni `--clear`.
 */
class SystemDump {
    /** La última petición de cada informe: `dumpService` no se puede cortar y su hilo puede seguir atascado. */
    private val writers = ConcurrentHashMap<String, FutureTask<Boolean>>()

    /**
     * Entrega las líneas del informe de [service] a [parse] a medida que llegan, sin guardarlo entero en
     * memoria. "No disponible" si el servicio no existe, falla o no termina a tiempo: lo leído a medias
     * se descarta. [parse] corre en otro hilo y solo puede recorrer las líneas una vez. Mientras Android no
     * suelte una petición anterior igual, no se lanza otra. Quien llama no pide a la vez dos informes iguales.
     */
    fun <T> read(service: String, vararg args: String, parse: (Sequence<String>) -> Reading<T>): Reading<T> {
        val failed = Reading.Unavailable(UnavailableReason.FAILED)
        val report = "$service ${args.joinToString(" ")}"
        if (writers[report]?.isDone == false) return failed
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        val reader = FutureTask {
            ParcelFileDescriptor.AutoCloseInputStream(readEnd).bufferedReader().use { input ->
                val result = parse(input.lineSequence())
                // El lector puede parar antes del final: se vacía la tubería para no cortar al servicio.
                val rest = CharArray(8 * 1024)
                while (input.read(rest) != -1) Unit
                result
            }
        }
        // dumpService no vuelve hasta que el servicio termina de escribir, y la tubería se llena antes:
        // escribir y leer van en hilos distintos.
        val writer = FutureTask {
            writeEnd.use { Debug.dumpService(service, it.fileDescriptor, arrayOf(*args)) }
        }
        writers[report] = writer
        thread(isDaemon = true, name = "dump-read") { reader.run() }
        thread(isDaemon = true, name = "dump-$service") { writer.run() }
        return try {
            val result = reader.get(TIME_LIMIT_SECONDS, TimeUnit.SECONDS)
            if (writer.get(TIME_LIMIT_SECONDS, TimeUnit.SECONDS)) result else failed
        } catch (_: TimeoutException) {
            // Cerrar la lectura hace que el hilo lector y el servicio dejen de acumular.
            runCatching { readEnd.close() }
            failed
        } catch (_: ExecutionException) {
            failed
        }
    }
}
