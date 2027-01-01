package io.github.bulixengine.demo.svgimage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * デモ {@link SvgImageApp} の頁を窓なしで開く: 頁のフォルダのファイルの画像（PNG・EXIF の向きつき JPEG・SVG）を {@code <image>} が描き、「試す」の
 * ボタンが属性を書き換えて描き直す（揃えと slice・画像の差し替え・向き・回転のタイマー）。
 */
class SvgImageAppTest {
    private static final int W = 1140, H = 3400;
    /** 「試す」の svg の背景（{@code #0b0e14}）。 */
    private static final int SVG_BG = 0xFF0B0E14;

    @Test
    void thePlaygroundButtonsRewriteAndRedrawTheImage() throws Exception {
        Path page = Path.of(SvgImageApp.PAGE);
        try (StandaloneHost view = new StandaloneHost(Files.readString(page), W, H);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            ImageProvider.Web images = ImageProvider.web(page.toAbsolutePath().getParent());
            view.images(images);
            cpu.images(images);
            SvgImageApp.wire(view);
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            view.clock(clock);
            frame(view, cpu, clock);
            var doc = view.document();
            Element image = doc.getElementById("play");
            DOMRect svg = doc.getElementById("playsvg").getBoundingClientRect();
            // 400×180 の枠に 3:2 の写真を meet: 幅 270 を中央（x 145..415）に置き、枠の左右（80..145）は背景のまま
            int[] letterbox = {(int) svg.getX() + 100, (int) svg.getY() + 130};
            int[] inside = {(int) svg.getX() + 280, (int) svg.getY() + 130};
            assertEquals(SVG_BG, pixel(cpu, letterbox), "meet の左の余白は背景");
            assertNotEquals(SVG_BG, pixel(cpu, inside), "photo.png を頁のフォルダから読んで描く");

            click(view, cpu, clock, button(doc, "#mode", "slice"));
            assertEquals("xMidYMid slice", image.getAttribute("preserveAspectRatio"));
            assertNotEquals(SVG_BG, pixel(cpu, letterbox), "slice は枠を覆う");

            click(view, cpu, clock, button(doc, "#src", "orient-6.jpg"));
            assertEquals("orient-6.jpg", image.getAttribute("href"));
            assertNotEquals(SVG_BG, pixel(cpu, inside), "向きつきの JPEG も描く");
            click(view, cpu, clock, doc.getElementById("orient"));
            assertTrue(image.getAttribute("style").contains("image-orientation: none"));

            click(view, cpu, clock, doc.getElementById("spin"));
            for (int i = 0; i < 10; i++) {
                clock.advanceMillis(16);
                view.frame(clock.millis(), cpu, false);
            }
            assertTrue(image.getAttribute("transform").startsWith("rotate("), "タイマーが回転を書く");
            click(view, cpu, clock, doc.getElementById("spin"));
            assertFalse(image.hasAttribute("transform"), "止めると正立へ戻す");
        }
    }

    @Test
    void theWheelScrollsThePageInTheWindowSize() throws Exception {
        Path page = Path.of(SvgImageApp.PAGE);
        try (StandaloneHost view = new StandaloneHost(Files.readString(page), SvgImageApp.WIDTH, SvgImageApp.HEIGHT);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(SvgImageApp.WIDTH, SvgImageApp.HEIGHT, 1f)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            view.clock(clock);
            view.frame(clock.millis(), cpu, true);
            view.mouseMove(SvgImageApp.WIDTH / 2.0, SvgImageApp.HEIGHT / 2.0);
            assertTrue(view.scroll(0, -3), "頁のどこでもホイールを受ける（窓より長い文書の全体がスクロールする。BX-356 で窓を覆う箱を外した）");
            for (int i = 0; i < 40; i++) {
                clock.advanceMillis(16);
                view.frame(clock.millis(), cpu, true);
            }
            assertTrue(view.document().getDefaultView().getScrollY() > 0, "下へ動く");
            assertEquals(view.document().getDefaultView().getScrollY(), view.document().getScrollingElement().getScrollTop(), 0.01f, "scrollingElement の量と同じ");
        }
    }

    private static Element button(io.github.bulixengine.api.dom.Document doc, String group, String value) {
        return doc.querySelector(group + " button[data-v='" + value + "']");
    }

    private static void click(StandaloneHost view, SoftwareRenderBackend cpu, Clock.Manual clock, Element target) {
        DOMRect r = target.getBoundingClientRect();
        view.mouseMove(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2);
        view.mouseButton(true, 0);
        view.mouseButton(false, 0);
        for (int i = 0; i < 2; i++) { // 1 つめのフレームでクリックを配り、書き換えた属性は次のフレームで描く
            clock.advanceMillis(16);
            frame(view, cpu, clock);
        }
    }

    /** 頁のフォルダの画像（背景で読む。BX-396）が揃うまで描く。 */
    private static void frame(StandaloneHost view, SoftwareRenderBackend cpu, Clock.Manual clock) {
        view.frame(clock.millis(), cpu, true);
        while (view.settleImages()) view.frame(clock.millis(), cpu, true);
    }

    private static int pixel(SoftwareRenderBackend cpu, int[] at) {
        return cpu.pixmap().getStraight(at[0], at[1]);
    }
}
