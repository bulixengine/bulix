package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.GlyphUnits;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.ValueComputer;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * SVG の木が、置かれた文書から受け取る値（BX-399B）: 根の要素の算出値（字・行の高さ・カスタムプロパティ・書字方向）と、単位の基準
 * （ビューポート・根の要素の字と行・問い合わせコンテナ・書体）。SVG の中の要素は文書のスタイルの算出を通らず、描くときに自分の小さな
 * カスケード（{@code SvgStyle}）で値を決めるので、継ぐ元の値と単位の基準をここから受け取る。
 *
 * <p>写し（{@code SvgSnapshot}）は、木が使う値だけ（{@link Uses}）を内容の署名に入れる（{@link #used}）。使わない値が変わっても描いた画素を
 * 使い回し、使う値が変われば必ず別の写しになる。</p>
 *
 * <p>何が壊れていたか: 基準は SVG の中だけで閉じ、{@code rem} は 16px、{@code vw} は SVG の大きさ、{@code cqw} と {@code rlh} も SVG の中だけの
 * 値で解き、文書の字の大きさも継がなかった（不具合 40）。受け取っていないので、鍵にも理由が残らなかった。</p>
 *
 * <p>LIMITATION(制約): SVG の中の要素の {@code line-height} の宣言は読まない（{@code lh} は根の要素が継ぐ行の高さを、要素の字の大きさで
 * 解く）。</p>
 */
public final class SvgContext {
    /** 必ず無効になる値（CSS Variables 1 §2.2 の guaranteed-invalid value）: 予約された名前 {@code --} は誰も定義できない。 */
    private static final String INVALID = "var(--)";

    private final Style style;
    private final UnitBasis units;
    private final Map<String, String> env;
    private final @Nullable FontResolver fonts;

    private SvgContext(Style style, UnitBasis units, Map<String, String> env, @Nullable FontResolver fonts) {
        this.style = style;
        this.units = units;
        this.env = env;
        this.fonts = fonts;
    }

    /**
     * 文書の中の SVG の根の要素（算出値 {@code style}）が受け取る値。{@code container} は要素の問い合わせコンテナ、{@code env} は埋め込み側の
     * 環境変数、{@code fonts} は {@code ch}・{@code ex} を測る書体の解決。
     */
    public static SvgContext of(Style style, int viewportW, int viewportH, ContainerBox container, Map<String, String> env, @Nullable FontResolver fonts) {
        InheritedStyle in = style.inherited;
        boolean vertical = WritingModes.isVertical(WritingModes.flowOf(in.writingMode));
        boolean contained = !Float.isNaN(container.width()) || !Float.isNaN(container.height());
        return new SvgContext(style, new UnitBasis(viewportW, viewportH, in.fontSize, in.rootFontSizePx, ValueComputer.lineHeightPx(in, in.fontSize),
                in.rootLineHeightPx, container.width(), container.height(), null, vertical, contained ? container.vertical() : vertical), env, fonts);
    }

    /**
     * 文書に属さない SVG（画像としての SVG。自分が 1 つの文書）の値: 継ぐ値は初期値、ビューポートは画像の具体的な大きさ
     * （決まる前は NaN で、ビューポートの単位は読めない値になる）、根の字は根の {@code svg} の字の大きさ {@code rootFontSize}。
     */
    public static SvgContext image(double viewportW, double viewportH, double rootFontSize, @Nullable FontResolver fonts) {
        return new SvgContext(Style.DEFAULT, UnitBasis.of((float) viewportW, (float) viewportH, UnitBasis.DEFAULT_FONT_SIZE, (float) rootFontSize),
                Map.of(), fonts);
    }

    /** 根の要素の字の大きさ（px）。 */
    public double fontSize() {
        return units.fontSize();
    }

    /** 根の要素の字の太さ。 */
    public int fontWeight() {
        return style.inherited.fontWeight;
    }

    /** 根の要素の継ぐプロパティ {@code name} の算出値（{@code font-family}・{@code font-style}）。無ければ null。 */
    public @Nullable String property(String name) {
        return style.cssProperty(name);
    }

    /** 字の大きさ {@code fontSize}・太さ {@code weight}・書体 {@code family} の要素の、単位の基準。 */
    public UnitBasis units(double fontSize, int weight, boolean italic, @Nullable String family) {
        float size = (float) fontSize;
        GlyphUnits glyphs = GlyphUnits.of(family, new FontStyle(size, weight >= 600, italic, 0f, weight), fonts, style.inherited.language);
        return new UnitBasis(units.viewportW(), units.viewportH(), fontSize, units.rootFontSize(), ValueComputer.lineHeightPx(style.inherited, size),
                units.rootLineHeight(), units.containerW(), units.containerH(), glyphs, units.vertical(), units.containerVertical());
    }

    /** 値 {@code text} の {@code var()}・{@code env()} を解く。{@code own} は SVG の中の宣言（無ければ null を返す。根の要素の算出値へ進む）。解けなければ null。 */
    public @Nullable String substitute(@Nullable String text, Function<String, String> own) {
        return text == null || !Substitutions.resolvable(text) ? text : resolver(own).substitute(text);
    }

    /**
     * SVG の中で宣言したカスタムプロパティ {@code name} の算出値（{@code own} が宣言の字句を答える）。循環・未定義の参照なら
     * {@link #INVALID}（文書の同じ名前の値へは戻らない。CSS Variables 1 §2.2）。
     */
    public String customProperty(String name, Function<String, String> own) {
        String v = resolver(own).resolveCustomProperty(name);
        return v != null ? v : INVALID;
    }

    private VarResolver resolver(Function<String, String> own) {
        return VarResolver.of(name -> {
            String v = own.apply(name);
            return v != null ? v : style.custom != null ? style.custom.get(name) : null;
        }, env, (name, resolved) -> resolved);
    }

    /**
     * {@code uses} の値だけを並べた字句（写しの署名に入る。使う値が無ければ空）。参照するカスタムプロパティの値が使う単位も {@code uses} に足す。
     */
    public String used(Uses uses) {
        if (uses.bits == 0) return "";
        StringBuilder out = new StringBuilder();
        for (String name : uses.names) {
            String v = name.startsWith("--") && style.custom != null ? style.custom.get(name) : null;
            if (v == null) v = env.get(name.startsWith("--") ? name.substring(2) : name);
            out.append(name).append('=').append(v).append(';');
            uses.units(v);
        }
        if (uses.has(Uses.FONT)) {
            InheritedStyle in = style.inherited;
            out.append("font:").append(in.fontSize).append(' ').append(in.fontWeight).append(' ').append(in.fontStyle).append(' ').append(in.fontFamily)
                    .append('/').append(units.lineHeight()).append(' ').append(in.lineHeightKind).append(';');
        }
        if (uses.has(Uses.GLYPH)) {
            GlyphUnits g = GlyphUnits.of(style.inherited.fontFamily, style.inherited.fontStyleSpec, fonts, style.inherited.language);
            if (g != null) out.append("glyph:").append(g.ch()).append(' ').append(g.ex()).append(' ').append(System.identityHashCode(fonts)).append(';');
        }
        if (uses.has(Uses.ROOT_FONT)) out.append("root:").append(units.rootFontSize()).append('/').append(units.rootLineHeight()).append(';');
        if (uses.has(Uses.VIEWPORT)) out.append("view:").append(units.viewportW()).append('x').append(units.viewportH()).append(';');
        if (uses.has(Uses.CONTAINER)) out.append("container:").append(units.containerW()).append('x').append(units.containerH()).append(';');
        if (uses.has(Uses.AXIS)) out.append("axis:").append(units.vertical()).append(units.containerVertical()).append(';');
        return out.toString();
    }

    /** SVG の木が文書から受け取る値のうち、使うもの（{@link #value} に木の全ての値を通して集める）。 */
    public static final class Uses {
        private static final int FONT = 1, GLYPH = 2, ROOT_FONT = 4, VIEWPORT = 8, CONTAINER = 16, AXIS = 32, VARIABLE = 64;

        private int bits;
        /** {@code var()} が引くカスタムプロパティと、{@code env()} が引く環境変数の名前。 */
        private final TreeSet<String> names = new TreeSet<>();

        /** 属性か宣言の値 1 つ。 */
        public void value(@Nullable String text) {
            if (text == null) return;
            if (Substitutions.resolvable(text)) {
                bits |= VARIABLE;
                VarResolver.names(text, names);
            }
            units(text);
        }

        /** 字を描く（継ぐ書体と大きさを使う）。 */
        public void text() {
            bits |= FONT;
        }

        /** どれかを使うか。 */
        public boolean any() {
            return bits != 0;
        }

        /** ビューポートの大きさを使うか（コンテナが無ければ、コンテナの単位も小ビューポートで解く）。{@link SvgContext#used} の後で聞く。 */
        public boolean viewport() {
            return has(VIEWPORT);
        }

        private boolean has(int bit) {
            return (bits & bit) != 0;
        }

        private void units(@Nullable String text) {
            if (text == null || !UnitText.hasAbsolutizableUnit(text)) return;
            UnitText.eachUnit(text, u -> {
                switch (u.basis) {
                    case FONT -> bits |= u.metric == CssUnits.FontMetric.CH || u.metric == CssUnits.FontMetric.EX ? FONT | GLYPH : FONT;
                    case ROOT_FONT -> bits |= ROOT_FONT;
                    case VIEWPORT -> bits |= VIEWPORT;
                    case CONTAINER -> bits |= CONTAINER | VIEWPORT;
                    case ABSOLUTE -> { }
                }
                if (u.axis == CssUnits.Axis.INLINE || u.axis == CssUnits.Axis.BLOCK) bits |= AXIS;
            });
        }
    }
}
