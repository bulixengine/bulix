package io.github.bulixengine.vulkan;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.TextureDesc;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuCaps;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuDeviceContract;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuTexture;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * G1 契約 {@link GpuDeviceContract} の {@link VkDevice} 検証。
 * すべての契約テストで {@code VK_LAYER_KHRONOS_validation} のエラー／警告が 0 件であることも同時に保証する。
 */
class VkDeviceContractTest extends GpuDeviceContract {
    @Override
    protected GpuDevice open() {
        try {
            return VkDevice.createHeadless(true);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan 1.1 を使えない: " + t);
            return null;
        }
    }

    @Override
    protected void closeDevice(GpuDevice d) {
        VkDevice vk = (VkDevice) d;
        List<String> msgs = vk.context().validationMessages();
        int errs = vk.validationErrorCount();
        vk.close();
        assertEquals(0, errs, "Vulkan validation errors: " + msgs);
        assertTrue(msgs.isEmpty(), "Vulkan validation messages: " + msgs);
    }

    /** GPU 側にあって CPU から書けるメモリは小さい機械が多い（BAR。256 MB をほかのアプリとも分け合う）。足りなければ CPU 側のメモリに置く。 */
    @Test
    void buffersBeyondTheMappableDeviceMemoryStillWork() {
        VkDevice vk = (VkDevice) open();
        List<GpuBuffer> made = new ArrayList<>();
        try {
            ByteBuffer memory = ByteBuffer.allocateDirect(32 << 20).order(ByteOrder.nativeOrder());
            for (int i = 0; i < 6; i++) made.add(vk.createBuffer(new BufferDesc(memory.capacity(), BufferUsage.VERTEX), memory)); // 面が 3 つずつで 576 MB
        } finally {
            for (GpuBuffer b : made) b.close();
            closeDevice(vk);
        }
    }

    @Test
    void capsReflectVulkanTopLeftZeroToOneAndValidationAndTimestamps() {
        VkDevice vk = (VkDevice) open();
        try {
            GpuCaps caps = vk.caps();
            assertTrue(caps.zeroToOneDepth(), "Vulkan 深度は [0, 1]");
            assertTrue(caps.persistentMap(), "Vulkan は 3 フレーム永続マップリングに対応");
            assertTrue(caps.maxTextureSize() >= 4096);

            vk.setTimingEnabled(true);
            try (GpuTexture rt = vk.createTexture(TextureDesc.rgba8(32, 32, true))) {
                GpuFrame f = vk.beginFrame();
                GpuPass p = f.beginPass(rt, LoadOp.CLEAR, 0xFF112233, null);
                p.end();
                f.end();
                vk.waitIdle();
            }
            if (caps.timestampQuery()) {
                assertTrue(vk.lastGpuMillis() >= 0.0, "timestampQuery 有効時は >= 0 の GPU 時間を返す");
            }
        } finally {
            closeDevice(vk);
        }
    }
}
