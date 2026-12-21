package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class LiquidThemeId(val id: String) {
    AURORA("aurora"),     // Warm Moss & Emerald Energy
    OBSIDIAN("obsidian"), // Warm Charcoal Obsidian
    PRISM("prism"),       // Warm Olive-Plum-Peach Mesh (from Nutrition UI ref)
    AMBER("amber"),       // Warm Sunset Amber
    HORIZON("horizon");   // Warmed Logo Horizon (Blue-Cyan-Peach Sunset)

    companion object {
        fun fromId(raw: String?): LiquidThemeId = when (raw) {
            "aurora" -> AURORA
            "obsidian" -> OBSIDIAN
            "prism", "twilight" -> PRISM
            "amber", "sandstone" -> AMBER
            "horizon" -> HORIZON
            else -> AURORA
        }
    }
}

@Immutable
data class LiquidGlassPalette(
    val id: LiquidThemeId,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val ambientGlowA: Color,
    val ambientGlowB: Color,
    val ambientGlowC: Color,
    val glassSurface: Color,
    val glassElevated: Color,
    val glassInput: Color,
    val glassBorder: Color,
    val glassHighlight: Color,
    val glassBar: Color,
    val sheetBg: Color,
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
    val semanticGreen: Color,
    val semanticAmber: Color,
    val semanticRed: Color,
    val swatchColors: List<Color>
)

object LiquidPalettes {
    /** 1. Warm Moss & Emerald Energy (warm green inspired by Energy Analytics & easymoneysniper) */
    val Aurora = LiquidGlassPalette(
        id = LiquidThemeId.AURORA,
        bgTop = Color(0xFF101C17),
        bgMid = Color(0xFF182B22),
        bgBottom = Color(0xFF21372B),
        ambientGlowA = Color(0x3D6EC488),
        ambientGlowB = Color(0x2AE5B874),
        ambientGlowC = Color(0x2282C99E),
        glassSurface = Color(0x1AFFFBF2),
        glassElevated = Color(0x26FFFBF2),
        glassInput = Color(0x280A140F),
        glassBorder = Color(0x38FFF4E0),
        glassHighlight = Color(0x34FFF8EB),
        glassBar = Color(0xDA12211B),
        sheetBg = Color(0xFF162720),
        textPrimary = Color(0xFFFAF8F2),
        textSecondary = Color(0xFFC0CFC4),
        textMuted = Color(0xFF879D8E),
        accent = Color(0xFF9EE0A8),
        accentSoft = Color(0x2E9EE0A8),
        accentSecondary = Color(0xFFE7C98A),
        accentOnFill = Color(0xFF102016),
        sliderLow = Color(0xFF88D49E),
        sliderMid = Color(0xFFC8DC8D),
        sliderHigh = Color(0xFFF2BE82),
        heroCardStart = Color(0xFFC5E8C8),
        heroCardMid = Color(0xFFF3D7A6),
        heroCardEnd = Color(0xFFEBC3A2),
        heroCardInk = Color(0xFF17221B),
        semanticGreen = Color(0xFF8BE0A4),
        semanticAmber = Color(0xFFF3C67D),
        semanticRed = Color(0xFFEF9286),
        swatchColors = listOf(Color(0xFF1A3528), Color(0xFF69B582), Color(0xFFE7C98A))
    )

    /** 2. Warm Obsidian & Champagne Charcoal */
    val Obsidian = LiquidGlassPalette(
        id = LiquidThemeId.OBSIDIAN,
        bgTop = Color(0xFF11100E),
        bgMid = Color(0xFF191714),
        bgBottom = Color(0xFF221F1A),
        ambientGlowA = Color(0x28D4B48C),
        ambientGlowB = Color(0x1CE8C9A6),
        ambientGlowC = Color(0x16C79F7A),
        glassSurface = Color(0x17FFF8EE),
        glassElevated = Color(0x23FFF8EE),
        glassInput = Color(0x32090807),
        glassBorder = Color(0x34FFF0DC),
        glassHighlight = Color(0x2EFFF5E6),
        glassBar = Color(0xDF13110F),
        sheetBg = Color(0xFF181613),
        textPrimary = Color(0xFFFAF6F0),
        textSecondary = Color(0xFFC0B6AA),
        textMuted = Color(0xFF8A8075),
        accent = Color(0xFFEED7BC),
        accentSoft = Color(0x2AEED7BC),
        accentSecondary = Color(0xFFF0BE8F),
        accentOnFill = Color(0xFF18130E),
        sliderLow = Color(0xFFDCC4A6),
        sliderMid = Color(0xFFEFBE8B),
        sliderHigh = Color(0xFFEC9B7A),
        heroCardStart = Color(0xFFEDE0D0),
        heroCardMid = Color(0xFFF3CCA8),
        heroCardEnd = Color(0xFFE5B89E),
        heroCardInk = Color(0xFF1D1712),
        semanticGreen = Color(0xFF93DCA8),
        semanticAmber = Color(0xFFF2C27E),
        semanticRed = Color(0xFFEF9284),
        swatchColors = listOf(Color(0xFF151310), Color(0xFF3A332A), Color(0xFFEED7BC))
    )

