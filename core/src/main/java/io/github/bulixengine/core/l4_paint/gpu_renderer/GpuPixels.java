package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device.LentDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.HashMap;

/**
 * CPU の画素と GPU のテクスチャのやり取り（{@link GpuRenderBackend} の部品）: 画布が受け取らなかった図形の画素を今の描く先へ重ね、描く先を読み戻す。
 * 重ねるテクスチャ（描く先の大きさごとに 1 枚。保つ層の中身は層の大きさ）と、送る・読み戻す画素の置き場の持ち主。
 */
final class GpuPixels {
    /** 大きさごとのテクスチャの数の上限（越えたら全て捨てて作り直す。保つ層の大きさが変わり続けても溜めない）。 */
    private static final int MAX_TEXTURES = 4;

    private final GpuRenderBackend gpu;
    private final OwnedTextures textures;
    private final HashMap<Long, GpuTexture> bySize = new HashMap<>();
    private final GpuTexture[] sampler = new GpuTexture[1];
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.TEX.uniformBytes()).order(ByteOrder.nativeOrder());
    private GpuPipeline over, copy;
    private ByteBuffer scratch;

    GpuPixels(GpuRenderBackend gpu) {
        this.gpu = gpu;
        this.textures = new OwnedTextures(gpu.device);
    }

    void init() {
        over = gpu.pipelines.of(new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED));
        copy = gpu.pipelines.of(new PipelineDesc(ShaderPrograms.TEX, BlendOp.NONE));
    }

    boolean allocated() { return !bySize.isEmpty(); }

    /** 重ねるテクスチャのバイト。 */
    long bytes() {
        long n = 0;
        for (GpuTexture t : bySize.values()) n += 4L * t.width() * t.height();
        return n;
    }

    void releaseAll() {
        bySize.clear();
        textures.releaseAll();
    }

    /** 画素 {@code src}（今の描く先と同じ大きさ）の範囲 {@code b} を今の描く先へ重ねる（{@code overwrite} なら置き換える）。 */
    void draw(Pixmap src, int[] b, boolean overwrite) {
        gpu.touchBounds(b[0], b[1], b[2], b[3]);
        int bw = b[2] - b[0], bh = b[3] - b[1], sw = src.width(), sh = src.height();
        gpu.endPass();
        long key = ((long) sw << 32) | sh;
        if (!bySize.containsKey(key) && bySize.size() >= MAX_TEXTURES) releaseAll();
        GpuTexture tex = bySize.computeIfAbsent(key, k -> textures.create(TextureDesc.rgba8(sw, sh, false)));
        ByteBuffer buf = upload(bw * bh * 4);
        IntBuffer ib = buf.asIntBuffer();
        int[] px = src.pixels();
        for (int y = 0; y < bh; y++) {
            int rowOff = (b[1] + y) * sw + b[0];
            for (int x = 0; x < bw; x++) ib.put(Integer.rotateLeft(px[rowOff + x], 8));
        }
        buf.limit(bw * bh * 4).position(0);
        gpu.activeFrame.upload(tex, b[0], b[1], bw, bh, buf);
        GpuPass pass = gpu.ensurePass();
        uniforms.clear();
        uniforms.putFloat(b[0]).putFloat(b[1]).putFloat(b[2]).putFloat(b[3]);
        uniforms.putFloat(gpu.viewW).putFloat(gpu.viewH);
        uniforms.putFloat(1f);
        uniforms.flip();
        sampler[0] = tex;
        pass.bind(overwrite ? copy : over, new GpuBindings(GpuRenderBackend.NO_BUFFERS, sampler, uniforms));
        pass.drawInstanced(4, 1, 0);
    }

    /** {@code from} の範囲 {@code x, y, w × h} を {@code to} の同じ所へ読み戻す（{@code frame} が null なら、フレームの外で 1 度だけ開く）。 */
    void read(GpuFrame frame, GpuTexture from, int x, int y, int w, int h, Pixmap to) {
        ByteBuffer buf = scratch(w * h * 4);
        int[] region = {x, y, w, h};
        if (frame != null) frame.readback(from, region, buf);
        else gpu.inside(() -> GpuOwnership.once(gpu.device, f -> f.readback(from, region, buf)));
        buf.flip();
        IntBuffer ib = buf.asIntBuffer();
        int[] dst = to.pixels();
        for (int row = 0; row < h; row++) {
            int at = (y + row) * to.width() + x;
            for (int i = 0; i < w; i++) dst[at + i] = Integer.rotateRight(ib.get(), 8);
        }
    }

    /** 送る画素 {@code bytes} バイトを書く場所。ホストの場所を借りる装置なら、命令を流すまで残る置き場を直に借りる（BX-398。写さない）。 */
    ByteBuffer upload(int bytes) {
        ByteBuffer staged = gpu.device instanceof LentDevice lent ? lent.staging(bytes) : null;
        return staged != null ? staged : scratch(bytes);
    }

    private ByteBuffer scratch(int bytes) {
        if (scratch == null || scratch.capacity() < bytes) scratch = ByteBuffer.allocateDirect(Math.max(bytes, 4096)).order(ByteOrder.BIG_ENDIAN);
        scratch.clear();
        return scratch;
    }
}
