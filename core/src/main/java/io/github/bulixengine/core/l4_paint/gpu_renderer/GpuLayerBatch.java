package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend.Entry;

/**
 * 重ならない兄弟の不透明度の層を 1 枚の描く先にまとめる（BX-322 ⑦）。GPU の不透明度の層の費用は面積でなく層の数に比例する（層ごとに消す・描く・
 * 重ねるパスを替える）ので、同じ親の上で続けて開く効果の無いグループ（不透明度だけ）は、前に閉じた兄弟の層のテクスチャへそのまま描き、親へは
 * まとめて 1 つのパスで重ねる（兄弟ごとの矩形を、その不透明度で）。
 *
 * <p><b>形</b>: 効果の無いグループが閉じると、その層を親へ重ねずに「まとめ」の初めの 1 枚にする（{@link #close}）。親の上で次に開く効果の無い
 * グループは、間に親へ何も描いていなければ同じテクスチャへ描く（{@link #join}）。親へ描く・層の積み方を変える・読み戻す前に、まとめを親へ
 * 重ねる（{@link #settle}・{@link #yieldTo}）。フレームの外へは何も持ち越さない（{@link #reset}）。</p>
 *
 * <p><b>描く命令もまとめる</b>: 加わった層を閉じるとき、溜めた図形を吐かずに流れに残す（{@link #owes}。描く先が同じなので、兄弟の図形は
 * 1 つの描く命令になる）。残した図形は、まとめを親へ重ねる前（{@link #settle}。親へ描く前の {@code GpuRenderBackend#ensurePass} と、親へ
 * 図形を足す前の {@code GpuCanvas#beforeShape} が呼ぶ）に、まとめのテクスチャへ吐く（{@link #drainOwed}）。GPU の時計は層ごとの描く命令に
 * 比例していた（BX-322 ⑦ の計測）。</p>
 *
 * <p><b>重ならないこと</b>: 兄弟の画素が 1 枚に混ざらないよう、加わった層の描いた範囲（{@link Entry#bounds}。描く前に足す）の外接矩形が、前の
 * 兄弟の矩形と交わる図形が来たら、前の兄弟を親へ重ね、加わった層を新しいテクスチャへ移して続ける（{@link #reserve}）。加わった層の上に別の層・
 * 描く先を開くとき（入れ子のグループは描いた後に範囲を足す）も同じに移す。</p>
 */
final class GpuLayerBatch {
    /** 1 つのまとめに入れる層の数の上限（重なりを確かめる費用を抑える）。 */
    static final int MAX_MEMBERS = 64;

    private final GpuRenderBackend gpu;
    /** まとめた層のテクスチャ（無ければ null）。 */
    private GpuTexture tex;
    /** 親の深さ（まとめた層は {@code depth + 1} の深さで開く）と、層の鋏（親の鋏から決まり、親が開いている間は変わらない）。 */
    private int depth = -1;
    private int[] scissor;
    /** 閉じた兄弟の矩形 {@code {x0, y0, x1, y1}…}（デバイス画素）と不透明度。 */
    private final int[] regions = new int[MAX_MEMBERS * 4];
    private final float[] opacities = new float[MAX_MEMBERS];
    private int n;
    /** 閉じた兄弟の図形を流れに残している（吐く先はまとめのテクスチャ。{@link #drainOwed}）。 */
    private boolean owes;

    GpuLayerBatch(GpuRenderBackend gpu) { this.gpu = gpu; }

    /** フレームの初め（前のフレームの途中で終わったまとめを持ち越さない。テクスチャは作業用の層の置き場が取り戻す）。 */
    void reset() {
        tex = null;
        depth = -1;
        scissor = null;
        n = 0;
        owes = false;
    }

    /** まとめられる層か（不透明度だけ。フィルター・マスク・混合・切り抜きの無いグループ）。 */
    static boolean simple(java.util.List<?> filters, boolean masked, BlendMode blend, Object extras) {
        return (filters == null || filters.isEmpty()) && !masked && (blend == null || blend == BlendMode.NORMAL) && extras == null;
    }

