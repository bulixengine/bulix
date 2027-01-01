package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.image_resources.AskedImages;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.extension.EncodedImage;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.HostImage;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.HTMLImageElement;
import java.io.ByteArrayOutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** 使い終えた画像の知らせの内側（BX-404）: 描く側と入れ違いに聞き直した名前・知らせを受けないホスト・ホストの配列の寿命。外から見た約束は {@code UnusedImagesTest}。 */
class AskedImagesTest {

    @Test
    void aNameAskedAgainAfterItWasToldIsToldAgain() {
        List<String> told = new ArrayList<>();
        AskedImages asked = new AskedImages(told::add);
        asked.answered("a");
        asked.answered("b");
        assertTrue(asked.hasFresh());
        asked.settle(List.of(), Set.of("a", "b")::contains);
        assertFalse(asked.hasFresh(), "数えた");
        asked.settle(List.of("a"), Set.of("b")::contains);
        assertEquals(List.of("a"), told);
        asked.answered("b"); // 使っている名前を、描くたびに聞く
        assertFalse(asked.hasFresh());
        asked.answered("a"); // 描く側が、前の絵のために聞き直した
        assertTrue(asked.hasFresh(), "使う数は変わらないので、聞いたことで気づく");
        asked.settle(List.of(), Set.of("b")::contains);
        assertEquals(List.of("a", "a"), told);
        asked.settle(List.of("a", "never"), Set.of("b")::contains);
        assertEquals(List.of("a", "a"), told, "聞いていない名前は知らせない");
        asked.end();
        assertEquals(List.of("a", "a", "b"), told);
        asked.answered("c"); // 閉じるのと入れ違いに答えが返った
        assertEquals(List.of("a", "a", "b", "c"), told);
    }

    /** 描く側が前の絵のために聞き直した名前は、頁に何も起きなくても、論理の側を起こして、もう 1 度知らせる。 */
    @Test
    void aNameTheDrawSideAskedForAnOldFrameWakesTheLogicSide() {
        List<String> told = new ArrayList<>();
        ImageSource host = new ImageSource() {
            @Override public HostImage load(String src) { return null; }

            @Override public void unused(String src) { told.add(src); }
        };
        try (View v = BulixEngine.html("<p id=p style='background:url(old)'>a</p>").size(20, 20).images(host).build()) {
            StandaloneHost h = ((EngineSurface) v).view();
            v.frame(16, true);
            v.post(w -> w.getDocument().getElementById("p").removeAttribute("style")).join();
            for (int i = 2; i < 5; i++) v.frame(16 * i, false);
            assertEquals(List.of("old"), told);
            assertEquals(Double.POSITIVE_INFINITY, h.untilWakeMs());
            h.paintImages().load("old", 1, 1);
            h.repaint();
            v.render(v.frames().committed().orElseThrow(), 100);
            assertEquals(0, h.untilWakeMs());
            v.frame(116, false);
            assertEquals(List.of("old", "old"), told);
            assertEquals(Double.POSITIVE_INFINITY, h.untilWakeMs());
        }
    }

    /** ホストが知らない名前は、エンジンの既定の読み方が背景で読む。文書の外の {@code <img>} がそれを待つ間は使っていて、{@code error} が届いたら使い終える。 */
    @Test
    void anImageElementOutsideTheDocumentUsesItsImageUntilTheResultArrives() {
        Queue<Runnable> work = new ArrayDeque<>();
        List<String> told = new ArrayList<>(), events = new ArrayList<>();
        try (ImageStore store = ImageStore.on(work::add, ResourcePool.unlimited(), ImageStore.KEEP_BYTES);
             SoftwareRenderBackend backend = new SoftwareRenderBackend(20, 20, 1f);
             StandaloneHost h = new StandaloneHost("<p>a</p>", 20, 20, FontResolver.FALLBACK)) {
            h.images(new OverrideImages(ImageProvider.view(store, false, false, null, ClasspathResources.ENGINE_ONLY), src -> null, src -> false, told::add));
            h.clock(new Clock.Manual());
            h.frame(16, backend, true);
            h.post(() -> {
                HtmlDocument d = (HtmlDocument) h.ui().document().root;
                var img = (HTMLImageElement) d.createElement("img");
                img.addEventListener("error", ev -> events.add("error"));
                img.setSrc("unknown.png");
            });
            for (int i = 2; i < 5; i++) h.frame(16 * i, backend, true);
            assertEquals(List.of(), told, "まだ待っている");
            while (!work.isEmpty()) work.poll().run();
            h.frame(80, backend, false);
            assertEquals(List.of("error"), events);
            assertEquals(List.of("unknown.png"), told);
        }
    }

