package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSerialization;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.Locale;

/**
 * HTML の表現の属性（presentational hints。HTML §15.3・§15.4）を CSS の宣言の字句へ写す（BX-325 ⑤。計画書 §1.4 ⑥）。カスケードは
 * この宣言を作者のオリジンの詳細度 0 の規則として、作者の規則より前（UA・ユーザーの規則の後）に重ねる（CSS Cascade 5 §6.2・
 * {@code StyleResolver#cascade}）。作者の CSS が同じプロパティを書けば作者が勝つ。
 *
 * <p>字句は属性だけで決まる（表のセルは祖先の {@code table} の {@code cellpadding}・{@code border} も読む）ので、解析した組は文書の宣言の記憶
 * （{@link DeclarationMemo#hints}）から字句で引き、照合の結果（{@code MatchedRules}）は字句で等しさを比べる。祖先の表の属性が変われば
 * セルを解き直す（{@link #affectsDescendants}）。</p>
 *
 * <p>属性の値の読み方は HTML §2.3.4 の規則（非負の整数・寸法の値・ゼロを除く寸法の値・古い色の値・古いフォントの大きさ）。読めない値は
 * 何も足さない。</p>
 */
public final class PresentationalHints {
    private PresentationalHints() {}

    /** 要素 {@code node} の表現の属性を写した宣言の字句（{@code width: 60px; height: 60px; ...}）。写す属性が無ければ null。 */
    public static String text(HtmlNode node) {
        if (node == null || node.nodeType != NodeType.ELEMENT || node.isPseudoNode() || !node.hasAttributes()) return null;
        String tag = node.tag.toLowerCase(Locale.ROOT);
        if (!mayHaveHints(tag, node)) return null; // 多くの要素はここで抜ける（字句の組み立てを確保しない）
        StringBuilder out = new StringBuilder();
        switch (tag) {
            case "img", "object" -> {
                dimensions(node, out);
                aspectRatio(node, out);
                imageExtras(node, out);
                objectAlign(node, out);
            }
            case "video" -> {
                dimensions(node, out);
                aspectRatio(node, out);
            }
            case "embed", "iframe" -> {
                dimensions(node, out);
                objectAlign(node, out);
            }
            case "input" -> {
                if ("image".equalsIgnoreCase(trim(node.getAttribute("type")))) {
                    dimensions(node, out);
                    aspectRatio(node, out);
                    objectAlign(node, out);
                }
            }
            case "canvas" -> aspectRatio(node, out);
            case "table" -> table(node, out);
            case "thead", "tbody", "tfoot", "tr" -> {
                background(node, out);
                cellAlign(node, out);
                valign(node, out);
                if (tag.length() == 2) dimension(node, "height", "height", false, out); // tr
            }
            case "td", "th" -> cell(node, out);
            case "col", "colgroup" -> {
                dimension(node, "width", "width", false, out);
                valign(node, out);
            }
            case "caption" -> caption(node, out);
            case "div", "p", "h1", "h2", "h3", "h4", "h5", "h6", "legend" -> blockAlign(node, out);
            case "font" -> font(node, out);
            case "hr" -> hr(node, out);
            case "body" -> body(node, out);
            case "ol", "ul", "li" -> listType(node, tag, out);
            case "pre", "listing", "xmp" -> {
                if (node.hasAttribute("wrap")) declare(out, "white-space", "pre-wrap");
            }
            default -> { }
        }
        return out.isEmpty() ? null : out.toString();
    }

