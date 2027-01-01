package com.vigiamovil.core.logic

import com.vigiamovil.core.model.Alert
import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.ProtectionState
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.SensitiveResource.CAMERA
import com.vigiamovil.core.model.SensitiveResource.LOCATION
import com.vigiamovil.core.model.SensitiveResource.MICROPHONE
import com.vigiamovil.core.model.Visibility.BACKGROUND
import com.vigiamovil.core.model.Visibility.FOREGROUND_SERVICE
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AlertsTest {
    private val utc = ZoneId.of("UTC")
    private val noSystem: (String) -> Boolean = { false }

    @Test
    fun `alerts once per app, resource and day, with the latest access`() {
        val alerts = backgroundAlerts(
            listOf(
                event("2026-12-20T08:00:00Z", visibility = BACKGROUND),
                event("2026-12-20T09:00:00Z", visibility = BACKGROUND),
                event("2026-12-20T07:00:00Z", op = "FINE_LOCATION", visibility = BACKGROUND),
                event("2026-12-20T07:30:00Z", op = "COARSE_LOCATION", visibility = BACKGROUND),
                event("2026-12-21T09:00:00Z", visibility = BACKGROUND),
            ),
            noSystem,
            utc,
        )

        assertEquals(
            listOf(
                CAMERA.name to millis("2026-12-21T09:00:00Z"),
                CAMERA.name to millis("2026-12-20T09:00:00Z"),
                LOCATION.name to millis("2026-12-20T07:30:00Z"),
            ),
            alerts.map { it.detail to it.timeMillis },
        )
        assertEquals(setOf(AlertKind.BACKGROUND_ACCESS), alerts.map { it.kind }.toSet())
        assertEquals(setOf("com.ejemplo.navegador"), alerts.map { it.packageName }.toSet())
        assertEquals(3, alerts.map { it.key }.toSet().size)
    }

    @Test
    fun `the key of a background alert does not change with later accesses of the day`() {
        val morning = backgroundAlerts(listOf(event("2026-12-20T08:00:00Z", visibility = BACKGROUND)), noSystem, utc)
        val night = backgroundAlerts(listOf(event("2026-12-20T22:00:00Z", visibility = BACKGROUND)), noSystem, utc)

        assertEquals(morning.single().key, night.single().key)
    }

    @Test
    fun `no alert for system apps, rejections, visible accesses or other resources`() {
        val alerts = backgroundAlerts(
            listOf(
                event(packageName = "com.ejemplo.sistema", visibility = BACKGROUND),
                event(visibility = BACKGROUND, rejected = true),
                event(),
                event(visibility = FOREGROUND_SERVICE),
                event(op = "READ_CONTACTS", visibility = BACKGROUND),
            ),
            { it == "com.ejemplo.sistema" },
            utc,
        )

        assertEquals(emptyList<Alert>(), alerts)
    }

    @Test
    fun `no new app alerts the first time`() {
        assertEquals(emptyList<Alert>(), newAppAlerts(null, mapOf("com.ejemplo.a" to setOf(CAMERA)), 1_000, null))
    }

    @Test
    fun `an app that was already installed is not called new when it gets its first permission`() {
        val alerts = newAppAlerts(
            before = setOf("com.ejemplo.vieja"),
            now = mapOf("com.ejemplo.estaba" to setOf(LOCATION, CAMERA), "com.ejemplo.llego" to setOf(CAMERA)),
            timeMillis = 1_000,
            installedBefore = setOf("com.ejemplo.vieja", "com.ejemplo.estaba"),
        )

        assertEquals(
            listOf(
                Alert(
                    "PERMISSION_GAINED|com.ejemplo.estaba|1000", AlertKind.PERMISSION_GAINED, "com.ejemplo.estaba",
                    1_000, "CAMERA,LOCATION",
                ),
                Alert(
                    "NEW_APP_SENSITIVE|com.ejemplo.llego|1000", AlertKind.NEW_APP_SENSITIVE, "com.ejemplo.llego",
                    1_000, "CAMERA",
                ),
            ),
            alerts,
        )
        assertEquals(emptyList<Alert>(), alerts.filterNot { it.hasOwnKey() })
    }

    @Test
    fun `alerts for new apps that hold sensitive permissions`() {
        val alerts = newAppAlerts(
            before = setOf("com.ejemplo.vieja"),
            now = mapOf(
                "com.ejemplo.vieja" to setOf(CAMERA),
                "com.ejemplo.nueva" to setOf(MICROPHONE, CAMERA),
                "com.ejemplo.inofensiva" to emptySet(),
            ),
            timeMillis = 1_000,
            installedBefore = setOf("com.ejemplo.vieja"),
        )

        assertEquals(
            listOf(
                Alert(
                    "NEW_APP_SENSITIVE|com.ejemplo.nueva|1000", AlertKind.NEW_APP_SENSITIVE, "com.ejemplo.nueva",
                    1_000, "CAMERA,MICROPHONE",
                ),
            ),
            alerts,
        )
    }

    @Test
    fun `no protection alerts the first time or without changes`() {
        val state = ProtectionState(setOf("com.ejemplo.a/.Servicio"), setOf("com.ejemplo.b/.Admin"))

        assertEquals(emptyList<Alert>(), protectionAlerts(null, state, 1_000))
        assertEquals(emptyList<Alert>(), protectionAlerts(state, state, 1_000))
    }

    @Test
    fun `alerts for new accessibility services and device admins`() {
        val before = ProtectionState(setOf("com.ejemplo.a/.Servicio"), emptySet())
        val now = ProtectionState(
            setOf("com.ejemplo.a/.Servicio", "com.ejemplo.c/.Lector"),
            setOf("com.ejemplo.b/com.ejemplo.b.Admin"),
        )

        val alerts = protectionAlerts(before, now, 1_000)

        assertEquals(
            listOf(
                Triple(AlertKind.NEW_ACCESSIBILITY, "com.ejemplo.c", "com.ejemplo.c/.Lector"),
                Triple(AlertKind.NEW_DEVICE_ADMIN, "com.ejemplo.b", "com.ejemplo.b/com.ejemplo.b.Admin"),
            ),
            alerts.map { Triple(it.kind, it.packageName, it.detail) },
        )
        assertNotEquals(alerts[0].key, protectionAlerts(before, now, 2_000)[0].key)
    }

    @Test
    fun `every alert Vigia creates keeps its own key, in any time zone`() {
        val state = ProtectionState(emptySet(), emptySet())
        val alerts = listOf("Pacific/Kiritimati", "Pacific/Pago_Pago", "UTC").flatMap { zone ->
            listOf("2026-12-20T00:30:00Z", "2026-12-20T23:30:00Z").flatMap {
                backgroundAlerts(listOf(event(it, visibility = BACKGROUND)), noSystem, ZoneId.of(zone))
            }
        } + newAppAlerts(emptySet(), mapOf("com.ejemplo.a" to setOf(CAMERA)), 1_000, null) +
            protectionAlerts(state, ProtectionState(setOf("com.ejemplo.c/.Lector"), setOf("com.ejemplo.b/.Admin")), 1_000) +
            permissionAlerts(setOf("com.ejemplo.a"), emptySet(), mapOf("com.ejemplo.a" to setOf(CAMERA)), 1_000)

        assertEquals(emptyList<Alert>(), alerts.filterNot { it.hasOwnKey() })
        for (alert in alerts) assertEquals(false, alert.copy(key = "note").hasOwnKey())
    }

    @Test
    fun `only accesses since the previous collection can raise alerts`() {
        val older = event("2026-12-20T09:00:00Z")
        // La línea de tiempo redondea al minuto: un acceso posterior puede figurar un poco antes.
        val rounded = event("2026-12-20T10:15:00Z", fromTimeline = true)
        val newer = event("2026-12-20T11:00:00Z")
        val all = listOf(older, rounded, newer)

        assertEquals(listOf(rounded, newer), eventsSince(all, millis("2026-12-20T10:15:20Z")))
        assertEquals(emptyList<Any>(), eventsSince(all, null))
    }

    private fun gained(before: Set<String>?, now: Map<String, Set<SensitiveResource>>) =
        permissionAlerts(setOf("com.ejemplo.a", "com.ejemplo.b"), before, now, 1_000)

    @Test
    fun `an app already known that gets camera or microphone is one alert per reading`() {
        val alerts = gained(emptySet(), mapOf("com.ejemplo.a" to setOf(MICROPHONE, LOCATION, CAMERA)))

        assertEquals(
            listOf(
                Alert(
                    "PERMISSION_GAINED|com.ejemplo.a|1000", AlertKind.PERMISSION_GAINED, "com.ejemplo.a",
                    1_000, "CAMERA,MICROPHONE",
                ),
            ),
            alerts,
        )
    }

    @Test
    fun `only what was not there before is named`() {
        val before = watchedGrants(mapOf("com.ejemplo.a" to setOf(CAMERA), "com.ejemplo.b" to setOf(MICROPHONE)))

        val alerts = gained(
            before,
            mapOf("com.ejemplo.a" to setOf(CAMERA, MICROPHONE), "com.ejemplo.b" to setOf(MICROPHONE, LOCATION)),
        )

        assertEquals(listOf("com.ejemplo.a" to "MICROPHONE"), alerts.map { it.packageName to it.detail })
    }

    @Test
    fun `no permission alerts the first time, for new apps or for other resources`() {
        val now = mapOf("com.ejemplo.a" to setOf(CAMERA))

        assertEquals(emptyList<Alert>(), permissionAlerts(null, emptySet(), now, 1_000))
        // Primera lectura tras actualizar Vigía: aún no hay permisos anotados.
        assertEquals(emptyList<Alert>(), permissionAlerts(setOf("com.ejemplo.a"), null, now, 1_000))
        // La app nueva ya avisa por su cuenta.
        assertEquals(emptyList<Alert>(), permissionAlerts(emptySet(), emptySet(), now, 1_000))
        assertEquals(emptyList<Alert>(), gained(emptySet(), mapOf("com.ejemplo.a" to setOf(LOCATION))))
    }

    @Test
    fun `losing a permission and getting it back alerts again`() {
        val granted = mapOf("com.ejemplo.a" to setOf(CAMERA))
        val taken = watchedGrants(mapOf("com.ejemplo.a" to emptySet()))

        assertEquals(1, gained(taken, granted).size)
        assertEquals(0, gained(watchedGrants(granted), granted).size)
    }

    @Test
    fun `only camera and microphone permissions are remembered`() {
        assertEquals(
            setOf("com.ejemplo.a|CAMERA", "com.ejemplo.a|MICROPHONE"),
            watchedGrants(mapOf("com.ejemplo.a" to setOf(CAMERA, MICROPHONE, LOCATION), "com.ejemplo.b" to emptySet())),
        )
    }
}
