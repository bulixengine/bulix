package io.github.bulixengine.cssgen;

import io.github.bulixengine.cssgen.PropertySpec.Api;
import io.github.bulixengine.cssgen.PropertySpec.Group;
import io.github.bulixengine.cssgen.PropertySpec.Invalidation;
import io.github.bulixengine.cssgen.PropertySpec.Storage;
import io.github.bulixengine.cssgen.PropertySpec.ValueType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.bulixengine.cssgen.PropertySpec.ValueType.*;

/**
 * CSS プロパティの知識の唯一の出所（BX-316。計画書 §1.3 決定 CQ）。プロパティを足すときに手で直すのはこの表だけで、ビルド
 * （{@code :core:generateCssSources}）が登録表 {@code PropertyTable}・名前の定数 {@code CssProperty}・添字の定数 {@code CssPropertyIndex}・
 * 型付きスタイル群（{@code InheritedStyle} ほか）・{@code StyleProperties}・{@code StyleDiff}・公開の型付き API（{@code api.ui.css} の
 * {@code Keyword} と {@code Css}）を生成する。
 *
 * <p>宣言する知識: 初期値・継承・値の型・補間できるか・無効化（レイアウト / 描画）・ショートハンドの展開・キーワードの列挙・
 * 算出値を持つ群・公開 API の群と関数の形・算出で長さとして解かないか・解析のときの受理。登録の順が添字の順になる。</p>
 *
 * <p>節（{@link #section}）は、その後に宣言するプロパティの公開 API の群とレイアウトの群の既定を決める。継承する値・描画だけの値の群は
 * 規則で決まる（{@link PropertySpec#group}）。</p>
 */
final class PropertySpecs {
    private PropertySpecs() {}

    private static final String[] SIDES = {"top", "right", "bottom", "left"};
    private static final String BORDER_TRIO = "Value<Length> width, BorderStyle style, Value<Color> color";
    private static final String BORDER_TRIO_VALUE = "CssValues.join(width, style, color)";
    /** 箱の寸法の文法（CSS Box Sizing 3・4。CSS Anchor Positioning 1 の anchor-size() を含む）。 */
    private static final String SIZE = "auto | <length-percentage [0,∞]> | <size-keyword> | <anchor-size-fn>";
    /** 枠線のショートハンドの文法（CSS Backgrounds 3 §3.6）。 */
    private static final String BORDER_LINE = "<line-width> || <line-style> || <color>";

    /**
     * 展開の順。値は {@code putIfAbsent} で入るので、先に展開したものが勝つ。{@code border} → {@code border-color} / {@code -width} /
     * {@code -style} → {@code border-<辺>} の順は、{@code border-color} の個別色が {@code border-top} の色より優先される挙動を保つため。
     * 展開器を持つショートハンドはすべてここに並べる（無いと宣言ごと捨てられる。{@code IdBasedComputeTest} が見る）。
     */
    static final List<String> EXPANSION_ORDER = List.of(
            "margin", "padding",
            "grid-row-gap", "grid-column-gap", "gap", "grid-gap", "grid", "grid-template",
            "flex", "flex-flow", "overflow", "inset",
            "place-content", "place-items", "place-self", "container", "position-try",
            "contain-intrinsic-size",
            "font", "list-style", "outline", "columns", "column-rule",
            "-webkit-appearance", "word-wrap", "white-space", "text-wrap",
            "-webkit-background-clip", // background ショートハンドの background-clip: border-box より先に（先に入ったものが勝つ）
            "background",
            "border", "border-color", "border-width", "border-style",
            "border-top", "border-right", "border-bottom", "border-left", "border-radius",
            "-webkit-border-image", "border-image", "-webkit-text-stroke",
            "mask", "-webkit-mask", "-webkit-mask-image", "-webkit-mask-position", "-webkit-mask-size", "-webkit-mask-repeat",
            "-webkit-mask-origin", "-webkit-mask-clip", "-webkit-mask-composite", "-webkit-mask-mode", "-webkit-clip-path", "-webkit-backdrop-filter", "-webkit-app-region",
            "transition", "animation",
            // 論理のショートハンドは論理のロングハンドへ分ける（物理へ写すのは算出の前。BX-318A）。border-inline は辺のショートハンドへ
            "margin-inline", "margin-block", "padding-inline", "padding-block", "inset-inline", "inset-block",
            "border-inline", "border-block",
            "border-inline-start", "border-inline-end", "border-block-start", "border-block-end",
            "border-inline-width", "border-inline-style", "border-inline-color",
            "border-block-width", "border-block-style", "border-block-color"
    );

    /** 論理の軸（{@code LogicalProperties} の定数の名前）。 */
    private static final List<String> AXES = List.of("inline", "block");
    private static final List<String> ENDS = List.of("start", "end");

    /** 宣言を組む間だけの表（呼ぶたびに新しく組む）。 */
    private final Map<String, PropertySpec> table = new LinkedHashMap<>();
    private String section = "";
    /** 論理プロパティの添字の範囲を宣言している（{@link #defineLogical} から後）。 */
    private boolean logicalRange;
    private Api api;
    private Group layoutGroup;

    /** 登録の順のすべての宣言（呼ぶたびに新しい宣言の列）。 */
    static List<PropertySpec> all() {
        PropertySpecs t = new PropertySpecs();
        t.define();
        return new ArrayList<>(t.table.values());
    }

