package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice.Command;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import io.github.bulixengine.extension.scene3d.TextureFilter;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** BX-213M: 画像の一部の更新（{@link Texture#update}）が GPU へ送る量・求めるフレーム・取っ手の決まり。描いた絵は {@code SceneMaterialCheck#updates}。 */
class SceneTextureUpdateTest {
    private static final String PAGE = "<body style='margin:0'><viewport-3d id='a' style='display:block;width:64px;height:64px'></viewport-3d></body>";

    private static int[] fill(int n, int argb) {
        int[] px = new int[n];
        Arrays.fill(px, argb);
        return px;
    }

    private static final class Bench implements AutoCloseable {
        final RecordingGpuDevice rec = new RecordingGpuDevice();
        final GpuRenderBackend backend = new GpuRenderBackend(() -> rec, 100, 100, 1f);
        final StandaloneHost view = new StandaloneHost(PAGE, 100, 100, FontResolver.FALLBACK);
        final Scene scene = TestScenes.api(view).createScene();
        final Material material = scene.createMaterial();
        double now = 1000;

        Bench() {
            TestScenes.api(view).viewport("a").orElseThrow().setScene(scene);
            scene.add(scene.createMesh(scene.createBoxGeometry(1, 1, 1), material));
        }

        /** 描いて、送った範囲を返す。 */
        List<Command.Upload> frame() {
            int from = rec.commands().size();
            view.frame(now += 16, backend, false);
            return rec.commands().subList(from, rec.commands().size()).stream().filter(Command.Upload.class::isInstance).map(Command.Upload.class::cast).toList();
        }

        @Override
        public void close() {
            view.close();
            backend.close();
            assertEquals(0, rec.liveTextures());
        }
    }

    @Test
    void anUpdateSendsOnlyTheTilesItTouchedAndKeepsTheTexture() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(256, 256, fill(256 * 256, -1)).withMipmaps(8);
            b.material.setMap(t);
            assertTrue(b.frame().containsAll(List.of(new Command.Upload(0, 0, 0, 256, 256), new Command.Upload(8, 0, 0, 1, 1))));
            assertEquals(List.of(), b.frame(), "変わらなければ何も送らない");
            t.update(3, 3, 1, 1, new int[] {0xFF000000});
            b.frame(); // 初めての書き換えで升目に分ける
            int textures = b.rec.liveTextures();
            assertFalse(b.view.needsFrame());
            t.update(40, 70, 10, 10, fill(100, 0xFF123456));
            t.update(41, 71, 2, 2, fill(4, 0xFF654321));
            assertTrue(b.view.needsFrame(), "書き換えたら描き直す");
            List<Command.Upload> sent = b.frame();
            assertEquals(new Command.Upload(0, 32, 64, 32, 32), sent.getFirst(), "2 回の更新が同じ升目なら 1 回送る");
            assertEquals(sent.size(), sent.stream().mapToInt(Command.Upload::level).distinct().count(), "段ごとに 1 回: " + sent);
            assertTrue(sent.size() >= 6, "縮小した段も替わる: " + sent);
            assertTrue(sent.stream().allMatch(u -> u.w() <= 32 && u.h() <= 32), sent.toString());
            assertEquals(textures, b.rec.liveTextures(), "テクスチャは作り直さない");
            t.update(0, 200, 100, 8, fill(800, 0xFF0000FF)); // 横に 4 つの升目
            assertEquals(new Command.Upload(0, 0, 192, 128, 32), b.frame().getFirst());
        }
    }

    @Test
    void anUpdateWithTheSamePixelsAsksForNoFrame() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(8, 8, fill(64, 0xFF112233));
            b.material.setMap(t);
            b.frame();
            t.update(2, 2, 3, 3, fill(9, 0xFF112233));
            assertFalse(b.view.needsFrame());
            Texture loose = b.scene.createTexture(8, 8, fill(64, -1));
            loose.update(0, 0, 1, 1, new int[] {0});
            assertFalse(b.view.needsFrame(), "貼っていない画像の更新");
        }
    }

    @Test
    void everyMaterialAndHandleOfTheTextureSeesTheUpdate() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(4, 4, fill(16, -1)), copy = t.withFilter(TextureFilter.NEAREST);
            Material second = b.scene.createMaterial().setMap(t);
            b.scene.add(b.scene.createMesh(b.scene.createBoxGeometry(2, 1, 1), second));
            b.material.setMap(t);
            b.frame();
            second.getMap().update(0, 0, 4, 4, fill(16, 0xFF00FF00));
            assertSame(t, b.material.getMap());
            assertSame(t, second.getMap());
            assertEquals(1, b.frame().size(), "2 つの材質が 1 枚を分け合う");
            Material third = b.scene.createMaterial().setMap(t); // 書き換えた後に貼る
            b.scene.add(b.scene.createMesh(b.scene.createBoxGeometry(1, 2, 1), third));
            assertEquals(List.of(), b.frame());
            copy.update(0, 0, 1, 1, new int[] {0});
            assertFalse(b.view.needsFrame(), "引き方を替えた物は別の画像");
        }
    }

    @Test
    void badRegionsAndDisposedTexturesAreRefused() {
        try (Bench b = new Bench()) {
            Texture t = b.scene.createTexture(4, 3, fill(12, -1));
            b.material.setMap(t);
            b.frame();
            for (int[] r : new int[][] {{-1, 0, 1, 1}, {0, -1, 1, 1}, {0, 0, 0, 1}, {0, 0, 1, 0}, {4, 0, 1, 1}, {0, 2, 1, 2}, {2, 0, 3, 1}, {1, 0, Integer.MAX_VALUE, 1}}) {
                assertThrows(IllegalArgumentException.class, () -> t.update(r[0], r[1], r[2], r[3], new int[Math.clamp((long) r[2] * r[3], 0, 64)]), Arrays.toString(r));
            }
            assertThrows(IllegalArgumentException.class, () -> t.update(0, 0, 2, 2, new int[3]));
            assertThrows(IllegalArgumentException.class, () -> t.withMipmaps(-1));
            assertFalse(b.view.needsFrame());
            assertEquals(0, t.getMipmapLevels());
            assertEquals(2, t.withMipmaps(5).getMipmapLevels(), "1 × 1 まで");
            t.dispose();
            assertThrows(IllegalStateException.class, () -> t.update(0, 0, 1, 1, new int[1]));
            assertThrows(IllegalStateException.class, () -> t.withMipmaps(1));
            assertEquals(0, t.getMipmapLevels(), "段の数はまだ読める");
        }
    }

    /** 動く絵: 表の中の絵を替えると、周りへ伸ばした縁も替わる。 */
    @Test
    void anAtlasTileIsReplacedWithItsBorder() {
        try (Bench b = new Bench()) {
            TextureAtlas atlas = new TextureAtlas(16, 4, 2);
            for (int i = 0; i < 4; i++) atlas.add(fill(256, 0xFF000000 | i));
            Texture t = atlas.createTexture(b.scene);
            assertEquals(48, t.getWidth());
            assertEquals(2, t.getMipmapLevels());
            b.material.setMap(t);
            b.frame();
            atlas.update(t, 3, fill(256, 0xFFABCDEF));
            int[] want = new int[48 * 48];
            for (int i = 0; i < want.length; i++) want[i] = 0xFF000000 | (i / 48 / 24 * 2 + i % 48 / 24 == 3 ? 0xABCDEF : i / 48 / 24 * 2 + i % 48 / 24);
            Texture again = atlas.createTexture(b.scene);
            assertArrayEquals(want, pixels(b, t), "画像");
            assertArrayEquals(want, pixels(b, again), "次に作る画像");
            assertThrows(IndexOutOfBoundsException.class, () -> atlas.update(t, 4, fill(256, 0)));
            assertThrows(IllegalArgumentException.class, () -> atlas.update(t, 0, fill(255, 0)));
            assertThrows(IllegalArgumentException.class, () -> atlas.update(b.scene.createTexture(1, 1, new int[1]), 0, fill(256, 0)));
            assertThrows(IllegalArgumentException.class, () -> new TextureAtlas(16, 4, 5), "16 画素は 2^5 で割り切れない");
        }
    }

    private static int[] pixels(Bench b, Texture t) {
        b.material.setMap(t);
        var shown = TestScenes.world(b.view, "a").snapshot();
        var map = shown.material(shown.next(0)).baseColorMap();
        int[] out = new int[map.width() * map.height()];
        for (int i = 0; i < out.length; i++) out[i] = map.argb(i % map.width(), i / map.width());
        return out;
    }
}
