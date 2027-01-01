package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-307: 書字方向の根（{@code OrthogonalFlow}）の大きさと受け渡し。% の余白・パディングの基準、内在サイズへの寄与での % の扱い、親の流れの外へ
 * 出る位置指定の箱の書字方向と静的位置、ブロックのベースラインで直交する根を飛ばすこと、flex の項目の auto の余白の論理の辺、伸ばす直交の
 * 項目の行の長さ。期待値は物理の座標（{@link SpikeView#find}）で、手で求めた数（WPT の css-writing-modes・css-flexbox の同じ形の試験に合わせた）。
 */
class OrthogonalSizingTest {
    private static final float EPS = 0.02f;

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    /**
     * 直交する根の % の余白は包含ブロックの（親の書字方向の）インラインの寸法＝幅 500 が基準で 50、行の長さは容器の高さ 200 から上下の
     * 余白を引いた 100（sizing-orthogonal-percentage-margin-001）。旧経路は根の使える寸法（200）を基準にしていた。
     */
    @Test
    void percentMarginsOfAnOrthogonalRootResolveAgainstTheParentsInlineSize() {
        String atoms = "<span style='display:inline-block;width:5px;height:40px'></span> ".repeat(6);
        LayoutFragment r = root("<div style='width:500px;height:200px'><div id=e style='writing-mode:vertical-lr;margin:10%'>" + atoms + "</div></div>");
        float[] e = at(r, "e");
        assertEquals(50, e[0], EPS);
        assertEquals(50, e[1], EPS);
        assertEquals(100, e[3], EPS);
    }

    /**
     * 縮小して合わせる float の中の直交する根の % のパディングは、内在サイズへの寄与では 0（CSS Sizing 3 §5.2.1）。float の幅は 0 になり、
     * 組むときのパディングも 0（percentage-padding-in-shrink-to-fit）。旧経路は根の使える寸法を基準にして 1000% を 1 万 px にしていた。
     */
    @Test
    void percentPaddingDoesNotInflateTheIntrinsicSizeOfAnOrthogonalRoot() {
        LayoutFragment r = root("<div id=f style='float:left'><div id=x style='display:flex;writing-mode:vertical-rl;padding:1000%'></div></div>");
        assertEquals(0, at(r, "f")[2], EPS);
        assertEquals(0, at(r, "x")[2], EPS);
    }

    /**
     * 縦書きの根の中の絶対位置の箱で包含ブロックが根の外（横書きの初期包含ブロック）にあるものは、自分の書字方向（継いだ vertical-rl）の
     * 根として組み、静的位置は根の中の位置（ブロックの始め＝右の辺）を親の軸へ写す。旧経路は横書きで組み、点を左上として置いていた。
     */
    @Test
    void positionedBoxEscapingAVerticalRootKeepsItsWritingModeAndStaticPosition() {
        String atoms = "<span style='display:inline-block;width:10px;height:40px'></span> ".repeat(3);
        LayoutFragment r = root("<div id=v style='writing-mode:vertical-rl;width:100px;height:100px'>"
                + "<div id=a style='position:absolute;height:60px;line-height:20px'>" + atoms + "</div></div>");
        float[] a = at(r, "a");
        assertEquals(60, a[3], EPS);
        assertEquals(60, a[2], EPS, "縦書き: 40px の原子は 60px の行に 1 つずつ入り、20px の行が 3 本（横書きなら高さ 60 の 1 行に並ぶ）");
        assertEquals(100, a[0] + a[2], EPS, "静的位置はブロックの始め（右の辺）");
    }

    /** ブロックコンテナのベースラインを探すときは直交する根を飛ばす（outside-marker-after-empty-writing-mode-root）。 */
    @Test
    void blockBaselineSkipsOrthogonalRoots() {
        LayoutFragment r = root("<div id=b style='display:inline-block;font:20px/20px monospace'>"
                + "<div style='writing-mode:vertical-rl;width:100px;height:60px'></div>x</div>");
        LayoutFragment b = find(r, "b");
        float base = b.firstBaseline;
        assertEquals(true, base > 60, "ベースラインは 60px の縦書きの根の下の行 x のもの: " + base);
    }

    /**
     * 縦書きの column の flex の項目の {@code margin: auto 0}（物理の上下＝論理の左右）は交差軸の auto の余白で、主軸（物理の横）には
     * 配らない（auto-margins-003）。旧経路は物理の上下を主軸の余白として読んでいた。
     */
    @Test
    void flexAutoMarginsAreReadOnTheLogicalSides() {
        LayoutFragment r = root("<div style='writing-mode:vertical-lr'><div style='display:flex;flex-direction:column;width:400px;height:200px'>"
                + "<div id=i style='margin:auto 0;width:30px;height:50px'></div></div></div>");
        assertArrayEquals(new float[]{0, 75, 30, 50}, at(r, "i"), EPS);
    }

    /**
     * 1 行の row の flex で伸ばす直交する項目の行の長さは、伸ばした高さ（max-height で挟む）を基準の大きさを決める前から使う
     * （flexbox_align-items-stretch-3・stretch-obeys-min-max-002）。子の % のパディングはその 100 を基準に 70。
     */
    @Test
    void stretchedOrthogonalFlexItemsUseTheStretchedCrossSizeAsTheirLineLength() {
        LayoutFragment r = root("<div style='display:flex;height:100px'><div id=i style='writing-mode:vertical-lr'>"
                + "<div style='padding-right:70%;width:30px'></div></div></div>");
        assertArrayEquals(new float[]{0, 0, 100, 100}, at(r, "i"), EPS);
        LayoutFragment m = root("<div style='display:flex;height:110px'><div id=i style='writing-mode:vertical-lr;max-height:100px'>"
                + "<div style='width:30px;height:40px'></div></div></div>");
        assertEquals(100, at(m, "i")[3], EPS);
    }

    private static LayoutFragment find(LayoutFragment f, String id) {
        if (f.box != null && f.box.node != null && f.box.pseudo == io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode.Pseudo.NONE
                && id.equals(f.box.node.getAttribute("id"))) return f;
        if (f.flow != null) {
            for (FlowChunk c : f.flow.chunks) {
                for (LayoutFragment ch : c.frags) {
                    LayoutFragment r = find(ch, id);
                    if (r != null) return r;
                }
            }
        }
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (PlacedFragment p : l.atoms()) {
                    LayoutFragment r = find(p.frag(), id);
                    if (r != null) return r;
                }
            }
        }
        return null;
    }
}
