package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.data.OnboardingAirportOption
import com.example.data.OnboardingCountryEntry
import com.example.data.OnboardingGeoCatalog
import com.example.i18n.AppLang
import com.example.i18n.Strings
import com.example.ui.FocusFlightUiState
import com.example.ui.FocusFlightViewModel
import com.example.ui.components.Seat31FLogoMark
import com.example.ui.components.Seat31FWordmark
import com.example.ui.theme.*
import kotlin.math.roundToInt

enum class OnboardingStep(val index: Int) {
    SIGN_IN(0),
    PASSPORT(1),
    CABIN(2)
}

enum class OnboardingPopoverKind {
    NONE,
    COUNTRY,
    AIRPORT
}

private val ONBOARDING_SEAT_CODES = listOf("31F", "12A", "04K", "01A", "24C")

/**
 * Stateful 3-step Seat 31F Check-In Onboarding screen connected to [FocusFlightViewModel].
 * - Never requests POST_NOTIFICATIONS here (deferred to actual flight departure).
 * - Preserves bilingual selection end-to-end via [FocusFlightViewModel.setLanguage].
 * - Previews theme changes live in Step 3 while locking Option C logo & SEAT | 31F peach divider.
 */
@Composable
fun OnboardingScreen(
    ui: FocusFlightUiState,
    vm: FocusFlightViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val db = ui.db
    val catalog = remember(db) {
        if (db != null) OnboardingGeoCatalog.fromDatabase(db) else OnboardingGeoCatalog(emptyList())
    }

    var step by rememberSaveable { mutableStateOf(OnboardingStep.SIGN_IN) }
    var openPopover by rememberSaveable { mutableStateOf(OnboardingPopoverKind.NONE) }
    var popoverQuery by rememberSaveable { mutableStateOf("") }

    val initialPax = remember(ui.account.passengerName) {
        val raw = ui.account.passengerName.trim()
        if (raw.isBlank() || raw.equals("PILOT/FOCUS", ignoreCase = true)) {
            ""
        } else {
            raw.uppercase()
        }
    }
    var passengerName by rememberSaveable { mutableStateOf(initialPax) }

    val initialCountry = remember(catalog, ui.account.homeBase) {
        catalog.countryForAirport(ui.account.homeBase)?.id
            ?: catalog.featuredCountries.firstOrNull()?.id
            ?: "Taiwan"
    }
    var selectedCountryId by rememberSaveable(initialCountry) { mutableStateOf(initialCountry) }

    val initialBase = remember(catalog, selectedCountryId, ui.account.homeBase) {
        val country = catalog.byId[selectedCountryId]
        when {
            country != null && country.airports.any { it.iata == ui.account.homeBase } -> ui.account.homeBase
            country != null && country.airports.isNotEmpty() -> country.airports.first().iata
            else -> ui.account.homeBase.ifBlank { "TPE" }
        }
    }
    var selectedBaseIata by rememberSaveable(initialBase) { mutableStateOf(initialBase) }

    var selectedSeat by rememberSaveable {
        mutableStateOf(ui.account.defaultSeat.ifBlank { "31F" })
    }
    var autoCabinAudio by rememberSaveable { mutableStateOf(ui.account.autoCabinAudio) }
    var chimeEnabled by rememberSaveable { mutableStateOf(ui.account.chimeEnabled) }

    val currentThemeId = remember(ui.account.themeId) { LiquidThemeId.fromId(ui.account.themeId) }

    BackHandler(enabled = openPopover != OnboardingPopoverKind.NONE || step != OnboardingStep.SIGN_IN) {
        if (openPopover != OnboardingPopoverKind.NONE) {
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
        } else {
            step = when (step) {
                OnboardingStep.CABIN -> OnboardingStep.PASSPORT
                OnboardingStep.PASSPORT -> OnboardingStep.SIGN_IN
                OnboardingStep.SIGN_IN -> OnboardingStep.SIGN_IN
            }
        }
    }

    OnboardingFlowContent(
        step = step,
        lang = ui.lang,
        isSignedIn = ui.cloudAuth.isSignedIn,
        isAuthBusy = ui.isOnboardingAuthBusy,
        catalog = catalog,
        passengerName = passengerName,
        selectedCountryId = selectedCountryId,
        selectedBaseIata = selectedBaseIata,
        selectedTheme = currentThemeId,
        selectedSeat = selectedSeat,
        autoCabinAudio = autoCabinAudio,
        chimeEnabled = chimeEnabled,
        openPopover = openPopover,
        popoverQuery = popoverQuery,
        onToggleLang = {
            val nextLang = if (ui.lang == AppLang.ZH_HANT) AppLang.EN else AppLang.ZH_HANT
            vm.setLanguage(nextLang)
        },
        onContinueWithGoogle = {
            vm.signInForOnboarding(context) { suggestedName ->
                if (suggestedName.isNotBlank()) {
                    passengerName = suggestedName
                }
                step = OnboardingStep.PASSPORT
            }
        },
        onContinueAsGuest = {
            step = OnboardingStep.PASSPORT
        },
        onBack = {
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
            step = when (step) {
                OnboardingStep.CABIN -> OnboardingStep.PASSPORT
                OnboardingStep.PASSPORT -> OnboardingStep.SIGN_IN
                OnboardingStep.SIGN_IN -> OnboardingStep.SIGN_IN
            }
        },
        onPassengerNameChange = { raw ->
            passengerName = raw.uppercase().take(28)
        },
        onSelectCountry = { countryId ->
            selectedCountryId = countryId
            val firstApt = catalog.byId[countryId]?.airports?.firstOrNull()?.iata
            if (firstApt != null) {
                selectedBaseIata = firstApt
            }
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
        },
        onSelectAirport = { iata ->
            selectedBaseIata = iata
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
        },
        onOpenPopover = { kind ->
            popoverQuery = ""
            openPopover = kind
        },
        onDismissPopover = {
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
        },
        onPopoverQueryChange = { popoverQuery = it },
        onContinueToCabin = {
            openPopover = OnboardingPopoverKind.NONE
            popoverQuery = ""
            step = OnboardingStep.CABIN
        },
        onSelectTheme = { theme ->
            vm.setTheme(theme.id)
        },
        onSelectSeat = { seat ->
            selectedSeat = seat
        },
        onAutoCabinAudioChange = { autoCabinAudio = it },
        onChimeEnabledChange = { chimeEnabled = it },
        onCompleteOnboarding = {
            vm.completeOnboarding(
                passengerName = passengerName.ifBlank { "PILOT/31F" },
                homeBaseIata = selectedBaseIata,
                themeId = currentThemeId.id,
                defaultSeat = selectedSeat,
                autoCabinAudio = autoCabinAudio,
                chimeEnabled = chimeEnabled,
                language = ui.lang
            )
        },
        modifier = modifier
    )
}

