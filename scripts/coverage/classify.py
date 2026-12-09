"""対応表の手で決める部分: 描画の素因数（画素の単位と機能の式）、部品（機能の分け方）と各機能の部品・相互作用の種類・状態の上書き。

機械で決められること（分母・登録の有無・セレクタが読めるか・名前の参照の有無）は detect.py が持つ。ここに書くのは
「どの部品に割れるか」と、機械の判定では足りない状態（読めるが効かない・名前を組み立てて読む など）だけ。
描画の式の正しさは PaintCostFormulaTest、部品の分け方の正しさは DeclarationRewriteTest が確かめる。
"""

# ---- 素因数（描くときの単位: px の矩形と画素）。式は core/src/test/java/.../paint/software/PaintCostFormulaTest.java が確かめる

# 画素の単位: (名前, 1 画素の仕事, 重さ)。重さは 1 画素の仕事の目安（時間の主張ではない。時間は交互 A/B で測る）
PIXEL_UNITS = [
    ('FILL_ROW', '色を行ごとに埋める（被覆が 1 と分かっている内側。距離を測らない）', '最も軽い（配列を埋めるだけ）'),
    ('FILL_SHADED', '画素ごとに形の距離・色の関数・切り抜きの被覆を評価して重ねる（縁・角・影・回転）', '重い（1 画素ごとに逆変換と距離）'),
    ('FILL_SKIPPED', '命令の範囲の中で何も書かないと分かっている画素（影や角丸の枠の穴・斜めの姿勢で描く範囲に触れない外接矩形の隅）', '無し（飛ばすだけ）'),
    ('GRADIENT', 'グラデーションの色を画素ごとに求めて重ねる（斜めの姿勢では描く範囲に触れる画素だけ）', '中（行ごとに色が決まる向きは軽い）'),
    ('GLYPH', '字形の画像の被覆を色に変えて重ねる', '軽い（表を引くだけ）'),
    ('LAYER', '層（別の画素の板）に描いた範囲を親へ重ねる（不透明度・混合）', '中（1 画素を読んで重ねる）'),
    ('FILTER', '層にフィルタを掛ける（ぼかしは 2 回の通過 × (2⌈3σ⌉+1) 個の重み × 4 色）', 'ぼかしは σ に比例して重い'),
    ('CLIP', '層を形で切り抜く', '中'),
    ('MASK', '層にマスクの α を掛ける', '中'),
    ('BACKDROP', '背景を読んでぼかす（backdrop-filter）', '重い'),
]

# 機能の式: (機能, CSS, 命令, 画素の式, 確かめるメソッド)。w・h は箱（border-box）の幅・高さの device px、位置は整数、等倍
DRAW_FORMULAS = [
    ('背景（単色）', '`background-color`', '塗り 1', 'FILL_ROW = (w−2)(h−2)、FILL_SHADED = (w+2)(h+2) − FILL_ROW（縁の 2px の帯だけ評価）', 'fill'),
    ('角丸の背景', '`border-radius: r`（円の角）', '塗り 1', '背景の FILL_ROW から四隅の d(r) を評価へ移す（d(r) は r だけで決まる: r=4 で 4、12 で 76、15 で 136）', 'cornerLoss'),
    ('グラデーション', '`background-image: linear-gradient()`', 'グラデーション 1', 'GRADIENT = (w+2)(h+2)', 'checks'),
    ('実線の枠線', '`border: b solid`', '塗り 4（辺ごと）', '外形 W = w+2b・H = h+2b として、全体 2(W+2)(b+2) + 2(b+2)(H+2)。幅 3px 以上の辺は FILL_ROW = 2(b−2)(W−2 + H−2)、残りは評価', 'border'),
    ('輪郭線', '`outline: o solid`', '塗り 4', '実線の枠線の式で b = o（箱の外側に出る）', 'border'),
    ('角丸の枠線', '`border: b solid; border-radius: r`', '塗り 1', '全体 (w+2b+2)(h+2b+2)。FILL_ROW = 輪の行ごとの区間の和（外の角丸の被覆率 1 の内側から穴の縁が届く範囲を抜いた所。4 辺が同じ色なので単色の輪。M3e-3）、FILL_SKIPPED = (w−2)(h−2) − d(r−b)（内側の穴）、残りは評価', 'ring'),
    ('影（ぼかし）', '`box-shadow: 0 0 s`', '塗り 1（＋背景）', '範囲 (w+2⌈1.5s⌉)(h+2⌈1.5s⌉)。箱の内側 (w−2)(h−2) は FILL_SKIPPED、残りは全て評価', 'shadow'),
    ('影（広がりだけ）', '`box-shadow: 0 0 0 sp`', '塗り 1（＋背景）', '外形 W = w+2sp・H = h+2sp として全体 (W+2)(H+2)。箱の内側 (w−2)(h−2) は FILL_SKIPPED、FILL_ROW = 2(sp−2)(W + h)（上下と左右の帯）、残りは評価', 'spread'),
    ('単体の不透明度', '`opacity`（子の無い箱）', '0（塗りの命令の不透明度に畳む）', '層を作らない。背景の式のまま', 'checks'),
    ('ぼかしのフィルタ', '`filter: blur(σ)`（σ < 12）', '層 1・フィルタ 1', 'FILTER = (w+2)(h+2)（入る範囲）、LAYER = (w+4+6σ)(h+4+6σ)（3σ+1 広がって重なる）', 'blur'),
    ('切り抜き', '`clip-path`', '層 1', 'LAYER = CLIP = (w+2)(h+2)', 'layered'),
    ('混合', '`mix-blend-mode`', '層 1', 'LAYER = (w+2)(h+2)', 'layered'),
    ('マスク', '`mask-image`', '層 2（中身とマスク）', 'LAYER = MASK = (w+2)(h+2)、マスクの画像の分（グラデーションなら GRADIENT = (w+2)(h+2)）', 'layered'),
    ('回転', '`transform: rotate(θ)`', '塗り 1', '範囲は (w+2)×(h+2) を回した外接矩形。画素の正方形が (w+2)×(h+2) を回した四角形（描く範囲）に触れない隅は FILL_SKIPPED。内側の矩形 [e, w−e]×[e, h−e]（e = 0.503）を回した四角形に中心が入る画素は FILL_ROW（≈ (w−1)(h−1)）、残り（縁の帯。周 × 約 2.2px）は評価', 'rotated'),
    ('回転したグラデーション', '`linear-gradient()` ＋ `rotate(θ)`', 'グラデーション 1', '回転と同じ描く範囲に触れる画素が GRADIENT、外接矩形の隅は FILL_SKIPPED', 'rotatedGradient'),
    ('文字', '文字の節', '字形 1 / 見える字', 'GLYPH = 字形の画像の面積の和（書体のデータで決まる）', 'textCostsOneGlyphCommandPerVisibleCharacter'),
]

# d(r) の閉じた式（形の値 Ring の円の角の行ごとの区間の規則）
CORNER_LOSS = 'd(r) = 4 · Σ_{j=1}^{⌈r−1.5⌉} (⌈r − √((r−0.503)² − (r−j−0.5)²) − 0.499⌉ − 1)'

# 測って分かった、速さと予測に効くこと
FINDINGS = [
    '**単体の `opacity` は 0 画素**: 子の無い箱の不透明度は塗りの命令に畳み、層を作らない。層ができるのは子を持つ箱の不透明度・フィルタ・切り抜き・マスク・混合だけ。',
    '**回転も内側は行ごとに埋める**（M3e-1 で直した）: 前は軸に平行でない姿勢で近道が効かず、外接矩形の全画素で距離を測っていた（90° でも）。'
    '今は近道の領域を画面へ写した四角形と行の交点で区間を求め、評価は縁の帯だけ（式は `rotated`）。',
    '**斜めの姿勢は外接矩形の隅を触らない**（M3e-2）: 命令の範囲は、画素の正方形が局所の範囲を写した四角形に触れる画素（軸平行の姿勢の外接矩形と同じ規則）。'
    '前は外接矩形の全画素でシェーダーを呼び、30° の箱では範囲の約半分（隅）が 0 を返す評価だった。199×116 の箱を 39° 回した塗りの評価は 28,050 → 1,396 画素（周 × 約 2.2px）。'
    '拡大した画像は貼った範囲の外へ半テクセルにじむので、斜めの姿勢でだけ余白に端の色の帯が出ていた（不具合。範囲が切るので直った）。',
    '**広がりだけの影は箱の内側を描かない**（M3e-1 で直した）: 前はぼかしの無い外側の影を箱を広げた矩形の塗りで描き、箱の下 (w−2)(h−2) を'
    '重ね塗りしていた。背景が透明・半透明の箱では影が箱の内側に見えていた（仕様は枠線ボックスの外だけ）。今はぼかした影と同じく箱を穴として飛ばす。',
    '**ぼかしは面積 × σ**: `filter: blur(σ)` の層は 3σ+1 広がり、計算は 2 回の通過で 1 画素あたり 2⌈3σ⌉+1 個の重み（σ ≥ 12 は箱ぼかし 3 回で σ に依らない）。`box-shadow` のぼかしは層を作らず、1.5s 広げた範囲を 1 回評価するだけで軽い。',
    '**層の効果は描いた範囲をもう一度触る**: `clip-path`・`mix-blend-mode`・`mask-image` は中身を層に描き、効果で 1 回、親へ重ねるので 1 回、同じ範囲の画素を触る。',
    '**角丸の費用は半径だけで決まる**: 四隅の d(r) 画素が評価に回るだけで、箱の大きさに依らない（r=15 で 136 画素）。',
    '**細い枠線は全画素が評価**: 幅 2px 以下の辺は内側が無いので、4 命令の全画素で距離を測る（費用は周の長さ × (b+2)）。',
]

