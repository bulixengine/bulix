package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.kernel.style.CssUnits;

import com.nishiyu.enderframelib.core.css.model.*;

import com.nishiyu.enderframelib.core.css.CssParser.CssTokenizer;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssParser.MediaEnvironment;
import com.nishiyu.enderframelib.core.css.StyleSheet.CascadeOrigin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code @media} と {@code @supports} の条件式の評価。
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
     * メディアクエリリストを評価する。
     *
     * @param condition {@code @media} を除いた条件部（{@code "(min-width: 500px) and (max-width: 1000px)"} など）
     */
    public static boolean evaluateMediaQuery(String condition, MediaEnvironment env) {
        if (condition == null) return true;
        String cond = condition.trim();
        if (cond.toLowerCase(Locale.ROOT).startsWith("@media")) cond = cond.substring("@media".length()).trim();
        if (cond.isEmpty()) return true;

        // クエリリストのカンマは OR
        for (String query : CssTokenizer.splitSelectorList(cond)) {
            if (evaluateSingleQuery(query, env)) return true;
        }
        return false;
    }

    /**
     * {@code [not | only]? <media-type> [and <condition>]?} または {@code <condition>}。
     * メディアタイプは {@code all} と {@code screen} が真、それ以外（{@code print} など）は偽。
     */
    private static boolean evaluateSingleQuery(String query, MediaEnvironment env) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.startsWith("(") || q.startsWith("not (") || q.startsWith("not(")) {
            return evaluateCondition(q, feature -> evaluateMediaFeature(feature, env));
        }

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

        boolean result = "all".equals(type) || "screen".equals(type);
        if (!rest.isEmpty()) {
            if (!rest.startsWith("and")) return false; // 構文として無効なクエリは not all
            result &= evaluateCondition(rest.substring(3).trim(), feature -> evaluateMediaFeature(feature, env));
        }
        return negated != result;
    }

    /**
     * {@code @container} の条件部を、問い合わせコンテナの寸法で評価する。
     * 寸法の特性（{@code width} / {@code height} / {@code inline-size} / {@code block-size} / {@code aspect-ratio} /
     * {@code orientation}、{@code min-} / {@code max-} と範囲構文）と、{@code style(--name: value)} を書ける。
     * 寸法を測っていない・コンテナの種類が答えられない特性（{@code inline-size} のコンテナへの高さの問い合わせ）は偽。
     */
    public static boolean evaluateContainerQuery(String condition, ContainerBox box) {
        if (condition == null || condition.isBlank() || box == null) return false;
        return evaluateCondition(condition.trim(), feature -> evaluateContainerFeature(feature, box));
    }

    /** {@code @supports} の条件部を評価する。 */
    public static boolean evaluateSupports(String condition) {
        if (condition == null || condition.isBlank()) return false;
        return evaluateCondition(condition.trim(), AtRuleProcessor::evaluateSupportsFeature);
    }

    /** 括弧の中身を評価する関数（{@code @media} と {@code @supports} で中身の意味だけが違う）。 */
    private interface FeatureTest {
        boolean test(String inner);
    }

    /**
     * {@code not <in-parens>} / {@code <in-parens> [and <in-parens>]*} / {@code <in-parens> [or <in-parens>]*}。
     * {@code <in-parens>} は入れ子の条件か、括弧で囲んだ特性。
     */
    private static boolean evaluateCondition(String condition, FeatureTest test) {
        String c = condition.trim();
        String lower = c.toLowerCase(Locale.ROOT);
        if (lower.startsWith("not ") || lower.startsWith("not(")) {
            return !evaluateInParens(c.substring(3).trim(), test);
        }

        List<String> operands = new ArrayList<>();
        List<String> operators = new ArrayList<>();
        int i = 0;
        while (i < c.length()) {
            while (i < c.length() && Character.isWhitespace(c.charAt(i))) i++;
            if (i >= c.length()) break;
            int end = c.charAt(i) == '(' ? matchingParen(c, i) + 1 : functionEnd(c, i);
            if (end <= i) return false;
            operands.add(c.substring(i, end));
            i = end;
            while (i < c.length() && Character.isWhitespace(c.charAt(i))) i++;
            if (i >= c.length()) break;
            int wordEnd = i;
            while (wordEnd < c.length() && Character.isLetter(c.charAt(wordEnd))) wordEnd++;
            operators.add(c.substring(i, wordEnd).toLowerCase(Locale.ROOT));
            i = wordEnd;
        }
        if (operands.isEmpty()) return false;

        boolean isAnd = operators.stream().allMatch("and"::equals);
        boolean isOr = operators.stream().allMatch("or"::equals);
        if (!isAnd && !isOr) return false; // and と or の混在は括弧が要る（CSS の規定）

        boolean result = isAnd;
        for (String operand : operands) {
            boolean v = evaluateInParens(operand, test);
            result = isAnd ? result && v : result || v;
        }
        return result;
    }

    private static boolean evaluateInParens(String s, FeatureTest test) {
        String t = s.trim();
        if (t.startsWith("(") && matchingParen(t, 0) == t.length() - 1) {
            String inner = t.substring(1, t.length() - 1).trim();
            String lower = inner.toLowerCase(Locale.ROOT);
            if (inner.startsWith("(") || lower.startsWith("not ") || lower.startsWith("not(")) {
                return evaluateCondition(inner, test);
            }
            return test.test(inner);
        }
        // selector(...) などの関数形
        return test.test(t);
    }

    // ---- @media の特性

    private static boolean evaluateMediaFeature(String feature, MediaEnvironment env) {
        String f = feature.trim().toLowerCase(Locale.ROOT);
        int colon = f.indexOf(':');
        if (colon < 0) {
            if (f.contains("<") || f.contains(">") || f.contains("=")) return evaluateRange(f, env);
            return evaluateBooleanFeature(f, env);
        }
        String name = f.substring(0, colon).trim();
        String value = f.substring(colon + 1).trim();

        switch (name) {
            case "width", "min-width", "max-width" -> {
                return compare(name, env.width(), parseLength(value));
            }
            case "height", "min-height", "max-height" -> {
                return compare(name, env.height(), parseLength(value));
            }
            // Media Queries 4 §6.3: 1 CSS px あたりのデバイスピクセル（dppx / x / dpi / dpcm）
            case "resolution", "min-resolution", "max-resolution" -> {
                return compare(name, env.resolution(), parseResolution(value));
            }
            case "-webkit-device-pixel-ratio", "-webkit-min-device-pixel-ratio", "-webkit-max-device-pixel-ratio" -> {
                return compare(name.substring("-webkit-".length()), env.resolution(), parseNumber(value));
            }
            case "aspect-ratio", "min-aspect-ratio", "max-aspect-ratio" -> {
                double ratio = parseRatio(value);
                double actual = env.height() > 0 ? (double) env.width() / env.height() : Double.NaN;
                return !Double.isNaN(ratio) && !Double.isNaN(actual) && compare(name, actual, ratio);
            }
            case "orientation" -> {
                boolean portrait = env.height() >= env.width();
                return "portrait".equals(value) ? portrait : "landscape".equals(value) && !portrait;
            }
            case "prefers-color-scheme" -> {
                return "dark".equals(value) ? env.prefersDark() : "light".equals(value) && !env.prefersDark();
            }
            case "prefers-reduced-motion" -> {
                return "reduce".equals(value) ? env.prefersReducedMotion()
                        : "no-preference".equals(value) && !env.prefersReducedMotion();
            }
            case "prefers-contrast", "forced-colors", "prefers-reduced-transparency", "prefers-reduced-data" -> {
                return "no-preference".equals(value) || "none".equals(value);
            }
            // Minecraft はマウスで操作する（精密なポインタがあり、ホバーできる）
            case "hover", "any-hover" -> {
                return "hover".equals(value);
            }
            case "pointer", "any-pointer" -> {
                return "fine".equals(value);
            }
            case "color" -> {
                return parseLength(value) <= 8;
            }
            case "scripting" -> {
                return "none".equals(value);
            }
            default -> {
                return false; // 未知の特性は偽（CSS の規定）
            }
        }
    }

    private static boolean evaluateBooleanFeature(String name, MediaEnvironment env) {
        return switch (name) {
            case "width" -> env.width() > 0;
            case "height" -> env.height() > 0;
            case "resolution", "-webkit-device-pixel-ratio" -> env.resolution() > 0;
            case "color", "hover", "any-hover", "pointer", "any-pointer" -> true;
            case "prefers-reduced-motion" -> env.prefersReducedMotion();
            default -> false;
        };
    }

    /** 範囲構文 {@code (width >= 600px)} / {@code (400px < width <= 700px)}。 */
    private static boolean evaluateRange(String f, MediaEnvironment env) {
        return evaluateRange(f, name -> switch (name) {
            case "width" -> env.width();
            case "height" -> env.height();
            case "resolution" -> env.resolution();
            default -> isResolution(name) ? parseResolution(name) : parseLength(name);
        });
    }

    /** 範囲構文の本体。名前（{@code width} など）は {@code operand} が数にし、長さはそのまま解く。 */
    private static boolean evaluateRange(String f, java.util.function.ToDoubleFunction<String> operand) {
        List<String> parts = new ArrayList<>();
        List<String> ops = new ArrayList<>();
        int i = 0;
        int start = 0;
        while (i < f.length()) {
            char ch = f.charAt(i);
            if (ch == '<' || ch == '>' || ch == '=') {
                parts.add(f.substring(start, i).trim());
                int opEnd = i + 1;
                if (opEnd < f.length() && f.charAt(opEnd) == '=') opEnd++;
                ops.add(f.substring(i, opEnd));
                i = start = opEnd;
            } else {
                i++;
            }
        }
        parts.add(f.substring(start).trim());
        if (parts.size() != ops.size() + 1 || parts.size() < 2 || parts.size() > 3) return false;

        boolean result = true;
        for (int k = 0; k < ops.size(); k++) {
            double left = operand.applyAsDouble(parts.get(k));
            double right = operand.applyAsDouble(parts.get(k + 1));
            if (Double.isNaN(left) || Double.isNaN(right)) return false;
            result &= switch (ops.get(k)) {
                case "<" -> left < right;
                case "<=" -> left <= right;
                case ">" -> left > right;
                case ">=" -> left >= right;
                case "=" -> left == right;
                default -> false;
            };
        }
        return result;
    }

    private static boolean compare(String name, double actual, double limit) {
        if (Double.isNaN(limit)) return false;
        if (name.startsWith("min-")) return actual >= limit;
        if (name.startsWith("max-")) return actual <= limit;
        return actual == limit;
    }

    private static boolean isResolution(String v) {
        return !Double.isNaN(parseResolution(v));
    }

    /** 解像度（dppx に直す。単位の表は {@link CssUnits}）。1dppx = 96dpi、1dpcm = 96 / 2.54 dpi。 */
    private static double parseResolution(String v) {
        Token t = soleToken(v);
        return t != null && t.type() == CssSyntax.Type.DIMENSION ? CssUnits.dppx(t.number(), t.unit()) : Double.NaN;
    }

    private static Token soleToken(String v) {
        List<CssSyntax.ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(v));
        return values.size() == 1 ? CssSyntax.tokenOf(values.getFirst()) : null;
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
     * 長さ（CSS Values 4 §6.1。M8-4 ①。以前は単位の無い数を px として読み、{@code (min-width: 500)} が当たっていた）。数式も解く。
     */
    private static double parseLength(String v) {
        List<CssSyntax.ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(v));
        if (values.size() != 1) return Double.NaN;
        LengthResolver.Metrics m = LengthResolver.Metrics.of(Float.NaN, Float.NaN, Float.NaN, 16f, 16f);
        if (values.getFirst() instanceof CssSyntax.Function f) {
            LengthResolver.Quantity q = CssMath.evaluate(f, m);
            return q != null && q.dimension() == LengthResolver.Dimension.LENGTH ? q.value() : Double.NaN;
        }
        Token t = CssSyntax.tokenOf(values.getFirst());
        if (t == null) return Double.NaN;
        if (t.type() == CssSyntax.Type.NUMBER) return t.number() == 0 ? 0 : Double.NaN;
        if (t.type() != CssSyntax.Type.DIMENSION) return Double.NaN;
        return LengthResolver.toPixels((float) t.number(), t.unit(), m);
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

    private static boolean evaluateContainerFeature(String feature, ContainerBox box) {
        String f = feature.trim();
        if (f.regionMatches(true, 0, "style(", 0, 6) && f.endsWith(")")) {
            return evaluateStyleQuery(f.substring(6, f.length() - 1).trim(), box);
        }
        f = f.toLowerCase(Locale.ROOT);
        boolean sizeContainer = box.type() != ContainerType.NORMAL;
        if (!sizeContainer) return false;
        boolean bothAxes = box.type() == ContainerType.SIZE;

        int colon = f.indexOf(':');
        if (colon < 0) {
            if (f.contains("<") || f.contains(">") || f.contains("=")) {
                return evaluateRange(f, name -> containerOperand(name, box, bothAxes));
            }
            return isContainerFeature(f) && !Double.isNaN(containerOperand(f, box, bothAxes));
        }
        String name = f.substring(0, colon).trim();
        String value = f.substring(colon + 1).trim();
        switch (name) {
            case "width", "min-width", "max-width", "inline-size", "min-inline-size", "max-inline-size",
                 "height", "min-height", "max-height", "block-size", "min-block-size", "max-block-size": {
                double actual = containerOperand(name.startsWith("min-") || name.startsWith("max-") ? name.substring(4) : name,
                        box, bothAxes);
                return !Double.isNaN(actual) && compare(name, actual, parseLength(value));
            }
            case "aspect-ratio", "min-aspect-ratio", "max-aspect-ratio": {
                double ratio = parseRatio(value);
                return bothAxes && box.height() > 0 && !Double.isNaN(ratio) && compare(name, box.width() / box.height(), ratio);
            }
            case "orientation": {
                if (!bothAxes || Double.isNaN(box.height())) return false;
                boolean portrait = box.height() >= box.width();
                return "portrait".equals(value) ? portrait : "landscape".equals(value) && !portrait;
            }
            default:
                return false; // 未知の特性は偽（CSS の規定）
        }
    }

    /**
     * 範囲構文の名前を数にする。答えられない軸は NaN（比較は偽になる）。{@code inline-size}・{@code block-size} はコンテナの書字方向の
     * 行とブロックの寸法で、{@code container-type: inline-size} が答えられるのは行の軸だけ（縦書きなら高さ。CSS Contain 3 §6.1。
     * M8-4 ①。以前は横書きに決め打ちしていた）。
     */
    private static double containerOperand(String name, ContainerBox box, boolean bothAxes) {
        boolean answersWidth = bothAxes || !box.vertical();
        boolean answersHeight = bothAxes || box.vertical();
        return switch (name) {
            case "width" -> answersWidth ? box.width() : Double.NaN;
            case "height" -> answersHeight ? box.height() : Double.NaN;
            case "inline-size" -> box.inlineSize();
            case "block-size" -> bothAxes ? box.blockSize() : Double.NaN;
            case "aspect-ratio", "orientation" -> bothAxes && box.height() > 0 ? box.width() / box.height() : Double.NaN;
            default -> name.contains("/") ? parseRatio(name) : parseLength(name);
        };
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
    private static boolean evaluateStyleQuery(String body, ContainerBox box) {
        int colon = body.indexOf(':');
        String name = (colon < 0 ? body : body.substring(0, colon)).trim();
        if (!name.startsWith("--")) return false;
        String actual = box.customProperties().get(name);
        if (colon < 0) return actual != null && !actual.isBlank();
        String expected = body.substring(colon + 1).trim();
        if (actual == null) return false;
        return normalizeSpaces(actual).equalsIgnoreCase(normalizeSpaces(expected));
    }

    private static String normalizeSpaces(String s) {
        return s.trim().replaceAll("\\s+", " ");
    }

    // ---- @supports の特性

    /**
     * {@code (property: value)} は登録済みのプロパティ（とカスタムプロパティ）で、値を宣言として受け取るときだけ真
     * （{@link CompiledDeclarations#accepts}）。{@code selector(...)} はセレクタが解析できれば真。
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
        // 宣言を解析のときに受け取るのと同じ判定（文法・ショートハンドの展開・色・キーワード。M7-2a。CSS Conditional 3 §6.1）
        return CompiledDeclarations.accepts(property, value);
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
