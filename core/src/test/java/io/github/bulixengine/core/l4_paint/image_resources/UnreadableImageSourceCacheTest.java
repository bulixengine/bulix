package io.github.bulixengine.core.l4_paint.image_resources;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.svg.SvgImage;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.util.Base64;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * BX-100: パスとして読めない画像の名前（ホストの描き手が無い面の {@code item:minecraft:beacon}。Windows の {@code Path.of} は
 * {@code ':'} で投げる。NUL はどの OS でも投げる）は「無い」と覚える。以前は覚えずに、描くたび（毎フレーム）例外を作って読み直していた。
 */
class UnreadableImageSourceCacheTest {

    @Test
    void sourceThatCannotBeAPathIsRememberedAsMissing() {
        ImageProvider.Standard p = (ImageProvider.Standard) ImageProvider.standard();
        String src = "item:minecraft:beacon\u0000" + System.nanoTime(); // NUL で、OS に依らずパスにできない
        assertNull(p.load(src, 16, 16), "読めない名前は画像にならない");
        assertTrue(p.remembers(src), "読めない名前の結果を覚える（次のフレームで読み直さない）");
        assertNull(p.load(src, 16, 16), "2 回目も同じ答え");
    }

    /** 雑音の PNG の {@code data:} URI（約 100 KB。圧縮が効かない）。 */
    private static String noisePng(long seed) throws Exception {
        BufferedImage img = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        Random r = new Random(seed);
        for (int y = 0; y < 160; y++) for (int x = 0; x < 160; x++) img.setRGB(x, y, 0xFF000000 | r.nextInt(0x1000000));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static long allocatedBy(Runnable r) {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        long a0 = mx.getThreadAllocatedBytes(tid);
        r.run();
        return mx.getThreadAllocatedBytes(tid) - a0;
    }

    /**
     * BX-313K の重さ「中」の不具合: 途中で切れた {@code data:} の PNG（復号が {@code IOException} で失敗する）も「無い」と覚える。中身は変わらないので、以前は
     * 描くたびに base64 と PNG を復号し直していた（1 回 1.2 ms）。
     */
    @Test
    void brokenDataUriImageIsRememberedAsMissing() throws Exception {
        ImageProvider.Standard p = (ImageProvider.Standard) ImageProvider.standard();
        String src = noisePng(System.nanoTime()).substring(0, 4096);
        assertNull(p.load(src, 16, 16), "切れた PNG は画像にならない");
        assertTrue(p.remembers(src), "切れた data: の画像の結果を覚える");
        long bytes = allocatedBy(() -> {
            for (int i = 0; i < 200; i++) assertNull(p.load(src, 16, 16));
        });
        assertTrue(bytes < 200 * 512, "覚えた後は復号しない: 200 回で " + bytes + " B");
    }

    /**
     * BX-313K の重さ「中」の不具合: 描くたびに画像を引くとき、{@code data:} の URI を写さない（以前は SVG かを見るのに本文ごと小文字に写し、100 KB の画像で 1 回
     * 0.2 ms・200 KB を確保した）。
     */
    @Test
    void lookingUpADecodedDataUriImageDoesNotCopyTheUri() throws Exception {
        ImageProvider.Standard p = (ImageProvider.Standard) ImageProvider.standard();
        String src = noisePng(11);
        assertNotNull(p.load(src, 160, 160));
        long bytes = allocatedBy(() -> {
            for (int i = 0; i < 200; i++) assertNotNull(p.load(src, 160, 160));
        });
        assertTrue(bytes < 200 * 512, "引くだけなら URI の大きさに比例して確保しない: 200 回で " + bytes + " B（URI " + src.length() + " 字）");
    }

    /** SVG らしさは {@code data:} では種類だけ、それ以外は {@code ?} と {@code #} の前の拡張子（大文字と小文字を区別しない）で決まる。 */
    @Test
    void svgDetectionReadsTheTypeOrTheExtension() {
        assertTrue(SvgImage.looksLikeSvg("icons/a.svg"));
        assertTrue(SvgImage.looksLikeSvg("A.SVG?v=2"));
        assertTrue(SvgImage.looksLikeSvg("a.Svg#frag"));
        assertTrue(SvgImage.looksLikeSvg("a.svg#x?y"));
        assertTrue(SvgImage.looksLikeSvg("DATA:image/svg+xml,%3Csvg/%3E"));
        assertFalse(SvgImage.looksLikeSvg("a.png?x=.svg"));
        assertFalse(SvgImage.looksLikeSvg("a.png#b.svg"));
        assertFalse(SvgImage.looksLikeSvg("svg"));
        assertFalse(SvgImage.looksLikeSvg(".sv"));
        assertFalse(SvgImage.looksLikeSvg(null));
        assertFalse(SvgImage.looksLikeSvg("data:image/png;base64,AAAA.svg"), "data: の本文は拡張子を持たない");
    }
}