# まだ式にしていないもの
NOT_YET = [
    '式から見つけた残りの近道（形を輪の値にして枠線の命令をまとめる・層の効果の通過をまとめる・費用の見積もりを画素を変えない判断に使う）は計画書 §3.5b の M3e-3・M3e-5・M3e-6、下の式の範囲の広げ方は機能拡張の計画書の P8f-9（GA の後）',
    'px の矩形（段 1）を px の入力から求める式: レイアウトそのもの（`(BoxNode, ConstraintSpace) → LayoutFragment`）が式で、結果は既に px。'
    '機能ごとの「何個の矩形を作るか」（無名の箱・行の箱・断片の数）はまだ数えていない',
    '点線・破線の枠線（点の数が周の長さで決まる）、画像（拡大縮小の標本化）、`backdrop-filter`、σ ≥ 12 のぼかし',
    '回転以外の変形・3D・小数の位置・等倍でない表示（device px が CSS px の倍数でないとき）',
    'GPU の描画器（命令は同じ単位に割れるが、画素の仕事は GPU が持つ）',
]

# 部品の記号 → 描くときの単位（§3 の表の「描くときの単位」の欄）
SYMBOL_UNITS = {
    'D1': 'FILL', 'D2': 'GRADIENT・FILL', 'D3': 'FILL（辺ごと）', 'D4': 'FILL_SHADED（角）', 'D5': 'FILL（影）', 'D6': 'GLYPH',
    'D7': 'FILL_SHADED（画像の標本化）', 'Y1': 'FILL_SHADED（回転）', 'Y2': 'LAYER（子があるとき）', 'Y3': 'LAYER・FILTER',
    'Y4': 'CLIP', 'Y5': 'LAYER・MASK', 'Y6': '範囲のずらし', 'Y7': '順序だけ', 'T1': 'GLYPH・px の矩形',
}
PX_RECT_PARTS = {'B1', 'A1', 'A2', 'A3', 'A4', 'L1', 'L2', 'L3', 'L4', 'L5', 'L6', 'L7', 'L8', 'L9', 'T1', 'T2', 'T3', 'G1', 'G2', 'G3', 'G4'}


def draw_units(symbols):
    """部品の記号の列 → 描くときの単位（画素の単位か、px の矩形か、画素を持たない）。"""
    out = []
    for s in symbols.split():
        u = SYMBOL_UNITS.get(s)
        if u is None and (s in PX_RECT_PARTS or s.startswith('N')):
            u = 'px の矩形'
        if u and u not in out:
            out.append(u)
    return '・'.join(out) if out else '画素なし（値を決めるだけ）'


# ---- 部品（機能の分け方。部品ではない）。検証は core/src/test/java/com/nishiyu/enderframelib/wpt/DeclarationRewriteTest.java（画素の組の族）
#
# 部品は 2 層: 画面の部品（出力の 1 画素を決める演算。ソフトウェア描画の唯一の書き込み
# paint(pose, 範囲, clip, opacity, shader) と層の合成に当たる）と、規則の部品（入力から画面の部品の引数を決める関数）。
# 検証で割れなかった（組の族のどこかで違った）か、静的な書き換えが無いと論証できたものだけを部品とする。

PRIMES = [
    # (記号, 層, 名前, このエンジンでの型, ある, 根拠)。根拠の「証拠」は PrimeReductionTest の割れなかった組、「論証」は組が作れない理由
    ('S1', '画面', '被覆（形: 塗る範囲の割合）', '`PaintOp` のシェーダーの被覆・`SoftShapes`・`Clip.coverage`・`GlyphOp`', True,
     '論証: 矩形・角丸・円・パス・字形・切り抜きはどれも「点が内側にある割合」。円 = 角丸（CIRCLE=ROUNDED）、枠線 = 矩形 4 枚（D3=D1x4）'),
    ('S2', '画面', '色の源（局所座標 → 色）', '`Shader`・`ShaderGradient`・画像の標本化', True,
     '論証: 単色・グラデーション・画像は全て座標から色を返す関数（D1<D2、D7=D2）'),
    ('S3', '画面', '姿勢（変形の行列）', '`Matrix2D`（`pose`）', True,
     '論証: 回転・拡大は他の部品で書けない（平行移動だけは相対配置と一致: Y1translate=L6）'),
    ('S4', '画面', 'ぼかし（畳み込み）', '`LayerFx` の blur', True, '論証: 近傍の画素を混ぜる演算は 1 画素ごとの演算で書けない'),
    ('S5', '画面', '色の行列（画素ごとの色の写像）', '`FilterOp` の色の関数', True,
     '論証: opacity()・grayscale・saturate などは全て 1 画素の色の 1 次の写像（Y2=Y3、Y3gray=Y3sat）'),
    ('S6', '画面', 'まとめて合成（層を括って演算子で重ねる）', '`CpuRaster` の層・`BlendMode`', True,
     '証拠: 層の opacity ≠ 子ごとの opacity（S6group!=each）'),
    ('B1', '規則', '箱の幾何（寸法・余白・枠の幅・内側の余白）', '`ConstraintSpace`・`LayoutFragment`', True,
     '論証: 全ての書式文脈の入出力の単位。置換要素の内在の寸法もこれに割れる（L8=B1）'),
    ('A1', '規則', '軸の分配（並べて残りを配る）', '`BlockFlow`・`FlexFlow`・`GridTracks`・`TableColumns` の共通の部分', True,
     '論証: ブロック = 縦の flex（L1=L3col）、flex: 1 = 1fr（L3=L4）、固定の表 = 等分の grid（L5fixed=L4）で、4 つの書式文脈に共通する'),
    ('A2', '規則', '伸縮と折り返し（flex の反復）', '`FlexLines`', True,
     '証拠: 折り返す flex ≠ grid の自動配置（L3wrap!=L4）。行の切れ目が測った寸法に依る'),
    ('A3', '規則', 'トラックの大きさ決めと配置（grid）', '`GridTracks`・`GridPlacement`', True, '論証: 2 次元の配置と、内容に依るトラックの寸法の反復'),
    ('A4', '規則', '表の列幅（自動）', '`TableColumns`', True, '証拠: 自動の表 ≠ auto の grid（L5auto!=L4）'),
    ('L6', '規則', '流れの外の配置（包含ブロック・アンカー）', '`OutOfFlow`・`Anchors`', True, '論証: 祖先（親とは限らない）の箱へ飛ぶ'),
    ('L7', '規則', 'float の除外', '`Floats`', True,
     '論証: 除外の領域が後ろの箱の行の幅を変える。位置がレイアウトの結果なので静的に書き換えられない'),
    ('L9', '規則', '断片化（multicol。改ページは無い）', '`Multicol`（列ごとの断片。M3c）', True, '論証: 箱を途中で切って次の断片へ続ける。他の部品はどれも箱を割らない（1 つの箱に断片が複数）'),
    ('T1', '規則', '字形の整形（書体・字送り）', '`TextRun`・`text.font`', True, '論証: 文字列 → 字形の列は書体のデータに依る'),
    ('T2', '規則', '行分割（改行の機会）', '`InlineLineBuilder`', True, '論証: 切れ目が測った字の幅に依る（A2 と同じ理由で静的に書き換えられない）'),
    ('T3', '規則', '双方向（bidi）', '`InlineFlow` の向き', True, '論証: Unicode の双方向のアルゴリズムで並びを入れ替える'),
    ('G1', '規則', '箱の木の書き換え（要素・無名の箱・疑似要素・重なりの木）', '`BoxTreeCompiler`・`PseudoBoxes`・`StackingKind`', True,
     '論証: DOM → 箱の木の写像。無名の箱 = 明示の要素（G2=G1）、::before = 要素の文字（G3=G1）、z-index = 文書順の入れ替え（Y7=G1order）'),
    ('G4', '規則', '文書順の畳み込み（カウンタ・引用符）', '`Counters`・`Quotes`', True,
     '論証: 前の全ての要素に依る値（G3counter=G1 で、残るのは数える畳み込みだけ）'),
    ('C1', '規則', '木の照合（型・クラス・ID・属性・位置・関係）', '`SelectorMatcher`', True,
     '論証: 照合の基本（:only-child = :first-child:last-child: C1only=C1first*last）'),
    ('C3', '規則', '条件（メディア・コンテナ・対応）', '`AtRuleProcessor`', True, '論証: 環境（表示領域・コンテナの寸法）への問い'),
    ('C4', '規則', 'カスケードの順（層・スコープ・詳細度）', '`CascadeState`', True, '論証: 宣言の並べ替え'),
    ('V1', '規則', '数式', '`LengthResolver`', True, '論証: 単位 = px の定数倍（V3=V1）、色の関数 = sRGB の値（V2=V1）'),
    ('V4', '規則', '置換（`var()` など）', '`CompiledDeclarations`', True, '論証: 文字列の差し込み'),
    ('M1', '規則', '補間（値を時間で動かす）', '`SceneAnimations`・`AnimationTiming`', True, '論証: 時刻の関数'),
    ('E1', '規則', '外の状態（ポインタ・フォーカス・スクロール量・再生の状態・時刻）', '`InteractionState`・`ScrollState`・`Clock`', True,
     '論証: 文書の外から来る入力。スクロール = 切り抜き＋ずらし＋この状態（Y6=Y4*L6）'),
    ('I2', '規則', 'フォーカスの移動', '`UiFocus`', True, '論証: 外の状態を書き換える状態機械'),
    ('I3', '規則', '文字の編集（キャレット・選択）', '`TextEditing`', True, '論証: 外の状態を書き換える状態機械'),
]

