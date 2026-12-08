# EnderFrameLib 根本再設計プラン（Engine v3.5: 高速維持 × 拡張性・WPT 達成への抜本刷新）

> **更新日**: 2026-12-08（M9-4 を追加: 補間の状態〔論理の側 `StyleAnimator` と描画の側 `StyleMotionLog`/`MotionCurve` の 2 系統〕を 1 つの表へまとめ、描画の側の色の補間に `currentcolor` を追わせ、色の関数の中の `currentcolor` も使う時に解き、補間する複合値を型付きにする。同日 M7-6 完了・M7 完了: 登録表の中身を 100 件ごとの `PropertyTablePart{k}` に分け〔500 件でも全生成物 1,000 行以内〕、色の特例を宣言の表の `.colorKeyword` と群の色の印 3 表〔宣言・`currentcolor`・色の語〕へ移し、`StyleDiff` が `colorSpaces` の差を拾い、素の `currentcolor` を算出値で語のまま保って使う時に要素の色で解く〔CSS Color 4 §4.3。継承した影・縁取りが子の色になる〕。`@starting-style` の始まりは `StyleSource#resolve` の戻り値で渡し、擬似クラス・擬似要素の名前の表を `PseudoNames` へ分け、`generateCssSources` を相対の道でキャッシュ可能にした。同日 M7-5 完了: 算出値の数式を計算の木で記号のまま簡約する `CalcSimplifier`〔`min(100%, 500px)` を `calc(100% + 0px)` と誤って書いた 3 点の数の評価と最大 5 回の解き直しを廃止〕・宣言は解析のときに 1 回だけ確かめて前処理する `CompiledDeclarations.Builder`〔規則は前処理を持って生まれ、セレクタのリストで共有〕・値の文法の照合に値の大きさに比例する手数の上限 `ValueGrammar.Run`・登録表の文法は最初の照合で読む `ValueGrammar.lazy`。同日 M7-4c 完了: 箱の希少な入力 8 欄〔置換要素・`::marker` と番号・表の `span`・ポップオーバー・`::first-line`・`::backdrop`・覚えたスクロール量〕を不変の `BoxExtras` 1 つへ集め〔`BoxNode` の主な構築子 23→17 引数・欄 22→14〕、flex・grid の項目のブロック化〔文脈の符号の項目の印 `ITEM`。`display: contents` を通し、疑似要素も項目〕と `display: contents` の中のリスト項目の番号を直した。同日 M7-4b 完了: 無効化セットの範囲を規則の主語の特徴で絞る不変の `InvalidationScope`/`InvalidationTarget`〔子孫は的に合う要素だけ・兄弟は `+` の段まで〕・状態はビットごとの表・状態を決める 4 属性だけが状態の範囲を引く。合わせて `of S` の子孫の取りこぼしと、チャンクの頭の素通しの箱の余白の相殺の欠陥を直した。同日 M7 中間監査を受けて M7-5・M7-6 を新設: `CalcSimplifier` の AST 簡約・宣言二重検証解消・`ValueGrammar` バックトラック上限・`PropertyTable` 分割・`StyleGroupGen` 色特例と `colorSpaces` diff 整合・`currentcolor` 未解決保持・保守性整理。同日 M7-4a 完了: 字句から読む `SelectorParser`・条件のビット・CSSOM の直列化・DOM の `SyntaxError`。同日 M7-3b 完了: `@scope` の `:scope` の詳細度と根からの近さ・`@starting-style` の基盤・`unicode-bidi` の登録と `all` の除外・補間のチャネルを宣言の表の 1 つの表へ。同日 M7-3a 完了: 論理プロパティ 54 件を登録表の末尾に載せ、宣言の順のまま重ねて算出の前に確定した向きで物理へ写す。M7-3 を 3a・3b に分けた。同日 M7-2b 完了: 全 248 件に値の文法・色空間を保つ色・算出時の `calc()` 簡約・`display`/`aspect-ratio` の型付きの値。同日 M7-2a 完了: 宣言の表に値の文法を書き、解析のときに照合する）・2026-12-07（M7-1 完了: CSS プロパティの知識を宣言の表と Gradle の生成へ一本化。同日、M3g 完了・実エンジン全層監査を受けて計画を全面再構成。不必要・過剰な段を削除し、WPT 達成と機能拡張に耐える土台刷新 M7〜M9 を組んだ。旧計画全文は [`archive/09_plan_v3_through_m3g.md`](archive/09_plan_v3_through_m3g.md) へ退避）
> **対象**: `:core`（約 12.99 万行・780 ファイル。`core.*` / `common.*` / `api.*`）・`:core-gl`・`:core-vulkan`・`:core-desktop`・`:core-lwjgl`・組み込み MOD `:mod` の全体構造と v2.0.0 GA 配布範囲（GA 後の機能拡張は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md)）。
> **この文書の書き方（運用ルール 8）**: 本書は**状態表であり作業ログではない**。完了済みフェーズの記録・決定 A〜CP の経緯・§4.1 の旧内訳は [`archive/09_plan_v3_through_m3g.md`](archive/09_plan_v3_through_m3g.md) と [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) を参照する。

---

## 0. 現在地（2026-12-08）

