package io.github.bulixengine.core.l3_layout.fieldset_and_marker;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-181: fieldset の描画される legend（HTML §15.3.13。{@link FieldsetLegend}）。legend は流れに入らず、縮小して合わせた幅で
 * 上の枠線にまたがり（{@code top = max(0, (枠線 − 高さ) / 2)}）、中身は枠線からはみ出した分だけ下がる。fieldset の表示型
 * （ブロック・flex・グリッド）に依らない。期待値は固定の大きさの箱から手で求めた数。
 */
class FieldsetLegendTest {
    private static final float EPS = 0.02f;
    private static final String FS = "margin:0;padding:0;border:4px solid;width:200px;";
    private static final String LG = "padding:0;margin:0;width:60px;height:20px;display:block";

    private static float[] at(String body, String id) {
        float[] r = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        assertNotNull(r, id);
        return r;
    }

    @Test
    void legendStraddlesTheTopBorderAndPushesContentDown() {
        String html = "<fieldset id=f style='" + FS + "'><legend id=l style='" + LG + "'></legend><div id=c style='height:10px'></div></fieldset>";
        // top = max(0, (4 − 20) / 2) = 0、はみ出し = 0 + 20 − 4 = 16 → 中身は 4 + 16 = 20 から
        assertEquals(0, at(html, "l")[1], EPS);
        assertEquals(4, at(html, "l")[0], EPS);
        assertEquals(20, at(html, "c")[1], EPS);
        assertEquals(4 + 16 + 10 + 4, at(html, "f")[3], EPS);
    }

    @Test
    void autoMarginsCenterTheLegendAndAutoWidthShrinksToFit() {
        String html = "<fieldset id=f style='" + FS + "'><legend id=l style='padding:0;margin:0 auto;display:block'>"
                + "<div style='width:50px;height:8px'></div></legend></fieldset>";
        assertEquals(50, at(html, "l")[2], EPS);
        assertEquals(4 + (200 - 50) / 2f, at(html, "l")[0], EPS); // 内容の幅 200（content-box）の中央
    }

    @Test
    void flexAndGridFieldsetsKeepTheLegendOutOfTheItems() {
        for (String d : new String[]{"display:flex;flex-direction:column", "display:grid"}) {
            String html = "<fieldset id=f style='" + FS + d + "'><legend id=l style='" + LG + "'></legend>"
                    + "<div id=a style='height:10px'></div><div id=b style='height:10px'></div></fieldset>";
            assertEquals(0, at(html, "l")[1], EPS);
            assertEquals(20, at(html, "a")[1], EPS);
            assertEquals(30, at(html, "b")[1], EPS);
        }
    }

    /**
     * 流れの外の子を持つ flex・grid・ブロックの fieldset でも、legend は置いた断片の先頭に入り、絶対配置の子も残る（BX-357 C4: 3 つの組み方が
     * legend を足す処理 {@code OutsideMarker#prepend} を共有する）。
     */
    @Test
    void theLegendAndAbsoluteChildrenBothSurviveInEveryDisplay() {
        for (String d : new String[]{"display:block", "display:flex", "display:grid"}) {
            String html = "<fieldset id=f style='" + FS + "position:relative;" + d + "'><legend id=l style='" + LG + "'></legend>"
                    + "<div id=a style='height:10px'></div><div id=x style='position:absolute;left:5px;top:7px;width:3px;height:3px'></div></fieldset>";
            SpikeView v = new SpikeView("<html><body style='margin:0'>" + html + "</body></html>", 800, 600);
            LayoutFragment root = v.frame();
            assertEquals(0, SpikeView.find(root, "l")[1], EPS, d);
            assertEquals(4 + 5, SpikeView.find(root, "x")[0], EPS, d + ": 絶対配置の子は padding-box の左上から");
            assertEquals(4 + 7, SpikeView.find(root, "x")[1], EPS, d);
            LayoutFragment f = InlineTextTest.frag(root, "f");
            assertNotNull(f.oof, d);
            assertEquals("l", f.oof[0].frag().box.node.getAttribute("id"), d + ": legend が先頭");
            assertEquals(2, f.oof.length, d);
        }
    }
}
