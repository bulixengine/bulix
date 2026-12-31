package io.github.bulixengine.core.l1_base.scene3d.geometry;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PackedNormal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntFunction;

/**
 * 1 つの世界の形の表と、頂点・添字の置き場（{@link GeometryPage}）。書き換えた形は空いた区間へ書き、古い区間は、それを含む表を描画の側が読み終えて
 * から使い回す（{@link MeshBuffers}）。同じくらいの大きさの形を書き換え続ける間、頂点のためには確保しない。形を足す・書き換える途中で失敗したら
 * （置き場のメモリが無いほか）、表・番号・区間はどれも前のまま（BX-382）。
 */
public final class GeometryPool {
    /** 頂点 1 つ: 位置 3（float）・法線（{@link PackedNormal} の 4 バイト）・uv 2（float）、色 4・光 2（0〜255 の 1 バイト）、空き 2。 */
    public static final int VERTEX_STRIDE_BYTES = 32;
    public static final int INDEX_STRIDE_BYTES = 4;

    /** 1 枚目のページと、それより大きくしないページの大きさ（頂点の数。添字は 2 倍）。大きな形は自分の大きさのページを持つ。 */
    private static final int FIRST_PAGE = 4096, FULL_PAGE = 32768;
    private static final MeshHandle[][] NO_MESHES = {};

    /** 書き換えの知らせ先（{@code Scene3DWorld}）。 */
    private final Runnable changed;
    /** 置き場のメモリの出所（バイト数 → ヒープの外のバッファ）。 */
    private final IntFunction<ByteBuffer> memory;
    private MeshHandle[][] meshes = NO_MESHES;
    /** 塊がまだどの表にも渡っていないか（渡した塊は写してから書く）。 */
    private boolean[] owned = {};
    private int meshCount;
    private int[] freeIds = new int[8];
    private int freeCount;
    /** 前に変形を解いた後に書き換えた形。 */
    private boolean[] rewritten = {};
    private boolean anyRewritten;
    /** 公開 API の取っ手（番号ごとに 1 つ。捨てると外れるので、番号を使い回しても前の取っ手は生き返らない）。 */
    private Object[] facades = {};

    private final List<GeometryPage> pages = new ArrayList<>();
    /** 今の表（変わったら null）・最後に渡した表・まだ期限の切れていない前の表（古い順）。 */
    private MeshBuffers buffers;
    private MeshBuffers latest;
    private final ArrayList<MeshBuffers> earlier = new ArrayList<>(4);
    private float[] normals = {};

    public GeometryPool() {
        this(() -> { }, ByteBuffer::allocateDirect);
    }

    public GeometryPool(Runnable changed, IntFunction<ByteBuffer> memory) {
        this.changed = changed;
        this.memory = memory;
    }

    /** 形（捨てた・無い番号なら null）。 */
    public MeshHandle meshOrNull(int meshId) {
        return meshId >= 0 && meshId < meshCount ? meshes[meshId >> MeshBuffers.SHIFT][meshId & MeshBuffers.SLOTS - 1] : null;
    }

    /** 頂点と添字の置き場の大きさ（バイト。診断）。 */
    public long reservedBytes() {
        long sum = 0;
        for (GeometryPage p : pages) sum += p.sizeBytes();
        return sum;
    }

    // ------------------------------------------------------------------ 形を変える

    /** 新しい形を足す。 */
    public synchronized MeshHandle register(MeshSource source) {
        source.check();
        int id = freeCount > 0 ? freeIds[freeCount - 1] : meshCount;
        if (id >= rewritten.length) {
            int n = Math.max(MeshBuffers.SLOTS, rewritten.length * 2);
            rewritten = Arrays.copyOf(rewritten, n);
            facades = Arrays.copyOf(facades, n);
        }
        MeshHandle[] chunk = writable(id);
        MeshHandle h = write(id, source);
        chunk[id & MeshBuffers.SLOTS - 1] = h; // ここから先は失敗しない
        if (freeCount > 0) freeCount--;
        else meshCount++;
        return h; // 足しただけでは絵は変わらない（使うノードが知らせる）
    }

