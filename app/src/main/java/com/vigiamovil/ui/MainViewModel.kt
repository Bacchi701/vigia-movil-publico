package com.vigiamovil.ui

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.CollectResult
import com.vigiamovil.data.Grants
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.common.load
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainState(
    val grants: Grants,
    val collecting: Boolean = false,
    /** Resultado de la última lectura hecha desde que se abrió la app. */
    val lastResult: CollectResult? = null,
    /** Sube con cada lectura: las pantallas que muestran el historial se vuelven a cargar. */
    val version: Int = 0,
)

private const val STALE_MILLIS = 10 * 60_000L

class MainViewModel(
    private val repository: VigiaRepository,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) : ViewModel() {
    private val mutable = MutableStateFlow(MainState(repository.grants()))
    val state = mutable.asStateFlow()

    /** Cuándo fue la última lectura y con qué permisos. */
    private var lastAttempt: Pair<Long, Grants>? = null

    /** Al abrir o volver a la app: lee si hace rato que no lo hace o si cambiaron los permisos. */
    fun onResume() {
        val grants = repository.grants()
        mutable.update { it.copy(grants = grants) }
        val last = lastAttempt
        if (last == null || last.second != grants || clock() - last.first > STALE_MILLIS) collect()
    }

    /** `false`: Android puede espaciar la lectura periódica. */
    fun batteryUnrestricted(): Boolean = repository.batteryUnrestricted()

    fun collect() {
        if (mutable.value.collecting) return
        lastAttempt = clock() to repository.grants()
        mutable.update { it.copy(collecting = true) }
        viewModelScope.launch {
            // Los informes lentos pueden tardar: lo ya guardado se muestra sin esperarlos.
            val onSaved = { mutable.update { it.copy(version = it.version + 1) } }
            val result = (load { repository.collectNow(onSaved) } as? Load.Ready)?.value
                ?: CollectResult(newEvents = 0, newAlerts = 0, issue = UnavailableReason.FAILED)
            mutable.update { it.copy(collecting = false, lastResult = result, version = it.version + 1) }
        }
    }
}
