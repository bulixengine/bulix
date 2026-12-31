package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import java.util.IdentityHashMap;

/**
 * 1 つの列（器）を組み終えた位置: 中断した箱ごとの再開の入力（{@link BlockBreakToken}）を、箱の全体の断片の参照で引く（BX-309 ⑧）。印の無い箱は、
 * 親の再開の位置より上にあれば終わっていて、下にあればまだ始まっていない。1 回の段組の組みの中だけで使う（断片を鍵にするが、フレームを
 * またいで持たない）。
 */
final class BreakTokens {
    private final IdentityHashMap<LayoutFragment, BlockBreakToken> boxes = new IdentityHashMap<>();

    BlockBreakToken of(LayoutFragment f) {
        return boxes.get(f);
    }

    void put(LayoutFragment f, BlockBreakToken t) {
        boxes.put(f, t);
    }

    BlockBreakToken remove(LayoutFragment f) {
        return boxes.remove(f);
    }

    boolean isEmpty() {
        return boxes.isEmpty();
    }
}
