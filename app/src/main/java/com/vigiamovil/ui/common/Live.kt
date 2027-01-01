package com.vigiamovil.ui.common

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import com.vigiamovil.data.VigiaRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Un dato de ahora, que se relee mientras la pantalla está a la vista. Nunca hay dos lecturas a la vez: quien
 * pide otra espera la que está en marcha. Un informe no se puede cortar a medias, así que la lectura termina
 * aunque se salga de la pantalla. Al volver, lo de hace más de [keepMillis] no se enseña mientras se relee.
 */
class Live<T>(
    private val keepMillis: Long,
    private val clock: () -> Long,
    private val read: suspend () -> T,
) : ViewModel() {
    private val mutable = MutableStateFlow<Load<T>>(Load.Loading)
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var readAt: Long? = null

    /** Lee una vez; si ya hay una lectura en marcha, es esa. */
    fun refresh(): Job = job?.takeIf { it.isActive } ?: viewModelScope.launch {
        mutable.value = load(read)
        readAt = clock()
    }.also { job = it }

    /** Llamar solo con la pantalla a la vista: lee, espera y repite hasta que se cancela. */
    suspend fun poll(everyMillis: Long) {
        // Lo de hace rato no puede pasar por lo de ahora.
        if (readAt?.let { clock() - it > keepMillis } == true) mutable.value = Load.Loading
        while (true) {
            refresh().join()
            delay(everyMillis)
        }
    }
}

/** [key] distingue un dato de otro: no puede repetirse, tampoco con las de [loader]. */
@Composable
fun <T> live(key: String, keepMillis: Long, read: suspend VigiaRepository.() -> T): Live<T> =
    repositoryViewModel(key) { repository -> Live(keepMillis, SystemClock::elapsedRealtime) { repository.read() } }

/** Ejecuta [block] solo con la pantalla a la vista: al salir o apagarla se cancela, y al volver empieza de nuevo. */
@Composable
fun WhileResumed(key: Any, block: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, key) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { block() }
    }
}
