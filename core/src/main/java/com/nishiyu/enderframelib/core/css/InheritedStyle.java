package com.nishiyu.enderframelib.core.css;

/**
 * 生成物（{@code scripts/GenStyleGroups.java}。手で直さない）: 子孫へ継承される、レイアウトに効くプロパティの型付き不変構造体。
 * 値は構築時に 1 回だけ解いた型付きのフィールドで、文字列を読み直さない。{@link #equals} は全フィールドの値等価。
 */
public final class InheritedStyle {
    static final int ID_visibility = ComputedStyle.idOf("visibility");
    static final int ID_borderCollapse = ComputedStyle.idOf("border-collapse");
    static final int ID_borderSpacing = ComputedStyle.idOf("border-spacing");
    static final int ID_captionSide = ComputedStyle.idOf("caption-side");
    static final int ID_listStyleType = ComputedStyle.idOf("list-style-type");
    static final int ID_listStylePosition = ComputedStyle.idOf("list-style-position");
    static final int ID_listStyleImage = ComputedStyle.idOf("list-style-image");
    static final int ID_fontFamily = ComputedStyle.idOf("font-family");
    static final int ID_fontSize = ComputedStyle.idOf("font-size");
    static final int ID_fontWeight = ComputedStyle.idOf("font-weight");
    static final int ID_fontStyle = ComputedStyle.idOf("font-style");
    static final int ID_fontVariant = ComputedStyle.idOf("font-variant");
    static final int ID_fontKerning = ComputedStyle.idOf("font-kerning");
    static final int ID_lineHeightValue = ComputedStyle.idOf("line-height");
    static final int ID_letterSpacing = ComputedStyle.idOf("letter-spacing");
    static final int ID_wordSpacing = ComputedStyle.idOf("word-spacing");
    static final int ID_textIndent = ComputedStyle.idOf("text-indent");
    static final int ID_textAlign = ComputedStyle.idOf("text-align");
    static final int ID_textAlignLast = ComputedStyle.idOf("text-align-last");
    static final int ID_textJustify = ComputedStyle.idOf("text-justify");
    static final int ID_tabSize = ComputedStyle.idOf("tab-size");
    static final int ID_textWrap = ComputedStyle.idOf("text-wrap");
    static final int ID_textWrapStyle = ComputedStyle.idOf("text-wrap-style");
    static final int ID_textTransform = ComputedStyle.idOf("text-transform");
    static final int ID_whiteSpace = ComputedStyle.idOf("white-space");
    static final int ID_wordBreak = ComputedStyle.idOf("word-break");
    static final int ID_overflowWrap = ComputedStyle.idOf("overflow-wrap");
    static final int ID_direction = ComputedStyle.idOf("direction");
    static final int ID_quotes = ComputedStyle.idOf("quotes");
    static final int ID_writingMode = ComputedStyle.idOf("writing-mode");
    static final int ID_textOrientation = ComputedStyle.idOf("text-orientation");

    /** 宣言が 1 つも無いときの共有インスタンス（初期値だけ）。ID_* の初期化より後に置く。 */
    public static final InheritedStyle DEFAULT = new InheritedStyle(null, null);

