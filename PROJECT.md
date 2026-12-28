# Seat 31F (Focus Flight Android) — 專案架構與規格書（`PROJECT.md`）

> 本文件為 **Seat 31F**（原 Focus Flight Android）的單一事實來源（Single Source of Truth），隨程式碼同步進 Git 版本控制；品牌規格見 [docs/BRAND_IDENTITY_V1.md](docs/BRAND_IDENTITY_V1.md)，UI 設計系統憲法見 [docs/DESIGN_SYSTEM_V1.md](docs/DESIGN_SYSTEM_V1.md)，執飛模式與機隊視覺定案見 [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md)，AI 協作流程規範請見 [GEMINI.md](GEMINI.md)，對外簡介請見 [README.md](README.md)。

---

## 1. 專案總覽與不可變邊界

| 項目 | 規格 |
| :--- | :--- |
| **App 品牌名稱** | Seat 31F（標準字：`SEAT \| 31F`，母品牌 `ENTING STUDIO`） |
| **Package / Application ID** | `com.aistudio.focusflight.kxfqzm`（無 `google-services.json` 時 debug 自動附加 `.preview`） |
| **目前版本** | `versionName = "1.0.0-rc1"` / `versionCode = 3`（Seat 31F UI v1.0 封版基準） |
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
│   ├── DESIGN_SYSTEM_V1.md          # UI 設計系統憲法 v1.3.1（UI v1.0 正式定版 FROZEN；4pt 格線、6 階圓角、字級、共用元件、46dp 星塵拉條與治理條款）
│   ├── UI_MODES_AND_FLEET_SPEC.md   # #18/#19/#20 執飛模式融合（Card 2 下拉）、零大改登機證與機隊側視圖規格
│   └── assets/app_logo_v1.svg       # Option C 極簡舷窗向量原檔
├── .github/workflows/ci.yml         # Android CI（assembleDebug + assembleRelease + testDebugUnitTest）
├── firebase.json / firestore.rules  # Firebase / Firestore 安全規則與設定
├── keystore.properties.example      # Release 正式簽章設定範本（實際 keystore.properties 不入版控）
└── app/
    ├── build.gradle.kts             # 依賴、SDK 版本、debug/release（R8 + Baseline Profile）建置設定
    ├── proguard-rules.pro           # R8 / ProGuard 規則（kotlinx.serialization、Room、Firestore、timer）
    └── src/
        ├── main/
        │   ├── baseline-prof.txt    # ART Baseline Profile 規則（冷啟動與 3 主分頁熱路徑）
        │   ├── assets/              # 離線航空資料庫、機型側視圖（55/55 WebP 全機隊滿編）、航空 Logo
        │   ├── res/                 # Option C 舷窗向量 Icon、Barlow/Inter/JetBrains Mono 字型、Enting Studio 向量標誌、備份排除規則
        │   └── java/com/example/    # 原生 Kotlin + Compose 原始碼
        └── test/java/com/example/   # JVM + Robolectric 自動化單元與 Compose UI 測試（119 項）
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
| **本地儲存** | `data/LocalPersistence.kt` | `FocusFlightDatabase`（Room v2 `flight_logs`，含 `v1→v2` 顯式遷移）、`ProfilePreferencesStore`（DataStore）、`BackupManager`（Schema v2，兼容 Web 備份格式） |
| **雲端同步** | `data/CloudSyncRepository.kt` | `GoogleAuthHelper`＋ Firestore `users/{uid}` 與 `users/{uid}/flights` 雙向同步 |
| **音效引擎** | `audio/CabinAudioEngine.kt` | 原生 `AudioTrack` 座艙白噪音與 HI-LO 安全帶提示音 |
| **多語系** | `i18n/Strings.kt` | 繁體中文（`ZH_HANT`）與英文（`EN`）即時切換字典 |
| **設計系統** | `ui/theme/DesignTokens.kt`, `Color.kt`, `Theme.kt`, `IosComponents.kt`, `Type.kt` | Design System v1.3.1（UI v1.0 FROZEN）Token（`DsSpacing` / `DsRadius` / `DsSeats`）、共用元件庫（`DsTextField`、`DsChip`、`DsBottomSheet`、`DsConfirmDialog`、`DsThemeOptionCard`、`DsEmptyStateCard`、`DsFloatingMenu`、`LiquidGlassFatSlider`、`GoldenFocusCurve`）、4 套深淺主題、Barlow + Inter + JetBrains Mono 字型系統 |
| **主要畫面** | `ui/screens/DispatchScreen.kt`, `CockpitScreen.kt`, `LogbookScreen.kt`, `ExploreHubScreen.kt`, `ExploreSettingsSubView.kt` | 航班規劃、1:1 座艙、飛行日誌分析、航空館／設定／Enting Studio 關於頁 |
| **視覺元件** | `ui/components/Seat31FBrand.kt`, `RadarMapCanvas.kt`, `Globe3DCanvas.kt`, `AnalyticsCharts.kt`, `BoardingPassSheet.kt`, `AviationBadges.kt` | Seat 31F 品牌鎖定／原生動態啟動頁、Canvas 雷達圖、3D 正交地球儀、統計圖表、電子登機證、單色標籤向量圖示 |
| **開發預覽** | `ui/previews/FocusFlightPreviews.kt` | Compose `@Preview` 集合，支援側邊面板即時檢視 UI |

