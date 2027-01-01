package com.vigiamovil.core.control

import com.vigiamovil.core.model.SensitiveResource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SHIZUKU = "moe.shizuku.privileged.api"

class GuardsTest {
    private fun block(name: String, system: Boolean = false, vpn: Boolean = false) =
        controlBlock(name, SHIZUKU, system, vpn)

    @Test
    fun `no se actua sobre ninguna variante de Vigia, Shizuku, el sistema ni una VPN`() {
        for (name in listOf("com.vigiamovil", "com.vigiamovil.prueba", "com.vigiamovil.debug")) {
            assertEquals(name, ControlBlock.VIGIA, block(name))
        }
        assertEquals(ControlBlock.SHIZUKU, block(SHIZUKU))
        assertEquals(ControlBlock.SYSTEM, block("com.ejemplo.a", system = true))
        assertEquals(ControlBlock.VPN, block("com.ejemplo.bloqueador", vpn = true))
        assertNull(block("com.ejemplo.a"))
        assertNull(block("com.vigiamovilidad"))
    }

    @Test
    fun `quitar un recurso quita todo su grupo`() {
        val granted = listOf("SEND_SMS", "READ_SMS", "WRITE_CONTACTS", "ACCESS_FINE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "INTERNET")
            .mapTo(mutableSetOf()) { "android.permission.$it" }
        val revocable = revocablePermissions(granted)
        assertEquals(
            setOf(SensitiveResource.SMS, SensitiveResource.CONTACTS, SensitiveResource.LOCATION),
            revocable.keys,
        )
        assertEquals(
            listOf("android.permission.READ_SMS", "android.permission.SEND_SMS"),
            revocable[SensitiveResource.SMS],
        )
        assertEquals("android.permission.ACCESS_BACKGROUND_LOCATION", revocable[SensitiveResource.LOCATION]?.first())
    }

    @Test
    fun `en una VPN se puede quitar una restriccion puesta antes, no ponerla`() {
        assertTrue(allowsRestriction(ControlBlock.VPN, restricted = false))
        assertFalse(allowsRestriction(ControlBlock.VPN, restricted = true))
        assertFalse(allowsRestriction(ControlBlock.SYSTEM, restricted = false))
        assertTrue(allowsRestriction(null, restricted = true))
    }

    @Test
    fun `quitar fotos en una app con acceso a archivos tambien se lo quita`() {
        val granted = listOf("READ_MEDIA_IMAGES", "READ_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE")
            .mapTo(mutableSetOf()) { "android.permission.$it" }
        val photos = revocablePermissions(granted).getValue(SensitiveResource.PHOTOS_VIDEOS)
        assertEquals(granted.toList(), photos)
        assertTrue(alsoRemovesFiles(SensitiveResource.PHOTOS_VIDEOS, photos))
        // Sin permisos de fotos, el almacenamiento solo cuenta como archivos.
        val storage = setOf("android.permission.READ_EXTERNAL_STORAGE")
        assertEquals(setOf(SensitiveResource.FILES), revocablePermissions(storage).keys)
    }
}
