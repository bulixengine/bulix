package io.github.bulixengine.cssgen;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 登録表の中身 {@code PropertyTable}・名前の定数 {@code CssProperty}・添字の定数 {@code CssPropertyIndex} を生成する（BX-316）。
 * 添字は登録の順の通し番号で、{@code PropertyIds} が {@code PropertyRegistry.all()} の順に振る番号と同じ
 * （{@code IdInitOrderTest} が別 JVM で確かめる）。定数はコンパイル時の定数なので、{@code switch} の枝にも使える。
 */
final class RegistryGen {
    private RegistryGen() {}

    /** プロパティ名 → 定数名（先頭の {@code -} を除き、大文字にして {@code -} を {@code _} にする）。 */
    static String constant(String property) {
        String p = property.startsWith("-") ? property.substring(1) : property;
        return p.toUpperCase(Locale.ROOT).replace('-', '_');
    }

    static void generate(List<PropertySpec> specs, Map<String, String> out) {
        table(specs, out);
        out.put("ShorthandTable", shorthands(specs));
        out.put("PropertyRelations", relations(specs));
        out.put("CssProperty", names(specs));
        out.put("CssPropertyIndex", indices(specs));
    }

    private static String header(String cls) {
        return "// 生成物（core/src/main/generators/css_properties の PropertySpecs から :core:generateCssSources が作る）。手で直さない。\n" + CssLeaves.open(cls);
    }

