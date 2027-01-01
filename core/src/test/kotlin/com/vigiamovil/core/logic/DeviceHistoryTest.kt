package com.vigiamovil.core.logic

import com.vigiamovil.core.model.ActiveNetwork
import com.vigiamovil.core.model.ConnectionDay
import com.vigiamovil.core.model.ConnectionReading
import com.vigiamovil.core.model.DeviceReading
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceHistoryTest {
    private val zone = ZoneOffset.ofHours(-3)

    private fun at(day: Int, hour: Int) =
        LocalDateTime.of(2026, 12, day, hour, 0).toInstant(zone).toEpochMilli()

    private fun reading(time: Long, battery: Int?, celsius: Double?, ram: Long, storage: Long) =
        DeviceReading(time, battery, celsius, ram, storage)

    @Test
    fun groupsReadingsByLocalDayNewestFirst() {
        val days = dailyDevice(
            listOf(
                reading(at(23, 23), 30, 31.0, 5, 100),
                reading(at(24, 1), 80, 29.0, 7, 101),
                reading(at(24, 20), 20, 35.5, 6, 103),
            ),
            zone,
        )

        assertEquals(2, days.size)
        val today = days[0]
        assertEquals(2, today.readings)
        assertEquals(20, today.batteryMin)
        assertEquals(80, today.batteryMax)
        assertEquals(35.5, today.maxCelsius!!, 0.01)
        assertEquals(7L, today.maxRamUsedBytes)
        // El almacenamiento es el de la última muestra del día, no el máximo.
        assertEquals(103L, today.storageUsedBytes)
        assertEquals(today.epochDay - 1, days[1].epochDay)
    }

    @Test
    fun missingBatteryDataStaysUnknown() {
        val day = dailyDevice(listOf(reading(at(24, 1), null, null, 5, 100)), zone).single()

        assertNull(day.batteryMin)
        assertNull(day.batteryMax)
        assertNull(day.maxCelsius)
    }

    private fun connected(hour: Int, connection: ConnectionReading?) =
        reading(at(24, hour), 50, 30.0, 5, 100).copy(connection = connection)

    @Test
    fun connectionIsCountedOnlyOverTheReadingsThatSawIt() {
        val day = dailyDevice(
            listOf(
                connected(1, ConnectionReading(wifi = true, mobile = false, offline = false, vpn = true, privateDns = true)),
                connected(7, ConnectionReading(wifi = false, mobile = true, offline = false, vpn = false, privateDns = false)),
                connected(13, ConnectionReading(wifi = false, mobile = false, offline = true, vpn = false, privateDns = null)),
                connected(19, null),
            ),
            zone,
        ).single()

        assertEquals(4, day.readings)
        assertEquals(ConnectionDay(3, wifi = 1, mobile = 1, offline = 1, vpn = 1, privateDns = 1, privateDnsReadings = 2), day.connection)
    }

    @Test
    fun oldReadingsKeepTheConnectionUnknown() {
        assertNull(dailyDevice(listOf(connected(1, null)), zone).single().connection)
    }

    @Test
    fun theNetworkInUseIsWhatGetsNoted() {
        assertEquals(
            ConnectionReading(wifi = true, mobile = false, offline = false, vpn = true, privateDns = false),
            connectionReading(ActiveNetwork(wifi = true, mobile = false, privateDns = false), anyInternet = true, vpn = true),
        )
    }

    @Test
    fun noNetworkAtAllIsNotedAsOffline() {
        assertEquals(
            ConnectionReading(wifi = false, mobile = false, offline = true, vpn = false, privateDns = null),
            connectionReading(null, anyInternet = false, vpn = false),
        )
    }

    @Test
    fun whenAndroidHidesTheNetworkItIsNotTakenAsOffline() {
        // En segundo plano Android puede no dar la red a la app aunque el teléfono esté conectado.
        assertNull(connectionReading(null, anyInternet = true, vpn = false))
    }

    @Test
    fun noReadingsNoDays() {
        assertEquals(emptyList<Any>(), dailyDevice(emptyList(), zone))
    }
}