    /** {@code calc()} 等の式の表。式を持たない値は共有の空表。 */
    public final CssExprs exprs;
    /** {@code visibility}。 */
    public final com.nishiyu.enderframelib.core.css.model.Visibility visibility;
    /** {@code border-collapse}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.BorderCollapse borderCollapse;
    /** {@code border-spacing}。 */
    public final String borderSpacing;
    /** {@code caption-side}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.CaptionSide captionSide;
    /** {@code list-style-type}。 */
    public final String listStyleType;
    /** {@code list-style-position}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.ListStylePosition listStylePosition;
    /** {@code list-style-image}。 */
    public final String listStyleImage;
    /** {@code font-family}。 */
    public final String fontFamily;
    /** {@code font-size}。 */
    public final float fontSize;
    /** {@code font-weight}。 */
    public final int fontWeight;
    /** {@code font-style}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.FontStyle fontStyle;
    /** {@code font-variant}。 */
    public final String fontVariant;
    /** {@code font-kerning}。 */
    public final String fontKerning;
    /** {@code line-height} の種類（{@code ComputedStyle.LH_*}）。 */
    public final byte lineHeightKind;
    /** {@code line-height}。 */
    public final float lineHeightValue;
    /** {@code letter-spacing}。 */
    public final long letterSpacing;
    /** {@code word-spacing}。 */
    public final long wordSpacing;
    /** {@code text-indent}。 */
    public final long textIndent;
    /** {@code text-align}。 */
    public final com.nishiyu.enderframelib.core.css.model.TextAlign textAlign;
    /** {@code text-align-last}。 */
    public final String textAlignLast;
    /** {@code text-justify}。 */
    public final String textJustify;
    /** {@code tab-size}。 */
    public final String tabSize;
    /** {@code text-wrap}。 */
    public final String textWrap;
    /** {@code text-wrap-style}。 */
    public final String textWrapStyle;
    /** {@code text-transform}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.TextTransform textTransform;
    /** {@code white-space}。 */
    public final String whiteSpace;
    /** {@code word-break}。 */
    public final String wordBreak;
    /** {@code overflow-wrap}。 */
    public final com.nishiyu.enderframelib.core.css.model.CssKeywords.OverflowWrap overflowWrap;
    /** {@code direction}。 */
    public final String direction;
    /** {@code quotes}。 */
    public final String quotes;
    /** {@code writing-mode}。 */
    public final String writingMode;
    /** {@code text-orientation}。 */
    public final String textOrientation;
    /** 文書のルートのフォントサイズ（px）。{@code rem} の基準で、ルートから子孫へ受け継がれる。 */
    public final float rootFontSizePx;
    /** 書体と字間の不変指定（継承群と同一寿命）。 */
    public final com.nishiyu.enderframelib.core.text.model.FontStyle fontStyleSpec;
    /** 値のどれかがビューポート基準の単位・式を使うか（継承した子の {@code usesViewportUnits} の入力。構築時に 1 回だけ決める）。 */
    public final boolean usesViewport;

