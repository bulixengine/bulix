package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import java.util.ArrayList;
import java.util.List;

/**
 * 今の行に置いた原子（{@code InlineLineBuilder} の作業域。最初の原子で作るので、文字だけの段落は持たない）。
 */
public final class LineAtoms {
    /** {@link #at} の、余白の箱の左端・幅と、前の畳んだ空白の始まり（無ければ NaN）・幅（{@code text-overflow} が読む。BX-345 ㉒）。 */
    public static final int OUTER_X = 9, OUTER_W = 10, GAP_X = 11, GAP_W = 12;

    public final List<LayoutFragment> frag = new ArrayList<>();
    /**
     * 原子の置き場所: {x, ascent, marginTop, 揃え, 外側の高さ, 揃えの部分木, 根からの持ち上げ, 相対位置の dx, dy} と、{@link #OUTER_X} からの 4 つ。
     */
    public final List<float[]> at = new ArrayList<>();
    /**
     * 中に未解決の流れの外の箱（{@link LayoutFragment#pending}）を持つ原子（無ければ null）。行を閉じて原子の位置（双方向の並べ替え・揃え・
     * ベースライン・相対位置の後）が決まってから、行の持ち主へ一度だけ渡す（決定 DD・BX-332。原子を測る間・折り返しを試す間は登録しない）。
     */
    List<InlineSpans.AtomOof> oof;

    public List<InlineSpans.AtomOof> oof() { return oof; }

    /** 原子 {@code f} を足す。 */
    public void add(LayoutFragment f, float[] place) {
        frag.add(f);
        at.add(place);
    }

    /** 次に足す原子の中の流れの外の箱を覚える（{@code registered} は行の持ち主が登録した直接の流れの外の箱の数）。 */
    public void holdsOof(int registered, InlineSpans.Open owner) {
        if (oof == null) oof = new ArrayList<>(2);
        oof.add(new InlineSpans.AtomOof(frag.size(), registered, owner));
    }

    /** 行を閉じた。 */
    public void clear() {
        frag.clear();
        at.clear();
        oof = null;
    }

    /** 組んだ原子 1 つ: 断片・余白・margin-box の幅と高さ・上端から行に揃えるベースラインまで。 */
    public record Measured(LayoutFragment frag, BoxGeometry g, float outerW, float outerH, float above) { }

    /**
     * 原子 {@code n} を組む（{@code prior} は前回の断片）。幅は指定の幅か、縮小して合わせた幅（{@code min(max(min-content, 使える幅), max-content)}）。
     * ベースラインが無ければ余白の箱から合成する（{@code central} は行の主なベースラインが中央か）。
     */
    public static Measured measure(BoxNode n, float availW, float pctH, LayoutFragment prior, boolean central, LayoutSession s) {
        Style cs = n.style;
        BoxGeometry g = new BoxGeometry(cs, availW, s);
        float avail = availW - g.mL - g.mR;
        // 幅が auto の 3D の場面と比だけの SVG は使える幅いっぱい（幅は置換要素の整形が決める: 指定の高さ・min/max-height を比で幅へ移す分も
        // 含めて。BX-323B ②）、それ以外は縮小して合わせる
        float w = FormattingKind.replaced(n) && n.replaced().fillsWidth() && Float.isNaN(g.specifiedWidth(n, availW, avail, MinMaxContext.of(pctH), s))
                ? Float.NaN
                : BoxSizing.fitContentWidth(n, g, availW, avail, MinMaxContext.of(pctH), s);
        ConstraintSpace space = s.childSpace(n, availW, w, Float.NaN, pctH, ConstraintSpace.FORMATTING_ROOT);
        LayoutFragment f = s.cache().layout(n, space, prior, s);
        float outerW = g.mL + f.width + g.mR;
        // inline-block は最後の行・inline-flex は最初の行のベースライン。無い原子（スクロールコンテナの inline-block・直交する原子・種類が
        // 行と違う原子を含む）は余白の箱の下の端、中央のベースラインの行（BX-307B）なら真ん中で合成する（CSS Inline 3 §4.1.3・Baselines）。
        // 切り抜くだけの箱（overflow: clip・contain: paint）はベースラインを持ち続ける（CSS Overflow 3 §3・CSS Contain 2 §3.3）
        float b = n.kind == BoxKind.INLINE_BLOCK && cs.facts.scrollContainer ? Float.NaN
                : Baselines.of(f, n.kind == BoxKind.INLINE_FLEX || n.kind == BoxKind.INLINE_GRID, central);
        float outerH = g.mT + f.height + g.mB;
        float above = Float.isNaN(b) ? Baselines.synthesize(0, outerH, central) : g.mT + b;
        return new Measured(f, g, outerW, outerH, above);
    }
}
