package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.css_syntax.CustomProperties;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransitionTiming;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import java.util.Map;

/**
 * 算出スタイル（段 BX-160）。7 つの型付き不変群と任意のカスタムプロパティ表の束。
 *
 * <ul>
 *   <li>{@link #inherited}: 継承する、レイアウトに効くプロパティ。子の継承プロパティが親と同じ値なら、子は親のインスタンスを
 *       そのまま参照する（{@code child.inherited == parent.inherited}）。</li>
 *   <li>{@link #inheritedPaint}: 継承する、描画だけのプロパティ（{@code color} など。BX-176）。共有の規則は {@link #inherited} と同じ。</li>
 *   <li>それ以外の群は、宣言が無ければ静的な {@code DEFAULT} を共有する。</li>
 *   <li>{@link #custom}: 登録外の宣言（{@code --*} など）がある要素だけ非 null。</li>
 * </ul>
 *
 * <p>どの群も不変で、{@code ==} と値等価（{@code equals}）の両方で照合できる。レイアウト・描画は文字列を読まず、
 * この型の final フィールドだけを引く。</p>
 *
 * <p><b>レイアウトに効く群と描画だけの群</b>（BX-176。計画書 §3.4.2-3）: {@link #inheritedPaint} と {@link #visual} は描画だけの群で、
 * 新経路のレイアウト（{@code core/l3_layout/layout_fragment}）は読まない（{@code LayoutPaintGuardTest}）。残りがレイアウトに効く群で、
 * {@link #sameLayout} が照合する。</p>
 */
public final class Style {
    /** 2 つの {@link Style} の差分を 1 つずつ受け取るコールバック。 */
    public interface DiffVisitor {
        void changed(String name, boolean paintOnly, boolean inherited);
    }

    public final InheritedStyle inherited;
    public final InheritedPaintStyle inheritedPaint;
    public final BoxGeomStyle box;
    public final VisualStyle visual;
    public final FlexGridStyle flexGrid;
    public final TableStyle table;
    public final RareStyle rare;
    public final CustomProperties custom;
    /** 導出値（構築時に 1 回だけ作る不変の値）。 */
    public final StyleFacts facts;
    /** 継承し直しの手がかり（BX-243。要素のカスケードから作った値だけが持つ。値の一部ではなく、{@link #equals} は見ない）。 */
    public final InheritanceRecipe recipe;
    /**
     * {@code transition} の組の列（{@code TransitionStarts#of} が初めて読むときに 1 度だけ作る不変の値。記憶の鍵は {@code Style ==}。
     * 不変の列を書くだけなので、競争して 2 度作っても同じ値。値の一部ではなく、{@link #equals} は見ない。BX-329 ①）。
     */
    java.util.List<TransitionTiming> transitions;

    public java.util.List<TransitionTiming> transitions() { return transitions; }

    public void transitions(java.util.List<TransitionTiming> v) { transitions = v; }
    /**
     * この要素がビューポートへ伝えた {@code overflow-x}・{@code overflow-y}（CSS Overflow 3 §3.3。ルート要素か、ルート要素が両軸 visible の
     * ときの body。伝えていなければ null）。値は {@link #facts} の値をビューポートの値へ読み替えたもの（visible は auto、clip は hidden）。
     * 伝えた要素の使用値は visible で、{@link #facts} は切り抜かずスクロールコンテナにもならない。算出値（{@link #box}）はそのまま（BX-356）。
     */
    public final io.github.bulixengine.core.l2_document.css.keyword_types.Overflow viewportX, viewportY;

    /** この要素の {@code overflow} をビューポートへ伝えたか（{@link #viewportX}）。 */
    public boolean propagatesOverflow() {
        return viewportX != null;
    }

    private Style(InheritedStyle inherited, InheritedPaintStyle inheritedPaint, BoxGeomStyle box, VisualStyle visual,
                  FlexGridStyle flexGrid, TableStyle table, RareStyle rare, CustomProperties custom, boolean usesViewportUnits) {
        this(inherited, inheritedPaint, box, visual, flexGrid, table, rare, custom, usesViewportUnits, null);
    }

