# EnderFrameLib エンジン再設計計画（Engine v3.5）

**更新日 2026-12-17**　対象は `:core`・`:core-gl`・`:core-vulkan`・`:core-desktop`・`:core-lwjgl`・`:mod`。Bulix v2.0.0 GA までを扱う。

[現在地](#status) ｜ [配置・描画の監査](#audit) ｜ [性能監査](#performance-audit) ｜ [構造の再監査](#structure-audit) ｜ [設計契約](#contracts) ｜ [実装順](#roadmap) ｜ [修正設計](#fixes) ｜ [検証](#gates) ｜ [実測値](#measurements) ｜ [低性能 PC の目標](#targets) ｜ [運用](#rules) ｜ [資料](#references)

<a id="status"></a>

## 0. 現在地

**目標は低性能 PC でも入力やスクロールが滑らかに続き、同じ表示結果・同じ操作の条件で Chrome を上回ること。** 平均時間に加え、遅いフレーム、入力から表示までの遅延、長時間動作時のメモリを追う。

**次は [M9-4](#m9-4) の ③・④（複合値の補間の型と `@starting-style`・`currentcolor`）**、その次に文書の全体のスクロール [M8-23](#m8-23)（2026-12-17 に見本で見つけて表の 25 番に足した）。直前に M9-4 ①② で、補間の 2 つの持ち手（論理の側の `StyleAnimator` と描画の側の `StyleMotion`・`MotionCurve`）の規則を 1 つにした: 遷移の始動判定を `TransitionStarts`（`core.css`）の 1 か所にし（`transition` のカンマ列をプロパティごとの組 `TransitionTiming` に読み、合わせた長さ〈長さ＋遅れ〉が正なら始める。CSS Transitions 1 §3）、描画の側の曲線はチャネルごとの遷移（`MotionCurve.Track`。開始時刻・長さ・負を許す遅れ・時間関数）を持つ。色は両側とも事前乗算の sRGB で混ぜる（`ColorParser#mixSrgb`）。キーフレームは同じプロパティの遷移に勝つ。文字は色を継いだ最も近い遷移・キーフレームの箱の曲線を引き（以前は自分の文字も子の要素の文字も始めから目標の色）、CSSOM も同じ規則で継ぐ。論理の側は疑似要素ごとの表を持ち、`::before` の `width` なども動く。`BoxAnimation` の文字列の `transition` の読みと凍結した例外 `SHORTHAND_TRANSITION_CACHE` は消した（2026-12-17。描画の `css-parse` 14 → 5・`css-helper` 9 → 4。§3.2 の例外 2 → 1）。その前に M9-4 ⑥ で、当たり判定を描いた時刻の変形で答えるようにした: `RenderFrame#at` が描く時刻と一緒に変形の木の時刻も替え（`SceneSource#at`・`TransformTree#at`。動いている値が無ければ同じ値）、描くホスト（`StandaloneHost`・MOD の `SurfaceRenderer`）が描いた値をビューへ知らせる（`EngineView#noteDrawn`。ビューに 1 つの `volatile` の参照）。論理の側の当たり判定は、描いた値が今のシーン・スクロールの木・利用者の平行移動のままならその木で当て、カーソル・窓の問い・論理が塞がっている間の答えは描いた値から出す（2026-12-17。以前は描画だけを 250 ms 進めると画素は x=50..100、当たりとカーソルは x=0..50 のままだった。§1.8 の P1 を解消）。その前に M9-4 ⑤ で `transform` を関数ごとに補間した: 遷移の両端とキーフレームの各段を `TransformList` のまま持ち（遷移は不変の値 `TransformValue`、キーフレームは 4 つのプロパティごとの段の表 `AnimationSpec.TransformTrack`。段は `KeyframeTransforms` が宣言の無い段を飛ばし、0%・100% の欠けを要素の値で埋めて作る）、`vw`・`em`・`rem`・割合を要素の字の大きさ・ビューポート・箱の大きさで解いてから、関数の並びが合えば関数ごとに、合わない所から先は行列を分解して補間する（`TransformMix`。CSS Transforms 1 §9・§11、Chrome の 2D の分解）。描画・当たり判定・CSSOM の境界の矩形と `getComputedStyle` は同じ曲線（`MotionCurve`）を読む。6 つの数へ潰す `BoxAnimation#parseKeyframeTransform`・`Transforms#compose(String…)` は消した（2026-12-17。§1.8 の P1 を解消）。その前に、（[M9-3B](#m9-3b) ② の残りは M9-4 と同時に外す型のほかは、別の生まれの画像で `image-orientation: none` を無視する規則だけ。エンジンが画像の生まれ〈文書と同じ出所か〉を持たないので、生まれを持つ段で足す）SVG の `<image>` 要素を描くようにした: 写しが `href`（無ければ `xlink:href`）の画像をマスクの層の画像と同じ表で引き（`SvgSnapshot`。届けば写し直す）、描き手の委譲 `SvgImageElement` が `x`・`y`・`width`・`height` のビューポートに `preserveAspectRatio` で写して切る。`width`・`height` の `auto` は固有の大きさと比から CSS Images 3 §5.2 の既定の大きさで決め、ラスタの画像は `image-orientation`（継ぐ）でファイルの向きを直してから大きさを読む。画像としての SVG は固有の比の箱に描いてから写す。外接の箱（`SvgBounds`）もビューポート（2026-12-17。WPT 段 1 +3・後退 0）。見本のデモ `runSvgImage` を作り、その中で見つけた DOM の口の属性の名前の大文字（`setAttribute("preserveAspectRatio")` が効かない）を小文字にそろえた。その前に、画像の層の敷き詰めを 1 項目にした: 背景・マスクの画像の層と枠画像の区画は、項目が格子（`paint.model.Tiling`。グラデーションの層から独立の型にした）を持ち、CPU（`ImageOp`・`TileFold`）と GPU（シェーダーの op 7）が画素の位置を最初のタイルへ畳んで標本を取る。以前は隙間なく並ぶ軸を塊に、`space` は 1 枚ずつの項目にし、1 層 400 項目で打ち切って小さな画像を敷いた大きな箱の下が抜けた（2026-12-17。`ImageRepeat`・`RepeatedImages`・400 の上限を消した。WPT 段 1 +1・後退 0）。その前に、SVG の要素のマスクの層を層ごとに重ねた: `mask` の短縮形を文書の宣言と同じ展開器で開き（`MaskShorthand`）、`mask-image` の層を下から `mask-composite` の演算で 1 枚の覆いにし（`SvgMaskLayers`）、文書の外の画像の層（SVG の文書とラスタの画素）は inline の SVG の写しが箱の組み立てでビューの画像の読み方から 1 度だけ引いて持つ（`SvgSnapshot.Image`。同一性は署名に入り、届けば写し直す）。画像は `mask-origin` の箱（CSS の箱を持たない要素の対応 `LayerBoxes#svgAt`）を配置領域に `mask-size`・`mask-position`・`mask-repeat` で敷き、`mask-clip` の箱で切る。タイルの大きさと格子は HTML の箱の層と同じ 1 か所（`LayerSizes.Size#tile`・`LayerRepeats#axis`。`BoxDecorations` から移した）で決める。層が 1 つだけで解けなければマスクしない（Chrome・Firefox）。隠した別の `<svg>` の `<mask>`・勾配・`<symbol>` を引く（`SvgOutsideRefs`。引いた id を参照の表 `PaintReferences` に載せ、引いた要素が変われば写し直す）。SVG 2 の幾何のプロパティ（`x`・`width`・`r`・`d` ほか）を CSS の宣言から読む（`SvgShapes`）。CSS の箱の `mask-origin`・`mask-clip` の `fill-box` は `content-box` にした（2026-12-16。WPT 段 1 +13・後退 0）。続けて、その段で残した 2 つの制約を外した: SVG の要素のマスクの勾配の層を、`paint` が渡す口 `GradientPainter`（`Gradients::tile`。`Gradients` は `paint.model` へ移し、画素ごとの式は `ShaderGradient` に 1 か所）で HTML の層と同じく塗る。HTML の要素が参照する `<mask>` の写しが中の要素の文書の外の画像を引き、部分木の外から引いた要素の変化と画像の到着でも作り直す（`PaintReferences`）。背景・マスクのグラデーションの層は全てのタイルを 1 つの命令にした: 命令が敷き詰めの格子（`ShaderGradient.Tiling`）を持ち、CPU（`GradientRamp#colorAtPoint`）と GPU のシェーダーが画素の位置を最初のタイルへ畳み、継ぎ目・隙間の境の画素は同じ式で両側の色を被覆率で混ぜ、`space` の隙間は塗らない（2026-12-16。以前はタイルごとに 1 項目で、1 層 400 タイルより先を描かなかった。WPT 増減 0。ゴールデンは項目の数が変わり更新）。SVG の要素の `transform-origin`（提示属性は単位の無い数を px として読む）・`transform-box`（`view-box`・`fill-box`・`stroke-box`。CSS の箱の無い要素で `content-box` を `fill-box`、`border-box` を `stroke-box` に読む）・移動の割合・個別の変形プロパティ（`translate`・`rotate`・`scale`）を読む: `SvgRenderer` と `SvgClipPaths` の変換を `SvgTransforms#of` の 1 つの入口にし、CSS Transforms 2 §9 の順で原点のまわりに掛ける。`viewBox` の無い入れ子の `<svg>` もビューポート（割合の基準）を作る（2026-12-16。WPT 段 1 +75・後退 0）。SVG の要素に掛けた `clip-path` と `mask` を描く: 基本図形は参照の箱（`fill-box`・`stroke-box`・`view-box`。`SvgBounds`）のパスで切り、`url(#id)` の `<clipPath>`・`<mask>` は要素を層に描いて覆いの画素を掛ける（`SvgEffects`。`<clipPath>` と子の `clip-path`・`<use>`・文字・輪を閉じる参照を無いものとする）。変換は SVG の属性の字句と CSS の `transform`（`style`・規則）を分けて読む（`SvgTransforms`。2026-12-16。WPT 段 1 +103・後退 0）。`clip-path` の CSS Shapes 2 の `shape()` を読んで切る: 命令の列（`move`・`line`・`hline`・`vline`・`curve`・`smooth`・`arc`・`close`。制御点の `from start|end|origin`）を算出値で 1 度だけ読み（`ShapeCommands`）、描画が基準の箱の寸法で `path()` と同じ辺の列に解く（2026-12-16。WPT 段 1 +11。以前は読まず、参照の `url(#clip)` も切らない偶然の一致で合っていた 4 本も戻った）。画像のファイルの向き（EXIF の `Orientation`）を読み、`image-orientation`（`from-image | none`）を足した: 読み手は保存の画素と寸法に向きを添えて返し、レイアウト（`ReplacedFlow`）と背景の層（`LayerImages`）と枠画像が要素の `image-orientation` で幅と高さを入れ替え、描画器が画素を直して使い回す（`OrientedImages`。`none` の項目だけ `StoredOrientation` の印で保存の向きのまま。2026-12-16。WPT 段 1 +12・構文 +16）。`object-position` の中身は背景の画像と同じく画素に寄せて貼る（`ObjectFit#place`。以前は項目の箱だけが整数で、中身を端数の位置に貼って境の行が混ざった。同日。+6）。根の要素の背景の画像（body から伝えた背景を含む）をキャンバスの全面に、根の要素の箱を基準に敷くようにした（CSS Backgrounds 3 §2.11.1。以前は色だけを伝え、画像は持ち主の箱の中に持ち主の箱を基準に描いた。根の要素が合成の効果を持てば根のグループの中に描く。2026-12-16。WPT 段 1 +17・後退 0）。MOD の `data-ghost-item`（レシピビューアから落とした品物の見本）はエンジンの箱の描画から MOD の重ね描きへ移した: MOD の `GhostItems` が文書の `MutationObserver` で属性を持つ要素を覚え、`SessionOverlay` が確定のたびにその要素だけをシーンから引いて、枠の箱の中央に `item:` の画像を描く（2026-12-16。描画の `css-parse` は `BoxAnimation` の 14 件だけ）。`clip-path: url(#id)`・`mask-image: url(#id)` は文書の中の `<clipPath>`・`<mask>` を箱の組み立てが写し（`SvgReference`。参照先の部分木の変化と `id` の入れ替わりで引く要素を作り直す `PaintReferences`）、`<clipPath>` は子の形の和集合の多角形で切り、`<mask>` は領域に描いた画素の 1 項目で透かす。何も描かないマスクの層（`<mask>` でない参照・読めない画像）は透明な黒として箱を描かない。`<svg height="0">` の 0 を有効な寸法にした（2026-12-16。WPT 段 1 +27・偶然の一致の外れ 4）。置換要素の SVG（文書の中の `<svg>` と画像としての SVG）は欠けた固有の寸法を 300×150 や `viewBox` の数で埋めず、CSS Images 3 §5.2 の既定の大きさの決め方で補い、比だけなら包含ブロックの幅に広がる（2026-12-16。WPT 段 1 +14）。96 辺を超える `clip-path` の多角形・パスは辺を間引かず、CPU がラスタの覆い率で切り、GPU はその層を CPU の層で描く（2026-12-16。以前は 96 本に収めるため形を変えた）。`background-clip:text` は箱を重ねの文脈にせず、箱自身の背景の項目だけを子孫の文字の形で切る層にした（2026-12-16。WPT 段 1 +4）。画像としての SVG の文書は箱の組み立てがビューの画像の読み手から 1 度だけ引いて箱へ写し、`<img>`・`<video>` の中身は内容の箱に、背景と枠は既定の箱と同じ描き方にした（2026-12-16。WPT 段 1 +275）。`mask-composite` を層ごとの演算で重ね（同日。+4）、背景・マスクの層と `<img>` の SVG の固有の大きさを幅・高さ・比で持って CSS Images 3 §5.3 の既定の大きさで決める（同日。+112）。エンジン独自の属性 `<img data-hit-alpha>`（画像の透明な画素で当たりを下へ通す）は使い手が無く、決定 CH に照らして撤去した（同日。要るなら MOD の側から Java の API として足す）。描画で値の字句を読み直す所は補間の `BoxAnimation`（M9-4）だけになり、DPR の変化は文書を組み直さず、候補を DPR で選ぶ画像だけを解き直す（2026-12-15）。2026-12-15 の再監査（[§1.8](#structure-audit)）の P0 の 2 件は [M9-3D](#m9-3d) で、ほかの段に依らない公開の面の欠陥 4 件（DPR の伝播・動画の寿命と起床・文字の切り捨てと DOM API の深さ・夜間の WPT 全件）は [M6a-6](#m6a-6) で直した。M9-4 の後は [M8-21](#m8-21) → [M6g-1](#m6g-1) → [M8-22](#m8-22) → WPT の段。MOD の側の [M6a-4](#m6a-4)（Bulix への改名）は多くのファイルに触れるので、段の途中に挟まない。完了した段の内訳・結果・試験は各節の到達点にある。ruby の後退 3 本の原因は [M8-20](#m8-20)。

| 項目 | 2026-12-17 時点 |
| --- | --- |
| 実装済み | M0〜M2c、M3a〜d・f・g、M4・M5、M7-1〜7、M8-1〜14、M9-1、M9-2 ①・A・B・H・C・D・I・E・F・J・G、M9-2K、M9-3A・C・D、M6a-0〜3・6、M6g-0。M6 の完了分は §3.0。M9-4 のうち ⑤（`transform` の関数ごとの補間）と ⑥（描いた時刻で当てる）は完了。M9-3B のうち文字指定の型付き化と ①（背景・マスクの層・枠画像の並べ方）は完了、② はグラデーション・枠画像の辺・`object-position`・影・角丸・線種と色の語・多段勾配の命令・`title`・ホストの中身の型（`events` の撤去）・画像の候補の 1 か所・描画の字句の読み直し（属性の数と色・画素と切り出しの中身の型・URL の種類）・DPR の局所の組み直し・画像としての SVG の文書の 1 か所（`ViewImages`）と置換要素の内容の箱・`poster`・`mask-composite`・SVG の固有の大きさ・`background-clip:text`・96 辺を超える `clip-path` のラスタマスク・置換要素の SVG の固有の寸法・文書の中の `<clipPath>`・`<mask>` の参照・MOD の `data-ghost-item` の移設・キャンバスの背景の画像・`object-position` の画素の寄せ・画像のファイルの向き（`image-orientation`）・`clip-path` の `shape()`・SVG の要素の `clip-path`・`mask`・CSS の `transform`・`transform-origin`・`transform-box`・グラデーションの敷き詰めの 1 命令・SVG の要素のマスクの層（文書の外の画像・位置・大きさ・繰り返し・箱・読み方・合成）・部分木の外の参照・幾何のプロパティ・画像の層の敷き詰めの 1 項目・SVG の `<image>` まで |
| 監査対象 | `4ae2a43d`。配置・重なり・保持の問題は §1.1、性能と追加の仕様違反は §1.6。計測の手順と再現用の負荷は M6g-0 で固定。§1.1 の P0 のうち配置の消失（M8-10）と Top Layer の順序・昇格（M9-2A）、§1.6 の GPU 作業層（M9-2H）、Grid の dense・空の auto-fit（M8-11）、兄弟の `:has()`（M7-7）、前回断片の照合（M8-12）、大量の OOF の振り分け（M9-2B）、インライン・原子・sticky の祖先の効果と深い OOF の描画順（M9-2C）、描画・当たり判定・ホイールの順と切り抜きの共有（M9-2D）、背景効果のある差分描画の全面化（M9-2I）、§1.1 の P1 のうち保持の拒否の持ち越し（M9-2E）、スクロール専用の保持の経路（M9-2F）、§1.6 の P1 のうち資源の予算（M9-2J）を解消 |
| 直近の WPT | 段 1 は **10,923 / 21,018**、段 2 は **1,070 / 3,414**（M9-4 ①② で段 1 +1〈css-transforms `individual-transform-combine`。JS の要る `background-color-animation-half-opaque` も事前乗算の混色で合った〉・後退 0。M9-3B ② の SVG の `<image>` で段 1 +3〈css-images `svg-image-orientation`・`-none`・`-aspect-ratio`〉・後退 0。その前の画像の層の敷き詰めで +1〈css-backgrounds `background-size-near-zero-png`〉。段ごとの増減・偶然の一致の外れ・`<script>` の印の変化は §4.3）。構文・算出値は 6,493 / 10,637。個別の後退と検証範囲は §4。段 1 の数える不合格の 79% は実装済みの機能の不整合で、系統を M8-15〜20・M7-8・M9-3B に割り当てた（§1.7） |
| 再監査（2026-12-15・`0f71a918`） | 確定した `RenderFrame` が DOM の変更で変わる、ID だけの変更で古い ID が残る、`getBoundingClientRect` が変更前の値を返す、flex・grid・表の増分が子の総数に比例する、ほか計 11 件（§1.8）。実測した分は再現の条件と値を表に残した。担当は M9-3D・M6a-6・M9-3B・M9-4・M8-21・M8-22。P0 の 2 件（M9-3D）と M6a-6 の 4 件（DPR・動画の寿命・DOM API の深さ・文字の切り捨て〈§1.6〉）と画像の候補（M9-3B）は解消 |
| 性能の現在地 | §1.6 の実測した P0 は全て解消（GPU 作業層は M9-2H、Grid の dense は M8-11、兄弟セレクタは M7-7、前回断片の照合は M8-12、大量の OOF の振り分けは M9-2B、背景効果のある差分描画の全面化は M9-2I）。全体の文字サイズ変更は M8-13 で Chrome 比の cpu 0.37〜0.77・styleLayout 0.45〜1.07。残る P1 は Chrome 比の draw（M9-2K で内訳を削った。残る静止のアニメーションの GL と font-size の GL は毎フレームの項目の走査という同じ根で、スパイクで決める）（静止時の起床は M6a-1、資源の予算は M9-2J で解消）。局所操作の styleLayout は M8-14 で解き直す要素の数が全ての場面で Chrome と同じになり、幅の変更は 0.48〜0.83（varied-list を除く）。残る hover の 19〜21 倍（2 要素あたりの解き方の費用）と varied-list の幅の変更の 2.12 倍（行の前処理のやり直し）は M9-5。低性能実機での Chrome 比は未確定。測定範囲は §4.5、暫定目標は §4.6 |
| 配布 | 名称 Bulix、公開型 `BulixEngine`、groupId とパッケージ `io.github.bulixengine`（Central Portal 検証済み）。成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}`。開発枝 `dev` から配布枝 `main` を生成。改名は M6a-4、別リポジトリ `bulixengine/bulix` への切り出しは M6a-5（決定 DL） |
| 配布時の依存 | Windows・Wayland の単体と MOD は LWJGL・JNA・同梱ネイティブへの依存をゼロに保つ。X11・macOS の窓は `:core-lwjgl` に隔離 |

作業順と進捗の正本は [§3.1](#roadmap)。完了済みの手順と計測の推移は [移行記録 11](archive/11_plan_through_m9-2-1.md) に移した。

<a id="audit"></a>

## 1. 構造監査と設計判断

### 1.1 配置・重なり・保持の再現結果

P0 は後続の統合に先立って解消する問題、P1 は GA 前に解消する問題、P2 は負荷試験で影響を確かめて対処するリスク。下表は `StandaloneHost` と `SoftwareRenderBackend` による CPU 検証。各段で再現条件を先に自動テストへ移す。

| 優先度・担当 | 再現条件 | 観測結果 | 期待する結果 |
| --- | --- | --- | --- |
| ~~P0~~ [M8-10](#m8-10)（解消 2026-12-13） | 白い 160×120 の画面。静的な 80×80 の親の中に青い 40×40 の子を置く。左・上は 10px、`absolute` と `fixed` を切り替える | 親が `block` なら非白色 1,600 画素。`inline-block`・`inline-flex`・`inline-grid` ではいずれも **0 画素**。親の不透明度が 1 でも .5 でも消える | 6 通りすべてで 1,600 画素（M8-10 で達成）。親の効果の反映は M9-2C（今は .5 でも不透明の青） |
| ~~P0~~ [M9-2A](#m9-2a)（解消 2026-12-13） | DOM 順に赤い dialog A、青い B を重ね、B → A の順に `showModal()` | A は操作可能、B は `inert`。中央は青。A → B でも青 | 最後に開いた側の色・ヒット・フォーカス・操作可否が一致（M9-2A で達成。`TopLayerOrderTest`） |
| ~~P0~~ [M9-2A](#m9-2a)（解消 2026-12-13） | `opacity:.5` の祖先の下の通常の青い `fixed` に z-index を指定 | 1 と 2,147,483,000 では `#8080FF`。2,147,483,646 と 2,147,483,647 では `#0000FF` | いずれも半透明。通常要素が Top Layer に入らない（M9-2A で達成） |
| ~~P1~~ [M9-2A](#m9-2a)（解消 2026-12-13） | 先に青い `absolute` を z-index = N+1、後に赤を N で配置 | N = 10 では青。16,777,216 と 2,147,483,000 では赤 | 3 通りとも青（M9-2A で達成。`CssIntegerPrecisionTest`） |
| ~~P0~~ [M9-2C](#m9-2c)（① で解消 2026-12-13） | 青い `fixed` の祖先に `opacity:.5` を指定 | 以前は `block` だけが半透明で、`inline` と `sticky` は青のまま | `block`・`inline`・`sticky`・原子的インラインとも半透明、`routeMisses() == 0`、スクロール後も同じ所（`OofStackingRoutePaintTest`・`OofInAtomicInlinePaintTest`） |
| P1 [M8-15](#m8-15) | 行の中の直接の流れの外の箱（inset が auto）。`text-align:center` の空の行、左の float の横、文字の後ろ | 静的位置の x が行の揃え・float を避けた左端を含まず 0。文字の後ろの箱はブロック化して次の行の位置になる（M8-10 の調査で確認。原子の中の箱は正しい） | 行の揃え・float の後の位置。元の `display` がインラインなら文字の直後（CSS 2.2 §10.3.7 の仮の箱） |
| ~~P1~~ [M9-2E](#m9-2e)（解消 2026-12-13） | 移動する箱と `backdrop-filter:blur(8px)` のある画面。8 フレーム後に body の背景を透明から `#102` に変え、さらに 8 フレーム描く | `Shape[6][1.0]` のまま保持可能数は 0。最初から同じ不透明背景なら 1 | 条件が揃えば両方で 1（M9-2E で達成。`TranslucentBackdropRefusalTest#aPageBackgroundTurningOpaqueRetainsLayersAgain`） |

**確認の範囲。** 既存の `OofStackingRoutePaintTest` 14 件、`OofRouteHitTest` 5 件、`TopLayerTest` 10 件、`TranslucentBackdropRefusalTest` 4 件、`FrameOracleTest` 8 件が成功した。追加検証は一時プログラムで行った。追加の GL 検証は §4.5 の作業層に限る。WPT 全件、Vulkan、性能ゲート全体は再実行していない。

### 1.2 コードから分かる原因と未検証のリスク

ソースの行番号は `4ae2a43d` 時点。配置と描画で同じ誤りを繰り返さないよう、各段で入力と出力の両方を検査する。

- ~~**配置の消失**~~（M8-10 で解消）　`InlineLineBuilder` は直接の OOF（通常の流れの外にある箱）だけを `oofPending` に入れ、行内の原子に残った `frag.pending` を上へ渡していなかった。経路生成前の消失は `routeMisses` に表れない。今は行を閉じた後に `InlineSpans.liftAtoms` が渡す（§3.4）。
- ~~**積み順の二重管理**~~（M9-2A で解消）　描画が `fixed` と最大 z-index から所属を推定し、文書の順で重ねていた。今は対話状態（`InteractionChains`）が積むたびに減らない通し番号を振り、`BoxExtras.topLayer` に写した値を描画・当たり判定・`OofRouter` が読む（§3.5）。
- ~~**整数の精度**~~（M9-2A で解消）　生成器が `INTEGER` を `NUMBER` にまとめ `float` で持っていた。今は `long` で正確に持ち、`auto` は int の範囲の外の印 `Style.NO_INTEGER`。
- **位置と描画順**　~~`OofRouter` がインラインや sticky で経路探索を止める~~（M9-2C ① で解消: 位置は置いた層の子の原点からの基準 `OofBase`）。~~深い OOF の順序は途中の流れの子の単位に丸められる~~（M9-2C ② で解消）。残り: 重ねの文脈でないスクロールコンテナの中の、包含ブロックが外にある OOF は、順のためだけにはスクロールコンテナへ入らないので、その箱の後に描く（窓の外の行を組まず、スクロールを 1 つの節にまとめるため。M9-2F でもそのコンテナの中身は層にしない）。~~スクロールバーを逃げる子の前に描くのは描画だけ・`SceneHitTest` と `SceneHitGeometry` が別々に `routesOnly` を処理する~~（M9-2D で解消: 切り抜きの出どころ `ClipScope` とスクロールバーの位置 `ScrollbarOrder` を描画と共有し、ホイールの的は当たり判定と同じ走査）。
- ~~**計算量**~~（M9-2B で解消）　`OofRouter.receive` は子ごとに全経路を検索し、1 件の一致にも `new ArrayList<>(rs.length)` を確保した。経路の無い場合も `SceneEmitter.insertOof` が流れの外の層ごとに子の並びを先頭から探した。今は経路を次の子の箱で分けた表 `OofRouteTable` と差し込みの作業域 `OofOrder`（§3.5）。実測は §4.2。
- ~~**拒否の持ち越し**~~（M9-2E で解消）　`CpuLayerStore` はキー列とクリア色だけで、`GpuRetainedLayers` はキー列だけで拒否を続けた。GPU は不透明度 0 の層も受け取れない形として拒んだ。今は置き場が理由と範囲と入力を答え、簿記の `RetainRefusal` が 1 件だけ覚える（§3.5）。
- ~~**ビュー間の干渉**~~（M6a-0 で解消）　`EngineSurface` が翻訳・リソースを JVM 全体へ書き込み、`@font-face` はプロセスに 1 つの登録簿へ入っていた（面では受け手が無く効かなかった）。今は面ごとの文脈と登録簿（§2.4 の「ビューの文脈と寿命」）。

<a id="decisions"></a>

### 1.3 設計決定

旧決定 A〜CP は [記録 09](archive/09_plan_v3_through_m3g.md)、CQ〜DC の経緯は [記録 11](archive/11_plan_through_m9-2-1.md) に保存した。DD〜DG は配置と保持、DH〜DK は性能監査を受けた決定。DL は MOD の分離の順序（2026-12-13）。DM は要素の扱いの決定元（2026-12-14。描画がタグ名で分岐し、部品 1 つの修正が 9〜14 ファイルに散る問題を受けた）。DN〜DP は再監査（§1.8）を受けた決定（2026-12-15）。

| 決定 | 守る契約 | 適用先 |
| --- | --- | --- |
| CQ・CR・CS | `PropertySpec` を宣言元にし、Gradle で型・検証・公開 API を生成する。文法、構造化値、色、数式、論理プロパティをカスケードと補間まで共有する | M7・M9 |
| CT・CU・CV | レイアウトは論理軸、行内の双方向処理と成形は IFC 全体、段組は再開位置から上へ組む。後から帯を切る経路を復活させない | M8 |
| CW・CX | 保持層を一本化し、描画命令を視覚情報に限定する。M3e は閉鎖済み。装飾など GA 後の作業は機能計画へ移す | M9・M6 |
| CY・CZ | 純 Java 化と両立する構造制約を保ち、同一条件の性能・正しさを各段で検証する | 全段 |
| DA・DB・DC | 論理と物理の境界、CSS の型と派生値の決定元を固定する。WPT の真合格、スモーク、全層の契約を分けて検証する | 全段 |
| **DD** | 子の最終配置から、未解決の位置指定を親へ一度だけ渡す。整形方式によらず同じ契約で検証する | M8-10 |
| **DE** | Top Layer は対話状態が所属と順序を決め、描画と入力が同じ不変値を読む。通常の z-index は整数のまま扱う | M9-2A |
| **DF** | 描画順、座標変換、クリップ、効果、スクロールの参照先を個別に指定する。各処理は同じ順序と空間情報を使う | M9-2B〜D |
| **DG** | 保持を断念した理由ごとに再評価の入力を定義する。ビューの資源と寿命を分離する | M9-2E〜F・M6a-0 |
| **DH** | CSS の候補探索、Grid の空き探索、前回断片の照合は対象数を増やして評価する。時間に加え訪問数・確保量で計算量を検証する | M7-7・M8-11〜13・M9-2B |
| **DI** | GPU の物理確保寸法と使用領域を分け、資源の作成・再利用・回収を実バイト数と処理完了で管理する | M9-2H/J |
| **DJ** | 背景を読む効果は読み取り範囲・書き込み範囲・合成順を持つ。依存がない変更は局所描画で完結させる | M9-2C/I |
| **DK** | フレーム要否の照会で仕事を作らない。同じ操作・表示結果・計測区間で Chrome と比較し、低性能実機で評価する | M6a-1・M6g-0・M6h |
| **DL** | MOD の分離は境界を先に断ち、リポジトリは条件がそろってから分ける。core のテスト・計測は `mod/` を読まず、MOD が使う core の内部の型は台帳の上限で減らすだけにする。Minecraft 固有の CSS は MOD がカスケードの利用者の層（user origin）として渡し、書体・資源の名前空間・設定はホストの口で渡す。改名は M9 を待たず、短く並行作業を止めて行う。旧決定 AN の「切り出しは GA で」を置き換える | M6a-2〜5・M6a・M6h |
| **DM** | 要素の扱いは要素定義の登録表 1 つから引く。標準の要素もホストの要素（`ElementProvider`）と同じ形で 1 件ずつ登録する（役割・置換・既定の操作・フォーム・見た目の部品）。定義は箱を作るときに 1 度だけ引いて箱に写し、レイアウト・描画・当たり判定は要素の名前を読まない。部品は原始的な描画命令だけを出し、描画命令と描画器は部品を知らない。CSS の既定は `ua.css` に置く。登録表にしないものは、CSS の値とレイアウト（仕様が整形文脈ごとのアルゴリズムで、プロパティどうしが読み合う。プロパティの定義は決定 CQ）、HTML の木の組み立てと表現の属性（仕様の表の写し）。部品を影の木と `ua.css` で作るのは GA の後（機能計画 P5g） | M9-3C・M9-3B |
| **DN** | 確定したフレームは生きた DOM を読まず、書かない。要素の番号と作者の `id` は箱を作るときに確定して箱とシーンへ写し、`id` だけの変更も箱の変化として伝える。要素へ戻すのは入力を受け取る論理の側だけ。当たり判定は、描いた時刻の変形で答える | M9-3D・M9-4 |
| **DO** | 増分の費用は変わった量に比例させる。件数を増やした検証は、二次増加だけでなく「1 件の変更で組み直す箱・断片・シーンの層と確保量が総数に比例しない」ことも見る。残してよい総数に比例する処理は、塊ごとに集計した数の足し合わせだけ（決定 DH を補う） | M8-22・全段 |
| **DP** | 論理のスレッドの上の CSSOM の問い（`getBoundingClientRect`・`offset*`・`scroll*`）は、未反映の変更を確定してから答える（決定 CE ③ のとおり）。1 件の問いのために全体の索引を作らない | M8-21 |

### 1.4 CSS 回帰の監査結果（2026-12-08）

① 構造化値と ③ 派生値の残りは M9-3A/B、⑧ 補間は M9-4 で扱う。② 論理座標、④ 制約の入力、⑤ WPT 合格の分類、⑥ HTML 寸法と Bidi は M8 で対応した。⑦ 増分描画の既知の比較漏れは M9-1 で修正した。新たに確認した保持拒否の問題は §1.1 に分けた。

### 1.5 原則違反の監査結果（2026-12-10）

- ①〜④ 段組は M8-7 で `Fragmenter` に移行。⑦〜⑩ 単位・文字列の再解析・再利用の鍵・ベースライン等は M8-8/9 で是正した。
- ⑤ 描画に残るタグ参照は M9-3C ① で 0（決定 DM）、⑥ プロセス共有の例外は §3.2 の期限、⑪ UA シートの Minecraft 固有定義は M6a で解消する。
- ⑫ 行の片の一括配列化は見込める削減が約 0.19 MB だったため見送った。⑬ 記録と現況の混在を避けるため、運用は §5 に従う。

<a id="performance-audit"></a>

### 1.6 性能監査と追加の仕様違反（2026-12-12）

測定条件と数値は [§4.5](#measurements)。**実測**は対象場面で観測した結果、**コード**は実装から分かる問題やリスクを示す。行番号は監査対象のコミットに対応する。

| 優先度・段 | 根拠 | 問題と調査箇所 |
| --- | --- | --- |
| ~~P0~~ [M6g-0](#m6g-0)（解消 2026-12-13） | コード | [FineProfileMain](../../core/src/jmh/java/com/nishiyu/enderframelib/bench/FineProfileMain.java#L186) の経過時間と [Chrome 集計](../../core/src/bench-crossengine/summarize-matrix.js#L32) の並列処理を含む時間の和を比較。スクロールも 1 CSS px の変更（旧 `trace.js`。M6g-0 で削除）と [ホイール入力](../../core/src/main/java/com/nishiyu/enderframelib/common/ScrollInput.java#L29) で異なる |
| ~~P0~~ [M9-2H](#m9-2h)（解消 2026-12-13） | GL 実測 | 旧 `GpuRenderBackend` は寸法が一致しないと作業層を足し、予算は空のプールだけで見積もり、`GpuEffects` の直接取得は判定を通らなかった。今は `GpuWorkLayers` が物理寸法で使い回し、グループを開く前に必要枚数で予算を判定する |
| ~~P0~~ [M8-11](#m8-11)（解消 2026-12-13） | CPU 実測 | 旧 `GridPlacement` は dense で先頭から空きを探し直し、`HashSet<Long>` でセル単位の検索とボックス化が発生した。今は `GridOccupancy` が lane ごとの 64 位置のビット列で埋まった語を飛ばし、幅・位置ごとに入らない lane の次を覚える |
| ~~P1~~ [M8-11](#m8-11)（解消 2026-12-13） | Chrome 対照 | 旧 `GridPlacement` は全列が空なら折り畳まず戻り、`GridFlow` は列数を最低 1 にした。今は全て空でも潰し、空の 300px の Grid の `grid-column:2/3;left:0` の子は 0px（Chrome と同じ） |
| ~~P0~~ [M7-7](#m7-7)（解消 2026-12-13） | CPU 実測 | 旧 `SelectorMatcher` は単純な `+` でも後続の兄弟と子孫を列挙し、一致後も続けた。旧 `StyleInvalidation` は先行する兄弟を全て解き直した。今は相対セレクタの形で候補を絞って一致で止め、先行する兄弟は `+` の段の数だけ（`~` は限りなく、歩いた兄弟で止める） |
| ~~P1~~ [M8-12](#m8-12)（解消 2026-12-13） | コード | 旧 `GridFlow.indexOf` は各子について前回の並びを先頭から探し、順序不変でも二次だった（flex は位置の手がかりが外れると同じ、流れの外の箱は `OutOfFlow.priorOf` が箱ごとに先頭から）。今は `PriorChildren` が順の手がかりと鍵の表で引き、比べる回数は子の数に比例する |
| ~~P0~~ [M9-2I](#m9-2i)（解消 2026-12-13） | CPU 実測 | 旧 `SceneDamage:186` は新旧どちらかに背景フィルタがあると、シーン変更時に画面外の効果も含めて全面を指定した。今は変わった効果の新旧の読む範囲と、それに掛かる変わらない効果の読む範囲だけを描き直す |
| ~~P1~~ [M9-2K](#m9-2k)（解消 2026-12-14） | CPU 実測 | 旧 `ScrollLayering.eligible` は中身が 1 つの段で描かれるコンテナだけを候補にし、ホバーで変形したカード（重ねの文脈）のある `#scroller` は層にならず、根がスクロールで毎フレーム描き直した。中身の層も、中身のどこかが変われば全部を描き直した（`card-grid-3000:scrolllive` が M9-2F で 9.7 → 13.1 ms）。今は段に分かれる中身も、段の間に描く箱が切り取りに入らなければ層にし（`flowsAsOne`）、中身の違いだけを描き、窓のずれと差分を同じフレームで扱う（交互 A/B の平均 13.25 → 9.95 ms。M9-2F の前は 9.91 ms） |
| ~~P1~~ [M9-2J](#m9-2j)（解消 2026-12-14） | コード | 旧来は CPU 保持層 128 MiB、GPU 保持層 256 MiB、GPU 作業層 512 MiB をビューごとに個別に管理し、複数ビューの総量も合計の上限も低メモリ時に返す口も無かった。今はホストの予算（`ResourceBudget`）に描画器ごとの勘定を開き、各置き場の上限を予算の空きまでにし、縮小・知らせで空きの作業用の層、保つ層の順に返す（`ResourceBudgetTest`・`:core:resourceSoak`）。各置き場の固有の上限は残す |
| ~~P1~~ [M8-13](#m8-13)（解消 2026-12-15） | CPU 実測 | 全体の文字サイズ変更（Arial）の 1 フレーム 172 ms の 94% がレイアウトで、その 82% が何も変えない成形（GPOS のマークの lookup を全ての字 × 全ての副表で引いた）。今は lookup ごとの要約と、当たるために要る字形の集合で成形を飛ばし、語の幅を範囲のまま引く（交互 A/B で 171 → 27.9 ms・確保 42.2 → 18.9 MB / フレーム。Chrome 比の cpu 0.37〜0.77・styleLayout 0.45〜1.07） |
| ~~P1~~ [M8-14](#m8-14)（解消 2026-12-15） | Chrome 対照 | styleLayout が 1.15 倍を超える局所の操作（[BENCHMARK](../BENCHMARK.md)・M6g-0）。解き直した要素の数（`pair` の「仕事の量」）は hover・文字・スクロールで Chrome と同じで、多かったのはリサイズだけだった: ホストのリサイズの予約が台帳へ節の無い変更を積み、1px の幅の変更で全ての要素（showcase 402・large-list 2,005）を解き直した。今は台帳に積まず、解き方の差し替えで視口に依る要素とルート要素だけを解き直す（Chrome と同じ 1）。showcase の幅 2.32 → 0.83・large-list 0.63 → 0.48。残りは下の未割り当て 3 件 |
| P1 [M9-2K](#m9-2k) | Chrome 対照 | draw が 1.15 倍を超える場面（M6g-0。M9-2F・2I・2J の前の値）: ホイールの large-list 2.57・varied-list 3.93（styleLayout は 0）、varied-list の直接のスクロール（GL）2.52、静止のアニメーション 3.09、全体の font-size の GL 2.99・7.78（CPU は 2.67）、showcase の hover の CPU 6.13・DPR 2 で 13.65。**2026-12-14 の測り直しと ②**: ホイールは入力 1 つあたり 2.51〜2.70、直接のスクロール（GL）0.89〜1.05、showcase の hover の CPU 3.08・DPR 2 で 3.78、静止のアニメーション 3.53（構造）、font-size の GL 6.89（描く段の整形のやり直し）。**M8-13 の後**: font-size の GL 3.03・1.52（:core 0.36・0.16 ms 対 Chrome 0.12・0.10 ms。整形は消え、残りは項目の走査） |
| ~~P1~~ [M6a-1](#m6a-1)（解消 2026-12-14） | 実測 | 旧 `StandaloneHost.needsFrame` は `LogicLoop.answer` で照会を投入し、その仕事で `busy()` が真になった（ワーカーで静止後 100 / 100 回が真）。タイマーはあるだけで要求になった。今は照会が読むだけで、タイマーは期限に起こす（`IdleWakeTest`） |
| ~~P2~~ [M6a-1](#m6a-1)（測定 2026-12-14） | コード | キューに件数上限はなく、窓の入力は全て入れる（間引かない）。2,000 行の幅が変わる文書に 726 の入力を重ねた測りで、滞留の最大 716 件・最古の待ち 37.9 ms・処理の合計 108.6 ms。待ちの主因は重いレイアウトで、移動 1 件は安い（`InputBacklogTest`）。フレームの頼みはまとまる |
| ~~P1~~ [M9-2G](#m9-2g)（解消 2026-12-14） | CPU 実測 | CPU の縮小ぼかし（σ ≥ 12。`Blur` の `lod`）は画面の縁の行で薄れる。上端から 4px の箱に `blur(30px)` で y=0 の画素は白（式の値は覆い率約 44%、GPU は端の画素の繰り返しで約 45%）。`blur(10px)` は一致。`will-change` の保つ層では起きない。M9-2H の CPU への切替の比べ（`WorkLayerExtentCheck`）は大きなぼかしを縁から離して避けていた。今は縮めた格子の各軸に縁の画素を 1 升ずつ足し（CPU は `Blur`、GPU は `GpuEffects#blurDownsampled`。GPU は縁で濃くなっていた）、縁の行も式に沿う（`BlurTest`・`GlWorkLayerExtentTest`） |
| ~~P2~~ [M9-2K](#m9-2k)（解消 2026-12-14） | CPU 実測 | 種類ごとに測った CPU の 1 画素の時間（M9-2G。`LayerCost.Weights.CPU`）で、画像の拡縮 43 ns・色のフィルター 21 ns が単色 0.5・勾配 2.9〜5.5 ns より桁違いに重い（旧表の見積もりは 2.0・2）。画像の引き方と色の行列を画素ごとに解き直していないかを測って削る。**解消**: 画像は引き方（浮動小数の双一次と色ごとの丸めを画素ごとに解いていた）を固定小数と整数の重みにして 37.3 → 10.4 ns、色のフィルターは前の画素の使い回しと不透明の近道で 24.5 → 3.6 ns（交互 A/B）。重みを 10・2.6 に直した |
| P2 未割り当て | CPU 実測 | 層を保たない CPU の群の層（フィルター・混合）は画面の外の中身を描かないので、画面の縁のぼかしは外の中身を引けない（M9-2G で縁の画素の繰り返しにそろえた）。σ ≥ 96 の箱の近似は式との差 6〜11 |
| ~~P1~~ [M6a-6](#m6a-6)（解消 2026-12-15） | 実測（2026-12-15） | HTML の解析が属性の値を 4,096 字（`TreeBuilder#createElement`）、文字の節を 16,384 字（`ParserText.MAX_TEXT`）で黙って切る（標準にも Chrome にも無い制限）。50,003 字の `<p>` は 16,384 字になり、3 KB を超える `data:` の画像・長い `style`・`srcset` も壊れる。上限は `ParseLimits` の 1 か所に集め、超えたら切らずに断って知らせる。今は値の長さを上限に持たず、資源の上限は `ParseLimits` の入力の文字数（既定 32 Mi 字）1 か所で、超えたら strict に依らず解析を断る（`HtmlLimitExceededException`。`ParseLimitsTest`） |
| P1 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 要素あたりの解き方の費用: showcase の hover は解き直す要素が Chrome と同じ 2 つで、styleLayout は :core 0.14 ms・Chrome 0.007 ms（18.7〜20.7 倍。large-list の hover 1.89 倍も同じ根）。計測の窓（暖機 600 フレーム）では照合・カスケード・算出値の組み立て・補間の開始の判定が JIT の途中の段で動き、20 万フレーム回した後は 13〜14 µs（Chrome の約 2 倍）。前のフレームの算出値を使い回す（Chrome の matched properties cache。親の `Style ==` と掛かった規則の組を鍵に算出値を共有する）なら §2.3 に鍵を足す判断が要る。1 要素の仕事を削るだけで届くかはスパイクで決める |
| P1 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 行の前処理のやり直し: varied-list の幅の変更は :core 16.8 ms・Chrome 7.9 ms（2.12 倍）。幅が変われば 2,290 箱を組み直すのは Chrome も同じだが、レイアウト 17.1 ms の 81% は語の切り出し・語の幅・改行の機会の分類・行の高さの書体の選び（`TextRun.scan`・`TextRun.Metrics.of`）で、文字と書体が同じでも幅が変わるたびにやり直す。Chrome は inline items と成形の結果を幅に依らず持ち、改行だけをやり直す。IFC の箱 `==` を鍵に前処理を持つなら §2.3 と保持ヒープの予算（varied-list 13.5 MB）の判断が要る。以前の比 1.21 は、計測の駆動の間引きで殆どのフレームが幅を変えていなかった値（M8-14 で計測を直した） |
| P2 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 何も解き直さないフレームの固定の費用: 直接のスクロールは解き直し 0・組み直し 0 で、styleLayout は :core 5〜6 µs・Chrome 3 µs（1.97〜2.07 倍。60 Hz の 1 フレームの 0.04%）。箱の木と配置の入口の費用（台帳と規則の事実の読み・作業域の片付け） |
| ~~P1~~ [M9-2E](#m9-2e)（再現せず 2026-12-13） | CPU 実測 | `SoftwareRenderBackend` で、`will-change` の保つ層を複数並べた後に保たないフィルターのグループ（`filter:sepia(1) blur(1px) opacity(.8)`）を置くと、`isolation:isolate` の保つ層の中の `mix-blend-mode:multiply` の子が描かれない（`WorkLayerExtentCheck.EFFECTS`。後のグループを外す、保つ層を切る〈`retainLayers(false)`〉、2 要素だけにする、のいずれでも描かれる）。GPU は正しい。M9-2E で、記録したコミット `9a263b6d` と今の両方で 1・3 フレーム・画素の比 1〜2 を調べ、保つ層の有無で画素が一致し子も描かれた（`RetainedEffectsParityTest` が番人） |

<a id="wpt-audit"></a>

### 1.7 WPT の不合格の分類（2026-12-14）

`:core:wptTiers` の結果（2026-12-13・M9-2C ② の後）のうち、数える対象（JS を持たない reftest と layout。段 1 は 15,126 件・合格 9,315 件）の不合格を、テストと読み込むスタイルシートが使うプロパティ・セレクタ・@ 規則・関数の名前で分けた。名前の対応は `PropertySpecs` を正とした（`COVERAGE.md` の §3.3・§3.4 は古く、`safe`・`first`・`horizontal-tb` などを無いものに挙げる。作り直しは M6g ③）。値の単位、場合ごとの規則は分けていない。

| 区分 | 段 1 | 段 2 |
| --- | ---: | ---: |
| 実装済みの名前だけで書かれた不合格（既存の機能の不整合。値・規則の欠けを含む） | **4,563（79%）** | 452（53%） |
| 未実装のプロパティ・関数・@ 規則・セレクタを使う | 742 | 378 |
| SVG を含む・部分対応の名前を使う | 502 | 15 |
| 不合格の計 | 5,807 | 845 |

段 1 の不整合は少数の規則にまとまる。段ごとの割り当て（件数は直れば合格しうる上限。偶然の合格の入れ替わりを含む）:

| 段 | 主な系統 | 件数 |
| --- | --- | ---: |
| [M8-15](#m8-15) | 縦書きの絶対配置（abs-pos-non-replaced-vlr / vrl 224・-icb- 28）、CSS2/positioning、各整形の abspos、css-position の行の中の箱。§1.1 の P1 と同じ静的位置の誤りかを確かめる | 548 |
| [M8-16](#m8-16) | `::first-letter` の句読点 303、改行の規則（line-break の括弧類 117 ほか）、空白の処理 117、行の高さ、生成内容・カウンタ・マーカー | 1,105 |
| [M8-17](#m8-17) | `*-applies-to`（表の中の display ごとに全ての要素に効くかを試す 291 件。位置指定の分は M8-15 に数えた）、CSS2/tables（無名の箱 42・固定の表 14） | 367 |
| [M8-18](#m8-18) | CSS2/normal-flow 255（min/max の寸法）、aspect-ratio 99、contain-intrinsic-size、直交する書字方向の寸法、margin・float、css-overflow、css-ui | 886 |
| [M8-19](#m8-19) | css-grid/alignment 141（揃えによる大きさの変化 44 ほか）、css-flexbox 220（最小の大きさ・比率の画像・ベースライン）、grid-items・subgrid | 581 |
| [M9-3B](#m9-3b) | CSS2/backgrounds 218（background-position 105）、background-size 100、mask-image 63、枠・border-image、グラデーション、変形・フィルタ | 736 |
| [M7-8](#m7-8) | `@charset`・文字コード、CSS1、css-variables 55、css-color 60（古いシステム色の別名 23）、css-values、css-conditional、css-cascade | 323 |
| [M8-20](#m8-20) | 段 2: css-break 137・css-contain 123・css-anchor-position 119・css-multicol 34・css-ruby 17 | 452 |

残りは CSS2/bidi-text ほか 17 件。段 2 の css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加で、[機能計画](ENGINE_FEATURE_PLAN.md) の範囲。分母のうち JS を走らせる script 2,122 件・reftest-script 2,553 件と crashtest 589 件は真合格に数えないが、段 1 の 45.7%（9,607 / 21,018）の分母には入る（主の指標は数えられる種類だけの率。§4.3）。数える対象の reftest と layout だけなら 61.6%。

<a id="structure-audit"></a>

### 1.8 構造の再監査（2026-12-15）

`0f71a918` を 2 つの独立した調査で調べた。**実測**は `StandaloneHost`・CPU 描画で再現したもの、**コード**は実装から分かるもの。時間は 1 回の実行の p50 で、交互 A/B ではない（伸び方だけを根拠にする）。再現のプログラムは残らないので、各段の初めに下の条件を自動テストへ移す。

| 優先度・段 | 根拠 | 再現条件と観測 |
| --- | --- | --- |
| P0 [M9-3D](#m9-3d)（解消） | 実測 | 確定したフレームが変わる: `translateX` で動くボタンを 250 ms で確定し、同じ `RenderFrame` を同じ時刻で描き直す。間に `id` を変えるか DOM から外すと、赤い画素が x=80 から x=20（始めの位置）へ戻る。`SceneLayer#key`・`HtmlNode#paintHandle` が生きた DOM を読む。`key()` は番号と派生鍵を書きもするので、論理のワーカーと競合する |
| P0 [M9-3D](#m9-3d)（解消） | 実測 | 古い ID: `<img id=first>` の `id` だけを `second` に変えるとシーンの根は前と同じ実体で、当たり判定は `second`、使い回した `HostContentCollector` は `first`、新しく作れば `second`。`DomValues` が `id` を写さないため |
| ~~P1~~ [M9-4](#m9-4)（解消。⑥） | 実測 | 描く時刻と当たり判定: 論理の側を進めずに `draw` だけを 250 ms 進めると、動くボタンの画素は x=80、当たりとカーソルは x=20 のまま。`RenderFrame#at` が時刻だけを替え、`TransformTree` の時刻を替えない。次の確定で直る |
| ~~P1~~ [M9-4](#m9-4)（解消。⑤） | 実測・Chrome 対照 | `@keyframes` の `transform`: `translateX(10vw)` は動かず、`2em`（40px の文字）は 32px、`rotate(0→360deg) translateX(100px)` の 50% は回らず始点のまま（Chrome は反対側）。`BoxAnimation#parseKeyframeTransform` がビューポートを 0・字の大きさを 16px に固定し、変形を移動・回転・拡大の数へ潰してから補間する |
| P1 [M8-21](#m8-21) | 実測 | 変更の直後の問い: 仕事やハンドラの中で高さを変えて `getBoundingClientRect` を読むと変更前の値（20 → 70 で 20）、足したばかりの要素は 0。`CssomView` が最後のシーンを読むだけ |
| P1 [M8-21](#m8-21) | 実測 | 問いの費用: シーンの更新・スクロールのたびに、最初の 1 件が全層の索引を作り直す（`BoxLayoutQuery#locatedOf`・`SceneQuery#index`）。16,000 行の表で `setScrollTop` 1 回と 1 フレームが 16.4 ms・6.7 MB、同じ移動のホイールは約 0.3 ms |
| P1 [M8-22](#m8-22) | 実測 | 1 件の文字の変更が子の総数に比例（560px のスクロール容器。値は §4.4）。flex・grid・表は全体が 1 つの `FlowChunk` で鍵が無く、`FlexFlow`・`TableFlow` は全項目を、`SceneEmitter` は画面の外の子まで組み直す。ブロックの流れは塊で使い回す |
| ~~P1~~ [M6a-6](#m6a-6)（解消） | 実測・コード | DPR: `EnderEngine…devicePixelRatio(2)` の面で `@media (min-resolution: 1.5dppx)` が掛からない。`EngineSurface` が描画器にだけ渡し、`EngineView#setDevicePixelRatio` を呼ぶのは MOD の `WebViewport` だけ（`:core-desktop` の窓も同じはず。未実行）。今は面の DPR を `StandaloneHost#resize(w, h, dpr)` の 1 つの口でビューへ渡し、公開 API の面の描画器の大きさもビューの値から決める。窓は倍率の変化（モニターの移動）を同じ口へ渡す（`DevicePixelRatioTest`・MOD の `WebViewportDprTest`） |
| ~~P1~~ [M9-3B](#m9-3b)（解消） | 実測 | 画像の候補: DPR 2 の `srcset="lo 1x, hi 2x"` で、寸法（`ReplacedInput`。1 固定）と透過の当たり判定（`SceneHitGeometry`。1 固定）は `lo`、描画（`ControlPainter`）は `hi` を選ぶ。今は箱の組み立て（`ReplacedInput#source`・`density`）が実際の DPR で 1 度だけ選び、3 者が読む（`ImageCandidateTest`） |
| ~~P1~~ [M6a-6](#m6a-6)（解消） | 実測・コード | 動画の寿命: 終わった動画のある頁から静止した頁へ移っても、`needsFrame` と描き直しが 100 / 100 回続き、復号器は面を閉じるまで残る。`ImageProvider.Web#hasAnimation` が置き場に残る動画・GIF を全て動いていると数える。今は組み直したシーンの動画の命令（`SceneMedia#videos`。MOD の `WebVideos` と同じ一覧）に無い再生を閉じ、起床は取得待ちか再生中とまだ動く GIF だけを数える（100 回の照会で起床・描き直し 0・復号器 0。`MediaLifetimeTest`） |
| ~~P2~~ [M6a-6](#m6a-6)（解消） | 実測 | DOM API で作る深い木: 深さ 1,000 で `StackOverflowError`（500 は通る）。解析の深さの上限 256 は DOM API に掛からない。今は挿入の事前検証が解析と同じ上限（`ParseLimits#maxDepth`）を超える木を `HierarchyRequestError` で断る（外した木・`innerHTML` も。`DomDepthLimitTest`） |

**計画の側で直したもの**　M9-3B の「CSS の再解析 0」は M9-4 で消す分を含み単独で完了できなかった（判定を M9-4 へ）。GA の Chrome 比 1.15 倍は、残る場面を受け持つ段が無かった（[M9-5](#m9-5)）。性能の場面に大きな表・grid・flex の更新が無かった（[M6g-1](#m6g-1)）。WPT の率は合格に数えない種類を分母に含み、上限が 75.0% だった（§4.3）。境界の番人は `HtmlNode#key`・`#paintHandle` などを「不変の札」として見逃していた（`BoundaryGuards.DOM_IDENTITY`。M9-3D）。

<a id="contracts"></a>

## 2. アーキテクチャ原則と中間表現の契約（Engine v3.5）

### 2.1 8 つの設計原則（目標を含む）

1. **入力と出力の完全分離（不変の `LayoutFragment`）**: レイアウトは `(BoxNode, Style, ConstraintSpace) → 不変の LayoutFragment` の純粋関数とし（切り出した断片は `ConstraintSpace` の印 `BreakToken` を持ち、値等価で鍵に入る。断片化の再開の入力 `BlockBreakToken` は段組の容器の 1 回の組みの中だけで受け渡し、記憶にも次のフレームにも持ち越さない）、可変な途中状態を断片木に残さない。
2. **群で共有する型付き不変スタイル（M1 基盤＋構造化値）**: 継承性・利用箇所ごとの不変群（`InheritedStyle`・`BoxGeomStyle`・`VisualStyle` 等）を維持しつつ、生文字列の再パースを廃して構造化値・構造化 `CssColor`・簡約済み `calc()` を持つ。
3. **階層的・数値 ID の `DisplayScene`**: `SceneEmitter` が `(LayoutFragment, 最新の BoxNode)` から親相対の `DisplayScene` を構築し、動的値（スクロール・補間・`will-change`）は `PropertyTrees` に分離する。描画は DOM を読まない（要素の番号と `id` も箱で確定した値を読む。決定 DN。M9-3D）。
4. **単一のメモ化言語・プロセスグローバル状態ゼロ**: 変更検知の入口はビューに閉じた追記専用の `ChangeLedger` のみ。DOM の汚れ印（`DIRTY_*`）や版番号カウンタを禁止し、状態は全て 1 ビュー（`EngineView`）に閉じる。
5. **単一レンダラ・論理と描画の完全分離**: `:core` の単一経路（RHI + CPU）に統一し、`LogicLoop` が確定した不変 `RenderFrame` のみを描画スレッドが参照する。
6. **宣言的単一ソース＋Gradle 統合コード生成（M7 新設）**: CSS プロパティ定義を `PropertySpec` へ一元化し、スタイル群・型付き公開 API・検証・シリアライズの重複手編集をなくす。HTML の要素の扱いも要素定義の登録表 1 つから引く（決定 DM・M9-3C）。
7. **論理座標・IFC 全体成形・`BreakToken` 断片化（M8 新設）**: レイアウト内部を論理軸で統一し、インラインは IFC 全体で Bidi・空白・成形を解き、断片化は列ごとに前の列が返した再開の入力（`BlockBreakToken`）から上へ組む（`ColumnFlow`・`Fragmenter`。決定 CV）。
8. **型付き `DrawOps` と単一保持合成プロトコル（M9 新設）**: 描画命令から DOM/UI 荷物と部品の種類を除いて視覚プリミティブへ純化し、保持層プロトコルを `RetainedLayers` / `LayerStore` の 1 本へ統合する。

### 2.2 5 層の単方向アーキテクチャ（目標）

| 層 | 所有するもの | 境界 |
| --- | --- | --- |
| L5 ホスト・ビュー | `EngineView`、`LogicLoop`、入力、時刻、ホストサービス | 論理側が不変の `RenderFrame` を確定し、描画側へ渡す |
| L4 シーン・合成・描画 | `DisplayScene` 内の描画順と `PropertyTrees`、型付き命令、保持層 | 最新の箱と断片を受け取る。CPU・GL・Vulkan は共通の合成契約を使う |
| L3 レイアウト | 論理座標、`ConstraintSpace`、断片化、内在サイズ | 不変の `LayoutFragment` に未解決の配置情報を含める |
| L2 DOM・CSS・箱 | `ChangeLedger`、不変スタイル、`BoxNode`、`BoxExtras` | 対話状態から表示に必要な値を確定する。描画中に DOM へ戻らない |
| L1 基盤 | テキスト成形、メディア、ラスタ、3D、RHI | 上位のビューやレイアウトに依存しない |

現行の `PropertyTrees` は Scroll と Transform を持つ。Clip と Effect の参照を独立させるのは M9-2C。スクロール保持は M9-2F で補間の層と同じ保持層に統合した。

### 2.3 中間表現と記憶の予算

DOM の後、バックエンドの前に置く中間表現は **3 段（`BoxNode` → `LayoutFragment` → `DisplayScene`）** のまま維持する。表外の鍵や持ち越しを足す場合は先に本表と `cross-frame-state.txt` を更新する。M8-22 は flex・grid・表にも `FlowChunk` の鍵を持たせるので、着手の初めに鍵を決めて本表へ書く。

| 層 | 中間表現 / 記憶 | 記憶の鍵 | 備考・更新予定 |
| :---: | :--- | :--- | :--- |
| **L2** | `BoxNode`（`layout` ビュー共有） | 凍結 `ChangeLedger` の `touches`＋親継承群 `==`＋`InheritanceRecipe` | 希少欄は `BoxExtras`（M7-4c。どれも持たない箱は共有の `NONE`）。項目の印は文脈の符号 `context` |
| **L2** | —（`StyleSource#sharing`） | 1 回の箱の木組立の間だけ `(親 Style ==, MatchedRules, hidden, 寸法容器 ==)` | 組立終了時に破棄（持ち越しなし） |
| **L3** | `LayoutFragment` / `ChunkedFlow` | `(BoxNode ==, ConstraintSpace 値等価, BreakToken 値等価)`・`FlowChunk.slots`(4)・`MinMaxSizes` は `(BoxNode ==, MinMaxContext 値等価)`（1 箱 2 文脈まで。文脈は箱自身の書字方向と宣言だけで鍵の欄に絞る〈直交フローの根は全欄・ブロックの寸法に % を持つ箱は使えるブロック寸法・他は捨てる〉。部分木の中身から親へ伝える印は読まない。M8-8 ③）。前回の候補は親の前回の断片の子の並びから `(節 ==, 疑似要素)` で引く（1 回の親の整形の作業域 `PriorChildren`。M8-12） | M8-1 で `MinMaxContext` を鍵にした。M8-2a/2b で書字方向・`edgeBasis`・置換要素文脈を追加。M8-5 で `prior` 照合に `box.pseudo` 追加・直交根と `@position-try` のリサイズ無効化・`ConstraintSpace` のブロックの寸法を `percentHeightBase`/`availableBlockSize` の 2 欄に分けて読む子にだけ載せた。M8-7 で `BreakToken` 追加（切り出した断片の印。M8-7 ⑧ で再開の入力 `BlockBreakToken`〈`BreakTokens` の表〉から上へ組む形にした。再開の入力は段組の容器の 1 回の組みの中だけの値で、記憶ではない）。1 回の段組の組みの中だけの一時の記憶: `Fragmenter#nestMemo`（入れ子の段組を器で行に分けた形。`cross-frame-state.txt` は `NONE`）と `ColumnFlow` の試した手の列の出力（区切りを決めた最後の手と空きの 2 つ。最後の手の区切りで置くならその出力を使う。M8-7 ⑨） |
| **L4a** | `DisplayScene` / `PropertyTrees` | 断片と最新の箱の同一性、`FlowChunk` の同一性、窓・更新範囲、受け取った経路の `OofRoute.same` | 到達範囲 `SceneLayer.reach` も共有。M9-2A/C では Top Layer の順序と継承する空間参照が変われば該当出力を更新する。フレーム内 ID だけで前回と照合しない。経路を次の子の箱で分けた表 `OofRouteTable` と差し込みの作業域 `OofOrder` は 1 つの層の子を組む間だけ（M9-2B。記憶ではない） |
| **L4b** | `RetainedLayers` / `LayerStore` | `Layerization.Shape`（キー列・スケール列）、dpr、差分範囲 `LayerDamage`。背景の記録は要素 ID ごと。スクロールの中身の層を足した層割りは `ScrollLayerization` の 1 層のメモ化（変形の木の層割り `==`・量が 0 でないコンテナの層の列 `==`・根の層 `==`。段に分かれる中身の道の判定 `ScrollLayering.together` もここで 1 度。M9-2F・M9-2K）。中身の違いはフレームの作業域 `ScrolledContent`（コンテナごとの中身の座標の矩形。持ち越さない。M9-2K） | 中身の層の鍵はコンテナの補間の鍵の符号を返したもの。窓の位置は値（64px に揃えた中身の座標と 1/256 画素に丸めた端数）で、前の窓との差を置き場がずらす（`LayerStore.shift`）。拒否は簿記の `RetainRefusal` が直近の 1 件だけ持つ（M9-2E）: 理由・形（`Shape` の値等価）・範囲に依らない入力（塗りの色と根の分離・作業層の予算の空き）・拒んだ範囲。このフレームのシーンの違いが全面でなく範囲に掛からず、形と入力が同じ間だけ拒む。置き場は拒否を覚えない |
| **L4a** | 背景効果の依存範囲（M9-2I） | 変わった効果: 新旧のシーンの層と当該フレームの空間参照（`SceneDamage` が対にした層・下りない部分木は子孫の印 `backdropBelow` の道）。変わらない効果: 走査器の記録 `BackdropRecord`（M3g-9。要素 ID ごとの読む範囲） | 新しい記憶は足さない。記録は描き直した範囲に掛かるものを持ち越さない（消えた・動いた要素の古い記録を残さない）。読む幅の式は `LayerEffects.backdropReachOf` の 1 か所 |
| **L4b** | 作業テクスチャ（`GpuWorkLayers`。M9-2H。予算は毎フレーム `min(既定 512 MiB, 面の予算の空き)`。M9-2J） | 物理寸法（使う範囲を 64px 刻みで切り上げ。主の描画先と同じ寸法はそのまま）。形式は RGBA8 の描画先だけ | 使用中・空き・GPU の完了待ちを分けて持つ。使う範囲を毎回 `GpuTexture.use` で設定し、前の画素を前提にしない（グループを開くたびに消す）。空きは 8 フレーム使わなければ閉じ、閉じた層は `framesInFlight` のフレームの後まで会計に残す |
| **L4b** | 資源の勘定（`ResourcePool`・`ResourceAccount`。M9-2J） | 鍵なし（値の会計だけ: 描画器ごとの分類のバイト・最大・確保と回収の回数・削られた印） | 予算はホストが作ったもの（プロセスに 1 つの状態ではない。渡されない面は自分だけの上限の無い予算）。書くのと返すのは描画器の描くスレッドだけで、予算は持ち主を起こすだけ |
| **L5** | 起床条件（M6a-1） | ビューごとの未処理入力、確定フレーム、補間、次の期限 | 論理側が状態を公開する。照会は読み取り専用 |
| **L4c** | `HostContentCollector` | `(PropertyTrees ==, 聞くホスト ==)` | 実装済み |
| **L1** | `TextMemo` / `DeclarationMemo` / `RuleSet` / `paintMemo`（と `Style#transitions`。`transition` の組の列。M9-4 ①） / `OtShaper.FaceLayout#lookups` / `SelectorQueryCache` | 書体 `==`＋文字列＋整形指定（値は成形した並びか成形しない並びの幅。語は範囲のまま引き、外れたときだけ文字列を作る。M8-13） / `(プロパティ添字, 字句)` / `RuleSet ==` / `Style ==` / 解いた機能の要求 `OtShaper.Request` 値等価（文字体系・言語の札・GSUB の札と値・GPOS の値。面ごと 64 件で空にする。値の `Plan` は当たるために要る字形の集合を持つ。表の lookup ごとの要約と GDEF のマークの集合は書体の表を読むときに作る不変の値で、記憶ではない） / セレクタの文字列（文書ごと 256 件で空にする） | 実装済み（M7-2b で構造化値へ拡張）。lookup の並びは面〈プロセスで共有する書体の資源〉が持ち、セレクタは文書の対話状態〈`InteractionState`〉が持つ（M8-8 ③。以前は上限の無い文字列の鍵の表と直前の 1 件の `volatile` の層・プロセスに 1 つの static の表） |

*(注: `RELAYOUT` 時の `StyleSource.history`・アンカーの `ANCHOR` 履歴・`StackingMotion` の `MOTION` は「記憶」ではなく論理側が `BoxNode` へ渡すフレーム入力であり、描画側はその不変値を読むだけである。)*

### 2.4 今の実装の要点（4ae2a43d）

| 経路 | 現行の実装と注意点 |
| --- | --- |
| モジュール | `:core`・`:core-gl`・`:core-lwjgl` は Java 21。`:mod` は Java 21・NeoForge 1.21.1。`:core-desktop` と `:core-vulkan` は Java 25 |
| MOD との境界 | ビルドは `:mod` → `:core` 系の一方向。互いのファイルを道で読まない（M6a-2。`ModIsolationTest`・`ModHealthRatchetTest`）。試験の実文書は `TestDocuments`（testFixtures）、MOD の番人は MOD の試験。MOD は core の内部の型・パッケージ 99 個を 67 ファイルから使う（台帳 `mod-internal-imports.txt`。`core.paint`・`core.dom` は 44 個。M9-3B ② でホストの中身の型 4 個〈`ItemContent` ほか〉が増えた。M6f で公開 API へ移す）。MOD だけが呼ぶ core の口 66 個は `test-only-code.txt` の `HOST`。MOD の JAR は core 系のクラスを展開して入れる（M6a-5 で jarJar）。`:core` 系に Minecraft の名前は無い（M6a-3。`coreHoldsNoHostNames`）: 要素の既定のスタイルとチャットの色は MOD の `ElementProvider#styleSheet`（利用者の層）、書体の名前は MOD の判定（`FontFaceRules.prefersHostFont` へ渡す）、テーマと同梱 UI の名前空間は MOD の資源の読み口（`McResources`）、設定（`api.config`・`EnderFrameBuiltInConfig`）と開発キットは MOD |
| フレーム | `EngineView` → 凍結した `ChangeLedger` → `LogicLoop` → `V3Frame` → `RenderFrame`。描画側は `RenderFrame.at` で補間を継続し、変形の木も描く時刻の木に替える。描くホストは描いた値をビューへ知らせ（`EngineView#noteDrawn`）、当たり判定・カーソル・論理が塞がっている間の答えは描いた時刻の変形で当てる（M9-4 ⑥・決定 DN）。リモート画像は取得側で復号する（固有の大きさは `<img>` も背景・マスクの層も箱の組み立てで箱へ写し〈`BoxExtras`・`LayerImages`〉、取得が済むと台帳がその要素を作り直す。M9-3B ①）。`<img>` の候補（`srcset`・`sizes`・スタイルの `src`）とホストの要素の参照先・遠くの GIF の印も箱の組み立てが 1 度だけ解いて `ReplacedInput` に写し、寸法と描画が読む（DPR は `@media (resolution)` と同じシートの環境の値。M9-3B ②）。画像としての SVG の文書（`<img>`・背景とマスクの層・`<video>` の `poster`）も箱の組み立てがビューの画像の読み方 `ViewImages`（ホストの取得元が先、無ければ `ImageProvider#svg`。ファイル・クラスパス・取得した `http(s)`）から 1 度だけ引いて `ReplacedInput#svg`・`LayerImages` に写し、寸法と描画が同じ文書を読む（描画は文脈の差し込み口 `PaintServices#svg` を読まない。M9-3B ②）。inline の SVG の要素のマスクの層と `<image>` の外の画像も同じ口（`ViewImages#externalImage`）から写し `SvgSnapshot` に載せ、届けば写し直す。置換要素の中身は内容の箱（padding の内側）に置き、背景・枠・`background-image` は既定の箱と同じ描き方で枠の箱に描く。画像のファイルの向き（EXIF）は読み手が保存の画素と寸法に添えて返し（`ImageProvider.Image#orientation`・`intrinsicSize` の 3 つめ）、写し（`ReplacedInput`・`LayerImages`）は保存の寸法と向きだけを持つ。継承される `image-orientation` で幅と高さを入れ替えるのは読む側（`ReplacedFlow`・`LayerImagePainter`）で、画素は描画器が直して使い回す（`OrientedImages`。`none` は項目の `StoredOrientation`。M9-3B ②）。`clip-path`・`mask-image` の `url(#id)` が指す文書の中の `<clipPath>`・`<mask>` も箱の組み立てが部分木の写し `SvgReference` にして `BoxExtras#clip`・`LayerImages` に置き、`PaintReferences` が参照先の部分木の変化と `id` の入れ替わりで引く要素を作り直す（M9-3B ②）。range・progress・meter の値の位置と色の入力の値の色も箱の組み立てが HTML の規則で解いて要素の写し（`DomValues#fraction`・`#color`）に置く。ビューポートの大きさと DPR の変化は台帳に積まず、解き方の差し替え（`FragmentPipeline#restyleWith`）が視口に依る要素（DPR だけなら `srcset` の画像）とルート要素だけを解き直す（`@media` が替われば全て）。DPR の変化はシーンを組む道具だけを作り直し、層の描く項目（SVG の画素数・`image-set()` の候補）を新しい DPR で組む（M9-3B ②）。予約が残る間は `FrameRequests#resizePending` がホストを起こす（M8-14） |
| スタイル | `PropertySpecs` → 生成された型・文法 → `CompiledDeclarations` → 不変のスタイル群。`CssMath` と `CssUnits` が数式と単位を扱う。`<integer>` の 5 プロパティは `long`（`auto` は `Style.NO_INTEGER`。`Style.integer`・`hasInteger` で読む）。合成が読む視覚値は `Storage.VALUE` の不変の型（`TransformList`・`FilterList`・`ClipPath`・`ImageLayers`。宣言は `.typed("css.型::解く口")`。M9-3A）: `Storage.VALUE` の値は全て、宣言の値 `SpecifiedValue` を作るときに生成した `TypedValues` で 1 度だけ型にし、照合した全要素が共有する（群を組むたびに解き直さない）。関数・単位・種類はそこで解き、寸法に依る長さは `LengthResolver.CompiledLength` の式のまま持って描く側が箱の寸法で解く。描画は `CompiledLength` を直に読まず、型の口（`CssGradient`・`BorderImageEdges`・`ShadowList`・`LayerPositions.Axis`）が px に解く（入れ子の型を 2 つ以上のパッケージから引かない）。`object-position` はシーンを組むときに項目の欄 `ObjectPosition` へ解く（M9-3B ②）。等しさと算出値の書き方は宣言の文字のまま |
| 節の識別 | 箱は作るときに節の番号（`BoxNode#number`・文書の外は `paintHandle` が 0）と鍵（作者の `id` か節が持つ派生鍵 `~番号` の文字列の参照。文字の節は番号から作る）と使い捨ての節の印を写し、箱を使い回す照合（`sameIdentity`。生成した箱も持ち主で照らす）に入れる。レイアウトの入力の照合には入れない（読み手は最新の箱を読む）。`SceneLayer` の `nodeId`・`key()`・`paintHandle()` と補間の鍵 `StackingMotion#keyOf` は箱から読む。層の `node` は論理の側だけが使う不透明な参照（番号の再利用で取り違えない）。スクロール量の写し `ScrollOffsets` は論理の側の `common.ScrollState` が番号を写して作り、描画は番号で層を引いて `node ==` で照らす。補間の記録 `StyleMotionLog` も記録したときの番号を持つ（M9-3D・決定 DN） |
| 箱 | `InvalidationSets` と `InvalidationScope` で変更範囲を決める（`:has()` の先行する兄弟は `+` の段の数 `precedingSpan`。M7-7）。兄弟を対象にする `:has()` の照合は相対セレクタの形で候補を絞り、単純な `~` は 1 回の組み立ての作業域 `SiblingHasScan` を使う。希少な入力は `BoxExtras` に閉じ、置換要素には `ReplacedInput.Kind` を渡す |
| レイアウト | `LogicalBox`、`BoxSizing`、`Baselines` が軸・寸法・基準線を決める。段組は `ColumnFlow` と `Fragmenter`。アンカーの位置指定と物理座標の変換境界を維持する。Grid の自動配置は `GridOccupancy`（lane ごとの 64 位置のビット列。dense は幅・位置ごとに入らない lane の次を覚える）。空の `auto-fit` は全て空でも潰し、線は潰す前の番号で解いて写す（M8-11）。前回の子の断片は `PriorChildren` で引く（グリッド・flex の項目・流れの外の箱・段組のスパナー。順に当たれば 1 回、外れたら鍵の表を 1 度。ブロックの流れは `BlockFlow.Cursor`、表は `TablePriors`。M8-12） |
| 行と書体 | `InlineItemsBuilder`、`InlineBidi`、`InlineLineBuilder` が行を作り、`OtShaper` が成形する。描画側で再度並べ替えない。成形は要求ごとの `OtShaper.Plan`（lookup の並びと、当たるために並びに要る字形: 1 字で当たる lookup の最初の字と GDEF のマークの和＋2 字以上を照らす lookup ごとの 2 つの集合）で、どの lookup も当たらない並びを成形せず字ごとの経路で測る（大きさに依らない）。掛ける側は lookup ごとの要約 `GlyphDigest` に無い字で副表を引かない（M8-13）。書体の記憶 `positionMemo` の値は成形した並び `ShapedText` か成形しない並び `Plain`（幅と、描く側が求めた送り位置）で、行を組む側は語の範囲のまま引く（`FontFace#advance(text, start, end, style)`） |
| OOF | 子の断片の未解決の位置指定は、親が子を置いた位置で `Pending.lift` して一度だけ上へ渡す（行の原子は `InlineSpans.liftAtoms`。決定 DD）。描画先が異なれば `OofPath` → `OofRouter` → `OofRoute` で渡す（5 項以上は表 `OofRouteTable`、差し込みは `OofOrder`。M9-2B）。道はインラインの箱・原子・sticky を通り `display: contents` を飛ばす（置くのは `OofHosting`）。間の層が動く項は位置の基準 `OofBase` を持ち、たどる側が置いた層の子の原点を `OofBases` で渡して `ScrollTree.place` が置く（M9-2C ①）。置く層は道の上の重ねの文脈か、後に位置指定の中身を描くかもしれない兄弟がある最も内側の段（`OofRouter.laterMayPaint`。フレックス・グリッドの項目は常に）。道の途中の OOF は、その箱が置かれた層を通る道に組み替える（M9-2C ②）。現行の制限は §1.1 |
| Top Layer | 所属と順序は対話状態 `InteractionChains` だけが決める（積むたびに通し番号。文書から外すと出る）。箱の `BoxExtras.topLayer` に写し、`SceneLayer` は所属の印と順の数（Top Layer の層では表示順の番号）を持つ。描画と当たり判定は `SceneLayer.compareStackOrder` で同じ順に並べる。`ua.css` の最大 z-index は無い（決定 DE） |
| 描画 | `SceneLayer.corners` と `clip` を共有。`paintsMany` は部分描画でも同じ層判定に使う。GPU は重ならない不透明度のみの兄弟を `GpuLayerBatch` でまとめる。効果の作業層は `GpuWorkLayers` が物理寸法（64px 刻み）で使い回し、使う範囲は先頭の行の側に置く（描画先とテクスチャの行はどの API も上から。GL も上下を返すのはウィンドウへ出す `GlSurface#present` だけ。M9-2G）。シェーダーは物理寸法との比と使う範囲の最後の画素で引く。保つ層が走査をやり直すときは捨てた走査の図形と CPU の画素を捨てる（`GpuRenderBackend.openMain`）。保つ層の置き場は前のフレームの拒否を覚えず、`GIVE_UP` の理由（背景・写す形・描く順・資源）と範囲と入力を答え、簿記の `RetainRefusal` が 1 件だけ覚える（M9-2E）。背景を読む効果のある差分のフレームは全面にせず、`SceneDamage` が変わった効果の新旧の読む範囲（貼る形を祖先の両方向を切る箱の窓で切り、`LayerEffects.backdropReachOf` だけ広げて変形の鎖 `DamageChain` で写す）を足し、走査器の `BackdropRecord` がそれに掛かる変わらない効果へ描く順を問わず広げる（M9-2I）。スクロールの中身は量が 0 でない・中身が続けて描かれる・中身と一緒に動かない子孫と背景を読む子孫を持たないコンテナ（`ScrollLayering.eligible`）だけ層にし、補間の層と同じ置き場で持つ（M9-2F）: 走査は中身の節の錨で窓（`WalkAnchor.view`）を描く範囲にし、コンテナの切り取りは層を重ねるときに掛ける。シーンの違いは量の変わったコンテナとその祖先の層を覚え（`ScrolledLayers`）、それを含む補間の層・入れ子の中身の層を全面にする。保つ層が 0 から入る・0 へ抜けるフレームも全面にせず、層を重ねた範囲（前と今の動く範囲・層の範囲）だけを描き直す（`RetainedLayers#leave`。全面は層を重ねた範囲の分からない絵〈描き終えなかった・画素を捨てた後〉の `fresh` だけ。M9-2K）。CPU の差分は範囲を重ならないタイルの塊に分け（`DamageRegion#sealBlocks`）、項目と親へ直に重ねる層を塊ごとに塊へ収めて描く（外接矩形の間を描かない。M9-2K。GPU へ重ねる経路は前から塊ごとの鋏）。多段の勾配は 1 タイルに 1 つの描く命令（`ShaderGradient`。停止点の並び）で、GPU は停止点を続きの連続したスロットに書いて二分探索し、CPU は `GradientRamp` の表で引く（M9-3B ②）。`<mask>` の参照の層は領域に描いた画素の 1 項目で、何も描かないマスク（空のマスク）の箱と子孫は描かない（`WalkBox#maskedOut`）。`<clipPath>` の参照は子の形の和集合の多角形（`ClipShape#ofReference`。M9-3B ②）。キャンバスの背景は走査の頭で描く: 色に続けて、背景を譲った要素の画像の層を根の要素の箱（`WalkBox#placedChild` で置く）を基準に、ビューポートの範囲に敷き（`LayerImagePainter#drawCanvasLayers`）、譲った要素は自分の箱に画像を描かない（`BoxDecorationPainter#canvasOwner`）。根の要素が合成の効果を持てば、根の要素が自分の背景の代わりに描く（根のグループの中。`SceneTraversal#canvasImageHost`）。根の要素の箱・画像が変わったフレームは全面（`PaintSupport#sameCanvasImages`。M9-3B ②）。`mask-composite` の `add` でない層は走査がマスクの層の中の層（`LayerSpec#composite`）にまとめ、CPU が層の全体を演算で重ねる（GPU はその箱を CPU の層に落とす。M9-3B ②）。背景・マスクの層のタイルの大きさは画像の固有の大きさ `NaturalSize`（幅・高さ・比。無い値は NaN）から CSS Images 3 §5.3 の既定の大きさの決め方で決める（`LayerTileSize`。M9-3B ②）。描く項目の置換の中身は sealed の型の値 `ItemContent`（動画の `VideoContent`・Canvas の `CanvasContent`・3D の `WorldContent`・ホストの場面の `HostSceneContent`）・エンジンが描いた SVG の画素の `RasterImage`・枠画像の切り出しの `ImageCrop`（文字は URL のまま）で、命令の参照の欄に中身のある項目だけが持つ。属性の文字列の表（旧 `events`）と、項目の文字に中身を書く形（`raster:`・`crop:`・`texture:`）は無い（番人 `itemAttributeTableStaysGone`。ホストのテクスチャは `HostTextures` だけが答える。M9-3B ②）。資源の URL の種類（`http(s)`・`classpath:`）は `core.net.ResourceUrls` の 1 か所で判定し、`clip-path` の `path()` は算出値 `ClipPath` を作るときに辺の列へ平らにする（`PathEdges`） |
| 層割りと費用 | `MovingLayers`（変形の木の値）が曲線の節の層と祖先の印を持ち、層割り `Layerization` は同じ値から曲線の道（`Paths`。層割りを求められたときに 1 度だけ下りる）を読み、曲線を持たない保つ層（スクロールの中身・`will-change`）の錨への道は `LayerPaths` に持つ（走査はどちらの道も描く範囲の外で飛ばさず、保つ層の中身は層の描き直す範囲でたどる `childCull`。M9-2K）。保つ値打ちは層ごとの型付きの入力 `LayerWorth`（`LayerCost` の画素の種類 9 と項目の数）に置き場の重み `LayerCost.Weights`（CPU・GPU。`LayerStore#costWeights`）を掛けて決める（`Layerization#promoted`）。`SceneLayer` の印は自分を描く `hasSelf`（大きさか外側の影）と節を出す `hasNode`（それか効果・変形・補間）に分け、走査と効果の判定は `hasNode` を読む（M9-2G） |
| 起床と論理のキュー | `LogicLoop` は入れた仕事の数（`pendingWork`。フレームの頼み `postFrame` は数えない）・長さ・待ち時間・処理時間（`stats`）を持ち、値を読むだけの問い（`read`）は仕事を入れない。仕事を片付けるたびに（どちらの実行器でも）ホストが起床の条件 `Wake`（今フレームが要るか・いちばん早いタイマーの期限とその時計）と答え（フォーカス・IME のキャレット）を公開し、`onWake` の口で眠っている窓を起こす。`needsFrame`・`untilWakeMs` は描画の側・`pendingWork`・`Wake` だけを読む。窓（`WindowedView`）は要るときだけフレームを頼み、`WindowApp` は窓のうちいちばん早い起床まで眠る（上限 1 秒は知らせの漏れへの保険）。画像と書体の到着も知らせる（M6a-1） |
| ビューの文脈と寿命 | 面（`EngineSurface`）は作るときに global の差し込み口を写した自分の文脈 `EngineContext(HostServices)` を持ち、翻訳・資源・`@font-face` の登録簿（`WebFonts` のインスタンス）・規則の受け手（`HostServices#fontFaceRules`）・読み手（ホストのものが無ければ `data:` だけ）を足す。描画・入力・読み込みは面の文脈で動き、論理のスレッド・並列のワーカー・資源の非同期の取得も同じ文脈。global を書き換えるのはエンジンの外のホストだけ（`engineModulesDoNotRewriteTheGlobalContext`）。書体の目録（OS の書体の走査結果・開いた書体のファイル）はプロセスで共有する不変の資源で、ビューが持つのは登録簿と解決の結果（`SystemFonts#withWebFonts`）。UI の購読は mount の範囲（`AbortSignal`。`VNode#mount`・`Prop#apply`・`State#onChange(listener, signal)`）が持ち、`watch` は描き直す前に前の範囲を中断する。範囲を渡さない口は文書の寿命（`Document#getLifetimeSignal`。`EngineView` が文書を替える・閉じるときに中断）。導出した状態は購読者がいる間だけ元を購読する（M6a-0） |
| 資源の予算 | 面は `EnderEngine.resourceBudget` の予算（`common.EngineBudget` が `core.paint.budget.ResourcePool` を包む）に描画器ごとの `ResourceAccount` を開き、作り直した描画器も同じ予算で数える。置き場の上限は `ResourceAccount#headroom`（CPU の見積もりは `cpu.screen` に数えた画面を除いて比べる）、削られたら `starve`。GPU の会計は `GpuResources`。返すのは `RenderBackend#reclaim`（描くスレッド・フレームの外。`EngineSurface#frame`・`WindowedView#tick`・`render` の初め）。描画先・アトラス・画像・合成のタイルは返さない分類で、返す求めの理由にしない。GPU の描画器は作り直す CPU の部品へ字形の記憶を引き継ぐ（M9-2J） |
| 要素の定義 | 要素の名前で決まる性質は `ElementDefinition`（`core.dom.element`）だけが持つ。標準は不変の表 `StandardElements`、ホストは文脈の `HostServices#elements` と SPI の宣言で、引く口は `ElementRegistry#of`（名前と `input` の `type`）。箱は作るときに 1 度だけ引いて `BoxNode.def` に写し（`sameLayoutInput` の比較に入る）、`SceneLayer.def` も箱から写す。描画・当たり判定・レイアウトは名前を読まない（番人 `dom-tag`）。CSS の既定は `ua.css`（`display` の宣言の無い要素は初期値の inline）。見た目の部品は `def.part()` で `BoxItemPainter` が部品の関数（`NativeControls`・`ControlPainter`）へ分け、関数は原始的な命令（`RECT` と箱に相対の図形 `ItemFigure`、並べ方 `TextBlock` を持つ文字、枠）だけを出す。描画器は部品を知らない（M9-3C ②） |
| 当たり判定・ホイール | `SceneHitTest` は描画（`SceneTraversal`）の段の順を後ろから読む 1 つの走査で、当たり判定とホイールの的の列挙（`HitScratch.scrollMode`。自分の当たりの代わりにスクロールできる箱を集めて止まらない）を兼ねる。子が受ける切り抜きは `ClipScope`（流れの子は親の子の切り抜き、絶対・固定配置の子は包含ブロックの層の子の切り抜き、Top Layer は受けない。包含ブロックかは `ClipScope.containsOof` の 1 か所で、描画の `WalkSupport.clipForChild` も読む）: 当たり判定は点が切り抜きの中かの真偽を、包含ブロックになれる層で外側と値が違うときだけ繋ぐ不変の列で持ち、外の層は自分に当たらず、通す列を受けた層（`passesOof`）だけが子孫へ下りる。重ねの文脈のスクロールコンテナのスクロールバーは `ScrollbarOrder.firstEscaper`（描く順で最初の外へ逃げる子）の前に描き、当たり判定はその子の直後に調べる。入力に固有の判定（`pointer-events`・`visibility`・`inert`・スクロールできるか）は候補を選ぶ所（`SceneHitGeometry.hitSelf`・`ScrollInput.firstMovable`）だけ（M9-2D） |

<a id="phases"></a>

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
| **M3f 残・M7-0** | 補間継続、取得側での画像復号、GC と構造ゲートの適正化 | 記録 11 |
| **M7・M8-1〜9** | CSS 生成・無効化、論理座標、行・書体、段組、グリッド・表。2026-12-11 に当時の M8 ゲート通過 | 記録 11 |
| **M9-1・M9-2 ①** | 祖先クリップ、根の合成、影、カリング、差分、GPU での兄弟の合成、OOF を途中の重ねの文脈へ渡す処理 | 記録 11・§2.4 |

<a id="roadmap"></a>

### 3.1 残作業の優先順位

**番号順に実施する。** 「独立」の段は M8・M9 と並行して進める（MOD の分離の M6a-2〜5 はこの表の順。決定 DL）。 §3.3〜3.6 はレイヤー別の設計。段の記号は既存参照を維持し、順番はこの表で決める。M9-2 ① は実装済み。旧 M9-2 ② の分割後に H・I・J を追加した。2026-12-14 に、担当の段の無かった性能の項目（§1.6）を M9-2K・M8-14 に、WPT の不合格のうち実装済みの機能の不整合（§1.7）を M8-15〜20・M7-8 に割り当てた。M8-15〜20・M7-8 は M9 に依らない。同日、要素の扱いを登録表へ移す M9-3C を足し、M9-2G の次に前倒しした（決定 DM。M9-3B が描き直す描画器を先に部品から切り離して 2 度書き直さず、性能の段・WPT の段の修正を部品の食い違いの無い土台の上で進める）。2026-12-15 の再監査（§1.8）で M9-3D・M6a-6・M8-21・M6g-1・M8-22・M9-5 を足した: 使い回しと補間の土台になるフレームの不変を先頭に置き、M8-17・M8-19 が同じクラスを 2 度直さないよう M8-22 を WPT の段の前に置く。alpha（M6a）は M9-4 と M6a-6 が済めば出せ、WPT の段を待たない。共通の完了判定は [§4.1](#checks)。

| 順 | 段 | 成果と完了の判定 | 状態 |
| ---: | --- | --- | --- |
| 1 | [M6g-0](#m6g-0) | 比較条件・再現文書・測定区間を固定し、開発機で初期値を採る | 完了（2026-12-13） |
| 2 | [M8-10](#m8-10) | 子断片の配置情報を親に渡す。対象の消失・重複が 0 | 完了（2026-12-13） |
| 3 | [M9-2A](#m9-2a) | Top Layer の所属・順序を一元化。CSS 整数の精度を保持 | 完了（2026-12-13） |
| 4 | [M9-2H](#m9-2h) | GPU 作業層の寸法別再利用・予算判定・回収を一元化 | 完了（2026-12-13） |
| 5 | [M8-11](#m8-11) | Grid の dense 探索を改善し、空の auto-fit 列とグリッド線を修正 | 完了（2026-12-13） |
| 6 | [M7-7](#m7-7) | 兄弟を対象にする `:has()` の無効化と候補探索を改善 | 完了（2026-12-13） |
| 7 | [M8-12](#m8-12) | 前回断片との照合を共通化。順序変更時も先頭からの再探索を解消 | 完了（2026-12-13） |
| 8 | [M9-2B](#m9-2b) | 経路の振り分けと計測。兄弟数に対する二次探索・二次確保を解消 | 完了（2026-12-13） |
| 9 | [M9-2C](#m9-2c) | 位置・効果と描画順を分離。深い OOF、インライン、sticky の欠落を修正 | 完了（2026-12-13） |
| 10 | [M9-3A](#m9-3a) | 合成と費用判定に必要な視覚値を型付きにする | 完了（2026-12-13） |
| 11 | [M9-2D](#m9-2d) | 描画・ヒット・ホイールで順序とクリップの決定元を共有 | 完了（2026-12-13） |
| 12 | [M9-2I](#m9-2i) | 背景効果の依存範囲を伝播し、無関係な全面再描画を解消 | 完了（2026-12-13） |
| 13 | [M9-2E](#m9-2e) | CPU/GPU の保持拒否と再評価を共通化。入力の履歴による誤った拒否を解消 | 完了（2026-12-13） |
| 14 | [M9-2F](#m9-2f) | スクロールを共通の保持層に移し、旧 2 型を削除 | 完了（2026-12-14） |
| 15 | [M9-2J](#m9-2j) | CPU・GPU と複数ビューの資源予算、低メモリ時の回収を統合 | 完了（2026-12-14） |
| 16 | [M9-2G](#m9-2g) | 重複走査を削減。CPU/GPU 別の費用モデルと座標境界を確定 | 完了（2026-12-14） |
| 17 | [M9-3C](#m9-3c) | 要素定義の登録表を作り、標準とホストの要素を同じ形で登録する。描画・当たり判定・レイアウトの要素の名前の読みと、描画命令の部品の種類を 0 にする（決定 DM） | 完了（2026-12-14） |
| 18 | [M9-2K](#m9-2k) | スクロール・補間・字形の描く費用（Chrome 比の draw）を内訳から削り、`scrolllive` の退行を戻す | **完了**（2026-12-14）。①・②・③・補間の終わりの全面・層の出入りの全面・P2。残る静止のアニメーションの GL と画像の縮小はスパイクで決める |
| 19 | [M8-13](#m8-13) | 文字サイズ変更の一時確保と計算を測定し、支配的な箇所を削減 | 完了（2026-12-15）。成形を要約と要る字形の集合で飛ばし、語の幅を範囲で引く。Chrome 比の cpu 0.37〜0.77 |
| 20 | [M8-14](#m8-14) | hover・幅・文字の変更で解き直す要素と組み直す箱を減らす（Chrome 比の styleLayout） | 完了（2026-12-15）。解き直す要素の数は全ての場面で Chrome と同じ。リサイズが全ての要素を解き直していたのを直した。要素あたりの費用と行の前処理は M9-5 |
| 21 | [M9-3D](#m9-3d) | 確定したフレームから DOM への参照をなくす。番号と `id` を箱で確定し、`id` だけの変更も伝える（決定 DN） | 完了（2026-12-15）。箱が番号と鍵を写し、描画・レイアウトの DOM の参照 0 |
| 22 | [M6a-6](#m6a-6) | 公開の面の欠陥: DPR の伝播、動画の寿命と起床、文字の切り捨て、夜間の WPT 全件 | 完了（2026-12-15）。DPR は 1 つの口、再生はシーンの一覧で放す、値を切らず深さを DOM API でも断る、夜間に一覧と比べる |
| 23 | [M9-3B](#m9-3b) | 残る視覚値・描画命令を型付き化。ホストの中身を型にして `events` を消し、画像の候補の選択を 1 か所にする（命令の語彙は M9-3C のもの）。背景・枠・画像の WPT の系統（§1.7） | ほぼ完了（2026-12-17）。残りは M9-4 と同時に外す型と、別の生まれの画像で `none` を無視する規則（エンジンが画像の生まれを持たない）。文字指定・① 完了。② はグラデーション・枠画像の辺・`object-position`・影・角丸・線種と色の語・多段勾配の命令・`title`・`events` の撤去（`ItemContent`）・画像の候補の 1 か所・描画の字句の読み直し・DPR の局所の組み直し（2026-12-15）から SVG の要素の `clip-path`・`mask`・`transform-origin`・`transform-box`・グラデーションの敷き詰めの 1 命令・SVG の要素のマスクの層（勾配を含む）と部分木の外の参照・参照先の `<mask>` の中の画像（2026-12-16）・画像の層の敷き詰めの 1 項目と SVG の `<image>`（2026-12-17）まで。残りは M9-3B の節の「残り（②）」 |
| 24 | [M9-4](#m9-4) | 補間の所有者を 1 つにし、`transform` を関数ごとに補間し、描画と当たり判定の時刻をそろえる。描画での CSS 再解析 0 と M9 の完了判定を通す | **着手**（2026-12-17）。①② の始動判定の 1 か所と 7 つの差、⑤ の関数ごとの補間、⑥ の描いた時刻の当たり判定は完了。次は ③・④ |
| 25 | [M8-23](#m8-23) | 窓より長い文書の全体（ビューポート）をスクロールする。ルート・body の `overflow` をビューポートへ伝え、ホイール・キー・アンカー・`scrollTo` で動かし、`fixed` を留め `sticky` を貼る。内側のスクロールの箱と同じ保持層・当たり判定の道に乗せる | 未着手（2026-12-17 に見本で見つけて追加） |
| 26 | [M8-21](#m8-21) | CSSOM の問いが未反映の変更を確定してから答え、全体の索引を作らない（決定 DP） | 未着手 |
| 27 | [M6g-1](#m6g-1) | 計測の補強: 実効 DPR・画素・位置の照合、表・grid・flex の場面、低性能 PC での初回の測定 | 未着手 |
| 28 | [M8-22](#m8-22) | flex・grid・表を塊ごとに使い回し、1 件の変更の費用を総数から切り離す（決定 DO） | 未着手 |
| 29 | [M8-15](#m8-15) | 流れの外の箱の静的位置と縦書きの絶対配置（§1.1 の P1・WPT 548 件） | 未着手 |
| 30 | [M8-16](#m8-16) | 行と文字の整形の不整合（`::first-letter`・改行・空白・行の高さ。WPT 1,105 件） | 未着手 |
| 31 | [M8-17](#m8-17) | 表と表の中の display（applies-to・無名の箱。WPT 367 件） | 未着手 |
| 32 | [M8-18](#m8-18) | ブロックの寸法・比率・直交する書字方向（WPT 886 件） | 未着手 |
| 33 | [M8-19](#m8-19) | flex と grid の揃えと最小の大きさ（WPT 581 件） | 未着手 |
| 34 | [M7-8](#m7-8) | CSS の構文・値・カスケードの不整合（WPT 323 件） | 未着手 |
| 35 | [M8-20](#m8-20) | 段 2 の断片化・包含・錨の不整合（WPT 452 件） | 未着手 |
| 36 | [M9-5](#m9-5) | Chrome 比 1.15 倍を超える残りの場面を内訳から削る（§4.6 の GA の条件） | 未着手 |
| 37 | [M6a・f・j・g・h](#ga) | alpha の公開・公開 API・Wayland・WPT・安全検証・GA。段ごとの前提は §3.6 | 一部完了 |
| 独立 | [M6a-0](#views) | ビューごとの資源と寿命を分離。M9 と独立して先行可能。M6a の前提 | 完了（2026-12-13） |
| 独立 | [M6a-1](#m6a-1) | 静止時の起床、タイマー、入力滞留を改善。M6a-0 と独立して先行可能。M6a の前提 | 完了（2026-12-14） |
| 独立 | [M6a-2](#m6a-2) | core と MOD が互いのファイルを読む結合を断ち、MOD が使う core の内部の型を減らすだけの台帳にする | 完了（2026-12-13） |
| 独立 | [M6a-3](#m6a-3) | Minecraft 固有の要素・CSS・書体・名前空間・設定を MOD へ移す。CSS は MOD が渡す利用者のスタイルシート。前提は M6a-2 | 完了（2026-12-13） |
| 独立 | [M6a-4](#m6a-4) | Bulix への改名と成果物の構成。M9 を待たず、短く並行作業を止めて 1 組のコミットで行う。前提は M6a-3 | 未着手（並行。段の途中に挟まない） |
| 独立 | [M6a-5](#m6a-5) | エンジンを `bulixengine/bulix` へ切り出す。§3.6 の条件がそろったとき（M9・GA を待たない） | 未着手 |

### 3.2 凍結した例外

M3f と M7-0 の移行は完了した。下表は `static-state-classification.txt` にあるプロセス共有の一時的な記憶。追加せず、最後の読み手を移した段で削除する。

| 例外 | 中身 | 消す段 |
| :--- | :--- | :---: |
| `CssSyntax#VALUE_CACHE` | 値の文字列 → 字句の木（256 件・512 字まで）。外すと `costGate` の 7 行が 5〜24% 遅れた（2026-12-15。`surface_test scroll` +23.7%・各文書の `open` +8〜11%）。測った読み手は、宣言の値を型にする `TypedValues.parse(id, text)`（字句の木から型を作る口が型ごとに要る）・`style` 属性の宣言の列・`ValueComputer.finishValue` の `currentcolor` と単位の絶対化・補間の `AnimationParser`（`transition` は算出値の `Style` ごとに `TransitionStarts#of` が読む。M9-4 ① で描画の側の別の表 `SHORTHAND_TRANSITION_CACHE` は消した）・`TransformList.of`・`BoxAnimation` の keyframes（M9-4）・`var()` の置換と `@media` の入口 | M9-3B・M9-4 |

<a id="fixes"></a>

### 3.3 M7　CSS の生成・照合・無効化

M7-1〜6 は完了。CSS の追加は `PropertySpecs` を起点にする。M9-2A の整数、M9-3A/B の視覚値、M9-4 の補間は、文法・生成先の格納型・算出値・シリアライズ・下流の読み手を一組で検査する。生成物への手修正を禁止する。

<a id="m7-7"></a>

#### M7-7　兄弟を対象にする `:has()` の探索

1. 相対セレクタの解析時に、直後の兄弟、後続の兄弟、部分木を含む複合条件を区別する。単純な `:has(+ .active)` は次の要素だけを調べる。テキストを飛ばし、`+ .a .b` や `+ .a ~ .b` に同じ短縮を適用しない。
2. 候補の列挙を一致時に打ち切れる形にする。無効化も同じ範囲から導く。単純な `+` は変更した要素の直前の対象を、挿入・削除では変更前後の隣接関係を扱う。
3. 単純な `~` で多数の先行兄弟を再照合するときは、同じ親・同じ条件につき後ろから一度だけ調べる。後続の一致の有無を利用し、現在の要素自身は含めない。作業情報はそのスタイル計算内で破棄する。

**完了条件**　500・1,000・2,000 件の末尾のクラス切替で、単純な `+` は隣接候補だけを照合し、単純な `~` の候補訪問は兄弟数に比例する。一致なし、複数一致、間の文字、疑似状態、挿入・削除、複合条件で全再計算と一致する。実際に表示が変わる先行兄弟の更新を省かない。

**実装（2026-12-13・完了）**

- **候補の絞り込み**　`SelectorMatcher.matchesRelative` が相対セレクタの形で候補を決め、一致した所で止める。`+` だけの連なりは（複合の数）個後ろの要素 1 つ（文字の節は飛ばす）。兄弟の結合子だけ（`+ .a ~ .b`・`~ .a + .b`）は後続の兄弟だけで部分木へ降りない。`>` で始まり残りが兄弟の結合子なら子だけ。子孫・子を含む（`+ .a .b`）ときだけ部分木。`~` の境界の判定は先行する兄弟をたどらず、同じ親の中の位置で比べる。旧 `forEachCandidate`・`visitSubtree` は削除した。
- **単純な `~` の作業域**　`SiblingHasScan`（`core.css.model`）が、同じ親・同じ相対セレクタにつき X に一致する最後の子の位置を後ろから 1 度だけ調べて持ち、持ち主の答えは「その位置が持ち主より後ろか」。`ContainerScope` が `StyleSource.beginPass` で作り `endPass` で捨てる（1 回の箱の木の組み立ての中だけ。`StateLookup.siblingHasScan` は他の照合では null）。`cross-frame-state.txt` は `NONE`。
- **無効化**　`InvalidationScope` の先行する兄弟を真偽値から数 `precedingSpan`（`+ X` は 1、`+ A + X` は 2、`~` を含めば限りなし）にし、`StyleInvalidation` は近い方からその数の要素だけを台帳へ書く。`+` の外側の兄弟の結合子は 1 段ずつ減らし、尽きたら従来どおり文書全体。`NonLocalReach` は限りなく歩いた兄弟を 1 回の台帳の読みの間だけ覚えてそこで止まる（台帳に兄弟が並ぶと、節ごとに先頭まで歩いて二乗だった）。
- **試験**　`SiblingHasInvalidationTest`（2,000 個の兄弟の末尾の切り替えで台帳が兄弟の数に比例しない〈修正前 2,003 件〉、9 種の相対セレクタ × 一致なし・複数一致・間の文字・`:checked`・兄弟の中の子孫・挿入・削除の 12 手を `FrameOracle` で比べる）、`SiblingHasScanTest`（`+` は持ち主ごとに 1 個、`~` の訪問は件数に比例、答えは作業域なしの照合と一致）、`NonLocalReachWalkTest`（限りの無い歩きの数が件数に比例）、`InvalidationScopeTest`（`preceding1`・`preceding2`）。変異（`~` の作業域を外す・`+` で後続を全て見る・歩きを止めない）でそれぞれ落ちる。WPT は増減なし。
- **計測**　§4.5 の負荷（`AuditLoads.siblingHas`）の交互 3 回の中央値（開発機）。500 / 1,000 / 2,000 件で `:has(+ .active)` 1.66 / 4.07 / 11.49 → 0.26 / 0.22 / 0.20 ms、`:has(~ .active)` 3.23 / 12.03 / 49.94 → 1.74 / 2.03 / 2.08 ms、`i.active` 0.30 / 0.26 / 0.25 → 0.30 / 0.29 / 0.20 ms（変わらず）。`~` は表示の変わる先行する兄弟を全て解き直す（省かない）。

<a id="m7-8"></a>

#### M7-8　CSS の構文・値・カスケードの不整合

[§1.7](#wpt-audit) の段 1 で、実装済みの名前だけで書かれた構文・値の系統（323 件）を直す。進め方と完了の判定は [M8-15〜20 の共通](#m8-wpt) に従う。

- **系統**　CSS2/syntax 66（`@charset` 34・文字コード 8）、CSS2/css1 56、css-variables 55（宣言・参照・`@supports` の中の参照）、css-color 60（古いシステム色の別名 deprecated-sameas 23）、css-values 29、css-conditional 20、css-cascade 9、CSS2 の lang・属性の既定値のセレクタ。
- **文法の変更**　`PropertySpecs` と文法の表を起点にし、生成物を手で直さない。文法を変えたら `WptParsingRatchetTest` に加えて `:core:wptTiers` も回す（文法の厳しさの変更は reftest を落とすことがある）。

**完了条件**　M8-15〜20 の共通に加え、構文・算出値の合格（§4.3）が後退しない。

### 3.4 M8　配置の正しさとレイアウト費用

<a id="m8-10"></a>

#### M8-10　行内の子断片から未解決の配置情報を渡す

**再現テストを先に書く。** §1.1 の原子的インライン 3 種の親 × 2 種の子を `opacity:1` と `.5` で検査する。前者は配置の消失を検出する M8-10 の判定、後者は経路と効果まで検査する M9-2C の判定に使う。

1. `InlineLineBuilder` で直接の `InlineItems.OOF` と原子内部の未解決の子を区別する。原子の測定中や折り返しの試行中には登録しない。
2. `InlineSpans.atoms` で Bidi、揃え、ベースライン、相対配置を反映した位置が確定した後、各原子の `frag.pending` を行の持ち主へ渡す。行の原点と親の inset を二重に足さない。静的位置・揃え・経路・文書順を保つ。
3. `OutOfFlow.Pending.lift` と `OofPath` を基点に、子の論理位置と経路を親へ移す処理を共通化する。原子自身が包含ブロックとなって解決済みの子は渡さない。書字方向の変換は既存の境界で行う。
4. Block、Flex、Grid、Table、段組の受け渡しも同じ契約で検査する。整形ごとに位置を決め、共通部分だけを共有する。列分割で必要な複数の断片は区別する。

**完了条件**　直接の子と原子内の子が混在しても、対象が正しい包含ブロックへ一度ずつ届く。不透明度 1 の場合に白地の非白色 1,600 画素、位置、ヒット先を確認する。改行、RTL、縦書き、相対配置、原子が包含ブロックになる場合、部分更新後の再利用で消失・重複がない。

**実装（2026-12-13・完了）**

- **受け渡し**　`InlineLineBuilder.atom` は置いた原子のうち `frag.pending` を持つものを、その時の直接の OOF の数（文書の順の差し込み位置）と外側で開いている箱とともに記録するだけにする。測定と折り返しの試行は登録しない。`newLine` で `InlineSpans.atoms` が並べ替え・揃え・ベースライン・相対位置の後の位置を決めた後、`InlineSpans.liftAtoms` が行の左端と上端に原子の位置を足して `Pending.lift` し、開いている箱を `through` で道に足す。原子の内容ボックスの inset は原子の断片の静的位置が含むので足さない。原子が包含ブロックなら、置いた分は `pending` に無い。
- **他の整形**　ブロック・flex・グリッド・表・段組は以前から子を置いた位置で `lift` していた。同じ契約を `OofThroughAtomTest#everyFormattingContextDeliversTheBoxOnce` で検査する。`text-wrap: balance` は原子の中の OOF があっても組み直す（各回の結果が渡し直す。直接の OOF は従来どおり組み直さない）。
- **試験**　`OofThroughAtomTest`（包含ブロックへの到達回数と位置: 原子 3 種 × absolute / fixed、静的位置、文書の順、2 行目、RTL、縦書き、相対配置の原子、入れ子、balance、増分と全組みの一致）と `OofInAtomicInlinePaintTest`（§1.1 の 6 通りの 1,600 画素・角の位置・当たり判定、不透明度 .5 の配置の保存）。修正前は 14 件中 13 件、4 件中 4 件が失敗した。WPT は段 1 +3（`static-inside-inline-block`・`baseline-of-scrollable-1a`・`positioned-grid-items-019`）、段 2 +1（`contain-paint-ignored-cases-ruby-containing-block-001`）、後退 0。
- **残り**　~~不透明度 .5 の原子の中の箱は今も不透明の青~~（M9-2C ① で解消。同じ文書で `#8080FF` ±3 を検査）。調査で見つけた直接の OOF の静的位置のずれは §1.1 に未割り当ての P1 として載せた。

<a id="m8-11"></a>

#### M8-11　Grid の占有表現・dense 配置・auto-fit

**空き探索とトラックの折り畳みを別々に検証する。**

- **空き探索**　通常規模の行は 64 列ごとにビット列を持ち、空きのない区間を飛ばす。単一セルなら最初の空き、複数行・列にまたがる場合は対象行に共通する連続した空きを探す。列方向の自動配置でも軸の規則を揃える。大きな暗黙グリッドは疎な行・区間で扱い、最大座標まで一括確保しない。
- **dense の順序**　最初の空きに戻る意味を維持する。幅広の項目が入らなかった穴は後の小さい項目に残す。埋まった行を毎回先頭から走査せず、候補を狭める。通常配置では既存のカーソルと開始位置の制約を保つ。
- **auto-fit**　明示グリッドの線番号、実寸、gap を区別する。空の繰り返しトラックが全数でも幅と隣接する gap を潰し、線番号・名前と座標の対応を残す。絶対配置の子だけではトラックを使用中にしない。最低 1 列を要求する内部処理が表示上の幅を復活させないようにする。

**完了条件**　§4.5 の均等な単一セル系列で候補訪問と一時確保の二次増加を解消する。空の 300px 幅の Grid で `repeat(auto-fit,100px)` の 3 列の幅はすべて 0、`position:absolute;grid-column:2/3;left:0` の子は x=0。部分的に空、span、名前付き線、負の線番号、縦書き、subgrid も `GridPlacementTest`・`GridAutoFitTest`・`GridOutOfFlowTest` で検証する。

**実装（2026-12-13・完了）**

- **占有表**　`GridOccupancy`（1 回の配置の間だけの作業域）が、自動配置の伸ばす軸の 1 本（lane。行の向きなら行、列の向きなら列）ごとに、もう一方の軸の位置を 64 個ずつの `long` に持つ。lane は開番地法の表で引き、遠い座標の項目があっても最大の座標まで一括で確保しない。空きの探索は埋まった語・空の語を 1 度に飛ばし、複数の lane にまたがる項目は共通する空きを探す。旧 `HashSet<Long>` と lane のカーソルの `HashMap<Integer,Integer>` は削除した。
- **dense**　占有は増えるだけなので、ある lane に幅 w の空きが無ければ以後も無い。位置を問わない探索は幅ごと、位置を固定した探索は（位置, 幅）ごとに、先頭から続く入らない lane の次を覚え、毎回 (0, 0) から調べ直さない。最初の空きへ戻る意味と、幅広の項目が入らなかった穴を後の小さい項目に残す順は変えない。dense でない配置のカーソルと固定位置の規則も従来どおり。
- **auto-fit**　全てのトラックが空でも潰す（以前は全て空なら潰さず、最低 1 列を残した）。`GridFlow` の列の数の下限 1 と `place` の下限 1 を外し、空の Grid は 0 本。使用中の判定は項目のまたぐ範囲の差分の配列で、項目数 + トラック数に比例。線の番号と名前は従来どおり潰す前の番号で解いて `mapLine` で写す。絶対配置の子は流れの項目に無く、トラックを使用中にしない。
- **試験**　`GridOutOfFlowTest`（全て空の列・行・縦書き・名前と残るトラック・負の線・subgrid が占めるトラック。修正前は 5 件中 3 件が失敗）、`GridPlacementTest`（dense の穴埋め、狭い穴を残す、列の向き、固定列、5,000 行目の項目）、`GridOccupancyTest`（セルを 1 つずつ調べる参照との乱択の一致、§4.5 の系列と固定位置の系列で訪問が件数に比例）、`AuditLoadsTest`（空の auto-fit の負荷が期待どおり）。WPT は段 1 の css-grid +2（`grid-positioned-items-implicit-grid-001`・`grid-positioned-items-padding-001`。トラックの無い空の Grid が 0 列になったことと、全て空の auto-fit の潰し）、後退 0。
- **計測**　§4.5 の負荷の交互 3 回の中央値（開発機、JVM の制限なし）。dense のレイアウト p50 は 500 / 1,000 / 2,000 件で 7.93 / 35.52 / 129.31 ms → 1.09 / 1.86 / 5.10 ms、確保は 14.56 / 52.12 / 196.80 → 4.30 / 8.36 / 16.57 MB / フレームで、dense でない row と同じ水準。row は別の交互 3 回で 1,000 / 2,000 件 1.93 / 5.24 ms → 2.03 / 5.07 ms（雑音の範囲）。row の 1,000 件から 2,000 件の伸びが件数比より大きいのは前回断片の照合（M8-12 で解消）。

<a id="m8-12"></a>

#### M8-12　前回の子断片を探す処理

`FlexFlow.indexOf` の位置ヒントを参考に、順序が変わらない場合は同じ位置から照合する。ずれた場合だけ前回の並びから節の同一性と疑似要素をキーに候補を索引化する。同じキーに複数断片がある場合は断片化の文脈と出現順を維持し、同じ候補を誤って二度割り当てない。索引は親を組む間だけ使い、再利用の可否は既存の `LayoutCache` の鍵で判定する。

**完了条件**　Grid の幅変更、先頭への挿入、削除、`order` 変更で前回候補の探索が二次にならない。疑似要素・段組でも増分と全組みが一致する。Flex・Table には照合条件が同じ部分だけを適用し、小規模な並びの確保を増やさない。

**実装（2026-12-13・完了）**

- **共通の作業域**　`PriorChildren`（1 回の親の整形の間だけ持つ。`cross-frame-state.txt` は `NONE`）が、親の前回の断片が持つ子の並びから今の子の前回の断片を引く。鍵は `PriorChildren.same`（節の同一性と疑似要素の種類）。順序が変わらなければ直前に当たった次の位置で 1 回の比較で当たり、外れたときだけ前回の並びを鍵で引く開番地法の `int[]` の表を 1 度作って以後はそれで引く。同じ鍵の断片（持ち主の節を共有する匿名の表の箱、断片化で並ぶ同じ箱）は出現順に 1 つずつ渡し、渡した断片は二度渡さない。比べた回数は `LayoutCache.Stats.priorVisits`。
- **使う所**　グリッド・flex の項目（旧 `GridFlow.indexOf` の先頭からの探索と `FlexFlow.indexOf` の位置の手がかり＋先頭からの探索を削除）、流れの外の箱の並び（`OutOfFlow.layout` は包含ブロックごとに 1 つの作業域を受け取り、`GridOutOfFlow` は箱ごとに置いても 1 つを共有する。`AnchorPlacement` は自分の前回の断片を受け取る。旧 `OutOfFlow.priorOf` を削除）、段組のスパナー（旧 `ColumnFlow.priorOf` を削除）。legend と外側のマーカーは親ごとに 1 度だけ引くので表を作らない `oofOnce`。ブロックの流れの `BlockFlow.Cursor`（チャンクの範囲と先読み 8）と表の `TablePriors`（箱の同一性を先に引く）は照合の条件が違うので述語 `same` だけを共有する。
- **試験**　`PriorChildrenTest`（グリッド・flex・流れの外の箱の各 500 / 1,000 / 2,000 件で、幅の変更・先頭への挿入・先頭の削除・`order` で末尾を先頭へ・半分を逆順の 5 手の比べる回数が子 1 個あたり 8 回以下、ゼロから作った結果と一致。同じ鍵の断片を出現順に 1 つずつ渡し二度渡さない）、`PriorChildrenReuseTest`（グリッド・dense・flex・ブロックの流れの外の箱で挿入・削除・`order`・幅の 12 手をゼロから作った結果と比べる。段組のスパナーは変わらなければ組み直さず、挿入・削除で一致）。変異（先頭から探す・手がかりの後に先頭から探す・使用済みを付けない）でそれぞれ落ちる。
- **計測**　交互 3 回の中央値（開発機、JVM の制限なし、`-Denderframe.threads=1`。親の幅を 380 / 390px で往復）。§4.5 の Grid の row（`AuditLoads.gridFlow`）のレイアウト p50 は 1,000 / 2,000 件で 1.73 / 3.89 → 1.64 / 2.06 ms、確保は 8.6 / 17.1 MB / フレームで変わらず。`position:relative` の下の absolute（2×2）1,000 / 2,000 個は 1.09 / 2.48 → 0.52 / 0.71 ms。WPT の増減なし。

<a id="m8-13"></a>

#### M8-13　全体の文字サイズ変更と短寿命の確保

`varied-list-2000` の 15px / 16px 切替を基準に、箱の木、内在サイズ、制約、行の整形、シーン生成の確保量・回数を `StageProfiler` と JFR で分ける。大きい箇所から、変更のないスタイル群の共有、同じ制約での重複測定の除去、行の作業配列の再利用を試す。画面外の寸法がスクロール範囲や後続位置に必要な場合は正しく計算する。

**到達点（完了 2026-12-15）**

- **内訳**（Arial・1 スレッド・null の描画器・`3fd7dad7`）: 1 フレーム 172 ms のうちレイアウト 161.6 ms で、その 82% が成形（`OtShaper`）。`GposMarks.apply` 51%・`OtLayout.coverage` 39%（自身）・`classOf` 22%。1 フレームに測る呼び出し約 86,500 回・成形 3,911 回（書体の記憶 `positionMemo` の外れ。鍵が大きさを含み、1 つの大きさの 4,250 語が 4,096 組を超える）・43 万字で、成形の結果は 100% が cmap のまま（何も変えない）だった。字あたり 326 ns。JFR の標本は熱いループの外の行に寄るので、成形の時間は字の列を直に測る探りで測った。箱の木の側の確保の上位は `StyleTable.<init>`（確保の 11%）・`Style.<init>`（6%）で M8-14 へ。
- **① lookup ごとの要約**: 表を読むときに lookup ごとの要約（`GlyphDigest`。HarfBuzz の set digest と同じ 3 語の 64 ビットの印）を作り、最初の字が当たり得ない字で副表を引かない（`OtLayout#canMatch`。`Gsub`・`GposMarks`）。GDEF のマークは字形のビット集合（`GlyphSet`）で引く（Arial のマークは範囲が散り、3 語の印では英字を弾けない）。字あたり 326 → 59 ns。
- **② 当たるために要る字形**: 要求ごとの `OtShaper.Plan` に、どれかの lookup が当たるために並びに要る字形を持たせる。1 字で当たる lookup の最初の字と GDEF のマークは 1 つの集合、2 字以上を照らす lookup は最初の字と 2 つ目の字の集合の組（合字の 2 つ目の成分・文脈の 2 つ目の入力・連鎖の後ろ向きの 1 つ目か 2 つ目の入力か先読みの 1 つ目。最大 64 組、読めない形は全ての字。`OtLayout#firstGlyphs`・`#secondGlyphs`）。並びがどれにも当たらなければ成形しない（`OtShaper#untouched`。必要条件だけを見るので結果は変わらず、大きさに依らない）。Arial の `ccmp`（i・j の後のマーク）は連鎖の文脈で、最初の字だけの集合では英文の殆どが成形に回った。字あたり 13.9 ns。
- **③ 幅の記憶と範囲の口**: 書体の記憶の値を、成形した並び `ShapedText` か成形しない並び `Plain`（幅と、描く側が求めたときの送り位置）にし、成形しない並びの幅も覚える。成形の部分を持つまで字ごとの配列を作らない。行を組む側は語を範囲のまま引き（`FontFace#advance(text, start, end, style)`・`TextMemo#get(text, start, end, spec)`。`OutlineFontFace`・`BitmapFontFace`）、外れたときだけ文字列を作る（`TextRun.Metrics#advance`。右から左は今の通り）。
- **取らなかった形**: 大きさに依らない成形の結果の使い回し。`ShapedText` と送り位置を設計単位で持ち描く側を書き直す必要があるが、この文書の文字は 100% 成形の要らない並びで、② の判定は大きさに依らず cmap を 1 度引くだけ。幅は大きさごとに `Plain` で覚える。
- **結果**（交互 A/B。JDK 21・1 スレッド・Arial・`3fd7dad7` の worktree と交互 3 回）: varied-list-2000 の font-size は null の描画器で平均 171.0 → **27.9 ms**、CPU 172.6〜173.9 → **29.3〜31.1 ms**（p95 177.3〜177.8 → 31.6〜41.3・p99 181〜197 → 32.6〜48.5）、GL 172.1〜180.1 → **28.3〜29.3 ms**（p95 176.3〜197.7 → 30.1〜36.5・p99 180.8〜242.9 → 31.2〜41.8）、確保 42.2 → **18.9 MB / フレーム**。large-list-2000 は 21.3 → **4.0 ms**・確保 8.4 → 6.3〜6.5 MB。内蔵の簡易書体（成形しない）は時間が同等（18.7 → 18.7 ms）で確保 20.9 → **16.9 MB**（③ の範囲の口）。保持ヒープ（Arial・200 フレームの後・3 回）は 14.64〜14.67 → 14.70〜14.71 MB（+0.4%。`Plain` の幅）で、`memoryAndLatencyGate` の保持ヒープは上限内。段の内訳（GL・同じ条件）は箱の木 8.85 ms・レイアウト 17.93 ms・シーン 1.05 ms・描く 0.38 ms。
- **Chrome 比**（`pair`・REPS 3・2026-12-15。[BENCHMARK](../BENCHMARK.md)）: cpu は large-list 1.84 → **0.37**・varied-list の GL 4.46 → **0.74**・CPU 4.54 → **0.77**、styleLayout は 2.77 → **0.45**・6.79 → **1.04**・6.87 → **1.07**、draw は 2.74 → 1.52・6.89 → 3.03・2.51 → 1.67。
- **1.15 倍への見込み**: cpu と styleLayout は 1.15 倍以下。varied-list の styleLayout（:core 27.4 ms・Chrome 26.1 ms）の残りは、レイアウト 17.9 ms のうち記憶の照合（`ArraysSupport.mismatch`）12%・② の判定 11%・行の高さの書体の選び（`usedFontExtents`。字ごとの選び）10〜12%・字間の詰め 7% と、箱の木 8.9 ms のスタイルの表の確保（M8-14）。draw は :core の GL 0.36 ms 対 Chrome の `Display::DrawAndSwap` 0.12 ms（区間が違う。フレームの 1% 余り）で、項目 20,386 の走査と組み立てを毎フレーム行う形は静止のアニメーション（M9-2K）と同じ根なので、そこでスパイクで決める。
- **試験**: `ShapingPlanTest`（組の lookup は両方の字が要る・SHY と ZWJ と結合記号は成形へ回す・乱択の並びと機能の組で「当たらない」と判定した並びの成形が cmap と一致・OS の書体〈Arial・Segoe UI・Calibri・Times New Roman・Yu Gothic・DejaVu Sans・Liberation Sans・Noto Sans のうちあるもの〉でも一致・要約に偽陰性が無い・ビット集合が正確）、`RangeAdvanceTest`（範囲で測る幅が部分文字列で測る幅と一致〈成形する書体・簡易書体・Arial、字間、太字、双方向の書式文字、代用対、外れと当たり〉・記憶の範囲の照会）、`OtShaperTest` を `Plan` に直した。2 つ目の字の集合を空にする・GDEF のマークを集合から外す・要約をずらす・字間の数え方を変える変異で落ちる。検証: 全件の `:core:test`、`:core:wptTiers`（HEAD と 20,446 本の判定が全て同じ）、`costGate`・`memoryAndLatencyGate` は上限内。

**完了条件**　段別の上位要因と削減内訳を示し、同じ文書の交互 A/B で確保量が下がり、p95・p99 と保持ヒープが退行しない。作業領域の可変配列を公開済みの断片に残さない。通常操作の暫定予算は全体再整形に流用しない。測り直した Chrome 比と styleLayout の内訳を §4.4 に記録し、1.15 倍への見込みは内訳から導く（導けなければ「スパイクで決める」と書く）。

<a id="m8-14"></a>

#### M8-14　局所操作で解き直す要素と組み直す箱

[§1.6](#performance-audit) の styleLayout が Chrome の 1.15 倍を超える局所の操作を直す: showcase の hover（styleLayout 18.89・cpu 1.52）・幅の変更（2.64・2.72）・文字の変更（cpu 1.31）、直接のスクロール（GL）の large-list 1.40・varied-list 1.77。

1. 今の HEAD で `run-matrix.sh pair` を測り直す（表の値は 2026-12-13）。1.15 倍以下になった場面は外す。
2. 各場面の styleLayout を、スタイルの解き直し（台帳に載った要素の数・照合したセレクタの数）と配置（組み直した箱の数・`LayoutCache` の当たり外れ）に分ける。Chrome のトレースの `UpdateStyle`・`Layout` の要素の数と同じ操作で照らし、多い分を見つける。
3. 範囲が最初に広がった境界（無効化の範囲、配置の汚れの伝わり方、鍵の外れ）で直す。キャッシュ・述語・照合を足さない（§5 の 2・3）。

**到達点（完了 2026-12-15）**

- **件数**（`pair`・3 組・2026-12-15。両側の記録に描いたフレームあたりの件数を足した: 本エンジンは解き直した節と整形の記憶が外れた箱〈`EngineView#restyledNodes`・`#laidOutBoxes`〉、Chrome は `UpdateLayoutTree` の `elementCount` と `Layout` の `dirtyObjects`〈組み直しの印が付いた数で、制約の変化で組み直した子は数えない〉）: 解き直した要素は showcase の hover 2 / 2・large-list の hover 2 / 2・文字 0 / 0・直接のスクロール 0 / 0・幅の変更 1 / 1（:core / Chrome）。配置は hover・スクロールが両側 0（根で記憶が当たる）、文字 9 / 10。幅の変更は showcase 94・large-list 2,005・varied-list 2,290 箱を組み直す（Chrome の印は 5。幅が変われば子は制約の変化で組み直す）。
- **① リサイズの無効化**: 直す前は幅の変更だけが Chrome より多く、1px で全ての要素を解き直した（showcase 402・large-list 2,005）。大きさの変化は解き方の差し替え（`FragmentPipeline#restyleWith`）が視口に依る要素とルート要素だけを解き直す（M2c）のに、ホストのリサイズの予約（`FrameRequests#resize`）が台帳へ節の無い変更（`ChangeKind.ENV`）も積み、箱の木はそれを全体の変更と読んだ。ゲートの場面（`resizeexact`）は `recomputeLayout` を直に呼ぶので見えず、窓・MOD・ベンチの経路だけが全ての要素を解き直していた。台帳に積まず、`ENV` の種類を消した。台帳の変更は起床の合図も兼ねていたので、予約が残る間はホストを起こす（`FrameRequests#resizePending`。以前も間引いたフレームが変更を凍結して消すと、予約が残ったまま窓が眠り得た）。
- **② 計測の駆動**（`CoreTrial`）: ビューの時計が実時間のまま、実時間で詰めてフレームを回したので、リサイズの間引き（直前のレイアウトの 2 倍の時間が過ぎるまで待つ）が掛かり、幅の往復（800 / 799）が打ち消し合って殆どのフレームが幅を変えなかった（showcase は 900 フレーム中 89 回。残りは同じ幅のまま①の全ての要素の解き直しを測っていた）。Chrome は毎フレーム組み直す。ビューの時計（`Clock.Manual`）もフレームの時刻と一緒に 16 ms ずつ進める（60 Hz の窓では間引かれない）。
- **結果**（交互 A/B。`CompareRunMain core`・GL・Arial・既定のワーカー数・`3109edc5` の worktree〈②の計測の直しだけを入れた〉と交互 3 回。styleLayout の p50）: 幅の変更は showcase 0.79 → **0.24 ms**（確保 1.57 → 0.92 MB / フレーム）、large-list 3.38 → **1.39 ms**（5.99 → 4.26 MB）、varied-list 25.5 → **16.6 ms**（19.9 → 8.2 MB）。hover・文字・スクロールは件数が変わらないので変えていない。
- **Chrome 比**（`pair`・REPS 3・2026-12-15。[BENCHMARK](../BENCHMARK.md)）: styleLayout は showcase の幅 2.32 → **0.83**・large-list の幅 0.63 → **0.48**・showcase の文字 0.84、hover は showcase 20.67（CPU 18.67）・large-list 1.89、直接のスクロール（GL）は large-list 2.07・varied-list 1.97、varied-list の幅 **2.12**（前の 1.21 は②の駆動で殆ど幅を変えていなかった値）。cpu は large-list の幅 0.35・varied-list の幅 0.99・showcase の幅 2.61（毎フレーム幅を変えると描き直しが全面になり、draw 4.10）。
- **1.15 倍への見込み**: 件数は全ての場面で Chrome と同じなので、残りは 1 件あたりの費用で、手順 3 の「キャッシュを足さない」の外にある。hover は解く 2 要素の費用（計測の窓では JIT の途中の段。20 万フレームの後は 13〜14 µs で Chrome の約 2 倍）で、前のフレームの算出値の使い回しを足すかを決めるか、1 要素の仕事を削るスパイクで決める。varied-list の幅は、行の前処理を幅に依らず持つ効果をスパイクで決める（走査の 81% には行を組む側の呼び出し〈語を置く・行を閉じる〉も入り、前処理を持てば消える分を内訳から分けられない。§2.3 の鍵と保持ヒープの判断も要る）。スクロールの 3 µs の差は固定の費用。3 件とも M9-5 が受け持つ（§1.6）。
- **試験**: `ResizeContractTest#hostResizeRestylesOnlyViewportDependentElements`（ホストの 1px のリサイズで解き直す節が 6 以下〈文書は 90 節〉、`@media` が替われば全ての要素、どれも `FrameOracle` と一致）・`#throttledResizeKeepsTheHostAwake`（間引いている間も `needsFrame`、時間が過ぎれば反映して一致）。台帳へ積む変異で前者が、起床の条件から外す変異で後者が落ちる。`ChangeLedgerTest#hoverAndResizeReachTheLedger` はリサイズが台帳に積まずフレームを求める形に、節の無い変更の試験は全体の `STYLE` に直した。

**完了条件**　各場面で解き直した要素と組み直した箱の数を件数で示し、Chrome より多い分の原因を直す。交互 A/B で styleLayout が下がり、`costGate`・`memoryAndLatencyGate` が退行しない。増分と全組みが一致する（`FrameOracle`）。1.15 倍への見込みは内訳から導く。

<a id="m8-wpt"></a>

#### M8-15〜20 の共通（WPT の不整合）

[§1.7](#wpt-audit) の系統を段ごとに直す。件数は直れば合格しうる上限で、目標の値にしない。

- **再現が先**　系統ごとに代表の 1 例を、独立に決めた期待値（位置・大きさ・色）の単体テストにする。`-Pwpt.diag` の画像で試験と参照の差を確かめ、書体（Ahem・システムの書体）や画像の読み込みの差と分ける。
- **直し方**　最初に情報が失われた境界で直す（§5 の 2）。規則が 1 つ（Unicode の分類、仕様の式）なら表や式の決定元を 1 か所にする。
- **判定**　直した後に `:core:wptTiers` の全件を回し、新規合格と後退を別々に記録する（相殺しない。偶然の合格が外れたら §4.1 のとおり試験と参照の画像を残す）。`WptSmokeTest`・ゴールデン・`FrameOracle` を緑に保ち、`regression-catalog.txt` に 1 行足す。

**完了条件（各段）**　段に挙げた系統ごとに、原因と直した境界、WPT の増減を記録する。残った系統は原因を書いて次の段か機能計画へ回す。後退 0。

<a id="m8-15"></a>

#### M8-15　流れの外の箱の静的位置と縦書きの絶対配置

- **系統（548 件）**　css-writing-modes の abs-pos-non-replaced-vlr / vrl 224・-icb- 28、CSS2/positioning（absolute-replaced-width / height 36・absolute-non-replaced-width 10 ほか）、css-align/abspos、css-grid/abspos、css-flexbox/abspos、css-position（行の中の箱 11・static-position 9）。
- **§1.1 の P1**　行の中の直接の流れの外の箱の静的位置が、行の揃え・float を避けた左端を含まず 0 になり、文字の後ろの箱がブロック化する。これを先に再現テストにし、縦書きの系統（inset が auto の箱を静的位置に置く）と同じ原因かを確かめる。
- 静的位置は CSS 2.2 §10.3.7・§10.6.4 の仮の箱で決め、M8-10 の受け渡し（`Pending.lift`）に載せる。書字方向の変換は既存の境界（M8-2）で行う。

<a id="m8-16"></a>

#### M8-16　行と文字の整形の不整合

- **系統（1,105 件）**　`::first-letter` の句読点 303（Unicode の Ps・Pe・Pi・Pf・Po を最初の文字の前後に含める）、改行の規則（css-text/i18n の line-break の開き・閉じ括弧類 117、line-breaking 23、word-break、hyphens）、空白の処理（css-text/white-space 96・CSS2/text 21）、text-align・text-transform・shaping、行の高さ（CSS2/linebox 46）、生成内容・カウンタ・マーカー（CSS2/generated-content・lists・css-lists・css-pseudo）。css-overflow/line-clamp の 24 件は `-webkit-line-clamp` を使う。`-webkit-` の互換は段に入れない方針（tiers.txt）なので、分母から外すかは M6g ② で決め、この段では直さない。
- 行分割が変わると画素のゴールデンが変わる。書き直しは人が確かめる。

<a id="m8-17"></a>

#### M8-17　表と表の中の display

- **系統（367 件）**　`*-applies-to`（CSS2 の backgrounds・borders・fonts・normal-flow などの「全ての要素に効く」を display の値ごとに試す。`table`・`table-column`・`table-*-group`・`table-caption` が多い）、CSS2/tables（table-anonymous-objects 42・fixed-table-layout 14）、css-tables。
- 表の中の箱（列・列の群・行の群）の背景と枠の描く順、無名の箱の生成を CSS 2.2 §17 に合わせる。描く側の変更は M9 の型（`SceneLayer.values()`）を読むだけにする。

<a id="m8-18"></a>

#### M8-18　ブロックの寸法・比率・直交する書字方向

- **系統（886 件）**　CSS2/normal-flow 255（min / max の height・width、%、置換要素）、css-sizing（aspect-ratio 99・contain-intrinsic-size 30・intrinsic-percent-replaced 17）、CSS2/margin-padding-clear、float、css-writing-modes の直交する流れの寸法（sizing-orthog 系）・body からの書字方向の伝播 20・フォーム部品 58、css-overflow、css-ui（box-sizing 19・outline 12）。
- 寸法と基準線の式は `BoxSizing` と `Baselines` に集める（§4.4）。整形ごとに式を写さない。

<a id="m8-19"></a>

#### M8-19　flex と grid の揃えと最小の大きさ

- **系統（581 件）**　css-grid/alignment 141（揃えによる大きさの変化 44・auto の margin・self-baseline 23）、css-flexbox 220（最小の幅・高さ 23・比率を持つ画像 19・ベースライン）、css-grid の grid-items 51・subgrid 33・layout-algorithm 26、css-align。
- 揃えの値（`safe`・`first`・`last` ほか）は実装済み。値ごとの式と、揃えが寸法の解決（stretch の有無）に戻る所を確かめる。

<a id="m8-20"></a>

#### M8-20　段 2 の断片化・包含・錨の不整合

- **系統（452 件）**　css-break 137（overflow-clip 13・transform 13・flexbox 23）、css-contain 123（contain-layout-ink-overflow ほか）、css-anchor-position 119（段組の中の錨 12 ほか）、css-multicol 34、css-ruby 17。
- ruby の注記（`<rt>`）の配置は未実装。`793eda80`（M9-3C ①）で `display: ruby` が block から inline になり中身を描くようになって、試験と参照の両方が描かなかった偶然の一致で合っていた `ruby-base-different-size`・`ruby-bidi-004`（段 2）・`letter-spacing-212`（段 1）が落ちた（2026-12-15 に二分探索で特定。描いた絵で確かめた）。注記の配置を入れてこの 3 本を戻す。
- css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加なので、ここに入れない（[機能計画](ENGINE_FEATURE_PLAN.md)）。

<a id="m8-21"></a>

#### M8-21　変更の直後の位置の問い

[§1.8](#structure-audit) の CSSOM の 2 件を直す（決定 DP）。

1. **確定してから答える**　論理のスレッドの上の問いは、台帳に変更があれば再スタイルとレイアウトを済ませてから答える。フレームの初めと同じ 1 本の経路を使い、問いのための別の経路を作らない。補間の開始・観測者への知らせ・確定（`commitFrame`）はフレームに残し、2 度起こさない。シーンまで組むか断片から答えるかは、初めにスパイクで決める。
2. **変更が無ければ仕事をしない**　続けて読む問いで再スタイル・レイアウトが 0。ほかのスレッドからの問いは、今までどおり確定したフレームから答える。
3. **道で引く**　要素 1 件の位置は `SceneQuery.locate` と同じく親からの道で求め、全層の索引 `BoxLayoutQuery#index` を消す。段組などで 1 つの要素が複数の断片になる場合も同じ答えにする。

**完了条件**　ハンドラ・タイマー・仕事の中で、変更・追加・削除・スクロールの直後の値が次のフレームの後の値と一致する（`offset*`・`scroll*`・`offsetParent`・変形・段組を含む）。読みと書きを交互に並べても全組みと一致する（`FrameOracle`）。`setScrollTop`・`getBoundingClientRect` の 1 件の費用と確保が、行の総数に比例しない。

<a id="m8-22"></a>

#### M8-22　flex・grid・表を塊ごとに使い回す

[§1.8](#structure-audit) の増分の費用を直す（決定 DO）。ブロックの流れの `BoxChunk`・`FlowChunk ==` と同じ仕組みに載せ、整形ごとの新しいキャッシュや使い回せるかの述語を足さない（§5 の 2・3）。

1. **塊の境界**　表は行、折り返す flex は行、grid は行の帯、折り返さない flex は項目の連なり。`rowspan`・複数の行にまたがる項目は境界をまたがせない。境界と鍵を §2.3 に書いてから実装する。
2. **全体の結果を分ける**　列の幅・行の高さ・伸縮・揃えの結果を不変の値にし、塊の入力にする。塊ごとの寄与（列ごとの最小・最大、伸縮の基準の和）は塊の箱が同じなら前の値を使い、全体ではその足し合わせだけを行う。結果が変わらなければ他の塊の断片をそのまま使う。位置だけがずれる塊は、置く位置だけを替える。
3. **描画**　`SceneEmitter` は断片の塊を鍵にシーンの塊を使い回し、見える範囲の塊だけを組む（今は flex・grid・表の塊に鍵が無く、窓も効かない）。表の行・列の背景（`TablePartBackground`）も見える行だけをたどる。
4. 列の幅が変わる、`border-collapse` の隣の枠が変わるなど、全体に効く変更は従来どおり全てを組み直す。表の差が最も大きいので表から始める。時間の目標は内訳を測って決める。

**完了条件**　1,000・4,000・16,000 件の表・grid・flex で、1 件の文字の変更と hover のときに組み直す箱・断片・シーンの層の数と確保量が総数に比例しない。件数の番人と `costGate` の行を足し、変異で落ちることを確かめる。挿入・削除・並べ替え・`rowspan`・`border-collapse`・幅の変更・書字方向で `FrameOracle` と一致する。`memoryAndLatencyGate` の保持ヒープの上限内。WPT の後退 0。

<a id="m8-23"></a>

#### M8-23　文書の全体（ビューポート）をスクロールする

2026-12-17 に見本 `runSvgImage` で見つけた。窓より長い文書は、`html { overflow: auto }` を書いてもホイールで動かない。スクロールするのは `overflow: auto | scroll` の箱だけで、見本は窓を覆う箱（`.scroller`）を置いて避けている。ふつうの HTML をそのまま読むと必ずぶつかる。仕様は CSS Overflow 3 §3.3（ルート、無ければ body の `overflow` をビューポートへ伝える）と CSSOM View（`scrollingElement`・ビューポートのスクロールの口と `scroll` イベント）。

1. **ビューポートをスクロールの箱にする**　ルートまたは body の `overflow` をビューポートへ伝え（`visible` は `auto` として扱う）、伝えた要素自身はスクロールしない。根の箱のはみ出す範囲をビューポートのスクロールの範囲にする。スクロール量は `ScrollState` にビューポートの 1 項目として持ち、内側の箱と同じ保持層（M9-2F）と描画・当たり判定・ホイールの順（M9-2D）に載せる。ビューポートだけの経路を横に置かない（§5 の 7）。
2. **位置**　`position: fixed` はビューポートに留め、`sticky` はビューポートを最も近いスクロールの祖先として扱う。キャンバスの背景はスクロールに従う。
3. **口と入力**　`document.scrollingElement`、根の要素の `scrollTop`・`scrollTo`、窓のスクロールの口（Web API の名前の `scrollX`・`scrollY`・`scrollTo`・`scrollBy`）、`scroll` イベントを出す。アンカーへの移動・`scrollIntoView`・キー（PageUp/PageDown・Space・Home/End・矢印）もビューポートを動かす。スクロールバーの描画とつまみの操作は内側の箱と同じ部品を使う。
4. **費用**　スクロールの 1 フレームは保持層の平行移動で、文書の大きさに比例しない（決定 Y）。
5. 見本の `.scroller` のうち、避けるためだけに置いたもの（`runSvgImage`）を外す。

**完了条件**　窓より長い文書がホイール・キー・アンカー・`scrollTo` で動き、`fixed` が留まり `sticky` が貼り付く。これを `FrameOracle` と CPU・GL・Vulkan の画素の一致で確かめる。`costGate` と `ab-inc-vs-full` に文書全体のスクロールの行を足し、内側の箱のスクロールと同じ桁にする（目標の値は内訳を測って決める）。WPT の css-overflow のビューポートへの伝播・cssom-view のスクロールの系統は後退 0 とし、合格の増分を §4.3 に書く。

### 3.5 M9　描画・シーン・合成・補間

#### M9-2 ① の設計と到達点

包含ブロックと要素の間に重ねの文脈がある場合、経路上で最も内側の該当する層へ OOF を渡す。位置と overflow のクリップは包含ブロックに従い、途中のスクロール量を戻す。経路上のチャンクは窓外でも組み、層の再利用時には経路も比較する。詳細は [当時の設計 §3.5](archive/11_plan_through_m9-2-1.md#oof-design)。

祖先の効果や z-index の局所性が改善した。一方、経路が作られる前の消失、深い位置の順序、インライン・sticky、Top Layer、入力側の例外が残る。これらの解消は以下の段で判定する。

<a id="m9-2a"></a>

#### M9-2A　Top Layer の所属・順序と CSS 整数を分ける

- **所属と順序**　`InteractionChains.topLayerOrder` を唯一の決定元にする。論理側で要素 ID・表示順・種類（modal / popover）を不変の列にし、箱またはシーンの入力へ渡す。所属が変わらず順序だけが変わる再表示も `ChangeLedger` に反映する。閉じる、切り離す、再度開く操作で古い順位を残さない。
- **描画と入力**　通常の重ねの文脈の後で Top Layer を表示順に描く。`::backdrop` は対応する要素の直前に置く。当たり判定は逆順。フォーカスと `inert` は同じ所属と順位に各々の規則を適用する。モーダルより後の popover も扱う。
- **移行**　`SceneLayerProps.topLayer` と `OofRouter.originate` は所属情報を読む。`ua.css` の疑似的な最大 z-index と `TOP_LAYER_Z` による識別を削除する。作者が通常の要素に最大値を指定しても昇格させない。
- **整数**　`StyleGroupGen` で `INTEGER` を独立させ、対応範囲の整数を正確に格納する。`auto` は別の状態として保持し、有効な整数を予約値にしない。字句、`calc()`、丸め、比較、補間端点、公開 API、再直列化まで精度を検査する。`order`・`column-count`・`orphans`・`widows` も監査する。

**完了条件**　§1.1 の両順序と整数境界を固定し、ダイアログの閉鎖・再表示、popover 併用、作者の z-index 上書きでも画素と操作対象が期待値に合う。順序だけの変更で差分描画と全面描画が一致する。

**到達点（2026-12-13 完了）**　`InteractionChains` が Top Layer に積むたびに減らない通し番号を `StateFlags` に振り、所属が変わらず順だけが変わった開き直しも番号の変化として台帳から箱へ届く。番号を使い切ったら積んだ順に振り直して該当の節を台帳に載せる。文書から外した部分木の Top Layer の節は出す（`DocumentLink.detached` → `leaveTopLayer`。HTML の removing steps）。箱は `BoxExtras.topLayer`（描画だけが読む。レイアウトの入力の照合に入れない）、`SceneLayerProps` はその値で所属・重ねの文脈・順の数を決め、描画（`SceneTraversal`）と当たり判定（`HitScratch.sortZ`。Top Layer の段も並べる）は `SceneLayer.compareStackOrder` を共有する。`ua.css` の `z-index: 2147483647`、`TOP_LAYER_Z`、`SceneLayerProps.topLayer(Style)` は削除した。整数は生成器の `Kind.INTEGER`（`long`）で `z-index`・`order`・`column-count`・`orphans`・`widows` を持ち、`StyleReader.integer` が字句を桁落ちなく読み、数式は最も近い整数（半分は正の向き）へ丸め、文法と int の範囲へ収める。検証は `TopLayerOrderTest` 8 件（差分描画と新しいビューの全面描画の画素一致を含む）、`CssIntegerPrecisionTest` 7 件。WPT は段 1・2 とも増減 0・後退 0、構文は `order-computed` +2。残る Top Layer の差は、`position` が static・relative の Top Layer の要素を absolute として扱う規則と包含ブロックを初期包含ブロックにする規則（`ua.css` が fixed を与える既定では現れない）で、M9-2C の位置と描画順の分離で扱う。

<a id="m9-2h"></a>

#### M9-2H　GPU 作業テクスチャの再利用と回収

1. `GpuRenderBackend.acquireLayer` に、グループ・マスク・ぼかし・バッチ分割の作業層の予算判定を集める。再利用可能な候補がなければ、プールが空かどうかにかかわらず、既存の物理容量の総和と追加分で判定する。複数枚必要な効果が途中で失敗したら取得済みの分を返す。
2. 形式・用途・寸法で候補を絞り、物理寸法と有効領域を分ける。近い寸法をまとめる刻みは実測で決める。余白をサンプルしないよう、UV、画面の上下反転、scissor、クリア、フィルタの縁を有効領域に合わせる。縮小ぼかしの中間画像は実際に必要な寸法で確保できるか比較する。
3. 使用中、GPU 完了待ち、再利用可能を区別する。空きの古いものから予算内へ回収し、静止後に不要な寸法を残し続けない。GPU 完了待ちも解放までは予算に含める。毎フレームの同期待ちで回収しない。

**完了条件**　§4.5 の幅変更を往復・反復しても同じサイズ集合で枚数と容量が増え続けず、静止後は規定の回収条件で減る。混在寸法・予算不足・フィルタの途中失敗・画面リサイズ・終了で未解放や二重解放がない。GL と Vulkan の両方で端の画素と CPU への切替を検査する。

**到達点（2026-12-13 完了）**　置き場 `GpuWorkLayers`（`GpuRenderBackend` から分けた。旧 `layerPool`・`allLayers`・`LAYER_VRAM_BUDGET` は削除）が作業層の取得・返却・予算・回収を持つ。物理寸法は使う範囲を軸ごとに 64px へ切り上げ（主の描画先と同じ寸法はそのまま）、1 つの効果が読む層は同じ物理寸法になり座標の定数は 1 組。刻みは §4.5 の往復の負荷で実測した（作った枚数・最大の物理バイト: 刻み 1 は 96 枚・2,385,600、16 は 9・635,904、32 は 6・675,840、64 は 3・442,368、128 は 3・786,432）。RHI の `GpuTexture` に使う範囲（`use`・`usedWidth`・`usedHeight`）を足し、GL・Vulkan の装置はビューポート・鋏・描く範囲・消す範囲・GL の上下反転（写す・読み戻す・送る）を使う範囲で行う（`GpuDeviceContract#aUsedRangeBehavesLikeATextureOfThatSize`）。効果のシェーダーは物理寸法との比（`uUvScale`）と使う範囲の最後の画素の中心（`uUvMax`）で引く。予算はグループを開く前に効果が要る枚数（`GpuEffects.layersFor`）で判定し、足りなければ CPU の層へ切り替える。効果の途中の取得が予算を越えたら空きを古い順に閉じて続け（数える）、装置が作れなければ null（取得済みは呼び手が返す）。閉じた層は `GpuDevice.framesInFlight()`（GL・Vulkan は同期の環の数）のフレームの後まで会計に残し、同期待ちはしない。縮小ぼかしの中間は同じ物理寸法の層の一部（縮めた寸法）だけを使う。必要な寸法で別に取ると寸法の種類が増え、1 組の座標の定数を共有できないので採らない。検証中に、保つ層が層割りを諦めて走査をやり直すとき、捨てた走査の溜めたままの図形と CPU の画素を消し直した描画先へもう一度重ねる不具合を見つけて直した（`openMain`。既存の試験の 30 フレームでも起きていた）。検証は `GpuWorkLayersTest` 6 件（往復・刻み・予算不足・途中で作れない装置・リサイズと終了・二重返却。記録の装置は二重解放と閉じた層の使用で落ちる）、`GlWorkLayerExtentTest`・`VkWorkLayerExtentTest` 各 3 件（刻み 1 との全画素一致・往復の全フレーム・CPU への切替。手順は `WorkLayerExtentCheck`）、`AuditLoadsTest`。シェーダーの縁の制限を外す変異は画素の試験で残る（エンジンの層はフィルターの届く幅の余白を持ち、使う範囲の縁に中身が無い）。縁の意味は装置の契約の試験が見る。

<a id="m9-2b"></a>

#### M9-2B　OOF の振り分けと計算量

1. 共通の包含ブロックに兄弟 N 個、各 1 経路のケースで、比較回数と確保容量を計測する。経路がない場合の費用も記録する。
2. 親の組み立て中に一度、次の子の箱の同一性で経路を分類する。同じ子への順序を維持し、一致件数に応じて領域を確保する。`ArrayList<>(rs.length)` の子ごとの確保を廃止する。
3. `routedAway`、`wants`、`hosts` の再探索も調べる。配置済み判定は断片ごとに行い、同じ箱が複数列に現れる場合を区別する。組み立て用の索引は終了時に破棄する。後続の M9-2C が置き換える経路に永続的な索引を足さない。

**完了条件**　同じ深さで兄弟 N、経路 R の振り分けを O(N + R) にする。複数段では通過した経路の延べ長さを別に数える。§4.2 の系列で比較回数・初期容量の二次増加をなくし、チャンク再利用・窓外の省略・断片化の正しさを保つ。

**到達点（2026-12-13 完了）**　`OofRouter` は子へ渡す項が 5 個以上の層で、項を次の子の箱で分けた表 `OofRouteTable`（箱の同一性の開番地法。同じ箱の項は渡された順に連続）をその層の子を組む間だけ作り、子ごとに引いて受ける項の数だけの列を作る（`wants` も同じ表。4 個以下は並びを比べて数えてから確保）。包含ブロックが通した項は `originate` が `f.oof` と同じ添字に置き、置いたかを断片の添字で引く（同じ箱が複数の列に現れても断片ごと）。経路の無い場合にも二次だった差し込み（旧 `SceneEmitter.insertOof`・`SceneNodes.orderIndex`。流れの外の層ごとに子の並びを先頭から探し、チャンクへ入れるたびに写した）は作業域 `OofOrder` に移した。番号 `at` の層は番号が `at` より大きい最初の項目の前という規則のまま、番号の順に並べて子の並びを 1 度だけ歩き、チャンクは 1 度だけ作り直す（隙間は `at` について単調なので、末尾でない隙間は番号の順。番号の無い層と混ざる末尾の隙間だけ差し込んだ順に置き直す）。同じ隙間に入る層の順は、以前はチャンクの中へ写した層の番号が引けず差し込んだ順になることがあったが、今は常に文書の順。比べた回数と確保した枠の数は `SceneEmitter.routeVisits`・`routeSlots`（試験用）。検証は `OofRouteCostTest` 3 件（4 つの形 × 500/1,000/2,000 個で子 1 個あたり 16 以下・2 倍ごとの伸び 2.5 倍以下・置いた箱の画素の数・主に届かない層 0、幅の往復で最初から描いた面と全画素一致、差し込みの文書の順）、既存の `OofStackingRoutePaintTest`（分割された主）ほか。表を使わない変異と差し込みの位置の変異でそれぞれ落ちる。`costGate` に `oof-siblings-1000 resizeexact`（兄弟の半分が不透明度 .5）を足した（修正前 10.78 MB / フレームで +15% の赤）。当たり判定の `OofRoute.hosts` は主の切り抜きの外の点でだけ子 × 項を比べる（M9-2D で経路の例外ごと消す）。

<a id="m9-2c"></a>

#### M9-2C　描画順と位置・クリップ・効果・スクロールを分離する

`DisplayScene` の中で、描画単位が依存する参照を明示する。論理レイアウトの親子関係は `LayoutFragment` に残す。以下は目標とする関係で、型名と格納形式は試作で確定する。

```text
LayoutFragment + 最新の BoxNode + Top Layer の表示順
  └─ SceneEmitter → DisplayScene
       ├─ 描画順          重ねの文脈、描画段階、同順位の順序
       └─ PropertyTrees
            ├─ Transform  位置の基準と座標変換
            ├─ Clip       切り抜きの形とその座標系
            ├─ Effect     opacity、filter、mask、blend の合成範囲
            └─ Scroll     追従するスクロールとビューポート
```

- **継承規則**　絶対・固定配置は包含ブロックから位置の基準を得る。途中の祖先の `overflow` が及ばない場合でも、その祖先の `clip-path` や不透明度が必要なら適用する。変形で固定配置の包含ブロックが変わる場合、sticky の移動、アンカー追従を個別に検証する。
- **順序**　深い OOF の位置を、途中の流れの子の末尾に丸めない。重ねの文脈内で同順位の兄弟の前後を表現する。インラインが複数行に分かれる場合や段組では、元の要素と各断片を区別し、効果の重複を防ぐ。
- **データ量**　参照先が変わる所にだけ節を作る。描画単位は親と同じ参照を共有し、必要な ID はチャンク単位の不変の配列に詰める。全画面分の平坦な命令列を毎フレーム作らない。前回の部分木を共有する場合、参照先も有効であることを保証する。
- **切替**　まず深い OOF、固定配置を含むスクロール、大量の窓外の行で試作する。以前の「最も内側のブロックへ置く」案は窓外の再構築、スクロール集約の阻害、WPT スモーク 5 件の後退で取り下げた。同条件で比較し、移行した範囲の座標の引き戻しや経路補正は同じ段で削除する。

**完了条件**　§1.1 のインライン・sticky と M8-10 の半透明ケース（白地に 1,600 画素、内側は丸めを考慮して `#8080FF` 相当）、深い OOF の前後、クリップ外へ出る子、段組、入れ子のスクロールが正しい。`mix-blend-mode-root-element-group` は試験と参照を個別に検査してから合否を判定する。窓外の全行を組まず、部分描画・ヒット・再利用・保持ヒープに退行がない。

**到達点（① 2026-12-13）**　流れの外の箱の位置を、受けた層からの引き戻しと途中のスクロールを戻す補正（旧 `AnchorScroll.undone`）で決めるのをやめ、置いた層（包含ブロック）の子の原点を基準にした。基準が要るのは間の層が動く（スクロールコンテナ・sticky の箱がある）項だけで、項は `OofBase`（置いた層の箱と、その子の座標の位置）を持ち、置いた層に `FLAG_PLACES_OOF_AWAY` が立つ。描画・当たり判定・CSSOM の問い（`WalkBox`・`PlacedLayer`・`SceneHitTest`・`SceneHitGeometry`・`SceneQuery`）は、その層の子の原点を不変の列 `OofBases` で子へ渡し（描画の走査は欄を持たず、基準を持つ層を置くときだけ祖先をたどる）、式は `ScrollTree.place` の 1 か所。位置が原点に依らなくなったので、道を行の中のインラインの箱（行を持つ箱の層が先へ進める。インラインの箱が主なら、行を組んだ後にその箱の下書きへ文書の順で置く `OofHosting.intoInlines`）・原子的インライン・sticky の箱まで通し、`display: contents` の段は飛ばす（以前はインラインと sticky で止めた）。流れの外の層を置くコードは `SceneEmitter` から部品 `OofHosting` へ移した（600 → 539 行）。道がインラインへ入ったことで見えた欠陥も直した: 原子でないインラインの箱は `transform`・`perspective` などで重ねの文脈を作らない（`StyleFacts#createsStackingContext(item, transformable)`。WPT `perspective-untransformable-no-stacking-context` の後退を防いだ）。検証は `OofStackingRoutePaintTest` +6 件（インラインの不透明度・`display: contents`・不透明度の sticky の中の `fixed` をスクロールしても描画・当たり判定・矩形が同じ所・間のスクロールコンテナの絶対配置の箱の当たり判定と矩形・インラインの主の部分の描き直し）と `OofInAtomicInlinePaintTest`（原子 3 種と `block` × absolute / fixed の `#8080FF` ±3）。基準を引かない・当たり判定だけ基準を渡さない・道をインラインで止める変異でそれぞれ落ちる（既存の文書のスクロールの試験は本文がスクロールしない文書で空振りしていたので、スクロールしたことを前提として検査するようにした）。WPT は段 1 +1・段 2 +1・後退 0。`costGate` は `-XX:-DoEscapeAnalysis` の HEAD との比較で +0.1〜0.4%（`hud_test.html text` の 2 行は HEAD でも +5〜6% で揺れる）、`memoryAndLatencyGate` 緑。

**② の前段（2026-12-13）**　流れの外の層を箱の親の層へ置く試作で、既存の欠陥が見えた: 負の z-index の段（重ねの文脈の中の全ての流れの箱より先に描く）で、間のブロックの箱の錨を子の親にしていた。ブロックの錨は後の段で出るので位置を引けず、本文や段落の後の負の z-index の箱を文書の左上から描いた（以前の絶対配置の箱は根の子だったので出なかった）。インラインの箱と同じく外側の錨を素通しする（`SceneTraversal#inlineAware`）。WPT 段 1 +74・段 2 +11・後退 0、`BlockInInlinePaintTest` +3 件（修正を外すと 2 件が落ちる）。

**到達点（② 2026-12-13 完了）**　流れの外の層を置く層（主）を、道の上の最も内側の重ねの文脈から、重ねの文脈か「道の次の子より後の兄弟が位置指定の中身を描くかもしれない」最も内側の段に広げた（`OofRouter.laterMayPaint`。描かないのは文字と、包含ブロックがその段より外の流れの外の箱だけ。子が 8 を越える箱・フレックスとグリッドの項目は常に主。費用は段ごとに定数）。無い段は浅い層に文書の順で差し込んでも同じ順なので、hud の `fixed` のように最後の子の OOF は今までどおり根に置き、毎フレームの祖先の作り直しを増やさない（`hud_test.html text` は `-XX:-DoEscapeAnalysis` で HEAD と ±0.1%）。スクロールコンテナの中へは、より内側に重ねの文脈があるときだけ入る（窓の外の行を組まない・スクロールを 1 つの節にまとめる。取り下げた案の 3 つの問題を避けた）。道の途中に OOF があれば、その箱が置かれた層を通る道に組み替える（以前は経路が外れて根へ落ち、偶然合っていた）。合わせて直した欠陥: 空のインラインの箱の下書きを子の並びの末尾に足していた（`SceneInlineBuilder.ancestors` が文書の順に差し込む）、重ねの文脈のスクロールコンテナのスクロールバーを外へ逃げる固定配置の子の上に描いていた（Chrome と同じく逃げる子の前に描く）。検証は `OofPaintOrderTest` 7 件（深い絶対配置の前後と当たり判定・`span` の中・OOF の中の `fixed`・フレックスの `order`・スクロールバー・`mix-blend-mode-root-element-group` の試験と参照を別々に乗算済みの期待色で）。規則・組み替え・差し込み・スクロールバーをそれぞれ外す変異で落ちる。経路の枠は、1 本道の層で表を作らず受けた列を写さないことで、主が深くなった分を抑えた（`OofRouteCostTest` の ONE_CONTEXT は子あたり 12 → 13 枠、上限 16 のまま）。WPT 段 1 +6・段 2 +1（`mix-blend-mode-root-element-group`・`order-abs-children-painting-order`・`position-relative-016` ほか）・後退 0。`costGate` は EA を切って HEAD と同じ、`memoryAndLatencyGate` 緑。

**残り**　重ねの文脈でないスクロールコンテナの中の、包含ブロックが外にある OOF は、順のためだけにはスクロールコンテナへ入らないので、その箱の後に描く（M9-2F ではそのコンテナの中身を層にせず、従来どおり描く）。~~スクロールバーを逃げる子の前に描くのは描画だけ~~（M9-2D で当たり判定も同じ位置）。

<a id="m9-3a"></a>

#### M9-3A　合成が消費する視覚値を先に型付きにする

`transform`、`filter`、`backdrop-filter`、`clip-path`、マスクと背景画像の種類を不変の型から読めるようにする。既存の不透明度と M9-2A の整数をそのまま利用する。寸法依存の値は式と基準を保ち、該当する箱の寸法が分かった時点で解決する。

**完了条件**　`LayerCost` の大文字・小文字に依存する `indexOf` と、対象値を合成時に読み直す処理を除去。勾配、URL、複数背景、複合フィルタの等価な表記で同じ入力を得る。CPU/GPU の重み付けは M9-2G で別々に決める。

**到達点（2026-12-13 完了）**　宣言の表 `PropertySpecs` で 8 プロパティを `Storage.VALUE` の型にした（`transform`・`translate`・`rotate`・`scale` → `TransformList`、`filter`・`backdrop-filter` → `FilterList`、`clip-path` → `ClipPath`、`background-image`・`mask-image` → `ImageLayers`。生成器は `型::解く口` で個別の変形の口を選ぶ）。型は宣言の値（`SpecifiedValue`）を作るときに生成した `TypedValues` から 1 度だけ作り（`Storage.VALUE` の既存の型〈`CssDisplay`・`GridTrackList` ほか〉も同じ。以前は群を組むたびに要素ごとに解いていた）、関数の種類・数・角度（ラジアン）・色を解き、`%`・`em`・`vw` を含む長さは `CompiledLength` の式で持つ（描く側は `paintPx` で箱の寸法・ビューポート・書体の大きさから解く。LayoutUnit へは丸めない、以前の描画と同じ）。`ImageLayers` は層ごとの種類（URL・`image-set`・線形・放射・円錐の勾配。`-webkit-`・`repeating-` を外し大文字・小文字を問わない）を持ち、`LayerCost.background` は種類で数える（旧 `indexOf` は削除）。`FilterOp.parse`・`Transforms.parse`・`ClipShape` の構文解析と、`LengthResolver.cornerRadiiXY(List<ComponentValue>)`（`clip-path: inset(… round …)` の角丸。`ClipPath` の中で 1 度だけ展開する `Radii` へ）を削除した。`clip-path` の参照箱は `ClipShape.Context.withBox` で選ぶ。算出値の書き方と `getComputedStyle` は変わらない（等しさは宣言の文字。`TransformOrigin` と同じ）。描画の `css-parse` は 28 ファイル 333 件 → 25 ファイル 237 件、`css-helper` は 12 ファイル 46 件 → 10 ファイル 36 件。検証は `TypedVisualValuesTest` 8 件（複合フィルタ・関数の大文字・空白の違う表記で同じ `FilterOp` の列、読めないフィルタは何も掛けない、画像の種類と費用、`%` の変形と参照箱の切り抜き、`StyleFacts` とシーンの層が型を読む、大文字・小文字と引用符の違う 4 つの箱の文書が全画素一致）。種類の判定から大文字・小文字の無視を外す変異で 2 件落ちる。WPT は段 1 9,607・段 2 1,052 のまま（落ちた 0・新しい合格 0）。`costGate` は EA を切った HEAD との比較で増えた行 0（`oof-siblings-1000 resizeexact` −9.2%・`varied-list-500 inherited` −3.6%・`showcase hover` −3.8% ほか全行減少。群を組むたびの解き直しを残した途中の版は `surface_test.html scroll` +8.4%・`varied-list-500 fontsize` +5.2% だった）。減った 3 行の基準を締めた。途中の段の全件で `clip-path-ellipse-001` ほか 4 本が落ち、楕円の半径の長さを省略時の `closest-side` のまま読む新しい型の誤りを見つけて直した（試験に足し、直しを外すと落ちる）。

**残り（M9-3B）**　`SceneLayerProps` の文字の読みと `BoxDecorations` の背景の層の分割は M9-3B ① で型にした。残るのは `Gradients` の文字列の構文解析。単位のない数を角度（度）として読む古い寛容さは `TransformList` が引き継いだ（文法の厳しさは M9-3B で文法の側と合わせる）。

<a id="m9-2d"></a>

#### M9-2D　描画・当たり判定・ホイールの順序を共有する

`SceneTraversal` は確定した順序を前から、`SceneHitTest` と `SceneHitGeometry` は後ろから読む。座標の逆変換、クリップ、Top Layer の順序を共有する。入力固有の `pointer-events`、`inert`、スクロール可能性は各候補の選択時に判定する。Damage と保持層選択は同じ空間参照と範囲を使う。

**完了条件**　`routesOnly`、`OofRoute.hosts` 等による各走査固有の経路例外が不要になる。クリップ境界、角丸、手前の `pointer-events:none`、透明でも操作可能な要素、モーダルとホイール対象を独立した期待値で検査する。

**到達点（2026-12-13 完了）**　当たり判定とホイールの的の列挙を 1 つの逆順の走査にした（`SceneHitTest`。ホイールは各層の自分の当たりの代わりにスクロールできる箱を集めて止まらない）。以前のホイールの列挙（`SceneHitGeometry.collectScroll*`、削除）は描く段を無視して子を逆順にたどる別の走査で、文書の前の相対配置のスクロールコンテナ（上に描く）より後ろのブロックのスクロールコンテナを先に動かした。子が受ける切り抜きの出どころは描画と同じ部品 `ClipScope`（流れの子は親の子の切り抜き、絶対・固定配置の子は包含ブロックの層の子の切り抜き、Top Layer は祖先の切り抜きを受けない。包含ブロックかは `ClipScope.containsOof` の 1 か所で、描画の `WalkSupport.containingBlock`・`clipForChild` も読む）。当たり判定は点が切り抜きの中かの真偽を、包含ブロックになれる層で外側の列から引く値と違うときだけ繋ぐ不変の列で持ち（点がどの切り抜きの中にもある、ふつうの問いは確保しない。全ての包含ブロックで繋いだ途中の版は `costGate` の `voidwave.html scroll` が +33.8% の赤）、外の層は自分に当たらず、通す列を受けた層（`passesOof`）だけが外でも子孫へ下りる。これで走査ごとの経路の例外 `routesOnly`・`OofRoute.hosts`（主の切り抜きの外で子 × 項を比べた）を削除した。重ねの文脈のスクロールコンテナのスクロールバーの位置は `ScrollbarOrder.firstEscaper`（描く順で最初の外へ逃げる子。チャンクの段の印で位置指定の無いチャンクを飛ばす）を描画と当たり判定が読む: 描画はその子の直前に描き、当たり判定はスクロールバーに当たる点でだけその子を調べた直後に調べる（調べる間はカリングしない）。以前の当たり判定は常に最初に調べ、描画では逃げる子の下にあるスクロールバーに当てた。描画の変化は Top Layer の層が変形した祖先の切り抜きを受けなくなったこと（当たり判定は以前から受けなかった）。入力に固有の判定は候補を選ぶ所（`SceneHitGeometry.hitSelf`・`ScrollInput.firstMovable`）だけ。`SceneHitGeometry` は 380 → 273 行。検証は `SharedHitOrderTest` 8 件（切り抜きの縁と角丸・包含ブロックの鎖だけが切る流れの外の箱〈間の箱 6 種 × 画素と当たり〉と変形した包含ブロックの中の固定配置・手前の `pointer-events:none` とその中の `auto`・透明な箱〈Chrome と同じく箱で当たる〉・モーダルの間のホイール〈背面は動かず中は動く・閉じれば背面〉・描く順のホイールの的・スクロールバーと逃げる子とその前後の子〈画素と当たり〉・色の違う不透明な箱を重ねた 4 文書の全点で画素の色と当たった箱の一致）。変更前の HEAD では的の順とスクロールバーの 2 件が落ちる。包含ブロックの代わりに流れの切り抜きを使う変異で 7 件（既存の `OofRouteHitTest` 4 件を含む）、スクロールバーを先に調べる変異・描画で最後に描く変異でそれぞれ落ちる。WPT は段 1 9,607・段 2 1,052 のまま（落ちた 0・新しい合格 0）。`costGate` 57 行・`memoryAndLatencyGate` とも上限内。

**残り**　保持層の選択が同じ空間参照と範囲を使うことは M9-2G で扱う（Damage は M9-2I で効果の読む範囲を同じ変形の鎖で写し、M9-2E で保持の拒否の再評価を同じシーンの違いの範囲で決める）。ホイールは点の下の全てのスクロールコンテナを手前から試す（Chrome は当たった要素から包含ブロックの鎖をたどる。手前の重なる箱が後ろのスクロールコンテナへのホイールを止めない）。

<a id="m9-2i"></a>

#### M9-2I　背景フィルタの依存範囲を使った部分描画

M9-2C/D の空間参照と順序を使い、背景を読む効果ごとに読み取り範囲、出力範囲、合成先、描画順を表す。M9-3A の型付き値からぼかしの裾・変形・クリップを考慮する。

1. 変更前後の描画位置から最初の差分を作る。効果の移動・削除・順序変更では以前の出力も消す。
2. 同じ合成先で効果より前に描かれた差分が読み取り範囲に交差したら、必要な入力を再現し、影響する出力を差分に加える。後続の効果と入れ子の合成先へ描画順に伝播する。画面外の入力から画面内に広がる場合も含める。
3. 到達しない効果は飛ばす。依存範囲を安全に確定できない場合は理由を記録して全面描画する。画素を保持できない描画先や初回描画の全面処理を維持する。

**完了条件**　§4.5 の交差しない 2 例では初回を除く 160 回の全面描画が 0。交差する変更、境界のぼかし、効果の出入り、重複、順序変更、スクロールで CPU・GL・Vulkan それぞれの全面描画と一致する。`SceneDamage` と保持層の両方で再描画面積と全面化の理由を確認する。

**到達点（2026-12-13 完了）**　`SceneDamage` の「新旧どちらかに `backdrop-filter` があれば全面」を削除した。効果は貼る形の外もぼかしの届く幅だけ読み、範囲の外の画素は効果より上の中身を含む前のフレームの絵なので、効果を描き直すなら読む範囲をまるごと描き直す（描画器は貼る所だけを範囲で切り、読む所は切らない）。足す範囲は 2 つ。① 違いのある効果（動いた・出入りした・強さや形の変わった・自分の描画の変わった）の新旧の読む範囲を `SceneDamage` が足す: 貼る形（枠）を祖先の両方向を切る箱の窓で切り（窓の外は何も読まない）、読む幅 `LayerEffects.backdropReachOf`（ぼかしの 3σ と影のずれの両軸の和。描画器の `LayerFx.backdropArea` と同じ式。走査器の記録も同じ式に揃えた）だけ広げ、祖先の変形とフィルターの鎖で写してから丸めの余白を足す。動いた部分木やスクロールしたコンテナの中で、両方向を切る箱の下にあって範囲の比較が下りない効果は、子孫に効果を持つ印（`SceneChunk`・`SceneLayer.backdropBelow`）の道だけを下りて足す（`SceneDamage.reads`。費用は効果までの道の子の数）。② それに掛かる変わらない効果の読む範囲は、走査器の記録 `BackdropRecord`（M3g-9 で補間のフレームのために作った要素ごとの読む範囲）が掛からなくなるまで広げる。描く順は問わない（効果より上に描く変化でも読む範囲を描き直す。保守的で、伝播の正しさに順を要らない）。記録は描き直した範囲に掛かるものを持ち越さない（掛かる記録は読む範囲ごと描き直したので、要素が今もあれば記録し直す。以前は差分の走査がシーンの同じ間だけだったので全てを持ち越し、消えた要素の記録が残った）。新しい記憶・版番号は足していない。`::backdrop`（ビューポート全体）は従来どおり全面。保つ層の中の効果は層の範囲（`LayerDamage`）が扱い、変わらない。変形の鎖は部品 `DamageChain` に分けた（`SceneDamage` 563 → 578 行）。検証は `BackdropDamageTest`（17 場面 × 層を保たない・費用に依らず保つ・画素比 1.5 で、毎フレーム全面描画と全画素一致かつ温まった後の全面 0。場面は効果の下・読む範囲の縁・効果より上・離れた所の変化、移動・出入り・強さ・取り外し、重なる効果の伝播、描く順の入れ替え、スクロールコンテナの中、不透明度のグループの中、保つ層の変化、変形した効果、両方向を切る箱ごとの移動。§4.5 の 2 例の 160 回で全面 0、離れた変化で効果を掛けず範囲が広がらない、消えた効果の読む範囲で後の範囲が広がらない）と、同じ場面の `GlBackdropDamageTest`・`VkBackdropDamageTest`（画素比 1・1.5。手順は testFixtures の `BackdropDamageScenes`・`PartialRepaintCheck.script`）。変更前の動作では CPU の 54 件が全て落ちる。変わった効果の読む範囲を足さない変異（CPU は `strength`・`wide-move`、GL はさらに `move`）、スクロールしたコンテナの中を下りない変異（`wide-scroll`）、両方向を切る箱の下を下りない変異（`clipped-move`）、記録を持ち越す変異（`aRemovedEffect…`）、効果の間を伝播しない変異（GL の `overlap`）でそれぞれ落ちる。CPU は描き直す範囲を 64px のタイルへ広げるので、届く幅の小さい場面の読み残しはタイルが偶然覆う: 白い蓋（効果より上の箱）を読む範囲の縁に置き、届く幅がタイルより広い場面（`blur(30px)`）を足して CPU でも落ちるようにした。`:core:test` 全件・`costGate` 57 行・`memoryAndLatencyGate` とも上限内。

<a id="m9-2e"></a>

#### M9-2E　保持を拒否した理由と再評価の入力を揃える

`LayerStore` の `PACKED`・`REDRAW`・`GIVE_UP` の意味を CPU/GPU で統一する。現在のフレームを正しく描き直す処理と、次のフレームで再試行する条件を分ける。`Shape.keys()` の一致だけで拒否を続けない。

| 理由 | 再評価に必要な入力の例 |
| --- | --- |
| 背景の不透明性 | 読み取る背景の描画内容・範囲、ルートの分離、クリア色 |
| クリップ・変換の制約 | 該当の Clip・Transform、層の寸法、スケール、dpr |
| メモリ予算 | 必要な容量、層構成、解像度、利用可能な予算 |
| 一時的な資源不足 | 資源の復旧時に再試行。恒久的な非対応として記憶しない |

入力は既存の不変値と差分情報から導く。特定できない場合は安全に再評価する。毎フレームの全件照合やプロセス全体の版番号を導入しない。

**完了条件**　§1.1 の透明 → 不透明、逆方向、別文書への切替、同じキーで異なるクリップ・スケール・変換を検査する。条件が同じなら毎フレーム二度描かず、変化すれば採否を再評価する。実際に保持・合成した回数と全面描画との画素一致も確認する。

**到達点（2026-12-13 完了）**　置き場（`CpuLayerStore`・`GpuRetainedLayers`）から拒否の記憶（`refusedKeys` ほか）を消し、`LayerStore` に理由 `BACKDROP`・`PLACEMENT`・`ORDER`・`RESOURCE` と `refusal(area)`・`inputs(reason)` を足した。`REDRAW` は同じ層割りのまま今のフレームだけ描き直し、`GIVE_UP` は層を保たずに描き直して簿記が理由を覚える。簿記の `RetainRefusal`（CPU と GPU で共有）は、形が同じ・範囲に依らない入力（CPU の背景は塗りの色と根の分離、資源は作業層の予算の空きが増えたか）が同じ・このフレームのシーンの違い（`Painter.retain` に渡す `SceneDamage`）が全面でなく拒んだ範囲（背景を読んだ範囲の和・受け取れなかった層の範囲）に掛からない、の全てが成り立つ間だけ拒む。補間だけのフレームはシーンが変わらないので試さない。GPU は不透明度 0 の層を写さないだけにし、拒まない（以前は 0 の時刻を描いた後その形を保たなかった）。クリップの変化は祖先の箱のシーンの違いとして拒んだ範囲に掛かり、倍率の変化は形の違いになる。

試験は CPU の `TranslucentBackdropRefusalTest`（透明 → 不透明・逆向き・読んだ範囲の外の変化では試さず中の変化で 1 度だけ試す、既存の別文書・塗りの色・毎フレーム試さない）と、GL・Vulkan の `GlRetainRefusalTest`・`VkRetainRefusalTest`（testFixtures の `RetainRefusalCheck`: 祖先の斜めの変形を外す・倍率だけ変えて 1 度だけ試す・同じ鍵の別文書・不透明度 0）。どれも毎フレーム新しい描画器の全面描画と画素一致する。変異（鍵だけで比べる・シーンの違いを全て数える・毎フレーム試す・不透明度 0 で拒む）はそれぞれ落ちる。§1.6 の CPU の掛け合わせの子が描かれない件は再現しなかった（`RetainedEffectsParityTest`）。本番から呼ばれなくなった `Layerization#readsBackdrop`・`DisplayScene#hasBackdropFilter` を消した。`:core:test` 全件・`costGate`・`memoryAndLatencyGate` とも上限内（1 度だけ出た `ab-inc-vs-full:multicol-400:text` の 0.358 は、交互 A/B の中央値で変更前 0.177・今 0.165）。

<a id="m9-2f"></a>

#### M9-2F　スクロール保持を共通プロトコルへ移す

`SceneRasterizer` から `RetainedLayers` / `LayerStore` へ移す。固定されたクリップ、動く内容、sticky・fixed、領域外へ出る OOF、スクロールバーを別々に扱う。移動後の露出領域とテクスチャの再利用範囲を確定してから、`Layerization.scrollsBelow` の一律除外と探索予算 1,024 への依存を取り除く。

**完了条件**　入れ子、部分スクロール、端数 dpr、背景フィルタ、保持を断念する場合で新規描画と一致。旧 `ScrollRetain` と `GpuScrollLayers`、旧呼び出しを切替と同時に削除し、保持プロトコルを 1 本にする。

**到達点（2026-12-14 完了）**　スクロールの中身を層割り `Layerization` の 1 層（候補の印 `scroll`）にし、補間の層と同じ `RetainedLayers`・`LayerStore`・`RetainRefusal` で持つ。候補は値で決める（`ScrollLayering`: スクロール量が 0 でない、中身が続けて描かれる、sticky・アンカーに従う箱・最上位の層へ出る箱・包含ブロックが外の OOF・背景を読む子孫・混ぜる子孫を持たない。`ScrollLayerization` が変形の木の層割りへ足す 1 層のメモ化）。層は中身の座標の窓（`WalkPoses.scrollLocal`: 64px に揃えた固定の大きさ、端数は 1/256 画素に丸める）を倍率 1 で持ち、窓が動けば置き場がタイル・テクスチャの画素をずらし（`LayerStore.shift`）、出た帯だけを描く。走査は中身の節の錨で窓を描く範囲にし（`Visitor.contentCull`・`WalkBox.cullTo`）、コンテナの切り取りは中身の節の錨のクリップとして層を重ねるときに掛ける。スクロールバーはコンテナの錨の下で段に描く。シーンの違いは量の変わったコンテナと祖先の層を覚え（`ScrolledLayers`）、それを含む補間の層と入れ子の中身の層を全面にする（`LayerDamage`）。スクロールの位置の画素揃えは CPU・GPU とも常に掛ける。量が 0 に戻ったコンテナは層をやめる（量の写しは 0 の項を持たず、値で決める規則に履歴を足さない）ので、0 と往復するスクロールは毎回層を組み直す（層を保たない描き方と同じ、コンテナの範囲の描き直し。以前の GPU だけの保持は 0 でも保った）。`Layerization.scrollsBelow`・探索予算 `SCROLL_WALK`、`ScrollRetain`・`GpuScrollLayers`・`GpuScrollLayer`・`RetainPlan`、描画器・作業層の口（`Painter.planRetained` ほか・`GpuLayerSink`・`GpuLayerAttempt` のスクロール部・`LayerContext.Content`）と、それだけが使った `MovingLayers.movingBelow`・`ItemClips.ownedBy` ほかを消した。

試験は `ScrollLayerParityTest`（13 件。直角・角丸と枠・dpr 1.25 / 1.5・ビューポートから出たコンテナ・入れ子・上に重なる背景のフィルター・中身の中の背景のフィルター〈層にしない〉・中身と一緒に動かない子孫 3 種〈層にしない〉・層割りを拒む場合・補間の層の中のコンテナ・中身の中の切り取り・ホバー・離れた所の変化〈中身の層を描き直さない〉）。毎フレーム新しい描画器の全面描画と全画素一致し、直角の場合は層を保たない描画器とも ±2 以内。端数の dpr は窓をずらし、全面の描き直しはフレームの 1/3 未満。GL は `RetainedScrollTest`（6 フレームごとに新しい GL の描画器と差 0、層の描き直しはフレームの 1/4 未満）。変異（出た帯を描かない・窓を描く範囲にしない・量の変わったコンテナを含む層を全面にしない・端数を丸めない・錨の無い持ち主の切り取りを落とす）はそれぞれ落ちる。移行の途中で見つけた穴（端数の揺れによる毎フレームの描き直し、補間の層・入れ子の中のスクロールの取り残し、錨の無い箱の切り取りの落ち〈showcase の 700px の縮んだ札〉）は `regression-catalog.txt`。

**層の出入り（同じ段で直した）**　`scrollsBelow` を消すと `overflow:hidden` のカード（スクロールコンテナ）も補間の層の候補になり、ホバーで層が出入りするたびに根を全面で描き直した（`card-grid-3000:scrolllive` が 9.7 → 15.6 ms）。今は層の鍵の列が変わっても全面にせず、同じ鍵の置き場を使い回して層は全部を、根の段は前と今の動く範囲と抜けた層の範囲（`StageRanges`）だけを描き直す。範囲が根の段に無ければ同じフレームでその範囲だけ描き直す（`RetainedLayers.rewalk`）。前の走査の層の中の記録は振り分けない（`LayerDamage.renewed`）。段の併合は、併合するタイルを画面に残して次の段も同じ画素の上へ続けて描く（`RetainedSegments.close`）。段を分けずに描いた絵と画素まで同じになり、src-over で重ねる丸めが併合の形で変わる差（surface_test の ±1）が消えた（`TileSurface.over` を消した）。試験は `RetainedLayersTest`（ホバーが格子を移る 48 フレームで根の全面 2 以下、バイトの上限で抜ける層）。残る費用: このカードは再スタイルで進む `box-shadow` の遷移で中身が毎フレーム変わり、`#scroller` は中のカードが重ねの文脈になるので中身が続けて描かれず層にならない（根がスクロールで毎フレーム描き直す）。そのため層を保つ分だけ遅く、`scrolllive` は 9.7 → 13.1 ms（ゲートの上限内。§1.6 の未割り当ての P1）。M9-2F の前でも、カードに `overflow` のある子が無ければ同じ形の層になり、同じ探査で 6.9〜7.7 ms（全面 235 回）。今は 5.8〜6.7 ms（全面 0 回）、層を保たなければ 3.7〜4.3 ms。

<a id="m9-2j"></a>

#### M9-2J　資源予算と低メモリ時の回収

M9-2H の作業層会計と M9-2F の保持層会計を、ホスト・デバイスごとの予算に接続する。CPU のタイル・画像・書体・レイアウトと GPU の主描画先・作業層・保持層・アトラス・3D 資源を分類する。共有資源は一度だけ数え、ビュー別の利用量と分ける。CPU ヒープ、GPU の論理容量、ドライバの実使用量は別指標とする。

予算が逼迫した場合は、空き作業層、再生成可能な保持データの順で回収する。足りなければ M9-2E の理由付き拒否に戻し、出力の正しさを保つ。ホストから制約を渡せるようにし、単体・内蔵 GPU・Minecraft 同時実行で配分を測って決める。

**完了条件**　複数ビューの生成・破棄、繰り返しリサイズ、予算の縮小・復旧を含む 30 分以上の試験で、ピーク、回収後の残量、再確保回数、p99 を記録する。同じ操作の反復で残量が増え続けず、使用中の資源を破棄しない。デバイスやビューの終了後に所有資源が残らない。

**実装（2026-12-14・完了）**

- **予算と勘定**: 公開 API は `ResourceBudget`（`EnderEngine.resourceBudget(cpu, gpu)`・`Builder#resourceBudget`・`limits`・`trim`・`usage`）と `ResourceUsage`、面ごとの `WebViewSurface#resourceUsage`。中は `ResourcePool`（ホストごと）と `ResourceAccount`（描画器ごと）。分類は `cpu.screen`・`cpu.retained`・`gpu.target`・`gpu.work`・`gpu.retained`・`gpu.atlas`・`gpu.images`・`gpu.overlay` で、再生成できるのは `cpu.retained`・`gpu.work`・`gpu.retained`。CPU のヒープと GPU の論理容量を別の上限で持ち、ドライバの実使用量・GPU の完了待ちの閉じた層（作業用の層の自分の予算には残す）・書体とレイアウトのヒープは数えない。ビュー間で共有するヒープの資源（書体・画像の復号の記憶）は予算の外で、ヒープの指標で見る。
- **配り方**: 使ってよい量は `上限 − ほかの勘定の使用量`。取り分に届かずに削られた勘定がある間はほかを取り分まで（先に取った面が占め続けない）。置き場の上限は `min(固有の上限, 予算の空き)`（CPU の保つ層 128 MiB・GPU の保つ層 256 MiB・作業用の層 512 MiB は固有の上限として残す）。予算を渡さない面は自分だけの上限の無い予算で、今までと同じに動く。
- **回収**: 予算は持ち主を起こすだけで資源に触らない。描くスレッドがフレームの外（`RenderBackend#reclaim`）で、低メモリの知らせなら再生成できる資源を全て、超えたなら空きの作業用の層を予算まで → 全て → 保つ層の順に返す。使用中の層は返さない（記録のデバイスで閉じた層を使えば投げる）。足りないフレームは作業用の層の判定が効果を CPU の層で描かせ、保つ層は M9-2E の理由つきで拒むか少なく保つ。返せない分類だけで超えても返す求めにならない（静止した面を起こし続けない）。
- **見つけた不具合**: GPU の描画器はリサイズで CPU の部品（`SceneRasterizer`）を作り直し、字形の記憶も新しくなって、画像の同一性で引くアトラスへ同じ字形を積み増した（400 回で 1024² → 2048²。上限 4096² で全部を捨てるまで続く）。作り直す部品は前の字形の記憶を引き継ぐ（`GpuAtlasResizeTest`）。
- **配分の既定**: 単体（開発機）の測定では、予算を渡さない面の挙動を変えない既定（合計の上限なし）とした。内蔵 GPU の低性能機と Minecraft 同時実行での配分は §4.6 の実機の測定で決める。MOD の面は内部の描画器を直接持つので、1 つの予算に入れるのは MOD が使う core の内部の型を増やさない形（M6a の台帳）で行う。

<a id="m9-2g"></a>

#### M9-2G　重複走査と CPU/GPU 境界を整理する

`SceneDamage`・`MovingLayers`・`Layerization`・`MotionDamage`・本走査で訪れた層とチャンクを計測する。同じ入力から得る範囲・動きの情報を共有し、走査方向と打ち切り条件が異なる処理は分ける。`LayerEffects` の効果判定を自分の描画命令の有無（`hasSelf`）から切り離す。型付きの費用入力に CPU/GPU 別の重みを与え、`bottomUpFramebuffer` の反転をバックエンド境界で一度だけ行う。

**完了条件**　同じ場面で重複した訪問が減り、静止・スクロール・補間時の確保と時間が退行しない。非等方スケール、複数フィルタと `clip-path` の併用、多数のクリップで CPU・GL・Vulkan を比較する。

**到達点（2026-12-14 完了）**

- **重複した訪問**: 節を引く訪問を測ると（`RealDocumentScript` の手順の合計）、`MovingLayers` の構築・層割りの候補・層割りの道が同じ節を 3 回下りていた（voidwave 6,096 + 11,504 + 10,497、本走査 21,794）。道を `MovingLayers` が求めて層割りと共有し（`SceneNodeSearch.MatchVisitor`。道は層割りを求められたときに 1 度だけ作る）、voidwave 28,097 → 12,192、animation_test 8,470 → 6,000、カード 200 枚の文字の変更で 3,000 → 2,000 / フレーム。補間中の本走査と `MotionDamage` の前走査は同じ数を訪れるが（voidwave 327 / フレーム）、前走査は画面の外を打ち切るので分けたまま。
- **効果の判定**: 1 つの印（`hasSelf`）が「自分を描く」と「節を出す」を兼ね、効果だけを持つ大きさ 0 の箱は効果の有無で外側の影の描き方が変わった。`hasSelf`（大きさか外側の影）と `hasNode`（それか効果・変形・補間）に分け、走査・`PaintSupport`・`SceneEmitter` は `hasNode`、範囲の簿記は `hasSelf` を読む（`ZeroSizeNodeBoxTest`）。
- **費用の重み**: 種類ごとの 1 画素の時間を測り（CPU ns/px: 単色 0.5・線形 2.9・放射 3.8・円錐 5.5・画像 43・字 2.3・影 3.8・ぼかし 36・色のフィルター 21、項目 500 ns、重ねる 1.3。GL の描画のスレッドは画素ではほぼ差が付かず、項目 250 ns・保った層 1 枚を重ねる 11.5 µs）、`LayerCost.Weights` の CPU・GPU にした。CPU は円錐の勾配の箱（保つと 35%）と項目の多い箱（74%）、GPU は項目の多い箱（70%）だけを保つ（`LayerCostTest`）。保つ層が描画器で違うので、GL・Vulkan と CPU の画素の比べは CPU に GPU と同じ層を保たせる（`SoftwareRenderBackend#costWeights`・`Layerization#keeping`。全フレームで差 4 以下）。costGate の層を保たない描画器の行は親と同じ（EA を切った交互 A/B）、CPU の行は 5〜7% 減。`card-grid-3000:scrolllive` は親と交互 3 回の中央値で比 2.44 → 2.39。
- **座標の境界**: GL も描画先とテクスチャの行を上から持つ（クリップ空間の y を返し、表は `GL_CW`）。上げる・読む・写す・鋏・シェーダーのマクロ（`EF_FRAG_Y`・`EF_CLIP_Y`・`EF_IMG_V`・`EF_ATLAS_Y`）・`uYSign`・`uFlip`・描画側の分岐 7 か所の計 17 か所の上下の返しを消し、`GpuCaps#bottomUpFramebuffer` を削除した。上下を返すのはウィンドウへ出す `GlSurface#present` だけ。ホストへ渡す色テクスチャ（`TextureHandle`・`GlRenderBackend#colorTexture`）も上からになり（破壊的）、MOD の貼り方を直してゲームの中で確かめた（`GlDeviceDrawTest#rowsAreStoredTopDownLikeVulkan`）。
- **3 者の比べ**: `VkBoundaryEffectsTest`（301×203・DPR 1 と 1.5）で非等方の拡縮・複数のフィルターと `clip-path`・14 段の角丸の切り抜きを描き、CPU との最大差 1〜4、GL と Vulkan の間 0。フィルターと `clip-path` は GPU が全部を描く。拡縮の中の字形・塗りと、上限を越えた入れ子の切り抜きの中の塗りは CPU の層が持つ。
- **途中で直した不具合**: CPU・GPU の縮めたぼかしの画面の縁（§1.6）。祖先の切り抜きの中の混合（`mix-blend-mode`）の層を GPU が受け取らず CPU の層が透明と混ぜて黒い枠になった（GPU の重みで保たれなくなって見えた。`LwjglGlRenderBackendTest`・`VkAncestorClipEffectsTest`）。

<a id="m9-3c"></a>

#### M9-3C　要素定義の登録表と原始的な描画命令（決定 DM）

**問題（2026-12-14 の棚卸し）**　要素の名前の判定が段ごとに散っている。
- 描画: `BoxItemPainter` が `switch (box.tag)` で `img`・`select`・`textarea`・`input`・`progress`・`fieldset` ほかへ分ける。`ControlPainter`・`BoxDecorationPainter`・`SceneHitGeometry`（11 件）を含む 11 ファイル 31 件が、要素の名前か `ElementTraits` を読む（番人 `dom-tag`）。
- 描画命令: 種類 `ElementType` が部品の種類を 10 個持つ（`INPUT`・`SELECT`・`TEXTAREA`・`RANGE`・`PROGRESS`・`TOGGLE`・`CHECKBOX`・`RADIO`・`BUTTON`・`A`）。CPU の描画器（`SceneRasterizer`・`ItemRaster`・`TextRaster`）は、この種類を見て描き分ける。
- 要素の性質: 判定が `ElementTraits`（タグの switch）・`BoxRole`・`ReplacedElements`・`ReplacedInput` に分かれ、既定の操作（`StandardDefaultActions`）とフォーム（`FormController`）はそれぞれが `ElementTraits` を引く。

このため、部品 1 つの追加・修正で読むファイルは `progress` で 9、`select` で 14 ある。1 か所でも直し漏れると「ある段では部品、別の段では普通の箱」という食い違いになる。

**設計**
1. **要素定義** `ElementDefinition`（不変）を要素 1 つにつき 1 件登録する。持つ欄は次のとおり。
   - 箱の役割（`BoxRole` を吸収）
   - 置換の種類と固有の寸法（`ReplacedKind`・`CustomElementPainter` を吸収）
   - 行の断片に分けるか
   - フォーカスとクリックの既定の操作
   - フォームへの参加と値の有無（`ElementTraits`・`StandardDefaultActions` の分類を吸収）
   - 当たり判定の候補になるか
   - 見た目の部品
2. **標準とホストを同じ形にする。** 標準の要素の表は不変の表にし、プロセスに 1 つの可変の登録表は作らない。ホストの要素は既存の `ElementProvider` の口から、ビューの文脈（`EngineContext`）で同じ形の定義として足す。標準とホストを別の経路で扱わない。
3. **CSS の既定は `ua.css` に置く。** 今と同じくホストの分は `styleSheet` に書き、定義には CSS の値を持たせない（決定 CH）。`ElementTraits.isDefaultInline` のような表示の既定は `ua.css` へ移す。
4. **定義を引くのは箱を作るときの 1 回だけ。** 引いた定義は不変の参照として箱（`BoxExtras` または `DomValues`）に写す。レイアウト・シーンの組み立て・描画・当たり判定は定義の欄を読み、要素の名前を読まない（`ReplacedFlow` が `ReplacedInput.tag` で引く置換の性質も含む）。記憶の鍵は増やさない（定義は箱の入力で、`BoxNode ==` に含まれる）。
5. **見た目の部品は関数にする。** 形は `(箱の値, 部品の状態) → 原始的な描画命令` で、シーンの組み立て（`SceneEmitter`）が呼ぶ。部品の状態（値・選択・押下・範囲）は、論理の側が `DomValues` へ写した値だけを読む（決定 F）。費用は見える部品の数に比例させる（決定 Y）。
6. **描画命令の種類は原始的なものだけにする。** 残すのは矩形・角丸・枠・円・パス・文字・画像・勾配（多段の 1 命令。M9-3B ②）・節の錨。
   - `ElementType` から部品の 10 種を除く。
   - `RasterRoute` の部品の経路（`TEXTAREA`・`RANGE`・`PROGRESS`・`TOGGLE`・`TEXT_ALWAYS`）を消す。
   - 結果として、CPU・GL・Vulkan の描画器は部品を知らなくなる。
   - 種類を読む `common`（`SelectPopup`・`ElementInspector`）と MOD の読み手も同じ段で移す。
7. **旧型は同じ段で削除する。** 対象は `ElementTraits`、`BoxItemPainter` の要素の switch、`ControlPainter` の部品ごとの描き分け、`ElementType` の部品の種類、`ReplacedElements` のタグの判定の口。消したものは番人（`legacy*StaysGone`）に足す。

**登録表にしないもの**
- HTML の木の組み立て（`TableModes`・`TagSets`・`BodyMode`）。仕様の状態機械を写した表として残す。
- 表現の属性（`PresentationalHints`）。HTML §15 の表を写したもの。
- セレクタの型の照合。
- レイアウト。整形文脈（`display`）ごとのアルゴリズムのままにし、プロパティごとの関数の合成にはしない（決定 DM）。

**完了条件**
- `boundary-ceilings.txt` の `dom-tag` の行が全て消え、描画・シーン・当たり判定・レイアウトで 0。
- 描画命令の部品の種類が 0。`ElementTypeClassificationTest` を、原始的な命令の網羅を確かめる試験に書き換える。
- 標準の要素 1 件の追加・修正の手編集が、定義 1 ファイルと `ua.css` だけで済む（§4.4）。新しい定義 1 件（例: `meter` を `progress` と分けた定義）を足して数える。
- 部品を含む既存のゴールデンが変わらない（人が確かめたもの、`GpuBaselineTest`・`VkBaselineTest`、3 者の画素一致）。旧経路と項目単位で照らし合わせる番人は作らない。
- `WptSmokeTest`・`:core:wptTiers` の後退が 0。
- `costGate`・`memoryAndLatencyGate` が上限内（部品の多い `showcase` の開く・hover）。

**到達点（2026-12-14）**
- ① 完了: 設計 1〜4 と 7 のうち要素の判定の分。定義の欄は役割 `ElementRole`・置換の種類 `ReplacedContent`・原子か・断片に分けるか・疑似要素を作るか・フォーカス・click の既定の操作と転送・フォームの部品 `ControlKind`・当たりの的・押下の捕捉・部品 `ElementPart`・ホストの差し込み。`input` は `type` ごとの変種を持つ（`HtmlNode#definition` が引く）。`BoxRole` は木の上の位置（文書の根・ルート要素）だけに縮め、`fieldset`・`legend`・`br`・`wbr`・`textarea` はレイアウトも `def.role()` を読む。`ReplacedInput` は名前の代わりに定義を持つ。`SceneLayer` は名前の欄 `tag` を消して `def` を持ち、`BoxItemPainter` は `def.part()` で分ける。論理の側（既定の操作・フォーム・フォーカス・セレクタ）と MOD の入力処理も定義を読む。`meter` は `progress` と別の定義にした（描き方は同じ部品 `GAUGE`）。番人: `dom-tag` の行は 0（数え方を節から引く定義 `HtmlNode#definition`・`#is`・`ElementRegistry` に替えた）、`removedTypesStayGone` に `ElementTraits`・`ReplacedElements`、`ElementDefinitionTest`（旧 `ElementTraitsTest`）がレイアウト・描画・箱の名前の比較 0 を見る。
- ② 完了: 部品の関数（`NativeControls`・`ControlPainter`）は矩形（`RECT`）・文字・枠だけを出し、`ElementType` は `NODE`・`RECT`・`TEXT`・`IMAGE`・`VIDEO`・`CANVAS`・`SCENE`・`CIRCLE_BORDER`・`ROUNDED_BORDER` の 9 種、`RasterRoute` は `SCENE`・`IMAGE`・`TEXT_IF_ANY`・`BORDER_ONLY` の 4 つ。形は組み立てで丸めた項目の箱（`ItemComposer#place`）に対して描く必要があるので、命令の語彙に箱に相対の図形 `ItemFigure` を足した（角丸の矩形と線。長さは画素＋箱の幅の割合＋高さの割合、丸みは四角・丸い端・項目の角の 3 つと角の印、色は字の値・字の値の不透明・決めた色。不変の詰めた配列で、`MetaWords` の参照の表に 1 語）。欄の文字の並べ方は `TextProps` の `TextBlock`（`FLOW`・`FIELD`・`LINES`）で、ホストの文字（MOD の Minecraft の書体）を頼むのは `FLOW` だけ（`HostContent#asksHost`）。部品の状態の文字列（`accent-color`・値の属性）を読むのは `ControlPainter` の補助だけで、`NativeControls` は読まない（`css-parse` 25 ファイル 237 件 → 22 ファイル 225 件）。画素は部品の一覧の文書を CPU の DPR 1・1.25・2 で旧経路と照らして差 0、GL は回した `range` のつまみの縁の 1 画素が 1（浮動小数の計算の順。`GpuBaselineTest` の許容 2 の内。照らしは捨てる探り）。ゴールデンは項目の署名だけが変わり画素の署名は全て同じ。番人: `ElementTypeClassificationTest`（命令は原始的な 9 種だけ・部品は全て原始的な項目・描画器は部品と要素の定義を読まない `renderersDoNotKnowParts`）。途中で UA シートの `meter` が inline-block でなく（Chrome は inline-block）UA の大きさが効かず、`progress`・`meter` の `max` の既定が `range` と同じ 100（HTML は 1）で、値の幅が描かれなかったのを直した（`GaugeAppearanceTest`）。WPT の段は HEAD（`f4c4c7c2`）と同じ木で比べて後退 0、新しい合格は `meter` の `<script>` の印の 44 本（数えない）。一覧に対しては段 1 の 3 本（`ruby-base-different-size`・`ruby-bidi-004`・`letter-spacing-212`）が落ちて 15 本が増えるが、HEAD でも同じで今回の変更に依らないので一覧は取り直していない。

<a id="m9-2k"></a>

#### M9-2K　スクロール・補間・字形の描く費用

[§1.6](#performance-audit) の draw が Chrome の 1.15 倍を超える場面と、M9-2F で退行した `card-grid-3000:scrolllive` を直す。M9-2G の CPU/GPU 別の費用モデルを使う。

1. 今の HEAD で `run-matrix.sh pair` を測り直す（表の値は M9-2F・2I・2J の前）。1.15 倍以下になった場面は外す。ホイールは減速の違いで窓の中の移動量が違う（:core 1,796px・Chrome 2,000px。M6g-0）ので、減速を Chrome に合わせるか、移動量あたりで比べるかを先に決める。
2. 場面ごとに draw をシーンの組み立て・層割り・描く命令の生成・送出・GPU の実行に分け、描き直した面積と命令の数を数える。対象: ホイール（large-list 2.57・varied-list 3.93。styleLayout は 0）、varied-list の直接のスクロール（GL 2.52）、静止のアニメーション（3.09）、全体の font-size の GL（2.99・7.78。CPU は 2.67 なので、字形をアトラスへ送り直す費用を先に確かめる）、showcase の hover の CPU（6.13・DPR 2 で 13.65。画素数に比例する部分）。
3. `scrolllive`: 中身が毎フレーム変わる層を、層にならないスクロールコンテナの中で保つと、描き直して重ねる分だけ保たないより遅い（§1.6）。保つ値打ちを M9-2G の費用モデルで見積もり、層割りは値で決めたまま、中身が続かないスクロールの層と中身の変わる層の扱いを決める。

**完了条件**　各場面の draw の内訳と削った量を示し、交互 A/B で時間と確保が下がる。`scrolllive` は M9-2F の前（9.7 ms。同じ環境の交互 A/B）以下に戻す。`costGate`・`memoryAndLatencyGate` が退行せず、CPU・GL・Vulkan の画素と `FrameOracle` が一致する。1.15 倍への見込みは内訳から導き、導けない場面は「スパイクで決める」と書く（GA の判定は M6h）。

**到達点（2026-12-14。③ 完了・② はスクロールの分）**
- ③ 完了（`scrolllive`）: 退行の元は 2 つだった。ホバーで変形したカードが重ねの文脈（z-index の無い位置指定の段）になり、`#scroller`（重ねの文脈を作らないブロックのコンテナ）の中身が流れの段と位置指定の段に分かれて描かれるので中身の層の候補にならず、スクロールのたびに枠の全部を描き直した。中身の層を持てても、中身のどこかが変われば層の全部を描き直した。
  - 流れの段に分かれる中身も、中身の段の間に描く他の箱がコンテナの切り取りに塗らなければ続けて描き、層にする（`ScrollLayering.flowKids`・`flowsAsOne`）。比べるのは前の箱の float・インライン（位置指定の段の子孫があれば z-index の無い位置指定も）と、後の箱のブロック・float（同じくインライン）の描く範囲（インク）。祖先のスクロールコンテナより外の箱は、そのコンテナの切り取りと比べる。層割りの候補と走査（`SceneTraversal` の `KIDS_FLOW`）は同じ値の関数を読む。Chrome がスクロールの中身の塊を、重ならない間の塊をまたいで 1 層にまとめるのと同じ判定。
  - 中身の差分: `SceneDamage` はスクロールしたコンテナの中身を対にして比べ、違いをコンテナごとの入れ物 `ScrolledContent` に中身の座標で集める（窓の周り 128px まで）。`LayerDamage` は中身の層の範囲をその違いだけにし（窓の写像の逆で層の画素へ。`place`）、全面にするのは入れ物が溢れたときだけ。スクロールの簿記は `ScrollChanges` に分けた。
  - 窓のずれと差分の同居: 以前は差分があればずらさず全部を描いた。今は画素をずらしてから、出た帯と違いの範囲を描く（`RetainedLayers`）。走査は窓の全部でなく描き直す範囲だけを下りる（`Painter#layerRedraw`・`WalkPoses#viewOf`。CPU は置き場がタイルごとに消して詰めるので汚れたタイルの矩形 `DamageRegion#dirtyTileRects`、GPU は切り取りの矩形）。
  - 文書の大きさに比例していた毎フレームの費用: 中身の層を保てるかを確かめるのに全ての子の `WalkBox` を作っていた（3,000 個）。印のある子だけ作る（`WalkBox#childrenMarked`）。CPU の合成は、整数の平行移動の層の不透明な画素を写し、不透明な単色のタイルは埋める（`LayerComposite.shifted`。クリップの内側で不透明度・混合の無い区間）。
  - 結果: 交互 A/B（JDK 21・1 スレッド・3 回）で `card-grid-3000:scrolllive` の平均は ded789d1（M9-2F の前）**9.91 ms**・HEAD（`9216757d`）**13.25 ms** に対し **9.95 ms**（3 回の中央値。M9-2F の前と同じ）。p50 は 9.62・12.89 → 10.59 ms（M9-2F の前より 10% 高い。下の残り）。同じ A/B で `card-grid-3000:scroll` は 6.13・6.04 → **2.06 ms**、`large-list-8000:scroll` は 1.024・1.034 → 1.039 ms（同等。行が文字だけの中身は層を重ねる費用と描き直す費用がほぼ同じで、合成の内側の繰り返しを詰めて HEAD にそろえた）。確保は `costGate` の `media_test text cpu` が 146,020 → 約 136,000 B（−7%）
  - 試験: `ScrollLayerParityTest` に 7 件（流れの段に分かれる中身・切り取りに入る後の兄弟・float・前の文字の影・入れ子のブロックのコンテナ・位置指定の段へ出る子孫・中身の段の間に描く位置指定の箱・中身の一部の変化で全部を描き直さない）、`SceneTraversalTest` に 2 件、GL の `RetainedScrollTest` に中身が変わるフレームに窓がずれる場合（3 フレームごとに新しい GL の描画器と差 0）。変異（間に描く箱との重なりを見ない・位置指定の段の箱を前に描く箱に数えない）はそれぞれ落ちる。途中で見つけた入れ子の層の帯の取りこぼし（`WalkBox.cullTo` が外のスクロール量を足していなかった。M9-2F から）は `regression-catalog.txt`。
- ② のうちスクロール: 窓がずれるフレームは出た帯だけを走査する（以前は窓の全部を走査して切り取りで捨てた）。GL の字形はカラーの表の無い書体でカラーの問いを引かず（`LoadedFace`）、VRAM の書き込みごとに全ての面の範囲を広げない（`PersistentVramBuffer`。畳むのは読む前）。探査では GL の varied-list のホイールで窓のずれるフレームが 0.672 → 0.396 ms（中央値）。時間の主張は ① の測り直しの交互 A/B で取る。
- 検証: 全件の `:core:test`（4,224 件）・`:core-vulkan`・`:core-desktop`、`FrameOracle`（`-Pverify.oracle=true`）、`WptSmokeTest` が緑、`memoryAndLatencyGate` は上限内。`:core:wptTiers` は HEAD と同じ木で後退 0（一覧に対して落ちる段 1 の 3 本と `<script>` の印の 2 本〈ruby の動的な挿入・削除〉は HEAD でも同じ）。`costGate` の `hud_test text cpu` が Windows で基準の +5〜6% なのは HEAD でも同じ（基準は Windows と Linux の中間）。
- 補間の終わりの全面（完了 2026-12-14）: 動かした補間が前のフレームの後に終わると、終わった後の位置を求めずに全面（保つ層の中なら層の全部）を描き直していた（`OutsideSceneRecord#addDamage`。M3e-7。`scrolllive` で 360 フレームに 48 回）。走査器が記録を書いた走査の動いている値と時刻を持ち、今は止まった曲線（`MotionFrame#endedBetween`。論理の側が捨てた曲線を含む）の節から根までを変形の木の口（`TransformTree#unculledFor`）で引き、描く前の走査（`MotionDamage`）がその時刻に動いていた項目の今の姿勢（止まった後）の範囲を足す。全面にする規則は消した。
  - 途中で見つけた HEAD の不具合: 根の段の範囲が無く保つ層の中だけが変わるフレーム（層の中で補間が終わり、論理の側が曲線を捨てた後）に、走査は描く範囲の外では曲線の節への道しか下りないので保つ層の錨を飛ばし、並びが変わった扱いの 2 度目の走査（`keepLayers`）が層の中身を描かずに重ねて古い画素が残った（補間の終わりに層の全部を描き直す HEAD でも同じ）。スクロールの中身でない保つ層（`will-change`）の中身も根の段の範囲で飛ばし、層だけの範囲を描かなかった。層割りが曲線を持たない層の錨への根からの道（`LayerPaths`。層割りを作るときに引く道をそのまま持つ）を持って走査が飛ばさず、全ての保つ層の中身を層の描き直す範囲でたどる（`SceneTraversal.Visitor#childCull`。スクロールの中身の層の `contentCull` を箱の錨にも広げ、層の画素 → ビューポートの写しを全ての保つ層の錨に書く）。根の段の別の所だけが変わるフレームに、層の錨を飛ばして並びの違いから 2 度目の走査をすることも無くなった。
  - 試験: `MotionPartialRepaintTest` に 2 件（補間の終わりのフレームが全面でない〈層を保たない描画器〉・`will-change` の層の中で終わる補間）、`ScrollLayerParityTest` に 1 件（ホバーの変形の補間が中身の層の中で終わる。層の全部の描き直しが増えない）。止まった後の範囲を足さない変異・層の錨への道を外す変異・箱の錨に聞かない変異はそれぞれ落ちる。CPU の描画器は範囲を 64px のタイルへ広げるので、取りこぼしは変形を持ったまま止まる補間を補間より長い間隔で終えないと見えない（試験はその形）。
  - 結果: 交互 A/B（JDK 21・1 スレッド・5 回の中央値。HEAD `f501938c`）で `card-grid-3000:scrolllive` の平均 11.25 → **10.60 ms**（−5.8%）・p50 11.41 → **10.86 ms**（−4.8%。この日の機械は前の測りより全体に遅く、HEAD の平均は前の 9.95 ms に対し 11.25 ms）。`card-grid-3000:animate`・`scroll`、`large-list-8000:scroll` は交互 3 回で同等。`costGate` の `hud_test text cpu` が Windows で基準の +5.3% なのは逃避解析を切った比較で HEAD と同じ（43,326 → 43,309 B）。
- 保つ層の出入りの全面（完了 2026-12-14）: 補間の間だけ保つ層ができる頁で、層が 0 から入るフレーム（`RetainedLayers` の `fresh`）は根の段を全部、0 へ抜けるフレーム（`layers-left`）は根を全面で描き直していた（`card-grid-3000:animate` で 360 フレームに 34 回）。
  - 入るフレーム: 層の出入り（形の鍵の列が違う）と同じ扱いにした。層は全部を描き、根の段は走査の範囲のまま描いて、走査の後に並びの違い（前の並びは空）から今の動く範囲とグループの内側に現れた層の範囲を足して同じフレームで描き直す（`finish` → `rewalk`）。CPU の置き場では動く範囲に掛からないタイルはどの段も持たず画面が絵を持ち（`RetainedSegments#dropStill`）、併合した段は段に分けずに描いた絵と画素まで同じなので、範囲の外は前のフレーム（層を保たずに描いた絵）のままでよい。GPU は全ての層を描く順の所で写すので、現れた層の範囲を足す。
  - 抜けるフレーム: 前の動く範囲と層の範囲（`held`）を、層を保たずに描くフレームの範囲へ CSS px で足す（`StageRanges#addTo(Rects, dpr)`・`RetainedLayers#leave`）。抜けるフレームの走査の記録は層の中の座標なので、走査器の範囲は前に層を重ねた位置を含まない。足さないと前の位置の絵が残る（CPU の試験は層が入った次のフレームに抜ける形で落ちる。GL の試験はこの変異では落ちない: 全ての層を描く順の所で写すので、走査器の範囲で足りる）。
  - 全面の印 `fresh` は「画面に層を重ねた範囲の分からない絵がある」だけにした（描き終えなかったフレーム・予算や置き場の拒否で画素を捨てた後。初めは偽で、画面の絵の有無は走査器の範囲〈初めと描き終えなかった後は全面〉と置き場が決める）。GPU の置き場の `lost` は主の描画先の印（`GpuDamagePass#keepsPixels`。描き終えたフレームの後だけ真）と重ねて持ち、層を捨てるたびに立てて入るフレームを全面にしていたので消した（`cross-frame-state.txt` も直した）。
  - 試験: `MotionPartialRepaintTest#layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea`（CPU。2 つの補間・グループの効果の内側の層・入った次のフレームに抜ける層）、`GpuRetainedLayersTest`・`VkRetainedLayersTest` の同名の試験（場面 `RetainedLayerScenes.ENTER_LEAVE`。補間がフレームの間隔より短い箱を含む）。毎フレーム新しい描画器の全面描画と画素一致し、全面は最初の 1 回だけ。変更前は CPU 11 回・GL 9 回で落ち、抜けるフレームに範囲を足さない変異は CPU で落ちる。
  - 結果（交互 A/B。JDK 21・1 スレッド・HEAD `72629843`）: `card-grid-3000:animate` の全面 35 → 1 回 / 360 フレーム。入る・抜けるフレームは 16.53 → 15.59 ms（同じフレームの番号で比べた 3 回の中央値。入るフレームだけでは 19.62 → 18.47 ms）、平均は ±2% の内（5 回の中央値 12.51 → 12.70 ms、別の 3 回で 12.79 → 12.46 ms。CPU の全面の描画は入るフレームの費用の小さな部分で、残りは同じフレームに 24 枚のカードのスタイルを変える仕事）。GL の平均 3.21 → 3.12 ms（3 回）。`scrolllive`・`showcase:hover` は全面 2 → 1 回で時間は同等。ゲートの 3 回中央値は HEAD と交互に 2 回ずつで `scrolllive` 14.32〜14.77・14.10〜14.61 ms、`animate` 16.76〜16.93・17.05〜17.22 ms（この日のゲートの子は直接の起動より 3 割重いが HEAD も同じ）。`costGate` の `hud_test text cpu` の +6.3% は逃避解析を切ると HEAD と同じ 43,321 B。
- ① 測り直し（完了 2026-12-14。HEAD `1a19d2e0`・REPS 3・25 場面すべて比較可。値は [BENCHMARK](../BENCHMARK.md)）: draw の比はホイール 1.56・1.52（M6g-0 の 2.57・3.93）、直接のスクロール（GL）1.05・0.89（2.04・2.69）、showcase の hover の CPU 5.58・DPR 2 8.23、静止のアニメーション 3.70、全体の font-size の GL 2.74・6.89。1.15 倍以下になった場面: スクロール（CPU）・幅の変更・画面外の文字・直接のスクロール（GL）。
  - ホイールの比べ方: 減速を Chrome に合わせた。headless の Chrome の CDP のホイール（`Input.dispatchMouseEvent` の `mouseWheel`）は減速せず、届いた約 2 フレーム後に 40px を 1 度に動かす（探査: rAF ごとの位置を 300 フレーム記録）。:core の計測の駆動（`CoreTrial`）は `ScrollInput#wheel` で 1 目盛りずつすぐ動かす（製品の減速 `view.scroll` は変えない。ゲートは前からすぐ動かす `wheel`）。窓の中の移動量は両側 2,000px になった（減速では 1,796px）。両側の描くフレームの数が違う（:core 50・Chrome 150。Chrome は動かないフレームも描く）ので、1 フレームの比は違う仕事のフレームを比べる。`pair.md` に入力 1 つあたりの和（平均 × 回数 ÷ 入力の数）の比の表を足した（`PairSummary`。描いたフレームの数が両側で違う場面だけ）: draw 2.70・2.51、cpu 1.30・1.31。
  - 区間の違い: Chrome の draw は GPU のプロセスの `Display::DrawAndSwap` だけで、主スレッドの描画と画素化の仕事を含まない。:core の draw は描く命令の生成・GPU への送出（GL）か画素化（CPU）を含む。比はこの違いを含んだまま記録する。
- ② 内訳と削った量（完了 2026-12-14）:
  - showcase の hover の CPU: 描く段の 8 割が画素化で、描き直す画素は 1 フレーム 12.3 万（画面の 26%）。離れた 2 つのボタン（`[424,28]` と `[238,305]`）の範囲を `DamageRegion#seal` が外接矩形 1 つ（320×384）のタイルで封じ、間の止まった画素まで描いていた。範囲を重ならないタイルの塊（`ScissorSet`。最大 16。辺を丸ごと共有する塊は合わせる `joinAligned`）に分け（`DamageRegion#sealBlocks`。塊の面積が外接矩形の半分を超えれば分けない）、項目を掛かる塊ごとに塗りを塊へ収めて描く（`SceneRasterizer#drawItemIn`。掛かるかは描き直す範囲と同じ余白 `DrawOps#inkPad` で見る）。親へ直に重ねる層・背景のフィルター（`CpuRaster#closeCpuLayer`）と保つ層の写し（`RetainedLayers#paste`）は塊ごとに切り、フィルターの層の中は塊を広げると重なるので外接矩形で描いて重ねるときに切る。保つ層の段（`RetainedLayers`）も同じ塊で描き、重ねる範囲も塊ごと。描き直す画素は 12.3 万 → 3.3 万。走査を塊の数だけ繰り返す形は、保つ層の簿記が 1 フレーム 1 走査を前提にするので取らなかった。GPU へ重ねる経路は前から塊ごとの鋏（M3e-8）。
  - 途中で見つけた不具合: 保つ層が入って並びの変化で同じフレームを描き直す走査の始めに、1 度目の走査が描いた画素を描いた範囲の外接矩形で消していた（`RetainedSegments#begin`）ので、塊の間の前のフレームの絵が透明になった。描いた分は前の範囲のタイルの中で、今の範囲のタイルが覆うので、タイルで消す（`regression-catalog.txt`）。
  - 静止のアニメーション（GL）: 1 フレーム 0.40〜0.46 ms のうち走査 37%・項目の画素化（CPU 側）19%・記録 12.5%・GL の呼び出し 9%・姿勢 9%。図形 613・字形 483・描く命令 3.95 回。保つ層は 0（動く小さな項目は保つ値打ちの模型で層にならない）で、段のテクスチャも無いので毎フレーム全ての動く項目を走査し組み立てる。項目を GPU の鋏の塊で足切りする試み（図形 613 → 330）は描く段の時間を 3% しか減らさず捨てた。減らすには動く項目を層として保つか、走査を動く節だけにする構造が要る（スパイクで決める）。CPU では塊に分けて 1.01 → 0.86 ms（交互 A/B 3 回の中央値）。
  - 全体の font-size の GL: 描く段の項目の時間の 2/3 が文字の整形のやり直し（`TextRaster#buildTextSetup`）で、字形のアトラスの送り直し（`AtlasPacker`）は 4%。レイアウトの側の整形と同じ根なので M8-13 で扱う。
  - 結果（交互 A/B。JDK 21・1 スレッド・3 回。HEAD `1a19d2e0` の worktree と交互）: showcase の hover の CPU 1.71 → **0.71 ms**（確保 147 → 112 KB/フレーム）、`animation_test.html` 静止の CPU 1.01 → **0.86 ms**、`item_block_test.html` の文字の CPU 5.0 → **2.5 ms**、large-list・showcase の文字と style・varied-list の文字の CPU は同等。Chrome 比の draw（`pair`）は showcase の hover の CPU 5.58 → **3.08**・DPR 2 で 8.23 → **3.78**（cpu 4.10 → 2.51）。`costGate` の確保は showcase の hover の CPU −39%・surface_test の hover −11%・scroll −45%・text −35%・animation_test の text −11%・item_block_test の text −5%（基準を Windows と Linux の実測の中間に締めた）。検証: 全件の `:core:test`・`:core-vulkan:test`・`:core-desktop:test`、`FrameOracle`（`-Pverify.oracle=true`）・`WptSmokeTest`・`RealDocumentFramesTest`、`memoryAndLatencyGate` は上限内、`scripts/ci-linux.ps1 -Full`（Linux の 4,741 件）。
  - 試験: `SplitDamagePixelTest`（離れた 2 つの変化・塊の間をまたぐ文字・影・フィルター・混ぜ・背景のフィルター・不透明度の群・角丸の切り抜きで毎フレーム全面描画と画素一致、塊の間を描き直さない、showcase の保つ層の出入りで全面描画と一致）、`DamageRegionTest`・`ScissorSetTest`・`PairSummaryTest` に各 1 件。分けない変異は塊の間を描き直さない試験で、外接矩形で消す変異は showcase の試験で落ちる。
- P2 画像の拡縮と色のフィルター（完了 2026-12-14）: 900×600 に 200×200 の箱 6 つを全面で描く探りで、式を 1 つずつ外して内訳を測った（JFR は数え上げのループの標本を落とすので使わない）。
  - 画像: 1 画素の 3/4 が浮動小数の双一次（4 つの画素の色ごとに掛けて `Math.round`）と、画素ごとに解き直す逆変換だった。画像を専用の命令 `ImageOp`（`OpPool`）にし、他の項目と同じくタイルに分けて後で描く（以前は描く場で全部を描く lambda）。標本の位置は 16.16 の固定小数で行の始めから歩み、重みは 1/256 の整数（`LayerComposite#mix`・`Blur.bilinear`。GPU のテクスチャの 8 ビットの端数と同じ精度）、軸に沿う画像は列と行の標本を先に表にする。角丸の内側（`Ring#coreBox`）は覆いを解かない。縮小の平均の標本も同じ経路。
  - 色のフィルター: 前の画素と同じ色なら前の結果、不透明な画素は α で割らない・掛けない、`Math.round` を同じ値を返す切り捨ての式に（`LayerFx#clamp255`）。値は前の式とビット単位で一致する（`ColorFilterPixelTest`）。
  - 画像の引き方: 描くたびに `SvgImage#looksLikeSvg` が `data:` の URI を本文ごと小文字に写していた（100 KB の画像で 1 回 205 µs・200 KB の確保）。種類だけを見る。壊れた `data:` の画像（`IOException`）は「無い」と覚える（以前は毎フレーム復号し直して 1 回 1.1 ms）。
  - 試験: `ImagePixelTest`（近道とタイルの有無で画素一致〈変形・DPR・`object-fit`・縮小・角丸・不透明度・角丸の切り抜き〉、拡縮しない画像は元の画素、平らな画像は平らなまま、拡大の縁は単調）・`ColorFilterPixelTest`（4 つの行列 × 3 つの不透明度で前の式と一致、丸めは半分の点の前後で `Math.round` と一致）・`UnreadableImageSourceCacheTest` に 3 件。軸の重みを外す・角丸の内側を広げる・不透明の近道で不透明度を落とす変異と、HEAD の `ImageProvider`・`SvgImage` で落ちる。
  - 結果（交互 A/B。JDK 21・1 スレッド・HEAD `d6ebfaf8` と 3 回 × 3 の中央値）: 1 画素の時間は画像の拡縮（10° 回転）37.3 → **10.4 ns**・回転なし 36.0 → **8.8 ns**、縮小（560 → 200。9 標本）308 → **80 ns**、単色の箱の色のフィルター（sepia + saturate）24.5 → **3.6 ns**、雑音の画像の色のフィルター 60 → **20 ns**。1 フレームは画像 9.09 → 2.62 ms・フィルター 6.0 → 0.98 ms。`LayerCost.Weights.CPU` の画像を 43 → 10、色のフィルターを 21 → 2.6 に直した。
  - 検証: 全件の `:core:test`（4,245 件）・`:core-vulkan`・`:core-desktop`、`FrameOracle`、画素のゴールデン（`RealDocumentFramesTest`・`GoldenFrameTest`・`GpuBaselineTest`）は不変で緑。`:core:wptTiers` は HEAD と結果が同じ（段 1 の合格 12,143。一覧に対して落ちる 3 本と `<script>` の印の 2 本は HEAD でも同じ）。`costGate`・`memoryAndLatencyGate` は上限内。
- 残り（スパイクで決める）: 静止のアニメーションの GL（構造。上の ②）と、画像の縮小（80 ns。前もって縮めた画像を持つ値打ちと記憶の費用）。

<a id="m9-3d"></a>

#### M9-3D　確定したフレームから DOM への参照をなくす

[§1.8](#structure-audit) の P0 の 2 件を直す（決定 DN）。根は同じで、要素の識別が生きた DOM にある。

1. **再現を先に**　同じ `RenderFrame` の描き直し（`id` の変更・切り離し）と、`id` だけの変更の後の `HostContentCollector` を回帰テストにする。論理をワーカーで回し、描画の最中に DOM を変える試験も足す。
2. **識別を箱で確定する**　番号（`int`。文書に繋がっていない節は 0）と作者の `id` への参照を箱に写し、シーンへ渡す。`id` が変われば箱が変わり、シーンとホストの中身まで伝わる。レイアウトの入力の照合には入れない。`~番号` の文字列は要るときに写した値から作り、層ごとに持たない（保持ヒープを測る）。
3. **読み手を移す**　描画・層割り・当たり判定・補間の鍵・スクロールの鍵・ホストの中身が写した値だけを読む。DOM の要素が要るのは入力を受け取る論理の側だけで、番号から引く。番号の再利用で、古いフレームの要素を新しい要素と取り違えないことを確かめる。
4. **番人を直す**　`BoundaryGuards.DOM_IDENTITY` から `HtmlNode#key`・`#nodeId`・`#paintHandle`・`#scrollContentKey` を外し、描画からの呼び出しを 0 にする。`HostContentCollector` に ID の比較を足して済ませない。

**完了条件**　上の試験が通り、確定したフレームの画素・当たり・ホストの中身が、後の DOM の変更で変わらない。描画の側から DOM への読み書き 0（番人。変異で落ちる）。`FrameOracle`・`costGate`・`memoryAndLatencyGate` が退行しない。

**到達点（2026-12-15。完了）**　箱（`BoxNode`）が作るときに節の番号（`number`）・鍵（作者の `id` か節が持つ派生鍵 `~番号` の文字列の参照。文字の節は null で `key()` が番号から作る）・印（文書に繋がっているか・使い捨ての節か）を写し、箱を使い回す照合（`sameIdentity`。疑似要素・マーカー・表の匿名の箱は持ち主で照らす）に入れた。`id` だけの変更も箱の変化としてシーンの根とホストの中身の 1 層メモまで届く。レイアウトの入力の照合には入れない。`SceneLayer` の `nodeId`・`key()`・`paintHandle()`・`virtualNode()`、生成した箱の鍵（`SceneNodes`）、補間の鍵（`StackingMotion#keyOf`）、描く項目の整数鍵（`BoxItemPainter`・`ItemProps`・`PaintSupport`・`SceneTraversal`）、3D の世界の番号（`ControlPainter`）、要素の問い（`SceneQuery`）は箱から読む。層の `node` は論理の側だけが使う不透明な参照のまま残した（番号から引き直すと、番号を再利用した新しい要素と取り違える）。描画のパッケージに残っていた論理の側の読みは、論理の側で写すように直した: スクロール量の写し `ScrollOffsets` は写しを作るときに番号を持ち（`ScrollState` を論理の側の `common` へ移した。番人はパッケージで数える）、描画は番号で層を引いて `node ==` で照らす。補間の記録 `StyleMotionLog` は記録したときの番号を持ち、補間の表 `StyleMotion` は「節がまだ文書にあるか」を持ち主（`EngineView`・`FrameRender`）から受け取る。`MotionFrame.keyOf(HtmlNode)`・`HtmlNode#scrollContentKey` とその覚え（`NodeRare` の 2 欄）を消した。`HtmlNode#paintHandle` は根まで辿っていたので、番号の空間に文書の印を持たせて O(1) にした（箱ごとに写すと組み立てが深さに比例するため）。番人 `dom-read` から節の同一性の札の例外（`DOM_IDENTITY`）を外し、描画とレイアウトのクラスが参照する DOM の型のメンバーは 0（`BoundaryFixture` の変異で `HtmlNode#key`・`#paintHandle` を数えることを確かめる）。試験は `FrameIdentityTest` 5 件（確定したフレームを `id` の変更・切り離しの後に描き直す〈論理の 1 歩の有無〉、`id` だけの変更とホストの中身の集め手・当たり判定、番号の再利用、論理のワーカーが描画の最中に DOM を変え続ける）。番号の再利用の 1 件は直す前から通った（層が参照を持つため。番人として残す）。直す前は残り 4 件が落ちた。当たり判定がまだ遷移の変形を追わない（§1.8 の M9-4 の行）ので、動く箱は静的な位置で当てる。

検証: `:core:test` 全件・`:mod:test`・`:mod:runGameTestServer`（5 件）・`costGate`・`memoryAndLatencyGate` が緑。WPT の段は増減 0（段 1 10,244・段 2 1,059）。保持ヒープは HEAD の worktree と交互 3 回の中央値で `varied-list-2000 open` 12.525 → 12.729 MB（+0.20 MB・+1.6%。箱の欄と、id の無い全要素の派生鍵の文字列。以前は描いた要素だけが作った）、`large-list-2000 open` 2.406 → 2.426 MB、`voidwave open` 3.428 → 3.447 MB。派生鍵を写さずに作者の `id` だけを写し、`~番号` を読むたびに作る版も試したが、描くたびに文字列を作るので `costGate` の 15 行の確保が基準を超えた（採らない。描く経路が鍵の文字列を読む所を整数の鍵へ移せば外せる）。

<a id="m9-3b"></a>

#### M9-3B　視覚値の残りと描画命令を整理する

- M9-3A と合わせて視覚複合値 38 件を対象にする。背景、マスク、境界画像、角丸、影、文字装飾、`object-position` 等を `Storage.VALUE` へ移す。`BorderImage` の rem 固定、`ObjectFit` のフォント寸法無視、`BoxDecorations` の空白分割、文字の指定の往復、変形・書体・角丸の重複計算を解消する。
- `TextProps` は導入済み。`DrawOps`・`MetaWords`・`OpItem` から events、title、transition を外し、単一の多段勾配命令へ移す。命令の語彙は M9-3C で原始的なものだけにした語彙に足し、要素や部品の種類を命令に戻さない（フォームの `ElementType` と要素名・`ElementTraits` の判定は M9-3C で消す）。
- `mask-composite`、`background-clip:text`、96 辺を超える `clip-path` のラスタマスクを実装し、将来の `Matrix4x4` への拡張点を確保する。
- **ホストの中身（2026-12-15）**　`events` を属性の写し（`SceneLayer#values`）に置き換えるだけでは、GIF の判定を含む `media-loop`・`media-muted`、正規化した切り出し、3D の世界の番号、Canvas の寸法が失われる。`HostContent` を動画・Canvas・3D・テクスチャごとの不変の型にし、エンジンが解いた値を渡す。重ね描き（`OverlayOps`）の中身も同じ型にする。MOD が使う `core.paint` の内部の型もここで減らす（残りは M6f。M6a-5 の条件 ②）。
- **画像の候補（2026-12-15。[§1.8](#structure-audit)）**　`srcset`・`sizes` の選択を箱の組み立て（`ReplacedInput`）の 1 か所で実際の DPR とビューポートから行い、URL・密度・固有の寸法を寸法・描画・透過の当たり判定が読む。DPR の変化で要る要素だけを作り直す。
- **WPT の系統（2026-12-14 追加。[§1.7](#wpt-audit)、736 件）**　CSS2/backgrounds 218（background-position 105・background 39）、css-backgrounds の background-size 100（vector 系）、css-masking の mask-image 63、CSS2/borders・css-borders（border-image・幅）、css-images のグラデーション 36・image-set 21、css-transforms・filter-effects・compositing の実装済みの名前だけの不合格。型に移すときに値の解決（位置の %・`background-size` の比率・繰り返し）の決定元を 1 つにし、[M8-15〜20 の共通](#m8-wpt) の手順で確かめる。

**完了条件**　描画での CSS 再解析と旧命令の不要な欄が、M9-4 で消す補間の分（`BoxAnimation`・`transition`）を除いて 0（タグの読みは M9-3C で 0）。画像の候補を選ぶ所が 1 か所で、DPR 1・2 の寸法・描画・当たり判定が同じ候補を使う。視覚機能 1 件の手編集は 4 ファイル以内。背景・マスク・フィルタの WPT を改善し（§1.7 の系統ごとに原因と増減を記録）、3 者の画素を比較する。

**到達点（① 2026-12-15）**　背景・マスクの層の `position`・`size`・`repeat`・`origin`/`clip`・`mask-mode` と `border-image-source`・`border-image-repeat` を宣言の表で `Storage.VALUE` の型にした（`LayerPositions`・`LayerSizes`・`LayerRepeats`・`LayerBoxes`・`MaskModes`・`ImageLayers`・`BorderImageRepeat`）。長さは `CompiledLength`（`calc()` も 1 つの値）、語は大文字・小文字を問わない。`ImageLayers` は層ごとの URL と `image-set()` の候補を 1 度だけ読む。凍結した例外 `BoxDecorations#POSITION_CACHE`・`REPEAT_CACHE` を消し、描画の `css-parse` は 22 ファイル 225 件 → 196 件（`BoxDecorations` 39 → 16・`SceneLayerProps` 9 → 3）、`css-helper` は 10 ファイル 36 件 → 9 ファイル 33 件。直した欠陥は 3 つ。(1) 背景の `url()` の画像の固有の大きさを描画がホストの解決だけから引き、単体のビューと WPT の道具では画像が配置領域いっぱいに伸びた。箱の組み立てでビューの画像の読み方の大きさを箱へ写し（`LayerImageSizes`。`BoxExtras` の欄）、取得が済んだら台帳が背景の画像を持つ要素を作り直す。WPT の道具も `<img>` と背景に画像の大きさを渡す（以前は渡さず、両側とも画像を描かない偶然の一致があった）。(2) 敷き詰めを 1 枚 1 項目にして 1 層 400 項目で打ち切り、小さな画像は箱の一部しか描かなかった。隙間なく並ぶ軸を格子に並べた 1 項目（`ImageRepeat`。命令の語の欄）にし、並べた画素は描画器が元の画素ごとに作って使い回す（`RepeatedImages`。描画器 1 つが持つ）。タイルを伸ばすときは描画器が 1 枚ずつ自分の縁で止めて貼る（並べた 1 枚を伸ばすと継ぎ目に隣の色が 1/4 混ざった。変異で再現）。(3) `border-image-repeat` を読まずに全ての区画を伸ばした。WPT は一覧の更新で段 1 +631・段 2 +7（CSS2 +421・css-backgrounds +61・css-sizing +39・css-flexbox +38・css-borders +26 ほか）。この段の変更の分は段 1 +625・段 2 +1・後退 0（同じ木で HEAD を走らせた結果との比）。途中の版で敷き詰めの上限が外れて 8 本、並べた 1 枚を伸ばして 2 本が落ち、上の (2) で全て戻した。前の段（`feec3c16` 以降、一覧を更新していなかった間）の未記録の増加（段 1 +9・段 2 +6）と後退 3 本（`ruby-base-different-size`・`ruby-bidi-004`・`letter-spacing-212`。ruby の注記の位置）と JS 未実行の印の 2 本を、HEAD の実行で確かめて一覧から外した（原因の段は未特定）。試験は `TypedBackgroundLayersTest` 9 件・`BorderImageRepeatTest` 4 件・`AsyncImageDecodeTest#backgroundImagesTakeTheirSizeWhenTheRemoteImageArrives`。`costGate` は 35 行の確保が減った（描くたびの背景の値の区切り直しが消えた。`oof-siblings-1000 resizeexact` −37.6%・`showcase style` −22.7%・各文書の `open` −8〜10% ほか。HEAD の worktree では全行が基準の内）ので、その 35 行の基準を締めた。Linux だけで基準の下へずれた 4 行（`animation_test.html hover`・`hover cpu`・`hud_test.html text`・`text cpu`。Linux の親との交互 A/B で −5〜8% を確かめた）は Windows と Linux の実測の中間に締めた。`memoryAndLatencyGate` は緑。画像の層と枠の画像の描き方は `LayerImagePainter` に切り出した（`BoxDecorationPainter` が 600 行を超えたため）。

**到達点（② 2026-12-15 の途中）**　グラデーションを `CssGradient`（線形・放射・円錐。色の止まり〈色と素の `currentcolor` の印・位置の `CompiledLength`・中間の印〉、補間の色空間、放射の大きさの語と中心の `LayerPositions.Position`。円錐の角度は宣言の解析で割合へ）にし、`ImageLayers` が層ごとに 1 度だけ読む。凍結した例外 `Gradients#PARSE_CACHE` を消した。`border-image-slice`・`width`・`outset` は `BorderImageEdges`（1〜4 値の展開と `fill`。長さは `CompiledLength`）にし、描画はビューポートと字の大きさで解く（以前は `rem` を 16px、`vw`・`vh` を 0 で読んだ）。`border-image-outset` は読んでいなかったので実装した（枠画像の領域を外へ広げる）。`object-position` は `LayerPositions` にし、シーンを組むときに要素の字の大きさ・ビューポートで余白の一次式 `ObjectPosition` に解いて項目の型付きの欄（`MetaWords#POSITION`）で描画器と当たり判定へ渡す（以前は項目の属性の文字列を置くたびに区切り直し、`em` は 16px、`calc()`・`vw` は読めずに中央だった）。`box-shadow`・`text-shadow` は `ShadowList`（影ごとの長さ・色・`inset`）にし、描くたびの区切り直しを消した。描画の `css-parse` は 22 ファイル 196 件 → 19 ファイル 79 件（`Gradients` 55・`ObjectFit` 25・`BorderImage` 19・`BoxDecorations` 16 → 2 ほか）、`css-helper` は 9 ファイル 33 件 → 6 ファイル 16 件、描画の単位の表は 10 → 1 件。WPT は段 1 +5（`border-image-011`・`border-image-shorthand-003`・`border-image-width-005`・`006`・`009`）・後退 0（同じ木で HEAD との比）。試験は `TypedGradientsTest` 5 件・`BorderImageEdgesTest` 3 件・`ShadowListTest` 2 件・`ImageSourcesTest#objectPositionResolvesFontViewportAndCalcLengths` と、既存の試験を型の口へ移したもの。角丸は既に `Corners` で解いた値を共有しており、描画の読み直しは無い。

**到達点（② の続き 2026-12-15）**　角丸の各角を `CornerRadius`（横と縦の `CompiledLength` と、箱の大きさに依らない印）にし、角丸の解き方は宣言の解析の型から読む（以前は描くたびに角の文字列を区切り直した）。補間の色空間の名前（`srgb`・`oklab`）は混色器の定数にした。枠・輪郭・段の罫の線種は `BorderStyle` の列挙で比べ、`accent-color`・`-webkit-text-stroke-color` は色の種類の算出値（`currentcolor` の印）、`mix-blend-mode` は語の列挙から `BlendMode` を引く（以前は描画が文字列を比べた）。多段の勾配は停止点の並びを持つ 1 つの描く命令にした（`ShaderGradient`: 形の値・繰り返し・停止点の位置と色・区間のヒントの指数）。以前は 2 色の区間ごとに描く項目を作って同じ矩形に重ね、範囲の外を捨てた。補間の色空間の指定（`in oklab`）では 1 タイルが 64〜512 項目になり、CPU は区間を束ね直し、区間の縁 ±0.001 を 2 回塗った。GPU は停止点を続きの連続したスロットに書き（頭 8・停止点ごとに 6 float）、op 5 が停止点を二分探索する。CPU の `GradientRamp` は 1 つの命令から表を作る（停止点の掛かる升だけ式を解く）。重ね塗りが隠していた CPU の `float` の `atan2` の 45° ちょうどの誤差（`from 45deg` の円錐の停止点の線の上の画素が手前の色）も直した。描く命令のメタの `title` を消し、MOD のツールチップは要素の写し（`SceneLayer#values`）から読む。描画の `css-parse` は 19 ファイル 79 件 → 16 ファイル 69 件、`css-helper` は 6 ファイル 16 件 → 5 ファイル 14 件。項目の数は voidwave 1707 → 1698・surface_test 463 → 454。WPT は段 1 +1（`css-images/repeating-conic-gradient.html`）・後退 0。試験は `TypedCornerRadiusTest` 3 件・`GradientRampTest#randomStopsMatchTheShader`・`ShaderGradientTest#manyStopsStayOneOp`・GL の `multiStopGradientSpanningSlotsMatchesCpu`（停止点 65 を CPU と比べ、図形 1 つ）・`FilterAndBlendTest#keywordsMapToTheSameNamedBlendMode`・`MinecraftHostSurfaceTest` の透明な要素の `title`。`CssSyntax#VALUE_CACHE` は外すと `costGate` の 7 行が遅れたので残し、読み手を §3.2 に記録した。

**到達点（② の続き・ホストの中身と画像の候補 2026-12-15）**　描く項目の属性の文字列の表 `events` を消し、置換の中身を sealed の型の値 `ItemContent` で渡す（`VideoContent`〈`loop`・`muted`。GIF は両方〉・`CanvasContent`〈箱の組み立てが読んだ画素の大きさ。既定 300×150・1 辺 8,192 まで〉・`WorldContent`〈`<scene-3d>` の世界の番号〉・`HostSceneContent`〈ホストの場面の属性の写し〉）。`DrawOps` は中身のある項目だけが参照の欄を持ち、重ね描き（`OverlayOps`）・`HostContent`・`HostTextures#wants` も同じ型を読む。`ItemProps` の `on*`・素通しの `data-*` の写しと前の表を使い回す仕掛けも消した（当たり判定と MOD の入力は前から要素の写し `SceneLayer#values` を読み、項目の表は誰も読んでいなかった）。MOD は場面の属性の名前（`data-blocks`・`slice-y`・`auto-rotate`）を自分で読む。読まれていなかった `hit-alpha`・`data-syntax`・3D の `orbit` の印も消えた。画像の候補（§1.8 の P1）は、`srcset`・`sizes` の選択を箱の組み立て（`ReplacedInput#source`・`density`）の 1 か所で実際の DPR（`@media (resolution)` と同じシートの環境の値）とビューポートから行い、寸法・描画（`ControlPainter`）・透過の当たり判定（`SceneHitGeometry`）が同じ値を読む。ホストの要素の参照先の解決・遠くの GIF の印・`data-hit-alpha` の閾値も同じ所で解く。要素のスタイルの `src`（`@font-face` の記述子）を画像の出どころとして読む独自の拡張は外した。描画の `css-parse` は 16 ファイル 69 件 → 14 ファイル 57 件（`ControlPainter` 9 → 2・`ItemProps` 3 → 0・`SceneHitGeometry` 2 → 0）。試験は `ImageCandidateTest` 3 件（直す前は DPR 2 で寸法が `lo` の 40×20、DPR の変化で描画だけが選び直した）・`ItemPropsContentTest` 4 件・MOD の `WebSceneContextAttributesTest`、番人 `ArchitectureHealthTest#itemAttributeTableStaysGone`（`PaintItem` に `events()` を戻す変異で落ちる）。`costGate` は `showcase resizeexact` の確保が 699 → 655 KB（−6.3%。変更前のコミットとの交互 3 回。項目の属性の写しが消えた）なので基準を締めた。ほかの行と `memoryAndLatencyGate` は緑。検証は `:core:test`（4,304 件）・`:core-desktop:test`・`:mod:test`（403 件）・`:mod:runGameTestServer`（5 件）。

**到達点（② の続き・描画の字句と DPR 2026-12-15）**　range・progress・meter の値の位置と色の入力の値の色は、箱の組み立てが HTML の規則で 1 度だけ解いて要素の写し（`DomValues#fraction`・`#color`。`ControlNumbers`）に置く。直した欠陥は、値の無い range を最小に描いた（規則は範囲の中点）・`"3 units"` のような末尾のある数を既定にした・`step` に揃えなかった（刻みの基点は Chrome と同じ `min`）・`max` が 0 以下の progress を空で描いた・progress が持たない `min` を読んだ・色の入力が CSS の色を何でも通し、値の無い入力を独自の水色で描いた（規則は `#rrggbb` 以外 `#000000`）。エンジンが描いた SVG の画素と枠画像の切り出しは項目の文字（`raster:`・`crop:x,y,w,h:url`）に書かず、置換の中身の型（`RasterImage`・`ImageCrop`）で渡す。URL だけを解く MOD の画像の口は `crop:` の文字を読めず、MOD で border-image が描かれなかった（`BorderImageTest#aHostProviderThatOnlyResolvesUrlsStillPaintsTheSlices`）。項目の文字の `texture:` の形と `TextureRef#parse` も消し、ホストのテクスチャは `HostTextures` だけが答える。誰も読まない項目の数の語（`data-count`）と独自の属性 `data-pan-x`・`data-pan-y`・`data-zoom`・`data-pan-zoom` も消した（決定 CH）。資源の URL の種類は `core.net.ResourceUrls` の 1 か所（scheme の大文字・小文字を問わない）で、画像・SVG・書体・3D・箱の組み立て・ビューアが読む。`clip-path: path()` は算出値を作るときに辺の列へ平らにする（`PathEdges`。以前は層を組むたびにパスの文字を読んだ）。DPR の変化はビューが全ての要素を無効にし（`invalidateAll`）解き方ごと組み直していたのを、解き方の差し替えで `srcset` の画像とルート要素だけを解き直し、シーンを組む道具だけを作り直して描く項目を新しい DPR で組む形にした（90 節の文書で 90 → 4 節以下。`@media (resolution)` が替われば全て）。比較役 `FrameOracle` は面の DPR で一から組むようにした（DPR 1 で組んで、正しい増分を誤りと判定した）。描画の `css-parse` は 14 ファイル 57 件 → 2 ファイル 15 件（`BoxAnimation` 14・`BoxDecorationPainter` 1）、`css-helper` は 5 ファイル 14 件 → 4 ファイル 13 件。試験は `ControlValueFractionTest` 5 件・`DprChangeTest` 2 件・`ResourceUrlsTest` 2 件・`BorderImageTest` の 2 件・`ReplacedElementsTest` と `ImageAttemptTest`・`TextureRefTest`・GL の外のテクスチャの試験を型の中身へ移したもの・`SurfaceResourcesTest#anEngineDrawnSvgIsNotAskedFromTheSourceUnderAnInternalKey`（利用者の画像の口へ内部の鍵 `raster:…` を URL として渡していた）。検証は `:core:test`（4,315 件）・`:core-desktop:test`（81 件）・`:mod:test`（403 件）・`:mod:runGameTestServer`（5 件）・`memoryAndLatencyGate`・WPT の段の全件（増減 0）。`costGate` は確保が減った `showcase style cpu`（55,660 → 52,795 B・−5.1%）の基準を締めた（ほかの行は基準の内）。

**到達点（② の続き・画像としての SVG の文書 2026-12-16）**　画像としての SVG の文書を、寸法（`<img>` は `data:` だけ）と描画（文脈の差し込み口 `PaintServices#svg` だけ。単体のビューでは `data:` だけ、MOD では資源）が別々に引き、ビューの画像の読み手（`ImageProvider`。ファイル・クラスパス・取得した `http(s)`）を通らなかった。単体のビューと WPT の道具ではファイルの SVG の `mask-image` が掛からず要素がそのまま見え（css-masking の `mask-size`・`mask-position`・`mask-repeat` の 40 本が落ちていた主因）、背景の SVG は描かれず、`<img>` は既定の大きさだった。`ImageProvider#svg`（読んだ文書を覚える。取得中の `http(s)` と置かれていないファイルは覚えない）を足し、箱の組み立てがビューの読み方 `ViewImages`（ホストの取得元が先）から 1 度だけ引いて `LayerImages`（旧 `LayerImageSizes`。URL ごとの大きさと文書）と `ReplacedInput#svg` に写す。読み手の無い 1 回の描画（`FrameRender.document`）は `data:` の SVG だけ。合わせて直した既存の欠陥は 4 つ（SVG が描かれないことで WPT の両側が同じに見えていた）。(1) 置換要素の中身を枠の内側に置いた（padding の上まで画像が伸びた。WPT の `object-fit-*-png`・CSS2 の枠と流れの `<img>` の多くがこれで落ちていた）。中身は内容の箱に置き、角は padding の分だけ小さくし、透過の当たり判定も同じ箱で読む。(2) 箱の背景色を中身の項目に載せたので、`<img>` の背景が枠の内側だけに塗られ、`background-image` は描かれなかった。背景・枠・枠画像・内側の影は既定の箱と同じ `drawDefaultBlockElement` で描き、中身の項目は背景を持たない（`<img>`・`<video>` ごとに背景の項目が 1 つ増える。voidwave 1698 → 1723 項目。画素は Windows のゴールデンで変わらない）。(3) `<video>` の `poster` を読まなかった。動画の無い `video` はポスターの画像を描き、固有の大きさもポスターから（`ReplacedInput#poster`。取得が済めば台帳が作り直す）。(4) 幅か高さが 0 の `viewBox` の SVG を描いた（SVG 1.1 §7.7 では描かない）。`SvgRenderer` の図形のパスは `SvgShapes` に分けた（600 行以下になり、上限の表から外れた）。WPT は段 1 +275・段 2 +11（同じ木で HEAD の一覧と比べた）。偶然の一致が外れた 6 本は §4.3 に記録した。試験は `SvgImageDocumentTest` 6 件（層の描画を差し込み口へ戻す変異で 3 件落ちる）。`costGate` は確保・時間とも基準の内で、`<img>` のある 7 文書の項目数だけを取り直した（21 行）。`memoryAndLatencyGate` は緑。

**到達点（② の続き・`mask-composite` 2026-12-16）**　`mask-composite` を読まず、全てのマスクの層を `add` で重ねていた。算出値は型 `MaskComposites`（層の数に合わせて繰り返す。一番下の層の演算は使わない）にし、シーンの効果 `LayerEffects#maskComposites` と層の指定 `LayerSpec#maskComposites` に層ごとの演算 `CompositeOp` を持つ。走査は `add` でない層の項目（部品の番号から層を読む `PaintParts#maskLayerOf`）をマスクの層の中の層（`LayerSpec#composite`）にまとめ、CPU が閉じるときに層の全体を演算（source-out・source-in・xor）で下の層の結果へ重ねる（`LayerFx#composite`。source-out・source-in は下の層の描いた範囲の全部を読む）。演算をタイルごとに掛けると後のタイルが前のタイルを消すので、層にまとめるのが要る。GPU の描画器はその箱を CPU の層に落とす（`GpuLayerAttempt`。層ごとの演算を GPU が持たないため）。文字列の鍵の節（疑似要素）は部品の番号を持たないので `add` で重ねる（制約）。試験は `MaskCompositeTest` 7 件（タイルごとに演算する・GPU が層を持つ変異でそれぞれ落ちる）。WPT は段 1 +4・後退 0。`mask-composite-1b`・`2b`（PNG）と `1c`（`url(#id)`）は参照の側の欠陥（寸法の無い SVG の背景を 300×150 で描く）と文書内の `<mask>` の未対応で残る。`costGate`・`memoryAndLatencyGate` は緑。

**到達点（② の続き・`data-hit-alpha` の撤去 2026-12-16）**　画像の透明な画素で当たりを下へ通すエンジン独自の属性 `<img data-hit-alpha>` を消した（決定 CH。Web に同じ機能は無く、リポジトリの MOD・見本・HTML に使い手が無かった）。`ReplacedInput#hitAlpha`・`SceneHitGeometry` の判定・`SceneHitTest.AlphaHitTest` と文脈の欄・`EngineView#alphaMaskProvider`・`AlphaMask`・`AlphaMaskProvider`・`AlphaMasks` を外し、当たり判定の文脈は木・inert の述語・カリングの 3 欄になった。`ArchitectureHealthTest#hitAlphaAttributeStaysGone` が属性の読み手を、`removedTypesStayGone` が 4 つの型の再登場を落とす（読み手を戻す変異で赤を確かめた）。要るなら MOD の側から利用者の Java の API として足す。

**到達点（② の続き・SVG の固有の大きさ 2026-12-16）**　背景・マスクの層の画像の固有の大きさを「幅と高さが揃うか、無いか」でしか持たず、寸法の無い SVG は 300×150（描画も 300×150 の文書を縮めた）、`viewBox` だけの SVG は `viewBox` の数で描き、比は `viewBox` を幅と高さより先にした。固有の大きさを幅・高さ・比の `NaturalSize`（無い値は NaN。`SvgImage#naturalWidth` ほか。比は幅と高さが揃えばその比、でなければ `viewBox`）で `LayerImages` に写し、タイルの大きさは CSS Images 3 §5.3 の既定の大きさの決め方（既定の物の大きさは配置領域。比だけなら収める。`LayerTileSize`。`BoxDecorations#tiles` から分けた）で決める。寸法の無い文書は具体的な大きさ（CSS px）をビューポートにして描く（`SvgSnapshot#render`。300×150 の文書を縮めない）。背景の側が正しくなって `<img>` の `object-fit: none`・`scale-down` の偶然の一致（両側とも `viewBox` の数）が外れたので、置換要素の SVG の置く大きさも内容の箱を既定の物の大きさにして同じ決め方で補う。WPT は段 1 +112（css-backgrounds +56〈`background-size/vector` の大半〉・css-transforms +48〈SVG の背景で描く参照〉・css-masking +4〈`mask-composite-1b`・`2b` ほか〉・CSS2 +3・css-images +1）・後退 0。試験は `SvgImageDocumentTest` に 4 件（比の順・`<img>` の置き方を戻す変異でそれぞれ落ちる）。`costGate`・`memoryAndLatencyGate` は緑。

**到達点（② の続き・`background-clip:text` 2026-12-16）**　`background-clip:text` の箱を重ねの文脈にして部分木全体を 1 枚の層に描き、その層を子孫の文字の形で切っていた。子孫の背景・枠と `z-index` が負の位置指定の子まで文字の形に切られ（WPT `clip-text-out-of-flow-child`）、文字の無い断片はマスクが空なのでマスクを外して背景が全面に出た（`clip-text-fragmentation`。段組みの 1 段目が改行だけ）。CSS Backgrounds 4 §2.3 のとおり箱自身の背景だけを、箱と流れの中・浮動の子孫の文字の形で切る形にした。生成器が `text` の層のタイルと色の矩形（インラインの断片の背景色を含む）に命令の印 `DrawOps#CLIP_TEXT` を付け、組み立て（`ItemComposer#composeAll`）が印の続く並びの直後に、走査の間だけ組むマスクの文字（`ClipTextMasks`。位置指定で流れの外へ出た子孫は含めない）を同じ親の錨で差し込み、走査器（`SceneWalker#clipTextChain`）が並びを効果がマスクだけの層 `LayerSpec#CLIP_TEXT` にまとめ、文字をその層のマスクの層に描く。文字が無ければ背景を描かない。箱は重ねの文脈を作らない（`SceneLayerProps#styleHasMask` から外した。`WalkSupport#maskTexts` と箱のマスクの文字は消した）。合わせて直した既存の欠陥は 2 つ（WPT `clip-text-flex`・`clip-text-scaled` の縁が最大 119/255 違った）。(1) マスクの字を白で描いたので、描画器の明るい字の補正（`GlyphBitmap#withTextContrast`）で縁が濃くなった。見える背景色（無ければ黒）の不透明な色で描く。(2) CPU のアルファのマスクの係数を `a / 255` で丸め直して 1/255 ずれた。`a + 1` で被覆の係数に戻す（`LayerFx#mask`。css-masking の WPT の増減 0）。WPT は段 1 +4（css-backgrounds 284 → 288）・後退 0。残る `clip-text-dynamic-2`・`dynamic-text-change`・`on-body-scroll` は `<script>` の試験。試験は `BackgroundClipTextTest` 7 件（GL を含む。重ねの文脈に戻す・空のマスクで背景を描く・白のマスク・旧の丸めの変異でそれぞれ落ちる）。`costGate`・`memoryAndLatencyGate` は緑。

**到達点（② の続き・`clip-path` のラスタマスク 2026-12-16）**　`clip-path` の `path()` は算出値を作るときに許容誤差 0.25px で平らにした辺がシェーダーの uniform（`uClipD[96]`）に収まらなければ許容誤差を 64px まで倍々に広げ、`polygon()` と収まらないパスは頂点を等間隔に間引いた（櫛の歯が消える・大きな円が 1px 角張る。当たり判定も間引いた形で測った）。辺は図形のまま持ち（`PathEdges` の上限は算出値 1 つの大きさを抑える 8,192 本で、越えるパスだけ許容誤差を広げる）、96 本を越える多角形（`ClipShape#rasterized`）は CPU が辺を描く変換でデバイス画素へ写し、切る範囲だけをスキャンラインで塗った覆い率（`ClipCoverage`。`Rasterizer#fillEdges` は輪に分けない辺の列の入口）で切る。画素ごとに全ての辺を測る費用（画素 × 辺）が塗る費用（画素 + 辺 × 行）になる。GPU は前から uniform に収まらない図形の層を CPU の層で描いていたので（`GpuRenderBackend#beginGroup`。境を `ClipShape#MAX_EDGES` の 1 つにした）、どちらの描画器でも同じ画素になる。辺は変換の後で写すので、3D の変換（`Matrix4x4`）は写し方を足せば載る。背景のフィルターの貼る範囲の切り抜きも同じ覆い率を読む。試験は `ClipPathRasterTest` 7 件（GL を含む。頂点を間引く変異で 4 件、ラスタを半画素ずらす変異で閾の前後の比較が赤）。WPT は増減 0（96 辺を超える図形を使う試験が無い）。`clip-path-path-001`・`002` は参照の側の `<clipPath>` の `url(#clip)` が未対応で落ちている（残りの `url(#id)`）。

**到達点（② の続き・置換要素の SVG の固有の寸法 2026-12-16）**　置換要素の写し（`ReplacedInput`）が、画像としての SVG の欠けた固有の寸法を文書の既定の 300×150 で、文書の中の `<svg>` は `viewBox` の数か 300×150 で埋めた。`viewBox` だけの SVG（比だけを持つ）は包含ブロックの幅に広がらず、縮小して合わせる容器からはみ出した（`align-items-007`）。写しは固有の幅・高さ・比を「無ければ NaN」で持ち（文書の中の `<svg>` も画像としての SVG と同じ `SvgSize#of`・`#naturalRatio`。読めた画像か `known` と、待つ画像か `pending` を分けた）、レイアウト（`ReplacedFlow#defaultSized`）が CSS Images 3 §5.2 の既定の大きさの決め方で補う: 片方の寸法があれば比で他方、比が無ければ既定の物の大きさの側、比だけなら包含ブロックの幅（CSS2 §10.3.2。インラインの原子も幅を置換要素の整形に任せ、指定の高さと `min/max-height` を比で幅へ移す）。内在サイズは min-content 0・max-content 300（使えるインラインの寸法を内在サイズの鍵に足さない）。直した試験の期待値は 2 本（`ReplacedElementsTest` が `viewBox` の数を固有の大きさとして固定していた）。試験は `ReplacedElementsTest` 4 件（比だけの `<img>`・寸法の組み合わせ・縮小して合わせる箱と浮動・文書の中の `<svg>`）。WPT は段 1 +14（css-flexbox +9〈`align-items-007`・`svg-root-as-flex-item-002`・`004`・`005`・`flex-svg-no-intrinsic-column-001` ほか〉・css-sizing +4〈`svg-intrinsic-size-002`・`008`・`010`・`intrinsic-ratio-replaced-box-sizing`〉・CSS2 +1〈`inline-svg-100-percent-in-body`〉）・後退 0（途中で落ちた `replaced-aspect-ratio-stretch-fit-001`・`002`・`replaced-element-intrinsic-sizing-keywords` は、インラインの原子が幅を決め打ちして `min-height` の比の移しを飛ばしたもので、整形に任せて直した）。

**到達点（② の続き・文書の中の `<clipPath>`・`<mask>` の参照 2026-12-16）**　`clip-path: url(#id)` を読まずに切らず、`mask-image: url(#id)` は届かない画像として層を描かず（マスクを外して素のまま描いた）、`<clipPath>` の `clip-rule` は参照する要素のものを読んだ。算出値 `ClipPath#reference` と `MaskModes` の層ごとの `mask-mode` を足し、箱の組み立てが参照先を `SvgReference`（`<clipPath>`・`<mask>` の部分木の写し `SvgSnapshot` と、文書のカスケードの値）に写す: `clip-path` は `BoxExtras#clip`、`mask-image` の `#id` の層は `LayerImages`（描画は DOM を読まない）。`<clipPath>` は子ごとの形（`<use>` の先の図形・子と `<clipPath>` の `transform`・子の `clip-rule`。`SvgClipPaths`）を、`clipPathUnits` に従い枠の箱の座標（`objectBoundingBox` は箱の寸法を掛けてから平らにする）の辺の列にし、子が 2 つ以上なら向きを揃えて nonzero の和集合にする（向きの逆な 2 つを重ねると重なりが穴になる）。形の無い `<clipPath>` は全てを切り、無い要素・`<clipPath>` でない要素は切らない。`<mask>` は `maskUnits` の領域（既定 −10%・120%）に中身を描いた画素（`SvgRenderer#renderContent`）の明るさ × 不透明度（`mask-type: alpha` と `mask-mode` で不透明度だけ）を 1 つの画像の項目にし、層の `mask-size`・`position`・`repeat`・`origin`・`clip` は使わない（CSS Masking 1 §7.1）。何も描かない層（`<mask>` でない参照・読めない画像）は仕様の透明な黒なので、マスクが空なら箱と子孫を描かない（`WalkBox#maskedOut`）。増分は `PaintReferences`（箱の組み立て 1 つが持つ）が参照する要素を覚え、台帳の凍った節が参照先の部分木にある・`id` の引く先が変わったフレームで、引く要素の箱を作り直す（文書から外れた引く要素は、表が閾を越えるたびに掃いて覚え続けない）。合わせて `<svg height="0">` の 0 を「無い」として 300×150 で埋め、`<defs>` だけの svg が 150px を取った欠陥を直した（`SvgSize`・`ReplacedFlow#defaultSized`。WPT の `mask-image-3*` が下へずれた）。試験は `SvgReferenceTest` 14 件（GL を含む。参照の作り直しを外す・子の向きを揃えない・`maskedOut` を外す・0 を無いとする・領域を枠の箱で切る・明るさを使わない・単位の座標で平らにする・外れた要素を掃かない変異でそれぞれ落ちる）。`costGate`・`memoryAndLatencyGate` は緑。WPT は段 1 +27・偶然の一致の外れ 4（試験の `shape()` が未対応。§4.3）。

**到達点（② の続き・キャンバスの背景の画像 2026-12-16）**　根の要素の背景（無ければ body から伝えた背景）は色だけをキャンバスへ伝え、画像は持ち主の箱の中に持ち主の箱を基準に描いていた（body なら body の余白の内側。高さ 0 の body では描かない）。CSS Backgrounds 3 §2.11.1・§2.11.2 のとおり、画像の大きさと位置は根の要素の箱（`background-origin` の箱）で決め、描く範囲はキャンバス（`background-clip` は読まない）にした。走査の頭でキャンバスの色に続けて描き（描く範囲で根の要素の箱を飛ばしても欠けない。M3e-7 の色の穴と同じ）、敷くのはビューポートの範囲だけ（文書の長さに比例させない。文書のスクロールは全面を描き直す）。根の要素が合成の効果（`filter`・不透明度など）を持つときは、Compositing 1 の根のグループのとおり根の要素が自分の背景の代わりに描く。差分の範囲は、キャンバスに画像があり根の要素の箱（位置・大きさ・枠・余白）か画像の固有の大きさが変わった、または根の要素が効果を持つフレームを全面にする（根の箱だけの描き直しでは前の画像が残る。変異で再現）。試験は `CanvasBackgroundImageTest` 7 件（全面の敷き詰め・body の背景の基準が根の箱・根の枠線が上・持ち主が 2 度描かない・根のフィルター・ビューポートの分だけ・差分の描き直しと全面の一致〈差分の判定を外す変異で落ちる〉）。WPT 段 1 +17・後退 0。`costGate` は途中の版でキャンバスの色の無い文書にも描く列を確保して `hud_test.html text cpu` が +6.6% になり、何も描かなければ確保しない形で戻した。

**到達点（② の続き・`object-position` の画素の寄せと画像のファイルの向き 2026-12-16）**　(1) 置換の中身の置き場所（`ObjectFit#place`）は端数のまま貼り、項目の箱だけが組み立てで整数に丸まっていた。背景の画像はタイルの項目ごと丸まるので、同じ位置の背景と比べる WPT で、画像の中の色の境の行が 7:3 に混ざり 1 行ずれた。置く矩形の左上と右下を別々に画素へ寄せる（Chrome の `ImagePainter` も寄せる。1 画素に満たない中身は寄せない）。CPU・GPU・外部テクスチャが同じ 1 か所を通る。(2) 画像のファイルの向き（EXIF の `Orientation`。JPEG の APP1 と、PNG の画素より前の `eXIf`）を読まず、縦の写真を寝かせて描いた。`image-orientation`（CSS Images 3 §5.4。Chrome と同じく `from-image | none`。継承）を宣言の表に足し、向きは画像の性質として 1 か所（`ExifOrientation`）で読む: 読み手（`ImageProvider`）は保存の画素と寸法に向きを添えて返し（`Image#orientation`・`intrinsicSize` の 3 つめ）、レイアウトの置換要素（`ReplacedInput#naturalWidth`）・背景とマスクの層（`LayerImages#of(url, fromImage)`）・枠画像の切り出しが要素の `image-orientation` で 5〜8 の向きの幅と高さを入れ替える。向きの指定は継承されるので、写しは保存の寸法と向きだけを持ち、入れ替えは読む側がスタイルで決める（親の値だけが変わり写しを作り直さない子でも正しい）。描画器は URL の画像を向きに直した画素にして元の画素ごとに使い回し（`OrientedImages`。描画器 1 つが持つ）、`none` の項目は `StoredOrientation`、枠画像の切り出しは `ImageCrop#stored` で保存の向きのまま描く。合わせて `docs/COVERAGE.md` の生成器の取り残し（単位の表が `CssUnits.Unit` に移ったのを読まず 62 中 6、読まれるようになった `border-image-outset`・`repeat`・`mask-composite`、登録済みの `break-before` ほか 4 件）を直した。試験は `ImageOrientationTest` 6 件（PNG の `eXIf` の前後・JPEG の APP1・8 つの向きの並び・`<img>` の向きと `none`・継承の変化・背景。描画器の直しを外す・レイアウトの入れ替えを外す変異で落ちる）・`SvgImageDocumentTest#aFractionalObjectPositionIsSnappedLikeTheSameBackground`（寄せを外すと落ちる）。WPT 段 1 +21・構文 +16・後退 0。

**到達点（② の続き・`clip-path` の `shape()` 2026-12-16）**　CSS Shapes 2 §3.2.1 の `shape()` を読まず、切らなかった。算出値 `ClipPath` が命令の列を 1 度だけ読み（`ShapeCommands`。長さは式と基準のまま）、描画（`ClipShape#of`）が基準の箱の寸法で辺の列に解く。曲線と弧の平らにし方は `path()` と同じ（`PathEdges#cubicTo`・`#arcTo`）なので、同じ形の `path()` と画素が一致する。制御点 1 つの `curve` は 2 次、`smooth` は `with` が無ければ 2 次（前の 2 次の制御点を折り返す）・あれば 3 次（前の 3 次の 2 つめを折り返す）、制御点の座標の組は `from start|end|origin`（無ければ `to` の命令は `<position>`、`by` は始点から）、半径 1 つの `%` は箱の √((w²+h²)/2)、`hline`・`vline` の軸の違う辺の語は値全体を無効にする。試験は `ShapeCommandsTest` 6 件（塗りの規則と %・曲線と折り返し・弧・制御点の基準・辺の語・辺の列の解き方。終点の基準を始点にする・折り返しを外す変異で落ちる）。WPT 段 1 +11・後退 0。

**到達点（② の続き・SVG の要素の `clip-path`・`mask` 2026-12-16）**　`SvgRenderer` は `clip-path: url(#id)` の `<clipPath>` の子の形を 1 つのパスにまとめて切るだけで（子が 2 つ以上なら要素の `clip-rule` で重ねた）、基本図形・`<clipPath>` と子の `clip-path`・`mask`・CSS の `transform` を読まなかった。切り抜きとマスクは委譲の `SvgEffects` に移した: 基本図形（`inset()`〜`shape()`。算出値 `ClipPath` の口で解く）は参照の箱のパスで描画の切り抜きを狭める。参照の箱は CSS Masking 1 §5.1 の SVG の対応（`content-box`・`padding-box`・`fill-box` は `fill-box`、`view-box` は最も近いビューポートを要素の利用者空間に置いた箱、既定の `border-box` ほかは `stroke-box`。箱は `SvgBounds`。`ClipPath.Box` に `FILL`・`STROKE`・`VIEW` を足し、CSS の箱の要素では `fill-box` を `content-box`、ほかを `border-box` として使う）。`url(#id)` は要素を層に描き、参照の覆い（出力と同じ大きさの画素）の不透明度を画素ごとに掛けてから下へ重ねる: `<clipPath>` の覆いは描画器の「覆いの型」（`clipMode`。図形・文字・図形を直に指す `<use>` だけを `clip-rule` で白に塗り、線・不透明度・マスクを使わない）で子を描いた画素で、子の `transform`・子の `clip-path`（子を切ってから和）・`<clipPath>` 自身の `clip-path`（参照する要素の座標で重ねる）・`clipPathUnits` が同じ経路を通る。`<mask>` の覆いは領域（`maskUnits`）で切った中身（`maskContentUnits`）の明るさ × 不透明度（`mask-type: alpha` は不透明度。式は文書の要素の `mask-image: url(#id)` と共有の `SvgEffects#toMaskAlpha`）。`mask-image` の層は `#id` の `<mask>` だけを `add` で足し、文書の外の画像の層は届かない画像として何も足さない（制約。`mask-image-3i` が残る）。参照の輪は輪を閉じる参照を無いものとして扱い（Chrome の輪の切り方。`clip-path-recursion-002`）、`objectBoundingBox` の中身の長さの割合は実際のビューポートに対して解く（`clip-path-objectboundingbox-002`。どちらも途中の版の後退で見つけた）。根の `svg` の `clip-path`・`mask` の属性は CSS の箱の座標で掛ける（`style`・規則の値は文書の箱が切る）。変換は `SvgTransforms` に分け、`transform` 属性と `gradientTransform` は SVG 1.1 の字句（単位の無い数だけ。`translate(10px)` は誤りで変換しない）、`style` 属性・規則の CSS の `transform` は単位つきの字句（単位は `CssUnits` で読む）で読み、無効なら属性へ戻る（途中の版で属性の単位を許して `svg-*-with-units`・`svg-inline-styles-*` の 7 本が落ちた）。文書の要素の `<clipPath>` の参照（`SvgClipPaths`）も CSS の `transform` を読む。`SvgRenderer` の `applyClip`・`parseTransform` は消した。試験は `SvgElementEffectsTest` 13 件（参照の箱・入れ子の `clip-path`・子ごとの切り抜き・CSS の変換と `<use>`・中身の規則・輪・割合・マスクの明るさと領域・マスクの中身の切り抜き・根の属性・変換の字句。`<clipPath>` 自身の `clip-path` を外す・`fill-box` を `stroke-box` にする変異で 3 件落ちる）。WPT は段 1 +103（css-masking 198 → 278・css-transforms 420 → 442・css-borders 126 → 127〈参照が規則の `transform` を使う `border-shape-shadow-semitransparent`〉。§4.3 で偶然の一致の外れとした `mask-mode-to-mask-type` も戻った）・後退 0（同じ木で HEAD を走らせた結果との比）。

**到達点（② の続き・SVG の要素の `transform-origin`・`transform-box` 2026-12-16）**　SVG の要素の変換は原点を常に利用者空間の 0 0 に置き、`transform-origin`（提示属性と CSS）・`transform-box`・移動の割合（CSS の値ごと無効にして属性へ戻した）・個別の変形プロパティ（`translate`・`rotate`・`scale`）を読まなかった。変換を求める所が `SvgRenderer#transformOf`（描く・`SvgBounds`・`SvgEffects`）と `SvgClipPaths`（文書の要素の `clip-path: url(#id)`）の 2 つあったので、どちらも `SvgTransforms#of`（要素・CSS の宣言を引く口・参照の箱を求める口）を通し、行列を CSS Transforms 2 §9 の順（原点へ移す・`translate`・`rotate`・`scale`・`transform`・原点を戻す）で作る。参照の箱は `transform-box`（既定の `view-box` は最も近いビューポートの大きさの箱を利用者空間の原点に、`fill-box`・`stroke-box` は `SvgBounds`。`SvgClipPaths` は図形のパスの箱で、切り抜きは線を描かないので `stroke-box` も線を含めない）で、CSS の箱の無い要素では `content-box` を `fill-box`、`border-box` を `stroke-box` に読む（CSS Transforms 1 §6.2）。原点の既定は `0 0`（箱の左上）。字句は `transform` と同じく 2 つに分けた: 提示属性の `transform-origin` は単位の無い数を px として読み、CSS の値（`style`・規則）は単位が要って読めなければ宣言ごと属性へ戻る。`rotate` は `<text>` の属性と同じ名前なので、`translate`・`rotate`・`scale`・`transform-box` は CSS だけの宣言（`SvgRenderer#CSS_ONLY`。規則は `SvgCascade` が同じ表で拾う）にした。あわせて `viewBox` の無い入れ子の `<svg>` がビューポートの大きさ（割合の長さと `view-box` の基準）を入れ替えていなかったのを直した（`view-box-nested`）。試験は `SvgTransformOriginTest` 10 件（提示属性と CSS の字句・戻り・`fill-box` の語と割合・既定の原点・`view-box` と入れ子・`stroke-box`・個別のプロパティの順・`<clipPath>` の子と `<use>`）と `SvgReferenceTest#aChildRotatesAboutItsTransformOrigin`、変換の字句の試験は割合を箱に対して読む形に改めた。WPT は段 1 +75（css-transforms 442 → 515〈`svg-origin-*` 61・`transform-box/*` 11・`translate/*-in-svg` 3ほか〉・css-masking 278 → 280〈`clip-path-svg-child-transform-origin`・`clip-path-svg-use-child-transform-origin`〉）・`<script>` の印 +6・後退 0。残る `svgbox-stroke-box-002`〜`004` は破線の `stroke-box` と `vector-effect: non-scaling-stroke`（未対応）、`*-mutation-*`・`value-changed` は JS の変更。HTML の箱の `transform-box`（`cssbox-content-box-*`・`cssbox-fill-box`。構文 13 項目）はプロパティが無く、参照の箱を描画・補間・当たり判定の 6 か所が別々に解くので、M9-4 で補間の型と一緒に 1 か所へまとめてから足す。

**到達点（② の続き・グラデーションの敷き詰め 2026-12-16）**　背景・マスクのグラデーションの層はタイルごとに 1 項目（タイルの矩形で解いた多段の命令）を出し、1 層 400 項目（`BoxDecorations#MAX_TILES`）で打ち切った。10px のタイルを 400×400 の箱に敷くと 1,600 枚のうち 400 枚だけを描き、箱の下の 3/4 が抜けた（費用はタイルの数に比例した）。タイルは全て同じ形を平行移動したものなので、最初のタイルで解いた命令に格子（`ShaderGradient.Tiling`: 最初のタイルの左上・軸ごとの間隔〈並べない軸は 0〉・タイルの大きさ）を持たせ、層の 1 項目（塗る範囲と格子の範囲の積）にした。描画器は位置 `u` を求める前に画素の位置を最初のタイルへ畳み（`ShaderGradient.Tiling#fold`）、間隔がタイルより広い所（`background-repeat: space` の隙間）は塗らない。継ぎ目・隙間の境から半画素の内の画素は両側の色（隣のタイルの端と始まり、隙間は透明）を被覆率で混ぜる（軸ごとに 2 標本）: 1 点で取ると境の上の画素（上端が `.5` の箱の行など）は CPU と GPU の 1 ulp の差で境の別の側の色になり、`GpuBaselineTest` の飾りの文書で最大差 133 が出た。以前のタイルごとの項目も縁の被覆率で混ぜていた（重ね塗りで偏っていた）。CPU は `GradientRamp#colorAtPoint` の 1 か所（列・行で色が一定の近道は、その軸に隙間があれば使わない）、GPU はシェーダーの op 5 の `tileAxis`・`gradAt`（記録の頭を 8 → 14 の float にして格子を足した。`GpuRecords#GRADIENT_HEAD_FLOATS`）。並べた層は描画領域の角丸を切り抜きで当てる（以前の部分のタイルと同じ。形で当てると、縦横で違う拡縮の下で GPU が角丸を受けず CPU の層へ落ちた）。描く項目の基準のずれ（`ShaderGradient#offset`・`shifted`）は格子にも同じだけ足す。命令の運び手（`MetaWords`・`OpItem`・`GpuSink`）は型を変えずに通る。`MAX_TILES` は画像の塊だけに掛かる。試験は `TiledGradientTest` 6 件（1,600 枚の最後のタイル・位置のずれ・`space` の隙間と `no-repeat`・畳み方が間隔の外へ出ない・継ぎ目の画素の半々・端数の大きさと位置を含む GL と CPU の画素の一致）と `GradientRampTest#tiledGradientsFoldPositionsLikeTheShader`（シェーダーの式・最初のタイルの同じ位置・隙間・ずれ）。シェーダーの式を写した試験の参照 `ShaderGradientEmulator` も同じ畳み方にした。WPT は増減 0（400 枚を超える試験が無い）。項目の数が変わった（showcase 634 → 578）ので表示リストと実文書のゴールデンを更新し、タイルの ID を確かめる `DrawIdsFromKeysTest` は画像のタイルで見る。`costGate` の基準も更新した（減っただけ: 項目 voidwave 1,723 → 1,603・animation_test 914 → 834、割り当て showcase の文字の変更 −12%）。

**到達点（② の続き・SVG の要素のマスクの層と部分木の外の参照 2026-12-16）**　SVG の要素の `mask` は値（無ければ `mask-image`）をカンマで区切って `#id` の `<mask>` だけを `add` で足し、文書の外の画像の層・`none` の層・引けない層を数えず（全てがそうなら要素を素のまま描いた）、`mask` の短縮形に位置や繰り返しの語が混じると層を読めず、`mask-position`・`mask-size`・`mask-repeat`・`mask-origin`・`mask-clip`・`mask-mode`・`mask-composite` を読まなかった。描き手の宣言は `mask` を文書と同じ展開器で 8 つのロングハンドに開き（`MaskShorthand`。後から当てた宣言が勝つ）、委譲 `SvgMaskLayers` が層を下から演算（add・subtract・intersect・exclude）で重ねる。層は 3 通り: `<mask>`（`SvgEffects#mask`。`mask-mode` の `match-source` は `mask-type`。位置などは掛からない）、文書の外の画像（`mask-origin` の箱を配置領域に敷き `mask-clip` の箱で切る。`no-clip` は出力の全体）、透明な黒（`none`・引けない画像・`<mask>` でない参照）。層が 1 つだけで解けなければマスクしない（Chrome・Firefox。WPT `bad-mask-image-svg-2`・`mask-image-1d`・`mask-invalid-reference`。2 つ以上なら透明な黒）。箱は CSS の箱を持たない要素の対応（`LayerBoxes#svgAt`: content・padding・fill → `fill-box`、border・stroke → `stroke-box`、`view-box`）で、CSS の箱を持つ要素の `fill-box` は `content-box`（以前は枠の箱。WPT `mask-clip-3`）。タイルの大きさ（CSS Images 3 §5.3）と 1 軸の格子（`repeat`・`round`・`space`）は `BoxDecorations#tiles`・`LayerTileSize` から `LayerSizes.Size#tile`・`LayerSizes#defaultSize`・`LayerRepeats#tileLength`・`#axis` へ移し、HTML の箱と SVG の要素が同じ 1 か所で決める。画像は inline の SVG の写し（`SvgSnapshot.Image`: SVG の文書か、ラスタの画素と EXIF の向き）が、箱の組み立てでビューの画像の読み方（`ViewImages#maskImage`。ラスタの画素は新しい口 `ViewImages#pixels`）から 1 度だけ引く。引いた画像の同一性は署名に入り、取得が済めば `imageLayerElements` が文書の外の画像を引く `<svg>` も台帳の `REPLACED` で知らせて写し直す（描き手は画像の読み手を持たない）。ラスタは `image-orientation: from-image` でファイルの向きを直す。部分木の外の参照: 描き手の id の表は `<svg>` の部分木だけだったので、隠した別の `<svg>` の `<mask>`・勾配・`<symbol>`（アイコンの束の `<use href="#icon">`）を引けなかった。写しが部分木の外を指す `url(#id)`・`href="#id"` を文書の索引で引き、SVG の要素の名前のもの（祖先・子孫を除く。32 まで）を写して id の表に足す（`SvgOutsideRefs`）。引いた要素の内容は署名に入り、引いた id（`SvgSnapshot#outsideIds`）は箱の組み立てが参照の表（`PaintReferences#track` の第 3 引数）に載せ、引いた要素の部分木の変化・id の付け替えで `<svg>` を作り直させる。SVG 2 の幾何のプロパティ（`x`・`y`・`width`・`height`・`cx`・`cy`・`r`・`rx`・`ry`・`d`。`rect` の `width:auto` は 0、`d: path("…")`）は CSS の宣言が属性より勝つ（`SvgShapes`。以前は属性だけを読み、`rect { width: 100px }` の図形を描かなかった）。内容の署名の計算は `SvgRenderer` から写し `SvgSnapshot` へ移した（`SvgRenderer` は 600 行の上限の内。署名だけを求める公開の口は消し、試験は写しの署名を読む）。マスクの層の値は `raster.svg` から css の入れ子型を名指さずに読む（`ImageLayers#none`・`#picture`、`MaskModes#luminance(m, i, sourceLuminance)`。`match-source` の決め方は HTML の箱の `LayerImagePainter` と 1 か所）。試験は `SvgMaskLayersTest` 11 件（位置・繰り返しと space・箱・解けない層・合成と読み方・短縮形・別の `<svg>` の参照・画像の到着・ラスタの向き・幾何のプロパティ・祖先を写さない。合成の演算・1 層の規則・向き・外の参照・CSS の幾何を外す変異で落ちる）と `SvgReferenceTest` 2 件（ビューで別の `<svg>` の `<mask>` の変化と id の付け替えを増分で描いて開き直しと一致・`data:` の SVG のマスクの層。参照の表に載せない変異で落ちる）。WPT 段 1 +13（css-masking +11〈`mask-image-3i`・`mask-repeat-1/2/3-svg`・`mask-position-1a-svg`・`mask-clip-2/3/4`・`mask-origin-3`・`mask-composite-2d`・`mask-mode-to-mask-type-svg`〉・filter-effects +2〈`filter-invalid`・`backdrop-filter-invalid`。CSS の幾何〉）・後退 0。（この段で残した 2 つの制約は次の到達点で外した。）

**到達点（② の続き・SVG の要素の勾配のマスクの層と参照先の `<mask>` の中身 2026-12-16）**　前の到達点の 2 つの制約を外した（どちらも普通のブラウザでは起きない）。① SVG の要素のマスクの勾配の層: 描き手（`raster.svg`。L3）は CSS の勾配を値に解く `Gradients` と塗る式（`paint` の L5）に届かず、勾配の層を数えなかった。`Gradients` を共有の型の置き場 `paint.model` へ移し（タイルを `BoxDecorations.Rect` でなく `x, y, w, h` で受ける）、画素ごとの式（位置 `u`・区間の色・`atan2`）を CPU の描画器の `GradientRamp` から値 `ShaderGradient`（`#position`・`#colorAt`・`#colorAtT`・`#atan2`）へ移した（描画器は呼ぶだけ。式は 1 か所）。描き手は口 `GradientPainter`（`raster.svg`）を書体と同じく呼び出し側から受け、`paint`（`RasterPainting`・`ImageProvider`・`VideoPlaceholder`）が `Gradients::tile` を渡す（下の層は上の層を名指さない）。勾配の層は固有の大きさの無い画像として画像の層と同じく `mask-size`・`mask-position`・`mask-repeat`・箱で敷き、`currentcolor` の停止点は要素の `color`。読めない勾配・描けない画像の関数は透明な黒（層が 1 つだけならマスクしない）。② HTML の要素が参照する `<mask>`・`<clipPath>` の写し（`SvgReference`）: 写しが画像の口を持たず、中の要素のマスクの層の文書の外の画像を引けなかった。参照の表（`PaintReferences#begin`）がビューの画像の読み方を写しに渡す。写しが部分木の外から引いた要素（`<mask>` の中の `<use href="#icon">` など。`SvgReference#outsideIds`）も参照の表が見て、その部分木の変化・id の付け替えで参照する要素を作り直す。画像が届いたら、参照の表が中の要素で外の画像を引く参照先を知らせ（`PaintReferences#imageTargets` → `BoxTreeCompiler#referenceImageTargets` → `V3Frame#imageLayerElements`）、台帳の `REPLACED` で写し直す（`display:none` の `<svg>` の中の `<mask>` も参照できる〈CSS Masking 1 §7.2〉。中の要素は箱を持たないので箱の木をたどる知らせでは届かない）。試験は `SvgMaskLayersTest#gradientLayersAreTiledLikeImages`（大きさ・繰り返し・位置・画像との合成・`currentcolor`・放射・口の無いとき）と `SvgReferenceTest` 4 件（ビューの inline の SVG の勾配のマスク・参照先の `<mask>` の中の画像・外の要素の変化と id の付け替えを増分で描いて開き直しと一致・`display:none` の中の `<mask>` の画像の到着）。口を渡さない・勾配の層を数えない・外の要素を見ない・参照先を知らせない・写しに画像の口を渡さない変異で、それぞれの試験が落ちることを確かめた。WPT 段 1 +2（css-masking `mask-mode-e`・`mask-position-8`）・後退 0。

**到達点（② の続き・画像の層の敷き詰め 2026-12-17）**　背景・マスクの画像の層は、隙間なく並ぶ軸を画像の画素で `512 × 512` までの塊（`ImageRepeat`。描画器が並べた画素を作る `RepeatedImages`）にまとめ、隙間を挟む `space` の軸は 1 枚ずつの項目にして、1 層 400 項目（`BoxDecorations#MAX_TILES`）で打ち切った。小さな画像を `space` で大きな箱に敷く（6px を 400×400 に 4,356 枚）と 7 行目から先が、大きな画像を `round` で小さく縮める（100px を 3px に 133×133 枚）と塊の数が 400 を超えて下が抜けた（塊の大きさを画像の画素で決めていた）。枠画像の `space` の辺も 1 枚ずつで 400 区画まで（`BorderImage#MAX_CELLS`）。グラデーションの層と同じく、層を格子の 1 項目にした: 格子（最初のタイルの左上・軸ごとの間隔〈並べない軸は 0〉・タイルの大きさ）を `ShaderGradient` の入れ子から独立の型 `paint.model.Tiling` へ移し、画像の項目の付帯情報 `PaintItem#imageTiling`（`MetaWords` の参照）で持つ。描画器は最初のタイルに画像を貼る置き方（`ShapeGeometry#tiled`）で、画素の位置を最初のタイルへ畳んでから標本を取る: CPU は `ImageOp`（軸平行なら畳み方も列と行ごとに 1 度だけ。`TileFold`）、GPU はシェーダーの op 7（グラデーションの op 5 と同じ `tileAxis`。記録の 24..29 に格子）。標本の位置は畳む前の 16.16 の位置から周期の整数倍を引く（畳んだ局所の位置から求め直すと float の丸めで 1 段ずれ、WPT の `background-repeat-round-roundup` が 1 本落ちた）。継ぎ目・隙間の境から半画素の内は両側を被覆率で混ぜる（タイルの縁は自分の画素で止まり、隣の画素は境の向こうの標本として混ぜる）。境は近い方を選ぶ: 1 画素より狭い隙間では両方の境が半画素の内に入り、先に調べた側（タイルの終わり）を選ぶと周期の境の両側で別の色になって CPU と GPU が別の側へ畳んだ（グラデーションの `GradientRamp` も同じ式に直した）。格子は命令の基準の座標なので、描くときに `shapeShiftX` を足す（箱が画素の途中に置かれたとき。グラデーション・影の形と同じ）。枠画像の区画は区画の箱の 1 項目が格子を持ち（`BorderImage.Cell#tiling`。はみ出すタイルは箱で切れ、区画の切り抜きは要らない）。`ImageRepeat`・`RepeatedImages`・`MAX_TILES`・`MAX_CELLS`・伸ばしたタイルを 1 枚ずつ貼る経路（`ItemRaster#PER_TILE_LIMIT`）を消した。部品の番号 `_bglI_T` の T は 0 だけになった（綴りは変えない）。試験は `TiledImageTest` 8 件（`space` の 4,356 枚・`round` の縮めた大きな画像・位置のずれと `repeat-x`・継ぎ目の半々・画素の途中の箱・枠画像の `space`・GL と CPU の一致。以前の実装で 4 件が赤）、`BorderImageRepeatTest`・`PaintModelTest`・`DrawIdsFromKeysTest` を 1 項目の格子で見るよう直した。WPT 段 1 +1（`background-size-near-zero-png`）・後退 0。ゴールデンと `costGate`・`memoryAndLatencyGate` は変化なし（実文書に敷き詰めの画像の層が無い）。

**到達点（② の続き・SVG の `<image>` 2026-12-17）**　SVG の `<image>` を描かなかった（描く要素に数えず、写しも `href` の画像を引かなかった。WPT の `svg-image-orientation`・`-none`・`-aspect-ratio` は要素が丸ごと抜けた）。写し（`SvgSnapshot`）がマスクの層の画像と同じ表で `href`（無ければ `xlink:href`。`#id` は除く）の画像をビューの画像の読み方から 1 度だけ引き、画像の同一性を署名に入れる（届けば箱の組み立てが写し直す。引く口は `ViewImages#externalImage` に改名）。描き手の委譲 `SvgImageElement`（`SvgRenderer` は振り分けの 1 行）が `x`・`y`・`width`・`height`（CSS の幾何のプロパティが属性より勝つ。`SvgShapes#geo`）のビューポートに `preserveAspectRatio` で写し、ビューポートで切る（UA の `overflow: hidden`）。`width`・`height` の `auto` と無い属性は固有の大きさと比から CSS Images 3 §5.2 の既定の大きさ（300×150）で決め、どちらかが 0 以下なら描かない。ラスタの画像は `image-orientation`（継ぐ）でファイルの向きを直してから固有の大きさを読み、`none` なら保存の向き。画像としての SVG は固有の比の箱に描いてから写し（画素の細かさは描き先の変換から）、比を持たなければビューポートの大きさの文書として描く。要素の不透明度・`clip-path`・`mask`・変換は他の図形と同じ入口で掛かり、外接の箱（`SvgBounds`。`fill-box`・`stroke-box`）はビューポート。`<clipPath>` の中身には数えない。制約: 画像としての SVG の根の `preserveAspectRatio` を `<image>` の値で置き換えず、比の箱の中で自分の値で写す（固有の寸法と `viewBox` の比が違う文書だけが変わる）。画像としての SVG の中の `<image>` は外の資源を引かない。試験は `SvgImageElementTest` 8 件（固有の大きさと `x`・`y`・`xlink:href` と片方の寸法・meet・slice・none と切り抜き・ファイルの向きと `none`・画像としての SVG〈固有の大きさ・比・持たない〉・0 の寸法と無い画像・不透明度と `clip-path`・写しの署名・画像の到着で描き直す）。写しが `href` を集めない変異で 8 件が赤。WPT 段 1 +3・後退 0。同日、見本のデモ `runSvgImage`（`core/demo/resources/svgimage`。窓なしの試験 `SvgImageAppTest`）を作って 3 つ直した: ① DOM の口の属性の名前を ASCII の小文字にする（`NodeAttributes#lower`。`setAttribute`・`removeAttribute`・`toggleAttribute` は小文字で書き、`getAttribute`・`hasAttribute` は見つからず大文字を含むときだけ小文字で引き直す。以前は `setAttribute("preserveAspectRatio", …)` が描き手の読む `preserveaspectratio` と別の属性になって効かず、`getAttribute("viewBox")` は読み込んだ文書の値を引けなかった。`AttributeNameCaseTest`）。② 画像としての SVG は比の箱のまま大きい方の倍率で描いてから伸ばす（縦と横で別の倍率で描き、`none` で文書の中の meet が余白を作った）。③ 単体のビューアの `--png` はビューにも頁のフォルダの画像の読み方を渡す（描画器にだけ渡し、写しと `<img>` の固有の大きさはファイルの画像を引けなかった）。

**残り（②）**　HTML の箱の `transform-box`（M9-4 の補間の型と同時）。別の生まれの画像で `none` を無視する規則（エンジンも試験の道具も画像の生まれを持たない。WPT の `image-orientation-none-cross-origin*` 4 本）。描画で値の字句を読み直すのは `BoxAnimation` 14（補間。M9-4）だけ（MOD の `data-ghost-item` は 2026-12-16 に MOD の重ね描きへ移した。ゲームの中の目視は未実施）。`transition` の欄は M9-4。`CssSyntax#VALUE_CACHE`（字句の木から型を作る口と M9-4 の補間の型が要る）。ホストが描く画像（`item:` ほか）を敷き詰めの層に使うと、ホストは格子の範囲に 1 枚を描く（以前の塊と同じ。使い手は無い）。

<a id="m9-4"></a>

#### M9-4　補間の所有者をビューごとに一つにする

1. `StyleDiff` に始動判定を集め、要素・プロパティ・両端・時間関数・開始時刻を持つ不変の補間表を公開する。描画側は動く対象だけを時刻で評価する。
2. 論理側と描画側の 7 つの差（カンマ列、色の事前乗算、4 チャネルのタイマー衝突、負の delay、遷移と keyframes の優先順、疑似要素と継承子、3 点近似）をテストで固定する。
3. `CompoundInterpolator` で影の長さの個数、色の省略、`calc()`、`clip-path` を型に沿って扱う。`drop-shadow()` と文字の影が補間中に消えないことを確かめる。
4. `@starting-style` の疑似要素、親の変更後の継承、閉じた details の記録順を直す。`currentcolor` を枠・影・縁取り・keyframes と色関数（混色・相対色・明暗）まで追従させる。
5. **`transform` は関数ごとに補間する**（[§1.8](#structure-audit)）。遷移と keyframes の両端を `TransformList` のまま持ち、関数の並びが合えば関数ごとに、合わなければ行列で補間する（CSS Transforms 1 §11）。移動・回転・拡大の数へ先に潰す `BoxAnimation#parseKeyframeTransform`・`MotionCurve.Values` の形をやめ、`vw`・`em`・`rem`・`calc()` は要素の字の大きさとビューポートで解く。CPU・GPU・当たり判定・CSSOM が同じ値を読む。遷移も同じ形なので、keyframes と合わせて期待値を固定する。
6. **描いた時刻で当てる**（決定 DN・§1.8）。描画の側は、描いた時刻とその時刻の変形を 1 つの不変の値で公開し、カーソル・当たり判定・入力の的の解決がそれを読む。論理のワーカーが塞がっている間も、画素と当たりの位置が一致することを検査する（`HitTestFrameClockTest` と `StandaloneHostWorkerTest` の組み合わせ）。

**到達点（①② 2026-12-17）**　始動判定は `TransitionStarts`（`core.css`）の 1 か所: `of(Style)` が算出値の `transition` をプロパティごとの組（`TransitionTiming`。`AnimationTiming` の入れ子から外へ出した）の列に読み、`starting(組, プロパティ)` が `transition-property` の照合（同じプロパティなら後の組）と合わせた長さ（`max(長さ, 0)＋遅れ > 0`）で始める組を返す。`startingFor(組, チャネル, 前, 後)` は描画の側のチャネルの名前を引く（変形は 4 つのプロパティのうち値の変わった最初のもの）。論理の側の `StyleAnimator` も描画の側の `StyleMotion` もこれを呼ぶ。描画の側の曲線 `MotionCurve` は 4 つのチャネルごとに不変の遷移 `Track`（開始時刻・長さ・遅れ〈負なら途中から〉・時間関数）を持ち、変わったチャネルだけを今の値から始め直し、変わらないチャネルの走っている遷移は組が残る限り続ける（`MotionCurve#next`。以前は 4 チャネルで 1 つの時計とカンマ列の最初の組の時間を共有し、色の変化が走っている不透明度の遷移を始め直した）。7 つの差の残り: 色は両側とも事前乗算の sRGB（`ColorParser#mixSrgb`。透明→赤の 50% は `rgba(255,0,0,.5)`。以前の描画は `rgba(128,0,0,.5)`）、負の遅れは途中から（以前の描画は 0 に丸めた）、キーフレームは同じプロパティの遷移に勝つ（以前の論理の側は遷移を重ねた）、疑似要素は論理の側も動かす（`StyleAnimator` は要素・`::before`・`::after` ごとの表を持ち、`StyleSource#pseudo` が補間の値を宣言に重ねて解き直す）、継いだ文字の色は最も近い色の遷移・キーフレームの箱の曲線を引く（`ItemComposer#ancestorTextColorAnimation`・`MotionFrame#inheritsColor`・`MotionCurve#sampleItem`。CSSOM は `BoxLayoutQuery#moving` が同じ規則で祖先の曲線を引く）。3 点近似は ⑤ で解消済み。両側の一致は `MotionParityTest`（7 本。直す前は 7 本とも落ちた）で固定した。`BoxAnimation` は文字列の `transition` を読まず `TransitionStarts` の組を要約するだけになり（命令の欄の遅れ・時間関数・プロパティの名前は試験の `TestAnimator` だけが読む。③ で命令の欄と一緒に外す）、凍結した例外 `SHORTHAND_TRANSITION_CACHE` を消した。描画の `css-parse` は 14 → 5、`css-helper` は 9 → 4（残りは `BoxAnimation` のキーフレームの読み。③ の型付きの段の表で 0 にする）。showcase・surface_test の hover の画素は混色の丸めで 1 段だけ変わった（ゴールデンを更新）。文字列の表を消した分の確保（最初の形で `costGate` の hover・style が +10〜16%）は、組の列をスタイルに 1 度だけ置き（`Style ==`。§2.3 の L1 の鍵）、描画の側は値の変わったチャネルか走っている遷移があるときだけ組を読み、`transition` のショートハンドは値の字句の木を直接たどる形にして戻した（全 57 場面が許容の内。`showcase style cpu` は -9.4% で基準を締めた）。**残り**: 論理の側の補間の表は `StyleAnimator` の可変の表のまま（不変の補間表の公開は ③ の型付きの補間と同時）。継いだ子の論理の側の推定（後の値が親の値と同じなら遷移を始めない）は ④ の親の変更後の継承で直す。

**到達点（⑤ 2026-12-17）**　遷移の両端は不変の値 `TransformValue`（`translate`・`rotate`・`scale`・`transform` の 4 つの `TransformList` と、単位を解く字の大きさ・根の字の大きさ・ビューポート。遷移の途中で切り替えた始点は 2 つの値と割合の組で、6 段より深くは近い端へ寄せる）、キーフレームは 4 つのプロパティごとの段の表 `AnimationSpec.TransformTrack`（割合と解いた関数の列）で持つ。段は `KeyframeTransforms`（`core.css`）が宣言の順に並べ、そのプロパティを宣言しない段を飛ばし、0%・100% の欠けを要素の値で埋める（CSS Animations 1 §4。以前は変形の無い段も恒等として割り込んだ）。`BoxAnimation` が箱の大きさで `TransformMix#resolve` に解く。補間は `TransformMix`: 関数を 8 個の数の帯（種類・6 つの引数・回した角）に解き、短い方の列を同じ種類の恒等で埋め、同じ原始（`translateX` と `translate`、軸の同じ `rotate3d` ほか）の間は関数ごとに、合わない所から先は 2D の行列を分解（平行移動・回転・ずれ・拡大。Chromium の `DecomposeTransform2d` と同じ近い向きの回し方と反転の直し）して補間し、分解できない行列は 50% で切り替える。曲線 `MotionCurve` の値は `TransformValue` になり、遷移は「止まった変形＋（今の値 − 目標）」の形のまま関数ごとに補間した値を足す。広がりの見積もり（`reach`）は時間関数の行き過ぎを含む区間を、全てのプロパティの段で区切った区間ごとに 16 点で標本し、5% の余白を取る。描くフレームの標本は確保しない: 読み手（走査の受け手 `AnimatedValues`・走査器・当たり判定の作業域）が持つ作業域 `PoseScratch` に関数を 1 つずつ補間して掛け、遷移を途中で替えた始点は、両端の関数の並びが合えば作るときに関数ごとの解いた列（平行移動は「大きさ 0 の箱の値＋箱の幅・高さへの傾き」で、`%` は引くときに解く）にする。緩急の制御点も曲線を作るとき・1 回の標本で 1 度だけ読む（`EasingFunction#controlPoints`）。最初の形は描くたびに列と行列を作り、`costGate` の 7 行（`voidwave.html scroll` +234%・hover の CPU の 3 行 +56〜198% ほか）が落ちたので直した（直した後は全 57 場面が基準の許容の内。`voidwave.html scroll` は +6%）。読み手（CPU・GPU・当たり判定・CSSOM の境界の矩形と `getComputedStyle`）は全て同じ曲線を読む。消したもの: `BoxAnimation#parseKeyframeTransform`・`parseTransformProps`・`Transforms#compose(String…)`・`AnimationSpec.Keyframe` の移動・回転・拡大・ずれの欄と推測 `inferChannels`・`StyleMotion` の 6 つの数の組。番人 `css-helper` は `Transforms` 1 → 0。試験は `TransformMixTest` 9 件（関数ごと・派生の原始と単位・恒等の埋め・行列への切り替え・近い向き・分解の往復・端と行き過ぎ・プロパティごとの値・確保しない経路と値を作る経路の一致）と `TransformInterpolationTest` 7 件（キーフレームの `vw`・`em`、回して動かす軌道〈画素・当たり判定・境界の矩形・`getComputedStyle`〉、遷移の軌道、関数の合わない遷移、変形の無い段、個別のプロパティの段）。直す前は 7 件のうち 6 件が落ちた（行列の 1 件は以前も合っていた）。`KeyframeAnimationTest` の「元が scale の spin」は `scale(.8)` → `rotate(360deg)` が行列の補間で回らない（Chrome と同じ）値に改め、関数の合う組を足した。実文書のゴールデンは `voidwave.html` の hover 2 枚と幅の変更・`animation_test.html` の hover 2 枚が 1〜2 画素・1 階調だけ変わった（拡大と平行移動の組の遷移が行列から関数ごとになった丸めの差）。

**到達点（⑥ 2026-12-17）**　描いたフレームを 1 つの不変の値で公開する: `RenderFrame#at(ms)` は描く時刻と一緒に変形の木を同じ時刻の木に替える（`SceneSource#at`・`TransformTree#at`。動いている値が無い・同じ時刻なら同じ値を返すので、止まったページの描画は確保しない）。描くホストは描いた値をビューへ知らせ（`EngineView#noteDrawn`。描くスレッドが書きどのスレッドからでも読む、ビューに 1 つの `volatile` の参照。`drawnFrame()` は描いていなければ確定したフレーム）、`StandaloneHost` の `cursorAt`・`regionAt`・`isPointerOverUi` と論理が塞がっている間のホイールの答え、MOD の `SessionContext#drawnHit`（押下・ホイールを画面が消費するか・レシピビューアの品物）がそれを読む（`SessionFrame#hit` は消した。MOD の面は `SessionContext#noteDrawn` で面ごとに除く節の無いフレームの描いた時刻の値を知らせる）。論理の側の当たり判定（`EngineView#hitContext`）は、描いた値が今のシーン・スクロールの木・利用者の平行移動と同じ実体ならその変形の木で当て、論理の側が組み直した・スクロールした・動かした後はまだ描いていない今の木で当てる。描画（命令・傷の範囲）は変形の木の時刻を読まないので変わらない（時刻を読むのは当たり判定と CSSOM の境界の矩形だけ。CSSOM は論理の時刻のまま）。試験は `DrawnTimeHitTest` 2 件（呼び手のスレッドのホストで描画だけを 250 ms 進めると論理の当たり・`cursorAt`・描いた値の当たりが画素と同じ x=80 を答える。ワーカーを塞いだ間も `cursorAt`・`isPointerOverUi` が描いた位置を答え、塞ぎを解けば押下は描いた位置の要素に届く。直す前は 2 件とも落ちた）。

**M9 完了条件**　§4 の共通判定と各段のテストに合格し、保持プロトコルと補間の所有者は各 1 つ。旧スクロール保持、旧命令の不要な欄、描画時の CSS 再解析、確定したフレームから DOM への読み書き、描画・当たり判定の要素の名前の読みと描画命令の部品の種類、既知の差分漏れ、§3.2 の例外をゼロにする。補間途中の `FrameOracle` と `memoryAndLatencyGate` の `animate` も確認する。 M9-2H/I/J の資源回収・背景効果の局所描画・長時間試験の結果も揃える。

<a id="m9-5"></a>

#### M9-5　Chrome 比 1.15 倍を超える残りの場面

§4.6 の GA の条件に届いていない場面を受け持つ。M9-2K・M8-14 は件数と大きな内訳を削って完了したが、次が残る（値は §4.4）。

- **解く 1 要素の費用**　hover の styleLayout（§1.6）。**行の前処理**　varied-list の幅（§1.6）。**動く項目の走査**　静止のアニメーションと全体の font-size の GL。**描き直す面積**　showcase の幅・style・hover の CPU と DPR 2。**ほか**　ホイール、CPU のスクロール、large-list の挿入。

1. M6g-1 で直した計測と、低性能 PC の初回の値で場面を測り直し、効く順に並べる。1.15 倍以下になった場面は外す。
2. 場面ごとに、要素・項目・画素・待ちの「数 × 1 件の費用」に分ける。件数が Chrome と同じでも、1 件の費用は別に見る。
3. §2.3 に鍵を足す案（算出値の共有、行の前処理の保持）は、スパイクで効果と保持ヒープを測って採否を決め、採るなら先に表へ書く。

**完了条件**　§4.6 の全対象場面が 1.15 倍以下。届かない場面は内訳と理由を示し、作者の判断を仰ぐ（条件を黙って緩めない）。`costGate`・`memoryAndLatencyGate` が退行しない。

<a id="ga"></a>

### 3.6 M6　測定基盤・ホスト・v2.0.0 GA

<a id="m6g-0"></a>

#### M6g-0　比較方法と低性能環境の基準を先に固定する

- **再現文書**　§4.2 と [§4.5](#measurements) の負荷をリポジトリで再実行できる形にする。文書、入力列、期待画素・位置、計測開始と終了、サンプル数、ウォームアップ、環境情報、未実行の項目を保存する。
- **同じ仕事量**　寸法、dpr、書体、コンテンツ、移動距離と到達位置を照合する。一定量の直接スクロールとホイールからの減速を別の試験にする。画面外だけの変更や描画を省略した回数は分けて報告する。
- **同じ時間区間**　同期レイアウト、CPU 処理時間、描画命令の送出、GPU 実行時間、入力から画面提示までを別々に報告する。並列タスクの時間の和を経過時間と比較しない。提示完了を取得できない組は体感遅延の比較から除き、欠測を明記する。
- **集計**　`run-matrix.sh pair` と集計処理を更新し、実行順を入れ替えて最低 3 組測る。各試行の p50・p95・p99・最大値、欠落フレーム、GC 停止、確保量を残す。比較可能な時間の比は各組の「本エンジン / Chrome」の中央値を場面別に示す。コールド起動と定常状態は別々に測る。

**完了条件**　同じシナリオを再現でき、出力や計測範囲の食い違いを検出できる。開発機で初期値を採り、§4.6 の実機検証と区別して記録する。低性能実機の未測定を理由に機能修正を止めず、実機での最終判定は M6h までに行う。

**実装（2026-12-13・完了）**　手順は [`core/src/bench-crossengine/README.md`](../../core/src/bench-crossengine/README.md) の「Chrome との比較」。

- **1 つの定義**　場面の一覧 `BenchScenarios`（testFixtures。26 場面）が文書・入力の列・窓・暖機・見本の要素を持つ。`CompareRunMain export` が文書の本文と定義を書き出し、Chrome 側 `chrome-trial.js`（CDP）と :core 側 `CompareRunMain core` が同じ形の記録 `TrialRecord` を出す。`PairSummary` が組ごとに照合・集計する。旧 `trace.js`・`tr.js` と `summarize-matrix.js` の Chrome の比（並列のタスクの和）は消した。
- **照合**　文書の要約・寸法・dpr・書体・入力の数・直接のスクロールの終わりと移動量・終わりの状態が違えば組を外す。見本の矩形の差は印だけ（Chrome の 15px のスクロールバーで幅が 15px 違う）。
- **区間**　定義の文字列（`kind`）が同じ区間だけ比を取る: `cpu`・`styleLayout`・`draw`。Chrome は rAF の更新を次の描く期限まで待つ（提示まで約 16.7 ms・スワップの開始まで約 9 ms が待ちを含む）ので、`toSubmit` は定義を分けて分布だけ出す。提示の完了は窓なしの :core に無く欠測とする。
- **監査の負荷**　`AuditLoads`（`CompareRunMain audit`）が §4.2・§4.5 の 7 種を :core だけで再実行する。正しい値が決まっている 4 種（auto-fit・作業層・背景効果・静止）は期待値と直す段を持つ。
- **照合で見つけた不具合**　DOM の `matches`・`closest`・`querySelector(All)` が利用者の動作の擬似クラス（`:hover`・`:focus`）を見ていなかった。また `querySelector(All)` が起点の節と文字の節を返していた。いずれも直し、`regression-catalog` に載せた。
- **照合で分かった仕事の違い**　生成の文書に doctype が無く Chrome だけ互換モードで組んでいた（裸の `:hover` がリンクにしか当たらない）ので、比較の文書の先頭に足した。残る差は印だけ: ホイールの窓の中の移動量（:core 1,796px・Chrome 2,000px。終わりの位置は同じで、:core の減速が遅れる）、varied-list-2000 の 300 行目の縦位置（:core が 39px 上。原因は未特定）、画面外の行の変更を Chrome は描かず :core は毎フレーム描く。
- **試験**　`BenchScenariosTest`・`PairSummaryTest`・`AuditLoadsTest`・`ElementMatchesInteractionStateTest`。初期値は §4.4・§4.5。

<a id="m6g-1"></a>

#### M6g-1　計測の補強と低性能 PC の初回の測定

- **実効の条件**　`CoreTrial` は指定された DPR を記録するだけでビューに渡さない。M6a-6 で通した口から渡し、ページから見える DPR とビューポートを両側で照合する。
- **同じ表示**　時間の測りとは別に、同じ文書と入力の列で、複数の要素の矩形・代表のフレームの画素・補間の途中の位置・反映された入力の数を Chrome と照らす。書体の描き方など避けられない差は、許す範囲を場面ごとに書く。違えば組を外す（今は見本の 1 つの矩形とホイールの移動量が印だけ）。
- **場面**　大きな表・grid・flex の 1 件の変更・hover・行の挿入と削除・スクロール、`setScrollTop` と `getBoundingClientRect` を足し、§4.6 の GA の対象に含める。足す前の `pair` の値と混ぜない。
- **低性能 PC**　内蔵 GPU の実機 1 台で、M6g-0 の一式と §4.6 の暫定目標の場面を CPU・GPU の両方で測り、M8-22・M9-5 の優先順位に使う。実機が無ければ未測定と書いて先へ進む（最終の判定は M6h）。

**完了条件**　DPR・位置・画素をわざとずらした組が外れる。全ての場面が両側で比較でき、開発機の値を §4.4 に、実機の値を環境つきで残す。

<a id="views"></a>

#### M6a-0　ビュー単位のサービスと寿命（前倒し）

面の生成時に翻訳・リソース解決をその面の `HostServices` へ渡す。`EngineContext.global().updateHost` による書き換えをなくし、論理ワーカー、非同期処理、再描画でも同じ文脈を使う。M6f から `WebFonts` の登録範囲とマウント単位の購読解除を移す。共有可能な不変資源とビューが破棄する状態を区別する。

**完了条件**　翻訳・リソース・書体が異なる 2 面を逆順でも生成し、交互に更新する。一方の終了が他方に影響せず、再生成後も設定が混入しない。子を 100 回切り替えた後の購読数が 1 回目と等しく、終了後に解除される。

**到達点（2026-12-13 完了）**
- **面ごとの文脈**　`EngineSurface` は作るときに global の差し込み口を写した文脈（`EngineContext(HostServices)`）を持ち、Builder の翻訳・資源と、`@font-face` の登録簿・規則の受け手・読み手（ホストのものが無ければ `data:` だけ。ファイルと HTTP は読まない）を足す。資源の差し込みが null を返した名前はホストの既定の解決へ回す。描画・入力・読み込み・リサイズ・閉じるを面の文脈で動かす（論理のスレッドは作ったときの文脈、並列のワーカーと資源の非同期の取得は頼んだスレッドの文脈を以前から持つ）。global を書き換える `applyHostServices` は消し、`ArchitectureHealthTest#engineModulesDoNotRewriteTheGlobalContext` がエンジンのモジュールの書き換えを落とす（変異で確かめた）。
- **書体の登録簿**　`WebFonts` をインスタンスにした（登録した面と、資源の再読み込みで読み直す出所の並び。旧 `FontFaceRules#OUTLINE_SOURCES`）。面が 1 つ持ち、閉じるときに捨てる。`SystemFonts#withWebFonts` は面の目録（不変）を共有し、解決の結果だけを目録ごとに持つ。開いた書体のファイル（`LoadedFace`）はプロセスで共有する資源のまま。`@font-face` の受け手はプロセスに 1 つの `CssParser.fontFaceCallback` をやめて文脈の `HostServices#fontFaceRules` にした（MOD は global、窓のビューアは今の文脈に置く）。登録簿を渡さない文脈は `WebFonts.shared()`。可変の static は 45 → 41、MOD の内部の型の台帳は 96 → 95 型（`CssParser` が要らなくなった）。
- **購読の範囲**　`VNode#mount(Document, AbortSignal)` と `Prop#apply(Element, AbortSignal)`（購読するプロパティは `Prop.bound`）で mount の範囲を渡し、`State#onChange(listener, signal)`（`addEventListener` の `signal` と同じ）で購読を範囲に結ぶ。`watch` は描くたびに子の範囲を作り、描き直す前と自分の範囲の中断で前の範囲を中断する。範囲を渡さない口（`UI.render`・`mount`・`bindText`・`bindValue`・`VNode#mount(Document)`・`Prop#apply(Element)`）は文書の寿命 `Document#getLifetimeSignal`（`EngineView` が文書を替える・閉じるときに中断）。導出（`map`・`derive`・`combine`・`lens`）は購読者がいる間だけ元を購読し、いない間は読むときに元の版を見て計算し直す（返す値は以前と同じ。`StateDerivationTest`）。「今の範囲」はグローバル・`ThreadLocal` に持たない。
- **試験**　`SurfaceContextIsolationTest`（翻訳・資源・同じ名前に別の書体の `@font-face` の 2 面を両方の順で作って交互に更新・2 スレッドで同時・一方を閉じて作り直す。毎フレームの全画素・翻訳・文字の幅が 1 面だけのときと一致し、global と共有の登録簿は変わらない）、`SubscriptionLifetimeTest`（`NoHtmlSiteApp` の形で 100 回切り替えた後の購読の数が 1 回目と同じ・閉じると 0・読み替えで前の文書の購読が 0）。修正前の `469d6bee` では 4 件と 2 件が落ちた（翻訳を後の面が上書き、面の `@font-face` が効かない、100 回切り替えた後は 1 回の変更で 36 回計算し直し外したページも書き換えた）。
- **残り**　範囲を渡さずに同じ親へ `UI.render` を繰り返すと、前の描画の購読は文書の寿命まで残る（`watch` を使う）。利用者が `State#onChange(listener)` で直に結んだ購読は利用者が外す。名前の整理は M6f。

<a id="m6a-1"></a>

#### M6a-1　静止時の起床と入力の滞留（前倒し）

- `needsFrame()` は未描画の確定フレーム、実際の未処理入力、補間、再描画要求、タイマーの期限を読むだけにする。`LogicLoop.answer` に照会タスクを積まない。タスクの登録と待機開始が競合しても通知が失われないようにする。
- `afterDrain` で次の期限と処理要否を公開し、呼び出しスレッド方式でも同等の結果にする。将来のタイマーは期限に合わせて起床し、入力、画像取得、フォントの到着、タイマーの追加・取消で待機を更新する。
- キューの長さ、最古の入力の待ち時間、処理時間を測る。連続する移動のうち、ハンドラや境界通過を観測できず統合しても意味が変わらないものだけをまとめる。ボタン、キー、IME、ドラッグ、フォーカスの順序を保つ。過負荷時は投入側の流量調整も検証する。

**完了条件**　静止後の 100 回の照会で真の回数・照会によるタスク追加・余分な起床がすべて 0。入力直後の取りこぼし、タイマーの早発・未発火、終了時の残留を検査する。高頻度入力と重いレイアウトを重ね、滞留量・遅延・イベント列を比較する。

**到達点（2026-12-14 完了）**
- **照会は読むだけ**　`LogicLoop#read` は呼び手のスレッドで回す論理が空いていればその場で、そうでなければ公開した値を返し、仕事を入れない。`needsFrame` は `untilWakeMs() == 0` で、描画の側（まだ描いていない確定したフレーム・外の事情の描き直し・補間・画像の到着と画像のアニメーション）、片付けていない仕事（`pendingWork`。フレームの頼みは数えない）、公開した `Wake` だけを読む。窓が毎回聞く `imeCursorRect`・`focusedId`・`isPointerOverUi` も `read` にした（答えの要る入力 `scroll`・`charTyped`・`scrollToAnchor` は従来どおり `answer`）。
- **期限と知らせ**　タイマーはあるだけでは起こさない（`UiTimers#nextDueMs`。`requestAnimationFrame` は次のフレームを求める）。`afterDrain` は呼び手のスレッドの方式でも呼び、`Wake` を公開してから `onWake` の口を呼ぶ。`WindowedView` はほかのスレッドから来た知らせでだけ `WindowSystem#wakeUp` を呼ぶ（Win32 は自動で戻るイベントを `MsgWaitForMultipleObjects` に渡す、GLFW は `glfwPostEmptyEvent`、Wayland は `eventfd` を `poll` に足す。待つ前の知らせも残る）。`WindowApp` は要らない窓のフレームを頼まず、いちばん早い起床まで眠る（何も無ければ上限 1 秒。前は 8 ms ごとに起きて毎回フレームを頼み、照会を入れた）。画像の取得（`HttpImageFetcher#onArrival`）と書体の到着（`FontSources#onLoaded`）も知らせる。閉じるときは口を先に外す。
- **試験**　`IdleWakeTest`（呼び手とワーカーで: 静止後 100 回の照会の真・照会で入った仕事・知らせが 0、タイマーは 499 ms で起こさず 500 ms で起こして 1 回だけ動く、ワーカーが塞がっている間に入れた入力は直後から真、ほかのスレッドの仕事は片付けたときに起こす、同じ手順の答えの並びが同じ、閉じた後に仕事・タイマー・知らせが残らない）、`WindowedViewTest`（ページのタイマーの期限ちょうどまで眠って期限に動く、ワーカーの静止した窓は 100 回回しても仕事 0・知らせ 0）、`Win32WindowTest`・`WaylandWindowTest` の `wakeUp`、`AuditLoadsTest`（ワーカーの静止の監査を期待値 0 で回す）。4 つの変異（タイマーがあれば真・照会が仕事を入れる・窓が毎回フレームを頼む・片付けても起こさない）でそれぞれ落ちる。
- **滞留**　`InputBacklogTest`: 2,000 行の幅が変わる文書へ移動 600・ボタン・キー・文字・IME の 726 入力を重ねても、ワーカーと呼び手で文書が受けたイベントの列が同じで、終わった後に滞留 0。ワーカーで滞留の最大 716 件・最古の待ち 37.9 ms・処理の合計 108.6 ms（60 回のフレームの頼みはまとまる）。窓の側は投入で塞がらない。
- **見送り**　連続する移動の統合は入れていない。移動 1 件の処理は当たり判定 1 回で安く、待ちの主因は重いレイアウトだった。意味を変えずにまとめるには「どこにも移動・境界のリスナーが無い」を文書単位で安く知る必要があり、子から親へ伝える要約（§5 で足さないもの）になる。Chrome のようにフレームごとに揃える形は、途中の境界の通過を出さなくなる（意味が変わる）。

<a id="m6a-2"></a>

#### M6a-2　core と MOD の結合を断つ（前倒し）

- **core → MOD**　core のテスト・計測・道具の 31 ファイル（showcase・voidwave などの同梱文書を読む実文書の試験とゴールデン、`Workloads`・`RealDocumentScript`・`GoldenFiles`、比較の道具の `cold.js`・`latency.js`・`rss.js`・`run.js`、`core/build.gradle` の `repoFilesReadByTests`）が `mod/` を読む。読む文書は core の試験資料（testFixtures）へ移し、MOD は同じ文書を自分の資料として持つ（片方の変更が他方の試験を壊さない）。`ArchitectureHealthTest`・`PortabilityRatchetTest`・`ProductionReachRatchetTest`・`CrossFrameStateRatchetTest`・`DocConsistencyTest`・`ElementTypeClassificationTest` が MOD のソースを走査する分は MOD 側の検査へ移す。`WptManifestTest` が読む MOD の uievents の移植は core へ移すか MOD の試験にする。
- **MOD → core**　`PacketBandwidthTest`・`ApiBoundaryTest`・`MediaRedirectTest`・`ArchitectureTest` と `mod/build.gradle` が `core/` のファイルを読む分を、testFixtures の資料か MOD の資料にする。
- **内部の型の台帳**　MOD が import する core の `api.*` 以外の型（今は 92 個・65 ファイル）を台帳 `mod-internal-imports.txt` にし、MOD の `ArchitectureTest` が上限として持つ。増やさず、減ったら締める。新しく書く MOD のコードは公開 API で書き、足りない口は台帳の行の理由に書いて M6f の入力にする。

**完了条件**　core のソース・資料・ビルドに `mod/` のパスが 0、MOD の試験とビルドが読む `core/` のファイルが testFixtures の資料だけ（どちらも番人で固定）。全件の `:core:test`・`costGate`・`memoryAndLatencyGate`・`:mod:test` が緑。台帳の番人が増加を落とすことを変異で確かめる。

**到達点（2026-12-13 完了）**
- **資料**　実文書 9 本（MOD の 8 本の写しと `machine_ui.html`）を `core/src/testFixtures/resources/documents`（`TestDocuments`）に置き、:core・`:core-vulkan`・`:core-desktop` の試験と比較の道具（`*.js`）はここを読む。WPT の manifest も testFixtures へ移した（クラスパスは同じ）。MOD の試験は資料をクラスパスで読む。
- **番人の持ち場**　走査の部品（`RatchetSupport`・`PackageGraph`・`DocLinks`）を testFixtures へ移した。:core の番人は :core 系だけを走査する。MOD に意味のある規則は MOD の `ModHealthRatchetTest`（行数・プロセスの状態・循環・同梱のネイティブ・ホストの規則・MOD の消した型・GL の口・種類の分岐）・`ModDocLinksTest`・`WptUiEventsManifestTest` へ、MOD の `ArchitectureTest` が数えていた :core の側は `StructurePlanRatchetTest`・`CoreApiBoundaryTest`・`SafeFetchSourceTest` へ移した。:core の消した型を MOD が使えばコンパイルが落ち、使い続ける内部の型は台帳が見るので、MOD の側で繰り返さない。
- **境界の番人**　`ModIsolationTest`（:core 系 → `mod/` の道 0）と `ModHealthRatchetTest#testsAndBuildReadNoEngineFiles`（MOD → `core/` の道 0）、台帳 `mod-internal-imports.txt`（97 行・65 ファイル。`core.paint`・`core.dom` 40 行）。3 つとも変異（内部の型を 1 つ足す・道を 1 本足す）で落ちることを確かめた。
- **MOD が呼ぶ口**　`ProductionReachRatchetTest` は MOD を呼び手に数えない。MOD だけが呼ぶ 67 個の口は `test-only-code.txt` に `HOST` で載せ（どこからも呼ばれない口も `HOST` なら許す）、M6f の入力にする。`BitmapFontFace` はホストが継ぐ書体の拡張点として 1 子の上位クラスの許可に足した。
- **残る結合**　MOD の JAR は jarJar がプロジェクトの依存を扱えないため core 系のクラスと SPI の登録を展開して入れる（`mod/build.gradle`。M6a-5 で版のついた成果物の jarJar にする）。

<a id="m6a-3"></a>

#### M6a-3　Minecraft 固有のものを MOD へ移す（前倒し）

- **CSS**　`ua.css` の `mc-fluid`・`mc-entity`・`mc-scene` の既定値、`.mc-*` のクラス、チャットの 16 色の変数 `--mc-*` を MOD のスタイルシートへ移す。MOD はカスケードの利用者の層（user origin。`StyleSheet.CascadeOrigin.USER`。今の `DocumentLoader.buildStyleSheet` の `userCss`）として面ごとに渡す。UA の層への差し込み口やエンジン独自の CSS は足さない（決定 CH）。`scene-3d` はエンジンの要素なので残す。
- **書体・名前空間・設定**　`FontFaceRules.MINECRAFT_FAMILIES` は、ホストが渡す「ホストの書体の名前」の判定に置き換える。`DocumentLoader` の `/data/<namespace>/enderframe_ui/` と `enderframelib:<name>.css` の解決、`api.config`（`EnderConfig`・`EnderConfigManager`）と `EnderFrameBuiltInConfig`、`ScrollInput` の設定参照は MOD へ移し、core はホストが渡す解決と設定の口だけを持つ。外の URL の方針（`SafeHttpClient`）はホストかビューの設定として渡す。口は面ごとの `HostServices` に置く（M6a-0 と同じ口。先に済んだ側が作る）。

**完了条件**　`:core` の Minecraft 固有の名前 0 を `ArchitectureHealthTest` が固定する。MOD のデータパックと既存の HTML の `enderframelib:` がそのまま読め、MOD の画面の画素が移動の前と一致する（`:mod:test`・`runGameTestServer`・MOD のゴールデン）。利用者の層と作者の層の順（`!important` の逆転を含む）がカスケードの規則どおりになる試験を足す。

**到達点（2026-12-13 完了）**
- **CSS**　`ua.css` の `mc-fluid`・`mc-entity`・`mc-scene`・`.mc-*`・`--mc-*` を MOD の `minecraft.css` へ移した。渡し方は面ごとの `HostServices` ではなく、要素を持ち込む SPI の宣言 `ElementProvider#styleSheet`（`HostElementProvider#styleSheet`）にした: 既定のスタイルは要素の宣言と同じ持ち主で、MOD の全面に同じだから。エンジンは `DocumentLoader` で利用者の層に置く。面ごとに利用者の CSS を変える口が要れば M6a-0 で `HostServices` に足す。`:core` の試験の写し（`McTestHostElements`）も同じ CSS を返し、実文書と画素のゴールデンは移動の前と一致した（`hud_test.html` は MOD のテーマを試験の資源の写しで読む）。順の試験は `UserOriginCascadeTest`。
- **書体・名前空間・設定**　`FontFaceRules.prefersHostFont` はホストの判定だけを使い、Minecraft の書体の名前の表と `ns:path` の形の判定は MOD の `WebFontManager` へ。`BitmapFontFace` の `MC_*` は `DEFAULT_*` へ改名。テーマ・`enderframelib:<name>.css`・`/data/<ns>/enderframe_ui/` の解決は MOD の `McResources` が代替の読み口（データパック・クライアント）を包んで行い、以前の順（テーマ → データパック → クライアント → 同梱の UI）を保つ（同梱の UI はクライアントの読み口の後、専用サーバーではデータパックの後）。`api.config`・`EnderFrameBuiltInConfig`・開発キット（書き出し・テーマ・プレビュー）は MOD へ移し、比較のページ `FidelityDumpPage` は :core に残した。スクロールの感度はビューの `ScrollInput#wheelStep` で、MOD がホイールのたびに設定から渡す。`SafeHttpClient` は以前からホストが方針を渡す形で、変えていない。塗りの `minecraft:air` の判定は外した（MOD の品物の描画が空気を描かない）。
- **番人と表**　`ArchitectureHealthTest#coreHoldsNoHostNames`（コードの識別子と文字列・資源の CSS と HTML。変異 2 つで落ちることを確かめた）。static の欄の上限は :core 59 → 45、MOD 109 → 123（設定の 14 欄が移っただけ）。MOD の台帳は 97 → 96 型。`DocumentLoader` を使う MOD のファイルは 6 → 8 に増えた（:core から移したテーマの解決と開発キットが使う）。`costGate` の割り当ては `large-list hover`（cpu を含む）と `varied-list-500 fontsize` が 10〜13% 減り（`-XX:-DoEscapeAnalysis` で親 441b54f8 と交互に比べ、28,159 → 24,560 B・6,970,067 → 6,270,458 B）、この 3 行だけ締めた。Linux（ci-linux）では `large-list child`・`animation_test.html hover`・`machine_ui.html open` も同じ理由で 5〜8% 減って下限を割り（M9-2B の親との比では不変）、Windows と Linux の実測の中間に締めた（ホストの無い計測で、全文書の `:root` から全要素へ継がれていた `--mc-*` の 16 個の変数が消えた）。`hud_test.html text` の +5% は親でも出る基準値のずれ（同じ比べ方で M6a-3 は 3% 減）で、基準は変えていない。
- **残り**　`data-ghost-item` の描画は M9-3B ② で MOD の重ね描き（`SessionOverlay`・`GhostItems`）へ移し、番人 `coreHoldsNoHostNames` が `data-ghost-` を拾う。Markdown の `item:` の画像の扱い（`MarkdownParser`）はエンジンに残る（M6f で公開 API の口にする）。ゲームの中の画面の目視は行っていない（`runGameTestServer` と画素のゴールデンで代えた）。

<a id="m6a-4"></a>

#### M6a-4　Bulix への改名と成果物の構成（前倒し）

- **構成**　成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}` と JPMS の名前 `io.github.bulixengine.*`（決定済み。記録 09 の「M6a の名前」）に合わせ、POM の依存を整理する（未使用の `joml` を消し、`gson` を `implementation` へ下げる。`verifyPublishedPoms` で固定）。公開の面（`api.*` と SPI。`core.*` は保証外）を決める。
- **改名**　`:core` 系のパッケージ `com.nishiyu.enderframelib` を `io.github.bulixengine` へ、公開型 `EnderEngine` を `BulixEngine` へ改め、資源・ディスク・スレッドの名前とエンジンの文書を Bulix にする。MOD は import だけ直す（MOD の名前とパッケージは EnderFrameLib のまま）。
- **進め方**　M9 を待たない。並行の作業がない時点で短く止め、1 組のコミットで行う。同じ段で旧名の番人を置く。Minecraft 固有のものを改名しないよう、M6a-3 の後に行う。

**完了条件**　エンジンのソースに旧名 0（`ArchitectureHealthTest`）。全件の `:core:test`・`:mod:test`・`runGameTestServer`・`scripts/ci-linux.ps1 -Full` が緑で、WPT の合格の一覧に増減がない。

<a id="m6a-5"></a>

#### M6a-5　エンジンを別のリポジトリへ切り出す

- **時期**　段の順ではなく条件で決める。① M6a-2〜4 が済んでいる。② MOD の内部の型の台帳に、M9 で形が変わる `core.paint`・`core.dom` の型が残っていない（残る行は公開に回すか、安定と明記した型だけ。減らすのは M9-3B のホストの中身の型と M6f の公開 API）。③ MOD が組みに使うエンジンの成果物の手段が決まっている。alpha の前なら、MOD の CI はエンジンの決めたコミットを組む（`includeBuild`）か、ローカルに公開した版を使う。
- **切り出し**　`git filter-repo` で履歴つきに `bulixengine/bulix` へ出す。計画書・エンジンの文書・CI・`ci-linux.ps1`・配布用の枝の生成はエンジン側に、`mod/docs` と MOD の CI は MOD 側に置く。同時に触るときは `includeBuild`。MOD の JAR はクラスの展開をやめ、版のついたエンジンの成果物を jarJar で入れる（別の MOD が同じエンジンを同梱しても重ならない）。

**完了条件**　2 つのリポジトリがそれぞれ単独で全件の試験と CI を通す。MOD の JAR が jarJar でエンジンを入れ、`runGameTestServer` が緑。

<a id="m6a-6"></a>

#### M6a-6　公開の面の欠陥と夜間の検査

[§1.8](#structure-audit) のうち、ほかの段に依らない小さな修正をまとめる。どれも先に再現テストを書く。

- **DPR**　面の DPR を `EngineView` まで 1 つの口で渡し、描画器とビューで別々に持たない。公開 API の面・`:core-desktop` の窓（モニターの移動による変化を含む）・MOD で、`@media (resolution)` と画像の候補が実際の DPR に従う。
- **動画の寿命**　再生の資源を文書の寿命に結び、文書の差し替え・要素の削除で放す。起床の条件は、今の文書で使われ、再生中か取得待ちのものだけを数える（一時停止・終了・繰り返さない GIF は起こさない）。M6a-0・M6a-1 の完了条件の漏れ。
- **文字の切り捨て**　本文・属性・`<textarea>` の値を切らない。資源の上限は `ParseLimits` の 1 か所で扱い、超えたら断って知らせる（§1.6）。DOM API で作る深い木は、`StackOverflowError` でなく決めた上限で断る。
- **夜間の WPT**　`full-tests.yml` に版を固定した WPT の木の取得と `:core:wptTiers` を足し、`passing.txt` と比べて後退があれば落とす。直前の HEAD との比較だけでは、前の段の後退（M9-3C ① の ruby 3 本）を見逃した。共有ランナーの書体で違う分は、Linux での合否を先に確かめてから番人にする。

**完了条件**　DPR 1・2 の期待色が公開 API・窓・MOD で一致。動画・GIF のある頁から移った後の 100 回の照会で、起床・描き直し 0・復号器 0。50,000 字の本文と 100 KB の属性がそのまま残る。わざと 1 本落とした夜間の検査が赤になる。

**到達点（2026-12-15。完了）**　どれも先に再現テストを書き、直す前に落ちることを確かめた（回帰カタログに 4 行）。
- **DPR**　`StandaloneHost` が面の DPR を持ち、`resize(w, h, dpr)` が唯一の口として論理のスレッドで `EngineView#setDevicePixelRatio`（`@media (resolution)`・`srcset`）へ渡す。最初の文書は作るときの DPR で組む（`StandaloneHost(html, w, h, dpr, fonts, loop)`）。公開 API の面（`EngineSurface`）は自分の `dpr` の欄を消し、描画器の作り直しとテクスチャの大きさをビューの値から決める。窓（`WindowedView#sync`）は倍率の変化を同じ口へ渡し、開くときはビューの知る倍率から始める（2 倍の画面で開いた窓が「同じ」と見て渡さなかった）。MOD は前から `WebViewport` が渡していて、同じ頁と期待色の試験で固定した。画像の候補を寸法・当たり判定と揃えるのは M9-3B ② で済ませた（`ImageCandidateTest`）。
- **動画の寿命**　描画の側が組み直したシーンを初めて描くとき（`StandaloneHost#noteScene`）、再生を持っていればシーンの動画の命令の一覧（`SceneMedia#videos`。MOD の `WebVideos` と同じ一覧）に無い動画・GIF の再生を閉じて忘れる（`ImageProvider.Web#retainMedia`）。費用はシーンが変わったときの層の数で、描くフレームごとではない。起床（`hasAnimation`）は取得待ちか再生中の動画（`VideoPlayer#isActive`）、ページの操作をまだ写していない動画（`MediaControls#pending`）、最後の 1 枚をまだ出していない GIF（`GifAnimation.Player#isRunning`）だけを数える。
- **文字の切り捨てと深さ**　属性 4,096 字・文字の節 16,384 字・生の文字 1 MiB の切り捨てを消し、`ParseLimits` に入力の文字数の上限（既定 32 Mi 字）を足した。超えたら strict に依らず解析を断る（長さで切るとタグの途中で欠ける）。トークン数と深さの上限は従来どおり。DOM API の挿入（`appendChild`・断片・外した木・`innerHTML`）は事前検証で、解析と同じ深さの上限（`NodeServices#maxDepth` = `ParseLimits#maxDepth`）を超える木を `HierarchyRequestError` で断る。`innerHTML` は今の子を外す前に断る。
- **夜間の WPT**　`full-tests.yml` の `wpt` の仕事が `scripts/wpt-nightly.sh` を走らせる: 分母の見出しの版の WPT の木を疎に取り、`:core:wptTiers -Pwpt.platform=linux` で合格の一覧と比べる。一覧は Windows の書体で締めるので、Linux の書体で合わない 44 本を `tiers/platform-linux.txt` に書体の指紋つきで明示し、そこに無いテストが落ちたら赤。書体を開発機の WSL（Ubuntu 24.04）と同じ 4 つの包みだけにするため容器（`ubuntu:24.04`）で走らせ、指紋が記録と違えば比べずに赤にする。WSL で、そのままの比べは緑（44 本・回帰 0）、一覧に今は合わない 1 本を足した比べは赤（回帰 1 本）を確かめた。GitHub の容器の指紋が WSL と同じことは、初回の夜間の実行で確かめる（違えば Run workflow の `wpt_update` で取り直す）。

検証: 再現テスト（`ParseLimitsTest`・`DomDepthLimitTest`・`MediaLifetimeTest`・`DevicePixelRatioTest`・MOD の `WebViewportDprTest`）と `:core:test` 全件（4,318 件）・`:core-desktop:test`（Win32 の実の窓を含む）・`:mod:test`・`:mod:runGameTestServer`（5 件）・`costGate`・`memoryAndLatencyGate` が緑。WPT の段は増減 0（段 1 10,244・段 2 1,059。切り捨ての撤去で合否は変わらなかった）。

#### GA までの残作業

| 段 | 内容（残作業のみ） | 前提 | 状態 |
| :--- | :--- | :---: | :---: |
| **M6a** | **alpha**: Central Portal への公開・GPG の署名・sources と javadoc の jar を CI から 1 回通し、`dev` → `main` の生成スクリプトで配布用の枝を作って `2.0.0-alpha.1` を出す（手順は記録 09 の「公開の手順」。Minecraft 固有のものの移動は M6a-3、改名は M6a-4 へ前倒しした） | M6a-0〜4・M6a-6・M9-4（WPT の段と M9-5 は待たない） | 未着手 |
| **M6f** | **公開 API 刷新・beta**: `UI.java`（132 メソッドの別名・過多オーバーロード）を Web 標準＋React/Preact/Signals 名へ整理、`api.ui.style` の 6 段単一継承チェーンを整理する。M6a-0 の寿命テストを公開 API からも実行する。完了後に beta 公開 | M6a・M3f | 一部済（⑩ 済） |
| **M6j ④⑤** | **Wayland 仕上げと既定切替**: `fractional-scale-v1`＋`viewporter`・`text-input-v3` IME・`wl_data_device` クリップボードを実装し（`xdg_popup` は Track P へ延期）、Linux 既定 `WindowSystem` を Wayland（未対応環境は GLFW へフォールバック）へ切り替える | M6j ①〜③（済） | 一部済（①〜③ 済） |
| **M6g ②〜⑥⑧** | **WPT スプリント・安全検証**: M7〜M9 の基盤刷新上で WPT 段 1 を実測し GA 目標合格率を確定・引き上げ（②。引き上げの中身は §1.7 の系統の段 M8-15〜20・M7-8・M9-3B）、対応 CSS 一覧と既知の制限を自動生成（③⑧）、Jazzer ファズ（④）、残り資源上限と `FontSources` パス制限・`SECURITY.md` 整備（⑤⑥）。合わせて M6i ⑤ の MOD 実機操作を確認 | M6g-0・M7〜M9 | 一部済（①⑤一部⑦ 済） |
| **M6h** | **最終ゲート固定と v2.0.0 GA**: MOD の依存を Maven Central の公開版にする（切り出しは M6a-5）、macOS 窓なし CI（M6d 残）、バイトコード呼び出しグラフによる死蔵メソッド棚卸し、M6g-0・M6g-1 で条件を揃えた Chrome 比の確認（§4.6。下げる仕事は M9-5）と低性能 PC 実機試験、第三者ライセンス・最小文書・長時間安定性を満たし RC → **v2.0.0 GA** 公開 | M6a・M6a-5・f・j・g | 未着手 |

<a id="gates"></a>

## 4. 検証と KPI

<a id="checks"></a>

### 4.1 各段の共通判定

| 検証 | 判定方法 |
| --- | --- |
| 仕様上の期待値 | 修正前に失敗する例を固定し、位置・色・画素数・ヒット先・操作可否を独立に指定する。全面と増分の両方が同じ誤りを返す場合も検出する |
| 配置の保存 | テスト内で入力の配置対象 → 解決した包含ブロック → 対象断片 → シーンの対応を照合する。正当な列分割、非表示、窓外の省略を区別し、対象の消失・重複を 0 にする。`routeMisses` は補助指標 |
| 増分更新 | `:core:test`、`-Pverify.oracle=true`、`FrameOracle` と部分描画・全面描画の比較。変更の往復、別履歴から同じ最終状態、スクロール・補間の中間時刻も含める |
| バックエンド | CPU・GL・Vulkan の画素と各基準画像を確認。差があれば対象、許容条件、原因を個別に記録する。未実行の環境を合格扱いにしない |
| WPT | 常時スモークに加え、対象仕様と段の合格一覧を比較。新規合格と後退を別々に確認し、相殺しない。偶然の合格を外す場合は試験と参照の画像、独立した期待値、残課題を残す |
| 性能 | `:core:costGate` と `:core:memoryAndLatencyGate` の既存上限を維持。時間の主張には同一環境の交互 A/B 中央値を使う。初回構築、定常フレーム、差分更新、保持ヒープを分ける |
| 計算量・資源 | 件数を倍増したときの訪問数、初期容量、確保バイト数を検査する。全体の組みは二次増加 0、1 件の変更は組み直す数と確保量が総数に比例しないことを見る（決定 DO）。GPU は使用中・完了待ち・再利用可能の内訳と回収後の残量を比較する |
| 境界と所有権 | 再利用の鍵・寿命・全再計算テストを §2.3 と `cross-frame-state.txt` に登録。層の依存、可変 static、削除対象、MOD 統合を確認する |

### 4.2 大量の OOF に対する確保量（M9-2B）

共通の `position:relative` の下に兄弟を並べ、各兄弟に 2×2 の青い `absolute` を 1 個置いた。400×300、dpr 1、CPU。ホスト・描画器の生成から初回描画まで、`ThreadMXBean` で呼び出しスレッドの累積確保量を測った。単位は 10⁶ バイト。

| 兄弟数 | opacity 1 | opacity .5 | 差 |
| ---: | ---: | ---: | ---: |
| 500 | 9.23 MB | 11.87 MB | +2.64 MB |
| 1,000 | 17.53 MB | 24.33 MB | +6.80 MB |
| 2,000 | 34.42 MB | 55.02 MB | +20.60 MB |
| 4,000 | 67.98 MB | 140.74 MB | +72.76 MB |

**再実行**　`CompareRunMain audit`（`AuditLoads`。M6g-0）。2026-12-13 の開発機の値は opacity 1 / .5 で 500: 12.3 / 15.3 MB、1,000: 23.2 / 29.9 MB、2,000: 43.0 / 63.9 MB、4,000: 81.3 / 154.4 MB。

初回構築全体の参考値であり、差には効果の処理も含まれる。保持ヒープや毎フレームの確保上限とは別に扱う。

**M9-2B 後（2026-12-13）**　同じ負荷を新旧交互に 2 回ずつ（値は実行ごとに 1% 以内）。opacity 1 / .5 で 500: 12.2 / 14.6 MB（前 12.3 / 15.4）、1,000: 23.2 / 26.6 MB（前 23.5 / 30.0）、2,000: 44.6 / 50.2 MB（前 44.9 / 65.1）、4,000: 82.8 / 95.3 MB（前 83.7 / 156.3）。差は +2.4 / +3.4 / +5.6 / +12.5 MB で兄弟数に比例する（前は +3.1 / +6.5 / +20.2 / +72.6 MB）。比べた回数と確保した要素枠は `OofRouteCostTest` が子 1 個あたり 16 以下に固定する（2,000 個で各兄弟が項を受ける形は約 8,950 回〈表の番地で揺れる〉・24,384 枠、項の無い形は 3,999 回・0 枠）。`costGate` の `oof-siblings-1000 resizeexact`（兄弟の半分が不透明度 .5）は 9.31 MB / フレーム（修正前 10.78 MB）。

**シーンの組み立て（`paint-tree` の段）**　幅 380 / 390px の往復、20 フレームの p50。新旧の交互 3 回の中央値（`-Denderframe.threads=1`）。

| 兄弟数 | 経路なし（opacity 1） | 各兄弟が主（opacity .5） | 1 つの主の下の兄弟（opacity 1 / .5） |
| ---: | ---: | ---: | ---: |
| 1,000 | 9.97 → 3.12 ms | 9.14 → 4.56 ms・確保 12.71 → 9.11 MB | 7.14 → 4.41 / 10.79 → 3.43 ms |
| 2,000 | 47.45 → 12.01 ms | 23.65 → 15.14 ms・確保 33.55 → 18.52 MB | 29.88 → 7.60 / 45.61 → 10.62 ms |
| 4,000 | 267.38 → 22.07 ms | 70.83 → 28.57 ms・確保 98.35 → 37.04 MB | 125.58 → 15.21 / 267.24 → 23.53 ms |

### 4.3 WPT の基準

[summary.tsv](../../core/src/test/resources/wpt/tiers/summary.tsv) の真合格を使用する。JS 未実行の一致、crashtest、疑いのある結果は別集計。構文テストには別の分母がある。**主の指標は、合格に数えられる種類（reftest・layout・parsing）だけを分母にした率**にする: 段 1 の 21,018 件には数えない script 2,122・reftest-script 2,553・crashtest 589 が入り、全件を分母にすると全部直しても 75.0% が上限になる（2026-12-15）。全件の率も比較のために残す。

| 区分 | 合格 / 分母 | 判定 |
| --- | --- | --- |
| 段 1（数えられる種類） | **10,923 / 15,754（69.3%）** | reftest 10,214 / 14,224・layout 414 / 902・parsing 295 / 628。GA の目標は M6g ② で、GA 後の目標 90% 以上もこの分母で判定する。JS の要るテストは機能計画の P7g で別に測る |
| 段 1（全件） | **10,923 / 21,018（52.0%）** | M9-4 ①② で +1（css-transforms 515 → 516〈`individual-transform-combine`。個別の変形のプロパティの遷移〉）・後退 0。M9-3B ② の SVG の `<image>` で +3（css-images 213 → 216〈`svg-image-orientation`・`-none`・`-aspect-ratio`。要素が丸ごと抜けていた〉）・後退 0。同日の DOM の口の属性の名前の小文字化で偶然の一致が 1 本入れ替わった（増減 0: HTML の `content-attr-case-001` が合い、XHTML の `-002` が外れた。エンジンは XHTML を HTML として読むので、XML の大文字と小文字の区別は持たない）。その前の画像の層の敷き詰め（1 項目の格子）で +1（css-backgrounds 293 → 294〈`background-size-near-zero-png`〉）・後退 0。その前の SVG の要素の勾配のマスクの層・参照先の `<mask>` の中の画像で +2（css-masking 291 → 293）・後退 0。それより前の増減はコミットの本文と ARCHIVE |
| 段 2 | **1,070 / 3,414**（数えられる種類では 1,070 / 2,001・53.5%） | M9-3B ② の SVG の文書で +11（css-multicol +10・css-will-change +1）・後退 0。M9-3B ① の一覧の更新で +7（この段の分は +1。前の段の未記録の増加 +6〈css-ruby +4 ほか〉）、後退 0 |
| 構文・算出値 | 6,493 / 10,637 | `WptParsingRatchetTest` の記録。M9-3B ② の `image-orientation` で +16。M9-2A で `order-computed` +2（2^24 を超える整数）。文法は全てのプロパティ（314）を維持 |
| スモーク | 833 件・42 仕様 | 2026-12-16 に選び直した（M9-3B ② で組の `clip-path-shape-002` の偶然の一致が外れたため。一覧の育った分で 756 → 833）。Linux を含む CI で継続 |
| 夜間の全件 | 一覧と比べた後退 0（Linux の書体で合わない 44 本は `platform-linux.txt` に明示） | M6a-6（2026-12-15）。`full-tests.yml` の `wpt`（容器 `ubuntu:24.04`・書体 4 包み）が `scripts/wpt-nightly.sh` で毎晩。直前の HEAD でなく一覧と比べる |

M9-2 ① で `clip-opacity-out-of-flow` と `clip-path-blending-offset` が改善した。`mix-blend-mode-root-element-group` は参照側の修正で従来の偶然の一致が外れ、M9-2C ② で試験側の深い OOF の順序を直して合格した（試験と参照を別々に期待色で検査。`OofPaintOrderTest`）。

| 主な対象 | 集計 |
| --- | --- |
| 段 1・配置とテキスト | CSS2 4,580/6,133、css-position 53/329、css-writing-modes 509/1,210、css-text 577/1,476、css-grid 860/1,468、css-flexbox 864/1,315、css-tables 127/297、css-sizing 329/634、selectors 158/770 |
| 段 1・描画 | compositing 36/67、css-backgrounds 294/490、css-borders 127/274、css-images 216/384、css-masking 293/505、css-transforms 515/915、filter-effects 168/372 |
| 段 2 | css-break 334/667、css-multicol 326/608、css-anchor-position 29/441、css-will-change 42/53、css-logical 44/89 |

### 4.4 構造・性能の基準

以下は各段で記録した値。更新時は測定対象と時点を明記する。過去の条件と内訳は [記録 11](archive/11_plan_through_m9-2-1.md) に残す。

| 軸 | 指標 | 記録値 | 目標 |
| --- | --- | --- | --- |
| 拡張性 | CSS 追加 / 視覚機能追加 / 標準の要素の追加・修正の手編集 | 宣言 1 ファイル（新列挙なら 2）と Gradle 自動生成 / 視覚機能 8〜12 ファイル / 要素: 既存の部品を使う要素は定義 1 ファイル（`StandardElements`）と `ua.css`（`meter` で確かめた。2026-12-14・M9-3C ②。前は `progress` 9・`select` 14 ファイル）。部品の見た目の修正は部品の関数 1 ファイル、新しい部品は部品の列挙・関数・`BoxItemPainter` の分けの 3 か所を足す | 宣言元を維持 / 視覚機能 4 ファイル以内 / 要素は定義 1 ファイルと `ua.css`（M9-3C） |
| 構造 | 描画命令の部品の種類 / 要素の性質の判定元 | **0**（2026-12-14・M9-3C ②。前は `ElementType` の 10 種 `INPUT`〜`A`）/ **1**（要素定義の登録表 `ElementRegistry`。2026-12-14・M9-3C ①。前は `ElementTraits`・`BoxRole`・`ReplacedElements`・`ReplacedInput` の 4 か所） | 0 / 1（要素定義の登録表。M9-3C） |
| CSS | スタイル 7 群の文字列欄 / 数式 / 単位表 | M8-9 ① で 72/208、`CssMath` と `CssUnits` が各 1 | 複合値を型付き化し、数式・単位の決定元を維持 |
| 境界 | `css-parse` / `dom-tag` | レイアウトはいずれも 0。描画は 1 ファイル 5 件（2026-12-17・M9-4 ①。`BoxAnimation` 5〈キーフレームの読み。M9-4 ③〉。`css-helper` は 3 ファイル 7 件〈`BoxAnimation` 4・`MotionCurve` 2・`OpList` 1〉。`transition` の読みを `TransitionStarts` へ移した。前は 1 ファイル 14 件〈2026-12-16・M9-3B ②。`BoxAnimation` 14〉。`BoxDecorationPainter` の 1〈MOD の `data-ghost-item`〉は MOD の重ね描きへ移して 0）。その前は 2 ファイル 15 件（2026-12-15・M9-3B ② の描画の字句。`css-helper` は 3 ファイル 12 件〈補間。M9-4〉。2026-12-17 の M9-4 ⑤ で変形の文字列の合成 `Transforms` 1 → 0、前は 4 ファイル 13 件。その前は 14 ファイル 57 件（M9-3B ② の途中。`events` の撤去で `ControlPainter` 9 → 6・`ItemProps` 3 → 0、画像の候補の 1 か所で `ControlPainter` 6 → 2・`SceneHitGeometry` 2 → 0。`css-helper` は 5 ファイル 14 件。② の続きで 16 ファイル 69 件、② の前半で 19 ファイル 79 件・6 ファイル 16 件、① で 22 ファイル 196 件、M9-3C ② で 225 件、M9-3A で 25 ファイル 237 件、その前は 28 ファイル 333 件。`css-helper` は 9 ファイル 33 件、前 10 ファイル 36 件）/ **0**（2026-12-14・M9-3C ①。前は 11 ファイル 31 件） | `css-parse` は M9-3B（補間の分は M9-4）、`dom-tag` は M9-3C で 0。補助関数の再解析も確認 |
| 構造 | 保持プロトコル / 補間の所有者 | **1**（2026-12-14・M9-2F。前は 2）/ 2（始動判定と混色・時間の規則は 1 か所。2026-12-17・M9-4 ①②。論理の側と描画の側の差 7 → 0〈`MotionParityTest`〉） | 補間の所有者は M9-4 で 1 |
| 構造 | 縦書きの旧経路 / 後処理の段組切り出し / レイアウトの DOM 直接参照 | M8 完了時に各 0 | 0 を維持。寸法と基準線の式は `BoxSizing` と `Baselines` に集約 |
| 境界 | 描画の側からの生きた DOM の読み書き（番号・鍵を含む） | **0**（M9-3D。描画とレイアウトのクラスが参照する DOM の型のメンバーは 0。番人 `dom-read` から節の同一性の札の例外を外した。以前は `SceneLayer#key`・`HtmlNode#paintHandle` ほかを番人が見逃していた） | 0 |
| 操作 | 順序・精度・保持の履歴依存・ビュー混入 | Top Layer の順序と整数の精度は M9-2A で不一致 0（`TopLayerOrderTest`・`CssIntegerPrecisionTest`）。描画・当たり判定・ホイールの順と切り抜きは M9-2D で不一致 0（`SharedHitOrderTest`。4 文書の全点で画素の色と当たった箱が一致）。保持の拒否の履歴依存は M9-2E で 0（透明 → 不透明・逆向き・別文書・同じ鍵で変形・倍率・不透明度 0 の 11 例。CPU・GL・Vulkan で保持の採否が入力どおり、毎フレーム全面描画と画素一致）。ビュー混入は M6a-0 で不一致 0（`SurfaceContextIsolationTest`。2 面 × 6 フレーム × 4 通りの全画素・翻訳・文字の幅） | 不一致 0 を維持 |
| 起床 | 静止後の照会の真・照会による仕事・知らせ（100 回） | M6a-1 で呼び手・ワーカーとも 0 / 0 / 0（前はワーカーで真 100 回。`IdleWakeTest`・`AuditLoads`）。窓は静止中 1 秒ごとにしか起きず、論理のスレッドに仕事を入れない（前は 8 ms ごと）。動画・GIF のある頁から移った後・一時停止・終わった動画・止まった GIF の 100 回の照会で起床・描き直し 0、閉じない復号器 0（M6a-6。前は 100 / 100・1。`MediaLifetimeTest`） | 0 を維持 |
| 購読 | 子の切替で購読が増加 | M6a-0 で 100 回後と 1 回後が同数・閉じると 0（`SubscriptionLifetimeTest`）。1 回の変更で画面に無いページの導出を計算し直す回数 0（前は 100 回切り替えた後に 35） | 同数を維持 |
| **性能** | M3g CPU 描画器（`showcase` 900×600・`backdrop-filter` 込） | 実時間 **`13.7 ms`**（約 73 fps）・1 スレッド CPU `55.6 ms`・確保 `0.35 MB`・保持ヒープ差 `+2.9 MB` | 実時間 `≤ 15 ms`・確保 `< 1 MB`・ヒープ差 `≤ 6 MB` 維持（非退行） |
| **性能** | M3g GPU 重い動く層（GL 実時間 / GPU 時間） | **`0.109 ms`** / `0.106 ms` | M9 以降も非退行維持 |
| **計算量** | 1 件の文字の変更の 1 フレーム（560px のスクロール容器。1,000 / 4,000 / 16,000 件。CPU・1 スレッド・1 回の実行の p50） | ブロック 0.41 / 0.34 / 0.96 ms（16,000 件の確保 0.12 MB）、flex の列 0.97 / 1.42 / 11.1 ms（7.1 MB）、grid 4 列 1.45 / 2.56 / 14.0 ms（13.1 MB）、表 3.62 / 17.0 / 78.6 ms（68 MB）（2026-12-15・`0f71a918`） | 組み直す数と確保が総数に比例しない（M8-22。時間は内訳から決める） |
| **計算量** | Grid の dense 2,000 件の幅の往復（§4.5。交互 3 回の中央値） | レイアウト p50 **5.10 ms**・確保 **16.57 MB / フレーム**（2026-12-13・M8-11。前は 129.31 ms・196.80 MB）。dense の訪問は件数に比例（`GridOccupancyTest`） | 訪問の二次増加 0 を維持。row との差を増やさない |
| **計算量** | 前回の子の断片の照合（§4.5 の幅の往復。交互 3 回の中央値） | Grid の row 2,000 件のレイアウト p50 **2.06 ms**（前 3.89 ms）、absolute 2,000 個の包含ブロック **0.71 ms**（前 2.48 ms）（2026-12-13・M8-12）。比べる回数は子 1 個あたり 8 回以下（`PriorChildrenTest`。グリッド・flex・流れの外の箱 × 5 手） | 訪問の二次増加 0 を維持 |
| **計算量** | 流れの外の層の振り分けと差し込み（§4.2 の兄弟。交互 3 回の中央値） | 兄弟 4,000 個のシーンの組み立て: 経路なし **22.07 ms**（前 267.38 ms）、各兄弟が主 **28.57 ms**・確保 **37.04 MB / フレーム**（前 70.83 ms・98.35 MB）（2026-12-13・M9-2B）。比べた回数・確保した枠は子 1 個あたり 16 以下（`OofRouteCostTest`。4 つの形 × 500〜2,000 個）。`costGate` の `oof-siblings-1000 resizeexact` | 訪問・確保の二次増加 0 を維持 |
| **計算量** | 兄弟を対象にする `:has()` の 2,000 件の末尾の切り替え（§4.5。交互 3 回の中央値） | `:has(+ .active)` **0.20 ms**・`:has(~ .active)` **2.08 ms**（2026-12-13・M7-7。前は 11.49・49.94 ms）。`+` は持ち主ごとに 1 個、`~` の訪問と無効化の歩きは件数に比例（`SiblingHasScanTest`・`NonLocalReachWalkTest`） | 訪問の二次増加 0 を維持 |
| **計算量** | 背景効果のある差分描画（§4.5 の交差しない 2 例・160 回） | 全面描画 **0 / 0 回**（2026-12-13・M9-2I。前は 160 / 160 回）。CPU・GL・Vulkan の 17 場面で差分描画が全面描画と毎フレーム画素一致し、温まった後の全面 0（`BackdropDamageTest`・`GlBackdropDamageTest`・`VkBackdropDamageTest`） | 0 を維持。シーンの違いで全面にする理由は `::backdrop`・ビューポート・文書のスクロールほか（`SceneDamage`） |
| **計算量** | 曲線の節を引く訪問（`RealDocumentScript` の手順の合計） | voidwave **12,192**・animation_test **6,000**（2026-12-14・M9-2G。前は 28,097・8,470。本走査 21,794・11,499 は不変） | 道を層割りと共有したまま、層を保たない描画器は道を作らない |
| **構造** | GPU の行の上下を返す所 / CPU・GL・Vulkan の 3 者の比べ | **1**（`GlSurface#present`。前は 17）/ 非等方の拡縮・複数のフィルターと `clip-path`・14 段の切り抜きで CPU との差 ≤ 4、GL と Vulkan の差 0（2026-12-14・M9-2G。`VkBoundaryEffectsTest`） | 1 を維持 |
| **資源** | 予算の長時間試験（`:core:resourceSoak`。CPU の面 2・GPU の描画器 1〈RHI の記録〉・注入した時計の 60 Hz・面の生成と破棄／リサイズ／縮小と復旧／低メモリの知らせを毎分） | 30 分の試験（108,000 フレーム・面の生成と破棄・リサイズ・縮小と復旧・低メモリの知らせを毎分）で、最大 CPU 5.06 MB・GPU 3.17 MB、回収後 2.02 / 1.92 MB、分の終わり 3.49 / 2.33 MB、確保 1,124 回 / 分、返した量 1.88 MB / 分が 30 分とも同じ値。フレームの p99 4.2〜6.1 ms、縮めた上限は毎分守り、閉じた後は 0 B・面 0・テクスチャ 0（2026-12-14・M9-2J。直す前は GPU が 4 分目に 3.17 → 6.17 MB）。 | 回収後の残量と分の終わりの量が分を重ねて増えない・縮めた上限を守る・閉じた後 0（`ResourceSoakTest` は 6 分の短い版を常時） |
| **資源** | GPU 作業層（§4.5 の幅の往復。RHI の記録） | **3 枚・442,368 バイト**、静止 8 フレームで **0 枚**（2026-12-13・M9-2H。前は 96 枚・止まっても 96 枚） | 往復で増えない・静止後 0 を維持（`AuditLoadsTest`・`GpuWorkLayersTest`） |
| **性能** | 不透明度の層のカード 300 枚と散った動く部品（MOD の面 1152×768@2・GL のタイマークエリ・1,200 フレームの中央値。交互 3 回） | **部品 30 個 `0.84 ms`・10 個 `0.091 ms`・5 個 `0.084 ms`**（2026-12-12・M9-1 ⑦。M9-1 の前〈`e543cc5a`〉は 4.20・0.58・0.33 ms。描く命令 187 → 8 / フレーム） | 記録（M9-1 の完了の判定。非退行を維持） |
| **性能** | `memoryAndLatencyGate`（3 回中央値・1 スレッド） | `showcase open` 12.2 ms・`resizeexact` 7.77 ms・`voidwave` 36.5 ms・`fontsize` 31.1 ms・`inherited` 4.59 ms・`child` 1.89 ms・`scroll` 1.16/1.30 ms・`card-grid` 3.74 ms・`animate` 13.2 ms。M9-2K ③（2026-12-14・M9-2F の前〈ded789d1〉・HEAD と交互 3 回の中央値）: `card-grid-3000:scrolllive` 9.91・13.25 → **9.95 ms**、`card-grid-3000:scroll` 6.13・6.04 → **2.06 ms**、`large-list-8000:scroll` 1.024・1.034 → 1.039 ms。補間の終わりの全面をやめた後（2026-12-14・HEAD と交互 5 回の中央値）: `scrolllive` 11.25 → **10.60 ms**（ゲートの 3 回中央値 10.87 ms）。保つ層の出入りの全面をやめた後（2026-12-14・HEAD `72629843` と交互）: `card-grid-3000:animate` の全面 **35 → 1 回** / 360 フレーム、入る・抜けるフレーム 16.53 → **15.59 ms**、平均は ±2% の内、GL の平均 3.21 → **3.12 ms**。M8-13 の後（2026-12-15・1 回）: `fontsize`（内蔵の簡易書体）21.7 ms、保持ヒープは varied-list 12.50 MB・large-list 2.36 MB。Arial の font-size（交互 3 回）は 171 → **27.9 ms** | 全行現行ゲート上限内を維持（M7〜M9 全段で非退行。M9-2A 後も `memoryAndLatencyGate`・`costGate` とも上限内） |
| **性能** | 段組 400 段落 / 入れ子 400 の増分対全組み | M8-7 ⑨ 後の Windows で 0.110 / 0.185。入れ子は 1,000 フレーム暖機 | 上限 0.25 / 0.30。時間・保持ヒープも現行上限内 |
| **性能** | Chrome 比（M6g-0・2026-12-14 に HEAD `1a19d2e0` で測り直し・開発機。1 フレームの全スレッドの CPU 時間の組ごとの比の中央値・3 組・25 場面すべて比較可。showcase の hover の CPU とホイールは M9-2K ② の後の値。hover・幅・showcase の文字・直接のスクロール（GL）は M8-14 の後の 2026-12-15 の値で、幅は毎フレーム幅を変える駆動〈M8-14 ②〉の値） | **≤ 1.15**: large-list の幅 0.35・画面外の文字 0.74・スクロール（GL）1.03、varied-list の挿入 0.81・継承する色 0.62・幅 0.99・スクロール（GL）0.84、開く 0.76〜1.04、全体の font-size 0.37・0.74〜0.77（M8-13 の後の 2026-12-15。styleLayout 0.45・1.04〜1.07、draw は 1.52・3.03・1.67）。**> 1.15**: ホイール 1.30・1.31（入力 1 つあたり。draw 2.70・2.51）、showcase の hover 1.41（CPU 2.14・DPR 2 3.01。styleLayout は 18.7〜20.7 倍で、解き直す要素は Chrome と同じ 2）・幅 2.61（styleLayout 0.83・draw 4.10）・style 2.35・文字 1.23、large-list の hover 1.34・挿入 1.22、varied-list の幅の styleLayout 2.12（cpu 0.99）、スクロール（CPU）1.39〜1.43、静止のアニメーション 1.42〜1.70。表は [BENCHMARK](../BENCHMARK.md) | M6h で §4.6 により判定（GA は全場面 ≤ 1.15）。旧 `pair`（区間が違う）は取り下げ |
| **性能** | CPU の 1 画素の時間（M9-2K P2。900×600 に 200×200 の箱 6 つを全面・1 スレッド・HEAD `d6ebfaf8` と交互 3 回 × 3 の中央値） | 画像の拡縮（10° 回転）37.3 → **10.4 ns**・回転なし 36.0 → **8.8 ns**、縮小（9 標本）308 → **80 ns**、色のフィルター 24.5 → **3.6 ns**、雑音の画像の色のフィルター 60 → **20 ns**（2026-12-14）。`LayerCost.Weights.CPU` の画像 10・色のフィルター 2.6 | 非退行。縮小はスパイクで決める |
| **メモリ** | `varied-list-2000` / `large-list-2000` | M8-6 ② の保持ヒープ 12.43 / 2.38 MB | ヒープ 13.5 / 4.1 MB、保持画素 10 / 20 MB 以内 |
| **メモリ** | GC 停止（p99 / 最長・JFR） | `:core` 単体 **4.65 / 4.65 ms**（M3f-10・`LogicWorkerProbeMain`。MOD は MC 側起因で最長 21.8 ms） | `:core` 単体 **p99 `≤ 10.5 ms`・最長 `≤ 16.7 ms`**（M3f-10 達成。以後非退行） |
| **構造** | 描画時だけの双方向の並べ替え | **`0`**（2026-12-09・M8-6 ①。並べ替えは `InlineBidi`・`BidiLine` の 2 か所。描画は片を描く順にするだけ。入力欄・placeholder の 1 つの文字列は除く） | `0` を維持 |
| **構造** | 経路数 / 中間表現段数 / 1,000 行超クラス / `UNGUARDED` 状態 | **`1` / `3 段` / `0` / `0`** | 全項目現状維持（`1` / `3` / `0` / `0`） |
| **構造** | 可変 static / `ThreadLocal` / 旧名ファイル | `20`（不変表を除く。M6a-3 で設定の 11 欄を MOD へ移して 31 → 20。分類のうち不変表を除く行は M8-8 ③ で 63 → 59、M6a-3 で設定の 14 行を移して 45。上限も締めた）/ `3` / `1,478` | 可変 static `≤ 20`・分類 `≤ 45`（M7-0 で不変表除外・`<=`。M8-8 ③ で 63 → 59、M6a-3 で 31 → 20・59 → 45）・旧名 `0`（M6a-4） |
| **境界** | core が `mod/` を読むファイル / MOD が `core/` を読むファイル / MOD が使う core の内部の型 / `:core` 系の Minecraft の名前 | **0 / 0 / 96 個 / 0**（67 ファイル。`core.paint`・`core.dom` 40 個。2026-12-13・M6a-3。M6a-2 の前は 31 / 6 / 92） | 0 / 0 / 0 を維持（番人）。内部の型は台帳で減らすだけ。M6a-5 の前に `core.paint`・`core.dom` 0 |
| **依存** | `:core`系 `org.lwjgl` / `com.sun.jna` / 同梱ネイティブ | `:core-lwjgl` 4 のみ / `0` / `0`（MOD も `0`） | 現状維持（GA 条件達成済み） |

<a id="measurements"></a>

### 4.5 性能監査の実測値（4ae2a43d・修正前）

開発機は Windows、Core i9-12900K、Java 21、Chrome 158。下記は回帰試験の出発点。**再実行**は `CompareRunMain audit`（`AuditLoads`。M6g-0）で Grid・兄弟セレクタ・GPU 作業層・差分描画・静止の 6 種を :core だけで回し、正しい値が決まっている 4 種は期待値と直す段を表に出す。2026-12-13 の開発機（JVM の制限なし）の値: dense 2,000 件のレイアウト p50 64.1 ms・確保 196 MB / フレーム、`i.active` / `:has(+)` / `:has(~)` 0.15 / 9.98 / 47.3 ms、作業層 3 → 96 枚（8,897,280 バイト。M9-2H 後は 3 枚・442,368 バイト、静止後 0 枚）、背景効果の全面 160 / 160 回（M9-2I 後は 0 / 0 回）、ワーカー方式の静止の照会の真 100 / 100 回（M6a-1 後は 0 / 100 回）。CPU 描画の表は `BenchScenarios` の CPU の行を `CORE_JVM="-XX:ActiveProcessorCount=2 -Xmx512m"` で回す。低性能 PC での達成値や CI の上限には使わない。MB は 10⁶ バイト、MiB は 2²⁰ バイト。Java の確保量は呼び出しスレッドで測った累積量であり、保持量とは異なる。

#### Grid と CSS

400×300、10 列の `repeat(10,1fr)`、行高 8px。親の幅を 380px と 390px で交互に変えた。CPU 描画、`-XX:ActiveProcessorCount=2`、ヒープ 512 MiB。レイアウトの p50 と、dense 時のフレーム全体の確保量を分けて示す。

| 子の数 | row | row dense | dense の確保量 / フレーム |
| ---: | ---: | ---: | ---: |
| 500 | 0.56 ms | 3.65 ms | 12.42 MB |
| 1,000 | 1.08 ms | 14.29 ms | 43.18 MB |
| 2,000 | 2.82 ms | 58.05 ms | 160.49 MB |

**別の比較試験**では JVM のプロセッサ数を制限せず、2,000 件で各 40 回暖機、35 回測定、順番を入れ替えた 3 試行の p50 の中央値を取った。

| 配置 | 本エンジンの属性変更から `flushInvalidation()` 完了まで | Chrome headless の属性変更から末尾の `offsetWidth` 取得まで |
| --- | ---: | ---: |
| row | 12.56 ms | 1.30 ms |
| row dense | 70.93 ms | 1.20 ms |

本エンジン側はシーン更新も含む。処理区間が異なるため、この表から描画速度や表示遅延の倍率を算出しない。別に、空の auto-fit 列の例では青い子の左端が本エンジンで 100px、Chrome で 0px だった（M8-11 で 0px）。

**M8-11 後（2026-12-13）**　同じ負荷（`AuditLoads.gridFlow`。JVM の制限なし）の交互 3 回の中央値で、dense の p50 は 500 / 1,000 / 2,000 件で 1.09 / 1.86 / 5.10 ms（前 7.93 / 35.52 / 129.31 ms）、確保は 4.30 / 8.36 / 16.57 MB / フレーム（前 14.56 / 52.12 / 196.80 MB）。row は別の交互 3 回で 1,000 / 2,000 件 2.03 / 5.07 ms（前 1.93 / 5.24 ms。雑音の範囲）。

**M8-12 後（2026-12-13）**　row の交互 3 回の中央値（`-Denderframe.threads=1`）で 1,000 / 2,000 件 1.73 / 3.89 → 1.64 / 2.06 ms。1,000 件から 2,000 件の伸びが件数比に近づいた（前回断片の照合の二次を解消）。確保は変わらず。

**兄弟セレクタ**は 2,000 要素の末尾で `active` を切り替え、属性変更から `flushInvalidation()` までを測定した。p50 は `i.active` 0.075 ms、`i:has(+ .active)` 12.11 ms、`i:has(~ .active)` 44.59 ms。表示が変わる要素数も異なるため、M7-7 では一致数と候補訪問数を分ける。

**M7-7 後（2026-12-13）**　同じ負荷の交互 3 回の中央値で、2,000 件の `i:has(+ .active)` は 11.49 → 0.20 ms、`i:has(~ .active)` は 49.94 → 2.08 ms（500 / 1,000 件は 0.26 / 0.22 ms と 1.74 / 2.03 ms。`i.active` は 0.20 ms で変わらず）。候補の訪問数は `SiblingHasScanTest` が件数に比例することを確かめる。

#### GPU 作業層・背景効果・起床

| 試験 | 条件 | 修正前の観測 |
| --- | --- | --- |
| GL 作業層 | 400×300。高さ 110px、`filter:blur(3px)` と `will-change:transform` を持つ要素の幅を 120〜151px まで 1px ずつ変更し、その後固定 | 1 / 8 / 16 / 24 / 32 フレームで 3 / 24 / 48 / 72 / 96 枚。32 フレームで 8,897,280 バイト、48 フレームでも 96 枚。`will-change` なしは 3 枚・1,440,000 バイト。RGBA8 の寸法換算で、ドライバの実測値は含まない。**M9-2H 後（2026-12-13）**: 1〜32 フレームで常に 3 枚・32 フレームで 442,368 バイト（物理寸法）、40・48 フレームで 0 枚（描き直さない空きを 8 フレームで閉じる）。`will-change` なしも 3 枚 → 0 枚 |
| CPU の差分描画 | 800×600 のグラデーション背景で右下の 10×10 の色だけを変更する。40×40 の `backdrop-filter:blur(5px)` を左上または画面外の y=900px に置く | 160 回中の全面描画は、効果なし 0 回、左上 160 回、画面外 160 回。参考 p50 は順に 0.16〜0.58 / 6.11 / 5.35 ms。**M9-2I 後（2026-12-13）**: 左上・画面外とも 0 回（`BackdropDamageTest` が固定）。参考 p50（単回。交互 A/B ではない）は効果なし 0.19・左上 0.14・画面外 0.10 ms |
| 静止画面 | アニメーションとタイマーがない文書で、毎回ワーカーの完了を待って `needsFrame()` を 100 回照会 | 真は呼び出しスレッド方式 0 回、ワーカー方式 100 回。実際の再描画回数とは区別する（M6a-1 後は両方 0 回・照会で入る仕事 0） |

#### CPU 描画と全体再整形

`FineProfileMain`、800×600、内蔵簡易書体、600 フレーム暖機、JVM 認識プロセッサ数 2、ヒープ 512 MiB。測定は順に 400 / 400 / 400 / 350 / 150 フレーム。DPR 2 の試行では段別の確保計測も有効にした。

| シナリオ | p50 | p95 | p99 | 確保量 / フレーム |
| --- | ---: | ---: | ---: | ---: |
| large-list-2000 スクロール | 0.62 ms | 0.81 ms | 1.26 ms | 33.6 KiB |
| varied-list-2000 スクロール | 0.85 ms | 1.08 ms | 1.32 ms | 38.0 KiB |
| showcase hover | 3.75 ms | 4.43 ms | 5.00 ms | 192.1 KiB |
| showcase hover・DPR 2 | 9.57 ms | 10.43 ms | 11.03 ms | 180.7 KiB |
| varied-list-2000 文字サイズ変更 | 21.37 ms | 25.53 ms | 26.23 ms | 23.38 MiB |

文字サイズ変更の平均 21.75 ms のうち、箱の木 8.91 ms、レイアウト 10.04 ms、シーン生成 1.68 ms、CPU 描画 0.99 ms。全体再整形と局所操作は別の予算で追う。

<a id="targets"></a>

### 4.6 低性能 PC と Chrome 比の判定

**GA の既存条件**は、M6g-0・M6g-1 で条件を揃えた全対象場面（M6g-1 で足す表・grid・flex を含む）で Chrome 比 1.15 倍以下。届いていない場面は M9-5 が受け持つ。これは互角の判定である。Chrome を上回ったと報告する場合は、同じ表示結果の同一区間で比が 1 未満になり、反復のばらつきを考慮しても差が残る場面を明示する。測れなかった場面は未判定として残す。

| 環境 | 主に確認すること |
| --- | --- |
| 開発機の制限試験 | JVM 認識プロセッサ数 2 / 4、ヒープ 512 MiB、CPU 描画。並列度の影響と確保量を継続監視 |
| 低性能 PC 実機 | 低消費電力 CPU・内蔵 GPU、1080p、60 Hz。CPU 型番、メモリ、GPU、ドライバ、電源設定、dpr を記録。CPU 描画と GPU 描画を区別 |
| 標準機・高 DPI | 4〜8 コア機、dpr 1 / 1.5 / 2。表示面積と物理画素数の影響を分ける |
| Minecraft 同時実行 | ゲームと複数の UI を同時に動かし、UI 単体とゲーム全体の遅延・メモリを記録 |
| 長時間負荷 | Grid、兄弟セレクタ、背景効果、連続リサイズ、ビュー開閉を反復。30 分以上の推移と静止後の回収量を記録 |

**以下は暫定目標。** M6g-0 で測定方法を固定し、低性能実機で場面別の費用内訳と再現性を確認してから採否を決める。既存ゲートを緩めず、制限付き JVM の数字を低性能実機の結果として扱わない。

| 指標 | 暫定目標 | 測定の範囲 |
| --- | --- | --- |
| 静止時 | 不要な描画・起床 0 | タイマー期限前、未処理入力なし |
| hover・スクロール | 各 p95 ≤ 4 ms | 定常時のエンジン側フレーム処理 |
| 通常入力・アニメーション | 入力更新 p99 ≤ 8 ms、アニメーション p99 ≤ 12 ms | CPU 側の処理。入力から提示までの p95・p99・最大値も別に記録 |
| 60 Hz のフレーム落ち | 1% 未満 | 連続して表示更新が必要な区間で、予定した表示機会に新しいフレームが間に合わなかった割合 |
| 通常操作の確保量 | 平均 ≤ 256 KiB / フレーム | 局所更新を対象とし、全体再整形・初回表示を分離。ワーカーを含む合計も測る |
| 主要場面の Chrome 比 | 各場面で中央値 ≤ 0.8 倍を目指す | 同一条件の入力から提示まで。対応する CPU・GPU の時間も個別に報告 |
| 資源と計算量 | 回収後の継続増加 0、対象の二次探索 0 | M9-2H/J の反復試験と M7-7・M8-11/12・M9-2B の指定系列 |

<a id="rules"></a>

## 5. 運用ルール

1. 本流の順序と進捗は §3.1、GA 後の Track P は [機能計画](ENGINE_FEATURE_PLAN.md) §2 に集約する。
2. 不具合は最初に情報が失われた境界で直す。表現の欠落を補うためのキャッシュや後処理を増やさない。
3. 変更検知の入口は `ChangeLedger` のみ。DOM の汚れ印・版番号を追加しない。フレームを跨ぐ状態は §2.3 と `cross-frame-state.txt` に鍵と全再計算の `@Test` を登録し、`MAX_UNGUARDED = 0` を維持する。
4. 新規のプロセス共有の可変状態、`Shortcut`、プロセス共通エポック、業務状態を持つ `ThreadLocal` を禁止する。凍結した例外は §3.2 のみ。不変の参照表は可変 static に数えない。
5. 1,000 行超クラスは 0。新規の手書きクラスは 600 行以内を目安とし、自動生成コードはこの目安から除く。総行数に上限を置かず、行数合わせの単一継承を作らない。
6. 正しさと性能は §4.1 で判定する。測定区間と環境を明記し、旧計測値・比較可能な新計測値・暫定目標を区別する。未測定の値は目標達成の根拠に使わない。
7. 新経路への切替と旧経路の削除を同じ段で行う。消す予定の型に恒久的な処理を追加しない。各段の完了条件と共通判定を満たしてから完了とする。
8. 通常の進捗更新は §0、§3.1 の状態、§4 の現行値を上書きする。契約変更時は §1〜3 の該当箇所も同期する。作業ログと古い測定内訳はコミット本文または `archive/` へ移す。

<a id="references"></a>

## 6. アーカイブおよび他文書との関係

- [記録 11](archive/11_plan_through_m9-2-1.md) は M9-2 ① までの監査、旧設計、M7・M8 の完了記録、WPT・性能測定の推移。旧手順は履歴として参照する。
- [記録 10](archive/10_plan_section0_history_through_m8-6a.md) は M8-6 前半までの現在地欄の履歴。
- 2026-12-07（M3g 完了直後）までの本編全文（決定 A〜CP、M3e・M3f・M3g・M6b〜M6j の作業記録、§4.1 の旧内訳）は [`archive/09_plan_v3_through_m3g.md`](archive/09_plan_v3_through_m3g.md) に原文のまま退避した。
- 旧計画（C/K/L/W 系）、`§6-1〜205` の知見（`RegressionCatalogTest` が参照する付録 3）、および過去のフェーズ詳細（付録 6・7、`archive/00`〜`08`）は [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) から辿れる。
- GA（v2.0.0）後の機能拡張・ホスト拡張・ベンチ比較は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) が扱う（本計画の M3f-7 スクロール・M6c/M6j 装飾延期分も同書へ統合済み）。
- 実装全体像・性能値・対応範囲の公開文書は [`../ARCHITECTURE.md`](../ARCHITECTURE.md)・[`../BENCHMARK.md`](../BENCHMARK.md)・[`../COVERAGE.md`](../COVERAGE.md) を本計画の完了に合わせて同期する。
