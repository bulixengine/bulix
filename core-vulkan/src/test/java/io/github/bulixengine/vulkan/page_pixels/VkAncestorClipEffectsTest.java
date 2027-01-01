package io.github.bulixengine.vulkan.page_pixels;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.CpuParity;
import io.github.bulixengine.vulkan.VkUnderTest;


import org.junit.jupiter.api.Test;

/**
 * BX-322 ① を Vulkan で（層のテクスチャの行の向きが GL と逆）: 祖先の切り抜きの中のぼかしと {@code backdrop-filter} の出力が、CPU と同じく
 * 切り抜きの中にだけ重なる（GL は {@code LwjglGlRenderBackendTest}、CPU の画素は {@code AncestorClipEffectsTest}）。
 */
class VkAncestorClipEffectsTest {
    private static final int W = 120, H = 80;

    @Test
    void backdropInsideAncestorRoundedClipsMatchesCpu() {
        VkUnderTest.VULKAN.require();
        assertMatches("<div style='position:relative;width:100px;height:50px;padding:5px;border-radius:50px;overflow:hidden;background:#66ccff'>"
                + "<div style='position:relative;width:100%;height:100%;border-radius:6px;overflow:hidden'>"
                + "<div style='width:100%;height:100%;background:rgb(255,127,255)'></div>"
                + "<div style='position:absolute;top:0;right:0;width:100%;height:100%;backdrop-filter:invert(1)'></div></div></div>");
    }

    @Test
    void blurInsideRoundedOverflowClipMatchesCpu() {
        VkUnderTest.VULKAN.require();
        assertMatches("<div style='position:absolute;left:10px;top:10px;width:60px;height:60px;border-radius:30px;overflow:hidden'>"
                + "<div style='width:60px;height:60px;background:#003366;filter:blur(4px)'></div></div>");
    }

    /** 切り抜きの中のぼかした混合の層を GPU で混ぜる（BX-313G。以前は CPU の層が透明と混ぜて黒い枠になった）。 */
    @Test
    void blendedBlurInsideRoundedOverflowClipMatchesCpu() {
        VkUnderTest.VULKAN.require();
        assertMatches("<div style='position:absolute;left:10px;top:10px;width:100px;height:60px;border-radius:20px;overflow:hidden;background:#214'>"
                + "<div style='position:absolute;left:20px;top:-4px;width:50px;height:50px;border-radius:50%;"
                + "background:radial-gradient(circle,#f39,rgba(255,51,153,0) 70%);filter:blur(6px);mix-blend-mode:screen'></div></div>");
    }

    /** 透明なページの上で、縁の丸めを除いて CPU と一致する。 */
    private static void assertMatches(String body) {
        CpuParity.assertSamePicture(VkUnderTest.VULKAN, "<html><body style='margin:0'>" + body + "</body></html>", W, H, 0, 8, 24);
    }
}
