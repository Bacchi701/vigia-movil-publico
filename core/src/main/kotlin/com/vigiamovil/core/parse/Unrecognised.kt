package com.vigiamovil.core.parse

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason

/** Respuesta del sistema cuando falta un permiso. Va siempre al principio de la línea. */
internal fun isDenial(line: String): Boolean =
    line.firstOrNull()?.isWhitespace() == false &&
        (line.startsWith("Permission Denial") || line.contains("can't dump", ignoreCase = true))

/** Motivo cuando de un informe no se pudo sacar ningún dato. */
internal fun unrecognised(denied: Boolean): Reading.Unavailable = Reading.Unavailable(
    if (denied) UnavailableReason.MISSING_PERMISSION else UnavailableReason.UNKNOWN_FORMAT,
)