    private void define() {
        section("表示と位置", Api.BOX, Group.BOX_GEOM);
        layout("display", "inline", KEYWORD).apiKeywords("Display", "none", "block", "inline", "inline-block", "flex",
                "inline-flex", "grid", "inline-grid", "flow-root", "contents", "list-item", "table", "inline-table", "table-row",
                "table-cell", "table-row-group", "table-header-group", "table-footer-group", "table-column", "table-column-group",
                "table-caption").typed("CssDisplay").syntax("[ <display-outside> || <display-inside> ] | <display-listitem> | <display-internal> | contents | none | inline-block | inline-table | inline-flex | inline-grid | inline-grid-lanes | -webkit-box | -webkit-inline-box");
        keyword("position", "Position", "STATIC");
        for (String side : SIDES) layout(side, "auto", LENGTH_PERCENTAGE).animatable().syntax("auto | <length-percentage> | <anchor-fn> | <anchor-size-fn>");
        shorthand("inset", "ShorthandExpanders::inset", "top", "right", "bottom", "left").apiSides("Value<Length>").syntax("<'top'>{1,4}");
        keyword("float", "CssKeywords.FloatSide", "NONE");
        keyword("clear", "CssKeywords.Clear", "NONE");
        paint("z-index", "auto", INTEGER).animatable().syntax("auto | <integer>");
        // visibility: collapse は表の行・列と flex の項目を畳むので、描画だけの値でもレイアウトの群に置く
        paintKeyword("visibility", "Visibility", "VISIBLE").inherited().readByLayout().api(Api.VISUAL);

        section("箱の寸法", Api.BOX, Group.BOX_GEOM);
        for (String p : List.of("width", "height")) layout(p, "auto", LENGTH_PERCENTAGE).animatable().syntax(SIZE);
        for (String p : List.of("min-width", "min-height")) layout(p, "auto", LENGTH_PERCENTAGE).animatable().syntax(SIZE);
        for (String p : List.of("max-width", "max-height")) layout(p, "none", LENGTH_PERCENTAGE).animatable().syntax("none | <length-percentage [0,∞]> | <size-keyword> | <anchor-size-fn>");
        keyword("box-sizing", "CssKeywords.BoxSizing", "CONTENT_BOX");
        layout("aspect-ratio", "auto", OTHER).animatable().typed("CssRatio").apiFn("double width, double height", "CssValues.ratio(width, height)").syntax("auto || <ratio>");
        for (String box : List.of("margin", "padding")) {
            for (String side : SIDES) {
                layout(box + "-" + side, "0", LENGTH_PERCENTAGE).animatable()
                        .syntax(box.equals("margin") ? "auto | <length-percentage> | <anchor-size-fn>" : "<length-percentage [0,∞]>");
            }
        }
        shorthand("margin", "v -> ShorthandExpanders.box(\"margin\", v)",
                "margin-top", "margin-right", "margin-bottom", "margin-left").apiSides("Value<Length>").syntax("<'margin-top'>{1,4}");
        shorthand("padding", "v -> ShorthandExpanders.box(\"padding\", v)",
                "padding-top", "padding-right", "padding-bottom", "padding-left").apiSides("Value<Length>").syntax("<'padding-top'>{1,4}");

        section("ボーダー", Api.BORDER, Group.BOX_GEOM);
        for (String side : SIDES) {
            layout("border-" + side + "-width", "medium", LENGTH).animatable().syntax("<line-width>");
            // border-style が none なら幅は 0 になるので、スタイルの変化も寸法に効く
            keyword("border-" + side + "-style", "BorderStyle", "NONE").apiKeywords("BorderStyle", alternatives(LINE_STYLE))
                    .syntax("<line-style>");
            paint("border-" + side + "-color", "currentcolor", COLOR).animatable().syntax("<color>");
            shorthand("border-" + side, "v -> ShorthandExpanders.borderSide(\"" + side + "\", v)",
                    "border-" + side + "-width", "border-" + side + "-style", "border-" + side + "-color")
                    .apiFn(BORDER_TRIO, BORDER_TRIO_VALUE).apiFn("None v", "v").syntax(BORDER_LINE);
        }
        shorthand("border-width", "v -> ShorthandExpanders.boxSuffixed(\"border\", \"width\", v)",
                "border-top-width", "border-right-width", "border-bottom-width", "border-left-width").apiSides("Value<Length>").syntax("<line-width>{1,4}");
        shorthand("border-style", "v -> ShorthandExpanders.boxSuffixed(\"border\", \"style\", v)",
                "border-top-style", "border-right-style", "border-bottom-style", "border-left-style").apiSides("BorderStyle").syntax("<line-style>{1,4}");
        paintShorthand("border-color", "v -> ShorthandExpanders.boxSuffixed(\"border\", \"color\", v)",
                "border-top-color", "border-right-color", "border-bottom-color", "border-left-color").apiSides("Value<Color>").syntax("<color>{1,4}");
        // 9 分割の枠画像（9-slice）。見た目は描画の前に 9 枚の画像の項目にする
        paint("border-image-source", "none", OTHER).api(Api.BORDER).typed("css.property_values.image_and_gradient.ImageLayers").syntax("none | <image>");
        paint("border-image-slice", "100%", LIST).api(Api.BORDER).typed("css.property_values.image_and_gradient.BorderImageEdges").syntax("[ <number [0,∞]> | <percentage [0,∞]> ]{1,4} && fill?");
        paint("border-image-width", "1", LIST).api(Api.BORDER).typed("css.property_values.image_and_gradient.BorderImageEdges").syntax("[ <length-percentage [0,∞]> | <number [0,∞]> | auto ]{1,4}");
        paint("border-image-outset", "0", LIST).api(Api.BORDER).typed("css.property_values.image_and_gradient.BorderImageEdges").syntax("[ <length [0,∞]> | <number [0,∞]> ]{1,4}");
        paint("border-image-repeat", "stretch", LIST).api(Api.BORDER).typed("css.property_values.image_and_gradient.BorderImageRepeat").syntax("[ stretch | repeat | round | space ]{1,2}");
        for (String n : List.of("border-image", "-webkit-border-image")) {
            paintShorthand(n, "ShorthandExpanders::borderImage", "border-image-source", "border-image-slice",
                    "border-image-width", "border-image-outset", "border-image-repeat").api(Api.BORDER)
                    .syntax("<'border-image-source'> || <'border-image-slice'> [ / <'border-image-width'>"
                            + " | / <'border-image-width'>? / <'border-image-outset'> ]? || <'border-image-repeat'>");
        }
        // border はロングハンドではなく辺ごとのショートハンドへ展開し（辺のショートハンドがさらに展開する）、border-image を初期値に戻す
        // （CSS Backgrounds 3 §4.4。BX-325 ②）
        shorthand("border", "ShorthandExpanders::border",
                "border-top", "border-right", "border-bottom", "border-left", "border-width", "border-style", "border-color", "border-image")
                .apiFn(BORDER_TRIO, BORDER_TRIO_VALUE).apiFn("None v", "v").syntax(BORDER_LINE);
        for (String corner : List.of("top-left", "top-right", "bottom-right", "bottom-left")) {
            // 縦横 2 値を取れる（長さ 1 個では持てない）
            paint("border-" + corner + "-radius", "0", LENGTH_PERCENTAGE).animatable().typed("css.property_values.shape_and_corner.CornerRadius").syntax("<length-percentage [0,∞]>{1,2}");
        }
        paintShorthand("border-radius", "ShorthandExpanders::borderRadius", "border-top-left-radius", "border-top-right-radius",
                "border-bottom-right-radius", "border-bottom-left-radius").apiSides("Value<Length>").syntax("<border-radius-value>");
        paint("outline-color", "currentcolor", COLOR).animatable().colorKeyword("auto").syntax("auto | <color>");
        paintKeyword("outline-style", "BorderStyle", "NONE").apiKeywords("OutlineStyle", alternatives(OUTLINE_STYLE))
                .syntax(OUTLINE_STYLE);
        paint("outline-width", "medium", LENGTH).animatable().syntax("<line-width>");
        paint("outline-offset", "0", LENGTH).animatable().syntax("<length> | inset");
        paintShorthand("outline", "ShorthandExpanders::outline", "outline-width", "outline-style", "outline-color")
                .syntax("<'outline-width'> || <'outline-style'> || <'outline-color'>")
                .apiFn("Value<Length> width, OutlineStyle style, Value<Color> color", BORDER_TRIO_VALUE).apiFn("None v", "v");

        section("overflow", Api.BOX, Group.BOX_GEOM);
        keyword("overflow-x", "Overflow", "VISIBLE");
        keyword("overflow-y", "Overflow", "VISIBLE");
        shorthand("overflow", "ShorthandExpanders::overflow", "overflow-x", "overflow-y").syntax("<'overflow-x'>{1,2}")
                .apiFn("Overflow both", "both").apiFn("Overflow x, Overflow y", "CssValues.join(x, y)");
        keyword("scrollbar-width", "CssKeywords.ScrollbarWidth", "AUTO");

        section("flex", Api.FLEX_GRID, Group.FLEX_GRID);
        keyword("flex-direction", "CssKeywords.FlexDirection", "ROW").syntax("row | row-reverse | column | column-reverse");
        keyword("flex-wrap", "CssKeywords.FlexWrap", "NOWRAP").syntax("nowrap | wrap | wrap-reverse | balance"); // balance は Flexbox 2 の草案
        shorthand("flex-flow", "ShorthandExpanders::flexFlow", "flex-direction", "flex-wrap")
                .syntax("<'flex-direction'> || <'flex-wrap'>")
                .apiFn("FlexDirection direction, FlexWrap wrap", "CssValues.join(direction, wrap)");
        layout("flex-grow", "0", NUMBER).animatable().syntax("<number [0,∞]>");
        layout("flex-shrink", "1", NUMBER).animatable().syntax("<number [0,∞]>");
        layout("flex-basis", "auto", LENGTH_PERCENTAGE).animatable().syntax("auto | content | <length-percentage [0,∞]> | <size-keyword> | stretch( <length-percentage [0,∞]> )");
        shorthand("flex", "ShorthandExpanders::flex", "flex-grow", "flex-shrink", "flex-basis")
                .apiFn("double grow", "CssValues.num(grow)")
                .apiFn("double grow, double shrink, Value<Length> basis",
                        "CssValues.join(CssValues.num(grow), CssValues.num(shrink), basis)")
                .apiFn("None v", "v").syntax("none | [ <'flex-grow'> <'flex-shrink'>? || <'flex-basis'> ]");
        layout("order", "0", INTEGER).animatable().syntax("<integer>");

        section("揃え（box alignment）", Api.FLEX_GRID, Group.FLEX_GRID);
        keyword("justify-content", "CssKeywords.Alignment", "NORMAL")
                .apiKeywords("JustifyContent", alternatives("normal | " + CONTENT_DISTRIBUTION + " | " + CONTENT_POSITION + " | left | right"))
                .syntax("normal | <content-distribution> | <overflow-position>? [ <content-position> | left | right ]");
        keyword("align-content", "CssKeywords.Alignment", "NORMAL")
                .apiKeywords("AlignContent", alternatives("normal | " + BASELINE_POSITION + " | " + CONTENT_DISTRIBUTION + " | " + CONTENT_POSITION))
                .syntax("normal | <baseline-position> | <content-distribution> | <overflow-position>? <content-position>");
        keyword("justify-items", "CssKeywords.Alignment", "LEGACY")
                .apiKeywords("JustifyItems", alternatives("stretch | " + BASELINE_POSITION + " | normal | " + SELF_POSITION + " | left | right | legacy | legacy left | legacy right | legacy center"))
                .syntax("stretch | <baseline-position> | <overflow-position>? [ normal | <self-position> | left | right ] | legacy | legacy && [ left | right | center ] | anchor-center");
        keyword("align-items", "CssKeywords.Alignment", "NORMAL")
                .apiKeywords("AlignItems", alternatives("stretch | " + BASELINE_POSITION + " | normal | " + SELF_POSITION))
                .syntax("stretch | <baseline-position> | <overflow-position>? [ normal | <self-position> ] | anchor-center");
        keyword("justify-self", "CssKeywords.Alignment", "AUTO")
                .apiKeywords("JustifySelf", alternatives("auto | stretch | " + BASELINE_POSITION + " | normal | " + SELF_POSITION + " | left | right"))
                .syntax("auto | stretch | <baseline-position> | <overflow-position>? [ normal | <self-position> | left | right ] | anchor-center");
        keyword("align-self", "CssKeywords.Alignment", "AUTO")
                .apiKeywords("AlignSelf", alternatives("auto | stretch | " + BASELINE_POSITION + " | normal | " + SELF_POSITION))
                .syntax("auto | stretch | <baseline-position> | <overflow-position>? [ normal | <self-position> ] | anchor-center");
        for (String place : List.of("content", "items", "self")) {
            String cap = "Align" + place.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + place.substring(1);
            shorthand("place-" + place, "v -> AlignShorthands.pair(\"align-" + place + "\", \"justify-" + place + "\", v)",
                    "align-" + place, "justify-" + place)
                    .apiFn(cap + " both", "both").apiFn(cap + " align, Justify" + place.substring(0, 1).toUpperCase(java.util.Locale.ROOT)
                            + place.substring(1) + " justify", "CssValues.join(align, justify)")
                    .syntax("<'align-" + place + "'> <'justify-" + place + "'>?");
        }
        layout("row-gap", "normal", LENGTH_PERCENTAGE).animatable().syntax("normal | <length-percentage [0,∞]>");
        layout("column-gap", "normal", LENGTH_PERCENTAGE).animatable().syntax("normal | <length-percentage [0,∞]>");
        shorthand("gap", "ShorthandExpanders::gap", "row-gap", "column-gap").apiFn("Value<Length> both", "both")
                .apiFn("Value<Length> row, Value<Length> column", "CssValues.join(row, column)").syntax("<'row-gap'> <'column-gap'>?");
        // 旧名の別名。gap が無いときだけ効く（展開順で gap が先に入る）
        shorthand("grid-gap", "ShorthandExpanders::gap", "row-gap", "column-gap").apiFn("Value<Length> both", "both")
                .apiFn("Value<Length> row, Value<Length> column", "CssValues.join(row, column)").syntax("<'row-gap'> <'column-gap'>?");
        shorthand("grid-row-gap", "v -> Map.of(\"row-gap\", v)", "row-gap").apiFn("Value<Length> v", "v").syntax("<'row-gap'>");
        shorthand("grid-column-gap", "v -> Map.of(\"column-gap\", v)", "column-gap").apiFn("Value<Length> v", "v").syntax("<'column-gap'>");

        section("段組（multicol）", Api.FLEX_GRID, Group.RARE);
        layout("column-count", "auto", INTEGER).animatable().syntax("auto | <integer [1,∞]>");
        layout("column-width", "auto", LENGTH).animatable().syntax("auto | <length [0,∞]>");
        shorthand("columns", "ShorthandExpanders::columns", "column-width", "column-count").syntax("<'column-width'> || <'column-count'>");
        keyword("column-fill", "PropertyKeywords.ColumnFill", "BALANCE").syntax("auto | balance | balance-all");
        keyword("column-span", "PropertyKeywords.ColumnSpan", "NONE").syntax("none | all | auto");
        paint("column-rule-color", "currentcolor", COLOR).animatable().syntax("<color>");
        keyword("column-rule-style", "BorderStyle", "NONE").apiKeywords("BorderStyle", alternatives(LINE_STYLE)).syntax("<line-style>");
        layout("column-rule-width", "medium", LENGTH).animatable().syntax("<line-width>");
        // 断片化の制御（CSS Fragmentation 3。BX-309）: 段組の列の境で効く
        keyword("break-before", "PropertyKeywords.BreakBetween", "AUTO").api(Api.OTHER).syntax("auto | avoid | always | all | avoid-page | page | left | right | recto | verso | avoid-column | column | avoid-region | region");
        keyword("break-after", "PropertyKeywords.BreakBetween", "AUTO").api(Api.OTHER).syntax("auto | avoid | always | all | avoid-page | page | left | right | recto | verso | avoid-column | column | avoid-region | region");
        layout("orphans", "2", INTEGER).inherited().api(Api.OTHER).syntax("<integer [1,∞]>");
        layout("widows", "2", INTEGER).inherited().api(Api.OTHER).syntax("<integer [1,∞]>");
        shorthand("column-rule", "ShorthandExpanders::columnRule", "column-rule-width", "column-rule-style", "column-rule-color")
                .apiFn(BORDER_TRIO, BORDER_TRIO_VALUE).apiFn("None v", "v")
                .syntax("<'column-rule-width'> || <'column-rule-style'> || <'column-rule-color'>");

        section("grid", Api.FLEX_GRID, Group.FLEX_GRID);
        // grid-column / grid-row / grid-area は展開せず、グリッドのレイアウトがロングハンド → ショートハンドの順に直接読む
        // 値は群の型付きの値（BX-310 ①）: トラックの並び GridTrackList・領域 GridAreas・線の指定 GridLines
        for (String p : List.of("grid-template-columns", "grid-template-rows", "grid-template-areas")) {
            PropertySpec s = layout(p, "none", LIST).animatable();
            if (p.equals("grid-template-areas")) s.opaque().typed("css.property_values.grid_template.GridAreas").syntax("none | <string>+");
            else s.typed("css.property_values.grid_template.GridTrackList").syntax("none | <track-list> | <auto-track-list> | subgrid <line-name-list>? | masonry");
        }
        layout("grid-auto-columns", "auto", LIST).animatable().typed("css.property_values.grid_template.GridTrackList").syntax("<track-size>+");
        layout("grid-auto-rows", "auto", LIST).animatable().typed("css.property_values.grid_template.GridTrackList").syntax("<track-size>+");
        keyword("grid-auto-flow", "PropertyKeywords.GridAutoFlow", "ROW").syntax("[ row | column ] || dense");
        shorthand("grid-template", "ShorthandExpanders::gridTemplate",
                "grid-template-rows", "grid-template-columns", "grid-template-areas")
                .syntax("none | [ <'grid-template-rows'> / <'grid-template-columns'> ]"
                        + " | [ <line-names>? <string> <track-size>? <line-names>? ]+ [ / <explicit-track-list> ]?");
        shorthand("grid", "ShorthandExpanders::grid", "grid-template-rows", "grid-template-columns", "grid-template-areas",
                "grid-auto-rows", "grid-auto-columns", "grid-auto-flow")
                .syntax("<'grid-template'> | <'grid-template-rows'> / [ auto-flow && dense? ] <'grid-auto-columns'>?"
                        + " | [ auto-flow && dense? ] <'grid-auto-rows'>? / <'grid-template-columns'>");
        for (String p : List.of("grid-column-start", "grid-column-end", "grid-row-start", "grid-row-end",
                "grid-column", "grid-row", "grid-area")) {
            layout(p, "auto", OTHER).typed("css.property_values.grid_template.GridLines").syntax(p.equals("grid-area") ? "<grid-line> [ / <grid-line> ]{0,3}"
                    : p.endsWith("-start") || p.endsWith("-end") ? "<grid-line>" : "<grid-line> [ / <grid-line> ]?");
        }

        section("表・リスト", Api.BOX, Group.TABLE);
        keyword("table-layout", "CssKeywords.TableLayout", "AUTO");
        keyword("border-collapse", "CssKeywords.BorderCollapse", "SEPARATE").inherited().api(Api.BORDER);
        layout("border-spacing", "0", LENGTH).inherited().animatable().api(Api.BORDER).typed("css.property_values.shape_and_corner.BorderSpacing").syntax("<length [0,∞]>{1,2}");
        keyword("caption-side", "CssKeywords.CaptionSide", "TOP").inherited();
        paintKeyword("empty-cells", "PropertyKeywords.EmptyCells", "SHOW").inherited().syntax("show | hide");
        layout("list-style-type", "disc", OTHER).inherited().api(Api.TEXT).apiKeywords("ListStyleType", "none", "disc", "circle",
                "square", "decimal", "decimal-leading-zero", "lower-roman", "upper-roman", "lower-alpha", "upper-alpha",
                "lower-latin", "upper-latin", "lower-greek").syntax("none | <string> | symbols( [ cyclic | numeric | alphabetic | symbolic | fixed ]? [ <string> | <image> ]+ ) | <custom-ident>");
        keyword("list-style-position", "CssKeywords.ListStylePosition", "OUTSIDE").inherited().api(Api.TEXT);
        layout("list-style-image", "none", OTHER).inherited().api(Api.TEXT).typed("css.property_values.image_and_gradient.ImageLayers").syntax("none | <image>");
        shorthand("list-style", "ShorthandExpanders::listStyle", "list-style-type", "list-style-position", "list-style-image")
                .api(Api.TEXT).syntax("<'list-style-position'> || <'list-style-image'> || <'list-style-type'>");

        section("テキストとフォント", Api.TEXT, Group.BOX_GEOM);
        layout("font-family", null, LIST).inherited().opaque()
                .apiKeywords("FontFamily", "serif", "sans-serif", "monospace", "cursive", "fantasy", "system-ui")
                .apiFn("FontFamily v", "v").apiFn("Raw v", "v").syntax("[ <generic-family> | <string> | <family-ident>+ ]#");
        layout("font-size", "medium", LENGTH_PERCENTAGE).inherited().animatable().stored(Storage.FONT_SIZE).syntax("xx-small | x-small | small | medium | large | x-large | xx-large | xxx-large | larger | smaller | math | <length-percentage [0,∞]>");
        layout("font-weight", "normal", OTHER).inherited().animatable().stored(Storage.FONT_WEIGHT)
                .apiKeywords("FontWeight", "normal", "bold", "bolder", "lighter")
                .apiFn("FontWeight v", "v").apiFn("int v", "CssValues.weight(v)").syntax("normal | bold | bolder | lighter | <number [1,1000]>");
        keyword("font-style", "CssKeywords.FontStyle", "NORMAL").inherited();
        // 面の幅（CSS Fonts 4 §2.3。照合が幅の違う面を選ぶ。BX-308 ③）
        layout("font-stretch", "normal", OTHER).inherited().stored(Storage.TEXT)
                .syntax("normal | ultra-condensed | extra-condensed | condensed | semi-condensed | semi-expanded | expanded | extra-expanded"
                        + " | ultra-expanded | <percentage [0,∞]>");
        // 合字と OpenType の機能（CSS Fonts 4 §6.4・§7.1。成形の鍵 FontStyle#features。BX-308 ③）
        layout("font-variant-ligatures", "normal", OTHER).inherited().stored(Storage.TEXT)
                .syntax("normal | none | [ common-ligatures | no-common-ligatures ] || [ discretionary-ligatures | no-discretionary-ligatures ]"
                        + " || [ historical-ligatures | no-historical-ligatures ] || [ contextual | no-contextual ]");
        layout("font-feature-settings", "normal", OTHER).inherited().stored(Storage.TEXT)
                .syntax("normal | [ <string> [ <integer [0,∞]> | on | off ]? ]#");
        layout("font-language-override", "normal", OTHER).inherited().stored(Storage.TEXT).syntax("normal | <string>");
        layout("font-variant", "normal", KEYWORD).inherited().apiKeywords("FontVariant", "normal", "small-caps").typed("FontVariant")
                .syntax("normal | none | <font-variant-value>");
        keyword("font-kerning", "PropertyKeywords.FontKerning", "AUTO").inherited().syntax("auto | normal | none");
        layout("line-height", "normal", OTHER).inherited().animatable().stored(Storage.LINE_HEIGHT)
                .apiFn("double v", "CssValues.num(v)").apiFn("Value<Length> v", "v").syntax("normal | <number [0,∞]> | <length-percentage [0,∞]>");
        shorthand("font", "ShorthandExpanders::font",
                "font-style", "font-variant", "font-weight", "font-stretch", "font-variant-ligatures", "font-language-override", "font-size", "line-height", "font-family").opaque()
                // 系の書体名（caption など）は展開しない
                .syntax("[ <'font-style'> || [ normal | small-caps ] || <'font-weight'> || <font-width-css3> ]?"
                        + " <'font-size'> [ / <'line-height'> ]? <'font-family'>");
        layout("letter-spacing", "normal", LENGTH).inherited().animatable().syntax("normal | <length-percentage>");
        layout("word-spacing", "normal", LENGTH).inherited().animatable().syntax("normal | <length-percentage>");
        layout("text-indent", "0", LENGTH_PERCENTAGE).inherited().animatable().syntax("<length-percentage> && hanging? && each-line?");
        keyword("text-align", "TextAlign", "START").inherited();
        // 最終行の揃えと両端揃えの機会（CSS Text 3 §7.2・§7.4）
        keyword("text-align-last", "PropertyKeywords.TextAlignLast", "AUTO").inherited().syntax("auto | start | end | left | right | center | justify | match-parent");
        keyword("text-justify", "PropertyKeywords.TextJustify", "AUTO").inherited().syntax("auto | none | inter-word | inter-character | ruby | distribute");
        // tab の幅（空白の幅の倍数か長さ。CSS Text 3 §4.2）
        layout("tab-size", "8", OTHER).inherited().typed("css.property_values.text_and_font.TabSize").apiFn("int v", "CssValues.integer(v)").apiFn("Value<Length> v", "v").syntax("<number [0,∞]> | <length [0,∞]>");
        // 空白の畳み方・折り返すか・行の長さの揃え方と、2 つずつを組にするショートハンド（CSS Text 4 §3・§6。BX-345 ⑲）
        keyword("white-space-collapse", "PropertyKeywords.WhiteSpaceCollapse", "COLLAPSE").inherited().syntax("collapse | preserve | preserve-breaks | break-spaces");
        keyword("text-wrap-mode", "PropertyKeywords.TextWrapMode", "WRAP").inherited().syntax("wrap | nowrap");
        keyword("text-wrap-style", "PropertyKeywords.TextWrapStyle", "AUTO").inherited().syntax("auto | balance | stable | pretty | avoid-orphans");
        shorthand("text-wrap", "ShorthandExpanders::textWrap", "text-wrap-mode", "text-wrap-style").syntax("<'text-wrap-mode'> || <'text-wrap-style'>")
                .apiKeywords("TextWrap", "wrap", "nowrap", "balance", "pretty", "stable").apiFn("TextWrap v", "v");
        shorthand("white-space", "ShorthandExpanders::whiteSpace", "white-space-collapse", "text-wrap-mode")
                .syntax("normal | pre | pre-wrap | pre-line | <'white-space-collapse'> || <'text-wrap-mode'>")
                .apiKeywords("WhiteSpace", "normal", "nowrap", "pre", "pre-wrap", "pre-line", "break-spaces", "preserve-breaks nowrap", "break-spaces nowrap")
                .apiFn("WhiteSpace v", "v");
        keyword("text-transform", "CssKeywords.TextTransform", "NONE").inherited();
        keyword("word-break", "PropertyKeywords.WordBreak", "NORMAL").inherited().syntax("normal | break-all | keep-all | manual | auto-phrase | break-word");
        // 折り返しの厳しさ（CSS Text 3 §5.3。BX-345）。auto は strict と同じ（小書きの仮名・長音の手前で割らない）
        keyword("line-break", "PropertyKeywords.LineBreak", "AUTO").inherited().syntax("auto | loose | normal | strict | anywhere");
        keyword("overflow-wrap", "CssKeywords.OverflowWrap", "NORMAL").inherited().syntax("normal | break-word | anywhere");
        // word-wrap は overflow-wrap の旧い別名（CSS Text 3 §5.5「互換のため別名として扱う」。BX-345 ⑰。以前は読まず、宣言が効かなかった）
        shorthand("word-wrap", "v -> Map.of(\"overflow-wrap\", v)", "overflow-wrap").syntax("<'overflow-wrap'>");
        // ハイフンで語を割るか（CSS Text 3 §5.4。BX-308 ②）。auto は辞書を持たないので manual と同じく &shy; の位置だけで割る
        keyword("hyphens", "PropertyKeywords.Hyphens", "MANUAL").inherited().syntax("none | manual | auto");
        // ハイフンで割った行の末に描く文字列（CSS Text 4 §5.5）。auto は書体に U+2010 があればそれ、無ければ U+002D
        layout("hyphenate-character", "auto", OTHER).inherited().syntax("auto | <string>");
        keyword("direction", "PropertyKeywords.Direction", "LTR").inherited().syntax("ltr | rtl");
        // 双方向の埋め込み（CSS Writing Modes 4 §2.2）。all は書き換えない（CSS Cascade 5 §3.2。BX-318B）。並べ替えは行レベルの Bidi（BX-308 ①。InlineBidi）
        keyword("unicode-bidi", "PropertyKeywords.UnicodeBidi", "NORMAL").group(Group.RARE)
                .syntax("normal | embed | isolate | bidi-override | isolate-override | plaintext");
        layout("vertical-align", "baseline", LENGTH_PERCENTAGE).animatable().syntax("[ first | last ] || [ baseline | text-bottom | alphabetic | ideographic | middle | central | mathematical | text-top ] || [ <length-percentage> | sub | super | top | center | bottom ]");
        layout("text-overflow", "clip", OTHER).typed("css.property_values.text_and_font.TextOverflow").apiKeywords("TextOverflow", "clip", "ellipsis").syntax("clip | ellipsis | <string>");
        paint("color", "black", COLOR).inherited().animatable().channel("CH_COLOR").syntax("<color>");
        // フォームコントロールの強調色（CSS UI 4 §6.1）。auto は UA の既定の色
        paint("accent-color", "auto", COLOR).inherited().colorKeyword("auto").api(Api.VISUAL).apiFn("Value<Color> v", "v").syntax("auto | <color>");
        // フォームコントロールの見た目（CSS UI 4 §7.1）。none 以外なら UA の部品の見た目で描く。-webkit- 付きは別名
        keyword("appearance", "PropertyKeywords.Appearance", "NONE").api(Api.OTHER).group(Group.RARE)
                .syntax("none | auto | base | base-select | searchfield | textarea | checkbox | radio | menulist | listbox | meter"
                        + " | progress-bar | button | textfield | menulist-button");
        shorthand("-webkit-appearance", "v -> Map.of(\"appearance\", v)", "appearance").syntax("<'appearance'>");
        // CSS では text-decoration は継承しないが、装飾は子孫のテキストに伝播して描かれる。
        // 伝播の仕組みが無いので、ここでは継承で代用している（描画が子のテキストノードで読む）。
        paint("text-decoration", "none", OTHER).inherited().syntax("[ none | [ underline || overline || line-through || blink ] | spelling-error | grammar-error ] || [ solid | double | dotted | dashed | wavy ] || <color> || [ auto | from-font | <length-percentage> ]");
        paint("text-shadow", "none", LIST).inherited().animatable().typed("css.property_values.transform_and_filter.ShadowList").syntax("none | <text-shadow>#");
        // 文字の縁取り（輪郭の上に中心を置いた帯）。描画側が SDF（符号付き距離場）の字形から描く
        paint("-webkit-text-stroke-width", "0", OTHER).inherited().typed("css.property_values.shape_and_corner.LineWidth").syntax("<line-width>");
        paint("-webkit-text-stroke-color", "currentcolor", COLOR).inherited().syntax("<color>");
        paintShorthand("-webkit-text-stroke", "ShorthandExpanders::textStroke",
                "-webkit-text-stroke-width", "-webkit-text-stroke-color").syntax("<line-width> || <color>");

        section("containment（箱の中身が外へ及ぶ範囲を限る。再レイアウト境界になる）", Api.OTHER, Group.RARE);
        layout("contain", "none", LIST).syntax("none | strict | content | [ [ size | inline-size ] || layout || style || paint ]");
        keyword("content-visibility", "CssKeywords.ContentVisibility", "VISIBLE");
        layout("contain-intrinsic-width", "none", OTHER).animatable().api(Api.BOX).apiFn("Value<Length> v", "v").syntax("auto? [ none | <length [0,∞]> ]");
        layout("contain-intrinsic-height", "none", OTHER).animatable().api(Api.BOX).apiFn("Value<Length> v", "v").syntax("auto? [ none | <length [0,∞]> ]");
        shorthand("contain-intrinsic-size", "ShorthandExpanders::containIntrinsicSize",
                "contain-intrinsic-width", "contain-intrinsic-height").syntax("[ auto? [ none | <length [0,∞]> ] ]{1,2}");

        // will-change（CSS Will Change 1。BX-297）: 名前を挙げたプロパティが初期値でない値を取るときの重ねの文脈・流れの外の子孫の包含
        // ブロックを作り、描画器が層にしてよい印。包含ブロックはレイアウトが読む
        layout("will-change", "auto", LIST).opaque().validator("WillChange::accepts", "WillChange::normalize")
                .syntax("auto | [ scroll-position | contents | <custom-ident except will-change none all auto> ]#");

        section("コンテナクエリ・Anchor Positioning", Api.OTHER, Group.RARE);
        // container-type は寸法の算出に効く（size containment がある）
        keyword("container-type", "CssKeywords.ContainerType", "NORMAL");
        layout("container-name", "none", LIST).syntax("none | <custom-ident except none and or not>+");
        // anchor-name はアンカーの名前の一覧、position-anchor は使うアンカーの名前。再レイアウトを要する
        layout("anchor-name", "none", LIST).typed("AnchorNames").syntax("none | <dashed-ident>#");
        layout("position-anchor", "auto", STRING).typed("PositionAnchor").syntax("auto | <dashed-ident>");
        layout("position-area", "none", STRING).typed("PositionArea").syntax("none | <position-area>");
        layout("position-try-fallbacks", "none", LIST).typed("css.at_rule_types.PositionTryFallbacks")
                .syntax("none | [ [ <dashed-ident> || <try-tactic> ] | <position-area> | position-area( <position-area> ) ]#");
        keyword("position-try-order", "PropertyKeywords.PositionTryOrder", "NORMAL")
                .syntax("normal | most-width | most-height | most-block-size | most-inline-size");
        shorthand("position-try", "ShorthandExpanders::positionTry", "position-try-order", "position-try-fallbacks")
                .syntax("<'position-try-order'>? <'position-try-fallbacks'>");
        shorthand("container", "ShorthandExpanders::container", "container-name", "container-type")
                .syntax("<'container-name'> [ / <'container-type'> ]?");

        section("生成内容・置換要素", Api.OTHER, Group.RARE);
        layout("content", "normal", STRING).opaque()
                .syntax("normal | none | <content-list> [ / [ <string> | <counter> ]* ]?");
        // 引用符の組（open-quote / close-quote が入れ子の深さで選ぶ。auto は既定の “ ” ‘ ’。CSS Generated Content 3 §2.1）
        layout("quotes", "auto", OTHER).inherited().syntax("auto | none | match-parent | [ <string> <string> ]+");
        for (String p : List.of("counter-reset", "counter-increment", "counter-set")) {
            layout(p, "none", LIST).syntax(p.equals("counter-reset")
                    ? "none | [ [ <custom-ident except none> | reversed( <custom-ident except none> ) ] <integer>? ]+" : "none | <counter-list>");
        }
        layout("src", null, STRING).opaque()
                .syntax("[ <url> [ format( <any>+ ) ]? [ tech( <any>+ ) ]? | local( <any>+ ) ]#");
        keyword("object-fit", "PropertyKeywords.ObjectFit", "FILL").api(Api.VISUAL).syntax("fill | none | [ contain | cover ] || scale-down");
        paint("object-position", "50% 50%", LIST).animatable().api(Api.VISUAL).typed("css.property_values.image_and_gradient.LayerPositions").syntax("<position>");
        // 画像のファイルの向き（EXIF）に従うか（CSS Images 3 §5.4。Chrome と同じく from-image と none だけ。角度と flip は廃止された形）
        keyword("image-orientation", "PropertyKeywords.ImageOrientation", "FROM_IMAGE").inherited().api(Api.VISUAL).syntax("from-image | none");
        // 画像を実寸でない大きさに描くときの画素の取り方（CSS Images 3 §5.3）
        keyword("image-rendering", "PropertyKeywords.ImageRendering", "AUTO").inherited().api(Api.VISUAL).syntax("auto | crisp-edges | pixelated");

        section("描画", Api.VISUAL, Group.VISUAL);
        paint("background-color", "transparent", COLOR).animatable().channel("CH_BG_COLOR").syntax("<color>");
        paint("background-image", "none", LIST).typed("css.property_values.image_and_gradient.ImageLayers").syntax("[ <image> | none ]#");
        paint("background-position", "0% 0%", LIST).animatable().typed("css.property_values.image_and_gradient.LayerPositions").syntax("<bg-position>#");
        paint("background-size", "auto", LIST).animatable().typed("css.property_values.image_and_gradient.LayerSizes").syntax("<bg-size>#");
        paint("background-repeat", "repeat", LIST).typed("css.property_values.image_and_gradient.LayerRepeats").syntax("<repeat-style>#");
        paint("background-clip", "border-box", LIST).typed("css.property_values.image_and_gradient.LayerBoxes").syntax("[ <visual-box> | border-area || text ]#");
        paint("background-origin", "padding-box", LIST).typed("css.property_values.image_and_gradient.LayerBoxes").syntax("<visual-box>#");
        paint("background-attachment", "scroll", LIST).syntax("[ scroll | fixed | local ]#");
        paintShorthand("background", "ShorthandExpanders::background",
                "background-color", "background-image", "background-position", "background-size",
                "background-repeat", "background-clip", "background-origin", "background-attachment")
                .apiFn("Value<Color> v", "v").apiFn("Signal<? extends Value<Color>> v", "v").apiFn("Raw v", "v")
                .syntax("[ <bg-layer> , ]* <final-bg-layer>");
        paint("box-shadow", "none", LIST).animatable().typed("css.property_values.transform_and_filter.ShadowList").syntax("none | <shadow>#");
        paint("opacity", "1", NUMBER).animatable().channel("CH_OPACITY").syntax("<number> | <percentage> | auto"); // auto は草案（WPT opacity-auto-valid.tentative）
        paint("transform", "none", LIST).animatable().channel("CH_TRANSFORM").typed("css.property_values.transform_and_filter.TransformList").syntax("none | <transform-function>+");
        paint("transform-origin", "50% 50%", LIST).animatable().typed("css.property_values.transform_and_filter.TransformOrigin").syntax("left | center | right | top | bottom | <length-percentage> | [ left | center | right | <length-percentage> ] [ top | center | bottom | <length-percentage> ] <length>? | [ [ center | left | right ] && [ center | top | bottom ] ] <length>?");
        paintKeyword("transform-box", "PropertyKeywords.TransformBox", "VIEW_BOX").syntax("content-box | border-box | fill-box | stroke-box | view-box");
        // 個別変形プロパティ・書字方向・段区切り
        layout("rotate", "none", OTHER).animatable().channel("CH_TRANSFORM").typed("css.property_values.transform_and_filter.TransformList::rotate").syntax("none | <angle> | [ x | y | z | <number>{3} ] && <angle>");
        layout("translate", "none", OTHER).animatable().channel("CH_TRANSFORM").typed("css.property_values.transform_and_filter.TransformList::translate").syntax("none | <length-percentage> [ <length-percentage> <length>? ]?");
        layout("scale", "none", OTHER).animatable().channel("CH_TRANSFORM").typed("css.property_values.transform_and_filter.TransformList::scale").syntax("none | [ <number> | <percentage> ]{1,3}");
        keyword("writing-mode", "PropertyKeywords.WritingMode", "HORIZONTAL_TB").inherited().api(Api.TEXT).syntax("horizontal-tb | vertical-rl | vertical-lr | sideways-rl | sideways-lr | lr | lr-tb | rl | rl-tb | tb | tb-rl");
        keyword("text-orientation", "PropertyKeywords.TextOrientation", "MIXED").inherited().api(Api.TEXT).syntax("mixed | upright | sideways | sideways-right");
        keyword("break-inside", "PropertyKeywords.BreakInside", "AUTO").api(Api.OTHER).group(Group.RARE).syntax("auto | avoid | avoid-page | avoid-column | avoid-region");
        layout("perspective", "none", OTHER).group(Group.RARE).syntax("none | <length [0,∞]>");
        paint("filter", "none", LIST).animatable().typed("css.property_values.transform_and_filter.FilterList").syntax("none | <filter-value-list>");
        paintKeyword("mix-blend-mode", "PropertyKeywords.MixBlendMode", "NORMAL").syntax("normal | multiply | screen | overlay | darken | lighten | color-dodge | color-burn | hard-light | soft-light | difference | exclusion | hue | saturation | color | luminosity | plus-darker | plus-lighter");
        paintKeyword("isolation", "CssKeywords.Isolation", "AUTO");
        // クリップ・マスク・背景のフィルター。どれも重ねの文脈を作り、層に描いて合成する
        paint("clip-path", "none", OTHER).animatable().typed("css.property_values.shape_and_corner.ClipPath").syntax("<url> | [ <basic-shape> || [ <geometry-box> | half-border-box ] ] | none");
        // CSS Masking 1 付録 A（古い clip。絶対配置の箱だけを切る）
        paint("clip", "auto", OTHER).typed("css.property_values.shape_and_corner.ClipPath::parseClip").syntax("rect( [ <length> | auto ]#{4} ) | rect( [ <length> | auto ]{4} ) | auto");
        paint("backdrop-filter", "none", LIST).animatable().typed("css.property_values.transform_and_filter.FilterList").syntax("none | <filter-value-list>");
        paint("mask-image", "none", LIST).typed("css.property_values.image_and_gradient.ImageLayers").syntax("[ <image> | none ]#");
        paint("mask-position", "0% 0%", LIST).typed("css.property_values.image_and_gradient.LayerPositions").syntax("<position>#");
        paint("mask-size", "auto", LIST).typed("css.property_values.image_and_gradient.LayerSizes").syntax("<bg-size>#");
        paint("mask-repeat", "repeat", LIST).typed("css.property_values.image_and_gradient.LayerRepeats").syntax("<repeat-style>#");
        paint("mask-origin", "border-box", LIST).typed("css.property_values.image_and_gradient.LayerBoxes").syntax("[ <visual-box> | fill-box | stroke-box | view-box ]#");
        paint("mask-clip", "border-box", LIST).typed("css.property_values.image_and_gradient.LayerBoxes").syntax("[ <visual-box> | fill-box | stroke-box | view-box | no-clip ]#");
        paint("mask-mode", "match-source", LIST).typed("css.property_values.image_and_gradient.MaskModes").syntax("[ alpha | luminance | match-source ]#");
        paint("mask-composite", "add", LIST).typed("css.property_values.image_and_gradient.MaskComposites").syntax("[ add | subtract | intersect | exclude ]#");
        String[] maskLonghands = {"mask-image", "mask-position", "mask-size", "mask-repeat", "mask-origin", "mask-clip", "mask-composite", "mask-mode"};
        paintShorthand("mask", "ShorthandExpanders::mask", maskLonghands).syntax("<mask-layer>#");
        // -webkit- 付きは別名（広く使われている）
        paintAlias("-webkit-background-clip", "background-clip");
        paintAlias("-webkit-clip-path", "clip-path");
        paintAlias("-webkit-backdrop-filter", "backdrop-filter");
        paintShorthand("-webkit-mask", "ShorthandExpanders::mask", maskLonghands).syntax("<mask-layer>#");
        for (String m : maskLonghands) paintAlias("-webkit-" + m, m);
        paint("cursor", "auto", OTHER).inherited().api(Api.OTHER).apiKeywords("Cursor", "auto", "default", "none", "pointer",
                "text", "move", "wait", "progress", "help", "crosshair", "not-allowed", "grab", "grabbing", "col-resize",
                "row-resize", "ew-resize", "ns-resize", "nwse-resize", "nesw-resize", "context-menu", "cell", "copy", "alias",
                "no-drop", "zoom-in", "zoom-out", "vertical-text", "all-scroll").syntax("[ [ <url> | image-set( <any>+ ) | -webkit-image-set( <any>+ ) | light-dark( <any>+ ) ] [ <number> <number> ]? , ]* [ auto | default | none | context-menu | help | pointer | progress | wait | cell | crosshair | text | vertical-text | alias | copy | move | no-drop | not-allowed | grab | grabbing | e-resize | n-resize | ne-resize | nw-resize | s-resize | se-resize | sw-resize | w-resize | ew-resize | ns-resize | nesw-resize | nwse-resize | col-resize | row-resize | all-scroll | zoom-in | zoom-out ]");
        paintKeyword("pointer-events", "CssKeywords.PointerEvents", "AUTO").inherited().api(Api.OTHER);
        paintKeyword("user-select", "PropertyKeywords.UserSelect", "AUTO").api(Api.OTHER).syntax("auto | text | none | contain | all");
        paintKeyword("app-region", "CssKeywords.AppRegion", "NONE").api(Api.OTHER); // 窓のドラッグ領域（BX-259 ②）
        paintAlias("-webkit-app-region", "app-region");
        // CSSOM View §13: プログラムからのスクロールを減速して進めるか
        paintKeyword("scroll-behavior", "PropertyKeywords.ScrollBehavior", "AUTO").api(Api.OTHER).syntax("auto | smooth");

        section("トランジション・アニメーション", Api.OTHER, Group.VISUAL);
        paint("transition-property", "all", LIST).typed("css.at_rule_types.MotionList::properties").opaque().syntax("none | [ all | <custom-ident except none> ]#");
        paint("transition-duration", "0s", TIME).typed("css.at_rule_types.MotionList::times").syntax("<time [0,∞]>#");
        paint("transition-delay", "0s", TIME).typed("css.at_rule_types.MotionList::times").syntax("<time>#");
        paint("transition-timing-function", "ease", LIST).typed("css.at_rule_types.MotionList::easings").syntax("<easing-function>#");
        paintShorthand("transition", "MotionShorthands::transition",
                "transition-property", "transition-duration", "transition-delay", "transition-timing-function")
                .syntax("[ [ none | all | <custom-ident> ] || <time [0,∞]> || <easing-function> || <time>"
                        + " || [ normal | allow-discrete ] ]#");
        paint("animation-name", "none", LIST).typed("css.at_rule_types.MotionList::names").opaque().syntax("[ none | <custom-ident except none> | <string> ]#");
        paint("animation-duration", "0s", TIME).typed("css.at_rule_types.MotionList::times").syntax("[ auto | <time [0,∞]> ]#");
        paint("animation-delay", "0s", TIME).typed("css.at_rule_types.MotionList::times").syntax("<time>#");
        paint("animation-timing-function", "ease", LIST).typed("css.at_rule_types.MotionList::easings").syntax("<easing-function>#");
        paint("animation-iteration-count", "1", LIST).typed("css.at_rule_types.MotionList::counts").syntax("[ infinite | <number [0,∞]> ]#");
        paint("animation-direction", "normal", LIST).typed("css.at_rule_types.MotionList::directions").syntax("[ normal | reverse | alternate | alternate-reverse ]#");
        paint("animation-fill-mode", "none", LIST).typed("css.at_rule_types.MotionList::fills").syntax("[ none | forwards | backwards | both ]#");
        paint("animation-play-state", "running", LIST).typed("css.at_rule_types.MotionList::playStates").syntax("[ running | paused ]#"); // 止めている間は経過が進まない（CSS Animations 1 §3.10）
        paintShorthand("animation", "MotionShorthands::animation", "animation-name", "animation-duration", "animation-delay", "animation-timing-function",
                "animation-iteration-count", "animation-direction", "animation-fill-mode", "animation-play-state")
                .syntax("[ [ auto | <time [0,∞]> ] || <easing-function> || <time> || [ infinite | <number [0,∞]> ]"
                        + " || [ normal | reverse | alternate | alternate-reverse ] || [ none | forwards | backwards | both ]"
                        + " || [ running | paused ] || [ none | <custom-ident> | <string> ] ]#");

        defineLogical();
    }

