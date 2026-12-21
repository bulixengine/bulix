# Bulix と EnderFrameLib のアーキテクチャ設計書

エンジン Bulix（`:core` 系。パッケージ `io.github.bulixengine`）は、ブラウザ標準（HTML / CSS / UI Events / WHATWG DOM）に沿ったレイアウト・描画パイプラインを純 Java で実装した**独立の UI レンダリングエンジン**（`:core` 系の 5 つのモジュール）と、その上に載る**任意の Minecraft 1.21.1（NeoForge）統合 Mod** で構成されています。

本書は、Engine v3 の再設計（計画書の Phase M0〜M6。2026-12-06 の時点で配布の段 M6 の途中）を経た**現在の**システムの全体像、
モジュールとパッケージの構成、責務分担、設計原則、および機械的に守っている管理指標を記述します。型と経路の細かな今の形は
計画書の §2.4 が正で、本書はモジュールとパッケージの粒度にとどめます。

- これから何をどの順でやるか: [計画書 ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md)
- 性能の基準値と実測: [BENCHMARK.md](BENCHMARK.md)
- 対応範囲とブラウザとの差異の台帳: [COVERAGE.md](COVERAGE.md)
- 規約（言語・コメント・テスト）: [CONTRIBUTING.md](../CONTRIBUTING.md)

---

## 1. 層と依存の向き

エンジンの Gradle のモジュールは 5 つで、ルートはプラグインを持たない素の Gradle。MOD（`mod/`）はルートに含めない単独のビルドで、公開したエンジンの成果物を版で引く（M6f-7H-5）。パッケージ名はモジュールをまたいでも同じ。依存は MOD → エンジンの公開 API の一方向。

| モジュール | Java | 中身 |
| :--- | :---: | :--- |
| `:core`（`core/`） | 21 | エンジン本体。Minecraft に依存しない `core`・`common`・`api` のパッケージ（HTML・CSS・DOM・レイアウト・描画シーン・CPU の描画器・純 Java の書体〈`core.text.font.sfnt`〉・動画の分離器・ホストの層〈`EngineView`・`StandaloneHost`・窓の口 `WindowSystem`〉・公開 API と SPI）。OpenGL・GLFW・Vulkan・LWJGL に依存しない |
| `:core-gl` | 21 | OpenGL 3.2 の装置と面（`io.github.bulixengine.gl`。装置の契約 `platform.gpu` の実装で、描画器はエンジンが面の上に作る）。GL は口 `GlApi` だけで呼び、LWJGL にも FFM にも依らない |
| `:core-lwjgl` | 21 | `GlApi` の LWJGL 版・GLFW のコンテキストと窓の系・単体ビューア（仮の名前。`io.github.bulixengine.lwjgl`）。MOD と Java 21 の利用者が使う。LWJGL はこのモジュールにだけあり、実行時は任意（`requires static`。LWJGL の無い層では GL と GLFW が「使えない」と答える） |
| `:core-vulkan` | 25 | Vulkan 1.1 の装置と面（`io.github.bulixengine.vulkan`）。Vulkan のローダを FFM で呼び、呼び出しの部品は Khronos の `vk.xml` から生成する。MOD は使わない |
| `:core-desktop` | 25 | OS を FFM で呼ぶデスクトップのモジュール: Win32 の窓の系（GL は WGL と `gl.xml` から生成した FFM 版の `GlApi`、`--render vulkan` で Vulkan）・Wayland の窓の系（作っている途中。`wl_shm` の CPU・EGL の GL・`VK_KHR_wayland_surface` の Vulkan で描き、枠を描かないコンポジタではエンジンが描く題の棒を窓の面の上の帯に載せる。描く拍は `wl_surface.frame`。M6j）と、動画と音の OS のデコーダ（Media Foundation・GStreamer）。LWJGL・JNA・同梱のネイティブを持たない |
| MOD（`mod/`。単独のビルド） | 21 | NeoForge 1.21.1 の MOD。`bulix-core`・`bulix-gl`・`bulix-lwjgl` を版で引き、jarJar で JAR ごと MOD の JAR に内包する（NeoForge は PLUGIN 層に載せる）。OS のデコーダは JNA で呼ぶ |

`:core` は他のモジュールを `ServiceLoader` で見つける（無ければソフトウェア描画だけが動く。`:core:verifyCoreDependencyGraph` と
`:core:runCoreOnlySmoke` が検査する）。構造の番人は持ち場で分かれ、`:core` 系は `ArchitectureHealthTest`・`StructurePlanRatchetTest`・`CoreApiBoundaryTest`、
MOD は `ModHealthRatchetTest`・`ArchitectureTest`・`ApiBoundaryTest` が自分のソースだけを見る。互いのファイルは道で読まない（計画書 M6a-2）。
`:core` を単体で使う方法は [core/README.md](../core/README.md) と [docs/standalone-viewer.md](standalone-viewer.md)。下の図と表は
`:core` と `:mod` のパッケージの層。

```
 client/   server/            （Minecraft / NeoForge に依存する実行系）
    │  ╲     │   ╲
    │   network/  ── 登録時だけ server のハンドラを参照
    ↓      ↓
 common/                      （文書の読み込み・パイプライン）
    ↓
 core/  ──→ api/dom, api/event（純 Java の DOM / イベントのインターフェース）
    ✕
 net.minecraft / net.neoforged / com.mojang
```

