package io.github.bulixengine.core.l3_layout.flow_placement;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Clear;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatBreaks;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;


/**
 * float（Engine v3 BX-181）。float の除外領域（{@link FloatSpace}）と配置。
 *
 * <p>同じ容器の中の float を左右に積み（入らなければ下へ）、{@code clear} で後ろの箱を下げ、インラインの行が float を避ける。
 * 除外領域は同じ BFC の中で共有する（CSS 2.2 §9.5）: 親は独立した整形コンテキストを作らないブロックの子へ、その子の上端より下に掛かる
 * 矩形を {@link ConstraintSpace#exclusions} に相対座標で渡し（掛からない子は {@link FloatSpace#EMPTY} で鍵を変えない）、子が置いた float は
 * 子の断片の {@link LayoutFragment#floatsOut} で親へ返り、後ろの兄弟が避ける。独立した整形コンテキストの根は float を含んで高さを決め、
 * 外の float とは重ならずに横に縮むか、入らなければ下がる（{@code BlockFlow}）。文字の中の float は行を組む側が置く（{@code LineFloats}）。</p>
 */
public final class Floats {
    private Floats() { }

    /**
     * 行の並びが避ける・足す float の入力（{@code LineFloats}）: 除外領域 {@code space}（持ち主の内容ボックス基準）、行の並びの上端 {@code originY}、
     * 前回の float の断片を引く並び {@code cursor} と断片化の器の切れ目 {@code breaks}（どちらも無ければ null）、最初の行の頭に float があるか {@code here}
     * （{@code LineFloats#here}。行より先に置いた分）。
     */
    public record Around(FloatSpace space, float originY, PriorFlow cursor, FloatBreaks breaks, boolean here) {
        /** 避ける float も、断片化の器も無い（文字だけのブロックはほとんどこれ）。 */
        public static final Around NONE = new Around(FloatSpace.EMPTY, 0, null, null, false);

        /** 前回の float {@code n} の断片（無ければ null）。 */
        public LayoutFragment prior(BoxNode n) {
            return cursor == null ? null : cursor.find(n);
        }
    }

    /** 置いた結果（{@code x}, {@code y} は内容ボックス基準の border-box の左上）と、足した後の除外領域。 */
    public record Placed(LayoutFragment frag, float x, float y, FloatSpace space) { }

    /** 置く前の、整形した float の断片と余白。 */
    public record Sized(LayoutFragment frag, BoxGeometry g) {
        /** margin-box の幅。 */
        public float outerW() { return g.mL + frag.width + g.mR; }
    }

    /** float を縮小して合わせた幅で整形する（位置は {@link #place} が決める）。 */
    public static Sized size(BoxNode box, float cw, float pctBase, LayoutFragment prior, LayoutSession s) {
        BoxGeometry g = new BoxGeometry(box.style, cw, s);
        float w = BoxSizing.fitContentWidth(box, g, cw, cw - g.mL - g.mR, MinMaxContext.of(pctBase), s);
        return new Sized(s.cache().layout(box, s.childSpace(box, cw, w, Float.NaN, pctBase, ConstraintSpace.FORMATTING_ROOT), prior, s), g);
    }

    /** 整形した float を、流れの位置 {@code flowY} 以降で入る所に置く。{@code br} は断片化の器の切れ目（無ければ null）。 */
    public static Placed place(Sized z, FloatSpace space, float flowY, float cw, boolean rtl, FloatBreaks br, LayoutSession s) {
        LayoutFragment f = z.frag();
        BoxGeometry g = z.g();
        Style st = f.box.style;
        float outerW = z.outerW(), outerH = g.mT + f.height + g.mB;
        boolean right = FloatSpace.right(st, rtl);
        float y = Math.max(flowY, space.lastTop());
        Clear c = st.box.clear;
        if (c != null && c != Clear.NONE) y = Math.max(y, space.clearance(c, rtl));
        float[] av = fit(space, y, outerW, outerH, cw);
        y = av[2];
        if (br != null) {
            float pushed = br.push(y, outerH, g.mT + firstPiece(f, s), BreakRules.avoidsInside(st));
            if (pushed > y) {
                av = fit(space, pushed, outerW, outerH, cw);
                y = av[2];
            }
        }
        float x0 = right ? av[1] - outerW : av[0];
        FloatSpace added = space.add(right, x0, x0 + outerW, y, y + outerH);
        return new Placed(f, LayoutUnit.snap(x0 + g.mL), LayoutUnit.snap(y + g.mT), added);
    }

    /** {@code y} 以降で幅 {@code outerW} の float が横に入る {左端, 右端, 上端}（入らなければ次に float が終わる所まで下げる）。 */
    private static float[] fit(FloatSpace space, float y, float outerW, float outerH, float cw) {
        float[] av = space.available(y, y + Math.max(outerH, 0.01f), cw);
        for (int guard = 0; guard < 64 && av[1] - av[0] < outerW - 0.01f && !space.isEmpty(); guard++) {
            float next = space.nextBottom(y); // 入らない: 次に float が終わる所まで下げる
            if (next == Float.POSITIVE_INFINITY) break;
            y = next;
            av = space.available(y, y + Math.max(outerH, 0.01f), cw);
        }
        return new float[]{av[0], av[1], y};
    }

    /**
     * float の断片 {@code f} の最初の分けない中身の下端（border-box の上端から）: 最初の行、中身の無い箱は 0（高さで切れる）、分けない箱は全体。
     */
    private static float firstPiece(LayoutFragment f, LayoutSession s) {
        if (f.lines != null && f.lines.length > 0) return f.insetTop + f.lines[0].y() + f.lines[0].height();
        if (BreakRules.breakable(f, s) || BreakRules.fragmentable(f, s)) return f.insetTop;
        return f.height;
    }
}
