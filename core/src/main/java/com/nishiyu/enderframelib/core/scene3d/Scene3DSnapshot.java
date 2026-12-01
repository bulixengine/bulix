package com.nishiyu.enderframelib.core.scene3d;

import com.nishiyu.enderframelib.core.kernel.memory.OffHeapFloatColumn;
import com.nishiyu.enderframelib.core.kernel.memory.OffHeapIntColumn;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * 1 つの 3D ワールドのある時点の不変の写し（M4-5b。論理と描画の境界で描画の側へ渡す値。{@link Scene3DWorld#snapshot()}）。
 * 論理の側が変形を解き（{@link Transform3DSystem}）、描きうるノード（生きていて見えていて、メッシュを持つ）ごとのメッシュ・材質・
 * ワールド行列・境界箱と、カメラ・ライト・設定・ジオメトリの見え方を詰めて持つ。描画の側はこれだけを読み、自分の描く範囲の縦横比で
 * カメラの行列を作ってカリング・並べ替え・まとめ描きを行う（以前は描画器がライブのワールドで変形を解き、カメラの縦横比を書き込んでいた）。
 *
 * <p>ワールドが変わったとき（{@link Scene3DWorld#changeCount()} が進んだとき）だけ作り直す。ノードの値は描きうるノードの順の詰めた配列
 * （計画書 §1.5 決定 O）。</p>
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

    private final long worldId;
    private final long changeCount;
    private final int clearColorArgb;
    private final int msaaSamples;
    private final boolean bloom;
    private final float bloomThreshold, bloomIntensity, bloomSigma;
    private final CameraSpec camera;
    private final LightDesc light;
    private final long geometryVersion;
    /** ジオメトリの持ち主の同一性（中身は読まない。文書を入れ直して同じ番号の別のワールドになったときに送り直すため）。 */
    private final Object geometryKey;
    private final List<MeshHandle> meshes;
    /** ジオメトリの頂点と添字（プールは足すだけなので、この範囲は後から書き換わらない）。 */
    private final ByteBuffer vertices, indices;

    private final int count;
    private final int[] meshIds;
    private final int[] entityTags;
    private final MaterialDesc[] materials;
    private final float[] matrices;
    private final float[] bounds;

    private Scene3DSnapshot(Scene3DWorld w, int count, int[] meshIds, int[] entityTags, MaterialDesc[] materials, float[] matrices, float[] bounds) {
        this.worldId = w.worldId();
        this.changeCount = w.changeCount();
        this.clearColorArgb = w.clearColorArgb();
        this.msaaSamples = w.msaaSamples();
        this.bloom = w.bloomEnabled();
        this.bloomThreshold = w.bloomThreshold();
        this.bloomIntensity = w.bloomIntensity();
        this.bloomSigma = w.bloomSigma();
        this.camera = new CameraSpec();
        this.camera.copyFrom(w.camera());
        this.light = w.light().copy();
        GeometryPool g = w.geometry();
        this.geometryVersion = g.version();
        this.geometryKey = g;
        this.meshes = g.meshesView();
        this.vertices = g.vertexBufferSlice();
        this.indices = g.indexBufferSlice();
        this.count = count;
        this.meshIds = meshIds;
        this.entityTags = entityTags;
        this.materials = materials;
        this.matrices = matrices;
        this.bounds = bounds;
    }

    /** 論理の側で、ワールドの変形を解いてから写す（{@link Scene3DWorld#snapshot()} が変わったときだけ呼ぶ）。 */
    static Scene3DSnapshot of(Scene3DWorld w) {
        Scene3DArena arena = w.arena();
        GeometryPool geometry = w.geometry();
        w.transformSystem().update(arena, geometry);
        OffHeapIntColumn render = arena.renderRef();
        OffHeapFloatColumn world = arena.worldMat(), box = arena.bounds();
        int hi = arena.highWater(), n = 0;
        for (int id = 0; id < hi; id++) if (drawable(render, geometry, id)) n++;
        int[] meshIds = new int[n], tags = new int[n];
        MaterialDesc[] mats = new MaterialDesc[n];
        float[] m = new float[n * MATRIX_FLOATS], b = new float[n * BOUNDS_FLOATS];
        MaterialPool materials = w.materials();
        for (int id = 0, i = 0; id < hi; id++) {
            if (!drawable(render, geometry, id)) continue;
            int rb = id * Scene3DArena.RENDER_STRIDE;
            meshIds[i] = render.get(rb + Scene3DArena.RENDER_MESH_ID);
            tags[i] = render.get(rb + Scene3DArena.RENDER_ENTITY_TAG);
            mats[i] = materials.get(render.get(rb + Scene3DArena.RENDER_MATERIAL_ID));
            for (int k = 0; k < MATRIX_FLOATS; k++) m[i * MATRIX_FLOATS + k] = world.get(id * Scene3DArena.MAT_STRIDE + k);
            for (int k = 0; k < BOUNDS_FLOATS; k++) b[i * BOUNDS_FLOATS + k] = box.get(id * Scene3DArena.BOUNDS_STRIDE + k);
            i++;
        }
        return new Scene3DSnapshot(w, n, meshIds, tags, mats, m, b);
    }

    private static boolean drawable(OffHeapIntColumn render, GeometryPool geometry, int id) {
        int rb = id * Scene3DArena.RENDER_STRIDE;
        int flags = render.get(rb + Scene3DArena.RENDER_FLAGS);
        if ((flags & Scene3DArena.FLAG_ALIVE) == 0 || (flags & Scene3DArena.FLAG_VISIBLE) == 0) return false;
        return geometry.meshOrNull(render.get(rb + Scene3DArena.RENDER_MESH_ID)) != null;
    }

    public long worldId() { return worldId; }

    /** 写したときのワールドの変更の通し回数。 */
    public long changeCount() { return changeCount; }

    public int clearColorArgb() { return clearColorArgb; }

    public int msaaSamples() { return msaaSamples; }

    public boolean bloomEnabled() { return bloom; }

    public float bloomThreshold() { return bloomThreshold; }

    public float bloomIntensity() { return bloomIntensity; }

    public float bloomSigma() { return bloomSigma; }

    /** 写したカメラを {@code dst}（描画の側の作業用）へ写し、描く範囲 {@code width × height} の縦横比を入れる。 */
    public CameraSpec cameraInto(CameraSpec dst, int width, int height) {
        dst.copyFrom(camera);
        if (width > 0 && height > 0) dst.setAspect((float) width / (float) height);
        return dst;
    }

    /** 写したライト（読むだけ。書き換えない）。 */
    public LightDesc light() { return light; }

    /** ジオメトリの版（描画器が GPU へ送り直すかを決める）。 */
    public long geometryVersion() { return geometryVersion; }

    /** ジオメトリの持ち主の同一性（{@link #geometryVersion} と組で、描画器が送り直すかを決める）。 */
    public Object geometryKey() { return geometryKey; }

    /** ジオメトリに頂点と添字があるか。 */
    public boolean hasGeometry() { return vertices.limit() > 0 && indices.limit() > 0; }

    /** メッシュ（無ければ null）。 */
    public MeshHandle mesh(int meshId) {
        return meshId >= 0 && meshId < meshes.size() ? meshes.get(meshId) : null;
    }

    /** 頂点（48 B / 頂点。{@link GeometryPool#VERTEX_STRIDE_BYTES}）の読み口（呼ぶたびに位置の独立した見え方）。 */
    public ByteBuffer vertices() { return vertices.duplicate().order(ByteOrder.nativeOrder()); }

    /** 添字（4 B / 添字）の読み口（呼ぶたびに位置の独立した見え方）。 */
    public ByteBuffer indices() { return indices.duplicate().order(ByteOrder.nativeOrder()); }

    /** 描きうるノードの数。 */
    public int count() { return count; }

    public int meshId(int i) { return meshIds[i]; }

    public int entityTag(int i) { return entityTags[i]; }

    public MaterialDesc material(int i) { return materials[i]; }

    /** ノード {@code i} のワールド行列の成分 {@code k}（列優先）。 */
    public float matrix(int i, int k) { return matrices[i * MATRIX_FLOATS + k]; }

    /** ノード {@code i} の境界箱の成分 {@code k}（min xyz・max xyz）。 */
    public float bound(int i, int k) { return bounds[i * BOUNDS_FLOATS + k]; }
}
