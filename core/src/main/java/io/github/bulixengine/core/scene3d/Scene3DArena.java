package io.github.bulixengine.core.scene3d;

import io.github.bulixengine.core.kernel.memory.OffHeapFloatColumn;
import io.github.bulixengine.core.kernel.memory.OffHeapIntColumn;

import java.util.Arrays;

/**
 * 3D シーンノードのオフヒープ SoA アリーナ。
 *
 * <p>数の列は 64 バイト境界に揃ったオフヒープ列（{@link OffHeapFloatColumn} / {@link OffHeapIntColumn}）で確保し、解放したスロットは
 * フリーリストで O(1) に使い回す。スロットごとの世代（{@link #generation}）が、番号だけを覚えている取っ手（公開の {@code Object3D}）に
 * 自分のノードがまだ生きているかを教える。</p>
 *
 * <p>姿勢・親子・可視の変わったノードは列 {@link #pending} に 1 度だけ入り、{@link Transform3DSystem} がその部分木だけを解く。
 * 絵に出るノードは、場面に付いていて（{@link #FLAG_DETACHED} でない根の下）、自分と祖先が全て可視のもの（{@link #FLAG_SHOWN}。
 * 変形と一緒に解く）。書き換えたスロットの塊（{@link #CHUNK_SLOTS} 個ずつ）に印を付け、写し {@link Scene3DSnapshot} はその塊だけを作り直す。</p>
 */
public final class Scene3DArena {
    public static final int NULL_NODE = -1;

    public static final int TRS_STRIDE = 10;
    public static final int MAT_STRIDE = 16;
    public static final int BOUNDS_STRIDE = 6;
    public static final int TOPO_STRIDE = 5;
    public static final int RENDER_STRIDE = 4;

    public static final int TRS_POS_X = 0;
    public static final int TRS_POS_Y = 1;
    public static final int TRS_POS_Z = 2;
    public static final int TRS_ROT_X = 3;
    public static final int TRS_ROT_Y = 4;
    public static final int TRS_ROT_Z = 5;
    public static final int TRS_ROT_W = 6;
    public static final int TRS_SCALE_X = 7;
    public static final int TRS_SCALE_Y = 8;
    public static final int TRS_SCALE_Z = 9;

    public static final int TOPO_PARENT = 0;
    public static final int TOPO_FIRST_CHILD = 1;
    public static final int TOPO_NEXT_SIBLING = 2;
    public static final int TOPO_LAST_CHILD = 3;
    public static final int TOPO_PREV_SIBLING = 4;

    public static final int RENDER_MESH_ID = 0;
    public static final int RENDER_MATERIAL_ID = 1;
    public static final int RENDER_ENTITY_TAG = 2;
    public static final int RENDER_FLAGS = 3;

    public static final int FLAG_VISIBLE = 1 << 0;
    /** 列 {@link #pending} に入っている（変形をまだ解いていない）。 */
    static final int FLAG_PENDING = 1 << 1;
    public static final int FLAG_ALIVE = 1 << 2;
    /** 場面に付いていない部分木の根（API が作っただけ・外したノード。描かず、当たらない）。 */
    public static final int FLAG_DETACHED = 1 << 3;
    /** 絵に出る（場面に付いていて、自分と祖先が全て可視）。変形と一緒に解く。 */
    public static final int FLAG_SHOWN = 1 << 4;
    /** 文書の要素（{@code <mesh-3d>} ほか）と、その {@code src} のモデルのノード。並びと寿命は文書が決める。 */
    public static final int FLAG_DOCUMENT = 1 << 5;
    /** 影を落とさない・影を受けない（初めはどちらもする）。 */
    public static final int FLAG_CASTS_NO_SHADOW = 1 << 6, FLAG_RECEIVES_NO_SHADOW = 1 << 7;

    /** 写しと「変わった」の印の単位（スロットの数）。 */
    public static final int CHUNK_SLOTS = 64;

    private static final int INITIAL_CAPACITY = 64;

    private int capacity;
    private int highWater;
    private int aliveCount;

    private OffHeapFloatColumn localTrs;
    private OffHeapFloatColumn worldMat;
    private OffHeapFloatColumn bounds;
    private OffHeapIntColumn topology;
    private OffHeapIntColumn renderRef;

    private int[] freeStack;
    private int freeTop;

