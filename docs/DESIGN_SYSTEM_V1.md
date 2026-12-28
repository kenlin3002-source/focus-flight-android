# Seat 31F — UI 設計憲法（Design System Constitution v1.0）

> **文件地位**：本文件為 **Seat 31F**（母品牌 **ENTING STUDIO**）所有介面排版、尺寸、圓角、字級、間距、元件與互動規範的**最高設計憲法（SSOT）**。**UI v1.0 現已正式定版（FROZEN）**，未來任何 Agent 或開發者皆不可擅自變更視覺規格。  
> **與其他文件之位階關係**：
> 1. [`BRAND_IDENTITY_V1.md`](./BRAND_IDENTITY_V1.md) — **品牌識別憲法**（Logo、Wordmark、4 套色票、啟動動畫），**已鎖定不可更動**。
> 2. **`DESIGN_SYSTEM_V1.md`（本文件）** — **UI 設計系統憲法**（格線、圓角、字級、元件庫、觸控標準、治理規則）。
> 3. [`UI_MODES_AND_FLEET_SPEC.md`](./UI_MODES_AND_FLEET_SPEC.md) — **功能模式與機隊圖資規格**（民航／私人包機／軍機與落地雙軌休息之業務規則）。

---

## 第零章：憲法治理條款（Governance & Anti-Drift Law）

為杜絕多 Agent 協作時「哪裡怪就隨手小改」造成的視覺漂移，即日起實施以下鐵律：

1. **禁止未修憲先改 UI**：任何新增畫面、修改間距、換圓角、調整字級或新造 UI 元件，**必須先與【美術／體驗總監】討論並更新本憲法**，再發派 Issue 交由【技術總監】實作。
2. **禁止硬編碼魔法數字**：畫面層（`ui/screens/*`）禁止直接寫死非 Token 數值（如 `9.5.sp`、`15.dp`、`17.dp`、`Color(0xFF1F222A)`）；一律引用集中定義的 `DsSpacing`、`DsRadius`、`FocusTypography`、`LocalLiquidPalette`。
3. **禁止平行造輪子**：Onboarding、Settings、Logbook、Dispatch 必須共用同一套核心元件庫（Button、TextField、Chip、Sheet、Dialog、ThemePicker），禁止在單一畫面內重寫私人版本。
4. **品牌不可破壞邊界**：Option C 舷窗 Logo 蜜桃點 `#F2AD84` 與 `SEAT | 31F`（Barlow）細豎線在切換 4 套主題時**永不變色**；既定畫面氛圍（Liquid Glass 輕透感、Step 1–4 結構、BoardingPassSheet 打孔骨架）不得推翻重來，只做精準對齊與收斂。

---

## 第一章：空間格線與版面邊距（4pt Spatial Grid）

所有間距嚴格遵循 **4dp 基礎倍數系統**（僅在微調圖示與文字緊密關係時允許 `2dp` / `6dp`），**全面廢除 `3, 4.5, 5, 6.5, 7, 9, 11, 13, 15, 17dp` 等零散數值**。

| Token 名稱 | 數值 | 用途規範 |
|---|---|---|
| `DsSpacing.xs` | `4.dp` | 緊密配對元素（標籤與數值、小圖示與文字） |
| `DsSpacing.sm` | `8.dp` | 同群組內元素間距（Chip 之間、雙欄小型 Tile 間距、按鈕橫向間距） |
| `DsSpacing.md` | `12.dp` | 卡片內區塊間距、列表項間距、Header 與內容間距 |
| `DsSpacing.lg` | `16.dp` | **全 App 統一水平安全邊距（Screen Gutter）**、標準卡片內距、主要卡片垂直間距 |
| `DsSpacing.xl` | `20.dp` | 重要 Hero 卡片內距、BottomSheet 水平邊距、Dialog 內距 |
| `DsSpacing.xxl` | `24.dp` | Onboarding 專屬寬鬆水平邊距、大區塊分隔 |

### 1.1 全 App 垂直對齊軸線（Strict Alignment Rail）
- **主畫面內容區、頂部 `FocusTopBar`、底部 Floating Dock** 三者必須共享同一條左右視覺對齊軸線：
  - **手機版水平邊距統一為 `16.dp`**（修正現行 `FocusTopBar` 與 Dock 為 `18.dp`、主內容為 `16.dp` 導致左右錯位 `2.dp` 的瑕疵）。
  - **平板／寬螢幕最大寬度統一為 `720.dp` 置中**（含 `FocusTopBar`，修正目前 TopBar 滿版拉開的問題）。
