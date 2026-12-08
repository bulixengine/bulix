package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.kernel.style.CssUnits;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.LengthResolver.Metrics;

import java.util.List;
import java.util.Locale;

/**
 * 算出値の字句の置き換え（M5-8b で {@link ValueComputer} から分けた）: 値の中の寸法を px へ、{@code currentcolor} を色へ置き換える。
 * 置き換えるのは寸法・識別子のトークンだけで、文字列・{@code url()}・識別子の一部・16 進の色の中は触らない。
 * 置き換えるかどうかの判定（{@link #hasAbsolutizableUnit}・{@link #mentionsCurrentColor}）は、宣言を解析したときに 1 回だけ使う
 * （{@link SpecifiedValue}）。
 */
final class UnitText {
    private UnitText() {}

    static String px(float value) {
        return CssNumbers.px(value);
    }

    /**
     * 値の中のフォント相対の長さ（{@code em} / {@code rem} / {@code lh} / {@code rlh} / {@code cap} / {@code ch} / {@code ex}）・
     * コンテナ単位と絶対長さ（{@code pt} / {@code pc} / {@code in} / {@code cm} / {@code mm} / {@code q}）を px に置き換える。
     * 置き換えるのは寸法のトークンだけで、文字列・{@code url()}・識別子・16 進の色の中は触らない。
     * コンテナを知らない文脈の {@code cq*} は、仕様どおり小ビューポート単位（{@code vw} / {@code vh} …）に直す。
     */
    static String absolutizeUnits(String value, Metrics metrics) {
        // 寸法のトークン（数値の直後に単位）が 1 つも無い値（キーワード・色・単位なしの数値）は、字句解析も直列化もしない
        if (!mayContainDimension(value)) return value;
        List<ComponentValue> values = CssSyntax.parseComponentValues(value);
        // 置き換える寸法が 1 つも無ければ（px だけの値など）、直列化しない（値ごとに文字列を作って捨てていた）
        if (!anyReplaceableDimension(values, metrics)) return value;
        boolean[] changed = {false};
        String result = CssSyntax.serialize(values, token -> {
            if (token.type() != Type.DIMENSION) return token.raw();
            String unit = lowerUnit(token.unit());
            String replacement = replaceUnit(token, unit, metrics);
            if (replacement == null) return token.raw();
            changed[0] = true;
            return replacement;
        });
        return changed[0] ? result : value;
    }

    /** 値の木に、{@link #replaceUnit} が px などへ置き換える寸法のトークンがあるか（関数・ブロックの中も見る）。 */
    private static boolean anyReplaceableDimension(List<ComponentValue> values, Metrics metrics) {
        for (int i = 0, n = values.size(); i < n; i++) { // 反復子を作らない（値ごとに呼ばれる）
            ComponentValue v = values.get(i);
            switch (v) {
                case CssSyntax.Preserved p -> {
                    Token t = p.token();
                    if (t.type() == Type.DIMENSION && replaceUnit(t, lowerUnit(t.unit()), metrics) != null) return true;
                }
                case CssSyntax.Function f -> {
                    if (anyReplaceableDimension(f.args(), metrics)) return true;
                }
                case CssSyntax.Block b -> {
                    if (anyReplaceableDimension(b.body(), metrics)) return true;
                }
            }
        }
        return false;
    }

    /**
     * 値に、算出で px などへ置き換える寸法（{@link #replaceUnit} が null を返さない単位）があるか。置き換えるかどうかは単位だけで決まり
     * （基準の大きさに依らない）、解析のときに 1 回だけ求める（{@link SpecifiedValue#absolutize}）。
     */
    static boolean hasAbsolutizableUnit(String value) {
        if (!mayContainDimension(value)) return false;
        for (int i = 0, n = value.length(); i < n; i++) {
            char c = value.charAt(i);
            if (c == '\\' || c > 127) return hasAbsolutizableUnitByTokens(value); // 逃がし文字・ASCII の外は字句解析で
        }
        return scanForReplacedUnit(value);
    }