    /** 3. Warm Dusk Blend (Olive-Moss + Warm Plum + Peach Mesh — inspired by Provit / Macro UI) */
    val Prism = LiquidGlassPalette(
        id = LiquidThemeId.PRISM,
        bgTop = Color(0xFF1B1B15),
        bgMid = Color(0xFF1F181C),
        bgBottom = Color(0xFF151214),
        ambientGlowA = Color(0x528A9446), // Warm olive-moss top-left
        ambientGlowB = Color(0x4A8C6294), // Warm dusty plum top-right
        ambientGlowC = Color(0x36F0A87A), // Warm peach-apricot lower glow
        glassSurface = Color(0x1CFFF7EE),
        glassElevated = Color(0x28FFF7EE),
        glassInput = Color(0x2E110E10),
        glassBorder = Color(0x38FFF1E2),
        glassHighlight = Color(0x32FFF6EC),
        glassBar = Color(0xDC181416),
        sheetBg = Color(0xFF1D181B),
        textPrimary = Color(0xFFFCF8F4),
        textSecondary = Color(0xFFC8BCC0),
        textMuted = Color(0xFF92858B),
        accent = Color(0xFFF3BE91),
        accentSoft = Color(0x2EF3BE91),
        accentSecondary = Color(0xFFD9B6E5),
        accentOnFill = Color(0xFF211610),
        sliderLow = Color(0xFFA7D48C),
        sliderMid = Color(0xFFF3BE91),
        sliderHigh = Color(0xFFD9B6E5),
        heroCardStart = Color(0xFFC8E4DE),
        heroCardMid = Color(0xFFF5C496),
        heroCardEnd = Color(0xFFD8B7EC),
        heroCardInk = Color(0xFF1D181B),
        semanticGreen = Color(0xFFA2DB95),
        semanticAmber = Color(0xFFF4C488),
        semanticRed = Color(0xFFEF938B),
        swatchColors = listOf(Color(0xFF687338), Color(0xFF7B5782), Color(0xFFF3BE91))
    )

    /** 4. Warm Sunset Amber & Honey Bronze */
    val Amber = LiquidGlassPalette(
        id = LiquidThemeId.AMBER,
        bgTop = Color(0xFF1C1410),
        bgMid = Color(0xFF281C15),
        bgBottom = Color(0xFF332319),
        ambientGlowA = Color(0x3EE5A268),
        ambientGlowB = Color(0x2EF2C98A),
        ambientGlowC = Color(0x26D9866A),
        glassSurface = Color(0x1AFFF6EC),
        glassElevated = Color(0x26FFF6EC),
        glassInput = Color(0x2E140D0A),
        glassBorder = Color(0x38FFEBD6),
        glassHighlight = Color(0x32FFF3E4),
        glassBar = Color(0xDD1E1611),
        sheetBg = Color(0xFF241913),
        textPrimary = Color(0xFFFCF7F0),
        textSecondary = Color(0xFFCEBEB0),
        textMuted = Color(0xFF998677),
        accent = Color(0xFFF4C58D),
        accentSoft = Color(0x2EF4C58D),
        accentSecondary = Color(0xFFEFA582),
        accentOnFill = Color(0xFF24160B),
        sliderLow = Color(0xFFF4D196),
        sliderMid = Color(0xFFF2AE7E),
        sliderHigh = Color(0xFFE88D7A),
        heroCardStart = Color(0xFFF7DFB8),
        heroCardMid = Color(0xFFF4BC8E),
        heroCardEnd = Color(0xFFECA68D),
        heroCardInk = Color(0xFF24170F),
        semanticGreen = Color(0xFF9BD99C),
        semanticAmber = Color(0xFFF5C882),
        semanticRed = Color(0xFFEE8E80),
        swatchColors = listOf(Color(0xFF3C2518), Color(0xFFD68D58), Color(0xFFF5C882))
    )

