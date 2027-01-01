package com.vigiamovil.ui.screens

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vigiamovil.core.model.Reading
import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.load
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Pasado este tiempo, una medida ya leída se vuelve a pedir al volver a ella. */
private const val STALE_MILLIS = 60_000L

/**
 * Las medidas por las que se ordenan las apps instaladas. Cada una cuesta lo suyo (el espacio es una consulta
 * por app): se piden solo al elegirlas y nunca dos veces a la vez.
 */
class AppMetricViewModel(
    private val repository: VigiaRepository,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {
    private val mutable = MutableStateFlow<Map<AppMetric, Load<Reading<Map<String, Long>>>>>(emptyMap())
    val values = mutable.asStateFlow()
    private val jobs = HashMap<AppMetric, Job>()
    private val readAt = HashMap<AppMetric, Long>()

    /** Al elegir una medida o volver a ella: la pide si no la tiene o si tiene más de un minuto. */
    fun open(metric: AppMetric) {
        val known = (mutable.value[metric] as? Load.Ready)?.value is Reading.Available
        val at = readAt[metric]
        if (!known || at == null || clock() - at > STALE_MILLIS) refresh(metric)
    }

    /** La pide de nuevo; si ya se está leyendo, no lanza otra lectura. */
    fun refresh(metric: AppMetric) {
        if (jobs[metric]?.isActive == true) return
        // Si no se tenía el dato, que se vea que se está intentando. Si se tenía, sigue a la vista mientras tanto.
        if ((mutable.value[metric] as? Load.Ready)?.value !is Reading.Available) {
            mutable.update { it + (metric to Load.Loading) }
        }
        jobs[metric] = viewModelScope.launch {
            val value = load { repository.appMetric(metric) }
            readAt[metric] = clock()
            mutable.update { it + (metric to value) }
        }
    }
}
