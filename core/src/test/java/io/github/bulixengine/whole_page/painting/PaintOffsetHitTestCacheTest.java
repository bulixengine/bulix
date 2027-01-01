package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

/**
 * {@link EngineView#setPaintOffset} / {@link EngineView#clearPaintOffset} の更新が {@link DisplayScene} や表示リストを
 * 作り直さずに直接の当たり判定へ反映されることを検証する（BX-197）。
 */
class PaintOffsetHitTestCacheTest {

    @Test
    void paintOffsetUpdatesHitPositionDirectlyWithoutRebuildingScene() {
        String html = "<style>body{margin:0}#b{position:absolute;left:10px;top:10px;width:50px;height:50px}"
                + "#c{position:absolute;left:10px;top:200px;width:40px;height:40px}</style>"
                + "<div id=\"b\"><div id=\"kb\" style=\"width:50px;height:50px;background:#c33\" onclick=\"x()\"></div></div>"
                + "<div id=\"c\"><div id=\"kc\" style=\"width:40px;height:40px;background:#33c\" onclick=\"x()\"></div></div>";
        StandaloneHost view = new StandaloneHost(html, 320, 320, FontResolver.FALLBACK);
        try (var backend = new MutationScenario.NoDraw()) {
            long now = 1000;
            view.frame(now, backend, true);
            DisplayScene scene0 = view.ui().scene();
            assertEquals("kb", view.ui().hitTest(20, 20).baseId());

            view.ui().setPaintOffset("b", 100, 0);
            assertSame(scene0, view.ui().scene(), "平行移動だけではシーンを作り直さない");

            for (int i = 1; i <= 5; i++) {
                view.ui().setPaintOffset("b", 100 + i * 10, i * 5);
                float expectX = 100 + i * 10;
                float expectY = i * 5;
                assertEquals(expectX, TestItems.offsets(view.ui()).dx("b"), "外部表が最新の移動量を持つ");
                assertEquals("kb", view.ui().hitTest(10 + expectX + 10, 10 + expectY + 10).baseId(),
                        "最新の移動量位置で直接ヒットする");
                assertNull(view.ui().hitTest(20, 20), "元の位置は移動後に外れる");
            }

            view.ui().setPaintOffset("c", 0, -150);
            assertEquals("kc", view.ui().hitTest(20, 60).baseId());

            view.ui().clearPaintOffset("b");
            assertEquals("kb", view.ui().hitTest(20, 20).baseId(), "解除後は元の位置で当たる");
            view.ui().clearPaintOffset("c");
            assertEquals(0f, TestItems.offsets(view.ui()).dx("b"));
            assertEquals("kc", view.ui().hitTest(20, 210).baseId());
        } finally {
            view.close();
        }
    }

    /**
     * BX-273: ビューの当たり判定の文脈の 1 層メモ（鍵はフレームの property tree の実体と inert の有無。{@code UiHitSupport}）は、どの手順でも
     * その時の値からゼロから作った文脈と同じ答えを返す（利用者の平行移動の付け外し・スクロール・シーンを変えない inert の付け外し）。
     */
    @Test
    void memoizedHitContextAnswersLikeAFreshContextOnEveryStep() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 30; i++) rows.append("<div id='r").append(i).append("' style='height:20px' onclick='x()'>row ").append(i).append("</div>");
        String html = "<style>body{margin:0}#box{position:absolute;left:0;top:0;width:150px;height:120px;overflow-y:auto}"
                + "#b{position:absolute;left:170px;top:10px;width:50px;height:50px;background:#c33}</style>"
                + "<div id='box'>" + rows + "</div><div id='b' onclick='x()'></div>";
        StandaloneHost view = new StandaloneHost(html, 240, 200, FontResolver.FALLBACK);
        try (var backend = new MutationScenario.NoDraw()) {
            long[] now = {1000};
            Runnable check = () -> {
                view.frame(now[0] += 16, backend, true);
                EngineView ui = view.ui();
                var is = ui.interactionState();
                boolean inert = is.hasActiveModal() || (ui.document().root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument d
                        && d.hasInertAttributes());
                var fresh = io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest.Context.of(ui.propertyTrees(),
                        inert ? l -> l.node() == null || !is.isInert(l.node()) : null, ui.paintOffsets().isEmpty());
                for (int x = 5; x < 240; x += 15) {
                    for (int y = 5; y < 200; y += 15) {
                        var want = io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest.hitTest(ui.scene(), fresh, x, y);
                        var got = ui.hitTest(x, y);
                        assertEquals(want == null ? null : want.baseId(), got == null ? null : got.baseId(), "当たり " + x + "," + y);
                    }
                }
            };
            check.run();
            view.ui().setPaintOffset("b", -40, 30);
            check.run();
            view.mouseMove(50, 50);
            view.scroll(0, -3);
            check.run();
            view.root().getNodeById("box").setAttribute("inert", "");
            view.ui().requestRender();
            check.run();
            view.root().getNodeById("box").removeAttribute("inert");
            view.ui().requestRender();
            check.run();
            view.ui().clearPaintOffset("b");
            check.run();
        } finally {
            view.close();
        }
    }
}
