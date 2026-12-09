# 対応範囲 — HTML・CSS の対応状況と素因数分解

このエンジンは、HTML の要素（分子）を、画面に乗る最小要素とその間の相互作用（原子）に分解して組む。この文書は、HTML と CSS の
全ての機能（プロパティ・キーワード値・セレクタ・@ 規則・関数・単位・要素・属性・`input` の種類）について、対応しているかと、
画面に載るときの素因数（レイアウトが決める px の矩形と、描画が書く画素）へどう割れるか、その画素の数を px から式で求められるかを数える。

- §1 まとめ（軸ごとの拡充率と、割り切れる率）
- §2 素因数（px の矩形と画素の単位）・機能ごとの画素の式（`PaintCostFormulaTest`）・速さと予測について分かったこと・部品（機能の分け方。
  `DeclarationRewriteTest`）・段・相互作用の種類・描画の語彙の点検
- §3 CSS（プロパティ・ショートハンド・未登録の標準プロパティ・キーワード値・セレクタ・@ 規則・関数・単位）
- §4 HTML（要素・属性・イベント属性・`input` の種類）
- §5 ブラウザとの差異の台帳（`WebFidelityTest` が読む。旧 `FIDELITY.md`）
- §6 更新のしかた

§1〜§4 は `scripts/gen-coverage.py` の生成物（下の印の間を書き換える。手で直さない）。生成の道具（Python）は配布用の枝 `main` には入れない（計画書 §1.17 決定 CC）。§5・§6 は手で書く。

<!-- coverage:begin -->

## 1. まとめ

数えた時点: 2026-12-02（分母の取得日）、エンジンは `3e3f8543`。`python scripts/gen-coverage.py` で作り直す（§6）。

- **拡充率** = ✅ / 分母。部分（読めるが一部だけ効く・近似）と ✖（未対応・登録のみ・一時的に無い）は数えない。
- **段**は §2.9（部品で割れるか。素因数は §2.1）。対応していない機能にも、足すときの見込みとして付ける。**割り切れる率** = （合成＋素＋積）/ 段を付けた数。残りは余り（エンジンが名前で特別扱いする）と新部品（今の部品で表せない）。
- キーワード値と、画面の外の属性には段を付けない。

| 軸 | 分母 | 数 | ✅ | 部分 | ✖ | 拡充率 | 合成 | 素 | 積 | 余り | 新部品 | 割り切れる率 |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| CSS プロパティ | MDN の標準（接頭辞なし） | 493 | 269 | 17 | 207 | **54.6%** | 60 | 206 | 216 | 2 | 9 | 97.8% |
| CSS のキーワード値 | 登録済みのプロパティの、MDN の構文に出るキーワード | 905 | 737 | 0 | 168 | **81.4%** | — | — | — | — | — | — |
| CSS セレクタ | MDN の標準 | 109 | 61 | 9 | 39 | **56.0%** | 7 | 23 | 63 | 5 | 11 | 85.3% |
| CSS の @ 規則 | MDN の標準 | 17 | 12 | 0 | 5 | **70.6%** | 2 | 8 | 6 | 0 | 1 | 94.1% |
| CSS の関数 | MDN の標準 | 95 | 83 | 0 | 12 | **87.4%** | 11 | 62 | 22 | 0 | 0 | 100.0% |
| CSS の単位 | MDN の標準（30）＋ CSS Values 4・Contain 3 の単位 | 62 | 58 | 0 | 4 | **93.5%** | 62 | 0 | 0 | 0 | 0 | 100.0% |
| HTML 要素 | WHATWG HTML の要素の一覧 | 115 | 100 | 6 | 9 | **87.0%** | 75 | 2 | 8 | 24 | 6 | 73.9% |
| HTML 属性 | WHATWG HTML の属性の一覧（イベント属性を除く） | 146 | 49 | 0 | 97 | **33.6%** | 5 | 15 | 33 | 18 | 7 | 67.9% |
| HTML のイベント属性 | WHATWG HTML（`on*`） | 89 | 0 | 89 | 0 | **0.0%** | 89 | 0 | 0 | 0 | 0 | 100.0% |
| input の種類 | WHATWG HTML（`type` の値） | 22 | 14 | 1 | 7 | **63.6%** | 1 | 0 | 2 | 19 | 0 | 13.6% |

## 2. 素因数（描くときの単位: px の矩形と画素）

HTML・CSS の機能の素因数は、画面に載るときの要素そのもの: レイアウトが決める **px の矩形**と、描画が書く**画素の単位**。どちらも数なので、機能ごとに px の入力から式で求まる。式が求まれば、1 フレームの費用（どの重さの仕事を何画素するか）と結果を、描く前に予測できる（速さと予測可能性）。

### 2.1 素因数の 2 段

1. **px の矩形**（レイアウトの出力）: 箱・行・断片ごとの `x, y, w, h` と、余白・枠・内側の余白の幅（`LayoutFragment`）。CSS の配置・寸法の機能（§3 の「描くときの単位」が「px の矩形」のもの）は、全てこの数を決めるだけ。
2. **画素の単位**（描画の出力）: 描画の命令が device px の範囲に書く画素を、1 画素の仕事の重さで分けたもの（下の表）。ソフトウェア描画が画素を書く命令は塗り・グラデーション・字形の 3 つと、層の処理（重ねる・フィルタ・切り抜き・マスク・背景のぼかし）だけで、塗りの命令は行ごとに「埋める・飛ばす・画素ごとに評価する」区間に分かれる。

| 画素の単位 | 1 画素の仕事 | 重さの目安 |
|---|---|---|
| `FILL_ROW` | 色を行ごとに埋める（被覆が 1 と分かっている内側。距離を測らない） | 最も軽い（配列を埋めるだけ） |
| `FILL_SHADED` | 画素ごとに形の距離・色の関数・切り抜きの被覆を評価して重ねる（縁・角・影・回転） | 重い（1 画素ごとに逆変換と距離） |
| `FILL_SKIPPED` | 命令の範囲の中で何も書かないと分かっている画素（影や角丸の枠の穴・斜めの姿勢で描く範囲に触れない外接矩形の隅） | 無し（飛ばすだけ） |
| `GRADIENT` | グラデーションの色を画素ごとに求めて重ねる（斜めの姿勢では描く範囲に触れる画素だけ） | 中（行ごとに色が決まる向きは軽い） |
| `GLYPH` | 字形の画像の被覆を色に変えて重ねる | 軽い（表を引くだけ） |
| `LAYER` | 層（別の画素の板）に描いた範囲を親へ重ねる（不透明度・混合） | 中（1 画素を読んで重ねる） |
| `FILTER` | 層にフィルタを掛ける（ぼかしは 2 回の通過 × (2⌈3σ⌉+1) 個の重み × 4 色） | ぼかしは σ に比例して重い |
| `CLIP` | 層を形で切り抜く | 中 |
| `MASK` | 層にマスクの α を掛ける | 中 |
| `BACKDROP` | 背景を読んでぼかす（backdrop-filter） | 重い |

数え方: テストの側の集計 `PaintTally` を描画器の診断の口 `RasterProbe`（状態は OFF と ON の 2 つ。命令を受け付けた時点と層を閉じる時点に渡す。OFF では何もしない）に付けて数える。塗りの区間は描くのと同じ `PaintOp.rowSpans` で分けるので、数えた画素と描いた画素は同じ。重さの目安は 1 画素の仕事の種類で、時間の主張ではない（時間は交互 A/B で測る）。

### 2.2 機能の式

`PaintCostFormulaTest` が、固定の種の乱数で選んだ寸法・値の 15 種 × 6 組で、式の予測と描画の実測が**画素 1 つまで**一致することを確かめる（式が外れたら、式か描画のどちらかが変わった）。w・h は箱（border-box）の device px、位置は整数、等倍。角丸の四隅の欠けは d(r) = 4 · Σ_{j=1}^{⌈r−1.5⌉} (⌈r − √((r−0.503)² − (r−j−0.5)²) − 0.499⌉ − 1)（形の値 `Ring` の円の角の行ごとの区間の規則を閉じた式にしたもの）。

| 機能 | CSS | 命令 | 画素の式 | 式 |
|---|---|---|---|---|
| 背景（単色） | `background-color` | 塗り 1 | FILL_ROW = (w−2)(h−2)、FILL_SHADED = (w+2)(h+2) − FILL_ROW（縁の 2px の帯だけ評価） | `fill` |
| 角丸の背景 | `border-radius: r`（円の角） | 塗り 1 | 背景の FILL_ROW から四隅の d(r) を評価へ移す（d(r) は r だけで決まる: r=4 で 4、12 で 76、15 で 136） | `cornerLoss` |
| グラデーション | `background-image: linear-gradient()` | グラデーション 1 | GRADIENT = (w+2)(h+2) | `checks` |
| 実線の枠線 | `border: b solid` | 塗り 4（辺ごと） | 外形 W = w+2b・H = h+2b として、全体 2(W+2)(b+2) + 2(b+2)(H+2)。幅 3px 以上の辺は FILL_ROW = 2(b−2)(W−2 + H−2)、残りは評価 | `border` |
| 輪郭線 | `outline: o solid` | 塗り 4 | 実線の枠線の式で b = o（箱の外側に出る） | `border` |
| 角丸の枠線 | `border: b solid; border-radius: r` | 塗り 1 | 全体 (w+2b+2)(h+2b+2)。FILL_ROW = 輪の行ごとの区間の和（外の角丸の被覆率 1 の内側から穴の縁が届く範囲を抜いた所。4 辺が同じ色なので単色の輪。M3e-3）、FILL_SKIPPED = (w−2)(h−2) − d(r−b)（内側の穴）、残りは評価 | `ring` |
| 影（ぼかし） | `box-shadow: 0 0 s` | 塗り 1（＋背景） | 範囲 (w+2⌈1.5s⌉)(h+2⌈1.5s⌉)。箱の内側 (w−2)(h−2) は FILL_SKIPPED、残りは全て評価 | `shadow` |
| 影（広がりだけ） | `box-shadow: 0 0 0 sp` | 塗り 1（＋背景） | 外形 W = w+2sp・H = h+2sp として全体 (W+2)(H+2)。箱の内側 (w−2)(h−2) は FILL_SKIPPED、FILL_ROW = 2(sp−2)(W + h)（上下と左右の帯）、残りは評価 | `spread` |
| 単体の不透明度 | `opacity`（子の無い箱） | 0（塗りの命令の不透明度に畳む） | 層を作らない。背景の式のまま | `checks` |
| ぼかしのフィルタ | `filter: blur(σ)`（σ < 12） | 層 1・フィルタ 1 | FILTER = (w+2)(h+2)（入る範囲）、LAYER = (w+4+6σ)(h+4+6σ)（3σ+1 広がって重なる） | `blur` |
| 切り抜き | `clip-path` | 層 1 | LAYER = CLIP = (w+2)(h+2) | `layered` |
| 混合 | `mix-blend-mode` | 層 1 | LAYER = (w+2)(h+2) | `layered` |
| マスク | `mask-image` | 層 2（中身とマスク） | LAYER = MASK = (w+2)(h+2)、マスクの画像の分（グラデーションなら GRADIENT = (w+2)(h+2)） | `layered` |
| 回転 | `transform: rotate(θ)` | 塗り 1 | 範囲は (w+2)×(h+2) を回した外接矩形。画素の正方形が (w+2)×(h+2) を回した四角形（描く範囲）に触れない隅は FILL_SKIPPED。内側の矩形 [e, w−e]×[e, h−e]（e = 0.503）を回した四角形に中心が入る画素は FILL_ROW（≈ (w−1)(h−1)）、残り（縁の帯。周 × 約 2.2px）は評価 | `rotated` |
| 回転したグラデーション | `linear-gradient()` ＋ `rotate(θ)` | グラデーション 1 | 回転と同じ描く範囲に触れる画素が GRADIENT、外接矩形の隅は FILL_SKIPPED | `rotatedGradient` |
| 文字 | 文字の節 | 字形 1 / 見える字 | GLYPH = 字形の画像の面積の和（書体のデータで決まる） | `textCostsOneGlyphCommandPerVisibleCharacter` |

### 2.3 速さと予測について分かったこと

- **単体の `opacity` は 0 画素**: 子の無い箱の不透明度は塗りの命令に畳み、層を作らない。層ができるのは子を持つ箱の不透明度・フィルタ・切り抜き・マスク・混合だけ。
- **回転も内側は行ごとに埋める**（M3e-1 で直した）: 前は軸に平行でない姿勢で近道が効かず、外接矩形の全画素で距離を測っていた（90° でも）。今は近道の領域を画面へ写した四角形と行の交点で区間を求め、評価は縁の帯だけ（式は `rotated`）。
- **斜めの姿勢は外接矩形の隅を触らない**（M3e-2）: 命令の範囲は、画素の正方形が局所の範囲を写した四角形に触れる画素（軸平行の姿勢の外接矩形と同じ規則）。前は外接矩形の全画素でシェーダーを呼び、30° の箱では範囲の約半分（隅）が 0 を返す評価だった。199×116 の箱を 39° 回した塗りの評価は 28,050 → 1,396 画素（周 × 約 2.2px）。拡大した画像は貼った範囲の外へ半テクセルにじむので、斜めの姿勢でだけ余白に端の色の帯が出ていた（不具合。範囲が切るので直った）。
- **広がりだけの影は箱の内側を描かない**（M3e-1 で直した）: 前はぼかしの無い外側の影を箱を広げた矩形の塗りで描き、箱の下 (w−2)(h−2) を重ね塗りしていた。背景が透明・半透明の箱では影が箱の内側に見えていた（仕様は枠線ボックスの外だけ）。今はぼかした影と同じく箱を穴として飛ばす。
- **ぼかしは面積 × σ**: `filter: blur(σ)` の層は 3σ+1 広がり、計算は 2 回の通過で 1 画素あたり 2⌈3σ⌉+1 個の重み（σ ≥ 12 は箱ぼかし 3 回で σ に依らない）。`box-shadow` のぼかしは層を作らず、1.5s 広げた範囲を 1 回評価するだけで軽い。
- **層の効果は描いた範囲をもう一度触る**: `clip-path`・`mix-blend-mode`・`mask-image` は中身を層に描き、効果で 1 回、親へ重ねるので 1 回、同じ範囲の画素を触る。
- **角丸の費用は半径だけで決まる**: 四隅の d(r) 画素が評価に回るだけで、箱の大きさに依らない（r=15 で 136 画素）。
- **細い枠線は全画素が評価**: 幅 2px 以下の辺は内側が無いので、4 命令の全画素で距離を測る（費用は周の長さ × (b+2)）。

### 2.4 まだ式にしていないもの

- 式から見つけた残りの近道（形を輪の値にして枠線の命令をまとめる・層の効果の通過をまとめる・費用の見積もりを画素を変えない判断に使う）は計画書 §3.5b の M3e-3・M3e-5・M3e-6、下の式の範囲の広げ方は機能拡張の計画書の P8f-9（GA の後）
- px の矩形（段 1）を px の入力から求める式: レイアウトそのもの（`(BoxNode, ConstraintSpace) → LayoutFragment`）が式で、結果は既に px。機能ごとの「何個の矩形を作るか」（無名の箱・行の箱・断片の数）はまだ数えていない
- 点線・破線の枠線（点の数が周の長さで決まる）、画像（拡大縮小の標本化）、`backdrop-filter`、σ ≥ 12 のぼかし
- 回転以外の変形・3D・小数の位置・等倍でない表示（device px が CSS px の倍数でないとき）
- GPU の描画器（命令は同じ単位に割れるが、画素の仕事は GPU が持つ）

### 2.5 部品（機能の分け方。素因数ではない）

素因数（画素と px）へ至る道筋を、機能の側から名前で呼ぶのが**部品**。前の版はこれを「素数」と呼んでいたが、部品はタグ・プロパティの組み合わせで確かめた分け方で、画面に載る単位ではない。§3・§4 の表の「部品」の欄と段（§2.9）はこの分け方で数える。

確かめ方: `DeclarationRewriteTest` が、機能 A と、他の部品だけで書いた宣言 B を描いて画素で比べる。B は宣言と DOM だけから決まる書き換えで書き（レイアウトの結果を見ない）、幅や値を変えた族の全てで一致したときだけ「割れる」とする。一致は書き換えの存在を示すが、不一致はその書き換えが成り立たないことしか示さないので、部品には根拠（証拠か論証）を付ける。今は 37 組で、割れる 31・割れない 4・エンジンがずれる 2。

