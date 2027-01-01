package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-308 ①: IFC 全体の行レベルの双方向の並べ替え（{@link InlineBidi}・{@link BidiLine}）。段落の段は文字の節・インライン要素・原子をまたいで
 * 1 回だけ求め、行を閉じるときに片・原子・箱の分を視覚の順に置き直す。描画は片の文字を描く順にするだけ（前の版は描画が片ごとに並べ替え、
 * 要素をまたぐ並べ替え・右から左の段落の字下げ・箱の縁・原子の位置を持たなかった）。
 *
 * <p>期待値は UAX #9 の規則から手で求めた視覚の順。ヘブライ文字（強い右から左）とラテン文字（強い左から右）だけを使い、書体の幅に依らない
 * 並びの順と左右の関係で確かめる。</p>
 */
class LineBidiTest {
    private static final String A = "א", B = "ב", G = "ג", D = "ד";

    private static SpikeView view(String body) {
        return new SpikeView("<html><body style='margin:0;font:16px/20px monospace'>" + body + "</body></html>", 800, 600);
    }

    private static LayoutFragment frag(LayoutFragment root, String id) {
        LayoutFragment f = InlineTextTest.frag(root, id);
        assertNotNull(f, id);
        return f;
    }

    /** 行の片を左から順に、描く順の文字列でつないだもの（片の x が左から増えることも確かめる。要素の境目の畳まれた空白は片に含まない）。 */
    private static String visual(LineFragment l) {
        StringBuilder sb = new StringBuilder();
        float prev = Float.NEGATIVE_INFINITY;
        LinePiece[] ps = l.pieces();
        for (int i = 0; i < ps.length; i++) {
            LinePiece p = ps[i];
            assertTrue(p.x() >= prev - 0.01f, "片は左から順: " + p.x() + " < " + prev);
            prev = p.x() + p.width();
            sb.append(l.visual(i, p.string()));
        }
        return sb.toString();
    }

    private static float spanX(LayoutFragment root, String id) {
        List<float[]> s = SpikeView.spans(root, id);
        assertFalse(s.isEmpty(), id);
        return s.get(0)[0];
    }

    /** 左から右の段落で、2 つの要素にまたがる右から左の語の連なりは、要素ごと逆の順に並ぶ（前の版は要素の順のまま）。 */
    @Test
    void rtlRunAcrossElementsIsReorderedAsAWhole() {
        LayoutFragment r = view("<div id=p>x <span id=s1>" + A + B + "</span> <span id=s2>" + G + D + "</span> y</div>").frame();
        LayoutFragment p = frag(r, "p");
        assertEquals("x" + D + G + B + A + "y", visual(p.lines[0]).replace(" ", ""));
        assertTrue(spanX(r, "s2") < spanX(r, "s1"), "後ろの要素が左");
    }

    /** 右から左の段落では、文字の節ごとの右から左の語が要素をまたいで右から順に並ぶ。 */
    @Test
    void rtlParagraphPlacesElementsFromTheRight() {
        LayoutFragment r = view("<div id=p dir=rtl><span id=a>" + A + "</span> <span id=b>" + B + "</span></div>").frame();
        assertTrue(spanX(r, "b") < spanX(r, "a"), "論理の順で後ろの要素が左");
    }

    /** 1 つの節の中で向きが変わる語は段の変わる所で割れ、右から左の片だけが印を持つ。 */
    @Test
    void mixedWordSplitsAtTheLevelChange() {
        LayoutFragment p = frag(view("<div id=p>ab" + A + B + "</div>").frame(), "p");
        LinePiece[] ps = p.lines[0].pieces();
        assertEquals(2, ps.length);
        assertFalse(p.lines[0].rtl(0));
        assertTrue(p.lines[0].rtl(1));
        assertEquals("ab" + B + A, visual(p.lines[0]));
        assertEquals(ps[0].x() + ps[0].width(), ps[1].x(), 0.01f, "続けて置く");
    }

    /** 行の原子（中立 U+FFFC）は周りの右から左の語の間で並べ替わる。 */
    @Test
    void atomIsReorderedWithItsNeighbours() {
        LayoutFragment r = view("<div id=p dir=rtl>" + A + " <span id=x style='display:inline-block;width:30px;height:10px'></span> "
                + B + "</div>").frame();
        LayoutFragment p = frag(r, "p");
        LineFragment l = p.lines[0];
        float atomX = l.atoms()[0].x();
        LinePiece[] ps = l.pieces();
        LinePiece a = ps[0].string().contains(A) ? ps[0] : ps[ps.length - 1];
        LinePiece b = a == ps[0] ? ps[ps.length - 1] : ps[0];
        assertTrue(b.x() < atomX && atomX < a.x(), "視覚の順は ב・原子・א: " + b.x() + " / " + atomX + " / " + a.x());
        assertEquals(SpikeView.find(r, "x")[0], l.x() + atomX, 0.5f, "原子の断片も同じ位置");
    }

