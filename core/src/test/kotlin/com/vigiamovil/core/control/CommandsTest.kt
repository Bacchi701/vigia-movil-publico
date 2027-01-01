package com.vigiamovil.core.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandsTest {
    @Test
    fun `cada orden es una lista fija de argumentos`() {
        assertEquals(listOf("am", "force-stop", "com.ejemplo.a"), Command.ForceStop("com.ejemplo.a").argv())
        assertEquals(
            listOf("pm", "revoke", "com.ejemplo.a", "android.permission.CAMERA"),
            Command.Revoke("com.ejemplo.a", "android.permission.CAMERA").argv(),
        )
        assertEquals(
            listOf("cmd", "appops", "set", "com.ejemplo.a", "RUN_ANY_IN_BACKGROUND", "ignore"),
            Command.Restrict("com.ejemplo.a", restricted = true).argv(),
        )
        assertEquals("allow", Command.Restrict("com.ejemplo.a", restricted = false).argv()?.last())
    }

    @Test
    fun `lo que no es un nombre de paquete no llega a ninguna orden`() {
        for (name in listOf("", "uid:1000", "com.a; reboot", "com.a b", "-a.b", "android", "com.a\nrm")) {
            assertNull(name, Command.ForceStop(name).argv())
            assertNull(name, Command.Revoke(name, "android.permission.CAMERA").argv())
        }
        assertNull(Command.Revoke("com.ejemplo.a", "--user").argv())
    }

    @Test
    fun `el acceso a todos los archivos se quita como operacion`() {
        assertEquals(
            listOf("cmd", "appops", "set", "--uid", "com.ejemplo.a", "MANAGE_EXTERNAL_STORAGE", "deny"),
            Command.Revoke("com.ejemplo.a", "android.permission.MANAGE_EXTERNAL_STORAGE").argv(),
        )
    }

    @Test
    fun `a si misma solo se da los tres permisos de siempre`() {
        for (permission in selfPermissions) {
            assertEquals(
                listOf("pm", "grant", "com.vigiamovil", permission),
                Command.GrantSelf("com.vigiamovil", permission).argv(),
            )
        }
        assertNull(Command.GrantSelf("com.vigiamovil", "android.permission.WRITE_SECURE_SETTINGS").argv())
    }

    @Test
    fun `la restriccion se lee y ante la duda no se sabe`() {
        assertEquals(true, parseRestriction("RUN_ANY_IN_BACKGROUND: ignore\n"))
        assertEquals(false, parseRestriction("RUN_ANY_IN_BACKGROUND: allow; time=+1d2h ago\n"))
        assertEquals(false, parseRestriction("No operations.\nDefault mode: allow\n"))
        assertNull(parseRestriction("Error: Unknown package"))
        assertNull(parseRestriction(""))
    }
}
