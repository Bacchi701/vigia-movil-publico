package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensorKind

private val TOTAL = Regex("""(\d+) active connections""")
private val CLIENT_UID = Regex("""\| uid (\d+) \|""")

/** De la lista de sensores: "0x0000000b) nombre | fabricante | ver: 1 | type: android.sensor.x(1) | …". */
private val LISTED = Regex("""(0x[0-9a-f]+)\).*\| type: +\S+\((\d+)\) \|.*""")

/** `Sensor.TYPE_*` de Android. Los propios de cada fabricante quedan como [SensorKind.OTHER]. */
private fun kindOf(type: Int?): SensorKind = when (type) {
    // Acelerómetro, giroscopio, gravedad, aceleración y los que avisan de que el teléfono se mueve.
    1, 4, 9, 10, 16, 17, 22, 29, 30, 35 -> SensorKind.MOTION
    3, 11, 15, 27 -> SensorKind.ORIENTATION
    // Los que se apoyan en el campo magnético: saben hacia dónde apunta.
    2, 14, 20 -> SensorKind.COMPASS
    8 -> SensorKind.PROXIMITY
    5 -> SensorKind.LIGHT
    18, 19 -> SensorKind.STEPS
    21, 31 -> SensorKind.HEART
    else -> SensorKind.OTHER
}

/**
 * Lee de `dumpsys sensorservice` la sección de conexiones activas: quién tiene cada sensor activado. Eso no
 * dice que esté recibiendo datos: Android no se los entrega a las apps inactivas. De cada conexión da el UID,
 * no el paquete, y la clase de sensor sale de la lista que va antes. El informe dice cuántas conexiones hay:
 * si no se leen todas y cada una con su UID, no se entrega nada. Con los sensores apagados por privacidad no
 * se le entrega nada a nadie, y la lista es vacía.
 */
fun parseSensorConnections(lines: Sequence<String>): Reading<List<ActiveUse>> {
    val uses = ArrayList<ActiveUse>()
    val types = HashMap<String, Int>()
    var total: Int? = null
    var connections = 0
    var owners = 0
    var uid: Int? = null
    var sensorsOff = false
    var ended = false
    var broken = false
    var denied = false

    for (line in lines) {
        if (isDenial(line)) denied = true
        val text = line.trim()
        when {
            total == null -> {
                if (text == "Sensor Privacy: enabled") sensorsOff = true
                if (text.startsWith("0x")) {
                    LISTED.matchEntire(text)?.destructured?.let { (handle, type) -> types[handle] = type.toInt() }
                }
                total = TOTAL.matchEntire(text)?.groupValues?.get(1)?.toIntOrNull()
            }
            ended -> continue
            text.endsWith(" direct connections") -> ended = true
            text.startsWith("Connection Number:") -> {
                connections++
                uid = null
            }
            "| WakeLockRefCount " in text -> {
                uid = CLIENT_UID.find(text)?.groupValues?.get(1)?.toIntOrNull()
                if (uid != null) owners++
            }
            "| status: active |" in text -> {
                // "nombre del sensor 0x0000000b | status: active | ..."
                val handle = text.substringBefore(" | status: ").substringAfterLast(' ')
                val owner = uid
                if (owner == null) {
                    broken = true
                } else {
                    uses += ActiveUse(LiveUse.SENSOR, null, owner, null, kindOf(types[handle]))
                }
            }
        }
    }

    val complete = ended && connections == total && owners == total && !broken
    if (!complete) return unrecognised(denied)
    return Reading.Available(if (sensorsOff) emptyList() else uses)
}
