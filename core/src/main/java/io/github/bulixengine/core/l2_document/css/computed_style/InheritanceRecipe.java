package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.primitives.css_units.PackedCssValue;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.FontValues;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;

/**
 * 継承し直しの手がかり（BX-243。計画書 §1.10 決定 AH・§2.3 の L2）: 要素を最後に全部解いたときの、要素が宣言した継承する値（算出値）と、
 * 宣言が継承する値に依るかの印。親の継承する値だけが変わったとき、印が変わった種類と重ならない要素は、継承しない 5 群を前回の
 * {@link Style} のまま使い、継承する 2 群だけをここの値と新しい親の群から作り直す（{@link Style#reinherit}）。照合の鍵は足さない
 * （親の継承群の比較と台帳は今までどおり）。
 *
 * <p>印（どれも保守的）: {@link #FONT} は書体と行の高さに依る値（{@code em}・{@code rem}・{@code ch}・{@code lh} ほかの単位・相対の
 * {@code font-size}・{@code line-height} の %）、{@link #COLOR} は {@code currentcolor}、{@link #OTHER} はそれ以外の親への依存
 * （{@code inherit} などの全域キーワード・{@code var()}・{@code match-parent}・{@code --*} と未登録の名前の宣言）、{@link #WRITING} は親の
 * {@code writing-mode}・{@code direction} だけに依る論理プロパティの宣言（写す先の向き。UA の余白が論理プロパティなので p・h1・ul の多くが
 * 持ち、他の継承値の変化で解き直さない。BX-344）。
 * {@code initial} は初期値が親に依るときだけ印を持つ（{@code border-*-color} の {@code currentcolor} ほか）。</p>
 *
 * <p>印を持たないもの（BX-266 に登録の全プロパティで確かめた）: 継承するプロパティだけに効く相対の値（{@code font-weight} の
 * {@code bolder} / {@code lighter}）は、継承し直しが宣言した継承値を新しい親から解き直すので要らない。補間・アニメーションの宣言も
 * 要らない: 動いている節は駆動側が毎フレーム解き直し、重ねた値（終わって値を保つものを含む）は重ねた表を算出し直すときに値の印が付き
 * （{@code StyleSource#element}）、親から継承した値の変化では子の遷移を始めない（{@code StyleAnimator#startTransitions}）。</p>
 */
public final class InheritanceRecipe {
    public static final int FONT = 1, COLOR = 2, OTHER = 4, WRITING = 8;

    public final int deps;
    /** 宣言した継承する値の添字と算出値（宣言の無い値は親から写す）。 */
    private final int[] ids;
    private final SpecifiedValue[] values;
    /** 継承する 2 群のうち宣言のある群（{@link StyleProperties#GROUP_INHERITED} と {@link StyleProperties#GROUP_INHERITED_PAINT}）。 */
    final int groupMask;
    final boolean declaresFontSize;
    /** 宣言のどれかがビューポート基準か（継いだ値は、親が解き直されて px が変わったときに継ぎ直すので数えない）。 */
    final boolean viewport;
    /** {@code inherit} などで親から受け取った継承しない値の添字（無ければ null。BX-369）。 */
    private final java.util.BitSet taken;

    private static final int[] NO_IDS = new int[0];
    private static final SpecifiedValue[] NO_VALUES = new SpecifiedValue[0];

    private InheritanceRecipe(int deps, int[] ids, SpecifiedValue[] values, int groupMask, boolean declaresFontSize, boolean viewport,
                              java.util.BitSet taken) {
        this.deps = deps;
        this.ids = ids;
        this.values = values;
        this.groupMask = groupMask;
        this.declaresFontSize = declaresFontSize;
        this.viewport = viewport;
        this.taken = taken;
    }

    /** 親が {@code c} だけ変わったとき、継承し直してよいか。 */
    boolean allows(ParentChange c) {
        return c != ParentChange.EVERYTHING && (deps & c.inherited) == 0 && !asks(c);
    }

    /** 親から受け取った継承しない値が、{@code c} で変わったか。 */
    boolean asks(ParentChange c) { return c.reaches(taken); }

    /** 親の算出スタイルが {@code before} から {@code after} になったときに、継承する値の変わった種類（2 群とも同じなら 0）。 */
    static int changed(Style before, Style after) {
        int c = 0;
        if (before.inherited != after.inherited && !before.inherited.equals(after.inherited)) {
            c |= FONT | OTHER;
            if (before.inherited.writingMode != after.inherited.writingMode || before.inherited.direction != after.inherited.direction) c |= WRITING;
        }
        if (before.inheritedPaint != after.inheritedPaint && !before.inheritedPaint.equals(after.inheritedPaint)) c |= COLOR | OTHER;
        return c;
    }

    /**
     * 添字 {@code id} の初期値が親の値に依る印（{@code initial} の宣言の印。初期値が {@code currentcolor} なら色、算出で px に解く単位を
     * 含むなら書体）。宣言の値と同じ字句の規則で登録表の初期値から求める（{@code initial} の宣言は少ないので表に持たない）。
     */
    private static int initialDeps(int id) {
        String init = PropertyIds.initial(id);
        if (init == null) return 0;
        return (UnitText.mentionsCurrentColor(init) ? COLOR : 0) | (UnitText.hasAbsolutizableUnit(init) ? FONT : 0);
    }

