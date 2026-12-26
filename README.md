# Seat 31F — Native Android App (Kotlin + Jetpack Compose)

A real-time 1:1 aviation focus timer and flight logbook by **ENTING STUDIO**, built for Android in an **iOS 26 Liquid Glass** aesthetic (`v3.2.1`, formerly *Focus Flight*).

## Highlights
- **Liquid Glass UI & 4 Warm Dual-Mode Palettes**: Handcrafted Dark, Light, and System-adaptive appearance modes across 4 warm palettes (**Horizon** default sunset theme, **Obsidian**, **Sage**, and **Amber**), complete with frosted floating navigation, Bento analytics cards, monochrome focus-tag iconography, and a frosted Enting Studio About modal.
- **100% Offline Aviation Engine**: 5,467 airports, 597 airlines, 58,666 real routes, 1,992 VOR/DME navaids, 28 aircraft models, 26 published ATS/Oceanic airways, and Natural Earth coastlines bundled locally.
- **Real 1:1 Flight Dispatch & Cockpit**: Continuous 15m–20h duration slider, direct & 1-/2-stop connecting itineraries, metro sibling airports, strict active fleet matching, real & synthetic schedules, jet-stream directional airways, interactive Canvas radar map, native `AudioTrack` cabin ambience & HI-LO seatbelt chime, holding pattern pause, and runway-aware emergency diversion.
- **Hybrid Storage (Offline-First + Optional Google Cloud Sync)**:
  - Works immediately with zero login using local Room + DataStore storage and Schema v2 JSON export/import via Android Storage Access Framework.
  - Optional Google Sign-In (`CredentialManager`) inside **Explore → Settings** unlocks bidirectional Firebase Firestore sync across devices.
- **Logbook Analytics & 3D Globe**: Period breakdown (`Week / Month / Year / All`), KPIs, rhythm/donut/0–100 focus score trend charts, Boarding Pass Wallet, Visited Airports, and interactive 3D orthographic globe.
- **Bilingual**: Runtime toggle between Traditional Chinese (`繁體中文`) and English (`English`).

## Tech Stack & Build Verification
- **Stack**: Kotlin 2.4.21, Jetpack Compose, Material 3, Room, DataStore, Firebase Auth & Firestore (optional), AGP 9.1.1, Gradle 9.3.1, JDK 21 (`minSdk 26`, `compileSdk/targetSdk 36`).
- **Automated Testing & CI**: 31 JVM & Robolectric real-dataset unit tests covering `AviationEngine`, `AnalyticsEngine`, persistence, and i18n. GitHub Actions CI automatically runs both build and unit tests on every PR and push to `main`:
  ```bash
  ./gradlew assembleDebug --no-daemon
  ./gradlew testDebugUnitTest --no-daemon
  ```

## Documentation
- [docs/BRAND_IDENTITY_V1.md](docs/BRAND_IDENTITY_V1.md) — `SEAT | 31F` brand identity, Option C cabin-window vector logo, Barlow wordmark, and native launch experience spec.
- [PROJECT.md](PROJECT.md) — Architecture, module map, design system, offline dataset, testing, and roadmap.
- [GEMINI.md](GEMINI.md) — AI collaboration rules and `Issue → Branch → PR` workflow.
