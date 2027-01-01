package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-323B ②（計画書 §1.8 の 重さ「高」の不具合）: {@code <img>} の画像の候補（{@code srcset}・{@code sizes}）は箱の組み立ての 1 か所で、実際の DPR と
 * ビューポートから選ぶ。寸法（固有の大きさ）と描く画像が同じ候補を読む。以前は寸法が DPR 1 で、描画だけが実際の DPR で選び、DPR 2 の
 * {@code srcset="lo 1x, hi 2x"} で寸法は {@code lo}、描画は {@code hi} を使った。
 */
public class ImageCandidateTest {
    /** 1x の候補: 40×20 の透明な画像。2x の候補: 200×100 の不透明な青。 */
    public static final String LO = png(40, 20, 0x00000000), HI = png(200, 100, 0xFF0000FF);
    static final String PAGE = "<style>body{margin:0}img{display:block}</style>"
            + "<img id='i' srcset='" + LO + " 1x, " + HI + " 2x'>";

    static String png(int w, int h, int argb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static String drawn(StandaloneHost v) {
        return TestItems.of(v).stream().filter(t -> t.type() == ElementType.IMAGE && "i".equals(t.baseId()))
                .map(TestItem::text).findFirst().orElse(null);
    }

    private static DOMRect rect(StandaloneHost v) {
        return v.document().getElementById("i").getBoundingClientRect();
    }

    @Test
    void sizeAndPaintReadTheSameCandidateAtDpr2() {
        try (StandaloneHost v = new StandaloneHost(PAGE, 300, 200, 2f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER))) {
            assertEquals(HI, drawn(v), "DPR 2 の描画は 2x の候補");
            assertEquals(new DOMRect(0, 0, 100, 50), rect(v), "寸法も 2x の候補（200×100 を密度 2 で割る。1x の 40×20 ではない）");
        }
    }

    @Test
    void dpr1UsesTheFirstCandidateEverywhere() {
        try (StandaloneHost v = new StandaloneHost(PAGE, 300, 200, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER))) {
            assertEquals(LO, drawn(v));
            assertEquals(new DOMRect(0, 0, 40, 20), rect(v));
        }
    }

    /** {@code src} は {@code @font-face} の記述子で、要素のスタイルに書いても画像の出どころにならない（以前は描画だけが読む独自の拡張だった）。 */
    @Test
    void anElementStyleSrcDoesNotReplaceTheImage() {
        String page = "<style>body{margin:0}img{display:block}</style><img id='i' src='" + LO + "' style='src: url(" + HI + ")'>";
        try (StandaloneHost v = new StandaloneHost(page, 300, 200, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER))) {
            assertEquals(LO, drawn(v));
            assertEquals(new DOMRect(0, 0, 40, 20), rect(v));
        }
    }

    @Test
    void aDprChangeChoosesAgainForSizeAndPaint() {
        try (StandaloneHost v = new StandaloneHost(PAGE, 300, 200, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER))) {
            assertEquals(LO, drawn(v));
            v.resize(300, 200, 2f);
            v.requestFrame(16, true); // 論理の側の 1 フレーム（呼び手のスレッドで回す）
            assertEquals(HI, drawn(v), "DPR の変化で選び直す");
            assertEquals(new DOMRect(0, 0, 100, 50), rect(v));
        }
    }
}
