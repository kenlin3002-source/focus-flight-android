package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class AppearanceMode(val id: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromId(raw: String?): AppearanceMode = when (raw?.lowercase()) {
            "dark" -> DARK
            "light" -> LIGHT
            else -> SYSTEM
        }
    }
}

/**
 * 4 Seat 31F Liquid Glass palettes — each handcrafted for both Dark & Light modes:
 * 1. NOIR (Default, Logo) — Pure OLED obsidian + warm ink + single sunset-peach focal dot
 * 2. HORIZON              — Clear sky cyan × sunset peach
 * 3. TITANIUM             — Aerospace graphite / brushed silver aluminum
 * 4. BLUE_HOUR            — Midnight indigo-noir × low-saturation lavender mist
 *
 * Legacy IDs ("obsidian", "prism", "sage", "aurora", "twilight", "amber", "sandstone")
 * migrate cleanly so existing DataStore and Firestore accounts never break.
 */
enum class LiquidThemeId(val id: String) {
    NOIR("noir"),
    HORIZON("horizon"),
    TITANIUM("titanium"),
    BLUE_HOUR("blue_hour");

    companion object {
        fun fromId(raw: String?): LiquidThemeId = when (raw?.lowercase()) {
            "noir", "obsidian" -> NOIR
            "horizon", "prism" -> HORIZON
            "titanium", "sage", "aurora" -> TITANIUM
            "blue_hour", "twilight", "amber", "sandstone" -> BLUE_HOUR
            else -> NOIR
        }
    }
}

@Immutable
data class LiquidGlassPalette(
    val id: LiquidThemeId,
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val ambientGlowA: Color,
    val ambientGlowB: Color,
    val ambientGlowC: Color,
    val glassSurface: Color,
    val glassElevated: Color,
    val tonalFill: Color,
    val glassInput: Color,
    val glassRimStart: Color,
    val glassRimMid: Color,
    val glassRimEnd: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val dockGlass: Color,
    val dockIndicator: Color,
    val glassBar: Color,
    val sheetBg: Color,
    val divider: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentSecondary: Color,
    val accentOnFill: Color,
    val sliderLow: Color,
    val sliderMid: Color,
    val sliderHigh: Color,
    val sliderInk: Color,
    val heroCardStart: Color,
    val heroCardMid: Color,
    val heroCardEnd: Color,
    val heroCardInk: Color,
    val heroCardBorder: Color,
    val heroCardBadgeBg: Color,
    val heroCardBadgeInk: Color,
    val fabStart: Color,
    val fabMid: Color,
    val fabEnd: Color,
    val fabInk: Color,
    val mapOceanTop: Color,
    val mapOceanBottom: Color,
    val mapLandFill: Color,
    val mapLandStroke: Color,
    val mapGrid: Color,
    val semanticGreen: Color,
    val semanticAmber: Color,
    val semanticRed: Color,
    val swatchColors: List<Color>
)

object LiquidPalettes {

