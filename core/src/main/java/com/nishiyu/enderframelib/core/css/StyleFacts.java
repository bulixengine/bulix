package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import com.nishiyu.enderframelib.core.text.model.LineBreak;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;
import com.nishiyu.enderframelib.core.text.model.WordBreak;
import java.util.Locale;

/**
 * 型付きスタイル（{@link Style}）から決まる、レイアウトが繰り返し読む導出値。{@link Style} の構築時に 1 回だけ作り、以後は不変
 * （文字列を読み直さない。旧版は算出スタイルの文字列から怠惰に導出していた）。
 */
public final class StyleFacts {
    /**
     * {@code overflow-x}・{@code overflow-y} の値: 片方だけが visible・clip ならそれを auto・hidden に読み替え（CSS Overflow 3 §3.1 の算出値）、
     * paint containment の visible は clip（中身を padding box で切る）。軸の組の読み替えはここだけ（M8-4 ④。以前は描画とヒットテストが
     * それぞれ写していた）。
     */
    public final Overflow overflowX, overflowY;
    /** 両方の軸の {@link #overflowX}・{@link #overflowY} が visible（切り抜かず、独立した整形コンテキストも作らない）。 */
    public boolean overflowVisible() { return overflowX == Overflow.VISIBLE && overflowY == Overflow.VISIBLE; }
    public final int fontWeight;
    /** {@code line-height} の種類（{@code ComputedStyle.LH_*}）と数値。解釈できない値は normal。 */
    public final byte lineHeightKind;
    public final float lineHeightValue;
    /** size containment（{@code contain} / {@code container-type}）が横・縦の中身の寄与を断つか。 */
    public final boolean containsInlineSize, containsBlockSize;
    /** {@code float} が none 以外・{@code display: none}・{@code overflow} がスクロールを作る。 */
    public final boolean floating, displayNone, scrollContainer;
    /** {@code width} / {@code height} が確定した長さ（auto・%・内在サイズのキーワードでない）。 */
    public final boolean definiteWidth, definiteHeight;
    /** {@code content-visibility: auto} / {@code hidden}。 */
    public final boolean contentVisibilityAuto, contentVisibilityHidden;
    /** 有効な containment のビット（{@code ComputedStyle.CONTAIN_*}。{@code contain} と {@code content-visibility} の和）。 */
    public final int containment;

    /** {@code width} / {@code height} が {@code auto}（宣言なしを含む）か、{@code %} を含むか。 */
    public final boolean widthAuto, heightAuto, widthPercent, heightPercent;
    /**
     * 横方向の寸法に効く割合（{@code %}）がある（width / min-width / max-width / 余白 / padding / inset のどれか）。割合は親の幅を基準に
     * 解くので、親が渡す幅が変わると箱の寸法が変わる。
     */
    public final boolean percentGeometry;
    /**
     * 高さ方向の割合・式（{@code %} / {@code calc()} など）を、height / min-height / max-height / top / bottom / flex-basis /
     * row-gap / grid-template-rows / grid-auto-rows のどれにも持たない。持たなければ、親が渡す「高さの % の基準」は
     * この箱自身の寸法の決まり方に効かない（子孫が持たなければ、子孫の寸法にも効かない）。
     */
    public final boolean blockPercentFree;
    /** {@code width} の内在サイズのキーワードの種類（{@code IW_*}）。キーワードでなければ {@link #IW_NONE}。 */
    public final byte intrinsicWidthKind;
    /** {@code width: fit-content(<長さ>)} の引数（前後の空白を除く小文字）。その形でなければ null。 */
    public final String fitContentArg;

    public static final byte IW_NONE = 0, IW_MIN_CONTENT = 1, IW_MAX_CONTENT = 2, IW_FIT_CONTENT = 3, IW_FIT_CONTENT_FN = 4;

