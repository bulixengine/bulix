package io.github.bulixengine.core.l2_document.dom.tree_observers;

import java.util.List;

/**
 * レイアウトや位置が確定するたびに知らせを受ける観測者（{@link DomResizeObserver}・{@link DomIntersectionObserver}。{@link LayoutObservers} が呼ぶ）。
 */
interface LayoutObserver {
    /** この観測者の観測。 */
    Observations observations();

    /** 文書のレイアウトが確定した。{@code here} はその文書の節の観測。 */
    void layoutUpdated(List<Observations.Observation> here);

    /** 観測者の種類の名前（例外の報告に添える。例 {@code ResizeObserver}）。 */
    String kind();
}