| 記号 | 層 | 部品 | このエンジンでの型 | ある | 根拠 |
|---|---|---|---|---|---|
| S1 | 画面 | 被覆（形: 塗る範囲の割合） | `PaintOp` のシェーダーの被覆・`SoftShapes`・`Clip.coverage`・`GlyphOp` | ✅ | 論証: 矩形・角丸・円・パス・字形・切り抜きはどれも「点が内側にある割合」。円 = 角丸（`CIRCLE=ROUNDED`）、枠線 = 矩形 4 枚（`D3=D1x4`） |
| S2 | 画面 | 色の源（局所座標 → 色） | `Shader`・`ShaderGradient`・画像の標本化 | ✅ | 論証: 単色・グラデーション・画像は全て座標から色を返す関数（`D1<D2`、`D7=D2`） |
| S3 | 画面 | 姿勢（変形の行列） | `Matrix2D`（`pose`） | ✅ | 論証: 回転・拡大は他の部品で書けない（平行移動だけは相対配置と一致: `Y1translate=L6`） |
| S4 | 画面 | ぼかし（畳み込み） | `LayerFx` の blur | ✅ | 論証: 近傍の画素を混ぜる演算は 1 画素ごとの演算で書けない |
| S5 | 画面 | 色の行列（画素ごとの色の写像） | `FilterOp` の色の関数 | ✅ | 論証: opacity()・grayscale・saturate などは全て 1 画素の色の 1 次の写像（`Y2=Y3`、`Y3gray=Y3sat`） |
| S6 | 画面 | まとめて合成（層を括って演算子で重ねる） | `CpuRaster` の層・`BlendMode` | ✅ | 証拠: 層の opacity ≠ 子ごとの opacity（`S6group!=each`） |
| B1 | 規則 | 箱の幾何（寸法・余白・枠の幅・内側の余白） | `ConstraintSpace`・`LayoutFragment` | ✅ | 論証: 全ての書式文脈の入出力の単位。置換要素の内在の寸法もこれに割れる（`L8=B1`） |
| A1 | 規則 | 軸の分配（並べて残りを配る） | `BlockFlow`・`FlexFlow`・`GridTracks`・`TableColumns` の共通の部分 | ✅ | 論証: ブロック = 縦の flex（`L1=L3col`）、flex: 1 = 1fr（`L3=L4`）、固定の表 = 等分の grid（`L5fixed=L4`）で、4 つの書式文脈に共通する |
| A2 | 規則 | 伸縮と折り返し（flex の反復） | `FlexLines` | ✅ | 証拠: 折り返す flex ≠ grid の自動配置（`L3wrap!=L4`）。行の切れ目が測った寸法に依る |
| A3 | 規則 | トラックの大きさ決めと配置（grid） | `GridTracks`・`GridPlacement` | ✅ | 論証: 2 次元の配置と、内容に依るトラックの寸法の反復 |
| A4 | 規則 | 表の列幅（自動） | `TableColumns` | ✅ | 証拠: 自動の表 ≠ auto の grid（`L5auto!=L4`） |
| L6 | 規則 | 流れの外の配置（包含ブロック・アンカー） | `OutOfFlow`・`Anchors` | ✅ | 論証: 祖先（親とは限らない）の箱へ飛ぶ |
| L7 | 規則 | float の除外 | `Floats` | ✅ | 論証: 除外の領域が後ろの箱の行の幅を変える。位置がレイアウトの結果なので静的に書き換えられない |
| L9 | 規則 | 断片化（multicol。改ページは無い） | `Multicol`（列ごとの断片。M3c） | ✅ | 論証: 箱を途中で切って次の断片へ続ける。他の部品はどれも箱を割らない（1 つの箱に断片が複数） |
| T1 | 規則 | 字形の整形（書体・字送り） | `TextRun`・`text.font` | ✅ | 論証: 文字列 → 字形の列は書体のデータに依る |
| T2 | 規則 | 行分割（改行の機会） | `InlineLineBuilder` | ✅ | 論証: 切れ目が測った字の幅に依る（A2 と同じ理由で静的に書き換えられない） |
| T3 | 規則 | 双方向（bidi） | `InlineFlow` の向き | ✅ | 論証: Unicode の双方向のアルゴリズムで並びを入れ替える |
| G1 | 規則 | 箱の木の書き換え（要素・無名の箱・疑似要素・重なりの木） | `BoxTreeCompiler`・`PseudoBoxes`・`StackingKind` | ✅ | 論証: DOM → 箱の木の写像。無名の箱 = 明示の要素（`G2=G1`）、::before = 要素の文字（`G3=G1`）、z-index = 文書順の入れ替え（`Y7=G1order`） |
| G4 | 規則 | 文書順の畳み込み（カウンタ・引用符） | `Counters`・`Quotes` | ✅ | 論証: 前の全ての要素に依る値（`G3counter=G1` で、残るのは数える畳み込みだけ） |
| C1 | 規則 | 木の照合（型・クラス・ID・属性・位置・関係） | `SelectorMatcher` | ✅ | 論証: 照合の基本（:only-child = :first-child:last-child: `C1only=C1first*last`） |
| C3 | 規則 | 条件（メディア・コンテナ・対応） | `AtRuleProcessor` | ✅ | 論証: 環境（表示領域・コンテナの寸法）への問い |
| C4 | 規則 | カスケードの順（層・スコープ・詳細度） | `CascadeState` | ✅ | 論証: 宣言の並べ替え |
| V1 | 規則 | 数式 | `LengthResolver` | ✅ | 論証: 単位 = px の定数倍（`V3=V1`）、色の関数 = sRGB の値（`V2=V1`） |
| V4 | 規則 | 置換（`var()` など） | `CompiledDeclarations` | ✅ | 論証: 文字列の差し込み |
| M1 | 規則 | 補間（値を時間で動かす） | `SceneAnimations`・`AnimationTiming` | ✅ | 論証: 時刻の関数 |
| E1 | 規則 | 外の状態（ポインタ・フォーカス・スクロール量・再生の状態・時刻） | `InteractionState`・`ScrollState`・`Clock` | ✅ | 論証: 文書の外から来る入力。スクロール = 切り抜き＋ずらし＋この状態（`Y6=Y4*L6`） |
| I2 | 規則 | フォーカスの移動 | `UiFocus` | ✅ | 論証: 外の状態を書き換える状態機械 |
| I3 | 規則 | 文字の編集（キャレット・選択） | `TextEditing` | ✅ | 論証: 外の状態を書き換える状態機械 |

### 2.6 部品に割れた記号（前の版の「素数」）

| 記号 | 前の名前 | 部品 | 検証の組 | 備考 |
|---|---|---|---|---|
| D1 | 色の塗り | S1 S2 | `D1<D2` | 単色 = 1 色のグラデーション（色の源の特例） |
| D2 | 画像の塗り | S1 S2 | `D1<D2` | — |
| D3 | 線（枠線・輪郭線・飾り線） | S1 S2 | `D3=D1x4`・`D4ring=D4-D4` | 枠線 = 矩形の塗り、角丸の枠 = 外の塗り − 内の塗り（±1 の丸め） |
| D4 | 形（角丸・円・パス） | S1 | `CIRCLE=ROUNDED`・`Y4round=clip-path` | 形は被覆そのもの |
| D5 | ぼかし（影） | S1 S2 S4 | `D5=D1*Y3`・`drop-shadow=D1*Y3` | 仕様では塗り＋ぼかし。エンジンの影の専用の経路は角が濃い（最大 61 段。不具合） |
| D6 | グリフの列 | S1 S2 | —（論証のみ） | 字形の被覆 × 文字の色（`GlyphOp`） |
| D7 | 外部の画素 | S2 | `D7=D2` | 画像の要素 = 背景画像 |
| Y1 | 変形 | S3 | `Y1translate=L6` | — |
| Y2 | 合成（不透明度） | S5 S6 | `Y2=Y3`・`Y2=Y5` | opacity = filter: opacity() = 一様なマスク（±1） |
| Y3 | フィルタ | S4 S5 S6 | `Y3gray=Y3sat`・`drop-shadow=D1*Y3` | drop-shadow = ぼかし＋ずらし＋色＋合成 |
| Y4 | 切り抜き | S1 | `Y4=clip-path`・`Y4=Y5`・`Y4round=clip-path` | 切り抜き = 被覆を掛けること |
| Y5 | マスク | S1 S2 | `Y4=Y5`・`Y2=Y5` | マスク = 画像を被覆として掛けること |
| Y6 | スクロール | S1 S3 E1 | `Y6=Y4*L6` | スクロール = 切り抜き＋ずらし＋スクロール量 |
| Y7 | 重なりの順 | G1 | `Y7=G1order` | 重なりの順 = 重なりの木への書き換え |
| L1 | ブロックの流れ | A1 | `L1=L3col`・`L1!=L3col+margin`・`L1=L3col+collapse` | 余白の相殺は宣言の書き換え（ロジック）で済む |
| L2 | 行 | A1 T2 | —（論証のみ） | 行の箱を積む（A1）＋行分割（T2） |
| L3 | flex | A1 A2 | `L3=L4`・`L3wrap!=L4` | — |
| L4 | grid | A1 A3 | `L3=L4` | — |
| L5 | 表 | A1 A4 | `L5fixed=L4`・`L5auto!=L4` | — |
| L8 | 置換要素の内在の寸法 | B1 | `L8=B1` | 内在の寸法 = 箱の寸法＋aspect-ratio |
| G2 | 無名の箱 | G1 | `G2=G1` | — |
| G3 | 生成内容 | G1 G4 | `G3=G1`・`G3counter=G1` | — |
| C2 | 状態 | C1 E1 | —（論証のみ） | 状態 = 外の状態を属性のように照合する |
| V2 | 色空間 | V1 | `V2=V1` | — |
| V3 | 長さの基準 | V1 E1 | `V3=V1` | 単位 = 基準の量（表示領域・書体の寸法）× 数 |
| I1 | ヒットテスト | S1 S3 G1 | —（論証のみ） | ヒットテスト = 描く順の逆に、逆の姿勢で点を戻して被覆を問う（`SceneHitTest.toLayerSpace`） |

### 2.7 宣言の書き換えの検証の組

| 組 | 主張 | 結果 | 族 |
|---|---|---|---|
| `D1<D2` | 単色の塗り = 1 色のグラデーションの塗り | 割れる | 3 |
| `D3=D1x4` | 実線の枠線 = 4 つの矩形の塗り | 割れる | 3 |
| `D4ring=D4-D4` | 角丸の枠線 = 外の角丸の塗り − 内の角丸の塗り | 割れる | 3 |
| `CIRCLE=ROUNDED` | 円の枠線（50%）= 角丸の枠線（半径を px で） | 割れる | 3 |
| `D5=D1*Y3` | 箱の影 = 箱の塗り＋ぼかしのフィルタ（影の専用の経路は角が濃い） | 仕様では割れる。エンジンの専用の経路がずれる（不具合） | 3 |
| `drop-shadow=D1*Y3` | drop-shadow()（3 つ目は標準偏差）= 塗り＋ぼかしのフィルタ | 割れる | 3 |
| `D5spread=D4ring` | ぼかしの無い広がりの影 = 枠線（影は枠線ボックスの外だけ。透明な箱の内側には描かない） | 割れる | 3 |
| `D7=D2` | 画像の要素 = 背景画像の塗り | 割れる | 3 |
| `Y2=Y3` | opacity = filter: opacity() | 割れる | 3 |
| `S6group!=each` | まとめて合成（層の opacity）≠ 子ごとの opacity（重なりで違う） | 割れない（部品か余りの証拠） | 1 |
| `Y2=Y5` | opacity = 一様なマスク | 割れる | 3 |
| `Y4=clip-path` | overflow: hidden = clip-path: inset(0) | 割れる | 3 |
| `Y4=Y5` | overflow: hidden = 不透明な一様なマスク | 割れる | 3 |
| `Y4round=clip-path` | 角丸の切り抜き = clip-path: inset(0 round r) | 割れる | 3 |
| `Y3gray=Y3sat` | grayscale(1) = saturate(0)（どちらも色の行列） | 割れる | 1 |
| `Y1translate=L6` | translate() = 相対配置のずらし | 割れる | 3 |
| `Y6=Y4*L6` | スクロール = 切り抜き＋中身のずらし（ずれの量はスクロールの状態） | 割れる | 3 |
| `Y7=G1order` | z-index による重なりの順 = 文書順の入れ替え | 割れる | 1 |
| `L1=L3col` | ブロックの流れ = 縦向きの flex（余白なし） | 割れる | 3 |
| `L1!=L3col+margin` | ブロックの流れ ≠ 縦向きの flex（余白の相殺がある） | 割れない（部品か余りの証拠） | 1 |
| `L1=L3col+collapse` | ブロックの流れ = 縦向きの flex＋余白の相殺を宣言で済ませる書き換え | 割れる | 3 |
| `L3=L4` | flex: 1 の並び = 1fr の列 | 割れる | 3 |
| `L3wrap!=L4` | 折り返す flex ≠ grid の自動配置（行の切れ目がレイアウトの結果に依る） | 割れない（部品か余りの証拠） | 3 |
| `L5fixed=L4` | 固定の表 = 等分の grid | 割れる | 3 |
| `L5auto!=L4` | 自動の表 ≠ auto の grid（列幅の配り方が違う） | 割れない（部品か余りの証拠） | 3 |
| `L8=B1` | 置換要素の内在の寸法 = 箱の寸法＋aspect-ratio | 割れる | 3 |
| `G2=G1` | 無名の箱 = 明示の要素で包む | 割れる | 3 |
| `G3=G1` | ::before の文字列 = 要素の文字 | 割れる | 3 |
| `G3counter=G1` | カウンタ = 文書順に数えた番号の文字（数える畳み込みが残る） | 割れる | 2 |
| `C1only=C1first*last` | :only-child = :first-child:last-child | 割れる | 2 |
| `V3=V1` | 単位 = px の定数倍（in・vw・em） | 割れる | 3 |
| `V2=V1` | 色の関数 = sRGB の値 | 割れる | 3 |
| `logical=physical` | 論理プロパティ = 物理プロパティ（横書き・左から右） | 割れる | 3 |
| `b=span` | `<b>` = font-weight: bold の span（UA スタイルだけ） | 割れる | 3 |
| `span-name-residue` | 語の続き（capitalize）は要素の名前に依らない（span と strong。名前を見る余りで違う） | 仕様では割れる。エンジンの専用の経路がずれる（不具合） | 1 |
| `PROGRESS=D1*D4` | `<progress>` = 角丸の塗り 2 枚 | 割れる | 3 |
| `BUTTON=NODE` | `<button>` = UA スタイルの箱と文字 | 割れる | 2 |

**エンジンがずれる組**（直す候補。直したら `DeclarationRewriteTest` の期待を REDUCES へ移し、`regression-catalog.txt` に 1 行足す）:

- `D5=D1*Y3`: `box-shadow` を専用の式（角丸の距離場の外側を 1 次元の誤差関数でぼかす）で描くので、角が仕様（2 次元のガウスの畳み込み。`filter: blur()` と `drop-shadow()` は一致する）より濃い。白い地で最大 61 段（角から 1px 外で、仕様の α 59 に対して 120）。辺の上は一致する。
- `span-name-residue`: `text-transform: capitalize` の語の続きを、前の兄弟の文字と「語の中の書式の要素」の名前（`a`・`b`・`i`・`em`・`span`。`ElementTraits.isWordInlineFormatting`）で決めるので、`foo<strong>bar</strong>` の `bar` を新しい語として大文字にする（仕様は要素の境で語を切らない）。

### 2.8 新しい部品が要るもの

| 記号 | 新しい部品 | それが要るもの |
|---|---|---|
| N1 | ルビの書式文脈 | `ruby`・`rt`・`ruby-*` |
| N2 | MathML の書式文脈 | `math`・`math-*` |
| N3 | 3D の平面の並べ替え | `transform-style: preserve-3d`・`backface-visibility` |
| N4 | 影の木（shadow DOM） | `:host`・`::part()`・`::slotted()`・`slot` 属性・`shadowrootmode` |
| N5 | 入れ子の文書 | `iframe` の中身・`embed`・`object` |
| N6 | 頭文字の書式 | `initial-letter`・`::first-letter` の描画 |

### 2.9 段（部品でどこまで割れるか）

| 段 | 意味 | 足すときの費用 |
|---|---|---|
| 合成 | 他の機能の組み合わせだけで書ける（ショートハンド・別名・単位・UA スタイルの要素・提示属性） | 書き換えの規則を足すだけ |
| 素 | 1 つの部品の引数 | その部品に値を 1 つ足すだけ |
| 積 | 2 つ以上の部品の組み合わせ（§2.10 の相互作用の道を通る） | 道が既にあれば値を足すだけ |
| 余り | 割り切れない余りが残る（エンジンが要素やプロパティの名前で特別扱いするコード） | 余りを部品の組み合わせへ割り直す仕事が要る |
| 新部品 | 今の部品では表せない | 部品（書式文脈・描画の命令・層）を新しく足す |

素・積は §2.6 で記号を部品へ展開した数で決める。合成・素・積は「割り切れる」、余りは「割り切れるはずなのに割り切っていない」、新部品は「今の部品では割り切れない」。未対応の機能にも段を付ける（足すときの見込み）。

### 2.10 相互作用の種類（部品どうしを掛け合わせる道）

| 記号 | 種類 | 何に効くか | このエンジンでの道 | 費用の段 |
|---|---|---|---|---|
| 糖 | 書き換え | 他のプロパティの値になるだけ | `ShorthandExpanders`・`LogicalProperties` | A |
| 描 | 描画の値 | その箱の描画の原子の引数 | `SceneLayer.values()` → `DrawOps` | A |
| 字 | 文字の原子の引数 | 字形の整形と行分割。継承で子孫へ流れる | `InlineFlow`・`TextRun` | A |
| 寸 | 箱の寸法 | 親→子の制約と子→親の結果で伝わる | `ConstraintSpace`・`LayoutFragment` | A |
| 並 | 並べ方 | 書式文脈の中で兄弟を畳む・複数パスで解く | `BlockFlow`・`FlexFlow`・`GridTracks`・`TableFlow` | A |
| 生 | 箱の生成 | 要素を箱へ分解する規則 | `BoxTreeCompiler` | B |
| 時 | 時間 | フレームごとの入力 | `SceneAnimations` | B |
| 外 | 画面の外 | ヒットテスト・入力・ホスト | `SceneHitTest`・`InputRouter` | B |
| 親 | 描画の親を作る | 重なり・変形・効果・切り抜き・スクロールの親 | `SceneLayer` | C |
| 飛 | 木を飛び越える | 親でない箱に効く | `Floats`・`OutOfFlow`・`Anchors`・コンテナクエリ | C |
| 横 | 全体を横断 | 全ての書式文脈の係数 | 全アルゴリズム | C |

副の欄の **輪** は複数パスで決まる（自分の寸法と中身が往復する）こと。費用の段 A は既存の道に値を足すだけ、B は 1 つの段に閉じる、C は相互作用の種類そのものを増やし、`ConstraintSpace` の欄・`SceneLayer` の層・記憶の鍵（計画書 §2.3）に手が入る。

### 2.11 描画の語彙の点検（`ElementType`、19 種）

描画の命令の種類は全て §2.1 の画素の単位（塗り・字形）に割れる。うち 10 種（52%）はフォーム部品とリンクの命令で、エンジンが名前で選んで専用の手順で描く（余り。§4 の余りの正体）。その手順の中身も角丸の塗り（`fillRoundRect`・`fillRect`）を並べるだけで（`ItemRaster.drawProgress`・`drawRange`・`drawToggle`）、`<progress>` と `<button>` はUA スタイルの箱で画素まで一致した。余りは画素の上では割れていて、残っているのはコードの上の分け方だけ。

| 種類 | 部品 | 描くときの単位 | 余りか | 検証の組 |
|---|---|---|---|---|
| `NODE` | S1 S2 S4（D1 D2 D3 D5） | FILL・GRADIENT・FILL・FILL（辺ごと）・FILL（影） | — | —（論証のみ） |
| `RECT` | S1 S2（D1） | FILL | — | `D1<D2` |
| `TEXT` | S1 S2（D6） | GLYPH | — | —（論証のみ） |
| `IMAGE` | S2（D7） | FILL_SHADED（画像の標本化） | — | `D7=D2` |
| `VIDEO` | S2（D7） | FILL_SHADED（画像の標本化） | — | —（論証のみ） |
| `CANVAS` | S2（D7） | FILL_SHADED（画像の標本化） | — | —（論証のみ） |
| `SCENE` | S2（D7） | FILL_SHADED（画像の標本化） | — | —（論証のみ） |
| `CIRCLE_BORDER` | S1 S2（D3 D4） | FILL（辺ごと）・FILL_SHADED（角） | — | `CIRCLE=ROUNDED` |
| `ROUNDED_BORDER` | S1 S2（D3 D4） | FILL（辺ごと）・FILL_SHADED（角） | — | `D4ring=D4-D4` |
| `TEXTAREA` | S1 S2 S3 E1 I3（D1 D3 D6 Y6 I3） | FILL・FILL（辺ごと）・GLYPH・範囲のずらし | 余り | —（論証のみ） |
| `SELECT` | S1 S2（D1 D3 D4 D6） | FILL・FILL（辺ごと）・FILL_SHADED（角）・GLYPH | 余り | —（論証のみ） |
| `INPUT` | S1 S2 I3（D1 D3 D6 I3） | FILL・FILL（辺ごと）・GLYPH | 余り | —（論証のみ） |
| `RANGE` | S1 S2（D1 D4） | FILL・FILL_SHADED（角） | 余り | —（論証のみ） |
| `PROGRESS` | S1 S2（D1 D4） | FILL・FILL_SHADED（角） | 余り | `PROGRESS=D1*D4` |
| `TOGGLE` | S1 S2（D1 D4） | FILL・FILL_SHADED（角） | 余り | —（論証のみ） |
| `CHECKBOX` | S1 S2（D1 D3 D4） | FILL・FILL（辺ごと）・FILL_SHADED（角） | 余り | —（論証のみ） |
| `RADIO` | S1 S2（D3 D4） | FILL（辺ごと）・FILL_SHADED（角） | 余り | —（論証のみ） |
| `BUTTON` | S1 S2（D1 D3 D6） | FILL・FILL（辺ごと）・GLYPH | 余り | `BUTTON=NODE` |
| `A` | S1 S2 S3 G1（D6 I1） | GLYPH | 余り | —（論証のみ） |

