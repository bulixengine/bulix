package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_grammar.MaskShorthand;
import io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * SVG の中の要素 1 つの値（提示属性・規則と {@code style} 属性の宣言・継承する値）と、その値を数にする口（BX-399B で {@link SvgRenderer} から
 * 分けた）。SVG の中の要素は文書のスタイルの算出を通らず、描き手がこの小さなカスケードで値を決める。{@code <use>} の中身は使った所から継ぐので、
 * 値は木の位置だけでは決まらず、描くときに解く。
 *
 * <p>根の継ぐ値・単位の基準・カスタムプロパティは、文書から受け取った値（{@link SvgContext}）を使う。割合の基準（ビューポートか箱）だけは使う所が
 * 渡す。</p>
 */
final class SvgStyle {
    /** 字の大きさの初期値（px）。 */
    static final double INITIAL_FONT_SIZE = 16;

    /** 継承する値（字の大きさと太さは数で持つ。{@link #fontSize}・{@link #fontWeight}）。 */
    private static final Set<String> INHERITED = Set.of("fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
            "stroke-opacity", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-dasharray",
            "stroke-dashoffset", "color", "font-family", "font-style", "text-anchor",
            "visibility", "clip-rule", "image-orientation");
    static final Set<String> PRESENTATION = Set.of("fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
            "stroke-opacity", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-dasharray",
            "stroke-dashoffset", "color", "font-size", "font-family", "font-weight", "font-style", "text-anchor",
            "visibility", "clip-rule", "opacity", "display", "stop-color", "stop-opacity", "clip-path", "mask", "mask-image",
            "mask-type", "transform", "transform-origin");
    /**
     * CSS だけの宣言（提示属性を持たない。規則と {@code style} 属性から読む）。{@code rotate} は {@code <text>} の属性と同じ名前なので、属性を
     * 変換として読まない。
     */
    static final Set<String> CSS_ONLY = Set.of("transform-box", "translate", "rotate", "scale", "mask-position", "mask-size", "mask-repeat",
            "mask-origin", "mask-clip", "mask-mode", "mask-composite", "image-orientation", "background", "background-color");
    /** 変換の属性は SVG の字句で別に読む（{@link SvgTransforms}。CSS の値が読めなければ属性へ戻る）。 */
    private static final Set<String> TRANSFORM_ATTRIBUTES = Set.of("transform", "transform-origin");
    /** 文書のスタイルの算出が根の要素について解いた値（{@link Tree#top}。宣言からもう 1 度解かない）。 */
    private static final Set<String> COMPUTED = Set.of("font-size", "font-weight", "font-family", "font-style");

    /**
     * 木の全ての要素が共有する入力: 文書から受け取る値、要素ごとの宣言（{@link SvgCascade}）、{@code context} がその算出値である要素
     * （文書の中の {@code <svg>}・{@code <clipPath>}・{@code <mask>}。画像としての SVG は null で、根も宣言から解く）。
     */
    private record Tree(SvgContext context, Map<HtmlNode, Map<String, String>> declared, @Nullable HtmlNode top) {}

    private final Tree tree;
    private final Map<String, String> own = new HashMap<>();
    private final Map<String, String> inherited = new HashMap<>();
    /** 効いているカスタムプロパティのうち、SVG の中で宣言したものの算出値。宣言しない要素は親と同じ表。 */
    private Map<String, String> custom = Map.of();
    private double fontSize;
    private int fontWeight;
    private UnitBasis units;

    private SvgStyle(Tree tree) {
        this.tree = tree;
    }

    /** 木の根が継ぐ値: 文書から受け取る字と、文字色 {@code currentColor}（非乗算 ARGB）・既定の塗りと線。 */
    static SvgStyle root(SvgContext context, Map<HtmlNode, Map<String, String>> declared, @Nullable HtmlNode top, int currentColor) {
        return root(new Tree(context, declared, top), currentColor);
    }

    /** この木の根が継ぐ値の、文字色だけが {@code currentColor} のもの（参照される {@code <clipPath>}・{@code <mask>} の中身が継ぐ）。 */
    SvgStyle root(int currentColor) {
        return root(tree, currentColor);
    }

    private static SvgStyle root(Tree tree, int currentColor) {
        SvgStyle s = new SvgStyle(tree);
        s.own.put("color", ColorParser.format(currentColor));
        s.own.put("fill", "black");
        s.own.put("stroke", "none");
        for (String k : new String[]{"font-family", "font-style"}) {
            String v = tree.context.property(k);
            if (v != null) s.own.put(k, v);
        }
        s.fontSize = tree.context.fontSize();
        s.fontWeight = tree.context.fontWeight();
        return s;
    }

    /** 規則と {@code style} 属性から読む宣言か（提示属性・CSS だけの宣言・幾何のプロパティ・カスタムプロパティ）。 */
    static boolean declarable(String k) {
        return PRESENTATION.contains(k) || CSS_ONLY.contains(k) || SvgShapes.GEOMETRY.contains(k) || k.startsWith("--");
    }

    /** {@code mask} の短縮形の値 {@code mask}（根の {@code svg} の提示属性）だけを当てた宣言。null なら null。 */
    @Nullable SvgStyle masked(@Nullable String mask) {
        if (mask == null) return null;
        SvgStyle s = new SvgStyle(tree);
        s.declare("mask", mask);
        return s;
    }

