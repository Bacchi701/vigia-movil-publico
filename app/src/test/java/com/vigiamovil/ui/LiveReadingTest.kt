package com.vigiamovil.ui

import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.UnavailableReason
import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.NetSample
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.common.Live
import com.vigiamovil.ui.common.Load
import com.vigiamovil.ui.screens.AppMetricViewModel
import com.vigiamovil.ui.screens.NetworkViewModel
import com.vigiamovil.ui.screens.Speed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Responde a una medida al cabo de [takesMillis]; [asked] anota cada petición. */
private class MetricRepository : VigiaRepository by SlowReportsRepository() {
    val asked = mutableListOf<AppMetric>()
    var takesMillis = 0L
    var answer: Reading<Map<String, Long>> = Reading.Available(mapOf("com.ejemplo.a" to 1L))

    override suspend fun appMetric(metric: AppMetric): Reading<Map<String, Long>> {
        asked += metric
        delay(takesMillis)
        return answer
    }
}

/** Lo que se relee con la pantalla visible y las medidas que se piden al elegirlas. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveReadingTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher, testBody = body)

    private fun <T> TestScope.live(keepMillis: Long, read: suspend () -> T) =
        Live(keepMillis, { testScheduler.currentTime }, read)

    @Test
    fun `it reads again after each wait while visible and stops when it is not`() = test {
        var reads = 0
        val live = live(10_000) { ++reads }

        val visible = launch { live.poll(5_000) }
        advanceTimeBy(12_000)
        assertEquals(3, reads)

        visible.cancel()
        advanceTimeBy(60_000)
        assertEquals(3, reads)
        assertEquals(Load.Ready(3), live.state.value)
    }

    @Test
    fun `a slow reading is never started twice`() = test {
        var started = 0
        val live = live(60_000) {
            started++
            delay(12_000)
            started
        }

        val visible = launch { live.poll(5_000) }
        advanceTimeBy(11_000)
        // Se pulsa "Actualizar", y se sale de la pantalla y se vuelve, sin que la lectura haya acabado.
        live.refresh()
        visible.cancel()
        val again = launch { live.poll(5_000) }
        runCurrent()
        assertEquals(1, started)

        advanceTimeBy(1_001)
        assertEquals(Load.Ready(1), live.state.value)
        advanceTimeBy(5_000)
        assertEquals(2, started)
        again.cancel()
    }

    @Test
    fun `coming back shows what was just read but not something old`() = test {
        var reads = 0
        val live = live(10_000) {
            delay(100)
            ++reads
        }
        var visible = launch { live.poll(5_000) }
        advanceTimeBy(101)
        visible.cancel()

        advanceTimeBy(5_000)
        visible = launch { live.poll(5_000) }
        runCurrent()
        assertEquals(Load.Ready(1), live.state.value)
        advanceTimeBy(101)
        visible.cancel()

        advanceTimeBy(20_000)
        visible = launch { live.poll(5_000) }
        runCurrent()
        assertEquals(Load.Loading, live.state.value)
        visible.cancel()
    }

    @Test
    fun `a measure is read when chosen, kept for a minute and read again on request`() = test {
        val repository = MetricRepository()
        val viewModel = AppMetricViewModel(repository) { testScheduler.currentTime }
        fun settle(action: () -> Unit) {
            action()
            runCurrent()
        }

        settle { viewModel.open(AppMetric.STORAGE) }
        advanceTimeBy(30_000)
        settle { viewModel.open(AppMetric.STORAGE) }
        assertEquals(listOf(AppMetric.STORAGE), repository.asked)
        assertEquals(Load.Ready(repository.answer), viewModel.values.value[AppMetric.STORAGE])

        settle { viewModel.refresh(AppMetric.STORAGE) }
        advanceTimeBy(60_001)
        settle { viewModel.open(AppMetric.STORAGE) }
        settle { viewModel.open(AppMetric.DATA) }
        assertEquals(
            listOf(AppMetric.STORAGE, AppMetric.STORAGE, AppMetric.STORAGE, AppMetric.DATA),
            repository.asked,
        )
    }

    @Test
    fun `a measure in progress is not asked twice and one that was not available is retried`() = test {
        val repository = MetricRepository()
        repository.takesMillis = 5_000
        repository.answer = Reading.Unavailable(UnavailableReason.MISSING_PERMISSION)
        val viewModel = AppMetricViewModel(repository) { testScheduler.currentTime }

        viewModel.open(AppMetric.STORAGE)
        runCurrent()
        viewModel.open(AppMetric.STORAGE)
        viewModel.refresh(AppMetric.STORAGE)
        advanceTimeBy(5_001)
        assertEquals(1, repository.asked.size)

        viewModel.open(AppMetric.STORAGE)
        runCurrent()
        assertEquals(2, repository.asked.size)
    }

    @Test
    fun `retrying what was not available shows that it is reading, but a known value stays while reread`() = test {
        val repository = MetricRepository()
        repository.takesMillis = 5_000
        repository.answer = Reading.Unavailable(UnavailableReason.FAILED)
        val viewModel = AppMetricViewModel(repository) { testScheduler.currentTime }
        fun shown() = viewModel.values.value[AppMetric.DATA]

        viewModel.refresh(AppMetric.DATA)
        advanceTimeBy(5_001)
        assertEquals(Load.Ready(repository.answer), shown())

        repository.answer = Reading.Available(mapOf("com.ejemplo.a" to 1L))
        viewModel.refresh(AppMetric.DATA)
        assertEquals(Load.Loading, shown())
        advanceTimeBy(5_001)
        assertEquals(Load.Ready(repository.answer), shown())

        viewModel.refresh(AppMetric.DATA)
        assertEquals(Load.Ready(repository.answer), shown())
        advanceTimeBy(5_001)
    }
}

/** Un teléfono que recibe 1000 bytes y envía 200 cada segundo. */
private class CountingRepository(private val millis: () -> Long) : VigiaRepository by SlowReportsRepository() {
    var samples = 0

    override fun netSample(): NetSample {
        samples++
        return NetSample(millis(), millis() / 5, millis())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SpeedPollingTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the speed is sampled every two seconds only while visible`() = runTest(dispatcher) {
        val repository = CountingRepository { testScheduler.currentTime }
        val viewModel = NetworkViewModel(repository)

        var visible = launch { viewModel.pollSpeed() }
        runCurrent()
        assertEquals(Speed.Measuring, viewModel.speed.value)
        advanceTimeBy(4_001)
        assertEquals(3, repository.samples)
        assertEquals(Speed.Measured(down = 1_000, up = 200), viewModel.speed.value)

        visible.cancel()
        advanceTimeBy(60_000)
        assertEquals(3, repository.samples)
        // Al volver no se promedia el rato que no se miraba: se empieza a medir otra vez.
        visible = launch { viewModel.pollSpeed() }
        runCurrent()
        assertEquals(Speed.Measuring, viewModel.speed.value)
        visible.cancel()
    }
}