| パッケージ | 依存先 | 役割・責務 |
|:---|:---|:---|
| **`core/`** | `api/dom`・`api/event` のみ | **ブラウザエンジンのコア**。HTML パーサと DOM、CSS（構文・カスケード・値）、ボックスツリーとレイアウト、描画モデル、テキストの測定。Minecraft・上位パッケージの参照は禁止（`ArchitectureTest`）。 |
| **`api/`** | Minecraft / NeoForge | **公開 API**。下流 Mod がコンパイルする面。実装パッケージ（`core` / `common` / `client` / `server` / `network`）を参照しない（`ApiBoundaryTest`）。<br>`api/dom`・`api/event` は Web IDL の形をした純 Java のインターフェースで、`core/dom` がこれを実装する。 |
| **`common/`** | `core/`, `api/` | 文書の読み込み（`DocumentLoader`・`UiDocumentCompiler`・`CustomTagExpander`・`CssResources`）、1 フレームの組み立て（`V3Frame`。1 回だけのフレームは `FrameRender`）、devkit の書き出し（`WebDevKitExporter`）。 |
| **`client/`** | `core/`, `api/`, `common/`, `network/` | **クライアント側の実行系**。セッション（`SessionContext`）、入力（`SessionInput`）、宣言的バインディングの状態（`ReactiveStateStore`）、テンプレート（`client/template`）、描画（`client/renderer`）、画面ホスト（`client/gui`）。 |
| **`server/`** | `core/`, `api/`, `common/`, `network/` | **サーバー側の実行系**。Headless State（`server/state`）、互換モードのセッション（`WebSession` / `WebSessionManager`）、Pub/Sub、コマンド、データパック、アクセス制御とレート制限。 |
| **`network/`** | `core/`, `api/` | ペイロードの型と登録（`EnderFrameNetwork`）、Headless State の値と NBT の変換とパケット上の番号化（`StateNbtConverter`。キー辞書 `KeyTable`・受信側の辞書。サーバーとクライアントの両方が使う）。登録時に `server.ServerPayloadHandler` を受け口として参照する。 |
| **`gametest/`** | `api/`, `server/` | サーバー側ライフサイクルのゲームテスト（`WebScreenGameTest`）。 |

---

## 2. 実行モデル

UI は 3 つの駆動方式で開ける。どれもクライアントの**同じライブ DOM と同じパイプライン**で描かれ、違うのは
「どこから何が届くか」だけ。

| 方式 | 入口 | サーバーが持つもの | 通信 |
|:---|:---|:---|:---|
| **Headless State**（推奨。機械 UI など定型画面） | `EnderFrameAPI.open(player, Ui.template(..))` + `UIState` | Key-Value の状態だけ（DOM ノード 0） | 初回 `OpenUiS2CPacket`（テンプレート ID + 初期状態 + キー辞書）、以後 `StateDeltaS2CPacket`（変わったキーだけを番号で。状態の破棄も知らせる）。操作は `UiActionC2SPacket` |
| **互換モード**（Ad-hoc。HTML をサーバーから送る） | `EnderFrameAPI.open(player, Ui.html/datapack)` / `hud`、`WebSessionHandle.patch*` | 文書の DOM（`WebSession`） | 初回 `WebSyncS2CPacket`（DOM の直列化）、以後 `dom_mutations`（`DomMutationRecord` の列）。操作は `WebActionC2SPacket` |
| **クライアント駆動** | `EnderFrameClientAPI.open` / `hud`（`ClientSession`） | なし | 0 |

これに加えて、Pub/Sub（`PubSubUpdateS2CPacket` / `SubscribeC2SPacket`）がチャンネル単位の値を購読者に配る。

### Headless State（`api/state` / `server/state` / `client/template`）

```mermaid
flowchart LR
    subgraph Server
        UIState["UIState（Key-Value・dirty 追跡）"] --> Manager["UIStateManager（tick で flush・閲覧者管理）"]
    end
    Manager -- "OpenUiS2CPacket / StateDeltaS2CPacket" --> Store
    subgraph Client
        Template["ClientTemplateManager（assets/&lt;ns&gt;/enderframe_ui/*.html をパース・キャッシュ）"] --> Session["SessionContext（ライブ DOM）"]
        Store["ReactiveStateStore"] -- "Bindings（{{key}} / data-*）" --> Session
    end
    Session -- "UiActionC2SPacket" --> Manager
```

- サーバーは HTML を字句解析せず、DOM をヒープに置かない。状態の差分だけを tick ごとに閲覧者へ送る
  （実測は [BENCHMARK.md](BENCHMARK.md) の「サーバー状態とパケット帯域」）。
- テンプレートはクライアントのリソース（`assets/<namespace>/enderframe_ui/<path>.html`）から読む。
  テンプレート文書の既定の所有権はクライアント。
- アクションは閲覧者であることを `UIStateManager.handleAction` が確かめ、`ServerPayloadHandler` のレート制限を通る。

