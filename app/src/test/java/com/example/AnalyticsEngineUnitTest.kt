package com.example

import com.example.data.*
import com.example.i18n.AppLang
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Pure JVM unit tests for AnalyticsEngine covering:
 * - Empty collections & zero-duration division safety
 * - Malformed / blank / multi-format ISO timestamps (must NOT fabricate "now")
 * - Cross-timezone, leap year, year-boundary, DST, and extreme period offsets
 * - Blank IATA exclusion, negative metric clamping, score clamping, and NaN/Infinity pilot rank safety
 */
class AnalyticsEngineUnitTest {

    private fun log(
        id: String = "fl_1",
        iso: String = "2026-12-20T08:00:00Z",
        originIata: String = "TPE",
        destIata: String = "NRT",
        originCountry: String = "Taiwan",
        destCountry: String = "Japan",
        airlineIata: String = "BR",
        blockMin: Int = 180,
        wallSec: Int = 10800,
        distKm: Int = 2100,
        distNm: Int = 1134,
        tagId: String = "coding",
        tagLabel: String = "程式",
        focusScore: Int? = 90
    ) = FlightLogRecord(
        id = id,
        completedAtIso = iso,
        originIata = originIata,
        originCity = originIata,
        originCountry = originCountry,
        originLat = 25.08,
        originLon = 121.23,
        destIata = destIata,
        destCity = destIata,
        destCountry = destCountry,
        destLat = 35.76,
        destLon = 140.39,
        airlineIata = airlineIata,
        airlineName = "Carrier $airlineIata",
        flightNumber = "$airlineIata 101",
        aircraftCode = "B78X",
        aircraftName = "Boeing 787-10",
        blockDurationMin = blockMin,
        actualWallSec = wallSec,
        distanceKm = distKm,
        distanceNm = distNm,
        tagId = tagId,
        tagLabel = tagLabel,
        focusScore = focusScore
    )

    @Test
    fun `empty logbook produces zeroed finite analytics without division by zero or NaN`() {
        val empty = emptyList<FlightLogRecord>()
        val kpis = AnalyticsEngine.computeKpis(empty)
        assertEquals(0, kpis.flights)
        assertEquals(0, kpis.totalMinutes)
        assertEquals(0.0, kpis.totalHours, 0.0)
        assertNull(kpis.avgFocusScore)
        assertEquals(0, kpis.uniqueAirports)

        for (period in AnalyticsPeriod.entries) {
            val bounds = AnalyticsEngine.getPeriodBounds(period, 0, AppLang.EN)
            assertTrue(AnalyticsEngine.filterByPeriod(empty, bounds).isEmpty())
            val series = AnalyticsEngine.buildPeriodSeries(empty, bounds, AppLang.EN)
            assertTrue(series.isNotEmpty())
            assertTrue(series.all { it.minutes == 0 && it.flights == 0 })
        }

        val tod = AnalyticsEngine.buildTimeOfDayBuckets(empty, AppLang.ZH_HANT)
        assertEquals(4, tod.size)
        assertTrue(tod.all { it.minutes == 0 && it.share == 0.0 && it.share.isFinite() })

        assertTrue(AnalyticsEngine.buildCategoryBreakdown(empty, AppLang.EN).isEmpty())

        val (tiers, trend) = AnalyticsEngine.buildScoreAnalysis(empty, AppLang.EN)
        assertEquals(4, tiers.size)
        assertTrue(tiers.all { it.count == 0 && it.share == 0.0 && it.share.isFinite() })
        assertTrue(trend.isEmpty())

        assertTrue(AnalyticsEngine.buildVisitedAirports(empty).isEmpty())
    }

