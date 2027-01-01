package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.api.cssom.CSSStyleDeclaration;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * {@code getComputedStyle()} の読み取り専用の宣言。値は算出値で、{@code width} / {@code height} と余白だけは
 * レイアウト済みなら使用値（解決値）の px を返す（CSSOM §6.7.2 の解決値に当たる）。書き込みは
 * {@code NoModificationAllowedError}。
 *
 * <p>列挙（{@code length}・{@code item}）は対応する全部のロングハンドを名前の順に並べ、続けてカスタムプロパティ
 * （CSSOM §6.7.2: 算出スタイルの宣言は宣言の有無に依らない）。誰も指定していないロングハンドは初期値を返す。</p>
 *
 * <p>補間の途中（遷移・キーフレーム）の要素は、描画の側で補間するプロパティ（{@code transform}・{@code opacity}・{@code color}・
 * {@code background-color}）もその時刻の値を返す（CSS Animations 1 §3・CSS Transitions 1 §2 の算出値。変形は {@code matrix(…)}）。値は
 * 境界の矩形と同じ曲線・同じ時刻（{@link LayoutQuery#moving}）。</p>
 */
final class ComputedStyleDeclaration implements CSSStyleDeclaration {

    // LiveComputedStyle は item ごとに宣言を取り直す。登録表で決まる名前の順だけは全要素で共有する。
    private static final List<String> LONGHANDS = List.copyOf(sortedLonghands());

    private static List<String> sortedLonghands() {
        List<String> names = PropertyRegistry.allLonghands();
        names.sort(null);
        return names;
    }

    @Nullable
    private final Style style;
    @Nullable
    private final HtmlNode node;
    /** 使用値の寸法と補間の途中の値の問い先（要るプロパティを読むまで聞かない）。 */
    @Nullable
    private final LayoutQuery query;

    ComputedStyleDeclaration(@Nullable ComputedStyle style, @Nullable HtmlNode node, @Nullable LayoutQuery query) {
        this.style = style != null ? style.typed() : null;
        this.node = node;
        this.query = query;
    }

    @Override
    public String getCssText() {
        if (style == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String name : LONGHANDS) {
            sb.append(name).append(": ").append(getPropertyValue(name)).append("; ");
        }
        return sb.toString().trim();
    }

    @Override
    public void setCssText(String cssText) {
        throw readOnly();
    }

    @Override
    public int getLength() {
        if (style == null) return 0;
        int length = LONGHANDS.size();
        if (style.custom == null) return length;
        if (style.custom.hasOnlyCustom()) return length + style.custom.size();
        for (String name : style.custom.asMap().keySet()) if (name.startsWith("--")) length++;
        return length;
    }

    @Nullable
    @Override
    public String item(int index) {
        if (style == null || index < 0) return null;
        if (index < LONGHANDS.size()) return LONGHANDS.get(index);
        // ロングハンドの後に、その時点のカスタムプロパティだけを宣言順で返す。
        if (style.custom == null) return null;
        int offset = index - LONGHANDS.size();
        for (String name : style.custom.asMap().keySet()) {
            if (name.startsWith("--") && offset-- == 0) return name;
        }
        return null;
    }

    @Override
    public String getPropertyValue(String property) {
        if (property == null) return "";
        String name = property.startsWith("--") ? property : property.toLowerCase(Locale.ROOT);
        if (style != null && !name.startsWith("--")) {
            // 論理プロパティは要素の向きで写した物理のプロパティの値（CSS Logical 1 §4。BX-318A）。ショートハンドはロングハンドから組む
            name = io.github.bulixengine.core.l2_document.css.computed_style.LogicalProperties.physicalName(name, style);
            String shorthand = io.github.bulixengine.core.l2_document.css.property_grammar.ComputedShorthands.value(name, this::getPropertyValue);
            if (shorthand != null) return shorthand;
        }
        if (query != null) {
            String used = usedValue(name);
            if (used != null) return used;
        }
        if (style == null) return "";
        if (query != null) {
            String m = movingValue(name);
            if (m != null) return m;
        }
        String value = style.cssomProperty(name);
        if (value != null && !value.isEmpty()) return io.github.bulixengine.core.l2_document.css.property_grammar.CalcSimplifier.computed(name, value);
        PropertyRegistry.Property p = name.startsWith("--") ? null : PropertyRegistry.get(name);
        if (p == null || p.isShorthand() || p.initial() == null) return value != null ? value : "";
        // 誰も指定していないロングハンドは初期値（継承するものは祖先の値が型つきの群で共有されて届く）。色は算出値の表記にそろえる
        if (p.type() == PropertyRegistry.ValueType.COLOR) {
            if ("currentcolor".equalsIgnoreCase(p.initial())) return "color".equals(name) ? "" : getPropertyValue("color");
            return rgb(io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser.parseColor(p.initial()));
        }
        return p.initial();
    }

    /** 補間の途中の値（効いているチャネルのプロパティだけ。ほかは null）。 */
    @Nullable
    private String movingValue(String name) {
        if (!name.equals("opacity") && !name.equals("color") && !name.equals("background-color") && !name.equals("transform")) return null;
        LayoutQuery.Moving moving = query.moving(node);
        if (moving == null) return null;
        int ch = moving.channels();
        switch (name) {
            case "opacity" -> {
                return (ch & AnimationSpec.CH_OPACITY) != 0 ? CssNumbers.trimmed(Math.clamp(moving.opacity(), 0f, 1f), 6) : null;
            }
            case "color" -> {
                return (ch & AnimationSpec.CH_COLOR) != 0 ? rgb(moving.color()) : null;
            }
            case "background-color" -> {
                return (ch & AnimationSpec.CH_BG_COLOR) != 0 ? rgb(moving.bgColor()) : null;
            }
            case "transform" -> {
                // 姿勢は transform と個別の変形（translate・rotate・scale）を合わせた値: 個別の変形があるときは分けられないので止まった値のまま
                if ((ch & AnimationSpec.CH_TRANSFORM) == 0 || !TransformList.isNone(style.visual.translate)
                        || !TransformList.isNone(style.visual.rotate) || !TransformList.isNone(style.visual.scale)) return null;
                return matrix(moving);
            }
            default -> {
                return null;
            }
        }
    }

    /** 姿勢（拡大 → 傾斜 → 回転 → 平行移動。{@code TransformTree#forward} と同じ順）の {@code matrix(a, b, c, d, e, f)}。 */
    private static String matrix(LayoutQuery.Moving moving) {
        double rad = Math.toRadians(moving.rotateDeg()), cos = Math.cos(rad), sin = Math.sin(rad), tan = Math.tan(Math.toRadians(moving.skewDeg()));
        double sx = moving.sx(), sy = moving.sy();
        double[] m = {cos * sx, sin * sx, cos * tan * sy - sin * sy, sin * tan * sy + cos * sy, moving.tx(), moving.ty()};
        StringBuilder sb = new StringBuilder("matrix(");
        for (int i = 0; i < m.length; i++) sb.append(i == 0 ? "" : ", ").append(CssNumbers.trimmed(Math.abs(m[i]) < 5e-7 ? 0d : m[i], 6));
        return sb.append(')').toString();
    }

    /** 色の算出値の表記（{@code rgb(r, g, b)}、半透明なら {@code rgba(…)}。StyleProperties の生成物と同じ書き方）。 */
    private static String rgb(int argb) {
        int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
        if (a == 0xFF) return "rgb(" + r + ", " + g + ", " + b + ")";
        return argb == 0 ? "rgba(0, 0, 0, 0)" : "rgba(" + r + ", " + g + ", " + b + ", " + io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers.alpha8(a) + ")";
    }

    @Nullable
    private String usedValue(String name) {
        if (!name.equals("width") && !name.equals("height") && !name.startsWith("margin-") && !name.startsWith("padding-")) return null;
        LayoutQuery.BoxMetrics box = query.metrics(node);
        if (box == null) return null;
        // 行に出なかったインラインの箱は使った縁を持たないので、スタイルの算出値を返す（BX-399A）
        if (!box.usedEdges() && (name.startsWith("margin-") || name.startsWith("padding-"))) return null;
        float v;
        switch (name) {
            case "width" -> v = box.borderBoxSizing() ? box.w() : box.w() - box.bL() - box.bR() - box.pL() - box.pR();
            case "height" -> v = box.borderBoxSizing() ? box.h() : box.h() - box.bT() - box.bB() - box.pT() - box.pB();
            case "margin-top" -> v = box.mT();
            case "margin-right" -> v = box.mR();
            case "margin-bottom" -> v = box.mB();
            case "margin-left" -> v = box.mL();
            case "padding-top" -> v = box.pT();
            case "padding-right" -> v = box.pR();
            case "padding-bottom" -> v = box.pB();
            case "padding-left" -> v = box.pL();
            default -> {
                return null;
            }
        }
        float rounded = Math.round(Math.max(0, v) * 1000f) / 1000f;
        return (rounded == (long) rounded ? String.valueOf((long) rounded) : String.valueOf(rounded)) + "px";
    }

    @Override
    public String getPropertyPriority(String property) {
        return "";
    }

    @Override
    public void setProperty(String property, @Nullable String value, @Nullable String priority) {
        throw readOnly();
    }

    @Override
    public String removeProperty(String property) {
        throw readOnly();
    }

    private static DOMException readOnly() {
        return new DOMException("The computed style declaration is read-only.", "NoModificationAllowedError");
    }
}