- **底部安全留白（Dock Clearance）**：凡底部有 Floating Dock 的可捲動頁面（含 `ExploreGlobeSubView`），底部 `contentPadding` 統一為 **`104.dp`**（無 Dock 的 `CockpitScreen` 為 `28.dp`）。
- **次頁面返回列對齊（`SubViewHeader`）**：返回箭頭左緣必須精準對齊下方卡片左緣 `16.dp`（使用客製 `Row + iosPressClickable`，禁止套用自帶水平內距的 Material `TextButton`）。

---

## 第二章：圓角系統與同心圓角法則（Concentric Corner Radius）

**全 App 16 種以上散落圓角正式收斂為 6 階 Token**，嚴格遵守 Apple HIG **同心圓角公式**：`R_inner = max(R_outer - padding, 10.dp)`。

| Token 名稱 | 數值 | 使用情境 |
|---|---|---|
| `DsRadius.xs` | `8.dp` | 條碼框、極小內嵌標籤（如 IATA 列表方塊） |
| `DsRadius.sm` | `12.dp` | 內嵌於卡片中的小 Tile（`SpecMiniTile`、`DetailMetaTile`、`CertStat`、ATS 航路條） |
| `DsRadius.md` | `16.dp` | 輸入框（`TextField`）、列表選項、內嵌於標準卡片的次級面板（`24 - 16 → 補視覺平衡取 16` 或 `12`）、機場搜尋列 |
| `DsRadius.lg` | `24.dp` | **標準玻璃卡片（`IosGlassCard`）**、Hero 摘要卡、Focus Score 卡、主機棚卡片 |
| `DsRadius.xl` | `28.dp` | 懸浮卡片型 Dialog（`ArrivalCertificateDialog`、`DeveloperAboutCard`、統一液態玻璃 `AlertDialog`） |
| `DsRadius.sheet` | `32.dp` | 所有 `ModalBottomSheet` 頂部雙角（`topStart / topEnd`） |
| `DsRadius.pill` | `999.dp`（`CircleShape`） | 所有 Primary / Secondary 按鈕、Segmented Control、Badge Pill、Selectable Chip、Floating Dock |

> **嚴格禁令**：廢除 `9, 10, 14, 15, 17, 18, 20, 22, 26dp`。  
> 例外僅允許比例縮放元件：`Seat31FLogoMark` 與 `AirlineLogoBadge` 維持 `size * 0.28f` 品牌黃金圓角比例。

---

## 第三章：字體階層與可讀性下限（Typography Hierarchy）

保留雙字體系統：**UI 內文 `Inter` + 航空儀表數據 `JetBrains Mono`（強制等寬）+ 品牌字標 `Barlow`（僅限 `SEAT | 31F`）**。

### 3.1 嚴格字級下限（Readability Floor）
- **全面廢除 `8.sp`、`8.5.sp`、`9.sp`、`9.5.sp`**！
- **一般閱讀文字與標籤下限：`11.sp`**。
- **航空儀表極簡微標（純大寫英文／數字，如 `PASSENGER`、`TERM / GATE`、圖表座標軸）絕對下限：`10.sp`**，絕不允許用於中文字或可互動元素。
- **數字防抖規範**：所有計時器、距離、百分比、高度、航速數字一律使用 `MonoFont`（或附加 `fontFeatureSettings = "tnum"`）。

### 3.2 標準 8 階語意字體角色（對應 `FocusTypography`）

| 語意角色 | Material Style | 字體 | 字級 / 行高 | 字重 | 用途 |
|---|---|---|---|---|---|
| **Hero Timer / KPI** | `displayLarge` | `Mono` | `44.sp / 48.sp` | Bold | Cockpit 主倒數計時、Logbook 總時數 |
| **Route IATA Hero** | `displayMedium` | `Mono` | `28.sp / 32.sp` | Bold | 登機證 `TPE → NRT`、Dispatch 機場代碼 |
| **Screen Title** | `headlineMedium` | `Inter` | `24.sp / 30.sp` | Bold | 頂層分頁大標題（Logbook、Explore、Arrival） |
| **Sheet / SubView Title** | `titleLarge` | `Inter` | `20.sp / 26.sp` | SemiBold | `SubViewHeader`、BottomSheet 標題 |
| **Card Header** | `titleMedium` | `Inter` | `16.sp / 22.sp` | SemiBold | `IosGlassCard` 區塊標題（Step 1–4、圖表標題） |
| **Item Title / CTA** | `titleSmall` / `labelLarge` | `Inter` | `14.sp / 20.sp` | SemiBold | 列表主標、Primary/Secondary 按鈕文字 |
| **Body / Secondary** | `bodyMedium` / `bodySmall` | `Inter` | `14.sp` / `12.sp` | Normal | 說明文案、次要資訊、時間戳 |
| **Instrument / Badge** | `labelMedium` / `labelSmall` | `Mono` / `Inter` | `12.sp` / `11.sp` | SemiBold | 航班號、尾號、Chip 文字、Badge Pill |

