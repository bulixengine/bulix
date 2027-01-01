package io.github.bulixengine.spi.element;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.spi.Extension;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 独自の置換要素の採寸と描画（計画書 §2.5 の BX-363C）: 固有の大きさは属性から箱を作るときに決まり（配置の途中で呼ばない）、
 * 中身は描画の側の描き手が返した画素を内容の矩形へ貼る。角の丸み・不透明度・変形はエンジンが合わせ、当たりも同じ形で判定する。
 * 外の事情の変化は {@code view.invalidate()} の paint（版を進めて描き直す）と layout（測り直す）で届く。
 */
class ElementRendererTest {

    private static SurfaceImage solid(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return SurfaceImage.of(w, h, px);
    }

    private static int px(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    private static DOMRect rect(View v, String id) throws Exception {
        AtomicReference<DOMRect> r = new AtomicReference<>();
        v.post(w -> r.set(w.getDocument().getElementById(id).getBoundingClientRect())).get(10, TimeUnit.SECONDS);
        return r.get();
    }

    private static ElementHandle handle(View v, String id) throws Exception {
        AtomicReference<ElementHandle> h = new AtomicReference<>();
        v.post(w -> h.set(v.elements().handle(w.getDocument().getElementById(id)))).get(10, TimeUnit.SECONDS);
        return h.get();
    }

    private static void near(int expected, int actual, int tolerance, String what) {
        for (int shift = 0; shift < 32; shift += 8) {
            int a = (expected >>> shift) & 0xFF, b = (actual >>> shift) & 0xFF;
            assertTrue(Math.abs(a - b) <= tolerance, what + ": 期待 " + Integer.toHexString(expected) + " 実際 " + Integer.toHexString(actual));
        }
    }

    @Test
    void intrinsicSizeComesFromAttributesAndIsMeasuredOnlyWhenTheyChange() throws Exception {
        AtomicInteger measured = new AtomicInteger();
        Extension gauges = ctx -> {
            ctx.elements().define("x-gauge").intrinsicSize(a -> {
                measured.incrementAndGet();
                return IntrinsicSize.of(Float.parseFloat(a.getOrDefault("data-w", "40")), 20);
            }).register();
            ctx.elements().define("x-wide").intrinsicSize(a -> IntrinsicSize.fillingWidth(64, 30)).register();
            ctx.elements().define("x-plain").renderer(slot -> null).register();
        };
        String html = "<body style='margin:0'><x-gauge id='g' data-w='40'></x-gauge>"
                + "<div><x-gauge id='c' data-w='40' style='width:80px'></x-gauge></div>"
                + "<div style='width:150px'><x-wide id='w'></x-wide></div><div style='width:40px'><x-wide id='n'></x-wide></div>"
                + "<x-plain id='p'></x-plain><p id='t'>text</p></body>";
        try (View v = BulixEngine.html(html).size(300, 400).extension(gauges).build()) {
            v.frame(0, true);
            DOMRect g = rect(v, "g"), c = rect(v, "c"), w = rect(v, "w"), n = rect(v, "n"), p = rect(v, "p");
            assertEquals(40, g.getWidth(), 0.01);
            assertEquals(20, g.getHeight(), 0.01);
            assertEquals(80, c.getWidth(), 0.01);
            assertEquals(40, c.getHeight(), 0.01, "幅だけを CSS で決めると、固有の比で高さが決まる（canvas と同じ）");
            assertEquals(150, w.getWidth(), 0.01, "fillingWidth は包含ブロックの幅いっぱい");
            assertEquals(30, w.getHeight(), 0.01);
            assertEquals(64, n.getWidth(), 0.01, "最小の幅より狭くしない");
            assertEquals(300, p.getWidth(), 0.01, "intrinsicSize の無い描き手の要素は canvas と同じ 300 x 150");
            assertEquals(150, p.getHeight(), 0.01);
            int after = measured.get();
            assertEquals(2, after, "箱を作るときに要素ごとに 1 度");
            v.post(win -> win.getDocument().getElementById("t").setTextContent("other")).get(10, TimeUnit.SECONDS);
            v.frame(16, true);
            assertEquals(after, measured.get(), "ほかの要素の変化と配置では測り直さない");
            v.post(win -> win.getDocument().getElementById("g").setAttribute("data-w", "70")).get(10, TimeUnit.SECONDS);
            v.frame(32, true);
            assertEquals(70, rect(v, "g").getWidth(), 0.01, "属性が変われば測り直す");
            assertEquals(after + 1, measured.get());
        }
    }

    @Test
    void rendererPixelsFillTheContentBoxAtDevicePixelsOnTheRenderSide() throws Exception {
        List<HostDrawSlot> slots = Collections.synchronizedList(new ArrayList<>());
        List<String> threads = Collections.synchronizedList(new ArrayList<>());
        Extension swatch = ctx -> ctx.elements().define("x-swatch").intrinsicSize(a -> IntrinsicSize.of(40, 30)).renderer(slot -> {
            slots.add(slot);
            threads.add(Thread.currentThread().getName());
            return HostDrawing.pixels(solid(slot.pixelWidth(), slot.pixelHeight(), Integer.parseUnsignedInt(slot.attributes().get("data-c"), 16)));
        }).register();
        String html = "<body style='margin:0;background:#fff'>"
                + "<x-swatch id='s' data-c='ff2244cc' style='display:block;margin:10px;padding:5px;border:5px solid #000;background:#0f0'></x-swatch></body>";
        try (View v = BulixEngine.html(html).size(120, 100).devicePixelRatio(2f).workerThread().extension(swatch).build()) {
            String[] logic = new String[1];
            v.post(w -> logic[0] = Thread.currentThread().getName()).get(10, TimeUnit.SECONDS);
            v.stepLogic(0); // ワーカー方式: 論理の側でフレームを確定させ、描画の側（このスレッド）で描く
            v.post(w -> { }).get(10, TimeUnit.SECONDS);
            assertTrue(v.render(v.frames().committed().orElseThrow(), 0));
            HostDrawSlot slot = slots.get(slots.size() - 1);
            assertEquals(40, slot.contentWidth(), 0.01);
            assertEquals(30, slot.contentHeight(), 0.01);
            assertEquals(80, slot.pixelWidth(), "求める画素は CSS px に DPR を掛けたもの");
            assertEquals(60, slot.pixelHeight());
            assertEquals("ff2244cc", slot.attributes().get("data-c"), "属性の写し: " + slot.attributes());
            assertFalse(slot.attributes().containsKey("id") || slot.attributes().containsKey("style"), "id・class・style は写さない（見た目は CSS）");
            assertEquals("s", slot.id(), "作者の id は属性と別に渡す（描き手が利用者の状態と結ぶ鍵。BX-365F）");
            assertThrows(UnsupportedOperationException.class, () -> slot.attributes().put("x", "y"), "写しは変更不可");
            assertFalse(threads.contains(logic[0]), "描き手は論理の側のスレッドで呼ばない: " + threads + " / " + logic[0]);
            // 内容の矩形（margin 10 + border 5 + padding 5 = 20 から 40 x 30）だけに貼り、padding は背景、border は黒
            near(0xFF2244CC, px(v, 2 * 40, 2 * 35), 2, "内容の矩形の中");
            near(0xFF00FF00, px(v, 2 * 17, 2 * 35), 2, "padding は CSS の背景");
            near(0xFF000000, px(v, 2 * 12, 2 * 35), 2, "枠は CSS の枠");
        }
    }

    @Test
    void externalChangesRedrawWithANewVersionAndRemeasureOnLayoutInvalidation() throws Exception {
        AtomicInteger color = new AtomicInteger(0xFFCC0000);
        AtomicInteger width = new AtomicInteger(40);
        AtomicInteger calls = new AtomicInteger();
        long[] lastVersion = {-1};
        SurfaceImage[] cached = new SurfaceImage[1];
        Extension live = ctx -> ctx.elements().define("x-live").intrinsicSize(a -> IntrinsicSize.of(width.get(), 20)).renderer(slot -> {
            calls.incrementAndGet();
            if (slot.version() != lastVersion[0]) { // 版が同じ間は覚えた中身を返す
                lastVersion[0] = slot.version();
                cached[0] = solid(slot.pixelWidth(), slot.pixelHeight(), color.get());
            }
            return HostDrawing.pixels(cached[0]);
        }).register();
        try (View v = BulixEngine.html("<body style='margin:0;background:#fff'><x-live id='l'></x-live></body>").size(100, 60).extension(live).build()) {
            v.frame(0, true);
            near(0xFFCC0000, px(v, 10, 10), 1, "最初の中身");
            long first = lastVersion[0];
            color.set(0xFF0000CC);
            v.frame(16, true);
            near(0xFFCC0000, px(v, 10, 10), 1, "知らせが無ければ同じ版（描き手は覚えた中身を返す）");
            assertEquals(first, lastVersion[0]);
            ElementHandle h = handle(v, "l");
            v.invalidate().paint(h);
            v.frame(32, true);
            assertTrue(lastVersion[0] > first, "paint の知らせで版が進む");
            near(0xFF0000CC, px(v, 10, 10), 1, "新しい中身");
            assertEquals(40, rect(v, "l").getWidth(), 0.01);
            width.set(70);
            v.invalidate().layout(h);
            v.frame(48, true);
            assertEquals(70, rect(v, "l").getWidth(), 0.01, "layout の知らせで測り直す");
            near(0xFF0000CC, px(v, 65, 10), 1, "広がった矩形にも貼る");
            long beforeRename = lastVersion[0];
            v.post(w -> w.getDocument().getElementById("l").setAttribute("id", "m")).get(10, TimeUnit.SECONDS);
            v.frame(64, true);
            assertTrue(lastVersion[0] > beforeRename, "作者の id が変われば版が進む（描き手が id で結ぶ状態を引き直す。BX-365F）");
            assertTrue(calls.get() >= 4);
        }
    }

    /** 角の丸み・半透明・変形の下でも、中身はエンジンが 1 回で合わせて描き、当たりも同じ形で決まる。 */
    @Test
    void roundedTranslucentTransformedContentIsComposedAndHitTestedByTheEngine() throws Exception {
        Extension red = ctx -> ctx.elements().define("x-red").intrinsicSize(a -> IntrinsicSize.of(60, 20))
                .renderer(slot -> HostDrawing.pixels(solid(slot.pixelWidth(), slot.pixelHeight(), 0xFFFF0000))).register();
        String html = "<body style='margin:0;background:#fff'>"
                + "<x-red id='bar' style='position:absolute;left:20px;top:40px;transform:rotate(90deg)'></x-red>"
                + "<x-red id='dot' style='position:absolute;left:110px;top:20px;width:60px;height:60px;border-radius:50%;opacity:0.5'></x-red>"
                + "</body>";
        try (View v = BulixEngine.html(html).size(200, 120).extension(red).build()) {
            v.frame(0, true);
            // 縦にした棒: 中心 (50, 50)。縦の向きは中身、横の向きは外
            near(0xFFFF0000, px(v, 50, 30), 2, "回した棒の上の側");
            near(0xFFFFFFFF, px(v, 30, 50), 2, "回す前の棒の左の端は外");
            // 半透明の円: 中心 (140, 50)。角は丸みの外
            near(0xFFFF8080, px(v, 140, 50), 3, "半透明は 1 回だけ合わせる（白の上の 50% の赤）");
            near(0xFFFFFFFF, px(v, 113, 23), 2, "丸みの外は描かない");
            FrameSnapshot f = v.frames().drawn().orElseThrow();
            ElementHandle bar = handle(v, "bar"), dot = handle(v, "dot");
            assertEquals(bar, f.hitTest(50, 30).orElseThrow().element(), "回した後の形で当たる");
            assertNotEquals(bar, f.hitTest(30, 50).map(r -> r.element()).orElse(null), "回す前の形では当たらない");
            assertEquals(dot, f.hitTest(140, 50).orElseThrow().element());
            assertNotEquals(dot, f.hitTest(113, 23).map(r -> r.element()).orElse(null), "丸みの外は当たらない");
        }
    }

    @Test
    void failingOrEmptyRenderersDrawOnlyTheCssBoxAndOthersContinue() {
        Extension mixed = ctx -> {
            ctx.elements().define("x-boom").intrinsicSize(a -> IntrinsicSize.of(20, 20)).renderer(slot -> {
                throw new IllegalStateException("描き手の失敗");
            }).register();
            ctx.elements().define("x-none").intrinsicSize(a -> IntrinsicSize.of(20, 20)).renderer(slot -> null).register();
            ctx.elements().define("x-ok").intrinsicSize(a -> IntrinsicSize.of(20, 20))
                    .renderer(slot -> HostDrawing.pixels(solid(slot.pixelWidth(), slot.pixelHeight(), 0xFF0000FF))).register();
        };
        String html = "<body style='margin:0;background:#fff'><x-boom style='display:block;background:#0f0'></x-boom>"
                + "<x-none style='display:block;background:#ff0'></x-none><x-ok style='display:block'></x-ok></body>";
        try (View v = BulixEngine.html(html).size(40, 60).extension(mixed).build()) {
            assertTrue(v.frame(0, true));
            near(0xFF00FF00, px(v, 10, 10), 1, "失敗した描き手の要素は CSS の背景だけ");
            near(0xFFFFFF00, px(v, 10, 30), 1, "null の描き手の要素は CSS の背景だけ");
            near(0xFF0000FF, px(v, 10, 50), 1, "ほかの要素は描く");
            assertTrue(v.frame(16, true), "次のフレームも描ける");
        }
    }

    @Test
    void sizingAndRenderingCombineOnlyWithEachOther() {
        List<Extension> invalid = List.of(
                ctx -> ctx.elements().define("x-a").expand((a, i) -> "").intrinsicSize(a -> null).register(),
                ctx -> ctx.elements().define("x-b").image((a, s) -> s).renderer(s -> null).register(),
                ctx -> ctx.elements().define("x-c").renderer(s -> null).image((a, s) -> s).register(),
                ctx -> ctx.elements().define("x-d").intrinsicSize(a -> null).expand((a, i) -> "").register());
        try (BulixEngine engine = BulixEngine.builder().build()) {
            for (Extension e : invalid) assertThrows(IllegalStateException.class, () -> engine.createView().size(20, 20).extension(e).build());
            assertEquals(List.of(), engine.views());
        }
        assertThrows(IllegalArgumentException.class, () -> new IntrinsicSize(-1, 10, Float.NaN, false));
        assertThrows(IllegalArgumentException.class, () -> new IntrinsicSize(10, Float.POSITIVE_INFINITY, Float.NaN, false));
        assertThrows(IllegalArgumentException.class, () -> new IntrinsicSize(10, 10, 0, false));
        assertThrows(IllegalArgumentException.class, () -> HostDrawing.texture(0, 10, 10));
        assertEquals(Float.NaN, IntrinsicSize.of(0, 10).aspectRatio());
    }
}
