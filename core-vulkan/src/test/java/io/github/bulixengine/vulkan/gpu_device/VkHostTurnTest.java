package io.github.bulixengine.vulkan.gpu_device;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.HostTurnContract;
import io.github.bulixengine.vulkan.VkSurfaceHost;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * ホストの番の契約を、Vulkan の偽物（{@link FaultyVk}）で確かめる（BX-398。筋書きは {@link HostTurnContract}）。Vulkan のどの関数も（キューへ出す・装置を
 * 待つのも）番の中でだけ呼び、ホストの装置とインスタンスは壊さない。
 */
class VkHostTurnTest {
    private static final class Fake implements HostTurnContract.Gpu {
        final Faults faults = new Faults();
        final FaultyVk vk = new FaultyVk(faults);
        final long instance = vk.host("Instance"), device = vk.host("Device");
        private boolean opened;

        Fake(boolean quick) { vk.quick = quick; }

        @Override
        public GpuSurface open() {
            opened = true;
            return new VkSurfaceHost(new VkContext(vk, instance, FaultyVk.PHYSICAL, device, 0, FaultyVk.QUEUE), true, 0L, 8, 8);
        }

        @Override public void watch(Consumer<String> calls) { faults.watch = calls; }
        @Override public void failAt(int n) { faults.failAt = n; }
        @Override public int calls() { return faults.calls; }

        @Override
        public void assertNothingLeft(String when) {
            faults.watch = c -> { }; // この後はホストの片付け
            if (!opened) vk.close(); // 作る番が来なかった: 関数の表はエンジンへ渡っていない
            vk.hostCloses(device);
            vk.hostCloses(instance);
            faults.assertNothingLeft(when);
        }
    }

    @Test
    void everyVulkanCallIsInsideTheTurn() {
        HostTurnContract.check(() -> new Fake(false));
    }

    /** GPU が先に終えていれば、使い終えた物をその場で壊す。 */
    @Test
    void theSameOnAFastGpu() {
        HostTurnContract.check(() -> new Fake(true));
    }
}