# 前の版で部品と呼んでいた記号（機能の部品の名前として残す）→ (部品, 検証の組, 備考)。部品分解はここで展開する
COMPOSITE_SYMBOLS = {
    'D1': ('S1 S2', 'D1<D2', '単色 = 1 色のグラデーション（色の源の特例）'),
    'D2': ('S1 S2', 'D1<D2', '—'),
    'D3': ('S1 S2', 'D3=D1x4 D4ring=D4-D4', '枠線 = 矩形の塗り、角丸の枠 = 外の塗り − 内の塗り（±1 の丸め）'),
    'D4': ('S1', 'CIRCLE=ROUNDED Y4round=clip-path', '形は被覆そのもの'),
    'D5': ('S1 S2 S4', 'D5=D1*Y3 drop-shadow=D1*Y3', '仕様では塗り＋ぼかし。エンジンの影の専用の経路は角が濃い（最大 61 段。不具合）'),
    'D6': ('S1 S2', '', '字形の被覆 × 文字の色（`GlyphOp`）'),
    'D7': ('S2', 'D7=D2', '画像の要素 = 背景画像'),
    'Y1': ('S3', 'Y1translate=L6', '—'),
    'Y2': ('S5 S6', 'Y2=Y3 Y2=Y5', 'opacity = filter: opacity() = 一様なマスク（±1）'),
    'Y3': ('S4 S5 S6', 'Y3gray=Y3sat drop-shadow=D1*Y3', 'drop-shadow = ぼかし＋ずらし＋色＋合成'),
    'Y4': ('S1', 'Y4=clip-path Y4=Y5 Y4round=clip-path', '切り抜き = 被覆を掛けること'),
    'Y5': ('S1 S2', 'Y4=Y5 Y2=Y5', 'マスク = 画像を被覆として掛けること'),
    'Y6': ('S1 S3 E1', 'Y6=Y4*L6', 'スクロール = 切り抜き＋ずらし＋スクロール量'),
    'Y7': ('G1', 'Y7=G1order', '重なりの順 = 重なりの木への書き換え'),
    'L1': ('A1', 'L1=L3col L1!=L3col+margin L1=L3col+collapse', '余白の相殺は宣言の書き換え（ロジック）で済む'),
    'L2': ('A1 T2', '', '行の箱を積む（A1）＋行分割（T2）'),
    'L3': ('A1 A2', 'L3=L4 L3wrap!=L4', '—'),
    'L4': ('A1 A3', 'L3=L4', '—'),
    'L5': ('A1 A4', 'L5fixed=L4 L5auto!=L4', '—'),
    'L8': ('B1', 'L8=B1', '内在の寸法 = 箱の寸法＋aspect-ratio'),
    'G2': ('G1', 'G2=G1', '—'),
    'G3': ('G1 G4', 'G3=G1 G3counter=G1', '—'),
    'C2': ('C1 E1', '', '状態 = 外の状態を属性のように照合する'),
    'V2': ('V1', 'V2=V1', '—'),
    'V3': ('V1 E1', 'V3=V1', '単位 = 基準の量（表示領域・書体の寸法）× 数'),
    'I1': ('S1 S3 G1', '', 'ヒットテスト = 描く順の逆に、逆の姿勢で点を戻して被覆を問う（`SceneHitTest.toLayerSpace`）'),
}


def expand(symbols):
    """記号の列を部品の列へ展開する（重複を除き、PRIMES の順）。"""
    out = set()
    for s in symbols.split():
        out.update(COMPOSITE_SYMBOLS[s][0].split() if s in COMPOSITE_SYMBOLS else [s])
    order = {p[0]: i for i, p in enumerate(PRIMES)}
    return sorted(out, key=lambda p: (order.get(p, 999), p))


# 今の部品で表せない（足すには部品を増やす）もの
NEW_PRIMES = [
    ('N1', 'ルビの書式文脈', '`ruby`・`rt`・`ruby-*`'),
    ('N2', 'MathML の書式文脈', '`math`・`math-*`'),
    ('N3', '3D の平面の並べ替え', '`transform-style: preserve-3d`・`backface-visibility`'),
    ('N4', '影の木（shadow DOM）', '`:host`・`::part()`・`::slotted()`・`slot` 属性・`shadowrootmode`'),
    ('N5', '入れ子の文書', '`iframe` の中身・`embed`・`object`'),
    ('N6', '頭文字の書式', '`initial-letter`・`::first-letter` の描画'),
]

# 描画の語彙（ElementType）: (種類, 記号, 名前で選んで専用の手順で描くか)。検証の組は DRAW_VERIFIED
DRAW_VOCAB = [
    ('NODE', 'D1 D2 D3 D5', False), ('RECT', 'D1', False), ('TEXT', 'D6', False), ('IMAGE', 'D7', False),
    ('VIDEO', 'D7', False), ('CANVAS', 'D7', False), ('SCENE', 'D7', False), ('CIRCLE_BORDER', 'D3 D4', False),
    ('ROUNDED_BORDER', 'D3 D4', False),
    ('TEXTAREA', 'D1 D3 D6 Y6 I3', True), ('SELECT', 'D1 D3 D4 D6', True), ('INPUT', 'D1 D3 D6 I3', True),
    ('RANGE', 'D1 D4', True), ('PROGRESS', 'D1 D4', True), ('TOGGLE', 'D1 D4', True), ('CHECKBOX', 'D1 D3 D4', True),
    ('RADIO', 'D3 D4', True), ('BUTTON', 'D1 D3 D6', True), ('A', 'D6 I1', True),
]
DRAW_VERIFIED = {'RECT': 'D1<D2', 'IMAGE': 'D7=D2', 'CIRCLE_BORDER': 'CIRCLE=ROUNDED', 'ROUNDED_BORDER': 'D4ring=D4-D4',
                 'PROGRESS': 'PROGRESS=D1*D4', 'BUTTON': 'BUTTON=NODE'}

# ---- 相互作用の種類（前版の 11 種）

KINDS = [
    ('糖', '書き換え', '他のプロパティの値になるだけ', '`ShorthandExpanders`・`LogicalProperties`', 'A'),
    ('描', '描画の値', 'その箱の描画の原子の引数', '`SceneLayer.values()` → `DrawOps`', 'A'),
    ('字', '文字の原子の引数', '字形の整形と行分割。継承で子孫へ流れる', '`InlineFlow`・`TextRun`', 'A'),
    ('寸', '箱の寸法', '親→子の制約と子→親の結果で伝わる', '`ConstraintSpace`・`LayoutFragment`', 'A'),
    ('並', '並べ方', '書式文脈の中で兄弟を畳む・複数パスで解く', '`BlockFlow`・`FlexFlow`・`GridTracks`・`TableFlow`', 'A'),
    ('生', '箱の生成', '要素を箱へ分解する規則', '`BoxTreeCompiler`', 'B'),
    ('時', '時間', 'フレームごとの入力', '`SceneAnimations`', 'B'),
    ('外', '画面の外', 'ヒットテスト・入力・ホスト', '`SceneHitTest`・`InputRouter`', 'B'),
    ('親', '描画の親を作る', '重なり・変形・効果・切り抜き・スクロールの親', '`SceneLayer`', 'C'),
    ('飛', '木を飛び越える', '親でない箱に効く', '`Floats`・`OutOfFlow`・`Anchors`・コンテナクエリ', 'C'),
    ('横', '全体を横断', '全ての書式文脈の係数', '全アルゴリズム', 'C'),
]

