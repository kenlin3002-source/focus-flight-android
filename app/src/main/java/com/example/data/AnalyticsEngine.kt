package com.example.data

import com.example.i18n.AppLang
import com.example.i18n.Strings
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class AnalyticsPeriod { WEEK, MONTH, YEAR, ALL }

data class PeriodBounds(
    val period: AnalyticsPeriod,
    val offset: Int,
    val startMs: Long?,
    val endMs: Long?,
    val label: String
)

data class LogbookKpis(
    val flights: Int,
    val totalMinutes: Int,
    val totalHours: Double,
    val totalWallSec: Int,
    val distanceKm: Int,
    val distanceNm: Int,
    val uniqueAirports: Int,
    val uniqueCountries: Int,
    val uniqueAirlines: Int,
    val avgFocusScore: Int?,
    val ratedCount: Int
)

data class PeriodBarPoint(
    val label: String,
    val minutes: Int,
    val flights: Int
)

data class TimeOfDayBucket(
    val key: String,
    val label: String,
    val minutes: Int,
    val flights: Int,
    val share: Double
)

data class CategoryBreakdownItem(
    val tagId: String,
    val label: String,
    val color: String,
    val icon: String,
    val minutes: Int,
    val flights: Int,
    val share: Double,
    val avgScore: Int? = null
)

data class ScoreTierBucket(
    val label: String,
    val color: String,
    val count: Int,
    val share: Double
)

data class ScoreTrendPoint(
    val label: String,
    val score: Int,
    val flightNumber: String
)

data class VisitedAirportStat(
    val iata: String,
    val city: String,
    val country: String,
    val lat: Double,
    val lon: Double,
    val visits: Int,
    val departures: Int,
    val arrivals: Int,
    val firstVisitMs: Long,
    val lastVisitMs: Long
)

object AnalyticsEngine {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun parseEpochMsOrNull(iso: String, zoneId: ZoneId = zone): Long? {
        val trimmed = iso.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { Instant.parse(trimmed).toEpochMilli() }
            .recoverCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
            .recoverCatching { ZonedDateTime.parse(trimmed).toInstant().toEpochMilli() }
            .recoverCatching { LocalDateTime.parse(trimmed).atZone(zoneId).toInstant().toEpochMilli() }
            .recoverCatching { LocalDate.parse(trimmed).atStartOfDay(zoneId).toInstant().toEpochMilli() }
            .getOrNull()
    }

    fun parseEpochMs(iso: String): Long = parseEpochMsOrNull(iso) ?: 0L

