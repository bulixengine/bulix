package io.github.bulixengine.core.l1_base.scene3d.material;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Scene3DUploadPlan;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LinearColor;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** X3-2: ベースカラー画像のサンプリング（GPU の線形補間と同じ規則）と、画像ごとのバッチ分割。 */
class Texture3DTest {

    /** 2×2: 左上 赤・右上 緑・左下 青・右下 白（α 255）。 */
    private static Texture3D quad() {
        return new Texture3D(2, 2, new int[]{0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF});
    }

    private static float[] at(Texture3D t, float u, float v, boolean repeat) {
        float[] out = new float[8];
        t.sample(u, v, repeat, 0f, WorkingColor.LINEAR, out);
        return Arrays.copyOf(out, 4);
    }

    @Test
    void texelCentersReturnExactlyThatTexel() {
        Texture3D t = quad();
        assertArrayEquals(new float[]{1, 0, 0, 1}, at(t, 0.25f, 0.25f, false), 1e-5f);
        assertArrayEquals(new float[]{0, 1, 0, 1}, at(t, 0.75f, 0.25f, false), 1e-5f);
        assertArrayEquals(new float[]{0, 0, 1, 1}, at(t, 0.25f, 0.75f, false), 1e-5f);
    }

    @Test
    void theCenterOfTheImageAveragesAllFourTexels() {
        float[] c = at(quad(), 0.5f, 0.5f, false);
        assertEquals(0.5f, c[0], 1e-5f);
        assertEquals(0.5f, c[1], 1e-5f);
        assertEquals(0.5f, c[2], 1e-5f);
    }

    @Test
    void outsideTheImageClampsToTheEdgeWithoutRepeat() {
        Texture3D t = quad();
        assertArrayEquals(at(t, 0.25f, 0.25f, false), at(t, -3f, -3f, false), 1e-5f);
        assertArrayEquals(at(t, 0.75f, 0.75f, false), at(t, 9f, 9f, false), 1e-5f);
    }

    @Test
    void repeatTilesTheImage() {
        Texture3D t = quad();
        assertArrayEquals(at(t, 0.3f, 0.6f, true), at(t, 2.3f, -0.4f, true), 1e-4f);
        assertArrayEquals(at(t, 0.3f, 0.6f, false), at(t, 0.3f, 0.6f, true), 1e-6f);
    }

    @Test
    void alphaIsInterpolatedToo() {
        Texture3D t = new Texture3D(2, 1, new int[]{0xFF000000, 0x00000000});
        assertEquals(0.5f, at(t, 0.5f, 0.5f, false)[3], 1e-5f);
    }

    @Test
    void levelsShrinkDownToOnePixelAndAreMixedByTheFootprint() {
        Texture3D t = new Texture3D(8, 2, new int[] {-1, -1, -1, -1, -1, -1, -1, -1, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000});
        assertEquals(1, t.levels());
        assertSame(t, t.mipmaps(0));
        Texture3D m = t.mipmaps(99);
        assertEquals(4, m.levels());
        assertEquals("4x1 2x1 1x1", m.level(1).width() + "x" + m.level(1).height() + " " + m.level(2).width() + "x" + m.level(2).height() + " " + m.level(3).width() + "x" + m.level(3).height());
        assertNotSame(t.slot(), m.slot(), "別の画像");
        assertEquals(2, t.mipmaps(1).levels());
        float[] out = new float[8];
        float half = LinearColor.channel(0xBC, 0);
        for (float lod : new float[] {-3f, 0f, 0.25f, 1f, 2.5f, 40f}) { // 上の行の真ん中: 元の段は白、縮めた段は灰色
            m.sample(0.5f, 0.25f, false, lod, WorkingColor.LINEAR, out);
            float part = Math.clamp(lod, 0f, 1f);
            assertEquals(1f + (half - 1f) * part, out[0], 1e-5f, "段 " + lod);
            assertEquals(1f, out[3], 1e-6f);
            t.sample(0.5f, 0.25f, false, lod, WorkingColor.LINEAR, out);
            assertEquals(1f, out[0], 1e-6f, "縮めた段の無い画像は、いつも元の大きさ");
        }
    }

