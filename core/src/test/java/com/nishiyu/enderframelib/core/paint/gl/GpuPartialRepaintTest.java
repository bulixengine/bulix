package com.nishiyu.enderframelib.core.paint.gl;

import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gpu.ScatteredMotion;
import com.nishiyu.enderframelib.core.paint.vulkan.VkRenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * M3e-7（計画書 §1.14 決定 BQ）の番人: GPU の描画器が範囲の鋏で描いた画素（前のフレームの画素を残す）と、同じフレームを新しい GPU の描画器で
 * 全面に描いた画素が、時刻を進めるフレームごとに全画素で一致すること。文書はゲーム内の板で重かった {@code animation_test.html}（変形・不透明度・色の
 * キーフレームとトランジション）と、入れ子の補間・不透明度の層・ぼかしの層の中で動く部品。M3e-8: 範囲が離れた塊の鋏になる場面
 * （{@link ScatteredMotion}）を GL と Vulkan で。範囲で描いたこと自体は {@code GpuPartialRepaintRecordingTest}。
 */
class GpuPartialRepaintTest {
    private static final Path FIXTURES = Path.of("mod/src/main/resources/data/enderframelib/enderframe_ui");

    private static void requireGl() {
        try (GlRenderBackend g = LwjglGl.backend(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @Test
    void animationLabMatchesAFullRepaintEveryFrame() throws IOException {
        requireGl();
        String html = Files.readString(FIXTURES.resolve("animation_test.html"), StandardCharsets.UTF_8);
        check(html, 1152, 768, 2f, 10, 33);
    }

    @Test
    void nestedMotionInsideLayersMatchesAFullRepaint() {
        requireGl();
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}"
                + "@keyframes a{from{transform:translateX(0)}to{transform:translateX(80px)}}"
                + "@keyframes b{from{transform:rotate(0deg) scale(1)}to{transform:rotate(90deg) scale(.6)}}"
                + "@keyframes p{0%,100%{opacity:1}50%{opacity:.25}}"
                + "#outer{position:absolute;left:20px;top:40px;width:200px;height:120px;background:#ddf;animation:a 600ms infinite alternate}"
                + "#inner{margin:20px;width:80px;height:50px;background:#c33;color:#fff;animation:b 450ms infinite alternate}"
                + "#fade{position:absolute;left:250px;top:30px;width:110px;height:70px;background:#393;border-radius:10px;animation:p 700ms infinite}"
                + "#fade i{display:block;margin:8px;width:40px;height:20px;background:#fff;animation:a 500ms infinite alternate}"
                + "#blur{position:absolute;left:30px;top:190px;width:160px;height:80px;filter:blur(3px)}"
                + "#blur i{display:block;width:40px;height:40px;background:#36c;animation:a 550ms infinite alternate}"
                + "#o{position:absolute;left:280px;top:220px;width:80px;height:40px;background:#36c}</style>"
                + "<div id=outer>outer text<div id=inner>inner</div></div><div id=fade><i></i></div><div id=blur><i></i></div><div id=o></div>";
        check(html, 400, 300, 1f, 16, 23);
    }

    /** M3e-8: 範囲が離れた塊の鋏になる場面（{@link ScatteredMotion}）。GL と Vulkan（装置が描く命令を鋏の矩形ごとに繰り返す）。 */
    @Test
    void scatteredMotionAcrossScissorRectsMatchesAFullRepaint() {
        requireGl();
        check(ScatteredMotion.HTML, ScatteredMotion.W, ScatteredMotion.H, 1.5f, 14, 29);
    }

    @Test
    void scatteredMotionMatchesAFullRepaintOnVulkan() {
        try (VkRenderBackend v = new VkRenderBackend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        check(ScatteredMotion.HTML, ScatteredMotion.W, ScatteredMotion.H, 1.5f, 14, 29, VkRenderBackend::new);
    }

    /** 描画器を作る口（幅・高さ・画素比）。 */
    private interface Maker {
        RenderBackend make(int w, int h, float dpr);
    }

    private static void check(String html, int w, int h, float dpr, int frames, long step) {
        check(html, w, h, dpr, frames, step, LwjglGl::backend);
    }

    private static void check(String html, int w, int h, float dpr, int frames, long step, Maker maker) {
        try (Twin twin = new Twin(w, h, dpr, maker);
             StandaloneHost v = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            long t = 10_000L;
            for (int i = 0; i < frames; i++) v.frame(t += step, twin, true);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertTrue(twin.frames >= frames, "比べたフレームが少ない: " + twin.frames);
        }
    }

    /** 範囲で描く GPU の描画器と、同じフレームを新しい GPU の描画器で全面に描いた画素を比べる受け手。 */
    private static final class Twin implements RenderBackend {
        final RenderBackend partial;
        final Maker maker;
        final int w, h;
        final float dpr;
        final StringBuilder report = new StringBuilder();
        int frames;

        Twin(int w, int h, float dpr, Maker maker) {
            this.w = w;
            this.h = h;
            this.dpr = dpr;
            this.maker = maker;
            this.partial = maker.make(w, h, dpr);
        }

        @Override
        public PreparedFrame prepare(com.nishiyu.enderframelib.core.paint.RenderFrame f) { return partial.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            partial.render(p);
            Pixmap got = partial.pixmap().copy();
            try (RenderBackend fresh = maker.make(w, h, dpr)) {
                fresh.render(fresh.prepare(p.frame())); // 新しい描画器の最初のフレームは全面（同じ時刻なので補間の状態は進まない）
                Pixmap want = fresh.pixmap();
                int diff = 0, first = -1, max = 0;
                for (int y = 0; y < want.height(); y++) {
                    for (int x = 0; x < want.width(); x++) {
                        int a = want.get(x, y), b = got.get(x, y);
                        if (a == b) continue;
                        if (diff++ == 0) first = y * want.width() + x;
                        for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
                    }
                }
                if (diff > 0) {
                    report.append("\n  frame ").append(frames).append(" t=").append(p.frame().nowMs()).append(": ").append(diff)
                            .append(" 画素が全面描画と違う（最大差 ").append(max).append("・最初は ").append(first % want.width()).append(',')
                            .append(first / want.width()).append('）');
                }
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return partial.pixmap(); }
        @Override public float devicePixelRatio() { return dpr; }
        @Override public void close() { partial.close(); }
    }
}
