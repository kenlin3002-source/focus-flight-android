package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.example.R
import com.example.data.Aircraft
import com.example.data.Airline
import com.example.data.AviationDatabase
import com.example.data.AviationEngine
import com.example.i18n.AppLang
import com.example.ui.theme.LocalLiquidPalette
import com.example.ui.theme.MonoFont
import com.example.ui.theme.parseHexColor

private fun vectorAirlineLogoRes(iata: String): Int? = when (iata.uppercase()) {
    "BR" -> R.drawable.ic_airline_br
    "CI" -> R.drawable.ic_airline_ci
    "CX" -> R.drawable.ic_airline_cx
    "JL" -> R.drawable.ic_airline_jl
    "JX" -> R.drawable.ic_airline_jx
    "KE" -> R.drawable.ic_airline_ke
    "SQ" -> R.drawable.ic_airline_sq
    "UA" -> R.drawable.ic_airline_ua
    else -> null
}

/**
 * Displays real airline logos: bundled SVG-vectors (BR/CI/CX/JL/JX/KE/SQ/UA),
 * bundled PNGs (AE/B7/IT/MF), graceful Google Flights CDN fallback when online,
 * and instant offline monogram crest fallback.
 */
@Composable
fun AirlineLogoBadge(
    airlineIata: String,
    airlineColorHex: String,
    db: AviationDatabase?,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    val palette = LocalLiquidPalette.current
    val accent = remember(airlineColorHex) { parseHexColor(airlineColorHex, palette.accent) }
    val vectorRes = remember(airlineIata) { vectorAirlineLogoRes(airlineIata) }
    val assetPngPath = remember(db, airlineIata) {
        if (vectorRes != null) null else db?.let { AviationEngine.airlineLogoAssetPath(it, airlineIata) }
    }
    val shape = RoundedCornerShape((size.value * 0.28f).dp)
    val warmIvory = Color(0xF5FAF8F5)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (vectorRes != null || assetPngPath != null) warmIvory
                else accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
            airlineIata.equals(com.example.data.AviationEngine.PRIVATE_CHARTER_IATA, ignoreCase = true) -> {
                MonogramFallback("PVT", size, accent, palette.isDark)
            }
            airlineIata.equals(com.example.data.AviationEngine.AIR_FORCE_IATA, ignoreCase = true) -> {
                MonogramFallback("MIL", size, accent, palette.isDark)
            }
            vectorRes != null -> {
                Image(
                    painter = painterResource(id = vectorRes),
                    contentDescription = "$airlineIata logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding((size.value * 0.14f).dp)
                )
            }
            assetPngPath != null -> {
                val context = LocalContext.current
                val imageRequest = remember(context, assetPngPath) {
                    ImageRequest.Builder(context)
                        .data(assetPngPath)
                        .crossfade(true)
                        .build()
                }
                var loadFailed by remember(assetPngPath) { mutableStateOf(false) }
                if (loadFailed) {
                    MonogramFallback(airlineIata, size, accent, palette.isDark)
                } else {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "$airlineIata logo",
                        contentScale = ContentScale.Fit,
                        onError = { loadFailed = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding((size.value * 0.12f).dp)
                    )
                }
            }
            else -> {
                val context = LocalContext.current
                val cdnUrl = remember(airlineIata) { AviationEngine.airlineLogoCdnUrl(airlineIata) }
                val imageRequest = remember(context, cdnUrl) {
                    ImageRequest.Builder(context)
                        .data(cdnUrl)
                        .crossfade(true)
                        .build()
                }
                var isSuccess by remember(cdnUrl) { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isSuccess) warmIvory else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    if (!isSuccess) {
                        MonogramFallback(airlineIata, size, accent, palette.isDark)
                    }
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "$airlineIata logo",
                        contentScale = ContentScale.Fit,
                        onState = { state -> isSuccess = state is AsyncImagePainter.State.Success },
                        modifier = Modifier
                            .fillMaxSize()
                            .padding((size.value * 0.14f).dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MonogramFallback(iata: String, size: Dp, accent: Color, isDark: Boolean) {
    Text(
        text = iata.take(3).uppercase(),
        fontFamily = MonoFont,
        fontWeight = FontWeight.Bold,
        fontSize = (size.value * 0.34f).sp,
        color = if (isDark) Color.White else accent,
        maxLines = 1
    )
}

/**
 * Refined borderless Liquid Glass aircraft hangar showcase card.
 */
@Composable
fun AircraftProfileCard(
    aircraft: Aircraft,
    airline: Airline?,
    tailReg: String,
    db: AviationDatabase?,
    lang: AppLang = AppLang.ZH_HANT,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val assetPath = remember(db, aircraft.code) {
        db?.let { AviationEngine.aircraftAssetPath(it, aircraft.code) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(146.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    if (palette.isDark) listOf(Color.White.copy(alpha = 0.07f), Color.Black.copy(alpha = 0.20f))
                    else listOf(Color.Black.copy(alpha = 0.03f), Color.Black.copy(alpha = 0.06f))
                )
            )
            .padding(14.dp)
    ) {
        // Top row: carrier chip + tail registration
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (airline != null) {
                    AirlineLogoBadge(airline.iata, airline.color, db, size = 22.dp)
                    Text(
                        text = airline.displayName(lang),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = aircraft.code,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.accent
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.tonalFill)
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = tailReg,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont, fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
            }
        }

        // Center aircraft transparent side profile WebP/PNG
        if (assetPath != null) {
            val context = LocalContext.current
            val imageRequest = remember(context, assetPath) {
                ImageRequest.Builder(context)
                    .data(assetPath)
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = imageRequest,
                contentDescription = aircraft.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.86f)
                    .height(68.dp)
                    .padding(top = 4.dp)
            )
        } else {
            Text(
                text = aircraft.name,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Bottom bar: model name + category/engines
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = aircraft.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${aircraft.displayCategory(lang)} · ${aircraft.engines}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = aircraft.code,
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
        }
    }
}
