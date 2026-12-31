package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.TypeRef;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 値定義の記法の型（BX-317A）: 1 つのコンポーネント値で決まる組み込みの型（{@code <length>}・{@code <color>} ほか）と、
 * 複数の値にわたる名前つきの生成規則（{@code <position>}・{@code <shadow>} ほか。CSS の各仕様の定義を写す）。
 * プロパティごとの文法は宣言の表 {@code PropertySpecs} にあり、ここは複数のプロパティが共有する部品だけを持つ。
 */
final class ValueTypes {
    private ValueTypes() {}

    /** 組み込みの型（1 つのコンポーネント値に合う）。 */
    static final Set<String> BUILTIN = Set.of("length", "percentage", "length-percentage", "number", "integer", "angle",
            "angle-percentage", "zero", "time", "resolution", "flex", "color", "url", "string", "custom-ident",
            "dashed-ident", "ident", "line-names", "any");

    private static final String[][] DEFINITIONS = {
            // CSS Values 4 §9.2
            {"position", "[ left | center | right | <length-percentage> ] [ top | center | bottom | <length-percentage> ]"
                    + " | [ [ left | right ] <length-percentage> ] && [ [ top | bottom ] <length-percentage> ]"
                    + " | [ left | center | right ] && [ top | center | bottom ]"
                    + " | left | center | right | top | bottom | <length-percentage>"},
            // CSS Backgrounds 3 §2.5（3 値の形を含む）
            {"bg-position", "[ left | center | right | <length-percentage> ] [ top | center | bottom | <length-percentage> ]"
                    + " | [ center | [ left | right ] <length-percentage>? ] && [ center | [ top | bottom ] <length-percentage>? ]"
                    + " | left | center | right | top | bottom | <length-percentage>"},
            {"bg-size", "[ <length-percentage [0,∞]> | auto ]{1,2} | cover | contain"},
            {"repeat-style", "repeat-x | repeat-y | [ repeat | space | round | no-repeat ]{1,2}"},
            {"bg-layer", "[ <image> | none ] || <bg-position> [ / <bg-size> ]? || <repeat-style> || [ scroll | fixed | local ]"
                    + " || <visual-box> || [ <visual-box> | border-area | text ]"},
            {"final-bg-layer", "[ <image> | none ] || <bg-position> [ / <bg-size> ]? || <repeat-style> || [ scroll | fixed | local ]"
                    + " || <visual-box> || [ <visual-box> | border-area | text ] || <color>"},
            // CSS Masking 1 §7.1（箱は <coord-box>、2 つ目は no-clip も。合成と読み方も層の成分。BX-325 ②）
            {"mask-layer", "[ <image> | none ] || <position> [ / <bg-size> ]? || <repeat-style> || <coord-box> || [ <coord-box> | no-clip ]"
                    + " || [ add | subtract | intersect | exclude ] || [ alpha | luminance | match-source ]"},
            {"coord-box", "<visual-box> | fill-box | stroke-box | view-box"},
            {"visual-box", "content-box | padding-box | border-box"},
            {"box", "<visual-box> | margin-box"},
            {"geometry-box", "<box> | fill-box | stroke-box | view-box"},
            {"line-width", "<length [0,∞]> | thin | medium | thick"},
            {"line-style", "none | hidden | dotted | dashed | solid | double | groove | ridge | inset | outset"},
            {"shadow", "<color>? && [ <length>{2} [ <length [0,∞]> <length>? ]? ] && inset?"},
            {"text-shadow", "<color>? && <length>{2} <length [0,∞]>?"},
            {"number-percentage", "<number [0,∞]> | <percentage [0,∞]>"},
            {"angle-zero", "<angle> | <zero>"},
            {"filter-function", "blur( <length [0,∞]>? ) | brightness( <number-percentage>? ) | contrast( <number-percentage>? )"
                    + " | drop-shadow( <color>? && [ <length>{2} <length [0,∞]>? ] ) | grayscale( <number-percentage>? )"
                    + " | hue-rotate( <angle-zero>? ) | invert( <number-percentage>? ) | opacity( <number-percentage>? )"
                    + " | saturate( <number-percentage>? ) | sepia( <number-percentage>? )"},
            {"filter-value-list", "[ <filter-function> | <url> ]+"},
            {"transform-function", "matrix( <number>#{6} ) | matrix3d( <number>#{16} )"
                    + " | translate( <length-percentage> [ , <length-percentage> ]? ) | translateX( <length-percentage> )"
                    + " | translateY( <length-percentage> ) | translateZ( <length> )"
                    + " | translate3d( <length-percentage> , <length-percentage> , <length> )"
                    + " | scale( [ <number> | <percentage> ] [ , [ <number> | <percentage> ] ]? )"
                    + " | scaleX( <number> | <percentage> ) | scaleY( <number> | <percentage> ) | scaleZ( <number> | <percentage> )"
                    + " | scale3d( [ <number> | <percentage> ]#{3} )"
                    + " | rotate( <angle-zero> ) | rotateX( <angle-zero> ) | rotateY( <angle-zero> ) | rotateZ( <angle-zero> )"
                    + " | rotate3d( <number> , <number> , <number> , <angle-zero> )"
                    + " | skew( <angle-zero> [ , <angle-zero> ]? ) | skewX( <angle-zero> ) | skewY( <angle-zero> )"
                    + " | perspective( <length [0,∞]> | none )"},
            {"fill-rule", "nonzero | evenodd"},
            {"shape-radius", "<length-percentage [0,∞]> | closest-side | farthest-side"},
            {"border-radius-value", "<length-percentage [0,∞]>{1,4} [ / <length-percentage [0,∞]>{1,4} ]?"},
            {"basic-shape", "inset( <length-percentage>{1,4} [ round <border-radius-value> ]? )"
                    + " | xywh( <length-percentage>{2} <length-percentage [0,∞]>{2} [ round <border-radius-value> ]? )"
                    + " | rect( [ <length-percentage> | auto ]{4} [ round <border-radius-value> ]? )"
                    + " | circle( <shape-radius>? [ at <position> ]? )"
                    + " | ellipse( <shape-radius>{0,2} [ at <position> ]? )"
                    + " | polygon( [ [ <fill-rule> || round <length-percentage [0,∞]> ] , ]? [ <length-percentage> <length-percentage> ]# )"
                    + " | path( [ <fill-rule> , ]? <string> ) | shape( <any>+ )"},
            // CSS Box Sizing 3・4（fit-content() と stretch は Sizing 4）
            {"size-keyword", "min-content | max-content | fit-content | fit-content( <length-percentage [0,∞]> )"
                    + " | stretch | -webkit-fill-available | -moz-available"},
            {"anchor-size-fn", "anchor-size( <any>* )"},
            {"anchor-fn", "anchor( <any>+ )"},
            // CSS Box Alignment 3
            {"baseline-position", "[ first | last ]? baseline"},
            {"overflow-position", "unsafe | safe"},
            {"self-position", "center | start | end | self-start | self-end | flex-start | flex-end | flow-start | flow-end"},
            {"content-position", "center | start | end | flex-start | flex-end | flow-start | flow-end"},
            {"content-distribution", "space-between | space-around | space-evenly | stretch"},
            // CSS Display 3 §2
            {"display-outside", "block | inline | run-in"},
            {"display-inside", "flow | flow-root | table | flex | grid | grid-lanes | ruby | math"},
            {"display-listitem", "<display-outside>? && [ flow | flow-root ]? && list-item"},
            {"display-internal", "table-row-group | table-header-group | table-footer-group | table-row | table-cell"
                    + " | table-column-group | table-column | table-caption | ruby-base | ruby-text | ruby-base-container"
                    + " | ruby-text-container"},
            // CSS Values 4 §7.4
            {"ratio", "<number [0,∞]> [ / <number [0,∞]> ]?"},
            // CSS Images 3・4（グラデーション）
            {"image", "<plain-image> | image-set( <image-set-option># ) | -webkit-image-set( <image-set-option># ) | light-dark( <any>+ )"},
            {"plain-image", "<url> | <gradient> | image( <color> ) | cross-fade( <any>+ ) | element( <any>+ ) | paint( <any>+ )"},
            // CSS Images 4 §2.3（入れ子の image-set() は書けない）
            {"image-set-option", "[ <plain-image> | <string> ] [ <resolution [0,∞]> || type( <string> ) ]?"},
            {"gradient", "linear-gradient( [ <linear-prefix> , ]? <color-stop-list> )"
                    + " | repeating-linear-gradient( [ <linear-prefix> , ]? <color-stop-list> )"
                    + " | radial-gradient( [ <radial-prefix> , ]? <color-stop-list> )"
                    + " | repeating-radial-gradient( [ <radial-prefix> , ]? <color-stop-list> )"
                    + " | conic-gradient( [ <conic-prefix> , ]? <angular-color-stop-list> )"
                    + " | repeating-conic-gradient( [ <conic-prefix> , ]? <angular-color-stop-list> )"
                    + " | -webkit-linear-gradient( <any>+ ) | -webkit-radial-gradient( <any>+ ) | -webkit-gradient( <any>+ )"
                    + " | -webkit-repeating-linear-gradient( <any>+ ) | -webkit-repeating-radial-gradient( <any>+ )"},
            {"linear-prefix", "[ <angle-zero> | to [ [ left | right ] || [ top | bottom ] ] ] || <color-interpolation-method>"},
            {"radial-prefix", "[ [ [ circle | ellipse ] || <radial-size> ]? [ at <position> ]? ]! || <color-interpolation-method>"},
            {"radial-size", "closest-corner | closest-side | farthest-corner | farthest-side | <length [0,∞]>"
                    + " | <length-percentage [0,∞]>{2}"},
            {"conic-prefix", "[ [ from <angle-zero> ]? [ at <position> ]? ]! || <color-interpolation-method>"},
            {"color-stop-list", "<linear-color-stop> [ , [ <length-percentage> , ]? <linear-color-stop> ]*"},
            {"linear-color-stop", "<color> <length-percentage>{0,2}"},
            {"angular-color-stop-list", "<angular-color-stop> [ , [ <angle-percentage> , ]? <angular-color-stop> ]*"},
            {"angular-color-stop", "<color> [ <angle-percentage> | <zero> ]{0,2}"},
            {"color-interpolation-method", "in [ srgb | srgb-linear | display-p3 | display-p3-linear | a98-rgb | prophoto-rgb"
                    + " | rec2020 | lab | oklab | xyz | xyz-d50 | xyz-d65"
                    + " | [ hsl | hwb | lch | oklch ] [ [ shorter | longer | increasing | decreasing ] hue ]? ]"},
            // CSS Grid 2 §7.2
            {"line-name-list", "[ <line-names> | repeat( [ <integer [1,∞]> | auto-fill ] , <line-names>+ ) ]+"},
            {"track-breadth", "<length-percentage [0,∞]> | <flex [0,∞]> | min-content | max-content | auto"},
            {"inflexible-breadth", "<length-percentage [0,∞]> | min-content | max-content | auto"},
            {"track-size", "<track-breadth> | minmax( <inflexible-breadth> , <track-breadth> )"
                    + " | fit-content( <length-percentage [0,∞]> )"},
            {"fixed-size", "<length-percentage [0,∞]> | minmax( <length-percentage [0,∞]> , <track-breadth> )"
                    + " | minmax( <inflexible-breadth> , <length-percentage [0,∞]> )"},
            {"track-list", "[ <line-names>? [ <track-size> | repeat( <integer [1,∞]> , [ <line-names>? <track-size> ]+"
                    + " <line-names>? ) ] ]+ <line-names>?"},
            {"fixed-track", "<line-names>? [ <fixed-size> | repeat( <integer [1,∞]> , [ <line-names>? <fixed-size> ]+"
                    + " <line-names>? ) ]"},
            {"auto-track-list", "<fixed-track>* <line-names>? repeat( [ auto-fill | auto-fit ] , [ <line-names>? <track-size> ]+"
                    + " <line-names>? ) <fixed-track>* <line-names>?"},
            {"explicit-track-list", "[ <line-names>? <track-size> ]+ <line-names>?"},
            {"grid-line", "auto | <custom-ident except span auto> | [ [ <integer [-∞,-1]> | <integer [1,∞]> ] && <custom-ident except span auto>? ]"
                    + " | [ span && [ <integer [1,∞]> || <custom-ident except span auto> ] ]"},
            // CSS Fonts 4 §3.1・§6.11
            {"generic-family", "serif | sans-serif | cursive | fantasy | monospace | system-ui | emoji | math | fangsong"
                    + " | ui-serif | ui-sans-serif | ui-monospace | ui-rounded"},
            {"family-ident", "<custom-ident except serif sans-serif cursive fantasy monospace system-ui emoji math fangsong"
                    + " ui-serif ui-sans-serif ui-monospace ui-rounded>"},
            {"font-variant-value", "[ common-ligatures | no-common-ligatures ] || [ discretionary-ligatures | no-discretionary-ligatures ]"
                    + " || [ historical-ligatures | no-historical-ligatures ] || [ contextual | no-contextual ]"
                    + " || [ small-caps | all-small-caps | petite-caps | all-petite-caps | unicase | titling-caps ]"
                    + " || stylistic( <custom-ident> ) || historical-forms || styleset( <custom-ident># )"
                    + " || character-variant( <custom-ident># ) || swash( <custom-ident> ) || ornaments( <custom-ident> )"
                    + " || annotation( <custom-ident> ) || [ lining-nums | oldstyle-nums ] || [ proportional-nums | tabular-nums ]"
                    + " || [ diagonal-fractions | stacked-fractions ] || ordinal || slashed-zero"
                    + " || [ jis78 | jis83 | jis90 | jis04 | simplified | traditional ] || [ full-width | proportional-width ]"
                    + " || ruby || [ sub | super ] || [ text | emoji | unicode ]"},
            {"font-width-css3", "normal | ultra-condensed | extra-condensed | condensed | semi-condensed | semi-expanded"
                    + " | expanded | extra-expanded | ultra-expanded"},
            // CSS Generated Content 3 §2・CSS Lists 3 §4
            {"content-list", "[ <string> | <image> | <counter> | open-quote | close-quote | no-open-quote | no-close-quote"
                    + " | contents | leader( <any>+ ) | target-counter( <any>+ ) | target-counters( <any>+ ) | target-text( <any>+ ) ]+"},
            {"counter", "counter( <custom-ident> [ , <counter-style> ]? ) | counters( <custom-ident> , <string> [ , <counter-style> ]? )"},
            {"counter-style", "<custom-ident except none> | symbols( <any>+ )"},
            // CSS Anchor Positioning 1 §3.1・§5.1
            {"position-area", "[ left | center | right | span-left | span-right | x-start | x-end | span-x-start | span-x-end"
                    + " | self-x-start | self-x-end | span-self-x-start | span-self-x-end | span-all ]"
                    + " || [ top | center | bottom | span-top | span-bottom | y-start | y-end | span-y-start | span-y-end"
                    + " | self-y-start | self-y-end | span-self-y-start | span-self-y-end | span-all ]"
                    + " | [ block-start | center | block-end | span-block-start | span-block-end | span-all ]"
                    + " || [ inline-start | center | inline-end | span-inline-start | span-inline-end | span-all ]"
                    + " | [ self-block-start | center | self-block-end | span-self-block-start | span-self-block-end | span-all ]"
                    + " || [ self-inline-start | center | self-inline-end | span-self-inline-start | span-self-inline-end | span-all ]"
                    + " | [ start | center | end | span-start | span-end | span-all ]{1,2}"
                    + " | [ self-start | center | self-end | span-self-start | span-self-end | span-all ]{1,2}"},
            {"try-tactic", "flip-block || flip-inline || flip-start || flip-x || flip-y"},
            {"counter-list", "[ <custom-ident except none> <integer>? ]+"},
            {"easing-function", "linear | ease | ease-in | ease-out | ease-in-out | step-start | step-end"
                    + " | cubic-bezier( <number [0,1]> , <number> , <number [0,1]> , <number> )"
                    + " | steps( <integer [2,∞]> , jump-none )"
                    + " | steps( <integer [1,∞]> [ , [ jump-start | jump-end | jump-both | start | end ] ]? )"
                    + " | linear( [ <number> && <percentage>{0,2} ]#{2,} )"},
    };

