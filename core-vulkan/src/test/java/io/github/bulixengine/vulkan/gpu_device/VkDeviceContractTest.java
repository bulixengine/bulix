package io.github.bulixengine.vulkan.gpu_device;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.TextureDesc;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.PipelineDesc;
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
 * BX-092 契約 {@link GpuDeviceContract} の {@link VkDevice} 検証。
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
    protected GpuDevice peer(GpuDevice d) {
        return new VkDevice(((VkDevice) d).context(), false);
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

    /** 1 フレームの定数が UBO の置き場を超えて作り直しても、描いている途中の記述子は生きている（検証レイヤの警告 0 で確かめる）。 */
    @Test
    void growingTheUniformArenaKeepsTheDescriptorsOfTheOpenFrame() {
        VkDevice vk = (VkDevice) open();
        try {
            GpuTexture src = vk.createTexture(TextureDesc.rgba8(8, 8, true)), dst = vk.createTexture(TextureDesc.rgba8(8, 8, true));
            clear(vk, src, 0xFF00FF00, null);
            GpuPipeline p = vk.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
            ByteBuffer u = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
            u.putFloat(0).putFloat(0).putFloat(8).putFloat(8).putFloat(8).putFloat(8).putFloat(1f).flip();
            GpuBindings all = new GpuBindings(new GpuBuffer[0], new GpuTexture[]{src}, u);
            for (int frame = 0; frame < 4; frame++) {
                GpuFrame f = vk.beginFrame();
                GpuPass pass = f.beginPass(dst, LoadOp.CLEAR, 0, null);
                for (int i = 0; i < 20_000; i++) {
                    pass.bind(p, all);
                    if (i % 1000 == 0) pass.drawInstanced(4, 1, 0);
                }
                pass.end();
                f.end();
            }
            assertEquals(0x00FF00FF, px(readAll(vk, dst, new int[]{0, 0, 8, 8}), 8, 3, 3));
        } finally {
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