| 項目 | 状態 |
| :--- | :--- |
| **完了済み** | **M0〜M2c**（ゲート先行・新スタイル・不変断片木・旧レイアウト経路削除）・**M3a〜M3d**（MOD 単一レンダラ化・`DisplayScene`・`multicol`・`PropertyTrees`）・**M4**（ホスト純化 `EngineView`）・**M5**（DOM 整理・1,000 行超クラス `0`）・**M3g**（M3g-1〜11 完了・CPU 疎/L1 タイル保持合成＋SWAR＋縮小ぼかし＋勾配 LUT・GPU 保持層・`will-change`・WPT 回帰 4 本修正済み）・**M3f 全段**（M3f-1〜6・9a/9b に加え、M3f-7 描画スレッドの補間継続・M3f-8 リモート画像の取得スレッド復号と `<img>` の固有寸法・M3f-10 完了ゲート）・**M7-0**（ラチェット適正化）・**M7-1**（CSS プロパティの宣言の表 `PropertySpecs`＋Gradle の生成 `generateCssSources`。1 プロパティ追加の手編集 `1` ファイル）・**M7-2a**（値の文法 `ValueGrammar`・数式の型・`@supports`・単位の無い数の px 扱いの廃止・`var()`/`env()`・`:root` の表の削除・`element.style`。WPT 構文 3,398→4,831）・**M7-2b**（文法 248/248・`CssColor`・`CalcSimplifier`・`CssDisplay`/`CssRatio`。WPT 構文 4,831→5,357）・**M7-3a**（論理プロパティの第一級化。宣言 300 件・`css-logical` 3→40/89・WPT 構文 5,357→5,780・段 1 9,151→9,162）・**M7-3b**（`@scope` の近さ・`@starting-style`・`unicode-bidi`・チャネルの表。WPT 構文 5,780→5,794・段 1 9,162→9,165）・**M7-4a**（字句から読む `SelectorParser`・条件のビット・CSSOM の直列化・DOM の `SyntaxError`。WPT 構文 5,794→6,074〔セレクタ 280/374〕・`selectors` の構文 0→13/15・段 1 9,165→9,191）・**M7-4b**（主語の特徴で絞る無効化 `InvalidationScope`/`InvalidationTarget`・状態のビットごとの表。1 万行の先頭の `li.a + li` で台帳 10,000→4 件以下・3,000 行の親の class で解き直し 6,001→606 以下）・**M7-4c**（希少な入力の `BoxExtras`・flex/grid の項目のブロック化・`display: contents` の中の番号。保持ヒープ 13.01→12.89 MB・段 1 9,191→9,194）・**M7-5**（記号の `calc()` 簡約・宣言の検証 1 回・文法の照合の手数の上限・文法の遅延読み。WPT 構文 6,074→6,079・`open` の確保 −0.1〜−4.2%・保持ヒープ 12.87→11.88 MB・コールドの `open` 417→403 ms）・**M7-6**（`PropertyTable` の分割・色の特例の宣言化と `colorSpaces` の差分・`currentcolor` の保持・`@starting-style` の明示の受け渡し・`PseudoNames`・生成の相対の道。**M7 完了**）・**M6b**（純 Java SFNT 書体・`:core` の LWJGL `0`）・**M6e**（動画 SPI）・**M6i ①〜⑥**（純 Java 分離器・OS デコーダ・DLL 削除・FFM 版・再生 API。残りは MOD 実機での API 操作確認のみ）・**M6c ①②核③⑤**（窓の口・Win32 FFM + DPI/IME/cursor/app-region/`WindowControls`・GL 口/LWJGL/FFM WGL・Vulkan FFM）・**M6d 核**（`:core-lwjgl`・`:core-glfw` 削除）・**M6j ①②③**（Wayland FFM + 自前枠 + EGL/Vulkan）・**M6g ①・一部⑤⑥**（WPT 段 1 計測・`AwtImageDecoder`/`DataUri`/ローカル画像制限）・**M6f ⑩**（非局所 CSS 再利用） |
| **廃止・統合** | **M3e を閉鎖**（M3e-3b・M3e-5・M3e-6 は M3g 後の ROI が低く重複・逆効果のため削除。実バグの **M3e-4** と有効な層単位カリングの **M3e-9** のみ **M9-1** へ吸収） |
| **次の一手（優先順）** | **1. M8: レイアウトとテキストの抜本刷新**（M7 は 2026-12-08 に完了。次は M8-1〔共通サイジング核とコンテキスト付き `MinMaxContext`〕。共通サイジング核・`MinMaxContext`、論理座標系と縦書きハック撤去、IFC 全体インライン・行レベル Bidi・`TextShaper`/WOFF2/GSUB、`BreakToken` 断片化と `Multicol.Slice` 撤去、Grid §11・Table 修正）→ **2. M9: 描画・シーン・合成の統一と拡張性刷新**（祖先クリップ・ルート分離・M3e-4・M3e-9、保持層単一プロトコル化、型付き `DrawOps` 命令列と視覚 CSS 基盤、補間の状態の一本化 M9-4）→ **3. M6（スリム化・GA 配布）**: M6a（Minecraft 分離・Bulix 改名・alpha）→ M6f（`api.ui` 刷新・購読寿命リーク解消・beta）→ M6j ④⑤（Wayland 仕上げと既定切替）→ M6g（M7〜M9 上での WPT 段 1 引き上げ・対応表・ファズ・入力防御）→ M6h（`bulixengine/bulix` 分離・macOS CI・Chrome 互角・RC → v2.0.0 GA）。※`M6a` の改名は並行作業の無い時点で M7 前・M9 後のどちらで行ってもよい（履歴の追いやすさ重視なら M9 後、早期 alpha 公開重視なら M7-0 直後） |
| **性能の現在地（2026-12-07・`9f4ff5d2` 実測）** | **M3g 動画（900×600）**: CPU `showcase`（`backdrop-filter` 込み）実時間 **13.7 ms**（約 73 fps）・1 スレッド CPU 55.6 ms（Chrome `--disable-gpu` 49.4 ms・29.1 fps に対し実時間・fps で優位）・保持ヒープ差 +2.9 MB・確保 0.35 MB。GPU 重い動く層 GL 実時間 **0.109 ms**。<br>**`memoryAndLatencyGate`（3 回中央値・全行上限内）**: `showcase open` 12.2 ms・`resizeexact` 7.77 ms・`voidwave open` 36.5 ms・`fontsize` 31.1 ms・`inherited` 4.59 ms・`large-list-8000:child` 1.89 ms・`scroll` 1.16 / 1.30 ms・`card-grid-3000:scroll` 3.74 ms・`animate` 13.2 ms・ヒープ 12.70 / 2.44 MB・保つ画素 7.92 / 16.6 MB（M7-2b 後のヒープ 13.11 / 2.47 MB。色空間の欄の分。M7-3a 後 13.09 / 2.48 MB・`showcase open` 13.5 ms。M7-3b 後 13.11 / 2.44 MB・`showcase open` 13.0 ms・全行上限内。M7-4a 後 12.96 / 2.46 MB・`showcase open` 10.9 ms・全行上限内。M7-4b 後 13.01 / 2.43 MB・`showcase open` 10.7 ms・`class2000` 8.6 ms・全行上限内。costGate は全 56 行通過〔`open` の確保は HEAD と同じ回で比べて −0.2〜−5%〕。costGate の小さな文書の `open` は HEAD と交互に比べて +11〜12 KB〔+1.7〜1.9%。文書の `<style>` のセレクタを字句から読む分〕で、基準値は HEAD でも既に +7% ずれていた 2 行だけ書き直した。M7-4c 後 12.89 / 2.41 MB・`showcase open` 10.7 ms・`class2000` 9.4 ms・全行上限内。costGate は `hud_test text` の 2 行が HEAD と同じ回で比べて確保 −4.6〜−4.9%〔箱が小さくなった分〕で基準値を書き直し、他は全通過。M7-5 後 11.86 / 2.34 MB〔HEAD と同じ回で 12.87→11.88 MB。減ったのはプロセスで共有する字句の記憶 `CssSyntax.VALUE_CACHE` の満ち具合: style 属性の宣言を 2 度照合しなくなり、覚える値が減った〕・`showcase open` 10.6 ms・`class2000` 8.8 ms・全行上限内。costGate は全 56 行通過〔`open` の確保は HEAD と交互に比べて −0.1〜−4.2%・showcase −2.5%〕。コールド JVM の showcase `open` は HEAD と交互 7 回の中央値で 417→403 ms） |
| **WPT の現在地（2026-12-08）** | 段 1 **`9,200 / 21,018`（43.8%）**・段 2 **`777 / 2,747`（28.3%）**（M7-6 で `currentcolor` の 7 本: `border-color-011/012`・`box-shadow-currentcolor`・`currentcolor-002`・`t44-currentcolor-inherited-c`・`color-stop-currentcolor`・`text-shadow/currentcolor`）・構文と算出値 **`6,079 / 10,637`**（`WptParsingRatchetTest`。M7-5 で `conic-gradient` の角度と割合の混ざった `calc()` 5 件。M7-4a でセレクタの `test_valid_selector` 系 374 件を表に加えた。M7-2a 前 3,398・M7-2b 前 4,831・M7-3a 前 5,357・M7-3b 前 5,780・M7-4a 前 5,794・M7-5 前 6,074）。M7-4c で `css-flexbox` 794→796・`css-grid` 616→617（`flexbox-with-pseudo-elements-003`・`intrinsic-width-orthogonal-writing-mode`・`subgrid/repeat-auto-fill-007`。`css-display` 79/168・`css-pseudo` 87/230 は据え置き: 残りは JS で組み替える動的な試験・`run-in`・`::first-letter`・`::marker` の `content`）。`selectors` は 156→173/770（構文 0→13/15。残り 2 本は JS の繰り返しで作る `parse-anplusb` と、抜ける件数が分母に足りない `has-disallow-nesting`）。`css-cascade` の reftest は 23/41 のまま（残りは `bdo` の並べ替え〔行レベルの Bidi。M8〕・`revert-layer`・シャドウ DOM・`!important` とアニメーション。`@scope`・`@starting-style` の試験は JS）。主要ボトルネック: `CSS2`（3,246/6,133）・`css-writing-modes`（205/1,210）・`css-text`（510/1,476）・`css-grid`（617/1,468）・`parsing`（273/628）・`css-logical`（40/89。残りは JS の試験と物理の側の欠陥）・`css-backgrounds`（138/490）・`css-masking`（140/505）・`css-transforms`（363/915）・`filter-effects`（176/372） |
| **決まっていること** | 名前 **Bulix**・groupId/パッケージ `io.github.bulixengine`（Central Portal Verified 済み）・成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}`・公開型 `BulixEngine`・開発枝 `dev` / 配布生成枝 `main`・GA は依存 0（Windows/Wayland 単体と MOD は LWJGL/JNA/同梱ネイティブ `0`、X11/macOS 窓は `:core-lwjgl` へ隔離）・凍結例外 `0 行`・`1,000 行超クラス 0` |

---

## 1. 実エンジン構造監査と計画抜本再編成の根拠（2026-12-07）

M3g までで「単一フレームとアニメーション時の実行速度・メモリ」は目標水準に達した一方、実コード全層（CSS/DOM/Box・Layout/Text・Paint/GPU・Host/API/Ratchet）を監査した結果、**このまま WPT 達成と機能追加を続けると構造的に破綻・手戻りする 5 つの根本ボトルネック**が判明した。

### 1.1 実コードで確認された 5 つの根本的拡張性ボトルネック

| # | 層・対象 | 実コードで確認された構造問題 | WPT・機能拡張への実害 | 解決フェーズ |
| :---: | :--- | :--- | :--- | :---: |
| **1** | **CSS・スタイル・箱の木**（`core/css`, `core/box`, `core/dom`） | ① 1 プロパティ追加に手編集 **8〜14 ファイル**＋Gradle 未統合の手動コード生成 2 本（最大 16 ファイル）。生成物 `StyleProperties`（493/600 行）・`VisualStyle`（439/600 行）が 600 行ラチェット衝突寸前で、`ShorthandExpanders`(657)・`SelectorParser`(619)・`LengthResolver`(693)・`CssSyntax`(756) は余白 `0`。<br>② `CompiledDeclarations.accepts()` が長さ・数値・リストを検証せず（`@supports` も素通り）、単位無し非ゼロ数を `px` 解釈、文字列中心の値、`calc()` 未簡約、8bit sRGB 即時潰しと `currentcolor` 早計解決。<br>③ `LogicalProperties` がカスケード途中で早計展開し `PropertyRegistry` 未登録。`StyleAnimator` と `StyleMotion` にアニメーションが二重化。<br>④ `SelectorParser` の手書き文字走査、`InvalidationSets` の対象特徴フィルタ欠如（`stateCache` 上限 64 に 12bit 状態が入らず、`siblings.indexOf()` が O(N)）、`BoxNode` 23 引数コンストラクタと `BoxKind`/`Display` の不整合、`HtmlCSSStyleDeclaration` の `;` 分割と `--custom` 小文字化 | `parsing` 121/628・`css-logical` 2/89・`css-color`/`values` 停滞。新規プロパティ追加のたびに生成サイズ上限・手同期漏れ・誤フォールバックが発生 | **M7** |
| **2** | **レイアウト座標系・縦書き・共通核**（`core/layout/fragment`, `core/box`） | ① `ConstraintSpace`・`LayoutFragment`・`BoxGeometry`・`Floats.Space` が 100% 物理座標。<br>② 縦書きは `OrthogonalBoxes`（合成箱）→ `DerivedStyles.verticalAxisStyle()`（`Style` を `Map<String,String>` へ逆直列化して物理名入替・再パース）→ CSS `rotate`/`matrix` 変換 → `TextRunPainter` の 1 字回転ハック。<br>③ `vhea`/`vmtx`/`VORG` と中央/漢字ベースライン不在、直交境界越え OOF 破綻、`Floats`/`Table`/`Multicol` の RTL 欠落、6 エンジン間のサイジング・OOF 重複、`MinMaxContext.NONE` 空実装 | `css-writing-modes` 198/1,210（1,012 件失敗）。縦書きと RTL と OOF と固有寸法計算が構造的に噛み合わない | **M8-1・M8-2** |
| **3** | **インライン・Bidi・テキスト成形**（`core/layout/fragment/Inline*`, `core/text`） | ① `BidiText.toVisual` がレイアウトで一切呼ばれず `TextRaster` 描画時のみ（`baseRtl=null`）。<br>② 空白畳み込みがテキスト節単位、`overflow-wrap` が `StyleFacts` で計算されつつレイアウト未使用、`hyphens`(`&shy;`) 未実装、インライン内 float がブロック強制分断/非浮動化、`vertical-align` が葉へ平坦化、UTF-16 `charAt()` サロゲート欠陥、`letter-spacing` 節末誤減算。<br>③ `TextShaper` 抽象・WOFF2（Brotli）・GSUB/GPOS マーク配置が不在 | `CSS2` 3,171/6,133・`css-text` 497/1,476。行折り返し・双方向・合字・縦書き文字・Web フォントの WPT を構造的に通せない | **M8-3** |
| **4** | **断片化モデル**（`Multicol.Slice`・`ConstraintSpace.Extra`） | 無限高の列帯を組んでから後処理で切る `Multicol.Slice` は、`border`/`padding`/`overflow`/OOF/`::marker`/Flex/Grid/Table/入れ子 multicol を一切分割不可。`ConstraintSpace.Extra` が排他スロット（`TableBorders \| GridSubgrid \| Multicol.Slice`）で合成不能 | `css-multicol`・`break-before/after/inside`・`orphans`/`widows` へ拡張できない行き止まり | **M8-4** |
| **5** | **描画命令・保持合成・CPU/GPU 課税**（`core/paint`, `core/kernel/gpu`） | ① `DrawOps`/`MetaWords`/`OpItem` に DOM/UI の死んだ荷物（`events`・`title`・`transition*`・フォーム部品 `ElementType`）が混在し、多段勾配を N 命令へ分割（CPU で再合体、GPU は N パス）。<br>② `Painter` に旧 `ScrollRetain`/`GpuScrollLayers` と M3g `RetainedLayers` の 2 系統が並存。<br>③ 1 フレーム最大 5 回以上のシーン走査、`WalkSupport#layerSpecFor` 毎フレーム `ClipShape` 再パース、32 層 `SceneChunk` 粗カリング（M3e-9）、`SceneWalker.Group` の祖先クリップ欠如（`backdrop-filter-nested-border-radius-clip-2`）、`html` ルート群未分離（`mix-blend-mode-root-element-group`）、`LayerEffects` の `hasSelf` 結合、`LayerCost` の文字列走査＋CPU 重み流用、`CpuLayerStore#below` の永続 `translucentRead` ラッチ、CPU/GPU 間の 8〜12 ファイル課税 | 視覚 CSS（`mask-composite`・`background-clip: text`・複雑 `clip-path`・SVG `filter`・3D 変形）を足すたびに CPU/GL/Vulkan 全層に波及し、二重プロトコルがバグ温床になる | **M9** |

加えて、**ラチェットと残段の歪み**も監査で確認された: `:core ≤ 120,000 行` 目標は決定 CF（純 Java 動画/書体/窓）により既に `129,873 行` で超過済み、`StaticStateRatchetTest` が不変表 `IMMUTABLE_TABLE`（41 行）を可変上限に数え、M3f-7 の描画スレッドスクロールと M6c/M6j の一部装飾は ROI に対して過剰、M6a ① の `SafeHttpClient` と MOD の旧モジュール依存は既に整理済みだった。

### 1.2 削除・縮小・延期した段（不必要・過剰な段の整理）

| 対象 | 処置 | 理由 |
| :--- | :---: | :--- |
| **M3e-3b**（直線枠線・輪郭の `Ring` 化） | **削除** | 軸平行矩形は既に CPU `Arrays.fill`・GPU 4 インスタンス一括描画で高速。`OP_STROKE` 化は GPU フラグメント負荷を増やし、保持層上では無意味 |
| **M3e-5**（CPU 層閉じの通過統合） | **削除** | GPU `FX_FRAG` は既に統合済み。CPU は M3g-4/8 で解消済みで、非保持 `clip-path` グループのためだけに組む ROI が低い |
| **M3e-6**（`TileQueue` 費用見積り並列閾値） | **削除** | M3g-4（`MAX_LANES=6`）・M3g-5（`LayerCost`）・M3g-6（`TileCompositor`）で解決済み。第 2 の並列重みモデルを作ると二重管理になる |
| **M3e-4**（影ぼかし角）・**M3e-9**（層単位カリング） | **M9-1 へ統合（M3e 閉鎖）** | M3e-4 は実仕様バグ、M3e-9 は層単位カリングの欠如であり、Phase M3e を閉じる代わりに M9-1 で処理 |
| **M3f-7 の描画スレッドスクロール** | **削除（Track P へ延期）** | CPU スクロールは既に `1.16〜1.30 ms`、JS 長時間タスクも無い。二重スクロール所有者は状態爆発を生み `standaloneHostHoldsNoInputState` とも衝突する。補間継続（`StandaloneHost#draw` への `nowMs` 受け渡し）のみ実施 |
| **M3f-8**（非同期画像復号）のホスト実行器注入 | **縮小** | MOD（`WebImages`）は既に対応済み。`:core` も `HttpImageFetcher` が別スレッドで取得済みなので、同ワーカー内での復号完了と `PaintServices.intrinsicSize` 接続に絞る |
| **M3f-10** の GC `≤ 16.7 ms` ゲート | **スコープ修正** | MOD の最長 21.8 ms は Minecraft 本体側の G1 Old GC 起因でありエンジン変更では動かないため、`:core` 単体へ限定 |
| **M6c ② 残りの Win32 装飾・M6j ④ `xdg_popup`** | **Track P へ延期** | Win32 DWM 透過背景・HTML/画像クリップボード・OS ポップアップ・部分 DIB 転送、Wayland `xdg_popup` は GA・WPT・依存 0 の必須条件ではない |
| **`:core ≤ 120,000 行`・`IMMUTABLE_TABLE` 算入・生成コード 600 行制限・過剰ラチェット** | **廃止・適正化（M7-0）** | 拡張性と純 Java 化（決定 CF）に逆行する規約を外し、不変の層境界・競合防止・性能ゲートだけを残す |

### 1.3 新設計決定（決定 CQ〜CZ。旧決定 A〜CP はアーカイブ参照）

