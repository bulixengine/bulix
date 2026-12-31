package io.github.bulixengine.core.l4_paint;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-325 ④: 重ねの文脈を作るかは {@link StyleFacts#createsStackingContext} の 1 か所で決める。再現: 描画に 2 つの写し（{@code PaintFacts} と
 * {@code SceneLayerProps}）があり、どちらも個別の変形（{@code translate}・{@code rotate}・{@code scale}）・{@code perspective}・layout と
 * paint の containment・{@code content-visibility} を落としていた（負の {@code z-index} の子が親の背景の下へ潜った）。
 * containment は表の内部の箱（セルを除く）には効かない。{@code overflow} の軸の組の読み替えもスタイルの事実へ寄せた。
 */
class StackingContextFactsTest {

    private static StyleFacts facts(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return ComputedStyle.of(m, 16f, 16f).facts();
    }

    @Test
    void everyValueThatCreatesAStackingContextIsAFact() {
        String[][] yes = {{"transform", "scale(2)"}, {"translate", "1px"}, {"rotate", "5deg"}, {"scale", "2"}, {"perspective", "10px"},
                {"filter", "blur(1px)"}, {"backdrop-filter", "blur(1px)"}, {"clip-path", "inset(1px)"}, {"mask-image", "linear-gradient(red, blue)"},
                {"isolation", "isolate"}, {"mix-blend-mode", "multiply"}, {"opacity", "0.5"}, {"contain", "paint"}, {"contain", "layout"},
                {"contain", "strict"}, {"content-visibility", "auto"}, {"position", "fixed"},
                {"position", "sticky"}, {"will-change", "opacity"}};
        for (String[] kv : yes) assertTrue(facts(kv[0], kv[1]).createsStackingContext(false), kv[0] + ": " + kv[1]);
        String[][] no = {{"transform", "none"}, {"opacity", "1"}, {"mask-image", "none"}, {"contain", "size"}, {"contain", "style"},
                {"position", "relative"}, {"isolation", "auto"}, {"mix-blend-mode", "normal"},
                {"container-type", "size"}}; // container-type は layout containment を伴わない（CSS Contain 3 §4.1）
        for (String[] kv : no) assertFalse(facts(kv[0], kv[1]).createsStackingContext(false), kv[0] + ": " + kv[1]);
    }

    @Test
    void zIndexCountsOnlyOnPositionedBoxesAndFlexOrGridItems() {
        assertTrue(facts("position", "relative", "z-index", "1").createsStackingContext(false));
        assertFalse(facts("position", "relative", "z-index", "auto").createsStackingContext(false));
        assertFalse(facts("z-index", "1").createsStackingContext(false), "static で項目でない箱の z-index は効かない");
        assertTrue(facts("z-index", "1").createsStackingContext(true), "flex・グリッドの項目");
        assertTrue(facts("position", "absolute", "z-index", "0").createsStackingContext(true));
        assertTrue(facts("will-change", "z-index", "position", "relative").createsStackingContext(false));
    }

    @Test
    void containmentDoesNotApplyToInternalTableBoxesOtherThanCells() {
        assertFalse(facts("display", "table-row", "contain", "paint", "z-index", "10").createsStackingContext(false));
        assertEquals(0, facts("display", "table-row", "contain", "paint").containment & ComputedStyle.CONTAIN_PAINT);
        assertTrue(facts("display", "table-cell", "contain", "paint").createsStackingContext(false));
        assertTrue(facts("display", "table-caption", "contain", "paint").createsStackingContext(false), "見出しは表の内部の箱でない");
        assertFalse(facts("display", "inline", "contain", "layout").createsStackingContext(false), "原子でないインラインの箱");
        assertTrue(facts("display", "inline-block", "contain", "layout").createsStackingContext(false));
        assertTrue(facts("display", "inline", "position", "absolute", "contain", "paint").createsStackingContext(false), "ブロック化した箱");
    }

    @Test
    void overflowAxisPairIsResolvedOnceInTheFacts() {
        StyleFacts f = facts("overflow-x", "visible", "overflow-y", "scroll");
        assertEquals(Overflow.AUTO, f.overflowX);
        assertEquals(Overflow.SCROLL, f.overflowY);
        f = facts("overflow-x", "clip", "overflow-y", "auto");
        assertEquals(Overflow.HIDDEN, f.overflowX);
        f = facts("overflow-x", "clip", "overflow-y", "visible");
        assertEquals(Overflow.CLIP, f.overflowX, "両方が visible・clip なら読み替えない");
        assertEquals(Overflow.VISIBLE, f.overflowY);
    }

    @Test
    void negativeZIndexChildOfATranslatedBoxPaintsAboveItsBackground() {
        assertTrue(isRed(pixel("translate:0px 0px")), "translate の箱は重ねの文脈（子は背景の上）");
        assertTrue(isRed(pixel("contain:paint")), "paint containment の箱も重ねの文脈");
        assertFalse(isRed(pixel("")), "重ねの文脈でなければ負の z-index の子は親の背景の下");
    }

    private static boolean isRed(int argb) {
        return ((argb >> 16) & 0xff) > 200 && (argb & 0xff) < 60 && ((argb >> 8) & 0xff) < 60;
    }

    private static int pixel(String parentStyle) {
        String html = "<style>body{margin:0}</style><div style='" + parentStyle + ";width:100px;height:100px;background:#00f'>"
                + "<div style='position:relative;z-index:-1;width:50px;height:50px;background:#f00'></div></div>";
        try (StandaloneHost v = new StandaloneHost(html, 200, 200, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(200, 200)) {
            v.frame(1000L, b, true);
            return b.pixmap().pixels()[10 * 200 + 10];
        }
    }
}
