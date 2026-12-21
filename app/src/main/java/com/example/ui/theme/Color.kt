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
 * 4 cohesive warm Liquid Glass palettes — each handcrafted for both Dark & Light modes.
 * Legacy IDs ("aurora", "prism", "twilight", "sandstone") map cleanly so existing accounts migrate smoothly.
 */
enum class LiquidThemeId(val id: String) {
    HORIZON("horizon"),   // Logo Sunset Horizon (Default)
    OBSIDIAN("obsidian"), // Warm Stone & Champagne
    SAGE("sage"),         // Warm Moss & Linen
    AMBER("amber");       // Warm Espresso & Apricot

    companion object {
        fun fromId(raw: String?): LiquidThemeId = when (raw?.lowercase()) {
            "horizon", "prism", "twilight" -> HORIZON
            "obsidian" -> OBSIDIAN
            "sage", "aurora" -> SAGE
            "amber", "sandstone" -> AMBER
            else -> HORIZON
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
    val heroCardStart: Color,
    val heroCardMid: Color,
    val heroCardEnd: Color,
    val heroCardInk: Color,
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
    // 1. HORIZON — Warmed Logo Sunset (Peach #F2AD84 + Sky #5EC0D6)
    // -------------------------------------------------------------------------
    val HorizonDark = LiquidGlassPalette(
        id = LiquidThemeId.HORIZON,
        isDark = true,
        bgTop = Color(0xFF101319),
        bgMid = Color(0xFF151820),
        bgBottom = Color(0xFF19171B),
        ambientGlowA = Color(0x36F0A37A),
        ambientGlowB = Color(0x284BB6D4),
        ambientGlowC = Color(0x22DF8E74),
        glassSurface = Color(0x16FFF9F4),
        glassElevated = Color(0x21FFF9F4),
        tonalFill = Color(0x12FFF7F0),
        glassInput = Color(0x280B0D12),
        glassRimStart = Color(0x38FFF5EC),
        glassRimMid = Color(0x0AFFFFFF),
        glassRimEnd = Color(0x1EFFE8D9),
        glassBorder = Color(0x24FFF2E6),
        glassHighlight = Color(0x2EFFF8F2),
        dockGlass = Color(0xB8181B22),
        dockIndicator = Color(0x2EFFF7F0),
        glassBar = Color(0xD8151820),
        sheetBg = Color(0xFF171A21),
        divider = Color(0x18FFF5EC),
        textPrimary = Color(0xFFFAF7F4),
        textSecondary = Color(0xFFBDC0C8),
        textMuted = Color(0xFF848996),
        accent = Color(0xFFF2AD84),
        accentSoft = Color(0x28F2AD84),
        accentSecondary = Color(0xFF77C9DC),
        accentOnFill = Color(0xFF1B130F),
        sliderLow = Color(0xFF72C5DA),
        sliderMid = Color(0xFFE7BA98),
        sliderHigh = Color(0xFFF2A47C),
        heroCardStart = Color(0xFFC5E3EB),
        heroCardMid = Color(0xFFF5C9A8),
        heroCardEnd = Color(0xFFEEAE8C),
        heroCardInk = Color(0xFF1A1718),
        mapOceanTop = Color(0xFF121822),
        mapOceanBottom = Color(0xFF0A0D13),
        mapLandFill = Color(0xFF232B36),
        mapLandStroke = Color(0xFF5D7689),
        mapGrid = Color(0x12FFF7F0),
        semanticGreen = Color(0xFF83D9A6),
        semanticAmber = Color(0xFFF4C07A),
        semanticRed = Color(0xFFEE8980),
        swatchColors = listOf(Color(0xFF2966C8), Color(0xFF3FB7D2), Color(0xFFF2AD84))
    )

    val HorizonLight = LiquidGlassPalette(
        id = LiquidThemeId.HORIZON,
        isDark = false,
        bgTop = Color(0xFFF8F4F0),
        bgMid = Color(0xFFF4EFEA),
        bgBottom = Color(0xFFEFEAE5),
        ambientGlowA = Color(0x4AF8BA94),
        ambientGlowB = Color(0x368CD5E6),
        ambientGlowC = Color(0x30F2BFA2),
        glassSurface = Color(0xC2FFFFFF),
        glassElevated = Color(0xE0FFFFFF),
        tonalFill = Color(0x0D1E1915),
        glassInput = Color(0x88FFFFFF),
        glassRimStart = Color(0xF2FFFFFF),
        glassRimMid = Color(0x50FFFFFF),
        glassRimEnd = Color(0x99F0DFD0),
        glassBorder = Color(0x1A201812),
        glassHighlight = Color(0xE8FFFFFF),
        dockGlass = Color(0xCCFFFFFF),
        dockIndicator = Color(0x181C1815),
        glassBar = Color(0xE0FBF8F5),
        sheetBg = Color(0xFFFAF7F4),
        divider = Color(0x141C1815),
        textPrimary = Color(0xFF1A1B1F),
        textSecondary = Color(0xFF565A64),
        textMuted = Color(0xFF8A8E98),
        accent = Color(0xFFD67442),
        accentSoft = Color(0x1FD67442),
        accentSecondary = Color(0xFF2386A3),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFF339AB8),
        sliderMid = Color(0xFFCF8756),
        sliderHigh = Color(0xFFD96D43),
        heroCardStart = Color(0xFFD2EAF1),
        heroCardMid = Color(0xFFF9D5B8),
        heroCardEnd = Color(0xFFF4BEA0),
        heroCardInk = Color(0xFF1E1A18),
        mapOceanTop = Color(0xFF141B26),
        mapOceanBottom = Color(0xFF0C1018),
        mapLandFill = Color(0xFF273240),
        mapLandStroke = Color(0xFF6B889E),
        mapGrid = Color(0x14FFFFFF),
        semanticGreen = Color(0xFF268B5A),
        semanticAmber = Color(0xFFC57B1C),
        semanticRed = Color(0xFFC94942),
        swatchColors = listOf(Color(0xFF2966C8), Color(0xFF3FB7D2), Color(0xFFF2AD84))
    )

    // -------------------------------------------------------------------------
    // 2. OBSIDIAN — Warm Stone Charcoal & Champagne Gold
    // -------------------------------------------------------------------------
    val ObsidianDark = LiquidGlassPalette(
        id = LiquidThemeId.OBSIDIAN,
        isDark = true,
        bgTop = Color(0xFF11100E),
        bgMid = Color(0xFF171512),
        bgBottom = Color(0xFF1D1A16),
        ambientGlowA = Color(0x32DFBE92),
        ambientGlowB = Color(0x20E8CFAF),
        ambientGlowC = Color(0x1AC8A27B),
        glassSurface = Color(0x15FFF9F0),
        glassElevated = Color(0x20FFF9F0),
        tonalFill = Color(0x12FFF6EA),
        glassInput = Color(0x2C0A0907),
        glassRimStart = Color(0x34FFF3E2),
        glassRimMid = Color(0x0AFFFFFF),
        glassRimEnd = Color(0x1CFFECD4),
        glassBorder = Color(0x22FFF0DC),
        glassHighlight = Color(0x2AFFF5E6),
        dockGlass = Color(0xBA181613),
        dockIndicator = Color(0x2EFFF5E6),
        glassBar = Color(0xDA151310),
        sheetBg = Color(0xFF191714),
        divider = Color(0x18FFF3E2),
        textPrimary = Color(0xFFFAF6F0),
        textSecondary = Color(0xFFC0B6AA),
        textMuted = Color(0xFF8A8075),
        accent = Color(0xFFE9CFAF),
        accentSoft = Color(0x26E9CFAF),
        accentSecondary = Color(0xFFE7B688),
        accentOnFill = Color(0xFF19140E),
        sliderLow = Color(0xFFD8BE9E),
        sliderMid = Color(0xFFEAB98A),
        sliderHigh = Color(0xFFE59D79),
        heroCardStart = Color(0xFFEDE1D2),
        heroCardMid = Color(0xFFF2CBA8),
        heroCardEnd = Color(0xFFE4B99C),
        heroCardInk = Color(0xFF1C1611),
        mapOceanTop = Color(0xFF181613),
        mapOceanBottom = Color(0xFF0E0D0B),
        mapLandFill = Color(0xFF2B2722),
        mapLandStroke = Color(0xFF7B7062),
        mapGrid = Color(0x12FFF5E6),
        semanticGreen = Color(0xFF8BD4A2),
        semanticAmber = Color(0xFFF0BE7A),
        semanticRed = Color(0xFFEC8D80),
        swatchColors = listOf(Color(0xFF1C1915), Color(0xFF473F35), Color(0xFFE9CFAF))
    )

    val ObsidianLight = LiquidGlassPalette(
        id = LiquidThemeId.OBSIDIAN,
        isDark = false,
        bgTop = Color(0xFFF6F3EE),
        bgMid = Color(0xFFF1EDE6),
        bgBottom = Color(0xFFEBE6DD),
        ambientGlowA = Color(0x40E8CDA8),
        ambientGlowB = Color(0x2EE2C3A0),
        ambientGlowC = Color(0x28D8B998),
        glassSurface = Color(0xC6FFFFFF),
        glassElevated = Color(0xE2FFFFFF),
        tonalFill = Color(0x0D1D1812),
        glassInput = Color(0x8CFFFFFF),
        glassRimStart = Color(0xF5FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x90E5D7C4),
        glassBorder = Color(0x1A1E1812),
        glassHighlight = Color(0xEAFFFFFF),
        dockGlass = Color(0xD0FFFFFF),
        dockIndicator = Color(0x161D1812),
        glassBar = Color(0xE2FAF7F2),
        sheetBg = Color(0xFFFAF8F4),
        divider = Color(0x141D1812),
        textPrimary = Color(0xFF1C1916),
        textSecondary = Color(0xFF5D564E),
        textMuted = Color(0xFF8F877D),
        accent = Color(0xFF9C6F3F),
        accentSoft = Color(0x1F9C6F3F),
        accentSecondary = Color(0xFF745D47),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFB38E64),
        sliderMid = Color(0xFF9E7042),
        sliderHigh = Color(0xFFB86B46),
        heroCardStart = Color(0xFFF0E5D8),
        heroCardMid = Color(0xFFF3D2B2),
        heroCardEnd = Color(0xFFE9C0A6),
        heroCardInk = Color(0xFF1F1914),
        mapOceanTop = Color(0xFF1B1915),
        mapOceanBottom = Color(0xFF100F0C),
        mapLandFill = Color(0xFF2F2B25),
        mapLandStroke = Color(0xFF837869),
        mapGrid = Color(0x14FFF5E6),
        semanticGreen = Color(0xFF2E8458),
        semanticAmber = Color(0xFFB9761D),
        semanticRed = Color(0xFFC4493F),
        swatchColors = listOf(Color(0xFF1C1915), Color(0xFF473F35), Color(0xFFE9CFAF))
    )

