package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-307B: 縦書きの残り。行の主なベースライン（縦書きは中央）、直交する根を通る % の寄与、書字方向の違うサブグリッドの軸の共有と線の名前
 * （{@code repeat()} の展開・見つからない名前の暗黙の線・containment）、グリッドの項目の % の高さ（行を決める間は auto）、包含ブロックの
 * 論理の枠でのアンカー位置指定。期待値は物理の座標（{@link SpikeView#find}）で、手で求めた数（WPT の同じ形の試験に合わせた）。
 */
class VerticalRemainderTest {
    private static final float EPS = 0.02f;

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    // ---- 行の主なベースライン

    /**
     * 縦書きの行の主なベースラインは中央（CSS Inline 3 §4.2.1）。中身の無い inline-block のベースラインは余白の箱の真ん中で合成し、
     * 太さの違う 2 つの原子は真ん中で揃う（ブロックの寸法 100 と 40 → 細い方は 30 だけ内側）。アルファベットなら下の端（vertical-rl の
     * 左）で揃い 0 になる。
     */
    @Test
    void atomsInAVerticalLineAlignOnTheCentralBaseline() {
        LayoutFragment r = root("<div id=d style='writing-mode:vertical-rl;line-height:0'>"
                + "<span id=a style='display:inline-block;width:100px;height:50px'></span>"
                + "<span id=b style='display:inline-block;width:40px;height:50px'></span></div>");
        assertEquals(100, at(r, "d")[2], EPS);
        assertArrayEquals(new float[]{0, 0, 100, 50}, at(r, "a"), EPS);
        assertArrayEquals(new float[]{30, 50, 40, 50}, at(r, "b"), EPS);
    }

    /** flex の容器も、ベースラインを持たない項目からは中央のベースラインを真ん中で合成する（synthesize-vrl-baseline）。 */
    @Test
    void flexContainersSynthesizeACentralBaselineInVerticalLines() {
        LayoutFragment r = root("<div id=d style='writing-mode:vertical-rl;line-height:0'>"
                + "<span style='display:inline-block;width:100px;height:50px'></span>"
                + "<span id=f style='display:inline-flex'><div style='width:40px;height:50px'></div></span></div>");
        assertEquals(100, at(r, "d")[2], EPS);
        assertEquals(30, at(r, "f")[0], EPS);
    }

    /** 字の大きさの混ざる縦書きの行では、インラインの箱の em の箱の真ん中が揃う（central-baseline-alignment）。 */
    @Test
    void mixedFontSizesShareTheCentreOfTheirEmBoxes() {
        LayoutFragment r = root("<div style='writing-mode:vertical-rl;font-size:20px;line-height:1;text-orientation:upright'>"
                + "<span id=big style='display:inline-block;font-size:60px;line-height:1'>B</span>"
                + "<span id=small style='display:inline-block;font-size:20px;line-height:1'>s</span></div>");
        float[] big = at(r, "big"), small = at(r, "small");
        assertEquals(big[0] + big[2] / 2, small[0] + small[2] / 2, 0.6f, "真ん中が揃う（大きい字 " + big[2] + "・小さい字 " + small[2] + "）");
    }

    // ---- 直交する根を通る % の寄与

    /**
     * 横書きの包含ブロック（200×100）の中の絶対位置の vertical-rl の箱（幅 50%）の内在サイズで、子の置換要素の % の幅は確定した包含
     * ブロックの高さ 100 が基準（abs-pos-with-replaced-child）。旧経路は内在サイズへの寄与で % を 0 にして、箱を 0×0 にしていた。
     */
    @Test
    void percentSizedReplacedChildContributesThroughAnOrthogonalRoot() {
        LayoutFragment r = root("<div style='position:relative;width:200px;height:100px'>"
                + "<div id=v style='position:absolute;writing-mode:vertical-rl;width:50%'>"
                + "<canvas id=c width=1 height=1 style='display:block;width:100%'></canvas></div></div>");
        assertArrayEquals(new float[]{0, 0, 100, 100}, at(r, "v"), EPS);
        assertArrayEquals(new float[]{0, 0, 100, 100}, at(r, "c"), EPS);
    }

    // ---- サブグリッド

    /**
     * 横書きのグリッドの中の vertical-rl のサブグリッドの行は、親の列を共有する（CSS Grid 2 §9.1）。vertical-rl のブロックの向きは
     * 右から左なので、サブグリッドの 1 行目は親の最後の列（右端の 40px）。
     */
    @Test
    void orthogonalSubgridRowsShareTheParentColumnsReversed() {
        LayoutFragment r = root("<div style='display:grid;grid-template-columns:10px 20px 30px 40px'>"
                + "<div style='display:grid;grid-column:1/span 4;writing-mode:vertical-rl;grid-template-rows:subgrid'>"
                + "<div id=i style='grid-row:1;height:10px'></div></div></div>");
        float[] i = at(r, "i");
        assertEquals(60, i[0], EPS);
        assertEquals(40, i[2], EPS);
    }

    /**
     * 親の auto の列は、それを行として共有する直交するサブグリッドの子のブロックの寸法（物理の幅）で決まる（子は自分の書字方向で測って寄与を
     * 親へ回す。{@link GridSubgrid#addProxies}）。サブグリッドの 1 行目（幅 30）は親の 2 列目、2 行目（幅 50）は 1 列目。
     */
    @Test
    void orthogonalSubgridItemsContributeToTheSharedParentColumns() {
        LayoutFragment r = root("<div style='display:grid;justify-content:start;grid-template-columns:auto auto'>"
                + "<div style='display:grid;grid-column:1/span 2;writing-mode:vertical-rl;grid-template-rows:subgrid'>"
                + "<div id=a style='grid-row:1;width:30px;height:10px'></div><div id=b style='grid-row:2;width:50px;height:10px'></div></div></div>");
        assertArrayEquals(new float[]{50, 0, 30, 10}, at(r, "a"), EPS);
        assertArrayEquals(new float[]{0, 0, 50, 10}, at(r, "b"), EPS);
    }

    /** サブグリッドの線の名前の並びの {@code repeat()} を展開する（auto-fill は残りの線に入るだけ。CSS Grid 2 §7.2.3.1）。 */
    @Test
    void subgridLineNameListsExpandRepeat() {
        assertEquals(List.of(List.of("a"), List.of("b"), List.of("b"), List.of("b"), List.of("c")),
                GridSubgrid.lineNames(io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList.parse("subgrid [a] repeat(auto-fill, [b]) [c]").entries(), 5));
        assertEquals(List.of(List.of("x"), List.of("y"), List.of("x"), List.of("y"), List.of("z")),
                GridSubgrid.lineNames(io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList.parse("subgrid repeat(2, [x] [y]) [z]").entries(), 5));
        assertEquals(List.of(List.of(), List.of(), List.of(), List.of(), List.of(), List.of("x")),
                GridSubgrid.lineNames(io.github.bulixengine.core.l2_document.css.property_values.grid_template.GridTrackList.parse("subgrid [] [] repeat(auto-fill,[x]) [] [] [] [x]").entries(), 5), "名前が線より多ければ auto-fill は 0 回");
    }

    /**
     * 見つからない名前の線は、明示的なグリッドの後ろの暗黙の線が全てその名前を持つとみなす（CSS Grid 1 §8.3.1）。2 列の明示的なグリッド
     * （線は 3 本）で {@code grid-column: foo} の始点も終点も最初の暗黙の線＝4 本目で、またぐ数 1 の 2 つ目の暗黙の列（x = 50 + 50 + 30）。
     * 旧経路は auto として 1 列目へ自動配置していた。
     */
    @Test
    void unknownLineNamesResolveToImplicitLines() {
        LayoutFragment r = root("<div style='display:grid;grid-template-columns:50px 50px;grid-auto-columns:30px'>"
                + "<div id=i style='grid-column:foo;height:10px'></div></div>");
        assertArrayEquals(new float[]{130, 0, 30, 10}, at(r, "i"), EPS);
    }

    /** layout / paint containment の箱はサブグリッドにならない（独立した整形コンテキスト。contain-subgrid-001）。 */
    @Test
    void containedSubgridIsAnIndependentGrid() {
        String grid = "<div style='display:grid;grid-template-columns:100px 200px'><div style='display:grid;grid-column:1/3;"
                + "grid-template-columns:subgrid;contain:%s'><div id=i style='height:10px'></div><div style='height:10px'></div></div></div>";
        assertEquals(100, at(root(grid.formatted("none")), "i")[2], EPS);
        assertEquals(300, at(root(grid.formatted("layout")), "i")[2], EPS);
        assertEquals(300, at(root(grid.formatted("paint")), "i")[2], EPS);
    }

    /**
     * グリッドの項目の % の高さの基準は領域の高さで、行を決める間は不定なので auto として寄与する（CSS Grid 1 §6.5）。暗黙の 2 行は
     * 確定した高さ 40 を等分し、項目は 20。旧経路はグリッドの高さを基準に 40 として行を押し広げていた。
     */
    @Test
    void percentHeightGridItemsDoNotContributeTheirPercentage() {
        LayoutFragment r = root("<div style='display:grid;width:40px;height:40px'>"
                + "<div id=i style='grid-row:2;grid-column:2;width:100%;height:100%'></div></div>");
        assertArrayEquals(new float[]{20, 20, 20, 20}, at(r, "i"), EPS);
    }

    // ---- アンカー位置指定

    private static final String VRL_CB = "<div style='writing-mode:vertical-rl;position:relative;width:200px;height:200px'>"
            + "<div style='anchor-name:--a;width:50px;height:50px'></div>";

    /**
     * 縦書きの包含ブロックでも inset の {@code anchor()} は物理の辺どおり: アンカー（vertical-rl の最初のブロックなので右上の
     * {@code (150, 0)}）の左の辺に右の辺、下の辺に上の辺を合わせる。
     */
    @Test
    void anchorInsetsInAVerticalContainingBlockUsePhysicalSides() {
        LayoutFragment r = root(VRL_CB + "<div id=t style='position:absolute;position-anchor:--a;right:anchor(left);top:anchor(bottom);"
                + "width:20px;height:20px'></div></div>");
        assertArrayEquals(new float[]{130, 50, 20, 20}, at(r, "t"), EPS);
    }

    /** {@code position-area} の物理の語も縦書きの包含ブロックで物理の向き（{@code left center} はアンカーの左で縦の真ん中）。 */
    @Test
    void positionAreaInAVerticalContainingBlockUsesPhysicalKeywords() {
        LayoutFragment r = root(VRL_CB + "<div id=t style='position:absolute;position-anchor:--a;position-area:left center;"
                + "width:20px;height:20px'></div></div>");
        assertArrayEquals(new float[]{130, 15, 20, 20}, at(r, "t"), EPS);
    }

    /**
     * {@code flip-block} は包含ブロックのブロックの軸（vertical-rl では物理の横）で裏返す: アンカーの右へ置くと包含ブロックからはみ出すので、
     * 左へ置き直す。旧経路は物理の上下を裏返し、はみ出したままだった。
     */
    @Test
    void flipBlockFlipsAlongTheBlockAxisOfAVerticalContainingBlock() {
        LayoutFragment r = root(VRL_CB + "<div id=t style='position:absolute;position-anchor:--a;left:anchor(right);top:anchor(top);"
                + "position-try-fallbacks:flip-block;width:20px;height:20px'></div></div>");
        assertArrayEquals(new float[]{130, 0, 20, 20}, at(r, "t"), EPS);
    }
}
