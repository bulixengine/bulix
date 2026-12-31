package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import java.util.Arrays;

/**
 * 描けるノードのワールドの境界箱を束ねる二分の木（{@link Raycaster3D} がレイで候補を絞る）。写し {@link Scene3DSnapshot} が替わったとき、
 * 描けるノードの顔ぶれが同じなら木の形を保ち、変わった塊（{@link NodeChunk} の実体が違う所）だけを読んで、動いた箱とその祖先の箱を直す。
 * 顔ぶれが変わったときと、動いた物で箱が広がり過ぎたとき（{@link #WORN}）だけ作り直す。
 */
final class BoxTree3D {
    static final int BOX = Scene3DSnapshot.BOUNDS_FLOATS;
    private static final int LEAF_SIZE = 4;
    private static final int SLOTS = Scene3DArena.CHUNK_SLOTS;
    private static final NodeChunk[] NONE = {};
    /** 節の箱の表面積の和が、作ったときのこの倍を超えたら作り直す（レイが通る節の数は、面積の和にほぼ比例する）。 */
    private static final double WORN = 2;
    /** 動いた物が節の数のこの分の 1 を超えたら、葉から 1 つずつ上らずに全部の節をなめる。 */
    private static final int SWEEP = 8;

    /** 節 {@code i} の箱は {@code box[6i..6i+5]}。葉は {@code count > 0} で、物は {@code prims[first..first + count)}。内部の子は {@code left}・{@code right}（番号は親より大きい）。 */
    float[] box = new float[0];
    int[] left = new int[0], right = new int[0], first = new int[0], count = new int[0];
    private int[] parent = new int[0];
    /** 葉に並べた物: ノードの番号と箱。 */
    int[] prims = new int[0];
    float[] primBox = new float[0];
    private int[] leafOf = new int[0];
    /** 直している間の、動いた物の葉。 */
    private int[] changed = new int[0];
    /** ノードの番号ごとの、{@link #prims} の中の位置（顔ぶれに無い番号の値は使わない）。 */
    private int[] place = new int[0];
    int size;
    private int nodes;
    private NodeChunk[] built = NONE;
    private double area, builtArea;
    private int rebuilds, refits;

    /** 作り直した・箱だけを直した回数。 */
    int rebuilds() { return rebuilds; }

    int refits() { return refits; }

    /** 木を写し {@code world} に合わせる。 */
    void sync(Scene3DSnapshot world) {
        NodeChunk[] now = world.nodes();
        if (now == built) return;
        if (size > 0 && sameNodes(now)) refit(now);
        else rebuild(world);
        built = now;
    }

    private static long drawable(NodeChunk[] chunks, int c) { return c < chunks.length ? chunks[c].drawable : 0; }

    private boolean sameNodes(NodeChunk[] now) {
        for (int c = 0, n = Math.max(now.length, built.length); c < n; c++) {
            if (drawable(now, c) != drawable(built, c)) return false;
        }
        return true;
    }

    private void refit(NodeChunk[] now) {
        int moved = 0;
        for (int c = 0; c < Math.min(now.length, built.length); c++) {
            NodeChunk chunk = now[c];
            if (chunk == built[c]) continue;
            for (long rest = chunk.drawable; rest != 0; rest &= rest - 1) {
                int lane = Long.numberOfTrailingZeros(rest), at = place[c * SLOTS + lane], from = lane * BOX, to = at * BOX;
                if (Arrays.equals(chunk.bounds, from, from + BOX, primBox, to, to + BOX)) continue;
                System.arraycopy(chunk.bounds, from, primBox, to, BOX);
                changed[moved++] = leafOf[at];
            }
        }
        if (moved == 0) return;
        refits++;
        if (moved > nodes / SWEEP) { // 多くが動いた: 子は親より後ろの番号なので、後ろから 1 回なめれば全部の節が直る
            for (int i = nodes - 1; i >= 0; i--) fit(i);
        } else {
            for (int i = 0; i < moved; i++) {
                for (int at = changed[i]; at >= 0 && fit(at); ) at = parent[at];
            }
        }
        if (area > builtArea * WORN) build();
    }

    /** 節 {@code node} の箱を、中の物か 2 つの子から直す。変わらなければ偽。 */
    private boolean fit(int node) {
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        boolean leaf = count[node] > 0;
        float[] from = leaf ? primBox : box;
        for (int k = 0, n = leaf ? count[node] : 2; k < n; k++) {
            int o = (leaf ? first[node] + k : k == 0 ? left[node] : right[node]) * BOX;
            x0 = Math.min(x0, from[o]); y0 = Math.min(y0, from[o + 1]); z0 = Math.min(z0, from[o + 2]);
            x1 = Math.max(x1, from[o + 3]); y1 = Math.max(y1, from[o + 4]); z1 = Math.max(z1, from[o + 5]);
        }
        int o = node * BOX;
        if (box[o] == x0 && box[o + 1] == y0 && box[o + 2] == z0 && box[o + 3] == x1 && box[o + 4] == y1 && box[o + 5] == z1) return false;
        area -= surface(o);
        put(o, x0, y0, z0, x1, y1, z1);
        area += surface(o);
        return true;
    }