    @Test
    fun `parseEpochMsOrNull handles multi-format ISO and rejects invalid strings instead of returning now`() {
        val utc = ZoneId.of("UTC")
        assertNotNull(AnalyticsEngine.parseEpochMsOrNull("2026-12-20T08:00:00Z", utc))
        assertNotNull(AnalyticsEngine.parseEpochMsOrNull("2026-12-20T16:00:00+08:00", utc))
        assertEquals(
            AnalyticsEngine.parseEpochMsOrNull("2026-12-20T08:00:00Z", utc),
            AnalyticsEngine.parseEpochMsOrNull("2026-12-20T16:00:00+08:00", utc)
        )
        assertNotNull(AnalyticsEngine.parseEpochMsOrNull("2026-12-20T08:00:00", utc))
        assertNotNull(AnalyticsEngine.parseEpochMsOrNull("2026-12-20", utc))

        assertNull(AnalyticsEngine.parseEpochMsOrNull("", utc))
        assertNull(AnalyticsEngine.parseEpochMsOrNull("   ", utc))
        assertNull(AnalyticsEngine.parseEpochMsOrNull("not-a-timestamp", utc))
        assertEquals(0L, AnalyticsEngine.parseEpochMs("invalid"))

        // Invalid record MUST NOT leak into current week/month/year or time-of-day buckets
        val today = LocalDate.of(2026, 12, 25)
        val weekBounds = AnalyticsEngine.getPeriodBounds(AnalyticsPeriod.WEEK, 0, AppLang.EN, today, utc)
        val badRecord = log(id = "bad", iso = "corrupted-date", blockMin = 120)
        assertTrue(AnalyticsEngine.filterByPeriod(listOf(badRecord), weekBounds).isEmpty())

        val series = AnalyticsEngine.buildPeriodSeries(listOf(badRecord), weekBounds, AppLang.EN, today, utc)
        assertTrue(series.all { it.minutes == 0 && it.flights == 0 })

        val tod = AnalyticsEngine.buildTimeOfDayBuckets(listOf(badRecord), AppLang.EN, utc)
        assertTrue(tod.all { it.minutes == 0 && it.flights == 0 })
    }