    // -------------------------------------------------------------------------
    // 3. SAGE — Warm Moss Eucalyptus & Sunlit Linen
    // -------------------------------------------------------------------------
    val SageDark = LiquidGlassPalette(
        id = LiquidThemeId.SAGE,
        isDark = true,
        bgTop = Color(0xFF0F1713),
        bgMid = Color(0xFF14201A),
        bgBottom = Color(0xFF1A2820),
        ambientGlowA = Color(0x366FC28E),
        ambientGlowB = Color(0x28E2BE7E),
        ambientGlowC = Color(0x2085C79C),
        glassSurface = Color(0x16FFFBF2),
        glassElevated = Color(0x22FFFBF2),
        tonalFill = Color(0x12FFF9EE),
        glassInput = Color(0x2A09120D),
        glassRimStart = Color(0x34FFF6E8),
        glassRimMid = Color(0x0AFFFFFF),
        glassRimEnd = Color(0x1CE8F5E9),
        glassBorder = Color(0x24FFF5E4),
        glassHighlight = Color(0x2CFFF8EC),
        dockGlass = Color(0xBA121F18),
        dockIndicator = Color(0x2EFFF8EE),
        glassBar = Color(0xD8111E17),
        sheetBg = Color(0xFF15221B),
        divider = Color(0x18FFF6E8),
        textPrimary = Color(0xFFFAF8F3),
        textSecondary = Color(0xFFBCCBC0),
        textMuted = Color(0xFF849A8B),
        accent = Color(0xFF94DCA6),
        accentSoft = Color(0x2694DCA6),
        accentSecondary = Color(0xFFE4C68B),
        accentOnFill = Color(0xFF0F1E15),
        sliderLow = Color(0xFF82D19A),
        sliderMid = Color(0xFFC4D78B),
        sliderHigh = Color(0xFFEDBA80),
        heroCardStart = Color(0xFFC7E6CA),
        heroCardMid = Color(0xFFF0D7A8),
        heroCardEnd = Color(0xFFE9C3A1),
        heroCardInk = Color(0xFF16211A),
        mapOceanTop = Color(0xFF111C16),
        mapOceanBottom = Color(0xFF09100C),
        mapLandFill = Color(0xFF213329),
        mapLandStroke = Color(0xFF648C75),
        mapGrid = Color(0x12FFF8EC),
        semanticGreen = Color(0xFF8AE0A4),
        semanticAmber = Color(0xFFF0C27C),
        semanticRed = Color(0xFFED8E82),
        swatchColors = listOf(Color(0xFF1A3528), Color(0xFF68B583), Color(0xFFE4C68B))
    )

