package com.nishiyu.enderframelib.cssgen;

import com.nishiyu.enderframelib.cssgen.PropertySpec.Api;
import com.nishiyu.enderframelib.cssgen.PropertySpec.ApiFn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 型付きスタイルの公開 API（{@code api.ui.style} の {@code Keyword} と {@code *Properties} の群）を生成する（M1 の
 * {@code scripts/GenTypedCss.java} を M7-1 で宣言の表から読む形へ移した）。関数の形は宣言の明示（{@link PropertySpec#apiFn}）が
 * あればそれ、無ければ値の型から決め、決まらないものは {@code Raw}（逃げ道）を受ける。ベンダー接頭辞のプロパティは公開しない。
 */
final class TypedApiGen {
    private TypedApiGen() {}

    static final String PKG = "com.nishiyu.enderframelib.api.ui.style";
    private static final String HEADER = "// 生成物（core/src/cssgen の PropertySpecs から :core:generateCssSources が作る）。手で直さない。\n";

    static void generate(List<PropertySpec> specs, EnumSources enums, Map<String, String> out) {
        Map<String, List<String>> keywordEnums = new LinkedHashMap<>();
        keywordEnums.put("None", List.of("none"));
        Map<String, String> enumOf = new LinkedHashMap<>();
        for (PropertySpec p : specs) {
            if (isHidden(p)) continue;
            String name;
            List<String> values;
            if (p.engineEnum != null) {
                name = EnumSources.simpleName(p.engineEnum);
                values = enums.cssValues(p.engineEnum);
            } else if (p.apiEnum != null) {
                name = p.apiEnum;
                values = p.apiKeywords;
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
            methods.get(p.api).add("    // " + p.name + (p.isShorthand() ? "（ショートハンド）" : ""));
            methods.get(p.api).addAll(m);
        }
        out.put("Keyword", renderKeywords(keywordEnums));
        String parent = null;
        for (Api a : Api.values()) {
            out.put(a.cls, renderProperties(a.cls, parent, methods.get(a), raw.get(a)));
            parent = a.cls;
        }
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
                out.add(sig(p, "Value<Length> v", "v"));
                out.add(sig(p, "State<? extends Value<Length>> v", "v"));
                if ("none".equals(p.initial)) out.add(sig(p, "None v", "v"));
            }
            case COLOR -> {
                out.add(sig(p, "Value<Color> v", "v"));
                out.add(sig(p, "State<? extends Value<Color>> v", "v"));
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
        s.append("@ApiStatus.AvailableSince(\"1.0\")\npublic final class Keyword {\n\n    private Keyword() {}\n");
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

    private static String renderProperties(String name, String parent, List<String> methods, List<String> raw) {
        StringBuilder s = new StringBuilder(HEADER);
        s.append("package ").append(PKG).append(";\n\n");
        s.append("import com.nishiyu.enderframelib.api.ui.State;\n");
        s.append("import org.jetbrains.annotations.ApiStatus;\n\n");
        s.append("import static ").append(PKG).append(".Keyword.*;\n\n");
        s.append("/**\n * プロパティ関数の群（宣言の表 {@code PropertySpecs} から生成）。{@link Css} が全群を継承するので {@code import static ...style.Css.*} で使う。\n");
        if (!raw.isEmpty()) {
            s.append(" *\n * <p>まだ型の無いもの（{@link Raw} を受ける）: ").append(String.join(", ", raw)).append("。</p>\n");
        }
        s.append(" */\n@ApiStatus.AvailableSince(\"1.0\")\npublic abstract class ").append(name);
        if (parent != null) s.append(" extends ").append(parent);
        s.append(" {\n\n    ").append(name).append("() {}\n\n");
        s.append("    private static Declaration d(String property, CssValue value) { return Declaration.of(property, value); }\n\n");
        s.append("    private static Declaration d(String property, State<? extends CssValue> value) { return Declaration.of(property, value); }\n\n");
        for (String m : methods) s.append(m).append('\n');
        return s.append("}\n").toString();
    }
}
