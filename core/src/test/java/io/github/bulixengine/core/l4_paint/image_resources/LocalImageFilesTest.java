package io.github.bulixengine.core.l4_paint.image_resources;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 画像の {@code src} のローカルのファイルは、ホストが基準のディレクトリを渡したときだけ、その下に限って読む（BX-263 ⑥・決定 BO）。
 * 以前の {@link ImageProvider#standard()} は外部の画像が無効でも {@code file:}・絶対パス・相対パスを無条件に読んだので、
 * 文書を書いた人がプレイヤーや利用者のファイルを画像として読ませられた。
 */
class LocalImageFilesTest {

    @TempDir
    Path tmp;

    static byte[] png(int argb) throws IOException {
        BufferedImage img = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) for (int x = 0; x < 2; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private Path root() throws IOException {
        Path root = Files.createDirectories(tmp.resolve("root/sub"));
        Files.write(root.resolve("a.png"), png(0xFFFF0000));
        Files.write(tmp.resolve("outside.png"), png(0xFF00FF00));
        return root.getParent();
    }

    @Test
    void standardReadsNoLocalFiles() throws IOException {
        Path root = root();
        ImageProvider p = ImageProvider.standard();
        Path file = root.resolve("sub/a.png");
        assertNull(p.load(file.toString(), 2, 2), "絶対パス");
        assertNull(p.load(file.toUri().toString(), 2, 2), "file:");
        assertNull(p.load(tmp.relativize(file).toString(), 2, 2), "相対パス");
        assertNull(ImageProvider.web().load(file.toString(), 2, 2), "HTTP を許しても読まない");
    }

    @Test
    void baseDirectoryAllowsFilesBelowIt() throws IOException {
        Path root = root();
        ImageProvider p = ImageProvider.standard(root);
        Path file = root.resolve("sub/a.png");
        for (String src : new String[] {"sub/a.png", "sub/../sub/a.png", file.toString(), file.toUri().toString()}) {
            ImageProvider.Image img = p.load(src, 2, 2);
            assertNotNull(img, src);
            assertEquals(0xFFFF0000, img.pixmap().get(0, 0), src);
        }
        ImageProvider.Web web = ImageProvider.web(root);
        try {
            web.load("sub/a.png", 2, 2); // 背景で読み始める。先に読み終えていれば、もう画像を返す（どちらになるかは決まっていない）
            assertTrue(web.fetcher().awaitLocal());
            assertNotNull(web.load("sub/a.png", 2, 2), "web(dir) も同じ規則");
        } finally {
            web.close();
        }
    }

    /** 読む仕事は実行器へ渡し、聞いたスレッドでは読まない（BX-396）。先に終わっていれば、聞いたその場で画像を返す。 */
    @Test
    void webReadsLocalFilesOnTheExecutor() throws IOException {
        Path root = root();
        List<Runnable> queue = new ArrayList<>();
        ImageProvider.Web held = web(root, queue::add);
        try {
            assertNull(held.load("sub/a.png", 2, 2), "まだ読んでいない");
            assertNull(held.load("sub/a.png", 2, 2), "まだ読んでいない");
            assertEquals(1, queue.size(), "読む仕事は 1 度だけ頼む");
            queue.getFirst().run();
            assertEquals(0xFFFF0000, held.load("sub/a.png", 2, 2).pixmap().get(0, 0));
        } finally {
            held.close();
        }
        ImageProvider.Web finishedFirst = web(root, r -> CompletableFuture.runAsync(r).join());
        try {
            assertNotNull(finishedFirst.load("sub/a.png", 2, 2), "聞いている間に別のスレッドが読み終えた");
        } finally {
            finishedFirst.close();
        }
    }

    private static ImageProvider.Web web(Path root, Executor executor) {
        ImageStore store = ImageStore.on(executor, ResourcePool.unlimited(), ImageStore.KEEP_BYTES);
        return new ImageProvider.Web(new ImageFetcher(store, true, ImageFiles.under(root, ClasspathResources.ENGINE_ONLY), null, null), true);
    }

    @Test
    void filesOutsideTheBaseDirectoryAreNotRead() throws IOException {
        Path root = root();
        ImageProvider p = ImageProvider.standard(root);
        Path outside = tmp.resolve("outside.png");
        assertNull(p.load("../outside.png", 2, 2), "..");
        assertNull(p.load("sub/../../outside.png", 2, 2), "途中の ..");
        assertNull(p.load(outside.toString(), 2, 2), "外の絶対パス");
        assertNull(p.load(outside.toUri().toString(), 2, 2), "外の file:");
        assertNotNull(ImageProvider.standard(tmp).load("outside.png", 2, 2), "基準を広げれば読める（ファイルは壊れていない）");
    }

    @Test
    void symbolicLinkCannotLeaveTheBaseDirectory() throws IOException {
        Path root = root();
        Path link = root.resolve("link.png");
        try {
            Files.createSymbolicLink(link, tmp.resolve("outside.png"));
        } catch (IOException | UnsupportedOperationException e) {
            assumeTrue(false, "シンボリックリンクを作れない環境（Windows の権限なし）");
        }
        assertNull(ImageProvider.standard(root).load("link.png", 2, 2));
    }

    @Test
    void oversizedLocalFileIsNotRead() throws IOException {
        Path root = root();
        byte[] big = new byte[ImageFetcher.MAX_BYTES + 1];
        byte[] head = png(0xFFFF0000);
        System.arraycopy(head, 0, big, 0, head.length);
        Files.write(root.resolve("big.png"), big);
        assertNull(ImageProvider.standard(root).load("big.png", 2, 2));
    }

    @Test
    void baseMustBeADirectory() throws IOException {
        Path root = root();
        assertThrows(IllegalArgumentException.class, () -> ImageProvider.standard(root.resolve("sub/a.png")));
        assertThrows(IllegalArgumentException.class, () -> ImageProvider.standard(tmp.resolve("missing")));
    }

    @Test
    void unparseableNameUnderABaseIsRememberedAsMissing() throws IOException {
        ImageProvider.Standard p = (ImageProvider.Standard) ImageProvider.standard(root());
        String src = "item:minecraft:beacon\u0000";
        assertNull(p.load(src, 16, 16));
        assertTrue(p.remembers(src), "パスにできない名前も「無い」と覚える（BX-100）");
    }
}
