# Seat 31F (Focus Flight Android) — 專案架構與規格書（`PROJECT.md`）

> 本文件為 **Seat 31F**（原 Focus Flight Android）的單一事實來源（Single Source of Truth），隨程式碼同步進 Git 版本控制；品牌規格見 [docs/BRAND_IDENTITY_V1.md](docs/BRAND_IDENTITY_V1.md)，執飛模式與機隊視覺定案見 [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md)，AI 協作流程規範請見 [GEMINI.md](GEMINI.md)，對外簡介請見 [README.md](README.md)。

---

## 1. 專案總覽與不可變邊界

| 項目 | 規格 |
| :--- | :--- |
| **App 品牌名稱** | Seat 31F（標準字：`SEAT \| 31F`，母品牌 `ENTING STUDIO`） |
| **Package / Application ID** | `com.aistudio.focusflight.kxfqzm`（無 `google-services.json` 時 debug 自動附加 `.preview`） |
| **目前版本** | `versionName = "3.2.1"` / `versionCode = 2` |
| **Android SDK** | `minSdk = 26`、`compileSdk = 36`、`targetSdk = 36` |
| **技術棧** | Kotlin `2.4.21`、Jetpack Compose（BOM `2024.09.00`）、Material 3、AGP `9.1.1`、Gradle `9.3.1`、JDK `21` |
| **本地儲存** | Room `2.7.0`（`flight_logs`）＋ DataStore Preferences `1.1.7`＋ Schema v2 JSON 匯出／匯入 |
| **雲端同步（選用）** | Firebase Auth（Google `CredentialManager`）＋ Cloud Firestore（`Taiwan / asia-east1`） |
| **GitHub Repo** | `https://github.com/kenlin3002-source/focus-flight-android` |

### 不可破壞之核心設定
- 保留 `applicationId = "com.aistudio.focusflight.kxfqzm"`、`app/google-services.json`、`app/src/main/res/values/firebase_applet_config.xml`、`CloudSyncRepository.kt`、`firestore.rules`、`firebase.json`。
- 離線優先原則：未登入 Google 或無網路時，所有核心飛行規劃、計時、日誌與備份功能必須 100% 可運作。

---

## 2. 專案目錄與模組地圖

```text
focus-flight-android/
├── README.md                        # 對外專案簡介與快速指令
├── PROJECT.md                       # 本文件：架構、設計系統、資料規格與演進紀錄
├── GEMINI.md                        # AI 協作鐵律與 Issue → Branch → PR 流程
├── docs/
│   ├── BRAND_IDENTITY_V1.md         # Seat 31F 品牌三要素、Option C Logo 與啟動動畫規格
│   ├── UI_MODES_AND_FLEET_SPEC.md   # #18/#19/#20 執飛模式融合（Card 2 下拉）、零大改登機證與機隊側視圖規格
│   └── assets/app_logo_v1.svg       # Option C 極簡舷窗向量原檔
├── .github/workflows/ci.yml         # Android CI（assembleDebug + testDebugUnitTest）
├── firebase.json / firestore.rules  # Firebase / Firestore 安全規則與設定
└── app/
    ├── build.gradle.kts             # 依賴、SDK 版本、debug/release 建置設定
    └── src/
        ├── main/
        │   ├── assets/              # 離線航空資料庫、機型側視圖、航空 Logo
        │   ├── res/                 # Option C 舷窗向量 Icon、Barlow/Inter/JetBrains Mono 字型、Enting Studio 向量標誌
        │   └── java/com/example/    # 原生 Kotlin + Compose 原始碼
        └── test/java/com/example/   # 31 個 JVM + Robolectric 自動化單元測試
```

### 原始碼分層（`app/src/main/java/com/example/`）