### 互換モードの同期と所有権

- 単一のライブ DOM を直接変える。以前の 3 コピー（テンプレート木・仮想木・実体木）と仮想 diff エンジンは無い。
- サーバーの更新は `DomMutationRecord`（子の挿入・削除、属性、文字データ、style）の列。全木の再同期は
  セッションのサーバー同期 `ServerSync#applySync`（`SessionContext#sync()`）が受け、文書のハンドルは変えずに中身を差し替える。
- 部分木ごとにサーバー所有 / クライアント所有を持つ（MOD の `dom.Ownership`、`data-owner`）。
  クライアント所有の部分木へのサーバー変異は適用しない。
- イベントのサーバー転送は宣言で行う（MOD の `dom.ForwardDeclarations`：`data-forward` / `data-forward-action`、
  `onclick="server:…"` はその糖衣）。インラインの動作名・転送・押下は MOD の `dom.DocumentActions` が公開の DOM の
  イベントを文書で受けて行う（エンジンは `on*` の属性を特別に扱わない。M6f-7D）。サーバーは送出した DOM が宣言したアクション名だけを受け付ける（`WebSession.declaresAction`）。

---

## 3. コア（`core/`）

`core/` は Minecraft に依存しないので、すべてヘッドレス（JUnit）で検証できる。

```
core/
├── css/      CSS Syntax 3 のトークンとコンポーネント値（CssSyntax）、規則の積み上げ（CssParser / AtRuleProcessor）、
│             セレクタ（SelectorParser / SelectorMatcher / InvalidationSets）、カスケード（StyleResolver）、
│             値（ValueComputer / LengthResolver / ColorParser / CustomPropertyRegistration）、
│             プロパティの知識（PropertyRegistry / ShorthandExpanders。宣言は core/src/cssgen の PropertySpecs から生成）
├── dom/      ライブ DOM（node/）、パーサ（parser/: HtmlParser・MarkdownParser）、
│             Bindings、InteractionState、MutationObserverManager、フォーム（ConstraintValidator など）
├── event/    DOM のイベントディスパッチ（EventDispatcher / CoreEvent / StandardDefaultActions）
├── kernel/   土台: memory/（AtomTable・バインディングの直接書き込みの OffHeapColumns）、style/（PackedCssValue）、gpu/（描画 API に依らないデバイス層 RHI）。
│             標準 JDK 21 のダイレクト ByteBuffer + VarHandle だけで作り、JVM フラグも追加依存も要らない
├── box/      箱の木（BoxTreeCompiler・BoxNode。変更台帳を入口に増分で作る）
├── layout/   fragment/（断片木の整形: Block / Inline / Flex / Grid / Table / 縦書き・LayoutCache）、model/、LayoutTaskPool
├── paint/    描画シーン（scene/: DisplayScene・SceneEmitter・SceneLayer・SceneChunk・PropertyTrees / ScrollTree / TransformTree / MotionFrame / MotionCurve）、
│             走査器（SceneWalker・シーンのたどり SceneTraversal・組み立て ItemComposer）、描く項目の読み口（model/PaintItem・
│             命令の語を読む scene/OpItem）、描画モデル（model/: 鍵と部品の番号 PaintKeys・PaintParts、ClipShape・Transforms ほか）、
│             箱の飾りとグラデーション（BoxDecorations・Gradients）
└── text/     空白の処理（WhiteSpaceProcessing）・折り返しの機会（LineBreaker）、書体（model/FontFace・BitmapFontFace・TextMemo）、
              システム書体（font/: SystemFonts・FontScanner・FontCatalog・OutlineFontFace・LoadedFace・KerningTable）、
              成形（font/: OtShaper・OtLayout・Gsub・GposMarks・ShapedText。model/FontFeatures が CSS の機能を鍵にする）
```

### ライブ DOM と単一所有権
- **Single DOM**: 1 つの `HtmlDocument` を Java のクライアントコード・サーバーの変異・宣言的バインディングの全員が同じ API で変える。
- **オブジェクト同一性**: 対話状態（`:hover` / `:focus` など、`InteractionState`）とスクロール量（`core/layout/model/ScrollState`）は
  ノードのインスタンスがキー。`InteractionState` の実体はビューの表が持ち（`WeakHashMap` は使わない）、文書の節は番号の空間
  （`NodeIds`）の番号で引く表（`NodeIds.NodeSlots`。番号が再利用されると世代で無効になる）、仮想の節は別の表に置く。
- **ノードの鍵**: `getId()` は作者が書いた id だけ（パーサは `gen_N` / `txt_N` を属性へ振らない）。描画・ネットワークで節を指す
  文字列は `HtmlNode.key()`（明示 id、無ければ番号の空間 `NodeIds` の番号から導く `~N`、テキストは `~tN`）。`getNodeById` が両方を解決する。
  読み込み後の番号は文書順（行きがけ順）で固定され（静的領域）、シリアライズで番号ごとクライアントへ運ぶので鍵が揃う。
  読み込み後に増えた節の番号は動的領域で、外れると再利用される。
