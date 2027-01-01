package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.FaultyGpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.HostTurnContract;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** ホストの番の契約を、装置の偽物で確かめる（BX-398。GL・Vulkan は同じ筋書きを各モジュールの試験が回す）。 */
class HostTurnTest {
    private static final class Fake implements HostTurnContract.Gpu {
        final Faults faults = new Faults();
        final FaultyGpuDevice device = new FaultyGpuDevice(faults);

        @Override public GpuSurface open() { return device; }
        @Override public void watch(Consumer<String> calls) { faults.watch = calls; }
        @Override public void failAt(int n) { faults.failAt = n; }
        @Override public int calls() { return faults.calls; }

        @Override
        public void assertNothingLeft(String when) {
            device.assertIdle(when);
            faults.assertNothingLeft(when);
        }
    }

    @Test
    void everyGpuCallIsInsideTheTurn() {
        HostTurnContract.check(Fake::new);
    }

    /**
     * 描いている途中の面 A の、まだ流していない画像を、面 B が分け合う（描き手の中で別のビューを描く）。送る途中のどこで失敗しても、A は同じ画像を 2 度
     * 作らずに描き終えられ、何も残らない。
     */
    @Test
    void sharingAnUnsentImageSurvivesEveryFailure() {
        Faults.failEveryCall(Sharing::new);
    }

    private static final class Sharing extends Faults.Scene {
        final FaultyGpuDevice device = new FaultyGpuDevice(faults);
        final OwnedResources mine = new OwnedResources();

        @Override
        protected void live() {
            GpuSurface a = mine.own(GpuBackends.lent(Runnable::run, () -> device)), b = mine.own(GpuBackends.lent(Runnable::run, () -> device));
            GpuFrame frame = a.device().beginFrame();
            mine.own(frame::end);
            GpuTexture[] images = new GpuTexture[3];
            for (int i = 0; i < 3; i++) {
                images[i] = mine.own(a.device().createImage(TextureDesc.rgba8Linear(2, 2, false), java.nio.ByteBuffer.allocateDirect(16)));
            }
            try {
                mine.own(b.device().shareTexture(images[1]));
            } catch (Faults.Injected failed) {
                // 中のビューの描画だけが失敗した。外のビューは描き続ける
            }
        }

        @Override
        protected void after(String when) {
            try {
                mine.close();
            } catch (Faults.Injected failed) {
                // 残りも閉じ終えている
            }
            device.assertIdle(when);
        }
    }
}
