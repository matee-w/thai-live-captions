package th.captions.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Calendar
import java.util.Date

class HistoryTest {
    @get:Rule val tmp = TemporaryFolder()
    private val history by lazy { History(tmp.root) }
    private fun daysAgo(d: Int, minutes: Int = 0): Date =
        Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -d); add(Calendar.MINUTE, minutes) }.time
    private fun previews() = history.list().map { it.preview }

    @Test fun keepsThirtyDays() {
        history.save(daysAgo(0), 5, "วันนี้")
        history.save(daysAgo(30, minutes = 5), 5, "เกือบครบ")
        history.save(daysAgo(30, minutes = -5), 5, "เกิน")
        assertEquals(listOf("วันนี้", "เกือบครบ"), previews())
        assertEquals(2, tmp.root.listFiles()!!.size)
    }
    @Test fun deletesOne() {
        history.save(daysAgo(1), 5, "ก"); history.save(daysAgo(2), 5, "ข")
        history.delete(history.list().first())
        assertEquals(listOf("ข"), previews())
    }
    @Test fun deletesAll() {
        history.save(daysAgo(1), 5, "ก"); history.save(daysAgo(2), 5, "ข")
        history.deleteAll()
        assertTrue(history.list().isEmpty())
    }
    @Test fun savingAContinuedSessionReplacesIt() {
        val start = daysAgo(1)
        history.save(start, 5, "ก"); history.save(start, 9, "ก\nข")
        assertEquals(listOf("ก\nข"), history.list().map { it.text })
        assertEquals(9, history.list().single().durationSec)
    }
    @Test fun blankIsNotSaved() { val d = Date(); history.save(d, 5, " "); assertFalse(history.exists(d)) }
}
