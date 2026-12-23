package io.github.bulixengine.core.scene3d;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/**
 * 登録済みの全ての形の、ある時点の表（{@link GeometryPool#buffers()}。形を足す・書き換える・捨てると別の実体になる）。形は 64 個ずつの塊で持ち、
 * 変わらなかった塊は前の表と同じ実体を指す。
 *
 * <p><b>中身の読み方</b>: 頂点の置き場所は、書き換えた形の古い区間から使い回す（書き換えのたびに確保しない）。描画の側が読んでいる間に
 * 論理の側が上書きしないよう、読み手は {@link #pin} した表だけを読み、終わったら {@link #unpin} する。2 つ以上前の表は、誰も読んでいなければ
 * 期限が切れ、その区間は次の書き換えに使われる。切れた表を {@link #pin} すると最新の表が返る（古いフレームを後から描くと、その後に書き換えた形は
 * 新しい中身で描く。動画と同じ）。</p>
 */
public final class MeshBuffers {
    static final int SHIFT = 6, SLOTS = 1 << SHIFT;
    private static final int EXPIRED = -1;
    private static final VarHandle READERS;

    static {
        try {
            READERS = MethodHandles.lookup().findVarHandle(MeshBuffers.class, "readers", int.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private final GeometryPool pool;
    private final MeshHandle[][] meshes;
    private final GeometryPage[] pages;
    /** 読んでいる数。期限が切れたら {@link #EXPIRED}。 */
    @SuppressWarnings("unused")
    private volatile int readers;
    /** この表にあって次の表に無い中身（この表の期限が切れたら、置き場所を返す）。論理の側だけが読み書きする。 */
    private MeshHandle[] retired = {};
    private int retiredCount;

    MeshBuffers(GeometryPool pool, MeshHandle[][] meshes, GeometryPage[] pages) {
        this.pool = pool;
        this.meshes = meshes;
        this.pages = pages;
    }

    /** 形（無ければ null）。 */
    public MeshHandle mesh(int meshId) {
        int c = meshId >> SHIFT;
        return meshId >= 0 && c < meshes.length ? meshes[c][meshId & SLOTS - 1] : null;
    }

    /** {@code from} 以上で最も小さい、{@code before}（null なら空の表）と中身の実体が違う三角形のある形の番号（無ければ -1）。 */
    public int nextChanged(MeshBuffers before, int from) {
        for (int c = from >> SHIFT; c < meshes.length; c++) {
            MeshHandle[] now = meshes[c], was = before != null && c < before.meshes.length ? before.meshes[c] : null;
            if (now == was) continue;
            for (int k = c == from >> SHIFT ? from & SLOTS - 1 : 0; k < SLOTS; k++) {
                if (now[k] != null && !now[k].isEmpty() && (was == null || was[k] != now[k])) return (c << SHIFT) + k;
            }
        }
        return -1;
    }

    /** この表の形が置いてあるページか。 */
    public boolean uses(GeometryPage page) {
        for (GeometryPage p : pages) if (p == page) return true;
        return false;
    }

    /** 中身を読み始める: 読んでよい表（この表。期限が切れていれば最新の表）を返す。読み終えたら、返った表を {@link #unpin} する。 */
    public MeshBuffers pin() {
        MeshBuffers t = this;
        while (true) {
            int n = t.readers;
            if (n == EXPIRED) t = pool.latest();
            else if (READERS.compareAndSet(t, n, n + 1)) return t;
        }
    }

    public void unpin() { READERS.getAndAdd(this, -1); }

    /** 誰も読んでいなければ期限を切る（以後 {@link #pin} できない）。 */
    boolean expire() { return READERS.compareAndSet(this, 0, EXPIRED); }

    void retire(MeshHandle h) {
        if (retiredCount == retired.length) retired = Arrays.copyOf(retired, Math.max(4, retiredCount * 2));
        retired[retiredCount++] = h;
    }

    int retiredCount() { return retiredCount; }

    MeshHandle retired(int i) { return retired[i]; }
}
