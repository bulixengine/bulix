package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.kernel.style.KeywordMatch;
import com.nishiyu.enderframelib.core.kernel.style.PackedCssValue;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.LengthResolver.Metrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 指定値から算出値を作る段。
 *
 * 子が継承するのは<b>算出値</b>なので、ここで値を「親に掛け直されない形」にしておく。
 *
 * <ul>
 *   <li>CSS 全域キーワード（{@code inherit} / {@code initial} / {@code unset}）を親の算出値か初期値に置き換える</li>
 *   <li>{@code font-size} を親のフォントサイズとビューポートで px に解く</li>
 *   <li>それ以外の値の {@code em} / {@code rem} / {@code lh} / {@code rlh} / {@code cap} / コンテナ単位（{@code cqw} など）と
 *       絶対長さを px に解く（{@code %} とビューポート単位は使用値の段で解く）</li>
 *   <li>{@code line-height} の {@code %} を px に解く（単位の無い数値はそのまま継承する）</li>
 *   <li>{@code currentcolor} を {@code color} の算出値に置き換える</li>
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
     */
    record Context(Style parent, float parentFontSize, float rootFontSize,
                   int viewportW, int viewportH, float containerW, float containerH, float rootLineHeight) {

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
            return Float.isNaN(rootLineHeight) ? rootFontSize * LengthResolver.NORMAL_LINE_HEIGHT_EM : rootLineHeight;
        }
    }

    /** 絶対サイズのキーワード（CSS Fonts の medium = 16px からの比率表）。 */
    private static final Map<String, Float> ABSOLUTE_SIZES = Map.of(
            "xx-small", 9f, "x-small", 10f, "small", 13f, "medium", 16f,
            "large", 18f, "x-large", 24f, "xx-large", 32f, "xxx-large", 48f);
    /** {@code smaller} / {@code larger} の比率。 */
    private static final float RELATIVE_SIZE_RATIO = 1.2f;

    /** 長さとして解かない（文字列・名前・URL を持つ）プロパティ。 */
    private static final Set<String> OPAQUE_PROPERTIES = Set.of(
            CssProperty.FONT_FAMILY, CssProperty.CONTENT, CssProperty.SRC,
            CssProperty.ANIMATION_NAME, CssProperty.TRANSITION_PROPERTY, CssProperty.WILL_CHANGE,
            "grid-template-areas", "list-style-image", "background-image", "font");

    private ValueComputer() {}

    /** 添字ごとの、長さとして解かない（文字列・名前・URL を持つ）プロパティか。 */
    private static final boolean[] OPAQUE_BY_ID = new boolean[ComputedStyle.CssPropertyId.count()];

    static {
        for (String name : OPAQUE_PROPERTIES) {
            int id = ComputedStyle.idOf(name);
            if (id >= 0) OPAQUE_BY_ID[id] = true;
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
            ownFontSize = resolveFontSize(fontSize, ctx);
            style.put(CssPropertyIndex.FONT_SIZE, SpecifiedValue.computed(CssPropertyIndex.FONT_SIZE, px(ownFontSize)));
        }

        SpecifiedValue color = v[CssPropertyIndex.COLOR];
        if (color != null && KeywordMatch.is(color.text, "currentcolor")) {
            putInheritedOrInitial(style, CssPropertyIndex.COLOR, ctx);
        }

        Metrics metrics = null; // 書き換える値があるときだけ組む（ch・ex の書体を引く部品を含む）
        String ownColor = style.textById(CssPropertyIndex.COLOR); // currentcolor の置き換えは、color を解く前の値で

        // 表は要素が宣言した値だけを持つ（M5-8a）。継承する値は親が算出済みで、群を組むときに型付きのまま写すので、ここでは解かない
        for (int id = 0; id < v.length; id++) {
            SpecifiedValue raw = v[id];
            if (raw == null || id == CssPropertyIndex.FONT_SIZE) continue;
            boolean lineHeightPercent = id == CssPropertyIndex.LINE_HEIGHT && raw.text.trim().endsWith("%");
            boolean replaceColor = raw.currentColor && id != CssPropertyIndex.COLOR;
            if (!lineHeightPercent && !replaceColor && (!raw.absolutize || OPAQUE_BY_ID[id])) continue;
            if (metrics == null) metrics = unitMetrics(style, ctx, ownFontSize);
            String done = finishValue(raw.text, lineHeightPercent, replaceColor, OPAQUE_BY_ID[id], ownFontSize, metrics, ownColor, ctx);
            if (!done.equals(raw.text)) style.put(id, SpecifiedValue.computed(id, done));
        }
        // 添字を持たない宣言（未登録の名前）。{@code --*} は値を解かない（親から共有したまま書き換えていない表は {@code --*} だけ）
        if (style.extras != null && !style.extrasFromParent) {
            for (String key : style.extras.keySet().toArray(new String[0])) {
                if (key.startsWith("--")) continue;
                String value = style.extras.get(key);
                if (value == null) continue;
                boolean lineHeightPercent = CssProperty.LINE_HEIGHT.equals(key) && value.trim().endsWith("%");
                boolean replaceColor = !CssProperty.COLOR.equals(key) && UnitText.mentionsCurrentColor(value);
                boolean absolutize = !OPAQUE_PROPERTIES.contains(key) && UnitText.hasAbsolutizableUnit(value);
                if (!lineHeightPercent && !replaceColor && !absolutize) continue;
                if (metrics == null) metrics = unitMetrics(style, ctx, ownFontSize);
                style.putExtra(key, finishValue(value, lineHeightPercent, replaceColor, !absolutize, ownFontSize, metrics, ownColor, ctx));
            }
        }
        computeLineWidths(style);
        computeBlockSizeKeywords(style);
    }

    /**
     * {@code currentcolor} を置き換える色の文字列: 要素の {@code color}、宣言が無ければ親の算出値。{@code currentcolor} を書いた値が
     * あるときだけ求める（親の色を要素ごとに文字列へ直さない）。
     */
    private static String currentColor(String color, Context ctx) {
        if (color == null && ctx.parent() != null) color = ctx.parent().cssProperty(CssProperty.COLOR);
        return color != null ? color : ComputedStyle.initialOf(CssPropertyIndex.COLOR);
    }

    /** 1 つの宣言の算出値: {@code line-height} の %・単位の px 化・{@code currentcolor} の置き換え。 */
    private static String finishValue(String value, boolean lineHeightPercent, boolean replaceColor, boolean opaque,
                                      float fontPx, Metrics metrics, String ownColor, Context ctx) {
        if (lineHeightPercent) {
            Float pct = parseNumber(value.trim().substring(0, value.trim().length() - 1));
            if (pct != null) return px(fontPx * pct / 100f);
        }
        if (!opaque) value = UnitText.absolutizeUnits(value, metrics);
        if (replaceColor) value = UnitText.replaceCurrentColor(value, currentColor(ownColor, ctx));
        return value;
    }

    /**
     * ブロック方向の寸法（{@code height} / {@code min-height} / {@code max-height}）の
     * {@code min-content} / {@code max-content} / {@code fit-content} は、初期値と同じに振る舞う
     * （CSS Sizing 3 §5.1）。算出値を初期値に直しておけば、レイアウトの側は特別扱いしなくてよい。
     */
    /**
     * {@code text-align: match-parent} の算出値は、親の算出値の {@code start} / {@code end} を親の {@code direction} で解いた
     * {@code left} / {@code right}（それ以外は親の値そのもの。CSS Text 3 §7.1）。子孫はこの解いた値を継承する。
     */
    private static void resolveMatchParent(StyleTable style, Context ctx) {
        if (!KeywordMatch.is(style.textById(CssPropertyIndex.TEXT_ALIGN), "match-parent")) return;
        Style p = ctx.parent();
        com.nishiyu.enderframelib.core.css.model.TextAlign pa = p != null ? p.inherited.textAlign : null;
        String dir = p != null ? p.inherited.direction : null;
        boolean rtl = dir != null && "rtl".equalsIgnoreCase(dir.trim());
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

    private static void computeBlockSizeKeywords(StyleTable style) {
        SpecifiedValue[] v = style.values;
        for (int id : BLOCK_SIZE_IDS) {
            SpecifiedValue sv = v[id];
            if (sv == null) continue;
            String value = sv.text;
            if (KeywordMatch.is(value, "min-content") || KeywordMatch.is(value, "max-content")
                    || KeywordMatch.is(value, "fit-content") || KeywordMatch.trimmedStartsWithIgnoreCase(value, "fit-content(")) {
                style.put(id, SpecifiedValue.computed(id, id == CssPropertyIndex.MAX_HEIGHT ? "none" : "auto"));
            }
        }
    }

    private static final int[] BLOCK_SIZE_IDS = {CssPropertyIndex.HEIGHT, CssPropertyIndex.MIN_HEIGHT, CssPropertyIndex.MAX_HEIGHT};

    /**
     * 値の中の単位を px にするときの基準。{@code lh} はこの要素の行の高さ（数値なら font-size 倍、{@code normal} は
     * ビットマップフォントの行間込みの高さ）、{@code rlh} はルートの {@code normal}。
     */
    private static Metrics unitMetrics(StyleTable style, Context ctx, float ownFontSize) {
        String declared = trimmed(style.textById(CssPropertyIndex.LINE_HEIGHT));
        float lineHeight = declared == null && ctx.parent() != null
                ? inheritedLineHeightPx(ctx.parent().inherited, ownFontSize, ctx)
                : lineHeightPx(declared, ownFontSize, ctx.rootFontSize(), ctx.viewportW(), ctx.viewportH());
        return new Metrics(0, ctx.viewportW(), ctx.viewportH(), ownFontSize, ctx.rootFontSize(), lineHeight,
                ctx.rootLineHeightPx(), ctx.containerW(), ctx.containerH(),
                GlyphUnits.of(style, ctx.parent(), ownFontSize));
    }

    /**
     * {@code line-height} の宣言を px にする。数値は {@code font-size} 倍、長さはその長さ、{@code normal}（と読めない値）は
     * ビットマップフォントの行間込みの高さ。
     */
    /** 解釈済みの {@code line-height} の字句（読めない・単一の字句でないものは {@link #NO_TOKEN}）。再スタイルのたびに同じ宣言を読み直さない。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, Token> LINE_HEIGHT_TOKENS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Token NO_TOKEN = new Token(Type.BAD_STRING, null, 0, null, false, null, 0, 0);

    private static Token lineHeightToken(String declared) {
        Token cached = LINE_HEIGHT_TOKENS.get(declared);
        if (cached != null) return cached == NO_TOKEN ? null : cached;
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(declared));
        Token t = values.size() == 1 ? CssSyntax.tokenOf(values.getFirst()) : null;
        if (LINE_HEIGHT_TOKENS.size() < 256) LINE_HEIGHT_TOKENS.putIfAbsent(declared, t != null ? t : NO_TOKEN);
        return t;
    }

    /**
     * 宣言の無い要素の {@code line-height}（親の算出値を継承する）を px にする。親の型付きの値を読む: {@code normal}・px・数値は
     * 文字列に直さずに解き、それ以外の種類（親が絶対化しなかった % / em。通常は算出のときに px になっている）は
     * {@link #lineHeightPx} の文字列の解き方に合わせる。
     */
    private static float inheritedLineHeightPx(InheritedStyle parent, float fontSize, Context ctx) {
        return switch (parent.lineHeightKind) {
            case ComputedStyle.LH_NORMAL -> fontSize * LengthResolver.NORMAL_LINE_HEIGHT_EM;
            case ComputedStyle.LH_PX -> parent.lineHeightValue;
            case ComputedStyle.LH_NUMBER -> parent.lineHeightValue * fontSize;
            default -> lineHeightPx(trimmed(ctx.parent().cssProperty(CssProperty.LINE_HEIGHT)), fontSize, ctx.rootFontSize(),
                    ctx.viewportW(), ctx.viewportH());
        };
    }

    static float lineHeightPx(String declared, float fontSize, float rootFontSize, int viewportW, int viewportH) {
        float lineHeight = fontSize * LengthResolver.NORMAL_LINE_HEIGHT_EM;
        if (declared == null || declared.equalsIgnoreCase("normal")) return lineHeight;
        Token t = lineHeightToken(declared);
        if (t != null && t.type() == Type.NUMBER) {
            lineHeight = (float) (t.number() * fontSize);
        } else if (t != null && t.type() == Type.DIMENSION) {
            float px = LengthResolver.toPixels((float) t.number(), t.unit(),
                    Metrics.of(0, viewportW, viewportH, fontSize, rootFontSize));
            if (!Float.isNaN(px)) lineHeight = px;
        }
        return lineHeight;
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

    /**
     * 型付きの {@code font-size}。px・em・rem・% の値は解析のときに詰めた長さから解き、字句を読み直さない。それ以外（キーワード・式・
     * ほかの単位）は字句から解く。
     */
    static float resolveFontSize(SpecifiedValue value, Context ctx) {
        if (value.hasLength && PackedCssValue.kind(value.length) == PackedCssValue.K_LENGTH) {
            float n = PackedCssValue.floatPayload(value.length);
            float parent = ctx.parentFontSize();
            float result = switch (PackedCssValue.unit(value.length)) {
                case PackedCssValue.U_PX -> n;
                case PackedCssValue.U_EM -> n * parent;
                case PackedCssValue.U_REM -> n * ctx.rootFontSize();
                case PackedCssValue.U_PERCENT -> parent * n / 100f;
                default -> Float.NaN;
            };
            if (!Float.isNaN(result)) return result >= 0 ? result : parent;
        }
        return resolveFontSize(value.text, ctx);
    }

    /** font-size の em / % / smaller / larger は「親の」フォントサイズが基準。 */
    static float resolveFontSize(String value, Context ctx) {
        String v = value.trim().toLowerCase(Locale.ROOT);
        float parent = ctx.parentFontSize();
        Float absolute = ABSOLUTE_SIZES.get(v);
        if (absolute != null) return absolute;
        if ("smaller".equals(v)) return parent / RELATIVE_SIZE_RATIO;
        if ("larger".equals(v)) return parent * RELATIVE_SIZE_RATIO;

        // font-size の中では、em / lh などの基準は親のフォントサイズ（自身のサイズを決めている最中なので）
        Metrics metrics = new Metrics(parent, ctx.viewportW(), ctx.viewportH(), parent, ctx.rootFontSize(),
                parent * LengthResolver.NORMAL_LINE_HEIGHT_EM, ctx.rootFontSize() * LengthResolver.NORMAL_LINE_HEIGHT_EM,
                ctx.containerW(), ctx.containerH(), GlyphUnits.of(null, ctx.parent(), parent));
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(value));
        if (values.size() != 1) return parent;
        float result;
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = LengthResolver.evaluateMath(CssSyntax.serialize(f), metrics);
            result = q == null || (q.dimension() != LengthResolver.Dimension.LENGTH
                    && q.dimension() != LengthResolver.Dimension.NUMBER) ? Float.NaN : (float) q.value();
        } else {
            Token t = CssSyntax.tokenOf(values.getFirst());
            result = t == null ? Float.NaN : switch (t.type()) {
                // 単位の無い数値は px とみなす（エンジンの従来の扱い）
                case NUMBER -> (float) t.number();
                case PERCENTAGE -> parent * (float) t.number() / 100f;
                case DIMENSION -> LengthResolver.toPixels((float) t.number(), t.unit(), metrics);
                default -> Float.NaN;
            };
        }
        // 負のサイズと解けない値は宣言ごと無効なので、親の値を継承したのと同じになる
        return !Float.isNaN(result) && result >= 0 ? result : parent;
    }

    private static String trimmed(String s) {
        return s == null ? null : s.trim();
    }

    private static Float parseNumber(String s) {
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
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