    /**
     * 論理プロパティ（CSS Logical 1。BX-318A・決定 CS）。物理の対（{@code like}）と同じ値の型・文法・補間・無効化を持ち、算出値は持たない。
     * カスケードは宣言の順のまま論理の宣言として重ね、算出の前に要素の {@code writing-mode}・{@code direction} で物理へ写す
     * （{@code LogicalProperties}）。添字は登録の末尾にまとめる（作業表は論理の宣言を別の小さな配列に持つ）。
     */
    private void defineLogical() {
        section("論理プロパティ（CSS Logical 1。算出値を持たず、writing-mode・direction で物理へ写す）", Api.BOX, Group.BOX_GEOM);
        logicalRange = true;
        for (String axis : AXES) {
            String ax = "LogicalMapping." + axis.toUpperCase(java.util.Locale.ROOT);
            logical(axis + "-size", "width", "LogicalMapping.size(\"%s\", " + ax + ")");
            logical("min-" + axis + "-size", "min-width", "LogicalMapping.size(\"min-%s\", " + ax + ")");
            logical("max-" + axis + "-size", "max-width", "LogicalMapping.size(\"max-%s\", " + ax + ")");
            logical("contain-intrinsic-" + axis + "-size", "contain-intrinsic-width",
                    "LogicalMapping.size(\"contain-intrinsic-%s\", " + ax + ")");
        }
        for (String box : List.of("margin", "padding", "inset")) {
            String like = box.equals("inset") ? "top" : box + "-top";
            String template = box.equals("inset") ? "%s" : box + "-%s";
            for (String axis : AXES) {
                for (String end : ENDS) logical(box + "-" + axis + "-" + end, like, side(template, axis, end));
            }
        }
        api = Api.BORDER;
        for (String axis : AXES) {
            for (String end : ENDS) {
                for (String part : List.of("width", "style", "color")) {
                    logical("border-" + axis + "-" + end + "-" + part, "border-top-" + part, side("border-%s-" + part, axis, end));
                }
            }
        }
        for (String block : ENDS) {
            for (String inline : ENDS) {
                logical("border-" + block + "-" + inline + "-radius", "border-top-left-radius",
                        "LogicalMapping.corner(" + block.equals("end") + ", " + inline.equals("end") + ")");
            }
        }

        // ショートハンド: 論理のロングハンドへ分ける
        api = Api.BOX;
        for (String box : List.of("margin", "padding", "inset")) {
            for (String axis : AXES) {
                String p = box + "-" + axis;
                shorthand(p, pair(p + "-start", p + "-end"), p + "-start", p + "-end")
                        .syntax("<'" + p + "-start'>{1,2}")
                        .apiFn("Value<Length> both", "both").apiFn("Value<Length> start, Value<Length> end", "CssValues.join(start, end)");
            }
        }
        api = Api.BORDER;
        for (String axis : AXES) {
            for (String end : ENDS) {
                String p = "border-" + axis + "-" + end;
                shorthand(p, "v -> LogicalMapping.borderSide(\"" + p + "\", v)", p + "-width", p + "-style", p + "-color")
                        .apiFn(BORDER_TRIO, BORDER_TRIO_VALUE).apiFn("None v", "v").syntax(BORDER_LINE);
            }
            for (String part : List.of("width", "style", "color")) {
                String p = "border-" + axis + "-" + part;
                String type = part.equals("width") ? "Value<Length>" : part.equals("style") ? "BorderStyle" : "Value<Color>";
                PropertySpec s = part.equals("color") ? paintShorthand(p, pair("border-" + axis + "-start-" + part, "border-" + axis + "-end-" + part),
                        "border-" + axis + "-start-" + part, "border-" + axis + "-end-" + part)
                        : shorthand(p, pair("border-" + axis + "-start-" + part, "border-" + axis + "-end-" + part),
                        "border-" + axis + "-start-" + part, "border-" + axis + "-end-" + part);
                s.syntax("<'border-top-" + part + "'>{1,2}").apiFn(type + " both", "both")
                        .apiFn(type + " start, " + type + " end", "CssValues.join(start, end)");
            }
            String p = "border-" + axis;
            shorthand(p, "v -> LogicalMapping.both(\"" + p + "-start\", \"" + p + "-end\", v)", p + "-start", p + "-end")
                    .apiFn(BORDER_TRIO, BORDER_TRIO_VALUE).apiFn("None v", "v").syntax(BORDER_LINE);
        }
    }