    /** 5. Warm Logo Horizon (Warmed Cobalt-Turquoise-Peach Sunset inspired by the App Logo) */
    val Horizon = LiquidGlassPalette(
        id = LiquidThemeId.HORIZON,
        bgTop = Color(0xFF161A26),
        bgMid = Color(0xFF1D2430),
        bgBottom = Color(0xFF262228),
        ambientGlowA = Color(0x4AF5A780), // Logo's signature warm sunset peach corner glow!
        ambientGlowB = Color(0x3C3DBBD4), // Logo's luminous cyan-sky blend
        ambientGlowC = Color(0x36366AE0), // Logo's warm cobalt depth
        glassSurface = Color(0x1CFFF6F0),
        glassElevated = Color(0x28FFF6F0),
        glassInput = Color(0x2E0F141E),
        glassBorder = Color(0x3AFFEDE3),
        glassHighlight = Color(0x36FFF5EE),
        glassBar = Color(0xDC181E2A),
        sheetBg = Color(0xFF1C222E),
        textPrimary = Color(0xFFFCF8F5),
        textSecondary = Color(0xFFC4C6CE),
        textMuted = Color(0xFF8C92A0),
        accent = Color(0xFFF6B58E), // Warm apricot-peach hero accent from logo
        accentSoft = Color(0x30F6B58E),
        accentSecondary = Color(0xFF7FD2E4),
        accentOnFill = Color(0xFF1D1412),
        sliderLow = Color(0xFF6BC9DE),
        sliderMid = Color(0xFFB5C7D4),
        sliderHigh = Color(0xFFF6AE86),
        heroCardStart = Color(0xFFB7E1EE),
        heroCardMid = Color(0xFFF5C6A5),
        heroCardEnd = Color(0xFFF3A988),
        heroCardInk = Color(0xFF181C26),
        semanticGreen = Color(0xFF8EDBB0),
        semanticAmber = Color(0xFFF6C386),
        semanticRed = Color(0xFFF09086),
        swatchColors = listOf(Color(0xFF2356C8), Color(0xFF2BB5D0), Color(0xFFF6AE86))
    )

    fun of(id: LiquidThemeId): LiquidGlassPalette = when (id) {
        LiquidThemeId.AURORA -> Aurora
        LiquidThemeId.OBSIDIAN -> Obsidian
        LiquidThemeId.PRISM -> Prism
        LiquidThemeId.AMBER -> Amber
        LiquidThemeId.HORIZON -> Horizon
    }

    val all: List<LiquidGlassPalette> = listOf(Aurora, Obsidian, Prism, Amber, Horizon)
}

val LocalLiquidPalette = staticCompositionLocalOf { LiquidPalettes.Aurora }

// Legacy compatibility constants mapped to warm serene tones
object FocusColors {
    val BgDeep = Color(0xFF101C17)
    val BgElevated = Color(0xFF182B22)
    val PanelGlass = Color(0x1AFFFBF2)
    val PanelGlassElev = Color(0x26FFFBF2)
    val Surface1 = Color(0x14FFFBF2)
    val Surface2 = Color(0x22FFFBF2)
    val InputBg = Color(0x280A140F)
    val BgInput = InputBg

    val BorderHairline = Color(0x2CFFF4E0)
    val BorderSubtle = Color(0x38FFF4E0)
    val BorderStrong = Color(0x4CFFF4E0)

    val TextPrimary = Color(0xFFFAF8F2)
    val TextSecondary = Color(0xFFC0CFC4)
    val TextMuted = Color(0xFF879D8E)

    val IosBlue = Color(0xFF9EE0A8)
    val IosBlueSoft = Color(0x2E9EE0A8)
    val Sky = Color(0xFF94D2DE)
    val SkySoft = Color(0x2494D2DE)
    val Green = Color(0xFF8BE0A4)
    val GreenSoft = Color(0x248BE0A4)
    val Amber = Color(0xFFF3C67D)
    val AmberSoft = Color(0x24F3C67D)
    val Red = Color(0xFFEF9286)
    val RedSoft = Color(0x24EF9286)
    val Purple = Color(0xFFD9B6E5)
    val PurpleSoft = Color(0x24D9B6E5)
    val Gold = Color(0xFFF4C58D)
}

fun parseHexColor(hex: String?, fallback: Color = FocusColors.Gold): Color {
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
