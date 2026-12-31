package io.github.bulixengine.core.l4_paint.image_resources;

import com.sun.net.httpserver.HttpServer;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.host.NetworkPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 取得した画像を覚える数の上限は、文書が使っている画像と取得中の画像を手放さない。手放すと、画像が届くたびに全ての画像の固有の大きさを
 * 引き直す組み直しが同じ画像をまた取り始め、上限より多い画像の頁は取得が止まらなかった（300 枚で 5 秒に 6,838 回）。使わなくなった画像は
 * 上限まで手放す。取得は差し込んだ実行器で、テストが数枚ずつ走らせて決定的にする。
 */
class HttpImageRetentionTest {
    private static final int IMAGES = 300;

    private HttpServer server;
    private String base;
    private final Map<String, Integer> requests = new ConcurrentHashMap<>();
    private final List<Runnable> queue = new ArrayList<>();
    private ImageFetcher fetcher;
    private ImageProvider.Web web;

    @BeforeEach
    void serve() throws IOException {
        BufferedImage img = new BufferedImage(6, 4, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        byte[] png = out.toByteArray();
        byte[] svg = "<svg xmlns='http://www.w3.org/2000/svg' width='6' height='4'></svg>".getBytes(StandardCharsets.UTF_8);
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            requests.merge(path, 1, Integer::sum);
            if (path.contains("missing")) {
                ex.sendResponseHeaders(404, -1);
            } else {
                byte[] body = path.endsWith(".svg") ? svg : png;
                ex.getResponseHeaders().add("Content-Type", path.endsWith(".svg") ? "image/svg+xml" : "image/png");
                ex.sendResponseHeaders(200, body.length);
                ex.getResponseBody().write(body);
            }
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        fetcher = new ImageFetcher(ImageStore.direct(), true, ImageFiles.DEFAULT, new SafeHttpClient(NetworkPolicy.permissive()), queue::add);
        web = new ImageProvider.Web(fetcher, true);
    }

    @AfterEach
    void stop() {
        web.close();
        server.stop(0);
    }

    private static String page(String base, String prefix, int from, int to, String suffix) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}</style><div>");
        for (int i = from; i < to; i++) sb.append("<img src='").append(base).append(prefix).append(i).append(suffix).append("'>");
        return sb.append("</div>").toString();
    }

    /** 取得を 30 枚ずつ済ませてはフレームを描く。取得が無くなったら終わる（{@code limit} 回で打ち切る）。済むまでの回数。 */
    private int settle(StandaloneHost v, SoftwareRenderBackend b, int limit) {
        int rounds = 0;
        long t = 1000;
        v.frame(t, b, true);
        while (!queue.isEmpty() && rounds++ < limit) {
            List<Runnable> now = new ArrayList<>(queue.subList(0, Math.min(30, queue.size())));
            queue.subList(0, now.size()).clear();
            now.forEach(Runnable::run);
            v.frame(t += 16, b, false);
        }
        return rounds;
    }

    private void fetchesEachOnce(String suffix) {
        StandaloneHost v = new StandaloneHost(page(base, "a", 0, IMAGES, suffix), 200, 150, FontResolver.FALLBACK).images(web);
        v.clock(new Clock.Manual());
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(200, 150, 1f).images(web)) {
            settle(v, b, 60);
            assertEquals(0, queue.size(), "取得が収束する");
            assertEquals(IMAGES, requests.size(), "全ての画像を取得した");
            assertEquals(IMAGES, requests.values().stream().mapToInt(Integer::intValue).sum(), "1 枚を 1 度だけ取得する");
        } finally {
            v.close();
        }
    }

    @Test
    void aPageWithMoreImagesThanTheLimitFetchesEachOnce() {
        fetchesEachOnce(".png");
    }

    @Test
    void svgAndFailedImagesAreFetchedOnceToo() {
        fetchesEachOnce(".svg");
        requests.clear();
        fetchesEachOnce("missing.png");
    }

    /** 使わなくなった画像は上限まで手放す（頁を替え続けても増え続けない）。 */
    @Test
    void imagesNoLongerInTheDocumentAreDroppedDownToTheLimit() {
        StandaloneHost v = new StandaloneHost("", 200, 150, FontResolver.FALLBACK).images(web);
        v.clock(new Clock.Manual());
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(200, 150, 1f).images(web)) {
            for (int p = 0; p < 6; p++) {
                v.load(page(base, "p" + p + "-", 0, 100, ".png"));
                settle(v, b, 20);
                assertEquals(0, queue.size());
            }
            long kept = requests.keySet().stream().filter(path -> fetcher.remembers(base + path.substring(1))).count();
            assertTrue(kept <= ImageFetcher.MAX_ENTRIES, "覚えている数: " + kept);
            int before = requests.values().stream().mapToInt(Integer::intValue).sum();
            assertEquals(600, before, "どの頁の画像も 1 度だけ取得する");
        } finally {
            v.close();
        }
    }
}
