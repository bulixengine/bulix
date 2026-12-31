package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.ClipPath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.FilterList;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.WillChange;
import java.util.Locale;

/**
 * 型付きスタイル（{@link Style}）から決まる、レイアウトが繰り返し読む導出値。{@link Style} の構築時に 1 回だけ作り、以後は不変
 * （文字列を読み直さない。旧版は算出スタイルの文字列から怠惰に導出していた）。
 */
public final class StyleFacts {
    /**
     * {@code overflow-x}・{@code overflow-y} の値: 片方だけが visible・clip ならそれを auto・hidden に読み替え（CSS Overflow 3 §3.1 の算出値）、
     * paint containment の visible は clip（中身を padding box で切る）。軸の組の読み替えはここだけ（BX-325 ④。以前は描画とヒットテストが
     * それぞれ写していた）。
     */
    public final Overflow overflowX, overflowY;
    /** 両方の軸の {@link #overflowX}・{@link #overflowY} が visible（切り抜かず、独立した整形コンテキストも作らない）。 */
    public boolean overflowVisible() { return overflowX == Overflow.VISIBLE && overflowY == Overflow.VISIBLE; }
    public final int fontWeight;
    /** {@code line-height} の種類（{@code ComputedStyle.LH_*}）と数値。解釈できない値は normal。 */
    public final byte lineHeightKind;
    public final float lineHeightValue;
    /** {@code float} が none 以外・{@code display: none}・{@code overflow} がスクロールを作る。 */
    public final boolean floating, displayNone, scrollContainer;
    /** {@code content-visibility: auto}。 */
    public final boolean contentVisibilityAuto;
    /** 有効な containment のビット（{@code ComputedStyle.CONTAIN_*}。{@code contain} と {@code content-visibility} の和）。 */
    public final int containment;

    /** {@code width} / {@code height} が {@code auto}（宣言なしを含む）か。 */
    public final boolean widthAuto, heightAuto;
    /** {@code direction: rtl}。 */
    public final boolean rtl;
    /** {@code box-sizing: border-box}。 */
    public final boolean borderBox;
    /**
     * flex の揃え（{@code align-items} / {@code align-self}）。normal・auto・legacy は {@link CssKeywords.Alignment#STRETCH}、
     * first/last baseline は {@link CssKeywords.Alignment#BASELINE} に寄せてある。
     */
    public final CssKeywords.Alignment alignItems, alignSelf;
    /** 宣言のどれかがビューポート／コンテナ基準の単位を使う（算出で px になるので、大きさが変わったら解き直す。{@code box.RestyleTargets}）。 */
    public final boolean usesViewportUnits;
    /**
     * {@code position} に依らず、{@code absolute} と {@code fixed} の両方の子孫の包含ブロックになる（{@code transform}・{@code filter}・
     * layout / paint containment）。{@code transform} と {@code filter} は描画だけの群にあるが、この事実はレイアウトが読むので
     * {@link Style#sameLayout} が照合する。
     */
    public final boolean containsFixed;
    /** {@code position} が static でも {@code absolute} の子孫の包含ブロックになる（{@code will-change: position}。BX-297）。 */
    public final boolean containsAbsolute;
    /** {@code will-change} の名前が求める効果（{@link WillChange#bits}。BX-297）。 */
    public final int willChange;
    /**
     * 親に依らず、スタイルだけで重ねの文脈を作る（CSS 2.2 §9.9.1・Transforms 2 §6・Filter Effects 1 §5・2 §3・Masking 1 §6・
     * Compositing 1 §3.1・§3.2・Color 4 §3.2・Containment 2 §3.2・Positioned Layout 3 §4.1・will-change）。位置指定と {@code z-index}・
     * flex と grid の項目の {@code z-index} は {@link #createsStackingContext}。判定はここだけ（BX-325 ④。以前は描画に 2 つの写しがあり、
     * どちらも個別の変形・{@code perspective}・containment を落としていた）。
     */
    public final boolean stackingByStyle;
    /**
     * {@link #stackingByStyle} から変形の値（{@code transform}・{@code translate}・{@code rotate}・{@code scale}・{@code perspective}）を除いたもの:
     * 変形できない箱（原子でないインラインの箱。Transforms 1 §3 transformable element）では変形の値は効かない（BX-313C。WPT
     * perspective-untransformable-no-stacking-context）。
     */
    private final boolean stackingUnlessTransformed;
    /** {@code z-index} が auto でない。 */
    public final boolean zIndexSet;
    /** {@code position} が static でない・absolute か fixed。 */
    public final boolean positioned, outOfFlowPositioned;
    /**
     * 補間（{@code animation}・{@code transition}）を宣言している（描く位置・形を補間が動かし得る。{@link #declaresMotion(VisualStyle)}）。
     * 描画だけの群の値だが、箱の木が部分木の事実として集める（{@code BoxChunk#declaresMotion}。BX-278）。
     */
    public final boolean declaresMotion;

