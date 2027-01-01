package io.github.bulixengine.cssgen;

import io.github.bulixengine.cssgen.PropertySpec.Api;
import io.github.bulixengine.cssgen.PropertySpec.ApiFn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 型付き CSS の公開 API（{@code api.ui.css} の {@code Keyword} と {@code Css}）を生成する（BX-316 で宣言の表から読む形にし、BX-364B で
 * 6 段の継承の群を 1 つの {@code Css} にした）。関数の形は宣言の明示（{@link PropertySpec#apiFn}）があればそれ、無ければ値の型から決め、
 * 決まらないものは {@code Raw}（逃げ道）を受ける。長さの関数は宣言の文法（{@link PropertySpec#syntax}）から割合と負の値を受けるかを決めて
 * 確かめる。ベンダー接頭辞のプロパティは公開しない。
 */
final class TypedApiGen {
    private TypedApiGen() {}

    static final String PKG = "io.github.bulixengine.api.ui.css";
    private static final String HEADER = "// 生成物（core/src/main/generators/css_properties の PropertySpecs から :core:generateCssSources が作る）。手で直さない。\n";

    static void generate(List<PropertySpec> specs, EnumSources enums, Map<String, String> out) {
        Map<String, List<String>> keywordEnums = new LinkedHashMap<>();
        keywordEnums.put("None", List.of("none"));
        Map<String, String> enumOf = new LinkedHashMap<>();
        for (PropertySpec p : specs) {
            if (isHidden(p)) continue;
            String name;
            List<String> values;
            if (p.apiEnum != null) { // プロパティの文法で絞った列挙（エンジンの列挙を共有するプロパティの許容値）
                name = p.apiEnum;
                values = p.apiKeywords;
            } else if (p.engineEnum != null) {
                name = EnumSources.simpleName(p.engineEnum);
                values = enums.cssValues(p.engineEnum);
            } else {
                continue;
            }
            List<String> prev = keywordEnums.putIfAbsent(name, values);
            if (prev != null && !prev.equals(values)) throw new IllegalStateException("列挙名の衝突: " + name);
            enumOf.put(p.name, name);
        }
        Map<Api, List<String>> methods = new LinkedHashMap<>();
        Map<Api, List<String>> raw = new LinkedHashMap<>();
        for (Api a : Api.values()) {
            methods.put(a, new ArrayList<>());
            raw.put(a, new ArrayList<>());
        }
        for (PropertySpec p : specs) {
            if (isHidden(p)) continue;
            List<String> m = explicit(p);
            if (m == null) m = byType(p, enumOf.get(p.name));
            if (m == null) {
                m = List.of(sig(p, "Raw v", "v"));
                raw.get(p.api).add(p.name);
            }
            methods.get(p.api).addAll(m);
        }
        out.put("Keyword", renderKeywords(keywordEnums));
        out.put("Css", renderCss(methods, raw));
    }

    /** ベンダー接頭辞は公開しない。 */
    private static boolean isHidden(PropertySpec p) {
        return p.name.startsWith("-");
    }

    private static List<String> explicit(PropertySpec p) {
        if (p.apiFns.isEmpty()) return null;
        List<String> out = new ArrayList<>();
        for (ApiFn f : p.apiFns) out.add(f.sides() ? sides(p, f.params()) : sig(p, f.params(), f.valueExpr()));
        return out;
    }

    private static List<String> byType(PropertySpec p, String enumName) {
        if (p.isShorthand()) return null;
        if (enumName != null) return List.of(sig(p, enumName + " v", "v"));
        List<String> out = new ArrayList<>();
        switch (p.type) {
            case LENGTH, LENGTH_PERCENTAGE -> {
                out.add(sig(p, "Value<Length> v", lengthCheck(p)));
                out.add(sig(p, "Signal<? extends Value<Length>> v", "v"));
                if ("none".equals(p.initial)) out.add(sig(p, "None v", "v"));
            }
            case COLOR -> {
                out.add(sig(p, "Value<Color> v", "v"));
                out.add(sig(p, "Signal<? extends Value<Color>> v", "v"));
            }
            case NUMBER -> out.add(sig(p, "double v", "CssValues.num(v)"));
            case INTEGER -> out.add(sig(p, "int v", "CssValues.integer(v)"));
            case TIME -> out.add(sig(p, "Value<Time> v", "v"));
            default -> {
                return null;
            }
        }
        return out;
    }

    /** 長さの許容値の確かめ（文法に割合が無ければ割合を、{@code [0,∞]}・{@code <line-width>} なら負を断る。文法の無いものは確かめない）。 */
    private static String lengthCheck(PropertySpec p) {
        if (p.syntax == null) return "v";
        boolean percent = p.syntax.contains("percentage");
        boolean nonNegative = p.syntax.contains("[0,∞]") || p.syntax.contains("<line-width>");
        if (percent && !nonNegative) return "v";
        return "CssValues.length(\"" + p.name + "\", v, " + percent + ", " + nonNegative + ")";
    }

    private static String sides(PropertySpec p, String type) {
        String safe = type.contains("<") ? "@SafeVarargs " : ""; // 型引数を持つ可変長引数だけ（具象型に付けるとエラー）
        return "    " + safe + "public static Declaration " + method(p.name) + "(" + type + "... sides) { return d(\""
                + p.name + "\", CssValues.sides(sides)); }";
    }

    private static String sig(PropertySpec p, String params, String value) {
        return "    public static Declaration " + method(p.name) + "(" + params + ") { return d(\"" + p.name + "\", " + value + "); }";
    }

    /** プロパティ名 → 関数名（camelCase。予約語は DOM と同じく {@code css} を前に付ける）。 */
    static String method(String property) {
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : property.toCharArray()) {
            if (c == '-') {
                up = true;
                continue;
            }
            sb.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        String r = sb.toString();
        return r.equals("float") ? "cssFloat" : r;
    }

    private static String renderKeywords(Map<String, List<String>> enums) {
        StringBuilder s = new StringBuilder(HEADER);
        s.append("package ").append(PKG).append(";\n\n");
        s.append("import org.jetbrains.annotations.ApiStatus;\n\n");
        s.append("/**\n * キーワードだけを値に取るプロパティの値（エンジンのキーワードの列挙と、宣言の表のキーワードから作る）。\n");
        s.append(" * {@code import static ...style.Keyword.*} して {@code Display.FLEX} のように使う。\n */\n");
        s.append("@ApiStatus.AvailableSince(\"2.0\")\npublic final class Keyword {\n\n    private Keyword() {}\n");
        for (var e : enums.entrySet()) {
            s.append("\n    public enum ").append(e.getKey()).append(" implements CssValue {\n");
            StringBuilder line = new StringBuilder("        ");
            List<String> values = e.getValue();
            for (int i = 0; i < values.size(); i++) {
                String v = values.get(i);
                String c = v.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_') + "(\"" + v + "\")";
                String sep = i + 1 < values.size() ? ", " : ";";
                if (line.length() + c.length() + sep.length() > 120) {
                    s.append(line.toString().stripTrailing()).append('\n');
                    line = new StringBuilder("        ");
                }
                line.append(c).append(sep);
            }
            s.append(line).append('\n');
            s.append("        private final String css;\n\n");
            s.append("        ").append(e.getKey()).append("(String css) { this.css = css; }\n\n");
            s.append("        @Override public String css() { return css; }\n    }\n");
        }
        return s.append("}\n").toString();
    }

    private static String renderCss(Map<Api, List<String>> methods, Map<Api, List<String>> raw) {
        StringBuilder s = new StringBuilder(HEADER);
        s.append("package ").append(PKG).append(";\n\n");
        s.append("import io.github.bulixengine.api.ui.Prop;\n");
        s.append("import io.github.bulixengine.api.signal.Signal;\n");
        s.append("import org.jetbrains.annotations.ApiStatus;\n\n");
        s.append("import static ").append(PKG).append(".Keyword.*;\n\n");
        s.append("""
                /**
                 * 型付き CSS の入口（宣言の表 {@code PropertySpecs} から生成）。{@code import static ...css.Css.*} すると、値（{@link #px}・{@link #hex}
                 * など）、入れ子の規則（{@link #nested}）、インライン（{@link #inline}）と、全プロパティの関数が使える。
                 *
                 * <pre>{@code
                 * CssClass.of("card", padding(px(20)), borderRadius(px(14)), background(SURFACE), display(Display.FLEX));
                 * }</pre>
                """);
        List<String> untyped = new ArrayList<>();
        for (List<String> r : raw.values()) untyped.addAll(r);
        if (!untyped.isEmpty()) {
            s.append(" *\n * <p>まだ型の無いもの（{@link Raw} を受ける）: ").append(String.join(", ", untyped)).append("。</p>\n");
        }
        s.append("""
                 */
                @ApiStatus.AvailableSince("2.0")
                public final class Css {

                    private Css() {}

                    /** {@code none}（{@code border(NONE)}・{@code flex(NONE)}・{@code maxWidth(NONE)}）。 */
                    public static final None NONE = None.NONE;
                    public static final Length ZERO = Length.ZERO;
                    public static final Length AUTO = Length.AUTO;

                    public static Length px(double v) { return Length.px(v); }
                    public static Length pct(double v) { return Length.pct(v); }
                    public static Length em(double v) { return Length.em(v); }
                    public static Length rem(double v) { return Length.rem(v); }
                    public static Length vw(double v) { return Length.vw(v); }
                    public static Length vh(double v) { return Length.vh(v); }
                    public static Time ms(double v) { return Time.ms(v); }
                    public static Time sec(double v) { return Time.sec(v); }
                    public static Color hex(int rgb) { return Color.hex(rgb); }

                    /** まだ型の無い値を CSS の書き方のまま渡す逃げ道（{@link Raw}。{@link CssCheck} が知らせる）。 */
                    public static Raw raw(String css) { return new Raw(css); }

                    /** {@link CssClass} の中の入れ子の規則（{@code &} がクラスのセレクタ）。部品は {@link Declaration} と宣言の文字列。 */
                    public static NestedRule nested(String selector, Object... parts) { return new NestedRule(selector, parts); }

                    /**
                     * 要素のインラインスタイル。{@link Signal} に結んだ宣言は値が変わるたびに書き換える。繰り返し使う見た目は {@link CssClass} に、
                     * 要素ごとに違う値だけをここに書く。
                     */
                    public static Prop inline(Declaration... declarations) { return Declaration.inline(declarations); }

                    private static Declaration d(String property, CssValue value) { return Declaration.of(property, value); }

                    private static Declaration d(String property, Signal<? extends CssValue> value) { return Declaration.of(property, value); }
                """);
        for (Api a : Api.values()) {
            s.append("\n    // ---- ").append(a.heading).append('\n');
            for (String m : methods.get(a)) s.append(m).append('\n');
        }
        return s.append("}\n").toString();
    }
}
