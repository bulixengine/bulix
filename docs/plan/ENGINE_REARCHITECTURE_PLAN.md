# EnderFrameLib 根本再設計プラン（Engine v3: 破壊的アーキテクチャ刷新）

> **更新日**: 2026-11-30（M3b-4.30f〔描くフレームが待たせる項目の写し・積み直したクリップ・ずらした影の形とグラデーション・字の色の表を作らない。期限付きの緩和 ①④ を戻した。§3.4〕を完了した。未達の目標の見込みを点検し、M3b-5 を測り直しと目標の置き直し〔M3b-5a〕と完了ゲート〔M3b-5b〕に分け、`Shortcut`・`EngineFlags` を消す段 4.31 と、割り当ての無い 1,000 行超のクラスを分ける段 M5-9 を新設した〔§0・§3.4・§3.7・§4〕。M3b-4.30e〔命令の描画 ID の綴りの語を消し、ID を持ち主の節と部品の番号から組む。§3.4〕を完了した。テストの棚卸し〔使い手の無い本体の部品 16 クラスと、それだけを試すテスト・テスト側だけの部品・計測だけのテストを消し、重複したテストと構造の番人を 1 か所へ寄せた。§0・§4〕。M3b-4.30d〔付帯情報のオブジェクト `RenderHints` を消し、生成器が語へ直接書く〕を完了し、残りを 4.30e〔描画 ID の綴りの語〕・4.30f〔残りの緩和〕に分けた〔§3.4〕。同日、M3b-4.30 を着手の調べで 4.30a〜4.30d に分け、4.30a〔節の錨を描く命令に数えない記録にし、走査が使い回す錨へ直接写す〕・4.30b〔重ね描きを詰めた命令にし、列だけのフレームを消す〕・4.30c〔値の項目 `DisplayItem` を全モジュールから消し、テストは道具の値で読む〕を完了した。2026-11-29 には設計点検と方針の議論を反映し〔§1.9。決定 AB〜AG〕、M3b-4.27a〜4.29 を完了した。それより前の更新は各節の日付と各段のコミットの本文）
> **対象**: `:core`（623 ファイル・約 11.1 万行。`com.nishiyu.enderframelib.core.*` / `common.*` / `api.*`）と組み込みサンプル MOD（`:mod`。`mod/src/main/java/...`）の境界・描画・ホスト層を含む全体構造。
> **旧計画の全面撤回宣言（2026-11-24）**: 従来の `C 系`・`K 系`・`K5b`・`L5 (W0〜W3)`・`K4h`・`B14` と `core/DESIGN_INCREMENTAL_KERNEL.md` の「既存キャッシュ温存＋増分カーネル延命」方針は撤回・凍結した（§1.2）。本計画は**破壊的変更を全面的に許可**し、データ表現・中間表現・描画契約・ホスト統合の土台を作り直す。
> **この文書の書き方（運用ルール 8）**: 本書は**状態表であり作業ログではない**。段ごとの経緯・途中で分かった点・変異検証の記録はコミットの本文と [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) に書く。2026-11-26 以前の本文（M1 の段の記録・M2a の設計とスパイクの実測・M2b〜M2c の作業記録）は、原文のまま ARCHIVE の索引から辿れる `archive/07` へ移した。

---

## 0. 現在地（2026-11-30。作業のたびに上書きする）

| 項目 | 状態 |
| :--- | :--- |
| 完了 | M0・M1・M2a・M2b（WPT 170/260）・M2c（経路を 1 本化。§3.2）・M3a（MOD の旧レンダラの撤去。§3.3）・**M3b-1〜M3b-3**（描画は DOM を読まない・`DisplayScene`・問い合わせを scene から）・**M3b-4.1〜4.30f**（詰めた描画命令 `DrawOps`・走査器 `SceneWalker` がシーンを直接たどる唯一の描画の経路・表示項目の列と一時アダプタの削除・カリングと描き直す範囲を動いている節と変わったチャンクで決める・シーンは索引を持たず節から層を根から番号の範囲で引く・GPU と CPU の描画器は呼び合わず、どちらも自分の `SceneRasterizer` を回す・描画側は描く項目を命令の語から直接読む〔`PaintItem`〕・節の錨は描く命令に数えない記録で、走査が使い回す錨へ直接写す・重ね描きは詰めた命令で、列だけのフレームは無い・値の項目 `DisplayItem` は無く、テストは道具の値 `TestItem` で読む・付帯情報はオブジェクトでなく生成器が語へ直接書く・命令は描画 ID の綴りを持たず、ID は持ち主の節と部品の番号から組む・描くフレームは待たせる項目の写し・積み直したクリップ・ずらした影の形とグラデーション・字の色の表を作らない。1 行ずつ §3.4）・**M5-1〜M5-3a・M5-5**（DOM の分割・文字の測定の記憶。§3.7）。独立トラック P1a・P4-1（機能拡張の計画書） |
| 進行中 | **M3b**（4.31 と、目標の置き直し M3b-5a・完了ゲート M3b-5b。§3.4）・**M5**（M5-4・M5-6〜M5-9 と完了ゲート M5-3b〔M3b・M4 の後〕。§3.7） |
| 次の一手 | **4.31** `Shortcut`・`EngineFlags` を消す → **M3b-5a** 未達の目標を今の経路の内訳で測り直し、届く値に置き直すか届かせる段を割り当てる → **M3b-5b** 完了ゲート。前提なしの決定 Z（公開文書の旧経路の値に注記）はいつでも。DOM の側の M5-6・M5-7 は M3b と並行してよい。残る穴は G3 multicol（M3c） |
| 止まっている条件 | なし |
| 性能の現在地（2026-11-30。M3b-4.30f の後） | 4.30f は描くフレームの確保を減らす段で、`costGate` の CPU の描画器の行 11 本が −5〜−23%（`surface_test.html scroll cpu` 197,289 → 151,508 B/フレーム。4.24b の前は 159,886 B。最大の分は字の色の表〔約 2 割〕。経路の回数は全行同じ）。交互 A/B（HEAD との 5 回の中央値）は CPU の 5 本が −0.4〜−6.9%、GL・Vulkan の 3 本（3 回）は +0.7〜−0.1%（閾値 3% の内）。ヒープ 25.94 / 8.12 MB（同じ）。ゲートは緑: `card-grid-3000:scroll` 3.85 ms・`scrolllive` 6.44 ms・`large-list-8000:child` 1.81 ms・`large-list-8000:scroll` 1.01 ms。4.30a〜4.30e の数値は §3.4 の各行（ヒープは 4.30e で 27.6 / 8.9 → 26.0 / 8.1 MB）。デモの `CatalogApp` は 4.27b の後に CPU 3.06 ms・GL 2.23 ms（測り直していない）。目標まで: 1 件挿入 `≤ 1.0 ms` は残り約 0.5〜1.1 ms（§4.1）、`fontsize` の 1 スレッド `≤ 46.6 ms` は未達（主因のカスケードは M5-8）。段ごとの A/B はコミットの本文 |
| 方針と点検 | §1.4（構造点検。決定 I〜L・Y）・§1.5（エンジンを越える方針。決定 M〜Q）・§1.6（設計判断。決定 R〜W）・§1.7（最適化の候補。決定 X。採否は各段の最初のスパイク）・§1.8（外からの評価。決定 Z・AA）・§1.9（設計点検と方針の議論。決定 AB〜AG） |
| 優先順位（2026-11-29。§1.9） | ① **M3b の完了**（4.30f・4.31・M3b-5a・M3b-5b。GPU↔CPU の往復は 4.28、描画側のメタ・ID・項目のオブジェクトは 4.29、値の項目 `DisplayItem` は 4.30c、命令の描画 ID の綴りは 4.30e で消した）→ ② 公開文書の旧経路の値への注記（決定 Z。前提なし）と機能拡張の **P7a〜P7c**（今の経路で測り直す・WPT を広げる）→ ③ **M4 の完了**（`EngineView`・`InputController`・論理と描画のスレッドの境界・可変の static の棚卸し）。その後に M5-8・M5-4（スパイクは ④ から）・M3c・M3d。機能拡張の P3a・P3d〜P3h は凍結のまま、P6 は M3b・M4 の後に解ける（同書 §1.7） |
| 期限付きの緩和 | ① 走査器は描くたびに見えるチャンクをたどって項目を組む（4.16・4.24b。列を使い回さない）。描く項目は 4.29 から使い回す読み口でメタ・ID・項目のオブジェクトを作らず、節の錨も 4.30a から使い回す（錨の確保は戻した）。待たせた項目の写し・命令が自分のクリップを持つときの積み直したクリップ・基準のずれを足した影の形とグラデーションの確保は 4.30f で戻した（待たせる項目は走査器の置き場へ写し、自分のクリップと基準のずれは描画側が足す）。残る描くたびの確保は走査の文脈（`WalkBox`・祖先のクリップの連鎖）と CPU の描画器の画素命令の部品（近道の領域 `Fast`・シェーダーの閉包・角の半径の写し）で、記録だけ（行き先は M3b-5a の内訳で決める） ② ヒープの上限（`varied-list-2000` 68.5 MB・`large-list-2000` 19.3 MB）と latency の 2 行（`fontsize`・`child`。基準の表の上限は実測の 2 倍＋3 ms。時間の上限は `-Dgate.enforceTiming` のときだけ見る）は新経路の実測上限で、M3b-5b で 28.0 / 9.0 MB（決定 J）と、M3b-5a で置き直した latency の上限（今は 46.6 / 16.5 ms）へ戻す ③ `P8AllocationReductionTest` は 4.30a で 48 KB/行へ戻した（実測 40,023 B/行）④ 済み: `costGate` の描く行の確保は 4.29 で 4.24b の前の基準より下へ戻し、最後に残った `surface_test.html scroll cpu` も 4.30f で 197 → 152 KB/フレーム（4.24b の前 160 KB）にした。`P8bRetentionTest` の天井は 30 MB |
| 二重に持っているもの | なし（4.30c で値の項目 `DisplayItem`・`PaintCell` を全モジュール・テスト・ベンチから消した）: 描く項目は命令の語を読む `OpItem`（描画側は `PaintItem` で読む）、節の錨は描く項目ではなく、重ね描きは詰めた命令（`OverlayOps`）。鍵と部品の番号は `PaintKeys`。テストは道具の値 `TestItem`（`TestItems` が走査の読み口から写す。本体は作らず読まない）。付帯情報のオブジェクト `RenderHints` は 4.30d で消した（生成器が語へ直接書く）。命令の描画 ID の綴り（持ち主の ID・接尾辞・通し番号の語）と節ごとの部品の ID の記憶 `partKey` は 4.30e で消した（ID は持ち主の節と部品の番号から組む。`PaintParts`）。メタの入力 `RenderMeta` は付帯情報を持たない生成器の入力としてだけ残り、読む側・テストの道具・MOD には無く、語から値に戻す口も無い。列だけのフレームと列はどこにも持たない。一時アダプタ・旧経路は 0 |
| 凍結中の例外 | **なし**（M2c で凍結した `TreePainter` の例外 4 つは全て M3b-2 で削除済み） |
| 点検で見つけた歪み | §1.4 の表（2026-11-28）。13 項目を M3b-4.8〜4.30・M3b-5・M5-3b に振り分けた（済んだものは表の各行）。表の外に足すときは §1.4 に行を足してから |
| 見つけた退行（2026-11-28。4.24a〜4.27b で回収した） | `latency:card-grid-3000:scroll`（3,000 枚のカードがどれも `transition`・`overflow: hidden`・影を持つ）が 575.9 ms だった（`large-list-8000:scroll` は 1.41 ms）。原因は §1.4 の 13、方針は決定 Y。4.24a〜4.27a で約 4 ms に回収し、シーンを組み直すフレーム（`scrolllive`）は 4.27b で約 7 ms にした（§4）。残りは CPU の描画器の影のラスタの線引き（§1.9 決定 AB。§2.3 の候補の行） |
| 目標の点検（2026-11-30） | M3b の完了ゲートの性能の目標のうち、1 件挿入 `≤ 1.0 ms`（残りの費用の一部を M5-4 へ回し、`chunkIntact` は手を入れないと決めた）・幅の変更 `≤ 0.20 ms`（GL で未計測）・`fontsize` `≤ 46.6 ms`（M5-8 で減る分の見積もりが無い）と、`voidwave` を開く `≤ 5.5 ms`（旧経路の描画を含まない値から置いた）・増分専用のコード `≤ 1,000 行`（`BoxTreeCompiler` と `SceneEmitter` だけで超える）は今の内訳から導けず（決定 R）、このままでは M3b-5 が閉じない。M3b-5a で置き直す。`Shortcut`・`EngineFlags` `0` と、割り当ての無い 1,000 行超のクラス（`:core` 3・MOD 2）は受け持つ段が無かったので 4.31・M5-9 を足した |
| 一時的に無い機能 | multicol（G3。M3c で戻す）。見つけたテストは `@Disabled` で理由に G 番号を書いて残す（`MulticolTest` は落ちる 12 件だけをメソッド単位で止め、今の経路で通る 2 件は有効） |
| テストの棚卸し（2026-11-30） | 本流から呼ばれずテストだけが残していた部品（M3a の残りの角丸の帯・字形の置き場・FBO のプール、`ClipResolver`・`LayerAtlas`・`GsubTable` ほか 16 クラス）とそのテスト、テスト側だけの SIMD 部品と MOD の AWT 描画、判定の無い計測テスト、空の `:mod:benchmark` を消した。重複したアンカーのテスト・行数のラチェット・循環と純度の番人・`SceneRasterizer` を読む 17 本は `ArchitectureHealthTest`・`PackageCycleRatchetTest` へ寄せた（消した型は `UNWIRED_OR_REMOVED_TYPES`）。MOD の型にも SPI にも触れないテスト 13 本と、`SafeHttpClient` の転送のテストは `:core` へ移した |

---

## 1. 根本診断と旧計画の撤回一覧

実コード全体の構造調査により、パフォーマンスと保守性が改善せず「1 つ直すと別の欠陥と費用が出る」ループに陥っていた理由は、アルゴリズムの細部ではなく**土台となる 5 つの構造的崩壊**にあると特定した。

### 1.1 実コードで確認された 5 つの根本欠陥

1. **名ばかりの DoD と、超肥大・可変 OOP ツリー（`LayoutBox`）への不変メモ化の無理な接ぎ木**
   - オフヒープ SoA（`core/src/main/java/com/nishiyu/enderframelib/core/kernel/memory/DocumentArena.java`）を参照しているのは `:core` 全 515 ファイル中 **6 ファイル**のみで、DOM 木（`HtmlNode` 1,399 行）とオフヒープ列の二重同期にとどまっている。
   - `ComputedStyle`（`core/src/main/java/com/nishiyu/enderframelib/core/css/ComputedStyle.java`、2,095 行）は `PackedCssValue` を辺の一部キャッシュ（`packedEdges()`）等にしか使わず、本体は **`CssValue[207]` の文字列ラッパー配列**＋弱参照 `ConcurrentHashMap`（`CssValue.TABLE`）＋ `asMap()` 経由の `Map<String, String>` 受け渡しで動いている。
   - 1 つの要素がヒープ上で以下の 10 個超の可変オブジェクトに分散している：
     - `HtmlNode`（1,399 行・17 フィールド宣言：`AttributeMap`, `ChildList`, `Rare`, `classAtoms`）
     - `InteractionState.StateFlags`（`core/src/main/java/com/nishiyu/enderframelib/core/dom/InteractionState.java`、約 25 欄 + `StateStyleMemo`）
     - `ComputedStyle`（2,095 行・24 欄：`CssValue[207]`, `StyleMap`, `StyleSlice`×4, `ObjMemo`/`ConcurrentHashMap`, `CachedFace`/`CachedTextStyle`）
     - `LayoutBox`（`core/src/main/java/com/nishiyu/enderframelib/core/layout/LayoutBox.java`、**1,785 行・81 インスタンスフィールド宣言**：`children` + `elementChildren` 二重木、幾何、`overrideWidth/Height`, `floatSpace`, `inlineFragments`, `spareFragments`, `TextCache`, `PaintStamps` 用 8 欄）
     - `MeasureMemo`（`core/src/main/java/com/nishiyu/enderframelib/core/layout/MeasureMemo.java`、799 行・**41 欄・17 フラグ** + 出力丸コピー `outW..outBL` + `TentativeSlots`）
     - `PlacementMemo`（`core/src/main/java/com/nishiyu/enderframelib/core/layout/PlacementMemo.java`、342 行・**11 欄**）
     - `FragmentPaint.Memo`（`core/src/main/java/com/nishiyu/enderframelib/core/paint/FragmentPaint.java`、**52 欄**を `IdentityHashMap` 管理）
   - 同一の巨大な可変 `LayoutBox` 上に「入力・一時通信欄（`overrideWidth`, `floatSpace`）・最終出力・4 種の記憶・ロックフリーダーティリスト」を同居させてその場破壊（in-place mutation）しているため、他段の記憶が壊れるバグが構造的に止まらない。その防衛として `PaintStamps.shape()`（約 40 欄ハッシュ）や `resetPlacements` が膨張し、保持ヒープは `varied-list-2000` **40.2 MB（Chrome 1.55x）**・`large-list-2000` **10.0 MB（Chrome 2.0x）** に悪化している。

2. **7〜8 系統の独立キャッシュ／無効化言語とプロセスグローバル状態の汚染**
   - 増分・キャッシュ・検証専用コードだけで **43 ファイル・6,527 行** が並立している：
     - DOM（`ChangeLedger` + `StateFlags` + `InvalidationLevel`）→ Style（`StateStyleMemo` + `ShareCache` + `DIFF_MEMO` + `SLICE_POOLS` + `CssValue.TABLE`）→ Box（`ReusableTable` + `PartialBuild` + `ChildWindow`）→ Measure（`MeasureMemo` + `LayoutReads` 619 行・27 種 `ReadKind`）→ Place（`PlacementMemo` + `PlacementDeps` + `VirtualFlowState`）→ Paint（`PaintStamps` + `FragmentPaint.Memo` + `InkState` + `windowShift`）→ Scene（`PaintSceneDriver` `RetainRanges`/`RangeBounds`/`reconcileIndex`）。
   - 各段が前段を信用できず子全員を記憶照会（約 1 µs/子）するため、8,000 行リスト 1 件挿入は超線形（**7.89 ms**）に悪化する。
   - `:core` 全体に **38 個のグローバル `Shortcut` スイッチ**（`Shortcut.java`）・**50 個の `static volatile`**・**27 個の `ThreadLocal`**・**17 個のグローバル `Atomic`/`LongAdder`**（`LayoutBox.{SHAPE_EPOCH, STRUCT_EPOCH, CONTAINER_EPOCH, PAINT_EPOCH, renderBoundary}`, `MeasureMemo.MEASUREMENT_EPOCH` 等）が散在し、複数ビュー間でキャッシュを巻き添え無効化する。`UiView.rebuildWindowAtBoxFrame` では `scrollState` を一時的に過去値へ書き戻す時間巻き戻しハックまで発生している。

3. **6〜7 段の IR 変換と「フラット `DisplayItem` 配列」の構造ボトルネック**
   - 1 フレーム描画までに `HtmlNode` → `LayoutBox.elementChildren` → `LayoutBox.children` → `Fragment`（8 層・永続 B 木チャンク）→ **フラット `DisplayItem[]`**（`core/src/main/java/com/nishiyu/enderframelib/core/paint/model/DisplayItem.java` + `PaintCell` + `ImmutableItemList`：`String id`, `Map<String, String> events`, `RenderHints.parentId`, `int` 丸め座標）→ `PaintSceneDriver`（926 行）へと 6〜7 段の変換が走る。
   - `Fragment` が持っていた階層構造を `DisplayListBuilder`（922 行）の出口でフラット配列へ潰すため、下流の `PaintSceneDriver` が毎フレーム `Long2IntOpenHashMap` / `parentIdx[]` / `RetainRanges` / `RangeBounds` で **「潰された親子関係・レイヤー・スクロール範囲を逆算・再復元」** している。
   - これが `showcase` 幅変更の **66%（0.273 / 0.414 ms）** と `varied-list-2000 fontsize` の 4〜23 スレッド頭打ち（**10.76 ms > 144Hz 予算 6.94 ms**）の主因である。

4. **`:core` とサンプル MOD の二重レンダラ・L5 ピンポン実行・ホスト層の分裂**
   - `:core`（+ `:core-gl` 1,727 行・`:core-vulkan` 3,330 行）に約 1 万行の独立レンダラがあるにもかかわらず、MOD 側は `EnderFrameBuiltInConfig.useCoreBackend = false` が既定で、**9,369 行の別レンダラ**（`src/main/java/com/nishiyu/enderframelib/client/renderer/` 配下の `LayerCompositor` 1,399 行・`DisplayItemDrawer` 1,007 行・`WebSdfShader` 982 行・`TextElementRenderer` 547 行・`OutlineTextRenderer` 392 行等）が実稼働している。`CoreGpuSurface` を有効化しても `<scene-3d>` や一部画像でフォールバックし、`SurfaceRenderer` が毎回 `AbsoluteItems.of()` で全要素変換を行う。
   - `:core` の L5 内部も `GpuRenderBackend`（1,174 行）→ `CpuFallback.renderOnto` → `SoftwareRenderBackend`（1,259 行）→ `GpuSink` という**制御逆転のピンポン往復**のまま残っている。
   - L6 ホスト層は `UiView`（`core/src/main/java/com/nishiyu/enderframelib/common/UiView.java`、2,005 行・41 欄）に Minecraft サーバー同期由来の状態（`serverManaged`, `headlessState`, `lastSyncRequestTime`, `shouldRequestSync()`, `explicitSize`, `applyOverrides()`）が混在し、その上で `StandaloneView`（1,060 行）と MOD 側 `SessionContext` / `EnderScreenDelegate`（1,298 行）/ `TextareaEditor` が編集・ポップアップ・入力処理を重複実装している。また MOD 側 `client.*` に 5 組の直接パッケージ循環がある。

5. **形式ラチェットと既存キャッシュ温存による構造的ロックイン**
   - `LayerDependencyRatchetTest` は層間の上向き参照しか検査しないため、同一層内の巨大化（`core.css` 17,396 行、`core.layout` 16,490 行、`core.paint` 13,350 行、1,000 行超クラス `:core` 単独 19 個）を見逃す。
   - `IncrementalStateRatchetTest` は既に破綻した状態数（`MeasureMemo` 41 欄・17 フラグ、`FragmentPaint.Memo` 52 欄、`Shortcut` 27/38 個等）を上限固定しただけである。
   - `costGate` の内部カウンタ `memo*` 固定が「可変 `LayoutBox` + フラット `DisplayItem` + `CssValue[207]`」という土台の刷新を阻害し、K 系 → L 系 → W 系と増分層を積み増す袋小路を生んでいる。

### 1.2 撤回する旧計画・旧指示一覧

| 撤回対象 | 旧計画での役割 | 撤回理由 |
| :--- | :--- | :--- |
| **K5b（L3 / L4: 可変 `LayoutBox` + `PartialBuild` + 多段メモ群延命）** | `ChangeLedger` の下流に `PartialBuild` を置き、可変 `LayoutBox` / `MeasureMemo` / `PlacementMemo` を温存したまま入口を付け替え | 可変 `LayoutBox` と多段キャッシュを残したまま入口だけを付け替えても下流の照会コスト（1 µs/子）が消えない（※追記専用台帳 `ChangeLedger` 159 行自体は撤回せず、M2a の `BoxTreeCompiler` の唯一の入力側変更通知へ引き継ぐ） |
| **L5（W0〜W3: 窓の伝播 + Fenwick）** | `ChildWindow` を `MeasureMemo` / `PlacementMemo` / `FragmentPaint` へ伝播 | 破綻した 3 つのメモ言語を延命した上にさらに特殊な窓境界判定を各段へ埋め込む複雑化ループになる |
| **K4h** | `FragmentPaint.Memo`・`memoFrameKey`・`InkState` の窓シフト延命 | フラット `DisplayItem` と `FragmentPaint.Memo`（52 欄）自体を廃止して階層的 `DisplayScene` へ置き換えるべきため |
| **K6 / K0b** | 3 種の `*Verifier` 統合、`FrameScheduler` のみ分離 | `*Verifier`・可変記憶群を丸ごと削除するため統合自体が不要 |
| **B14 / B5 / A15（旧前提）** | `FragmentPaint` 並列化・`LayoutBox` 疎欄の `LayoutArena` 化・`LayoutBox` 上の SPI | すべて可変 `LayoutBox` とフラット `DisplayItem` を温存する対症療法のため、新モデル（Phase M1〜M3）へ吸収・刷新 |
| **`DESIGN_INCREMENTAL_KERNEL.md` & 旧運用ルール 8〜10** | 読み取り台帳 `LayoutReads`・`IncrementalStateRatchetTest`・`Shortcut` 基準の運用 | 壊れた前提の固定を解き、破壊的単純化を最優先するため廃止 |

### 1.3 M2 の中間診断（2026-11-26）

M0〜M2c ④-3 前半（63 コミット）を実際のコードで点検した。M1 と新経路のレイアウトは成功している（WPT 170/260、8,000 行の 1 件挿入 0.12 ms、新経路のクラスは全て 600 行以下）。しかし計画全体では、次の 5 点で目的から外れていた。

1. **削らずに足している**: `:core` 本体は M0 着手前の 113,195 行・515 ファイルから **130,093 行・633 ファイル（+15%）** に増えた。M2b の削除対象（`LayoutBox` 1,663 行・`MeasureMemo` 775・`LayoutReads` 624・`RenderPipeline` 1,324・旧エンジン約 5,000 行ほか）は全て残っている。`Shortcut` 33・`static volatile` 48・`ThreadLocal` 28・1,000 行超のクラス 18 個（M0 前は 19）も、ほとんど動いていない。削除を最後の段（旧 M2b-6）に集め、その前に M2c を挟んだため、運用ルール 7（同じフェーズの中で削除する）が事実上止まっていた。
2. **端から端で測ると新経路のほうが重く遅い**: 新経路を既定にすると、`varied-list-2000` の保持ヒープは **53 MB**（旧経路 35.7 MB・上限 46.7 MB・M2b の中間目標 14 MB）。showcase の hover の 1 フレームは **旧経路の 2.5 倍**、文字の変更は **1.3 倍**。M2a の関門はレイアウトだけ（描画なし）で判定していたので、§1.1-3 で主因とした描画が関門の外にあった。
3. **中間表現の段数が減っていない**: 出力を `DisplayItem` のまま据え置いた（`DisplayScene` 化は M3b）ので、新経路は `DOM → BoxNode（2 つの木）→ LayoutFragment → PaintNode → PaintView → 旧 Fragment/FragSeq → DisplayItem[]（文字列 ID・絶対座標）→ PaintSceneDriver` となり、§1.1-3 で問題にした段数のままだった。新しい描画は旧描画の上に乗っている（`TreeStacking` 541 行は旧 `PaintOrder` を 23 か所で参照し、`TreePainter` は旧 `FragmentPaint` の `Fragment`/`FragSeq` を使う）。このままでは M3b でもう一度書き直すことになる。
4. **禁止した記憶の形が新経路で再発した**: `TreePainter` の記憶は次の 4 つを持つ。描く文脈（絶対位置・クリップ・`parentId` の文字列・キャンバスの役・ビューポート）の多欄照合（`PaintStamps` 型）、子から親へ伝える `reusable`（純粋性の述語）、描画が DOM を直接読むための台帳の祖先の照合、使い回さない部品の列挙。原因は 2 つある。出力の契約が絶対座標・文字列 ID の平坦な列であることと、描画の入力が不変でない（属性・入力の値を DOM から読む）ことである。契約を変えずに速くしようとする限り、照合は増え続ける。
5. **切り替えの条件と番人が旧経路に縛っていた**: 既定を切り替える条件「hover・文字の変更が旧経路比 ≤ 1.0」は、対症療法の記憶で速くした旧経路に勝つまで、新経路に記憶を足させる。番人（`LegacyParityTest`・`PaintTreeParityTest` の表示リストの全項目の一致・`GeometryDeviationsTest`）は、新しいコードに旧経路の構造（`parentId`・`PaintOrder` の層）まで写させた。加えて計画書が作業ログになり（旧 §3.4.1 は約 88 KB、1 つのセルが最大 31,810 字）、状態と止まっている条件が読めなくなっていた。

**軌道修正（2026-11-26 に決定。§2・§3・§5 に反映済み）**

| # | 決定 | 理由（上の番号） |
| :---: | :--- | :---: |
| A | **一本化と削除を先にする**: M2c を「新経路への一本化と旧経路の削除」に作り直し、旧 M2b-6 を吸収する。旧経路の削除の前に、新経路の速さを旧経路の水準まで上げる仕事はしない | 1・5 |
| B | **切り替えの条件を絶対値と自己比較にする**: `memoryAndLatencyGate` の `latency:*`（絶対の上限）と `ab-inc-vs-full:*`（同じ経路の増分と全再計算の比）を新経路で満たすこと。旧経路との比（`ab-v3-vs-legacy`）は記録だけにして、合否には使わない | 5 |
| C | **正しさの物差しから旧経路を外す**: 正しさは、仕様（WPT）・自分自身の全再計算（`FrameOracle`・`IncrementalOracleTest`）・CPU / GL / Vulkan の 3 者画素一致・人が確かめて取り直したゴールデンだけで判定する。旧経路との一致を求めるテストは旧経路と一緒に削除する | 5 |
| D | **出力の作り直し（M3b）を描画の最適化より先にする**: 平坦な `DisplayItem` を出す新しい描画には、正しさの修正以外の最適化を足さない。`TreePainter` の記憶は今の形で凍結し（§3.2）、M3b で `DisplayScene` に置き換えて消す | 3・4 |
| E | **中間表現は 3 段まで**: `BoxNode` → `LayoutFragment` → `DisplayScene`。描画用の木（`PaintNode`/`PaintView`）は M3b で `SceneLayer` に吸収し、別の木として残さない（§2.3） | 3 |
| F | **描画は DOM を読まない**: 描画に要る DOM の値（属性・入力の値・画像の到着など）は、`BoxTreeCompiler` が台帳の下で `BoxNode` に取り込む。これで描画の記憶は `(断片 ==, 最新の箱 ==)` の 1 層だけになる（§2.1-3） | 4 |
| G | **関門は端から端で測る**: 以後の関門・切り替え・完了の性能条件は、描画とバックエンドへの受け渡しまで含めた 1 フレームと保持ヒープで判定する | 2 |
| H | **計画書は状態表にする**（運用ルール 8） | 5 |

