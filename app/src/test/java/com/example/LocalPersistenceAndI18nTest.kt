package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.*
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.theme.AppearanceMode
import com.example.ui.theme.LiquidPalettes
import com.example.ui.theme.LiquidThemeId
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
    fun `app identity resources, clean icons, airline vector logos, and 4 warm Dark-Light Liquid Glass themes exist`() {
        assertEquals("Seat 31F", context.getString(R.string.app_name))
        assertNotNull(context.getDrawable(R.drawable.ic_seat31f_mark))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_background))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_monochrome))
        assertNotNull(context.getDrawable(R.drawable.ic_enting_studio_mark))
        assertNotNull(context.getDrawable(R.drawable.ic_enting_studio_mark_accent))
        assertEquals("關於 Seat 31F", Strings.t(AppLang.ZH_HANT, "settings.aboutRow"))
        assertEquals("About Seat 31F", Strings.t(AppLang.EN, "settings.aboutRow"))
        assertEquals("31F", PilotAccount().defaultSeat)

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

        // 4 Seat 31F Liquid Glass themes in BOTH Dark and Light modes (NOIR default first)
        val darkThemes = LiquidPalettes.all(isDark = true)
        val lightThemes = LiquidPalettes.all(isDark = false)
        assertEquals(4, darkThemes.size)
        assertEquals(4, lightThemes.size)
        assertTrue(darkThemes.all { it.isDark })
        assertTrue(lightThemes.all { !it.isDark })
        assertEquals(
            listOf(LiquidThemeId.NOIR, LiquidThemeId.HORIZON, LiquidThemeId.TITANIUM, LiquidThemeId.BLUE_HOUR),
            darkThemes.map { it.id }
        )
        assertEquals(
            listOf(LiquidThemeId.NOIR, LiquidThemeId.HORIZON, LiquidThemeId.TITANIUM, LiquidThemeId.BLUE_HOUR),
            lightThemes.map { it.id }
        )
        assertEquals("noir", PilotAccount().themeId)

        // Current IDs
        assertEquals(LiquidThemeId.NOIR, LiquidThemeId.fromId("noir"))
        assertEquals(LiquidThemeId.HORIZON, LiquidThemeId.fromId("horizon"))
        assertEquals(LiquidThemeId.TITANIUM, LiquidThemeId.fromId("titanium"))
        assertEquals(LiquidThemeId.BLUE_HOUR, LiquidThemeId.fromId("blue_hour"))

        // Legacy theme IDs migrate gracefully without breaking existing DataStore / Firestore accounts
        assertEquals(LiquidThemeId.NOIR, LiquidThemeId.fromId("obsidian"))
        assertEquals(LiquidThemeId.HORIZON, LiquidThemeId.fromId("prism"))
        assertEquals(LiquidThemeId.TITANIUM, LiquidThemeId.fromId("sage"))
        assertEquals(LiquidThemeId.TITANIUM, LiquidThemeId.fromId("aurora"))
        assertEquals(LiquidThemeId.BLUE_HOUR, LiquidThemeId.fromId("twilight"))
        assertEquals(LiquidThemeId.BLUE_HOUR, LiquidThemeId.fromId("amber"))
        assertEquals(LiquidThemeId.BLUE_HOUR, LiquidThemeId.fromId("sandstone"))
        assertEquals(LiquidThemeId.NOIR, LiquidThemeId.fromId(null))
        assertEquals(LiquidThemeId.NOIR, LiquidThemeId.fromId("unknown_legacy"))

        // Appearance modes parse cleanly
        assertEquals(AppearanceMode.SYSTEM, AppearanceMode.fromId("system"))
        assertEquals(AppearanceMode.DARK, AppearanceMode.fromId("dark"))
        assertEquals(AppearanceMode.LIGHT, AppearanceMode.fromId("light"))
        assertEquals(AppearanceMode.SYSTEM, AppearanceMode.fromId(null))

        // Theme labels & Logo tag moved to NOIR
        assertEquals("曜石", Strings.t(AppLang.ZH_HANT, "theme.noir"))
        assertEquals("31F Noir", Strings.t(AppLang.EN, "theme.noir"))
        assertEquals("Logo", Strings.t(AppLang.ZH_HANT, "theme.noirTag"))
        assertEquals("Logo", Strings.t(AppLang.EN, "theme.noirTag"))
        assertEquals("晴空", Strings.t(AppLang.ZH_HANT, "theme.horizon"))
        assertEquals("Horizon", Strings.t(AppLang.EN, "theme.horizon"))
        assertEquals("鈦銀", Strings.t(AppLang.ZH_HANT, "theme.titanium"))
        assertEquals("Titanium", Strings.t(AppLang.EN, "theme.titanium"))
        assertEquals("暮紫", Strings.t(AppLang.ZH_HANT, "theme.blue_hour"))
        assertEquals("Blue Hour", Strings.t(AppLang.EN, "theme.blue_hour"))
        assertEquals("Enting Studio", Strings.t(AppLang.EN, "settings.aboutDev"))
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
    fun `schema v2 backup export, merge-dedupe, and web nested account format work seamlessly`() {
        val acc = PilotAccount(
            displayName = "CAPT. ENTING",
            passengerName = "LIN/ENTING",
            homeBase = "TPE",
            currentAirport = "HND",
            locationLocked = true,
            language = "zh-Hant",
            themeId = "sage",
            appearanceMode = "light"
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
        assertEquals("sage", parsedAcc.themeId)
        assertEquals("light", parsedAcc.appearanceMode)
        assertEquals(1, parsedLogs.size)
        assertEquals("JX 820", parsedLogs.first().flightNumber)

        // Web v3.2 nested schema v2 JSON compatibility
        val webNestedJson = """
            {
              "schemaVersion": 2,
              "account": {
                "profile": {
                  "displayName": "WEB PILOT",
                  "passengerName": "LIN/WEB",
                  "homeBase": "TSA"
                },
                "pilotState": {
                  "currentAirport": "NRT",
                  "locationLocked": true
                },
                "preferences": {
                  "defaultSeat": "01A",
                  "language": "en",
                  "autoStartAudio": false,
                  "chimeEnabled": true
                }
              },
              "logbook": []
            }
        """.trimIndent()
        val (webAcc, _) = BackupManager.parseBackupJson(webNestedJson)
        assertNotNull(webAcc)
        assertEquals("WEB PILOT", webAcc!!.displayName)
        assertEquals("LIN/WEB", webAcc.passengerName)
        assertEquals("TSA", webAcc.homeBase)
        assertEquals("NRT", webAcc.currentAirport)
        assertTrue(webAcc.locationLocked)
        assertEquals("01A", webAcc.defaultSeat)
        assertEquals("en", webAcc.language)
        assertFalse(webAcc.autoCabinAudio)

        // Merge with duplicate + 1 new record
        val r2 = r1.copy(id = "fl_a2", completedAtIso = "2026-12-20T12:00:00Z", flightNumber = "JX 822")
        val (merged, addedCount) = BackupManager.mergeDedupe(listOf(r1), listOf(r1, r2))
        assertEquals(1, addedCount)
        assertEquals(2, merged.size)
        assertEquals("JX 822", merged.first().flightNumber)
    }

    @Test
    fun `bilingual zh-Hant and en dictionaries are crisp and free of redundant filler`() {
        assertEquals("", Strings.t(AppLang.ZH_HANT, "brand.sub"))
        assertEquals("", Strings.t(AppLang.EN, "brand.sub"))
        assertEquals("航班", Strings.t(AppLang.ZH_HANT, "nav.dispatch"))
        assertEquals("Flights", Strings.t(AppLang.EN, "nav.dispatch"))
        assertEquals("本機離線", Strings.t(AppLang.ZH_HANT, "settings.offlineModeTitle"))
        assertEquals("Local Offline", Strings.t(AppLang.EN, "settings.offlineModeTitle"))
        assertEquals("程式", Strings.tagDisplayName(AppLang.ZH_HANT, "coding", "Coding"))
        assertEquals("Coding", Strings.tagDisplayName(AppLang.EN, "coding", "程式"))
    }

    @Test
    fun `FlightLogRecord defaults to 31F and commercial, and Room MIGRATION_1_2 preserves existing rows`() {
        val sample = FlightLogRecord(
            id = "fl_def_01",
            completedAtIso = "2026-12-27T10:00:00Z",
            originIata = "TPE", originCity = "台北", originLat = 25.08, originLon = 121.23,
            destIata = "NRT", destCity = "東京", destLat = 35.76, destLon = 140.39,
            airlineIata = "BR", airlineName = "EVA Air", flightNumber = "BR 198",
            aircraftCode = "A359", aircraftName = "Airbus A350-900",
            blockDurationMin = 180, actualWallSec = 10800, distanceKm = 2180, distanceNm = 1177
        )
        assertEquals("31F", sample.seat)
        assertEquals(OperationMode.COMMERCIAL.id, sample.operationMode)

        // Legacy backup JSON missing operationMode and seat parses with 31F / commercial defaults
        val legacyJson = """
            {
              "schemaVersion": 2,
              "logbook": [
                {
                  "id": "fl_legacy_1",
                  "completedAtIso": "2026-12-20T08:00:00Z",
                  "originIata": "TPE",
                  "originCity": "Taipei",
                  "originLat": 25.08,
                  "originLon": 121.23,
                  "destIata": "HKG",
                  "destCity": "Hong Kong",
                  "destLat": 22.31,
                  "destLon": 113.91,
                  "airlineIata": "CX",
                  "airlineName": "Cathay Pacific",
                  "flightNumber": "CX 495",
                  "aircraftCode": "A359",
                  "aircraftName": "Airbus A350-900"
                }
              ]
            }
        """.trimIndent()
        val (_, legacyLogs) = BackupManager.parseBackupJson(legacyJson)
        assertEquals(1, legacyLogs.size)
        assertEquals("31F", legacyLogs.first().seat)
        assertEquals("commercial", legacyLogs.first().operationMode)

        // Explicit Room MIGRATION_1_2 on a real v1 SQLite table
        val dbName = "test_migration_1_2.db"
        context.deleteDatabase(dbName)
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS flight_logs (
                                id TEXT NOT NULL PRIMARY KEY,
                                completedAtIso TEXT NOT NULL,
                                originIata TEXT NOT NULL,
                                originCity TEXT NOT NULL,
                                originCountry TEXT NOT NULL,
                                originLat REAL NOT NULL,
                                originLon REAL NOT NULL,
                                destIata TEXT NOT NULL,
                                destCity TEXT NOT NULL,
                                destCountry TEXT NOT NULL,
                                destLat REAL NOT NULL,
                                destLon REAL NOT NULL,
                                airlineIata TEXT NOT NULL,
                                airlineName TEXT NOT NULL,
                                airlineZh TEXT NOT NULL,
                                airlineColor TEXT NOT NULL,
                                flightNumber TEXT NOT NULL,
                                aircraftCode TEXT NOT NULL,
                                aircraftName TEXT NOT NULL,
                                seat TEXT NOT NULL,
                                blockDurationMin INTEGER NOT NULL,
                                actualWallSec INTEGER NOT NULL,
                                distanceKm INTEGER NOT NULL,
                                distanceNm INTEGER NOT NULL,
                                speedMode TEXT NOT NULL,
                                focusGoal TEXT NOT NULL,
                                goalCompleted INTEGER NOT NULL,
                                tagId TEXT NOT NULL,
                                tagName TEXT NOT NULL,
                                tagColor TEXT NOT NULL,
                                tagIcon TEXT NOT NULL,
                                focusScore INTEGER,
                                status TEXT NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO flight_logs VALUES (
                                'fl_v1_row', '2026-12-01T10:00:00Z', 'TPE', '台北', 'Taiwan', 25.08, 121.23,
                                'HND', '東京', 'Japan', 35.55, 139.78, 'CI', 'China Airlines', '中華航空', '#F2AD84',
                                'CI 220', 'A333', 'Airbus A330-300', '31F', 180, 10800, 2100, 1134, '1:1',
                                '', 0, 'deep', 'Deep Focus', '#F2AD84', 'target', 90, 'arrived'
                            )
                            """.trimIndent()
                        )
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqliteDb = helper.writableDatabase
        FocusFlightDatabase.MIGRATION_1_2.migrate(sqliteDb)
        sqliteDb.query("SELECT id, operationMode FROM flight_logs WHERE id = 'fl_v1_row'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("fl_v1_row", cursor.getString(0))
            assertEquals("commercial", cursor.getString(1))
        }
        helper.close()
        context.deleteDatabase(dbName)
    }
}
