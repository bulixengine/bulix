package io.github.bulixengine.core.dom.node;

/**
 * レイアウトや位置が確定するたびに呼ばれる内部の購読口（{@link HtmlDocument#addLayoutObserver}）。{@link DomResizeObserver} と
 * {@link DomIntersectionObserver} が使う（M6f-3A で公開の Document から外した）。
 */
@FunctionalInterface
public interface LayoutObserver {
    void layoutUpdated();
}
