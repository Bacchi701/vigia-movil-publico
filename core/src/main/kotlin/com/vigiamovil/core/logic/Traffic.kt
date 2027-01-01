package com.vigiamovil.core.logic

import com.vigiamovil.core.model.DataUsage
import com.vigiamovil.core.model.DayRange
import com.vigiamovil.core.model.TrafficBucket
import java.time.Instant
import java.time.ZoneId

/** Los últimos [count] días locales, el más reciente primero. El de hoy termina en [nowMillis]. */
fun lastDays(nowMillis: Long, count: Int, zone: ZoneId): List<DayRange> {
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    var end = nowMillis
    return (0 until count).map { back ->
        val day = today.minusDays(back.toLong())
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        DayRange(day.toEpochDay(), start, end).also { end = start }
    }
}

/**
 * El tráfico de un periodo, o `null` si no hay ni un byte anotado: puede que no lo hubiera, que el
 * teléfono estuviera apagado o que Android ya no lo guarde, y no se distingue.
 */
fun recordedUsage(wifiBytes: Long, mobileBytes: Long): DataUsage? =
    if (wifiBytes == 0L && mobileBytes == 0L) null else DataUsage(wifiBytes, mobileBytes)

/**
 * Los tramos sumados por día local: cada uno va al día en que cae su mitad, sin pasar de [nowMillis] (el tramo
 * en curso termina en el futuro). Sin datos no hay día.
 */
fun usageByDay(buckets: List<TrafficBucket>, zone: ZoneId, nowMillis: Long): Map<Long, DataUsage> =
    buckets
        .filter { it.wifiBytes > 0 || it.mobileBytes > 0 }
        .groupBy { epochDay(minOf(it.startMillis + (it.endMillis - it.startMillis) / 2, nowMillis), zone) }
        .mapValues { (_, day) -> DataUsage(day.sumOf { it.wifiBytes }, day.sumOf { it.mobileBytes }) }

/**
 * Bytes por segundo entre dos lecturas de un contador. `null` si falta alguna (Android responde -1), si el
 * contador retrocedió o si no pasó tiempo.
 */
fun bytesPerSecond(before: Long?, after: Long?, elapsedMillis: Long): Long? =
    if (before == null || after == null || before < 0 || after < before || elapsedMillis <= 0) {
        null
    } else {
        (after - before) * 1000 / elapsedMillis
    }
