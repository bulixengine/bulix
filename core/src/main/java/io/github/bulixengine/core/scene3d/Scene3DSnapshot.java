package io.github.bulixengine.core.scene3d;

import java.nio.ByteBuffer;

/**
 * 1 つの 3D ワールドのある時点の不変の写し（論理と描画の境界で描画の側へ渡す値。{@link Scene3DWorld#snapshot()}）。論理の側が変形を解き、
 * 描けるノード（場面に付いていて見えていて、メッシュを持つ）のメッシュ・材質・ワールド行列・境界箱と、カメラ・ライト・設定・ジオメトリを
 * 詰めて持つ。描画の側と当たり判定（{@link Raycaster3D}）はこれだけを読み、描く範囲の縦横比でカメラの行列を作る。
 *
 * <p>ノードはスロットの番号で読む（{@link #next} で描けるものだけをたどる）。中身は部分ごと（ノードの塊 {@link NodeChunk}・材質の表・
 * ライト・カメラ・ジオメトリ）に共有し、変わらなかった部分は前の写しと同じ実体を指すので、読み手は実体の同一性（{@code ==}）だけで
 * 「変わっていない」を判る（世代の数は持たない）。</p>
 */
public final class Scene3DSnapshot {
    /** 1 ノードのワールド行列の float 数（列優先 4×4）。 */
    public static final int MATRIX_FLOATS = 16;
    /** 1 ノードの境界箱の float 数（min xyz・max xyz）。 */
    public static final int BOUNDS_FLOATS = 6;
    /** 頂点 1 つのバイト数（{@link #vertices()}。描画の側はプールの型を読まずにこれを使う）。 */
    public static final int VERTEX_STRIDE_BYTES = GeometryPool.VERTEX_STRIDE_BYTES;
    /** 添字 1 つのバイト数（{@link #indices()}）。 */
    public static final int INDEX_STRIDE_BYTES = GeometryPool.INDEX_STRIDE_BYTES;

    private static final int SHIFT = Integer.numberOfTrailingZeros(Scene3DArena.CHUNK_SLOTS), LANE = Scene3DArena.CHUNK_SLOTS - 1;

    private final long worldId;
    private final int clearColorArgb;
    private final int msaaSamples;
    private final boolean bloom;
    private final float bloomThreshold, bloomIntensity, bloomSigma;
    private final CameraSpec camera;
    private final LightDesc light;
    private final MeshBuffers geometry;
    private final MaterialDesc[] materials;
    private final NodeChunk[] nodes;
    private final int count;

    /** {@link Scene3DWorld#snapshot()} が、変形を解いてから呼ぶ。部分は共有する（写した後に書き換えない）。 */
    Scene3DSnapshot(Scene3DWorld w, CameraSpec camera, LightDesc light, NodeChunk[] nodes) {
        this.worldId = w.worldId();
        this.clearColorArgb = w.clearColorArgb();
        this.msaaSamples = w.msaaSamples();
        this.bloom = w.bloomEnabled();
        this.bloomThreshold = w.bloomThreshold();
        this.bloomIntensity = w.bloomIntensity();
        this.bloomSigma = w.bloomSigma();
        this.camera = camera;
        this.light = light;
        this.geometry = w.geometry().buffers();
        this.materials = w.materials().table();
        this.nodes = nodes;
        int n = 0;
        for (NodeChunk c : nodes) n += Long.bitCount(c.drawable);
        this.count = n;
    }

    public long worldId() { return worldId; }

    public int clearColorArgb() { return clearColorArgb; }

    public int msaaSamples() { return msaaSamples; }

    public boolean bloomEnabled() { return bloom; }

    public float bloomThreshold() { return bloomThreshold; }

    public float bloomIntensity() { return bloomIntensity; }

    public float bloomSigma() { return bloomSigma; }

    /** 写したカメラを {@code dst}（読み手の作業用）へ写し、描く範囲 {@code width × height} の縦横比を入れる。 */
    public CameraSpec cameraInto(CameraSpec dst, int width, int height) {
        dst.copyFrom(camera);
        if (width > 0 && height > 0) dst.setAspect((float) width / (float) height);
        return dst;
    }

    /** 写したライト（読むだけ。書き換えない）。 */
    public LightDesc light() { return light; }

    /** ジオメトリ（描画器は、この実体が替わったときだけ GPU へ送り直す）。 */
    public MeshBuffers geometry() { return geometry; }

    /** ジオメトリに頂点と添字があるか。 */
    public boolean hasGeometry() { return !geometry.isEmpty(); }

    /** メッシュ（無ければ null）。 */
    public MeshHandle mesh(int meshId) { return geometry.mesh(meshId); }

    public ByteBuffer vertices() { return geometry.vertices(); }

    public ByteBuffer indices() { return geometry.indices(); }

    /** ノードの部分の実体（ノードが 1 つも変わっていない写しどうしは同じ。当たり判定の索引を作り直すかを決める鍵）。 */
    Object nodes() { return nodes; }

    /** 描けるノードの数。 */
    public int count() { return count; }

    /** {@code from} 以上で最も小さい、描けるノードの番号（無ければ -1）。 */
    public int next(int from) {
        for (int c = from >> SHIFT; c < nodes.length; c++) {
            long rest = nodes[c].drawable;
            if (c == from >> SHIFT) rest &= -1L << (from & LANE);
            if (rest != 0) return (c << SHIFT) + Long.numberOfTrailingZeros(rest);
        }
        return -1;
    }

    /** 描けるノード {@code i}（{@link #next}）のメッシュの番号。 */
    public int meshId(int i) { return nodes[i >> SHIFT].meshIds[i & LANE]; }

    public int entityTag(int i) { return nodes[i >> SHIFT].entityTags[i & LANE]; }

    public MaterialDesc material(int i) {
        int id = nodes[i >> SHIFT].materialIds[i & LANE];
        return materials[id >= 0 && id < materials.length ? id : 0];
    }

    /** ノード {@code i} のワールド行列の成分 {@code k}（列優先）。 */
    public float matrix(int i, int k) { return nodes[i >> SHIFT].matrices[(i & LANE) * MATRIX_FLOATS + k]; }

    /** ノード {@code i} の境界箱の成分 {@code k}（min xyz・max xyz）。 */
    public float bound(int i, int k) { return nodes[i >> SHIFT].bounds[(i & LANE) * BOUNDS_FLOATS + k]; }
}
