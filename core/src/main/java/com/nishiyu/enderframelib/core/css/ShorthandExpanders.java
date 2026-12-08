package com.nishiyu.enderframelib.core.css;



import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

/**
 * ショートハンドの値をロングハンドの値に分ける関数群。{@link PropertyRegistry} が
 * プロパティごとに 1 つずつ参照する。
 *
 * どれも「値の文字列 → ロングハンド名と値の対応」の純関数で、返した対応は
 * 算出スタイルに {@code putIfAbsent} で入る。値として解釈できなければ空の対応を返し、
 * カスケードはその宣言を無効として捨てる（先行するロングハンドを消さない）。
 */
final class ShorthandExpanders {

    private static final String[] SIDES = {"top", "right", "bottom", "left"};



    private ShorthandExpanders() {}

    /** {@code margin} / {@code padding} の 1〜4 値を辺ごとに配る。 */
    static Map<String, String> box(String property, String value) {
        return boxSuffixed(property, null, value);
    }

    /** {@code border-width} のように辺の後ろに接尾辞が付く 1〜4 値。 */
    static Map<String, String> boxSuffixed(String prefix, String suffix, String value) {
        List<String> parts = splitTopLevelTokens(value);
        Map<String, String> out = new LinkedHashMap<>();
        if (parts.isEmpty() || parts.size() > 4) return out;
        String[] edges = switch (parts.size()) {
            case 1 -> new String[]{parts.get(0), parts.get(0), parts.get(0), parts.get(0)};
            case 2 -> new String[]{parts.get(0), parts.get(1), parts.get(0), parts.get(1)};
            case 3 -> new String[]{parts.get(0), parts.get(1), parts.get(2), parts.get(1)};
            default -> new String[]{parts.get(0), parts.get(1), parts.get(2), parts.get(3)};
        };
        for (int i = 0; i < SIDES.length; i++) {
            out.put(prefix + "-" + SIDES[i] + (suffix != null ? "-" + suffix : ""), edges[i]);
        }
        return out;
    }

    /** {@code inset} は辺の名前そのもの（top / right / bottom / left）に配る。 */
    static Map<String, String> inset(String value) {
        Map<String, String> edges = box("x", value);
        Map<String, String> out = new LinkedHashMap<>();
        for (String side : SIDES) {
            String v = edges.get("x-" + side);
            if (v != null) out.put(side, v);
        }
        return out;
    }

    /** {@code gap: <row-gap> <column-gap>}。値が 1 つなら両軸に同じ値。 */
    static Map<String, String> gap(String value) {
        List<String> parts = splitTopLevelTokens(value);
        Map<String, String> out = new LinkedHashMap<>();
        if (parts.isEmpty() || parts.size() > 2) return out;
        out.put("row-gap", parts.get(0));
        out.put("column-gap", parts.size() == 2 ? parts.get(1) : parts.get(0));
        return out;
    }