- **木の形の正本は子の並び（`children`）と `parent` だけ**（M5-1）。子の並び（`ChildList`）は変更のたびに各子の位置
  （`indexInParent()`）を保ち、前後の兄弟・挿入位置を O(1) で引ける。番号の空間 `NodeIds` は番号と世代だけを持ち、木の形を写さない
  （以前の `DocumentArena` はオフヒープの列に木の形・タグ・Bloom を写して二重に同期していた）。描画が作る仮想の節（疑似要素・
  匿名ボックス・マーカー）は親の `children` に載らないので番号を持たない。整合は `NodeIdentityTest`・`ChildListIndexTest` が守る。
- **セレクタの足切り（`SelectorIndex`）**: 節ごとの class のハッシュ・タグ / id / class の Bloom・子孫の Bloom（`:has()` 用の上位集合）。
  名前は辞書に振らず、名前のハッシュから決める（M5-6。以前はプロセス共有の `AtomTable` の番号で、連番の名前で上限に当たった）。
  属性の変化と子の並びへの追加でその場で保つので、番号の有無に依らず切り離された木・仮想の節でも効く。作り直した木との照合の
  一致は `SelectorIndexOracleTest` が守る。
- **`HtmlNode` の分け方**: 節の欄と DOM の API の入口だけを持ち、番号と鍵（`NodeNumbering`）・木の変更と文書順と複製（`TreeOps`）・
  属性の書き込みと便利な操作（`NodeAttributes`）・文字の内容（`NodeText`）・イベント（`NodeEvents`）へ委ねる。
  子の並びから外す子が既に別の親へ結ばれていれば（パーサの adoption agency は新しい親へ足してから古い並びを空にする）、
  並びから抜くだけで、位置・id 索引・番号は新しい親の側のものとして残す。
- **DOM の側の分け方（M5-2）**: `HtmlElement` は Element の API の入口で、`classList` は `HtmlDOMTokenList`、`style` は
  `HtmlCSSStyleDeclaration`、dialog / popover は `TopLayerOps`。パーサ（`core/dom/parser`）は公開の入口 `HtmlParser`、
  1 回の解析の状態と挿入モード `TreeBuilder`、書式要素の一覧と adoption agency `ActiveFormatting`、表の挿入モード
  `TableModes`、字句の判定と文字の整え方 `ParserText`、要素名の集合 `TagSets`。宣言的バインディングは `Bindings`（置換・条件・
  走査）・`ReactiveDomBinder`（状態の値の DOM への同期）・`TemplateDeps`（キー単位の依存）。対話状態は `InteractionState`
  （節ごとの表・hover / active / focus の鎖・Top Layer）・`StateFlags`（節ごとの状態）・`StyleInvalidation`（再スタイルの印と
  無効化）。
- **`getElementById`** は id 索引だけで引く（線形探索のフォールバックは無い）。索引に載るのは明示 id だけ。

### CSS
- 値は `CssSyntax` のコンポーネント値として読み、正規表現で再パースしない。
- カスケードは CSS Cascade 5 の順（重要度 → オリジン → レイヤー → 詳細度 → 出現順）。`@layer`・CSS ネスト・`@container`・
  `@property`・`:has()` を含む。対応範囲の一覧は README の "Supported CSS"。
- 論理プロパティ（CSS Logical 1）は登録表の末尾の本物のプロパティ（M7-3a）。カスケードは論理の宣言を宣言の順のまま作業表
  （`StyleTable` の小さな別配列。物理の宣言との前後を覚える）に重ね、算出の前（`StyleFinalizer`）に要素の確定した
  `writing-mode`・`direction` で物理へ写す（`LogicalProperties`）。算出値は持たず、`getComputedStyle` は要素の向きで物理の名前へ
  読み替える。
- `@scope` の規則は根のセレクタを持ち、カスケードは詳細度の後・出現順の前に主語から根までの近さで比べる（`ScopeProximity` が照合の後に
  当たった規則だけを並べ直す）。`@starting-style` の規則は普段の照合から外し、前のスタイルの無い要素の遷移の始まりを解くときだけ掛ける
  （`StyleSource`）。描画の側が補間するチャネル（不透明度・変形・文字色・背景色）は宣言の表の `.channel` の 1 つの表で決まる（M7-3b）。
- 規則は右端の複合セレクタの id / class / tag で振り分けて照合する（`StyleSheet`）。
- `SelectorMatcher` は子の並びと節の足切りの欄（`SelectorIndex`）を使う: 前の兄弟（`+` / `~`）は子の並びの位置
  （`indexInParent()`）から O(1) で戻り、複合セレクタの tag/id/class は節の `selfBloom` との AND 1 回で棄却、`:has()` は
  子孫 Bloom（`subtreeBloom`）で棄却する。番号の有無に依らず、切り離された木・仮想の節でも同じ経路で照合する。
- セレクタから作る無効化セット（`InvalidationSets`）は `StyleSheet.invalidationSets()` で組み、`InteractionState` に接続して、
  状態・属性・子の増減で汚れた要素と関係する要素だけを再スタイルの対象にする。範囲は規則の主語が必ず持つ特徴
  （`InvalidationTarget`: id・class・属性・タグの 1 つ）で絞った不変の値（`InvalidationScope`）で、子孫は的に合う要素だけ
  （子孫の Bloom で部分木ごと飛ばす）、兄弟は `+` の段の数まで（`~` は後続の全てのうち的に合うもの）を台帳に載せる（M7-4b）。