| 層級 | 檔案 | 職責 |
| :--- | :--- | :--- |
| **入口** | `MainActivity.kt` | Edge-to-Edge 殼層、流體底部膠囊導覽列、全局 Modal（含毛玻璃關於頁） |
| **狀態管理** | `ui/FocusFlightViewModel.kt` | 單一狀態源（規劃、選航線、1:1 計時、緊急轉降、日誌、偏好設定與雲端同步） |
| **核心引擎** | `data/AviationEngine.kt` | 大圓／球面幾何、同城機場、直飛／1–2 轉機搜尋、10h+ 推薦平衡、現役機隊篩選、時刻表、洋區順逆風航路、7 階段遙測物理、遠洋備降 |
| **數據分析** | `data/AnalyticsEngine.kt` | 週／月／年／總計區間邊界、KPI、時段分佈、標籤佔比、專注分數趨勢、造訪機場、飛官軍階 |
| **資料模型** | `data/AviationModels.kt` | `Airport`、`Airline`、`Aircraft`、`Itinerary`、`AirwayCorridor`、`FlightPlan`、`Telemetry`、`FlightLogRecord`、`PilotAccount` |
| **資料載入** | `data/AviationRepository.kt` | 非同步載入並快取 `assets/data/*.json`（顯式 `Charsets.UTF_8`）與可用圖片資產清單 |
| **本地儲存** | `data/LocalPersistence.kt` | `FocusFlightDatabase`（Room v1 `flight_logs`）、`ProfilePreferencesStore`（DataStore）、`BackupManager`（Schema v2，兼容 Web 備份格式） |
| **雲端同步** | `data/CloudSyncRepository.kt` | `GoogleAuthHelper`＋ Firestore `users/{uid}` 與 `users/{uid}/flights` 雙向同步 |
| **音效引擎** | `audio/CabinAudioEngine.kt` | 原生 `AudioTrack` 座艙白噪音與 HI-LO 安全帶提示音 |
| **多語系** | `i18n/Strings.kt` | 繁體中文（`ZH_HANT`）與英文（`EN`）即時切換字典 |
| **設計系統** | `ui/theme/Color.kt`, `Theme.kt`, `IosComponents.kt`, `Type.kt` | iOS 26 Liquid Glass 元件、4 套暖色深淺主題、Barlow + Inter + JetBrains Mono 字型系統 |
| **主要畫面** | `ui/screens/DispatchScreen.kt`, `CockpitScreen.kt`, `LogbookScreen.kt`, `ExploreHubScreen.kt`, `ExploreSettingsSubView.kt` | 航班規劃、1:1 座艙、飛行日誌分析、航空館／設定／Enting Studio 關於頁 |
| **視覺元件** | `ui/components/Seat31FBrand.kt`, `RadarMapCanvas.kt`, `Globe3DCanvas.kt`, `AnalyticsCharts.kt`, `BoardingPassSheet.kt`, `AviationBadges.kt` | Seat 31F 品牌鎖定／原生動態啟動頁、Canvas 雷達圖、3D 正交地球儀、統計圖表、電子登機證、單色標籤向量圖示 |
| **開發預覽** | `ui/previews/FocusFlightPreviews.kt` | Compose `@Preview` 集合，支援側邊面板即時檢視 UI |

---

## 3. 離線航空資料集與視覺資源

- **資料庫（`app/src/main/assets/data/`）**：
  - `airports.json`（5,467 機場）、`routes.json`（58,666 航段）、`airlines.json`（597 航空）、`navaids.json`（1,992 VOR/DME）、`aircraft.json`（55 機型：商業民航 36 ＋ 私人包機 9 ＋ 軍機 10）、`airways.json`（26 條真實 ATS／PACOTS／NAT 航路）、`schedules.json`（真實班表、同城機場群組與航線機型覆寫）、`world_map.json`（Natural Earth 海岸線）。
- **圖資與字型**：
  - `assets/aircraft/`（既有 17 張去背側視圖 PNG，引擎已支援 `.webp` 優先零改碼熱替換；後續擴充採分類子目錄 `commercial/`、`private/`、`military/fighter/`、`military/transport/` 並統一輸出 `820 × 240` 透明 WebP `q=90`，詳見 `docs/UI_MODES_AND_FLEET_SPEC.md`）、`assets/logos/`（15 個透明航空 Logo PNG）。
  - `res/font/`：`Barlow`（Regular / SemiBold，品牌標準字）與 `Inter` / `JetBrains Mono`（Regular / Medium / SemiBold / Bold）。
  - `res/drawable/` & `res/mipmap-*/`：Seat 31F Option C 極簡舷窗向量圖示（`ic_seat31f_mark.xml`、純向量 Adaptive Foreground / Monochrome + 全密度 Mipmap + Android 12+ `#0D0F14` 系統 Splash）與 Enting Studio 向量標誌（`ic_enting_studio_mark.xml`）。

---

## 4. 視覺設計系統（iOS 26 Liquid Glass）

