package io.github.bulixengine.core.l4_paint.port;

import io.github.bulixengine.core.l1_base.scene3d.value.PanelFace;

/** 3D の板に貼る文書の絵を、3D を描く側が引く口。1 枚の窓を描く間だけ使う。 */
@FunctionalInterface
public interface PanelPixels {
    /** 板の絵を描かない（板は透明）。 */
    PanelPixels NONE = panel -> PanelImage.EMPTY;

    /** 板 {@code panel} の今の絵（まだ無ければ {@link PanelImage#EMPTY}）。 */
    PanelImage image(PanelFace panel);
}
