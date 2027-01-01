package com.vigiamovil.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot

/* Para las listas que se reordenan solas cuando llegan datos. */

private class Held<T>(var value: T)

/**
 * Mientras se está desplazando la lista se sigue mostrando lo que había: cambiar el orden bajo el dedo la haría
 * saltar, y recolocarla en ese momento cortaría el desplazamiento. Con otra [key] no se conserva nada.
 */
@Composable
fun <T> heldWhileScrolling(listState: LazyListState, latest: T, key: Any? = null): T {
    val held = remember(key) { Held(latest) }
    if (!listState.isScrollInProgress) held.value = latest
    return held.value
}

/**
 * Al cambiar [data], la lista se queda en la misma posición. Sin esto seguiría a la fila que estaba arriba si
 * cambia de puesto, y la pantalla saltaría sola. Con `null` no hay nada que recolocar.
 */
@Composable
fun KeepPosition(listState: LazyListState, data: Any?) {
    remember(data) {
        // Sin observar: si no, se recompondría la pantalla en cada desplazamiento.
        Snapshot.withoutReadObservation {
            if (data != null && !listState.isScrollInProgress) {
                listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            }
        }
        data
    }
}