| # | 決定 | 反映先 |
| :---: | :--- | :---: |
| **CQ** | **CSS プロパティ知識を宣言的 `PropertySpec` と Gradle 統合・分割コード生成に一本化する**: 手動スクリプト実行と手編集 8〜14 ファイル構造を廃し、単一の宣言定義からスタイル群・型付き公開 API・検証・シリアライズを生成し、生成物は 600 行ラチェット衝突しない粒度へ分割する | M7-1 |
| **CR** | **パース時文法検証・構造化値/色・算出時 `calc()` 簡約を導入する**: `CompiledDeclarations` と `@supports` に型/文法検証を通し、単位無し非ゼロ数値の `px` 解釈を廃止、`CssColor` で色空間と未解決 `currentcolor` を保持し、レイアウト/描画が再パースする値を構造化して保持する | M7-2 |
| **CS** | **論理プロパティを第一級化し、アニメーションとカスケードの不整合を解く**: 論理プロパティを `PropertyRegistry` に登録し `StyleFinalizer` で `writing-mode`/`direction` 確定後に物理展開する。`StyleAnimator` と `StyleMotion` のチャンネル定義を統合する | M7-3a・M7-3b |
| **CT** | **レイアウト座標系を論理化し、縦書き 4 層ハックを完全撤去する**: `WritingDirectionMode`・論理矩形/余白・`WritingModeConverter` と共通サイジング核を導入し、`OrthogonalBoxes`・`DerivedStyles.verticalAxisStyle()`・1 字回転ハックを削除、`vhea`/`vmtx`/縦書きベースラインを実装する | M8-1・M8-2 |
| **CU** | **IFC 全体インライン解析・行レベル Bidi・`TextShaper` 基盤へ移行する**: テキストノード単位の空白正規化と描画時のみの Bidi をやめ、IFC 全体の文字・空白・Bidi・書記素・`TextShaper`（WOFF2・GSUB/GPOS）・インライン内 float・部分木 `vertical-align` を組む | M8-3 |
| **CV** | **`Multicol.Slice` を廃し、LayoutNG 型 `BreakToken` 断片化へ刷新する**: `ConstraintSpace` の排他 `Extra` スロットを廃止し、`BreakToken` による中断・再開型レイアウトへ移行して `break-*`・`orphans`/`widows`・入れ子 multicol・全コンテナ断片化を可能にする | M8-4 |
| **CW** | **保持層プロトコルを一本化し、型付き `DrawOps` と祖先クリップ整合を確立する**: 旧 `ScrollRetain`/`GpuScrollLayers` を `RetainedLayers` へ統合し、`DrawOps` から DOM/UI 荷物を剥がして型付き命令列・単一多段勾配命令へ刷新し、祖先クリップとルート分離で CPU/GPU を揃える | M9 |
| **CX** | **M3e を閉鎖し、M3f・M6c/M6j の過剰段を整理して本流をスリム化する**: 効果の薄い近道と二重スクロール所有者を削り、WPT と拡張性に直結する M7〜M9 に集中する | M3f・M9-1・Track P |
| **CY** | **コード品質を損なうラチェットだけを解除し、構造境界の番人は厳守する**: `:core` 総行数上限・不変表カウント・生成コード行数制限・誤爆正規表現を外す一方、層 DAG・可変 static 統制・論理/描画分離・`CrossFrameStateRatchetTest` は維持する | M7-0・§5 |
| **CZ** | **性能・正しさゲートの非退行を全段で厳守する**: M7〜M9 の全ステップは、M3g 後の性能水準（`memoryAndLatencyGate`・`costGate`・M3g CPU/GPU 動画性能）・`FrameOracle`・3 者画素一致を後退させずに進める | §4・§5 |

---

## 2. アーキテクチャ原則と中間表現の契約（Engine v3.5）

### 2.1 8 つの設計原則

1. **入力と出力の完全分離（不変の `LayoutFragment`）**: レイアウトは `(BoxNode, Style, ConstraintSpace, BreakToken) → 不変の LayoutFragment` の純粋関数とし、可変な途中状態を断片木に残さない。
2. **群で共有する型付き不変スタイル（M1 基盤＋構造化値）**: 継承性・利用箇所ごとの不変群（`InheritedStyle`・`BoxGeomStyle`・`VisualStyle` 等）を維持しつつ、生文字列の再パースを廃して構造化値・構造化 `CssColor`・簡約済み `calc()` を持つ。
3. **階層的・数値 ID の `DisplayScene`**: `SceneEmitter` が `(LayoutFragment, 最新の BoxNode)` から親相対の `DisplayScene` を構築し、動的値（スクロール・補間・`will-change`）は `PropertyTrees` に分離する。描画は DOM を読まない。
4. **単一のメモ化言語・プロセスグローバル状態ゼロ**: 変更検知の入口はビューに閉じた追記専用の `ChangeLedger` のみ。DOM の汚れ印（`DIRTY_*`）や版番号カウンタを禁止し、状態は全て 1 ビュー（`EngineView`）に閉じる。
5. **単一レンダラ・論理と描画の完全分離**: `:core` の単一経路（RHI + CPU）に統一し、`LogicLoop` が確定した不変 `RenderFrame` のみを描画スレッドが参照する。
6. **宣言的単一ソース＋Gradle 統合コード生成（M7 新設）**: CSS プロパティ定義を `PropertySpec` へ一元化し、スタイル群・型付き公開 API・検証・シリアライズの重複手編集をなくす。
7. **論理座標・IFC 全体成形・`BreakToken` 断片化（M8 新設）**: レイアウト内部を論理軸で統一し、インラインは IFC 全体で Bidi・空白・成形を解き、断片化は上からの `BreakToken` で表現する。
8. **型付き `DrawOps` と単一保持合成プロトコル（M9 新設）**: 描画命令から DOM/UI 荷物を除いて視覚プリミティブへ純化し、保持層プロトコルを `RetainedLayers` / `LayerStore` の 1 本へ統合する。

### 2.2 5 層の単方向アーキテクチャ（Engine v3.5）

