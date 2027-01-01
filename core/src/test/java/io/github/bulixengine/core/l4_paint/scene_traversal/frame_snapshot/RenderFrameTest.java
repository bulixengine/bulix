package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 描画器の口のフレームの値（BX-205。{@link RenderFrame}・{@link PreparedFrame}・{@code RenderBackend#prepare}）。
 *
 * <ul>
 *   <li>重ね描きは列の後ろに描き、シーンから組んだ部分の長さは列の長さ（重ね描きを列に足してシーンの部分を推定しない）。</li>
 *   <li>準備で比べる相手を 1 度だけ進め、変わらないフレームは描き直しが要らないと答える。</li>
 *   <li>最後に準備した値でない値（前に準備した値・2 度目の描画・準備しない描画）は全面を描き、画素は全面の描画と同じ。</li>
 * </ul>
 */
class RenderFrameTest {
    private static final int W = 240, H = 160;
    private static final String HTML = "<style>body{margin:0}#a{width:60px;height:20px;background:#3a3}#b{margin:8px;width:40px;height:30px;"
            + "background:#33a}</style><div id='a'></div><div id='b'></div><p>text</p>";

    private static RenderFrame frameOf(EngineView ui, DrawOps overlays, long now) {
        return ui.renderFrame(overlays, null, now);
    }

    private static int[] fullPixels(SoftwareRenderBackend b, RenderFrame f) {
        try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f)) {
            fresh.render(f); // 新しい描画器の最初のフレームは全面
            return fresh.pixmap().pixels().clone();
        }
    }

    @Test
    void overlaysAreTheOnlyContentOfAFrameWithoutAScene() {
        DrawOps o = new OverlayOps().rect("o", 9, 9, 5, 5, 0xFFFF0000).build();
        RenderFrame with = new RenderFrame(o, null, null, null, 5L);
        assertSame(o, with.overlays());
        assertFalse(with.isEmpty());
        assertTrue(RenderFrame.empty(0L).isEmpty(), "シーンも重ね描きも無いフレームは空");
        assertSame(DrawOps.EMPTY, RenderFrame.empty(0L).overlays());
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            b.render(with);
            assertEquals(0xFFFF0000, b.pixmap().getStraight(11, 11), "シーンの無いフレームは重ね描きを描く");
            assertEquals(0, b.pixmap().getStraight(20, 20) >>> 24);
        }
    }

    @Test
    void preparingAdvancesTheComparisonOnceAndUnchangedFramesNeedNoRepaint() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            long t = 1000;
            v.frame(t, b, true);
            RenderFrame f = frameOf(v.ui(), null, t += 16);
            assertNotNull(f.scene(), "ビューのフレームはシーンを持つ");
            PreparedFrame p = b.prepare(f);
            List<TestItem> drawn = io.github.bulixengine.test_support.page_samples.TestItems.drawn(f);
            assertFalse(drawn.isEmpty(), "シーンから描く項目がある");
            assertFalse(p.needsRepaint(), "何も変わらなければ描き直しは要らない");
            assertNotNull(p.damage());
            assertTrue(p.damage().isEmpty());
            assertSame(f, p.frame());

            TestItem paint = drawn.stream().filter(i -> i.type() != ElementType.NODE && i.width() > 0).findFirst().orElseThrow();
            RenderFrame withOverlay = frameOf(v.ui(), new OverlayOps().rect("ov_r", paint.x() + 90, paint.y() + 90, paint.width(),
                    paint.height(), 0xFF3366AA).build(), t += 16);
            PreparedFrame q = b.prepare(withOverlay);
            assertTrue(q.needsRepaint(), "重ね描きを足したら描く");
            long partial = b.partialFrames();
            b.render(q);
            assertEquals(partial + 1, b.partialFrames(), "準備した値の範囲だけを描く（重ね描きはシーンの外の範囲）");
            assertArrayEquals(fullPixels(b, withOverlay), b.pixmap().pixels(), "範囲だけ描いた画素 = 全面の描画");
        }
    }

    /** 中身の同じ重ね描き（毎フレーム組み直したキャレット・選択・変換中の文字）は、描き直さない。変わった・消えたときだけ前後の範囲を描く。 */
    @Test
    void anOverlayWithTheSameContentIsNotRepainted() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            long t = 1000;
            v.frame(t, b, true);
            b.render(frameOf(v.ui(), caret(9, "ab"), t += 16));
            PreparedFrame same = b.prepare(frameOf(v.ui(), caret(9, "ab"), t += 16));
            assertFalse(same.needsRepaint(), "組み直しただけの重ね描き");
            b.render(same);
            for (DrawOps next : new DrawOps[] {caret(12, "ab"), caret(12, "abc"), DrawOps.EMPTY, caret(9, "ab")}) {
                RenderFrame f = frameOf(v.ui(), next, t += 16);
                PreparedFrame p = b.prepare(f);
                assertTrue(p.needsRepaint(), "変わった重ね描き");
                b.render(p);
                assertArrayEquals(fullPixels(b, f), b.pixmap().pixels(), "範囲だけ描いた画素 = 全面の描画");
            }
        }
    }

    private static DrawOps caret(int x, String composing) {
        return new OverlayOps().rect("o_caret", x, 9, 2, 12, 0xFFFF0000).text("o_comp", 20, 9, 40, 12, composing, 0xFF00FF00, 10f).build();
    }

    @Test
    void staleOrReusedPreparedFramesArePaintedInFull() {
        try (StandaloneHost v = new StandaloneHost(HTML, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H)) {
            long t = 1000;
            v.frame(t, b, true);
            RenderFrame f1 = frameOf(v.ui(), null, t += 16);
            PreparedFrame older = b.prepare(f1);
            RenderFrame f2 = frameOf(v.ui(), null, t += 16);
            PreparedFrame newer = b.prepare(f2);
            long partial = b.partialFrames();
            // どちらも変わらないフレームで、準備の範囲は空。範囲を信じて描けば部分の描き直しに数えられる
            b.render(older); // 前に準備した値: 比べる相手は f2 まで進んでいるので、範囲を信じず全面
            assertEquals(partial, b.partialFrames(), "最後に準備した値でなければ全面");
            assertArrayEquals(fullPixels(b, f1), b.pixmap().pixels());
            b.render(newer); // 1 度目の render で最後の準備を捨てたので、これも全面
            assertEquals(partial, b.partialFrames(), "使った後の準備は信じない");
            assertArrayEquals(fullPixels(b, f2), b.pixmap().pixels());
            b.render(f2); // 準備して描く（変わらないので範囲は空。それでも画素は正しい）
            assertArrayEquals(fullPixels(b, f2), b.pixmap().pixels());
        }
    }
}
