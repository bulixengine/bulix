package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * CSS の色（CSS Color 4 / 5）を ARGB に解く。
 *
 * 読める形: 16 進・名前付き色・{@code rgb()} / {@code hsl()} / {@code hwb()} / {@code lab()} / {@code lch()} /
 * {@code oklab()} / {@code oklch()} / {@code color()}・{@code color-mix()}・相対色（{@code rgb(from red r g b)}）。
 * 成分は {@code none}（欠けた成分）と {@code calc()} を書ける。値は {@link CssSyntax} のトークンとして読み、
 * 正規表現は使わない。
 *
 * sRGB の色域の外にある色（{@code oklch(0.7 0.4 150)} など）は、CSS Color 4 §13.2 の
 * OKLCH の彩度を詰める方法で色域に写す。{@code rgb()} / {@code hsl()} / {@code hwb()} と
 * {@code color(srgb …)} の範囲外の値は、仕様どおり切り詰める。
 *
 * 何が壊れていたか:
 * <ul>
 *   <li>{@code #RRGGBBAA} を 16 進の整数のまま ARGB として返していたので、{@code #ff000080}（半透明の赤）が
 *       {@code 0xFF000080}（不透明の暗い青）になっていた。{@code #RGBA} は白になっていた。</li>
 *   <li>名前付き色が Minecraft のチャットの色だった（{@code red} = {@code #FF5555}、{@code gray} = {@code #AAAAAA}）。
 *       CSS の名前付き色は CSS の値（{@code red} = {@code #ff0000}、{@code gray} = {@code #808080}）。
 *       Minecraft の色が欲しいときは {@code --mc-red} などの変数を使う（README）。</li>
 *   <li>知らない値を不透明な白にしていた。いまは {@link #isColor} で判定でき、カスケードは無効な色の宣言を捨てる。</li>
 * </ul>
 */
public class ColorParser {

    /** 解けない値。{@link #parseColor} はこのとき透明を返す。 */
    static final long INVALID = Long.MIN_VALUE;

    /** グラデーションから色を拾えなかったときの代わりの色。 */
    private static final long GRADIENT_FALLBACK = 0xFF555555L;

    /** 近道を使わない {@link #parseColor}（近道と同じ結果になることを確かめるテスト用）。 */
    static int parseColorSlow(String c) {
        long parsed = parseSlow(c);
        return parsed == INVALID ? 0x00000000 : (int) parsed;
    }

    public static int parseColor(String c) {
        long parsed = parse(c);
        return parsed == INVALID ? 0x00000000 : (int) parsed;
    }

    /** {@link #parseColor(String)} の、読んだ値 {@code values}（前後の空白を除いた）の版（宣言の解析の経路。字句を読み直さない）。 */
    static int parseColor(String c, List<ComponentValue> values) {
        long parsed = fastRgb(c);
        if (parsed == NOT_FAST) parsed = fastNameOrHex(c);
        if (parsed == NOT_FAST) parsed = values.size() == 1 ? parseValue(values.getFirst()) : INVALID;
        return parsed == INVALID ? 0x00000000 : (int) parsed;
    }

    /**
     * 補間の端の色（M9-4 ③ の 1）: 字句 {@code c} を 1 度だけ読んだ ARGB（下位 32 ビット）。{@code currentcolor}・グラデーション・読めない字句は
     * {@link #INVALID}（{@link #isColor} と {@link #parseColor} を続けて呼ぶと 2 度読む）。
     */
    static long interpolableArgb(String c) {
        if (c == null) return INVALID;
        String v = c.trim().toLowerCase(Locale.ROOT);
        if (v.equals("currentcolor") || v.contains("gradient(")) return INVALID;
        return parse(v);
    }

    /** CSS の色として解けるか（{@code currentcolor} を含む。グラデーションは含まない）。 */
    public static boolean isColor(String c) {
        if (c == null) return false;
        String v = c.trim().toLowerCase(Locale.ROOT);
        if (v.equals("currentcolor")) return true;
        if (v.contains("gradient(")) return false;
        return parse(v) != INVALID;
    }

    /** ARGB を CSS の色の文字列にする。不透明なら {@code #rrggbb}、そうでなければ {@code rgba()}。 */
    public static String format(int argb) {
        int a = argb >>> 24;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        if (a == 0xFF) return CssNumbers.hexRgb(r, g, b);
        return "rgba(" + r + ", " + g + ", " + b + ", " + CssNumbers.alpha8(a) + ")";
    }

    /** 2 色（ARGB）を補間空間で混ぜる関数。空間の読み取りを 1 回で済ませたいとき（グラデーションの各点）に使う。 */
    @FunctionalInterface
    public interface ColorMixer {
        int mix(int from, int to, double t);
    }

    /**
     * 補間空間の書き方（{@code "oklab"}・{@code "srgb"}・{@code "lch longer hue"} など、{@code color-mix(in …)} の {@code in} の後ろの書き方）から、
     * 2 色を混ぜる関数を作る。読めなければ {@code oklab}。宣言を読むとき（グラデーションの {@code in <space>}）に 1 度だけ呼ぶ。
     */
    public static ColorMixer mixer(String space) {
        return ColorFunctions.mixer(space);
    }

    /**
     * sRGB で混ぜる関数（トランジション・アニメーションの色）。論理の側の補間（{@link ValueInterpolator}）と描画の側の曲線
     * （{@code MotionCurve}）が同じこの 1 つを呼ぶ（M9-4 ②。以前は描画の側だけがアルファを掛けずに混ぜ、透明からの遷移が暗くなった）。
     */
    public static final ColorMixer SRGB = ColorParser::mixSrgb;

    /**
     * 2 色（ARGB）を sRGB のアルファを掛けた値（premultiplied）で混ぜる（CSS Color 4 §12.3。{@code color-mix(in srgb, …)} と同じ式）。
     * {@code t} は 0 で {@code from}、1 で {@code to}（緩急の行き過ぎで外へ出てもよく、成分は 0〜255 に収める）。確保しない（描くフレームが毎回呼ぶ）。
     */
    public static int mixSrgb(int from, int to, double t) {
        if (from == to) return from;
        double s = 1 - t;
        double a1 = (from >>> 24) / 255.0, a2 = (to >>> 24) / 255.0;
        double a = a1 * s + a2 * t;
        if (a <= 0) return 0;
        int out = (int) Math.min(255, Math.round(a * 255)) << 24;
        for (int shift = 16; shift >= 0; shift -= 8) {
            double c = (((from >>> shift) & 0xFF) * a1 * s + ((to >>> shift) & 0xFF) * a2 * t) / a;
            out |= (int) Math.clamp(Math.round(c), 0, 255) << shift;
        }
        return out;
    }

    /** Oklab で混ぜる関数（登録したカスタムプロパティの {@code <color>} の補間）。 */
    public static final ColorMixer OKLAB = ColorFunctions.mixer("oklab");

    /** 近道が扱わない書き方（従来の解釈器に任せる）。 */
    private static final long NOT_FAST = Long.MIN_VALUE + 1;

    private static long parse(String c) {
        if (c == null) return INVALID;
        long fast = fastRgb(c);
        if (fast != NOT_FAST) return fast;
        fast = fastNameOrHex(c);
        if (fast != NOT_FAST) return fast;
        return parseSlow(c);
    }

    /**
     * 近道: 小文字の名前（{@code red}・{@code transparent}）と {@code #} の 16 進（前後に空白の無いもの）を、トークナイザを通さずに読む
     * （M3f-3。以前はトークナイザを通る書き方の結果をプロセスで共有する 1 枠の表に覚えていた）。結果は {@link #parseSlow} と同じ。
     */
    private static long fastNameOrHex(String c) {
        int n = c.length();
        if (n == 0) return NOT_FAST;
        char first = c.charAt(0);
        if (first == '#') {
            if (n != 4 && n != 5 && n != 7 && n != 9) return NOT_FAST;
            long v = 0;
            for (int i = 1; i < n; i++) {
                int digit = Character.digit(c.charAt(i), 16);
                if (digit < 0) return NOT_FAST;
                v = v << 4 | digit;
            }
            int digits = n - 1;
            int r, g, b, a = 0xFF;
            if (digits <= 4) {
                int shift = (digits - 1) * 4;
                r = (int) (v >> shift & 0xF) * 0x11;
                g = (int) (v >> (shift - 4) & 0xF) * 0x11;
                b = (int) (v >> (shift - 8) & 0xF) * 0x11;
                if (digits == 4) a = (int) (v & 0xF) * 0x11;
            } else {
                int shift = (digits - 2) * 4;
                r = (int) (v >> shift & 0xFF);
                g = (int) (v >> (shift - 8) & 0xFF);
                b = (int) (v >> (shift - 16) & 0xFF);
                if (digits == 8) a = (int) (v & 0xFF);
            }
            return argb(a, r, g, b);
        }
        for (int i = 0; i < n; i++) {
            char ch = c.charAt(i);
            if (ch < 'a' || ch > 'z') return NOT_FAST;
        }
        if (c.equals("transparent")) return 0x00000000L;
        Integer rgb = NAMED_COLORS.get(c);
        return rgb == null ? NOT_FAST : 0xFF000000L | rgb;
    }

    /**
     * 近道: 最もよく書かれる {@code rgb(r, g, b)} / {@code rgba(r, g, b, a)}（小文字・カンマ区切り・符号や指数のない 10 進の数 3〜4 個、
     * 空白は半角スペースだけ）を、トークナイザを通さずに読む。成分の解釈・丸め・色域の扱いは従来と同じ {@link ColorValue#toArgb}
     * を通すので結果は同一（{@code ColorParserFastPathTest} が従来の解釈器と突き合わせる）。それ以外の書き方は {@link #NOT_FAST}。
     */
    private static long fastRgb(String c) {
        int n = c.length(), i = 0;
        while (i < n && c.charAt(i) == ' ') i++;
        if (c.startsWith("rgba(", i)) i += 5;
        else if (c.startsWith("rgb(", i)) i += 4;
        else return NOT_FAST;
        double r = 0, g = 0, b = 0, a = 1;
        int count = 0;
        while (true) {
            while (i < n && c.charAt(i) == ' ') i++;
            int start = i;
            boolean digits = false, dot = false;
            while (i < n) {
                char ch = c.charAt(i);
                if (ch >= '0' && ch <= '9') digits = true;
                else if (ch == '.' && !dot) dot = true;
                else break;
                i++;
            }
            if (!digits || i - start > 12 || count == 4) return NOT_FAST;
            // 「1.」のように小数点で終わる数は、トークナイザの扱いに任せる
            if (c.charAt(i - 1) == '.') return NOT_FAST;
            double v = Double.parseDouble(c.substring(start, i));
            switch (count++) {
                case 0 -> r = v;
                case 1 -> g = v;
                case 2 -> b = v;
                default -> a = v;
            }
            while (i < n && c.charAt(i) == ' ') i++;
            if (i >= n) return NOT_FAST;
            char sep = c.charAt(i++);
            if (sep == ')') break;
            if (sep != ',') return NOT_FAST;
        }
        while (i < n && c.charAt(i) == ' ') i++;
        if (i != n || count < 3) return NOT_FAST;
        return new ColorValue(ColorSpace.SRGB, r / 255.0, g / 255.0, b / 255.0, a).toArgb() & 0xFFFFFFFFL;
    }

    /** 従来の解釈（CSS のトークナイザ経由）。近道の検証にも使う。 */
    static long parseSlow(String c) {
        if (c == null) return INVALID;
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(c));
        if (values.isEmpty()) return INVALID;
        if (values.size() > 1) {
            // グラデーションの外側の余分な文字は許さない
            return INVALID;
        }
        return parseValue(values.getFirst());
    }

    static long parseValue(ComponentValue value) {
        if (value instanceof CssSyntax.Function f) {
            String name = f.name().toLowerCase(Locale.ROOT);
            if (name.endsWith("-gradient")) return firstGradientColor(f);
            ColorValue color = ColorFunctions.parseFunction(f);
            return color == null ? INVALID : color.toArgb() & 0xFFFFFFFFL;
        }
        Token t = CssSyntax.tokenOf(value);
        if (t == null) return INVALID;
        if (t.type() == Type.HASH) return parseHex(t.value());
        if (t.type() == Type.IDENT) {
            String name = t.value().toLowerCase(Locale.ROOT);
            if (name.equals("transparent")) return 0x00000000L;
            Integer rgb = NAMED_COLORS.get(name);
            return rgb == null ? INVALID : 0xFF000000L | rgb;
        }
        return INVALID;
    }

    /** グラデーションの最初の色。背景色の型のプロパティに画像が書かれたときの代わりに使う。 */
    private static long firstGradientColor(CssSyntax.Function gradient) {
        for (List<ComponentValue> arg : CssSyntax.split(gradient.args(), Type.COMMA)) {
            for (List<ComponentValue> part : CssSyntax.splitOnWhitespace(arg)) {
                if (part.size() != 1) continue;
                long parsed = parseValue(part.getFirst());
                if (parsed != INVALID) return parsed;
            }
        }
        return GRADIENT_FALLBACK;
    }

    /** {@code RGB} / {@code RGBA} / {@code RRGGBB} / {@code RRGGBBAA}（CSS Color 4 §5.2）。 */
    private static long parseHex(String hex) {
        for (int i = 0; i < hex.length(); i++) {
            if (Character.digit(hex.charAt(i), 16) < 0) return INVALID;
        }
        int r, g, b, a = 0xFF;
        switch (hex.length()) {
            case 3, 4 -> {
                r = Character.digit(hex.charAt(0), 16) * 0x11;
                g = Character.digit(hex.charAt(1), 16) * 0x11;
                b = Character.digit(hex.charAt(2), 16) * 0x11;
                if (hex.length() == 4) a = Character.digit(hex.charAt(3), 16) * 0x11;
            }
            case 6, 8 -> {
                r = Character.digit(hex.charAt(0), 16) << 4 | Character.digit(hex.charAt(1), 16);
                g = Character.digit(hex.charAt(2), 16) << 4 | Character.digit(hex.charAt(3), 16);
                b = Character.digit(hex.charAt(4), 16) << 4 | Character.digit(hex.charAt(5), 16);
                if (hex.length() == 8) a = Character.digit(hex.charAt(6), 16) << 4 | Character.digit(hex.charAt(7), 16);
            }
            default -> {
                return INVALID;
            }
        }
        return argb(a, r, g, b);
    }

    private static long argb(int a, int r, int g, int b) {
        return ((long) a << 24 | r << 16 | g << 8 | b) & 0xFFFFFFFFL;
    }

    /** CSS Color 4 §6.1 の名前付き色（148 色）。 */
    private static final Map<String, Integer> NAMED_COLORS = new HashMap<>();

    static {
        Object[] table = {
                "aliceblue", 0xF0F8FF, "antiquewhite", 0xFAEBD7, "aqua", 0x00FFFF, "aquamarine", 0x7FFFD4,
                "azure", 0xF0FFFF, "beige", 0xF5F5DC, "bisque", 0xFFE4C4, "black", 0x000000,
                "blanchedalmond", 0xFFEBCD, "blue", 0x0000FF, "blueviolet", 0x8A2BE2, "brown", 0xA52A2A,
                "burlywood", 0xDEB887, "cadetblue", 0x5F9EA0, "chartreuse", 0x7FFF00, "chocolate", 0xD2691E,
                "coral", 0xFF7F50, "cornflowerblue", 0x6495ED, "cornsilk", 0xFFF8DC, "crimson", 0xDC143C,
                "cyan", 0x00FFFF, "darkblue", 0x00008B, "darkcyan", 0x008B8B, "darkgoldenrod", 0xB8860B,
                "darkgray", 0xA9A9A9, "darkgreen", 0x006400, "darkgrey", 0xA9A9A9, "darkkhaki", 0xBDB76B,
                "darkmagenta", 0x8B008B, "darkolivegreen", 0x556B2F, "darkorange", 0xFF8C00, "darkorchid", 0x9932CC,
                "darkred", 0x8B0000, "darksalmon", 0xE9967A, "darkseagreen", 0x8FBC8F, "darkslateblue", 0x483D8B,
                "darkslategray", 0x2F4F4F, "darkslategrey", 0x2F4F4F, "darkturquoise", 0x00CED1, "darkviolet", 0x9400D3,
                "deeppink", 0xFF1493, "deepskyblue", 0x00BFFF, "dimgray", 0x696969, "dimgrey", 0x696969,
                "dodgerblue", 0x1E90FF, "firebrick", 0xB22222, "floralwhite", 0xFFFAF0, "forestgreen", 0x228B22,
                "fuchsia", 0xFF00FF, "gainsboro", 0xDCDCDC, "ghostwhite", 0xF8F8FF, "gold", 0xFFD700,
                "goldenrod", 0xDAA520, "gray", 0x808080, "green", 0x008000, "greenyellow", 0xADFF2F,
                "grey", 0x808080, "honeydew", 0xF0FFF0, "hotpink", 0xFF69B4, "indianred", 0xCD5C5C,
                "indigo", 0x4B0082, "ivory", 0xFFFFF0, "khaki", 0xF0E68C, "lavender", 0xE6E6FA,
                "lavenderblush", 0xFFF0F5, "lawngreen", 0x7CFC00, "lemonchiffon", 0xFFFACD, "lightblue", 0xADD8E6,
                "lightcoral", 0xF08080, "lightcyan", 0xE0FFFF, "lightgoldenrodyellow", 0xFAFAD2, "lightgray", 0xD3D3D3,
                "lightgreen", 0x90EE90, "lightgrey", 0xD3D3D3, "lightpink", 0xFFB6C1, "lightsalmon", 0xFFA07A,
                "lightseagreen", 0x20B2AA, "lightskyblue", 0x87CEFA, "lightslategray", 0x778899, "lightslategrey", 0x778899,
                "lightsteelblue", 0xB0C4DE, "lightyellow", 0xFFFFE0, "lime", 0x00FF00, "limegreen", 0x32CD32,
                "linen", 0xFAF0E6, "magenta", 0xFF00FF, "maroon", 0x800000, "mediumaquamarine", 0x66CDAA,
                "mediumblue", 0x0000CD, "mediumorchid", 0xBA55D3, "mediumpurple", 0x9370DB, "mediumseagreen", 0x3CB371,
                "mediumslateblue", 0x7B68EE, "mediumspringgreen", 0x00FA9A, "mediumturquoise", 0x48D1CC,
                "mediumvioletred", 0xC71585, "midnightblue", 0x191970, "mintcream", 0xF5FFFA, "mistyrose", 0xFFE4E1,
                "moccasin", 0xFFE4B5, "navajowhite", 0xFFDEAD, "navy", 0x000080, "oldlace", 0xFDF5E6,
                "olive", 0x808000, "olivedrab", 0x6B8E23, "orange", 0xFFA500, "orangered", 0xFF4500,
                "orchid", 0xDA70D6, "palegoldenrod", 0xEEE8AA, "palegreen", 0x98FB98, "paleturquoise", 0xAFEEEE,
                "palevioletred", 0xDB7093, "papayawhip", 0xFFEFD5, "peachpuff", 0xFFDAB9, "peru", 0xCD853F,
                "pink", 0xFFC0CB, "plum", 0xDDA0DD, "powderblue", 0xB0E0E6, "purple", 0x800080,
                "rebeccapurple", 0x663399, "red", 0xFF0000, "rosybrown", 0xBC8F8F, "royalblue", 0x4169E1,
                "saddlebrown", 0x8B4513, "salmon", 0xFA8072, "sandybrown", 0xF4A460, "seagreen", 0x2E8B57,
                "seashell", 0xFFF5EE, "sienna", 0xA0522D, "silver", 0xC0C0C0, "skyblue", 0x87CEEB,
                "slateblue", 0x6A5ACD, "slategray", 0x708090, "slategrey", 0x708090, "snow", 0xFFFAFA,
                "springgreen", 0x00FF7F, "steelblue", 0x4682B4, "tan", 0xD2B48C, "teal", 0x008080,
                "thistle", 0xD8BFD8, "tomato", 0xFF6347, "turquoise", 0x40E0D0, "violet", 0xEE82EE,
                "wheat", 0xF5DEB3, "white", 0xFFFFFF, "whitesmoke", 0xF5F5F5, "yellow", 0xFFFF00,
                "yellowgreen", 0x9ACD32,
        };
        for (int i = 0; i < table.length; i += 2) {
            NAMED_COLORS.put((String) table[i], (Integer) table[i + 1]);
        }
    }

    /** 名前付き色の数（テスト用）。 */
    static int namedColorCount() {
        return NAMED_COLORS.size();
    }
}
