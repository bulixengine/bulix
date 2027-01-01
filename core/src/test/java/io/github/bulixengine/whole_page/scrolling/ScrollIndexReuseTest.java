package io.github.bulixengine.whole_page.scrolling;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * スクロールのたびに {@link DisplayScene} と表示リストを作り直さず（移動量は外部表 {@link PaintOffsets} だけに持つ）、
 * {@link SceneHitTest} が同一不変シーンのまま線形走査と全点で一致することを確かめる。
 */
class ScrollIndexReuseTest {
    private static final int W = 320, H = 240;

    private static String html() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 80; i++) rows.append("<div class=\"row\" id=\"r").append(i).append("\" onclick=\"x()\">row ").append(i).append("</div>");
        StringBuilder side = new StringBuilder();
        for (int i = 0; i < 30; i++) side.append("<div class=\"row\" id=\"s").append(i).append("\" onclick=\"x()\">side ").append(i).append("</div>");
        return "<style>body{margin:0;font-size:13px}.row{height:24px;margin:2px;padding:2px 6px;background:#eef;border:1px solid #99a}"
                + "#outer{position:absolute;left:0;top:0;width:190px;height:230px;overflow-y:auto;border:2px solid #333}"
                + "#side{position:absolute;left:200px;top:0;width:110px;height:110px;overflow:scroll}</style>"
                + "<div id=\"outer\">" + rows + "</div><div id=\"side\">" + side + "</div>";
    }

    @Test
    void sceneRemainsImmutableAndCulledHitTestMatchesLinearAcrossScrolls() {
        StandaloneHost view = new StandaloneHost(html(), W, H, FontResolver.FALLBACK);
        try (var backend = new MutationScenario.NoDraw()) {
            long now = 1000;
            view.frame(now, backend, true);
            DisplayScene initialScene = view.ui().scene();
            int rebuilt = 0;
            Random rnd = new Random(5);
            for (int step = 0; step < 120; step++) {
                view.mouseMove(rnd.nextBoolean() ? 60 : 250, rnd.nextInt(H));
                view.scroll(0, rnd.nextInt(7) - 3);
                now += 16;
                view.frame(now, backend, true);
                // スクロールでは作り直さない。例外はスクロールの窓が帯の半分より動いたフレームだけ（新しく窓に入ったチャンクを組む。BX-271）
                if (view.ui().scene() != initialScene) {
                    assertTrue(SceneWindows.stale(initialScene, view.ui().scrollState().offsets()), "窓が動かないスクロールで作り直した step " + step);
                    rebuilt++;
                    initialScene = view.ui().scene();
                }
                assertFalse(SceneWindows.stale(initialScene, view.ui().scrollState().offsets()), "シーンの窓が今のスクロール量を覆う step " + step);
                SceneHitTest.Context ctx = view.ui().hitTestContext();
                for (int i = 0; i < 160; i++) {
                    double x = rnd.nextDouble() * W, y = rnd.nextDouble() * H;
                    SceneHit a = SceneHitTest.hitTest(initialScene, ctx, x, y);
                    SceneHit b = SceneHitTest.hitTestLinear(initialScene, ctx, x, y);
                    assertEquals(b == null ? "-" : b.baseId(), a == null ? "-" : a.baseId(), "step " + step + " 点(" + x + "," + y + ")");
                    assertEquals(b == null ? null : b.scrollbarPart(), a == null ? null : a.scrollbarPart());
                    if (a != null) {
                        assertEquals(b.localX(), a.localX(), 1e-6);
                        assertEquals(b.localY(), a.localY(), 1e-6);
                    }
                }
            }
            assertTrue(rebuilt <= 12, "作り直したのは窓が動いたフレームだけ: " + rebuilt + " / 120");
        } finally {
            view.close();
        }
    }

    @Test
    void scrollKeepsImmutableItemsAndUpdatesOnlyExternalOffsets() {
        StandaloneHost view = new StandaloneHost(html(), W, H, FontResolver.FALLBACK);
        try (var backend = new MutationScenario.NoDraw()) {
            view.frame(1000, backend, true);
            view.mouseMove(60, 100);
            Object rootBefore = view.ui().scene().root;
            List<TestItem> before = TestItems.of(view.ui());
            PaintOffsets beforeOff = TestItems.offsets(view.ui());
            view.scroll(0, -2);
            view.frame(1016, backend, true);
            List<TestItem> after = TestItems.of(view.ui());
            PaintOffsets afterOff = TestItems.offsets(view.ui());
            assertSame(rootBefore, view.ui().scene().root, "スクロールだけでシーンを組み直してはならない");
            assertEquals(before.size(), after.size(), "組んだ列の形はスクロールで変わらない（中身はスクロール 0 で組む）");
            int changed = 0;
            for (int i = 0; i < before.size(); i++) {
                TestItem it = after.get(i);
                assertEquals(before.get(i).id(), it.id(), "同じ並び: " + it.id());
                assertEquals(before.get(i).x(), it.x(), "位置は変わらない（スクロール量は平行移動で足す）: " + it.id());
                assertEquals(before.get(i).y(), it.y(), "位置は変わらない（スクロール量は平行移動で足す）: " + it.id());
                if (it.type() == ElementType.NODE
                        && (beforeOff.dx(it) != afterOff.dx(it) || beforeOff.dy(it) != afterOff.dy(it))) {
                    changed++;
                    assertTrue(it.id().endsWith("_scrollc") || it.id().endsWith("_scrollv"),
                            "動いたのはスクロールの節だけのはず: " + it.id());
                }
            }
            assertTrue(changed >= 1 && changed <= 4, "動くのは少数: " + changed);
        } finally {
            view.close();
        }
    }
}
