package com.example.data

import com.example.i18n.AppLang
import com.example.i18n.Strings
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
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

    fun parseEpochMs(iso: String): Long = runCatching {
        Instant.parse(iso).toEpochMilli()
    }.getOrElse {
        runCatching {
            ZonedDateTime.parse(iso).toInstant().toEpochMilli()
        }.getOrDefault(System.currentTimeMillis())
    }

    fun getPeriodBounds(period: AnalyticsPeriod, offset: Int, lang: AppLang): PeriodBounds {
        val today = LocalDate.now(zone)
        return when (period) {
            AnalyticsPeriod.ALL -> PeriodBounds(
                period = period,
                offset = 0,
                startMs = null,
                endMs = null,
                label = Strings.t(lang, "analytics.allTime")
            )
            AnalyticsPeriod.WEEK -> {
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(offset.toLong())
                val sunday = monday.plusDays(6)
                val fmt = DateTimeFormatter.ofPattern("MM/dd")
                PeriodBounds(
                    period = period,
                    offset = offset,
                    startMs = monday.atStartOfDay(zone).toInstant().toEpochMilli(),
                    endMs = sunday.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
                    label = "${monday.format(fmt)} – ${sunday.format(fmt)}"
                )
            }
            AnalyticsPeriod.MONTH -> {
                val first = today.withDayOfMonth(1).plusMonths(offset.toLong())
                val next = first.plusMonths(1)
                val label = if (lang == AppLang.EN) {
                    first.format(DateTimeFormatter.ofPattern("MMM yyyy"))
                } else {
                    "${first.year} 年 ${first.monthValue} 月"
                }
                PeriodBounds(
                    period = period,
                    offset = offset,
                    startMs = first.atStartOfDay(zone).toInstant().toEpochMilli(),
                    endMs = next.atStartOfDay(zone).toInstant().toEpochMilli(),
                    label = label
                )
            }
            AnalyticsPeriod.YEAR -> {
                val yr = today.year + offset
                val start = LocalDate.of(yr, 1, 1)
                val end = LocalDate.of(yr + 1, 1, 1)
                PeriodBounds(
                    period = period,
                    offset = offset,
                    startMs = start.atStartOfDay(zone).toInstant().toEpochMilli(),
                    endMs = end.atStartOfDay(zone).toInstant().toEpochMilli(),
                    label = if (lang == AppLang.EN) "$yr" else "$yr 年"
                )
            }
        }
    }

    fun filterByPeriod(records: List<FlightLogRecord>, bounds: PeriodBounds): List<FlightLogRecord> {
        val s = bounds.startMs ?: return records
        val e = bounds.endMs ?: return records
        return records.filter { rec ->
            val ms = parseEpochMs(rec.completedAtIso)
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
            totalMin += r.blockDurationMin
            totalWall += r.actualWallSec
            totalKm += r.distanceKm
            totalNm += r.distanceNm
            airports.add(r.originIata)
            airports.add(r.destIata)
            if (r.originCountry.isNotBlank()) countries.add(r.originCountry)
            if (r.destCountry.isNotBlank()) countries.add(r.destCountry)
            if (r.airlineIata.isNotBlank()) airlines.add(r.airlineIata)
            if (r.focusScore != null) {
                scoreSum += r.focusScore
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

    fun buildPeriodSeries(records: List<FlightLogRecord>, bounds: PeriodBounds, lang: AppLang): List<PeriodBarPoint> {
        return when (bounds.period) {
            AnalyticsPeriod.WEEK -> {
                val labels = if (lang == AppLang.EN) listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                else listOf("一", "二", "三", "四", "五", "六", "日")
                val mins = IntArray(7)
                val cnts = IntArray(7)
                for (r in records) {
                    val dow = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone).dayOfWeek.value - 1
                    mins[dow] += r.blockDurationMin
                    cnts[dow]++
                }
                labels.mapIndexed { i, lbl -> PeriodBarPoint(lbl, mins[i], cnts[i]) }
            }
            AnalyticsPeriod.MONTH -> {
                val ranges = listOf("1-5", "6-10", "11-15", "16-20", "21-25", "26+")
                val mins = IntArray(6)
                val cnts = IntArray(6)
                for (r in records) {
                    val dom = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone).dayOfMonth
                    val idx = ((dom - 1) / 5).coerceIn(0, 5)
                    mins[idx] += r.blockDurationMin
                    cnts[idx]++
                }
                ranges.mapIndexed { i, lbl -> PeriodBarPoint(lbl, mins[i], cnts[i]) }
            }
            AnalyticsPeriod.YEAR -> {
                val mins = IntArray(12)
                val cnts = IntArray(12)
                for (r in records) {
                    val mo = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone).monthValue - 1
                    mins[mo] += r.blockDurationMin
                    cnts[mo]++
                }
                (0..11).map { i -> PeriodBarPoint("${i + 1}", mins[i], cnts[i]) }
            }
            AnalyticsPeriod.ALL -> {
                val today = LocalDate.now(zone)
                val months = (5 downTo 0).map { offset -> today.withDayOfMonth(1).minusMonths(offset.toLong()) }
                val map = months.associateWith { intArrayOf(0, 0) }
                for (r in records) {
                    val zdt = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone)
                    val key = LocalDate.of(zdt.year, zdt.monthValue, 1)
                    map[key]?.let {
                        it[0] += r.blockDurationMin
                        it[1] += 1
                    }
                }
                val fmtEn = DateTimeFormatter.ofPattern("MMM")
                months.map { d ->
                    val arr = map[d]!!
                    val lbl = if (lang == AppLang.EN) d.format(fmtEn) else "${d.monthValue}月"
                    PeriodBarPoint(lbl, arr[0], arr[1])
                }
            }
        }
    }

    fun buildTimeOfDayBuckets(records: List<FlightLogRecord>, lang: AppLang): List<TimeOfDayBucket> {
        val mins = IntArray(4)
        val cnts = IntArray(4)
        for (r in records) {
            val hour = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone).hour
            val idx = when (hour) {
                in 5..8 -> 0
                in 9..12 -> 1
                in 13..17 -> 2
                else -> 3
            }
            mins[idx] += r.blockDurationMin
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
        val totalMin = records.sumOf { it.blockDurationMin }.coerceAtLeast(1)
        val tagMap = liveTags.associateBy { it.id }
        return records.groupBy { it.tagId.ifBlank { "focus" } }
            .map { (tagId, list) ->
                val sample = list.first()
                val live = tagMap[tagId]
                val mins = list.sumOf { it.blockDurationMin }
                val rated = list.mapNotNull { it.focusScore }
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

    fun buildScoreAnalysis(records: List<FlightLogRecord>, lang: AppLang): Pair<List<ScoreTierBucket>, List<ScoreTrendPoint>> {
        val rated = records.filter { it.focusScore != null }
        val total = rated.size.coerceAtLeast(1)
        val c90 = rated.count { (it.focusScore ?: 0) >= 90 }
        val c75 = rated.count { (it.focusScore ?: 0) in 75..89 }
        val c50 = rated.count { (it.focusScore ?: 0) in 50..74 }
        val c0 = rated.count { (it.focusScore ?: 0) < 50 }

        val tiers = listOf(
            ScoreTierBucket(Strings.t(lang, "analytics.tier.90"), "#83D9A6", c90, c90.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.75"), "#77C9DC", c75, c75.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.50"), "#F4C07A", c50, c50.toDouble() / total),
            ScoreTierBucket(Strings.t(lang, "analytics.tier.0"), "#EE8980", c0, c0.toDouble() / total)
        )

        val trend = rated.sortedBy { parseEpochMs(it.completedAtIso) }
            .takeLast(12)
            .map { r ->
                val dt = Instant.ofEpochMilli(parseEpochMs(r.completedAtIso)).atZone(zone)
                ScoreTrendPoint(
                    label = dt.format(DateTimeFormatter.ofPattern("MM/dd")),
                    score = r.focusScore ?: 0,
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

    fun buildVisitedAirports(records: List<FlightLogRecord>): List<VisitedAirportStat> {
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
            val ms = parseEpochMs(r.completedAtIso)
            val o = map.getOrPut(r.originIata) {
                Acc(r.originIata, r.originCity, r.originCountry, r.originLat, r.originLon)
            }
            o.deps++
            o.firstMs = minOf(o.firstMs, ms)
            o.lastMs = maxOf(o.lastMs, ms)

            val d = map.getOrPut(r.destIata) {
                Acc(r.destIata, r.destCity, r.destCountry, r.destLat, r.destLon)
            }
            d.arrs++
            d.firstMs = minOf(d.firstMs, ms)
            d.lastMs = maxOf(d.lastMs, ms)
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
        }
    }

    fun computePilotRank(totalHours: Double): PilotRank {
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
            if (totalHours >= ranks[i].first) currentIdx = i
        }
        val curr = ranks[currentIdx]
        val next = ranks.getOrNull(currentIdx + 1)
        val progress = if (next == null) 1.0
        else ((totalHours - curr.first) / (next.first - curr.first)).coerceIn(0.0, 1.0)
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