    private static String side(String template, String axis, String end) {
        return "LogicalMapping.side(\"" + template + "\", LogicalMapping." + (axis + "_" + end).toUpperCase(java.util.Locale.ROOT) + ")";
    }

    private static String pair(String start, String end) {
        return "v -> LogicalMapping.pair(\"" + start + "\", \"" + end + "\", v)";
    }

    /**
     * 論理のロングハンド: 物理の {@code like} と同じ値の型・文法・補間・無効化・キーワード・公開 API の関数を持ち、写像 {@code mapping}
     * （{@code LogicalMapping.Mapping} の式）で物理へ写す。
     */
    private void logical(String name, String like, String mapping) {
        PropertySpec phys = table.get(like);
        if (phys == null || phys.isShorthand() || phys.logical != null) throw new IllegalStateException(name + ": 物理の対 " + like + " が無い");
        PropertySpec s = add(name, phys.initial, phys.type, phys.invalidation);
        s.animatable = phys.animatable;
        s.engineEnum = phys.engineEnum;
        s.apiEnum = phys.apiEnum;
        s.apiKeywords = phys.apiKeywords;
        s.apiFns.addAll(phys.apiFns);
        s.storage = phys.storage;
        s.valueType = phys.valueType;
        s.valueParser = phys.valueParser;
        s.opaque = phys.opaque;
        s.syntax = phys.syntax;
        s.logical = mapping;
    }

