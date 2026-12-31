package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 当たり判定の形が描く形と同じこと（BX-322 ⑥）: 角丸の箱の角の外（CSS Backgrounds 3 §5.3）・両方向を切る箱の内側の角丸の外の子・{@code clip-path}
 * の外（CSS Masking 1 §5.1）は当たらない。描画は角丸と {@code clip-path} で切るのに、以前の当たり判定は矩形だけを見た。
 */
class SceneHitClipTest {
    private static final int W = 400, H = 300;

    private static DisplayScene scene(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", W, H);
        InteractionState ist = doc.root instanceof HtmlDocument hd && hd.interactionState() instanceof InteractionState s ? s : new InteractionState();
        return FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, ist).scene();
    }

    private static String hit(DisplayScene s, double x, double y) {
        SceneHit h = SceneHitTest.hitTest(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), x, y);
        return h == null ? null : h.baseId();
    }

    /** 角丸の箱の角の外は箱に当たらず、下の箱に当たる。角の内側と辺の中ほどは箱に当たる。 */
    @Test
    void roundedCornersDoNotHitOutsideTheCurve() {
        DisplayScene s = scene("<div id=under style='position:absolute;left:0;top:0;width:200px;height:200px;background:#ccc'></div>"
                + "<div id=r style='position:absolute;left:20px;top:20px;width:100px;height:100px;border-radius:50px;background:#c33'></div>");
        assertEquals("under", hit(s, 23, 23), "角の外が角丸の箱に当たった");
        assertEquals("r", hit(s, 70, 22), "上の辺の中ほどが当たらない");
        assertEquals("r", hit(s, 70, 70), "中心が当たらない");
        assertEquals("r", hit(s, 40, 40), "角の円の内側が当たらない");
    }

    /** 両方向を切る角丸の箱の子は、内側の角丸の外に当たらない（描画は子を内側の角丸で切る）。 */
    @Test
    void childrenOfARoundedClipDoNotHitOutsideTheInnerCurve() {
        DisplayScene s = scene("<div id=c style='position:relative;width:100px;height:100px;margin:20px;overflow:hidden;border-radius:50px;"
                + "border:5px solid #000'><div id=child style='height:100px;background:#c33'></div></div>");
        assertEquals("c", hit(s, 36, 36), "内側の角丸の外が子に当たった（枠の角の内側）");
        assertEquals("child", hit(s, 75, 75), "中心の子に当たらない");
        assertEquals("child", hit(s, 75, 27), "上の辺の中ほどの子に当たらない");
    }

    /** {@code clip-path} の外は自分にも子にも当たらない。中は当たる。 */
    @Test
    void clipPathLimitsHitsOfTheBoxAndItsChildren() {
        DisplayScene s = scene("<div id=under style='position:absolute;left:0;top:0;width:200px;height:200px;background:#ccc'></div>"
                + "<div id=k style='position:absolute;left:20px;top:20px;width:100px;height:100px;clip-path:circle(40px at 50px 50px);"
                + "background:#c33'><div id=kid style='height:30px;background:#36c'></div></div>");
        assertEquals("under", hit(s, 25, 25), "clip-path の外の子に当たった");
        assertEquals("under", hit(s, 115, 115), "clip-path の外の箱に当たった");
        assertEquals("kid", hit(s, 70, 45), "clip-path の中の子に当たらない");
        assertEquals("k", hit(s, 70, 70), "clip-path の中の箱に当たらない");
    }

    /** 古い {@code clip} の外は自分にも流れの子にも配置した子孫にも当たらない（重ねの文脈でない箱でも。描く形と同じ）。 */
    @Test
    void theLegacyClipLimitsHitsWithoutAStackingContext() {
        for (String z : new String[]{"auto", "2"}) {
            DisplayScene s = scene("<div id=under style='position:absolute;left:0;top:0;width:200px;height:200px;background:#ccc'></div>"
                    + "<div id=k style='position:absolute;left:20px;top:20px;width:100px;height:100px;clip:rect(0,50px,50px,0);z-index:" + z + ";"
                    + "background:#c33'><div id=kid style='height:30px;background:#36c'></div>"
                    + "<div id=pos style='position:absolute;z-index:5;left:30px;top:0;width:60px;height:20px;background:#6c3'></div></div>");
            assertEquals("kid", hit(s, 30, 45), "z-index: " + z);
            assertEquals("k", hit(s, 30, 60));
            assertEquals("pos", hit(s, 60, 25));
            assertEquals("under", hit(s, 80, 25), "clip の外の、z-index を持つ子孫");
            assertEquals("under", hit(s, 80, 45), "clip の外の子");
            assertEquals("under", hit(s, 30, 100), "clip の外の自分");
        }
    }

    /** ホイールの的（スクロールコンテナ）も {@code clip-path} の外では選ばない。 */
    @Test
    void scrollContainersOutsideTheClipPathAreNotTargets() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 20; i++) rows.append("<div style='height:30px'>row</div>");
        DisplayScene s = scene("<div id=sc style='position:absolute;left:20px;top:20px;width:100px;height:100px;overflow:auto;"
                + "clip-path:inset(0 50px 0 0)'>" + rows + "</div>");
        List<SceneHit> in = SceneHitTest.scrollContainersAt(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), 40, 60);
        List<SceneHit> out = SceneHitTest.scrollContainersAt(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), 100, 60);
        assertTrue(in.stream().anyMatch(h -> "sc".equals(h.baseId())), "clip-path の中でスクロールコンテナを選ばない");
        assertTrue(out.stream().noneMatch(h -> "sc".equals(h.baseId())), "clip-path の外でスクロールコンテナを選んだ");
    }
}
