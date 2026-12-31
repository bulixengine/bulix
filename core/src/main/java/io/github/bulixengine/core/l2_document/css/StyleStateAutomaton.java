package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 対話状態（:hover / :active / :focus*）の AOT 解析: 要素にマッチし得る規則から、結果を変え得る状態ビットの集合を求める
 * （{@link #interactiveMask}。シートの全規則ではなく {@link StyleSheet#interactiveRules()}〈対話規則だけ〉を見る）。
 * 状態の組み合わせごとの算出スタイルの表（{@code StateTable}）は本番に繋がっておらず消した（2026-12-03）。
 */
public final class StyleStateAutomaton {
    private StyleStateAutomaton() {}

    /**
     * {@code node} の対話状態によって照合結果が変わり得る {@link ElementState} のビット集合。0 なら状態に依存しない。
     * セレクタの左側（祖先・先行する兄弟）は状態を無視して照合する（保守的）。
     */
    public static int interactiveMask(HtmlNode node, StyleSheet sheet) {
        if (node == null || sheet == null) return 0;
        int mask = 0;
        for (var rule : sheet.interactiveRules()) {
            var selector = rule.parsedSelector();
            var compounds = selector.compounds();
            for (int i = 0; i < compounds.size(); i++) {
                int m = compounds.get(i).dependentStateMask() & ElementState.INTERACTIVE_MASK;
                if (m != 0 && (mask & m) != m && SelectorMatcher.matchesPrefixIgnoringState(selector, i, node)) {
                    mask |= m;
                }
            }
        }
        return mask;
    }
}
