package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.util.ArrayList;
import java.util.function.Consumer;

/**
 * GPU の描画器の作業用の層（グループ・マスク・フィルターの途中・背景の写し・まとめた兄弟）の置き場（M9-2H。計画書 §1.3 決定 DI）。
 * 作成・再利用・予算・回収をここだけが決める。形式と用途は 1 つ（双一次で読める RGBA8 の描画先）なので、候補は物理寸法で絞る。
 *
 * <p><b>物理寸法と使う範囲</b>: 層は今の描く先と同じ大きさ（使う範囲）で使うが、確保は使う範囲を {@link #grain} の倍数へ切り上げた物理寸法
 * で行う（主の描画先と同じ大きさなら切り上げない: 主の描画先の大きさは窓を変えるまで変わらない）。大きさが少しずつ変わる層（幅を動かす
 * 保つ層の中のフィルターなど）は同じ物理寸法の層を使い回す。使う範囲は {@link GpuTexture#use} で層に持たせ、読む側（{@code GpuEffects}）は
 * 物理寸法で割った座標で引き、範囲の外の余白を引かない。同じ使う範囲の層は物理寸法も同じなので、1 つの効果が読む層は同じ寸法になる。</p>
 *
 * <p><b>状態</b>: 使用中（借りた）・空き（このフレームでもすぐ使い回せる。命令は 1 本の列に並ぶので、前に描いた命令の後に読み書きされる）・
 * 完了待ち（閉じたが、GPU がまだ使っているかもしれない。デバイスは使い終えるまで実体を残すので、{@link GpuDevice#framesInFlight} のフレームを
 * 進めるまで予算に数える）の 3 つ。フレームの初めに、返し忘れた使用中の層を空きへ戻し（{@link #reclaimed} に数える）、完了待ちの済んだ分を
 * 会計から外し、{@link #IDLE_FRAMES} のフレームの間使わなかった空きの層を閉じる。回収は空きの古いものから行い、同期待ちはしない。</p>
 *
 * <p><b>予算</b>: 生きている層（使用中＋空き）と完了待ちの物理寸法のバイトの和が {@link #budget} を超えないようにする。効果のグループは開く前に
 * 必要な枚数を {@link #affords} で確かめ、足りなければ CPU の層で描かせる（途中で足りなくなって効果を描けない事態を作らない）。開いた後の
 * 途中の層は {@link #acquire} が必ず渡し、予算を超えたら {@link #overBudget} に数えて、空きの古い層を閉じて次のフレームから戻す。
 * デバイスが作れなかった層は null（{@link #failed} に数える）で、借りた側は取得済みの層を返す。</p>
 *
 * <p>描画スレッドだけが触る。フレームを跨いで持つのはテクスチャ（資源）と会計だけで、層の中身は持ち越さない（借りた側が消すか全部を書く）。</p>
 */
final class GpuWorkLayers {
    /** 既定の予算（作業用の層の物理寸法の RGBA8 のバイト）。面の予算が狭ければ毎フレームそれに合わせて縮める（{@code GpuResources}。M9-2J）。 */
    static final long DEFAULT_BUDGET = 512L << 20;
    /**
     * 物理寸法の刻み（画素）。幅 120〜151px・高さ 110px のぼかしを保つ層に置いて 1px ずつ広げる系列（§4.5。{@code GpuWorkLayersTest}）で
     * 作った層の数とピークのバイトを比べた（2026-12-13）: 刻み 1（使う範囲どおり）96 枚・2,385,600 B、16 は 9 枚・635,904 B、32 は 6 枚・
     * 675,840 B、64 は 3 枚・442,368 B、128 は 3 枚・786,432 B。64 が両方で最小。大きな描く先では 64 の余白は 1 割未満。
     */
    static final int DEFAULT_GRAIN = 64;
    /** 空きの層を閉じるまでのフレームの数（使わないフレームがこれだけ続いたら閉じる）。 */
    static final int IDLE_FRAMES = 8;

    private final GpuDevice device;
    private final OwnedTextures textures;
    /** 作った層を描く前に消す（中身の決まらない確保の後の 1 回だけ）。 */
    private final Consumer<GpuTexture> clearNew;
    private long budget = DEFAULT_BUDGET;
    private int grain = DEFAULT_GRAIN;
    /** 描いたフレームの番号（{@link #beginFrame} で進む）。 */
    private long frame;

