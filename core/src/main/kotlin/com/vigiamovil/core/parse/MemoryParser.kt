package com.vigiamovil.core.parse

import com.vigiamovil.core.model.ProcessMemory
import com.vigiamovil.core.model.Reading

/**
 * Lee `dumpsys procstats --hours 24`: por cada proceso, la media de PSS y RSS de su línea `TOTAL:`.
 * Los procesos sin mediciones de memoria se omiten.
 */
fun parseMemory(lines: Sequence<String>): Reading<List<ProcessMemory>> {
    val processes = ArrayList<ProcessMemory>()
    var name: String? = null
    var uid: Int? = null
    var denied = false

    for (line in lines) {
        if (isDenial(line)) denied = true
        val start = line.indexOfFirst { it != ' ' }
        when {
            start < 0 -> continue
            // Otra parte del informe: lo que siga ya no es del último proceso.
            start == 0 -> name = null
            line.startsWith("* ", start) -> {
                // "* nombre / u0a190 / v1:"
                val parts = line.substring(start + 2).split(" / ")
                name = parts[0]
                uid = parts.getOrNull(1)?.let(::parseUid)
            }
            line.startsWith("TOTAL: ", start) -> {
                // "(minPss-medPss-maxPss/minUss-medUss-maxUss/minRss-medRss-maxRss over N)"
                val open = line.indexOf('(', start)
                val over = line.indexOf(" over ", start)
                if (open < 0 || over < open) continue
                val groups = line.substring(open + 1, over).split('/')
                if (groups.size != 3) continue
                processes += ProcessMemory(
                    processName = name ?: continue,
                    uid = uid ?: continue,
                    pssBytes = averageBytes(groups[0]) ?: continue,
                    rssBytes = averageBytes(groups[2]) ?: continue,
                )
            }
        }
    }

    return if (processes.isEmpty()) unrecognised(denied) else Reading.Available(processes)
}

/** El valor central de `mín-media-máx`. */
private fun averageBytes(group: String): Long? = group.split('-').getOrNull(1)?.let(::parseSize)
