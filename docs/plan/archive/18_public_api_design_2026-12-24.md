# 記録 18: 公開 API の設計書の全文（BX-375 まで。計画書へ統合した時点。2026-12-24）

> 読み物で、指示ではない。今の契約は [再設計計画の §2.5](../ENGINE_REARCHITECTURE_PLAN.md#public-api)。 中のリンクは、同じ時点の記録どうしを指すように直した。

---

# Bulix 公開 API 設計（BX-262）

2026-12-19 作成・2026-12-22 改訂。公開 API の契約と試験方法を定める。実施順と進捗は[本編 §3.1](16_rearchitecture_plan_2026-12-24.md#mod-progress)、分割と公開の条件は[§3.6](16_rearchitecture_plan_2026-12-24.md#ga)、候補ごとの結果は[§4.1](16_rearchitecture_plan_2026-12-24.md#candidate-results)で管理する。

[公開範囲](#bx-359) ｜ [所有権](#bx-360) ｜ [Web](#bx-361) ｜ [描画と入力](#bx-362) ｜ [拡張](#bx-363) ｜ [Java UI](#bx-364) ｜ [公式利用者](#bx-365) ｜ **[分割前の検証 BX-367](#bx-367)** ｜ [alpha の前に決める形](#bx-373) ｜ [動作の契約](#bx-374) ｜ [複数行の編集](#bx-375) ｜ [alpha 後に足す口](#bx-376) ｜ [alpha 後の互換性](#bx-358)

実装済みの段の移行手順、旧型の対応、実装例と試験結果は[記録 13](13_public_api_implementation_2026-12-21.md)に移した。契約と実装の差は [BX-367A](#bx-367-1)〜[BX-367D](#bx-367-4) で解消した。

**利用例**　同じエンジン上で、通常の HTML と、ホストの独自要素を含む文書を開く。下例は呼び手が論理処理と描画を駆動する方式。時刻は両面で同じ単調時計のミリ秒を渡す。

```java
try (var engine = BulixEngine.builder().build();
     var app = engine.createView().size(800, 600)
         .html("<button id='save'>保存</button>").build();
     var game = engine.createView().size(800, 600)
         .extension(new MinecraftExtension(client))
         .html("<mc-entity id='avatar'></mc-entity>").build()) {
    var window = app.window();
    var button = window.getDocument().querySelector("#save");
    button.addEventListener("click", e -> button.setTextContent("保存済み"));
    window.requestAnimationFrame(t -> button.getClassList().add("ready"));
    app.frame(nowMs, false);
    game.frame(nowMs, false);
}
```

<a id="bx-359"></a>

## BX-359　公開範囲と依存方向

`io.github.bulixengine` 配下の公開パッケージを次のように分ける。手書きと CSS 生成コードに同じ規則を適用する。[移行台帳の記録](13_public_api_implementation_2026-12-21.md#bx-359)

| 公開面 | 型・責務 | 許す依存と安定度 |
| --- | --- | --- |
| `web` | DOM・HTML の要素の型・CSSOM・Window・観測者・メディア操作 | 他の公開面に依存しない。安定 |
| `ui` | Signals、部品、生成した型付き CSS | `web` のみ。安定 |
| `host` | `BulixEngine`・`View`、入力、フレーム、出力、寿命、資源予算 | `web`・`extension`・必要な装置の契約。安定 |
| `extension` | 要素・振る舞い・描画内容・資源の提供。旧 `api.spi.ElementProvider` の後継 | `web` と自身の値型。安定 |
| `platform` | 装置、窓、転送、書体・動画の復号と、開いた物を逆の順に閉じる部品 `OwnedResources`（BX-382）。旧 `VideoDecoder` 等 | 低水準の値型と実装者向けの契約。版は `bulix-core` と同じで、公式の装置は同じ版とだけ組む（5 成果物の記述子が版を持ち、利用者が実行時に照合できる。[BX-368A](#bx-367-7)）。外の実装者には小版で既定の実装を持つメソッドだけを足す（[BX-367C](#bx-367-3)） |
| `inspect` | スタイル、断片、シーン、計測の読み取り | `web`・`host`。試験中 |
| `testing` | 入力台本・差分・再生（BX-362B で `api.testing` から移した） | 上記の公開面のみ。試験中（基準と報告の書式を初回の公開では固めない。[BX-367C](#bx-367-3)） |
| `internal` | `core.*`・`common.*` の実装と公開契約への変換 | 外部公開しない。互換性保証外 |

公開署名に内部型を出さない。安定した型の署名には試験中の診断型や装置の実装型を含めない。公開クラスの実装から起動・診断に必要な参照だけを、export しない橋 `io.github.bulixengine.internal` への呼び元と型の組で指定する（[BX-367D](#bx-367-4)）。5 成果物は明示の JPMS のモジュールで、export は上表の公開面だけ。公開面の依存方向はクラスパスでも検査する。

<a id="bx-360"></a>

## BX-360　エンジン・ビュー・文書の所有権

- `BulixEngine` は子ビューと自分で作った装置を管理する。専用エンジンを持つビューを閉じると、そのエンジンも閉じる。呼び手から借りたエンジン・装置と他のビューは残す。
- ビューは寸法、DPR、入力、描画先、時計、拡張、資源の解決と予算の配分を持つ。共有する資源の鍵には解決元と版を含める。2 面のうち片面を再読込・終了しても他面の結果は変わらない。
- `load` で旧文書のタイマー・rAF・購読・要素状態・書体を片付け、旧世代への遅延通知を捨てる。ビューの設定とビューに明示したモデルを維持する。
- 論理処理はビューごとに直列に実行する。既定は呼び手が駆動し、ワーカー方式では `view.post` で DOM の仕事を渡す。DOM は論理側、装置は描画側で扱う。ホストの仕事とページのマイクロタスクを区別する。[既存の契約試験](13_public_api_implementation_2026-12-21.md#bx-360)・[終了時の補強](#bx-367-1)

<a id="bx-361"></a>

## BX-361　Web の型と動作

| 段・実装記録 | 維持する契約と制限 |
| --- | --- |
| <a id="bx-361a"></a>[BX-361A](13_public_api_implementation_2026-12-21.md#bx-361a) | Web IDL と Java の型・メンバーの対応を記録し、未登録・未検査・理由のない表記差を 0 にする。 |
| <a id="bx-361b"></a>[BX-361B](13_public_api_implementation_2026-12-21.md#bx-361b) | DOM の同一性、コレクション、例外、イベント順、変更直後の CSSOM を公開 Java API で検査する。 |
| <a id="bx-361c"></a>[BX-361C](13_public_api_implementation_2026-12-21.md#bx-361c) | 試験専用 GraalJS から公開 API を呼び、固定版 WPT 原文を実行する。候補での再実行は [BX-367F](#bx-367-6)。iframe 等への拡張は BX-214G。 |
| <a id="bx-361d"></a>[3D](13_public_api_implementation_2026-12-21.md#bx-361d) | 一般属性と HTMLElement のプロパティを対応させ、タイトル・アクセスキー・フォーカス・方向を検査する。 |
| <a id="bx-361e"></a>[BX-361E](13_public_api_implementation_2026-12-21.md#bx-361e) | `contenteditable` の編集・選択・キャレットを DOM と照合する。 |
| <a id="bx-361f"></a>[BX-361F](13_public_api_implementation_2026-12-21.md#bx-361f) | ビュー内のドラッグのイベント順・転送・編集を検査する。見本の基準画素は Windows、他の OS は DOM の結果を比較する。 |
| <a id="bx-361g"></a>[BX-361G](13_public_api_implementation_2026-12-21.md#bx-361g) | OS とのドラッグは Win32・Wayland が双方向、GLFW は受信のみ。保護中は内容を読まない。実際のドロップは [BX-367F](#bx-367-6) で記録する。 |
| <a id="bx-361h"></a>[BX-361H](13_public_api_implementation_2026-12-21.md#bx-361h) | 要素の言語と文書の既定言語を書体・字形へ渡す。WPT の言語条件は[本編 §4.3](16_rearchitecture_plan_2026-12-24.md#wpt-gates)に従う。 |

<a id="bx-362"></a>

## BX-362　描画・入力・診断の時点

- <a id="bx-362a"></a>[BX-362A](13_public_api_implementation_2026-12-21.md#bx-362a)　`frame` と `stepLogic`・`render` の分離駆動で確定したフレームと描き終えたフレームを区別する。補間中の当たり判定は描いた時刻の位置に合わせる。
- <a id="bx-362b"></a>[BX-362B](13_public_api_implementation_2026-12-21.md#bx-362b)　入力受付時の判定と論理処理後の結果を分け、フォーカス・押下・編集状態を公開する。
- <a id="bx-362c"></a>[BX-362C](13_public_api_implementation_2026-12-21.md#bx-362c)　`Inspector.of(view)` に診断を集める。無効時に診断のための走査や起床を増やさない。行をまたぐインラインの箱は外接矩形 1 つを返す。GPU 共有には不透明なハンドルを使う。

<a id="bx-363"></a>

## BX-363　拡張

- <a id="bx-363a"></a>[BX-363A](13_public_api_implementation_2026-12-21.md#bx-363a)　拡張はエンジンの既定、ビューの指定の順で明示登録する。標準 HTML/CSS の意味を保ち、ビュー間で状態を混ぜない。
- <a id="bx-363b"></a>[BX-363B](13_public_api_implementation_2026-12-21.md#bx-363b)　独自構文は解析前の `DocumentTransform`、資源は登録した解決元で扱う。変換失敗時は旧文書を維持して `onLoadFailed` で知らせる。
- <a id="bx-363c"></a>[BX-363C](13_public_api_implementation_2026-12-21.md#bx-363c)　論理側が採寸と属性を確定し、描画側は `HostDrawSlot` の写しを使う。版と解放は要素ごとに扱う。

<a id="bx-364"></a>

## BX-364　Java UI と型付き CSS

- <a id="bx-364a"></a>[BX-364A](13_public_api_implementation_2026-12-21.md#bx-364a)　Signals の購読と効果を `Mount` の寿命に結び、再描画・終了・文書交換で外す。利用者が直接登録した購読は利用者が外す。
- <a id="bx-364b"></a>[BX-364B](13_public_api_implementation_2026-12-21.md#bx-364b)　`PropertySpec` から型付き CSS を生成し、文字列の宣言と算出値を照合する。DOM で追加・変更した `<style>` は [3D](#bx-361d) の作者スタイルシートと同じ経路で反映する。

<a id="bx-365"></a>

## BX-365　公式モジュールと MOD の配布検証

公式の装置モジュールと MOD は公開 API を使う。移行時の実装・自動試験の記録を下表から参照できる。候補で確認する操作は [BX-368](#bx-367-7) に集約する。

| 実装記録 | 維持する境界 |
| --- | --- |
| <a id="bx-365a"></a>[BX-365A](13_public_api_implementation_2026-12-21.md#bx-365a)・<a id="bx-365b"></a>[BX-365B](13_public_api_implementation_2026-12-21.md#bx-365b) | GPU・窓・転送は `platform`、画面操作は `host` を通す。 |
| <a id="bx-365c"></a>[BX-365C](13_public_api_implementation_2026-12-21.md#bx-365c)・<a id="bx-365d"></a>[BX-365D](13_public_api_implementation_2026-12-21.md#bx-365d)・<a id="bx-365e"></a>[BX-365E](13_public_api_implementation_2026-12-21.md#bx-365e) | セッションは `View` を使う。束縛と操作、文書変換、サーバーの木の同期は MOD が担当する。 |
| <a id="bx-365f"></a>[BX-365F](13_public_api_implementation_2026-12-21.md#bx-365f)・<a id="bx-366"></a>[BX-366](13_public_api_implementation_2026-12-21.md#bx-366) | Minecraft の書体・描画・通信規則・音源は MOD が提供する。標準の Canvas・動画の再生と文書の寿命はエンジンが管理する。 |
| <a id="bx-365h"></a>[BX-365H](13_public_api_implementation_2026-12-21.md#bx-365h) | MOD 本番・テスト・開発用コードの内部参照を各 0 に保つ。ビルドの独立性は [BX-367E](#bx-367-5) で検証する。 |
| <a id="bx-365g"></a>[BX-365G](13_public_api_implementation_2026-12-21.md#bx-365g)・<a id="bx-365i"></a>[BX-365I](13_public_api_implementation_2026-12-21.md#bx-365i) | Bulix 単独の fastutil 依存は 0。公開の `View.Builder.openWindow(setup)` で初回表示前にビューを初期化する。 |

<a id="bx-367"></a>

### BX-367　公開契約の修正と分割前の配布検証

**前提**　BX-366・BX-365H・BX-365G・BX-365I の実装と、公式 4 モジュールの本番、MOD の本番・テスト・開発用コードの内部参照 0 を確認する。事前レビュー（分割前の `2a6b3aa9`） の再現例は既存のビルド済み JAR で得た。クリーンビルドで再現し、修正前に失敗する試験を残す。試作の結果と配布候補の合否は分ける。

[1 終了](#bx-367-1) → [2 動画](#bx-367-2) → [3 公開契約](#bx-367-3) → [4 JPMS](#bx-367-4) → [5 MOD 単独](#bx-367-5) → [6 候補固定](#bx-367-6) → [7 実機](#bx-367-7) → [8 分割判定](#bx-367-8)

<a id="bx-367-1"></a>

#### BX-367A　終了・解放・初期化失敗

`ViewOwnershipTest`・`DocumentLifecycleContractTest`・`VideoAudioContractTest`・`ViewWindowTest` に次の例を追加する。呼び手方式とワーカー方式の両方を試し、並行処理の順序はラッチで制御する。

| 失敗を起こす操作 | 守る契約 |
| --- | --- |
| 複数ビューのうち 1 面の `post` 内で自分または親を閉じる | 論理処理中の自己終了を `IllegalStateException` で拒否する。親の終了フラグや他の子の状態を変える前に判定し、外からの再試行で全て閉じる。 |
| 実行中の仕事と別スレッドの終了を重ねる | 終了要求と解放完了を区別する。正常終了では `onClosed → onDocumentDetached → close 復帰` の順とし、復帰後の通知は 0。待機に上限を設ける場合は未完了を失敗として伝え、再試行の方法を Javadoc と試験で定める。 |
| 最初の通知先や出力の解放で例外を投げる | 文書ごとに後続の各リスナーまで 1 回通知する。音声の終了は描画スレッドで実行する。各出力、描画器、画像・動画、書体、登録解除を個別に試み、最初の失敗に後続の失敗を添える。借りた装置は閉じない。 |
| 窓の初期化から `CancellationException` を投げる | 初期化前に窓を閉じた場合と区別する。利用者の初期化例外を呼び出し元へ返し、窓のビューと専用エンジンを閉じる。 |

**完了条件**　並行終了・二重終了・例外注入でも通知欠落と二重解放が 0。終了完了後に `engine.views()` に子が残らず、共有装置は子の処理を終えてから解放する。公開 Javadoc と試験が一致する。

**実装（2026-12-21・完了）**　ソースの回帰試験で、修正前のコードに追加試験を当てて失敗を確認してから直した。候補での再確認は [BX-367F](#bx-367-6)。

| 決めたこと | 実装と試験 |
| --- | --- |
| 終了の要求と解放完了を分ける | `View#isClosed` は要求の時点で true。`close` は今動いている論理の側の仕事と文書の切り離しを待ってから解放し、`onClosed → onDocumentDetached → 復帰`。待ちに時間の上限は置かない（実時計を読まない）。割り込まれたら解放せずに `IllegalStateException` を投げ、呼び直すと続きを待つ。呼び手方式で片付ける者が居なければ待つ側が実行列を片付ける（`LogicLoop#await`）。`DocumentLifecycleContractTest#closingWhileATaskRunsWaitsForItAndDetachesBeforeReturning`（2 本の並行終了を含む）・`#anInterruptedCloseReleasesNothingAndARetryFinishes` |
| 論理の側からの終了 | 自分のビューと親のエンジンの終了は、親子の状態を変える前に断る。別のビューは閉じてよい。エンジンは子が全て一覧から抜けるまで装置と作業スレッドを止めず、閉じ終えていない子が残れば投げて呼び直しで続ける。`ViewOwnershipTest#closingFromALogicTaskIsRefusedWithoutChangingStateAndARetryFromOutsideClosesEverything`・`#anEngineCloseInterruptedWhileAChildIsBusyKeepsItsDevicesAndARetryFinishes` |
| 通知と解放の失敗 | 文書と終了の通知は購読ごとに試し、文書の入れ替えと解放を止めない。失敗は閉じ終えた後、または入れ替えの仕事の終わりに、最初の例外へ後続を添えて投げる。呼び手方式で最初の文書の通知が投げたら、`build` はビューを閉じてから投げる。出力・描画器・画像と動画と音声・書体・実行列・一覧からの登録解除を個別に試す（手順は `common.ViewLifecycle`、失敗の集約は `common.CloseFailures`）。`DocumentLifecycleContractTest#aThrowingListenerDoesNotStopTheOthersAndCloseStillReleasesEverything`・`#aThrowingListenerDoesNotStopADocumentSwap`・`VideoAudioContractTest#aThrowingAudioOutputDoesNotStopTheRestOfTheRelease` |
| 音声の出口を閉じるスレッド | 描画の側の仕事（描く・大きさの変更・出力を開く）と解放を 1 つの錠で重ねない。描画の側のスレッドで閉じればそのスレッドで、別のスレッドから閉じれば描いているフレームが終わってから閉じるスレッドで `AudioOutput#close` を呼ぶ。描画の側が以後呼ばれない場合にも閉じられるよう、描画のスレッドへの受け渡しはしない（`AudioOutput#close` の Javadoc）。`VideoAudioContractTest#theOutputIsClosedOnTheClosingThreadAndNeverDuringAFrame` |
| 初期化の取り消し | `View#post` の仕事が投げた `CancellationException` は失敗として `CompletionException` で包み、閉じて取り消した仕事と分ける。`openWindow` は利用者の例外をそのまま投げる。`ViewWindowTest#aCancellationThrownBySetupReachesTheCallerAndIsNotMistakenForClosing` |

<a id="bx-367-2"></a>

#### BX-367B　動画の要素ごとの独立再生

`<video>` の再生は文書ごと、要素ごとに持つ。URL は取得元を示す。同じ `src` の再生を共有すると記した `HTMLMediaElement` の説明を直す。文書世代と要素を識別できる鍵を DOM の操作、シーン、描画、復号・音声出力、保持・解放まで通す。`src` の変更でも古い再生と遅延結果を切り離す。フレーム間で保持する状態を本編 §2.3 と `cross-frame-state.txt` に登録する。

**完了条件**　模擬デコーダと音声出力で同じ URL の 2 要素を同一ビューと別ビューで試す。片方の一時停止・シーク・消音・削除が他方の画素・再生位置・音声を変えない。同じ URL への文書交換で旧再生が各 1 回終了し、新しい要素が独立に再生する。最終終了後の再生・出力・不要な起床は 0。ゲーム内の位置と音ずれは [BX-368](#bx-367-7) で確認する。

**実装（2026-12-21・完了）**　公開 API だけの回帰試験 `VideoElementPlaybackTest`（7 件）を先に書き、修正前のコードで 5 件の失敗を確認してから直した（`src` の変更と遅れた開き、外して戻した要素の 2 件は修正前も合格。契約として残す）。候補での再確認は [BX-367F](#bx-367-6)、ゲーム内は [BX-368](#bx-367-7)。

| 決めたこと | 実装と試験 |
| --- | --- |
| 再生の鍵は要素と `src` の組 | 要素が今の `src` ごとに再生の状態 `core.media.MediaPlayback` を持つ（`HtmlElement#mediaPlayback`。`src` が替われば新しい実体）。ビューの表 `MediaControls`（`src` を鍵に 256 件）は削除した。箱を作るときに参照を描画の値の写し `DomValues#media` へ写し、描画の命令 `VideoContent#playback`・シーン `SceneVideo#key` を通して、`ImageProvider` の再生・音の流し先・保持（`retainMedia`）の鍵にする。文書の世代は要素の実体が分ける（文書を替えれば要素も替わる）。GIF の画像は要素の再生を持たず、URL ごとに 1 本を分け合う。`#twoElementsWithTheSameUrlInOneViewAreControlledIndependently`・`#theSameUrlInTwoViewsIsIndependent` |
| 文書の交換・削除・`src` の変更 | 確定したシーンの動画の鍵に無い再生は、文書の差し替え・要素の削除・`src` の変更で 1 度だけ閉じ、音の出口も閉じる。開いている途中で閉じた再生は、遅れて開き終えた流れをすぐ閉じて描かない。新しい `src` の再生は止めていない・先頭・等速から始める。外して戻した要素は今の位置から続ける（`MediaPlayback#reopened`）。`#replacingTheDocumentWithTheSameUrlEndsTheOldPlaybackOnceAndStartsAFreshOne`・`#changingTheSrcEndsTheOldPlaybackAndDropsItsLateOpen`・`#aRemovedAndReinsertedElementContinuesFromItsPosition`・`MediaElementApiTest#anElementHasOnePlaybackPerSrcAndANewSrcStartsFresh` |
| 終了後と起床 | 両方止めた・閉じた再生のために起こさない（`untilNextFrameMs` が無限）。最後に閉じた後は流れも出口も呼ばない。`#afterTheLastCloseNothingPlaysWritesOrWakes` |
| 同時に開く再生の上限 | 要素ごとに開くので、上限（16）を越えた要素は閉じた再生が出るまで「再生できない」の画を描く。以前の上限（8）は越えると全て閉じて開き直し、要素ごとの鍵では毎フレーム開き直しを繰り返すため改めた |
| URL の `@` | 復号の口へ渡す URL の末尾の `@…` を「同じ動画を別々に流す印」として外す処理を削除した（`clip@2x.mp4` が別の URL になった）。`#anUrlWithAnAtSignIsOpenedAsWritten` |
| 公開の説明 | `HTMLMediaElement` の Javadoc を要素ごとの独立再生・`src` の変更・文書の交換・削除の契約に直した。フレームをまたぐ状態は本編 §2.3 と `cross-frame-state.txt`（`MediaPlayback`・`NodeRare#media`・`ImageProvider$Standard#videos,sounds`）に登録した |

<a id="bx-367-3"></a>

#### BX-367C　署名・値・実装者の契約

1. 公開インターフェースを利用者が実装する型とエンジン専用の型に分類する。後者には `@ApiStatus.NonExtendable` 等で意図を示す。抽象メソッドの追加、戻り値の変更、コンストラクタの変更を呼び出し側と実装側の両方からレビューする。
2. `ApiSignatureTest` に record 要素の名前・型・宣言順を記録する。`HostTextRun` の同型引数を入れ替えると検出できることを試す。要素追加による分解パターンへの影響、配列の所有権・比較方法、公開定数と sealed 型の許可リストも確認する。将来の拡張が多い型だけ形を再検討する。
3. `SurfaceImage` の画素数を `long` で照合し、65,536 × 65,536 と空配列を拒否する。`HostDrawSlot` は正の画素寸法、非 null の ID、変更できない属性の写しを保証する。
4. `GpuBackendProvider` と `WindowSystem` の `priority()` は大きいほど優先する。公式実装の値と比較処理を一緒に変更し、GL 優先など既存の選択結果と明示指定を保つ。
5. 初出の版、`testing` の安定度、`platform` と公式装置の対応版、`inspect` の試験範囲を契約と注釈でそろえる。初回の候補では公式 5 成果物を同じ版で検証する。

**完了条件**　署名差分を人が確認し、変更理由・影響・利用例を記録する。スレッド、所有者、寿命、例外時の動作を Javadoc と契約試験で照合し、初回公開に必要な構造変更をここで決める。

**実装（2026-12-21・完了）**　先に試験を書き、修正前のコードで `SurfaceImage` の溢れ・GPU の優先度の向き・窓の系の同順・署名の表（宣言順と許可リストを持たない）の 4 件が落ちることを確かめてから直した。署名の表の差分（453 行の追加・277 行の削除。大半は下の印の追加）は、下表の変更だけであることを確認した。候補での再確認は [BX-367F](#bx-367-6)。

| 決めたこと | 実装と試験・影響 |
| --- | --- |
| 実装する者の分類 | 実装・継承できる公開の型 142（内部の 3 型を除く）のうち、外が実装する 42 型（利用者 23・装置 19）を台帳 `api-implementers.txt` に理由つきで載せ、残る 100 型（`web` の 76 型・`View` ほか。印の無かった 92 型に足した）に `@ApiStatus.NonExtendable` を付けた。どちらか一方であることを `ApiImplementersTest#everyImplementableTypeIsEitherListedOrNonExtendable` が見張り、署名の表の型の行に `[実装: 利用者\|装置\|エンジン]` を出す（抽象メソッドの追加が実装者を壊すかを差分で見る）。`web` の辞書のうち親の 3 型（`EventInit`・`EventListenerOptions`・`BlobPropertyBag`）は sealed、子と `DOMException`・`FormData`・`MutationObserverInit` は final にした（影響: 利用者の継承は不可。生成と読み書きは変わらない） |
| 署名の表 | record の要素を型と名前で宣言の順に、列挙の定数を宣言の順に、sealed の許可リストを型の行に、公開の定数（基本型・文字列）の値を書く。`ApiSignatureTest#swappingTwoRecordComponentsOfTheSameTypeChangesTheSignature`（`HostTextRun` と同じ形の `bold`・`italic` の入れ替え）・`#permittedSubclassesEnumOrderAndConstantValuesAreCaptured`。印はソースから読む（JetBrains の注釈は実行時に見えない。`ApiMarks`） |
| 描き手へ渡す値の形 | 項目が増える `HostTextRun`（14 項目）と `HostDrawSlot`（8 項目）を record から final の値クラスへ変え、名前で値を決める `builder`・`toBuilder` と読み取りだけを公開した（項目を足してもコンストラクタと分解のパターンが変わらず、同じ型の項目を取り違えない）。比べ方は値。読み取りのメソッドの名前は同じなので、描き手（MOD の `McHostFont`・`McContent` を含む）は直さずに済む。影響: 正準のコンストラクタと record の分解のパターンは無くなった。利用例 `HostTextRun.builder("Hi", "minecraft").fontSize(9f).bold(true).size(12f, 9f).pixelSize(24, 18).build()`。ほかの record（`HitResult`・`EditState`・報告の record など）は record のままとし、項目の追加は主版で行う |
| 値の制約 | `SurfaceImage` は画素の数を `long` で照合する（65,536 × 65,537 や 65,536 × 65,536 と足りない・空の配列を拒否）。`HostDrawSlot` は画素の寸法 1 以上・非 null の `id`・有限で 0 以上の内容の大きさ・変更できない属性の写し（`Map.copyOf`。エンジンは版が変わるときだけ写す）を保証する。`HostTextRun` は非 null の文字と書体名、有限で負でない大きさ。`ExtensionValuesTest`（9 件） |
| 配列を持つ値 | 配列を持つ公開の record 5 型の比べ方を Javadoc に書いた（`SurfaceImage`・`EncodedImage`・`ViewFont`・`GpuBindings` は写さずに参照の同一性で比べる）。`VertexLayout` は作るときと読むときに写し、中身で比べる（公開の定数 `SCENE3D` の配列を外から書き換えられた）。`ApiImplementersTest#recordsWithArraysDocumentThatTheyCompareByIdentity`・`ExtensionValuesTest#aVertexLayoutCopiesItsAttributesAndComparesThemByContent` |
| `priority()` の向き | `GpuBackendProvider` も `WindowSystem` と同じく大きいほど先、同じなら名前順にした。公式の値は GL 20・Vulkan 10 に入れ替え、AUTO が GL を先に試す結果と `gpu(GpuApi)` の名指しは変わらない。窓の系の同順は見つかった順でなく名前順にした。影響: 外の GPU の実装者は値の大小を逆にする。`GpuBackendsTest#providersAreSortedByHigherPriorityFirstThenId`・`WindowedViewTest#chooseTakesTheNamedOrTheHighestPriorityAvailableSystem`・`VkBackendProviderTest#providersAreDiscoveredInPriorityOrder` |
| 版と安定度 | 初出の版は全て `2.0`（`1.0` の 67 か所・`1.1` の 1 か所と生成する `Keyword` を直した）。最上位の公開の型は全て `@ApiStatus.AvailableSince` を持ち、値は最初の版から今の版までに収める。`inspect`・`testing` の最上位の型は全て `@ApiStatus.Experimental`、ほかの面には付けない（`testing` の無印の 3 型は公開でない型だった）。公開の 7 パッケージに `package-info.java` を置き、安定度・実装する者・`platform` の版の規則を書いた。`ApiImplementersTest#experimentalMarksExactlyTheExperimentalFaces`・`#availableSinceNamesAPublishedOrTheNextVersionOnEveryTopLevelType` |
| 照合の範囲 | スレッド・所有者・寿命・例外の Javadoc と試験の照合は、この段で変えた型と、BX-367A・BX-367B で直した終了・通知・動画の口まで。ほかの型は [記録 13](13_public_api_implementation_2026-12-21.md) の契約試験のまま |

<a id="bx-367-4"></a>

#### BX-367D　5 成果物の明示的な JPMS 化と GL 試験の移設

- **起動・診断**　`host.EnginePlatform` と `inspect.InspectableView` を非 export の接続用パッケージに移し、内部用の移行台帳 2 行を解消する。`PublicFaces`・`CoreApiBoundaryTest`・`PublicApiLeakTest` は公開署名への内部型混入を引き続き禁止し、実装本体の参照だけを呼び出し元と対象型の組で限定する。必要な入れ子型を列挙し、パッケージ全体を許可しない。`PublicApiMigrationTest` は公開面の内部宣言 0 と検出器自体の試験を両立させる。
- **モジュール**　`bulix-{core,gl,lwjgl,vulkan,desktop}` の名前を `io.github.bulixengine.{core,gl,lwjgl,vulkan,desktop}` に固定する。公開パッケージだけを一般に export する。GL の実装パッケージは LWJGL と desktop、Vulkan の実装パッケージは desktop に限り、必要な範囲を限定付き `exports` で公開する。実際の参照と JDK ごとの依存から `requires` を決め、分割パッケージを 0 にする。
- **サービス**　起動、DOM、Canvas、色、画像、字形、GPU、窓、動画復号、OS 呼び出しを棚卸しする。利用側の `uses` を呼び出し箇所と、提供側の `provides` をクラスパス用 `META-INF/services` と照合する。任意の動画デコーダがない構成も検査する。
- **GL 試験**　`core/src/test/java/io/github/bulixengine/gl` の 35 ファイルを原則 `core-gl` に移す。JUnit、共有の試験補助、基準画像、LWJGL とネイティブ依存を試験用に設定する。Gradle のタスク依存を確認し、依存を解消できない描画器の統合試験だけは理由を記録して core 内の別パッケージに置く。内部試験と testFixtures はクラスパスで実行し、テストのために本番の export を増やさない。
- **検査の継続**　`CrossFrameStateRatchetTest`・`PortabilityRatchetTest` の探索先、状態台帳、Gradle の入力、CI の `:core-gl:test` と時間計測試験の扱いを更新する。移設前後で試験名、実行・スキップ件数と理由を照合する。

**完了条件**　5 JAR の実際のモジュール記述子と公開範囲を検査し、外部モジュールからの内部型参照はコンパイルに失敗する。提供側の登録と利用側の宣言に漏れがなく、クラスパスでも境界違反 0、移設に伴う試験の欠落 0。候補での公開 API の実行は [BX-367F](#bx-367-6) で行う。

**実装（2026-12-21・完了）**　先に `JpmsDescriptorTest`（`:core-desktop`。Java 25 で 5 JAR の記述子を読む）と橋の番人を書き、記述子への変異（`uses` を 1 つ消す・`common` を export する・使わない `requires` を足す）で 5 件が落ちることを確かめた。候補 JAR での再確認は [BX-367F](#bx-367-6)。

| 決めたこと | 実装と試験・影響 |
| --- | --- |
| 起動・診断の橋 | export しない `io.github.bulixengine.internal` に `EnginePlatform`・`InspectableView` を移し、入れ子だった `EngineSpec`・`ViewSpec`・`Engine`（→ `EngineInstance`）を最上位の型にした（2 つのパッケージから使う入れ子は最上位に置く規則）。橋は 5 ファイルだけ。公開の型の本体から呼ぶ組は `PublicApiLeakTest#BRIDGE_REFERENCES` に呼び元のファイルと型の組で書き（7 ファイル）、パッケージ全体は許さない。台帳の内部用 2 行は消し、`PublicApiMigrationTest#publicFacesDeclareNothingInternal` が公開の面の `@ApiStatus.Internal` の宣言 0 を見張る。`CoreApiBoundaryTest#bridgeImportsArePerCallerAndPerType`・`PublicApiLeakTest#bridgeReferencesArePairsOfCallerAndTypeNotAPackage` |
| 橋の循環 | 公開の型が橋を呼び、橋が公開の値型を名指しするので `host`↔`internal` の循環は避けられない。`PackageCycleRatchetTest` は橋から出る辺だけを数えず、代わりに橋が 5 ファイルだけで公開の 6 パッケージ（`host`・`inspect`・`web`・`extension`・`platform`・`platform.media`）しか名指ししないこと、全ての循環が橋を通ることを見張る（`theBridgePackageHoldsOnlyTheBridgeAndNamesOnlyPublicFaces`） |
| モジュール | 5 成果物に `module-info.java` を置き、`Automatic-Module-Name` を消した。core は公開の 12 パッケージだけを export する。`gl` は `lwjgl`・`desktop` へ、`vulkan` は `desktop` へ限定して export する。`requires` は jdeps の `--check` の提案と一致させた（core は注釈を `requires static transitive`）。分割パッケージ 0。`JpmsDescriptorTest#eachArtifactIsAnExplicitModuleWithItsFixedName`・`#onlyThePublicFacesAreExportedToEveryone`・`#requiresMatchWhatTheClassesActuallyUse`・`#theModulesResolveTogetherWithoutSplitPackages`・`#theClassFilesNameOnlyPackagesTheirModuleCanRead`。外のモジュールから `internal`・`common`・`core.kernel`・`gl`・`vulkan`・`lwjgl`・`desktop` の型を名指しするとコンパイルが `package.not.visible` で落ちる（`#anOutsideModuleCannotCompileAgainstInternalPackages`） |
| サービス | `ServiceLoader.load` の呼び元 10 種を全て `uses` にした（起動・Canvas・DOM・色・画像・字形・GPU・窓・動画復号・OS 呼び出し）。core の 6 つの実装と装置の 6 つの実装の `provides` はクラスパス用の `META-INF/services` と一致する。モジュールパスの子 JVM で描画し、core だけ（任意の動画デコーダ・装置が無い構成）でも描けること、装置を足すと窓の系 3 つが見つかることを確かめる。`#everyServiceLoaderCallIsDeclaredAsUses`・`#providesMatchTheClasspathRegistrations`・`#theEngineDrawsOnTheModulePathAndBindsTheDeviceServices` |
| GL 試験 | 35 ファイルを全て `core-gl/src/test` へ移した（core に残したものは無い）。試験同士で借りる `DecorationCorpus`・`FontEnvironment`・`ExtensionRenderersAccess` と、border-image の見本 `BorderImageSamples` は core の testFixtures に置いた。`GoldenFrameTest` は基準画像をクラスパスでなくリポジトリのパスから読む。試験はクラスパスで回り、本番の export は増やしていない。移設の前後で試験名 259 件が一致し、スキップ 0・失敗 0。CI に `:core-gl:test` と `JpmsDescriptorTest` の手順を足した。走査の番人（`ArchitectureHealthTest` ほかの構造の番人・`CrossFrameStateRatchetTest`・`ProductionReachRatchetTest`・`TimingTagPolicyTest`）は `core-gl/src/test/java` も見る。`PortabilityRatchetTest` は元から全モジュールの `src` を見る |
| MOD | （BX-367D の時点）MOD の JAR は core を展開するので `module-info.class` を除き、`verifyModJarServices` が混入を落とした。[BX-367E](#bx-367-5) で jarJar の内包に置き換えた。開発起動は `core/build/classes` をそのまま読むが、`runGameTestServer` 6 件は合格 |
| 残したこと | 名前のあるモジュールでは `Class.getResourceAsStream` が自分のモジュールしか探さないので、利用者の JAR の `classpath:`・`/assets/<ns>/` が見えない。→ [BX-367F](#bx-367-6) で `View.Builder#classpathResources` を足して直した。`--enable-native-access` はモジュールパスでは `io.github.bulixengine.desktop`・`io.github.bulixengine.vulkan` を名指しする |

<a id="bx-367-5"></a>

#### BX-367E　MOD 単独ビルドと jarJar の先行検証

試作は BX-367A〜BX-367C と並行できる。完了判定には BX-367D の明示モジュールを使う。

1. エンジンのチェックアウトが見えない作業場所に MOD を置く。テスト・台帳・レポートのパスは MOD の `projectDir` を基準にする。必要なビルド設定、ライセンス、NOTICE、試験資料の取得元を明示する。
2. ローカル Maven の版指定だけで core・gl・lwjgl を解決する。`evaluationDependsOn`、エンジンの `project`・`sourceSets`、`includeBuild` 置換、ソース・出力・サービス定義の直接取得を単独検証の経路から外す。開発起動にも同じ依存を使う。本番・テスト・開発用のソースとクラスファイルの両方で公開範囲を検査する。
3. 3 JAR を jarJar で内包し、外側へのクラス展開を止める。`verifyModJarServices` は入力 JAR と完成した MOD JAR から同梱先、選択版、サービス登録を検査する。ゲームが提供する LWJGL・Gson・SLF4J の重複と開発用サンプルの混入を防ぐ。
4. 完成品を NeoForge で読み込み、実際のモジュール、サービスの発見、資源パックの読み込み、画面 1 枚の描画を試す。コンテナとゴーストアイテムを操作できる見本、IME の手動手順を用意する。

**完了条件**　MOD 単独で組み立て・試験・開発用サンプルが動き、配布形態での起動と描画を確認できる。試作版の記録を候補の合格に流用しない。正式な切替と独立 CI は[分割後の BX-342](16_rearchitecture_plan_2026-12-24.md#bx-342) に残す。

**実装（2026-12-21・完了）**　先に配布 JAR を作って NeoForge に読ませ、専用サーバーが起動しない欠陥（下表の 1 行目）を再現し、`JpmsDescriptorTest` の追加 2 件が修正前に落ちることを確かめてから直した。jarJar を唯一の配布経路にし、旧クラス展開・サービス結合・`verifyModJarServices` は同じ変更で消した（運用ルール 7）。結果と未実行の項目は[候補の記録](16_rearchitecture_plan_2026-12-24.md#candidate-results)。

| 決めたこと | 実装と試験・影響 |
| --- | --- |
| 専用サーバーと LWJGL | 内包した `bulix-lwjgl` が `requires org.lwjgl.glfw` などを持つため、LWJGL の無い専用サーバーで NeoForge が層を組めず `FindException` で止まった（開発起動・配布 JAR とも。クラスを展開していた間は表に出なかった）。NeoForge 1.21.1 の jarJar は側ごとに分けられないので、`bulix-lwjgl` の LWJGL 3 つを `requires static` にし、`LwjglGlBackendProvider#available`・`GlfwWindowSystem#available` は LWJGL が読めないと「使えない」と答える。クラスパスと Minecraft のクライアントは変わらない。モジュールパスの利用者は LWJGL を解決する（`requires org.lwjgl.glfw` などか `--add-modules`。README に記載）。`JpmsDescriptorTest#theLwjglModuleResolvesWhereNoLwjglExists`・`#staticRequiresAreOnlyTheListedOnes`（許可リスト）・`#theEngineDrawsOnTheModulePathAndBindsTheDeviceServices`（解決しなければ GLFW は使えず、`--add-modules` で使える） |
| 単独のビルド | `mod/` に `settings.gradle`・Gradle の wrapper・Gradle の設定を置き、ルートの `settings.gradle` から外した。`evaluationDependsOn`・`project(':core')`・`sourceSets`・出力とサービス定義の取得・`rootProject.file` を消し、`bulix-{core,gl,lwjgl}` を `bulix_version` で引く。置き場所は既定がローカル Maven（ルートの `publishForMod`）、`-Pbulix.repo=<ディレクトリか URL>` で差し替え、どちらも `exclusiveContent` でエンジンの群だけを受け持つ。`ModHealthRatchetTest#theBuildResolvesTheEngineOnlyByVersion`（つなぐ書き方の番人と自己試験）、`ModIsolationTest#theEngineBuildDoesNotIncludeTheMod` |
| 試験と文書の道 | MOD の試験の作業ディレクトリを `mod/` にし、道を `src/...`・`docs/...` に直した（行数の台帳の鍵も）。MOD の文書からエンジンの文書へのリンクは URL にし、`ModDocLinks` は MOD のディレクトリの外への相対リンクを落とす。ライセンスは `mod/LICENSE`（MIT）と新しい `mod/NOTICE`（内包物と不同梱の依存）、MDK の雛形の許諾 `mod/TEMPLATE_LICENSE.txt` |
| jarJar | 3 成果物を `jarJar` で内包する（範囲 `[bulix_version, 次の長版)`。プレリリースは `[bulix_version]`。[BX-368A](#bx-367-7)、推移しないのでゲームが持つ LWJGL・Gson・SLF4J は入らない）。`ModJarPackagingTest`（`ModJarInspector`）が完成した JAR を検査する: 内包の一覧と実物の過不足・版・範囲、入力 JAR とのバイト一致（SHA-256）、各 JAR の明示のモジュール名と `provides`・`META-INF/services` の一致、根にエンジン・記述子・エンジンのサービス登録・LWJGL・Gson・SLF4J・JNA・開発用の見本が無いこと、MOD の LICENSE と NOTICE。実物に欠陥を 1 つずつ入れた写し（12 通り）がそれぞれ落ちることも試す |
| 起動 | 開発の起動（`runClient`・`runServer`・`runGameTestServer`）は 3 JAR を run ごとの `additionalRuntimeClasspath`（推移なし）で起動の層に載せる。配布 JAR は `runPackagedGameTestServer`・`runPackagedClient`（`loadedMods` を空にし、JAR を `build/packagedRun/*/mods/` に置く）で読む。GameTest の `PackagingProbe` が、エンジンが MOD と別の名前付きモジュールに載ること・試験用サイトの有無が devTest のクラスの有無と一致すること（配布 JAR に入らない）を見て、読み込み元をログに残す |
| 外での検査 | `scripts/mod-standalone.sh` がエンジンの 3 成果物を空の置き場所へ写し、`mod/` をチェックアウトの外へ写して、MOD 自身の wrapper で `build`（試験込み）・`runGameTestServer`・`runPackagedGameTestServer` を回す。分割（[BX-342C](16_rearchitecture_plan_2026-12-24.md#bx-342)）の後は、EnderFrameLib の `scripts/check.sh` に替わった |
| 残したこと | コンテナとゴーストアイテムの見本（レシピビューアの連携を含む）と IME の手順は [BX-368](#bx-367-7) で作った。正式な切り出しと MOD 側の独立 CI は [BX-342](16_rearchitecture_plan_2026-12-24.md#bx-342) |

<a id="bx-367-6"></a>

#### BX-367F　候補の固定と外部利用例・BX-361C の再実行

**固定方法**　BX-367A〜BX-367E を終えてから、空の Maven 公開先にクリーンビルドした 5 成果物を固有版（例 `2.0.0-rc.1`）で一度だけ発行する。同じ版を上書きしない。シェーダー生成先に旧出力を残さず、旧名の資源、不要な試験資料、重複エントリを検査する。座標、コミット、JAR・POM・Gradle Module Metadata の SHA-256 を[本編の記録欄](16_rearchitecture_plan_2026-12-24.md#candidate-results)に残し、実際に解決したファイルと突き合わせる。

**外部利用例**　`scripts/consumer-check` を名前付きパッケージに移す。POM と JAR だけで依存を解決し、Gradle Module Metadata への切替とプロジェクト置換を無効にする。同じ利用例を通常のクラスパスと `module-info.java` を持つモジュールパスの両方でコンパイル・実行する。

| JDK | 使う成果物 | クラスパス・モジュールパスで確認する内容 |
| --- | --- | --- |
| 21 | core 単独と core・gl・lwjgl | 基本例、Java UI、独自の画像提供と拡張、分離駆動、画素出力、GL・GLFW |
| 25 | core・gl・vulkan・desktop | 共通の利用例、装置発見、Vulkan、Win32。FFM の native access は起動方式に合わせ、モジュールパスでは対象の名前付きモジュールを指定する |

- `GpuBackends` と `Class.forName` による `common.StandaloneViewer` の照会を撤去する。公開の `GpuBackendProvider`・`WindowSystem` を発見し、初期化・描画まで試す。装置不在と初期化失敗を分ける。利用者側の JAR に文書・画像・書体を置き、`classpath:` と `/assets/<ns>/` の既定の探索範囲、ホストから明示的に渡す経路を両方式で照合する。
- **BX-365G・BX-365I**　`jdeps`、POM、Gradle Module Metadata、外部利用例のコンパイル時・実行時依存で Bulix 単独の fastutil 参照・依存 0 を確認し、容量を再計測する。GLFW と Win32 の実窓で初回表示・入力・更新・終了を試す。窓なし試験を別記する。BX-361G の Win32 OLE と Wayland の OS からの実ドロップの未確認分も環境別に追う。
- **BX-361C**　`wptJsSmoke` のコンパイル・実行からエンジンのソース、`sourceSets.main.output`、テストクラス、testFixtures を外す。試験側に固定版の WPT 原文、`selection.tsv`、分母と IDL 対応表を用意し、候補 JAR に対して[同じ一覧](../../../scripts/wpt-js/src/main/resources/wpt-js/selection.tsv)の全件（現時点で 7 本・4 区分）を実行する。GraalJS は試験側だけに置く。

**完了条件**　4 通りの外部利用例と実窓で起動・操作・終了に合格し、BX-361C の期待サブテストの欠落・失敗、画像不一致、未実行、タイムアウトが各 0。配布枝の生成結果・JAR・POM・利用者の実行時依存に GraalJS と WPT 実行環境が含まれない。

**実装（2026-12-21・完了）**　外部利用例と検査の道具を先に作り、開発版の公開物に当てて欠陥を 4 件見つけた（下表の資源・シェーダー・GLFW・窓の `onFrame`）。エンジンの 3 件は修正前のコードで落ちる試験を先に書いてから直した（資源は `ViewResourceLoaderTest` の既定の 2 件、GLFW は `GlfwWindowOpenTest`、窓の `onFrame` は `ViewWindowTest` の追加 1 件。知らせを外す変異でも落ちる）。候補 `2.0.0-rc.1`（`49a030a8`）を発行し、窓なし 6 通り・実窓 4 通り・配布物の検査・BX-361C 7 本が合格した。SHA-256 と結果は[候補の記録](16_rearchitecture_plan_2026-12-24.md#candidate-results)。

| 決めたこと | 実装と試験・影響 |
| --- | --- |
| 利用者の資源（B4） | `classpath:`・先頭 `/` の画像・`ns:path`（`/assets/<ns>/path`）は、エンジン自身の資源の後にビューの資源の口 `View.Builder#classpathResources(Function<String, InputStream>)` を探す（`core.net.ClasspathResources`。絶対名だけを渡し、`..` を含む名前は読まず、渡された流れは閉じる）。既定は `build()`・`openWindow` を呼んだスレッドの文脈のクラスローダー（無ければシステム）で、組み立てた時に 1 度だけ読む。`ViewResourceLoaderTest`（6 件）。署名の表に 1 行 |
| モジュールパスの資源 | クラスローダーは他の名前のあるモジュールの資源を見ない（`web/`・`assets/<ns>/` もパッケージに数える）ので、利用者は `MyApp.class::getResourceAsStream` を渡す（`opens` は要らない。`JpmsDescriptorTest#aConsumerModulesResourcesAreFoundOnTheModulePath`）。`DocumentLoader.defaultResourceTextResolver` は定数から関数へ変えた（破壊的）。シート雛形の鍵が読み手の同一性を含むので、エンジンだけの読み手は 1 つに固定し、ビューの読み手はビューごとに 1 つ作る（`StyleSheetTemplateCacheTest`） |
| 発行 | `scripts/publish-candidate.sh <版>` がクリーンな作業木から 5 成果物を `--no-build-cache` でクリーンビルドし、空の置き場所 `build/candidates/<版>/repo` へ 1 度だけ発行する。置き場所が在れば止まり、Gradle の `publish…ToCandidateRepository` も同じ版の座標が在れば止まる（上書きしない）。続けて検査・外部利用例・BX-361C を回し、`manifest.tsv`（座標・大きさ・SHA-256・コミット）と各ログを同じ場所に残す。`compileShadersSpirv` は出力先を消してから生成する（旧名 `com/nishiyu/…/*.spv` が `bulix-core.jar` に残っていた） |
| 配布物の検査 | `scripts/consumer-check` の `inspectCandidate`（`CandidateInspector`。Java 25）が 5 成果物の JAR・ソース・Javadoc・POM・GMM の在不在、旧名の資源、試験の資料（クラスは名前でなく定数プールの `org/junit/`・`org/opentest4j/` で見る。`SceneHitTest` などは本番の型）、GraalJS と fastutil の項目、重複の項目、記述子の有無、POM と GMM の禁じた依存と版を検査し、jdeps（別プロセス。`--multi-release`）で fastutil・GraalJS への参照を探す。自己試験 10 件（`inspectTest`。欠陥を 1 つずつ入れた JAR が落ちる） |
| 外部利用例 | 名前のあるパッケージ `example.consumer` と `module-info.java`（`requires io.github.bulixengine.core`、`uses GpuBackendProvider`・`WindowSystem`）。依存は POM と JAR だけで解く（`metadataSources { mavenPom(); artifact(); ignoreGradleMetadataRedirection() }`、エンジンの群は `exclusiveContent`）。JDK 21 の core 単独・core＋gl＋lwjgl、JDK 25 の core＋gl＋vulkan＋desktop を、それぞれクラスパスとモジュールパスで動かす（6 通り。`consumerChecks`、`:core:verifyPublishedModules` から回る） |
| 利用例の確認 | `GpuBackends` と `Class.forName("…StandaloneViewer")` は撤去し、公開の `ServiceLoader` で装置と窓の系を発見する。装置の無い環境は SKIP、初期化の失敗は FAIL と分ける。利用者の JAR の文書・画像（SVG）・書体（Ahem）を読み、既定の探索はクラスパスで見え・モジュールパスで見えず、明示の口は両方で見えることを確かめる。分離駆動の確認は実時間に依らない形（`stepLogic` を頼み、後に入れた空の `post` を待つ）にした |
| 実窓 | `windowChecks`（Windows）が GLFW（Java 21）と Win32（Java 25）を両方式で開き、`window-drive.ps1` が窓へ OS の通知（`PostMessage`）だけを送る（画面とカーソルに触れない）。初回表示・クリック・更新・終了の印を見る。窓は移動の通知で `TrackMouseEvent` を頼み、本物のカーソルが窓の外なので `WM_MOUSELEAVE` が来る。移動・押下・離しは間を空けずに送り、届かなければ同じクリックを最大 5 回まで送り直して回数を残す。駆動はどう終わっても起動した Java を止める。利用例は論理の側が受けた出来事（`pointerdown`・`click` など）を印に出し、届かない入力と、届いてもクリックにならない入力を分ける |
| GLFW の窓 | 窓の描画先をフィールドの初期化子で作り、まだ代入していない GL の面を包んでいたので、BX-365A 以降 GLFW の窓が 1 度も開けなかった（模擬の窓の系の試験では出ない）。面を作った後に作る。`GlfwWindowOpenTest`（隠した窓を開いて閉じる。GLFW を初期化できない環境では飛ばす）。`:core-lwjgl` の試験に LWJGL のネイティブを足した |
| 窓のフレームの知らせ | 窓に出したビューには `View#frame` が無いので、寿命の購読の `onFrame` が 1 度も届かなかった。窓が 1 回描こうとするたびに窓のスレッドで知らせ（`nowMs` は窓の実時計）、閉じた後は知らせない。Javadoc に書いた。`ViewWindowTest#theWindowReportsEachFrameItDrawsToTheLifecycleListeners` |
| BX-361C | 実行器を単独のビルド `scripts/wpt-js` へ移した。エンジンは公開物の `bulix-core` を版で引き（POM と JAR だけ）、エンジンのソース・`sourceSets.main.output`・試験のクラス・testFixtures・`project()`・`includeBuild` を見ない。分母の版と IDL の対応表はビルドが資源へ写す。GraalJS はこのビルドにだけ載る。`:core:wptJsSmoke` は開発版を `build/repo` へ公開してからこのビルドを回す `GradleBuild`（CI と回帰の一覧の名前は保つ）。`WptJsRunnerUsesPublicApiTest#theRunnerIsASeparateBuildThatReadsOnlyThePublishedEngine`（`project(":core")` を足す変異で落ちる） |
| 試験の入力 | `repoFilesReadByTests` から Office の鍵のファイル（`~$*`）と、`scripts` の下の単独のビルドの `.gradle`・`build` を除いた（使っている間は読めず、ハッシュで試験が始まらなかった） |
| 残したこと | macOS・Linux（Wayland）の実窓、BX-361G の Win32 OLE と Wayland の OS からの実ドロップは、この機械（Windows）では回せない。外部利用例の実窓は Windows だけ。候補での実窓の 1 回目に GLFW・クラスパスでクリックが 5 回とも届かなかった失敗は、続く 23 回で再現せず原因不明（出来事の印を足した後の 20 回を含む） |

<a id="bx-367-7"></a>

#### BX-368　同じ候補での MOD 全件・サーバー・クライアント

[本編 BX-368 の 4 つの手順](16_rearchitecture_plan_2026-12-24.md#pre-split) に沿って実行する。通常版の `publishForMod` で組んだ結果は候補の判定に使わない。BX-367E の単独環境で BX-367F の版を固定し、MOD の JAR 作成、サービス検査、全件試験、開発用サンプル、`runGameTestServer`・`runPackagedGameTestServer` を再実行する。MOD のコミットと配布 JAR の SHA-256、内包した 3 JAR の照合結果を残す。クライアントは完成した MOD JAR で以下を確認する。開発起動にしかない見本は実行経路を明記して別に記録する。

| 対象 | 操作と期待結果 |
| --- | --- |
| BX-365C 画面 | GUI・品物・デスクトップ・世界の面・HUD を開閉し、IME の実変換と確定、コンテナ操作とゴーストアイテムの重ね描きを確認する。 |
| BX-365D 束縛 | ツールチップ、`onWebDrop`、HUD 変数が操作に応じて更新される。 |
| BX-365E 文書 | サーバーの画面の再同期、テンプレート、データパックの頁を確認する。 |
| BX-365F 描画 | Minecraft の書体・品物・頭・`mc-entity`・`mc-scene` が描画され、ドラッグで回転する。 |
| BX-366A 画像 | 資源パックの PNG・SVG、HTTP(S) 画像の到着、流体・効果アイコン、流体の敷き詰めを確認する。 |
| BX-366B Canvas | 補助関数で描画し、文書交換で消え、画面を閉じると解放される。 |
| BX-366C 動画 | 画面・手・ブロックとスピーカーの音源位置、外部メディア設定、YouTube、画面外から戻ったときの音ずれ、同じ URL の 2 画面の独立操作を確認する。 |
| BX-366D 寿命 | 再オープンで束縛・サーバーの木・入力が一度だけ結び直され、外部画像・動画と資源パックの再読込が反映される。 |

**完了条件**　MOD 単独の全件試験、開発用サンプル、サーバーと実機の結果を分けて記録する。必須操作の未実行を残さず、候補の版・同梱内容が一致する。フォーカスがない場合の内側のスクロール領域に対する PageDown の制限は[BX-365C の記録](13_public_api_implementation_2026-12-21.md#bx-365c)と照合する。

**実装（2026-12-21・一部実施）**　見本と手順を先に作り、ゲームの中（撮影は PrintWindow、入力は窓への `PostMessage` だけ）で BX-365C・BX-365D・BX-365F・BX-366A を回して欠陥を 5 件見つけた（下表）。全て修正前に落ちる試験を先に書いてから直した。エンジンの 2 件で候補を `2.0.0-rc.2`（`c3f18425`）、`2.0.0-rc.3`（`4ef36192`）と発行し直し、rc.3 で MOD の単独ビルド・全件・GameTest を通した。結果は[候補の記録](16_rearchitecture_plan_2026-12-24.md#candidate-results)。人の手でしか確かめられない操作が残るので BX-368 は未完了。

| 決めたこと | 実装と試験・影響 |
| --- | --- |
| 候補での MOD の検査 | `EFL_BULIX_CANDIDATE=<版> bash scripts/mod-standalone.sh` が候補の `manifest.tsv` と 3 成果物の JAR・POM・GMM の SHA-256 を照合し、版の置き場所ごと（jarJar の版の範囲の解決に要る `maven-metadata.xml` を含む）写して `-Pbulix_version=<版>` で組む。MOD の JAR と `META-INF/jarjar/` の 3 JAR の大きさと SHA-256 を `mod-candidate.tsv` に残す |
| コンテナの見本 | 開発の起動だけの `/efdev container`（`devtest/container`。9 マスの箱・選別の 3 マスのゴースト・`data-item` の品物・IME の欄）。サーバーは箱の中身の変化をログに出し、閉じると中身を持ち主へ返す。手順は `mod/docs/TEST_SPEC_CONTAINER_IME.html` |
| レシピビューア | JEI の連携（ゴーストの的・除外領域・ポインターの下の品物）は `devtest/jei` に置き、`-PefJei` の開発の起動だけで JEI を載せる。配布の MOD は JEI に依存しない（API も devTest の `compileOnly`）。配布の MOD に連携を入れるかは未決 |
| コンテナ画面の座標 | `AbstractEnderContainerScreen` の `leftPos`・`topPos`・`imageWidth`・`imageHeight` を頁の原点と CSS px に合わせ、頁を同じ倍率で描く（品物の枠が頁の枠からずれ、押下とゴーストの的もずれていた）。大きさの決まった画面は頁の全体をレシピビューアの除外領域にする。`SampleContainerScreenTest` の 2 件 |
| 押下の振り分け | 押した点に品物の枠があれば押下・ドラッグ・離しをバニラの枠へ渡し、頁へは渡さない（全面を塗る頁が押下を全て使い、品物を動かせなかった）。`#aPressOnASlotGoesToTheSlotAndNotToThePage` |
| 画面に重ねる面 | GUI・コンテナ・HUD は `SurfaceRenderer#drawView` でビューのフレームの大きさ（CSS px）のまま描く（世界の面と同じ 32px の塊への切り上げで、320×200 の頁が 320×224 に伸びていた）。`PaintRequest` の大きさは px。`ScreenSpaceSurfaceTest` |
| ポインターの的（エンジン） | `EngineView#findInteractiveNode` が文字の節を持つ要素へ上る（文字の上の `pointerdown`〜`click`・`wheel` の `target` が `Text` だった。ドラッグだけは上っていた）。`PointerTargetContractTest`。rc.2 |
| 遠くの GIF（エンジン） | 取得をホストに任せた面では遠くの GIF が復号の口へ動画として渡るので、公式の OS のデコーダが先頭で GIF を見分けて純 Java の `GifFeed` で流す（MOD では「再生できない」の画だった。`VideoDecoder` の Javadoc の矛盾も直した）。macOS は口が「再生できない」と答えるので残る。`OsVideoSourceGifTest`。rc.3 |
| 窓へ送る入力の限り | `PostMessage` では Shift の状態とホイールが画面に届かない（素のインベントリとクリエイティブの一覧も同じ）。Shift＋クリックとホイールは人の手で確かめ、画面のホイールの経路は `PageWheelScrollTest` で見る |
| 残したこと | 人の手の操作: IME の実変換、音（位置・2D・画面外から戻った時の音ずれ）、YouTube（yt-dlp の同意）、Shift＋クリック、ホイール、ツールチップ、`onWebDrop`、BX-365E（サーバーの画面の再同期・テンプレート・データパックの頁）、BX-366B Canvas、同じ URL の 2 画面、BX-366D（再オープン・資源パックの読み直し）。macOS の GIF。手順は `mod/docs/TEST_SPEC_*.html` |

**BX-368A 連携の検査（2026-12-22・済み）**　動画・終了・同梱版を、修正前に落ちる試験を先に書いてから直した（回帰カタログに 4 行）。エンジンの変更（記述子の版）を含むので、候補は BX-368 の候補の確定 で `2.0.0-rc.4` として出し直す。

| 項目 | 決めたことと試験 |
| --- | --- |
| 動画の見本 | 3 本（`h264_aac.mp4`・`vp9_opus.webm`・`vp8_vorbis.webm`。`scripts/make-demux-fixtures.sh` の自作の試験信号、160×90・2 秒）を MOD の資源 `assets/enderframelib/media/` へ移し、`media_test.html` と確認用の `video.html` は `enderframelib:media/…` を指す。外部の取得の可否は 1 枚の札（版を固定した URL）だけで見る。MOD の動画の口は `名前空間:パス` を外部の許可なしに `<ゲーム>/enderframelib/media-cache/` へ取り出して OS のデコーダで開き（内容の SHA-256 の名前で使い回す。上限は動画の取得の上限）、頁からの `file:` は開かない。`OsVideoDecoderTest`（7 件。修正前に 5 件が落ちる）。配布 JAR の頁は資源か 40 桁のコミットに固定した URL だけを指す（`MediaReferences`。`ModJarPackagingTest#aMissingVideoSampleOrABranchUrlIsCaught`）。確認用パックの参照は MOD がチェックアウトの外を読めないので、BX-342B でパックを MOD へ移すまで試験しない |
| エンジンの終了 | `ClientViews.shutdown()` は閉じる相手を錠の中で決め、錠の外で閉じる（錠を持ったまま `engine.close()` で論理の仕事の終わりを待ち、その仕事が `live()`・`create()` で錠を待つと止まった）。閉じている間の `create()` は新しいエンジンで作る。割り込まれた終了は投げ、次の呼び出しが続きを閉じる。ゲームの終了（`GameShuttingDownEvent`。GL の文脈が有効な描画スレッド）で全てのセッションとエンジンを閉じる（以前は誰も閉じなかった）。`ClientViewsShutdownTest`（4 件。修正前に 2 件が落ちる） |
| ワールドを離れる | `LoggingOut` の `ClientWorld.leave()` がワールドのセッション（ビュー・動画・音の出口・GPU の資源）を閉じ、チャンネルの値・追跡と照準の値・追跡の板・鍵の表・ホログラム・画面とスピーカーの結びを捨てる。クライアントの API（`open`・`hud`）が開いたセッションは持ち主が閉じるまで残し、時計も止めない（以前は時計だけ止めた）。`ClientWorldLeaveTest`（4 件。修正前に 2 件が落ちる。同じ ID で入り直すと前のワールドの文書を使い回していた） |
| 同梱版 | NeoForge の jarJar（`JarSelector`）は成果物ごとに範囲の重なりに入る版を選ぶ（最も高い版ではない）。別の MOD が新しい core だけを内包すると core だけ新しい版になり、「公式の装置は core と同じ版とだけ組む」（[BX-359](#bx-359)）が破れる。プレリリースは範囲を `[版]` に固め（違う版を持つ MOD とは NeoForge が理由を出して止める）、正式の版は `[版, 次の長版)` のまま、エンジンの 5 成果物の記述子に版を入れ（`options.javaModuleVersion`。`JpmsDescriptorTest#eachArtifactRecordsTheEngineVersion`）、MOD を作る最初に `EngineVersions.check()` が 3 成果物の版を照合して止める。`BundledEngineSelectionTest` が実物の選び手で、単独・同じ版 3 本・新しい core だけ・新しい版 3 本を比べる（rc.3 では新しい版を黙って選び 2 件が落ちた）。`ModJarInspector` は範囲を版の種類ごとに照合する |
| 第三者の MOD | 公開する POM は 3 成果物をコンパイルの範囲で名指す。POM が名指す JAR と配布 JAR だけで、`ClientSession#document()` から `Document` を使うコードがコンパイルできる。配布 JAR だけでは `io.github.bulixengine.web` が見えない（根に展開しない）。`ThirdPartyModCompileTest` |
| 残る制約 | 正式の版で、一部の成果物だけ新しい版を内包した MOD と組むと起動時に止まる（自動では揃わない。利用者には 3 成果物を同じ版で内包するよう求める）。rc.3 までの JAR は版を持たないので照合しない。ログアウトと終了の解放、別のワールドへの入り直しの実機の確認は BX-368 の実機の操作 |

**BX-368 の候補の確定 候補の確定（2026-12-22・済み）**　エンジンの記述子に版を入れたので `2.0.0-rc.4`（`822e5123`）を発行した。発行の前に検査器 `CandidateInspector` が根の `module-info.class` の名前 `io.github.bulixengine.<成果物>` と版を候補の版と照合するようにした（`CandidateInspectorTest` の 3 件は修正前に落ちた。MOD の `EngineVersions.check()` が読む唯一の手がかりを発行の時点で確かめる）。BX-367G の初回で見つけた試験の偽の検出（`TimingTagPolicyTest`）は試験だけを直し（`e0ec6286`）、同じ版で組み直した 25 ファイルが rc.4 とバイト一致することで同じ候補とみなした。MOD 単独 475 件・開発と配布の GameTest 6＋6 が合格し、両方の起動で記述子の版 `2.0.0-rc.4` を読んだ。結果は[候補の記録](16_rearchitecture_plan_2026-12-24.md#candidate-results)。BX-368 の起動の確認の起動確認は成果物の再現性を直した rc.5（[BX-367G](#bx-367-8)）で済み、BX-368 の実機の操作の人の手の操作は、そこで見つけた欠陥を直した rc.8 で続ける。rc.8 は公開の面に `View#stepMedia`（描かずに動画の音だけを進める。見えない面の音を続けたいホストが、描かない拍に呼ぶ）を足した。

<a id="bx-367-8"></a>

#### BX-367G　共通回帰と分割判定

1. 候補の元コミットで公開範囲・生成元・署名・Web IDL 対応表、`:core:test`・`:core-gl:test`・候補を指定した MOD 単独の `test`、`scripts/ci-linux.ps1 -Full` と[本編 §4.1](16_rearchitecture_plan_2026-12-24.md#checks) の共通判定を通す。CPU・GL・Vulkan の画素、増分と全面の比較、`:core:costGate`・`:core:memoryAndLatencyGate` を含める。
2. 拡張なしの WPT は同じ条件の合格一覧と突き合わせ、新規合格と後退を別集計し、後退を 0 にする。候補による BX-361C の結果と区別する。
3. [候補記録と再判定規則](16_rearchitecture_plan_2026-12-24.md#candidate-results) に従い、BX-367A〜BX-367F・BX-368 の結果と共通回帰が同一候補に対応することを照合する。`:core:verifyPublishedModules` 単独では合格としない。

**完了条件**　同じ候補で全必須項目に合格し、環境・結果・未実行の範囲を残してから [BX-342](16_rearchitecture_plan_2026-12-24.md#bx-342) へ進む。分割後の独立 CI と jarJar の確認を完了してから、本編 §3.6 に従って alpha を公開する。

**公開物の再現性（2026-12-22・済み）**　rc.4 の共通回帰で、同じ MOD を Windows と WSL で組むと配布 JAR の SHA-256 が違った。調べると、エンジンの rc.4 も 15 本の JAR 全てが組んだ OS と作業木に依っていた。分割後の独立 CI（Linux）と alpha は CI で組むので、候補で確かめたバイト列を CI が再現できることを判定の条件に足し、`2.0.0-rc.5`（`5289c91d`）で BX-367 を取り直した。結果は[候補の記録](16_rearchitecture_plan_2026-12-24.md#candidate-results)。

| 揺れの元 | 決めたことと試験 |
| --- | --- |
| 作業木の改行 | Windows の `core.autocrlf` では資源・ソース・`LICENSE` が CRLF、Linux の CI のチェックアウトでは LF。正はリポジトリの中身（index は LF）。JAR（本体・sources・javadoc）を作るときにテキストの項目の改行を LF にそろえる（`FixCrLfFilter`。既定は OS ごとに違うので全て明示。形は写す元からの相対の道に当てる。Gradle は filter の変更を最新の判定に数えないので、決まりを入力にする）。`MANIFEST.MF` は JAR の仕様の CRLF のまま。`ci-linux.ps1` の写しも `git archive` が autocrlf で CRLF に変えていたので切った |
| OS の改行・言語 | javadoc の頁・POM・NeoForge の jarJar の一覧（`metadata.json`）は OS の改行で書かれる。javadoc の見出しは OS の言語（Windows は日本語、Linux は英語）なので、これまでの候補と同じ `ja` に固めた |
| JDK の告知 | Windows の JDK 21 は javadoc の `legal/` に `Please see ..\java.base\LICENSE` の 1 行だけを写す（JAR の中では指す先が無い。Linux の JDK はシンボリックリンクで本文）。javadoc の後で JDK の本文に置き換える |
| 空のディレクトリ | 改名前の `com/` などが作業木に空で残り、sources の JAR に入った（git は持たない）。JAR に空のディレクトリを入れない |
| 試験 | `CandidateInspector` が本体・sources・javadoc のテキスト（NUL を含まない UTF-8。画像などは拡張子で除く）の CR、POM・`.module` の CR、指すだけの告知を落とす（`CandidateInspectorTest` に 3 件。rc.4 に当てると 15 件の問題）。記録（`manifest.tsv`）に記述子の `java.base` の版を書く。`ModJarInspector` が MOD の配布 JAR の根のテキストの CR を落とす（`ModJarPackagingTest#aCarriageReturnInATextEntryIsCaught`。修正前は実物の検査とともに落ちた） |
| 確認 | 同じ JDK（Temurin 21.0.12.1・25.0.5）で、Windows の CRLF の作業木と WSL の LF の写しからクリーンに組んだ 25 ファイルと MOD の配布 JAR が全てバイト一致する。rc.5 も WSL で組み直して manifest と 25 / 25 一致。違う JDK（21.0.13）では記述子の `java.base` の版だけが違う |
| 残る制約 | 同じバイト列には同じ JDK の版が要る（Gradle の toolchain は長版だけを選ぶ）。CI で候補を組むときは記録の `java.base` の版と同じ JDK を使う。MOD のゲームの JAR（NeoForge の組み直し）は OS をまたいだ照合をしていない |

<a id="bx-373"></a>

## BX-373　alpha の前に、後から変えられない形を決める

[構造の再監査](16_rearchitecture_plan_2026-12-24.md#scaling-audit) で見つけた、公開した後では互換を壊さずに直せない形を直す。エンジンの署名が変わるので、分割（BX-342）の後に出す alpha の候補へ入れる。今の候補（rc.7）と BX-367 の判定には入れない。

| 件 | 今の形と問題 | 決めること（案） |
| --- | --- | --- |
| 時刻 | `View#frame`・`#stepLogic`・`#render`・`ViewLifecycleListener#onFrame`・`FrameSnapshot#timeMs` が整数のミリ秒。144 Hz の 6.94 ms を表せず、補間の 1 歩が 6 ms と 7 ms に揺れる。窓は壁時計（`System.currentTimeMillis`）で進み、時計合わせで戻りうる | 単調な時計の `double` のミリ秒（`requestAnimationFrame` と同じ `DOMHighResTimeStamp`）か `long` のナノ秒に統一する。JS の時刻と同じ単位の前者を案とする。窓は `Clock` の単調な時計から渡す。`ImageProvider` の既定の時計もビューの時計から渡す |
| ポインタの入力 | `HostInput.PointerMove`・`PointerButton`・`Wheel` に修飾キー・押しているボタン・時刻・種別（マウス・ペン・タッチ）・識別子が無い。record なので、公開した後に項目を足すとコンストラクタと分解のパターンが壊れる | `HostTextRun` と同じ final の値クラスと `builder` にする（BX-367C の決め方）。省いたときの値を決め、UI Events・Pointer Events の `ctrlKey`・`buttons`・`pointerType`・`timeStamp` へ写す |
| 利用者のコードの例外 | リスナーの例外は `printStackTrace()`、文書の通知の例外は捨てる。`requestAnimationFrame` とタイマーはログ（報告）。ホストが受け取る口が無い | ビューに報告の口を 1 つ置く（例外・起きた場所・イベントの種類）。既定はログ。全ての呼び出しの口がそこを通る。HTML §8.1.4.3 の報告と同じく、残りのリスナーは続ける |
| 画像の無効化 | 描き直しの知らせに画像の名前が無い（報告） | 名前を渡す形は後から足せる。形だけを決め、実装は後でもよい |

**進み具合**（2026-12-22）

- **時刻**: 済み。公開の時刻は全て単調な時計の `double` のミリ秒で、`View#now()` がビューの時計を答える（起点は決めない。負にもなるので、「まだ無い」の印に 0 や負を使わない）。`Event#getTimeStamp`・`requestAnimationFrame`・タイマーも同じ時計。有限でない時刻は断る。壁時計 `Clock#millis` は期限と日付だけが読む。`HighRefreshTimeTest`
- **ポインタの入力**: 済み。`HostInput` の移動・ボタン・離脱・ホイールに `PointerState`（修飾キー・押しているボタン・種別・識別子・時刻。`builder`）を添える。決めた値はその入力だけに効く。決めない修飾キーとボタンは、ビューが押下を受けてまだ離されていないもの（`Ctrl+A` だけを渡したホストの次のクリックは Ctrl＋クリックにならない）。`HostInput.Key` も項目を足せるよう record をやめた。窓の知らせ `WindowEvents` は修飾キーを渡す。`PointerStateInputTest`・`WindowedViewTest`・`Win32WindowedViewTest`・`WaylandWindowTest`
- **利用者のコードの例外**: 済み。`View.Builder#onError` が `ErrorReport`（種類・名前・例外）を受け取る。決めなければログ。リスナー・タイマー・`requestAnimationFrame`・マイクロタスク・観測者・拡張の振る舞い・スクリプト・描き手・状態の束縛・作業スレッドの仕事が、同じ受け口（`UserErrors`）を 1 度ずつ通る。毎フレーム呼ぶ描き手は描き手ごとに、状態は鍵ごとに最初の 1 度だけ。`View#post` の例外は返した約束に入る。`ErrorReportTest`
- **画像の無効化**: 形を決めた。今の `Invalidation#images()`（全ての画像を引き直す）は変えない。1 枚だけを引き直す形が要るときは、`ImageSource#load` に渡した `src` を受ける `images(String src)` を足す。`Invalidation` は利用者が実装しない型なので、足しても互換は壊れない。今は足さない（1 枚の差し替えが費用になる利用例がまだ無い）
- **計測**: `memoryAndLatencyGate` は合格。`costGate` の `machine_ui.html open` が上限を超えることがあった原因は 2 つ。揺れは JIT の脱出解析の決まり方（切ると毎回同じ値になる）。底上げは、値の文法の照合を直した `4232bbe5`（rc.9）で、戻り先の要らない値でも置き場を確保していた（脱出解析なしで 76.6 → 80.0 万バイト。BX-373 の増加は 0.1 万）。戻り先は初めて積むときに作り、合わないキーワードでは積まないようにした（78.2 万）。通常の設定で 31 回測って最大 63.5 万（上限 65.7 万）。答えと手数は 325 万件で前と一致。上限と基準は変えていない

**手順**　先に利用例（144 Hz の補間の歩み、Ctrl＋クリックと Ctrl＋ホイール、例外を投げるリスナー）を外部利用例として書き、今の形で書けないことを示してから署名を変える。MOD・`:core-desktop`・`:core-lwjgl` の呼び手を同じコミットで替え、古い形を残さない。

**完了条件**　144 Hz の時計で補間の歩みが 6.94 ms ± 0.01 ms。実窓と MOD の両方で修飾キーが届く。例外の報告が全ての口から 1 度ずつ届く。`ApiSignatureTest` の差分を人が確認し、BX-367 の検査を新しい候補で取り直す。

<a id="bx-374"></a>

## BX-374　alpha の前に、公開 API の動作の契約を守らせる

2026-12-23 の外からの 2 つの点検で挙がった指摘を、公開 API だけのプログラムとコードで確かめたもの。署名の検査では見つからない、削除・再利用・移動・失敗・終了の後の動作のずれが中心。どれも先に落ちる試験を書いてから直す。

| 組 | 直すこと | 状態 |
| --- | --- | --- |
| A 実行順と寿命 | `close()` が戻った後に `onFrame` が届く。ワーカー方式の手動の時計が、まとめたフレームの時刻とずれる。`dispatch` が完了しても入力の状態が見えない。`onFrame` の例外が後ろのリスナーを止める。拡張に終了の口が無い。論理の側での `post` の待ちが止まることを書く | 済み |
| B 識別と描画 | 別のビューへ移した要素が元のビューの拡張を呼ぶ。古い `ElementHandle` の `render` の除外が新しい要素に当たる。`resize` の直後の `render` が透明になる。ポインターの位置が識別子ごとでない。左右の修飾キーを 1 つと数える | 済み |
| C Java UI | `Mount.close` が利用者の節まで消す・中央の節が残っているのに閉じる・`render` の失敗で購読が残る。重複した `key` の後に節が残る。`computed` が例外の後に古い値を返す。`className` がほかの指定のクラスを消す。`div(Css.color(…))` が文字になる。宣言の文字列を値の中の `;` で割る。同じ `key` は中身を変えない（仕様とし、変わる所は `Signal`）ことを書く | 済み |
| D 後から変えられない形 | `HostInput` の残り・`WindowSpec`・`ViewFont` を record にしない。`untilNextFrameMs`・`testing` の時刻を `double` に。`ViewState` の購読の解除。`MutationObserverInit` を不変に。`DragFile` の失敗・大きさ・流れ。`audio` に要素を渡す。予算の負の値を断る。`FfmNativeCall` をサービスに出さない（代わりに動画の口 `VideoDecoder` を出す） | 済み |
| E 足りない口と小さな直し | `input`・`textarea` の選択の位置。負の値のテクスチャの持ち手。`NativeCall#getShort`。`VideoDecoder` の選び方。`scissorRects` の桁あふれ。`Color#hashCode`。POM の URL と slf4j の範囲。色の形式・`HostFont` のスレッド・`batch`・返す record の説明。作業中に見つけた 4 件: `input` の受け手が直した値とキャレットを打鍵の処理が上書きする・空にした後の同じ文字で `input` が届かない・取り消した Backspace が 1 文字を選んだまま残す・`ViewState#bind` の供給元を読み直さない | 済み |
| F 契約試験 | 削除・再利用・移動・失敗・終了を組み合わせた試験（`ViewCombinationContractTest`。12 通りの乱数の順 × 60 手で、振る舞いの持ち主・ハンドル・画素・終了の約束を見る） | 済み |

**後の版でよいもの**（足しても互換が壊れない）: 複数の指の同時の押下、`loadAsync`、`openWindow` の窓の設定、`NetworkPolicy` を渡す口、装置の明示の注入、音量、`testing` の別の成果物。

**検証（2026-12-23、`6043baae7`）**　実際の CI の 3 ジョブ（Linux の core 4,951 件・装置 436 件、Windows の core 4,959 件・desktop 70 件）が失敗 0。手元の Linux Full は 5,467 件で失敗 0。`costGate`・`memoryAndLatencyGate`（Windows・Linux）と、MOD の `check.sh --engine`（GameTest 6 / 6。ソース版と配布 JAR 版）も合格。直す前に落ちるのを見たのは A〜C の 27 件と D〜F の 10 件。残りの試験は新しい口か新しい形を使うので、前の版ではコンパイルできない。record をやめた影響で `PlatformContractTest`、サービスを減らした影響で `JpmsDescriptorTest` が落ち、どちらも見る範囲を広げた形に直した。

**完了条件**　表の全ての直しに試験があり、前の版で書ける試験は直す前に落ちる。全件・性能の検査・MOD の検査が合格し、`ApiSignatureTest` の差分が表の範囲に収まる。

<a id="bx-375"></a>

## BX-375　alpha の前に、複数行の `contenteditable` と追加の出力の起床を直す

2026-12-23 に MOD の改善計画（`../EnderFrameLib/docs/MOD_IMPROVEMENT_PLAN.md` の 13 章）と Lunex の設計計画（「Enderframe・Bulix への要望」）から来た 15 件を、公開 API だけのプログラムと Chrome 159 で確かめた。rc.9 と rc.10 で同じ結果。切り取りで文字が失われるので alpha の前に直す。足すだけの口は [BX-376](#bx-376)。

| 件 | 今の動きと原因 | 直し方 | 状態 |
| --- | --- | --- | --- |
| A 平文の位置 | `<div>ab</div><div>cd</div>` で → が 2 行目の 1 文字目の後ろで止まり、2 行目の `gamma` を切り取るとクリップボードは改行だけになる。ブロック境界の改行を次の文字の節として登録し、位置を引くとき先に当たる（`DomSelectionNav`）。単語移動・IME の周辺の文字・`EditState`・ドラッグの移動も同じ表を引く | 平文の表を、文字・`<br>`・ブロック境界・空行の置き場（何も足さない `<br>`）の 4 種の区間にし、1 つの位置に 1 つの DOM の点を対応させる（`EditText`）。Ctrl+→ は次の語の始めに止まる（Windows の Chrome） | 済み |
| B 空行の上下とクリック | 行を文字の断片だけから作るので、空行を飛ばす | 空行も行として数える。行の並びは描いたシーンの行（`LineFragment`）から読み、空の行はその行を終えた改行の印で答える（`EditLines`。BX-381）。続けた `<br>` と `pre` の空行のキャレットが文書の左上に描かれていたのも直した | 済み |
| C 選択の文字列 | `Selection#toString` が `Range` の文字をつなぐだけで、行の区切りが無い。コピーは空行の `<br>` を改行に二重に数える | `innerText` の走査（`RenderedText`）を範囲に限って使い、コピー・切り取り・ドラッグも同じ文字列にする（`SelectedText`） | 済み |
| D 空行の置き場の `<br>` | 文字を打っても `<br>` が残る。全体を消すと空の `<div>` が残り、キャレットの置き場が無くなる | 打ったら置き場を外し、空になったブロックには置く（`EditDelete`・`EditInsert`）。`plaintext-only` は Chrome と同じく空白と改行をそのまま見せる（`ua.css` の `white-space: pre-wrap`） | 済み |
| E `untilNextFrameMs` | 追加の出力（`View#openOutput`）だけで描くビューは、描いた後も 0 のままで休めない。描いたかをビュー自身の描画先だけで見る | 下の規則（`DrawnState`） | 済み |
| F 画像・編集できない要素・`<hr>` の隣（rc.11 の前の点検。2026-12-24） | 平文の表に位置が無く、それだけの行の隣の Backspace が前の段落ごと消す。選択・切り取りが島の中で終わると、写した島が元の場所に残る | どれも平文の 1 文字（U+FFFC。Chrome の編集の平文と同じ）に数え、削除の終わりを見えている選択の終わりと同じ所にする（`EditText#editRange`）。つなぐのは 1 行だけにし、残る行との境目に `<br>` を置く | 済み。位置・分割・履歴を 1 つの型にそろえた形は [BX-381](16_rearchitecture_plan_2026-12-24.md#bx-381) |

**E の規則**　最新の確定したフレームを、ビュー自身の描画器か開いている追加の出力のどれか 1 つが描き終えれば、フレームは要らない（全てが描き終えるのを待つと、使っていない描画先が 1 つあるだけで休めない）。2 つ以上へ描くホストは、0 のときに見えている描画先の全てへ描く。描画先を開いた・閉じた・作り直したときは 1 度 0 に戻る。

**試験**　`scripts/contenteditable-navigation.mjs` が実機の Chrome のキー入力で取った表 `contenteditable/chrome-navigation.txt`（矢印・Shift＋矢印・Ctrl＋矢印・選択の文字列・範囲の削除・1 文字の削除と入力）と、公開 API だけで突き合わせる。BX-361E の表は 1 つの節の中の編集だけで、移動・コピー・切り取りを持たなかった。表に無い並びは、行・`<br>`・画像・島・`<hr>` を 3 つずつ全ての順に並べ、「1 回のキーで余分に消えない」「切り取った分と残りの合計が元と同じ」「矢印で全ての文字に届く」を見る（`ContentEditableNothingLostTest`）。

**表に合わせない行**　4,272 行のうち 157 行（`ContentEditableNavigationTest#deviation` が理由と件数を持つ。BX-381 で 183 行から減った）。多くは `plaintext-only` でつないだ行に残る要らない `<br>` と、移した文字の見た目を保つ `<span style>`。編集の行では、見える文字が Chrome と同じことも照合する。

**続けた操作の表（BX-381）**　`scripts/contenteditable-operations.mjs` が、キー・IME・クリック・取り消しを続けた 3,904 通りを実機の Chrome で取る（`contenteditable/chrome-operations.txt`）。`ContentEditableOperationsTest` が操作ごとの HTML と選択を比べ、違う 1,096 行は、27 種の理由と違い始める所つきで `operation-differences.txt` に全て並べる（うち 320 行は見え方が同じで要素の分け方だけが違う）。一覧に無い違いも、一覧にあって無くなった違いも落ちる。

**完了条件**　表と一致し、違いを残す行は理由つきで試験に列挙する。直す前に落ちる。全件・性能の検査・MOD の検査が合格し、公開 API の署名は変わらない。エンジンが変わるので `2.0.0-rc.11` で [BX-367](#bx-367) の自動の項目を取り直す。rc.11 には BX-213（3D）も含めるので、取り直しは BX-213 の段が `dev` に入った後（利用者の決定。2026-12-23）。

<a id="bx-376"></a>

## BX-376　alpha の後に足す口（MOD と Lunex の要望）

どれも `@ApiStatus.NonExtendable` の型へのメソッドの追加か新しい型で、足しても互換が壊れない。上から順に行う。

| 件 | 今の状態 | 形（案） |
| --- | --- | --- |
| `copy`・`cut`・`paste` と `InputEvent#getDataTransfer` | イベントを送らない。`DataTransfer` はドラッグ＆ドロップ（BX-361F）で既にある | Clipboard API の `ClipboardEvent`（`getClipboardData`）と Input Events の `dataTransfer`。文字でない形式はビューの中だけで持つ。Lunex の PI-2 の前提 |
| `scrollIntoView` の指定 | 引数なしだけ（`block: "start"`）。見えている行も上端へ動く | CSSOM View の `scrollIntoView(ScrollIntoViewOptions)`（`block`・`inline`・`behavior`） |
| 見えないビュー | ホストが知らせる口が無い | Page Visibility の `Document#getHidden`・`getVisibilityState`・`visibilitychange`。見えない間は `requestAnimationFrame` を止め、タイマーを間引く |
| 温めの口 | 内部に `EnginePrewarm` があるが公開していない。見本の頁を描けば代わりになる | `BulixEngine` の static の口。MOD の EF3-4 の計測で差が出なければ、口を足さず `EnginePrewarm` を消す |

**計測を待つもの**　`<img>` と背景画像がホストのテクスチャを受け取る口、描き手をまとめて呼ぶ口。MOD の EF3-7 の値が出てから決める（独自要素は今も `HostDrawing#texture` で渡せる）。

**エンジンでは行わないもの**　`selectionStart` ほかは rc.10 で済み（BX-374）。IME の変換中の文字と候補の窓は入力の口（`HostInput#compositionUpdate`）と `EditState#caret` があり、残りは MOD。F5・F12 は MOD の画面の決め打ち。

<a id="bx-358"></a>

## BX-358　配布済み alpha と照合して beta を出す

BX-251 の公開後、[BX-367](#bx-367) の外部利用例（利用者が実装する拡張を含む）を配布済み alpha に対してコンパイルする。コンパイル済みの利用例を保存し、依存 JAR だけを次の候補に差し替えて実行する試験と、同じソースを候補に対して再コンパイルして実行する試験を分ける。署名・振る舞いの差を調べ、移行例と変更履歴に対応付ける。公開 API の構造変更をこの段まで先送りしない。

**完了条件**　説明のない破壊的差分 0。JS 対応表、Javadoc、安定度、既知の制限を配布物と照合する。GA 後の安定 API は SemVer に従い、廃止予定を少なくとも 1 minor 版で告知してから次の major 版以降で削除する。platform の対応版と inspect の試験的な範囲を明示し、beta を公開する。

<a id="legacy"></a>

旧 BX-262 の項目と引継ぎ先は[記録 13 の対応表](13_public_api_implementation_2026-12-21.md#legacy)を参照。
