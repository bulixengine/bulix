# M6f-7H レビュー・分割前リスク監査レポート

2026-12-21 調査、基準コミット `ead50693`。本番コード・ビルド設定・計画書本体は変更していない。

対象は `:core`・`:core-gl`・`:core-lwjgl`・`:core-vulkan`・`:core-desktop`・`:mod`・`scripts/`。参照計画は [ENGINE_REARCHITECTURE_PLAN.md](../plan/ENGINE_REARCHITECTURE_PLAN.md) および [PUBLIC_API_DESIGN.md §M6f-7H](../plan/PUBLIC_API_DESIGN.md#m6f-7h)。

## 重要度別サマリー

| ID | 重要度 | 概要 | 主な対象箇所 | 対処の要旨 |
| :--- | :---: | :--- | :--- | :--- |
| [H1](#h1) | **P0** | GL テスト移設と JPMS モジュールパス切替の破綻 | `core/src/test/java/io/github/bulixengine/gl/`、`:core-vulkan`・`:core-desktop` テスト、`testFixtures` | 純 GL 単体テストのみ `:core-gl` へ移設し、内部描画器テストは `:core` の別パッケージへ移動。内部テストはクラスパス（または `--patch-module`）で実行 |
| [H2](#h2) | **P0** | `EnginePlatform`・`InspectableView` 非公開化と番人テストの衝突 | [EnginePlatform.java](../../core/src/main/java/io/github/bulixengine/internal/EnginePlatform.java)、[InspectableView.java](../../core/src/main/java/io/github/bulixengine/internal/InspectableView.java)、`CoreApiBoundaryTest`・`PublicApiLeakTest`・`PublicApiMigrationTest` | 非 export の橋専用パッケージへ移動し、番人テストの検査ルールを「公開署名 0・本体参照はこの 2 型のみ」へ更新 |
| [H3](#h3) | P1 | 公開契約の欠陥・互換リスク | [SurfaceImage.java](../../core/src/main/java/io/github/bulixengine/extension/SurfaceImage.java)、[HostDrawSlot.java](../../core/src/main/java/io/github/bulixengine/extension/HostDrawSlot.java)、[HostTextRun.java](../../core/src/main/java/io/github/bulixengine/extension/HostTextRun.java)、`priority()`、`@ApiStatus` | オーバーフロー修正・検証追加・`priority()` 大小統一・`@ApiStatus` 整合・巨大 `record` の互換方針確定 |
| [H4](#h4) | P1 | 外部利用例と候補 JAR 版 `wptJsSmoke` の前提不足 | [ConsumerCheck.java](../../scripts/consumer-check/src/main/java/example/consumer/ConsumerCheck.java)、[WptJsSmoke.java](../../scripts/wpt-js/src/main/java/io/github/bulixengine/wptjs/WptJsSmoke.java) | 内部参照撤去・モジュールパス＆Java 25 利用例追加・公開 JAR だけで動く `wptJsSmoke` 構成の整備 |
| [S1](#s1) | **P0** | MOD のビルド・テストに残るモノレポ結合 | [mod/build.gradle](../../mod/build.gradle)、MOD テスト 11 ファイル（26 箇所） | プロジェクト直参照・展開の解消と `workingDir` 基準へのパス修正 |
| [S2](#s2) | **P0** | JPMS × NeoForge `jarJar` × `ServiceLoader` の相互作用 | 全 5 エンジンモジュールの `module-info.java`、`META-INF/services`、`slf4j-api` | 7H 内で `jarJar` を先取り検証し、`META-INF/services` と `module-info.class` の一致検査を導入 |
| [S3](#s3) | P1 | 配布物（JAR・POM）の汚染と設定残存 | `core/src/main/resources/io/github/bulixengine/preview/`（140 ファイル）、POM、[settings.gradle](../../settings.gradle)、FFM | テスト専用コーパス退避、POM/プロジェクト名の旧名整理、候補版運用、JPMS `--enable-native-access` 明記 |
| [S4](#s4) | P1 | 7H へ先送りされた未実施の実機確認の積み上がり | 7C〜7G・7W・3G のゲーム内操作、GLFW（Java 21）実窓 | `jarJar` 化した単独 MOD 候補に対して一括検証 |

---

## 1. M6f-7H 計画自体のレビュー（手順と実装の乖離・詰まりどころ）

<a id="h1"></a>

### H1（P0）GL テスト移設と JPMS モジュールパス切替の破綻

[PUBLIC_API_DESIGN.md §M6f-7H](../../docs/plan/PUBLIC_API_DESIGN.md#m6f-7h) の手順 2 は「GL のパッケージにある core の試験を `core-gl` へ移す」としているが、現状のまま実行すると以下の 2 重の問題でビルド・テストが通らない。

- **`core/src/test/java/io/github/bulixengine/gl/` の 35 ファイルすべてが `:core` 内部型 49 種に依存している**
  - 主な内部参照：`StandaloneHost`, `EngineSurface`, `SoftwareRendering`, `GpuRenderBackend`, `GpuBackends`, `Scene3DRenderer`, `SoftwareRenderBackend`, `TestItems`, `TestDocuments` 等。
  - さらに 5 ファイル（`GlDeviceContractTest`, `GlDeviceDrawTest`, `GlRectRendererTest`, `GlScene3DRendererTest`, `GlVramDeviceTest`）は `:core-lwjgl`（`LwjglGlApi`）にも依存している。
  - `:core-lwjgl` が `api project(':core-gl')` を持つため、単純に `:core-gl` へ移設すると `:core-gl` ↔ `:core-lwjgl` の依存循環と、JPMS 非公開パッケージ参照エラーが発生する。
- **同じ構造問題が `:core-vulkan`・`:core-desktop` のテストと `testFixtures` にもある**
  - `:core-vulkan` テスト：`:core` 内部型 **31 種**＋`testFixtures(project(':core'))` を参照。
  - `:core-desktop` テスト：`:core` 内部型 **19 種**＋`testFixtures(project(':core'))` を参照。
  - `core/src/testFixtures/java/` は `module-info.java` を持たず `:core` 本体と同じパッケージ（`core.*`・`common.*`・`platform.gpu`・`api`）にクラスを置いている。Gradle が `module-info.java` を検知してテストを自動で module-path 実行へ切り替えると、スプリットパッケージと非公開参照で 4 モジュールのテストが一斉に失敗する。

**推奨対策**

- `GlDevice`・`GlSurface` 等の package-private メンバーだけを検証する単体テストを `:core-gl` へ移設する。
- `:core` 内部の描画器（`GpuRenderBackend` 等）を検証するテストは `:core` 内の別パッケージ（例：`io.github.bulixengine.core.paint.gl`）へ移動し、`:core` と `:core-gl` のスプリットパッケージを 0 にする。
- 各モジュールの内部ユニットテストはクラスパス実行（または明示的な `--patch-module` / `--add-exports`）で運用し、厳格な JPMS カプセル化の検証は外部利用例（`consumer-check` 等の独立プロジェクト）に責務分離する。

<a id="h2"></a>

### H2（P0）`EnginePlatform`・`InspectableView` 非公開化と既存番人テストの衝突

[EnginePlatform.java](../../core/src/main/java/io/github/bulixengine/internal/EnginePlatform.java) と [InspectableView.java](../../core/src/main/java/io/github/bulixengine/internal/InspectableView.java) を非 export パッケージ（例：`io.github.bulixengine.internal.bridge`）へ移すと、それを参照する公開クラス（[BulixEngine.java](../../core/src/main/java/io/github/bulixengine/host/BulixEngine.java)、[View.java](../../core/src/main/java/io/github/bulixengine/host/View.java)、[DocumentTransform.java](../../core/src/main/java/io/github/bulixengine/host/DocumentTransform.java)、[HttpFetcher.java](../../core/src/main/java/io/github/bulixengine/host/HttpFetcher.java)、[OfficialDecoders.java](../../core/src/main/java/io/github/bulixengine/host/OfficialDecoders.java)、[Inspector.java](../../core/src/main/java/io/github/bulixengine/inspect/Inspector.java)）で以下の既存番人が必ず失敗する。

- [CoreApiBoundaryTest.java](../../core/src/test/java/io/github/bulixengine/api/CoreApiBoundaryTest.java)：ソース中の `io.github.bulixengine.internal.` 参照を禁止。
- [PublicApiLeakTest.java](../../core/src/test/java/io/github/bulixengine/api/PublicApiLeakTest.java)：クラスファイル定数プール内の `io/github/bulixengine/internal/` 参照を禁止。
- [PublicApiMigrationTest.java](../../core/src/test/java/io/github/bulixengine/api/PublicApiMigrationTest.java)：`internalMarkedDeclarationsHaveTheirOwnRow` に `assertTrue(keys.size() >= 2)` がハードコードされており、2 行解消後に失敗する。
- テスト側の直接参照：[WindowOpening.java](../../core/src/test/java/io/github/bulixengine/host/WindowOpening.java)、[BulixEngineTest.java](../../core/src/test/java/io/github/bulixengine/api/BulixEngineTest.java)、[InspectorTest.java](../../core/src/test/java/io/github/bulixengine/inspect/InspectorTest.java) も更新が必要。

**推奨対策**

- 非 export の橋専用パッケージ（例：`io.github.bulixengine.internal.bridge`）に 2 型だけを隔離する。
- `PublicApiLeakTest#signaturesNameNoInternalType`（公開署名への内部型露出禁止）は一切緩めない。本体参照の検査だけ上記 2 型の橋パッケージに限定して許可する。
- `PublicApiMigrationTest#internalMarkedDeclarationsHaveTheirOwnRow` は「公開面上の `@ApiStatus.Internal` 宣言は **0 件**」へ反転する。

<a id="h3"></a>

### H3（P1）公開契約レビューで検出した API 欠陥・互換リスク

1. **`int` オーバーフロー脆弱性**
   - [SurfaceImage.java](../../core/src/main/java/io/github/bulixengine/extension/SurfaceImage.java) L15：`argb.length != width * height` が `int` で計算されるため、`65536 * 65536 == 0` 等が検査をすり抜ける。`(long) width * height` で比較すべき。
2. **コンパクトコンストラクタの検証漏れ**
   - [HostDrawSlot.java](../../core/src/main/java/io/github/bulixengine/extension/HostDrawSlot.java) L22–24：コンストラクタが空で、Javadoc で保証している `pixelWidth >= 1`・`id` 非 null・`attributes` 不変性の実行時チェックが無い。
3. **配列フィールドを持つ公開 `record` 5 型の `equals`/`hashCode`**
   - [SurfaceImage.java](../../core/src/main/java/io/github/bulixengine/extension/SurfaceImage.java)（`int[]`）、[EncodedImage.java](../../core/src/main/java/io/github/bulixengine/extension/EncodedImage.java)（`byte[]`）、[ViewFont.java](../../core/src/main/java/io/github/bulixengine/host/ViewFont.java)（`byte[]`）、[GpuBindings.java](../../core/src/main/java/io/github/bulixengine/platform/gpu/GpuBindings.java)（配列 2 種＋`ByteBuffer`）、[VertexLayout.java](../../core/src/main/java/io/github/bulixengine/platform/gpu/VertexLayout.java)（`VertexAttr...`）。
   - `EncodedImage` はキャッシュ鍵として参照比較を意図する旨が明記されているが、他 4 型も値比較か参照比較かの契約を明文化すべき。
4. **巨大なコンテキスト `record` の将来拡張互換性**
   - 対象：[HostTextRun.java](../../core/src/main/java/io/github/bulixengine/extension/HostTextRun.java)（14 引数）、[HostDrawSlot.java](../../core/src/main/java/io/github/bulixengine/extension/HostDrawSlot.java)（8 引数）、`EditState`, `ResourceUsage`, `DragState`, `WindowSpec`, `GpuCaps`, `PipelineDesc`, `ShaderProgram`, `TextureDesc`, `ElementReport`, `LayerReport`, `MatchedRule`。
   - 将来フィールドを追加すると、旧コンストラクタの多重定義を残しても Java 21 の record pattern matching のソース互換が壊れる。alpha 前に `@ApiStatus.NonExtendable` インターフェース／final クラスへ変えるか、`record` を維持して「pattern matching 非推奨・多重定義維持」を契約化するかを決める必要がある。
5. **`priority()` の大小の意味が逆転**
   - [GpuBackendProvider.java](../../core/src/main/java/io/github/bulixengine/platform/gpu/GpuBackendProvider.java)（並べ替えは [GpuBackends.java](../../core/src/main/java/io/github/bulixengine/core/paint/gpu/GpuBackends.java) L32）：**小さいほど先**。
   - [WindowSystem.java](../../core/src/main/java/io/github/bulixengine/platform/window/WindowSystem.java) L24, L55, L66：**大きいほど先**。
   - 同じ `platform` 面で意味が真逆になっており、alpha 前に統一すべき。
6. **`@ApiStatus` アノテーションと設計書の不整合**
   - **`AvailableSince` の混在**：公開 API 全体で `"2.0"` が **181 件**、`"1.0"` が **67 件**（[View.java](../../core/src/main/java/io/github/bulixengine/host/View.java)、[ViewInput.java](../../core/src/main/java/io/github/bulixengine/host/ViewInput.java)、[ViewFont.java](../../core/src/main/java/io/github/bulixengine/host/ViewFont.java)、[SurfaceImage.java](../../core/src/main/java/io/github/bulixengine/extension/SurfaceImage.java)、[ViewLifecycleListener.java](../../core/src/main/java/io/github/bulixengine/host/ViewLifecycleListener.java) 等）、`"1.1"` が **1 件**残っている。初回公開版 `"2.0"` への統一要否を確認する。
   - **`testing` パッケージの安定度矛盾**：[PUBLIC_API_DESIGN.md](../../docs/plan/PUBLIC_API_DESIGN.md) では「安定」と記されているが、実装は 10 ファイル中 **7 ファイルが `@ApiStatus.Experimental`**、残り 3 ファイル（`UiReplay`, `UiRules`, `UiSnapshot`）が無印。
   - **`@ApiStatus.NonExtendable` の付与漏れ**：`host` は 7 件のみ（`View`, `FrameSnapshot`, `ViewFrames`, `ViewElements`, `ViewExtensions`, `ViewOutput`, `ViewState`, `ElementHandle`, `Invalidation`, `ResourceBudget` 等に未付与）、`extension` は 1 件、`web`・`platform` は 0 件。利用者が実装してよい型と不可の型を明確にする必要がある。
   - **`platform` の対応版方針が未記載**：`platform.*` 46 ファイルにバージョン方針の `package-info.java` 等が無い。

<a id="h4"></a>

### H4（P1）外部利用例（`consumer-check`）と候補 JAR 版 `wptJsSmoke` の前提不足

- **[ConsumerCheck.java](../../scripts/consumer-check/src/main/java/example/consumer/ConsumerCheck.java) が内部型を参照している**
  - 内部クラス `GpuBackends` を直接 import し、`Class.forName("io.github.bulixengine.common.StandaloneViewer")` で内部クラスを検査している。
  - [scripts/consumer-check/build.gradle](../../scripts/consumer-check/build.gradle) は Java 21 のクラスパス実行のみ固定であり、`module-info.java` を持つモジュールパス検証と Java 25（`:core-desktop`・`:core-vulkan`）系統の検証が未整備。
- **[WptJsSmoke.java](../../scripts/wpt-js/src/main/java/io/github/bulixengine/wptjs/WptJsSmoke.java) がモノレポ直結の前提で書かれている**
  - L40–42 で `core/src/wptJs/tree`、`core/src/test/resources/wpt/tiers/denominator.tsv`、`core/src/test/resources/web-idl-mapping.txt` を相対パスで直読みしている。
  - [core/build.gradle](../../core/build.gradle) L590–591 が `sourceSets.main.output` を直結しているため、手順 5「エンジンのソースとテスト用クラスを外し、候補の JAR で同じ一覧を再実行する」を満たすには、公開 JAR（`build/repo/`）だけを依存に取る独立ランナー構成が必要。

---

## 2. 分割（M6a-5）前に解消すべき危険な構造

<a id="s1"></a>

### S1（P0）MOD のビルド・テストに残るモノレポ結合

MOD 本番・テストの内部型 import 参照は 0 になったが、ビルド設定とテスト内のファイルパスがまだモノレポ前提のまま残っている。

- **[mod/build.gradle](../../mod/build.gradle) のプロジェクト直結合**
  - `evaluationDependsOn(':core')` / `:core-gl` / `:core-lwjgl`（L19–21）
  - `neoForge.mods` ブロックで `sourceSet(project(':core').sourceSets.main)` 等を直結（L119–121）
  - `mergeServiceFiles`・`jar`（クラス展開）・`verifyModJarServices` が `:core` 系の `src/main/resources/META-INF/services` と `sourceSets.main.output` を直接参照
  - `rootProject.file('LICENSE')`・`NOTICE`・`build/repo` を参照
- **MOD テスト 11 ファイル（計 26 箇所）の `"mod/..."` パスハードコード**
  - `mod/build.gradle` L279 の `workingDir = rootProject.projectDir` を前提にしているため、MOD を単一プロジェクト構成（ルート直下に `src/`・`build.gradle`）へ切り出すと全件が落ちる。

| ファイル | 用途 |
| :--- | :--- |
| [ModHealthRatchetTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/ModHealthRatchetTest.java) | `mod/src/...`・`mod/build/classes/...`・`mod/build.gradle` の走査（L488 の検査見本文字列も含む） |
| [ModDocLinksTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/ModDocLinksTest.java) | `mod/docs` 配下のリンク検査 |
| [ApiBoundaryTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/api/ApiBoundaryTest.java) | `mod/src/main/java/.../api` の走査 |
| [ArchitectureTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/core/ArchitectureTest.java) | `mod/src/main/java`・`mod/src/test/java` の走査 |
| [ModStaticStateRatchetTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/core/ModStaticStateRatchetTest.java) | `mod/src/main/java/...` の static 欄走査 |
| [AnimationTestSiteTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/client/AnimationTestSiteTest.java) | `animation_test.html` の直読み |
| [AnimationTestSiteParityTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/client/AnimationTestSiteParityTest.java) | `animation_test.html` の直読み |
| [HudTemplateTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/client/HudTemplateTest.java) | `hud_test.html` の直読み |
| [InteractionPipelineTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/client/InteractionPipelineTest.java) | `showcase.html` の直読み |
| [MediaRedirectTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/client/media/MediaRedirectTest.java) | `WebImages.java`・`YtDlpProvisioner.java`・`EnderFrameClientInit.java` の直読み |
| [PacketBandwidthTest.java](../../mod/src/test/java/com/nishiyu/enderframelib/server/PacketBandwidthTest.java) | `mod/src/test/resources/benchmark/server_baseline.txt` の直読み |

<a id="s2"></a>

### S2（P0）JPMS × NeoForge `jarJar` × `ServiceLoader` の相互作用

- **クラス展開（現在）と `jarJar`（分割後）で JPMS の挙動が別物になる**
  - 現行は `bulix-{core,gl,lwjgl}` を `enderframelib.jar` に展開しているため、7H で展開方式のまま実機確認を終えても、M6a-5 で `jarJar` に切り替えた瞬間に NeoForge `GAME` `ModuleLayer` 上での JPMS 解決エラーが初めて露出するリスクがある。
  - **推奨**：7H 手順 4 の MOD 単独ビルドで、`build/repo/` の候補 JAR を `jarJar` 経由で同梱して `runGameTestServer` と実機確認を通す。
- **各モジュールの実 `import` に基づく `module-info.java` 必要 `requires`**

| モジュール | 外部 / JDK の主な `requires` 候補 | 備考 |
| :--- | :--- | :--- |
| `bulix-core` | `java.desktop`, `java.xml`, `org.jetbrains.annotations`, `org.slf4j`, `com.google.gson` | `java.desktop` は AWT / ImageIO / JavaSound、`java.xml` は `org.w3c`。**公開 API の `slf4j` 参照は 0 件**のため、[core/build.gradle](../../core/build.gradle) L55 の `api 'org.slf4j:slf4j-api:2.0.9'` は `implementation` へ下げられる（POM compile 依存と `requires transitive` を削減可能） |
| `bulix-gl` | `requires transitive io.github.bulixengine.core;` | 外部依存なし（`java.nio` のみ） |
| `bulix-lwjgl` | `io.github.bulixengine.core`, `io.github.bulixengine.gl`, `org.lwjgl`, `org.lwjgl.opengl`, `org.lwjgl.glfw` | NeoForge 1.21.1 レイヤー上の LWJGL モジュール名と完全一致するかの実検証が必須 |
| `bulix-vulkan` | `io.github.bulixengine.core` | Java 25。FFM（`java.lang.foreign`）は `java.base` |
| `bulix-desktop` | `io.github.bulixengine.core`, `io.github.bulixengine.gl`, `io.github.bulixengine.vulkan` | Java 25。FFM は `java.base` |

- **`META-INF/services` と `module-info.java` の二重管理リスク**
  - `:core` 内部 SPI **6 件**：`CanvasBacking$Factory`, `NodeServices`, `ColorSyntax`, `ImageDecoder`, `ColrV1Renderer`, `EnginePlatform`。
  - 公開 SPI **4 件**：`GpuBackendProvider`（`core-lwjgl`, `core-vulkan`）、`WindowSystem`（`core-lwjgl`, `core-desktop`）、`VideoDecoder`（任意・利用者）、`NativeCall`（`core-desktop`）。
  - JPMS モジュールパス実行では `META-INF/services` が完全に無視され、`module-info.java` の `uses` / `provides` のみが読まれる。片方だけの漏れを防ぐため、`META-INF/services` と `module-info.class` の `uses` / `provides` が完全一致することを検査する自動テストを追加すべき。
- **公式 4 サブモジュールの `exports` 最小化**
  - `:core-gl` の `io.github.bulixengine.gl`（`:core-lwjgl`・`:core-desktop` が参照）と `:core-vulkan` の `io.github.bulixengine.vulkan`（`:core-desktop` が参照）は export（または `exports ... to io.github.bulixengine.lwjgl, io.github.bulixengine.desktop` の qualified export）が必要。
  - `:core-lwjgl` と `:core-desktop`（生成バインディング `GlFunctions` や `Win32Window` 等を含む）は、外部から直接 import する想定がないため **非 export で `provides` のみ公開**するのが最も安全。
- **子 `ModuleLayer` における `ServiceLoader` の制約**
  - [BulixEngine.java](../../core/src/main/java/io/github/bulixengine/host/BulixEngine.java) L124、[GpuBackends.java](../../core/src/main/java/io/github/bulixengine/core/paint/gpu/GpuBackends.java) L26、[WindowSystem.java](../../core/src/main/java/io/github/bulixengine/platform/window/WindowSystem.java) L50、[VideoDecoderBridge.java](../../core/src/main/java/io/github/bulixengine/common/VideoDecoderBridge.java) L40–41 がすべて `ServiceLoader.load(X.class, X.class.getClassLoader())` を使っている。プラグインや子 `ModuleLayer` から第三者が `WindowSystem`・`VideoDecoder`・`GpuBackendProvider` を提供するケースを許す場合は再確認が必要。

<a id="s3"></a>

### S3（P1）配布物（JAR・POM）の汚染と設定残存

- **テスト専用コーパスが本番 `bulix-core.jar` に混入**
  - `core/src/main/resources/io/github/bulixengine/preview/` 配下の実測 **140 ファイル** と [FidelityDumpPage.java](../../core/src/main/java/io/github/bulixengine/common/FidelityDumpPage.java) は、参照元が `core/src/test`（`WebFidelityTest`, `CssResourcesTest`, `FidelityDumper`）のみ。配布前に `src/test` へ退避すべき。
- **POM メタデータ・`settings.gradle` の旧名残存と版番号運用**
  - [core/build.gradle](../../core/build.gradle) L184, L198–200 および [gradle/publish-core-module.gradle](../../gradle/publish-core-module.gradle) L33, L47–49 の `pom.url` / `scm` が `https://github.com/nishiyu24/EnderFrameLib` のまま。
  - [settings.gradle](../../settings.gradle) L11 が `rootProject.name = 'EnderFrameLib'` のまま。
  - [gradle.properties](../../gradle.properties) の `engine_version=2.0.0` は本番番号のままなので、7H の候補検証で正式版とローカル Maven キャッシュが混同されないよう版表記（例：`2.0.0-alpha.1` / `2.0.0-SNAPSHOT`）の方針を決めておくと安全。
- **Java 25 FFM モジュールの `--enable-native-access` 指定差**
  - [core-vulkan/build.gradle](../../core-vulkan/build.gradle) L58 と [core-desktop/build.gradle](../../core-desktop/build.gradle) L58 の `Enable-Native-Access: ALL-UNNAMED` マニフェストは実行可能 JAR（`java -jar`）時のみ有効。JPMS モジュールパス実行では `--enable-native-access=io.github.bulixengine.desktop,io.github.bulixengine.vulkan` が必要になるため、手順 3 の Java 25 検証と README に明記すべき。
- **JPMS カプセル化下での `getResourceAsStream` の契約**
  - [FontSources.java](../../core/src/main/java/io/github/bulixengine/core/text/font/FontSources.java)、[ImageProvider.java](../../core/src/main/java/io/github/bulixengine/core/paint/resource/ImageProvider.java)、[DocumentLoader.java](../../core/src/main/java/io/github/bulixengine/common/DocumentLoader.java) が `getResourceAsStream` を持つ。JPMS 下では他モジュールの非 open パッケージ資源は読めないため、利用者の資源は `View.Builder#resources` / `images` / `font` で渡す契約を README 等で明確にしておく。

<a id="s4"></a>

### S4（P1）7H へ先送りされた未実施の実機確認一覧

[ENGINE_REARCHITECTURE_PLAN.md §公開 API と MOD 分離の進捗](../plan/ENGINE_REARCHITECTURE_PLAN.md#mod-progress) 上、以下の実機確認が未実行のまま 7H に積み上がっている。展開方式ではなく `jarJar` 化した単独 MOD 候補に対して一括実施するのが最も手戻りが少ない。

- **7C**：IME（実変換操作）、コンテナ画面とゴースト品物（操作可能な見本画面を用意して確認）
- **7D**：ツールチップ、`onWebDrop`、HUD の変数
- **7E**：サーバー画面の再同期、テンプレート画面、データパックの頁
- **7F**：Minecraft の書体、品物・頭、`mc-entity`、`mc-scene` の描画とドラッグ回転
- **7G-1**：資源パックの PNG・SVG、`http(s)` 画像の到着、流体・効果アイコン、流体の敷き詰め
- **7G-2**：`<canvas>` 補助関数の描画、文書切替で消えること、画面を閉じた後の解放
- **7G-3**：画面・手・ブロックの画面とスピーカーの OpenAL 3D 音源位置、外部メディア設定、YouTube、画面外から戻ったときの音ずれ、同一 URL の 2 画面独立再生
- **7W**：GLFW（Java 21）の実窓での起動・操作・終了（Win32 Java 25 は確認済み）
- **3G**：OS からの実ドロップ操作・Wayland 実機（未実行）

---

## 3. 推奨する M6f-7H 実行順（5 フェーズ）

リスクを早い段階で潰すため、[PUBLIC_API_DESIGN.md §M6f-7H](../plan/PUBLIC_API_DESIGN.md#m6f-7h) の 5 手順を次の順で進めることを推奨する。

1. **Phase 1：公開契約の小修正**
   - `SurfaceImage` のオーバーフロー修正、`HostDrawSlot` の検証追加、配列 `record` 5 型の契約明記、巨大 `record` 方針の反映、`priority()` 大小統一、`@ApiStatus`（`AvailableSince`・`NonExtendable`・`testing`・`platform` 版方針）整理、`slf4j-api` の `implementation` 化、`preview/` の `src/test` 退避。
2. **Phase 2：橋 2 型非公開化・GL テスト整理・JPMS モジュール化**
   - `EnginePlatform` / `InspectableView` を非 export 橋パッケージへ移し、番人テストと参照テストを更新。
   - `core/src/test/java/io/github/bulixengine/gl/` を分割（純 GL 単体テストは `:core-gl`、内部描画器テストは `:core` の別パッケージ）。
   - 5 エンジンモジュールへ `module-info.java` を追加し、`META-INF/services` と `module-info.class` の一致検査テストを導入。内部テストのクラスパス実行（または `--patch-module`）を整え全件緑化。
3. **Phase 3：外部利用例・7L / 7W・候補 JAR 版 3C**
   - `ConsumerCheck` の内部参照撤去、モジュールパス版と Java 25 系統の検証追加（`--enable-native-access` 指定込み）。
   - 同じ候補で 7L（fastutil 依存 0）と 7W（GLFW Java 21 / Win32 Java 25）を確認。
   - 公開 JAR だけで動く `wptJsSmoke` 独立ランナーで 3C 一覧を再実行。
4. **Phase 4：MOD 単独ビルド化・`jarJar`・全件試験・実機確認**
   - `mod/build.gradle` からプロジェクト直参照・クラス展開を外し、`build/repo/` の候補 JAR を `jarJar` で同梱する。
   - 分割方針に応じて MOD テスト 11 ファイルの `"mod/..."` パスを `projectDir` 基準へ修正。
   - `:mod:jar`・`verifyModJarServices`・`:mod:test`・`:mod:runGameTestServer` と [S4](#s4) の実機項目を同じ候補で実施。
5. **Phase 5：共通回帰と記録**
   - `ApiSignatureTest`・Web IDL 対応表・`:core:test`・`scripts/ci-linux.ps1 -Full`・WPT 段 1 後退 0・`verifyPublishedPoms` を通し、候補の版・コミット・実行環境・未実行項目を本編 §4 へ記録して M6a-5 へ進む。

---

## 4. 着手前に確定すべき設計判断

| # | 判断項目 | 選択肢 | 推奨案 | 決定 |
| :---: | :--- | :--- | :--- | :--- |
| 1 | 巨大な公開 `record`（`HostTextRun` 14 引数・`HostDrawSlot` 8 引数ほか）の互換方針 | A: `@ApiStatus.NonExtendable` なインターフェース／final クラスへ変更<br>B: `record` を維持し、pattern matching 非推奨＋コンストラクタ多重定義維持を契約化 | 変更コストと将来の拡張頻度に応じて alpha 前に確定（外部実装のない `HostTextRun` 等は A が堅牢） | 未決 |
| 2 | `GpuBackendProvider#priority()` と `WindowSystem#priority()` の大小逆転 | A: 「大きいほど優先」へ統一<br>B: 「小さいほど優先」へ統一<br>C: `order()` 等へ改名して意味を明示 | A または B で `platform` 面全体の契約を統一 | 未決 |
| 3 | M6a-5 分割後の MOD ディレクトリ構成 | A: 単一プロジェクト構成（ルート直下に `src/`・`build.gradle`）<br>B: `mod/` サブディレクトリを維持 | A（7H で 11 テスト・26 箇所の `"mod/..."` パスを `workingDir = projectDir` 基準へ整理） | 未決 |
| 4 | 7H 手順 4 で `jarJar` 切替を先取りするか | A: 7H 内で `jarJar` 化まで行い、実機確認と JPMS 検証を 1 回で済ませる<br>B: 7H は展開方式のままにし、M6a-5 で `jarJar` へ切り替える | A（M6a-5 での NeoForge `GAME` レイヤー解決エラーと実機確認やり直しを防げる） | 未決 |

## 調査方法と限界

- 本レポートは `ead50693` 時点のソース・ビルド設定・テスト・`META-INF/services`・計画書に対する静的監査の結果であり、ビルド実行・JPMS 試作・実機確認・性能測定は行っていない。
- 実際の NeoForge 1.21.1 `GAME` `ModuleLayer` 上でのモジュール名解決（特に `org.lwjgl.*`・`com.google.gson`・`org.slf4j`・`org.jetbrains.annotations`）および Java 25 の実行動作は、Phase 2〜4 の実装時に検証して確定する。
