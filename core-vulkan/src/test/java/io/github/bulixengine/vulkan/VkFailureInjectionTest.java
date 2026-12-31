package io.github.bulixengine.vulkan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.gpu.CompareOp;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.platform.Faults;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.CullMode;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.platform.gpu.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Vulkan の文脈・装置・物・スワップチェーン・面を作る・使う・閉じる間の、失敗しうる呼び出しを 1 つずつ失敗させる（BX-389。偽物は
 * {@link FaultyVk}）。どの位置で失敗しても、続けて使え、閉じれば残る物 0・消した回数は各 1 で、使用中の物を消さず、画像の配置もずれない。
 */
class VkFailureInjectionTest {
    private abstract static class Vulkan extends Faults.Scene {
        final FaultyVk vk = new FaultyVk(faults);
        VkSurfaceHost host;
        VkDevice device;
        boolean closing;

        abstract void use();

        @Override
        protected void live() {
            try {
                use();
            } catch (IllegalStateException e) {
                throw faults.named(e);
            }
        }

        @Override
        protected void after(String when) {
            if (host != null) device = host.vkDevice();
            if (device == null) return;
            if (!closing) again();
            for (int i = 0; i < 2; i++) {
                if (host != null) host.close();
                else device.close();
            }
        }

        /** 失敗の後も使える。 */
        void again() {
            for (int i = 0; i < 4; i++) draw(device);
        }
    }

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    private static GpuBindings bindings(ShaderProgram sh, GpuBuffer records, GpuTexture texture) {
        GpuBuffer[] r = new GpuBuffer[sh.recordBuffers()];
        Arrays.fill(r, records);
        GpuTexture[] t = new GpuTexture[sh.samplers().size()];
        Arrays.fill(t, texture);
        return new GpuBindings(r, t, direct(Math.max(1, sh.uniformBytes())));
    }

    /** 新しい物だけで 1 フレーム描く。 */
    private static void draw(VkDevice d) {
        try (GpuTexture target = d.createTexture(TextureDesc.rgba8(8, 8, true))) {
            GpuFrame f = d.beginFrame();
            try {
                f.beginPass(target, LoadOp.CLEAR, 0, null).end();
            } finally {
                f.end();
            }
        }
    }

    /** 文脈だけ（検証の層・拡張つき）。 */
    private static final class Context extends Vulkan {
        @Override
        void use() {
            VkContext ctx = new VkContext(vk, true, List.of("VK_KHR_surface"), true);
            ctx.close();
            ctx.close();
        }
    }

    /** 装置と全ての種類の物。{@code each} なら物を 1 つずつ先に閉じる。 */
    private static final class Things extends Vulkan {
        private final boolean each;

        Things(boolean each) { this.each = each; }

