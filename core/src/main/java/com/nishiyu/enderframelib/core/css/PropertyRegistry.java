package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.CssKeywords;
import com.nishiyu.enderframelib.core.css.model.*;

import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.TextAlign;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;

/**
 * CSS プロパティの知識の唯一の出所（設計の軸 5）。
 *
 * 初期値・継承の有無・値の型・アニメーション可否・無効化種別（paint / layout）・
 * ショートハンドの展開を、プロパティごとにここで 1 回だけ宣言する。
 *
 * 何が壊れていたか: 以前は継承するプロパティ（{@code INHERITABLE_PROPS}）、
 * 再描画だけで済むプロパティ（{@code PAINT_ONLY_PROPS}）、ショートハンドの展開
 * （{@code expand*}）と「ショートハンドを宣言したら先行するロングハンドを消す」処理が
 * {@link StyleResolver} の別々の場所に書かれていて、プロパティを 1 つ足すたびに
 * 4 箇所を揃える必要があった。片方だけ直すと、例えば {@code flex} の後に書いた
 * {@code flex-grow} が先行ルールのものに負ける、といった食い違いが黙って起きる。
 *
 * <p>ここに無いプロパティも算出スタイルには残る（読み手がいれば効く）。扱いは
 * 「継承しない・初期値不明・変化したら再レイアウト」で、従来の既定と同じ。
 */
public final class PropertyRegistry {

    /** 値が変わったときに必要な無効化。 */
    public enum Invalidation {
        /** 寸法・配置・折り返しに効くので measure / layout からやり直す。 */
        LAYOUT,
        /** 既存の箱のまま描き直すだけで済む。 */
        PAINT
    }

    /** 値の型（算出値の解き方を選ぶための分類）。 */
    public enum ValueType {
        LENGTH, LENGTH_PERCENTAGE, NUMBER, INTEGER, COLOR, KEYWORD, TIME, STRING, LIST, OTHER
    }

    /**
     * 1 つのプロパティの宣言。
     *
     * @param initial   初期値。UA に依存して決まらないもの（{@code font-family} など）は null
     * @param longhands ショートハンドなら直下のロングハンド（宣言順）。ロングハンドなら空
     * @param expander  ショートハンドの値をロングハンドの値に分ける関数。null のショートハンドは
     *                  読み手がショートハンドの文字列を直接読む（{@code transition} など）
     * @param keywords  キーワードだけを値に取るプロパティの値の型（{@link CssKeywords} の enum）。そうでなければ null
     */
    public record Property(String name, String initial, boolean inherited, ValueType type,
                           boolean animatable, Invalidation invalidation,
                           List<String> longhands, Function<String, Map<String, String>> expander,
                           Class<? extends Enum<?>> keywords) {
        public boolean isShorthand() {
            return !longhands.isEmpty();
        }
    }

    private static final Map<String, Property> PROPERTIES = new LinkedHashMap<>();

    /**
     * 展開の順序。値は {@code putIfAbsent} で入るので、先に展開したものが勝つ。
     * {@code border} → {@code border-color} / {@code -width} / {@code -style} → {@code border-<辺>} の順は、
     * {@code border-color} の個別色が {@code border-top} の色より優先される従来の挙動を保つため。
     */
    private static final List<String> EXPANSION_ORDER = List.of(
            "margin", "padding",
            "grid-row-gap", "grid-column-gap", "gap", "grid-gap", "grid", "grid-template",
            "flex", "flex-flow", "overflow", "inset",
            "place-content", "place-items", "place-self", "container", "position-try",
            "contain-intrinsic-size", "contain-intrinsic-inline-size", "contain-intrinsic-block-size",
            "font", "list-style", "outline", "columns", "column-rule",
            "-webkit-background-clip", // background ショートハンドの background-clip: border-box より先に（先に入ったものが勝つ）
            "background",
            "border", "border-color", "border-width", "border-style",
            "border-top", "border-right", "border-bottom", "border-left", "border-radius",
            "-webkit-border-image", "border-image", "-webkit-text-stroke",
            "mask", "-webkit-mask", "-webkit-mask-image", "-webkit-mask-position", "-webkit-mask-size", "-webkit-mask-repeat",
            "-webkit-mask-origin", "-webkit-mask-clip", "-webkit-clip-path", "-webkit-backdrop-filter"
    );

    private static final String[] SIDES = {"top", "right", "bottom", "left"};

