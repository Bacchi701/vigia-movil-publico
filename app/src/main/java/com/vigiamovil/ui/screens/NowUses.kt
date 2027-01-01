package com.vigiamovil.ui.screens

import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.data.NowUse

/** Quién usa una cosa ahora: las apps instaladas por ti y, aparte, las del sistema. */
data class NowKind(val kind: LiveUse, val own: List<NowUse>, val system: List<NowUse>)

/**
 * Cámara, micrófono y ubicación salen siempre, aunque nadie las use. Los sensores, solo si se ve alguno: que no
 * venga ninguno no demuestra que nadie los lea, porque su informe puede haber fallado.
 */
fun nowKinds(uses: List<NowUse>): List<NowKind> {
    val byKind = uses.groupBy { it.kind }
    return LiveUse.entries.filter { it != LiveUse.SENSOR || it in byKind }.map { kind ->
        val (system, own) = byKind[kind].orEmpty().partition { it.isSystem }
        NowKind(kind, own, system)
    }
}
