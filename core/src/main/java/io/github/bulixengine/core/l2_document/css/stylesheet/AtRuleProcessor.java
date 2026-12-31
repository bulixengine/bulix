package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;


import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.CssTokenizer;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.Condition;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerType;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser.MediaEnvironment;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

/**
 * {@code @media}・{@code @container}・{@code @supports} の条件式の読み取り。規則は読んだ条件（{@link Condition}）を持ち、
 * 環境やコンテナが変わるたびに字句を読み直さない。
 *
 * ブロックの切り出し自体は {@link CssTokenizer} が行うため、以前の
 * 「@media の中身を文字列として平坦化してから正規表現で再マッチする」処理は不要になった。
 * ここに残るのは条件の真偽判定だけ。
 *
 * 評価規則は CSS に従い、1 つのクエリ内の {@code and} は AND、
 * クエリリストの {@code ,} は OR。
 *
 * 何が壊れていたか: 以前は {@code min-width} / {@code max-width} を正規表現で拾うだけで、
 * それ以外の特性（{@code prefers-*}・{@code orientation}・{@code height} など）と
 * {@code @supports} の条件は「無いもの」として常に真になっていた。
 * {@code @media (prefers-color-scheme: dark)} と {@code (prefers-color-scheme: light)} の
 * 両方のルールが同時に効いていた。
 */
public final class AtRuleProcessor {

    private AtRuleProcessor() {}

    /** 幅だけが分かっている呼び出し用。 */
    public static boolean evaluateMediaQuery(String condition, int rootW) {
        return evaluateMediaQuery(condition, MediaEnvironment.of(rootW, 0));
    }

    /**
     * 字句しか無い呼び出し（{@code matchMedia}・{@code sizes}）の、メディアクエリリストの真偽。規則は {@link #mediaQuery} で読んだ条件を持つ。
     *
     * @param condition {@code @media} を除いた条件部（{@code "(min-width: 500px) and (max-width: 1000px)"} など）
     */
    public static boolean evaluateMediaQuery(String condition, MediaEnvironment env) {
        return condition == null || mediaQuery(condition).holds(env);
    }

    /** メディアクエリリスト（カンマは OR）を読む。空の条件は真。 */
    static Condition<MediaEnvironment> mediaQuery(String condition) {
        String cond = condition.trim();
        if (cond.toLowerCase(Locale.ROOT).startsWith("@media")) cond = cond.substring("@media".length()).trim();
        if (cond.isEmpty()) return new Condition<>(condition, env -> true);
        List<Predicate<MediaEnvironment>> queries = new ArrayList<>(1);
        for (String query : CssTokenizer.splitSelectorList(cond)) queries.add(singleQuery(query));
        return new Condition<>(condition, any(queries));
    }

    /**
     * {@code [not | only]? <media-type> [and <condition>]?} または {@code <condition>}。
     * メディアタイプは {@code all} と {@code screen} が真、それ以外（{@code print} など）は偽。
     */
    private static Predicate<MediaEnvironment> singleQuery(String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.startsWith("(") || q.startsWith("not (") || q.startsWith("not(")) return condition(q, AtRuleProcessor::mediaFeature);

        boolean negated = false;
        if (q.startsWith("only ")) {
            q = q.substring(5).trim();
        } else if (q.startsWith("not ")) {
            negated = true;
            q = q.substring(4).trim();
        }
        int sp = q.indexOf(' ');
        String type = sp < 0 ? q : q.substring(0, sp);
        String rest = sp < 0 ? "" : q.substring(sp + 1).trim();