    /** 場面の根（親の無い、場面に付いたノード）の兄弟の列の端。 */
    private int rootHead = NULL_NODE, rootTail = NULL_NODE;
    private int[] stack;
    /** 姿勢・親子・可視・形が変わり、まだ解いていないノード（同じノードは 1 度だけ入る）。 */
    private int[] pending = new int[16];
    private int pendingCount;
    /** 前の写しの後に中身が変わった塊。 */
    private boolean[] staleChunks;
    /** スロットの世代（解放のたびに進む）。 */
    private int[] generations;
    /** カメラ・ライトの設定（{@link NodePart}。ふつうのノードは null）。 */
    private NodePart[] parts;
    /** 名前（文書の要素の id・glTF のノードの名前・API の名前。無ければ null）。 */
    private String[] names;
    /** 見た目に効く変更の知らせ先（{@link Scene3DWorld}）。 */
    private final Runnable changed;

    public Scene3DArena() {
        this(INITIAL_CAPACITY);
    }

    public Scene3DArena(int initialCapacity) {
        this(initialCapacity, () -> { });
    }

    Scene3DArena(Runnable changed) {
        this(INITIAL_CAPACITY, changed);
    }

    private Scene3DArena(int initialCapacity, Runnable changed) {
        this.changed = changed;
        this.capacity = Math.max(16, initialCapacity);
        this.localTrs = new OffHeapFloatColumn(this.capacity * TRS_STRIDE);
        this.worldMat = new OffHeapFloatColumn(this.capacity * MAT_STRIDE);
        this.bounds = new OffHeapFloatColumn(this.capacity * BOUNDS_STRIDE);
        this.topology = new OffHeapIntColumn(this.capacity * TOPO_STRIDE);
        this.renderRef = new OffHeapIntColumn(this.capacity * RENDER_STRIDE);
        this.freeStack = new int[this.capacity];
        this.stack = new int[this.capacity];
        this.staleChunks = new boolean[chunks(this.capacity)];
        this.generations = new int[this.capacity];
        this.parts = new NodePart[this.capacity];
        this.names = new String[this.capacity];
    }

    public int capacity() { return capacity; }
    public int highWater() { return highWater; }
    public int aliveCount() { return aliveCount; }

    public OffHeapFloatColumn localTrs() { return localTrs; }
    public OffHeapFloatColumn worldMat() { return worldMat; }
    public OffHeapFloatColumn bounds() { return bounds; }
    public OffHeapIntColumn topology() { return topology; }
    public OffHeapIntColumn renderRef() { return renderRef; }

    public int allocateNode() {
        return allocateNode(NULL_NODE);
    }

    /** 場面に付いていないノード（{@link #setParent} で付けるまで描かない）。 */
    public int allocateDetachedNode() {
        int id = allocateNode(NULL_NODE);
        unlinkChild(id, NULL_NODE);
        setFlag(id, FLAG_DETACHED, true);
        return id;
    }

    public int allocateNode(int parent) {
        if (parent != NULL_NODE) {
            checkAlive(parent);
        }
        int id;
        if (freeTop > 0) {
            id = freeStack[--freeTop];
        } else {
            if (highWater >= capacity) {
                grow(Math.max(capacity * 2, capacity + 64));
            }
            id = highWater++;
        }
        aliveCount++;
        initNode(id);
        linkChild(id, parent);
        return id;
    }

    private void initNode(int id) {
        int trsBase = id * TRS_STRIDE;
        localTrs.set(trsBase + TRS_POS_X, 0.0f);
        localTrs.set(trsBase + TRS_POS_Y, 0.0f);
        localTrs.set(trsBase + TRS_POS_Z, 0.0f);
        localTrs.set(trsBase + TRS_ROT_X, 0.0f);
        localTrs.set(trsBase + TRS_ROT_Y, 0.0f);
        localTrs.set(trsBase + TRS_ROT_Z, 0.0f);
        localTrs.set(trsBase + TRS_ROT_W, 1.0f);
        localTrs.set(trsBase + TRS_SCALE_X, 1.0f);
        localTrs.set(trsBase + TRS_SCALE_Y, 1.0f);
        localTrs.set(trsBase + TRS_SCALE_Z, 1.0f);

        int matBase = id * MAT_STRIDE;
        for (int i = 0; i < 16; i++) {
            worldMat.set(matBase + i, (i % 5 == 0) ? 1.0f : 0.0f);
        }

        int bBase = id * BOUNDS_STRIDE;
        for (int i = 0; i < BOUNDS_STRIDE; i++) {
            bounds.set(bBase + i, 0.0f);
        }

        int tBase = id * TOPO_STRIDE;
        topology.set(tBase + TOPO_PARENT, NULL_NODE);
        topology.set(tBase + TOPO_FIRST_CHILD, NULL_NODE);
        topology.set(tBase + TOPO_NEXT_SIBLING, NULL_NODE);
        topology.set(tBase + TOPO_LAST_CHILD, NULL_NODE);
        topology.set(tBase + TOPO_PREV_SIBLING, NULL_NODE);

        int rBase = id * RENDER_STRIDE;
        renderRef.set(rBase + RENDER_MESH_ID, -1);
        renderRef.set(rBase + RENDER_MATERIAL_ID, 0);
        renderRef.set(rBase + RENDER_ENTITY_TAG, 0);
        renderRef.set(rBase + RENDER_FLAGS, FLAG_ALIVE | FLAG_VISIBLE);
        queue(id);
    }