    /** タグ {@code tag} のヒントの元になる属性を要素が 1 つでも持つか（セルは表の属性も効くので常に真）。 */
    private static boolean mayHaveHints(String tag, HtmlNode node) {
        return switch (tag) {
            case "img", "object" -> node.hasAttribute("width") || node.hasAttribute("height") || node.hasAttribute("hspace")
                    || node.hasAttribute("vspace") || node.hasAttribute("border") || node.hasAttribute("align");
            case "video", "canvas" -> node.hasAttribute("width") || node.hasAttribute("height");
            case "embed", "iframe" -> node.hasAttribute("width") || node.hasAttribute("height") || node.hasAttribute("align");
            case "input" -> node.hasAttribute("type");
            case "table", "td", "th", "body" -> true;
            case "thead", "tbody", "tfoot", "tr" -> node.hasAttribute("bgcolor") || node.hasAttribute("background") || node.hasAttribute("align")
                    || node.hasAttribute("valign") || node.hasAttribute("height");
            case "col", "colgroup" -> node.hasAttribute("width") || node.hasAttribute("valign");
            case "caption", "div", "p", "h1", "h2", "h3", "h4", "h5", "h6", "legend" -> node.hasAttribute("align");
            case "font" -> node.hasAttribute("color") || node.hasAttribute("face") || node.hasAttribute("size");
            case "hr" -> node.hasAttribute("width") || node.hasAttribute("align") || node.hasAttribute("color")
                    || node.hasAttribute("noshade") || node.hasAttribute("size");
            case "ol", "ul", "li" -> node.hasAttribute("type");
            case "pre", "listing", "xmp" -> node.hasAttribute("wrap");
            default -> false;
        };
    }

    /** 字句 {@code text} を前処理した組（{@code memo} は値と展開の記憶。無ければ null）。 */
    static CompiledDeclarations compile(String text, DeclarationMemo memo) {
        CompiledDeclarations.Builder b = new CompiledDeclarations.Builder(memo, null);
        for (CssSyntax.Declaration decl : CssSyntax.parseDeclarationList(text)) b.declare(decl);
        return b.isEmpty() ? null : b.build();
    }

    /** 要素 {@code node} の表現の属性の前処理した組（無ければ null）。{@code text} は {@link #text} の字句。 */
    public static CompiledDeclarations of(String text, DeclarationMemo memo) {
        if (text == null) return null;
        return memo != null ? memo.hints(text) : compile(text, null);
    }

    /**
     * 要素 {@code tag} の属性 {@code name}（小文字）の変化が子孫の表現の属性の字句を変えるか（{@code table} の {@code cellpadding}・
     * {@code border} はセルに写る）。真なら呼び手は部分木を解き直す。
     */
    public static boolean affectsDescendants(String tag, String name) {
        return "table".equalsIgnoreCase(tag) && (name.equals("cellpadding") || name.equals("border"));
    }

    // ==========================================
    // 要素ごと
    // ==========================================

    private static void dimensions(HtmlNode node, StringBuilder out) {
        dimension(node, "width", "width", false, out);
        dimension(node, "height", "height", false, out);
    }

    /** HTML §15.4.3: {@code width} と {@code height} が共に割合でない寸法なら {@code aspect-ratio: auto w / h}。 */
    private static void aspectRatio(HtmlNode node, StringBuilder out) {
        double[] w = parseDimension(node.getAttribute("width")), h = parseDimension(node.getAttribute("height"));
        if (w == null || h == null || w[1] != 0 || h[1] != 0 || w[0] <= 0 || h[0] <= 0) return;
        declare(out, "aspect-ratio", "auto " + number(w[0]) + " / " + number(h[0]));
    }

    /** {@code img}・{@code object} の {@code hspace}・{@code vspace}（余白）と {@code border}（実線の枠線の幅）。 */
    private static void imageExtras(HtmlNode node, StringBuilder out) {
        double[] hs = parseDimension(node.getAttribute("hspace"));
        if (hs != null) {
            String v = dimensionText(hs);
            declare(out, "margin-left", v);
            declare(out, "margin-right", v);
        }
        double[] vs = parseDimension(node.getAttribute("vspace"));
        if (vs != null) {
            String v = dimensionText(vs);
            declare(out, "margin-top", v);
            declare(out, "margin-bottom", v);
        }
        int border = parseNonNegative(node.getAttribute("border"));
        if (border >= 0) {
            declare(out, "border-width", border + "px");
            declare(out, "border-style", "solid");
        }
    }