# ---- CSS プロパティ（登録済みのロングハンド）: 名前 → (種類, 副, 部品, 備考)

PROPS = {}


def _p(names, kind, sub, primes, note=''):
    for n in names.split():
        assert n not in PROPS, n
        PROPS[n] = (kind, sub, primes, note)


_p('display', '生', '並', 'G1 G2 L1 L2 L3 L4 L5', '箱の種類と書式文脈を選ぶ。`ruby`・`math` の値は無い（N1・N2）')
_p('content', '生', '', 'G3', '疑似要素の中身')
_p('quotes', '生', '並', 'G3', '引用符の深さを文書順に畳む')
_p('counter-reset counter-increment counter-set', '生', '並', 'G3', 'カウンタを文書順に畳む')
_p('list-style-type list-style-image', '生', '', 'G2 G3', 'マーカーの箱')
_p('list-style-position', '生', '並', 'G2 L2', '`inside` は行の中、`outside` は行の外')
_p('appearance', '生', '', 'G1', '`none` で部品の特例をやめる。部品の描き方そのものは余り（§4.2）')
_p('src', '生', '', 'D7 L8', 'ホスト登録の置換要素の中身（標準外）')
_p('width height min-width min-height max-width max-height box-sizing', '寸', '', 'B1')
_p('aspect-ratio', '寸', '輪', 'B1 L8', '内在の寸法と往復する')
_p('margin-top margin-bottom', '寸', '並', 'B1 L1', 'ブロックの流れで相殺する')
_p('margin-left margin-right', '寸', '', 'B1', '`auto` は残りの幅を配る')
_p('padding-top padding-right padding-bottom padding-left', '寸', '', 'B1')
_p('border-top-width border-right-width border-bottom-width border-left-width', '寸', '', 'B1')
_p('border-top-style border-right-style border-bottom-style border-left-style', '寸', '描', 'B1 D3', '`none`/`hidden` は幅を 0 にする')
_p('scrollbar-width', '寸', '輪', 'B1 Y6', 'スクロールバーの出現で使える幅が減る')
_p('contain-intrinsic-width contain-intrinsic-height', '寸', '', 'B1')
_p('flex-direction flex-wrap flex-grow flex-shrink flex-basis', '並', '輪', 'L3')
_p('order', '並', '', 'L3 L4')
_p('justify-content align-content justify-items align-items justify-self align-self', '並', '', 'L1 L3 L4 L6', '揃えは書式文脈ごとに意味が違う')
_p('row-gap column-gap', '並', '', 'L3 L4')
_p('grid-template-columns grid-template-rows grid-template-areas grid-auto-columns grid-auto-rows', '並', '輪', 'L4')
_p('grid-auto-flow grid-column-start grid-column-end grid-row-start grid-row-end grid-column grid-row grid-area', '並', '', 'L4')
_p('table-layout border-spacing caption-side', '並', '輪', 'L5')
_p('border-collapse', '並', '輪', 'L5 D3', '隣のセルと枠線を重ねる')
_p('vertical-align', '並', '', 'L2 L5', '行の箱の中・表のセルの中の縦位置')
_p('column-count column-width column-fill column-span', '並', '輪', 'L9', 'multicol')
_p('column-rule-style column-rule-width', '並', '描', 'L9 D3', 'multicol の列の間の線')
_p('column-rule-color', '描', '', 'L9 D3', 'multicol の列の間の線')
_p('break-inside', '並', '', 'L9', '断片化')
_p('font-family font-size font-weight font-style font-variant font-kerning', '字', '', 'T1')
_p('font-stretch', '字', '', 'T1', '幅の違う面を選ぶ（M8-6 ③。可変フォントの wdth 軸は使わない）')
_p('font-variant-ligatures font-feature-settings font-language-override', '字', '', 'T1', 'OpenType の成形の機能と LangSys（M8-6 ③。要素の境をまたいだ成形はしない）')
_p('line-height', '字', '寸', 'T1 L2', '行の箱の高さになる')
_p('letter-spacing word-spacing text-transform tab-size', '字', '', 'T1')
_p('white-space word-break overflow-wrap text-wrap text-wrap-style', '字', '', 'T2')
_p('hyphens hyphenate-character', '字', '', 'T2', '`&shy;` の後ろで割り、行の末にハイフンを描く（M8-6 ②。`auto` は辞書を持たず `manual` と同じ）')
_p('text-indent text-align text-align-last text-justify', '字', '', 'L2')
_p('text-overflow', '字', '描', 'L2 D6', '行の末尾の省略記号')
_p('color', '描', '', 'D1 D6', '`currentcolor` で他の描画の値にも効く')
_p('accent-color', '描', '', 'D1', '部品の色。効く先は部品の描画（余り）')
_p('visibility', '描', '並', 'D1 L3 L5', '`collapse` は表の行・列と flex の項目を畳む')
_p('empty-cells', '描', '', 'L5 D1')
_p('border-top-color border-right-color border-bottom-color border-left-color', '描', '', 'D3')
_p('border-top-left-radius border-top-right-radius border-bottom-right-radius border-bottom-left-radius', '描', '親', 'D4 Y4',
   '`overflow` の切り抜きの形にもなる')
_p('outline-color outline-style outline-width outline-offset', '描', '', 'D3')
_p('background-color', '描', '', 'D1')
_p('background-image background-position background-size background-repeat background-clip background-origin', '描', '', 'D2')
_p('background-attachment', '描', '親', 'D2 Y6', '`fixed`/`local` はスクロールの親を変える')
_p('box-shadow', '描', '', 'D5 D4')
_p('text-shadow', '描', '', 'D5 D6')
_p('text-decoration', '描', '', 'D3 D6')
_p('-webkit-text-stroke-width -webkit-text-stroke-color', '描', '', 'D6 D3')
_p('border-image-source border-image-slice border-image-width border-image-outset border-image-repeat', '描', '', 'D2 D3')
_p('object-fit', '描', '', 'D7 L8', '置換要素の中身の置き方')
_p('object-position', '描', '', 'D7')
_p('z-index', '親', '', 'Y7', '重なりの親（スタッキング文脈）')
_p('overflow-x overflow-y', '親', '並', 'Y4 Y6 L1', '切り抜き・スクロールの親。BFC を作る')
_p('opacity', '親', '', 'Y2')
_p('filter', '親', '', 'Y3')
_p('mix-blend-mode', '親', '', 'Y2')
_p('isolation', '親', '', 'Y2 Y7')
_p('backdrop-filter', '親', '', 'Y3 Y2')
_p('clip-path', '親', '', 'Y4 D4')
_p('mask-image mask-position mask-size mask-repeat mask-origin mask-clip mask-mode mask-composite', '親', '', 'Y5 D2')
_p('transform transform-origin rotate translate scale perspective', '親', '飛', 'Y1 L6', 'absolute・fixed の包含ブロックにもなる')
_p('position', '飛', '親', 'L6 Y6 Y7', 'absolute/fixed は包含ブロックへ、sticky はスクロールの親に効く')
_p('top right bottom left', '飛', '', 'L6')
_p('float clear', '飛', '並', 'L7', '同じ BFC の後ろの箱（いとこを含む）に効く')
_p('anchor-name position-anchor position-area position-try-fallbacks position-try-order', '飛', '', 'L6', '任意の箱どうし')
_p('container-type container-name', '飛', '横', 'C3 B1', '子孫のスタイルが祖先の寸法に依る')
_p('writing-mode', '横', '字', 'L1 L2 L3 L4 L5 T1', '全ての書式文脈の軸を入れ替える')
_p('text-orientation', '横', '字', 'T1', '縦書きの字の向き')
_p('direction', '横', '字', 'T3 L2 L3 L4', '行の向き・揃え・`left`/`right` の意味')
_p('contain', '横', '', 'B1 L6 Y4 Y7', '相互作用の道を切る（size は子→親、layout は木を飛ぶ道、paint は親を作る）')
_p('content-visibility', '横', '', 'G1 Y4', '中身を測らない・描かない')
_p('transition-property transition-duration transition-delay transition-timing-function', '時', '', 'M1')
_p('animation-name animation-duration animation-delay animation-timing-function animation-iteration-count animation-direction animation-fill-mode animation-play-state', '時', '', 'M1')
_p('scroll-behavior', '時', '外', 'Y6 M1')
_p('cursor', '外', '', 'I1', 'ホストへ渡すポインタの形')
_p('pointer-events', '外', '', 'I1')
_p('app-region', '外', '', 'I1', '窓のホストへ渡す掴んで動かす領域')
_p('will-change', '親', '', 'Y2 Y7', '保つ層の手がかり（重ねの文脈を作る値は作る）')
_p('user-select', '外', '', 'I3')
_p('unicode-bidi', '字', '', 'T3', '段落の書式文字にして IFC 全体の行レベルの Bidi が並べ替える（M8-6 ①。`InlineBidi`・`BidiLine`。分離は埋め込みで近似。`all` は書き換えない）')
# 論理プロパティ（M7-3a）: 登録したロングハンド。算出値を持たず、算出の前に writing-mode・direction で物理のプロパティへ写す
_p('inline-size min-inline-size max-inline-size block-size min-block-size max-block-size '
   'contain-intrinsic-inline-size contain-intrinsic-block-size', '糖', '寸', 'B1', '書字方向で幅・高さへ写す（`LogicalProperties`）')