    static {
        // ---- 表示と位置
        layout("display", "inline", false, ValueType.KEYWORD, false);
        keyword("position", Position.class, Position.STATIC, false, Invalidation.LAYOUT);
        for (String side : SIDES) layout(side, "auto", false, ValueType.LENGTH_PERCENTAGE, true);
        shorthand("inset", Invalidation.LAYOUT, ShorthandExpanders::inset, "top", "right", "bottom", "left");
        keyword("float", CssKeywords.FloatSide.class, CssKeywords.FloatSide.NONE, false, Invalidation.LAYOUT);
        keyword("clear", CssKeywords.Clear.class, CssKeywords.Clear.NONE, false, Invalidation.LAYOUT);
        paint("z-index", "auto", false, ValueType.INTEGER, true);
        keyword("visibility", Visibility.class, Visibility.VISIBLE, true, Invalidation.PAINT);

        // ---- 箱の寸法
        for (String p : List.of("width", "height")) layout(p, "auto", false, ValueType.LENGTH_PERCENTAGE, true);
        for (String p : List.of("min-width", "min-height")) layout(p, "auto", false, ValueType.LENGTH_PERCENTAGE, true);
        for (String p : List.of("max-width", "max-height")) layout(p, "none", false, ValueType.LENGTH_PERCENTAGE, true);
        keyword("box-sizing", CssKeywords.BoxSizing.class, CssKeywords.BoxSizing.CONTENT_BOX, false, Invalidation.LAYOUT);
        layout("aspect-ratio", "auto", false, ValueType.OTHER, true);
        for (String box : List.of("margin", "padding")) {
            for (String side : SIDES) layout(box + "-" + side, "0", false, ValueType.LENGTH_PERCENTAGE, true);
        }
        shorthand("margin", Invalidation.LAYOUT, v -> ShorthandExpanders.box("margin", v),
                "margin-top", "margin-right", "margin-bottom", "margin-left");
        shorthand("padding", Invalidation.LAYOUT, v -> ShorthandExpanders.box("padding", v),
                "padding-top", "padding-right", "padding-bottom", "padding-left");

        // ---- ボーダー
        for (String side : SIDES) {
            layout("border-" + side + "-width", "medium", false, ValueType.LENGTH, true);
            // border-style が none なら幅は 0 になるので、スタイルの変化も寸法に効く
            keyword("border-" + side + "-style", BorderStyle.class, BorderStyle.NONE, false, Invalidation.LAYOUT);
            paint("border-" + side + "-color", "currentcolor", false, ValueType.COLOR, true);
            shorthand("border-" + side, Invalidation.LAYOUT, ShorthandExpanders.borderSide(side),
                    "border-" + side + "-width", "border-" + side + "-style", "border-" + side + "-color");
        }
        shorthand("border-width", Invalidation.LAYOUT, v -> ShorthandExpanders.boxSuffixed("border", "width", v),
                "border-top-width", "border-right-width", "border-bottom-width", "border-left-width");
        shorthand("border-style", Invalidation.LAYOUT, v -> ShorthandExpanders.boxSuffixed("border", "style", v),
                "border-top-style", "border-right-style", "border-bottom-style", "border-left-style");
        shorthand("border-color", Invalidation.PAINT, v -> ShorthandExpanders.boxSuffixed("border", "color", v),
                "border-top-color", "border-right-color", "border-bottom-color", "border-left-color");
        // border はロングハンドではなく辺ごとのショートハンドへ展開する（辺のショートハンドがさらに展開する）
        shorthand("border", Invalidation.LAYOUT, ShorthandExpanders::border,
                "border-top", "border-right", "border-bottom", "border-left",
                "border-width", "border-style", "border-color");
        for (String corner : List.of("top-left", "top-right", "bottom-right", "bottom-left")) {
            paint("border-" + corner + "-radius", "0", false, ValueType.LENGTH_PERCENTAGE, true);
        }
        shorthand("border-radius", Invalidation.PAINT, ShorthandExpanders::borderRadius,
                "border-top-left-radius", "border-top-right-radius",
                "border-bottom-right-radius", "border-bottom-left-radius");
        paint("outline-color", "currentcolor", false, ValueType.COLOR, true);
        keyword("outline-style", BorderStyle.class, BorderStyle.NONE, false, Invalidation.PAINT);
        paint("outline-width", "medium", false, ValueType.LENGTH, true);
        paint("outline-offset", "0", false, ValueType.LENGTH, true);
        shorthand("outline", Invalidation.PAINT, ShorthandExpanders::outline,
                "outline-width", "outline-style", "outline-color");

        // ---- overflow
        keyword("overflow-x", Overflow.class, Overflow.VISIBLE, false, Invalidation.LAYOUT);
        keyword("overflow-y", Overflow.class, Overflow.VISIBLE, false, Invalidation.LAYOUT);
        shorthand("overflow", Invalidation.LAYOUT, ShorthandExpanders::overflow, "overflow-x", "overflow-y");
        keyword("scrollbar-width", CssKeywords.ScrollbarWidth.class, CssKeywords.ScrollbarWidth.AUTO, false, Invalidation.LAYOUT);

        // ---- flex
        keyword("flex-direction", CssKeywords.FlexDirection.class, CssKeywords.FlexDirection.ROW, false, Invalidation.LAYOUT);
        keyword("flex-wrap", CssKeywords.FlexWrap.class, CssKeywords.FlexWrap.NOWRAP, false, Invalidation.LAYOUT);
        shorthand("flex-flow", Invalidation.LAYOUT, ShorthandExpanders::flexFlow, "flex-direction", "flex-wrap");
        layout("flex-grow", "0", false, ValueType.NUMBER, true);
        layout("flex-shrink", "1", false, ValueType.NUMBER, true);
        layout("flex-basis", "auto", false, ValueType.LENGTH_PERCENTAGE, true);
        shorthand("flex", Invalidation.LAYOUT, ShorthandExpanders::flex, "flex-grow", "flex-shrink", "flex-basis");
        layout("order", "0", false, ValueType.INTEGER, true);

        // ---- 揃え（box alignment）
        keyword("justify-content", CssKeywords.Alignment.class, CssKeywords.Alignment.NORMAL, false, Invalidation.LAYOUT);
        keyword("align-content", CssKeywords.Alignment.class, CssKeywords.Alignment.NORMAL, false, Invalidation.LAYOUT);
        keyword("justify-items", CssKeywords.Alignment.class, CssKeywords.Alignment.LEGACY, false, Invalidation.LAYOUT);
        keyword("align-items", CssKeywords.Alignment.class, CssKeywords.Alignment.NORMAL, false, Invalidation.LAYOUT);
        keyword("justify-self", CssKeywords.Alignment.class, CssKeywords.Alignment.AUTO, false, Invalidation.LAYOUT);
        keyword("align-self", CssKeywords.Alignment.class, CssKeywords.Alignment.AUTO, false, Invalidation.LAYOUT);
        shorthand("place-content", Invalidation.LAYOUT, v -> ShorthandExpanders.pair("align-content", "justify-content", v),
                "align-content", "justify-content");
        shorthand("place-items", Invalidation.LAYOUT, v -> ShorthandExpanders.pair("align-items", "justify-items", v),
                "align-items", "justify-items");
        shorthand("place-self", Invalidation.LAYOUT, v -> ShorthandExpanders.pair("align-self", "justify-self", v),
                "align-self", "justify-self");
        layout("row-gap", "normal", false, ValueType.LENGTH_PERCENTAGE, true);
        layout("column-gap", "normal", false, ValueType.LENGTH_PERCENTAGE, true);
        shorthand("gap", Invalidation.LAYOUT, ShorthandExpanders::gap, "row-gap", "column-gap");
        // 旧名の別名。gap が無いときだけ効く（展開順で gap が先に入る）
        shorthand("grid-gap", Invalidation.LAYOUT, ShorthandExpanders::gap, "row-gap", "column-gap");
        shorthand("grid-row-gap", Invalidation.LAYOUT, v -> Map.of("row-gap", v.trim()), "row-gap");
        shorthand("grid-column-gap", Invalidation.LAYOUT, v -> Map.of("column-gap", v.trim()), "column-gap");

        // ---- 段組（multicol）
        layout("column-count", "auto", false, ValueType.INTEGER, true);
        layout("column-width", "auto", false, ValueType.LENGTH, true);
        shorthand("columns", Invalidation.LAYOUT, ShorthandExpanders::columns, "column-width", "column-count");
        layout("column-fill", "balance", false, ValueType.KEYWORD, false);
        layout("column-span", "none", false, ValueType.KEYWORD, false);
        paint("column-rule-color", "currentcolor", false, ValueType.COLOR, true);
        keyword("column-rule-style", BorderStyle.class, BorderStyle.NONE, false, Invalidation.LAYOUT);
        layout("column-rule-width", "medium", false, ValueType.LENGTH, true);
        shorthand("column-rule", Invalidation.LAYOUT, ShorthandExpanders::columnRule,
                "column-rule-width", "column-rule-style", "column-rule-color");

        // ---- grid
        // grid-column / grid-row / grid-area は展開せず、GridLayoutEngine がロングハンド → ショートハンドの順に直接読む
        for (String p : List.of("grid-template-columns", "grid-template-rows", "grid-template-areas")) {
            layout(p, "none", false, ValueType.LIST, true);
        }
        layout("grid-auto-columns", "auto", false, ValueType.LIST, true);
        layout("grid-auto-rows", "auto", false, ValueType.LIST, true);
        layout("grid-auto-flow", "row", false, ValueType.KEYWORD, false);
        shorthand("grid-template", Invalidation.LAYOUT, ShorthandExpanders::gridTemplate,
                "grid-template-rows", "grid-template-columns", "grid-template-areas");
        shorthand("grid", Invalidation.LAYOUT, ShorthandExpanders::grid,
                "grid-template-rows", "grid-template-columns", "grid-template-areas",
                "grid-auto-rows", "grid-auto-columns", "grid-auto-flow");
        for (String p : List.of("grid-column-start", "grid-column-end", "grid-row-start", "grid-row-end",
                "grid-column", "grid-row", "grid-area")) {
            layout(p, "auto", false, ValueType.OTHER, false);
        }

        // ---- 表・リスト
        keyword("table-layout", CssKeywords.TableLayout.class, CssKeywords.TableLayout.AUTO, false, Invalidation.LAYOUT);
        keyword("border-collapse", CssKeywords.BorderCollapse.class, CssKeywords.BorderCollapse.SEPARATE, true, Invalidation.LAYOUT);
        layout("border-spacing", "0", true, ValueType.LENGTH, true);
        keyword("caption-side", CssKeywords.CaptionSide.class, CssKeywords.CaptionSide.TOP, true, Invalidation.LAYOUT);
        paint("empty-cells", "show", true, ValueType.KEYWORD, false);
        layout("list-style-type", "disc", true, ValueType.OTHER, false);
        keyword("list-style-position", CssKeywords.ListStylePosition.class, CssKeywords.ListStylePosition.OUTSIDE, true, Invalidation.LAYOUT);
        layout("list-style-image", "none", true, ValueType.OTHER, false);
        shorthand("list-style", Invalidation.LAYOUT, ShorthandExpanders::listStyle,
                "list-style-type", "list-style-position", "list-style-image");

        // ---- テキストとフォント
        layout("font-family", null, true, ValueType.LIST, false);
        layout("font-size", "medium", true, ValueType.LENGTH_PERCENTAGE, true);
        layout("font-weight", "normal", true, ValueType.OTHER, true);
        keyword("font-style", CssKeywords.FontStyle.class, CssKeywords.FontStyle.NORMAL, true, Invalidation.LAYOUT);
        layout("font-variant", "normal", true, ValueType.KEYWORD, false);
        layout("font-kerning", "auto", true, ValueType.KEYWORD, false);
        layout("line-height", "normal", true, ValueType.OTHER, true);
        shorthand("font", Invalidation.LAYOUT, ShorthandExpanders::font,
                "font-style", "font-variant", "font-weight", "font-size", "line-height", "font-family");
        layout("letter-spacing", "normal", true, ValueType.LENGTH, true);
        layout("word-spacing", "normal", true, ValueType.LENGTH, true);
        layout("text-indent", "0", true, ValueType.LENGTH_PERCENTAGE, true);
        keyword("text-align", TextAlign.class, TextAlign.START, true, Invalidation.LAYOUT);
        // 最終行の揃えと両端揃えの機会（CSS Text 3 §7.2・§7.4）
        layout("text-align-last", "auto", true, ValueType.KEYWORD, false);
        layout("text-justify", "auto", true, ValueType.KEYWORD, false);
        // tab の幅（空白の幅の倍数か長さ。CSS Text 3 §4.2）
        layout("tab-size", "8", true, ValueType.OTHER, false);
        // 行の長さを揃える折り返し（CSS Text 4 §6.1）。text-wrap はショートハンドだが、balance かどうかだけを読む
        layout("text-wrap", "wrap", true, ValueType.OTHER, false);
        layout("text-wrap-style", "auto", true, ValueType.KEYWORD, false);
        keyword("text-transform", CssKeywords.TextTransform.class, CssKeywords.TextTransform.NONE, true, Invalidation.LAYOUT);
        layout("white-space", "normal", true, ValueType.KEYWORD, false);
        layout("word-break", "normal", true, ValueType.KEYWORD, false);
        keyword("overflow-wrap", CssKeywords.OverflowWrap.class, CssKeywords.OverflowWrap.NORMAL, true, Invalidation.LAYOUT);
        layout("direction", "ltr", true, ValueType.KEYWORD, false);
        layout("vertical-align", "baseline", false, ValueType.LENGTH_PERCENTAGE, true);
        keyword("text-overflow", CssKeywords.TextOverflow.class, CssKeywords.TextOverflow.CLIP, false, Invalidation.LAYOUT);
        paint("color", "black", true, ValueType.COLOR, true);
        // フォームコントロールの強調色（CSS UI 4 §6.1）。auto は UA の既定の色
        paint("accent-color", "auto", true, ValueType.OTHER, false);
        // フォームコントロールの見た目（CSS UI 4 §7.1）。none 以外なら UA の部品の見た目で描く。-webkit- 付きは別名
        layout("appearance", "none", false, ValueType.KEYWORD, false);
        shorthand("-webkit-appearance", Invalidation.LAYOUT, v -> Map.of("appearance", v), "appearance");
        // CSS では text-decoration は継承しないが、装飾は子孫のテキストに伝播して描かれる。
        // 伝播の仕組みが無いので、ここでは継承で代用している（描画が子のテキストノードで読む）。
        paint("text-decoration", "none", true, ValueType.OTHER, false);
        paint("text-shadow", "none", true, ValueType.LIST, true);
        // 文字の縁取り（輪郭の上に中心を置いた帯）。描画側が SDF（符号付き距離場）の字形から描く
        paint("-webkit-text-stroke-width", "0", true, ValueType.OTHER, false);
        paint("-webkit-text-stroke-color", "currentcolor", true, ValueType.OTHER, false);
        shorthand("-webkit-text-stroke", Invalidation.PAINT, ShorthandExpanders::textStroke,
                "-webkit-text-stroke-width", "-webkit-text-stroke-color");

        // ---- containment（箱の中身が外へ及ぶ範囲を限る。再レイアウト境界になる）
        layout("contain", "none", false, ValueType.LIST, false);
        keyword("content-visibility", CssKeywords.ContentVisibility.class, CssKeywords.ContentVisibility.VISIBLE, false, Invalidation.LAYOUT);
        layout("contain-intrinsic-width", "none", false, ValueType.OTHER, true);
        layout("contain-intrinsic-height", "none", false, ValueType.OTHER, true);
        shorthand("contain-intrinsic-inline-size", Invalidation.LAYOUT,
                v -> Map.of("contain-intrinsic-width", v.trim()), "contain-intrinsic-width");
        shorthand("contain-intrinsic-block-size", Invalidation.LAYOUT,
                v -> Map.of("contain-intrinsic-height", v.trim()), "contain-intrinsic-height");
        shorthand("contain-intrinsic-size", Invalidation.LAYOUT,
                ShorthandExpanders::containIntrinsicSize,
                "contain-intrinsic-width", "contain-intrinsic-height");

        // ---- コンテナクエリ（container-type は寸法の算出に効く: size containment がある）
        keyword("container-type", CssKeywords.ContainerType.class, CssKeywords.ContainerType.NORMAL, false, Invalidation.LAYOUT);
        layout("container-name", "none", false, ValueType.LIST, false);
        // ---- Anchor Positioning（anchor-name はアンカーの名前の一覧、position-anchor は使うアンカーの名前）。再レイアウトを要する
        layout("anchor-name", "none", false, ValueType.LIST, false);
        layout("position-anchor", "auto", false, ValueType.STRING, false);
        layout("position-area", "none", false, ValueType.STRING, false);
        layout("position-try-fallbacks", "none", false, ValueType.LIST, false);
        layout("position-try-order", "normal", false, ValueType.KEYWORD, false);
        shorthand("position-try", Invalidation.LAYOUT, ShorthandExpanders::positionTry,
                "position-try-order", "position-try-fallbacks");
        shorthand("container", Invalidation.LAYOUT, ShorthandExpanders::container, "container-name", "container-type");

        // ---- 生成内容・置換要素
        layout("content", "normal", false, ValueType.STRING, false);
        // 引用符の組（open-quote / close-quote が入れ子の深さで選ぶ。auto は既定の “ ” ‘ ’。CSS Generated Content 3 §2.1）
        layout("quotes", "auto", true, ValueType.OTHER, false);
        for (String p : List.of("counter-reset", "counter-increment", "counter-set")) {
            layout(p, "none", false, ValueType.LIST, false);
        }
        layout("src", null, false, ValueType.STRING, false);
        layout("object-fit", "fill", false, ValueType.KEYWORD, false);
        paint("object-position", "50% 50%", false, ValueType.LIST, true);

        // ---- 描画
        paint("background-color", "transparent", false, ValueType.COLOR, true);
        paint("background-image", "none", false, ValueType.LIST, false);
        paint("background-position", "0% 0%", false, ValueType.LIST, true);
        paint("background-size", "auto", false, ValueType.LIST, true);
        paint("background-repeat", "repeat", false, ValueType.LIST, false);
        paint("background-clip", "border-box", false, ValueType.LIST, false);
        paint("background-origin", "padding-box", false, ValueType.LIST, false);
        paint("background-attachment", "scroll", false, ValueType.LIST, false);
        shorthand("background", Invalidation.PAINT, ShorthandExpanders::background,
                "background-color", "background-image", "background-position", "background-size",
                "background-repeat", "background-clip", "background-origin", "background-attachment");
        paint("box-shadow", "none", false, ValueType.LIST, true);
        // 9 分割の枠画像（9-slice）。見た目は PaintOrder 前の BorderImagePainter が 9 枚の画像の項目にする
        paint("border-image-source", "none", false, ValueType.OTHER, false);
        paint("border-image-slice", "100%", false, ValueType.LIST, false);
        paint("border-image-width", "1", false, ValueType.LIST, false);
        paint("border-image-outset", "0", false, ValueType.LIST, false);
        paint("border-image-repeat", "stretch", false, ValueType.LIST, false);
        shorthand("border-image", Invalidation.PAINT, ShorthandExpanders::borderImage,
                "border-image-source", "border-image-slice", "border-image-width", "border-image-outset", "border-image-repeat");
        shorthand("-webkit-border-image", Invalidation.PAINT, ShorthandExpanders::borderImage,
                "border-image-source", "border-image-slice", "border-image-width", "border-image-outset", "border-image-repeat");
        paint("opacity", "1", false, ValueType.NUMBER, true);
        paint("transform", "none", false, ValueType.LIST, true);
        paint("transform-origin", "50% 50%", false, ValueType.LIST, true);
        // 個別変形プロパティ・書字方向・段区切り。以前は未登録（添字なし）で、名前で引く遠回りの経路を通っていた
        layout("rotate", "none", false, ValueType.OTHER, false);
        layout("translate", "none", false, ValueType.OTHER, false);
        layout("scale", "none", false, ValueType.OTHER, false);
        layout("writing-mode", "horizontal-tb", true, ValueType.KEYWORD, false);
        layout("text-orientation", "mixed", true, ValueType.KEYWORD, false);
        layout("break-inside", "auto", false, ValueType.KEYWORD, false);
        layout("perspective", "none", false, ValueType.OTHER, false);
        paint("filter", "none", false, ValueType.LIST, true);
        paint("mix-blend-mode", "normal", false, ValueType.KEYWORD, false);
        keyword("isolation", CssKeywords.Isolation.class, CssKeywords.Isolation.AUTO, false, Invalidation.PAINT);
        // クリップ・マスク・背景のフィルター。どれもスタッキングコンテキストを作り、レイヤーに描いて合成する（LayerCompositor）
        paint("clip-path", "none", false, ValueType.OTHER, true);
        paint("backdrop-filter", "none", false, ValueType.LIST, true);
        paint("mask-image", "none", false, ValueType.LIST, false);
        paint("mask-position", "0% 0%", false, ValueType.LIST, false);
        paint("mask-size", "auto", false, ValueType.LIST, false);
        paint("mask-repeat", "repeat", false, ValueType.LIST, false);
        paint("mask-origin", "border-box", false, ValueType.LIST, false);
        paint("mask-clip", "border-box", false, ValueType.LIST, false);
        paint("mask-mode", "match-source", false, ValueType.LIST, false);
        paint("mask-composite", "add", false, ValueType.LIST, false);
        shorthand("mask", Invalidation.PAINT, ShorthandExpanders::mask,
                "mask-image", "mask-position", "mask-size", "mask-repeat", "mask-origin", "mask-clip");
        // -webkit- 付きは別名（広く使われている）
        shorthand("-webkit-background-clip", Invalidation.PAINT, v -> Map.of("background-clip", v), "background-clip");
        shorthand("-webkit-clip-path", Invalidation.PAINT, v -> Map.of("clip-path", v), "clip-path");
        shorthand("-webkit-backdrop-filter", Invalidation.PAINT, v -> Map.of("backdrop-filter", v), "backdrop-filter");
        shorthand("-webkit-mask", Invalidation.PAINT, ShorthandExpanders::mask,
                "mask-image", "mask-position", "mask-size", "mask-repeat", "mask-origin", "mask-clip");
        shorthand("-webkit-mask-image", Invalidation.PAINT, v -> Map.of("mask-image", v), "mask-image");
        shorthand("-webkit-mask-position", Invalidation.PAINT, v -> Map.of("mask-position", v), "mask-position");
        shorthand("-webkit-mask-size", Invalidation.PAINT, v -> Map.of("mask-size", v), "mask-size");
        shorthand("-webkit-mask-repeat", Invalidation.PAINT, v -> Map.of("mask-repeat", v), "mask-repeat");
        shorthand("-webkit-mask-origin", Invalidation.PAINT, v -> Map.of("mask-origin", v), "mask-origin");
        shorthand("-webkit-mask-clip", Invalidation.PAINT, v -> Map.of("mask-clip", v), "mask-clip");
        paint("cursor", "auto", true, ValueType.OTHER, false);
        keyword("pointer-events", CssKeywords.PointerEvents.class, CssKeywords.PointerEvents.AUTO, true, Invalidation.PAINT);
        paint("user-select", "auto", false, ValueType.KEYWORD, false);
        paint("scroll-behavior", "auto", false, ValueType.KEYWORD, false); // CSSOM View §13: プログラムからのスクロールを減速して進めるか（SmoothScrolls）

        // ---- トランジション・アニメーション（読み手がショートハンドとロングハンドを両方読む）
        paint("transition-property", "all", false, ValueType.LIST, false);
        paint("transition-duration", "0s", false, ValueType.TIME, false);
        paint("transition-delay", "0s", false, ValueType.TIME, false);
        paint("transition-timing-function", "ease", false, ValueType.LIST, false);
        shorthand("transition", Invalidation.PAINT, null,
                "transition-property", "transition-duration", "transition-delay", "transition-timing-function");
        paint("animation-name", "none", false, ValueType.LIST, false);
        paint("animation-duration", "0s", false, ValueType.TIME, false);
        paint("animation-delay", "0s", false, ValueType.TIME, false);
        paint("animation-timing-function", "ease", false, ValueType.LIST, false);
        paint("animation-iteration-count", "1", false, ValueType.LIST, false);
        paint("animation-direction", "normal", false, ValueType.LIST, false);
        paint("animation-fill-mode", "none", false, ValueType.LIST, false);
        shorthand("animation", Invalidation.PAINT, null,
                "animation-name", "animation-duration", "animation-delay", "animation-timing-function",
                "animation-iteration-count", "animation-direction", "animation-fill-mode");
    }