### テキスト
- **測定の出所は 1 つ。** 送り幅は書体（`FontFace`。記憶は書体が持つ `TextMemo`）、行は `InlineFlow` が組む。描画側は測り直さない。
- `font-family` は既定でシステムの書体（`SystemFonts`、CSS Fonts 4 §5.2 の照合）に解決し、`@font-face` の TTF / OTF / WOFF 1.0 も
  `WebFonts` を通して同じ `OutlineFontFace` の経路で測り描きする。`minecraft:*` などの名前と、読めない形式（WOFF2 ほか）の `@font-face`
  だけが Minecraft のビットマップ書体（`BitmapFontFace`）で描かれる。
- OS の書体の一覧は、全ファイルを純 Java の sfnt の読み手（`core.text.font.sfnt`）で開く走査（`FontScanner`）の結果を
  利用者のキャッシュのフォルダの目録（`FontCatalog`。Windows は `%LOCALAPPDATA%\Bulix`、macOS は `~/Library/Caches/Bulix`、
  それ以外は `$XDG_CACHE_HOME/bulix`）に書き、次の起動ではフォルダの更新時刻が記録と同じなら目録だけを読む（約 25 ms）。
  目録は走査の結果をそのまま写すので、解決の結果は目録の有無で変わらない（`FontCatalogTest`）。
- **縦書きは論理の座標で組む（M8-2）。** レイアウトの断片は組んだ流れの書字方向の論理の軸（x は行の左から、y はブロックの始めから、
  幅はインラインの寸法）で持ち、箱のスタイルは物理のまま `LogicalBox` が論理の辺・寸法で読む（今の書字方向は `LayoutSession` が持ち、
  制約 `ConstraintSpace#writingMode` にも刻む）。座標の写し方が親と違う箱（書字方向の根。`BoxNode#orthogonal`）は `OrthogonalFlow` が親の
  制約から自分の制約を作って自分の書字方向で組み、親の軸の外の断片で包む。描画への出口 `SceneEmitter` が `WritingModeConverter` で
  物理の矩形へ写し、文字の片は書字方向を持って描画へ渡る（`TextRunPainter` が寝かせる字を 90° 回し、正立の字は `vmtx` の縦の送りで
  縦に並べ、ベースラインは `VORG`。測るときも同じ規則で縦の送りを使う）。回転して包む箱・軸を入れ替えたスタイルは無い。
  縦書きで字を正立させ得る行の主なベースラインは中央で、行に揃える位置（em の箱の真ん中）と字を描くベースライン（アルファベット）を
  分けて持つ。ベースラインの規則は `Baselines` の 1 か所で、断片は組（最初・最後・種類。持たなければ揃える側が文脈の縁から合成する）を
  持ち、行の片は文字の並びの上端・高さ・字を描くベースライン・字の下を記録して、描画とはみ出しの計算はそれを読むだけ（M8-6 ④）。書字方向の違うサブグリッドは親の軸を自分の書字方向の同じ物理の向きの軸として共有し
  （`GridSubgrid#map`）、アンカー位置指定は包含ブロックの論理の枠で計算する（物理の名前の入力は `AnchorLogical` が写す。M8-2b）。

---

## 4. クライアント（`client/`）

### セッション状態の単一集約（`SessionContext`）
以前 10 クラス以上に分散していたセッション ID キーの static マップ（hover・drag・focus・input・scheduler など）は、
すべて 1 つの `SessionContext` インスタンスのフィールドになった。
- **`ClientWebManager`**: セッションの登録簿（取得・作成・破棄・描画キュー）だけを持つ。
- **`HudBindings`**: HUD テンプレートと追跡表示の結び（`HudTemplateConfig`・`TrackerEntry`）をセッションに付け、サーバーへの購読の送り直しを要求する（描画の `WebHudRenderer` が受け取って送る）。
- **`SessionContext.close()`**: タイマー・アニメーション・キャンバス・購読を 1 箇所で破棄する。
- **`ServerSync`**（`SessionContext#sync()`）: Minecraft のサーバーとの同期（文書の所有・ヘッドレス・受けた木の要約・同期要求の間隔・画面の大きさ）と、届いた木と変異の適用。
- **`InteractionState`**: フォーカス・ホバー・アクティブなノードの唯一の保持者。

### 入力経路の一本化（`SessionInput`）と画面の基底
GUI 画面（`AbstractEnderScreen` / `AbstractEnderContainerScreen`。共通部分は `EnderScreenDelegate`〔結び・テキスト欄・DOM の口〕と役割の部品 `ScreenKeyboard`〔Minecraft の作法のキーの既定動作〕・`ScreenPointer`〔押下・ドラッグ・解放・ホイール〕、`EnderScreenHost`）と
ワールド内 UI（ブロック面・手持ちアイテム・HUD）は、同じ `SessionInput` を通る。
- 各ホストは「ホスト固有の座標 → Web 空間の (x, y)」の変換だけを受け持つ。
- ヒットテスト、`pointerdown` / `mousedown`、解放時の `click` 合成、打鍵（`beforeinput` → 編集 → `input` / `change`）、
  ホイール、サーバーへの転送（互換モードは `WebActionC2SPacket`、Headless State は `UiActionC2SPacket`）はすべてここを通る。

