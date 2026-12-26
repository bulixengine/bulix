package io.github.bulixengine.cssgen;

import io.github.bulixengine.cssgen.PropertySpec.Group;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 型付きスタイル群（{@code InheritedStyle} ほか 7 つ）と、名前で値を引く {@code StyleProperties}・型付きの差分 {@code StyleDiff} を生成する
 * （M1 の {@code scripts/GenStyleGroups.java} を M7-1 で宣言の表から読む形へ移した）。値を文字列にする式と差分の式は群ごとのクラスに置き、
 * {@code StyleProperties}・{@code StyleDiff} は群へ振り分けるだけにする（群を足しても 1 つのクラスが膨らまない）。
 */
final class StyleGroupGen {
    private StyleGroupGen() {}

    static final String PKG = "io.github.bulixengine.core.css";
    private static final String MODEL = "io.github.bulixengine.core.css.model.";

    /** 値の格納の型。{@code INTEGER} は {@code <integer>} を {@code long} で正確に持つ（{@code auto} は int の範囲の外の印。M9-2A）。 */
    private enum Kind { LENGTH, NUMBER, INTEGER, COLOR, ENUM, TEXT, VALUE, FONT_SIZE, FONT_WEIGHT, LINE_HEIGHT }

    /**
     * 群の値 1 つ。{@code initialCurrentColor} は初期値が {@code currentcolor} の色、{@code colorKeyword} は色が取るほかの語
     * （{@link PropertySpec#colorKeyword}）。
     */
    private record Field(String prop, String name, Kind kind, String enumType, String index, boolean paintOnly, boolean inherited,
                         boolean initialCurrentColor, String colorKeyword, String parser) {}

    private static final Set<String> RESERVED = Set.of("float", "default", "static", "final", "int", "long", "short", "double",
            "char", "byte", "boolean", "class", "new", "return", "switch", "case", "import", "package", "this", "super", "void",
            "while", "for", "if", "else", "do", "break", "continue", "true", "false", "null", "native", "transient", "volatile",
            "assert", "enum", "interface", "abstract", "private", "public", "protected", "try", "catch", "finally", "throw",
            "throws", "extends", "implements", "instanceof", "synchronized", "strictfp", "goto", "const");

