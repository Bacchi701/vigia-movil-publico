package com.vigiamovil.core.control

/** Un proceso, por su número y cuándo arrancó: el número se reutiliza. */
data class ProcessKey(val pid: Int, val startTicks: Long)

private const val QUICK_TRIES = 3
private const val SLOW_EVERY = 10

/**
 * Qué app pidió cada proceso aislado. Preguntarlo con [lookup] es caro: lo sabido se recuerda, y lo que Android
 * aún no dice se vuelve a preguntar en las siguientes muestras y después solo de vez en cuando.
 */
class IsolatedHosts(private val lookup: () -> Map<Int, Int>?) {
    private val known = HashMap<ProcessKey, Int>()
    private val waited = HashMap<ProcessKey, Int>()

    /** UID de la app anfitriona de cada proceso de [isolated] del que se sabe, por número de proceso. */
    fun hostsOf(isolated: List<ProcessKey>): Map<Int, Int> {
        val missing = isolated.filterNot(known::containsKey)
        val due = missing.any { key ->
            val samples = waited[key] ?: 0
            samples < QUICK_TRIES || samples % SLOW_EVERY == 0
        }
        if (due) {
            lookup()?.let { found -> missing.forEach { key -> found[key.pid]?.let { known[key] = it } } }
        }
        missing.forEach { waited[it] = (waited[it] ?: 0) + 1 }
        return isolated.mapNotNull { key -> known[key]?.let { key.pid to it } }.toMap()
    }
}
