package com.vigiamovil.core.logic

import com.vigiamovil.core.model.ActiveNetwork
import com.vigiamovil.core.model.ConnectionDay
import com.vigiamovil.core.model.ConnectionReading
import com.vigiamovil.core.model.DeviceDay
import com.vigiamovil.core.model.DeviceReading
import java.time.Instant
import java.time.ZoneId

/** Las muestras resumidas por día local, el más reciente primero. */
fun dailyDevice(readings: List<DeviceReading>, zone: ZoneId): List<DeviceDay> =
    readings
        .groupBy { Instant.ofEpochMilli(it.timeMillis).atZone(zone).toLocalDate().toEpochDay() }
        .map { (epochDay, day) ->
            val battery = day.mapNotNull { it.batteryPercent }
            DeviceDay(
                epochDay = epochDay,
                readings = day.size,
                batteryMin = battery.minOrNull(),
                batteryMax = battery.maxOrNull(),
                maxCelsius = day.mapNotNull { it.batteryCelsius }.maxOrNull(),
                maxRamUsedBytes = day.maxOf { it.ramUsedBytes },
                storageUsedBytes = day.maxBy { it.timeMillis }.storageUsedBytes,
                connection = connectionDay(day.mapNotNull { it.connection }),
            )
        }
        .sortedByDescending { it.epochDay }

/** `null` si ninguna lectura anotó la conexión: no es lo mismo que "no hubo". */
private fun connectionDay(seen: List<ConnectionReading>): ConnectionDay? =
    if (seen.isEmpty()) {
        null
    } else {
        ConnectionDay(
            readings = seen.size,
            wifi = seen.count { it.wifi },
            mobile = seen.count { it.mobile },
            offline = seen.count { it.offline },
            vpn = seen.count { it.vpn },
            privateDns = seen.count { it.privateDns == true },
            privateDnsReadings = seen.count { it.privateDns != null },
        )
    }

/**
 * Lo que se anota de la conexión. [active] es la red que Android está usando; si no la dio y aun así hay
 * alguna con internet ([anyInternet]) no se sabe cuál es, así que no se anota nada en vez de "sin conexión".
 */
fun connectionReading(active: ActiveNetwork?, anyInternet: Boolean, vpn: Boolean): ConnectionReading? = when {
    active != null ->
        ConnectionReading(active.wifi, active.mobile, offline = false, vpn = vpn, privateDns = active.privateDns)
    anyInternet -> null
    else -> ConnectionReading(wifi = false, mobile = false, offline = true, vpn = vpn, privateDns = null)
}