    /** この値を継ぐ要素 {@code el}（木の子・{@code <use>} の参照先）の値。 */
    SvgStyle child(HtmlNode el) {
        SvgStyle s = new SvgStyle(tree);
        for (String k : INHERITED) {
            String v = get(k);
            if (v != null) s.inherited.put(k, v);
        }
        boolean top = el == tree.top;
        Map<String, String> declared = tree.declared.getOrDefault(el, Map.of());
        s.custom = top ? custom : customOf(declared);
        String mask = el.getAttribute("mask"); // 短縮形はロングハンドより先（提示属性の間の順は無い）
        if (mask != null) s.declare("mask", mask.trim());
        for (String k : PRESENTATION) {
            if (k.equals("mask")) continue;
            String v = TRANSFORM_ATTRIBUTES.contains(k) ? null : el.getAttribute(k); // 変換の属性は SVG の字句（SvgTransforms）
            if (v != null) s.declare(k, v.trim());
        }
        for (Map.Entry<String, String> e : declared.entrySet()) {
            if (e.getKey().startsWith("--")) continue;
            if (top && COMPUTED.contains(e.getKey())) s.own.remove(e.getKey()); // 宣言は属性に勝ち、値は文書が解いた算出値（継ぐ値）
            else s.declare(e.getKey(), e.getValue());
        }
        // currentColor は color の確定後に引く（color 自体が currentColor / inherit のときは親のまま）
        String color = s.own.get("color");
        if (color != null && (color.equalsIgnoreCase("currentcolor") || color.equalsIgnoreCase("inherit"))) s.own.remove("color");
        // 字の大きさと太さは、親の値を基準に 1 度だけ数にする（子は数を継ぐ。em・bolder を子が掛け直さない）
        String size = s.own.remove("font-size"), weight = s.own.remove("font-weight");
        s.fontSize = size == null || size.equalsIgnoreCase("inherit") ? fontSize : SvgUnits.fontSize(size, units());
        s.fontWeight = weight == null || weight.equalsIgnoreCase("inherit") ? fontWeight : SvgUnits.fontWeight(weight, fontWeight);
        for (Map.Entry<String, String> e : s.own.entrySet()) {
            if (!e.getValue().equalsIgnoreCase("inherit")) continue;
            String v = get(e.getKey());
            if (v != null) e.setValue(v);
        }
        return s;
    }

    /** 宣言 {@code declared} のカスタムプロパティを、親（この値）の表に重ねた表。宣言が無ければ親の表。 */
    private Map<String, String> customOf(Map<String, String> declared) {
        Map<String, String> out = null;
        for (String name : declared.keySet()) {
            if (!name.startsWith("--")) continue;
            if (out == null) out = new HashMap<>(custom);
            out.put(name, tree.context.customProperty(name, n -> declared.containsKey(n) ? declared.get(n) : custom.get(n)));
        }
        return out == null ? custom : out;
    }

    /**
     * 宣言を 1 つ当てる（後から当てたものが勝つ）。{@code var()} が解けない宣言は算出時に無効で、宣言が無いのと同じ（CSS Variables 1 §3.1）。
     * {@code mask} の短縮形は文書の宣言と同じ展開器で 8 つのロングハンドに開き（{@link MaskShorthand}。書かなかった項目は初期値に戻る）、
     * 読めなければ当てない（BX-323B ②）。
     */
    private void declare(String k, String declared) {
        String v = tree.context.substitute(declared, custom::get);
        if (k.equals("mask")) own.putAll(MaskShorthand.longhands(v == null ? "none" : v));
        else if (v == null) own.remove(k);
        else own.put(k, v);
    }

    /** 要素の宣言の値（継承を含まない）。無ければ null。 */
    @Nullable String local(String k) {
        return own.get(k);
    }

    /** 要素の宣言の値、無ければ継承した値。 */
    @Nullable String get(String k) {
        String v = own.get(k);
        return v != null ? v : inherited.get(k);
    }

    /** 幾何のプロパティ {@code name}（{@link SvgShapes#GEOMETRY}）の値: CSS の宣言があればそれ、無ければ要素 {@code el} の属性。 */
    @Nullable String geometry(HtmlNode el, String name) {
        String v = own.get(name);
        return v != null ? v : tree.context.substitute(el.getAttribute(name), custom::get);
    }

    /** 字の大きさ（px）。 */
    double fontSize() {
        return fontSize;
    }

    /** 字の太さ（1〜1000）。 */
    int fontWeight() {
        return fontWeight;
    }

    /** 斜体の字か。 */
    boolean italic() {
        String v = get("font-style");
        return v != null && (v.startsWith("italic") || v.startsWith("oblique"));
    }

    /** 要素の値の中の単位の基準。 */
    private UnitBasis units() {
        if (units == null) units = tree.context.units(fontSize, fontWeight, italic(), get("font-family"));
        return units;
    }

    /** 宣言の値 {@code value} の中の長さの単位を px にした字句（null は null）。 */
    @Nullable String computed(@Nullable String value) {
        return SvgUnits.computed(value, this::units);
    }

    /**
     * 属性か宣言の長さ {@code value}（単位の無い数は px、割合は {@code ref} に対して。{@code calc()}・{@code var()} も読む）の px。無い・読めない
     * なら {@code def}。
     */
    double length(@Nullable String value, double def, double ref) {
        return SvgUnits.length(tree.context.substitute(value, custom::get), def, ref, this::units);
    }
}