    public boolean isAlive(int id) {
        if (id < 0 || id >= highWater) return false;
        return (renderRef.get(id * RENDER_STRIDE + RENDER_FLAGS) & FLAG_ALIVE) != 0;
    }

    /** スロット {@code id} の世代。生きているノードの番号と世代の組は、解放すると二度と使われない。 */
    public int generation(int id) {
        return generations[id];
    }

    private boolean hasFlag(int id, int flag) {
        return isAlive(id) && (renderRef.get(id * RENDER_STRIDE + RENDER_FLAGS) & flag) != 0;
    }

    private void setFlag(int id, int flag, boolean on) {
        int idx = id * RENDER_STRIDE + RENDER_FLAGS;
        int flags = renderRef.get(idx);
        renderRef.set(idx, on ? flags | flag : flags & ~flag);
    }

    /** ノード自身の可視の設定（祖先が隠れていれば、真でも描かない。{@link #isShown}）。 */
    public boolean isVisible(int id) {
        return hasFlag(id, FLAG_VISIBLE);
    }

    /** 絵に出るか（直近に解いたときの、場面に付いていて自分と祖先が全て可視）。 */
    public boolean isShown(int id) {
        return hasFlag(id, FLAG_SHOWN);
    }

    /** 場面に付いていない部分木の根か。 */
    public boolean isDetached(int id) {
        return hasFlag(id, FLAG_DETACHED);
    }

    /** 文書の要素のノードか（{@link #FLAG_DOCUMENT}）。 */
    public boolean ownedByDocument(int id) {
        return hasFlag(id, FLAG_DOCUMENT);
    }

    /** ノードを文書のものにする（{@code Scene3DDomSync}）。 */
    public void claimForDocument(int id) {
        checkAlive(id);
        setFlag(id, FLAG_DOCUMENT, true);
    }

    public void setVisible(int id, boolean visible) {
        checkAlive(id);
        if (isVisible(id) == visible) return;
        setFlag(id, FLAG_VISIBLE, visible);
        queue(id); // 子孫の見え方も替わる
    }

    /** 主ライトの影を落とすか・受けるか（ライトが影を落とすときだけ効く）。 */
    public void setShadow(int id, boolean casts, boolean receives) {
        checkAlive(id);
        if (castsShadow(id) == casts && receivesShadow(id) == receives) return;
        setFlag(id, FLAG_CASTS_NO_SHADOW, !casts);
        setFlag(id, FLAG_RECEIVES_NO_SHADOW, !receives);
        markStale(id);
        changed.run();
    }

    public boolean castsShadow(int id) { return !hasFlag(id, FLAG_CASTS_NO_SHADOW); }

    public boolean receivesShadow(int id) { return !hasFlag(id, FLAG_RECEIVES_NO_SHADOW); }

    /** {@code child} を {@code newParent} の最後の子にする（{@link #NULL_NODE} なら場面の根に付ける）。 */
    public void setParent(int child, int newParent) {
        checkAlive(child);
        if (newParent != NULL_NODE) {
            checkAlive(newParent);
            for (int anc = newParent; anc != NULL_NODE; anc = topology.get(anc * TOPO_STRIDE + TOPO_PARENT)) {
                if (anc == child) throw new IllegalArgumentException("Cycle detected reparenting " + child + " under " + newParent);
            }
        }
        int currentParent = topology.get(child * TOPO_STRIDE + TOPO_PARENT);
        boolean stays = currentParent == newParent && !isDetached(child);
        if (!isDetached(child)) unlinkChild(child, currentParent);
        setFlag(child, FLAG_DETACHED, false);
        linkChild(child, newParent);
        if (!stays) queue(child); // 並びだけの入れ替えは絵を変えない
    }

