package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChunk;

/**
 * 子のチャンク 1 つ分のレイアウト結果（Engine v3 M2a）。不変。
 *
 * <p>ブロックの流れでは {@code (source ==, space.equals) → FlowChunk} を 1 層で使い回す。位置はチャンクの先頭の子の
 * border-box の上端を 0 とした相対値で、チャンクの前後の余白（{@code lead*} / {@code trail*}）は相殺前のまま外へ出す。
 * 親がチャンクを並べるときに前のチャンクの {@code trail} と組み合わせる（チャンク境界を跨ぐ余白の相殺）。
 * こうするとチャンクの中身は前のチャンクに依らないので、前に 1 件足しても後ろのチャンクは同じ参照のまま使える。</p>
 *
 * <p>flex・混在した流れでは {@link #source} は null（チャンク単位では使い回さない）で、位置は内容ボックス基準。
 * {@link #slots} は 2 パス測定で子を測った全ての断片（子ごとに最大 {@link LayoutCache#SLOTS} 個。無ければ null）。</p>
 *
 * <p>表の行の帯（M8-22）は {@code (source ==, input 値等価) → FlowChunk} で使い回す。{@link #input} は帯の外で決まる全体の結果（列の位置・
 * 間隔・% の基準など。整形の種類ごとの不変の値）で、{@link #facts} は箱の塊だけから決まる帯の要約（列の寄与・格子の位置。次のフレームが同じ
 * 塊の要約を引き直さずに使う）。ブロックの流れではどちらも null。</p>
 */
public final class FlowChunk {
    /** 子が来た箱の塊（使い回しの鍵。行が塊をまたぐ flex・grid の区画では最初の塊。全ての塊は {@link #source(int)}）。無ければ null。 */
    public final BoxChunk source;
    public final ConstraintSpace space;
    public final LayoutFragment[] frags;
    public final float[] x, y;
    public final float height;
    public final float leadPos, leadNeg, trailPos, trailNeg;
    /** 中身が全て高さ 0 で余白が素通しになるチャンクか（{@code lead} に全部を入れてある）。 */
    public final boolean through;
    public final LayoutFragment[][] slots;
    /** 流れの外の子孫の静的位置（x は内容ボックス基準、y はチャンクの上端基準。無ければ null）。 */
    final OutOfFlow.Pending[] pending;
    /**
     * 先頭から何個の子が、流れの箱が始まる前（高さ 0 の素通しの箱と float だけ）に置かれたか。これらの位置は余白の相殺前の
     * 余白の領域の上端が基準で、親が先頭の余白を自分と相殺するかで最終の位置が変わる（{@link ChunkedFlow#y}）。
     */
    final int leadCount;
    /**
     * {@link #pending} の先頭から何個が、流れの箱が始まる前に置かれたか（M8-15）。これらの静的位置は {@link #leadCount} の子と同じく親の
     * 内容ボックスの上端が基準で、最初の流れの箱の相殺した余白の分は下がらない（CSS 2.2 §10.6.4 の仮の箱は余白の前）。
     */
    final int leadPending;
    /** 子のどれかが float を外へ返すか（{@link LayoutFragment#floatsOut}。ブロックだけの流れはこのとき混在の流れで並べ直す）。 */
    final boolean exportsFloats;
    /**
     * 子の border-box の縦の範囲（{@link #y} と同じ基準。子が無ければ {@code top > bottom}）。シーンがスクロールの窓の外のチャンクを
     * 組まないかを、中を下りずに決める（M3d-1。塗る範囲〔影・変形〕は含まないので、シーンは先読みの帯の分だけ広く組む）。
     */
    public final float top, bottom;
    /** 塊の外で決まる全体の結果（値等価。表の帯の {@code TableBand.Input}。無ければ null）。 */
    final Object input;
    /** 箱の塊だけから決まる塊の要約（表の帯の {@code TableBand.Out}。無ければ null）。 */
    final Object facts;

    FlowChunk(BoxChunk source, ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height,
              float leadPos, float leadNeg, float trailPos, float trailNeg, boolean through, LayoutFragment[][] slots,
              OutOfFlow.Pending[] pending, int leadCount) {
        this(source, space, frags, x, y, height, leadPos, leadNeg, trailPos, trailNeg, through, slots, pending, leadCount, 0, null, null);
    }

    FlowChunk(BoxChunk source, ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height,
              float leadPos, float leadNeg, float trailPos, float trailNeg, boolean through, LayoutFragment[][] slots,
              OutOfFlow.Pending[] pending, int leadCount, int leadPending) {
        this(source, space, frags, x, y, height, leadPos, leadNeg, trailPos, trailNeg, through, slots, pending, leadCount, leadPending, null, null);
    }

    FlowChunk(BoxChunk source, ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height,
              float leadPos, float leadNeg, float trailPos, float trailNeg, boolean through, LayoutFragment[][] slots,
              OutOfFlow.Pending[] pending, int leadCount, Object input, Object facts) {
        this(source, space, frags, x, y, height, leadPos, leadNeg, trailPos, trailNeg, through, slots, pending, leadCount, 0, input, facts);
    }

    FlowChunk(BoxChunk source, ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height,
              float leadPos, float leadNeg, float trailPos, float trailNeg, boolean through, LayoutFragment[][] slots,
              OutOfFlow.Pending[] pending, int leadCount, int leadPending, Object input, Object facts) {
        this.source = source;
        this.leadPending = leadPending;
        this.input = input;
        this.facts = facts;
        this.space = space;
        this.frags = frags;
        this.x = x;
        this.y = y;
        this.height = height;
        this.leadPos = leadPos;
        this.leadNeg = leadNeg;
        this.trailPos = trailPos;
        this.trailNeg = trailNeg;
        this.through = through;
        this.slots = slots;
        this.pending = pending;
        this.leadCount = leadCount;
        boolean ex = false;
        float t = Float.POSITIVE_INFINITY, b = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < frags.length; i++) {
            LayoutFragment f = frags[i];
            if (f == null) continue;
            if (!f.floatsOut.isEmpty()) ex = true;
            t = Math.min(t, y[i]);
            b = Math.max(b, y[i] + f.height);
        }
        this.exportsFloats = ex;
        this.top = t;
        this.bottom = b;
    }

    /**
     * 子が来た箱の塊の数（{@link #source} が無ければ 0）。描く値だけの変化は断片に現れず箱の塊に現れるので、断片から最新の箱を引く側（シーン）は
     * 全ての塊を見る（M6a-15。以前は最初の塊だけを見て、33 個目以降の項目の色の変化が画面に出なかった）。
     */
    public int sourceCount() {
        return source == null ? 0 : input instanceof ChunkInput in ? in.runCount() : 1;
    }

    /** 子が来た {@code i} 番目の箱の塊。 */
    public BoxChunk source(int i) {
        return i == 0 ? source : ((ChunkInput) input).source(i);
    }

    /** 子が来た箱の塊のどれかが {@code display: contents} の子を持つか。 */
    public boolean hasContents() {
        for (int i = 0, n = sourceCount(); i < n; i++) if (source(i).hasContents()) return true;
        return false;
    }

    /** この制約で並べた、このチャンクの結果か（全体の結果で並べた flex・grid・表の塊は制約を持たないので当たらない）。 */
    boolean reusableFor(BoxChunk c, ConstraintSpace s) {
        return source == c && space != null && (space == s || space.equals(s));
    }

    /** この全体の結果 {@code in} で並べた、このチャンクの結果か（表の帯。M8-22）。 */
    boolean reusableFor(BoxChunk c, Object in) {
        return source == c && input != null && input.equals(in);
    }
}