    private static AskedImages askedBy(View.Builder b) {
        try (View v = b.size(20, 20).build()) {
            ImageProvider images = ((EngineSurface) v).view().ui().images();
            return images.asked();
        }
    }

    /** 知らせを受けない口（ラムダ・{@code load} だけを書いた口）しか無いビューは、使う画像を数えない（前と同じ費用）。 */
    @Test
    void viewsWhoseHostsDoNotListenCountNothing() {
        ImageSource plain = new ImageSource() {
            @Override public HostImage load(String src) { return null; }

            @Override public boolean isPending(String src) { return false; }
        };
        ImageSource listening = new ImageSource() {
            @Override public HostImage load(String src) { return null; }

            @Override public void unused(String src) { }
        };
        Extension scheme = ctx -> ctx.resources().register("item", listening);
        assertNull(askedBy(BulixEngine.html("a")));
        assertNull(askedBy(BulixEngine.html("a").images(src -> null)));
        assertNull(askedBy(BulixEngine.html("a").images(plain)));
        assertNotNull(askedBy(BulixEngine.html("a").images(listening)));
        assertNotNull(askedBy(BulixEngine.html("a").images(src -> null).extension(scheme)));
    }

    private static byte[] png() {
        try {
            var out = new ByteArrayOutputStream();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", out);
            return out.toByteArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** ホストが使い終えて手放した配列（画素・ファイルの中身・SVG・読めない中身）を、ビューが開いている間もエンジンは持ち続けない。 */
    @Test
    void theEngineDoesNotKeepTheArraysAHostLetGo() throws InterruptedException {
        Map<String, Supplier<Object>> makers = Map.of("pixels", () -> new int[64], "file.png", AskedImagesTest::png,
                "doc.svg", () -> "<svg xmlns='http://www.w3.org/2000/svg' width='8' height='8'/>".getBytes(StandardCharsets.UTF_8), "broken", () -> new byte[]{1, 2, 3});
        Map<String, Object> held = new ConcurrentHashMap<>();
        List<WeakReference<Object>> arrays = new ArrayList<>();
        makers.forEach((name, make) -> {
            Object data = make.get();
            held.put(name, data);
            arrays.add(new WeakReference<>(data));
        });
        ImageSource host = new ImageSource() {
            @Override
            public HostImage load(String src) {
                Object data = held.get(src);
                return data == null ? null : data instanceof int[] px ? SurfaceImage.of(8, 8, px) : new EncodedImage((byte[]) data);
            }

            @Override public void unused(String src) { held.remove(src); }
        };
        StringBuilder page = new StringBuilder("<div id=d>");
        for (String name : makers.keySet()) page.append("<img src='").append(name).append("'><p style='background:url(").append(name).append(")'>a</p>");
        try (View v = BulixEngine.html(page + "</div><p>b</p>").size(60, 200).images(host).build()) {
            v.frame(16, true);
            while (((EngineSurface) v).view().settleImages()) v.frame(16, true);
            v.frame(32, true);
            assertEquals(4, held.size());
            v.post(w -> w.getDocument().getElementById("d").remove()).join();
            v.frame(48, true);
            assertEquals(Map.of(), held);
            for (int i = 0; i < 100 && arrays.stream().anyMatch(a -> a.get() != null); i++) {
                System.gc();
                Thread.sleep(10);
            }
            assertEquals(List.of(), arrays.stream().map(WeakReference::get).filter(java.util.Objects::nonNull).map(Object::getClass).toList());
        }
    }
}
