package io.github.bulixengine.core.css;

import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.kernel.style.CssUnits;
import io.github.bulixengine.core.kernel.style.KeywordMatch;
import io.github.bulixengine.core.kernel.style.PackedCssValue;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.CssSyntax.Token;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 指定値から算出値を作る段。
 *
 * 子が継承するのは<b>算出値</b>なので、ここで値を「親に掛け直されない形」にしておく。
 *
 * <ul>
 *   <li>CSS 全域キーワード（{@code inherit} / {@code initial} / {@code unset}）を親の算出値か初期値に置き換える</li>
 *   <li>{@code font-size} を親のフォントサイズとビューポートで px に解く</li>
 *   <li>それ以外の値の px のほかの長さの単位を、全て px に解く（換算は {@link LengthUnits} だけがする。M9-9A）。残る長さは px・{@code %}・
 *       その 2 つの式で、{@code %} は基準の箱が決まる段（配置・描画）で解く</li>
 *   <li>{@code line-height} の {@code %} と数式を px か数に解く（単位の無い数値はそのまま継承する）</li>
 *   <li>色の関数（{@code color-mix()} など）の中の {@code currentcolor} を {@code color} の算出値に置き換える（素の
 *       {@code currentcolor} は語のまま。M7-6）</li>
 * </ul>
 *
 * 何が壊れていたか: 以前は子がカスケード直後の文字列を継承していたため、
 * {@code font-size: 2em} を指定した要素の子孫が 2em を自分の親（既に 32px）に掛け直して
 * 複利で大きくなり、{@code width: inherit} は 0 になっていた。{@code font-size} の
 * {@code vw} はビューポート 0 で解かれて無効扱いになり、既定のサイズのままだった。
 * 単位の換算は値の文字を 1 つずつ走査していたので、{@code #} や識別子の途中の数字を取り違えかねなかった。
 * いまはトークンの上で、寸法のトークンだけを換算する。
 */
final class ValueComputer {

    /**
     * @param parent         親の算出スタイル（ルートでは空）
     * @param parentFontSize 親のフォントサイズ（px）
     * @param rootFontSize   ルート要素のフォントサイズ（px、{@code rem} の基準）
     * @param containerW     最も近い問い合わせコンテナの幅（px）。コンテナが無い・測っていなければ NaN
     * @param containerH     同じく高さ
     * @param rootLineHeight ルート要素の行の高さ（px、{@code rlh} の基準）。分からなければ NaN（{@code normal} の高さ）
     * @param glyphFonts     {@code ch}・{@code ex} を測るビューの書体の解決（M8-6 ②。null ならホストが入れた解決か 0.5em。{@link GlyphUnits}）
     */
    record Context(Style parent, float parentFontSize, float rootFontSize,
                   int viewportW, int viewportH, float containerW, float containerH, float rootLineHeight,
                   boolean containerVertical, FontResolver glyphFonts, String language) {

        Context(Style parent, float parentFontSize, float rootFontSize, int viewportW, int viewportH, float containerW, float containerH,
                float rootLineHeight, boolean containerVertical, FontResolver glyphFonts) {
            this(parent, parentFontSize, rootFontSize, viewportW, viewportH, containerW, containerH, rootLineHeight, containerVertical, glyphFonts, null);
        }

        Context(Style parent, float parentFontSize, float rootFontSize, int viewportW, int viewportH, float containerW, float containerH,
                float rootLineHeight, boolean containerVertical) {
            this(parent, parentFontSize, rootFontSize, viewportW, viewportH, containerW, containerH, rootLineHeight, containerVertical, null, null);
        }

        /** 横書きの問い合わせコンテナ（か、コンテナが無い）文脈。 */
        Context(Style parent, float parentFontSize, float rootFontSize,
                int viewportW, int viewportH, float containerW, float containerH, float rootLineHeight) {
            this(parent, parentFontSize, rootFontSize, viewportW, viewportH, containerW, containerH, rootLineHeight, false);
        }

        Context(Map<String, String> parent, float parentFontSize, float rootFontSize,
                int viewportW, int viewportH, float containerW, float containerH, float rootLineHeight) {
            this(Style.ofMap(parent), parentFontSize, rootFontSize, viewportW, viewportH, containerW, containerH, rootLineHeight);
        }

        /** コンテナとルートの行の高さを知らない文脈。 */
        Context(Map<String, String> parent, float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
            this(Style.ofMap(parent), parentFontSize, rootFontSize, viewportW, viewportH, Float.NaN, Float.NaN, Float.NaN);
        }

        Context(Style parent, float parentFontSize, float rootFontSize, int viewportW, int viewportH) {
            this(parent, parentFontSize, rootFontSize, viewportW, viewportH, Float.NaN, Float.NaN, Float.NaN);
        }

        /** ルートの行の高さを知らない文脈。 */
        Context(Map<String, String> parent, float parentFontSize, float rootFontSize, int viewportW, int viewportH,
                float containerW, float containerH) {
            this(Style.ofMap(parent), parentFontSize, rootFontSize, viewportW, viewportH, containerW, containerH, Float.NaN);
        }

        /** {@code rlh} の基準。ルートの行の高さが分からなければ、ルートの {@code normal}。 */
        float rootLineHeightPx() {
            return Float.isNaN(rootLineHeight) ? LengthUnits.normalLineHeight(rootFontSize) : rootLineHeight;
        }
    }

    /** 絶対サイズのキーワード（CSS Fonts の medium = 16px からの比率表）。 */
    private static final Map<String, Float> ABSOLUTE_SIZES = Map.of(
            "xx-small", 9f, "x-small", 10f, "small", 13f, "medium", 16f,
            "large", 18f, "x-large", 24f, "xx-large", 32f, "xxx-large", 48f);
    /** {@code smaller} / {@code larger} の比率。 */
    private static final float RELATIVE_SIZE_RATIO = 1.2f;

    private ValueComputer() {}

    /** 添字ごとの、長さとして解かない（文字列・名前・URL を持つ）プロパティか（宣言の表の {@code opaque}。M7-1）。 */
    private static final boolean[] OPAQUE_BY_ID = new boolean[ComputedStyle.CssPropertyId.count()];

    static {
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.opaque()) OPAQUE_BY_ID[ComputedStyle.idOf(p.name())] = true;
        }
    }

    /**
     * 算出値を決める。値は解析のときに型付きにした {@link SpecifiedValue} で、算出で書き換わり得るか（単位・{@code currentcolor}・
     * {@code line-height} の %）は値が知っているので、書き換えない値の文字列は走査しない（M5-8b）。
     */
    static void compute(StyleTable style, Context ctx) {
        resolveCssWideKeywords(style, ctx);
        SpecifiedValue[] v = style.values;
        resolveMatchParent(style, ctx);

        SpecifiedValue fontSize = v[CssPropertyIndex.FONT_SIZE];
        float ownFontSize = ctx.parentFontSize();
        if (fontSize != null) {
            ownFontSize = resolveFontSize(fontSize, ctx, isVertical(style, ctx));
            style.put(CssPropertyIndex.FONT_SIZE, SpecifiedValue.computed(CssPropertyIndex.FONT_SIZE, px(ownFontSize)));
        }

        SpecifiedValue weight = v[CssPropertyIndex.FONT_WEIGHT];
        if (weight != null && isRelativeWeight(weight.text)) {
            int parentWeight = ctx.parent() != null ? ctx.parent().inherited.fontWeight : 400;
            int w = relativeWeight(parentWeight, KeywordMatch.is(weight.text, "bolder"));
            style.put(CssPropertyIndex.FONT_WEIGHT, SpecifiedValue.computed(CssPropertyIndex.FONT_WEIGHT, Integer.toString(w)));
        }

        SpecifiedValue color = v[CssPropertyIndex.COLOR];
        if (color != null && KeywordMatch.is(color.text, "currentcolor")) {
            putInheritedOrInitial(style, CssPropertyIndex.COLOR, ctx);
        }

        UnitBasis basis = null; // 書き換える値があるときだけ組む（ch・ex の書体を引く部品を含む）
        SpecifiedValue lineHeight = v[CssPropertyIndex.LINE_HEIGHT];
        if (lineHeight != null && (lineHeight.absolutize || lineHeight.text.indexOf('%') >= 0 || lineHeight.text.indexOf('(') >= 0)) {
            // line-height 自身の lh は親の行の高さ（CSS Values 4 §6.1.1。以前は自分の宣言から解いた高さを使っていた）
            basis = basis(ctx, ownFontSize, parentLineHeightPx(ctx), GlyphUnits.of(style, ctx.parent(), ownFontSize, ctx.glyphFonts(), ctx.language()),
                    isVertical(style, ctx));
            String computed = computedLineHeight(lineHeight, basis);
            if (computed != null) style.put(CssPropertyIndex.LINE_HEIGHT, SpecifiedValue.computed(CssPropertyIndex.LINE_HEIGHT, computed));
            basis = basis.withLineHeight(ownLineHeightPx(style, ctx, ownFontSize));
        }
        String ownColor = style.textById(CssPropertyIndex.COLOR); // currentcolor の置き換えは、color を解く前の値で

        // 表は要素が宣言した値だけを持つ（M5-8a）。継承する値は親が算出済みで、群を組むときに型付きのまま写すので、ここでは解かない
        for (int id = 0; id < v.length; id++) {
            SpecifiedValue raw = v[id];
            if (raw == null || id == CssPropertyIndex.FONT_SIZE || id == CssPropertyIndex.LINE_HEIGHT) continue;
            boolean replaceColor = raw.currentColor && id != CssPropertyIndex.COLOR;
            if (!replaceColor && (!raw.absolutize || OPAQUE_BY_ID[id])) continue;
            if (basis == null) basis = ownBasis(style, ctx, ownFontSize);
            ParsedValue from = new ParsedValue(raw.text, CssSyntax.trim(CssSyntax.valuesOf(raw.text, raw.values)));
            ParsedValue done = finishValue(from, replaceColor, OPAQUE_BY_ID[id], basis, ownColor, ctx);
            if (done != from) style.put(id, SpecifiedValue.computed(id, done));
        }
        // 添字を持たない宣言（未登録の名前）。{@code --*} は値を解かない（親から共有したまま書き換えていない表は {@code --*} だけ）
        if (style.extras != null && !style.extrasFromParent) {
            for (String key : style.extras.keySet().toArray(new String[0])) {
                if (key.startsWith("--")) continue;
                String value = style.extras.get(key);
                if (value == null) continue;
                boolean replaceColor = UnitText.mentionsCurrentColor(value);
                boolean absolutize = UnitText.hasAbsolutizableUnit(value); // 添字の無い名前は登録表に無いので、長さとして解かない印も無い
                if (!replaceColor && !absolutize) continue;
                if (basis == null) basis = ownBasis(style, ctx, ownFontSize);
                style.putExtra(key, finishValue(ParsedValue.parse(value), replaceColor, !absolutize, basis, ownColor, ctx).text());
            }
        }
        computeLineWidths(style);
    }

    /**
     * 色の関数の中の {@code currentcolor} を置き換える色の文字列: 要素の {@code color}、宣言が無ければ親の算出値。{@code currentcolor}
     * を書いた値があるときだけ求める（親の色を要素ごとに文字列へ直さない）。
     */
    private static String currentColor(String color, Context ctx) {
        if (color == null && ctx.parent() != null) color = ctx.parent().cssProperty(CssProperty.COLOR);
        return color != null ? color : ComputedStyle.initialOf(CssPropertyIndex.COLOR);
    }

    /**
     * 1 つの宣言の算出値: 単位の px 化・色の関数の中の {@code currentcolor} の置き換え（書き換えなければ {@code value} そのもの）。素の
     * {@code currentcolor} は語のまま（CSS Color 4 §4.3。継承した子は子の色で解く。M7-6）。
     */
    private static ParsedValue finishValue(ParsedValue value, boolean replaceColor, boolean opaque, UnitBasis basis, String ownColor, Context ctx) {
        if (!opaque) value = UnitText.absolutizeUnits(value, basis);
        if (replaceColor) value = UnitText.resolveCurrentColorInColorFunctions(value, () -> currentColor(ownColor, ctx));
        return value;
    }

    /**
     * {@code text-align: match-parent} の算出値は、親の算出値の {@code start} / {@code end} を親の {@code direction} で解いた
     * {@code left} / {@code right}（それ以外は親の値そのもの。CSS Text 3 §7.1）。子孫はこの解いた値を継承する。
     */
    private static void resolveMatchParent(StyleTable style, Context ctx) {
        if (!KeywordMatch.is(style.textById(CssPropertyIndex.TEXT_ALIGN), "match-parent")) return;
        Style p = ctx.parent();
        io.github.bulixengine.core.css.model.TextAlign pa = p != null ? p.inherited.textAlign : null;
        boolean rtl = p != null && p.inherited.direction == io.github.bulixengine.core.css.model.PropertyKeywords.Direction.RTL;
        String resolved = pa == null ? (rtl ? "right" : "left") : switch (pa) {
            case START, MATCH_PARENT -> rtl ? "right" : "left";
            case END -> rtl ? "left" : "right";
            case LEFT -> "left";
            case RIGHT -> "right";
            case CENTER -> "center";
            case JUSTIFY -> "justify";
        };
        style.put(CssPropertyIndex.TEXT_ALIGN, SpecifiedValue.computed(CssPropertyIndex.TEXT_ALIGN, resolved));
    }


    /** 値の中の単位を px にするときの、要素の基準。{@code style} の {@code line-height} は算出済み（{@link #computedLineHeight}）。 */
    private static UnitBasis ownBasis(StyleTable style, Context ctx, float ownFontSize) {
        return basis(ctx, ownFontSize, ownLineHeightPx(style, ctx, ownFontSize),
                GlyphUnits.of(style, ctx.parent(), ownFontSize, ctx.glyphFonts(), ctx.language()), isVertical(style, ctx));
    }

    /** 算出を終えた表 {@code style} の要素の基準（要素が名指す規則の中の単位も、この基準で px にする。{@link NamedRules}）。 */
    static UnitBasis basisOf(StyleTable style, Context ctx) {
        SpecifiedValue fontSize = style.value(CssPropertyIndex.FONT_SIZE);
        return ownBasis(style, ctx, fontSize != null ? PackedCssValue.floatPayload(fontSize.length) : ctx.parentFontSize());
    }

    /** 字の大きさ {@code fontSize}・行の高さ {@code lineHeight} の要素の基準（ビューポート・根・コンテナは {@code ctx}）。 */
    private static UnitBasis basis(Context ctx, float fontSize, float lineHeight, GlyphUnits glyphs, boolean vertical) {
        boolean hasContainer = !Float.isNaN(ctx.containerW()) || !Float.isNaN(ctx.containerH());
        return new UnitBasis(ctx.viewportW(), ctx.viewportH(), fontSize, ctx.rootFontSize(), lineHeight, ctx.rootLineHeightPx(),
                ctx.containerW(), ctx.containerH(), glyphs, vertical, hasContainer ? ctx.containerVertical() : vertical);
    }

    /** 要素の書字方向が縦か（宣言が無ければ親から継承した値。{@code vi}・{@code vb} の軸。M8-4 ①）。 */
    private static boolean isVertical(StyleTable style, Context ctx) {
        String declared = style.textById(CssPropertyIndex.WRITING_MODE);
        if (declared != null) return WritingModes.isVertical(WritingModes.flowOf(declared.trim()));
        return ctx.parent() != null && WritingModes.isVertical(WritingModes.flowOf(ctx.parent().inherited.writingMode));
    }

    /** 要素の行の高さ（px）: 宣言した算出済みの {@code line-height}、宣言が無ければ親から継承した値。 */
    private static float ownLineHeightPx(StyleTable style, Context ctx, float fontSize) {
        String declared = style.textById(CssPropertyIndex.LINE_HEIGHT);
        if (declared != null) return lineHeightPx(StyleReader.lineHeightBits(declared), fontSize);
        return ctx.parent() != null ? lineHeightPx(ctx.parent().inherited, fontSize) : LengthUnits.normalLineHeight(fontSize);
    }

    /** 親の行の高さ（px）。{@code font-size}・{@code line-height} の中の {@code lh} の基準（親が無ければ親の字の {@code normal}）。 */
    private static float parentLineHeightPx(Context ctx) {
        Style p = ctx.parent();
        return p != null ? lineHeightPx(p.inherited, ctx.parentFontSize()) : LengthUnits.normalLineHeight(ctx.parentFontSize());
    }

    /** {@code in} の行の高さを、字の大きさ {@code fontSize} の要素が継いだときの px。 */
    private static float lineHeightPx(InheritedStyle in, float fontSize) {
        return lineHeightPx(StyleReader.lineHeightBits(in.lineHeightKind, in.lineHeightValue), fontSize);
    }

    /** 読んだ {@code line-height} {@code bits}（{@link StyleReader#lineHeightBits}）の、字の大きさ {@code fontSize} での px。 */
    static float lineHeightPx(long bits, float fontSize) {
        float value = Float.intBitsToFloat((int) bits);
        return switch ((byte) (bits >>> 32)) {
            case ComputedStyle.LH_NORMAL -> LengthUnits.normalLineHeight(fontSize);
            case ComputedStyle.LH_PX -> value;
            default -> value * fontSize;
        };
    }

    /**
     * 宣言した {@code line-height} の算出値: 長さと {@code %}（要素の字の大きさが基準）は px、数になる数式は数（CSS Inline 3 §4.2）。
     * 書き換えない値（{@code normal}・数）と読めない値は null。{@code basis} の {@code lh} は親の行の高さ。
     */
    static String computedLineHeight(SpecifiedValue declared, UnitBasis basis) {
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.valuesOf(declared.text, declared.values));
        if (values.size() != 1) return null;
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, new CssMath.Env((float) basis.fontSize(), basis, Map.of()));
            if (q == null || Double.isNaN(q.value())) return null;
            return switch (q.dimension()) {
                case LENGTH -> px((float) Math.max(0, q.value())); // 範囲の外の数式の答えは 0 に丸める（CSS Values 4 §10.12）
                case NUMBER -> StyleProperties.num((float) Math.max(0, q.value()));
                default -> null;
            };
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        float px = t == null ? Float.NaN : switch (t.type()) {
            case PERCENTAGE -> (float) (basis.fontSize() * t.number() / 100);
            case DIMENSION -> (float) LengthUnits.px(t.number(), t.unit(), basis);
            default -> Float.NaN;
        };
        return Float.isNaN(px) ? null : px(px);
    }

    /** 線種と幅の添字の組: 四辺の枠線・アウトライン・段の区切り線。 */
    private static final int[][] LINE_PAIRS = {
            {CssPropertyIndex.BORDER_TOP_STYLE, CssPropertyIndex.BORDER_TOP_WIDTH},
            {CssPropertyIndex.BORDER_RIGHT_STYLE, CssPropertyIndex.BORDER_RIGHT_WIDTH},
            {CssPropertyIndex.BORDER_BOTTOM_STYLE, CssPropertyIndex.BORDER_BOTTOM_WIDTH},
            {CssPropertyIndex.BORDER_LEFT_STYLE, CssPropertyIndex.BORDER_LEFT_WIDTH},
            {CssPropertyIndex.OUTLINE_STYLE, CssPropertyIndex.OUTLINE_WIDTH},
            {CssPropertyIndex.COLUMN_RULE_STYLE, CssPropertyIndex.COLUMN_RULE_WIDTH}};

    /**
     * {@code border-*-width} / {@code outline-width} の算出値。線種が {@code none} / {@code hidden} なら 0、
     * 線種があって幅が書かれていなければ初期値の {@code medium}（3px）。枠線の幅のキーワードは
     * CSS Backgrounds 3 §3.3 の UA の推奨値（thin 1px / medium 3px / thick 5px）。
     *
     * 何が壊れていたか: 以前は幅を線種と無関係に読んでいたため、{@code border-width: 2px} だけの箱に
     * 線種なしの枠が付き（ブラウザでは 0）、{@code border-style: solid} だけの箱には枠が付かなかった
     * （ブラウザでは 3px）。
     */
    private static void computeLineWidths(StyleTable style) {
        SpecifiedValue[] v = style.values;
        for (int[] pair : LINE_PAIRS) {
            int widthId = pair[1];
            SpecifiedValue lineStyle = v[pair[0]];
            SpecifiedValue width = v[widthId];
            if (lineStyle == null || KeywordMatch.is(lineStyle.text, "none") || KeywordMatch.is(lineStyle.text, "hidden")) {
                if (width != null) style.put(widthId, LINE_WIDTH_ZERO);
                continue;
            }
            if (width == null) {
                style.put(widthId, LINE_WIDTH_MEDIUM);
                continue;
            }
            String t = width.text;
            if (t.isBlank()) continue;
            if (KeywordMatch.is(t, "thin")) style.put(widthId, LINE_WIDTH_THIN);
            else if (KeywordMatch.is(t, "medium")) style.put(widthId, LINE_WIDTH_MEDIUM);
            else if (KeywordMatch.is(t, "thick")) style.put(widthId, LINE_WIDTH_THICK);
        }
    }

    /** 線の幅のキーワードの算出値（どの線の幅も同じ長さの種類なので、1 つの不変の値を全ての添字で共有する）。 */
    private static final SpecifiedValue LINE_WIDTH_ZERO = SpecifiedValue.computed(CssPropertyIndex.BORDER_TOP_WIDTH, "0"),
            LINE_WIDTH_THIN = SpecifiedValue.computed(CssPropertyIndex.BORDER_TOP_WIDTH, "1px"),
            LINE_WIDTH_MEDIUM = SpecifiedValue.computed(CssPropertyIndex.BORDER_TOP_WIDTH, "3px"),
            LINE_WIDTH_THICK = SpecifiedValue.computed(CssPropertyIndex.BORDER_TOP_WIDTH, "5px");

    private static void resolveCssWideKeywords(StyleTable style, Context ctx) {
        SpecifiedValue[] v = style.values;
        for (int id = 0; style.mayHaveWideKeyword && id < v.length; id++) {
            SpecifiedValue raw = v[id];
            if (raw == null) continue;
            CssWideKeyword kw = raw.wide;
            if (kw == null) continue;
            switch (kw) {
                case INHERIT -> putInheritedOrInitial(style, id, ctx);
                case INITIAL -> putInitial(style, id);
                // カスケードで解けなかった revert / revert-layer（UA 自身の revert や var() 経由）は unset と同じ
                case UNSET, REVERT, REVERT_LAYER -> {
                    if (ComputedStyle.isInheritedId(id)) putInheritedOrInitial(style, id, ctx);
                    else putInitial(style, id);
                }
            }
        }
        // 添字を持たない宣言（{@code --*} と未登録の名前）。親から共有したまま書き換えていない表は、親が解き終えた値
        if (style.extras == null || style.extrasFromParent) return;
        for (String key : style.extras.keySet().toArray(new String[0])) {
            CssWideKeyword kw = CssWideKeyword.of(style.extras.get(key));
            if (kw == null) continue;
            switch (kw) {
                case INHERIT -> putInheritedOrInitial(style, key, ctx);
                case INITIAL -> putInitial(style, key);
                case UNSET, REVERT, REVERT_LAYER -> {
                    if (PropertyRegistry.isInherited(key) || key.startsWith("--")) putInheritedOrInitial(style, key, ctx);
                    else putInitial(style, key);
                }
            }
        }
    }

    private static void putInheritedOrInitial(StyleTable style, int id, Context ctx) {
        String pv = ctx.parent() != null ? ctx.parent().cssProperty(ComputedStyle.CssPropertyId.name(id)) : null;
        if (pv != null) style.put(id, SpecifiedValue.of(id, pv)); // 親の値も算出で書き換え得る（親を名前の表から組んだ値など）
        else putInitial(style, id);
        if (ComputedStyle.isInheritedId(id)) return;
        if (style.taken == null) style.taken = new java.util.BitSet(CssPropertyIndex.LOGICAL_FIRST);
        style.taken.set(id);
    }

    private static void putInitial(StyleTable style, int id) {
        style.put(id, SpecifiedValue.initial(id));
    }

    private static void putInheritedOrInitial(StyleTable style, String key, Context ctx) {
        String parentValue = ctx.parent() != null ? ctx.parent().cssProperty(key) : null;
        if (parentValue != null) style.putExtra(key, parentValue);
        else putInitial(style, key);
    }

    private static void putInitial(StyleTable style, String key) {
        style.putExtra(key, PropertyRegistry.initialValue(key));
    }

    /** {@code font-size} の算出値（px）。書字方向で決まる単位（{@code vi}・{@code vb}）は横書きとして読む。 */
    static float resolveFontSize(SpecifiedValue value, Context ctx) {
        return resolveFontSize(value, ctx, false);
    }

    /**
     * {@code font-size} の算出値（px）。{@code %} と字の単位は<b>親の</b>字の大きさ・行の高さが基準（自身の大きさを決めている最中なので）。
     * 負の大きさと解けない値は宣言ごと無効で、親の値を継承したのと同じになる。{@code vertical} は要素の書字方向が縦か（{@code font-size: 1vi}
     * の軸。CSS Values 4 §6.1.2）。
     */
    static float resolveFontSize(SpecifiedValue value, Context ctx, boolean vertical) {
        float parent = ctx.parentFontSize();
        float px;
        String text = value.text;
        int unitAt;
        if (value.hasLength && PackedCssValue.kind(value.length) == PackedCssValue.K_LENGTH) { // px と % は解析のときに詰めてある
            px = PackedCssValue.resolveLength(value.length, parent);
        } else if ((unitAt = NumberScan.unitStart(text)) > 0 && unitAt < text.length()) { // 数と単位だけの字句は、木を作らずに読む
            px = (float) LengthUnits.px(NumberScan.value(text, unitAt), CssUnits.of(text, unitAt, text.length()), parentBasis(ctx, vertical));
        } else {
            px = fontSizeBySyntax(value, ctx, vertical);
        }
        return px >= 0 ? px : parent; // NaN も親の値
    }

    /** {@code font-size} の中の単位の基準（親の字）。 */
    private static UnitBasis parentBasis(Context ctx, boolean vertical) {
        float parent = ctx.parentFontSize();
        return basis(ctx, parent, parentLineHeightPx(ctx), GlyphUnits.of(null, ctx.parent(), parent, ctx.glyphFonts(), ctx.language()), vertical);
    }

    /** 数と単位だけでない {@code font-size}（語・数式・指数や逃がし文字のある寸法）の px。読めなければ NaN。 */
    private static float fontSizeBySyntax(SpecifiedValue value, Context ctx, boolean vertical) {
        String v = value.text.trim().toLowerCase(Locale.ROOT);
        float parent = ctx.parentFontSize();
        Float absolute = ABSOLUTE_SIZES.get(v);
        if (absolute != null) return absolute;
        if ("smaller".equals(v)) return parent / RELATIVE_SIZE_RATIO;
        if ("larger".equals(v)) return parent * RELATIVE_SIZE_RATIO;
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.valuesOf(value.text, value.values));
        if (values.size() != 1) return Float.NaN;
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, new CssMath.Env(parent, parentBasis(ctx, vertical), Map.of()));
            return q == null || q.dimension() != LengthResolver.Dimension.LENGTH ? Float.NaN : (float) q.value();
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        return t == null ? Float.NaN : switch (t.type()) {
            // 単位の無い数は 0 だけが長さ（CSS Values 4 §6.1。M7-2a で px 扱いを廃止）
            case NUMBER -> t.number() == 0 ? 0f : Float.NaN;
            case PERCENTAGE -> (float) (parent * t.number() / 100);
            case DIMENSION -> (float) LengthUnits.px(t.number(), t.unit(), parentBasis(ctx, vertical));
            default -> Float.NaN;
        };
    }

    static boolean isRelativeWeight(String text) {
        return KeywordMatch.is(text, "bolder") || KeywordMatch.is(text, "lighter");
    }

    /**
     * {@code bolder}・{@code lighter} の算出値: 親の太さから決まる数（CSS Fonts 4 §2.2 の表。M8-4 ③。以前は親に依らず 700・100 だった）。
     */
    static int relativeWeight(int parent, boolean bolder) {
        if (bolder) {
            if (parent < 350) return 400;
            if (parent < 550) return 700;
            return Math.max(parent, 900);
        }
        if (parent < 100) return parent;
        if (parent < 550) return 100;
        if (parent < 750) return 400;
        return 700;
    }

    /** px の値を算出値の文字列にする。整数なら小数点を付けない（ゴールデンの差分を読みやすくするため）。 */
    static String px(float value) {
        return CssNumbers.px(value);
    }

    /**
     * どのプロパティにも書ける CSS 全域キーワード。
     *
     * {@code revert} / {@code revert-layer} はカスケードの中で（巻き戻し先のオリジン・レイヤーが分かる場所で）、
     * それ以外は算出値を決める段（{@link ValueComputer}）で解く。
     */
    public enum CssWideKeyword {
        INHERIT, INITIAL, UNSET, REVERT, REVERT_LAYER;

        /** 値が CSS 全域キーワードならそれを、そうでなければ null を返す。 */
        public static CssWideKeyword of(String value) {
            if (value == null) return null;
            // 宣言ごと・算出のたびに全値へ呼ばれる。トリムの位置を 1 回だけ数え、長さで候補を絞ってから照合する（文字列は作らない）
            int s = 0, e = value.length();
            while (s < e && value.charAt(s) <= ' ') s++;
            while (e > s && value.charAt(e - 1) <= ' ') e--;
            return switch (e - s) {
                case 5 -> value.regionMatches(true, s, "unset", 0, 5) ? UNSET : null;
                case 6 -> value.regionMatches(true, s, "revert", 0, 6) ? REVERT : null;
                case 7 -> value.regionMatches(true, s, "inherit", 0, 7) ? INHERIT
                        : value.regionMatches(true, s, "initial", 0, 7) ? INITIAL : null;
                case 12 -> value.regionMatches(true, s, "revert-layer", 0, 12) ? REVERT_LAYER : null;
                default -> null;
            };
        }
    }
}
