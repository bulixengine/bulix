package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PlacedLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * BX-139 ①: {@link PaintBounds} の置き場所（BX-202）・復元・ネスト・例外安全、および {@code <fieldset><legend>}・
 * インライン断片の背景描画が箱（BX-197 以降は {@link TestBoxes.Box}）の幾何を一切書き換えないことを検証する。
 */
class PaintBoundsTest {

    @Test
    void paintBoundsHandlesNestingZeroEdgesAndExceptionsWithoutMutatingBox() {
        String html = "<style>body{margin:0}"
                + "#b{margin:20px 0 0 10px;box-sizing:border-box;width:100px;height:50px;"
                + "padding:5px 6px 7px 4px;border:solid #000;border-width:2px 3px 4px 1px}"
                + "#o{margin:0 0 0 99px;width:77px;height:66px}</style>"
                + "<div id=b></div><div id=o></div>";
        Document doc = DocumentLoader.parseDocument(html, "", 400, 400);
        var scene = FrameRender.document(doc, 400, 400, Map.of(), new ScrollState(),
                FontResolver.FALLBACK, new InteractionState()).scene();
        PlacedLayer top = PlacedLayer.root(scene.root, io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees.orStatic(scene, null));
        PlacedLayer pb = find(top, "b", scene), po = find(top, "o", scene);
        assertNotNull(pb);
        assertNotNull(po);
        BoxPaint sb = BoxPaint.of(pb.layer), so = BoxPaint.of(po.layer);

        float bx0 = pb.x, by0 = pb.y, bw0 = sb.w, bh0 = sb.h;
        float bpL0 = sb.pL(), bbT0 = sb.bT();
        assertEquals(4f, bpL0);
        assertEquals(2f, bbT0);
        assertNotEquals(1f, bx0);

        PaintBounds bounds = new PaintBounds();
        // 生成器は層の位置を持たないので、描く層を置いてから読む（BX-202）
        bounds.place(sb, bx0, by0, 0f, 0f);
        assertSame(sb, bounds.placed());
        bounds.with(sb, 1f, 2f, 30f, 40f, true, () -> {
            assertEquals(1f, bounds.x(sb));
            assertEquals(2f, bounds.y(sb));
            assertEquals(30f, bounds.w(sb));
            assertEquals(40f, bounds.h(sb));
            assertEquals(0f, bounds.pL(sb));
            assertEquals(0f, bounds.bT(sb));
            // 上書きの間も、置いた位置（上書きに依らない読み口）はそのまま
            assertEquals(bx0, bounds.px());
            // 対象外の層の大きさ・余白は層の値のまま
            assertEquals(so.w, bounds.w(so));
            assertEquals(so.pL(), bounds.pL(so));
            // 層自身は書き換わっていない
            assertEquals(bpL0, sb.pL());

            assertThrows(IllegalStateException.class, () -> bounds.with(sb, 5f, 25f, 80f, 30f, false, () -> {
                assertEquals(5f, bounds.x(sb));
                assertEquals(bpL0, bounds.pL(sb));
                assertEquals(bbT0, bounds.bT(sb));
                throw new IllegalStateException("simulated failure");
            }));

            assertEquals(1f, bounds.x(sb));
            assertEquals(0f, bounds.pL(sb));
        });

        assertEquals(bx0, bounds.x(sb));
        assertEquals(by0, bounds.y(sb));
        assertEquals(bw0, bounds.w(sb));
        assertEquals(bh0, bounds.h(sb));
        assertEquals(bpL0, bounds.pL(sb));
        assertEquals(bbT0, bounds.bT(sb));
        bounds.clear();
        assertNull(bounds.placed(), "描き終えたら層を持ち続けない");
    }

    @Test
    void fieldsetLegendAndInlineFragmentGradientPaintWithoutMutatingBoxes() {
        String html = "<style>body{margin:0}"
                + "fieldset{margin:10px;border:4px solid #333;padding:8px;background:linear-gradient(#eee,#ccc)}"
                + "legend{padding:2px 6px;font-size:20px}"
                + "span.g{background:linear-gradient(#f00,#00f);padding:2px;border:1px solid #000}"
                + "</style>"
                + "<fieldset id='fs'><legend>Title</legend><div>body</div></fieldset>"
                + "<div style='width:90px'><span id='sp' class='g'>alpha beta gamma delta</span></div>";

        Document doc = DocumentLoader.parseDocument(html, "", 300, 300);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 300, 300, Map.of(), new ScrollState(), FontResolver.FALLBACK, new InteractionState()).scene());

        List<TestBoxes.Box> all = new ArrayList<>();
        collectBoxes(root, all);
        float[][] snapshot = new float[all.size()][];
        for (int i = 0; i < all.size(); i++) {
            TestBoxes.Box b = all.get(i);
            snapshot[i] = new float[]{b.x(), b.y(), b.w(), b.h(), b.pL(), b.pT(), b.pR(), b.pB(), b.bL(), b.bT(), b.bR(), b.bB()};
        }

        List<TestItem> items = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 300, 300, java.util.Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
        assertTrue(items.stream().anyMatch(it -> "fs".equals(it.baseId())));
        assertTrue(items.stream().anyMatch(it -> "sp".equals(it.baseId()) && it.id().contains("_bgl")));

        for (int i = 0; i < all.size(); i++) {
            TestBoxes.Box b = all.get(i);
            float[] now = {b.x(), b.y(), b.w(), b.h(), b.pL(), b.pT(), b.pR(), b.pB(), b.bL(), b.bT(), b.bR(), b.bB()};
            assertArrayEquals(snapshot[i], now, "描画後に箱の幾何が変わってはならない: " + b.node.tag);
        }
    }

    private static PlacedLayer find(PlacedLayer p, String id, io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene scene) {
        if (p.layer.node() != null && id.equals(p.layer.node().getId())) return p;
        var dyn = io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees.of(null, scene.root.w, scene.root.h);
        var sc = p.layer.children;
        for (int k = 0; k < sc.chunks.length; k++) {
            for (SceneLayer c : sc.chunks[k].layers) {
                PlacedLayer f = find(p.child(c, sc.chunkX[k], sc.chunkY[k], dyn), id, scene);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static void collectBoxes(TestBoxes.Box b, List<TestBoxes.Box> out) {
        out.add(b);
        for (TestBoxes.Box c : b.paintChildren()) collectBoxes(c, out);
    }
}
