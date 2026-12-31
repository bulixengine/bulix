package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.ChunkInput;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;

/**
 * 子の塊 1 つ分のレイアウト結果（Engine v3 BX-170）。不変。
 *
 * <p>ブロックの流れでは {@code (source ==, space 値等価, input 値等価) → FlowChunk} を 1 層で使い回す。{@link #input} は塊に入るときの流れの状態
 * （{@link FlowEntry}）、{@link #facts} は出るときの状態（{@link FlowExit}）で、位置は塊に入る所（前の塊の最後の箱の下端。流れの箱が始まる前なら親の
 * 内容ボックスの上端）からの相対値。前に 1 件足しても、入る状態が同じ後ろの塊は同じ参照のまま使える（BX-369）。</p>
 *
 * <p>flex・grid の区画と表の行の帯（BX-354）は {@code (source ==, input) → FlowChunk} で使い回す（鍵の比べ方は鍵の型が 1 つ持つ。BX-399D）。{@link #input} は塊の外で決まる全体の結果
 * （列の位置・間隔・% の基準など。整形の種類ごとの不変の値）、{@link #facts} は箱の塊だけから決まる要約（列の寄与・格子の位置。次のフレームが同じ
 * 塊の要約を引き直さずに使う）。{@link #slots} は 2 パス測定で子を測った全ての断片（子ごとに最大 {@link LayoutCache#SLOTS} 個。無ければ null）。</p>
 */
public final class FlowChunk {
    /** 子が来た箱の塊（使い回しの鍵。塊をまたぐ並びでは最初の塊。全ての塊は {@link #source(int)}）。無ければ null。 */
    public final BoxChunk source;
    public final ConstraintSpace space;
    public final LayoutFragment[] frags;
    public final float[] x, y;
    public final float height;
    public final LayoutFragment[][] slots;
    /** 流れの外の子孫の静的位置（{@link #x}・{@link #y} と同じ基準。無ければ null）。 */
    public final PendingOof[] pending;
    /**
     * 子の border-box と、ブロックの流れの子孫が置いた float の縦の範囲（{@link #y} と同じ基準。どちらも無ければ {@code top > bottom}）。シーンが
     * スクロールの窓の外の塊を組まないかを、中を下りずに決める（BX-271。塗る範囲〔影・変形〕は含まないので、シーンは先読みの帯の分だけ広く組む）。
     */
    public final float top, bottom;
    /** 塊の外で決まる入力（塊の鍵。{@link FlowEntry}・{@code RunInput}・{@code TableBand.Input}。無ければ null）。 */
    public final Object input;
    /** 塊の要約（{@link FlowExit}・{@code TableBand.Out} など。無ければ null）。 */
    public final Object facts;

    /** 使い回さない塊。 */
    public FlowChunk(ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height, LayoutFragment[][] slots) {
        this(null, space, frags, x, y, height, slots, null, null, null);
    }

    public FlowChunk(BoxChunk source, ConstraintSpace space, LayoutFragment[] frags, float[] x, float[] y, float height, LayoutFragment[][] slots,
              PendingOof[] pending, Object input, Object facts) {
        this.source = source;
        this.input = input;
        this.facts = facts;
        this.space = space;
        this.frags = frags;
        this.x = x;
        this.y = y;
        this.height = height;
        this.slots = slots;
        this.pending = pending;
        float t = Float.POSITIVE_INFINITY, b = facts instanceof FlowExit out ? out.floats().end() : Float.NEGATIVE_INFINITY;
        for (int i = 0; i < frags.length; i++) {
            LayoutFragment f = frags[i];
            if (f == null) continue;
            t = Math.min(t, y[i]);
            b = Math.max(b, y[i] + f.height);
        }
        this.top = t;
        this.bottom = b;
    }

    /**
     * 子が来た箱の塊の数（{@link #source} が無ければ 0）。描く値だけの変化は断片に現れず箱の塊に現れるので、断片から最新の箱を引く側（シーン）は
     * 全ての塊を見る（BX-390。以前は最初の塊だけを見て、33 個目以降の項目の色の変化が画面に出なかった）。
     */
    public int sourceCount() {
        return source == null ? 0 : input instanceof ChunkInput in ? in.runCount() : 1;
    }

    /** 子が来た {@code i} 番目の箱の塊。 */
    public BoxChunk source(int i) {
        return i == 0 ? source : ((ChunkInput) input).source(i);
    }

    /** 子が来た箱の塊を中に持つ {@code display: contents} の箱が並ぶ塊の数（{@link ChunkInput#outerCount}）。 */
    public int outerCount() {
        return input instanceof ChunkInput in ? in.outerCount() : 0;
    }

    /** {@code display: contents} の箱が並ぶ、外から {@code i} 番目の塊。 */
    public BoxChunk outer(int i) {
        return ((ChunkInput) input).outer(i);
    }

    /** 塊に並ぶ箱（流れに入らない子と {@code display: contents} の箱を含む）を文書の順に訪ねる。 */
    public void forEachChild(java.util.function.Consumer<BoxNode> v) {
        if (input instanceof FlowEntry e && e.span() != null) {
            e.span().forEach(v);
            return;
        }
        for (int i = 0, n = sourceCount(); i < n; i++) {
            BoxChunk c = source(i);
            for (int k = 0, m = c.size(); k < m; k++) v.accept(c.get(k));
        }
    }

    /** 行に並ぶ中身（文字・インラインの箱・原子）が塊にあるか。無ければ、塊の子の断片は全て箱で、どれも持ち主の直接の子。 */
    public boolean hasInline() {
        for (int i = 0, n = sourceCount(); i < n; i++) if (source(i).hasInline()) return true;
        return false;
    }

    /** 子が来た箱の塊のどれかが {@code display: contents} の子を持つか。 */
    public boolean hasContents() {
        for (int i = 0, n = sourceCount(); i < n; i++) if (source(i).hasContents()) return true;
        return false;
    }

    /** この制約で並べた、この塊の結果か（全体の結果で並べた flex・grid・表の塊は制約を持たないので当たらない）。 */
    public boolean reusableFor(BoxChunk c, ConstraintSpace s) {
        return source == c && space != null && (space == s || space.equals(s));
    }

    /** この全体の結果 {@code in} で並べた、このチャンクの結果か（表の帯。BX-354）。 */
    public boolean reusableFor(BoxChunk c, Object in) {
        return source == c && input != null && input.equals(in);
    }
}
