package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l2_document.css.model.CssKeywords.Clear;
import io.github.bulixengine.core.l2_document.css.model.CssKeywords.FloatSide;
import io.github.bulixengine.core.l1_base.kernel.LayoutUnit;

import java.util.Arrays;

/**
 * float（Engine v3 BX-181）。float の除外領域（{@link Space}）と配置。
 *
 * <p>同じ容器の中の float を左右に積み（入らなければ下へ）、{@code clear} で後ろの箱を下げ、インラインの行が float を避ける。
 * 除外領域は同じ BFC の中で共有する（CSS 2.2 §9.5）: 親は独立した整形コンテキストを作らないブロックの子へ、その子の上端より下に掛かる
 * 矩形を {@link ConstraintSpace#exclusions} に相対座標で渡し（掛からない子は {@link Space#EMPTY} で鍵を変えない）、子が置いた float は
 * 子の断片の {@link LayoutFragment#floatsOut} で親へ返り、後ろの兄弟が避ける。独立した整形コンテキストの根は float を含んで高さを決め、
 * 外の float とは重ならずに横に縮むか、入らなければ下がる（{@link BlockFlow}）。文字の中の float は行を組む側が置く（{@link LineFloats}）。</p>
 */
final class Floats {
    private Floats() { }

    /**
     * 置いた float の margin-box の矩形の、文書の順の不変の並び（容器の内容ボックス基準）。葉は矩形を詰めた配列、節は 2 つの並びを位置だけずらして
     * つないだもので、float を足す・子の並びを受け取る・原点を動かすのに矩形を写さない（BX-369。以前は 1 つ足すごとに全部を写し、float を持つ行の
     * 並びが行の数の二乗で重くなった）。節は上端と下端の最大を持ち、見る所より上で終わった並びは中を見ない: 上から積む流れでは、今の位置に掛かる
     * 矩形だけをたどる。
     *
     * <p>将来の鍵（機能の候補の {@code shape-outside}）: 行が避ける形は margin-box の矩形では決まらないので、値の等しさ（{@link #equals}）に形を足す。</p>
     */
    static final class Space {
        static final Space EMPTY = new Space(new float[0]);
        /** 矩形 1 つの要素の数: 左なら 0 / 右なら 1, x0, x1, y0, y1。 */
        private static final int N = 5;
        /** 葉の矩形（節なら null）。 */
        private final float[] rects;
        /** 節: {@code (ldx, ldy)} ずらした {@code left} の後ろに、{@code (rdx, rdy)} ずらした {@code right}。 */
        private final Space left, right;
        private final float ldx, ldy, rdx, rdy;
        /** 上端の最大と、左・右の float の下端の最大（無ければ -∞）。 */
        private final float top, leftEnd, rightEnd;

