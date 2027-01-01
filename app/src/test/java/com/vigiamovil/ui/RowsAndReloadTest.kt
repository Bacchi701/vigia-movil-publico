package com.vigiamovil.ui

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.DeviceDay
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Temperature
import com.vigiamovil.core.model.TrafficDay
import com.vigiamovil.core.model.Visibility
import com.vigiamovil.data.AppBattery
import com.vigiamovil.data.AppDetail
import com.vigiamovil.data.AppHistory
import com.vigiamovil.data.AppMemory
import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.AppSummary
import com.vigiamovil.data.BackupResult
import com.vigiamovil.data.CollectResult
import com.vigiamovil.data.ConnectionInfo
import com.vigiamovil.data.AppDataUsage
import com.vigiamovil.data.DeviceSample
import com.vigiamovil.data.Grants
import com.vigiamovil.data.NetSample
import com.vigiamovil.data.NowUse
import com.vigiamovil.data.ProtectionReport
import com.vigiamovil.data.RamSample
import com.vigiamovil.data.RunningApp
import com.vigiamovil.data.Timeline
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.screens.DeviceViewModel
import com.vigiamovil.ui.screens.LastAccesses
import com.vigiamovil.ui.screens.TimelineRow
import com.vigiamovil.ui.screens.timelineRows
import com.vigiamovil.ui.screens.todayByResource
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

private const val MINUTE = 60_000L

private fun access(
    minute: Long,
    op: String = "CAMERA",
    visibility: Visibility = Visibility.IN_USE,
    fromTimeline: Boolean = true,
    packageName: String = "com.ejemplo.a",
) = AccessEvent(
    10001, packageName, op, checkNotNull(SensitiveResource.fromOp(op)), minute * MINUTE, null, visibility,
    false, null, fromTimeline,
)

class RowsAndReloadTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `what is already saved is reloaded without waiting for the slow reports`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val repository = SlowCollection()
            val viewModel = MainViewModel(repository) { 0 }

            viewModel.collect()
            assertEquals(1, viewModel.state.value.version)
            assertEquals(true, viewModel.state.value.collecting)

            repository.finished.complete(CollectResult(newEvents = 0, newAlerts = 0, issue = null))
            assertEquals(2, viewModel.state.value.version)
            assertEquals(false, viewModel.state.value.collecting)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun accessRows(events: List<AccessEvent>, gaps: List<LongRange>) =
        timelineRows(events, gaps, ZoneOffset.UTC).filterIsInstance<TimelineRow.Access>()
            .associateBy { it.group.resource }

    @Test
    fun `a row knows when its count is only a minimum`() {
        val rows = accessRows(
            listOf(
                access(10, fromTimeline = false),
                access(10, "RECORD_AUDIO"),
                access(10, "READ_CONTACTS", fromTimeline = false),
            ),
            listOf(0L..20 * MINUTE),
        )

        assertEquals(true, rows.getValue(SensitiveResource.CAMERA).lastKnownOnly)
        assertEquals(false, rows.getValue(SensitiveResource.MICROPHONE).lastKnownOnly)
        assertEquals(true, rows.getValue(SensitiveResource.CONTACTS).lastKnownOnly)
    }

    @Test
    fun `a row counts the accesses made with a service and off screen`() {
        val rows = accessRows(
            listOf(access(1, visibility = Visibility.FOREGROUND_SERVICE), access(2)),
            emptyList(),
        )

        assertEquals(1, rows.getValue(SensitiveResource.CAMERA).serviceCount)
    }

    @Test
    fun `today counts one access per app and minute, also for system apps`() {
        val location = todayByResource(
            listOf(
                access(1, "FINE_LOCATION", Visibility.BACKGROUND),
                access(1, "COARSE_LOCATION", Visibility.BACKGROUND),
                access(1, "FINE_LOCATION", Visibility.BACKGROUND, packageName = "android"),
                access(1, "COARSE_LOCATION", Visibility.BACKGROUND, packageName = "android"),
            ),
            setOf("android"),
        ).single { it.resource == SensitiveResource.LOCATION }

        assertEquals(1, location.accesses)
        assertEquals(1, location.backgroundAccesses)
        assertEquals(1, location.systemAccesses)
        assertEquals(1, location.systemBackgroundAccesses)
    }

    @Test
    fun `a last reading older than the period says nothing about it`() {
        assertFalse(LastAccesses(emptyMap(), lastCollectionMillis = 5, sinceMillis = 10).collected)
        assertFalse(LastAccesses(emptyMap(), lastCollectionMillis = null, sinceMillis = 10).collected)
        assertEquals(true, LastAccesses(emptyMap(), lastCollectionMillis = 10, sinceMillis = 10).collected)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `the slow reports are read again after a minute or when the grants change`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            var now = 1_000_000L
            val repository = SlowReportsRepository()
            val viewModel = DeviceViewModel(repository) { now }
            val grants = Grants(dump = true, usageStats = true, batteryStats = true)

            viewModel.openHeavy(grants)
            now += MINUTE
            viewModel.openHeavy(grants)
            assertEquals(1, repository.reads)

            now += 1
            viewModel.openHeavy(grants)
            assertEquals(2, repository.reads)

            viewModel.openHeavy(grants.copy(dump = false))
            assertEquals(3, repository.reads)
        } finally {
            Dispatchers.resetMain()
        }
    }
}

