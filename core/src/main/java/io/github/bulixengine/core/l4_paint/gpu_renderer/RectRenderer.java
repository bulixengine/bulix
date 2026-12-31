package io.github.bulixengine.core.l4_paint.gpu_renderer;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuPipelines;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuRecordStore;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;

import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@link GpuRecordStore} のプリミティブ列を RHI パイプライン {@code "rects"}（{@link ShaderPrograms#RECTS}）で
 * 1 回のインスタンス描画として吐く API 非依存レンダラ。
 */
public final class RectRenderer {
    private final GpuPipeline pipeline;
    private final GpuTexture[] textures = new GpuTexture[1 + ShaderPrograms.RECT_IMAGES];
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.RECTS.uniformBytes())
            .order(ByteOrder.nativeOrder());
    private Object cachedBindingsArray;
    private GpuBindings cachedBindings;

    public RectRenderer(GpuPipelines open) {
        this.pipeline = open.of(new PipelineDesc(ShaderPrograms.RECTS, BlendOp.PREMULTIPLIED));
    }

    /** テスト・診断用。 */
    public GpuPipeline pipeline() {
        return pipeline;
    }

    /**
     * 描画順の {@code [first, first + count)} を現在開いている {@link GpuPass} に描く（上が {@code y = 0}。どの API も同じ向き。BX-313G）。
     * 画像の図形は {@code images} の自分の番号の 1 枚を貼る（使うのは初めの {@code imageCount} 枚で、残りの番号には {@code none} を結ぶ）。
     */
    public void draw(GpuPass pass, GpuRecordStore store, GpuTexture atlasTex, GpuTexture[] images, int imageCount, GpuTexture none,
                     int first, int count, int viewW, int viewH) {
        if (count <= 0) return;
        uniforms.clear();
        uniforms.putFloat(viewW).putFloat(viewH).putInt(first);
        uniforms.flip();
        textures[0] = atlasTex;
        for (int i = 1; i < textures.length; i++) textures[i] = i <= imageCount ? images[i - 1] : none;
        Object[] recs = store.recordBindings();
        if (cachedBindings == null || cachedBindingsArray != recs) {
            cachedBindingsArray = recs;
            cachedBindings = new GpuBindings(store.recordBindings(), textures, uniforms);
        }
        pass.bind(pipeline, cachedBindings);
        pass.drawInstanced(4, count, 0);
    }
}
