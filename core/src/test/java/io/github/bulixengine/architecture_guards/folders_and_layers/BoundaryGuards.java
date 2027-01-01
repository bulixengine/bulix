package io.github.bulixengine.architecture_guards.folders_and_layers;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BX-324（決定 DA・DC。計画書 §1.4 ②③④①）: レイアウトと描画の境界の番人が数える式と、ファイルごとの上限の表
 * （{@code boundary-ceilings.txt}）。どれも BX-326・BX-330・BX-310・BX-323 で 0 にする式で、今ある読み手は上限として残し（増やさない。減ったら
 * 下げる）、表に無いファイル（新しいクラス）は 0 でなければならない。{@code -Dratchet.update=true} で表を今の数へ書き直す。
 * <ul>
 *   <li>{@link Guard#PHYSICAL_STYLE}: レイアウトがスタイルの物理の辺・寸法（{@code BoxGeomStyle} の余白・パディング・枠線・寸法・inset）と
 *       物理の事実（{@code StyleFacts} の {@code widthAuto}・{@code heightAuto}）を読む。論理の読み口 {@code LogicalBox} と、
 *       許した境界（横書きの速い道 {@code BoxGeometry}・アンカーの入口 {@code AnchorLogical}）の外では読まない</li>
 *   <li>{@link Guard#OVERFLOW_BYPASS}: {@code box.overflowX/Y} を直に読む（paint containment を {@code overflow: clip} へ正規化した
 *       {@code facts.overflowX/Y} を迂回する）。境界の内でも数える</li>
 *   <li>{@link Guard#PRIOR_WITHOUT_PSEUDO}: 前の断片を DOM の節の同一性だけで見つける（{@code f.box.node == box.node}）。同じ要素の
 *       {@code ::before}・{@code ::after}・{@code ::marker} の箱を取り違えるので、擬似要素の種類も照らす</li>
 *   <li>{@link Guard#CSS_STRING_PARSE}: レイアウトと描画が CSS の値を文字列から読み直す式（数の解析・分割・正規表現・語の照合・
 *       {@code CssSyntax}・{@code LengthResolver.compile}）。値は型付きの群で持つ（決定 DB）。呼び出し先の型で数える（BX-372。以前は綴りで数え、
 *       {@code List.replaceAll} を CSS の読み直しとして落とし、変数に受けた語との前方一致は数えなかった）。語の {@code equals} だけは綴り</li>
 *   <li>{@link Guard#DECLARATION_RETOKENIZE}: 宣言の前処理・展開・確かめの経路（BX-325 ①）が字句を読み直す式（{@code CssSyntax} の字句解析・
 *       {@code ParsedValue.parse}・宣言の値の書き戻し {@code valueText()}）。値は解析で読んだ {@code ParsedValue} のまま通す。残るのは
 *       字句しか無い入口（ホストが直に書いた表・{@code var()} を置き換えた値・{@code @supports} と CSSOM）だけ</li>
 *   <li>{@link Guard#UNIT_TABLE}: 単位の名前の照合（{@code endsWith("rem")}・{@code case "px"}・{@code replace("px", "")} ほか）と、換算の係数の
 *       手書き（{@code * 16f}・{@code * 4f / 3f}・{@code 2.54} ほか）。単位の表は {@code CssUnits} の 1 か所で（決定 DB）、写しの表は {@code em}・
 *       {@code rem} を決め打ちにしたり単位を欠いたりする（計画書 §1.5 ⑦）</li>
 *   <li>{@link Guard#VALUE_WORDS}: 数に換算する語（字の大きさ {@code larger} ほか・字の太さ {@code bolder} ほか・線の幅 {@code thick} ほか）の照合。
 *       換算の表は {@code FontValues} と {@code LineWidth} の 1 か所ずつ（BX-399A の続き。以前は線の幅が 4 か所、相対の太さが 4 か所にあった）</li>
 *   <li>{@link Guard#BASELINE_SHAPE}: 描画・はみ出しの計算・ホストの編集の重ね描き（{@code core/l5_host}）の中の、ascent と descent を半分にして縦に置く式の形（名前に依らない。§1.5 ⑩）。
 *       ベースラインの規則は {@code Baselines} の 1 か所で、描画は行の片と部品の断片に記録した位置を読む（BX-330 ⑤ で 0）</li>
 *   <li>{@link Guard#PHYSICAL_OUT}: レイアウトが出力を物理の枠へ写す式（{@code WritingModeConverter} の物理の矩形・辺・座標）。物理へは描画の
 *       出口（{@code SceneEmitter}）が写す（決定 DA。§1.5 ⑩: 以前はアンカーのスクロール追従の矩形と切り出した断片の辺の印がレイアウトで写した。
 *       BX-399A で、流れの外の箱の余白も論理の辺で渡して 0）</li>
 *   <li>{@link Guard#VIEW_SIZE}: 箱の組み立て（{@code core/l2_document/box_tree}）とレイアウトが、ビューの大きさを持ち主から読む式（BX-399B）。使い回しの鍵は
 *       {@code ==} の箱と {@code ConstraintSpace}・{@code MinMaxContext} なので、鍵に無いビューの大きさを読む値は古いまま残る（不具合 40・42）。
 *       大きさは根の {@code ConstraintSpace} と箱の入力（{@code BoxExtras.lineBasis}・置換要素の候補）に入れ、変化は {@code RestyleTargets} が
 *       知らせる。許すのは大きさを持つ {@code StyleSource} と、知らせる {@code RestyleTargets} だけ</li>
 * </ul>
 *
 * <p>BX-330 ①: 次の番人は名前の綴りでなく、コンパイルしたクラスの定数プールの型の参照で数える（{@link ClassRefs}。局所の名前・別名・
 * 補助を通しても持ち主の型で数える。§1.5 ⑤⑦）。数はファイルごとの参照する別々のメンバーの数。</p>
 * <ul>
 *   <li>{@link Guard#DOM_READ}: 描画（{@code core/l4_paint}）とレイアウト（{@code core/l3_layout}）が DOM（{@code core.l2_document.dom}・{@code org.w3c.dom}）の型のメンバーを読む・呼ぶ・作る。
 *       要素の定義（{@link #ELEMENT_DEFINITIONS}）と、{@link Guard#DOM_TAG} が数える要素の名前の読みは除く。BX-330 ② で 0。BX-323D（決定 DN）で
 *       節の同一性の札（{@code HtmlNode#key}・{@code #nodeId}・{@code #paintHandle}・{@code #scrollContentKey}・{@code #isPseudoNode}）の例外を
 *       外した（以前は「不変の札」として数えず、確定したフレームが描くたびに生きた節の番号と鍵を読み、フレームの後の DOM の変更が古いフレームに
 *       現れた。番号と鍵は箱が写した {@code BoxNode#number}・{@code #key()} を読む）</li>
 *   <li>{@link Guard#DOM_TAG}: 要素の名前（{@code HtmlNode#tag}）と節から引く要素の定義（{@code HtmlNode#definition}・{@code #is}・{@code ElementRegistry}）の読み。BX-323C で 0（描画は箱の木が
 *       写した値を読む）</li>
 *   <li>{@link Guard#CSS_HELPER}: 描画とレイアウトが、文字列を受け取る {@code core.l2_document.css}・{@code core.l1_base.media} のメソッドを呼ぶ（CSS の値を補助を
 *       通して読み直す。名前の綴りで見る {@link Guard#CSS_STRING_PARSE} は補助の中を数えない）。値の読みでない口（{@link #NOT_VALUE_READS}）は除く。
 *       字句の木 {@code CssSyntax} の口は、文字列を受け取らないものも数える（BX-323B。値は宣言を読むときに 1 度だけ型にする）</li>
 *   <li>{@link Guard#USED_EDGES}: 描画（{@code core/l4_paint}）とビューの問い合わせ（{@code core/l5_host/live_view}）が、箱の縁（余白・枠線・パディングの長さ）と
 *       行の高さをスタイルから解き直す（BX-399A で 0。縁は断片と行の箱の分が持つ {@code UsedEdges}、行の寸法は行の断片を読む）</li>
 *   <li>{@link Guard#UNIT_RESOLVE}: スタイルの段（{@code core/l2_document/css}）の外で、長さの単位を px にする（{@code LengthUnits} の口・{@code UnitBasis} を作る口・
 *       単位の換算の係数）。算出後の長さは px と割合だけなので、残るのは文書のスタイルの算出を通らない SVG の {@code SvgUnits} の 1 か所。
 *       {@code font-size} の換算 {@code FontValues#sizePx} も、中で単位を解くので数える</li>
 *   <li>{@link Guard#LAYER_SOURCE}: 描画（{@code core/l4_paint}）が、層の控え {@code LayerSource}（箱・断片・スタイルへの参照）を引く（BX-399C で 0。描画は
 *       層が解いて持つ値だけを読む）。シーンの組み立て・当たり判定・問い合わせのファイル（{@link #READS_LAYER_SOURCES}）は除く。{@code background-clip: text}
 *       のマスクの文字だけは、文字の層の命令の入力を作り直す（{@code BoxPaint#of}。上限 1）</li>
 *   <li>{@link Guard#LAYER_STYLE}: 当たり判定と、入力への答え（{@code core/l5_host} の {@code frame}・{@code media}・{@code surface}・{@code window}）が、控えから箱・断片・スタイルを引いて値の意味を解く（BX-399C で 0。
 *       {@code LayerSource} が解いた答え〔{@code #takesPointer}・{@code #cursor} ほか〕を読む）</li>
 * </ul>
 */
final class BoundaryGuards {
    private BoundaryGuards() {}

    static final String TABLE = "boundary-ceilings.txt";

    private static final String HEADER = "# BoundaryGuards の上限（BX-324。形式: 番人/ファイル | 上限）。増やさない。0 にしたら行を消す\n"
            + "# physical・overflow・prior-node は BX-326 ①③ で 0 にした（行は無い。新しい読み手は 0 でなければならない）\n"
            + "# css-parse: レイアウトと描画の CSS の文字列の読み直し（BX-326・BX-330・BX-310・BX-323・BX-329 で 0。残る PaintParts の 2 は層と部品の番地の照合で CSS の値でない。呼び出し先の型で数える）\n"
            + "# retokenize: 宣言の前処理・展開・確かめの経路の字句の読み直し（BX-325 ①。残りは字句しか無い入口と、規則を読む CssParser の構文の段）\n"
            + "# BX-330 ① の型と形の番人（数はファイルごと。型の参照の番人は参照する別々のメンバーの数）:\n"
            + "#   unit-table: CssUnits の外の単位の名前の照合（BX-330 ④ で ImageSources・TextStroke・TransformOrigin・補間の一括指定を 0。残りは割合の % の字句・数式の関数名・SVG・canvas・補間の BX-321）\n"
            + "#   physical-out: レイアウトが出力を物理の枠へ写す WritingModeConverter の口（BX-330 ⑤。BX-399A で AnchorPlacement の余白も 0。行は無い）\n"
            + "#   view-size: 箱の組み立てとレイアウトがビューの大きさを読む口（BX-399B。レイアウトは 0: 大きさは記憶の鍵 ConstraintSpace・MinMaxContext と箱の入力だけを通る。残る 3 つは箱の入力の値か canvas の字へ写す所で、使い回すかの判断に使わない）\n"
            + "#   baseline-shape: 描画の ascent・descent を半分にする式（BX-330 ⑤ で 0。部品の文字・textarea の行は断片に記録した Baselines#controlText を、正立の字の縦の原点は書体を読む。行は無い）\n"
            + "#   dom-read: 描画・レイアウトの DOM の型のメンバーの読み（dom-tag を除く。BX-330 ② で 0。BX-323D で節の同一性の札の例外も外した）\n"
            + "#   dom-tag: 要素の名前と節から引く要素の定義の読み（BX-323C で 0。箱の def を読む）\n"
            + "#   css-helper: 描画・レイアウトが文字列を受け取る core.l2_document.css・core.l1_base.media の口を呼ぶ（BX-330 ④ でレイアウトの表・タブ・揃えと transform-origin を 0。BX-329 ③ でキーフレーム・緩急を型付きにして 0。行は無い）\n"
            + "#   used-edges: 描画とビューの問い合わせが箱の縁・行の高さをスタイルから解き直す（BX-399A で 0。行は無い）\n"
            + "#   unit-resolve: スタイルの段の外で長さの単位を px にする口（BX-399A。文書のスタイルの算出を通らない SVG の SvgUnits だけ）\n"
            + "#   layer-source: 描画が層の控え LayerSource を引く（BX-399C。background-clip: text のマスクの文字の入力を作り直す BoxPaint#of の 1 か所だけ）\n"
            + "#   layer-style: 当たり判定・入力への答えが控えの箱・断片・スタイルを引く（BX-399C で 0。行は無い）\n";

    private static final String PHYS = "(?:(?:margin|padding|border)(?:Top|Right|Bottom|Left)(?:Width|Style|Color)?|width|height|minWidth|maxWidth"
            + "|minHeight|maxHeight|top|right|bottom|left)";
    private static final Pattern BOX_PHYS = Pattern.compile("\\.box\\." + PHYS + "\\b(?!\\s*\\()");
    private static final Pattern FACTS_PHYS = Pattern.compile("\\.facts\\.(?:widthAuto|heightAuto)\\b");
    /** スタイルの縁の長さの欄（{@link Guard#USED_EDGES}）。 */
    private static final Pattern EDGE_LENGTH = Pattern.compile("(?:margin|padding)(?:Top|Right|Bottom|Left)|border(?:Top|Right|Bottom|Left)Width");
    /** 局所の名前に {@code st.box} を受けた式（{@code var b = st.box;}）。その名前の物理の欄も数える。 */
    private static final Pattern BOX_LOCAL = Pattern.compile("(?:var|BoxGeomStyle)\\s+(\\w+)\\s*=\\s*[\\w.()]*\\.box\\s*;");
    private static final Pattern OVERFLOW = Pattern.compile("\\.box\\.overflow[XY]\\b");
    private static final Pattern PRIOR_NODE = Pattern.compile("\\.node\\s*==\\s*[\\w.\\[\\]()]*\\.node\\b");
    /** 語の照合（定数プールの {@code String#equals} は引数がリテラルかを区別しないので、ここだけ綴りで数える）。 */
    private static final Pattern LITERAL_EQUALS = Pattern.compile("\\.equals\\(\"");
    /** 文字列を読み解く口（{@code java.lang.String} の、文字列を受け取るか引数の無いもの。字 1 つを探す口は本文を読む側も使うので除く）。 */
    private static final Set<String> STRING_PARSERS = Set.of("split", "matches", "replaceAll", "replaceFirst", "replace", "toLowerCase", "startsWith",
            "endsWith", "equalsIgnoreCase", "contains", "indexOf", "trim", "strip");
    private static final Set<String> NUMBER_TYPES = Set.of("java/lang/Float", "java/lang/Double", "java/lang/Integer", "java/lang/Long");

    /** 文字列を数・語・部分へ読み解く呼び出しか。 */
    private static boolean parsesString(ClassRefs.Member m) {
        String o = m.owner(), n = m.name();
        if (o.equals("java/lang/String")) return STRING_PARSERS.contains(n) && !m.descriptor().startsWith("(I") && !m.descriptor().startsWith("(C");
        return NUMBER_TYPES.contains(o) && (n.startsWith("parse") || n.equals("valueOf") && m.descriptor().startsWith("(Ljava/lang/String;"))
                || o.equals("java/util/regex/Pattern") || o.equals("io/github/bulixengine/core/l2_document/css/css_syntax/CssSyntax")
                || o.equals("io/github/bulixengine/core/l2_document/css/property_values/length_and_calc/LengthResolver") && n.equals("compile");
    }

    private static final Pattern RETOKENIZE = Pattern.compile("\\bCssSyntax\\.(?:tokenize|parseComponentValues|parseDeclarationList|words)\\("
            + "|\\bParsedValue\\.parse\\(|\\.valueText\\(\\)");

    private static final String UNIT = "(?:px|em|rem|vw|vh|vmin|vmax|pt|pc|cm|mm|in|q|deg|rad|grad|turn|s|ms|ch|ex|lh|rlh|cqw|cqh|cqi|cqb|dpi|dppx"
            + "|dpcm|x|%)";
    /** 単位の名前の照合と、換算の係数の手書き（文字列を残した本文で数える。{@code * 16f) / 16f} は 1/16 への丸めで、単位でない）。 */
    private static final Pattern UNIT_MATCH = Pattern.compile("(?:endsWith|equals|equalsIgnoreCase|contains|containsIgnoreCase|indexOf|lastIndexOf"
            + "|replace|replaceAll|replaceFirst|split)\\(\"" + UNIT + "\"\\s*[,)]|(?:regionMatches|\\bis)\\([^()]*\"" + UNIT + "\""
            + "|case\\s+\"" + UNIT + "\"(?:\\s*,\\s*\"" + UNIT + "\")*\\s*(?:->|:)"
            + "|\\*\\s*(?:16(?:\\.0)?[fd]|16\\.0|0?\\.16[fd]?)\\b(?!\\)\\s*/)|\\*\\s*4(?:\\.0)?[fd]?\\s*/\\s*3(?:\\.0)?[fd]?\\b"
            + "|\\b(?:2\\.54|25\\.4)[fd]?\\b|\\b96(?:\\.0)?[fd]?\\s*/\\s*72");
    private static final String WORD = "(?:xx-small|x-small|x-large|xx-large|xxx-large|smaller|larger|bolder|lighter|thin|thick)";
    /** 数に換算する語の照合（文字列を残した本文で数える）。 */
    private static final Pattern WORD_MATCH = Pattern.compile("(?:startsWith|equals|equalsIgnoreCase|contains|containsKey|regionMatches|\\bis)\\([^()]*\""
            + WORD + "\"|case\\s+(?:\"[^\"]*\"\\s*,\\s*)*\"" + WORD + "\"|\"" + WORD + "\"\\s*,\\s*[0-9]");
    /**
     * 書体の ascent と descent（{@code .ascent(}・{@code .descent(} の呼び出しと、それを受けた局所の名前。局所の名前は何でもよい）を同じ行で
     * 使い、半分にする式（{@code (h + ascent - descent) / 2} の形）。
     */
    /** レイアウトから物理の枠へ写す {@code WritingModeConverter} の口（論理への写し {@code logicalX/Y}・{@code between} は数えない）。 */
    private static final Pattern PHYSICAL_MAP = Pattern.compile("\\bWritingModeConverter\\.(?:rect|physicalEdges|x|y|width|height)\\(");
    /** 持ち主を通したビューの大きさの読み（{@code s.viewportW}・{@code styles.viewportH()}・{@code this.viewportW = …}・{@code vp.rootW()}）。 */
    private static final Pattern VIEW_EXTENT = Pattern.compile("(?:\\.|::)\\s*(?:get)?(?:(?i:viewport|view|icb)(?:W|H|Width|Height)|root[WH]|v[wh])\\b");
    private static final Pattern ASCENT_SOURCE = Pattern.compile("(\\w+)\\s*=\\s*[\\w.()]*\\.ascent\\("),
            DESCENT_SOURCE = Pattern.compile("(\\w+)\\s*=\\s*[\\w.()]*\\.descent\\("),
            HALF = Pattern.compile("/\\s*2(?:\\.0)?[fd]?\\b|\\*\\s*0?\\.5[fd]?\\b|>>\\s*1\\b");

    /**
     * 要素の定義（{@code core.l2_document.dom.element_definitions}。BX-323C・決定 DM）。箱を作るときに引いて箱へ写した不変の値（役割・置換の種類・部品・ホストの差し込み）で、
     * 生きた DOM の値を持たない。{@link Guard#DOM_READ}・{@link Guard#DOM_TAG} の外（描画・レイアウトは要素の名前の代わりにこれを読む）。
     */
    static final String ELEMENT_DEFINITIONS = "io/github/bulixengine/core/l2_document/dom/element_definitions/";

    /** 文字列を受け取るが CSS の値を読まない口（{@link Guard#CSS_HELPER} の外）: null の代わりの値・プロパティの名前の引き・媒体の URL と要素の id・再生の失敗の説明。 */
    static final Set<String> NOT_VALUE_READS = Set.of("Style#or", "PropertyRegistry#motionChannel", "VideoPlayer#<init>", "MediaOutcome#<init>");

    private static final String DOM_PKG = "io/github/bulixengine/core/l2_document/dom/";

    /** 宣言の前処理・展開・確かめの経路のファイル（{@link Guard#DECLARATION_RETOKENIZE}）。 */
    private static final List<String> DECLARATION_PATH = List.of("core/l2_document/css/stylesheet/declaration_block/CompiledDeclarations.java", "core/l2_document/css/computed_style/Shorthands.java",
            "core/l2_document/css/property_grammar/DeclarationCheck.java", "core/l2_document/css/property_grammar/ShorthandExpansion.java", "core/l2_document/css/css_syntax/CssWords.java",
            "core/l2_document/css/property_grammar/ShorthandExpanders.java", "core/l2_document/css/property_grammar/ShorthandWords.java", "core/l2_document/css/property_grammar/LayerShorthands.java",
            "core/l2_document/css/property_grammar/AlignShorthands.java", "core/l2_document/css/computed_style/LogicalProperties.java", "core/l2_document/css/stylesheet/declaration_block/DeclarationMemo.java", "core/l2_document/css/stylesheet/CssParser.java",
            "core/l2_document/css/stylesheet/declaration_block/InlineDeclarations.java", "core/l2_document/css/stylesheet/declaration_block/PresentationalHints.java");

    private static final String LAYER_SOURCES = "io/github/bulixengine/core/l4_paint/scene_building/scene_layer/LayerSource";

    /** 層の控えを引いてよい {@code core/l4_paint} のファイル（{@link Guard#LAYER_SOURCE} の外）: シーンの組み立てと命令の作り手・当たり判定・問い合わせ。 */
    private static final Set<String> READS_LAYER_SOURCES = Set.of(
            "core/l4_paint/box_painting/TablePartBackground.java", "core/l4_paint/scene_building/scene_layer/BoxPaint.java", "core/l4_paint/scene_building/display_scene/CanvasBackground.java",
            "core/l4_paint/scene_building/InlineDrafts.java", "core/l4_paint/scene_building/LayerMaker.java", "core/l4_paint/scene_building/scene_layer/LayerSource.java",
            "core/l4_paint/scene_building/OofHosting.java", "core/l4_paint/scene_building/OofOrder.java", "core/l4_paint/scene_building/PrevLayers.java", "core/l4_paint/scene_building/scene_layer/SceneChildren.java",
            "core/l4_paint/scene_building/scene_layer/SceneChunk.java", "core/l4_paint/scene_building/SceneEmitter.java", "core/l4_paint/scene_building/SceneInlineBuilder.java",
            "core/l4_paint/scene_building/scene_layer/SceneLayer.java", "core/l4_paint/scene_building/scene_layer/SceneNodes.java",
            "core/l4_paint/scene_building/scene_query/PanelHits.java", "core/l4_paint/scene_building/scene_query/SceneHit.java", "core/l4_paint/scene_building/scene_query/SceneHitGeometry.java",
            "core/l4_paint/scene_building/scene_query/SceneLines.java", "core/l4_paint/scene_building/scene_query/SceneLocation.java", "core/l4_paint/scene_building/scene_query/SceneQuery.java");

    enum Guard {
        PHYSICAL_STYLE("physical", List.of("core/l3_layout"), Set.of("core/l3_layout/constraint_space/LogicalBox.java",
                "core/l3_layout/constraint_space/BoxGeometry.java", "core/l3_layout/absolute_position/AnchorLogical.java")),
        OVERFLOW_BYPASS("overflow", List.of("core/l3_layout", "core/l2_document/box_tree"), Set.of()),
        PRIOR_WITHOUT_PSEUDO("prior-node", List.of("core/l3_layout", "core/l2_document/box_tree"), Set.of()),
        /** 上限の残る {@code PaintParts} の前方・後方一致は、層と部品の番地の綴りの照合で CSS の値でない。 */
        CSS_STRING_PARSE("css-parse", List.of("core/l3_layout", "core/l4_paint"), Set.of()),
        DECLARATION_RETOKENIZE("retokenize", DECLARATION_PATH, Set.of()),
        UNIT_TABLE("unit-table", List.of("core"), Set.of("core/l1_base/primitives/css_units/CssUnits.java")),
        VALUE_WORDS("value-words", List.of("core"), Set.of("core/l2_document/css/property_values/text_and_font/FontValues.java", "core/l2_document/css/property_values/shape_and_corner/LineWidth.java")),
        PHYSICAL_OUT("physical-out", List.of("core/l3_layout"), Set.of("core/l3_layout/flow_placement/WritingModeConverter.java")),
        VIEW_SIZE("view-size", List.of("core/l3_layout", "core/l2_document/box_tree"), Set.of("core/l2_document/box_tree/box_inputs/StyleSource.java", "core/l2_document/box_tree/RestyleTargets.java")),
        BASELINE_SHAPE("baseline-shape", List.of("core/l4_paint", "core/l3_layout/table_layout/ScrollableOverflow.java", "core/l5_host"), Set.of()),
        DOM_READ("dom-read", List.of("core/l4_paint", "core/l3_layout"), Set.of()),
        DOM_TAG("dom-tag", List.of("core/l4_paint", "core/l3_layout"), Set.of()),
        CSS_HELPER("css-helper", List.of("core/l4_paint", "core/l3_layout"), Set.of()),
        USED_EDGES("used-edges", List.of("core/l4_paint", "core/l5_host/live_view"), Set.of()),
        UNIT_RESOLVE("unit-resolve", List.of("core", "extension", "host", "inspect", "internal", "platform", "testing", "ui", "web"),
                Set.of("core/l2_document/css/", "core/l1_base/primitives/css_units/CssUnits.java")),
        LAYER_SOURCE("layer-source", List.of("core/l4_paint"), READS_LAYER_SOURCES),
        LAYER_STYLE("layer-style", List.of("core/l4_paint/scene_building/scene_query/PanelHits.java", "core/l4_paint/scene_building/scene_query/SceneHit.java", "core/l4_paint/scene_building/scene_query/SceneHitGeometry.java",
                "core/l4_paint/scene_building/scene_query/SceneHitTest.java", "core/l5_host/frame_handoff", "core/l5_host/host_media", "core/l5_host/view_surface", "core/l5_host/native_window", "core/l5_host/EngineRuntime.java"), Set.of());

        final String key;
        final List<String> roots;
        /** 範囲の外にするファイル（{@code /} で終わる物は、その下の全て）。 */
        final Set<String> allowed;

        Guard(String key, List<String> roots, Set<String> allowed) {
            this.key = key;
            this.roots = roots;
            this.allowed = allowed;
        }

        boolean allows(String file) {
            return allowed.contains(file) || allowed.stream().anyMatch(a -> a.endsWith("/") && file.startsWith(a));
        }

        /** コンパイルしたクラスの型の参照で数える番人か（{@link #count(ClassRefs.Refs)}）。 */
        boolean byClass() {
            return this == DOM_READ || this == DOM_TAG || this == CSS_HELPER || this == CSS_STRING_PARSE || this == USED_EDGES || this == UNIT_RESOLVE
                    || this == LAYER_SOURCE || this == LAYER_STYLE;
        }

        /** 本文の綴りで数える番人か（{@link #CSS_STRING_PARSE} は両方。{@link #LITERAL_EQUALS} の理由を見る）。 */
        boolean bySource() {
            return !byClass() || this == CSS_STRING_PARSE;
        }

        /** 文字列の中身を残した本文で数える番人か。 */
        boolean keepsStrings() {
            return this == UNIT_TABLE || this == VALUE_WORDS;
        }

        /** 1 つのソースのファイルのクラスが参照する、番人の数える別々のメンバー。 */
        List<String> members(ClassRefs.Refs refs) {
            List<String> out = new ArrayList<>();
            for (ClassRefs.Member m : refs.members()) {
                String b = m.brief();
                boolean hit = switch (this) {
                    case DOM_READ -> (m.owner().startsWith(DOM_PKG) || m.owner().startsWith("org/w3c/dom/"))
                            && !m.owner().startsWith(ELEMENT_DEFINITIONS) && !tagRead(m);
                    case DOM_TAG -> m.owner().startsWith(DOM_PKG) && tagRead(m);
                    case CSS_HELPER -> !m.field() && (m.owner().startsWith("io/github/bulixengine/core/l2_document/css/")
                            || m.owner().startsWith("io/github/bulixengine/core/l1_base/media/"))
                            && (m.descriptor().substring(0, m.descriptor().indexOf(')')).contains("Ljava/lang/String;")
                            || m.owner().startsWith("io/github/bulixengine/core/l2_document/css/css_syntax/CssSyntax"))
                            && !NOT_VALUE_READS.contains(b);
                    case CSS_STRING_PARSE -> parsesString(m);
                    case USED_EDGES -> resolvesEdges(m);
                    case UNIT_RESOLVE -> resolvesUnit(m);
                    case LAYER_SOURCE -> m.owner().equals(LAYER_SOURCES) || b.equals("SceneLayer#source") || b.equals("BoxPaint#of");
                    case LAYER_STYLE -> b.equals("LayerSource#style") || b.equals("LayerSource#box") || b.equals("LayerSource#frag");
                    default -> false;
                };
                if (hit && !out.contains(b)) out.add(b);
            }
            return out;
        }

        private static boolean resolvesEdges(ClassRefs.Member m) {
            return m.owner().endsWith("/BoxGeometry") || m.name().startsWith("lineHeight") && (m.owner().startsWith("io/github/bulixengine/core/l2_document/css/")
                    || m.owner().startsWith("io/github/bulixengine/core/l3_layout/")) || m.owner().endsWith("/BoxGeomStyle") && EDGE_LENGTH.matcher(m.name()).matches();
        }

        private static boolean resolvesUnit(ClassRefs.Member m) {
            return m.owner().equals("io/github/bulixengine/core/l2_document/css/property_values/length_and_calc/LengthUnits") || m.brief().equals("FontValues#sizePx")
                    || m.owner().equals("io/github/bulixengine/core/l2_document/css/property_values/length_and_calc/UnitBasis") && Set.of("<init>", "of", "initial").contains(m.name())
                    || m.owner().equals("io/github/bulixengine/core/l1_base/primitives/css_units/CssUnits$Unit") && Set.of("factor", "basis", "metric").contains(m.name());
        }

        private static boolean tagRead(ClassRefs.Member m) {
            return m.brief().equals("HtmlNode#tag") || m.brief().equals("HtmlNode#definition") || m.brief().equals("HtmlNode#is")
                    || m.owner().endsWith("/ElementRegistry");
        }

        /** 1 つのファイルの本文（注釈と文字列の中身を除いた）の中の数。 */
        int count(String code) {
            return switch (this) {
                case PHYSICAL_STYLE -> {
                    int n = hits(BOX_PHYS, code) + hits(FACTS_PHYS, code);
                    Set<String> locals = new LinkedHashSet<>();
                    Matcher m = BOX_LOCAL.matcher(code);
                    while (m.find()) locals.add(m.group(1));
                    for (String l : locals) n += hits(Pattern.compile("\\b" + Pattern.quote(l) + "\\." + PHYS + "\\b(?!\\s*\\()"), code);
                    yield n;
                }
                case OVERFLOW_BYPASS -> hits(OVERFLOW, code);
                case PRIOR_WITHOUT_PSEUDO -> {
                    int n = 0;
                    for (String line : code.split("\\R")) if (PRIOR_NODE.matcher(line).find() && !line.contains("pseudo")) n++;
                    yield n;
                }
                case CSS_STRING_PARSE -> hits(LITERAL_EQUALS, code);
                case DECLARATION_RETOKENIZE -> hits(RETOKENIZE, code);
                case UNIT_TABLE -> hits(UNIT_MATCH, code);
                case VALUE_WORDS -> hits(WORD_MATCH, code);
                case PHYSICAL_OUT -> hits(PHYSICAL_MAP, code);
                case VIEW_SIZE -> hits(VIEW_EXTENT, code);
                case BASELINE_SHAPE -> {
                    Pattern asc = metric(ASCENT_SOURCE, "ascent", code), desc = metric(DESCENT_SOURCE, "descent", code);
                    int n = 0;
                    for (String line : code.split("\\R")) {
                        if (asc.matcher(line).find() && desc.matcher(line).find() && HALF.matcher(line).find()) n++;
                    }
                    yield n;
                }
                case DOM_READ, DOM_TAG, CSS_HELPER, USED_EDGES, UNIT_RESOLVE, LAYER_SOURCE, LAYER_STYLE -> throw new IllegalStateException(this + " はクラスの参照で数える");
            };
        }
    }

    /** 書体の指標の呼び出し {@code .name(} か、それを受けた局所の名前。 */
    private static Pattern metric(Pattern source, String name, String code) {
        StringBuilder alt = new StringBuilder("\\." + name + "\\(");
        Matcher m = source.matcher(code);
        while (m.find()) alt.append("|\\b").append(Pattern.quote(m.group(1))).append("\\b");
        return Pattern.compile(alt.toString());
    }

    private static int hits(Pattern p, String code) {
        int n = 0;
        Matcher m = p.matcher(code);
        while (m.find()) n++;
        return n;
    }

    /** {@code main}（{@code …/bulixengine}）の下の、番人の範囲のファイルごとの数（0 は除く。鍵は {@code main} からの相対パス）。 */
    static Map<String, Integer> measure(Guard g, Path main) throws IOException {
        Map<String, Integer> out = g.byClass() ? measureClasses(g, ClassRefs.mainClasses()) : new TreeMap<>();
        if (g.bySource()) measureSources(g, main).forEach((f, n) -> out.merge(f, n, Integer::sum));
        return out;
    }

    /** 本文の綴りで数える番人の、{@code main} の下のファイルごとの数。 */
    static Map<String, Integer> measureSources(Guard g, Path main) throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        for (String r : g.roots) {
            Path root = main.resolve(r);
            if (!Files.isDirectory(root) && !Files.isRegularFile(root)) continue;
            for (Path f : Files.isRegularFile(root) ? List.of(root) : RatchetSupport.javaFiles(root)) {
                String rel = RatchetSupport.rel(main, f);
                if (g.allows(rel)) continue;
                int n = g.count(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), g.keepsStrings()));
                if (n > 0) out.put(rel, n);
            }
        }
        return out;
    }

    /** 型の参照で数える番人の、クラスの出力（根の場所か jar）の下のソースのファイルごとの数（鍵は {@code core/l4_paint/X.java} の形）。 */
    static Map<String, Integer> measureClasses(Guard g, Path classes) throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        for (String r : g.roots) {
            for (var e : ClassRefs.scan(classes, "io/github/bulixengine/" + r).entrySet()) {
                if (g.allows(e.getKey())) continue;
                int n = g.members(e.getValue()).size();
                if (n > 0) out.put(e.getKey(), n);
            }
        }
        return out;
    }

    /** 表の上限と今の数を比べた違反（増えた・表に無いファイル・減ったのに上限を下げていない）。 */
    static List<String> check(Guard g, Map<String, Integer> now, Map<String, Integer> ceilings) {
        List<String> bad = new ArrayList<>();
        Set<String> files = new LinkedHashSet<>(now.keySet());
        files.addAll(ceilings.keySet());
        for (String f : files) {
            int n = now.getOrDefault(f, 0), c = ceilings.getOrDefault(f, 0);
            if (n > c) bad.add(f + ": " + n + " 件（上限 " + c + "）— 新しい読み手を足さない");
            else if (n < c) bad.add(f + ": " + n + " 件に減った（上限 " + c + " を下げる。-Dratchet.update=true）");
        }
        return bad;
    }

    /** 表の 1 つの番人の上限（{@code 番人/ファイル | 上限}）。 */
    static Map<String, Integer> ceilings(Guard g) throws IOException {
        Map<String, Integer> out = new TreeMap<>();
        for (var e : RatchetSupport.read(RatchetSupport.table(TABLE), 2).entrySet()) {
            String k = e.getKey();
            if (k.startsWith(g.key + "/")) out.put(k.substring(g.key.length() + 1), Integer.parseInt(e.getValue()[0]));
        }
        return out;
    }

    /** 全ての番人の今の数で表を書き直す（{@code -Dratchet.update=true}）。 */
    static void update(Path main) throws IOException {
        List<String> rows = new ArrayList<>();
        for (Guard g : Guard.values()) for (var e : measure(g, main).entrySet()) rows.add(g.key + "/" + e.getKey() + " | " + e.getValue());
        RatchetSupport.write(RatchetSupport.table(TABLE), HEADER, rows);
    }
}
