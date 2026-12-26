package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.model.CssKeywords.Clear;
import io.github.bulixengine.core.css.model.CssKeywords.FloatSide;
import io.github.bulixengine.core.kernel.LayoutUnit;

import java.util.Arrays;

/**
 * float（Engine v3 M2b-1）。float の除外領域（{@link Space}）と配置。
 *
 * <p>同じ容器の中の float を左右に積み（入らなければ下へ）、{@code clear} で後ろの箱を下げ、インラインの行が float を避ける。
 * 除外領域は同じ BFC の中で共有する（CSS 2.2 §9.5）: 親は独立した整形コンテキストを作らないブロックの子へ、その子の上端より下に掛かる
 * 矩形を {@link ConstraintSpace#exclusions} に相対座標で渡し（掛からない子は {@link Space#EMPTY} で鍵を変えない）、子が置いた float は
 * 子の断片の {@link LayoutFragment#floatsOut} で親へ返り、後ろの兄弟が避ける。独立した整形コンテキストの根は float を含んで高さを決め、
 * 外の float とは重ならずに横に縮むか、入らなければ下がる（{@link BlockFlow}）。文字の中の float は行を組む側が置く（{@link LineFloats}）。</p>
 */
final class Floats {
    private Floats() { }

    /** 置いた float の margin-box の矩形の不変の列（容器の内容ボックス基準）。 */
    static final class Space {
        static final Space EMPTY = new Space(new float[0][]);
        /** {左なら 0 / 右なら 1, x0, x1, y0, y1}。 */
        private final float[][] rects;

        private Space(float[][] rects) {
            this.rects = rects;
        }

        boolean isEmpty() { return rects.length == 0; }

        int size() { return rects.length; }

        /** 原点を {@code (dx, dy)} だけ動かした座標での同じ領域（{@code y1 <= 0} になる、上に抜けた矩形は落とす）。 */
        Space translate(float dx, float dy) {
            if (rects.length == 0 || (dx == 0 && dy == 0)) return this;
            float[][] out = new float[rects.length][];
            int n = 0;
            for (float[] f : rects) {
                if (f[4] + dy <= 0) continue;
                out[n++] = new float[]{f[0], f[1] + dx, f[2] + dx, f[3] + dy, f[4] + dy};
            }
            return n == 0 ? EMPTY : new Space(n == out.length ? out : Arrays.copyOf(out, n));
        }

        /** {@code from} 番目以降の矩形（子が足した分）。 */
        Space suffix(int from) {
            return from >= rects.length ? EMPTY : from == 0 ? this : new Space(Arrays.copyOfRange(rects, from, rects.length));
        }

        /** {@code o} の矩形を後ろに足した領域。 */
        Space merge(Space o) {
            if (o.rects.length == 0) return this;
            if (rects.length == 0) return o;
            float[][] r = Arrays.copyOf(rects, rects.length + o.rects.length);
            System.arraycopy(o.rects, 0, r, rects.length, o.rects.length);
            return new Space(r);
        }

        /** {@code y} より下で最初に float が終わる位置（無ければ +∞）。 */
        float nextBottom(float y) {
            float next = Float.POSITIVE_INFINITY;
            for (float[] f : rects) if (f[4] > y && wide(f)) next = Math.min(next, f[4]);
            return next;
        }

        /** 帯 {@code [y0, y1)} に掛かる float があるか。 */
        boolean intrudes(float y0, float y1) {
            for (float[] f : rects) if (f[4] > y0 && f[3] < y1 && wide(f)) return true;
            return false;
        }

        /** 行と箱が避ける float か（幅の無い float は横を塞がず、{@code clear} と後の float の上端だけに効く。Chrome と同じ。M8-16 ⑱）。 */
        private static boolean wide(float[] f) {
            return f[2] > f[1];
        }

        /** 値等価（制約の鍵 {@link ConstraintSpace} に載る）。 */
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof Space sp && Arrays.deepEquals(rects, sp.rects);
        }

