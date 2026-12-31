package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 固有の形で直列化するショートハンドの算出値（BX-325 ③。{@link ComputedShorthands} の部品）。層の並び（{@code background}・{@code mask}）・
 * {@code border}・{@code border-image}・{@code font}・{@code grid-template}・{@code grid}・{@code container}。どれも CSSOM の最も短い
 * 直列化（初期値の成分を省く）で、ショートハンドで書けない組み合わせは空の文字列。
 */
public final class ComputedShorthandForms {
    private ComputedShorthandForms() {}

    /** ロングハンド {@code name} の値 {@code v} が初期値か（字句の初期値と、{@code 0} の長さの {@code 0px}）。 */
    static boolean isInitial(String name, String v) {
        String initial = PropertyRegistry.get(name).initial();
        if (initial == null) return false;
        return initial.equalsIgnoreCase(v) || initial.equals("0") && v.equals("0px");
    }

    // ---- 層の並び ----

    /** 層の並びのショートハンドの値（層ごとに初期値の成分を省き、色は最後の層の先頭）。 */
    static String layers(LayerShorthands spec, UnaryOperator<String> longhand) {
        List<String> images = layerValues(longhand.apply(spec.image()));
        List<String> positions = layerValues(longhand.apply(spec.position())), sizes = layerValues(longhand.apply(spec.size()));
        List<String> repeats = layerValues(longhand.apply(spec.repeat())), origins = layerValues(longhand.apply(spec.origin()));
        List<String> clips = layerValues(longhand.apply(spec.clip()));
        List<String> attachments = spec.attachment() != null ? layerValues(longhand.apply(spec.attachment())) : null;
        List<String> composites = spec.composite() != null ? layerValues(longhand.apply(spec.composite())) : null;
        List<String> modes = spec.mode() != null ? layerValues(longhand.apply(spec.mode())) : null;
        String color = spec.color() != null ? longhand.apply(spec.color()) : null;
        if (images.isEmpty() || positions.isEmpty() || sizes.isEmpty() || repeats.isEmpty() || origins.isEmpty() || clips.isEmpty()
                || attachments != null && attachments.isEmpty() || composites != null && composites.isEmpty()
                || modes != null && modes.isEmpty() || color != null && color.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < images.size(); i++) {
            List<String> parts = new ArrayList<>();
            if (i == images.size() - 1 && color != null && !color.equals("rgba(0, 0, 0, 0)") && !isInitial(spec.color(), color)) {
                parts.add(color);
            }
            String image = images.get(i);
            if (!image.equalsIgnoreCase("none")) parts.add(image);
            String position = at(positions, i), size = at(sizes, i);
            if (!isInitial(spec.size(), size)) parts.add(position + " / " + size);
            else if (!isInitial(spec.position(), position)) parts.add(position);
            add(parts, spec.repeat(), at(repeats, i));
            if (attachments != null) add(parts, spec.attachment(), at(attachments, i));
            boxes(parts, spec, at(origins, i), at(clips, i));
            if (composites != null) add(parts, spec.composite(), at(composites, i));
            if (modes != null) add(parts, spec.mode(), at(modes, i));
            if (i > 0) out.append(", ");
            out.append(parts.isEmpty() ? "none" : String.join(" ", parts));
        }
        return out.toString();
    }

    /** 箱の対: 両方が初期値なら省き、同じなら 1 つ、origin が初期値で clip が clip だけの語（{@code no-clip}・{@code text}）なら clip だけ。 */
    private static void boxes(List<String> parts, LayerShorthands spec, String origin, String clip) {
        boolean originInitial = isInitial(spec.origin(), origin);
        if (originInitial && isInitial(spec.clip(), clip)) return;
        if (origin.equalsIgnoreCase(clip)) {
            parts.add(origin);
        } else if (originInitial && !PropertyRegistry.get(spec.origin()).grammar().matches(clip)) {
            parts.add(clip);
        } else {
            parts.add(origin);
            parts.add(clip);
        }
    }

    private static void add(List<String> parts, String name, String v) {
        if (!isInitial(name, v)) parts.add(v);
    }

    /** 層の数より短い並びは繰り返す（CSS Backgrounds 3 §3.1）。 */
    private static String at(List<String> values, int i) {
        return values.get(i % values.size());
    }

    /** カンマで区切った層の値（関数の中のカンマでは切らない）。 */
    static List<String> layerValues(String v) {
        List<String> out = new ArrayList<>();
        if (v.isEmpty()) return out;
        for (List<ComponentValue> layer : CssSyntax.split(CssSyntax.parseComponentValues(v), CssSyntax.Type.COMMA)) {
            out.add(CssSyntax.serialize(CssSyntax.trim(layer)));
        }
        return out;
    }

    // ---- 枠線 ----

    /** {@code border}: 4 辺が同じで {@code border-image} が初期値のときだけ辺の値（CSS Backgrounds 3 §4.4）。 */
    static String border(UnaryOperator<String> longhand) {
        String top = ComputedShorthands.value("border-top", longhand);
        if (top == null || top.isEmpty()) return "";
        for (String side : List.of("border-right", "border-bottom", "border-left")) {
            if (!top.equals(ComputedShorthands.value(side, longhand))) return "";
        }
        return "none".equals(borderImage(longhand)) ? top : "";
    }

