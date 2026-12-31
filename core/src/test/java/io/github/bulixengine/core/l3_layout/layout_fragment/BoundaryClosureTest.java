package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-326 ①③: 論理と物理の境界の封鎖で直した欠陥の回帰。
 * <ul>
 *   <li>縦書きの {@code border-collapse: collapse} の表は、隣り合う枠線を表の論理の辺（ブロックの始め = 縦書き rl の物理の右）で重ねる。
 *       物理の辺を論理の辺として読んでいた間は、表の右の枠線が行の始めの辺（上）の枠線として扱われた。</li>
 *   <li>{@code overflow} の判定は {@code contain: paint} と「片方だけ visible」の読み替えを済ませた算出値を使う。</li>
 *   <li>同じ要素の {@code ::before}・{@code ::after} の箱を前の断片の照合で取り違えない（flex・グリッド・段組。増分と作り直しの一致）。</li>
 * </ul>
 */
class BoundaryClosureTest {
    private static final float EPS = 0.02f;

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    // ---- ① 縦書きの border-collapse

    private static final String COLLAPSE = "<table id=t style='writing-mode:vertical-rl;border-collapse:collapse;%s'>"
            + "<tr><td id=c style='padding:0;width:20px;height:30px;border:0 solid red'></td></tr></table>";

    /**
     * 縦書き rl の表の右の枠線 20px は論理のブロックの始めの辺。セルに枠線が無ければ表の外周は 20px で、表が半分の 10px を持つ。
     * セルの幅（行の高さ）20 に外周 20（表とセルが 10 ずつ）が足されて 40、高さ（行の長さ）は 30 のまま。
     */
    @Test
    void verticalCollapsedTableTakesItsBlockStartBorderFromThePhysicalRight() {
        LayoutFragment r = root(COLLAPSE.formatted("border-right:20px solid black"));
        float[] t = at(r, "t");
        assertEquals(40, t[2], EPS, "幅 = セル 20 + 右の外周 20");
        assertEquals(30, t[3], EPS, "行の長さは枠線の影響を受けない");
    }

    /** 論理の辺で重ねるので、物理の上の枠線 20px はブロックの始めでなく行の始め。右の枠線のとは寸法の向きが入れ替わる。 */
    @Test
    void verticalCollapsedTableTakesItsInlineStartBorderFromThePhysicalTop() {
        float[] right = at(root(COLLAPSE.formatted("border-right:20px solid black")), "t");
        float[] top = at(root(COLLAPSE.formatted("border-top:20px solid black")), "t");
        // 右の枠線はブロックの軸（物理の幅）を、上の枠線は行の軸（物理の高さ）を広げる
        assertEquals(right[2] - top[2], top[3] - right[3], EPS);
        org.junit.jupiter.api.Assertions.assertTrue(right[2] > top[2], "右の枠線は幅を広げる");
        org.junit.jupiter.api.Assertions.assertTrue(top[3] > right[3], "上の枠線は高さを広げる");
    }

    /** 横書きは変わらない: 上の枠線がブロックの始め（高さを広げる）。 */
    @Test
    void horizontalCollapsedTableIsUnchanged() {
        String h = "<table id=t style='border-collapse:collapse;border-top:20px solid black'>"
                + "<tr><td style='padding:0;width:20px;height:30px;border:0 solid red'></td></tr></table>";
        float[] t = at(root(h), "t");
        assertEquals(20, t[2], EPS);
        assertEquals(50, t[3], EPS, "セルの高さ 30 + 上の外周 20（表とセルが 10 ずつ）");
    }

    // ---- ① overflow は正規化した算出値

    /**
     * {@code contain: paint} の箱は独立した整形コンテキスト（中身を切る）。子の margin は箱の外へ出ない（相殺しない）。
     * 以前は生の {@code overflow: visible} を読んで、親と子の上の余白が相殺していた。
     */
    @Test
    void paintContainmentEstablishesABlockFormattingContext() {
        LayoutFragment r = root("<div id=p style='contain:paint'><div id=c style='margin-top:30px;height:10px'></div></div>");
        assertEquals(0, at(r, "p")[1], EPS);
        assertEquals(30, at(r, "c")[1], EPS, "子の余白は親の中に残る");
        assertEquals(40, at(r, "p")[3], EPS);
    }

