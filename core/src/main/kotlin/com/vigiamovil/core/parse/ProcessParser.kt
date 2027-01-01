package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.RunningProcess

/**
 * `*APP* UID 10190 ProcessRecord{hash pid:nombre/u0a190}`. El nombre puede llevar `:`. Las llaves van siempre
 * escapadas: el motor de Android no admite una suelta que el del PC sí.
 */
private val HEADER = Regex("""  \*(?:APP|PERS)\* UID \d+ ProcessRecord\{[0-9a-f]+ (\d+):([^ \}]+)/[^/ \}]+\}""")

/** Lo que se va juntando de un registro. */
private class Record(val pid: Int, val name: String) {
    var uid: Int? = null
    var packages: List<String>? = null
    var stateCode: Int? = null
    var pssBytes: Long? = null
    var pssAgeMillis: Long? = null
    val services = ArrayList<String>()
}

/**
 * Lee `dumpsys activity processes` en una sola pasada. Los registros van con sangría 2 y su contenido, más
 * adentro; la lista termina donde empieza la sección siguiente. Una lista más corta de la real parecería
 * completa: si el informe se corta o algún registro no se entiende, no se entrega nada.
 */
fun parseProcesses(lines: Sequence<String>): Reading<List<RunningProcess>> {
    val processes = ArrayList<RunningProcess>()
    var record: Record? = null
    var inServices = false
    var ended = false
    var broken = false
    var denied = false

    fun close() {
        val read = record ?: return
        record = null
        val uid = read.uid
        val packages = read.packages
        val code = read.stateCode
        if (uid == null || packages == null || code == null) {
            broken = true
            return
        }
        // Un proceso que ya no existe o de estado desconocido no está en marcha que se sepa.
        val state = processState(code) ?: return
        processes += RunningProcess(
            read.pid, uid, read.name, packages, state, read.pssBytes,
            read.pssAgeMillis.takeIf { read.pssBytes != null }, read.services,
        )
    }

    for (line in lines) {
        if (isDenial(line)) denied = true
        val start = line.indexOfFirst { it != ' ' }
        // Android deja alguna línea suelta con sangría 1 dentro de los registros (`setSvc=`).
        if (start < 0 || start == 1) continue
        if (start <= 2) {
            close()
            val header = line.startsWith("  *APP* ") || line.startsWith("  *PERS* ")
            ended = !header
            if (header) {
                val match = HEADER.matchEntire(line.trimEnd())
                if (match == null) {
                    broken = true
                } else {
                    record = Record(match.groupValues[1].toInt(), match.groupValues[2])
                    inServices = false
                }
            }
            continue
        }
        val current = record ?: continue
        if (inServices && start > 4) {
            // "- ServiceRecord{hash u0 paquete/.Clase}"
            if (line.startsWith("- ServiceRecord{", start)) {
                val component = line.substringAfter('{').substringBefore('}').split(' ').getOrNull(2)
                if (component != null) current.services += component
            }
            continue
        }
        inServices = false
        if (start != 4) continue
        when {
            // En un proceso aislado, el primer `uid=` es el de la app que lo pidió.
            line.startsWith("user #", start) -> current.uid = value(line, " uid=")?.toIntOrNull()
            line.startsWith("packageList={", start) ->
                current.packages = line.substringAfter('{').substringBefore('}').split(", ").filter { it.isNotEmpty() }
            line.startsWith("lastPssTime=", start) -> current.pssAgeMillis = age(value(line, "lastPssTime="))
            // Cero es que no se ha medido.
            line.startsWith("lastPss=", start) ->
                current.pssBytes = value(line, "lastPss=")?.let(::parseSize)?.takeIf { it > 0 }
            line.startsWith("curProcState=", start) -> current.stateCode = value(line, "curProcState=")?.toIntOrNull()
            line.startsWith("Services:", start) -> inServices = true
        }
    }
    close()

    return if (processes.isEmpty() || broken || !ended) unrecognised(denied) else Reading.Available(processes)
}

/** Lo que sigue a [name] hasta el siguiente espacio. */
private fun value(line: String, name: String): String? {
    val found = line.indexOf(name)
    return if (found < 0) null else line.substring(found + name.length).substringBefore(' ')
}

/** `-36m30s374ms`: hace cuánto. `--` es que nunca. */
private fun age(text: String?): Long? = when {
    text == null -> null
    text.startsWith("-") -> parseDuration(text.substring(1))
    else -> parseDuration(text)
}

/** `ActivityManager.PROCESS_STATE_*` de Android 14. */
private fun processState(code: Int): ProcessState? = when (code) {
    0, 1 -> ProcessState.PERSISTENT
    // 12: la app de delante con la pantalla apagada.
    2, 12 -> ProcessState.FOREGROUND
    4 -> ProcessState.FOREGROUND_SERVICE
    // 3: enlazado por la app de delante. 5: como un servicio en primer plano, pero por un enlace del sistema.
    3, 5 -> ProcessState.BOUND
    6 -> ProcessState.VISIBLE
    in 7..15 -> ProcessState.BACKGROUND
    in 16..19 -> ProcessState.CACHED
    else -> null
}