## 3. CSS

### 3.1 登録済みのロングハンド（234 件）

`PropertyRegistry` の全ロングハンド。**種類**は §2.10 の相互作用、**部品**は §2.5 の部品（括弧の中は §2.6 の記号）、**段**は §2.9、**描くときの単位**は §2.1 の素因数（式は §2.2）。**無効化**は `PropertyRegistry.Invalidation`。状態: ✅ 効く／✖ 登録のみ（読み手が無い）／⏸ G3 一時的に無い（計画書 §3.2 の穴。今は無い）。

#### 糖（36 件、うち効くもの 36 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `inline-size` `min-inline-size` `max-inline-size` `block-size` `min-block-size` `max-block-size` `contain-intrinsic-inline-size` `contain-intrinsic-block-size` | 寸 | B1 | px の矩形 | 素 | LAYOUT | ✅ | 書字方向で幅・高さへ写す（`LogicalProperties`） |
| `margin-inline-start` `margin-inline-end` `margin-block-start` `margin-block-end` `padding-inline-start` `padding-inline-end` `padding-block-start` `padding-block-end` `inset-inline-start` `inset-inline-end` `inset-block-start` `inset-block-end` | 寸 | B1 | px の矩形 | 素 | LAYOUT | ✅ | 書字方向で辺へ写す（`LogicalProperties`） |
| `border-inline-start-width` `border-inline-start-style` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-inline-start-color` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | PAINT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-inline-end-width` `border-inline-end-style` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-inline-end-color` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | PAINT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-block-start-width` `border-block-start-style` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-block-start-color` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | PAINT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-block-end-width` `border-block-end-style` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-block-end-color` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | PAINT | ✅ | 書字方向で辺の枠線へ写す（`LogicalProperties`） |
| `border-start-start-radius` `border-start-end-radius` `border-end-start-radius` `border-end-end-radius` | 描 | S1（D4） | FILL_SHADED（角） | 素 | PAINT | ✅ | 書字方向で角へ写す（`LogicalProperties`） |

#### 描（37 件、うち効くもの 34 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `column-rule-color` | — | S1 S2 L9（L9 D3） | px の矩形・FILL（辺ごと） | 積 | PAINT | ✅ | multicol の列の間の線 |
| `color` | — | S1 S2（D1 D6） | FILL・GLYPH | 積 | PAINT | ✅ | `currentcolor` で他の描画の値にも効く |
| `accent-color` | — | S1 S2（D1） | FILL | 余り | PAINT | ✅ | 部品（`ControlPainter`）だけが読む |
| `visibility` | 並 | S1 S2 A1 A2 A4（D1 L3 L5） | FILL・px の矩形 | 積 | PAINT | ✅ | `collapse` は表の行・列と flex の項目を畳む |
| `empty-cells` | — | S1 S2 A1 A4（L5 D1） | px の矩形・FILL | 積 | PAINT | ✅ | — |
| `border-top-color` `border-right-color` `border-bottom-color` `border-left-color` | — | S1 S2（D3） | FILL（辺ごと） | 積 | PAINT | ✅ | — |
| `border-top-left-radius` `border-top-right-radius` `border-bottom-right-radius` `border-bottom-left-radius` | 親 | S1（D4 Y4） | FILL_SHADED（角）・CLIP | 素 | PAINT | ✅ | `overflow` の切り抜きの形にもなる |
| `outline-color` `outline-style` `outline-width` `outline-offset` | — | S1 S2（D3） | FILL（辺ごと） | 積 | PAINT | ✅ | — |
| `background-color` | — | S1 S2（D1） | FILL | 積 | PAINT | ✅ | — |
| `background-image` `background-position` `background-size` `background-repeat` `background-clip` `background-origin` | — | S1 S2（D2） | GRADIENT・FILL | 積 | PAINT | ✅ | — |
| `background-attachment` | 親 | S1 S2 S3 E1（D2 Y6） | GRADIENT・FILL・範囲のずらし | 積 | PAINT | ✖ | `fixed`/`local` はスクロールの親を変える |
| `box-shadow` | — | S1 S2 S4（D5 D4） | FILL（影）・FILL_SHADED（角） | 積 | PAINT | ✅ | — |
| `text-shadow` | — | S1 S2 S4（D5 D6） | FILL（影）・GLYPH | 積 | PAINT | ✅ | — |
| `text-decoration` | — | S1 S2（D3 D6） | FILL（辺ごと）・GLYPH | 積 | PAINT | ✅ | — |
| `-webkit-text-stroke-width` `-webkit-text-stroke-color` | — | S1 S2（D6 D3） | GLYPH・FILL（辺ごと） | 積 | PAINT | ✅ | — |
| `border-image-source` `border-image-slice` `border-image-width` | — | S1 S2（D2 D3） | GRADIENT・FILL・FILL（辺ごと） | 積 | PAINT | ✅ | — |
| `border-image-outset` `border-image-repeat` | — | S1 S2（D2 D3） | GRADIENT・FILL・FILL（辺ごと） | 積 | PAINT | ✖ | — |
| `object-fit` | — | S2 B1（D7 L8） | FILL_SHADED（画像の標本化）・px の矩形 | 積 | LAYOUT | ✅ | 置換要素の中身の置き方 |
| `object-position` | — | S2（D7） | FILL_SHADED（画像の標本化） | 素 | PAINT | ✅ | — |

#### 字（24 件、うち効くもの 23 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `font-family` `font-size` `font-weight` `font-style` | — | T1 | GLYPH・px の矩形 | 素 | LAYOUT | ✅ | — |
| `font-variant` | — | T1 | GLYPH・px の矩形 | 素 | LAYOUT | ✖ | — |
| `font-kerning` | — | T1 | GLYPH・px の矩形 | 素 | LAYOUT | ✅ | — |
| `line-height` | 寸 | A1 T1 T2（T1 L2） | GLYPH・px の矩形・px の矩形 | 積 | LAYOUT | ✅ | 行の箱の高さになる |
| `letter-spacing` `word-spacing` `text-transform` `tab-size` | — | T1 | GLYPH・px の矩形 | 素 | LAYOUT | ✅ | — |
| `white-space` `word-break` `overflow-wrap` `text-wrap` `text-wrap-style` | — | T2 | px の矩形 | 素 | LAYOUT | ✅ | — |
| `hyphens` `hyphenate-character` | — | T2 | px の矩形 | 素 | LAYOUT | ✅ | `&shy;` の後ろで割り、行の末にハイフンを描く（M8-6 ②。`auto` は辞書を持たず `manual` と同じ） |
| `text-indent` `text-align` `text-align-last` `text-justify` | — | A1 T2（L2） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `text-overflow` | 描 | S1 S2 A1 T2（L2 D6） | px の矩形・GLYPH | 積 | LAYOUT | ✅ | 行の末尾の省略記号 |
| `unicode-bidi` | — | T3 | px の矩形 | 素 | LAYOUT | ✅ | 段落の書式文字にして IFC 全体の行レベルの Bidi が並べ替える（M8-6 ①。`InlineBidi`・`BidiLine`。分離は埋め込みで近似。`all` は書き換えない） |

#### 寸（27 件、うち効くもの 27 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `width` `height` `min-width` `min-height` `max-width` `max-height` `box-sizing` | — | B1 | px の矩形 | 素 | LAYOUT | ✅ | — |
| `aspect-ratio` | 輪 | B1（B1 L8） | px の矩形 | 素 | LAYOUT | ✅ | 内在の寸法と往復する |
| `margin-top` `margin-bottom` | 並 | B1 A1（B1 L1） | px の矩形 | 積 | LAYOUT | ✅ | ブロックの流れで相殺する |
| `margin-left` `margin-right` | — | B1 | px の矩形 | 素 | LAYOUT | ✅ | `auto` は残りの幅を配る |
| `padding-top` `padding-right` `padding-bottom` `padding-left` `border-top-width` `border-right-width` `border-bottom-width` `border-left-width` | — | B1 | px の矩形 | 素 | LAYOUT | ✅ | — |
| `border-top-style` `border-right-style` `border-bottom-style` `border-left-style` | 描 | S1 S2 B1（B1 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | `none`/`hidden` は幅を 0 にする |
| `scrollbar-width` | 輪 | S1 S3 B1 E1（B1 Y6） | px の矩形・範囲のずらし | 積 | LAYOUT | ✅ | スクロールバーの出現で使える幅が減る |
| `contain-intrinsic-width` `contain-intrinsic-height` | — | B1 | px の矩形 | 素 | LAYOUT | ✅ | — |

#### 並（39 件、うち効くもの 39 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `flex-direction` `flex-wrap` `flex-grow` `flex-shrink` `flex-basis` | 輪 | A1 A2（L3） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `order` | — | A1 A2 A3（L3 L4） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `justify-content` `align-content` `justify-items` `align-items` `justify-self` `align-self` | — | A1 A2 A3 L6（L1 L3 L4 L6） | px の矩形 | 積 | LAYOUT | ✅ | 揃えは書式文脈ごとに意味が違う |
| `row-gap` `column-gap` | — | A1 A2 A3（L3 L4） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `grid-template-columns` `grid-template-rows` `grid-template-areas` `grid-auto-columns` `grid-auto-rows` | 輪 | A1 A3（L4） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `grid-auto-flow` `grid-column-start` `grid-column-end` `grid-row-start` `grid-row-end` `grid-column` `grid-row` `grid-area` | — | A1 A3（L4） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `table-layout` `border-spacing` `caption-side` | 輪 | A1 A4（L5） | px の矩形 | 積 | LAYOUT | ✅ | — |
| `border-collapse` | 輪 | S1 S2 A1 A4（L5 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | 隣のセルと枠線を重ねる |
| `vertical-align` | — | A1 A4 T2（L2 L5） | px の矩形 | 積 | LAYOUT | ✅ | 行の箱の中・表のセルの中の縦位置 |
| `column-count` `column-width` `column-fill` `column-span` | 輪 | L9 | px の矩形 | 素 | LAYOUT | ✅ | multicol |
| `column-rule-style` `column-rule-width` | 描 | S1 S2 L9（L9 D3） | px の矩形・FILL（辺ごと） | 積 | LAYOUT | ✅ | multicol の列の間の線 |
| `break-inside` | — | L9 | px の矩形 | 素 | LAYOUT | ✅ | 断片化 |

#### 生（11 件、うち効くもの 11 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `display` | 並 | A1 A2 A3 A4 T2 G1（G1 G2 L1 L2 L3 L4 L5） | px の矩形 | 積 | LAYOUT | ✅ | 箱の種類と書式文脈を選ぶ。`ruby`・`math` の値は無い（N1・N2） |
| `content` | — | G1 G4（G3） | px の矩形 | 積 | LAYOUT | ✅ | 疑似要素の中身 |
| `quotes` | 並 | G1 G4（G3） | px の矩形 | 積 | LAYOUT | ✅ | 引用符の深さを文書順に畳む |
| `counter-reset` `counter-increment` `counter-set` | 並 | G1 G4（G3） | px の矩形 | 積 | LAYOUT | ✅ | カウンタを文書順に畳む |
| `list-style-type` `list-style-image` | — | G1 G4（G2 G3） | px の矩形 | 積 | LAYOUT | ✅ | マーカーの箱 |
| `list-style-position` | 並 | A1 T2 G1（G2 L2） | px の矩形 | 積 | LAYOUT | ✅ | `inside` は行の中、`outside` は行の外 |
| `appearance` | — | G1 | px の矩形 | 余り | LAYOUT | ✅ | 部品の特例の入り切り |
| `src` | — | S2 B1（D7 L8） | FILL_SHADED（画像の標本化）・px の矩形 | 積 | LAYOUT | ✅ | ホスト登録の置換要素の中身（標準外） |

#### 時（13 件、うち効くもの 13 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `transition-property` `transition-duration` `transition-delay` `transition-timing-function` `animation-name` `animation-duration` `animation-delay` `animation-timing-function` `animation-iteration-count` `animation-direction` `animation-fill-mode` `animation-play-state` | — | M1 | 画素なし（値を決めるだけ） | 素 | PAINT | ✅ | — |
| `scroll-behavior` | 外 | S1 S3 M1 E1（Y6 M1） | 範囲のずらし | 積 | PAINT | ✅ | — |

#### 外（4 件、うち効くもの 4 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `cursor` | — | S1 S3 G1（I1） | 画素なし（値を決めるだけ） | 積 | PAINT | ✅ | ホストへ渡すポインタの形 |
| `pointer-events` | — | S1 S3 G1（I1） | 画素なし（値を決めるだけ） | 積 | PAINT | ✅ | — |
| `app-region` | — | S1 S3 G1（I1） | 画素なし（値を決めるだけ） | 積 | PAINT | ✅ | 窓のホストへ渡す掴んで動かす領域 |
| `user-select` | — | I3 | 画素なし（値を決めるだけ） | 素 | PAINT | ✅ | — |

#### 親（24 件、うち効くもの 23 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `z-index` | — | G1（Y7） | 順序だけ | 素 | PAINT | ✅ | 重なりの親（スタッキング文脈） |
| `overflow-x` `overflow-y` | 並 | S1 S3 A1 E1（Y4 Y6 L1） | CLIP・範囲のずらし・px の矩形 | 積 | LAYOUT | ✅ | 切り抜き・スクロールの親。BFC を作る |
| `opacity` | — | S5 S6（Y2） | LAYER（子があるとき） | 積 | PAINT | ✅ | — |
| `filter` | — | S4 S5 S6（Y3） | LAYER・FILTER | 積 | PAINT | ✅ | — |
| `mix-blend-mode` | — | S5 S6（Y2） | LAYER（子があるとき） | 積 | PAINT | ✅ | — |
| `isolation` | — | S5 S6 G1（Y2 Y7） | LAYER（子があるとき）・順序だけ | 積 | PAINT | ✅ | — |
| `backdrop-filter` | — | S4 S5 S6（Y3 Y2） | LAYER・FILTER・LAYER（子があるとき） | 積 | PAINT | ✅ | — |
| `clip-path` | — | S1（Y4 D4） | CLIP・FILL_SHADED（角） | 素 | PAINT | ✅ | — |
| `mask-image` `mask-position` `mask-size` `mask-repeat` `mask-origin` `mask-clip` `mask-mode` | — | S1 S2（Y5 D2） | LAYER・MASK・GRADIENT・FILL | 積 | PAINT | ✅ | — |
| `mask-composite` | — | S1 S2（Y5 D2） | LAYER・MASK・GRADIENT・FILL | 積 | PAINT | ✖ | — |
| `transform` `transform-origin` | 飛 | S3 L6（Y1 L6） | FILL_SHADED（回転）・px の矩形 | 積 | PAINT | ✅ | absolute・fixed の包含ブロックにもなる |
| `rotate` `translate` `scale` `perspective` | 飛 | S3 L6（Y1 L6） | FILL_SHADED（回転）・px の矩形 | 積 | LAYOUT | ✅ | absolute・fixed の包含ブロックにもなる |
| `will-change` | — | S5 S6 G1（Y2 Y7） | LAYER（子があるとき）・順序だけ | 積 | LAYOUT | ✅ | 保つ層の手がかり（重ねの文脈を作る値は作る） |

#### 飛（14 件、うち効くもの 14 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `position` | 親 | S1 S3 L6 G1 E1（L6 Y6 Y7） | px の矩形・範囲のずらし・順序だけ | 積 | LAYOUT | ✅ | absolute/fixed は包含ブロックへ、sticky はスクロールの親に効く |
| `top` `right` `bottom` `left` | — | L6 | px の矩形 | 素 | LAYOUT | ✅ | — |
| `float` `clear` | 並 | L7 | px の矩形 | 素 | LAYOUT | ✅ | 同じ BFC の後ろの箱（いとこを含む）に効く |
| `anchor-name` `position-anchor` `position-area` `position-try-fallbacks` `position-try-order` | — | L6 | px の矩形 | 素 | LAYOUT | ✅ | 任意の箱どうし |
| `container-type` `container-name` | 横 | B1 C3（C3 B1） | px の矩形 | 積 | LAYOUT | ✅ | 子孫のスタイルが祖先の寸法に依る |

#### 横（5 件、うち効くもの 5 件）

| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |
|---|---|---|---|---|---|---|---|
| `writing-mode` | 字 | A1 A2 A3 A4 T1 T2（L1 L2 L3 L4 L5 T1） | px の矩形・GLYPH・px の矩形 | 積 | LAYOUT | ✅ | 全ての書式文脈を書字方向の論理の軸で組み、出口で物理へ写す（M8-2） |
| `text-orientation` | 字 | T1 | GLYPH・px の矩形 | 素 | LAYOUT | ✅ | 縦書きの字の向き |
| `direction` | 字 | A1 A2 A3 T2 T3（T3 L2 L3 L4） | px の矩形 | 積 | LAYOUT | ✅ | 行の向き・揃え・`left`/`right` の意味 |
| `contain` | — | S1 B1 L6 G1（B1 L6 Y4 Y7） | px の矩形・CLIP・順序だけ | 積 | LAYOUT | ✅ | 相互作用の道を切る（size は子→親、layout は木を飛ぶ道、paint は親を作る） |
| `content-visibility` | — | S1 G1（G1 Y4） | px の矩形・CLIP | 積 | LAYOUT | ✅ | 中身を測らない・描かない |

### 3.2 ショートハンド・別名（69 件。段はすべて合成、種類はすべて糖）

| ショートハンド・別名 | 展開先 | 状態 |
|---|---|---|
| `inset` | `top`, `right`, `bottom`, `left` | ✅ |
| `margin` | `margin-top`, `margin-right`, `margin-bottom`, `margin-left` | ✅ |
| `padding` | `padding-top`, `padding-right`, `padding-bottom`, `padding-left` | ✅ |
| `border-top` | `border-top-width`, `border-top-style`, `border-top-color` | ✅ |
| `border-right` | `border-right-width`, `border-right-style`, `border-right-color` | ✅ |
| `border-bottom` | `border-bottom-width`, `border-bottom-style`, `border-bottom-color` | ✅ |
| `border-left` | `border-left-width`, `border-left-style`, `border-left-color` | ✅ |
| `border-width` | `border-top-width`, `border-right-width`, `border-bottom-width`, `border-left-width` | ✅ |
| `border-style` | `border-top-style`, `border-right-style`, `border-bottom-style`, `border-left-style` | ✅ |
| `border-color` | `border-top-color`, `border-right-color`, `border-bottom-color`, `border-left-color` | ✅ |
| `border` | `border-top`, `border-right`, `border-bottom`, `border-left`, `border-width`, `border-style`, `border-color` | ✅ |
| `border-radius` | `border-top-left-radius`, `border-top-right-radius`, `border-bottom-right-radius`, `border-bottom-left-radius` | ✅ |
| `outline` | `outline-width`, `outline-style`, `outline-color` | ✅ |
| `overflow` | `overflow-x`, `overflow-y` | ✅ |
| `flex-flow` | `flex-direction`, `flex-wrap` | ✅ |
| `flex` | `flex-grow`, `flex-shrink`, `flex-basis` | ✅ |
| `place-content` | `align-content`, `justify-content` | ✅ |
| `place-items` | `align-items`, `justify-items` | ✅ |
| `place-self` | `align-self`, `justify-self` | ✅ |
| `gap` | `row-gap`, `column-gap` | ✅ |
| `grid-gap` | `row-gap`, `column-gap` | ✅ |
| `grid-row-gap` | `row-gap` | ✅ |
| `grid-column-gap` | `column-gap` | ✅ |
| `columns` | `column-width`, `column-count` | ✅ |
| `column-rule` | `column-rule-width`, `column-rule-style`, `column-rule-color` | ✅ |
| `grid-template` | `grid-template-rows`, `grid-template-columns`, `grid-template-areas` | ✅ |
| `grid` | `grid-template-rows`, `grid-template-columns`, `grid-template-areas`, `grid-auto-rows`, `grid-auto-columns`, `grid-auto-flow` | ✅ |
| `list-style` | `list-style-type`, `list-style-position`, `list-style-image` | ✅ |
| `font` | `font-style`, `font-variant`, `font-weight`, `font-size`, `line-height`, `font-family` | 一部 ✖ |
| `-webkit-appearance` | `appearance` | ✅ |
| `-webkit-text-stroke` | `-webkit-text-stroke-width`, `-webkit-text-stroke-color` | ✅ |
| `contain-intrinsic-size` | `contain-intrinsic-width`, `contain-intrinsic-height` | ✅ |
| `position-try` | `position-try-order`, `position-try-fallbacks` | ✅ |
| `container` | `container-name`, `container-type` | ✅ |
| `background` | `background-color`, `background-image`, `background-position`, `background-size`, `background-repeat`, `background-clip`, `background-origin`, `background-attachment` | 一部 ✖ |
| `border-image` | `border-image-source`, `border-image-slice`, `border-image-width`, `border-image-outset`, `border-image-repeat` | 一部 ✖ |
| `-webkit-border-image` | `border-image-source`, `border-image-slice`, `border-image-width`, `border-image-outset`, `border-image-repeat` | 一部 ✖ |
| `mask` | `mask-image`, `mask-position`, `mask-size`, `mask-repeat`, `mask-origin`, `mask-clip` | ✅ |
| `-webkit-background-clip` | `background-clip` | ✅ |
| `-webkit-clip-path` | `clip-path` | ✅ |
| `-webkit-backdrop-filter` | `backdrop-filter` | ✅ |
| `-webkit-mask` | `mask-image`, `mask-position`, `mask-size`, `mask-repeat`, `mask-origin`, `mask-clip` | ✅ |
| `-webkit-mask-image` | `mask-image` | ✅ |
| `-webkit-mask-position` | `mask-position` | ✅ |
| `-webkit-mask-size` | `mask-size` | ✅ |
| `-webkit-mask-repeat` | `mask-repeat` | ✅ |
| `-webkit-mask-origin` | `mask-origin` | ✅ |
| `-webkit-mask-clip` | `mask-clip` | ✅ |
| `-webkit-app-region` | `app-region` | ✅ |
| `transition` | `transition-property`, `transition-duration`, `transition-delay`, `transition-timing-function` | ✅ |
| `animation` | `animation-name`, `animation-duration`, `animation-delay`, `animation-timing-function`, `animation-iteration-count`, `animation-direction`, `animation-fill-mode`, `animation-play-state` | ✅ |
| `margin-inline` | `margin-inline-start`, `margin-inline-end` | ✅ |
| `margin-block` | `margin-block-start`, `margin-block-end` | ✅ |
| `padding-inline` | `padding-inline-start`, `padding-inline-end` | ✅ |
| `padding-block` | `padding-block-start`, `padding-block-end` | ✅ |
| `inset-inline` | `inset-inline-start`, `inset-inline-end` | ✅ |
| `inset-block` | `inset-block-start`, `inset-block-end` | ✅ |
| `border-inline-start` | `border-inline-start-width`, `border-inline-start-style`, `border-inline-start-color` | ✅ |
| `border-inline-end` | `border-inline-end-width`, `border-inline-end-style`, `border-inline-end-color` | ✅ |
| `border-inline-width` | `border-inline-start-width`, `border-inline-end-width` | ✅ |
| `border-inline-style` | `border-inline-start-style`, `border-inline-end-style` | ✅ |
| `border-inline-color` | `border-inline-start-color`, `border-inline-end-color` | ✅ |
| `border-inline` | `border-inline-start`, `border-inline-end` | ✅ |
| `border-block-start` | `border-block-start-width`, `border-block-start-style`, `border-block-start-color` | ✅ |
| `border-block-end` | `border-block-end-width`, `border-block-end-style`, `border-block-end-color` | ✅ |
| `border-block-width` | `border-block-start-width`, `border-block-end-width` | ✅ |
| `border-block-style` | `border-block-start-style`, `border-block-end-style` | ✅ |
| `border-block-color` | `border-block-start-color`, `border-block-end-color` | ✅ |
| `border-block` | `border-block-start`, `border-block-end` | ✅ |

### 3.3 未登録の標準プロパティ（217 件、仕様の群ごと）

`PropertyRegistry` に無いもの（論理プロパティは M7-3a で登録した。`overflow-inline` などの残りの論理プロパティは写さないので ✖）。SVG の提示属性は SVG の描画器の中でだけ効く（部分）。種類・部品・段は、足すときに通る道の見込み。

| 仕様の群 | プロパティ | 状態 | 種類 | 部品 | 段 | 備考 |
|---|---|---|---|---|---|---|
| Scalable Vector Graphics | `color-interpolation` `cx` `cy` `d` `marker` `marker-end` `marker-mid` `marker-start` `paint-order` `path-length` `r` `rx` `ry` `shape-rendering` `text-rendering` `vector-effect` `x` `y` | ✖ | 描 | S2（D7） | 素 | SVG の描画器の中だけで効く（§3.1 の注） |
| Scalable Vector Graphics | `fill` `fill-opacity` `fill-rule` `stop-color` `stop-opacity` `stroke` `stroke-dasharray` `stroke-dashoffset` `stroke-linecap` `stroke-linejoin` `stroke-miterlimit` `stroke-opacity` `stroke-width` `text-anchor` | 部分 | 描 | S2（D7） | 素 | SVG の描画器の中だけで効く（§3.1 の注） |
| CSS Scroll Snap | `scroll-margin` `scroll-margin-block` `scroll-margin-block-end` `scroll-margin-block-start` `scroll-margin-bottom` `scroll-margin-inline` `scroll-margin-inline-end` `scroll-margin-inline-start` `scroll-margin-left` `scroll-margin-right` `scroll-margin-top` `scroll-padding` `scroll-padding-block` `scroll-padding-block-end` `scroll-padding-block-start` `scroll-padding-bottom` `scroll-padding-inline` `scroll-padding-inline-end` `scroll-padding-inline-start` `scroll-padding-left` `scroll-padding-right` `scroll-padding-top` `scroll-snap-align` `scroll-snap-stop` `scroll-snap-type` | ✖ | 飛 | S1 S3 M1 E1（Y6 M1） | 積 | スクロールの止まる位置（子孫が祖先のスクロールに効く） |
| CSS Backgrounds and Borders | `background-position-x` `background-position-y` | ✖ | 糖 | — | 合成 | `background-position` の片方 |
| CSS Backgrounds and Borders | `border-shape` | ✖ | 描 | S1 S2（D4 D3） | 積 | — |
| CSS Backgrounds and Borders | `corner-block-end-shape` `corner-block-start-shape` `corner-bottom-left-shape` `corner-bottom-right-shape` `corner-bottom-shape` `corner-end-end-shape` `corner-end-start-shape` `corner-inline-end-shape` `corner-inline-start-shape` `corner-left-shape` `corner-right-shape` `corner-shape` `corner-start-end-shape` `corner-start-start-shape` `corner-top-left-shape` `corner-top-right-shape` `corner-top-shape` | ✖ | 描 | S1（D4） | 素 | 角の形 |
| CSS Fonts | `font-feature-settings` `font-language-override` `font-optical-sizing` `font-palette` `font-size-adjust` `font-synthesis` `font-synthesis-small-caps` `font-synthesis-style` `font-synthesis-weight` `font-variant-alternates` `font-variant-caps` `font-variant-east-asian` `font-variant-emoji` `font-variant-ligatures` `font-variant-numeric` `font-variant-position` `font-variation-settings` | ✖ | 字 | T1 | 素 | — |
| CSS Animations | `animation-composition` `animation-trigger` `timeline-trigger` `timeline-trigger-activation-range` `timeline-trigger-activation-range-end` `timeline-trigger-activation-range-start` `timeline-trigger-active-range` `timeline-trigger-active-range-end` `timeline-trigger-active-range-start` `timeline-trigger-name` `timeline-trigger-source` `trigger-scope` | ✖ | 時 | M1 | 素 | — |
| CSS Text Decoration | `text-decoration-color` `text-decoration-inset` `text-decoration-line` `text-decoration-skip-ink` `text-decoration-style` `text-decoration-thickness` | ✖ | 描 | S1 S2（D3 D6） | 積 | — |
| CSS Text Decoration | `text-emphasis` `text-emphasis-position` | ✖ | 描 | S1 S2 A1 T2（D6 L2） | 積 | — |
| CSS Text Decoration | `text-emphasis-color` `text-emphasis-style` | ✖ | 描 | S1 S2（D6） | 積 | — |
| CSS Text Decoration | `text-underline-offset` `text-underline-position` | ✖ | 描 | S1 S2（D3） | 積 | — |
| CSS Basic User Interface | `caret` | ✖ | 糖 | — | 合成 | — |
| CSS Basic User Interface | `caret-animation` `caret-color` `caret-shape` `interest-delay` `interest-delay-end` `interest-delay-start` | ✖ | 外 | I3 | 素 | — |
| CSS Basic User Interface | `interactivity` | ✖ | 外 | S1 S3 G1 I2（I1 I2） | 積 | — |
| CSS Basic User Interface | `resize` | ✖ | 外 | S1 S3 B1 G1（I1 B1） | 積 | — |
| CSS Basic User Interface | `window-drag` | ✖ | 外 | S1 S3 G1（I1） | 積 | — |
| CSS Text | `hanging-punctuation` | ✖ | 字 | A1 T2（T2 L2） | 積 | — |
| CSS Text | `hyphenate-limit-chars` `line-break` | ✖ | 字 | T2 | 素 | — |
| CSS Text | `text-autospace` | ✖ | 字 | T1 | 素 | — |
| CSS Text | `text-fit` | ✖ | 字 | B1 T1（T1 B1） | 積 | — |
| CSS Text | `text-wrap-mode` `white-space-collapse` | ✖ | 糖 | — | 合成 | `white-space` の片方 |
| CSS Text | `word-wrap` | ✖ | 糖 | — | 合成 | `overflow-wrap` の旧名 |
| CSS Masking | `clip-rule` | ✖ | 描 | S2（D7） | 素 | SVG |
| CSS Masking | `mask-border` `mask-border-mode` `mask-border-outset` `mask-border-repeat` `mask-border-slice` `mask-border-source` `mask-border-width` | ✖ | 親 | S1 S2（Y5 D2） | 積 | — |
| CSS Masking | `mask-type` | ✖ | 親 | S1 S2（Y5） | 積 | — |
| CSS Inline | `alignment-baseline` `baseline-shift` `dominant-baseline` | ✖ | 並 | A1 T2（L2） | 積 | 行の箱の中の縦位置 |
| CSS Inline | `baseline-source` | ✖ | 並 | A1 A2 A3 T2（L2 L3 L4） | 積 | — |
| CSS Inline | `initial-letter` | ✖ | 並 | N6 | 新部品 | 頭文字 |
| CSS Inline | `text-box` `text-box-edge` `text-box-trim` | ✖ | 並 | A1 T2（L2） | 積 | — |
| CSS Overflow | `line-clamp` | ✖ | 字 | B1 A1 T2（L2 B1） | 積 | — |
| CSS Overflow | `overflow-block` `overflow-inline` | ✖ | 糖 | — | 合成 | `overflow-x`/`-y` の論理版 |
| CSS Overflow | `overflow-clip-margin` | ✖ | 親 | S1（Y4） | 素 | — |
| CSS Overflow | `scroll-axis-lock` | ✖ | 外 | S1 S3 E1（Y6） | 積 | — |
| CSS Overflow | `scroll-marker-group` | ✖ | 生 | G1 I2（G2 I2） | 積 | — |
| CSS Overflow | `scroll-target-group` | ✖ | 生 | C1 E1（C2） | 積 | — |
| CSS Overflow | `scrollbar-gutter` | ✖ | 寸 | S1 S3 B1 E1（B1 Y6） | 積 | — |
| Motion Path | `offset` `offset-anchor` `offset-distance` `offset-path` `offset-position` `offset-rotate` | ✖ | 親 | S3（Y1） | 素 | 経路に沿う変形 |
| CSS Fragmentation | `box-decoration-break` | ✖ | 描 | S1 S2 L9（L9 D3） | 積 | — |
| CSS Fragmentation | `break-after` `break-before` `orphans` `widows` | ✖ | 並 | L9 | 素 | — |
| CSS Overscroll Behavior | `overscroll-behavior` `overscroll-behavior-block` `overscroll-behavior-inline` `overscroll-behavior-x` `overscroll-behavior-y` | ✖ | 外 | S1 S3 E1（Y6） | 積 | — |
| CSS Color | `color-scheme` | ✖ | 横 | S1 S2 V1（D1 V2） | 積 | UA の既定の色を切り替える |
| CSS Color | `dynamic-range-limit` | ✖ | 描 | S2（D7） | 素 | — |
| CSS Color | `forced-color-adjust` `print-color-adjust` | ✖ | 描 | S1 S2（D1） | 積 | — |
| CSS Transforms | `backface-visibility` `transform-style` | ✖ | 親 | N3 | 新部品 | — |
| CSS Transforms | `perspective-origin` | ✖ | 親 | S3（Y1） | 素 | 補間の表にだけ名前がある |
| CSS Transforms | `transform-box` | ✖ | 親 | S3 B1（Y1 B1） | 積 | — |
| Filter Effects | `color-interpolation-filters` `flood-color` `flood-opacity` `lighting-color` | ✖ | 描 | S2（D7） | 素 | SVG のフィルタの原始 |
| CSS Box Sizing | `column-height` `column-wrap` | ✖ | 並 | L9 | 素 | — |
| CSS Box Sizing | `frame-sizing` | ✖ | 寸 | B1 N5 | 新部品 | — |
| CSS Ruby | `ruby-align` `ruby-overhang` `ruby-position` | ✖ | 並 | N1 | 新部品 | — |
| CSS Shapes | `shape-image-threshold` `shape-margin` `shape-outside` | ✖ | 飛 | S1 L7（L7 D4） | 積 | float の除外領域の形 |
| CSS View Transitions | `view-transition-class` `view-transition-name` `view-transition-scope` | ✖ | 時 | S2 S3 S5 S6 M1（M1 Y1 Y2 D7） | 積 | 前後の画面の写しを動かす |
| CSS Display | `reading-flow` `reading-order` | ✖ | 外 | I2 | 素 | — |
| CSS Images | `image-orientation` | ✖ | 描 | S2 B1（D7 L8） | 積 | — |
| CSS Images | `image-rendering` | ✖ | 描 | S2（D7） | 素 | — |
| MathML | `math-depth` `math-style` | ✖ | 並 | N2 | 新部品 | — |
| CSS Cascading and Inheritance | `all` | ✅ | 糖 | C4 | 合成 | 全プロパティへの CSS 全域キーワード |
| CSS Flexible Box Layout | `flex-line-count` | ✖ | 並 | A1 A2（L3） | 積 | — |
| CSS Paged Media | `page` | ✖ | 並 | L9 | 素 | — |
| CSS Scroll Anchoring | `overflow-anchor` | ✖ | 時 | S1 S3 E1（Y6） | 積 | — |
| CSS Scrollbars Styling | `scrollbar-color` | ✖ | 描 | S1 S2（D1） | 積 | — |
| CSS Transitions | `transition-behavior` | ✖ | 時 | M1 | 素 | — |
| CSS Viewport | `zoom` | ✖ | 横 | B1 T1 V1 E1（V3 B1 T1） | 積 | — |
| CSS Writing Modes | `text-combine-upright` | ✖ | 字 | A1 T1 T2（T1 L2） | 積 | 縦中横 |
| Compositing and Blending | `background-blend-mode` | ✖ | 描 | S1 S2 S5 S6（D2 Y2） | 積 | — |
| Pointer Events | `touch-action` | ✖ | 外 | S1 S3 G1（I1） | 積 | — |

### 3.4 キーワード値（905 件中 737 件）

登録済みのロングハンドについて、MDN の構文（`syntax` と、そこから参照する型の構文）に出るキーワードを数えた。色の名前・書体の名前・数値の型は数えない。値を列挙型で持つプロパティは列挙型の定数と照らした（確か）。文字列のまま持つプロパティは、キーワードの文字列を読むコードがあるかで判定した（推定。`auto`・`none` のようなありふれた語は別の意味の参照でも当たる）。CSS 全域キーワード（`inherit`・`initial`・`unset`・`revert`・`revert-layer`）は全プロパティで効くので数えない。

| プロパティ | 対応 | 判定 | 無いもの |
|---|---|---|---|
| `display` | 28/29 | 文字列（推定） | `inline-list-item` |
| `position` | 5/5 | 列挙型 | — |
| `top` | 1/1 | 文字列（推定） | — |
| `right` | 1/1 | 文字列（推定） | — |
| `bottom` | 1/1 | 文字列（推定） | — |
| `left` | 1/1 | 文字列（推定） | — |
| `float` | 5/5 | 列挙型 | — |
| `clear` | 6/6 | 列挙型 | — |
| `z-index` | 1/1 | 文字列（推定） | — |
| `visibility` | 3/3 | 列挙型 | — |
| `width` | 4/4 | 文字列（推定） | — |
| `height` | 4/4 | 文字列（推定） | — |
| `min-width` | 4/4 | 文字列（推定） | — |
| `min-height` | 4/4 | 文字列（推定） | — |
| `max-width` | 4/4 | 文字列（推定） | — |
| `max-height` | 4/4 | 文字列（推定） | — |
| `box-sizing` | 2/2 | 列挙型 | — |
| `aspect-ratio` | 1/1 | 文字列（推定） | — |
| `margin-top` | 1/1 | 文字列（推定） | — |
| `margin-right` | 1/1 | 文字列（推定） | — |
| `margin-bottom` | 1/1 | 文字列（推定） | — |
| `margin-left` | 1/1 | 文字列（推定） | — |
| `border-top-width` | 3/3 | 文字列（推定） | — |
| `border-top-style` | 10/10 | 列挙型 | — |
| `border-right-width` | 3/3 | 文字列（推定） | — |
| `border-right-style` | 10/10 | 列挙型 | — |
| `border-bottom-width` | 3/3 | 文字列（推定） | — |
| `border-bottom-style` | 10/10 | 列挙型 | — |
| `border-left-width` | 3/3 | 文字列（推定） | — |
| `border-left-style` | 10/10 | 列挙型 | — |
| `outline-color` | 1/1 | 文字列（推定） | — |
| `outline-style` | 10/10 | 列挙型 | — |
| `outline-width` | 3/3 | 文字列（推定） | — |
| `overflow-x` | 5/5 | 列挙型 | — |
| `overflow-y` | 5/5 | 列挙型 | — |
| `scrollbar-width` | 3/3 | 列挙型 | — |
| `flex-direction` | 4/4 | 列挙型 | — |
| `flex-wrap` | 4/4 | 列挙型 | — |
| `flex-basis` | 5/5 | 文字列（推定） | — |
| `justify-content` | 12/14 | 列挙型 | `safe` `unsafe` |
| `align-content` | 11/15 | 列挙型 | `first` `last` `safe` `unsafe` |
| `justify-items` | 13/18 | 列挙型 | `anchor-center` `first` `last` `safe` `unsafe` |
| `align-items` | 10/15 | 列挙型 | `anchor-center` `first` `last` `safe` `unsafe` |
| `justify-self` | 13/18 | 列挙型 | `anchor-center` `first` `last` `safe` `unsafe` |
| `align-self` | 11/16 | 列挙型 | `anchor-center` `first` `last` `safe` `unsafe` |
| `row-gap` | 1/1 | 文字列（推定） | — |
| `column-gap` | 1/1 | 文字列（推定） | — |
| `column-count` | 1/1 | 文字列（推定） | — |
| `column-width` | 1/1 | 文字列（推定） | — |
| `column-fill` | 2/2 | 文字列（推定） | — |
| `column-span` | 2/2 | 文字列（推定） | — |
| `column-rule-style` | 10/10 | 列挙型 | — |
| `column-rule-width` | 3/3 | 文字列（推定） | — |
| `grid-template-columns` | 7/7 | 文字列（推定） | — |
| `grid-template-rows` | 7/7 | 文字列（推定） | — |
| `grid-template-areas` | 1/1 | 文字列（推定） | — |
| `grid-auto-columns` | 3/3 | 文字列（推定） | — |
| `grid-auto-rows` | 3/3 | 文字列（推定） | — |
| `grid-auto-flow` | 3/3 | 文字列（推定） | — |
| `grid-column-start` | 2/2 | 文字列（推定） | — |
| `grid-column-end` | 2/2 | 文字列（推定） | — |
| `grid-row-start` | 2/2 | 文字列（推定） | — |
| `grid-row-end` | 2/2 | 文字列（推定） | — |
| `grid-column` | 2/2 | 文字列（推定） | — |
| `grid-row` | 2/2 | 文字列（推定） | — |
| `grid-area` | 2/2 | 文字列（推定） | — |
| `table-layout` | 2/2 | 列挙型 | — |
| `border-collapse` | 2/2 | 列挙型 | — |
| `caption-side` | 2/2 | 列挙型 | — |
| `empty-cells` | 1/2 | 文字列（推定） | `show` |
| `list-style-type` | 1/1 | 文字列（推定） | — |
| `list-style-position` | 2/2 | 列挙型 | — |
| `list-style-image` | 1/1 | 文字列（推定） | — |
| `font-size` | 11/11 | 文字列（推定） | — |
| `font-weight` | 4/4 | 文字列（推定） | — |
| `font-style` | 3/3 | 列挙型 | — |
| `font-variant` | 4/34 | 文字列（推定） | `all-petite-caps` `all-small-caps` `common-ligatures` `contextual` `diagonal-fractions` `discretionary-ligatures` `full-width` `historical-forms` `historical-ligatures` `jis04` `jis78` `jis83` `jis90` `lining-nums` ほか 16 件 |
| `font-kerning` | 3/3 | 文字列（推定） | — |
| `line-height` | 1/1 | 文字列（推定） | — |
| `letter-spacing` | 1/1 | 文字列（推定） | — |
| `word-spacing` | 1/1 | 文字列（推定） | — |
| `text-indent` | 0/2 | 文字列（推定） | `each-line` `hanging` |
| `text-align` | 7/7 | 列挙型 | — |
| `text-align-last` | 7/7 | 文字列（推定） | — |
| `text-justify` | 4/4 | 文字列（推定） | — |
| `text-wrap` | 4/6 | 文字列（推定） | `pretty` `stable` |
| `text-wrap-style` | 2/4 | 文字列（推定） | `pretty` `stable` |
| `text-transform` | 4/7 | 列挙型 | `full-size-kana` `full-width` `math-auto` |
| `white-space` | 7/11 | 文字列（推定） | `collapse` `preserve` `preserve-breaks` `preserve-spaces` |
| `word-break` | 3/5 | 文字列（推定） | `auto-phrase` `break-word` |
| `overflow-wrap` | 3/3 | 列挙型 | — |
| `direction` | 2/2 | 文字列（推定） | — |
| `unicode-bidi` | 1/6 | 文字列（推定） | `bidi-override` `embed` `isolate` `isolate-override` `plaintext` |
| `vertical-align` | 8/8 | 文字列（推定） | — |
| `text-overflow` | 2/2 | 列挙型 | — |
| `accent-color` | 1/1 | 文字列（推定） | — |
| `appearance` | 8/13 | 文字列（推定） | `listbox` `menulist` `progress-bar` `searchfield` `textfield` |
| `text-decoration` | 10/14 | 文字列（推定） | `blink` `from-font` `overline` `wavy` |
| `text-shadow` | 1/1 | 文字列（推定） | — |
| `contain` | 8/8 | 文字列（推定） | — |
| `content-visibility` | 3/3 | 列挙型 | — |
| `contain-intrinsic-width` | 2/2 | 文字列（推定） | — |
| `contain-intrinsic-height` | 2/2 | 文字列（推定） | — |
| `will-change` | 2/3 | 文字列（推定） | `scroll-position` |
| `container-type` | 3/4 | 列挙型 | `scroll-state` |
| `container-name` | 1/1 | 文字列（推定） | — |
| `anchor-name` | 1/1 | 文字列（推定） | — |
| `position-anchor` | 4/4 | 文字列（推定） | — |
| `position-area` | 31/51 | 文字列（推定） | `block-end` `block-start` `inline-end` `inline-start` `self-block-end` `self-block-start` `self-inline-end` `self-inline-start` `span-block-end` `span-block-start` `span-inline-end` `span-inline-start` `span-self-block-end` `span-self-block-start` ほか 6 件 |
| `position-try-fallbacks` | 4/4 | 文字列（推定） | — |
| `position-try-order` | 5/5 | 文字列（推定） | — |
| `content` | 6/6 | 文字列（推定） | — |
| `quotes` | 2/2 | 文字列（推定） | — |
| `counter-reset` | 1/1 | 文字列（推定） | — |
| `counter-increment` | 1/1 | 文字列（推定） | — |
| `counter-set` | 1/1 | 文字列（推定） | — |
| `object-fit` | 5/5 | 文字列（推定） | — |
| `object-position` | 5/5 | 文字列（推定） | — |
| `background-image` | 1/1 | 文字列（推定） | — |
| `background-position` | 5/5 | 文字列（推定） | — |
| `background-size` | 3/3 | 文字列（推定） | — |
| `background-repeat` | 6/6 | 文字列（推定） | — |
| `background-clip` | 5/5 | 文字列（推定） | — |
| `background-origin` | 3/3 | 文字列（推定） | — |
| `background-attachment` | 3/3 | 文字列（推定） | — |
| `box-shadow` | 2/2 | 文字列（推定） | — |
| `border-image-source` | 1/1 | 文字列（推定） | — |
| `border-image-slice` | 1/1 | 文字列（推定） | — |
| `border-image-width` | 1/1 | 文字列（推定） | — |
| `border-image-repeat` | 4/4 | 文字列（推定） | — |
| `transform` | 1/1 | 文字列（推定） | — |
| `transform-origin` | 5/5 | 文字列（推定） | — |
| `rotate` | 4/4 | 文字列（推定） | — |
| `translate` | 1/1 | 文字列（推定） | — |
| `scale` | 1/1 | 文字列（推定） | — |
| `writing-mode` | 4/5 | 文字列（推定） | `horizontal-tb` |
| `text-orientation` | 3/3 | 文字列（推定） | — |
| `break-inside` | 2/5 | 文字列（推定） | `avoid-column` `avoid-page` `avoid-region` |
| `perspective` | 1/1 | 文字列（推定） | — |
| `filter` | 1/1 | 文字列（推定） | — |
| `mix-blend-mode` | 4/18 | 文字列（推定） | `color-burn` `color-dodge` `darken` `difference` `exclusion` `hard-light` `lighten` `luminosity` `multiply` `overlay` `plus-darker` `plus-lighter` `saturation` `soft-light` |
| `isolation` | 2/2 | 列挙型 | — |
| `clip-path` | 8/8 | 文字列（推定） | — |
| `backdrop-filter` | 1/1 | 文字列（推定） | — |
| `mask-image` | 1/1 | 文字列（推定） | — |
| `mask-position` | 5/5 | 文字列（推定） | — |
| `mask-size` | 3/3 | 文字列（推定） | — |
| `mask-repeat` | 6/6 | 文字列（推定） | — |
| `mask-origin` | 6/6 | 文字列（推定） | — |
| `mask-clip` | 6/7 | 文字列（推定） | `no-clip` |
| `mask-mode` | 2/3 | 文字列（推定） | `match-source` |
| `mask-composite` | 1/4 | 文字列（推定） | `add` `intersect` `subtract` |
| `cursor` | 6/36 | 文字列（推定） | `alias` `all-scroll` `cell` `col-resize` `context-menu` `copy` `crosshair` `e-resize` `ew-resize` `grab` `grabbing` `help` `move` `n-resize` ほか 16 件 |
| `pointer-events` | 2/7 | 列挙型 | `all` `fill` `painted` `stroke` `visible` |
| `user-select` | 4/4 | 文字列（推定） | — |
| `scroll-behavior` | 1/2 | 文字列（推定） | `smooth` |
| `transition-property` | 2/2 | 文字列（推定） | — |
| `transition-timing-function` | 7/7 | 文字列（推定） | — |
| `animation-name` | 1/1 | 文字列（推定） | — |
| `animation-duration` | 1/1 | 文字列（推定） | — |
| `animation-timing-function` | 7/7 | 文字列（推定） | — |
| `animation-iteration-count` | 1/1 | 文字列（推定） | — |
| `animation-direction` | 4/4 | 文字列（推定） | — |
| `animation-fill-mode` | 4/4 | 文字列（推定） | — |
| `animation-play-state` | 2/2 | 文字列（推定） | — |
| `inline-size` | 4/4 | 文字列（推定） | — |
| `min-inline-size` | 4/4 | 文字列（推定） | — |
| `max-inline-size` | 4/4 | 文字列（推定） | — |
| `contain-intrinsic-inline-size` | 2/2 | 文字列（推定） | — |
| `block-size` | 4/4 | 文字列（推定） | — |
| `min-block-size` | 4/4 | 文字列（推定） | — |
| `max-block-size` | 4/4 | 文字列（推定） | — |
| `contain-intrinsic-block-size` | 2/2 | 文字列（推定） | — |
| `margin-inline-start` | 1/1 | 文字列（推定） | — |
| `margin-inline-end` | 1/1 | 文字列（推定） | — |
| `margin-block-start` | 1/1 | 文字列（推定） | — |
| `margin-block-end` | 1/1 | 文字列（推定） | — |
| `inset-inline-start` | 1/1 | 文字列（推定） | — |
| `inset-inline-end` | 1/1 | 文字列（推定） | — |
| `inset-block-start` | 1/1 | 文字列（推定） | — |
| `inset-block-end` | 1/1 | 文字列（推定） | — |
| `border-inline-start-width` | 3/3 | 文字列（推定） | — |
| `border-inline-start-style` | 10/10 | 列挙型 | — |
| `border-inline-end-width` | 3/3 | 文字列（推定） | — |
| `border-inline-end-style` | 10/10 | 列挙型 | — |
| `border-block-start-width` | 3/3 | 文字列（推定） | — |
| `border-block-start-style` | 10/10 | 列挙型 | — |
| `border-block-end-width` | 3/3 | 文字列（推定） | — |
| `border-block-end-style` | 10/10 | 列挙型 | — |

### 3.5 セレクタ

状態は見本を `SelectorParser` に通した結果（読めれば ✅、読めるが意味が近似・描かない疑似要素は部分）。

| セレクタ | 見本 | 状態 | 部品 | 段 | 備考 |
|---|---|---|---|---|---|
| `::after` | `::after` | ✅ | G1 G4（G2 G3） | 積 | — |
| `::backdrop` | `::backdrop` | ✅ | G1（G2 Y7） | 素 | — |
| `::before` | `::before` | ✅ | G1 G4（G2 G3） | 積 | — |
| `::checkmark` | `::checkmark` | ✖ | G1 G4（G2 G3） | 余り | 部品の中の部分。部品を無名の箱へ分解すれば擬似要素として素直に割れる |
| `::cue` | `::cue` | 部分 | S2 C1 E1（C2 D7） | 積 | 読めるが描かない |
| `::cue()` | `::cue(b)` | ✖ | S2 C1 E1（C2 D7） | 積 | 字幕（WebVTT） |
| `::details-content` | `::details-content` | ✖ | G1（G2） | 素 | — |
| `::file-selector-button` | `::file-selector-button` | 部分 | G1 G4（G2 G3） | 余り | 読めるが描かない |
| `::first-letter` | `::first-letter` | 部分 | N6 | 新部品 | 読めるが描かない |
| `::first-line` | `::first-line` | ✅ | A1 T2 G1（L2 G2） | 積 | — |
| `::grammar-error` | `::grammar-error` | 部分 | S1 S2（D1 D3） | 積 | 読めるが描かない |
| `::highlight()` | `::highlight(x)` | 部分 | S1 S2（D1 D3） | 積 | 読めるが描かない |
| `::marker` | `::marker` | ✅ | G1 G4（G2 G3） | 積 | — |
| `::part()` | `::part(x)` | ✖ | N4 | 新部品 | — |
| `::picker()` | `::picker(select)` | ✖ | G1 G4（G2 G3） | 余り | 部品の中の部分。部品を無名の箱へ分解すれば擬似要素として素直に割れる |
| `::picker-icon` | `::picker-icon` | ✖ | G1 G4（G2 G3） | 余り | 部品の中の部分。部品を無名の箱へ分解すれば擬似要素として素直に割れる |
| `::placeholder` | `::placeholder` | ✅ | G1 G4（G2 G3） | 余り | 部品の中の部分。部品を無名の箱へ分解すれば擬似要素として素直に割れる |
| `::selection` | `::selection` | ✅ | S1 S2 I3（I3 D1） | 積 | — |
| `::slotted()` | `::slotted(a)` | ✖ | N4 | 新部品 | — |
| `::spelling-error` | `::spelling-error` | 部分 | S1 S2（D1 D3） | 積 | 読めるが描かない |
| `::target-text` | `::target-text` | 部分 | S1 S2（D1 D3） | 積 | 読めるが描かない |
| `::view-transition` | `::view-transition` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `::view-transition-group()` | `::view-transition-group(x)` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `::view-transition-image-pair()` | `::view-transition-image-pair(x)` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `::view-transition-new()` | `::view-transition-new(x)` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `::view-transition-old()` | `::view-transition-old(x)` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `:active` | `:active` | ✅ | S1 S3 G1 C1 E1（C2 I1） | 積 | — |
| `:active-view-transition` | `:active-view-transition` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `:active-view-transition-type()` | `:active-view-transition-type(x)` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `:any-link` | `:any-link` | ✅ | C1 E1（C2） | 積 | — |
| `:autofill` | `:autofill` | ✖ | C1 E1（C2） | 積 | — |
| `:buffering` | `:buffering` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:checked` | `:checked` | ✅ | C1 E1（C2） | 積 | — |
| `:default` | `:default` | ✖ | C1 E1（C2） | 積 | — |
| `:defined` | `:defined` | ✅ | C1 E1（C2） | 積 | — |
| `:dir()` | `:dir(ltr)` | ✅ | C1 E1（C2） | 積 | — |
| `:disabled` | `:disabled` | ✅ | C1 E1（C2） | 積 | — |
| `:empty` | `:empty` | ✅ | C1 | 素 | — |
| `:enabled` | `:enabled` | ✅ | C1 E1（C2） | 積 | — |
| `:first` | `:first` | ✖ | L9 | 新部品 | 改ページ（`@page`） |
| `:first-child` | `:first-child` | ✅ | C1 | 素 | — |
| `:first-of-type` | `:first-of-type` | ✅ | C1 | 素 | — |
| `:focus` | `:focus` | ✅ | C1 E1 I2（C2 I2） | 積 | — |
| `:focus-visible` | `:focus-visible` | ✅ | C1 E1 I2（C2 I2） | 積 | — |
| `:focus-within` | `:focus-within` | ✅ | C1 E1 I2（C2 I2） | 積 | — |
| `:fullscreen` | `:fullscreen` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:future` | `:future` | ✖ | S2 C1 E1（C2 D7） | 積 | 字幕（WebVTT） |
| `:has()` | `:has(> a)` | ✅ | C1 | 素 | 子孫・後の兄弟から自分へ逆向きに効く（無効化の道が要る） |
| `:has-slotted` | `:has-slotted` | ✖ | N4 | 新部品 | — |
| `:host` | `:host` | ✖ | N4 | 新部品 | — |
| `:host()` | `:host(.a)` | ✖ | N4 | 新部品 | — |
| `:host-context()` | `:host-context(.a)` | ✖ | N4 | 新部品 | — |
| `:hover` | `:hover` | ✅ | S1 S3 G1 C1 E1（C2 I1） | 積 | — |
| `:in-range` | `:in-range` | ✅ | C1 E1（C2） | 積 | — |
| `:indeterminate` | `:indeterminate` | ✅ | C1 E1（C2） | 積 | — |
| `:invalid` | `:invalid` | ✅ | C1 E1（C2） | 積 | — |
| `:is()` | `:is(a)` | ✅ | C1 | 合成 | 他のセレクタの組み合わせ |
| `:lang()` | `:lang(en)` | ✅ | C1 E1（C2） | 積 | — |
| `:last-child` | `:last-child` | ✅ | C1 | 素 | — |
| `:last-of-type` | `:last-of-type` | ✅ | C1 | 素 | — |
| `:left` | `:left` | ✖ | L9 | 新部品 | 改ページ（`@page`） |
| `:link` | `:link` | ✅ | C1 E1（C2） | 積 | — |
| `:modal` | `:modal` | ✅ | C1 E1（C2） | 積 | — |
| `:muted` | `:muted` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:not()` | `:not(a)` | ✅ | C1 | 合成 | 他のセレクタの組み合わせ |
| `:nth-child()` | `:nth-child(2n+1)` | ✅ | C1 | 素 | — |
| `:nth-last-child()` | `:nth-last-child(2)` | ✅ | C1 | 素 | — |
| `:nth-last-of-type()` | `:nth-last-of-type(2)` | ✅ | C1 | 素 | — |
| `:nth-of-type()` | `:nth-of-type(2)` | ✅ | C1 | 素 | — |
| `:only-child` | `:only-child` | ✅ | C1 | 合成 | `:first-*` と `:last-*` の両方（エンジンも 2 つの条件に割る） |
| `:only-of-type` | `:only-of-type` | ✅ | C1 | 合成 | `:first-*` と `:last-*` の両方（エンジンも 2 つの条件に割る） |
| `:open` | `:open` | ✅ | C1 E1（C2） | 積 | — |
| `:optional` | `:optional` | ✅ | C1 E1（C2） | 積 | — |
| `:out-of-range` | `:out-of-range` | ✅ | C1 E1（C2） | 積 | — |
| `:past` | `:past` | ✖ | S2 C1 E1（C2 D7） | 積 | 字幕（WebVTT） |
| `:paused` | `:paused` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:picture-in-picture` | `:picture-in-picture` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:placeholder-shown` | `:placeholder-shown` | ✅ | C1 E1（C2） | 積 | — |
| `:playing` | `:playing` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:popover-open` | `:popover-open` | ✅ | C1 E1（C2） | 積 | — |
| `:read-only` | `:read-only` | ✅ | C1 E1（C2） | 積 | — |
| `:read-write` | `:read-write` | ✅ | C1 E1（C2） | 積 | — |
| `:required` | `:required` | ✅ | C1 E1（C2） | 積 | — |
| `:right` | `:right` | ✖ | L9 | 新部品 | 改ページ（`@page`） |
| `:root` | `:root` | ✅ | C1 | 素 | — |
| `:scope` | `:scope` | 部分 | C1 E1（C2） | 積 | `:root` として扱う |
| `:seeking` | `:seeking` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:stalled` | `:stalled` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:state()` | `:state(x)` | ✖ | N4 | 新部品 | — |
| `:target` | `:target` | ✅ | C1 E1（C2） | 積 | — |
| `:user-invalid` | `:user-invalid` | ✖ | C1 E1（C2） | 積 | — |
| `:user-valid` | `:user-valid` | ✖ | C1 E1（C2） | 積 | — |
| `:valid` | `:valid` | ✅ | C1 E1（C2） | 積 | — |
| `:visited` | `:visited` | 部分 | C1 E1（C2） | 積 | 履歴を持たないので常に未訪問 |
| `:volume-locked` | `:volume-locked` | ✖ | S2 C1 E1（C2 D7） | 積 | 再生・全画面の状態 |
| `:where()` | `:where(a)` | ✅ | C1 | 合成 | 他のセレクタの組み合わせ |
| `Attribute selectors` | `[a="b"]` | ✅ | C1 | 素 | — |
| `Child combinator` | `a > b` | ✅ | C1 | 素 | — |
| `Class selectors` | `.a` | ✅ | C1 | 素 | — |
| `Column combinator` | `col \|\| td` | ✖ | A1 A4 C1（C1 L5） | 積 | 表の列と要素の対応 |
| `Descendant combinator` | `a b` | ✅ | C1 | 素 | — |
| `ID selectors` | `#a` | ✅ | C1 | 素 | — |
| `Namespace separator` | `svg\|a` | ✖ | C1 | 素 | — |
| `Nesting selector` | `& a` | ✅ | C1 | 合成 | 他のセレクタの組み合わせ |
| `Next-sibling combinator` | `a + b` | ✅ | C1 | 素 | — |
| `Selector list` | `a` | ✅ | C1 | 合成 | 他のセレクタの組み合わせ |
| `Subsequent-sibling combinator` | `a ~ b` | ✅ | C1 | 素 | — |
| `Type selectors` | `a` | ✅ | C1 | 素 | — |
| `Universal selectors` | `*` | ✅ | C1 | 素 | — |

