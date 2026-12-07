package com.nishiyu.enderframelib.cssgen;

import com.nishiyu.enderframelib.cssgen.PropertySpec.Group;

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

    static final String PKG = "com.nishiyu.enderframelib.core.css";
    private static final String MODEL = "com.nishiyu.enderframelib.core.css.model.";

    private enum Kind { LENGTH, NUMBER, COLOR, ENUM, TEXT, VALUE, FONT_SIZE, FONT_WEIGHT, LINE_HEIGHT }

    private record Field(String prop, String name, Kind kind, String enumType, String index, boolean paintOnly, boolean inherited) {}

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
                case NUMBER, INTEGER -> Kind.NUMBER;
                case COLOR -> Kind.COLOR;
                default -> Kind.TEXT;
            };
        };
        String et = p.engineEnum != null ? MODEL + p.engineEnum : p.valueType != null ? MODEL + p.valueType : null;
        return new Field(p.name, k == Kind.LINE_HEIGHT ? "lineHeightValue" : camel(p.name), k, et, RegistryGen.constant(p.name),
                p.paintOnly(), p.inherited);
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
            s.append("            case ").append(1 << g.ordinal()).append(" -> s.").append(g.styleField).append(".cssText(id);\n");
        }
        s.append("            default -> s.custom != null ? s.custom.get(name) : null;\n        };\n    }\n\n");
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

                    /** CSSOM {@code getComputedStyle} 形式（色は {@code rgb(...)} / {@code rgba(...)}）。 */
                    public static String getCssom(Style s, String name) {
                        if (s == null || name == null) return null;
                        return switch (name) {
                            case "color" -> s.inheritedPaint.hasColor ? rgbCol(s.inheritedPaint.color, s.inheritedPaint.colorSpaces, InheritedPaintStyle.CS_color) : null;
                            case "background-color" -> s.visual.hasBackgroundColor ? rgbCol(s.visual.backgroundColor, s.visual.colorSpaces, VisualStyle.CS_backgroundColor) : null;
                            case "border-top-color" -> (s.visual.currentColorMask & 1) != 0 ? null : rgbCol(s.visual.borderTopColor, s.visual.colorSpaces, VisualStyle.CS_borderTopColor);
                            case "border-right-color" -> (s.visual.currentColorMask & 2) != 0 ? null : rgbCol(s.visual.borderRightColor, s.visual.colorSpaces, VisualStyle.CS_borderRightColor);
                            case "border-bottom-color" -> (s.visual.currentColorMask & 4) != 0 ? null : rgbCol(s.visual.borderBottomColor, s.visual.colorSpaces, VisualStyle.CS_borderBottomColor);
                            case "border-left-color" -> (s.visual.currentColorMask & 8) != 0 ? null : rgbCol(s.visual.borderLeftColor, s.visual.colorSpaces, VisualStyle.CS_borderLeftColor);
                            case "outline-color" -> (s.visual.currentColorMask & 32) != 0 ? "auto" : ((s.visual.currentColorMask & 16) != 0 ? null : rgbCol(s.visual.outlineColor, s.visual.colorSpaces, VisualStyle.CS_outlineColor));
                            case "column-rule-color" -> s.visual.columnRuleColorCurrent ? null : rgbCol(s.visual.columnRuleColor, s.visual.colorSpaces, VisualStyle.CS_columnRuleColor);
                            // 登録表に無い名前の宣言は添字の無い表（custom）に文字列のまま残るが、CSSOM は対応しないプロパティを算出値に出さない
                            // （WPT の構文テスト〔P7c〕で、未対応のプロパティに書いた文字列がそのまま返っていた）
                            default -> name.startsWith("--") || PropertyRegistry.get(name) != null ? get(s, name) : null;
                        };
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
        return "p == null || StyleReader.isDeclared(cs, ID_" + f.name + ") ? " + read(f) + " : " + copy;
    }

    /** 継承する群の、ビューポート基準の単位を使い得る値（文字列のまま持つ値と長さ）の判定の項。 */
    private static String viewportTerm(Field f) {
        return switch (f.kind) {
            case TEXT -> "ViewportUnits.inValue(" + f.name + ")";
            case LENGTH -> "CssLength.usesViewport(" + f.name + ", exprs)";
            default -> null;
        };
    }

    /** 群の中から値を CSS の文字列にする式（{@code g} は群の参照）。 */
    private static String formatExpr(String g, Field f) {
        switch (f.prop) {
            case "color": return g + ".hasColor ? StyleProperties.col(" + g + ".color) : null";
            case "background-color": return g + ".hasBackgroundColor ? StyleProperties.col(" + g + ".backgroundColor) : null";
            case "border-top-color": return colorMaskText(g, 1, f.name);
            case "border-right-color": return colorMaskText(g, 2, f.name);
            case "border-bottom-color": return colorMaskText(g, 4, f.name);
            case "border-left-color": return colorMaskText(g, 8, f.name);
            case "outline-color": return "(" + g + ".currentColorMask & 32) != 0 ? \"auto\" : ((" + g
                    + ".currentColorMask & 16) != 0 ? null : StyleProperties.col(" + g + ".outlineColor))";
            case "column-rule-color": return g + ".columnRuleColorCurrent ? null : StyleProperties.col(" + g + ".columnRuleColor)";
            default: break;
        }
        return switch (f.kind) {
            case LENGTH -> "CssLength.toCssString(" + g + "." + f.name + ", " + g + ".exprs)";
            case NUMBER -> "StyleProperties.num(" + g + "." + f.name + ")";
            case COLOR -> "StyleProperties.col(" + g + "." + f.name + ")";
            case ENUM -> safeAlignment(f)
                    ? "(" + g + "." + f.name + "Safe ? \"safe \" : \"\") + " + g + "." + f.name + ".cssName()"
                    : g + "." + f.name + " != null ? " + g + "." + f.name + ".cssName() : null";
            case TEXT -> g + "." + f.name;
            case VALUE -> g + "." + f.name + " != null ? " + g + "." + f.name + ".cssText() : null";
            case FONT_SIZE -> "StyleProperties.px(" + g + ".fontSize)";
            case FONT_WEIGHT -> g + ".fontWeight == 700 ? \"bold\" : " + g + ".fontWeight == 400 ? \"normal\" : Integer.toString("
                    + g + ".fontWeight)";
            case LINE_HEIGHT -> "StyleProperties.lh(" + g + ".lineHeightKind, " + g + ".lineHeightValue)";
        };
    }

    private static String colorMaskText(String g, int bit, String field) {
        return "(" + g + ".currentColorMask & " + bit + ") != 0 ? null : StyleProperties.col(" + g + "." + field + ")";
    }

    /** {@code safe} 修飾を持てる揃え（{@code justify-content}・{@code align-content}）。 */
    private static boolean safeAlignment(Field f) {
        return f.prop.equals("justify-content") || f.prop.equals("align-content");
    }

    private static String type(Field f) {
        return switch (f.kind) {
            case LENGTH -> "long";
            case NUMBER, FONT_SIZE, LINE_HEIGHT -> "float";
            case COLOR, FONT_WEIGHT -> "int";
            case ENUM -> f.enumType;
            case TEXT -> "String";
            case VALUE -> f.enumType;
        };
    }

    private static String read(Field f) {
        String id = "ID_" + f.name;
        return switch (f.kind) {
            case LENGTH -> "StyleReader.length(cs, " + id + ", ex)";
            case NUMBER -> "StyleReader.number(cs, " + id + ")";
            case COLOR -> "StyleReader.color(cs, " + id + ")";
            case ENUM -> "StyleReader.keyword(cs, " + id + ", " + f.enumType + ".class)";
            case TEXT -> "StyleReader.text(cs, " + id + ")";
            case VALUE -> "StyleReader.typed(cs, " + id + ", " + f.enumType + "::parse)";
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
            case LENGTH -> "Long.hashCode(" + f.name + ")";
            case NUMBER, FONT_SIZE, LINE_HEIGHT -> "Float.floatToIntBits(" + f.name + ")";
            case COLOR, FONT_WEIGHT -> f.name;
            case ENUM -> "System.identityHashCode(" + f.name + ")";
            case TEXT, VALUE -> "java.util.Objects.hashCode(" + f.name + ")";
        };
    }

    private static String diffCond(String a, String b, Field f) {
        switch (f.prop) {
            case "color": return a + ".hasColor != " + b + ".hasColor || (" + a + ".hasColor && " + a + ".color != " + b + ".color)";
            case "background-color": return a + ".hasBackgroundColor != " + b + ".hasBackgroundColor || (" + a
                    + ".hasBackgroundColor && " + a + ".backgroundColor != " + b + ".backgroundColor)";
            case "border-top-color": return colorMaskDiff(a, b, 1, f.name);
            case "border-right-color": return colorMaskDiff(a, b, 2, f.name);
            case "border-bottom-color": return colorMaskDiff(a, b, 4, f.name);
            case "border-left-color": return colorMaskDiff(a, b, 8, f.name);
            case "outline-color": return "((" + a + ".currentColorMask & 48) != (" + b + ".currentColorMask & 48)) || (("
                    + a + ".currentColorMask & 16) == 0 && " + a + "." + f.name + " != " + b + "." + f.name + ")";
            case "column-rule-color": return a + ".columnRuleColorCurrent != " + b + ".columnRuleColorCurrent || (!" + a
                    + ".columnRuleColorCurrent && " + a + ".columnRuleColor != " + b + ".columnRuleColor)";
            default: break;
        }
        return switch (f.kind) {
            case LENGTH -> "!CssLength.same(" + a + "." + f.name + ", " + a + ".exprs, " + b + "." + f.name + ", " + b + ".exprs)";
            case NUMBER, FONT_SIZE -> "Float.floatToIntBits(" + a + "." + f.name + ") != Float.floatToIntBits(" + b + "." + f.name + ")";
            case LINE_HEIGHT -> a + ".lineHeightKind != " + b + ".lineHeightKind || Float.floatToIntBits(" + a
                    + ".lineHeightValue) != Float.floatToIntBits(" + b + ".lineHeightValue)";
            case FONT_WEIGHT -> a + ".fontWeight != " + b + ".fontWeight";
            case ENUM -> safeAlignment(f)
                    ? a + "." + f.name + " != " + b + "." + f.name + " || " + a + "." + f.name + "Safe != " + b + "." + f.name + "Safe"
                    : a + "." + f.name + " != " + b + "." + f.name;
            case TEXT, VALUE -> "!java.util.Objects.equals(" + a + "." + f.name + ", " + b + "." + f.name + ")";
            case COLOR -> a + "." + f.name + " != " + b + "." + f.name;
        };
    }

    private static String colorMaskDiff(String a, String b, int bit, String field) {
        return "((" + a + ".currentColorMask & " + bit + ") != (" + b + ".currentColorMask & " + bit + ")) || (("
                + a + ".currentColorMask & " + bit + ") == 0 && " + a + "." + field + " != " + b + "." + field + ")";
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
        for (Field f : fields) s.append("    static final int ID_").append(f.name).append(" = CssPropertyIndex.").append(f.index).append(";\n");
        List<Field> colors = colorFields(fields);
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
                s.append("    /** {@code ").append(f.prop).append("} に {@code safe} 修飾があるか。 */\n    public final boolean ")
                 .append(f.name).append("Safe;\n");
            }
            s.append("    /** {@code ").append(f.prop).append("}。 */\n");
            s.append("    public final ").append(type(f)).append(' ').append(f.name).append(";\n");
        }
        if (!colors.isEmpty()) {
            s.append("    /**\n     * 色の算出値のうち {@code rgb()} で書けないもの（{@code color()}・{@code lab()} など。{@code CS_*} の位置。M7-2b）。どれも\n");
            s.append("     * 以前の書き方の sRGB なら null（ほとんどの群）。描画は ARGB のフィールドだけを読む。\n     */\n");
            s.append("    final CssColor[] colorSpaces;\n");
        }
        if (inherited) {
            s.append("    /** 文書のルートのフォントサイズ（px）。{@code rem} の基準で、ルートから子孫へ受け継がれる。 */\n");
            s.append("    public final float rootFontSizePx;\n");
            s.append("    /** 書体と字間の不変指定（継承群と同一寿命）。 */\n");
            s.append("    public final com.nishiyu.enderframelib.core.text.model.FontStyle fontStyleSpec;\n");
        }
        if (inheritedPaint) {
            s.append("    /** {@code color} が明示宣言（または継承）されているか（{@code ::placeholder}/{@code ::first-line} 用）。 */\n");
            s.append("    public final boolean hasColor;\n");
        }
        if (inheritable) {
            s.append("    /** 値のどれかがビューポート基準の単位・式を使うか（継承した子の {@code usesViewportUnits} の入力。構築時に 1 回だけ決める）。 */\n");
            s.append("    public final boolean usesViewport;\n");
        }
        if (visual) {
            s.append("    /** {@code border-*-color}(bit 0..3) と {@code outline-color}(bit 4) が {@code currentcolor}/{@code auto}/未宣言か（bit 5 は {@code outline-color: auto}）。 */\n");
            s.append("    public final byte currentColorMask;\n");
            s.append("    /** {@code background-color} が明示宣言されたか（canvas 背景判定用）。 */\n");
            s.append("    public final boolean hasBackgroundColor;\n");
            s.append("    /** {@code column-rule-color} が {@code currentcolor}/未宣言か。 */\n");
            s.append("    public final boolean columnRuleColorCurrent;\n");
        }
        renderConstructor(s, group, fields, hasLength);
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
                s.append("        long lh = ").append(inheritable ? "p == null || StyleReader.isDeclared(cs, ID_" + f.name + ") ? " : "")
                 .append("StyleReader.lineHeightBits(cs, ID_").append(f.name).append(")")
                 .append(inheritable ? " : StyleReader.lineHeightBits(p.lineHeightKind, p.lineHeightValue)" : "").append(";\n");
                s.append("        this.lineHeightKind = (byte) (lh >>> 32);\n");
                s.append("        this.lineHeightValue = Float.intBitsToFloat((int) lh);\n");
                continue;
            }
            if (safeAlignment(f)) {
                s.append("        this.").append(f.name).append("Safe = StyleReader.isSafeKeyword(cs, ID_").append(f.name).append(");\n");
            }
            s.append("        this.").append(f.name).append(" = ").append(inheritable ? inheritRead(f) : read(f)).append(";\n");
        }
        List<Field> colors = colorFields(fields);
        if (!colors.isEmpty()) {
            s.append("        CssColor[] sp = null;\n");
            for (Field c : colors) {
                s.append("        sp = StyleReader.colorSpace(sp, ").append(colors.size()).append(", CS_").append(c.name).append(", cs, ID_").append(c.name)
                 .append(inheritable ? ", p == null || p.colorSpaces == null ? null : p.colorSpaces[CS_" + c.name + "]);\n" : ", null);\n");
            }
            s.append("        this.colorSpaces = sp;\n");
        }
        if (group == Group.INHERITED) {
            s.append("        this.rootFontSizePx = cs != null ? cs.rootFontSizePx() : ComputedStyle.DEFAULT_FONT_SIZE;\n");
        }
        if (group == Group.INHERITED_PAINT) {
            s.append("        this.hasColor = StyleReader.isDeclared(cs, ID_color) || (p != null && p.hasColor);\n");
        }
        if (group == Group.VISUAL) {
            s.append("""
                            int cc = 0;
                            if (StyleReader.isCurrentColor(cs, ID_borderTopColor, false)) cc |= 1;
                            if (StyleReader.isCurrentColor(cs, ID_borderRightColor, false)) cc |= 2;
                            if (StyleReader.isCurrentColor(cs, ID_borderBottomColor, false)) cc |= 4;
                            if (StyleReader.isCurrentColor(cs, ID_borderLeftColor, false)) cc |= 8;
                            if (StyleReader.isCurrentColor(cs, ID_outlineColor, true)) cc |= 16;
                            if (StyleReader.isKeyword(cs, ID_outlineColor, "auto")) cc |= 32;
                            this.currentColorMask = (byte) cc;
                            this.hasBackgroundColor = StyleReader.isDeclared(cs, ID_backgroundColor);
                            this.columnRuleColorCurrent = StyleReader.isCurrentColor(cs, ID_columnRuleColor, false);
                    """);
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
                            this.fontStyleSpec = new com.nishiyu.enderframelib.core.text.model.FontStyle(this.fontSize, this.fontWeight >= 600,
                                    this.fontStyle != com.nishiyu.enderframelib.core.css.model.CssKeywords.FontStyle.NORMAL,
                                    CssLength.resolve(this.letterSpacing, this.exprs, 0, this.fontSize, this.rootFontSizePx, 0, 0), this.fontWeight,
                                    !com.nishiyu.enderframelib.core.kernel.style.KeywordMatch.is(this.fontKerning, "none"));
                    """);
        }
        s.append("    }\n\n");
    }

    private static void renderCssText(StringBuilder s, List<Field> fields) {
        s.append("    /** この群の値 {@code id}（{@code CssPropertyIndex}）の CSS の文字列表現。この群に無い添字は null。 */\n");
        s.append("    String cssText(int id) {\n        return switch (id) {\n");
        for (Field f : fields) {
            s.append("            case ID_").append(f.name).append(" -> ").append(formatExpr("this", f)).append(";\n");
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
            if (safeAlignment(f)) terms.add(f.name + "Safe == o." + f.name + "Safe");
        }
        if (!colorFields(fields).isEmpty()) terms.add("java.util.Arrays.equals(colorSpaces, o.colorSpaces)");
        if (group == Group.INHERITED) terms.add("Float.floatToIntBits(rootFontSizePx) == Float.floatToIntBits(o.rootFontSizePx)");
        if (group == Group.INHERITED_PAINT) terms.add("hasColor == o.hasColor");
        if (group == Group.VISUAL) {
            terms.add("currentColorMask == o.currentColorMask");
            terms.add("hasBackgroundColor == o.hasBackgroundColor");
            terms.add("columnRuleColorCurrent == o.columnRuleColorCurrent");
        }
        s.append(String.join("\n                && ", terms)).append(";\n    }\n\n");
        s.append("    @Override\n    public int hashCode() {\n        int h = ").append(fields.size()).append(";\n");
        for (Field f : fields) s.append("        h = h * 31 + ").append(hash(f)).append(";\n");
        if (!colorFields(fields).isEmpty()) s.append("        h = h * 31 + java.util.Arrays.hashCode(colorSpaces);\n");
        s.append("        return h;\n    }\n}\n");
    }

    /** 群の中の色のフィールド（{@code colorSpaces} の位置の順）。 */
    private static List<Field> colorFields(List<Field> fields) {
        return fields.stream().filter(f -> f.kind == Kind.COLOR).toList();
    }
}