### 1.4 M3b-4.7 の後の構造点検（2026-11-28）

M3b-4.7 の時点のコードを 2 つの独立した点検（Claude・Gemini）で読み、結果を突き合わせて実コードで確かめた。L2・L3（`BoxTreeCompiler`・`LayoutCache`・`LayoutFragment`）・M3b-3 の問い合わせ・凍結例外 0・旧型の再登場を止める `ArchitectureHealthTest`・画素で確かめる番人は健全である。**性能の目標はまだ回収していない**（§4: ヒープ 68.2 / 16.2 MB・8,000 行の 1 件挿入 19.1 ms。どれも M0 前より重い）。M3b-4.2〜4.7 は経路を入れ替える段で、性能は横ばいか少し悪い（costGate +3〜7%）。回収は M3b-4.8〜4.30 にかかる。歪みのほとんどは「`DisplayItem` の列を残したまま段階的に移した仮の足場」に集まっている。

| # | 歪み（場所） | 消す段 |
| :---: | :--- | :---: |
| 1 | **走査器が平らな列から階層を毎フレーム戻す**: `SceneWalker#index` が全項目の文字列 ID を `AtomTable.shared().intern`（プロセス共有の表）で番号にし、親を鍵の表で引き直す。`ScrollContentRanges` は親を最大 128 段たどる。§1.1-3 の「潰した階層の逆算」と同じ形 | M3b-4.18・4.24a・4.24b（**済**。走査器はシーンをたどり、項目の親は走査が層の入れ子で渡す錨 `WalkAnchor`） |
| 2 | **`DrawOp.Item` が `DisplayItem` とほぼ同じ 24 欄**（`String id`・`baseNodeId`・`Map events`・`RenderMeta`・`AnimationSpec`）。§2.1-3 に反し、シーンのヒープが 12.13 → 35.29 MB（`varied-list-2000`） | M3b-4.10（**済**。層ごとの `int[]`＋参照の表 `DrawOps` に詰め、命令ごとのオブジェクト・描画 ID の文字列を持たない。シーンは 15.80 MB。節の錨だけの命令〔`NODE`〕は走査の錨の値として残り、`DisplayItem` とともに M3b-4.30 で消える〔4.24b から移した〕） |
| 3 | **`SceneLayer` が参照と写しを両方持つ約 48 欄**（`box`・`frag`・`node`・`style`・`firstLine` と、辺 12 個・`runs` などの写し）。`ops` は後付け（`attachOps`。final でない）。層ごとの `new ComputedStyle` は薄い包みで寄与は小さい | M3b-4.9〜4.11（**済**: `runs` は M3b-4.10 で `ops` へ、M3b-4.11 で `ops` を final に・読まれない `scrollClipW`/`scrollClipH`・legend の印を削除。変形・クリップ・効果・sticky の欄は M3d の property tree へ移す。辺の写しは読む箇所が多く残す） |
| 4 | **残す部品が一時アダプタに乗る**: `SceneAdapterBox` を 16 ファイルが参照し、シーンを作る `LayerOps`・`SceneDamage`・生成器（`BoxItemPainter` ほか）を含む。`SceneDamage#children` はチャンクを `ArrayList` に広げ、子の照合ごとに `IdentityHashMap` を 3 つ作る | M3b-4.9（**済**。生成器・`LayerOps`・`SceneDamage` は `SceneLayer` と明示した置き場所を読み、`SceneAdapterBox` を読むのはアダプタの 4 ファイルだけ。M3b-4.24b でアダプタごと削除し、たどりの箱 `WalkBox` を読むのはたどりの部品だけ。`SceneDamage` は同じ位置の同じチャンクを飛ばし、表は違うチャンクがあるときだけ作る） |
| 5 | **GPU と CPU の呼び合い**（§1.1-4）: `GpuRenderBackend` が `cpu.renderOnto(…, this)` で自分を `GpuSink` として渡し、M3b-4.7 で `needsRepaint` も CPU に任せた。§3.4 の削除対象なのに段が決まっていなかった | M3b-4.28（**済**。GPU の描画器は自分の `SceneRasterizer` を回し、図形は画布 `GpuCanvas` へ、断られた図形だけを CPU の画素へ。描き直しの判定も同じ部品の `prepare`） |
| 6 | **移行のためだけの接着**: `RenderBackend#render` の重ね定義・`needsRepaint`、`FrameDamage` の plan → take（同じ入力の実体かで 2 つの呼び出しをつなぐ）、`SceneSource#baseSizeIn`（列の先頭と末尾の `==` でシーンの部分を推定）、再生を消した後の `GpuReplaySink` | M3b-4.12〜4.28（**済**。M3b-4.12: 重ね定義・`needsRepaint`・plan → take・`baseSizeIn`。M3b-4.28: `GpuReplaySink`〔丸めはフレームを回す描画器が `SceneRasterizer#paintOver` に渡す〕） |
| 7 | **機械検査の穴**: `NEW_PATH_SOURCES` に M3b-4.2〜4.7 で足したクラス（`SceneWalker`・`SceneDamage`・`FrameDamage`・`LayerOps` ほか）が入らず、`SceneWalker.java:309`（`RETAIN_SCROLL_LAYERS`）・`FrameDamage.java:67`（`SOFT_DAMAGE`）が `Shortcut` を直接読む | M3b-4.8（**済**。2 つの切り替えを描画器ごとの設定にして `Shortcut` から削除し、M3b-3〜4.7・M5 で足したクラスを一覧へ入れた） |
| 8 | **変化の検出が入口と出口の 2 か所**: `ChangeLedger` に加え、`SceneDamage` が作り直した層の命令を全欄で深く比べる（`Arrays.equals(ops)`）。出力の差分で記憶ではないが、費用は命令の大きさに比例し、多欄の照合に近い | M3b-4.10（**済**。比べるのは詰めた語の `Arrays.equals` と参照の表〔層の中で共有した欄〕の値だけ。行の断片も同じ列で比べる） |
| 9 | **描画が DOM の節を読む**: 生成器が `box.node().tag`・`key()`（文字列）・`paintHandle()` を読む。`SceneEmitter#nodeOf` は生成した箱に `new HtmlNode` を作って `setId` し、匿名の箱を文字列の ID で照合する。使い回しの条件は §2.3 の鍵より 5 つ多い（親の文脈という構造の入力。これ以上増やさない） | M3b-4.9〜4.11（**条件は 2 つに**: 根・legend・親の文脈を外した）・M3b-5（ブロックの文字の層と表の匿名の箱の番号を層・箱の値に） |
| 10 | **行数を合わせる継承の鎖**（M5-3a）: `NodeState` ← `HtmlNode` ← `ElementCssomView` ← `HtmlElement`。上位が `self()` で下へキャストし、コンストラクタで `self()` を渡す。実害は小さいが、§5 ルール 5 の分け方に合わない | M5-3b |
| 11 | **目標と KPI**: ヒープ 14.0 / 5.5 MB に対し、シーン以外の段だけで 13.46 / 4.42 MB（§4.1）。`fontsize` の 4 スレッド ≤ 5.0 ms は並列の再スタイル（P2）が前提。§4 の「現在」は M3b-4.1 のままで測った条件が混ざる。増分のコードの KPI に `SceneDamage` ほかが入っていない | M3b-4.8（**済**。測り直すと、シーン以外の段は 14.02 / 5.28 MB で目標を超える。M3b のヒープの目標を決定 J で置き直した〔§3.4 の完了ゲート・§4.1〕） |
| 12 | **小さな残り物**: 空のディレクトリ `core/paint/tree`、`V3Frame.java:248` の `indexOf`（O(n)。CSSOM のときだけ） | M3b-4.8（**済**） |
| 13 | **宣言された CSS で 1 フレームの費用が文書の大きさに比例する**（2026-11-28。デモの `CatalogApp` で見つけた）: ① `transition`・`animation` を宣言しただけで層に `FLAG_DYNAMIC_BOUNDS` が付き（`SceneLayerProps.java:141`。静的な `transform` も同じ）、親を通って根まで伝わるので、描くフレームのカリング（M3b-4.16）と当たり判定のチャンクの絞り込みが文書全体で止まる ② 走査器の `retainAt`（`SceneWalker.java:311`）が列の位置ごとに保持層の範囲を全部なめ、範囲は `overflow: hidden` のたびにできる（`Overflow#scrolls`）ので、費用が項目の数 × 範囲の数になる。ゲートの文書に補間も切り抜きも無く、見えていなかった | M3b-4.24a（**②の照合は済**。保持層は範囲の始まりで 1 度だけ問う）・M3b-4.25b（**②の候補は済**。候補と中身をまとめる対象は実際にスクロールするコンテナだけ）・M3b-4.26（**①は済**。宣言の印 `FLAG_DECLARES_MOTION` を分け、外すのは動いている節から根までと、シーンが変わったフレームの変わったチャンクだけ。静的な変形は包含矩形に入れた）・M3b-4.27a（変わったチャンクの中も、組むのは補間が始まりうる層だけ。デモで確かめた）・M3b-4.27b（**済**。シーンを組み直すフレームの索引をやめ、節から層を根から番号の範囲で引く。補間を描き続ける時刻は層の値。1 つの塊の流れの前回の子は位置から引く） |

**決定（2026-11-28。§0・§3.4・§4・§5 に反映済み）**

| # | 決定 | 上の番号 |
| :---: | :--- | :---: |
| I | **M3b-4.8〜4.30 を 4 段に分ける**（M3b-4.8 点検の直しと測り直し／M3b-4.9〜4.11 型付きの命令と `SceneLayer` を直接読む生成器・`SceneDamage`／M3b-4.12〜4.29 走査器がシーンを直接たどり、GPU と CPU の呼び合いを解いて列と一時アダプタを削除／M3b-4.30 `DisplayItem` の削除と緩和の戻し）。M3b-4.8〜4.30 は後片付けではなく M3b で最大の段なので、二重持ちを長引かせないよう段ごとに置き換えと削除を閉じる | 1〜9 |
| J | **ヒープの目標は測ってから決める**: M3b-4.8 で「共有・GC 差」の中身と命令を型付きにした見込みを測る。届かないなら、`SceneLayer` の欄を減らす仕事を M3b-4.9〜4.11 に入れるか、目標を根拠つきで置き直す（どちらも本書を先に書き換える）。**M3b-4.8 で置き直した**: シーン以外の段だけで 14.02 / 5.28 MB あり（§4.1）、シーンを 0 にしても 14.0 / 5.5 MB に届かない。M3b の目標は型付きの命令にしたシーンの見込み（約 13 / 3.4 MB）を足した `≤ 28.0 / ≤ 9.0 MB`。元の値は DOM・箱の木を減らす M5 で見直す | 3・11 |
| K | **`fontsize` の 4 スレッド ≤ 5.0 ms は P2 の目標にする**。M3b のゲートは 1 スレッドの latency の上限（≤ 46.6 ms）で判定する（`≤ 5.0 ms` の値そのものは §1.6 決定 R で取り下げ、P2 のスパイクで置き直す） | 11 |
| L | **行数のゲートは役割の型で満たす**: 1 つの子しか継がない上位クラスで行数を合わせない（§5 ルール 5）。M5-3a の 2 つは M5-3b で委譲へ直す | 10 |
| Y | **描くフレームの費用は見える量と動いている量に比例させ、宣言された CSS と文書の大きさに比例させない**（2026-11-28 に追加）: カリングと当たり判定の絞り込みから外すのは、いま補間・アニメーションが動いている節を含むチャンクだけ（宣言だけの補間・静的な変形では外さない。動いている節から根までの層は 1 フレームに 1 度シーンの索引で引き、子から親へ伝える印は足さない）。保持層は走査器が層ごとに決めて O(1) で引き、候補は実際にスクロールするコンテナだけ。ゲートの文書は描画の費用を変える CSS（補間・切り抜き・影）を含む形を 1 つ持つ（`card-grid-3000`） | 13 |

### 1.5 Chrome ほかのエンジンを越える方針（2026-11-28）

旧経路の時点（2026-11-17。`docs/BENCHMARK.md`。両方 Arial）で、Chrome との 1 フレームの CPU 時間の比は hover `0.08x`・文字の変更 `0.16x`・スクロール `0.18x`・全面の font-size `0.21x`（既定のワーカー数）・showcase を開く `0.79x` で上回り、1 行の挿入は互角（`1.08x`）、幅変更（約 `1.3x`）・コールド起動（約 `1.8x`）・保持ヒープ（`1.55x` / `2.0x`）で負けていた。新経路は M3b-4.8〜4.30 まで出力を二重に持ち、Chrome とは測り直していない（ヒープは約 `2.6x` / `3.2x` の推定）。勝ち筋は、Chrome が汎用ブラウザとして払う費用（プロセス間通信・JS の同期レイアウト・互換の分岐）を構造の上で持たず、Chrome・Firefox の速さの仕組み（詰めた描画命令・property tree と合成スレッド・並列の再スタイル）を取り入れることにある。段の順序と比の目安は機能拡張の計画書 §1.3・§4。

| # | 決定 |
| :---: | :--- |
| M | **範囲**: 「軽さ」（1 フレームの CPU 時間・開く時間・コールド起動・プロセスのメモリ・フレームの安定）と「UI に要る仕様の範囲の正しさ」で上回る。JS・任意の Web サイトの互換・マルチプロセスとサンドボックス・quirks モード・Web 全体の WPT の合格数は目標にしない |
| N | **他エンジンとの比は記録だけ**: Chrome・Firefox・JavaFX・Compose ほかとの比は §4 に記録の行として載せ、合否には使わない（§5 ルール 6 の旧経路との比と同じ扱い）。保持ヒープに加えてプロセスのメモリ（RSS・`-XX:NativeMemoryTracking`）を測る。測り方と相手は機能拡張の P7a |
| O | **量の多い出力は詰めて持つ**: 1 件を 1 オブジェクトにせず、層・塊ごとの不変のプリミティブ配列（`int[]` と参照の表 `Object[]`、または `byte[]` と `VarHandle`）に詰め、使い回すカーソルで読む。層ごとの ByteBuffer は使わない（ラッパーが 1 つ約 48 B）。描画命令は M3b-4.10（§3.4）、DOM・断片・行は M5-4（§3.7） |
| P | **オフヒープは大きく寿命の長いものに限る**: direct ByteBuffer・FFM は書体（mmap）・画像・GPU へ写すデータだけに使う。シーン・DOM・断片はヒープに置く（詰め方が同じなら密度は同じで、解放の誤りは JVM ごと落ち、ヒープのゲートの数字だけが減る）。`sun.misc.Unsafe` は使わない |
| Q | **速さは表現と並列で得る**: この方針のためでも、§2.3 の表の外の記憶・新しい `Shortcut` は足さない。property tree（表現）は本流の M3d、論理と描画のスレッドの境界は M4、並列の再スタイルとレイアウト・合成スレッドでの実行は機能拡張の P2 で行う。property tree を足すときは先に §2.3 の表を書き換える |

### 1.6 計画書の設計判断の点検（2026-11-28）

本書と機能拡張の計画書の決定を、本書の内訳（§4.1）と実コードに照らして点検した。決定 A〜Q の向き（旧経路を物差しから外す・中間表現 3 段・`==` の 1 層の記憶・スクロール量を鍵に入れない・他エンジンの比は記録だけ・出力を詰める・シーンはヒープ）は保つ。直すのは次の 6 点（機能拡張の側の点検は同書 §1.4）。

| # | 見つけたこと | 根拠 |
| :---: | :--- | :--- |
| 1 | **`fontsize` の 4 スレッド ≤ 5.0 ms は内訳から導けない** | §4.1 の 1 スレッドは再スタイル 26.3 ms＋レイアウト 10.2 ms で、描画の前だけで 36.5 ms。4 スレッドが完全に効いても約 9.1 ms。要素あたりの再スタイルの費用を下げる段が無い |
| 2 | **ヒープの Chrome 比 `≤ 0.5x` / `0.9x`（M5-4 の後）に届く段が無い** | M5-4 で DOM・ビュー・箱・断片を半分（5.57 / 2.03 MB）にしても、共有の表 2.89 / 1.22 MB とシーンの見込み 13.1 / 3.4 MB を足して約 21.5 / 6.7 MB（Chrome の逆算値 約 26 / 5 MB の約 0.83x / 1.3x）。M5 の 12.0 / 4.5 MB も同じ |
| 3 | **M3b のヒープ 28.0 MB は余裕が約 1 MB で、見込みに未特定の分がある** | シーンの段 35.23 MB のうち §4.1 が挙げたクラスの合計は約 27.8 MB で、約 7.5 MB の中身を特定していない。届いても M0 前（35.96 MB）から 22% 減で、§1.1-1 が主因とした `LayoutBox` より DOM と文字の命令の数が効いている |
| 4 | **絶対の上限の latency が測定の揺れに負ける** | §4 の同じ表に `fontsize` 141.6 ms と 83.1 ms、`child` 21.99 ms と 19.7 ms が載る。セッションの差が上限 46.6 ms の幅より大きい |
| 5 | **§2.3 の表が実装と合っていない** | `SceneEmitter#buildBlock` の使い回しの条件は `(断片 ==, 最新の箱 ==)` のほかに 5 つ（legend か・文字の箱でない・根か・匿名の箱の照合・親の文脈〔`matchesParentContext`〕）。§1.4 の 9 に書いたが表は直しておらず、運用ルール 3 を本書が破っていた |
| 6 | **M3b-4.12〜4.29 で固める口を M3d・M3c がもう一度変える／行数のゲートが代理指標になっている** | M3d は `DynamicSceneState` を消して走査器・問い合わせ・`SceneDamage` を直す。multicol は 1 つの節が複数の層になり、1 節 1 層の `DisplayScene#byNodeId` が崩れる。行数は §1.4 の 10（行数を合わせる継承の鎖）が歪みの実例で、`InputController ≤ 500 行` は当たり判定・IME・編集・選択・ポップアップを収める想定だった |

**決定（2026-11-28。§0・§2.3・§3・§4・§5 と機能拡張の計画書に反映済み）**

| # | 決定 | 上の番号 |
| :---: | :--- | :---: |
| R | **目標は内訳から導ける値だけを掲げる**: `fontsize` の 4 スレッドの絶対値（≤ 5.0 ms）は取り下げ、P2 の最初の段（要素あたりの再スタイルの費用を測って構造で下げるスパイク）で根拠のある値に置き直す。それまでの判定は同じ実行の 1 スレッドとの比。ヒープの Chrome 比の目安は M5-4 の後 約 `0.85x` / `1.3x` にし、`≤ 0.5x` / `0.9x` と M5 の 12.0 / 4.5 MB は、シーンを約 4.5 / 1.3 MB にする段を決めてから掲げる | 1・2 |
| S | **M3b-4.10 の前にシーンの段の未特定の分を特定する**（`heapBreakdown -Pheap.detail=true`）。特定した中身で §4.1 の見込みを書き直し、28.0 / 9.0 MB に届かないと分かったら M3b-4.10・M3b-4.11 の範囲を先に広げる（目標を動かすのは最後）。**M3b-4.10 で特定した**: 未特定の分は命令ごとの描画 ID の文字列（9.8 万個）と語の文字列（`[B`＋`String` 9.34 MB）。M3b-4.10 の後の見込みは 28 / 9 MB にわずかに届かないので、M3b-4.11 に箱ごとのメタ・付帯情報と命令の語を足した（§4.1） | 3 |
| T | **latency の判定は同じ実行の基準の仕事との比で正規化する**: `memoryAndLatencyGate` の中で決まった基準の仕事を一緒に測り、上限は「基準との比」で持つ（絶対値は記録）。M3b-5 で入れ、期限付きで置き直した 2 行の戻しもこの形で判定する。旧経路・他エンジンとの比ではない（運用ルール 6 はそのまま） | 4 |
| U | **§2.3 の表に今の使い回しの条件を書き、M3b-4.11 で鍵どおりに戻す**: 親の文脈で決まる値（重なりの種類 `stackingKind`・legend の扱い）を層の値から外し、親が子を並べる側（`SceneChunk` の並べ方）に置く。条件はこれ以上増やさない。**M3b-4.11 の結果**: legend の扱いは親の値（`SceneChildren#legend`）にした。親の文脈（flex・grid の子か・浮動を止める親か）は親の `display` だけで決まり、子を引く表は親の `display` が前回と同じときだけ渡すので、鍵が当たった層の `stackingKind` は親の文脈と合う（層の値に残す。`SceneReuseKeyTest`。表を常に渡す変異で落ちる）。根は根の断片でしか当たらない。残る 2 つ（ブロックの文字の層は断片の座標に層の位置を含む・表の匿名の箱の ID は走査の順の番号）は M3b-5 | 5 |
| V | **M3b-4.12〜4.29 の口は M3d・M3c で変えずに済む形にする**: 描画器の入力を 1 つのフレームの値（シーン・動的な値・重ね描き・時刻）にまとめ、動的な値は「節の番号 → 変形・クリップ・効果・スクロール」の読み口で読む（M3d は中身を property tree に替えるだけ）。節 → 層の索引は 1 対多を返せる形にする（multicol・行に割れたインライン） | 6 |
| W | **行数のゲートは 1,000 行超 0 をハードに、600 行は新規・刷新だけにする**: M6 の「全クラス ≤ 600 行」は取り下げ、600 行超の既存のクラスは理由つきの一覧で持つ（増やさない）。L5 は行数の合計でなく、依存の向きと状態の置き場で判定する（行数は目安） | 6 |

### 1.7 計画の外にあった最適化の候補（2026-11-28）

他のエンジンと他の分野の技術から、本書と機能拡張の計画書のどの段にも無かった候補を集めて段へ振り分けた。**どれも未計測**で、効果の大きさは保証しない。採否は各段の最初のスパイクで、既存のゲート（`memoryAndLatencyGate`・`heapBreakdown`・`costGate`）の値で決める。本流の内部構造に関わるものを下に、機能・ホスト・物差しに関わるものを機能拡張の計画書 §1.5 に置く。

| # | 候補 | 現状（実コード） | 段 | 判定に使う値 |
| :---: | :--- | :--- | :---: | :--- |
| 1 | **整形の結果を断片に詰めて持ち、文字の命令を行単位にする**: レイアウトで整形した glyph の番号と送り幅を行ごとの `int[]` に詰めて断片が持ち、描画は文字列から整形し直さない。命令の数は語の数から行の数になる | `SceneRun` は `String text` を持つ。`varied-list-2000` の命令 97,879 のうち `TEXT` が 83,916（86%） | M5-4 ④（M3b-4.10 は `TEXT` の命令を、後で行単位の参照に替えられる形にしておく） | `heapBreakdown` のシーンと断片木の段・`costGate` の描画の行 |
| 2 | **折り返しを送り幅の累積和で解く**: 段落ごとに折り返せる位置と送り幅の累積和を詰めた配列で持ち、幅が変わったら二分探索で行を切り直す（測り直さない） | M2a から引き継いだ課題「幅の変更で全ての行を測り直す」（§3.1） | M5-4 ④（1 と同じ表現の上） | `showcase` の幅の変更・`ab-inc-vs-full` |
| 3 | **遮蔽の間引き**: 不透明な矩形を手前から集め、完全に隠れた層とチャンクを走査で飛ばす。GPU は不透明なものを手前から深度つきで描く形を、費用を測ってから決める | 遮蔽を扱うコードは無い（不透明の判定は当たり判定だけ） | M3d | モーダル・全面の背景のある実文書の 1 フレーム（描画まで） |
| 4 | **チャンクごとの GPU のバッファ**: `SceneChunk ==` を鍵に頂点のバッファを 1 回だけ作り、フレームは描画の呼び出しと property tree の値だけにする（§1.5 決定 P の「GPU へ写すデータ」） | 毎フレーム組み立てて送る | M3d（§2.3 の表に行を足した） | GL のスクロール・補間の 1 フレームと 1 フレームの確保 |
| 5 | **`TextShaper` の記憶を規則に入れる**: 整形・折り返し・区切りの記憶を `EngineContext` に閉じた 1 層の記憶にし、表に載せる | static の表 `SHARED_SEGMENTS`・`ThreadLocal` 3 つ（`SHAPE_L1`・`WRAP_L1`・`SEG_L1`）・2 世代の `ConcurrentHashMap`。運用ルール 4 と §2.3 の表の外にあり、どの段も扱っていなかった。**M5-5 で分かった**: この記憶は新経路から呼ばれない旧経路の残骸で、新経路の記憶は書体の送り位置・送り幅の表（static の照会用の鍵・`ThreadLocal` の表）だった | **M5-5（2026-11-29 完了）**: 旧 `TextShaper` を削除し、書体の記憶を §2.3 の L1 の形（`TextMemo`）に | `ThreadLocal`・static の表 `0`・`fontsize` と開く時間が上限内 |

**決定（2026-11-28）**

| # | 決定 |
| :---: | :--- |
| X | **候補は段に入れ、採否はスパイクで決める**: 上の 5 つと機能拡張の計画書 §1.5 の候補を、各段の内容に足した。記憶を足す候補（4・5 と、P2 段 0 の「一致した規則の組でスタイルを引く記憶」）は、運用ルール 3 に従って §2.3 の表に未実装の行として先に載せた（鍵は `==` だけ。スパイクで採らないと決めたら行を消す）。スパイクで効果が出ない候補は、段から消して ARCHIVE の付録 5.A に 1 行残す |

### 1.8 外からの評価を突き合わせた点検（2026-11-29）

M3b-4.24a の時点のコードと計画書を 2 つの独立した評価（Claude・Gemini）で読み、違う指摘を実コードで確かめた。`memoryAndLatencyGate` を 1 回走らせ、ヒープと増分の比が基準値と合うことも確かめた（`card-grid-3000:scroll` 109.9 ms・p99 146.3 ms）。土台（決定 A〜Y）の向きは保つ。直すのは段の順序と、どの段にも無かった仕事の置き場。

| # | 見つけたこと | 根拠 | 反映先 |
| :---: | :--- | :--- | :---: |
| 1 | **原因の分からない作り直しが、直す段の後に置いてある**: `transition` があるとスクロールのフレームのたびに箱の木を作り直す。4.27（4.25・4.26 の後）の「分かっている残り」に入っていた | §3.4 の 4.27 の ①（120 フレーム中 120 回。無いと 4〜5 回）。原因が入力の側なら、4.25・4.26 を直しても `card-grid-3000` は目標の桁に届かない | **4.25a**（新設。4.24b と並行でよい。**済**: 原因は 1 フレームの長さで、入力の側に直す入口は無かった。§3.4） |
| 2 | **利用者に最も見える遅さは `card-grid-3000`**: どのカードにも `transition` と `overflow: hidden` がある形は普通の UI で、今は 144Hz の 1 フレームの約 16 倍 | 上の実測。デモの `CatalogApp` は 4.24a の前で約 557〜795 ms | 4.25b・4.26（順序はそのまま。4.28・4.29 より先） |
| 3 | **公開文書の性能値が今の経路の値でない**: Chrome との比・開く時間・WPT `160/260`・ヒープの比は 2026-11-17 の旧経路（M2c で削除）の値。`DocConsistencyTest` は `core/README.md` と `BENCHMARK.md` の一致だけを見る | `README.md` 115〜129 行・`core/README.md` 14〜41 行・`docs/BENCHMARK.md`「`:core` の実フレーム計測（2026-11-17）」。新経路は Chrome と未計測（§4） | 決定 Z |
| 4 | **カスケードが文字列の経路のまま**: M1 で型付きにしたのは出力の `Style` だけで、解く途中は `StyleTable`（`Map<String, String>`）とショートハンドの展開を文字列で通る。`ThreadLocal<ShareCache>` も残る。直す段が無かった | `StyleResolver`（1,101 行）の 212・229〜365 行。`fontsize` の再スタイル 26.3 ms（§4.1） | 決定 AA（機能拡張の P2 段 0） |
| 5 | **ヒープの残りは文字の命令の数**: 列が消えた後のシーンの主因は語単位の `TEXT`（命令の 86%）。§1.7 の 1 は候補の 1 つの扱いだった | §4.1（97,879 のうち 83,916）。§1.6 の 2（シーンを約 4.5 / 1.3 MB にする段が無い） | M5-4（スパイクは ④ から） |
| 6 | **機能拡張の範囲が本流の残りに対して広い**: 純 Java の書体・窓 4 系統・Metal・Three.js 水準の 3D は、それぞれが別のエンジン 1 つ分の仕事 | 機能拡張の計画書 §2。本流は M3b の残り 8 段の後に M3c・M3d・M4・M5・M6 | 同書 §1.6（P3a・P3d〜P3h・P6 を凍結） |

**決定（2026-11-29。§0・§3.4・§3.7 と機能拡張の計画書に反映済み）**

| # | 決定 | 上の番号 |
| :---: | :--- | :---: |
| Z | **公開する性能値は今の経路で測った値だけにする**: 測り直すまで、公開文書の旧経路の値には「2026-11-17 の旧経路の値。今の経路では未計測」と注記する（前提なし。`DocConsistencyTest` が読む行の形を保つ）。4.24b の後に機能拡張の P7a で測り直し、M3b-5 の完了のときに公開文書を今の値へそろえる | 3 |
| AA | **再スタイルは並列と記憶の前に、文字列の経路をやめる**: 宣言を解析のときに型付きの値にし、カスケードが `Map<String, String>` を通らない形を、機能拡張の P2 段 0 の最初に測る。記憶の候補（§2.3 の表の L2 の行）は、その後に残った費用で採否を決める。置き換えたら同じ段で文字列の経路を消す（運用ルール 7） | 4 |

