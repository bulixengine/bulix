package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.resource_access.ClasspathResources;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuImages;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuShared;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * 画像の GPU のテクスチャ（BX-396。計画書 §2.3 の {@link GpuImages}）: 同じ装置の組の上のビューは 1 枚を分け合い、何枚あっても、使っている間は
 * 送り直さない。
 *
 * <p>何が壊れていたか: 描画器ごとに 64 枚までしか覚えず、65 枚目から毎フレーム全てを捨てて送り直した（400 枚で 1 フレーム 19.5 ms〔GL〕・
 * 68.9 ms〔Vulkan〕）。同じ画像をビューの数だけ GPU に持った（16 MiB の画像を 8 ビューで 128 MiB）。</p>
 */
class SharedTexturesTest {
    private static final int W = 200, H = 160;

    private static OverrideImages.Raw raw(int size, int argb) {
        int[] px = new int[size * size];
        Arrays.fill(px, argb);
        return new OverrideImages.Raw(size, size, px, size, size);
    }

    /** {@code n} 枚の画像。{@code i<k>} の画素はずっと同じ配列。 */
    private static Function<String, OverrideImages.Raw> images(int n, int size) {
        OverrideImages.Raw[] all = new OverrideImages.Raw[n];
        for (int i = 0; i < n; i++) all[i] = raw(size, 0xFF000000 | 0x10203 * (i + 1));
        return src -> src.startsWith("i") ? all[Integer.parseInt(src.substring(1))] : null;
    }

    private static String page(int from, int to, int size) {
        StringBuilder sb = new StringBuilder("<style>body{margin:0}img{float:left}</style>");
        for (int i = from; i < to; i++) sb.append("<img src='i").append(i).append("' width=").append(size).append(" height=").append(size).append('>');
        return sb.toString();
    }

    private static final class Bench implements AutoCloseable {
        final Object group = new Object();
        final ImageStore store = ImageStore.direct();
        final GpuImages textures;
        final GpuShared shared;
        final List<RecordingGpuDevice> devices = new ArrayList<>();
        final List<GpuRenderBackend> backends = new ArrayList<>();
        final List<StandaloneHost> hosts = new ArrayList<>();
        final List<ImageProvider.Web> tables = new ArrayList<>();
        double now = 1000;

        Bench(long keep) {
            textures = GpuImages.of(ResourcePool.unlimited(), keep);
            shared = GpuShared.of(textures, ResourcePool.unlimited());
        }

        StandaloneHost open(String html, Function<String, OverrideImages.Raw> images) {
            return open(html, images, group);
        }

        StandaloneHost open(String html, Function<String, OverrideImages.Raw> images, Object group) {
            ImageProvider.Web web = ImageProvider.view(store, false, false, null, ClasspathResources.ENGINE_ONLY);
            ImageProvider p = new OverrideImages(web, images);
            RecordingGpuDevice rec = new RecordingGpuDevice().shareGroup(group);
            GpuRenderBackend b = new GpuRenderBackend(() -> rec, W, H, 1f, shared);
            b.resources().images(p);
            StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(p);
            v.clock(new Clock.Manual());
            devices.add(rec);
            backends.add(b);
            hosts.add(v);
            tables.add(web);
            return v;
        }

        void frames(int n) {
            for (int k = 0; k < n; k++) {
                now += 16;
                for (int i = 0; i < hosts.size(); i++) hosts.get(i).frame(now, backends.get(i), true);
            }
        }

        void close(int i) {
            hosts.remove(i).close();
            tables.remove(i).close();
            backends.remove(i).close();
            assertEquals(0, devices.remove(i).liveTextures(), "閉じた描画器は何も残さない");
        }

        @Override
        public void close() {
            while (!hosts.isEmpty()) close(hosts.size() - 1);
            assertEquals(0, textures.bytes());
            shared.close();
            store.close();
        }
    }

    @Test
    void viewsOnOneGpuSendAnImageOnceAndHoldItOnce() {
        for (int views : new int[]{1, 2, 8}) {
            try (Bench b = new Bench(GpuImages.KEEP_BYTES)) {
                var images = images(3, 32);
                for (int v = 0; v < views; v++) b.open(page(0, 3, 32), images);
                b.frames(3);
                assertEquals(3, b.textures.uploads(), views + " ビュー: 1 枚を 1 度だけ送る");
                assertEquals(3 * 32 * 32 * 4, b.textures.bytes(), views + " ビュー: 1 枚分だけ持つ");
                if (views > 1) {
                    b.close(0); // 送った描画器が先に閉じる
                    b.frames(3);
                    assertEquals(3, b.textures.uploads(), "残りのビューは送り直さない");
                    assertEquals(3 * 32 * 32 * 4, b.textures.bytes());
                }
            }
        }
    }

    /** 画素を送らずに開いたビューも、画像が不透明かを知る: 透ける画像の下の図形を描き、不透明な画像の下は描かない（BX-405F）。 */
    @Test
    void aViewThatOpensASharedImageKnowsWhetherItIsOpaque() {
        for (int alpha : new int[]{0xFF, 0x80}) {
            try (Bench b = new Bench(GpuImages.KEEP_BYTES)) {
                OverrideImages.Raw image = raw(16, alpha << 24 | 0x102030);
                for (int v = 0; v < 2; v++) b.open("<body style='margin:0;height:160px;background:#fff'><img src='i0' style='display:block;width:200px;height:160px'>", src -> image);
                b.frames(1);
                assertEquals(1, b.textures.uploads());
                for (GpuRenderBackend g : b.backends) {
                    assertEquals(1, g.copyCount());
                    assertEquals(alpha == 0xFF ? 1 : 0, g.hiddenShapeCount(), "不透明度 " + alpha);
                }
            }
        }
    }