    val SageLight = LiquidGlassPalette(
        id = LiquidThemeId.SAGE,
        isDark = false,
        bgTop = Color(0xFFF4F6F1),
        bgMid = Color(0xFFEFF2EC),
        bgBottom = Color(0xFFE9EDE5),
        ambientGlowA = Color(0x42A8DAB8),
        ambientGlowB = Color(0x36F0D6A4),
        ambientGlowC = Color(0x2CB6DEC4),
        glassSurface = Color(0xC4FFFFFF),
        glassElevated = Color(0xE2FFFFFF),
        tonalFill = Color(0x0D142018),
        glassInput = Color(0x8CFFFFFF),
        glassRimStart = Color(0xF5FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x94D6E4D7),
        glassBorder = Color(0x18152319),
        glassHighlight = Color(0xECFFFFFF),
        dockGlass = Color(0xD0FFFFFF),
        dockIndicator = Color(0x16142118),
        glassBar = Color(0xE2F7FAF5),
        sheetBg = Color(0xFFF8FAF6),
        divider = Color(0x14152319),
        textPrimary = Color(0xFF162019),
        textSecondary = Color(0xFF4F5F54),
        textMuted = Color(0xFF819186),
        accent = Color(0xFF2D7F56),
        accentSoft = Color(0x1E2D7F56),
        accentSecondary = Color(0xFFA77E39),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFF399364),
        sliderMid = Color(0xFF8D9943),
        sliderHigh = Color(0xFFC97E3C),
        heroCardStart = Color(0xFFCDE9D1),
        heroCardMid = Color(0xFFF3DDB1),
        heroCardEnd = Color(0xFFEDCAAB),
        heroCardInk = Color(0xFF17221B),
        mapOceanTop = Color(0xFF132019),
        mapOceanBottom = Color(0xFF0A120E),
        mapLandFill = Color(0xFF24382D),
        mapLandStroke = Color(0xFF6B947C),
        mapGrid = Color(0x14FFFFFF),
        semanticGreen = Color(0xFF258555),
        semanticAmber = Color(0xFFBE7A1C),
        semanticRed = Color(0xFFC64B43),
        swatchColors = listOf(Color(0xFF1A3528), Color(0xFF68B583), Color(0xFFE4C68B))
    )

    // -------------------------------------------------------------------------
    // 4. AMBER — Deep Espresso Noir & Golden Sunset Apricot
    // -------------------------------------------------------------------------
    val AmberDark = LiquidGlassPalette(
        id = LiquidThemeId.AMBER,
        isDark = true,
        bgTop = Color(0xFF130F0D),
        bgMid = Color(0xFF1A1411),
        bgBottom = Color(0xFF201814),
        ambientGlowA = Color(0x3AE2985E),
        ambientGlowB = Color(0x28EFC282),
        ambientGlowC = Color(0x22D68265),
        glassSurface = Color(0x16FFF6EC),
        glassElevated = Color(0x22FFF6EC),
        tonalFill = Color(0x12FFF4E6),
        glassInput = Color(0x2E0E0A08),
        glassRimStart = Color(0x36FFEEDB),
        glassRimMid = Color(0x0AFFFFFF),
        glassRimEnd = Color(0x1EFFE0C2),
        glassBorder = Color(0x24FFEBD6),
        glassHighlight = Color(0x2CFFF3E4),
        dockGlass = Color(0xBA1B1410),
        dockIndicator = Color(0x2EFFF1E0),
        glassBar = Color(0xDA18120F),
        sheetBg = Color(0xFF1C1512),
        divider = Color(0x18FFEEDB),
        textPrimary = Color(0xFFFCF7F0),
        textSecondary = Color(0xFFCBBAAF),
        textMuted = Color(0xFF978477),
        accent = Color(0xFFF3BE86),
        accentSoft = Color(0x28F3BE86),
        accentSecondary = Color(0xFFEC9B7A),
        accentOnFill = Color(0xFF21140B),
        sliderLow = Color(0xFFF2CF94),
        sliderMid = Color(0xFFEFAA7B),
        sliderHigh = Color(0xFFE58976),
        heroCardStart = Color(0xFFF7E0BB),
        heroCardMid = Color(0xFFF3BD8F),
        heroCardEnd = Color(0xFFEBA58C),
        heroCardInk = Color(0xFF22160F),
        mapOceanTop = Color(0xFF1B1410),
        mapOceanBottom = Color(0xFF100C09),
        mapLandFill = Color(0xFF30241D),
        mapLandStroke = Color(0xFF8B6D59),
        mapGrid = Color(0x12FFF3E4),
        semanticGreen = Color(0xFF93D69B),
        semanticAmber = Color(0xFFF4C47E),
        semanticRed = Color(0xFFED8A7D),
        swatchColors = listOf(Color(0xFF2F1D14), Color(0xFFD68952), Color(0xFFF4C47E))
    )

    val AmberLight = LiquidGlassPalette(
        id = LiquidThemeId.AMBER,
        isDark = false,
        bgTop = Color(0xFFFAF5EE),
        bgMid = Color(0xFFF6EFE6),
        bgBottom = Color(0xFFF0E7DC),
        ambientGlowA = Color(0x46F5BE8B),
        ambientGlowB = Color(0x36F6D59E),
        ambientGlowC = Color(0x2EEFB498),
        glassSurface = Color(0xC6FFFFFF),
        glassElevated = Color(0xE4FFFFFF),
        tonalFill = Color(0x0D24170E),
        glassInput = Color(0x8CFFFFFF),
        glassRimStart = Color(0xF6FFFFFF),
        glassRimMid = Color(0x52FFFFFF),
        glassRimEnd = Color(0x96EFD8C2),
        glassBorder = Color(0x1A26180E),
        glassHighlight = Color(0xECFFFFFF),
        dockGlass = Color(0xD2FFFFFF),
        dockIndicator = Color(0x1624170E),
        glassBar = Color(0xE2FCF8F3),
        sheetBg = Color(0xFFFDF9F4),
        divider = Color(0x1424170E),
        textPrimary = Color(0xFF211812),
        textSecondary = Color(0xFF645347),
        textMuted = Color(0xFF968375),
        accent = Color(0xFFC86C32),
        accentSoft = Color(0x1FC86C32),
        accentSecondary = Color(0xFFB55B4B),
        accentOnFill = Color(0xFFFFFFFF),
        sliderLow = Color(0xFFD69A42),
        sliderMid = Color(0xFFCA6E35),
        sliderHigh = Color(0xFFB95443),
        heroCardStart = Color(0xFFF9E5C3),
        heroCardMid = Color(0xFFF6C69C),
        heroCardEnd = Color(0xFFEFB099),
        heroCardInk = Color(0xFF24170F),
        mapOceanTop = Color(0xFF1E1612),
        mapOceanBottom = Color(0xFF120D0A),
        mapLandFill = Color(0xFF34271F),
        mapLandStroke = Color(0xFF94745E),
        mapGrid = Color(0x14FFF3E4),
        semanticGreen = Color(0xFF2E8555),
        semanticAmber = Color(0xFFC2791A),
        semanticRed = Color(0xFFC6483D),
        swatchColors = listOf(Color(0xFF2F1D14), Color(0xFFD68952), Color(0xFFF4C47E))
    )

    fun of(id: LiquidThemeId, isDark: Boolean): LiquidGlassPalette = when (id) {
        LiquidThemeId.HORIZON -> if (isDark) HorizonDark else HorizonLight
        LiquidThemeId.OBSIDIAN -> if (isDark) ObsidianDark else ObsidianLight
        LiquidThemeId.SAGE -> if (isDark) SageDark else SageLight
        LiquidThemeId.AMBER -> if (isDark) AmberDark else AmberLight
    }

    fun all(isDark: Boolean): List<LiquidGlassPalette> = listOf(
        of(LiquidThemeId.HORIZON, isDark),
        of(LiquidThemeId.OBSIDIAN, isDark),
        of(LiquidThemeId.SAGE, isDark),
        of(LiquidThemeId.AMBER, isDark)
    )
}

val LocalLiquidPalette = staticCompositionLocalOf { LiquidPalettes.HorizonDark }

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
