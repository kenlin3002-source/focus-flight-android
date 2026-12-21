# Focus Flight — Native Android App (Kotlin + Jetpack Compose)

A real-time 1:1 aviation focus timer and flight logbook crafted in an Apple HIG dark cockpit aesthetic for Android.

## Highlights
- **100% Offline Aviation Engine**: 5,467 airports, 597 airlines, 58,666 real routes, 1,992 VOR/DME navaids, 28 aircraft models, 26 published ATS/Oceanic airways, and Natural Earth coastlines bundled locally.
- **Real 1:1 Flight Dispatch & Cockpit**: Continuous 15m–20h duration slider, direct & 1-/2-stop connecting itineraries, strict fleet matching, real schedules, interactive Canvas radar map, native `AudioTrack` cabin ambience & HI-LO seatbelt chime, holding pattern pause, and emergency diversion to nearest commercial airports.
- **Hybrid Storage (Offline-First + Optional Google Cloud Sync)**:
  - Works immediately with zero login using local Room + DataStore storage and Schema v2 JSON export/import via Android Storage Access Framework.
  - Optional Google Sign-In (`CredentialManager`) inside **Explore → Settings** unlocks bidirectional Firebase Firestore sync across devices.
- **Logbook Analytics & 3D Globe**: Period breakdown (`Week / Month / Year / All`), KPIs, rhythm/donut/0–100 focus score trend charts, Boarding Pass Wallet, Visited Airports, and interactive 3D orthographic globe.
- **Bilingual**: Runtime toggle between Traditional Chinese (`繁體中文`) and English (`English`).
