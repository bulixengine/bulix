package io.github.bulixengine.core.l1_base.scene3d.geometry;

/**
 * {@link GeometryPool} の 1 つの形の、ある時点の中身の置き場所と境界箱。不変で、形を書き換えると別の実体になる（描画器は実体が替わった形だけを
 * 送る）。三角形の無い形はページを持たない。{@code skin} は骨の番号と重み（無ければ null）。
 */
public record MeshHandle(
        int meshId,
        GeometryPage vertices,
        int firstVertex,
        int vertexCount,
        GeometryPage indices,
        int firstIndex,
        int indexCount,
        float minX,
        float minY,
        float minZ,
        float maxX,
        float maxY,
        float maxZ,
        SkinRange skin) {
    /** 頂点の中のバイト位置（始めは位置。{@code VertexLayout.SCENE3D} と同じ。法線は {@code PackedNormal}）。 */
    public static final int NORMAL_AT = 12, UV_AT = 16, COLOR_AT = 24, LIGHT_AT = 28;

    static MeshHandle empty(int meshId) { return new MeshHandle(meshId, null, 0, 0, null, 0, 0, 0f, 0f, 0f, 0f, 0f, 0f, null); }

    /** 三角形が無いか（描かない・当たらない）。 */
    public boolean isEmpty() { return indexCount == 0; }

    /** 頂点 {@code v}（この形の中の番号）の、{@link GeometryPage#data} の中のバイト位置。 */
    public int vertexAt(int v) { return (firstVertex + v) * GeometryPool.VERTEX_STRIDE_BYTES; }

    /** {@code i} 番目の添字の値（この形の中の頂点の番号）。 */
    public int index(int i) { return indices.data().getInt((firstIndex + i) * GeometryPool.INDEX_STRIDE_BYTES); }
}
