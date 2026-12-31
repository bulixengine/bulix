package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;

/**
 * 段組の列をまたぐ float を子に持つ箱を、列の器を受けて組み直す（BX-309 ⑨。CSS Fragmentation 3 §4.4・CSS 2.2 §9.5.1）。上から組む歩き手
 * （{@link Fragmenter}）は、子の流れに列の下端をまたぐ float を持つブロックに当たると、今の列の残りと列の高さを断片化の器（{@link Fragmentainer}）に
 * して箱を組み直させる。箱は器をまたぐ分けない float を次の器の上端へ送り（{@code FloatBreaks}）、横の行と後ろの中身は送った位置の float を
 * 避けて組み直される（今の列の残りは float の無い幅で、次の列の行は float の横で）。行の再開の入力（{@code InlineBreakToken}）は作らない:
 * 行の形は箱の組みが器の切れ目から決め、歩き手は組み直した断片の行を区切りで分ける。
 *
 * <p>組み直した断片は箱の続きの再開の入力（{@link BlockBreakToken#as}）に持ち、次の列はそれを歩く。入れ子の段組（{@link NestedRows}）と同じく、
 * 組み直しは箱を器つきの制約で整形するだけで、中身の子は全体の断片から引く。</p>
 */
final class FloatPush {
    private static final float EPS = Fragmentainer.EPS;

    private FloatPush() {
    }

    /**
     * 列の座標の上端 {@code top} から始まる子 {@code c} を、列の下端 {@code limit}・新しい列の高さ {@code fresh} の器で組み直した断片（組み直さなければ
     * {@code c}）。{@code atStart} は子が列の先頭にあるか。
     */
    static LayoutFragment relaid(LayoutFragment c, float top, float limit, float fresh, boolean atStart, LayoutSession s) {
        if (c.box == null || c.flow == null || c.space.extras != null || !(top < limit - EPS)) return c; // 箱が収まっても float だけがまたぐことがある
        // 子に float の無い箱は流れを歩かない（インラインの中の float は hasBlockInInline）
        if (!(c.box.flow.hasFloat() || c.box.flow.hasBlockInInline()) || !Float.isFinite(limit) || !Float.isFinite(fresh)) return c;
        if (Columns.declared(c.box.style)) return c;
        if (FormattingKind.of(c.box, s.writingMode()) != FormattingKind.BLOCK || !crosses(c, top, limit)) return c;
        Fragmentainer fr = new Fragmentainer(LayoutUnit.snap(limit - top), LayoutUnit.snap(Math.max(fresh, 1)), atStart);
        return s.cache().layout(c.box, c.space.withFragmentainer(fr), c, s);
    }

    /** 子の流れのどれかの float が列の下端 {@code limit} をまたぐか（箱の上端が列の座標 {@code top}）。 */
    private static boolean crosses(LayoutFragment c, float top, float limit) {
        ChunkedFlow fl = c.flow;
        float base = top + c.insetTop;
        for (int k = 0; k < fl.chunks.length; k++) {
            FlowChunk ch = fl.chunks[k];
            for (int i = 0; i < ch.frags.length; i++) {
                LayoutFragment f = ch.frags[i];
                if (f.box == null || !FloatSpace.isFloat(f.box)) continue;
                float y = base + fl.y(k, i);
                if (y < limit - EPS && y + f.height > limit + EPS) return true;
            }
        }
        return false;
    }
}
