package io.github.bulixengine.test_support.renderer_checks;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

/**
 * BX-275 の番人の手順（GL の {@code GpuPartialRepaintTest} と Vulkan の {@code VkPartialRepaintTest}〔{@code :core-vulkan}〕が共に使う）:
 * GPU の描画器が範囲の鋏で描いた画素（前のフレームの画素を残す）と、同じフレームを新しい GPU の描画器で全面に描いた画素を毎フレーム比べる。
 * 文書を変える手順（{@link #script}。BX-313I）は CPU の描画器にも使う。
 */
public final class PartialRepaintCheck {
    private PartialRepaintCheck() { }

    /** 描画器を作る口（幅・高さ・画素比）。 */
    public interface Maker {
        RenderBackend make(int w, int h, float dpr);
    }

    /** {@code frames} フレームを {@code step} ms ずつ進めて描き、毎フレーム全面に描いた画素と比べる。 */
    public static void check(String html, int w, int h, float dpr, int frames, long step, Maker maker) {
        try (Twin twin = new Twin(w, h, dpr, maker);
             StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertTrue(twin.frames >= frames, "比べたフレームが少ない: " + twin.frames);
        }
    }

    /**
     * 文書の変更の手順 {@code steps} を 1 つずつ行って 1 フレームずつ描き（BX-313I）、毎フレーム新しい描画器で全面に描いた画素と比べる（違えば落とす）。
     * 最初のフレームの後で全面に描いたフレームの理由（{@link io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage.Rects#fullReason}）の列を返す。
     */
    public static java.util.List<String> script(String html, int w, int h, float dpr, java.util.List<java.util.function.Consumer<StandaloneHost>> steps,
                                                Maker maker) {
        return script(html, w, h, dpr, steps, maker, 0);
    }

    /**
     * {@code rounding} は 1 チャンネルに許す差。実機の GPU と CPU の描画器は 0。GPU の口を CPU で動かす Mesa の llvmpipe・lavapipe は 1:
     * 2 色をちょうど半分ずつ混ぜる画素（{@code #999} と {@code #eee} の境目なら 195.5）の丸めが、描く範囲の始まりに依って上下に割れる（BX-372）。
     */
    public static java.util.List<String> script(String html, int w, int h, float dpr, java.util.List<java.util.function.Consumer<StandaloneHost>> steps,
                                                Maker maker, int rounding) {
        try (Twin twin = new Twin(w, h, dpr, maker, rounding);
             StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            long t = 10_000L;
            v.frame(t += 16, twin, true);
            v.frame(t += 16, twin, true);
            twin.fullReasons.clear();
            for (java.util.function.Consumer<StandaloneHost> step : steps) {
                step.accept(v);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertTrue(twin.frames >= steps.size() + 2, "比べたフレームが少ない: " + twin.frames);
            return java.util.List.copyOf(twin.fullReasons);
        }
    }

    /** 範囲で描く GPU の描画器と、同じフレームを新しい GPU の描画器で全面に描いた画素を比べる受け手。 */
    public static final class Twin implements RenderBackend {
        public final RenderBackend partial;
        final Maker maker;
        final int w, h;
        final float dpr;
        final int rounding;
        public final StringBuilder report = new StringBuilder();
        /** 全面に描いたフレームの理由。 */
        final java.util.List<String> fullReasons = new java.util.ArrayList<>();
        int frames;

        public Twin(int w, int h, float dpr, Maker maker) {
            this(w, h, dpr, maker, 0);
        }

        Twin(int w, int h, float dpr, Maker maker, int rounding) {
            this.rounding = rounding;
            this.w = w;
            this.h = h;
            this.dpr = dpr;
            this.maker = maker;
            this.partial = maker.make(w, h, dpr);
        }

        @Override
        public PreparedFrame prepare(RenderFrame f) { return partial.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            partial.render(p);
            PreparedFrame d = p.inner() != null ? p.inner() : p; // GPU の描画器は CPU の走査の準備を中に持つ
            if (d.damage() == null || d.damage().full()) fullReasons.add(d.damage() == null ? "full" : d.damage().fullReason());
            Pixmap got = partial.pixmap().copy();
            try (RenderBackend fresh = maker.make(w, h, dpr)) {
                fresh.render(fresh.prepare(p.frame())); // 新しい描画器の最初のフレームは全面（同じ時刻なので補間の状態は進まない）
                Pixmap want = fresh.pixmap();
                int diff = 0, first = -1, max = 0;
                for (int y = 0; y < want.height(); y++) {
                    for (int x = 0; x < want.width(); x++) {
                        int a = want.get(x, y), b = got.get(x, y);
                        if (a == b) continue;
                        int gap = 0;
                        for (int sh = 0; sh < 32; sh += 8) gap = Math.max(gap, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
                        if (gap <= rounding) continue;
                        if (diff++ == 0) first = y * want.width() + x;
                        max = Math.max(max, gap);
                    }
                }
                if (diff > 0) {
                    report.append("\n  frame ").append(frames).append(" t=").append(p.frame().nowMs()).append(": ").append(diff)
                            .append(" 画素が全面描画と違う（最大差 ").append(max).append("・最初は ").append(first % want.width()).append(',')
                            .append(first / want.width())
                            .append(String.format(" の全面 %08x・範囲 %08x）", want.pixels()[first], got.pixels()[first]));
                }
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return partial.pixmap(); }
        @Override public float devicePixelRatio() { return dpr; }
        @Override public void close() { partial.close(); }
    }
}