    @Test
    fun `period bounds handle leap years, cross-year weeks, DST, cross-timezone cutoff, and extreme offsets`() {
        val taipei = ZoneId.of("Asia/Taipei")
        val la = ZoneId.of("America/Los_Angeles")

        // Leap year Feb 2024 has 29 days
        val feb2024 = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.MONTH, 0, AppLang.EN, LocalDate.of(2024, 2, 15), taipei
        )
        assertEquals("Feb 2024", feb2024.label)
        val allBoundsEn = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.ALL, 0, AppLang.EN, LocalDate.of(2024, 2, 15), taipei
        )
        val allSeriesEn = AnalyticsEngine.buildPeriodSeries(emptyList(), allBoundsEn, AppLang.EN, LocalDate.of(2024, 2, 15), taipei)
        assertEquals(listOf("Sep", "Oct", "Nov", "Dec", "Jan", "Feb"), allSeriesEn.map { it.label })
        val feb29Rec = log(id = "leap", iso = "2024-02-29T15:00:00+08:00")
        val mar1Rec = log(id = "mar1", iso = "2024-03-01T00:00:00+08:00")
        val filteredFeb = AnalyticsEngine.filterByPeriod(listOf(feb29Rec, mar1Rec), feb2024)
        assertEquals(listOf("leap"), filteredFeb.map { it.id })

        // Cross-year week: Dec 31, 2026 (Thu) -> Mon 12/28 .. Sun 01/03
        val crossYearWeek = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.WEEK, 0, AppLang.EN, LocalDate.of(2026, 12, 31), taipei
        )
        assertEquals("12/28 – 01/03", crossYearWeek.label)
        val jan2Rec = log(id = "jan2", iso = "2027-01-02T12:00:00+08:00")
        assertEquals(1, AnalyticsEngine.filterByPeriod(listOf(jan2Rec), crossYearWeek).size)

        // DST spring-forward week in America/Los_Angeles (2026-03-08) computes cleanly without exception
        val dstWeek = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.WEEK, 0, AppLang.EN, LocalDate.of(2026, 3, 8), la
        )
        assertNotNull(dstWeek.startMs)
        assertNotNull(dstWeek.endMs)
        // 7 days minus 1 hour spring-forward = 167 hours
        assertEquals(167L * 3600L * 1000L, dstWeek.endMs!! - dstWeek.startMs!!)

        // Extreme offsets clamped safely without DateTimeException or Int overflow
        val extremeNeg = AnalyticsEngine.getPeriodBounds(AnalyticsPeriod.YEAR, Int.MIN_VALUE, AppLang.EN, LocalDate.of(2026, 12, 25), taipei)
        val extremePos = AnalyticsEngine.getPeriodBounds(AnalyticsPeriod.YEAR, Int.MAX_VALUE, AppLang.EN, LocalDate.of(2026, 12, 25), taipei)
        assertEquals(-1000, extremeNeg.offset)
        assertEquals(1000, extremePos.offset)
    }

    @Test
    fun `KPIs, time-of-day, categories, score analysis, and visited airports sanitize malformed inputs`() {
        val utc = ZoneId.of("UTC")
        val records = listOf(
            log(id = "r1", iso = "2026-12-20T05:00:00Z", originIata = "tpe", destIata = "NRT", blockMin = 100, focusScore = 150),
            log(id = "r2", iso = "2026-12-21T09:00:00Z", originIata = "  ", destIata = "", blockMin = -50, wallSec = -20, distKm = -100, focusScore = -20),
            log(id = "r3", iso = "2026-12-22T13:00:00Z", originIata = "TPE", destIata = "HKG", blockMin = 60, focusScore = null),
            log(id = "r4", iso = "2026-12-23T04:59:00Z", originIata = "HKG", destIata = "TPE", blockMin = 40, focusScore = 80)
        )

        val kpis = AnalyticsEngine.computeKpis(records)
        assertEquals(4, kpis.flights)
        assertEquals(200, kpis.totalMinutes) // 100 + 0 + 60 + 40
        assertEquals("Blank IATAs excluded and case normalized (TPE, NRT, HKG)", 3, kpis.uniqueAirports)
        assertEquals(3, kpis.ratedCount)
        // Clamped scores: 100, 0, 80 -> average 60
        assertEquals(60, kpis.avgFocusScore)

        // Exact Time-of-Day hour boundaries: 05:00 dawn, 09:00 morning, 13:00 afternoon, 04:59 night
        val tod = AnalyticsEngine.buildTimeOfDayBuckets(records, AppLang.EN, utc)
        assertEquals(100, tod[0].minutes) // dawn (05..08)
        assertEquals(0, tod[1].minutes)   // morning (09..12, clamped -50 -> 0)
        assertEquals(60, tod[2].minutes)  // afternoon (13..17)
        assertEquals(40, tod[3].minutes)  // night (18..04)
        assertEquals(1.0, tod.sumOf { it.share }, 1e-6)

        // Score analysis: clamped scores 100 (>=90), 80 (75..89), 0 (<50)
        val (tiers, trend) = AnalyticsEngine.buildScoreAnalysis(records, AppLang.EN, utc)
        assertEquals(1, tiers[0].count) // 90-100
        assertEquals(1, tiers[1].count) // 75-89
        assertEquals(0, tiers[2].count) // 50-74
        assertEquals(1, tiers[3].count) // 0-49
        assertEquals(listOf(100, 0, 80), trend.map { it.score })

        // Visited airports exclude blank IATAs and sort newest first
        val visited = AnalyticsEngine.buildVisitedAirports(records)
        assertEquals(listOf("TPE", "HKG", "NRT"), visited.map { it.iata })
        assertTrue(visited.none { it.iata.isBlank() })
        val tpeStat = visited.first { it.iata == "TPE" }
        assertEquals(3, tpeStat.visits)
        assertEquals(2, tpeStat.departures)
        assertEquals(1, tpeStat.arrivals)
    }

    @Test
    fun `computePilotRank handles all 6 tiers plus negative, NaN, and Infinity hours`() {
        assertEquals(1, AnalyticsEngine.computePilotRank(0.0).level)
        assertEquals(0.0, AnalyticsEngine.computePilotRank(0.0).progress, 1e-6)

        assertEquals(2, AnalyticsEngine.computePilotRank(5.0).level)
        assertEquals(3, AnalyticsEngine.computePilotRank(15.0).level)
        assertEquals(4, AnalyticsEngine.computePilotRank(40.0).level)
        assertEquals(5, AnalyticsEngine.computePilotRank(100.0).level)

        val maxRank = AnalyticsEngine.computePilotRank(250.0)
        assertEquals(6, maxRank.level)
        assertNull(maxRank.nextHours)
        assertEquals(1.0, maxRank.progress, 1e-6)

        // NaN must NEVER leak into progress
        val nanRank = AnalyticsEngine.computePilotRank(Double.NaN)
        assertEquals(1, nanRank.level)
        assertTrue("Progress must be finite for NaN input", nanRank.progress.isFinite())
        assertEquals(0.0, nanRank.progress, 1e-6)

        val negRank = AnalyticsEngine.computePilotRank(-100.0)
        assertEquals(1, negRank.level)
        assertEquals(0.0, negRank.progress, 1e-6)

        val negInfRank = AnalyticsEngine.computePilotRank(Double.NEGATIVE_INFINITY)
        assertEquals(1, negInfRank.level)
        assertEquals(0.0, negInfRank.progress, 1e-6)

        val posInfRank = AnalyticsEngine.computePilotRank(Double.POSITIVE_INFINITY)
        assertEquals(6, posInfRank.level)
        assertEquals(1.0, posInfRank.progress, 1e-6)
    }

    @Test
    fun `filterByPeriod honors explicit zoneId and buildVisitedAirports ignores invalid timestamps`() {
        val taipei = ZoneId.of("Asia/Taipei")
        val la = ZoneId.of("America/Los_Angeles")

        val taipeiBounds = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.MONTH, 0, AppLang.EN, LocalDate.of(2026, 12, 15), taipei
        )
        val laBounds = AnalyticsEngine.getPeriodBounds(
            AnalyticsPeriod.MONTH, 0, AppLang.EN, LocalDate.of(2026, 12, 15), la
        )

        // Offset-less local datetime near Jan 1 boundary belongs to Dec in LA when evaluated in LA,
        // and to Jan in Taipei when evaluated in Taipei.
        val localDec31Late = log(id = "dec31_local", iso = "2026-12-31T23:30:00")
        assertEquals(listOf("dec31_local"), AnalyticsEngine.filterByPeriod(listOf(localDec31Late), taipeiBounds, taipei).map { it.id })
        assertEquals(listOf("dec31_local"), AnalyticsEngine.filterByPeriod(listOf(localDec31Late), laBounds, la).map { it.id })
        // Evaluated in Taipei (UTC+8), 2026-12-31T23:30+08:00 is 2026-12-31T07:30-08:00 (still Dec in LA),
        // whereas 2027-01-01T02:00 (no offset) interpreted in LA is Jan 2027 (excluded from LA Dec bounds),
        // and interpreted in Taipei is 2026-12-31T10:00-08:00 (included in LA Dec bounds).
        val jan1EarlyLocal = log(id = "jan1_early", iso = "2027-01-01T02:00:00")
        assertTrue(AnalyticsEngine.filterByPeriod(listOf(jan1EarlyLocal), laBounds, la).isEmpty())
        assertEquals(listOf("jan1_early"), AnalyticsEngine.filterByPeriod(listOf(jan1EarlyLocal), laBounds, taipei).map { it.id })

        // Invalid, blank, epoch-0, and negative timestamps must not pollute visited airports
        val mixed = listOf(
            log(id = "bad1", iso = "not-a-date", originIata = "BAD", destIata = "NRT"),
            log(id = "bad2", iso = "", originIata = "EMP", destIata = "NRT"),
            log(id = "bad3", iso = "1970-01-01T00:00:00Z", originIata = "ZER", destIata = "NRT"),
            log(id = "bad4", iso = "1969-12-31T23:00:00Z", originIata = "NEG", destIata = "NRT"),
            log(id = "ok1", iso = "2026-12-20T10:00:00Z", originIata = "TPE", destIata = "NRT")
        )
        val visited = AnalyticsEngine.buildVisitedAirports(mixed, ZoneId.of("UTC"))
        assertEquals(setOf("TPE", "NRT"), visited.map { it.iata }.toSet())
        val nrt = visited.first { it.iata == "NRT" }
        assertEquals(1, nrt.visits)
        assertTrue("firstVisitMs must not be polluted to 0 or Long.MAX_VALUE", nrt.firstVisitMs > 1_700_000_000_000L && nrt.firstVisitMs < Long.MAX_VALUE)
    }
}
