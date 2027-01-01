package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UidBattery

/** Lee de `dumpsys batterystats --charged` los mAh estimados por UID. */
fun parseBattery(lines: Sequence<String>): Reading<List<UidBattery>> {
    val uses = ArrayList<UidBattery>()
    var sectionIndent = -1
    var denied = false

    for (line in lines) {
        if (isDenial(line)) denied = true
        val start = line.indexOfFirst { it != ' ' }
        if (start < 0) continue
        if (line.startsWith("Estimated power use (mAh):", start)) {
            sectionIndent = start
        } else if (start <= sectionIndent) {
            break // terminó la sección
        } else if (sectionIndent >= 0 && line.startsWith("UID ", start)) {
            // "UID u0a190: 12,3 ( ... )"
            val colon = line.indexOf(':', start)
            if (colon < 0) continue
            val uid = parseUid(line.substring(start + 4, colon)) ?: continue
            val value = line.substring(colon + 1).trimStart().substringBefore(' ')
            uses += UidBattery(uid, value.replace(',', '.').toDoubleOrNull() ?: continue)
        }
    }

    return if (uses.isEmpty()) unrecognised(denied) else Reading.Available(uses)
}
