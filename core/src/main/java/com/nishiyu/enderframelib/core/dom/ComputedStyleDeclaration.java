package com.nishiyu.enderframelib.core.dom;

import com.nishiyu.enderframelib.api.dom.CSSStyleDeclaration;
import com.nishiyu.enderframelib.api.dom.DOMException;
import com.nishiyu.enderframelib.core.css.AnimationParser;
import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.PropertyRegistry;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.dom.node.LayoutQuery;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code getComputedStyle()} の読み取り専用の宣言。値は算出値で、{@code width} / {@code height} と余白だけは
 * レイアウト済みなら使用値（解決値）の px を返す（CSSOM §6.7.2 の解決値に当たる）。書き込みは
 * {@code NoModificationAllowedError}。
 *
 * <p>列挙（{@code length}・{@code item}）は対応する全部のロングハンドを名前の順に並べ、続けてカスタムプロパティ
 * （CSSOM §6.7.2: 算出スタイルの宣言は宣言の有無に依らない）。誰も指定していないロングハンドは初期値を返し、
 * {@code transition-*} は {@code transition} の一括指定と各ロングハンドを合わせた組から求める。</p>
 */
final class ComputedStyleDeclaration implements CSSStyleDeclaration {

    @Nullable
    private final ComputedStyle computed;
    @Nullable
    private final Style style;
    @Nullable
    private List<String> lazyNames;
    @Nullable
    private List<AnimationTiming.Transition> lazyTransitions;
    @Nullable
    private final LayoutQuery.BoxMetrics box;

    ComputedStyleDeclaration(@Nullable ComputedStyle style, @Nullable LayoutQuery.BoxMetrics box) {
        this.computed = style;
        this.style = style != null ? style.typed() : null;
        this.box = box;
    }

    /** 列挙する名前: 対応する全部のロングハンド（名前の順）と、カスタムプロパティ（宣言の順）。 */
    private List<String> names() {
        List<String> n = lazyNames;
        if (n == null) {
            List<String> out = new ArrayList<>();
            if (style != null) {
                out.addAll(PropertyRegistry.allLonghands());
                java.util.Collections.sort(out);
                // 対応しないプロパティ（登録表に無い名前）は列挙にも出さない（getPropertyValue と同じ。StyleProperties#getCssom）
                for (String name : style.toCssMap().keySet()) if (name.startsWith("--")) out.add(name);
            }
            lazyNames = n = List.copyOf(out);
        }
        return n;
    }

    @Override
    public String getCssText() {
        StringBuilder sb = new StringBuilder();
        for (String name : names()) {
            if (name.startsWith("--")) continue;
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
        return names().size();
    }

    @Nullable
    @Override
    public String item(int index) {
        List<String> names = names();
        return index >= 0 && index < names.size() ? names.get(index) : null;
    }

    @Override
    public String getPropertyValue(String property) {
        if (property == null) return "";
        String name = property.startsWith("--") ? property : property.toLowerCase(Locale.ROOT);
        if (box != null) {
            String used = usedValue(name);
            if (used != null) return used;
        }
        if (style == null) return "";
        if (name.startsWith("transition-")) {
            String t = transitionLonghand(name);
            if (t != null) return t;
        }
        String value = style.cssomProperty(name);
        if (value != null && !value.isEmpty()) return value;
        PropertyRegistry.Property p = name.startsWith("--") ? null : PropertyRegistry.get(name);
        if (p == null || p.isShorthand() || p.initial() == null) return value != null ? value : "";
        // 誰も指定していないロングハンドは初期値（継承するものは祖先の値が型つきの群で共有されて届く）。色は算出値の表記にそろえる
        if (p.type() == PropertyRegistry.ValueType.COLOR) {
            if ("currentcolor".equalsIgnoreCase(p.initial())) return "color".equals(name) ? "" : getPropertyValue("color");
            return rgb(com.nishiyu.enderframelib.core.css.ColorParser.parseColor(p.initial()));
        }
        return p.initial();
    }

    /** {@code transition-*} の算出値: 一括指定と各ロングハンドを合わせたプロパティごとの組を、カンマ区切りで並べる。 */
    @Nullable
    private String transitionLonghand(String name) {
        if (computed == null) return null;
        List<AnimationTiming.Transition> ts = lazyTransitions;
        if (ts == null) lazyTransitions = ts = AnimationParser.parseTransitions(computed);
        if (ts.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (AnimationTiming.Transition t : ts) {
            if (!sb.isEmpty()) sb.append(", ");
            switch (name) {
                case "transition-property" -> sb.append(t.property());
                case "transition-duration" -> sb.append(seconds(t.durationMs()));
                case "transition-delay" -> sb.append(seconds(t.delayMs()));
                case "transition-timing-function" -> sb.append(t.easing());
                default -> {
                    return null;
                }
            }
        }
        return sb.toString();
    }

    /** 色の算出値の表記（{@code rgb(r, g, b)}、半透明なら {@code rgba(…)}。StyleProperties の生成物と同じ書き方）。 */
    private static String rgb(int argb) {
        int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
        if (a == 0xFF) return "rgb(" + r + ", " + g + ", " + b + ")";
        return argb == 0 ? "rgba(0, 0, 0, 0)" : "rgba(" + r + ", " + g + ", " + b + ", " + com.nishiyu.enderframelib.core.css.CssNumbers.trimmed4(a / 255.0) + ")";
    }

    /** ミリ秒を CSS の秒の表記へ（300 → {@code 0.3s}）。 */
    private static String seconds(int ms) {
        return java.math.BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString() + "s";
    }

    @Nullable
    private String usedValue(String name) {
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
