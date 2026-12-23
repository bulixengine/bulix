package io.github.bulixengine.core.paint.port;

import io.github.bulixengine.core.scene3d.PanelPart;

/** 3D の板（{@code <ui-panel-3d>}）に貼る文書の絵を、3D を描く側が引く口。1 つの世界を描く間だけ使う。 */
@FunctionalInterface
public interface PanelPixels {
    /** 板の絵を描かない（板は透明）。 */
    PanelPixels NONE = panel -> PanelImage.EMPTY;

    /** 板 {@code panel} の今の絵（まだ無ければ {@link PanelImage#EMPTY}）。 */
    PanelImage image(PanelPart panel);
}