    /** 形 {@code meshId} の中身を差し替える（使っている全ての物に効く）。 */
    public synchronized MeshHandle replace(int meshId, MeshSource source) {
        MeshHandle was = known(meshId);
        source.check();
        MeshHandle[] chunk = writable(meshId);
        MeshHandle h = write(meshId, source);
        chunk[meshId & MeshBuffers.SLOTS - 1] = h;
        retire(was);
        rewritten[meshId] = anyRewritten = true;
        changed.run();
        return h;
    }

    /** 形を捨てる（番号は次の形が使う。使っているノードを外すのは {@code Scene3DWorld#disposeGeometry}）。 */
    public synchronized void dispose(int meshId) {
        MeshHandle was = known(meshId);
        writable(meshId)[meshId & MeshBuffers.SLOTS - 1] = null;
        retire(was);
        rewritten[meshId] = false;
        facades[meshId] = null;
        if (freeCount == freeIds.length) freeIds = Arrays.copyOf(freeIds, freeCount * 2);
        freeIds[freeCount++] = meshId;
    }

    public Object facade(int meshId) { return facades[meshId]; }

    public void facade(int meshId, Object facade) { facades[meshId] = facade; }

    private MeshHandle known(int meshId) {
        MeshHandle h = meshOrNull(meshId);
        if (h == null) throw new IllegalArgumentException("no such mesh: " + meshId);
        return h;
    }

    /** 番号 {@code id} の入る塊（まだ無ければ作り、渡した塊なら写す）。今の表は、次に求められたときに作り直す。 */
    private MeshHandle[] writable(int id) {
        int c = id >> MeshBuffers.SHIFT;
        if (c >= meshes.length) {
            meshes = Arrays.copyOf(meshes, c + 1);
            owned = Arrays.copyOf(owned, c + 1);
            meshes[c] = new MeshHandle[MeshBuffers.SLOTS];
            owned[c] = true;
        } else if (!owned[c]) {
            meshes[c] = meshes[c].clone();
            owned[c] = true;
        }
        buffers = null;
        return meshes[c];
    }

    /** {@link #replace} した形があるか・この形がそうか（変形を解く側が、使うノードの箱を直してから {@link #settle} で消す）。 */
    public boolean anyRewritten() { return anyRewritten; }

    public boolean isRewritten(int meshId) { return rewritten[meshId]; }

    public void settle() {
        Arrays.fill(rewritten, false);
        anyRewritten = false;
    }

    // ------------------------------------------------------------------ 表

    /** 今の全ての形の表（変わっていなければ同じ実体）。 */
    public synchronized MeshBuffers buffers() {
        if (buffers == null) {
            MeshBuffers before = latest;
            buffers = new MeshBuffers(meshes.length == 0 ? NO_MESHES : meshes.clone(), pages.toArray(new GeometryPage[0]));
            Arrays.fill(owned, false);
            latest = buffers;
            if (before != null) earlier.add(before);
            for (int i = earlier.size() - 2; i >= 0; i--) { // 1 つ前は、描画の側が今から読むかもしれない。遅い読み手の表は残し、その後の表は片付ける
                MeshBuffers t = earlier.get(i);
                if (!t.expire()) continue;
                earlier.remove(i);
                t.giveBack(i > 0 ? earlier.get(i - 1) : null, this);
            }
        }
        return buffers;
    }

    // ------------------------------------------------------------------ 置き場

    /** 中身を手放す: 最後に渡した表にあれば、その期限が切れてから。どの表にも渡していなければすぐ。 */
    private void retire(MeshHandle h) {
        if (h.isEmpty()) return;
        MeshBuffers last = latest;
        if (last != null && last.mesh(h.meshId()) == h) last.retire(h);
        else free(h);
    }

    void free(MeshHandle h) {
        free(h.vertices(), h.firstVertex(), h.vertexCount());
        free(h.indices(), h.firstIndex(), h.indexCount());
        if (h.skin() != null) free(h.skin().page(), h.skin().first(), h.vertexCount());
    }

