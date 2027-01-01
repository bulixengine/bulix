package io.github.bulixengine.host.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

/** ビューの組み立ての資源・翻訳の差し込み（{@code View.Builder#resources}・{@code i18n}）。ビューの外の文脈を書き換えない。 */
class ViewBuilderResourcesTest {

    /** Builder の翻訳・リソースの差し込みは文脈を書き換えるので、終わったら元に戻す。 */
    private static void withRestoredHost(Runnable body) {
        var ctx = io.github.bulixengine.core.l5_host.engine_context.EngineContext.global();
        var before = ctx.host();
        try {
            body.run();
        } finally {
            ctx.updateHost(h -> before);
        }
    }

    @Test
    void builderResourcesSuppliesStylesheetsAndFallsBackToTheDefaultWhenNull() {
        withRestoredHost(() -> {
            String html = "<html><head><link rel='stylesheet' href='spi-theme.css'><link rel='stylesheet' href='absent.css'></head>"
                    + "<body style='margin:0'><div></div></body></html>";
            try (View s = BulixEngine.html(html).size(60, 40).clearColor(0xFFFFFFFF)
                    .resources(name -> name.equals("spi-theme.css") ? "div{width:30px;height:20px;background:#0000ff}" : null)
                    .build()) {
                s.frame(0, true);
                int[] px = s.pixels();
                assertEquals(0xFF0000FF, px[10 * s.pixelWidth() + 10], "差し込んだ CSS が効く");
                assertEquals(0xFFFFFFFF, px[35 * s.pixelWidth() + 50]);
            }
        });
    }

    private static long ink(String translation) {
        long[] sum = {0};
        withRestoredHost(() -> {
            String html = "<html><body style='margin:0'><div data-i18n='spi.k' style='font-size:20px;color:#000'>key</div></body></html>";
            try (View s = BulixEngine.html(html).size(200, 40).clearColor(0xFFFFFFFF)
                    .i18n(key -> key.equals("spi.k") ? translation : key)
                    .build()) {
                s.frame(0, true);
                for (int px : s.pixels()) if ((px & 0xFFFFFF) != 0xFFFFFF) sum[0]++;
            }
        });
        return sum[0];
    }

    @Test
    void builderI18nResolvesTranslationKeys() {
        long wide = ink("MMMMMMMM");
        long none = ink("");
        assertTrue(wide > none + 50, "翻訳の結果が文字として描かれる: wide=" + wide + " none=" + none);
    }
}
