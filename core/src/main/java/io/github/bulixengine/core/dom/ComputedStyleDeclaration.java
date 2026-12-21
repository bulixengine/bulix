package io.github.bulixengine.core.dom;

import io.github.bulixengine.core.css.TransitionTiming;
import io.github.bulixengine.web.CSSStyleDeclaration;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.core.css.AnimationParser;
import io.github.bulixengine.core.css.AnimationTiming;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.CssNumbers;
import io.github.bulixengine.core.css.model.AnimationSpec;
import io.github.bulixengine.core.css.PropertyRegistry;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.TransformList;
import io.github.bulixengine.core.dom.node.LayoutQuery;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * {@code getComputedStyle()} の読み取り専用の宣言。値は算出値で、{@code width} / {@code height} と余白だけは
 * レイアウト済みなら使用値（解決値）の px を返す（CSSOM §6.7.2 の解決値に当たる）。書き込みは
 * {@code NoModificationAllowedError}。
 *
 * <p>列挙（{@code length}・{@code item}）は対応する全部のロングハンドを名前の順に並べ、続けてカスタムプロパティ
 * （CSSOM §6.7.2: 算出スタイルの宣言は宣言の有無に依らない）。誰も指定していないロングハンドは初期値を返し、
 * {@code transition-*}・{@code animation-*} は一括指定と各ロングハンドを合わせた組から求める。</p>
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
    private final ComputedStyle computed;
    @Nullable
    private final Style style;
    @Nullable
    private List<TransitionTiming> lazyTransitions;
    @Nullable
    private final LayoutQuery.BoxMetrics box;
    @Nullable
    private final LayoutQuery.Moving moving;
    @Nullable
    private AnimationTiming lazyAnimation;
    private boolean animationRead;

    ComputedStyleDeclaration(@Nullable ComputedStyle style, @Nullable LayoutQuery.BoxMetrics box, @Nullable LayoutQuery.Moving moving) {
        this.computed = style;
        this.style = style != null ? style.typed() : null;
        this.box = box;
        this.moving = style != null ? moving : null;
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
            // 論理プロパティは要素の向きで写した物理のプロパティの値（CSS Logical 1 §4。M7-3a）。ショートハンドはロングハンドから組む
            name = io.github.bulixengine.core.css.LogicalProperties.physicalName(name, style);
            String shorthand = io.github.bulixengine.core.css.ComputedShorthands.value(name, this::getPropertyValue);
            if (shorthand != null) return shorthand;
        }
        if (box != null) {
            String used = usedValue(name);
            if (used != null) return used;
        }
        if (style == null) return "";
        if (moving != null) {
            String m = movingValue(name);
            if (m != null) return m;
        }
        if (name.startsWith("transition-")) {
            String t = transitionLonghand(name);
            if (t != null) return t;
        }
        if (name.startsWith("animation-")) {
            String a = animationLonghand(name);
            if (a != null) return a;
        }
        String value = style.cssomProperty(name);
        if (value != null && !value.isEmpty()) return io.github.bulixengine.core.css.CalcSimplifier.computed(name, value);
        PropertyRegistry.Property p = name.startsWith("--") ? null : PropertyRegistry.get(name);
        if (p == null || p.isShorthand() || p.initial() == null) return value != null ? value : "";
        // 誰も指定していないロングハンドは初期値（継承するものは祖先の値が型つきの群で共有されて届く）。色は算出値の表記にそろえる
        if (p.type() == PropertyRegistry.ValueType.COLOR) {
            if ("currentcolor".equalsIgnoreCase(p.initial())) return "color".equals(name) ? "" : getPropertyValue("color");
            return rgb(io.github.bulixengine.core.css.ColorParser.parseColor(p.initial()));
        }
        return p.initial();
    }

    /** {@code transition-*} の算出値: 一括指定と各ロングハンドを合わせたプロパティごとの組を、カンマ区切りで並べる。 */
    @Nullable
    private String transitionLonghand(String name) {
        if (computed == null) return null;
        List<TransitionTiming> ts = lazyTransitions;
        if (ts == null) lazyTransitions = ts = AnimationParser.parseTransitions(computed);
        if (ts.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (TransitionTiming t : ts) {
            if (!sb.isEmpty()) sb.append(", ");
            switch (name) {
                case "transition-property" -> sb.append(t.property());
                case "transition-duration" -> sb.append(seconds(t.durationMs()));
                case "transition-delay" -> sb.append(seconds(t.delayMs()));
                case "transition-timing-function" -> sb.append(t.easing().text());
                default -> {
                    return null;
                }
            }
        }
        return sb.toString();
    }

    /** 補間の途中の値（効いているチャネルのプロパティだけ。ほかは null）。 */
    @Nullable
    private String movingValue(String name) {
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
                return matrix();
            }
            default -> {
                return null;
            }
        }
    }

    /** 姿勢（拡大 → 傾斜 → 回転 → 平行移動。{@code TransformTree#forward} と同じ順）の {@code matrix(a, b, c, d, e, f)}。 */
    private String matrix() {
        double rad = Math.toRadians(moving.rotateDeg()), cos = Math.cos(rad), sin = Math.sin(rad), tan = Math.tan(Math.toRadians(moving.skewDeg()));
        double sx = moving.sx(), sy = moving.sy();
        double[] m = {cos * sx, sin * sx, cos * tan * sy - sin * sy, sin * tan * sy + cos * sy, moving.tx(), moving.ty()};
        StringBuilder sb = new StringBuilder("matrix(");
        for (int i = 0; i < m.length; i++) sb.append(i == 0 ? "" : ", ").append(CssNumbers.trimmed(Math.abs(m[i]) < 5e-7 ? 0d : m[i], 6));
        return sb.append(')').toString();
    }

    /** {@code animation-*} の算出値: 一括指定と各ロングハンドを合わせた 1 組（名前が無い・{@code none} なら null で初期値）。 */
    @Nullable
    private String animationLonghand(String name) {
        if (computed == null) return null;
        if (!animationRead) {
            animationRead = true;
            lazyAnimation = AnimationParser.parse(computed, word -> !isNumber(word)); // 名前は @keyframes の有無に依らない
        }
        AnimationTiming a = lazyAnimation;
        if (a == null) return null;
        return switch (name) {
            case "animation-name" -> a.name();
            case "animation-duration" -> seconds(a.durationMs());
            case "animation-delay" -> seconds(a.delayMs());
            case "animation-timing-function" -> a.easing().text();
            case "animation-iteration-count" -> Float.isInfinite(a.iterationCount()) ? "infinite" : CssNumbers.trimmed(a.iterationCount(), 4);
            case "animation-direction" -> a.direction().name().toLowerCase(Locale.ROOT).replace('_', '-');
            case "animation-fill-mode" -> a.fillMode().name().toLowerCase(Locale.ROOT).replace('_', '-');
            case "animation-play-state" -> a.paused() ? "paused" : "running";
            default -> null;
        };
    }

    private static boolean isNumber(String word) {
        try {
            Float.parseFloat(word);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 色の算出値の表記（{@code rgb(r, g, b)}、半透明なら {@code rgba(…)}。StyleProperties の生成物と同じ書き方）。 */
    private static String rgb(int argb) {
        int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
        if (a == 0xFF) return "rgb(" + r + ", " + g + ", " + b + ")";
        return argb == 0 ? "rgba(0, 0, 0, 0)" : "rgba(" + r + ", " + g + ", " + b + ", " + io.github.bulixengine.core.css.CssNumbers.alpha8(a) + ")";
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