    /** 整形に使う、スタイルだけで決まる値。 */
    public final WhiteSpace whiteSpace;
    public final WordBreak wordBreak;
    /** 折り返しの厳しさ（{@code line-break}。BX-345）。 */
    public final LineBreak lineBreak;
    /**
     * 語の中で割ってよいか（{@code overflow-wrap: anywhere | break-word}・{@code word-break: break-word}）と、その機会を min-content に数えるか
     * （{@code anywhere}・{@code word-break: break-word}。CSS Text 3 §5.5。BX-308 ②）。
     */
    public final boolean overflowWrapBreaks, overflowWrapAnywhere;
    /**
     * 行からあふれた中身の代わりに描く文字列（{@code text-overflow}。{@code clip} と、どちらの軸も {@code overflow: visible} の箱は null。軸を
     * 問わないのは Chrome と同じ。BX-345 ㉒）。
     */
    public final String overflowMark;
    /**
     * {@code &shy;}（U+00AD）の位置で割れるか（{@code hyphens: manual | auto}）と、割った行の末に描く文字列（{@code hyphenate-character}。
     * {@code auto} は null で、書体が決める。BX-308 ②）。
     */
    public final boolean hyphenates;
    public final String hyphenateCharacter;
    /** 文字の測定に使う書体の指定（同じスタイルなら同じ不変の値）。 */
    public final FontStyle fontStyle;

    /** アニメーションか遷移を持つか（描く位置・形を補間が動かし得る）。 */
    public static boolean declaresMotion(VisualStyle v) {
        return DeclaredMotion.animations(v) || DeclaredMotion.mayTransition(v);
    }

