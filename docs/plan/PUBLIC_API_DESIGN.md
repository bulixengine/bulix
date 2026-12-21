# Bulix 公開 API 設計（M6f）

2026-12-19 作成・2026-12-21 改訂　[本編の決定 DQ](ENGINE_REARCHITECTURE_PLAN.md#m6f) の実装契約。以下の型とコードは実装後の目標。進捗は [本編 §3.1](ENGINE_REARCHITECTURE_PLAN.md#roadmap)、公開条件は [§3.6](ENGINE_REARCHITECTURE_PLAN.md#ga) だけで管理する。

[1 境界](#m6f-1) ｜ [2 所有権](#m6f-2) ｜ [3 Web](#m6f-3)（[3D](#m6f-3d)・[3E](#m6f-3e)・[3F](#m6f-3f)・[3G](#m6f-3g)・[3H](#m6f-3h)） ｜ [4 入力と描画](#m6f-4)（[4A](#m6f-4a)・[4B](#m6f-4b)・[4C](#m6f-4c)） ｜ [5 拡張](#m6f-5)（[5A](#m6f-5a)・[5B](#m6f-5b)・[5C](#m6f-5c)） ｜ [6 Java UI](#m6f-6)（[6A](#m6f-6a)・[6B](#m6f-6b)） ｜ [7 配布候補](#m6f-7)（[7A](#m6f-7a)・[7B](#m6f-7b)・[7C](#m6f-7c)・[7D](#m6f-7d)・[7E](#m6f-7e)・[7F](#m6f-7f)・[7G](#m6f-7g)・[7T](#m6f-7t)・[7L](#m6f-7l)・[7W](#m6f-7w)・[7H](#m6f-7h)） ｜ [8 互換性](#m6f-8)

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

<a id="m6f-1"></a>

## M6f-1　公開範囲と移行先を固定する

M6a-4 でルート名を `io.github.bulixengine` に変えた直後に着手する。以下はルート直下のパッケージ。初回は既定の 5 成果物を維持し、パッケージ境界を先に検査する。型の分割と同時に利用者・生成元・サンプル・試験を移し、同じ段で旧入口を消す。旧名は改名前のソースから探せるように記す。

| 公開面 | 移す型・責務 | 許す依存と安定度 |
| --- | --- | --- |
| `web` | パッケージ `web`（M6f-3A で `api.dom`・`api.event` を移した）。DOM・HTML の要素の型・CSSOM・Window・観測者・メディア操作 | 他の公開面に依存しない。安定 |
| `ui` | `api.ui`、Signals、部品、生成した型付き CSS | `web` のみ。安定 |
| `host` | `BulixEngine`・`View`、入力、フレーム、出力、寿命、資源予算 | `web`・`extension`・必要な装置の契約。安定 |
| `extension` | 要素・振る舞い・描画内容・資源の提供。旧 `api.spi.ElementProvider` の後継 | `web` と自身の値型。安定 |
| `platform` | 装置、窓、転送、書体・動画の復号。旧 `VideoDecoder` 等 | 低水準の値型と実装者向けの契約。版を個別管理 |
| `inspect` | スタイル、断片、シーン、計測の読み取り | `web`・`host`。試験中 |
| `testing` | 入力台本・差分・再生（M6f-4B で `api.testing` から移した） | 上記の公開面のみ。安定 |
| `internal` | `core.*`・`common.*` の実装と公開契約への変換 | 外部公開しない。互換性保証外 |

- 公開宣言は内部実装を import しない。実装が公開インターフェースを実装し、既存の起動用の橋で結ぶ。診断は `Inspector.of(view)` から開き、安定した型の署名へ試験中の型や版依存の装置実装を出さない。GPU の共有には安定した不透明ハンドルを使う。
- `CoreApiBoundaryTest`・`ApiSignatureTest` の対象を手書きと CSS 生成先の全公開パッケージに広げる。移行中も旧・新両方を検査する。後の段で整備する API に移行先がある場合、先に最小限の受け口とその試験を用意する。クラスパスでもバイトコードの参照を検査する。JPMS の明示モジュール（公開パッケージだけを export）は [M6f-7H](#m6f-7h) で入れる（M6f-1 で決めた。内部参照の残る MOD と公式モジュールが読めなくなるため、7G・7T の内部参照 0 を先に確かめる）。
- MOD 側で `ModHealthRatchetTest` が改名前後の内部参照を同じ項目として追えるよう、M6a-4 の改名と同時に接頭辞を更新する。検査対象は本番コード。テスト用の内部型を本番に持ち込まない。

**完了条件**　既存の公開署名と MOD 台帳の各行に「移行する段・移行先または削除理由・利用例の試験」を割り当て、未分類 0。内部型を戻り値、総称型、継承元に混ぜた失敗例を検査で落とす。実装の移動だけで許可リストを増やさない。

**完了（2026-12-19）**
- **台帳**　`core/src/test/resources/public-api-migration.txt` に公開の最上位の型 184（入れ子を含む）を 154 行で割り当てた（型の行と、移す先が外側と違う入れ子・メンバーの行。段は M6f-2 10・3A 66・4 34・5 9・6 31・7 4）。MOD の `mod-internal-imports.txt` は 101 行の全てに段（M6f-2 7・3A 16・4 26・5 31・6 3・7 18）・移行先・利用例の試験を足した。当初 `core.paint`・`core.dom` の行を M6f-3A〜5 に割り当てた。公開の口を用意した後の MOD の移行は [M6f-7](#m6f-7) に集約した。
- **番人**　`PublicApiMigrationTest`: 未分類 0・消えた型とメンバーの行 0・面と段の値・試験のクラスファイルがその型（メンバーの行ならそのメンバー）を実際に参照すること・面の依存の向き（`PublicFaces#ALLOWED`。`web` は他の面を見ない、`ui`・`extension` は `web` だけ、`host` は `web`・`extension`・`platform`、`inspect` は `web`・`host`）・`@ApiStatus.Internal` の宣言（漏れた内部の口 10 個）は外側に頼らず自分の行を持つこと。`PublicApiLeakTest`: 署名（戻り値・引数・総称の引数と境界・上位の型・throws・欄）の内部型を反射で、公開のクラスファイルの定数（記述子・総称の署名・文字列の名前）の `core`・`common`・`internal`・MOD をクラスファイルで落とす。どちらも内部型を混ぜた見本（戻り値・総称・上位・境界・欄・throws・配列・本体・文字列の名前）が落ちることを確かめる。`CoreApiBoundaryTest`・`ApiSignatureTest` は `PublicFaces#PACKAGES` の全ての根（今は `api` だけが在る）を見る。MOD の `ModHealthRatchetTest` は各行の段・移行先と、試験がその型・使う MOD のクラス・その直の呼び手を名指すことを見る。
- **見つけた問題**　`MutationObserver.Factory` は実装を差し込む可変の static（プロセスに 1 つ）で、M6f-3A で消す行にした。利用例の試験を足す中で、面の外へポインタが出ても `mouseout`・`mouseleave` が届かない欠陥を見つけ、`InputRouter#mouseLeave` を何も無い所への移動と同じ境界の事象にした（回帰カタログに 1 行）。
- **残り**　台帳の段で型を面のパッケージへ移し、同じ段で旧い入口と行を消す（台帳の鍵を新しい名前にする）。明示の JPMS は M6f-7。

<a id="m6f-2"></a>

## M6f-2　Engine・View・文書の寿命と実行順

1. `BulixEngine`（M6a-4 で `EnderEngine` から改名）の静的設定を `BulixEngine.builder()` へ移す。作業スレッド、装置、総予算、共有可能な復号結果をエンジンが所有する。`BulixEngine.html(html).build()` も残し、この入口だけはビューを閉じると専用エンジンも閉じる。
2. `WebViewSurface` を `View` へ移す（済み）。各ビューが寸法、DPR、入力、描画先、時計、予算の配分、拡張の実体、資源解決を持つ。共有キャッシュの鍵に解決元と資源の版を含め、同一性を保証できない入力は共有しない。`EngineSurface.servicesFor` のビュー別の翻訳・資源設定を維持し、全 JVM に効くとする旧 Javadoc を直す。
3. `view.load(html)` で古い文書のタイマー・rAF・購読・要素状態・文書書体を終了し、新しい Window と Document に切り替える。ビュー設定と明示的にビューに置いたモデルだけを維持する。旧文書の遅延通知は文書世代で破棄する。`close()` は再実行可能。エンジン終了時は子ビューを先に閉じ、GPU の完了待ちを解消し、所有する装置だけを解放する。
4. 1 面に論理処理の実行列を 1 本置く（既存の `LogicLoop`）。既定は呼び手が直列に駆動し、ワーカー方式では `view.post(window -> …)` から DOM を扱う。外部スレッドが送れるのは仕事・入力・リサイズ・フレーム要求。直接の DOM 操作は論理側、装置操作は描画側に限定し、違反は `IllegalStateException`。各入口にスレッド条件を記す。ホストからの投入とページ内のマイクロタスクは区別する。

**完了条件**　`SurfaceContextIsolationTest` を公開 API で実行する。同名の資源・翻訳・書体が異なる 2 面を交互に描き、片面の再読込・終了後も他面の結果が不変。手動時計で呼び手／ワーカー両方式のイベント順、終了後の通知 0、二重解放 0 を確認する。

**完了（2026-12-19）**
- **型**　`api` の 8 型を `host` へ移した: `BulixEngine`（インスタンスを持つエンジン）・`View`（旧 `WebViewSurface`）・`ViewFont`・`ViewState`・`ViewLifecycleListener`（旧 `Surface*`）・`ResourceBudget`・`ResourceUsage`・起動用の橋 `EnginePlatform`。`web.Window` に最小の受け口（`getDocument`）を置いた。旧い入口（`api.*` の 8 型・静的な `workerThreads`/`resourceBudget`・ビューの `resourceBudget(budget)`・別名 `GPU_OFFSCREEN`・`hostDevice(long)`）は同じ段で消した。台帳の M6f-2 の行は「済み」にし、済んだ段の行が面のパッケージに無い・「済み」で始まらないと `PublicApiMigrationTest` が落とす。
- **エンジン**　`BulixEngine.builder()` の作業スレッド・総予算・動画の復号の口をエンジン（`common.EngineRuntime`）が持つ。ビューの文脈（`HostServices#workers`）がエンジンの池を差し込むので、並列の区間（`LayoutTaskPool`。文脈の口は 1 つの `Scope` に畳んだ）はエンジンの池で動き、プロセスの既定の池は global の文脈（MOD・単体の試験）だけが使う。`engine.createView()` でビューを作り、`close()` は子のビューを作った順に閉じてから池を止める。`BulixEngine.html(html).build()` はビューを閉じると専用のエンジンも閉じる。
- **ビュー**　組み立ては `common.ViewSetup`（書体の目録・画像の読み方・差し込み口・描画器）。開いた書体の共有の表（`LoadedFace`）の鍵にファイルの版（大きさと更新時刻）を入れ、同じパスを書き換えたファイルを前の版で使い回さない。翻訳・資源の Javadoc の「全 JVM に効く」を直した。
- **文書の世代**　`load` は論理の側の 1 つの仕事で、前の文書の `@font-face`（ビューの登録簿）を捨て、文書を替え（タイマー・rAF・購読・補間・要素の状態はビューの核が捨てる）、新しい `Window`（世代の番号つき）を公開する。前の文書の `@font-face` が次の文書に残る欠陥を見つけて直した（回帰カタログに 1 行）。
- **実行順**　論理の実行列は `LogicLoop` の 1 本。既定は呼び手方式、`View.Builder#workerThread` でビューが持つスレッド。`post(window -> …)` はどのスレッドからでもよく、入れた順に動き、`CompletableFuture` で終わり・失敗を返す。DOM（`window`・`document`・タイマー・`scene3d`）は論理の側（`LogicLoop#mayTouchLogic`）、装置（`frame`・`pixels`・`writePng`・`texture`・`resize`・`close`）は描画の側だけで、違反は `IllegalStateException`。手動の時計は論理の側の順で進める（先に入れた入力は前のフレームの時刻に起きる）。
- **終了**　`close` は何度呼んでもよい。閉じた後は寿命の通知・`post` の仕事（取り消して返す）・頼みのフレーム（タイマー・rAF・観測者）・入力を動かさない。
- **試験**　`ViewOwnershipTest`（エンジンの池・子のビューを先に閉じる・二重解放 0・専用のエンジン・文書の世代・呼び手とワーカーのイベントの順と時刻の一致・スレッドの条件・終了後の通知 0・実行列の順と失敗）。`SurfaceContextIsolationTest` は公開 API の同じエンジンの 2 つのビューで、翻訳・資源・画像・`@font-face` が同じ名前で違う組を交互・再読込・終了・2 本のスレッドで確かめ、書き換えた書体のファイルの版を見る（Windows は写したファイルを書き換えられないので Linux の CI で見る）。
- **残り**　ビューの間で GPU の装置を分け合うこと（今は各ビューの描画器が自分の装置を持ち、閉じるときに解放する）は [M6f-4C](#m6f-4c)。MOD の台帳の M6f-2 の 7 行（`EngineView`・`LogicLoop`・`ViewHost`・`EngineContext`・`Ownership`・`Clock`・`LayoutTaskPool`）は移行先を用意し、MOD のセッションを移す [M6f-7](#m6f-7) の行にした。`Document#getLifetimeSignal` の削除は M6f-3A で済み、文書の終わりは Window の `pagehide` で知らせる（Java UI の Mount は [M6f-6A](#m6f-6a) でそこで閉じる）。`EnginePlatform` を出さないパッケージへ移すのは明示の JPMS と一緒に [M6f-7](#m6f-7)。

<a id="m6f-3"></a>

## M6f-3　Web の名前と動作をそろえる

M6f-2 の後に [3A](#m6f-3a) → [3B](#m6f-3b) → [3C](#m6f-3c) の順に実施する（3A〜3C は 2026-12-20 に完了）。2026-12-20 に、Web で普通に使う属性と編集・ドラッグ＆ドロップの欠けを埋める [3D](#m6f-3d) → [3E](#m6f-3e) → [3F](#m6f-3f) → [3G](#m6f-3g) を足し、3D の中から要素の言語を [3H](#m6f-3h) に分けた（3D は 2026-12-20 に完了）。alpha と MOD の切り出しの前に済ませ、M6f-7 と並行してよい（3G は M6f-7A の窓の契約の後）。初回公開までに、利用者と同じ Java API から WPT の原文を動かせることを示す。GraalJS を使うのは開発用の試験だけとする。

<a id="m6f-3a"></a>

### M6f-3A　Web IDL と Java の対応、型階層

Web IDL の操作は同名、属性は `getX/setX`（読取専用は getter のみ）、nullable は `@Nullable`、辞書は Options 型、コールバックは関数型とする。`sequence<T>` は `List<T>`、`NodeList`・`HTMLCollection` は専用型とする。非同期の結果は `CompletionStage<T>` で受け、DOM を扱う継続は論理側に戻す。

型は `EventTarget → Node → Element → HTMLElement → HTMLInputElement` のように継承する。Document、DocumentFragment、CharacterData は Node の派生型、Text と Comment は CharacterData の派生型とする。`createElement("input")`、HTML の解析、複製、検索のいずれから得ても、同種の要素が同じ公開インターフェースを実装する。型判定のために内部のタグ表を外部へ出さない。

| 現在の入口 | 採用する操作と移行方法 |
| --- | --- |
| `WebViewSurface.document().dom()`・`WebDocument` | `view.window().getDocument()` に一本化。ID 照会は Document、作者 CSS の調査は inspect |
| Surface のタイマー・rAF、Document の画面寸法・DPR・スクロール・`matchMedia`・`getComputedStyle` | `Window extends EventTarget` へ移す。要素のスクロールは Element に残す |
| `Element` に共通化したフォーム・動画操作 | 対応する HTML 要素の型に分ける。汎用の照会結果からは `instanceof` で絞る |
| `getContentRect`・`getVisibleClientRect`・独自の配置通知 | 内部照会は inspect、標準の変更通知は対応する Observer |
| `getLifetimeSignal`・`updateTextContent`・`adoptStyleRules(owner, …)` | 文書の終了は host、購読と Text の再利用・同名規則の衝突検査は ui。規則の挿入・削除とシート採用は標準 CSSOM に分ける |

`CustomEvent.detail`、`dataset`、`AbortController` と既存の `AbortSignal`、`CSSStyleSheet` の規則操作と `adoptedStyleSheets` を整備する。名前の置換だけで済ませず、イベント型の大文字小文字、伝播・取消、シートの順序と共有時の更新、変形を含む `getBoundingClientRect()` を動作で固定する。論理側の位置照会は未反映の変更を解決し、通知やフレーム確定を二重に行わない（DP）。

**完了条件**　対応する Web IDL のメンバーごとに JS 表現・Java 署名・期待値・試験名を記録し、全行の署名と型関係を検査する。Java 固有の表記差は理由を残す。Web 型上のホスト専用メンバーは 0。

**完了（2026-12-20）**
- **型**　`api.dom`・`api.event` の全ての型をパッケージ `web` へ移し（71 の最上位の型）、入れ子をやめた: `NodeList`・`HTMLCollection`・`DOMTokenList`、`Text`・`Comment`（`CharacterData` の派生）・`DocumentFragment`、`UIEvent` ほかのイベント（`MouseEvent`・`PointerEvent`・`WheelEvent`・`KeyboardEvent`・`FocusEvent`・`InputEvent`・`CompositionEvent`・`CustomEvent`・`FormDataEvent`・`SubmitEvent`）、`AbortController`、`MutationObserverInit`・`MutationRecord`・`MutationCallback`。mixin は Java のインターフェース（`ParentNode`・`ChildNode`・`NonDocumentTypeChildNode`・`NonElementParentNode`）。フォーム・メディアの操作は `HTMLInputElement`・`HTMLButtonElement`・`HTMLSelectElement`・`HTMLTextAreaElement`・`HTMLOutputElement`・`HTMLFieldSetElement`・`HTMLObjectElement`・`HTMLFormElement`・`HTMLMediaElement`（`HTMLVideoElement`・`HTMLAudioElement`）へ分け、同じ種類の要素は作り方（`createElement`・解析・複製・`innerHTML`）に依らず同じ型（内部の実装 `core.dom.node.HtmlElementKinds`。タグの表は出さない）。
- **Window**　文書ごとに 1 つ（`HtmlDocument` が持つ `DomWindow`。`document.getDefaultView()` は null にならない）。`Window extends EventTarget` で、節のイベントは文書の後に Window へ伝わる（`load` は除く）。タイマー・rAF（ビューが差し込む口。ビューに読み込まない文書では持たない）・ビューポート・スクロール・`matchMedia`・`getComputedStyle` と、IDL のコンストラクターの口 `newEvent`・`newCustomEvent`・`newAbortController`・`newMutationObserver`・`newResizeObserver`・`newIntersectionObserver`・`newCSSStyleSheet` を持つ。文書の終わりに `pagehide` を送る。
- **消した入口**　`WebDocument`・`View#document`・`dom`・タイマー・rAF・`scrollToAnchor`、`EnginePlatform`・`BulixEngine` の `createEvent`・`createAbortController`、`MutationObserver` の static の `Factory`（プロセスに 1 つの口）、`Document#getLifetimeSignal`（`ui` の `Mounts` が Window の `pagehide` で止める `AbortController` に替えた）・`adoptStyleRules`・`LayoutObserver`、`Node#updateTextContent`（`ui` が `CharacterData#setData` を使う）、`Element#getContentRect`・`getVisibleClientRect`（観測者の実装の内部へ。調べる口は [M6f-4C](#m6f-4c) の inspect）、`FormData` の `size`・`isEmpty`（`entries`・`keys`・`values` を IDL の名前に）。
- **CSSOM**　構築したシート `CSSStyleSheet`（`insertRule`・`deleteRule`・`replaceSync`・`disabled`・`cssRules`）と `Document#get/setAdoptedStyleSheets`。採用できるのはシートを作った文書だけ（`NotAllowedError`）。並びの順・共有したシートの更新・無効のシートを動作で固定した。`ui` の型付き CSS（`StyleClass`・`Theme`）は同名の規則の衝突を自分で調べてから構築したシートを採用する（`AdoptedRules`）。
- **対応表**　`core/src/test/resources/web-idl-mapping.txt`（657 行: 型 74・メンバー 583）が各行に IDL・JS・期待値・試験・差異を持ち、`WebIdlMappingTest` が ① web の公開の型・メンバーが全て行を持つ（IDL に対応の無いホスト専用のメンバー 0。消えたメンバーの行も 0）② 型の行の IDL の上位の型・mixin を Java の型が実装する ③ 名前の規約（属性 `x` は `getX/isX/setX`、操作は同名、定数は同名）から外れる行は差異の欄に理由がある ④ 試験の欄の試験がその型・メンバーを参照する（定数はソースで）を検査する。表に無いメンバーは `-Dratchet.update=true` で規約から行を作る。
- **Java 固有の表記差（主なもの）**　IDL のコンストラクターは realm を持つ Window の `newX`（Java の `new` では文書・ビューを決められない）。callback の関数型のメソッドは `call`。辞書の字句は組み立て口（`builder()`・`of`）。`DOMRect` は不変の `DOMRectReadOnly`。`DOMException` は非検査例外。`sequence`・`FrozenArray` は変更できない `List`、`DOMStringMap` は生きた `Map`、`Promise` は `CompletionStage`、`any` は `Object`、省略できる引数は多重定義、可変長の引数は Java の可変長引数。`adoptedStyleSheets` は写しの `List`。`CSSStyleRule#getStyle` は読むだけ。`style`・`dataset`・`focus`・`blur` は全ての要素の型が持つので `Element` に置いた。MathML の要素の `tagName` も大文字（MathML の名前空間を持たない）。`HTMLInputElement#value` は `value` 属性を映す（汚れた値の旗を持たない）。`MediaQueryList` は `change` イベントを持たない。`CSSStyleSheet` は `StyleSheet` を継がず、`newCSSStyleSheet` は `CSSStyleSheetInit` を取らない。
- **動作で直したもの（回帰カタログに 9 行）**　イベントの型の大文字小文字を区別しなかった・HTML の要素の `tagName` が小文字・`wheel` の向きと単位・`KeyboardEvent#code`（"Key65"）と `location`・`toggleAttribute(名前, true)` が値を空にした・`outerHTML` の設定（親が無い・親が文書）・`document.title` の空白・`select#value` が空・検証に加わらない部品の `checkValidity`・`reset` が最初の書き換えの前の既定を失った・`MutationObserverInit` で `attributes` を省くと `TypeError`。
- **試験**　`WebTypeHierarchyTest`（型の継承と mixin・作り方に依らない要素の型・mixin の操作・`CharacterData`）・`WindowEventsTest`・`ConstructedStyleSheetTest`・`MovedMemberHomesTest`・`ElementGeometryAndDatasetTest`（変形を含む `getBoundingClientRect` と `offset*` の違い・`dataset`）・`UiEventFieldsTest`・`IdlConstantsTest`・`FormControlTypesTest`・`ObserverOptionsTest`・`DomMemberCoverageTest`・`WebIdlMappingTest`。台帳 `public-api-migration.txt` の web の 71 行は「済み（M6f-3A）」（`PublicFaces#DONE_STAGES`）。
- **残り**　MOD の台帳の M6f-3A の 16 行は、MOD の画面の入力が要素の種類を読む 4 行（`ControlKind`・`ElementDefinition`・`ElementRole`・`StandardElements`）を [M6f-4B](#m6f-4b)（`view.input()` の `EditState` と描画済みの `HitResult`）、動画の復号の 2 行（`MediaControls`・`VideoPlayer`）を [M6f-5](#m6f-5)、サーバーのセッションが内部の木を読み書きする 10 行（`HtmlNode` ほか・`common.Document`・`ScrollState`・`UiTimers`）をセッションを View へ移す [M6f-7](#m6f-7) へ移した（公開の口は web に済んでいる）。`Element#getContentRect`・`getVisibleClientRect` に当たる調べる口は M6f-4C の inspect。

<a id="m6f-3b"></a>

### M6f-3B　公開 Java API で DOM の動作を固定する

空の `<ul id="list"></ul>` を読み込んだ例。変更前に取得した 2 種類のコレクションと、追加後に取り直した節を比較する。

```java
var document = view.window().getDocument();
var list = document.getElementById("list");
var children = list.getChildren();
var matches = list.querySelectorAll("li");
var item = document.createElement("li");
item.setTextContent("保存");
list.append(item);
assertSame(item, list.querySelector("li"));
assertEquals(1, children.getLength());
assertEquals(0, matches.getLength());
item.remove();
assertEquals(0, children.getLength());
```

| 検証 | 合格の判定 |
| --- | --- |
| 同一性・構造 | 移動・再検索で同じ節、複製で別の節を得る。`children` と `childNodes` は更新され、`querySelectorAll` は取得時の構成を保つ |
| 例外と副作用 | 自分自身の挿入は `HierarchyRequestError`、存在しない子の削除は `NotFoundError`。例外の前後で木と通知件数が変わらない |
| イベント | 捕捉→対象→バブリング、取消可能なイベントの `preventDefault`、`stopPropagation`、`once`、AbortSignal による解除を記録した列で比較する |
| 非同期 | 手動時計でタスク終了時のマイクロタスク、MutationObserver の通知、次の描画機会の rAF、期限を迎えたタイマーを追う。時刻と描画機会を固定し、タイマーと rAF の無条件の先後は仮定しない。Promise と混在する例は 3C で照合する |
| CSSOM | 枠と余白のないブロックの幅を 100 → 200 px に変更し、直後と次フレームの `getOffsetWidth()` が 200。変形が矩形とレイアウト幅に与える違いも確認する |

**完了条件**　`EventContractTest`・`DomValueContractTest` と上表を公開 API だけで実行し、3A の対応表の期待値を照合する。既存の `WptDomBehaviorTest` は JUnit 移植として区別し、内部型を直接使った結果を原文実行の証拠にしない。

**完了（2026-12-20）**
- **試験**　上表の 5 行を `web` の契約の試験で固定した。同一性・構造と例外と副作用は `DomTreeContractTest`（上の例・移動と複製・断片の挿入・失敗した 8 種の変更が `HierarchyRequestError`／`NotFoundError` で木と通知の件数を変えない・挿入する節を前の親から外さない・`CharacterData` と `splitText`）、イベントは `EventContractTest`（Window → 文書 → 対象 → Window の列・`once`・配送の途中の中止と `removeEventListener`・捕捉の途中の `stopPropagation` と取り消し）、非同期は `TaskOrderContractTest`（手動の時計でタスクの終わりのマイクロタスク・`MutationObserver` の通知の順と 1 回へのまとめ・入力のリスナーごとの checkpoint と `dispatchEvent` の中の checkpoint の無さ・次の描画の機会の rAF と取り消し・期限の順のタイマー・閉じた後に何も動かない）、CSSOM は `CssomContractTest`（幅 100 → 200 px の直後と次のフレーム・クラス・構築したシート・親の幅・問いが大きさの観測者へ二重に知らせない・変形は矩形だけを変える）。`WebContractTestsUsePublicApiTest` が、この 5 つ（`DomValueContractTest` を含む）のクラスファイルが公開の面の外の型を名指さないことを見る（内部の型を使う `WptDomBehaviorTest` を見分けることも確かめる）。`WptDomBehaviorTest` の Javadoc に JUnit への移植で原文の実行の証拠でないことを書いた。
- **対応表の期待値**　`WebIdlMappingTest#expectationsMatchTheJavaSignatures` が、対応表のメンバーの行 584 の期待値を署名と照らす: `→ T` は IDL の型から Java の型への規約（`long` は `int`、`sequence` は `List`、`Promise` は `CompletionStage`、インターフェースは部分型を返してよい）、`= N` は定数の値、「次の読み出しが書いた値を返す」は同じ型の読み出し、`新しい X` ほかは作る型。照らせない形の期待値は落とす。これで `MutationObserverInit#getAttributeFilter` が `Set` を返していた（IDL は `sequence<DOMString>`。書いた順を失う）のを見つけ、`List` にした。
- **マイクロタスク**　Window に `queueMicrotask(Runnable)`（HTML §8.6）を足した。文書ごとの列（`core.dom.node.Microtasks`）で、エンジンが利用者のコールバック（リスナー・タイマー・rAF・観測者・`View#post` の仕事）を呼ぶ口が入れ子の深さを数え、外側に利用者のコードが無くなったところで checkpoint を行う（HTML §8.1.4.4。Java のコードを JavaScript の役とみる。入力から来たイベントはリスナーごと、タスクの中の `dispatchEvent` はタスクの終わり）。`MutationObserver` の通知はこの列の 1 つのマイクロタスク（DOM §4.3.2）にし、フレームの初めにだけ渡していた経路（`MutationObserverManager#flush`・`hasPending`）を消した。ホストのスレッドから直に入れた分は、フレームの初め（rAF の前）の checkpoint で動く。1 回の checkpoint は 10,000 個までで、残りは次の checkpoint へ（自分の通知の中で観測中の木を変え続ける観測者でホストを止めない）。
- **直したもの（回帰カタログに 7 行）**　解析で作った節の複製の `ownerDocument` が null（文書の複製の子孫は複製した文書に属する）・同じフレームのタイマーが期限の順でなく表の並びで動いた・先のタイマーが消したタイマーが動いた・同じフレームで取り消した rAF が動き番号の大きい rAF が頼んだ順で動かなかった・配送の途中で外したリスナーが呼ばれた（登録に DOM の removed の印を持たせた）・変更の通知がタスクの終わりでなく次のフレームまで遅れた・`attributeFilter` の型。
- **残り**　Promise と混ぜた順は [3C](#m6f-3c)（JS の Promise のジョブはこの列に入れる）。タイマーと rAF が同じフレームで両方動くときの先後（今は rAF が先）は仮定せず、決めない。

<a id="m6f-3c"></a>

### M6f-3C　GraalJS で少数の WPT を原文のまま実行する

**選定**　実装前に次の 4 区分から最低 1 本ずつ、別々のテストを固定する。候補は `dom/nodes/`・`dom/events/`・`dom/collections/`・`dom/abort/`・`css/cssom/`・`css/cssom-view/`・`html/dom/` 周辺。固定版の実在パスで選び、選定理由と必要な API を残す。

| 必須区分 | 原文で確認する内容 |
| --- | --- |
| 同期 DOM | `testharness.js` の `test` で同じ節の JS 参照同一性、型、例外のいずれかを検査 |
| 非同期 | `promise_test` または `async_test` で Promise と DOM 変更通知の順序を検査し、完了報告まで待つ |
| CSSOM | JS からスタイルを変更して算出値または配置を読み、Java での同じ操作と一致 |
| 動的 reftest | JS が DOM を変更し、`reftest-wait` を解除する例。変更がないと参照画像と一致しないものを選ぶ |

**文書の読み込み**　初回は単一の Window で完結する通常の同期スクリプトを含む文書を選ぶ。公開の `host` 側に任意のスクリプト実行コールバックを設け、文書の解析開始前に登録する。実行位置で解析を一時停止し、その時点の Window、スクリプト本文または解決済み URL を論理側で渡す。実行後に解析を再開し、文書のイベントを通常の経路で送る。全文解析後にスクリプトを一括実行すると、後続の要素が早く見えてしまう。未登録時は JS を実行せず、コールバックの型に GraalJS の型を含めない。

1. **入力を固定する。** 夜間検査と同じ [denominator.tsv](../../core/src/test/resources/wpt/tiers/denominator.tsv) の先頭から WPT の SHA を読む。JUnit 移植用の `WptHarness.PINNED_SHA` と混ぜない。専用の一覧に SHA、区分、パス、参照、依存資源、期待するサブテスト名または画像の一致条件を保存する。夜間検査の取得範囲にない DOM 文書・`resources/` も同じ版から用意し、元のテスト・参照・`testharness.js` を改変しない。
2. **実行環境を分ける。** `dev` のテスト専用ソースセットと新設タスク `:core:wptJsSmoke -Pwpt.root=<WPT の木>` で実行する。文書ごとに新しい JS コンテキストと拡張なしの View を使う。公開の手動時計・フレーム駆動・画素出力を利用し、`internal`、旧 `core/common`、内部試験ヘルパーへの依存を検査で禁止する。テストに任意の Java クラスやファイルへのアクセスを渡さない。
3. **公開 API へ変換する。** JS の `document.body`、`el.style.width = "200px"`、`el.offsetWidth` を `getBody()`、`getStyle().setProperty("width", "200px")`、`getOffsetWidth()` に対応させる。同一文書の同一節には同じ JS ラッパーを返し、プロトタイプ、例外名、添字、コールバックを変換する。DOM・CSS 計算、イベント伝播、通知順の不足はエンジン側で直す。テスト別の戻り値や JS 側での代替 DOM は禁止する。
4. **完了を観測する。** 原文のスクリプトを文書内の順に実行し、Promise のジョブと公開のマイクロタスク処理を論理側で連携させる。harness の結果・完了コールバックから全サブテストを回収する。動的 reftest は load・書体・初回描画を待ち、ルートに `TestRendered` を送り、原文が待機を解除した後の描画と参照を比較する。JS を止めた対照が同じ合格にならないことも確かめる。

**完了条件**　CI で固定した全例が完了し、期待するサブテストの欠落・失敗、画像不一致、未実行、タイムアウトが全て 0。失敗を「実行環境・接続層・公開 API 不足・動作差」に分類する。対象を外して合格扱いにしない。[本編 §4.3](ENGINE_REARCHITECTURE_PLAN.md#wpt-gates) に従って別集計し、[P7g](ENGINE_FEATURE_PLAN.md#p7g) に一覧と実行環境を引き継ぐ。全件実行、包括的な `idlharness.js` や `testdriver.js` 対応は alpha の条件に含めない。

**完了（2026-12-20）**
- **文書の読み込み（エンジン）**　公開の口 `host.ScriptHost`（`runScript(Window, Script)`・既定で何もしない `enqueueMicrotask(Window, Runnable)`。`Script` は要素・本文・`src`）を `View.Builder#scripts` で登録する。登録したビューの文書は `common.DocumentScripts` が読む: 解析器（`HtmlParser.DocumentParse`・`TreeBuilder#advance`）は `</script>` で止まり（HTML §13.2.6.4.8。外来要素と `template` の中は止めない）、最初のスクリプトの前にそこまでの木を文書として据える。以後の解析器の挿入は DOM の操作（`appendChild`・`insertBefore`・`setAttribute`・文字の継ぎ足し）になり、`MutationObserver` に見える。動かすのは古典的なスクリプト（種類なし・JS の MIME）だけで、`src` はビューの資源の解決で読む（読めない・空なら動かさない）。1 本を 1 つのタスクとし、戻ると checkpoint。`src` と `defer`/`async` を持つものは解析の後に書いた順。最後に `DOMContentLoaded`（泡立つ）と Window の `load` を信頼されたイベントで送る（登録が無くても送る）。登録が無ければ前と同じく全文を一度に解析する。
- **マイクロタスクの 1 本の列**　実行系が `enqueueMicrotask` で true を返した分はエンジンの列に入れない（`DomWindow.ScriptJobs`）。GraalJS の実行系は、自分のコードが動いている間に入った DOM のマイクロタスク（変更の通知・`queueMicrotask`）を JS のジョブの列（Promise と同じ列）へ入れるので、Promise のジョブと通知の順が仕様どおりの FIFO になる（V8 と Blink の共有と同じ形）。外では今までどおりエンジンの列。
- **実行器（dev のテスト専用）**　ソースセット `wptJs`（`core/src/wptJs`。依存はエンジンの `main` の出力と GraalJS 24.2.2 の `polyglot`・`js-community` だけ）と `:core:wptJsSmoke`。文書ごとに新しい `View`（`BulixEngine.html(...).manualTime().scripts(...)`）と JS の文脈。JS の束縛は対応表 `web-idl-mapping.txt` から作る（インターフェースの型階層・属性・操作の多重定義・定数・`Window#newX` のコンストラクター・辞書。同じ節に同じラッパー、`DOMException` は名前と旧来の番号、添字と反復、`CSSStyleDeclaration` の camelCase、Window の名前つきの節）。JS には注釈した橋のメソッドしか見せず、クラスの検索・入出力・スレッド・ネイティブを許さない。`testharnessreport.js` は wptrunner と同じく実行環境のものに差し替え、完了のコールバックから全サブテストを回収する。reftest は最初の描画の後にルートへ `TestRendered` を送り、`reftest-wait` が外れた後のフレームを地の色が白の画素で参照と比べる。JS を止めた対照（スクリプトのホストを登録しない）も毎回回す。
- **選定と結果**　一覧 `core/src/wptJs/resources/wpt-js/selection.tsv`（版は `denominator.tsv` の先頭と同じ `76f161b`、区分・パス・参照・依存資源・期待するサブテスト名・選定理由・必要な API）。原文は同じ版から改変せずに `core/src/wptJs/tree` へ写した（`-Pwpt.update`。改行も変えない）。**5 本・4 区分が全て合格**: 同期 DOM `dom/nodes/Element-remove.html`（4。外部の `ChildNode-remove.js`）と `dom/nodes/CharacterData-insertData.html`（18。`INDEX_SIZE_ERR` と `unsigned long`）、非同期 `dom/nodes/MutationObserver-callback-tricky.html`（2。`promise_test` で通知が後の Promise のジョブより先）、CSSOM `css/cssom/getComputedStyle-live.html`（1。Java の同じ操作とも照合）、動的 reftest `css/css-backgrounds/child-move-reveals-parent-background.html`（参照と画素一致）。サブテスト 25 PASS・画像 1 一致、欠落・失敗・未実行・タイムアウト・捕まらない例外 0。対照は 4 本が未実行・reftest は参照と不一致。変異で、マイクロタスクを JS の列へ渡す口を切ると非同期の 2 本が落ちることを確かめた。結果は `core/build/wpt-js/results.tsv`、CI は `build.yml` の「JS WPT (GraalJS)」と `scripts/ci-linux.sh`。
- **試験と番人**　`ScriptHostContractTest`（9。解析の一時停止・`head` のスクリプト・解析器の挿入の通知・`defer` と文書のイベント・古典的なスクリプトだけと例外の後の続行・登録なし・スクリプトごとの checkpoint・実行系のジョブの列・文書の入れ替え）を公開の契約の試験に加えた（`WebContractTestsUsePublicApiTest`）。`WptJsRunnerUsesPublicApiTest` が、実行器のソースが公開の面の外の型を名指さないこと・ソースセットが試験の補助に依らないこと・JS の文脈の制限・一覧の版と 4 区分と写しの木を見る。
- **直したもの（回帰カタログに 1 行）**　`getComputedStyle` が取った時点の写しを返し、後の変更が前に取った宣言に出なかった（CSSOM §9 の生きた宣言。`core.dom.node.LiveComputedStyle`）。失敗の分類: 動作差 1（これ）、実行環境 1（参照の地が透明でブラウザの画面の白と違った。実行器の地の色を白にした）、接続層・公開 API 不足は束縛を作る間に直し、固定した例には残っていない。
- **残り（P7g へ）**　`document.write`・モジュール・`readyState`・`iframe`・`testdriver.js`・`idlharness.js` は無い。`load` は画像と書体を待たない。最初のスクリプトの後は文書のマクロ（`CustomTagExpander`）を展開しない。対象を広げるときは同じ実行器と一覧の形を使い、§4.3 の別集計に足す。

<a id="m6f-3d"></a>

### M6f-3D　一般的な属性と HTMLElement のプロパティ

2026-12-20 に足した段（3D〜3G）。Web で普通に書く属性と、それを Java から読み書きする口が欠けていた。配布用の枝の生成（alpha）と MOD の切り出し（[M6a-5](ENGINE_REARCHITECTURE_PLAN.md#m6a-5)）の前に済ませる。属性は HTML の仕様どおりに動かし、エンジン独自の属性・値を足さない（決定 CH）。

| 属性・口 | 今 | この段で |
| --- | --- | --- |
| `hidden`（`until-found`）・`inert`・`tabindex`・`popover`・`dir="ltr"/"rtl"` | UA の CSS とフォーカスで動く | `dir="auto"`（最初の強い文字・入力欄は値）、`until-found` の `beforematch` と表示（断片へのスクロール） |
| `title` | 何も出ない | ツールチップ: 最も近い祖先の `title`、注入した時計で遅延、動かす・押す・スクロールで消す。エンジンが状態を決め、`view.input()` の口で文字列と位置を公開し、標準の窓はエンジンが描く |
| `autofocus` | dialog の中だけ | 読み込み後に文書で最初の `autofocus` へフォーカス（1 回だけ・ユーザーの操作の後はしない） |
| `accesskey` | 無い | Alt（macOS は Ctrl+Option）＋キーで、押せる要素は押し、ほかはフォーカス。`accessKeyLabel` |
| `lang` | セレクタの `:lang()` だけ | プロパティ `lang` だけ。書体の選択と字形は [3H](#m6f-3h) へ分けた（エンジンに辞書によるハイフネーションは無く、`hyphens: auto` は `&shy;` だけで割る） |
| `spellcheck`・`autocapitalize`・`autocorrect`・`inputmode`・`enterkeyhint` | 無い | 対応するプロパティと、`FocusInfo` で IME へのヒントとしてホストへ渡す（綴りの検査器は持たない） |
| `HTMLElement` | `offset*` だけ | `title`・`lang`・`translate`・`dir`・`hidden`・`inert`・`accessKey`・`accessKeyLabel`・`autofocus`・`tabIndex`・`spellcheck`・`autocapitalize`・`autocorrect`・`inputMode`・`enterKeyHint`・`popover`・`nonce`・`innerText`/`outerText`・`click()`・`showPopover()`/`hidePopover()`/`togglePopover()`。`contentEditable` は 3E、`draggable` は 3F |
| `<style>`・`<link rel=stylesheet>` | 読み込みの時に集めるだけ（後で DOM に足すと当たらない） | 挿入・削除・中身の変更・`media`・`disabled` を作者のシートへ反映。`document.styleSheets`（`StyleSheetList`）・`HTMLStyleElement#sheet`・`HTMLLinkElement#sheet` |

**完了条件**　各行を公開 API だけの契約の試験で確かめる（反映するプロパティは属性との往復と既定値・不正な値。HTML §2.6.1 の反映の規則）。WPT は `html/dom/elements/global-attributes`・`html/editing/the-hidden-attribute`・`css/cssom` の静的な reftest の合格を一覧に足し、後退 0。JS の固定例（[3C](#m6f-3c)）に反映と動的な `<style>` の 1 本ずつを足して合格。`web-idl-mapping.txt` の行を足す。

**完了（2026-12-20）**
- **反映するプロパティ**　`web.HTMLElement` に表の全プロパティと `click()`・`togglePopover(force)` を置いた。属性の読み書きは `core.dom.node.ReflectedAttributes`（`HTMLElement` を継ぐ既定のメソッドの部品）と `GlobalAttributes`（HTML §2.6.1 の既知の値に限る列挙・整数の解析・継承する `translate`/`spellcheck`・フォームの持ち主へ戻る `autocapitalize`/`autocorrect`・`tabIndex` の既定）。内部の不活性の判定は `isInertState()` に改名し、`isInert()` は属性を映す。`click()` は信頼されない `click` を送り（無効なフォームの部品と再入はしない）、`innerText`/`outerText` は描いた文字の集め方（HTML §3.2.7.1。`display`・`visibility`・`white-space`・`text-transform`・`<br>`・段落・表のセル）で読み、`<br>` で書く。空要素の直列化を `<br>` にした（HTML §13.3。前は `<br />`）。
- **動作**　`dir=auto` と `dir` の無い `bdi` は最初の強い文字（入力欄は値）で決め、UA の CSS を `:dir()` で書いた（`core.css.Directionality`。中身の変化は `NonLocalReach` が `dir=auto` の根を再スタイルする）。`accesskey` は Alt＋キーで探し、押せる要素はホストの押下と同じ経路で押し、ほかはフォーカスする（`AccessKeys`・`InputRouter`）。読み込みの最初のフレームの後に最初の使える `autofocus` へフォーカスする。`title` は `common.Tooltips` がポインターの下の最も近い `title`（空はそこで止める）を 500 ms（ビューのタイマー＝注入した時計）で出し、押す・キー・スクロール・窓の外で消し、重ね描きで描いて `ViewInput#tooltip`（`host.Tooltip`）へ公開する。IME への助言は `FocusInfo#hints`（`host.TextInputHints`）。`hidden=until-found` は断片へのスクロール（`:target` を変えたとき・ホストのリンク）で根に近い順に `beforematch` を送って外す。
- **シート**　文書が持ち主のシートの源 `core.dom.node.DocumentSheets` を持つ（採用したシートもここへ移した）。`<style>`・`<link>` の挿入・削除・中身と属性の変化で集めた CSS を捨て、ビューは次の問いかフレームで集め直した値（`==` で比べる不変の文字列）を作者のシートの末尾に替える。読み込みも同じ集め方（`DocumentSheets.collect`。`media` を `@media` に包む・`<link disabled>` と `rel` に `stylesheet` の字句の無いもの・`alternate` を除く）。解析器が後から足す `<style>` の別の口は消した。`document.styleSheets` は文書ごとに 1 つの生きた `StyleSheetList`、`HTMLStyleElement#sheet`・`HTMLLinkElement#sheet` は同じ中身の間は同じシートで、CSSOM で変えた規則が当たる。`<dialog>` に `HTMLDialogElement` を置いた。
- **試験**　`GlobalAttributesContractTest`（12）・`GlobalAttributeBehaviorTest`（9）を公開の契約の試験に加えた。JS の固定例に `css/cssom/StyleSheetList.html`（解析の後の `<style>` と `item()`・同じシート）を足して 6 / 6。反映の原文（`html/dom/reflection-*`）は WPT の手元の木に `html/` が無いので 3E と一緒に足す。対応表は 730 行、台帳は 182 行。WPT 段 1 は 12,162 → 12,168（`text-align` の `dir=auto` 6）・後退 0。`<script>` の印の合格が 1 本外れた（`css-cascade/layer-media-toggle.html`。`media=print` を JS で `all` にする例で、前は `media` を見ずに合っていた）。回帰カタログに 5 行。

<a id="m6f-3h"></a>

### M6f-3H　要素の言語を書体と字形へ渡す

3D から分けた段。`lang`（と `xml:lang`。無ければ文書の既定＝ホストの地域設定）は `:lang()` と `HTMLElement#getLang()` にしか効かず、総称ファミリの候補（日本語・中国語・韓国語で違う書体）と代替の順、OpenType の言語の系（`locl`）は文書全体で 1 つの地域設定から決まる。

- **範囲**　要素の言語を算出スタイルの内部の値（CSS のプロパティにしない。決定 CH）として継承し、書体の解決の鍵（ファミリと言語）にする。採寸（`LayoutSession`）・描画（`TextRunPainter`）・ラスタ（`TextRaster`）・テキスト欄の重ね描きが同じ鍵で同じ書体を引く。字形は言語から OpenType の言語の系を選ぶ。
- **入れないもの**　辞書によるハイフネーション（`hyphens: auto` は今どおり `&shy;` だけ）。言語ごとの行分割の厳しさ（`line-break` は今どおり）。

**完了条件**　`lang=ja` と `lang=zh-Hans` の同じ漢字が別の書体（または `locl` で別の字形）で描かれる画素のゴールデン。`lang` の変更で再スタイルと再採寸が走り、変更の無い文書のフレームの費用が増えない（`ab-inc-vs-full`）。WPT 段 1 の後退 0。

**実装・自動試験（2026-12-21）**
- **算出スタイルの内部言語**　`ElementLanguage`（38 行。`own(HtmlNode)` / `of(HtmlNode)` で `lang` → `xml:lang`・空白のみは `""`・未指定は `null`）を新設し、`SelectorMatcher#languageOf` を委譲した。`StyleGroupGen` で `InheritedStyle` に内部の欄 `language`（`PropertySpecs`・`cssText`・`diff`・`StyleProperties` には出さない。決定 CH）を追加し、`StyleReader.Source#language()`・`Style`（`fromSource`・`reinherit`）・`InheritanceRecipe#source`・`ComputedStyle`（`ofOwned`・`source`）・`DerivedStyles`（`::marker`・`::first-line`・`withSizingOverrides`）・`StyleFinalizer#finish`・`StyleResolver#finalizeComputedStyleOwned`・`ValueComputer.Context`・`GlyphUnits`・`StyleSource`（`SharedStyleKey` を含む）を通して継承と `ch` 単位の解決へつないだ。`InvalidationSets` で `:lang()` を含む規則の無効化属性に `lang` に加えて `xml:lang` を登録し、`xml:lang` の変更が子孫の `:lang()` と再採寸へ届く不具合を直した（`regression-catalog.txt` 1 行）。
- **書体解決・OpenType `locl`・描画経路の統一**　`FontResolver` は既存の `resolve(String)` を残したまま `default FontFace resolve(String fontFamily, String language)` を追加した。`FontLocales`（166 行。不変の表のみ）を新設し、`ja`・`zh-Hans`・`zh-Hant`・`ko` の総称ファミリ候補と代替書体の順、および `resolveScriptLang(String, ScriptLang)`（非 CJK や `""`・`null` は Chrome の `Zyyy` と同じくホスト既定の書字圏を保ち、明示された CJK のみ切り替える）を持たせた。`FontFeatures#languageTagOf(Locale)` は `zh` の `Hans` / `Hant` / `TW` / `HK` / `MO` の優先順位を直し、`languageTagOf(String)` を追加した。`SystemFonts`（474 行）は `cache` を増やさず既定と一致するときは `fam` のまま引き、異なるときのみ `(fam, sl, ot)` で別の `OutlineFontFace`（532 行。4 引数コンストラクタで `otLanguage` を保持し、`shape` で使用）を返す。採寸（`LayoutSession` の 2 段表 `langFaces`）・描画（`TextProps` の `language` 欄、`PaintSupport`・`TextRunPainter`・`ControlPainter`）・ラスタ（`TextRaster#faceFor`）・重ね描き（`OverlayOps` 11 引数 `text`・`TextFieldOverlay`）が同じ `(family, language)` 鍵を使う。
- **試験と変異**　自作 Apache-2.0 試験書体 `lang-locl-test.ttf`（1,284 B。`dflt`/`JAN `/`ZHS `/`ZHT `/`KOR ` で「漢」の輪郭と送り幅 600/700/900/800/500 を変更）を `core/src/test/resources/fonts/shaping/` に置き、`ElementLanguageFontTest`（680 行・6 件。`lang-locl-pixels.txt` の 5 言語画素ゴールデン・総称/代替書体の言語切替と `Zyyy` 既定・`lang`/`xml:lang`/空/空白/`:lang()`/`getLang()`/疑似要素継承/`font-language-override` 優先・採寸/描画/ラスタ/縦書き/`ch` 単位の鍵一致・兄弟誤共有なし・動的変更の増分＝新規構築一致）と `ElementLanguageOverlayTest`（104 行・1 件。`TextFieldOverlay` と `contenteditable` のキャレット位置一致）を追加した。変異 3 件（①`SystemFonts#resolve` で `language` 無視 → 5/6 失敗、②`TextRaster#faceFor` で `lang = null` → 3/6 失敗、③`StyleGroupGen` で親の `language` 継承削除 → 1/6 失敗）を確認し復元済み。
- **検証**　`:core:test`（793 スイート・4,963 件・0 失敗・6 スキップ。`WptSmokeTest 833/833`、`RealDocumentFramesTest`・`ArchitectureHealthTest`・`CrossFrameStateRatchetTest`・`ProcessMemoryRatchetTest`・`ProductionReachRatchetTest`・`ReinheritOracleTest` 緑）・`:core:timingTest`（4 スイート・6 件・0 失敗）・`:core:costGate`（62 シナリオ OK、156s）・`:core:memoryAndLatencyGate`（OK。`ab-inc-vs-full` は `showcase:hover 0.167x`・`showcase:text 0.126x`・`large-list-2000:child 0.274x`・`varied-list-2000:hover 0.014x`・`page-list-8000:scroll 0.041x`）・`:core:wptJsSmoke`（7 / 7）・`:mod:compileJava`（成功、`mod/` 無変更）。
- **統合時の検証**　日本語 Windows で `lang="en"` と言語未指定の文書を比べた 39 本は、`WptTierRun` の文書の既定を英語に統一して解消した。通常のビューでは引き続きホストの地域設定を使う。合格一覧の入れ替わりは [本編 §4.3](ENGINE_REARCHITECTURE_PLAN.md#wpt-gates) と [記録 12](archive/12_plan_implementation_notes.md#m6f-3h) を参照。Linux でも同じ条件で新規合格と脱落を別々に照合する。

<a id="m6f-3e"></a>

### M6f-3E　contenteditable

`contenteditable` は `:read-write` の判定とカーソルの形しか無く、編集できない。入力欄の編集（`TextEditController`。値の文字列の上の編集）を、DOM の木の上の編集へ広げる。

- **範囲**　`true`（`""`）・`plaintext-only`・`false` と継承（編集の根 editing host）、`contentEditable`・`isContentEditable`、編集の根のフォーカスと Tab。
- **キャレットと選択**　文書の `Selection`・`Range` を正とし、点から DOM の位置への当たり、キャレットの描画と点滅（注入した時計）、十字キー・Home/End・単語の移動と Shift の伸長、押下・ダブル/トリプルクリック・ドラッグの選択、複数のノードにまたがる選択。
- **編集**　文字の挿入・後方/前方の削除・単語の削除、Enter は段落の分割（Chrome と同じく既定は `div`）、Shift+Enter は `<br>`。`plaintext-only` は書式の要素を作らない。IME の変換を文字の節の中で行い、`EditState` に編集の根の中の位置と前後の文字を出す。
- **イベントと履歴**　`beforeinput`（取り消せる・`inputType`・`getTargetRanges()`）→ DOM の変更 → `input`。編集の根ごとの取り消し・やり直し（Ctrl+Z/Y・`historyUndo`/`historyRedo`）。切り取り・コピー・貼り付けは平文（貼り付けた HTML は取り込まない）。
- **書式**　`execCommand` は置かない（廃止予定）。太字などは利用者が Java から `Selection`・`Range` と DOM の操作で行う。

**完了条件**　操作ごとの期待する DOM・選択・イベントの列を Chrome で取って人が確かめた表と照合する（文字の入力・削除・段落の分割・改行・IME・取り消し・またがる選択の削除・貼り付け、`true` と `plaintext-only`）。キャレットの位置と描画は画素のゴールデン。`beforeinput` の取り消しで DOM が変わらない。入力欄の既存の試験は後退 0。

**完了（2026-12-20）**
- **公開 API と編集の根**　`web.AbstractRange`・`web.StaticRange`（`Range extends AbstractRange`）・`InputEvent#getTargetRanges()`・`HTMLElement#getContentEditable()` / `setContentEditable(String)`（不正値は `SyntaxError`）/ `isContentEditable()` を置いた。判定の唯一の元を `core.dom.node.EditableDom` に集約し、`GlobalAttributes`・`SelectorMatcher`（`:read-write`）・`UiFocus`（Tab 順は編集の根だけ、`false` の島を除く）・`Cursors` と `ViewFrameSnapshot`（箱の写し `DomValues` だけから `EDIT` / `TEXT`）を同じ規則へ揃えた。`host.EditState` に `textBefore` / `textAfter`（上限 256 単位）を足した。
- **編集の共有部品**　既存の `TextEditController` を広げ、入力欄（`TextEditing`）と `contenteditable`（`DomSelectionNav`・`DomCaretGeometry`・`DomMutations`・`DomDelete`）で点滅（`CaretBlink`。注入した時計の 530 ms タイマー）・履歴（`EditHistory`。100 件上限）・多重クリック／ドラッグ選択・クリップボード・IME の窓口・`EditState` を共有した。`beforeinput`（`plaintext-only` 以外は不変の `StaticRange` を添え、変換中以外は取り消せる）→ 履歴 → DOM と `HtmlSelection` の更新 → `input` の順で進める。
- **検証**　実機の Chrome/159.0.8154.112 で取った参照表（`core/src/test/resources/contenteditable/chrome-reference.txt`。27 場面 × `true`/`plaintext-only` の 54 行）と `ContentEditableChromeParityTest` が DOM（`innerHTML`）・選択・イベント列まで全行一致。`ContentEditableContractTest`（8）・`ContentEditableCaretGoldenTest`（空の点滅 ON/OFF・途中・Enter 後・IME 未確定・複数ノード選択。`golden/contenteditable-caret*.txt`）。対応表 736 行、台帳 220 行。`ArchitectureHealthTest`・`CrossFrameStateRatchetTest`（`unguarded=0`）および既存の入力欄の試験が緑。

<a id="m6f-3f"></a>

### M6f-3F　ドラッグ＆ドロップ（ビューの中）

今は押したまま動かすと `dragstart` をマウスのイベントとして送るだけで、`DragEvent`・`DataTransfer`・`drop` が無い。HTML §6.11 のドラッグ＆ドロップの処理モデルを実装する。

- **始まり**　`draggable`（既定で `img` と `href` のある `a` と選択した文字が真）、閾値を超えた押下の移動で `dragstart`（取り消せる）。始まった後はマウスのイベントを送らず `pointercancel`。
- **イベントの列**　`drag`（移動ごと・止まっていても 350ms ごと。注入した時計）・`dragenter`/`dragover`（取り消すと受ける）・`dragleave`・`drop`・`dragend`。ドロップの効果 `dropEffect`/`effectAllowed` の決め方とカーソルの形。
- **DataTransfer**　`setData`/`getData`/`clearData`・`types`・`items`（`DataTransferItemList`・`DataTransferItem`）・`files`（`FileList`・`File`・`Blob`）・`setDragImage`。データの保管の読み書き・読み取り専用・保護の段階を仕様どおりに切り替える。
- **ドラッグの像**　既定はドラッグした要素（選択した文字）の描画を半透明でポインターに付ける。`setDragImage` の要素と位置。描くフレームの費用は見えている像に比例させる。
- **編集との連携**　入力欄と [3E](#m6f-3e) の編集の根の間で文字を動かす（`insertFromDrop`・`deleteByDrag`）。
- **ホストの口**　`view.input()` にドラッグの状態（運んでいるデータの種類・効果）を公開する。

**完了条件**　公開 API の契約の試験でイベントの列・データの保管の段階・効果とカーソル・取り消し・`dragend` の効果を確かめる。並べ替えのリストとファイルの置き場の見本を `core/demo` に置き、操作の台本（`InputScript`）で画素のゴールデンと DOM を確かめる。WPT `html/editing/dnd` のうち手動でないもの（JS の固定例に 1 本）。

**完了（2026-12-20）**
- **公開 API**　`web` に 11 型（`Blob`・`BlobPropertyBag`・`File`・`FilePropertyBag`・`FileList`・`FunctionStringCallback`・`DataTransferItem`・`DataTransferItemList`・`DataTransfer`・`DragEvent`・`DragEventInit`）、`HTMLElement#isDraggable()` / `setDraggable(boolean)`（ASCII 大小のみ無視、`img` と `href` 付き `a` は既定で真）、`Window` の生成口（`newDataTransfer`・`newDragEvent`・`newBlob`・`newFile`）を足した。`host` に `DragState`（元のハンドル・形式・効果・許可効果・カーソル）と `ViewInput#drag()` を足した。
- **処理の部品**　`DragDataStore`（`READ_WRITE` / `READ_ONLY` / `PROTECTED` / `DISABLED` の段階と `dropEffect`/`effectAllowed` の表）・`CoreDataTransfer`（`DataTransfer` 単位で `ItemView` を持ち、配送後の切断で後続イベントを壊さない）・`CoreDragEvent`・`CoreBlob` を `core.dom.node` に、`DragController`（4 px 閾値・`dragstart` 後の `pointercancel` とマウス/クリック抑止・350 ms 周期の注入時計タイマー・`Escape` 中止・Blink/Chrome と同じく `dragenter` 未取消でも直下要素を `currentTarget` に保つ）・`DragImageRenderer`（開始時に 1 回だけ透明背景の `SoftwareRenderBackend` へ描いて `OverlayOps#raster` の 1 項目で追従）・`DragTextEdit`（入力欄と `contenteditable` の間の `insertFromDrop` / `deleteByDrag`、`beforeinput`→履歴→更新→`input`）を `common` に分けた（全て 600 行以下）。`UiInput` の古い擬似マウス `dragstart`/`drag`/`dragend` 送信を外し、`range` とスクロールバーの押したままの移動は残した（MOD のためとして残した `setDraggingId`/`beginDrag` は、7C で MOD が `UiInput` を使わなくなり呼ぶ所が 0。下の「残り」②）。
- **主な判断**（経緯と Chrome の実測は [記録 12](archive/12_plan_implementation_notes.md#m6f-3f)）　①`draggable` の値は ASCII だけ大小を無視する（WPT の `fal\u017fe` は Java の `equalsIgnoreCase` だと `false` に当たってしまう）。②`dragenter` を取り消さなくても直下の要素を標的に保ち、`dragover` だけ取り消す所へも落とせる（Blink/Chrome と同じ）。③`DataTransferItem` の見え方は `DataTransfer` ごとに持つ（データの保管の項目に持たせていたとき、`dragover` の後の切断が `drop` の項目まで壊していた）。④修飾キーは物理キー（GLFW 340〜347）の押下と解放だけで追う（`Ctrl+A` の後に `ctrl` が残らない）。⑤`FilePropertyBag#getLastModified()` は対応表の `long long` の規約で `long`。⑥`new DataTransfer()` の `effectAllowed` は HTML §6.11.3 どおり代入できる（Chrome 159 は無視して `"none"`。照合の試験に差を書いた）。
- **検証**　`DragAndDropContractTest`（11。イベント列・3 段階・効果とカーソル・取消・`dragend`・`Blob`/`File`/合成 `DragEvent`・編集連携・ドラッグ像・200 項目文書の静止復帰）・`DragAndDropChromeParityTest`（Chrome/159.0.8154.112 実測表 `core/src/test/resources/dnd/chrome-reference.txt` 26 行と照合。`new DataTransfer()` の `effectAllowed` 代入のみ仕様との差を明記）・`DragDropDemoGoldenTest`（`core/demo/java/io/github/bulixengine/demo/dnd/DragDropApp.java` と `dnd.html` を `InputScript` で操作し、5 枚の PNG を目視確認してゴールデン固定）。WPT JS の固定例に `html/editing/dnd/the-draggable-attribute/draggable-enumerated-ascii-case-insensitive.html` を足し `:core:wptJsSmoke` 7 / 7。対応表 831 行（期待値 740 行照合）・台帳 233 行（`M6f-3F` 12 行）・`api-signatures.txt`（3,382 行）・`CrossFrameStateRatchetTest`（`unguarded=0`）・`ArchitectureHealthTest`・`ProductionReachRatchetTest`・`:core:test`（4,965 件、0 失敗、6 スキップ。`WptSmokeTest` 833/833）・`:core:timingTest`（6/6）・`:core:costGate`（62 シナリオ OK）・`:core:memoryAndLatencyGate`（OK）。ここまでの数は Antigravity の枝の上のもの。
- **実施の形と統合**　この段は 7C と並行して、Antigravity（モデル Orchestrator Neon〈`gemini-pro-orchestrator-neon`〉・`--mode auto`）が別の作業木（枝 `m6f-3f`。`dev` の `6d991588` から）で、実装・試験・この節と記録 12 の追記まで行った（`6a67d5c7` 実装〈35 ファイル +2,304 / −41〉・`54bc6563` 試験と見本〈18 ファイル +1,685 / −11〉・`3a634c88` 文書）。依頼の範囲は core だけで、MOD・`ENGINE_REARCHITECTURE_PLAN.md`・push・`ci-linux.ps1` は外した。統合の側で報告と差分を読み、7C の後の `dev` へ衝突なしで合わせ（`7cb1e014`。`StandaloneHost`・`UiInput`・本書・記録 12 は自動で合わさった）、計画書の §0・§3・§4 を書いた（`619ea39d`）。統合後に回し直した結果: Windows で `:core:test` 4,967 件（0 失敗・6 スキップ）・`:mod:test` 427 件・`:mod:runGameTestServer` 5/5・`:core:wptJsSmoke` 7/7・`:core:costGate`（62）・`:core:memoryAndLatencyGate` OK、WSL の `ci-linux.ps1 -Full` 5,503 件 0 失敗（GameTest 5/5・2 つのゲート OK）。
- **残り**　①見本のゴールデンの画素は Windows のもの（`golden/dnd-demo-pixels-windows.txt`）だけで、Linux・macOS では DOM の結果（並べ替えの順と置いたファイル）だけを照らす（3E のキャレットのゴールデンと同じ）。②`UiInput#setDraggingId`・`beginDrag` は呼ぶ所が 0（`InputSessionState#draggingId` は範囲の入力とスクロールバーが使う）。③MOD 独自のドラッグ（`WebDragDropController`）がエンジンのドラッグと重なる（7D。[7C の穴⑤](#m6f-7c)）。④ゲームの中・実の窓（GLFW・Win32・Wayland）では動かしていない（頭の無い試験と見本の台本だけ）。

<a id="m6f-3g"></a>

### M6f-3G　ドラッグ＆ドロップ（OS との間）

[3F](#m6f-3f) の列を窓の外とつなぐ。窓の契約は [M6f-7](#m6f-7) の `platform` へ移した後に足す（M6f-7A の後）。

- **OS からビューへ**　ファイル・文字・URI のドロップを、窓の外から入った `dragenter`/`dragover`/`dragleave`/`drop` にする（`DataTransfer#files` は保護の段階では名前と種類だけ、`drop` で中身）。OS へ受けるか・効果を返す。Win32 は OLE の `IDropTarget`（FFM）、Wayland は `wl_data_device`、GLFW はドロップの知らせだけなので `drop` の時に列を合成する（制限として記す）。
- **ビューから OS へ**　`DataTransfer` の文字・URI・ファイルを OS のドラッグにする（Win32 は `DoDragDrop` と `IDataObject`・`IDropSource`、Wayland は `wl_data_source`）。窓の外での結果を `dragend` の `dropEffect` に返す。GLFW は持たない（制限として記す）。
- **埋め込むホスト**　`HostInput` にドラッグの入出力を足し、MOD など窓を持たないホストも同じ列を渡せる。

**完了条件**　窓の契約の偽物（`FakeWindowSystem`）で両方向の列を試験し、Win32 と Wayland は実機で確かめて実行環境と結果を別記する（未実行を合格に数えない）。

**完了（2026-12-21）**
- **公開 API**　`platform.window` に 3 型（`DropEffect`・`DragFile`・`DragData`。全て `@ApiStatus.AvailableSince("2.0")`）、`WindowEvents` に 4 つの既定メソッド（`dragEnter`・`dragOver`・`dragLeave`・`dragDrop`）、`PlatformWindow#startDrag(DragData, Consumer<DropEffect>)` を足した。`host` に `HostInput` の 5 つの入れ子 record（`DragEnter`・`DragOver`・`DragLeave`・`DragDrop`・`DragComplete` と同名の静的ファクトリ）と `ViewInput#setExternalDragHandler(Predicate<DragData>)`・`dropOutcome()` を足した。内部の型は運ばない。
- **処理の部品**　`DragDataStore` に保護段階用のプレースホルダ登録（`addPlaceholderString`・`addPlaceholderFile`）・`clearAllEntries`・`Entry` の読み口を足し、`common` に `ExternalDragBridge`（290 行。外部ドラッグの状態と `DragData`↔`DragDataStore` 変換を内部ドラッグから分離）を切り出した。`DragController`（580 行）・`InputRouter`（666 行）・`InputFacts`・`ViewInputPort`・`StandaloneHost`・`WindowedView` をつないだ。`core-desktop` に Win32 の `Win32Ole`（419 行）・`Win32DropTarget`（187 行）・`Win32DragSource`（307 行）と Wayland の `WaylandDataDevice`（531 行。`Wire` 抽象で偽の接続と実接続を共有）を追加し、`Win32Window`（578 行）・`Win32WindowSystem`（175 行）・`WaylandWindow`（596 行）・`WaylandWindowSystem`（197 行）・`WaylandSeat`・`Wl` を最小限で更新した（`WlProtocol` は既存の v3 定義のまま無変更）。
- **主な判断**（経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-3g)）　①HTML §6.11.3 と既存 `DragAndDropContractTest` に従い、保護段階（`dragenter`/`dragover`）では `DataTransfer#files` は長さ 0 のまま、`types` に `"Files"`、`items` に `kind="file"` と MIME 型（`getAsFile() == null`）だけを公開し、OS/プラットフォーム層（`DragFile#readBytes()`・`DragData#readString()`・`Win32Ole`・`WaylandDataDevice`）でも `drop` の直前まで中身・文字列実体・`receive` を一切読まない。②内部ドラッグと外部ドラッグの状態を分離し、ビューから OS へ出たドラッグが自窓へ戻る自己ドロップでも `sourceNode` を保ち `dragend` の `dropEffect` を正しく返す。③Win32 の `OleInitialize` / `OleUninitialize` はスレッドに付く OS の STA 状態なので、`static` に置かず `Win32WindowSystem` の窓スレッド専有の欄で開閉する。④`Win32DropTarget`・`Win32DragSource` の COM upcall は文字列リフレクションを使わず型付きの関数型インターフェースで結び、`ProductionReachRatchetTest` の誤検知と死蔵コードを避けた。⑤`DragFile` の更新時刻は `modifiedMillis`、ドロップ結果は `dropOutcome` と名付け、`CrossFrameStateRatchetTest` の持ち越し誤判定を避けた。
- **制限（GLFW）**　`GlfwWindow`（`core-lwjgl`）は GLFW が `glfwSetDropCallback`（ドロップ時のファイルパス通知）だけを提供するため、`drop` 時に `dragenter → dragover → drop`（拒否時は `dragleave`）を合成する。ビューから OS へのドラッグ開始は持たない（`PlatformWindow#startDrag` は既定の `false` を返し、ビュー内ドラッグに留まる）。
- **検証**　`WindowDragAndDropTest`（5。`FakeWindowSystem` で外部ファイル・文字・URI の enter→over→leave / drop・保護段階未読・編集欄ドロップ・窓外ドラッグと `dragend` 返答・非対応窓の保持・自己ドロップ）・`HostDragAndDropTest`（2。窓の無い `View` の `HostInput`/`ViewInput` のみ）・`Win32DragAndDropTest`（2。`Win32DropTarget` の COM vtable 直接呼び出し・`CF_HDROP`/`CF_UNICODETEXT`/`UniformResourceLocatorW`・効果マスク・実機 `ole32!DoDragDrop` 呼び出し）・`WaylandDataDeviceTest`（2。偽の `Wire` で `data_offer`〜`accept`/`set_actions`/`receive`/`finish`/`destroy` と `start_drag`/`send`/`dnd_finished`/`cancelled`）・`GlfwDropTest`（2。受入・拒否時の合成列）。台帳 `public-api-migration.txt`（236 行、`M6f-3G` 3 行）・`WebIdlMappingTest`（831 行・期待値 740 行）・`api-signatures.txt`（3,471 行。純追加）・`ArchitectureHealthTest`（`volatileFields=14, threadLocals=2, atomics=3, epochs=0`）・`CrossFrameStateRatchetTest`（`carry=30 resource=18 unguarded=0`）・`OfficialModulesUsePublicFacesTest`・`ProductionReachRatchetTest`（全緑）。変異 2 件（保護段階で `READ_ONLY`＋`readBytes()` 先読み → 3 テスト失敗、受入効果応答を `"none"` 固定 → 4 テスト失敗）を検証して復元。`:core:test`（4,974 件・792 スイート・0 失敗・6 スキップ）・`:core-desktop:test`（86 件・19 スイート・0 失敗・19 スキップ）・`:core-lwjgl:test`（2 件・1 スイート・0 失敗）・`:core:costGate`（62 シナリオ OK）・`:core:memoryAndLatencyGate`（OK）・`:core:wptJsSmoke`（7 / 7）。
- **実機の確認**　Windows 11 x64（JDK 25）で `Win32Window` の `RegisterDragDrop` 成功、FFM からの `IDropTarget` vtable 直接呼び出し、実機の `ole32!DoDragDrop`（`WM_KEYDOWN(VK_ESCAPE)`・`WM_LBUTTONUP` を積んだ上で `IDropSource` が `DRAGDROP_S_CANCEL` を返す往復）を確認した。**未実行**: 別プロセスからの `SendInput` によるマウスドラッグ実操作での OS→窓ドロップ、および WSLg 上の Wayland コンポジタでの実機ドラッグ＆ドロップ（`WaylandDataDeviceTest` は偽の `Wire` 上の検証のみ）。
- **残り**　①WSLg / 実 Linux Wayland コンポジタでの実機確認。②別プロセスからの `SendInput` 実操作による Win32 OLE ドロップ確認。（Linux CI は統合の側で回し、5,499 件 0 失敗。頭の無い Weston の上で `wl_data_device` を結ぶ経路と Wayland の窓の試験 28 件が緑。ドラッグの操作そのものは①に残る。）（MOD の独自ドラッグとの統合と `UiInput#setDraggingId`・`beginDrag` の削除は [7D](#m6f-7d) で済ませた。）
- **実施の形と統合**　この段は 7D と並行して、Antigravity（モデル Orchestrator Neon〈`gemini-pro-orchestrator-neon`〉・`--mode auto`）が別の作業木（枝 `m6f-3g`。`dev` の `e2e9a649` から）で、実装・試験・この節と記録 12 の追記まで行った（`609a28a2` 実装〈27 ファイル +2,583 / −45〉・`d1b7fdf4` 試験と台帳〈9 ファイル +1,053 / −2〉・`cdce914b` 文書）。依頼の範囲は core と公式のモジュールだけで、MOD・`ENGINE_REARCHITECTURE_PLAN.md`・push・`ci-linux.ps1` は外した。統合の側で報告と差分を読み、7D の後の `dev` へ合わせた（`b12c7761`。衝突は段の一覧 `PublicFaces` だけ）。行数は統合の側で数え直した（報告の行数は最後の手直しの前のもので、上の数は数え直した全行数）。統合後の結果は [記録 12](archive/12_plan_implementation_notes.md#m6f-3g)。

<a id="m6f-4"></a>

## M6f-4　描画・入力・診断の時点を決める

`EngineView.committedFrame/drawnFrame/noteDrawn` と `RenderFrame.at` を包む。簡易な `view.frame(nowMs, force)` と分離駆動で論理更新・描画の経路を共有する。分離時は論理側の `stepLogic(nowMs)` が不変の入力を公開し、描画側は最新の確定分を取得して `render(frame, drawTimeMs)` で描く。新しい確定を待たず、補間は描画時刻で評価する。

| 利用者の問い | 入口 | 保証する状態 |
| --- | --- | --- |
| 今変更した DOM の位置 | `element.getBoundingClientRect()` | 論理側の現在値（DP） |
| 最後に確定した配置 | `view.frames().committed()` | 確定時の `FrameSnapshot`。未確定なら空 |
| 実際に描いた位置・ヒット先 | `view.frames().drawn()` | 描画成功時に公開した `FrameSnapshot`。初回描画前は空。失敗・省略時に進めない |

- `FrameSnapshot` はフレーム番号・文書世代・評価時刻・損傷範囲と `bounds(handle)`、`hitTest(x,y)`、`localCoords`、`scrollContainersAt` を提供する。同じシーンと変換・クリップ・描画順で答える。ビュー内の座標は左上原点の CSS px。装置画素への変換は出力境界で 1 回だけ行う。
- `view.elements().handle(element)` はビュー、文書世代、節の識別子を含む不透明な値。作者の `id` は鍵にしない。論理側の `resolve(handle)` は他面・旧世代・切断済みなら空。スナップショットは DOM への参照を持たず、描画用資源は使用完了まで別に保持する（DN・DI）。毎フレームの全節コピーや全件索引は作らない。
- `view.input()` はキーの `key/code`、修飾、ポインター、ホイール、文字、IME の開始・更新・確定を受ける。GLFW の数値変換はアダプターへ移す。ゲームへの即時の振り分けには描画済みの `HitResult`（ハンドル、局所座標、対話種別）と押下の捕捉状態を使う。イベントの処理結果は `dispatch(input)` が返す `CompletionStage<InputResult>` で受け、既定動作の取消とホストへの消費通知を分ける。論理側の応答を描画側で待たない。
- `FocusInfo` と `EditState` でフォーカス先、選択範囲、変換中の範囲、キャレット矩形を返す。IME の候補窓には描画済みの座標を使う。ホストの再描画要求は `requestFrame()`、外部入力の変更は `invalidate().paint(handle)`／`layout(handle)` から既存の `ChangeLedger` に合流させる。
- `Inspector.of(view)` は一致した規則と勝った宣言、包含ブロック・断片、層・変換・クリップ、段別時間、再計算範囲、保持の拒否理由、資源使用量を必要時に読み出す。診断を無効にした状態で全件走査や起床を増やさない。

**完了条件**　移動中のボタンで確定時と描画時の位置を意図的にずらし、画素・ヒット・局所座標の一致を確認する。未描画、フレーム破棄、同じ ID の再読込、DPR 変更、IME、押下中の切断、ワーカー停止中の即時判定を試す。`IdleWakeTest` と `FrameOracle` を維持する。

**分け方（2026-12-20）**　次の 3 段を [4A](#m6f-4a) → [4B](#m6f-4b) → [4C](#m6f-4c) の順に行う。完了条件のうち、入力の行（IME・押下中の切断）は 4B、それ以外は 4A で確かめる。

| 段 | 範囲 |
| --- | --- |
| [4A](#m6f-4a) | フレームの写し（`FrameSnapshot`・`view.frames()`）・要素のハンドル（`view.elements()`）・分離した駆動（`stepLogic`・`render`）。画素とテクスチャの出力の型を `host` へ |
| [4B](#m6f-4b) | `view.input()` と `dispatch` の `InputResult`・`HitResult` の対話の種別・押下の捕捉・`FocusInfo`・`EditState`・`requestFrame()` と `invalidate().paint/layout(handle)`。入力の型（`KeyMods`・`MouseButton`・`SurfaceClipboard`）を `host` へ、GLFW の数値の変換をアダプターへ。`api.testing` を `view.input()` と `FrameSnapshot` の上に組み直して `testing` へ |
| [4C](#m6f-4c) | `Inspector.of(view)`（`inspect`）と、ビューの間で GPU の装置を分け合うこと（M6f-2 から） |

<a id="m6f-4a"></a>

### M6f-4A　フレームの写しと分離した駆動

**完了（2026-12-20）**
- **型**　`host` に `FrameSnapshot`（番号・文書の世代・時刻・描き直した範囲 `damage` と `bounds(handle)`・`hitTest(x,y)`・`localCoords(handle,x,y)`・`scrollContainersAt(x,y)`）・`ViewFrames`（`committed()`・`drawn()`）・`ElementHandle`・`ViewElements`（`handle`・`resolve`）・`HitResult`（ハンドルと局所の座標）を置き、`View` に `frames()`・`elements()`・`stepLogic(nowMs)`・`render(frame, drawTimeMs)` を足した。`View#isPointerOverUi` は消した（`frames().drawn()` の `hitTest`）。`api` の `PixelSink`・`TextureHandle`・`TextureKind` を `host` へ移した。
- **番号と世代**　`RenderFrame` が確定の順の番号と文書の世代を持つ（`EngineView#commitFrame` が数え、文書を入れるたびに世代を進める）。確定していないフレーム（試験・ベンチが組むだけのもの・地の色だけのもの）は 0 で、地の色だけを描いても `drawn()` は空のまま。
- **駆動**　`frame(nowMs, force)` は `stepLogic` と `render` と同じ 1 つの経路（`EngineSurface#step`・`present`、`StandaloneHost#drawFrame`）。`render` は描き終えた準備から描いたフレームの写しを作り、描き直した範囲をその場で写す（描画器の範囲は次の準備で書き換わる使い回しの値）。描かなかった・失敗したフレームでは `drawn()` を進めない。他のビューの写しは `IllegalArgumentException`。取れた画像の知らせは描画の側（`render` の前）。
- **照会**　シーンと変形の木だけを読み、どのスレッドからでも答える。`SceneQuery#pathTo` は番号の範囲で部分木を絞って根からの道を返し（層の節をハンドルの節と `==` で照らし、再利用した番号と取り違えない）、`SceneQuery#bounds` は道の上の層の今の姿勢で前向きに写す（当たり判定が点を戻すのと同じ層・同じ姿勢。外接の計算 `TransformTree#hull` は `getBoundingClientRect` と共有）。`localCoords` も番号の範囲で絞る。文字の当たりは道を遡った最も近い要素、疑似要素は箱が写した持ち主の要素（DOM の事象の対象と同じ）。スクロールの的の最後は文書の根の要素（`scrollingElement`）。費用は問いごとに道の深さ × 道の上のチャンクの数で、フレームごとの全節の写し・索引は作らない。`inert` と画像の透明な所は論理の側の入力だけが見る。
- **ハンドル**　ビューの印・文書の世代・節の番号・節への弱い参照（`common.NodeHandle`）。等しさは番号と節の実体で決め、作者の `id` は鍵にしない。`handle` は論理の側で今の文書に繋がった要素だけ（他のビュー・前の文書・作っただけ・外した要素は `IllegalArgumentException`）、`resolve` は他のビュー・前の世代・外した要素・番号の変わった要素で空。
- **試験**　`FrameSnapshotTest`（11）: 最初の描画の前は空・移動中のボタンで確定と描画の時刻をずらした位置・画素・当たり・局所の座標・確定して描かなかったフレームを飛ばす・描き直した範囲・同じ id の再読込（世代が進み前のハンドルは空）・ハンドルの条件・文字と疑似要素の持ち主とスクロールの的・DPR 1 と 2 で同じ CSS px・ワーカーが止まっている間の即時の答え・簡易の `frame` と分離した駆動の一致・閉じたビュー。変異: 描く時刻の値を確定した時刻のままにすると移動中のボタンが、文字の層を要素とみなすと持ち主の当たりが落ちる。`IdleWakeTest`・`FrameOracle` は全件で維持。
- **残り**　入力の完了条件（IME・押下中の切断）と `HitResult` の対話の種別は [4B](#m6f-4b)。MOD の台帳の M6f-4 の 30 行のうち、フレームの写し・当たりの 14 行は公開の口を用意し、MOD の画面が描くセッション（`EngineView`）を View へ移す [M6f-7](#m6f-7) へ、入力の 12 行は 4B、診断の 4 行は 4C へ移した。

<a id="m6f-4b"></a>

### M6f-4B　入力と編集の状態

上の表と箇条の入力・編集・フレームの要求の部分。完了条件の入力の行（IME・押下中の切断）をここで確かめる。

**完了（2026-12-20）**
- **入力**　`View` の入力の 13 の口（`keyDown`・`keyUp`・`charTyped`・`mouseMove`・`mouseButton` 2 つ・`mouseLeave`・`scroll`・`composition*`・`imeCursorRect`・`focusedId`・`setClipboard`）を `view.input()`（`host.ViewInput`）にまとめた。`dispatch(HostInput)`（DOM の `web.InputEvent` と名前がぶつからないよう `HostInput`）は `CompletionStage<InputResult>` を返す（呼び手方式で論理の側が空いていれば戻る前に完了、ワーカー方式は後で。閉じたビューは `IGNORED`）。`InputResult` は文書のリスナーの取り消し `defaultPrevented` と、ビューが使った `consumed`（取り消し・既定動作・描いた所の上のポインター・UI で押した押下の続き・テキスト欄の文字と IME）を分ける。使った押下の対の解放も使ったことにする。
- **キー**　`HostInput.Key` は DOM の `key`・`code`・修飾・繰り返しをそのまま `KeyboardEvent` へ渡す。既定動作（Tab・Enter・十字キー・Ctrl+C ほか）の判定に使うキーコードは `Keys#fromDom` が、英字は配列の文字 `key`（AZERTY の Ctrl+A も全選択）、名前のあるキーは `key`、ほかは `code` から引く。窓の API の番号から名前への変換はアダプター（窓の `WindowedView` と窓の `keyNames`）に残した。`MouseButton` は DOM の `button` の順にし、`glfwButton`・`fromGlfw` を消した。`KeyMods.SUPER` は `META`。
- **状態**　`ViewInput#focus`（`FocusInfo`: ハンドル・`:focus-visible`・テキスト欄か）・`edit`（`EditState`: UTF-16 の選択の範囲と向き・変換中の文字列とカーソル・キャレットの矩形）・`pointerCapture`（押下を握る要素。押せる祖先があればその要素）は、論理の側が入力を片付けるたびに公開する `common.InputFacts` から、どのスレッドからでも答える（呼び手方式で論理の側が空いていればその場の値）。押している間に押した要素を外すと握りは外れ、解放は外した要素へ `click` を送らない。
- **当たりの種別**　`HitResult` に `interaction`（`ACTIVATE`・`EDIT`・`SCROLLBAR`・`NONE`）を足した。描いたフレームのシーンだけで、当たった層とシーンの道の祖先のうち最も近い押せる・編集できる要素の種類から決める（`disabled`・`inert`・リスナーは論理の側の `InputResult` で分かる）。
- **フレームの要求**　引数の無い `invalidate()` を `requestFrame()` に、`needsFrame()` を `untilNextFrameMs()`（0 は今・タイマーの期限・`Long.MAX_VALUE` は眠ってよい）にした。`invalidate()` は `Invalidation` を返し、`layout(handle)` は変更台帳の `REPLACED`（箱を作り直して固有の大きさを引き直す）、`paint(handle)` は確定し直さずに描画の側で描き直す。前の世代・外した要素のハンドルは何もせず、他のビューのハンドルは `IllegalArgumentException`。
- **testing**　`api.testing` を `testing` へ移し、`InputScript` を `view.input()` の上に組み直した（`key(atMs, key, code, modifiers)`。監視モードの台本の `key` も名前で書く）。
- **試験**　`ViewInputTest`（10）: キーの名前と取り消し・消費・配列の文字の近道・繰り返し、UTF-16 の位置とサロゲートの組・選択の向き、フォーカスのハンドルと `:focus-visible`、押下の握りとドラッグ・何も描かない所の押下、押している間に押した要素を外す、ホイールの取り消しとスクロール、当たりの種別、`invalidate` の台帳と描き直し・古いハンドル・他のビュー、タイマーの期限、ワーカー方式の非同期の完了と閉じたビュー。`ImeCompositionTest` は `EditState` で変換中の文字列とキャレットを見る。既存の入力の試験は試験の補助 `Inputs` で新しい口へ移した。
- **残り**　MOD の台帳の 4B の 12 行（画面の入力・編集の状態）は公開の口を用意し、MOD の画面が入力を渡すセッションを View へ移す [M6f-7](#m6f-7) へ移した。

<a id="m6f-4c"></a>

### M6f-4C　診断と GPU の装置の共有

上の箇条の `Inspector.of(view)` と、M6f-2 から回したビューの間の GPU の装置の共有（今は各ビューの描画器が自分の装置を持ち、閉じるときに解放する）。

**完了（2026-12-20）**
- **診断の口**　`inspect.Inspector.of(view)`（試験中）。`element(handle)`（論理の側）は `ElementReport`: 選択子・border box・margin/border/padding の `BoxEdges`・包含ブロックを作る要素（CSS 2 §10.1 を算出スタイルで辿る）・断片（段組の列ごとの箱。1 つなら `getClientRects`）・掛かった組 `MatchedRule`（UA・ユーザー・作者のオリジン、`@layer`、`!important`、style 属性と表現の属性をカスケードが重ねる順）・宣言の名前ごとに勝った `Declaration`（書いた値と組の添字。後から重ねたショートハンドが消したロングハンドは入らない）・`LayerReport`（描く順の種類・`z-index`・変形・変形後の外接矩形〈`FrameSnapshot#bounds` と同じ〉・切り抜き・`clip-path`）。前の世代・外した要素・箱の無い要素は空、他のビューのハンドルは `IllegalArgumentException`。`profile`・`stages`・`resetStages`（段の時間）、`work`（確定したフレームの数・解き直した節・置き直した箱の合計）、`resources`。
- **求めたときだけ**　規則は `core.css.CascadeTrace` が照合の結果をカスケードの順に開く（呼んだときだけ。組み立ては読まない）。段の計測器 `StageProfiler` をプロセスに 1 つの static（4 欄）からビューごとの実体にした（既定は無効。標本の輪は最初に記録したときに作る。描画の段はビューが `StandaloneHost#drawFrame` で、GPU の段は描画器へ渡した計測器で測る）。前は 2 つのビューを並べると段の時間が混ざった。MOD は全ての面で 1 つの計測器を分け合う（`InGameProfiler.PROFILER`）。
- **GPU の装置**　GPU のビューは、エンジンが API ごとに 1 つ開く装置（`GpuBackendProvider#openDevice`。`common.EngineDevices`）の上に描画器を作り、描画器は装置を壊さない。エンジンは子のビューを閉じた後に装置を壊す。GL は見せない 1×1 の根のコンテキストで、ビューはこれと物を共有するコンテキストで描く。Vulkan は `VkContext` がそのまま装置で、キューへの送出・提示・`vkDeviceWaitIdle` を装置の鍵で直列にする（別々のスレッドの 2 つのビューが同じキューを使う）。ホストが渡した装置はこれまでどおりホストのもの。AUTO の後退（GL が開けなければ Vulkan）は装置を開くときに決める。
- **試験**　`InspectorTest`（7）: カスケードの順と勝った宣言・ショートハンド・層・style 属性・`!important`、包含ブロックと列の断片、層と変形と切り抜き、ビューごとの段の時間と止めた後、組み直した量と資源、空・古い・他のビュー・Bulix の外のビュー、ワーカー方式の論理の側。`PipelineProfilingTest` にビューごとの計測器と包みの計測器。`EngineDevicesTest`（GL 3）: 2 つのビューで装置 1 つ・閉じても残る・エンジンを閉じると壊す・ソフトウェアは開かない。`VkSharedDeviceTest`（2）: 2 つのスレッドから同時に描く・描画器は装置を壊さない。
- **残り**　行に分かれたインラインの箱の断片は今は外接矩形 1 つ（`getClientRects` と同じ）。保持を断った理由（`RetainRefusal`）はソフトウェアの描画器の内部で、口を出していない。MOD の台帳の 4C の 4 行（F12 の検査の重ね描き・段の時間・DPR）は、MOD のセッションが View になる [M6f-7](#m6f-7) へ移した。

<a id="m6f-5"></a>

## M6f-5　標準 HTML/CSS の外側に拡張を置く

### 登録と寿命

拡張の実装例（コンストラクターと依存するフィールドは省略）。本紙のゲーム用の例は MOD 側で試す。core の試験では同じ契約を使った架空の部品と資源に置き換える。

```java
public final class MinecraftExtension implements Extension {
    @Override public void install(ExtensionContext ctx) {
        ctx.resources().register("item", itemResolver);
        ctx.styles().addUserSheet(minecraftCss);
        ctx.behaviors().register("data-mc-tooltip", Tooltip::new);
        ctx.elements().define("mc-entity")
            .behavior(EntityBehavior::new)
            .intrinsicSize(EntitySize::measure)
            .renderer(EntityRenderer::new)
            .register();
        ctx.services().provide(Minecraft.class, minecraft);
    }
}
```

1. エンジンが保持する既定の拡張はファクトリとして登録し、ビュー側で無効化・追加できる。既定は空。ビルド時に既定→ビュー指定の順で 1 面につき 1 回だけ `install` し、初回解析前に登録を確定する。タグ・属性・スキーム・サービス型の重複や標準名の上書きは提供元を示して失敗させ、半端な登録を残さない。
2. `ElementProvider → ApiSpiBridge → HostElementProvider` の自動登録を、明示登録した宣言から内部の `ElementDefinition` への変換に置き換える。標準の不変表とビューの定義を同じ経路で引く（DM）。ページ拡張は JAR の存在だけで有効にしない。装置等の実装候補の発見には `ServiceLoader` を使える。
3. サービスは `view.extensions().require(Minecraft.class)` から取得する。要素の可変状態は論理側の要素単位に置き、接続、監視属性の変更、切断、再接続を通知する。切断で購読を外し、文書終了で参照を解放する。標準の Custom Elements 全体や Shadow DOM への対応をこの Java 用契約に含めない。

### 独自機能をどこで実装するか

| 要求 | 実装先と約束 |
| --- | --- |
| 属性・イベント・見た目 | `data-*`、`CustomEvent`、標準 CSS と `--mc-rotation` 等のカスタムプロパティ。型変換・不正値の既定値は拡張に置く。既定 CSS は user origin、通常の作者規則と `!important` の優先順はカスケードに従う |
| Markdown、`{{…}}`、`mc-if`、短縮タグ | 明示した `view.load(source, transform)` だけが解析前に標準 HTML へ変換する。変換失敗時は現文書を維持する。動的な `data-if`・繰り返し・翻訳は文書接続後に拡張が DOM を更新する。通常の `load`・`innerHTML`・断片解析に独自の空要素や構文を持ち込まない |
| `mc-slot`・`mc-bar` | 標準要素の組み合わせへ展開。値を文字列へ埋める場合は文脈に合わせてエスケープする。参照や状態を保持する部品は要素を残し、behavior で管理する |
| `mc-item`・`mc-fluid` | 画像の参照先を返す。Markdown 内の `item:` も同じホストの解決口へ通す。未登録スキームで外部アクセスを許さない |
| `mc-entity`・`mc-scene`・`scene-3d` | 固有寸法と描画内容を提供する。`StandardElements` の 3D 固有登録と Surface の `scene3d()` は公式 3D 拡張へ移す |

### 採寸と描画

- 置換要素の `measure` は不変の属性、必要なスタイル値、利用可能な寸法（未確定を区別）から固有幅・高さ・比率・任意のベースラインを返す。最終寸法、flex/grid への参加、折り返しはエンジンが決める。採寸中の DOM 書き換え・再レイアウトは禁止する。
- 画像参照、2D の描画命令、外部テクスチャのいずれかを供給する。論理側が値を確定し、描画側へ渡す `HostDrawSlot` はハンドル・内容領域・要求画素寸法・内容の版・不変の描画データを持つ。DOM、ゲームの可変オブジェクト、内部の `PaintItem` は渡さない。
- ホストは `MinecraftHostTextures.prepare` と同様に要素の中身を用意する。クリップ・角丸・変換・不透明度・フィルター・重なり順の合成はエンジンが 1 回だけ行う。資源の貸出は描画完了まで。再利用中の上書きと解放を防ぐ。外部入力の変更が固有寸法に及ぶ場合だけ配置からやり直す。

**完了条件**　同じクラスパスで拡張なしの WPT、拡張ありの 2 面を同時に動かす。独自タグの終了規則、未登録の属性、CSS の未知の宣言が標準の挙動を保ち、他面のサービス・スタイルが見えない。競合時の失敗、属性変更、再接続、外部画像更新、角丸＋半透明＋変形下の描画とヒット、閉鎖時の GPU 資源回収を検証する。

**分け方（2026-12-20）**　次の 3 段を [5A](#m6f-5a) → [5B](#m6f-5b) → [5C](#m6f-5c) の順に行う。完了条件のうち、外部画像更新と角丸＋半透明＋変形下の描画とヒット・GPU 資源の回収は 5C、それ以外は 5A で確かめる。

| 段 | 範囲 |
| --- | --- |
| [5A](#m6f-5a) | `Extension`・`ExtensionContext` の登録の口（`elements`・`behaviors`・`styles`・`services`）、エンジンの既定とビューの明示の登録、`view.extensions()`、要素の振る舞いの寿命。`api.spi` の自動の登録（`ElementProvider → ApiSpiBridge → HostElementProvider`）と、プロセスに 1 つの SPI の表を消す |
| [5B](#m6f-5b) | `view.load(source, transform)`（解析前の標準 HTML への変換。Markdown・`{{…}}`・`mc-if`）と `ctx.resources().register(scheme, …)`。`api.ImageSource`・`api.SurfaceImage` を `extension` へ。通常の解析から独自の空要素・属性の別名・Markdown のタグを外す |
| [5C](#m6f-5c) | 置換要素の `intrinsicSize` と `renderer`（`HostDrawSlot`）、公式の 3D 拡張（`scene-3d`・`View#scene3d`・`api.scene3d.*` を移す）、外部画像の更新、角丸＋半透明＋変形の下の描画と当たり、閉じたときの GPU 資源の回収 |

<a id="m6f-5a"></a>

### M6f-5A　登録と寿命

**完了（2026-12-20）**
- **型**　`extension` に `Extension`（`install(ExtensionContext)`）・`ExtensionContext`（`elements()`・`behaviors()`・`styles()`・`services()`）・`ElementDefinitions`（`define(tag)`）・`ElementSpec`（`expand`・`image`・`behavior(factory, observedAttributes...)`・`register()`）・`ElementTemplate`（旧 `api.spi.TagTemplate`。`escape`）・`ImageReference`（参照先を返す。旧 `ElementPainter#resolveSrc`）・`ElementBehavior`（`connected`・`attributeChanged`・`disconnected`）・`BehaviorFactory`・`AttributeBehaviors`（`data-*` だけ）・`ExtensionStyles`（`addUserSheet`）・`ExtensionServices`（`provide(type, value)`）を置いた。`host` に `ViewExtensions`（`find`・`require`・`installed`）と `View#extensions()`、`View.Builder#extension`・`withoutDefaultExtension(type)`・`withoutDefaultExtensions()`、`BulixEngine.Builder#extension(Supplier)` を足した。`api.spi` の `ElementProvider`・`ElementPainter`・`ReplacedKind`・`TagTemplate` と `ApiSpiBridge`・`HostElementProvider` を消した（`api.spi` に残るのは装置の候補の `VideoDecoder`・`VideoStream`）。
- **登録**　エンジンの既定はファクトリで持ち（既定は空）、ビューを組むたびに既定 → ビューの順で 1 回ずつ `install` する（`common.ExtensionInstaller`）。登録は下書きに溜め、全ての拡張が済んでから 1 つの `HostVocabulary`（要素・展開・空要素・利用者の層の CSS・振る舞いの表）として確定し、ビューの文脈に入れる。タグ・属性・サービスの型の重なりは両方の提供元のクラス名を示す `IllegalStateException`、名前の誤り（HTML の valid custom element name でない・予約名・エンジンの標準の要素）・`data-` でない属性・型に合わない値は `IllegalArgumentException`、`expand` と `image`／`behavior` の併用・`register` し忘れ・確定した後の変更・`install` の後の登録の口は `IllegalStateException`。拡張が投げたら、ビューも登録も作らずにそのまま投げる。ビューの語彙は空から始め、global の文脈の語彙を受け継がない。
- **プロセスの表を消した**　`ElementRegistry`・`HostSyntax`・`CustomTagExpander` の `ServiceLoader` の表、`VoidElements` の `static volatile` の集合、`DocumentLoader` の SPI の CSS を消し、全て文脈の `HostServices#vocabulary()` から引く。空要素は解析の側だけが文脈の集合を見て、直列化（`outerHTML`）は標準の空要素だけを空にする（独自の要素は終了タグを書く）。属性の別名の重なりは `IllegalArgumentException`。
- **振る舞い**　`core.dom.node.ElementReactions` が文書ごとに、接続・見張る属性の変更・切断を起きた順に溜め、論理の側の文書のマイクロタスクの checkpoint（`view.post` の仕事の終わり・フレームの初め）で届ける。振る舞いは要素の `NodeRare` に置き、要素ごとに最初の接続で 1 回作る（付け直しても同じもの）。つながっていない間の属性の変更は知らせない。文書の終わり（読み込み直し・ビューを閉じる）で、つながっている振る舞いへ切断を知らせて参照を放す。振る舞いの例外は報告して次の知らせへ進む。表が空なら文書に何も結ばない（費用は振る舞いを持つ要素の付け外しに比例）。
- **MOD**　`McHostElements` を公開の口の `Extension` で書き直した（`mc-fluid`・`mc-entity` は `image`、`mc-slot` ほかは `expand`、`minecraft.css` は利用者の層）。MOD の画面はまだ global の文脈で描くので、MOD の起動（`EnderFrameLib` のコンストラクター）が `McHostElements.installGlobal()` で global の文脈へ明示して入れる。`mc-scene`・属性の別名 `mc-if`/`mc-for`・Markdown のタグ・独自の空要素は 5A の口に無いので、同じ所で内部の口から置く（5B・5C で拡張の口へ移す）。
- **試験**　`ExtensionRegistrationTest`（8）: 拡張なしで独自タグ・未登録の属性・未知の宣言・自己終了の印が標準のまま、登録しても終了の規則は同じ、同じエンジンの 2 つのビューと拡張なしのビューを交互に描いて要素・利用者の層の CSS・サービスが混ざらない、既定のファクトリとビューでの無効化・順、重なり（タグ・属性・サービス）が両方を示して失敗しビューを残さない、名前と組み合わせの条件、画像の参照先がビューの画像の解決へ届く、展開の値の escape。`ElementBehaviorLifecycleTest`（7）: 接続と見張る属性だけの知らせ、同じ仕事の中の付け外しと付け直し・同じ振る舞い、属性の振る舞いの付け外し、`innerHTML`、読み込み直しと閉じたときの切断、例外の隔離、ワーカー方式で論理の側のスレッド。`ApiSampleTest` の見本は `SampleExtension`（クラスパスにあるだけでは効かない）。MOD は `McHostElementsTest`（明示の登録・2 度目は何もしない・同じ拡張を公開のビューへ入れる）。
- **残り**　`view.load(source, transform)`・資源の解決口・独自の空要素と構文を通常の解析から外すことは [5B](#m6f-5b)。採寸と描画・公式の 3D 拡張・外部画像の更新・GPU 資源の回収は [5C](#m6f-5c)。MOD の台帳の M6f-5 の行のうち、ホストの値・利用者の層の CSS・振る舞いの 5 行は公開の口を用意し、MOD の画面が View になる [M6f-7](#m6f-7) へ移した。

<a id="m6f-5b"></a>

### M6f-5B　独自構文と資源の解決

上の表の「Markdown、`{{…}}`、`mc-if`、短縮タグ」と「`mc-item`・`mc-fluid`」の行。

**完了（2026-12-20）**
- **型**　`host` に `DocumentTransform`（`toHtml(source)`・`andThen(next)`・公式の `markdown()`）と `View#load(source, transform)`、`ViewLifecycleListener#onLoadFailed(error)` を足した。`extension` に `ExtensionResources`（`register(scheme, ImageSource)`）と `ExtensionContext#resources()` を足し、`api.ImageSource`・`api.SurfaceImage` を `extension` へ移した（`View.Builder#images` も同じ型を受ける）。`markdown()` は実装を `host.EnginePlatform#markdownToHtml` の橋で引く（公開の型は内部を参照しない）。
- **変換**　`view.load(source, transform)` だけが解析の前に変換を掛ける。変換は論理の側で 1 回だけ走り、例外を投げるか null を返したら `onLoadFailed` へ知らせて今の文書を保つ。通常の `load`・最初の文書・`innerHTML`・断片の解析は標準の HTML だけを読み、`<include>` の取り込み・`data-markdown`・`<script type="text/markdown">`・Markdown の要素の下ごしらえ・独自の空要素（`<x/>` は開始タグ）・属性の別名（`mc-if`→`data-if`）を解かない。動的な `data-if`・`data-for`・`{{…}}`・翻訳は今までどおり文書に接続した後の束縛が DOM を更新する（構文の解析ではない）。
- **資源**　拡張が登録したスキームは、`<img>`・CSS の `url()`・画像の独自要素（`ElementSpec#image`）・Markdown の画像のどれから来てもその解決口だけが答え、ビューの画像の差し込み（`View.Builder#images`）や手元のファイルへ回さない。登録の無いスキームは 2 文字以上なら手元のファイルを読まない（以前は POSIX で `foo:bar.png` が画像の根の下の同名のファイルを読めた。回帰の一覧に 1 行）。標準のスキーム（`http`・`data`・`file` ほか）は登録できず、名前の誤りは `IllegalArgumentException`、重なりは両方の提供元を示す `IllegalStateException`。
- **消した**　`HostSyntax`（属性の別名・Markdown のタグ）、`HostVocabulary` の `syntax`・`voidElements`、`HostServices#withAttributeAlias`・`withMarkdownTag`・`withVoidElement`、`MarkdownParser#processDocumentOrBlocks` とブロックの機構、`DocumentLoader` の `<include>` の展開と Markdown の下ごしらえ。MOD の `McHostElements` は別名・Markdown のタグ・空要素を置かない（MOD の文書は終了タグを書く。`hud_test` の `<mc-bar/>` と `item_block_test` の `mc-scene` の空白を直した）。MOD の `.md` のページは `DocumentTransform.markdown()` で HTML にする。
- **費用**　全ての文書の読み込みで走っていた `<include>` と Markdown の正規表現の下ごしらえが無くなり、costGate の `open` の確保が EA を切った A/B で 1.3〜11.5% 減った（`surface_test` −376 KB・`voidwave` −352 KB・`item_block_test` −305 KB）。基準値をその分下げた。
- **試験**　`DocumentTransformTest`（5）: 通常の読み込みは標準の HTML だけ・公式の Markdown が標準の要素を作り画像がスキームの解決口を通る・変換の連鎖と論理の側で 1 回・失敗で今の文書を保つ・エンジンの源に独自の構文の名前が無い。`ExtensionResourcesTest`（4）: `<img>`・背景・画像の独自要素がビューのスキームを使い他のビューへ漏れない、登録したスキームは他へ回さない、登録の無いスキームが手元のファイルに届かない（POSIX で再現）、名前と重なりの条件。`ApiSampleTest` の見本は `avatar:` のスキームを登録する。
- **残り**　MOD の `item:` などの資源の解決・書体・画面の変換の台帳の行は公開の口を用意し、MOD の画面が View になる [M6f-7](#m6f-7) へ移した。採寸と描画は [5C](#m6f-5c)。

<a id="m6f-5c"></a>

### M6f-5C　採寸と描画

上の「採寸と描画」の箇条と、表の「`mc-entity`・`mc-scene`・`scene-3d`」の行。

**完了（2026-12-20）**
- **型**　`extension` に `IntrinsicSize`（幅・高さ・比・包含ブロックの幅いっぱいか。`of`・`fillingWidth`）・`IntrinsicSizer`・`ElementRenderer`・`HostDrawSlot`（内容の箱の CSS px・求める画素・版・属性の写し）・`HostDrawing`（`pixels(SurfaceImage)`・`texture(handle, w, h)`）を足し、`ElementSpec` に `intrinsicSize`・`renderer` を足した（`expand`・`image` とは組み合わせない）。公式の 3D 拡張は `host.OfficialExtensions.scene3d()` で、`extension.scene3d` に `Scene3D`（`controller(id)`）を置き、`api.scene3d` の 2 型をそこへ移した。`View#scene3d` は消した（`view.extensions().require(Scene3D.class).controller(id)`）。
- **採寸**　固有の大きさは箱を作るときに属性から 1 度だけ求め、属性が変わるか `view.invalidate().layout(handle)` で求め直す（配置の途中では呼ばない: 配置のメモ化の鍵〈計画書 §2.3〉を増やさない。包含ブロックの幅に合わせるときは `fillingWidth`）。採寸の無い描き手の要素は `<canvas>` と同じ 300 x 150。
- **描画**　描き手は描画の側で描くたびに呼ばれ（論理のスレッドではない）、求める画素は内容の箱 × DPR × 変形の倍率。画素は画像と同じ経路で内容の箱へ貼り、角の丸み・変形・不透明度・切り抜きはエンジンが 1 回で合わせ、当たりも同じ形で決まる。版は属性の写しが変わるか `view.invalidate().paint(handle)` で進む。同じ大きさの新しい画像は要素ごとの画素の器へ書き直し、GPU は同じテクスチャへ上げ直す（更新ごとにテクスチャを作らない）。描き手の例外は最初の 1 度を知らせ、その要素は CSS の箱だけを描く。
- **内部**　要素の定義は描き手の目印（`core.dom.element.HostDrawer`）だけを持ち、描く口（`core.paint.model.SceneDrawer`）は描画の層が持つ（DOM はラスタを、描画器は要素の定義を読まない）。`scene-3d` は標準の要素の表から外して `Scene3DElement` にし、公開のビューは公式の拡張で入れる。内部の文脈（MOD・内部の試験）は M6f-7 まで既定の語彙として持つ。
- **直した**　場面の置換要素（`scene-3d`・ホストの場面）が中身と背景を padding の上まで広げていた（画像は内容の箱）。箱の背景・枠は既定の箱と同じ形で描き、中身は内容の箱に置く（回帰の一覧に 1 行）。
- **MOD**　`mc-scene` は公開の `intrinsicSize(attributes -> IntrinsicSize.fillingWidth(64, 120))` で定義し、`CustomElementPainter`・`ReplacedKind`・`Scene3DTags` の参照を消した。描画内容の提供・動画の 16 行は公開の口を用意し、MOD の画面が View になる [M6f-7](#m6f-7) へ移した。
- **試験**　`ElementRendererTest`（6）: 属性からの採寸と属性の変化だけでの採寸し直し・`fillingWidth`・描画の側で DPR の画素を内容の箱へ・`invalidate().paint` で版が進み `layout` で採寸し直す・回転と角丸＋半透明の下の描画と当たり・描き手の失敗と null・組み合わせの条件。`ExtensionRenderersGpuTest`: 毎回新しい画像を返す描き手でも 20 回の更新でテクスチャ 0 枚作成・大きさが変わり続けても表の上限まで・閉じれば 0 枚。`Scene3DControllerTest#withoutTheOfficialExtensionSceneThreeDIsAnUnknownElement`。

<a id="m6f-6"></a>

## M6f-6　Java UI と型付き CSS を整理する

```java
var count = signal(0);
var doubled = computed(count, n -> n * 2);
var mount = render(
    div(style(display(FLEX), gap(px(8))),
        button(onClick(e -> count.update(n -> n + 1)), "加算"),
        span(text(doubled, Object::toString))),
    window.getDocument().getBody());
```

- `UI.java` の別名と過剰なオーバーロードを整理する。`div`、`className`、`htmlFor`、`onClick`、`key`、`ref`、`Fragment`、`render(vnode, container)` に統一し、イベントは DOM の Event を渡す。検索は DOM に任せる。条件・反復は値から子を作る関数と安定した key で表す。
- `State` と `watch/each/derive` 等を `signal/computed/effect/batch` と `get/set/update` へ移す。初版は依存を引数で渡す。モデル単体で評価でき、暗黙の可変 static や `ThreadLocal` を増やさない。batch の最外周で変更をまとめ、同じ effect を 1 回だけ実行する。
- `render` は `AutoCloseable` の Mount を返す。購読はマウント単位で所有し、同じ親への再描画、部分木の削除、文書終了、明示 close で解除する。UI が管理する更新はその場で解除し、外部からの削除は MutationObserver で再接続を判定する。ホストは文書終了時に旧 Window へ `pagehide` を通知し、UI はそこで Mount を閉じる。UI から host への参照は不要。
- 型付き CSS の 6 段の継承を解消し、`PropertySpec` からプロパティごとの型と許容値を生成する。`Token/Theme/Modifier/StyleClass` はカスタムプロパティ、クラス、複合セレクタ、`cssClass` に移す。文字列でも同じ CSS パーサーを通す。開発時に同名異定義、同詳細度の競合、未定義・未使用、`!important`、生の値を診断する。作者 CSS の有効な宣言は診断だけで棄却しない。

**完了条件**　UI を `web` だけに依存するサンプルで検査する。`SubscriptionLifetimeTest` を拡張し、タブ切替 100 回、同じ親への再描画、削除・再挿入、文書交換で通知の重複 0、購読数と保持ヒープが初回の定常範囲に戻ることを確認する。型付き・文字列・外部シートで同じ算出値を得る。

**分け方（2026-12-20）**　次の 2 段を [6A](#m6f-6a) → [6B](#m6f-6b) の順に行う。完了条件のうち、`web` だけに依存するサンプルと切替・再描画・削除と再挿入・文書交換の寿命は 6A、型付き・文字列・外部シートの算出値の一致は 6B で確かめる。

| 段 | 内容 |
|---|---|
| [6A](#m6f-6a) | 上の 1〜3 項目。`signal`・`computed`・`effect`・`batch`、`ui` の要素の関数と `render`・`Mount`、別名と旧 `api.ui` の 10 型の削除 |
| [6B](#m6f-6b) | 上の 4 項目目。プロパティごとの型の生成、`Token`・`Theme`・`Modifier`・`Variant`・`StyleClass` と 6 段の継承の削除、診断。`api.ui.style` を `ui` の下へ移す |

<a id="m6f-6a"></a>

### M6f-6A　Signals・Java UI・Mount の寿命

**完了（2026-12-20）**
- **型**　新しい面のパッケージ `io.github.bulixengine.ui`（`web` だけに依存）に 10 型: `Signal`（sealed。書ける値と導いた値の 2 種類）・`WritableSignal`（`get`・`set`・`update`。同じ値では知らせない）・`Signals`（`signal`・`computed`〈元 1・2 つは関数、それ以上は `Supplier` と元の列〉・`effect`・`batch`）・`Effect`・`Batch`・`UI`・`VNode`（sealed で公開のメンバー無し）・`Prop`・`Ref`・`Mount`。旧 `api.ui` の 10 型（`State`・`RecordState`・`UI`・`Mounts`・`Prop`・`Ref`・`VNode`・`VElement`・`VFragment`・`VText`）と別名（`h`・`cls`・`cx`・`sx`・`mainTag`・`when`・`show`・`watch`・`each`・`map`・`mount`・`$`・`$$`・`byId`・`bindText`・`bindValue`・`lens` ほか）を消した。
- **値の伝わり方**　変更は印を付けて回り（導いた値は古いと覚えるだけ）、読むときに版を比べて計算し直す。導いた値は購読者がいる間だけ元を購読し、購読者の無い値は読むたびに元の版を見る。菱形の依存でも効果は 1 回の変化（1 つの `batch`）で 1 回だけ動き、値が変わらない導出の先の効果は動かない。`batch` は明示の取引の物（`Batch`）で、プロセスに 1 つの状態を持たない（入れ子は同じ `Batch` を渡す）。効果が自分の依存へ書いた分は続けて動かし、100 回を超えたら止めて例外にする。循環した導出は例外。1 つの効果の失敗は他の効果を止めない（最初の例外へ残りを抑止で付けて投げる）。
- **描画と寿命**　`render(vnode, container)` は入れ物の子を置き換えて `Mount`（`AutoCloseable`）を返し、そこで作った効果・子の範囲を全て持つ。`mount.render(vnode)` と `close()` はその場で前の部分木の購読を外す。外からの削除は入れ物の根の `MutationObserver` がマイクロタスクの checkpoint で判定し、同じタスクの中で付け直した部分木はそのまま生かす。文書の終わりはビューが前の Window へ知らせる `pagehide` で閉じる（UI は host を参照しない）。`dynamic(signal, fn)` は条件と繰り返しを包みの要素なしの目印のコメントの間に描き、同じ `key` の子は節と購読を使い回し、他は子の範囲ごと外す（重なる `key` は例外）。値に結ぶ指定（`className`・`attr`・`style` の `Signal` 版と `bind`）は `render` の中でだけ掛けられる。
- **利用者**　`api.ui.style` は `Signal` を受ける形に替え（`Css.inline`・`Declaration`・`StyleClass#is`・`Theme#select`・`Token#bind`。生成器 `TypedApiGen` も）、残りは 6B。デモ（`NoHtmlSiteApp`・`CatalogApp`・Showcase の 4 つ・`Scene3DApp`）を移し、DOM の検索はデモの補助 `Dom` と DOM の `querySelectorAll` にした。MOD の台帳の M6f-6 の 3 行（ホストのデータの配信・状態の店・テンプレートの依存）は公開の口を用意し、MOD の画面が View になる [M6f-7](#m6f-7) へ移した。
- **試験**　`SignalsTest`（10）: 購読の無い導出は購読を持たず新しい値を読む・購読中だけ追う・変わらない導出の先は動かない・菱形で 1 回・`batch` の最後に 1 回ずつ（外へ逃げた `Batch` は使えない・投げた `batch` でも効果は動く）・自分へ書く効果と無限の書き込み・失敗の分離・循環。`UiTest`（7）: 要素・指定・子の組み立て、`Signal` の文字は同じ `Text` を書き換える、結んだ指定（外から外したクラスがあっても付け替えが壊れない）、DOM の `Event`、`dynamic` の包み無しとその場の解放、`key` の使い回し・並べ替え・重なり、誤用。`SubscriptionLifetimeTest`（4）: `NoHtmlSiteApp` の形でタブ切替 100 回の後も購読数と Mount の持ち物が 1 回目と同じ・1 回の変更で計算し直しと書き込みが 1 回・最初のページが GC で回収される、同じ親への再描画 100 回、外からの削除と同じタスクでの付け直し・祖先の削除・直接の削除、別の文書の読み込み。`NoHtmlSiteTest`（2）: HTML なしのサイトをクリックと入力で動かす、ビューの時計のタイマーで値を進める。
- **残り**　型付き CSS の整理と `api.ui.style` の移動は [6B](#m6f-6b)。MOD の状態の店と配信を `ui` の `Signals` へ移すのは [M6f-7](#m6f-7)。

<a id="m6f-6b"></a>

### M6f-6B　型付き CSS

上の 4 項目目。

**完了（2026-12-20）**
- **型**　`api.ui.style` を `io.github.bulixengine.ui.css` へ移し、13 型にした: 値 `CssValue`（`css()` を公開の契約に）・`Value`・`Length`・`Color`・`Time`・`Raw`、宣言 `Declaration`、生成する `Keyword` と `Css`、`CustomProperty`（旧 `Token`）・`CssClass`（旧 `StyleClass`）・`NestedRule`（`Css.nested`）・診断 `CssCheck`。`Theme`・`Modifier`・`Variant`・`when`・`hover`・`pressed`・`focusVisible` と 6 段の継承（`BoxProperties` ほか 6 型）を消した。`ui.UI` に `toggleClass(token, signal)`（`classList.toggle`）を足した。
- **CSS の概念へ**　テーマはカスタムプロパティを宣言するクラス（`CssClass.of("theme-dark", SURFACE.is(...))`）、状態は普通のクラスと入れ子の複合セレクタ（`nested("&.active", ...)`・`nested("&:hover", ...)`。`&` はクラスのセレクタに展開し、構築したシートへ平らな規則で入れる）、値に結ぶカスタムプロパティはインライン（`inline(ACCENT.is(signal))`）。宣言は型付きでも文字列（`"gap: 8px; color: red"`）でも書け、どちらも `insertRule` で文書のシートと同じパーサーを通る。
- **生成**　`Css` は継承の無い 1 つの生成クラス（485 行。プロパティが 500 件でも生成物の上限 1,000 行に収まる）。共有するエンジンの列挙はプロパティの文法で絞った公開の列挙に分けた（`JustifyContent`・`AlignContent`・`JustifyItems`・`AlignItems`・`JustifySelf`・`AlignSelf`、`BorderStyle`〈`<line-style>`〉と `OutlineStyle`）。長さの関数は文法から割合と負を受けるかを決めて確かめる（`borderTopWidth(pct(10))`・`width(px(-5))` は例外。`var()` は確かめない）。
- **診断**　`CssCheck.run(document, classes...)` は呼んだときだけ調べ、一覧を返す（描くフレームの費用は増えない。作者の有効な宣言を棄却しない）: 同名の別定義（Java のクラスどうし・作者の `<style>` と）、同じ詳細度の 2 つのクラスが 1 つの要素で同じプロパティに違う値を宣言する所（土台と派生は除く）、代わりの値なしで読む未定義のカスタムプロパティと未使用のもの（作者の CSS・インライン・文書が採用したクラスから数える）、`!important`、生の値、パーサーが捨てた宣言。外部の `<link>` の中身は読まない。
- **直した**　border の辺の style に宣言の表の文法が無く、`border-top-style: auto` を受けていた（`<line-style>` は `auto` を受けない）。列挙をプロパティの文法で絞る試験が見つけ、`LineStyleGrammarTest` で再現して表に文法を足した（回帰の一覧に 1 行。WPT の解析の `border-block-style-invalid`・`border-inline-style-invalid` の 4 本が新しく通った）。
- **試験**　`TypedStyleTest`（6）: クラス・テーマ・カスタムプロパティ・状態のクラスが画素に届く、同名の別規則は例外、誤用、長さの許容値、構築したシート 1 枚、型付き・文字列・読み込んだ `<style>` の 3 通りで 14 のプロパティの算出値と高さが同じ。`CssCheckTest`（3）: 7 種類の知らせと作者の宣言を残すこと・整ったクラスの組は 0 件・詳細度。`TypedCssCoverageTest`: 公開の列挙はエンジンの列挙のうち文法が受ける値ちょうど・生成物は `Css` と `Keyword` だけで `Css` は何も継承しない。`NoHtmlSiteStylesTest`: デモの 55 のクラスとテーマを診断に掛けて 0 件。`CssSourceGenTest`: 文法から長さの確かめを生成する。
- **残り**　文書を読み込んだ後に DOM で足した `<style>` は作者のシートに入らない（読み込みのときに集める。`document.styleSheets` と合わせて Web の口を足すのは後の段）。

<a id="m6f-7"></a>

## M6f-7　公式の利用者を移し、初回配布を判定する

M6f-1 で割り当てた移行先を各段で実装し、この段で残りを閉じる。テスト時の便宜のために内部型をそのまま公開しない。

[7A](#m6f-7a) で公式モジュールを移し、[7B](#m6f-7b) で画面に必要な公開契約を固める。MOD は [7C](#m6f-7c) の画面、[7D](#m6f-7d) の束縛と操作、[7E](#m6f-7e) の文書、[7F](#m6f-7f) の書体と Minecraft 描画、[7G](#m6f-7g) の画像・動画などの順に移す。

7G と並行して [7T](#m6f-7t) で MOD のテストと開発環境を独立させ、[7L](#m6f-7l) で Bulix から fastutil を外し、[7W](#m6f-7w) で対話型アプリの起動を公開 API に移す。4 段を終えてから、[7H](#m6f-7h) で明示の JPMS と配布候補を検証する。実機確認は移行中から進め、候補での確認結果を [本編の進捗表](ENGINE_REARCHITECTURE_PLAN.md#mod-progress) に反映する。

| 利用者・現行の参照例 | 移行先と試験 |
| --- | --- |
| MOD の `HtmlNode`、`Bindings`、`DocumentLoader`、`MarkdownParser` | web、文書変換と振る舞い、資源解決。HTML・テンプレート・Markdown の同じ操作を再生 |
| `EngineView`、`LogicLoop`、入力・選択・フォーカス、`SceneHit` | host の View、入力結果、編集状態、フレーム照会。ドラッグ、ホイール、IME を確認 |
| `PreparedFrame`、`PaintItem`、`HostTextures`、`OverlayOps`、`ExcludedNodes` | 描画内容の提供と、フレーム単位の重ね描き・表示対象指定。ゴーストアイテム、空間 UI、3D を確認 |
| 書体、画像、動画、ネットワーク、時計、診断 | 公開の資源・予算・時計・計測 API、装置側の復号、MOD 固有の通信処理に分ける。キャンセルと解放まで確認 |
| GL・Vulkan・desktop・LWJGL | `platform` の装置・窓・転送契約を実装する。ホストが渡した装置を破棄しない。Java 21 と 25 の境界は本編 §2.4 に従う |

**分割の判定**　[7H の完了条件](#m6f-7h) を分割前に同じ配布候補で満たす。[M6a-5](ENGINE_REARCHITECTURE_PLAN.md#m6a-5) でリポジトリを分けて jarJar と独立 CI を確認した後、[本編 §3.6](ENGINE_REARCHITECTURE_PLAN.md#ga) に従って alpha を公開する。

<a id="m6f-7a"></a>

### M6f-7A　装置の契約 platform と公式のモジュール

上の表の最後の行。

**完了（2026-12-20）**
- **面**　`platform` に 41 型（`@ApiStatus.AvailableSince("2.0")`。何にも依存しない）: GPU の API とホストの装置 `GpuApi`・`HostGpu`（旧 `api`）、描画の命令の層 `platform.gpu`（旧 `core.kernel.gpu.rhi` の 19 型とシェーダの `ShaderProgram`・`RecordView`・`ViewFormat`・`Glsl`。SPIR-V は `ShaderProgram#spirv(stage)` が自分のパッケージの資源から読む）、装置の実装の口 `GpuBackendProvider`・文脈 `GpuContext`（旧 `core.paint.gpu.GpuDevice`）・面 `GpuSurface`（旧 `GpuSurfaceHost`）・包み `ForwardingGpuSurface`、動画 `platform.media`（`VideoDecoder`・`VideoStream`〈旧 `api.spi`〉・OS の関数の口 `NativeCall`）、窓 `platform.window`（`WindowSystem`・`PlatformWindow`・`WindowSpec`・`WindowEvents`・`WindowState`・`PresentTarget`・`CursorShape`〈旧 `common`〉、`Clipboard`〈旧 `host.SurfaceClipboard` と内部の `TextEditing.Clipboard` を 1 つにした〉、キーコードと修飾のビット `KeyCodes`〈旧 `common.Keys` の値。DOM の名前との対応は内部に残す〉）。
- **描画器はエンジンが作る**　装置の実装は文脈 `openContext()` と面 `openSurface(SurfaceRequest)`（装置の画素の寸法・ホストの装置・分け合う文脈）だけを作り、描画器 `GpuRenderBackend` はエンジンの `GpuBackends` が面の上に組む。窓の実装は描画器を持たず、描画先 `PresentTarget`（GPU の面か、CPU の画素を受ける `blit`）だけを返し、エンジンの `WindowRenderer` が描画器を作って寸法の変化・提示・後始末をする。GPU の時間は面が `onGpuTime` で渡し、エンジンの計測器を見ない。消した型: `GlRenderBackend`・`VkRenderBackend`（GL・Vulkan の描画器の包み）・`GpuApiKind`・`HostDevice`（内部の写し）・`SoftwarePresent`・`DesktopVideoDecoder`。
- **公式のモジュール**　パッケージを `io.github.bulixengine.gl`・`lwjgl`（旧 `core.paint.gl.lwjgl` と `common.glfw`）・`vulkan` にし、4 つのモジュールの本体からエンジンの内部（`core.*`・`common.*`）の参照を 0 にした（`OfficialModulesUsePublicFacesTest`。注釈と文字列を除き、import・完全修飾名・static import・パッケージ宣言を拾う）。Wayland の題の棒は公開の `View` で描き、OS の動画のデコーダはエンジンが `NativeCall` の上に組む（`core-desktop` は `NativeCall` を ServiceLoader で出すだけ）。Wayland の時刻は注入した `LongSupplier`。
- **公開の口**　`View#resize(width, height, devicePixelRatio)`・`FrameSnapshot#regionAt(x, y)`（窓の飾りの当たり〈題の棒・最小化・閉じる〉）。
- **試験**　`PlatformContractTest`: 包みが全ての口を写す・閉じる順を差し替えられる・CPU の描画先の `blit` と GPU の描画先が画素を受けない・キーコードと DOM の名前の対応・クリップボード・窓の求めが内部の型を運ばない・3D の頂点の並び。`GpuBackendsTest`: 面を装置の画素の寸法で求める（101×33 を倍率 1.5 で 152×50）・寸法の検査・描画器を作れないときに面を閉じる・実装が無い/使えないときの知らせ。`DesktopVideoPlaybackTest`: `core-desktop` の `NativeCall` が既定のデコーダになり二重に包まない。台帳の `platform` の 41 行は各型の利用例の試験を名指す。
- **残り**　MOD はまだ `core.paint.gpu.GpuBackends`・`GpuRenderBackend` で描画器を作る（ゲームの GL の文脈と共有する面は公開の `LwjglGl#sharedWith`）。MOD の画面が `View` になる 7C で `View.Builder#hostDevice` と出力のテクスチャへ移す（GPU の同期と別の DPR の出力は [7B](#m6f-7b) で足す）。GPU の自動の選択の失敗の戻り（CPU へ）は面を作るときまでで、面の上に描画器を作れないときは戻らない。

<a id="m6f-7b"></a>

### M6f-7B　MOD の画面のための公開の口

7A の後に MOD の画面のセッション（約 30 ファイル。MOD の台帳の約 40 行）を調べた（2026-12-20）。大半は 4A〜4C・5C の口（`stepLogic`・`render`・`input().dispatch`・`FrameSnapshot#hitTest`・`Inspector`・`ElementRenderer`）へそのまま移せる。公開の口の無い次の 9 つのうち 5 つの口をこの段で足し、4 つは今の口で足りると決めた（**済み 2026-12-20**。試験は `ViewRenderHiddenTest`・`ViewOutputTest`・`ExtensionRenderersGpuTest`・`SharedContextBackendTest`）。

| 足りないもの（MOD の今の使い方） | 決めた形 |
| --- | --- |
| フレームごとの除外（HUD の `data-mount-entity`。`ExcludedNodes`） | `View#render(frame, drawTimeMs, hidden)` の 3 つ目の引数に要素のハンドルの集まりを渡す。その要素が自分で塗るもの（背景・枠線・影・文字・置換要素の中身）を描かず、子・兄弟・レイアウト・当たりは変えない。同じ指定なら描き直さず、変われば全面。前の文書のハンドルは無視、他のビューのハンドルは例外。エンジンの内部の `ExcludedNodes` も属性の名前から節の番号の集まりにした（MOD の HUD はシーンが変わったときだけ印の要素を集める）。独自の CSS・属性は足さない（決定 CH） |
| フレームごとの重ね描き（ゴーストアイテム。`OverlayOps`） | エンジンの重ね描きをやめ、MOD が Minecraft の描画でテクスチャの上に描く（新しい口は足さない。7C で移す） |
| GPU の同期（ホストのフェンスを待つ・描き終わる前にテクスチャを読まない） | ①ホストの GL の文脈と共有するビューは「`render`・`frame` から戻ればホストの文脈で色のテクスチャを読める」（エンジンが GPU の側で待たせる。CPU は止めない。Vulkan は同じキューで順に読む）。②ホストが描いたテクスチャは `HostDrawing.texture(handle, w, h, fence)` で同期を添え、エンジンは貼る前に GPU の側で待つ（そのフレームだけ。ホストは描画から戻れば同期を消してよい）。`HostGpu` の約束に書いた |
| 1 つのセッションを別の DPR の面に映す（GUI と世界のブロック） | `View#openOutput(dpr)` → `ViewOutput`（`render`・`texture`・`pixels`・`close`）。大きさはビューに従い、描き直しの要否は出力ごとに比べる。`frames().drawn()` と当たりはビューの描画器の分だけ。寸法が違う面は別の `View` |
| 切り出した部分木の板（HUD の `FrameRender.subtree`） | 板ごとに小さな `View`（新しい口は足さない） |
| 論理のスレッドを複数のセッションで共有する（`LogicLoop` の共有の executor） | 呼び手の方式のまま、MOD が自前の共有スレッドから順に `stepLogic` を呼ぶ（新しい口は足さない） |
| 全ての面の時間を 1 つの計測器で見る（共有の `StageProfiler`・ホストの段） | 各ビューの `Inspector#stages` を MOD が合算し、MOD 固有の段は MOD が持つ（新しい口は足さない） |
| 書体・外部の資源が変わったときの全体の組み直し | `invalidate().fonts()` を足した（ホストが同じ名前の書体の中身を差し替えた: 全ての文字を測り直し、ビューと追加の出力の全てが全面を描き直す）。資源（テンプレート・画像）の差し替えは `view.load` と `invalidate().paint/layout` で足りる |
| 当たりの細かい種類（`textarea`・`input`・`range`・`select`、リスナーの有無）・描画側の列挙と id での引き | `HitResult` から要素のハンドルを取り、論理の側で HTML の型（`HTMLInputElement#getType` ほか）と `querySelectorAll` を見て、`drawn().bounds(handle)` で引く（新しい口は足さない） |

ホストが字形を描く文字列（`MinecraftHostTextures` の `text`）は要素でないので `ElementRenderer` では扱えず、7D の書体の契約で扱う。Minecraft に固有のもの（GL の転写・ミップマップ・GUI の倍率からの DPR・世界の面の間引き・面の追い出し・アイテムと実体の絵・クリップボード・音・パケット・F12 の札・JEI/EMI の橋）は MOD に残す。

<a id="m6f-7c"></a>

### M6f-7C　MOD の画面のセッションを View にする

上の表の 2・3 行目。MOD の画面のセッション（`SessionContext`）が内部の `EngineView` を持ち、描画器 `GpuRenderBackend` を自分で作り、入力を `UiInput` の下位クラスで受けている形をやめ、1 つの公開の `View` にする。7D〜7G の範囲（文書・束縛・サーバーの木・書体・画像・動画・通信・診断）は、この段では内部の橋 1 つ（下の「橋」）に集めて残し、[7G](#m6f-7g) で廃止する。

| 面 | 決めた形 |
| --- | --- |
| ビューの作り方 | MOD に 1 つの `BulixEngine`（`ClientViews`）。セッションは `createView()` に `manualTime()`（時刻は MOD が渡すゲームの時刻）・`extension(new McHostElements())`（global の文脈へ入れるのをやめる）・ゲームの中では `hostDevice(HostGpu.openGl(Minecraft の窓))`、試験とゲームの外は CPU。論理のスレッドは呼び手の方式のまま、MOD のセッションごとの直列の列（`SessionLoop`。共有の実行器の上）から `stepLogic`・`view.post` を呼ぶ。`LogicLoop`・`UiTimers`・`ViewHost` を MOD から消す |
| 寸法と描画先 | 大きさは `view.resize(w, h, dpr)`。`MinecraftHostSurface` は面ごとの描画器をやめ、ビューの細かさの面は `view.render(frame, t, hidden)`、別の細かさ（GUI の倍率と世界の 2 倍が同時に見えるとき）は `view.openOutput(dpr)` に描き、`texture()` を Minecraft の描画で貼る。描かない要素（`data-mount-entity`）は確定したフレームが変わったときだけ論理の側で集めたハンドル。`GpuBackends`・`GpuRenderBackend`・`PreparedFrame`・`RenderFrame`・`ExcludedNodes`・`DrawOps` を MOD から消す |
| 描画内容の提供 | `mc-scene` と `mc-entity`（動くもの）は `ElementSpec#renderer` の描き手で、Minecraft の描画スレッドで描いたテクスチャを `HostDrawing.texture(…, fence)` で返す。`<img src="entity:…">` は `<mc-entity>` に書き換える。品物・流体・頭の画像（`item:` ほか）とビットマップ書体の文字は画像と書体の契約なので 7D（橋の `HostTextures`） |
| 入力と当たり | `SessionInput extends UiInput` をやめ、`view.input().dispatch(HostInput)` に渡す。ゲームへの振り分けは `frames().drawn().hitTest` と `input().pointerCapture()`、キーと文字を画面が消費するかは `input().focus()`・`edit()`。キャレット・選択・`<select>` の一覧・`title` のツールチップはエンジンが描く（MOD の重ね描きをやめる）。クリップボードは `input().setClipboard`。MOD の公開の型（`AbstractEnderScreen` ほか）の `SceneHit`・`EngineView`・`SessionFrame` を `HitResult`・`Window`・`FrameSnapshot` に替える |
| 重ね描き | ゴーストの品物（`data-ghost-item`）は MOD が貼ったテクスチャの上に Minecraft の描画で描く（位置は `frames().drawn().bounds(handle)`）。`OverlayOps`・`SessionOverlay` を消す |
| HUD の追跡表示 | `FrameRender.subtree` をやめ、板ごとに小さな `View`（文書の CSS とテンプレートの写しの HTML） |
| 橋（7C 時点） | 内部の `common.HostedViews` 1 つ: 文書の CSS の宣言的な束縛・インラインの動作名・宣言した転送・テンプレート変数・サーバーの木の取り込み（`ViewHost` の残りと `UiInput` の 4 つのフック）、MOD の書体の解決（`FontResolver`）、画像の読み方と `HostTextures`（品物・文字）、計測器。セッションの `View` を受けて内部の操作を行い、`EngineView` は MOD に見せない |

**完了条件**　MOD の本番コードから `common.EngineView`・`LogicLoop`・`UiInput`・`InputFocus`・`InputSessionState`・`TextEditController`・`TextEditing`・`SelectController`・`UiTimers`・`ViewHost`・`FrameRender` と `core.paint`（`PreparedFrame`・`RenderFrame`・`OverlayOps`・`ExcludedNodes`・`GpuBackends`・`GpuRenderBackend`・`scene.*`）の参照が 0（`mod-internal-imports.txt` から外す）。橋は 7D〜7G で段階的に外す。`:mod:test`・`:mod:runGameTestServer`・`ApiBoundaryTest` が緑。ゲームの中で GUI の画面・コンテナの画面・世界のブロックの面・HUD で、描画・クリック・文字の入力（IME を含む）・スクロール・`<select>`・ゴーストの品物・`mc-scene`・ツールチップを確かめ、実行環境と結果を別記する（未実行を合格に数えない）。

**実装・自動試験（2026-12-20）**　完了条件の型の参照は 0（MOD の台帳 99 → 67 行。`core.paint` 29 → 13・`core.dom` 17 → 13・`common` 22 → 11〈うち橋 `HostedViews` 1〉）。上の表との違いと、実際に置いた形（経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7c)）:
- **ビュー**　`ClientViews` が MOD に 1 つの `BulixEngine` を持ち、セッション（`SessionContext`）と HUD の追跡の板（`TrackerBoard`）ごとに `createView()`（`manualTime`・`extension(new McHostElements())`・橋の `HostedViews.extension(hooks)`。ゲームの中は `hostDevice(HostGpu.openGl(窓))`）。論理の側はセッションごとの直列の列 `SessionLoop`（共有の実行器の上）から `stepLogic`・`post`。`McHostElements.installGlobal()` はビューの外で文書を読む所（サーバーのテンプレート・試験）のために残る（7D）。
- **寸法と文書の到着**　`resize` は描画の側の口なので、論理の側の作業の中で来た大きさは `SessionContext` が預かり、次のフレームの始め（`requestTick`）か描画の側で渡す。`width()`・`height()` は預かった値を先に返す。`view.load` は次の `stepLogic` で効くので、セッションは文書が届いたこと（`documentLoaded`）を自分で持ち、空の初期文書を返さない。
- **描画**　`MinecraftHostSurface` は面ごとの描画器をやめ、ビューの細かさの面は `view.render(frame, t, hidden)`、別の細かさは `openOutput(dpr)` に描いてテクスチャを貼る。`render` は確定したフレーム・時刻・除外が同じなら描かないので、時刻で動く Minecraft の中身（自動で回る `mc-scene`〈`auto-rotate`・`data-auto-rotate`〉と `mc-entity`）は MOD の `LiveHostContent` が毎フレーム `invalidate().paint(handle)` で知らせ、ドラッグ・ホイールで場面を動かしたときは `SceneGestures` が知らせる。確定したフレームの写しは確定ごとに 1 つ（`frames().committed()` を同じフレームの間は同じ写しで返す）。
- **描画内容の提供**　7C では `HostTextures` を介する処理を橋に集約した。`mc-scene`・`mc-entity` を描き手と `HostDrawing.texture(…, fence)` で扱う変更は [7F](#m6f-7f) で実施した。
- **入力**　`SessionInput` は `view.input().dispatch(HostInput)` に渡し、キーは GLFW の値から DOM の名前へ（`GlfwKeys`）。消費の判断は `InputResult`・`input().focus()`・`edit()`。キャレット・選択・`<select>` の一覧・`title` のツールチップはエンジンが描く。編集中の入力欄はエンジンが全てのキーを消費する（F5 などの画面のキーは編集の外で効く）。デスクトップの窓のドラッグは CSS の `translate` を書く。
- **重ね描きとゴーストの品物**　`data-ghost-item` は `MarkedElements`（印の要素を確定したフレームが変わったときだけ集める）と `frames().drawn().bounds(handle)` で、貼ったテクスチャの上に Minecraft の描画で描く。要素の中心と四隅が要素自身に当たるときだけ描く（上に重なった要素の下では描かない）。
- **HUD**　テンプレートは深い写し（`cloneNode(true)`。`cloneNode()` は DOM の作法どおり浅い）。照準の先の器の中身は公開の `Element#replaceChildren` で差し替える（内部の `NodeBuild` は変更台帳に載らず、ビューが組み直さない）。テンプレート変数（`{{@…}}`）を写す `Bindings` の文字の書き換えも `setData` と同じ変異にした。
- **橋 `common.HostedViews`（206 行）と `HostedInput`（49 行）**　文書の CSS の宣言的な束縛・インラインの動作名・宣言した転送・テンプレート変数・サーバーの木・MOD の書体・画像と `HostTextures`・計測器・状態の店。`HostedInput` は 7D で廃止。`HostedViews` は 7G で廃止する。
- **7C 時点の残課題（旧 7D。分割後は①②⑤⑥が 7D、④が 7E、③が 7F）**　①MOD の `data-tooltip` と品物の名前のツールチップ（エンジンは `title` だけを描く）②テンプレート変数は 2 回目から写らない（テンプレートと表示の木が同じ節。前からの穴）③上の描画内容の提供 ④`installGlobal` ⑤MOD 独自のドラッグ。`SessionInput` が `pointerdown` で `draggable="true"` の要素を拾って `WebDragDropController` を始め、ドラッグの像を Minecraft の `GuiGraphics` で描き、離した点の下の要素の `ondrop` 属性の動作名を `AbstractEnderScreen` / `AbstractEnderContainerScreen#onWebDrop(draggedId, dropTargetId, dropAction)` に渡す。MOD の入力は `view.input()` に渡るので、[3F](#m6f-3f) の後は同じ押下でエンジンのドラッグ（`dragstart`・`pointercancel`・ドラッグの像）も始まる（コードの上の話で、ゲームの中では未確認。今の MOD の頁と試験に `draggable` を使うものは無い）。2 つの経路を並べたままにせず、エンジンの `dragstart`・`drop`・`DataTransfer` へ移して `WebDragDropController` と `ondrop` に動作名を書く形（Web の `ondrop` は処理の本体で意味がずれる）を消す。`onWebDrop` の形と、JEI/EMI のゴーストの品物（`WebRecipeViewerBridge` の `data-dropzone`・`data-ghost-slot`）を同じ経路に載せるかは 7D で決める ⑥3F が MOD のためとして残した `UiInput#setDraggingId`・`beginDrag` は呼ぶ所が 0 なので消す。
- **試験**　MOD: `SessionViewSmokeTest`・`HudTemplateTest`（4。描いた画素で見る）・`LiveHostContentTest`（4）・`MarkedElementsTest`、`LinuxDesktopScreenInputTest#typingIntoTheTerminalRunsTheCommand`（出力の欄の画素が替わる）ほか 31 本を公開の口へ書き換え、`SessionOverlayTest` を消した。core: `FrameSnapshotTest#theSameCommittedFrameIsOneSnapshotUntilTheNextCommit`・`LocalVariablesRedrawTest`。変異で落ちることを確かめた（環境の値の文脈・`NodeBuild` の差し替え・`writeText`・`data-auto-rotate`）。`:mod:test` 427・`:mod:runGameTestServer` 5。
- **ゲームの中（Windows 11・NeoForge 1.21.1・GL。窓は `PrintWindow` で写し、入力は窓への `PostMessage`。2026-12-20）**　確かめた: GUI の画面（`showcase`。文字の入力とキャレット・`title` のツールチップ・`<select>` の一覧と選択・チェックボックス・Esc で閉じる）、品物の画面（`item_block_test`。品物の描画・ホイールのスクロール・`mc-scene` の描画と自動の回転とドラッグの回転）、デスクトップ（描画・左の一覧の移動・ターミナルへの入力と命令の実行）、世界のブロックの面（描画と動き）、HUD（FPS・HP・時刻の変数、照準の先のブロックの名前・種類・硬さ、何も見ていないときに隠れる）。**未実行**: IME（窓への `PostMessage` では変換を起こせない）、コンテナの画面とゴーストの品物（MOD にコンテナの画面の見本が無い。頭の無い試験 `HeadlessContainerScreenTest` だけ）、`mc-entity`。IME は実際の変換操作、コンテナとゴーストの品物は操作できる見本を用意して [7H](#m6f-7h) で確認する。
- **前からある挙動（直していない）**　フォーカスが無いときの PageDown はルートのスクロールだけを見るので、内側の箱がスクロールする頁（デスクトップの文書の窓）では動かない。

<a id="m6f-7d"></a>

### M6f-7D　MOD の束縛と操作

[7C](#m6f-7c) の橋 `common.HostedViews` のうち、文書の宣言の束縛・状態の店・インラインの動作名・宣言した転送・所有者・テンプレート変数と、7C で回した穴の①（ツールチップ）②（テンプレート変数の 2 回目）⑤（MOD 独自のドラッグ）⑥（`UiInput#setDraggingId`・`beginDrag`）。③（描画内容の提供）は 7F、④（`installGlobal`）は 7E へ回した。

| 面 | 決めた形 |
| --- | --- |
| インラインの動作名・転送・所有者 | `on*` の属性の値は MOD のアクションの文字列（スクリプトではない。約 60 の `onclick` と同じく `ondrop` も）。エンジンの `NodeEvents`・`EventDispatcher` の転送と既定の所有者・`EventForwardDeclaration`・`Ownership`・`HostedInput` を消し、MOD の `dom.DocumentActions` が文書の泡立ちの段（泡立たないものは捕捉の段で的に 1 度だけのリスナーを足し、頁の的のリスナーの後）で公開の DOM のイベントを読む。所有者 `data-owner` と `data-forward` は MOD の `dom.Ownership`・`ForwardDeclarations`。頁の `preventDefault` で渡さない |
| 状態の店 | MOD の `ReactiveStateStore` はエンジンの内部の `UiStateStore` の下位クラスをやめ、値・一覧・サプライヤ・見張りを持ってセッションのビューの公開の `View#state()` へ渡す（渡すのはセッションの論理の側。ビューを作り直したら全てを渡し直す）。`HostedViews#stateStoreView` を消した |
| 宣言の束縛 | pub/sub の `data-bind`・`data-list`（仮想リスト）、HUD・追跡表示の雛形（`data-hud`・`data-tracker`・`data-show`・JSON の `data-list`）、テンプレート変数（`{{@…}}`・`{{i18n:…}}`）は MOD の `dom`（`Declarations`・`VirtualList`・`HudTemplate`・`TemplateVariables`）が公開の DOM で解き、セッションの `SessionBindings` が文書を結んだときと `MutationObserver` で足した節を読む。エンジンの `UiPubSub`・`DeclarativeBindings`・`LocalEnvironment`・`Bindings` の該当部分・`HostServices` の 3 つの欄（`jsonListParser`・`localEnvBase`・`localEnvVariables`）・フック `initializeBindings`・`tickLocalVariables` を消した。pub/sub の `data-bind` は要素か祖先に `data-channel` があるときだけ読む（画面の状態の `data-bind` と分ける） |
| `<template>` の中身 | 公開の `web.HTMLTemplateElement#getContent`（HTML §4.12.3）を足した（MOD の雛形が読む） |
| ツールチップ | エンジンの `data-tooltip` を消した（当たりの判定）。品物・液体の画像（`img[src^=item:]` ほか）には MOD の `dom.ImageTitles` が名前を `title` として付け（作者の `title` は残す）、エンジンの標準のツールチップで出す |
| ドラッグ＆ドロップ | MOD の `WebDragDropController` とドラッグの像の描画をやめ、エンジンの [3F](#m6f-3f) の上の `dom.DocumentDragDrop`（`dragstart` で id を `DataTransfer` に入れ、id のある要素の上で `dragover` を受け、`drop` で `ondrop` の動作名と共に画面の `onWebDrop(draggedId, dropTargetId, dropAction)` へ）。`UiInput#setDraggingId`・`beginDrag` を消した。JEI/EMI のゴーストの品物（`data-dropzone`・`data-ghost-slot`）は要素のドラッグではないので今の経路のまま |

**実装・自動試験（2026-12-21）**　MOD の台帳 67 → 60 行（`core.dom.node.EventForwardDeclaration`・`Ownership`、`common.LocalEnvironment`・`UiPubSub`・`UiStateStore`、`core.dom.DeclarativeBindings`・`TemplateDeps` を外し、`HostedViews` 7 → 5・`core.dom.Bindings` 5 → 2・`HtmlNode` 19 → 12 ファイル）。橋 `HostedViews` 206 → 152 行（フック `inlineAction`・`forwardDeclared`・`pressed`・`mutateDomOnHover`・`initializeBindings`・`tickLocalVariables` と pub/sub・状態の店の口を外した）、`HostedInput` を消した。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7d)。
- **直した穴**　②テンプレート変数は字句を含む文字の節・属性の元の文を覚えて毎回そこから解く（2 回目以降も写る）。pub/sub の `data-bind` が祖先の `data-channel` を読まず（`hud_test.html` の Broadcast が写らなかった）、チャンネルの無い `data-bind` が無いチャンネルを購読していた。
- **MOD の static の欄**　pub/sub の値の写しと自前のテンプレート変数はエンジンの文脈から MOD の static へ移した（台帳に分類）。上限は上げず、設定の写しだった `enableDefaultUiSounds` とチャンネルの受け手の表（`ar_sync` の 1 つだけ。パケットの受け口で直に渡す）を消した。
- **試験**　MOD: `dom.DocumentActionsTest`（6。順・取り消し・転送・押下・所有者による暗黙の値の転送・泡立たないイベントの順）・`DocumentDragDropTest`（3。公開のビューにポインタの動きだけを入れる）・`ImageTitlesTest`（2）・`DeclarationsTest`（4。宣言の読み取り・仮想リスト・HUD の雛形・テンプレート変数の 2 回目）、`HudTemplateTest` に 2 回目以降の値と写す間隔を足した。core: `TemplateContentTest`（2）。変異で落ちることを確かめた（穴②の再導入・泡立たないイベントの順・祖先の `data-channel`・`preventDefault` の無視）。
- **ゲームの中**　未実行（ツールチップ・`onWebDrop`・HUD の変数）。[7H](#m6f-7h) の候補で確認する。

<a id="m6f-7e"></a>

### M6f-7E　MOD の文書とサーバーの木

[7C](#m6f-7c) の橋 `common.HostedViews` のうち、サーバーの木の取り込み・テンプレートの文書・文書の読み込みの口と、7C で回した穴の④（`installGlobal`）。

| 面 | 決めた形 |
| --- | --- |
| サーバーの文書 | 公開の `web.DOMParser`（DOM Parsing and Serialization の `parseFromString`。`text/html` だけを受け、XML の型は `NotSupportedError`）を足した。作る口は IDL のコンストラクターの規則どおり `Window#newDOMParser()`（ビューの拡張）と、ビューの外の文書のための `BulixEngine#newDOMParser()`（エンジンの既定の拡張）。解析した文書はスクリプトを動かさず、独自要素の展開の表を覚えて後の `innerHTML` も同じ表で展開する。MOD のサーバーのセッション（`WebSession`）は MOD の拡張を入れた解析器（`McHostElements#documentParser`。作業スレッド 1 本の一時のエンジンから作ってすぐ閉じる）で `web.Document` を持ち、パッチ・索引・値の書き戻しを公開の DOM で行う。`DocumentLoader`・`UiDocumentCompiler` の文書の解析と、innerHTML の解析を替える global の差し込み口 `DomUtils.innerHtmlParser` を消した |
| 直列化と変異 | `HtmlNodeSerializer` は公開の DOM の木（要素の局所名・属性を文書の順の名前と値の並びで・文字・`<template>` の中身）だけを運ぶ。節の番号（`nid`・`nstatic`）と鍵の一致をやめ、変異の記録（`DomMutationRecord`）は要素を id で指して `web.Document` に当てる。根の印は要素の名前と重ならない `#document`。受け手の文書の入れ子の上限を超える子は運ばない |
| 取り込み | `ServerTreeAdoption` は届いた木を生きている文書へ公開の DOM で写す（子を id と局所名、無ければ位置と種類で突き合わせ、合った要素は残して属性・文字・子だけを直す）。要素を作り直さないので、スクロール・フォーカス・ホバー・補間・キャンバスは要素が持ち続け、以前の id による控えと戻し（`ScrollState`・`InteractionState` の写し）と全体の組み直し（`EngineView#reloadDocumentInPlace`）を消した。クライアント所有の島（`data-owner="client"` と id）は中身に触らず届いた位置へ移す。サーバーの CSS は `<head>` の先頭の `<style data-server-css>`（`<style>` は木の中で運び、`<link>` の先はサーバーが読んで CSS に足す） |
| 打った値 | エンジンの入力欄の値は `value` の属性そのものなので、サーバーの木や変異が打った文字を消さないよう、MOD の `LocalInputValues` が `input` で覚えて写した後と毎フレームに戻す（サーバーが同じ欄に書けばサーバーの値が正）。エンジンの `UiInput#applyLocalOverrides`・`syncServerValueOverride` と `localInputCache`・送った値の控えを消した |
| テンプレート | `ClientTemplateManager` は HTML の文字列（`ClientTemplate`）だけを持ち、セッションは `view.load` で読み込む（クライアント所有）。解析した木の写し（`ParsedTemplate`）と `EngineView#loadTemplateDocument` を消した |
| 資源 | Minecraft のデータパック・資源パックの読み口は MOD の `resource.McResourceText`（データパック → クライアント → `/assets/<ns>/<path>`）。ビューへは公開の `View.Builder#resources` で渡す。`HostServices` の 2 つの欄（`clientResourceFallback`・`datapackResourceFallback`）を消した。開発キットはエンジンの UA の CSS と比較の頁を書き出さない |
| 独自要素（穴④） | `McHostElements#installGlobal`（global の文脈へ拡張を入れる）を消し、MOD のエンジンの既定の拡張（`BulixEngine.builder().extension(McHostElements::new)`）にした。ビューごとに足すのもやめた。作業スレッドの数はエンジンの `workerThreads` で渡す（`LayoutTaskPool.setWorkerThreads` を呼ばない） |

**実装・自動試験（2026-12-21）**　MOD の台帳 60 → 43 行（`common.Document`・`DocumentLoader`・`UiDocumentCompiler`・`ScrollState`・`ExtensionInstaller`・`FidelityDumpPage`、`core.dom.node` の 7 型〈`HtmlNode` ほか〉、`core.dom.Bindings`・`InteractionState`、`core.css.StyleSheet`、`core.layout.LayoutTaskPool` を外し、`HostedViews` 5 → 4・`EngineContext` 5 → 3 ファイル）。橋 `HostedViews` 152 → 93 行（7E の口を外し、フック `documentAttached` は公開の `web.Document` を渡す）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7e)。
- **直した穴**　直列化が属性を順を持たない `CompoundTag` に入れていた（往復で属性の順が変わる）。根の印 `"root"` が利用者の `<root>` 要素と重なり、その要素が落ちた。写す経路で別の親へ移ったクライアント所有の島が外れた（回帰カタログに 3 行）。
- **コアの公開の可変の static**　最後の `DomUtils.innerHtmlParser` を消して 0 になった。`ClassShapeRatchetTest#totalsAreReported` は 0 を保つ番人にした。
- **試験**　core: `DomParserContractTest`（6。別の木・スクリプトを動かさない・型・ビューとエンジンの拡張の展開と後の innerHTML・ほかの文書への挿入）。MOD: `ServerTreeAdoptionTest`（6）、書き直した `HtmlNodeSerializerTest`（5）・`DomMutationRecordTest`（11）・`ClientTemplateManagerTest`・`McHostElementsTest`（global に入らないこと・既定の拡張が全てのビューに届くこと）。変異で落ちることを確かめた（文書の展開の表を innerHTML で使わない・島を移さない）。`:mod:runGameTestServer` 6/6。
- **ゲームの中**　未実行（実際のクライアントでのサーバーの画面の再同期・テンプレートの画面・データパックの頁）。[7H](#m6f-7h) の候補で確認する。

<a id="m6f-7f"></a>

### M6f-7F　MOD の書体と Minecraft が描く中身

[7C](#m6f-7c) の橋 `common.HostedViews` のうち、書体・Minecraft が描く中身（`HostTextures`）・計測器の口と、7C で回した穴の③（`mc-scene`/`mc-entity` の描画内容）。

| 面 | 決めた形 |
| --- | --- |
| 字形をホストが描く書体 | 公開の `extension.HostFont`（単位 `unitsPerEm`・`ascent`・`descent`、送り幅 `advance(text, bold)`、文字の並びを描く `draw(HostTextRun)`）と `HostTextRun`（文字・書体の名前・大きさ・ベースライン・色・太字ほかの飾り・CSS px と画素の大きさ）を足し、`ExtensionResources#fonts(byFamily)` で書体の名前から引く。エンジンは `font-family` の並びを前から見て、`@font-face` で読めた名前は輪郭の書体、拡張が答えた名前はホストの書体（採寸も描画も同じ書体）、システムにある名前は輪郭の書体を選ぶ（`common.HostFonts`。答えは `invalidate().fonts()` まで覚える）。入力欄の文字はキャレットの計算と同じ輪郭の書体のまま。書体の例外はその要素の文字を描かないだけにする |
| 描き手のテクスチャ | `HostDrawing.texture(handle, w, h, fence, bottomUp)` を足した（GL の描画先は下から上に並ぶ）。CPU の描画先はテクスチャを描かない。描き手の枠 `HostDrawSlot` に作者の `id` を足した（利用者の状態〈場面のカメラ〉と結ぶ鍵。id が変われば版が進む。属性の写しには入れない） |
| Minecraft が描く中身（穴③） | MOD は `McHostElements(ClientContent)` で `<mc-scene>`・`<mc-entity>` を描き手を持つ置換要素にし（`<mc-entity>` は 48 x 48。以前は `entity:` の画像）、`item:`・`player:` を画像のスキーム（固有の大きさ 16・8）、Minecraft の書体の名前を `HostFont` にする（`McContent`・`McHostFont`）。描き手はビューが描く途中に呼ばれ、MOD の `McDrawing` が Minecraft の GL の文脈へ切り替えてテクスチャへ描き、同期を添えて返す。セッションのビューはセッションを持つ拡張に替える（`withoutDefaultExtension`）。Java の口で変えた場面は MOD の `LiveHostContent` が `invalidate().paint` で描き直させる。`<img src="entity:…">` の頁は `<mc-entity>` に書き換えた。エンジンの `HostTextures`・`HostContent`・`HostContentCollector`・`HostSceneContent` と描く前の集め（`PreparedFrame#hostContents`）を消した |
| 計測器 | MOD は全てのビューの `Inspector#profile`・`stages` を足し合わせ、MOD の段は MOD の `HostStageTimes` で持つ（`HostedViews.Hooks#profiler` を消した） |
| global の口 | MOD の起動が入れていた書体の解決（`withFontResolver`・`withGlyphFontResolver`）・`@font-face` の受け手（`withFontFaceRules`）・書体の読み手（`withFontReader`）・翻訳（`withI18nResolver`・`withI18nFormatter`）を消した。翻訳は公開の `View.Builder#i18n` で渡し、引数つきの翻訳も同じ差し込みで訳文の書式へ引数を入れる |

**実装・自動試験（2026-12-21）**　MOD の台帳 43 → 32 行（`core.paint.model` の `HostContent`・`HostSceneContent`・`ItemContent`・`TextProps`・`TextureRef`、`core.paint.resource.HostTextures`、`core.diag.PipelineStage`・`StageProfiler`、`core.text.font.FontFaceRules`・`OutlineFontFace`・`WebFonts` を外した。キャンバスの文字と、起動・資源解放時の `SystemFonts`・`LoadedFace` の参照は 7G-2 で解消する）。橋 `HostedViews` 93 → 55 行（画像の読み方の基・文書の結び・閉じ・動画の操作だけ）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7f)。
- **直した穴**　拡張の画像の口が同じ画素の配列を返しても、描くたびに変換し直して GPU へ上げ直していた（回帰カタログに 1 行）。
- **試験**　core: `HostFontContractTest`（7）・`HostFontGpuTest`（3）・`I18nFormatTest`（2）・`ElementRendererTest` の id、実の GL の `LwjglGlRenderBackendTest#externalTextureIsBoundDirectlyAndBottomUpIsFlipped`。MOD: `MinecraftHostSurfaceTest`（公開の口の経路）・`McFontsFamilyTest`・`McHostElementsTest`。`:mod:runGameTestServer` 6/6。
- **ゲームの中**　未実行（Minecraft の書体の文字・品物・頭・実体・場面の見た目と、場面のドラッグでの回転）。[7H](#m6f-7h) の候補で確認する。

<a id="m6f-7g"></a>

### M6f-7G　MOD の本番コードから内部参照をなくす

7F の時点で `mod-internal-imports.txt` は 32 行・18 ファイル。各段で該当する参照と台帳の行を一緒に外す。ホストが決める通信先・再生方針・Minecraft の資源名は MOD に置く。既存の `host`・`extension`・`platform` の契約で足りない点は、利用例と失敗時の動作を試験で示してから補う。

| 順 | 移行する処理 | その段で確認すること |
| --- | --- | --- |
| **7G-1** 画像・SVG | HTTP・流体・効果・資源パックの画像と固有サイズの解決をビューの資源・拡張の登録へ移す。`EnderFrameClientInit` の SVG と固有サイズの `EngineContext.global().updateHost` を撤去。`WebViewport` の寸法・DPR は `LayoutMetrics` に依存せず `View` に渡す | 同じ名前を別々の資源に解決する 2 ビューを開く。画像の到着で該当するビューの採寸と描画が更新され、失敗・再読込・終了後の遅い応答が別の文書に届かない |
| **7G-2** Canvas・書体 | 標準の `<canvas>` と 2D の描く文脈（`HTMLCanvasElement#getContext("2d")`）をエンジンが持ち、MOD はその公開の口で描く（下の「7G-2 で決めた形」。当初の「MOD が状態を持ち描き手へ渡す」案から替えた）。`CanvasSurface`・`CanvasContent`・`McFontResolver` 経由の内部書体依存を解消。書体の事前読み込みと未使用資源の解放はエンジン側で扱う | 文字の採寸と描画、DPR 変更、差分更新、同じ内容の再描画、画面を閉じた後の資源解放を確認 |
| **7G-3** 動画 | 再生操作と復号の責務を分ける。装置の復号は `platform.media`、ゲーム内の音源位置・再生対象は MOD が扱う（下の「7G-3 で決めた形」: 再生はエンジンの標準の `<video>`、MOD は復号の口と音の出口だけを渡す）。`HostedViews.media` と `MinecraftMediaBridge` の `PaintItem`・`VideoContent` 依存を解消 | 再生・停止・シーク・ミュート・非対応時の表示を確認。別ビューの操作が混ざらず、文書交換・終了時に復号を止め、最後のフレームと音声資源を解放 |
| **7G-4** 通信・時計・文書の寿命 | MOD の通信規則と時刻の供給を内部の `core.net`・`Clock` から分離。残る画像の登録、最初のスクリプトの前の文書接続、終了通知を公開契約で扱い、`HostedViews` と旧フックを削除 | 通信先の制限、転送先の再判定、上限、キャンセルを維持。制御した時刻で再現でき、再読込ごとの接続順、終了通知の重複 0、解放後の通知 0 を確認 |

**完了条件**　MOD 本番の全分類で内部参照 0。`mod-internal-imports.txt` の許可行を空にし、`ModHealthRatchetTest` は残す。クラスファイルの依存とソース中の完全修飾名も検査する。ゲーム内では画像・キャンバス・動画のある画面を開き直し、表示・操作・終了を確かめる。

**7G-1 で決めた形**

| 面 | 決めた形 |
| --- | --- |
| 画像の口の答え | `ImageSource#load` は sealed の `extension.HostImage` を返す: 復号した画素の `SurfaceImage` か、ファイルの中身の `EncodedImage`（PNG・JPEG・GIF の最初の 1 枚・EXIF の向き・SVG。上限 20 MiB）。復号と SVG のラスタライズはエンジンが行う。SVG は URL の道が `.svg` で終わる名前だけで、描く箱の大きさでラスタライズし、固有の大きさは文書の `width`・`height`・`viewBox`。同じ配列は 1 度だけ復号する。`View.Builder#images` と `ctx.resources().register(scheme, …)` が同じ形を受ける |
| 遅れて届く画像 | 取得中は `null` を返し、届いたらホストが `view.invalidate().images()` を呼ぶ（どのスレッドからでも。閉じたビューでは何もしない）。ビューは `<img>`・ポスターつきの `<video>`・背景・マスクの画像の要素だけ固有の大きさを求め直し、組み直して描き直す（書体の変化の `fonts()` と違い、文字は測り直さない） |
| 消した global の口 | `HostServices` の `intrinsicSizeResolver`・`svgSource`・`svgResourceReader`・`svgHttpSource` と `with*`、`PaintServices` の `intrinsicSize`・`svg`、`core.raster.svg.SvgSources`、`LayoutMetrics.DeviceViewport` を消した。画像の固有の大きさと SVG はビューの画像の口からだけ引く |
| MOD | ビューごとの `McImages`（`ClientViews` が資源パックの読み手を渡す）: 資源パックの SVG は `EncodedImage`、ラスタは `NativeImage` で復号した `SurfaceImage`。`http(s)` は `WebImages` が MOD の通信の規則で 1 度だけ取り、失敗も覚え、届いたら待っていた開いているビューだけに `invalidate().images()`。遠くの GIF は動画の再生（7G-3）。`fluid:`・`effect:` は `McContent` の画像のスキーム（流体は 16 CSS px の 1 枚で、敷き詰めは CSS の `background-repeat`。試験の頁を書き換えた）。動画の固有の大きさは `WebVideos#videoSize`（橋の `intrinsicSize`。7G-3 で移す）。`WebViewport` は DPR と CSS の寸法を自分で求める。資源パックを読み直したら `ClientViews#resourcesReloaded` が開いている全てのビューの口の覚えを捨てて `invalidate().images()`、効果・流体はスプライトの個体を印に覚え直す。`ClientImageRegistry` と起動の global の SVG・固有サイズの登録を消した |

**7G-1 実装・自動試験（2026-12-21）**　MOD の台帳 32 → 27 行・18 → 16 ファイル（`core.EngineContext`・`core.layout.model.IntrinsicSizeResolver`・`LayoutMetrics`・`core.raster.svg.SvgImage`・`SvgSources` を外した）。公開 API に `HostImage`・`EncodedImage`・`Invalidation#images` を足し、`ImageSource#load` の戻りを `HostImage` にした（破壊的変更）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7g)。
- **直した穴**　①画像の固有の大きさと SVG の取得元が global の文脈にあり、全てのビューが同じ名前を同じ資源に解き、画像が届くたびに全てのセッションを書体の変化として全面組み直した。②MOD の HTTP の画像が失敗すると何も覚えず、描くたびに取り直した。回帰カタログに 2 行。
- **試験**　core: `HostImageSourceTest`（6。2 ビューで同じ名前を別の画像に・遅れて届く画像の採寸と描画・ラスタと SVG の復号・拡張のスキームのファイルの中身・再読込と閉じた後の遅い答え・空の中身）、`EngineContextHostSeamsTest#imageSourcesAreNotInTheContext`。MOD: `McImagesTest`（5。ビューごとの資源の読み手・資源パックの読み直し・手元の HTTP の口で取得は 1 度・閉じたビューに届かない・失敗を取り直さない）、`WebViewportDprTest`、`VideoSizePublishThreadTest`。`invalidate().images()` を何もしない変異で core と MOD の到着の試験が、読み直しで覚えを捨てない変異で読み直しの試験が落ちることを確かめた。MOD の static の上限を 118 → 115 に下げた。全件の `:core:test` 4,963 件・`:mod:test` 465 件・`:mod:runGameTestServer` 6/6・`:core:costGate`・`:core:memoryAndLatencyGate` は緑。
- **ゲームの中**　未実行（資源パックの PNG・SVG、`http(s)` の画像の到着、流体・効果のアイコン、流体の敷き詰め）。[7H](#m6f-7h) の候補で確認する。

**7G-2 で決めた形**

| 面 | 決めた形 |
| --- | --- |
| 持ち主 | `<canvas>` は HTML の標準の要素なので、画素と描く文脈はエンジンが要素ごとに持つ（決定 CH: 機能は Web API の名前の口で出す）。当初の案（MOD が状態を持ち、拡張の描き手 `HostDrawSlot` へ画素を渡す）は、標準の要素の画素をホストに頼る形が残り、MOD に 2D のラスタライザを公開しなければならないので採らなかった |
| 公開の型 | `web` に 4 型: `HTMLCanvasElement`（`width`・`height`・`getContext`）・`CanvasRenderingContext2D`（状態・変換・合成・塗りと線の様式・影・矩形・パス・文字・線と文字の様式の mixin。83 メンバー）・`CanvasGradient`・`TextMetrics`。Web IDL の対応表に 100 行。`drawImage`・`getImageData`/`putImageData`・`Path2D`・`filter`・`OffscreenCanvas` はまだ持たない（使い道が出たら足す） |
| スレッドと確定 | 論理の側（DOM を触る仕事）だけで使う。描いた命令は要素の画素を変え、要素が変更台帳に `REPLACED` を 1 度だけ書く。箱の組み立てが確定した画素を不変の写し `CanvasPixels` にして `ReplacedInput` に載せ、描画は箱の値だけを読む（決定 F）。描かなければ写さず同じ参照。描画の側は要素ごとの器へ書き移し、同じ大きさなら同じ `Pixmap` の版を進める（GPU は同じテクスチャへ上げ直す）。描きかけの画素は見えない |
| 大きさ | `width`・`height` 属性（既定 300 × 150、1 辺 8,192 まで）。`setWidth`・`setHeight` は同じ値でも中身と状態を初めに戻し、属性を直に書いても大きさが変われば作り直す |
| 書体 | 文字はビューの書体（システム・`@font-face`・拡張の書体）で測って描く（レイアウトと同じ幅）。輪郭を持たない書体（ホストが字を描く Minecraft の書体）は測るだけで描かない（以前の MOD の `McFontResolver` も測るだけで描いていなかった） |
| MOD | `Canvas2DContext` は MOD の口のまま、セッションの論理の側へ描く仕事を渡す薄い型にした（補助関数は標準の文脈の上。`draw(Consumer<CanvasRenderingContext2D>)` と `context2d()` で標準の文脈も使える）。中身は要素のもので、文書を替えれば消える（以前はセッションが id ごとに文書と別に持った）。要素の無い間の描画は捨てる。`McFontResolver`・セッションの `canvases()`・描画の橋の canvas の経路を消した |

**7G-2 実装・自動試験（2026-12-21）**　MOD の台帳 27 → 21 行・16 → 14 ファイル（`common.CanvasSurface`・`core.paint.model.CanvasContent`・`core.text.model` の 4 型を外し、`SystemFonts` は 2 → 1）。公開 API に `web` の 4 型を足し、`common.CanvasSurface` と MOD の `McFontResolver` を消した（破壊的変更: MOD の `Canvas2DContext` は継承をやめ、`context2d()` は公開の文脈を返す）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7g-2)。
- **直した穴**　①ホスト無しの `<canvas>` は何も描かず、公開の Web API も無かった。②MOD の描画の橋は毎フレーム描きかけの画素を同じ器のまま渡しえた（今は箱の組み立てが確定した写しを作る）。回帰カタログに 1 行。
- **試験**　core: `CanvasContractTest`（8。公開 API だけ）、`CanvasSnapshotTest`。MOD: `Canvas2DContextTest`（5）。台帳へ書かない変異・写しを使い回さない変異で落ちる。全件の結果は下の記録と本編 §4 に残す。
- **ゲームの中**　未実行（画面の上の補助関数の描画・文書の切り替えで消えること・画面を閉じた後の解放）。[7H](#m6f-7h) の候補で確認する。

**7G-3 で決めた形**

| 面 | 決めた形 |
| --- | --- |
| 持ち主 | `<video>` の再生（開く・フレーム・ページの操作・`loop`・`muted`・文書の交換と終了での停止）はエンジンの標準の要素が要素ごとに持つ（7G-2 の `<canvas>` と同じ考え）。ホストは復号の口（`BulixEngine.Builder#videoDecoder`）と音の出口（`View.Builder#audio`）だけを渡す。MOD が URL ごとに 1 本の再生を世界の全ての画面で共有していた形（`WebVideos`）はやめ、同じ URL の画面でも要素ごとに再生する（Web と同じ。同期は保証しない） |
| 公開の型 | `platform.media.AudioOutput`（`open`・`available`・`write`・`pause`・`flush`・`close`。内部の `core.media.AudioSink` を置き換えた）。`View.Builder#videos(boolean)`（HTTP の画像は引かずに動画だけを再生する面。`webImages(true)` は動画も含む）・`#audio(Supplier<? extends AudioOutput>)`（音を持つ動画ごとに 1 つ、描画の側で作る） |
| 動画だけの面 | 画像の取得をホストが受け持つ面（MOD は自分の通信の規則で画像を取る）のための形。エンジンは画像を取得しないので、遠くの GIF（`<img src="https://….gif">`）は復号の口へ動画として渡し、開いた映像の大きさを固有の大きさにする（以前は MOD が大きさを覚えて全てのビューへ知らせた） |
| 音の規則 | エンジンが決める: `muted` は読み捨てる（標準の再生も以前は鳴らしていた）・一時停止は出口の停止・位置の移動と長く描かれなかった後（500 ms）は溜まった音を捨てる（以前は MOD の `WebVideo` だけが持っていた規則）。出口を渡さない・開けない面も復号が止まらないよう読み捨てる |
| MOD | 復号の口 `OsVideoDecoder`（公開の `VideoDecoder`。外部メディアを許さない間は開かない。YouTube は yt-dlp）と OpenAL の出口 `McAudioOutput`（セッションが最後に描かれた場所: 画面・手は 2D、ブロックの画面は結んだスピーカー〈`ScreenSpeakers`〉か画面の位置で、届く距離で弱める）。消した: `WebVideo`・`WebVideos`（毎ティックの一覧・URL ごとの共有・取り直しの待ち・大きさの登録簿）・描画の橋 `MinecraftMediaBridge`・`SessionPaint`・セッションのフレームの動画の一覧・`HostedViews.media`・`HostedViews.Hooks#images`。OS のデコーダの公開の作り手は通信の口と一緒に 7G-4 で足す（それまで `OsVideoSource` など 3 行が残る） |

**7G-3 実装・自動試験（2026-12-21）**　MOD の台帳 21 → 12 行・14 → 9 ファイル（動画の橋と再生の 9 型を外し、`HostedViews` 4 → 1・`MediaUrls` 4 → 2）。公開 API に `AudioOutput`・`View.Builder#videos`・`#audio` を足し、内部の `AudioSink` を消した。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7g-3)。
- **直した穴**　①標準の再生が `muted` を見ず、消音の動画が鳴った。②画像の取得の口を持つビューが、何も届いていないのに最初の描画の後に 1 度描き直した。回帰カタログに 2 行。
- **試験**　core: `VideoAudioContractTest`（6。公開 API だけ）。MOD: `McVideoTest`（4）。消音・出口・到着の数の 3 つの変異で落ちる。
- **ゲームの中**　未実行（画面・手・ブロックの画面とスピーカーの音の位置、外部メディアの設定、YouTube、画面の外から戻ったときの音、同じ URL の 2 つの画面がそれぞれ再生すること）。[7H](#m6f-7h) の候補で確認する。

**7G-4 で決めた形**

| 面 | 決めた形 |
| --- | --- |
| 文書の寿命 | `ViewLifecycleListener` に `onDocumentAttached(Document)`（論理の側で、最初の `<script>` より前）と `onDocumentDetached(Document)`（次の文書の前と、`close` で `onClosed` の後に 1 度。同じ文書を 2 度は外さず、`close` が戻った後は来ない）を足し、最初の文書から受けるための `View.Builder#lifecycleListener` を足した。読み直しの順は「前の文書を外す → 次の文書を結ぶ → スクリプト → `onLoaded`」。`EngineSurface` が結んだ文書を 1 つ覚えて外すときに忘れるので、最初の文書の前の片付けでは知らせない。内部の橋 `common.HostedViews`（拡張の口でフックを 1 つのビューへ渡していた）と `StandaloneHost` のフックの欄を消した |
| 通信 | `host.NetworkPolicy`（外部の許可・公開でないアドレスの遮断・許すホスト。取得のたびに読む。ドメインの規則の照合 `matchesDomain`）と `host.HttpFetcher`（`create(policy)`・`isUrlAllowed`・`fetchBytes`・信頼するホストからの取得とファイルへの書き出し・範囲取得 `streamRange`）。実体はエンジンの取得と同じ `core.net.SafeHttpClient`（`HttpFetcher` を実装する）で、内部の `HttpPolicy` と `SafeHttpClient` の入れ子の 2 型・`matchesDomainRule` を消した（決定 CH: Web に同じ口が無いホストの機能なので `host` に置く）。取得の口は利用者が実装してもよい（試験・独自の通信路） |
| OS のデコーダ | `host.OfficialDecoders#osVideo(NativeCall, HttpFetcher, LongSupplier maxBytes)`。分離と OS のデコーダの呼び方はエンジンが持ち、ホストは OS を呼ぶ口と取得の口と上限（開くたびに読む）だけを渡す。再生の時刻はエンジンの単調な時計。「この環境では解けない形式」は公開の `platform.media.UnsupportedVideoException`（内部の型から移した。ホストの復号の口も取得の失敗と分けて伝えられる） |
| 書体 | `BulixEngine.preloadSystemFonts()`（OS の書体の一覧の走査を裏で始める。プロセスで 1 回）。`ResourceBudget#trim()` は使っていない書体のファイルも閉じる（次に使うと開き直す）。MOD は起動で前者、資源パックの読み直しで後者を呼ぶ（以前は内部の `SystemFonts#warmUpAsync`・`LoadedFace#releaseIdle`） |
| MOD の時計 | yt-dlp の答えの寿命（成功 1 時間・失敗 60 秒）と用意の再試行の抑止（60 秒）は MOD の時計（`LongSupplier`。本番は壁時計）で測り、試験は時刻を進めて確かめる（以前はエンジンの内部の `Clock.SYSTEM`） |
| MOD の取得の規則 | 許可ドメイン・私設網の遮断・外部メディアの許可は `MediaHttp` の `NetworkPolicy`。Google Drive の共有リンクを直接の URL にするのは MOD の画像の取得（`WebImages#directLink`）だけで行う（エンジンの `<video>` の既定の扱いは変えない）。yt-dlp の出力が `http(s)` の絶対 URL かは MOD が確かめる |

**7G-4 実装・自動試験（2026-12-21）**　MOD の台帳 `mod-internal-imports.txt` 12 → 0 行・9 → 0 ファイル、`mod-test-internal-imports.txt` 3 → 0 ファイル（7G と 7T の完了条件の内部参照 0）。公開 API に `host` の 3 型（`NetworkPolicy`・`HttpFetcher`・`OfficialDecoders`）・`platform.media.UnsupportedVideoException`（内部から移した）・`ViewLifecycleListener` の 2 つの知らせ・`View.Builder#lifecycleListener`・`BulixEngine.preloadSystemFonts` を足し、`common.HostedViews`・`core.net.HttpPolicy` を消した（破壊的変更）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7g-4)。
- **試験**　core（公開 API だけ）: `DocumentLifecycleContractTest`（4。呼び手とワーカーの両方式で、結ぶのが最初のスクリプトの前・読み直しの順・外すのは結んだのと同じ文書・閉じるときは `onClosed` の後に 1 度・閉じた後は 0。結ぶ知らせは論理の側で文書にリスナーを付けられる。後から足した知らせは最初の文書を受けない）、`HttpFetcherContractTest`（6。公開でないアドレス・取得のたびに読む規則・転送の 1 段ごとの確かめ・本文の上限・範囲取得・ドメインの規則）、`OfficialDecodersContractTest`（3。形式の分からない入れ物は OS を呼ばずに `UnsupportedVideoException`・ホストの取得の口と開くたびの上限・取得の失敗は「再生できない」と分ける）。`FontLifecycleTest` に `trim` で書体のファイルを閉じて使うと開き直す 1 件。MOD: `YtDlpResolverTest` に MOD の時計で失敗の答えの寿命と用意の再試行を確かめる 1 件。変異 5 つ（閉じるときに知らせの一覧を先に空にする・外す知らせの重複・`trim` で書体を閉じない・解く側と用意する側が時計を読まない）で落ちることを確かめた（解く側の変異は初めの試験では用意する側の抑止に隠れて落ちなかったので、許可の問いの回数で解く側の覚えを見るよう直した）。全件の `:core:test` 5,063 件（失敗 0）・`:mod:test` 424 件・`:mod:runGameTestServer` 6/6・`:core:costGate`（62 場面）・`:core:memoryAndLatencyGate`・全モジュールの試験のコンパイルは緑。回帰カタログの行は無い（口の移し替えで、直した不具合は無い）。
- **ゲームの中**　未実行（画面を開き直したときの束縛・サーバーの木・入力の結び直し、外部の画像と動画、YouTube、資源パックの読み直し）。[7H](#m6f-7h) の候補で確認する。

<a id="m6f-7t"></a>

### M6f-7T　MOD のテストと開発環境を独立させる

7G と並行して進める。7F 時点で `jdeps --ignore-missing-deps --multi-release 21 -verbose:class -filter:none mod/build/classes/java/test` で調べると、`io.github.bulixengine.core`・`common` を参照する側は入れ子を外側にまとめて 44 クラス（試験補助を含む）。本番の台帳と分けて、クリーンビルド後のテスト・開発用コードの参照元と参照先を追う。

| 現在の依存 | 移行先と確認方法 |
| --- | --- |
| `HtmlNode`・`EngineView`・`DisplayScene` などを直接調べる試験 | エンジンの内部動作だけを調べる部分は core へ移す。MOD 固有のイベント、同期、画面の試験は公開 DOM・入力・フレーム・画素を使って MOD に残す。移行前の回帰例と移行先の試験を対応付ける |
| `testFixtures(project(':core'))`、`TestBoxes`・`TestItems` と試験資料 | MOD 専用の補助と資料は MOD 側が持つ。汎用の入力・再生は `testing` を優先する。公開物から除外した testFixtures や内部型を試験のために公開しない |
| `project(':core').sourceSets.demo.output`、`core/demo` の HTML、NeoForge の開発実行設定 | MOD 用の見本を MOD 側で完結させるか、共用が必要なら公開 API だけを使う開発専用の成果物として版を固定する。開発用の画面を起動し、見本のコードや資源が MOD の配布 JAR に入らないことを確認 |

**完了条件**　テスト・開発用コードの内部参照をそれぞれ 0 にする。相手のソースパス、`sourceSets`、テスト出力、未配布の試験補助に直接依存しない。エンジンのチェックアウトが見えない作業ディレクトリで MOD のテストと開発用サンプルを組めるようにし、7H で候補の版に固定して再実行する。

**7T 実装・自動試験（2026-12-21。Antigravity が実施）**　別の作業木 `D:\Dev\Personal\efl-7t`（枝 `m6f-7t`、起点 `963ddb05`）で、Antigravity CLI（`agy`、モデル `gemini-pro-orchestrator-neon`、`--mode auto`）が依頼書に沿って行い、5 コミットを作った。依頼の範囲の外（MOD 本体・`core/src/main`・計画書・7G-2 で触るキャンバスの試験）は触らなかった。7G-2・7G-3 の後に枝を載せ替えて dev へ早送りで取り込み（`67ad622e`・`34e55d4e`・`e8f51bd2`・`123cc474`・`605248b2`）、取り込みの後片付けを 1 コミットで行った。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7t)。
- **やったこと**　①`core/demo` の見本（ブロックの見本）を MOD の `devTest` へ移し、`sourceSets.demo` への依存と処理を外した。②MOD にあった純エンジンの試験（`EngineScrollClipRotationTest`・`StateStyleTest` の 15 件・UI イベントの WPT・`TemplateElementTest` ほか）を core へ移した。③MOD の試験の補助（台帳の読み・パッケージの図・static の走査・文書のリンク・クラスファイルの参照）と資料を MOD 側に持ち、MOD の試験を公開 API で書き直した。④テスト・開発用コードの内部参照の台帳 `mod-test-internal-imports.txt` と番人（ソースとクラスファイルの両方を見る）、配布 JAR への見本の混入の検査を足した。MOD のパッケージ循環の番人が空の図を見ていた穴も直した（既存の循環 2 組を一覧にした）。
- **取り込みの後片付け**　7G-2・7G-3 の後に残った `MinecraftHostSurfaceTest` の 2 件（場面の空の枠・ホバーの見た目）をセッションのビューの画素で書き直し、`McTestContext` と `testImplementation testFixtures(project(':core'))` を消した。台帳の 3 行（キャンバスと面の試験）を外し、`OsVideoDecoderTest` を 2 → 1 型・7G-4 待ちに直した。7G-3 で `client.media` がパッケージ循環から抜けたので一覧を縮めた。
- **検証（取り込んだ後に再実行）**　core 5,049 件（既知の揺らぎ以外 0 失敗）・MOD 423 件・GameTest 6・`:mod:jar :mod:verifyModJarServices` 緑。番人の数: テスト 3 ファイル・devTest 0、本番 12 型・9 ファイル。報告の数（MOD 423・GameTest 6）は再実行と一致した。
- **残り**　テストの 3 ファイル（MOD 本体の口が内部の `UnsupportedVideoException`・`SafeHttpClient` を受けていた）は 7G-4 で公開の型へ移して 0 にした（台帳 `mod-test-internal-imports.txt` は空）。エンジンのチェックアウトが見えない作業ディレクトリでの実行は 7H の候補で確かめる。

<a id="m6f-7l"></a>

### M6f-7L　Bulix の fastutil 依存をなくす

`:core` の本番 4 ファイルが使う整数のマップとリストを用途ごとに置き換える。現在は `MotionTable.EMPTY` の初期化にも fastutil が要るため、JAR を外すだけでは通常の画面も開けない。公開署名に fastutil の型はない。Minecraft が持つ依存を使わず、Java 21 の Bulix 単独で検証する。

| 対象 | 置換案と選択の基準 | 回帰を防ぐ試験 |
| --- | --- | --- |
| `MotionTable`・`StyleAnimator` | 確定した表の単一キーの検索は既存の整列済み `channelKeys` を `Arrays.binarySearch` で引き、同じ位置の `channelValues` を返す。全件走査は配列のまま。変更中・開始待ちの表はまず `HashMap<Integer, …>` で測る。確定時に一度だけ整列し、変更中の検索で毎回並べ直さない。検索回数やボクシングの費用が大きければ、補間専用の `int[]` と値配列によるハッシュ表と比較する | `MotionTableTest`・`MotionParityTest`・`StyleAnimatorTest`。空・大量・疑似要素の疎な鍵、遷移の差し替え・停止・削除、開始待ちの処理順を確認。確定後に下書きを変えても以前の表と画素は変わらない |
| `ColorGlyphs.colorBitmapCache` | `HashMap<Long, ColorBitmap>` に替え、字形番号とサイズのビット列を組にした鍵、既存のロック、`NO_BITMAP`、4,096 件を超えたときの破棄条件、前景色別のキャッシュを維持。反復検索の確保量が増える場合は `long[]` と値配列を使う案も測る | `ColorEmojiTest`・`ColrV1EmojiTest`・`BitmapEmojiTest`。同じ字形で寸法・前景色を変え、未収録、繰り返し参照、破棄後の再生成と並行アクセスを確認 |
| `SoftwareScene3DRasterizer` | タイルごとに三角形番号を `int[]` に保持する。最初の追加時に確保し、満杯なら容量を倍にする。操作は末尾追加と順次読み取りに限定。配列の確保が重い場合は、1 回目の走査でタイルごとの件数と開始位置を求め、2 回目で 1 本の `int[]` に順に詰める案と比較する | `SoftwareScene3DRasterizerTest`・`Scene3DSoftwareParityTest`。空のタイル、境界をまたぐ三角形、大量の重なり、不透明・半透明の描画順と画素を確認 |

1. 置換前に上の試験と、補間の開始・定常・終了、字形の初回と再利用、3D の疎な場面と密な場面の負荷を固定する。件数を増やし、[本編 §4.1](ENGINE_REARCHITECTURE_PLAN.md#checks) に従い同一環境の交互 A/B で時間と確保量を比較する。検索の計算量と保持量を分けて記録し、必要な箇所だけ代替案を採る。
2. 4 ファイルの置換と同じ段で `core/build.gradle` の `api 'it.unimi.dsi:fastutil:8.5.12'` を削除する。クリーンビルド後、ソース、JAR のクラス参照（`jdeps`）、POM・Gradle Module Metadata、外部利用例のコンパイル時・実行時の依存グラフを検査する。MOD のクラスパスからの混入を避ける。

**完了条件**　Bulix の配布物から fastutil への参照・依存が 0。公開 API を変えずに上記の試験、`:core:test`、`:core:costGate`、`:core:memoryAndLatencyGate` が既存の基準で通る。単独の `bulix-core` で DOM・Signals・クリック・再描画を確認し、[本編 §4.4](ENGINE_REARCHITECTURE_PLAN.md#structure-kpi) に依存込みの JAR 容量と性能の差を別々に記録する。

**実装・自動試験（2026-12-21）**　本番 4 ファイルから fastutil を外し、`core/build.gradle` の `api 'it.unimi.dsi:fastutil:8.5.12'` を消した。公開 API は変えていない。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7l)。

| 対象 | 置き換えた形 |
| --- | --- |
| `MotionTable`・`StyleAnimator` | 公開した表は鍵の昇順の `channelKeys`・`channelValues` だけを持ち、1 つの鍵は `Arrays.binarySearch` で引く。曲線を変えていない下書きの表は公開した表の列を共有する（以前は読むたびに並べ直した）。曲線を変えた下書きと保留の開始は `core.css.IntKeyedTable`（`int` の鍵の開番地法。消すときは後ろの項を詰め直す。引く・置く・消すときに確保しない）。先に JDK の `HashMap<Integer, …>` で測ると、`:core:costGate` の `voidwave.html hover` が +6.4%（EA を切った A/B で +7.5 KB/フレーム。遷移を始めるたびの写しの箱詰め）だったので替えた |
| `ColorGlyphs.colorBitmapCache` | `core.text.font.LongKeyedCache`（`long` の鍵の開番地法、上限 4,097 件を超えて足すときに全てを捨てる。既存のロック・`NO_BITMAP`・前景色別の覚えはそのまま） |
| `SoftwareScene3DRasterizer` | 1 回目の走査でタイルごとの三角形の数を数えて始まりの位置を決め、2 回目で 1 本の `int[]` に番号の昇順で詰める（タイルごとのリストを作らない） |

- **試験**　`IntKeyedTableTest`（5。20 万回の置く・消すを JDK の表と照合・器の端をまたぐ詰め直し・確保 0）、`LongKeyedCacheTest`（5）、`MotionTableTest#channelCurvesAreFoundBySparseKeysAndPublishedTablesKeepThemAfterLaterEdits`（疑似要素の印を足した疎な鍵・後の変更で先に公開した表が変わらない・空の表）、`PortabilityRatchetTest#bulixDoesNotDependOnFastutil`（Bulix の 5 モジュールの原文とビルドの設定に fastutil が無く、`:core` の試験の実行時のクラスパスにも無い）。`ProcessMemoryRatchetTest` は `Map` でない本体の表の型も記憶の欄として見張る（替えたことで色の字の覚えが番人から外れないように）。公開した表の二分探索を 1 つずらす変異で `MotionTableTest` が落ちる。全件の `:core:test` 4,975 件・`:core:costGate`（62 場面）・`:core:memoryAndLatencyGate` は緑。
- **交互 A/B**（HEAD `539a427e` の作業木と 3 回ずつ交互・中央値。開発機）　3D の CPU 描画は画素が同じハッシュで、確保は密な場面（400 個・640×480）−50 KB/描画・疎な場面（3 個・1280×960）−12 KB/描画、時間は 6.95 → 6.75 ms・1.58 → 1.40 ms（揺れの内）。カラー字形の覚えの当たりは確保が同じ（32 B/回は覚えの外）で、時間は揺れの内。600 要素の遷移とキーフレームは定常のフレームが同じ。`voidwave.html hover` は EA を切った A/B で HEAD 130,948 B → 130,755 B（−193 B/フレーム）、CPU の行 734,859 → 734,666 B。
- **配布物**　`bulix-core-2.0.0.jar` を `jdeps` で調べると `it.unimi` への参照 0、POM・Gradle Module Metadata の依存は `annotations`・`slf4j-api`・`gson` だけ。JAR と POM の依存の合計は 27.62 MiB → **5.26 MiB**（5,512,313 B。本体 5,133,797 B）。この 4 つの JAR だけのクラスパスで、外のプログラムが公開 API だけで DOM の取得・クリックのリスナー・Signals の `effect`・補間つきの再描画を動かした（使い捨ての確認。外部利用例としての固定は [7H](#m6f-7h)）。

<a id="m6f-7w"></a>

### M6f-7W　公開 API で対話型デスクトップアプリを起動する

`View.Builder.openWindow()` は現在、HTML と寸法だけを `EnginePlatform` に渡す。Java の初期化処理を渡せる `common.StandaloneViewer` は内部型の `StandaloneHost` を受け取る。公開の `View` を使い、窓を開くコードからリスナーや Java UI を登録できるようにする。

```java
BulixEngine.html("<button id='power'>OFF</button>")
    .size(400, 300)
    .openWindow(view -> {
        var document = view.window().getDocument();
        var button = document.querySelector("#power");
        button.addEventListener("click", event -> {
            boolean on = button.getClassList().toggle("active");
            button.setTextContent(on ? "ON" : "OFF");
        });
    });
```

- **入口と実行順**　`View.Builder` に `public void openWindow(Consumer<? super View> setup)` を追加する。引数なしの `openWindow()` は空の初期化処理で同じ経路を使う。いずれも窓を閉じるまで呼び出し元に戻らない。最初の文書の構築後、初回表示と入力の配送より前に、論理スレッドで実際に表示するビューに対し 1 回だけ `setup` を呼ぶ。最初の表示に変更を反映し、リサイズ・再描画・`view.load` では再実行しない。文書交換時の再登録には `ViewLifecycleListener.onLoaded()` を使う。
- **設定と所有権**　`build()` とビューの設定を共有し、書体・画像・翻訳・拡張・既存エンジンの指定を引き継ぐ。窓の DPR、描画先、時刻、スレッドについては窓側の既定と明示指定の優先順を定め、併用できない設定は起動前に理由を示して拒む。`WindowSystem` と既存の入力・描画ループを共有し、内部のビューを二重に作らない。コールバックに内部型を公開しない。
- **終了と失敗**　通常終了、窓の作成失敗、初期化中の例外で、起動側が確保した窓・ビュー・購読・ワーカー・描画資源を解放する。専用エンジンは閉じ、呼び手から渡されたエンジンと他のビューは残す。初期化の失敗は呼び出し元へ伝え、初期化待ちで窓の処理が止まらないことを確かめる。

**完了条件**　`FakeWindowSystem` で初期化で変更した要素の初回の画素、書体・画像・拡張の反映、クリックごとの更新、リサイズ、文書交換、例外、終了後の通知 0 と再起動を検証する。引数なしの起動と既存の CLI も確認する。公開署名・Javadoc・README・単体ビューアのガイドを更新し、上例と `BulixEngine.empty()` から Signals でカウンターを作る例を公開 API だけで組む。実際の窓で操作・終了を確認し、[7H](#m6f-7h) で配布候補に対して再実行する。

**実装・自動試験（2026-12-21）**　`View.Builder#openWindow(Consumer<? super View>)` を足し、引数なしの `openWindow()` は空の初期化で同じ道を通す。内部の橋は `EnginePlatform#openWindow(Engine, ViewSpec, Consumer)` に替えた（HTML と寸法だけを渡す旧い口は消した）。経緯は [記録 12](archive/12_plan_implementation_notes.md#m6f-7w)。

| 部品 | 形 |
| --- | --- |
| 窓のビュー | `common.ViewWindow` がエンジンに窓用の `EngineSurface`（`windowed`。自分の描画器を作らない）を 1 つ作り、その中身の `StandaloneHost` を `WindowedView`（ビューを閉じない形 `WindowApp#openBorrowed`）に出す。入力と描画は窓が中身へ直に渡し、窓の回しはビューの文脈（書体・画像・作業スレッドの池）で動く。内部のビューを二重に作らない |
| 実行順 | ビューを作る（最初の文書を論理の実行列へ）→ 初期化を論理の実行列へ → 窓を開く。実行列は入れた順に動くので、初期化は最初のフレームの確定と窓の入力より前に 1 度だけ動く。窓のスレッドは初期化を待たずに出来事を回し、確定前は地の色だけを出す |
| 設定 | 書体・画像・翻訳・拡張・エンジン・スクリプトは `build()` と同じ仕様。窓の描画器にもビューの書体の解決（拡張の書体を含む）と画像の読み方を渡す。窓が決めるもの: 開いた後の大きさと倍率・描き方・実時計・論理のスレッド（常にワーカー）。`manualTime`・`sink`・`hostDevice` は窓を開く前に断る。窓の大きさは以前と同じく固定。窓は透けないので地の色（既定は透明）は白の上に重ねる |
| 窓のビューの口 | `frame`・`render`・`pixels`・`writePng`・`resize`・`stepLogic`・`openOutput`・`texture` は `IllegalStateException`（窓が描き、フレームと大きさを決める）。窓の大きさの変更は `onResized` で 1 度知らせる |
| 終了と失敗 | 窓を閉じた・開けない・初期化が投げたときはビューを閉じ、`html`・`empty` の専用のエンジンも閉じる。渡したエンジンとその他のビューは残す。初期化が投げると窓の系を起こして回しを止め、例外をそのまま（検査例外は `IllegalStateException` に包んで）投げる |
| 消したもの | `EnginePlatform#openWindow(String, int, int)`、`StandaloneViewer.show`（旧い `openWindow` だけが使っていた）。単体ビューア（CLI・デモ。内部の `StandaloneHost` を渡す開発の道具）は同じ `WindowApp`・`WindowedView` の回しを使う |

- **試験**　`ViewWindowTest`（10。`FakeWindowSystem` と `Clock.Manual` で公開の `openWindow(setup)` の組み立てと拒否を通す: 初期化は論理のスレッドで 1 度・描いた文書は全て初期化の後・画像と翻訳・拡張の書体の字形を窓が描く・押すごとに 1 度・窓の大きさの変更と窓のビューの描く口の拒否・文書の差し替えで初期化を呼び直さず `onLoaded` で登録し直す・初期化の例外〈非検査・検査〉で全てを閉じて投げる・渡したエンジンで 2 度開け閉じた後は知らせない・`manualTime`/`sink` の拒否・見本の電源のボタンと Signals のカウンター・何も塗らない所は白）。`ViewOwnershipTest#postedWorkThatSneaksACheckedExceptionStillCompletes`（下の不具合）。変異: 窓の描画器へ書体を渡さない・`post` が検査例外を受けない、でそれぞれ落ちる。`ApiSampleTest` が見本 `core/src/apiSample/java/.../sample/WindowSamples.java`（上例と `BulixEngine.empty()` の Signals のカウンター）の参照を公開の面と JDK に限る
- **直した不具合**　公開の `View#post` は仕事の `RuntimeException` と `Error` だけを結果に残し、検査例外をすり抜けて投げる仕事（Kotlin・`@SneakyThrows`）では結果が出ないまま残った（検査例外を投げる初期化で窓が閉じなかった）。全ての `Throwable` を結果の失敗にする（回帰の台帳 M6f-7W）
- **文書**　公開署名（`api-signatures.txt`）・`View.Builder` の Javadoc・README（ルートと `core/`）・[単体ビューアのガイド](../standalone-viewer.md)の「公開 API で窓を開く」
- **実際の窓**　Win32（`:core-desktop`・Java 25）で見本の電源のボタンを開き、初期化の後のボタンが最初の表示に出る・押すたびに ON と OFF が替わる・閉じると `openWindow` が戻るを確認した（`PrintWindow` の写しと DOM の出来事の記録）。GLFW（Java 21）と候補の JAR からの起動は [7H](#m6f-7h) で行う

<a id="m6f-7h"></a>

### M6f-7H　公開契約のレビューと分割前の配布検証

**前提**　7G・7T・[7L](#m6f-7l)・[7W](#m6f-7w) を終え、公式 4 モジュールの本番と MOD の本番・テスト・開発用コードで内部参照が 0。分割前に次の手順を通す。候補の版とコミット、JDK、OS、描画環境、実行した試験と未実行の項目を [本編 §4](ENGINE_REARCHITECTURE_PLAN.md#gates) に記録する。

1. **公開契約をレビューする。** `ApiSignatureTest` の差分を人が確認する。利用者が実装するインターフェースに抽象メソッドを足す場合の影響と、`HostTextRun` などの公開 `record` の要素追加・並べ替えがコンストラクタや値の意味に及ぼす影響を確認する。呼び出せるスレッド、資源の所有者・寿命、解放、失敗・例外時の動作を Javadoc と契約試験で照合する。`platform` の対応版と `inspect` の試験的な範囲を明示する。
2. **5 成果物を明示の JPMS モジュールにする。** `host.EnginePlatform` と `inspect.InspectableView` を非公開の実装側へ移し、台帳の内部用 2 行を解消する。公開パッケージだけを export し、分割パッケージ 0 を保つ。GL のパッケージにある core の試験を `core-gl` へ移す。サービスの `uses`・`provides` とクラスパス用の登録を両方確かめる。
3. **外部利用例を二通りで動かす。** ローカル Maven の POM と JAR だけから依存を解決し、通常のクラスパスと `module-info.java` を持つモジュールパスの両方で同じ例をコンパイル・実行する。`scripts/consumer-check` の内部の `GpuBackends` と `Class.forName` による `common.StandaloneViewer` の照会を、公開の `GpuBackendProvider`・`WindowSystem` の発見と動作確認へ移す。基本例・Java UI・自作拡張・分離駆動・画素出力を含める。Java 21 の組み合わせと Java 25 の装置モジュールを区別し、GPU の実行を省いた環境は別記する。
   - [7L](#m6f-7l) の依存検査を同じ候補で再実行し、Bulix 単独の例が fastutil なしで動くことを確認する。
   - [7W](#m6f-7w) の対話例を Java 21（LWJGL・GLFW）と Java 25（desktop・Win32）で確認する。窓なし CI の代替試験と実際の窓の起動・入力・終了の結果を分けて残す。
4. **MOD を単独で組む。** 同じ候補を版指定し、エンジンへのプロジェクト依存、`includeBuild` による置換、ビルド出力の直接取得を切る。JAR の組み立てとサービス登録の検証も候補の JAR を入力にする。MOD の JAR 作成、全件試験、`runGameTestServer`、開発用サンプルを実行する。[7C〜7G の実機項目](ENGINE_REARCHITECTURE_PLAN.md#mod-progress) をクライアントで確認する。サーバー試験と実機の結果を別々に残す。
5. **共通の回帰試験を通す。** 公開範囲・生成元・Web IDL 対応表、`:core:test`・`:mod:test`・`scripts/ci-linux.ps1 -Full` と [本編 §4.1](ENGINE_REARCHITECTURE_PLAN.md#checks) を確認する。拡張なしの WPT は合格一覧で後退 0。[3C](#m6f-3c) はエンジンのソースとテスト用クラスを外し、候補の JAR で同じ一覧を再実行する。配布用の枝・JAR・POM・利用者の実行時依存に GraalJS と WPT 実行環境を含めない。

**完了条件**　上記の判定が同じ配布候補でそろい、未実行の項目を合格に数えていないこと。既存の `:core:verifyPublishedModules` の成功は出発点とし、公開 API だけを使う外部利用例と MOD 単独の検証結果を残す。合格後に [M6a-5](ENGINE_REARCHITECTURE_PLAN.md#m6a-5) へ進む。

<a id="m6f-8"></a>

## M6f-8　配布済み alpha と照合して beta を出す

M6a の公開後、[7H](#m6f-7h) の外部利用例（利用者が実装する拡張を含む）を配布済み alpha に対してコンパイルする。コンパイル済みの利用例を保存し、依存 JAR だけを次の候補に差し替えて実行する試験と、同じソースを候補に対して再コンパイルして実行する試験を分ける。署名・振る舞いの差を調べ、移行例と変更履歴に対応付ける。公開 API の構造変更をこの段まで先送りしない。

**完了条件**　説明のない破壊的差分 0。JS 対応表、Javadoc、安定度、既知の制限を配布物と照合する。GA 後の安定 API は SemVer に従い、廃止予定を少なくとも 1 minor 版で告知してから次の major 版以降で削除する。platform の対応版と inspect の試験的な範囲を明示し、beta を公開する。

<a id="legacy"></a>

## 旧 M6f の引継ぎ

[記録 09](archive/09_plan_v3_through_m3g.md) の丸数字と本紙の段番号は別のもの。実装順は本編に従う。

| 旧項目 | 引継ぎ先 |
| --- | --- |
| ① 名前、② 別名、⑥ JS 対応表 | M6f-1・3・6、配布物との照合は 8 |
| ③ 状態、④ 購読、⑤ 型付き CSS | M6f-6。M6a-0 の分離と寿命の試験を再利用 |
| ⑦ 互換性 | M6f-1・7・8 |
| ⑧ スタイルの記憶、⑨ 面ごとの文脈、⑩ 非局所 CSS | M3f-4・M6a-0・旧 M6f ⑩ の実装を維持し、回帰試験を継続 |
