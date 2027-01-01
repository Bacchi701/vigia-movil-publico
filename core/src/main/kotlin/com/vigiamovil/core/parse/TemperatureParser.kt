package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.core.model.UnavailableReason

private val SENSOR = Regex("""Temperature\{mValue=([^,]+), mType=(-?\d+), mName=(.*), mStatus=""")

/** Voltaje, corriente y porcentaje de batería: Android los lista aquí, pero no son grados. */
private val NOT_DEGREES = 6..8

/** Lee `dumpsys thermalservice`: las temperaturas actuales del hardware o, si no hay, las guardadas. */
fun parseTemperatures(lines: Sequence<String>): Reading<List<Temperature>> {
    val current = ArrayList<Temperature>()
    val cached = ArrayList<Temperature>()
    var block: MutableList<Temperature>? = null
    var sensorsSeen = false
    var denied = false

    for (line in lines) {
        if (isDenial(line)) denied = true
        if (line.firstOrNull()?.isWhitespace() != true) {
            block = when {
                line.startsWith("Current temperatures from HAL:") -> current
                line.startsWith("Cached temperatures:") -> cached
                else -> null
            }
            continue
        }
        val target = block ?: continue
        val (value, type, name) = SENSOR.find(line)?.destructured ?: continue
        sensorsSeen = true
        val celsius = value.toDoubleOrNull() ?: continue
        val code = type.toInt()
        // Un sensor sin lectura informa 0.0.
        if (code !in NOT_DEGREES && celsius > 0) target += Temperature(name, code, celsius)
    }

    val temperatures = current.ifEmpty { cached }
    return when {
        temperatures.isNotEmpty() -> Reading.Available(temperatures)
        sensorsSeen -> Reading.Unavailable(UnavailableReason.FAILED)
        else -> unrecognised(denied)
    }
}