    // -------------------------------------------------------------------------
    // 1. NOIR — 31F Noir (New Default · Option C Logo Palette)
    // -------------------------------------------------------------------------
    val NoirDark = LiquidGlassPalette(
        id = LiquidThemeId.NOIR,
        isDark = true,
        bgTop = Color(0xFF090B0F),
        bgMid = Color(0xFF0D0F14),
        bgBottom = Color(0xFF11141B),
        ambientGlowA = Color(0x1AF2AD84),
        ambientGlowB = Color(0x0EFFFFFF),
        ambientGlowC = Color(0x0AF2AD84),
        glassSurface = Color(0x0EFAF7F4),
        glassElevated = Color(0x16FAF7F4),
        tonalFill = Color(0x0CFAF7F4),
        glassInput = Color(0xB8050609),
        glassRimStart = Color(0x28FAF7F4),
        glassRimMid = Color(0x08FFFFFF),
        glassRimEnd = Color(0x18F2AD84),
        glassBorder = Color(0x18FAF7F4),
        glassHighlight = Color(0x24FAF7F4),
        dockGlass = Color(0xE012141B),
        dockIndicator = Color(0x1CFAF7F4),
        glassBar = Color(0xDC0D0F14),
        sheetBg = Color(0xFF12141B),
        divider = Color(0x16FAF7F4),
        textPrimary = Color(0xFFFAF7F4),
        textSecondary = Color(0xFF9CA1AE),
        textMuted = Color(0xFF6B7080),
        accent = Color(0xFFF2AD84),
        accentSoft = Color(0x24F2AD84),
        accentSecondary = Color(0xFFC8CDD8),
        accentOnFill = Color(0xFF141210),
        sliderLow = Color(0xFF5A6070),
        sliderMid = Color(0xFFB8AEA6),
        sliderHigh = Color(0xFFF2AD84),
        sliderInk = Color(0xFF141210),
        heroCardStart = Color(0xFF21242D),
        heroCardMid = Color(0xFF1B1D25),
        heroCardEnd = Color(0xFF2B211D),
        heroCardInk = Color(0xFFFAF7F4),
        heroCardBorder = Color(0x47F2AD84),
        heroCardBadgeBg = Color(0x6B000000),
        heroCardBadgeInk = Color(0xFFFAF7F4),
        fabStart = Color(0xFFE7DFD7),
        fabMid = Color(0xFFF4C7A9),
        fabEnd = Color(0xFFEEAE89),
        fabInk = Color(0xFF1A1512),
        mapOceanTop = Color(0xFF10131A),
        mapOceanBottom = Color(0xFF080A0E),
        mapLandFill = Color(0xFF20242E),
        mapLandStroke = Color(0xFF596070),
        mapGrid = Color(0x12FAF7F4),
        semanticGreen = Color(0xFF83D9A6),
        semanticAmber = Color(0xFFF4C07A),
        semanticRed = Color(0xFFEE8980),
        swatchColors = listOf(Color(0xFF0D0F14), Color(0xFFFAF7F4), Color(0xFFF2AD84))
    )