    /** 生きている層（使用中と空き）。数は少ない（効果の入れ子の深さと寸法の種類の積）ので線形に探す。 */
    private final ArrayList<Slot> slots = new ArrayList<>();
    /** 完了待ちの層の、会計から外すフレームとバイト。 */
    private final ArrayList<long[]> retiring = new ArrayList<>();
    private long liveBytes, retiringBytes;
    private long created, evicted, refused, overBudget, reclaimed, failed;

    private static final class Slot {
        final GpuTexture tex;
        final long bytes;
        boolean inUse;
        long lastUse;

        Slot(GpuTexture tex) {
            this.tex = tex;
            this.bytes = 4L * tex.width() * tex.height();
        }
    }

    GpuWorkLayers(GpuDevice device, Consumer<GpuTexture> clearNew) {
        this.device = device;
        this.textures = new OwnedTextures(device);
        this.clearNew = clearNew;
    }

    void budget(long bytes) { budget = Math.max(0, bytes); }

    /** 予算の空きのバイト（予算 − 生きている層 − 完了待ち。負なら 0。保つ層の置き場が資源の復旧を見る。M9-2E）。 */
    long headroom() { return Math.max(0L, budget - liveBytes - retiringBytes); }

    void grain(int px) { grain = Math.max(1, px); }

    /**
     * 使う範囲の 1 辺 {@code used} の物理寸法（{@code exact}: 主の描画先と同じ寸法の層なので切り上げない）。刻みで切り上げ、テクスチャの
     * 上限で抑える（使う範囲より小さくはしない）。
     */
    private int side(int used, boolean exact) {
        if (exact) return used;
        long up = ((long) used + grain - 1) / grain * grain;
        return (int) Math.max(used, Math.min(Math.max(1, device.caps().maxTextureSize()), up));
    }

    /**
     * 使う範囲 {@code uw}×{@code uh} の層を {@code n} 枚借りられるか（同じ物理寸法の空きを先に数え、足りない分の新しい確保が予算に収まるか）。
     * 収まらなければ空きの古い層を閉じて（次のフレームから予算が戻る）false。
     */
    boolean affords(int uw, int uh, int mainW, int mainH, int n) {
        boolean exact = uw == mainW && uh == mainH;
        int pw = side(uw, exact), ph = side(uh, exact);
        int free = 0;
        for (Slot s : slots) if (!s.inUse && fits(s, pw, ph)) free++;
        long need = Math.max(0, n - free) * 4L * pw * ph;
        if (need == 0 || liveBytes + retiringBytes + need <= budget) return true;
        refused++;
        reclaim(need, pw, ph);
        return false;
    }

    /**
     * 使う範囲 {@code uw}×{@code uh} の層を借りる（空きの中で同じ物理寸法の、最後に使ったもの。無ければ作る）。デバイスが作れなければ null。
     * 予算は {@link #affords} で先に確かめる。ここで超えたら数えて、空きの古い層を閉じる。
     */
    GpuTexture acquire(int uw, int uh, int mainW, int mainH) {
        boolean exact = uw == mainW && uh == mainH;
        int pw = side(uw, exact), ph = side(uh, exact);
        Slot best = null;
        for (Slot s : slots) if (!s.inUse && fits(s, pw, ph) && (best == null || s.lastUse > best.lastUse)) best = s;
        if (best == null) {
            long bytes = 4L * pw * ph;
            if (liveBytes + retiringBytes + bytes > budget) {
                overBudget++;
                reclaim(bytes, pw, ph);
            }
            GpuTexture t;
            try {
                t = textures.create(TextureDesc.rgba8Linear(pw, ph, true));
            } catch (RuntimeException e) {
                failed++;
                return null;
            }
            best = new Slot(t);
            slots.add(best);
            liveBytes += best.bytes;
            created++;
            clearNew.accept(t);
        }
        best.inUse = true;
        best.lastUse = frame;
        best.tex.use(uw, uh);
        return best.tex;
    }

    private static boolean fits(Slot s, int pw, int ph) {
        return s.tex.width() == pw && s.tex.height() == ph;
    }

    /** 借りた層を返す（このフレームの後の命令がすぐ使い回せる）。借りていない層・二重に返した層は誤り。 */
    void release(GpuTexture t) {
        for (Slot s : slots) {
            if (s.tex != t) continue;
            if (!s.inUse) throw new IllegalStateException("作業用の層を二重に返した");
            s.inUse = false;
            s.lastUse = frame;
            return;
        }
        throw new IllegalStateException("作業用の層の置き場の外のテクスチャを返した");
    }

