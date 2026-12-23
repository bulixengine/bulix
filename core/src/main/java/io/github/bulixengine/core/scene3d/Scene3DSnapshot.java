package io.github.bulixengine.core.scene3d;

/**
 * 1 つの 3D ワールドのある時点の不変の写し（論理と描画の境界で描画の側へ渡す値。{@link Scene3DWorld#snapshot()}）。論理の側が変形を解き、
 * 描けるノード（場面に付いていて見えていて、メッシュを持つ）のメッシュ・材質・ワールド行列・境界箱と、ライト・見た目・ジオメトリを
 * 詰めて持つ。どのカメラで映すかは窓の写し {@link ViewportSnapshot} が持ち、同じ世界を映す窓どうしはこの実体を分け合う。
 *
 * <p>ノードはスロットの番号で読む（{@link #next} で描けるものだけをたどる）。中身は部分ごと（ノードの塊 {@link NodeChunk}・材質の表・
 * ライト・ジオメトリ）に共有し、変わらなかった部分は前の写しと同じ実体を指すので、読み手は実体の同一性（{@code ==}）だけで
 * 「変わっていない」を判る（世代の数は持たない）。</p>
 */
public final class Scene3DSnapshot {
    /** 1 ノードのワールド行列の float 数（列優先 4×4）。 */
    public static final int MATRIX_FLOATS = 16;
    /** 1 ノードの境界箱の float 数（min xyz・max xyz）。 */
    public static final int BOUNDS_FLOATS = 6;

    private static final int SHIFT = Integer.numberOfTrailingZeros(Scene3DArena.CHUNK_SLOTS), LANE = Scene3DArena.CHUNK_SLOTS - 1;

    private final long worldId;
    private final SceneLook look;
    private final LightDesc light;
    private final MeshBuffers geometry;
    private final MaterialDesc[] materials;
    private final NodeChunk[] nodes;
    private final int count;
    private final int[] panels;

    /** {@link Scene3DWorld#snapshot()} が、変形を解いてから呼ぶ。部分は共有する（写した後に書き換えない）。 */
    Scene3DSnapshot(Scene3DWorld w, LightDesc light, NodeChunk[] nodes) {
        this.worldId = w.worldId();
        this.look = w.look();
        this.light = light;
        this.geometry = w.geometry().buffers();
        this.materials = w.materials().table();
        this.nodes = nodes;
        int n = 0;
        for (NodeChunk c : nodes) n += Long.bitCount(c.drawable);
        this.count = n;
        this.panels = w.panels().shown();
    }

    /** 描けるノードのうち、文書の部分木を貼った板の数と、{@code k} 番目の板のノードの番号。 */
    public int panelCount() { return panels.length; }

    public int panelNode(int k) { return panels[k]; }

    /** ノード {@code i} の板（文書の部分木を貼った板でなければ null）。 */
    public PanelPart panel(int i) {
        Texture3D map = material(i).baseColorMap();
        return map == null ? null : map.panel();
    }

    /** 文書の節 {@code number} を貼った、絵に出る板のノード（無ければ -1）。 */
    public int nodeOfPanel(int number) {
        for (int node : panels) if (panel(node).number() == number) return node;
        return -1;
    }

    public long worldId() { return worldId; }

    /** 世界の見た目（背景・霧・ブロックの光）。 */
    public SceneLook look() { return look; }

    /** 写したライト（読むだけ。書き換えない）。 */
    public LightDesc light() { return light; }

    /** 形の表（描画器は、この実体が替わったときだけ、替わった形を GPU へ送る）。中身は {@link MeshBuffers#pin} してから読む。 */
    public MeshBuffers geometry() { return geometry; }

    /**
     * 読み終えるまで中身を確保する（偽なら、確保する前に論理の側が先へ進み、もう読めない）。真なら、読み終えたときに {@link #release} する。
     * 確保している間は、論理の側がどれだけ先へ進んでも、取ったときの形・姿勢・境界箱の組のまま読める。
     */
    public boolean retain() { return geometry.pin(); }

    public void release() { geometry.unpin(); }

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

    /** ノード {@code i} が影を落とすか（半透明の物は落とさない）。 */
    public boolean castsShadow(int i) {
        return (nodes[i >> SHIFT].casts >>> (i & LANE) & 1L) != 0 && material(i).blendMode() != BlendMode3D.TRANSPARENT;
    }

    /** ノード {@code i} が影を受けるか。 */
    public boolean receivesShadow(int i) { return (nodes[i >> SHIFT].receives >>> (i & LANE) & 1L) != 0; }

    /** 骨で動くノード {@code i} の骨の行列の列（{@link SkinRange#blend} で頂点へ掛ける。動かないノードは null）。書き換えない。 */
    public float[] pose(int i) {
        float[][] poses = nodes[i >> SHIFT].poses;
        return poses == null ? null : poses[i & LANE];
    }

    /** ノード {@code i} のワールド行列の成分 {@code k}（列優先。骨で動くノードは単位行列）。 */
    public float matrix(int i, int k) { return nodes[i >> SHIFT].matrices[(i & LANE) * MATRIX_FLOATS + k]; }

    /** 半透明の物を奥から並べる鍵（ノードの箱の中心の {@link CameraSpec#sortDepth}）。 */
    public float sortDepth(CameraSpec camera, int i) {
        return camera.sortDepth((bound(i, 0) + bound(i, 3)) * 0.5f, (bound(i, 1) + bound(i, 4)) * 0.5f, (bound(i, 2) + bound(i, 5)) * 0.5f);
    }

    /** ノード {@code i} の境界箱の成分 {@code k}（min xyz・max xyz）。 */
    public float bound(int i, int k) { return nodes[i >> SHIFT].bounds[(i & LANE) * BOUNDS_FLOATS + k]; }
}