    private Style(InheritedStyle inherited, InheritedPaintStyle inheritedPaint, BoxGeomStyle box, VisualStyle visual,
                  FlexGridStyle flexGrid, TableStyle table, RareStyle rare, CustomProperties custom, boolean usesViewportUnits,
                  InheritanceRecipe recipe) {
        this.recipe = recipe;
        this.viewportX = this.viewportY = null;
        this.inherited = inherited;
        this.inheritedPaint = inheritedPaint;
        this.box = box;
        this.visual = visual;
        this.flexGrid = flexGrid;
        this.table = table;
        this.rare = rare;
        this.custom = custom;
        this.facts = new StyleFacts(this, usesViewportUnits);
    }

    /**
     * {@code base} と描画だけの継承群 {@code paint} だけが違う値（BX-278）。導出値 {@link StyleFacts} は {@link #inheritedPaint} を読まない
     * ので、{@code base} のものを共有する（作り直さない）。
     */
    private Style(Style base, InheritedPaintStyle paint, InheritanceRecipe recipe) {
        this.recipe = recipe;
        this.viewportX = this.viewportY = null;
        this.inherited = base.inherited;
        this.inheritedPaint = paint;
        this.box = base.box;
        this.visual = base.visual;
        this.flexGrid = base.flexGrid;
        this.table = base.table;
        this.rare = base.rare;
        this.custom = base.custom;
        this.facts = base.facts;
    }

    /** {@code base} と値が同じで、{@code overflow} をビューポートへ伝えた要素の値（{@link #viewportX}。BX-356）。 */
    private Style(Style base) {
        this.recipe = base.recipe;
        this.viewportX = toViewport(base.facts.overflowX);
        this.viewportY = toViewport(base.facts.overflowY);
        this.inherited = base.inherited;
        this.inheritedPaint = base.inheritedPaint;
        this.box = base.box;
        this.visual = base.visual;
        this.flexGrid = base.flexGrid;
        this.table = base.table;
        this.rare = base.rare;
        this.custom = base.custom;
        this.facts = new StyleFacts(this, base.facts.usesViewportUnits);
    }

    /**
     * {@code overflow} をビューポートへ伝えた要素の値（{@link #viewportX}）。値と継承し直しの手がかりが同じ {@code prev}（前回の箱の値）が
     * 伝えた値なら、それを使い回す（箱の木の参照比較を毎回は崩さない）。
     */
    public Style overflowToViewport(Style prev) {
        if (propagatesOverflow()) return this;
        if (prev != null && prev.propagatesOverflow() && sameValues(prev) && java.util.Objects.equals(recipe, prev.recipe)) return prev;
        return new Style(this);
    }

    /** 1 つの軸のビューポートの値: visible は auto、clip は hidden（片方だけ visible・clip の組の読み替えも同じ写しになる）。 */
    private static io.github.bulixengine.core.l2_document.css.keyword_types.Overflow toViewport(io.github.bulixengine.core.l2_document.css.keyword_types.Overflow own) {
        return switch (own) {
            case VISIBLE -> io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.AUTO;
            case CLIP -> io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.HIDDEN;
            default -> own;
        };
    }

    /**
     * ビューポート（文書の根の箱）の値: 伝えられた {@code overflow-x}・{@code overflow-y}（visible は auto、clip は hidden に読み替え済み）だけを持ち、
     * 継承する群は {@link #DEFAULT} と共有する（ルート要素の継承の参照比較を崩さない。BX-356）。
     */
    public static Style viewport(io.github.bulixengine.core.l2_document.css.keyword_types.Overflow x, io.github.bulixengine.core.l2_document.css.keyword_types.Overflow y) {
        Style m = ofMap(Map.of("overflow-x", x.name().toLowerCase(java.util.Locale.ROOT), "overflow-y", y.name().toLowerCase(java.util.Locale.ROOT)));
        return new Style(DEFAULT.inherited, DEFAULT.inheritedPaint, m.box, VisualStyle.DEFAULT, FlexGridStyle.DEFAULT, TableStyle.DEFAULT,
                RareStyle.DEFAULT, null, false);
    }

