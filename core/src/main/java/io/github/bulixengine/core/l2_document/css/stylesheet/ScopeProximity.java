package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * {@code @scope} の近さ（scoping proximity。CSS Cascade 6 §6.6・§6.7。BX-318B）: 重要度・オリジン・層・詳細度が同じ宣言どうしは、出現順の前に、
 * 主語からスコープの根までの世代の数が少ない方が勝つ。スコープの外の宣言は近さが無限（いちばん弱い）。
 *
 * <p>規則の並び（{@link StyleSheet#rules} のカスケード順）は要素に依らないが、近さは要素ごとに決まるので、照合の後に要素に掛かる規則だけを
 * 並べ直す（{@code StyleResolver#match}。{@code @scope} の規則が当たった要素だけ）。</p>
 *
 * <p>何が壊れていたか: 以前は近さを比べず詳細度と出現順だけで決め、{@code .a} の中の {@code .b} の中の {@code p} に
 * {@code @scope (.b) { p { … } } @scope (.a) { p { … } }} の後の（遠い {@code .a} の）規則が勝っていた（WPT {@code scope-proximity}）。</p>
 */
public final class ScopeProximity {
    private ScopeProximity() {}

    /** 近さの無い（スコープの外の）規則。 */
    private static final int UNSCOPED = Integer.MAX_VALUE;

    /** {@code rules} の先頭 {@code count} 個（カスケード順）を、近さを詳細度の後・出現順の前に入れた順へ安定に並べ直す。 */
    public static void order(StyleRule[] rules, int count, HtmlNode node, StateLookup lookup) {
        int[] hops = new int[count];
        for (int i = 0; i < count; i++) hops[i] = hops(rules[i], node, lookup);
        // 挿入ソート（安定。掛かる規則は少なく、もとの順はほぼ保たれる）
        for (int i = 1; i < count; i++) {
            StyleRule r = rules[i];
            int h = hops[i];
            int j = i - 1;
            while (j >= 0 && weaker(r, h, rules[j], hops[j])) {
                rules[j + 1] = rules[j];
                hops[j + 1] = hops[j];
                j--;
            }
            rules[j + 1] = r;
            hops[j + 1] = h;
        }
    }

    /** {@code a}（近さ {@code ha}）が {@code b}（近さ {@code hb}）より弱いか（カスケードで先に重ねる）。同じなら偽（もとの順を保つ）。 */
    private static boolean weaker(StyleRule a, int ha, StyleRule b, int hb) {
        int c = a.specificity.compareTo(b.specificity);
        if (c != 0) return c < 0;
        return ha > hb; // 世代の数が多い（遠い）方が弱い
    }

    /** 主語 {@code node}（自分を含む）から、規則の根のセレクタに当たる最も近い祖先までの世代の数。 */
    static int hops(StyleRule rule, HtmlNode node, StateLookup lookup) {
        Selector root = rule.scopeRoot;
        if (root == null) return UNSCOPED;
        int k = 0;
        for (HtmlNode cur = node; cur != null; cur = cur.parent(), k++) {
            if (cur.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT && root.matches(cur, lookup)) return k;
        }
        return UNSCOPED;
    }
}
