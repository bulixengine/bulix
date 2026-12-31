package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import java.util.Arrays;
import java.util.function.Predicate;

/**
 * フレームの値 {@link RenderFrame} の、描かない節（BX-224。BX-365B で属性の名前から節の番号の集まりにした）: この節の要素が自分で塗る
 * 部品を描かない。節の錨（子の原点・層）と子の要素は描く。ホストがシーンを組み直さずに一部を省く口（公開の {@code View#render} の 3 つ目の
 * 引数。MOD の HUD はエンティティの上に描く要素を HUD に描かない）で、列を絞って渡す代わりに使う（絞った列にはシーンが無く、毎フレーム全面を
 * 描いていた）。
 *
 * <p>値で比べる（描画器は前のフレームと違えば全面を描く）。シーンの無いフレームでは何も除かない。</p>
 */
public final class ExcludedNodes {
    private final int[] nodes;

    private ExcludedNodes(int[] sortedUnique) {
        this.nodes = sortedUnique;
    }

    /** 節の番号 {@code nodeIds} を除く値（空なら null: 除くもの無し）。 */
    public static ExcludedNodes of(int... nodeIds) {
        if (nodeIds.length == 0) return null;
        int[] s = nodeIds.clone();
        Arrays.sort(s);
        int n = 0;
        for (int i = 0; i < s.length; i++) if (s[i] > 0 && (n == 0 || s[n - 1] != s[i])) s[n++] = s[i];
        return n == 0 ? null : new ExcludedNodes(n == s.length ? s : Arrays.copyOf(s, n));
    }

    /** 節 {@code nodeId} を除くか。 */
    public boolean contains(int nodeId) {
        return Arrays.binarySearch(nodes, nodeId) >= 0;
    }

    /** 描かない項目の述語。項目の持ち主は項目の鍵の節の番号（文字列の鍵なら親の節の鍵の番号）。 */
    public Predicate<PaintItem> items() {
        return it -> it.type() != ElementType.NODE && contains(ownerOf(it));
    }

    /** 項目 {@code it} の持ち主の節の番号（節の鍵から。文字列の鍵なら親の節の鍵から。分からなければ 0）。 */
    public static int ownerOf(PaintItem it) {
        long k = it.key();
        if (k == 0L || (k & io.github.bulixengine.core.l4_paint.paint_item.PaintKeys.STRING_KEY_BIT) != 0L) k = it.parentKey();
        return k == 0L || (k & io.github.bulixengine.core.l4_paint.paint_item.PaintKeys.STRING_KEY_BIT) != 0L ? 0
                : io.github.bulixengine.core.l4_paint.paint_item.PaintKeys.nodeHandleOf(k);
    }

    @Override
    public boolean equals(Object o) {
        return o == this || o instanceof ExcludedNodes e && Arrays.equals(nodes, e.nodes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(nodes);
    }

    @Override
    public String toString() {
        return "ExcludedNodes" + Arrays.toString(nodes);
    }
}