    /**
     * 親の上で、間に何も描かずに開く効果の無いグループを、まとめのテクスチャへ描く層にする（加われなければ false）。流れに残る図形は閉じた兄弟の
     * もの（{@link #owes}）だけでなければならない（親の図形を足す前にまとめを重ねるので、残るのは兄弟のものだけ）。
     */
    boolean join(float opacity, double[] map) {
        if (tex == null || gpu.layerStack.size() != depth || n >= MAX_MEMBERS || !gpu.boundedLayers
                || (gpu.rects != null && gpu.rects.pending() > 0 && !owes) || gpu.cpuHasPixels()) return false;
        owes = false; // 残した図形は、開いた層の描く先（同じテクスチャ）へ吐かれる
        Entry e = gpu.obtainEntry();
        e.layer = tex;
        e.cleared = true; // 初めの 1 枚が鋏の中を消した
        e.scissor = scissor;
        e.vw = gpu.viewW;
        e.vh = gpu.viewH;
        e.opacity = opacity;
        e.map = map;
        e.batched = true;
        gpu.layerStack.add(e);
        return true;
    }

    /**
     * 一番上の層を閉じる（溜めた図形は吐いた後）。まとめに加わった層と、まとめの初めの 1 枚になれる層は親へ重ねずに残して true。それ以外は、
     * その層の上のまとめを先に重ねて false（呼び手がふつうに閉じる）。
     */
    boolean close() {
        Entry top = gpu.layerStack.get(gpu.layerStack.size() - 1);
        if (top.batched) {
            gpu.layerStack.remove(gpu.layerStack.size() - 1);
            owes = gpu.rects != null && gpu.rects.pending() > 0; // 吐かずに残した（CPU の画素があれば呼び手が先に吐いた）
            record(top);
            gpu.releaseEntry(top);
            if (n >= MAX_MEMBERS) settle();
            return true;
        }
        yieldTo();
        if (tex != null || !gpu.boundedLayers || top.unbounded || top.surface != null || top.isMask || top.mask != null
                || !simple(top.filters, top.masked, top.blend, top.extras) || region(top.bounds) == null) return false;
        gpu.layerStack.remove(gpu.layerStack.size() - 1);
        tex = top.layer;
        depth = gpu.layerStack.size();
        scissor = top.scissor;
        record(top);
        gpu.releaseEntry(top);
        return true;
    }

    private void record(Entry e) {
        int[] r = region(e.bounds);
        if (r == null) return;
        System.arraycopy(r, 0, regions, n * 4, 4);
        opacities[n++] = e.opacity;
    }

    /** 層の描いた範囲を、重ねる矩形（画面に収めた外側の整数の画素。{@code GpuEffects#endGroup} と同じ）にする。 */
    private int[] region(float[] b) {
        int x0 = Math.max(0, (int) Math.floor(b[0])), y0 = Math.max(0, (int) Math.floor(b[1]));
        int x1 = Math.min(gpu.viewW, (int) Math.ceil(b[2])), y1 = Math.min(gpu.viewH, (int) Math.ceil(b[3]));
        return x1 > x0 && y1 > y0 ? new int[]{x0, y0, x1, y1} : null;
    }

    /** 親の上で何も開いていない（閉じた兄弟だけがある）まとめを親へ重ねる（親へ描く前）。 */
    void settleIdle() {
        if (tex != null && gpu.layerStack.size() == depth) settle();
    }

    /**
     * 層の積み方を変える・今の描く先を読む前に呼ぶ: 親の上のまとめは親へ重ね、加わった層が一番上なら前の兄弟を重ねて層を自分のテクスチャへ移す
     * （上に開く層・描く先は、描いた後に範囲を足すか、範囲の外の画素を読むので）。
     */
    void yieldTo() {
        if (tex == null) return;
        if (gpu.layerStack.size() == depth) settle();
        else if (gpu.layerStack.get(gpu.layerStack.size() - 1).batched) isolate(gpu.layerStack.get(gpu.layerStack.size() - 1));
    }