    /** 宣言 {@code v}（添字 {@code id}）が親の値に依る印。 */
    public static int depsOf(int id, SpecifiedValue v) {
        int d = 0;
        CssWideKeyword w = v.wide;
        if (w != null && w != CssWideKeyword.INITIAL) d |= OTHER;
        if (w == CssWideKeyword.INITIAL) d |= initialDeps(id); // 初期値が親に依る（border-*-color の currentcolor ほか。BX-266）
        if (v.hasVar) d |= OTHER;
        if (v.absolutize) d |= FONT;
        if (v.writingAxis) d |= OTHER; // vi・vb・cqi・cqb は継承した書字方向で軸が決まる（BX-325 ①）
        if (v.currentColor) d |= COLOR;
        if (id == CssPropertyIndex.FONT_SIZE && w == null && !absoluteFontSize(v)) d |= FONT;
        if (id == CssPropertyIndex.LINE_HEIGHT && CssUnits.isPercentage(v.text)) d |= FONT;
        if (id == CssPropertyIndex.FONT_WEIGHT && FontValues.isRelativeWeight(v.text)) d |= OTHER; // 親の太さに依る（BX-325 ③）
        if (id == CssPropertyIndex.TEXT_ALIGN && containsWord(v.text, "match-parent")) d |= OTHER;
        return d;
    }

    /** 親の大きさに依らない {@code font-size}（px の長さと絶対の大きさのキーワード）。 */
    private static boolean absoluteFontSize(SpecifiedValue v) {
        if (v.hasLength && PackedCssValue.kind(v.length) == PackedCssValue.K_LENGTH) return PackedCssValue.unit(v.length) == PackedCssValue.U_PX;
        return FontValues.isAbsoluteSize(v.text);
    }

    private static boolean containsWord(String text, String word) {
        return UnitText.containsIgnoreCase(text, word);
    }

    /**
     * 算出を終えた表 {@code t} の手がかり。{@code deps} は算出の前に宣言から求めた印（{@link #depsOf} の和と、カスケードが写した論理プロパティ）。
     */
    public static InheritanceRecipe of(StyleTable t, int deps, boolean viewport) {
        if (t.extras != null && !t.extrasFromParent) deps |= OTHER;
        int n = 0, mask = 0;
        SpecifiedValue[] v = t.values;
        if ((t.groupMask & (1 | 64)) != 0) { // 継承する群の宣言がある表だけを見る
            for (int id = 0; id < v.length; id++) {
                int bit = v[id] != null ? StyleProperties.groupBit(id) : 0;
                if (bit == StyleProperties.GROUP_INHERITED || bit == StyleProperties.GROUP_INHERITED_PAINT) {
                    n++;
                    mask |= bit;
                }
            }
        }
        if (n == 0 && deps == 0 && !viewport && t.taken == null) return EMPTY;
        int[] ids = n == 0 ? NO_IDS : new int[n];
        SpecifiedValue[] values = n == 0 ? NO_VALUES : new SpecifiedValue[n];
        for (int id = 0, k = 0; id < v.length && k < n; id++) {
            int bit = v[id] != null ? StyleProperties.groupBit(id) : 0;
            if (bit == StyleProperties.GROUP_INHERITED || bit == StyleProperties.GROUP_INHERITED_PAINT) {
                ids[k] = id;
                values[k++] = v[id];
            }
        }
        return new InheritanceRecipe(deps, ids, values, mask, v[CssPropertyIndex.FONT_SIZE] != null, viewport, t.taken);
    }

    /** 値の等価（印・宣言した継承値の字句）。前回と同じ値の算出スタイルを使い回してよいかの判定に使う。 */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof InheritanceRecipe r) || deps != r.deps || groupMask != r.groupMask || declaresFontSize != r.declaresFontSize
                || viewport != r.viewport || !java.util.Arrays.equals(ids, r.ids) || !java.util.Objects.equals(taken, r.taken)) return false;
        for (int k = 0; k < values.length; k++) if (!values[k].text.equals(r.values[k].text)) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(ids) * 31 + deps;
    }

    /** 宣言の無い・親に依らない要素で共有する手がかり。 */
    static final InheritanceRecipe EMPTY = new InheritanceRecipe(0, NO_IDS, NO_VALUES, 0, false, false, null);

    /** 継承する 2 群を組むための入力（宣言した値だけを答える。宣言の無い値は群が親から写す）。{@code ownLanguage} は要素自身の言語（{@code ElementLanguage#own}）。 */
    StyleReader.Source source(float fontSizePx, float rootFontSizePx, float rootLineHeightPx, String ownLanguage) {
        return new StyleReader.Source() {
            @Override public SpecifiedValue value(int id) {
                for (int k = 0; k < ids.length; k++) if (ids[k] == id) return values[k];
                return null;
            }
            @Override public float fontSizePx() { return fontSizePx; }
            @Override public float rootFontSizePx() { return rootFontSizePx; }
            @Override public float rootLineHeightPx() { return rootLineHeightPx; }
            @Override public String language() { return ownLanguage; }
        };
    }
}