    private PropertyRegistry() {}

    private static void layout(String name, String initial, boolean inherited, ValueType type, boolean animatable) {
        register(new Property(name, initial, inherited, type, animatable, Invalidation.LAYOUT, List.of(), null, null));
    }

    /** キーワードだけを値に取るプロパティ。値の型と初期値を enum で宣言する（アニメーションしない）。 */
    private static <E extends Enum<E> & CssKeywords.Keyword> void keyword(String name, Class<E> type, E initial,
                                                                       boolean inherited, Invalidation invalidation) {
        register(new Property(name, initial.cssName(), inherited, ValueType.KEYWORD, false, invalidation, List.of(), null, type));
    }

    private static void paint(String name, String initial, boolean inherited, ValueType type, boolean animatable) {
        register(new Property(name, initial, inherited, type, animatable, Invalidation.PAINT, List.of(), null, null));
    }

    private static void shorthand(String name, Invalidation invalidation,
                                  Function<String, Map<String, String>> expander, String... longhands) {
        boolean inherited = true;
        for (String l : longhands) inherited &= PROPERTIES.get(l).inherited();
        register(new Property(name, null, inherited, ValueType.OTHER, false, invalidation, List.of(longhands), expander, null));
    }

    private static void register(Property p) {
        if (PROPERTIES.put(p.name(), p) != null) {
            throw new IllegalStateException("プロパティの二重登録: " + p.name());
        }
    }

