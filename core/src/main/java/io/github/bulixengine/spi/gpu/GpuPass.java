package io.github.bulixengine.spi.gpu;

import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの描画先への一連の描画。粒度は「パス」と「バッチ」で、図形ごとに呼ぶ口は無い
 * （図形はレコード列に書かれ、{@link #drawInstanced} 1 回で描く）。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuPass {
    void bind(GpuPipeline pipeline, GpuBindings bindings);

    /** インデックス付きメッシュ描画用の頂点バッファとインデックスバッファを結ぶ（3D 用）。 */
    default void bindMesh(GpuBuffer vertices, GpuBuffer indices) {}

    /**
     * この後に {@link #bind} して描く三角形の奥行きを、{@code factor × 奥行きの傾き + units × 見分けられる最小の差} だけずらす（{@code glPolygonOffset} と同じ。
     * 負なら手前へ）。パスの始まりは 0・0。奥行きを使うパスだけで効く。
     */
    void depthBias(float factor, float units);

    /**
     * {@code instanceCount} 個を描く。{@code baseInstance} は最初のインスタンスの番号で、シェーダーが {@link io.github.bulixengine.spi.gpu.description.Glsl Glsl} の {@code EF_DRAW_INSTANCE} で読む
     * （読まないシェーダーに 0 以外を渡すと、GL の装置は {@link UnsupportedOperationException}）。
     */
    void drawInstanced(int vertexCount, int instanceCount, int baseInstance);

    /** インデックス付きインスタンス描画（3D 用）。{@code baseInstance} は {@link #drawInstanced} と同じ。 */
    default void drawIndexedInstanced(int indexCount, long indexOffsetBytes, int instanceCount, int baseVertex, int baseInstance) {
        drawInstanced(indexCount, instanceCount, baseInstance);
    }

    void end();
}
