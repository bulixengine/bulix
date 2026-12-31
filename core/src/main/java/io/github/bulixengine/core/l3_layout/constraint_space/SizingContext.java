package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 寸法の計算（{@link BoxGeometry}・{@link BoxSizing}）が、組んでいる途中の文脈から読むもの（BX-419B）: 書字方向と、箱の内在サイズだけ。書体・
 * 断片の記憶は見せない。
 */
public interface SizingContext {
    /** 今組んでいる流れの書字方向（{@code WritingModes} の定数）。 */
    int writingMode();

    /** 箱 {@code box} の内在サイズ（border-box。1 層メモを通る）。 */
    MinMaxSizes minMax(BoxNode box, MinMaxContext ctx);
}