    /** 加わった層 {@code e} がこれから {@code x0..y1} を描く（{@link Entry#bounds} を広げる前）。前の兄弟の矩形と交われば層を移す。 */
    void reserve(Entry e, float x0, float y0, float x1, float y1) {
        float[] b = e.bounds;
        if (x0 >= b[0] && y0 >= b[1] && x1 <= b[2] && y1 <= b[3]) return; // 外接矩形が広がらない
        int ix0 = (int) Math.floor(Math.min(x0, b[0])), iy0 = (int) Math.floor(Math.min(y0, b[1]));
        int ix1 = (int) Math.ceil(Math.max(x1, b[2])), iy1 = (int) Math.ceil(Math.max(y1, b[3]));
        for (int i = 0; i < n; i++) {
            int o = i * 4;
            if (ix0 < regions[o + 2] && regions[o] < ix1 && iy0 < regions[o + 3] && regions[o + 1] < iy1) {
                isolate(e);
                return;
            }
        }
    }

    /** 閉じた兄弟の残した図形を、まとめのテクスチャへ吐く（重ねる前）。描く先を一時の記録で積み、流れをいつもの口で吐く。 */
    private void drainOwed() {
        if (!owes) return;
        owes = false;
        Entry carrier = gpu.obtainEntry();
        carrier.layer = tex;
        carrier.cleared = true;
        carrier.scissor = scissor;
        carrier.vw = gpu.viewW;
        carrier.vh = gpu.viewH;
        gpu.layerStack.add(carrier);
        try {
            gpu.canvas().drain();
        } finally {
            gpu.layerStack.remove(gpu.layerStack.size() - 1);
            gpu.releaseEntry(carrier);
        }
    }

    /** まとめを親（一番上）へ 1 つのパスで重ね、テクスチャを作業用の層の置き場へ返す。 */
    void settle() {
        if (tex == null) return;
        drainOwed();
        Entry parent = gpu.layerStack.isEmpty() ? null : gpu.layerStack.get(gpu.layerStack.size() - 1);
        composite(parent);
        gpu.releaseLayer(tex);
        reset();
    }

    /** 前の兄弟を親へ重ね、一番上の加わった層 {@code e} を、描いた画素ごと新しいテクスチャへ移す（ふつうの層にする。まとめは終わる）。 */
    private void isolate(Entry e) {
        // 溜めた e の図形をまとめのテクスチャへ吐く（前の兄弟と交わらないことは足したときに確かめた）。CPU の画素は後で今の描く先（移した先）へ
        // 重ねる（ここは CPU の画素を重ねる途中からも呼ばれる）
        gpu.canvas().drain();
        int size = gpu.layerStack.size();
        composite(size >= 2 ? gpu.layerStack.get(size - 2) : null);
        GpuTexture own = gpu.acquireLayer();
        if (own == null) throw new IllegalStateException("まとめた層を移す作業用の層をデバイスが作れない"); // 描いた画素を捨てられない
        gpu.endPass();
        gpu.activeFrame.beginPass(own, LoadOp.CLEAR, 0, e.scissor).end();
        int[] r = region(e.bounds);
        if (r != null) gpu.activeFrame.copy(tex, own, new int[]{r[0], r[1], r[2] - r[0], r[3] - r[1]});
        gpu.releaseLayer(tex);
        e.layer = own;
        e.batched = false;
        reset();
    }

    /** 閉じた兄弟を親 {@code parent}（null は主の描画先）へ重ね、親の描いた範囲を広げる。 */
    private void composite(Entry parent) {
        gpu.endPass();
        if (parent != null) gpu.ensureCleared(parent);
        gpu.fx.compositeBatch(parent == null ? gpu.colorTarget() : parent.layer, tex, regions, opacities, n);
        if (parent == null) return;
        float[] b = parent.bounds;
        for (int i = 0; i < n; i++) {
            int o = i * 4;
            b[0] = Math.min(b[0], regions[o]);
            b[1] = Math.min(b[1], regions[o + 1]);
            b[2] = Math.max(b[2], regions[o + 2]);
            b[3] = Math.max(b[3], regions[o + 3]);
        }
    }
}