> **執行規則**：畫面層（`ui/screens/*`）**禁止對字級做小數點覆寫**（如 `.copy(fontSize = 11.5.sp)`、`.copy(fontSize = 13.5.sp)`），僅允許切換 `fontFamily = MonoFont` 或 `fontWeight`。

---

## 第四章：色彩 Token 與對比度鐵律（Color & Contrast）

1. **零硬編碼色票**：所有背景、表面、徽章與文字顏色必須取自 `LocalLiquidPalette.current`。
   - 需於 `LiquidGlassPalette` 補齊語意 Token：`ticketSurface`（取代 `BoardingPassSheet` 寫死的 `0xFF1F222A`）、`radarBadgeBg`（取代 `Cockpit` 寫死的 `0xC60B0E14`）。
2. **亮／暗雙模對比保證**：
   - 主題選擇器（`ThemeOptionPill` / `OnboardingThemeCard`）色球內的選中勾勾，必須依該色球亮度使用 `themePal.accentOnFill` 或深色高對比底圈，**禁止寫死 `Color.White`**（修正 `TitaniumLight` 亮銀球上白勾看不清的問題）。
   - `IosPrimaryButton` 邊框在淺色模式改用 `palette.glassBorder`，不再寫死白色半透明。
3. **品牌不變色條款**：`Seat31FLogoMark` 與 `Seat31FWordmark` 嚴格引用 `Seat31FPeach` / `Seat31FPeachLight`（見 `BRAND_IDENTITY_V1.md`）。

---

## 第五章：觸控目標與互動人體工學（Touch Targets & Ergonomics）

1. **最低觸控目標**：所有獨立可點擊按鈕、返回鍵、圖示按鈕、表單列，最小點擊區域 **`48.dp × 48.dp`**（視覺外觀可為 `32–36.dp`，透過外層 `minimumInteractiveComponentSize()` 或隱形觸控墊擴張）。
2. **緊密膠囊列（Chip / Tab Strip）**：
   - 可點擊 Chip 最小高度 **`36.dp`**（`padding(horizontal = 12.dp, vertical = 8.dp)`）。
   - 登機證多航段切換條（`bp_leg_chip`）列高提升至 `40.dp`，每個可點擊航段膠囊水平內距至少 `10.dp`、垂直 `6.dp`，確保單手拇指可精準切換。
3. **壓按回饋統一**：所有可點擊卡片、Chip、按鈕一律使用 `iosPressClickable`（輕微回彈縮放 `0.96–0.97f`），取代無回饋或生硬水波紋的預設 `clickable`。
4. **座位清單順序統一**：全 App（Onboarding、Dispatch、Settings）統一以 **`31F` 置首**：`listOf("31F", "01A", "04K", "12A", "24C")`，呼應品牌核心座位並避免窄螢幕看不到 31F。

---

## 第六章：標準元件庫規範（Canonical Component Inventory）

全 App 僅允許以下標準元件，既有重複實作須逐步收斂整合：

