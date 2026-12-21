package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalPersistenceAndI18nTest {

    private lateinit var context: Context
    private lateinit var roomDb: FocusFlightDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        roomDb = Room.inMemoryDatabaseBuilder(context, FocusFlightDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        roomDb.close()
    }

    @Test
    fun `app identity resources, minimalist icon, airline vector logos, and 5 warm Liquid Glass themes exist`() {
        assertEquals("Focus Flight", context.getString(R.string.app_name))
        assertNotNull(context.getDrawable(R.drawable.focus_flight_icon))
        assertNotNull(context.getDrawable(R.drawable.focus_flight_adaptive_full))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_background))

        val airlineDrawables = listOf(
            R.drawable.ic_airline_br,
            R.drawable.ic_airline_ci,
            R.drawable.ic_airline_cx,
            R.drawable.ic_airline_jl,
            R.drawable.ic_airline_jx,
            R.drawable.ic_airline_ke,
            R.drawable.ic_airline_sq,
            R.drawable.ic_airline_ua
        )
        airlineDrawables.forEach { resId ->
            assertNotNull("Expected airline drawable $resId to load", context.getDrawable(resId))
        }

        assertEquals(5, com.example.ui.theme.LiquidPalettes.all.size)
        assertEquals(com.example.ui.theme.LiquidThemeId.AURORA, com.example.ui.theme.LiquidThemeId.fromId("aurora"))
        assertEquals(com.example.ui.theme.LiquidThemeId.OBSIDIAN, com.example.ui.theme.LiquidThemeId.fromId("obsidian"))
        assertEquals(com.example.ui.theme.LiquidThemeId.PRISM, com.example.ui.theme.LiquidThemeId.fromId("prism"))
        assertEquals(com.example.ui.theme.LiquidThemeId.AMBER, com.example.ui.theme.LiquidThemeId.fromId("amber"))
        assertEquals(com.example.ui.theme.LiquidThemeId.HORIZON, com.example.ui.theme.LiquidThemeId.fromId("horizon"))
        // Legacy theme IDs migrate gracefully
        assertEquals(com.example.ui.theme.LiquidThemeId.PRISM, com.example.ui.theme.LiquidThemeId.fromId("twilight"))
        assertEquals(com.example.ui.theme.LiquidThemeId.AMBER, com.example.ui.theme.LiquidThemeId.fromId("sandstone"))
        assertEquals("暖極光綠", Strings.t(AppLang.ZH_HANT, "theme.aurora"))
        assertEquals("晨曦海藍", Strings.t(AppLang.ZH_HANT, "theme.horizon"))
        assertEquals("Enting Lin", Strings.t(AppLang.EN, "settings.aboutDev"))
    }

    @Test
    fun `room flight logbook persists, updates, and deletes records offline`() = runTest {
        val dao = roomDb.flightLogDao()
        val rec = FlightLogRecord(
            id = "fl_local_01",
            completedAtIso = "2026-12-20T08:00:00Z",
            originIata = "TPE", originCity = "台北桃園", originCountry = "Taiwan",
            originLat = 25.0777, originLon = 121.2328,
            destIata = "HND", destCity = "東京羽田", destCountry = "Japan",
            destLat = 35.5523, destLon = 139.7797,
            airlineIata = "CI", airlineName = "China Airlines", flightNumber = "CI 220",
            aircraftCode = "A333", aircraftName = "Airbus A330-300",
            blockDurationMin = 175, actualWallSec = 10500,
            distanceKm = 2100, distanceNm = 1134,
            focusScore = 91
        )

        dao.upsert(rec.toEntity())
        val loaded = dao.observeAll().first()
        assertEquals(1, loaded.size)
        assertEquals("CI 220", loaded.first().flightNumber)
        assertEquals(91, loaded.first().focusScore)

        // Update focus score
        dao.upsert(rec.copy(focusScore = 98, focusGoal = "Finished chapter").toEntity())
        val updated = dao.getAll().first().toModel()
        assertEquals(98, updated.focusScore)
        assertEquals("Finished chapter", updated.focusGoal)

        // Delete
        dao.deleteById("fl_local_01")
        assertTrue(dao.getAll().isEmpty())
    }

    @Test
    fun `schema v2 backup export and merge-dedupe preserve data and support web format`() {
        val acc = PilotAccount(
            displayName = "CAPT. ENTING",
            passengerName = "LIN/ENTING",
            homeBase = "TPE",
            currentAirport = "HND",
            locationLocked = true,
            language = "zh-Hant"
        )
        val r1 = FlightLogRecord(
            id = "fl_a1",
            completedAtIso = "2026-12-19T10:00:00Z",
            originIata = "TPE", originCity = "台北", originCountry = "Taiwan",
            originLat = 25.08, originLon = 121.23,
            destIata = "KIX", destCity = "大阪", destCountry = "Japan",
            destLat = 34.43, destLon = 135.24,
            airlineIata = "JX", airlineName = "STARLUX", flightNumber = "JX 820",
            aircraftCode = "A339", aircraftName = "Airbus A330-900neo",
            blockDurationMin = 155, actualWallSec = 9300,
            distanceKm = 1700, distanceNm = 918,
            focusScore = 90
        )

        val exported = BackupManager.exportJson(acc, listOf(r1))
        val (parsedAcc, parsedLogs) = BackupManager.parseBackupJson(exported)

        assertNotNull(parsedAcc)
        assertEquals("CAPT. ENTING", parsedAcc!!.displayName)
        assertTrue(parsedAcc.locationLocked)
        assertEquals(1, parsedLogs.size)
        assertEquals("JX 820", parsedLogs.first().flightNumber)

        // Merge with duplicate + 1 new record
        val r2 = r1.copy(id = "fl_a2", completedAtIso = "2026-12-20T12:00:00Z", flightNumber = "JX 822")
        val (merged, addedCount) = BackupManager.mergeDedupe(listOf(r1), listOf(r1, r2))
        assertEquals(1, addedCount)
        assertEquals(2, merged.size)
        assertEquals("JX 822", merged.first().flightNumber)
    }

    @Test
    fun `bilingual zh-Hant and en dictionaries resolve cleanly`() {
        assertEquals("航班規劃", Strings.t(AppLang.ZH_HANT, "nav.dispatch"))
        assertEquals("Dispatch", Strings.t(AppLang.EN, "nav.dispatch"))
        assertEquals("目前為純離線模式", Strings.t(AppLang.ZH_HANT, "settings.offlineModeTitle"))
        assertEquals("Offline Local Mode", Strings.t(AppLang.EN, "settings.offlineModeTitle"))
        assertEquals("程式", Strings.tagDisplayName(AppLang.ZH_HANT, "coding", "Coding"))
        assertEquals("Coding", Strings.tagDisplayName(AppLang.EN, "coding", "程式"))
    }
}
