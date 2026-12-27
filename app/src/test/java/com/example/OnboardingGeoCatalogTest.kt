package com.example

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.AviationRepository
import com.example.data.OnboardingGeoCatalog
import com.example.data.ProfilePreferencesStore
import com.example.i18n.AppLang
import com.example.i18n.Strings
import androidx.compose.ui.graphics.Color
import com.example.ui.components.Seat31FPeach
import com.example.ui.components.Seat31FPeachLight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingGeoCatalogTest {

    @Test
    fun `real dataset catalog builds 260 countries, top 100 ranking, 8 featured pure names, and full search`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = AviationRepository(context).loadCoreDatabase()
        val catalog = OnboardingGeoCatalog.fromDatabase(db)

        // All 260 countries present, exactly 100 marked top100
        assertEquals(260, catalog.countries.size)
        assertEquals(OnboardingGeoCatalog.TOP_COUNTRY_LIMIT, catalog.top100Countries.size)

        // Featured 8 in exact order with official pure names (no ISO prefix, no emoji)
        val featured = catalog.featuredCountries
        assertEquals(8, featured.size)
        assertEquals(
            listOf("台灣", "日本", "韓國", "香港", "新加坡", "中國", "美國", "英國"),
            featured.map { it.nameZh }
        )
        assertEquals(
            listOf("Taiwan", "Japan", "South Korea", "Hong Kong", "Singapore", "China", "United States", "United Kingdom"),
            featured.map { it.nameEn }
        )

        // EN default list is Top 100 strictly sorted A-Z
        val enTop = catalog.countriesSortedEn("")
        assertEquals(100, enTop.size)
        assertEquals(enTop.map { it.nameEn.lowercase() }.sorted(), enTop.map { it.nameEn.lowercase() })

        // ZH default list is grouped by continent and covers all 100 top countries
        val zhSections = catalog.countriesGroupedZh("")
        assertTrue(zhSections.isNotEmpty())
        assertEquals(100, zhSections.sumOf { it.countries.size })
        assertEquals("東亞", zhSections.first().regionLabel)

        // Search reaches all 260 countries (including non-top100 & IATA codes)
        assertTrue(catalog.filterCountries("不丹").any { it.id == "Bhutan" })
        assertTrue(catalog.filterCountries("Bhutan").any { it.id == "Bhutan" })
        assertTrue(catalog.filterCountries("KEF").any { it.id == "Iceland" })
        assertTrue(catalog.filterCountries("冰島").any { it.id == "Iceland" })
        assertTrue(catalog.filterCountries("阿拉伯聯合大公國").any { it.id == "United Arab Emirates" })
    }

    @Test
    fun `real dataset city localization never produces duplicated country-country strings and prioritizes commercial hubs`() = runTest {
        val context: Context = ApplicationProvider.getApplicationContext()
        val db = AviationRepository(context).loadCoreDatabase()
        val catalog = OnboardingGeoCatalog.fromDatabase(db)

        // Audit every single airport across all 260 countries for duplicated "X · X"
        for (country in catalog.countries) {
            for (ap in country.airports) {
                val subZh = OnboardingGeoCatalog.formatPassportSubtitle(ap, country, AppLang.ZH_HANT)
                val subEn = OnboardingGeoCatalog.formatPassportSubtitle(ap, country, AppLang.EN)
                assertFalse("Duplicate ZH subtitle for ${ap.iata}: $subZh", subZh == "${country.nameZh} · ${country.nameZh}")
                assertFalse("Duplicate EN subtitle for ${ap.iata}: $subEn", subEn == "${country.nameEn} · ${country.nameEn}")
                assertTrue("Blank ZH city for ${ap.iata}", ap.cityZh.isNotBlank())
                assertTrue("Blank EN city for ${ap.iata}", ap.cityEn.isNotBlank())
            }
        }

        // Spot-check known country-only alias airports from Issue #15
        val us = catalog.byId["United States"]!!
        val clt = us.airports.first { it.iata == "CLT" }
        assertEquals("Charlotte · 美國", OnboardingGeoCatalog.formatPassportSubtitle(clt, us, AppLang.ZH_HANT))

        val iceland = catalog.byId["Iceland"]!!
        // Iceland must prioritize KEF (international commercial hub) as top home base
        assertEquals("KEF", iceland.airports.first().iata)
        val rkv = iceland.airports.first { it.iata == "RKV" }
        assertEquals("Reykjavik · 冰島", OnboardingGeoCatalog.formatPassportSubtitle(rkv, iceland, AppLang.ZH_HANT))

        val uae = catalog.byId["United Arab Emirates"]!!
        val shj = uae.airports.first { it.iata == "SHJ" }
        assertEquals("Sharjah · 阿拉伯聯合大公國", OnboardingGeoCatalog.formatPassportSubtitle(shj, uae, AppLang.ZH_HANT))
        val dxb = uae.airports.first { it.iata == "DXB" }
        assertEquals("杜拜 · 阿拉伯聯合大公國", OnboardingGeoCatalog.formatPassportSubtitle(dxb, uae, AppLang.ZH_HANT))

        // City-states collapse cleanly without "香港 · 香港"
        val hk = catalog.byId["Hong Kong"]!!
        val hkg = hk.airports.first { it.iata == "HKG" }
        assertEquals("香港", OnboardingGeoCatalog.formatPassportSubtitle(hkg, hk, AppLang.ZH_HANT))
        assertEquals("Hong Kong", OnboardingGeoCatalog.formatPassportSubtitle(hkg, hk, AppLang.EN))

        // Conditional "More ▾" airport rule (> 6 shows More, <= 6 hides More)
        assertTrue(us.hasMoreAirports)
        assertTrue(catalog.byId["Taiwan"]!!.hasMoreAirports)
        assertTrue(catalog.byId["United Kingdom"]!!.hasMoreAirports)
        assertFalse(hk.hasMoreAirports)
        assertFalse(catalog.byId["Singapore"]!!.hasMoreAirports)

        // Selecting a non-featured country surfaces it first in the 8 featured pills
        val withIceland = catalog.featuredWithSelection("Iceland")
        assertEquals(8, withIceland.size)
        assertEquals("Iceland", withIceland.first().id)
    }

    @Test
    fun `boarding pass name formatting, onboarding persistence, locked brand peach, and bilingual keys work`() = runTest {
        assertEquals("LIN/ENTING", OnboardingGeoCatalog.formatBoardingPassName("Enting Lin"))
        assertEquals("LIN/ENTING", OnboardingGeoCatalog.formatBoardingPassName("lin/enting"))
        assertEquals("PILOT/31F", OnboardingGeoCatalog.formatBoardingPassName("   "))
        assertEquals("PILOT/31F", OnboardingGeoCatalog.formatBoardingPassName(null))

        // Brand peach constants stay strictly locked
        assertEquals(Color(0xFFF2AD84), Seat31FPeach)
        assertEquals(Color(0xFFD46E3C), Seat31FPeachLight)

        // Bilingual keys cover both ZH_HANT and EN cleanly (slogan reserved as empty)
        assertEquals("", Strings.t(AppLang.ZH_HANT, "onboarding.slogan"))
        assertEquals("", Strings.t(AppLang.EN, "onboarding.slogan"))
        assertEquals("飛行護照", Strings.t(AppLang.ZH_HANT, "onboarding.step2.title"))
        assertEquals("Flight Passport", Strings.t(AppLang.EN, "onboarding.step2.title"))
        assertEquals("登機起飛", Strings.t(AppLang.ZH_HANT, "onboarding.step3.board", mapOf("seat" to "31F")))
        assertEquals("Board Seat 31F", Strings.t(AppLang.EN, "onboarding.step3.board", mapOf("seat" to "31F")))

        // DataStore onboarding completion flag defaults to null/false and persists true/false cleanly
        val context: Context = ApplicationProvider.getApplicationContext()
        val tempFile = File(context.cacheDir, "onboarding_test_${UUID.randomUUID()}.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val isolatedDs = PreferenceDataStoreFactory.create(scope = dsScope) { tempFile }
            val store = ProfilePreferencesStore(context, dataStoreOverride = isolatedDs)
            assertNull(store.getOnboardingCompletedOrNull())
            assertFalse(store.isOnboardingCompleted())
            store.setOnboardingCompleted(true)
            assertEquals(true, store.getOnboardingCompletedOrNull())
            assertTrue(store.isOnboardingCompleted())
            store.setOnboardingCompleted(false)
            assertEquals(false, store.getOnboardingCompletedOrNull())
            assertFalse(store.isOnboardingCompleted())
        } finally {
            dsScope.cancel()
            tempFile.delete()
        }
    }
}