    /** 埋め込みの {@code align}（HTML §15.4.3）: 左右は回り込み、残りは縦の揃え。 */
    private static void objectAlign(HtmlNode node, StringBuilder out) {
        String a = lower(node.getAttribute("align"));
        if (a == null) return;
        switch (a) {
            case "left" -> declare(out, "float", "left");
            case "right" -> declare(out, "float", "right");
            case "top" -> declare(out, "vertical-align", "top");
            case "middle", "absmiddle", "abscenter", "center" -> declare(out, "vertical-align", "middle");
            case "bottom", "baseline" -> declare(out, "vertical-align", "baseline");
            case "absbottom" -> declare(out, "vertical-align", "bottom");
            case "texttop" -> declare(out, "vertical-align", "text-top");
            default -> { }
        }
    }

    /** HTML §15.3.8 の {@code table}。 */
    private static void table(HtmlNode node, StringBuilder out) {
        dimension(node, "width", "width", true, out);
        dimension(node, "height", "height", false, out);
        background(node, out);
        int spacing = parseNonNegative(node.getAttribute("cellspacing"));
        if (spacing >= 0) declare(out, "border-spacing", spacing + "px");
        int border = tableBorder(node);
        if (border > 0) {
            declare(out, "border-width", border + "px");
            declare(out, "border-style", "outset");
        }
        String a = lower(node.getAttribute("align"));
        if ("left".equals(a)) declare(out, "float", "left");
        else if ("right".equals(a)) declare(out, "float", "right");
        else if ("center".equals(a)) {
            declare(out, "margin-left", "auto");
            declare(out, "margin-right", "auto");
        }
    }

    /** {@code td}・{@code th}: 自分の属性と、行の持ち主の {@code table} の {@code cellpadding}・{@code border}。 */
    private static void cell(HtmlNode node, StringBuilder out) {
        dimension(node, "width", "width", true, out);
        dimension(node, "height", "height", true, out);
        background(node, out);
        cellAlign(node, out);
        valign(node, out);
        if (node.hasAttribute("nowrap")) declare(out, "white-space", "nowrap");
        HtmlNode table = owningTable(node);
        if (table == null) return;
        int padding = parseNonNegative(table.getAttribute("cellpadding"));
        if (padding >= 0) declare(out, "padding", padding + "px");
        if (tableBorder(table) > 0) {
            declare(out, "border-width", "1px");
            declare(out, "border-style", "inset");
        }
    }

    /** セルの行の持ち主の表（{@code table > tr > td} か {@code table > tbody|thead|tfoot > tr > td}）。無ければ null。 */
    private static HtmlNode owningTable(HtmlNode cell) {
        HtmlNode row = cell.parent();
        if (row == null || !"tr".equalsIgnoreCase(row.tag)) return null;
        HtmlNode up = row.parent();
        if (up == null) return null;
        String t = up.tag.toLowerCase(Locale.ROOT);
        if (t.equals("table")) return up;
        if (t.equals("tbody") || t.equals("thead") || t.equals("tfoot")) {
            HtmlNode table = up.parent();
            return table != null && "table".equalsIgnoreCase(table.tag) ? table : null;
        }
        return null;
    }

    /** 表の {@code border} の幅（属性が無ければ -1。値が読めない・空なら 1。HTML §15.3.8）。 */
    private static int tableBorder(HtmlNode table) {
        String v = table.getAttribute("border");
        if (v == null) return -1;
        int n = parseNonNegative(v);
        return n < 0 ? 1 : n;
    }

    /** 行・行の群・セルの {@code align}（文字の揃え）。 */
    private static void cellAlign(HtmlNode node, StringBuilder out) {
        String a = lower(node.getAttribute("align"));
        if (a == null) return;
        switch (a) {
            case "left" -> declare(out, "text-align", "left");
            case "right" -> declare(out, "text-align", "right");
            case "center", "middle" -> declare(out, "text-align", "center");
            case "justify" -> declare(out, "text-align", "justify");
            default -> { }
        }
    }