    private void free(GeometryPage page, int at, int count) {
        page.ranges.give(at, count);
        if (page.ranges.used() > 0) return;
        long live = 0, all = 0;
        for (GeometryPage p : pages) {
            if (p.stride() != page.stride()) continue;
            live += p.ranges.used();
            all += p.ranges.capacity();
        }
        // 書き換えが行き来する分（今の中身の 4 倍）を残しても余る、空のページを捨てる。前に空になったときは中身が多くて残したページも、ここで見直す
        for (int i = pages.size() - 1; i >= 0; i--) {
            GeometryPage p = pages.get(i);
            if (p.stride() != page.stride() || p.ranges.used() > 0 || all - p.ranges.capacity() < 4 * live) continue;
            all -= p.ranges.capacity();
            pages.remove(i);
        }
    }

    /** 数 {@code n} の区間のあるページ（無ければ作る）。取った始まりは {@link #taken}。 */
    private GeometryPage take(int stride, int n) {
        long all = 0;
        for (int i = 0; i < pages.size(); i++) {
            GeometryPage p = pages.get(i);
            if (p.stride() != stride) continue;
            taken = p.ranges.take(n);
            if (taken >= 0) return p;
            all += p.ranges.capacity();
        }
        int unit = stride == INDEX_STRIDE_BYTES ? 2 : 1;
        int size = (int) Math.min((long) FULL_PAGE * unit, Math.max((long) FIRST_PAGE * unit, all));
        GeometryPage made = new GeometryPage(stride, Math.max(size, FreeRanges.rounded(n)), memory);
        pages.add(made);
        taken = made.ranges.take(n);
        return made;
    }

    private int taken;

    /** 形 {@code s} を置き場へ書く。途中で失敗したら、取った区間を返してから投げる。 */
    private MeshHandle write(int id, MeshSource s) {
        int n = s.vertexCount(), m = s.indexCount();
        if (n == 0 || m == 0) return MeshHandle.empty(id);
        GeometryPage vp = take(VERTEX_STRIDE_BYTES, n), ip = null, sp = null;
        int firstVertex = taken, firstIndex = 0, firstSkin = 0;
        try {
            ip = take(INDEX_STRIDE_BYTES, m);
            firstIndex = taken;
            if (s.joint() != null) {
                sp = take(SkinRange.STRIDE_BYTES, n);
                firstSkin = taken;
            }
            return write(id, s, vp, firstVertex, ip, firstIndex, sp, firstSkin);
        } catch (Throwable e) {
            free(vp, firstVertex, n);
            if (ip != null) free(ip, firstIndex, m);
            if (sp != null) free(sp, firstSkin, n);
            throw e;
        }
    }

    private MeshHandle write(int id, MeshSource s, GeometryPage vp, int firstVertex, GeometryPage ip, int firstIndex, GeometryPage sp, int firstSkin) {
        int n = s.vertexCount(), m = s.indexCount();
        float[] normal = s.normal();
        if (normal == null) {
            if (normals.length < n * 3) normals = new float[Math.max(n * 3, normals.length * 2)];
            s.normalsInto(normal = normals);
        }
        float[] p = s.position(), uv = s.uv(), color = s.color(), light = s.light();
        int channels = s.colorSize();
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = Float.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        float nx = 0f, ny = 0f, nz = 0f;
        int packed = PackedNormal.pack(nx, ny, nz);
        ByteBuffer out = vp.data();
        for (int i = 0, o = firstVertex * VERTEX_STRIDE_BYTES, k = 0; i < n; i++, o += VERTEX_STRIDE_BYTES, k += 3) {
            float x = p[k], y = p[k + 1], z = p[k + 2];
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
            z1 = Math.max(z1, z);
            out.putFloat(o, x).putFloat(o + 4, y).putFloat(o + 8, z);
            float a = normal[k], b = normal[k + 1], c = normal[k + 2];
            if (a != nx || b != ny || c != nz) packed = PackedNormal.pack(nx = a, ny = b, nz = c); // 面の頂点は、同じ向きが続く
            PackedNormal.write(packed, out, o + MeshHandle.NORMAL_AT);
            out.putFloat(o + MeshHandle.UV_AT, uv == null ? 0f : uv[i * 2]).putFloat(o + MeshHandle.UV_AT + 4, uv == null ? 0f : uv[i * 2 + 1]);
            if (color == null) {
                out.putInt(o + MeshHandle.COLOR_AT, -1);
            } else {
                int at = i * channels;
                out.put(o + MeshHandle.COLOR_AT, unit(color[at])).put(o + MeshHandle.COLOR_AT + 1, unit(color[at + 1])).put(o + MeshHandle.COLOR_AT + 2, unit(color[at + 2]));
                out.put(o + MeshHandle.COLOR_AT + 3, channels == 4 ? unit(color[at + 3]) : (byte) 255);
            }
            out.put(o + MeshHandle.LIGHT_AT, light == null ? (byte) 255 : unit(light[i * 2])).put(o + MeshHandle.LIGHT_AT + 1, light == null ? 0 : unit(light[i * 2 + 1]));
        }
        ByteBuffer to = ip.data();
        for (int i = 0, o = firstIndex * INDEX_STRIDE_BYTES; i < m; i++, o += INDEX_STRIDE_BYTES) to.putInt(o, s.at(i));
        return new MeshHandle(id, vp, firstVertex, n, ip, firstIndex, m, x0, y0, z0, x1, y1, z1, sp == null ? null : skin(s, sp, firstSkin));
    }

