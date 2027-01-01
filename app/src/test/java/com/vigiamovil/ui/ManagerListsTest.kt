package com.vigiamovil.ui

import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.data.AppMetric
import com.vigiamovil.data.AppSummary
import com.vigiamovil.data.NetSample
import com.vigiamovil.data.NowUse
import com.vigiamovil.data.RunningApp
import com.vigiamovil.ui.screens.AppSort
import com.vigiamovil.ui.screens.Speed
import com.vigiamovil.ui.screens.appList
import com.vigiamovil.ui.screens.canUninstall
import com.vigiamovil.ui.screens.notOpened
import com.vigiamovil.ui.screens.nowKinds
import com.vigiamovil.ui.screens.runningList
import com.vigiamovil.ui.screens.speedOf
import org.junit.Assert.assertEquals
import org.junit.Test

private const val DAY = 86_400_000L
private const val NOW = 100 * DAY

/** La lógica de las pantallas del administrador: órdenes, filtros y qué se dice en cada caso. */
class ManagerListsTest {
    private fun app(name: String, installedMillis: Long = 0) = AppSummary(
        "com.ejemplo.$name", name, 10001, isSystem = false, installerPackage = null, grantedResources = emptySet(),
        firstInstallMillis = installedMillis,
    )

    private fun running(packageName: String, label: String, system: Boolean = false, processes: Int = 1) =
        RunningApp(packageName, label, 10001, system, ProcessState.BACKGROUND, null, null, processes, 0)

    private fun use(kind: LiveUse, name: String, system: Boolean = false) =
        NowUse(kind, "com.ejemplo.$name", name, system, sinceMillis = null, sensors = emptyList())

    @Test
    fun `apps sort by a measure and the ones without it go last by name`() {
        val apps = listOf(app("a"), app("b"), app("c"), app("d"))
        val values = mapOf("com.ejemplo.b" to 10L, "com.ejemplo.d" to 30L)
        val measures = AppSort.entries.filter { it.metric != null }

        assertEquals(AppMetric.entries, measures.map { it.metric })
        for (sort in measures) {
            val sorted = appList(apps, "", sort, showSystem = false, values).apps
            assertEquals(listOf("d", "b", "a", "c"), sorted.map { it.label })
        }
    }

    @Test
    fun `not opened leaves out what was on screen or installed in the last 30 days`() {
        val apps = listOf(
            app("abierta"),
            app("vieja"),
            app("nunca"),
            app("nueva", installedMillis = NOW - 29 * DAY),
        )
        val lastUsed = mapOf("com.ejemplo.abierta" to NOW - 29 * DAY, "com.ejemplo.vieja" to NOW - 31 * DAY)

        assertEquals(listOf("vieja", "nunca"), notOpened(apps, lastUsed, NOW).map { it.label })
    }

    @Test
    fun `the running list folds system apps, searches and counts everything`() {
        val all = listOf(
            running("com.ejemplo.mapa", "Mapa", processes = 2),
            running("com.ejemplo.sistema", "Sistema", system = true, processes = 3),
            running("uid:1001", "Proceso del sistema (UID 1001)", system = true),
            running("com.ejemplo.album", "Álbum"),
        )
        val list = runningList(all, "", showSystem = false)

        assertEquals(listOf("Mapa", "Álbum"), list.apps.map { it.label })
        assertEquals(2, list.hiddenSystem)
        // Un UID sin paquete no es una app, pero sus procesos sí cuentan.
        assertEquals(3, list.totalApps)
        assertEquals(7, list.totalProcesses)
        assertEquals(listOf("Álbum"), runningList(all, "album", showSystem = false).apps.map { it.label })
        assertEquals(4, runningList(all, "", showSystem = true).apps.size)
    }

    @Test
    fun `only apps installed by the user, and not Vigía itself, can be uninstalled`() {
        assertEquals(true, canUninstall("com.ejemplo.a", isSystem = false, ownPackage = "com.ejemplo.vigia"))
        assertEquals(false, canUninstall("com.ejemplo.a", isSystem = true, ownPackage = "com.ejemplo.vigia"))
        assertEquals(false, canUninstall("com.ejemplo.vigia", isSystem = false, ownPackage = "com.ejemplo.vigia"))
    }

    @Test
    fun `camera, microphone and location are always listed and sensors only when one is seen`() {
        val none = nowKinds(emptyList())
        assertEquals(listOf(LiveUse.CAMERA, LiveUse.MICROPHONE, LiveUse.LOCATION), none.map { it.kind })
        assertEquals(true, none.all { it.own.isEmpty() && it.system.isEmpty() })

        val sensors = nowKinds(listOf(use(LiveUse.SENSOR, "a")))
        assertEquals(LiveUse.entries, sensors.map { it.kind })
    }

    @Test
    fun `system apps using something are kept apart from the ones installed by the user`() {
        val camera = nowKinds(
            listOf(use(LiveUse.CAMERA, "a"), use(LiveUse.CAMERA, "b", system = true), use(LiveUse.LOCATION, "c")),
        ).first()

        assertEquals(listOf("a"), camera.own.map { it.label })
        assertEquals(listOf("b"), camera.system.map { it.label })
    }

    @Test
    fun `the speed needs two samples and a phone that counts`() {
        assertEquals(Speed.Unsupported, speedOf(null, null))
        assertEquals(Speed.Measuring, speedOf(null, NetSample(0, 0, 1_000)))
        assertEquals(
            Speed.Measured(down = 500, up = 100),
            speedOf(NetSample(1_000, 100, 0), NetSample(2_000, 300, 2_000)),
        )
        // Un contador que retrocede no dice nada: no es cero.
        assertEquals(Speed.Measured(down = null, up = 0), speedOf(NetSample(10, 5, 0), NetSample(1, 5, 2_000)))
    }
}