    StyleFacts(Style s, boolean usesViewportUnits) {
        InheritedStyle in = s.inherited;
        BoxGeomStyle b = s.box;
        FlexGridStyle fg = s.flexGrid;
        RareStyle r = s.rare;

        int bits = 0;
        if (r.contain != null && !r.contain.isBlank()) {
            for (String token : r.contain.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
                switch (token) {
                    case "strict" -> bits |= ComputedStyle.CONTAIN_SIZE | ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT
                            | ComputedStyle.CONTAIN_STYLE;
                    case "content" -> bits |= ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT | ComputedStyle.CONTAIN_STYLE;
                    case "size" -> bits |= ComputedStyle.CONTAIN_SIZE;
                    case "inline-size" -> bits |= ComputedStyle.CONTAIN_INLINE_SIZE;
                    case "layout" -> bits |= ComputedStyle.CONTAIN_LAYOUT;
                    case "paint" -> bits |= ComputedStyle.CONTAIN_PAINT;
                    case "style" -> bits |= ComputedStyle.CONTAIN_STYLE;
                    default -> { }
                }
            }
        }
        CssKeywords.ContentVisibility cv = r.contentVisibility;
        switch (cv) {
            case HIDDEN -> bits |= ComputedStyle.CONTAIN_SIZE | ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT
                    | ComputedStyle.CONTAIN_STYLE;
            case AUTO -> bits |= ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT | ComputedStyle.CONTAIN_STYLE;
            default -> { }
        }
        // size・layout・paint containment（と container-type の size containment）は、表の内部の箱（セルを除く）・ruby の内部の箱・
        // 原子でないインラインの箱には効かない（CSS Contain 2 §3.1〜§3.4。BX-325 ④。以前は効かせ、<tr> の contain: paint が重ねの文脈を作った）
        // float と absolute・fixed はブロック化する（CSS Display 3 §2.7。flex・グリッドの項目のブロック化は箱の木の側で、ここでは見ない）
        boolean blockified = b.floatValue != CssKeywords.FloatSide.NONE || b.position == io.github.bulixengine.core.l2_document.css.keyword_types.Position.ABSOLUTE
                || b.position == io.github.bulixengine.core.l2_document.css.keyword_types.Position.FIXED;
        boolean containable = blockified || containmentApplies(b.display);
        if (!containable) bits &= ComputedStyle.CONTAIN_STYLE;
        containment = bits;
        contentVisibilityAuto = cv == CssKeywords.ContentVisibility.AUTO;

        // 片方だけが visible・clip の組は auto・hidden に読み替え（CSS Overflow 3 §3.1）、paint containment は中身を padding box で切る
        // （overflow: clip と同じ。スクロールコンテナにはならない）
        // ビューポートへ伝えた要素の使用値は visible（CSS Overflow 3 §3.3。BX-356）
        Overflow ox = s.propagatesOverflow() ? Overflow.VISIBLE : b.overflowX, oy = s.propagatesOverflow() ? Overflow.VISIBLE : b.overflowY;
        boolean xPlain = ox == Overflow.VISIBLE || ox == Overflow.CLIP, yPlain = oy == Overflow.VISIBLE || oy == Overflow.CLIP;
        if (xPlain && !yPlain) ox = ox == Overflow.VISIBLE ? Overflow.AUTO : Overflow.HIDDEN;
        else if (yPlain && !xPlain) oy = oy == Overflow.VISIBLE ? Overflow.AUTO : Overflow.HIDDEN;
        boolean paintContained = (bits & ComputedStyle.CONTAIN_PAINT) != 0;
        overflowX = ox == Overflow.VISIBLE && paintContained ? Overflow.CLIP : ox;
        overflowY = oy == Overflow.VISIBLE && paintContained ? Overflow.CLIP : oy;
        scrollContainer = overflowX.scrolls() || overflowY.scrolls();
        fontWeight = in.fontWeight;
        lineHeightKind = in.lineHeightKind;
        lineHeightValue = in.lineHeightValue;
        floating = b.floatValue != CssKeywords.FloatSide.NONE;
        displayNone = b.display != null && b.display.isNone();
        this.usesViewportUnits = usesViewportUnits;
        willChange = WillChange.bits(r.willChange);
        // 固定位置の包含ブロックを作る値（CSS Transforms 2 §6〔transform・translate・rotate・scale・perspective〕・Filter Effects 1 §5
        // 〔filter〕・2 §3〔backdrop-filter〕・Containment 2 §3.2〔layout / paint〕。BX-325 ④で個別の変形・backdrop-filter・perspective を
        // 足した。container-type は layout containment を伴わない〔Containment 3 §4.1。WPT no-layout-containment-fixedpos〕）
        VisualStyle v = s.visual;
        boolean transformed = !TransformList.isNone(v.transform) || !TransformList.isNone(v.translate) || !TransformList.isNone(v.rotate)
                || !TransformList.isNone(v.scale) || isSet(r.perspective);
        boolean containsFixedUnlessTransformed = !FilterList.isNone(v.filter) || !FilterList.isNone(v.backdropFilter)
                || (bits & (ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT)) != 0 || (willChange & WillChange.CONTAINS_FIXED) != 0;
        containsFixed = transformed || containsFixedUnlessTransformed;
        containsAbsolute = (willChange & WillChange.CONTAINS_ABSOLUTE) != 0;
        float opacity = Style.num(v.opacity, 1f);
        stackingUnlessTransformed = containsFixedUnlessTransformed || !ClipPath.isNone(v.clipPath) || !ImageLayers.isNone(v.maskImage)
                || v.isolation == CssKeywords.Isolation.ISOLATE
                || (v.mixBlendMode != null && v.mixBlendMode != PropertyKeywords.MixBlendMode.NORMAL)
                || opacity < 1f || (willChange & WillChange.STACKING) != 0;
        stackingByStyle = transformed || stackingUnlessTransformed;
        zIndexSet = Style.hasInteger(v.zIndex);
        io.github.bulixengine.core.l2_document.css.keyword_types.Position pos = b.position;
        positioned = pos != null && pos != io.github.bulixengine.core.l2_document.css.keyword_types.Position.STATIC;
        outOfFlowPositioned = pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.ABSOLUTE
                || pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.FIXED;
        stickyOrFixed = pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.STICKY
                || pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.FIXED;
        declaresMotion = declaresMotion(s.visual);

        widthAuto = CssLength.isAutoOrUndeclared(b.width);
        heightAuto = CssLength.isAutoOrUndeclared(b.height);
        borderBox = b.boxSizing == CssKeywords.BoxSizing.BORDER_BOX;
        alignItems = flexAlignment(fg.alignItems);
        alignSelf = flexAlignment(fg.alignSelf);
        rtl = in.direction == PropertyKeywords.Direction.RTL;
        whiteSpace = whiteSpace(in.whiteSpaceCollapse, in.textWrapMode != PropertyKeywords.TextWrapMode.NOWRAP);
        wordBreak = in.wordBreak == PropertyKeywords.WordBreak.BREAK_ALL ? WordBreak.BREAK_ALL
                : in.wordBreak == PropertyKeywords.WordBreak.KEEP_ALL ? WordBreak.KEEP_ALL : WordBreak.NORMAL;
        boolean breakWord = in.wordBreak == PropertyKeywords.WordBreak.BREAK_WORD;
        lineBreak = switch (in.lineBreak) {
            case LOOSE -> LineBreak.LOOSE;
            case NORMAL -> LineBreak.NORMAL;
            case STRICT -> LineBreak.STRICT;
            case ANYWHERE -> LineBreak.ANYWHERE;
            default -> LineBreak.AUTO;
        };
        overflowWrapBreaks = breakWord || in.overflowWrap != CssKeywords.OverflowWrap.NORMAL;
        overflowWrapAnywhere = breakWord || in.overflowWrap == CssKeywords.OverflowWrap.ANYWHERE;
        hyphenates = in.hyphens != PropertyKeywords.Hyphens.NONE;
        hyphenateCharacter = stringValue(in.hyphenateCharacter);
        overflowMark = overflowVisible() || b.textOverflow == null ? null : b.textOverflow.mark();
        fontStyle = in.fontStyleSpec;
    }

