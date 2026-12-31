# 記録 14: 再設計計画の完了した段と MOD 移行の経過（本編 §3 の抜粋。2026-12-21）

2026-12-21、`ead50693` 時点の抜粋。段番号と当時の試験結果を残した。以後の進捗は[本編 §3.1](../ENGINE_REARCHITECTURE_PLAN.md#roadmap)、公開 API の詳細は[記録 13](13_public_api_implementation_2026-12-21.md)を参照。

<a id="part-1"></a>

## 当時の現在地と境界

**次は [BX-345](../ENGINE_REARCHITECTURE_PLAN.md#bx-345) の残り**（文字の中の float が行を割る構造〈行の中に float を置く〉・空白〈`textarea`・`text-wrap: balance`〉・`::marker` の UA の `tabular-nums`・`unicode-bidi`・CSS2/linebox の 5 本）。BX-345 は ①〜⑰ を済ませ（2026-12-19。⑰ は折り返しの機会: ZW・WJ を中身に残す・境目は共通の祖先の `white-space`・SA の代わりの割り方・`word-wrap`・タブと `word-spacing`）、WPT 段 1 は 11,288 → **12,162**（+874・後退 0。その後 BX-361D で 12,168、BX-361H で走らせ手の既定の言語を英語にして 12,316）。段の一覧は [BX-345](../ENGINE_REARCHITECTURE_PLAN.md#bx-345)、原因と検証は [記録 12](12_implementation_notes_2026-12-17.md#bx-345)。その前に [BX-344](#bx-344)（静的位置と縦書きの絶対配置）・[BX-354](#bx-354)（表・flex・grid の塊の使い回し）・[BX-356](#bx-356)（ビューポートのスクロール）・[BX-353](#bx-353)（Chrome との照合）を完了した。この段落に積んでいた経過は [記録 12](12_implementation_notes_2026-12-17.md#plan-history) へ移した。公開 API と MOD 分離の次の段は [BX-366・BX-365H と実機確認](#mod-progress)。WPT の修正と並行して進める。

| 項目 | 2026-12-21 時点 |
| --- | --- |
| 公開 API | [BX-262](../ENGINE_REARCHITECTURE_PLAN.md#bx-262) は BX-361H・BX-365F・BX-366A（画像・SVG）・BX-366B（標準の `<canvas>` と 2D の文脈。`web` に 4 型）・BX-366C（標準の `<video>` の再生をエンジンが持ち、ホストは復号の口と公開の音の出口 `AudioOutput` だけを渡す）・BX-365G（fastutil 撤去。依存込みの JAR 27.62 → 5.26 MiB）・BX-365I（公開の `openWindow(view -> …)`）・BX-366D（文書の寿命の知らせ・通信の規則と取得の口・OS のデコーダの作り手・書体の温めと解放を公開し、橋 `HostedViews` を消した）まで実装済み。公式 4 モジュールと MOD の本番・テスト・開発用コードの内部参照は 0（[BX-365H](18_public_api_design_2026-12-24.md#bx-365h) のテスト・開発環境の独立は Antigravity が別の作業木で行い取り込んだ）。次は実機確認を含む [BX-367](18_public_api_design_2026-12-24.md#bx-367) の配布候補の検証 → [BX-342](../ENGINE_REARCHITECTURE_PLAN.md#bx-342) の分割・jarJar・独立 CI → alpha → [BX-358](18_public_api_design_2026-12-24.md#bx-358) の互換性確認・beta |

| 経路 | 現行の実装と注意点 |
| --- | --- |
| MOD との境界 | 依存は `:mod` → `:core` 系。Minecraft 固有の定義・資源・設定は MOD に置く。本番の内部参照は `mod-internal-imports.txt` で追う（BX-366D で 0 行。MOD は公開の面だけを使う）。テスト・開発用の `sourceSets.demo`・`testFixtures` への依存は [BX-365H](18_public_api_design_2026-12-24.md#bx-365h) で別に追う。分割前に双方が相手のソースやビルド出力を直接読まずに組めることを確かめる |
| 公開 API の境界 | 公開の型は `api.*` と、BX-360 で移した `host.*`（`BulixEngine`・`View`・`ViewFont`・`ViewState`・`ViewLifecycleListener`〈BX-366D で文書を結ぶ・外す知らせ。`EngineSurface` が結んだ文書を 1 つ覚えて 1 度だけ外す〉・`ResourceBudget`・`ResourceUsage`・起動用の橋 `EnginePlatform`。BX-366D でホストの通信の `NetworkPolicy`・`HttpFetcher`〈実体はエンジンの取得と同じ `core.net.SafeHttpClient`〉と公式の OS のデコーダの作り手 `OfficialDecoders`。BX-361C で文書の `<script>` の口 `ScriptHost`。BX-362A でフレームの写し `FrameSnapshot`・`ViewFrames`・`ElementHandle`・`ViewElements`・`HitResult` と、`api` から移した出力の `PixelSink`・`TextureHandle`・`TextureKind`。BX-362B で入力の口 `ViewInput`・`HostInput`・`InputResult`・`FocusInfo`・`EditState`・`Invalidation` と、`api` から移した `KeyMods`・`MouseButton`〈`SurfaceClipboard` は BX-365A で `platform.window.Clipboard` へ〉。入力は `common.ViewInputPort` が DOM の `key`・`code` の名前のまま `InputRouter` へ渡し〈既定動作の判定のキーコードは `Keys#fromDom`〉、処理の結果のビットとフォーカス・押下・編集の状態は論理の側が `InputFacts` に公開する）と、BX-362B で `api.testing` から移した `testing.*`、BX-365A で開いた装置の契約の `platform.*`〈何にも依存しない 41 型。GPU の命令の層 `platform.gpu`・装置の実装の口 `GpuBackendProvider`〈文脈と面だけを作り、描画器はエンジンが作る〉・窓 `platform.window`〈窓の実装は描画先 `PresentTarget` を返し、エンジンの `common.WindowRenderer` が描画器を作る〉・動画 `platform.media`。公式のモジュールは `io.github.bulixengine.gl`・`lwjgl`・`vulkan`・`desktop` に置き、本体からエンジンの内部を参照しない〈`OfficialModulesUsePublicFacesTest`〉〉、BX-363A で開いた拡張の `extension.*`〈`Extension` をエンジンの既定〈ファクトリ〉→ ビューの順に 1 回ずつ `common.ExtensionInstaller` が入れ、1 つの `core.dom.node.HostVocabulary`〈要素・展開・利用者の層の CSS・振る舞いの表。BX-363B で空要素と構文を外した〉にしてビューの `HostServices#vocabulary()` に置く。拡張が登録したスキームの画像の解決口は `ExtensionInstaller.Installed#images` に置き、`ViewSetup#images` がビューの画像の差し込みより先に引く〈登録したスキームは他へ回さない〉。答えは `extension.HostImage`〈画素か、エンジンが復号するファイルの中身 `EncodedImage`。復号・SVG のラスタライズ・固有の大きさは `OverrideImages`。遅れて届く画像は `Invalidation#images` で画像の要素だけ組み直す。BX-366A〉。解析の前の変換は `host.DocumentTransform`〈`EngineSurface#load(source, transform)` が論理の側で `ViewSetup#transform` を 1 回掛け、失敗は `onLoadFailed`〉。振る舞いは文書ごとの `ElementReactions` がマイクロタスクの checkpoint で届ける。読み口は `host.ViewExtensions`。BX-363C の採寸と描き手はビューごとの `common.ExtensionRenderers` が `CustomElementPainter` の場面の大きさ〈`core.dom.element.HostSize`。`ReplacedInput` が箱を作るときに 1 度〉と描き手に写す。定義は描き手の目印 `core.dom.element.HostDrawer` だけを持ち、項目の組み立て〈`ControlPainter`〉が描く口 `core.paint.model.SceneDrawer` を `DrawnSceneContent` に載せ、`ItemRaster` が描くたびに呼んで画像の経路〈GPU は `Pixmap` ごとのテクスチャ〉で貼る。版は `ViewInputPort#paint` の知らせと属性の写しで進む。公式の 3D 拡張 `common.Scene3DExtension` は `ExtensionInstaller.BuiltIn` で `Scene3DElement` を定義し、`Scene3D` のサービスを `EngineSurface` に結ぶ。内部の文脈は BX-365 まで `HostServices#INTERNAL_VOCABULARY` で `scene-3d` を持つ〉、BX-362C で開いた診断の `inspect.*`〈`Inspector.of(view)` は実装のビューが持つ橋 `InspectableView` から引く。規則は `core.css.CascadeTrace` がカスケードの順に開き、段の時間はビューごとの `StageProfiler`。GPU のビューはエンジンの `common.EngineDevices` が API ごとに 1 つ開く文脈〈`platform.gpu.GpuBackendProvider#openContext`。GL は見せない根のコンテキスト、Vulkan は `VkContext` で送出・提示・待ちを `queueLock` で直列〉を分け合う面〈`openSurface`〉の上に `core.paint.gpu.GpuBackends` が描画器を作り、エンジンは子のビューの後に文脈を壊す〉、BX-361A で `api.dom`・`api.event` から移した `web.*`（71 型。BX-366B で `<canvas>` の 4 型〈`HTMLCanvasElement`・`CanvasRenderingContext2D`・`CanvasGradient`・`TextMetrics`〉を足した。画素は要素ごとの `core.box.CanvasContext2D` が持ち〈`core.dom` からは SPI `CanvasBacking.Factory`〉、箱の組み立てが確定した写し `CanvasPixels` を `ReplacedInput` に載せる。BX-366C で `<video>` の音の出口を公開の `platform.media.AudioOutput` にし〈ビューごとに `View.Builder#audio`〉、`View.Builder#videos` で画像を引かずに動画だけを再生する面〈`ImageProvider.media`〉を足した。Web IDL との対応表 `web-idl-mapping.txt` を `WebIdlMappingTest` が検査: 全メンバーが行を持つ・型の継承と mixin・規約から外れる名前の理由・試験の参照・期待値と署名〈BX-361B〉）。DOM の動作は公開 API だけを使う契約の試験（`DomTreeContractTest`・`EventContractTest`・`TaskOrderContractTest`・`CssomContractTest`・`DomValueContractTest`。内部の型を名指さないことは `WebContractTestsUsePublicApiTest`）で固定する。台帳 `public-api-migration.txt` が型ごとに面（`web`・`ui`・`host`・`extension`・`platform`・`inspect`・`testing`・`internal`）・移す段・移行先・利用例の試験を持つ（BX-359）。番人は `PublicApiMigrationTest`（未分類 0・面の依存の向き `PublicFaces#ALLOWED`・`@ApiStatus.Internal` の宣言は自分の行・済んだ段の行は面のパッケージにあり移行先が「済み」）・`PublicApiLeakTest`（署名の内部型を反射で、本体の参照をクラスファイルで）・`CoreApiBoundaryTest`・`ApiSignatureTest`。JAR は `Automatic-Module-Name`（明示のモジュールは BX-365） |

<a id="part-2"></a>

## 完了段の優先順位と結果

| 順 | 段 | 成果と完了の判定 | 状態 |
| ---: | --- | --- | --- |
| 1 | [BX-331](../ENGINE_REARCHITECTURE_PLAN.md#bx-331) | 比較条件・再現文書・測定区間を固定し、開発機で初期値を採る | 完了（2026-12-13） |
| 2 | [BX-332](../ENGINE_REARCHITECTURE_PLAN.md#bx-332) | 子断片の配置情報を親に渡す。対象の消失・重複が 0 | 完了（2026-12-13） |
| 3 | [BX-313A](../ENGINE_REARCHITECTURE_PLAN.md#bx-313a) | Top Layer の所属・順序を一元化。CSS 整数の精度を保持 | 完了（2026-12-13） |
| 4 | [BX-313H](../ENGINE_REARCHITECTURE_PLAN.md#bx-313h) | GPU 作業層の寸法別再利用・予算判定・回収を一元化 | 完了（2026-12-13） |
| 5 | [BX-333](../ENGINE_REARCHITECTURE_PLAN.md#bx-333) | Grid の dense 探索を改善し、空の auto-fit 列とグリッド線を修正 | 完了（2026-12-13） |
| 6 | [BX-334](../ENGINE_REARCHITECTURE_PLAN.md#bx-334) | 兄弟を対象にする `:has()` の無効化と候補探索を改善 | 完了（2026-12-13） |
| 7 | [BX-335](../ENGINE_REARCHITECTURE_PLAN.md#bx-335) | 前回断片との照合を共通化。順序変更時も先頭からの再探索を解消 | 完了（2026-12-13） |
| 8 | [BX-313B](../ENGINE_REARCHITECTURE_PLAN.md#bx-313b) | 経路の振り分けと計測。兄弟数に対する二次探索・二次確保を解消 | 完了（2026-12-13） |
| 9 | [BX-313C](../ENGINE_REARCHITECTURE_PLAN.md#bx-313c) | 位置・効果と描画順を分離。深い OOF、インライン、sticky の欠落を修正 | 完了（2026-12-13） |
| 10 | [BX-323A](../ENGINE_REARCHITECTURE_PLAN.md#bx-323a) | 合成と費用判定に必要な視覚値を型付きにする | 完了（2026-12-13） |
| 11 | [BX-313D](../ENGINE_REARCHITECTURE_PLAN.md#bx-313d) | 描画・ヒット・ホイールで順序とクリップの決定元を共有 | 完了（2026-12-13） |
| 12 | [BX-313I](../ENGINE_REARCHITECTURE_PLAN.md#bx-313i) | 背景効果の依存範囲を伝播し、無関係な全面再描画を解消 | 完了（2026-12-13） |
| 13 | [BX-313E](../ENGINE_REARCHITECTURE_PLAN.md#bx-313e) | CPU/GPU の保持拒否と再評価を共通化。入力の履歴による誤った拒否を解消 | 完了（2026-12-13） |
| 14 | [BX-313F](../ENGINE_REARCHITECTURE_PLAN.md#bx-313f) | スクロールを共通の保持層に移し、旧 2 型を削除 | 完了（2026-12-14） |
| 15 | [BX-313J](../ENGINE_REARCHITECTURE_PLAN.md#bx-313j) | CPU・GPU と複数ビューの資源予算、低メモリ時の回収を統合 | 完了（2026-12-14） |
| 16 | [BX-313G](../ENGINE_REARCHITECTURE_PLAN.md#bx-313g) | 重複走査を削減。CPU/GPU 別の費用モデルと座標境界を確定 | 完了（2026-12-14） |
| 17 | [BX-323C](../ENGINE_REARCHITECTURE_PLAN.md#bx-323c) | 要素定義の登録表を作り、標準とホストの要素を同じ形で登録する。描画・当たり判定・レイアウトの要素の名前の読みと、描画命令の部品の種類を 0 にする（決定 DM） | 完了（2026-12-14） |
| 18 | [BX-313K](../ENGINE_REARCHITECTURE_PLAN.md#bx-313k) | スクロール・補間・字形の描く費用（Chrome 比の draw）を内訳から削り、`scrolllive` の退行を戻す | 完了（2026-12-14） |
| 19 | [BX-336](../ENGINE_REARCHITECTURE_PLAN.md#bx-336) | 文字サイズ変更の一時確保と計算を測定し、支配的な箇所を削減 | 完了（2026-12-15） |
| 20 | [BX-349](../ENGINE_REARCHITECTURE_PLAN.md#bx-349) | hover・幅・文字の変更で解き直す要素と組み直す箱を減らす（Chrome 比の styleLayout） | 完了（2026-12-15） |
| 21 | [BX-323D](../ENGINE_REARCHITECTURE_PLAN.md#bx-323d) | 確定したフレームから DOM への参照をなくす。番号と `id` を箱で確定し、`id` だけの変更も伝える（決定 DN） | 完了（2026-12-15） |
| 22 | [BX-351](../ENGINE_REARCHITECTURE_PLAN.md#bx-351) | 公開の面の欠陥: DPR の伝播、動画の寿命と起床、文字の切り捨て、夜間の WPT 全件 | 完了（2026-12-15） |
| 24 | [BX-329](#bx-329) | 補間をビューに集約し、描画時の CSS 再解析を解消する | **完了**（2026-12-17。①〜⑦。描画の再解析 0・補間の所有者 1） |
| 25 | [BX-356](#bx-356) | 窓より長い文書の全体（ビューポート）をスクロールする。ルート・body の `overflow` をビューポートへ伝え、ホイール・キー・アンカー・`scrollTo` で動かし、`fixed` を留め `sticky` を貼る。内側のスクロールの箱と同じ保持層・当たり判定の道に乗せる | **完了**（2026-12-18。①〜⑤。中身の保持層で `page-card-grid-3000` 5.92 → 1.84 ms） |
| 26 | [BX-357](#bx-357) | 重複実装を削除・整理する。17 件の採否を記録し、統合した処理の旧定義と呼び出しを残さない | **完了**（2026-12-18。17 件を統合、うち 3 件は一部を理由つきで維持。96 組 → 80 組） |
| 27 | [BX-352](#bx-352) | CSSOM の問いが未反映の変更を確定してから答え、全体の索引を作らない（決定 DP） | **完了**（2026-12-18。表 16,000 行の `setScrollTop` と問いと 1 フレーム 17.8 → 0.066 ms） |
| 28 | [BX-353](#bx-353) | 計測の補強: 実効 DPR・画素・位置の照合、表・grid・flex の場面、低性能 PC での初回の測定 | **完了**（2026-12-18。71 場面の照合が全て一致。低性能 PC は同日に初回の測定、§4.6） |
| 29 | [BX-354](#bx-354) | flex・grid・表を塊ごとに使い回し、1 件の変更の費用を総数から切り離す（決定 DO） | **完了**（2026-12-19。16,000 件の 1 件の文字の変更は表 2.36 ms・flex 2.91 ms・grid 2.90 ms。`surface_test.html` の 6 行を締めた。低性能 PC の取り直しは実機で） |
| 30 | [BX-344](#bx-344) | 流れの外の箱の静的位置と縦書きの絶対配置（§1.1 の 重さ「高」の行・WPT 548 件） | **完了**（2026-12-19。WPT 段 1 +302・段 2 +6・後退 0。縦書きの abs-pos 207 / 283） |
| 独立 | [BX-337](#views) | ビューごとの資源と寿命を分離。BX-321 と独立して先行可能。BX-251 の前提 | 完了（2026-12-13） |
| 独立 | [BX-338](#bx-338) | 静止時の起床、タイマー、入力滞留を改善。BX-337 と独立して先行可能。BX-251 の前提 | 完了（2026-12-14） |
| 独立 | [BX-339](#bx-339) | core と MOD が互いのファイルを読む結合を断ち、MOD が使う core の内部の型を減らすだけの台帳にする | 完了（2026-12-13） |
| 独立 | [BX-340](#bx-340) | Minecraft 固有の要素・CSS・書体・名前空間・設定を MOD へ移す。CSS は MOD が渡す利用者のスタイルシート。前提は BX-339 | 完了（2026-12-13） |
| 独立 | [BX-341](#bx-341) | Bulix への改名と成果物の構成。BX-321 を待たず、短く並行作業を止めて 1 組のコミットで行う。前提は BX-340 | **完了**（2026-12-19。エンジンの旧名 0・公開署名は改名だけ・WPT の増減 0） |
| 独立 | [BX-359](18_public_api_design_2026-12-24.md#bx-359) | 公開範囲・依存方向・旧 API の移行先を固定する。全公開署名と MOD 台帳に移行先か廃止理由がある | **完了**（2026-12-19。公開の型 184・台帳 154 行・MOD 101 行の未分類 0。台帳の試験で `mouseleave` の欠落を見つけて直した） |
| 独立 | [BX-360](18_public_api_design_2026-12-24.md#bx-360) | Engine・View の所有権と実行順を分ける。2 面の分離、再読込・終了、呼び手とワーカーの両方式が一致 | **完了**（2026-12-19。`api` の 8 型を `host` へ。2 つのビューの分離・再読込・終了・呼び手とワーカーの順と時刻の一致・終了後の通知 0・二重解放 0。再読込で前の文書の `@font-face` が残る欠陥を直した。GPU の装置の共有は BX-362、MOD の 7 行は BX-365） |
| 独立 | [BX-361A](18_public_api_design_2026-12-24.md#bx-361a) | Web IDL と Java の対応、Window・DOM・CSSOM の型階層を固定する。対応表の未検査行と Web 型上のホスト専用操作が 0 | **完了**（2026-12-20。`api.dom`・`api.event` を `web` の 71 型へ。対応表 657 行の未検査 0・ホスト専用 0。試験で見つけた 9 件〈イベントの型の大文字小文字・`tagName`・`wheel` の向き・`code`・`toggleAttribute`・`outerHTML`・`title`・`select` の値・`reset` の既定〉を直した。MOD の 16 行は BX-362・BX-363・BX-365 へ） |
| 独立 | [BX-361B](18_public_api_design_2026-12-24.md#bx-361b) | 公開 Java API で同一性、コレクションの更新、例外、イベント・非同期の順序、変更直後の位置を検証する | **完了**（2026-12-20。契約の試験 5 つを公開 API だけで〈番人 `WebContractTestsUsePublicApiTest`〉、対応表の期待値 584 行を署名と照合。`queueMicrotask` と文書ごとのマイクロタスクの列を足し、変更の通知をタスクの終わりへ。見つけた 7 件〈複製の `ownerDocument`・タイマーの順と取り消し・rAF の取り消しと順・配送の途中で外したリスナー・通知の遅れ・`attributeFilter` の型〉を直した） |
| 独立 | [BX-361C](18_public_api_design_2026-12-24.md#bx-361c) | テスト専用の GraalJS から公開 API を呼び、同期 DOM・非同期・CSSOM・動的 reftest の原文を実行する。4 区分の必須例が全て合格 | **完了**（2026-12-20。公開の口 `host.ScriptHost`〈解析を `</script>` で止める・`defer`・`DOMContentLoaded`/`load`・実行系のジョブの列とマイクロタスクの 1 本の列〉と `:core:wptJsSmoke`。5 本・4 区分でサブテスト 25 PASS・画像 1 一致・欠落と未実行 0、JS なしの対照は全て不合格。`getComputedStyle` が生きた宣言でない欠陥を直した） |
| 独立 | [BX-361D](18_public_api_design_2026-12-24.md#bx-361d) | 一般的な属性（`title` のツールチップ・`accesskey`・`autofocus`・`dir="auto"`・IME のヒント）と `HTMLElement` のプロパティ、後から足した `<style>`・`<link>` と `document.styleSheets`。alpha と MOD の切り出しの前 | **完了**（2026-12-20。`web` に 4 型〈`HTMLStyleElement`・`HTMLLinkElement`・`HTMLDialogElement`・`StyleSheetList`〉、`host` に 2 型〈`TextInputHints`・`Tooltip`〉。持ち主のシートを文書の `DocumentSheets` が集め、読み込みと木の変化を 1 本の経路にした。契約の試験 2 つ〈21〉、JS の固定例に `StyleSheetList.html` を足し 6 / 6、WPT 段 1 は +6・後退 0。`lang` の書体は BX-361H へ分けた） |
| 独立 | [BX-361E](18_public_api_design_2026-12-24.md#bx-361e) | `contenteditable`（`true`・`plaintext-only`）。DOM の上のキャレット・選択・編集・IME・`beforeinput`/`input`・取り消し・平文の貼り付け。Chrome で取った操作ごとの DOM と一致 | **完了**（2026-12-20。`web` に 2 型〈`AbstractRange`・`StaticRange`〉と `getTargetRanges`・`contentEditable`・`isContentEditable`、`EditState` に前後の平文。判定は `EditableDom` の 1 か所、編集は入力欄と同じ `TextEditController`〈点滅 530 ms は注入した時計・取り消し 100 件〉。Chrome 159 で取った 27 場面 × 2 モードの 54 行が DOM・選択・イベントの列で一致、キャレットの画素のゴールデン 6 つは人が確かめた。WPT 段 1 は後退 0） |
| 独立 | [BX-361F](18_public_api_design_2026-12-24.md#bx-361f) | ビューの中のドラッグ＆ドロップ（`draggable`・`DragEvent` の列・`DataTransfer`・ドラッグの像・編集との連携） | **完了**（2026-12-20。`web` の 11 型・`HTMLElement#draggable`・`ViewInput#drag()`。4 px の閾値・`pointercancel`・注入した時計の 350 ms の `drag`・保管の 3 段階と配送後の切断・効果とカーソル・`dragend`。ドラッグの像は始まりに 1 度だけ画素にし毎フレームは重ね描きの 1 項目。契約の試験 11・Chrome/159 の 26 行と一致〈`new DataTransfer()` の `effectAllowed` は仕様どおりで Chrome と違う〉・見本 `core/demo` の 5 枚のゴールデン・WPT JS 1 本。Antigravity〈Orchestrator Neon〉が BX-365C と並行に別の作業木で実装し、統合後に `:mod:test`・GameTest・`ci-linux -Full` を回した。残り: 見本の画素は Windows だけ・MOD 独自のドラッグとの重なり〈BX-365D〉。OS との間は BX-361G） |
| 独立 | [BX-361G](18_public_api_design_2026-12-24.md#bx-361g) | OS との間のドラッグ＆ドロップ（Win32・Wayland は両方向、GLFW は受けるだけ）。BX-365A の窓の契約の後 | **完了**（2026-12-21。Antigravity が BX-365D と並行して実施。`platform.window` の 3 型〈`DragData`・`DragFile`・`DropEffect`〉と窓の口・`HostInput` のドラッグの 5 つ・`ViewInput#setExternalDragHandler`。保護の段階では中身を読まない。Win32 は OLE、Wayland は `wl_data_device`、GLFW は受けるだけ。ゲームの中では MOD の試験用サイト `enderframelib:blocks_test`〈開発の起動だけ。[手順](../../../mod/docs/TEST_SPEC_DRAG_DROP.md)〉で画面と世界の面のドラッグを手で確かめた。Wayland の実機と OS からの実のドロップ操作は未実行） |
| 独立 | [BX-361H](18_public_api_design_2026-12-24.md#bx-361h) | 要素の言語（`lang`・`xml:lang`。無ければ文書の既定）を書体の選択（総称ファミリの候補・代替）と字形（OpenType の `locl`）へ渡す。採寸・描画・ラスタで同じ書体を引く | **実装・自動試験済み**（2026-12-21。Antigravity が BX-365F と並行して実施。要素の言語を算出スタイルの内部の値〈CSS のプロパティにしない〉として継承し、書体の解決の鍵を〈ファミリ・言語〉にして採寸・描画・ラスタ・縦書き・`ch` 単位・入力欄の重ね描きで同じ書体を引く。総称ファミリの候補・代替と OpenType の `locl` が言語で替わる。`xml:lang` の変更で子孫の `:lang()` が再スタイルされない穴を直した。統合で BX-365F のホストの書体の解決へ言語を通した。WPT の走らせ手の既定の言語を英語にして段 1 は +148。[統合確認](#mod-progress) を別に追う） |
| 独立 | [BX-362A](18_public_api_design_2026-12-24.md#bx-362a) | フレームの写し・要素のハンドル・論理と描画を分けた駆動を公開する。補間中の表示位置とヒット先・画素が一致し、未描画・破棄したフレーム・再読込・DPR・ワーカー停止中の即時判定を確かめる | **完了**（2026-12-20。`FrameSnapshot`・`ViewFrames`・`ElementHandle`・`ViewElements`・`HitResult` と `stepLogic`・`render`。`isPointerOverUi` を消し、出力の 3 型を `host` へ。MOD の BX-362A の 14 行は BX-365 へ） |
| 独立 | [BX-362B](18_public_api_design_2026-12-24.md#bx-362b) | 入力・編集の状態・フレームの要求を公開する。入力の即時判定と処理結果が区別でき、IME と押下中の切断を確かめる。`api.testing` を `testing` へ | **完了**（2026-12-20。`view.input()` の `dispatch`・`InputResult`・`FocusInfo`・`EditState`・`pointerCapture`、`HitResult` の対話の種別、`requestFrame`・`invalidate()`・`untilNextFrameMs`。View の入力の 13 の口と `needsFrame` を消した。MOD の BX-362B の 12 行は BX-365 へ） |
| 独立 | [BX-362C](18_public_api_design_2026-12-24.md#bx-362c) | `Inspector.of(view)` とビューの間の GPU の装置の共有。診断を切った状態で走査・起床が増えない | **完了**（2026-12-20。`inspect` の 9 型〈うち橋 1〉、`core.css.CascadeTrace`、ビューごとの `StageProfiler`〈static の 4 欄を消した〉、`EngineDevices`〈GL は見せない根のコンテキスト、Vulkan は `VkContext` とキューの鍵〉。MOD の BX-362C の 4 行は BX-365 へ） |
| 独立 | [BX-363A](18_public_api_design_2026-12-24.md#bx-363a) | 拡張の明示の登録と寿命。拡張なしの標準の動作、2 つのビューの分離、同名の重なり、振る舞いの接続・属性・切断・付け直し | **完了**（2026-12-20。`extension` の 12 型と `host.ViewExtensions`、`ExtensionInstaller`・`HostVocabulary`・`ElementReactions`。`api.spi` の 4 型・`ApiSpiBridge`・`HostElementProvider` と `ServiceLoader` の表 3 つ・`VoidElements` の `static volatile` を消した。MOD は `McHostElements.installGlobal()` で明示して入れる） |
| 独立 | [BX-363B](18_public_api_design_2026-12-24.md#bx-363b) | `view.load(source, transform)` と `ctx.resources()`。`api.ImageSource`・`api.SurfaceImage` を `extension` へ。通常の解析から独自の空要素・属性の別名・Markdown のタグを外す | **完了**（2026-12-20。`host.DocumentTransform`・`View#load(source, transform)`・`onLoadFailed`、`extension.ExtensionResources`。`HostSyntax`・`<include>` と Markdown の下ごしらえ・独自の空要素を消した。登録の無いスキームが手元のファイルを読む穴を塞いだ。costGate の `open` の確保 −1.3〜−11.5%） |
| 独立 | [BX-363C](18_public_api_design_2026-12-24.md#bx-363c) | 置換要素の採寸と描画（`HostDrawSlot`）・公式の 3D 拡張。外部画像の更新、角丸＋半透明＋変形の下の描画と当たり、閉じたときの GPU 資源の回収 | **完了**（2026-12-20。`extension` の 5 型と `extension.scene3d.Scene3D`・`host.OfficialExtensions`、`api.scene3d` の 2 型を拡張へ。`View#scene3d` と標準の要素の `scene-3d` を消した。同じ大きさの 20 回の更新でテクスチャの作成 0・閉じれば 0 枚。場面の中身が padding へ広がる欠陥を直した。MOD の BX-363C の 16 行は BX-365 へ、3 行は消えた） |
| 独立 | [BX-364A](18_public_api_design_2026-12-24.md#bx-364a) | Signals・Java UI・Mount の寿命を公開面 `ui` だけで組む。別名と旧系統を撤去し、100 回の切替・同じ親への再描画・削除と再挿入・文書交換で購読と保持量が増えない | **完了**（2026-12-20。`ui` の 10 型。旧 `api.ui` の 10 型と別名を消した。100 回の切替で購読数と Mount の持ち物が 1 回目と同じ・1 回の変更で計算し直し 1 回・最初のページは GC で回収。MOD の 6 の 3 行は BX-365 へ） |
| 独立 | [BX-364B](18_public_api_design_2026-12-24.md#bx-364b) | 型付き CSS を `PropertySpec` からプロパティごとの型で生成し、`Token`・`Theme`・`Modifier`・`StyleClass` と 6 段の継承を撤去する。型付き・文字列・外部シートで同じ算出値、診断 | **完了**（2026-12-20。`ui.css` の 13 型。`api.ui.style` の 11 型を消した。`Css` は継承の無い生成物 485 行、揃えと線の列挙を文法で絞った 8 つの列挙、長さの許容値。3 通りで 14 のプロパティの算出値が一致、診断 7 種類、デモの 55 クラスで 0 件。border の辺の style が `auto` を受ける欠陥を直し、WPT の解析 +4） |

<a id="part-3"></a>

## 公開 API と MOD の移行状況

<a id="mod-progress"></a>

#### 公開 API と MOD 分離の進捗

実装・自動試験・統合確認を分けて記録する。各段の「済み」はその欄の範囲。ゲーム内の操作は環境・候補の版・確認した画面と結果を残し、未実行は合格に含めない。

| 段 | 実装 | 自動試験 | 統合・実機で確認すること |
| --- | --- | --- | --- |
| [BX-361H](18_public_api_design_2026-12-24.md#bx-361h) 要素の言語 | 済み | 書体・画素・動的変更・性能は済み | [§4.3](../ENGINE_REARCHITECTURE_PLAN.md#wpt-gates) の言語条件と合格一覧で Linux CI の差分を確認 |
| [BX-365A](18_public_api_design_2026-12-24.md#bx-365a)・[BX-365B](18_public_api_design_2026-12-24.md#bx-365b) 装置・画面の契約 | 済み | 公式 4 モジュールの本番内部参照 0、画面の契約を確認 | BX-367 で配布した JAR から装置を発見・起動 |
| [BX-365C](18_public_api_design_2026-12-24.md#bx-365c) 画面を `View` へ | 済み（台帳 99 → 67） | 済み | GUI・品物・デスクトップ・世界の面・HUD は確認済み。IME、コンテナ、ゴーストアイテムが残る |
| [BX-365D](18_public_api_design_2026-12-24.md#bx-365d) 束縛・操作 | 済み（67 → 60） | 済み | ツールチップ、`onWebDrop`、HUD の変数は未実行 |
| [BX-365E](18_public_api_design_2026-12-24.md#bx-365e) 文書・サーバー DOM | 済み（60 → 43） | 済み | 再同期、テンプレート、データパックの頁は未実行 |
| [BX-365F](18_public_api_design_2026-12-24.md#bx-365f) 書体・Minecraft 描画 | 済み（43 → 32） | 済み | 書体、品物、頭、`mc-entity`、`mc-scene` の描画・回転は移行後未実行 |
| [BX-366](18_public_api_design_2026-12-24.md#bx-366) 本番依存 | BX-366A 画像・SVG は済み（32 → 27）。BX-366B Canvas・書体は済み（27 → 21 行・16 → 14 ファイル。標準の `<canvas>` をエンジンが持ち、MOD の `Canvas2DContext` は公開の 2D の文脈へ描く仕事を渡すだけ）。BX-366C 動画は済み（21 → 12 行・14 → 9 ファイル。再生はエンジンの標準の `<video>`、MOD は復号の口と OpenAL の出口だけ）。BX-366D 通信・時計・文書の寿命は済み（12 → 0 行・9 → 0 ファイル。文書の寿命は公開の寿命の知らせ、通信は `NetworkPolicy`・`HttpFetcher`、OS のデコーダは `OfficialDecoders#osVideo`、書体は `preloadSystemFonts`・`ResourceBudget#trim`。橋 `HostedViews` を消した） | BX-366 の 1〜4 は済み（BX-366C: 公開 API だけの契約 6〈音の出口・消音・一時停止・文書の交換・画像を引かない面・遠くの GIF〉、MOD 4。変異 3 つで落ちる。BX-366D: 公開 API だけの契約 13〈文書の寿命 4・取得の口 6・OS のデコーダ 3〉、書体の trim 1、MOD の時計で yt-dlp の答えの寿命 1） | 資源パックの PNG・SVG、`http(s)` の画像の到着、流体・効果のアイコンは未実行。キャンバスは画面の上の補助関数の描画・文書の切り替えで消えること・画面を閉じた後の解放、動画は画面・手・ブロックの画面とスピーカーの音の位置、外部メディアの設定、YouTube、画面の外から戻ったときの音のずれが未実行 |
| [BX-365H](18_public_api_design_2026-12-24.md#bx-365h) テスト・開発環境 | 済み（Antigravity が実施し取り込んだ。テストの内部参照 44 → 3 ファイル・devTest 1 → 0、`testFixtures`・`sourceSets.demo` への依存 0。残った 3 ファイルは BX-366D で MOD 本体の口を公開の型にして 0） | 内部参照の台帳 `mod-test-internal-imports.txt` を番人が検査（ソースとクラスファイル）、配布 JAR への見本の混入を `verifyModJarServices` が検査 | MOD 単独で試験と開発用サンプルを実行（エンジンのチェックアウトが見えない作業ディレクトリでの実行は BX-367 の候補で確かめる） |
| [BX-365G](18_public_api_design_2026-12-24.md#bx-365g) fastutil 撤去 | 済み（2026-12-21）。補間の公開した表は詰めた列の二分探索・下書きは `IntKeyedTable`、カラー字形は `LongKeyedCache`、CPU の 3D 描画は 1 本の `int[]`。JDK の表は hover の確保が +7.5 KB/フレームで採らなかった | 済み（3D の画素が同じ・確保とフレームの時間を HEAD と交互 A/B・番人 `PortabilityRatchetTest#bulixDoesNotDependOnFastutil`。全件・costGate・memgate 緑） | Bulix 単独の `jdeps` の参照 0・POM の依存 0・依存込み 5.26 MiB・4 つの JAR だけで DOM・Signals・クリック・再描画は確認済み。BX-367 で候補に対して再確認 |
| [BX-365I](18_public_api_design_2026-12-24.md#bx-365i) 対話型デスクトップアプリの起動 | 済み（2026-12-21）。`View.Builder#openWindow(Consumer<? super View>)`。窓用の `EngineSurface`（自分の描画器なし）の中身を既存の窓の回しに貸す。旧い `EnginePlatform#openWindow(String,int,int)`・`StandaloneViewer.show` は削除 | 済み（`ViewWindowTest` 10: 初回の画素・画像・翻訳・拡張の書体・クリック・リサイズ・文書交換・例外・閉じた後の通知 0・再起動・拒否・見本 2 つ。`View#post` の検査例外の不具合を修正。全件・costGate・memgate 緑） | Win32（Java 25）の実際の窓で、初期化が初回表示に出る・押すたびに ON と OFF が替わる・閉じると戻るを確認。GLFW（Java 21）と候補の JAR からの起動は BX-367 |
| [BX-367](18_public_api_design_2026-12-24.md#bx-367) 配布候補 | 未着手（BX-366・BX-365H の後。BX-365G・BX-365I は済み） | JPMS、外部利用例、候補を使う MOD 全件、BX-361C、Linux CI | BX-365G の依存検査、BX-365I の窓、BX-365C〜BX-366 のゲーム内操作を同じ候補で確認し、分割可否を判定 |

- **alpha 前**　BX-341 の改名後、BX-359・BX-360 で公開範囲と所有権、[BX-361A〜BX-361C](18_public_api_design_2026-12-24.md#bx-361) で Web API と WPT 原文による検証、BX-361D〜BX-361H で一般的な属性・編集・ドラッグ＆ドロップ・要素の言語、BX-362・BX-363 で入力・描画・拡張、BX-364・BX-365 で Java UI と全利用者の移行を済ませる。BX-365 でローカルの配布候補に対して BX-361C を再実行する。BX-367 の合格後に [BX-342](../ENGINE_REARCHITECTURE_PLAN.md#bx-342) で分割し、独立 CI と jarJar の検証を終えてから BX-251 で公開する。
- **済み**　[BX-359](18_public_api_design_2026-12-24.md#bx-359)（2026-12-19）: 公開の面と依存の向き、公開の型と MOD の内部参照の全行の移行先・段・利用例の試験を台帳にし、番人で固定した。明示の JPMS は BX-365 へ回した。[実装・検証記録](12_implementation_notes_2026-12-17.md#bx-359)。[BX-360](18_public_api_design_2026-12-24.md#bx-360)（2026-12-19）・[BX-361A](18_public_api_design_2026-12-24.md#bx-361a)（2026-12-20。[記録](12_implementation_notes_2026-12-17.md#bx-361a)）・[BX-361B](18_public_api_design_2026-12-24.md#bx-361b)（2026-12-20。[記録](12_implementation_notes_2026-12-17.md#bx-361b)）
- **alpha 後**　BX-358 で配布版に対する互換性を確認して beta を出す。旧 BX-262 ①〜⑦ の引継ぎ先は [対応表](18_public_api_design_2026-12-24.md#legacy)。⑧ は BX-289、⑨ は BX-337、⑩ は完了済み。既存の成果を再実装しない。

<a id="part-4"></a>

## BX-345 の実装済み部分

**済んだ段（2026-12-19）**　原因・直した境界・試験は [記録 12](12_implementation_notes_2026-12-17.md#bx-345)。

| 段 | 直したこと（境界） | WPT 段 1 |
| --- | --- | ---: |
| ① | `::first-letter` を描く（`FirstLetterBoxes` が流れで最初の文字を文字の箱と残りに分ける。浮かせた頭文字も組む） | +340（段 2 +1） |
| ② | 行分割クラスを LineBreak.txt から生成した全表で引き、`line-break` を足す | +168 |
| ③ | 要素の境目をまたぐ割れない並びを一緒に次の行へ送る（`LineContinuation`） | +25（段 2 +1） |
| ④ | 行末にぶら下がる空白を揃えの幅から外す | +11 |
| ⑤ | `break-spaces` の割れる所を空白の後ろだけにする | +13 |
| ⑥ | 行の高さ 0 の行の字形を描く | +34 |
| ⑦ | 入らない行を始めに揃えて終わりの側へはみ出させ、表の幅がキャプションの最小内容幅を下回らない | +9（段 2 −1） |
| ⑧ | カウンタの実体と範囲を CSS Lists 3 に合わせ、`armenian`・`georgian` を足す | +28 |
| ⑨ | 生成内容の文字列のエスケープを字句の読み手で解き、マーカーに `text-align` を継がせない | +23 |
| ⑩ | 外側のマーカーを rtl の項目では右外に置く | +4 |
| ⑪ | 引用符の深さを文書順に数え、生成内容の `url()` の画像を描く | +13 |
| ⑫ | 両端揃えで `&nbsp;` を語の区切りに数え、WPT の判定器が参照の輪を断つ | +100 |
| ⑬ | 保った空白の行の端（文字の頭の空白・U+3000 のぶら下がり・rtl・段落をまたぐ上書き・溢れ） | +38 |
| ⑭ | 行の無い項目はマーカーの行を高さとベースラインにし、空のインライン要素の line-height・bottom の高い箱・`::first-line` の支柱を直す | +12 |
| ⑮ | 相対位置のインラインのずれを中のブロック・float にも掛け、スクロールコンテナの子は最後のベースラインを下の margin の縁にする | +9 |
| ⑯ | 外側のマーカーを描画の子の並びの先頭に置き、UA の `::marker` の値は作者の宣言が無いときだけ足す | +4 |
| ⑰ | ZW・WJ・ZWJ・BOM を箱の中身に残し、要素の境目の機会を共通の祖先の `white-space` で決め（`LineBoundary`）、SA を字のまとまりの間で割り、`word-wrap` を別名に足し、タブの間隔と保った空白の片に `word-spacing` を入れる | +43 |

<a id="part-5"></a>

## 配置・補間・測定・配布の実装記録

<a id="bx-344"></a>

#### BX-344　流れの外の箱の静的位置と縦書きの絶対配置

- **系統（548 件）**　css-writing-modes の abs-pos-non-replaced-vlr / vrl 224・-icb- 28、CSS2/positioning（absolute-replaced-width / height 36・absolute-non-replaced-width 10 ほか）、css-align/abspos、css-grid/abspos、css-flexbox/abspos、css-position（行の中の箱 11・static-position 9）。
- **完了（2026-12-19）**　縦書きの系統の多くは静的位置の誤りでなく、UA の余白が物理のプロパティだったことと、宣言した `height:auto` を inset の間に伸ばさなかったことだった。静的位置を行の揃え・float を避けた端・文字の後ろ・rtl で決め（`LineOof`・`OutOfFlow.Pending#at`）、`height:auto` を伸ばし、UA の余白を論理プロパティにした。WPT 段 1 +302（css-writing-modes +241）・段 2 +6・後退 0。[記録](12_implementation_notes_2026-12-17.md#bx-344)
- **残り（原因つきで回す）**　縦書きの abs-pos は 76 件が残る: `-icb-` 24 件は `<object>` で HTML の文書を埋め込む（未実装の要素。機能計画）、ルートが vertical-rl の約 25 件は初期の包含ブロックが横書きのまま（ルートの書字方向をビューポートへ伝え、スクロールの原点を右にする。[BX-346](../ENGINE_REARCHITECTURE_PLAN.md#bx-346) の書字方向の伝播）、`orthogonal-root-resize-icb` 7 件はリサイズの後の直交するルート。css-align/abspos（`justify-self`・`align-self` を inset のある箱に効かせる）と flex・grid の静的位置の揃え（`flex-abspos-staticpos-align-self` ほか）は [BX-347](../ENGINE_REARCHITECTURE_PLAN.md#bx-347)。`OutOfFlow.layout` の rtl は包含ブロックでなく箱の `direction` で判断する近似が残る。

<a id="bx-352"></a>

#### BX-352　変更の直後の位置の問い

[§1.8](../ENGINE_REARCHITECTURE_PLAN.md#structure-audit) の CSSOM の 2 件を直す（決定 DP）。

1. **確定してから答える**　論理のスレッドの上の問いは、台帳に変更があれば再スタイルとレイアウトを済ませてから答える。フレームの初めと同じ 1 本の経路を使い、問いのための別の経路を作らない。補間の開始・観測者への知らせ・確定（`commitFrame`）はフレームに残し、2 度起こさない。シーンまで組むか断片から答えるかは、初めにスパイクで決める。
2. **変更が無ければ仕事をしない**　続けて読む問いで再スタイル・レイアウトが 0。ほかのスレッドからの問いは、今までどおり確定したフレームから答える。
3. **道で引く**　要素 1 件の位置は `SceneQuery.locate` と同じく親からの道で求め、全層の索引 `BoxLayoutQuery#index` を消す。段組などで 1 つの要素が複数の断片になる場合も同じ答えにする。

**完了条件**　ハンドラ・タイマー・仕事の中で、変更・追加・削除・スクロールの直後の値が次のフレームの後の値と一致する（`offset*`・`scroll*`・`offsetParent`・変形・段組を含む）。読みと書きを交互に並べても全組みと一致する（`FrameOracle`）。`setScrollTop`・`getBoundingClientRect` の 1 件の費用と確保が、行の総数に比例しない。

**到達点（2026-12-18。完了）**　論理のスレッドの問いはフレームと同じ 1 本の経路でシーンまで組んでから答え（`EngineView#buildPending`）、変更が無ければ組まず、要素の位置は道で引く（全層の索引を消した）。16,000 行の表の `setScrollTop`・`getBoundingClientRect`・1 フレームは 17.77 → **0.066 ms**・9.57 MB → **2.6 KB**（交互 A/B）。試験は `CssomAfterChangeTest`。[実装の記録](12_implementation_notes_2026-12-17.md#bx-352)

<a id="bx-354"></a>

#### BX-354　flex・grid・表を塊ごとに使い回す

[§1.8](../ENGINE_REARCHITECTURE_PLAN.md#structure-audit) の増分の費用を直す（決定 DO）。ブロックの流れの `BoxChunk`・`FlowChunk ==` と同じ仕組みに載せ、整形ごとの新しいキャッシュや使い回せるかの述語を足さない（§5 の 2・3）。

1. **塊の境界**　表は行、折り返す flex は行、grid は行の帯、折り返さない flex は項目の連なり。`rowspan`・複数の行にまたがる項目は境界をまたがせない。境界と鍵を §2.3 に書いてから実装する。
2. **全体の結果を分ける**　列の幅・行の高さ・伸縮・揃えの結果を不変の値にし、塊の入力にする。塊ごとの寄与（列ごとの最小・最大、伸縮の基準の和）は塊の箱が同じなら前の値を使い、全体ではその足し合わせだけを行う。結果が変わらなければ他の塊の断片をそのまま使う。位置だけがずれる塊は、置く位置だけを替える。
3. **描画**　`SceneEmitter` は断片の塊を鍵にシーンの塊を使い回し、見える範囲の塊だけを組む（今は flex・grid・表の塊に鍵が無く、窓も効かない）。表の行・列の背景（`TablePartBackground`）も見える行だけをたどる。
4. 列の幅が変わる、`border-collapse` の隣の枠が変わるなど、全体に効く変更は従来どおり全てを組み直す。表の差が最も大きいので表から始める。時間の目標は内訳を測って決める。
5. **補間する寸法**　`surface_test.html` の進み具合の帯（`@keyframes` で `width` を動かす flex の項目。BX-329 ⑦ で読み込み時に始まるようになった）は、1 本の補間で flex の列を毎フレーム組み直し、レイアウト 78 KB・描画の木 37 KB/フレームを確保する（`costGate` の `surface_test.html` の 6 行。2026-12-17 の基準はこの費用を含む）。塊の使い回しで動いた項目の塊だけを組み、終えたら 6 行を締める。

**完了条件**　1,000・4,000・16,000 件の表・grid・flex で、1 件の文字の変更と hover のときに組み直す箱・断片・シーンの層の数と確保量が総数に比例しない。件数の番人と `costGate` の行を足し、変異で落ちることを確かめる。挿入・削除・並べ替え・`rowspan`・`border-collapse`・幅の変更・書字方向で `FrameOracle` と一致する。`memoryAndLatencyGate` の保持ヒープの上限内。WPT の後退 0。

**到達点（2026-12-19。完了）**　表は行の帯の要約（`TableBand`）、flex は箱の塊ごとの項目の要約（`FlexRun`）と行の区画（`FlexSegment`）、grid は塊ごとの要約・配置・列の寄与（`GridRun`・`GridPlaced`・`GridCols`）を鍵で使い回し、窓の外の塊は組まない。560px の容器の 16,000 件で 1 件の文字の変更の 1 フレームは、表 55.9 → 2.36 ms・縦の flex 9.72 → 2.91 ms・折り返す flex 9.20 → 2.63 ms・4 列の grid 16.3 → 2.90 ms（交互 3 回の中央値）。補間する幅（`surface_test.html`）は高さの確定した column の項目を 1 度だけ組み（`FlexLines#columnBase`）、レイアウトの確保 77 → 38 KB/フレーム。低性能 PC の取り直しは実機で行う。[実装の記録](12_implementation_notes_2026-12-17.md#bx-354)

<a id="bx-356"></a>

#### BX-356　文書の全体（ビューポート）をスクロールする

2026-12-17 に見本 `runSvgImage` で見つけた。窓より長い文書は、`html { overflow: auto }` を書いてもホイールで動かない。スクロールするのは `overflow: auto | scroll` の箱だけで、見本は窓を覆う箱（`.scroller`）を置いて避けている。ふつうの HTML をそのまま読むと必ずぶつかる。仕様は CSS Overflow 3 §3.3（ルート、無ければ body の `overflow` をビューポートへ伝える）と CSSOM View（`scrollingElement`・ビューポートのスクロールの口と `scroll` イベント）。

1. **ビューポートをスクロールの箱にする**　ルートまたは body の `overflow` をビューポートへ伝え（`visible` は `auto` として扱う）、伝えた要素自身はスクロールしない。根の箱のはみ出す範囲をビューポートのスクロールの範囲にする。スクロール量は `ScrollState` にビューポートの 1 項目として持ち、内側の箱と同じ保持層（BX-313F）と描画・当たり判定・ホイールの順（BX-313D）に載せる。ビューポートだけの経路を横に置かない（§5 の 7）。
2. **位置**　`position: fixed` はビューポートに留め、`sticky` はビューポートを最も近いスクロールの祖先として扱う。キャンバスの背景はスクロールに従う。
3. **口と入力**　`document.scrollingElement`、根の要素の `scrollTop`・`scrollTo`、窓のスクロールの口（Web API の名前の `scrollX`・`scrollY`・`scrollTo`・`scrollBy`）、`scroll` イベントを出す。アンカーへの移動・`scrollIntoView`・キー（PageUp/PageDown・Space・Home/End・矢印）もビューポートを動かす。スクロールバーの描画とつまみの操作は内側の箱と同じ部品を使う。
4. **費用**　スクロールの 1 フレームは保持層の平行移動で、文書の大きさに比例しない（決定 Y）。
5. 見本の `.scroller` のうち、避けるためだけに置いたもの（`runSvgImage`）を外す。

**完了条件**　窓より長い文書がホイール・キー・アンカー・`scrollTo` で動き、`fixed` が留まり `sticky` が貼り付く。これを `FrameOracle` と CPU・GL・Vulkan の画素の一致で確かめる。`costGate` と `ab-inc-vs-full` に文書全体のスクロールの行を足し、内側の箱のスクロールと同じ桁にする（目標の値は内訳を測って決める）。WPT の css-overflow のビューポートへの伝播・cssom-view のスクロールの系統は後退 0 とし、合格の増分を §4.3 に書く。

**到達点（①〜⑤ 2026-12-18。完了）**　ルートか body の `overflow` をビューポートへ伝え、根の箱をビューポートの大きさのスクロールコンテナにした。スクロール量・描画・当たり判定・ホイール・キー・スクロールバーは内側の箱と同じ部品を通り（ビューポートだけの経路は無い）、`fixed` は留まり `sticky` は貼り付く。中身は内側の箱と同じ保持層（`ViewportContent#eligible` が値で決める）で、`page-card-grid-3000` は 5.92 → **1.84 ms**。試験は `ViewportScrollTest`・`ScrollLayerParityTest`・`GlViewportScrollTest`・`VkViewportScrollTest`。[実装の記録](12_implementation_notes_2026-12-17.md#bx-356)

**④ の制限**　軽い頁は遅くなった: `page-list-8000` は 0.23 → 0.63 ms（描く段 0.16 → 0.49 ms）。層が動くと、根の段（キャンバスの背景）を画面の全部で消して描き直し、その上に層を重ねるため（内側の箱の `large-list-8000` の 1.1 ms と同じ床。上限 0.63 は保つ）。不透明な層が画面を覆う所の根の段を描かない（Chrome の遮蔽の判定）のは後の段で扱う。**既知の制限**　変形した箱ははみ出す範囲に入らない（ビューポートも内側の箱と同じ）。窓の帯の外から変形で入ってくる絵は、帯に入るまで描かない（`MotionCullingTest`）。

<a id="bx-329"></a>

#### BX-329　補間の所有者をビューごとに一つにする

**実装済み（①〜⑦。2026-12-17 に完了）**　遷移の始動を `TransitionStarts` に集約し、論理と描画の 7 つの差をテストで固定した。変形は関数ごとに補間し、当たり判定は描いた時刻の変形を使う。影は種類ごとの長さの数・省いた色・`calc()` を、`inset()` は片側の `round` を補間する。`@starting-style` は疑似要素にも効き、閉じた `details` の子は補間を始めない。継ぐ値は親の遷移を除いた値で比べ、`currentcolor` を使う値は動いている文字色で解く。キーフレームの段の値と緩急は規則・スタイルを読むときに 1 度だけ型付きで読み、描画命令の遷移の文字列の欄を外した（描画の `css-parse`・`css-helper` は 0）。論理の側の補間は書き手 `StyleAnimator` がフレームの変更を下書きに積み、確定で不変の表 `MotionTable`（端は型付きの `MotionValue`）として公開する。文書から外した要素の補間は捨てる。描画の側のチャネルの曲線も同じ書き手が同じ始動の時点に作って同じ表に載せ、補間の所有者は 1 つ（⑦）。[実装・検証記録](12_implementation_notes_2026-12-17.md#bx-329)・[③④ の記録](12_implementation_notes_2026-12-17.md#bx-329-3-4)・[⑦ の記録](12_implementation_notes_2026-12-17.md#bx-329-7)

**③　複合値と補間表**

1. **（実装済み。`MotionTableTest`）** `StyleAnimator` に残る可変の表から、ビュー単位で不変の補間表を公開する。要素・疑似要素、プロパティ、両端の型付き値、開始時刻、長さ、遅延、時間関数を保持する。論理と描画は同じ始動判定を使い、描画側は動く対象だけを時刻で評価する。
2. **（実装済み。`clip-path` は `inset()` の `round` まで）** `CompoundInterpolator` で影の長さの個数、色の省略、`calc()`、`clip-path` を型に沿って扱う。寸法に依存する値は基準の箱が確定してから解く。[BX-323B](../ENGINE_REARCHITECTURE_PLAN.md#bx-323b) の HTML の `transform-box` も同じ基準を使う。
3. **（実装済み。`TypedKeyframesTest`）** `BoxAnimation` のキーフレームの字句解析を型付き値の読み取りに移し、補助関数も含めて §4.4 の件数を取り直す。移行済みの文字列の欄と旧経路は同じ段で削除する。
4. **（実装済み。`CompoundTransitionTest`）** 始点・中間・終点で `drop-shadow()` と文字の影が消えず、クリップ形状と変形の基準が全面描画と増分更新で一致することを調べる。遅延中や途中の再指定も含める。

**④　開始時のスタイルと色の継承**（実装済み。`StartingStyleInheritanceTest`・`CurrentColorMotionTest`。疑似要素・`background-color`・`var()` の中の `currentcolor` は追わない）

1. `@starting-style` を疑似要素にも適用し、閉じた `details` での開始値の記録順を直す。初回表示、開閉、再表示の順で、開始値と遷移を始める回数を確認する。
2. 親の変更後に子が実際に継承する値を決める。「変更後の値が親と同じなら始めない」という推定を外す。継承した子と同じ値を明示した子を並べ、親の変更と子の指定の切替を検証する。
3. 枠・影・縁取り・キーフレーム・色関数（混色、相対色、明暗）で `currentcolor` を追従させる。補間途中の画素と同じ時刻の算出値を照合し、事前乗算の混色と疑似要素の独立性を保つ。

**⑦　補間の所有者の統合**（実装済み。`MotionOwnerTest`。2026-12-17）

1. 描画の側のチャネルの曲線（`StyleMotion` → `MotionFrame`）を、論理の側の `MotionTable` と同じ書き手が同じ始動の時点で作り、ビューの補間の持ち手を 1 つにする。描画の側は公開された表から動く節だけを時刻で評価し、`StyleMotionLog` の引き取りの 2 本目の経路を残さない（同じコミットで旧経路を消す）。
2. `MotionParityTest`・`MotionTableTest`・`TransformInterpolationTest` と補間途中の `FrameOracle`・`memoryAndLatencyGate` の `animate` で、画素・算出値・当たり判定が同じ時刻の値を答えることを確かめる。

<a id="bx-353"></a>

#### BX-353　計測の補強と低性能 PC の初回の測定

- **実効の条件**　`CoreTrial` は指定された DPR を記録するだけでビューに渡さない。BX-351 で通した口から渡し、ページから見える DPR とビューポートを両側で照合する。
- **同じ表示**　時間の測りとは別に、同じ文書と入力の列で、複数の要素の矩形・代表のフレームの画素・補間の途中の位置・反映された入力の数を Chrome と照らす。書体の描き方など避けられない差は、許す範囲を場面ごとに書く。違えば組を外す（今は見本の 1 つの矩形とホイールの移動量が印だけ）。
- **場面**　大きな表・grid・flex の 1 件の変更・hover・行の挿入と削除・スクロール、`setScrollTop` と `getBoundingClientRect` を足し、§4.6 の GA の対象に含める。足す前の `pair` の値と混ぜない。
- **低性能 PC**　内蔵 GPU の実機 1 台で、BX-331 の一式と §4.6 の暫定目標の場面を CPU・GPU の両方で測り、BX-354・BX-355 の優先順位に使う。実機が無ければ未測定と書いて先へ進む（最終の判定は BX-264）。

**完了条件**　DPR・位置・画素をわざとずらした組が外れる。全ての場面が両側で比較でき、開発機の値を §4.4 に、実機の値を環境つきで残す。

**完了**（2026-12-18）　照合の走り（:core は `CompareRunMain check`、Chrome は `chrome-check.js`）が k=23・47 の矩形と升の色を両側で記録し、場面ごとの許す差（矩形 1px、varied-list は 4px・升の色の差 32 超が 1% 以下）を超えた場面の比を取らない（`DisplayCheckTest`・`PairSummaryTest`）。:core はビューへ DPR を渡し、両側がページの `devicePixelRatio`・ビューポートを記録する（schema 2）。71 場面の照合は全て「同じ」、時間は 70 場面が比較可（table-2000 の hover の GL は Chrome が計測の走りで hover を 3〜5 回反映せず未判定）。照合で直した :core の欠陥はパーサの先頭の空白と、スクロールの後の `:hover`（`ViewHost#afterScrollSteps`。下の要素が同じなら何もしない）。低性能 PC は `scripts/lowend-measure.ps1`（機械の記録・CPU と GPU の両方・zip）と [手順書](../../LOW_END_PC_MEASUREMENT.md) で同日に初回を測った（§4.6）。[実装・検証記録](12_implementation_notes_2026-12-17.md#bx-353)

<a id="views"></a>

#### BX-337　ビュー単位のサービスと寿命（前倒し）

**完了**　サービスと書体登録をビューごとに分離し、購読の寿命をマウントまたは文書に結び付けた。2 面間の混入は 0。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-337)

- **残り**　範囲を渡さずに同じ親へ `UI.render` を繰り返すと、前の描画の購読は文書の寿命まで残る（`watch` を使う）。利用者が `State#onChange(listener)` で直に結んだ購読は利用者が外す。名前の整理は BX-262。

<a id="bx-338"></a>

#### BX-338　静止時の起床と入力の滞留（前倒し）

**完了**　期限と通知で起床を制御し、静止後の不要な起床を解消した。移動中の境界イベントを保つため、連続する入力の統合は見送った。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-338)

<a id="bx-339"></a>

#### BX-339　core と MOD の結合を断つ（前倒し）

**完了**　テスト資料と検査の責務を分け、相手側のファイルの直接参照を双方 0 にした。内部型は台帳で管理し、JAR の同梱方法は BX-342 で切り替える。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-339)

<a id="bx-340"></a>

#### BX-340　Minecraft 固有のものを MOD へ移す（前倒し）

**完了**　Minecraft の要素・スタイル・書体・設定を MOD に移した。Markdown の `item:` は BX-262 で公開 API に移す。ゲーム内の目視は未実施。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-340)

<a id="bx-341"></a>

#### BX-341　Bulix への改名と成果物の構成（前倒し）

- **構成**　成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}` と JPMS の名前 `io.github.bulixengine.*`（決定済み。記録 09 の「BX-251 の名前」）に合わせ、POM の依存を整理する（未使用の `joml` を消し、`gson` を `implementation` へ下げる。`verifyPublishedPoms` で固定）。この段ではルート名を変える。公開パッケージの分割と移行は [BX-359](18_public_api_design_2026-12-24.md#bx-359) 以降に行う。
- **改名**　`:core` 系のパッケージ `com.nishiyu.enderframelib` を `io.github.bulixengine` へ、公開型 `EnderEngine` を `BulixEngine` へ改め、資源・ディスク・スレッドの名前とエンジンの文書を Bulix にする。MOD は import と内部参照検査の接頭辞を同時に直す（MOD の名前とパッケージは EnderFrameLib のまま）。
- **進め方**　BX-321 を待たない。並行の作業がない時点で短く止め、1 組のコミットで行う。同じ段で旧名の番人を置く。Minecraft 固有のものを改名しないよう、BX-340 の後に行う。

**完了条件**　エンジンのソースに旧名 0（`EngineNameRatchetTest`）。全件の `:core:test`・`:mod:test`・`runGameTestServer`・`scripts/ci-linux.ps1 -Full` が緑で、WPT の合格の一覧に増減がない。

**完了（2026-12-19）**　エンジンの 5 モジュールの全ソースセット（1,994 ファイル）を `io.github.bulixengine` へ移し、`EnderEngine` を `BulixEngine` に、成果物を `bulix-{core,gl,lwjgl,vulkan,desktop}`（JAR に `Automatic-Module-Name`）に、起動引数を `bulix.*` に、スレッド・窓・書体の目録の置き場の名前を Bulix にした。エンジンの資源 `ua.css`・`preview/` は MOD の名前空間 `assets/enderframelib/` から `io/github/bulixengine/` へ出した。POM から未使用の `joml` を消し、`gson` を `runtime` に下げた（`verifyPublishedPoms` が JPMS の名前と併せて固定）。公開署名は改名と並びだけが変わった（`api-signatures.txt` の行は改名の後で同じ）。MOD は名前・パッケージを変えず、同じパッケージで import なしに使っていたエンジンの型に import を足した。番人は `EngineNameRatchetTest`（旧名 0・座標）。[実装・検証記録](12_implementation_notes_2026-12-17.md#bx-341)

<a id="bx-357"></a>

#### BX-357　本番 Java の重複実装を削除・整理する

**完了（2026-12-18）**　[重複調査の 17 件](../../duplication-audit/README.md) を全て統合した。C2（画面の親クラスの違い）・C4（主軸・トラックの決め方）・C5（重なりの段の復元）は一部を理由つきで残した。未判定 0、統合した規則の旧定義・旧呼び出し 0。新しい共通の型は `FilterStage`・`DirtyRanges`・`ContainerBox`・`PlacedItems`、口は `CssSyntax.soleIdent`・`BoxNode#outOfFlowPositioned`・`DomUtils.restylesOnly`・`GpuTexture.check*`・`TreeOps`／`HtmlCollections` の子の操作と検索ほか。同一本体の組は 96 組・207 宣言 → **80 組・170 宣言**。B7 で `:active` を失う不具合を見つけて直した。ID ごとの統合先・削除箇所・確認したテスト・残した理由は [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-357)。

<a id="part-6"></a>

## 移行中の検証値

| 分類 | 指標 | 当時の結果 | 判定 |
| --- | --- | --- | --- |
| **境界** | core と MOD から相手のファイルを直接読む箇所 / `:core` 系の Minecraft の名前 | BX-340 で両方向の参照と固有名はすべて 0 | 0 を維持 |
| **配布** | Bulix 単独の fastutil 依存 | **0**（[BX-365G](18_public_api_design_2026-12-24.md#bx-365g)・2026-12-21。原文・ビルドの設定・`jdeps`・POM・試験の実行時のクラスパス）。`bulix-core` と POM の依存 JAR（`annotations`・`slf4j-api`・`gson`）の合計は 27.62 MiB → **5.26 MiB**（5,512,313 B、ローカルビルド）。性能は `voidwave.html hover` の確保 −193 B/フレーム（EA を切った A/B）、3D の CPU 描画の確保 −12〜−50 KB/描画、時間は揺れの内 | 0 を維持（`PortabilityRatchetTest#bulixDoesNotDependOnFastutil`）。BX-367 で候補の容量を再計測。Minecraft 側の依存は別集計 |
| **公開 API** | 対話型の窓 | **`openWindow(view -> …)`**（[BX-365I](18_public_api_design_2026-12-24.md#bx-365i)・2026-12-21）。初期化は公開の `View` を受け、ビルダーの書体・画像・翻訳・拡張・エンジンを使う。試験の窓で初期化 1 回・クリック 1 回につき更新 1 回、Win32 の実際の窓で操作と終了を確認 | BX-367 で候補の JAR から GLFW（Java 21）と Win32（Java 25）で起動し、同じ点を確認 |
| **境界** | MOD 本番の内部参照 | BX-366B 時点で `mod-internal-imports.txt` は 21 行・14 ファイル（BX-366A の 27 行・16 ファイルから `CanvasSurface`・`CanvasContent`・`core.text.model` の 4 型を外した。BX-366A は 32 → 27）。`core.paint` 6 行（動画の橋。BX-366C で消す）、`core.media` 6 行、`core.dom` 0 行。BX-366C で 12 行・9 ファイル（動画の橋と再生の 9 行を外した。`core.paint` は場面の 1 行だけ、`core.media` は OS のデコーダの 3 行）。`HostedViews` は 43 行。**BX-366D で 0 行・0 ファイル**（文書の寿命・通信・時計・OS のデコーダ・書体を公開の口へ。使っていない `core.paint.model.*`・`core.text.model.*` の import 3 つを消した。橋 `HostedViews` を消した） | BX-366 で全分類 0、橋を廃止（済み）。空の台帳でも `ModHealthRatchetTest` を維持 |
| **境界** | MOD のテスト・開発環境 | BX-365H の後: テストの内部参照 3 ファイル（BX-365F 時点の 44 クラスから）・devTest 0。**BX-366D で 0 ファイル**（MOD 本体の口が公開の `HttpFetcher`・`UnsupportedVideoException` を受けるようにした）。`testFixtures(project(':core'))`・`sourceSets.demo` への依存 0。台帳 `mod-test-internal-imports.txt`（本番の台帳とは別集計）。MOD のパッケージ循環は 2 組（BX-366C で `client.media` が抜けた） | [BX-365H](18_public_api_design_2026-12-24.md#bx-365h) で内部参照・エンジン側のテストやデモの出力への直接依存を各 0 にする |
| **境界** | 公開 API の未分類・署名の内部型・本体の内部参照 | BX-366A 時点で検査対象 344 型（入れ子を含む）、台帳 242 行（`HostImage`・`EncodedImage` を足した）。未分類・依存方向違反・署名の内部型・公開クラスの内部参照・完了した段の未移行は各 0。Web IDL 対応表 836 行。公式 4 モジュールの本番内部参照 0 | 各 0 を維持。IDL の未検査・未登録・理由のない表記差・署名の不一致と DOM 契約試験の内部参照も 0。BX-367 で `EnginePlatform`・`InspectableView` の内部用 2 行を解消 |
