package com.example.data

import com.example.i18n.AppLang
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class CountryRegionGroup(val code: String, val zhLabel: String) {
    EA("EA", "東亞"),
    SEA("SEA", "東南亞"),
    NA("NA", "北美"),
    EU("EU", "歐洲"),
    OC("OC", "大洋洲"),
    ME("ME", "中東"),
    SA("SA", "南亞"),
    LATAM("LATAM", "拉丁美洲"),
    AF("AF", "非洲"),
    ASIA("ASIA", "亞洲"),
    OTHER("OTHER", "其他");

    companion object {
        fun fromRegionCode(code: String): CountryRegionGroup =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: OTHER
    }
}

data class OnboardingAirportOption(
    val iata: String,
    val cityZh: String,
    val cityEn: String,
    val hubScore: Int,
    val outboundRouteCount: Int
) {
    fun displayCity(lang: AppLang): String = if (lang == AppLang.EN) cityEn else cityZh
}

data class OnboardingCountryEntry(
    val id: String,
    val iso: String,
    val nameEn: String,
    val nameZh: String,
    val regionGroup: CountryRegionGroup,
    val featuredRank: Int,
    val isTop100: Boolean,
    val popularityScore: Long,
    val airports: List<OnboardingAirportOption>
) {
    fun displayName(lang: AppLang): String = if (lang == AppLang.EN) nameEn else nameZh
    val totalAirports: Int get() = airports.size
    val hasMoreAirports: Boolean get() = airports.size > OnboardingGeoCatalog.MAX_VISIBLE_AIRPORT_CHIPS
}

data class OnboardingCountrySection(
    val regionLabel: String,
    val countries: List<OnboardingCountryEntry>
)

/**
 * Dynamically indexes all countries (~260) and airports (~5,467) from [AviationDatabase]
 * for the 3-step Seat 31F Onboarding check-in flow:
 * - 8 featured countries (pure official names, no ISO prefixes or flag emojis)
 * - Top 100 countries by route/hub popularity when search is empty (EN: A-Z; ZH: continent groups)
 * - Full 260-country & IATA search when typing
 * - Top 6 home-base airports per country prioritizing real commercial hubs (outboundRouteCount > 0)
 * - Clean city localization fallback that never outputs duplicated "國名 · 國名"
 */
