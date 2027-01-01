package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l4_paint.software_renderer.MotionPartialRepaintTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * 背景を読む層（{@code backdrop-filter}）のあるシーン（BX-305。計画書 §3.5d）。
 *
 * <ul>
 *   <li>{@code backdrop-filter} のあるシーンでも動く層を保つ。根へ直に重ねる背景のフィルターは、描く順で前の段と保つ層を重ねた絵を読む
 *       （段の画素には今の段の中身しか無い）。保つ層が背景のフィルターの下を動けば、その要素を読む範囲ごと描き直す。</li>
 *   <li>差分のフレーム（層を保つ描画器も、保たない描画器も）は、背景を読む範囲のどこかが描き直す範囲に掛かれば読む範囲ごと描き直す（範囲の外の
 *       画素は要素より上の中身も含む前のフレームの絵なので読めない）。以前は補間が動けば根を全面にしていた。</li>
 *   <li>背景が不透明でない所を読んだ描画器は層を保つのをやめる（段へ貼った背景の絵を下の上へ重ねても同じ絵にならない）。</li>
 * </ul>
 */
class BackdropLayersTest {
    private static final int W = 400, H = 300;
    private static final String BASE = "<style>body{margin:0;background:#102;font:16px sans-serif}"
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(220px,40px)}}"
            + "@keyframes tint{from{color:#f00}to{color:#00f}}";
    /** 動く箱（保てる層）と、その上の曇りガラスの板（根へ直に重ねる背景のフィルター）と、離れた所の動かない板。 */
    private static final String FROSTED = BASE + ".m{position:absolute;left:20px;top:60px;width:60px;height:60px;background:#fe3;"
            + "animation:hop 1s linear infinite alternate}"
            + ".card{position:absolute;left:120px;top:40px;width:160px;height:120px;border-radius:18px;background:rgba(255,255,255,.08);"
            + "backdrop-filter:blur(8px)}"
            + ".far{position:absolute;left:20px;top:220px;width:120px;height:50px;background:rgba(255,255,255,.1);backdrop-filter:blur(4px)}"
            + "</style><div class=m></div><div class=card>glass</div><div class=far></div>";

    /** 曇りガラスの下を動く層を保ち、根を全面にせず、毎フレーム一から描いた絵と画素で一致する。 */
    @Test
    void movingLayerUnderAFrostedCardIsRetained() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer()) {
            assertPartialAndExact(twin, FROSTED, 24);
        }
        assertEquals(1, retainedCount(FROSTED), "曇りガラスの下を動く箱を保っていない");
    }

    /**
     * 板が読む背景は下の保つ層を含む: 層を保たない描き方（毎フレーム全てを描く）と同じ絵（層の画素を写す丸めの差だけ）。板の中の、動く箱を
     * ぼかした色も同じ。
     */
    @Test
    void theCardBlursTheRetainedLayerBelowIt() {
        int[] kept = frameAt(FROSTED, () -> new SoftwareRenderBackend(W, H, 1f).promoteByCost(false), 20);
        int[] plain = frameAt(FROSTED, () -> new SoftwareRenderBackend(W, H, 1f).retainLayers(false), 20);
        int worst = 0, yellow = 0;
        for (int y = 40; y < 160; y++) {
            for (int x = 120; x < 280; x++) {
                int a = kept[y * W + x], b = plain[y * W + x];
                for (int s = 0; s < 32; s += 8) worst = Math.max(worst, Math.abs(((a >>> s) & 0xFF) - ((b >>> s) & 0xFF)));
                if (((a >> 16) & 0xFF) > 0x60 && ((a >> 8) & 0xFF) > 0x60) yellow++;
            }
        }
        assertTrue(worst <= 3, "板の中の絵が層を保たない描き方と違う（最大 " + worst + "）");
        assertTrue(yellow > 200, "板が下の動く箱をぼかしていない（黄色の画素 " + yellow + "）");
    }

    /** 層を保たない描画器の差分のフレームも、背景を読む範囲ごと描き直して一から描いた絵と一致し、根を全面にしない（以前は全面）。 */
    @Test
    void plainPartialFramesRepaintTheWholeBackdropInput() {
        String html = BASE + ".m{position:absolute;left:20px;top:60px;width:60px;height:60px;background:#fe3;clip-path:inset(1px);"
                + "animation:hop 1s linear infinite alternate}"
                + ".card{position:absolute;left:120px;top:40px;width:160px;height:120px;background:rgba(255,255,255,.08);backdrop-filter:blur(8px)}"
                + "</style><div class=m></div><div class=card></div>";
        try (PlainTwin twin = new PlainTwin(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000, full = 0;
            for (int i = 0; i < 24; i++) {
                if (i == 4) full = twin.partial.fullFrames();
                clock.advanceMillis(16);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertEquals(0, twin.partial.fullFrames() - full, "動くフレームで根を全面で描き直した");
        }
    }

    /** 層を保たない描画器の差分のフレームを、毎フレーム新しい描画器で一から描いた絵と比べる受け手。 */
    private static final class PlainTwin implements RenderBackend {
        final SoftwareRenderBackend partial = new SoftwareRenderBackend(W, H, 1f).retainLayers(false);
        final StringBuilder report = new StringBuilder();
        int frames;

        @Override public PreparedFrame prepare(RenderFrame f) { return partial.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            partial.render(p);
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f).retainLayers(false)) {
                fresh.render(fresh.prepare(p.frame()));
                int d = diff(partial.pixmap().pixels(), fresh.pixmap().pixels());
                if (d > 0) report.append("\n  frame ").append(frames).append(": ").append(d).append(" 画素が全面描画と違う")
                        .append(box(partial.pixmap().pixels(), fresh.pixmap().pixels()));
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return partial.pixmap(); }
        @Override public float devicePixelRatio() { return 1f; }
        @Override public void close() { partial.close(); }
    }

    /** 下で何も動かない板は、離れた所が動くフレームで描かない（背景のフィルターをかけない）。 */
    @Test
    void stillCardsAwayFromMotionAreNotRepainted() {
        int[] backdrops = {0};
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(BASE + ".m{position:absolute;left:20px;top:200px;width:40px;height:40px;background:#fe3;"
                     + "animation:tint 1s infinite alternate}"
                     + ".card{position:absolute;left:200px;top:20px;width:160px;height:120px;background:rgba(255,255,255,.08);"
                     + "backdrop-filter:blur(8px)}</style><div class=m>x</div><div class=card></div>", W, H, FontResolver.FALLBACK)) {
            be.probe().attach(new RasterProbe.Sink() {
                @Override public void op(Op op) { }
                @Override public void layer(RasterProbe.Layer kind, int[] region) { if (kind == RasterProbe.Layer.BACKDROP) backdrops[0]++; }
            });
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000;
            for (int i = 0; i < 12; i++) {
                if (i == 4) backdrops[0] = 0;
                clock.advanceMillis(16);
                v.frame(t += 16, be, true);
            }
        }
        assertEquals(0, backdrops[0], "離れた所の色が変わるフレームで板の背景のフィルターをかけた");
    }

    /** 背景が透明なページ（塗りの色も透明）では、層を保つのをやめて、層を保たない描き方と同じ絵にする。 */
    @Test
    void aTransparentBackdropStopsRetainingLayers() {
        String html = FROSTED.replace("body{margin:0;background:#102;", "body{margin:0;");
        int[] kept = frameAt(html, () -> new SoftwareRenderBackend(W, H, 1f).promoteByCost(false), 12);
        int[] plain = frameAt(html, () -> new SoftwareRenderBackend(W, H, 1f).retainLayers(false), 12);
        assertEquals(0, diff(kept, plain), "透明な背景の上の背景のフィルターが層を保たない描き方と違う");
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, be, true);
            assertTrue(be.retainer().afford(v.ui().propertyTrees().transform.layers()).isEmpty(), "透明な背景を読んだ後も層を保つ");
        }
    }

    /** showcase そのもの（{@code backdrop-filter} 込み）: 層を保ち、動くフレームで根を全面で描かず、毎フレーム一から描いた絵と画素で一致する。 */
    @Test
    void showcaseWithBackdropKeepsLayers() throws Exception {
        String html = java.nio.file.Files.readString(java.nio.file.Path.of("core/src/test/fixtures/resources/documents/demo-showcase.html"),
                java.nio.charset.StandardCharsets.UTF_8);
        try (MotionPartialRepaintTest.Twin twin = new MotionPartialRepaintTest.Twin()) {
            assertPartialAndExact(twin, html, 16);
        }
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, be, true);
            Layerization wanted = v.ui().propertyTrees().transform.layers();
            assertTrue(v.ui().scene().root.backdropBelow(), "showcase に backdrop-filter が無い");
            assertTrue(be.retainer().afford(wanted).size() >= 10, "showcase の層を保っていない: " + be.retainer().afford(wanted).size());
        }
    }

    // ---- 補助 ----

    /** 毎フレーム一から描いた絵と画素で一致し、温まった後は根を全面で描かない。 */
    private static void assertPartialAndExact(MotionPartialRepaintTest.Twin twin, String html, int frames) {
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000, full = 0;
            for (int i = 0; i < frames; i++) {
                if (i == 4) full = twin.partial.fullFrames();
                clock.advanceMillis(16);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertEquals(0, twin.partial.fullFrames() - full, "動くフレームで根を全面で描き直した");
        }
    }

    /** {@code frames} フレーム目の絵（同じ時刻の列で描く）。 */
    private static int[] frameAt(String html, Supplier<SoftwareRenderBackend> backend, int frames) {
        try (SoftwareRenderBackend be = backend.get(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000;
            for (int i = 0; i < frames; i++) {
                clock.advanceMillis(16);
                v.frame(t += 16, be, true);
            }
            return be.pixmap().pixels().clone();
        }
    }

    /** 保つ層の数（費用に依らない）。 */
    private static int retainedCount(String html) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, be, true);
            return be.retainer().afford(v.ui().propertyTrees().transform.layers()).size();
        }
    }

    /** 違う画素の外接矩形と、成分の差の最大（報告）。 */
    private static String box(int[] a, int[] b) {
        int x0 = W, y0 = H, x1 = -1, y1 = -1, worst = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] == b[i]) continue;
            x0 = Math.min(x0, i % W);
            x1 = Math.max(x1, i % W);
            y0 = Math.min(y0, i / W);
            y1 = Math.max(y1, i / W);
            for (int s = 0; s < 32; s += 8) worst = Math.max(worst, Math.abs(((a[i] >>> s) & 0xFF) - ((b[i] >>> s) & 0xFF)));
        }
        return "（" + x0 + "," + y0 + "–" + x1 + "," + y1 + " 最大 " + worst + "）";
    }

    private static int diff(int[] a, int[] b) {
        int d = 0;
        for (int i = 0; i < a.length; i++) if (a[i] != b[i]) d++;
        return d;
    }
}