_p('margin-inline-start margin-inline-end margin-block-start margin-block-end '
   'padding-inline-start padding-inline-end padding-block-start padding-block-end '
   'inset-inline-start inset-inline-end inset-block-start inset-block-end', '糖', '寸', 'B1', '書字方向で辺へ写す（`LogicalProperties`）')
_p('border-inline-start-width border-inline-start-style border-inline-start-color '
   'border-inline-end-width border-inline-end-style border-inline-end-color '
   'border-block-start-width border-block-start-style border-block-start-color '
   'border-block-end-width border-block-end-style border-block-end-color', '糖', '描', 'B1 D3', '書字方向で辺の枠線へ写す（`LogicalProperties`）')
_p('border-start-start-radius border-start-end-radius border-end-start-radius border-end-end-radius', '糖', '描', 'D4',
   '書字方向で角へ写す（`LogicalProperties`）')

# 読み手が無い（登録して値を持つだけ）。detect の走査で、生成物・登録・公開 API の作り手の外に参照が無いことを確かめる
UNREAD = {'font-variant', 'border-image-outset', 'border-image-repeat', 'mask-composite',
          'background-attachment'}
# 一時的に無い（計画書 §3.2 の穴。G3 multicol は M3c で戻したので今は無い）
G3 = set()
# 余り: 効く先が名前で特別扱いする部品の描画だけ
PROP_RESIDUE = {'accent-color': '部品（`ControlPainter`）だけが読む', 'appearance': '部品の特例の入り切り'}

# ---- 未登録の標準プロパティ: 仕様の群 → (種類, 部品, 備考)。名前ごとの上書きは UNREG_OVERRIDE

UNREG_GROUP = {
    'CSS Logical Properties and Values': ('糖', '', '書字方向で物理プロパティへ写す'),
    'Scalable Vector Graphics': ('描', 'D7', 'SVG の描画器の中だけで効く（§3.1 の注）'),
    'CSS Scroll Snap': ('飛', 'Y6 M1', 'スクロールの止まる位置（子孫が祖先のスクロールに効く）'),
    'CSS Backgrounds and Borders': ('描', 'D4', '角の形'),
    'CSS Fonts': ('字', 'T1', ''),
    'CSS Animations': ('時', 'M1', ''),
    'CSS Text Decoration': ('描', 'D3 D6', ''),
    'CSS Basic User Interface': ('外', 'I3', ''),
    'CSS Text': ('字', 'T2', ''),
    'CSS Masking': ('親', 'Y5 D2', ''),
    'CSS Inline': ('並', 'L2', '行の箱の中の縦位置'),
    'CSS Overflow': ('親', 'Y4 Y6', ''),
    'Motion Path': ('親', 'Y1', '経路に沿う変形'),
    'CSS Fragmentation': ('並', 'L9', '断片化'),
    'CSS Overscroll Behavior': ('外', 'Y6', ''),
    'CSS Color': ('描', 'D1 V2', ''),
    'CSS Transforms': ('親', 'Y1', ''),
    'Filter Effects': ('描', 'D7', 'SVG のフィルタの原始'),
    'CSS Box Sizing': ('並', 'L9', 'multicol'),
    'CSS Ruby': ('並', 'N1', ''),
    'CSS Shapes': ('飛', 'L7 D4', 'float の除外領域の形'),
    'CSS View Transitions': ('時', 'M1 Y1 Y2 D7', '前後の画面の写しを動かす'),
    'CSS Display': ('外', 'I2', '読み上げ・フォーカスの順'),
    'CSS Images': ('描', 'D7', ''),
    'CSS Writing Modes': ('字', 'T1', ''),
    'MathML': ('並', 'N2', ''),
    'CSS Cascading and Inheritance': ('糖', 'C4', ''),
    'CSS Flexible Box Layout': ('並', 'L3', ''),
    'CSS Paged Media': ('並', 'L9', ''),
    'CSS Scroll Anchoring': ('時', 'Y6', ''),
    'CSS Scrollbars Styling': ('描', 'D1', ''),
    'Pointer Events': ('外', 'I1', ''),
    'CSS Transitions': ('時', 'M1', ''),
    'CSS Will Change': ('親', 'Y7', '層を先に作る合図'),
    'CSS Viewport': ('横', 'V3 B1', ''),
    'Compositing and Blending': ('描', 'D2 Y2', ''),
}
UNREG_OVERRIDE = {
    'background-position-x': ('糖', '', '`background-position` の片方'), 'background-position-y': ('糖', '', '`background-position` の片方'),
    'border-shape': ('描', 'D4 D3', ''), 'word-wrap': ('糖', '', '`overflow-wrap` の旧名'),
    'initial-letter': ('並', 'N6', '頭文字'), 'transform-style': ('親', 'N3', ''), 'backface-visibility': ('親', 'N3', ''),
    'transform-box': ('親', 'Y1 B1', ''), 'perspective-origin': ('親', 'Y1', '補間の表にだけ名前がある'),
    'color-scheme': ('横', 'D1 V2', 'UA の既定の色を切り替える'),
    'text-combine-upright': ('字', 'T1 L2', '縦中横'), 'line-clamp': ('字', 'L2 B1', ''), 'scrollbar-gutter': ('寸', 'B1 Y6', ''),
    'overflow-block': ('糖', '', '`overflow-x`/`-y` の論理版'), 'overflow-inline': ('糖', '', '`overflow-x`/`-y` の論理版'),
    'scroll-marker-group': ('生', 'G2 I2', ''), 'scroll-target-group': ('生', 'C2', ''), 'scroll-axis-lock': ('外', 'Y6', ''),
    'overflow-clip-margin': ('親', 'Y4', ''), 'all': ('糖', 'C4', '全プロパティへの CSS 全域キーワード'),
    'zoom': ('横', 'V3 B1 T1', ''), 'page': ('並', 'L9', ''), 'flex-line-count': ('並', 'L3', ''),
    'touch-action': ('外', 'I1', ''), 'reading-flow': ('外', 'I2', ''), 'reading-order': ('外', 'I2', ''),
    'column-height': ('並', 'L9', ''), 'column-wrap': ('並', 'L9', ''), 'frame-sizing': ('寸', 'B1 N5', ''),
    'baseline-source': ('並', 'L2 L3 L4', ''), 'text-box': ('並', 'L2', ''), 'text-box-edge': ('並', 'L2', ''),
    'text-box-trim': ('並', 'L2', ''), 'hanging-punctuation': ('字', 'T2 L2', ''), 'text-autospace': ('字', 'T1', ''),
    'text-fit': ('字', 'T1 B1', ''), 'text-wrap-mode': ('糖', '', '`white-space` の片方'), 'white-space-collapse': ('糖', '', '`white-space` の片方'),
    'caret': ('糖', '', ''), 'resize': ('外', 'I1 B1', ''), 'interactivity': ('外', 'I1 I2', ''),
    'window-drag': ('外', 'I1', ''), 'mask-type': ('親', 'Y5', ''), 'clip-rule': ('描', 'D7', 'SVG'),
    'dynamic-range-limit': ('描', 'D7', ''), 'forced-color-adjust': ('描', 'D1', ''), 'print-color-adjust': ('描', 'D1', ''),
    'image-rendering': ('描', 'D7', ''), 'image-orientation': ('描', 'D7 L8', ''), 'scrollbar-color': ('描', 'D1', ''),
    'box-decoration-break': ('描', 'L9 D3', ''), 'orphans': ('並', 'L9', ''), 'widows': ('並', 'L9', ''),
    'break-before': ('並', 'L9', ''), 'break-after': ('並', 'L9', ''), 'will-change': ('親', 'Y7', '層を先に作る合図'),
    'text-emphasis': ('描', 'D6 L2', ''), 'text-emphasis-color': ('描', 'D6', ''), 'text-emphasis-position': ('描', 'D6 L2', ''),
    'text-emphasis-style': ('描', 'D6', ''), 'text-underline-position': ('描', 'D3', ''), 'text-underline-offset': ('描', 'D3', ''),
}
# 部品の上書きで「合成」に当たる未登録の名前は、展開先が効けば足すだけで効く

