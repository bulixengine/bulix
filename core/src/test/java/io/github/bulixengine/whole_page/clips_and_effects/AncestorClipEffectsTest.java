package io.github.bulixengine.whole_page.clips_and_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ①: グループの効果の出力は祖先の切り抜き（{@code overflow} と角丸）の中にだけ重なる（CSS Overflow 3 §3・Filter Effects 2 §3）。
 * 層の中身は項目ごとに祖先の切り抜きで切られていたが、{@code filter} でぼかして外へ広がった画素と、{@code backdrop-filter} で加工して貼った背景は
 * 切り抜きを受けずに重なっていた（WPT {@code backdrop-filter-nested-border-radius-clip-2} の角の黒・ぼかしの漏れ）。
 */
class AncestorClipEffectsTest {
    private static final int W = 240, H = 140, WHITE = 0xFFFFFFFF;
    private static final String BASE = "<style>html,body{margin:0;background:#fff}</style>";

    /** WPT backdrop-filter-nested-border-radius-clip-2 と同じ形: 外側の楕円の角の外（内側の箱の矩形の中）は背景の白のまま。 */
    @Test
    void backdropFilterStaysInsideTheAncestorRoundedClip() {
        int[] px = render(BASE + "<style>#outer{position:relative;width:200px;height:100px;padding:10px;border-radius:100px;overflow:hidden;"
                + "background:#66ccff}#inner{position:relative;width:100%;height:100%;border-radius:10px;overflow:hidden}"
                + "#src{width:100%;height:100%;background:rgb(255,127,255)}"
                + "#bf{position:absolute;top:0;right:0;width:100%;height:100%;backdrop-filter:invert(1)}</style>"
                + "<div id=outer><div id=inner><div id=src></div><div id=bf></div></div></div>");
        assertEquals(WHITE, px[12 * W + 12], "外側の楕円の角の外: 加工した背景（白の反転 = 黒）を貼らない");
        assertEquals(WHITE, px[(H - 13) * W + 12]);
        assertEquals(0xFF008000, px[60 * W + 110] | 0xFF000000, "箱の中は反転した背景（ピンクの反転 = 緑）");
    }

    /** {@code overflow: hidden} の親の中のぼかし: ぼかしの広がりは親の箱の外へ漏れない。 */
    @Test
    void blurredContentDoesNotLeakOutOfTheOverflowClip() {
        int[] px = render(BASE + "<div style='position:absolute;left:60px;top:40px;width:80px;height:60px;overflow:hidden'>"
                + "<div style='width:80px;height:60px;background:#000;filter:blur(8px)'></div></div>");
        assertEquals(WHITE, px[70 * W + 55], "親の左の外");
        assertEquals(WHITE, px[35 * W + 100], "親の上の外");
        assertEquals(WHITE, px[70 * W + 145], "親の右の外");
        assertTrue((px[70 * W + 100] & 0xFF) < 0x40, "親の中はぼかした黒");
    }

    /** 角丸の {@code overflow: hidden} の中のぼかし: 角の外へ漏れない。 */
    @Test
    void blurredContentStaysInsideTheRoundedClip() {
        int[] px = render(BASE + "<div style='position:absolute;left:60px;top:20px;width:100px;height:100px;border-radius:50px;overflow:hidden'>"
                + "<div style='width:100px;height:100px;background:#000;filter:blur(4px)'></div></div>");
        assertEquals(WHITE, px[70 * W + 57], "円の外（左の外）");
        assertEquals(WHITE, px[23 * W + 63], "円の外（左上の角）");
        assertEquals(WHITE, px[116 * W + 156], "円の外（右下の角）");
        assertTrue((px[70 * W + 110] & 0xFF) < 0x20, "円の中はぼかした黒");
    }

    /**
     * WPT filter-ancestor-border-radius-overflow-hidden-border の形: 恒等のフィルターの層は、無い場合と画素まで同じ。中の項目が祖先の角丸を掛けた上に
     * 層も重ねるときに掛けると、角の縁の覆い率が 2 乗になって枠線の縁が薄くなる（層が掛ける連鎖は中の項目が掛けない）。
     */
    @Test
    void anIdentityFilterInsideARoundedClipDoesNotClipTwice() {
        String style = "<style>.outer{overflow:hidden;border-radius:10px}.inner{height:40px;overflow:hidden;border-radius:5px;border:3px solid blue}"
                + ".f{filter:brightness(1)}</style>";
        int[] plain = render(BASE + style + "<div class=outer><div class=inner></div></div>");
        int[] filtered = render(BASE + style + "<div class=outer><div class='inner f'></div></div>");
        for (int i = 0; i < W * H; i++) {
            assertEquals(plain[i], filtered[i], "(" + i % W + "," + i / W + ")");
        }
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
