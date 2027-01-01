package com.vigiamovil.core.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UidTest {
    @Test
    fun `reads plain and abbreviated UIDs`() {
        assertEquals(10190, parseUid("u0a190"))
        assertEquals(1000, parseUid("1000"))
        assertEquals(1_010_005, parseUid("u10a5"))
        assertEquals(1_001_000, parseUid("u10s1000"))
        assertEquals(99_003, parseUid("u0i3"))
        assertEquals(90_004, parseUid("u0ai4"))
    }

    @Test
    fun `returns null for anything else`() {
        assertNull(parseUid(""))
        assertNull(parseUid("u0a"))
        assertNull(parseUid("root"))
        assertNull(parseUid("u0x5"))
    }
}
