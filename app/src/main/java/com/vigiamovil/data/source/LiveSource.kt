package com.vigiamovil.data.source

import android.os.SystemClock
import com.vigiamovil.core.logic.SharedReading
import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.RunningOps
import com.vigiamovil.core.model.RunningProcess
import com.vigiamovil.core.parse.parseProcesses
import com.vigiamovil.core.parse.parseRunningOps
import com.vigiamovil.core.parse.parseSensorConnections
import com.vigiamovil.data.Grants
import com.vigiamovil.data.system.SystemDump

/**
 * Lo que pasa ahora: los procesos en marcha y lo que se está usando. Solo lo piden las pantallas, mientras
 * están visibles. No se reutiliza un resultado anterior: solo se comparte la lectura que ya esté en marcha.
 */
class LiveSource(private val dump: SystemDump) {
    private val processReport = SharedReading(0, SystemClock::elapsedRealtime) {
        dump.read("activity", "processes") { parseProcesses(it) }
    }
    private val opsReport = SharedReading(0, SystemClock::elapsedRealtime) {
        dump.read("appops") { parseRunningOps(it) }
    }
    private val sensorReport = SharedReading(0, SystemClock::elapsedRealtime) {
        dump.read("sensorservice") { parseSensorConnections(it) }
    }

    fun processes(grants: Grants): Reading<List<RunningProcess>> =
        readIf(grants.dump && grants.usageStats) { processReport.get() }

    fun runningOps(grants: Grants): Reading<RunningOps> =
        readIf(grants.dump && grants.usageStats) { opsReport.get() }

    /** Nunca sin `DUMP` concedido: el servicio de sensores recuerda la negativa hasta reiniciar el teléfono. */
    fun sensors(grants: Grants): Reading<List<ActiveUse>> = readIf(grants.dump) { sensorReport.get() }
}
