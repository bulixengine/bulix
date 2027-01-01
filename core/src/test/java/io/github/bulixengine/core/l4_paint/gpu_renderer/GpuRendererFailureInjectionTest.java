package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.gpu.FaultyGpuDevice;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Test;

/**
 * GPU の描画器を作る・描く・大きさを変える・閉じる間の、装置と面の全ての呼び出しを 1 つずつ失敗させる（BX-389。偽物は {@link FaultyGpuDevice}）。
 * 自前の面と、ホストの場所を借りる面（BX-398）の両方で回す。どの位置で失敗しても、次のフレームは描け、閉じれば描画器の部品が作った物は残らず、どれも 1 度だけ消え、面も 1 度だけ閉じる。
 */
class GpuRendererFailureInjectionTest {
    private static final int W = 160, H = 120;

    private abstract static class Drawing extends Faults.Scene {
        final FaultyGpuDevice device = new FaultyGpuDevice(faults);
        /** ホストの場所を借りる面（命令を溜めて、番の中で流す。BX-398）を通すか。 */
        final boolean lent;
        StandaloneHost host;
        GpuRenderBackend backend;
        double now = 1000;
        boolean closing;

        Drawing(boolean lent) {
            this.lent = lent;
        }

        void open(String html) {
            host = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            backend = new GpuRenderBackend(lent ? GpuBackends.lent(Runnable::run, () -> device) : device, W, H, 1f);
        }

        void frame() {
            host.frame(now += 16, backend, true);
        }

        void style(String id, String property, String value) {
            host.ui().findNode(id).setStyleProperty(property, value);
        }

        void close() {
            closing = true;
            backend.close();
        }

        @Override
        protected void after(String when) {
            device.assertIdle(when);
            if (backend != null) {
                if (!closing) { // 失敗の後も描ける
                    backend.invalidate();
                    frame();
                    frame();
                    device.assertIdle(when + "（次のフレームの後）");
                }
                backend.close();
                backend.close();
            }
            device.assertIdle(when + "（閉じた後）");
            assertEquals(1, device.surfaceCloses, when + ": 面を閉じた回数");
            if (host != null) host.close();
        }
    }

    /** 図形・字形・画像・CPU の画素の重ね・効果の層・読み戻し・大きさの変更。 */
    private static final class Flat extends Drawing {
        Flat(boolean lent) { super(lent); }

        @Override
        protected void live() {
            open("<body style='margin:0;background:#fff;font-size:10px'>text"
                    + "<img id=a src='dyn:a' style='display:block;width:8px;height:8px'><img id=b src='dyn:b' style='display:block;width:8px;height:8px'>"
                    + "<div style='width:40px;height:20px;background:#369;filter:blur(3px)'></div>"
                    + "<div style='width:40px;height:20px;background:#c34;mix-blend-mode:multiply'></div>"
                    + "<div style='width:20px;height:20px;background:#2a5;opacity:.5;clip-path:circle(8px at 10px 10px)'></div></body>");
            Pixmap a = new Pixmap(4, 4), b = new Pixmap(4, 4);
            java.util.Arrays.fill(b.pixels(), -1);
            backend.resources().images(new ImageProvider() {
                @Override public Image load(String src, int w, int h) { return null; }
                @Override public Image load(PaintItem item, int w, int h) { return new Image("dyn:a".equals(item.text()) ? a : b, 4, 4); }
            });
            frame();
            a.markChanged();
            backend.rectOps(0); // 図形を全て CPU の画素へ描いて重ねる
            backend.invalidate();
            frame();
            backend.rectOps(RectStream.ALL_OPS);
            backend.pixmap();
            backend.resize(W + 20, H, 1f);
            host.resize(W + 20, H);
            frame();
            if (!lent) backend.present(); // 借りる面には表示する窓が無い
            backend.rectTrees(false).rectTrees(true);
            frame();
            for (String id : new String[]{"a", "b"}) { // 描く範囲を全て覆う画像（貼るだけの命令。始めは透ける画像、次は不透明な画像。BX-405F）
                style(id, "position", "absolute");
                style(id, "inset", "0");
                style(id, "width", "100vw");
                style(id, "height", "100vh");
                backend.invalidate();
                frame();
            }
            assertTrue(faults.failed != null || backend.copyCount() >= 2, "貼るだけの命令を使っていない");
            close();
        }
    }

