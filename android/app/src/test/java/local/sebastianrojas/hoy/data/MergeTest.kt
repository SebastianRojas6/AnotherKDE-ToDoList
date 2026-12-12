package local.sebastianrojas.hoy.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MergeTest {
    @Test
    fun julianDaysMatchQt() {
        // QDate(2026, 11, 29).toJulianDay()
        assertEquals(2461374L, LocalDate.of(2026, 11, 29).julian())
        assertEquals(LocalDate.of(2026, 11, 29), dateOfJulian(2461374L))
    }

    @Test
    fun deletionAndCreationKeepTheEarliest() {
        val local = TaskState(created = 10, completed = null, deleted = 14, statusAt = 1)
        val remote = TaskState(created = 9, completed = null, deleted = 12, statusAt = 1)
        assertEquals(TaskState(9, null, 12, 1), mergeTask(local, remote))
        assertEquals(12L, mergeTask(local.copy(deleted = null), remote).deleted)
        assertEquals(14L, mergeTask(local, remote.copy(deleted = null)).deleted)
    }

    @Test
    fun newestCompletionChangeWins() {
        val done = TaskState(10, completed = 11, deleted = null, statusAt = 200)
        val reopened = TaskState(10, completed = null, deleted = null, statusAt = 300)
        assertEquals(null, mergeTask(done, reopened).completed)
        assertEquals(11L, mergeTask(reopened.copy(statusAt = 100), done).completed)
        assertEquals(mergeTask(done, reopened), mergeTask(reopened, done))
    }

    @Test
    fun titlesAndText() {
        assertTrue(remoteTitleWins(10, 11))
        assertFalse(remoteTitleWins(10, 10))
        assertEquals("Revisar el capítulo", singleLine("  Revisar\nel capítulo  "))
        assertEquals("Notas \\[á\\] 📝", markdownTitle("Notas [á] 📝"))
    }
}