    private static final Map<String, ValueGrammar.Node> PRODUCTIONS = compile();

    private static Map<String, ValueGrammar.Node> compile() {
        Map<String, ValueGrammar.Node> out = new LinkedHashMap<>();
        for (String[] d : DEFINITIONS) {
            if (BUILTIN.contains(d[0]) || out.put(d[0], ValueGrammar.of(d[1]).root()) != null) {
                throw new IllegalStateException("生成規則の名前の重なり: " + d[0]);
            }
        }
        return Map.copyOf(out);
    }

    /** 名前つきの生成規則（組み込みの型なら null）。 */
    static ValueGrammar.Node production(String name) {
        return PRODUCTIONS.get(name);
    }

    /** 型の名前を知っているか（組み込み・生成規則）。 */
    static boolean known(String name) {
        return BUILTIN.contains(name) || PRODUCTIONS.containsKey(name);
    }

    /** 生成規則が参照する名前がどれも分かること（登録表の初期化で確かめる）。 */
    static void checkProductions() {
        for (String[] d : DEFINITIONS) PropertyRegistry.checkReferences(d[0], ValueGrammar.of(d[1]));
    }

    /** 組み込みの型 {@code t} に、コンポーネント値 {@code v} が合うか。 */
    static boolean one(TypeRef t, ComponentValue v) {
        Token tok = CssSyntax.tokenOf(v);
        String name = t.name();
        if (v instanceof CssSyntax.Function f && CssMath.isMathFunction(f.name())) return math(name, f);
        return switch (name) {
            case "length" -> tok != null && (isLength(tok) || isZero(tok)) && inRange(t, tok);
            case "percentage" -> tok != null && tok.is(Type.PERCENTAGE) && inRange(t, tok);
            case "length-percentage" -> tok != null && (isLength(tok) || isZero(tok) || tok.is(Type.PERCENTAGE)) && inRange(t, tok);
            case "number" -> tok != null && tok.is(Type.NUMBER) && inRange(t, tok);
            case "integer" -> tok != null && tok.is(Type.NUMBER) && tok.flag() && inRange(t, tok);
            case "zero" -> tok != null && isZero(tok);
            case "angle" -> tok != null && isUnit(tok, CssMath.ANGLE) && inRange(t, tok);
            case "angle-percentage" -> tok != null && (isUnit(tok, CssMath.ANGLE) || tok.is(Type.PERCENTAGE)) && inRange(t, tok);
            case "time" -> tok != null && isUnit(tok, CssMath.TIME) && inRange(t, tok);
            case "resolution" -> tok != null && isUnit(tok, CssMath.RESOLUTION) && inRange(t, tok);
            case "flex" -> tok != null && isUnit(tok, CssMath.FLEX) && inRange(t, tok);
            case "color" -> isColor(v, tok);
            case "line-names" -> isLineNames(v);
            case "url" -> isUrl(v, tok);
            case "string" -> tok != null && tok.is(Type.STRING);
            case "custom-ident" -> tok != null && tok.is(Type.IDENT) && isCustomIdent(tok.value(), t.except());
            case "dashed-ident" -> tok != null && tok.is(Type.IDENT) && tok.value().startsWith("--");
            case "ident" -> tok != null && tok.is(Type.IDENT);
            case "any" -> true;
            default -> throw new IllegalStateException("知らない型: <" + name + ">");
        };
    }

