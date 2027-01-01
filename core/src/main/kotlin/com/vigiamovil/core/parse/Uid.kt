package com.vigiamovil.core.parse

/** `u<usuario><tipo><número>`, como abrevia Android los UID. */
private val SHORT_UID = Regex("""u(\d+)(ai|a|i|s)(\d+)""")

/** `u0a190` → 10190, `1000` → 1000, `u10a5` → 1010005. `null` si no es un UID. */
fun parseUid(text: String): Int? {
    text.toIntOrNull()?.let { return it }
    val (user, type, number) = SHORT_UID.matchEntire(text)?.destructured ?: return null
    val base = when (type) {
        "a" -> 10_000 // app
        "i" -> 99_000 // proceso aislado
        "ai" -> 90_000 // proceso aislado de la zygote de una app
        else -> 0 // sistema
    }
    return user.toInt() * 100_000 + base + number.toInt()
}