# ---- セレクタ: MDN の名前 → (見本, 部品, 段, 備考)。段: 合成 / 素 / 積 / 余り / 新部品

SELECTOR_SAMPLES = {
    'Type selectors': 'a', 'Universal selectors': '*', 'Class selectors': '.a', 'ID selectors': '#a',
    'Attribute selectors': '[a="b"]', 'Descendant combinator': 'a b', 'Child combinator': 'a > b',
    'Next-sibling combinator': 'a + b', 'Subsequent-sibling combinator': 'a ~ b', 'Column combinator': 'col || td',
    'Namespace separator': 'svg|a', 'Nesting selector': '& a', 'Selector list': 'a',
}
FUNCTIONAL_ARG = {
    ':nth-child()': '2n+1', ':nth-last-child()': '2', ':nth-of-type()': '2', ':nth-last-of-type()': '2', ':is()': 'a',
    ':where()': 'a', ':not()': 'a', ':has()': '> a', ':lang()': 'en', ':dir()': 'ltr', ':host()': '.a',
    ':host-context()': '.a', ':state()': 'x', ':active-view-transition-type()': 'x', '::part()': 'x', '::slotted()': 'a',
    '::highlight()': 'x', '::cue()': 'b', '::picker()': 'select', '::view-transition-group()': 'x',
    '::view-transition-image-pair()': 'x', '::view-transition-new()': 'x', '::view-transition-old()': 'x',
}


def selector_sample(name):
    if name in SELECTOR_SAMPLES:
        return SELECTOR_SAMPLES[name]
    if name.endswith('()'):
        return name[:-2] + '(' + FUNCTIONAL_ARG.get(name, 'a') + ')'
    return name


SELECTOR_RULES = [
    # (名前の集合, 部品, 段, 備考)
    ({'Type selectors', 'Universal selectors', 'Class selectors', 'ID selectors', 'Attribute selectors',
      'Descendant combinator', 'Child combinator', 'Next-sibling combinator', 'Subsequent-sibling combinator',
      ':first-child', ':last-child', ':first-of-type', ':last-of-type', ':nth-child()', ':nth-last-child()',
      ':nth-of-type()', ':nth-last-of-type()', ':empty', ':root'}, 'C1', '素', ''),
    ({':only-child', ':only-of-type'}, 'C1', '合成', '`:first-*` と `:last-*` の両方（エンジンも 2 つの条件に割る）'),
    ({':is()', ':where()', ':not()', 'Selector list', 'Nesting selector'}, 'C1', '合成', '他のセレクタの組み合わせ'),
    ({':has()'}, 'C1', '積', '子孫・後の兄弟から自分へ逆向きに効く（無効化の道が要る）'),
    ({'Column combinator'}, 'C1 L5', '積', '表の列と要素の対応'),
    ({'Namespace separator'}, 'C1', '素', ''),
    ({':hover', ':active'}, 'C2 I1', '積', ''),
    ({':focus', ':focus-visible', ':focus-within'}, 'C2 I2', '積', ''),
    ({':checked', ':disabled', ':enabled', ':indeterminate', ':required', ':optional', ':valid', ':invalid', ':in-range',
      ':out-of-range', ':read-only', ':read-write', ':placeholder-shown', ':default', ':autofill', ':user-valid',
      ':user-invalid', ':target', ':defined', ':open', ':modal', ':popover-open', ':link', ':any-link', ':visited',
      ':lang()', ':dir()', ':scope'}, 'C2', '素', ''),
    ({':playing', ':paused', ':seeking', ':buffering', ':stalled', ':muted', ':volume-locked', ':fullscreen',
      ':picture-in-picture'}, 'C2 D7', '積', '再生・全画面の状態'),
    ({':past', ':future', '::cue', '::cue()'}, 'C2 D7', '積', '字幕（WebVTT）'),
    ({':first', ':left', ':right'}, 'L9', '新部品', '改ページ（`@page`）'),
    ({':host', ':host()', ':host-context()', ':has-slotted', '::part()', '::slotted()', ':state()'}, 'N4', '新部品', ''),
    ({':active-view-transition', ':active-view-transition-type()', '::view-transition', '::view-transition-group()',
      '::view-transition-image-pair()', '::view-transition-new()', '::view-transition-old()'}, 'M1 Y1 D7', '積', ''),
    ({'::before', '::after'}, 'G2 G3', '積', ''),
    ({'::marker'}, 'G2 G3', '積', ''),
    ({'::first-line'}, 'L2 G2', '積', ''),
    ({'::first-letter'}, 'N6', '新部品', '読めるが描かない'),
    ({'::selection'}, 'I3 D1', '積', ''),
    ({'::backdrop'}, 'G2 Y7', '積', ''),
    ({'::placeholder', '::file-selector-button', '::checkmark', '::picker()', '::picker-icon'}, 'G2 G3', '余り',
     '部品の中の部分。部品を無名の箱へ分解すれば擬似要素として素直に割れる'),
    ({'::details-content'}, 'G2', '積', ''),
    ({'::highlight()', '::spelling-error', '::grammar-error', '::target-text'}, 'D1 D3', '積', '文字の範囲の装飾'),
    ({'Pseudo-classes', 'Pseudo-elements'}, '', '', '総称（分母から外す）'),
]
# 読めるが意味が近似のもの
SELECTOR_PARTIAL = {':visited': '履歴を持たないので常に未訪問', ':scope': '`:root` として扱う',
                    '::first-letter': '読めるが描かない', '::highlight()': '読めるが描かない',
                    '::spelling-error': '読めるが描かない', '::grammar-error': '読めるが描かない',
                    '::target-text': '読めるが描かない', '::file-selector-button': '読めるが描かない', '::cue': '読めるが描かない'}

# ---- @ 規則: 名前 → (部品, 段, 状態の上書き, 備考)

AT_RULES = {
    '@media': ('C3', '素', None, ''), '@container': ('C3 B1', '積', None, '子孫のスタイルが祖先の寸法に依る'),
    '@supports': ('C3', '素', None, '宣言は解析と同じ判定（値の文法・数式の型。M7-2a）'), '@layer': ('C4', '素', None, ''),
    '@scope': ('C4 C1', '積', None, '`:scope` の詳細度・根からの近さ（M7-3b）'), '@property': ('V4', '素', None, '型付きのカスタムプロパティ'),
    '@font-face': ('T1', '素', None, ''), '@keyframes': ('M1', '素', None, ''), '@counter-style': ('G3', '素', None, ''),
    '@import': ('C4', '合成', None, '読み込み先をホストが渡すときだけ'), '@charset': ('', '合成', '✅', 'UTF-8 だけを読むので宣言は捨てる'),
    '@namespace': ('C1', '素', None, ''), '@page': ('L9', '新部品', None, ''),
    '@starting-style': ('M1 C2', '積', None, '出現したときの遷移の始点（前のスタイルの無い要素だけ解き直す。M7-3b）'), '@font-feature-values': ('T1', '素', None, ''),
    '@font-palette-values': ('T1 D6', '積', None, ''), '@view-transition': ('M1 Y1 D7', '積', None, ''),
}
AT_RULES_EXTRA = {'@position-try': ('L6', '素', '✅', 'MDN の標準に無い（Anchor Positioning）')}

# ---- 関数: 名前 → (部品, 段, 状態, 備考)。状態は検出の上書き（None なら検出に従う）