    private static boolean math(String type, CssSyntax.Function f) {
        return switch (type) {
            case "length" -> CssMath.matches(f, CssMath.LENGTH, -1);
            case "percentage" -> CssMath.matches(f, CssMath.PERCENT, -1);
            case "length-percentage" -> CssMath.matches(f, CssMath.LENGTH, CssMath.LENGTH);
            case "number", "integer" -> CssMath.matches(f, CssMath.NUMBER, -1);
            case "angle" -> CssMath.matches(f, CssMath.ANGLE, -1);
            case "angle-percentage" -> CssMath.matches(f, CssMath.ANGLE, CssMath.ANGLE);
            case "time" -> CssMath.matches(f, CssMath.TIME, -1);
            case "resolution" -> CssMath.matches(f, CssMath.RESOLUTION, -1);
            case "any" -> true;
            default -> false;
        };
    }

    private static boolean isLength(Token t) {
        return isUnit(t, CssMath.LENGTH);
    }

    private static boolean isUnit(Token t, int slot) {
        if (!t.is(Type.DIMENSION)) return false;
        CssUnits.Category c = CssUnits.categoryOf(t.unit());
        return c != null && c.ordinal() == slot;
    }

    /** 単位の無い 0（長さの文法は 0 だけを単位なしで受ける。CSS Values 4 §6.1）。 */
    private static boolean isZero(Token t) {
        return t.is(Type.NUMBER) && t.number() == 0;
    }