- **4 套 Seat 31F 雙模式主題（`LiquidThemeId` × `AppearanceMode`：`SYSTEM / DARK / LIGHT`）**：
  1. **`NOIR`（預設 · `Logo`）**：31F Noir（曜石）— OLED 曜石黑 `#0D0F14`＋暖白 `#FAF7F4`＋單點蜜桃 `#F2AD84`；淺色為柔和暖白紙感＋香檳蜜桃粉彩玻璃
  2. **`HORIZON`**：Horizon（晴空）— 清透晴空青 `#6CC6DC` × 日落蜜桃 `#F2AD84`
  3. **`TITANIUM`**：Titanium（鈦銀）— 航太石墨黑 / 拉絲銀鋁光澤
  4. **`BLUE_HOUR`**：Blue Hour（暮紫）— 午夜雲端藍調時刻＋低飽和霧紫銀
  - 內建舊版 ID（`obsidian` → `NOIR`、`prism` → `HORIZON`、`sage` / `aurora` → `TITANIUM`、`twilight` / `amber` / `sandstone` → `BLUE_HOUR`）無痛遷移，並保留柔和漸層圓形票卡按鈕。
- **視覺規範**：大圓角通透玻璃層次、流體懸浮膠囊底部導覽列、Bento 數據卡片節奏、單色線條專注標籤圖示（不混用系統彩色 Emoji）、關於頁 Edge-to-Edge 高斯毛玻璃背景與 3D 傾斜卡片。

---

## 5. 測試、CI 與本機開發

### 自動化測試（共 31 個，全部位於 `app/src/test/java/com/example/`）
- `AviationEngineUnitTest.kt`（12）：幾何／對蹠點／換日線、空資料與空 `carriers`、時區、1–2 轉機、8h+ 推薦配額、順逆風、遙測物理、遠洋備降。
- `AnalyticsEngineUnitTest.kt`（5）：空日誌除零防護、多格式與無效 ISO、閏年／跨年週／DST／極端偏移、輸入淨化、軍階 `NaN/Infinity` 安全。
- `AviationEngineRealDatasetAuditTest.kt`（5，Robolectric SDK 36）：對真實 5,467 機場 / 58,666 航段資料集驗證短程轉機（`LZN→KNH`、`HUN→TTT`）、同城機場、長程 10h+ 與現役機隊、跨洋航路風向、南太平洋遠洋備降。
- `AviationAndAnalyticsTest.kt`（5）與 `LocalPersistenceAndI18nTest.kt`（4）：核心回歸、備份相容與雙語完整性。

### 常用指令與 CI
- **CI（`.github/workflows/ci.yml`）**：PR 與 `main` push 自動執行：
  ```bash
  ./gradlew assembleDebug --no-daemon --stacktrace
  ./gradlew testDebugUnitTest --no-daemon --stacktrace
  ```
- **Windows 開發備註**：`gradle.properties` 使用 `-Dfile.encoding=COMPAT` 以相容 Windows 中文使用者路徑下的 Gradle 9 測試執行器；Linux CI 自動使用 UTF-8，且資產讀取皆顯式指定 `Charsets.UTF_8`。

---

## 6. 里程碑與後續規劃

