---
description: Focus Flight Android 專案 AI 協作規則與開發流程（Issue → Branch → PR）
---

# Focus Flight Android — AI 協作規則與開發架構

本專案採用 **「Issue → Branch → PR」** 協作流程，並以進版控的 **`PROJECT.md`** 作為專案架構與規格的單一事實來源（SSOT）。

---

## 1. AI 開工讀取順序（按需載入，不浪費 Context）

1. 優先讀 `PROJECT.md`，確認目前架構、版本、不可破壞邊界與待辦方向。
2. 凡涉及介面、排版、圓角、字級、色票或元件修改，**必讀** `docs/DESIGN_SYSTEM_V1.md`（UI 設計憲法）與 `docs/BRAND_IDENTITY_V1.md`（已鎖定品牌憲法）。
3. 確認目前的 git 分支與待辦 Issue（不要直接站在 `main` 上改功能）。
4. 僅在需要對照舊網頁版歷史細節、且本機存在 `_web_reference/` 時，才按需讀取對應檔案。

---

## 2. AI 必須遵守的協作鐵律

- **不自己 merge、不直接 `push main`**，未經使用者明確指示不執行 `git push`。
- **一 issue 一 branch 一 PR**：diff 保持小到一次看得完；小／中任務 PR 寫 `Closes #編號`，大任務（Epic）第一版 PR 寫 `Part of #編號`。
- **不撞檔**：平行處理時，絕不讓兩個 agent 改同一個檔案。
- **保留後端與發佈設定**：絕不破壞 `applicationId = "com.aistudio.focusflight.kxfqzm"`、`app/google-services.json`、`CloudSyncRepository.kt`、`firestore.rules` 等已接好的設定。
- **遵守 UI 設計憲法（`docs/DESIGN_SYSTEM_V1.md`）**：畫面層一律使用 `DsSpacing`、`DsRadius`、`FocusTypography`、`LocalLiquidPalette` 與標準共用元件（`DsTextField`、`DsChip`、`DsBottomSheet`、`DsConfirmDialog`、`DsThemeOptionCard`、`DsEmptyStateCard`、`DsFloatingMenu`）；禁止硬編碼魔法數字、禁止平行造輪子、禁止未修憲先改視覺系統。
- **效能與架構防坑守則（Anti-Bloat & 120fps Guardrails）**：
  - **動畫零重組**：動畫數值（`animateFloatAsState`、捲動 offset）一律延遲至 `graphicsLayer {}` 或 Draw 階段讀取，禁止在 Composition 或 `.layout {}` 拆箱導致每幀全樹重組。
  - **高頻狀態下沉**：倒數秒數、輸入框打字、手勢進度等高頻變動一律保留在局部 Composable State，禁止每秒／每字刷新整個 root `FocusFlightUiState`。
  - **防止大檔繼續膨脹**：`FocusFlightViewModel.kt`（~3,800 行）與 `AviationEngine.kt`（~2,965 行）已接近上限；新增大型玩法（如升級系統、任務成就、Pro 解鎖）時，必須優先拆成獨立 Controller／Engine 檔案，不要再把新邏輯全部塞進巨型單檔。
  - **以 Release 驗真機體感**：實機驗收流暢度一律編譯 `assembleRelease`（R8 + Baseline Profile），不可用 Debug APK 誤判掉幀。
- **善用 CI**：`.github/workflows/ci.yml` 會在 PR 開出時自動跑 `./gradlew assembleDebug`、`./gradlew assembleRelease` 與 `./gradlew testDebugUnitTest`，幫你擋掉編譯失敗、R8 混淆錯誤與核心邏輯回歸。
- **主動提點更專業的做法**：只要發現使用者正在用比較笨、重複手動、可自動化、或過度設計的方法，**務必直接提出並簡短說明更標準、省力的工程做法**。

---

## 3. 任務規模與 PR 規範

| 規模 | 說明 | PR 寫法 |
|---|---|---|
| **小任務** | 改間距、換色票、修文案／錯字 | `Closes #編號`（Merge 後自動關 Issue） |
| **中任務** | 單一畫面優化、元件重構、修 Bug | `Closes #編號` |
| **大任務（Epic）** | 跨多畫面改版（如 Liquid Glass 改版、主題系統重構） | 第一版 PR 寫 `Part of #Epic編號`，後續小修各自開小 Issue |

---

## 4. 驗收只看 3 件事

1. **看成品**：本機跑 Android Device Hub / Compose Preview 實際確認畫面與操作。
2. **看 CI**：GitHub PR 頁面是不是**綠勾**（`./gradlew assembleDebug` 與 `./gradlew testDebugUnitTest` 皆通過）。
3. **看 Files changed**：確認沒有混進無關檔案或誤改後端設定。