### 1.9 設計点検と方針の議論（2026-11-29）

M3b-4.27a の時点のコードと両計画書を点検し、方針を議論した。**土台は変えない**: 不変の 3 段の中間表現・2 段の可変チャンクの構造共有・1/64 px の格子・親相対の `DisplayScene`・外から見た正しさで判定すること（決定 A〜AA）は保ち、別のアーキテクチャへは移らない。**優先順位**は ① M3b の完了（4.27b〜4.30・M3b-5 で `DisplayItem` と GPU↔CPU の往復を消す）→ ② 公開文書の旧経路の値への注記（決定 Z）と機能拡張の P7a〜P7c → ③ M4 の完了（§0）。機能拡張の P3a・P3d〜P3h の凍結は保ち、P6 は範囲を絞って解く条件を改めた（同書 §1.7）。

| # | 見つけたこと | 決定 | 反映先 |
| :---: | :--- | :--- | :---: |
| 1 | **4.27 の残り（影のラスタ）を CPU の保持層で解くと、L4b が状態の多い形に戻る**: `card-grid-3000:scroll` の残りは見えるカードの影のラスタ。CPU の描画器は単独では層を保持しない（4.26 の計測） | **AB** CPU の描画器（`SoftwareRenderBackend`）は参照レンダラ・ヘッドレス・軽い画面に使うものと割り切り、スクロールの保持層を足さない。足すとしても値等価の鍵だけで決まる純粋な記憶（角丸・ぼかし半径・広がりで決まる 9-slice の影のマスク。§2.3 の候補の行）の採否をスパイクで見るだけ。3,000 枚の 144Hz は GPU（GL・Vulkan）で示す | §3.4・§2.3 |
| 2 | **`AtomTable` は解放の無い追記だけの辞書**: プロセス共有（`AtomTable.shared()`）で上限は約 419 万。連番の id・class を付け続ける長く動くアプリは、いつか `ExhaustedException` になる | **AC** 振る対象を「標準のタグ・属性名と、読み込まれている `StyleSheet` のセレクタに現れる id・class」に絞る案を候補にする（照合に要らない名前は atom にしない）。後から足したシートの名前・`querySelector` だけが使う名前の扱いと、ビューごとに解放できる表との費用をスパイクで比べて決める | §3.7（M5-6） |
| 3 | **`appendChild(DocumentFragment)` が子ごとに台帳へ積む**: `TreeOps#insertBefore` は断片の子を 1 つずつ挿入し、子ごとに台帳の記録・`MutationRecord`・挿入位置の線形探索を作る。大量の挿入の定石で台帳の上限 4,096 をあふれ、全体の作り直しへ退く | **AD** 断片の子をまとめて挿入し、親への `CHILDREN`・`STYLE` を 1 組に、`MutationRecord` を 1 つ（仕様どおり）にする候補を入れる | §3.7（M5-7） |
| 4 | **M5-4 の 4 つは費用と効果が揃っていない**: ④（整形の結果を断片に詰める・文字の命令を行単位に）が最大で、③（節の欄の配列を正本に）は公開の `api/dom` の保守の費用が大きい。`BoxTreeCompiler#chunkIntact` は子の数に比例するが 8,000 子で 0.23 ms | **AE** スパイクは ④ から（§1.8 の 5 のまま）。③は ④ の結果と `api/dom` の保守の費用を見て、見送りも含めて決める。`chunkIntact` は十分速いので手を入れない | §3.7（M5-4）・§4.1 |
| 5 | **カスケードの文字列の経路が機能拡張の P2 段 0 にあり、P2 の前提（M3d・M4）の後まで待つ形に見える**: M1 の残り（`StyleTable` の `Map<String, String>` と文字列のショートハンドの展開）で、`fontsize` の主因。`StyleResolver`（1,101 行）は M5 の 1,000 行超 0 の対象でもある | **AF** 決定 AA の仕事を本流の独立した小さな段 M5-8（M3b の後。`fontsize` の上限に要るなら M3b-5 の前）にし、P2 を待たない。P2 段 0 は残った費用で記憶とコンパイルの採否だけを決める | §3.7（M5-8）・機能拡張 §3.1 |
| 6 | **`static volatile`（40）を減らす段が M6 の「0」しかない**: ホストの状態を `EngineView` に集める M4 が、置き場を決める時期 | **AG** M4 で `static volatile`・`Atomic`・プロセス共有の表（`AtomTable` ほか）を一覧にし、ビューに閉じる・不変にする・理由つきでプロセス共有に残すに振り分け、今の分類表（`StaticStateRatchetTest`。型で安全な欄は数えるだけ）を広げて残りの数を上限で固定する | §3.6・§4 |
| 7 | **§0・§4 と §3.4 の一部のセルが作業ログになった**（運用ルール 8 の 500 字を大きく超えた） | 決定なし（ルール 8 を当てる）: §0・§4 と §3.4 の 4.24a〜4.26 を状態だけに書き直した。途中経過はコミットの本文、削る前の全文は `2534aeb4` の本書（ARCHIVE 付録 5.A に 1 行） | §0・§3.4・§4 |

---

## 2. 新アーキテクチャ原則（Engine v3: 単純さ・値分離・単方向データフロー）

### 2.1 5 つの絶対原則

1. **入力と出力の完全分離（不変の `LayoutFragment`）**
   - レイアウトは `(BoxNode, Style, ConstraintSpace) → 不変の LayoutFragment` という純粋な変換関数にする。一時状態（`overrideWidth`・`floatSpace` 等）は引数と局所変数にだけ置く。
   - 出力が不変なので「入力が同じなら前回の断片を返す」だけで全段の整合が保たれる。可変 `LayoutBox`・`MeasureMemo`・`PlacementMemo`・`PaintStamps`・`resetPlacements` は存在理由ごと消す。

2. **群で共有する型付き不変スタイル（脱 `CssValue[207]`）**〔M1 で達成〕
   - CSS プロパティを継承性と利用箇所に応じた不変の群（`InheritedStyle`・`InheritedPaintStyle`・`BoxGeomStyle`・`VisualStyle`・`FlexGridStyle`・`TableStyle`・`RareStyle`）に分ける。「レイアウトに効く群」と「描画だけの群」を分けてあるので、描画だけの変化はレイアウトの入力の参照を変えない。
   - 初期値の群は静的シングルトンを共有し、継承群が変わらなければ子は親と同じ参照を持つ。長さは 64-bit の `CssLength`、色・キーワードは `int` ARGB・`enum`・bitfield で持つ。

3. **階層的・数値 ID の `DisplayScene`（フラット `DisplayItem` の完全廃止）**〔2026-11-26 改訂〕
   - **入力**: `SceneEmitter` は `(LayoutFragment, 最新の BoxNode)` から不変の木 `DisplayScene` を直接作る。描画用の別の木は作らない。
   - **座標は親相対**: `SceneLayer` は親相対の座標を持つ。前の兄弟が伸びて動いただけの部分木は、同じ参照のまま使い回せる。
   - **記憶は 1 層だけ**: `SceneLayer` は `(断片 ==, 最新の箱 ==)` で、`SceneChunk` は `FlowChunk ==` で使い回す。描く文脈（絶対位置・クリップ・親の ID）を鍵に入れない。
   - **描画は DOM を読まない**: 描画に要る値（属性・入力の値・画像・状態）は `BoxNode` に取り込む（決定 F）。
   - **動的な値は外に置く**: スクロール量・アニメーションの補間値・`position: sticky` のずれは scene に入れない。走査のときに外の状態（`DynamicSceneState`）から足す。
   - **ID と索引**: 子の列は 32 子単位の不変チャンク（`SceneChildren`/`SceneChunk`）で、包含矩形による可視範囲のカリングを持つ。ノードの参照は `int nodeId` にし、文字列 ID・`Map<String, String> events`・`AbsoluteItems` の再変換・`PaintSceneDriver` による階層の復元をなくす。
   - **単方向**: L4a（`SceneEmitter`）→ L4b（`GpuRenderBackend` / `SoftwareRenderBackend`）は一方向に流す。GPU が対応しない要素は L4a の側でテクスチャにしてから流す。

4. **単一のメモ化言語・プロセスグローバル状態ゼロ**
   - `Shortcut`（新規追加を禁止し、旧経路と一緒に `0` まで削除する）・プロセス共有のエポック・`ThreadLocal` の隠れた状態・7 系統のキャッシュを全廃する。
   - 入力側の変更検知の入口は **`ChangeLedger`（1 ビューに閉じた追記専用の台帳）1 本だけ**にし、DOM の節に `DIRTY_*` の欄を足さない。
   - 状態と記憶は全て 1 ビュー（`EngineView`）に閉じる。記憶は §2.3 の表の鍵だけを使う。構造の入力（`BoxNode`/`BoxChunk`・`Style`・`LayoutFragment`）は参照同一性（`==`）、`ConstraintSpace`/`MinMaxContext` は `==` の高速路つきの値等価で照合する（M2a で確定）。`MinMaxSizes` の記憶と、2 パス測定のための固定少数スロット（4）は正規の要素とする。

5. **単一レンダラ・ホスト層の純化**
   - サンプル MOD の旧レンダラ（`client/renderer` 9,711 行）を M3a で撤去し、`:core` の RHI バックエンド（`MinecraftHostSurface`）に一本化する。
   - M4 で `UiView` から Minecraft 固有の同期の残骸を剥がし、純 Java の薄い `EngineView`（≤ 400 行）にする。入力・フォーカス・テキスト編集・選択・`<select>` のポップアップは共通の `InputController` に統合する。

### 2.2 5 層の単方向アーキテクチャ（Engine v3）

