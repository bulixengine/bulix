package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.test_support.page_samples.TestItems;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.paint_item.PaintKeys;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * BX-147: 描画上の平行移動の外部表（{@link PaintOffsets}）と不変リストのブロック共有、および外部表を通した
 * ソフトウェア描画・姿勢解決の統合を検証する。
 */
class PaintOffsetsTest {

    private static TestItem node(String id, int x, int y, int w, int h) {
        return TestItem.builder(id, ElementType.NODE).bounds(x, y, w, h).text("").anim(null).fit(null).build();
    }

    private static TestItem rect(String id, int x, int y, int w, int h, int bg) {
        return TestItem.builder(id, ElementType.RECT).bounds(x, y, w, h).text("").bg(bg).anim(null).fit(null).build();
    }

    @Test
    void tableIsAnImmutableValueThatChangesIdentityOnlyWhenItsContentChanges() {
        PaintOffsets e = PaintOffsets.EMPTY;
        assertTrue(e.isEmpty());
        assertSame(e, e.without("a"), "無い要素を外しても同じ実体");

        // (0, 0) の新規登録も載せる（カリングを切る）。元の表は変わらない
        PaintOffsets zero = e.with("zero", 0f, 0f);
        assertNotSame(e, zero);
        assertEquals(1, zero.size());
        assertTrue(e.isEmpty(), "元の表は不変");

        PaintOffsets win = zero.with("win", 12f, -4f);
        assertEquals(12f, win.dx("win"));
        assertEquals(-4f, win.dy("win"));
        assertSame(win, win.with("win", 12f, -4f), "同じ値の再設定は同じ実体（読み手は == で変化を知る）");

        PaintOffsets moved = win.with("win", 20f, -4f);
        assertNotSame(win, moved);
        assertEquals(12f, win.dx("win"), "前の表は前の値のまま");
        assertEquals(20f, moved.dx("win"));

        // ElementType.NODE だけに効く
        TestItem n = node("win", 0, 0, 50, 50);
        TestItem r = rect("win", 0, 0, 50, 50, 0xFF112233);
        assertEquals(20f, moved.translateX(n));
        assertEquals(-4f, moved.translateY(n));
        assertEquals(0f, moved.translateX(r));
        assertEquals(0f, moved.translateY(r));

        PaintOffsets cleared = moved.without("win");
        assertEquals(0f, cleared.dx("win"));
        assertEquals(20f, moved.dx("win"));
        assertEquals(1, cleared.size());
        assertSame(PaintOffsets.EMPTY, cleared.without("zero"), "最後の要素を外すと空の表");
    }

    @Test
    void viewReplacesTheTableAndCountsOnlyVisibleMovesAsPaintChanges() {
        StandaloneHost view = new StandaloneHost("<div id='b' style='width:10px;height:10px'></div>", 40, 40, FontResolver.FALLBACK);
        try {
            var ui = view.ui();
            PaintOffsets before = ui.paintOffsets();
            int v0 = ui.paintVersion();
            ui.setPaintOffset("b", 0f, 0f);
            assertNotSame(before, ui.paintOffsets(), "(0, 0) でも載せる（カリングを切る）");
            assertEquals(v0, ui.paintVersion(), "絵は変わらない");
            PaintOffsets held = ui.paintOffsets();
            ui.setPaintOffset("b", 5f, 6f);
            assertEquals(v0 + 1, ui.paintVersion());
            assertEquals(0f, held.dx("b"), "前に読んだ表は後の変更を受けない");
            ui.clearPaintOffset("b");
            assertEquals(v0 + 2, ui.paintVersion());
            assertTrue(ui.paintOffsets().isEmpty());
        } finally {
            view.close();
        }
    }

    /** 中身の節（鍵 {@code content}）の子を描くときの節の姿勢の縦の移動（{@code snapDpr} が 0 なら丸めない）。 */
    private static float contentPoseY(RenderFrame f, long content, float snapDpr) {
        SceneWalker walker = new SceneWalker();
        walker.setScrollSnapDpr(snapDpr);
        float[] y = {Float.NaN};
        walker.run(PreparedFrame.full(f), Matrix2D.IDENTITY, new Painter() {
            @Override public void syncLayers(List<SceneWalker.Group> want, io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext at) { }
            @Override public void drawItem(io.github.bulixengine.core.l4_paint.paint_item.PaintItem el, LayerContext.Item item, float flat) {
                SceneWalker.Resolved r = item.owner(content);
                if (r != null && Float.isNaN(y[0])) y[0] = (float) r.pose().f();
            }
        }, null);
        assertFalse(Float.isNaN(y[0]), "前提: 中身の節の下の項目を描いた");
        return y[0];
    }

    @Test
    void softwareRenderBackendRendersOffsetsAndScrollSnapWithoutMutatingItems() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            rows.append("<div style='height:20px;margin:2px;background:#").append((i % 2 == 0) ? "48c" : "c84").append("'>row ").append(i).append("</div>");
        }
        String html = "<style>body{margin:0}#box{position:absolute;left:10px;top:10px;width:140px;height:120px;overflow-y:auto}</style>"
                + "<div id='box'>" + rows + "</div>";
        StandaloneHost view = new StandaloneHost(html, 180, 160, FontResolver.FALLBACK);
        try (SoftwareRenderBackend inc = new SoftwareRenderBackend(180, 160, 1f);
             SoftwareRenderBackend full = new SoftwareRenderBackend(180, 160, 1f)) {
            view.frame(1000, inc, true);
            Object rootBefore = view.ui().scene().root;
            view.mouseMove(80, 70);
            view.scroll(0, -3);
            view.frame(1016, inc, true);
            List<TestItem> after = TestItems.of(view.ui());
            assertSame(rootBefore, view.ui().scene().root, "スクロールしてもシーンは組み直さない（中身の節の移動は描画器が足す）");
            assertFalse(TestItems.offsets(view.ui()).isEmpty());

            // 新しい SoftwareRenderBackend でゼロから描いた絵と完全一致（シーンのフレーム。BX-209B で列だけのフレームを消した）
            full.render(view.ui().renderFrame(null, null, 1016));
            assertArrayEquals(full.pixmap().pixels(), inc.pixmap().pixels());

            // GPU のスクロール丸めはスクロール量もシーンも書き換えずに、中身の節の姿勢だけを丸める
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode box = view.root().getNodeById("box");
            view.ui().scrollState().setScroll(box, 0f, 10.3f);
            RenderFrame f = view.ui().renderFrame(null, null, 1032);
            long content = PaintKeys.keyOf(box.nodeId(), PaintKeys.PART_SCROLL_CONTENT);
            float raw = contentPoseY(f, content, 0f), snapped = contentPoseY(f, content, 2f);
            assertEquals(raw - 0.2f, snapped, 1e-4f, "中身の節の移動 -10.3 を装置の画素 0.5 の格子の -10.5 へ丸める");
            assertEquals(10.3f, view.ui().scrollState().getScrollY(box), 1e-6f, "スクロール量は丸めで書き換えない");
        } finally {
            view.close();
        }
    }

}
