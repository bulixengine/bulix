package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.dom.html_elements.CanvasBacking;
import io.github.bulixengine.core.l2_document.dom.html_elements.CanvasElement;

/** {@code <canvas>} の描く文脈の作り手（{@link CanvasBacking.Factory} の同梱の実装。{@code META-INF/services} で登録。BX-366B）。 */
public final class CanvasContexts implements CanvasBacking.Factory {
    @Override
    public CanvasBacking create(CanvasElement element) {
        return new CanvasContext2D(element);
    }
}
