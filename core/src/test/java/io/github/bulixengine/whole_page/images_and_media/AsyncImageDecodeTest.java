package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.api.NetworkPolicy;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFetcher;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFiles;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-290（決定 BZ）: リモートの画像は取得のスレッドで復号まで済ませ、描画のスレッドは復号しない。{@code <img>} の固有の大きさは
 * 頭から読んだ・取得して復号した画素数で決まり（候補の密度で割る）、取得が済むと台帳がその要素の箱だけを作り直す。済んだ後の絵は、
 * 取得が済んでから一から組んだホストと画素まで同じ。取得は差し込んだ実行器（ためておいて、テストが走らせる）で決定的にする。
 */
class AsyncImageDecodeTest {
    private static final int W = 120, H = 80;

    private HttpServer server;
    private String base;
    private final List<Runnable> queue = new ArrayList<>();

    private static byte[] png(int w, int h, int argb) throws IOException {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    @BeforeEach
    void serve() throws IOException {
        byte[] green = png(40, 30, 0xFF00AA00);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/a.png", ex -> {
            ex.getResponseHeaders().add("Content-Type", "image/png");
            ex.sendResponseHeaders(200, green.length);
            ex.getResponseBody().write(green);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** 取得をためる実行器の Web の読み方（ループバックへの接続を許す）。 */
    private ImageProvider.Web web() {
        return new ImageProvider.Web(new ImageFetcher(ImageStore.direct(), true, ImageFiles.DEFAULT, new SafeHttpClient(NetworkPolicy.permissive()), queue::add), true);
    }

    private void runFetches() {
        List<Runnable> now = new ArrayList<>(queue);
        queue.clear();
        now.forEach(Runnable::run);
    }

    @Test
    void remoteImagesAreDecodedOnTheFetchThreadAndNeverOnTheDrawThread() throws Exception {
        List<String> decodedOn = new CopyOnWriteArrayList<>();
        ImageDecoder base0 = ImageDecoder.standard();
        ImageDecoder recording = new ImageDecoder() {
            @Override
            public DecodedBitmap decode(byte[] bytes) throws IOException {
                decodedOn.add(Thread.currentThread().getName());
                return base0.decode(bytes);
            }

            @Override
            public GifStream decodeGif(byte[] bytes, int maxFrames, long maxTotalPixels) {
                decodedOn.add(Thread.currentThread().getName());
                return base0.decodeGif(bytes, maxFrames, maxTotalPixels);
            }
        };
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.base(b -> b.withImageDecoder(recording)));
        ImageProvider.Web web = web();
        String url = base + "/a.png";
        EngineContext.runWith(ctx, () -> {
            assertNull(web.load(url, 40, 30), "取得中は描かない");
            assertNull(web.intrinsicSize(url), "取得中は大きさも分からない");
        });
        assertEquals(1, queue.size(), "取得を 1 度だけ始めた");
        Thread fetch = new Thread(this::runFetches, "fetch-thread");
        fetch.start();
        fetch.join(20_000);
        assertEquals(List.of("fetch-thread"), decodedOn, "復号は取得のスレッドで（復号の口は頼んだスレッドの文脈のもの）");
        EngineContext.runWith(ctx, () -> {
            ImageProvider.Image img = web.load(url, 40, 30);
            assertNotNull(img);
            assertEquals(40, img.pixmap().width());
            assertEquals(0x00AA00, img.pixmap().getStraight(3, 3) & 0xFFFFFF);
            assertArrayEquals(new int[]{40, 30}, web.intrinsicSize(url));
        });
        assertEquals(List.of("fetch-thread"), decodedOn, "描画のスレッド（呼び手）は復号しない");
    }

    /**
     * BX-323B: 背景の {@code url()} の画像も、取得が済むと台帳がその要素の箱を作り直して固有の大きさを写し直す（{@code no-repeat} の画像は
     * 自分の大きさで 1 枚）。以前は描画がホストの解決だけを引き、単体のビューでは配置領域いっぱいに伸びた。
     */
    @Test
    void backgroundImagesTakeTheirSizeWhenTheRemoteImageArrives() throws Exception {
        String html = "<style>body{margin:0;background:#fff}</style><div style='width:100px;height:60px;background:url("
                + base + "/a.png) no-repeat 5px 10px'></div>";
        ImageProvider.Web web = web();
        StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(web);
        try (SoftwareRenderBackend a = new SoftwareRenderBackend(W, H, 1f).images(web)) {
            v.clock(new Clock.Manual());
            v.frame(1000, a, true);
            assertEquals(0, green(a), "取得中は描かない");
            runFetches();
            assertTrue(v.frame(1016, a, false), "取得が済んだら組み直して描く");
            assertEquals(40 * 30, green(a), "40×30 の画像を 1 枚（配置領域の 100×60 に伸ばさない）");
            assertEquals(0x00AA00, a.pixmap().getStraight(5, 10) & 0xFFFFFF);
            assertEquals(0xFFFFFF, a.pixmap().getStraight(45, 10) & 0xFFFFFF);

            StandaloneHost fresh = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(web);
            try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).images(web)) {
                fresh.clock(new Clock.Manual());
                fresh.frame(1016, b, true);
                assertArrayEquals(b.pixmap().pixels(), a.pixmap().pixels(), "取得が済んでから一から組んだホストと同じ絵");
            } finally {
                fresh.close();
            }
        } finally {
            v.close();
            web.close();
        }
    }

    private static int green(SoftwareRenderBackend b) {
        int n = 0;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if ((b.pixmap().getStraight(x, y) & 0xFFFFFF) == 0x00AA00) n++;
        return n;
    }

    private static DOMRect rect(StandaloneHost v, String id) {
        return v.document().getElementById(id).getBoundingClientRect();
    }

    @Test
    void imgTakesItsNaturalSizeWhenTheRemoteImageArrivesAndMatchesAFreshHost() throws Exception {
        String data = "data:image/png;base64," + Base64.getEncoder().encodeToString(png(24, 12, 0xFF0000FF));
        String html = "<style>body{margin:0}img{display:block}</style>"
                + "<img id='r' src='" + base + "/a.png'><img id='h' srcset='" + base + "/a.png 2x'><img id='d' src='" + data + "'>";
        ImageProvider.Web web = web();
        StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(web);
        try (SoftwareRenderBackend a = new SoftwareRenderBackend(W, H, 1f).images(web)) {
            v.clock(new Clock.Manual());
            v.frame(1000, a, true);
            assertEquals(32, rect(v, "r").getWidth(), 0.01, "取得中のリモートの画像は読み込み中の大きさ");
            assertEquals(24, rect(v, "d").getWidth(), 0.01, "data: の画像は頭から読んだ固有の大きさ（復号を待たない）");
            assertEquals(12, rect(v, "d").getHeight(), 0.01);

            runFetches();
            assertTrue(v.frame(1016, a, false), "取得が済んだら組み直して描く");
            assertEquals(40, rect(v, "r").getWidth(), 0.01, "取得して復号した固有の大きさ");
            assertEquals(30, rect(v, "r").getHeight(), 0.01);
            assertEquals(20, rect(v, "h").getWidth(), 0.01, "2x の候補は画素数の半分");
            assertEquals(15, rect(v, "h").getHeight(), 0.01);
            assertEquals(30 + 15, rect(v, "d").getY(), 0.01, "後ろの要素も押し下がる");

            StandaloneHost fresh = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(web);
            try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).images(web)) {
                fresh.clock(new Clock.Manual());
                fresh.frame(1016, b, true);
                assertArrayEquals(b.pixmap().pixels(), a.pixmap().pixels(), "取得が済んでから一から組んだホストと同じ絵");
                assertEquals(0x00AA00, a.pixmap().getStraight(5, 5) & 0xFFFFFF, "取得した画像を描いた");
            } finally {
                fresh.close();
            }
        } finally {
            v.close();
            web.close();
        }
    }
}