    /** 登録済みのプロパティ。未登録なら null。 */
    public static Property get(String name) {
        return PROPERTIES.get(name);
    }

    public static Collection<Property> all() {
        return Collections.unmodifiableCollection(PROPERTIES.values());
    }

    /** 継承するプロパティか。未登録のものは継承しない。 */
    public static boolean isInherited(String name) {
        Property p = PROPERTIES.get(name);
        return p != null && p.inherited();
    }

    /**
     * 値の変化が再描画だけで済むか。未登録のものは再レイアウトが要るとみなす
     * （効くかどうか分からない値で寸法を古いままにしないため）。
     */
    public static boolean isPaintOnly(String name) {
        Property p = PROPERTIES.get(name);
        return p != null && p.invalidation() == Invalidation.PAINT;
    }

    /** キーワードだけを値に取るプロパティの初期値（型つき）。そのプロパティが {@code type} で宣言されていなければ例外。 */
    public static <E extends Enum<E> & CssKeywords.Keyword> E initialKeyword(String name, Class<E> type) {
        Property p = PROPERTIES.get(name);
        if (p == null || p.keywords() != type) {
            throw new IllegalArgumentException(name + " は " + type.getSimpleName() + " のキーワードではありません");
        }
        return CssKeywords.parse(type, p.initial());
    }