    /** {@code border-image}: 画像・切り分け（{@code / 幅 / はみ出し}）・繰り返しの、初期値でない成分（全部が初期値なら {@code none}）。 */
    static String borderImage(UnaryOperator<String> longhand) {
        String source = longhand.apply("border-image-source"), slice = longhand.apply("border-image-slice");
        String width = longhand.apply("border-image-width"), outset = longhand.apply("border-image-outset");
        String repeat = longhand.apply("border-image-repeat");
        if (source.isEmpty() || slice.isEmpty() || width.isEmpty() || outset.isEmpty() || repeat.isEmpty()) return "";
        List<String> parts = new ArrayList<>();
        if (!isInitial("border-image-source", source)) parts.add(source);
        boolean widthSet = !isInitial("border-image-width", width), outsetSet = !isInitial("border-image-outset", outset);
        if (widthSet || outsetSet || !isInitial("border-image-slice", slice)) {
            StringBuilder s = new StringBuilder(slice);
            if (widthSet || outsetSet) s.append(" / ").append(widthSet ? width : "");
            if (outsetSet) s.append(widthSet ? " / " : "/ ").append(outset);
            parts.add(s.toString());
        }
        add(parts, "border-image-repeat", repeat);
        return parts.isEmpty() ? "none" : String.join(" ", parts);
    }

    // ---- 書体・空白・グリッド・コンテナ ----

    /** {@code white-space}: 組を表す 1 語があればその語（{@code preserve nowrap} は {@code pre}。CSS Text 4 §3）。 */
    static String whiteSpace(UnaryOperator<String> longhand) {
        String collapse = longhand.apply("white-space-collapse"), mode = longhand.apply("text-wrap-mode");
        if (collapse.isEmpty() || mode.isEmpty()) return "";
        boolean wrap = !mode.equalsIgnoreCase("nowrap");
        return switch (collapse) {
            case "collapse" -> wrap ? "normal" : "nowrap";
            case "preserve" -> wrap ? "pre-wrap" : "pre";
            case "preserve-breaks" -> wrap ? "pre-line" : "preserve-breaks nowrap";
            default -> wrap ? collapse : collapse + " " + mode;
        };
    }

    /** {@code font}: 形・小文字の大文字・太さ・大きさ {@code / 行の高さ}・書体名（{@code font-variant} が {@code small-caps} 以外なら書けない）。 */
    public static String font(UnaryOperator<String> longhand) {
        String style = longhand.apply("font-style"), variant = longhand.apply("font-variant"), weight = longhand.apply("font-weight");
        String size = longhand.apply("font-size"), lineHeight = longhand.apply("line-height"), family = longhand.apply("font-family");
        if (style.isEmpty() || variant.isEmpty() || weight.isEmpty() || size.isEmpty() || lineHeight.isEmpty() || family.isEmpty()) return "";
        if (!variant.equalsIgnoreCase("normal") && !variant.equalsIgnoreCase("small-caps")) return "";
        StringBuilder out = new StringBuilder();
        if (!style.equalsIgnoreCase("normal")) out.append(style).append(' ');
        if (!variant.equalsIgnoreCase("normal")) out.append(variant).append(' ');
        if (!weight.equals("400") && !weight.equalsIgnoreCase("normal")) out.append(weight).append(' ');
        out.append(size);
        if (!lineHeight.equalsIgnoreCase("normal")) out.append(" / ").append(lineHeight);
        return out.append(' ').append(family).toString();
    }

    /** {@code grid-template}: 領域が無ければ {@code 行 / 列}（両方 {@code none} なら {@code none}）。領域のある形は書かない（空）。 */
    static String gridTemplate(UnaryOperator<String> longhand) {
        String rows = longhand.apply("grid-template-rows"), columns = longhand.apply("grid-template-columns");
        String areas = longhand.apply("grid-template-areas");
        if (rows.isEmpty() || columns.isEmpty() || !areas.equalsIgnoreCase("none")) return "";
        return rows.equalsIgnoreCase("none") && columns.equalsIgnoreCase("none") ? "none" : rows + " / " + columns;
    }

    /**
     * {@code grid}: 暗黙の格子が初期値なら {@code grid-template} の形。明示の行と暗黙の列（{@code 行 / auto-flow dense? 列の大きさ}）・
     * 暗黙の行と明示の列（{@code auto-flow dense? 行の大きさ / 列}）の形。それ以外は書けない（空）。
     */
    static String grid(UnaryOperator<String> longhand) {
        String autoRows = longhand.apply("grid-auto-rows"), autoColumns = longhand.apply("grid-auto-columns");
        String flow = longhand.apply("grid-auto-flow");
        String rows = longhand.apply("grid-template-rows"), columns = longhand.apply("grid-template-columns");
        String areas = longhand.apply("grid-template-areas");
        if (autoRows.isEmpty() || autoColumns.isEmpty() || flow.isEmpty() || rows.isEmpty() || columns.isEmpty() || areas.isEmpty()) return "";
        boolean column = flow.contains("column"), dense = flow.contains("dense");
        if (autoRows.equalsIgnoreCase("auto") && autoColumns.equalsIgnoreCase("auto") && !column && !dense) return gridTemplate(longhand);
        if (!areas.equalsIgnoreCase("none")) return "";
        String autoFlow = dense ? "auto-flow dense" : "auto-flow";
        if (column && columns.equalsIgnoreCase("none") && autoRows.equalsIgnoreCase("auto")) {
            return rows + " / " + autoFlow + (autoColumns.equalsIgnoreCase("auto") ? "" : " " + autoColumns);
        }
        if (!column && rows.equalsIgnoreCase("none") && autoColumns.equalsIgnoreCase("auto")) {
            return autoFlow + (autoRows.equalsIgnoreCase("auto") ? "" : " " + autoRows) + " / " + columns;
        }
        return "";
    }

    /** {@code container}: 名前と、種類が {@code normal} でなければ {@code / 種類}。 */
    static String container(UnaryOperator<String> longhand) {
        String name = longhand.apply("container-name"), type = longhand.apply("container-type");
        if (name.isEmpty() || type.isEmpty()) return "";
        return type.equalsIgnoreCase("normal") ? name : name + " / " + type;
    }
}
