package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.Aircraft
import com.example.data.Airline
import com.example.data.AviationDatabase
import com.example.data.AviationEngine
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
 * Displays all real airline logos: native vector drawables converted from original SVGs
 * (BR, CI, CX, JL, JX, KE, SQ, UA), bundled high-res PNGs (AE, B7, IT, MF),
 * and a refined frosted glass livery crest for global carriers without local files.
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
    val hasGraphic = vectorRes != null || assetPngPath != null
    val shape = RoundedCornerShape((size.value * 0.30f).dp)

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(
                if (hasGraphic) Color(0xF5FFFFFF)
                else accent.copy(alpha = 0.20f)
            )
            .border(
                width = 0.85.dp,
                color = if (hasGraphic) Color.White.copy(alpha = 0.45f) else accent.copy(alpha = 0.48f),
                shape = shape
            ),
        contentAlignment = Alignment.Center
    ) {
        when {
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
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(assetPngPath)
                        .crossfade(true)
                        .build(),
                    contentDescription = "$airlineIata logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding((size.value * 0.12f).dp)
                )
            }
            else -> {
                Text(
                    text = airlineIata.take(3).uppercase(),
                    fontFamily = MonoFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.34f).sp,
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Aircraft side-profile showcase card using bundled transparent PNG profiles + serene Liquid Glass finish.
 */
@Composable
fun AircraftProfileCard(
    aircraft: Aircraft,
    airline: Airline?,
    tailReg: String,
    db: AviationDatabase?,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val assetPath = remember(db, aircraft.code) {
        db?.let { AviationEngine.aircraftAssetPath(it, aircraft.code) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(128.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.08f),
                        Color.Black.copy(alpha = 0.18f)
                    )
                )
            )
            .border(0.85.dp, palette.glassBorder, RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = aircraft.code,
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.09f))
                    .border(0.6.dp, palette.glassBorder, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = tailReg,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = palette.textPrimary
                )
            }
        }

        if (assetPath != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(assetPath)
                    .crossfade(true)
                    .build(),
                contentDescription = aircraft.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.88f)
                    .height(74.dp)
                    .padding(top = 14.dp)
            )
        } else {
            Text(
                text = aircraft.name,
                style = MaterialTheme.typography.titleMedium,
                color = palette.textPrimary,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        Text(
            text = "${aircraft.engines} · ${aircraft.seats} seats",
            style = MaterialTheme.typography.labelSmall,
            color = palette.textSecondary,
            modifier = Modifier.align(Alignment.BottomStart)
        )
    }
}
