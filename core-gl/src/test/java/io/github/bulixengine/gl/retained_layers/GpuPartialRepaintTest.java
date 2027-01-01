package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.test_support.TestDocuments;

import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ScatteredMotion;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.ScatteredMotion;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-275（計画書 §1.14 決定 BQ）の番人: GPU の描画器が範囲の鋏で描いた画素（前のフレームの画素を残す）と、同じフレームを新しい GPU の描画器で
 * 全面に描いた画素が、時刻を進めるフレームごとに全画素で一致すること。文書はゲーム内の板で重かった {@code animation_test.html}（変形・不透明度・色の
 * キーフレームとトランジション）と、入れ子の補間・不透明度の層・ぼかしの層の中で動く部品。BX-276: 範囲が離れた塊の鋏になる場面
 * （{@link ScatteredMotion}）を GL で（Vulkan は {@code :core-vulkan}）。範囲で描いたこと自体は {@code GpuPartialRepaintRecordingTest}。
 */
class GpuPartialRepaintTest {
    private static final Path FIXTURES = TestDocuments.DIR;

    private static void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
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

    /** BX-276: 範囲が離れた塊の鋏になる場面（{@link ScatteredMotion}）。Vulkan は {@code :core-vulkan} の {@code VkPartialRepaintTest}。 */
    @Test
    void scatteredMotionAcrossScissorRectsMatchesAFullRepaint() {
        requireGl();
        check(ScatteredMotion.HTML, ScatteredMotion.W, ScatteredMotion.H, 1.5f, 14, 29);
    }

    /**
     * BX-322: 部品が 2 つの不透明度のグループ（角丸の背景と中の箱）の角に、動く部品がかかる。描き直す範囲が中の箱を飛ばしても、グループを層にするかは
     * シーンの値で決まり、全面の描画と同じ形で描く（以前は範囲で見えた部品の数で決め、部分の描き直しだけが不透明度を項目へ掛け、角の画素が 1 違った）。
     */
    @Test
    void groupWithItemsOutsideTheRepaintMatchesAFullRepaint() {
        requireGl();
        StringBuilder b = new StringBuilder("<style>body{margin:0;background:#eef}"
                + "@keyframes a{from{transform:translate(0,0)}to{transform:translate(14px,9px)}}"
                + "#l{display:flex;flex-wrap:wrap;gap:6px;padding:6px}"
                + ".c{width:46px;height:30px;background:#36c;opacity:.8;border-radius:4px}"
                + ".c i{display:block;margin:4px;width:20px;height:8px;background:#fff}"
                + ".d{position:absolute;left:300px;top:40px;width:24px;height:18px;background:#c63;animation:a 350ms infinite alternate}"
                + "</style><div id=l>");
        for (int i = 0; i < 13; i++) b.append("<div class=c><i></i></div>");
        b.append("</div><div class=d></div>");
        check(b.toString(), 400, 120, 1.5f, 12, 27);
    }

    /**
     * BX-313 ①: 包含ブロックとの間の重ねの文脈（不透明度が動く・{@code overflow: hidden}）の子に置いた絶対配置の箱は、重ねの文脈の枠の外でも
     * 部分の描き直しが全面の描画と同じ（重ねの文脈は子孫を枠で切らない。{@code SceneLayer#clipsDescendants}）。間のスクロールコンテナの中の箱も同じ。
     */
    @Test
    void routedAbsoluteBoxOutsideTheStackingContextMatchesAFullRepaint() {
        requireGl();
        String html = "<style>body{margin:0;background:#fff}@keyframes p{0%,100%{opacity:1}50%{opacity:.25}}"
                + "#h{animation:p 400ms infinite;overflow:hidden;width:30px;height:30px;background:#cdf}"
                + ".a{position:absolute;width:60px;height:40px;background:#36c}"
                + "#s{overflow:auto;width:120px;height:60px;margin-top:20px}#s>div{opacity:.6;height:300px}</style>"
                + "<div style='position:relative'><div id=h><div class=a style='left:90px;top:40px'></div></div>"
                + "<div id=s><div><div class=a style='left:200px;top:120px;background:#c63'></div></div></div></div>";
        check(html, 320, 220, 1.5f, 12, 37);
    }

    private static void check(String html, int w, int h, float dpr, int frames, long step) {
        PartialRepaintCheck.check(html, w, h, dpr, frames, step, GpuBackends::gl);
    }
}
