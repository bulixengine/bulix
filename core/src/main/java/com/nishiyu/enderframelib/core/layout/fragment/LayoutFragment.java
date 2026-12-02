package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;

/**
 * 不変のレイアウト出力（Engine v3 M2a）。{@code (BoxNode, ConstraintSpace) → LayoutFragment} の純粋な変換の結果で、
 * 作った後は一切書き換えない。一時的な通信欄（旧 {@code overrideWidth}・{@code floatSpace}）は持たない。
 *
 * <p>入力の {@link #box} と {@link #space} を自分で持つので、断片がそのままキャッシュのスロットになる
 * （{@code box == 子 && space.equals(制約)} なら使い回せる）。</p>
 *
 * <p>余白の相殺: 親と相殺できる上下の余白は、正の最大と負の最小の組（margin strut）として外へ出す。
 * 親はこれを兄弟の間・自分の上下と組み合わせる（{@link BlockFlow}）。</p>
 */
public final class LayoutFragment {
    /** 元の箱（匿名のインラインの塊は null）。 */
    public final BoxNode box;
    /** この断片を作った制約。 */
    public final ConstraintSpace space;
    /** border-box の寸法。 */
    public final float width, height;
    /** ブロックの流れでの左の余白（auto の中央寄せを解いた後）。 */
    public final float marginLeft;
    /** 外へ出す上・下の余白（正の最大・負の最小）。親と相殺しない箱では自分の余白だけ。 */
    public final float topPos, topNeg, bottomPos, bottomNeg;
    /** 内容ボックスの左上（border-box の左上から。パディング＋枠線）。 */
    public final float insetLeft, insetTop;
    /** 高さ 0 で上下の余白が素通しに相殺される箱か。 */
    public final boolean collapseThrough;
    /** 子の断片（ブロック・flex の子。無ければ null）。 */
    public final ChunkedFlow flow;
    /** インライン整形の行（無ければ null）。 */
    public final LineFragment[] lines;
    /** 包含ブロックへ渡す流れの外の子孫の静的位置（border-box 基準。無ければ null）。 */
    final OutOfFlow.Pending[] pending;
    /** この箱が包含ブロックとして置いた流れの外の断片（無ければ null）。 */
    public final PlacedFragment[] oof;
    /**
     * 整形コンテキストが決めたベースライン（border-box の上端から。flex 容器の最初の行の揃え。CSS Flexbox §8.5）。
     * NaN なら中の行から求める（{@link InlineFlow#baselineOf}）。
     */
    public final float baseline;
    /**
     * この断片の部分木が置いた float の除外領域（自分の border-box 基準）。独立した整形コンテキストを作らないブロックだけが持ち、
     * 親が後ろの兄弟に避けさせる（{@link Floats}）。無ければ {@link Floats.Space#EMPTY}。
     */
    final Floats.Space floatsOut;
    /**
     * 段組の容器の列の間の線（{@code column-rule}。M3c）。矩形 {x, y, w, h} を border-box 基準で 4 つずつ並べた値。線が無ければ null。
     * 線の種類と幅はレイアウトの入力（{@code column-rule-style}・{@code -width}）で、色だけを描画が読む。
     */
    public final float[] columnRules;

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, Float.NaN);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, baseline, Floats.Space.EMPTY);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline, Floats.Space floatsOut) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, baseline, floatsOut, null);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline, Floats.Space floatsOut, float[] columnRules) {
        this.floatsOut = floatsOut;
        this.columnRules = columnRules;
        this.box = box;
        this.space = space;
        this.width = width;
        this.height = height;
        this.marginLeft = marginLeft;
        this.topPos = topPos;
        this.topNeg = topNeg;
        this.bottomPos = bottomPos;
        this.bottomNeg = bottomNeg;
        this.insetLeft = insetLeft;
        this.insetTop = insetTop;
        this.collapseThrough = collapseThrough;
        this.flow = flow;
        this.lines = lines;
        this.pending = pending;
        this.oof = oof;
        this.baseline = baseline;
    }

    /**
     * 段組の列で切り出した断片か（M3c。同じ箱が列ごとに複数の断片になる。{@link Multicol}）。切り出した断片は制約に印を持つので、次のフレームの
     * 照合（{@link #matches}）で箱の全体の断片として使われない。
     */
    public boolean columnSlice() {
        return space.extra instanceof Multicol.Slice;
    }

    /** この制約で作った、この箱の断片か（キャッシュの照合。{@code ==} の高速路つきの値等価）。 */
    public boolean matches(BoxNode b, ConstraintSpace s) {
        return box == b && (space == s || space.equals(s));
    }

    @Override
    public String toString() {
        return "Fragment[" + box + " " + width + "x" + height + "]";
    }
}