    /** 初期値。未登録か UA 依存なら null。 */
    public static String initialValue(String name) {
        Property p = PROPERTIES.get(name);
        return p != null ? p.initial() : null;
    }

    /**
     * ショートハンドが最終的に設定するプロパティすべて（入れ子のショートハンドを含む）。
     * カスケードで「後のショートハンドが先のロングハンドを上書きする」のに使う。
     */
    public static Set<String> subproperties(String shorthand) {
        Set<String> cached = SUBPROPERTIES.get(shorthand);
        return cached != null ? cached : Set.of();
    }

    /** カスケードが宣言ごとに引くので、登録の直後に 1 回だけ閉包を作っておく。 */
    private static final Map<String, Set<String>> SUBPROPERTIES = buildSubproperties();

    private static Map<String, Set<String>> buildSubproperties() {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        for (Property p : PROPERTIES.values()) {
            if (!p.isShorthand()) continue;
            Set<String> subs = new LinkedHashSet<>();
            collectSubproperties(p.name(), subs);
            out.put(p.name(), Collections.unmodifiableSet(subs));
        }
        return out;
    }

    private static void collectSubproperties(String name, Set<String> out) {
        Property p = PROPERTIES.get(name);
        if (p == null) return;
        for (String l : p.longhands()) {
            if (out.add(l)) collectSubproperties(l, out);
        }
    }