        @Override
        public int hashCode() {
            return Arrays.deepHashCode(rects);
        }

        Space add(boolean right, float x0, float x1, float y0, float y1) {
            float[][] r = Arrays.copyOf(rects, rects.length + 1);
            r[rects.length] = new float[]{right ? 1 : 0, x0, x1, y0, y1};
            return new Space(r);
        }

        /** 帯 {@code [y0, y1)} で使える {左端, 右端}（幅 {@code cw} の内容ボックス基準）。 */
        float[] available(float y0, float y1, float cw) {
            float l = 0, r = cw;
            for (float[] f : rects) {
                if (f[4] <= y0 || f[3] >= y1 || !wide(f)) continue;
                if (f[0] == 0) l = Math.max(l, f[2]);
                else r = Math.min(r, f[1]);
            }
            return new float[]{l, r};
        }

        /**
         * {@code clear} の後に箱の上端が来られる位置（その側の float の下端の最大。無ければ -∞）。{@code inline-start}・{@code inline-end} は
         * 包含ブロックの向き {@code rtl} で行の左・右へ写す（M8-2。CSS Logical 1 §2.3）。
         */
        float clearance(Clear c, boolean rtl) {
            if (c == null || c == Clear.NONE) return Float.NEGATIVE_INFINITY;
            boolean both = c == Clear.BOTH;
            boolean wantLeft = c == Clear.LEFT || (c == Clear.INLINE_START && !rtl) || (c == Clear.INLINE_END && rtl);
            float y = Float.NEGATIVE_INFINITY;
            for (float[] f : rects) {
                if (both || (f[0] == 0) == wantLeft) y = Math.max(y, f[4]);
            }
            return y;
        }

        /** 一番下の float の下端（無ければ 0）。 */
        float bottom() {
            float y = 0;
            for (float[] f : rects) y = Math.max(y, f[4]);
            return y;
        }

        /** 新しい float の上端の下限（前の float の上端より上には置かない。float が無ければ -∞）。 */
        float lastTop() {
            float y = Float.NEGATIVE_INFINITY;
            for (float[] f : rects) y = Math.max(y, f[3]);
            return y;
        }
    }

    /**
     * 行の並びが避ける・足す float の入力（{@link LineFloats}）: 除外領域 {@code space}（持ち主の内容ボックス基準）、行の並びの上端 {@code originY}、
     * 前回の float の断片を引く並び {@code cursor} と断片化の器の切れ目 {@code breaks}（どちらも無ければ null）。
     */
    record Around(Space space, float originY, BlockFlow.Cursor cursor, Breaks breaks) {
        /** 避ける float も、断片化の器も無い（文字だけのブロックはほとんどこれ）。 */
        static final Around NONE = new Around(Space.EMPTY, 0, null, null);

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
     * 行の右（line-right）へ寄る float か。{@code inline-start}・{@code inline-end} は包含ブロックの向き {@code rtl} で写す（M8-2。rtl の
     * {@code inline-start} は右）。縦書きの流れでは行の左右は物理の上下（{@code left} は行の左。CSS Writing Modes 4 §6.4）。
     */
    static boolean right(Style st, boolean rtl) {
        FloatSide f = st.box.floatValue;
        return f == FloatSide.RIGHT || (f == FloatSide.INLINE_END && !rtl) || (f == FloatSide.INLINE_START && rtl);
    }

    /**
     * 断片化の器の切れ目（M8-7 ⑨。CSS Fragmentation 3 §4.4。float を置く流れの座標）: 最初の切れ目 {@code first}、そこから器の高さ {@code next} ごと。
     * {@code start} は今の器の上端（箱が器の先頭になければ負の無限）。器をまたぐ分けない float（{@code break-inside: avoid} か、最初の分けない中身が
     * またぐ）は、器の先頭でなければ次の器の上端へ送る。横の行は送った位置の float を避けて組み直す（行の再開の入力を作らず、箱の組みで行が決まる）。
     */
    record Breaks(float first, float next, float start) {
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