FUNC_GROUPS = [
    ({'calc()', 'min()', 'max()', 'clamp()', 'abs()', 'sign()', 'round()', 'mod()', 'rem()', 'sin()', 'cos()', 'tan()',
      'asin()', 'acos()', 'atan()', 'atan2()', 'pow()', 'sqrt()', 'hypot()', 'log()', 'exp()'}, 'V1', '素'),
    ({'rgb()', 'hsl()', 'hwb()', 'lab()', 'lch()', 'oklab()', 'oklch()', 'color()'}, 'V2', '素'),
    ({'color-mix()', 'light-dark()', 'alpha()', 'palette-mix()'}, 'V2', '合成'),
    ({'linear-gradient()', 'radial-gradient()', 'conic-gradient()'}, 'D2', '素'),
    ({'repeating-linear-gradient()', 'repeating-radial-gradient()', 'repeating-conic-gradient()'}, 'D2', '合成'),
    ({'image()', 'image-set()', 'cross-fade()', 'paint()'}, 'D2 D7', '積'),
    ({'translate()', 'translateX()', 'translateY()', 'translateZ()', 'translate3d()', 'scale()', 'scaleX()', 'scaleY()',
      'scaleZ()', 'scale3d()', 'rotate()', 'rotateX()', 'rotateY()', 'rotateZ()', 'rotate3d()', 'skew()', 'skewX()',
      'skewY()', 'matrix()', 'matrix3d()', 'perspective()'}, 'Y1', '素'),
    ({'blur()', 'brightness()', 'contrast()', 'drop-shadow()', 'grayscale()', 'hue-rotate()', 'invert()', 'opacity()',
      'saturate()', 'sepia()'}, 'Y3', '素'),
    ({'circle()', 'ellipse()', 'inset()', 'polygon()', 'path()', 'rect()', 'xywh()'}, 'D4 Y4', '積'),
    ({'ray()'}, 'Y1', '素'),
    ({'cubic-bezier()', 'steps()', 'linear()'}, 'M1', '素'),
    ({'var()', 'env()', 'attr()', 'param()'}, 'V4', '合成'),
    ({'counter()', 'counters()', 'symbols()'}, 'G3', '素'),
    ({'minmax()', 'fit-content()'}, 'L4 B1', '積'),
    ({'layer()'}, 'C4', '素'),
]
FUNC_STATUS = {  # 検出（名前の参照）では足りないもの
    'translateX()': '✅', 'translateY()': '✅', 'translateZ()': '✖', 'scaleX()': '✅', 'scaleY()': '✅', 'scaleZ()': '✖',
    'rotateX()': '✅', 'rotateY()': '✅', 'rotateZ()': '✅', 'perspective()': '✖', 'skewX()': '✅', 'skewY()': '✅',
    'repeating-linear-gradient()': '✅', 'repeating-radial-gradient()': '✅', 'repeating-conic-gradient()': '✅',
    'rect()': '✖', 'image()': '✖', 'paint()': '✖', 'alpha()': '✖', 'cross-fade()': '✖', 'xywh()': '✖',
    'ray()': '✖', 'param()': '✖', 'palette-mix()': '✖', 'opacity()': '✅', 'inset()': '✅', 'layer()': '✅',
}
FUNC_NOTE = {'env()': 'UA の既定（`safe-area-inset-*` などは 0）と埋め込み側の値', 'attr()': '`content` の中だけ', 'layer()': '`@import` の中',
             'rotateX()': '平面へ射影する（3D の並べ替えは N3）', 'rotateY()': '平面へ射影する（3D の並べ替えは N3）'}

# ---- 単位: MDN の 30 件に、MDN に無い CSS Values 4 / Contain 3 の単位を足す

UNIT_EXTRA = ['lh', 'rlh', 'vi', 'vb', 'svw', 'svh', 'svi', 'svb', 'svmin', 'svmax', 'lvw', 'lvh', 'lvi', 'lvb', 'lvmin',
              'lvmax', 'dvw', 'dvh', 'dvi', 'dvb', 'dvmin', 'dvmax', 'cqw', 'cqh', 'cqi', 'cqb', 'cqmin', 'cqmax', 'rcap',
              'rch', 'rex', 'ric']
UNIT_FAMILY = [
    ({'px', 'cm', 'mm', 'q', 'in', 'pt', 'pc'}, 'V3', '絶対（px の定数倍）'),
    ({'em', 'rem', 'ex', 'ch', 'cap', 'ic', 'lh', 'rlh', 'rcap', 'rch', 'rex', 'ric'}, 'V3 T1', '文字の寸法が基準'),
    ({'vw', 'vh', 'vmin', 'vmax', 'vi', 'vb', 'svw', 'svh', 'svi', 'svb', 'svmin', 'svmax', 'lvw', 'lvh', 'lvi', 'lvb',
      'lvmin', 'lvmax', 'dvw', 'dvh', 'dvi', 'dvb', 'dvmin', 'dvmax'}, 'V3', '表示領域が基準'),
    ({'cqw', 'cqh', 'cqi', 'cqb', 'cqmin', 'cqmax'}, 'V3 C3', 'コンテナが基準'),
    ({'deg', 'rad', 'grad', 'turn'}, 'V3', '角度'), ({'s', 'ms'}, 'M1', '時間'), ({'hz', 'khz'}, 'V3', '周波数（音声）'),
    ({'dpi', 'dpcm', 'dppx', 'x'}, 'C3 D7', '解像度'), ({'fr'}, 'L4', 'grid の余りの配分'),
]

# ---- HTML 要素: 名前 → (分け方, 状態, 部品, 名前を見る場所・足りないもの)

ELEMENTS = {}


def _e(names, group, status, primes, note=''):
    for n in names.split():
        assert n not in ELEMENTS, n
        ELEMENTS[n] = (group, status, primes, note)


_e('address article aside blockquote div dl dd dt figcaption figure footer form header hgroup main menu nav p pre search section',
   '分子', '✅', 'G1 L1')
_e('h1 h2 h3 h4 h5 h6', '分子', '✅', 'G1 L1 T1')
_e('ul', '分子', '✅', 'G1 L1 G2 G3')
_e('hr', '分子', '✅', 'G1 L1 D3')
_e('abbr cite code data dfn kbd label output samp small strong time var', '分子', '✅', 'G1 L2 T1')
_e('del ins s u', '分子', '✅', 'G1 L2 D3')
_e('mark', '分子', '✅', 'G1 L2 D1')
_e('sub sup', '分子', '✅', 'G1 L2')
_e('table caption col colgroup tbody td tfoot th thead tr', '分子', '✅', 'G1 L5')
_e('area base datalist head link meta rp script style template title', '非表示', '✅', '', '`display: none`')
_e('slot', '非表示', '✅', 'G1', '`display: contents`（影の木は N4）')
_e('html body', '箱の特例', '✅', 'G1 L1 D1 Y6', '背景の伝播・ルートのスクロール（仕様がルート要素・body 要素として定める）')
_e('ol li', '箱の特例', '✅', 'G1 L1 G2 G3', '番号の数え方（`Counters`・`MarkerBoxes`）。`reversed`・`start` を UA の `counter-reset` に写せば名前が要らない')
_e('q', '箱の特例', '部分', 'G1 L2 G3', '引用符の深さを祖先の `q` で数える（`Quotes`）。`ua.css` に `q::before { content: open-quote }` が無く引用符が出ない')
_e('details summary', '箱の特例', '✅', 'G1 L1 G2', '閉じた `details` の子を隠す（`BoxTreeCompiler`）。`::details-content` を UA スタイルで隠せば名前が要らない')
_e('dialog', '箱の特例', '✅', 'G1 L6 Y7 G2', '`::backdrop` を持てるか（`BoxTreeCompiler.topLayerCapable`）')
_e('fieldset legend', '箱の特例', '✅', 'G1 L1 D3', '枠線に `legend` を重ねる（`FieldsetLegend`・`InlineFlow`。仕様も CSS で書けない振る舞いとする）')
_e('br wbr', '箱の特例', '✅', 'L2 T2', '強制改行・改行機会（`InlineFlow`）。箱の木の段で原子に変えればレイアウトが名前を見ない')
_e('a b i em span', '箱の特例', '✅', 'G1 L2 T1', '語の続きの判定がこの 5 つの名前だけを見る（`TextContent.continuesWord`）。`display: inline` で判定すれば `strong` などとの差が消える')
_e('option optgroup', '箱の特例', '✅', 'G3', '`select` の中身として読む（`ReplacedInput`）')
_e('img', '原子', '✅', 'D7 L8', '描画（`drawMediaElement`）・内在の寸法（`ReplacedInput`）')
_e('canvas', '原子', '✅', 'D7 L8', '描画（`drawCanvasElement`）')
_e('svg', '原子', '✅', 'D7 L8', '中は別の描画器（`SvgRenderer`）')
_e('video audio', '原子', '✅', 'D7 L8 M1', '描画（`drawMediaElement`）・再生（`SceneVideo`）')
_e('input select', '原子', '✅', 'D1 D3 D4 D6 I3 L8', '余り: 描画（`ControlPainter`）・重なりの走査（`SceneTraversal` の `isValueControl`）・ヒットテスト・内在の寸法（`ReplacedFlow`）')
_e('textarea', '原子', '✅', 'D1 D3 D6 Y6 I3 L8', '余り: 同上と、中身の文字を値として読む（`DomValues`）')
_e('button', '原子', '✅', 'D1 D3 D6 L8', '余り: 置換要素の一覧・描画の種類 `BUTTON`。ブラウザでは中身を普通に組む箱')
_e('progress meter', '原子', '✅', 'D1 D4 L8', '余り: 描画（`BoxItemPainter`）・内在の寸法（`ReplacedFlow.isGauge`）')
_e('iframe', '原子', '部分', 'N5 L8', '既定の寸法（300×150）の箱だけで、中の文書を組まない')
_e('bdi bdo', '未分類', '部分', 'G1 L2 T3', '上書き・埋め込みは行レベルの Bidi（M8-6 ①）で並ぶ。隔離は埋め込みで近似（`java.text.Bidi` が分離を持たない）')
_e('picture', '未分類', '部分', 'D7 L8', '中の `img` は描くが `source` から候補を選ばない。既定がブロックの推測')
_e('noscript', '未分類', '部分', 'G1', '中身を出すのは正しいが、既定がブロックの推測')
_e('embed object', '未分類', '✖', 'N5', '外部の中身を埋め込まない')
_e('map', '未分類', '✖', 'I1', 'イメージマップ（`area` は隠すだけ）')
_e('math', '未分類', '✖', 'N2', 'MathML の書式文脈が無い')
_e('ruby rt', '未分類', '✖', 'N1', 'ルビの書式文脈が無い（`rt` は別の行のブロックになる）')
_e('selectedcontent', '未分類', '✖', 'G3', '新しい `select` の中身の写し')
_e('source track', '未分類', '✖', 'D7', '`video`・`audio`・`picture` の候補と字幕を読まない')

