package io.github.bulixengine.core.scene3d;

import java.nio.ByteBuffer;
import java.util.function.IntPredicate;

/**
 * 3D のレイキャスト。ワールドの不変の写し（{@link Scene3DSnapshot}。描けるノードだけ）のワールド AABB から作る 境界箱の木（{@link BoxTree3D}）で候補を絞り、メッシュの
 * 三角形で厳密に判定する。GPU にも描画バックエンドにも依らない純 CPU の処理で、ヘッドレスでも同じ結果になる（クリック・ホバーの当たり判定の土台）。
 *
 * <p>木は写しのノードの部分の実体が替わったときだけ直す（カメラ・ライト・材質の変化では触らない）。作業用の配列は使い回し、レイごとには確保しない。
 * 隠したノードは当たらない。三角形は表裏を問わない。</p>
 */
public final class Raycaster3D {
    /** 最も近い当たり。{@code node < 0} なら当たりなし。{@code t} はレイの媒介変数（方向が単位長なら距離）。 */
    public static final class Hit {
        public int node = -1;
        public int entityTag;
        public int triangle;
        public float t;
        public float x, y, z;
        /** 三角形内の重心座標（頂点 1・頂点 2 の重み。頂点 0 は {@code 1 - u - v}）。 */
        public float u, v;

        public boolean hit() {
            return node >= 0;
        }

        public void clear() {
            node = -1;
        }
    }

    private static final int STACK = 96;
    private static final IntPredicate ANY = node -> true;

    private final BoxTree3D tree = new BoxTree3D();
    private final int[] stack = new int[STACK];
    private final CameraSpec camera = new CameraSpec();
    private final float[] inverse = new float[16];
    private final Hit each = new Hit();

    /** 全ての当たりの受け手（{@code hit} は次の当たりで書き換わる）。 */
    @FunctionalInterface
    public interface HitSink {
        void hit(Hit hit);
    }

    /** 境界箱の木を作り直した回数と、木を保って動いた箱だけを直した回数。 */
    public int rebuilds() { return tree.rebuilds(); }

    public int refits() { return tree.refits(); }

    /**
     * 描く範囲（{@code viewportW × viewportH} の画素）の点（左上原点）から出るレイで最も近い当たりを {@code out} へ。当たりが無ければ
     * {@code out.node} が負。カメラは写しのものを、描く範囲の縦横比で使う（描画器と同じ）。文書の部分木を貼った板は通り抜ける（板の中の当たりは
     * 文書の当たり判定が先に答える）。描かない遠い面より奥の物には当たらない。
     * @return 当たったか
     */
    public boolean pickScreen(ViewportSnapshot view, float px, float py, int viewportW, int viewportH, Hit out) {
        float[] ray = new float[6];
        out.clear();
        float far = screenRay(view, 2f * px / viewportW - 1f, 1f - 2f * py / viewportH, viewportW, viewportH, ray);
        if (far == 0f) return false;
        Scene3DSnapshot world = view.world();
        return first(world, ray, 0f, far, node -> world.panel(node) == null, out);
    }

