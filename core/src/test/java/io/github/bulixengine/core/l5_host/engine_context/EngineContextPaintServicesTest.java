package io.github.bulixengine.core.l5_host.engine_context;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.PaintServices;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * BX-107: {@code PaintServices} の差し込み（SVG の中の文字の書体・画素数の既定）が面ごとの文脈（HostServices）にあり、面同士で混ざらない。
 * 画像としての SVG と画像の固有サイズは BX-366 で文脈から外し、ビューの画像の読み方だけが答える（{@code ViewImageSourceTest}）。
 */
class EngineContextPaintServicesTest {
    private static final FontResolver RED = FontResolver.FALLBACK;
    private static final FontResolver BLUE = io.github.bulixengine.core.l1_base.text.font.SystemFonts.system();

    private static EngineContext ctx(FontResolver fonts, int pw, int ph) {
        EngineContext c = new EngineContext();
        c.updateHost(host -> host.base(b -> b.withFontResolver(fonts)).withPixelSizeFallback(u -> new int[] {pw, ph}));
        return c;
    }

    @Test
    void eachContextSeesItsOwnServices() {
        EngineContext a = ctx(RED, 1, 2);
        EngineContext b = ctx(BLUE, 3, 4);
        EngineContext.runWith(a, () -> {
            assertSame(RED, PaintServices.fontResolver());
            assertArrayEquals(new int[] {1, 2}, PaintServices.imagePixelSize("u"));
        });
        EngineContext.runWith(b, () -> {
            assertSame(BLUE, PaintServices.fontResolver());
            assertArrayEquals(new int[] {3, 4}, PaintServices.imagePixelSize("u"));
        });
        // スコープの外（global）は別面の値を見ない
        assertNotSame(RED, PaintServices.fontResolver());
    }

    @Test
    void twoThreadsRunningAtTheSameTimeDoNotMix() throws Exception {
        EngineContext a = ctx(RED, 10, 20);
        EngineContext b = ctx(BLUE, 30, 40);
        CountDownLatch go = new CountDownLatch(1);
        AtomicReference<String> failure = new AtomicReference<>();
        Thread[] ts = new Thread[2];
        for (int t = 0; t < 2; t++) {
            EngineContext mine = t == 0 ? a : b;
            FontResolver want = t == 0 ? RED : BLUE;
            int w = t == 0 ? 10 : 30;
            ts[t] = new Thread(() -> {
                try {
                    go.await();
                    EngineContext.runWith(mine, () -> {
                        for (int i = 0; i < 20_000; i++) {
                            if (PaintServices.fontResolver() != want || PaintServices.imagePixelSize("u")[0] != w) {
                                failure.compareAndSet(null, "別の面の値を読んだ（反復 " + i + "）");
                                return;
                            }
                        }
                    });
                } catch (InterruptedException e) {
                    failure.compareAndSet(null, e.toString());
                }
            });
            ts[t].start();
        }
        go.countDown();
        for (Thread t : ts) t.join();
        assertNull(failure.get());
    }

    @Test
    void updatingOneContextLeavesGlobalAndOthersAlone() {
        EngineContext a = new EngineContext();
        EngineContext.runWith(a, () -> EngineContext.current().updateHost(h -> h.base(b -> b.withFontResolver(RED))));
        FontResolver[] out = new FontResolver[1];
        EngineContext.runWith(a, () -> out[0] = PaintServices.fontResolver());
        assertSame(RED, out[0]);
        assertNull(EngineContext.global().host().fontResolver());
    }

    /** 番人: static の差し込み口（setter・volatile 欄）と、文脈の画像の取得元（BX-366 で消した SVG・固有サイズ）が PaintServices に戻らない。 */
    @Test
    void paintServicesStaysStateless() throws Exception {
        String src = Files.readString(RatchetSupport.source("PaintServices"));
        assertFalse(src.contains("public static void set"), "static setter が戻った");
        assertEquals(1, src.split("static volatile", -1).length - 1, "static volatile は文脈の引き口 1 つだけ");
        assertFalse(src.contains("svgSource()") || src.contains("intrinsicSizeResolver()"), "文脈の画像の取得元が戻った（ビューの画像の読み方へ）");
        assertFalse(Files.readString(RatchetSupport.source("ImageSizes")).contains("installDefault"));
    }
}