| 元件類型 | 唯一標準元件 | 統一規格 | 需汰除／合併之重複元件 |
|---|---|---|---|
| **主／次按鈕** | `IosPrimaryButton` / `IosSecondaryButton` | 高 `50.dp`、`DsRadius.pill`、`14–15.sp` SemiBold | 合併 `OnboardingPrimaryButton`（`48.dp`） |
| **文字輸入框** | `DsTextField`（封裝標準 `OutlinedTextField`） | 高 `52.dp`、`DsRadius.md (16.dp)`、`tonalFill` 底、無未聚焦邊框 | 取代全 App 6 處複製貼上與 `OnboardingMonoTextField` |
| **篩選／選擇膠囊** | `DsChip`（封裝 `LiquidTonalSurface`） | 高 `>= 36.dp`、`DsRadius.pill`、Padding `12×8.dp` | 合併 `WalletTagChip`、`OnboardingSelectableChip` |
| **狀態徽章（不可點）** | `IosBadgePill` | `DsRadius.pill`、Padding `8×4.dp`、`11.sp` Mono | 取代 `AircraftProfileCard` 與 `Logbook` 手刻 `Box(CircleShape)` |
| **底部彈窗** | `DsBottomSheet`（`ModalBottomSheet` + `IosGlassSheetSurface` + `IosSheetGrabber`） | 頂角 `32.dp`、內容水平邊距 `16.dp` | 修正 `Settings` 國家／主基地裸用 M3 Sheet 的分裂感 |
| **浮動下拉選單** | `DsFloatingMenu` / `NarrowIosFloatingPopover` | `DsRadius.md (16.dp)`、`sheetBg (96%)`、`0.85.dp` `glassRimStart → glassBorder`、選項 `DsRadius.sm (12.dp)`、高 `>= 40.dp`、選中 `accentSoft` + 右側 `Check`；含搜尋框必備 `.imePadding()` 與 `BackHandler` | 已淘汰 `Dispatch` 裸 M3 `DropdownMenu` 與 `Settings` 重複下拉 Sheet（v1.1） |
| **液態拉條** | `LiquidGlassFatSlider`（`46.dp` 航電微晶星塵軌道） | 觸控與視覺統一 `46.dp` 真圓膠囊、**軌道內零文字**（讀數上置右側 `IosBadgePill`）；純白霧面水晶膠囊滑塊（`22×30.dp` 固定尺寸，無放大、無橘框、無尾線）；管內 48 顆極細微星塵（`0.65–1.25.dp`）固定於**全軌道世界座標（左疏右密）**做 360° 不規則柔和漂浮，滑塊往前拉時純粹線性揭露（零拉伸／零放大感）；4 級漸進震動回饋；Dispatch 時長採**黃金專注非線性曲線**（1/3=`1h30m`、2/3=`4h`）＋ 7 顆精簡快捷晶片（`30m/1H/2H/4H/8H/12H/20H`）＋ 拖曳防抖 120fps 絲滑 | 統一 Dispatch 時長、Cockpit 音量、Arrival 抵達評分、Logbook 票根評分 4 處拉條（v1.3.1 / #48） |
| **機棚主卡** | `AircraftProfileCard` | 採 `Column` 自然垂直排版（上排尾號、獨立 `68.dp` 飛機展示區、下排型號與分類），物理隔離零壓字；同心圓角對齊 `DsRadius.md / lg` | 淘汰舊版 `Box(146.dp)` 三層硬疊壓字（v1.3.1 / #53） |
| **確認對話框** | `DsConfirmDialog`（統一液態玻璃 Dialog） | `DsRadius.xl (28.dp)`、`sheetBg` + `glassRimStart` 邊框 + 膠囊按鈕 | 取代全 App 6 處原生 M3 `AlertDialog` |
| **主題選擇卡片** | `DsThemeOptionCard` | `DsRadius.md (16.dp)`、高 `54.dp`、色球 `24.dp` | 統一 `Settings` `ThemeOptionPill` 與 `OnboardingThemeCard` |
| **空狀態卡片** | `DsEmptyStateCard` | 單色線條圖示 + `titleMedium` + `bodySmall` + 可選 `IosPrimaryButton` | 取代 `ExploreAirports` / `ExploreWallet` 單行裸文字 |
| **次頁面標頭** | `SubViewHeader` | 返回箭頭精準左對齊 `16.dp`、`titleLarge` 單行省略、點擊區 `>= 48.dp` | 修正現行 `TextButton` 內距偏移 |

---

## 第七章：全 App UI 體檢總表（Full-App Audit Ledger）

以下為本次掃描全部 14 支 UI 檔案後抓出的 **18 項具體瑕疵**，已按嚴重度分級，供【技術總監】依序開立 Refactor PR 收斂：