    private void put(int o, float x0, float y0, float z0, float x1, float y1, float z1) {
        box[o] = x0; box[o + 1] = y0; box[o + 2] = z0; box[o + 3] = x1; box[o + 4] = y1; box[o + 5] = z1;
    }

    private double surface(int o) {
        double x = box[o + 3] - box[o], y = box[o + 4] - box[o + 1], z = box[o + 5] - box[o + 2];
        return x * y + y * z + z * x;
    }

    // ---------------------------------------------------------------- 作る

    private void rebuild(Scene3DSnapshot world) {
        int n = world.count();
        size = 0;
        if (n == 0) return;
        if (prims.length < n) {
            int cap = Math.max(n, prims.length * 2);
            prims = new int[cap];
            primBox = new float[cap * BOX];
            leafOf = new int[cap];
            changed = new int[cap];
            box = new float[cap * 2 * BOX];
            left = new int[cap * 2];
            right = new int[cap * 2];
            first = new int[cap * 2];
            count = new int[cap * 2];
            parent = new int[cap * 2];
        }
        int slots = world.nodes().length * SLOTS;
        if (place.length < slots) place = new int[Math.max(slots, place.length * 2)];
        int i = 0;
        for (int id = world.next(0); id >= 0; id = world.next(id + 1), i++) {
            prims[i] = id;
            for (int k = 0; k < BOX; k++) primBox[i * BOX + k] = world.bound(id, k);
        }
        size = n;
        build();
    }

    /** 今の {@link #prims}・{@link #primBox} から組み直す（並べ替えはその場でする）。 */
    private void build() {
        rebuilds++;
        nodes = 0;
        area = 0;
        split(0, size, -1);
        builtArea = area;
        for (int i = 0; i < size; i++) place[prims[i]] = i;
    }

    private int split(int lo, int hi, int above) {
        int node = nodes++;
        parent[node] = above;
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        float cx0 = x0, cy0 = x0, cz0 = x0, cx1 = x1, cy1 = x1, cz1 = x1;
        for (int i = lo; i < hi; i++) {
            int o = i * BOX;
            x0 = Math.min(x0, primBox[o]); y0 = Math.min(y0, primBox[o + 1]); z0 = Math.min(z0, primBox[o + 2]);
            x1 = Math.max(x1, primBox[o + 3]); y1 = Math.max(y1, primBox[o + 4]); z1 = Math.max(z1, primBox[o + 5]);
            float cx = key(i, 0), cy = key(i, 1), cz = key(i, 2);
            cx0 = Math.min(cx0, cx); cx1 = Math.max(cx1, cx);
            cy0 = Math.min(cy0, cy); cy1 = Math.max(cy1, cy);
            cz0 = Math.min(cz0, cz); cz1 = Math.max(cz1, cz);
        }
        put(node * BOX, x0, y0, z0, x1, y1, z1);
        area += surface(node * BOX);
        if (hi - lo <= LEAF_SIZE) {
            first[node] = lo;
            count[node] = hi - lo;
            for (int i = lo; i < hi; i++) leafOf[i] = node;
            return node;
        }
        float ex = cx1 - cx0, ey = cy1 - cy0, ez = cz1 - cz0;
        int mid = (lo + hi) >>> 1;
        select(lo, hi - 1, mid, ex >= ey && ex >= ez ? 0 : ey >= ez ? 1 : 2);
        count[node] = 0;
        left[node] = split(lo, mid, node);
        right[node] = split(mid, hi, node);
        return node;
    }

    /** 物 {@code i} の箱の中心の 2 倍。 */
    private float key(int i, int axis) { return primBox[i * BOX + axis] + primBox[i * BOX + 3 + axis]; }

    private void swap(int i, int j) {
        int p = prims[i];
        prims[i] = prims[j];
        prims[j] = p;
        for (int a = i * BOX, b = j * BOX, end = a + BOX; a < end; a++, b++) {
            float v = primBox[a];
            primBox[a] = primBox[b];
            primBox[b] = v;
        }
    }

    /** {@code [lo..hi]} を、{@code k} 番目が軸の中心の順で正しい位置に来るように並べる（クイックセレクト）。 */
    private void select(int lo, int hi, int k, int axis) {
        while (lo < hi) {
            float pivot = key((lo + hi) >>> 1, axis);
            int i = lo, j = hi;
            while (i <= j) {
                while (key(i, axis) < pivot) i++;
                while (key(j, axis) > pivot) j--;
                if (i <= j) swap(i++, j--);
            }
            if (k <= j) hi = j;
            else if (k >= i) lo = i;
            else return;
        }
    }
}