    /**
     * 描く範囲の点（正規化した座標。左下が (-1, -1)、右上が (1, 1)）を通るレイ: 近い面の上の始点 xyz と、単位の向き xyz を {@code ray} へ。
     * @return 始点から遠い面までの長さ（描く範囲はそこまで）。カメラがつぶれていれば 0
     */
    public float screenRay(ViewportSnapshot view, float nx, float ny, int viewportW, int viewportH, float[] ray) {
        if (!invert(view.cameraInto(camera, viewportW, viewportH).viewProjMatrix(), inverse)) return 0f;
        float[] a = unproject(inverse, nx, ny, -1f), b = unproject(inverse, nx, ny, 1f);
        float dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!(len >= 1e-12f && len < Float.POSITIVE_INFINITY)) return 0f;
        System.arraycopy(a, 0, ray, 0, 3);
        ray[3] = dx / len;
        ray[4] = dy / len;
        ray[5] = dz / len;
        return len;
    }

    /**
     * レイ {@code ray}（始点 xyz・単位の向き xyz）の {@code tMax} より手前に、板でない物があるか。索引を作らずに全部の箱を調べる（板の当たりが
     * 隠れているかを、文書の当たり判定のどのスレッドからも状態なしで問う）。
     */
    public static boolean blocked(Scene3DSnapshot world, float[] ray, float tMax) {
        float ix = inv(ray[3]), iy = inv(ray[4]), iz = inv(ray[5]);
        float[] box = new float[6];
        Hit hit = new Hit();
        if (!world.retain()) return true; // 期限の切れた写し: 形を読めないので、板へは通さない（場面の要素が受ける）
        MeshBuffers meshes = world.geometry();
        try {
            for (int i = world.next(0); i >= 0; i = world.next(i + 1)) {
                for (int k = 0; k < 6; k++) box[k] = world.bound(i, k);
                if (slab(box, 0, ray[0], ray[1], ray[2], ix, iy, iz, tMax) < 0 || world.panel(i) != null) continue;
                narrow(world, meshes, i, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], 0f, tMax, hit);
                if (hit.node >= 0) return true;
            }
            return false;
        } finally {
            world.release();
        }
    }

    /** ワールド空間のレイ（始点・方向）。{@code tMax} までで最も近い当たりを {@code out} へ。 */
    public boolean cast(Scene3DSnapshot world, float ox, float oy, float oz, float dx, float dy, float dz, float tMax, Hit out) {
        out.clear();
        walk(world, ox, oy, oz, dx, dy, dz, 0f, tMax, ANY, false, out, null);
        return out.node >= 0;
    }

    /** レイ {@code ray}（始点 xyz・単位の向き xyz）の {@code tMin} から {@code tMax} までで、{@code among} のノードへの最も近い当たりを {@code out} へ。 */
    public boolean first(Scene3DSnapshot world, float[] ray, float tMin, float tMax, IntPredicate among, Hit out) {
        out.clear();
        walk(world, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], tMin, tMax, among, false, out, null);
        return out.node >= 0;
    }

    /** {@link #first} と同じ範囲に 1 つでも当たりがあるか（見つけたら打ち切る）。 */
    public boolean any(Scene3DSnapshot world, float[] ray, float tMin, float tMax, IntPredicate among) {
        each.clear();
        walk(world, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], tMin, tMax, among, true, each, null);
        return each.node >= 0;
    }

    /** {@link #first} と同じ範囲の、ノードごとに最も近い当たりを {@code sink} へ渡す（順は決めない）。 */
    public void all(Scene3DSnapshot world, float[] ray, float tMin, float tMax, IntPredicate among, HitSink sink) {
        walk(world, ray[0], ray[1], ray[2], ray[3], ray[4], ray[5], tMin, tMax, among, false, each, sink);
    }

    private void walk(Scene3DSnapshot world, float ox, float oy, float oz, float dx, float dy, float dz, float tMin, float tMax,
                      IntPredicate among, boolean any, Hit out, HitSink sink) {
        tree.sync(world);
        if (tree.size == 0) return;
        if (!world.retain()) throw new IllegalStateException("期限の切れた 3D の写し");
        try {
            traverse(world, world.geometry(), ox, oy, oz, dx, dy, dz, tMin, tMax, among, any, out, sink);
        } finally {
            world.release();
        }
    }

    private void traverse(Scene3DSnapshot world, MeshBuffers meshes, float ox, float oy, float oz, float dx, float dy, float dz, float tMin, float best,
                          IntPredicate among, boolean any, Hit out, HitSink sink) {
        float ix = inv(dx), iy = inv(dy), iz = inv(dz);
        float[] box = tree.box;
        int sp = 0;
        stack[sp++] = 0;
        while (sp > 0) {
            int n = stack[--sp];
            if (slab(box, n * 6, ox, oy, oz, ix, iy, iz, best) < 0) continue;
            if (tree.count[n] > 0) {
                for (int k = tree.first[n], e = k + tree.count[n]; k < e; k++) {
                    int node = tree.prims[k];
                    if (slab(tree.primBox, k * 6, ox, oy, oz, ix, iy, iz, best) < 0 || !among.test(node)) continue;
                    if (sink == null) {
                        best = narrow(world, meshes, node, ox, oy, oz, dx, dy, dz, tMin, best, out);
                        if (any && out.node >= 0) return;
                    } else {
                        out.clear();
                        narrow(world, meshes, node, ox, oy, oz, dx, dy, dz, tMin, best, out);
                        if (out.node >= 0) sink.hit(out);
                    }
                }
            } else {
                // 近い子を後に積んで先に取り出す
                int l = tree.left[n], r = tree.right[n];
                float tl = slab(box, l * 6, ox, oy, oz, ix, iy, iz, best), tr = slab(box, r * 6, ox, oy, oz, ix, iy, iz, best);
                if (tl >= 0 && tr >= 0) {
                    if (tl <= tr) { stack[sp++] = r; stack[sp++] = l; } else { stack[sp++] = l; stack[sp++] = r; }
                } else if (tl >= 0) stack[sp++] = l;
                else if (tr >= 0) stack[sp++] = r;
            }
        }
    }

    private static float inv(float d) {
        return Math.abs(d) < 1e-30f ? (d < 0 ? -1e30f : 1e30f) : 1f / d;
    }

    /** レイと箱の交差。入る距離（始点が箱の中なら 0）。外れ・{@code tMax} 超えは負。 */
    private static float slab(float[] box, int o, float ox, float oy, float oz, float ix, float iy, float iz, float tMax) {
        float t1 = (box[o] - ox) * ix, t2 = (box[o + 3] - ox) * ix;
        float tmin = Math.min(t1, t2), tmax = Math.max(t1, t2);
        t1 = (box[o + 1] - oy) * iy;
        t2 = (box[o + 4] - oy) * iy;
        tmin = Math.max(tmin, Math.min(t1, t2));
        tmax = Math.min(tmax, Math.max(t1, t2));
        t1 = (box[o + 2] - oz) * iz;
        t2 = (box[o + 5] - oz) * iz;
        tmin = Math.max(tmin, Math.min(t1, t2));
        tmax = Math.min(tmax, Math.max(t1, t2));
        if (tmax < 0 || tmin > tmax || tmin > tMax) return -1f;
        return Math.max(tmin, 0f);
    }

    /** ノードのメッシュの三角形で厳密に判定する（レイをローカル空間へ戻して Möller–Trumbore）。よい当たりなら {@code out} を更新して距離を返す。 */
    private static float narrow(Scene3DSnapshot w, MeshBuffers meshes, int node,
                                float ox, float oy, float oz, float dx, float dy, float dz, float tMin, float best, Hit out) {
        MeshHandle mesh = meshes.mesh(w.meshId(node));
        if (mesh == null || mesh.isEmpty()) return best;
        float m0 = w.matrix(node, 0), m1 = w.matrix(node, 1), m2 = w.matrix(node, 2);
        float m4 = w.matrix(node, 4), m5 = w.matrix(node, 5), m6 = w.matrix(node, 6);
        float m8 = w.matrix(node, 8), m9 = w.matrix(node, 9), m10 = w.matrix(node, 10);
        float tx = w.matrix(node, 12), ty = w.matrix(node, 13), tz = w.matrix(node, 14);
        // 3x3（列優先）の逆行列
        float c00 = m5 * m10 - m9 * m6, c01 = m9 * m2 - m1 * m10, c02 = m1 * m6 - m5 * m2;
        float det = m0 * c00 + m4 * c01 + m8 * c02;
        if (Math.abs(det) < 1e-20f) return best;
        float id = 1f / det;
        float i0 = c00 * id, i1 = c01 * id, i2 = c02 * id;
        float i4 = (m8 * m6 - m4 * m10) * id, i5 = (m0 * m10 - m8 * m2) * id, i6 = (m4 * m2 - m0 * m6) * id;
        float i8 = (m4 * m9 - m8 * m5) * id, i9 = (m8 * m1 - m0 * m9) * id, i10 = (m0 * m5 - m4 * m1) * id;
        float rx = ox - tx, ry = oy - ty, rz = oz - tz;
        float lox = i0 * rx + i4 * ry + i8 * rz, loy = i1 * rx + i5 * ry + i9 * rz, loz = i2 * rx + i6 * ry + i10 * rz;
        float ldx = i0 * dx + i4 * dy + i8 * dz, ldy = i1 * dx + i5 * dy + i9 * dz, ldz = i2 * dx + i6 * dy + i10 * dz;

        ByteBuffer vb = mesh.vertices().data();
        float[] pose = w.pose(node), corners = pose == null ? null : new float[9], blend = pose == null ? null : new float[SkinRange.POSE_FLOATS];
        float bestT = best;
        int bestTri = -1;
        float bu = 0, bv = 0;
        for (int t = 0, tris = mesh.indexCount() / 3; t < tris; t++) {
            float ax, ay, az, e1x, e1y, e1z, e2x, e2y, e2z;
            if (pose == null) {
                int p0 = mesh.vertexAt(mesh.index(t * 3)), p1 = mesh.vertexAt(mesh.index(t * 3 + 1)), p2 = mesh.vertexAt(mesh.index(t * 3 + 2));
                ax = vb.getFloat(p0); ay = vb.getFloat(p0 + 4); az = vb.getFloat(p0 + 8);
                e1x = vb.getFloat(p1) - ax; e1y = vb.getFloat(p1 + 4) - ay; e1z = vb.getFloat(p1 + 8) - az;
                e2x = vb.getFloat(p2) - ax; e2y = vb.getFloat(p2 + 4) - ay; e2z = vb.getFloat(p2 + 8) - az;
            } else {
                posed(mesh, t, pose, blend, corners);
                ax = corners[0]; ay = corners[1]; az = corners[2];
                e1x = corners[3] - ax; e1y = corners[4] - ay; e1z = corners[5] - az;
                e2x = corners[6] - ax; e2y = corners[7] - ay; e2z = corners[8] - az;
            }
            float px = ldy * e2z - ldz * e2y, py = ldz * e2x - ldx * e2z, pz = ldx * e2y - ldy * e2x;
            float d = e1x * px + e1y * py + e1z * pz;
            if (Math.abs(d) < 1e-20f) continue;
            float inv = 1f / d;
            float sx = lox - ax, sy = loy - ay, sz = loz - az;
            float u = (sx * px + sy * py + sz * pz) * inv;
            if (u < 0f || u > 1f) continue;
            float qx = sy * e1z - sz * e1y, qy = sz * e1x - sx * e1z, qz = sx * e1y - sy * e1x;
            float v = (ldx * qx + ldy * qy + ldz * qz) * inv;
            if (v < 0f || u + v > 1f) continue;
            float tt = (e2x * qx + e2y * qy + e2z * qz) * inv;
            if (tt < tMin || tt >= bestT) continue;
            bestT = tt;
            bestTri = t;
            bu = u;
            bv = v;
        }
        if (bestTri < 0) return best;
        out.node = node;
        out.entityTag = w.entityTag(node);
        out.triangle = bestTri;
        out.t = bestT;
        out.x = ox + dx * bestT;
        out.y = oy + dy * bestT;
        out.z = oz + dz * bestT;
        out.u = bu;
        out.v = bv;
        return bestT;
    }

    /** 骨で動く形の三角形 {@code t} の 3 つの頂点の位置を {@code out} へ。 */
    private static void posed(MeshHandle mesh, int t, float[] pose, float[] m, float[] out) {
        ByteBuffer vb = mesh.vertices().data();
        for (int k = 0; k < 3; k++) {
            int v = mesh.index(t * 3 + k), p = mesh.vertexAt(v);
            mesh.skin().blend(v, pose, m);
            float x = vb.getFloat(p), y = vb.getFloat(p + 4), z = vb.getFloat(p + 8);
            for (int r = 0; r < 3; r++) out[k * 3 + r] = m[r * 4] * x + m[r * 4 + 1] * y + m[r * 4 + 2] * z + m[r * 4 + 3];
        }
    }

    // ---- 行列（列優先 4x4）----

    private static float[] unproject(float[] inv, float x, float y, float z) {
        float ox = inv[0] * x + inv[4] * y + inv[8] * z + inv[12];
        float oy = inv[1] * x + inv[5] * y + inv[9] * z + inv[13];
        float oz = inv[2] * x + inv[6] * y + inv[10] * z + inv[14];
        float ow = inv[3] * x + inv[7] * y + inv[11] * z + inv[15];
        return new float[]{ox / ow, oy / ow, oz / ow};
    }

    /** 4x4（列優先）の逆行列。特異なら false。 */
    static boolean invert(float[] m, float[] out) {
        double[] a = new double[16];
        for (int i = 0; i < 16; i++) a[i] = m[i];
        double[] inv = new double[16];
        inv[0] = a[5] * a[10] * a[15] - a[5] * a[11] * a[14] - a[9] * a[6] * a[15] + a[9] * a[7] * a[14] + a[13] * a[6] * a[11] - a[13] * a[7] * a[10];
        inv[4] = -a[4] * a[10] * a[15] + a[4] * a[11] * a[14] + a[8] * a[6] * a[15] - a[8] * a[7] * a[14] - a[12] * a[6] * a[11] + a[12] * a[7] * a[10];
        inv[8] = a[4] * a[9] * a[15] - a[4] * a[11] * a[13] - a[8] * a[5] * a[15] + a[8] * a[7] * a[13] + a[12] * a[5] * a[11] - a[12] * a[7] * a[9];
        inv[12] = -a[4] * a[9] * a[14] + a[4] * a[10] * a[13] + a[8] * a[5] * a[14] - a[8] * a[6] * a[13] - a[12] * a[5] * a[10] + a[12] * a[6] * a[9];
        inv[1] = -a[1] * a[10] * a[15] + a[1] * a[11] * a[14] + a[9] * a[2] * a[15] - a[9] * a[3] * a[14] - a[13] * a[2] * a[11] + a[13] * a[3] * a[10];
        inv[5] = a[0] * a[10] * a[15] - a[0] * a[11] * a[14] - a[8] * a[2] * a[15] + a[8] * a[3] * a[14] + a[12] * a[2] * a[11] - a[12] * a[3] * a[10];
        inv[9] = -a[0] * a[9] * a[15] + a[0] * a[11] * a[13] + a[8] * a[1] * a[15] - a[8] * a[3] * a[13] - a[12] * a[1] * a[11] + a[12] * a[3] * a[9];
        inv[13] = a[0] * a[9] * a[14] - a[0] * a[10] * a[13] - a[8] * a[1] * a[14] + a[8] * a[2] * a[13] + a[12] * a[1] * a[10] - a[12] * a[2] * a[9];
        inv[2] = a[1] * a[6] * a[15] - a[1] * a[7] * a[14] - a[5] * a[2] * a[15] + a[5] * a[3] * a[14] + a[13] * a[2] * a[7] - a[13] * a[3] * a[6];
        inv[6] = -a[0] * a[6] * a[15] + a[0] * a[7] * a[14] + a[4] * a[2] * a[15] - a[4] * a[3] * a[14] - a[12] * a[2] * a[7] + a[12] * a[3] * a[6];
        inv[10] = a[0] * a[5] * a[15] - a[0] * a[7] * a[13] - a[4] * a[1] * a[15] + a[4] * a[3] * a[13] + a[12] * a[1] * a[7] - a[12] * a[3] * a[5];
        inv[14] = -a[0] * a[5] * a[14] + a[0] * a[6] * a[13] + a[4] * a[1] * a[14] - a[4] * a[2] * a[13] - a[12] * a[1] * a[6] + a[12] * a[2] * a[5];
        inv[3] = -a[1] * a[6] * a[11] + a[1] * a[7] * a[10] + a[5] * a[2] * a[11] - a[5] * a[3] * a[10] - a[9] * a[2] * a[7] + a[9] * a[3] * a[6];
        inv[7] = a[0] * a[6] * a[11] - a[0] * a[7] * a[10] - a[4] * a[2] * a[11] + a[4] * a[3] * a[10] + a[8] * a[2] * a[7] - a[8] * a[3] * a[6];
        inv[11] = -a[0] * a[5] * a[11] + a[0] * a[7] * a[9] + a[4] * a[1] * a[11] - a[4] * a[3] * a[9] - a[8] * a[1] * a[7] + a[8] * a[3] * a[5];
        inv[15] = a[0] * a[5] * a[10] - a[0] * a[6] * a[9] - a[4] * a[1] * a[10] + a[4] * a[2] * a[9] + a[8] * a[1] * a[6] - a[8] * a[2] * a[5];
        double det = a[0] * inv[0] + a[1] * inv[4] + a[2] * inv[8] + a[3] * inv[12];
        if (Math.abs(det) < 1e-30) return false;
        double r = 1.0 / det;
        for (int i = 0; i < 16; i++) out[i] = (float) (inv[i] * r);
        return true;
    }
}