    /**
     * フレームの初め（描く前）: 返し忘れた使用中の層を空きへ戻し、完了待ちの済んだ分を会計から外し、{@link #IDLE_FRAMES} のフレームの間
     * 使わなかった空きの層と、予算を超えた分の空きの古い層を閉じる。
     */
    void beginFrame() {
        frame++;
        for (Slot s : slots) {
            if (!s.inUse) continue;
            s.inUse = false;
            reclaimed++;
        }
        for (int i = retiring.size() - 1; i >= 0; i--) {
            long[] r = retiring.get(i);
            if (frame < r[0]) continue;
            retiringBytes -= r[1];
            retiring.remove(i);
        }
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot s = slots.get(i);
            if (frame - s.lastUse >= IDLE_FRAMES) evict(i);
        }
        fit();
    }

    /** 予算を超えた分の空きの古い層を閉じる（使用中の層は閉じない）。閉じたバイトを返す。 */
    long fit() {
        long freed = 0;
        while (liveBytes > budget) {
            int oldest = oldestFree(0, 0);
            if (oldest < 0) break;
            freed += slots.get(oldest).bytes;
            evict(oldest);
        }
        return freed;
    }

    /** 空きの層を全て閉じる（低メモリの知らせ。M9-2J。使用中の層は閉じない）。閉じたバイトを返す。 */
    long evictFree() {
        long freed = 0;
        for (int i = slots.size() - 1; i >= 0; i--) {
            if (slots.get(i).inUse) continue;
            freed += slots.get(i).bytes;
            evict(i);
        }
        return freed;
    }

    /** 生きている層（使用中と空き）のバイトと、作った層の数（資源の勘定。M9-2J）。 */
    long liveBytes() { return liveBytes; }

    long created() { return created; }

    /** 空きの古い層から、{@code bytes} 分まで閉じる（物理寸法 {@code keepW}×{@code keepH} の層は今使うので残す）。 */
    private void reclaim(long bytes, int keepW, int keepH) {
        long freed = 0;
        while (freed < bytes) {
            int i = oldestFree(keepW, keepH);
            if (i < 0) return;
            freed += slots.get(i).bytes;
            evict(i);
        }
    }

    /** 空きの層のうち最後に使ったのが一番古いもの（物理寸法 {@code keepW}×{@code keepH} は除く。0×0 は除かない）。無ければ -1。 */
    private int oldestFree(int keepW, int keepH) {
        int best = -1;
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            if (s.inUse || fits(s, keepW, keepH)) continue;
            if (best < 0 || s.lastUse < slots.get(best).lastUse) best = i;
        }
        return best;
    }

    /** 空きの層 {@code i} を閉じ、GPU が使い終えるまで完了待ちとして数える。 */
    private void evict(int i) {
        Slot s = slots.remove(i);
        retire(s);
        textures.release(s.tex);
    }

    private void retire(Slot s) {
        liveBytes -= s.bytes;
        retiringBytes += s.bytes;
        retiring.add(new long[]{s.lastUse + device.framesInFlight() + 1L, s.bytes});
        evicted++;
    }

    /** 全ての層を閉じる（描く先の大きさが変わった・フレームを描き終えられなかった。完了待ちとして数える）。フレームの外で呼ぶ。 */
    void releaseAll() {
        for (int i = slots.size() - 1; i >= 0; i--) retire(slots.get(i));
        slots.clear();
        textures.releaseAll();
    }

    /** 全ての層を閉じ、会計を空にする（描画器を閉じる。デバイスも閉じるので完了待ちは残らない）。 */
    void close() {
        slots.clear();
        retiring.clear();
        liveBytes = retiringBytes = 0;
        textures.close();
    }

    /**
     * 会計と数（試験と監査）: {@code {生きている層の数, そのバイト, 使用中の数, 完了待ちの数, そのバイト, 作った数, 閉じた数, 予算で断った数,
     * 予算を超えて渡した数, 返し忘れを戻した数, 作れなかった数}}。バイトは物理寸法の RGBA8 換算（ドライバの実使用量は含まない）。
     */
    long[] stats() {
        int inUse = 0;
        for (Slot s : slots) if (s.inUse) inUse++;
        return new long[]{slots.size(), liveBytes, inUse, retiring.size(), retiringBytes, created, evicted, refused, overBudget, reclaimed, failed};
    }
}