    private static void valign(HtmlNode node, StringBuilder out) {
        String a = lower(node.getAttribute("valign"));
        if (a == null) return;
        switch (a) {
            case "top", "middle", "bottom", "baseline" -> declare(out, "vertical-align", a);
            default -> { }
        }
    }

    private static void caption(HtmlNode node, StringBuilder out) {
        String a = lower(node.getAttribute("align"));
        if (a == null) return;
        switch (a) {
            case "top", "bottom" -> declare(out, "caption-side", a);
            case "left", "right", "center", "justify" -> declare(out, "text-align", a);
            default -> { }
        }
    }

    /** {@code div}・{@code p}・見出しの {@code align}（HTML §15.3.3）。 */
    private static void blockAlign(HtmlNode node, StringBuilder out) {
        String a = lower(node.getAttribute("align"));
        if (a == null) return;
        switch (a) {
            case "left", "right", "justify" -> declare(out, "text-align", a);
            case "center", "middle" -> declare(out, "text-align", "center");
            default -> { }
        }
    }

    /** {@code font} の {@code color}・{@code face}・{@code size}（HTML §15.3.6）。 */
    private static void font(HtmlNode node, StringBuilder out) {
        String color = legacyColor(node.getAttribute("color"));
        if (color != null) declare(out, "color", color);
        String face = node.getAttribute("face");
        if (face != null && !face.isBlank()) declare(out, "font-family", fontFamilyList(face));
        String size = legacyFontSize(node.getAttribute("size"));
        if (size != null) declare(out, "font-size", size);
    }

    /** {@code hr} の {@code width}・{@code align}・{@code color}・{@code noshade}・{@code size}（HTML §15.3.11）。 */
    private static void hr(HtmlNode node, StringBuilder out) {
        dimension(node, "width", "width", false, out);
        String a = lower(node.getAttribute("align"));
        if ("left".equals(a)) {
            declare(out, "margin-left", "0");
            declare(out, "margin-right", "auto");
        } else if ("right".equals(a)) {
            declare(out, "margin-left", "auto");
            declare(out, "margin-right", "0");
        } else if ("center".equals(a)) {
            declare(out, "margin-left", "auto");
            declare(out, "margin-right", "auto");
        }
        String color = legacyColor(node.getAttribute("color"));
        if (color != null) declare(out, "color", color);
        if (node.hasAttribute("color") || node.hasAttribute("noshade")) declare(out, "border-style", "solid");
        int size = parseNonNegative(node.getAttribute("size"));
        if (size == 1) declare(out, "border-bottom-width", "0");
        else if (size > 1) declare(out, "height", (size - 2) + "px");
    }

    /** {@code body} の {@code text}・{@code bgcolor}・{@code background} と余白の属性（HTML §15.3.3・§15.3.4）。 */
    private static void body(HtmlNode node, StringBuilder out) {
        String text = legacyColor(node.getAttribute("text"));
        if (text != null) declare(out, "color", text);
        background(node, out);
        bodyMargin(node, out, "margin-top", "marginheight", "topmargin");
        bodyMargin(node, out, "margin-bottom", "marginheight", "bottommargin");
        bodyMargin(node, out, "margin-left", "marginwidth", "leftmargin");
        bodyMargin(node, out, "margin-right", "marginwidth", "rightmargin");
    }

    private static void bodyMargin(HtmlNode node, StringBuilder out, String property, String shared, String own) {
        int v = parseNonNegative(node.getAttribute(own));
        if (v < 0) v = parseNonNegative(node.getAttribute(shared));
        if (v >= 0) declare(out, property, v + "px");
    }

    /** {@code bgcolor}（古い色）と {@code background}（画像の URL）。 */
    private static void background(HtmlNode node, StringBuilder out) {
        String bg = legacyColor(node.getAttribute("bgcolor"));
        if (bg != null) declare(out, "background-color", bg);
        String image = node.getAttribute("background");
        if (image != null && !image.isBlank()) declare(out, "background-image", "url(" + quoted(image.strip()) + ")");
    }

