package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 包含ブロックとの間の重ねの文脈の層の子に置いた流れの外の箱の当たり判定（BX-313 ①）: 主と道の層の {@code overflow} の外でも流れの外の箱に当たり、
 * 主の切り抜きの外の、主のほかの子孫（切られた子）には当たらない（描く形と同じ。CSS Masking 1 §5.1・CSS Overflow 3 §3）。
 */
class OofRouteHitTest {
    private static final int W = 300, H = 300;
    private static final String ABS = "position:absolute;width:40px;height:40px;background:#00f;";

    private static DisplayScene scene(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", W, H);
        InteractionState ist = doc.root instanceof HtmlDocument hd && hd.interactionState() instanceof InteractionState s ? s : new InteractionState();
        return FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, ist).scene();
    }

    private static String hit(DisplayScene s, double x, double y) {
        SceneHit h = SceneHitTest.hitTest(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), x, y);
        SceneHit linear = SceneHitTest.hitTestLinear(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), x, y);
        assertEquals(linear == null ? null : linear.baseId(), h == null ? null : h.baseId(), "カリングした当たり判定と線形の走査が違う");
        return h == null ? null : h.baseId();
    }

    /** 主の {@code overflow} の外の流れの外の箱に当たる（主は描く順の親で、切り抜きは包含ブロックの子の切り抜き）。 */
    @Test
    void theAbsoluteBoxIsHitOutsideTheOverflowOfTheStackingContext() {
        DisplayScene s = scene("<div style='position:relative'><div id=h style='opacity:.5;overflow:hidden;width:20px;height:20px'>"
                + "<div id=a style='" + ABS + "left:30px;top:30px'></div></div></div>");
        assertEquals("a", hit(s, 50, 50));
        assertEquals("h", hit(s, 10, 10));
    }

    /** 主の切り抜きの外では、主の切られた子に当たらない（上の流れの外の箱が当たり判定を通しても）。 */
    @Test
    void aClippedChildOfTheStackingContextIsNotHitThroughAPassThroughBox() {
        DisplayScene s = scene("<div style='position:relative'><div id=under style='position:absolute;left:0;top:0;width:200px;height:200px'></div>"
                + "<div id=h style='opacity:.5;overflow:hidden;width:20px;height:20px'>"
                + "<div id=k style='width:100px;height:100px;background:#0f0'></div>"
                + "<div id=a style='" + ABS + "left:0;top:0;width:100px;height:100px;pointer-events:none'></div></div></div>");
        assertEquals("under", hit(s, 50, 50), "切られた子に当たった");
        assertEquals("k", hit(s, 10, 10), "切り抜きの中の子に当たらない");
    }

    /** 包含ブロックとの間のスクロールコンテナの切り抜きの外でも、流れの外の箱に当たる。 */
    @Test
    void theAbsoluteBoxIsHitOutsideAScrollerBetween() {
        DisplayScene s = scene("<div style='position:relative'><div id=s style='overflow:auto;height:50px;width:100px'>"
                + "<div style='opacity:.5;height:300px'><div id=a style='" + ABS + "left:10px;top:60px'></div></div></div></div>");
        assertEquals("a", hit(s, 30, 80));
    }

    /** 主の切り抜きの外の、通した流れの外のスクロールコンテナはホイールの的。主と主の切られた子のスクロールコンテナは的にならない。 */
    @Test
    void aRoutedScrollerOutsideTheClipIsAWheelTarget() {
        DisplayScene s = scene("<div style='position:relative'><div id=h style='opacity:.5;overflow:auto;width:20px;height:20px'>"
                + "<div id=k style='overflow:auto;width:100px;height:100px'><div style='height:300px'></div></div>"
                + "<div id=a style='position:absolute;left:30px;top:30px;width:60px;height:60px;overflow:auto'>"
                + "<div style='height:300px'></div></div></div></div>");
        List<String> ids = new ArrayList<>();
        for (SceneHit h : SceneHitTest.scrollContainersAt(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), 50, 50)) ids.add(h.baseId());
        assertTrue(ids.contains("a"), "通した箱が的: " + ids);
        assertFalse(ids.contains("k") || ids.contains("h"), "切り抜きの外の主と子は的でない: " + ids);
    }

    /** z-index のある流れの外の箱も、主の切り抜きの外で当たる（主の z の段で集める）。 */
    @Test
    void aZIndexedAbsoluteBoxIsHitOutsideTheClip() {
        DisplayScene s = scene("<div style='position:relative'><div id=h style='opacity:.5;overflow:hidden;width:20px;height:20px'>"
                + "<div id=a style='" + ABS + "left:30px;top:30px;z-index:3'></div></div></div>");
        assertEquals("a", hit(s, 50, 50));
    }
}