    /** {@code margin-left} / {@code margin-right} が {@code auto}。 */
    public final boolean marginLeftAuto, marginRightAuto;
    /** 四辺の余白が {@code auto}（flex が読む）。 */
    public final boolean autoMarginT, autoMarginR, autoMarginB, autoMarginL;
    /** {@code direction: rtl}。 */
    public final boolean rtl;
    /** {@code box-sizing: border-box}。 */
    public final boolean borderBox;
    /**
     * flex の揃え（{@code align-items} / {@code align-self}）。normal・auto・legacy は {@link CssKeywords.Alignment#STRETCH}、
     * first/last baseline は {@link CssKeywords.Alignment#BASELINE} に寄せてある。{@code align-self: auto} のときは {@link #alignSelfAuto}。
     */
    public final CssKeywords.Alignment alignItems, alignSelf;
    public final boolean alignSelfAuto;
    /** 独立した整形コンテキストを、スタイルだけで作るか（float・layout/paint containment・スクロールコンテナ）。 */
    public final boolean bfcByStyle;
    /** 値のどれかがビューポート／コンテナ基準の単位を使う。 */
    public final boolean usesViewportUnits;
    /**
     * {@code position} に依らず、{@code absolute} と {@code fixed} の両方の子孫の包含ブロックになる（{@code transform}・{@code filter}・
     * layout / paint containment）。{@code transform} と {@code filter} は描画だけの群にあるが、この事実はレイアウトが読むので
     * {@link Style#sameLayout} が照合する。
     */
    public final boolean containsFixed;
    /** {@code position} が static でも {@code absolute} の子孫の包含ブロックになる（{@code will-change: position}。M3g-11）。 */
    public final boolean containsAbsolute;
    /** {@code will-change} の名前が求める効果（{@link WillChange#bits}。M3g-11）。 */
    public final int willChange;
    /**
     * 親に依らず、スタイルだけで重ねの文脈を作る（CSS 2.2 §9.9.1・Transforms 2 §6・Filter Effects 1 §5・2 §3・Masking 1 §6・
     * Compositing 1 §3.1・§3.2・Color 4 §3.2・Containment 2 §3.2・Positioned Layout 3 §4.1・will-change）。位置指定と {@code z-index}・
     * flex と grid の項目の {@code z-index} は {@link #createsStackingContext}。判定はここだけ（M8-4 ④。以前は描画に 2 つの写しがあり、
     * どちらも個別の変形・{@code perspective}・containment を落としていた）。
     */
    public final boolean stackingByStyle;
    /**
     * {@link #stackingByStyle} から変形の値（{@code transform}・{@code translate}・{@code rotate}・{@code scale}・{@code perspective}）を除いたもの:
     * 変形できない箱（原子でないインラインの箱。Transforms 1 §3 transformable element）では変形の値は効かない（M9-2C。WPT
     * perspective-untransformable-no-stacking-context）。
     */
    private final boolean stackingUnlessTransformed;
    /** {@code z-index} が auto でない。 */
    public final boolean zIndexSet;
    /** {@code position} が static でない・absolute か fixed。 */
    public final boolean positioned, outOfFlowPositioned;
    /**
     * 箱自身の横方向の寸法が、親の幅・ビューポートの幅に依らない: {@code width} が % でない確定した長さ、{@code min/max-width}・
     * 余白・パディング・オフセットに % がなく、横の余白も {@code auto} でない。
     */
    public final boolean horizontalFixed;
    /** {@code width: auto} で横の寸法に % / auto の余白 / ビューポート単位が無い（内容で決まり得る箱）。 */
    public final boolean fitCandidate;
    /** 余白・パディング・オフセットに % / auto / ビューポート単位が無い（親が幅を決めて渡すなら、使える幅を読まない）。 */
    public final boolean edgesAvailableFree;

    /**
     * 補間（{@code animation}・{@code transition}）を宣言している（描く位置・形を補間が動かし得る。{@link #declaresMotion(VisualStyle)}）。
     * 描画だけの群の値だが、箱の木が部分木の事実として集める（{@code BoxChunk#declaresMotion}。M3d-2）。
     */
    public final boolean declaresMotion;

    /** 整形に使う、スタイルだけで決まる値。 */
    public final WhiteSpace whiteSpace;
    public final WordBreak wordBreak;
    /** 折り返しの厳しさ（{@code line-break}。M8-16）。 */
    public final LineBreak lineBreak;
    /**
     * 語の中で割ってよいか（{@code overflow-wrap: anywhere | break-word}・{@code word-break: break-word}）と、その機会を min-content に数えるか
     * （{@code anywhere}・{@code word-break: break-word}。CSS Text 3 §5.5。M8-6 ②）。
     */
    public final boolean overflowWrapBreaks, overflowWrapAnywhere, ellipsis;
    /**
     * {@code &shy;}（U+00AD）の位置で割れるか（{@code hyphens: manual | auto}）と、割った行の末に描く文字列（{@code hyphenate-character}。
     * {@code auto} は null で、書体が決める。M8-6 ②）。
     */
    public final boolean hyphenates;
    public final String hyphenateCharacter;
    /** 文字の測定に使う書体の指定（同じスタイルなら同じ不変の値）。 */
    public final FontStyle fontStyle;

