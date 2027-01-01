package com.vigiamovil.ui.common

import android.content.Context
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.vigiamovil.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** La app está en español aunque el teléfono esté en otro idioma. */
val SPANISH: Locale = Locale.forLanguageTag("es")

fun startOfToday(zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()

// Se crean una sola vez: cada fila de una lista pide los suyos.
private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", SPANISH)
private val LONG_DAY_WITH_YEAR = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", SPANISH)
private val SHORT_DAY = DateTimeFormatter.ofPattern("d MMM", SPANISH)
private val DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", SPANISH)
private val CLOCK_24 = DateTimeFormatter.ofPattern("H:mm", SPANISH)
private val CLOCK_12 = DateTimeFormatter.ofPattern("h:mm a", SPANISH)

/** Fechas, duraciones y tamaños como se muestran en pantalla. */
class Formats(private val context: Context) {
    private val zone = ZoneId.systemDefault()
    private val clock = if (DateFormat.is24HourFormat(context)) CLOCK_24 else CLOCK_12

    private fun at(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(zone)

    fun time(millis: Long): String = clock.format(at(millis))

    fun date(day: LocalDate): String = DATE.format(day)

    /** El día, con el año: para fechas que pueden ser de hace mucho. */
    fun date(millis: Long): String = DATE.format(at(millis))

    /** "Hoy", "Ayer" o el día con su nombre. */
    fun day(epochDay: Long): String {
        val day = LocalDate.ofEpochDay(epochDay)
        val today = LocalDate.now(zone)
        return when (day) {
            today -> context.getString(R.string.today)
            today.minusDays(1) -> context.getString(R.string.yesterday)
            else -> (if (day.year == today.year) LONG_DAY else LONG_DAY_WITH_YEAR).format(day)
                .replaceFirstChar { it.titlecase(SPANISH) }
        }
    }

    /** "hoy 10:32", "ayer 22:10" o "22 dic 10:32". */
    fun dateTime(millis: Long): String {
        val moment = at(millis)
        val today = LocalDate.now(zone)
        val day = when (moment.toLocalDate()) {
            today -> context.getString(R.string.today).lowercase(SPANISH)
            today.minusDays(1) -> context.getString(R.string.yesterday).lowercase(SPANISH)
            else -> SHORT_DAY.format(moment)
        }
        return "$day ${clock.format(moment)}"
    }

    fun duration(millis: Long): String {
        val seconds = millis / 1000
        return when {
            seconds < 1 -> context.getString(R.string.duration_under_second)
            seconds < 60 -> context.getString(R.string.duration_seconds, seconds)
            seconds < 3600 -> context.getString(R.string.duration_minutes, seconds / 60)
            else -> context.getString(R.string.duration_hours, seconds / 3600, seconds % 3600 / 60)
        }
    }

    fun bytes(bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    fun milliampHours(value: Double): String = context.getString(R.string.value_mah, "%.1f".format(SPANISH, value))

    fun celsius(value: Double): String = context.getString(R.string.value_celsius, "%.1f".format(SPANISH, value))
}

@Composable
fun rememberFormats(): Formats {
    val context = LocalContext.current
    return remember(context) { Formats(context) }
}