    fun getPeriodBounds(
        period: AnalyticsPeriod,
        offset: Int,
        lang: AppLang,
        nowDate: LocalDate = LocalDate.now(zone),
        zoneId: ZoneId = zone
    ): PeriodBounds {
        val safeOffset = offset.coerceIn(-1000, 1000)
        return when (period) {
            AnalyticsPeriod.ALL -> PeriodBounds(
                period = period,
                offset = 0,
                startMs = null,
                endMs = null,
                label = Strings.t(lang, "analytics.allTime")
            )
            AnalyticsPeriod.WEEK -> {
                val monday = nowDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(safeOffset.toLong())
                val sunday = monday.plusDays(6)
                val fmt = DateTimeFormatter.ofPattern("MM/dd")
                PeriodBounds(
                    period = period,
                    offset = safeOffset,
                    startMs = monday.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endMs = sunday.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    label = "${monday.format(fmt)} – ${sunday.format(fmt)}"
                )
            }
            AnalyticsPeriod.MONTH -> {
                val first = nowDate.withDayOfMonth(1).plusMonths(safeOffset.toLong())
                val next = first.plusMonths(1)
                val label = if (lang == AppLang.EN) {
                    first.format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH))
                } else {
                    "${first.year} 年 ${first.monthValue} 月"
                }
                PeriodBounds(
                    period = period,
                    offset = safeOffset,
                    startMs = first.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endMs = next.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    label = label
                )
            }
            AnalyticsPeriod.YEAR -> {
                val yr = nowDate.year + safeOffset
                val start = LocalDate.of(yr, 1, 1)
                val end = LocalDate.of(yr + 1, 1, 1)
                PeriodBounds(
                    period = period,
                    offset = safeOffset,
                    startMs = start.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    endMs = end.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    label = if (lang == AppLang.EN) "$yr" else "$yr 年"
                )
            }
        }
    }

    fun filterByPeriod(
        records: List<FlightLogRecord>,
        bounds: PeriodBounds,
        zoneId: ZoneId = zone
    ): List<FlightLogRecord> {
        val s = bounds.startMs ?: return records
        val e = bounds.endMs ?: return records
        return records.filter { rec ->
            val ms = parseEpochMsOrNull(rec.completedAtIso, zoneId) ?: return@filter false
            ms in s until e
        }
    }

    fun computeKpis(records: List<FlightLogRecord>): LogbookKpis {
        var totalMin = 0
        var totalWall = 0
        var totalKm = 0
        var totalNm = 0
        val airports = HashSet<String>()
        val countries = HashSet<String>()
        val airlines = HashSet<String>()
        var scoreSum = 0
        var scoreCount = 0

        for (r in records) {
            totalMin += max(0, r.blockDurationMin)
            totalWall += max(0, r.actualWallSec)
            totalKm += max(0, r.distanceKm)
            totalNm += max(0, r.distanceNm)
            val orig = r.originIata.trim().uppercase()
            val dest = r.destIata.trim().uppercase()
            if (orig.isNotEmpty()) airports.add(orig)
            if (dest.isNotEmpty()) airports.add(dest)
            val origCountry = r.originCountry.trim()
            val destCountry = r.destCountry.trim()
            if (origCountry.isNotEmpty()) countries.add(origCountry)
            if (destCountry.isNotEmpty()) countries.add(destCountry)
            val airline = r.airlineIata.trim().uppercase()
            if (airline.isNotEmpty()) airlines.add(airline)
            if (r.focusScore != null) {
                scoreSum += r.focusScore.coerceIn(0, 100)
                scoreCount++
            }
        }

        return LogbookKpis(
            flights = records.size,
            totalMinutes = totalMin,
            totalHours = totalMin / 60.0,
            totalWallSec = totalWall,
            distanceKm = totalKm,
            distanceNm = totalNm,
            uniqueAirports = airports.size,
            uniqueCountries = countries.size,
            uniqueAirlines = airlines.size,
            avgFocusScore = if (scoreCount > 0) (scoreSum.toDouble() / scoreCount).roundToInt() else null,
            ratedCount = scoreCount
        )
    }

    fun buildPeriodSeries(
        records: List<FlightLogRecord>,
        bounds: PeriodBounds,
        lang: AppLang,
        nowDate: LocalDate = LocalDate.now(zone),
        zoneId: ZoneId = zone
    ): List<PeriodBarPoint> {
        return when (bounds.period) {
            AnalyticsPeriod.WEEK -> {
                val labels = if (lang == AppLang.EN) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                else listOf("一", "二", "三", "四", "五", "六", "日")
                val mins = IntArray(7)
                val cnts = IntArray(7)
                for (r in records) {
                    val ms = parseEpochMsOrNull(r.completedAtIso, zoneId) ?: continue
                    val dow = Instant.ofEpochMilli(ms).atZone(zoneId).dayOfWeek.value - 1
                    mins[dow] += max(0, r.blockDurationMin)
                    cnts[dow]++
                }
                labels.mapIndexed { i, lbl -> PeriodBarPoint(lbl, mins[i], cnts[i]) }
            }
            AnalyticsPeriod.MONTH -> {
                val ranges = listOf("1-5", "6-10", "11-15", "16-20", "21-25", "26+")
                val mins = IntArray(6)
                val cnts = IntArray(6)
                for (r in records) {
                    val ms = parseEpochMsOrNull(r.completedAtIso, zoneId) ?: continue
                    val dom = Instant.ofEpochMilli(ms).atZone(zoneId).dayOfMonth
                    val idx = ((dom - 1) / 5).coerceIn(0, 5)
                    mins[idx] += max(0, r.blockDurationMin)
                    cnts[idx]++
                }
                ranges.mapIndexed { i, lbl -> PeriodBarPoint(lbl, mins[i], cnts[i]) }
            }
            AnalyticsPeriod.YEAR -> {
                val mins = IntArray(12)
                val cnts = IntArray(12)
                for (r in records) {
                    val ms = parseEpochMsOrNull(r.completedAtIso, zoneId) ?: continue
                    val mo = Instant.ofEpochMilli(ms).atZone(zoneId).monthValue - 1
                    mins[mo] += max(0, r.blockDurationMin)
                    cnts[mo]++
                }
                (0..11).map { i -> PeriodBarPoint("${i + 1}", mins[i], cnts[i]) }
            }
            AnalyticsPeriod.ALL -> {
                val months = (5 downTo 0).map { offset -> nowDate.withDayOfMonth(1).minusMonths(offset.toLong()) }
                val map = months.associateWith { intArrayOf(0, 0) }
                for (r in records) {
                    val ms = parseEpochMsOrNull(r.completedAtIso, zoneId) ?: continue
                    val zdt = Instant.ofEpochMilli(ms).atZone(zoneId)
                    val key = LocalDate.of(zdt.year, zdt.monthValue, 1)
                    map[key]?.let {
                        it[0] += max(0, r.blockDurationMin)
                        it[1] += 1
                    }
                }
                val fmtEn = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
                months.map { d ->
                    val arr = map[d]!!
                    val lbl = if (lang == AppLang.EN) d.format(fmtEn) else "${d.monthValue}月"
                    PeriodBarPoint(lbl, arr[0], arr[1])
                }
            }
        }
    }

    fun buildTimeOfDayBuckets(
        records: List<FlightLogRecord>,
        lang: AppLang,
        zoneId: ZoneId = zone
    ): List<TimeOfDayBucket> {
        val mins = IntArray(4)
        val cnts = IntArray(4)
        for (r in records) {
            val ms = parseEpochMsOrNull(r.completedAtIso, zoneId) ?: continue
            val hour = Instant.ofEpochMilli(ms).atZone(zoneId).hour
            val idx = when (hour) {
                in 5..8 -> 0
                in 9..12 -> 1
                in 13..17 -> 2
                else -> 3
            }
            mins[idx] += max(0, r.blockDurationMin)
            cnts[idx]++
        }
        val total = mins.sum().coerceAtLeast(1)
        val keys = listOf("analytics.tod.dawn", "analytics.tod.morning", "analytics.tod.afternoon", "analytics.tod.night")
        return keys.mapIndexed { i, k ->
            TimeOfDayBucket(
                key = k,
                label = Strings.t(lang, k),
                minutes = mins[i],
                flights = cnts[i],
                share = mins[i].toDouble() / total
            )
        }
    }

    fun buildCategoryBreakdown(
        records: List<FlightLogRecord>,
        lang: AppLang,
        liveTags: List<FocusTag> = emptyList()
    ): List<CategoryBreakdownItem> {
        val totalMin = records.sumOf { max(0, it.blockDurationMin) }.coerceAtLeast(1)
        val tagMap = liveTags.associateBy { it.id }
        return records.groupBy { it.tagId.trim().ifBlank { "focus" } }
            .map { (tagId, list) ->
                val sample = list.first()
                val live = tagMap[tagId]
                val mins = list.sumOf { max(0, it.blockDurationMin) }
                val rated = list.mapNotNull { it.focusScore?.coerceIn(0, 100) }
                val avg = if (rated.isNotEmpty()) rated.average().roundToInt() else null
                CategoryBreakdownItem(
                    tagId = tagId,
                    label = Strings.tagDisplayName(lang, tagId, live?.name ?: sample.tagLabel),
                    color = (live?.color ?: sample.tagColor).ifBlank { "#F2AD84" },
                    icon = (live?.icon ?: sample.tagIcon).ifBlank { "target" },
                    minutes = mins,
                    flights = list.size,
                    share = mins.toDouble() / totalMin,
                    avgScore = avg
                )
            }
            .sortedByDescending { it.minutes }
    }

    fun buildScoreAnalysis(
        records: List<FlightLogRecord>,
        lang: AppLang,
        zoneId: ZoneId = zone
    ): Pair<List<ScoreTierBucket>, List<ScoreTrendPoint>> {
        val rated = records.mapNotNull { r -> r.focusScore?.let { r to it.coerceIn(0, 100) } }
        val total = rated.size.coerceAtLeast(1)
        val c90 = rated.count { it.second >= 90 }
        val c75 = rated.count { it.second in 75..89 }
        val c50 = rated.count { it.second in 50..74 }
        val c0 = rated.count { it.second < 50 }

        val tiers = listOf(
            ScoreTierBucket(Strings.t(lang, "analytics.tier.90"), "#83D9A6", c90, c90.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.75"), "#77C9DC", c75, c75.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.50"), "#F4C07A", c50, c50.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.0"), "#EE8980", c0, c0.toDouble() / total)
        )

        val trend = rated.sortedBy { parseEpochMsOrNull(it.first.completedAtIso, zoneId) ?: Long.MIN_VALUE }
            .takeLast(12)
            .map { (r, clampedScore) ->
                val ms = parseEpochMsOrNull(r.completedAtIso, zoneId)
                val label = if (ms != null) {
                    Instant.ofEpochMilli(ms).atZone(zoneId).format(DateTimeFormatter.ofPattern("MM/dd"))
                } else {
                    "--/--"
                }
                ScoreTrendPoint(
                    label = label,
                    score = clampedScore,
                    flightNumber = r.flightNumber
                )
            }
        return tiers to trend
    }

    fun scoreTierLabel(score: Int?, lang: AppLang): String = when {
        score == null -> Strings.t(lang, "analytics.score.none")
        score >= 90 -> Strings.t(lang, "analytics.score.90")
        score >= 75 -> Strings.t(lang, "analytics.score.75")
        score >= 50 -> Strings.t(lang, "analytics.score.50")
        else -> Strings.t(lang, "analytics.score.0")
    }

    fun buildVisitedAirports(
        records: List<FlightLogRecord>,
        zoneId: ZoneId = zone
    ): List<VisitedAirportStat> {
        data class Acc(
            val iata: String,
            var city: String,
            var country: String,
            val lat: Double,
            val lon: Double,
            var deps: Int = 0,
            var arrs: Int = 0,
            var firstMs: Long = Long.MAX_VALUE,
            var lastMs: Long = Long.MIN_VALUE
        )
        val map = LinkedHashMap<String, Acc>()
        for (r in records) {
            val ms = parseEpochMsOrNull(r.completedAtIso, zoneId)
            if (ms == null || ms <= 0L) continue
            val orig = r.originIata.trim().uppercase()
            if (orig.isNotEmpty()) {
                val o = map.getOrPut(orig) {
                    Acc(orig, r.originCity, r.originCountry, r.originLat, r.originLon)
                }
                o.deps++
                o.firstMs = minOf(o.firstMs, ms)
                o.lastMs = maxOf(o.lastMs, ms)
            }

            val dest = r.destIata.trim().uppercase()
            if (dest.isNotEmpty()) {
                val d = map.getOrPut(dest) {
                    Acc(dest, r.destCity, r.destCountry, r.destLat, r.destLon)
                }
                d.arrs++
                d.firstMs = minOf(d.firstMs, ms)
                d.lastMs = maxOf(d.lastMs, ms)
            }
        }
        return map.values.map {
            VisitedAirportStat(
                iata = it.iata,
                city = it.city,
                country = it.country,
                lat = it.lat,
                lon = it.lon,
                visits = it.deps + it.arrs,
                departures = it.deps,
                arrivals = it.arrs,
                firstVisitMs = it.firstMs,
                lastVisitMs = it.lastMs
            )
        }.sortedByDescending { it.lastVisitMs }
    }

    fun computePilotRank(totalHours: Double): PilotRank {
        val safeHours = when {
            totalHours.isNaN() -> 0.0
            totalHours == Double.POSITIVE_INFINITY -> Double.MAX_VALUE
            else -> max(0.0, totalHours)
        }
        val ranks = listOf(
            Triple(0.0, "見習飛官", "Cadet"),
            Triple(5.0, "二副", "Second Officer"),
            Triple(15.0, "副機長", "First Officer"),
            Triple(40.0, "機長", "Captain"),
            Triple(100.0, "資深機長", "Senior Captain"),
            Triple(250.0, "總機師", "Chief Pilot")
        )
        var currentIdx = 0
        for (i in ranks.indices) {
            if (safeHours >= ranks[i].first) currentIdx = i
        }
        val curr = ranks[currentIdx]
        val next = ranks.getOrNull(currentIdx + 1)
        val progress = if (next == null) 1.0
        else ((safeHours - curr.first) / (next.first - curr.first)).coerceIn(0.0, 1.0)
        return PilotRank(
            level = currentIdx + 1,
            minHours = curr.first,
            nextHours = next?.first,
            titleZh = curr.second,
            titleEn = curr.third,
            progress = progress
        )
    }
}