    /** 宣言が 1 つも無い、初期値だけのスタイル。 */
    public static final Style DEFAULT = new Style(InheritedStyle.DEFAULT, InheritedPaintStyle.DEFAULT, BoxGeomStyle.DEFAULT, VisualStyle.DEFAULT,
            FlexGridStyle.DEFAULT, TableStyle.DEFAULT, RareStyle.DEFAULT, null, false);

    /** 既存の算出スタイルから親との継承群共有だけを適用した {@link Style} を得る。 */
    public static Style of(ComputedStyle cs, Style parent) {
        if (cs == null) return DEFAULT;
        Style s = cs.typed();
        if (parent == null) return s;
        InheritedStyle inh = s.inherited != parent.inherited && s.inherited.equals(parent.inherited) ? parent.inherited : s.inherited;
        InheritedPaintStyle paint = s.inheritedPaint != parent.inheritedPaint && s.inheritedPaint.equals(parent.inheritedPaint)
                ? parent.inheritedPaint : s.inheritedPaint;
        if (inh == s.inherited && paint == s.inheritedPaint) return s;
        CustomProperties c = s.custom != null && s.custom.equals(parent.custom) ? parent.custom : s.custom;
        return new Style(inh, paint, s.box, s.visual, s.flexGrid, s.table, s.rare, c, s.facts.usesViewportUnits, s.recipe);
    }

    /**
     * 型付き入力（{@link StyleTable} やマップ経由の宣言）から {@link Style} を直接構築する。{@code groupMask} で宣言の有る群（bit 0..6）
     * だけを構築し、未宣言の群は {@code DEFAULT} / 親を無確保で共有する。
     *
     * <p>{@code parent} が null でなければ、{@code src} は要素が宣言した値だけを持つ（カスケードの結果。BX-240A）: 継承する 2 群は、
     * 宣言の無い値を親の群の型付きの値から写す（親の値を文字列に直して子が解き直す経路は無い）。{@code parent} が null なら
     * {@code src} が全ての値を持ち、宣言の無い値は初期値。</p>
     *
     * @param usesViewportUnits {@code src}・{@code extras} のどれかの値がビューポート基準か（算出の前の宣言から見る。算出値は px で、単位が残らない）
     */
    static Style fromSource(StyleReader.Source src, Map<String, String> extras, boolean usesViewportUnits, Style parent, int groupMask) {
        return fromSource(src, extras, usesViewportUnits, parent, groupMask, null);
    }