    /** {@code ol}・{@code ul}・{@code li} の {@code type}（HTML §15.3.7。{@code ol} の 1 字の型は大文字と小文字を区別する）。 */
    private static void listType(HtmlNode node, String tag, StringBuilder out) {
        String t = trim(node.getAttribute("type"));
        if (t == null || t.isEmpty()) return;
        String v = switch (t) {
            case "1" -> "decimal";
            case "a" -> "lower-alpha";
            case "A" -> "upper-alpha";
            case "i" -> "lower-roman";
            case "I" -> "upper-roman";
            default -> tag.equals("ol") ? null : switch (t.toLowerCase(Locale.ROOT)) {
                case "none", "disc", "circle", "square" -> t.toLowerCase(Locale.ROOT);
                default -> null;
            };
        };
        if (v != null) declare(out, "list-style-type", v);
    }

    // ==========================================
    // 属性の値の読み方（HTML §2.3.4）
    // ==========================================

    /** 属性 {@code attr} を寸法の値として読み、{@code property} に写す（{@code ignoringZero} なら 0 は写さない）。 */
    private static void dimension(HtmlNode node, String attr, String property, boolean ignoringZero, StringBuilder out) {
        double[] d = parseDimension(node.getAttribute(attr));
        if (d == null || ignoringZero && d[0] == 0) return;
        declare(out, property, dimensionText(d));
    }

    private static String dimensionText(double[] d) {
        return number(d[0]) + (d[1] != 0 ? "%" : "px");
    }

