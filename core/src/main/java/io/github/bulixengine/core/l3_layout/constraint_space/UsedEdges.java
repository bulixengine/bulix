package io.github.bulixengine.core.l3_layout.constraint_space;

/**
 * 箱の使った縁（BX-399A 手順 3）: 余白（{@code m}）・枠線（{@code b}）・パディング（{@code p}）の上・右・下・左（{@code T}・{@code R}・{@code B}・
 * {@code L}）の px。整形が 1 度だけ解き、箱の断片（{@code LayoutFragment#edges}）と行の箱の分（{@code LineFragment.Span#edges}）が持つ。描画・
 * 当たり判定・問い合わせはこれを読み、スタイルから解き直さない。どの縁も無い箱は {@link #NONE} の 1 個を分け合う。
 *
 * <p>以前は整形が縁を使った後に捨て、シーンがスタイルから解き直していた。{@code %} の基準・枠線を重ねる表・段組の切り口の規則を 2 か所が持つので、
 * 片方だけを直すと整形と絵が食い違う。</p>
 *
 * <p>縁のある箱ごとに 1 つ残るので、12 個の値を直に持つ（64 B）。4 辺の組 {@link Edges} の 3 個に分けると、箱あたり最大 4 個・120 B になる。</p>
 */
public record UsedEdges(float mT, float mR, float mB, float mL, float bT, float bR, float bB, float bL, float pT, float pR, float pB, float pL) {
    public static final UsedEdges NONE = new UsedEdges(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    static UsedEdges of(float mT, float mR, float mB, float mL, float bT, float bR, float bB, float bL, float pT, float pR, float pB, float pL) {
        return mT == 0 && mR == 0 && mB == 0 && mL == 0 && bT == 0 && bR == 0 && bB == 0 && bL == 0 && pT == 0 && pR == 0 && pB == 0 && pL == 0
                ? NONE : new UsedEdges(mT, mR, mB, mL, bT, bR, bB, bL, pT, pR, pB, pL);
    }

    /** 余白だけを替えた縁。 */
    public UsedEdges withMargin(Edges m) {
        return of(m.top(), m.right(), m.bottom(), m.left(), bT, bR, bB, bL, pT, pR, pB, pL);
    }

    /** 余白だけの縁（書字方向の根の外の断片。枠線とパディングは中の断片が持つ）。 */
    public UsedEdges marginOnly() {
        return of(mT, mR, mB, mL, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * 断片化で切り出した断片 {@code k} の縁: 前の断片から続くならブロックの始めの辺、次の断片へ続くなら終わりの辺が切り口で、余白・枠線・パディングを
     * 持たない（{@code box-decoration-break: slice}。CSS Fragmentation 3 §5.4）。
     */
    public UsedEdges slice(BreakToken k) {
        if (this == NONE || !k.isSlice()) return this;
        boolean top = !k.resumed(), bottom = !k.continues();
        return of(top ? mT : 0, mR, bottom ? mB : 0, mL, top ? bT : 0, bR, bottom ? bB : 0, bL, top ? pT : 0, pR, bottom ? pB : 0, pL);
    }

    /** 論理の縁（書字方向 {@code wm} の流れの辺）を物理の辺へ写した縁（横書きと、縁の無い箱はそのまま）。 */
    public UsedEdges physical(int wm) {
        if (wm == 0 || this == NONE) return this;
        float[] v = {mT, mR, mB, mL, bT, bR, bB, bL, pT, pR, pB, pL}, o = new float[12];
        for (int side = 0; side < 4; side++) {
            int to = LogicalBox.physicalSide(wm, side);
            for (int k = 0; k < 12; k += 4) o[k + to] = v[k + side];
        }
        return new UsedEdges(o[0], o[1], o[2], o[3], o[4], o[5], o[6], o[7], o[8], o[9], o[10], o[11]);
    }

    /** 枠線とパディングが {@code o} と同じか（子を置く内側の枠が同じか。余白は見ない）。 */
    public boolean sameInset(UsedEdges o) {
        return this == o || bT == o.bT && bR == o.bR && bB == o.bB && bL == o.bL && pT == o.pT && pR == o.pR && pB == o.pB && pL == o.pL;
    }

    /** 左右の枠線とパディングの和（論理の縁なら、行の向き）。 */
    public float hdec() {
        return pL + pR + bL + bR;
    }

    /** 上下の枠線とパディングの和（論理の縁なら、ブロックの向き）。 */
    public float vdec() {
        return pT + pB + bT + bB;
    }
}
