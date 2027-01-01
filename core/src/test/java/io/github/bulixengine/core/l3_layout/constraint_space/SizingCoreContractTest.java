package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-326 ④: 大きさの決め方の写しを共通のサイジング核（{@code BoxSizing}・{@code BoxGeometry#clamp}）へ寄せた番人。
 *
 * <ul>
 *   <li>アンカー配置（{@code AnchorPlacement}）と位置指定（{@code OutOfFlow}）が、同じ inset なら同じ大きさ・auto の余白・min/max の挟み方に
 *       なる（以前のアンカー配置は auto の余白の負の余りを 0 で止め、{@code max-width: 0} を捨てていた）。</li>
 *   <li>{@code aspect-ratio}: 置換要素も指定の比を読み（以前は内在の比だけ）、{@code auto && <ratio>} は内容の箱に掛かり、表の箱に効き、
 *       内部の表の箱には効かない（CSS Sizing 4 §5.1）。</li>
 *   <li>{@code position: relative} の % は子が受け取った包含ブロックで解く（グリッドの項目は領域）。</li>
 * </ul>
 */
class SizingCoreContractTest {
    private static final float EPS = 0.02f;

    private static float[] at(String body, String id) {
        float[] b = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 400, 300).frame(), id);
        assertNotNull(b, id);
        return b;
    }

    /** 包含ブロック 200×200 の (10, 10) にある 20×20 のアンカー。{@code anchor()} の inset と px の inset で同じ箱を置く。 */
    private static void assertAnchorMatchesPlain(String anchorInsets, String plainInsets, String rest) {
        String cb = "<div style='position:relative;width:200px;height:200px'>"
                + "<div style='position:absolute;left:10px;top:10px;width:20px;height:20px;anchor-name:--a'></div>";
        float[] a = at(cb + "<div id=t style='position:absolute;" + anchorInsets + ";" + rest + "'>x</div></div>", "t");
        float[] p = at(cb + "<div id=t style='position:absolute;" + plainInsets + ";" + rest + "'>x</div></div>", "t");
        assertArrayEquals(p, a, EPS, rest);
    }

    private static final String H_ANCHOR = "left:anchor(--a left);right:anchor(--a right)", H_PLAIN = "left:10px;right:170px";
    private static final String V_ANCHOR = "top:anchor(--a top);bottom:anchor(--a bottom)", V_PLAIN = "top:10px;bottom:170px";

    @Test
    void anchorPlacementUsesTheSameInsetSizing() {
        assertAnchorMatchesPlain(H_ANCHOR, H_PLAIN, "top:0;height:10px"); // 幅は inset の間いっぱい
        assertAnchorMatchesPlain(V_ANCHOR, V_PLAIN, "left:0;width:10px"); // 高さも
        assertAnchorMatchesPlain(H_ANCHOR, H_PLAIN, "top:0;height:10px;min-width:50px");
    }

    @Test
    void anchorPlacementUsesTheSameAutoMargins() {
        // 余りが負: 両方 auto なら始まりの側を 0（インラインの軸）、片方だけ auto ならその側が負の余りを持つ（CSS 2.2 §10.3.7）
        assertAnchorMatchesPlain(H_ANCHOR, H_PLAIN, "top:0;height:10px;width:100px;margin-left:auto;margin-right:auto");
        assertAnchorMatchesPlain(H_ANCHOR, H_PLAIN, "top:0;height:10px;width:100px;margin-left:auto");
        assertAnchorMatchesPlain(H_ANCHOR, H_PLAIN, "top:0;height:10px;width:4px;margin-left:auto;margin-right:auto");
        // ブロックの軸の両方 auto は負でも等分（§10.6.4）
        assertAnchorMatchesPlain(V_ANCHOR, V_PLAIN, "left:0;width:10px;height:100px;margin-top:auto;margin-bottom:auto");
    }

    @Test
    void zeroMaxWidthClampsAnchoredBoxesToo() {
        assertAnchorMatchesPlain("left:anchor(--a right)", "left:30px", "top:0;width:100px;height:10px;max-width:0");
        // 候補の幅を anchor-size() で決めても、同じ挟み方（以前は 0 の最大を捨てて 20 のまま）
        float[] s = at("<div style='anchor-name:--a;width:20px;height:20px'></div>"
                + "<div id=t style='position:absolute;left:anchor(--a right);top:0;width:anchor-size(--a width);height:10px;max-width:0'></div>", "t");
        assertEquals(0, s[2], EPS, "anchor-size() の幅も max-width: 0 で挟む");
        float[] t = at("<div style='anchor-name:--a;width:20px;height:20px'></div>"
                + "<div id=t style='position:absolute;left:anchor(--a right);top:0;width:100px;height:10px;max-width:0;padding:0 3px'></div>", "t");
        assertEquals(6, t[2], EPS, "max-width: 0 も効き、縁の和を下回らない");
    }

    // ---- aspect-ratio（CSS Sizing 4 §5.1）

    @Test
    void autoAndRatioAppliesToTheContentBox() {
        String box = "width:100px;padding:10px;box-sizing:border-box;";
        assertEquals(50, at("<div id=t style='" + box + "aspect-ratio:2/1'></div>", "t")[3], EPS, "比だけなら box-sizing の箱");
        assertEquals(60, at("<div id=t style='" + box + "aspect-ratio:auto 2/1'></div>", "t")[3], EPS,
                "auto && 比は内容の箱（80 / 2 + 20）");
    }

    @Test
    void replacedElementsReadTheSpecifiedRatio() {
        String canvas = "<canvas id=t width=100 height=50 style='display:block;width:100px;";
        assertEquals(100, at(canvas + "aspect-ratio:1/1'></canvas>", "t")[3], EPS, "指定の比が内在の比より勝つ");
        assertEquals(50, at(canvas + "aspect-ratio:auto 1/1'></canvas>", "t")[3], EPS, "auto && 比は内在の比を先に使う");
        assertEquals(50, at(canvas + "'></canvas>", "t")[3], EPS, "指定が無ければ内在の比");
        assertEquals(200, at("<canvas id=t width=100 height=50 style='display:block;height:100px;aspect-ratio:2/1'></canvas>", "t")[2], EPS,
                "高さから比で幅");
    }

    @Test
    void tablesHonourTheRatioButTheirCellsDoNot() {
        float[] t = at("<table id=t style='width:100px;aspect-ratio:2/1;border-spacing:0'><tr><td style='padding:0'>a</td></tr></table>", "t");
        assertEquals(50, t[3], EPS, "表の箱は比で高さを決める");
        float[] c = at("<table style='border-spacing:0'><tr><td id=c style='padding:0;width:40px;aspect-ratio:1/1'></td></tr></table>", "c");
        assertEquals(0, c[3], EPS, "内部の表の箱（セル）には効かない");
    }

    // ---- position: relative の %（子が受け取った包含ブロック）

    @Test
    void relativePercentInGridResolvesAgainstTheGridArea() {
        float[] t = at("<div style='display:grid;grid-template-columns:100px 200px;grid-template-rows:40px 80px;width:300px'>"
                + "<div></div><div></div><div></div>"
                + "<div id=t style='position:relative;left:10%;top:50%'></div></div>", "t");
        assertEquals(100 + 20, t[0], EPS, "% の left は項目の領域の幅（200）");
        assertEquals(40 + 40, t[1], EPS, "% の top は項目の領域の高さ（80）");
    }

    @Test
    void relativePercentInFlexAndBlockUsesTheContainer() {
        float[] f = at("<div style='display:flex;width:300px;height:100px'><div id=t style='position:relative;left:10%;top:10%;width:10px'></div></div>", "t");
        assertEquals(30, f[0], EPS);
        assertEquals(10, f[1], EPS);
        float[] b = at("<div style='width:300px;height:100px'><div id=t style='position:relative;left:10%;top:10%;height:10px'></div></div>", "t");
        assertEquals(30, b[0], EPS);
        assertEquals(10, b[1], EPS);
    }
}