/** Una lectura que avisa de lo ya guardado y sigue hasta que [finished] se completa. */
private class SlowCollection : VigiaRepository by SlowReportsRepository() {
    val finished = CompletableDeferred<CollectResult>()

    override fun grants() = Grants(dump = true, usageStats = true, batteryStats = true)

    override suspend fun collectNow(onSaved: () -> Unit): CollectResult {
        onSaved()
        return finished.await()
    }
}

/** Solo responde a los informes lentos; [reads] cuenta las veces que se piden las temperaturas. */
internal class SlowReportsRepository : VigiaRepository {
    var reads = 0

    override suspend fun temperatures(): Reading<List<Temperature>> {
        reads++
        return Reading.Available(emptyList())
    }

    override suspend fun memoryByApp(): Reading<List<AppMemory>> = Reading.Available(emptyList())
    override suspend fun batteryByApp(): Reading<List<AppBattery>> = Reading.Available(emptyList())

    override fun grants(): Grants = error("No se usa")
    override suspend fun collectNow(onSaved: () -> Unit): CollectResult = error("No se usa")
    override suspend fun fileName(uri: String): String? = null
    override suspend fun timeline(sinceMillis: Long, resource: SensitiveResource?, packageName: String?): Timeline =
        error("No se usa")
    override suspend fun apps(): List<AppSummary> = error("No se usa")
    override suspend fun appDetail(packageName: String): AppDetail? = error("No se usa")
    override suspend fun runningApps(): Reading<List<RunningApp>> = error("No se usa")
    override suspend fun activeUses(): Reading<List<NowUse>> = error("No se usa")
    override suspend fun appMetric(metric: AppMetric): Reading<Map<String, Long>> = error("No se usa")
    override suspend fun lastUsed(): Reading<Map<String, Long>> = error("No se usa")
    override fun netSample(): NetSample? = error("No se usa")
    override fun batteryUnrestricted(): Boolean = error("No se usa")
    override suspend fun dataUsage(sinceMillis: Long): Reading<List<AppDataUsage>> = error("No se usa")
    override suspend fun appHistory(packageName: String): AppHistory = error("No se usa")
    override suspend fun dailyTraffic(): Reading<List<TrafficDay>> = error("No se usa")
    override suspend fun connectionInfo(): Reading<ConnectionInfo> = error("No se usa")
    override suspend fun deviceSample(): DeviceSample = error("No se usa")
    override suspend fun ramSample(): RamSample = error("No se usa")
    override suspend fun deviceHistory(): List<DeviceDay> = error("No se usa")
    override suspend fun protection(): ProtectionReport = error("No se usa")
    override suspend fun alerts(): List<Alert> = error("No se usa")
    override suspend fun lastCollectionMillis(): Long? = error("No se usa")
    override suspend fun exportHistory(uri: String, password: CharArray): BackupResult = error("No se usa")
    override suspend fun restoreHistory(uri: String, password: CharArray): BackupResult = error("No se usa")
    override suspend fun discardEmptyFile(uri: String): Unit = error("No se usa")
}
