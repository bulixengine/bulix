package io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Bloom3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.SceneLook;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ViewLook;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ToneMap3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 3D の仕上げ: 計算の値の HDR の面を、背景に重ね、ブルームを足し、トーンマップと sRGB 化をして 8 bit の面へ書く（どの場面も同じ 1 つの経路。
 * ブルームの無い場面は最後のパスだけ）。式は {@link Bloom3D} と同じ。
 */
final class Scene3DPost {
    private static final int[] AT = ShaderPrograms.SCENE3D_POST.std140Offsets();
    private static final int PREFILTER = 0, DOWN = 1, UP = 2, FINISH = 3;

    private final GpuDevice device;
    private final GpuPipeline pipeline;
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.SCENE3D_POST.uniformBytes()).order(ByteOrder.nativeOrder());

    Scene3DPost(GpuPipelines open) {
        this.device = open.device;
        this.pipeline = open.of(new PipelineDesc(ShaderPrograms.SCENE3D_POST, BlendOp.NONE));
    }

    /** 1 つの描画先の、仕上げのパスの列（大きさかブルームの段の数が変わったら作り直す）。 */
    final class Chain implements AutoCloseable {
        private final OwnedTextures textures = new OwnedTextures(device);
        final int levels;
        /** 縮小 {@code levels} 枚・拡大 {@code levels - 1} 枚の面（ブルームが無ければ空）。 */
        private final GpuTexture[] owned;
        private final GpuTexture[] into;
        private final GpuBindings[] from;

        Chain(GpuTexture hdr, GpuTexture out, int levels) {
            this.levels = levels;
            int passes = Math.max(0, 2 * levels - 1);
            owned = new GpuTexture[passes];
            into = new GpuTexture[passes + 1];
            from = new GpuBindings[passes + 1];
            try {
                build(hdr, out, passes);
            } catch (RuntimeException | Error e) {
                textures.closeAfter(e);
                throw e;
            }
        }

        private void build(GpuTexture hdr, GpuTexture out, int passes) {
            GpuTexture src = hdr;
            int w = hdr.width(), h = hdr.height();
            for (int i = 0; i < levels; i++) {
                w = Bloom3D.half(w);
                h = Bloom3D.half(h);
                add(i, w, h, src, src);
                src = owned[i];
            }
            for (int i = levels, down = levels - 2; i < passes; i++, down--) {
                add(i, owned[down].width(), owned[down].height(), src, owned[down]);
                src = owned[i];
            }
            into[passes] = out;
            from[passes] = bindings(hdr, src);
        }

        private void add(int i, int w, int h, GpuTexture src, GpuTexture aux) {
            into[i] = owned[i] = textures.create(new TextureDesc(w, h, TextureFormat.RGBA16F, true, 1, FilterMode.LINEAR));
            from[i] = bindings(src, aux);
        }

        private GpuBindings bindings(GpuTexture src, GpuTexture aux) {
            return new GpuBindings(new GpuBuffer[0], new GpuTexture[] {src, aux}, uniforms);
        }

        void run(GpuFrame frame, SceneLook world, ViewLook look, float offset) {
            int last = owned.length;
            float knee = Math.max(1e-4f, look.bloomThreshold() * Bloom3D.KNEE_RATIO);
            float a = (world.clearColorArgb() >>> 24) / 255f;
            for (int i = 0; i <= last; i++) {
                GpuTexture to = into[i];
                int mode = i == last ? FINISH : i == 0 ? PREFILTER : i < levels ? DOWN : UP;
                uniforms.clear();
                uniforms.putFloat(AT[0], 0f).putFloat(AT[0] + 4, 0f).putFloat(AT[0] + 8, to.width()).putFloat(AT[0] + 12, to.height());
                uniforms.putFloat(AT[1], to.width()).putFloat(AT[1] + 4, to.height());
                uniforms.putFloat(AT[2], offset).putFloat(AT[3], look.bloomThreshold()).putFloat(AT[4], knee);
                uniforms.putFloat(AT[5], look.bloom() ? look.bloomIntensity() : 0f).putInt(AT[6], mode);
                uniforms.putFloat(AT[7], look.exposure()).putInt(AT[8], look.toneMapInUse() == ToneMap3D.ACES ? 1 : 0);
                uniforms.putFloat(AT[9], world.clearColor(16) * a).putFloat(AT[9] + 4, world.clearColor(8) * a)
                        .putFloat(AT[9] + 8, world.clearColor(0) * a).putFloat(AT[9] + 12, a);
                uniforms.putInt(AT[10], world.working() == WorkingColor.DISPLAY ? 1 : 0);
                GpuPass pass = frame.beginPass(to, LoadOp.CLEAR, 0, null);
                pass.bind(pipeline, from[i]);
                pass.drawInstanced(4, 1, 0);
                pass.end();
            }
        }

        long bytes() {
            long sum = 0;
            for (GpuTexture t : owned) sum += 8L * t.width() * t.height();
            return sum;
        }

        @Override
        public void close() {
            textures.close();
        }
    }
}