### 宣言的バインディング
画面の状態の `{{key}}`、`data-model` / `data-bind` / `data-if` / `data-show` / `data-for` / `data-class` / `data-i18n` の評価はエンジンの
公開の状態 `View#state()`（中は `core/dom/Bindings`・`ReactiveDomBinder`）で行う。MOD の `ReactiveStateStore`（Headless State の状態もここに入る）は
値を持ってセッションのビューの `View#state()` へ渡す。`data-for` の行は鍵（`data-row-key` か添字）で既存ノードを再利用する。
MOD に固有の宣言（`data-channel` のある `data-bind`・仮想リストの `data-list`・HUD と追跡表示の `data-hud` / `data-tracker`・テンプレート変数
`{{@…}}`）は、MOD の `dom` パッケージ（`Declarations`・`VirtualList`・`HudTemplate`・`TemplateVariables`）が公開の DOM で解き、セッションの
`SessionBindings` が文書を結んだときと `MutationObserver` で足された節を読む。値は `ClientPubSubManager` と `ClientLocalEnvProvider` が出す（M6f-7D）。

### 描画（`client/renderer`）
MOD の面（GUI・コンテナ・HUD・ビルボード・ブロック・ホログラム・アイテム・地図）は、`SurfaceRenderer` を入口に
`MinecraftHostSurface` だけが描く（M3a で旧レンダラ `DisplayItemDrawer`・`WebSdfShader`・`LayerCompositor` ほかを撤去した）。
1 フレームは「論理の側を 1 回 → 描画」（M4-6b）: 描画が始まる前（`RenderFrameEvent.Pre`）に `ClientWebManager#beginFrame` がテンプレート変数を使う
セッションの変数を更新して描画キューを消化し（HUD のデータと大きさは `WebHudRenderer#onFrameStart` がその前に写す）、画面は描く前に自分の論理
（状態の DOM への写し・同期の確認・ホバー）を済ませる。描画のコード（`client/renderer`）はビューの不変のフレームの値を読むだけで、セッションの
論理を走らせない（`ArchitectureHealthTest#modDrawCodeDoesNotRunSessionLogic`）。
`SceneEmitter`（`:core`）が作った不変の `DisplayScene` を走査器 `SceneWalker` が描く順にたどって得た項目を、Minecraft の GL コンテキストとテクスチャを共有する見えないコンテキストの
`GpuRenderBackend`（コアの GPU 描画。スタンドアロンと同じコード。ホストの GL のコンテキストと共有する面は `LwjglGl.sharedWith`）で面のテクスチャへ描き、1 枚の板として貼る。
角丸・グラデーション・影・フィルター・クリップ・文字はすべてコアが描く。

Minecraft だけが描ける中身は、エンジンの公開の拡張の口で渡す（M6f-7F）: `<mc-scene>`・`<mc-entity>` は要素の描き手（`ElementRenderer`）、
`item:`・`player:` の画像は画像の口（`ImageSource`）、Minecraft の書体の文字は書体の口（`HostFont`。`McHostFont`）。描き手はビューが描く途中に呼ばれ、
`McDrawing` が Minecraft の GL の文脈へ切り替えて項目ごとのテクスチャ（FBO）へ描き、描き終わりの同期（`GLsync`）を添えて返す（エンジンが待つ）。
コアは背景・枠線・クリップ・不透明度・重なりの順を自分で描き、その中身の矩形にテクスチャを貼るので、後から重ねる形と違ってポップアップがアイテムを
正しく隠す。資源パック・`http(s)` の画像と SVG は、ビューごとの画像の口（`McImages`。`View.Builder#images`）がファイルの中身（`EncodedImage`。
復号と SVG のラスタライズはエンジン）か復号した画素（`SurfaceImage`）で答え、遠くの画像が届いたら待っていたビューだけに `invalidate().images()` で知らせる。
流体・効果のアイコンは `fluid:`・`effect:` の画像のスキーム（`McContent`。流体の敷き詰めは CSS の `background-repeat`）。動画・キャンバスの画素は
`MinecraftMediaBridge`（M6f-7G-2・3 で公開の口へ移す）が渡す（M6f-7G-1）。
セッションの論理（DOM・タイマー・入力の振り分け・組み立て）は、セッションごとの直列の仕事の列 `LogicLoop` を共有のワーカー（`ClientLogicThreads`。`enderframe-logic-N` 2 本）で動かし、論理の側の 1 フレーム（`SessionContext#tick`）が確定した `SessionFrame` だけを Minecraft の描画スレッドが描く。サーバーから届く変更・入力・テンプレート変数は論理のスレッドへ仕事として入れ、すぐ答えが要る問い（クリックの当たり・キーを使ったか）は確定したフレームから答える。論理の側から Minecraft に触る仕事（パケット・音・画面・クリップボード・利用者の受け皿）は `ClientLogicThreads#toGame`・`#fromGame` で Minecraft のスレッドへ戻し、Minecraft の書体の測りは Minecraft のスレッドで写した送り幅の表（`McGlyphAdvances`）を足す（M3f-9b）。
編集中の欄のキャレットは論理の側の `SessionOverlay` が確定のときに、スタンドアロンと同じ計算（`TextFieldOverlay`）で組み、確定したフレーム（`SessionFrame#overlay`）に添える。MOD のゴーストの品物（要素の `data-ghost-item`）も同じ重ね描きの下の段に描く（`GhostItems` が MutationObserver で要素を覚える。M9-3B ② でエンジンの箱の描画から移した）。
`title` のツールチップ（`SurfaceTooltip`）と遠距離の 1 色の塗りだけは、ホストの飾りとして板の上に Minecraft の描画で重ねる。

