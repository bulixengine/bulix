package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import io.github.bulixengine.core.l3_layout.table_layout.ScrollableOverflow;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-308 ④: ベースラインの組（{@link Baselines}）。断片は最初と最後のベースラインとその種類を持ち、持たないことが合成の印で、揃える側が
 * 自分の文脈の縁から合成する（直交する書字方向の根も）。行の片は文字の並びの位置を記録し、描画とはみ出しの計算はそれを読むだけ。
 * 期待値は固定の大きさの箱から手で求めた数。直交する箱の合成と最初の行の書式のはみ出しは、組の前の版で落ちる（前の版は直交する根の
 * ベースラインを枠線の箱の下の端に決め打ちし、はみ出しの計算は最初の行の書式を見ずに節の書式で式を写していた）。
 */
class BaselineSetTest {
    private static final float EPS = 0.02f;

    private static SpikeView view(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600);
    }

    private static LayoutFragment frag(LayoutFragment root, String id) {
        LayoutFragment f = InlineTextTest.frag(root, id);
        assertNotNull(f, id);
        return f;
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    /** 2 行の inline-block: 最初のベースラインは 1 行目、最後は 2 行目（行の高さ 20 だけ下）。横書きの組はアルファベット。 */
    @Test
    void fragmentCarriesItsFirstAndLastBaselines() {
        LayoutFragment r = view("<div id=b style='display:inline-block;font:16px/20px monospace'>a<br>b</div>").frame();
        LayoutFragment b = frag(r, "b");
        assertEquals(20, b.lastBaseline - b.firstBaseline, EPS);
        assertTrue(b.firstBaseline > 0 && b.firstBaseline < 20, "1 行目のベースライン: " + b.firstBaseline);
        assertEquals(0, b.baselineKinds, "横書きの行はアルファベットのベースライン");
    }

    /**
     * 最後のベースラインを子の流れから求めるとき、ブロック水準のスクロールコンテナの子は中身の行に依らず下の margin の縁（Blink・Gecko と
     * 同じ。BX-345 ⑮。以前は中の最後の行を読んだ。WPT CSS2/linebox の baseline-block-with-overflow-001）。最初の組は中の行のまま。
     */
    @Test
    void aScrollContainerChildGivesItsBottomMarginEdgeAsTheLastBaseline() {
        String inner = "width:30px;height:30px;overflow:hidden;font:16px/20px monospace";
        LayoutFragment r = view("<div id=a style='display:inline-block'><div style='" + inner + "'>x</div></div>"
                + "<div id=b style='display:inline-block'><div style='" + inner + ";margin-bottom:10px'></div></div>"
                + "<div id=c style='display:inline-block'><div style='" + inner.replace("hidden", "clip") + "'>x</div></div>").frame();
        LayoutFragment a = frag(r, "a"), b = frag(r, "b"), c = frag(r, "c");
        assertEquals(30, a.lastBaseline, EPS);
        assertTrue(a.firstBaseline < 20, "最初の組は中の行: " + a.firstBaseline);
        assertEquals(40, b.lastBaseline, EPS, "行の無い子も下の margin の縁");
        assertTrue(c.lastBaseline < 20, "overflow: clip はスクロールコンテナでないので中の行: " + c.lastBaseline);
        LayoutFragment d = frag(view("<div id=d style='display:inline-block;font:16px/20px monospace'>x<div style='writing-mode:vertical-rl;"
                + "overflow:hidden'>v</div></div>").frame(), "d");
        assertTrue(d.lastBaseline < 20, "直交する子は飛ぶ（前の行のまま）: " + d.lastBaseline);
    }

    /** 縦書き（正立）の行で組んだ断片の組は中央のベースライン（CSS Writing Modes 4 §4.2）。 */
    @Test
    void verticalUprightLinesGiveACentralSet() {
        LayoutFragment r = view("<div style='writing-mode:vertical-rl'><div id=b style='display:inline-block;font:16px/20px monospace'>あ<br>い</div></div>").frame();
        LayoutFragment b = InlineTextTest.frag(r, "b");
        assertNotNull(b);
        assertEquals(Baselines.FIRST_CENTRAL | Baselines.LAST_CENTRAL, b.baselineKinds);
        assertEquals(20, b.lastBaseline - b.firstBaseline, EPS);
    }

    /** 直交する書字方向の根（外の断片）は組を持たない（CSS Box Alignment 3 §9.1）。前の版は枠線の箱の下の端を決め打ちした。 */
    @Test
    void orthogonalRootHasNoBaselineSet() {
        LayoutFragment r = view("<div style='font:16px/20px monospace'><div id=o style='display:inline-block;writing-mode:vertical-rl;"
                + "width:30px;height:40px'>x</div></div>").frame();
        LayoutFragment o = frag(r, "o");
        assertTrue(o.isOuter(), "外の断片");
        assertTrue(Float.isNaN(o.firstBaseline) && Float.isNaN(o.lastBaseline), "組を持たない: " + o.firstBaseline + " / " + o.lastBaseline);
    }

    /**
     * 行の中の直交する原子は余白の箱の下の端で合成する（CSS Inline 3 §4.1.3。中の無い inline-block と同じ縁）。高さ 30・下の余白 10 の
     * 直交する原子と高さ 50 の空の inline-block は、余白の箱の下の端が揃う: 上端の差は 50 − 40 = 10（前の版は枠線の箱の下の端で 20）。
     */
    @Test
    void orthogonalAtomSynthesizesFromItsMarginBox() {
        LayoutFragment r = view("<div style='font:16px/20px monospace'>"
                + "<span id=e style='display:inline-block;width:10px;height:50px'></span>"
                + "<span id=o style='display:inline-block;writing-mode:vertical-rl;width:10px;height:30px;margin-bottom:10px'></span></div>").frame();
        assertEquals(10, at(r, "o")[1] - at(r, "e")[1], EPS);
    }

    /**
     * 縦書き（中央のベースライン）の flex 容器で、ベースラインに揃える直交する項目は枠線の箱の真ん中で合成する（CSS Box Alignment 3 §9.1）。
     * 項目のブロックの寸法（物理の幅）40 と 80: 真ん中は 20 と 40 なので、細い項目はブロックの始め（右の辺）から 20 下がる
     * （右の辺 200 − 20 − 40 = 140）。前の版は下の端（左の辺）で揃え、40 下がって 120 だった。
     */
    @Test
    void orthogonalFlexItemSynthesizesTheCentralBaselineInAVerticalContainer() {
        LayoutFragment r = view("<div style='writing-mode:vertical-rl;display:flex;align-items:baseline;width:200px;height:100px'>"
                + "<div id=a style='writing-mode:horizontal-tb;width:40px;height:20px'></div>"
                + "<div id=b style='writing-mode:horizontal-tb;width:80px;height:20px'></div></div>").frame();
        assertEquals(120, at(r, "b")[0], EPS);
        assertEquals(140, at(r, "a")[0], EPS);
    }

    /**
     * 描画は行の片の記録（並びの高さ・字を描くベースライン）を読む: 文字の命令の高さとベースラインは片の値そのもの（{@code vertical-align}・
     * 字の大きさ・最初の行の書式が混ざっても）。
     */
    @Test
    void paintReadsTheRecordedRunPositions() {
        SpikeView v = view("<style>#p::first-line{font-size:30px}</style><div id=p style='width:300px;font:16px/22px monospace'>"
                + "first <span style='vertical-align:super;font-size:10px'>sup</span> <span style='vertical-align:top'>top</span> "
                + "<span style='vertical-align:bottom;font-size:24px'>bot</span> and a long tail that wraps onto the second line of the box</div>");
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        LayoutFragment root = v.frame();
        DisplayScene scene = emitter.emit(root, v.boxRoot, v.vw, v.vh, null);
        List<String> want = new ArrayList<>(), got = new ArrayList<>();
        pieces(root, want);
        runs(TestBoxes.root(scene), got);
        assertTrue(want.size() >= 6, "片が少ない: " + want);
        want.sort(null);
        got.sort(null);
        assertEquals(want, got);
    }

    /**
     * はみ出しの計算は行の片の記録（並びの上端・字を描くベースライン・字の下）を読む: 行の高さ 10 の最初の行を 60px の字で書くと、字の下
     * （ベースライン + 60px の descent）が行の箱の下を越え、到達範囲が箱の高さより大きくなる。前の版は節の書式（10px）で式を写し、最初の行の
     * 大きな字のはみ出しを数えなかった。
     */
    @Test
    void overflowReadsTheFirstLineRun() {
        SpikeView v = view("<style>#s::first-line{font-size:60px}</style>"
                + "<div id=s style='overflow:hidden;width:300px;font:10px/10px monospace'>x</div>");
        LayoutFragment s = frag(v.frame(), "s");
        ScrollableOverflow.Reach r = ScrollableOverflow.of(s, new IdentityHashMap<>(), v.layout.session());
        assertTrue(r.scrollH() - s.height > 5, String.format(Locale.ROOT, "到達範囲 %.2f・箱の高さ %.2f", r.scrollH(), s.height));
    }

    private static void pieces(LayoutFragment f, List<String> out) {
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (LinePiece p : l.pieces()) {
                    if (!p.string().isBlank()) out.add(String.format(Locale.ROOT, "%s|%.3f|%.3f", p.string().trim(), p.height(), p.base()));
                }
                for (PlacedFragment a : l.atoms()) pieces(a.frag(), out);
            }
        }
        if (f.flow != null) f.flow.forEach((child, x, y) -> pieces(child, out));
    }

    private static void runs(TestBoxes.Box b, List<String> out) {
        for (SceneRun r : b.runs()) {
            if (r.isText() && !r.text().isBlank()) out.add(String.format(Locale.ROOT, "%s|%.3f|%.3f", r.text().trim(), r.h(), r.baseline()));
        }
        for (TestBoxes.Box c : b.paintChildren()) runs(c, out);
    }
}