    /** 原子の印は片の印の後ろに続き、右から左の段に置いた原子だけが持つ（キャレットが原子のどちらの端に立つかを決める）。どれも左から右なら印は無い。 */
    @Test
    void anAtomKeepsTheDirectionItWasPlacedIn() {
        String atom = "<span style='display:inline-block;width:30px;height:10px'></span>";
        LineFragment l = frag(view("<div id=p>ab " + atom + " " + A + atom + B + " cd</div>").frame(), "p").lines[0];
        int first = l.pieces().length;
        assertEquals(2, l.atoms().length);
        assertTrue(l.atoms()[0].x() < l.atoms()[1].x());
        assertFalse(l.rtl(first), "ラテン文字の間の原子");
        assertTrue(l.rtl(first + 1), "ヘブライ文字の間の原子");
        assertNull(frag(view("<div id=p>ab " + atom + " cd</div>").frame(), "p").lines[0].marks());
        LineFragment alone = frag(view("<div id=p dir=rtl>" + atom + "</div>").frame(), "p").lines[0];
        assertEquals(0, alone.pieces().length);
        assertTrue(alone.rtl(0), "文字の無い行の原子");
    }

    /** 右から左の段落の字下げは行の右（始め）に付く（前の版は左に付いた）。 */
    @Test
    void textIndentOfAnRtlParagraphIsOnTheRight() {
        LayoutFragment p = frag(view("<div id=p dir=rtl style='width:200px;text-indent:40px'>" + A + B + "</div>").frame(), "p");
        LineFragment l = p.lines[0];
        LinePiece last = l.pieces()[l.pieces().length - 1];
        assertEquals(200 - 40, l.x() + last.x() + last.width(), 0.05f, "右の端から字下げの分だけ内側");
    }

    /** 左から右の文字だけの右から左の段落でも、字下げは右に付く（段は全て 2 で並べ替えはしない）。 */
    @Test
    void textIndentOfAnRtlParagraphOfLatinTextIsOnTheRight() {
        LayoutFragment p = frag(view("<div id=p dir=rtl style='width:200px;text-indent:40px'>abc</div>").frame(), "p");
        LineFragment l = p.lines[0];
        LinePiece last = l.pieces()[l.pieces().length - 1];
        assertEquals(200 - 40, l.x() + last.x() + last.width(), 0.05f);
        assertEquals("abc", visual(l));
    }

    /** インライン要素の上書き（{@code unicode-bidi: bidi-override}）は中の左から右の文字も逆に並べる。 */
    @Test
    void inlineOverrideReversesLatinText() {
        LayoutFragment p = frag(view("<div id=p>x<span style='direction:rtl;unicode-bidi:bidi-override'>abc</span>y</div>").frame(), "p");
        assertEquals("xcbay", visual(p.lines[0]));
    }

    /** ブロックの上書きは内容全体（複数の要素）を包む匿名のインラインに効く。 */
    @Test
    void blockOverrideCoversAllElements() {
        LayoutFragment p = frag(view("<div id=p style='direction:rtl;unicode-bidi:bidi-override'>ab<b>cd</b></div>").frame(), "p");
        assertEquals("dcba", visual(p.lines[0]));
    }

    /**
     * 上書きは保った改行と {@code <br>} の後ろの段落にも効く（CSS の要素の {@code unicode-bidi} は内容の全体に効く。UAX #9 は段落の終わりで
     * 書式文字を切るので、区切りの前で閉じて後ろで開き直す。BX-345 ⑬。以前は 2 段落目が論理の順のまま並んだ）。
     */
    @Test
    void overrideContinuesAfterAParagraphSeparator() {
        LayoutFragment p = frag(view("<div id=p style='direction:rtl;unicode-bidi:bidi-override;white-space:pre'>ab cd\nef gh</div>").frame(), "p");
        assertEquals("dc ba", visual(p.lines[0]));
        assertEquals("hg fe", visual(p.lines[1]));
        LayoutFragment q = frag(view("<div id=p>x<span style='direction:rtl;unicode-bidi:bidi-override'>ab<br>cd</span></div>").frame(), "p");
        assertEquals("xba", visual(q.lines[0]));
        assertEquals("dc", visual(q.lines[1]), "インライン要素の上書きも <br> の後ろで続く");
    }