    private InheritedStyle(StyleReader.Source cs, InheritedStyle p) {
        CssExprs.Builder ex = new CssExprs.Builder();
        this.visibility = p == null || StyleReader.isDeclared(cs, ID_visibility) ? StyleReader.keyword(cs, ID_visibility, com.nishiyu.enderframelib.core.css.model.Visibility.class) : p.visibility;
        this.borderCollapse = p == null || StyleReader.isDeclared(cs, ID_borderCollapse) ? StyleReader.keyword(cs, ID_borderCollapse, com.nishiyu.enderframelib.core.css.model.CssKeywords.BorderCollapse.class) : p.borderCollapse;
        this.borderSpacing = p == null || StyleReader.isDeclared(cs, ID_borderSpacing) ? StyleReader.text(cs, ID_borderSpacing) : p.borderSpacing;
        this.captionSide = p == null || StyleReader.isDeclared(cs, ID_captionSide) ? StyleReader.keyword(cs, ID_captionSide, com.nishiyu.enderframelib.core.css.model.CssKeywords.CaptionSide.class) : p.captionSide;
        this.listStyleType = p == null || StyleReader.isDeclared(cs, ID_listStyleType) ? StyleReader.text(cs, ID_listStyleType) : p.listStyleType;
        this.listStylePosition = p == null || StyleReader.isDeclared(cs, ID_listStylePosition) ? StyleReader.keyword(cs, ID_listStylePosition, com.nishiyu.enderframelib.core.css.model.CssKeywords.ListStylePosition.class) : p.listStylePosition;
        this.listStyleImage = p == null || StyleReader.isDeclared(cs, ID_listStyleImage) ? StyleReader.text(cs, ID_listStyleImage) : p.listStyleImage;
        this.fontFamily = p == null || StyleReader.isDeclared(cs, ID_fontFamily) ? StyleReader.text(cs, ID_fontFamily) : p.fontFamily;
        this.fontSize = cs != null ? cs.fontSizePx() : ComputedStyle.DEFAULT_FONT_SIZE;
        this.fontWeight = p == null || StyleReader.isDeclared(cs, ID_fontWeight) ? StyleReader.fontWeight(cs, ID_fontWeight) : p.fontWeight;
        this.fontStyle = p == null || StyleReader.isDeclared(cs, ID_fontStyle) ? StyleReader.keyword(cs, ID_fontStyle, com.nishiyu.enderframelib.core.css.model.CssKeywords.FontStyle.class) : p.fontStyle;
        this.fontVariant = p == null || StyleReader.isDeclared(cs, ID_fontVariant) ? StyleReader.text(cs, ID_fontVariant) : p.fontVariant;
        this.fontKerning = p == null || StyleReader.isDeclared(cs, ID_fontKerning) ? StyleReader.text(cs, ID_fontKerning) : p.fontKerning;
        long lh = p == null || StyleReader.isDeclared(cs, ID_lineHeightValue) ? StyleReader.lineHeightBits(cs, ID_lineHeightValue) : StyleReader.lineHeightBits(p.lineHeightKind, p.lineHeightValue);
        this.lineHeightKind = (byte) (lh >>> 32);
        this.lineHeightValue = Float.intBitsToFloat((int) lh);
        this.letterSpacing = p == null || StyleReader.isDeclared(cs, ID_letterSpacing) ? StyleReader.length(cs, ID_letterSpacing, ex) : CssLength.copy(p.letterSpacing, p.exprs, ex);
        this.wordSpacing = p == null || StyleReader.isDeclared(cs, ID_wordSpacing) ? StyleReader.length(cs, ID_wordSpacing, ex) : CssLength.copy(p.wordSpacing, p.exprs, ex);
        this.textIndent = p == null || StyleReader.isDeclared(cs, ID_textIndent) ? StyleReader.length(cs, ID_textIndent, ex) : CssLength.copy(p.textIndent, p.exprs, ex);
        this.textAlign = p == null || StyleReader.isDeclared(cs, ID_textAlign) ? StyleReader.keyword(cs, ID_textAlign, com.nishiyu.enderframelib.core.css.model.TextAlign.class) : p.textAlign;
        this.textAlignLast = p == null || StyleReader.isDeclared(cs, ID_textAlignLast) ? StyleReader.text(cs, ID_textAlignLast) : p.textAlignLast;
        this.textJustify = p == null || StyleReader.isDeclared(cs, ID_textJustify) ? StyleReader.text(cs, ID_textJustify) : p.textJustify;
        this.tabSize = p == null || StyleReader.isDeclared(cs, ID_tabSize) ? StyleReader.text(cs, ID_tabSize) : p.tabSize;
        this.textWrap = p == null || StyleReader.isDeclared(cs, ID_textWrap) ? StyleReader.text(cs, ID_textWrap) : p.textWrap;
        this.textWrapStyle = p == null || StyleReader.isDeclared(cs, ID_textWrapStyle) ? StyleReader.text(cs, ID_textWrapStyle) : p.textWrapStyle;
        this.textTransform = p == null || StyleReader.isDeclared(cs, ID_textTransform) ? StyleReader.keyword(cs, ID_textTransform, com.nishiyu.enderframelib.core.css.model.CssKeywords.TextTransform.class) : p.textTransform;
        this.whiteSpace = p == null || StyleReader.isDeclared(cs, ID_whiteSpace) ? StyleReader.text(cs, ID_whiteSpace) : p.whiteSpace;
        this.wordBreak = p == null || StyleReader.isDeclared(cs, ID_wordBreak) ? StyleReader.text(cs, ID_wordBreak) : p.wordBreak;
        this.overflowWrap = p == null || StyleReader.isDeclared(cs, ID_overflowWrap) ? StyleReader.keyword(cs, ID_overflowWrap, com.nishiyu.enderframelib.core.css.model.CssKeywords.OverflowWrap.class) : p.overflowWrap;
        this.direction = p == null || StyleReader.isDeclared(cs, ID_direction) ? StyleReader.text(cs, ID_direction) : p.direction;
        this.quotes = p == null || StyleReader.isDeclared(cs, ID_quotes) ? StyleReader.text(cs, ID_quotes) : p.quotes;
        this.writingMode = p == null || StyleReader.isDeclared(cs, ID_writingMode) ? StyleReader.text(cs, ID_writingMode) : p.writingMode;
        this.textOrientation = p == null || StyleReader.isDeclared(cs, ID_textOrientation) ? StyleReader.text(cs, ID_textOrientation) : p.textOrientation;
        this.rootFontSizePx = cs != null ? cs.rootFontSizePx() : ComputedStyle.DEFAULT_FONT_SIZE;
        this.exprs = ex.build();
        this.usesViewport = ViewportUnits.inValue(borderSpacing)
                || ViewportUnits.inValue(listStyleType)
                || ViewportUnits.inValue(listStyleImage)
                || ViewportUnits.inValue(fontFamily)
                || ViewportUnits.inValue(fontVariant)
                || ViewportUnits.inValue(fontKerning)
                || CssLength.usesViewport(letterSpacing, exprs)
                || CssLength.usesViewport(wordSpacing, exprs)
                || CssLength.usesViewport(textIndent, exprs)
                || ViewportUnits.inValue(textAlignLast)
                || ViewportUnits.inValue(textJustify)
                || ViewportUnits.inValue(tabSize)
                || ViewportUnits.inValue(textWrap)
                || ViewportUnits.inValue(textWrapStyle)
                || ViewportUnits.inValue(whiteSpace)
                || ViewportUnits.inValue(wordBreak)
                || ViewportUnits.inValue(direction)
                || ViewportUnits.inValue(quotes)
                || ViewportUnits.inValue(writingMode)
                || ViewportUnits.inValue(textOrientation);
        this.fontStyleSpec = new com.nishiyu.enderframelib.core.text.model.FontStyle(this.fontSize, this.fontWeight >= 600,
                this.fontStyle != com.nishiyu.enderframelib.core.css.model.CssKeywords.FontStyle.NORMAL,
                CssLength.resolve(this.letterSpacing, this.exprs, 0, this.fontSize, this.rootFontSizePx, 0, 0), this.fontWeight,
                !com.nishiyu.enderframelib.core.kernel.style.KeywordMatch.is(this.fontKerning, "none"));
    }

