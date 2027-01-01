package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.platform.window.WindowSpec;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-351（計画書 §1.8 の 重さ「高」の不具合）: 面の DPR は 1 つの口（{@link StandaloneHost#resize(int, int, float)}）でビューまで届き、描画器とビューで別々に持たない。
 * 公開 API の面・窓（モニターの移動を含む）で、{@code @media (resolution)} と画像の候補（{@code srcset}）が実際の DPR に従う（MOD は
 * {@code WebViewportDprTest}）。以前は {@code BulixEngine…devicePixelRatio(2)} の面で描画器だけが 2 を知り、ビューは 1 のままで
 * {@code @media (min-resolution: 1.5dppx)} が掛からなかった（窓も同じ）。
 */
class DevicePixelRatioTest {
    static final int RED = 0xFF0000, GREEN = 0x00FF00, BLUE = 0x0000FF;

    /** DPR 1.5 以上なら地が緑（未満は赤）。左上の 10px の画像は 1x が赤・2x が青。 */
    static final String PAGE = "<html><head><style>body{margin:0;background:#f00}"
            + "@media (min-resolution: 1.5dppx){body{background:#0f0}}</style></head><body>"
            + "<img srcset='" + png(0xFFFF0000) + " 1x, " + png(0xFF0000FF) + " 2x' style='display:block;width:10px;height:10px'>"
            + "</body></html>";

    /** 2×2 の単色の PNG の {@code data:} URI。 */
    static String png(int argb) {
        BufferedImage img = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** CSS px {@code (x, y)} の色（0xRRGGBB）。 */
    private static int at(View s, float dpr, int x, int y) {
        return s.pixels()[Math.round(y * dpr) * s.pixelWidth() + Math.round(x * dpr)] & 0xFFFFFF;
    }

    @Test
    void thePublicSurfaceAppliesItsRatioToMediaQueriesAndImageCandidates() {
        for (float dpr : new float[] {1f, 2f}) {
            try (View s = BulixEngine.html(PAGE).size(60, 40).devicePixelRatio(dpr).manualTime().build()) {
                s.frame(0, true);
                s.frame(16, true);
                assertEquals(dpr > 1.5f ? GREEN : RED, at(s, dpr, 40, 30), "DPR " + dpr + " の @media (resolution)");
                assertEquals(dpr > 1.5f ? BLUE : RED, at(s, dpr, 5, 5), "DPR " + dpr + " の srcset の候補");
            }
        }
    }

    @Test
    void theWindowFollowsTheScreenRatioIncludingAMoveToAnotherMonitor() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem system = new FakeWindowSystem(clock);
        try (WindowApp app = new WindowApp(system, clock)) {
            WindowedView win = app.open(WindowSpec.of("dpr", 60, 40).visible(false), new StandaloneHost(PAGE, 60, 40), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertEquals(RED, w.pixel(40, 30), "等倍の画面では掛からない");
            assertEquals(RED, w.pixel(5, 5));

            w.moveToScreen(2f);
            system.pollEvents();
            app.step();
            assertEquals(2f, win.view().ui().devicePixelRatio(), "窓の倍率がビューへ届く");
            assertEquals(GREEN, w.pixel(80, 60), "2 倍の画面へ移ると @media (resolution) が掛かる");
            assertEquals(BLUE, w.pixel(10, 10), "2 倍の画面へ移ると 2x の候補を描く");

            w.moveToScreen(1f);
            system.pollEvents();
            app.step();
            assertEquals(RED, w.pixel(40, 30), "等倍へ戻ると外れる");
            assertEquals(RED, w.pixel(5, 5));
        }
    }

    @Test
    void aWindowOpenedOnAHighDpiScreenStartsAtItsRatio() {
        Clock.Manual clock = new Clock.Manual();
        FakeWindowSystem system = new FakeWindowSystem(clock);
        system.screenScale = 2f;
        try (WindowApp app = new WindowApp(system, clock)) {
            app.open(WindowSpec.of("dpr", 60, 40).visible(false), new StandaloneHost(PAGE, 60, 40), null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            assertEquals(GREEN, w.pixel(80, 60));
            assertEquals(BLUE, w.pixel(10, 10));
        }
    }
}
