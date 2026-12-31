package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 1 つの型付きスタイル群が持つ {@code calc()} 等の式の表（不変）。{@link CssLength} の {@code CALC} は、この表の添字を持つ。
 * 式を 1 つも持たない群は共有の {@link #EMPTY} を指す（大半の要素）。プロセス共通の式表は持たない。
 */
public final class CssExprs {
    public static final CssExprs EMPTY = new CssExprs(new LengthResolver.CompiledLength[0]);

    private final LengthResolver.CompiledLength[] exprs;
    /** 式が {@code anchor()}・{@code anchor-size()} だけのときの値（同じ添字。無ければ null。表を作るときに 1 回だけ読む。BX-326 ④）。 */
    private final AnchorFunction[] anchors;

    private CssExprs(LengthResolver.CompiledLength[] exprs) {
        this.exprs = exprs;
        AnchorFunction[] a = null;
        for (int i = 0; i < exprs.length; i++) {
            AnchorFunction f = AnchorFunction.parse(exprs[i].raw());
            if (f == null) continue;
            if (a == null) a = new AnchorFunction[exprs.length];
            a[i] = f;
        }
        this.anchors = a;
    }

    LengthResolver.CompiledLength get(int index) {
        return exprs[index];
    }

    /** {@code calc} 値（{@link CssLength#isCalc}）の式の原文。 */
    public String raw(long calc) {
        return exprs[io.github.bulixengine.core.l1_base.primitives.css_units.PackedCssValue.payload(calc)].raw();
    }

    /** {@code calc} 値（{@link CssLength#isCalc}）が {@code anchor()}・{@code anchor-size()} だけなら、その値（それ以外・式でなければ null）。 */
    public AnchorFunction anchor(long len) {
        if (anchors == null || !CssLength.isCalc(len)) return null;
        return anchors[io.github.bulixengine.core.l1_base.primitives.css_units.PackedCssValue.payload(len)];
    }

    public int size() {
        return exprs.length;
    }

    /** 値等価: 同じ位置に同じ式の文字列が並ぶ。 */
    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof CssExprs o) || o.exprs.length != exprs.length) return false;
        for (int i = 0; i < exprs.length; i++) {
            if (!exprs[i].raw().equals(o.exprs[i].raw())) return false;
        }
        return true;
    }

    @Override
    public int hashCode() {
        int h = exprs.length;
        for (LengthResolver.CompiledLength c : exprs) h = h * 31 + c.raw().hashCode();
        return h;
    }

    @Override
    public String toString() {
        return Arrays.toString(Arrays.stream(exprs).map(LengthResolver.CompiledLength::raw).toArray());
    }

    /** 群の構築中だけ使う、式を集める入れ物。 */
    public static final class Builder {
        private List<LengthResolver.CompiledLength> list;

        int add(LengthResolver.CompiledLength c) {
            if (list == null) list = new ArrayList<>(2);
            list.add(c);
            return list.size() - 1;
        }

        /** 最後に足した式（無ければ null）。 */
        public LengthResolver.CompiledLength last() {
            return list == null ? null : list.getLast();
        }

        public CssExprs build() {
            return list == null ? EMPTY : new CssExprs(list.toArray(new LengthResolver.CompiledLength[0]));
        }
    }
}
