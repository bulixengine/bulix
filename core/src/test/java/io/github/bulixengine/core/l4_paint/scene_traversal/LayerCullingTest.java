package io.github.bulixengine.core.l4_paint.scene_traversal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ④（旧 BX-288）: 描く範囲にかかるチャンク（1 つの塊の流れはシーンで 32 層ずつ）の中でも、包含矩形が範囲の外の層は開かない。以前は
 * チャンクの単位でたどり、1 枚のカードを描き直すフレームでも同じチャンクの不透明度のカード 32 枚の層（効果のグループ）を開いて閉じた。
 * 画素は範囲を絞らずに描いた絵と同じ。
 */
class LayerCullingTest {
    private static final int W = 400, H = 300;

    /** 不透明度の層を持つカード 600 枚（flex の折り返し。1 行に 7 枚）。 */
    private static String cards() {
        return cards(null);
    }

    /** カード {@code c9} だけに {@code style} を足した版（null なら足さない）。 */
    private static String cards(String c9) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}#l{display:flex;flex-wrap:wrap;gap:4px}"
                + ".c{width:50px;height:30px;background:#36c;opacity:.8}.c:nth-child(5n){background:#c63}</style><div id=l>");
        for (int i = 0; i < 600; i++) {
            sb.append("<div class=c id=c").append(i);
            if (i == 9 && c9 != null) sb.append(" style='").append(c9).append("'");
            sb.append("></div>");
        }
        return sb.append("</div>").toString();
    }

    /** 範囲 {@code cull} で走査が組む錨（層）の数と項目の数。 */
    private static int[] composed(StandaloneHost v, float[] cull) {
        RenderFrame f = v.ui().renderFrame(null, null, 0L);
        SceneTraversal t = new SceneTraversal(W, H, f.scene().keyframes());
        int[] n = {0, 0};
        t.walk(f.scene().scene(), f.scene().properties(), cull, new SceneTraversal.Visitor() {
            @Override public void anchor(WalkAnchor a) { n[0]++; }
            @Override public void item(io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem item, WalkAnchor parent, boolean mask) { n[1]++; }
        }, WalkMotion.NONE);
        return n;
    }

    @Test
    void aSmallRangeOpensOnlyTheLayersItTouches() {
        try (StandaloneHost v = new StandaloneHost(cards(), W, H, FontResolver.FALLBACK)) {
            v.ui().renderFrame(null, null, 0L);
            // 2 行目の 3 枚目のカード（x 108〜158, y 34〜64）の中だけ
            int[] one = composed(v, new float[]{120f, 40f, 140f, 60f});
            int[] view = composed(v, new float[]{0f, 0f, W, H});
            assertTrue(one[0] <= 6, "範囲にかかる層だけを開く（チャンクの 32 枚を開かない）: " + one[0]);
            assertTrue(view[0] > 40, "ビューポートは見えるカードを全部開く: " + view[0]);
        }
    }

    /** 1 枚のカードを変えたフレームの差分の描き直しは、範囲を絞らずに初めから描いた絵と同じ。 */
    @Test
    void partialRepaintOfOneCardMatchesAFreshFrame() {
        try (StandaloneHost v = new StandaloneHost(cards(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).clearColor(0xFFFFFFFF)) {
            v.frame(1000, b, true);
            ((HtmlElement) v.root().getNodeById("c9")).setAttribute("style", "background:#2a2;opacity:.5");
            v.frame(1016, b, true);
            assertTrue(b.partialFrames() > 0, "2 枚目は差分の描き直し");
            int[] partial = b.pixmap().pixels().clone();
            try (StandaloneHost f = new StandaloneHost(cards("background:#2a2;opacity:.5"), W, H, FontResolver.FALLBACK);
                 SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f).clearColor(0xFFFFFFFF)) {
                f.frame(1000, fresh, true);
                assertArrayEquals(fresh.pixmap().pixels(), partial, "差分の描き直し = 初めから描いた絵");
            }
        }
    }
}