    /**
     * 寸法の値（HTML §2.3.4.4）: 先頭の空白を飛ばし、数字の列と小数部を読む。後ろに {@code %} があれば割合。読めなければ null。
     * 戻り値は {@code [値, 割合なら 1]}。
     */
    static double[] parseDimension(String s) {
        if (s == null) return null;
        int i = 0, n = s.length();
        while (i < n && isSpace(s.charAt(i))) i++;
        if (i >= n || !isDigit(s.charAt(i))) return null;
        int start = i;
        while (i < n && isDigit(s.charAt(i))) i++;
        double value;
        try {
            value = Double.parseDouble(s.substring(start, i));
            if (i < n && s.charAt(i) == '.' && i + 1 < n && isDigit(s.charAt(i + 1))) {
                int f = ++i;
                while (i < n && isDigit(s.charAt(i))) i++;
                value += Double.parseDouble("0." + s.substring(f, i));
            } else if (i < n && s.charAt(i) == '.') {
                i++;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        if (!Double.isFinite(value)) return null;
        return new double[]{value, i < n && s.charAt(i) == '%' ? 1 : 0};
    }

    /** 非負の整数（HTML §2.3.4.2）。読めなければ -1。 */
    static int parseNonNegative(String s) {
        if (s == null) return -1;
        int i = 0, n = s.length();
        while (i < n && isSpace(s.charAt(i))) i++;
        if (i < n && s.charAt(i) == '+') i++;
        if (i >= n || !isDigit(s.charAt(i))) return -1;
        long v = 0;
        while (i < n && isDigit(s.charAt(i))) {
            v = v * 10 + (s.charAt(i++) - '0');
            if (v > Integer.MAX_VALUE) return -1;
        }
        return (int) v;
    }

    /**
     * 古い色の値（HTML §2.3.6.5 rules for parsing a legacy colour value）を {@code #rrggbb} で。空・{@code transparent}・読めなければ null。
     * 色の名前は CSS の名前の色、それ以外は 16 進の字の並びとして読む（{@code chucknorris} は {@code #c00000}）。
     */
    static String legacyColor(String input) {
        if (input == null) return null;
        String s = input.strip();
        if (s.isEmpty() || s.equalsIgnoreCase("transparent")) return null;
        if (!s.startsWith("#") && s.chars().allMatch(c -> c < 128 && Character.isLetter(c))) {
            String name = s.toLowerCase(Locale.ROOT);
            if (!name.equals("currentcolor") && ColorParser.isColor(name)) return hex(ColorParser.parseColor(name));
        }
        if (s.length() == 4 && s.charAt(0) == '#' && isHex(s.charAt(1)) && isHex(s.charAt(2)) && isHex(s.charAt(3))) {
            int r = Character.digit(s.charAt(1), 16) * 17, g = Character.digit(s.charAt(2), 16) * 17, b = Character.digit(s.charAt(3), 16) * 17;
            return hex((r << 16) | (g << 8) | b);
        }
        StringBuilder t = new StringBuilder();
        s.codePoints().forEach(cp -> t.append(cp > 0xFFFF ? "00" : Character.toString(cp)));
        if (t.length() > 128) t.setLength(128);
        if (t.charAt(0) == '#') t.deleteCharAt(0);
        for (int i = 0; i < t.length(); i++) if (!isHex(t.charAt(i))) t.setCharAt(i, '0');
        while (t.isEmpty() || t.length() % 3 != 0) t.append('0');
        int len = t.length() / 3;
        String r = t.substring(0, len), g = t.substring(len, 2 * len), b = t.substring(2 * len);
        if (len > 8) {
            r = r.substring(len - 8);
            g = g.substring(len - 8);
            b = b.substring(len - 8);
            len = 8;
        }
        while (len > 2 && r.charAt(0) == '0' && g.charAt(0) == '0' && b.charAt(0) == '0') {
            r = r.substring(1);
            g = g.substring(1);
            b = b.substring(1);
            len--;
        }
        if (len > 2) {
            r = r.substring(0, 2);
            g = g.substring(0, 2);
            b = b.substring(0, 2);
        }
        return hex((Integer.parseInt(r, 16) << 16) | (Integer.parseInt(g, 16) << 8) | Integer.parseInt(b, 16));
    }

    /** 古いフォントの大きさ（HTML §15.3.6 rules for parsing a legacy font size）。読めなければ null。 */
    static String legacyFontSize(String input) {
        if (input == null) return null;
        String s = input.strip();
        int i = 0, mode = 0;
        if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) mode = s.charAt(i++) == '+' ? 1 : -1;
        if (i >= s.length() || !isDigit(s.charAt(i))) return null;
        int v = 0;
        while (i < s.length() && isDigit(s.charAt(i)) && v < 100) v = v * 10 + (s.charAt(i++) - '0');
        if (mode != 0) v = 3 + mode * v;
        v = Math.max(1, Math.min(7, v));
        return switch (v) {
            case 1 -> "x-small";
            case 2 -> "small";
            case 3 -> "medium";
            case 4 -> "large";
            case 5 -> "x-large";
            case 6 -> "xx-large";
            default -> "xxx-large";
        };
    }

    /** {@code face} のカンマで区切った名前の列を、空白を含む名前は引用して書く。 */
    private static String fontFamilyList(String face) {
        StringBuilder out = new StringBuilder();
        for (String part : face.split(",")) {
            String name = part.strip();
            if (name.isEmpty()) continue;
            if (!out.isEmpty()) out.append(", ");
            out.append(name.matches("[A-Za-z][A-Za-z0-9-]*") ? name : quoted(name));
        }
        return out.toString();
    }

    // ==========================================
    // 小物
    // ==========================================

    private static void declare(StringBuilder out, String property, String value) {
        if (!out.isEmpty()) out.append(' ');
        out.append(property).append(": ").append(value).append(';');
    }

    private static String quoted(String s) {
        StringBuilder sb = new StringBuilder();
        CssSerialization.appendString(sb, s);
        return sb.toString();
    }

    private static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : CssNumbers.trimmed(v, 6);
    }

    private static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06x", rgb & 0xFFFFFF);
    }

    private static String trim(String s) {
        return s == null ? null : s.strip();
    }

    private static String lower(String s) {
        return s == null ? null : s.strip().toLowerCase(Locale.ROOT);
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isHex(char c) {
        return Character.digit(c, 16) >= 0 && c < 128;
    }
}