    private static String camel(String prop) {
        String p = prop.startsWith("-webkit-") ? "webkit-" + prop.substring(8) : prop;
        StringBuilder sb = new StringBuilder();
        boolean up = false;
        for (char c : p.toCharArray()) {
            if (c == '-') {
                up = true;
                continue;
            }
            sb.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        String r = sb.toString();
        return RESERVED.contains(r) ? r + "Value" : r;
    }

    private static Field fieldOf(PropertySpec p) {
        Kind k = switch (p.storage) {
            case FONT_SIZE -> Kind.FONT_SIZE;
            case FONT_WEIGHT -> Kind.FONT_WEIGHT;
            case LINE_HEIGHT -> Kind.LINE_HEIGHT;
            case TEXT -> Kind.TEXT;
            case VALUE -> Kind.VALUE;
            case AUTO -> p.engineEnum != null ? Kind.ENUM : switch (p.type) {
                case LENGTH, LENGTH_PERCENTAGE -> Kind.LENGTH;
                case NUMBER -> Kind.NUMBER;
                case INTEGER -> Kind.INTEGER;
                case COLOR -> Kind.COLOR;
                default -> Kind.TEXT;
            };
        };
        String et = p.engineEnum != null ? MODEL + p.engineEnum : p.valueType != null ? valueClass(p.valueType) : null;
        if (p.colorKeyword != null && k != Kind.COLOR) throw new IllegalStateException(p.name + ": 色の語は色の値だけが持つ");
        return new Field(p.name, k == Kind.LINE_HEIGHT ? "lineHeightValue" : camel(p.name), k, et, RegistryGen.constant(p.name),
                p.paintOnly(), p.inherited, k == Kind.COLOR && "currentcolor".equalsIgnoreCase(p.initial), p.colorKeyword, p.valueParser);
    }

    /**
     * 値の型の完全な名前。単純名は {@code core.css.model}、{@code css.} で始まる名前は {@code core.css} の型（算出値が長さの式
     * {@code LengthResolver.CompiledLength} を持つ型。{@code core.css.model} は {@code core.css} を参照できない。M8-8 ④）。
     */
    static String valueClass(String valueType) {
        return valueType.startsWith("css.") ? "io.github.bulixengine.core." + valueType : MODEL + valueType;
    }

    /** 群 → その群の値（宣言の順）。 */
    static Map<Group, List<Field>> fields(List<PropertySpec> specs) {
        Map<Group, List<Field>> groups = new LinkedHashMap<>();
        for (Group g : Group.values()) groups.put(g, new ArrayList<>());
        for (PropertySpec p : specs) {
            if (p.hasGroupField()) groups.get(p.group()).add(fieldOf(p));
        }
        return groups;
    }

    static void generate(List<PropertySpec> specs, Map<String, String> out) {
        Map<Group, List<Field>> groups = fields(specs);
        for (var e : groups.entrySet()) out.put(e.getKey().cls, render(e.getKey(), e.getValue()));
        out.put("StyleProperties", renderProperties(groups));
        out.put("StyleDiff", renderDiffClass(groups));
        out.put("TypedValues", renderTypedValues(groups));
    }

    // ---- TypedValues（型で持つ値を宣言の解析のときに 1 回だけ解く口。M9-3A）

    private static String renderTypedValues(Map<Group, List<Field>> groups) {
        StringBuilder s = new StringBuilder(header("型で持つ値（{@code Storage.VALUE}）を、宣言の値（{@link SpecifiedValue}）を作るときに\n"
                + " * 1 回だけ解く口。規則の宣言は照合した全ての要素が同じ型の値を共有し、群を組むたびに字句を解き直さない。\n */\n"));
        s.append("final class TypedValues {\n    private TypedValues() {}\n\n");
        s.append("    /**\n     * 添字 {@code id} の値 {@code text} を群が持つ型にする。型で持たない値は null。{@code values} は読んだ値（null なら字句から読む）。\n     */\n");
        s.append("    static Object parse(int id, String text, java.util.List<CssSyntax.ComponentValue> values) {\n        return switch (id) {\n");
        for (List<Field> fs : groups.values()) {
            for (Field f : fs) {
                if (f.kind != Kind.VALUE) continue;
                s.append("            case ").append(id(f)).append(" -> ").append(f.enumType).append('.').append(f.parser)
                        .append(readsValues(f) ? "(text, values);\n" : "(text);\n");
            }
        }
        s.append("            default -> null;\n        };\n    }\n}\n");
        return s.toString();
    }

    /** 型が字句の木を読むか（{@code core.css} の型。{@code core.css.model} の型は語を並べただけの値で、字句のまま読む）。 */
    private static boolean readsValues(Field f) {
        return f.enumType.startsWith(PKG + '.') && f.enumType.indexOf('.', PKG.length() + 1) < 0;
    }

    private static String header(String what) {
        return "package " + PKG + ";\n\n/**\n * 生成物（{@code core/src/cssgen} の {@code PropertySpecs} から {@code :core:generateCssSources} が作る。"
                + "手で直さない）: " + what;
    }

    // ---- StyleProperties（名前 → 群の振り分けと、CSSOM の形）

    private static String renderProperties(Map<Group, List<Field>> groups) {
        StringBuilder s = new StringBuilder(header("{@link Style} から名前で CSS 文字列表現を取り出す。値を文字列にする式は群ごとの\n"
                + " * {@code cssText}（{@code InheritedStyle#cssText} ほか）にある。\n */\n"));
        s.append("public final class StyleProperties {\n    private StyleProperties() {}\n\n");
        s.append("    private static final String[] INSPECTABLE = {");
        int n = 0;
        for (List<Field> fs : groups.values()) {
            for (Field f : fs) {
                if (n++ > 0) s.append(", ");
                if (n % 8 == 1) s.append("\n        ");
                s.append('"').append(f.prop).append('"');
            }
        }
        s.append("\n    };\n\n");
        // 群のビットの名前（M8-4 ④。以前は Style・InheritanceRecipe が 1・64 などの数を 12 箇所に直書きしていた）
        for (Group g : Group.values()) {
            s.append("    /** 群 {@link ").append(g.cls).append("} のビット。 */\n    public static final int GROUP_").append(g.name()).append(" = ")
             .append(1 << g.ordinal()).append(";\n");
        }
        s.append("    private static final byte[] GROUP_BITS = initGroupBits();\n");
        s.append("    /** 添字の値を持つ群のビット（").append(bitsDoc()).append("）。添字の無い値は 0。 */\n");
        s.append("    static int groupBit(int id) { return id >= 0 && id < GROUP_BITS.length ? GROUP_BITS[id] : 0; }\n");
        s.append("    private static byte[] initGroupBits() {\n");
        s.append("        byte[] b = new byte[ComputedStyle.CssPropertyId.count()];\n");
        for (var e : groups.entrySet()) {
            int bit = 1 << e.getKey().ordinal();
            for (Field f : e.getValue()) s.append("        b[CssPropertyIndex.").append(f.index).append("] = ").append(bit).append(";\n");
        }
        s.append("        return b;\n    }\n\n");
        s.append("    public static String get(Style s, String name) {\n");
        s.append("        if (s == null || name == null) return null;\n");
        s.append("        int id = ComputedStyle.idOf(name);\n");
        s.append("        return switch (groupBit(id)) {\n");
        for (Group g : groups.keySet()) {
            s.append("            case GROUP_").append(g.name()).append(" -> s.").append(g.styleField).append(".cssText(id);\n");
        }
        s.append("            default -> s.custom != null ? s.custom.get(name) : null;\n        };\n    }\n\n");
        s.append("    /** 色の値 {@code id} の CSSOM の形（色でない添字は null。M7-6）。 */\n");
        s.append("    static String cssomColor(Style s, int id) {\n        return switch (id) {\n");
        for (var e : groups.entrySet()) {
            for (Field f : colorFields(e.getValue())) {
                s.append("            case CssPropertyIndex.").append(f.index).append(" -> s.").append(e.getKey().styleField)
                 .append(".cssomColor(s, ").append(e.getKey().cls).append(".CS_").append(f.name).append(");\n");
            }
        }
        s.append("            default -> null;\n        };\n    }\n\n");
        s.append("""
                    public static java.util.Map<String, String> toMap(Style s) {
                        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
                        if (s == null) return m;
                        String[] defs = DefaultsHolder.VALS;
                        for (int i = 0; i < INSPECTABLE.length; i++) {
                            String v = get(s, INSPECTABLE[i]);
                            if (v != null && !v.equals(defs[i])) m.put(INSPECTABLE[i], v);
                        }
                        if (s.custom != null) m.putAll(s.custom.asMap());
                        return m;
                    }

                    private static final class DefaultsHolder {
                        static final String[] VALS = init();
                        private static String[] init() {
                            String[] d = new String[INSPECTABLE.length];
                            for (int i = 0; i < d.length; i++) d[i] = get(Style.DEFAULT, INSPECTABLE[i]);
                            return d;
                        }
                    }

                    static String num(float v) { return Float.isNaN(v) ? null : v == (long) v ? Long.toString((long) v) : Float.toString(v); }
                    static String integer(long v) { return v == Style.NO_INTEGER ? null : Long.toString(v); }
                    static String px(float v) { return num(v) + "px"; }
                    static String lh(byte k, float v) {
                        return switch (k) {
                            case ComputedStyle.LH_NORMAL -> "normal";
                            case ComputedStyle.LH_PX -> px(v);
                            case ComputedStyle.LH_PERCENT -> num(v * 100f) + "%";
                            case ComputedStyle.LH_EM -> num(v) + "em";
                            default -> num(v);
                        };
                    }
                    static String col(int argb) {
                        int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
                        if (a == 0xFF) return CssNumbers.hexRgb(r, g, b);
                        return argb == 0 ? "transparent" : "rgba(" + r + "," + g + "," + b + "," + CssNumbers.trimmed4(a / 255.0) + ")";
                    }

                    /**
                     * CSSOM {@code getComputedStyle} 形式（色は {@code rgb(...)} / {@code rgba(...)}）。算出値の {@code currentcolor} は
                     * 解いた値（要素の {@code color}。CSSOM §9 の解決値）で書く（M7-6）。
                     */
                    public static String getCssom(Style s, String name) {
                        if (s == null || name == null) return null;
                        int id = ComputedStyle.idOf(name);
                        String color = cssomColor(s, id);
                        if (color != null) return color;
                        // 登録表に無い名前の宣言は添字の無い表（custom）に文字列のまま残るが、CSSOM は対応しないプロパティを算出値に出さない
                        // （WPT の構文テスト〔P7c〕で、未対応のプロパティに書いた文字列がそのまま返っていた）
                        if (!name.startsWith("--") && PropertyRegistry.get(name) == null) return null;
                        String v = get(s, name);
                        return v != null && !name.startsWith("--") ? UnitText.replaceCurrentColor(v, currentColorText(s)) : v;
                    }

                    /** 要素の {@code color} の解いた値（{@code currentcolor} を書き換える字句）。 */
                    static String currentColorText(Style s) {
                        return rgbCol(s.inheritedPaint.color, s.inheritedPaint.colorSpaces, InheritedPaintStyle.CS_color);
                    }

                    /**
                     * 群の色の値 {@code at}（{@code CS_*}）の CSSOM の形: 色の語はそのまま、{@code currentcolor} は要素の色、ほかは
                     * 色の値（{@code rgb()} で書けない値は色空間のまま）。
                     */
                    static String cssomColor(Style s, String keyword, boolean current, int argb, CssColor[] spaces, int at) {
                        if (keyword != null) return keyword;
                        return current ? currentColorText(s) : rgbCol(argb, spaces, at);
                    }

                    private static String rgbCol(int argb, CssColor[] spaces, int at) {
                        CssColor space = spaces != null ? spaces[at] : null;
                        if (space != null) return space.cssText();
                        int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
                        if (a == 0xFF) return "rgb(" + r + ", " + g + ", " + b + ")";
                        return argb == 0 ? "rgba(0, 0, 0, 0)" : "rgba(" + r + ", " + g + ", " + b + ", " + CssNumbers.alpha8(a) + ")";
                    }
                }
                """);
        return s.toString();
    }

    private static String bitsDoc() {
        List<String> parts = new ArrayList<>();
        for (Group g : Group.values()) parts.add((1 << g.ordinal()) + " = {@code " + g.cls + "}");
        return String.join("、", parts);
    }

    // ---- StyleDiff（群へ振り分けるだけ）

    private static String renderDiffClass(Map<Group, List<Field>> groups) {
        StringBuilder s = new StringBuilder(header("2 つの {@link Style} の型付き差分。群ごとの差分は\n"
                + " * {@code diff}（{@code InheritedStyle#diff} ほか）にある。\n */\n"));
        s.append("final class StyleDiff {\n    private StyleDiff() {}\n\n");
        s.append("    static void diff(Style a, Style b, Style.DiffVisitor v) {\n");
        s.append("        if (a == b) return;\n");
        for (Group g : groups.keySet()) {
            String f = g.styleField;
            s.append("        if (a.").append(f).append(" != b.").append(f).append(") ").append(g.cls)
             .append(".diff(a.").append(f).append(", b.").append(f).append(", v);\n");
        }
        s.append("""
                        if (a.custom != b.custom && (a.custom == null || !a.custom.equals(b.custom))) {
                            java.util.Map<String, String> ex = a.custom != null ? a.custom.asMap() : java.util.Map.of();
                            java.util.Map<String, String> ey = b.custom != null ? b.custom.asMap() : java.util.Map.of();
                            ex.forEach((k, val) -> { if (!java.util.Objects.equals(val, ey.get(k))) v.changed(k, false, k.startsWith("--")); });
                            ey.forEach((k, val) -> { if (!ex.containsKey(k)) v.changed(k, false, k.startsWith("--")); });
                        }
                    }
                }
                """);
        return s.toString();
    }

    // ---- 群のクラス

    /**
     * 継承する群の 1 つの値: 要素が宣言していれば宣言を解き、していなければ親の群の型付きの値をそのまま写す（M5-8a）。
     * {@code font-size} は算出した値（宣言が無ければ親の大きさ）を入力が持つので、常に入力から読む。
     */
    private static String inheritRead(Field f) {
        if (f.kind == Kind.FONT_SIZE) return read(f);
        String copy = f.kind == Kind.LENGTH ? "CssLength.copy(p." + f.name + ", p.exprs, ex)" : "p." + f.name;
        return "p == null || StyleReader.isDeclared(cs, " + id(f) + ") ? " + read(f) + " : " + copy;
    }

    /** 継承する群の、ビューポート基準の単位を使い得る値（文字列のまま持つ値と長さ）の判定の項。 */
    private static String viewportTerm(Field f) {
        return switch (f.kind) {
            case TEXT -> "ViewportUnits.inValue(" + f.name + ")";
            case LENGTH -> "CssLength.usesViewport(" + f.name + ", exprs)";
            default -> null;
        };
    }

    /** 値 {@code f} の添字（{@code CssPropertyIndex} のコンパイル時の定数。{@code switch} の枝にも使う）。 */
    private static String id(Field f) {
        return "CssPropertyIndex." + f.index;
    }

    /** 色 {@code f} の {@code colorSpaces} の中の位置のビット（{@code (1 << CS_*)}）。 */
    private static String colorBit(Field f) {
        return "(1 << CS_" + f.name + ")";
    }

    /**
     * 群の中から値を CSS の文字列にする式（{@code g} は群の参照）。色は宣言が無い（継承する群は祖先にも無い）なら null、色の語・
     * {@code currentcolor} は語のまま（算出値。CSS Color 4 §4.3）、ほかは色の値（M7-6。名前ごとの特例を宣言の表の属性へ移した）。
     */
    private static String formatExpr(String g, Field f) {
        return switch (f.kind) {
            case LENGTH -> "CssLength.toCssString(" + g + "." + f.name + ", " + g + ".exprs)";
            case NUMBER -> "StyleProperties.num(" + g + "." + f.name + ")";
            case INTEGER -> "StyleProperties.integer(" + g + "." + f.name + ")";
            case COLOR -> "(" + g + ".declaredColors & " + colorBit(f) + ") == 0 ? null"
                    + (f.colorKeyword != null ? " : (" + g + ".keywordColors & " + colorBit(f) + ") != 0 ? \"" + f.colorKeyword + "\"" : "")
                    + " : (" + g + ".currentColors & " + colorBit(f) + ") != 0 ? \"currentcolor\" : StyleProperties.col(" + g + "." + f.name + ")";
            case ENUM -> safeAlignment(f)
                    ? g + "." + f.name + "Overflow.prefix() + " + g + "." + f.name + ".cssName()"
                    : g + "." + f.name + " != null ? " + g + "." + f.name + ".cssName() : null";
            case TEXT -> g + "." + f.name;
            case VALUE -> g + "." + f.name + " != null ? " + g + "." + f.name + ".cssText() : null";
            case FONT_SIZE -> "StyleProperties.px(" + g + ".fontSize)";
            // 算出値は数（CSS Fonts 4 §2.2。M8-4 ③。以前は 700・400 を bold・normal と書いた）
            case FONT_WEIGHT -> "Integer.toString(" + g + ".fontWeight)";
            case LINE_HEIGHT -> "StyleProperties.lh(" + g + ".lineHeightKind, " + g + ".lineHeightValue)";
        };
    }

    /** {@code safe}・{@code unsafe} 修飾を持てる揃え（内容・項目・自分の揃え。CSS Box Alignment 3 §4.4）。 */
    private static boolean safeAlignment(Field f) {
        return switch (f.prop) {
            case "justify-content", "align-content", "justify-items", "align-items", "justify-self", "align-self" -> true;
            default -> false;
        };
    }

    private static String type(Field f) {
        return switch (f.kind) {
            case LENGTH, INTEGER -> "long";
            case NUMBER, FONT_SIZE, LINE_HEIGHT -> "float";
            case COLOR, FONT_WEIGHT -> "int";
            case ENUM -> f.enumType;
            case TEXT -> "String";
            case VALUE -> f.enumType;
        };
    }

    private static String read(Field f) {
        String id = id(f);
        return switch (f.kind) {
            case LENGTH -> "StyleReader.length(cs, " + id + ", ex)";
            case NUMBER -> "StyleReader.number(cs, " + id + ")";
            case INTEGER -> "StyleReader.integer(cs, " + id + ")";
            case COLOR -> "StyleReader.color(cs, " + id + ")";
            case ENUM -> "StyleReader.keyword(cs, " + id + ", " + f.enumType + ".class)";
            case TEXT -> "StyleReader.text(cs, " + id + ")";
            case VALUE -> "StyleReader.typed(cs, " + id + ", " + f.enumType + "::" + f.parser + ")";
            case FONT_SIZE -> "cs != null ? cs.fontSizePx() : ComputedStyle.DEFAULT_FONT_SIZE";
            case FONT_WEIGHT -> "StyleReader.fontWeight(cs, " + id + ")";
            case LINE_HEIGHT -> "StyleReader.lineHeightValue(cs, " + id + ")";
        };
    }

    private static String eq(Field f) {
        return switch (f.kind) {
            case NUMBER, FONT_SIZE, LINE_HEIGHT -> "Float.floatToIntBits(" + f.name + ") == Float.floatToIntBits(o." + f.name + ")";
            case TEXT, VALUE -> "java.util.Objects.equals(" + f.name + ", o." + f.name + ")";
            default -> f.name + " == o." + f.name;
        };
    }

    private static String hash(Field f) {
        return switch (f.kind) {
            case LENGTH, INTEGER -> "Long.hashCode(" + f.name + ")";
            case NUMBER, FONT_SIZE, LINE_HEIGHT -> "Float.floatToIntBits(" + f.name + ")";
            case COLOR, FONT_WEIGHT -> f.name;
            case ENUM -> "(" + f.name + " == null ? 0 : " + f.name + ".ordinal() + 1)";
            case TEXT, VALUE -> "java.util.Objects.hashCode(" + f.name + ")";
        };
    }

    /**
     * 値 {@code f} が {@code a} と {@code b} で違うかの式。{@link #renderEquals} が比べる欄を全て比べる（色は ARGB・宣言と語の印・色空間の
     * 値。M7-6 で色空間の値だけの違いを拾うようにした。以前は {@code equals} が違うのに差分が何も知らせなかった）。
     */
    private static String diffCond(String a, String b, Field f) {
        if (f.kind == Kind.COLOR) {
            return "((" + a + ".declaredColors ^ " + b + ".declaredColors | " + a + ".currentColors ^ " + b + ".currentColors | " + a
                    + ".keywordColors ^ " + b + ".keywordColors) & " + colorBit(f) + ") != 0 || " + a + "." + f.name + " != " + b + "." + f.name
                    + " || !java.util.Objects.equals(StyleReader.colorSpaceAt(" + a + ".colorSpaces, CS_" + f.name
                    + "), StyleReader.colorSpaceAt(" + b + ".colorSpaces, CS_" + f.name + "))";
        }
        return switch (f.kind) {
            case LENGTH -> "!CssLength.same(" + a + "." + f.name + ", " + a + ".exprs, " + b + "." + f.name + ", " + b + ".exprs)";
            case NUMBER, FONT_SIZE -> "Float.floatToIntBits(" + a + "." + f.name + ") != Float.floatToIntBits(" + b + "." + f.name + ")";
            case LINE_HEIGHT -> a + ".lineHeightKind != " + b + ".lineHeightKind || Float.floatToIntBits(" + a
                    + ".lineHeightValue) != Float.floatToIntBits(" + b + ".lineHeightValue)";
            case FONT_WEIGHT -> a + ".fontWeight != " + b + ".fontWeight";
            case INTEGER -> a + "." + f.name + " != " + b + "." + f.name;
            case ENUM -> safeAlignment(f)
                    ? a + "." + f.name + " != " + b + "." + f.name + " || " + a + "." + f.name + "Overflow != " + b + "." + f.name + "Overflow"
                    : a + "." + f.name + " != " + b + "." + f.name;
            case TEXT, VALUE -> "!java.util.Objects.equals(" + a + "." + f.name + ", " + b + "." + f.name + ")";
            case COLOR -> a + "." + f.name + " != " + b + "." + f.name;
        };
    }

    private static String render(Group group, List<Field> fields) {
        String cls = group.cls;
        boolean inherited = group == Group.INHERITED;
        boolean inheritedPaint = group == Group.INHERITED_PAINT;
        boolean inheritable = group.inheritable();
        boolean visual = group == Group.VISUAL;
        boolean hasLength = fields.stream().anyMatch(f -> f.kind == Kind.LENGTH);
        StringBuilder s = new StringBuilder(header(inherited ? "子孫へ継承される、レイアウトに効くプロパティの型付き不変構造体。"
                : inheritedPaint ? "子孫へ継承される、描画だけのプロパティの型付き不変構造体（レイアウトは読まない。M2c）。"
                : visual ? "継承されない、描画だけのプロパティの型付き不変構造体（レイアウトは読まない。M2c）。"
                : "継承されないプロパティの型付き不変構造体。"));
        s.append("\n * 値は構築時に 1 回だけ解いた型付きのフィールドで、文字列を読み直さない。{@link #equals} は全フィールドの値等価。\n */\n");
        s.append("public final class ").append(cls).append(" {\n");
        List<Field> colors = colorFields(fields);
        if (colors.size() > 32) throw new IllegalStateException(cls + " の色が " + colors.size() + " 個（印は int の 32 ビットまで）");
        for (int i = 0; i < colors.size(); i++) {
            s.append("    /** {@link #colorSpaces} の中の {@code ").append(colors.get(i).prop).append("} の位置。 */\n");
            s.append("    static final int CS_").append(colors.get(i).name).append(" = ").append(i).append(";\n");
        }
        s.append("\n    /** 宣言が 1 つも無いときの共有インスタンス（初期値だけ）。 */\n");
        s.append("    public static final ").append(cls).append(" DEFAULT = new ").append(cls).append(inheritable ? "(null, null);\n\n" : "(null);\n\n");
        if (hasLength) s.append("    /** {@code calc()} 等の式の表。式を持たない値は共有の空表。 */\n    public final CssExprs exprs;\n");
        for (Field f : fields) {
            if (f.kind == Kind.LINE_HEIGHT) {
                s.append("    /** {@code line-height} の種類（{@code ComputedStyle.LH_*}）。 */\n    public final byte lineHeightKind;\n");
            }
            if (safeAlignment(f)) {
                s.append("    /** {@code ").append(f.prop).append("} の {@code safe}・{@code unsafe} 修飾。 */\n")
                 .append("    public final io.github.bulixengine.core.css.model.OverflowPosition ").append(f.name).append("Overflow;\n");
            }
            s.append("    public final ").append(type(f)).append(' ').append(f.name).append("; // ").append(f.prop).append('\n');
        }
        if (!colors.isEmpty()) {
            s.append("    /**\n     * 色の算出値のうち {@code rgb()} で書けないもの（{@code color()}・{@code lab()} など。{@code CS_*} の位置。M7-2b）。どれも\n");
            s.append("     * 以前の書き方の sRGB なら null（ほとんどの群）。描画は ARGB のフィールドだけを読む。\n     */\n");
            s.append("    final CssColor[] colorSpaces;\n");
            s.append("    /** 色の宣言がある（継承する群は祖先の宣言を含む）印（{@code CS_*} のビット。M7-6）。 */\n");
            s.append("    final int declaredColors;\n");
            s.append("    /**\n     * 色の算出値が {@code currentcolor}（宣言の無い初期値を含む）か色の語（{@code outline-color: auto}）で、描くときに要素の色を\n");
            s.append("     * 使う印（{@code CS_*} のビット）。色のフィールドは 0（CSS Color 4 §4.3。継承しても子の色で解く。M7-6）。\n     */\n");
            s.append("    final int currentColors;\n");
            s.append("    /** 色の算出値が色の語（{@code PropertySpecs} の {@code colorKeyword}）の印（{@code CS_*} のビット）。 */\n");
            s.append("    final int keywordColors;\n");
        }
        if (inherited) {
            s.append("    /** 文書のルートのフォントサイズ（px）。{@code rem} の基準で、ルートから子孫へ受け継がれる。 */\n");
            s.append("    public final float rootFontSizePx;\n");
            s.append("    /** 要素の言語（{@code lang} / {@code xml:lang}。不明の明示は {@code \"\"}、未指定は null）。CSS のプロパティではない内部の値（M6f-3H）。 */\n");
            s.append("    public final String language;\n");
            s.append("    /** 書体と字間の不変指定（継承群と同一寿命）。 */\n");
            s.append("    public final io.github.bulixengine.core.text.model.FontStyle fontStyleSpec;\n");
        }
        if (inheritable) {
            s.append("    /** 値のどれかがビューポート基準の単位・式を使うか（継承した子の {@code usesViewportUnits} の入力。構築時に 1 回だけ決める）。 */\n");
            s.append("    public final boolean usesViewport;\n");
        }
        renderConstructor(s, group, fields, hasLength);
        if (!colors.isEmpty()) renderColorAccess(s, colors);
        s.append("    /** 宣言入力から、この群の値を取り出す。 */\n");
        s.append("    public static ").append(cls).append(" of(StyleReader.Source cs) {\n        return new ").append(cls)
         .append(inheritable ? "(cs, null);\n    }\n\n" : "(cs);\n    }\n\n");
        if (inheritable) {
            s.append("    /**\n     * カスケードの入力（要素が宣言した値だけ）から、この群の値を取り出す。宣言の無い値は親の群 {@code parent} の型付きの値を\n");
            s.append("     * そのまま写す（継承。M5-8a）。{@code parent} が null なら初期値。\n     */\n");
            s.append("    public static ").append(cls).append(" of(StyleReader.Source cs, ").append(cls).append(" parent) {\n        return new ")
             .append(cls).append("(cs, parent);\n    }\n\n");
        }
        renderCssText(s, fields);
        renderDiff(s, cls, fields);
        renderEquals(s, group, fields, hasLength);
        return s.toString();
    }

    private static void renderConstructor(StringBuilder s, Group group, List<Field> fields, boolean hasLength) {
        String cls = group.cls;
        boolean inheritable = group.inheritable();
        s.append("\n    private ").append(cls).append(inheritable ? "(StyleReader.Source cs, " + cls + " p) {\n" : "(StyleReader.Source cs) {\n");
        if (hasLength) s.append("        CssExprs.Builder ex = new CssExprs.Builder();\n");
        for (Field f : fields) {
            if (f.kind == Kind.LINE_HEIGHT) {
                s.append("        long lh = ").append(inheritable ? "p == null || StyleReader.isDeclared(cs, " + id(f) + ") ? " : "")
                 .append("StyleReader.lineHeightBits(cs, ").append(id(f)).append(")")
                 .append(inheritable ? " : StyleReader.lineHeightBits(p.lineHeightKind, p.lineHeightValue)" : "").append(";\n");
                s.append("        this.lineHeightKind = (byte) (lh >>> 32);\n");
                s.append("        this.lineHeightValue = Float.intBitsToFloat((int) lh);\n");
                continue;
            }
            if (safeAlignment(f)) {
                s.append("        this.").append(f.name).append("Overflow = StyleReader.overflowPosition(cs, ").append(id(f)).append(");\n");
            }
            s.append("        this.").append(f.name).append(" = ").append(inheritable ? inheritRead(f) : read(f)).append(";\n");
        }
        List<Field> colors = colorFields(fields);
        if (!colors.isEmpty()) {
            s.append("        CssColor[] sp = null;\n");
            for (Field c : colors) {
                s.append("        sp = StyleReader.colorSpace(sp, ").append(colors.size()).append(", CS_").append(c.name).append(", cs, ").append(id(c))
                 .append(inheritable ? ", p == null || p.colorSpaces == null ? null : p.colorSpaces[CS_" + c.name + "]);\n" : ", null);\n");
            }
            s.append("        this.colorSpaces = sp;\n");
            renderColorMarks(s, colors, inheritable);
        }
        if (group == Group.INHERITED) {
            s.append("        this.rootFontSizePx = cs != null ? cs.rootFontSizePx() : ComputedStyle.DEFAULT_FONT_SIZE;\n");
            s.append("        String ownLang = cs != null ? cs.language() : null;\n");
            s.append("        this.language = ownLang != null ? ownLang : p != null ? p.language : null;\n");
        }
        if (hasLength) s.append("        this.exprs = ex.build();\n");
        if (inheritable) {
            List<String> vp = new ArrayList<>();
            for (Field f : fields) {
                String t = viewportTerm(f);
                if (t != null) vp.add(t);
            }
            s.append("        this.usesViewport = ").append(vp.isEmpty() ? "false" : String.join("\n                || ", vp)).append(";\n");
        }
        if (group == Group.INHERITED) {
            s.append("""
                            this.fontStyleSpec = new io.github.bulixengine.core.text.model.FontStyle(this.fontSize, this.fontWeight >= 600,
                                    this.fontStyle != io.github.bulixengine.core.css.model.CssKeywords.FontStyle.NORMAL,
                                    CssLength.resolve(this.letterSpacing, this.exprs, this.fontSize, this.fontSize, this.rootFontSizePx, 0, 0), this.fontWeight,
                                    this.fontKerning != io.github.bulixengine.core.css.model.PropertyKeywords.FontKerning.NONE,
                                    io.github.bulixengine.core.text.model.FontStyle.stretchPercent(this.fontStretch),
                                    io.github.bulixengine.core.text.model.FontFeatures.of(this.fontVariant == null ? null : this.fontVariant.parts(),
                                            this.fontVariantLigatures, this.fontFeatureSettings,
                                            this.fontKerning == io.github.bulixengine.core.css.model.PropertyKeywords.FontKerning.NONE,
                                            this.fontLanguageOverride));
                    """);
        }
        s.append("    }\n\n");
    }

    private static void renderCssText(StringBuilder s, List<Field> fields) {
        s.append("    /** この群の値 {@code id}（{@code CssPropertyIndex}）の CSS の文字列表現。この群に無い添字は null。 */\n");
        s.append("    String cssText(int id) {\n        return switch (id) {\n");
        for (Field f : fields) {
            s.append("            case ").append(id(f)).append(" -> ").append(formatExpr("this", f)).append(";\n");
        }
        s.append("            default -> null;\n        };\n    }\n\n");
    }

    private static void renderDiff(StringBuilder s, String cls, List<Field> fields) {
        s.append("    /** 2 つの群の値の違いを {@code v} へ知らせる（{@code StyleDiff} が群の参照の違うときだけ呼ぶ）。 */\n");
        s.append("    static void diff(").append(cls).append(" x, ").append(cls).append(" y, Style.DiffVisitor v) {\n");
        for (Field f : fields) {
            s.append("        if (").append(diffCond("x", "y", f)).append(") v.changed(CssProperty.").append(f.index).append(", ")
             .append(f.paintOnly).append(", ").append(f.inherited).append(");\n");
        }
        s.append("    }\n\n");
    }

    private static void renderEquals(StringBuilder s, Group group, List<Field> fields, boolean hasLength) {
        s.append("    @Override\n    public boolean equals(Object other) {\n        if (this == other) return true;\n");
        s.append("        if (!(other instanceof ").append(group.cls).append(" o)) return false;\n        return ");
        List<String> terms = new ArrayList<>();
        if (hasLength) terms.add("exprs.equals(o.exprs)");
        for (Field f : fields) {
            terms.add(eq(f));
            if (f.kind == Kind.LINE_HEIGHT) terms.add("lineHeightKind == o.lineHeightKind");
            if (safeAlignment(f)) terms.add(f.name + "Overflow == o." + f.name + "Overflow");
        }
        if (!colorFields(fields).isEmpty()) {
            terms.add("java.util.Arrays.equals(colorSpaces, o.colorSpaces)");
            terms.add("declaredColors == o.declaredColors");
            terms.add("currentColors == o.currentColors");
            terms.add("keywordColors == o.keywordColors");
        }
        if (group == Group.INHERITED) {
            terms.add("Float.floatToIntBits(rootFontSizePx) == Float.floatToIntBits(o.rootFontSizePx)");
            terms.add("java.util.Objects.equals(language, o.language)");
        }
        s.append(String.join("\n                && ", terms)).append(";\n    }\n\n");
        s.append("    @Override\n    public int hashCode() {\n        int h = ").append(fields.size()).append(";\n");
        // equals() と同じ欄を全て混ぜる（M8-4 ④。以前は exprs・lineHeightKind・*Safe・rootFontSizePx の 4 欄を落としていた）
        if (hasLength) s.append("        h = h * 31 + exprs.hashCode();\n");
        for (Field f : fields) {
            s.append("        h = h * 31 + ").append(hash(f)).append(";\n");
            if (f.kind == Kind.LINE_HEIGHT) s.append("        h = h * 31 + lineHeightKind;\n");
            if (safeAlignment(f)) s.append("        h = h * 31 + ").append(f.name).append("Overflow.ordinal();\n");
        }
        if (group == Group.INHERITED) {
            s.append("        h = h * 31 + Float.floatToIntBits(rootFontSizePx);\n");
            s.append("        h = h * 31 + java.util.Objects.hashCode(language);\n");
        }
        if (!colorFields(fields).isEmpty()) {
            s.append("        h = h * 31 + java.util.Arrays.hashCode(colorSpaces);\n");
            s.append("        h = (h * 31 + declaredColors) * 31 + currentColors * 7 + keywordColors;\n");
        }
        s.append("        return h;\n    }\n}\n");
    }

    /**
     * 色の印の構築（M7-6。以前は群ごとに名前で書いた特例）: 宣言があれば宣言の印、{@code currentcolor}・色の語ならその印。宣言が無ければ
     * 継承する群は親の印を写し、ほかは初期値が {@code currentcolor} の色だけ {@code currentColors}。
     */
    private static void renderColorMarks(StringBuilder s, List<Field> colors, boolean inheritable) {
        s.append("        int dc = 0, cc = 0, kc = 0, m;\n");
        for (Field c : colors) {
            String at = "CS_" + c.name;
            s.append("        m = StyleReader.colorMark(cs, ").append(id(c)).append(", ")
             .append(c.colorKeyword == null ? "null" : "\"" + c.colorKeyword + "\"").append(", ").append(c.initialCurrentColor).append(", ")
             .append(inheritable ? "p == null ? -1 : p.colorMark(" + at + ")" : "-1").append(");\n");
            s.append("        dc |= (m & 1) << ").append(at).append("; cc |= (m >> 1 & 1) << ").append(at).append("; kc |= (m >> 2) << ")
             .append(at).append(";\n");
        }
        s.append("        this.declaredColors = dc;\n        this.currentColors = cc;\n        this.keywordColors = kc;\n");
    }

    /** 色の印を読む口（描画が {@code currentcolor} を要素の色で解く。{@code CS_*} の位置で引く）。 */
    private static void renderColorAccess(StringBuilder s, List<Field> colors) {
        s.append("    /** 色 {@code at}（{@code CS_*}）の算出値が {@code currentcolor} か色の語で、描くときに要素の色を使うか。 */\n");
        s.append("    public boolean isCurrentColor(int at) {\n        return (currentColors & (1 << at)) != 0;\n    }\n\n");
        s.append("    /** 色 {@code at}（{@code CS_*}）の印 3 ビット（宣言・currentcolor・語。{@code StyleReader#colorMark}）。 */\n");
        s.append("    int colorMark(int at) {\n        return (declaredColors >>> at & 1) | (currentColors >>> at & 1) << 1 | (keywordColors >>> at & 1) << 2;\n    }\n\n");
        s.append("    /** 色 {@code at}（{@code CS_*}）の宣言がある（継承する群は祖先の宣言を含む）か。 */\n");
        s.append("    public boolean isDeclaredColor(int at) {\n        return (declaredColors & (1 << at)) != 0;\n    }\n\n");
        s.append("    /** 色 {@code at}（{@code CS_*}）の CSSOM の形（{@code StyleProperties#getCssom}）。 */\n");
        s.append("    String cssomColor(Style s, int at) {\n");
        s.append("        boolean keyword = (keywordColors & (1 << at)) != 0;\n");
        s.append("        return StyleProperties.cssomColor(s, keyword ? switch (at) {\n");
        for (Field c : colors) {
            if (c.colorKeyword != null) s.append("            case CS_").append(c.name).append(" -> \"").append(c.colorKeyword).append("\";\n");
        }
        s.append("            default -> null;\n        } : null, isCurrentColor(at), switch (at) {\n");
        for (Field c : colors) s.append("            case CS_").append(c.name).append(" -> ").append(c.name).append(";\n");
        s.append("            default -> 0;\n        }, colorSpaces, at);\n    }\n\n");
    }

    /** 群の中の色のフィールド（{@code colorSpaces} の位置の順）。 */
    private static List<Field> colorFields(List<Field> fields) {
        return fields.stream().filter(f -> f.kind == Kind.COLOR).toList();
    }
}
