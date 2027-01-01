@file:Suppress("DEPRECATION") // NetworkStatsManager sigue pidiendo los tipos antiguos de ConnectivityManager.

package com.vigiamovil.data.source

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.SystemClock
import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.TrafficBucket
import com.vigiamovil.data.NetSample

/** Más que un tramo, que dura unas 2 horas. */
private const val MARGIN_MILLIS = 86_400_000L

/** Datos enviados y recibidos por cada UID. Android los guarda en tramos de unas 2 horas. */
class NetworkSource(context: Context) {
    private val manager = context.getSystemService(NetworkStatsManager::class.java)

    /**
     * Los contadores de todo el teléfono desde que arrancó, para calcular la velocidad; `null` si no los
     * lleva. Android dice que suman todas las interfaces y no dice que descuenten el túnel de una VPN: con
     * una activa no se sabe si ese tráfico va contado dos veces.
     */
    fun sample(): NetSample? {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val unsupported = TrafficStats.UNSUPPORTED.toLong()
        if (rx == unsupported || tx == unsupported) return null
        return NetSample(rx, tx, SystemClock.elapsedRealtime())
    }

    /** Lanza una excepción si no se pueden leer las dos redes: media cifra parecería completa. */
    fun usageByUid(sinceMillis: Long, untilMillis: Long): Map<Int, DataUsage> {
        val wifi = bytesByUid(ConnectivityManager.TYPE_WIFI, sinceMillis, untilMillis)
        val mobile = bytesByUid(ConnectivityManager.TYPE_MOBILE, sinceMillis, untilMillis)
        return (wifi.keys + mobile.keys).associateWith { DataUsage(wifi[it] ?: 0, mobile[it] ?: 0) }
    }

    /** Todo el tráfico del teléfono. Android reparte por tiempo los tramos que cruzan los bordes. */
    fun deviceUsage(sinceMillis: Long, untilMillis: Long): DataUsage {
        fun bytes(networkType: Int): Long {
            val total = checkNotNull(manager.querySummaryForDevice(networkType, null, sinceMillis, untilMillis))
            return total.rxBytes + total.txBytes
        }
        return DataUsage(bytes(ConnectivityManager.TYPE_WIFI), bytes(ConnectivityManager.TYPE_MOBILE))
    }

    /** Los tramos de un UID que tocan el periodo. Cada uno trae una sola de las dos redes. */
    fun historyOfUid(uid: Int, sinceMillis: Long, nowMillis: Long): List<TrafficBucket> {
        // Aquí Android solo da los tramos que caben enteros en lo pedido: sin margen se perdería el que está en
        // curso, que termina después de ahora.
        val from = sinceMillis - MARGIN_MILLIS
        val until = nowMillis + MARGIN_MILLIS
        val buckets = ArrayList<TrafficBucket>()
        for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            checkNotNull(manager.queryDetailsForUid(type, null, from, until, uid)).forEachBucket {
                val bytes = it.rxBytes + it.txBytes
                val wifi = type == ConnectivityManager.TYPE_WIFI
                buckets += TrafficBucket(it.startTimeStamp, it.endTimeStamp, if (wifi) bytes else 0, if (wifi) 0 else bytes)
            }
        }
        return buckets
    }

    private fun bytesByUid(networkType: Int, sinceMillis: Long, untilMillis: Long): Map<Int, Long> {
        val bytes = HashMap<Int, Long>()
        // Cada UID viene repartido en varios tramos (primer y segundo plano, itinerancia...).
        checkNotNull(manager.querySummary(networkType, null, sinceMillis, untilMillis)).forEachBucket {
            bytes.merge(it.uid, it.rxBytes + it.txBytes, Long::plus)
        }
        return bytes
    }

    /** [action] recibe siempre el mismo objeto, con los datos del tramo que toca. */
    private inline fun NetworkStats.forEachBucket(action: (NetworkStats.Bucket) -> Unit) = use {
        val bucket = NetworkStats.Bucket()
        while (it.hasNextBucket()) {
            it.getNextBucket(bucket)
            action(bucket)
        }
    }
}