    @Test
    void anUpdateMakesTheNextVersionOfTheSameImage() {
        Texture3D t = quad().mipmaps(9), next = t.with(1, 0, 1, 2, new int[] {0xFF000000, 0xFF000000});
        assertSame(t.slot(), next.slot());
        assertEquals(0xFF00FF00, t.argb(1, 0));
        assertEquals(0xFF000000, next.argb(1, 0));
        assertEquals(0xFFFF0000, next.argb(0, 0));
        assertNotEquals(t.level(1).argb(0, 0), next.level(1).argb(0, 0), "縮めた段も替わる");
        assertSame(next, next.with(1, 0, 1, 2, new int[] {0xFF000000, 0xFF000000}));
        assertNotSame(next.slot(), next.nearest(true).slot(), "引き方を替えた物は別の画像");
    }

    @Test
    void invalidSizesAreRejectedAndPixelsAreCopied() {
        assertThrows(IllegalArgumentException.class, () -> new Texture3D(0, 1, new int[1]));
        assertThrows(IllegalArgumentException.class, () -> new Texture3D(2, 2, new int[3]));
        int[] px = {0xFFFF0000};
        Texture3D t = new Texture3D(1, 1, px);
        px[0] = 0;
        assertEquals(0xFFFF0000, t.argb(0, 0), "呼び出し側の配列を後から変えても影響しない");
    }

    @Test
    void materialsWithDifferentImagesNeverShareADrawBatch() {
        Scene3DWorld w = new Scene3DWorld();
        ViewportState wView = TestScenes.of(w);
        wView.camera().lookAt(0, 0, 5, 0, 0, 0, 0, 1, 0);
        wView.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        MeshHandle box = w.geometry().createBox(1, 1, 1);
        Texture3D a = quad(), b = quad();
        MaterialDesc ma = w.materials().register(0xFFFFFFFF, 0, 0.5f, 0, 0, null, false, false, a, false);
        MaterialDesc mb = w.materials().register(0xFFFFFFFF, 0, 0.5f, 0, 0, null, false, false, b, false);
        for (MaterialDesc m : new MaterialDesc[]{ma, mb}) {
            int n = w.arena().allocateNode();
            w.arena().setMesh(n, box.meshId());
            w.arena().setMaterial(n, m.materialId());
        }
        Scene3DUploadPlan plan = plan(wView, 64, 64);
        Set<Texture3D> seen = new HashSet<>();
        for (int i = 0; i < plan.batchCount(); i++) {
            assertNotNull(plan.batchLook(i).baseColorMap());
            seen.add(plan.batchLook(i).baseColorMap());
        }
        assertEquals(2, seen.size(), "同じ形・同じ材質設定でも、画像が違えば別のドロー");
        assertEquals(2, plan.batchCount());
    }

    @Test
    void anUntexturedMaterialHasNoImageInItsBatch() {
        Scene3DWorld w = new Scene3DWorld();
        ViewportState wView = TestScenes.of(w);
        wView.camera().lookAt(0, 0, 5, 0, 0, 0, 0, 1, 0);
        wView.camera().setPerspective((float) Math.toRadians(45), 1f, 0.1f, 50f);
        MeshHandle box = w.geometry().createBox(1, 1, 1);
        int n = w.arena().allocateNode();
        w.arena().setMesh(n, box.meshId());
        w.arena().setMaterial(n, w.materials().registerColor(0xFF336699).materialId());
        Scene3DUploadPlan plan = plan(wView, 64, 64);
        assertEquals(1, plan.batchCount());
        assertNull(plan.batchLook(0).baseColorMap());
    }

    /** 描画の側と同じ手順の計画（論理の側の写しを、描く範囲の縦横比のカメラでまとめる。BX-248B）。 */
    private static Scene3DUploadPlan plan(ViewportState w, int width, int height) {
        ViewportSnapshot s = w.snapshot();
        Scene3DUploadPlan p = new Scene3DUploadPlan();
        new InstancedBatcher().preparePlan(s.world(), s.cameraInto(new CameraSpec(), width, height), p);
        return p;
    }
}