    /** 保つ層を作り、動かし、大きさを変え、捨てる。 */
    private static final class Layers extends Drawing {
        Layers(boolean lent) { super(lent); }

        @Override
        protected void live() {
            open("<body style='margin:0;background:#fff'>"
                    + "<div id=card style='will-change:transform;transform:translate(1px,0);width:120px;height:90px;overflow:hidden'>"
                    + "<p style='margin:1px;border-radius:6px;background:linear-gradient(90deg,#fde,#def);box-shadow:0 1px 3px #0004'>retained line</p>".repeat(14) + "</div>"
                    + "<div id=glow style='will-change:transform;width:60px;height:30px;filter:blur(2px)'><b style='background:#36c'>glow</b></div></body>");
            for (int i = 0; i < 4; i++) {
                style("card", "transform", "translate(" + 3 * i + "px," + i + "px)");
                frame();
            }
            assertTrue(faults.failed != null || backend.retainedLayerBytes() > 0, "保つ層を使っていない");
            style("card", "width", "124px");
            frame();
            style("card", "will-change", "auto");
            style("card", "transform", "none");
            frame();
            close();
        }
    }

    /** 3D の窓: 画像つきの材質・影・ブルーム・MSAA、大きさの変更、窓を外す。 */
    private static final class Scenes extends Drawing {
        Scenes(boolean lent) { super(lent); }

        @Override
        protected void live() {
            open("<body style='margin:0'><viewport-3d id=a style='display:block;width:48px;height:32px'></viewport-3d>"
                    + "<viewport-3d id=b style='display:block;width:32px;height:32px'></viewport-3d></body>");
            Scene scene = TestScenes.api(host).createScene();
            Viewport3D a = TestScenes.api(host).viewport("a").orElseThrow(), b = TestScenes.api(host).viewport("b").orElseThrow();
            a.setScene(scene);
            b.setScene(scene);
            a.setBloom(0.5, 1, 4);
            DirectionalLight sun = scene.createDirectionalLight(0xFFFFFF, 1);
            sun.setDirection(0.3, -1, -0.5);
            sun.setCastShadow(true);
            scene.add(sun);
            Material skin = scene.createMaterial().setMap(scene.createTexture(2, 2, new int[]{-1, 0xFF000000, -1, 0xFFFF0000}));
            Mesh box = scene.createMesh(scene.createBoxGeometry(1, 1, 1), skin);
            scene.add(box);
            frame();
            for (int i = 0; i < 70; i++) scene.add(scene.createMesh(scene.createBoxGeometry(0.1, 0.1, 0.1 + 0.01 * (i % 3)), skin));
            style("a", "width", "64px");
            frame();
            host.document().getElementById("b").remove();
            a.setBloom(0.5, 1, 9);
            frame();
            close();
        }
    }

    @Test void everyCallOfFlatDrawingMayFail() { Faults.failEveryCall(() -> new Flat(false)); }

    @Test void everyCallOfRetainedLayersMayFail() { Faults.failEveryCall(() -> new Layers(false)); }

    @Test void everyCallOfScenesMayFail() { Faults.failEveryCall(() -> new Scenes(false)); }

    @Test void everyCallOfFlatDrawingOnTheHostMayFail() { Faults.failEveryCall(() -> new Flat(true)); }

    @Test void everyCallOfRetainedLayersOnTheHostMayFail() { Faults.failEveryCall(() -> new Layers(true)); }

    @Test void everyCallOfScenesOnTheHostMayFail() { Faults.failEveryCall(() -> new Scenes(true)); }
}
