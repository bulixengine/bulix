package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.CssSyntax.Block;
import io.github.bulixengine.core.l2_document.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * ショートハンドの値をロングハンドの値に分ける関数群。{@link PropertyRegistry} がプロパティごとに 1 つずつ参照する。
 *
 * <p>どれも「読んだ値 → ロングハンド名と値の対応」の純関数で、返した対応は算出スタイルに {@code putIfAbsent} で入る。値として解釈
 * できなければ空の対応を返し、カスケードはその宣言を無効として捨てる（先行するロングハンドを消さない）。値は解析で読んだコンポーネント値
 * （{@link ParsedValue}）のまま受け取り、分けた値も読んだ列の部分で返す（BX-325 ①。以前は字句を受け取り、展開器ごと・展開した値ごとに
 * 読み直していた）。</p>
 */
final class ShorthandExpanders {

    private static final String[] SIDES = {"top", "right", "bottom", "left"};

    /** 展開器が書く定数の値（静的初期化で 1 回だけ読む）。 */
    static final ParsedValue ZERO = ParsedValue.constant("0"), ONE = ParsedValue.constant("1"), AUTO = ParsedValue.constant("auto"),
            NONE = ParsedValue.constant("none"), NORMAL = ParsedValue.constant("normal"), ZERO_PERCENT = ParsedValue.constant("0%"),
            HUNDRED_PERCENT = ParsedValue.constant("100%"), STRETCH = ParsedValue.constant("stretch"),
            CURRENT_COLOR = ParsedValue.constant("currentcolor"), DISC = ParsedValue.constant("disc"), OUTSIDE = ParsedValue.constant("outside"),
            ROW = ParsedValue.constant("row"), COLUMN = ParsedValue.constant("column"), ROW_DENSE = ParsedValue.constant("row dense"),
            COLUMN_DENSE = ParsedValue.constant("column dense");

    private ShorthandExpanders() {}

    /** {@code margin} / {@code padding} の 1〜4 値を辺ごとに配る。 */
    static Map<String, ParsedValue> box(String property, ParsedValue value) {
        return boxSuffixed(property, null, value);
    }

    /** {@code border-width} のように辺の後ろに接尾辞が付く 1〜4 値。 */
    static Map<String, ParsedValue> boxSuffixed(String prefix, String suffix, ParsedValue value) {
        ParsedValue[] edges = fourSides(ShorthandWords.words(value));
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (edges == null) return out;
        for (int i = 0; i < SIDES.length; i++) {
            out.put(prefix + "-" + SIDES[i] + (suffix != null ? "-" + suffix : ""), edges[i]);
        }
        return out;
    }

    /** 1〜4 語を上・右・下・左へ配る（CSS Backgrounds 3 §4 の 1〜4 値の規則）。語の数が合わなければ null。 */
    private static ParsedValue[] fourSides(List<List<ComponentValue>> words) {
        int n = words.size();
        if (n == 0 || n > 4) return null;
        ParsedValue[] p = new ParsedValue[n];
        for (int i = 0; i < n; i++) p[i] = ShorthandWords.value(words.get(i));
        return switch (n) {
            case 1 -> new ParsedValue[]{p[0], p[0], p[0], p[0]};
            case 2 -> new ParsedValue[]{p[0], p[1], p[0], p[1]};
            case 3 -> new ParsedValue[]{p[0], p[1], p[2], p[1]};
            default -> p;
        };
    }

    /** {@code inset} は辺の名前そのもの（top / right / bottom / left）に配る。 */
    static Map<String, ParsedValue> inset(ParsedValue value) {
        ParsedValue[] edges = fourSides(ShorthandWords.words(value));
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (edges == null) return out;
        for (int i = 0; i < SIDES.length; i++) out.put(SIDES[i], edges[i]);
        return out;
    }

    /** {@code gap: <row-gap> <column-gap>}。値が 1 つなら両軸に同じ値。 */
    static Map<String, ParsedValue> gap(ParsedValue value) {
        return twoValues(value, "row-gap", "column-gap");
    }