---

## 3. 離線航空資料集與視覺資源

- **資料庫（`app/src/main/assets/data/`）**：
  - `airports.json`（5,467 機場）、`routes.json`（58,666 航段）、`airlines.json`（597 航空）、`navaids.json`（1,992 VOR/DME）、`aircraft.json`（55 機型：商業民航 36 ＋ 私人包機 9 ＋ 軍機 10）、`airways.json`（26 條真實 ATS／PACOTS／NAT 航路）、`schedules.json`（真實班表、同城機場群組與航線機型覆寫）、`world_map.json`（Natural Earth 海岸線）。
- **圖資與字型**：
  - `assets/aircraft/`：採分類子目錄儲存（`commercial/`、`private/`、`military/fighter/`、`military/transport/`），引擎支援遞迴掃描與 `.webp` 優先熱替換（統一規格為 `820 × 240` 透明 WebP `q=90`；Part 1 首批 29 張、Part 2 23 張與 Part 3 最後 3 張皆已合併進 `main`，達成全機隊 **55 / 55 架（100% 滿編）**，詳見 [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md)）。
  - `assets/logos/`：透明航空 Logo（PNG / SVG）。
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

### 自動化測試（位於 `app/src/test/java/com/example/`）
- **核心引擎與真實資料集稽核**：`AviationEngineUnitTest.kt`、`AnalyticsEngineUnitTest.kt`、`AviationEngineRealDatasetAuditTest.kt`（Robolectric SDK 36 驗證 5,467 機場 / 58,666 航段）、`AviationAndAnalyticsTest.kt`、`AviationRepositoryStartupTest.kt`。
- **執飛模式、航路與物理驗證**：`CivilRoutingFoundationTest.kt`（#17）、`FleetExpansionModelTest.kt`（#18）、`CharterPrivateRoutingTest.kt`（#19）、`LandingGroundStopTest.kt`（#24）、`HighTerrainAndMilitaryModeTest.kt`（#20）。
- **持久化、多語系、效能、背景與 UI 回歸**：`LocalPersistenceAndI18nTest.kt`（含 Room `MIGRATION_1_2` 與舊版 JSON 相容）、`FlightTimerPersistenceTest.kt`、`OnboardingGeoCatalogTest.kt`、`TopBarScrollBehaviorUnitTest.kt`、`BoardingPassAndUiFixTest.kt`、`DispatchAsyncRaceGuardTest.kt`、`ServiceAudioAndNotificationTest.kt`、`CloudSyncAndPolishTest.kt`、`DesignSystemTokensTest.kt`、`MapGlobeOptimizationTest.kt`、`HangarAndTextPolishTest.kt`、`GoldenFocusCurveUnitTest.kt`（共 119 項自動化測試）。