---

## 5. 描画パイプライン（`common/V3Frame`）

スタイル解決から描画要素の生成までは `V3Frame` の 1 箇所で組み立てる（M5。経路は 1 本。旧 `RenderPipeline` / `LayoutBox` の経路は
2026-11-26 の M2c-3 で削除した。計画書 [ENGINE_REARCHITECTURE_PLAN.md](plan/ENGINE_REARCHITECTURE_PLAN.md) §3.2）。

```mermaid
flowchart TD
    DOM["ライブ DOM (HtmlDocument)"] --> Ledger["変更台帳 (ChangeLedger。フレームの頭で凍結)"]
    Ledger --> BoxTree["箱の木 (BoxTreeCompiler → BoxNode。スタイルは StyleSource)"]
    BoxTree --> Layout["断片木 (FragmentLayout → LayoutFragment。記憶は LayoutCache)"]
    Layout --> Scene["描画シーン (SceneEmitter → DisplayScene。親相対・property tree の PropertyTrees)"]
    Scene --> Walker["走査器 (SceneWalker。シーンを描く順にたどり、層の描画命令 DrawOps〔詰めた列〕に位置・クリップ・親の錨を足して描く。M3b-4.24b で一時アダプタを削除)"]
    Walker --> Drawer["バックエンド (CPU / GL / Vulkan / Minecraft)"]
```

### 増分
- **入口は変更台帳 1 本**: DOM・状態・スクロール・環境の変化は `ChangeLedger` に記録され、フレームの頭で凍結する。
  箱の木は台帳が触れた節とその範囲だけを作り直し、それ以外は前回の `BoxNode` を共有する。
- **レイアウトの記憶**: 前回の断片木そのもの。鍵は `(BoxNode ==, ConstraintSpace の値等価)` だけ（計画書 §2.3）。
- **全体の作り直し**: `markInvalidation(RELAYOUT)` は前回の木と記憶を捨てる（書体の登録の変化など、台帳に載らない変化）。
- **スクロール量だけの変化**: スクロールコンテナの中身を 1 つの節にまとめてあるので、表示リストを作らずに節を動かす。
- 正しさは「最初から作った結果と同じ」で固定する（`FrameOracle`・`IncrementalOracleTest`・`IncrementalVsFullTest`・
  `ServerClientLayoutParityTest`）。

---

## 6. 設計原則（崩さない不変条件）

- **測定の出所は 1 つ。** テキストの幅は書体、ベースライン・折り返しはレイアウト（`InlineFlow`）が決め、描画はそれをそのまま描く。
- **幾何は float、丸めは描画の 1 箇所。**
- **プロパティの知識は 1 箇所**（宣言の表 `core/src/cssgen` の `PropertySpecs`。登録表・定数・型付きスタイル群・公開の型付き API はビルドが生成し、`PropertyRegistry` が引く口になる。M7-1）。
- **DOM と箱は別物**（レイアウトの入力はボックスツリー）。
- **描画順は木で決める**（CSS 2.2 付録 E のスタッキングコンテキスト）。描画とヒットテスト（`SceneHitTest`。`DisplayScene` を描画順の逆にたどる）は同じ順序を使う。
- **差は台帳に書く。** COVERAGE.md の §5・コードの `LIMITATION`・README の "Not supported" の 3 点セット。
- **同じ処理の 2 つめの入口を作らない。** 入口が使いにくければ入口のほうを直す。

---

## 7. 管理指標とアーキテクチャの番人（ラチェット）

コードの肥大化と責務の重複の再発を防ぐため、次の指標を機械的に検査し、上限を超えたらビルドを落とす。`:core` の側は
[`StructurePlanRatchetTest`](../core/src/test/java/io/github/bulixengine/core/StructurePlanRatchetTest.java)（M2・M4・M5・M7・M8・DOM 直書き・R6・入力の合成の置き場・消した型の名前が文書に残らないこと）、
MOD の側は [`ArchitectureTest`](../mod/src/test/java/com/nishiyu/enderframelib/core/ArchitectureTest.java)（M1・M3・M6・M1 拡張と、MOD の中の M2・M4・M5・M7。M6 の他は上限 0）が数える。上限は下げる方向にだけ動かす（[CONTRIBUTING.md](../CONTRIBUTING.md)）。