class OnboardingGeoCatalog(
    val countries: List<OnboardingCountryEntry>
) {
    val byId: Map<String, OnboardingCountryEntry> = countries.associateBy { it.id }
    val featuredCountries: List<OnboardingCountryEntry> =
        countries.filter { it.featuredRank >= 0 }.sortedBy { it.featuredRank }
    val top100Countries: List<OnboardingCountryEntry> =
        countries.filter { it.isTop100 }

    fun countryForAirport(iata: String): OnboardingCountryEntry? {
        val code = iata.trim().uppercase()
        return countries.firstOrNull { c -> c.airports.any { it.iata == code } }
    }

    fun featuredWithSelection(selectedCountryId: String): List<OnboardingCountryEntry> {
        val selected = byId[selectedCountryId] ?: featuredCountries.firstOrNull() ?: return emptyList()
        return if (selected.featuredRank >= 0) {
            featuredCountries
        } else {
            listOf(selected) + featuredCountries.take((FEATURED_COUNTRY_ORDER.size - 1).coerceAtLeast(0))
        }
    }

    fun visibleAirportsForCountry(
        country: OnboardingCountryEntry,
        selectedIata: String
    ): List<OnboardingAirportOption> {
        val top = country.airports.take(MAX_VISIBLE_AIRPORT_CHIPS)
        if (top.any { it.iata.equals(selectedIata, ignoreCase = true) }) {
            return top
        }
        val selected = country.airports.firstOrNull { it.iata.equals(selectedIata, ignoreCase = true) }
            ?: return top
        return listOf(selected) + country.airports.filterNot { it.iata == selected.iata }
            .take((MAX_VISIBLE_AIRPORT_CHIPS - 1).coerceAtLeast(0))
    }

    fun filterCountries(query: String): List<OnboardingCountryEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return top100Countries
        return countries.filter { c ->
            c.nameZh.lowercase(Locale.ROOT).contains(q) ||
                c.nameEn.lowercase(Locale.ROOT).contains(q) ||
                c.id.lowercase(Locale.ROOT).contains(q) ||
                c.iso.equals(q, ignoreCase = true) ||
                c.airports.any { a ->
                    a.iata.lowercase(Locale.ROOT).contains(q) ||
                        a.cityZh.lowercase(Locale.ROOT).contains(q) ||
                        a.cityEn.lowercase(Locale.ROOT).contains(q)
                }
        }
    }

    fun countriesSortedEn(query: String): List<OnboardingCountryEntry> =
        filterCountries(query).sortedBy { it.nameEn.lowercase(Locale.ROOT) }

    fun countriesGroupedZh(query: String): List<OnboardingCountrySection> {
        val filtered = filterCountries(query)
        return CountryRegionGroup.entries.mapNotNull { group ->
            val items = filtered.filter { it.regionGroup == group }
            if (items.isEmpty()) null else OnboardingCountrySection(group.zhLabel, items)
        }
    }

    fun filterAirports(country: OnboardingCountryEntry, query: String): List<OnboardingAirportOption> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return country.airports
        return country.airports.filter { a ->
            a.iata.lowercase(Locale.ROOT).contains(q) ||
                a.cityZh.lowercase(Locale.ROOT).contains(q) ||
                a.cityEn.lowercase(Locale.ROOT).contains(q)
        }
    }

    companion object {
        const val MAX_VISIBLE_AIRPORT_CHIPS = 6
        const val TOP_COUNTRY_LIMIT = 100

        val FEATURED_COUNTRY_ORDER: List<String> = listOf(
            "Taiwan",
            "Japan",
            "South Korea",
            "Hong Kong",
            "Singapore",
            "China",
            "United States",
            "United Kingdom"
        )

        private val ZH_TW_LOCALE: Locale = Locale.forLanguageTag("zh-Hant-TW")
        private val COUNTRY_ZH_CACHE: ConcurrentHashMap<String, String> = ConcurrentHashMap()

        /**
         * Official Taiwan Traditional Chinese naming overrides for major and frequently
         * shortened/variant countries. Any country outside this map automatically resolves
         * via ICU/CLDR [ZH_TW_LOCALE] using its ISO-3166 alpha-2 code.
         */
        private val OFFICIAL_ZH_COUNTRY_NAMES: Map<String, String> = mapOf(
            "Taiwan" to "台灣",
            "Japan" to "日本",
            "South Korea" to "韓國",
            "North Korea" to "北韓",
            "Hong Kong" to "香港",
            "Macau" to "澳門",
            "Singapore" to "新加坡",
            "China" to "中國",
            "United States" to "美國",
            "United Kingdom" to "英國",
            "United Arab Emirates" to "阿拉伯聯合大公國",
            "Saudi Arabia" to "沙烏地阿拉伯",
            "Canada" to "加拿大",
            "Australia" to "澳洲",
            "New Zealand" to "紐西蘭",
            "France" to "法國",
            "Germany" to "德國",
            "Italy" to "義大利",
            "Spain" to "西班牙",
            "Portugal" to "葡萄牙",
            "Netherlands" to "荷蘭",
            "Belgium" to "比利時",
            "Switzerland" to "瑞士",
            "Austria" to "奧地利",
            "Sweden" to "瑞典",
            "Norway" to "挪威",
            "Denmark" to "丹麥",
            "Finland" to "芬蘭",
            "Iceland" to "冰島",
            "Ireland" to "愛爾蘭",
            "Poland" to "波蘭",
            "Czechia" to "捷克",
            "Czech Republic" to "捷克",
            "Greece" to "希臘",
            "Turkey" to "土耳其",
            "Russia" to "俄羅斯",
            "Ukraine" to "烏克蘭",
            "Thailand" to "泰國",
            "Vietnam" to "越南",
            "Indonesia" to "印尼",
            "Malaysia" to "馬來西亞",
            "Philippines" to "菲律賓",
            "India" to "印度",
            "Brazil" to "巴西",
            "Mexico" to "墨西哥",
            "Argentina" to "阿根廷",
            "Colombia" to "哥倫比亞",
            "Chile" to "智利",
            "Peru" to "秘魯",
            "South Africa" to "南非",
            "Egypt" to "埃及",
            "Morocco" to "摩洛哥",
            "Qatar" to "卡達",
            "Israel" to "以色列",
            "Kazakhstan" to "哈薩克",
            "Congo (Kinshasa)" to "剛果民主共和國",
            "Congo (Brazzaville)" to "剛果共和國",
            "Cote d'Ivoire" to "象牙海岸",
            "Bosnia and Herzegovina" to "波士尼亞與赫塞哥維納",
            "Laos" to "寮國",
            "Myanmar" to "緬甸",
            "Cambodia" to "柬埔寨",
            "Brunei" to "汶萊",
            "Maldives" to "馬爾地夫",
            "Sri Lanka" to "斯里蘭卡",
            "Nepal" to "尼泊爾",
            "Bhutan" to "不丹",
            "Mongolia" to "蒙古",
            "Iran" to "伊朗",
            "Iraq" to "伊拉克",
            "Jordan" to "約旦",
            "Kuwait" to "科威特",
            "Oman" to "阿曼",
            "Bahrain" to "巴林",
            "Lebanon" to "黎巴嫩",
            "Croatia" to "克羅埃西亞",
            "Hungary" to "匈牙利",
            "Romania" to "羅馬尼亞",
            "Bulgaria" to "保加利亞",
            "Slovakia" to "斯洛伐克",
            "Slovenia" to "斯洛維尼亞",
            "Serbia" to "塞爾維亞",
            "Estonia" to "愛沙尼亞",
            "Latvia" to "拉脫維亞",
            "Lithuania" to "立陶宛",
            "Luxembourg" to "盧森堡",
            "Malta" to "馬爾他",
            "Cyprus" to "賽普勒斯",
            "Georgia" to "喬治亞",
            "Kenya" to "肯亞",
            "Ethiopia" to "衣索比亞",
            "Nigeria" to "奈及利亞",
            "Algeria" to "阿爾及利亞",
            "Tunisia" to "突尼西亞",
            "Ghana" to "迦納",
            "Senegal" to "塞內加爾",
            "Tanzania" to "坦尚尼亞",
            "Namibia" to "納米比亞",
            "Botswana" to "波札那",
            "Zimbabwe" to "辛巴威",
            "Sudan" to "蘇丹",
            "Fiji" to "斐濟",
            "Guam" to "關島",
            "Puerto Rico" to "波多黎各",
            "Costa Rica" to "哥斯大黎加",
            "Panama" to "巴拿馬",
            "Dominican Republic" to "多明尼加",
            "Jamaica" to "牙買加",
            "Cuba" to "古巴",
            "Ecuador" to "厄瓜多",
            "Uruguay" to "烏拉圭",
            "Paraguay" to "巴拉圭",
            "Bolivia" to "玻利維亞",
            "Venezuela" to "委內瑞拉"
        )

        private val EXTRA_COUNTRY_ZH_ALIASES: Set<String> = setOf(
            "台灣", "臺灣", "中國", "大陸", "中國大陸", "南韓", "韓國", "阿聯酋", "阿拉伯聯合大公國",
            "美國", "英國", "日本", "德國", "法國", "義大利", "西班牙", "澳洲", "紐西蘭",
            "加拿大", "泰國", "越南", "菲律賓", "印尼", "馬來西亞", "冰島", "挪威", "瑞典",
            "瑞士", "奧地利", "荷蘭", "比利時", "丹麥", "芬蘭", "希臘", "土耳其", "俄羅斯",
            "印度", "巴西", "墨西哥", "阿根廷", "哥倫比亞", "南非", "埃及", "摩洛哥", "波蘭",
            "沙烏地阿拉伯", "伊朗", "哈薩克", "阿爾及利亞", "愛爾蘭", "葡萄牙", "捷克", "匈牙利"
        )

        private val CITY_STATE_ISOS: Set<String> = setOf("HK", "SG", "MO", "MC", "GI", "VA")

        fun fromDatabase(db: AviationDatabase): OnboardingGeoCatalog {
            if (db.airports.isEmpty()) return OnboardingGeoCatalog(emptyList())

            val grouped = db.airports.groupBy { it.country.trim().ifBlank { "Other" } }
            val rawEntries = grouped.map { (countryId, list) ->
                val primaryIso = list
                    .map { it.iso.trim().uppercase(Locale.ROOT) }
                    .filter { it.length == 2 }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    .orEmpty()

                val dominantRegionCode = list
                    .groupingBy { it.region }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    ?: "OTHER"
                val regionGroup = CountryRegionGroup.fromRegionCode(dominantRegionCode)
                val nameZh = resolveCountryNameZh(countryId, primaryIso)

                val sortedAirports = list.map { ap ->
                    val outboundCount = db.routes[ap.iata]?.size ?: 0
                    val cityEn = ap.city.trim().ifBlank { ap.name.trim().ifBlank { ap.iata } }
                    val cityZh = resolveSafeCityZh(ap, nameZh, cityEn)
                    OnboardingAirportOption(
                        iata = ap.iata,
                        cityZh = cityZh,
                        cityEn = cityEn,
                        hubScore = ap.hubScore,
                        outboundRouteCount = outboundCount
                    )
                }.sortedWith(
                    compareByDescending<OnboardingAirportOption> { it.outboundRouteCount > 0 }
                        .thenByDescending { it.hubScore }
                        .thenByDescending { it.outboundRouteCount }
                        .thenBy { it.iata }
                )

                val popularity = sortedAirports.sumOf { ap ->
                    ap.hubScore.toLong().coerceAtLeast(0L) + ap.outboundRouteCount.toLong() * 2L
                }
                val featuredRank = FEATURED_COUNTRY_ORDER.indexOf(countryId)

                OnboardingCountryEntry(
                    id = countryId,
                    iso = primaryIso,
                    nameEn = countryId,
                    nameZh = nameZh,
                    regionGroup = regionGroup,
                    featuredRank = featuredRank,
                    isTop100 = false,
                    popularityScore = popularity,
                    airports = sortedAirports
                )
            }

            // Rank by route/hub popularity; guarantee all 8 featured countries are included in Top 100
            val ranked = rawEntries.sortedWith(
                compareByDescending<OnboardingCountryEntry> { it.popularityScore }
                    .thenByDescending { it.totalAirports }
                    .thenBy { it.nameEn }
            )

            val top100Ids = LinkedHashSet<String>(TOP_COUNTRY_LIMIT)
            ranked.filter { it.featuredRank >= 0 }.forEach { top100Ids.add(it.id) }
            for (entry in ranked) {
                if (top100Ids.size >= TOP_COUNTRY_LIMIT) break
                top100Ids.add(entry.id)
            }

            val finalized = ranked.map { entry ->
                entry.copy(isTop100 = entry.id in top100Ids)
            }
            return OnboardingGeoCatalog(finalized)
        }

        fun resolveCountryNameZh(countryEn: String, iso: String): String {
            OFFICIAL_ZH_COUNTRY_NAMES[countryEn]?.let { return it }
            val normIso = iso.trim().uppercase(Locale.ROOT)
            val cacheKey = "$countryEn|$normIso"
            COUNTRY_ZH_CACHE[cacheKey]?.let { return it }
            val resolved = if (normIso.length == 2 && normIso.all { it in 'A'..'Z' }) {
                val localized = runCatching {
                    Locale.Builder().setRegion(normIso).build().getDisplayCountry(ZH_TW_LOCALE).trim()
                }.getOrDefault("")
                if (localized.isNotBlank() && !localized.equals(normIso, ignoreCase = true)) {
                    val cleaned = localized
                        .replace("中國香港特別行政區", "香港")
                        .replace("中國澳門特別行政區", "澳門")
                        .replace("特別行政區", "")
                        .replace("中國大陸", "中國")
                        .replace("臺灣", "台灣")
                        .trim()
                    cleaned.ifBlank { countryEn }
                } else countryEn
            } else countryEn
            COUNTRY_ZH_CACHE.putIfAbsent(cacheKey, resolved)
            return resolved
        }

        /**
         * Resolves a clean Traditional Chinese city name without ever duplicating the country name
         * (e.g., prevents "美國 · 美國", "冰島 · 冰島", "阿聯酋 · 阿拉伯聯合大公國").
         */
        fun resolveSafeCityZh(
            airport: Airport,
            countryZh: String,
            fallbackCityEn: String = airport.city.trim().ifBlank { airport.name.trim().ifBlank { airport.iata } }
        ): String {
            val tokens = airport.zh.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return fallbackCityEn

            val isCityState = airport.iso.uppercase(Locale.ROOT) in CITY_STATE_ISOS ||
                airport.city.trim().equals(airport.country.trim(), ignoreCase = true)

            if (tokens.size == 1) {
                return if (isCityState) countryZh else fallbackCityEn
            }

            val first = tokens.first()
            if (isCityState && (first == countryZh || first == "香港" || first == "新加坡" || first == "澳門")) {
                return countryZh
            }
            if (first == countryZh || first in EXTRA_COUNTRY_ZH_ALIASES) {
                return fallbackCityEn
            }
            return first
        }

        fun formatPassportSubtitle(
            airport: OnboardingAirportOption,
            country: OnboardingCountryEntry,
            lang: AppLang
        ): String {
            val city = airport.displayCity(lang).trim()
            val ctry = country.displayName(lang).trim()
            return if (city.equals(ctry, ignoreCase = true)) {
                city
            } else {
                "$city · $ctry"
            }
        }

        /**
         * Formats a Google display name (e.g. "Enting Lin") into boarding-pass format ("LIN/ENTING").
         */
        fun formatBoardingPassName(rawName: String?): String {
            val trimmed = rawName?.trim().orEmpty()
            if (trimmed.isBlank()) return "PILOT/31F"
            if ('/' in trimmed) {
                return trimmed.uppercase(Locale.ROOT).take(28)
            }
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            val formatted = if (parts.size >= 2 && parts.all { p -> p.all { it.code < 128 } }) {
                val surname = parts.last().uppercase(Locale.ROOT)
                val given = parts.dropLast(1).joinToString("").uppercase(Locale.ROOT)
                "$surname/$given"
            } else {
                trimmed.uppercase(Locale.ROOT)
            }
            return formatted.take(28).ifBlank { "PILOT/31F" }
        }
    }
}
