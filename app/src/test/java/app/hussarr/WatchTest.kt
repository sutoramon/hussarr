package app.hussarr

import app.hussarr.background.Alert
import app.hussarr.background.Ended
import app.hussarr.background.Memory
import app.hussarr.background.Observation
import app.hussarr.background.Stuck
import app.hussarr.background.Trouble
import app.hussarr.background.watch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTest {
    private val up = mapOf(1L to ("Sonarr" to true), 2L to ("qB" to true))
    private fun event(id: String, at: Long, source: Long = 1, failed: Boolean = false) = Ended(source, id, "T-$id", at, failed)

    @Test
    fun `first look is silent and later ones report only what is new`() {
        val first = Observation(up, imports = listOf(event("a", 10)), stuck = listOf(Stuck("1/1", "Old", "")))
        val (silent, memory) = watch(null, first)
        assertTrue(silent.isEmpty())

        val next = first.copy(imports = listOf(event("b", 20), event("b", 20), event("c", 21, failed = true), event("a", 10)))
        val (alerts, later) = watch(Memory.fromJson(memory.toJson()), next)
        assertEquals(listOf(Alert.Finished("T-b"), Alert.Failed("T-c")), alerts)
        assertTrue(watch(later, next).first.isEmpty())
    }

    @Test
    fun `the very first event of a server is reported`() {
        val (_, memory) = watch(null, Observation(up))
        assertEquals(listOf(Alert.Finished("T-a")), watch(memory, Observation(up, imports = listOf(event("a", 10)))).first)
    }

    @Test
    fun `a download that sonarr handles is not reported twice`() {
        val (_, memory) = watch(null, Observation(up))
        val now = Observation(up, downloads = listOf(event("abc", 10, 2), event("own", 11, 2)), managedIds = setOf("ABC"))
        assertEquals(listOf(Alert.Finished("T-own")), watch(memory, now).first)
    }

    @Test
    fun `outages need two looks, and being away is not one`() {
        val down = mapOf(1L to ("Sonarr" to false), 2L to ("qB" to true))
        val (_, m1) = watch(null, Observation(up))
        val (a2, m2) = watch(m1, Observation(down))
        assertTrue(a2.isEmpty())
        val (a3, m3) = watch(m2, Observation(down))
        assertEquals(listOf(Alert.ServerDown("Sonarr")), a3)
        val away = Observation(up.mapValues { it.value.first to false })
        val (a4, m4) = watch(m3, away)
        assertTrue(a4.isEmpty())
        val (a5, m5) = watch(m4, Observation(down))
        assertTrue(a5.isEmpty())
        assertEquals(listOf(Alert.ServerUp("Sonarr")), watch(m5, Observation(up)).first)
    }

    @Test
    fun `events during an outage are caught up with`() {
        val (_, m1) = watch(null, Observation(up, imports = listOf(event("a", 10))))
        val (_, m2) = watch(m1, Observation(mapOf(1L to ("Sonarr" to false), 2L to ("qB" to true))))
        assertEquals(listOf(Alert.Finished("T-b")), watch(m2, Observation(up, imports = listOf(event("a", 10), event("b", 15)))).first)
    }

    @Test
    fun `warnings of a server are reported once`() {
        fun look(vararg keys: String) = Observation(up, troubles = mapOf(1L to keys.map { Trouble(it, "T-$it", "text") }))
        // What an earlier version of the app remembered knows no warnings.
        val old = Memory.fromJson("""{"newest":{"1":5},"suspected":[],"down":[],"stuck":[]}""")
        val (first, m1) = watch(old, look("a"))
        assertTrue(first.isEmpty())
        val (second, m2) = watch(Memory.fromJson(m1.toJson()), look("a", "b"))
        assertEquals(listOf(Alert.Trouble("Sonarr", "T-b", "text")), second)
        // A look that could not ask changes nothing.
        val (_, m3) = watch(m2, Observation(up))
        assertTrue(watch(m3, look("a", "b")).first.isEmpty())
    }
}