    /** {@link #fromSource(StyleReader.Source, Map, boolean, Style, int)} の、継承し直しの手がかり {@code recipe} を持たせる版。 */
    static Style fromSource(StyleReader.Source src, Map<String, String> extras, boolean usesViewportUnits, Style parent, int groupMask,
                            InheritanceRecipe recipe) {
        InheritedStyle inh;
        float elFont = src.fontSizePx(), rFont = src.rootFontSizePx(), rLine = src.rootLineHeightPx();
        String ownLang = src.language();
        boolean sameLang = parent != null ? ownLang == null || ownLang.equals(parent.inherited.language) : ownLang == null;
        if ((groupMask & StyleProperties.GROUP_INHERITED) == 0 && parent != null && sameLang
                && Float.compare(elFont, parent.inherited.fontSize) == 0
                && Float.compare(rFont, parent.inherited.rootFontSizePx) == 0
                && Float.compare(rLine, parent.inherited.rootLineHeightPx) == 0) {
            inh = parent.inherited;
        } else if ((groupMask & StyleProperties.GROUP_INHERITED) == 0 && parent == null && sameLang
                && Float.compare(elFont, UnitBasis.DEFAULT_FONT_SIZE) == 0
                && Float.compare(rFont, UnitBasis.DEFAULT_FONT_SIZE) == 0
                && Float.compare(rLine, InheritedStyle.DEFAULT.rootLineHeightPx) == 0) {
            inh = InheritedStyle.DEFAULT;
        } else {
            inh = InheritedStyle.of(src, parent != null ? parent.inherited : null);
            if (parent != null && inh.equals(parent.inherited)) inh = parent.inherited;
            else if (inh.equals(InheritedStyle.DEFAULT)) inh = InheritedStyle.DEFAULT;
        }
        InheritedPaintStyle paint;
        if ((groupMask & StyleProperties.GROUP_INHERITED_PAINT) == 0) {
            paint = parent != null ? parent.inheritedPaint : InheritedPaintStyle.DEFAULT;
        } else {
            paint = InheritedPaintStyle.of(src, parent != null ? parent.inheritedPaint : null);
            if (parent != null && paint.equals(parent.inheritedPaint)) paint = parent.inheritedPaint;
            else if (paint.equals(InheritedPaintStyle.DEFAULT)) paint = InheritedPaintStyle.DEFAULT;
        }
        BoxGeomStyle box = BoxGeomStyle.DEFAULT;
        if ((groupMask & StyleProperties.GROUP_BOX_GEOM) != 0) {
            BoxGeomStyle b = BoxGeomStyle.of(src);
            if (!b.equals(BoxGeomStyle.DEFAULT)) box = b;
        }
        VisualStyle visual = VisualStyle.DEFAULT;
        if ((groupMask & StyleProperties.GROUP_VISUAL) != 0) {
            VisualStyle v = VisualStyle.of(src);
            if (!v.equals(VisualStyle.DEFAULT)) visual = v;
        }
        FlexGridStyle fg = FlexGridStyle.DEFAULT;
        if ((groupMask & StyleProperties.GROUP_FLEX_GRID) != 0) {
            FlexGridStyle f = FlexGridStyle.of(src);
            if (!f.equals(FlexGridStyle.DEFAULT)) fg = f;
        }
        TableStyle table = TableStyle.DEFAULT;
        if ((groupMask & StyleProperties.GROUP_TABLE) != 0) {
            TableStyle t = TableStyle.of(src);
            if (!t.equals(TableStyle.DEFAULT)) table = t;
        }
        RareStyle rare = RareStyle.DEFAULT;
        if ((groupMask & StyleProperties.GROUP_RARE) != 0) {
            RareStyle r = RareStyle.of(src);
            if (!r.equals(RareStyle.DEFAULT)) rare = r;
        }
        CustomProperties custom = null;
        if (extras != null && !extras.isEmpty()) {
            // 親の {@code --*} を共有したまま書き換えていない表（StyleTable#shareExtrasFrom）は、親の表そのもの
            if (parent != null && parent.custom != null && extras == parent.custom.asMap()) {
                custom = parent.custom;
            } else {
                custom = new CustomProperties(new java.util.LinkedHashMap<>(extras));
                if (parent != null && custom.equals(parent.custom)) custom = parent.custom;
            }
        }
        return new Style(inh, paint, box, visual, fg, table, rare, custom, usesViewportUnits, recipe);
    }

    /** 親の変化 {@code change} で、親から受け取った継承しない値（{@code inherit} など）が変わったか（手がかりが無ければ真）。 */
    public boolean asks(ParentChange change) {
        return recipe == null || recipe.asks(change);
    }

