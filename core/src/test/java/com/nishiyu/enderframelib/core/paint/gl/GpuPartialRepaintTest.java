package com.nishiyu.enderframelib.core.paint.gl;

import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;

import com.nishiyu.enderframelib.core.paint.gpu.PartialRepaintCheck;
import com.nishiyu.enderframelib.core.paint.gpu.ScatteredMotion;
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
 * （{@link ScatteredMotion}）を GL で（Vulkan は {@code :core-vulkan}）。範囲で描いたこと自体は {@code GpuPartialRepaintRecordingTest}。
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

    /** M3e-8: 範囲が離れた塊の鋏になる場面（{@link ScatteredMotion}）。Vulkan は {@code :core-vulkan} の {@code VkPartialRepaintTest}。 */
    @Test
    void scatteredMotionAcrossScissorRectsMatchesAFullRepaint() {
        requireGl();
        check(ScatteredMotion.HTML, ScatteredMotion.W, ScatteredMotion.H, 1.5f, 14, 29);
    }

    private static void check(String html, int w, int h, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, w, h, dpr, frames, step, LwjglGl::backend);
    }
}