    val NoirLight = LiquidGlassPalette(
        id = LiquidThemeId.NOIR,
        isDark = false,
        bgTop = Color(0xFFF8F5F1),
        bgMid = Color(0xFFF3EFE9),
        bgBottom = Color(0xFFEEE9E2),
        ambientGlowA = Color(0x38F2AD84),
        ambientGlowB = Color(0x18D8CFC6),
        ambientGlowC = Color(0x20F2C4A6),
        glassSurface = Color(0xDCFFFFFF),
        glassElevated = Color(0xEBFFFFFF),
        tonalFill = Color(0x0B181410),
        glassInput = Color(0x99FFFFFF),
        glassRimStart = Color(0xF5FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x88E8DDD2),
        glassBorder = Color(0x12181410),
        glassHighlight = Color(0xF0FFFFFF),
        dockGlass = Color(0xE6FFFFFF),
        dockIndicator = Color(0x131A1816),
        glassBar = Color(0xE6F8F5F1),
        sheetBg = Color(0xFFFAF8F5),
        divider = Color(0x12181410),
        textPrimary = Color(0xFF1A1816),
        textSecondary = Color(0xFF6E6862),
        textMuted = Color(0xFF9A938B),
        accent = Color(0xFFC96D3B),
        accentSoft = Color(0x1EC96D3B),
        accentSecondary = Color(0xFF57524C),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFE2DBD3),
        sliderMid = Color(0xFFF2CDB4),
        sliderHigh = Color(0xFFECA882),
        sliderInk = Color(0xFF1E1713),
        heroCardStart = Color(0xFFF3ECE5),
        heroCardMid = Color(0xFFF8DBC5),
        heroCardEnd = Color(0xFFF2C0A0),
        heroCardInk = Color(0xFF1E1814),
        heroCardBorder = Color(0x24C96D3B),
        heroCardBadgeBg = Color(0xD61A1612),
        heroCardBadgeInk = Color(0xFFFAF7F4),
        fabStart = Color(0xFFEDE4DC),
        fabMid = Color(0xFFF7CEB2),
        fabEnd = Color(0xFFF0B490),
        fabInk = Color(0xFF1C1612),
        mapOceanTop = Color(0xFF14171F),
        mapOceanBottom = Color(0xFF0B0D12),
        mapLandFill = Color(0xFF252A34),
        mapLandStroke = Color(0xFF6A707E),
        mapGrid = Color(0x14FAF7F4),
        semanticGreen = Color(0xFF268B5A),
        semanticAmber = Color(0xFFC57B1C),
        semanticRed = Color(0xFFC94942),
        swatchColors = listOf(Color(0xFF0D0F14), Color(0xFFFAF7F4), Color(0xFFF2AD84))
    )

    // -------------------------------------------------------------------------
    // 2. HORIZON — Clear Sky Cyan × Sunset Peach (Refined Classic)
    // -------------------------------------------------------------------------
    val HorizonDark = LiquidGlassPalette(
        id = LiquidThemeId.HORIZON,
        isDark = true,
        bgTop = Color(0xFF0B1018),
        bgMid = Color(0xFF101723),
        bgBottom = Color(0xFF141821),
        ambientGlowA = Color(0x265EC0D6),
        ambientGlowB = Color(0x1FF2AD84),
        ambientGlowC = Color(0x1477C9DC),
        glassSurface = Color(0x10F0F8FF),
        glassElevated = Color(0x1AF0F8FF),
        tonalFill = Color(0x0DE6F5FF),
        glassInput = Color(0xB8070B12),
        glassRimStart = Color(0x30DCF0FF),
        glassRimMid = Color(0x0AFFFFFF),
        glassRimEnd = Color(0x1CF2AD84),
        glassBorder = Color(0x1ADCF0FF),
        glassHighlight = Color(0x28F0F8FF),
        dockGlass = Color(0xE0111823),
        dockIndicator = Color(0x296CC6DC),
        glassBar = Color(0xDC101723),
        sheetBg = Color(0xFF131B27),
        divider = Color(0x18DCF0FF),
        textPrimary = Color(0xFFF7FAFC),
        textSecondary = Color(0xFF9DB0C4),
        textMuted = Color(0xFF6D8096),
        accent = Color(0xFF6CC6DC),
        accentSoft = Color(0x266CC6DC),
        accentSecondary = Color(0xFFF2AD84),
        accentOnFill = Color(0xFF11161C),
        sliderLow = Color(0xFF64C2D8),
        sliderMid = Color(0xFFC2D4D6),
        sliderHigh = Color(0xFFF2AD84),
        sliderInk = Color(0xFF11161C),
        heroCardStart = Color(0xFFC7E4EC),
        heroCardMid = Color(0xFFF4CAA9),
        heroCardEnd = Color(0xFFEEAE8C),
        heroCardInk = Color(0xFF161A20),
        heroCardBorder = Color.Transparent,
        heroCardBadgeBg = Color(0xD112161C),
        heroCardBadgeInk = Color(0xFFFAF7F4),
        fabStart = Color(0xFFC7E4EC),
        fabMid = Color(0xFFF4CAA9),
        fabEnd = Color(0xFFEEAE8C),
        fabInk = Color(0xFF161A20),
        mapOceanTop = Color(0xFF101925),
        mapOceanBottom = Color(0xFF090E16),
        mapLandFill = Color(0xFF212E3D),
        mapLandStroke = Color(0xFF5D7E96),
        mapGrid = Color(0x12F0F8FF),
        semanticGreen = Color(0xFF83D9A6),
        semanticAmber = Color(0xFFF4C07A),
        semanticRed = Color(0xFFEE8980),
        swatchColors = listOf(Color(0xFF0B1018), Color(0xFF6CC6DC), Color(0xFFF2AD84))
    )

    val HorizonLight = LiquidGlassPalette(
        id = LiquidThemeId.HORIZON,
        isDark = false,
        bgTop = Color(0xFFF5F7FA),
        bgMid = Color(0xFFEFF3F7),
        bgBottom = Color(0xFFEAF0F4),
        ambientGlowA = Color(0x387CCEE2),
        ambientGlowB = Color(0x2EF5BA94),
        ambientGlowC = Color(0x228CD5E6),
        glassSurface = Color(0xDCFFFFFF),
        glassElevated = Color(0xEBFFFFFF),
        tonalFill = Color(0x0B121C2A),
        glassInput = Color(0x99FFFFFF),
        glassRimStart = Color(0xF5FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x88D6E4EE),
        glassBorder = Color(0x11121C2A),
        glassHighlight = Color(0xF0FFFFFF),
        dockGlass = Color(0xE6FFFFFF),
        dockIndicator = Color(0x1C2386A3),
        glassBar = Color(0xE6F5F7FA),
        sheetBg = Color(0xFFF8FAFC),
        divider = Color(0x12121C2A),
        textPrimary = Color(0xFF161C24),
        textSecondary = Color(0xFF5E6C7D),
        textMuted = Color(0xFF8C99A8),
        accent = Color(0xFF2386A3),
        accentSoft = Color(0x1E2386A3),
        accentSecondary = Color(0xFFD67442),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFA9DCEB),
        sliderMid = Color(0xFFEEDAC9),
        sliderHigh = Color(0xFFF0B490),
        sliderInk = Color(0xFF171C22),
        heroCardStart = Color(0xFFD4ECF3),
        heroCardMid = Color(0xFFF8D6B9),
        heroCardEnd = Color(0xFFF2BEA0),
        heroCardInk = Color(0xFF171B20),
        heroCardBorder = Color.Transparent,
        heroCardBadgeBg = Color(0xD6161C24),
        heroCardBadgeInk = Color(0xFFFAF7F4),
        fabStart = Color(0xFFCFE9F1),
        fabMid = Color(0xFFF7D3B5),
        fabEnd = Color(0xFFF2B999),
        fabInk = Color(0xFF171B20),
        mapOceanTop = Color(0xFF141D29),
        mapOceanBottom = Color(0xFF0C121B),
        mapLandFill = Color(0xFF263445),
        mapLandStroke = Color(0xFF6B8DA4),
        mapGrid = Color(0x14FFFFFF),
        semanticGreen = Color(0xFF268B5A),
        semanticAmber = Color(0xFFC57B1C),
        semanticRed = Color(0xFFC94942),
        swatchColors = listOf(Color(0xFF0B1018), Color(0xFF6CC6DC), Color(0xFFF2AD84))
    )

    // -------------------------------------------------------------------------
    // 3. TITANIUM — Aerospace Graphite & Brushed Silver Aluminum
    // -------------------------------------------------------------------------
    val TitaniumDark = LiquidGlassPalette(
        id = LiquidThemeId.TITANIUM,
        isDark = true,
        bgTop = Color(0xFF090A0C),
        bgMid = Color(0xFF0F1115),
        bgBottom = Color(0xFF13161B),
        ambientGlowA = Color(0x1ABACAE0),
        ambientGlowB = Color(0x128FA5C2),
        ambientGlowC = Color(0x0CE6ECF5),
        glassSurface = Color(0x0EF0F4FA),
        glassElevated = Color(0x17F0F4FA),
        tonalFill = Color(0x0CF0F4FA),
        glassInput = Color(0xBF050608),
        glassRimStart = Color(0x28F0F4FA),
        glassRimMid = Color(0x08FFFFFF),
        glassRimEnd = Color(0x188FA5C2),
        glassBorder = Color(0x18F0F4FA),
        glassHighlight = Color(0x24F0F4FA),
        dockGlass = Color(0xE6111318),
        dockIndicator = Color(0x21DCE3EE),
        glassBar = Color(0xDC0F1115),
        sheetBg = Color(0xFF14171D),
        divider = Color(0x16F0F4FA),
        textPrimary = Color(0xFFF4F6F9),
        textSecondary = Color(0xFF929AA8),
        textMuted = Color(0xFF636B78),
        accent = Color(0xFFDCE3EE),
        accentSoft = Color(0x22DCE3EE),
        accentSecondary = Color(0xFF8FA5C2),
        accentOnFill = Color(0xFF0D1014),
        sliderLow = Color(0xFF5A6678),
        sliderMid = Color(0xFF9EB0C7),
        sliderHigh = Color(0xFFE6ECF5),
        sliderInk = Color(0xFF0D1014),
        heroCardStart = Color(0xFF232730),
        heroCardMid = Color(0xFF1D2129),
        heroCardEnd = Color(0xFF191C23),
        heroCardInk = Color(0xFFF4F6F9),
        heroCardBorder = Color(0x2EDCE3EE),
        heroCardBadgeBg = Color(0x6B000000),
        heroCardBadgeInk = Color(0xFFF4F6F9),
        fabStart = Color(0xFFCBD5E4),
        fabMid = Color(0xFFDCE4F0),
        fabEnd = Color(0xFFE8EDF5),
        fabInk = Color(0xFF11151C),
        mapOceanTop = Color(0xFF101318),
        mapOceanBottom = Color(0xFF080A0D),
        mapLandFill = Color(0xFF222731),
        mapLandStroke = Color(0xFF627084),
        mapGrid = Color(0x12F0F4FA),
        semanticGreen = Color(0xFF83D9A6),
        semanticAmber = Color(0xFFF0BE7A),
        semanticRed = Color(0xFFEC8D80),
        swatchColors = listOf(Color(0xFF090A0C), Color(0xFF8FA5C2), Color(0xFFE6ECF5))
    )

    val TitaniumLight = LiquidGlassPalette(
        id = LiquidThemeId.TITANIUM,
        isDark = false,
        bgTop = Color(0xFFF5F6F8),
        bgMid = Color(0xFFEFF1F5),
        bgBottom = Color(0xFFE9ECF1),
        ambientGlowA = Color(0x2E9BACC6),
        ambientGlowB = Color(0x20B4C2D8),
        ambientGlowC = Color(0x1AD6DFEC),
        glassSurface = Color(0xE0FFFFFF),
        glassElevated = Color(0xEEFFFFFF),
        tonalFill = Color(0x0B141820),
        glassInput = Color(0x99FFFFFF),
        glassRimStart = Color(0xF6FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x88D4DCE8),
        glassBorder = Color(0x11141820),
        glassHighlight = Color(0xF0FFFFFF),
        dockGlass = Color(0xEBFFFFFF),
        dockIndicator = Color(0x13151921),
        glassBar = Color(0xE6F5F6F8),
        sheetBg = Color(0xFFF8F9FB),
        divider = Color(0x12141820),
        textPrimary = Color(0xFF151921),
        textSecondary = Color(0xFF646C7B),
        textMuted = Color(0xFF9199A8),
        accent = Color(0xFF465872),
        accentSoft = Color(0x1E465872),
        accentSecondary = Color(0xFF7A8DA8),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFDCE2EB),
        sliderMid = Color(0xFFC2CEE0),
        sliderHigh = Color(0xFF9FB1C9),
        sliderInk = Color(0xFF151A24),
        heroCardStart = Color(0xFFE8EDF4),
        heroCardMid = Color(0xFFE1E7F1),
        heroCardEnd = Color(0xFFD9E2EE),
        heroCardInk = Color(0xFF151921),
        heroCardBorder = Color(0x1F465872),
        heroCardBadgeBg = Color(0xD6151921),
        heroCardBadgeInk = Color(0xFFF5F6F8),
        fabStart = Color(0xFFE4EAF2),
        fabMid = Color(0xFFD7E0EC),
        fabEnd = Color(0xFFCBD6E6),
        fabInk = Color(0xFF151921),
        mapOceanTop = Color(0xFF151920),
        mapOceanBottom = Color(0xFF0C0F14),
        mapLandFill = Color(0xFF282E3A),
        mapLandStroke = Color(0xFF6E7D93),
        mapGrid = Color(0x14FFFFFF),
        semanticGreen = Color(0xFF268B5A),
        semanticAmber = Color(0xFFB9761D),
        semanticRed = Color(0xFFC4493F),
        swatchColors = listOf(Color(0xFF090A0C), Color(0xFF8FA5C2), Color(0xFFE6ECF5))
    )

    // -------------------------------------------------------------------------
    // 4. BLUE_HOUR — Midnight Indigo-Noir & Low-Saturation Lavender Mist
    // -------------------------------------------------------------------------
    val BlueHourDark = LiquidGlassPalette(
        id = LiquidThemeId.BLUE_HOUR,
        isDark = true,
        bgTop = Color(0xFF090A12),
        bgMid = Color(0xFF0F101C),
        bgBottom = Color(0xFF151423),
        ambientGlowA = Color(0x24A99EF0),
        ambientGlowB = Color(0x1AEBB2A8),
        ambientGlowC = Color(0x148C82D8),
        glassSurface = Color(0x0EF0EEFF),
        glassElevated = Color(0x17F0EEFF),
        tonalFill = Color(0x0CEBE6FF),
        glassInput = Color(0xBF06060C),
        glassRimStart = Color(0x2CE0DAFF),
        glassRimMid = Color(0x08FFFFFF),
        glassRimEnd = Color(0x1CE8B7AE),
        glassBorder = Color(0x1AE0DAFF),
        glassHighlight = Color(0x26F0EEFF),
        dockGlass = Color(0xE611111D),
        dockIndicator = Color(0x29B8ADF2),
        glassBar = Color(0xDC0F101C),
        sheetBg = Color(0xFF141422),
        divider = Color(0x18E0DAFF),
        textPrimary = Color(0xFFF8F7FC),
        textSecondary = Color(0xFF9E9BB5),
        textMuted = Color(0xFF6E6B84),
        accent = Color(0xFFB8ADF2),
        accentSoft = Color(0x26B8ADF2),
        accentSecondary = Color(0xFFE8B7AE),
        accentOnFill = Color(0xFF12101F),
        sliderLow = Color(0xFF7D74C7),
        sliderMid = Color(0xFFB8ADF2),
        sliderHigh = Color(0xFFE8B7AE),
        sliderInk = Color(0xFF12101F),
        heroCardStart = Color(0xFF211F33),
        heroCardMid = Color(0xFF191727),
        heroCardEnd = Color(0xFF2B2026),
        heroCardInk = Color(0xFFF8F7FC),
        heroCardBorder = Color(0x42B8ADF2),
        heroCardBadgeBg = Color(0x6B000000),
        heroCardBadgeInk = Color(0xFFF8F7FC),
        fabStart = Color(0xFFCFC7F5),
        fabMid = Color(0xFFE9C7C9),
        fabEnd = Color(0xFFEBB6AE),
        fabInk = Color(0xFF181426),
        mapOceanTop = Color(0xFF111120),
        mapOceanBottom = Color(0xFF080810),
        mapLandFill = Color(0xFF232238),
        mapLandStroke = Color(0xFF6B6694),
        mapGrid = Color(0x12F0EEFF),
        semanticGreen = Color(0xFF83D9A6),
        semanticAmber = Color(0xFFF4C07A),
        semanticRed = Color(0xFFEE8980),
        swatchColors = listOf(Color(0xFF090A12), Color(0xFFB8ADF2), Color(0xFFE8B7AE))
    )

    val BlueHourLight = LiquidGlassPalette(
        id = LiquidThemeId.BLUE_HOUR,
        isDark = false,
        bgTop = Color(0xFFF6F5FA),
        bgMid = Color(0xFFF1EFF7),
        bgBottom = Color(0xFFECEAF3),
        ambientGlowA = Color(0x38B6ABF0),
        ambientGlowB = Color(0x2EF0C0B8),
        ambientGlowC = Color(0x22C8C0F4),
        glassSurface = Color(0xE0FFFFFF),
        glassElevated = Color(0xEEFFFFFF),
        tonalFill = Color(0x0B1E183A),
        glassInput = Color(0x99FFFFFF),
        glassRimStart = Color(0xF6FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x88DDD6EE),
        glassBorder = Color(0x111E183A),
        glassHighlight = Color(0xF0FFFFFF),
        dockGlass = Color(0xEBFFFFFF),
        dockIndicator = Color(0x1A695CB5),
        glassBar = Color(0xE6F6F5FA),
        sheetBg = Color(0xFFF9F8FC),
        divider = Color(0x121E183A),
        textPrimary = Color(0xFF1B1829),
        textSecondary = Color(0xFF686380),
        textMuted = Color(0xFF9590AB),
        accent = Color(0xFF695CB5),
        accentSoft = Color(0x1E695CB5),
        accentSecondary = Color(0xFFC47A70),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFD5CFF4),
        sliderMid = Color(0xFFE7D2E2),
        sliderHigh = Color(0xFFF0C2BA),
        sliderInk = Color(0xFF1C182B),
        heroCardStart = Color(0xFFE5E1FA),
        heroCardMid = Color(0xFFF1DCE4),
        heroCardEnd = Color(0xFFF4D2CC),
        heroCardInk = Color(0xFF1B1829),
        heroCardBorder = Color.Transparent,
        heroCardBadgeBg = Color(0xD61B1829),
        heroCardBadgeInk = Color(0xFFF8F7FC),
        fabStart = Color(0xFFDDD8F8),
        fabMid = Color(0xFFF2D3D6),
        fabEnd = Color(0xFFF2C4BC),
        fabInk = Color(0xFF1B1829),
        mapOceanTop = Color(0xFF151526),
        mapOceanBottom = Color(0xFF0C0C16),
        mapLandFill = Color(0xFF292840),
        mapLandStroke = Color(0xFF7671A0),
        mapGrid = Color(0x14FFFFFF),
        semanticGreen = Color(0xFF268B5A),
        semanticAmber = Color(0xFFC2791A),
        semanticRed = Color(0xFFC6483D),
        swatchColors = listOf(Color(0xFF090A12), Color(0xFFB8ADF2), Color(0xFFE8B7AE))
    )

    fun of(id: LiquidThemeId, isDark: Boolean): LiquidGlassPalette = when (id) {
        LiquidThemeId.NOIR -> if (isDark) NoirDark else NoirLight
        LiquidThemeId.HORIZON -> if (isDark) HorizonDark else HorizonLight
        LiquidThemeId.TITANIUM -> if (isDark) TitaniumDark else TitaniumLight
        LiquidThemeId.BLUE_HOUR -> if (isDark) BlueHourDark else BlueHourLight
    }

    fun all(isDark: Boolean): List<LiquidGlassPalette> = listOf(
        of(LiquidThemeId.NOIR, isDark),
        of(LiquidThemeId.HORIZON, isDark),
        of(LiquidThemeId.TITANIUM, isDark),
        of(LiquidThemeId.BLUE_HOUR, isDark)
    )
}

val LocalLiquidPalette = staticCompositionLocalOf { LiquidPalettes.NoirDark }

fun parseHexColor(hex: String?, fallback: Color = Color(0xFFF2AD84)): Color {
    if (hex.isNullOrBlank()) return fallback
    val cleaned = hex.trim().removePrefix("#")
    return try {
        when (cleaned.length) {
            6 -> Color(("FF$cleaned").toLong(16))
            8 -> Color(cleaned.toLong(16))
            else -> fallback
        }
    } catch (_: Exception) {
        fallback
    }
}