| 指標 | 検査対象 | 上限 |
|:---|:---|:---:|
| **M1** | セッション ID をキーにした static な状態を持つクラス | 1（`ClientWebManager` の登録簿） |
| **M2** | フォーカス状態の持ち場 | 1（`InteractionState`） |
| **M3** | `ClientWebManager` の public static メソッド | 8 |
| **M4** | テンプレート・バインディング（`{{…}}` / `data-*`）を解釈するクラス（MOD の `client`） | 0（画面の状態は `View#state()`、MOD の宣言は `dom` パッケージ） |
| **M5** | スタイル → ボックス → レイアウト → ディスプレイリストを組み立てる場所 | 1（`V3Frame`） |
| **M6** | 入力をイベントに変える経路 | 1（`SessionInput`） |
| **M7** | 2 つ以上のパッケージから参照される入れ子型（`api` は除く） | 0（トップレベルへ出す） |
| **M8** | CSS の値を文字列で分割する自前の関数 | 8（新しく書かない。`CssSyntax` を使う） |
| **M1拡張** | シングルトンの static フィールドに持つ画面・セッション単位のコールバック | 0 |
| **M1拡張** | コマンド定義クラス内のサーバー状態コレクション | 0 |
| **DOM直書き** | `node/`・パーサ・直列化以外の、知らせを出さない属性の書き込み（構築の口 `NodeBuild.putAttribute` / `deleteAttribute`。M5-3b で節のメソッドから役割の型へ出した）。節の欄そのものは `core.dom.node` の外から見えない（M5-4 ①） | 0 |
| **R6** | シーン・表示リスト生成の一群（`SceneEmitter`・`BoxItemPainter` ほか）の `Pattern.compile` の数（型付き値と `CssSyntax` を使う） | 0 |

エンジン（`:core` 系）の構造の番人の本体は `ArchitectureHealthTest`（`core/src/test`）で、クラスの行数（新規 ≤ 600 行・1,000 行超を作らない）・
可変の static・パッケージの循環・`:core` の純度（LWJGL・JNA・外部プロセスを持たない）・描画が DOM を読まないこと・消した型と経路が戻らないこと
（`legacy*StaysGone` ほか）を見る（計画書 §2.4・§5）。上の M1〜M8 は MOD の時代から持ち越した指標。

MOD の構造の番人は `ModHealthRatchetTest`（クラスの行数・プロセスに 1 つの状態・同梱のネイティブ・MOD の消した型・描画の口・
MOD が使う :core の内部の型の台帳 `mod-internal-imports.txt`）。MOD の `ArchitectureTest` は指標の外にも、次を検査している。

- `client/` が `server/` を参照しない（両側で使う型は `network/` か `common/` に置く）。
- MOD のパッケージに循環が無い（M4-6a）。クライアントは `client`（セッション・入力・HUD の結び・書体）→ `client/renderer/surface` →
  `client/renderer`（面の描画・`Surfaces`）→ `client/gui`（画面・世界に貼った面へのマウスの入力 `WorldSurfaceInput`）→ `client/gui/desktop` →
  `client/boot`（`EnderFrameClientInit`）の一方向。`network` は `server` を知らず（サーバーの受け手は MOD の入口が登録に渡す）、
  `server/state` → `server` の一方向。サーバー側の部品とゲーム内のブロック・アイテムは `server` → `server/display`（制御棒のメニュー・
  浮かぶ画面・サイトのセッション）→ `content`（ブロックとアイテムの型と登録）の一方向。`server` はブロックとアイテムを ID（`ContentIds`）で引き、
  空アイテムのサイトの読み書きは `server/display/BlankDisplaySite`、コマンドでホログラムを消したことは `HologramRegistry#onCommandRemoval`
  に登録した側（浮かぶ画面の保存）へ知らせる。
- `api/` が実装パッケージを参照しない（MOD は `ApiBoundaryTest`、`:core` は `CoreApiBoundaryTest`）。
- テストのパッケージが本体のパッケージに対応する（WPT の移植ハーネスを除く）。
- サーバーのセッション属性を並行マップで持たない（`WebSession` のフィールドに集約）、`EnderFrameScriptingBridge` が
  グローバルな登録簿を持たない、差分の送り方が `dom_mutations` の 1 系統である。

## 面（Surface）の描画経路

セッションを面に描くホスト（画面・コンテナ画面・HUD・ビルボード・ブロック・ホログラム・アイテム・地図）は、
姿勢（`PoseStack`）だけを作って `SurfaceRenderer.draw` を呼ぶ。同期の確認・空の判定・ホバーの取得・描画パスの
組み立ては `SurfaceRenderer` の 1 か所にあり、`PaintRequest` はその内部の値になった。描くのはセッションのフレームの値
（`EngineView#renderFrame`。シーン・平行移動・重ね描き・除く節）で、ホストは表示項目の列を渡さない。描き方（ライト・描く部品・
除く節〔HUD は `data-mount-entity` の要素を描かない〕・奥行き・音・遠距離の塗り）は `SurfaceStyle` に集まり、場所ごとの既定（`gui` / `hud` / `billboard` / `world` / `item` / `overlay`）
から `with*` で 1 項目ずつ変える。世界に出す登録口は `client/renderer/Surfaces`（`block` / `item` / `map` / `hologram`）の 1 つ。