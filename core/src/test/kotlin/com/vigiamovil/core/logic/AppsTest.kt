package com.vigiamovil.core.logic

import com.vigiamovil.core.model.AlertKind
import com.vigiamovil.core.model.ProcessMemory
import com.vigiamovil.core.model.SensitiveResource
import com.vigiamovil.core.model.SensitiveResource.CAMERA
import com.vigiamovil.core.model.SensitiveResource.LOCATION
import com.vigiamovil.core.model.SensitiveResource.PHOTOS_VIDEOS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsTest {
    @Test
    fun `granted permissions become resources and the rest is ignored`() {
        val granted = setOf(
            "android.permission.CAMERA",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.INTERNET",
            "com.ejemplo.permission.CAMERA",
        )

        assertEquals(setOf(CAMERA, LOCATION, PHOTOS_VIDEOS), resourcesFromPermissions(granted))
    }

    @Test
    fun `every resource but the clipboard has a permission`() {
        assertEquals(
            SensitiveResource.entries.toSet() - SensitiveResource.CLIPBOARD,
            resourcesFromPermissions(resourcePermissions),
        )
    }

    @Test
    fun `a shared uid is shown with android or else with the shortest name`() {
        assertEquals("android", mainPackage(listOf("com.ejemplo.a", "android")))
        assertEquals("com.ejemplo.gms", mainPackage(listOf("com.ejemplo.gsf", "com.ejemplo.servicios", "com.ejemplo.gms")))
        assertNull(mainPackage(emptyList()))
    }

    @Test
    fun `every uid is named after one of its packages`() {
        val apps = mapOf("com.ejemplo.servicios" to 10001, "com.ejemplo.gms" to 10001, "com.ejemplo.a" to 10002)

        assertEquals(mapOf(10001 to "com.ejemplo.gms", 10002 to "com.ejemplo.a"), mainPackageByUid(apps))
    }

    @Test
    fun `memory adds up the processes of a uid once and never by name`() {
        val memory = memoryByUid(
            listOf(
                ProcessMemory("com.ejemplo.a", 10001, 100, 200),
                ProcessMemory("com.ejemplo.b:fondo", 10001, 10, 20),
                ProcessMemory("com.ejemplo.a", 10001, 100, 200),
                ProcessMemory("com.ejemplo.web", 10002, 1, 2),
                // La misma app en otro perfil, o un nombre copiado: no se suma a la de este.
                ProcessMemory("com.ejemplo.web:sandbox0", 1010002, 7, 8),
                ProcessMemory("demonio", 1066, 5, 6),
            ),
        )

        assertEquals(
            mapOf(
                10001 to UidMemory(110, 220),
                10002 to UidMemory(1, 2),
                1010002 to UidMemory(7, 8),
                1066 to UidMemory(5, 6),
            ),
            memory,
        )
    }

    @Test
    fun `an app installed after the first look is announced once it has a resource`() {
        var known: Set<String>? = null
        var installed: Set<String>? = null
        fun look(vararg apps: Pair<String, Set<SensitiveResource>>): List<Pair<AlertKind, String?>> {
            val now = mapOf(*apps)
            val alerts = newAppAlerts(known, now, 1, installed)
            known = knownPackages(known, now)
            installed = now.keys
            return alerts.map { it.kind to it.packageName }
        }
        val old = "com.ejemplo.vieja" to emptySet<SensitiveResource>()
        val new = "com.ejemplo.nueva" to emptySet<SensitiveResource>()
        val newWithCamera = "com.ejemplo.nueva" to setOf(CAMERA)
        val quiet = emptyList<Pair<AlertKind, String?>>()

        assertEquals(quiet, look(old, "com.ejemplo.otra" to setOf(CAMERA)))
        // Recién instalada todavía no tiene permisos.
        assertEquals(quiet, look(old, new))
        // Ya estaba en la lectura anterior: no se la llama nueva.
        assertEquals(listOf(AlertKind.PERMISSION_GAINED to "com.ejemplo.nueva"), look(old, newWithCamera))
        assertEquals(quiet, look(old, newWithCamera))
        assertEquals(quiet, look("com.ejemplo.vieja" to setOf(CAMERA), new))
        // Al desinstalar se olvida: si vuelve, se avisa otra vez.
        assertEquals(quiet, look(old))
        assertEquals(listOf(AlertKind.NEW_APP_SENSITIVE to "com.ejemplo.nueva"), look(old, newWithCamera))
    }

    @Test
    fun `app uids of any user are not system processes`() {
        assertTrue(isAppUid(10321))
        assertTrue(isAppUid(1_010_005))
        assertTrue(isAppUid(99_005))
        assertFalse(isAppUid(1000))
        assertFalse(isAppUid(1_001_000))
        // Los UID especiales de las estadísticas de red son negativos.
        assertFalse(isAppUid(-4))
    }

    @Test
    fun `a value per uid goes to its main package only, so a shared one is not counted twice`() {
        val uidByPackage = mapOf("com.ejemplo.a" to 10001, "com.ejemplo.a.extra" to 10001, "com.ejemplo.b" to 10002)

        assertEquals(mapOf("com.ejemplo.a" to 5L), valuesByPackage(mapOf(10001 to 5L, 10003 to 9L), uidByPackage))
    }
}