    /** 分離（{@code isolate}）した要素の中は周りの文字の向きに影響しない。 */
    @Test
    void isolatedElementKeepsItsOwnOrder() {
        LayoutFragment p = frag(view("<div id=p>" + A + " <span style='unicode-bidi:isolate'>ab</span> " + B + "</div>").frame(), "p");
        // 分離した箱は並びの外からは中立の 1 字に見え、右から左の字に挟まれて右から左の並びに入る（UAX #9 の N1。Chrome も ב ab א）。中の順はそのまま
        assertEquals(B + "ab" + A, visual(p.lines[0]).replace(" ", ""));
    }

    /**
     * 右から左の箱を折り返すと、1 行目の分は開始端（右の縁）、2 行目の分は終了端（左の縁）を持つ（CSS Writing Modes 3 §2.4.2。前の版は
     * 1 行目に左の縁を付けた）。
     */
    @Test
    void wrappedRtlBoxGetsItsStartEdgeOnTheRight() {
        LayoutFragment r = view("<div dir=rtl style='width:120px'><span id=s style='padding:0 7px;border:solid 3px'>" + A + A + A + " "
                + B + B + B + " " + G + G + G + " " + D + D + D + "</span></div>").frame();
        List<float[]> s = SpikeView.spans(r, "s");
        assertTrue(s.size() >= 2, "折り返す: " + s.size());
        assertEquals(0, s.get(0)[4], "1 行目は左の縁を持たない");
        assertEquals(1, s.get(0)[5], "1 行目は右の縁（開始端）を持つ");
        assertEquals(1, s.get(s.size() - 1)[4], "最後の行は左の縁（終了端）を持つ");
        assertEquals(0, s.get(s.size() - 1)[5]);
    }

    /** 中身の無い要素は段落の中で位置を持ち、右から左の語を割らない（bidi-span-001）。 */
    @Test
    void emptyElementDoesNotBreakTheRtlRun() {
        LayoutFragment p = frag(view("<div id=p>" + A + "<span></span>" + B + G + "</div>").frame(), "p");
        assertEquals(G + B + A, visual(p.lines[0]));
    }

    /** 左から右の文字だけの段落は段を求めない（並べ替えの費用 0）。 */
    @Test
    void latinOnlyParagraphHasNoBidi() {
        SpikeView v = view("<div id=p>abc <b>def</b></div>");
        LayoutFragment p = frag(v.frame(), "p");
        assertNull(InlineBidi.of(InlineItemsBuilder.build(p.box.flow.toList(), p.box.style.facts.whiteSpace), p.box.style));
        assertNull(p.lines[0].marks(), "右から左の片の無い行は印を持たない");
    }

    /** 両端揃えは右から左の片の語を右から置く（論理の順の最初の語が右の端）。 */
    @Test
    void justifiedRtlLineKeepsWordOrder() {
        LayoutFragment p = frag(view("<div id=p dir=rtl style='width:300px;text-align:justify;text-align-last:justify'>" + A + A + " " + B + B
                + " " + G + G + "</div>").frame(), "p");
        LineFragment l = p.lines[0];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < l.pieces().length; i++) sb.append(l.visual(i, l.pieces()[i].string()).trim()).append('|');
        assertEquals(G + G + "|" + B + B + "|" + A + A + "|", sb.toString());
        LinePiece last = l.pieces()[l.pieces().length - 1];
        assertEquals(300, l.x() + last.x() + last.width(), 0.5f, "右の端まで揃える");
    }

    /** 描画は片の文字を描く順の文字列で受け取る（右から左の片は逆順。描画の側はもう並べ替えない）。同じ節の続く片は 1 つの命令。 */
    @Test
    void paintReceivesTheVisualString() {
        SpikeView v = view("<div>(" + A + B + ")</div>");
        LayoutFragment root = v.frame();
        DisplayScene scene = new SceneEmitter(v.layout.session()).emit(root, v.boxRoot(), v.vw, v.vh, null);
        List<String> texts = new ArrayList<>();
        runs(TestBoxes.root(scene), texts);
        // 段落は左から右・括弧は中立で外側の左から右の文脈に属するので、括弧の中の 2 字だけが逆に並ぶ。同じ節の片（段の変わる所で割れた
        // 3 つ）は視覚の順で隙間なく続くので 1 つの命令にまとまる（項目の原点を画素に丸めても字の位置がずれない）
        assertEquals(List.of("(" + B + A + ")"), texts);
    }

    private static void runs(TestBoxes.Box b, List<String> out) {
        for (SceneRun r : b.runs()) if (r.isText() && !r.text().isBlank()) out.add(r.text());
        for (TestBoxes.Box c : b.paintChildren()) runs(c, out);
    }
}
