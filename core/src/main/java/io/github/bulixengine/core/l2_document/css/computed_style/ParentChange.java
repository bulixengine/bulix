package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import java.util.BitSet;

/**
 * 親の算出スタイルが変わったときに、子の値へ届き得る変化（BX-369）: 継承する 2 群の変わった種類（{@link InheritanceRecipe} の印）と、継承しない
 * 値のうち変わったものの添字。子は、自分の手がかり（{@link Style#recipe}）と重なるときだけ全部を解き直す。継承しない値は、子が
 * {@code inherit} などで親から受け取ったときだけ届く（以前は、親のどの値が変わっても要素の子を全て解き直した）。変わった添字の表は、受け取った子が
 * 初めて聞いたときに作る（1 回の解き直しの間だけの値）。
 */
public final class ParentChange {
    /** 継承だけでは言えない変化（子の並び・容器・{@code --*} など）。子は全部を解き直す。 */
    public static final ParentChange EVERYTHING = new ParentChange(-1, null, null);
    private static final ParentChange NOTHING = new ParentChange(0, null, null);

    final int inherited;
    /** 継承しない値が変わったときの、前と今の親の算出スタイル（変わっていなければ null）。 */
    private final Style before, after;
    private BitSet own;

    private ParentChange(int inherited, Style before, Style after) {
        this.inherited = inherited;
        this.before = before;
        this.after = after;
    }

    /** 親の算出スタイルが {@code before} から {@code after} になった。{@code --*} の違いは見ない（呼び出し側が {@link #EVERYTHING} にする）。 */
    public static ParentChange of(Style before, Style after) {
        if (before == after) return NOTHING;
        int kinds = InheritanceRecipe.changed(before, after);
        if (before.sameNonInherited(after)) return kinds == 0 ? NOTHING : new ParentChange(kinds, null, null);
        return new ParentChange(kinds, before, after);
    }

    /** 継承しない値が変わったか（継承する値が同じでも、受け取った子には届く）。 */
    public boolean ownChanged() { return after != null; }

    /** 親から受け取った継承しない値 {@code taken}（無ければ null）のどれかが変わったか。 */
    boolean reaches(BitSet taken) {
        if (after == null || taken == null) return false;
        if (own == null) {
            BitSet changed = new BitSet(CssPropertyIndex.LOGICAL_FIRST);
            StyleDiff.diff(before, after, (name, paintOnly, inherited) -> {
                int id = inherited ? -1 : PropertyIds.of(name);
                if (id >= 0) changed.set(id);
            });
            own = changed;
        }
        return own.intersects(taken);
    }
}