    /** {@code all} が触るプロパティ（ロングハンドすべて。{@code direction} は CSS の規定どおり除く）。 */
    public static List<String> allLonghands() {
        List<String> out = new ArrayList<>();
        for (Property p : PROPERTIES.values()) {
            if (!p.isShorthand() && !"direction".equals(p.name())) out.add(p.name());
        }
        return out;
    }

    /**
     * 算出スタイルのショートハンドをロングハンドへ展開する（{@code putIfAbsent} なので
     * 既にあるロングハンドが優先）。値が CSS 全域キーワードなら全ロングハンドに同じキーワードを配る。
     * 値に書かれなかったロングハンドは初期値に戻す。{@code var()} を置き換えた結果が解釈できなければ
     * ロングハンドはすべて {@code unset}（CSS Variables 1 §3.1 の「算出時に無効」）。
     *
     * 何が壊れていたか: 以前は書かれなかったロングハンドを入れなかったので、継承するロングハンドが
     * 親の値のまま残り得た。{@code var()} が無効なショートハンドはロングハンドが 1 つも入らなかった。
     */
    /** 展開の順（入れ子のショートハンドが先）。{@link ShorthandPlan} が添字の表を組むのに使う。 */
    static List<String> expansionOrder() {
        return EXPANSION_ORDER;
    }

