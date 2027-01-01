package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import org.jetbrains.annotations.ApiStatus;

/**
 * 描く前の部分木（{@link UI} の要素の関数・{@link UI#fragment}・{@link UI#text}・{@link UI#dynamic} が作る）。中身は不変で、同じ部分木を
 * 何度・何か所に描いてもよい。描くのは {@link UI#render} と {@link Mount#render} だけで、作った購読は描いた {@link Mount} が持つ。
 */
@ApiStatus.AvailableSince("2.0")
public abstract sealed class VNode permits ElementNode, TextNode, SignalText, DynamicNode, FragmentNode, DomNode {

    VNode() {}

    /** {@code doc} に節を作って {@code parent} の末尾へ足し、足した節を返す。購読は {@code scope} が持つ。 */
    abstract Placed mount(Document doc, Scope scope, Node parent);
}
