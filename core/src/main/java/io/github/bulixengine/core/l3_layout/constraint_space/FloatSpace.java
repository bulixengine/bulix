package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Clear;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.FloatSide;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import java.util.Arrays;

/**
 * 置いた float の margin-box の矩形の、文書の順の不変の並び（容器の内容ボックス基準）。葉は矩形を詰めた配列、節は 2 つの並びを位置だけずらして
 * つないだもので、float を足す・子の並びを受け取る・原点を動かすのに矩形を写さない（BX-369。以前は 1 つ足すごとに全部を写し、float を持つ行の
 * 並びが行の数の二乗で重くなった）。節は上端と下端の最大を持ち、見る所より上で終わった並びは中を見ない: 上から積む流れでは、今の位置に掛かる
 * 矩形だけをたどる。
 *
 * <p>将来の鍵（機能の候補の {@code shape-outside}）: 行が避ける形は margin-box の矩形では決まらないので、値の等しさ（{@link #equals}）に形を足す。</p>
 */
public final class FloatSpace {
    public static final FloatSpace EMPTY = new FloatSpace(new float[0]);
    /** 矩形 1 つの要素の数: 左なら 0 / 右なら 1, x0, x1, y0, y1。 */
    private static final int N = 5;
    /** 葉の矩形（節なら null）。 */
    private final float[] rects;
    /** 節: {@code (ldx, ldy)} ずらした {@code left} の後ろに、{@code (rdx, rdy)} ずらした {@code right}。 */
    private final FloatSpace left, right;
    private final float ldx, ldy, rdx, rdy;
    /** 上端の最大と、左・右の float の下端の最大（無ければ -∞）。 */
    private final float top, leftEnd, rightEnd;

    private FloatSpace(float[] rects) {
        this.rects = rects;
        this.left = this.right = null;
        this.ldx = this.ldy = this.rdx = this.rdy = 0;
        float t = Float.NEGATIVE_INFINITY, l = t, r = t;
        for (int i = 0; i < rects.length; i += N) {
            t = Math.max(t, rects[i + 3]);
            if (rects[i] == 0) l = Math.max(l, rects[i + 4]);
            else r = Math.max(r, rects[i + 4]);
        }
        this.top = t;
        this.leftEnd = l;
        this.rightEnd = r;
    }

    private FloatSpace(FloatSpace left, float ldx, float ldy, FloatSpace right, float rdx, float rdy) {
        this.rects = null;
        this.left = left;
        this.right = right;
        this.ldx = ldx;
        this.ldy = ldy;
        this.rdx = rdx;
        this.rdy = rdy;
        this.top = Math.max(left.top + ldy, right.top + rdy);
        this.leftEnd = Math.max(left.leftEnd + ldy, right.leftEnd + rdy);
        this.rightEnd = Math.max(left.rightEnd + ldy, right.rightEnd + rdy);
    }

    public boolean isEmpty() { return rects != null && rects.length == 0; }

    /** 左右どちらかの float の下端の最大（無ければ -∞）。 */
    public float end() { return Math.max(leftEnd, rightEnd); }

    public float leftEnd() { return leftEnd; }

    public float rightEnd() { return rightEnd; }

    /** 原点を動かした同じ並び。 */
    public FloatSpace shift(float dx, float dy) {
        return isEmpty() || (dx == 0 && dy == 0) ? this : new FloatSpace(this, dx, dy, EMPTY, 0, 0);
    }

    /** {@code (dx, dy)} ずらした {@code o} を後ろに足した並び。 */
    public FloatSpace then(FloatSpace o, float dx, float dy) {
        return o.isEmpty() ? this : isEmpty() ? o.shift(dx, dy) : new FloatSpace(this, 0, 0, o, dx, dy);
    }

    public FloatSpace add(boolean right, float x0, float x1, float y0, float y1) {
        return then(new FloatSpace(new float[]{right ? 1 : 0, x0 + 0f, x1 + 0f, y0 + 0f, y1 + 0f}), 0, 0);
    }

