package io.github.bulixengine.core.dom.node;

/**
 * レイアウトや位置が確定するたびに呼ばれる内部の購読口（{@link HtmlDocument#addLayoutObserver}）。{@link DomResizeObserver} と
 * {@link DomIntersectionObserver} が使う（M6f-3A で公開の Document から外した）。
 */
public interface LayoutObserver {
    void layoutUpdated();

    /** 観測者の種類の名前（例外の報告に添える。例 {@code ResizeObserver}）。 */
    String kind();
}
