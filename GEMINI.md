---
description: Focus Flight Android 專案 AI 協作規則與開發流程（Issue → Branch → PR）
---

# Focus Flight Android — AI 協作規則與開發架構

本專案採用與鳳尾手作一致的 **「Issue → Branch → PR」** 協作流程，並保留 **`HANDOFF.md` 接力層**（目前位於 `.gitignore`，用於本地跨對話窗銜接）。

---

## 1. AI 開工讀取順序（按需載入，不浪費 Context）

1. 若根目錄存在 `HANDOFF.md` → 優先讀 `HANDOFF.md`，確認目前進度、本地環境與待優化目標。
2. 確認目前的 git 分支與待辦 Issue（不要直接站在 `main` 上改功能）。
3. 僅在需要對照網頁版細節時，才讀取 `_web_reference/` 中對應的 JS/CSS 檔案。

---

## 2. AI 必須遵守的協作鐵律

- **不自己 merge、不直接 `push main`**，未經使用者明確指示不執行 `git push`。
- **一 issue 一 branch 一 PR**：diff 保持小到一次看得完；小／中任務 PR 寫 `Closes #編號`，大任務（Epic）第一版 PR 寫 `Part of #編號`。
- **不撞檔**：平行處理時，絕不讓兩個 agent 改同一個檔案。
- **保留後端與發佈設定**：絕不破壞 `applicationId = "com.aistudio.focusflight.kxfqzm"`、`app/google-services.json`、`CloudSyncRepository.kt`、`firestore.rules` 等已接好的設定。
- **善用 CI**：`.github/workflows/ci.yml` 會在 PR 開出時自動跑 `./gradlew assembleDebug`，幫你擋掉編譯失敗。
- **主動提點更專業的做法**：只要發現使用者正在用比較笨、重複手動、可自動化、或過度設計的方法，**務必直接提出並簡短說明更標準、省力的工程做法**。

---

## 3. 任務規模與 PR 規範

| 規模 | 說明 | PR 寫法 |
|---|---|---|
| **小任務** | 改間距、換色票、修文案／錯字 | `Closes #編號`（Merge 後自動關 Issue） |
| **中任務** | 單一畫面優化、元件重構、修 Bug | `Closes #編號` |
| **大任務（Epic）** | 跨多畫面改版（如 Liquid Glass 改版、5 套暖色主題） | 第一版 PR 寫 `Part of #Epic編號`，後續小修各自開小 Issue |

---

## 4. 驗收只看 3 件事

1. **看成品**：本機跑 Android Device Hub / Compose Preview 實際確認畫面與操作。
2. **看 CI**：GitHub PR 頁面是不是**綠勾**（`./gradlew assembleDebug` 通過）。
3. **看 Files changed**：確認沒有混進無關檔案或誤改後端設定。