    /** {@code <string>} の値の中身（{@code auto}・宣言なし・解けない値は null）。 */
    private static String stringValue(String v) {
        if (v == null) return null;
        String t = v.trim();
        if (t.length() < 2 || (t.charAt(0) != '"' && t.charAt(0) != '\'') || t.charAt(t.length() - 1) != t.charAt(0)) return null;
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 1; i < t.length() - 1; i++) {
            char c = t.charAt(i);
            if (c == '\\' && i + 1 < t.length() - 1) c = t.charAt(++i);
            sb.append(c);
        }
        return sb.toString();
    }

    /** 揃えの値を flex の配置に寄せる（{@code normal} は stretch、{@code first/last baseline} は baseline）。 */
    static CssKeywords.Alignment flexAlignment(CssKeywords.Alignment v) {
        return switch (v) {
            case NORMAL, AUTO, LEGACY -> CssKeywords.Alignment.STRETCH;
            case FIRST_BASELINE, LAST_BASELINE -> CssKeywords.Alignment.BASELINE;
            default -> v.positional();
        };
    }

    /** 空白の畳み方と折り返すかから、空白の扱い（{@code break-spaces nowrap} は {@code pre} と同じ扱い）。 */
    static WhiteSpace whiteSpace(PropertyKeywords.WhiteSpaceCollapse v, boolean wraps) {
        return switch (v == null ? PropertyKeywords.WhiteSpaceCollapse.COLLAPSE : v) {
            case COLLAPSE -> wraps ? WhiteSpace.NORMAL : WhiteSpace.NOWRAP;
            case PRESERVE -> wraps ? WhiteSpace.PRE_WRAP : WhiteSpace.PRE;
            case PRESERVE_BREAKS -> wraps ? WhiteSpace.PRE_LINE : WhiteSpace.PRESERVE_BREAKS_NOWRAP;
            case BREAK_SPACES -> wraps ? WhiteSpace.BREAK_SPACES : WhiteSpace.PRE;
        };
    }

    /** {@code position: fixed}・{@code sticky}（{@code z-index} に依らず重ねの文脈）。 */
    private final boolean stickyOrFixed;

    /**
     * 重ねの文脈を作るか（{@link #stackingByStyle}・fixed と sticky・{@code z-index} のある位置指定の箱・{@code z-index} のある flex と grid
     * の項目〔{@code flexOrGridItem}。位置指定で流れの外へ出た箱は項目でない〕・{@code will-change: z-index}）。補間が走っていることによる
     * 重ねの文脈（{@code BoxNode#motionStacking}）は箱の側。
     */
    public boolean createsStackingContext(boolean flexOrGridItem) {
        return createsStackingContext(flexOrGridItem, true);
    }

    /** {@link #createsStackingContext(boolean)} の、変形できるか（{@code transformable}。偽なら変形の値を除く）を指定する形。 */
    public boolean createsStackingContext(boolean flexOrGridItem, boolean transformable) {
        boolean item = flexOrGridItem && !outOfFlowPositioned;
        return (transformable ? stackingByStyle : stackingUnlessTransformed) || stickyOrFixed || (zIndexSet && (positioned || item))
                || ((willChange & WillChange.Z_INDEX) != 0 && (positioned || item));
    }

    /** containment が効く箱か（表の内部の箱はセルだけ〔見出しは内部の箱でない〕、ruby の内部の箱と原子でないインラインの箱は効かない）。 */
    private static boolean containmentApplies(io.github.bulixengine.core.l2_document.css.keyword_types.CssDisplay d) {
        if (d == null) return true;
        io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside in = d.inner();
        if (in != null && in.internal()) {
            // 表の見出しは表の内部の箱でない（CSS 2.2 §17.2。WPT contain-layout-014・contain-paint-019）
            return in == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside.TABLE_CELL
                    || in == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside.TABLE_CAPTION;
        }
        return !(d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.INLINE
                && (in == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside.FLOW
                || in == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayInside.RUBY));
    }

    /** 層の並び（{@code mask-image} など）に none でない層があるか。 */
    private static boolean isSet(String value) {
        return value != null && !value.isBlank() && !"none".equalsIgnoreCase(value.trim());
    }
}
