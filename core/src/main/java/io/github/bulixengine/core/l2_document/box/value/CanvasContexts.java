package io.github.bulixengine.core.l2_document.box.value;

import io.github.bulixengine.core.l2_document.dom.node.CanvasBacking;
import io.github.bulixengine.core.l2_document.dom.node.CanvasElement;

/** {@code <canvas>} の描く文脈の作り手（{@link CanvasBacking.Factory} の同梱の実装。{@code META-INF/services} で登録。BX-366B）。 */
public final class CanvasContexts implements CanvasBacking.Factory {
    @Override
    public CanvasBacking create(CanvasElement element) {
        return new CanvasContext2D(element);
    }
}
