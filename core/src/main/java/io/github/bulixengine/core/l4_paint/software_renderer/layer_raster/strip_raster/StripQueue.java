package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.Rows;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Scratch;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 画素を書く命令 {@link Op} を溜め、横幅いっぱいの帯（{@link #ROWS} 行）ごとに（並列に）命令の順で実行する。
 *
 * <p>以前は 64×64 のタイルごとだった。行を横に切ると、行ごとに 1 度で済む支度（区間を解く・敷き詰めを畳む・勾配の範囲を切る）を切れ端の数だけ
 * 繰り返し、1 スレッドで通しに描くより 2 割多く計算していた。帯は先着で取る。初めに割り振ると、1 本が遅れたときに全員が待つ（BX-401）。</p>
 *
 * <p>描画先を読む・切り替える処理、フレームの終わりの前には必ず {@link #flush} を呼ぶこと。呼び出しは 1 スレッド（実行だけが内部で並列）。</p>
 */
public final class StripQueue {
    /** 帯の高さ（画素）。 */
    static final int ROWS = 16;

    private final ArrayList<Op> pending = new ArrayList<>();
    private final Scratch scratch = new Scratch();
    /** 並列に描くときの、並列の数（{@link Rows#lanes}）ごとの作業表（帯ごとに作らない。BX-302 ④）。 */
    private Scratch[] laneScratch = new Scratch[0];
    /** 帯ごとの命令の表（使い回す）。 */
    private int[] start = new int[0], fill = new int[0], list = new int[0];
    private final AtomicInteger nextStrip = new AtomicInteger();
    private final Consumer<Op> recycle;
    private final boolean strips;
    private final RasterProbe probe;
    /** 描きかけのフレームをやめるか（やめないなら null。BX-407C）。 */
    private BooleanSupplier giveUp;

    /**
     * @param recycle 実行し終えた命令を手放す（掴んでいる参照を捨てて置き場へ戻す）。
     * @param strips   溜めて帯で実行するか（偽なら命令ごとにその場で全範囲を実行する。比較の基準用。{@code SceneRasterizer.Switches#strips}）
     * @param probe   受け付けた命令を渡す診断の口（{@link RasterProbe}）
     */
    public StripQueue(Consumer<Op> recycle, boolean strips, RasterProbe probe) {
        this.recycle = recycle;
        this.strips = strips;
        this.probe = probe;
    }

    /** 描きかけのフレームをやめる合図（{@code SoftwareRenderBackend#giveUpWhen}。並列の帯からも聞く）。null なら最後まで描く。 */
    public void giveUpWhen(BooleanSupplier stop) { giveUp = stop; }

    private boolean givenUp() { return giveUp != null && giveUp.getAsBoolean(); }

    /** やめる合図が来ていれば {@link CancellationException} を投げる。 */
    public void checkGivenUp() {
        if (givenUp()) throw new CancellationException("描きかけのフレームをやめた");
    }

    public boolean isEmpty() { return pending.isEmpty(); }

    /** 最後に溜めた命令（無ければ null）。記録の側が同じ形の命令を束ねるのに使う（{@link PixelOps.GradientOp#add}）。 */
    Op last() { return pending.isEmpty() ? null : pending.get(pending.size() - 1); }

    public int size() { return pending.size(); }

    /**
     * {@code defer} の命令は溜めて帯で実行。そうでなければ、溜めた分を先に実行してからその場で全範囲を実行（順序を守る）。帯にしない
     * 比較の基準でも {@code defer} の命令は次の命令まで 1 つだけ溜める（記録の側が同じ形の命令を束ねるのは、帯の有無に依らない）。
     */
    public void submit(Op op, boolean defer) {
        probe.op(op);
        if (defer && strips) {
            if (!pending.isEmpty() && pending.get(0).px() != op.px()) flush();
            pending.add(op);
            return;
        }
        if (defer) {
            flush();
            pending.add(op);
            return;
        }
        flush();
        op.seal();
        op.run(op.x0(), op.y0(), op.x1(), op.y1(), scratch);
        recycle.accept(op);
    }

    /** 溜めた命令を捨てる（例外のとき。描画先は不定なので実行も手放しもしない）。 */
    public void discard() {
        pending.clear();
    }

    /**
     * 溜めた命令を実行して空にする。並列は {@link Rows#lanes} 本まで（BX-302 ④。24 コアでワーカーを全て起こすと、待ちの空回りが CPU の時間の
     * 半分になった）。並列の数ごとに作業表を持つ。
     */
    public void flush() {
        int n = pending.size();
        if (n == 0) return;
        Op first = pending.get(0);
        int w = first.w(), h = first.px().length / w;
        long area = 0;
        for (int i = 0; i < n; i++) {
            Op o = pending.get(i);
            o.seal();
            area += (long) (o.x1() - o.x0()) * (o.y1() - o.y0());
        }
        int lanes = Rows.lanes();
        if (n == 1 || lanes < 2 || area < Rows.PARALLEL_MIN_PIXELS) {
            for (int i = 0; i < n; i++) {
                checkGivenUp();
                Op o = pending.get(i);
                o.run(o.x0(), o.y0(), o.x1(), o.y1(), scratch);
            }
            releaseAll();
            return;
        }
        int bands = (h + ROWS - 1) / ROWS;
        if (start.length < bands + 1) {
            start = new int[bands + 1];
            fill = new int[bands];
        } else {
            Arrays.fill(start, 0, bands + 1, 0);
        }
        for (int i = 0; i < n; i++) {
            Op o = pending.get(i);
            for (int b = o.y0() / ROWS; b <= (o.y1() - 1) / ROWS; b++) start[b + 1]++;
        }
        for (int b = 0; b < bands; b++) start[b + 1] += start[b];
        System.arraycopy(start, 0, fill, 0, bands);
        if (list.length < start[bands]) list = new int[Math.max(start[bands], list.length * 2)];
        for (int i = 0; i < n; i++) { // 命令の順に入れるので、帯の中でも命令の順
            Op o = pending.get(i);
            for (int b = o.y0() / ROWS; b <= (o.y1() - 1) / ROWS; b++) list[fill[b]++] = i;
        }
        if (laneScratch.length < lanes) {
            Scratch[] grown = Arrays.copyOf(laneScratch, lanes);
            for (int k = laneScratch.length; k < lanes; k++) grown[k] = new Scratch();
            laneScratch = grown;
        }
        final ArrayList<Op> ops = pending;
        final int[] st = start, ls = list;
        nextStrip.set(0);
        Rows.forEachIndex(lanes, lane -> {
            Scratch s = laneScratch[lane];
            for (int b = nextStrip.getAndIncrement(); b < bands && !givenUp(); b = nextStrip.getAndIncrement()) {
                int top = b * ROWS, bottom = Math.min(h, top + ROWS);
                for (int k = st[b]; k < st[b + 1]; k++) {
                    Op o = ops.get(ls[k]);
                    o.run(o.x0(), Math.max(o.y0(), top), o.x1(), Math.min(o.y1(), bottom), s);
                }
            }
        });
        checkGivenUp(); // 帯を残してやめたなら、描き終えたことにしない
        releaseAll();
    }

    private void releaseAll() {
        for (int i = 0, n = pending.size(); i < n; i++) recycle.accept(pending.get(i));
        pending.clear();
    }
}