### 常用指令與 CI
- **CI（`.github/workflows/ci.yml`）**：PR 與 `main` push 自動執行：
  ```bash
  ./gradlew assembleDebug --no-daemon --stacktrace
  ./gradlew assembleRelease --no-daemon --stacktrace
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
- [x] **執飛模式分軌與私人包機航路**（Issue #19 / PR #26）：依 [docs/UI_MODES_AND_FLEET_SPEC.md](docs/UI_MODES_AND_FLEET_SPEC.md) 於 Card 2 右上低調下拉切換；支援私人包機純目的地導向、自動 Tech Stop、分類機隊掃描與 `isOperationModeUnlocked` 預留接口。
- [x] **登機證統一視覺長度與落地中停雙軌休息機制**（Issue #24 / PR #27）：統一登機證卡片尺寸與中停條顯示；落地轉機／加油支援「留機續專注」與「下機休息」雙軌流程及 `FlightTimerService` 背景還原。
- [x] **頂部欄捲動自動收合**（Issue #28 / PR #29）：`FocusTopBar` 隨列表捲動平滑收合以釋放閱讀空間。
- [x] **高山走廊與軍機任務模式**（Issue #20 / PR #31）：高海拔地形走廊繞飛與升限門檻校驗、軍機真實目的地／CAP／環台任務規劃與 AAR 空中加油，並修正雷達圖視口邊界與捲動手勢。
- [x] **3D 地球儀與設定頁主基地選擇器優化**（PR #32）：移除 3D 地球儀底部冗餘提示，將設定頁主基地晶片改為國家／機場兩段式選擇器。
- [x] **P2/P3 核心修復與文件同步**（PR #33）：補齊 `FlightLogRecord.operationMode` 與 Room `MIGRATION_1_2`、預設座位統一 `31F`、日誌模式徽章、主基地鎖定提示、登機證固定高度列、探索頁動態機型路徑、`AnalyticsEngine` 時區／時間戳隔離與 `AviationEngine` 2-stop 三段聯盟交集修正，並合併 `docs/ui-modes-and-fleet-spec`。
- [x] **機隊分類 WebP 替換 Part 1**（Issue #25 / PR #34）：首批 29 張分類 WebP（含私人包機全 9 架齊全、民航 18 架、軍機 2 架）整合進 `assets/aircraft/` 並移除舊版 1.86 MB 根目錄 17 張 PNG。
- [x] **流暢度、效能、背景服務與雲端同步全面加固**（PRs #35 / #36 / #37 / #38 / #39）：
  - UI 渲染與主執行緒優化：Keep-Alive 分頁容器、`LazyColumn` 列表虛擬化、GPU 動畫、Dispatch 離線掃描下放背景、地圖／3D 地球儀裁剪與幀率優化。
  - Release 工程化：啟用 R8 瘦身、正式 Release 簽章設定、Baseline Profile 與 CI Release 檢查。
  - 服務與音效穩定性：消除每秒通知 IPC、加入 Doze 喚醒鬧鐘、AudioFocus / 耳機拔出處理與備份規則。
  - 雲端同步與隱私細節：同步保留本機主題、加入刪除 Tombstone 與批次 `WriteBatch`、Release 日誌 PII 遮罩與動態版本號。

- [x] **機隊分類 WebP 替換 Part 2**（Issue #30 / PR #42）：匯入 23 張分類 WebP（軍機全 10 架齊全 ＋ 民航 15 架），累計達 **52 / 55 架（95%）**。
- [x] **Design System Constitution v1.0 / v1.1 全 App 對齊**（Issues #43 / #44 / PRs #46 / #47）：入庫 `docs/DESIGN_SYSTEM_V1.md` 並納入 `GEMINI.md` 治理條款；建立 `DesignTokens.kt` 與 7 個共用基礎元件（`DsTextField`、`DsChip`、`DsBottomSheet`、`DsConfirmDialog`、`DsThemeOptionCard`、`DsEmptyStateCard`、`DsFloatingMenu`）；全 App 統一 `16dp` 軸線、`DsSpacing` / `DsRadius` / 整數字級、`31F` 置首座位順序、Full-Bleed 卡片橫向列與設定頁 Onboarding 同款國家／主基地 Chips + 懸浮搜尋 Popover。
- [x] **機隊分類 WebP 替換 Part 3**（Issue #40 / PR #51）：補齊最後 3 架民航細分機型（`b78x` / `a35k` / `b772`），達成全機隊 **55 / 55 架（100%）** 獨立寫實棚拍透明 WebP 覆蓋。
- [x] **UI v1.0 定版收斂與真實時刻修正**（Issues #48 / #49 / #52 / #53；PRs #54–#57）：同步飛行中 `FocusTopBar` 捲動收合與防擠壓（`#49`）、私人包機／軍機真實本地時刻與 `BOARD NOW`（`#52`）、`AircraftProfileCard` 改為 `Column` 防壓字與全 App 7 處防截斷微文案（`#53`）、`LiquidGlassFatSlider` 升級至 **Design System v1.3.1**（`46.dp` 航電微晶星塵軌道、`GoldenFocusCurve` 非線性曲線與 120fps 零重組繪製），並鎖定 **UI v1.0 Constitution v1.3.1 (FROZEN)**（`#48`）。
- [x] **Seat 31F `v1.0.0-rc1` 封版定型**（`versionCode = 3`）：完成 UI v1.0 定版、55/55 全機隊滿編與 119 項自動化測試基線，進入一週實機封測。

### 後續待辦（開新功能請先建 GitHub Issue）
- [ ] **未來成長與商業化機制預留（Pilot Rating 等級升級 × Seat 31F Pro 付費解鎖）**：後續另開獨立 Issue 設計「飛行時數晉升機長執照解鎖私人包機／軍機、或透過 Seat 31F Pro 付費立即全開（未解鎖仍可於機棚預覽真機，不破壞專注氛圍）」。現階段三模式預設全開放，僅預留輕量 `isOperationModeUnlocked(mode)` 判斷接口（預設 `true`）。
- [ ] **Google Play 上架收尾（Issue #10，待封測與後續玩法滿意後啟動）**：App 內刪帳號與隱私權合規、Play Store 商店視覺素材（`512×512` Icon、`1024×500` Feature Graphic、實機截圖套版）與實機完整流程驗收。