    private static String literal(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\');
            b.append(c);
        }
        return b.append('"').toString();
    }

    /** 登録表の部品 1 つが持つプロパティの数（1 件が 2〜3 行。プロパティが増えても 1 ファイル 1,000 行に届かないよう部品を足す。BX-328）。 */
    static final int TABLE_PART_SIZE = 100;

    /**
     * 登録表 {@code PropertyTable}（展開の順と、部品を順に呼ぶ {@code properties()}）と、登録の順に {@link #TABLE_PART_SIZE} 件ずつの
     * 部品 {@code PropertyTablePart0}… を {@code out} へ足す（BX-328。以前は 1 つのクラスに全件を並べ、301 件で 956 行だった）。
     */
    private static void table(List<PropertySpec> specs, Map<String, String> out) {
        int parts = Math.max(1, (specs.size() + TABLE_PART_SIZE - 1) / TABLE_PART_SIZE);
        StringBuilder s = new StringBuilder(header("PropertyTable"));
        s.append("import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.Property;\n\n");
        s.append("import java.util.ArrayList;\nimport java.util.List;\n\n");
        s.append("/** 登録表の中身（{@link PropertyRegistry} が初期化で 1 回だけ読む）。宣言の出所は {@code core/src/main/generators/css_properties} の {@code PropertySpecs}。 */\n");
        s.append("final class PropertyTable {\n    private PropertyTable() {}\n\n");
        s.append("    /** 展開の順（入れ子のショートハンドが先）。値は {@code putIfAbsent} で入るので、先に展開したものが勝つ。 */\n");
        s.append("    static final List<String> EXPANSION_ORDER = List.of(");
        appendStrings(s, PropertySpecs.EXPANSION_ORDER, "            ");
        s.append(");\n\n");
        s.append("    /** 登録の順（添字の順）のすべてのプロパティ（部品 {@code PropertyTablePart*} を順に足す）。 */\n");
        s.append("    static List<Property> properties() {\n");
        s.append("        List<Property> p = new ArrayList<>(").append(specs.size()).append(");\n");
        for (int k = 0; k < parts; k++) s.append("        PropertyTablePart").append(k).append(".addTo(p);\n");
        s.append("        return p;\n    }\n}\n");
        out.put("PropertyTable", s.toString());
        for (int k = 0; k < parts; k++) {
            int from = k * TABLE_PART_SIZE, to = Math.min(specs.size(), from + TABLE_PART_SIZE);
            out.put("PropertyTablePart" + k, tablePart(k, from, specs.subList(from, to)));
        }
    }

    private static String tablePart(int k, int from, List<PropertySpec> specs) {
        StringBuilder s = new StringBuilder(header("PropertyTablePart0"));
        s.append("import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.Invalidation;\n");
        s.append("import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.Property;\n");
        s.append("import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry.ValueType;\n");
        s.append("import io.github.bulixengine.core.l2_document.css.keyword_types.*;\n\n");
        s.append("import java.util.List;\n\n");
        s.append("/** 登録表 {@link PropertyTable} の部品 ").append(k).append("（登録の順の ").append(from).append(" 番から）。 */\n");
        s.append("final class PropertyTablePart").append(k).append(" {\n    private PropertyTablePart").append(k).append("() {}\n\n");
        s.append("    static void addTo(List<Property> p) {\n");
        String section = null;
        for (PropertySpec sp : specs) {
            if (!sp.section.equals(section)) {
                section = sp.section;
                s.append("        // ---- ").append(section).append('\n');
            }
            s.append("        p.add(new Property(").append(literal(sp.name)).append(", ").append(literal(sp.initial)).append(", ")
             .append(sp.inherited).append(", ValueType.").append(sp.type).append(", ").append(sp.animatable)
             .append(", Invalidation.").append(sp.invalidation).append(",\n                ")
             .append(sp.longhands.isEmpty() ? "List.of()" : "List.of(" + String.join(", ", sp.longhands.stream().map(RegistryGen::literal).toList()) + ")")
             .append(", ").append(sp.expander == null ? "null" : "new ShorthandTable(CssPropertyIndex." + constant(sp.name) + ")")
             .append(", ").append(sp.engineEnum == null ? "null" : sp.engineEnum + ".class")
             .append(", ").append(sp.opaque)
             .append(", ").append(sp.validator == null ? "null" : sp.validator)
             .append(", ").append(sp.normalizer == null ? "null" : sp.normalizer)
             .append(sp.syntax == null ? ", null" : ",\n                ValueGrammar.lazy(" + literal(sp.syntax) + ")")
             .append("));\n");
        }
        s.append("    }\n}\n");
        return s.toString();
    }

    /**
     * ショートハンドの展開器 {@code ShorthandTable}: 宣言の表の {@code expander} の式を、添字で選ぶ 1 つの {@code switch} に並べる。登録表に式を
     * そのまま書くと、登録表を読むだけでショートハンドの数だけラムダのクラスを作り、起動が遅くなる。
     */
    private static String shorthands(List<PropertySpec> specs) {
        StringBuilder s = new StringBuilder(header("ShorthandTable"));
        s.append("import java.util.Map;\nimport java.util.function.Function;\n\n");
        s.append("/** ショートハンド {@code id}（{@link CssPropertyIndex}）の値をロングハンドの値へ分ける。宣言の出所は {@code core/src/main/generators/css_properties} の {@code PropertySpecs}。 */\n");
        s.append("record ShorthandTable(int id) implements Function<ParsedValue, Map<String, ParsedValue>> {\n");
        s.append("    @Override\n    public Map<String, ParsedValue> apply(ParsedValue v) {\n        return switch (id) {\n");
        for (PropertySpec sp : specs) {
            if (sp.expander == null) continue;
            s.append("            case CssPropertyIndex.").append(constant(sp.name)).append(" -> ").append(call(sp.expander)).append(";\n");
        }
        s.append("            default -> throw new IllegalStateException(\"展開器の無いプロパティ: \" + id);\n        };\n    }\n}\n");
        return s.toString();
    }

    /** 展開器の式（{@code 型::メソッド} か {@code v -> 式}）を、引数 {@code v} で呼ぶ式にする。 */
    private static String call(String expander) {
        if (expander.startsWith("v -> ")) return expander.substring(5);
        int ref = expander.indexOf("::");
        if (ref < 0) throw new IllegalArgumentException("展開器は 型::メソッド か v -> 式 で書く: " + expander);
        return expander.substring(0, ref) + "." + expander.substring(ref + 2) + "(v)";
    }

    /**
     * プロパティどうしの関係の表 {@code PropertyRelations}（BX-318B で {@code PropertyTable} から分けた。生成物も 1 ファイル 1,000 行まで）:
     * 論理プロパティの物理への写像と、描画の側が補間するチャネル。
     */
    private static String relations(List<PropertySpec> specs) {
        StringBuilder s = new StringBuilder(header("PropertyRelations"));
        s.append("import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;\n\n");
        s.append("/** プロパティどうしの関係（論理プロパティの写像・描画のチャネル）。宣言の出所は {@code core/src/main/generators/css_properties} の {@code PropertySpecs}。 */\n");
        s.append("public final class PropertyRelations {\n    private PropertyRelations() {}\n\n");
        s.append("    /** 論理プロパティの物理への写像（添字 {@code CssPropertyIndex.LOGICAL_FIRST} からの位置。ショートハンドは null。BX-318A）。 */\n");
        s.append("    public static LogicalMapping.Mapping[] logicalMappings() {\n");
        s.append("        LogicalMapping.Mapping[] m = new LogicalMapping.Mapping[CssPropertyIndex.COUNT - CssPropertyIndex.LOGICAL_FIRST];\n");
        for (PropertySpec sp : specs) {
            if (sp.logical == null) continue;
            s.append("        m[CssPropertyIndex.").append(constant(sp.name)).append(" - CssPropertyIndex.LOGICAL_FIRST] = ")
             .append(sp.logical).append(";\n");
        }
        s.append("        return m;\n    }\n\n");
        // 描画の側が補間するチャネルの表（BX-318B）。ショートハンドはロングハンドのチャネルの和（background は背景色）
        Map<String, PropertySpec> byName = new java.util.HashMap<>();
        for (PropertySpec sp : specs) byName.put(sp.name, sp);
        List<String> names = new java.util.ArrayList<>(), bits = new java.util.ArrayList<>();
        for (PropertySpec sp : specs) {
            java.util.Set<String> ch = new java.util.TreeSet<>();
            channels(sp, byName, ch);
            if (ch.isEmpty()) continue;
            names.add(sp.name);
            bits.add(String.join(" | ", ch.stream().map(c -> "AnimationSpec." + c).toList()));
        }
        s.append("    /** 描画の側（{@code MotionCurve}）が補間するチャネルを持つプロパティの名前（宣言の表の {@code .channel}。ショートハンドを含む）。 */\n");
        s.append("    static final String[] CHANNEL_NAMES = {");
        appendStrings(s, names, "            ");
        s.append("};\n\n");
        s.append("    /** {@link #CHANNEL_NAMES} の同じ位置のチャネル（{@code AnimationSpec.CH_*} のビット）。 */\n");
        s.append("    static final int[] CHANNEL_BITS = {").append(String.join(", ", bits)).append("};\n}\n");
        return s.toString();
    }

    /** {@code sp} とその（入れ子の）ロングハンドのチャネルの定数名を {@code out} へ集める。 */
    private static void channels(PropertySpec sp, Map<String, PropertySpec> byName, java.util.Set<String> out) {
        if (sp.channel != null) out.add(sp.channel);
        for (String l : sp.longhands) {
            PropertySpec sub = byName.get(l);
            if (sub != null && sub != sp) channels(sub, byName, out);
        }
    }

    private static void appendStrings(StringBuilder s, List<String> values, String indent) {
        int col = 120;
        for (int i = 0; i < values.size(); i++) {
            String v = literal(values.get(i)) + (i + 1 < values.size() ? "," : "");
            if (col + v.length() + 1 > 120) {
                s.append('\n').append(indent);
                col = indent.length();
            } else {
                s.append(' ');
                col++;
            }
            s.append(v);
            col += v.length();
        }
    }

    private static String names(List<PropertySpec> specs) {
        StringBuilder s = new StringBuilder(header("CssProperty"));
        s.append("/**\n * CSS プロパティ名の定数（登録したすべてのプロパティ）。算出スタイルへの名前での読み取りはこの定数を経由する\n");
        s.append(" * （綴り間違いが黙って無視される no-op にならない）。\n */\n");
        s.append("public final class CssProperty {\n    private CssProperty() {}\n\n");
        for (PropertySpec p : specs) {
            s.append("    public static final String ").append(constant(p.name)).append(" = ").append(literal(p.name)).append(";\n");
        }
        return s.append("}\n").toString();
    }

    private static String indices(List<PropertySpec> specs) {
        StringBuilder s = new StringBuilder(header("CssPropertyIndex"));
        s.append("/**\n * 各プロパティ名定数（{@code CssProperty.WIDTH} など）に対応する、{@link ComputedStyle} の固定の添字（登録の順の通し番号）。\n");
        s.append(" * 算出スタイルの読み取りは、名前の文字列のハッシュ引きをせずに添字で配列を直接引くため、この定数を渡す\n");
        s.append(" * （{@code style.get(CssPropertyIndex.WIDTH)}）。名前を実行時に決める読み取りだけが文字列の版を使う。\n */\n");
        s.append("public final class CssPropertyIndex {\n    private CssPropertyIndex() {}\n\n");
        int id = 0;
        for (PropertySpec p : specs) {
            s.append("    public static final int ").append(constant(p.name)).append(" = ").append(id++).append(";\n");
        }
        s.append("\n    /** 登録したプロパティの数。 */\n    public static final int COUNT = ").append(id).append(";\n");
        int first = id;
        for (int i = 0; i < specs.size(); i++) {
            if (specs.get(i).logicalRange) {
                first = i;
                break;
            }
        }
        s.append("    /** 論理プロパティ（CSS Logical 1）の最初の添字。ここから {@link #COUNT} の手前までが論理のプロパティ（BX-318A）。 */\n");
        s.append("    public static final int LOGICAL_FIRST = ").append(first).append(";\n");
        return s.append("}\n").toString();
    }
}