    /** アニメーションか遷移を持つか（描く位置・形を補間が動かし得る）。 */
    public static boolean declaresMotion(VisualStyle v) {
        return (v.animation != null && !v.animation.isBlank() && !"none".equalsIgnoreCase(v.animation.trim()))
                || (v.animationName != null && !v.animationName.isBlank() && !"none".equalsIgnoreCase(v.animationName.trim()))
                || (v.transition != null && !v.transition.isBlank() && !"none".equalsIgnoreCase(v.transition.trim()))
                || (v.transitionDuration != null && !v.transitionDuration.isBlank()
                && !"0s".equalsIgnoreCase(v.transitionDuration.trim()) && !"0ms".equalsIgnoreCase(v.transitionDuration.trim()));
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
        // 原子でないインラインの箱には効かない（CSS Contain 2 §3.1〜§3.4。M8-4 ④。以前は効かせ、<tr> の contain: paint が重ねの文脈を作った）
        // float と absolute・fixed はブロック化する（CSS Display 3 §2.7。flex・グリッドの項目のブロック化は箱の木の側で、ここでは見ない）
        boolean blockified = b.floatValue != CssKeywords.FloatSide.NONE || b.position == com.nishiyu.enderframelib.core.css.model.Position.ABSOLUTE
                || b.position == com.nishiyu.enderframelib.core.css.model.Position.FIXED;
        boolean containable = blockified || containmentApplies(b.display);
        if (!containable) bits &= ComputedStyle.CONTAIN_STYLE;
        containment = bits;
        contentVisibilityAuto = cv == CssKeywords.ContentVisibility.AUTO;
        contentVisibilityHidden = cv == CssKeywords.ContentVisibility.HIDDEN;

        // 片方だけが visible・clip の組は auto・hidden に読み替え（CSS Overflow 3 §3.1）、paint containment は中身を padding box で切る
        // （overflow: clip と同じ。スクロールコンテナにはならない）
        // ビューポートへ伝えた要素の使用値は visible（CSS Overflow 3 §3.3。M8-23）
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
        containsInlineSize = (bits & (ComputedStyle.CONTAIN_SIZE | ComputedStyle.CONTAIN_INLINE_SIZE)) != 0
                || containable && r.containerType.containsInlineSize();
        containsBlockSize = (bits & ComputedStyle.CONTAIN_SIZE) != 0 || containable && r.containerType.containsBlockSize();
        floating = b.floatValue != CssKeywords.FloatSide.NONE;
        displayNone = b.display != null && b.display.isNone();
        this.usesViewportUnits = usesViewportUnits;
        willChange = WillChange.bits(r.willChange);
        // 固定位置の包含ブロックを作る値（CSS Transforms 2 §6〔transform・translate・rotate・scale・perspective〕・Filter Effects 1 §5
        // 〔filter〕・2 §3〔backdrop-filter〕・Containment 2 §3.2〔layout / paint〕。M8-4 ④で個別の変形・backdrop-filter・perspective を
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
        com.nishiyu.enderframelib.core.css.model.Position pos = b.position;
        positioned = pos != null && pos != com.nishiyu.enderframelib.core.css.model.Position.STATIC;
        outOfFlowPositioned = pos == com.nishiyu.enderframelib.core.css.model.Position.ABSOLUTE
                || pos == com.nishiyu.enderframelib.core.css.model.Position.FIXED;
        stickyOrFixed = pos == com.nishiyu.enderframelib.core.css.model.Position.STICKY
                || pos == com.nishiyu.enderframelib.core.css.model.Position.FIXED;
        declaresMotion = declaresMotion(s.visual);

        long w = b.width, h = b.height;
        definiteWidth = definite(w, b.exprs);
        definiteHeight = definite(h, b.exprs);
        widthAuto = CssLength.isAutoOrUndeclared(w);
        heightAuto = CssLength.isAutoOrUndeclared(h);
        widthPercent = hasPercent(w, b.exprs);
        heightPercent = hasPercent(h, b.exprs);
        byte iw = IW_NONE;
        String fitArg = null;
        if (CssLength.isKeyword(w, CssLength.KW_MIN_CONTENT)) iw = IW_MIN_CONTENT;
        else if (CssLength.isKeyword(w, CssLength.KW_MAX_CONTENT)) iw = IW_MAX_CONTENT;
        else if (CssLength.isKeyword(w, CssLength.KW_FIT_CONTENT)) iw = IW_FIT_CONTENT;
        else if (CssLength.isCalc(w)) {
            String kw = b.exprs.raw(w).toLowerCase(Locale.ROOT);
            if (kw.startsWith("fit-content(")) {
                iw = IW_FIT_CONTENT_FN;
                // 閉じ括弧が無い形は引数を持たない
                if (kw.endsWith(")")) fitArg = kw.substring("fit-content(".length(), kw.length() - 1).trim();
            }
        }
        intrinsicWidthKind = iw;
        fitContentArg = fitArg;

        autoMarginT = CssLength.isAuto(b.marginTop);
        autoMarginR = CssLength.isAuto(b.marginRight);
        autoMarginB = CssLength.isAuto(b.marginBottom);
        autoMarginL = CssLength.isAuto(b.marginLeft);
        marginLeftAuto = autoMarginL;
        marginRightAuto = autoMarginR;
        borderBox = b.boxSizing == CssKeywords.BoxSizing.BORDER_BOX;
        alignItems = flexAlignment(fg.alignItems);
        alignSelfAuto = fg.alignSelf == CssKeywords.Alignment.AUTO;
        alignSelf = flexAlignment(fg.alignSelf);

        boolean horizontalWriting = in.writingMode == null || in.writingMode == PropertyKeywords.WritingMode.HORIZONTAL_TB;
        BoxGeomStyle bx = b;
        boolean edgePercent = hasPercent(bx.minWidth, bx.exprs) || hasPercent(bx.maxWidth, bx.exprs)
                || hasPercent(bx.marginLeft, bx.exprs) || hasPercent(bx.marginRight, bx.exprs)
                || hasPercent(bx.marginTop, bx.exprs) || hasPercent(bx.marginBottom, bx.exprs)
                || hasPercent(bx.paddingLeft, bx.exprs) || hasPercent(bx.paddingRight, bx.exprs)
                || hasPercent(bx.paddingTop, bx.exprs) || hasPercent(bx.paddingBottom, bx.exprs)
                || hasPercent(bx.left, bx.exprs) || hasPercent(bx.right, bx.exprs)
                || hasPercent(bx.top, bx.exprs) || hasPercent(bx.bottom, bx.exprs);
        percentGeometry = widthPercent || edgePercent;
        boolean anyAutoMargin = autoMarginT || autoMarginR || autoMarginB || autoMarginL;
        horizontalFixed = definiteWidth && !widthAuto && !widthPercent && intrinsicWidthKind == IW_NONE && !usesViewportUnits
                && !anyAutoMargin && horizontalWriting && !edgePercent;
        long basis = fg.flexBasis;
        boolean basisPercentOrCalc = CssLength.isPercent(basis)
                || (CssLength.isCalc(basis) && (fg.exprs.raw(basis).indexOf('%') >= 0 || fg.exprs.raw(basis).contains("calc")));
        edgesAvailableFree = !usesViewportUnits && !percentGeometry && !basisPercentOrCalc
                && noBlockPercent(fg.columnGap, fg.exprs) && !anyAutoMargin && horizontalWriting;
        fitCandidate = edgesAvailableFree && widthAuto && intrinsicWidthKind == IW_NONE;
        blockPercentFree = noBlockPercent(h, b.exprs) && noBlockPercent(b.minHeight, b.exprs) && noBlockPercent(b.maxHeight, b.exprs)
                && noBlockPercent(b.top, b.exprs) && noBlockPercent(b.bottom, b.exprs) && noBlockPercent(basis, fg.exprs)
                && noBlockPercent(fg.rowGap, fg.exprs) && GridTrackList.blockBaseFree(fg.gridTemplateRows) && GridTrackList.blockBaseFree(fg.gridAutoRows);
        rtl = in.direction == PropertyKeywords.Direction.RTL;
        bfcByStyle = floating || (bits & (ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT)) != 0 || scrollContainer;
        whiteSpace = whiteSpace(in.whiteSpace);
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
        ellipsis = b.textOverflow == CssKeywords.TextOverflow.ELLIPSIS;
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

    /** % を含む長さ（単位が %、または式の原文に % を含む）か。 */
    private static boolean hasPercent(long v, CssExprs exprs) {
        return CssLength.hasPercent(v, exprs);
    }

    /** 高さ方向の割合・式を持たない（% の長さでも式でもない）。 */
    private static boolean noBlockPercent(long v, CssExprs exprs) {
        return !CssLength.isPercent(v) && !CssLength.isCalc(v) && !CssLength.isJunkPercent(v);
    }

    /** {@code width} / {@code height} が確定した長さか（auto・% を含む・内在サイズのキーワードは確定でない）。 */
    private static boolean definite(long v, CssExprs exprs) {
        if (!CssLength.isDeclared(v)) return false;
        if (CssLength.isKeyword(v)) {
            return !CssLength.isAuto(v) && !CssLength.isKeyword(v, CssLength.KW_EMPTY) && !CssLength.isJunkPercent(v)
                    && !CssLength.isKeyword(v, CssLength.KW_MIN_CONTENT)
                    && !CssLength.isKeyword(v, CssLength.KW_MAX_CONTENT) && !CssLength.isKeyword(v, CssLength.KW_FIT_CONTENT);
        }
        if (CssLength.isCalc(v)) {
            String raw = exprs.raw(v).trim().toLowerCase(Locale.ROOT);
            return !raw.isEmpty() && !raw.contains("%") && !raw.startsWith("fit-content(");
        }
        return !CssLength.isPercent(v);
    }

    /** 揃えの値を flex の配置に寄せる（{@code normal} は stretch、{@code first/last baseline} は baseline）。 */
    static CssKeywords.Alignment flexAlignment(CssKeywords.Alignment v) {
        return switch (v) {
            case NORMAL, AUTO, LEGACY -> CssKeywords.Alignment.STRETCH;
            case FIRST_BASELINE, LAST_BASELINE -> CssKeywords.Alignment.BASELINE;
            default -> v.positional();
        };
    }

    /** {@code white-space} の算出の値から、空白の扱い（{@code break-spaces nowrap} は {@code pre} と同じ扱い）。 */
    static WhiteSpace whiteSpace(PropertyKeywords.WhiteSpace v) {
        return switch (v == null ? PropertyKeywords.WhiteSpace.NORMAL : v) {
            case NORMAL -> WhiteSpace.NORMAL;
            case NOWRAP -> WhiteSpace.NOWRAP;
            case PRE, BREAK_SPACES__NOWRAP -> WhiteSpace.PRE;
            case PRE_WRAP -> WhiteSpace.PRE_WRAP;
            case PRE_LINE -> WhiteSpace.PRE_LINE;
            case BREAK_SPACES -> WhiteSpace.BREAK_SPACES;
            case PRESERVE_BREAKS__NOWRAP -> WhiteSpace.PRESERVE_BREAKS_NOWRAP;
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
    private static boolean containmentApplies(com.nishiyu.enderframelib.core.css.model.CssDisplay d) {
        if (d == null) return true;
        com.nishiyu.enderframelib.core.css.model.DisplayInside in = d.inner();
        if (in != null && in.internal()) {
            // 表の見出しは表の内部の箱でない（CSS 2.2 §17.2。WPT contain-layout-014・contain-paint-019）
            return in == com.nishiyu.enderframelib.core.css.model.DisplayInside.TABLE_CELL
                    || in == com.nishiyu.enderframelib.core.css.model.DisplayInside.TABLE_CAPTION;
        }
        return !(d.outer() == com.nishiyu.enderframelib.core.css.model.DisplayOutside.INLINE
                && (in == com.nishiyu.enderframelib.core.css.model.DisplayInside.FLOW
                || in == com.nishiyu.enderframelib.core.css.model.DisplayInside.RUBY));
    }

    /** 層の並び（{@code mask-image} など）に none でない層があるか。 */
    private static boolean isSet(String value) {
        return value != null && !value.isBlank() && !"none".equalsIgnoreCase(value.trim());
    }
}