```text
┌────────────────────────────────────────────────────────────────────────────┐
│ L5: Host & View (`common/EngineView`, `LogicLoop`, `StandaloneHost`,       │
│     `WindowSystem`, `InputRouter`, MOD `SessionContext`/`MinecraftHost`)   │
│     所有物: DOM・ScrollState・StyleMotion・InputState → commit(RenderFrame)│
├────────────────────────────────────────────────────────────────────────────┤
│ L4: Scene, Compositor & Raster (`core/paint/*`)                            │
│     L4a `SceneEmitter`: (LayoutFragment, 最新の BoxNode) → DisplayScene    │
│         型付き DrawOps（M9）・PropertyTrees（transform/clip/effect/scroll） │
│     L4b 単一保持合成: `Layerization` → `RetainedLayers` → `LayerStore`      │
│         (`CpuLayerStore` 64×64 L1 タイル+SWAR / `GpuRetainedLayers` 共有)   │
│         CPU `SoftwareRenderBackend` / GPU `GpuRenderBackend` (GL / Vulkan) │
├────────────────────────────────────────────────────────────────────────────┤
│ L3: Pure Logical Layout (`core/layout/fragment/*`)                         │
│     (BoxNode, ConstraintSpace[論理軸], BreakToken) → LayoutFragment        │
│     共通サイジング核・`LayoutCache`・コンテキスト付き `MinMaxContext`        │
├────────────────────────────────────────────────────────────────────────────┤
│ L2: DOM, ChangeLedger, CSS & BoxTree (`core/dom`, `core/css`, `core/box`)  │
│     `PropertySpec`（Gradle 生成）・文法検証・構造化値・論理プロパティ解決     │
│     (DOM, 凍結 ChangeLedger, 前回の木) → BoxNode (+ BoxExtras)              │
├────────────────────────────────────────────────────────────────────────────┤
│ L1: Text/Shaping, Media, 2D/3D & RHI (`core/text`, `core/media`,           │
│     `core/raster`, `core/scene3d`, `core/kernel/gpu/rhi`)                  │
└────────────────────────────────────────────────────────────────────────────┘
```

### 2.3 中間表現と記憶の予算

DOM の後、バックエンドの前に置く中間表現は **3 段（`BoxNode` → `LayoutFragment` → `DisplayScene`）** のまま維持する。表外の鍵や持ち越しを足す場合は先に本表と `cross-frame-state.txt` を更新する。

| 層 | 中間表現 / 記憶 | 記憶の鍵 | 備考・更新予定 |
| :---: | :--- | :--- | :--- |
| **L2** | `BoxNode`（`layout` ビュー共有） | 凍結 `ChangeLedger` の `touches`＋親継承群 `==`＋`InheritanceRecipe` | 希少欄は `BoxExtras`（M7-4c。どれも持たない箱は共有の `NONE`）。項目の印は文脈の符号 `context` |
| **L2** | —（`StyleSource#sharing`） | 1 回の箱の木組立の間だけ `(親 Style ==, MatchedRules, hidden, 寸法容器 ==)` | 組立終了時に破棄（持ち越しなし） |
| **L3** | `LayoutFragment` / `ChunkedFlow` | `(BoxNode ==, ConstraintSpace 値等価, BreakToken 値等価)`・`FlowChunk.slots`(4)・`MinMaxSizes` | M8-1 で `MinMaxContext` 鍵化、M8-4 で `BreakToken` 追加 |
| **L4a** | `DisplayScene` / `PropertyTrees` | `(LayoutFragment ==, 最新の BoxNode ==)`・`FlowChunk ==`（`PropertyTrees` は不変値共有） | M9-2 で祖先クリップ鎖・`Effect` 連携を整理 |
| **L4b** | `RetainedLayers` / `LayerStore` | `(Layerization.Shape 鍵列, dpr)`＋差分範囲 `LayerDamage`（`BackdropRecord` は要素 id ごと） | M9-2 で旧 `ScrollRetain`/`GpuScrollLayers` を統合廃止 |
| **L4c** | `HostContentCollector` | `(PropertyTrees ==, 聞くホスト ==)` | 実装済み |
| **L1** | `TextMemo` / `DeclarationMemo` / `RuleSet` / `paintMemo` | 書体 `==`＋文字列＋整形指定 / `(プロパティ添字, 字句)` / `RuleSet ==` / `Style ==` | 実装済み（M7-2b で構造化値へ拡張） |

*(注: `RELAYOUT` 時の `StyleSource.history`・アンカーの `ANCHOR` 履歴・`StackingMotion` の `MOTION` は「記憶」ではなく論理側が `BoxNode` へ渡すフレーム入力であり、描画側はその不変値を読むだけである。)*

### 2.4 今の実装の要点（2026-12-08）

- **モジュール構成**: `:core`（Java 21・エンジン本体）・`:core-gl`（Java 21・`GlApi` 抽象 GL 描画器）・`:core-lwjgl`（Java 21・LWJGL GL/GLFW 実装）・`:core-vulkan`（Java 25・FFM Vulkan 1.1）・`:core-desktop`（Java 25・FFM Win32/WGL/Wayland/OS 動画復号）・`:mod`（Java 21・NeoForge 1.21.1。`MinecraftHostSurface` が `:core-gl` で描画）。詳細は [`../ARCHITECTURE.md`](../ARCHITECTURE.md)。
- **論理と描画の境界**: `EngineView` が変更を `ChangeLedger` へ積み、`LogicLoop`（窓はワーカー・MOD は 2 本共有ワーカー・テストは呼び手スレッド）が `V3Frame`（`BoxTreeCompiler` → `FragmentLayout` → `SceneEmitter`）を解いて不変 `RenderFrame` を `commitFrame` で公開する。描画スレッドは `committedFrame()` のみを読み、`SceneWalker` → `SoftwareRenderBackend`（M3g 64×64 疎タイル＋L1 合成＋SWAR）または `GpuRenderBackend`（M3g テクスチャ保持＋`RectStream`）で描く。
- **画像**: リモート画像は `HttpImageFetcher` の取得スレッド（呼び手が注入する実行器、無ければ自前の 4 本）で復号まで済ませ、描画スレッドは復号済みの値を読むだけ。`<img>` の固有寸法は `ImageProvider#intrinsicSize`（data:・ローカル・クラスパスはヘッダだけを読む `ImageHeader`、リモートは届いた値、MOD は `PaintServices.intrinsicSize`）を `ReplacedInput` が読み、届いたら `EngineView#imagesArrived` が `ChangeKind.REPLACED`（箱だけ組み直す）を台帳に積む。data:・ローカルの画素の復号は最初のフレームの決定性のため初回使用時に同期のまま（M3f-8・決定 BZ）。
- **描画スレッドの補間**: `StandaloneHost#draw(backend, nowMs, force)` は論理のワーカーが止まっていても、補間・アニメーションが動く間は確定済みのフレームを `RenderFrame#at(nowMs)` で描き進める（M3f-7）。
- **CSS プロパティの知識（M7-1）**: 唯一の出所は `core/src/cssgen` の宣言の表 `PropertySpecs`（初期値・継承・値の型・補間・無効化・展開・キーワードの列挙・算出値の群・公開 API の群と関数の形・`opaque`・受理と正規化の関数）。`:core:generateCssSources`（`compileJava` の前）が `core/build/generated/sources/css` へ登録表の中身 `PropertyTable`（100 件ごとの `PropertyTablePart{k}` に分け、500 件でも全生成物が 1,000 行以内。M7-6）・名前の定数 `CssProperty`・コンパイル時定数の添字 `CssPropertyIndex`・型付き 7 群（値の文字列化 `cssText` と差分 `diff` を群ごとに持つ）・`StyleProperties`/`StyleDiff`（振り分けだけ）・`api.ui.style` の `Keyword`/`*Properties` を生成する。生成物はリポジトリに置かず、番人は本体と同じく走査する。手書きの `PropertyRegistry` は引く口だけ。キーワードの列挙は振る舞いを持つので `core.css.model` に手書きで残し、生成器がソースから定数を読む。
- **値の文法（M7-2a・M7-2b・M7-5）**: 宣言の表の `.syntax("…")`（CSS の値定義の記法。全 301 件。キーワードだけのものは生成器が列挙から導き、文法の無いプロパティは生成が落ちる）を生成物が `ValueGrammar.lazy` にし（字句を木に読むのは最初の照合。書き誤りと参照の欠けは `ValueGrammarTest` が止め、登録表の初期化では確かめない）、後戻りで照合する（`MathTypes` が数式の型を確かめる・名前つきの生成規則は `ValueTypes`）。1 回の照合の手数は `ValueGrammar.Run` が値の大きさ〔関数の引数まで数えたコンポーネント値の数〕に比例する上限で打ち切る（使い切れば合わない。表の文法の正しい値は 1 値あたり 50 手ほど）。
- **宣言の前処理（M7-5）**: 規則と `style` 属性の宣言は `CompiledDeclarations.Builder` が解析のときに 1 回だけ確かめてそのまま前処理する（ロングハンドは文法の照合 1 回、ショートハンドは展開が照合を兼ねて 1 回。不正な値は捨てて前の宣言が残る）。解析した規則は前処理（`StyleRule#compiled`）と宣言の表を持って生まれ、セレクタのリストの規則が共有する。数値バインディングの書き込み値は確かめた属性の組に `CompiledDeclarations#overlaid` で重ね、書き込み値だけを確かめる。`CompiledDeclarations.accepts` は `@supports`・CSSOM・ホストが直に書いた表（`CompiledDeclarations#of`。不正は `invalid` の印）の判定。
- **構造化した値（M7-2b）**: 群の欄の種類 `VALUE`（宣言の表の `.typed("型")`）は不変の値の型 `parse`/`cssText` を持ち、`display` は `CssDisplay`（外側・内側・`list-item`）、`aspect-ratio` は `CssRatio`。色の欄は ARGB に加えて sRGB の外の色を `CssColor`（色空間・`none`・範囲外の値）として群の `colorSpaces` に持ち、算出値はそれを書く。色の欄ごとの印は群の 3 つのビット表（宣言がある `declaredColors`・算出値が `currentcolor` の `currentColors`・色の語〔`outline-color: auto`。宣言の表の `.colorKeyword`〕の `keywordColors`）で、色の特例は生成器に持たない（M7-6。`StyleDiff` は 3 表と `colorSpaces` を `equals()` と同じく比べる）。素の `currentcolor` は算出値で語のまま保ち（CSS Color 4 §4.3。継承する値も語）、使う時に要素の色で解く（`Style#borderColor`・`backgroundColor` ほか・影・縁取り・勾配・`drop-shadow()`。CSSOM の `getComputedStyle` は解いた値を書く）。色の関数の中の `currentcolor` は算出のときに解く（`UnitText.resolveCurrentColorInColorFunctions`）。`getComputedStyle` は `CalcSimplifier` が数式を計算の木（和・積・反転・逆数・比べる関数）に 1 回読んで記号のまま簡約する（同じ単位の項をまとめ、単位の混ざった `min()`/`max()`/`clamp()` は同じ単位の引数だけをまとめて残す。M7-5）。`@supports`・`element.style`（`NodeServices` の口。`dom.node` は CSS を import しない）も同じ判定を使う。`var()`/`env()`/`attr()` は `Substitutions` が大文字小文字を問わず見つけ、`:root` の変数は継承だけで届く（シート全体の表は削除）。
- **論理プロパティ（M7-3a）**: CSS Logical 1 の 54 件（ロングハンド 36・ショートハンド 18）を宣言の表の末尾（添字 `CssPropertyIndex.LOGICAL_FIRST` 以降。`.logical` の写像つき）に登録し、文法・`@supports`・`element.style` は物理と同じ判定。算出値は持たない。カスケードは論理の宣言を宣言の順のまま作業表 `StyleTable` の別の小さな配列に重ね（論理の宣言がある要素だけ、論理と論理から写りうる物理の宣言の書いた順を覚える）、`StyleFinalizer` が `var()` の置き換えと保留したショートハンドの展開の後に `LogicalProperties#resolve` で確定した `writing-mode`・`direction` の物理へ写す（後に書いた方が勝つ）。`getComputedStyle` は論理の名前を要素の向きで物理へ読み替え、ショートハンド（辺の 1〜4 値・始めと終わり・枠線の辺）は `ComputedShorthands` がロングハンドから組む。`@position-try` の論理の名前も当てる要素の向きで写す（`AnchorTry`）。
- **カスケードと補間の表（M7-3b）**: `@scope` の規則は根のセレクタ（`StyleRule#scopeRoot`）を持ち、照合の後に当たった規則だけを詳細度の後・出現順の前に根からの近さで並べ直す（`ScopeProximity`。要素ごとに決まるので規則の並びは変えない）。`:scope` は常に当たる詳細度 (0,1,0) の `:is()` を足した根に、`&` は詳細度 0 の根に置き換える。`@starting-style` の規則は印（`StyleRule#isStartingStyle`）を付けて普段の照合から外し、前のスタイルの無い要素（初めて・`display: none` から）だけ印の規則を加えて解き直したスタイルを遷移の始まりにする（`StyleSource#resolve` が算出スタイルと組で返し、呼び手が `changed` へ渡す。M7-6。論理の側 `StyleAnimator` と描画の側 `StyleMotionLog` の両方）。`all` が書き換えないプロパティ（`direction`・`unicode-bidi`）は `PropertyRegistry#resetByAll` の 1 箇所。描画の側（`MotionCurve`）が補間するチャネルは宣言の表の `.channel` から生成する `PropertyRelations`（論理プロパティの写像と同居。`PropertyTable` の 1,000 行の上限で分けた）の 1 つの表で、`transition-property` の対象・`@keyframes` の読み分け・`StyleAnimator` の除外・走っている補間の重ねの文脈が引く。
- **セレクタ（M7-4a）**: `SelectorParser`（複雑セレクタ・リスト・規則の前置き・`@scope` の根の `where`）と `CompoundParser`（複合セレクタ 1 つ。擬似クラス・擬似要素の名前の表は `PseudoNames`。M7-6）が `CssSyntax` の字句の列から読み、`Selector#text` は CSSOM の正準の直列化（`StyleRule#selector` も擬似要素を含めてこれ）。`SelectorToken` は不変で、文書の状態の擬似クラスと「無効」「捨てた」「当たらない」は条件のビット `Selector.Condition`（`isValid` は無効なし、`isSupported` は捨てた引数もなし）。入れ子の文脈（親のセレクタ・`@scope` の根と下限）は `SelectorParser.Nesting` で渡し、`&` は親の `:is()`・`:scope` は根の `:is()` になる。DOM の問い合わせ（`DomNodeServices`）は `SelectorEngine.getOrParse` が null（無効）なら `SyntaxError` を投げる。
- **無効化（M7-4b）**: `InvalidationSets` は class・id・属性・状態のビットごとに不変の範囲 `InvalidationScope` を持つ。範囲は規則を主語から左へ辿り、結合子ごとに `InvalidationScope#across` で写す（子孫・子の結合子は子孫の的へ、兄弟の結合子は段を 1 つ〔`~` は限り無く〕延ばし、子孫に及ぶなら右の複合セレクタの特徴で兄弟を絞る）。的 `InvalidationTarget` は主語が必ず持つ特徴の和。`StyleInvalidation` は子孫を子孫の Bloom で足切りしながら的に合う要素だけ台帳へ `STYLE` で書き、的が無い（`*`・`:not()`・状態だけ）ときだけ `STYLE_SUBTREE`。兄弟は数える要素を段の数まで。
- **箱の木（M7-4c）**: 一部の箱だけが持つ入力（置換要素の写し・`::marker` の箱と番号・表の `span`・ポップオーバー・`::first-line`・`::backdrop`・覚えたスクロール量）は不変の `BoxExtras` 1 つで、読み手は `BoxNode#replaced()` ほかの口から読む。`BoxExtras.of` は欄が全て前回と同じ参照なら前回の値・何も無ければ共有の `NONE` を返すので、箱の使い回しは `extras == prev.extras` の 1 つで判定する。箱の種類は `BoxKind#of(node, style, item)` が決め、float・位置指定と flex・grid の項目（`item`）をブロック化する。項目の印 `BoxTreeCompiler.ITEM` は縦書きと同じ文脈の符号に入り（`display: contents` は親の印を子へ渡し、コンテナの疑似要素も項目）、親の表示型が変わった子は O(1) の使い回しから外れる。番号は箱の親が `MarkerBoxes#renumber` で `display: contents` の中まで辿って数える（`BoxChunk` は中身の `ordinals` を引き継ぐ）。`getComputedStyle` の `display` はブロック化を映さない（float・位置指定と同じく箱の側だけ）。
- **純 Java 化状況**: 書体（`core.text.font.sfnt`）・動画分離器＋OS デコーダ（`core.media.{demux,os}`）・Windows ホスト（Win32/WGL/Vulkan）・Wayland CPU/EGL/Vulkan は実装済みで、MOD 同梱ネイティブと `:core` の LWJGL/JNA 依存は `0`。

---

## 3. 再編成ロードマップ（唯一の優先順位表）

### 3.0 完了済みフェーズ要約

| Phase | 内容・主な成果 | 退避先 |
| :--- | :--- | :--- |
| **M0〜M2c** | 新ゲート先行設置、`Style` 型付き不変群化、不変 `LayoutFragment` 導入、旧 `LayoutBox` 経路削除（経路数 `1`） | `archive/07`・付録 7 |
| **M3a〜M3d** | MOD 旧レンダラ削除、`DisplayScene`＋`DrawOps`＋`SceneWalker` 統一、`multicol` 断片化、`PropertyTrees` と `StyleMotion` | 付録 7・`archive/09` |
| **M4・M5** | `EngineView` 分離と `UiView` 解体、DOM 整理・`HtmlNode` 分割・1,000 行超クラス `0`・非局所変更時の再利用 | 付録 7・`archive/09` |
| **M3g** | 層割り `Layerization`・64×64 疎/L1 タイル合成・ゼロ確保 `PixelBlend`/縮小 `Blur`/`GradientRamp`・効果内側層・`backdrop-filter`・GPU 保持層・`will-change`（showcase 実時間 `13.7 ms`・保持ヒープ差 `+2.9 MB`・WPT 回帰 4 本修正） | `archive/09` |
| **M3f（1〜6,9a/9b）** | 汚れ印・版番号・可変 static 除去・スタイル共有・`LogicLoop` 論理/描画スレッド分離（`:core` と `:mod`） | `archive/09` |
| **M6b・M6e・M6i・M6c/d/j 完了分** | 純 Java SFNT 書体、動画 SPI と分離器＋OS デコーダ（DLL 削除・FFM 版）、`WindowSystem`、Win32 FFM（DPI/IME/`app-region`/`WindowControls`/WGL）、Vulkan FFM、`:core-lwjgl` 化、Wayland CPU/自前枠/EGL/Vulkan | `archive/09` |

### 3.1 残作業マスターロードマップ（Phase M3f 完了 → M7 → M8 → M9 → M6 GA）

| 順 | Phase | タイトル | 主な刷新対象 | 完了の定量的な条件 | 状態 |
| :---: | :--- | :--- | :--- | :--- | :---: |
| **1** | **M3f（残）＋M7-0** | M3f 縮小完了とラチェット適正化 | `StandaloneHost#draw` 補間継続・`HttpImageFetcher` 内非同期復号・`:core` 12 万行撤廃と阻害ラチェット整理 | `StandaloneHost` でレイアウト中も補間継続・画像描画スレッド復号 `0`・`:core` 単体 GC 最長 `≤ 16.7 ms`・拡張阻害ガード解消 | **完了**（2026-12-07） |
| **2** | **M7** | CSS・スタイル・箱の木の拡張性刷新 | 宣言的 `PropertySpec`＋Gradle 分割生成、文法検証・構造化値/色・算出 `calc()`、第一級論理プロパティ、トークン駆動 `SelectorParser`・`BoxExtras`・監査懸念修正 | 1 CSS プロパティ追加の編集 `≤ 2` ファイル・生成コード 600 行衝突 `0`・`parsing`/`css-logical`/`css-color`/`css-values` WPT 大幅向上・性能非退行 | **完了**（2026-12-08。M7-1〜M7-6） |
| **3** | **M8** | レイアウトとテキストの抜本刷新 | 共通サイジング核・`MinMaxContext`、論理座標系と縦書きハック撤去、IFC 全体 Bidi/`TextShaper`/WOFF2/GSUB、`BreakToken`（`Multicol.Slice` 削除）、Grid §11・Table 修正 | 縦書き 4 層ハック & `Multicol.Slice` `0`・`css-writing-modes`/`CSS2`/`css-text`/`css-grid`/`css-multicol` WPT 大幅向上・性能非退行 | 未着手 |
| **4** | **M9** | 描画・シーン・合成の統一と拡張性刷新 | 祖先クリップ・ルート分離・M3e-4 影角・M3e-9 層カリング、保持層一本化、型付き `DrawOps` と視覚 CSS 拡張基盤（`mask-composite`・`background-clip: text` 等）、補間の状態の一本化と `currentcolor` の仕上げ（M9-4） | 旧 `ScrollRetain`/`GpuScrollLayers` & 旧 `DrawOps` `0`・視覚機能編集 `≤ 4` ファイル・M3g 性能維持（showcase `≤ 15 ms`・確保 `< 1 MB`）・3 者一致 | 未着手 |
| **5** | **M6a・f・j・g・h** | スリム化 GA 配布（Bulix v2.0.0） | Minecraft 分離と Bulix 改名・alpha、`api.ui` 刷新と購読寿命修正・beta、Wayland 仕上げと既定切替、WPT スプリント・安全検証、リポジトリ分離・Chrome 互角・RC → GA | 旧名 `0`・`State` 購読リーク `0`・Wayland 既定緑・Chrome 互角 `≤ 1.15x`・WPT 段 1 目標達成（M6g ② で確定）・Maven Central/MOD 公開 | 一部完了 |

---

### 3.2 Phase M3f（縮小・完了）＋ M7-0（ラチェット適正化・完了）

| 段 | 内容 | 完了の条件 | 状態 |
| :--- | :--- | :--- | :---: |
| **M3f-7**（縮小） | **描画スレッドの補間継続**: `StandaloneHost#draw(RenderBackend, boolean)` へ `long nowMs` を渡し、`MotionFrame.activeAt(nowMs)` が真の間は `f.at(nowMs)` で描く（MOD・`SceneWalker`・`RetainedLayers` は既に対応済み）。描画スレッドスクロールは実施せず Track P へ延期 | `StandaloneHostWorkerTest` で論理ワーカー停止中も補間が進み、落ち着いたら全再計算と画素一致。`standaloneHostHoldsNoInputState` を維持 | **完了**（2026-12-07）。`draw(backend, nowMs, force)`。ワーカーを止めた間も 200 ms ごとの描画が進み、各時点で呼び手のホストと画素一致（`drawThreadKeepsInterpolatingWhileTheWorkerIsBlockedAndMatchesTheCallerHost`。`f.at` を外す変異で落ちる）。描く側の持ち越し 2 欄は `cross-frame-state.txt` に登録 |
| **M3f-8**（縮小） | **画像の非同期復号と固有寸法接続**: `ImageProvider.Standard` の描画スレッド上での `AwtImageDecoder`/`GifAnimation` 同期復号を `HttpImageFetcher` ワーカーへ移す。合わせて復号済み画像の固有寸法を `PaintServices.intrinsicSize` へ繋ぎ、WPT の外部 `<img>` 寸法欠落を解消する | リモート画像の描画スレッド上の同期復号 `0`・外部 `<img>` のレイアウト寸法テスト緑・既存ローカル/data URI 制限維持 | **完了**（2026-12-07）。復号は取得スレッドだけ（`AsyncImageDecodeTest`。描画スレッドで復号すれば落ちる）。`<img>` は届くと固有寸法・`srcset` の密度で組み直し、最初から開いたホストと画素一致。data:・ローカルはヘッダから寸法（`ImageHeader`。PNG/GIF/BMP/JPEG）、画素の復号は決定性のため初回同期のまま（範囲を絞った）。新しい台帳の種別 `REPLACED` |
| **M3f-10** | **M3f 完了ゲート**: 上記 2 件後に `StandaloneHost` の描画スレッド UI 時間 p99（全面 `font-size` 中に呼び手比 `≤ 0.3x`）と `:core` 単体 GC 停止（p99 `≤ 10.5 ms`・最長 `≤ 16.7 ms`。MOD は Minecraft 本体 GC 支配のため対象外）を最終確認し、M3f を完了とする | ゲート緑・全テスト緑 | **完了**（2026-12-07）。`LogicWorkerProbeMain` の全面 `font-size` で描画 p99 worker 2.24 / caller 35.2 ms（**0.06x**）。`:core` 単体 GC 停止（JFR）p99・最長 **4.65 ms**。`:core:test`・`:mod:test`・`costGate`・`memoryAndLatencyGate` 緑・WPT 187/300 維持 |
| **M7-0** | **ラチェットと番人の適正化**: ①計画上の `:core ≤ 120,000 行` 目標を撤廃 ②`StaticStateRatchetTest`・`ArchitectureHealthTest#globalMutableStaticsAreBounded` から不変表 `IMMUTABLE_TABLE` の算入を外し、厳密一致から `<=` 上限へ改める ③`ArchitectureHealthTest` の生成コード 600 行制限除外、`(?i)version`/`(?i)dirty` 誤爆正規表現の限定、`NEW_PATH_SOURCES`（140 行手動リスト）の除外リスト化、M3b 旧経路トゥームストーン整理 ④`CrossFrameStateRatchetTest` の `Memo` 部分一致誤爆（`Memory` 等）修正 ⑤`ProductionReachRatchetTest` の保守負荷軽減 | 構造境界番人（層 DAG・可変 static 統制・論理/描画分離・`CrossFrameStateRatchetTest`）を落とさずに全テスト緑・生成ファイル増でビルドが落ちない | **完了**（2026-12-07）。②不変表を除いた分類 63 行・可変 static 31 を上限に `<=`（MOD の表も同じ形）③生成物（ヘッダの「生成物」「手で直さない」）は 600 行の外（1,000 行は数える）・小文字の `version`/`dirty` は語頭だけ・手書きの新経路一覧をやめ全本体を走査し、プロセスの状態を持つ 36 ファイルだけを `PROCESS_SWITCH_HOLDERS` に（新クラスの登録不要。変異で落ちる）・消した型の番人 9 本を `REMOVED_TYPES` の 1 本に ④`Memo(?!ry)` ⑤古い表の行は知らせるだけ |

---

### 3.3 Phase M7: CSS・スタイル・箱の木の拡張性刷新

| 段 | 内容 | 完了の条件 | 状態 |
| :--- | :--- | :--- | :---: |
| **M7-1** | **宣言的 `PropertySpec` と Gradle 統合・分割コード生成**: `PropertyRegistry`・`CssProperty`・`CssPropertyIndex`・`GenStyleGroups`・`GenTypedCss` の知識を `PropertySpec`（初期値・継承・群・文法・計算・補間・logical 対応・CSSOM 形式）へ統合し、Gradle タスクとして組む。生成される `StyleProperties`/`VisualStyle`・`api/ui/style/*Properties` は機能群単位へ分割し、600 行 / 100 メソッドの壁を解消する | 1 CSS プロパティ追加の手編集 `≤ 2` ファイル・手動スクリプト実行 `0`・生成物が Gradle ビルドで検証される | **完了**（2026-12-07）。宣言 248 件の表 `PropertySpecs` から 19 ファイルを `compileJava` の前に生成（生成器は `core/src/cssgen`。配布物に入らない）。手書きの `CssProperty`・`CssPropertyIndex`・登録の static ブロック・`ValueComputer` の名前の一覧・`will-change` の受理の特例・`scripts/Gen{StyleGroups,TypedCss}.java` と、リポジトリ上の生成物 16 ファイルを削除。名前による群の決め方は「描画だけ→描画の群・継承→継承の群・残りは節で決めた群」の規則へ。`StyleProperties` の 1 つの大きな switch は群ごとの `cssText`（添字の `switch`）へ分けた。生成物は 1 ファイル 1,000 行まで（生成で止める）・群のメソッド数の 100 の上限は生成物では外した。宣言の食い違い（展開の順に無いショートハンド・列挙に無い初期値）は生成で落ちる。旧出力と値の文字列化・差分の式 197 件・公開 API が同一なことを一時の比較で確かめた。`CssSourceGenTest`（足した 1 件から全部品が出る・誤りを止める・列挙の読み取り）。文法は M7-2a・`CssColor` は M7-2b・`logical` は M7-3 で宣言へ足す |
| **M7-2a** | **パース時文法検証**: ①`CompiledDeclarations.accepts()` に `PropertySpec` ごとの構文/値域検証を実装し、`AtRuleProcessor.evaluateSupportsFeature()` へ直結する ②単位無し非ゼロ数値の `px` 暗黙変換を廃止する ③`var()` 判定の大文字小文字区別バグ修正・空カスタムプロパティ対応・`:root` 収集のカスケード順修正・`env()` 実装 ④`HtmlCSSStyleDeclaration` の `;` 分割バグと `--custom` 小文字化を修正 | `parsing`・`css-values`・`css-variables` の WPT 増・既存 `StyleGroupCoverageTest`/`FrameOracle` 緑 | **完了**（2026-12-08）。値定義の記法の文法 `ValueGrammar`（宣言の表の `.syntax`・178/248 件）・数式の型 `MathTypes`・生成規則 `ValueTypes`。`:root` の変数のシート全体の表 `StyleSheet.variables` を削除。WPT 構文 3,398→**4,831**（不正値の棄却 454→1,838）・段 1 8,909→**9,120**（回帰 0）。costGate は基準値のまま全通過（ショートハンドは文法と展開器 1 段で判定し、`border` の検証の確保 13→3 KB）。`ValueGrammarTest`・`CssValueStrictnessTest` |
| **M7-2b** | **構造化値層**: ⑤`CssColor`（色空間保持・`currentcolor` 未解決トークン保持）と算出時 `calc()` 定数簡約を導入し、レイアウト/描画が都度文字列再パースする主要プロパティ（`aspect-ratio`・`grid-*`・`border-spacing`・`column-*`・`display`）を型付き不変値で持つ。文法の無い残り 70 件（`grid-template`・`grid`・`font`・`mask`・`position-try-fallbacks` など）の `.syntax` を足す | `css-color`・`css-values` の WPT 増・文法を持つプロパティ `248/248`・既存 `StyleGroupCoverageTest`/`FrameOracle` 緑 | **完了**（2026-12-08）。文法を持つプロパティ **248/248**（キーワードだけのものは列挙から導き、無ければ生成が落ちる）。色は `CssColor` が色空間・`none`・範囲外の値を保ち（`display-p3-linear` を追加）、sRGB の不透明度は 8 bit から戻る最短の桁。`getComputedStyle` の絶対単位の `calc()` は `CalcSimplifier` が簡約（割合との混在は `calc(P% + Lpx)`・負を取らない文法は 0 で止める）。`display` は `CssDisplay`（複数語の値をブロックとして並べていた欠陥を直した）・`aspect-ratio` は `CssRatio`（群の欄の種類 `VALUE`）。`grid-*`・`border-spacing`・`column-*` の型付けは読み手を書き直す M8-4・M8-5 へ移した。WPT 構文 4,831→**5,357**・段 1 9,120→**9,151**（新しい合格 10 本。落ちた 5 本は旧欠陥で試験と参照が同じくブロックに並んでいた偽の合格）。`CssDisplayTest`・`CssRatioTest`・`ComputedValueSerializationTest` |
| **M7-3a** | **第一級論理プロパティ**: 論理プロパティを宣言の表に登録し、カスケードの順を保ったまま `StyleFinalizer` で `writing-mode`/`direction` 確定後に物理へ写す（`@supports (inline-size: ...)`・`getComputedStyle`・`@position-try` も対応） | `css-logical`（現 `3/89`）大幅増・`StyleSharingTest` 緑・性能非退行 | **完了**（2026-12-08）。論理プロパティ 54 件（ロングハンド 36・ショートハンド 18。`contain-intrinsic-inline-size`/`-block-size` の幅・高さ決め打ちのショートハンドを論理のロングハンドへ）を登録の末尾に置き（宣言 300 件）、カスケードの途中で写していた旧 `LogicalProperties.apply` と `@position-try` の横書き決め打ちの写しを削除。作業表は論理の宣言がある要素だけ小さな配列を持つ（2,000 要素の再スタイルの確保は論理で書いても物理と差 0.02%。旧経路は +6%）。`css-logical` **3→40/89**（構文 11→417/451）・WPT 構文 5,357→**5,780**・段 1 9,151→**9,162**（新しい合格 10 本。`logical-physical-mapping-001`・`flexbox-writing-mode-011〜015` ほか。回帰 0）。`LogicalPropertiesTest`（旧経路で落ちる再現つき） |
| **M7-3b** | **カスケード修正・アニメーション統合**: ①`all` の `unicode-bidi` 除外（`unicode-bidi` の登録を含む）、`@scope` の `:scope` 詳細度とスコープ近接度、二重解決による `@starting-style` の基盤を入れる ②`StyleAnimator` と `StyleMotion` のチャンネル定義（`CHANNEL_PROPERTIES`・`MotionCurve#transitionMask`・`BoxAnimation` のキーフレームの読み分け）を宣言の表の単一表へ統合する | `css-cascade` WPT 向上・`StyleSharingTest`/`StyleMotion` 系テスト緑 | **完了**（2026-12-08）。①`unicode-bidi` を登録（宣言 301 件。UA の `bdi`・`output`・`bdo`）し、`all` の除外を `PropertyRegistry#resetByAll` の 1 箇所へ。`:scope` は (0,1,0)・`&` は 0（以前は両方 0）。近さは `ScopeProximity` が照合の後に並べ直す（詳細度の後・出現順の前。スコープの外は無限）。`@starting-style`（最上位と入れ子）は印の規則を加えて解き直したスタイルを遷移の始まりに ②旧 `StyleAnimator.CHANNEL_PROPERTIES`・`MotionCurve.channelOf`・`BoxAnimation` と `StyleMotion` の名前の比較を削除し、宣言の表の `.channel` から生成する 1 つの表へ（キーフレームの `opacity` の割合が効くように）。WPT 構文 5,780→**5,794**（`unicode-bidi` 14 件）・段 1 9,162→**9,165**・reftest の回帰 0（`css-cascade` の reftest は 23/41 のまま。残りは並べ替え〔M8〕・`revert-layer`・シャドウ DOM・`!important` とアニメーション。`@scope`・`@starting-style` の試験は JS で分母の外）。`ScopeAndAllCascadeTest`・`StartingStyleAndMotionChannelTest`（旧版で 6 件落ちる再現つき） |
| **M7-4a** | **トークン駆動 `SelectorParser`**: `SelectorParser` を `CssSyntax` の字句の列から読む形へ書き直し（注釈・`An+B`・複合した擬似要素・擬似要素の後ろの状態・`@scope` の `:scope` を正規表現なしで）、`SelectorToken` の 18 個の boolean を条件のビットへ統合、CSSOM の `selectorText` の直列化、無効なセレクタで DOM の問い合わせが `SyntaxError` を投げる | `selectors`・`css-pseudo`・`css-nesting` の WPT 向上・WPT 構文の回帰 0・ホバーの増分性能の維持 | **完了**（2026-12-08）。字句から読む `SelectorParser`（複雑セレクタとリスト）・`CompoundParser`（複合セレクタ 1 つ）・`AnPlusB`・`CssSerialization`。`SelectorToken` は不変（18 個の boolean・`rawSelector`・文字列の構築子と遅延の記憶を削除し、条件のビット `Selector.Condition` へ。`DocumentPseudoClass` を削除）。寛容なリストは捨てた引数を `FORGAVE` で覚え `@supports selector()` を偽に。`:has()` の入れ子・擬似要素の位置と後ろ・名前空間（`*|`・`|` だけ）・シャドウ DOM のセレクタ（読めるが当たらない）。`CssParser` の `:scope` の正規表現の置き換えを削除。`querySelector`/`querySelectorAll`/`matches`/`closest` は無効で `SyntaxError`（破壊的変更。`UI.byId` は属性の文字列へ）。`StyleRule#selector` は擬似要素を含む正準の文字列へ。WPT 構文 5,794→**6,074**（セレクタ 280/374。残りは提案の `::scroll-button()`・`::column`・`:heading`・`:has-slotted()`・クラスの接頭辞）・`selectors` 156→**173**（構文 0→13/15）・段 1 9,165→**9,191**（新しい合格 11 本・回帰 0）。`SelectorTokenParserTest` |
| **M7-4b** | **高精度 `InvalidationSets`**: Blink 型の子孫/兄弟ターゲット特徴フィルタを導入し、`stateCache` を 12bit 以上対応に拡張、`siblings.indexOf()` を `indexInParent()` O(1) 化、`invalidateAttribute` の過剰無効化を解消 | ホバー・クラスの増分性能の維持/向上・`FrameOracle` 緑 | **完了**（2026-12-08）。範囲を関係の集合 `Set<Relation>` から不変の `InvalidationScope`（自身・子孫の的・後続の兄弟の段と的・兄弟の部分木・`:has()` の持ち主・全体）へ置き換え（`Relation` は削除）。的 `InvalidationTarget` は主語の複合セレクタの最も絞れる特徴 1 つ（id・class・属性・タグ。`:is()`/`:where()` は選択肢の和、`:not()` は的にしない）で、子孫は子孫の Bloom で部分木ごと足切りする。状態は全 31 ビットをビットごとの表で引き、`stateCache`（下位 6 ビットの組の記憶）を削除。兄弟は `indexInParent()`。属性は `checked`・`disabled`・`indeterminate`・`open` のときだけその状態の範囲を引く（以前はどの属性でも 4 状態を足した）。`of S` の中の変化が S に一致した要素の子孫を取りこぼした欠陥と、チャンクの頭の素通しの箱が前のチャンクの余白と相殺しない欠陥（新しいファズ `targeted` が見つけた。HEAD でも再現）を直した。`InvalidationScopeTest`・`TargetedInvalidationTest`（旧版で 5/6 落ちる）・`CollapseThroughAcrossChunksTest`・`FrameOracleTest#targetedInvalidationFuzzHasNoDifferenceFromTheFreshSurface`（5 つの変異が全て落ちる） |
| **M7-4c** | **`BoxExtras`・flex/grid 子ブロック化**: `BoxKind.of()`・`Display.from()` は M7-2b で型付きの `CssDisplay` を読む形に一本化済み。flex/grid 子ブロック化を実装、23 引数 `BoxNode` の希少欄（`marker`/`firstLine`/`backdrop`/`popover`/`anchorScroll`/`replaced` 等）を不変 `BoxExtras` レコードへ抽出、`display: contents` の `ordinals` 伝播漏れを修正 | `css-display`・`css-pseudo` WPT 向上・`BoxTreeCompiler` の性能の維持/向上 | **完了**（2026-12-08）。希少欄 8 つ（`replaced`・`marker`・`ordinal`・`span`・`popover`・`firstLine`・`backdrop`・`anchorScroll`）を `BoxExtras` へ移し、`BoxNode` の公開の欄は口（`replaced()` ほか）へ（破壊的変更。欄 22→14・主な構築子 23→17 引数・匿名の箱の構築子 7 引数）。ブロック化: `display: table-cell` の項目が匿名の表 1 つに包まれて 1 項目になり、インラインの項目が直交フローの根にも `::first-line` の容器にもならなかった欠陥を直した（`ITEM` の印。親の表示型の切り替えは最初から作った木と一致）。番号: contents の中の項目を contents の要素が 1 から数え直していた（1, 1, 2, 2）のを、箱の親が中まで辿って数える（`reversed` の既定値も箱の項目の数。使われなくなった `ElementTraits.isListItem` を削除）。保持ヒープ 13.01→**12.89** / 2.43→**2.41 MB**。段 1 9,191→**9,194**（flexbox 2・grid 1・回帰 0）。`css-display`・`css-pseudo` は据え置き（残りは JS の動的な試験・`run-in`・`::first-letter`・`::marker` の `content`。完了の条件のうちこの 2 つは満たさない）。`BlockificationAndExtrasTest`（旧版で 4 件・番号の伝播を外す変異で 1 件落ちる） |
| **M7-5** | **監査懸念の修正①（正確性・計算量・二重パース解消）**: ①`CalcSimplifier` の 3 点数値プローブ（`percentBase=0,100,200`）による区分線形関数（`min(100%, 500px)`・`clamp(0px, 50%, 500px)` 等）の誤簡約と最大 5 回再パースを廃止し、AST 上の記号的簡約へ書き直す ②`CssParser`/`InlineDeclarations` の解析時検証（`CompiledDeclarations.declare`）と `CompiledDeclarations.of` の二重トークナイズ・二重文法検証・ショートハンド二重展開を解消する（検証済み経路またはコンポーネント値直接コンパイル） ③`ValueGrammar` の CPS 後戻りにステップ上限またはメモ化を入れ、`bg-layer`/`final-bg-layer`/`mask-layer` 等の曖昧な `\|\|`・`#` 反復に対する悪意ある長い不正値での指数時間ハング（ReDoS）を防ぐ ④`PropertyRegistry` 静的初期化での 301 件 `ValueGrammar.of` 一括構築・全参照検証を遅延構築＋テスト/生成時検証へ移しコールド起動を削る | `min(100%, 500px)`/`clamp(...)` 非誤簡約テスト緑・`ValueGrammar` 悪意入力の時間上限テスト緑・宣言パース二重検証 `0`・`costGate`/`WptParsingRatchetTest`/`FrameOracle` 全緑 | **完了**（2026-12-08）。①`CalcSimplifier` を計算の木の記号の簡約へ書き直し（数の評価の 3 点の探りを削除。字句は 1 回だけ読む）。`min(100%, 500px)`・`clamp(0px, 50%, 500px)` はそのまま、`calc((50% - 10px) / 2)` は `calc(25% - 5px)`、`calc(10px - (5% + 2px))` は `calc(-5% + 8px)` ②宣言は `CompiledDeclarations.Builder` が解析のときに 1 回だけ確かめて前処理（旧 `CompiledDeclarations.declare` と `InlineDeclarations.normalDeclarations` を削除。解析した規則は前処理を持って生まれ、セレクタのリストで共有。バインディングの重ねは確かめた組を使い回す）③`ValueGrammar.Run` の手数の上限（4,096＋値 1 つあたり 1,024 手）: `border-box` を 40 層並べ末尾を壊した `background`・`mask` は旧版で終わらず、今は打ち切って棄却 ④登録表の文法は `ValueGrammar.lazy`、参照の検査は `ValueGrammarTest` へ。WPT 構文 6,074→**6,079**（回帰 0）。costGate 全通過（`open` の確保 −0.1〜−4.2%）・memgate 全行上限内・保持ヒープ 12.87→**11.88 MB**・コールドの `open` 417→403 ms（HEAD と交互）。`CalcSimplifierTest`（旧版で落ちる）・`ValueGrammarBoundTest`（上限を外す変異で落ちる）・`DeclarationValidatedOnceTest` |
| **M7-6** | **監査懸念の修正②（生成スケール・色意味論・保守性整理）**: ①`PropertyTable`（現 947/1,000 行）をチャンク分割またはデータ駆動テーブル化し、400〜500 プロパティへ増えても生成 1,000 行上限に衝突しない構造にする ②`StyleGroupGen` に直書きされた色プロパティ特例（`color`・`background-color`・`border-*-color`・`outline-color`・`column-rule-color`）を宣言の表の属性へ移して新 `COLOR` 追加時の `StyleGroupGen` 編集を不要にし、`StyleDiff`（`diffCond`）が `colorSpaces` の差を拾うよう `equals()` と整合させる。合わせて `CssColor` と `ValueComputer` の `currentcolor` 未解決保持（CSS Color 4 §4.3）を完了させる ③`StyleSource` の `startingNode`/`startingStyle` 暗黙 1 スロット受け渡しを明示的な戻り値へ改め、`CompoundParser`（671 行）の擬似クラス/擬似要素表を分離し、`core/build.gradle` の `generateCssSources` を `PathSensitivity.RELATIVE`・キャッシュ再配置可能化する | `PropertyTable` +100 件拡張生成テスト（`CssSourceGenTest`）緑・`colorSpaces` 差分 `StyleDiff` テストおよび `currentcolor` 継承/補間テスト緑・`ArchitectureHealthTest`/`ApiSignatureTest`/全ゲート緑 | **完了**（2026-12-08）。①登録表の中身を 100 件ごとの `PropertyTablePart{k}` に分割（`PropertyTable` は展開の順と部品の呼び出しだけ。最大 326 行）。全生成物の行数を書き出す前に確かめる `CssSourceGen.checkLines`。200 件を足した 500 件でも全生成物が 1,000 行以内（`CssSourceGenTest`。群は添字の定数 `ID_*` を写さず欄の注釈を 1 行にし `VisualStyle` 684→532 行） ②色の特例を宣言の表の `.colorKeyword`（`outline-color: auto`）と群の色の印 3 表（`declaredColors`・`currentColors`・`keywordColors`。印は `StyleReader.colorMark` の 1 行）へ移し、名前の分岐・`hasColor`・`currentColorMask`・`hasBackgroundColor`・`columnRuleColorCurrent` を削除。新しい色は宣言の表 1 行だけ。`StyleDiff` は 3 表と `colorSpaces` を `equals()` と同じく比べる。素の `currentcolor` は算出値で語のまま保って継承し、使う時に要素の色で解く（`Style#backgroundColor` ほか・影・縁取り・勾配・`drop-shadow()`・遷移の両端。CSSOM は解いた値）。色の関数の中は算出で解く ③`StyleSource#resolve` が `@starting-style` の始まりを `Resolved` で返し `changed` へ明示で渡す（1 枠の欄を削除）。擬似クラス・擬似要素の名前の表を `PseudoNames` へ分け `CompoundParser` 671→573 行。`generateCssSources` は入力を `PathSensitivity.RELATIVE`・引数を相対の道に。WPT 段 1 9,194→**9,200**・段 2 776→**777**（回帰 0。全て `currentcolor`）・構文 6,079（不変）。`CurrentColorAndColorDiffTest`（7 本中 5 本が旧版で落ちる）。全 `:core:test`・`:mod:test`・costGate・memgate 緑・保持ヒープ 11.91 / 2.37 MB |

*(注: 構造化値の全面移行〔`Storage.VALUE` は現 `display`/`aspect-ratio` の 2 件のみで `VisualStyle` 等の複合値は文字列残存〕および `ValueGrammar` と展開器・下流パーサの二重真実の統合は、読み手を書き直す M8・M9 へ段階移行する。)*

- **M7 完了ゲート**: 1 プロパティ追加編集 `≤ 2` ファイル、`CalcSimplifier` 誤簡約 `0`・宣言二重検証 `0`・`ValueGrammar` 有界バックトラック・`PropertyTable` 拡張耐性・`StyleDiff` 色空間整合、`memoryAndLatencyGate`・`costGate`・`FrameOracle`・3 者画素一致・`StyleSharingTest` 全緑、WPT 段 1 の構造的阻害（`parsing`/`css-logical`/`css-color`/`css-values`）が解消していること。

---

### 3.4 Phase M8: レイアウトとテキストの抜本刷新

| 段 | 内容 | 完了の条件 | 状態 |
| :--- | :--- | :--- | :---: |
| **M8-1** | **共通サイジング核とコンテキスト付き `MinMaxContext`**: `BlockFlow`/`FlexFlow`/`GridFlow`/`TableFlow`/`ReplacedFlow` に散らばる border-box 幅解決・`margin: auto`・shrink-to-fit・`aspect-ratio`・OOF/Anchor/Legend 最終化を共通ヘルパーへ統合する。`MinMaxContext` に文脈（直交ルート・直交/確定ブロック寸法・`aspect-ratio`）を持たせ、`core/layout/fragment` からの `node.node.parent()`/`tag` 直接参照を `BoxNode` 側の不変情報へ移す | 6 エンジン間のサイジング重複解消・`BoxNode` からの DOM 逆流参照 `0`・既存レイアウトテスト全緑 | 未着手 |
| **M8-2** | **論理座標系導入と縦書き 4 層ハック撤去**: `ConstraintSpace`・`LayoutFragment`・`BoxGeometry`・`Floats.Space` を `WritingDirectionMode`＋論理軸（inline/block, start/end）へ統一し、出力境界に `WritingModeConverter` を置く。**`OrthogonalBoxes`・`DerivedStyles.verticalAxisStyle()`・`TextRunPainter` の 1 字回転ハックを完全削除**し、`SfntFont` に `vhea`/`vmtx`/`VORG` と中央/漢字ベースラインを追加する。`Floats`/`Table`/`Multicol` の `direction: rtl` を統一する | 縦書きハック 3 点の削除完了・直交境界 OOF と RTL の統一・`css-writing-modes`（現 `198/1,210`）の大幅向上 | 未着手 |
| **M8-3** | **IFC 全体インライン・行レベル Bidi・`TextShaper` 基盤**: ①空白畳み込みと UAX #9 Bidi 並替（`unicode-bidi`/`direction`）をテキスト節/描画時ではなく IFC 構築〜行確定で実行する ②`InlineItemsBuilder`＋UAX #29 書記素クラスタ分割（`charAt()` サロゲート修正）＋`overflow-wrap` 接続＋`hyphens`（`&shy;` 描画）＋インライン内 float＋部分木 `vertical-align`＋CSS 2.2 clearance/`min-height > 0` マージン相殺＋行末 `letter-spacing` 修正を行う ③`TextShaper` 抽象を導入し、WOFF2（Brotli）復号と GSUB（合字・縦書き `vert`/`vrt2`・複雑文字入口）/GPOS マーク配置を接続する基盤を整える | 描画時のみの Bidi 依存解消・`CSS2`（現 `3,171/6,133`）と `css-text`（現 `497/1,476`）の大幅向上・文字関連 `costGate` 非退行 | 未着手 |
| **M8-4** | **`BreakToken` 断片化と `Multicol.Slice` 撤去**: `ConstraintSpace.Extra` の排他 3 択スロットを廃止し合成可能な構造へ改め、`ConstraintSpace` へ `FragmentainerConstraint`、`LayoutFragment` へ `BreakToken` を導入する。`BlockFlow`/`InlineFlow`/表/Flex/Grid 断片化の再開入口を通し、**`Multicol.Slice` と後処理スライスを完全削除**して `break-before/after/inside`・`orphans`/`widows`・入れ子 multicol・枠余白と float の跨ぎに対応する。`column-span`・`column-fill` を群の型付きの値（M7-2b の `VALUE`）で持つ | `Multicol.Slice` 完全削除・入れ子 multicol / `break-*` / `orphans` / `widows` テスト緑・`css-multicol`（現 `256/608`）大幅向上 | 未着手 |
| **M8-5** | **CSS Grid §11・Table 拡張**: `GridTracks` を span 長昇順・`fr` 跨ぎ対応の多段階配分へ書き直し、負の暗黙トラック・ベースライン整列・項目 `aspect-ratio`・`auto-fit` 名前付き線を実装する。`TableFlow` の確定行高でのセル再レイアウト・`empty-cells`・`border-collapse` 競合解決を完成させる。`grid-template-*`・`grid-area` 系と `border-spacing` を群の型付きの値（M7-2b の `VALUE`）で持ち、読み手の都度の字句の切り出しを消す | `css-grid`（現 `604/1,468`）と `css-tables`（現 `117/297`）大幅向上・`FrameOracle` 全緑 | 未着手 |

- **M8 完了ゲート**: 縦書きハック・`Multicol.Slice`・レイアウトの DOM 直接参照が `0`、`memoryAndLatencyGate`・`costGate`・`FrameOracle`・3 者画素一致が全緑。

---

### 3.5 Phase M9: 描画・シーン・合成の統一と拡張性刷新

| 段 | 内容 | 完了の条件 | 状態 |
| :--- | :--- | :--- | :---: |
| **M9-1** | **即効バグ修正と高効果整理（旧 M3e-4・M3e-9 統合）**: ①`SceneWalker.Group`/`GpuLayerSink` へ祖先 `Clip` 鎖を渡し、`backdrop-filter-nested-border-radius-clip-2` と `filter: blur()` 漏れを CPU/GPU 双方で修正 ②`html` ルート群を UA キャンバス `clearColor` から分離し `mix-blend-mode-root-element-group` を修正 ③**旧 M3e-4**: `box-shadow` ぼかし角の 1D `erfcf` 過剰濃化を CPU/GPU 共通の 2D 角丸近似で修正（`D5=D1*Y3` を `DEVIATES` から解消） ④**旧 M3e-9**: `WalkBox` カリングを 32 層チャンク単位から層単位へ細粒化し、未交差効果グループの FBO 開閉を飛ばす＋`WalkSupport#layerSpecFor` の毎フレーム `ClipShape` 再パースを廃止 ⑤`CpuLayerStore#below` の永続 `translucentRead` ラッチをシーン/フレーム単位へ限定 | M3g 完了ゲート 2 バグ解消・`box-shadow` 角誤差修正・300 枚カード部分再描画の GPU 時間大幅低下・既存ゴールデン確認更新 | 未着手 |
| **M9-2** | **保持層プロトコルの一本化と走査整理**: `Painter`/`SceneTraversal` から旧スクロール保持経路（`ScrollRetain`・`GpuScrollLayers`）を削除し、`Layerization`/`RetainedLayers` へ一本化する（`scrollsBelow` の除外制約を解消）。`LayerEffects` の `hasSelf` 結合を解き、`LayerCost` から CSS 文字列走査を排除して CPU 用・GPU 用の費用モデルを分離する。`SceneDamage`・`MovingLayers`・`Layerization`・`MotionDamage`・本走査の 1 フレーム多重走査を統合する | 保持層プロトコル `1` 本化（旧 `ScrollRetain`/`GpuScrollLayers` 削除）・1 フレーム走査回数の削減・M3g 性能と `FrameOracle` 維持 | 未着手 |
| **M9-3** | **型付き `DrawOps` 命令列と視覚 CSS 拡張基盤**: ①`DrawOps`/`MetaWords`/`OpItem` から DOM/UI 荷物（`events`・`title`・`transition*`・フォーム部品 `ElementType`）を剥がし、タグ付き固定レコード/命令へ整理する。多段勾配の N 命令分割を単一グラデーション命令へ改め、CPU/GPU 双方の不要パスを消す（`LayerDamage#sameContent` のビットマスク破綻も解消） ②`mask-composite`（複数マスク合成）・`background-clip: text`（背景専用副層の切り抜き）・96 辺超 `clip-path`（ラスタマスクフォールバック）を実装し、将来の 3D 変形（`Matrix4x4`）への拡張点を確保する | 視覚 CSS 機能追加の編集 `≤ 4` ファイル・旧 `MetaWords` 死蔵フィールド `0`・`css-masking`/`css-backgrounds`/`filter-effects` WPT 向上・3 者画素一致・M3g 性能非退行 | 未着手 |
| **M9-4** | **補間の状態の一本化と、使う時に解く値の仕上げ（2026-12-08 追加。M7-6 の後の点検）**: スタイルを「DOM・外の状態・時刻・走っている補間」から決まる関数にし、状態の変化を 1 つの表で追えるようにする ①補間の状態が 2 系統に分かれている: 論理の側の `StyleAnimator`（チャネルを持たないプロパティ。再スタイルで重ねる）と、描画の側の `StyleMotionLog`→`StyleMotion`→`SceneAnimations`/`MotionCurve`（不透明度・変形・文字色・背景色）。始まりの判定・時刻・`@starting-style` の受け渡しを 2 回書いている。ビューに 1 つの不変の補間の表（節・プロパティ・両端・時間関数・始まりの時刻）へまとめ、始まりの判定は群の差分（`StyleDiff`）の 1 箇所にする。チャネルを持つ値は描くときに表を引き（決定 Y）、ほかは再スタイルで重ねる。読み方の違いだけを残す ②描画の側で補間している `color` に `currentcolor` で依る値（縁・影・縁取り）を、補間中の色で解く（M7-6 では範囲外） ③色の関数の中の `currentcolor`（`color-mix()`・相対色）も算出値で解かずに保ち、使う時に解く（CSS Color 5。M7-6 では算出のときに解いたまま） ④補間する複合値（影・変形・フィルタ）を型付きの値（`Storage.VALUE`）へ移し、補間と差分を文字列でなく値の構造で行う | 補間の状態の持ち主 `2→1`（`StyleMotionLog` と `StyleAnimator` の始まりの判定の重複 `0`）・補間の途中で親の `color` を変えた子の `currentcolor` の値が追従するテスト・`color-mix(currentcolor …)` の継承テスト・補間の途中のフレームを全再計算と比べる `FrameOracle` 緑・`css-transitions`/`css-animations`/`css-color` WPT 非退行・`memoryAndLatencyGate`（`animate`）非退行 | 未着手 |

- **M9 完了ゲート**: 保持層プロトコル `1` 本、補間の状態の持ち主 `1`（M9-4）、旧 `DrawOps` 荷物と旧 `ScrollRetain` 系が `0`、M3g 後の CPU（`showcase ≤ 15 ms`・確保 `< 1 MB`）および GPU 性能と `memoryAndLatencyGate` が非退行。

---

### 3.6 Phase M6（スリム化・v2.0.0 GA 配布）

完了済み部分（M6b・M6e・M6i ①〜⑥・M6c ①②核③⑤・M6d 核・M6j ①②③・M6g ①⑤一部）を除き、GA までの実質残作業だけを並べる。

| 段 | 内容（残作業のみ） | 前提 | 状態 |
| :--- | :--- | :---: | :---: |
| **M6a** | **Minecraft 分離・改名・alpha**: `DocumentLoader` の `enderframe_ui`/`enderframelib:`・`FontFaceRules.MINECRAFT_FAMILIES`・`api.config`/`EnderFrameBuiltInConfig`・`ScrollInput` の設定参照を MOD へ移し、`Builder#i18n`/`#resources` を面ごとの `HostServices` へ閉じて `EngineContext.global()` 書き換えを廃止する。POM から未使用 `joml` を消し `gson` を `implementation` へ下げる（`SafeHttpClient` の `HttpPolicy` 化と MOD 依存整理は済）。全パッケージ/成果物/公開型を **Bulix**（`io.github.bulixengine`・`BulixEngine`）へ改名し、`dev` → `main` 生成スクリプトと alpha 公開を通す | 並行作業なし（M7-0 後または M9 後） | 未着手 |
| **M6f** | **公開 API 刷新・購読寿命修正・beta**: `UI.java`（132 メソッドの別名・過多オーバーロード）を Web 標準＋React/Preact/Signals 名へ整理、子差し替えで発生する `State.onChange` 購読リークをマウント寿命スコープで根絶、`api.ui.style` の 6 段単一継承チェーンを整理し、`WebFonts` をビュー単位へ分離する。完了後に beta 公開 | M6a・M3f | 一部済（⑩ 済） |
| **M6j ④⑤** | **Wayland 仕上げと既定切替**: `fractional-scale-v1`＋`viewporter`・`text-input-v3` IME・`wl_data_device` クリップボードを実装し（`xdg_popup` は Track P へ延期）、Linux 既定 `WindowSystem` を Wayland（未対応環境は GLFW へフォールバック）へ切り替える | M6j ①〜③（済） | 一部済（①〜③ 済） |
| **M6g ②〜⑥⑧** | **WPT スプリント・安全検証**: M7〜M9 の基盤刷新上で WPT 段 1 を実測し GA 目標合格率を確定・引き上げ（②）、対応 CSS 一覧と既知の制限を自動生成（③⑧）、Jazzer ファズ（④）、残り資源上限と `FontSources` パス制限・`SECURITY.md` 整備（⑤⑥）。合わせて M6i ⑤ の MOD 実機操作を確認 | M7〜M9 | 一部済（①⑤一部⑦ 済） |
| **M6h** | **最終ゲート固定と v2.0.0 GA**: `bulixengine/bulix` 別リポジトリ切り出し（コアテストの `mod/src/main/resources` 参照解除・MOD 側の `jarJar` 同梱）、macOS 窓なし CI（M6d 残）、バイトコード呼び出しグラフによる死蔵メソッド棚卸し、Chrome 互角確認（`run-matrix.sh pair` 比 `≤ 1.15x`）、第三者ライセンス・最小文書・長時間安定性を満たし RC → **v2.0.0 GA** 公開 | M6a・f・j・g | 未着手 |

---

## 4. KPI ダッシュボード

時間の主張は交互 A/B（`ab-gate` / `run-matrix.sh pair`）の中央値のみで行い、M7〜M9 の全段で性能・正確性の非退行を検証する。

| 軸 | 指標 / シナリオ | 現在（2026-12-07・`9f4ff5d2`） | 目標（達成フェーズ） |
| :--- | :--- | :---: | :---: |
| **拡張性** | CSS 1 プロパティ追加の手編集ファイル数 / 生成実行 | **宣言の表 `1` ファイル（新しいキーワードの型は列挙 1 ファイルを足して `2`。値を読む機能のコードは除く）＋ Gradle 自動**（M7-1 達成。以前は `8〜14 ファイル` ＋ 手動 2 スクリプト） | `≤ 2 ファイル` ＋ Gradle 自動（M7-1。達成） |
| **拡張性** | 視覚 CSS 1 機能追加の手編集ファイル数 | `8〜12 ファイル`（4 層波及） | **`≤ 4 ファイル`**（M9-3） |
| **拡張性** | 保持層プロトコル数 / 縦書きハック / `Multicol.Slice` | `2 系統` / `あり（4 層）` / `あり` | **`1 系統`（M9-2）/ `0`（M8-2）/ `0`（M8-4）** |
| **構造** | 補間の状態の持ち主 / 算出値で解いてしまう `currentcolor` | `2 系統`（`StyleAnimator`・`StyleMotionLog`）/ 色の関数の中だけ（素の `currentcolor` は M7-6 で `0`） | **`1`・`0`**（M9-4） |
| **WPT** | 段 1 総合（Chrome & Firefox 両合格分母） | **`9,200 / 21,018`（43.8%。2026-12-08・M7-6 後。M7-4c 後 9,194）** | M6g ②（M7〜M9 後）で実測に基づき GA 目標確定（GA 後 `≥ 90%`） |
| **WPT** | 主要ボトルネック仕様（段 1・段 2 内訳） | `CSS2` 3,248/6,133・`css-writing-modes` 205/1,210・`css-text` 510/1,476・`css-grid` 617/1,468・`css-flexbox` 796/1,315・`parsing` 273/628・`selectors` 173/770（M7-4a 前 156）・`css-logical` 40/89（M7-3a 前 3）・`css-multicol` 265/608 | M7（構文/論理/色値）・M8（縦書き/テキスト/Grid/Multicol）・M9（背景/マスク/効果）で段階引上げ |
| **WPT** | 構文と算出値（`WptParsingRatchetTest`。`css/*/parsing/` から抜いた 10,637 件・JS なし） | **`6,079`**（不正値の棄却 `2,049 / 3,047`・文法を持つプロパティ **`301 / 301`**・算出値 `1,559 / 3,403`・`css-logical` `417 / 451`・セレクタ `280 / 374`〔無効の棄却 `120 / 120`〕。M7-2a 前 `3,398`・M7-2b 前 `4,831`・M7-3a 前 `5,357`・M7-3b 前 `5,780`・M7-4a 前 `5,794`・M7-5 前 `6,074`） | 以後非退行 |
| **性能** | M3g CPU 描画器（`showcase` 900×600・`backdrop-filter` 込） | 実時間 **`13.7 ms`**（約 73 fps）・1 スレッド CPU `55.6 ms`・確保 `0.35 MB`・保持ヒープ差 `+2.9 MB` | 実時間 `≤ 15 ms`・確保 `< 1 MB`・ヒープ差 `≤ 6 MB` 維持（非退行） |
| **性能** | M3g GPU 重い動く層（GL 実時間 / GPU 時間） | **`0.109 ms`** / `0.106 ms` | M9 以降も非退行維持 |
| **性能** | `memoryAndLatencyGate`（3 回中央値・1 スレッド） | `showcase open` 12.2 ms・`resizeexact` 7.77 ms・`voidwave` 36.5 ms・`fontsize` 31.1 ms・`inherited` 4.59 ms・`child` 1.89 ms・`scroll` 1.16/1.30 ms・`card-grid` 3.74 ms・`animate` 13.2 ms | 全行現行ゲート上限内を維持（M7〜M9 全段で非退行） |
| **性能** | Chrome との比（`run-matrix.sh pair`） | `hover` 0.59〜0.78x・`text` 0.33〜0.68x・`scroll` 0.47〜0.50x・`inherited` 0.41x・`animate` 0.43x・`resize` 0.35〜0.95x | **全対象場面 `≤ 1.15x`**（M6h・GA 条件） |
| **メモリ** | 保持ヒープ（`varied-list-2000` / `large-list-2000`） | **`11.91 / 2.37 MB`**（2026-12-08・M7-6 後。保つ画素 `7.78 / 16.4 MB`。M7-5 後 `11.86 / 2.34 MB`・M7-4c 後 `12.89 / 2.41 MB`・M7-4b 後 `13.01 / 2.43 MB`。M7-5 の減分はプロセス共有の字句の記憶の満ち具合） | 現行上限内維持（`13.5 / 4.1 MB`・画素 `10 / 20 MB`） |
| **メモリ** | GC 停止（p99 / 最長・JFR） | `:core` 単体 **4.65 / 4.65 ms**（M3f-10・`LogicWorkerProbeMain`。MOD は MC 側起因で最長 21.8 ms） | `:core` 単体 **p99 `≤ 10.5 ms`・最長 `≤ 16.7 ms`**（M3f-10 達成。以後非退行） |
| **開発体験** | `api.ui` 独自名・`State` 購読リーク | `UI.java` 132 メソッド・切り替えごとにリーク増加 | 独自名最小化・**100 回切替後の購読数＝1 回目**（M6f） |
| **構造** | 経路数 / 中間表現段数 / 1,000 行超クラス / `UNGUARDED` 状態 | **`1` / `3 段` / `0` / `0`** | 全項目現状維持（`1` / `3` / `0` / `0`） |
| **構造** | 可変 static / `ThreadLocal` / 旧名ファイル | `31`（不変表を除く。分類 106 行のうち不変表 43 行を除く 63 行）/ `3` / `1,478` | 可変 static `≤ 31`・分類 `≤ 63`（M7-0 で不変表除外・`<=`）・旧名 `0`（M6a） |
| **依存** | `:core`系 `org.lwjgl` / `com.sun.jna` / 同梱ネイティブ | `:core-lwjgl` 4 のみ / `0` / `0`（MOD も `0`） | 現状維持（GA 条件達成済み） |

*(注: 旧 KPI にあった「`:core ≤ 120,000 行`」は、純 Java 化決定 CF による正味増分と逆行するため M7-0 で廃止した。構造の健全性は「1,000 行超 `0`」「層 DAG」「単一経路」「拡張ファイル数 KPI」で管理する。)*

---

## 5. 運用ルール（改訂 8 原則）

1. **優先順位表の一本化**: 本流（M3f 残・M7〜M9・M6）は本書 §3、GA 後の拡張（Track P）は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) §2 の 1 表ずつだけを正とする。
2. **壊れた表現の上に対症療法キャッシュを積まない**: 拡張性・速度・正確性の課題が出たら、データ表現（構造化値・論理座標・`BreakToken`・型付き命令）から直す。
3. **変更検知と持ち越しの統制**: 入口は `ChangeLedger` のみとし、DOM 汚れ印・版番号カウンタを禁止する。フレームを跨ぐ持ち越しは全て `cross-frame-state.txt` に鍵と全再計算オラクル `@Test` を登録する（`MAX_UNGUARDED = 0`）。
4. **プロセスグローバル可変状態の禁止**: 新規 `Shortcut`・プロセス共通エポック・`ThreadLocal` 業務状態を禁止し、ビュー単位に閉じる（不変ルックアップ表は可変 static 枠から除外）。
5. **クラス規模とコード生成の統制**: 1,000 行超クラス `0` をハード制約とし、手書き新規クラスの目安を `≤ 600 行` とする（**自動生成コードは 600 行制限から除外**し、`:core` 総行数上限は設けない）。行数合わせだけの単一継承ラッパーを禁止する。
6. **検証は外から見た正しさと実測で行う**: 正しさは WPT・`FrameOracle`・3 者画素一致（CPU / GL / Vulkan）・確認済みゴールデンで固定し、性能は同一環境での交互 A/B 中央値と `memoryAndLatencyGate` / `costGate` で判定する。
7. **完了の定義**: 新経路の切替と同時に旧経路（`OrthogonalBoxes`・`Multicol.Slice`・`ScrollRetain` 等）を削除し、全ゲート緑と §4 の KPI 更新をもって完了とする。
8. **計画書は状態表であり作業ログではない**: 作業のたびに §0 と §4 のみを上書きし、詳細な変更経緯・調査メモはコミット本文および `archive/` へ分離する。

---

## 6. アーカイブおよび他文書との関係

- 2026-12-07（M3g 完了直後）までの本編全文（決定 A〜CP、M3e・M3f・M3g・M6b〜M6j の作業記録、§4.1 の旧内訳）は [`archive/09_plan_v3_through_m3g.md`](archive/09_plan_v3_through_m3g.md) に原文のまま退避した。
- 旧計画（C/K/L/W 系）、`§6-1〜205` の知見（`RegressionCatalogTest` が参照する付録 3）、および過去のフェーズ詳細（付録 6・7、`archive/00`〜`08`）は [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) から辿れる。
- GA（v2.0.0）後の機能拡張・ホスト拡張・ベンチ比較は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) が扱う（本計画の M3f-7 スクロール・M6c/M6j 装飾延期分も同書へ統合済み）。
- 実装全体像・性能値・対応範囲の公開文書は [`../ARCHITECTURE.md`](../ARCHITECTURE.md)・[`../BENCHMARK.md`](../BENCHMARK.md)・[`../COVERAGE.md`](../COVERAGE.md) を本計画の完了に合わせて同期する。