    /** {@link #hasAbsolutizableUnit} の字句解析による答え（基準。逃がし文字と ASCII の外の文字を含む値に使う）。 */
    static boolean hasAbsolutizableUnitByTokens(String value) {
        if (!mayContainDimension(value)) return false;
        return anyReplaceableDimension(CssSyntax.parseComponentValues(value), Metrics.of(0, 0, 0, 16f, 16f));
    }

    /**
     * ASCII だけの値を、CSS Syntax 3 の字句の区切り（文字列・{@code url()}・{@code #} の名前・識別子・数値と単位）だけ追って、置き換える単位を
     * 持つ寸法を探す（字句の木を作らない。解析のときに宣言ごとに呼ばれる）。
     */
    private static boolean scanForReplacedUnit(String v) {
        int n = v.length(), i = 0;
        while (i < n) {
            char c = v.charAt(i);
            if (c == '/' && i + 1 < n && v.charAt(i + 1) == '*') {
                int end = v.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
            } else if (c == '"' || c == '\'') {
                int end = v.indexOf(c, i + 1);
                i = end < 0 ? n : end + 1;
            } else if (c == '#') {
                i = skipName(v, i + 1);
            } else if (startsNumber(v, i)) {
                i = skipNumber(v, i);
                if (i < n && startsIdent(v, i)) {
                    int end = skipName(v, i);
                    if (unitIsReplaced(v.substring(i, end).toLowerCase(Locale.ROOT))) return true;
                    i = end;
                } else if (i < n && v.charAt(i) == '%') {
                    i++;
                }
            } else if (startsIdent(v, i)) {
                int end = skipName(v, i);
                if (end < n && v.charAt(end) == '(' && end - i == 3 && v.regionMatches(true, i, "url", 0, 3)) {
                    int q = end + 1;
                    while (q < n && v.charAt(q) <= ' ') q++;
                    if (q < n && v.charAt(q) != '"' && v.charAt(q) != '\'') { // 引用符の無い url( は ) までが 1 つの字句
                        int close = v.indexOf(')', q);
                        end = close < 0 ? n : close + 1;
                    }
                }
                i = end;
            } else {
                i++;
            }
        }
        return false;
    }

    private static boolean isNameStart(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_';
    }

    private static boolean isNameChar(char c) {
        return isNameStart(c) || (c >= '0' && c <= '9') || c == '-';
    }

    private static boolean isDigit(String v, int i) {
        return i < v.length() && v.charAt(i) >= '0' && v.charAt(i) <= '9';
    }

    private static boolean startsIdent(String v, int i) {
        char c = v.charAt(i);
        if (isNameStart(c)) return true;
        if (c != '-' || i + 1 >= v.length()) return false;
        char d = v.charAt(i + 1);
        return isNameStart(d) || d == '-';
    }

    private static boolean startsNumber(String v, int i) {
        char c = v.charAt(i);
        if (c >= '0' && c <= '9') return true;
        if (c == '.') return isDigit(v, i + 1);
        if (c == '+' || c == '-') return isDigit(v, i + 1) || (i + 2 < v.length() && v.charAt(i + 1) == '.' && isDigit(v, i + 2));
        return false;
    }

    private static int skipName(String v, int i) {
        while (i < v.length() && isNameChar(v.charAt(i))) i++;
        return i;
    }

    private static int skipNumber(String v, int i) {
        int n = v.length();
        if (v.charAt(i) == '+' || v.charAt(i) == '-') i++;
        while (isDigit(v, i)) i++;
        if (i + 1 < n && v.charAt(i) == '.' && isDigit(v, i + 1)) {
            i++;
            while (isDigit(v, i)) i++;
        }
        if (i < n && (v.charAt(i) == 'e' || v.charAt(i) == 'E')) {
            int j = i + 1;
            if (j < n && (v.charAt(j) == '+' || v.charAt(j) == '-')) j++;
            if (isDigit(v, j)) {
                i = j;
                while (isDigit(v, i)) i++;
            }
        }
        return i;
    }

    /** 単位（小文字）を算出で px などへ置き換えるか（{@link #replaceUnit} が null を返さない単位。基準の大きさに依らない）。 */
    private static boolean unitIsReplaced(String unit) {
        return CssUnits.replacedAtComputedTime(CssUnits.of(unit));
    }