        private Space(float[] rects) {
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

        private Space(Space left, float ldx, float ldy, Space right, float rdx, float rdy) {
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

        boolean isEmpty() { return rects != null && rects.length == 0; }

        /** 左右どちらかの float の下端の最大（無ければ -∞）。 */
        float end() { return Math.max(leftEnd, rightEnd); }

        float leftEnd() { return leftEnd; }

        float rightEnd() { return rightEnd; }

        /** 原点を動かした同じ並び。 */
        Space shift(float dx, float dy) {
            return isEmpty() || (dx == 0 && dy == 0) ? this : new Space(this, dx, dy, EMPTY, 0, 0);
        }

        /** {@code (dx, dy)} ずらした {@code o} を後ろに足した並び。 */
        Space then(Space o, float dx, float dy) {
            return o.isEmpty() ? this : isEmpty() ? o.shift(dx, dy) : new Space(this, 0, 0, o, dx, dy);
        }

        Space add(boolean right, float x0, float x1, float y0, float y1) {
            return then(new Space(new float[]{right ? 1 : 0, x0 + 0f, x1 + 0f, y0 + 0f, y1 + 0f}), 0, 0);
        }

        /** 並び {@code base} に続けて足した分（この並びは {@code base} に {@link #then}・{@link #add} で足したもの）。 */
        Space since(Space base) {
            if (this == base) return EMPTY;
            if (base.isEmpty()) return this;
            Space out = null;
            java.util.ArrayDeque<Space> added = new java.util.ArrayDeque<>();
            for (Space p = this; p != base; p = p.left) added.push(p);
            for (Space p : added) out = out == null ? p.right.shift(p.rdx, p.rdy) : out.then(p.right, p.rdx, p.rdy);
            return out;
        }

        /**
         * 原点を {@code (dx, dy)} だけ動かし、上に抜けた矩形（下端が 0 以下）を落とした、詰めた並び。子へ渡す制約の鍵になるので、同じ矩形なら
         * つなぎ方に依らず等しい。
         */
        Space at(float dx, float dy) {
            return packed(dx, dy, 0, false);
        }

        /** 原点を {@code dy} だけ下げ、{@code from} より上に何も残さない（下端が {@code from} 以下で上端が {@code from} より上の）矩形を落とした、詰めた並び。 */
        Space from(float dy, float from) {
            return packed(0, dy, from, true);
        }

        /** {@link #from} の並びが {@code other}（詰めた並び）と同じか。並びは作らず、作業域 {@code p} に集めて比べる。 */
        boolean sameFrom(float dy, float from, Space other, Packed p) {
            p.start(from, true);
            if (rects == null || rects.length > 0) gather(0, dy, p);
            float[] o = other.all();
            if (o.length != p.n) return false;
            for (int i = 0; i < p.n; i += N) {
                for (int k = 0; k < N; k++) if (Float.compare(p.a[p.n - N - i + k], o[i + k]) != 0) return false; // 後ろから集めた
            }
            return true;
        }

        private Space packed(float dx, float dy, float above, boolean tops) {
            if (rects != null && rects.length == 0) return this;
            Packed p = new Packed();
            p.start(above, tops);
            gather(dx, dy, p);
            if (p.n == 0) return EMPTY;
            float[] out = new float[p.n];
            for (int i = 0; i < p.n; i += N) System.arraycopy(p.a, p.n - N - i, out, i, N); // 後ろから集めた
            return rects != null && Arrays.equals(rects, out) ? this : new Space(out);
        }

        /** 詰めた並びの作業域（{@code above} より下に掛かる矩形を、後ろから集める）。 */
        static final class Packed {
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
            for (Space p = this; out.takes(p.top + oy, p.end() + oy); p = p.left) {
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
        float nextBottom(float y) {
            return nextBottom(0, y, Float.POSITIVE_INFINITY);
        }

        private float nextBottom(float oy, float y, float next) {
            for (Space p = this; p.end() + oy > y; p = p.left) {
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
        boolean intrudes(float y0, float y1) {
            float[] lr = {Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY};
            band(0, 0, y0, y1, lr);
            return lr[0] != Float.NEGATIVE_INFINITY || lr[1] != Float.POSITIVE_INFINITY;
        }

        /** 帯 {@code [y0, y1)} で使える {左端, 右端}（幅 {@code cw} の内容ボックス基準）。 */
        float[] available(float y0, float y1, float cw) {
            float[] lr = {0, cw};
            band(0, 0, y0, y1, lr);
            return lr;
        }

        /**
         * 帯 {@code [y0, y1)} に掛かる float で {@code lr}（{左端, 右端}）を狭める。幅の無い float は横を塞がず、{@code clear} と後の float の上端
         * だけに効く（Chrome と同じ。BX-345 ⑱）。
         */
        private void band(float ox, float oy, float y0, float y1, float[] lr) {
            for (Space p = this; p.end() + oy > y0; p = p.left) {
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
        float clearance(Clear c, boolean rtl) {
            if (c == null || c == Clear.NONE) return Float.NEGATIVE_INFINITY;
            if (c == Clear.BOTH) return end();
            return c == Clear.LEFT || (c == Clear.INLINE_START && !rtl) || (c == Clear.INLINE_END && rtl) ? leftEnd : rightEnd;
        }

        /** 新しい float の上端の下限（前の float の上端より上には置かない。float が無ければ -∞）。 */
        float lastTop() { return top; }

        /** 値等価（制約の鍵 {@link ConstraintSpace} と塊の鍵 {@link FlowEntry} に載る）。 */
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof Space sp && Arrays.equals(all(), sp.all());
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(all());
        }

        private float[] all() {
            return rects != null ? rects : packed(0, 0, Float.NEGATIVE_INFINITY, false).rects;
        }
    }

    /**
     * 行の並びが避ける・足す float の入力（{@link LineFloats}）: 除外領域 {@code space}（持ち主の内容ボックス基準）、行の並びの上端 {@code originY}、
     * 前回の float の断片を引く並び {@code cursor} と断片化の器の切れ目 {@code breaks}（どちらも無ければ null）、最初の行の頭に float があるか {@code here}
     * （{@link LineFloats#here}。行より先に置いた分）。
     */
    record Around(Space space, float originY, PriorFlow cursor, Breaks breaks, boolean here) {
        /** 避ける float も、断片化の器も無い（文字だけのブロックはほとんどこれ）。 */
        static final Around NONE = new Around(Space.EMPTY, 0, null, null, false);

        /** 前回の float {@code n} の断片（無ければ null）。 */
        LayoutFragment prior(BoxNode n) {
            return cursor == null ? null : cursor.find(n);
        }
    }

    /** 流れから外れて左右に寄る float か（流れの外の位置指定は除く。flex の項目では呼ばない）。 */
    static boolean is(BoxNode b) {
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
    static boolean right(Style st, boolean rtl) {
        FloatSide f = st.box.floatValue;
        return f == FloatSide.RIGHT || (f == FloatSide.INLINE_END && !rtl) || (f == FloatSide.INLINE_START && rtl);
    }

    /**
     * 断片化の器の切れ目（BX-309 ⑨。CSS Fragmentation 3 §4.4。float を置く流れの座標）: 最初の切れ目 {@code first}、そこから器の高さ {@code next} ごと。
     * {@code start} は今の器の上端（箱が器の先頭になければ負の無限）。器をまたぐ分けない float（{@code break-inside: avoid} か、最初の分けない中身が
     * またぐ）は、器の先頭でなければ次の器の上端へ送る。横の行は送った位置の float を避けて組み直す（行の再開の入力を作らず、箱の組みで行が決まる）。
     */
    record Breaks(float first, float next, float start) {
        /** 切れ目が無い（塊の鍵で「切れ目を見て、無かった」を表す。{@link FlowEntry#breaks}）。 */
        static final Breaks NONE = new Breaks(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY);

        /** 座標の原点を {@code dy} だけ下げた同じ切れ目。 */
        Breaks below(float dy) {
            return dy == 0 ? this : new Breaks(first - dy, next, start - dy);
        }

        /** 上端 {@code y}・外側の高さ {@code outerH}・最初の分けない中身の下端 {@code piece}（上端から）の float を置く上端。 */
        float push(float y, float outerH, float piece, boolean avoid) {
            float b = first, prev = start;
            for (int guard = 0; b <= y + EPS && guard < NestedRows.MAX_ROWS; guard++) {
                prev = b;
                b += next;
            }
            if (y + outerH <= b + EPS || y <= prev + EPS) return y; // 器に収まる・器の先頭（送り続けない）
            return (avoid && outerH <= next + EPS) || y + piece > b + EPS ? b : y;
        }
    }

    private static final float EPS = BreakRules.EPS;

    /** 置いた結果（{@code x}, {@code y} は内容ボックス基準の border-box の左上）と、足した後の除外領域。 */
    record Placed(LayoutFragment frag, float x, float y, Space space) { }

    /** 置く前の、整形した float の断片と余白。 */
    record Sized(LayoutFragment frag, BoxGeometry g) {
        /** margin-box の幅。 */
        float outerW() { return g.mL + frag.width + g.mR; }
    }

    /** float を縮小して合わせた幅で整形する（位置は {@link #place} が決める）。 */
    static Sized size(BoxNode box, float cw, float pctBase, LayoutFragment prior, LayoutSession s) {
        BoxGeometry g = new BoxGeometry(box.style, cw, s);
        float w = BoxSizing.fitContentWidth(box, g, cw, cw - g.mL - g.mR, MinMaxContext.of(pctBase), s);
        return new Sized(s.cache().layout(box, s.childSpace(box, cw, w, Float.NaN, pctBase, ConstraintSpace.FORMATTING_ROOT), prior, s), g);
    }

    /** 整形した float を、流れの位置 {@code flowY} 以降で入る所に置く。{@code br} は断片化の器の切れ目（無ければ null）。 */
    static Placed place(Sized z, Space space, float flowY, float cw, boolean rtl, Breaks br, LayoutSession s) {
        LayoutFragment f = z.frag();
        BoxGeometry g = z.g();
        Style st = f.box.style;
        float outerW = z.outerW(), outerH = g.mT + f.height + g.mB;
        boolean right = right(st, rtl);
        float y = Math.max(flowY, space.lastTop());
        Clear c = st.box.clear;
        if (c != null && c != Clear.NONE) y = Math.max(y, space.clearance(c, rtl));
        float[] av = fit(space, y, outerW, outerH, cw);
        y = av[2];
        if (br != null) {
            float pushed = br.push(y, outerH, g.mT + firstPiece(f, s), BreakRules.avoidsInside(st));
            if (pushed > y) {
                av = fit(space, pushed, outerW, outerH, cw);
                y = av[2];
            }
        }
        float x0 = right ? av[1] - outerW : av[0];
        Space added = space.add(right, x0, x0 + outerW, y, y + outerH);
        return new Placed(f, LayoutUnit.snap(x0 + g.mL), LayoutUnit.snap(y + g.mT), added);
    }

    /** {@code y} 以降で幅 {@code outerW} の float が横に入る {左端, 右端, 上端}（入らなければ次に float が終わる所まで下げる）。 */
    private static float[] fit(Space space, float y, float outerW, float outerH, float cw) {
        float[] av = space.available(y, y + Math.max(outerH, 0.01f), cw);
        for (int guard = 0; guard < 64 && av[1] - av[0] < outerW - 0.01f && !space.isEmpty(); guard++) {
            float next = space.nextBottom(y); // 入らない: 次に float が終わる所まで下げる
            if (next == Float.POSITIVE_INFINITY) break;
            y = next;
            av = space.available(y, y + Math.max(outerH, 0.01f), cw);
        }
        return new float[]{av[0], av[1], y};
    }

    /**
     * float の断片 {@code f} の最初の分けない中身の下端（border-box の上端から）: 最初の行、中身の無い箱は 0（高さで切れる）、分けない箱は全体。
     */
    private static float firstPiece(LayoutFragment f, LayoutSession s) {
        if (f.lines != null && f.lines.length > 0) return f.insetTop + f.lines[0].y() + f.lines[0].height();
        if (BreakRules.breakable(f, s) || BreakRules.fragmentable(f, s)) return f.insetTop;
        return f.height;
    }
}
