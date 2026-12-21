package com.example.ui.previews

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.IosLiquidFloatingTabBar
import com.example.R
import com.example.data.*
import com.example.i18n.AppLang
import com.example.ui.MainTab
import com.example.ui.components.*
import com.example.ui.theme.*

private val samplePoints = listOf(
    PeriodBarPoint("Mon", 95, 1),
    PeriodBarPoint("Tue", 180, 2),
    PeriodBarPoint("Wed", 65, 1),
    PeriodBarPoint("Thu", 240, 2),
    PeriodBarPoint("Fri", 155, 1),
    PeriodBarPoint("Sat", 310, 2),
    PeriodBarPoint("Sun", 195, 1)
)

private val sampleCategories = listOf(
    CategoryBreakdownItem("coding", "程式", "#E09169", "💻", 540, 4, 0.44, 93),
    CategoryBreakdownItem("study", "學習", "#5BA8BE", "📚", 390, 3, 0.31, 88),
    CategoryBreakdownItem("read", "閱讀", "#73A889", "📖", 210, 2, 0.17, 91),
    CategoryBreakdownItem("write", "寫作", "#D49B54", "✍️", 100, 1, 0.08, 86)
)

private val sampleTiers = listOf(
    ScoreTierBucket("極致專注", "#45B982", 6, 0.60),
    ScoreTierBucket("高度專注", "#5EC0D6", 3, 0.30),
    ScoreTierBucket("穩定專注", "#E2A65A", 1, 0.10)
)

private val sampleTrend = listOf(
    ScoreTrendPoint("12/16", 84, "BR 198"),
    ScoreTrendPoint("12/17", 89, "JX 800"),
    ScoreTrendPoint("12/18", 86, "CI 100"),
    ScoreTrendPoint("12/19", 93, "BR 32"),
    ScoreTrendPoint("12/20", 95, "SQ 877"),
    ScoreTrendPoint("12/21", 92, "JL 802")
)

@Composable
private fun PreviewSectionTitle(kicker: String, title: String, trailing: String? = null) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Column {
            Text(kicker, style = MaterialTheme.typography.labelSmall, color = palette.accent)
            Text(title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
        }
        if (!trailing.isNullOrBlank()) {
            IosBadgePill(text = trailing, color = palette.textSecondary, background = palette.tonalFill, mono = true)
        }
    }
}