    /**
     * 親の継承する値だけが変わったときの算出スタイル（BX-243。計画書 §1.10 決定 AH）: 継承しない 5 群と {@code --*} は前回（この値）のまま、
     * 継承する 2 群を、要素が宣言した継承値（{@link #recipe}）と新しい親 {@code parent} の群から作り直す。宣言が変わった種類
     * {@code change} に依る・手がかりが無い・ルートの書体の大きさが前回と違うなら null（全部を解き直す）。
     * 群が前回と同じ値なら前回の参照（全部同じならこの値そのもの）を返すので、子孫の作り直しは参照の比較で打ち切られる。
     *
     * <p>親の群のうち変わらなかった群（{@code change} に印が無い）は作り直さない（BX-278。Blink の independent inheritance と同じ形）:
     * 群は宣言した値（{@link #recipe}。前回と同じ）と親の同じ群だけから作るので、親の群が前回と同値なら結果も前回と同値。レイアウトに
     * 効く群（書体）は {@link InheritanceRecipe#FONT}、描画だけの群（色）は {@link InheritanceRecipe#COLOR} の印で分かる。描画だけの群が
     * 変わったときは導出値 {@link StyleFacts} を共有する。</p>
     *
     * <p>ルートの行の高さ {@code rootLineHeightPx} が前回と違うときは、{@code rlh} を書いた要素（ほかの相対の長さと同じ {@link InheritanceRecipe#FONT}
     * の印）が全部を解き直し、書いていない要素は新しい値を子孫へ継ぐだけ（BX-399B）。{@code ownLanguage} は要素自身の言語（{@code ElementLanguage#own}。
     * 無ければ null。BX-361H）。</p>
     */
    public Style reinherit(Style parent, ParentChange change, float rootFontSizePx, float rootLineHeightPx, String ownLanguage) {
        InheritanceRecipe r = recipe;
        if (propagatesOverflow()) { // 伝える前の値から継ぎ直す（伝えるかは、箱の木が親の今の値で決め直す）
            return new Style(inherited, inheritedPaint, box, visual, flexGrid, table, rare, custom, facts.usesViewportUnits, r)
                    .reinherit(parent, change, rootFontSizePx, rootLineHeightPx, ownLanguage);
        }
        if (r == null || parent == null || !r.allows(change) || Float.compare(inherited.rootFontSizePx, rootFontSizePx) != 0) return null;
        float font = r.declaresFontSize ? inherited.fontSize : parent.inherited.fontSize;
        StyleReader.Source src = r.source(font, rootFontSizePx, rootLineHeightPx, ownLanguage);
        boolean sameLang = ownLanguage == null || ownLanguage.equals(parent.inherited.language);
        InheritedStyle inh;
        if ((change.inherited & InheritanceRecipe.FONT) == 0) {
            inh = inherited;
        } else if ((r.groupMask & StyleProperties.GROUP_INHERITED) == 0 && sameLang
                && Float.compare(font, parent.inherited.fontSize) == 0
                && Float.compare(rootFontSizePx, parent.inherited.rootFontSizePx) == 0
                && Float.compare(rootLineHeightPx, parent.inherited.rootLineHeightPx) == 0) {
            inh = parent.inherited;
        } else {
            inh = InheritedStyle.of(src, parent.inherited);
            inh = inh.equals(inherited) ? inherited : inh.equals(parent.inherited) ? parent.inherited : inh;
        }
        InheritedPaintStyle paint;
        if ((change.inherited & InheritanceRecipe.COLOR) == 0) {
            paint = inheritedPaint;
        } else if ((r.groupMask & StyleProperties.GROUP_INHERITED_PAINT) == 0) {
            paint = parent.inheritedPaint;
        } else {
            paint = InheritedPaintStyle.of(src, parent.inheritedPaint);
            paint = paint.equals(inheritedPaint) ? inheritedPaint : paint.equals(parent.inheritedPaint) ? parent.inheritedPaint : paint;
        }
        if (inh == inherited && paint == inheritedPaint) return this;
        if (inh == inherited) return new Style(this, paint, r);
        return new Style(inh, paint, box, visual, flexGrid, table, rare, custom, r.viewport, r);
    }

    /** テキストの節用: 親の継承群と {@code --*} をそのまま共有し、他の 5 群は {@code DEFAULT} を指す。 */
    /** 問い合わせコンテナの種類（{@code container-type}。BX-179 の新経路の入力側が読む）。 */
    public io.github.bulixengine.core.l2_document.css.element_state.ContainerType containerType() {
        var t = rare.containerType;
        return t == io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.ContainerType.SIZE ? io.github.bulixengine.core.l2_document.css.element_state.ContainerType.SIZE
                : t == io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.ContainerType.INLINE_SIZE
                ? io.github.bulixengine.core.l2_document.css.element_state.ContainerType.INLINE_SIZE
                : io.github.bulixengine.core.l2_document.css.element_state.ContainerType.NORMAL;
    }

    public static Style forTextChild(Style parent) {
        return forTextChild(parent, null);
    }