    @Test
    void devicesThatCannotShareKeepTheirOwn() {
        try (Bench b = new Bench(GpuImages.KEEP_BYTES)) {
            var images = images(1, 32);
            b.open(page(0, 1, 32), images);
            b.open(page(0, 1, 32), images, new Object());
            b.frames(3);
            assertEquals(2, b.textures.uploads());
            assertEquals(2 * 32 * 32 * 4, b.textures.bytes());
        }
    }

    /** 64 枚を超えても、上限を超えても、見えている画像は送り直さない。 */
    @Test
    void visibleImagesAreSentOnceHoweverManyThereAre() {
        for (long keep : new long[]{GpuImages.KEEP_BYTES, 10 * 10 * 10 * 4}) {
            try (Bench b = new Bench(keep)) {
                b.open(page(0, 300, 10), images(300, 10));
                b.frames(1);
                long first = b.textures.uploads();
                assertEquals(300, first);
                b.frames(30);
                assertEquals(first, b.textures.uploads(), "上限 " + keep);
            }
        }
    }

    /** 違う画像は 8 枚ずつまとめて描く（BX-371 ③。以前は 1 枚ごとに描く命令を出し、GL では貼る画像の切り替えに 1 回 14 µs かかった）。 */
    @Test
    void differentImagesAreDrawnTogether() {
        for (int[] c : new int[][]{{40, 40, 5}, {120, 8, 1}, {120, 1, 1}, {9, 9, 2}}) { // 置く数・違う画像の数・描く命令
            try (Bench b = new Bench(GpuImages.KEEP_BYTES)) {
                StringBuilder html = new StringBuilder("<style>body{margin:0}div{float:left;border:1px solid #123;border-radius:2px;background:#fed}</style>");
                for (int i = 0; i < c[0]; i++) html.append("<div><img src='i").append(i % c[1]).append("' width=10 height=10></div>");
                b.open(html.toString(), images(c[1], 10));
                b.frames(2);
                b.devices.get(0).clearLog();
                b.frames(1);
                long draws = b.devices.get(0).commands().stream()
                        .filter(k -> k instanceof RecordingGpuDevice.Command.Bind bind && bind.shaderId().equals("rects")).count();
                assertEquals(c[2], draws, c[0] + " 個・" + c[1] + " 種類");
            }
        }
    }

    /** 一部だけを描き直すフレームが続いても、塗らなかった（が見えている）画像を手放さない。 */
    @Test
    void imagesOutsideTheRepaintedAreaAreStillInUse() {
        try (Bench b = new Bench(10 * 10 * 10 * 4)) {
            StandaloneHost v = b.open(page(0, 200, 10) + "<div id=s style='position:absolute;left:190px;top:150px;width:8px;height:8px;background:#f00'></div>", images(200, 10));
            b.frames(2);
            long sent = b.textures.uploads();
            for (int i = 0; i < 60; i++) {
                v.document().getElementById("s").setAttribute("style", "position:absolute;left:190px;top:150px;width:8px;height:8px;background:rgb(" + i + ",0,0)");
                b.now += 16;
                assertTrue(v.frame(b.now, b.backends.get(0), false));
            }
            b.frames(1);
            assertEquals(sent, b.textures.uploads());
        }
    }

    /** 毎フレーム違う範囲を切り出す画像（動く 9-slice）は、切り出した一部を溜め続けない。 */
    @Test
    void slicesThatKeepChangingDoNotPileUp() {
        long one = 100 * 100 * 4;
        try (Bench b = new Bench(2 * one)) {
            StandaloneHost v = b.open("<div id=d></div>", src -> SLICED);
            for (int i = 0; i < 600; i++) {
                v.document().getElementById("d").setAttribute("style", "width:60px;height:60px;border:20px solid;border-image:url(i0) " + (1 + i % 45) + " "
                        + (1 + i % 47) + " fill");
                b.frames(1);
            }
            assertTrue(b.textures.bytes() <= 6 * one, "GPU: 元の画像の " + (double) b.textures.bytes() / one + " 枚分");
            assertTrue(b.store.bytes() <= 6 * one, "ヒープ: 元の画像の " + (double) b.store.bytes() / one + " 枚分");
        }
    }

    private static final OverrideImages.Raw SLICED = raw(100, 0xFF336699);

    @Test
    void imagesNoLongerDrawnAreReleasedDownToTheLimit() {
        long one = 20 * 20 * 4;
        try (Bench b = new Bench(4 * one)) {
            StandaloneHost v = b.open("<div id=r>" + page(0, 40, 20) + "</div>", images(120, 20));
            b.frames(2);
            assertEquals(40 * one, b.textures.bytes(), "見えている分は上限を超えて持つ");
            v.document().getElementById("r").setInnerHTML(page(40, 42, 20));
            b.frames(20);
            assertTrue(b.textures.bytes() <= 6 * one, "見えなくなった分は上限まで: " + b.textures.bytes() / one + " 枚");
        }
    }
}
