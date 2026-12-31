package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BX-248A: 論理と描画の境界。描画の側へ渡すフレームの値（{@link EngineView#renderFrame}）は不変で、論理の側があとでスクロールを動かしても
 * 前に取ったフレームは取ったときの量のまま描ける（以前はフレームの動的な値がビューのライブの {@link ScrollState} を持っていた）。
 * スクロール量の写し {@link ScrollOffsets} は量が変わったときだけ作り直す。
 */
class FrameBoundaryTest {
    private static final int W = 240, H = 160;
    private static final String HTML = "<html><body style='margin:0;background:#fff'>"
            + "<div id='box' style='position:absolute;left:10px;top:10px;width:200px;height:120px;overflow:auto'>"
            + "<div style='height:60px;background:#c00'></div><div style='height:60px;background:#0a0'></div>"
            + "<div style='height:60px;background:#00c'></div><div style='height:60px;background:#880'></div></div>"
            + "</body></html>";

    private static EngineView view() {
        EngineView v = new EngineView("frame-boundary", new ViewHost() {
            @Override
            public FontResolver fontResolver() {
                return FontResolver.FALLBACK;
            }
        });
        v.loadLocalHtml(HTML, W, H);
        return v;
    }

    private static void scrollTo(EngineView v, HtmlNode box, float y) {
        v.scrollState().setScroll(box, 0f, y);
        v.requestScrollReposition();
        v.flushInvalidation();
    }

    private static int[] draw(RenderFrame frame) {
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            cpu.render(cpu.prepare(frame));
            return cpu.pixmap().pixels().clone();
        }
    }

    @Test
    void aFrameKeepsTheScrollAmountItWasTakenWith() {
        try (EngineView v = view()) {
            HtmlNode box = v.findNode("box");
            scrollTo(v, box, 30f);
            RenderFrame before = v.renderFrame(null, null, 0L);
            int[] expected = draw(before);

            scrollTo(v, box, 90f);
            RenderFrame after = v.renderFrame(null, null, 16L);
            assertEquals(30f, before.scene().properties().scroll.offsets().getScrollY(box), 0f, "前に取ったフレームの量は変わらない");
            assertEquals(90f, after.scene().properties().scroll.offsets().getScrollY(box), 0f);
            assertNotSame(before.scene().properties(), after.scene().properties());

            assertArrayEquals(expected, draw(before), "論理の側がスクロールした後でも、前のフレームは取ったときの絵で描ける");
            assertFalse(java.util.Arrays.equals(expected, draw(after)), "今のフレームはスクロールした絵");
        }
    }

    @Test
    void theScrollCopyIsReusedUntilAnAmountChanges() {
        try (EngineView v = view()) {
            HtmlNode box = v.findNode("box");
            ScrollState state = v.scrollState();
            ScrollOffsets empty = state.offsets();
            assertSame(ScrollOffsets.EMPTY, empty, "どこもスクロールしていなければ空の写し");

            scrollTo(v, box, 30f);
            ScrollOffsets first = state.offsets();
            assertSame(first, state.offsets(), "量が変わらなければ同じ写し");
            state.setScroll(box, 0f, 30f);
            assertSame(first, state.offsets(), "同じ量を書き直しても同じ写し");
            RenderFrame a = v.renderFrame(null, null, 0L), b = v.renderFrame(null, null, 16L);
            assertSame(a.scene().properties(), b.scene().properties(), "スクロールしないフレームは同じ動的な値を使い回す");

            scrollTo(v, box, 45f);
            ScrollOffsets second = state.offsets();
            assertNotSame(first, second);
            assertEquals(30f, first.getScrollY(box), 0f, "前の写しは書き換えない");
            assertEquals(45f, second.getScrollY(box), 0f);
            java.util.List<HtmlNode> changed = new java.util.ArrayList<>();
            second.changedSince(first, changed::add);
            assertEquals(java.util.List.of(box), changed);

            scrollTo(v, box, 0f);
            assertTrue(state.offsets().isEmpty(), "0 に戻した節は写しに残らない");
            changed.clear();
            state.offsets().changedSince(second, changed::add);
            assertEquals(java.util.List.of(box), changed, "0 に戻ったのも変わった節");
        }
    }
}
