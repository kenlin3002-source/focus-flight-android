package com.example.ui.theme

import androidx.compose.ui.unit.dp

/**
 * Seat 31F — Design System Constitution v1.0 Tokens (docs/DESIGN_SYSTEM_V1.md).
 * Strict 4pt spatial grid, 6-tier concentric corner radius scale, and canonical constants.
 */
object DsSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp

    /** Unified horizontal screen safe gutter shared by FocusTopBar, content, and Floating Dock. */
    val screenGutter = 16.dp

    /** Bottom clearance for scrollable screens above the Floating Dock. */
    val dockClearance = 104.dp

    /** Bottom clearance for full-screen cockpit (no dock). */
    val cockpitClearance = 28.dp

    /** Unified max content width on tablets / foldables (including FocusTopBar). */
    val maxContentWidth = 720.dp

    /** Minimum ergonomic touch target size (Android / Apple HIG). */
    val minTouchTarget = 48.dp

    /** Minimum interactive chip height. */
    val minChipHeight = 36.dp
}

/**
 * 6-tier concentric corner radius scale (R_inner = max(R_outer - padding, 10.dp)).
 */
object DsRadius {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 24.dp
    val xl = 28.dp
    val sheet = 32.dp
    val pill = 999.dp
}

/**
 * Canonical seat selection order across Onboarding, Dispatch, and Settings (31F always first).
 */
object DsSeats {
    val canonicalOrder: List<String> = listOf("31F", "01A", "04K", "12A", "24C")
}
