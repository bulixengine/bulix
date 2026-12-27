package io.github.bulixengine.core.css;

import java.util.Map;

/**
 * 算出スタイル（Phase M1）。7 つの型付き不変群と任意のカスタムプロパティ表の束。
 *
 * <ul>
 *   <li>{@link #inherited}: 継承する、レイアウトに効くプロパティ。子の継承プロパティが親と同じ値なら、子は親のインスタンスを
 *       そのまま参照する（{@code child.inherited == parent.inherited}）。</li>
 *   <li>{@link #inheritedPaint}: 継承する、描画だけのプロパティ（{@code color} など。M2c）。共有の規則は {@link #inherited} と同じ。</li>
 *   <li>それ以外の群は、宣言が無ければ静的な {@code DEFAULT} を共有する。</li>
 *   <li>{@link #custom}: 登録外の宣言（{@code --*} など）がある要素だけ非 null。</li>
 * </ul>
 *
 * <p>どの群も不変で、{@code ==} と値等価（{@code equals}）の両方で照合できる。レイアウト・描画は文字列を読まず、
 * この型の final フィールドだけを引く。</p>
 *
 * <p><b>レイアウトに効く群と描画だけの群</b>（M2c。計画書 §3.4.2-3）: {@link #inheritedPaint} と {@link #visual} は描画だけの群で、
 * 新経路のレイアウト（{@code core/layout/fragment}）は読まない（{@code LayoutPaintGuardTest}）。残りがレイアウトに効く群で、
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
    /** 継承し直しの手がかり（M5-10。要素のカスケードから作った値だけが持つ。値の一部ではなく、{@link #equals} は見ない）。 */
    final InheritanceRecipe recipe;
    /**
     * {@code transition} の組の列（{@link TransitionStarts#of} が初めて読むときに 1 度だけ作る不変の値。記憶の鍵は {@code Style ==}。
     * 不変の列を書くだけなので、競争して 2 度作っても同じ値。値の一部ではなく、{@link #equals} は見ない。M9-4 ①）。
     */
    java.util.List<TransitionTiming> transitions;
    /**
     * この要素がビューポートへ伝えた {@code overflow-x}・{@code overflow-y}（CSS Overflow 3 §3.3。ルート要素か、ルート要素が両軸 visible の
     * ときの body。伝えていなければ null）。値は {@link #facts} の値をビューポートの値へ読み替えたもの（visible は auto、clip は hidden）。
     * 伝えた要素の使用値は visible で、{@link #facts} は切り抜かずスクロールコンテナにもならない。算出値（{@link #box}）はそのまま（M8-23）。
     */
    public final io.github.bulixengine.core.css.model.Overflow viewportX, viewportY;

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
     * {@code base} と描画だけの継承群 {@code paint} だけが違う値（M3d-2）。導出値 {@link StyleFacts} は {@link #inheritedPaint} を読まない
     * ので、ビューポートの印が同じなら {@code base} のものを共有する（作り直さない）。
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

    /**
     * {@code base} の描画だけの継承群を {@code paint} に替えた値。群のビューポートの印が同じなら、{@link StyleFacts#usesViewportUnits}
     * （宣言の印と群の印の和）も同じなので導出値を共有する。印が違えば null（呼び出し側が全部を作る）。
     */
    private static Style withPaint(Style base, InheritedPaintStyle paint, InheritanceRecipe recipe) {
        return paint.usesViewport == base.inheritedPaint.usesViewport ? new Style(base, paint, recipe) : null;
    }

    /** {@code base} と値が同じで、{@code overflow} をビューポートへ伝えた要素の値（{@link #viewportX}。M8-23）。 */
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
    private static io.github.bulixengine.core.css.model.Overflow toViewport(io.github.bulixengine.core.css.model.Overflow own) {
        return switch (own) {
            case VISIBLE -> io.github.bulixengine.core.css.model.Overflow.AUTO;
            case CLIP -> io.github.bulixengine.core.css.model.Overflow.HIDDEN;
            default -> own;
        };
    }

    /**
     * ビューポート（文書の根の箱）の値: 伝えられた {@code overflow-x}・{@code overflow-y}（visible は auto、clip は hidden に読み替え済み）だけを持ち、
     * 継承する群は {@link #DEFAULT} と共有する（ルート要素の継承の参照比較を崩さない。M8-23）。
     */
    public static Style viewport(io.github.bulixengine.core.css.model.Overflow x, io.github.bulixengine.core.css.model.Overflow y) {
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
     * <p>{@code parent} が null でなければ、{@code src} は要素が宣言した値だけを持つ（カスケードの結果。M5-8a）: 継承する 2 群は、
     * 宣言の無い値を親の群の型付きの値から写す（親の値を文字列に直して子が解き直す経路は無い）。{@code parent} が null なら
     * {@code src} が全ての値を持ち、宣言の無い値は初期値。</p>
     *
     * @param usesViewportUnits {@code src}・{@code extras} のどれかの値がビューポート基準か（継承した群の分はここで足す）
     */
    static Style fromSource(StyleReader.Source src, Map<String, String> extras, boolean usesViewportUnits, Style parent, int groupMask) {
        return fromSource(src, extras, usesViewportUnits, parent, groupMask, null);
    }

    /** {@link #fromSource(StyleReader.Source, Map, boolean, Style, int)} の、継承し直しの手がかり {@code recipe} を持たせる版。 */
    static Style fromSource(StyleReader.Source src, Map<String, String> extras, boolean usesViewportUnits, Style parent, int groupMask,
                            InheritanceRecipe recipe) {
        InheritedStyle inh;
        float elFont = src.fontSizePx(), rFont = src.rootFontSizePx();
        String ownLang = src.language();
        boolean sameLang = parent != null ? ownLang == null || ownLang.equals(parent.inherited.language) : ownLang == null;
        if ((groupMask & StyleProperties.GROUP_INHERITED) == 0 && parent != null && sameLang
                && Float.floatToIntBits(elFont) == Float.floatToIntBits(parent.inherited.fontSize)
                && Float.floatToIntBits(rFont) == Float.floatToIntBits(parent.inherited.rootFontSizePx)) {
            inh = parent.inherited;
        } else if ((groupMask & StyleProperties.GROUP_INHERITED) == 0 && parent == null && sameLang
                && Float.floatToIntBits(elFont) == Float.floatToIntBits(ComputedStyle.DEFAULT_FONT_SIZE)
                && Float.floatToIntBits(rFont) == Float.floatToIntBits(ComputedStyle.DEFAULT_FONT_SIZE)) {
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
        boolean viewport = usesViewportUnits || inheritedUsesViewport(inh, paint, custom);
        return new Style(inh, paint, box, visual, fg, table, rare, custom, viewport, recipe);
    }

    /** 子を継承し直さない印（{@link #reinherit} の {@code changed}）。 */
    public static final int NO_REINHERIT = InheritanceRecipe.NONE;

    /** 親の算出スタイルが {@code before} から {@code after} になったときに、子の継承する値のどの種類が変わり得るか（{@link #reinherit} へ渡す）。 */
    public static int inheritedChange(Style before, Style after) {
        return InheritanceRecipe.changed(before, after);
    }

    /**
     * 親の継承する値だけが変わったときの算出スタイル（M5-10。計画書 §1.10 決定 AH）: 継承しない 5 群と {@code --*} は前回（この値）のまま、
     * 継承する 2 群を、要素が宣言した継承値（{@link #recipe}）と新しい親 {@code parent} の群から作り直す。宣言が変わった種類
     * {@code changed}（{@link InheritanceRecipe#changed}）に依る・手がかりが無い・ルートの書体の大きさが前回と違うなら null（全部を解き直す）。
     * 群が前回と同じ値なら前回の参照（全部同じならこの値そのもの）を返すので、子孫の作り直しは参照の比較で打ち切られる。
     *
     * <p>親の群のうち変わらなかった群（{@code changed} に印が無い）は作り直さない（M3d-2。Blink の independent inheritance と同じ形）:
     * 群は宣言した値（{@link #recipe}。前回と同じ）と親の同じ群だけから作るので、親の群が前回と同値なら結果も前回と同値。レイアウトに
     * 効く群（書体）は {@link InheritanceRecipe#FONT}、描画だけの群（色）は {@link InheritanceRecipe#COLOR} の印で分かる。描画だけの群が
     * 変わったときは導出値 {@link StyleFacts} を共有する（{@link #withPaint}）。</p>
     */
    public Style reinherit(Style parent, int changed, float rootFontSizePx) {
        return reinherit(parent, changed, rootFontSizePx, null);
    }

    /** {@link #reinherit(Style, int, float)} に要素自身の言語（{@link ElementLanguage#own}。無ければ null）を渡す版（M6f-3H）。 */
    public Style reinherit(Style parent, int changed, float rootFontSizePx, String ownLanguage) {
        InheritanceRecipe r = recipe;
        if (propagatesOverflow()) { // 伝える前の値から継ぎ直す（伝えるかは、箱の木が親の今の値で決め直す）
            return new Style(inherited, inheritedPaint, box, visual, flexGrid, table, rare, custom, facts.usesViewportUnits, r)
                    .reinherit(parent, changed, rootFontSizePx, ownLanguage);
        }
        if (r == null || parent == null || !r.allows(changed) || Float.compare(inherited.rootFontSizePx, rootFontSizePx) != 0) return null;
        float font = r.declaresFontSize ? inherited.fontSize : parent.inherited.fontSize;
        StyleReader.Source src = r.source(font, rootFontSizePx, ownLanguage);
        boolean sameLang = ownLanguage == null || ownLanguage.equals(parent.inherited.language);
        InheritedStyle inh;
        if ((changed & InheritanceRecipe.FONT) == 0) {
            inh = inherited;
        } else if ((r.groupMask & StyleProperties.GROUP_INHERITED) == 0 && sameLang
                && Float.compare(font, parent.inherited.fontSize) == 0
                && Float.compare(rootFontSizePx, parent.inherited.rootFontSizePx) == 0) {
            inh = parent.inherited;
        } else {
            inh = InheritedStyle.of(src, parent.inherited);
            inh = inh.equals(inherited) ? inherited : inh.equals(parent.inherited) ? parent.inherited : inh;
        }
        InheritedPaintStyle paint;
        if ((changed & InheritanceRecipe.COLOR) == 0) {
            paint = inheritedPaint;
        } else if ((r.groupMask & StyleProperties.GROUP_INHERITED_PAINT) == 0) {
            paint = parent.inheritedPaint;
        } else {
            paint = InheritedPaintStyle.of(src, parent.inheritedPaint);
            paint = paint.equals(inheritedPaint) ? inheritedPaint : paint.equals(parent.inheritedPaint) ? parent.inheritedPaint : paint;
        }
        if (inh == inherited && paint == inheritedPaint) return this;
        Style onlyPaint = inh == inherited ? withPaint(this, paint, r) : null;
        if (onlyPaint != null) return onlyPaint;
        boolean viewport = r.viewport || inheritedUsesViewport(inh, paint, custom);
        return new Style(inh, paint, box, visual, flexGrid, table, rare, custom, viewport, r);
    }

    /** テキストの節用: 親の継承群と {@code --*} をそのまま共有し、他の 5 群は {@code DEFAULT} を指す。 */
    /** 問い合わせコンテナの種類（{@code container-type}。M2b-5 の新経路の入力側が読む）。 */
    public io.github.bulixengine.core.css.model.ContainerType containerType() {
        var t = rare.containerType;
        return t == io.github.bulixengine.core.css.model.CssKeywords.ContainerType.SIZE ? io.github.bulixengine.core.css.model.ContainerType.SIZE
                : t == io.github.bulixengine.core.css.model.CssKeywords.ContainerType.INLINE_SIZE
                ? io.github.bulixengine.core.css.model.ContainerType.INLINE_SIZE
                : io.github.bulixengine.core.css.model.ContainerType.NORMAL;
    }

    public static Style forTextChild(Style parent) {
        return forTextChild(parent, null);
    }

    /**
     * {@link #forTextChild(Style)} の、同じ節の前回の値 {@code prev} を使う版（M3d-2）。文字の節の値は親の継承群と {@code --*} だけで
     * 決まるので、それらが前回と同じ参照なら {@code prev} そのもの、描画だけの継承群だけが違えば導出値を {@code prev} と共有する。
     */
    public static Style forTextChild(Style parent, Style prev) {
        if (parent == null || parent == DEFAULT) return DEFAULT;
        CustomProperties custom = parent.custom != null ? parent.custom.onlyCustom() : null;
        if (prev != null && prev != DEFAULT && prev.inherited == parent.inherited && java.util.Objects.equals(prev.custom, custom)) {
            if (prev.inheritedPaint == parent.inheritedPaint) return prev;
            Style s = withPaint(prev, parent.inheritedPaint, null);
            if (s != null) return s;
        }
        return new Style(parent.inherited, parent.inheritedPaint, BoxGeomStyle.DEFAULT, VisualStyle.DEFAULT, FlexGridStyle.DEFAULT,
                TableStyle.DEFAULT, RareStyle.DEFAULT, custom, inheritedUsesViewport(parent.inherited, parent.inheritedPaint, custom));
    }

    /** 匿名生成箱用: 親の継承群と {@code --*} を共有し、{@code display} だけを指定値に差し替える。 */
    static Style forAnonymous(Style parent, BoxGeomStyle anonBox) {
        Style p = parent != null ? parent : DEFAULT;
        CustomProperties custom = p.custom != null ? p.custom.onlyCustom() : null;
        return new Style(p.inherited, p.inheritedPaint, anonBox, VisualStyle.DEFAULT, FlexGridStyle.DEFAULT,
                TableStyle.DEFAULT, RareStyle.DEFAULT, custom, inheritedUsesViewport(p.inherited, p.inheritedPaint, custom));
    }

    /**
     * 値が同じ群を {@code prev} のインスタンスへ寄せた {@link Style}（Engine v3 M2a の {@code BoxTreeCompiler} が使う）。
     * 全体が同値なら {@code prev} そのもの。解き直した要素の継承群が前回と同値なら、子は前回と同じ継承群の参照を受け取り、
     * 子孫の作り直しが参照比較（{@code ==}）で打ち切られる。
     */
    public Style shareEqualGroups(Style prev) {
        if (prev == null || prev == this) return this;
        if (equals(prev)) {
            // 値が同じでも、宣言が違えば継承し直しの手がかり（印）が違う。手がかりも同じときだけ前回そのもの
            if (java.util.Objects.equals(recipe, prev.recipe)) return prev;
            return new Style(prev.inherited, prev.inheritedPaint, prev.box, prev.visual, prev.flexGrid, prev.table, prev.rare, prev.custom,
                    prev.facts.usesViewportUnits, recipe);
        }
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
     * レイアウトに効く群（{@link #inheritedPaint}・{@link #visual} 以外の全て）が同じか（M2c。参照の比較を先に見る）。新経路の入力側が「描画だけの変化か」を判定する（前回のレイアウトの入力の箱をそのまま使う）。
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

    /** 継承プロパティと {@code --*} のどれかがビューポート／コンテナ単位・{@code var()}/{@code env()} を使うか（群が構築時に決めた答え）。 */
    static boolean inheritedUsesViewport(InheritedStyle inh, InheritedPaintStyle paint, CustomProperties custom) {
        return inh.usesViewport || paint.usesViewport || (custom != null && custom.usesViewport());
    }

    /** この要素のフォントサイズ（px）。 */
    public float fontSizePx() {
        return inherited.fontSize;
    }

    /** {@code len} を px へ解く。{@code exprs} は {@code len} を持つ群の {@code exprs}。{@code em} はこの要素のフォントサイズ基準。 */
    public float resolve(long len, CssExprs exprs, float percentBase, float vw, float vh) {
        return CssLength.resolve(len, exprs, percentBase, inherited.fontSize, inherited.rootFontSizePx, vw, vh);
    }

    /** 宣言が無い（null）ときだけ既定値を返す（文字列のまま持つ値の読み手が使う）。 */
    public static String or(String declared, String fallback) {
        return declared != null ? declared : fallback;
    }

    /**
     * 整数の値（{@code <integer>} を持つ群の {@code long} の欄。M9-2A）が無い印: {@code auto}・解けない値。int の範囲の外なので、有効な整数を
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

    /** 任意の群の長さを px へ解く（{@code exprs} は、その長さを持つ群の式表）。 */
    public float px(long len, CssExprs exprs, float percentBase, float rootW, float rootH) {
        return CssLength.resolve(len, exprs, percentBase, inherited.fontSize, inherited.rootFontSizePx, rootW, rootH);
    }

    /** {@link BoxGeomStyle} の長さ（余白・パディング・枠線の幅・寸法）を px へ解く。{@code percentBase} は % の基準。 */
    public float boxPx(long len, float percentBase, float rootW, float rootH) {
        return CssLength.resolve(len, box.exprs, percentBase, inherited.fontSize, inherited.rootFontSizePx, rootW, rootH);
    }

    /** {@link FlexGridStyle} の長さ（gap・flex-basis）を px へ解く。 */
    public float gridPx(long len, float percentBase, float rootW, float rootH) {
        return CssLength.resolve(len, flexGrid.exprs, percentBase, inherited.fontSize, inherited.rootFontSizePx, rootW, rootH);
    }

    /** {@link VisualStyle} の長さ（輪郭線の幅・オフセット）を px へ解く。 */
    public float visPx(long len, float percentBase, float rootW, float rootH) {
        return CssLength.resolve(len, visual.exprs, percentBase, inherited.fontSize, inherited.rootFontSizePx, rootW, rootH);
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
     * {@code accent-color}（部品の強調色）が {@code auto}（UA の既定。宣言が無いときも）でないか。色は {@link #accentColor}（M9-3B ②: 以前は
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

    /** 背景色（{@code background-color: currentcolor} は要素の {@code color}。M7-6）。 */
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
        return ComputedStyle.of(properties, ComputedStyle.DEFAULT_FONT_SIZE, ComputedStyle.DEFAULT_FONT_SIZE).typed();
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