    private static boolean inRange(TypeRef t, Token tok) {
        double n = tok.number();
        return n >= t.min() && n <= t.max();
    }

    private static boolean isColor(ComponentValue v, Token tok) {
        if (tok != null && !(tok.is(Type.IDENT) || tok.is(Type.HASH))) return false;
        if (v instanceof CssSyntax.Block) return false;
        // 識別子の値は字句の中身そのもの（ red の先頭の空白は名前の一部で、色の名前ではない。ColorParser は前後の空白を除く）
        if (tok != null && tok.is(Type.IDENT) && (Character.isWhitespace(tok.value().charAt(0))
                || Character.isWhitespace(tok.value().charAt(tok.value().length() - 1)))) return false;
        if (tok != null) return tok.is(Type.HASH) ? ColorParser.isColor("#" + tok.value()) : ColorParser.isColor(tok.value());
        String css = CssSyntax.serialize(v);
        if (ColorParser.isColor(css)) return true;
        // 相対色の元の currentcolor は算出まで解けない。元を任意の色に置いて形だけ確かめる（CSS Color 5 §4.1）
        return v instanceof CssSyntax.Function && css.toLowerCase(java.util.Locale.ROOT).contains("currentcolor")
                && ColorParser.isColor(css.replaceAll("(?i)currentcolor", "black"));
    }

