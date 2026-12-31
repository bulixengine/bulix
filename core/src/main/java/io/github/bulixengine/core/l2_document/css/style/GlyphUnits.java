package io.github.bulixengine.core.l2_document.css.style;

import io.github.bulixengine.core.l1_base.text.model.FontFace;
import io.github.bulixengine.core.l1_base.text.model.FontResolver;
import io.github.bulixengine.core.l1_base.text.model.FontStyle;

import io.github.bulixengine.core.l2_document.css.value.text.FontValues;
import io.github.bulixengine.core.l2_document.css.value.calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.value.calc.UnitBasis;
import java.util.Locale;
import java.util.Map;

/**
 * 書体の指標から決める単位 {@code ch}（「0」の送り幅）と {@code ex}（x ハイト）。
 *
 * 字形を測る書体の解決（{@link FontResolver}）はスタイル計算より下の層が持つので、使う側（クライアントの起動時、
 * テスト）が {@link #install} で渡す。渡されていなければ CSS Values 4 §6.1.1 の代替（0.5em）になる。
 * 要素ごとに作るが、書体を引くのは {@code ch} / {@code ex} が実際に使われたときだけ。
 */
public final class GlyphUnits implements UnitBasis.Glyphs {

    /** 文脈が差し込む書体の解決（BX-107。以前は static の差し込み口）。null なら代替の 0.5em。 */
    public interface Source {
        FontResolver glyphFontResolver();
    }

    private static volatile java.util.function.Supplier<Source> source = () -> () -> null;

    /** 「このスレッドの文脈の値」を引く口を結ぶ（{@code EngineContext} が 1 回だけ呼ぶ）。 */
    public static void bindSource(java.util.function.Supplier<Source> contextSource) {
        source = contextSource == null ? () -> () -> null : contextSource;
    }

    private final StyleTable declared;
    private final Style parent;
    /** ビューの書体の解決（ホストが入れた解決が無いときに使う。BX-308 ②）。 */
    private final FontResolver fonts;
    private final String language;
    private final float fontSizePx;
    private String fontFamily;
    private FontStyle style;
    private float ch = Float.NaN;
    private float ex = Float.NaN;

    private GlyphUnits(StyleTable declared, Style parent, float fontSizePx, FontResolver fonts, String language) {
        this.declared = declared;
        this.parent = parent;
        this.fonts = fonts;
        this.language = language;
        this.fontSizePx = fontSizePx;
    }

    /**
     * この要素の {@code ch} / {@code ex} の源。{@code style} に無い書体の指定は {@code parent}（継承）から取る。
     * 書体を解決する手段が渡されていなければ null。
     */
    static GlyphUnits of(StyleTable style, Style parent, float fontSizePx) {
        return of(style, parent, fontSizePx, null);
    }

    /**
     * {@code viewFonts} はビューが字を測る書体の解決（ホストが {@code ch}・{@code ex} の解決を入れていなければこれで測る。BX-308 ②。以前は
     * 入れていないホスト〔単体の窓・WPT〕でいつも 0.5em になり、{@code 10ch} の箱が字の 10 個より狭かった）。
     */
    static GlyphUnits of(StyleTable style, Style parent, float fontSizePx, FontResolver viewFonts) {
        return of(style, parent, fontSizePx, viewFonts, parent != null ? parent.inherited.language : null);
    }

    /** {@code language} を書体解決の鍵に載せる版（{@code ch}・{@code ex} が要素の言語の書体で測る。BX-361H）。 */
    static GlyphUnits of(StyleTable style, Style parent, float fontSizePx, FontResolver viewFonts, String language) {
        FontResolver installed = source.get().glyphFontResolver();
        FontResolver r = installed != null ? installed : viewFonts;
        return r == null ? null : new GlyphUnits(style, parent, fontSizePx, r, language);
    }

    static GlyphUnits of(Map<String, String> style, Map<String, String> parent, float fontSizePx) {
        return of(StyleTable.fromMap(style), Style.ofMap(parent), fontSizePx);
    }

    /**
     * 算出を終えた書体の指定（{@code family}・{@code style}）の {@code ch}・{@code ex} の源（{@code SvgContext}）。書体を解決する手段が無ければ null。
     */
    public static GlyphUnits of(String family, FontStyle style, FontResolver viewFonts, String language) {
        FontResolver installed = source.get().glyphFontResolver();
        FontResolver r = installed != null ? installed : viewFonts;
        if (r == null) return null;
        GlyphUnits out = new GlyphUnits(null, null, style.fontSizePx(), r, language);
        out.fontFamily = family;
        out.style = style;
        return out;
    }

    /** 書体の指定を読む。要素ごとに作るので、{@code ch} / {@code ex} が使われるまで読まない。 */
    private FontStyle fontStyle() {
        if (style == null) {
            fontFamily = inherited(declared, parent, "font-family");
            String fontStyleValue = inherited(declared, parent, "font-style");
            boolean italic = fontStyleValue != null && !fontStyleValue.trim().equalsIgnoreCase("normal");
            int w = FontValues.weight(inherited(declared, parent, "font-weight"), FontStyle.NORMAL_WEIGHT);
            style = new FontStyle(fontSizePx, w >= 600, italic, 0f, w, true, FontStyle.stretchPercent(inherited(declared, parent, "font-stretch")));
        }
        return style;
    }

    private static String inherited(StyleTable style, Style parent, String property) {
        String v = style != null ? style.get(property) : null;
        return v != null ? v : parent != null ? parent.cssProperty(property) : null;
    }

    private FontFace face() {
        fontStyle();
        return fonts.resolve(fontFamily, language);
    }

    /** 「0」の送り幅（px）。測れなければ 0.5em。 */
    @Override
    public float ch() {
        if (Float.isNaN(ch)) {
            float w = face().advance("0", fontStyle());
            ch = w > 0 ? w : LengthUnits.unmeasuredGlyph(fontSizePx);
        }
        return ch;
    }

    /** x ハイト（px）。測れなければ 0.5em。 */
    @Override
    public float ex() {
        if (Float.isNaN(ex)) {
            float h = face().xHeight(fontStyle());
            ex = h > 0 ? h : LengthUnits.unmeasuredGlyph(fontSizePx);
        }
        return ex;
    }
}
