package io.github.bulixengine.core.scene3d;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 登録済みの全メッシュの不変の見え方（{@link GeometryPool#buffers()}）: 番号の表と、頂点・添字の並び。プールは後ろへ足すだけなので、この範囲は
 * 後から書き換わらない。メッシュを足すと別の実体になり、描画器はこの実体が替わったときだけ GPU へ送り直す。
 */
public final class MeshBuffers {
    private final MeshHandle[] meshes;
    private final ByteBuffer vertices, indices;

    MeshBuffers(MeshHandle[] meshes, ByteBuffer vertices, ByteBuffer indices) {
        this.meshes = meshes;
        this.vertices = vertices;
        this.indices = indices;
    }

    /** メッシュ（無ければ null）。 */
    public MeshHandle mesh(int meshId) {
        return meshId >= 0 && meshId < meshes.length ? meshes[meshId] : null;
    }

    /** メッシュが 1 つも無いか。 */
    public boolean isEmpty() { return meshes.length == 0; }

    /** 頂点（48 B / 頂点。{@link GeometryPool#VERTEX_STRIDE_BYTES}）の読み口（呼ぶたびに位置の独立した見え方）。 */
    public ByteBuffer vertices() { return vertices.duplicate().order(ByteOrder.nativeOrder()); }

    /** 添字（4 B / 添字）の読み口（呼ぶたびに位置の独立した見え方）。 */
    public ByteBuffer indices() { return indices.duplicate().order(ByteOrder.nativeOrder()); }

    /** 同じ並びの、位置を動かさずに絶対位置で読む口（当たり判定。確保しない）。 */
    ByteBuffer rawVertices() { return vertices; }

    ByteBuffer rawIndices() { return indices; }
}
