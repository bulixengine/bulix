package io.github.bulixengine.core.box;

import io.github.bulixengine.core.dom.node.CanvasBacking;
import io.github.bulixengine.core.dom.node.CanvasElement;

/** {@code <canvas>} の描く文脈の作り手（{@link CanvasBacking.Factory} の同梱の実装。{@code META-INF/services} で登録。M6f-7G-2）。 */
public final class CanvasContexts implements CanvasBacking.Factory {
    @Override
    public CanvasBacking create(CanvasElement element) {
        return new CanvasContext2D(element);
    }
}