    /** 骨の番号と、合計が 65535 になるようにそろえた重みを書き、骨ごとの動かす前の箱を求める。 */
    private static SkinRange skin(MeshSource s, GeometryPage page, int first) {
        int n = s.vertexCount(), joints = 1;
        for (int i = 0; i < n * 4; i++) if (s.weight()[i] > 0f) joints = Math.max(joints, (int) s.joint()[i] + 1);
        float[] boxes = new float[joints * 6];
        for (int j = 0; j < joints; j++) {
            Arrays.fill(boxes, j * 6, j * 6 + 3, Float.POSITIVE_INFINITY);
            Arrays.fill(boxes, j * 6 + 3, j * 6 + 6, Float.NEGATIVE_INFINITY);
        }
        ByteBuffer out = page.data();
        for (int v = 0, o = first * SkinRange.STRIDE_BYTES; v < n; v++, o += SkinRange.STRIDE_BYTES) {
            float sum = 0f;
            int heaviest = 0;
            for (int k = 0; k < 4; k++) {
                sum += s.weight()[v * 4 + k];
                if (s.weight()[v * 4 + k] > s.weight()[v * 4 + heaviest]) heaviest = k;
            }
            int rest = 65535;
            for (int k = 0; k < 4; k++) {
                int w = sum > 0f ? (int) (s.weight()[v * 4 + k] / sum * 65535f) : 0;
                if (k != heaviest) rest -= w;
            }
            for (int k = 0; k < 4; k++) {
                int w = k == heaviest ? rest : sum > 0f ? (int) (s.weight()[v * 4 + k] / sum * 65535f) : 0;
                int j = w == 0 || sum == 0f ? 0 : (int) s.joint()[v * 4 + k];
                out.putShort(o + k * 2, (short) j).putShort(o + 8 + k * 2, (short) w);
                if (w == 0) continue;
                for (int a = 0; a < 3; a++) {
                    float p = s.position()[v * 3 + a];
                    boxes[j * 6 + a] = Math.min(boxes[j * 6 + a], p);
                    boxes[j * 6 + 3 + a] = Math.max(boxes[j * 6 + 3 + a], p);
                }
            }
        }
        return new SkinRange(page, first, joints, boxes);
    }

    private static byte unit(float v) { return (byte) (int) (Math.min(1f, Math.max(0f, v)) * 255f + 0.5); }

    // ------------------------------------------------------------------ 作り付けの形

    public MeshHandle createCube(float size) { return createBox(size, size, size); }

    public MeshHandle createBox(float width, float height, float depth) { return register(MeshShapes.box(width, height, depth)); }

    public MeshHandle createPlane(float width, float depth) { return register(MeshShapes.plane(width, depth)); }

    public MeshHandle createSphere(float radius, int rings, int sectors) { return register(MeshShapes.sphere(radius, rings, sectors)); }
}
