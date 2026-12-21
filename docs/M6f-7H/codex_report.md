# M6f-7H 公開 API の実行検証と分割前のレビュー

**判定は分割保留。** 既存の関連試験は 58 件すべて合格した。追加の再現試験では、エンジンを閉じてもビューが残る、文書の解放通知が届かない、別の動画要素の操作が連動する、といった問題を確認した。まず終了処理と動画の所有権を修正し、同一の配布候補で [7H の完了条件](../plan/PUBLIC_API_DESIGN.md#m6f-7h) を確認してから [M6a-5 の分割](../plan/ENGINE_REARCHITECTURE_PLAN.md#m6a-5) へ進むことを推奨する。

| 項目 | レビューの範囲 |
| --- | --- |
| 調査日・対象 | 2026-12-21、`ead5069333476b8d1b8434ad256cb091888390f0`（M6f-7G-4）。行番号はこの時点のもの |
| 公開署名の比較 | `e68decca`（7F 直前）から `ead50693` まで |
| 実行環境 | Windows、Temurin 21.0.12.1、ソフトウェア描画、模擬の窓・動画デコーダ・音声出力 |
| 使用した成果物 | 既存の `core/build/libs/bulix-core-2.0.0.jar` とビルド済みテストクラス。ソースとの対応はクリーンビルドで未確認 |
| 関連文書 | [公開 API 設計](../plan/PUBLIC_API_DESIGN.md#m6f-7h)・[計画書の進捗表](../plan/ENGINE_REARCHITECTURE_PLAN.md#mod-progress) |

## 1. 指摘一覧

優先度は今回の提案である。P1 は候補を固定する前に、P2 は公開契約と検査を固める際に対処する。

| 優先度 | 指摘 | 根拠 | 修正後に確認すること |
| --- | --- | --- | --- |
| P1 | エンジン終了後に子ビューが残る | 両実行方式で再現 | 終了の拒否で状態が壊れず、再試行で全ビューを閉じられる |
| P1 | 文書の解放通知が欠落する | 両実行方式で再現。リスナー例外でも再現 | 文書ごとに 1 回、終了完了までに後続リスナーにも届く |
| P1 | 同じ URL の動画が再生状態を共有する | 模擬デコーダで再現 | 要素ごとに操作が独立し、文書交換で旧再生を終了する |
| P1 | 音声の終了例外でビューの登録が残る | 模擬音声出力で再現 | 呼び出しスレッドを守り、他の資源と登録も解放する |
| P1 | 同じ版番号で API の異なる JAR がある | ローカルの 2 ファイルを比較 | 全検証で候補の版・コミット・ハッシュが一致する |
| P2 | 同じ型の record 要素の入れ替えを検出できない | 署名生成処理を確認 | 同じ型の要素を入れ替えた試験が失敗する |
| P2 | 窓の初期化が投げた例外が消える | 模擬窓で再現 | 利用者が投げた例外を呼び出し元が受け取れる |

## 2. 再現試験と原因

### 2.1 エンジンの終了と子ビューの寿命

[View のスレッド契約](../../core/src/main/java/io/github/bulixengine/host/View.java#L25) と [BulixEngine の終了契約](../../core/src/main/java/io/github/bulixengine/host/BulixEngine.java#L28) は、どのスレッドからでも閉じられるとしている。一方、[ViewOwnershipTest](../../core/src/test/java/io/github/bulixengine/api/ViewOwnershipTest.java#L230) は論理処理中の `View.close()` が拒否されることを確認している。

`engine.createView()` で子ビューを 1 つ作り、既定の呼び手方式と `workerThread()` の両方で次の順に試した。

1. `view.post(w -> view.close()).join()` は `IllegalStateException` を原因とする例外で失敗した。
2. `view.post(w -> engine.close()).join()` も同じ原因で失敗した。
3. 論理処理の外から再度 `engine.close()` を呼んでも、`engine.isClosed() == true`、`view.isClosed() == false`、`engine.views().size() == 1` だった。

[EngineRuntime.close](../../core/src/main/java/io/github/bulixengine/common/EngineRuntime.java#L152) は子ビューを閉じる前に終了フラグを立てる。[EngineSurface.close](../../core/src/main/java/io/github/bulixengine/common/EngineSurface.java#L700) が論理処理中の終了を拒否しても、親は装置と作業スレッドの終了へ進む。再呼び出しは終了フラグで直ちに戻る。

**推奨**　論理処理中の終了要求を拒否するなら、親子の状態を変更する前に判定し、Javadoc に制約を明記する。受け付けるなら、論理処理の完了後に安全に解放する経路を決める。どちらの場合も、子ビューを残したまま親の終了が確定しないことを複数ビューでも検査する。

### 2.2 実行中の仕事と文書の解放通知

[ViewLifecycleListener](../../core/src/main/java/io/github/bulixengine/host/ViewLifecycleListener.java#L26) は、閉じるときに `onClosed` の後で `onDocumentDetached` が 1 度届き、`close()` の復帰後には届かないと規定する。

- **並行終了の再現**　実行中の `post` をラッチで止め、割り込みでも待機を続けるようにした。別スレッドから閉じ、復帰後にラッチを解放した。両方式とも記録は `onClosed → close 復帰 → post 終了` で、文書の解放通知が欠けた。
- **通知例外の再現**　呼び手方式でリスナー A と B を順に登録し、A の `onDocumentDetached` で例外を投げた。A だけが呼ばれ、B には届かなかった。

[StandaloneHost.close](../../core/src/main/java/io/github/bulixengine/common/StandaloneHost.java#L876) は文書の終了処理をキューへ入れる。[LogicLoop.close](../../core/src/main/java/io/github/bulixengine/common/LogicLoop.java#L289) は呼び手方式では待たず、ワーカー方式では 1 秒を超えると停止を要求する。その後、[EngineSurface](../../core/src/main/java/io/github/bulixengine/common/EngineSurface.java#L714) は文書の終了完了を確かめずにリスナーを消す。[通知のループ](../../core/src/main/java/io/github/bulixengine/common/EngineSurface.java#L238) も、各リスナーの失敗を隔離していない。

MOD の [SessionContext.DocumentHooks](../../mod/src/main/java/com/nishiyu/enderframelib/client/SessionContext.java#L325) は、この通知でシーン、束縛、HUD、状態ストアを片付ける。通知が欠けた場合のゲーム内への影響は未確認。

**推奨**　終了要求と解放完了を区別し、タイムアウト時の結果と再試行の扱いを定める。通知先が例外を投げても残りの通知を続ける。[DocumentLifecycleContractTest](../../core/src/test/java/io/github/bulixengine/api/DocumentLifecycleContractTest.java) に並行終了・通知例外・二重終了の組み合わせを追加する。

### 2.3 動画の再生を識別するキー

[7G-3 の設計](../plan/archive/13_public_api_through_7g4.md#m6f-7g-3) と [AudioOutput](../../core/src/main/java/io/github/bulixengine/platform/media/AudioOutput.java#L6) は要素ごとの再生と音声出力を想定する。一方、[HTMLMediaElement](../../core/src/main/java/io/github/bulixengine/web/HTMLMediaElement.java#L6) は同じ `src` の要素が再生を共有すると明記している。公開契約同士が矛盾している。

模擬デコーダを使い、同じビューに同じ URL の動画 A・B を置いた。両方の位置で模擬映像の赤い画素を確認してから操作した。

| 操作 | 7G-3 の設計から期待する動作 | 観測結果 |
| --- | --- | --- |
| A と B を表示 | 2 本の再生を開始 | デコーダの `open` は計 1 回 |
| A を一時停止 | A だけが停止 | A・B とも `isPaused() == true` |
| 同じ URL で別の要素を持つ文書へ交換 | 旧再生を閉じ、新しい再生を開始 | 累計で `open` 1 回、`close` 0 回 |
| 動画のない文書へ交換 | 残る再生を終了 | 累計で `close` 1 回 |

[DOM 操作](../../core/src/main/java/io/github/bulixengine/core/dom/node/MediaElementOps.java#L14)、[再生と音声出力](../../core/src/main/java/io/github/bulixengine/core/paint/resource/ImageProvider.java#L352)、[シーン更新時の保持判定](../../core/src/main/java/io/github/bulixengine/common/StandaloneHost.java#L733) がいずれも `src` をキーにしている。

**推奨**　文書と要素を識別できる既存の情報を、操作・描画・音声・解放まで一貫して渡す。要素の削除、同一 URL への文書交換、一方だけのミュート・シークも試験に含める。[VideoAudioContractTest](../../core/src/test/java/io/github/bulixengine/platform/media/VideoAudioContractTest.java#L157) の既存の交換先には動画がないため、同一 URL の引き継ぎは検出できない。

### 2.4 音声出力と資源解放の失敗

模擬の `AudioOutput` を描画スレッドで開き、別スレッドでビューを閉じた。音声の `close()` は後者で実行された。[音声出力の契約](../../core/src/main/java/io/github/bulixengine/platform/media/AudioOutput.java#L11) は描画側の 1 スレッドだけから呼ぶとしている。

音声の `close()` で例外を投げると、ビューとエンジンを再度閉じた後も、両者の `isClosed()` は true で `engine.views().size()` は 1 だった。[EngineSurface の解放処理](../../core/src/main/java/io/github/bulixengine/common/EngineSurface.java#L719) では、画像・動画の解放が失敗すると、書体の解放とビューの登録解除に到達しない。[追加出力の解放](../../core/src/main/java/io/github/bulixengine/common/ViewOutputs.java#L44) にも、1 件の失敗で後続処理が止まる構造がある。

**推奨**　描画側で解放すべき資源の実行スレッドを確定する。各資源の解放と登録解除は個別に試み、最初の例外に後続の失敗を添えて報告する。例外を注入した試験で、全出力の解放回数、ビュー一覧、再度閉じたときの動作を確認する。

### 2.5 窓の初期化例外

[View.Builder.openWindow](../../core/src/main/java/io/github/bulixengine/host/View.java#L509) は初期化の例外を呼び出し元に返すと規定する。[ViewWindowTest の模擬窓](../../core/src/test/java/io/github/bulixengine/common/ViewWindowTest.java#L324) を使い、初期化から `CancellationException` を投げたところ、初期化の実行を確認したうえで `openWindow` が正常復帰した。

[ViewWindow.setupFailure](../../core/src/main/java/io/github/bulixengine/common/ViewWindow.java#L101) はこの例外を一律に終了に伴う取り消しと扱う。利用者の初期化が投げた例外と、初期化前に窓を閉じた場合の取り消しを区別し、両方を試験する。

## 3. 公開 API の互換性

7F 直前から対象コミットまでの[署名表](../../core/src/test/resources/api-signatures.txt)の差分は 196 行追加、6 行削除。比較対象はいずれも開発中の版であり、配布済み alpha との互換性判定は [M6f-8](../plan/PUBLIC_API_DESIGN.md#m6f-8) で行う。

| 変更 | 影響と推奨する確認 |
| --- | --- |
| `ImageSource.load` の戻り値を `SurfaceImage` から `HostImage` へ変更 | JVM 上のメソッド記述子が変わり、旧バイナリの呼び出し側と実装側の両方が影響を受ける。外部利用例に独自の画像提供実装を含める |
| `HostDrawSlot` に `id`、`HostDrawing.Texture` に `bottomUp` を追加 | 旧コンストラクタが消失。直接生成する利用例とファクトリ経由の利用例を区別する |
| `ExtensionResources.fonts` を抽象メソッドとして追加 | 外部実装に対応が必要。エンジンだけが実装する型かを明示する。外部実装を許す型は既定動作を定義できるか検討する |
| `Invalidation.images` を抽象メソッドとして追加 | `Invalidation` は `@ApiStatus.NonExtendable`。利用者が実装する型とレビュー上の扱いを分ける |
| `ViewLifecycleListener` に文書の通知を追加 | default メソッドのため既存実装への追加負担は小さい。通知順・スレッド・例外時の保証は別途検査する |

[HostTextRun](../../core/src/main/java/io/github/bulixengine/extension/HostTextRun.java#L25) は 14 要素のうち boolean が 5 個連続する。[ApiSignatureTest.signatureOf](../../core/src/test/java/io/github/bulixengine/api/ApiSignatureTest.java#L89) はコンストラクタの型を記録し、メンバーを名前順に並べる。例えば `bold` と `italic` を入れ替えても引数型の列とアクセサ一覧は変わらず、呼び出し側で値の意味だけが逆転し得る。

- `getRecordComponents()` で要素名と型を宣言順に記録し、同じ型の入れ替えを検知する試験を足す。
- 公開定数の値と sealed 型の許可リストも比較対象にする。署名表の更新時には変更の影響を人が確認する。
- `platform` はエンジンと公式装置モジュールの対応版を示す。`inspect` の診断型は試験的で、MOD 本番の [InGameProfiler](../../mod/src/main/java/com/nishiyu/enderframelib/client/InGameProfiler.java#L103) が使用している。候補更新時の動作確認に計測の開始・取得・リセットを含める。

## 4. 配布物と分割時のリスク

### 4.1 同じ版番号で異なる JAR を確認

レビュー時に残っていた次の 2 ファイルを `Get-FileHash` と `javap` で比較した。いずれもファイル名は `bulix-core-2.0.0.jar` だった。

| 項目 | `core/build/libs` | `build/repo/io/github/bulixengine/bulix-core/2.0.0` |
| --- | --- | --- |
| SHA-256 先頭 12 桁 | `51BB19E1448B` | `1DD8E3D812E0` |
| `ImageSource.load` の戻り値 | `HostImage` | `SurfaceImage` |
| `View.Builder.openWindow(Consumer)` | あり | なし |
| `View.Builder.lifecycleListener` | あり | なし |

ローカル Maven 側の POM には `fastutil:8.5.12` も残っていた。古い成果物の残存を確認したもので、現行ソースを再公開した場合の依存は未検証。

**推奨**　候補ごとに固有の版と空の Maven 公開先を用意する。5 成果物の座標、元コミット、JAR・POM・Gradle Module Metadata の SHA-256 を記録し、各試験が解決したファイルと照合する。候補を差し替えた場合は、その候補で判定を取り直す。

### 4.2 JPMS と依存方向

- **起動と診断**　`host.EnginePlatform` と `inspect.InspectableView` を非公開パッケージへ移すと、[BulixEngine](../../core/src/main/java/io/github/bulixengine/host/BulixEngine.java#L123) と [Inspector](../../core/src/main/java/io/github/bulixengine/inspect/Inspector.java#L25) からの参照が [PublicApiLeakTest](../../core/src/test/java/io/github/bulixengine/api/PublicApiLeakTest.java#L57) の禁止規則に触れる。公開署名への内部型混入を防ぎつつ、起動と診断をどう接続するかを先に決める。
- **公式モジュール間の参照**　LWJGL と desktop は GL の実装型を、desktop は Vulkan の実装型も使用する。必要な相手だけにパッケージを公開する限定付き `exports` を検討し、一般利用者から内部型を参照できないことをコンパイル試験で確認する。
- **サービスの発見**　GPU、窓、動画復号、OS 呼び出しに加え、DOM、Canvas、色、画像、カラー字形、起動処理にも `ServiceLoader` がある。`uses`・`provides` とクラスパス用の `META-INF/services` を照合し、実際の起動と描画まで試す。

### 4.3 GL テストの移動

移動元の `core/src/test/java/io/github/bulixengine/gl` には 35 ファイル、`@Test`・`@ParameterizedTest` の宣言が計 208 件ある。これはソース上の数であり、実行件数は別に集計する。

| 移動時の注意点 | 必要な対応 |
| --- | --- |
| [core-gl のビルド設定](../../core-gl/build.gradle#L25) に JUnit や試験補助の設定がない | JUnit、core の testFixtures、LWJGL とネイティブ依存、ゴールデン画像などの資源を試験用に設定する。内部型を使う試験のために本番の公開範囲を広げない |
| [CrossFrameStateRatchetTest](../../core/src/test/java/io/github/bulixengine/core/CrossFrameStateRatchetTest.java#L62) は core の試験だけを探索 | `core-gl` を探索先と [Gradle の試験入力](../../core/build.gradle#L120) に追加し、[持ち越し状態の台帳](../../core/src/test/resources/cross-frame-state.txt#L106) から試験を引けることを確かめる |
| [通常 CI](../../.github/workflows/build.yml#L57) は `:core:test` を指定 | `:core-gl:test` を明示し、移動前後で試験名、実行・スキップ件数、タイミング試験の扱いを比較する |

### 4.4 MOD 単独ビルドと同梱

Java の内部参照を解消した後も、[mod/build.gradle](../../mod/build.gradle) はエンジンのチェックアウトを前提にしている。

| 行 | 残っている依存 |
| --- | --- |
| 19–21、119–121 | `evaluationDependsOn` と NeoForge の起動に渡すエンジンの `sourceSets` |
| 136–140 | core・gl・lwjgl のプロジェクト依存 |
| 191、214、236 | サービスの結合・JAR への収録・検証でエンジンのソースと出力を直接参照 |

7H ではエンジンのソースが見えない作業場所で、依存置換を切り、版指定した候補 JAR から組み立てとサービス検査を行う。明示モジュールを単純に展開すると各 JAR の `module-info.class` が衝突する。分割前に同梱方式の成立を確認し、正式な jarJar 移行と独立 CI の判定は M6a-5 で行う。

また、[MOD 本番の内部参照検査](../../mod/src/test/java/com/nishiyu/enderframelib/ModHealthRatchetTest.java#L233) は主に `core` と `common` を対象にしている。[テスト・開発用コードの検査](../../mod/src/test/java/com/nishiyu/enderframelib/ModHealthRatchetTest.java#L433) と同様に、公開パッケージの許可リストとクラスファイル検査を本番にも適用し、移動後の `internal` も検出する。

### 4.5 外部利用例と WPT の実行経路

- [ConsumerCheck](../../scripts/consumer-check/src/main/java/example/consumer/ConsumerCheck.java) は内部の `GpuBackends` と `StandaloneViewer` に依存し、GPU 経路の `IllegalStateException` を一律でスキップする。公開の `GpuBackendProvider`・`WindowSystem` を使い、装置がない場合と初期化・描画の失敗を分けて記録する。
- [外部利用例のビルド](../../scripts/consumer-check/build.gradle#L14) は Java 21 を使用する。Java 21 と 25、クラスパスとモジュールパスの組み合わせを分ける。POM と JAR だけを使う試験では Gradle Module Metadata への切り替えを無効にする。
- [wptJs のビルド](../../core/build.gradle#L588) はコンパイル時と実行時に `sourceSets.main.output` を追加している。3C の再検証ではエンジン本体の出力ディレクトリと試験補助を外し、候補 JAR で同じ一覧を実行する。配布物と利用者の実行時依存への GraalJS・WPT 実行環境の混入も確認する。

## 5. 推奨する作業順と分割の判定

以下はレビューに基づく作業案である。正式な完了条件は [7H](../plan/PUBLIC_API_DESIGN.md#m6f-7h) と[共通判定](../plan/ENGINE_REARCHITECTURE_PLAN.md#checks) に従う。

1. **終了と例外**　親子の終了、文書の通知、資源解放、窓の初期化失敗を回帰試験にし、両実行方式で修正する。
2. **動画**　要素ごとに再生を分離し、同じ URL の複数要素と文書交換を検証する。
3. **公開契約**　record の宣言順、外部実装への影響、`platform` の対応版、`inspect` の範囲を確認する。
4. **JPMS**　内部の接続方法を決め、5 モジュールとサービスを明示化する。GL テストの移動と CI・台帳の更新を同時に行う。
5. **候補の固定**　5 成果物を一度公開し、依存検査、外部利用例、Java 21・25 の窓、3C を同じ候補で検証する。
6. **MOD 単独検証**　配布 JAR、全件試験、開発用サンプル、GameTest、[7C〜7G のゲーム内操作](../plan/ENGINE_REARCHITECTURE_PLAN.md#mod-progress) を確認する。サーバーとクライアントの結果を分ける。
7. **最終判定**　Linux CI、WPT 合格一覧、性能・メモリを含む共通判定を確認し、候補の識別情報、環境、結果、未実行項目を[本編 §4](../plan/ENGINE_REARCHITECTURE_PLAN.md#gates) に記録する。未実行の項目は合格に含めない。

## 6. 実行した試験と未確認の範囲

既存のビルド済みクラスを使い、JShell から JUnit Platform Launcher で対象の 10 クラスを実行した。以下は最終実行の結果である。§2 の追加再現は別途 JShell で行い、リポジトリのテストには追加していない。

| テストクラス | 合格 / 実行 |
| --- | ---: |
| `ApiSignatureTest` | 3 / 3 |
| `ViewOwnershipTest` | 10 / 10 |
| `DocumentLifecycleContractTest` | 4 / 4 |
| `VideoAudioContractTest` | 6 / 6 |
| `ViewWindowTest` | 10 / 10 |
| `ApiSampleTest` | 4 / 4 |
| `PublicApiLeakTest` | 4 / 4 |
| `OfficialModulesUsePublicFacesTest` | 2 / 2 |
| `PlatformContractTest` | 8 / 8 |
| `PublicApiMigrationTest` | 7 / 7 |
| **合計** | **58 / 58** |

対象試験の失敗・スキップは 0 件。公開 API 移行台帳は 251 行、対象は 355 型で、M6f-7 に属する内部用の行は 2 行だった。

**今回のレビューで未実行**　クリーンビルド、候補の再公開、候補を使う外部利用例・3C・MOD 単独ビルド、全件回帰試験、性能・メモリ測定、Linux CI、Java 25、実 GPU・実際の窓、GameTest、Minecraft クライアントの操作。今回の結果だけでは分割の開始条件を満たしたとは判定できない。