    /**
     * {@link #forTextChild(Style)} の、同じ節の前回の値 {@code prev} を使う版（BX-278）。文字の節の値は親の継承群と {@code --*} だけで
     * 決まるので、それらが前回と同じ参照なら {@code prev} そのもの、描画だけの継承群だけが違えば導出値を {@code prev} と共有する。
     */
    public static Style forTextChild(Style parent, Style prev) {
        if (parent == null || parent == DEFAULT) return DEFAULT;
        CustomProperties custom = parent.custom != null ? parent.custom.onlyCustom() : null;
        if (prev != null && prev != DEFAULT && prev.inherited == parent.inherited && java.util.Objects.equals(prev.custom, custom)) {
            if (prev.inheritedPaint == parent.inheritedPaint) return prev;
            return new Style(prev, parent.inheritedPaint, null);
        }
        return new Style(parent.inherited, parent.inheritedPaint, BoxGeomStyle.DEFAULT, VisualStyle.DEFAULT, FlexGridStyle.DEFAULT,
                TableStyle.DEFAULT, RareStyle.DEFAULT, custom, false);
    }

    /** 匿名生成箱用: 親の継承群と {@code --*} を共有し、{@code display} だけを指定値に差し替える。 */
    public static Style forAnonymous(Style parent, BoxGeomStyle anonBox) {
        Style p = parent != null ? parent : DEFAULT;
        CustomProperties custom = p.custom != null ? p.custom.onlyCustom() : null;
        return new Style(p.inherited, p.inheritedPaint, anonBox, VisualStyle.DEFAULT, FlexGridStyle.DEFAULT,
                TableStyle.DEFAULT, RareStyle.DEFAULT, custom, false);
    }

    /**
     * 値が同じ群を {@code prev} のインスタンスへ寄せた {@link Style}（Engine v3 BX-170 の {@code BoxTreeCompiler} が使う）。
     * 全体が同値なら {@code prev} そのもの。解き直した要素の継承群が前回と同値なら、子は前回と同じ継承群の参照を受け取り、
     * 子孫の作り直しが参照比較（{@code ==}）で打ち切られる。
     *
     * <p>算出値が同じでも、宣言が違えば解き直しの手がかり（{@link #recipe} と {@link StyleFacts#usesViewportUnits}）が違うので、手がかりは自分の
     * ものを持つ: 幅 400 での {@code 50vw} は {@code 200px} と同じ値だが、大きさが変われば解き直す（BX-399A）。</p>
     */
    public Style shareEqualGroups(Style prev) {
        if (prev == null || prev == this) return this;
        if (facts.usesViewportUnits == prev.facts.usesViewportUnits && equals(prev) && java.util.Objects.equals(recipe, prev.recipe)) return prev;
        InheritedStyle inh = inherited.equals(prev.inherited) ? prev.inherited : inherited;
        InheritedPaintStyle ip = inheritedPaint.equals(prev.inheritedPaint) ? prev.inheritedPaint : inheritedPaint;
        BoxGeomStyle b = box.equals(prev.box) ? prev.box : box;
        VisualStyle v = visual.equals(prev.visual) ? prev.visual : visual;
        FlexGridStyle fg = flexGrid.equals(prev.flexGrid) ? prev.flexGrid : flexGrid;
        TableStyle t = table.equals(prev.table) ? prev.table : table;
        RareStyle r = rare.equals(prev.rare) ? prev.rare : rare;
        CustomProperties c = java.util.Objects.equals(custom, prev.custom) ? prev.custom : custom;
        if (inh == inherited && ip == inheritedPaint && b == box && v == visual && fg == flexGrid && t == table && r == rare
                && c == custom) return this;
        return new Style(inh, ip, b, v, fg, t, r, c, facts.usesViewportUnits, recipe);
    }

    /**
     * レイアウトに効く群（{@link #inheritedPaint}・{@link #visual} 以外の全て）が同じか（BX-176。参照の比較を先に見る）。新経路の入力側が「描画だけの変化か」を判定する（前回のレイアウトの入力の箱をそのまま使う）。
     */
    public boolean sameLayout(Style o) {
        if (this == o) return true;
        return o != null && same(inherited, o.inherited) && same(box, o.box) && same(flexGrid, o.flexGrid) && same(table, o.table)
                && same(rare, o.rare) && java.util.Objects.equals(custom, o.custom) && facts.usesViewportUnits == o.facts.usesViewportUnits
                && facts.containsFixed == o.facts.containsFixed && propagatesOverflow() == o.propagatesOverflow();
    }