    // ---- 宣言の動詞

    private void section(String title, Api apiGroup, Group group) {
        section = title;
        api = apiGroup;
        layoutGroup = group;
    }

    private PropertySpec add(String name, String initial, ValueType type, Invalidation inv) {
        PropertySpec s = new PropertySpec(name, section);
        s.initial = initial;
        s.type = type;
        s.invalidation = inv;
        s.api = api;
        s.layoutGroup = layoutGroup;
        s.logicalRange = logicalRange;
        if (table.put(name, s) != null) throw new IllegalStateException("プロパティの二重登録: " + name);
        return s;
    }

    /** 変化したら測り直す（寸法・配置・折り返しに効く）ロングハンド。 */
    private PropertySpec layout(String name, String initial, ValueType type) {
        return add(name, initial, type, Invalidation.LAYOUT);
    }

    /** 変化しても描き直すだけで済むロングハンド。 */
    private PropertySpec paint(String name, String initial, ValueType type) {
        return add(name, initial, type, Invalidation.PAINT);
    }

    /**
     * キーワードだけを値に取るロングハンド。値の型はエンジンの列挙（{@code core.l2_document.css.keyword_types} からの名前）で、初期値はその定数名。
     * 公開 API の列挙は、エンジンの列挙の定数から作る。
     */
    // 線の種類（CSS Backgrounds 3 §3.2 の <line-style>。outline-style は hidden を受けず auto を受ける〈CSS UI 4 §4.2〉）
    private static final String LINE_STYLE = "none | hidden | dotted | dashed | solid | double | groove | ridge | inset | outset";
    private static final String OUTLINE_STYLE = "auto | none | dotted | dashed | solid | double | groove | ridge | inset | outset";

