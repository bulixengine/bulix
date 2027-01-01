package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.extension.EncodedImage;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.function.Function;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 画像の持ち方（BX-396。計画書 §3.7 BX-396・§2.3）: ローカル・ホストの画像も取得した画像と同じ 1 本の経路で背景のスレッドが復号し、描画のスレッドは
 * 復号しない。描ける画素はエンジンの置き場が 1 つだけ持ってビューへ貸し、今描いていないものだけを上限で手放す。
 *
 * <p>何が壊れていたか: 画像 200 枚の頁の最初の描画が、描画のスレッドの復号で 1 フレーム 290 ms 止まった（128² の PNG）。使っている画像が 128 枚を
 * 超えると全てを捨てて復号し直した。同じ画像をビューの数だけ写して持った（16 MiB の画像を 8 ビューで +146 MiB。使用量にも入らない）。</p>
 */
class SharedImagesTest {
    private static final int W = 200, H = 160;

    private static byte[] png(int size, int rgb) throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) img.setRGB(x, y, rgb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static int[] pixels(int size, int argb) {
        int[] px = new int[size * size];
        Arrays.fill(px, argb);
        return px;
    }

    private static String page(int n, int size, String style) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;background:#fff}img{float:left;" + style + "}</style>");
        for (int i = 0; i < n; i++) sb.append("<img src='i").append(i).append(".png' width=").append(size).append(" height=").append(size).append('>');
        return sb.toString();
    }

    /** 復号の仕事をためる置き場（試験が走らせるまで、何も復号しない）と、その上の面。 */
    private static final class Bench implements AutoCloseable {
        final Queue<Runnable> work = new ArrayDeque<>();
        final ImageStore store;
        final List<StandaloneHost> hosts = new ArrayList<>();
        final List<SoftwareRenderBackend> backends = new ArrayList<>();
        final List<ImageProvider.Web> tables = new ArrayList<>();
        double now = 1000;

        Bench(long keep) {
            store = ImageStore.on(work::add, ResourcePool.unlimited(), keep);
        }

        StandaloneHost open(String html, Path dir, Function<String, ? extends OverrideImages.Answer> images) {
            ImageProvider.Web web = ImageProvider.view(store, false, false, dir, ClasspathResources.ENGINE_ONLY);
            ImageProvider p = images == null ? web : new OverrideImages(web, images);
            StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(p);
            v.clock(new Clock.Manual());
            tables.add(web);
            hosts.add(v);
            backends.add(new SoftwareRenderBackend(W, H, 1f).images(p));
            return v;
        }

        /** 全ての面を 1 フレーム進める。描いた面の数。 */
        int frame(boolean force) {
            int drew = 0;
            now += 16;
            for (int i = 0; i < hosts.size(); i++) if (hosts.get(i).frame(now, backends.get(i), force)) drew++;
            return drew;
        }

        int runWork() {
            int n = 0;
            for (Runnable r; (r = work.poll()) != null; n++) r.run();
            return n;
        }

        /** 仕事が無くなるまで、済ませては描く。 */
        int settle() {
            int rounds = 0;
            frame(true);
            while (!work.isEmpty() && rounds < 50) {
                runWork();
                frame(false);
                rounds++;
            }
            return rounds;
        }

        int at(int view, int x, int y) {
            return backends.get(view).pixmap().getStraight(x, y) & 0xFFFFFF;
        }

        @Override
        public void close() {
            for (int i = 0; i < hosts.size(); i++) {
                hosts.get(i).close();
                backends.get(i).close();
                tables.get(i).close();
            }
            runWork();
            store.close();
        }
    }

    @Test
    void theFirstPaintOfTwoHundredLocalImagesDecodesNothingOnTheDrawThread(@TempDir Path dir) throws Exception {
        for (int i = 0; i < 200; i++) Files.write(dir.resolve("i" + i + ".png"), png(12, 0x100000 + i));
        try (Bench b = new Bench(ImageStore.KEEP_BYTES)) {
            b.open(page(200, 12, ""), dir, null);
            assertEquals(1, b.frame(true));
            assertEquals(0, b.store.decodes(), "描画のスレッドは復号しない");
            assertEquals(0xFFFFFF, b.at(0, 5, 5), "まだ無い画像は描かない");
            assertEquals(1, b.settle(), "1 度の描き直しで揃う（組み直しでまた頼まない）");
            for (int i = 0; i < 200; i++) assertEquals(0x100000 + i, b.at(0, i % 16 * 12 + 5, i / 16 * 12 + 5), "i" + i);
            assertEquals(200, b.store.decodes());
            for (int i = 0; i < 20; i++) b.frame(true);
            assertTrue(b.work.isEmpty(), "128 枚を超えても、描くたびに復号し直さない");
        }
    }

    @Test
    void theSameImageInEightViewsIsDecodedOnceAndHeldOnce() throws Exception {
        byte[] file = png(64, 0x336699);
        int[] raw = pixels(64, 0xFF884422);
        for (int views : new int[]{1, 2, 8}) {
            try (Bench b = new Bench(ImageStore.KEEP_BYTES)) {
                for (int v = 0; v < views; v++) {
                    // 同じ中身を、ビューごとに別の配列（ファイル）・別の名前で引く。ホストの画素は同じ配列
                    byte[] own = file.clone();
                    String name = "file" + v;
                    b.open("<body style='margin:0'><img src='" + name + "'><img src='raw'>", null,
                            src -> src.equals("raw") ? new OverrideImages.Raw(64, 64, raw, 64, 64) : new OverrideImages.Encoded(own));
                }
                b.settle();
                for (int v = 0; v < views; v++) {
                    assertEquals(0x336699, b.at(v, 10, 10));
                    assertEquals(0x884422, b.at(v, 74, 10));
                }
                assertEquals(2, b.store.decodes(), views + " ビュー");
                assertEquals(2 * 64 * 64 * 4, b.store.bytes(), views + " ビュー: 画素は 1 枚分");
                if (views > 1) {
                    b.hosts.get(0).close();
                    b.tables.get(0).close();
                    assertEquals(2 * 64 * 64 * 4, b.store.bytes(), "ほかのビューがまだ使っている");
                }
                for (ImageProvider.Web t : b.tables) t.close();
                assertEquals(0, b.store.bytes(), "使うビューが無くなれば手放す");
                assertEquals(0, b.store.size());
            }
        }
    }

    @Test
    void imagesInUseBeyondTheLimitSettleAndStayDecoded(@TempDir Path dir) throws Exception {
        for (int i = 0; i < 40; i++) Files.write(dir.resolve("i" + i + ".png"), png(20, 0x200000 + i));
        try (Bench b = new Bench(3 * 20 * 20 * 4)) { // 3 枚分の上限に、見えている 40 枚
            StandaloneHost v = b.open(page(40, 20, ""), dir, null);
            assertTrue(b.settle() < 5, "使っている画像が上限を超えても、復号が収束する");
            for (int i = 0; i < 20; i++) b.frame(true);
            assertEquals(40, b.store.decodes(), "1 枚を 1 度だけ復号する");
            assertFalse(v.needsFrame(), "描き直しを頼み続けない");
            for (int i = 0; i < 40; i++) assertEquals(0x200000 + i, b.at(0, i % 10 * 20 + 9, i / 10 * 20 + 9));
        }
    }

    @Test
    void imagesOffTheScreenAreDroppedAndDecodedAgainOnlyWhenDrawn(@TempDir Path dir) throws Exception {
        int n = 60;
        for (int i = 0; i < n; i++) Files.write(dir.resolve("i" + i + ".png"), png(40, 0x300000 + i));
        long one = 40 * 40 * 4;
        try (Bench b = new Bench(4 * one)) { // 見えるのは 1 画面に 4 枚
            StandaloneHost v = b.open("<style>body{margin:0}img{display:block}</style>" + page(n, 40, "").replaceAll("(?s)^.*</style>", "")
                    .replaceAll(" width=40 height=40", ""), dir, null);
            b.settle();
            float height = v.document().getDocumentElement().getScrollHeight();
            assertEquals(n * 40, height, "寸法は頭から読む（復号を待たない）");
            long most = 0;
            for (int y = 0; y <= n * 40 - H; y += 40) {
                v.document().getDefaultView().scrollTo(0, y);
                for (int k = 0; k < 10; k++) b.settle();
                assertEquals(0x300000 + y / 40, b.at(0, 20, 20), "見える画像を描く: " + y);
                most = Math.max(most, b.store.bytes() / one);
            }
            assertTrue(most <= 12, "画面の外の画素は上限まで手放す（描く層は画面の上下に余白を持つ）: 最大 " + most + " 枚");
            int before = b.store.decodes();
            assertEquals(n, before, "進む間は 1 枚を 1 度だけ");
            assertEquals(height, v.document().getDocumentElement().getScrollHeight(), "画素を手放しても寸法は残る");
            v.document().getDefaultView().scrollTo(0, 0);
            b.settle();
            assertEquals(0x300000, b.at(0, 20, 20), "戻れば、描く画像だけを復号し直す");
            assertTrue(b.store.decodes() - before <= 12, "復号し直した数: " + (b.store.decodes() - before));
        }
    }

    @Test
    void aReplacedHostImageKeepsThePreviousPixelsUntilTheNewOnesAreReady() {
        int[][] now = {pixels(16, 0xFFFF0000)};
        try (Bench b = new Bench(ImageStore.KEEP_BYTES)) {
            StandaloneHost v = b.open("<body style='margin:0'><img src='x'>", null, src -> new OverrideImages.Raw(16, 16, now[0], 16, 16));
            b.settle();
            assertEquals(0xFF0000, b.at(0, 5, 5));
            now[0] = pixels(16, 0xFF00FF00);
            v.hostImagesChanged();
            b.frame(false);
            assertEquals(0xFF0000, b.at(0, 5, 5), "新しい画素を写している間は前の画素（消えない）");
            b.runWork();
            b.frame(false);
            assertEquals(0x00FF00, b.at(0, 5, 5));
            assertEquals(16 * 16 * 4, b.store.bytes(), "前の画素は手放す");
        }
    }

    /** 引くたびに新しい配列を作るホスト（約束と違う）でも、画素が同じなら描き直し続けない。 */
    @Test
    void aHostThatMakesANewArrayEveryTimeDoesNotRepaintForever() {
        try (Bench b = new Bench(ImageStore.KEEP_BYTES)) {
            StandaloneHost v = b.open("<body style='margin:0'><img src='x'>", null, src -> new OverrideImages.Raw(16, 16, pixels(16, 0xFF123456), 16, 16));
            b.settle();
            b.runWork();
            assertFalse(v.needsFrame());
            assertEquals(1, b.store.decodes());
            assertEquals(0x123456, b.at(0, 5, 5));
        }
    }

    @Test
    void unreadableImagesAreNotReadAgainAndAskForNoRepaint(@TempDir Path dir) throws Exception {
        byte[] cut = Arrays.copyOf(png(40, 0x445566), 60);
        Files.write(dir.resolve("cut.png"), cut);
        try (Bench b = new Bench(ImageStore.KEEP_BYTES)) {
            StandaloneHost v = b.open("<body style='margin:0'><img src='cut.png'><img src='missing.png'><img src='item:diamond'>", dir, null);
            b.settle();
            int decodes = b.store.decodes();
            for (int i = 0; i < 10; i++) b.frame(true);
            assertTrue(b.work.isEmpty(), "読めなかった画像を読み直さない");
            assertEquals(decodes, b.store.decodes());
            assertFalse(v.needsFrame());
        }
    }

    // ---------------------------------------------------------------- 公開の口

    @Test
    void manualTimeAndPixelsWaitForLocalImages(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("a.png"), png(16, 0xAA5500));
        String html = "<body style='margin:0;background:#fff'><img src='a.png'><img src='h'><img src='e'>";
        SurfaceImage h = SurfaceImage.of(16, 16, pixels(16, 0xFF0055AA));
        EncodedImage e = new EncodedImage(png(16, 0x55AA00));
        int[] want = null;
        for (int run = 0; run < 20; run++) {
            for (boolean manual : new boolean[]{true, false}) {
                List<int[]> sent = new ArrayList<>();
                View.Builder b = BulixEngine.html(html).size(64, 32).localImages(dir).images(src -> src.equals("h") ? h : src.equals("e") ? e : null)
                        .sink((px, w, hh) -> sent.add(px.clone()));
                if (manual) b.manualTime();
                try (View v = b.build()) {
                    v.frame(0, true);
                    if (manual) assertEquals(0xFFAA5500, sent.get(sent.size() - 1)[5 * 64 + 5], "manualTime は、揃った絵だけを受け手へ渡す");
                    int[] px = v.pixels().clone();
                    if (want == null) want = px;
                    assertArrayEquals(want, px, "manual=" + manual);
                    assertEquals(0xFFAA5500, px[5 * 64 + 5]);
                    assertEquals(0xFF0055AA, px[5 * 64 + 21]);
                    assertEquals(0xFF55AA00, px[5 * 64 + 37]);
                }
            }
        }
    }

    /** 文書の中の SVG が描く画像は論理の側が引くので、届いたら箱を組み直す。 */
    @Test
    void imagesInsideInlineSvgAppearInTheSameManualFrame(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("a.png"), png(16, 0xAA5500));
        try (View v = BulixEngine.html("<body style='margin:0;background:#fff'><svg width=32 height=32 style='display:block'><image href='a.png' width=32 height=32 /></svg>")
                .size(64, 32).localImages(dir).manualTime().build()) {
            v.frame(0, true);
            assertEquals(0xFFAA5500, v.pixels()[16 * 64 + 16]);
        }
    }

    /** 持てる大きさ（一辺 8,192）を超える画像は、その 1 枚だけが出ない。以前は描画が毎フレーム例外で止まり、頁の全てが描かれなかった。 */
    @Test
    void aHostImageTooLargeToHoldDoesNotStopThePage() {
        int[] row = new int[io.github.bulixengine.core.l1_base.raster.Pixmap.MAX_DIMENSION + 1];
        Arrays.fill(row, 0xFFFF0000);
        SurfaceImage wide = SurfaceImage.of(row.length, 1, row);
        try (View v = BulixEngine.html("<body style='margin:0;background:#fff'><img src='x' style='display:block;width:32px;height:16px'>"
                        + "<div style='width:32px;height:16px;background:#0000ff'></div>").size(32, 32).manualTime().images(src -> wide).build()) {
            for (int f = 0; f < 3; f++) v.frame(f * 16, true);
            assertEquals(0xFFFFFFFF, v.pixels()[8 * 32 + 8]);
            assertEquals(0xFF0000FF, v.pixels()[24 * 32 + 8]);
        }
    }

    @Test
    void theUsageCountsSharedImagesOnceAndOutsideTheViews() {
        SurfaceImage big = SurfaceImage.of(256, 256, pixels(256, 0xFF224466));
        long one = 256 * 256 * 4;
        try (BulixEngine engine = BulixEngine.builder().build()) {
            List<View> views = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                View v = engine.createView().html("<body style='margin:0'><img src='x'>").size(256, 256).images(src -> big).build();
                views.add(v);
                v.frame(0, true);
                v.pixels();
                assertEquals(one, engine.budget().usage().categories().get("cpu.images"), (i + 1) + " ビュー");
                assertEquals(0L, v.resourceUsage().categories().get("cpu.images"), "分け合う画素は、ビューの分に入れない");
                assertEquals(i + 1, engine.budget().usage().views());
            }
            engine.budget().trim();
            assertEquals(one, engine.budget().usage().categories().get("cpu.images"), "描いている画素は低メモリの知らせでも手放さない");
            for (View v : views) v.close();
            assertEquals(0L, engine.budget().usage().categories().get("cpu.images"));
            assertEquals(0, engine.budget().usage().views());
            assertNotEquals(0L, engine.budget().usage().cpuPeak());
        }
    }
}
