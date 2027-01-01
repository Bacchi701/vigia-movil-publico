package com.vigiamovil.core.parse

private val DURATION = Regex("""(\d+(ms|d|h|m|s))+""")
private val DURATION_PART = Regex("""(\d+)(ms|d|h|m|s)""")

/** `1d2h3m4s5ms` (o `0`), como escribe Android las duraciones, sin el signo. `null` si no es una. */
internal fun parseDuration(text: String): Long? {
    if (text == "0") return 0
    if (!DURATION.matches(text)) return null
    return DURATION_PART.findAll(text).sumOf { part ->
        val (amount, unit) = part.destructured
        amount.toLong() * when (unit) {
            "d" -> 86_400_000L
            "h" -> 3_600_000L
            "m" -> 60_000L
            "s" -> 1_000L
            else -> 1L
        }
    }
}

/** `264MB`, `5,1MB` o `0,00`: con coma o punto según el idioma y unidades de 1024. */
internal fun parseSize(text: String): Long? {
    val number = text.dropLastWhile { it.isLetter() }
    val unit = when (text.substring(number.length)) {
        "" -> 1L
        "KB" -> 1L shl 10
        "MB" -> 1L shl 20
        "GB" -> 1L shl 30
        "TB" -> 1L shl 40
        else -> return null
    }
    return number.replace(',', '.').toDoubleOrNull()?.let { (it * unit).toLong() }
}
