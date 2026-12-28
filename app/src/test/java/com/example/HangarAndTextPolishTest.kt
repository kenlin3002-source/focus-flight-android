package com.example

import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.screens.formatFleetChipSubtitle
import org.junit.Assert.assertEquals
import org.junit.Test

class HangarAndTextPolishTest {

    @Test
    fun fleetChipSubtitleStripsLongCommercialSuffixes() {
        assertEquals("787-8", formatFleetChipSubtitle("Boeing 787-8 Dreamliner"))
        assertEquals("787-9", formatFleetChipSubtitle("Boeing 787-9 Dreamliner"))
        assertEquals("787-10", formatFleetChipSubtitle("Boeing 787-10 Dreamliner"))
        assertEquals("C-130J", formatFleetChipSubtitle("Lockheed C-130J Super Hercules"))
        assertEquals("C-5M", formatFleetChipSubtitle("Lockheed C-5M Super Galaxy"))
        assertEquals("C-17", formatFleetChipSubtitle("Boeing C-17 Globemaster III"))
        assertEquals("208B", formatFleetChipSubtitle("Cessna 208B Grand Caravan"))
        assertEquals("Global 7500", formatFleetChipSubtitle("Bombardier Global 7500"))
        assertEquals("A350-1000", formatFleetChipSubtitle("Airbus A350-1000"))
    }

    @Test
    fun conciseBilingualMicrocopyMatchesIssue53Spec() {
        assertEquals("FBO 直飛", Strings.t(AppLang.ZH_HANT, "dispatch.private.onDemand"))
        assertEquals("FBO Direct", Strings.t(AppLang.EN, "dispatch.private.onDemand"))
        assertEquals("+1200 km", Strings.t(AppLang.ZH_HANT, "dispatch.private.rangeMargin", mapOf("km" to 1200)))
        assertEquals("+1200 km", Strings.t(AppLang.EN, "dispatch.private.rangeMargin", mapOf("km" to 1200)))
        assertEquals("Taiwan Patrol", Strings.t(AppLang.EN, "dispatch.airForce.missionLoop"))
        assertEquals("CAP Orbit", Strings.t(AppLang.EN, "dispatch.airForce.missionCap"))
    }
}
