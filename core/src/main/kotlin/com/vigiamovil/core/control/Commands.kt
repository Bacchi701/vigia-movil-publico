package com.vigiamovil.core.control

/**
 * Las únicas órdenes que Vigía manda con permisos de consola (Shizuku). Cada una es una lista de argumentos
 * fija: nada pasa por un intérprete, y los datos variables se comprueban antes. Si algo no cuadra, `null`.
 */
sealed interface Command {
    data class ForceStop(val packageName: String) : Command
    data class Revoke(val packageName: String, val permission: String) : Command
    data class Restrict(val packageName: String, val restricted: Boolean) : Command
    data class ReadRestriction(val packageName: String) : Command

    /** Uno de los tres permisos que antes se daban desde el PC. */
    data class GrantSelf(val packageName: String, val permission: String) : Command
}

/** Los permisos que Vigía puede darse a sí misma; ningún otro. */
val selfPermissions = listOf(
    "android.permission.DUMP",
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.BATTERY_STATS",
)

private val PACKAGE = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+""")

fun isPackageName(text: String): Boolean = PACKAGE.matches(text)

/** Permisos de Android de los que se pueden quitar: nombres completos, sin espacios ni signos raros. */
private val PERMISSION = Regex("""android(\.[A-Za-z_][A-Za-z0-9_]*)+""")

private const val BACKGROUND_OP = "RUN_ANY_IN_BACKGROUND"

/** "Acceso a todos los archivos" no es un permiso que `pm` quite, sino una operación de AppOps. */
private const val ALL_FILES = "android.permission.MANAGE_EXTERNAL_STORAGE"

/** Informe del que sale qué app pidió cada proceso aislado. No lleva datos variables. */
val processReportArgv = listOf("dumpsys", "-t", "5", "activity", "processes")

fun Command.argv(): List<String>? {
    val packageName = when (this) {
        is Command.ForceStop -> packageName
        is Command.Revoke -> packageName
        is Command.Restrict -> packageName
        is Command.ReadRestriction -> packageName
        is Command.GrantSelf -> packageName
    }
    if (!isPackageName(packageName)) return null
    return when (this) {
        is Command.ForceStop -> listOf("am", "force-stop", packageName)
        is Command.Revoke -> if (permission == ALL_FILES) {
            listOf("cmd", "appops", "set", "--uid", packageName, "MANAGE_EXTERNAL_STORAGE", "deny")
        } else {
            listOf("pm", "revoke", packageName, permission).takeIf { PERMISSION.matches(permission) }
        }
        is Command.Restrict ->
            listOf("cmd", "appops", "set", packageName, BACKGROUND_OP, if (restricted) "ignore" else "allow")
        is Command.ReadRestriction -> listOf("cmd", "appops", "get", packageName, BACKGROUND_OP)
        is Command.GrantSelf ->
            listOf("pm", "grant", packageName, permission).takeIf { permission in selfPermissions }
    }
}

/**
 * Lee la respuesta de [Command.ReadRestriction]: `true` si la app no puede trabajar en segundo plano, `false`
 * si puede y `null` si la respuesta no se entiende.
 */
fun parseRestriction(output: String): Boolean? {
    val line = output.lineSequence().map(String::trim).firstOrNull { it.startsWith("$BACKGROUND_OP:") }
    if (line == null) return if (output.trim().startsWith("No operations")) false else null
    return when (line.substringAfter(':').trim().substringBefore(';').trim()) {
        "ignore", "deny" -> true
        "allow", "default" -> false
        else -> null
    }
}