    private static boolean same(Object a, Object b) {
        return a == b || a.equals(b);
    }

    /** 非継承プロパティ 5 群と非継承カスタムプロパティが同じか（{@code PaintOrder.StyleFacts} 引き継ぎ用）。 */
    boolean sameNonInherited(Style o) {
        if (this == o) return true;
        return o != null && box.equals(o.box) && visual.equals(o.visual) && flexGrid.equals(o.flexGrid)
                && table.equals(o.table) && rare.equals(o.rare)
                && CustomProperties.sameNonInherited(custom, o.custom);
    }

    /** この要素のフォントサイズ（px）。 */
    public float fontSizePx() {
        return inherited.fontSize;
    }

    /** 宣言が無い（null）ときだけ既定値を返す（文字列のまま持つ値の読み手が使う）。 */
    public static String or(String declared, String fallback) {
        return declared != null ? declared : fallback;
    }

    /**
     * 整数の値（{@code <integer>} を持つ群の {@code long} の欄。BX-313A）が無い印: {@code auto}・解けない値。int の範囲の外なので、有効な整数を
     * 予約しない（以前は {@code float} の NaN で、隣の整数が同じ値になった）。
     */
    public static final long NO_INTEGER = Long.MIN_VALUE;

    /** 整数の欄 {@code value} が整数を持つか（{@code auto} でない）。 */
    public static boolean hasInteger(long value) {
        return value != NO_INTEGER;
    }

    /** 整数の欄 {@code value} の値。整数を持たなければ {@code fallback}。 */
    public static int integer(long value, int fallback) {
        return value == NO_INTEGER ? fallback : (int) value;
    }

    /** 単位なしの数値。解釈できない値（NaN）は {@code fallback}。 */
    public static float num(float value, float fallback) {
        return Float.isNaN(value) ? fallback : value;
    }

    /** {@link BoxGeomStyle} の長さ（余白・パディング・枠線の幅・寸法）を px へ解く。{@code percentBase} は % の基準。 */
    public float boxPx(long len, float percentBase) {
        return CssLength.resolve(len, box.exprs, percentBase);
    }

    /** {@link FlexGridStyle} の長さ（gap・flex-basis）を px へ解く。 */
    public float gridPx(long len, float percentBase) {
        return CssLength.resolve(len, flexGrid.exprs, percentBase);
    }

    /** {@link VisualStyle} の長さ（輪郭線の幅・オフセット）を px へ解く。 */
    public float visPx(long len, float percentBase) {
        return CssLength.resolve(len, visual.exprs, percentBase);
    }

    /**
     * 枠線の色（{@code 0=top, 1=right, 2=bottom, 3=left}）。算出値が {@code currentcolor}（宣言の無い初期値を含む）なら
     * {@code fallbackTextColor}（呼び手の今の文字の色。CSS Color 4 §4.3 の使う時の値）。
     */
    public int borderColor(int side, int fallbackTextColor) {
        return switch (side) {
            case 0 -> visual.isCurrentColor(VisualStyle.CS_borderTopColor) ? fallbackTextColor : visual.borderTopColor;
            case 1 -> visual.isCurrentColor(VisualStyle.CS_borderRightColor) ? fallbackTextColor : visual.borderRightColor;
            case 2 -> visual.isCurrentColor(VisualStyle.CS_borderBottomColor) ? fallbackTextColor : visual.borderBottomColor;
            default -> visual.isCurrentColor(VisualStyle.CS_borderLeftColor) ? fallbackTextColor : visual.borderLeftColor;
        };
    }

    /**
     * {@code outline-color}（{@code currentcolor}・{@code auto}・未宣言は {@code fallbackTextColor}。{@code auto} は UA の焦点の輪の色で、
     * 焦点の輪の外見を持たないので文字の色で描く。CSS UI 4 §5.3）。
     */
    public int outlineColor(int fallbackTextColor) {
        return visual.isCurrentColor(VisualStyle.CS_outlineColor) ? fallbackTextColor : visual.outlineColor;
    }