@Composable
private fun DispatchShellPreviewContent(themeId: LiquidThemeId, appearanceMode: AppearanceMode) {
    FocusFlightTheme(themeId = themeId, appearanceMode = appearanceMode) {
        val palette = LocalLiquidPalette.current
        CockpitBackdrop {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Minimal Apple-style Top Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.focus_flight_icon),
                                contentDescription = "Focus Flight",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = "Focus Flight",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = palette.textPrimary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IosBadgePill(
                                text = "TPE",
                                color = palette.textPrimary,
                                background = palette.tonalFill,
                                mono = true,
                                leading = { PlaneVectorIcon(tint = palette.accent, size = 12.dp, rotationDeg = 45f) }
                            )
                            IosBadgePill(
                                text = "14:20Z",
                                color = palette.textSecondary,
                                background = palette.tonalFill,
                                mono = true
                            )
                        }
                    }

                    // Route Card
                    IosGlassCard {
                        PreviewSectionTitle(kicker = "航線", title = "出發與目的地", trailing = "5 家航空")
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LiquidTonalSurface(modifier = Modifier.weight(1f), cornerRadius = 18.dp) {
                                Column {
                                    Text("出發", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                                    Text("TPE", style = MaterialTheme.typography.displaySmall.copy(fontFamily = MonoFont), color = palette.textPrimary)
                                    Text("台北桃園", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                }
                            }
                            PlaneVectorIcon(tint = palette.accent, size = 20.dp, rotationDeg = 90f)
                            LiquidTonalSurface(modifier = Modifier.weight(1f), cornerRadius = 18.dp) {
                                Column {
                                    Text("抵達", style = MaterialTheme.typography.labelSmall, color = palette.textMuted)
                                    Text("JFK", style = MaterialTheme.typography.displaySmall.copy(fontFamily = MonoFont), color = palette.textPrimary)
                                    Text("紐約甘迺迪", style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("飛航時長", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                            Text("14h 50m", style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.accent)
                        }
                        Spacer(Modifier.height(8.dp))
                        LiquidGlassFatSlider(
                            value = 890f,
                            valueRange = 30f..1200f,
                            stepSize = 15f,
                            onValueChange = {}
                        )
                    }

                    // Connecting Itinerary & Airline Card
                    IosGlassCard {
                        PreviewSectionTitle(kicker = "航班", title = "航空與班次", trailing = "1 次轉機")
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IosBadgePill(text = "直飛 · 15h", color = palette.accentOnFill, background = palette.accent)
                            IosBadgePill(text = "經 NRT · 17h 20m", color = palette.textPrimary, background = palette.tonalFill)
                            IosBadgePill(text = "經 SFO · 18h 10m", color = palette.textSecondary, background = palette.tonalFill)
                        }
                        Spacer(Modifier.height(12.dp))
                        LiquidTonalSurface(cornerRadius = 18.dp) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("長榮航空 · BR 32", style = MaterialTheme.typography.titleSmall, color = palette.textPrimary)
                                    Text("19:10 TPE → 22:00 JFK · 當地時間", style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFont), color = palette.textSecondary)
                                }
                                IosBadgePill(text = "04K 商務", color = palette.accent, background = palette.accentSoft, mono = true)
                            }
                        }
                    }

                    // Airway Summary Card
                    IosGlassCard {
                        PreviewSectionTitle(kicker = "航路", title = "航路規劃", trailing = "順風 -12m")
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "TPE M750 KEC A590 NRT NOPAC ANC J502 JFK",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                            color = palette.textSecondary
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("12,560 km · 6,782 nm", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = palette.textMuted)
                            Text("空中 875m · 滑行 15m", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = palette.accent)
                        }
                    }

                    Spacer(Modifier.height(88.dp))
                }

                // Single-row iOS 26 Liquid Glass Floating Dock + Circular Action Orb
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosLiquidFloatingTabBar(
                        activeTab = MainTab.DISPATCH,
                        logCount = 12,
                        lang = AppLang.ZH_HANT,
                        onSelectTab = {},
                        modifier = Modifier.weight(1f)
                    )
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .shadow(10.dp, CircleShape, ambientColor = palette.accent.copy(alpha = 0.35f), spotColor = palette.accent.copy(alpha = 0.35f))
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(palette.accent, palette.accentSecondary)))
                            .border(0.85.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ConfirmationNumber,
                            contentDescription = "Boarding Pass",
                            tint = palette.accentOnFill,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "1. Horizon Dark (Logo Default)", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun HorizonDarkDispatchPreview() {
    DispatchShellPreviewContent(LiquidThemeId.HORIZON, AppearanceMode.DARK)
}

@Preview(name = "2. Horizon Light (Logo Warm Daylight)", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun HorizonLightDispatchPreview() {
    DispatchShellPreviewContent(LiquidThemeId.HORIZON, AppearanceMode.LIGHT)
}

@Preview(name = "3. Logbook Bento Analytics (Dark)", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
fun LogbookAnalyticsDarkPreview() {
    FocusFlightTheme(themeId = LiquidThemeId.HORIZON, appearanceMode = AppearanceMode.DARK) {
        val palette = LocalLiquidPalette.current
        CockpitBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(26.dp))
                        .background(
                            Brush.linearGradient(listOf(palette.heroCardStart, palette.heroCardMid, palette.heroCardEnd))
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("本月總飛時", style = MaterialTheme.typography.labelMedium, color = palette.heroCardInk.copy(alpha = 0.72f))
                        Text("20h 40m", style = MaterialTheme.typography.displayMedium.copy(fontFamily = MonoFont, fontWeight = FontWeight.Bold), color = palette.heroCardInk)
                        Text("10 趟 · 18,420 km · 平均專注 91%", style = MaterialTheme.typography.bodySmall, color = palette.heroCardInk.copy(alpha = 0.80f))
                    }
                }

                IosGlassCard {
                    PreviewSectionTitle(kicker = "每週趨勢", title = "每日飛航時數")
                    Spacer(Modifier.height(10.dp))
                    PeriodBarChart(points = samplePoints, emptyLabel = "尚無紀錄")
                }

                IosGlassCard {
                    PreviewSectionTitle(kicker = "專注分佈", title = "任務分類佔比")
                    Spacer(Modifier.height(10.dp))
                    CategoryDonutChart(
                        items = sampleCategories,
                        centerTitle = "總時數",
                        centerValue = "20.7h",
                        emptyLabel = "尚無紀錄"
                    )
                }

                IosGlassCard {
                    PreviewSectionTitle(kicker = "品質曲線", title = "專注分數走勢")
                    Spacer(Modifier.height(10.dp))
                    FocusScoreTrendChart(
                        tiers = sampleTiers,
                        trend = sampleTrend,
                        emptyLabel = "尚無紀錄"
                    )
                }
            }
        }
    }
}

@Preview(name = "4. Warm Themes Palette Gallery", showBackground = true, widthDp = 390, heightDp = 760)
@Composable
fun WarmThemesGalleryPreview() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101319))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "4 Warm Liquid Glass Themes × Dark & Light",
            color = Color(0xFFFAF7F4),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        listOf(
            LiquidThemeId.HORIZON to "暖曦 Horizon (Logo)",
            LiquidThemeId.OBSIDIAN to "暖曜 Obsidian",
            LiquidThemeId.SAGE to "暖苔 Sage",
            LiquidThemeId.AMBER to "暖珀 Amber"
        ).forEach { (id, title) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf(true to "Dark", false to "Light").forEach { (isDark, mode) ->
                    val p = LiquidPalettes.of(id, isDark)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Brush.verticalGradient(listOf(p.bgTop, p.bgBottom)))
                            .border(0.8.dp, p.glassBorder, RoundedCornerShape(18.dp))
                            .padding(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(title.substringBefore(" "), color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(mode, color = p.textMuted, fontSize = 10.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                p.swatchColors.forEach { sw ->
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(sw)
                                            .border(0.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .background(p.accent)
                                    .padding(vertical = 5.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FlightTakeoff,
                                        contentDescription = null,
                                        tint = p.accentOnFill,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text("登機起飛", color = p.accentOnFill, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