    private static boolean isUrl(ComponentValue v, Token tok) {
        if (tok != null) return tok.is(Type.URL);
        if (!(v instanceof CssSyntax.Function f) || !(f.is("url") || f.is("src"))) return false;
        ComponentValue[] args = ValueGrammar.withoutWhitespace(f.args());
        return args.length == 1 && CssSyntax.isToken(args[0], Type.STRING);
    }

    /** {@code <line-names>}: 角括弧の中に {@code span}・{@code auto} 以外の識別子を 0 個以上（CSS Grid 2 §7.2）。 */
    private static boolean isLineNames(ComponentValue v) {
        if (!(v instanceof CssSyntax.Block b) || b.open() != Type.LEFT_BRACKET) return false;
        for (ComponentValue c : ValueGrammar.withoutWhitespace(b.body())) {
            Token t = CssSyntax.tokenOf(c);
            if (t == null || !t.is(Type.IDENT) || !isCustomIdent(t.value(), Set.of("span", "auto"))) return false;
        }
        return true;
    }

    /** {@code <custom-ident>}: CSS 全域キーワードと {@code default}、文法が除く語を除いた識別子（CSS Values 4 §4.2）。 */
    static boolean isCustomIdent(String ident, Set<String> except) {
        String l = ident.toLowerCase(Locale.ROOT);
        return switch (l) {
            case "inherit", "initial", "unset", "revert", "revert-layer", "revert-rule", "default" -> false;
            default -> !except.contains(l);
        };
    }
}