    /** 並び {@code base} に続けて足した分（この並びは {@code base} に {@link #then}・{@link #add} で足したもの）。 */
    public FloatSpace since(FloatSpace base) {
        if (this == base) return EMPTY;
        if (base.isEmpty()) return this;
        FloatSpace out = null;
        java.util.ArrayDeque<FloatSpace> added = new java.util.ArrayDeque<>();
        for (FloatSpace p = this; p != base; p = p.left) added.push(p);
        for (FloatSpace p : added) out = out == null ? p.right.shift(p.rdx, p.rdy) : out.then(p.right, p.rdx, p.rdy);
        return out;
    }

    /**
     * 原点を {@code (dx, dy)} だけ動かし、上に抜けた矩形（下端が 0 以下）を落とした、詰めた並び。子へ渡す制約の鍵になるので、同じ矩形なら
     * つなぎ方に依らず等しい。
     */
    public FloatSpace at(float dx, float dy) {
        return packed(dx, dy, 0, false);
    }

    /** 原点を {@code dy} だけ下げ、{@code from} より上に何も残さない（下端が {@code from} 以下で上端が {@code from} より上の）矩形を落とした、詰めた並び。 */
    public FloatSpace from(float dy, float from) {
        return packed(0, dy, from, true);
    }

    /** {@link #from} の並びが {@code other}（詰めた並び）と同じか。並びは作らず、作業域 {@code p} に集めて比べる。 */
    public boolean sameFrom(float dy, float from, FloatSpace other, Packed p) {
        p.start(from, true);
        if (rects == null || rects.length > 0) gather(0, dy, p);
        float[] o = other.all();
        if (o.length != p.n) return false;
        for (int i = 0; i < p.n; i += N) {
            for (int k = 0; k < N; k++) if (Float.compare(p.a[p.n - N - i + k], o[i + k]) != 0) return false; // 後ろから集めた
        }
        return true;
    }

    private FloatSpace packed(float dx, float dy, float above, boolean tops) {
        if (rects != null && rects.length == 0) return this;
        Packed p = new Packed();
        p.start(above, tops);
        gather(dx, dy, p);
        if (p.n == 0) return EMPTY;
        float[] out = new float[p.n];
        for (int i = 0; i < p.n; i += N) System.arraycopy(p.a, p.n - N - i, out, i, N); // 後ろから集めた
        return rects != null && Arrays.equals(rects, out) ? this : new FloatSpace(out);
    }

    /** 詰めた並びの作業域（{@code above} より下に掛かる矩形を、後ろから集める）。 */
    public static final class Packed {
        private static final float[] NONE = {};
        private float above;
        private boolean tops;
        private float[] a = NONE;
        private int n;

        private void start(float above, boolean tops) {
            this.above = above;
            this.tops = tops;
            n = 0;
        }

        private boolean takes(float y0, float y1) {
            return y1 > above || tops && y0 >= above;
        }
    }

    private void gather(float ox, float oy, Packed out) {
        for (FloatSpace p = this; out.takes(p.top + oy, p.end() + oy); p = p.left) {
            if (p.rects != null) {
                float[] f = p.rects;
                for (int i = f.length - N; i >= 0; i -= N) {
                    if (!out.takes(f[i + 3] + oy, f[i + 4] + oy)) continue;
                    if (out.n == out.a.length) out.a = Arrays.copyOf(out.a, Math.max(2 * N, out.n * 2));
                    out.a[out.n] = f[i];
                    out.a[out.n + 1] = f[i + 1] + ox + 0f; // -0 を 0 に（値の比較は符号を分ける）
                    out.a[out.n + 2] = f[i + 2] + ox + 0f;
                    out.a[out.n + 3] = f[i + 3] + oy + 0f;
                    out.a[out.n + 4] = f[i + 4] + oy + 0f;
                    out.n += N;
                }
                return;
            }
            p.right.gather(ox + p.rdx, oy + p.rdy, out);
            ox += p.ldx;
            oy += p.ldy;
        }
    }

    /** {@code y} より下で最初に float が終わる位置（無ければ +∞）。 */
    public float nextBottom(float y) {
        return nextBottom(0, y, Float.POSITIVE_INFINITY);
    }