    /** 値に書字方向で軸の決まる単位（{@code vi}・{@code vb}・{@code cqi}・{@code cqb} と小・大・動的の形）の寸法があるか。 */
    static boolean hasWritingAxisUnit(String value) {
        return mayEndAUnitWithIOrB(value) && anyUnit(CssSyntax.parseComponentValues(value),
                u -> u.axis == CssUnits.Axis.INLINE || u.axis == CssUnits.Axis.BLOCK);
    }

    /** 値に割合か、ビューポート・コンテナを基準にする単位の寸法があるか（箱の大きさで変わり得る値）。 */
    static boolean hasPercentOrViewportUnit(String value) {
        return value.indexOf('%') >= 0 || mayContainDimension(value) && anyUnit(CssSyntax.parseComponentValues(value),
                u -> u.basis == CssUnits.Basis.VIEWPORT || u.basis == CssUnits.Basis.CONTAINER);
    }

    private static boolean anyUnit(List<ComponentValue> values, java.util.function.Predicate<CssUnits.Unit> test) {
        for (ComponentValue v : values) {
            switch (v) {
                case CssSyntax.Preserved p -> {
                    CssUnits.Unit u = p.token().type() == Type.DIMENSION ? CssUnits.of(p.token().unit()) : null;
                    if (u != null && test.test(u)) return true;
                }
                case CssSyntax.Function f -> {
                    if (anyUnit(f.args(), test)) return true;
                }
                case CssSyntax.Block b -> {
                    if (anyUnit(b.body(), test)) return true;
                }
            }
        }
        return false;
    }

    /** 値の中に {@code currentcolor} の語があるか（識別子の一部でもよい。置き換えは字句で確かめる）。 */
    static boolean mentionsCurrentColor(String value) {
        return containsIgnoreCase(value, "currentcolor");
    }

    /**
     * 値に寸法のトークン（数値の直後に識別子が続く形）があり得るか。偽なら確実に無い（{@code 12px} の {@code 2p} のように、
     * 数字の直後に英字・{@code _}・{@code -}・{@code \}・非 ASCII が来る所が無い）。真は「あるかもしれない」。
     */
    /**
     * 数の直後の語が i か b で終わるか（{@code vi}・{@code cqb} などの候補。字句を組まずに文字だけで見る。宣言の値ごとに呼ばれるので
     * 写しを作らない）。
     */
    private static boolean mayEndAUnitWithIOrB(String value) {
        int n = value.length();
        for (int i = 0; i < n - 1; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') continue;
            int j = i + 1;
            while (j < n && Character.isLetter(value.charAt(j))) j++;
            if (j > i + 1) {
                char last = value.charAt(j - 1);
                if (last == 'i' || last == 'b' || last == 'I' || last == 'B') return true;
            }
            i = j - 1;
        }
        return false;
    }

    static boolean mayContainDimension(String value) {
        for (int i = 0, n = value.length() - 1; i < n; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') continue;
            char d = value.charAt(i + 1);
            if ((d >= 'a' && d <= 'z') || (d >= 'A' && d <= 'Z') || d == '_' || d == '-' || d == '\\' || d > 127) return true;
        }
        return false;
    }

    /** 単位の小文字形。もともと小文字なら写しを作らない（値ごと・寸法ごとに呼ばれる）。 */
    private static String lowerUnit(String unit) {
        for (int i = 0, n = unit.length(); i < n; i++) {
            char c = unit.charAt(i);
            if (c >= 'A' && c <= 'Z' || c > 127) return unit.toLowerCase(Locale.ROOT);
        }
        return unit;
    }

    /**
     * 換算して置き換える文字列。換算しない単位（px・ビューポート単位・時間・角度など）は null。行とブロックの軸の単位は書字方向で幅・高さの
     * 単位へ写す（{@code vi}・{@code vb} は要素の、{@code cqi}・{@code cqb} はコンテナの書字方向。M8-4 ①。以前は横書きに決め打ち）。
     */
    private static String replaceUnit(Token token, String unit, Metrics metrics) {
        CssUnits.Unit u = CssUnits.of(unit);
        if (!CssUnits.replacedAtComputedTime(u)) return null;
        float n = (float) token.number();
        return switch (u.basis) {
            case VIEWPORT -> numberText(token.number()) + CssUnits.viewportUnit(CssUnits.physical(u.axis, metrics.vertical())).text;
            case CONTAINER -> {
                CssUnits.Axis axis = CssUnits.physical(u.axis, metrics.containerVertical());
                // コンテナが無い: 小ビューポート単位にする（レイアウトがビューポートで解く）
                yield containerKnows(axis, metrics) ? px(n * LengthResolver.lengthUnitInPixels(u, metrics))
                        : numberText(token.number()) + CssUnits.viewportUnit(axis).text;
            }
            default -> px(n * LengthResolver.lengthUnitInPixels(u, metrics));
        };
    }