### 已完成
- [x] **v3.2 原生移植與 iOS 26 Liquid Glass 改版**（`338efa6`）：4 套暖色雙模式主題、全畫面重構、Compose Previews。
- [x] **Sunset Paper-Plane App Icon & v3.2.1**（`d2ddca0`）：全套 Adaptive / Monochrome 圖示與 `versionCode = 2`。
- [x] **Enting Studio 關於頁改版**（PR #2 / `d7ce722`）：向量標誌、3D 傾斜卡片、Edge-to-Edge 真高斯毛玻璃遮罩。
- [x] **核心引擎邊界健檢、31 個測試與 CI 自動化**（PR #3 / `fa6a5c6`）：`AviationEngine` / `AnalyticsEngine` / `AviationModels` 加固與 CI 自動跑單元測試。
- [x] **Seat 31F 品牌升級與 Mode 2 × Exit A 原生啟動體驗**（Issues #5 / #6 / #7）：全面替換為 `SEAT | 31F` Barlow 標準字、預設座位 `31F`、Option C 極簡舷窗純向量 Icon（Adaptive + Monochrome + 全密度 Mipmap）、Android 12+ `#0D0F14` 無邊界系統 Splash，以及純 GPU `graphicsLayer` 60fps「原位巡航微動 → 慢機 F 點呼吸 → 縮小飛入頂部欄歸位」轉場（含無障礙降級）。
- [x] **4 套 Seat 31F 高級深淺主題重構**（Issue #12）：全面替換為 `31F Noir（預設 · Logo）`、`Horizon`、`Titanium`、`Blue Hour` 四套高對比深淺雙模式色票，修復淺色模式黑塊與滑桿過渡色、保留柔和漸層圓形票卡按鈕並完整相容舊版主題 ID 遷移。
- [x] **啟動分層平行載入與串流 JSON 解析**（Issue #9 / PR #16）：大幅縮短冷啟動離線航圖載入時間。
- [x] **3 步驟首次登機導入流程**（Issue #15 / PR #21）：護照主基地選擇（優先呈現有真實定期航線樞紐）、主題預覽、品牌蜜桃色鎖定與 Debug 重置預覽工具。
- [x] **商業民航航路與物理模型加固**（Issue #17 / PR #22）：2 小時區間權重優化、0 定期航線主基地解耦與鄰近樞紐提示、全庫通用中文城市名防呆、機型航程／跑道物理驗證。
- [x] **55 架三大機隊資料模型與 WebP 熱替換**（Issue #18 / PR #23）：擴充民航補完、私人商務／短場包機與軍用戰機／運輸機性能規格（`operationRole`、`minRunwaySize`、`serviceCeilingFt`、`ferryRangeKm`、`airRefuelCapable`）與 `.webp` 優先載入鏈。

### 後續待辦（開新功能請先建 GitHub Issue）
- [ ] **執飛模式分軌（民航 × 私人包機）、Card 2 低調切換與全機場真實航路（Issue #19 · Phase 2）**：依 [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md) 於 Card 2 右上低調下拉切換；私人包機採純目的地導向（依時間滑桿以真實物理推薦全球可達目的地，或手動輸入任意機場＋自動 Tech Stop，不設原場繞圈），並支援本地機隊分類目錄掃描與 `isOperationModeUnlocked` 預留接口。
- [ ] **登機證統一視覺長度與落地中停雙軌休息機制（Issue #24 · Phase 2.5，跨三模式通用）**：`BoardingPassSheet` 固定統一視覺長度（上方固定高度行程條顯示 Layover / Tech Stop）；飛行中維持僅可 `Divert`；落地轉機／加油支援「留機續專注（計入專注）」與「下機休息（不計專注、加油完畢提醒上機、不上機則閒置待命／可換機）」並支援 `FlightTimerService` 背景還原。
- [ ] **高山／特種航路與軍機任務模式（Issue #20 · Phase 3）**：軍機以真實物理目的地導向為主（時間滑桿依機型速度推薦真實目的地並穿插環台／CAP 等真實任務選項，亦支援任意機場輸入）；Card 2 省略班表與選位；高山走廊繞飛與升限門檻校驗。
- [ ] **新機隊 WebP 側視圖分類目錄化與分批補圖（延續 #18）**：於 `assets/aircraft/` 建立 `commercial/`、`private/`、`military/fighter/`、`military/transport/` 分類儲存，統一交付 `820 × 240` 透明 WebP `q=90`（軍機零國徽）。
- [ ] **未來成長與商業化機制預留（Pilot Rating 等級升級 × Seat 31F Pro 付費解鎖）**：後續另開獨立 Issue 設計「飛行時數晉升機長執照解鎖私人包機／軍機、或透過 Seat 31F Pro 付費立即全開（未解鎖仍可於機棚預覽真機，不破壞專注氛圍）」。現階段 `#19 / #20` 三模式預設全開放，僅預留輕量 `isOperationModeUnlocked(mode)` 判斷接口（預設 `true`）。
- [ ] **實機 / 模擬器完整流程驗收**：規劃 → 登機證 → 1:1 座艙計時 → 緊急轉降 → 飛行日誌 → Google 雲端同步。
- [ ] **核心邏輯微調候選**（PR #3 Review 備忘）：`AnalyticsEngine.filterByPeriod` 補齊 `zoneId` 參數、`buildVisitedAirports` 隔離壞時間戳對 `firstVisitMs` 的污染、`findItineraries` 2-stop 三段聯盟交集判斷。
- [ ] **發佈準備**：正式 Release 簽章流程、R8/ProGuard 規則驗證、Play Store 上架素材與隱私權設定。