    private float nextBottom(float oy, float y, float next) {
        for (FloatSpace p = this; p.end() + oy > y; p = p.left) {
            if (p.rects != null) {
                float[] f = p.rects;
                for (int i = 0; i < f.length; i += N) if (f[i + 4] + oy > y && f[i + 2] > f[i + 1]) next = Math.min(next, f[i + 4] + oy);
                return next;
            }
            next = p.right.nextBottom(oy + p.rdy, y, next);
            oy += p.ldy;
        }
        return next;
    }

    /** 帯 {@code [y0, y1)} に掛かる float があるか。 */
    public boolean intrudes(float y0, float y1) {
        float[] lr = {Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY};
        band(0, 0, y0, y1, lr);
        return lr[0] != Float.NEGATIVE_INFINITY || lr[1] != Float.POSITIVE_INFINITY;
    }

    /** 帯 {@code [y0, y1)} で使える {左端, 右端}（幅 {@code cw} の内容ボックス基準）。 */
    public float[] available(float y0, float y1, float cw) {
        float[] lr = {0, cw};
        band(0, 0, y0, y1, lr);
        return lr;
    }

    /**
     * 帯 {@code [y0, y1)} に掛かる float で {@code lr}（{左端, 右端}）を狭める。幅の無い float は横を塞がず、{@code clear} と後の float の上端
     * だけに効く（Chrome と同じ。BX-345 ⑱）。
     */
    private void band(float ox, float oy, float y0, float y1, float[] lr) {
        for (FloatSpace p = this; p.end() + oy > y0; p = p.left) {
            if (p.rects != null) {
                float[] f = p.rects;
                for (int i = 0; i < f.length; i += N) {
                    if (f[i + 4] + oy <= y0 || f[i + 3] + oy >= y1 || !(f[i + 2] > f[i + 1])) continue;
                    if (f[i] == 0) lr[0] = Math.max(lr[0], f[i + 2] + ox);
                    else lr[1] = Math.min(lr[1], f[i + 1] + ox);
                }
                return;
            }
            p.right.band(ox + p.rdx, oy + p.rdy, y0, y1, lr);
            ox += p.ldx;
            oy += p.ldy;
        }
    }

    /**
     * {@code clear} の後に箱の上端が来られる位置（その側の float の下端の最大。無ければ -∞）。{@code inline-start}・{@code inline-end} は
     * 包含ブロックの向き {@code rtl} で行の左・右へ写す（BX-307。CSS Logical 1 §2.3）。
     */
    public float clearance(Clear c, boolean rtl) {
        if (c == null || c == Clear.NONE) return Float.NEGATIVE_INFINITY;
        if (c == Clear.BOTH) return end();
        return c == Clear.LEFT || (c == Clear.INLINE_START && !rtl) || (c == Clear.INLINE_END && rtl) ? leftEnd : rightEnd;
    }

    /** 新しい float の上端の下限（前の float の上端より上には置かない。float が無ければ -∞）。 */
    public float lastTop() { return top; }

    /** 値等価（制約の鍵 {@link ConstraintSpace} と塊の鍵 {@code FlowEntry} に載る）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof FloatSpace sp && Arrays.equals(all(), sp.all());
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(all());
    }

    private float[] all() {
        return rects != null ? rects : packed(0, 0, Float.NEGATIVE_INFINITY, false).rects;
    }

    /** 流れから外れて左右に寄る float か（流れの外の位置指定は除く。flex の項目では呼ばない）。 */
    public static boolean isFloat(BoxNode b) {
        if (b.kind.atomicInline() || b.kind.blockLevel()) {
            FloatSide f = b.style.box.floatValue;
            return f != null && f != FloatSide.NONE && !b.outOfFlowPositioned();
        }
        return false;
    }

    /**
     * 行の右（line-right）へ寄る float か。{@code inline-start}・{@code inline-end} は包含ブロックの向き {@code rtl} で写す（BX-307。rtl の
     * {@code inline-start} は右）。縦書きの流れでは行の左右は物理の上下（{@code left} は行の左。CSS Writing Modes 4 §6.4）。
     */
    public static boolean right(Style st, boolean rtl) {
        FloatSide f = st.box.floatValue;
        return f == FloatSide.RIGHT || (f == FloatSide.INLINE_END && !rtl) || (f == FloatSide.INLINE_START && rtl);
    }
}