### 3.6 @ 規則

| @ 規則 | 状態 | 部品 | 段 | 備考 |
|---|---|---|---|---|
| `@charset` | ✅ | — | 合成 | UTF-8 だけを読むので宣言は捨てる |
| `@container` | ✅ | B1 C3（C3 B1） | 積 | 子孫のスタイルが祖先の寸法に依る |
| `@counter-style` | ✅ | G1 G4（G3） | 積 | — |
| `@font-face` | ✅ | T1 | 素 | — |
| `@font-feature-values` | ✖ | T1 | 素 | — |
| `@font-palette-values` | ✖ | S1 S2 T1（T1 D6） | 積 | — |
| `@import` | ✅ | C4 | 合成 | 読み込み先をホストが渡すときだけ |
| `@keyframes` | ✅ | M1 | 素 | — |
| `@layer` | ✅ | C4 | 素 | — |
| `@media` | ✅ | C3 | 素 | — |
| `@namespace` | ✖ | C1 | 素 | — |
| `@page` | ✖ | L9 | 新部品 | — |
| `@property` | ✅ | V4 | 素 | 型付きのカスタムプロパティ |
| `@scope` | ✅ | C1 C4（C4 C1） | 積 | `:scope` の詳細度・根からの近さ（M7-3b） |
| `@starting-style` | ✅ | C1 M1 E1（M1 C2） | 積 | 出現したときの遷移の始点（前のスタイルの無い要素だけ解き直す。M7-3b） |
| `@supports` | ✅ | C3 | 素 | 宣言は解析と同じ判定（値の文法・数式の型。M7-2a） |
| `@view-transition` | ✖ | S2 S3 M1（M1 Y1 D7） | 積 | — |
| `@position-try` | ✅ | L6 | 素 | MDN の標準に無い（Anchor Positioning） |

