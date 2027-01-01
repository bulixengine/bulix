package io.github.bulixengine.architecture_guards.folders_and_layers;

import static io.github.bulixengine.architecture_guards.ArchitectureSources.checkCodeLines;
import static io.github.bulixengine.architecture_guards.ArchitectureSources.repoRoot;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.architecture_guards.ClassRefs;
import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * レイアウトと描画が読んでよいものの番人。レイアウトは描画だけの群を読まず、どちらも生きた DOM と CSS の文字列を読まない（箱の木が写した値と
 * 型付きのスタイルを読む。読むと、箱が {@code ==} のまま元だけが変わったときに古い値を返す）。数える式と上限の表は {@link BoundaryGuards}。
 */
public class LayoutPaintGuardTest {

    /** 描画だけの群とその読み手（{@code Style} の補助）。 */
    private static final Pattern PAINT_GROUP_READ = Pattern.compile(
            "\\.(inheritedPaint|visual)\\b|\\b(InheritedPaintStyle|VisualStyle)\\b|\\.(visPx|borderColor|outlineColor|columnRuleColor)\\(");

    public static List<String> checkPaintGroupReads(Path dir) throws IOException {
        return checkCodeLines(dir, PAINT_GROUP_READ);
    }

    @Test
    void fragmentLayoutDoesNotReadPaintOnlyGroups() throws IOException {
        List<String> bad = checkPaintGroupReads(repoRoot().resolve("core/src/main/java/io/github/bulixengine/core/l3_layout"));
        assertEquals(List.of(), bad, "新経路のレイアウトが描画だけの群を読んでいる（BX-176）");
    }

