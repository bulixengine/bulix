package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;

/**
 * {@link DocumentState} のうち、疑似クラス状態（{@link StateLookup}）と算出スタイルから導ける部分の既定の実装。
 * {@link InteractionState} が実装する（ノード側の口 {@code DocumentState} は算出スタイルの型を知らない）。
 */
public interface StyledDocumentState extends DocumentState, StateLookup {
    /** ノードの算出スタイル（未算出なら null）。 */
    ComputedStyle computedStyleOf(HtmlNode node);

    @Override
    default boolean isModal(HtmlNode node) {
        return stateOf(node).modal();
    }

    @Override
    default boolean isPopoverOpen(HtmlNode node) {
        return stateOf(node).popoverOpen();
    }

    @Override
    default CSSStyleDeclaration computedStyle(HtmlNode node, LayoutQuery query) {
        return new ComputedStyleDeclaration(node != null ? computedStyleOf(node) : null, node, node != null ? query : null);
    }
}
