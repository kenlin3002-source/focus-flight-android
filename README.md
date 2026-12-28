# Seat 31F — Native Android App (Kotlin + Jetpack Compose)

A real-time 1:1 aviation focus timer and flight logbook by **ENTING STUDIO**, built for Android in an **iOS 26 Liquid Glass** aesthetic (`v1.0.0-rc1`, formerly *Focus Flight*).

## Highlights
- **Seat 31F Brand & Native Launch Experience**: Option C minimalist cabin-window vector icon (`#FAF7F4` + locked signature peach `#F2AD84` on `#0D0F14`), `SEAT | 31F` Barlow wordmark, Android 12+ seamless `#0D0F14` Splash, and pure-GPU `graphicsLayer` 60fps hero flight transition into the collapsible top bar.
- **Liquid Glass UI & 4 Dual-Mode Themes**: Handcrafted Dark, Light, and System-adaptive themes across **31F Noir (default)**, **Horizon**, **Titanium**, and **Blue Hour**, with locked brand peach accent, frosted floating dock, Bento analytics cards, monochrome focus-tag iconography, and a frosted Enting Studio About modal.
- **100% Offline Aviation Engine**: 5,467 airports, 597 airlines, 58,666 real routes, 1,992 VOR/DME navaids, **55 aircraft models** (36 Commercial + 9 Private Charter + 10 Military), 26+ published ATS/Oceanic/High-Terrain airways, and Natural Earth coastlines bundled locally.
- **Three Operation Modes & Dual-Track Ground-Stop Rest**:
  - **Commercial Airline**: Real scheduled routes, direct & 1-/2-stop itineraries, metro sibling airports, active fleet matching, and jet-stream directional airways.
  - **Private Charter**: Unrestricted point-to-point routing across all 5,467 airports with runway gating and automatic Tech Stop refueling.
  - **Air Force**: High-terrain corridors, physical destination routing, authentic CAP / Island Patrol missions, and AAR refueling.
  - **Cockpit & Rest**: Unified-height electronic boarding pass, 1:1 `ForegroundService` background timer, native `AudioTrack` cabin ambience & HI-LO chime, runway-aware emergency diversion, and dual-track landing ground-stop rest (stay onboard counting focus vs. step off to rest with refueling countdown).
- **Hybrid Storage (Offline-First + Optional Google Cloud Sync)**:
  - Works immediately with zero login using local Room v2 + DataStore storage and Schema v2 JSON export/import via Android Storage Access Framework.
  - Optional Google Sign-In (`CredentialManager`) unlocks bidirectional Firebase Firestore sync with deletion tombstones and local theme preservation.
- **Logbook Analytics & 3D Globe**: Period breakdown (`Week / Month / Year / All`), KPIs, rhythm/donut/0–100 focus score trend charts, Boarding Pass Wallet, Visited Airports, and interactive 3D orthographic globe.
- **Bilingual**: Runtime toggle between Traditional Chinese (`繁體中文`) and English (`English`).

## Tech Stack & Build Verification
- **Stack**: Kotlin 2.4.21, Jetpack Compose, Material 3, Room v2, DataStore, Firebase Auth & Firestore (optional), R8 shrinking + Baseline Profile, AGP 9.1.1, Gradle 9.3.1, JDK 21 (`minSdk 26`, `compileSdk/targetSdk 36`).
- **Automated Testing & CI**: 119 automated JVM & Robolectric real-dataset unit tests covering `AviationEngine`, `AnalyticsEngine`, 3 operation modes, ground-stop rest, persistence/migrations, design tokens, Golden Focus curve, and i18n. GitHub Actions CI automatically runs build and unit tests on every PR and push to `main`:
  ```bash
  ./gradlew assembleDebug --no-daemon
  ./gradlew assembleRelease --no-daemon
  ./gradlew testDebugUnitTest --no-daemon
  ```

## Documentation
- [PROJECT.md](PROJECT.md) — Architecture, module map, design system, offline dataset, testing, and roadmap (SSOT).
- [docs/BRAND_IDENTITY_V1.md](docs/BRAND_IDENTITY_V1.md) — `SEAT | 31F` brand identity, Option C cabin-window vector logo, 4 themes, native launch experience, and 3-step onboarding spec.
- [docs/DESIGN_SYSTEM_V1.md](docs/DESIGN_SYSTEM_V1.md) — UI Design System Constitution v1.3.1 (UI v1.0 FROZEN: 4pt grid, 6-tier concentric radius, integer typography, canonical Liquid Glass primitives, `46dp` stardust slider, governance rules).
- [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md) — 3 operation modes UI (`Airline / Private / Air Force`), unified boarding pass, dual-track landing rest flow, and 55-aircraft categorized WebP spec.
- [GEMINI.md](GEMINI.md) — AI collaboration rules and `Issue → Branch → PR` workflow.