### 🔴 P0 — 結構性、直覺性與可用性缺陷（優先處理）
1. **Settings 國家／主基地 Sheet 裸用 M3**：未包 `IosGlassSheetSurface` 與 `IosSheetGrabber`，與全 App 其他 4 個 Sheet 視覺斷裂（`ExploreSettingsSubView.kt`）。
2. **Onboarding 平行自製元件庫**：重寫按鈕、輸入框、Chip、主題卡，與主 App 規格不齊（`OnboardingScreen.kt`）。
3. **觸控目標過小**：`BoardingPassSheet` 多航段膠囊、`Onboarding` Chip (`32dp`) 與返回鍵、`Dispatch` 時間快捷膠囊點擊區不足（`BoardingPassSheet.kt`, `OnboardingScreen.kt`, `DispatchScreen.kt`）。
4. **水平軸線與標頭偏移**：`FocusTopBar` / Dock 左右 `18dp` vs 卡片 `16dp`；`SubViewHeader` 用 `TextButton` 導致返回鍵無法左對齊；`ExploreGlobeSubView` 底部留白 `92dp` vs 其他 `104dp`（`MainActivity.kt`, `ExploreHubScreen.kt`）。
5. **座位清單順序不一致**：Onboarding `31F` 置首，但 Dispatch & Settings `31F` 置尾，窄螢幕會被藏在右側捲軸外（`DispatchScreen.kt`, `ExploreSettingsSubView.kt`）。

### 🟡 P1 — 視覺對齊與 Design Token 漂移
6. **16+ 種圓角混用 & 破壞同心圓角**：`8, 9, 10, 12, 14, 15, 16, 17, 18, 20, 22, 24, 26, 28, 32dp` 散落各頁，卡片與內嵌元件弧度不平行。
7. **110+ 處硬編碼字級覆寫 & 過小微字**：大量 `8 / 9 / 9.5 / 10 / 10.5 / 11.5 / 12.5 / 13.5sp` 繞過 `FocusTypography`，中文實機可讀性差。
8. **非 4pt 格線的零散間距**：`3, 4.5, 5, 6.5, 7, 9, 11, 13, 15, 17dp` 遍布卡片與列表內距。
9. **Chip / Badge 8 種變體混用**：同類膠囊高度與 padding 不統一。
10. **搜尋輸入框 6 處重複複製貼上**：缺乏共用 `DsTextField`。
11. **`Explore` / `Logbook` / `Dispatch` 卡片內距漂移**：同一層級 `IosGlassCard` 出現 `12 / 14 / 15 / 18 / 22dp` 五種 padding。

### 🟢 P2 — Pixel-Level 微瑕疵
12. **硬編碼色票繞過主題**：`BoardingPassSheet` 票面 `0xFF1F222A`、`Cockpit` 雷達狀態膠囊 `0xC60B0E14`、兩處寫死 `"#F2AD84"` fallback。
13. **淺色模式高對比隱患**：`ThemeOptionPill` 與 `OnboardingThemeCard` 色球勾勾寫死 `Color.White`（在 `TitaniumLight` 亮銀球上辨識度不足）；`IosPrimaryButton` 邊框寫死白色。
14. **空狀態語言不統一**：Logbook 完整空狀態卡 vs Airports / Wallet 單行裸文字。
15. **6 處原生 M3 `AlertDialog` 風格割裂**：未統一升級為液態玻璃 `DsConfirmDialog`。
16. **寬螢幕 `FocusTopBar` 未套用 `widthIn(max = 720.dp)`**：平板／摺疊機展開時頂欄與下方卡片對齊失衡。
17. **列表分隔策略不一致**：`Logbook` 每筆紀錄獨立包 `IosGlassCard` 視覺過散，與 `Settings` / `AirportSearch` 群組清單風格不同。
18. **非 Mono 數字缺乏 `tnum` 防抖宣告**：數據刷新時細微水平位移。

---

## 第八章：建議給【技術總監】的落實路徑（分 2 階段 PR，零破壞）

為遵守「一 Issue 一 Branch 一 PR、diff 小到一次看得完」原則，建議將本憲法拆分為 2 個乾淨的實作 Issue：

- **Phase A — Design System Token & 共用元件基建（`DesignTokens.kt` + 統一 Primitives）**：
  - 建立 `ui/theme/DesignTokens.kt`（`DsSpacing`, `DsRadius`）與 `LiquidGlassPalette` 補齊 `ticketSurface` / `radarBadgeBg`。
  - 建置共用 `DsTextField`、`DsChip`、`DsBottomSheet`、`DsConfirmDialog`、`DsThemeOptionCard`、`DsEmptyStateCard`。
  - 修正 `MainActivity.kt`（TopBar / Dock `16dp` 對齊 + TopBar `widthIn(max = 720.dp)`）與 `SubViewHeader` 左對齊。
