package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 描く範囲を全て覆う画像 1 枚を、貼るだけのシェーダー（{@link ShaderPrograms#COPY}）で描く（BX-405F）。矩形のシェーダーは、図形の種類・角・切り抜きを画素
 * ごとに記録の表から読むので、全面の画像（3D の窓・動画など）では頁の費用のほとんどがそこだった。{@link #hold} が 1 枚を覚え、{@link #draw} が描く。
 */
final class CopyRenderer {
    private final GpuPipelines open;
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.COPY.uniformBytes()).order(ByteOrder.nativeOrder());
    private final GpuBindings bindings = new GpuBindings(GpuRenderBackend.NO_BUFFERS, new GpuTexture[1], uniforms);
    private boolean opaque;

    CopyRenderer(GpuPipelines open) { this.open = open; }

    /** 次に描く画像（引数は {@link RectStream#pushImage} と同じ。姿勢は回さない）。{@code opaque} なら下の色と混ぜない。 */
    void hold(GpuTexture tex, boolean opaque, Matrix2D pose, float bx0, float by0, float bx1, float by1, float px0, float py0, float sx, float sy,
              float x0, float y0, float x1, float y1, int imgW, int imgH) {
        this.opaque = opaque;
        bindings.textures()[0] = tex;
        uniforms.clear();
        uniforms.putFloat(bx0).putFloat(by0).putFloat(bx1 - bx0).putFloat(by1 - by0);
        uniforms.putFloat((float) pose.a()).putFloat((float) pose.d()).putFloat((float) pose.e()).putFloat((float) pose.f());
        uniforms.putFloat(px0).putFloat(py0).putFloat(sx).putFloat(sy).putFloat(x0).putFloat(y0).putFloat(x1).putFloat(y1);
        uniforms.putFloat(0f).putFloat(0f).putFloat(imgW).putFloat(imgH); // 描く先の大きさは描くときに
    }

    boolean holds(GpuTexture tex) { return bindings.textures()[0] == tex; }

    /** 覚えた画像を、開いている {@link GpuPass}（描く先は {@code viewW × viewH}）に描く。 */
    void draw(GpuPass pass, int viewW, int viewH) {
        uniforms.clear();
        uniforms.putFloat(VIEW, viewW).putFloat(VIEW + Float.BYTES, viewH);
        pass.bind(open.of(opaque ? OVER : BLEND), bindings);
        pass.drawInstanced(4, 1, 0);
        bindings.textures()[0] = null;
    }

    /** 描く先の大きさ（{@code uView}）の位置。 */
    private static final int VIEW = ShaderPrograms.COPY.std140Offsets()[4];
    private static final PipelineDesc OVER = new PipelineDesc(ShaderPrograms.COPY, BlendOp.NONE), BLEND = new PipelineDesc(ShaderPrograms.COPY, BlendOp.PREMULTIPLIED);
}
