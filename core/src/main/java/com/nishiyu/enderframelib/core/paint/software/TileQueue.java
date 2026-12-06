package com.nishiyu.enderframelib.core.paint.software;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 画素を書く命令 {@link Op} を溜め、64×64 のタイルごとに（並列に）命令の順で実行する。
 * 以前は {@code SoftwareRenderBackend} が命令の型・置き場とタイル振り分けを同じクラスに抱えていた。
 * 描画先を読む・切り替える処理、フレームの終わりの前には必ず {@link #flush} を呼ぶこと。
 * 呼び出しは 1 スレッド（実行だけが内部で並列）。
 */
final class TileQueue {
    static final int TILE = 64;

    private final ArrayList<Op> pending = new ArrayList<>();
    private final Scratch scratch = new Scratch();
    /** 並列に描くときの、並列の数（{@link Rows#lanes}）ごとの作業表（タイルごとに作らない。M3g-4 ④）。 */
    private Scratch[] laneScratch = new Scratch[0];
    /** タイルごとの命令の表（使い回す）。 */
    private int[] start = new int[0], fill = new int[0], list = new int[0];
    private final AtomicInteger nextTile = new AtomicInteger();
    private final Consumer<Op> recycle;
    private final boolean tiled;
    private final RasterProbe probe;

    /**
     * @param recycle 実行し終えた命令を手放す（掴んでいる参照を捨てて置き場へ戻す）。
     * @param tiled   溜めてタイルで実行するか（偽なら命令ごとにその場で全範囲を実行する。比較の基準用。{@link SceneRasterizer.Switches#tiled}）
     * @param probe   受け付けた命令を渡す診断の口（{@link RasterProbe}）
     */
    TileQueue(Consumer<Op> recycle, boolean tiled, RasterProbe probe) {
        this.recycle = recycle;
        this.tiled = tiled;
        this.probe = probe;
    }

    boolean isEmpty() { return pending.isEmpty(); }

    /** 最後に溜めた命令（無ければ null）。記録の側が同じ形の命令を束ねるのに使う（{@link PixelOps.GradientOp#add}）。 */
    Op last() { return pending.isEmpty() ? null : pending.get(pending.size() - 1); }

    int size() { return pending.size(); }

    /**
     * {@code defer} の命令は溜めてタイルで実行。そうでなければ、溜めた分を先に実行してからその場で全範囲を実行（順序を守る）。タイルにしない
     * 比較の基準でも {@code defer} の命令は次の命令まで 1 つだけ溜める（記録の側が同じ形の命令を束ねるのは、タイルの有無に依らない）。
     */
    void submit(Op op, boolean defer) {
        probe.op(op);
        if (defer && tiled) {
            if (!pending.isEmpty() && pending.get(0).px != op.px) flush();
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
        op.run(op.x0, op.y0, op.x1, op.y1, scratch);
        recycle.accept(op);
    }

    /** 溜めた命令を捨てる（例外のとき。描画先は不定なので実行も手放しもしない）。 */
    void discard() {
        pending.clear();
    }

    /**
     * 溜めた命令を実行して空にする。並列は {@link Rows#lanes} 本まで（M3g-4 ④。24 コアでワーカーを全て起こすと、待ちの空回りが CPU の時間の
     * 半分になった）。並列の数ごとに作業表を持ち、タイルは先着で取る。
     */
    void flush() {
        int n = pending.size();
        if (n == 0) return;
        Op first = pending.get(0);
        int w = first.w, h = first.px.length / w;
        long area = 0;
        for (int i = 0; i < n; i++) {
            Op o = pending.get(i);
            o.seal();
            area += (long) (o.x1 - o.x0) * (o.y1 - o.y0);
        }
        int lanes = Rows.lanes();
        if (n == 1 || lanes < 2 || area < Rows.PARALLEL_MIN_PIXELS) {
            for (int i = 0; i < n; i++) {
                Op o = pending.get(i);
                o.run(o.x0, o.y0, o.x1, o.y1, scratch);
            }
            releaseAll();
            return;
        }
        int tilesX = (w + TILE - 1) / TILE, tilesY = (h + TILE - 1) / TILE, tiles = tilesX * tilesY;
        if (start.length < tiles + 1) {
            start = new int[tiles + 1];
            fill = new int[tiles];
        } else {
            Arrays.fill(start, 0, tiles + 1, 0);
        }
        for (int i = 0; i < n; i++) {
            Op o = pending.get(i);
            for (int ty = o.y0 / TILE; ty <= (o.y1 - 1) / TILE; ty++)
                for (int tx = o.x0 / TILE; tx <= (o.x1 - 1) / TILE; tx++) start[ty * tilesX + tx + 1]++;
        }
        for (int t = 0; t < tiles; t++) start[t + 1] += start[t];
        System.arraycopy(start, 0, fill, 0, tiles);
        if (list.length < start[tiles]) list = new int[Math.max(start[tiles], list.length * 2)];
        for (int i = 0; i < n; i++) { // 命令の順に入れるので、タイルの中でも命令の順
            Op o = pending.get(i);
            for (int ty = o.y0 / TILE; ty <= (o.y1 - 1) / TILE; ty++)
                for (int tx = o.x0 / TILE; tx <= (o.x1 - 1) / TILE; tx++) list[fill[ty * tilesX + tx]++] = i;
        }
        if (laneScratch.length < lanes) {
            Scratch[] grown = Arrays.copyOf(laneScratch, lanes);
            for (int k = laneScratch.length; k < lanes; k++) grown[k] = new Scratch();
            laneScratch = grown;
        }
        final ArrayList<Op> ops = pending;
        final int[] st = start, ls = list;
        nextTile.set(0);
        Rows.forEachIndex(lanes, lane -> {
            Scratch s = laneScratch[lane];
            for (int t = nextTile.getAndIncrement(); t < tiles; t = nextTile.getAndIncrement()) {
                if (st[t] == st[t + 1]) continue;
                int tx0 = (t % tilesX) * TILE, ty0 = (t / tilesX) * TILE;
                int tx1 = Math.min(w, tx0 + TILE), ty1 = Math.min(h, ty0 + TILE);
                for (int k = st[t]; k < st[t + 1]; k++) {
                    Op o = ops.get(ls[k]);
                    int ax0 = Math.max(o.x0, tx0), ay0 = Math.max(o.y0, ty0), ax1 = Math.min(o.x1, tx1), ay1 = Math.min(o.y1, ty1);
                    if (ax1 > ax0 && ay1 > ay0) o.run(ax0, ay0, ax1, ay1, s);
                }
            }
        });
        releaseAll();
    }

    private void releaseAll() {
        for (int i = 0, n = pending.size(); i < n; i++) recycle.accept(pending.get(i));
        pending.clear();
    }
}