- **Phase B — 全畫面對齊收斂（Dispatch / Cockpit / Logbook / Explore / Onboarding）**：
  - 全 App 替換為 `DsSpacing` / `DsRadius` / `FocusTypography`（消滅 `<10sp` 與所有小數點字級覆寫）。
  - 統一座位順序（`31F` 置首）、加大 BoardingPass 多航段切換區與 Onboarding Chip 觸控區至合規標準、替換 Settings 裸 M3 Sheet 與 6 處 `AlertDialog`。

---

---

## 第九章：v1.1 補充修訂紀錄（已全數落實於 PR #46 / #47）

- **浮動毛玻璃選單統一（`DsFloatingMenu` / `DsFloatingMenuItem`）**：淘汰 `DispatchScreen` 裸 M3 `DropdownMenu`，全面對齊 `NarrowIosFloatingPopover` 之 `DsRadius.md (16.dp)` 外框、`DsRadius.sm (12.dp)` 選項列與選中勾勾風格。
- **卡片內橫向滑動列 Full-Bleed 統一（`Modifier.dsFullBleedHorizontal()`）**：卡片內所有 `LazyRow` 與 `horizontalScroll` 列延伸至卡片真實左右邊緣並搭配 `16.dp` 靜止對齊，消除硬切邊界；`Dispatch` 出發 ↔ 目的地交換鈕收斂為 `36.dp` `LiquidIconCircle`（釋放左右機場卡空間）。
- **設定頁地理選擇器與 Onboarding 1:1 統一**：設定頁國家／地區與主基地改為與 Onboarding Step 2 完全一致的熱門 Chips +「更多 ▾」`NarrowIosFloatingPopover`（淘汰重複下拉 Sheet），並補齊 `.imePadding()` 與 `BackHandler`。

---

## 第十章：v1.2 / v1.3 補充修訂紀錄（對應 Issue #48 / #49 / #52 / #53）

- **全 App `46.dp` 航電微晶星塵拉條與黃金專注曲線（v1.3.1 / #48）**：
  - 保留軌道內零文字原則（讀數上置右側 `IosBadgePill`），視覺軌道加厚至 `46.dp` 真圓玻璃膠囊（去塑膠感）、滑塊升級為固定尺寸 `22×30.dp` 霧面水晶膠囊（末端**不變橘框、不放大、無尾線**）。
  - 液態漸層填滿區內繪製 48 顆極微細星塵（`0.65–1.25.dp`），採**全軌道固定世界座標（左疏右密）＋ 360° 不規則有機漂浮與明滅**，拖曳時僅隨填滿遮罩線性揭露該位置既有星塵（**零橡皮筋拉伸感、零放大感、絕不單向往後衝**），並搭配 4 級漸進震動回饋。
  - `DispatchScreen` 專注時長導入**黃金專注非線性曲線**（`0%=15m, 33%=1h30m, 66%=4h, 85%=10h, 100%=20h`，自適應步進 `5m/10m/15m/30m`），下方快捷晶片精簡為 7 顆（`30m / 1H / 2H / 4H / 8H / 12H / 20H`），且拖曳中僅本地更新 UI、鬆手或防抖後才重算航線，確保 120fps 絲滑。
  - 原型檔留存：`prototypes/seat_31f_slider_lab.html`。
- **飛行中 `FocusTopBar` 捲動收合與防擠壓同步（#49）**：移除 `MainActivity.kt` 的 `&& !latestIsFlying` 限制，使飛行中頁面上方 `SEAT | 31F` Logo 捲動收合行為與主頁 100% 一致，並鎖定左側品牌區不換行、右側即時飛行藥丸單行省略。
- **私人包機／軍機真實本地時刻與 `BOARD NOW`（#52）**：移除寫死 `"09:00"`，改依出發機場時區與當下真實時刻計算出發／抵達 ETA，登機證 `BOARD` 欄位顯示 `NOW`。
- **機棚主卡防撞與全 App 文字防截斷收斂（#53）**：`AircraftProfileCard` 改為 `Column` 物理隔離排版；精簡冗詞與歸位資訊層級，美觀優先不硬塞。

*版本：`v1.3.1`（UI v1.0 正式定版 / FROZEN） ｜ 制定者：美術／體驗總監 ｜ 狀態：**正式定版生效**（納入 `GEMINI.md` 強制治理條款）。*
