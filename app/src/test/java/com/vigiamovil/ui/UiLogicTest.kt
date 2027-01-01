package com.vigiamovil.ui

import com.vigiamovil.core.model.AccessEvent
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.Visibility
import com.vigiamovil.data.AppSummary
import com.vigiamovil.ui.screens.AppSort
import com.vigiamovil.ui.screens.TimelineRow
import com.vigiamovil.ui.screens.appList
import com.vigiamovil.ui.screens.timelineRows
import com.vigiamovil.ui.screens.todayByResource
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class UiLogicTest {
    private val zone: ZoneId = ZoneOffset.UTC

    private fun millis(day: Int, hour: Int) =
        LocalDateTime.of(2026, 12, day, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun access(
        day: Int,
        hour: Int,
        packageName: String = "com.ejemplo.a",
        resource: SensitiveResource = SensitiveResource.CAMERA,
        visibility: Visibility = Visibility.IN_USE,
        rejected: Boolean = false,
    ) = AccessEvent(10001, packageName, resource.ops.first(), resource, millis(day, hour), null, visibility, rejected, null, true)

    /** Cada fila en una palabra: "D20", "A20" (acceso de ese día) o "G10" (hueco que termina ese día). */
    private fun describe(rows: List<TimelineRow>) = rows.map { row ->
        fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).dayOfMonth
        when (row) {
            is TimelineRow.Day -> "D${day(row.epochDay * 86_400_000)}"
            is TimelineRow.Access -> "A${day(row.group.lastMillis)}"
            is TimelineRow.Gap -> "G${day(row.range.last)}"
        }
    }

    private fun rows(events: List<AccessEvent>, gaps: List<LongRange>) =
        describe(timelineRows(events, gaps, zone))

    @Test
    fun `a gap between two days goes between them`() {
        val gaps = listOf(millis(8, 0)..millis(10, 0))
        assertEquals(listOf("D20", "A20", "G10", "D5", "A5"), rows(listOf(access(20, 9), access(5, 9)), gaps))
    }

    @Test
    fun `a gap that ends in the middle of a day goes inside that day`() {
        val events = listOf(access(10, 15), access(10, 8, "com.ejemplo.b"))
        val gaps = listOf(millis(8, 0)..millis(10, 12))
        assertEquals(listOf("D10", "A10", "G10", "A10"), rows(events, gaps))
    }

    @Test
    fun `gaps are shown even without accesses`() {
        val gaps = listOf(millis(1, 0)..millis(2, 0), millis(8, 0)..millis(10, 0))
        assertEquals(listOf("G10", "G2"), rows(emptyList(), gaps))
    }

    @Test
    fun `the newest and the oldest gaps are not lost`() {
        val gaps = listOf(millis(1, 0)..millis(2, 0), millis(21, 0)..millis(22, 0))
        assertEquals(listOf("G22", "D20", "A20", "G2"), rows(listOf(access(20, 9)), gaps))
    }

    @Test
    fun `row keys do not repeat`() {
        val events = listOf(access(10, 15), access(10, 8, "com.ejemplo.b"), access(9, 8))
        val gaps = listOf(millis(8, 0)..millis(10, 12))
        val keys = timelineRows(events, gaps, zone).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `today counts own apps and keeps system ones apart`() {
        val events = listOf(
            access(20, 12, "com.ejemplo.b", visibility = Visibility.BACKGROUND),
            access(20, 11, "com.ejemplo.a"),
            access(20, 10, "com.ejemplo.b"),
            access(20, 9, "com.android.sistema"),
            access(20, 8, "com.ejemplo.c", rejected = true),
        )
        val camera = todayByResource(events, setOf("com.android.sistema")).first()

        assertEquals(SensitiveResource.CAMERA, camera.resource)
        assertEquals(3, camera.accesses)
        assertEquals(listOf("com.ejemplo.b", "com.ejemplo.a"), camera.packages)
        assertEquals(1, camera.backgroundAccesses)
        assertEquals(1, camera.systemAccesses)
    }

    private fun app(packageName: String, label: String, system: Boolean = false, vararg granted: SensitiveResource) =
        AppSummary(packageName, label, 10001, system, null, granted.toSet())

    private val apps = listOf(
        app("com.ejemplo.album", "Álbum"),
        app("com.ejemplo.camara", "Cámara", system = true, SensitiveResource.CAMERA),
        app("com.ejemplo.mapa", "Mapa", false, SensitiveResource.LOCATION, SensitiveResource.CAMERA),
    )

    private fun names(query: String = "", sort: AppSort = AppSort.NAME, system: Boolean = false, last: Map<String, Long> = emptyMap()) =
        appList(apps, query, sort, system, last).apps.map { it.label }

    @Test
    fun `search ignores accents and reports hidden system apps`() {
        assertEquals(listOf("Álbum"), names(query = "album"))
        val camera = appList(apps, "camara", AppSort.NAME, showSystem = false, emptyMap())
        assertEquals(0, camera.apps.size)
        assertEquals(1, camera.hiddenSystem)
    }

    @Test
    fun `apps sort by permissions and by last access`() {
        assertEquals(listOf("Mapa", "Cámara", "Álbum"), names(sort = AppSort.PERMISSIONS, system = true))
        val last = mapOf("com.ejemplo.mapa" to 5L, "com.ejemplo.camara" to 9L)
        assertEquals(listOf("Cámara", "Mapa", "Álbum"), names(sort = AppSort.LAST_ACCESS, system = true, last = last))
    }

    @Test
    fun `back from a tab goes to summary and then leaves`() {
        val tab = selectTab(Screen.Sensitive)
        val detail = push(tab, Screen.Detail("com.ejemplo.a"))

        assertEquals(listOf("summary", "sensitive", "app:com.ejemplo.a"), detail)
        assertEquals(Screen.Detail("com.ejemplo.a"), screenFor(detail.last()))
        assertEquals(tab, pop(detail))
        assertEquals(listOf("summary"), pop(pop(detail)))
        assertEquals(listOf("summary"), pop(listOf("summary")))
        assertEquals(listOf("summary"), selectTab(Screen.Summary))
    }

    @Test
    fun `every screen survives being saved`() {
        val screens = listOf(
            Screen.Summary, Screen.Sensitive, Screen.Apps, Screen.Network, Screen.Device,
            Screen.Protection, Screen.Alerts, Screen.Permissions, Screen.Detail("android"),
        )
        assertEquals(screens, screens.map { screenFor(it.route) })
    }
}