    /** {@code <first> <second>?}: 1 値なら両方に同じ値。読めなければ空。 */
    static Map<String, ParsedValue> twoValues(ParsedValue value, String first, String second) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (words.isEmpty() || words.size() > 2) return out;
        out.put(first, ShorthandWords.value(words.getFirst()));
        out.put(second, ShorthandWords.value(words.getLast()));
        return out;
    }

    /**
     * {@code flex: none | [<grow> <shrink>? || <basis>]}（CSS Flexbox 1 §7.1.1）。grow と shrink は続けて書き、basis はその前後に置ける。
     * 単位の無い 0 は、前に flex の係数が 2 つ無ければ係数（{@code flex: 0 0 1} は無効）。語が係数か basis かは {@code flex-grow}・
     * {@code flex-basis} の文法で決める（{@code calc(1)} は係数、{@code fit-content(10px)}・{@code stretch} は basis。BX-325 ②）。
     */
    static Map<String, ParsedValue> flex(ParsedValue value) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        ParsedValue grow = null, shrink = null, basis = null;
        if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "none")) {
            grow = ZERO;
            shrink = ZERO;
            basis = AUTO;
        } else if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "initial")) { // 全域キーワードの経路を通らない展開
            grow = ZERO;
            shrink = ONE;
            basis = AUTO;
        } else if (words.size() == 1 && ShorthandWords.isIdent(words.getFirst(), "auto")) {
            grow = ONE;
            shrink = ONE;
            basis = AUTO;
        } else {
            if (words.isEmpty() || words.size() > 3) return Map.of();
            boolean previousWasGrow = false;
            for (List<ComponentValue> w : words) {
                boolean factor = ShorthandWords.fits("flex-grow", w);
                if (factor && grow == null) {
                    grow = ShorthandWords.value(w);
                    previousWasGrow = true;
                    continue;
                }
                if (factor && previousWasGrow && shrink == null) {
                    shrink = ShorthandWords.value(w);
                } else if (basis == null && ShorthandWords.fits("flex-basis", w) && (!factor || grow != null && shrink != null)) {
                    basis = ShorthandWords.value(w);
                } else {
                    return Map.of();
                }
                previousWasGrow = false;
            }
            // 単一の数値 (flex: 1) は 1 1 0%、単一の長さ (flex: 30px) は 1 1 30px
            if (grow == null) grow = ONE;
            if (shrink == null) shrink = ONE;
            if (basis == null) basis = ZERO_PERCENT;
        }
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("flex-grow", grow);
        out.put("flex-shrink", shrink);
        out.put("flex-basis", basis);
        return out;
    }

    /**
     * {@code border-radius: <横の半径>{1,4} [ / <縦の半径>{1,4} ]?} を角ごとのロングハンドへ。
     * 縦が横と同じ角は 1 値、違う角は横と縦の 2 値にする（CSS Backgrounds 3 §5.1）。
     *
     * 何が壊れていたか: 以前は展開せず、描画がショートハンドの文字列だけを読んでいたので、
     * 角ごとのロングハンドが効かなかった。
     */
    static Map<String, ParsedValue> borderRadius(ParsedValue value) {
        List<List<ComponentValue>> words = ShorthandWords.wordsWithSlash(value.values());
        int slash = -1;
        for (int i = 0; i < words.size(); i++) {
            if (!ShorthandWords.isDelim(words.get(i), '/')) continue;
            if (slash >= 0) return Map.of();
            slash = i;
        }
        List<List<ComponentValue>> horizontal = slash < 0 ? words : words.subList(0, slash);
        List<List<ComponentValue>> vertical = slash < 0 ? horizontal : words.subList(slash + 1, words.size());
        for (List<List<ComponentValue>> axis : List.of(horizontal, vertical)) {
            for (List<ComponentValue> w : axis) if (!isRadius(w)) return Map.of();
        }
        ParsedValue[] h = fourSides(horizontal);
        ParsedValue[] v = fourSides(vertical);
        if (h == null || v == null) return Map.of();
        String[] corners = {"top-left", "top-right", "bottom-right", "bottom-left"};
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        for (int i = 0; i < 4; i++) {
            out.put("border-" + corners[i] + "-radius", h[i].text().equals(v[i].text()) ? h[i] : ShorthandWords.join(List.of(h[i], v[i])));
        }
        return out;
    }

    /** 半径の語: 負でない数・寸法・割合か、数式の関数（文法の照合の前に展開器だけで呼ばれる経路の、最低限の確かめ）。 */
    private static boolean isRadius(List<ComponentValue> word) {
        if (word.size() != 1) return false;
        if (word.getFirst() instanceof CssSyntax.Function f) {
            String name = f.name().toLowerCase(Locale.ROOT);
            return name.equals("calc") || name.equals("min") || name.equals("max") || name.equals("clamp");
        }
        Token t = CssSyntax.tokenOf(word.getFirst());
        return t != null && (t.type() == Type.NUMBER || t.type() == Type.DIMENSION || t.type() == Type.PERCENTAGE) && !t.raw().startsWith("-");
    }

    /** {@code flex-flow: <'flex-direction'> || <'flex-wrap'>}。 */
    static Map<String, ParsedValue> flexFlow(ParsedValue value) {
        return anyOrder(value, "flex-direction", "flex-wrap");
    }

    static Map<String, ParsedValue> textWrap(ParsedValue value) {
        return anyOrder(value, "text-wrap-mode", "text-wrap-style");
    }

    /** {@code white-space}: 1 語で組を表す古い書き方か、空白の畳み方と折り返すかの順不同の組（CSS Text 4 §3）。 */
    static Map<String, ParsedValue> whiteSpace(ParsedValue value) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        if (words.size() == 1) {
            for (int i = 0; i < WHITE_SPACES.length; i += 3) {
                if (ShorthandWords.isIdent(words.getFirst(), WHITE_SPACES[i].text())) {
                    return Map.of("white-space-collapse", WHITE_SPACES[i + 1], "text-wrap-mode", WHITE_SPACES[i + 2]);
                }
            }
        }
        return anyOrder(value, "white-space-collapse", "text-wrap-mode");
    }

    /** {@code white-space} の古い語と、その畳み方・折り返すか。 */
    private static final ParsedValue[] WHITE_SPACES = Stream.of("normal", "collapse", "wrap", "pre", "preserve", "nowrap",
            "pre-wrap", "preserve", "wrap", "pre-line", "preserve-breaks", "wrap").map(ParsedValue::constant).toArray(ParsedValue[]::new);

    /**
     * {@code overflow} を {@code overflow-x} / {@code overflow-y} に展開する。
     * 読み手が短縮形と軸別で分かれていて、どちらを見るかで挙動が変わっていたため、
     * 軸別のロングハンドを常に用意しておく。
     */
    static Map<String, ParsedValue> overflow(ParsedValue value) {
        return twoValues(value, "overflow-x", "overflow-y");
    }

    /**
     * {@code border} は 4 辺のショートハンドに同じ値を配り（辺のショートハンドがさらに分ける）、{@code border-image} を初期値に戻す
     * （CSS Backgrounds 3 §4.4。BX-325 ②）。
     */
    static Map<String, ParsedValue> border(ParsedValue value) {
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (borderParts(value, "border-top").isEmpty()) return out;
        for (String side : SIDES) out.put("border-" + side, value);
        out.put("border-image", NONE);
        return out;
    }

    /** {@code border-<辺>: <width> || <style> || <color>}。 */
    static Map<String, ParsedValue> borderSide(String side, ParsedValue value) {
        return borderParts(value, "border-" + side);
    }

    static Map<String, ParsedValue> outline(ParsedValue value) {
        return borderParts(value, "outline");
    }

    static Map<String, ParsedValue> columnRule(ParsedValue value) {
        return borderParts(value, "column-rule");
    }

    /** {@code columns: <column-width> || <column-count>}。書かれなかった方は {@code auto}（{@code auto} はどちらにも入る）。 */
    static Map<String, ParsedValue> columns(ParsedValue value) {
        Map<String, ParsedValue> out = anyOrder(value, "column-width", "column-count");
        if (out.isEmpty()) return out;
        out.putIfAbsent("column-width", AUTO);
        out.putIfAbsent("column-count", AUTO);
        return out;
    }

    /**
     * 順不同（{@code ||}）の 1 語ずつの成分 {@code longhands} を、語ごとにロングハンドの文法で読み分ける（BX-325 ②。以前は成分ごとに
     * キーワードの集合を写して持っていた）。書かれなかった成分は表に入れない。読めなければ空。
     */
    static Map<String, ParsedValue> anyOrder(ParsedValue value, String... longhands) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        if (words.isEmpty() || words.size() > longhands.length) return Map.of();
        int[] max = new int[longhands.length];
        java.util.Arrays.fill(max, 1);
        int[][] at = ShorthandWords.assign(words, longhands, max);
        if (at == null) return Map.of();
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        for (int i = 0; i < longhands.length; i++) {
            if (at[i] != null) out.put(longhands[i], ShorthandWords.value(words, at[i][0], at[i][1]));
        }
        return out;
    }

    /** 幅・線種・色（{@code <line-width> || <line-style> || <color>}）を、{@code prefix-width} などの文法で順不同に読み分ける。 */
    private static Map<String, ParsedValue> borderParts(ParsedValue value, String prefix) {
        return anyOrder(value, prefix + "-width", prefix + "-style", prefix + "-color");
    }

    /**
     * {@code background: [<bg-layer>,]* <final-bg-layer>}（CSS Backgrounds 3 §3.10）。
     * 各ロングハンドはレイヤーごとの値をカンマで並べたリストになり、書かれなかった値は初期値に戻る。
     * 色は最後のレイヤーにだけ書ける。箱のキーワードが 1 つなら origin と clip の両方、2 つなら順に origin・clip。
     * 語がどの成分かは各ロングハンドの文法で決める（{@link LayerShorthands}。BX-325 ②）。
     */
    static Map<String, ParsedValue> background(ParsedValue value) {
        return LayerShorthands.BACKGROUND.expand(value);
    }

    /**
     * {@code mask: <mask-layer>#}（CSS Masking 1 §7.1）: 画像・位置 / 大きさ・繰り返し・箱 2 つ（2 つ目は {@code no-clip} も）・合成・
     * 読み方。箱の既定はどちらも {@code border-box}。
     */
    static Map<String, ParsedValue> mask(ParsedValue value) {
        return LayerShorthands.MASK.expand(value);
    }

    /**
     * {@code border-image}: {@code <source> || <slice> [ / <width> | / <width>? / <outset> ]? || <repeat>}。語は順不同で、どの成分かは
     * ロングハンドの文法で決める（BX-325 ②）。省いた項目は初期値。
     */
    static Map<String, ParsedValue> borderImage(ParsedValue value) {
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("border-image-source", NONE);
        out.put("border-image-slice", HUNDRED_PERCENT);
        out.put("border-image-width", ONE);
        out.put("border-image-outset", ZERO);
        out.put("border-image-repeat", STRETCH);
        if (value.isEmpty()) return out;
        List<List<ComponentValue>> w = ShorthandWords.wordsWithSlash(value.values());
        boolean source = false, repeat = false, slice = false;
        int i = 0, n = w.size();
        while (i < n) {
            int end;
            if (!source && ShorthandWords.fitsWord("border-image-source", w, i)) {
                out.put("border-image-source", ShorthandWords.value(w.get(i++)));
                source = true;
            } else if (!repeat && (end = longest("border-image-repeat", w, i, 2)) > i) {
                out.put("border-image-repeat", ShorthandWords.value(w, i, end));
                repeat = true;
                i = end;
            } else if (!slice && (end = longest("border-image-slice", w, i, 5)) > i) {
                out.put("border-image-slice", ShorthandWords.value(w, i, end));
                slice = true;
                i = end;
                if (i < n && ShorthandWords.isDelim(w.get(i), '/')) {
                    i++;
                    int widthEnd = longest("border-image-width", w, i, 4);
                    if (widthEnd > i) out.put("border-image-width", ShorthandWords.value(w, i, widthEnd));
                    boolean hasWidth = widthEnd > i;
                    i = widthEnd;
                    if (i < n && ShorthandWords.isDelim(w.get(i), '/')) {
                        i++;
                        int outsetEnd = longest("border-image-outset", w, i, 4);
                        if (outsetEnd == i) return Map.of();
                        out.put("border-image-outset", ShorthandWords.value(w, i, outsetEnd));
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
    static Map<String, ParsedValue> textStroke(ParsedValue value) {
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("-webkit-text-stroke-width", ZERO);
        out.put("-webkit-text-stroke-color", CURRENT_COLOR);
        if (value.isEmpty()) return out;
        Map<String, ParsedValue> parts = anyOrder(value, "-webkit-text-stroke-width", "-webkit-text-stroke-color");
        if (parts.isEmpty()) return Map.of();
        out.putAll(parts);
        return out;
    }

    /**
     * {@code list-style: <position> || <image> || <type>}。{@code none} は型と画像のどちらにも合うので、書かれなかった方へ入れる
     * （CSS Lists 3 §3.4）。語がどの成分かはロングハンドの文法で決める（勾配は画像。BX-325 ②）。
     */
    static Map<String, ParsedValue> listStyle(ParsedValue value) {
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
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        for (int i = 0; i < slots.length; i++) if (at[i] != null) out.put(slots[i], ShorthandWords.value(rest, at[i][0], at[i][1]));
        if (nones > 0 && !out.containsKey("list-style-type")) {
            out.put("list-style-type", NONE);
            nones--;
        }
        if (nones > 0 && !out.containsKey("list-style-image")) {
            out.put("list-style-image", NONE);
            nones--;
        }
        if (nones > 0) return Map.of();
        out.putIfAbsent("list-style-type", DISC);
        out.putIfAbsent("list-style-position", OUTSIDE);
        out.putIfAbsent("list-style-image", NONE);
        return out;
    }

    /**
     * {@code font: [<style> || <variant> || <weight> || <stretch>]? <size>[/<line-height>]? <family>}（CSS Fonts 4 §2.8）。
     * 書かれなかったロングハンドは初期値に戻る。語がどの成分かはロングハンドの文法で決め（{@code font-size: math}）、{@code /} は最上位の
     * 区切りだけを見る（{@code calc(16px / 2)} の中は切らない。BX-325 ②）。システムフォントのキーワード（{@code caption} など）は解釈しない。
     */
    static Map<String, ParsedValue> font(ParsedValue value) {
        List<List<ComponentValue>> w = ShorthandWords.wordsWithSlash(value.values());
        ParsedValue style = NORMAL, variant = NORMAL, weight = NORMAL, stretch = NORMAL;
        boolean hasStyle = false, hasVariant = false, hasWeight = false, hasStretch = false;
        int i = 0, prefix = 0;
        for (; i < w.size() && prefix < 4; i++, prefix++) {
            List<ComponentValue> word = w.get(i);
            if (ShorthandWords.isIdent(word, "normal")) continue;
            if (!hasStyle && ShorthandWords.fits("font-style", word)) {
                style = ShorthandWords.value(word);
                hasStyle = true;
            } else if (!hasVariant && ShorthandWords.isIdent(word, "small-caps")) {
                variant = ShorthandWords.value(word);
                hasVariant = true;
            } else if (!hasWeight && ShorthandWords.fits("font-weight", word)) {
                weight = ShorthandWords.value(word);
                hasWeight = true;
            } else if (!hasStretch && FONT_WIDTH.matches(word)) {
                stretch = ShorthandWords.value(word);
                hasStretch = true;
            } else {
                break;
            }
        }
        if (i >= w.size() || !ShorthandWords.fitsWord("font-size", w, i)) return Map.of();
        ParsedValue size = ShorthandWords.value(w.get(i++));
        ParsedValue lineHeight = NORMAL;
        if (i < w.size() && ShorthandWords.isDelim(w.get(i), '/')) {
            if (++i >= w.size() || !ShorthandWords.fitsWord("line-height", w, i)) return Map.of();
            lineHeight = ShorthandWords.value(w.get(i++));
        }
        if (i >= w.size() || !ShorthandWords.fitsRun("font-family", w, i, w.size())) return Map.of(); // font-family は必須
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("font-style", style);
        out.put("font-variant", variant);
        out.put("font-weight", weight);
        out.put("font-stretch", stretch);
        out.put("font-variant-ligatures", NORMAL); // font は font-variant の下位と font-language-override を初期値へ戻す（CSS Fonts 4 §2.8）
        out.put("font-language-override", NORMAL);
        out.put("font-size", size);
        out.put("line-height", lineHeight);
        out.put("font-family", ShorthandWords.value(w, i, w.size()));
        return out;
    }

    /** {@code font} の中の幅の語（{@code <font-width-css3>}。宣言の表の名前つきの生成規則）。 */
    private static final ValueGrammar FONT_WIDTH = ValueGrammar.lazy("<font-width-css3>");

    /**
     * {@code container: <name>+ [ / <type> ]?}。名前は空白区切りの識別子（{@code none} は名前なし）、
     * 種類は {@code normal} / {@code size} / {@code inline-size}。種類を省けば {@code normal}。
     */
    static Map<String, ParsedValue> container(ParsedValue value) {
        List<ComponentValue> values = value.values();
        int slash = -1;
        for (int i = 0; i < values.size(); i++) {
            Token t = CssSyntax.tokenOf(values.get(i));
            if (t != null && t.isDelim('/')) {
                if (slash >= 0) return Map.of();
                slash = i;
            }
        }
        List<ComponentValue> names = CssSyntax.trim(slash < 0 ? values : values.subList(0, slash));
        List<ComponentValue> type = slash < 0 ? List.of() : CssSyntax.trim(values.subList(slash + 1, values.size()));
        if (names.isEmpty() || (slash >= 0 && type.size() != 1)) return Map.of();

        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("container-name", ParsedValue.of(names));
        out.put("container-type", slash < 0 ? NORMAL : ParsedValue.of(type));
        return out;
    }

    /** {@code position-try: <'position-try-order'>? <'position-try-fallbacks'>}。 */
    static Map<String, ParsedValue> positionTry(ParsedValue value) {
        List<ComponentValue> values = value.values();
        if (values.isEmpty()) return Map.of();
        ParsedValue order = NORMAL;
        int start = 0;
        if (ShorthandWords.fits("position-try-order", List.of(values.getFirst()))) {
            Token first = CssSyntax.tokenOf(values.getFirst());
            order = new ParsedValue(first.value().toLowerCase(Locale.ROOT), List.of(values.getFirst()));
            start = 1;
        }
        List<ComponentValue> rest = CssSyntax.trim(values.subList(start, values.size()));
        if (rest.isEmpty()) return Map.of();
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("position-try-order", order);
        out.put("position-try-fallbacks", ParsedValue.of(rest));
        return out;
    }

    /**
     * {@code contain-intrinsic-size: [none | <length> | auto [none | <length>]]{1,2}}。
     * 1 個なら幅・高さの両方、2 個なら幅・高さの順。{@code %} は無効。
     */
    static Map<String, ParsedValue> containIntrinsicSize(ParsedValue value) {
        List<List<ComponentValue>> words = ShorthandWords.words(value);
        if (words.isEmpty()) return Map.of();
        List<ParsedValue> items = new ArrayList<>(2);
        for (int i = 0; i < words.size(); i++) {
            if (ShorthandWords.isIdent(words.get(i), "auto")) {
                if (i + 1 >= words.size() || !isContainIntrinsicLength(words.get(i + 1))) return Map.of();
                items.add(ShorthandWords.value(words, i, i + 2));
                i++;
            } else {
                if (!isContainIntrinsicLength(words.get(i))) return Map.of();
                items.add(ShorthandWords.value(words.get(i)));
            }
            if (items.size() > 2) return Map.of();
        }
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        out.put("contain-intrinsic-width", items.getFirst());
        out.put("contain-intrinsic-height", items.getLast());
        return out;
    }

    /** {@code none}・負でない寸法・単位の無い 0・数式の関数（割合は無効）。 */
    private static boolean isContainIntrinsicLength(List<ComponentValue> word) {
        if (word.isEmpty() || CssSyntax.serialize(word).indexOf('%') >= 0) return false;
        if (ShorthandWords.isIdent(word, "none")) return true;
        if (word.getFirst() instanceof CssSyntax.Function f) {
            String fn = f.name().toLowerCase(Locale.ROOT);
            return "calc".equals(fn) || "min".equals(fn) || "max".equals(fn) || "clamp".equals(fn);
        }
        Token t = CssSyntax.tokenOf(word.getFirst());
        if (t == null) return false;
        if (t.type() == Type.DIMENSION) return t.number() >= 0f;
        if (t.type() == Type.NUMBER) return t.number() == 0f;
        return false;
    }

    // ---- grid-template / grid（CSS Grid 1 §7.4 / §7.8）

    /**
     * {@code grid-template}: {@code <rows> / <columns>}、または行ごとに領域名の文字列を書く形
     * （{@code "a b" 40px "c d" / 1fr 2fr}）。書かれなかった方は {@code none}。読めなければ空。
     */
    static Map<String, ParsedValue> gridTemplate(ParsedValue value) {
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        List<ComponentValue> v = value.values();
        if (v.isEmpty()) return out;
        if (v.size() == 1 && CssSyntax.tokenOf(v.getFirst()) instanceof Token t && t.isIdent("none")) {
            out.put("grid-template-rows", NONE);
            out.put("grid-template-columns", NONE);
            out.put("grid-template-areas", NONE);
            return out;
        }
        int slash = slashAt(v);
        List<ComponentValue> left = CssSyntax.trim(slash < 0 ? v : v.subList(0, slash));
        ParsedValue right = slash < 0 ? NONE : ParsedValue.of(v.subList(slash + 1, v.size()));
        if (left.isEmpty() || right.isEmpty()) return out;

        boolean hasAreas = false;
        for (ComponentValue c : left) hasAreas |= CssSyntax.isToken(c, Type.STRING);
        if (!hasAreas) {
            out.put("grid-template-rows", ParsedValue.of(left));
            out.put("grid-template-columns", right);
            out.put("grid-template-areas", NONE);
            return out;
        }
        // 行ごとに [名前]? "領域" サイズ? [名前]?（サイズが無ければ auto）
        List<ParsedValue> parts = new ArrayList<>();
        List<ParsedValue> areas = new ArrayList<>();
        int sizeSlot = -1;
        for (List<ComponentValue> word : CssSyntax.splitOnWhitespace(left)) {
            ComponentValue first = word.getFirst();
            if (first instanceof Block b && b.open() == Type.LEFT_BRACKET) {
                // 続いた名前の並び（行の後ろの名前と次の行の前の名前）は 1 つの <line-names> に合わせる（CSS Grid 1 §7.4）
                int last = parts.size() - 1;
                if (last >= 0 && parts.get(last).values().getFirst() instanceof Block prev && prev.open() == Type.LEFT_BRACKET) {
                    parts.set(last, mergeLineNames(parts.get(last), prev, word));
                } else {
                    parts.add(ShorthandWords.value(word));
                }
                sizeSlot = -1; // 大きさは領域の文字列の直後だけ
            } else if (CssSyntax.isToken(first, Type.STRING)) {
                areas.add(ShorthandWords.value(word));
                sizeSlot = parts.size();
                parts.add(AUTO);
            } else if (sizeSlot >= 0) {
                parts.set(sizeSlot, ShorthandWords.value(word));
                sizeSlot = -1;
            } else {
                return Map.of();
            }
        }
        if (areas.isEmpty()) return Map.of();
        out.put("grid-template-rows", ShorthandWords.join(parts));
        out.put("grid-template-columns", right);
        out.put("grid-template-areas", ShorthandWords.join(areas));
        return out;
    }

    /** 名前の並び {@code [a]} と続く {@code [b]} を 1 つの {@code [a b]} に。 */
    private static ParsedValue mergeLineNames(ParsedValue prior, Block prev, List<ComponentValue> word) {
        String a = prior.text().substring(1, prior.text().length() - 1).trim();
        String w = CssSyntax.serialize(word);
        String b = w.substring(1, w.length() - 1).trim();
        List<ComponentValue> body = new ArrayList<>(prev.body());
        for (ComponentValue c : word) if (c instanceof Block nb) body.addAll(nb.body());
        Block merged = new Block(Type.LEFT_BRACKET, body, prev.start(), prev.end());
        return new ParsedValue("[" + (a + " " + b).trim() + "]", List.of(merged));
    }

    /**
     * {@code grid}: {@code grid-template} の形、{@code <rows> / auto-flow [dense] <auto-columns>?}、
     * {@code auto-flow [dense] <auto-rows>? / <columns>}。書かれなかったロングハンドは初期値に戻る。
     */
    static Map<String, ParsedValue> grid(ParsedValue value) {
        List<ComponentValue> v = value.values();
        Map<String, ParsedValue> out = new LinkedHashMap<>();
        if (v.isEmpty()) return out;
        int slash = slashAt(v);
        if (slash >= 0 && (hasIdent(v.subList(0, slash), "auto-flow") || hasIdent(v.subList(slash + 1, v.size()), "auto-flow"))) {
            List<ComponentValue> left = CssSyntax.trim(v.subList(0, slash)), right = CssSyntax.trim(v.subList(slash + 1, v.size()));
            boolean rowFlow = hasIdent(left, "auto-flow");
            List<ComponentValue> flowSide = rowFlow ? left : right, templateSide = rowFlow ? right : left;
            if (templateSide.isEmpty() || hasIdent(templateSide, "auto-flow")) return Map.of();
            boolean dense = false;
            List<List<ComponentValue>> autoSize = new ArrayList<>();
            for (List<ComponentValue> word : CssSyntax.splitOnWhitespace(flowSide)) {
                if (ShorthandWords.isIdent(word, "auto-flow")) continue;
                if (ShorthandWords.isIdent(word, "dense")) dense = true;
                else autoSize.add(word);
            }
            ParsedValue autoTracks = autoSize.isEmpty() ? AUTO : ShorthandWords.value(autoSize, 0, autoSize.size());
            ParsedValue template = ParsedValue.of(templateSide);
            out.put("grid-template-areas", NONE);
            if (rowFlow) {
                out.put("grid-template-rows", NONE);
                out.put("grid-template-columns", template);
                out.put("grid-auto-rows", autoTracks);
                out.put("grid-auto-columns", AUTO);
                out.put("grid-auto-flow", dense ? ROW_DENSE : ROW);
            } else {
                out.put("grid-template-rows", template);
                out.put("grid-template-columns", NONE);
                out.put("grid-auto-rows", AUTO);
                out.put("grid-auto-columns", autoTracks);
                out.put("grid-auto-flow", dense ? COLUMN_DENSE : COLUMN);
            }
            return out;
        }
        Map<String, ParsedValue> template = gridTemplate(value);
        if (template.isEmpty()) return out;
        out.putAll(template);
        out.put("grid-auto-rows", AUTO);
        out.put("grid-auto-columns", AUTO);
        out.put("grid-auto-flow", ROW);
        return out;
    }

    /** 最上位（関数・括弧の外）の最初の {@code /} の位置。無ければ -1。 */
    private static int slashAt(List<ComponentValue> values) {
        for (int i = 0; i < values.size(); i++) {
            if (CssSyntax.tokenOf(values.get(i)) instanceof Token t && t.isDelim('/')) return i;
        }
        return -1;
    }

    /** 最上位に識別子 {@code ident} があるか。 */
    private static boolean hasIdent(List<ComponentValue> values, String ident) {
        for (ComponentValue c : values) if (CssSyntax.tokenOf(c) instanceof Token t && t.isIdent(ident)) return true;
        return false;
    }
}