        @Override
        void use() {
            VkDevice d = device = new VkDevice(new VkContext(vk, false, List.of(), false), true, 2);
            d.setTimingEnabled(true);
            List<AutoCloseable> things = new ArrayList<>();
            GpuBuffer records = d.createBuffer(new BufferDesc(256, BufferUsage.RECORD));
            GpuBuffer vertices = d.createBuffer(new BufferDesc(64, BufferUsage.VERTEX), direct(64));
            GpuBuffer indices = d.createBuffer(new BufferDesc(64, BufferUsage.INDEX));
            GpuTexture color = d.createTexture(TextureDesc.rgba8(8, 8, true));
            GpuTexture samples = d.createTexture(new TextureDesc(8, 8, TextureFormat.RGBA8, true, 4));
            GpuTexture depth = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
            GpuTexture depth2 = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
            GpuPipeline flat = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
            GpuPipeline lists = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("rects"), BlendOp.PREMULTIPLIED));
            GpuPipeline mesh = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK, VertexLayout.SCENE3D));
            GpuPipeline glow = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.ADDITIVE, CompareOp.ALWAYS, false, false, CullMode.NONE, VertexLayout.SCENE3D));
            GpuTexture small = d.createTexture(new TextureDesc(8, 8, TextureFormat.RGBA8, false, 1, FilterMode.LINEAR, 4)); // 縮小した段つき
            things.addAll(List.of(records, vertices, indices, color, samples, depth, depth2, flat, lists, mesh, glow, small));
            for (int i = 0; i < 3; i++) {
                records.markDirty(0, 16);
                GpuTexture fresh = d.createTexture(TextureDesc.rgba8(8, 8, true));
                GpuFrame f = d.beginFrame();
                try {
                    GpuTexture image = d.createImage(TextureDesc.rgba8Linear(4, 4, false), direct(64)), shared = d.shareTexture(image); // 分け合う画像（BX-396）
                    things.add(shared);
                    image.close(); // 作った側が先に閉じる
                    f.upload(fresh, 0, 0, 2, 2, direct(16));
                    f.upload(small, 3, 0, 0, 1, 1, direct(4));
                    GpuPass p = f.beginPass(color, i == 1 ? depth2 : depth, LoadOp.CLEAR, 0xFF112233, 1f, null);
                    try {
                        p.bind(mesh, bindings(mesh.desc().shader(), records, fresh));
                        p.bindMesh(vertices, indices);
                        p.drawIndexedInstanced(3, 0, 1, 0, 0);
                        p.depthBias(-1f, -2f);
                        p.bind(glow, bindings(glow.desc().shader(), records, small));
                        p.drawIndexedInstanced(3, 0, 1, 0, 0);
                    } finally {
                        p.end();
                    }
                    p = f.beginPass(color, LoadOp.LOAD, 0, null);
                    try {
                        p.bind(flat, bindings(flat.desc().shader(), records, shared));
                        p.drawInstanced(4, 1, 0);
                        p.bind(flat, bindings(flat.desc().shader(), records, fresh));
                        p.drawInstanced(4, 1, 0);
                        p.bind(lists, bindings(lists.desc().shader(), records, fresh));
                        for (int k = 0; k < (i == 2 ? 400 : 1); k++) { // 3 つ目は一様の値のバッファを広げる
                            p.bind(lists, bindings(lists.desc().shader(), records, fresh));
                            p.drawInstanced(4, 1, 0);
                        }
                    } finally {
                        p.end();
                    }
                    f.beginPass(samples, LoadOp.CLEAR, 0, new int[]{0, 0, 4, 4, 4, 4, 4, 4}).end();
                    f.copy(color, fresh, new int[]{0, 0, 4, 4});
                    f.readback(fresh, new int[]{0, 0, 2, 2}, direct(16));
                    f.upload(fresh, 0, 0, 8, 8, direct(256));
                    f.copy(samples, color, new int[]{0, 0, 8, 8});
                } finally {
                    f.end();
                }
                fresh.close();
            }
            closing = true;
            if (each) {
                for (AutoCloseable t : things) close(t);
            }
            d.close();
        }
    }

    /** ホストから借りた装置（エンジンが作った物だけを消し、ホストの装置とインスタンスには触らない）。 */
    private static final class Borrowed extends Vulkan {
        private final long instance = vk.host("Instance"), hostDevice = vk.host("Device");

        @Override
        void use() {
            host = new VkSurfaceHost(new VkContext(vk, instance, FaultyVk.PHYSICAL, hostDevice, 0, FaultyVk.QUEUE), true, 0L, 8, 8, null);
            for (int i = 0; i < 4; i++) draw(host.vkDevice());
            closing = true;
            host.close();
        }

        @Override
        protected void after(String when) {
            super.after(when);
            vk.hostCloses(hostDevice);
            vk.hostCloses(instance);
        }
    }

    /**
     * 1 つの {@code VkDevice} の上の 2 つの装置（BX-403）: 1 つ目の描く口と画像を 2 つ目も使い、1 つ目が（自分の文脈ごと）先に閉じても 2 つ目は描ける。
     */
    private static final class Pair extends Vulkan {
        private final long instance = vk.host("Instance"), hostDevice = vk.host("Device");
        private VkDevice first, second;

        private VkDevice open(VkProcs procs) {
            return new VkDevice(new VkContext(procs, instance, FaultyVk.PHYSICAL, hostDevice, 0, FaultyVk.QUEUE), true, 2);
        }

        @Override
        void use() {
            first = open(vk);
            second = open(vk.another());
            GpuPipeline made = first.createPipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED));
            GpuFrame f = first.beginFrame();
            GpuTexture image;
            try {
                image = first.createImage(TextureDesc.rgba8Linear(4, 4, false), direct(64));
            } finally {
                f.end();
            }
            GpuPipeline shared = second.sharePipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED), made);
            GpuPipeline other = second.sharePipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.NONE), made);
            GpuTexture read = second.shareTexture(image);
            paint(first, made, image);
            int built = vk.live("Pipeline");
            paint(second, shared, read); // 1 つ目が組み立てたパイプラインを使う
            assertEquals(built, vk.live("Pipeline"), "同じ描き方のパイプラインを 2 度組み立てない");
            paint(second, other, read);
            first.close();
            paint(second, shared, read);
            shared.close();
            other.close();
            second.close();
        }

        private static void paint(VkDevice d, GpuPipeline p, GpuTexture image) {
            try (GpuTexture to = d.createTexture(TextureDesc.rgba8(8, 8, true))) {
                GpuFrame f = d.beginFrame();
                try {
                    GpuPass pass = f.beginPass(to, LoadOp.CLEAR, 0, null);
                    try {
                        pass.bind(p, bindings(ShaderPrograms.TEX, null, image));
                        pass.drawInstanced(4, 1, 0);
                    } finally {
                        pass.end();
                    }
                } finally {
                    f.end();
                }
            }
        }

        @Override
        protected void after(String when) {
            for (int i = 0; i < 2; i++) {
                if (first != null) first.close();
                if (second != null) second.close();
            }
            vk.hostCloses(hostDevice);
            vk.hostCloses(instance);
        }
    }

    private static void close(AutoCloseable t) {
        try {
            t.close();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** 窓へ出す面: 出す・上の帯・写し・大きさの変更・面が変わった知らせ。 */
    private static final class Window extends Vulkan {
        private final boolean clientSized;
        private int closed;

        Window(boolean clientSized) { this.clientSized = clientSized; }

        @Override
        void use() {
            vk.clientSized = clientSized;
            VkContext ctx = new VkContext(vk, false, VkContext.win32SurfaceExtensions(), true);
            long surface;
            try {
                surface = ctx.createWin32Surface(1, 2);
            } catch (IllegalStateException e) {
                ctx.close();
                throw e;
            }
            host = new VkSurfaceHost(ctx, true, surface, 64, 48, new VkSurfaceHost.WindowCallbacks(() -> false, () -> { }, 0L, () -> closed++));
            GpuTexture shown = host.device().createTexture(TextureDesc.rgba8(64, 48, true));
            for (int i = 0; i < 3; i++) show(shown);
            host.swapchain().topBand(new int[64 * 4], 64, 4);
            host.swapchain().captureNextPresent();
            show(shown);
            host.swapchain().topBand(new int[64 * 8], 64, 8);
            vk.surfaceH = 60;
            vk.outOfDate = true;
            show(shown);
            host.swapchain().captureNextPresent();
            show(shown);
            host.swapchain().topBand(null, 0, 0);
            vk.surfaceW = 0; // 最小化
            vk.outOfDate = true;
            show(shown);
            show(shown);
            vk.surfaceW = 64;
            show(shown);
            closing = true;
            host.close();
        }

        private void show(GpuTexture shown) {
            GpuFrame f = host.device().beginFrame();
            try {
                f.beginPass(shown, LoadOp.CLEAR, 0xFF336699, null).end();
            } finally {
                f.end();
            }
            host.present(shown, 64, 48);
        }

        @Override
        void again() {
            vk.surfaceW = 64;
            GpuTexture shown = host.device().createTexture(TextureDesc.rgba8(64, 48, true));
            for (int i = 0; i < 4; i++) show(shown);
        }

        @Override
        protected void after(String when) {
            super.after(when);
            assertEquals(host == null ? 0 : 1, closed, when + ": 窓を閉じる知らせ");
        }
    }

    @Test void everyCallOfTheContextMayFail() { Faults.failEveryCall(Context::new); }

    @Test
    void everyCallMayFailWhenTheDeviceClosesEverything() {
        int calls = Faults.failEveryCall(() -> new Things(false));
        assertTrue(calls > 150, "失敗しうる呼び出しの数: " + calls);
    }

    @Test void everyCallMayFailWhenEachThingIsClosedFirst() { Faults.failEveryCall(() -> new Things(true)); }

    @Test void everyCallOnABorrowedDeviceMayFail() { Faults.failEveryCall(Borrowed::new); }

    @Test void everyCallMayFailWhileTwoDevicesShareAShader() { Faults.failEveryCall(Pair::new); }

    @Test void everyCallOfAWindowMayFail() { Faults.failEveryCall(() -> new Window(false)); }

    @Test void everyCallOfAClientSizedWindowMayFail() { Faults.failEveryCall(() -> new Window(true)); }
}