    /**
     * 算出スタイルのショートハンドをロングハンドへ展開する（{@code putIfAbsent} なので
     * 既にあるロングハンドが優先）。値が CSS 全域キーワードなら全ロングハンドに同じキーワードを配る。
     * 値に書かれなかったロングハンドは初期値に戻す。{@code var()} を置き換えた結果が解釈できなければ
     * ロングハンドはすべて {@code unset}（CSS Variables 1 §3.1 の「算出時に無効」）。
     *
     * 何が壊れていたか: 以前は書かれなかったロングハンドを入れなかったので、継承するロングハンドが
     * 親の値のまま残り得た。{@code var()} が無効なショートハンドはロングハンドが 1 つも入らなかった。
     *
     * 実際の展開は {@link ShorthandPlan}（添字の表と、（ショートハンド, 値）ごとに覚えた展開結果）が行う。
     * 作業表（{@link StyleTable}）なら配列を直接読み書きし、素のマップは作業表に写して展開して書き戻す。
     */
    public static void expandShorthands(Map<String, String> style) {
        if (style instanceof StyleTable table) {
            ShorthandPlan.expand(table);
            return;
        }
        StyleTable table = StyleTable.copyOf(style);
        ShorthandPlan.expand(table);
        for (Map.Entry<String, String> e : table.entrySet()) style.putIfAbsent(e.getKey(), e.getValue());
    }
}
