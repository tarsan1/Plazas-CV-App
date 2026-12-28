package com.example

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.holidays.HolidayDefaults
import com.example.data.holidays.HolidayManager
import com.example.data.holidays.MadridTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HolidayAndWindowTest {

    private lateinit var db: AppDatabase
    private lateinit var manager: HolidayManager

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        AppDatabase.seedDefaultsIfEmpty(db)
        manager = HolidayManager(db.festivoDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun officialHolidaysCounts2026And2027() {
        val all = HolidayDefaults.officialHolidays2026And2027()
        assertEquals(12, all.count { it.anio == 2026 })
        assertEquals(13, all.count { it.anio == 2027 })
        assertEquals(2027, HolidayDefaults.OFFICIAL_UPDATED_THROUGH_YEAR)
    }

    @Test
    fun mondayAndWednesdayInAndOutOfWindow() = runBlocking {
        val monStart = MadridTime.epochAtDateAndTime("2026-12-14", 8, 0)!!
        val monMid = MadridTime.epochAtDateAndTime("2026-12-14", 14, 30)!!
        val monBefore = MadridTime.epochAtDateAndTime("2026-12-14", 7, 59)!!
        val monAfter = MadridTime.epochAtDateAndTime("2026-12-14", 22, 1)!!
        val wedMorning = MadridTime.epochAtDateAndTime("2026-12-16", 9, 15)!!
        val tueMid = MadridTime.epochAtDateAndTime("2026-12-15", 12, 0)!!
        val thuMid = MadridTime.epochAtDateAndTime("2026-12-17", 12, 0)!!
        val satMid = MadridTime.epochAtDateAndTime("2026-12-19", 12, 0)!!

        assertTrue(manager.evaluateWindow(monStart).inWindow)
        assertTrue(manager.evaluateWindow(monMid).inWindow)
        assertFalse(manager.evaluateWindow(monBefore).inWindow)
        assertFalse(manager.evaluateWindow(monAfter).inWindow)
        assertTrue(manager.evaluateWindow(wedMorning).inWindow)
        assertFalse(manager.evaluateWindow(tueMid).inWindow)
        assertFalse(manager.evaluateWindow(thuMid).inWindow)
        assertFalse(manager.evaluateWindow(satMid).inWindow)
    }

    @Test
    fun skipsOfficial2026And2027Holidays() = runBlocking {
        val holidayDates = listOf(
            "2026-04-06",
            "2026-10-12",
            "2027-03-29",
            "2027-11-01",
            "2027-12-06",
            "2027-12-08"
        )
        for (date in holidayDates) {
            val epoch = MadridTime.epochAtDateAndTime(date, 11, 0)!!
            val eval = manager.evaluateWindow(epoch)
            assertFalse("Expected $date excluded", eval.inWindow)
            assertTrue(eval.isHoliday)
            assertNotNull(eval.holidayName)
        }
    }

    @Test
    fun handlesDstCetAndCestCorrectly() {
        val winterEpoch = MadridTime.epochAtDateAndTime("2026-12-14", 12, 0)!!
        val summerEpoch = MadridTime.epochAtDateAndTime("2026-07-08", 12, 0)!!

        assertEquals(1, MadridTime.ZONE.getOffset(winterEpoch) / 3_600_000)
        assertEquals(2, MadridTime.ZONE.getOffset(summerEpoch) / 3_600_000)
        assertEquals(12, MadridTime.calendarAt(winterEpoch).get(Calendar.HOUR_OF_DAY))
        assertEquals(12, MadridTime.calendarAt(summerEpoch).get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun marksCalendarOutdatedFor2028() = runBlocking {
        val jan2028 = MadridTime.epochAtDateAndTime("2028-01-03", 10, 0)!!
        assertTrue(manager.isCalendarOutdated(jan2028))
        assertTrue(manager.evaluateWindow(jan2028).isCalendarOutdated)
    }
}
