package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l3_layout.block_layout.BlockFlow;
import io.github.bulixengine.core.l3_layout.block_layout.OrthogonalFlow;
import io.github.bulixengine.core.l3_layout.block_layout.ReplacedFlow;
import io.github.bulixengine.core.l3_layout.flex_layout.FlexFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FormattingEngine;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.grid_layout.GridFlow;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.table_layout.TableFlow;

/**
 * 整形の種類から実装を選ぶ 1 か所（BX-419B）。流れの実装（ブロック・flex・グリッド・表・置換要素・書字方向の根）は互いを知らず、子は
 * {@link LayoutSession#engine} を通して組む。
 */
public final class FormattingEngines implements FormattingEngine.Choice {
    private static final FormattingEngines INSTANCE = new FormattingEngines();

    private FormattingEngines() { }
    /** 書体 {@code fonts} で組む、新しい実行文脈。 */
    public static LayoutSession session(FontResolver fonts) {
        return new LayoutSession(fonts, INSTANCE);
    }

    @Override
    public FormattingEngine of(FormattingKind kind) {
        return switch (kind) {
            case BLOCK -> BlockFlow.INSTANCE;
            case FLEX -> FlexFlow.INSTANCE;
            case GRID -> GridFlow.INSTANCE;
            case TABLE -> TableFlow.INSTANCE;
            case REPLACED -> ReplacedFlow.INSTANCE;
            case ORTHOGONAL -> OrthogonalFlow.INSTANCE;
        };
    }
}