/**
 * Pure stateless UI for the 3-step Seat 31F Onboarding flow.
 * Used directly by both [OnboardingScreen] and Compose `@Preview` gallery in [FocusFlightPreviews.kt].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnboardingFlowContent(
    step: OnboardingStep,
    lang: AppLang,
    isSignedIn: Boolean,
    isAuthBusy: Boolean,
    catalog: OnboardingGeoCatalog,
    passengerName: String,
    selectedCountryId: String,
    selectedBaseIata: String,
    selectedTheme: LiquidThemeId,
    selectedSeat: String,
    autoCabinAudio: Boolean,
    chimeEnabled: Boolean,
    openPopover: OnboardingPopoverKind = OnboardingPopoverKind.NONE,
    popoverQuery: String = "",
    onToggleLang: () -> Unit = {},
    onContinueWithGoogle: () -> Unit = {},
    onContinueAsGuest: () -> Unit = {},
    onBack: () -> Unit = {},
    onPassengerNameChange: (String) -> Unit = {},
    onSelectCountry: (String) -> Unit = {},
    onSelectAirport: (String) -> Unit = {},
    onOpenPopover: (OnboardingPopoverKind) -> Unit = {},
    onDismissPopover: () -> Unit = {},
    onPopoverQueryChange: (String) -> Unit = {},
    onContinueToCabin: () -> Unit = {},
    onSelectTheme: (LiquidThemeId) -> Unit = {},
    onSelectSeat: (String) -> Unit = {},
    onAutoCabinAudioChange: (Boolean) -> Unit = {},
    onChimeEnabledChange: (Boolean) -> Unit = {},
    onCompleteOnboarding: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .testTag("onboarding_root")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .align(Alignment.TopCenter)
        ) {
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState.index >= initialState.index
                    val slideIn = slideInHorizontally(tween(240)) { w -> if (forward) w / 6 else -w / 6 }
                    val slideOut = slideOutHorizontally(tween(180)) { w -> if (forward) -w / 8 else w / 8 }
                    (fadeIn(tween(220)) + slideIn) togetherWith (fadeOut(tween(150)) + slideOut)
                },
                label = "onboardingStepTransition"
            ) { currentStep ->
                when (currentStep) {
                    OnboardingStep.SIGN_IN -> OnboardingStep1SignIn(
                        lang = lang,
                        isAuthBusy = isAuthBusy,
                        onToggleLang = onToggleLang,
                        onContinueWithGoogle = onContinueWithGoogle,
                        onContinueAsGuest = onContinueAsGuest
                    )

                    OnboardingStep.PASSPORT -> OnboardingStep2Passport(
                        lang = lang,
                        isSignedIn = isSignedIn,
                        catalog = catalog,
                        passengerName = passengerName,
                        selectedCountryId = selectedCountryId,
                        selectedBaseIata = selectedBaseIata,
                        selectedSeat = selectedSeat,
                        openPopover = openPopover,
                        popoverQuery = popoverQuery,
                        onBack = onBack,
                        onToggleLang = onToggleLang,
                        onPassengerNameChange = onPassengerNameChange,
                        onSelectCountry = onSelectCountry,
                        onSelectAirport = onSelectAirport,
                        onOpenPopover = onOpenPopover,
                        onDismissPopover = onDismissPopover,
                        onPopoverQueryChange = onPopoverQueryChange,
                        onContinue = onContinueToCabin
                    )

                    OnboardingStep.CABIN -> OnboardingStep3Cabin(
                        lang = lang,
                        selectedTheme = selectedTheme,
                        selectedSeat = selectedSeat,
                        autoCabinAudio = autoCabinAudio,
                        chimeEnabled = chimeEnabled,
                        onBack = onBack,
                        onToggleLang = onToggleLang,
                        onSelectTheme = onSelectTheme,
                        onSelectSeat = onSelectSeat,
                        onAutoCabinAudioChange = onAutoCabinAudioChange,
                        onChimeEnabledChange = onChimeEnabledChange,
                        onBoard = onCompleteOnboarding
                    )
                }
            }
        }
    }
}

// =============================================================================
// Step 1 · Sign-In First (Fixed Brand Colors, Zero Filler)
// =============================================================================

@Composable
private fun OnboardingStep1SignIn(
    lang: AppLang,
    isAuthBusy: Boolean,
    onToggleLang: () -> Unit,
    onContinueWithGoogle: () -> Unit,
    onContinueAsGuest: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val slogan = Strings.t(lang, "onboarding.slogan")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("onboarding_step_1"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top row: restrained language toggle capsule on the right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 32.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OnboardingLangPill(
                label = Strings.t(lang, "onboarding.langToggleFull"),
                onClick = onToggleLang,
                modifier = Modifier.testTag("onboarding_lang_toggle")
            )
        }

        // Center brand hero: fixed-brand-color Option C logo + Barlow SEAT | 31F
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Seat31FLogoMark(
                size = if (palette.isDark) 82.dp else 84.dp,
                showTile = !palette.isDark
            )
            Spacer(Modifier.height(16.dp))
            Seat31FWordmark(
                fontSize = 24.sp,
                inkColor = palette.textPrimary
            )
            if (slogan.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = slogan,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }

        // Bottom actions
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Primary Google Sign-In warm-white capsule
            val googleBg = if (palette.isDark) Color(0xFFFAF7F4) else Color(0xFFFFFFFF)
            val googleInk = Color(0xFF121419)
            val googleShadowMod = if (!palette.isDark) {
                Modifier.shadow(
                    elevation = 8.dp,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.12f),
                    spotColor = Color.Black.copy(alpha = 0.14f)
                )
            } else {
                Modifier
            }
            val googleBorderMod = if (!palette.isDark) {
                Modifier.border(0.85.dp, Color.Black.copy(alpha = 0.08f), CircleShape)
            } else {
                Modifier
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .then(googleShadowMod)
                    .clip(CircleShape)
                    .background(googleBg)
                    .then(googleBorderMod)
                    .iosPressClickable(enabled = !isAuthBusy, onClick = onContinueWithGoogle)
                    .testTag("onboarding_google_btn"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isAuthBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = googleInk
                    )
                } else {
                    GoogleGMark(modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = Strings.t(lang, "onboarding.step1.google"),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = googleInk,
                    maxLines = 1
                )
            }

            // Secondary Guest minimal translucent border capsule
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(CircleShape)
                    .background(
                        if (palette.isDark) Color(0xFFFAF7F4).copy(alpha = 0.04f)
                        else palette.tonalFill
                    )
                    .border(
                        width = 1.dp,
                        color = if (palette.isDark) Color(0xFFFAF7F4).copy(alpha = 0.12f)
                        else palette.glassBorder,
                        shape = CircleShape
                    )
                    .iosPressClickable(enabled = !isAuthBusy, onClick = onContinueAsGuest)
                    .testTag("onboarding_guest_btn"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = Strings.t(lang, "onboarding.step1.guest"),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = palette.textPrimary.copy(alpha = 0.82f),
                    maxLines = 1
                )
            }

            Spacer(Modifier.height(2.dp))
            Text(
                text = Strings.t(lang, "onboarding.step1.note"),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.06.em,
                    fontWeight = FontWeight.Normal
                ),
                color = palette.textPrimary.copy(alpha = 0.34f),
                maxLines = 1
            )
        }
    }
}

// =============================================================================
// Step 2 · Flight Passport (Live Card, Top 8 Countries + Floating iOS Popovers)
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingStep2Passport(
    lang: AppLang,
    isSignedIn: Boolean,
    catalog: OnboardingGeoCatalog,
    passengerName: String,
    selectedCountryId: String,
    selectedBaseIata: String,
    selectedSeat: String,
    openPopover: OnboardingPopoverKind,
    popoverQuery: String,
    onBack: () -> Unit,
    onToggleLang: () -> Unit,
    onPassengerNameChange: (String) -> Unit,
    onSelectCountry: (String) -> Unit,
    onSelectAirport: (String) -> Unit,
    onOpenPopover: (OnboardingPopoverKind) -> Unit,
    onDismissPopover: () -> Unit,
    onPopoverQueryChange: (String) -> Unit,
    onContinue: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current

    val selectedCountry = remember(catalog, selectedCountryId) {
        catalog.byId[selectedCountryId] ?: catalog.featuredCountries.firstOrNull()
    }
    val selectedAirport = remember(selectedCountry, selectedBaseIata) {
        selectedCountry?.airports?.firstOrNull { it.iata.equals(selectedBaseIata, ignoreCase = true) }
            ?: selectedCountry?.airports?.firstOrNull()
    }
    val featuredCountries = remember(catalog, selectedCountryId) {
        catalog.featuredWithSelection(selectedCountryId)
    }
    val visibleAirports = remember(catalog, selectedCountry, selectedBaseIata) {
        if (selectedCountry != null) {
            catalog.visibleAirportsForCountry(selectedCountry, selectedBaseIata)
        } else {
            emptyList()
        }
    }

    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var rootOriginY by remember { mutableFloatStateOf(0f) }
    var countryMoreBottomY by remember { mutableFloatStateOf(0f) }
    var airportMoreTopY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootSize = coords.size
                rootOriginY = coords.positionInRoot().y
            }
            .testTag("onboarding_step_2")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 14.dp)
        ) {
            OnboardingStepTopBar(
                activeStepIndex = 1,
                lang = lang,
                onBack = onBack,
                onToggleLang = onToggleLang
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                Spacer(Modifier.height(14.dp))
                OnboardingH1Header(
                    kicker = Strings.t(lang, "onboarding.step2.kicker"),
                    title = Strings.t(lang, "onboarding.step2.title")
                )

                Spacer(Modifier.height(14.dp))

                // Live Mini Passport Card (SEAT 31F badge strictly locked, location truncates cleanly)
                LiveMiniPassportCard(
                    iata = selectedAirport?.iata ?: selectedBaseIata.ifBlank { "TPE" },
                    subtitle = if (selectedAirport != null && selectedCountry != null) {
                        OnboardingGeoCatalog.formatPassportSubtitle(selectedAirport, selectedCountry, lang)
                    } else {
                        selectedBaseIata
                    },
                    seat = selectedSeat,
                    passengerName = passengerName.ifBlank { "PILOT/31F" },
                    isSignedIn = isSignedIn
                )

                // Passenger Name input
                OnboardingFieldLabel(Strings.t(lang, "onboarding.step2.passenger"))
                OnboardingMonoTextField(
                    value = passengerName,
                    onValueChange = onPassengerNameChange,
                    placeholder = "PILOT/31F",
                    onDone = { focusManager.clearFocus() },
                    modifier = Modifier.testTag("onboarding_pax_input")
                )

                // Country / Region chips (Top 8 pure official names + dashed More ▾)
                OnboardingFieldLabel(Strings.t(lang, "onboarding.step2.country"))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    featuredCountries.forEach { country ->
                        val isSelected = country.id == selectedCountry?.id
                        OnboardingSelectableChip(
                            label = country.displayName(lang),
                            selected = isSelected,
                            mono = false,
                            onClick = { onSelectCountry(country.id) },
                            modifier = Modifier.testTag("onboarding_country_${country.iso.ifBlank { country.id }}")
                        )
                    }
                    OnboardingDashedMoreChip(
                        label = Strings.t(lang, "onboarding.step2.more"),
                        onClick = {
                            focusManager.clearFocus()
                            onOpenPopover(OnboardingPopoverKind.COUNTRY)
                        },
                        modifier = Modifier
                            .onGloballyPositioned { coords ->
                                val bottomInRoot = coords.positionInRoot().y + coords.size.height
                                countryMoreBottomY = (bottomInRoot - rootOriginY).coerceAtLeast(0f)
                            }
                            .testTag("onboarding_country_more_btn")
                    )
                }

                // Home Base chips (Top 6 pure 3-letter mono IATA + conditional More ▾ when > 6)
                OnboardingFieldLabel(Strings.t(lang, "onboarding.step2.homeBase"))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    visibleAirports.forEach { apt ->
                        val isSelected = apt.iata.equals(selectedAirport?.iata, ignoreCase = true)
                        OnboardingSelectableChip(
                            label = apt.iata,
                            selected = isSelected,
                            mono = true,
                            onClick = { onSelectAirport(apt.iata) },
                            modifier = Modifier.testTag("onboarding_airport_${apt.iata}")
                        )
                    }
                    if (selectedCountry?.hasMoreAirports == true) {
                        OnboardingDashedMoreChip(
                            label = Strings.t(lang, "onboarding.step2.more"),
                            onClick = {
                                focusManager.clearFocus()
                                onOpenPopover(OnboardingPopoverKind.AIRPORT)
                            },
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    airportMoreTopY = (coords.positionInRoot().y - rootOriginY).coerceAtLeast(0f)
                                }
                                .testTag("onboarding_airport_more_btn")
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
            }

            Spacer(Modifier.height(8.dp))
            OnboardingPrimaryButton(
                text = Strings.t(lang, "onboarding.step2.next"),
                onClick = onContinue,
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .testTag("onboarding_step2_next_btn")
            )
        }

        // Narrow Floating iOS UIMenu Popover (Zero scrollbar, right-aligned, dismisses on outside tap)
        val popoverVisible = openPopover != OnboardingPopoverKind.NONE
        AnimatedVisibility(
            visible = popoverVisible,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(130)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (palette.isDark) 0.28f else 0.14f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismissPopover
                    )
                    .testTag("onboarding_popover_backdrop")
            )
        }

        AnimatedVisibility(
            visible = popoverVisible,
            enter = fadeIn(tween(160)) + scaleIn(
                initialScale = 0.92f,
                transformOrigin = if (openPopover == OnboardingPopoverKind.AIRPORT) {
                    TransformOrigin(1f, 1f)
                } else {
                    TransformOrigin(1f, 0f)
                },
                animationSpec = tween(170)
            ),
            exit = fadeOut(tween(120)) + scaleOut(
                targetScale = 0.94f,
                transformOrigin = if (openPopover == OnboardingPopoverKind.AIRPORT) {
                    TransformOrigin(1f, 1f)
                } else {
                    TransformOrigin(1f, 0f)
                },
                animationSpec = tween(120)
            ),
            modifier = Modifier.fillMaxSize()
        ) {
            val maxPopoverHeightDp = 264.dp
            val maxPopoverHeightPx = with(density) { maxPopoverHeightDp.toPx() }
            val gapPx = with(density) { 8.dp.toPx() }
            val safeTopPx = with(density) { 56.dp.toPx() }
            val safeBottomMarginPx = with(density) { 82.dp.toPx() }

            val yOffsetPx = if (rootSize.height > 0) {
                val maxAllowedY = (rootSize.height - maxPopoverHeightPx - safeBottomMarginPx).coerceAtLeast(safeTopPx)
                when (openPopover) {
                    OnboardingPopoverKind.COUNTRY -> {
                        val anchor = if (countryMoreBottomY > 0f) countryMoreBottomY + gapPx else rootSize.height * 0.48f
                        anchor.coerceIn(safeTopPx, maxAllowedY)
                    }

                    OnboardingPopoverKind.AIRPORT -> {
                        val anchorAbove = if (airportMoreTopY > 0f) {
                            airportMoreTopY - maxPopoverHeightPx - gapPx
                        } else {
                            maxAllowedY
                        }
                        anchorAbove.coerceIn(safeTopPx, maxAllowedY)
                    }

                    OnboardingPopoverKind.NONE -> safeTopPx
                }
            } else {
                with(density) { 260.dp.toPx() }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 24.dp),
                contentAlignment = Alignment.TopEnd
            ) {
                NarrowIosFloatingPopover(
                    kind = openPopover,
                    lang = lang,
                    catalog = catalog,
                    selectedCountry = selectedCountry,
                    selectedBaseIata = selectedBaseIata,
                    query = popoverQuery,
                    onQueryChange = onPopoverQueryChange,
                    onSelectCountry = onSelectCountry,
                    onSelectAirport = onSelectAirport,
                    modifier = Modifier
                        .offset { IntOffset(0, yOffsetPx.roundToInt()) }
                        .width(232.dp)
                        .heightIn(max = maxPopoverHeightDp)
                )
            }
        }
    }
}

@Composable
private fun LiveMiniPassportCard(
    iata: String,
    subtitle: String,
    seat: String,
    passengerName: String,
    isSignedIn: Boolean
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(18.dp)
    val shadowMod = if (!palette.isDark) {
        Modifier.shadow(
            elevation = 6.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.08f),
            spotColor = Color.Black.copy(alpha = 0.10f)
        )
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(shadowMod)
            .clip(shape)
            .background(if (palette.isDark) palette.glassSurface else palette.glassElevated)
            .border(0.85.dp, palette.glassBorder, shape)
            .padding(horizontal = 15.dp, vertical = 13.dp)
            .testTag("onboarding_passport_card"),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // Top micro-row: SEAT 31F | CLOUD or LOCAL
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SEAT 31F",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.10.em
                ),
                color = palette.textMuted
            )
            Text(
                text = if (isSignedIn) "CLOUD" else "LOCAL",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontSize = 9.5.sp,
                    letterSpacing = 0.10.em
                ),
                color = if (isSignedIn) palette.semanticGreen else palette.textMuted
            )
        }

        // Main row: Left IATA + single-line ellipsized city·country (weight 1f) | Right locked SEAT pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = iata.uppercase(),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontFamily = MonoFont,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.02).em
                    ),
                    color = palette.textPrimary,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("onboarding_passport_subtitle")
                )
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = if (palette.isDark) 0.16f else 0.13f))
                    .padding(horizontal = 10.dp, vertical = 4.5.dp)
                    .testTag("onboarding_passport_seat_badge"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "SEAT ${seat.uppercase()}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = MonoFont,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.04.em
                    ),
                    color = palette.accent,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        // Dashed boarding-pass perforation divider
        val dashColor = palette.divider
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
        ) {
            drawLine(
                color = dashColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
            )
        }

        // Bottom PAX row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "PAX",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontSize = 10.sp,
                    letterSpacing = 0.06.em
                ),
                color = palette.textMuted
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = passengerName.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFont,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.04.em
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("onboarding_passport_pax")
            )
        }
    }
}

@Composable
private fun NarrowIosFloatingPopover(
    kind: OnboardingPopoverKind,
    lang: AppLang,
    catalog: OnboardingGeoCatalog,
    selectedCountry: OnboardingCountryEntry?,
    selectedBaseIata: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectCountry: (String) -> Unit,
    onSelectAirport: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(17.dp)

    val enCountries = remember(catalog, query, kind, lang) {
        if (kind == OnboardingPopoverKind.COUNTRY && lang == AppLang.EN) {
            catalog.countriesSortedEn(query)
        } else {
            emptyList()
        }
    }
    val zhSections = remember(catalog, query, kind, lang) {
        if (kind == OnboardingPopoverKind.COUNTRY && lang == AppLang.ZH_HANT) {
            catalog.countriesGroupedZh(query)
        } else {
            emptyList()
        }
    }
    val airportResults = remember(catalog, selectedCountry, query, kind) {
        if (kind == OnboardingPopoverKind.AIRPORT && selectedCountry != null) {
            catalog.filterAirports(selectedCountry, query)
        } else {
            emptyList()
        }
    }

    val searchPlaceholder = when (kind) {
        OnboardingPopoverKind.COUNTRY -> Strings.t(
            lang,
            "onboarding.step2.searchCountry",
            mapOf("count" to catalog.countries.size.coerceAtLeast(260))
        )

        OnboardingPopoverKind.AIRPORT -> Strings.t(lang, "onboarding.step2.searchAirport")
        OnboardingPopoverKind.NONE -> ""
    }

    Column(
        modifier = modifier
            .shadow(
                elevation = if (palette.isDark) 22.dp else 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.65f else 0.18f),
                spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.72f else 0.22f)
            )
            .clip(shape)
            .background(palette.sheetBg.copy(alpha = if (palette.isDark) 0.96f else 0.98f))
            .border(
                width = 0.9.dp,
                brush = Brush.verticalGradient(
                    listOf(palette.glassRimStart, palette.glassBorder)
                ),
                shape = shape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {} // Consume taps inside popover so backdrop doesn't close it
            )
            .padding(8.dp)
            .testTag("onboarding_ios_popover"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Compact search input
        var searchFocused by remember { mutableStateOf(false) }
        val searchBorder by animateColorAsState(
            targetValue = if (searchFocused) palette.accent.copy(alpha = 0.65f) else palette.glassBorder,
            label = "popoverSearchBorder"
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(if (palette.isDark) Color.Black.copy(alpha = 0.34f) else palette.tonalFill)
                .border(0.8.dp, searchBorder, RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = searchPlaceholder,
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                    color = palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = InterFontFamily,
                    fontSize = 11.5.sp,
                    color = palette.textPrimary
                ),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { searchFocused = it.isFocused }
                    .testTag("onboarding_popover_search")
            )
        }

        // Pure-swipe LazyColumn with ZERO scrollbar indicator
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            when (kind) {
                OnboardingPopoverKind.COUNTRY -> {
                    if (lang == AppLang.EN) {
                        if (enCountries.isEmpty()) {
                            item(key = "empty_en") {
                                PopoverHintRow(Strings.t(lang, "onboarding.step2.noMatch"))
                            }
                        } else {
                            items(enCountries, key = { it.id }) { country ->
                                PopoverCountryRow(
                                    label = country.displayName(lang),
                                    selected = country.id == selectedCountry?.id,
                                    onClick = { onSelectCountry(country.id) }
                                )
                            }
                            if (query.isBlank() && catalog.countries.size > OnboardingGeoCatalog.TOP_COUNTRY_LIMIT) {
                                item(key = "top100_hint_en") {
                                    PopoverHintRow(
                                        Strings.t(
                                            lang,
                                            "onboarding.step2.top100Hint",
                                            mapOf("count" to catalog.countries.size)
                                        )
                                    )
                                }
                            }
                        }
                    } else {
                        if (zhSections.isEmpty()) {
                            item(key = "empty_zh") {
                                PopoverHintRow(Strings.t(lang, "onboarding.step2.noMatch"))
                            }
                        } else {
                            zhSections.forEach { section ->
                                item(key = "hdr_${section.regionLabel}") {
                                    Text(
                                        text = section.regionLabel,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = MonoFont,
                                            fontSize = 9.sp,
                                            letterSpacing = 0.12.em
                                        ),
                                        color = palette.textMuted,
                                        modifier = Modifier.padding(start = 9.dp, top = 7.dp, bottom = 3.dp)
                                    )
                                }
                                items(section.countries, key = { it.id }) { country ->
                                    PopoverCountryRow(
                                        label = country.displayName(lang),
                                        selected = country.id == selectedCountry?.id,
                                        onClick = { onSelectCountry(country.id) }
                                    )
                                }
                            }
                            if (query.isBlank() && catalog.countries.size > OnboardingGeoCatalog.TOP_COUNTRY_LIMIT) {
                                item(key = "top100_hint_zh") {
                                    PopoverHintRow(
                                        Strings.t(
                                            lang,
                                            "onboarding.step2.top100Hint",
                                            mapOf("count" to catalog.countries.size)
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                OnboardingPopoverKind.AIRPORT -> {
                    if (airportResults.isEmpty()) {
                        item(key = "empty_apt") {
                            PopoverHintRow(Strings.t(lang, "onboarding.step2.noMatch"))
                        }
                    } else {
                        items(airportResults, key = { it.iata }) { apt ->
                            PopoverAirportRow(
                                airport = apt,
                                lang = lang,
                                selected = apt.iata.equals(selectedBaseIata, ignoreCase = true),
                                onClick = { onSelectAirport(apt.iata) }
                            )
                        }
                        val total = selectedCountry?.totalAirports ?: 0
                        if (query.isBlank() && total > 0) {
                            item(key = "apt_total_hint") {
                                PopoverHintRow(
                                    Strings.t(
                                        lang,
                                        "onboarding.step2.airportTotalHint",
                                        mapOf("count" to total)
                                    )
                                )
                            }
                        }
                    }
                }

                OnboardingPopoverKind.NONE -> Unit
            }
        }
    }
}

@Composable
private fun PopoverCountryRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val bg = if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.12f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = if (selected) palette.accent else palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun PopoverAirportRow(
    airport: OnboardingAirportOption,
    lang: AppLang,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    val bg = if (selected) palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.12f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                text = airport.iata,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = MonoFont,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = if (selected) palette.accent else palette.textPrimary,
                maxLines = 1
            )
            Text(
                text = airport.displayCity(lang),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selected) {
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

@Composable
private fun PopoverHintRow(text: String) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFont,
                fontSize = 9.5.sp
            ),
            color = palette.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =============================================================================
// Step 3 · Cabin Setup (4 Live Themes, Preferred Seat, Minimal Audio Toggles)
// =============================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingStep3Cabin(
    lang: AppLang,
    selectedTheme: LiquidThemeId,
    selectedSeat: String,
    autoCabinAudio: Boolean,
    chimeEnabled: Boolean,
    onBack: () -> Unit,
    onToggleLang: () -> Unit,
    onSelectTheme: (LiquidThemeId) -> Unit,
    onSelectSeat: (String) -> Unit,
    onAutoCabinAudioChange: (Boolean) -> Unit,
    onChimeEnabledChange: (Boolean) -> Unit,
    onBoard: () -> Unit
) {
    val palette = LocalLiquidPalette.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 14.dp)
            .testTag("onboarding_step_3")
    ) {
        OnboardingStepTopBar(
            activeStepIndex = 2,
            lang = lang,
            onBack = onBack,
            onToggleLang = onToggleLang
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(Modifier.height(14.dp))
            OnboardingH1Header(
                kicker = Strings.t(lang, "onboarding.step3.kicker"),
                title = Strings.t(lang, "onboarding.step3.title")
            )

            // 2×2 Live Theme Grid
            OnboardingFieldLabel(Strings.t(lang, "onboarding.step3.theme"))
            val themeEntries = listOf(
                LiquidThemeId.NOIR to Strings.t(lang, "theme.noir"),
                LiquidThemeId.HORIZON to Strings.t(lang, "theme.horizon"),
                LiquidThemeId.TITANIUM to Strings.t(lang, "theme.titanium"),
                LiquidThemeId.BLUE_HOUR to Strings.t(lang, "theme.blue_hour")
            )
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                themeEntries.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        row.forEach { (themeId, label) ->
                            val themePal = LiquidPalettes.of(themeId, palette.isDark)
                            val isSelected = themeId == selectedTheme
                            OnboardingThemeCard(
                                label = label,
                                themePal = themePal,
                                selected = isSelected,
                                onClick = { onSelectTheme(themeId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("onboarding_theme_${themeId.id}")
                            )
                        }
                    }
                }
            }

            // Preferred Seat chips (31F default highlighted)
            OnboardingFieldLabel(Strings.t(lang, "onboarding.step3.seat"))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ONBOARDING_SEAT_CODES.forEach { code ->
                    OnboardingSelectableChip(
                        label = Strings.t(lang, "onboarding.seat.$code"),
                        selected = selectedSeat.equals(code, ignoreCase = true),
                        mono = false,
                        onClick = { onSelectSeat(code) },
                        modifier = Modifier.testTag("onboarding_seat_$code")
                    )
                }
            }

            // Minimal Audio Toggles (zero explanatory filler)
            OnboardingFieldLabel(Strings.t(lang, "onboarding.step3.audio"))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OnboardingAudioToggleRow(
                    title = Strings.t(lang, "onboarding.step3.cabinAudio"),
                    checked = autoCabinAudio,
                    onCheckedChange = onAutoCabinAudioChange,
                    modifier = Modifier.testTag("onboarding_toggle_audio")
                )
                OnboardingAudioToggleRow(
                    title = Strings.t(lang, "onboarding.step3.chime"),
                    checked = chimeEnabled,
                    onCheckedChange = onChimeEnabledChange,
                    modifier = Modifier.testTag("onboarding_toggle_chime")
                )
            }

            Spacer(Modifier.height(20.dp))
        }

        Spacer(Modifier.height(8.dp))
        OnboardingPrimaryButton(
            text = Strings.t(lang, "onboarding.step3.board", mapOf("seat" to selectedSeat.uppercase())),
            onClick = onBoard,
            modifier = Modifier
                .padding(bottom = 10.dp)
                .testTag("onboarding_complete_btn")
        )
    }
}

// =============================================================================
// Shared Minimal Onboarding Primitives
// =============================================================================

@Composable
private fun OnboardingStepTopBar(
    activeStepIndex: Int,
    lang: AppLang,
    onBack: () -> Unit,
    onToggleLang: () -> Unit
) {
    val palette = LocalLiquidPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = Strings.t(lang, "onboarding.back"),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            ),
            color = palette.textSecondary,
            modifier = Modifier
                .clip(CircleShape)
                .iosPressClickable(onClick = onBack)
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag("onboarding_back_btn")
        )

        // Minimal 3-dot progress indicator (active step elongates into capsule)
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(3) { idx ->
                val isActive = idx == activeStepIndex
                val width by animateDpAsState(
                    targetValue = if (isActive) 22.dp else 6.dp,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "onboardingDotW$idx"
                )
                val color by animateColorAsState(
                    targetValue = if (isActive) palette.accent else palette.textPrimary.copy(alpha = 0.20f),
                    label = "onboardingDotC$idx"
                )
                Box(
                    modifier = Modifier
                        .height(4.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(color)
                )
            }
        }

        OnboardingLangPill(
            label = Strings.t(lang, "onboarding.langToggleShort"),
            onClick = onToggleLang,
            modifier = Modifier.testTag("onboarding_lang_toggle")
        )
    }
}

@Composable
private fun OnboardingLangPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(palette.tonalFill)
            .border(0.85.dp, palette.glassBorder, CircleShape)
            .iosPressClickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFont,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.04.em
            ),
            color = palette.textPrimary.copy(alpha = 0.84f),
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingH1Header(
    kicker: String,
    title: String
) {
    val palette = LocalLiquidPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = kicker.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = MonoFont,
                fontSize = 10.sp,
                letterSpacing = 0.16.em,
                fontWeight = FontWeight.Medium
            ),
            color = palette.textPrimary.copy(alpha = 0.52f),
            maxLines = 1
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontFamily = InterFontFamily,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.02).em
            ),
            color = palette.textPrimary,
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingFieldLabel(text: String) {
    val palette = LocalLiquidPalette.current
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(
            fontFamily = MonoFont,
            fontSize = 10.sp,
            letterSpacing = 0.10.em,
            fontWeight = FontWeight.Medium
        ),
        color = palette.textMuted,
        maxLines = 1,
        modifier = Modifier.padding(top = 15.dp, bottom = 7.dp)
    )
}

@Composable
private fun OnboardingMonoTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    var focused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (focused) palette.accent.copy(alpha = 0.72f) else palette.glassBorder,
        label = "onboardingInputBorder"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (palette.isDark) Color.Black.copy(alpha = 0.28f) else palette.glassInput)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = MonoFont,
                    fontSize = 12.5.sp
                ),
                color = palette.textMuted
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                fontFamily = MonoFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = palette.textPrimary
            ),
            cursorBrush = SolidColor(palette.accent),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { onDone() }),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
        )
    }
}

@Composable
private fun OnboardingSelectableChip(
    label: String,
    selected: Boolean,
    mono: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val bg by animateColorAsState(
        targetValue = if (selected) {
            palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.12f)
        } else {
            palette.tonalFill
        },
        label = "obChipBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.glassBorder,
        label = "obChipBorder"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) palette.accent else palette.textPrimary.copy(alpha = 0.84f),
        label = "obChipText"
    )

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .iosPressClickable(scaleDown = 0.96f, onClick = onClick)
            .padding(
                horizontal = if (mono) 13.dp else 11.dp,
                vertical = 6.5.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (mono) {
                MaterialTheme.typography.labelMedium.copy(
                    fontFamily = MonoFont,
                    fontSize = 12.sp,
                    letterSpacing = 0.05.em,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                )
            } else {
                MaterialTheme.typography.labelMedium.copy(
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            },
            color = textColor,
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingDashedMoreChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val strokeColor = palette.textSecondary.copy(alpha = if (palette.isDark) 0.34f else 0.40f)
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(palette.tonalFill.copy(alpha = if (palette.isDark) 0.65f else 0.75f))
            .drawBehind {
                val strokePx = 1.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                    style = Stroke(
                        width = strokePx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)
                    )
                )
            }
            .iosPressClickable(scaleDown = 0.96f, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = InterFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            ),
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingThemeCard(
    label: String,
    themePal: LiquidGlassPalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(16.dp)
    val bg by animateColorAsState(
        targetValue = if (selected) {
            themePal.accent.copy(alpha = if (palette.isDark) 0.14f else 0.11f)
        } else {
            palette.tonalFill
        },
        label = "obThemeBg"
    )
    val border by animateColorAsState(
        targetValue = if (selected) themePal.accent else palette.glassBorder,
        label = "obThemeBorder"
    )

    Row(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .iosPressClickable(scaleDown = 0.97f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(themePal.swatchColors))
                .border(
                    width = 1.dp,
                    color = if (palette.isDark) Color.White.copy(alpha = 0.26f) else Color.Black.copy(alpha = 0.14f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OnboardingAudioToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    val shape = RoundedCornerShape(15.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.tonalFill)
            .border(0.85.dp, palette.glassBorder, shape)
            .clickable { onCheckedChange(!checked) }
            .padding(start = 15.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            ),
            color = palette.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        IosToggleSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalLiquidPalette.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(palette.accent)
            .iosPressClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = palette.accentOnFill,
            maxLines = 1
        )
    }
}

/**
 * Crisp multicolor Google "G" mark rendered directly via Canvas so Step 1 needs zero external bitmap assets.
 */
@Composable
private fun GoogleGMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.21f
        val pad = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(pad, pad)

        // Red (top-left to top-right)
        drawArc(
            color = Color(0xFFEA4335),
            startAngle = -145f,
            sweepAngle = 105f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Yellow (left)
        drawArc(
            color = Color(0xFFFBBC05),
            startAngle = 145f,
            sweepAngle = 70f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Green (bottom)
        drawArc(
            color = Color(0xFF34A853),
            startAngle = 45f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        // Blue (right arc + horizontal bar)
        drawArc(
            color = Color(0xFF4285F4),
            startAngle = -6f,
            sweepAngle = 55f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.52f, size.height * 0.5f),
            end = Offset(size.width - pad * 0.35f, size.height * 0.5f),
            strokeWidth = stroke,
            cap = StrokeCap.Butt
        )
    }
}