    /**
     * {@code accent-color}（部品の強調色）が {@code auto}（UA の既定。宣言が無いときも）でないか。色は {@link #accentColor}（BX-323B ②: 以前は
     * 描画が算出値の文字列を読み直した）。
     */
    public boolean hasAccentColor() {
        return (inheritedPaint.colorMark(InheritedPaintStyle.CS_accentColor) & 0b101) == 1;
    }

    /** {@code accent-color} の色（{@code currentcolor} は {@code fallbackTextColor}）。{@link #hasAccentColor} のときだけ意味がある。 */
    public int accentColor(int fallbackTextColor) {
        return inheritedPaint.isCurrentColor(InheritedPaintStyle.CS_accentColor) ? fallbackTextColor : inheritedPaint.accentColor;
    }

    /** {@code -webkit-text-stroke-color}（{@code currentcolor} / 未宣言は {@code fallbackTextColor}）。 */
    public int textStrokeColor(int fallbackTextColor) {
        return inheritedPaint.isCurrentColor(InheritedPaintStyle.CS_webkitTextStrokeColor) ? fallbackTextColor : inheritedPaint.webkitTextStrokeColor;
    }

    /** {@code column-rule-color}（{@code currentcolor} / 未宣言は {@code fallbackTextColor}）。 */
    public int columnRuleColor(int fallbackTextColor) {
        return visual.isCurrentColor(VisualStyle.CS_columnRuleColor) ? fallbackTextColor : visual.columnRuleColor;
    }

    /** 背景色（{@code background-color: currentcolor} は要素の {@code color}。BX-328）。 */
    public int backgroundColor() {
        return visual.isCurrentColor(VisualStyle.CS_backgroundColor) ? inheritedPaint.color : visual.backgroundColor;
    }

    /** {@code color} の宣言が要素か祖先にあるか（{@code ::first-line}・{@code ::placeholder} が持ち主の色を上書きするか）。 */
    public boolean declaresColor() {
        return inheritedPaint.isDeclaredColor(InheritedPaintStyle.CS_color);
    }

    /** テストや埋め込み境界からの {@code Map<String, String>} を {@link Style} へ寄せる。 */
    public static Style ofMap(Map<String, String> properties) {
        if (properties == null || properties.isEmpty()) return DEFAULT;
        return ComputedStyle.of(properties, UnitBasis.DEFAULT_FONT_SIZE, UnitBasis.DEFAULT_FONT_SIZE).typed();
    }

    /** 名前で CSS 文字列表現を取り出す（内部・インスペクタ・アニメーション用）。 */
    public String cssProperty(String name) {
        return StyleProperties.get(this, name);
    }

    /** CSSOM {@code getComputedStyle} 形式の文字列表現（色は {@code rgb(...)}）。 */
    public String cssomProperty(String name) {
        return StyleProperties.getCssom(this, name);
    }

    /** 宣言・設定された CSS プロパティの読み取り専用の表（遅延構築・テスト・CSSOM 全件列挙用）。 */
    public Map<String, String> toCssMap() {
        return StyleProperties.toMap(this);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof Style o)) return false;
        return viewportX == o.viewportX && viewportY == o.viewportY && sameValues(o);
    }

    /** 群の値が同じか（ビューポートへ伝えた値 {@link #viewportX} は見ない）。 */
    private boolean sameValues(Style o) {
        return inherited.equals(o.inherited) && inheritedPaint.equals(o.inheritedPaint) && box.equals(o.box) && visual.equals(o.visual) && flexGrid.equals(o.flexGrid)
                && table.equals(o.table) && rare.equals(o.rare) && java.util.Objects.equals(custom, o.custom);
    }

    @Override
    public int hashCode() {
        int h = inherited.hashCode();
        h = h * 31 + inheritedPaint.hashCode();
        h = h * 31 + box.hashCode();
        h = h * 31 + visual.hashCode();
        h = h * 31 + flexGrid.hashCode();
        h = h * 31 + table.hashCode();
        h = h * 31 + rare.hashCode();
        return h * 31 + java.util.Objects.hashCode(custom) + (propagatesOverflow() ? 1 : 0);
    }
}
