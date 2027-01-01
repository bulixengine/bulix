package io.github.bulixengine.spi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 独自のスキームの資源の解決（{@code ctx.resources().register(scheme, source)}。計画書 §2.5 の BX-363B）: {@code <img>}・CSS の
 * {@code url()}・画像の独自要素が同じ口を通り、登録したビューにだけ効く。登録したスキームは他へ回さず、登録の無いスキームの URL はファイルにも
 * 届かない。
 */
class ExtensionResourcesTest {

    private static final int WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    private static SurfaceImage solid(int argb) {
        int[] px = new int[10 * 10];
        java.util.Arrays.fill(px, argb);
        return SurfaceImage.of(10, 10, px);
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    @Test
    void imagesBackgroundsAndImageElementsUseTheSchemeOfTheirView() {
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        Extension items = ctx -> {
            ctx.resources().register("Item", src -> {
                asked.add(src);
                return src.endsWith("ruby") ? solid(RED) : src.endsWith("lapis") ? solid(BLUE) : null;
            });
            ctx.elements().define("x-item").image((attrs, src) -> "item:" + attrs.getOrDefault("id", "")).register();
        };
        String html = "<html><body style='margin:0'><img src='ITEM:ruby' style='display:block'>"
                + "<div style='width:10px;height:10px;background:url(item:lapis)'></div>"
                + "<x-item id='ruby' style='display:block'></x-item><img src='item:none' style='display:block'></body></html>";
        try (BulixEngine engine = BulixEngine.builder().build();
             View a = engine.createView().size(40, 60).clearColor(WHITE).html(html).extension(items).build();
             View b = engine.createView().size(40, 60).clearColor(WHITE).html(html).build()) {
            a.frame(0, true);
            b.frame(0, true);
            assertEquals(RED, pixel(a, 5, 5), "スキームの大文字と小文字を区別しない");
            assertEquals(BLUE, pixel(a, 5, 15), "CSS の url() も同じ口");
            assertEquals(RED, pixel(a, 5, 25), "画像の独自要素の参照先も同じ口");
            assertTrue(asked.contains("item:none"), asked.toString());
            for (int y : new int[] {5, 15, 25}) assertEquals(WHITE, pixel(b, 5, y), "他のビューには効かない");
        }
    }

    @Test
    void aRegisteredSchemeIsAnsweredOnlyByItsResolver() {
        List<String> viewAsked = Collections.synchronizedList(new ArrayList<>());
        Extension empty = ctx -> ctx.resources().register("item", src -> null);
        String html = "<html><body style='margin:0'><img src='item:x' style='display:block'><img src='other:y' style='display:block'></body></html>";
        try (View v = BulixEngine.html(html).size(40, 40).clearColor(WHITE).extension(empty).images(src -> {
            viewAsked.add(src);
            return solid(RED);
        }).build()) {
            v.frame(0, true);
            assertFalse(viewAsked.contains("item:x"), "登録したスキームはビューの差し込みへ回さない: " + viewAsked);
            assertTrue(viewAsked.contains("other:y"), "登録の無いスキームはビューの差し込みが答えてよい: " + viewAsked);
            assertEquals(WHITE, pixel(v, 5, 5));
        }
    }

    /**
     * 登録の無いスキームの URL はローカルのファイルの名前として読まない（BX-363B で見つけた穴: POSIX では {@code foo:bar.png} が基準の
     * ディレクトリの下の同名のファイルへ届いていた）。Windows はその名前のファイルを作れないので、作れる OS でだけ確かめる。
     */
    @Test
    void unregisteredSchemesNeverReachLocalFiles(@TempDir Path dir) throws Exception {
        var img = new java.awt.image.BufferedImage(10, 10, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 10; y++) for (int x = 0; x < 10; x++) img.setRGB(x, y, RED);
        javax.imageio.ImageIO.write(img, "png", dir.resolve("plain.png").toFile());
        String page = "<html><body style='margin:0'><img src='plain.png' style='display:block'><img src='foo:bar.png' style='display:block'></body></html>";
        try (View v = BulixEngine.html(page).size(40, 40).clearColor(WHITE).localImages(dir).build()) {
            v.frame(0, true);
            assertEquals(RED, pixel(v, 5, 5), "基準のディレクトリの下のファイルは読む（対照）");
        }
        Path schemeLike;
        try {
            schemeLike = dir.resolve("foo:bar.png");
            Files.copy(dir.resolve("plain.png"), schemeLike);
        } catch (java.nio.file.InvalidPathException | java.io.IOException e) {
            Assumptions.abort("この OS は : を含むファイルの名前を作れない");
            return;
        }
        assertTrue(Files.isRegularFile(schemeLike));
        try (View v = BulixEngine.html(page).size(40, 40).clearColor(WHITE).localImages(dir).build()) {
            v.frame(0, true);
            assertEquals(RED, pixel(v, 5, 5));
            assertEquals(WHITE, pixel(v, 5, 15), "foo: はスキームなので同名のファイルを読まない");
        }
    }

    @Test
    void schemeNamesAndConflictsAreChecked() {
        try (BulixEngine engine = BulixEngine.builder().build()) {
            for (String bad : List.of("http", "HTTPS", "data", "file", "classpath", "x", "1x", "a b", "a_b", "")) {
                Extension e = ctx -> ctx.resources().register(bad, src -> null);
                assertThrows(IllegalArgumentException.class, () -> engine.createView().size(20, 20).extension(e).build(), bad);
            }
            Extension first = ctx -> ctx.resources().register("item", src -> null);
            Extension second = ctx -> ctx.resources().register("ITEM", src -> null);
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> engine.createView().size(20, 20).extension(first).extension(second).build());
            assertTrue(e.getMessage().contains(first.getClass().getName()) && e.getMessage().contains(second.getClass().getName()), e.getMessage());
            assertEquals(List.of(), engine.views());
            ExtensionContext[] kept = new ExtensionContext[1];
            try (View v = engine.createView().size(20, 20).extension(ctx -> kept[0] = ctx).build()) {
                assertThrows(IllegalStateException.class, () -> kept[0].resources());
            }
        }
    }
}
