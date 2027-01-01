package io.github.bulixengine.host.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * クラスパスの資源を探す範囲（BX-367F。事前レビュー B4）: エンジン自身の資源の後に、ビューの資源のクラスローダー
 * （{@link View.Builder#classpathResources}。既定は組み立てたスレッドの文脈のクラスローダー）を探す。
 *
 * <p>修正前はエンジンのクラスから {@code Class#getResourceAsStream} で引いたので、エンジンを読んだクラスローダーに見えない資源
 * （名前のあるモジュールの利用者の JAR・MOD の層・別のクラスローダー）は見えなかった。ここでは別の {@code URLClassLoader} に置いた資源で
 * 同じ形を作る（モジュールパスでの同じ確認は {@code :core-desktop} の {@code JpmsDescriptorTest}）。</p>
 */
class ViewResourceLoaderTest {

    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;
    private static final int WHITE = 0xFFFFFFFF;

    /** 利用者の資源の置き場所: {@code /assets/demo/page.css}（地を青に）と {@code /web/red.png}（赤の 4×4）。 */
    private static URLClassLoader userResources(Path dir) throws IOException {
        Files.createDirectories(dir.resolve("assets/demo"));
        Files.writeString(dir.resolve("assets/demo/page.css"), "body{background:#0000ff}", StandardCharsets.UTF_8);
        Files.createDirectories(dir.resolve("web"));
        BufferedImage red = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) red.setRGB(x, y, RED);
        ImageIO.write(red, "png", dir.resolve("web/red.png").toFile());
        // 親を持たない（システムのクラスローダーの資源を混ぜない）
        return new URLClassLoader(new URL[] {dir.toUri().toURL()}, null);
    }

    private static final String PAGE = "<html><head><link rel='stylesheet' href='demo:page.css'></head><body style='margin:0'>"
            + "<img src='classpath:/web/red.png' style='display:block;width:10px;height:10px'>"
            + "<img src='/web/red.png' style='display:block;width:10px;height:10px'>"
            + "<div style='width:10px;height:10px;background:#fff'></div></body></html>";

    /** 4 点の色: classpath: の画像・先頭 / の画像・資源の CSS の地・エンジンの UA の CSS が効いた白の箱。 */
    private static int[] probe(View.Builder builder) {
        try (View v = builder.size(40, 40).build()) {
            v.frame(0, true);
            int[] px = v.pixels();
            int w = v.pixelWidth();
            return new int[] {px[5 * w + 5], px[15 * w + 5], px[5 * w + 30], px[25 * w + 5]};
        }
    }

    @Test
    void anExplicitResourceLoaderSuppliesImagesAndNamespacedStylesheets(@TempDir Path tmp) throws IOException {
        try (URLClassLoader loader = userResources(tmp)) {
            int[] c = probe(BulixEngine.html(PAGE).clearColor(WHITE).classpathResources(n -> loader.getResourceAsStream(n.substring(1))));
            assertEquals(RED, c[0], "classpath: の画像");
            assertEquals(RED, c[1], "先頭が / の画像");
            assertEquals(BLUE, c[2], "ns:path の CSS（assets の下）");
            assertEquals(WHITE, c[3], "エンジンの資源（UA の CSS）も引き続き効く");
        }
    }

    @Test
    void theDefaultIsTheContextClassLoaderOfTheBuildingThread(@TempDir Path tmp) throws IOException {
        Thread t = Thread.currentThread();
        ClassLoader before = t.getContextClassLoader();
        try (URLClassLoader loader = userResources(tmp)) {
            t.setContextClassLoader(loader);
            View.Builder builder = BulixEngine.html(PAGE).clearColor(WHITE);
            int[] c = probe(builder);
            assertEquals(RED, c[0], "組み立てたスレッドの文脈のクラスローダーの画像");
            assertEquals(BLUE, c[2], "同じく ns:path の CSS");
        } finally {
            t.setContextClassLoader(before);
        }
        // 文脈のクラスローダーを戻せば見えない（エンジンを読んだクラスローダーには無い）
        int[] c = probe(BulixEngine.html(PAGE).clearColor(WHITE));
        assertNotEquals(RED, c[0], "資源の無い範囲で画像が見えた");
        assertEquals(WHITE, c[2], "資源の無い範囲で CSS が効いた");
    }

    @Test
    void theLoaderIsReadOnceWhenTheViewIsBuilt(@TempDir Path tmp) throws IOException {
        Thread t = Thread.currentThread();
        ClassLoader before = t.getContextClassLoader();
        try (URLClassLoader loader = userResources(tmp)) {
            t.setContextClassLoader(loader);
            try (View v = BulixEngine.html("<body style='margin:0'></body>").size(40, 40).clearColor(WHITE).build()) {
                t.setContextClassLoader(before); // 組み立てた後に替えても、ビューは組み立てた時の範囲で探す
                v.load(PAGE);
                v.frame(0, true);
                int[] px = v.pixels();
                assertEquals(RED, px[5 * v.pixelWidth() + 5], "後から読んだ文書の画像も組み立てた時の範囲で引く");
            }
        } finally {
            t.setContextClassLoader(before);
        }
    }

    @Test
    void namesThatLeaveTheRootAreNotRead(@TempDir Path tmp) throws IOException {
        Path root = tmp.resolve("root");
        try (URLClassLoader loader = userResources(root)) {
            // 置き場所の外（root の隣）に置いた画像を ../ で指しても読まない
            Files.copy(root.resolve("web/red.png"), tmp.resolve("outside.png"));
            String html = "<body style='margin:0'><img src='classpath:/web/../../outside.png' style='display:block;width:10px;height:10px'></body>";
            try (View v = BulixEngine.html(html).size(20, 20).clearColor(WHITE).classpathResources(n -> loader.getResourceAsStream(n.substring(1))).build()) {
                v.frame(0, true);
                assertNotEquals(RED, v.pixels()[5 * v.pixelWidth() + 5]);
            }
        }
    }

    /** 口は先頭が / の絶対の名前を受け、エンジンは開いた流れを読み終えたら閉じる。エンジン自身の資源（UA の CSS）は口へ回さない。 */
    @Test
    void theOpenerReceivesAbsoluteNamesAndItsStreamsAreClosed(@TempDir Path tmp) throws IOException {
        java.util.List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.concurrent.atomic.AtomicInteger open = new java.util.concurrent.atomic.AtomicInteger();
        try (URLClassLoader loader = userResources(tmp)) {
            int[] c = probe(BulixEngine.html(PAGE).clearColor(WHITE).classpathResources(name -> {
                asked.add(name);
                InputStream in = loader.getResourceAsStream(name.substring(1));
                if (in == null) return null;
                open.incrementAndGet();
                return new java.io.FilterInputStream(in) {
                    @Override
                    public void close() throws IOException {
                        open.decrementAndGet();
                        super.close();
                    }
                };
            }));
            assertEquals(RED, c[0]);
            assertEquals(BLUE, c[2]);
        }
        assertTrue(asked.contains("/web/red.png") && asked.contains("/assets/demo/page.css"), "絶対の名前で問う: " + asked);
        assertTrue(asked.stream().allMatch(n -> n.startsWith("/")), asked.toString());
        assertEquals(0, open.get(), "開いた流れは全て閉じた");
    }

    @Test
    void theOpenerIsRequired() {
        assertThrows(NullPointerException.class, () -> BulixEngine.html("<p>x</p>").classpathResources(null));
    }
}
