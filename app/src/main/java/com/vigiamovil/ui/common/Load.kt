package com.vigiamovil.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.vigiamovil.VigiaApplication
import com.vigiamovil.data.VigiaRepository
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** El estado de una lectura en pantalla. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data object Failed : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
}

/** Un fallo al leer se muestra como error con "Reintentar", nunca como una lista vacía. */
suspend fun <T> load(block: suspend () -> T): Load<T> = try {
    Load.Ready(block())
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    Load.Failed
}

/** Lee un dato y permite releerlo. Mientras relee, conserva en pantalla lo que ya tenía. */
class Loader<T>(private val read: suspend () -> T) : ViewModel() {
    private val mutable = MutableStateFlow<Load<T>>(Load.Loading)
    val state = mutable.asStateFlow()
    private var job: Job? = null

    fun reload() {
        job?.cancel()
        job = viewModelScope.launch { mutable.value = load(read) }
    }
}

/** Un ViewModel de la actividad, con el repositorio del [com.vigiamovil.AppContainer]. */
@Composable
inline fun <reified V : ViewModel> repositoryViewModel(
    key: String? = null,
    crossinline create: CreationExtras.(VigiaRepository) -> V,
): V = viewModel(
    key = key,
    factory = viewModelFactory {
        initializer { create((this[APPLICATION_KEY] as VigiaApplication).container.repository) }
    },
)

/** [key] distingue un lector de otro: no puede repetirse entre datos distintos. */
@Composable
fun <T> loader(key: String, read: suspend VigiaRepository.() -> T): Loader<T> =
    repositoryViewModel(key) { repository -> Loader { repository.read() } }