    /** {@code id} の部分木を場面から外す（ノードは生きたまま）。 */
    public void detach(int id) {
        if (isDetached(id)) return;
        unlinkChild(id, parentOf(id));
        setFlag(id, FLAG_DETACHED, true);
        queue(id);
    }

    /** {@code child} を {@code parent}（{@link #NULL_NODE} なら場面の根）の子の列の最後へつなぐ。 */
    private void linkChild(int child, int parent) {
        int last = parent == NULL_NODE ? rootTail : topology.get(parent * TOPO_STRIDE + TOPO_LAST_CHILD);
        topology.set(child * TOPO_STRIDE + TOPO_PARENT, parent);
        topology.set(child * TOPO_STRIDE + TOPO_PREV_SIBLING, last);
        topology.set(child * TOPO_STRIDE + TOPO_NEXT_SIBLING, NULL_NODE);
        if (last != NULL_NODE) topology.set(last * TOPO_STRIDE + TOPO_NEXT_SIBLING, child);
        else setEnd(parent, TOPO_FIRST_CHILD, child);
        setEnd(parent, TOPO_LAST_CHILD, child);
    }

    private void setEnd(int parent, int end, int child) {
        if (parent != NULL_NODE) topology.set(parent * TOPO_STRIDE + end, child);
        else if (end == TOPO_FIRST_CHILD) rootHead = child;
        else rootTail = child;
    }

    private void unlinkChild(int child, int parent) {
        int prev = topology.get(child * TOPO_STRIDE + TOPO_PREV_SIBLING), next = topology.get(child * TOPO_STRIDE + TOPO_NEXT_SIBLING);
        if (prev != NULL_NODE) topology.set(prev * TOPO_STRIDE + TOPO_NEXT_SIBLING, next);
        else setEnd(parent, TOPO_FIRST_CHILD, next);
        if (next != NULL_NODE) topology.set(next * TOPO_STRIDE + TOPO_PREV_SIBLING, prev);
        else setEnd(parent, TOPO_LAST_CHILD, prev);
        topology.set(child * TOPO_STRIDE + TOPO_PARENT, NULL_NODE);
        topology.set(child * TOPO_STRIDE + TOPO_PREV_SIBLING, NULL_NODE);
        topology.set(child * TOPO_STRIDE + TOPO_NEXT_SIBLING, NULL_NODE);
    }

    /**
     * ノードとその子孫サブツリーを解放し、フリーリストへ戻す。
     */
    public void freeNode(int id) {
        checkAlive(id);
        if (!isDetached(id)) unlinkChild(id, parentOf(id));
        int sp = 0;
        stack[sp++] = id;
        while (sp > 0) {
            int cur = stack[--sp];
            for (int child = firstChild(cur); child != NULL_NODE; child = nextSibling(child)) stack[sp++] = child; // 深さによらず生きているノードの数まで
            markStale(cur);
            for (int k = 0; k < TOPO_STRIDE; k++) topology.set(cur * TOPO_STRIDE + k, NULL_NODE);
            renderRef.set(cur * RENDER_STRIDE + RENDER_MESH_ID, -1);
            renderRef.set(cur * RENDER_STRIDE + RENDER_FLAGS, 0);
            parts[cur] = null;
            names[cur] = null;
            generations[cur]++;
            freeStack[freeTop++] = cur;
            aliveCount--;
        }
        changed.run();
    }

    public void setPosition(int id, float x, float y, float z) {
        checkAlive(id);
        int b = id * TRS_STRIDE;
        localTrs.set(b + TRS_POS_X, x);
        localTrs.set(b + TRS_POS_Y, y);
        localTrs.set(b + TRS_POS_Z, z);
        queue(id);
    }

    public void setRotationQuat(int id, float qx, float qy, float qz, float qw) {
        checkAlive(id);
        float lenSq = qx * qx + qy * qy + qz * qz + qw * qw;
        if (lenSq > 1e-12f) {
            float inv = (float) (1.0 / Math.sqrt(lenSq));
            qx *= inv;
            qy *= inv;
            qz *= inv;
            qw *= inv;
        } else {
            qx = 0.0f;
            qy = 0.0f;
            qz = 0.0f;
            qw = 1.0f;
        }
        int b = id * TRS_STRIDE;
        localTrs.set(b + TRS_ROT_X, qx);
        localTrs.set(b + TRS_ROT_Y, qy);
        localTrs.set(b + TRS_ROT_Z, qz);
        localTrs.set(b + TRS_ROT_W, qw);
        queue(id);
    }

