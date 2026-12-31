package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;

/**
 * 整形コンテキストの SPI（Engine v3 BX-170。計画書 §3.4）。状態を持たない純粋な変換で、実装は不変の単一実例。
 *
 * <p>{@code prior} は同じ DOM の節の前回（または同じフレームの別パス）の断片で、子のキャッシュの候補を引くためだけに使う
 * （照合は子ごとに {@code box ==} と制約の値等価で行う）。無ければ null。</p>
 */
public interface FormattingEngine {

    /** {@code node} を {@code space} で整形する。 */
    LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession session);

    /** 内在サイズ（border-box の {@code min-content} / {@code max-content} 幅）。 */
    MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession session);

    /** 整形の種類から実装を選ぶ口（{@code FormattingEngines}。実装を知るのは根だけ）。 */
    interface Choice {
        FormattingEngine of(FormattingKind kind);
    }
}