    /** 宣言入力から、この群の値を取り出す。 */
    public static InheritedStyle of(StyleReader.Source cs) {
        return new InheritedStyle(cs, null);
    }

    /**
     * カスケードの入力（要素が宣言した値だけ）から、この群の値を取り出す。宣言の無い値は親の群 {@code parent} の型付きの値を
     * そのまま写す（継承。M5-8a）。{@code parent} が null なら初期値。
     */
    public static InheritedStyle of(StyleReader.Source cs, InheritedStyle parent) {
        return new InheritedStyle(cs, parent);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof InheritedStyle o)) return false;
        return exprs.equals(o.exprs)
                && visibility == o.visibility
                && borderCollapse == o.borderCollapse
                && java.util.Objects.equals(borderSpacing, o.borderSpacing)
                && captionSide == o.captionSide
                && java.util.Objects.equals(listStyleType, o.listStyleType)
                && listStylePosition == o.listStylePosition
                && java.util.Objects.equals(listStyleImage, o.listStyleImage)
                && java.util.Objects.equals(fontFamily, o.fontFamily)
                && Float.floatToIntBits(fontSize) == Float.floatToIntBits(o.fontSize)
                && fontWeight == o.fontWeight
                && fontStyle == o.fontStyle
                && java.util.Objects.equals(fontVariant, o.fontVariant)
                && java.util.Objects.equals(fontKerning, o.fontKerning)
                && Float.floatToIntBits(lineHeightValue) == Float.floatToIntBits(o.lineHeightValue)
                && lineHeightKind == o.lineHeightKind
                && letterSpacing == o.letterSpacing
                && wordSpacing == o.wordSpacing
                && textIndent == o.textIndent
                && textAlign == o.textAlign
                && java.util.Objects.equals(textAlignLast, o.textAlignLast)
                && java.util.Objects.equals(textJustify, o.textJustify)
                && java.util.Objects.equals(tabSize, o.tabSize)
                && java.util.Objects.equals(textWrap, o.textWrap)
                && java.util.Objects.equals(textWrapStyle, o.textWrapStyle)
                && textTransform == o.textTransform
                && java.util.Objects.equals(whiteSpace, o.whiteSpace)
                && java.util.Objects.equals(wordBreak, o.wordBreak)
                && overflowWrap == o.overflowWrap
                && java.util.Objects.equals(direction, o.direction)
                && java.util.Objects.equals(quotes, o.quotes)
                && java.util.Objects.equals(writingMode, o.writingMode)
                && java.util.Objects.equals(textOrientation, o.textOrientation)
                && Float.floatToIntBits(rootFontSizePx) == Float.floatToIntBits(o.rootFontSizePx);
    }

    @Override
    public int hashCode() {
        int h = 31;
        h = h * 31 + System.identityHashCode(visibility);
        h = h * 31 + System.identityHashCode(borderCollapse);
        h = h * 31 + java.util.Objects.hashCode(borderSpacing);
        h = h * 31 + System.identityHashCode(captionSide);
        h = h * 31 + java.util.Objects.hashCode(listStyleType);
        h = h * 31 + System.identityHashCode(listStylePosition);
        h = h * 31 + java.util.Objects.hashCode(listStyleImage);
        h = h * 31 + java.util.Objects.hashCode(fontFamily);
        h = h * 31 + Float.floatToIntBits(fontSize);
        h = h * 31 + fontWeight;
        h = h * 31 + System.identityHashCode(fontStyle);
        h = h * 31 + java.util.Objects.hashCode(fontVariant);
        h = h * 31 + java.util.Objects.hashCode(fontKerning);
        h = h * 31 + Float.floatToIntBits(lineHeightValue);
        h = h * 31 + Long.hashCode(letterSpacing);
        h = h * 31 + Long.hashCode(wordSpacing);
        h = h * 31 + Long.hashCode(textIndent);
        h = h * 31 + System.identityHashCode(textAlign);
        h = h * 31 + java.util.Objects.hashCode(textAlignLast);
        h = h * 31 + java.util.Objects.hashCode(textJustify);
        h = h * 31 + java.util.Objects.hashCode(tabSize);
        h = h * 31 + java.util.Objects.hashCode(textWrap);
        h = h * 31 + java.util.Objects.hashCode(textWrapStyle);
        h = h * 31 + System.identityHashCode(textTransform);
        h = h * 31 + java.util.Objects.hashCode(whiteSpace);
        h = h * 31 + java.util.Objects.hashCode(wordBreak);
        h = h * 31 + System.identityHashCode(overflowWrap);
        h = h * 31 + java.util.Objects.hashCode(direction);
        h = h * 31 + java.util.Objects.hashCode(quotes);
        h = h * 31 + java.util.Objects.hashCode(writingMode);
        h = h * 31 + java.util.Objects.hashCode(textOrientation);
        return h;
    }
}