# 段（要素）: 分子・非表示は合成、箱の特例・原子のうち余りを持つもの
ELEMENT_STAGE = {'分子': '合成', '非表示': '合成', '箱の特例': '余り', '原子': '素', '未分類': '積'}
ELEMENT_STAGE_OVERRIDE = {
    'html': '積', 'body': '積', 'fieldset': '余り', 'legend': '余り', 'input': '余り', 'select': '余り', 'textarea': '余り',
    'button': '余り', 'progress': '余り', 'meter': '余り', 'iframe': '新部品', 'embed': '新部品', 'object': '新部品',
    'math': '新部品', 'ruby': '新部品', 'rt': '新部品', 'bdi': '合成', 'bdo': '合成', 'picture': '合成', 'noscript': '合成',
    'map': '積', 'selectedcontent': '余り', 'source': '積', 'track': '積', 'video': '積', 'audio': '積',
}

# ---- HTML 属性: 名前 → (部品, 段, 備考)。ここに無い属性は「画面の外（振る舞い・資源・メタ）」

ATTR_SCREEN = {
    'hidden': ('G1', '合成', '`display: none`'), 'dir': ('T3', '合成', '`direction`（`ua.css` の `[dir]`）'),
    'style': ('C4', '合成', '要素の宣言'), 'class': ('C1', '素', ''), 'id': ('C1', '素', ''),
    'lang': ('C2 T1', '積', '`:lang()`'), 'title': ('I1', '素', 'ツールチップ'),
    'width': ('L8 B1', '合成', '寸法の提示（`img`・`canvas`・`video` など）'), 'height': ('L8 B1', '合成', '寸法の提示'),
    'src': ('D7 L8', '積', ''), 'srcset': ('D7 C3', '積', '候補選び'), 'sizes': ('D7 C3', '積', ''), 'alt': ('G3', '素', '代わりの文字'),
    'colspan': ('L5', '素', ''), 'rowspan': ('L5', '素', ''), 'span': ('L5', '素', ''),
    'open': ('G1 C2', '積', '`details`・`dialog`'), 'popover': ('L6 Y7 C2', '積', 'Top Layer'),
    'popovertarget': ('I1', '素', ''), 'popovertargetaction': ('I1', '素', ''),
    'start': ('G3', '素', '`ol`'), 'reversed': ('G3', '素', '`ol`'), 'type': ('G3', '素', '`ol` の番号の型・`input` の種類（§4.3）'),
    'value': ('G3', '余り', '`li` の番号・部品の値（部品の描画）'), 'max': ('D1 D4', '余り', '`progress`・`meter`・`input`'),
    'min': ('D1 D4', '余り', ''), 'low': ('D1 D4', '余り', '`meter`'), 'high': ('D1 D4', '余り', '`meter`'),
    'optimum': ('D1 D4', '余り', '`meter`'), 'step': ('D1 D4', '余り', '`range`'),
    'checked': ('C2', '余り', ''), 'disabled': ('C2 I1', '積', ''), 'readonly': ('C2 I3', '積', ''),
    'placeholder': ('G3', '余り', '部品が描く'), 'multiple': ('L8', '余り', ''), 'size': ('L8', '余り', ''),
    'rows': ('L8', '余り', '`textarea`'), 'cols': ('L8', '余り', '`textarea`'), 'selected': ('C2', '余り', ''),
    'wrap': ('T2', '余り', '`textarea`'), 'poster': ('D7', '素', ''), 'controls': ('D7 I1', '積', ''),
    'loop': ('M1 D7', '積', ''), 'muted': ('D7', '素', ''), 'autoplay': ('M1 D7', '積', ''),
    'inert': ('I1 I2', '積', ''), 'tabindex': ('I2', '素', ''), 'autofocus': ('I2', '素', ''), 'accesskey': ('I2', '素', ''),
    'contenteditable': ('I3', '素', ''), 'spellcheck': ('I3 D3', '積', ''), 'draggable': ('I1', '素', ''),
    'href': ('C2 I1', '積', '`:link`・移動'), 'for': ('I1', '素', '`label` の関連づけ'), 'label': ('G3', '余り', '`option` の表示名'),
    'media': ('C3', '素', ''), 'slot': ('N4', '新部品', ''), 'shadowrootmode': ('N4', '新部品', ''),
    'shadowrootclonable': ('N4', '新部品', ''), 'shadowrootdelegatesfocus': ('N4', '新部品', ''),
    'shadowrootserializable': ('N4', '新部品', ''), 'shadowrootcustomelementregistry': ('N4', '新部品', ''),
    'part': ('N4', '新部品', ''), 'exportparts': ('N4', '新部品', ''), 'srcdoc': ('N5', '新部品', ''),
    'usemap': ('I1', '積', 'イメージマップ'), 'ismap': ('I1', '積', ''), 'coords': ('I1', '素', ''), 'shape': ('I1', '素', ''),
    'kind': ('D7', '素', '`track`'), 'srclang': ('D7', '素', '`track`'), 'default': ('D7', '素', '`track`'),
    'alpha': ('D1', '余り', '`input type=color`'), 'colorspace': ('V2', '余り', '`input type=color`'),
    'command': ('I1', '素', ''), 'commandfor': ('I1', '素', ''), 'closedby': ('I1', '素', '`dialog`'),
    'loading': ('D7', '素', '遅延読み込み'), 'decoding': ('D7', '素', ''), 'crossorigin': ('D7', '素', '資源の取得'),
}

# ---- input の種類: 名前 → (状態, 部品, 段, 備考)

INPUT_TYPES = {
    'text': ('✅', 'D6 I3', '余り', '`INPUT` の描画'), 'search': ('✅', 'D6 I3', '余り', ''), 'tel': ('✅', 'D6 I3', '余り', ''),
    'url': ('✅', 'D6 I3', '余り', ''), 'email': ('✅', 'D6 I3', '余り', ''), 'password': ('✅', 'D6 I3', '余り', '伏せ字'),
    'number': ('部分', 'D6 I3', '余り', '文字の欄と検証だけ（増減のボタンが無い）'),
    'checkbox': ('✅', 'D3 D4', '余り', '描画の種類 `CHECKBOX`・`TOGGLE`'), 'radio': ('✅', 'D3 D4', '余り', '描画の種類 `RADIO`'),
    'range': ('✅', 'D1 D4 I1', '余り', '描画の種類 `RANGE`'), 'color': ('✅', 'D1 D3', '余り', '色の見本'),
    'submit': ('✅', 'D1 D3 D6', '余り', '描画の種類 `BUTTON`'), 'reset': ('✅', 'D1 D3 D6', '余り', ''),
    'button': ('✅', 'D1 D3 D6', '余り', ''), 'hidden': ('✅', 'G1', '合成', '`display: none`'),
    'image': ('✖', 'D7 I1', '積', '画像のボタンとして描かない'), 'file': ('✖', 'I1', '積', '選ぶ部品が無い（検証だけ）'),
    'date': ('✖', 'D6 I3', '余り', '文字の欄になる'), 'time': ('✖', 'D6 I3', '余り', '文字の欄になる'),
    'month': ('✖', 'D6 I3', '余り', '文字の欄になる'), 'week': ('✖', 'D6 I3', '余り', '文字の欄になる'),
    'datetime-local': ('✖', 'D6 I3', '余り', '文字の欄になる'),
}