    /** その軸（幅・高さ・小さい方・大きい方）の寸法を、問い合わせコンテナが答えられるか。 */
    private static boolean containerKnows(CssUnits.Axis axis, Metrics metrics) {
        boolean width = !Float.isNaN(metrics.containerW());
        boolean height = !Float.isNaN(metrics.containerH());
        return switch (axis) {
            case WIDTH -> width;
            case HEIGHT -> height;
            default -> width && height;
        };
    }

    private static String numberText(double number) {
        return number == Math.rint(number) ? Long.toString((long) number) : Double.toString(number);
    }

    /** {@code currentcolor} を色の値で置き換える。識別子の一部（{@code mycurrentcolor}）は触らない。 */
    static String replaceCurrentColor(String value, String color) {
        if (color == null || !containsIgnoreCase(value, "currentcolor")) return value;
        boolean[] changed = {false};
        String result = CssSyntax.serialize(CssSyntax.parseComponentValues(value), token -> {
            if (token.type() == Type.IDENT && token.value().equalsIgnoreCase("currentcolor")) {
                changed[0] = true;
                return color;
            }
            return token.raw();
        });
        return changed[0] ? result : value;
    }

    /**
     * 色の関数（{@code color-mix()}・相対色・{@code light-dark()} など）の中の {@code currentcolor} だけを色の値 {@code color} で
     * 置き換える（M7-6）。素の {@code currentcolor}（{@code border-color: currentcolor}・影やグラデーションの色）は算出値でも語のまま
     * （CSS Color 4 §4.3）で、描く・{@code getComputedStyle} が要素の色で解く。色の関数の値は算出のときに 1 つの色に決める。
     */
    static String resolveCurrentColorInColorFunctions(String value, String color) {
        if (color == null || !containsIgnoreCase(value, "currentcolor")) return value;
        java.util.List<CssSyntax.ComponentValue> values = CssSyntax.parseComponentValues(value);
        java.util.Set<CssSyntax.Token> nested = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        collectNestedCurrentColor(values, false, nested);
        if (nested.isEmpty()) return value;
        return CssSyntax.serialize(values, token -> nested.contains(token) ? color : token.raw());
    }

    private static void collectNestedCurrentColor(java.util.List<CssSyntax.ComponentValue> values, boolean inColor,
                                                  java.util.Set<CssSyntax.Token> out) {
        for (CssSyntax.ComponentValue v : values) {
            switch (v) {
                case CssSyntax.Preserved p -> {
                    if (inColor && p.token().type() == Type.IDENT && p.token().value().equalsIgnoreCase("currentcolor")) out.add(p.token());
                }
                case CssSyntax.Function f -> collectNestedCurrentColor(f.args(), inColor || isColorFunction(f.name()), out);
                case CssSyntax.Block b -> collectNestedCurrentColor(b.body(), inColor, out);
            }
        }
    }

    private static boolean isColorFunction(String name) {
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "rgb", "rgba", "hsl", "hsla", "hwb", "lab", "lch", "oklab", "oklch", "color", "color-mix", "light-dark",
                 "contrast-color", "alpha", "device-cmyk" -> true;
            default -> false;
        };
    }

    /** {@code value.toLowerCase().contains(lowerNeedle)} と同じ（新しい文字列を作らない）。 */
    static boolean containsIgnoreCase(String value, String lowerNeedle) {
        int m = lowerNeedle.length();
        for (int i = 0, last = value.length() - m; i <= last; i++) {
            if (value.regionMatches(true, i, lowerNeedle, 0, m)) return true;
        }
        return false;
    }
}