    public void setRotationEulerRadians(int id, float rx, float ry, float rz) {
        float hx = rx * 0.5f;
        float hy = ry * 0.5f;
        float hz = rz * 0.5f;
        float sx = (float) Math.sin(hx), cx = (float) Math.cos(hx);
        float sy = (float) Math.sin(hy), cy = (float) Math.cos(hy);
        float sz = (float) Math.sin(hz), cz = (float) Math.cos(hz);
        // R = Rz · Ry · Rx（固定の軸の X → Y → Z の順に回す）: q = qz * qy * qx
        float qw = cz * cy * cx + sz * sy * sx;
        float qx = cz * cy * sx - sz * sy * cx;
        float qy = cz * sy * cx + sz * cy * sx;
        float qz = sz * cy * cx - cz * sy * sx;
        setRotationQuat(id, qx, qy, qz, qw);
    }

    public void setScale(int id, float sx, float sy, float sz) {
        checkAlive(id);
        int b = id * TRS_STRIDE;
        localTrs.set(b + TRS_SCALE_X, sx);
        localTrs.set(b + TRS_SCALE_Y, sy);
        localTrs.set(b + TRS_SCALE_Z, sz);
        queue(id);
    }

    /** 姿勢の成分 {@code path} の今の値を {@code out} へ。 */
    void pose(int id, MotionPath path, float[] out) {
        int at = id * TRS_STRIDE + trs(path);
        for (int k = 0; k < path.size; k++) out[k] = localTrs.get(at + k);
    }

    /** 姿勢の成分 {@code path} を決める（向きだけが {@code w} を使う）。 */
    void pose(int id, MotionPath path, float x, float y, float z, float w) {
        switch (path) {
            case POSITION -> setPosition(id, x, y, z);
            case ROTATION -> setRotationQuat(id, x, y, z, w);
            case SCALE -> setScale(id, x, y, z);
        }
    }

    private static int trs(MotionPath path) {
        return switch (path) {
            case POSITION -> TRS_POS_X;
            case ROTATION -> TRS_ROT_X;
            case SCALE -> TRS_SCALE_X;
        };
    }

    public void setMesh(int id, int meshId) {
        checkAlive(id);
        renderRef.set(id * RENDER_STRIDE + RENDER_MESH_ID, meshId);
        queue(id);
    }

    public void setMaterial(int id, int materialId) {
        checkAlive(id);
        renderRef.set(id * RENDER_STRIDE + RENDER_MATERIAL_ID, materialId);
        markStale(id);
        changed.run();
    }

    public void setEntityTag(int id, int entityTag) {
        checkAlive(id);
        renderRef.set(id * RENDER_STRIDE + RENDER_ENTITY_TAG, entityTag);
        markStale(id);
        changed.run();
    }

    public int meshId(int id) {
        checkAlive(id);
        return renderRef.get(id * RENDER_STRIDE + RENDER_MESH_ID);
    }

    public int materialId(int id) {
        checkAlive(id);
        return renderRef.get(id * RENDER_STRIDE + RENDER_MATERIAL_ID);
    }

    public int entityTag(int id) {
        checkAlive(id);
        return renderRef.get(id * RENDER_STRIDE + RENDER_ENTITY_TAG);
    }

    public int parentOf(int id) {
        checkAlive(id);
        return topology.get(id * TOPO_STRIDE + TOPO_PARENT);
    }

    /** 最初の子（{@code id} が {@link #NULL_NODE} なら場面の最初の根。無ければ {@link #NULL_NODE}）。 */
    public int firstChild(int id) {
        return id == NULL_NODE ? rootHead : topology.get(id * TOPO_STRIDE + TOPO_FIRST_CHILD);
    }

    /** 次の兄弟（無ければ {@link #NULL_NODE}）。 */
    public int nextSibling(int id) {
        return topology.get(id * TOPO_STRIDE + TOPO_NEXT_SIBLING);
    }

    /** {@code root}（{@link #NULL_NODE} なら場面）の子孫で、名前が {@code name} の最初のノード（深さ優先の順。無ければ {@link #NULL_NODE}）。 */
    public int find(int root, String name) {
        int at = firstChild(root);
        while (at != NULL_NODE) {
            if (name.equals(names[at])) return at;
            int next = firstChild(at);
            for (int up = at; next == NULL_NODE; ) { // 子が無い: 次の兄弟、無ければ親の次の兄弟
                next = nextSibling(up);
                if (next != NULL_NODE) break;
                up = parentOf(up);
                if (up == root) return NULL_NODE;
            }
            at = next;
        }
        return NULL_NODE;
    }

