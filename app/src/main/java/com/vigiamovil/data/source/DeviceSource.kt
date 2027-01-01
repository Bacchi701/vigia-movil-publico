package com.vigiamovil.data.source

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.vigiamovil.data.DeviceSample
import com.vigiamovil.data.RamSample

/** Estado del teléfono ahora. Es barato: solo se pide mientras la pantalla está visible. */
class DeviceSource(private val context: Context, private val storage: StorageSource) {
    private val battery = context.getSystemService(BatteryManager::class.java)
    private val activity = context.getSystemService(ActivityManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)

    /** `true` si la batería de Vigía está "Sin restricciones": Android no le espacia la lectura periódica. */
    fun batteryUnrestricted(): Boolean = power.isIgnoringBatteryOptimizations(context.packageName)

    /** Solo la memoria: una llamada que no hace medir nada a Android. */
    fun ram(): RamSample {
        val memory = ActivityManager.MemoryInfo().also(activity::getMemoryInfo)
        return RamSample(memory.totalMem, memory.availMem)
    }

    /** Todo el estado. El almacenamiento libre le cuesta a Android recorrer las apps: no pedirlo de más. */
    fun sample(): DeviceSample {
        // Aviso permanente de Android: sin receptor, solo devuelve el último.
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extra(name: String): Int? =
            status?.getIntExtra(name, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }

        val level = extra(BatteryManager.EXTRA_LEVEL)
        val scale = extra(BatteryManager.EXTRA_SCALE)?.takeIf { it > 0 }
        val memory = ram()

        // Los teléfonos que no informan un dato suelen devolver 0.
        return DeviceSample(
            batteryPercent = if (level != null && scale != null) level * 100 / scale else null,
            batteryCelsius = extra(BatteryManager.EXTRA_TEMPERATURE)?.takeIf { it > 0 }?.let { it / 10.0 },
            batteryMicroAmps = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                .takeIf { it != Int.MIN_VALUE && it != 0 },
            chargeCycles = extra(BatteryManager.EXTRA_CYCLE_COUNT)?.takeIf { it > 0 },
            charging = battery.isCharging,
            ramTotalBytes = memory.totalBytes,
            ramAvailableBytes = memory.availableBytes,
            storageTotalBytes = storage.totalBytes(),
            storageFreeBytes = storage.freeBytes(),
            thermalStatus = power.currentThermalStatus,
        )
    }
}
