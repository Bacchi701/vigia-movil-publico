package com.vigiamovil.core.logic

import com.vigiamovil.core.model.ActiveUse
import com.vigiamovil.core.model.LiveUse
import com.vigiamovil.core.model.ProcessState
import com.vigiamovil.core.model.RunningProcess
import com.vigiamovil.core.model.SensorKind
import org.junit.Assert.assertEquals
import org.junit.Test

class RunningTest {
    private fun process(
        uid: Int,
        state: ProcessState = ProcessState.CACHED,
        pss: Long? = null,
        age: Long? = null,
        packageName: String = "com.ejemplo.u$uid",
        services: Int = 0,
    ) = RunningProcess(1, uid, packageName, listOf(packageName), state, pss, age, List(services) { "s$it" })

    @Test
    fun `the processes of an app are one entry with its most important state and all its memory`() {
        val apps = groupByApp(
            listOf(
                process(10001, ProcessState.CACHED, pss = 100, age = 50, packageName = "com.ejemplo.a", services = 1),
                process(10001, ProcessState.VISIBLE, pss = 200, age = 900, packageName = "com.ejemplo.b"),
                // Sin medida: no suma ni cuenta para la antigüedad.
                process(10001, ProcessState.BACKGROUND, packageName = "com.ejemplo.a", services = 2),
            ),
        )

        assertEquals(
            listOf(
                AppProcesses(
                    uid = 10001, packages = listOf("com.ejemplo.a", "com.ejemplo.b"), state = ProcessState.VISIBLE,
                    pssBytes = 300, pssAgeMillis = 900, processes = 3, services = 3,
                ),
            ),
            apps,
        )
    }

    @Test
    fun `memory that nobody measured is unknown, not zero`() {
        val app = groupByApp(listOf(process(10001), process(10001))).single()

        assertEquals(null, app.pssBytes)
        assertEquals(null, app.pssAgeMillis)
    }

    @Test
    fun `apps are sorted by state and then by memory, unknown last`() {
        val apps = groupByApp(
            listOf(
                process(10001, ProcessState.CACHED, pss = 900),
                process(10002, ProcessState.FOREGROUND),
                process(10003, ProcessState.FOREGROUND, pss = 10),
                process(10004, ProcessState.FOREGROUND, pss = 20),
                process(10005, ProcessState.PERSISTENT, pss = 1),
            ),
        )

        assertEquals(listOf(10005, 10004, 10003, 10002, 10001), apps.map { it.uid })
    }

    @Test
    fun `the uses of an app of one kind are one, since the oldest, with every sensor`() {
        val uses = groupUses(
            listOf(
                ActiveUse(LiveUse.LOCATION, "com.ejemplo.a", 10001, 100, null),
                ActiveUse(LiveUse.LOCATION, "com.ejemplo.a", 10001, 900, null),
                ActiveUse(LiveUse.LOCATION, "com.ejemplo.a", 10001, null, null),
                ActiveUse(LiveUse.CAMERA, "com.ejemplo.a", 10001, null, null),
                ActiveUse(LiveUse.SENSOR, null, 10001, null, SensorKind.STEPS),
                ActiveUse(LiveUse.SENSOR, null, 10001, null, SensorKind.MOTION),
                ActiveUse(LiveUse.SENSOR, null, 10001, null, SensorKind.STEPS),
                ActiveUse(LiveUse.SENSOR, null, 10002, null, SensorKind.STEPS),
            ),
        )

        assertEquals(
            listOf(
                UseGroup(LiveUse.LOCATION, "com.ejemplo.a", 10001, 900, emptyList()),
                UseGroup(LiveUse.CAMERA, "com.ejemplo.a", 10001, null, emptyList()),
                UseGroup(LiveUse.SENSOR, null, 10001, null, listOf(SensorKind.MOTION, SensorKind.STEPS)),
                UseGroup(LiveUse.SENSOR, null, 10002, null, listOf(SensorKind.STEPS)),
            ),
            uses,
        )
    }

    @Test
    fun `sensors of a cached app are not reaching it, but system ones always count`() {
        fun sensor(uid: Int) = ActiveUse(LiveUse.SENSOR, null, uid, null, SensorKind.MOTION)

        val uses = reachableSensorUses(
            listOf(sensor(10001), sensor(10002), sensor(1000), sensor(1_010_002)),
            cachedUids = setOf(10002, 1000, 1_010_002),
        )

        assertEquals(listOf(10001, 1000), uses.map { it.uid })
    }

    @Test
    fun `the same app in two profiles is listed once`() {
        val uses = groupUses(
            listOf(
                ActiveUse(LiveUse.CAMERA, "com.ejemplo.a", 10001, 5, null),
                ActiveUse(LiveUse.CAMERA, "com.ejemplo.a", 1_010_001, 7, null),
            ),
        )

        assertEquals(listOf(UseGroup(LiveUse.CAMERA, "com.ejemplo.a", 10001, 7, emptyList())), uses)
    }
}
