package io.github.bulixengine.core.l2_document.css.element_state;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.IdentityHashMap;

/**
 * 1 回のスタイル計算（箱の木の組み立て 1 回）の間だけ持つ、兄弟を対象にする {@code :has()} の作業域（BX-334）。
 *
 * <p>単純な {@code :has(~ X)}（後続の兄弟のどれかが X）は、同じ親の先行する兄弟を何個も照合し直すと、それぞれが後ろの兄弟を調べて兄弟の数の
 * 二乗になる。X に一致する最後の子の位置を、同じ親・同じ相対セレクタにつき後ろから 1 度だけ調べて覚え、持ち主の答えは「その位置が持ち主より
 * 後ろか」で出す（現在の要素自身は含めない）。組み立ての間は DOM も対話状態も変わらないので、答えは組み立ての中で変わらない。組み立ての
 * 終わりに捨てる（フレームをまたいで持たない）。</p>
 */
public final class SiblingHasScan {
    /** まだ調べていない印（{@link #lastMatch}）。 */
    public static final int UNKNOWN = Integer.MIN_VALUE;

    /** 相対セレクタ（同一性）→ 親 → X に一致する最後の子の位置（無ければ -1）。 */
    /** 覚えた位置（初めて覚えるときに作る。兄弟の {@code :has()} が無い文書の組み立てでは作らない）。 */
    private IdentityHashMap<Object, IdentityHashMap<HtmlNode, int[]>> last;
    private long visits;

    /** 親 {@code parent} の子のうち、相対セレクタ {@code relative} の主語に一致する最後の子の位置（{@link HtmlNode#indexInParent}）。未調査なら {@link #UNKNOWN}。 */
    public int lastMatch(Object relative, HtmlNode parent) {
        IdentityHashMap<HtmlNode, int[]> byParent = last == null ? null : last.get(relative);
        int[] at = byParent == null ? null : byParent.get(parent);
        return at == null ? UNKNOWN : at[0];
    }

    /** {@link #lastMatch} の答えを覚える。 */
    public void remember(Object relative, HtmlNode parent, int index) {
        if (last == null) last = new IdentityHashMap<>();
        last.computeIfAbsent(relative, k -> new IdentityHashMap<>()).put(parent, new int[]{index});
    }

    /** 候補を 1 つ調べた（計算量の試験が読む数。この作業域の寿命の間だけ）。 */
    public void visit() {
        visits++;
    }

    /** 調べた候補の数。 */
    public long visits() {
        return visits;
    }
}
