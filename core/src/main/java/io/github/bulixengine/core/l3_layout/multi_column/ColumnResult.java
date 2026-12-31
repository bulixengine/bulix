package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;

/**
 * 列に分けた結果（容器自身の行・子の並び・内容の高さ・列の間の線・断片化の器の切れ目〔{@link ColumnFlow}〕・組んだ中身の座標から
 * 列の座標への写し〔窓の上端・横・縦・列の最初の子の番号の 4 つ組。{@link ColumnMarks#map}〕・列をまたぐ流れの外の子孫を器の並びで分けた断片〔{@link OofSplit}。
 * border-box 基準。無ければ null〕）。
 */
public record ColumnResult(LineFragment[] lines, ChunkedFlow flow, float height, float[] rules, float[] breaks, float[] windows, PlacedFragment[] oof,
              float shortage) {

}
