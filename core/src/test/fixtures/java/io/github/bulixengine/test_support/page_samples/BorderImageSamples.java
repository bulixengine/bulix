package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;
import java.util.Base64;

/**
 * border-image（9-slice）の見本。CPU の試験（{@code BorderImageTest}）と GL の試験（:core-gl の {@code LwjglGlRenderBackendTest}）が同じ絵を
 * 描く（BX-367D で GL の試験を :core-gl へ移したので、試験のクラスから補助へ出した）。
 */
public final class BorderImageSamples {
    private BorderImageSamples() {}

    private static final int RED = 0xFFFF0000, GREEN = 0xFF00FF00, BLUE = 0xFF0000FF, YELLOW = 0xFFFFFF00, WHITE = 0xFFFFFFFF,
            CYAN = 0xFF00FFFF, MAGENTA = 0xFFFF00FF, GRAY = 0xFF808080, BLACK = 0xFF000000;

    /** 12×12、3×3 の区画が 4 画素ずつ。左上から 赤 緑 青 / 黄 白 シアン / マゼンタ 灰 黒。 */
    public static String nineColorPngDataUrl() throws Exception {
        int[] c = {RED, GREEN, BLUE, YELLOW, WHITE, CYAN, MAGENTA, GRAY, BLACK};
        int[] px = new int[12 * 12];
        for (int y = 0; y < 12; y++) for (int x = 0; x < 12; x++) px[y * 12 + x] = c[(y / 4) * 3 + x / 4];
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(PngEncoder.encode(12, 12, px));
    }

    /** 24×24 の中身と 8 画素の枠に {@code border-image: url(url) borderImage} を掛けた箱。 */
    public static String html(String url, String borderImage) {
        return "<div style=\"width:24px;height:24px;border:8px solid #000;border-image:url(" + url + ") " + borderImage + "\"></div>";
    }
}