```text
┌────────────────────────────────────────────────────────────────────────────┐
│ L5: Host & View (`common/EngineView`, `InputController`, `api/*`,          │
│     MOD `SessionContext` / `MinecraftHostSurface`)                         │
│     所有物: DOM の 1 インスタンス・ScrollState・AnimatorState・入力状態     │
├────────────────────────────────────────────────────────────────────────────┤
│ L4: Scene & Raster (`core/paint/*`)                                        │
│     L4a `SceneEmitter`: (LayoutFragment, 最新の BoxNode) -> DisplayScene   │
│         親相対座標・int nodeId・SceneChildren チャンクカリング              │
│         記憶は (断片 ==, 最新の箱 ==) の 1 層。DOM を読まない              │
│     L4b `GpuRenderBackend` (RHI) / `SoftwareRenderBackend`                 │
│         render(DisplayScene, DynamicSceneState) を直接受ける               │
├────────────────────────────────────────────────────────────────────────────┤
│ L3: Pure Layout (`core/layout/fragment/*`)                                 │
│     (BoxNode / BoxChunk, ConstraintSpace) -> LayoutFragment / ChunkedFlow  │
│     1 層 `LayoutCache`（前回の断片木・FlowChunk.slots・MinMaxSizes）       │
├────────────────────────────────────────────────────────────────────────────┤
│ L2: DOM, ChangeLedger, Style & BoxTreeCompiler (`core/dom`, `core/css`,    │
│     `core/box`)                                                            │
│     (DOM, 凍結した ChangeLedger, 前回の木) -> BoxNode                      │
│     （レイアウトの入力の木と最新の木。節を共有。描画に要る DOM の値も持つ） │
├────────────────────────────────────────────────────────────────────────────┤
│ L1: Text, Media, 2D/3D Primitives & RHI (`core/text`, `core/raster`,       │
│     `core/scene3d`, `core/kernel/gpu/rhi`, `core/kernel/memory`)           │
└────────────────────────────────────────────────────────────────────────────┘
```

### 2.3 中間表現と記憶の予算（2026-11-26 新設）

DOM の後、バックエンドの前に置く中間表現は次の 3 段だけとする。段を足すとき、または表の外の鍵で記憶するときは、先に本表を書き換える（運用ルール 3）。

| 層 | 中間表現 | 記憶の鍵（これ以外の照合を足さない） | 状態 |
| :--- | :--- | :--- | :--- |
| L2 | `BoxNode`（レイアウトの入力の木と最新の木。節を共有する） | 凍結した `ChangeLedger` の `touches` と、親の継承群の `==` | 実装済み |
| L3 | `LayoutFragment` / `ChunkedFlow` | `(BoxNode ==, ConstraintSpace の値等価)`・`FlowChunk.slots`（4）・`MinMaxSizes`（弱参照の表） | 実装済み |
| L4a | `DisplayScene`（`SceneLayer` / `SceneChunk`。層は自分の描画の中身〔行の断片と描画命令〕を詰めた列 `DrawOps` を持つ。M3b-4.10） | `(LayoutFragment ==, 最新の BoxNode ==)`・`FlowChunk ==`（描画命令は層の値の一部で、層を作るときだけ作る。別の鍵を持たない）。**今の実装はこれに 2 つ多い**（M3b-4.11 で 5 つから減らした: legend は親の値 `SceneChildren#legend` に、親の文脈は子を引く表を親の `display` が同じときだけ渡す形に、根は根の断片でしか当たらない。残りは、ブロックの文字の層〔断片の座標が層の位置を含む〕と表の匿名の箱の通し番号。M3b-5 で層・箱の値にする。§1.6 決定 U。これ以上増やさない） | **実装済み（M3b-2。描画命令は M3b-4.1）** |
| L4c（M3b-4.15。M3b-4.24b で中身を替えた） | ホストが描く中身（描画器の準備が集める。`HostContentCollector`。ホストが聞く描画器だけが 1 つ持つ。M3b-4.24b までは表示項目の列 `FrameComposer`。列は消え、走査器は描くたびにシーンをたどる） | `(シーンの根 ==, キーフレーム ==, 装置の画素比・ビューポートの値)` と、中身を 1 つの節にまとめていないコンテナのスクロール量が集めたときのまま（以前の列と同じ鍵）。**M3b-4.16 で変えた**: 見える範囲で間引くので、カリングするフレームはまとめたコンテナのスクロールでも組み直す（スクロールの条件を全てのコンテナのスクロール量にし、鍵にカリングの有無〔利用者の平行移動が無いか〕を足した。見える範囲の外の余白で使い回す条件は足していない）。**M3b-4.18**: 列の階層（`FrameStructure`）は列と同じ値の一部だった（M3b-4.24b で列とともに削除） | 実装済み |
| L4a（M3d で追加） | property tree（transform・clip・effect・scroll。`DisplayScene` と並ぶ値で、段は増やさない） | 記憶を持たない（毎フレームの不変の値。変わらない節は `==` で共有する） | **未実装**（M3d。足すときに本行を確定する） |
| L4b（M3d の候補） | GPU の頂点のバッファ（チャンクごと。GPU へ写した値で、中間表現の段は増やさない） | `SceneChunk ==`（チャンクが参照されなくなったら解放する） | **未実装**（§1.7 の 4。スパイクで採否を決める） |
| L4b（CPU の描画器。4.27b の後の候補） | —（外側の影のマスク。9-slice の角と辺の画素。段は増やさない） | `(角丸の半径・ぼかし半径・広がりの値等価)` → マスク（層・節・シーンの同一性を鍵に含めない。大きさに上限） | **未実装**（§1.9 決定 AB。スパイクで採否を決め、採らないなら行を消す） |
| L2（P2 段 0 の候補） | —（`Style` を使い回すだけ。段は増やさない） | `(一致した宣言の組 ==, 親の継承群 ==)` → `Style`。群は値で同一化して `==` を当てる | **未実装**（機能拡張の計画書 §1.5 の 1。スパイクで採否を決める） |
| L1（M5-5） | —（文字の測定の結果: アウトライン書体の字ごとの送り位置・ビットマップ書体の素の送り幅） | `(書体 ==, 文字列の値等価, 整形の指定の値等価)`。置き場は鍵の `書体 ==` そのもの（書体の実例が 1 つ持つ `TextMemo`。2 列の組の直接配置の表で、上限は欄の数〔アウトライン 4,096・ビットマップ 8,192〕。欄は不変の値だけを指し、static・`ThreadLocal` を持たない。2026-11-29 に置き場を `EngineContext` から改めた: 鍵が書体の同一性を含むので書体の実例が持てば同じ鍵になり、測るたびに文脈を引く手間〔`EngineContext.current()` の `ThreadLocal`〕を熱い経路に足さずに済む。書体は不変で、ビューをまたいで共有してよい） | **実装済み（M5-5）**。整形・折り返し・区切りの結果は覚えない（行は `InlineFlow` が組み、断片木の記憶〔L3〕が持つ） |

**期限付きの例外**（この表の外にあるもの。消す段を決めてある）: `PaintNode`/`PaintView`/`TreePainter` の記憶と `Fragment`/`FragSeq` は **M3b-2 で削除済み**。問い合わせの口だった `SceneBox`/`PaintBox` は **M3b-3 で削除済み**（当たり判定・CSSOM は `SceneHitTest`/`SceneQuery` が scene を直接たどる。記憶は持たず、1 回の問い合わせの作業用の値 `HitScratch` をビューの文脈が使い回すだけ）。一時アダプタ（`SceneDisplayListAdapter`・`SceneAdapterSupport`・`SceneAdapterBox`・`OpComposer`）と描画器の準備が組む表示項目の列（`FrameComposer`）は **M3b-4.24b で削除済み**（走査器がシーンを描く順にたどり、層の命令をその場で項目にする。記憶は持たない）。描画器の準備が持つのはホストの描く中身だけ（`HostContentCollector`。使い回しの鍵は上の表の L4c）、走査器（M3b-4.6 から全バックエンドの描画の経路）はフレームをまたいで姿勢・索引を持たない。描画命令は層の位置・祖先のクリップ・親の錨・祖先の文字色のアニメーションを持たず、それらは組み立てが毎フレーム足す（命令の座標は層自身か原点の節からの float）。
**記憶ではない引き継ぎ**: 全体の作り直しの要求（`RELAYOUT`）は前回の木と記憶を捨てるが、作り直す前の要素の算出スタイルだけを、そのフレームのトランジションの始まりの入力として `StyleSource.history` に渡す（照合の鍵ではなく、フレームの後で捨てる）。アンカーの**覚えたスクロール量**（G8。§3.2）もビューの履歴で、アンカーの再計算点でだけ書き換え、台帳の `ANCHOR` で `BoxNode` へ入る（鍵は `BoxNode ==` のまま。`RELAYOUT` をまたいで渡し、文書の入れ替えで捨てる）。描き直す範囲を求める `SceneDamage`（M3b-4.5）が覚える前のフレームのシーンとスクロール量も比べる相手で、使い回す出力は無い（記憶の鍵ではない）。描く前の準備（`RenderBackend#prepare`。M3b-4.12）で求めた範囲も、準備した値 `PreparedFrame` で同じフレームの描画へ渡して捨てる。走査器が前の走査で描いた、補間・外の事情で変わりうる項目の範囲と補間の状態（`OutsideSceneRecord`。M3b-4.24a）も、前のフレームの重ね描きの範囲と同じ比べる相手で、描くのを省く出力ではない（次のフレームの描き直す範囲と描く前の判定にだけ使い、走査のたびに書き直す）。

### 2.4 今の実装の形（2026-11-30）

コードを触る前に読む、今の経路・型・番人の要点。段の状態は §0・§3、記憶の鍵は §2.3。形が変わった段は、その段のうちにここを書き直す（消えた型・口を残さない）。

- **新経路の形**: 凍結した台帳 → `BoxNode`（入力の木と最新の木）→ `LayoutFragment` → `DisplayScene`（`SceneEmitter`。親相対・`int nodeId`・記憶は `(断片 ==, 最新の箱 ==)` と `FlowChunk ==` だけ。層は自分の描画の中身〔行の断片と描画命令〕を詰めた列 `DrawOps` を持ち、命令は層を作るときだけ `LayerOps` が作る〔M3b-4.1・M3b-4.10〕）→ 走査器 `SceneWalker`（全バックエンドの描画の経路。M3b-4.6。M3b-4.24b からシーンを描く順に直接たどり〔`SceneTraversal`。1 回の走査の間だけの層の文脈は `WalkBox`・節の錨は `WalkAnchor`・錨ごとの姿勢は `WalkPoses`〕、層の命令に位置・クリップ・親の錨・祖先の文字色を足して描く項目にする〔`ItemComposer`。M3b-4.29 から命令の語を読む使い回しの読み口 `OpItem` で、描画側は `PaintItem` で読む〕。列は持たない。記憶なしの一時アダプタ `SceneDisplayListAdapter`・`OpComposer` と描画器の準備の列 `FrameComposer` は削除。再登場は `ArchitectureHealthTest#legacySceneAdapterTypesStayGone`）。旧 `PaintTreeBuilder`/`PaintNode`/`PaintView`/`TreePainter` の再登場は `ArchitectureHealthTest#legacyPaintTreeTypesStayGone` が落とす。1 回だけのフレームは `FrameRender`、テストで箱を引くのは `TestBoxes`。
- **描画は DOM を読まない（M3b-1・M3b-2）**: 描画が読む DOM の値（属性・textarea の中身・状態の規則が掛かるか）は `BoxTreeCompiler` が `BoxNode.values`（`DomValues`）に写し、描画（`core.paint`）は `SceneLayer.values()` だけを読む（`ArchitectureHealthTest#paintDoesNotReadDomValues`）。スクロール・sticky・アンカー追従は `DynamicSceneState` / `SceneAnchorFollow` が担い、凍結例外は全て削除済み。
- **新経路の穴（M2c-3 の移植で見えた。計画書 §3.2 の G1〜G9）**: G1（インラインの中のブロック）・G2（subgrid）・G4〜G9 は直した（G8 のスクロールは計画書 §3.2「G8 の後半の設計」: スクロール量は鍵に入れず描画の平行移動、アンカーの覚えたスクロール量だけをビューの履歴として台帳の `ANCHOR` で入れる）。残りは multicol（G3。M3c）。見つけたテストは `@Disabled("G<n> …")` で残してあり、直したら外す。ヒープと latency 2 行の上限は M3b まで新経路の実測（計画書 §0）。
- **MOD の描画（M3a）**: 面は `MinecraftHostSurface`（共有コンテキストの `LwjglGlRenderBackend`）だけが描く。旧レンダラ（`DisplayItemDrawer` ほか）・`useCoreBackend`/`useSdfShader`・フォールバックは削除した（再登場は `ArchitectureHealthTest#legacyModRendererStaysGone` が落とす）。Minecraft だけが描ける中身（アイテム・エンティティ・プレイヤーの頭・`<mc-scene>`・ビットマップ書体）は `MinecraftHostTextures` が先にテクスチャへ描き、コアの `HostTextures` で項目の中身として重なりの順どおりに貼る。キャレットは `TextFieldOverlay`（スタンドアロンと共有）。実機の確かめ方は計画書 §3.3。
- **DOM の木の形は子の並びだけ（M5-1）**: 番号の空間 `NodeIds` は番号と世代だけを持つ（旧 `DocumentArena` の木の形・タグ・Bloom の写しは削除。再登場は `ArchitectureHealthTest#domArenaCopyStaysGone` が落とす）。前後の兄弟は子の並びが保つ位置（`indexInParent()`。O(1)）、セレクタの足切り（class の atom・Bloom）は `SelectorIndex` が節の欄で保ち、番号の有無に依らない。子の並びを直接触る経路（パーサ・バインディング）は `parent` を先に結ぶ。`HtmlNode` は API の入口で、中身は `NodeNumbering`・`TreeOps`・`NodeAttributes`・`NodeText`・`NodeEvents`。M5-2 でパーサを `TreeBuilder`・`ActiveFormatting`・`TableModes` ほか、`Bindings` から `ReactiveDomBinder`・`TemplateDeps`、`HtmlElement` から `HtmlDOMTokenList`・`HtmlCSSStyleDeclaration`・`TopLayerOps`、`InteractionState` から `StateFlags`・`StyleInvalidation` を出した（`core.dom` に 1,000 行超は無い）。M5-3a で分けたクラスを各 500 行以下にした（節の欄と手入れは上位の `NodeState`、CSSOM View は上位の `ElementCssomView`、節の鎖と Top Layer は `InteractionChains`、宣言的バインディングの走査は `DeclarativeBindings`、in body は `BodyMode`）。子の並びは、既に別の親へ結ばれた子を外すときは抜くだけにする。
- **問い合わせ（M3b-3）**: 当たり判定は `SceneHitTest`（手前から奥へ scene をたどり、チャンクの包含矩形で `O(log(N/32))` に絞る。外に出た sticky は `stickyDescendants` から拾う。結果は `SceneHit`）、位置・寸法・索引は `SceneQuery`（結果は値の `SceneLocation`）。ビューの側の文脈（変形の上書き・`inert`・α 判定・いま補間が動いている節。M3b-4.26 から補間の宣言・静的な変形ではチャンクを外さず、動いている節から根までだけを外す）は `UiHitSupport`。走査が 1 回の間だけ作る層の文脈 `WalkBox`（M3b-4.24b で一時アダプタの親つきの箱 `SceneAdapterBox` を置き換えた）を読むのはたどりの部品（`SceneTraversal`・`WalkSupport`・`ItemComposer`）だけで、項目の生成器は `SceneLayer` と置き場所 `PaintBounds#place`、`LayerOps` は位置 0 の層、`SceneDamage` は `PlacedLayer` を読む（M3b-4.9。`ArchitectureHealthTest#legacySceneAdapterTypesStayGone`）。節から層を引く問いは 1 対多で答える（`DisplayScene#layersByNodeId`・`nodeLayers`。最初の層は `layerByNodeId`。M3b-4.24b。決定 V）。シーンは索引を持たず、問いは根から、部分木の節の番号の範囲（チャンクが包含矩形と同じく子から作る値として持ち、層は子のチャンクと自分の番号から求める。`SceneChunk#nodeLo`・`SceneLayer#nodeLo()`）が番号を含む部分木だけへ下りる（`SceneNodeSearch`。M3b-4.27b。以前はシーンの実体ごとに文書全体をなめて節 → 層の表と道の表 `ScenePaths` を作った。再登場は `ArchitectureHealthTest#sceneHoldsNoPerSceneNodeIndexes`）。旧型の再登場は `ArchitectureHealthTest#legacyQueryTypesStayGone` が落とす。
- **描画命令（M3b-4.1・M3b-4.10）**: 層の描画の中身は詰めた不変の列 `DrawOps`（`core.paint.scene`。先に行に置かれた断片を 1 つ 7 語、続けて命令を頭 2 語・座標 4 語・既定値でない欄だけの語で `int[]` に、文字・属性の表・メタ・アニメーションなどの参照は層ごとの参照の表 `Object[]` に。同じ参照・同じ値の文字列は 1 欄を共有）。項目の生成器（`BoxItemPainter` ほか）は `OpList`（中身は `DrawOpsBuilder`）へ `PaintSupport#addElement`・`addLineElement` で書き、読む側（`ItemComposer`・`SceneDamage`・`SceneMedia`・`SceneAnimations`）は使い回す `DrawOps.Cursor` で読む。命令は描画 ID の綴りを持たず、同一性は鍵だけ（M3b-4.30e）: 文書の中の節の部品は `節の番号 << 16 | 部品の番号` で、ID は読む側（組み立てが組んでいる箱）が渡す持ち主の節の鍵と部品の番号の綴りから組む（`PaintParts`。部品の番号は綴りの族ごとの領域に分け、番号から綴りが 1 つに決まる。領域を超える通し番号は折り返す）。文書の外の木の節（`paintHandle` 0。疑似要素・縦書きの包み箱の仮想の節）と重ね描きは ID を綴った文字列の鍵で、ID は鍵の原子の名前（読む側は原子を足さない）。キャンバスの背景は背景を譲った節の番号と自分の部品（ID は `bg_root`）。生成器は ID の文字列を作らず鍵だけを渡す（`PaintSupport#partKey`。節ごとの部品の ID の記憶 `partKey` は DOM から消した。再登場は `ArchitectureHealthTest#drawIdSpellingWordsStayGone`）。文字の命令は箱で 1 つのメタを共有して行の値（ベースライン・行の高さ）を語に持ち、断片と同じ文字の命令は断片の番号だけを持つ。メタと付帯情報はオブジェクトで持たず、列の末尾の表に層の中で語の違うものを 1 つずつ語で持つ（`MetaWords`。印の語・固定の 6 語・有る欄だけの語。M3b-4.29）。生成器はメタを生成器の入力 `RenderMeta`（付帯情報を持たない）で、付帯情報（親の錨の ID と鍵・`title`・影・グラデーション・遷移・せん断・書体）を部品の `ItemProps` から組み立て器の使い回す欄 `DrawOpsBuilder.Hints` へ写して渡し、組み立て器が命令を足すときに語へ直接書いて、語の等しいメタを 1 つの欄にまとめる（錨の層の指定は `DrawOpsBuilder#setLayer` が後から足す。付帯情報のオブジェクト `RenderHints` は M3b-4.30d で消した。再登場は `ArchitectureHealthTest#renderHintsStaysGone`）。カーソルはメタを値に戻さず語の位置だけを持ち（組み立て中の列も同じ語）、描く項目へは `Cursor#load` で語から写す。語からメタを値に戻す口は無い（M3b-4.30d。描く項目も持たない〔M3b-4.30c〕）。鍵が層の持ち主の節の番号から組める命令は部品の番号の 1 語だけを持つ（M3b-4.11）。文字列の鍵（`PaintKeys.keyOf(String)`）はプロセス共有の `AtomTable` に文字列を足すので、詰める・戻す側で呼ばない（呼ぶと以後の番号がずれ、項目の鍵が変わる）。座標は層自身（`DrawOps.BASE_ORIGIN_PARENT` なら文字・インラインの断片の基準の原点の節）からの float で、層の位置・祖先のクリップ（生成器には null を渡す）・親の錨・祖先の文字色のアニメーションを持たない。祖先を読む箱（背景をキャンバスに譲った html/body・縦書きの包み箱）・マスク・`::backdrop`・スクロールバーは毎フレーム作る。行の断片は `SceneLayer.ops()` の `runCount()`・`runX(i)` ほかで読み、値の `SceneRun` は問い合わせの結果とテスト（`TestBoxes#runs`）のときだけ作る。**描く項目は語から読む（M3b-4.29）**: 描画側（走査器・補間の状態・描き直す範囲・CPU と GPU の描画器・ホストの中身・MOD）は描く項目を `PaintItem`（`core.paint.model`）で読み、シーンの項目は組み立てが 1 つを使い回す `OpItem`（`core.paint.scene`。命令の欄とメタの語を写し、丸めた矩形・祖先のクリップ・命令が自分で狭めたクリップ〔積み直さない〕・命令の基準の位置と項目の整数の原点〔`opBaseX`・`opOriginX`。影の形とグラデーションのずれ `shapeShiftX` は描画側が読むときに足す〕・錨の親の ID・祖先の文字色のアニメーション・錨の層の指定を足す）。呼び出しの間だけ有効で、持ち続ける走査器（部品が 1 つのグループで待たせる項目）は自分の置き場 1 つへ写す（`OpItem#copyFrom`。写しのオブジェクトを作る口 `stable()` は M3b-4.30f で消した）。命令が自分で狭めたクリップは CPU と GPU が共有するクリップの組み立て `ItemClips` が連鎖の 1 つずつを `(矩形 + 基準) − 原点` に直して祖先の連鎖の後ろに積み（分け合いの鍵は自分のクリップの同一実体と祖先のクリップ・基準・原点）、影の穴の形とグラデーションの位置は `ItemRaster`・`GpuAttempt`・`RectStream`・`ShaderGradientEmulator` がずれを足して読む（`ShaderGradient#shiftedA`。M3b-4.30f。テストの値 `TestItem` は以前と同じく積み直した値を持つ）。字の色の表（被覆率 → 色）は文字の描画器の置き場から引き、溜めた画素命令が参照する間は書き換えない（`TextRaster#lutFor`）。番人 `ArchitectureHealthTest#walkMakesNoPerItemCopiesOrShiftedValues`。ID は作らずに比べる（`idIs`・`isPart`。組み立てるのは補間の状態を作るときなど）。**節の錨は描く命令ではない（M3b-4.30a）**: 箱の錨・文字の影の層の錨・スクロールの中身とつまみの節は、層の命令の列の中に描く順のまま置く錨の記録で、`DrawOps#count` に数えず、描く命令を読む `Cursor#next` は飛ばす（`SceneDamage`・`SceneMedia`・保持層の向き不向きは錨を見ない）。錨も読むのは組み立て（`ItemComposer`）・塗る範囲（`inkInto`）・補間の長さ（`ownMotionMs`）だけで `Cursor#nextEntry` を使う。走査は錨の記録を使い回す錨 `WalkAnchor`（自分の読み口を持つ）へ直接写し、走査の中では錨ごとに別の実体、次の走査は同じ実体を使う（512 個まで持つ）。錨は走査器が走査の後に待たせた項目を描き終えるまで親として読まれるので、参照は次の走査の始まりで放す（`ItemComposer#beginWalk`）。テストは道具の値 `TestItem`（`TestItems` が走査の読み口から写す。`PaintItem` を実装し、手で組んで描画器へ渡せる）で読む（M3b-4.30c。値の項目 `DisplayItem` は消し、鍵と部品の番号は `PaintKeys` へ移した。再登場は `ArchitectureHealthTest#valueItemsStayGone`）。重ね描きは 4.30b から詰めた命令（`OverlayOps`）で、組み立てが同じ読み口で項目にする（`ItemComposer#composeOverlay`）。項目の実体で引く覚えは持たない（使い回す読み口は実体で引けない）。番人 `ArchitectureHealthTest#paintersReadItemsFromWordsNotMetaObjects`。
- **走査器と補間の状態（M3b-4.3・M3b-4.6）**: 補間の状態は `AnimationStates`（節の番号 → 部品の ID ごと。部品の鍵は一意でないので鍵で引かない。補間が始まった節の印の表を持ち、`liveNodes` が時刻で終わった節を外して答える。M3b-4.26）。後片付けはシーンが別の実体になったフレームで走査がたどった節の印（`retainNodes`。M3b-4.24b。以前は入力の列の印）で、実時間を見ない。走査器 `SceneWalker` が CPU・GPU・Vulkan・MOD の面の唯一の描画の経路（旧 `PaintSceneDriver`・`RetainRanges`・`RangeBounds`・`DamagePlanner`・`ReplayKeys`・GPU の項目の再生は削除。再登場は `ArchitectureHealthTest#legacyPaintDriverTypesStayGone`）。入力は 1 つのフレームの値 `RenderFrame`（`SceneSource`〔`UiView#paintSource`。シーン・動的な値・キーフレーム・画素比〕・重ね描き・利用者の平行移動・除く節・時刻。重ね描きは詰めた命令の列 `OverlayOps` で別に渡し、シーンの後ろに親もクリップの積み直しも無く描く〔M3b-4.30b。列だけのフレーム〔`RenderFrame#items`・`ListFrames`・走査器の `run(列)`〕は削除。`ArchitectureHealthTest#framesHoldOnlySceneAndPackedOverlays`〕。シーンのフレームも準備 `PreparedFrame` も列を持たない。M3b-4.24b）で、`RenderBackend#prepare` が描き直す範囲を求めた `PreparedFrame` を `render` へ渡す（M3b-4.12。`render` の重ね定義・`PaintFrame`・`SceneSource#baseSizeIn`・`FrameDamage` の plan → take は削除）。ホストはビューの列を読まず `UiView#renderFrame(重ね描き, 除く節, 時刻)` を渡し、一部を省くときは列を絞らず除く節 `ExcludedNodes`（属性名の値。シーンの層の `DomValues` で決め、項目の持ち主の節の番号で引く）で省く。空かの判定は `UiView#hasFrame`、要素の位置は `UiView#locate`（列から ID を引く口と入力の値の列への書き戻しは削除。M3b-4.13。本体で列を読む所は `ArchitectureHealthTest#hostsDrawTheViewFrameNotTheViewList` が数える）。列の外の読み手（テスト・ベンチ）の入口はテストの道具 `TestItems`（`core/src/testFixtures`。`of(UiView)`・`of(FrameRender.Frame)`・`displayList(html…)`・`offsets(UiView)`。本体は列を組む口〔`relativeElements`・`FrameRender.Frame#items`・`SoftwareRendering.displayList`・`renderDocument`〕を持たない。M3b-4.22。IME の位置は重ね描き、MOD の面のキャレット・ツールチップは `UiView#locate` と層の描画命令から引く。M3b-4.20。MOD は列を読まない。Minecraft が描く中身は、描画器の準備が描くフレームと同じ見えるチャンクをたどってホストに聞いて `HostContent` で集め〔`HostContentCollector`。M3b-4.24b。`HostContent.Filter#wants`。`HostTextures` が実装〕、`PreparedFrame#hostContents` から用意し、描くときは鍵と `HostContent#matches` で引く。文字の中身は書体の高さとベースラインを欄で持つ（M3b-4.30c。以前はメタのオブジェクトを値に戻して持たせた）。M3b-4.21）（`renderCache()`・`StandaloneView#items()` は削除。M3b-4.14）。MOD のメディアはシーンの命令から読む（`UiView#videos`）。スタンドアロンが補間を描き続ける時刻もシーンの命令から読む（`SceneAnimations`。M3b-4.24b。長さは層を作るときに補間を宣言した層の命令から求めて子から親へ集めた値 `SceneLayer#motionMs` で、根から読む。M3b-4.27b）。`memoryAndLatencyGate` の latency と交互 A/B は CPU の描画器で描くところまでを測る（M3b-4.14 から）。走査器はフレームをまたいで姿勢・索引を持たず、毎フレーム作る。**描く順に 1 回だけたどる**（M3b-4.24a で列を前から 1 回だけ読む形にし、4.24b でシーンのたどりに替えた）: グループを層にするか（部品が 2 つ以上か）は、部品が 1 つのうちは項目を 1 つだけ待たせて次の項目で決め（グループの部品は描画順で続く。待たせた項目は保持層の範囲の前後と走査の終わりで描く）、補間・外の事情で変わる項目の描き直す範囲と描く前の判定（`changesOutsideScene`）は前の走査で描いた項目の記録 `OutsideSceneRecord` から求め、保持層は範囲の始まりで 1 度だけ問い、平行移動は節の姿勢を作るときに引く（描く前に先にたどる処理の再登場は `ArchitectureHealthTest#walkerReadsTheListOnceForward` が落とす。列を読むのはシーンの無いフレームの 1 か所だけ）。描画器（`Painter`）は項目・保持層の中身を層の文脈 `LayerContext`（項目: 姿勢・補間値・祖先の箱の姿勢をクリップの持ち主の ID で引く。中身: 中身の節とコンテナの ID・印・姿勢・コンテナの切り取りを持つクリップ・層に向くか）で受け取り、列の位置で走査器に問わない（走査器の `items()`・`ancestorById`・`parentIndex`・公開の `resolveAt` は削除。M3b-4.23。`ArchitectureHealthTest#paintersReadTheLayerContextNotListPositions`）。描画器のクリップは同じフレームの中で同じクリップの元の項目どうしで分け合い、持ち主は ID と姿勢の同一性で確かめる（項目ごとの覚えは M3b-4.29 で削除）。走査は描くフレームではビューポートにかかるチャンクだけをたどり（M3b-4.16。層の包含矩形は塗る範囲〔命令の余白は `DrawOps#inkPad`。描き直す範囲と同じ規則。静的な変形は変形の前と後の範囲の和。M3b-4.26〕、変形・補間・フィルター・sticky・アンカー追従の層の下と利用者の平行移動があるフレームはカリングせず、正しさはカリングしないたどりで描いた画素との一致〔`FrameCullingTest`・`MotionCullingTest`〕）、**補間の宣言だけではチャンクを外さない**（M3b-4.26。決定 Y: 外すのは、いま動いている節から根までの層とチャンク〔`MovingLayers`。`AnimationStates#liveNodes` の節から根から番号の範囲で下りて引く〔`DisplayScene#forEachToRoot`。M3b-4.27b〕〕と、シーンが前に描いたシーンから変わったフレームで、前のシーンの同じ位置のチャンクと違う〔`!=`〕チャンクのうち補間を宣言した印 `SceneLayer#declaresMotion` を持つもの〔補間は描くときに目標の変化で始まるので、見えない節も目標を受け取る。`WalkMotion`。走査器の外のたどりは宣言のあるチャンクを全部組む〕。範囲の外の変わったチャンクの中で組むのは補間が始まりうる層〔宣言があり前と違う実体。`WalkMotion#starts`。1 つの塊の流れを分けたチャンクは組み直すたびに新しい実体なので。M3b-4.27a〕だけで、描き直す範囲が空のフレームでもシーンが変われば描かずに組む〔`SceneWalker#walkMotionOnly`。M3b-4.27a〕。後片付けは、たどらなかった節でも補間を宣言しシーンにある節の状態を残す〔`retainNodes` の `present`。印の無い宣言のある節を昇順にまとめて 1 度問う `DisplayScene#markPresent`。M3b-4.27b〕。1 つの塊で並ぶ流れ〔flex・grid・表。レイアウトは 1 つの `FlowChunk`〕は、シーンが 32 個ずつのチャンクに分けて包含矩形を持つ〔`SceneEmitter`〕）、中身を 1 つの節にまとめるスクロールコンテナはスクロール 0 で組み、今のスクロール量は走査が中身の節・つまみ・中の sticky の錨の移動として渡す（M3b-4.24b。以前は `ScrollTranslation` の平行移動の表。列から画面の位置を読むテストの道具は `TestItems#offsets`）。ビューは描く絵の版 `UiView#paintVersion` で描くかを知らせる。テストの列の項目から画面の位置を読むときは平行移動も足す（`TestItems#absolute(…, PaintOffsets)`）。錨を出さない箱（匿名・大きさ 0）は、子の親の錨と座標の原点で素通しにする（`ZeroSizeAncestorTest`）。項目の親（変形・不透明度・グループを引き継ぐ錨 `WalkAnchor`）は走査が層の入れ子で渡し、走査器は項目の鍵・ID・文字列の鍵（`PaintKeys.keyOf`）から親を引き直さない。クリップの持ち主は描く項目から親の錨をたどる（M3b-4.18・4.24b。`ArchitectureHealthTest#walkerReadsTheTraversalNotKeyIndexes`）。`::backdrop` は箱の錨を先に組んでその下に描く（描く位置では同じ錨を渡す）。効果の層（フィルター・マスク・混合・`clip-path`）の中身は錨の子孫で、マスクの画像を描く項目は走査が渡す印（`LayerSpec` は列の範囲を持たない。M3b-4.19・4.24b）。手で組む絵を描くテストはシーンのフレーム（`TestItems#sceneFrame`）か重ね描きを描く。
- **描き直す範囲と保持層（M3b-4.5）**: 描き直す範囲は `SceneDamage` が前後のシーンを使い回しの同一性で対にした違いとスクロール量から求め（作り直した層は写し方が同じなら描画命令だけを比べて子へ下りる。スクロールしたコンテナは枠ごとで、コンテナから根までの層は根から番号の範囲で下りて引く。M3b-4.26・4.27b。以前はスクロールのたびに前後のシーンを全部たどった）、補間・外の事情で変わる項目とシーンの外の重ね描きの前後は走査器が足す（補間・外の事情の分は前の走査の記録 `OutsideSceneRecord` から。M3b-4.24a）。描かない錨の命令は範囲に足さない。スクロールできる範囲の変化はスクロールバーの溝の帯だけを足し（`WalkSupport#verticalTrack`。項目は範囲を持たない）、両方向を切るコンテナの窓（パディングの箱）を子孫へ渡して、前後とも包含矩形が窓の外のチャンクは対にしない（`LayerFrames`。変形・効果・補間・sticky・追従の下は窓を外す。M3b-4.29）。描画器はそれを 64×64 タイルに広げて消し、塗りを外接矩形に収める。正しさは `SceneDamageTest`（前後の全面描画の画素の違いが範囲に入る）と `PartialRepaintRealDocumentsTest`（実文書の全フレームで、差分で描いた画素が新しい描画器の全面と一致）。中身を 1 つの節にまとめる（スクロール 0 で組み、今のスクロール量を中身の節の移動で渡す）のは実際にスクロールするコンテナだけ（どちらかの軸に範囲があり、その軸が `scroll`・`auto` か今その軸にスクロールしている。切り抜くだけの `overflow: hidden`・範囲の無いコンテナは今のスクロール量で組む。`WalkSupport#scrollsNow`。M3b-4.25b）。保持層の候補は、そのうち中身が描画順で続くもの（子の並びが祖先の段へ伝える印で決める。`WalkSupport#paintsContentTogether`）で、走査が中身の始まりと終わりを走査器へ渡し、走査器がそれを `Painter#planRetained` へ渡す（印はコンテナの層の子の並び。層に向くかは中身の見える層の命令から。M3b-4.24b）。
- **描かないフレームの判定（M3b-4.7）**: 前の画素を持ち続ける描画先（MOD の面・GPU）は、描く前に `RenderBackend#prepare(フレーム)` の `PreparedFrame#needsRepaint` を見て、false なら描かない。答えは描き直す範囲が空か（シーンの違い・塗りの色・利用者の平行移動は `FrameDamage`、補間・外の事情〔画像・動画・キャンバス・3D〕・重ね描き・補間を宣言した層を持つシーンの作り直し〔範囲が空でも走査して補間を始める。M3b-4.29〕は `SceneWalker#changesOutsideScene`）。true なら準備した値を `render` へ渡す（求めた範囲を描画がそのまま使う。最後に準備した値でない値・2 度目の描画は全面）。シーンの外で絵が変わる事情（書体の登録）はホストが `invalidate`。部品の値は DOM の写しでシーンに入るので、毎フレーム描き直す種類ではない。項目の同一性で静止を見る型（旧 `StaticFrameGate`・`ItemDiff`）と、列全体を絶対座標へ直す本番の型（旧 `AbsoluteItems`・`UiView#elements()`）の再登場は `ArchitectureHealthTest#legacyStaticFrameTypesStayGone` が落とす。要素の位置は `UiView#locate`、平坦な列が要るテストの道具は `TestItems#absolute`（テストの補助。M3b-4.30c で `TestFlatItems` から移した）。正しさは `RepaintSkipTest`・`GpuRepaintSkipTest`（描かないフレームも含めた画素 = 新しい描画器の全面）。
- **描画器の向き（M3b-4.28）**: 走査器を回して項目を図形にし、図形を描くのは `SceneRasterizer`（`core.paint.software`。クリップは `ItemClips`、スクロールの保持層の問い合わせは `ScrollRetain`、種類ごとの塗りは `ItemRaster`・`TextRaster`、画素は `CpuRaster`）。CPU の描画器 `SoftwareRenderBackend` はこれを持つだけの薄い窓口（`paint`）。GPU の描画器 `GpuRenderBackend` も自分のものを持って回し（`paintOver`）、図形はまず画布 `GpuCanvas`（`GpuSink` の実装。字形のアトラス・画像のテクスチャ・3D）へ、断られた図形だけを CPU の画素へ描かせ、その範囲を読んで重ねる。描画器・GL と Vulkan の窓口は `GpuSink` を実装しない。向きは software → gpu 禁止・gpu が読むのは `SceneRasterizer` だけ（`PaintPipelineDirectionRatchetTest`）。`CpuFallback`・`GpuReplaySink`・`renderOnto` の再登場は `ArchitectureHealthTest#gpuAndCpuBackendsDoNotCallEachOther` が落とす。切り分けの切り替え（`SOFT_CULL_OFFSCREEN`・`CLIP_SHARE`・`SOFT_FAST_SOLID`）は描画器を作るときに読んで部品へ渡す（`SceneRasterizer.Switches`）。
- **点検の直し（M3b-4.8）**: 差分描画・スクロール層の保持の切り替えは描画器ごとの設定（`SoftwareRenderBackend#partialRepaint`・`GpuRenderBackend#retainScrollLayers`。`Shortcut.SOFT_DAMAGE`・`RETAIN_SCROLL_LAYERS` は削除）。全面で描く比較の基準は `partialRepaint(false)` の描画器で作る。`NEW_PATH_SOURCES` に M3b-3〜4.7・M5 で足したクラスを入れた。M3b のヒープの目標は測り直して `≤ 28.0 / 9.0 MB` に置き直した（シーン以外の段だけで 14.02 / 5.28 MB。計画書 §1.4 決定 J・§4.1）。`:core:heapBreakdown` はビュー・窓が出力を持つ欄を名前で外すので、シーン・列・箱を持つ欄を足したら `V3HeapBreakdownMain#releaseStages` にも足す（足し忘れると段が 0 になり全部が「測りきれない差」へ落ちる。`-Pheap.detail=true` で段ごとのクラスと命令の調べ）。
- **層の使い回し（M3b-4.11）**: `SceneEmitter#buildBlock` は前回の層を鍵 `(断片 ==, 最新の箱 ==)` で使い回す。親の文脈（flex・grid の子か・浮動を止める親か）は親の `display` だけで決まり、子を引く表は親の `display` が前回と同じときだけ渡す（`SceneReuseKeyTest`）。描画される `<legend>` は親の値 `SceneChildren#legend`（子の層の印にしない）。`ops` は final で、命令は断片だけの層から作って `SceneLayer#withOps` で載せる。鍵のほかに残る条件は 2 つ（ブロックの文字の層・表の匿名の箱の通し番号。M3b-5 で層・箱の値にする）。前回の子を引く表は作り直すチャンクの子だけで作り（使い回すチャンクの無い流れ〔1 つの塊の flex・grid・表〕は前回の同じ位置の子から引き、外れたときだけ表を作る。`PrevLayers`。M3b-4.27b）、流れの到達範囲はチャンクの値 `SceneChunk#overflow`（`ScrollableOverflow#chunk`）を使い回したチャンクから読む。`backdrop-filter` の有無は層の印 `SceneLayer#backdropBelow`（M3b-4.17。8,000 子の流れでもカリングの外を子の数に比例してたどらない）。
- **文字の測定と記憶（M5-5）**: 行は `InlineFlow`（折り返しの機会は `LineBreaker`、`white-space` の空白の処理は文字の節の中身を作るときの `WhiteSpaceProcessing`、half-leading は `InlineFlow#leadingAbove`）が組み、送り幅は書体（`FontFace#advance`）が答える。記憶は書体の実例が持つ `TextMemo`（§2.3 の L1。アウトライン書体の送り位置・ビットマップ書体の素の送り幅）だけで、`core.text` に static の記憶・`ThreadLocal` は無い（`core/text/model` と `OutlineFontFace` ほかは `NEW_PATH_SOURCES`）。旧 `TextShaper`・`ParagraphSegments`・`TextStyle` の再登場は `ArchitectureHealthTest#legacyTextShaperMemoStaysGone` が落とす。`ShapedLine` は一時アダプタ `SceneAdapterBox` の読まれない口だけが参照し、M3b-4.24b でアダプタと一緒に消す。

---

## 3. 破壊的再設計ロードマップ（唯一の優先順位表）

### 3.0a 本流ロードマップ（Phase M0〜M6）

| 順位 | Phase | タイトル | 主な破壊・新設の対象 | 完了の定量的な条件 | 状態 |
| :---: | :--- | :--- | :--- | :--- | :--- |
| 1 | **M0** | 新ゲートの先行設置とロックイン解除 | `MemoryAndLatencyGate`・`ArchitectureHealthTest` を先に置き、旧ラチェット 8 本・`*Verifier` 3 種・`memo*` 判定・`shortcutMatrix` を削除 | 保護の空白ゼロでゲートを置き換え・`Shortcut` 新規 0 | **完了** |
| 2 | **M1** | `ComputedStyle` の刷新 | 型付きの群の不変構造体 `Style`・`CssLength`、`CssValue[207]` ほかスタイル系の記憶を全廃 | `ComputedStyle` 2,095 → 398 行・文字列の読み口 0 | **完了** |
| 3 | **M2a** | 入力側の増分と縦割りスパイクの関門 | `core/box`（`BoxTreeCompiler`）・`core/layout/fragment`（`LayoutFragment`・`LayoutCache`） | 5 基準に合格（ただしレイアウトだけで判定。§1.3-2） | **完了・Go** |
| 4 | **M2b** | 全エンジンのレイアウトを新経路へ移植 | Block・Inline・float・位置指定・Flex・Grid・Table・縦書き・双方向・`anchor()`・コンテナクエリ | 新経路の WPT 170/260（旧経路だけ合格 0） | **完了**（multicol は M3c） |
| 5 | **M2c（改訂）** | **新経路への一本化と旧経路の削除**（旧 M2b-6 を吸収） | 既定を新経路へ切り替え、`LayoutBox` ほか旧レイアウト経路・`EnginePath`・旧経路を相手にする物差しを削除 | §3.2 の完了ゲート | **完了**（2026-11-26。移植で見えた新経路の穴 G1〜G9 は §3.2） |
| 6 | **M3a** | `CoreGpuSurface` の品質検証と MOD の旧レンダラの撤去 | MOD `client/renderer` を撤去して `DisplayItem` の消費者を減らす（M2c と並行してよい。M3b の前提） | MOD の描画 ≤ 1,500 行・フォールバック 0 | **完了**（2026-11-26。§3.3） |
| 7 | **M3b（改訂）** | **`DisplayScene` と描画の作り直し** | 平坦な `DisplayItem`・旧描画の層・描画用の木・`TreePainter` の記憶・`PaintSceneDriver`・`HitTestIndex`・`Shortcut` を全廃。描画命令を層ごとに詰める（M3b-4.10。§1.5 決定 O） | §3.4 の完了ゲート（中間表現 3 段・ヒープ ≤ 28.0 / 9.0 MB〔M3b-4.8 で置き直した。§1.4 決定 J〕・`Shortcut` 0） | **進行中**（M3b-1〜M3b-3・M3b-4.1〜4.30e 完了。次は 4.30f → 4.31 → M3b-5a → M3b-5b。§3.4） |
| 8 | **M3c** | multicol（ブロックの断片化） | `LayoutFragment` の断片化と、列ごとの断片の scene | WPT の css-multicol を足し、新経路のラチェットで固定 | 未着手 |
| 9 | **M3d** | property tree と合成の口 | 変形・クリップ・効果・スクロールを `SceneLayer` の値から独立した property tree にし、`DynamicSceneState` を吸収する。描画器の入力を `DisplayScene` と property tree の 2 つにし、スクロールと transform・opacity の変化は木の値だけを替える（§1.5 決定 Q） | §3.5a の完了ゲート（§2.3 の表を書き換える・スクロールとアニメーションの 1 フレームの latency の上限・WPT と 3 者画素一致を保つ） | 未着手（前提: M3b 完了） |
| 10 | **M4** | L5 ホスト層の純化と MOD の循環の解消 | `UiView`/`StandaloneView` → `EngineView` + `InputController` + `StandaloneHost`。論理スレッドと描画スレッドの境界を `EngineView` の口にする（機能拡張の P2・P6 の前提）。可変の static の棚卸し（§1.9 決定 AG） | L5 の依存が一方向（行数 ≤ 1,200 は目安。§1.6 決定 W）・MOD の循環 0・描画の側が論理の側の可変の状態を読まない・可変の static の振り分けが済む | 未着手 |
| 11 | **M5** | DOM の整理と 1,000 行超のクラス 0 | `DocumentArena` の二重同期の解消・`HtmlNode` の分割・`SelectorIndex` の独立・DOM・断片・行の詰めた表現（M5-4。§1.5 決定 O）・文字の測定の記憶を §2.3 の L1 の形に（M5-5。§1.7）・DOM の上限（`AtomTable`・`DocumentFragment` の台帳。M5-6・M5-7）・カスケードの脱文字列化（M5-8。§1.9 決定 AF）・割り当ての無い 1,000 行超のクラスの分割（M5-9） | 1,000 行超 0・ヒープ ≤ 12.0 / 4.5 MB（M5-4 の実測で置き直す） | **進行中**（M5-1・M5-2・M5-3a・M5-5 完了。DOM の側は M3b と並行。§3.7） |
| 12 | **M6** | 品質ゲートの最終固定と配布（v2.0.0 GA） | 行数のゲートの固定（1,000 行超 0・600 行超は理由つきの一覧。§1.6 決定 W）・Linux CI・API 署名の確定・Maven Central | 1,000 行超 0・600 行超の一覧が増えない・グローバルな可変の static 0 | 未着手 |

### 3.0b 独立トラック（Track P）→ 機能拡張プランへ分離（2026-11-28）

本書（本流 M0〜M6）はエンジン内部のデータ構造の刷新（リファクタリング）だけを扱う。新しい機能・ホスト・配布の課題（Track P1〜P6。位置づけ〔JavaFX と並ぶ汎用 UI 基盤〕・純 Java の定義と Java の版の線引き・優先順位表・詳細・KPI）は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) に分けた。Track P の段の前提になる本流の段（M3b・M4・M6）は本書の §3.0a で管理する。

---

### 3.1 完了したフェーズ（M0・M1・M2a・M2b）の要約

詳細な設計・段の記録・計測は `archive/07`（ARCHIVE の索引から辿る）にある。コードの注釈にある「計画書 §3.3 C」「§3.4.1」「§3.4.2-N」は、`archive/07` の同じ番号の節を指す。

- **M0〔完了 2026-11-24〕**: 新ゲート（`MemoryAndLatencyGate`・`ArchitectureHealthTest`）を先に緑にしてから、旧ラチェット 8 本・`*Verifier` 3 種・`VERIFY_MEMO`/`VERIFY_BOX_MEMO`・`shortcutMatrix`・`costGate` の `memo*` 判定を削除した。`Shortcut` の新規追加を禁止した。
- **M1〔完了 2026-11-25〕**: `Style`（型付きの群の不変構造体）・`CssLength`・`CssExprs`・`CustomProperties`・`StyleFacts` を導入し、`CssValue`・`PackedLengths`・`TypedValueCache`・`StateStyleMemo`・`StyleSlice`/`DIFF_MEMO`/`StyleMap`/`SHARED`・スタイル系の `Shortcut`/`EngineFlags` を削除した。群のクラスは `scripts/GenStyleGroups.java` の生成物なので手で直さない（`PropertyRegistry` を変えたら再実行。`StyleGroupCoverageTest` が足し忘れを検出する）。
- **M2a〔完了・Go 2026-11-25〕**: 実装で確定した設計（M2b 以降もこのまま使う）:
  - `BoxNode` は `nodeId` でなく DOM の節の参照を持つ。`DocumentArena` の番号は削除で再利用されるため。
  - 照合の表（`IdentityHashMap<HtmlNode, …>`）を持たず、前回の木と DOM を並走させて照合する。
  - 子の列は可変長のチャンク（1〜64。64 を超えたら 32 ずつに割る）。
  - レイアウトのキャッシュは前回の断片木そのもの。2 パスのスロットは親の出力（`FlowChunk.slots`）に持ち、`MinMaxSizes` は `BoxNode` を弱参照の鍵にした表に持つ。
  - `ConstraintSpace` は `==` の高速路つきの値等価で照合し、子の制約に使わない欄は載せない。
  - 非局所依存（兄弟セレクタ・カウンタ・引用符・コンテナクエリ）は `BoxTreeCompiler` に閉じる。
  - 引き継いだ課題（幅の変更で全ての行を測り直す・DOM の `ChildList.indexOf` の O(n)・`StyleSource` のルートの基準）は M2c-1 の内訳と M3b で再評価する。
- **M2b〔完了 2026-11-26〕**: 旧エンジンは「アルゴリズムは移植し、つなぎ目は差し替える」方針で移植した。M2b-0 一時アダプタ（65/260）→ M2b-1 Block・インライン・float・位置指定・置換要素・疑似要素 → M2b-2 Flex（150）→ M2b-3 Grid（152）→ M2b-4 Table（162）→ M2b-5 縦書き・`match-parent`・コンテナクエリの 2 段・`anchor()`（170。旧経路だけ合格 0）。M2c ①〜④-3 前半（描画だけの群の分割・描画用の木・`TreePainter`・問い合わせ・`EnginePath`・新経路の振る舞いの穴埋め）も済んでいる。以降はこの成果の上で §3.2 を行う。

---

### 3.2 Phase M2c（改訂）: 新経路への一本化と旧経路の削除〔完了〕

**目的**: 経路を 1 本にし、旧レイアウト経路を消す。旧 M2b-6 をここへ吸収した。削除の前に、新経路の速さを旧経路の水準まで上げる仕事はしない（決定 A）。

| 段 | 内容 | 完了条件 | 状態 |
| :--- | :--- | :--- | :--- |
| **M2c-1** | **保持ヒープの内訳**: 新経路の `varied-list-2000` / `large-list-2000` の保持ヒープを段ごとに測る。段は DOM・`Style`・2 つの箱の木・断片木・描画用の木・`TreePainter` の記憶・表示リスト・新経路でも作っている旧経路の残骸。**判定規則**: 上限を超える分（53 − 46.7 MB）がレイアウト・箱の木・旧経路の残骸にあれば、切り替えの前に構造で直す。M3b で消える描画の中間（`Fragment`・`DisplayItem`・`TreePainter` の記憶・描画用の木）にあれば、上限を新経路の実測値に期限付きで置き直し（M3b の完了ゲートで 14.0 / 5.5 MB へ戻す）、M2c-2 へ進む | 内訳の表を §4 に記録し、判定を本表に書く | **完了**（2026-11-26。内訳は §4.1）。**判定**: `varied-list-2000` 52.6 MB の 74% は M3b で消える描画の中間（`TreePainter` の記憶 27.7・描画用の木 11.6）で、レイアウトと箱の木は計 5.2、旧経路の残骸は 0。よって上限を新経路の実測へ期限付きで置き直した（M3b で 14.0 / 5.5 MB へ戻す） |
| **M2c-2** | **既定の切り替え**: `UiView`・`StandaloneView` の既定を `V3` にする。MOD のクライアントが読む `layoutRoot()`（ルートの `:test` 3 件）を `boxRoot()` と断片木の問い合わせに移す。ゴールデン（`GoldenFrameTest`・`RealDocumentFramesTest`・`GpuBaselineTest`・`VkBaselineTest`）は新経路の出力から取り直す。取り直す前に、④-3 前半で分けた違いの 3 種（文字の項目の粒度・記録済みの旧経路の逸脱・新経路の欠陥）を人が確かめる。`costGate` の基準も新経路で取り直す | `memoryAndLatencyGate` の `latency:*`・`ab-inc-vs-full:*` を新経路で満たす（上限は現行の値。決定 B）・ヒープは M2c-1 の判定どおり・`:core:test`・ルートの `:test`・`ci-linux.ps1 -Full` が緑 | **完了**（2026-11-26。数値は §4）。既定を `V3` にした。新経路は `RELAYOUT` を読まず全再計算が増分を測っていたのを直し、本当の全再計算と比べて見つかった欠陥 3 件を直した（回帰カタログ M2c の 4 行）。ゴールデンは旧経路との違いが既知の 3 種だけと画像で確かめて Windows・Linux を取り直した。latency の 2 行は上限を超え、描画の中間（M3b で消える）と、旧経路も 1 スレッド・毎回違う値なら同じ 26 ms の再スタイルが原因なので、期限付きで置き直した（§4.1） |
| **M2c-3** | **旧経路の削除**: 下の「削除対象」を消す。新経路が使っている旧エンジンの静的なアルゴリズムと `LayoutBox.Display` は `core/layout/fragment`（または `core/box`）へ移す。`PaintBox` は `PaintView` だけが実装する型になるので `core.paint` へ移す。multicol は旧経路と一緒に一時的に失う（同梱の文書・WPT での使用は 0。M3c で戻す） | 下の「完了ゲート」 | **完了**（2026-11-26）。削除対象を全て消し、`:core` 本体を 130,142 → 108,115 行（−22,027 行・633 → 569 ファイル）にした。`LayoutBox.Display` は `core.box.Display`、`PaintBox`/`PaintRun` は実装と同じ `core.paint.tree`（`core.paint` へ置くと循環になる）、旧 `PaintOrder` の算出スタイルだけの値は `PaintFacts` へ移した。旧経路の 1 回だけの入口（`layoutDocument` など）は `FrameRender` に置き換えた。旧経路を相手にするテストは消し、仕様を確かめるテストは新経路へ移した（移植で見えた穴は下の表）。`ContextFlags`・`ChangeReads`・`Kernel` の計器も消えた |

**削除対象（M2c-3）**
- 型と経路: `EnginePath`・`LayoutBox`・`MeasureMemo`・`PlacementMemo`・`PlacementDeps`・`LayoutReads`・`MeasureReads`・`ReadKind`・`PaintStamps`・`PartialBuild`・`ChildWindow`・`ChangeReads`・`ReusableTable`・一時アダプタ `FragmentProjection`。
- 旧エンジン: `BlockLayoutEngine`・`FlexLayoutEngine`・`GridLayoutEngine`・`TableLayoutEngine`・`VerticalWritingEngine`・`LayoutEngine` ほか。
- 旧描画の駆動: `RenderPipeline`/`RenderTreeBuilder` の旧多段の分かれ道（`relayoutRootOnly`・`relayoutInPlace`・`repositionLayout`・`LocalPatches`・`InPlaceRelayout`）と `DisplayListBuilder`（`BoxItemPainter`/`TextRunPainter` は M3b まで残す）。
- 状態: レイアウト系の `Shortcut`/`EngineFlags` と、グローバルなエポック（`SHAPE_EPOCH`・`STRUCT_EPOCH`・`CONTAINER_EPOCH`・`PAINT_EPOCH`・`renderBoundary`・`MEASUREMENT_EPOCH`）。
- テスト: 旧経路を相手にする物差し（`LegacyParityTest`・`ProjectionPixelParityTest`・`PaintTreeParityTest` の旧描画との比較・`GeometrySweepTest`・`GeometryDeviationsTest` と `geometry-sweep-deviations.txt`・`WptReftestRatchetTest` の旧経路側。WPT は `WptV3BaselineTest` に一本化する）と、旧経路の仕組みだけを確かめるテスト。回帰カタログの該当行は、新経路で同じ種類の不具合を守るテストへ付け替える。

**凍結した例外（M3b-2 で全廃済み。新たな例外は置かない）**

| 例外 | 場所 | 規範との衝突 | 消す段 |
| :--- | :--- | :--- | :--- |
| 描く文脈の多欄照合（絶対位置・クリップ・`parentId`・キャンバスの役・ビューポート） | `TreePainter.Context` | 多欄の後追い照合（`PaintStamps` 型） | **削除済み（M3b-2）** |
| 子から親へ伝える使い回しの可否 | `TreePainter.build` の `reusable` | 純粋性の述語（`F_*` 型） | **削除済み（M3b-2）** |
| 台帳の祖先の照合 | `TreePainter.scrolled` | 文脈の絶対位置が祖先で変わらないまま中身の位置が変わる | **削除済み（M3b-2）** |
| 使い回さない部品の列挙（表・フォームの部品・svg・動画・スクロールに依る部分木） | `TreePainter`・`TreeStacking` | 例外の列挙が増えていく形 | **削除済み（M3b-2）** |

正しさの不具合は、使い回しをやめて作り直す側で直す。照合の欄や例外の種類は増やさない。

**完了ゲート（運用ルール 7 の 3 点）**
- 旧経路の型の参照 0（`ArchitectureHealthTest` に `LayoutBox`・`MeasureMemo`・`EnginePath` 等の型名の禁止を足す）。
- 削除 `≥ 10,000 行`（`:core` 本体 `≤ 120,000 行`）・レイアウト系 `Shortcut` 0・グローバルなエポック 0・一時アダプタ 0。
- 正しさ: 新経路の WPT `≥ 170/260`・`FrameOracle`・`IncrementalOracleTest`・3 者画素一致・`RealDocumentFramesTest` が緑。
- 性能: M2c-2 の条件を保ち、§4 を更新する。

**完了ゲートの結果（M2c-3）**: `memoryAndLatencyGate` OK・`costGate` OK（基準を取り直した）。 旧経路の型の参照 0（`ArchitectureHealthTest#legacyLayoutPathTypesStayGone` を足した）・削除 22,027 行（本体 108,115 行）・レイアウト系 `Shortcut` 0（33 → 16）・`EngineFlags` 43 → 24・グローバルなエポック 0・一時アダプタ 0。WPT は `WptV3BaselineTest` 1 本に一本化して 170/260（旧経路の一覧 `reftest-passing.txt` は削除）。`:core:test`・ルートの `:test` 緑。性能は §4。

**新経路の穴（M2c-3 の移植で見えた）**: 旧経路だけを相手にしていた仕様のテストを新経路へ移したら、M2c-2 の既定の切り替えから既定の経路にある穴が見えた（WPT・ゴールデンの範囲の外）。テストは `@Disabled` に G 番号を書いて残し、直したら外す。

| # | 穴 | 見つけたテスト | 状態 |
| :---: | :--- | :--- | :--- |
| G1 | インラインの中のブロック（CSS 2.1 §9.2.1.1）: 中のブロックが行の中の箱になり、その中身が描かれない（既定でインラインのカスタム要素がブロックを包む `<template component>` などで起きる） | `ComponentSlotTest#componentLaysOutAndScopesItsStyle`・`BlockInInlineTest` | **完了**（インラインの内容をブロックの前後の区間に割り〔`InlineSegment`〕、ブロックは持ち主の流れに置く。描画用の木では割れたインラインの下） |
| G2 | `subgrid` | `SubgridTest`（14 件） | **完了**（親が子の寄与を親のトラックへ回し、共有する軸の線の名前と寸法を `ConstraintSpace` の付加の欄〔表の枠線と同じ欄。値等価で鍵に入る〕で渡す。`GridSubgrid`） |
| G3 | multicol | `MulticolTest`（14 件。新経路で落ちる 12 件をメソッド単位で `@Disabled`、通る 2 件は有効） | M3c |
| G4 | `list-style-image` のマーカー | `BoxTreeTest#testListStyleImageReplacesTheMarkerText` | **完了**（画像の置換要素のマーカー〔`MarkerBoxes`〕） |
| G5 | `::backdrop` | `TopLayerTest#modalDialogPaintsBackdropBehindItself` | **完了**（箱の木が描画だけが読むスタイルとして持ち、`TreePainter` が Top Layer の箱の直前に描く） |
| G6 | `::first-line` の `text-transform` | `FirstLinePseudoElementTest`（1 件） | **完了**（1 行目の語を測るときと描くときに `FirstLine.transform`） |
| G7 | `min-width: 0` の入力欄の min-content の寄与（flex の自動の最小寸法） | `FlexMinContentTest#rowFlexItemDoesNotShrinkBelowTheSumOfItsItems` | **完了**（部品の min-content は確定した min-width。`ReplacedFlow`） |
| G8 | `position-try`: `flip-block` で入れ替えた余白を描画用の木が読まない（位置は正しい）・スクロールしたアンカーに追従しない／候補を選び直さない（スクロール量はレイアウトの入力でない） | `AnchorPositioningTest`（2 件）・`AnchorScrollFollowTest` | **完了**（余白は `PlacedFragment.margins`。スクロールは下の「G8 の後半の設計」のとおり: 追従は `PaintView.child` の平行移動〔`AnchorFollow`〕、選び直しは `V3Frame.settleAnchors` が覚えたスクロール量を取り直して台帳の `ANCHOR` で組み直す） |
| G9 | ブラウザとの差 2 件（子に原子を持つインライン要素の前で折り返さない・枠線を重ねる表のスクロール範囲） | `WebFidelityTest`（`known-divergences.txt` の M2c の行） | **完了**（台帳 11 行 → 0 行） |

**G8 の後半の設計（2026-11-26 確定・同日実装。CSS Anchor Positioning 1 §3.3・§6.5 に従う）**

調べて分かった現状: 新経路はアンカーを断片（スクロールの無い位置）から探し、スクロールは `PaintView.child` で原点の親がスクロールコンテナのときだけ引く。そのため、スクロールコンテナの外の流れの外の箱（`position: fixed` など）は、中のアンカーがスクロールしても**追従もしない**（候補の選び直しより前の穴）。さらに、スクロールだけのフレームはコンテナの中身を 1 つの節として動かして済ませるので（`TreeStacking.scrollsAsOneNode`）、外の箱は描き直されない。

仕様の形: `anchor()` は全てのスクロールコンテナが初期位置にあるものとして解き、**覚えたスクロール量**（remembered scroll offset）だけをずらす。覚えた量を取り直すのは**アンカーの再計算点**（箱を作り始めたとき・候補を決めるとき）だけ。その後のスクロールは、レイアウトの後の平行移動（default scroll shift = 今の量 − 覚えた量。既定のアンカーと同じスクロールの文脈の軸だけ）で追う。候補を決め直すのは、平行移動した箱が inset で縮めた包含ブロック（IMCB）からはみ出したときだけで、はみ出さない限り今の候補を保つ。

| # | 決めたこと | 理由 |
| :---: | :--- | :--- |
| 1 | **スクロール量は鍵に入れない**。追従は描画の平行移動（`PaintView.child` で sticky と同じ形で足す）。レイアウトが読むのは「覚えた量」だけ | 毎スクロールで包含ブロックが組み直しになり、スクロールだけのフレームの速い経路が死ぬ。仕様も追従は「レイアウトを要さない位置のずれ」と定める |
| 2 | **覚えた量はビューの履歴**（`V3Frame` が持つ「流れの外の要素 → スクロールコンテナごとの量」）。`StyleSource.history` と同じく照合の鍵ではない入力で、`RELAYOUT` をまたいで渡し、文書の入れ替えで捨てる。レイアウトへは**台帳の新しい種別 `ANCHOR`** で入る: 箱の木はその要素の箱だけを（スタイルは解き直さずに）作り直し、`BoxNode` が覚えた量を持つ | 足切りの入口は台帳だけ（§5）。`BoxNode ==` の鍵がそのまま効くので §2.3 の表の鍵は増えない。読み取り台帳（アンカーから依存する箱への逆引き）を作らない |
| 3 | **再計算点の判定は描画用の木を作った後**に 1 回: (a) 覚えた量が無い箱で、アンカーの上のスクロールコンテナの量が 0 でない、(b) 平行移動した余白の箱が IMCB からはみ出し、候補が 2 つ以上ある。当てはまる箱の覚えた量を今の量に置き、フレームだけの台帳に `ANCHOR` を載せて同じフレームでもう 1 回だけ組む | 取り直した直後は平行移動が 0 なので、同じ箱で判定が続かない（1 回で止まる）。1 フレーム遅れの位置を出さない |
| 4 | **レイアウトの出力**: `PlacedFragment.follow`（`AnchorScroll`。null 可）に、参照したアンカーの上のスクロールコンテナ・既定のアンカーの上のスクロールコンテナ（包含ブロックの下だけ）・追従する軸・使った覚えた量・選んだ候補の余白の箱と包含ブロックを持たせる。`Anchors` はアンカーを集めるときに通ったスクロールコンテナの列を覚える | はみ出しの判定は候補の判定と同じ規則（余白の箱が包含ブロックに収まるか。新経路の `AnchorPlacement` は IMCB でなく包含ブロックで判定する）。包含ブロックの辺はスクロールで動かないので、辺の印は要らない |
| 5 | **スクロールだけのフレーム**: 追従する箱が依るスクロールコンテナは 1 つの節として動かさない（`scrollsAsOneNode` は null）。`V3Frame` はその場合に null を返さず描く | 外の箱を描き直さないと、追従が描画に出ない |
| 6 | **仕様との差として残すもの**: 最後に成功した候補（§6.5.1）は、スクロール以外の変化（大きさの変化など）では持たない（毎回 基本 → 候補の順に選ぶ。今と同じ）。スクロールでは覚えた量が状態の役をするので仕様どおり「はみ出すまで今の候補を保つ」になる | 状態を持つ候補の選択は G8 の範囲の外。必要になったら別の項目にする |

実装で見つけた既存の欠陥: 中身を 1 つの節にまとめないスクロールコンテナ（追従される・下の inset の sticky を含むなど）をスクロールすると、描画の記憶が文脈の変わらない祖先を使い回して中身が古いスクロール量のまま出ていた。前回描いたときから位置が変わったコンテナを台帳に節つきの `SCROLL` で載せ、`TreePainter` がその祖先を使い回さないようにした（足切りの入口は台帳のまま。回帰カタログ M2c）。

テストの扱い: `positionTryFlipsOnScrollReposition` は 1 回だけのフレーム（`layoutDocument`）を 2 回呼ぶので、2 回目は箱を作り始めたとき（再計算点）にあたり、期待値（210 → 180）は仕様と同じ。そのまま有効にする。足すテスト: 候補の無い箱の追従（固定配置の箱がアンカーと一緒に動く）・状態を持つビューでの選び直し（100px のスクロールでは反転した候補を保って 110、220px でそれがはみ出して基本の候補の 60 へ戻る）・スクロールだけのフレームの画素・`RELAYOUT` をまたいだ増分と全再計算の一致・`FrameOracle`。各修正を戻す変異で落ちることを確かめ、回帰カタログへ 1 行足す。

移植の途中で新経路の欠陥を 2 件直した（回帰カタログ M2c の行）: rtl の包含ブロックで幅と余白が決まりすぎたブロックを右に寄せる（§10.3.3。包含ブロックの向きを `ConstraintSpace.CONTAINER_RTL` で渡す）・インライン要素の中の絶対配置の子に位置の無い写しを作っていた（CSSOM の矩形が 0 になる）。M2c-3 の作業で足した欠陥（文書を開いた直後のフレームがもう一度全体を組み直す）も同じ版で直した。

---

### 3.3 Phase M3a: MOD の旧レンダラの撤去と描画の一本化〔完了 2026-11-26〕

平坦な `DisplayItem` を廃止する M3b の前に、MOD の旧レンダラ（`client/renderer` 27 ファイル・9,703 行。`useCoreBackend = false` が既定）を撤去し、MOD の面をコアの描画だけで描くようにした。

| 段 | 内容 | 状態 |
| :--- | :--- | :--- |
| Step 1（コアで描けなかった中身） | ①**ホストの中身の口 `HostTextures`**（`core.paint.resource`。GPU のバックエンドだけが、画像・シーン・文字の項目で聞く）: Minecraft だけが描ける中身（`item:`・`entity:`・`player:`・`<mc-scene>`・ビットマップ書体の文字）を `MinecraftHostTextures` が面を描く前に項目ごとの FBO へ描き、コアが項目の中身として重なりの順どおりに貼る（後から重ねる形と違い、ポップアップがアイテムを隠す）。共有コンテキストの同期は Minecraft 側のフェンスを `LwjglGlRenderBackend.waitForHost` で待つ ②**キャレット**: `StandaloneView` の選択・キャレット・IME の項目を `TextFieldOverlay`（`common`）へ出し、MOD は自分の編集の状態で同じ計算を使う（`SurfaceEditOverlay`。textarea のクリック位置も同じ） ③ツールチップ（`SurfaceTooltip`）・遠距離の 1 色の塗り（`SurfaceRenderer`）は旧レンダラから切り離した | **完了** |
| Step 2（一括撤去） | `DisplayItemDrawer`・`LayerCompositor`・`WebSdfShader`・`TextElementRenderer`・`OutlineTextRenderer`・`BackgroundRenderer`・`ControlElementRenderer`・`MediaElementRenderer`・`RoundedRectRasterizer`・`RasterTextures`、設定 `useCoreBackend`・`useSdfShader`、`CoreGpuSurface` の `enabled`・`BROKEN`・`drawable` のフォールバック、動画のフレームの GPU への転送（コアは CPU の画素を読む）を削除。`CoreGpuSurface` → `MinecraftHostSurface`、`McMediaImages` → `MinecraftMediaBridge`。`SurfaceStyle` から旧レンダラだけの指定（奥行きの積み方・距離の間引き・層の平坦化）を外した | **完了** |

**完了ゲートの結果**: 旧レンダラの型の参照 0（`ArchitectureHealthTest#legacyModRendererStaysGone` を足した）・切り替えの分岐 0・フォールバック 0（描けなかったフレームは何も描かずセッションごとに 1 度記録する）。`client/renderer` は 9,703 → 4,667 行（MOD 全体 26,444 → 21,364 行）。うち**面を描く経路**（`MinecraftHostSurface`・`MinecraftHostTextures`・`MinecraftMediaBridge`・`SurfaceRenderer`・`SurfaceStyle`・`PaintRequest`・`SurfaceTooltip`・`SurfaceEditOverlay`）は計 1,277 行で ≤ 1,500 を満たす。残りの 3,390 行は描画ではない部品（`WebMediaManager` の取得と復号 1,312・HUD の置き場所 618・書体の登録 358・`<mc-scene>` の状態・ホスト〔ブロック・ホログラム・アイテム〕の姿勢・`SafeHttpClient`）で、パッケージの整理は M4（MOD の循環の解消）で行う。実機: 下の手順で旧レンダラと見比べ、全種別が描けることと欠落 0 件を人が確かめた。旧レンダラとの画素差の基準（≤ 0.1%）は運用ルール 6 に従って使わない（コアは別の書体のラスタライズで、旧レンダラ自身の欠陥〔語間の空白が詰まる・ブロック面の `<mc-scene>` が描かれない・`font-family: minecraft` がシステムの書体〕も直った）。

**実機の確かめ方**: 一時的なデータパック（`efl_m3a`。ブロック面・ホログラム・HUD・GUI〔`m3a_check`: アイテム・個数・エンティティ・プレイヤーの頭・流体・効果・`<mc-scene>`・ビットマップ書体・入力欄・textarea・`title`〕・showcase・media_test を順に開いて `say CAPn`）と、Minecraft の窓を `PrintWindow` で撮るスクリプト（入力欄・textarea のクリックとホバーは `PostMessage`）。見つけた欠陥: ①光沢のあるアイテムで頂点の置き場が 1 つだと "Not building!"（描き方ごとの置き場を持つ） ②親相対の項目で textarea の文字が切り落とされる（コアの欠陥。回帰カタログ M3a） ③GUI の面を GUI の倍率で描いて最近傍で縮めていたため、細い線の列が落ちる（面は姿勢の倍率 × GUI の倍率で描く。ビットマップ書体の字形は 1 画素より細い画素を持つので、文字のテクスチャは 2 倍で描いて線形で縮める）。

**残したもの・差**: ツールチップは旧レンダラと同じく Minecraft の書体を面の 1 px = 1 単位で描くので、1 CSS px が画面の 1 画素の GUI では小さい（旧来から。M4 で入力の層と一緒に直す）。textarea の行番号・Lua の色分け（`data-line-numbers`・`data-syntax`。同梱の文書の使用 0）とキャレットの点滅・入力欄の横スクロールは旧レンダラだけの機能で、コアの textarea・入力欄と同じ見た目になった。ワールドの面は旧レンダラの明るさ（`packedLight`）を使わない（コアの経路は以前から発光扱い）。

---

### 3.4 Phase M3b（改訂）: `DisplayScene` と描画の作り直し〔進行中。M3b-1〜M3b-3・M3b-4.1〜4.30f 完了〕

平坦な `DisplayItem` に潰してから `PaintSceneDriver` で階層を復元する往復をやめる。同時に、M2c で凍結した描画の例外を全て消す。

**段（2026-11-27 に分けた）**: `DisplayItem` の参照は `:core` 本体 59・テスト 94・MOD 50 ファイルあり、1 回では置き換えられない。入力側（DOM の写し）→ scene の生成 → 問い合わせ → バックエンドの順に、各段で置き換えた型を同じ段で消す。scene からバックエンドへの一時アダプタだけは M3b-4 の中で消すまで残す（§2.3 の期限付きの例外に載せてから置く）。

**段の番号（2026-11-28 に付け直した）**: M3b は 5 段（M3b-1〜M3b-5）。M3b-4 の中の小さな段は通し番号 `M3b-4.N` で並べる（本書では「4.N」と略す）。段を分けるときは枝番を重ねず、まだ始めていない段なら `4.Na`・`4.Nb` の 1 段だけにする。それより細かく分けるなら、未着手の段の番号を振り直す（完了した段の番号は変えない）。段ごとの作業記録はコミットの本文に書く。

| 段 | 内容 | 状態 |
| :--- | :--- | :--- |
| **M3b-1** | **描画は DOM を読まない（決定 F）**: 描画が読む DOM の値（属性・textarea の中身・状態の規則が掛かるか）を `BoxTreeCompiler` が `BoxNode.values`（`DomValues`）に写す | **完了**（2026-11-27）。`ArchitectureHealthTest#paintDoesNotReadDomValues` |
| **M3b-2** | **`DisplayScene` と `SceneEmitter`**: 親相対・`int nodeId` の `SceneLayer` の木。記憶は `(断片 ==, 最新の箱 ==)`・`FlowChunk ==` だけ。スクロール・sticky・アンカーの追従は `DynamicSceneState` | **完了**（2026-11-27）。描画用の木・`TreePainter`・`Fragment`/`FragSeq`・凍結例外 4 つを削除（`:core` −2,168 行） |
| **M3b-3** | **問い合わせ**: 当たり判定・CSSOM・フォーカス・インスペクタを scene から答える | **完了**（2026-11-27）。`SceneHitTest`・`SceneQuery`。`HitTestIndex`・`UIHitResult`・`SceneBox`・`PaintBox`・`PaintRun` を削除 |
| **M3b-4** | **描画命令と走査器**: 層ごとの描画命令・全バックエンドの描画を走査器 1 本に・表示項目の列と一時アダプタの削除（下の 4.1〜4.31） | **進行中**（4.1〜4.30f 完了） |
| 4.1 | **描画命令**: 項目の生成器が層の局所座標の命令を作り、`SceneEmitter` が層を作るときだけ作る | **完了**（2026-11-27） |
| 4.2 | **鍵の範囲**: 文字列から作る鍵と節の鍵の値の範囲を分ける | **完了**（2026-11-27） |
| 4.3 | **補間の状態を節ごとに**: `AnimationStates`。後片付けは実時間でなく列の構造の変化の印。走査器 `SceneWalker` を影で動かす | **完了**（2026-11-27）。実文書 9 本の全フレームで旧駆動器と一致 |
| 4.4 | **スクロール量を焼き込まない**: 中身をスクロール 0 で組み、平行移動で足す | **完了**（2026-11-27）。大きさ 0 の要素の子孫が祖先の変形から外れる欠陥を直した |
| 4.5 | **描き直す範囲をシーンの違いから**（`SceneDamage`）。保持層を中身の層の子の並びに結ぶ | **完了**（2026-11-27） |
| 4.6 | **走査器を唯一の描画の経路に**（CPU・GPU・Vulkan・MOD の面） | **完了**（2026-11-28）。`PaintSceneDriver`・`DamagePlanner`・`RetainRanges`・項目の再生・`Shortcut` 4・`EngineFlags` 5 を削除（`:core` −2,259 行） |
| 4.7 | **描かないフレームの判定を描画器へ**（`needsRepaint`） | **完了**（2026-11-28）。`StaticFrameGate`・`ItemDiff`・`AbsoluteItems` を削除 |
| 4.8 | **点検の直しと測り直し**（§1.4 の 7・11・12） | **完了**（2026-11-28）。切り替え 3 つを描画器の設定へ。ヒープの目標を 28.0 / 9.0 MB に（決定 J） |
| 4.9 | **残す部品が `SceneLayer` を直接読む**（§1.4 の 4） | **完了**（2026-11-28）。`PlacedLayer`・`PaintBounds#place` |
| 4.10 | **詰めた命令 `DrawOps`**（`int[]`＋参照の表。§1.4 の 2・8、決定 O） | **完了**（2026-11-28）。シーンの段 35.30 → 15.80 / 8.08 → 5.67 MB |
| 4.11 | **メタを語の表に・`ops` を final に・使い回しの条件を鍵と 2 つに**（§1.4 の 3・9） | **完了**（2026-11-28）。シーンの段 13.77 / 4.72 MB |
| 4.12 | **描画器の口を 1 つのフレームの値に**（`RenderFrame` → `prepare` → `render(PreparedFrame)`。決定 V） | **完了**（2026-11-28） |
| 4.13 | **ホストはビューのフレームの値を渡す**（`UiView#renderFrame`・除く節 `ExcludedNodes`） | **完了**（2026-11-28）。HUD の絞り込みが当たっていなかった欠陥を直した |
| 4.14 | **列の外の読み手を 1 つの入口に寄せ、ゲートを描画込みに** | **完了**（2026-11-28） |
| 4.15 | **列を描画器の準備で組む**（`FrameComposer`。ビューの列を削除） | **完了**（2026-11-28）。ビューの保持ヒープ 47.4 → 27.5 / 13.6 → 8.8 MB |
| 4.16 | **見えるチャンクだけを組む**（層の包含矩形を塗る範囲に） | **完了**（2026-11-28）。hover 36.41 → 1.00 ms・連続スクロール 27.37 → 1.44 / 42.88 → 1.12 ms |
| 4.17 | **カリングの外で子の数に比例する処理を消す** | **完了**（2026-11-28）。`large-list-8000:child` 7.17 → 2.10 ms |
| 4.18 | **列の階層 `FrameStructure` を組む側が書く**（走査器の鍵の索引・`ScrollContentRanges` を削除） | **完了**（2026-11-28） |
| 4.19 | **効果の層の中身を階層から引く**（`LayerSpec#span`・`maskFrom` を削除） | **完了**（2026-11-28） |
| 4.20 | **本体と MOD の読み手をシーンの問い合わせへ**（IME の位置・面のキャレット・ツールチップ） | **完了**（2026-11-28） |
| 4.21 | **MOD の中身を準備が集める値から用意する**（`HostContent`。MOD は準備した列を読まない） | **完了**（2026-11-28） |
| 4.22 | **列を組む口を本体から消す**（列はテストの道具 `TestItems` だけが組む） | **完了**（2026-11-28） |
| 4.23 | **描画器の口を層の文脈に**（`LayerContext`。列の位置で走査器に問わない） | **完了**（2026-11-28） |
| **4.24a** | **走査器は列を前から 1 回だけ読む**（4.24 の着手前の点検で分けた。§1.4 の 1・13 ②）: 描く前に列を先にたどる処理を、項目の位置で決まる形か前の走査の記録に替える | **完了**（2026-11-29）。前の走査の記録 `OutsideSceneRecord`・保持層は範囲の始まりで 1 度だけ問う（`retainAt` を削除）。番人 `walkerReadsTheListOnceForward` |
| **4.24b** | **走査器がシーンを直接たどる**（§1.4 の 1）: 組み立てを走査器へ移し、層の文脈を層の階層のたどりで持つ。一時アダプタ・表示項目の列・列の階層を削除。節 → 層の索引は 1 対多（決定 V） | **完了**（2026-11-29）。`SceneTraversal`・`WalkBox`・`WalkAnchor`・`WalkPoses`・`ItemComposer`・`HostContentCollector`。`SceneDisplayListAdapter`・`OpComposer`・`FrameComposer`・`FrameStructure`・`ItemSink`・`ScrollTranslation` を削除。`NODE` の削除は 4.30 へ。描くたびに項目を組む確保は期限付きの緩和 ①（4.29・4.30 で戻す） |
| **4.25a** | **`transition` のあるスクロールで箱の木を作り直す原因を特定する**（§1.8 の 1）。ゲート: 補間が動いていないスクロールのフレームで箱の木の作り直し `0` 回 | **完了**（2026-11-29）。原因は台帳でなく 1 フレームの長さ（150 ms の補間より長いと、毎フレームにタイマーか補間の 1 歩が入る）。タイマー `UiTimers` をビューの時計で動かした。ゲート `CardGridScrollRebuildTest` |
| **4.25b** | **保持層の候補を実際にスクロールするコンテナだけに**（§1.4 の 13、決定 Y）: 切り抜くだけの `overflow: hidden` を、保持層の候補と中身を 1 つの節にまとめる対象から外す | **完了**（2026-11-29）。`WalkSupport#scrollsNow`（範囲があり、`scroll`・`auto` か今スクロールしている軸だけ）。画素は同じ（実文書のゴールデン・`GoldenFrameTest`）。`SceneTraversalTest` に 3 件 |
| 4.26 | **カリングと描き直す範囲を動いている節・台帳で決める**（§1.4 の 13、決定 Y）: カリングと当たり判定の絞り込みから外すのを、補間の宣言でなく、いま動いている節を含むチャンクだけにする。静的な `transform` は包含矩形に変形後の範囲を入れる。`SceneDamage.markPaths` を変更に比例させる。ゲート: `card-grid-3000:scroll` を `large-list-8000:scroll` と同じ桁へ | **完了**（2026-11-29）。外すのは動いている節から根まで（`MovingLayers`・`ScenePaths`）と、変わったチャンクのうち宣言のあるもの（`WalkMotion`）。flex・grid・表の塊をシーンで 32 個ずつのチャンクに。`card-grid-3000:scroll` 107.33 → 19.35 ms（交互 A/B）。`MotionCullingTest` |
| **4.27a** | **CatalogApp で測り、重い段を直す**（決定 Y。4.27 を着手の計測で 4.27a・4.27b に分けた）: デモの `CatalogApp`（3,000 枚・1280×800・実書体）を窓なしの計測器 `CatalogProfileMain`（`:core:catalogProfile`。ビューの時計で 1 フレーム 16 ms。CPU と GL の描画器）で回し、スクロール（ポインタをカードの上・毎秒の書き換え）と開く時間を段ごとに測り（`StageProfiler`・JFR）、重い段を直す。測った場面はゲートに固定する（`card-grid-3000:scrolllive`。`CardGridLive`） | **完了**（2026-11-29）。測ると ① 作り直しは補間とタイマーの間だけ（600 フレーム中 99 回）だが、作り直したフレームが CPU 約 110〜170 ms: 1 つの塊の流れを分けたチャンクは組み直すたびに新しい実体で、範囲の外の前と違うチャンクの中を全部組んでいた → 範囲の外のチャンクの中は補間が始まりうる層（宣言があり前と違う実体）だけを組む（`WalkMotion#starts`） ② 静かなフレーム（CPU 約 20〜45 ms。`transition` の有無によらない）の 85% が影のラスタ: 外側の影は箱の矩形の全画素で距離を 2 回測っていた（面積のほとんどは影を抜く穴で結果は 0） → 穴の被覆率 1 の内側を塗りの近道 `Fast` の飛ばす領域に（画素は同じ） ③ 開く時間（温まった JVM）約 0.5〜1.0 秒: 箱の木 約 200〜400・レイアウト 約 46〜130・シーン 約 140〜234・描画 約 70〜200 ms（スタイルを解く箱の木は機能拡張の P2 段 0、シーンの命令は M5-4 ④、最初のフレームで補間を宣言した全カードを組む分は 4.27b） ④ 着手して見つけた欠陥: 見えない節の目標だけが変わったフレームは、CPU の描画器が描き直す範囲をビューポートに収めると空になり、走査ごと飛ばしていた（補間が後でその節が見えたときに遅れて始まる）→ 範囲が空でもシーンが変われば描かずに組む（`SceneWalker#walkMotionOnly`）。交互 A/B 3 回の中央値: デモ CPU 58.00 → 5.55 ms（0.096x）・GL 18.93 → 4.35 ms（0.23x）、ゲートの `card-grid-3000:scroll` 12.62 → 4.09 ms（0.32x）。検証: `MotionCullingTest` に 2 件（作り直したチャンクの中は変わった層だけ・範囲が空のフレームでも補間が始まり、見えたときに遅れて始まらない）・`SoftwarePaintCostTest` に 1 件（外側の影の近道の有無で画素が一致。手で選んだ形 36 と乱数の文書 12）。変異 4 つ（前と同じ層も組む・範囲の外の変わったチャンクを組まない・描かない走査を外す・穴の領域を 1.5 px 広げる）が全部落ちる |
| **4.27b** | **シーンを組み直すフレームの費用を変更に比例させる**（決定 Y。4.27a の計測から）: シーンの実体ごとに文書全体をなめて作る索引（節 → 層 `DisplayScene#layerByNodeId`。スクロール量の変化を引く `V3Frame#takeScrollChange` が使う。道の索引 `ScenePaths`。描き直す範囲の `SceneDamage#markPaths` が使う）と、補間を描き続ける時刻（`SceneAnimations.until`）、1 つの塊の流れ（flex・grid・表）の前回の子を引く表（`SceneEmitter#childIndex`。塊を使い回せないので毎回全部）を、前のシーンから変わった部分木から足し引きする形か、問われた節から引く形にする（どちらにするかはスパイクで決める。§2.3 の記憶の鍵を増やさない）。最初のフレームで補間を宣言した全カードを組む分（補間の始まりの基準を残すため。デモで約 70 ms）も見直す。ゲート: `card-grid-3000:scrolllive` の 1 フレーム（4.27a の後 16.48 ms。JFR の標本の約 49% が上の 2 つの索引）を `card-grid-3000:scroll` と同じ桁へ（上限は直した後の実測。決定 R） | **完了**（2026-11-29）。スパイクで「問われた節から引く形」を採った: チャンクが包含矩形と同じく子から作る値として部分木の節の番号の範囲（`nodeLo`・`nodeHi`。層は子のチャンクと自分の番号から求める）を持ち、問いは根から番号を含む部分木だけへ下りる（`SceneNodeSearch`。`DisplayScene` の索引と `ScenePaths` を削除。後片付けの有無はまとめて 1 度問う `markPresent`）。補間を描き続ける長さは層を作るときの値 `SceneLayer#motionMs`。1 つの塊の流れの前回の子は同じ位置から引き、外れたときだけ表を作る（`PrevLayers`。鍵は §2.3 のまま）。最初のフレームで補間を宣言した全部の節を組む分は、見えない要素の遷移も始まる（CSS の仕様）ので残した。交互 A/B 3 回の中央値: `scrolllive` 14.89 → 6.89 ms（0.46x）・`scroll` 3.73 → 3.80 ms（横ばい）・デモ CPU 4.36 → 3.06 ms・GL 3.50 → 2.23 ms。検証は `SceneNodeSearchTest`（全部たどる神託と突き合わせ）ほか。変異 6 つが全部落ちる |
| **4.28** | **GPU と CPU の呼び合いを解く**（§1.4 の 5）: `GpuRenderBackend` が `cpu.renderOnto(…, this)` で自分を `GpuSink` として渡す形・`GpuReplaySink` をやめ、GPU が描けない項目だけを CPU の描画器へ渡す一方向にする | **完了**（2026-11-29）。走査と図形への分解・画布が断った図形の CPU の画素を `SceneRasterizer`（`ItemClips`・`ScrollRetain`）に切り出し、両方の描画器が自分で回す。GPU の図形は画布 `GpuCanvas` へ（描画器は `GpuSink` を実装しない）。`CpuFallback`・`CpuLayerFallback`・`VkCpuFallback`・`GpuReplaySink`・`renderOnto` を削除。向きの番人は「software → gpu 禁止・gpu が読むのは `SceneRasterizer` だけ」（`PaintPipelineDirectionRatchetTest`・`ArchitectureHealthTest#gpuAndCpuBackendsDoNotCallEachOther`）。受け渡しの単位は図形（項目単位にしない理由は ARCHIVE §6-137） |
| **4.29** | **命令を語から直接読む**: 描画側は命令のメタ・ID を詰めた語からカーソルで読み、フレームごとにメタ・ID のオブジェクトを作らない（4.10・4.11 で組み立てに移った割り当てを消し、期限付きで更新した `costGate` の基準を戻す）。スクロールバーを持つコンテナの描き直す範囲をつまみの矩形に絞る | **完了**（2026-11-29）。描画側が読む項目の口 `PaintItem` を置き、シーンの項目は命令の欄とメタの語を写す使い回しの読み口 `OpItem`（`Cursor#load`）にした。組み立て・走査器・補間の状態・描き直す範囲・CPU と GPU の描画器・MOD はメタ・付帯情報のオブジェクトを読まず、ID は作らずに比べる（`idIs`・`isPart`）。カーソルはメタを値に戻さない（調べ用の `metaValue` だけ）。項目の実体で引く覚え（描画器の項目ごとのクリップ・文字の下ごしらえ・`TEXT_SETUP_REUSE`）を削除。スクロールできる範囲の変化は溝の帯だけを足し（項目に範囲を載せない）、両方向を切るコンテナの窓の外のチャンクは対にしない（`LayerFrames`）。`costGate` の描く行 −21〜−55%。番人 `paintersReadItemsFromWordsNotMetaObjects` |
| **4.30a** | **節の錨を描く命令から外し、使い回す錨へ直接写す**（4.30 を着手の調べで 4 段に分けた。調べ: 描く 1 フレームの確保の約 18.5% が錨ごとの読み口と `WalkAnchor`〔`surface_test.html scroll cpu` の JFR〕・命令の 7%〔varied-list〕/ 20%〔large-list〕が節の錨）: 層の命令の列は錨（箱の錨・文字の影の層の錨・スクロールの中身とつまみの節）を描く命令に数えない記録として持ち、描く命令を読む側は錨を見ない。走査は錨の記録を使い回す錨へ直接写す。`P8AllocationReductionTest` を 48 KB/行へ戻す（期限付きの緩和 ③） | **完了**（2026-11-30）。錨は層の命令の列の中に描く順のまま置く錨の記録で、`DrawOps#count` に数えず `Cursor#next` が飛ばす（錨も読むのは組み立て・塗る範囲・補間の長さだけで `Cursor#nextEntry`）。組み立て `ItemComposer` は錨の記録を使い回す `WalkAnchor`（自分の読み口を持つ）へ直接写し、走査の中では錨ごとに別の実体、次の走査で同じ実体を使う。錨は走査器が走査の後に待たせた項目を描くまで親として読まれるので、参照は次の走査の始まりで放す（走査の終わりに放すと `media_test.html` のゴールデンが変わった。回帰カタログ）。`costGate` の CPU の描画器の行 −5〜−27%（`surface_test.html scroll cpu` 242,691 → 197,289 B。経路の回数は全行同じ）。交互 A/B（HEAD との 3 回の中央値）は `surface_test.html scroll cpu` −5.1%・`large-list hover cpu` +1.2%（`showcase hover cpu` の +4.4% は 4.30b で直した）。ヒープは同じ（錨の語は残る。27.20 / 9.20 MB）。P8 は 40,023 B/行で上限を 48,000 へ戻した。番人 `anchorsAreReusedRecordsNotPerFrameItems`・`AnchorRecordsTest`。変異 3 つが全部落ちる |
| **4.30b** | **重ね描きを詰めた命令にし、列だけのフレームを消す**: キャレット・選択の一覧・インスペクタ・MOD の面の編集の重ね描きを `DrawOps` で渡し、`RenderFrame#items`・`ListFrames`・`SceneWalker#run(List)`・`hasActiveAnimation(List)`・`HostContentCollector#fromList` を削除する（本体で `DisplayItem` を作る所を 0 に）。手で作った列を描くテスト（約 25 ファイル）はシーンか重ね描きへ移す | **完了**（2026-11-30）。重ね描きは `OverlayOps`（`core.paint`。矩形・文字・種類を指定した項目を原点からの整数の座標で詰める）で組み、`RenderFrame` は重ね描きの `DrawOps`・平行移動・シーン・除く節・時刻だけを持つ（`RenderFrame.of(列)`・`items`・`drawList` を削除）。走査器・描き直す範囲・ホストの中身は組み立ての `composeOverlay` で同じ読み口から読む。`ListFrames`・`SceneWalker#run(列)`・列を渡す `hasActiveAnimation`（補間の状態の動いている節の表で答える形に）を全モジュールから削除。`TextFieldOverlay`・`SelectPopup`・`ElementInspector`・MOD の `SurfaceEditOverlay` は `OverlayOps` へ書き、本体で `DisplayItem` を作るのは `OpItem#toDisplayItem`（テストの道具の口）だけ。手で組んだ列を描くテスト約 30 ファイルをシーンのフレーム（`TestItems#sceneFrame`）か重ね描きへ移した（列と絶対座標の列の画素を比べるだけのテストは目的が消えたので、シーンの画素の確かめに替えた）。4.30a の `showcase hover cpu` の交互 A/B +4.4% は、使い回す錨を走査ごとに全部空にする書き込みを直前の走査で使わなかった錨だけにして −1.4%（text +2.3%。閾値 3% の内）。重ね描きの無いフレームは組み立て器を作らない（ビューは毎フレーム組むので、作ると null 描画器の行が +2.2 KB/フレームだった。`costGate` は全行緑）。同じシーンのフレームを繰り返し描くと差分描画は何も描かないので、時間を測るテスト・ベンチは全面を描く描画器にした（`partialRepaint(false)`）。番人 `framesHoldOnlySceneAndPackedOverlays`。変異 4 つが全部落ちる |
| **4.30c** | **テストの道具と MOD から `DisplayItem`・`PaintCell`・`RenderHints`・`RenderMeta` を消す**: 鍵と部品の番号の定数を `DisplayItem` から鍵の型へ移し、`TestItems` はテストの値を返し、`TestFlatItems` を削除する。テストの移行が大半（`DisplayItem` を読むテスト約 130 ファイル・`meta()`/`hints()` 約 135 行） | **完了**（2026-11-30）。値の項目 `DisplayItem`・`PaintCell` を全モジュール・テスト・ベンチから削除した。鍵と部品の番号の定数は鍵の型 `PaintKeys`（`core.paint.model`。以前に消した `ItemKeys` の名は戻さない）へ、描く項目の書体の指定は `ItemFonts`（`DisplayItemFonts` を改名）へ移した。描く項目はメタを値に戻す口（`PaintItem#metaValue`・`OpItem#metaValue`・`toDisplayItem`）を持たず、ホストの中身 `HostContent` は書体の高さとベースラインを欄で持つ（MOD の `MinecraftHostTextures` はそれを読み、`RenderMeta` を読まない）。テストは道具の値 `TestItem`（`testFixtures`。メタ・付帯情報を欄で持ち `PaintItem` を実装する。手で組むなら `TestItem#builder`）で読み、`TestItems` が走査の読み口から写す。平坦な列の道具 `TestFlatItems` と `DisplayItem#resolveAbsolute` は `TestItems#absolute` へ移して消した。テスト・道具・ベンチ 133 ファイルを移し（`meta()`/`hints()` の読みは欄の読みへ）、値の項目の作り方だけを確かめたテスト（`DisplayItemKeyTest` の 3 件）と旧仮説のベンチ `DodHypothesisBench` を消した。メタ・付帯情報のオブジェクトは本体の生成器が命令の語へ書く入力としてだけ残る（テストの道具・MOD は 0。`RenderHints` は 4.30d）。描く経路は変えていない（ゲートは横ばい。§0）。番人 `valueItemsStayGone`・`HostContentTest#textContentsCarryFontHeightAndBaselineOfTheDrawnItem`。変異 6 つが全部落ちる |
| **4.30d** | **付帯情報のオブジェクト `RenderHints` を消し、生成器が語へ直接書く**（4.30d を着手の調べで 3 段に分けた。調べ: 生成器はメタを作るときに付帯情報を載せても、命令を足すときに部品の付帯情報で必ず上書きしていた〔`withHints`〕。付帯情報の読み手は描画側の `OpItem` と命令の列のテストだけ。ID の文字列は描画側 14 ファイル・MOD 3 ファイル・テスト 81 ファイルが読み、緩和 ①④ は ID と独立）: 生成器は部品の付帯情報（`ItemProps`）を組み立て器の使い回す欄 `DrawOpsBuilder.Hints` へ写し、組み立て器が命令を足すときにメタの語へ直接書く（`MetaWords`。親の錨の ID と鍵・`title`・影・グラデーション・遷移・せん断・書体・層の指定を印のビットの順の語に）。`RenderMeta` は付帯情報を持たない生成器の入力にし、語からメタを値に戻す口（`MetaWords#read`・カーソルの `metaValue`・組み立て器の `meta(i)`・`setMeta`）を消す | **完了**（2026-11-30）。`RenderHints` を全モジュールから削除した。生成器は部品の付帯情報を `DrawOpsBuilder.Hints`（欄は型の中に閉じ、書き口だけ公開）へ写し、組み立て器が命令を足すときにメタの語へ直接書いて、語の等しいメタを 1 つの欄にまとめる（以前はメタのオブジェクトの同一性で分けていた。直前に足したメタと同じ入力なら語を書かずに同じ番号）。`RenderMeta` は付帯情報を持たない生成器の入力、錨の層の指定は `DrawOpsBuilder#setLayer`。描く項目 `OpItem` は付帯情報のオブジェクトの代わりにメタの印の語と有る欄だけを写し、読む口が印で既定値と分ける（最初は全ての欄を毎回書き、`large-list-8000:child cpu` の交互 A/B 5 回が +3.6% だった）。語からメタを値に戻す口（`MetaWords#read`・カーソルの `metaValue`・組み立て器の `meta(i)`・`setMeta`）を消し、命令の列のテストは語から写した欄で比べる。`costGate` の確保は組み立ての行が −5.6〜−10.7%（9 行を更新。経路の回数は全行同じ。`surface_test.html scroll cpu` は 197,556 B で 4.30f へ）。交互 A/B（HEAD との 5 回の中央値）: `large-list-8000:child cpu` +1.8%・`showcase hover cpu` +1.0%・`large-list hover cpu` +0.3%・`showcase open` null 0.0% / cpu −0.4%・`voidwave open` null −0.3%（3 回: `varied-list-2000 fontsize cpu` +0.8%）。ヒープ 27.62〜27.66 / 8.93〜8.99 MB（4.30c 27.73 / 8.97）。番人 `renderHintsStaysGone`（`paintersReadItemsFromWordsNotMetaObjects` はカーソルがメタを値に戻す所 0 に）。変異 6 つが全部落ちる |
| **4.30e** | **命令の描画 ID の綴りの語を消す**: ID を持ち主の節と部品の番号から組み（クリップの持ち主・補間の状態・グループの照合・除く節・親の錨が ID で比べる）、命令の持ち主の ID・接尾辞・通し番号の語（`HAS_BASE`・`BASE_OWNER`・`ID_SAME`・`ID_SUFFIX`・`ID_NUMBER`・`ID_FULL`・`DrawOps#owner`）を消す。文書の外の木（`paintHandle` が 0）は文字列の鍵に落ちるので、その扱いを最初に決める | **完了**（2026-11-30）。決めたこと: 文書の外の木の節と重ね描きは ID を綴った文字列の鍵のまま（生成器が綴るのはこのときだけ）で、ID は鍵の原子の名前から読む。文書の中の節は鍵の部品の番号から綴りが 1 つに決まるよう部品の番号を族ごとの領域に分けた（`PaintParts`。以前は円の枠線が角丸の枠線と、点線の辺の片が隣の辺と、17 枚目からの背景のタイルが 1 枚目と、キャンバスの背景が body の背景と同じ鍵だった）。ID は組み立てが組んでいる箱の節の鍵を描く項目へ渡して組み（`OpItem#place`）、錨の照合・移動は ID を作らずに比べる（`idIs`）。命令から ID の綴りの語と層の持ち主の ID を消し、生成器の ID の文字列の引数・DOM の部品の ID の記憶 `partKey` を消した。重ね描き（`OverlayOps`）は持ち主を持たず ID だけを渡す。確かめ方: 消す前に、生成器が綴った ID と部品の番号から組んだ ID を全テスト（2,889 件）で突き合わせて一致させてから語を消した。ヒープ 25.98 / 8.10 MB（4.30d 27.62〜27.66 / 8.93〜8.99）。`costGate` の組み立ての確保 −5〜−16%（5 行を更新）。交互 A/B（HEAD との中央値）は `large-list-8000:child cpu` −9%・`showcase open cpu` −2%・`showcase hover cpu` +1%（閾値 3% の内）。`voidwave open` は揺れが大きく、静かな状態の測り直しでは新しい側が 6 回中 5 回速い（退行なし）。番人 `drawIdSpellingWordsStayGone`、新しいテスト `PaintPartsTest`・`DrawIdsFromKeysTest`。変異 6 つが全部落ちる |
| **4.30f** | **残りの緩和を戻す**: 待たせた項目の写し・命令が自分のクリップを持つときの積み直したクリップ・基準のずれを足した影の形とグラデーションの確保（緩和 ①）と `costGate` の `surface_test.html scroll cpu`（緩和 ④）を戻す | **完了**（2026-11-30）。着手の JFR（`surface_test.html scroll cpu`）では名指しの 3 つは確保の約 2% で、最大は字の色の表（色が変わるたびに 256 項の表を作る。約 22%）だった。待たせる項目は走査器の置き場 1 つへ写す（`OpItem#copyFrom`。`PaintItem#stable` を全モジュールから削除し、走査の受け手は `OpItem` を受け取る）。命令が自分で狭めたクリップは積み直さず祖先のクリップと別に、命令の基準と項目の原点と一緒に渡し（`PaintItem#ownClip`・`opBaseX`・`opOriginX`）、`ItemClips` が以前の積み直しと同じ式で積む。影の穴の形とグラデーションは基準の座標のまま渡し、描画側がずれを足して読む（`shapeShiftX`。GPU の口 `fillGradient`・`insetShadow`・`outerShadow` もずれを受ける）。字の色の表は文字の描画器の置き場から引き、溜めた命令がある間は使った表を書き換えない。画素は全部の画素のゴールデンと同じ（浮動小数の式も同じ）。`costGate` の CPU の描画器の行 11 本 −5〜−23%（`surface_test.html scroll cpu` 197,289 → 151,508 B。4.24b の前 159,886 B）。交互 A/B（HEAD との 5 回の中央値）は CPU の 5 本 −0.4〜−6.9%、GL・Vulkan 3 本（3 回）+0.7〜−0.1%。ヒープ 25.94 / 8.12 MB（同じ）。番人 `walkMakesNoPerItemCopiesOrShiftedValues`、新しいテスト `DrawScratchReuseTest`（待たせた項目の後に描かない項目が続いても同じ画素・置き場の上限より多い色でも溜めた経路とその場で実行する経路が同じ画素）。変異 6 つ（写さずに待たせる・自分のクリップをずらさない／掛けない・グラデーション／影をずらさない・表の置き場を毎回初めから使う）が全部落ちる |
| **4.31** | **`Shortcut`・`EngineFlags` を消す**（2026-11-30 新設。完了ゲートの `Shortcut`/`EngineFlags` `0` を受け持つ段が無かった）: 残る `Shortcut` 9・`EngineFlags` 16 を読む所の設定へ移し、2 つの型を消す。振り分けの案（着手の調べで確かめる）: 描画器の切り替え（`GL_*` 5・`SOFT_*` 3・`CLIP_SHARE`・`RASTER_PARALLEL`）は 4.8 と同じく描画器ごとの設定へ、レイアウトの並列（`LAYOUT_PARALLEL`・`THREADS`・`SPLIT_PER_PARTICIPANT`）は `LayoutTaskPool` を作るときの設定へ（共有の池の扱いは M4 の可変の static の棚卸し〔決定 AG〕と合わせる）、`SHEET_CACHE` は `DocumentLoader`、`KEEP_NEWLINE_WHITESPACE` はパーサ、`PROFILE`・`PROFILE_ALLOC` は `StageProfiler` の設定へ。システムプロパティを読むのはホストと計測の入口だけにする。誰も既定値から変えていない切り替えは、設定にせず切り替えごと消す。ゲート: 2 つの型が無い（`ArchitectureHealthTest` の上限 9 / 16 を型の不在の番人に替える）・`costGate`・`memoryAndLatencyGate`・WPT `≥ 170/260` 緑 | 未着手 |
| **M3b-5a** | **未達の目標を測り直して置き直す**（2026-11-30 に M3b-5 を 2 段に分けた。完了ゲートの性能の目標の多くが今の内訳から導けず〔決定 R〕、このままでは完了ゲートが閉じないため。§0 の目標の点検）: 先に `memoryAndLatencyGate` の latency を同じ実行の基準の仕事との比で判定する形にする（絶対値は記録。§1.6 決定 T）。そのうえで今の経路（描画込み）の内訳を測る: ①`large-list-8000:child` ②`showcase` の幅の変更（FALLBACK と GL。scene を作る時間を分けて）③`varied-list-2000:fontsize`（再スタイルのうち M5-8 で消えるカスケードの文字列の経路の分）④`voidwave.html open`（1 スレッドで届く分と P2 の並列の分を分ける）⑤増分・キャッシュ専用のコード（数える型の定義から）。各目標を内訳から届く値に置き直すか、届かせる段を割り当てる（例: `fontsize` に要るなら M5-8 を M3b-5b の前に入れる。M3b の外の段へ回した費用の分は、目標もその段へ移す）。結果で §4 と下の完了ゲートを書き換える | 未着手 |
| **M3b-5b** | **完了ゲート**: 下の完了ゲート（中間表現 3 段・`Shortcut`/`EngineFlags` 0・描画の DOM の読み取り 0・ヒープと latency の上限を戻す。性能の値は M3b-5a で置き直したもの）と §4 | 未着手 |

- **4.27 の線引き（2026-11-29。§1.9 決定 AB）**: CPU の描画器（`SoftwareRenderBackend`）は参照レンダラ・ヘッドレス・軽い画面に使うものとし、スクロールの保持層を足して L4b を再び状態の多い形にしない。`card-grid-3000:scroll` に残る影のラスタは、4.27b の後に値等価の鍵だけで決まる 9-slice の影のマスク（§2.3 の候補の行）の採否をスパイクで見るだけにする（採らなければ CPU の上限は実測で置くだけ）。3,000 枚のカードの 144Hz のスクロールは GPU（GL・Vulkan）の描画器で示す（下の完了ゲート）。
- **完了した段の設計と結果**: 各段のコミットの本文。
- **データモデル（`core/paint/scene`）**
  ```java
  public final class DisplayScene {            // 旧 DisplayItem[] + Fragment + PaintSceneDriver を置き換える
      public final SceneLayer root;
      // 節 → 層の索引は持たない: 根から部分木の節の番号の範囲で下りる（M3b-4.27b。SceneNodeSearch）
  }
  public final class SceneLayer {
      public final int nodeId;                 // 文字列 ID なし
      public final float x, y, w, h;           // 親相対座標（unstuck / スクロール 0 基準）
      public final Transform2D transform;      // 固定の変形（アニメーション中は外の表で上書き）
      public final ClipShape clip;             // 角丸クリップ・clip-path
      public final LayerEffects effects;       // opacity / filter / backdrop-filter / mix-blend-mode / mask
      public final StickyConstraint sticky;    // position: sticky のときだけ非 null
      public final SceneLayer[] stickyDescendants; // スクロールコンテナだけ（カリングの外の sticky の回収）
      public final DrawOps ops;                // この節自身の描画の中身（行の断片・描画命令・メタの表を詰めた int[]＋参照の表。M3b-4.10・4.11）
      public final SceneChildren children;     // 32 子単位のチャンク（重なりの順・包含矩形つき）
  }
  public final class SceneChildren { public final SceneChunk[] chunks; public final boolean monotonicY; }
  public final class SceneChunk { public final float minX, minY, maxX, maxY; public final SceneLayer[] layers; }
  ```
- **作り方（2026-11-26 改訂）**
  - `SceneEmitter` は `(LayoutFragment, 最新の BoxNode)` から直接 `SceneLayer` を作る。描画用の木（`PaintTreeBuilder`・`PaintNode`・`PaintView`）・`TreePainter`・`TreeStacking` はこれに吸収して消す。
  - 箱 1 つの描画（`BoxItemPainter`・`TextRunPainter`）は `DrawOp` を出す形に変える。重なりの規則（旧 `PaintOrder` の移植）は `SceneChunk` の並べ方として 1 か所に持つ。
  - 記憶は `(断片 ==, 最新の箱 ==)` と `FlowChunk ==` だけ。座標が親相対なので、前の兄弟が伸びただけの部分木も同じ参照で使い回す。
- **描画は DOM を読まない（決定 F）**〔M3b-1 で完了〕: 描画が読む DOM の値（入力の値・`placeholder`・`checked`・画像の参照・textarea の中身・状態の規則が掛かるか）を、`BoxTreeCompiler` が `BoxNode.values` に写す。値の変更（属性・入力）は既存の台帳の `ATTR`・`TEXT` で箱の作り直しとして届く（新しい種別 `VALUE` は要らなかった。入力の値は属性に書かれる）。画像・`<canvas>`/動画の中身は項目の参照（URL・キー）だけを持ち、到着はホストの全体の作り直し（今と同じ）。`ArchitectureHealthTest#paintDoesNotReadDomValues` が `core.paint` の DOM の読み取りを禁じる。
- **動的な値は外に置く**: スクロール量（`ScrollState`）・補間アニメーション（`AnimatorState`。`int nodeId` を鍵にする）・sticky のずれ（`StickyConstraint`）は scene を書き換えず、バックエンドが走査のときに `DynamicSceneState` から足す。
- **可視範囲のカリング**: `SceneChunk` の包含矩形で見えないチャンクを飛ばす。`monotonicY` の長い流れは二分探索する（`O(log(N/32))`）。unstuck の座標で外に出た sticky は、スクロールコンテナの `stickyDescendants` から拾う。
- **単方向化**〔M3b-4.28 で完了〕: `GpuRenderBackend`（RHI）と `SoftwareRenderBackend` はどちらも準備したフレームを直接受け、自分の `SceneRasterizer`（走査と図形への分解）を回す。GPU の描画器は図形をまず自分の画布 `GpuCanvas` へ渡し、画布が断った稀な図形だけを `SceneRasterizer` が CPU の画素へ描く（GPU はその範囲を読んで重ねる）。CPU の側は GPU を知らない。断られる図形を `SceneEmitter` の側でビットマップにする案は、断る理由がクリップの数・姿勢など描く時にしか分からないので採らなかった。
- **問い合わせ**: 当たり判定・CSSOM・フォーカス・インスペクタは、断片木と scene を手前から奥へ直接たどって答える。`HitTestIndex`・`PaintBox` は廃止する。
- **削除対象**:
  - 出力と旧描画の層: `DisplayItem`・`PaintCell`・`RenderHints`・`ImmutableItemList`・`AbsoluteItems`・`FragmentPaint`・`Fragment`・`FragSeq`・`PaintOrder`・`InkState`・`InkBounds`・`ItemDiff`・`StickyShift`・`ScrollContentInfo`・`PaintSceneDriver`・`RetainRanges`・`RangeBounds`・`HitTestIndex`
  - M2c の新しい描画: `core.paint.tree` 一式・`TreePainter`・`TreeStacking`・`PaintBox`
  - バックエンドのつなぎ: `CpuFallback.renderOnto` の逆転したコールバックと `GpuSink` の往復（**M3b-4.28 で削除**）
  - フラグ: `Shortcut.java`・`EngineFlags.java`
- **完了ゲート**:
  - 構造: 中間表現 3 段（§2.3 の期限付きの例外 0）・`Shortcut`/`EngineFlags` `0`・描画の DOM の読み取り `0`・L4 のコードの規模 30% 以上の削減。
  - ヒープ: `varied-list-2000 ≤ 28.0 MB`・`large-list-2000 ≤ 9.0 MB`（M3b-4.8 で置き直した。§1.4 決定 J）。根拠は §4.1 の内訳: シーン以外の段だけで 14.02 / 5.28 MB あり、以前の目標 14.0 / 5.5 MB（M2b の中間目標）はシーンを 0 にしても届かない。M3b-4.11 の後のシーンは 13.77 / 4.72 MB（メタを語の表に、持ち主と鍵を層に 1 つにした）。表示項目の列（描画器が持っていた 18.92 / 4.49 MB。ID の文字列と組み立てるたびに戻すメタを含む）は M3b-4.24b で消えた（描画器は列を持たない）。ビューの保持は 27.59 / 8.95 MB（M3b-4.24b）。節の錨の命令と ID の語は M3b-4.30 で消え、見込みは約 26.2 / 8.7 MB（§4.1）。以前の目標は M5 で DOM・箱の木を減らしてから見直す。
  - 性能（描画を含む 1 フレーム。M3b-5a で今の経路の内訳から置き直す〔決定 R〕。下の値はそれまでの目標で、`card-grid-3000` の行のほかは今の内訳から導けていない）:
    - 8,000 行リストの 1 件挿入 `≤ 1.0 ms`
    - `showcase` の幅の変更で scene を作る時間 `0.273 → ≤ 0.08 ms`
    - `varied-list-2000 fontsize` は下の 1 スレッドの上限で判定する（4 スレッド・実書体の `10.76 → ≤ 5.0 ms`〔144Hz の予算 `6.94 ms`〕は並列の再スタイルが前提なので、2026-11-28 に P2 の目標へ移した。§1.4 決定 K。値は P2 のスパイクで置き直す。§1.6 決定 R）
    - hover・文字の変更は `ab-inc-vs-full` の上限を締め直す
    - M2c-2 で期限付きで置き直した latency の上限を戻す（`varied-list-2000:fontsize ≤ 46.6 ms`・`large-list-8000:child ≤ 16.5 ms`。1 スレッド・FALLBACK）。判定は同じ実行の基準の仕事との比に直した上限で行う（§1.6 決定 T。セッションの差が上限の幅より大きいため）
    - `card-grid-3000` のスクロール（`scroll`・`scrolllive`）は GPU（GL・Vulkan）の描画器で 144Hz の予算 `6.94 ms` を目標にし、上限は 4.27b の後の実測で置く（決定 R。CI では GPU のテストが中断されるので、手元の交互 A/B と計測器 `:core:catalogProfile`）。CPU の描画器は上限を実測で置くだけ（§1.9 決定 AB）。4.27b の後の実測（デモの `CatalogApp`・GL・600 フレーム）は平均 2.23 ms・p99 9.80 ms（作り直したフレーム 5.48 ms）
  - 正しさ: 3 者画素一致 100%・`FrameOracle`・新経路の WPT `≥ 170/260`。8,000 行のスクロールで見えないチャンクを飛ばすこと・sticky が `FrameOracle` と 100% 一致すること。

---

### 3.5 Phase M3c: multicol（ブロックの断片化）〔未着手。前提: M3b 完了〕

M2c-3 で旧経路と一緒に一時的に失う multicol を、新経路で作り直す。`LayoutFragment` に「1 つの要素の箱を列ごとの断片に分ける」断片化を足し、列ごとの断片を scene の `SceneLayer` として出す。ゲート: WPT の css-multicol の文書を参照画像の集合に足し、`WptV3BaselineTest` のラチェットで固定する。§2.3 の段は増やさない。1 つの節が複数の層になるので、節 → 層の索引（`DisplayScene#byNodeId`）と `SceneQuery` は 1 対多で答える（口は M3b-4.12〜4.29 で先に用意する。§1.6 決定 V）。

---

### 3.5a Phase M3d: property tree と合成の口〔未着手。前提: M3b 完了〕

今は、変形・不透明度・クリップが層の値（`SceneLayer` の欄と描画命令）に混ざり、スクロール・sticky・アンカー追従だけが `DynamicSceneState` の平行移動として分かれている（G8）。Chrome の property tree と同じく、これらを独立した値にして、変化したときに層を作り直さずに描けるようにする。§1.5 決定 Q で、表現（本段）・スレッドの境界（M4）・並列に動かすこと（機能拡張の P2）に分けた。

- **内容**: ①transform・clip・effect（不透明度・フィルタ・合成）・scroll の 4 本の木を、`DisplayScene` と並ぶ不変の値として持ち、層は木の節の番号だけを持つ。②`DynamicSceneState` のスクロール・sticky・アンカー追従を scroll の木へ吸収する。③描画器・`SceneHitTest`・`SceneQuery`・`SceneDamage` は木を読んで位置とクリップを解く。④CSS のアニメーションとトランジションのうち transform・opacity は、木の値だけを替える（層と描画命令を作り直さない）。⑤§2.2 の図と §2.3 の表を先に書き換える。木は毎フレームの値で、使い回しは変わらない節の `==` だけ。記憶の鍵は増やさない。描画器の口と動的な値の読み口は M3b-4.12〜4.29 で作った形のまま使い、中身だけを property tree に替える（§1.6 決定 V）。
- **候補（§1.7 の 3・4。最初にスパイクで採否を決める）**: ⑥遮蔽の間引き（不透明な矩形を手前から集め、隠れた層とチャンクを走査で飛ばす。GPU の深度つきの手前からの描画は費用を測ってから）。⑦チャンクごとの GPU の頂点のバッファ（鍵は `SceneChunk ==`。§2.3 の表の L4b の行）。採るものは同じ段で毎フレームの組み立ての経路を消す（両立させない）。
- **完了ゲート**: 運用ルール 7 の 3 点（`DynamicSceneState` と層の欄に残る変形・クリップの写しを削除・テスト緑・§4 の更新）。スクロールと transform・opacity のアニメーションの 1 フレーム（描画まで）の latency の上限を `memoryAndLatencyGate` に新設する（値はスパイクで決める）。WPT `≥ 170 / 260`・3 者画素一致・`FrameOracle`・差分描画の画素の番人が緑。ヒープの増分の上限を §4 に置く。

---

### 3.6 Phase M4: L5 ホスト層の純化と MOD の循環の解消

- `UiView`（1,308 行。2026-11-28）・`StandaloneView`（937 行）を次の 3 つに分ける。
  - **`EngineView`**（≤ 400 行）: DOM・スタイルシート・`ChangeLedger`・`BoxTreeCompiler`・`LayoutCache`・`DisplayScene`・`ScrollState` を持つ 1 画面の純 Java の核。
  - **`InputController`**（≤ 500 行）: 当たり判定・ポインタ・フォーカス移動・IME/テキスト編集（`TextEditing` と MOD `TextareaEditor` を統合）・範囲選択・`<select>` のポップアップ。ポインタの捕捉（相対の移動）と UI の操作の切り替えの口も持つ（機能拡張の P6 が使う）。
  - **`StandaloneHost`**（≤ 250 行）: 窓の座標とクリップボードの接続だけ。
- MOD の `SessionContext` / `EnderScreenDelegate`（1,298 行 → ≤ 450 行）から Minecraft のサーバー同期の残骸（`serverManaged`・`headlessState`・`lastSyncRequestTime`・`shouldRequestSync()`・`explicitSize`・`applyOverrides()`）を剥がす。
- MOD の 5 組のパッケージの循環（`client ↔ client.gui ↔ client.renderer ↔ client.renderer.surface`）を一方向にする。
- **論理スレッドと描画スレッドの境界**（2026-11-28。§1.5 決定 Q。機能拡張の P2 の前提）: `EngineView` は、レイアウトまでを解く論理の側（ワーカーで動かせる）と、確定した `DisplayScene` と property tree（M3d）を受け取って合成する描画の側の 2 つの口を持つ。受け渡しは不変のシーンの参照を渡すだけにし、描画の側はレイアウトの途中の状態を読まない。MOD は Minecraft の描画スレッドで描画の側だけを呼ぶ。この段では口を分けて 1 スレッドで動かすまでとし、並列に動かすのは P2。
- **可変の static の棚卸し**（2026-11-29。§1.9 決定 AG）: 今の `StaticStateRatchetTest` は、型で安全な欄（`static volatile` 40・`ThreadLocal`・`Atomic`/`LongAdder` ほか。上限 `MAX_SAFE_BY_TYPE` 60）を数えるだけで分類しない。これも `static-state-classification.txt` に理由つきで載せ、ビューに閉じる（`EngineView` の欄へ）・不変の定数にする・理由つきでプロセス共有に残す（書体の目録のようなディスクの資源の写し。`AtomTable.shared()` は M5-6 の結論に従う）に振り分ける。ビューに閉じる分は同じ段で直し、上限を残りの数へ下げる（減らす向きだけ）。M6 の「グローバルな可変の static 0」はこの表で判定する。
- **行数の扱い**（§1.6 決定 W）: 上の `≤ 400 / 500 / 250 行` は目安で、合否には使わない。`InputController` は役割（ポインタ・フォーカス・テキスト編集と IME・選択・ポップアップ）ごとの部品に分け、各クラスは新規・刷新の `≤ 600 行` に従う。判定は、ホストの状態が `EngineView` と `InputController` の系だけにあること・MOD とスタンドアロンが同じ部品を使うこと（編集・ポップアップ・入力の重複 `0`）。
- **完了ゲート**: L5 の依存が一方向で、Minecraft 由来の状態が `:core` に `0`（行数の合計 `≤ 1,200 行` は目安）・MOD の循環 `0`・描画の側が論理の側の可変の状態を読まない（`ArchitectureHealthTest`）・可変の static の振り分けが済み、残りの数が `StaticStateRatchetTest` の上限にある・`runGameTestServer` と実機スクリーンショットの回帰が全て合格。

### 3.7 Phase M5: DOM の整理と 1,000 行超のクラス 0〔進行中。M5-1・M5-2・M5-3a・M5-5 完了〕

- `DocumentArena` が `HtmlNode`（1,398 行）を写して持つ二重構造を解く。`HtmlNode`/`HtmlElement` を、節の基本構造・属性・DOM API・イベントの配送に分ける。セレクタの高速化に要るもの（atom 化したタグ / id / class・Bloom のビット）だけを `SelectorIndex` として独立させる。
- **段（2026-11-27 に分けた）**: DOM の側（`core.dom`・`core.css` の照合）は描画に触れないので、M3b と並行して先に進める。ヒープと 1,000 行超 0 の判定は描画の側（M3b）とホスト層（M4）の後にまとめる。

| 段 | 内容 | 状態 |
| :--- | :--- | :--- |
| **M5-1** | **番号の表の二重同期の解消と `SelectorIndex`**: `DocumentArena`（オフヒープの列 11 本に親・子・兄弟・タグ・id・Bloom を写し、子の並びと二重に同期）を番号と世代だけの `NodeIds`（`core.dom.node`。ヒープの配列）に置き換える。木の形の正本は子の並びだけにし、前の兄弟は子の並びが保つ位置（`indexInParent()`。O(1)）で引く。class の atom・自分 / 子孫の Bloom は `SelectorIndex` が節の欄で保ち、番号の有無に依らない。`HtmlNode` を番号と鍵（`NodeNumbering`）・木の変更と文書順と複製（`TreeOps`）・属性（`NodeAttributes`）・文字の内容（`NodeText`）・イベント（`NodeEvents`）に分ける | **完了**（2026-11-27）。`DocumentArena` と `OffHeapColumns` の `int`/`long` の列を削除（再登場は `ArchitectureHealthTest#domArenaCopyStaysGone`）。`HtmlNode` 1,398 → 739 行（残りは Node/Element の API の入口）。番号は振らずに照合する（`hasNodeId()` の照会が照合の熱い経路から消えた）。子の並びへ直接まとめて足す経路（`addAll`）が祖先の子孫 Bloom へ広げず `:has()` が当たりを落としていた欠陥と、`remove(Object)`・`removeIf` が節を 2 回外していたのを直した。検証は `SelectorIndexOracleTest`（300 手の変更の後も作り直した木と照合が一致）・`ChildListIndexTest`・`NodeIdentityTest`・`NodeIdsTest`。各修正を戻す変異で落ちる |
| **M5-2** | `HtmlElement`（980）・`HtmlParser`（1,214）・`Bindings`（1,175）・`InteractionState`（1,039）の分割（描画に触れない DOM の側） | **完了**（2026-11-27）。パーサを公開の入口 `HtmlParser`（165）・1 回の解析の状態と挿入モード `TreeBuilder`（564）・書式要素の一覧と adoption agency `ActiveFormatting`・表の挿入モード `TableModes`・`ParserText`・`TagSets` に、`Bindings`（584）から `ReactiveDomBinder`・`TemplateDeps` を、`HtmlElement`（634）から `HtmlDOMTokenList`・`HtmlCSSStyleDeclaration`・`TopLayerOps` を、`InteractionState`（602）から `StateFlags`・`StyleInvalidation` を出した（入れ子の型は最上位へ。`Bindings.DEP_ALWAYS` は `TemplateDeps.ALWAYS` へ。MOD の `ArchitectureTest` の「バインディングの解釈は 1 か所」は、この 3 ファイルを 1 か所と数える）。M3b-3 が触る当たり判定・フォーカス・CSSOM の部分（hover / active / focus の鎖・`LayoutQuery`）は動かしていない。前後の要素の兄弟は子の並びの位置から引く。新しい `TreeBuilderFuzzTest`（600 件の乱数のタグの並びを文書と 8 種の文脈の断片で読み、木の形の不変条件を確かめる）が、子を新しい親へ足してから古い並びを空にする順で移った子が仮想の節にされ id 索引と番号を失う欠陥（M5-1 より前から）を見つけ、子の並びの側で直した。分ける前のコミットと同じ 600 件の木を書き出して突き合わせ、全件一致（404 KB） |
| **M5-3a** | 分けたクラスを各 ≤ 500 行に（`HtmlNode` 739・`HtmlElement` 634・`InteractionState` 602・`Bindings` 584・`TreeBuilder` 564）。描画に触れない DOM の側なので M3b と並行 | **完了**（2026-11-27）。公開の API は変えずに役割で分けた: `HtmlNode` 447（DOM の API の入口）と上位の `NodeState` 320（木の形・番号と鍵・セレクタの足切りの欄、文書への知らせ・子の付け外し・属性の版。継ぐのは `HtmlNode` だけ）、`HtmlElement` 480 と上位の `ElementCssomView` 171（CSSOM View の位置・大きさ・スクロール）、`InteractionState` 425 と `InteractionChains` 233（hover・active・focus-within の鎖・Top Layer の積み順・不活性）、`Bindings` 486 と `DeclarativeBindings` 114（`data-bind`・`data-list`・`data-hud`・`data-tracker` の走査。MOD の `ArchitectureTest` は 4 つで解釈の 1 か所と数える）、`TreeBuilder` 358 と `BodyMode` 234（in body）。分ける前のコミットと `TreeBuilderFuzzTest` の 600 件の木（文書と 8 種の文脈の断片）を書き出して突き合わせ、全件一致（404 KB） |
| **M5-4** | **DOM・断片・行の詰めた表現**（§1.5 決定 O・P。M5-3b の完了ゲートの前）: ①`NodeState` の public の欄（`attrs`・`children`・`text`・`parent`・`ownerDocument` ほか）を隠し、読み書きを API に集める（MOD・テストの直接の読み書きも置き換える。表現を替えられるようにするのが目的）②属性を atom の番号の配列にする ③節の欄を、番号と世代（`NodeIds`）で引く構造体の配列を正本にする形を、先にスパイクで費用と API への影響を測ってから決める（旧 `DocumentArena` のような写しは作らない）④断片木の行と文字の断片を `ChunkedFlow` の塊ごとの配列に詰める（候補: 整形した glyph の番号と送り幅を行ごとに詰めて文字の命令を行単位にする・折り返しを送り幅の累積和の二分探索で解く。§1.7 の 1・2。先にスパイク）。①②は M3b と並行でき、③④は M3b の後。**順序**（§1.9 決定 AE）: スパイクは ④ から（列が消えた後のヒープの主因は語単位の文字の命令。§1.8 の 5）。③は ④ の結果と公開の `api/dom` の保守の費用を見て、見送りも含めて決める。箱の木の `BoxTreeCompiler#chunkIntact`（子の数に比例。8,000 子で 0.23 ms）は十分速いので手を入れない。ゲート: §4.1 の DOM・ビュー・箱の木・断片木の段の合計（今 11.13 / 4.06 MB）を半分以下・`SelectorIndexOracleTest`・`TreeBuilderFuzzTest` 緑 | 未着手 |
| **M5-5** | **`TextShaper` の記憶を `EngineContext` に閉じる**（2026-11-28 新設。§1.7 の 5。描画に触れないので M3b と並行でき、機能拡張の P2 の前提）: static の表 `SHARED_SEGMENTS`・`ThreadLocal` 3 つ・2 世代の `ConcurrentHashMap` を、§2.3 の表の L1 の行の 1 層の記憶（大きさに上限）に置き換え、同じ段で旧い表を消す。`TextShaper`（1,000 行超）を役割で分ける。ゲート: `TextShaper` の static の可変の表と `ThreadLocal` `0`・`fontsize` と開く時間が上限内・WPT `≥ 170/260` | **完了**（2026-11-29）。着手の点検で、旧 `TextShaper` の整形・折り返し・区切りとその記憶（1,065 行）・`ParagraphSegments`・`TextStyle`・算出スタイルの `TextStyle` の覚え・`EngineFlags.TEXT_CACHE` は新経路から呼ばれない残骸と分かり、削除した（新経路は `InlineFlow` が行を組む）。残る 2 つの役割は空白の処理 `WhiteSpaceProcessing` と `InlineFlow#leadingAbove` へ移した。新経路が実際に使う記憶（アウトライン書体の送り位置〔static の照会用の鍵 `ThreadLocal`〕・ビットマップ書体の素の送り幅〔書体ごとの `ThreadLocal` の表〕）を、書体の実例が持つ上限つきの表 `TextMemo` にした（§2.3 の L1。置き場を `EngineContext` から書体へ改めた理由は同表）。`BidiText` の作業用の `ThreadLocal` も外し、全ての字で `Bidi#requiresBidi` と突き合わせて、速い読み飛ばしが U+FEFD・U+FEFE を飛ばしていた欠陥を直した。`:core` の static の `ThreadLocal` 13 → 5（`ArchitectureHealthTest` の上限 14 → 5）、`EngineFlags` 18 → 17、`:core` −1,029 行。検証は `TextMemoTest`（鍵・上限・8 スレッドで共有した記憶が測り直した値と一致）・`OutlinePositionMemoTest`（6 スレッド・欄より多い語）・`BidiTextTest`（全ての字）・`WhiteSpaceProcessingTest`。鍵から指定を外す変異・`core/text/model` に `ThreadLocal` を戻す変異で落ちる。交互 A/B は §0 の性能の行（`fontsize` −7.1%・ほかは揺れの幅の中）。共有した表の組の中で 2 列目の当たりを 1 列目へ上げない形では `child` が +4〜7% 遅く（2 回）、上げる形に直して 2.48 → 2.49 ms |
| **M5-6** | **`AtomTable` の上限**（2026-11-29。§1.9 決定 AC。DOM の側なので M3b と並行でよい）: プロセス共有で解放の無い追記だけの辞書（上限約 419 万。越えると `ExhaustedException`）に、連番の id・class を付け続ける長く動くアプリで当たらないようにする。候補: 振る対象を標準のタグ・属性名と、読み込まれている `StyleSheet` のセレクタに現れる id・class に絞る（照合に要らない名前は atom・Bloom のビットを持たない）。決めること: 後から足したシートで初めて現れる名前の振り直し・`querySelector` だけが使う名前・ビューごとに解放できる表との費用（スパイクで比べる）。ゲート: 連番の id・class を 1,000 万回付け替えても上限に当たらない・`SelectorIndexOracleTest` 緑 | 未着手 |
| **M5-7** | **`DocumentFragment` の挿入を 1 組の変更に**（2026-11-29。§1.9 決定 AD。M3b と並行でよい）: `TreeOps#insertBefore` は断片の子を 1 つずつ挿入し、子ごとに台帳の記録・`MutationRecord`・挿入位置の線形探索を作るので、`appendChild(DocumentFragment)` の大量の挿入で台帳の上限 4,096 をあふれて全体の作り直しへ退く。子をまとめて子の並びへ足し（祖先の子孫 Bloom へ広げる経路で。M5-1 の欠陥を繰り返さない）、親への `CHILDREN`・`STYLE` を 1 組に、`MutationRecord` を 1 つにする。ゲート: 1 万個の子を持つ断片の挿入で台帳があふれない・記録が 1 つ・`SelectorIndexOracleTest`・`TreeBuilderFuzzTest` 緑・挿入の 1 フレームの上限は実測で置く | 未着手 |
| **M5-8** | **カスケードの脱文字列化**（2026-11-29。§1.8 決定 AA を本流の段にした。§1.9 決定 AF。前提: M3b-4.30。描画に触れないので、`fontsize` の上限に要るなら M3b-5 の前に入れてよい。機能拡張の P2 を待たない）: `StyleResolver`（1,101 行）が一致した宣言を `StyleTable`（`Map<String, String>`）に書き、ショートハンドの展開を文字列で通してから `Style` を作る形を、解析のときに型付きにした宣言でやめ、同じ段で文字列の経路と `ThreadLocal<ShareCache>` を消す。`StyleResolver` を役割で分ける（1,000 行超 0）。ゲート: `fontsize` の 1 スレッドの上限 `≤ 46.6 ms`（M3b-5）・WPT `≥ 170/260`・`StyleGroupCoverageTest` 緑。記憶（§2.3 の L2 の候補）とコンパイルの採否は、残った費用で P2 段 0 が決める | 未着手 |
| **M5-9** | **割り当ての無い 1,000 行超のクラスを分ける**（2026-11-30 新設。完了ゲートの 1,000 行超 `0` のうち、`UiView`・MOD の `EnderScreenDelegate`〔M4〕と `StyleResolver`〔M5-8〕のほかは受け持つ段が無かった）: `:core` の `ColorParser`（1,272 行）・`CanvasRenderingContext2D`（1,144）・`ShaderSources`（1,001）と、MOD の `EnderFrameCommands`（1,834）・`WebMediaManager`（1,306）を役割の部品に分ける（決定 L。1 つの子しか継がない上位クラスを挟まない）。描画の経路に触れない `ColorParser` と MOD の 2 つは M3b と並行でよい。`ShaderSources` はシェーダの文字列の置き場なので、分けるか資源のファイルへ出すかを着手のときに決める。ゲート: 5 クラスが 1,000 行を超えず、分けたクラスは新規・刷新の `≤ 600 行` に従う・公開 API（`ApiSignatureTest`）を変えない・`:core:test`・`:mod:test` 緑 | 未着手 |
| **M5-3b** | 完了ゲート（M3b・M4・M5-4〜M5-9 の後）: 下の完了ゲート（1,000 行超 0・`DocumentArena` の二重同期 0・保持ヒープ）。M5-3a で行数を合わせるために挟んだ上位クラス（`NodeState`・`ElementCssomView`）を委譲の部品に直す（§1.4 の 10・決定 L） | 未着手 |

- **完了ゲート**: `:core` と MOD の全体で 1,000 行超のクラス `0`（`ArchitectureHealthTest` で強制）・`DocumentArena` の二重同期 `0`・分けたクラスは各 `≤ 500 行`・全体の保持ヒープ `varied-list-2000 ≤ 12.0 MB`・`large-list-2000 ≤ 4.5 MB`（2026-11-28 の測定ではシーン以外の段〔DOM・ビュー 5.81 / 1.54・箱の木 3.93 / 2.03・断片木 1.39 / 0.49・プロセス共有の表 2.89 / 1.22 MB〕だけで 14.02 / 5.28 MB ある。M5-4 の後に、DOM・箱の木の内訳〔§4.1〕から届く値を測り直して置き直す）。

### 3.8 Phase M6: 品質ゲートの最終固定と配布（v2.0.0 GA）

- `ArchitectureHealthTest` の行数のゲートを固定する（§1.6 決定 W）: **1,000 行超 `0`** はハード、新規・刷新のクラスは `≤ 600 行`。600 行超の既存のクラスは理由つきの一覧で持ち、一覧は増やさない（「全クラス ≤ 600 行」は取り下げた。行数を合わせるための分割が §1.4 の 10 の歪みを生んだため）。グローバルな可変の static を `0` にする。
- Linux の全件（`scripts/ci-linux.ps1 -Full`）を通し、公開 API の署名（`ApiSignatureTest`）を確定し、`:core` を単体のライブラリとして Maven Central / GitHub Packages に公開する。

---

### 3.9 独立トラックの詳細 → [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) §3

2026-11-28 に機能拡張プランへ移した（P1a・P4-1 の結果と、P4-2 へ持ち越す結合も同書にある）。

---

## 4. KPI ダッシュボード

時間の主張は交互 A/B の中央値だけ（絶対値はセッションで ±40% ずれる）。「現在」の列は作業のたびに上書きする。**2026-11-28（M3b-4.8）に M3b-4.2〜4.7 の後のコードを同じ条件で測り直し、以後は段ごとに上書きしている（最新は M3b-4.28 の後）**: ゲートの latency・ヒープは `memoryAndLatencyGate`（FALLBACK 書体・1 スレッド。M3b-4.14 から CPU の描画器で差分描画するところまでを測る。それまではシーンと表示項目の列までで、ラスタを含まない。ヒープはビューの保持で、M3b-4.15 から描画器が組む列を含まない）、ヒープの内訳は直した `heapBreakdown`（§4.1）。M0 着手前の値は条件が違う行がある（各セルに書く）。

| 軸 | 指標 / シナリオ | M0 着手前（2026-11-24） | 現在（2026-11-29） | 目標（達成フェーズ） |
| :--- | :--- | :---: | :---: | :---: |
| **構造** | `:core` 本体の行数・ファイル数 | `113,195 行`・515 | **`110,659 行`・615**（`core/src/main/java` の `.java` を `wc -l`。M3b-4.30f の後〔+113 行: クリップの組み立てが自分のクリップを積む分と注釈。組み立ての積み直しと読み口の写し・ずらした形を消した〕。M3b-4.30e の後は 110,546 行〔110,500 行から: 部品の番号の綴り `PaintParts` 277 行を足し、生成器が ID を綴る所・DOM の部品の ID の記憶を消した〕。2026-11-30 のテストの棚卸しの後〔M3b-4.30d の後 111,823 行・630 から −1,323 行・−16: 本流から呼ばれずテストだけが使っていた部品を消した〕。段ごとの増減はコミットの本文） | `≤ 120,000 行`（M2c。**達成**）→ M3b 以降は各フェーズで減らす |
| **構造** | 経路の数 | 1 | **1**（M2c-3 で `EnginePath` と旧経路を削除） | **1**（M2c。**達成**） |
| **構造** | 中間表現の段数（DOM の後〜バックエンドの前） | 6〜7 | **3 段**（箱の木 → 断片木 → `DisplayScene`〔層が行の断片と描画命令を詰めた列 `DrawOps` を持つ〕。M3b-4.24b で一時アダプタ・表示項目の列・列の階層を消し、走査器がシーンを直接たどる。描く項目は M3b-4.29 から命令の語を読む読み口で、値の `DisplayItem` は M3b-4.30c で全モジュールから消した） | **3**（M3b-4。**達成**） |
| **構造** | 増分・キャッシュ専用のコードの規模 | 42 ファイル・`6,360 行` 相当 | **`2,301 行`**（M3b-4.17 の時点: `ChangeLedger` 156・`BoxTreeCompiler` 560・`LayoutCache` 187・`SceneEmitter` 576・`SceneDamage` 536・`FrameDamage` 80・`ScrollContentRanges` 100・`FrameComposer` 106。後の 2 つは削除済みで、合計は次に測るときに直す） | **`≤ 1,000 行`**（M3b。`BoxTreeCompiler` と `SceneEmitter` だけで超えるので、M3b-5a で数える型と値を置き直す） |
| **構造** | `LayoutBox` / `ComputedStyle` / `UiView` の行数 | `1,785` / `2,095` / `2,005` | **削除** / `451` / `1,308`（`UiView` は M3b-4.13・M3b-4.15 で列から ID を引く口・入力の値の書き戻し・列とスクロールの平行移動の表を消して 1,456 → 1,308） | 削除（M2c。**達成**）/ `≤ 450`（M5）/ 解体（M4） |
| **構造** | 1,000 行超 / 600 行超のクラス（`:core` 本体） | `19` / `55` | **`5` / `27`**（`wc -l`。1,000 行超は `UiView` 1,308・`ColorParser`・`CanvasRenderingContext2D`・`StyleResolver`・`ShaderSources`。M3b-4.28 で `SoftwareRenderBackend` 1,097 → 106・`GpuRenderBackend` 1,138 → 787〔`SceneRasterizer` 574・`ItemClips`・`ScrollRetain`・`GpuCanvas` 438 に分けた〕。`TextShaper` は M5-5 で削除。`core.dom` には無い） | `0`（M5。分ける段: `UiView` と MOD の `EnderScreenDelegate` は M4、`StyleResolver` は M5-8、残りの 3 つと MOD の `EnderFrameCommands`・`WebMediaManager` は M5-9）/ 理由つきの一覧を増やさない（M6。§1.6 決定 W） |
| **構造** | `Shortcut` / `EngineFlags` | `35` / `45`（M0 で凍結） | **`9` / `16`**（M3b-4.29 で `TEXT_SETUP_REUSE` を消し、上限を 9 / 16 に。M5-5 で `TEXT_CACHE` を消し、上限を 17 に。M3b-4.8 で `SOFT_DAMAGE`・`RETAIN_SCROLL_LAYERS` を描画器ごとの設定にして削除し、`ArchitectureHealthTest` の上限を 10 / 18 に下げた。残りは GL・ソフトウェア描画・シートの雛形の切り替え） | レイアウト系 0（M2c。**達成**）→ `0` / `0`（M3b-4.31） |
| **構造** | `static volatile` / `ThreadLocal` | 約 `50` / `27` | `40` / **`5`**（`ThreadLocal` は M5-5 で 13 → 5、上限も 5。残りは `StyleResolver` 2〔M5-8 で消す〕・`StageProfiler`・`EngineContext`・`LayoutTaskPool`。`Atomic`/`LongAdder` 18・共有エポック 0） | 一覧と振り分け（M4。§1.9 決定 AG）→ グローバルな可変の static `0`（M6） |
| **構造** | MOD の旧レンダラ（`client/renderer`） | `9,369 行` | **旧レンダラ 0**。面を描く経路は `1,277 行`（§3.3） | `≤ 1,500 行`（M3a。**達成**） |
| **性能** | `large-list-8000 child`（1 件挿入） | `7.89 ms` | ゲートの latency **`2.22 ms`**（M3b-4.29 の後。交互 A/B 2.18 → 2.19 ms。見えない所の挿入の描き直す範囲はスクロールバーの溝の帯だけ。FALLBACK・1 スレッド・CPU の描画器で差分描画まで。M3b-4.16・4.17 で交互 A/B 59.31 → 2.10 ms。M0 前の 7.89 ms は列までで条件が違う） | 描画を含めて **`≤ 1.0 ms`**（M3b。残りの費用の一部〔`Scene3DDomSync#find`〕を M5-4 へ回し、`chunkIntact` は手を入れないと決めたので、M3b の中で届く内訳が無い。M3b-5a で置き直す） |
| **性能** | hover / 文字の変更の 1 フレーム（showcase） | — | `ab-inc-vs-full`（描画を含む）は `0.467x` / `0.166x`（上限 `0.900x` / `0.980x`。M3b-4.29 の後）。`varied-list-2000:hover` `0.008x`・`large-list-2000:child` `0.058x`（4.29 で窓の外のチャンクを対にしなくなり 0.123x から。M3b-4.15 の後: 0.300x・0.407x）。交互 A/B で `varied-list-2000:hover` HEAD 36.41 → 1.00 ms（−97.3%） | `ab-inc-vs-full` の上限内（M2c。**達成**）→ 締め直す（M3b） |
| **性能** | `varied-list-2000 fontsize`（4 スレッド・実書体） | `10.76 ms` | ゲートの latency（1 スレッド・FALLBACK）**`72.54 ms`**（CPU の描画器で描くところまで。交互 A/B で HEAD〔M3b-4.15〕120.93 → 68.69 ms・−43.2%。絶対値はセッションで揺れるので比較には使わない） | 1 スレッド **`≤ 46.6 ms`**（M3b。判定は基準の仕事との比。§1.6 決定 T。主因のカスケードの文字列の経路は M5-8。M3b-5a でその分を測り、届かせるなら M5-8 を M3b-5b の前に入れる）／4 スレッド・実書体は P2 のスパイクで置き直す（以前の `≤ 5.0 ms` は取り下げ。§1.6 決定 R） |
| **性能** | `showcase` 幅の変更（`resizeexact`・GL） | `0.427 ms`（表示リストが 66%） | ゲートの latency（FALLBACK）`6.05 ms`（M3b-4.15 から描画を含む。それまでは `recomputeLayout` の後のフレームが作り直しを見ず描いていなかった〔1.85 ms〕）。GL の実測は未計測 | **`≤ 0.20 ms`**（M3b。GL で未計測で、今の経路の内訳が無い。M3b-5a で測って置き直す） |
| **性能** | `voidwave.html open` | `9.15 ms` | ゲートの latency（FALLBACK）`34.79 ms`（M3b-4.14 から描画を含む〔列までは 15.90 ms〕。M3b-4.16 の後）。`costGate` の確保量は下の正しさの行 | **`≤ 5.5 ms`**（M3b〜M5 + P2。旧経路の描画を含まない値から置いた目標なので、M3b-5a で描画込みの内訳から置き直す） |
| **性能** | スクロールの 1 フレーム（文書全体・内側のコンテナ） | —（条件が違う。旧経路の GL の実フレームは showcase `0.007 ms`・2,000 行 `0.09 ms`。`core/README.md`） | ゲートの連続スクロール（1 段 30px・200 フレーム・CPU の描画器で描くまで）: 内側のコンテナ `large-list-8000` **`1.41 ms`**（p99 2.70）・文書全体 `page-list-8000` **`1.22 ms`**（p99 1.52）。M3b-4.16 で 27.37 / 42.88 ms から（交互 A/B） | 上限は M3b-4.16 の実測で置く（決定 R）。スクロールと補間の 1 フレームの上限は M3d で新設（§3.5a） |
| **性能** | スクロールの 1 フレーム（補間と切り抜きを持つカードの格子） | — | ゲート `card-grid-3000:scroll`（800×600・CPU の描画器で描くまで・1 スレッド・40 + 200 フレーム）**`3.62 ms`**（M3b-4.29 の後。HEAD〔4.28〕との交互 A/B 5.17 → 4.93 ms・`scrolllive` 11.37 → 11.12 ms。4.27a の後は 3.98 ms:HEAD〔4.26〕との交互 A/B 3 回の中央値 12.62 → 4.09 ms・0.32x、p99 17.24 → 6.29 ms）。新設のとき 575.9 ms、4.24a〜4.27a で回収。`card-grid-3000:scrolllive`（ホバーが移るスクロールと 60 フレームごとの書き換え）**`6.89 ms`**（M3b-4.27b の後。HEAD〔4.27a〕との交互 A/B 3 回の中央値 14.89 → 6.89 ms・0.46x、p99 21.23 → 11.94 ms）。デモの `CatalogApp`（交互 A/B。4.27a で CPU 58.00 → 5.55 ms・GL 18.93 → 4.35 ms）は 4.27b で CPU 4.36 → 3.06 ms・GL 3.50 → 2.23 ms（同じセッションの HEAD との比）。箱の木の作り直しは補間の止まったスクロールで `0` 回（`CardGridScrollRebuildTest`） | `large-list-8000:scroll` と同じ桁（CPU）・`scrolllive` は `scroll` と同じ桁（4.27b で達した）・GPU（GL・Vulkan）で 144Hz の予算 `6.94 ms`（M3b-5。§1.9 決定 AB） |
| **メモリ** | 保持ヒープ `varied-list-2000` / `large-list-2000` | `35.96` / `9.63 MB` | **`25.94` / `8.12 MB`**（ゲート。ビューの保持。M3b-4.30f の後〔描くフレームの確保だけを減らす段なので保持は同じ〕。M3b-4.30e の後は 25.98 / 8.10 MB〔節ごとの部品の ID の記憶 `partKey` と層の参照の表の ID の文字列が消えた〕。M3b-4.30d の後は 27.62〜27.66 / 8.93〜8.99 MB〔付帯情報のオブジェクトを語にして、語の等しいメタを 1 つの欄にまとめた。4.30c 27.73 / 8.97〕。M3b-4.29 の後は 27.73 / 9.00〜9.06 MB。描く項目の読み口はフレームの間だけなので保持は変わらない〔4.28 の後 27.73 / 8.94〜9.01〕。以下は 4.27b の後の 27.59 / 8.95 MB の経緯:M3b-4.27b でチャンクに節の番号の範囲・補間の長さ、層に補間の長さの欄を足し、同じセッションの HEAD との比で約 +0.05〜0.08 MB〔+0.5〜0.9%〕。層・子の並びの範囲は欄にせず求める。M3b-4.25b の後のゲート 2 回は 27.54〜27.64 / 8.91〜8.94 MB で横ばい。M3b-4.24b で描画器も列を持たなくなった〔描くホストの描画器が持っていた約 19 / 4.5 MB の列が消えた〕。M3b-4.15 でビューが列を持たなくなった〔M3b-4.13 47.44 / 13.63〕。M3b-4.10 で命令を詰めて 68.16 / 16.21 → 48.87 / 14.13、M3b-4.11 でメタを語の表にして減った。内訳は §4.1） | **`≤ 28.0` / `≤ 9.0 MB`**（M3b。M3b-4.8 で置き直した。§1.4 決定 J）→ M5 で見直す（以前の目標 14.0 / 5.5・M5 の 12.0 / 4.5 はシーン以外の段だけで超える） |
| **比較（記録）** | Chrome との比（同じ書体・1 フレームの CPU 時間。§1.5 決定 N） | 旧経路（2026-11-17）: hover `0.08x`・文字 `0.16x`・スクロール `0.18x`・全面の font-size `0.21x`・1 行の挿入 `1.08x`・開く `0.79x`・幅変更 約 `1.3x` | 新経路では未計測（機能拡張の P7a。本番の値は M3b-4.12〜4.29 の後） | 記録だけ（目安は機能拡張の §4） |
| **比較（記録）** | Chrome との比（保持ヒープ・プロセスのメモリ） | ヒープ `1.55x` / `2.0x`（旧経路。Chrome は逆算で約 26 / 5 MB） | ヒープ約 `2.6x` / `3.2x`（推定）。RSS は未計測 | 記録だけ。目安: M3b の後 約 `1.1x` / `1.8x` → M5-4 の後 約 `0.85x` / `1.3x`（内訳からの計算。`≤ 0.5x` / `0.9x` はシーンを約 4.5 / 1.3 MB にする段を決めてから。§1.6 決定 R） |
| **正しさ** | WPT 参照画像比較 | `160 / 260` | **`170 / 260`**（一覧は `reftest-passing-v3.txt` の 1 つ。旧経路の一覧は削除） | `≥ 170 / 260`（M2c 以降）→ 段ごとの合格率（機能拡張の P7b・P7c） |
| **正しさ** | 3 者画素一致・`FrameOracle` | 緑 | 緑（2026-11-30 M3b-4.30f の後: `:core:test` 2,848 件〔失敗 0・飛ばし 18〕・`:mod:test` 348 件〔失敗 0〕・`costGate` 56 本〔CPU の描画器の 11 行を更新〕・`memoryAndLatencyGate` OK。M3b-4.30e の後: `:core:test` 2,845 件〔失敗 0・飛ばし 18〕・`:mod:test` 348 件〔失敗 0〕・`costGate` 56 本・`memoryAndLatencyGate` OK。以下は 2026-11-30 テストの棚卸しと MOD からの移設の後: `:core:test` 2,844 件〔失敗 0・飛ばし 18。重複・形骸化したテストを消して 2,752 件、MOD の型に触れないテストを移して +92〕・`:mod:test` 348 件〔失敗 0。M3b-4.30d の後は 455 件〕・`runGameTestServer` 5 件・`costGate` 56 本 OK〔基準は変えていない〕・`memoryAndLatencyGate` OK。カリングと差分描画の正しさは `FrameCullingTest`・`MotionCullingTest`・`PartialRepaintRealDocumentsTest`・`RepaintSkipTest`・`GpuFrameSequencePixelTest`。段ごとの件数・変異・基準の手直しはコミットの本文。`ci-linux.ps1 -Full` は push の前に回す） | 緑を保つ |

### 4.1 新経路の保持ヒープと時間の段ごとの内訳（M3b-4.8。M3b-4.10・4.11 で測り直した。2026-11-28）

ヒープは `:core:heapBreakdown`（`V3HeapBreakdownMain`。ゲートと同じ文書・フレームを回し、出力に近い段から参照を外して GC 後の減りを測る。共有分は先に外した段に入る）。時間は M2c-1/M2c-2 のシナリオ別内訳（`StageProfiler`・FALLBACK・1 スレッド）。

| 文書 | 全体 | 表示リスト・一時アダプタ（M3b-4.24b で消えた。以前は描画器が保持） | `DisplayScene`（`SceneLayer`/`SceneChunk`・描画命令） | 断片木とレイアウトの記憶 | 箱の木と `Style` | DOM・ビュー | 測りきれない差（プロセス共有の表） |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| `varied-list-2000`（M3b-4.8） | 67.91 MB | `18.43 + 0.25` | `35.23` | `1.39` | `3.93` | `5.81` | `2.89` |
| `varied-list-2000`（**M3b-4.10**） | **48.46 MB** | `18.35 + 0.25` | **`15.80`** | `1.41` | `3.90` | `5.78` | `3.00` |
| `varied-list-2000`（**M3b-4.11**） | **46.94 MB** | `18.92 + 0.25` | **`13.77`** | `1.34` | `3.91` | `5.76` | `3.00` |
| `large-list-2000`（M3b-4.8） | 16.69 MB | `3.24 + 0.12` | `8.08` | `0.49` | `2.03` | `1.54` | `1.22` |
| `large-list-2000`（**M3b-4.10**） | **14.29 MB** | `4.04 + 0.12` | **`5.67`** | `0.45` | `1.98` | `1.71` | `0.32` |
| `large-list-2000`（**M3b-4.11**） | **13.80 MB** | `4.49 + 0.12` | **`4.72`** | `0.46` | `1.98` | `1.67` | `0.36` |

| シナリオ（M2c-2 参考） | 1 フレーム | 箱の木 | レイアウト | 描画用の木 | 表示リスト | 表示項目の数（旧経路） |
| :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `varied-list-2000:fontsize` | 79 ms | 26.3 | 10.2 | 17.6 | 22.6 | 97,886（652） |
| `large-list-8000:child` | 31 ms | 0.26 | 0.06 | 5.4 | 22.6 | 80,012（462） |

**`large-list-8000:child` の 1 フレームの内訳（M3b-4.17 の着手前に測った。2026-11-28）**: 400 フレームの中央値（`StageProfiler`・FALLBACK・1 スレッド・CPU の描画器）と JFR の標本の内訳。挿入するのは 250 行目（画面の外）で、見える分は変わらない。

| 時点 | 1 フレーム | DOM の変更〜シーン（`flushInvalidation`） | うち箱の木 / レイアウト / シーン | 描画器の準備（列・描き直す範囲） | 描画（走査・ラスタ） |
| :--- | :---: | :---: | :---: | :---: | :---: |
| M3b-4.16 の後 | 5.92 ms | 3.88 | 0.23 / 0.05 / **3.45** | 0.42 | 1.46 |
| **M3b-4.17 の後** | **1.47 ms** | 0.74 | 0.23 / 0.05 / 0.33 | 0.11（うち列 0.09） | 0.46 |

M3b-4.16 の後の比例する処理（JFR）: シーンの前回の子を引く表 35%（子 1 つに断片・箱・節の 3 件）・`ScrollableOverflow` 30%（流れの全部の子の到達範囲）・走査器の `ScrollContentRanges` の節 → 層の索引 15%・`hasBackdropFilter` の全走査 5%。M3b-4.17 で 4 つとも消した。**残り**（M3b-4.17 の後の JFR）: 描画のラスタ（スクロールバーを持つコンテナは、中身が伸びてつまみが変わると枠ごと描き直す〔`SceneDamage#own` の `wantsScrollbars`〕。見える範囲に比例。M3b-4.29 で範囲を溝の帯に絞った。同時に、両方向を切るコンテナの窓の外のチャンクを対にしなくした）・箱の木の `BoxTreeCompiler#chunkIntact`（DOM の子の並びと前回の箱のチャンクを毎回 8,000 個照合。0.23 ms で十分速いので手を入れない。§1.9 決定 AE）・`Scene3DDomSync#find`（DOM の変わったフレームごとに DOM を全部たどる。M5-4）・DOM の子の並びの番号の振り直し。見込みは掲げない（決定 R）。

**測り方を直した（M3b-4.8）**: 道具が M3b-4.6 で足した `UiView.cachedSource`・`cachedDynRoot` を外さず、局所変数がビューを生かしていたので、全段 0・差 48.7 MB と出ていた。以前の「共有・GC 差」8.24 / 1.89 MB の大半は DOM・ビュー（5.81 / 1.54）で、残りはビューを閉じても残るプロセス共有の表（シートの雛形・書体の送り幅）。**シーンの段の中身**（`-Pheap.detail=true`）: `varied-list-2000` は層 7,050・命令 97,879（`TEXT` 83,916・`RECT` 7,056・節の錨だけの `NODE` 6,907）。`DrawOp$Item` 10.45・`RenderMeta` 5.97・`RenderHints` 0.94・文字列 ID 約 4.7 MB（命令ごとに 1 つ、計 19.6 万字）・`SceneRun` 3.89 + 0.41・`SceneLayer` 1.40 MB。`events` を持つ命令 84,416、角丸 10,363、`ClipRect`・影・グラデーションは 0。`large-list-2000` は層 4,005・命令 20,010（`NODE` 4,005）で同じ形。**型付きの命令の見込み**: 文字列 ID・`events`・`RenderMeta`・`RenderHints`・`NODE` を持たない小さい命令（矩形 40 B・文字 48 B）にすると −22.1 / −4.9 MB・+4.3 / +0.7 MB、文字の命令と `SceneRun` の写しを片方にすると −4.3 / −0.6 MB で、シーンは約 13.1 / 3.4 MB。列が消えると全体は約 27 / 8.7 MB（決定 J の 28.0 / 9.0 MB の根拠）。
**M3b-4.10 で特定し測り直した（決定 S）**: M3b-4.8 の内訳で名前の付かなかった約 7.5 MB は、命令ごとの描画 ID の文字列（9.8 万個・計 120 万字）と語の文字列（`[B` 5.04＋`String` 4.30 MB。語は `SceneRun` と命令で共有）だった。M3b-4.10 の後のシーン 15.80 MB の中身は、詰めた語 `[I` 6.56 MB（169 万語。断片 7 語×8.5 万＋命令 平均 10.2 語）・語の文字列 2.9 MB・`SceneLayer` 1.34・箱ごとの `RenderMeta` 1.06（1.7 万）＋`RenderHints` 0.94 MB（1.2 万）・参照の表 0.78 MB。`large-list-2000` は 5.67 MB のうち `[I` 1.25・`SceneLayer` 0.76・`RenderMeta`＋`RenderHints` 1.22 MB。**見込み**: M3b-4.24b で列（18.35 / 4.04 MB）と節の錨の命令（約 0.4 / 0.2 MB）、M3b-4.30 で ID の語（約 1.2 / 0.24 MB）が消えて約 28.3 / 9.7 MB。28.0 / 9.0 MB に届かせる残りは M3b-4.11 の箱ごとのメタ・付帯情報（2.00 / 1.22 MB）と `SceneLayer` の欄（1.34 / 0.76 MB）。
**M3b-4.11 で測り直した**: メタを層の列の語の表に（メタの表の欄 1.7 万 / 1.0 万。付帯情報のオブジェクトは 1.9 万 → 4）、持ち主の語と鍵の上位を層に 1 つにして、シーンは 13.77 / 4.72 MB（詰めた語 `[I` 6.56 / 1.53 MB・`SceneLayer` 1.29 / 0.73 MB）。表示項目の列は組み立てるたびにメタを戻すので 18.92 / 4.49 MB に増えたが、全体は 46.94 / 13.80 MB に減った。**見込み**: M3b-4.24b で列が消え（描画器の保持。ビューの保持の 27.59 / 8.95 MB には入っていなかった）、M3b-4.30 で節の錨の命令と ID の語が消えて約 26.2 / 8.7 MB（28.0 / 9.0 MB に届く）。
**M3b-4.15 の後**: ビューは列を持たず、ゲートのビューの保持は 27.49 / 8.80 MB（表示項目の列は描画器が組んで持つので、描くホストの全体は M3b-4.11 と同じ範囲）。段ごとの内訳は M3b-4.16 の後に測り直す。
`fontsize` の箱の木（全要素の再スタイル 26 ms）は新経路の欠陥ではない: 旧経路も 1 スレッドで毎回違う font-size に変えると再スタイル 26.0 ms・測定 27.7 ms になる（ゲートの旧経路 21.8 ms は 16px / 15px の交互で旧経路の記憶が当たる値。旧経路の再スタイルを 4 スレッドで並列に解くのは P2 の範囲）。

---

## 5. 運用ルール（構造の崩壊とパッチ地獄に戻らないための 8 原則）

1. **優先順位表は、リファクタリング（本流 M0〜M6）は本書の §3、新しい機能（Track P）は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) の §2 の 1 つずつだけとする。** 新しい課題はどちらかの表に統合し、成果と数値は各書の §0 と §4 を上書きする（Track P のコールド起動・リポジトリの構成の KPI も同書へ移した）。
2. **壊れた中間表現や可変オブジェクトの上に、対症療法のキャッシュを足さない。** 速度・メモリの問題が出たら、まずデータ構造（入力と出力の分離・参照の共有・階層の表現）を疑い、破壊的変更で根を絶つ。
3. **変更検知の入口は `ChangeLedger` だけ。下流の記憶は §2.3 の表の鍵だけとする。**
   - 禁止するもの: DOM への `DIRTY_*` の欄・多欄の後追い照合（`PaintStamps` 型）・読み取り台帳（`LayoutReads` 型）・純粋性の述語（`F_*`・子から親へ伝える「使い回せるか」）・出力のその場の書き換え・退避と復元（`TentativeSlots`）・使い回さない部品の列挙。
   - やむを得ない一時の例外は、§3 の「凍結した例外」の表に場所と消す段を書いてから置く。表の外に足さない。
4. **プロセスグローバルな可変状態を禁止する。** 新しい `Shortcut`・`static volatile` のフラグ・プロセス共通のエポック・業務ロジックの `ThreadLocal` を作らない。状態は全て 1 ビュー（`EngineView`）に閉じる。
5. **クラスの規模をゲートで強制する。** 新規・刷新するクラスは `≤ 600 行` とし、M5 の完了で `1,000 行超 = 0` を `ArchitectureHealthTest` で強制する。600 行超の既存のクラスは理由つきの一覧で持ち、M6 で一覧を固定して増やさない（「全クラス ≤ 600 行」は 2026-11-28 に取り下げた。§1.6 決定 W）。
   - 行数は役割の型（委譲・部品）で満たす。1 つの子しか継がない上位クラスを挟んで行数を合わせない（2026-11-28 の点検。§1.4 決定 L）。
6. **検証は外から見た正しさと実際の費用で行う。**〔2026-11-26 改訂〕
   - **正しさ**: 仕様（WPT）・自分自身の全再計算との一致（`FrameOracle`・`IncrementalOracleTest`）・CPU / GL / Vulkan の 3 者画素一致・人が違いを確かめてから取り直したゴールデンで固定する。
   - **旧経路との比較**: 移行の間の道具にとどめる。新しいコードに旧経路の構造（項目の ID・層の分け方）まで一致させる番人は作らない。
   - **性能**: 絶対の上限と、同じ経路の中の比（増分 / 全再計算）で判定する。旧経路との比は記録だけにする。時間の上限は、同じ実行の中で測る基準の仕事との比で持つ（M3b-5 から。§1.6 決定 T）。
   - **目標の値**: 本書の内訳（§4.1）から導ける値だけを掲げる。導けない値は「スパイクで決める」と書き、数字を置かない（§1.6 決定 R）。
   - **関門と完了条件**: 描画とバックエンドへの受け渡しまで含めた 1 フレームと保持ヒープで測る（部分だけで合否を決めない）。
   - **順序**: 新ゲートが緑になる前に旧ゲートを消さない。
7. **完了の定義は「旧コード・旧経路の完全削除」「テスト緑」「§4 の KPI 更新」の 3 点とする。**〔2026-11-26 改訂〕
   - 旧経路をフラグやフォールバックで残したまま完了としない。
   - 新しい型で置き換える経路は、**既定の切り替えと旧経路の削除を同じフェーズで行う**。削除を後の段に集めて、間に別の段を挟まない。
   - **旧経路の水準に追いつくための最適化を、削除の前提にしない**（性能の条件はルール 6 の絶対値で判定する）。
8. **計画書は状態表であり、作業ログではない。**〔2026-11-26 新設〕
   - §0（現在地）と §4 を作業のたびに上書きする。
   - 表の 1 つのセルはおよそ 500 字までとする。経緯・途中で分かった点・変異検証の記録はコミットの本文に書き、持ち越す知見は ARCHIVE の付録 5.A に 1 行で足す。
   - 状態の欄には「完了 / 進行中 / 未着手」と、止まっている条件だけを書く。
   - **段の番号は枝番を重ねない**（枝番に枝番を重ねた番号を作らない。2026-11-28）。Phase の中の小さな段は通し番号（`M3b-4.N`）で並べる。段を増やす・分けるときは、未着手の段の番号を振り直して表を整理する（分けるのは未着手の段の `4.Na`・`4.Nb` の 1 段まで。完了した段の番号は変えない）。旧番号との対応表は残さない（§3.4）。

---

## 6. アーカイブおよび他文書との関係

- 旧計画（C 系・K 系・K5b・W0〜W3。2026-11-24 までの設計の記録と知見 `§6-1〜205`）の全文は [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) に退避してある。`RegressionCatalogTest` が参照する `§6-N` は、同じアーカイブの付録 3 に全て保全されている。
- **2026-11-26 の軌道修正の前の本文**（M1 の段の記録・M2a の設計とスパイクの実測・M2b-0〜M2b-5 と M2c ①〜④-3 前半の作業記録・P1 の計測の詳細）は、原文のまま `archive/07_plan_m0_to_m2c_before_course_correction.md` へ移した（ARCHIVE の索引から辿る）。コードの注釈にある「計画書 §3.3 C」「§3.4.1」「§3.4.2-N」は、その文書の同じ番号の節を指す。
- `core/DESIGN_INCREMENTAL_KERNEL.md` は廃止し、全文と持ち越す知見を ARCHIVE の付録 5 へ移した。以後の知見は付録 5.A に積む。
- `docs/ARCHITECTURE.md`・`docs/BENCHMARK.md` は本計画書（§0・§2・§3・§5）に従い、各フェーズの完了に合わせて本計画書の内容へ順に同期する。MOD 時代の旧計画 `REFACTORING_PLAN.md` は閉じ、`archive/00_refactoring_plan_mod_era.md` に原文のまま置いた。
- 新しい機能・ホスト・配布（Track P1〜P8）は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) に分けた（2026-11-28）。本書の §5 の運用ルールは同書にもそのまま適用する。
- 文書の置き場（P4-1）: エンジンの文書は `docs/`（計画書・ARCHIVE は `docs/plan/`、過去の原文は `docs/plan/archive/`）、MOD の文書は `mod/docs/`。目次は `docs/README.md` と `mod/README.md`。