    /**
     * {@code flex: none | [<grow> <shrink>? || <basis>]}（CSS Flexbox 1 §7.1.1）。grow と shrink は続けて書き、basis はその前後に置ける。
     * 単位の無い 0 は、前に flex の係数が 2 つ無ければ係数（{@code flex: 0 0 1} は無効）。語が係数か basis かは {@code flex-grow}・
     * {@code flex-basis} の文法で決める（{@code calc(1)} は係数、{@code fit-content(10px)}・{@code stretch} は basis。M8-4 ②）。
     */
    static Map<String, String> flex(String value) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        String grow = null, shrink = null, basis = null;
        if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "none")) {
            grow = "0";
            shrink = "0";
            basis = "auto";
        } else if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "initial")) { // 全域キーワードの経路を通らない展開
            grow = "0";
            shrink = "1";
            basis = "auto";
        } else if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "auto")) {
            grow = "1";
            shrink = "1";
            basis = "auto";
        } else {
            if (words.isEmpty() || words.size() > 3) return Map.of();
            boolean previousWasGrow = false;
            for (List<ComponentValue> w : words) {
                boolean factor = ShorthandWords.fits("flex-grow", w);
                if (factor && grow == null) {
                    grow = ShorthandWords.text(w);
                    previousWasGrow = true;
                    continue;
                }
                if (factor && previousWasGrow && shrink == null) {
                    shrink = ShorthandWords.text(w);
                } else if (basis == null && ShorthandWords.fits("flex-basis", w) && (!factor || grow != null && shrink != null)) {
                    basis = ShorthandWords.text(w);
                } else {
                    return Map.of();
                }
                previousWasGrow = false;
            }
            // 単一の数値 (flex: 1) は 1 1 0%、単一の長さ (flex: 30px) は 1 1 30px
            if (grow == null) grow = "1";
            if (shrink == null) shrink = "1";
            if (basis == null) basis = "0%";
        }
        Map<String, String> out = new LinkedHashMap<>();
        out.put("flex-grow", grow);
        out.put("flex-shrink", shrink);
        out.put("flex-basis", basis);
        return out;
    }



    /** 長さか数式（{@code 10px} / {@code 50%} / {@code calc(...)}）。単位の無い数値は含まない。 */
    private static boolean isLengthLike(String part) {
        String lower = part.toLowerCase();
        if (lower.startsWith("calc(") || lower.startsWith("min(") || lower.startsWith("max(")
                || lower.startsWith("clamp(")) {
            return true;
        }
        return startsNumeric(lower) && !isUnitlessNumber(lower);
    }

    /**
     * {@code border-radius: <横の半径>{1,4} [ / <縦の半径>{1,4} ]?} を角ごとのロングハンドへ。
     * 縦が横と同じ角は 1 値、違う角は横と縦の 2 値にする（CSS Backgrounds 3 §5.1）。
     *
     * 何が壊れていたか: 以前は展開せず、描画がショートハンドの文字列だけを読んでいたので、
     * 角ごとのロングハンドが効かなかった。
     */
    static Map<String, String> borderRadius(String value) {
        List<String> tokens = splitTopLevelTokens(spaceOutSlash(value.trim()));
        int slash = tokens.indexOf("/");
        if (slash >= 0 && tokens.lastIndexOf("/") != slash) return Map.of();
        List<String> horizontal = slash < 0 ? tokens : tokens.subList(0, slash);
        List<String> vertical = slash < 0 ? horizontal : tokens.subList(slash + 1, tokens.size());
        String[] h = radiusCorners(horizontal);
        String[] v = radiusCorners(vertical);
        if (h == null || v == null) return Map.of();
        String[] corners = {"top-left", "top-right", "bottom-right", "bottom-left"};
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) {
            out.put("border-" + corners[i] + "-radius", h[i].equals(v[i]) ? h[i] : h[i] + " " + v[i]);
        }
        return out;
    }

    /** 1〜4 個の半径を左上・右上・右下・左下に配る。負の値や長さでないものがあれば null。 */
    private static String[] radiusCorners(List<String> parts) {
        if (parts.isEmpty() || parts.size() > 4) return null;
        for (String p : parts) {
            if (p.startsWith("-") || !(isLengthLike(p) || isUnitlessNumber(p))) return null;
        }
        return switch (parts.size()) {
            case 1 -> new String[]{parts.get(0), parts.get(0), parts.get(0), parts.get(0)};
            case 2 -> new String[]{parts.get(0), parts.get(1), parts.get(0), parts.get(1)};
            case 3 -> new String[]{parts.get(0), parts.get(1), parts.get(2), parts.get(1)};
            default -> new String[]{parts.get(0), parts.get(1), parts.get(2), parts.get(3)};
        };
    }

    /** {@code flex-flow: <'flex-direction'> || <'flex-wrap'>}。 */
    static Map<String, String> flexFlow(String value) {
        return anyOrder(value, "flex-direction", "flex-wrap");
    }

    /**
     * {@code overflow} を {@code overflow-x} / {@code overflow-y} に展開する。
     * 読み手が短縮形と軸別で分かれていて、どちらを見るかで挙動が変わっていたため、
     * 軸別のロングハンドを常に用意しておく。
     */
    static Map<String, String> overflow(String value) {
        List<String> parts = splitTopLevelTokens(value);
        Map<String, String> out = new LinkedHashMap<>();
        if (parts.isEmpty() || parts.size() > 2) return out;
        out.put("overflow-x", parts.get(0));
        out.put("overflow-y", parts.size() == 2 ? parts.get(1) : parts.get(0));
        return out;
    }

    /**
     * {@code border} は 4 辺のショートハンドに同じ値を配り（辺のショートハンドがさらに分ける）、{@code border-image} を初期値に戻す
     * （CSS Backgrounds 3 §4.4。M8-4 ②）。
     */
    static Map<String, String> border(String value) {
        Map<String, String> out = new LinkedHashMap<>();
        if (borderParts(value, "border-top").isEmpty()) return out;
        for (String side : SIDES) out.put("border-" + side, value);
        out.put("border-image", "none");
        return out;
    }

    /** {@code border-<辺>: <width> || <style> || <color>}。 */
    static Function<String, Map<String, String>> borderSide(String side) {
        return value -> borderParts(value, "border-" + side);
    }

    static Map<String, String> outline(String value) {
        return borderParts(value, "outline");
    }

    // ---- grid-template / grid（CSS Grid 1 §7.4 / §7.8）

    /**
     * {@code grid-template}: {@code <rows> / <columns>}、または行ごとに領域名の文字列を書く形
     * （{@code "a b" 40px "c d" / 1fr 2fr}）。書かれなかった方は {@code none}。読めなければ空。
     */
    static Map<String, String> gridTemplate(String value) {
        Map<String, String> out = new LinkedHashMap<>();
        String v = value.trim();
        if (v.isEmpty()) return out;
        if (v.equalsIgnoreCase("none")) {
            out.put("grid-template-rows", "none");
            out.put("grid-template-columns", "none");
            out.put("grid-template-areas", "none");
            return out;
        }
        int slash = topLevelSlash(v);
        String left = slash < 0 ? v : v.substring(0, slash).trim();
        String right = slash < 0 ? "none" : v.substring(slash + 1).trim();
        if (left.isEmpty() || right.isEmpty()) return out;

        if (left.indexOf('"') < 0 && left.indexOf('\'') < 0) {
            out.put("grid-template-rows", left);
            out.put("grid-template-columns", right);
            out.put("grid-template-areas", "none");
            return out;
        }
        // 行ごとに [名前]? "領域" サイズ? [名前]?（サイズが無ければ auto）
        List<String> parts = new ArrayList<>();
        List<String> areas = new ArrayList<>();
        int sizeSlot = -1;
        for (String token : splitTopLevelTokens(left)) {
            if (token.startsWith("[")) {
                // 続いた名前の並び（行の後ろの名前と次の行の前の名前）は 1 つの <line-names> に合わせる（CSS Grid 1 §7.4）
                int last = parts.size() - 1;
                if (last >= 0 && parts.get(last).startsWith("[")) {
                    String merged = (parts.get(last).substring(1, parts.get(last).length() - 1).trim() + " "
                            + token.substring(1, token.length() - 1).trim()).trim();
                    parts.set(last, "[" + merged + "]");
                } else {
                    parts.add(token);
                }
                sizeSlot = -1; // 大きさは領域の文字列の直後だけ
            } else if (token.startsWith("\"") || token.startsWith("'")) {
                areas.add(token);
                sizeSlot = parts.size();
                parts.add("auto");
            } else if (sizeSlot >= 0) {
                parts.set(sizeSlot, token);
                sizeSlot = -1;
            } else {
                return Map.of();
            }
        }
        if (areas.isEmpty()) return Map.of();
        out.put("grid-template-rows", String.join(" ", parts));
        out.put("grid-template-columns", right);
        out.put("grid-template-areas", String.join(" ", areas));
        return out;
    }

    /**
     * {@code grid}: {@code grid-template} の形、{@code <rows> / auto-flow [dense] <auto-columns>?}、
     * {@code auto-flow [dense] <auto-rows>? / <columns>}。書かれなかったロングハンドは初期値に戻る。
     */
    static Map<String, String> grid(String value) {
        String v = value.trim();
        Map<String, String> out = new LinkedHashMap<>();
        if (v.isEmpty()) return out;
        int slash = topLevelSlash(v);
        String lower = v.toLowerCase();
        if (slash >= 0 && lower.contains("auto-flow")) {
            String left = v.substring(0, slash).trim(), right = v.substring(slash + 1).trim();
            boolean rowFlow = left.toLowerCase().contains("auto-flow");
            String flowSide = rowFlow ? left : right, templateSide = rowFlow ? right : left;
            if (templateSide.isEmpty() || templateSide.toLowerCase().contains("auto-flow")) return Map.of();
            boolean dense = false;
            StringBuilder autoSize = new StringBuilder();
            for (String token : splitTopLevelTokens(flowSide)) {
                String t = token.toLowerCase();
                if (t.equals("auto-flow")) continue;
                if (t.equals("dense")) dense = true;
                else autoSize.append(autoSize.length() > 0 ? " " : "").append(token);
            }
            String autoTracks = autoSize.length() > 0 ? autoSize.toString() : "auto";
            out.put("grid-template-areas", "none");
            if (rowFlow) {
                out.put("grid-template-rows", "none");
                out.put("grid-template-columns", templateSide);
                out.put("grid-auto-rows", autoTracks);
                out.put("grid-auto-columns", "auto");
                out.put("grid-auto-flow", dense ? "row dense" : "row");
            } else {
                out.put("grid-template-rows", templateSide);
                out.put("grid-template-columns", "none");
                out.put("grid-auto-rows", "auto");
                out.put("grid-auto-columns", autoTracks);
                out.put("grid-auto-flow", dense ? "column dense" : "column");
            }
            return out;
        }
        Map<String, String> template = gridTemplate(v);
        if (template.isEmpty()) return out;
        out.putAll(template);
        out.put("grid-auto-rows", "auto");
        out.put("grid-auto-columns", "auto");
        out.put("grid-auto-flow", "row");
        return out;
    }

    /** 最上位（括弧と引用符の外）の最初の {@code /} の位置。無ければ -1。 */
    private static int topLevelSlash(String s) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == '/' && depth == 0) {
                return i;
            }
        }
        return -1;
    }

    static Map<String, String> columnRule(String value) {
        return borderParts(value, "column-rule");
    }

    /** {@code columns: <column-width> || <column-count>}。書かれなかった方は {@code auto}（{@code auto} はどちらにも入る）。 */
    static Map<String, String> columns(String value) {
        Map<String, String> out = anyOrder(value, "column-width", "column-count");
        if (out.isEmpty()) return out;
        out.putIfAbsent("column-width", "auto");
        out.putIfAbsent("column-count", "auto");
        return out;
    }

    /**
     * 順不同（{@code ||}）の 1 語ずつの成分 {@code longhands} を、語ごとにロングハンドの文法で読み分ける（M8-4 ②。以前は成分ごとに
     * キーワードの集合を写して持っていた）。書かれなかった成分は表に入れない。読めなければ空。
     */
    static Map<String, String> anyOrder(String value, String... longhands) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        if (words.isEmpty() || words.size() > longhands.length) return Map.of();
        int[] max = new int[longhands.length];
        java.util.Arrays.fill(max, 1);
        int[][] at = ShorthandWords.assign(words, longhands, max);
        if (at == null) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < longhands.length; i++) {
            if (at[i] != null) out.put(longhands[i], ShorthandWords.text(words, at[i][0], at[i][1]));
        }
        return out;
    }

    /** 幅・線種・色（{@code <line-width> || <line-style> || <color>}）を、{@code prefix-width} などの文法で順不同に読み分ける。 */
    private static Map<String, String> borderParts(String value, String prefix) {
        return anyOrder(value, prefix + "-width", prefix + "-style", prefix + "-color");
    }


    /**
     * {@code background: [<bg-layer>,]* <final-bg-layer>}（CSS Backgrounds 3 §3.10）。
     * 各ロングハンドはレイヤーごとの値をカンマで並べたリストになり、書かれなかった値は初期値に戻る。
     * 色は最後のレイヤーにだけ書ける。箱のキーワードが 1 つなら origin と clip の両方、2 つなら順に origin・clip。
     * 語がどの成分かは各ロングハンドの文法で決める（{@link LayerShorthands}。M8-4 ②）。
     */
    static Map<String, String> background(String value) {
        return LayerShorthands.BACKGROUND.expand(value);
    }

    /**
     * {@code mask: <mask-layer>#}（CSS Masking 1 §7.1）: 画像・位置 / 大きさ・繰り返し・箱 2 つ（2 つ目は {@code no-clip} も）・合成・
     * 読み方。箱の既定はどちらも {@code border-box}。
     */
    static Map<String, String> mask(String value) {
        return LayerShorthands.MASK.expand(value);
    }

    /**
     * {@code border-image}: {@code <source> || <slice> [ / <width> | / <width>? / <outset> ]? || <repeat>}。語は順不同で、どの成分かは
     * ロングハンドの文法で決める（M8-4 ②）。省いた項目は初期値。
     */
    static Map<String, String> borderImage(String value) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("border-image-source", "none");
        out.put("border-image-slice", "100%");
        out.put("border-image-width", "1");
        out.put("border-image-outset", "0");
        out.put("border-image-repeat", "stretch");
        if (value == null || value.isBlank()) return out;
        List<List<ComponentValue>> w = ShorthandWords.wordsWithSlash(CssSyntax.parseComponentValues(value));
        boolean source = false, repeat = false, slice = false;
        int i = 0, n = w.size();
        while (i < n) {
            int end;
            if (!source && ShorthandWords.fitsWord("border-image-source", w, i)) {
                out.put("border-image-source", ShorthandWords.text(w.get(i++)));
                source = true;
            } else if (!repeat && (end = longest("border-image-repeat", w, i, 2)) > i) {
                out.put("border-image-repeat", ShorthandWords.text(w, i, end));
                repeat = true;
                i = end;
            } else if (!slice && (end = longest("border-image-slice", w, i, 5)) > i) {
                out.put("border-image-slice", ShorthandWords.text(w, i, end));
                slice = true;
                i = end;
                if (i < n && ShorthandWords.isDelim(w.get(i), '/')) {
                    i++;
                    int widthEnd = longest("border-image-width", w, i, 4);
                    if (widthEnd > i) out.put("border-image-width", ShorthandWords.text(w, i, widthEnd));
                    boolean hasWidth = widthEnd > i;
                    i = widthEnd;
                    if (i < n && ShorthandWords.isDelim(w.get(i), '/')) {
                        i++;
                        int outsetEnd = longest("border-image-outset", w, i, 4);
                        if (outsetEnd == i) return Map.of();
                        out.put("border-image-outset", ShorthandWords.text(w, i, outsetEnd));
                        i = outsetEnd;
                    } else if (!hasWidth) {
                        return Map.of();
                    }
                }
            } else {
                return Map.of();
            }
        }
        return out;
    }

    /** 語 {@code from} から最大 {@code max} 語で {@code longhand} の値になる最も長い並びの終わり（無ければ {@code from}）。 */
    static int longest(String longhand, List<List<ComponentValue>> words, int from, int max) {
        for (int end = Math.min(words.size(), from + max); end > from; end--) {
            boolean slash = false;
            for (int k = from; k < end; k++) slash |= ShorthandWords.isDelim(words.get(k), '/');
            if (!slash && ShorthandWords.fitsRun(longhand, words, from, end)) return end;
        }
        return from;
    }

    /** {@code -webkit-text-stroke}: {@code <width> || <color>}（順不同）。省いた色は {@code currentcolor}、幅は 0。 */
    static Map<String, String> textStroke(String value) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("-webkit-text-stroke-width", "0");
        out.put("-webkit-text-stroke-color", "currentcolor");
        if (value == null || value.isBlank()) return out;
        Map<String, String> parts = anyOrder(value, "-webkit-text-stroke-width", "-webkit-text-stroke-color");
        if (parts.isEmpty()) return Map.of();
        out.putAll(parts);
        return out;
    }


    /** 括弧の外の {@code /} を前後の空白で区切る（{@code center/cover} を 3 語に分けるため）。 */
    private static String spaceOutSlash(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 4);
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && depth > 0) depth--;
            if (c == '/' && depth == 0) sb.append(" / ");
            else sb.append(c);
        }
        return sb.toString();
    }

    /**
     * {@code list-style: <position> || <image> || <type>}。{@code none} は型と画像のどちらにも合うので、書かれなかった方へ入れる
     * （CSS Lists 3 §3.4）。語がどの成分かはロングハンドの文法で決める（勾配は画像。M8-4 ②）。
     */
    static Map<String, String> listStyle(String value) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        List<List<ComponentValue>> rest = new ArrayList<>(words.size());
        int nones = 0;
        for (List<ComponentValue> w : words) {
            if (ShorthandWords.isIdent(w, "none")) nones++;
            else rest.add(w);
        }
        String[] slots = {"list-style-position", "list-style-image", "list-style-type"};
        if (rest.size() > 3) return Map.of();
        int[][] at = ShorthandWords.assign(rest, slots, new int[]{1, 1, 1});
        if (at == null) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < slots.length; i++) if (at[i] != null) out.put(slots[i], ShorthandWords.text(rest, at[i][0], at[i][1]));
        if (nones > 0 && !out.containsKey("list-style-type")) {
            out.put("list-style-type", "none");
            nones--;
        }
        if (nones > 0 && !out.containsKey("list-style-image")) {
            out.put("list-style-image", "none");
            nones--;
        }
        if (nones > 0) return Map.of();
        out.putIfAbsent("list-style-type", "disc");
        out.putIfAbsent("list-style-position", "outside");
        out.putIfAbsent("list-style-image", "none");
        return out;
    }

    /**
     * {@code font: [<style> || <variant> || <weight> || <stretch>]? <size>[/<line-height>]? <family>}（CSS Fonts 4 §2.8）。
     * 書かれなかったロングハンドは初期値に戻る。語がどの成分かはロングハンドの文法で決め（{@code font-size: math}）、{@code /} は最上位の
     * 区切りだけを見る（{@code calc(16px / 2)} の中は切らない。M8-4 ②）。システムフォントのキーワード（{@code caption} など）は解釈しない。
     */
    static Map<String, String> font(String value) {
        List<List<ComponentValue>> w = ShorthandWords.wordsWithSlash(CssSyntax.parseComponentValues(value));
        String style = "normal", variant = "normal", weight = "normal";
        boolean hasStyle = false, hasVariant = false, hasWeight = false, hasStretch = false;
        int i = 0, prefix = 0;
        for (; i < w.size() && prefix < 4; i++, prefix++) {
            List<ComponentValue> word = w.get(i);
            if (ShorthandWords.isIdent(word, "normal")) continue;
            if (!hasStyle && ShorthandWords.fits("font-style", word)) {
                style = ShorthandWords.text(word);
                hasStyle = true;
            } else if (!hasVariant && ShorthandWords.isIdent(word, "small-caps")) {
                variant = ShorthandWords.text(word);
                hasVariant = true;
            } else if (!hasWeight && ShorthandWords.fits("font-weight", word)) {
                weight = ShorthandWords.text(word);
                hasWeight = true;
            } else if (!hasStretch && FONT_WIDTH.matches(word)) {
                hasStretch = true; // font-width は持たない（初期値に戻るだけ）
            } else {
                break;
            }
        }
        if (i >= w.size() || !ShorthandWords.fitsWord("font-size", w, i)) return Map.of();
        String size = ShorthandWords.text(w.get(i++));
        String lineHeight = "normal";
        if (i < w.size() && ShorthandWords.isDelim(w.get(i), '/')) {
            if (++i >= w.size() || !ShorthandWords.fitsWord("line-height", w, i)) return Map.of();
            lineHeight = ShorthandWords.text(w.get(i++));
        }
        if (i >= w.size() || !ShorthandWords.fitsRun("font-family", w, i, w.size())) return Map.of(); // font-family は必須
        Map<String, String> out = new LinkedHashMap<>();
        out.put("font-style", style);
        out.put("font-variant", variant);
        out.put("font-weight", weight);
        out.put("font-size", size);
        out.put("line-height", lineHeight);
        out.put("font-family", ShorthandWords.text(w, i, w.size()));
        return out;
    }

    /** {@code font} の中の幅の語（{@code <font-width-css3>}。宣言の表の名前つきの生成規則）。 */
    private static final ValueGrammar FONT_WIDTH = ValueGrammar.lazy("<font-width-css3>");

    /** 括弧内と文字列リテラル内の空白では分割しない（トークンの上で空白区切りにする）。 */
    static List<String> splitTopLevelTokens(String s) {
        List<String> out = new ArrayList<>(4);
        for (List<ComponentValue> part : CssSyntax.splitOnWhitespace(CssSyntax.parseComponentValues(s))) {
            out.add(CssSyntax.serialize(part));
        }
        return out;
    }

    /** 先頭が数値（符号付きでもよい）・寸法・割合のトークンか。 */
    static boolean startsNumeric(String part) {
        Token first = firstToken(part);
        return first != null && (first.type() == Type.NUMBER || first.type() == Type.DIMENSION
                || first.type() == Type.PERCENTAGE);
    }

    /** 符号の無い、単位も無い数値だけか（flex の grow / shrink の見分けに使う）。 */
    static boolean isUnitlessNumber(String part) {
        List<Token> tokens = CssSyntax.tokenize(part);
        return tokens.size() == 1 && tokens.getFirst().type() == Type.NUMBER && !part.startsWith("+") && !part.startsWith("-");
    }


    private static Token firstToken(String part) {
        for (Token t : CssSyntax.tokenize(part)) {
            if (t.type() != Type.WHITESPACE) return t;
        }
        return null;
    }

    /**
     * {@code container: <name>+ [ / <type> ]?}。名前は空白区切りの識別子（{@code none} は名前なし）、
     * 種類は {@code normal} / {@code size} / {@code inline-size}。種類を省けば {@code normal}。
     */
    static Map<String, String> container(String value) {
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(value));
        int slash = -1;
        for (int i = 0; i < values.size(); i++) {
            Token t = CssSyntax.tokenOf(values.get(i));
            if (t != null && t.isDelim('/')) {
                if (slash >= 0) return Map.of();
                slash = i;
            }
        }
        List<ComponentValue> names = slash < 0 ? values : values.subList(0, slash);
        List<ComponentValue> type = slash < 0 ? List.of() : CssSyntax.trim(values.subList(slash + 1, values.size()));
        if (CssSyntax.trim(names).isEmpty() || (slash >= 0 && type.size() != 1)) return Map.of();

        Map<String, String> out = new LinkedHashMap<>();
        out.put("container-name", CssSyntax.serialize(CssSyntax.trim(names)));
        out.put("container-type", slash < 0 ? "normal" : CssSyntax.serialize(type));
        return out;
    }

    private static final Set<String> POSITION_TRY_ORDERS = Set.of(
            "normal", "most-width", "most-height", "most-block-size", "most-inline-size");

    /** {@code position-try: <'position-try-order'>? <'position-try-fallbacks'>}。 */
    static Map<String, String> positionTry(String value) {
        if (value == null || value.isBlank()) return Map.of();
        List<ComponentValue> values = CssSyntax.trim(CssSyntax.parseComponentValues(value));
        if (values.isEmpty()) return Map.of();
        String order = "normal";
        int start = 0;
        Token first = CssSyntax.tokenOf(values.getFirst());
        if (first != null && first.type() == Type.IDENT) {
            String lower = first.value().toLowerCase(java.util.Locale.ROOT);
            if (POSITION_TRY_ORDERS.contains(lower)) {
                order = lower;
                start = 1;
            }
        }
        List<ComponentValue> rest = CssSyntax.trim(values.subList(start, values.size()));
        if (rest.isEmpty()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        out.put("position-try-order", order);
        out.put("position-try-fallbacks", CssSyntax.serialize(rest));
        return out;
    }

    /**
     * {@code contain-intrinsic-size: [none | <length> | auto [none | <length>]]{1,2}}。
     * 1 個なら幅・高さの両方、2 個なら幅・高さの順。{@code %} は無効。
     */
    static Map<String, String> containIntrinsicSize(String value) {
        if (value == null || value.isBlank()) return Map.of();
        List<String> tokens = splitTopLevelTokens(value);
        if (tokens.isEmpty()) return Map.of();
        List<String> items = new ArrayList<>(2);
        for (int i = 0; i < tokens.size(); i++) {
            String tok = tokens.get(i).trim();
            if ("auto".equalsIgnoreCase(tok)) {
                if (i + 1 >= tokens.size()) return Map.of();
                String next = tokens.get(++i).trim();
                if (!isContainIntrinsicLengthToken(next)) return Map.of();
                items.add("auto " + next);
            } else {
                if (!isContainIntrinsicLengthToken(tok)) return Map.of();
                items.add(tok);
            }
            if (items.size() > 2) return Map.of();
        }
        if (items.isEmpty()) return Map.of();
        Map<String, String> out = new LinkedHashMap<>();
        out.put("contain-intrinsic-width", items.get(0));
        out.put("contain-intrinsic-height", items.size() == 2 ? items.get(1) : items.get(0));
        return out;
    }

    private static boolean isContainIntrinsicLengthToken(String token) {
        if (token.isEmpty()) return false;
        if ("none".equalsIgnoreCase(token)) return true;
        if (token.indexOf('%') >= 0) return false;
        Token t = firstToken(token);
        if (t == null) return false;
        if (t.type() == Type.DIMENSION) return t.number() >= 0f;
        if (t.type() == Type.NUMBER) return t.number() == 0f;
        if (t.type() == Type.FUNCTION) {
            String fn = t.value().toLowerCase(java.util.Locale.ROOT);
            return "calc".equals(fn) || "min".equals(fn) || "max".equals(fn) || "clamp".equals(fn);
        }
        return false;
    }
}
