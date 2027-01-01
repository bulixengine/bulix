package io.github.bulixengine.test_support.renderer_checks.scenes_3d;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.PixelDifference;

import java.util.Arrays;

/** 同じ 3D のシーン（{@link Scene3DSamples}）を GPU と CPU で描き、縁と量子化の差だけを許して同じ絵になる。 */
public final class Scene3DParityCheck {
    private static final int SIZE = 160, PIXELS = SIZE * SIZE;

    private Scene3DParityCheck() { }

    /** 形・材質・1 つの光。差は最大でも数段階。 */
    public static void shapesAndMaterials(GpuUnderTest gpu) {
        Pixmap got = gpu(gpu, Scene3DSamples.parity(), SIZE), want = cpu(Scene3DSamples.parity(), SIZE);
        PixelDifference d = PixelDifference.of(got, want, 2);
        double mean = 0;
        for (int i = 0; i < PIXELS; i++) mean += PixelDifference.channel(got.pixels()[i], want.pixels()[i]) / (double) PIXELS;
        assertTrue(mean < 0.5, "平均差 " + mean);
        assertTrue(d.over() < PIXELS * 0.005, "2 を超える画素が 0.5% 以上: " + d.over());
        assertTrue(d.max() <= 24, "最大差 " + d.max());
    }

    /** にじみ（ブルーム）。効いていること〔発光球の周りの背景が、無いときより明るい〕も見る。 */
    public static void bloom(GpuUnderTest gpu) {
        Pixmap want = cpu(Scene3DSamples.bloomParity(), SIZE), plain = cpu(Scene3DSamples.parity(), SIZE);
        long gain = 0;
        for (int i = 0; i < PIXELS; i++) gain += Math.max(0, (want.pixels()[i] >> 16 & 0xFF) - (plain.pixels()[i] >> 16 & 0xFF));
        assertTrue(gain > 2000, "ブルームが効いていない: " + gain);
        assertClose(gpu(gpu, Scene3DSamples.bloomParity(), SIZE), want);
    }

    /** 追加の光。絵を変えていることも見る。 */
    public static void extraLights(GpuUnderTest gpu) {
        Pixmap want = cpu(Scene3DSamples.multiLight(), SIZE);
        int changed = PixelDifference.of(want, cpu(Scene3DSamples.parity(), SIZE), 8).over();
        assertTrue(changed > 1500, "追加ライトが絵を変えている: " + changed);
        assertClose(gpu(gpu, Scene3DSamples.multiLight(), SIZE), want);
    }

    /** 画像を貼った材質。市松の明暗が絵に出ていることも見る（ベタ塗りなら赤成分がどちらかに偏る）。 */
    public static void textures(GpuUnderTest gpu) {
        Pixmap want = cpu(Scene3DSamples.textured(), SIZE);
        long bright = Arrays.stream(want.pixels()).filter(px -> (px >> 16 & 0xFF) > 150).count();
        assertTrue(bright > 300, "市松の明るい升が出ている: " + bright);
        assertClose(gpu(gpu, Scene3DSamples.textured(), SIZE), want);
    }

    /** 地形。 */
    public static void terrain(GpuUnderTest gpu) {
        assertClose(gpu(gpu, Scene3DSamples.terrain(), SIZE), cpu(Scene3DSamples.terrain(), SIZE));
    }

    /** にじみと多重標本の組み合わせ。縁だけが違い（平滑化）、全体の明るさは一致する。 */
    public static void bloomWithMultisampling(GpuUnderTest gpu) {
        Pixmap got = gpu(gpu, Scene3DSamples.glowingSphere(true).msaaSamples(4), 96), want = cpu(Scene3DSamples.glowingSphere(true), 96);
        int far = PixelDifference.of(got, want, 24).over();
        assertTrue(far < 96 * 96 * 0.02, "MSAA + Bloom: " + far);
        double a = green(got), b = green(want);
        assertTrue(Math.abs(a - b) <= 3, "平均の明るさ: " + a + "（CPU は " + b + "）");
    }

    /**
     * 1 フレームに 3 つの窓: 窓ごとに自分の instance データで描く（以前は全ての窓が同じ範囲へ書き、先の窓が後の窓のデータで描かれた）。初期容量は
     * 256 なので、1 個の後ろへ 300 個を置くと途中で広げる。続く窓も正しく描かれる。
     */
    public static void eachWorldWithItsOwnInstances(GpuUnderTest gpu) {
        for (int[] counts : new int[][]{{1, 1, 1}, {1, 300, 5}}) {
            int[] want = Scene3DSamples.renderMultiWorld(() -> new SoftwareRenderBackend(300, 100, 1f), counts);
            int far = Scene3DSamples.farFrom(Scene3DSamples.renderMultiWorld(() -> gpu.open(300, 100, 1f), counts), want);
            assertTrue(far < want.length * 0.005, gpu.name() + " が CPU と食い違う画素: " + far + " / " + want.length + "（counts=" + Arrays.toString(counts) + "）");
        }
    }

    /** もう 1 つの GPU の描画器と同じ絵。 */
    public static void sameAs(GpuUnderTest gpu, GpuUnderTest other) {
        int far = PixelDifference.of(gpu(gpu, Scene3DSamples.parity(), SIZE), gpu(other, Scene3DSamples.parity(), SIZE), 2).over();
        assertTrue(far < PIXELS * 0.005, gpu.name() + " と " + other.name() + ": " + far);
    }

    private static void assertClose(Pixmap got, Pixmap want) {
        PixelDifference d = PixelDifference.of(got, want, 4);
        assertTrue(d.over() < PIXELS * 0.01, "4 を超えて違う画素 " + d.over() + "（最大 " + d.max() + "）");
    }

    private static Pixmap gpu(GpuUnderTest gpu, ViewportState scene, int size) {
        try (var b = gpu.open(size, size, 1f)) {
            return b.renderScene3DPixmap(scene.snapshot(), size, size).copy();
        }
    }

    private static Pixmap cpu(ViewportState scene, int size) {
        return SoftwareScene3DRasterizer.render(scene.snapshot(), size, size);
    }

    private static double green(Pixmap p) {
        return Arrays.stream(p.pixels()).mapToDouble(px -> px >> 8 & 0xFF).average().orElse(0);
    }
}