        boolean screen = "all".equals(type) || "screen".equals(type);
        Predicate<MediaEnvironment> result = env -> screen;
        if (!rest.isEmpty()) {
            if (!rest.startsWith("and")) return env -> false; // 構文として無効なクエリは not all
            result = result.and(condition(rest.substring(3).trim(), AtRuleProcessor::mediaFeature));
        }
        return negated ? result.negate() : result;
    }

    /**
     * {@code @container} の条件部を読む。
     * 寸法の特性（{@code width} / {@code height} / {@code inline-size} / {@code block-size} / {@code aspect-ratio} /
     * {@code orientation}、{@code min-} / {@code max-} と範囲構文）と、{@code style(--name: value)} を書ける。
     * 寸法を測っていない・コンテナの種類が答えられない特性（{@code inline-size} のコンテナへの高さの問い合わせ）は偽。
     */
    static Condition<ContainerBox> containerQuery(String condition) {
        return new Condition<>(condition, condition.isBlank() ? box -> false : condition(condition.trim(), AtRuleProcessor::containerFeature));
    }

    /** {@code @supports} の条件部を評価する（相手が無いので、読んだその場で決まる）。 */
    public static boolean evaluateSupports(String condition) {
        if (condition == null || condition.isBlank()) return false;
        return AtRuleProcessor.<Void>condition(condition.trim(), feature -> {
            boolean supported = evaluateSupportsFeature(feature);
            return none -> supported;
        }).test(null);
    }

    /** 括弧の中身を読む関数（{@code @media}・{@code @container}・{@code @supports} で中身の意味だけが違う）。 */
    private interface FeatureReader<E> {
        Predicate<E> read(String inner);
    }

    /**
     * {@code not <in-parens>} / {@code <in-parens> [and <in-parens>]*} / {@code <in-parens> [or <in-parens>]*}。
     * {@code <in-parens>} は入れ子の条件か、括弧で囲んだ特性。
     */
    private static <E> Predicate<E> condition(String condition, FeatureReader<E> feature) {
        String c = condition.trim();
        String lower = c.toLowerCase(Locale.ROOT);
        if (lower.startsWith("not ") || lower.startsWith("not(")) return inParens(c.substring(3).trim(), feature).negate();

        List<Predicate<E>> operands = new ArrayList<>();
        List<String> operators = new ArrayList<>();
        int i = 0;
        while (i < c.length()) {
            while (i < c.length() && Character.isWhitespace(c.charAt(i))) i++;
            if (i >= c.length()) break;
            int end = c.charAt(i) == '(' ? matchingParen(c, i) + 1 : functionEnd(c, i);
            if (end <= i) return e -> false;
            operands.add(inParens(c.substring(i, end), feature));
            i = end;
            while (i < c.length() && Character.isWhitespace(c.charAt(i))) i++;
            if (i >= c.length()) break;
            int wordEnd = i;
            while (wordEnd < c.length() && Character.isLetter(c.charAt(wordEnd))) wordEnd++;
            operators.add(c.substring(i, wordEnd).toLowerCase(Locale.ROOT));
            i = wordEnd;
        }
        if (operands.isEmpty()) return e -> false;
        if (operators.stream().allMatch("and"::equals)) return all(operands);
        return operators.stream().allMatch("or"::equals) ? any(operands) : e -> false; // and と or の混在は括弧が要る（CSS の規定）
    }

    private static <E> Predicate<E> all(List<Predicate<E>> of) {
        Predicate<E> out = of.getFirst();
        for (int i = 1; i < of.size(); i++) out = out.and(of.get(i));
        return out;
    }

    private static <E> Predicate<E> any(List<Predicate<E>> of) {
        Predicate<E> out = e -> false;
        for (Predicate<E> p : of) out = out.or(p);
        return out;
    }

    private static <E> Predicate<E> inParens(String s, FeatureReader<E> feature) {
        String t = s.trim();
        if (t.startsWith("(") && matchingParen(t, 0) == t.length() - 1) {
            String inner = t.substring(1, t.length() - 1).trim();
            String lower = inner.toLowerCase(Locale.ROOT);
            if (inner.startsWith("(") || lower.startsWith("not ") || lower.startsWith("not(")) return condition(inner, feature);
            return feature.read(inner);
        }
        // selector(...) などの関数形
        return feature.read(t);
    }

    // ---- @media の特性

    private static Predicate<MediaEnvironment> mediaFeature(String feature) {
        String f = feature.trim().toLowerCase(Locale.ROOT);
        int colon = f.indexOf(':');
        if (colon < 0) {
            if (f.contains("<") || f.contains(">") || f.contains("=")) return range(f, AtRuleProcessor::mediaOperand);
            return booleanFeature(f);
        }
        String name = f.substring(0, colon).trim();
        String value = f.substring(colon + 1).trim();

        return switch (name) {
            case "width", "min-width", "max-width" -> compare(name, MediaEnvironment::width, parseLength(value));
            case "height", "min-height", "max-height" -> compare(name, MediaEnvironment::height, parseLength(value));
            // Media Queries 4 §6.3: 1 CSS px あたりのデバイスピクセル（dppx / x / dpi / dpcm）
            case "resolution", "min-resolution", "max-resolution" -> compare(name, MediaEnvironment::resolution, parseResolution(value));
            case "-webkit-device-pixel-ratio", "-webkit-min-device-pixel-ratio", "-webkit-max-device-pixel-ratio" ->
                    compare(name.substring("-webkit-".length()), MediaEnvironment::resolution, parseNumber(value));
            case "aspect-ratio", "min-aspect-ratio", "max-aspect-ratio" ->
                    compare(name, env -> env.height() > 0 ? (double) env.width() / env.height() : Double.NaN, parseRatio(value));
            case "orientation" -> orientation(value, env -> env.height() >= env.width());
            case "prefers-color-scheme" -> env -> "dark".equals(value) ? env.prefersDark() : "light".equals(value) && !env.prefersDark();
            case "prefers-reduced-motion" -> env -> "reduce".equals(value) ? env.prefersReducedMotion()
                    : "no-preference".equals(value) && !env.prefersReducedMotion();
            case "prefers-contrast", "forced-colors", "prefers-reduced-transparency", "prefers-reduced-data" ->
                    constant("no-preference".equals(value) || "none".equals(value));
            // Minecraft はマウスで操作する（精密なポインタがあり、ホバーできる）
            case "hover", "any-hover" -> constant("hover".equals(value));
            case "pointer", "any-pointer" -> constant("fine".equals(value));
            case "color" -> constant(parseLength(value) <= 8);
            case "scripting" -> constant("none".equals(value));
            default -> constant(false); // 未知の特性は偽（CSS の規定）
        };
    }

    private static <E> Predicate<E> constant(boolean value) {
        return e -> value;
    }

    private static <E> Predicate<E> orientation(String value, Predicate<E> portrait) {
        return "portrait".equals(value) ? portrait : "landscape".equals(value) ? portrait.negate() : constant(false);
    }

    private static Predicate<MediaEnvironment> booleanFeature(String name) {
        return switch (name) {
            case "width" -> env -> env.width() > 0;
            case "height" -> env -> env.height() > 0;
            case "resolution", "-webkit-device-pixel-ratio" -> env -> env.resolution() > 0;
            case "color", "hover", "any-hover", "pointer", "any-pointer" -> constant(true);
            case "prefers-reduced-motion" -> MediaEnvironment::prefersReducedMotion;
            default -> constant(false);
        };
    }

    /** 範囲構文 {@code (width >= 600px)} / {@code (400px < width <= 700px)} の項。 */
    private static ToDoubleFunction<MediaEnvironment> mediaOperand(String name) {
        switch (name) {
            case "width": return MediaEnvironment::width;
            case "height": return MediaEnvironment::height;
            case "resolution": return MediaEnvironment::resolution;
            default:
                double dppx = parseResolution(name), v = Double.isNaN(dppx) ? parseLength(name) : dppx;
                return env -> v;
        }
    }

    /** 範囲構文の本体。項（名前か値）は {@code operand} が読み、答えられない項は NaN（比較は偽になる）。 */
    private static <E> Predicate<E> range(String f, Function<String, ToDoubleFunction<E>> operand) {
        List<ToDoubleFunction<E>> parts = new ArrayList<>(3);
        List<String> ops = new ArrayList<>(2);
        int i = 0;
        int start = 0;
        while (i < f.length()) {
            char ch = f.charAt(i);
            if (ch == '<' || ch == '>' || ch == '=') {
                parts.add(operand.apply(f.substring(start, i).trim()));
                int opEnd = i + 1;
                if (opEnd < f.length() && f.charAt(opEnd) == '=') opEnd++;
                ops.add(f.substring(i, opEnd));
                i = start = opEnd;
            } else {
                i++;
            }
        }
        parts.add(operand.apply(f.substring(start).trim()));
        if (parts.size() > 3) return constant(false);

        List<Predicate<E>> pairs = new ArrayList<>(2);
        for (int k = 0; k < ops.size(); k++) pairs.add(compared(parts.get(k), ops.get(k), parts.get(k + 1)));
        return all(pairs);
    }

    private static <E> Predicate<E> compared(ToDoubleFunction<E> left, String op, ToDoubleFunction<E> right) {
        return switch (op) { // NaN との比較はどれも偽
            case "<" -> e -> left.applyAsDouble(e) < right.applyAsDouble(e);
            case "<=" -> e -> left.applyAsDouble(e) <= right.applyAsDouble(e);
            case ">" -> e -> left.applyAsDouble(e) > right.applyAsDouble(e);
            case ">=" -> e -> left.applyAsDouble(e) >= right.applyAsDouble(e);
            case "=" -> e -> left.applyAsDouble(e) == right.applyAsDouble(e);
            default -> constant(false);
        };
    }

    /** 特性 {@code name}（{@code min-}・{@code max-} つきなら以上・以下）の値と限り {@code limit} の比較（どちらかが NaN なら偽）。 */
    private static <E> Predicate<E> compare(String name, ToDoubleFunction<E> actual, double limit) {
        if (name.startsWith("min-")) return e -> actual.applyAsDouble(e) >= limit;
        if (name.startsWith("max-")) return e -> actual.applyAsDouble(e) <= limit;
        return e -> actual.applyAsDouble(e) == limit;
    }

    /** 解像度（dppx に直す。単位の表は {@link CssUnits}）。1dppx = 96dpi、1dpcm = 96 / 2.54 dpi。 */
    private static double parseResolution(String v) {
        Token t = CssSyntax.soleToken(CssSyntax.trim(CssSyntax.parseComponentValues(v)));
        return t != null && t.type() == CssSyntax.Type.DIMENSION ? CssUnits.dppx(t.number(), t.unit()) : Double.NaN;
    }

    private static double parseNumber(String v) {
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /**
     * メディアクエリ・コンテナクエリの長さ。字の単位は初期値の 16px（CSS の規定でルートの font-size ではない）。単位の無い数は 0 だけが
     * 長さ（CSS Values 4 §6.1。BX-325 ①。以前は単位の無い数を px として読み、{@code (min-width: 500)} が当たっていた）。数式も解く。
     */
    private static double parseLength(String v) {
        List<CssSyntax.ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(v));
        if (values.size() != 1) return Double.NaN;
        UnitBasis basis = UnitBasis.initial(Float.NaN, Float.NaN);
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, CssMath.Env.of(basis));
            return q != null && q.dimension() == LengthResolver.Dimension.LENGTH ? q.value() : Double.NaN;
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        if (t == null) return Double.NaN;
        if (t.type() == CssSyntax.Type.NUMBER) return t.number() == 0 ? 0 : Double.NaN;
        if (t.type() != CssSyntax.Type.DIMENSION) return Double.NaN;
        return (float) LengthUnits.px(t.number(), t.unit(), basis);
    }

    private static double parseRatio(String v) {
        int slash = v.indexOf('/');
        try {
            if (slash < 0) return Double.parseDouble(v.trim());
            double den = Double.parseDouble(v.substring(slash + 1).trim());
            return den == 0 ? Double.NaN : Double.parseDouble(v.substring(0, slash).trim()) / den;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ---- @container の特性

    private static Predicate<ContainerBox> containerFeature(String feature) {
        String f = feature.trim();
        if (f.regionMatches(true, 0, "style(", 0, 6) && f.endsWith(")")) return styleFeature(f.substring(6, f.length() - 1).trim());
        return ((Predicate<ContainerBox>) ContainerBox::isSizeContainer).and(sizeFeature(f.toLowerCase(Locale.ROOT)));
    }

    private static Predicate<ContainerBox> sizeFeature(String f) {
        int colon = f.indexOf(':');
        if (colon < 0) {
            if (f.contains("<") || f.contains(">") || f.contains("=")) return range(f, AtRuleProcessor::containerOperand);
            if (!isContainerFeature(f)) return constant(false);
            ToDoubleFunction<ContainerBox> actual = containerOperand(f);
            return box -> !Double.isNaN(actual.applyAsDouble(box));
        }
        String name = f.substring(0, colon).trim();
        String value = f.substring(colon + 1).trim();
        return switch (name) {
            case "width", "min-width", "max-width", "inline-size", "min-inline-size", "max-inline-size",
                 "height", "min-height", "max-height", "block-size", "min-block-size", "max-block-size" ->
                    compare(name, containerOperand(name.startsWith("min-") || name.startsWith("max-") ? name.substring(4) : name), parseLength(value));
            case "aspect-ratio", "min-aspect-ratio", "max-aspect-ratio" -> compare(name, containerOperand("aspect-ratio"), parseRatio(value));
            case "orientation" -> ((Predicate<ContainerBox>) box -> box.type() == ContainerType.SIZE && !Float.isNaN(box.height()))
                    .and(orientation(value, box -> box.height() >= box.width()));
            default -> constant(false); // 未知の特性は偽（CSS の規定）
        };
    }

    /**
     * 範囲構文の名前を数にする。答えられない軸は NaN（比較は偽になる）。{@code inline-size}・{@code block-size} はコンテナの書字方向の
     * 行とブロックの寸法で、{@code container-type: inline-size} が答えられるのは行の軸だけ（縦書きなら高さ。CSS Contain 3 §6.1。
     * BX-325 ①。以前は横書きに決め打ちしていた）。
     */
    private static ToDoubleFunction<ContainerBox> containerOperand(String name) {
        switch (name) {
            case "width": return box -> box.type() == ContainerType.SIZE || !box.vertical() ? box.width() : Double.NaN;
            case "height": return box -> box.type() == ContainerType.SIZE || box.vertical() ? box.height() : Double.NaN;
            case "inline-size": return ContainerBox::inlineSize;
            case "block-size": return box -> box.type() == ContainerType.SIZE ? box.blockSize() : Double.NaN;
            case "aspect-ratio", "orientation":
                return box -> box.type() == ContainerType.SIZE && box.height() > 0 ? box.width() / box.height() : Double.NaN;
            default:
                double v = name.contains("/") ? parseRatio(name) : parseLength(name);
                return box -> v;
        }
    }

    private static boolean isContainerFeature(String name) {
        return switch (name) {
            case "width", "height", "inline-size", "block-size", "aspect-ratio", "orientation" -> true;
            default -> false;
        };
    }

    /**
     * {@code style(--name: value)}（コンテナのカスタムプロパティの算出値との一致）と
     * {@code style(--name)}（値が空でない）。値の比較は空白をそろえた文字列で行う。
     */
    private static Predicate<ContainerBox> styleFeature(String body) {
        int colon = body.indexOf(':');
        String name = (colon < 0 ? body : body.substring(0, colon)).trim();
        if (!name.startsWith("--")) return constant(false);
        String expected = colon < 0 ? null : normalizeSpaces(body.substring(colon + 1));
        return box -> {
            String actual = box.customProperties().get(name);
            if (actual == null) return false;
            return expected == null ? !actual.isBlank() : normalizeSpaces(actual).equalsIgnoreCase(expected);
        };
    }

    private static String normalizeSpaces(String s) {
        return s.trim().replaceAll("\\s+", " ");
    }

    // ---- @supports の特性

    /**
     * {@code (property: value)} は登録済みのプロパティ（とカスタムプロパティ）で、値を宣言として受け取るときだけ真
     * （{@link DeclarationCheck#accepts}）。{@code selector(...)} はセレクタが解析できれば真。
     */
    private static boolean evaluateSupportsFeature(String feature) {
        String f = feature.trim();
        String lower = f.toLowerCase(Locale.ROOT);
        if (lower.startsWith("selector(") && f.endsWith(")")) {
            try {
                return SelectorParser.parse(f.substring(9, f.length() - 1).trim(), CascadeOrigin.AUTHOR, false).isSupported();
            } catch (RuntimeException e) {
                return false;
            }
        }
        int colon = f.indexOf(':');
        if (colon <= 0) return false;
        String property = f.substring(0, colon).trim().toLowerCase(Locale.ROOT);
        String value = f.substring(colon + 1).trim();
        if (value.isEmpty()) return false;
        if (property.startsWith("--")) return true;
        if (PropertyRegistry.get(property) == null) return false;
        // 条件の宣言は !important を付けて書いてよい（宣言として読む。CSS Conditional 3 §6.1。WPT at-supports-007）
        value = withoutImportant(value);
        if (value.isEmpty()) return false;
        // 宣言を解析のときに受け取るのと同じ判定（文法・ショートハンドの展開・色・キーワード。BX-317A。CSS Conditional 3 §6.1）
        return DeclarationCheck.accepts(property, value);
    }

    /** 末尾の {@code !important}（{@code !} と語の間の空白を許す）を除いた値。 */
    private static String withoutImportant(String value) {
        String v = value.strip();
        if (!v.regionMatches(true, Math.max(0, v.length() - 9), "important", 0, 9)) return v;
        String head = v.substring(0, v.length() - 9).stripTrailing();
        return head.endsWith("!") ? head.substring(0, head.length() - 1).strip() : v;
    }

    private static int matchingParen(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) return i;
        }
        return -1;
    }

    /** {@code selector(...)} のような関数形の終わり。関数でなければ次の空白まで。 */
    private static int functionEnd(String s, int start) {
        int i = start;
        while (i < s.length() && !Character.isWhitespace(s.charAt(i)) && s.charAt(i) != '(') i++;
        if (i < s.length() && s.charAt(i) == '(') {
            int close = matchingParen(s, i);
            return close < 0 ? -1 : close + 1;
        }
        return i;
    }
}