    /** カメラ・ライトほかの設定（ふつうのノードは null）。 */
    public NodePart part(int id) {
        checkAlive(id);
        return parts[id];
    }

    void setPart(int id, NodePart part) {
        checkAlive(id);
        parts[id] = part;
    }

    public String name(int id) {
        checkAlive(id);
        return names[id];
    }

    public void setName(int id, String name) {
        checkAlive(id);
        names[id] = name;
    }

    /** {@code id} の部分木の変形と見え方を、次に解くときに解き直す。 */
    private void queue(int id) {
        int idx = id * RENDER_STRIDE + RENDER_FLAGS;
        int flags = renderRef.get(idx);
        if ((flags & FLAG_PENDING) == 0) {
            renderRef.set(idx, flags | FLAG_PENDING);
            if (pendingCount == pending.length) pending = Arrays.copyOf(pending, pendingCount * 2);
            pending[pendingCount++] = id;
        }
        changed.run();
    }

    int[] pending() { return pending; }

    /** 書き換えた形（{@link GeometryPool#isRewritten}）を使うノードの箱を解き直す列へ入れる。 */
    void queueRewritten(GeometryPool geometry) {
        for (int id = 0; id < highWater; id++) {
            int mesh = renderRef.get(id * RENDER_STRIDE + RENDER_MESH_ID);
            if (mesh >= 0 && hasFlag(id, FLAG_ALIVE) && geometry.isRewritten(mesh)) queue(id);
        }
    }

    int pendingCount() { return pendingCount; }

    void clearPending() { pendingCount = 0; }

    /** 部分木をたどる作業用の列（ノードの数だけの長さがある）。 */
    int[] stack() { return stack; }

    /** ノード {@code id} のある塊が、前の写しの後に変わったか（{@link #takeStale} と違い、下ろさない）。 */
    boolean isStale(int id) { return staleChunks[id / CHUNK_SLOTS]; }

    void markStale(int id) { staleChunks[id / CHUNK_SLOTS] = true; }

    /** 塊 {@code chunk} が前に聞いた後に変わったか（聞くと下ろす。聞くのは写しを作る {@link Scene3DWorld} だけ）。 */
    boolean takeStale(int chunk) {
        boolean was = staleChunks[chunk];
        staleChunks[chunk] = false;
        return was;
    }

    static int chunks(int slots) { return (slots + CHUNK_SLOTS - 1) / CHUNK_SLOTS; }

    private void checkAlive(int id) {
        if (!isAlive(id)) {
            throw new IllegalArgumentException("Dead or invalid Scene3D node: " + id);
        }
    }

    private void grow(int newCapacity) {
        OffHeapFloatColumn newTrs = new OffHeapFloatColumn(newCapacity * TRS_STRIDE);
        newTrs.copyPrefixFrom(localTrs, highWater * TRS_STRIDE);
        OffHeapFloatColumn newWorld = new OffHeapFloatColumn(newCapacity * MAT_STRIDE);
        newWorld.copyPrefixFrom(worldMat, highWater * MAT_STRIDE);
        OffHeapFloatColumn newBounds = new OffHeapFloatColumn(newCapacity * BOUNDS_STRIDE);
        newBounds.copyPrefixFrom(bounds, highWater * BOUNDS_STRIDE);
        OffHeapIntColumn newTopo = new OffHeapIntColumn(newCapacity * TOPO_STRIDE);
        newTopo.copyPrefixFrom(topology, highWater * TOPO_STRIDE);
        OffHeapIntColumn newRender = new OffHeapIntColumn(newCapacity * RENDER_STRIDE);
        newRender.copyPrefixFrom(renderRef, highWater * RENDER_STRIDE);

        this.localTrs = newTrs;
        this.worldMat = newWorld;
        this.bounds = newBounds;
        this.topology = newTopo;
        this.renderRef = newRender;
        this.freeStack = Arrays.copyOf(freeStack, newCapacity);
        this.stack = Arrays.copyOf(stack, newCapacity);
        this.staleChunks = Arrays.copyOf(staleChunks, chunks(newCapacity));
        this.generations = Arrays.copyOf(generations, newCapacity);
        this.parts = Arrays.copyOf(parts, newCapacity);
        this.names = Arrays.copyOf(names, newCapacity);
        this.capacity = newCapacity;
    }
}