### 3.7 関数

状態は関数名を読むコード（`case`・`is("…")`・`"…("` など）の有無。名前を小文字にして読むもの・`repeating-` を外して読むものは手で確かめた（`classify.FUNC_STATUS`）。

| 関数 | 状態 | 部品 | 段 | 備考 |
|---|---|---|---|---|
| `abs()` | ✅ | V1 | 素 | — |
| `acos()` | ✅ | V1 | 素 | — |
| `alpha()` | ✖ | V1（V2） | 合成 | — |
| `asin()` | ✅ | V1 | 素 | — |
| `atan()` | ✅ | V1 | 素 | — |
| `atan2()` | ✅ | V1 | 素 | — |
| `attr()` | ✅ | V4 | 合成 | `content` の中だけ |
| `blur()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `brightness()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `calc()` | ✅ | V1 | 素 | — |
| `circle()` | ✅ | S1（D4 Y4） | 素 | — |
| `clamp()` | ✅ | V1 | 素 | — |
| `color()` | ✅ | V1（V2） | 素 | — |
| `color-mix()` | ✅ | V1（V2） | 合成 | — |
| `conic-gradient()` | ✅ | S1 S2（D2） | 積 | — |
| `contrast()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `cos()` | ✅ | V1 | 素 | — |
| `counter()` | ✅ | G1 G4（G3） | 積 | — |
| `counters()` | ✅ | G1 G4（G3） | 積 | — |
| `cross-fade()` | ✖ | S1 S2（D2 D7） | 積 | — |
| `cubic-bezier()` | ✅ | M1 | 素 | — |
| `drop-shadow()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `ellipse()` | ✅ | S1（D4 Y4） | 素 | — |
| `env()` | ✅ | V4 | 合成 | UA の既定（`safe-area-inset-*` などは 0）と埋め込み側の値 |
| `exp()` | ✅ | V1 | 素 | — |
| `fit-content()` | ✅ | B1 A1 A3（L4 B1） | 積 | — |
| `grayscale()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `hsl()` | ✅ | V1（V2） | 素 | — |
| `hue-rotate()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `hwb()` | ✅ | V1（V2） | 素 | — |
| `hypot()` | ✅ | V1 | 素 | — |
| `image()` | ✖ | S1 S2（D2 D7） | 積 | — |
| `image-set()` | ✅ | S1 S2（D2 D7） | 積 | — |
| `inset()` | ✅ | S1（D4 Y4） | 素 | — |
| `invert()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `lab()` | ✅ | V1（V2） | 素 | — |
| `layer()` | ✅ | C4 | 素 | `@import` の中 |
| `lch()` | ✅ | V1（V2） | 素 | — |
| `light-dark()` | ✅ | V1（V2） | 合成 | — |
| `linear()` | ✅ | M1 | 素 | — |
| `linear-gradient()` | ✅ | S1 S2（D2） | 積 | — |
| `log()` | ✅ | V1 | 素 | — |
| `matrix()` | ✅ | S3（Y1） | 素 | — |
| `matrix3d()` | ✅ | S3（Y1） | 素 | — |
| `max()` | ✅ | V1 | 素 | — |
| `min()` | ✅ | V1 | 素 | — |
| `minmax()` | ✅ | B1 A1 A3（L4 B1） | 積 | — |
| `mod()` | ✅ | V1 | 素 | — |
| `oklab()` | ✅ | V1（V2） | 素 | — |
| `oklch()` | ✅ | V1（V2） | 素 | — |
| `opacity()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `paint()` | ✖ | S1 S2（D2 D7） | 積 | — |
| `palette-mix()` | ✖ | V1（V2） | 合成 | — |
| `param()` | ✖ | V4 | 合成 | — |
| `path()` | ✅ | S1（D4 Y4） | 素 | — |
| `perspective()` | ✖ | S3（Y1） | 素 | — |
| `polygon()` | ✅ | S1（D4 Y4） | 素 | — |
| `pow()` | ✅ | V1 | 素 | — |
| `radial-gradient()` | ✅ | S1 S2（D2） | 積 | — |
| `ray()` | ✖ | S3（Y1） | 素 | — |
| `rect()` | ✖ | S1（D4 Y4） | 素 | — |
| `rem()` | ✅ | V1 | 素 | — |
| `repeating-conic-gradient()` | ✅ | S1 S2（D2） | 合成 | — |
| `repeating-linear-gradient()` | ✅ | S1 S2（D2） | 合成 | — |
| `repeating-radial-gradient()` | ✅ | S1 S2（D2） | 合成 | — |
| `rgb()` | ✅ | V1（V2） | 素 | — |
| `rotate()` | ✅ | S3（Y1） | 素 | — |
| `rotate3d()` | ✅ | S3（Y1） | 素 | — |
| `rotateX()` | ✅ | S3（Y1） | 素 | 平面へ射影する（3D の並べ替えは N3） |
| `rotateY()` | ✅ | S3（Y1） | 素 | 平面へ射影する（3D の並べ替えは N3） |
| `rotateZ()` | ✅ | S3（Y1） | 素 | — |
| `round()` | ✅ | V1 | 素 | — |
| `saturate()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `scale()` | ✅ | S3（Y1） | 素 | — |
| `scale3d()` | ✅ | S3（Y1） | 素 | — |
| `scaleX()` | ✅ | S3（Y1） | 素 | — |
| `scaleY()` | ✅ | S3（Y1） | 素 | — |
| `scaleZ()` | ✖ | S3（Y1） | 素 | — |
| `sepia()` | ✅ | S4 S5 S6（Y3） | 積 | — |
| `sign()` | ✅ | V1 | 素 | — |
| `sin()` | ✅ | V1 | 素 | — |
| `skew()` | ✅ | S3（Y1） | 素 | — |
| `skewX()` | ✅ | S3（Y1） | 素 | — |
| `skewY()` | ✅ | S3（Y1） | 素 | — |
| `sqrt()` | ✅ | V1 | 素 | — |
| `steps()` | ✅ | M1 | 素 | — |
| `symbols()` | ✅ | G1 G4（G3） | 積 | — |
| `tan()` | ✅ | V1 | 素 | — |
| `translate()` | ✅ | S3（Y1） | 素 | — |
| `translate3d()` | ✅ | S3（Y1） | 素 | — |
| `translateX()` | ✅ | S3（Y1） | 素 | — |
| `translateY()` | ✅ | S3（Y1） | 素 | — |
| `translateZ()` | ✖ | S3（Y1） | 素 | — |
| `var()` | ✅ | V4 | 合成 | — |
| `xywh()` | ✖ | S1（D4 Y4） | 素 | — |

### 3.8 単位

単位はどれも「基準の量 × 数」で px などへ解ける合成（段は全て合成）。部品は基準を決める部品。MDN の一覧に無い新しい単位は CSS Values 4・CSS Contain 3 から足した。

| 基準 | 単位 | 状態 | 部品 |
|---|---|---|---|
| 文字の寸法が基準 | `cap` `ch` `em` `ex` `ic` `rem` `lh` `rlh` | ✅ | T1 V1 E1（V3 T1） |
| 絶対（px の定数倍） | `cm` `in` `mm` `pc` `pt` `px` `q` | ✅ | V1 E1（V3） |
| 角度 | `deg` `grad` `rad` `turn` | ✅ | V1 E1（V3） |
| 解像度 | `dpcm` `dpi` `dppx` `x` | ✅ | S2 C3（C3 D7） |
| grid の余りの配分 | `fr` | ✅ | A1 A3（L4） |
| 周波数（音声） | `hz` `khz` | ✅ | V1 E1（V3） |
| 時間 | `ms` `s` | ✅ | M1 |
| 表示領域が基準 | `vh` `vmax` `vmin` `vw` `vi` `vb` `svw` `svh` `svi` `svb` `svmin` `svmax` `lvw` `lvh` `lvi` `lvb` `lvmin` `lvmax` `dvw` `dvh` `dvi` `dvb` `dvmin` `dvmax` | ✅ | V1 E1（V3） |
| コンテナが基準 | `cqw` `cqh` `cqi` `cqb` `cqmin` `cqmax` | ✅ | C3 V1 E1（V3 C3） |
| 文字の寸法が基準 | `rcap` `rch` `rex` `ric` | ✖ | T1 V1 E1（V3 T1） |

## 4. HTML

### 4.1 要素（115 件）

**分子**は UA スタイル（`ua.css`）の宣言だけで CSS の機能へ割れ、エンジンのコードに要素の名前が出てこない（段は合成）。**非表示**は箱を作らない。**箱の特例**は箱の木を組む段かレイアウトが要素の名前を見る（余り）。**原子**は自前の中身と内在の寸法を持つ置換要素で、画像・動画・canvas・SVG は外から来る画素を色の源（S2）として塗るだけで割り切れるが、フォーム部品はエンジンが名前で選んで専用の手順で描く（余り。§2.11）。**未分類**は `ua.css` に無く、`display` の宣言が無いとエンジンが名前からブロックと推測する（`Display.of`。ブラウザの既定はインライン）。部品は UA スタイルが割った先の部品。

| 分け方 | 要素 | 状態 | 部品 | 段 | 名前を見る場所・足りないもの |
|---|---|---|---|---|---|
| 分子 | `abbr` `cite` `code` `data` `dfn` `kbd` `label` `output` `samp` `small` `strong` `time` `var` | ✅ | A1 T1 T2 G1（G1 L2 T1） | 合成 | — |
| 分子 | `address` `article` `aside` `blockquote` `dd` `div` `dl` `dt` `figcaption` `figure` `footer` `form` `header` `hgroup` `main` `menu` `nav` `p` `pre` `search` `section` | ✅ | A1 G1（G1 L1） | 合成 | — |
| 分子 | `caption` `col` `colgroup` `table` `tbody` `td` `tfoot` `th` `thead` `tr` | ✅ | A1 A4 G1（G1 L5） | 合成 | — |
| 分子 | `del` `ins` `s` `u` | ✅ | S1 S2 A1 T2 G1（G1 L2 D3） | 合成 | — |
| 分子 | `h1` `h2` `h3` `h4` `h5` `h6` | ✅ | A1 T1 G1（G1 L1 T1） | 合成 | — |
| 分子 | `hr` | ✅ | S1 S2 A1 G1（G1 L1 D3） | 合成 | — |
| 分子 | `mark` | ✅ | S1 S2 A1 T2 G1（G1 L2 D1） | 合成 | — |
| 分子 | `sub` `sup` | ✅ | A1 T2 G1（G1 L2） | 合成 | — |
| 分子 | `ul` | ✅ | A1 G1 G4（G1 L1 G2 G3） | 合成 | — |
| 非表示 | `area` `base` `datalist` `head` `link` `meta` `rp` `script` `style` `template` `title` | ✅ | — | 合成 | `display: none` |
| 非表示 | `slot` | ✅ | G1 | 合成 | `display: contents`（影の木は N4） |
| 箱の特例 | `a` `b` `em` `i` `span` | ✅ | A1 T1 T2 G1（G1 L2 T1） | 余り | 語の続きの判定がこの 5 つの名前だけを見る（`TextContent.continuesWord`）。`display: inline` で判定すれば `strong` などとの差が消える |
| 箱の特例 | `body` `html` | ✅ | S1 S2 S3 A1 G1 E1（G1 L1 D1 Y6） | 積 | 背景の伝播・ルートのスクロール（仕様がルート要素・body 要素として定める） |
| 箱の特例 | `br` `wbr` | ✅ | A1 T2（L2 T2） | 余り | 強制改行・改行機会（`InlineFlow`）。箱の木の段で原子に変えればレイアウトが名前を見ない |
| 箱の特例 | `details` `summary` | ✅ | A1 G1（G1 L1 G2） | 余り | 閉じた `details` の子を隠す（`BoxTreeCompiler`）。`::details-content` を UA スタイルで隠せば名前が要らない |
| 箱の特例 | `dialog` | ✅ | L6 G1（G1 L6 Y7 G2） | 余り | `::backdrop` を持てるか（`BoxTreeCompiler.topLayerCapable`） |
| 箱の特例 | `fieldset` `legend` | ✅ | S1 S2 A1 G1（G1 L1 D3） | 余り | 枠線に `legend` を重ねる（`FieldsetLegend`・`InlineFlow`。仕様も CSS で書けない振る舞いとする） |
| 箱の特例 | `li` `ol` | ✅ | A1 G1 G4（G1 L1 G2 G3） | 余り | 番号の数え方（`Counters`・`MarkerBoxes`）。`reversed`・`start` を UA の `counter-reset` に写せば名前が要らない |
| 箱の特例 | `optgroup` `option` | ✅ | G1 G4（G3） | 余り | `select` の中身として読む（`ReplacedInput`） |
| 箱の特例 | `q` | 部分 | A1 T2 G1 G4（G1 L2 G3） | 余り | 引用符の深さを祖先の `q` で数える（`Quotes`）。`ua.css` に `q::before { content: open-quote }` が無く引用符が出ない |
| 原子 | `audio` `video` | ✅ | S2 B1 M1（D7 L8 M1） | 積 | 描画（`drawMediaElement`）・再生（`SceneVideo`） |
| 原子 | `button` | ✅ | S1 S2 B1（D1 D3 D6 L8） | 余り | 余り: 置換要素の一覧・描画の種類 `BUTTON`。ブラウザでは中身を普通に組む箱 |
| 原子 | `canvas` | ✅ | S2 B1（D7 L8） | 積 | 描画（`drawCanvasElement`） |
| 原子 | `iframe` | 部分 | B1 N5（N5 L8） | 新部品 | 既定の寸法（300×150）の箱だけで、中の文書を組まない |
| 原子 | `img` | ✅ | S2 B1（D7 L8） | 積 | 描画（`drawMediaElement`）・内在の寸法（`ReplacedInput`） |
| 原子 | `input` `select` | ✅ | S1 S2 B1 I3（D1 D3 D4 D6 I3 L8） | 余り | 余り: 描画（`ControlPainter`）・重なりの走査（`SceneTraversal` の `isValueControl`）・ヒットテスト・内在の寸法（`ReplacedFlow`） |
| 原子 | `meter` `progress` | ✅ | S1 S2 B1（D1 D4 L8） | 余り | 余り: 描画（`BoxItemPainter`）・内在の寸法（`ReplacedFlow.isGauge`） |
| 原子 | `svg` | ✅ | S2 B1（D7 L8） | 積 | 中は別の描画器（`SvgRenderer`） |
| 原子 | `textarea` | ✅ | S1 S2 S3 B1 E1 I3（D1 D3 D6 Y6 I3 L8） | 余り | 余り: 同上と、中身の文字を値として読む（`DomValues`） |
| 未分類 | `bdi` `bdo` | 部分 | A1 T2 T3 G1（G1 L2 T3） | 合成 | 上書き・埋め込みは行レベルの Bidi（M8-6 ①）で並ぶ。隔離は埋め込みで近似（`java.text.Bidi` が分離を持たない） |
| 未分類 | `embed` `object` | ✖ | N5 | 新部品 | 外部の中身を埋め込まない |
| 未分類 | `map` | ✖ | S1 S3 G1（I1） | 積 | イメージマップ（`area` は隠すだけ） |
| 未分類 | `math` | ✖ | N2 | 新部品 | MathML の書式文脈が無い |
| 未分類 | `noscript` | 部分 | G1 | 合成 | 中身を出すのは正しいが、既定がブロックの推測 |
| 未分類 | `picture` | 部分 | S2 B1（D7 L8） | 合成 | 中の `img` は描くが `source` から候補を選ばない。既定がブロックの推測 |
| 未分類 | `rt` `ruby` | ✖ | N1 | 新部品 | ルビの書式文脈が無い（`rt` は別の行のブロックになる） |
| 未分類 | `selectedcontent` | ✖ | G1 G4（G3） | 余り | 新しい `select` の中身の写し |
| 未分類 | `source` `track` | ✖ | S2（D7） | 素 | `video`・`audio`・`picture` の候補と字幕を読まない |

### 4.2 属性（146 件）

状態は、属性を読むコード（`getAttribute("…")`・`attr("…")`・`has("…")` など）の有無（推定。`name`・`type`・`value` のようなありふれた名前は別の意味の参照でも当たる）。画面に効く属性だけ部品を付ける。

| 属性 | 持つ要素 | 状態 | 部品 | 段 | 備考 |
|---|---|---|---|---|---|
| `accesskey` | HTML elements | ✖ | I2 | 素 | — |
| `alpha` | input | ✖ | S1 S2（D1） | 余り | `input type=color` |
| `alt` | area; img; input | ✖ | G1 G4（G3） | 積 | 代わりの文字 |
| `autofocus` | HTML elements | ✅ | I2 | 素 | — |
| `autoplay` | audio; video | ✖ | S2 M1（M1 D7） | 積 | — |
| `checked` | input | ✅ | C1 E1（C2） | 余り | — |
| `class` | HTML elements | ✅ | C1 | 素 | — |
| `closedby` | dialog | ✖ | S1 S3 G1（I1） | 積 | `dialog` |
| `colorspace` | input | ✖ | V1（V2） | 余り | `input type=color` |
| `cols` | textarea | ✖ | B1（L8） | 余り | `textarea` |
| `colspan` | td; th | ✅ | A1 A4（L5） | 積 | — |
| `command` | button | ✖ | S1 S3 G1（I1） | 積 | — |
| `commandfor` | button | ✖ | S1 S3 G1（I1） | 積 | — |
| `contenteditable` | HTML elements | ✅ | I3 | 素 | — |
| `controls` | audio; video img; | ✖ | S1 S2 S3 G1（D7 I1） | 積 | — |
| `coords` | area | ✖ | S1 S3 G1（I1） | 積 | — |
| `crossorigin` | audio; img; link; script; video | ✖ | S2（D7） | 素 | 資源の取得 |
| `decoding` | img | ✖ | S2（D7） | 素 | — |
| `default` | track | ✖ | S2（D7） | 素 | `track` |
| `dir` | HTML elements・bdo | ✅ | T3 | 合成 | `direction`（`ua.css` の `[dir]`） |
| `disabled` | button; input; optgroup; option; select; textarea; form-associated custom elemen | ✅ | S1 S3 G1 C1 E1（C2 I1） | 積 | — |
| `draggable` | HTML elements | ✅ | S1 S3 G1（I1） | 積 | — |
| `for` | label・output・template | ✅ | S1 S3 G1（I1） | 積 | `label` の関連づけ |
| `height` | canvas; embed; iframe; img; input; object; source (in picture); video | ✅ | B1（L8 B1） | 合成 | 寸法の提示 |
| `hidden` | HTML elements | ✅ | G1 | 合成 | `display: none` |
| `high` | meter | ✖ | S1 S2（D1 D4） | 余り | `meter` |
| `href` | a; area・base・link | ✅ | S1 S3 G1 C1 E1（C2 I1） | 積 | `:link`・移動 |
| `id` | HTML elements | ✅ | C1 | 素 | — |
| `inert` | HTML elements | ✅ | S1 S3 G1 I2（I1 I2） | 積 | — |
| `ismap` | img | ✖ | S1 S3 G1（I1） | 積 | — |
| `kind` | track | ✖ | S2（D7） | 素 | `track` |
| `label` | optgroup; option; track | ✅ | G1 G4（G3） | 余り | `option` の表示名 |
| `lang` | HTML elements | ✅ | T1 C1 E1（C2 T1） | 積 | `:lang()` |
| `loading` | iframe; img; audio; video | ✖ | S2（D7） | 素 | 遅延読み込み |
| `loop` | audio; video | ✅ | S2 M1（M1 D7） | 積 | — |
| `low` | meter | ✖ | S1 S2（D1 D4） | 余り | `meter` |
| `max` | input・meter; progress | ✅ | S1 S2（D1 D4） | 余り | `progress`・`meter`・`input` |
| `media` | link; meta; source; style | ✖ | C3 | 素 | — |
| `min` | input・meter | ✅ | S1 S2（D1 D4） | 余り | — |
| `multiple` | input; select | ✅ | B1（L8） | 余り | — |
| `muted` | audio; video | ✅ | S2（D7） | 素 | — |
| `open` | details・dialog | ✅ | G1 C1 E1（G1 C2） | 積 | `details`・`dialog` |
| `optimum` | meter | ✖ | S1 S2（D1 D4） | 余り | `meter` |
| `placeholder` | input; textarea | ✅ | G1 G4（G3） | 余り | 部品が描く |
| `popover` | HTML elements | ✅ | L6 G1 C1 E1（L6 Y7 C2） | 積 | Top Layer |
| `popovertarget` | button; input | ✅ | S1 S3 G1（I1） | 積 | — |
| `popovertargetaction` | button; input | ✖ | S1 S3 G1（I1） | 積 | — |
| `poster` | video | ✖ | S2（D7） | 素 | — |
| `readonly` | form-associated custom elements・input; textarea | ✅ | C1 E1 I3（C2 I3） | 積 | — |
| `reversed` | ol | ✅ | G1 G4（G3） | 積 | `ol` |
| `rows` | textarea | ✖ | B1（L8） | 余り | `textarea` |
| `rowspan` | td; th | ✅ | A1 A4（L5） | 積 | — |
| `selected` | option | ✖ | C1 E1（C2） | 余り | — |
| `shadowrootclonable` | template | ✖ | N4 | 新部品 | — |
| `shadowrootcustomelementregistry` | template | ✖ | N4 | 新部品 | — |
| `shadowrootdelegatesfocus` | template | ✖ | N4 | 新部品 | — |
| `shadowrootmode` | template | ✖ | N4 | 新部品 | — |
| `shadowrootserializable` | template | ✖ | N4 | 新部品 | — |
| `shape` | area | ✖ | S1 S3 G1（I1） | 積 | — |
| `size` | input; select | ✅ | B1（L8） | 余り | — |
| `sizes` | img; source・link | ✅ | S2 C3（D7 C3） | 積 | — |
| `slot` | HTML elements | ✖ | N4 | 新部品 | — |
| `span` | col; colgroup | ✅ | A1 A4（L5） | 積 | — |
| `spellcheck` | HTML elements | ✖ | S1 S2 I3（I3 D3） | 積 | — |
| `src` | audio; embed; iframe; img; input; script; source (in video or audio); track; vid | ✅ | S2 B1（D7 L8） | 積 | — |
| `srcdoc` | iframe | ✖ | N5 | 新部品 | — |
| `srclang` | track | ✖ | S2（D7） | 素 | `track` |
| `srcset` | img; source | ✅ | S2 C3（D7 C3） | 積 | 候補選び |
| `start` | ol | ✅ | G1 G4（G3） | 積 | `ol` |
| `step` | input | ✅ | S1 S2（D1 D4） | 余り | `range` |
| `style` | HTML elements | ✅ | C4 | 合成 | 要素の宣言 |
| `tabindex` | HTML elements | ✅ | I2 | 素 | — |
| `title` | HTML elements・abbr; dfn・input・link・link; style | ✅ | S1 S3 G1（I1） | 積 | ツールチップ |
| `type` | a; link・button・embed; object; source・input・ol・script | ✅ | G1 G4（G3） | 積 | `ol` の番号の型・`input` の種類（§4.3） |
| `usemap` | img | ✖ | S1 S3 G1（I1） | 積 | イメージマップ |
| `value` | button; option・data・input・li・meter; progress | ✅ | G1 G4（G3） | 余り | `li` の番号・部品の値（部品の描画） |
| `width` | canvas; embed; iframe; img; input; object; source (in picture); video | ✅ | B1（L8 B1） | 合成 | 寸法の提示（`img`・`canvas`・`video` など） |
| `wrap` | textarea | ✖ | T2 | 余り | `textarea` |

**画面の外の属性（振る舞い・資源・メタ、68 件）**: 読むコードがあるもの 8 件（`color` `form` `maxlength` `minlength` `name` `pattern` `required` `translate`）、無いもの 60 件（`abbr` `accept` `accept-charset` `action` `allow` `allowfullscreen` `as` `async` `autocapitalize` `autocomplete` `autocorrect` `blocking` `charset` `cite` `content` `customelementregistry` `data` `datetime` `defer` `dirname` `download` `enctype` `enterkeyhint` `fetchpriority` `formaction` `formenctype` `formmethod` `formnovalidate` `formtarget` `headers` `headingoffset` `headingreset` `hreflang` `http-equiv` `imagesizes` `imagesrcset` `inputmode` `integrity` `is` `itemid` `itemprop` `itemref` `itemscope` `itemtype` `list` `method` `nomodule` `nonce` `novalidate` `ping` `playsinline` `preload` `referrerpolicy` `rel` `sandbox` `scope` `shadowrootslotassignment` `switch` `target` `writingsuggestions`）。

### 4.3 イベント属性（89 件）

`on*` の属性は名前ごとのコードを持たず、まとめて受ける（`DomValues.hasEventHandlers`）。その要素をヒットテストの対象にし、値をホストへ渡す名前として扱う。JavaScript は実行しないので、全件を部分とする（素因数 I1、段は合成）。

`onafterprint` `onauxclick` `onbeforeinput` `onbeforematch` `onbeforeprint` `onbeforetoggle` `onbeforeunload` `onblur` `oncancel` `oncanplay` `oncanplaythrough` `onchange` `onclick` `onclose` `oncommand` `oncontextlost` `oncontextmenu` `oncontextrestored` `oncopy` `oncuechange` `oncut` `ondblclick` `ondrag` `ondragend` `ondragenter` `ondragleave` `ondragover` `ondragstart` `ondrop` `ondurationchange` `onemptied` `onended` `onerror` `onfocus` `onformdata` `onhashchange` `oninput` `oninvalid` `onkeydown` `onkeypress` `onkeyup` `onlanguagechange` `onload` `onloadeddata` `onloadedmetadata` `onloadstart` `onmessage` `onmessageerror` `onmousedown` `onmouseenter` `onmouseleave` `onmousemove` `onmouseout` `onmouseover` `onmouseup` `onoffline` `ononline` `onpagehide` `onpagereveal` `onpageshow` `onpageswap` `onpaste` `onpause` `onplay` `onplaying` `onpopstate` `onprogress` `onratechange` `onrejectionhandled` `onreset` `onresize` `onscroll` `onscrollend` `onsecuritypolicyviolation` `onseeked` `onseeking` `onselect` `onslotchange` `onstalled` `onstorage` `onsubmit` `onsuspend` `ontimeupdate` `ontoggle` `onunhandledrejection` `onunload` `onvolumechange` `onwaiting` `onwheel`

### 4.4 `input` の種類（22 件）

| `type` | 状態 | 部品 | 段 | 備考 |
|---|---|---|---|---|
| `button` | ✅ | S1 S2（D1 D3 D6） | 余り | — |
| `checkbox` | ✅ | S1 S2（D3 D4） | 余り | 描画の種類 `CHECKBOX`・`TOGGLE` |
| `color` | ✅ | S1 S2（D1 D3） | 余り | 色の見本 |
| `date` | ✖ | S1 S2 I3（D6 I3） | 余り | 文字の欄になる |
| `datetime-local` | ✖ | S1 S2 I3（D6 I3） | 余り | 文字の欄になる |
| `email` | ✅ | S1 S2 I3（D6 I3） | 余り | — |
| `file` | ✖ | S1 S3 G1（I1） | 積 | 選ぶ部品が無い（検証だけ） |
| `hidden` | ✅ | G1 | 合成 | `display: none` |
| `image` | ✖ | S1 S2 S3 G1（D7 I1） | 積 | 画像のボタンとして描かない |
| `month` | ✖ | S1 S2 I3（D6 I3） | 余り | 文字の欄になる |
| `number` | 部分 | S1 S2 I3（D6 I3） | 余り | 文字の欄と検証だけ（増減のボタンが無い） |
| `password` | ✅ | S1 S2 I3（D6 I3） | 余り | 伏せ字 |
| `radio` | ✅ | S1 S2（D3 D4） | 余り | 描画の種類 `RADIO` |
| `range` | ✅ | S1 S2 S3 G1（D1 D4 I1） | 余り | 描画の種類 `RANGE` |
| `reset` | ✅ | S1 S2（D1 D3 D6） | 余り | — |
| `search` | ✅ | S1 S2 I3（D6 I3） | 余り | — |
| `submit` | ✅ | S1 S2（D1 D3 D6） | 余り | 描画の種類 `BUTTON` |
| `tel` | ✅ | S1 S2 I3（D6 I3） | 余り | — |
| `text` | ✅ | S1 S2 I3（D6 I3） | 余り | `INPUT` の描画 |
| `time` | ✖ | S1 S2 I3（D6 I3） | 余り | 文字の欄になる |
| `url` | ✅ | S1 S2 I3（D6 I3） | 余り | — |
| `week` | ✖ | S1 S2 I3（D6 I3） | 余り | 文字の欄になる |

<!-- coverage:end -->

## 5. ブラウザとの差異の台帳

ブラウザ（Chrome / Edge / Firefox）の実測値と EnderFrameLib のレイアウト結果が一致しないと分かっている差異の一覧。
§1〜§4 が「何に対応しているか」を数えるのに対して、ここは「対応しているものがブラウザと同じ結果になるか」を数える。

この台帳は 3 点セットの 1 つで、1 件の差異は

1. ここ（ケース単位の実測値つき）
2. 該当コードの `LIMITATION(制約)` コメント
3. README の "Not supported"（利用者から見える差異のみ）

の 3 箇所に同じ内容で載る。規約は [CONTRIBUTING.md](../CONTRIBUTING.md) を参照。

### 仕組み

| | |
|---|---|
| コーパス | `core/src/main/resources/assets/enderframelib/preview/fidelity/cases/*.html`（索引は `cases.txt`。138 ケース） |
| ブラウザ側の期待値 | `core/src/test/resources/fidelity/expected/*.txt` |
| 台帳（機械可読） | `core/src/test/resources/fidelity/known-divergences.txt` |
| 比較 | `WebFidelityTest`（幾何は許容誤差 ±0.5px、描画順は完全一致、計算値は文字列の完全一致） |
| ブラウザ側の採取 | `/enderframe devkit` が出す `fidelity-dump.html` |

ダンプ形式は 1 行 1 要素の `<id> <x> <y> <w> <h> <z> sw=… sh=… cw=… ch=… <計算値>…`。
著者が `id` 属性を書いた要素だけを文書順に並べる。ビューポートは全ケース 320×200。
ブラウザ側は各値を `Math.round` した整数、エンジン側は丸める前の float（整数なら小数点なし）を出す。
幾何が同じなら差は 0.5px 以内に収まる。

計算値の列は、ケース全体の `<meta name="fidelity-properties">` / コメントか、要素ごとの
`data-fidelity-properties` で宣言する。`display` / `position` / `box-sizing` / `overflow` は常に出る。
`opacity` / `transform` / `color` のような値は空白を含む（`rgb(10, 20, 30)` /
`matrix(1, 0, 0, 1, 0, 0)`）ため、空白・引用符・バックスラッシュを含む値は二重引用符で包む。
ブラウザ側（`fidelity-dump.html` の `formatValue`）とエンジン側（`FidelityDumper.quoteValue`）は
同じ規則で、`FidelityDumper.splitFields` が引用符の内側の空白を保ったまま列に分ける。
宣言した列が期待値に 1 つも無い場合は、比較が空回りするので `WebFidelityTest` が落とす。

`z` は描画順の列で、要素の矩形の**中心**で、その要素より上に描かれている id 付き要素の数
（0 = 最前面）。中心が自分に当たらない（大きさ 0・ビューポート外・祖先の `overflow` で
切られている）ときは -1。ブラウザ側は同じ点の `elementsFromPoint`、エンジン側は
`FidelityDumper.paintOrder`（描画と同じ並べ替え）から数える。大域的な順位にしないのは、
重ならない要素どうしの前後がブラウザから観測できないため。
行に分かれたインラインボックスは、矩形が断片を囲む矩形（`getBoundingClientRect` と同じ）で、点には断片で
当たる（断片の間の隙間には当たらない）。

台帳に無い差異が出ればテストは**回帰**として落ち、台帳にあるのに一致した差異も
**台帳が古い**として落ちる。後者が各フェーズの完了条件になる。

```bash
./gradlew :core:test --tests '*WebFidelityTest'
./gradlew :core:test --tests '*WebFidelityTest' -Dfidelity.dump=true   # 現状の出力を build/fidelity へ
```

ブラウザ側は `fidelity-dump.html` を開いて「測定する」を押すか、ヘッドレスで採る
（`?auto=1` で自動実行し、結果は `<pre id="efl_result">` にも入る）:

```bash
chrome --headless --disable-gpu --hide-scrollbars --virtual-time-budget=8000   --dump-dom "file:///<gameDir>/enderframe_devkit/fidelity-dump.html?auto=1"
```

現在の期待値は Chromium の実測（Edge 155 ヘッドレス。F1 時点で Chrome と Edge が同値であることを確認済み）。
W6 で ua.css を HTML 標準の既定値に置き換えたときに全ケースを採り直した（`body` の margin 8px で 112 ケースが動いた）。

コーパスを書くときの約束:

- **字幅に依存させない。** 寸法は明示し、インラインブロックを並べる行は `font-size: 0` にして
  字幅と strut を消す（`font-size: 0` の行で strut の高さを測るケースだけは例外）。
- **ケースは `body` の中身として書く。** ブラウザ側は `<html><head><style>ua.css</style></head><body>` で包み、
  エンジン側はパーサが html / head / body を暗黙に補う（W7。W6 では `FidelityDumper` が包んでいた）ので、
  両側とも ua.css の `body { margin: 8px }` が効く。ua.css はブラウザ側では作者スタイルとして当たるが、
  W6 以降は HTML 標準の既定値と同じなので、ブラウザ自身の UA と食い違わない。
- **表の行に id を付けない。** Chromium は `table-row` をヒットテストしないので、行の `z` が
  常に -1 になる（行の幾何はセルから分かる）。
- **インラインボックスには縦の padding か border を付ける。** `font-size: 0` の行では内容領域の高さが 0 で、断片が
  すべて高さ 0 だと `getBoundingClientRect` は断片の和ではなく最初の断片を返す（CSSOM View）。
- **インラインボックスの装飾を次のブロックにはみ出させない。** Chromium の `elementsFromPoint` は、後のブロックの
  背景を前のブロックのインライン内容より上として返す（描画の順とは逆）ので、重なると `z` が描画順と食い違う。
  行の間に余白を入れる。中心が行ボックスの境目にちょうど乗るケースも避ける。

### 測れていること / 測れていないもの

F2 で**フォント指標に依存しないテキストの幾何**が入った。
行送り（`line-height` が長さ指定のとき）・強制改行の行数・`white-space: pre` の
行分割は、グリフの送り幅に左右されないのでブラウザと直接突き合わせられる。
コーパスはいまも字幅に依存しない書き方を守る（下の「コーパスを書くときの約束」）。

#### 描画（ピクセル）の差で、コーパスでは測っていないもの

コーパスは矩形・描画順・計算値を比べるので、塗りそのものの差は載らない。次は実機（ゲーム内）で確かめている既知の差で、
`known-divergences.txt` には載せない（測れていない）。README の "Not supported"（Clipping under rotation or scaling）と同じ内容。

- **回転・拡縮した項目に掛かる、回転・拡縮の違いを持つクリップの祖先。** クリップは祖先ごとの連鎖（`ClipRect.chain`）で持ち、
  変形のある項目だけ描画器（`ItemClips`）が持ち主の姿勢で 1 つずつ項目の空間へ直して当てる。平行移動だけの違い（動くレールの中の
  `overflow`、同じ向きで動く持ち主）は矩形のずらしで正確。回転・拡縮の違いは、シェーダーが正確に当てるのは **1 つ**
  （角丸のあるものを優先し、内側）だけ。残りは、持ち主が回っていなければシザー（軸平行の矩形。角丸は落ちる）、回っていれば当てない。
- **シェーダーを通らないもの（文字・画像・3D など）。** 上の違いのクリップは、軸平行ならシザーの矩形だけで切る（角丸の祖先の角が丸くならない）。
- **世界の中の面（ブロック・ホログラム・手持ち）。** シザーを使えないので、連鎖のうち平行移動だけの違いの部分だけが当たる。
- 直すには、文字・画像もシェーダーで描くか、ステンシルでクリップする必要がある。

#### コーパスの外でブラウザと突き合わせているもの

コーパス（id 付き要素の矩形・描画順・計算値）とは別に、次のテストが Chrome（Windows）の実測を期待値に持つ。
システムの書体で組むものは Windows でだけ走り、Chrome が使った書体が無い環境では該当の行を飛ばす。

| テスト | 期待値 | 比べるもの |
|---|---|---|
| `ChromeTextMetricsParityTest` | `core/src/test/resources/fonts/chrome-win-ja-text-metrics*.txt` | システムの書体での文字列の幅と縦の寸法（書体・太さ 100〜900・斜体・16 / 13px・総称ファミリ・字単位の代替、詰めの有無） |
| `ShowcaseChromeParityTest` | `core/src/test/resources/showcase-chrome/showcase-*.txt` | `showcase.html` の要素の矩形（854×480・1366×768・1920×1080・2560×1440） |
| `ShowcaseWebComparisonTest` | テスト内の実測値 | 854×480 の字幅に依存しない幾何と、字幅の違う書体での重なり・はみ出しの無さ |
| `ToggleBaselineTest` | `core/src/test/resources/inline-chrome/` | チェックボックス・ラジオ・range を含む行の高さと位置 |
| `FieldsetLegendChromeParityTest` | `core/src/test/resources/fieldset-chrome/` | `legend` を枠線に重ねる配置 |
| `HtmlTreeConstructionTest` | テスト内の木 | HTML のツリー構築（下記） |
| WPT の採用ケース | `core/src/test/resources/wpt/manifest.json` | DOM・UI Events・CSS の振る舞い（38 ケース。dom 22・uievents 4・css 12、台帳 0 行） |

矩形のコーパスの外で、**HTML のツリー構築**もブラウザと突き合わせている（W7）。
`HtmlTreeConstructionTest` の各ケースは、入力を Edge 155 の `DOMParser`（文書）と innerHTML（断片。文脈は
`body` / `tbody` / `tr` / `template`）に通して書き出した木を期待値にしている（暗黙の html / head / body・
暗黙終了・暗黙の `tbody` / `tr` / `colgroup`・表の前に出される要素と文字・文字参照）。
書式要素の再構築（`<p><b>x</p>y` の 2 つ目の `b`）と adoption agency も同じテストで固定する。
`<template>` は content の子を書き出す（要素の子ではない）。
属性値の中の `;` の無い文字参照は仕様に従う。Chromium は同じ属性に `&amp;` があると `&copy=` のような
名前も解く（仕様では `=` が続けば解かない）ので、そのケースは期待値にしていない。

測れていないのは次の 2 つ。

- **コーパスでのグリフの送り幅に依存する幾何。** テキストは既定でシステムの書体（`SystemFonts`）と `@font-face` の TTF / OTF
  （`WebFonts`）で組むので、Windows では上の表のテストが Chrome と同じ書体で比べている。ただしコーパスは OS をまたいで回すため
  字幅に依存させず、Minecraft のビットマップ書体（`minecraft:*` と TTF / OTF 以外の `@font-face`）で組む文字はブラウザと原理的に一致しない
  （下の「意図的に違うもの」）。
- **操作感。** 状態・入力・アニメーションは別の軸で、ここでは測っていない（`AnimationTestSiteParityTest` は
  幾何・スタイルの読み込み・アニメーションの指定の解決までを見る）。

### 意図的に違うもの（台帳に載せない差）

以下は `font-family` が Minecraft のビットマップ書体に解決されたとき（`minecraft:default` などを指定したときと、
TTF / OTF 以外の `@font-face` で登録した書体）だけの話。システムの書体と `@font-face` の TTF / OTF で組む文字には当てはまらない。

- **`font-size` の意味。** Minecraft のフォントは素のサイズで ascent 7px /
  descent 2px（行高 9px）。これを **1em = 9px** と見なしている
  （`BitmapFontFace.MC_UNITS_PER_EM`）。`font-size: 16px` でキャップハイト 12.4px /
  x ハイト 8.9px になり、ブラウザの一般的な UI フォント（16px でそれぞれ約
  11.5px / 8.3px）とほぼ重なる。F2 以前は 1em = 12px 相当（測定の `16/12` と
  描画の `/12`）で、同じ `font-size` でもブラウザより 3 割小さく出ていた。
  グリフの形が違うので文字幅そのものは一致しない。
- **`line-height: normal`。** ブラウザは書体の指標から決める（UI フォントで 1.15 前後）。
  Minecraft のフォントは行間を持たないため、UA 水準の行間 0.15em を
  `BitmapFontFace.MC_LINE_GAP_RATIO` として与え、`normal` = 1.15 にしている。
  F2 以前は 1.375 の固定値だった。

### 既知の差異（19 件）

ほとんどは R0 で測定を拡張し、計算値の列（`display` / `position` / `box-sizing` / `overflow` と、
ケースが宣言した `opacity` / `transform` / `color` など）と
スクロール量（`scrollWidth` / `scrollHeight` / `clientWidth` / `clientHeight`）を
ブラウザ実測と突き合わせるようにしたことで、新たに観測された差異。
計算値はいずれも完全一致しており（`computed-values` が `opacity` / `transform` / `color` を固定する）、
差はスクロールバーの有無によるクライアント幅とリストマーカーの行高に由来する。
相殺されたマージンの scrollHeight への算入は R5（Phase 2）で一致させた（`margin-collapse-bottom`）。
`pseudo-lang-dir-defined#e.x` だけは R4 で足したケースで見えた差（`direction` が未対応）だったが、Phase 4（2026-10-26）で `direction` に対応して解消した。

#### R5（CSSOM / CSSOM View・スクロール）
- `flex-column-overflow#scroller.scrollWidth`: ブラウザ 85 / エンジン 100（スクロールバー表示による clientWidth/scrollWidth の縮小）
- `flex-column-overflow#scroller.clientWidth`: ブラウザ 85 / エンジン 100（スクロールバー表示による clientWidth の縮小）
- `flex-column-overflow#content.w`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）
- `flex-column-overflow#content.scrollWidth`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）
- `flex-column-overflow#content.clientWidth`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）
- `overflow-size#scroller.scrollWidth`: ブラウザ 85 / エンジン 100（スクロールバー表示による clientWidth/scrollWidth の縮小）
- `overflow-size#scroller.clientWidth`: ブラウザ 85 / エンジン 100（スクロールバー表示による clientWidth の縮小）
- `overflow-size#content.w`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）
- `overflow-size#content.scrollWidth`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）
- `overflow-size#content.clientWidth`: ブラウザ 85 / エンジン 100（スクロールバーの内側での子の % 幅縮小）

#### R4（セレクタ・リストマーカー）
- `list-basic#list.scrollHeight`: ブラウザ 44 / エンジン 40（::marker の配置と行高によるリストの scrollHeight の差）
- `list-basic#a.scrollHeight`: ブラウザ 24 / エンジン 20（::marker の配置と行高による項目の scrollHeight の差）
- `list-basic#b.scrollHeight`: ブラウザ 24 / エンジン 20（::marker の配置と行高による項目の scrollHeight の差）
- `list-nested#outer.scrollHeight`: ブラウザ 44 / エンジン 40（::marker の配置と行高によるリストの scrollHeight の差）
- `list-nested#a.scrollHeight`: ブラウザ 44 / エンジン 40（::marker の配置と行高による項目の scrollHeight の差）
- `list-nested#inner.scrollHeight`: ブラウザ 24 / エンジン 20（::marker の配置と行高によるリストの scrollHeight の差）
- `list-nested#b.scrollHeight`: ブラウザ 24 / エンジン 20（::marker の配置と行高による項目の scrollHeight の差）
- `list-ordered#a.scrollHeight`: ブラウザ 24 / エンジン 20（::marker の配置と行高による項目の scrollHeight の差）

#### R7（テキストと国際化）
- `forced-line-breaks#box.scrollHeight`: ブラウザ 62 / エンジン 60（強制改行の末尾行送り・ベースラインの 2px の差。原因は、行の高さ 20px より高い書体の内容領域（Noto Sans JP の ascent + descent = 24px）の下端がスクロール範囲に入ること。エンジンは Phase 4 で内容領域を算入するようにしたが、このコーパスの測定は書体を持たない `FontResolver.FALLBACK` なので 60 のまま。システムの書体では `DirectionLayoutTest` が固定している）

### 一致しているもの（回帰の番人）

次のケースは現状ブラウザと一致しており、台帳に行が無い。崩すとテストが落ちる。

- **block**: 縦積みと `margin-top`（`block-stacking`）、`box-sizing`、隣接兄弟と末子の
  マージン相殺（`margin-collapse` / `margin-collapse-bottom`）、空の箱を貫通する相殺、
  float（左右・折り返し・`clear`・BFC による包含と回避・通常フローより上に描かれること）、BFC（`display: flow-root`・
  `overflow: hidden`）が子のマージン貫通を止めること、インラインとブロックが混ざったときの
  匿名ブロック、負のマージン、
  `margin: auto` の水平中央寄せ、`min-*` / `max-*`、% height・% 余白・% padding、
  stretch された flex / grid アイテムの中の % height、
  `calc()`、`rem`、`vw` / `vh`、`em` の継承（算出値の px を継承する）、`font-size` の `vw`、
  `inherit` / `initial`
- **inline**: インラインブロックの横並びと折り返し・ベースライン揃え、`text-align`、
  長さ指定の `line-height`、`<br>` の強制改行、`white-space: pre`、`inline-flex` が
  前のインライン内容と同じ行に並ぶこと、インラインブロックのマージン、`text-indent`、
  `vertical-align`（top / bottom / middle / 長さ）、行の strut、`nowrap`、インラインボックスの
  開始端・終了端の装飾と行をまたぐ断片、上下の装飾が行を広げないこと、`<br>` で区切る shrink-to-fit の幅
- **flex**: `flex: 1` の等分と `flex-grow` の比、`flex-basis`（固定・%）、
  `justify-content`（5 種）、`align-items` / `align-self`（`baseline` を含む）、`flex-wrap` /
  `wrap-reverse`、`align-content`、`gap`、縦 flex の stretch と `justify-content`、`order`、
  `*-reverse`、`*-reverse` でも反転しない `left` / `right` / `start` / `end`、`column` + `wrap` の列と幅、auto マージン、縮小と `max-width` での停止、`min-width: auto`、スクロールコンテナの
  最小高さ 0、`display: contents` の子が祖父の flex アイテムになること
- **grid**: `fr`、`minmax()`、`gap`、自動配置と暗黙の行・列、`span`、負の線番号、名前付きの線、
  `grid-template-areas`、`repeat(auto-fill)`、`grid-auto-flow: column` / `dense`、`auto` トラック、
  `justify-items` / `align-items` / `*-self`、`justify-content`
- **table**: `display: table-*` の列幅（セルの幅の最大と、表の幅の余りの配分）、行の高さを
  セルの最大に揃えること、`table-cell` だけの並びに補われる匿名の表と行、`table-layout: fixed`、
  `colspan` / `rowspan`、`border-collapse`
- **list**: `ul` / `ol` の字下げと `li` の積み方、入れ子、`dl` / `dt` / `dd`（ua.css の HTML 標準の既定値）
- **position / overflow**: 絶対配置の包含ブロックと shrink-to-fit、静的位置、両側の inset による
  寸法と、それが子の % height の基準になること、padding box 基準の %、`position: relative` が後続を動かさないこと、`position: sticky`、`position: fixed`、
  `overflow: hidden` のクリップ、スクロールコンテナの寸法
- **z-order**: 文書順、位置指定要素どうしの `z-index`、flex アイテムの `z-index`、
  通常フローのブロックより下に描かれる負の `z-index`、後続の通常フローのブロックより上に描かれる位置指定要素、
  スタッキングコンテキストが中の `z-index` を閉じ込めること、コンテキストの中の負の `z-index` が親の背景より
  上に描かれること、位置指定されていないブロックの `z-index` が効かないこと、`opacity` / `transform` が
  コンテキストを作ること、`transform` を持つ箱が絶対配置の包含ブロックになること
- **computed / modern-css**: 計算値の `opacity` / `transform` / `color`、`@layer` の順序と `!important` の反転・
  入れ子と無名の層、CSS ネストとその詳細度、`@container` の幅の問い合わせと名前付きコンテナ・コンテナ単位、
  `:has()`、`:nth-child(An+B of S)`、フォームの状態の擬似クラス、`:lang()` / `:dir()` / `:defined` の照合、
  `round()` / `mod()` / 三角関数、`lh` / `rlh` / `cap` / `svh` などの単位、`@property` で登録した型付きの
  カスタムプロパティ

## 6. 更新のしかた

- **作り直す**: `.\gradlew.bat :core:compileJava` の後に `python scripts/gen-coverage.py`。分母（mdn/data の `css/*.json`・WHATWG HTML の
  索引と `input` の節）は `build/coverage-data` に置き、無ければ取る。取り直すときは `--refresh`。
- **分類を直す**: 部品・描画の単位と式・相互作用の種類・機械で判定できない状態は `scripts/coverage/classify.py` に書く。登録済みのロングハンド・
  標準のセレクタ・関数・要素のどれかが分類に無いと、生成は止まる（足し忘れを見つけるため）。`classify.UNREAD`（読み手が無い）に挙げた
  プロパティを読むコードが現れたときも止まる。
- **プロパティを足したら**: 宣言の表（`core/src/cssgen` の `PropertySpecs`。登録表・定数・スタイル群・公開 API はビルドが生成する）へ足し、`classify.PROPS` に種類・部品を書いて作り直す。種類は「主に効く道」で決める。
  迷ったら、値が変わったときに測り直す範囲（自分だけ・兄弟・包含ブロック・全体）で決める。
- **新しい種類の相互作用・新しい部品**（§2 の C の段・新部品）を足したら、`classify.KINDS`・`classify.PRIMES` に行を足す。記憶の鍵
  （計画書 §2.3）を増やすことと同じなので、計画書の段として扱う。
- **描画の式を足す・直す**: 機能の画素の式は `PaintCostFormulaTest`（`core/src/test/java/com/nishiyu/enderframelib/core/paint/software/`）に
  式のメソッドと確かめる組を書き、`.\gradlew.bat :core:test --tests '*PaintCostFormulaTest'` で実測と画素 1 つまで一致させてから、
  `classify.DRAW_FORMULAS` に行を足す（式の欄はテストのメソッド名。無いと生成が止まる）。式を探すときは描画器の集計 `PaintTally`
  （`new PaintTally().attach(backend)` で描画器の診断の口に付ける）で寸法と値を変えて測り、結果の表は `build/paint-cost/` に出る。描画の命令や近道を変えて式が外れたら、
  式と §2.3 を直す（式が外れたこと自体が、費用の形が変わった知らせ）。
- **部品の分け方を確かめる**: 部品を足す・割るときは、先に `DeclarationRewriteTest` に組（A: 調べる機能、B: 他の部品だけで書いた文書、
  寸法や値を変えた族）を足して確かめてから `classify.PRIMES`・`classify.COMPOSITE_SYMBOLS` を直す。§2.7 の表はテストの組を読んで作る。
  B はレイアウトの結果を見ずに書く（見て書いた値は 1 枚を真似るだけで、割れることを示さない）。結果は `build/declaration-rewrite/` に出る。
- **判定の限界**: 「効く」は読むコードの有無で、値ごとの正しさは見ていない。正しさは WPT（常時回すスモークの組 `WptSmokeTest` と段の全件 `:core:wptTiers`）と §5 で見る。
  名前を組み立てて読むもの（論理プロパティ・小文字にして読む関数）は検索で当たらないので、`classify.py` に規則か上書きとして書く。