    // 揃えのキーワードの生成規則（CSS Box Alignment 3 §4。公開の列挙をプロパティの文法で絞るのに使う。エンジンの文法の
    // ValueTypes と同じ定義で、型付き CSS に出さない <overflow-position> と flow-start・flow-end は除く）
    private static final String BASELINE_POSITION = "baseline | first baseline | last baseline";
    private static final String SELF_POSITION = "center | start | end | self-start | self-end | flex-start | flex-end";
    private static final String CONTENT_POSITION = "center | start | end | flex-start | flex-end";
    private static final String CONTENT_DISTRIBUTION = "space-between | space-around | space-evenly | stretch";

    /** {@code a | b | c} の選択肢の並び。 */
    private static String[] alternatives(String grammar) {
        return grammar.split(" \\| ");
    }

    private PropertySpec keyword(String name, String engineEnum, String initialConstant) {
        PropertySpec s = layout(name, initialConstant.toLowerCase(java.util.Locale.ROOT).replace('_', '-'), KEYWORD);
        s.engineEnum = engineEnum;
        return s;
    }

    private PropertySpec paintKeyword(String name, String engineEnum, String initialConstant) {
        PropertySpec s = keyword(name, engineEnum, initialConstant);
        s.invalidation = Invalidation.PAINT;
        return s;
    }

    /** ショートハンド。{@code expander} は値をロングハンドの値へ分ける式（null なら読み手がショートハンドの文字列を読む）。 */
    private PropertySpec shorthand(String name, String expander, String... longhands) {
        return shorthand(name, expander, Invalidation.LAYOUT, longhands);
    }

    private PropertySpec paintShorthand(String name, String expander, String... longhands) {
        return shorthand(name, expander, Invalidation.PAINT, longhands);
    }

    private PropertySpec shorthand(String name, String expander, Invalidation inv, String... longhands) {
        boolean inherited = true;
        for (String l : longhands) {
            PropertySpec sub = table.get(l);
            if (sub == null) throw new IllegalStateException(name + " のロングハンド " + l + " が先に宣言されていない");
            inherited &= sub.inherited;
        }
        PropertySpec s = add(name, null, OTHER, inv);
        s.inherited = inherited;
        s.expander = expander;
        s.longhands.addAll(List.of(longhands));
        return s;
    }

    /** 別名（{@code -webkit-} 付きなど）: 値をそのまま 1 つのロングハンドへ渡す。 */
    private void paintAlias(String name, String target) {
        paintShorthand(name, "v -> Map.of(\"" + target + "\", v)", target).syntax("<'" + target + "'>");
    }
}