    /**
     * 描画（{@code core/l4_paint}）とレイアウト（{@code core/l3_layout}）は生きた DOM の木を読まない（決定 F・BX-320）。描画が読む DOM の値は箱の木が
     * {@code BoxNode.values}（{@code DomValues}）に写し、要素の意味（文書の根・ルート要素・{@code fieldset}・{@code legend}・{@code br}・{@code wbr}）は
     * {@code BoxNode.role}、置換要素の属性は {@code BoxNode.replaced()} から読む（DOM を読むと、箱が {@code ==} のまま DOM だけが変わったときに
     * キャッシュが古い値を返す）。BX-330 ①: 以前は属性・文字の getter の名前と {@code .node.} の綴りだけを見て、局所の名前・別の補助
     * （{@code HtmlMarkup}）を通した読み・節の生成を数えなかった（計画書 §1.5 ⑤）。今はコンパイルしたクラスの定数プールの DOM の型のメンバーを
     * 数える（{@link BoundaryGuards.Guard#DOM_READ}）。BX-323D（決定 DN）: 節の番号と鍵（{@code HtmlNode#key}・{@code #paintHandle} ほか）も数える
     * （確定したフレームは箱が写した番号と鍵を読み、生きた DOM を読まない）。
     */
    @Test
    void paintAndLayoutDoNotReadTheDom() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DOM_READ, "描画・レイアウトが DOM の型のメンバーを読んでいる（箱の木が写した値を読む。決定 F・BX-330 ②）");
    }

    /** 要素の名前（{@code HtmlNode#tag}）と節から引く要素の定義の読みは上限で止める（BX-323C で 0。箱が写した {@code def} を読む）。 */
    @Test
    void elementNamesAreReadOnlyUnderTheCeilings() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DOM_TAG, "描画・レイアウトが要素の名前・節の要素の定義を新しく読んでいる（箱の def を読む。BX-323C で 0）");
    }

    /** レイアウトは物理の辺・寸法・事実を論理の読み口 {@code LogicalBox} と許した境界の外で読まない（BX-326 で 0。新しい読み手は 0）。 */
    @Test
    void layoutReadsPhysicalStyleOnlyThroughLogicalBox() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PHYSICAL_STYLE, "レイアウトが物理のスタイルを LogicalBox の外で読んでいる（論理の辺で読む）");
    }

    /** {@code box.overflowX/Y} を直に読まない（paint containment の正規化を迂回する。{@code facts.overflowX/Y} を読む）。 */
    @Test
    void layoutReadsOverflowThroughStyleFacts() throws IOException {
        assertBoundary(BoundaryGuards.Guard.OVERFLOW_BYPASS, "box.overflowX/Y を直に読んでいる（facts.overflowX/Y を読む）");
    }

    /** 前の断片を DOM の節の同一性だけで照らさない（同じ要素の擬似要素の箱を取り違える。{@code pseudo} も照らす）。 */
    @Test
    void priorFragmentsAreMatchedWithTheirPseudoKind() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PRIOR_WITHOUT_PSEUDO, "前の断片を node == だけで照らしている（pseudo も照らす）");
    }

    /** レイアウトと描画は CSS の値を文字列から読み直さない（型付きの群の値を読む。決定 DB）。 */
    @Test
    void layoutAndPaintDoNotReparseCssStrings() throws IOException {
        assertBoundary(BoundaryGuards.Guard.CSS_STRING_PARSE, "レイアウト・描画が CSS の値を文字列から読み直している（型付きの値を読む）");
    }

    /**
     * 宣言の前処理・展開・確かめの経路は字句を読み直さない（BX-325 ①: 解析で読んだ {@code ParsedValue} を通す。以前は受け取るかの照合・
     * 展開・展開した値の照合のたびに読み直し、文書を開く経路でスタイルシートの字数の約 1.8 倍を余分に読んでいた）。
     */
    @Test
    void declarationPathDoesNotRetokenizeValues() throws IOException {
        assertBoundary(BoundaryGuards.Guard.DECLARATION_RETOKENIZE, "宣言の経路が字句を読み直している（ParsedValue を通す）");
    }

    /**
     * ベースラインの式（行に揃える・字を描くベースライン・半分の行間・行の中の置き方・合成）の名前。描画の命令の欄 {@code runBaseline(i)} は
     * 読むだけなので当てない。
     */
    static final Pattern BASELINE_FORMULA = Pattern.compile(
            "\\bBaselines\\b|\\b(alignBaseline|leadingAbove|centralBaseline|baselineOf|itemBaseline)\\b|InlineFlow\\.runBaseline");

    /**
     * ベースラインの規則は {@code Baselines} の 1 か所（BX-308 ④・決定 DA）: 描画（{@code core/l4_paint}）とはみ出しの計算
     * （{@code ScrollableOverflow}）はレイアウトが行の片に記録した文字の並びの位置を読むだけで、式を写さない。レイアウトの中でも式の名前を
     * 持つメソッドを {@code Baselines} の外に定義しない（以前は 6 か所に写しがあり、中央のベースラインを直すと写しの一部を直し忘れた）。
     */
    @Test
    void baselineFormulasLiveInOnePlace() throws IOException {
        Path main = repoRoot().resolve("core/src/main/java/io/github/bulixengine/core");
        List<String> bad = new ArrayList<>(checkCodeLines(main.resolve("l4_paint"), BASELINE_FORMULA));
        bad.addAll(checkCodeLines(RatchetSupport.source("ScrollableOverflow"), BASELINE_FORMULA));
        // はみ出しの計算は書体を引いて文字の並びを測り直さない（字の下も行の片の記録 descent を読む）
        bad.addAll(checkCodeLines(RatchetSupport.source("ScrollableOverflow"), Pattern.compile("\\.face\\(")));
        Pattern definition = Pattern.compile("\\bstatic\\s+\\w+\\s+(alignBaseline|runBaseline|leadingAbove|centralBaseline|baselineOf|itemBaseline|baselineY|synthesize)\\s*\\(");
        for (String hit : checkCodeLines(main, definition)) {
            if (!hit.replace('\\', '/').startsWith("l3_layout/layout_fragment/Baselines.java:")) bad.add(hit);
        }
        assertEquals(List.of(), bad, "ベースラインの式が Baselines の外にある（描画とはみ出しは行の片の記録を読む。BX-308 ④）");
    }

    /**
     * ベースラインの式は名前でなく形でも見る（BX-330 ①: 描画に名前の違う予備の式〔{@code (h + ascent - descent) / 2}〕が残っていた。§1.5 ⑩）。
     * 描画とはみ出しの計算の中の、ascent と descent を同じ式で半分にする行を上限で止める（BX-330 ⑤ で 0）。
     */
    @Test
    void baselineFormulaShapesStayBounded() throws IOException {
        assertBoundary(BoundaryGuards.Guard.BASELINE_SHAPE, "描画が ascent・descent を半分にして縦に置く式を新しく持った（行の片の記録を読む）");
    }

    /**
     * レイアウトは出力を論理の軸のまま出し、物理の枠へは描画の出口が写す（決定 DA。BX-330 ⑤・§1.5 ⑩）。流れの外の箱の余白も論理の辺で渡す（BX-399A で 0）。
     */
    @Test
    void layoutLeavesPhysicalMappingToTheExit() throws IOException {
        assertBoundary(BoundaryGuards.Guard.PHYSICAL_OUT, "レイアウトが出力を物理の枠へ写している（論理のまま出し、SceneEmitter が写す）");
    }

    /** 単位の表は {@code CssUnits} の 1 か所（決定 DB）。外の単位の名前の照合を上限で止める（BX-330 ①。§1.5 ⑦）。 */
    @Test
    void unitNamesAreMatchedOnlyInCssUnits() throws IOException {
        assertBoundary(BoundaryGuards.Guard.UNIT_TABLE, "CssUnits の外で単位の名前を照らしている（単位は CssUnits・CssMath で読む）");
    }

    /**
     * 描画とレイアウトは文字列を受け取る {@code core.l2_document.css}・{@code core.l1_base.media} の補助を通して CSS の値を読み直さない（BX-330 ①: 綴りで見る
     * {@code css-parse} は {@code ImageSources}・{@code TransformOrigin} の中を数えなかった。§1.5 ⑦⑧）。
     */
    @Test
    void paintAndLayoutDoNotReparseThroughCssHelpers() throws IOException {
        assertBoundary(BoundaryGuards.Guard.CSS_HELPER, "描画・レイアウトが文字列を受け取る CSS の補助を新しく呼んでいる（型付きの値を読む）");
    }

    /** 箱の縁と行の高さは整形が 1 度だけ解き、描画と問い合わせは断片の値を読む（BX-399A。以前はシーンが 4 か所で解き直した）。 */
    @Test
    void paintReadsUsedEdgesFromFragments() throws IOException {
        assertBoundary(BoundaryGuards.Guard.USED_EDGES, "描画が箱の縁・行の高さをスタイルから解き直している（断片の UsedEdges を読む）");
    }

    /** 数に換算する語の表は {@code FontValues}（字の大きさ・太さ）と {@code LineWidth}（線の幅）の 1 か所ずつ（BX-399A の続き）。 */
    @Test
    void valueWordsAreConvertedInOnePlace() throws IOException {
        assertBoundary(BoundaryGuards.Guard.VALUE_WORDS, "FontValues・LineWidth の外で、数に換算する語を照らしている");
    }

    /** 長さの単位を px にするのはスタイルの段の {@code LengthUnits} だけ（BX-399A。以前は後の段の 36 か所がビューポートの単位を解いた）。 */
    @Test
    void unitsAreResolvedOnlyInTheStyleStage() throws IOException {
        assertBoundary(BoundaryGuards.Guard.UNIT_RESOLVE, "スタイルの段の外で長さの単位を px にしている（算出後の値は px と割合だけ）");
    }

    /** ビューの大きさは使い回しの鍵（{@code ConstraintSpace}・{@code MinMaxContext}）か箱の入力に入れてから使う（BX-399B。不具合 40・42）。 */
    @Test
    void theViewSizeReachesLayoutOnlyThroughKeys() throws IOException {
        assertBoundary(BoundaryGuards.Guard.VIEW_SIZE, "鍵の型を通さずにビューの大きさを読んでいる（ConstraintSpace か箱の入力に入れ、変化は RestyleTargets で知らせる）");
    }

    /** ビューの大きさの番人は、BX-399B で消した形（使い回しを切る例外の条件・レイアウトの作業域の欄）を数え、引数と鍵の値は数えない。 */
    @Test
    void viewSizeGuardCatchesReadersOutsideTheKeys() throws IOException {
        String compiler = "class J { boolean moved(StyleSource now) { return now.viewportW() != compiledWith.viewportW() || now.viewportH() != compiledWith.viewportH(); } }";
        String session = "class K { int viewportW; void begin(int viewportW) { this.viewportW = viewportW; }\n"
                + " float key(ConstraintSpace s) { return s.availableInline + s.percentBlock; /* s.viewportW */ } }";
        String frame = "class L { boolean same(Frame a, Frame b) { return a.vw == b.vw && a.width() == b.width(); } }";
        RatchetSupport.withTempSources(Map.of("core/l2_document/box_tree/J.java", compiler, "core/l3_layout/layout_fragment/K.java", session, "core/l3_layout/layout_fragment/L.java", frame,
                "core/l2_document/box_tree/box_inputs/StyleSource.java", compiler), dir -> assertEquals(Map.of("core/l2_document/box_tree/J.java", 4, "core/l3_layout/layout_fragment/K.java", 1, "core/l3_layout/layout_fragment/L.java", 2),
                BoundaryGuards.measure(BoundaryGuards.Guard.VIEW_SIZE, dir)));
    }

    /**
     * 描画は層の控え（箱・断片・スタイルへの参照）を引かない（BX-399C・原則 12）: 層が解いて持つ値だけを読む。以前は描画と入力の 16 の型が
     * {@code SceneLayer.style} を読み返し、層が前の段への参照と写しを持ち続けていた。
     */
    @Test
    void paintingDoesNotReadLayerSources() throws IOException {
        assertBoundary(BoundaryGuards.Guard.LAYER_SOURCE, "描画が層の控えを引いている（値は SceneLayerProps が解いて層か LayerGroup に持たせる）");
    }

    /** 当たり判定と入力への答えは、控えからスタイルを引いて値の意味を解かない（BX-399C。{@code LayerSource} が解いた答えを読む）。 */
    @Test
    void inputReadsAnswersInsteadOfStyles() throws IOException {
        assertBoundary(BoundaryGuards.Guard.LAYER_STYLE, "当たり判定・入力が控えの箱・スタイルを引いている（LayerSource に答えの口を足す）");
    }

    /** 型の参照の番人は局所の名前・メソッド参照・org.w3c.dom の口を持ち主の型で数え（節の番号と鍵も。BX-323D）、値の読みでない口は数えない。 */
    @Test
    void classGuardsCountMembersByOwnerType() throws IOException {
        ClassRefs.Refs refs;
        try (var in = BoundaryFixture.class.getResourceAsStream("BoundaryFixture.class")) {
            refs = ClassRefs.read(in);
        }
        assertEquals(List.of("HtmlNode#parent", "HtmlNode#paintHandle", "HtmlNode#key", "Element#getAttribute"), BoundaryGuards.Guard.DOM_READ.members(refs).stream().sorted(
                java.util.Comparator.reverseOrder()).toList());
        assertEquals(Set.of("HtmlNode#tag", "HtmlNode#is", "HtmlNode#definition"), Set.copyOf(BoundaryGuards.Guard.DOM_TAG.members(refs)));
        assertEquals(List.of("LengthUnits#px"), BoundaryGuards.Guard.CSS_HELPER.members(refs));
        assertEquals(Set.of("LengthUnits#px", "UnitBasis#of"), Set.copyOf(BoundaryGuards.Guard.UNIT_RESOLVE.members(refs)));
        assertEquals(Set.of("BoxGeomStyle#paddingLeft", "StyleFacts#lineHeightValue"), Set.copyOf(BoundaryGuards.Guard.USED_EDGES.members(refs)));
        assertEquals(List.of("SceneLayer#source", "LayerSource#box"), BoundaryGuards.Guard.LAYER_SOURCE.members(refs));
        assertEquals(List.of("LayerSource#box"), BoundaryGuards.Guard.LAYER_STYLE.members(refs));
        assertEquals(Set.of("String#trim", "String#startsWith", "String#split", "Float#parseFloat"),
                Set.copyOf(BoundaryGuards.Guard.CSS_STRING_PARSE.members(refs)), "並びの replaceAll・自分の型の matches・字を探す indexOf は数えない");
    }

    private static void assertBoundary(BoundaryGuards.Guard g, String message) throws IOException {
        Path main = RatchetSupport.mainRoot();
        if (RatchetSupport.UPDATE) {
            BoundaryGuards.update(main);
            return;
        }
        assertEquals(List.of(), BoundaryGuards.check(g, BoundaryGuards.measure(g, main), BoundaryGuards.ceilings(g)),
                message + "（表 " + BoundaryGuards.TABLE + "。BX-324）");
    }

    /** 単位と語の番人は、照合の形に依らず手書きの換算を数える（{@code <canvas>} と {@code @font-face} が持っていた形）。 */
    @Test
    void unitGuardsCatchHandWrittenConversions() throws IOException {
        String byHand = "class H { float f(String v) { float n = Float.parseFloat(v.replace(\"px\", \"\")); if (v.regionMatches(true, 2, \"em\", 0, 2)) return n * 16f;\n"
                + " return v.length() > 3 ? n * 4f / 3f : n * 96 / 72; }\n int g(int i, float x) { return i * 16 + Math.round(x * 16f) / 16f; } }";
        String words = "class I { float f(String v) { if (v.equals(\"larger\")) return 1; return switch (v) { case \"thin\" -> 1; case \"bold\", \"bolder\" -> 3; default -> 0; }; }\n"
                + " Object m = Map.of(\"xx-small\", 9f); String g() { return \"thick\"; } }";
        RatchetSupport.withTempSources(Map.of("core/l1_base/raster/H.java", byHand, "core/l1_base/text/I.java", words, "core/l2_document/css/property_values/text_and_font/FontValues.java", words), dir -> {
            assertEquals(Map.of("core/l1_base/raster/H.java", 5), BoundaryGuards.measure(BoundaryGuards.Guard.UNIT_TABLE, dir),
                    "照合の形と係数の手書きを数え、配列の添字・1/16 への丸めは数えない");
            assertEquals(Map.of("core/l1_base/text/I.java", 4), BoundaryGuards.measure(BoundaryGuards.Guard.VALUE_WORDS, dir), "語の照合と表を数え、出力の綴りは数えない");
        });
    }

    /** 境界の番人は、合成のソースの新しい読み手を数え、許した境界と注釈は数えない（番人が空振りしていないことの確認）。 */
    @Test
    void boundaryGuardsCatchNewReaders() throws IOException {
        String physical = "class A { float f(Style st, LayoutFragment f) { var b = st.box; return len(st.box.marginTop) + b.paddingLeft"
                + " + (st.facts.widthAuto ? 1 : 0) + f.marginLeft + iw.marginLeft(); /* st.box.marginTop */ } }";
        String overflow = "class B { boolean v(Style st) { return st.box.overflowX == null && st.facts.overflowY == null; } }";
        String prior = "class C { X f(Y prior, Z box) { if (prior.box.node == box.node) return 1;\n"
                + " if (p.box.node == box.node && p.box.pseudo == box.pseudo) return 2; } }";
        String parse = "class D { float f(String v) { return v.trim().equals(\"auto\") ? 0 : Float.parseFloat(v.split(\" \")[0]); } }";
        String units = "class E { float f(String v) { if (v.endsWith(\"rem\")) return 1; return switch (v) { case \"px\", \"em\" -> 2; default -> 3; }; }\n"
                + " String g() { return \"px\"; /* v.endsWith(\"em\") */ } }";
        String baseline = "class F { float y(Face face, float lh) { float asc = face.ascent(1), d = face.descent(1); float a = (lh + asc - d) / 2f;\n"
                + " return a + (lh - (face.ascent(1) + face.descent(1))) * 0.5f; }\n float z(float ascent, float descent) { return ascent - descent; } }";
        String exit = "class G { float[] f(int wm) { return WritingModeConverter.rect(wm, 0, 0, 1, 1, 2, 2); }\n"
                + " float g(int wm) { return WritingModeConverter.logicalX(wm, 0, 0, 0, 0, 0, 0); } }";
        RatchetSupport.withTempSources(Map.of("core/l3_layout/layout_fragment/A.java", physical, "core/l3_layout/layout_fragment/G.java", exit, "core/l3_layout/constraint_space/LogicalBox.java", physical,
                "core/l2_document/box_tree/B.java", overflow, "core/l3_layout/layout_fragment/C.java", prior, "core/l4_paint/D.java", parse, "core/l1_base/media/E.java", units,
                "core/l4_paint/F.java", baseline, "core/l1_base/primitives/css_units/CssUnits.java", units), dir -> {
            assertEquals(Map.of("core/l3_layout/layout_fragment/A.java", 3), BoundaryGuards.measure(BoundaryGuards.Guard.PHYSICAL_STYLE, dir),
                    "box の物理の欄・局所の名前・物理の事実を数え、断片の位置・メソッド・注釈・LogicalBox は数えない");
            assertEquals(Map.of("core/l2_document/box_tree/B.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.OVERFLOW_BYPASS, dir));
            assertEquals(Map.of("core/l3_layout/layout_fragment/C.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.PRIOR_WITHOUT_PSEUDO, dir));
            assertEquals(Map.of("core/l4_paint/D.java", 1), BoundaryGuards.measureSources(BoundaryGuards.Guard.CSS_STRING_PARSE, dir), "本文では語の equals だけを数える（残りは型の参照）");
            assertEquals(Map.of(), BoundaryGuards.measure(BoundaryGuards.Guard.DECLARATION_RETOKENIZE, dir), "宣言の経路の外は数えない");
            assertEquals(Map.of("core/l1_base/media/E.java", 2), BoundaryGuards.measure(BoundaryGuards.Guard.UNIT_TABLE, dir),
                    "単位の照合を数え、出力の綴り・注釈・CssUnits は数えない");
            assertEquals(Map.of("core/l4_paint/F.java", 2), BoundaryGuards.measure(BoundaryGuards.Guard.BASELINE_SHAPE, dir),
                    "書体の ascent と descent を同じ行で半分にする式を数える（受けた局所の名前に依らない。半分にしない式は数えない）");
            assertEquals(Map.of("core/l3_layout/layout_fragment/G.java", 1), BoundaryGuards.measure(BoundaryGuards.Guard.PHYSICAL_OUT, dir),
                    "物理への写しを数え、論理への写しは数えない");
            assertEquals(List.of("core/l4_paint/D.java: 4 件（上限 0）— 新しい読み手を足さない"),
                    BoundaryGuards.check(BoundaryGuards.Guard.CSS_STRING_PARSE, Map.of("core/l4_paint/D.java", 4), Map.of()));
        });
    }
}
