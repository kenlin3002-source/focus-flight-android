# Brand Identity & Launch Experience Spec（三要素終極定案）

> **狀態**：品牌三要素（**`ENTING STUDIO`** × **Option C 舷窗 Logo** × **`SEAT | 31F` Barlow 標準字**）已 100% 定案；接下來確認 1.4 秒原生載入體驗後即可開分支實裝。  
> **母品牌**：`ENTING STUDIO`（設計資產存於 `D:\vibecoding-md\ENTING-Studio`）

---

## 1. App Logo 定案規格（Option C — 三元素極簡舷窗・唯一蜜桃窗點 F）

- **向量原始檔**：[docs/assets/app_logo_v1.svg](assets/app_logo_v1.svg)
- **核心構成**（僅 3 個純粹幾何元素，零漸層、零雜訊）：
  1. **修長方圓飛機舷窗框**：`rect(x=48, y=32, w=104, h=136, rx=38)`，線寬 `11`，色號 `#FAF7F4`
  2. **向上爬升單箭翼 `∧`**：`M 76 104 L 100 66 L 124 104`，線寬 `11`，色號 `#FAF7F4`
  3. **D/E 灰白短線 ＋ 唯一發亮蜜桃 F 窗點**：短線 `M 72 134 L 105 134`（線寬 `11`，`#FAF7F4` 32% 不透明度）＋ 圓點 `cx=127, cy=134, r=6.5`（唯一發亮色 `#F2AD84`）
- **背景基調**：純淨深曜石黑 `#0D0F14`
- **筆畫規範**：`stroke-linecap="round"`、`stroke-linejoin="round"`，與 `ENTING STUDIO` 折翼 `E` 完全共用同一把幾何筆觸，輪廓獨立不撞形。

---

## 2. 啟動體驗與載入動畫規劃（待實裝）

### 現況痛點（已定位）
1. **系統圓形醜圖示**：Android 12+ 系統 Splash 會將 `ic_launcher_foreground.xml` 裁成圓形，現有前景塞了整張花俏漸層圖導致顯示突兀。
2. **1–2 秒通用轉圈**：`MainActivity.kt` 在 `ui.isLoadingDb` 讀取離線 58,666 條航線資料期間顯示預設 `CircularProgressIndicator`（`載入航圖資料…`）。

### 升級目標（已定案：Mode 2 × Exit A）
1. **Adaptive Icon 與系統 Splash 統一**：
   - 背景改為純色 `#0D0F14`，前景改為純向量 Option C 舷窗（不帶漸層方框），並設定 `windowSplashScreenBackground = #0D0F14`，消除突兀圓形邊界。
   - 同步更新 App 頂部欄圖示與 Monochrome 單色圖示。
2. **原生 Jetpack Compose 啟動體驗（Mode 2 無縫微動 × Exit A 飛入左上角歸位）**：
   - **開場（Mode 2）**：無縫接棒系統純黑底上的靜態 Option C（零閃爍）→ `∧` 輕快上揚一次回落巡航定格、蜜桃 `F` 點微彈亮 → `SEAT | 31F`（`Barlow`＋蜜桃細豎線）與底部低調 `ENTING STUDIO` 浮現。
   - **等待期（取代轉圈圈）**：若較慢手機讀檔超過最小動畫時間，僅讓唯一蜜桃 `F` 圓點極克制微呼吸待命，絕不顯示 `CircularProgressIndicator`。
   - **進場轉場（Exit A）**：待 `ui.isLoadingDb == false` 且 CPU 釋放後觸發——文字退場，Option C Logo 以純 GPU `Modifier.graphicsLayer` 平滑縮小飛入 App 頂部欄左上角定位，同時主畫面卡片分層上浮就位；無音效、無波紋圈、無光暈、無 `Modifier.blur` 重耗特效，並支援系統關閉動畫時自動降級為 180ms 淡入。

---

## 3. App 品牌定案名稱與標準字：`SEAT | 31F`

- **桌面顯示名稱**：**`Seat 31F`**（8 字元，在各尺寸 Android 手機桌面皆穩穩單行顯示不截斷；Play Store 副標可搭配 `Seat 31F — Aviation Focus` / `Seat 31F — 飛行專注`）。
- **標準字體排印（T5 `Barlow` + Touch A）**：
  - 字體：`Barlow`（全大寫、字距 `+0.16em`，修長字形呼應修長舷窗比例）
  - 等高結構：`SEAT`（Regular 400，`#FAF7F4` 52%）＋ **極細 `1.5px` 蜜桃分隔豎線**（`#F2AD84` 78%）＋ `31F`（SemiBold 600，`#FAF7F4` 100%）
  - 色彩克制原則：文字本身不塗彩色，把視覺主焦點留給 Logo 裡唯一的蜜桃 `F` 靠窗圓點。
- **命名故事**：取自 **Airbus A320 經典最後一排右側靠窗位 `31F`**——背後無人打擾、貼近機窗與地平線，是最安靜的專注避風港；字母 `F` 同時呼應 Focus / Flight，也與 App 既有 `31F` 座位選項一致。
- **工程邊界（重要）**：實裝更名時**僅更改顯示名稱**（`strings.xml`、`Strings.kt`、商店上架名稱與 UI 抬頭），**絕對保留 `applicationId = "com.aistudio.focusflight.kxfqzm"`** 與 Firebase／Firestore 設定，確保登入、雲端同步與既有安裝完全不受影響。