    /** {@code overflow-x: hidden} だけを指定した箱（overflow-y は visible から auto へ読み替わる）も独立した整形コンテキスト。 */
    @Test
    void oneAxisOverflowMakesAnIndependentFormattingContext() {
        LayoutFragment r = root("<div id=p style='overflow-x:hidden'><div id=c style='margin-top:30px;height:10px'></div></div>");
        assertEquals(30, at(r, "c")[1], EPS);
        assertEquals(40, at(r, "p")[3], EPS);
    }

    private static final String BASELINE = "<style>.b{display:inline-block;height:5px;width:50px;font-size:100px;%s}</style>"
            + "<div><div id=e class=b></div><div id=a class=b>a</div></div>";

    /**
     * 切り抜くだけの inline-block（{@code contain: paint}・{@code overflow: clip}）は中の行のベースラインで並ぶ（WPT
     * {@code contain-paint-baseline-001}。BX-326 ① で overflow の算出値へ移したとき、{@code contain: paint} の {@code clip} の読み替えで
     * 余白の箱の下の端の合成に落ちた）。スクロールコンテナだけが合成する。
     */
    @Test
    void clipOnlyInlineBlocksKeepTheirLineBaseline() {
        for (String decl : new String[]{"contain:paint", "overflow:clip", ""}) {
            LayoutFragment r = root(String.format(BASELINE, decl));
            float empty = at(r, "e")[1], text = at(r, "a")[1];
            org.junit.jupiter.api.Assertions.assertTrue(text < empty - 20, decl + ": 行のある箱は行のベースラインで並ぶ（" + text + " / " + empty + "）");
        }
        LayoutFragment r = root(String.format(BASELINE, "overflow:hidden"));
        assertEquals(at(r, "e")[1], at(r, "a")[1], EPS, "スクロールコンテナは余白の箱の下の端で並ぶ");
    }

    // ---- ③ 擬似要素の取り違え（増分と作り直しの一致）

    private static final String PSEUDO_FLEX = "<style>.f{display:flex;width:300px}.f::before{content:'';width:30px;height:10px;background:#ccc}"
            + ".f::after{content:'';width:70px;height:10px;background:#999}.f.w::after{width:110px}.f.w::before{width:50px}"
            + ".g{display:grid;grid-template-columns:40px 40px 40px;width:300px}.g::before{content:'';height:10px}"
            + ".g::after{content:'';height:20px}.g.w::after{height:35px}"
            + ".m{columns:2;width:300px}.m::before{content:'x';display:block}.m::after{content:'y';display:block}</style>";

    private static void assertIncrementalMatchesScratch(String body, String id, String attr, String value) {
        SpikeView v = new SpikeView("<html><head>" + PSEUDO_FLEX + "</head><body style='margin:0'>" + body + "</body></html>", 800, 600);
        v.frame();
        ((HtmlElement) v.byId(id)).setAttribute(attr, value);
        List<String> inc = SpikeView.dump(v.frame());
        assertEquals(SpikeView.dump(v.scratch()), inc, "増分の結果が作り直しと一致する（" + id + " " + attr + "=" + value + "）");
    }

    @Test
    void flexContainerPseudoBoxesAreNotConfusedWithEachOther() {
        assertIncrementalMatchesScratch("<div id=a class=f><i id=k style='width:20px;height:10px'></i></div>", "a", "class", "f w");
    }

    @Test
    void gridContainerPseudoBoxesAreNotConfusedWithEachOther() {
        assertIncrementalMatchesScratch("<div id=a class=g><i style='height:5px'></i><i style='height:5px'></i></div>", "a", "class", "g w");
    }

    @Test
    void multicolPseudoBoxesAreNotConfusedWithEachOther() {
        assertIncrementalMatchesScratch("<div id=a class=m><p style='margin:0'>one</p><p style='margin:0'>two</p></div>", "a", "style", "color:red");
    }

    /** 前の断片の照合が擬似要素を取り違えると、::after が ::before の古い断片（幅 30）を使い回して 110 にならない。 */
    @Test
    void afterBoxFollowsItsOwnWidthAfterAnIncrementalChange() {
        SpikeView v = new SpikeView("<html><head>" + PSEUDO_FLEX + "</head><body style='margin:0'><div id=a class=f></div></body></html>", 800, 600);
        LayoutFragment first = v.frame();
        assertNotNull(first);
        ((HtmlElement) v.byId("a")).setAttribute("class", "f w");
        List<String> inc = SpikeView.dump(v.frame());
        assertEquals(SpikeView.dump(v.scratch()), inc);
    }
}
