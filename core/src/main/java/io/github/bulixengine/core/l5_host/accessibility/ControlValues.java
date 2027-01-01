package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.HtmlNumbers;
import io.github.bulixengine.core.l2_document.dom.dom_types.MaskedText;
import io.github.bulixengine.core.l2_document.dom.form_controls.NumberRange;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 部品の値（BX-222A。HTML AAM・ARIA §5.2.8）: 欄の文字・選ばれている項目・つまみや進み具合の数。名前の計算（ほかの部品のラベルの中にある部品は、値を読む）と
 * 節の値が、同じここに聞く。パスワードの欄の値は、伏せ字にしてから外へ出す（BX-410）。
 */
final class ControlValues {
    /** 値の数と範囲（決まっていない所は NaN）。 */
    record Range(double now, double min, double max) {
        static final Range NONE = new Range(Double.NaN, Double.NaN, Double.NaN);
    }

    private final PageFacts page;
    private final RoleRules roles;
    /** 要素の中身の文字（{@code role=textbox} の {@code div} など、値を中身に持つ要素）。 */
    private final Function<HtmlNode, String> content;

    ControlValues(PageFacts page, RoleRules roles, Function<HtmlNode, String> content) {
        this.page = page;
        this.roles = roles;
        this.content = content;
    }

    /** 節の値（無ければ null）。 */
    @Nullable
    String of(HtmlNode n) {
        return roles.of(n) == AccessibilityRole.LISTBOX ? null : text(n); // 一覧の値は、選んだ項目の節が持つ
    }

    /** ほかの部品の名前の中で読む値（無ければ null）。一覧なら、選ばれている項目の文字。 */
    @Nullable
    String text(HtmlNode n) {
        AccessibilityRole role = roles.of(n);
        String said = ranged(role) ? AsciiWhitespace.stripAndCollapse(n.getAttributeOr("aria-valuetext", "")) : "";
        String text = !said.isEmpty() ? said : switch (n.definition().control()) {
            case TEXT -> TextControls.value(n);
            case TEXTAREA -> TextControls.shown(n).text();
            case PASSWORD -> MaskedText.of(TextControls.value(n)).text();
            case SELECT -> selected(n);
            case COLOR -> color(n);
            case OTHER -> role == AccessibilityRole.TEXTBOX ? TextControls.value(n) : null;
            default -> inContent(n, role);
        };
        return text == null || text.isEmpty() ? null : text;
    }

    private static boolean ranged(AccessibilityRole role) {
        return switch (role) {
            case SLIDER, SPINBUTTON, SCROLLBAR, SEPARATOR, METER, PROGRESSBAR -> true;
            default -> false;
        };
    }

    /** 文字を打つ部品でない要素の値: 数か、中身の文字。 */
    @Nullable
    private String inContent(HtmlNode n, AccessibilityRole role) {
        if (ranged(role)) {
            double now = range(n).now();
            return Double.isNaN(now) ? null : HtmlNumbers.text(BigDecimal.valueOf(now));
        }
        return switch (role) {
            case TEXTBOX, SEARCHBOX -> content.apply(n);
            case COMBOBOX -> page.focusable(n) ? content.apply(n) : null;
            case LISTBOX -> chosen(n);
            default -> EditableDom.isEditingHost(n) ? content.apply(n) : null;
        };
    }

    /** {@code role=listbox} の、{@code aria-selected} の付いた項目の文字。 */
    private String chosen(HtmlNode n) {
        StringBuilder out = new StringBuilder();
        for (HtmlNode c : page.children(n)) {
            String s = roles.of(c) == AccessibilityRole.OPTION && "true".equals(c.getAttribute("aria-selected")) ? content.apply(c)
                    : roles.of(c) == AccessibilityRole.GROUP || roles.of(c) == AccessibilityRole.GENERIC ? chosen(c) : "";
            if (!s.isEmpty()) out.append(out.isEmpty() ? "" : ", ").append(s);
        }
        return out.toString();
    }

    private static String selected(HtmlNode select) {
        return SelectOptions.selected(select).stream().map(SelectOptions::label).collect(Collectors.joining(", "));
    }

    private static String color(HtmlNode input) {
        String v = input.getAttributeOr("value", "");
        return v.matches("#[0-9a-fA-F]{6}") ? v.toLowerCase(Locale.ROOT) : "#000000";
    }

    /** 値の数と範囲（{@code aria-value*} か、{@code range}・{@code number}・{@code progress}・{@code meter} の属性。数を持たない役割なら {@link Range#NONE}）。 */
    Range range(HtmlNode n) {
        AccessibilityRole role = roles.of(n);
        return switch (role) {
            case SLIDER, SPINBUTTON -> n.definition().control() == ControlKind.NONE ? aria(n, role) : control(n);
            case PROGRESSBAR -> n.is(ElementRole.PROGRESS) ? gauge(n, 0) : aria(n, role);
            case METER -> n.is(ElementRole.METER) ? gauge(n, number(n, "min", 0)) : aria(n, role);
            case SCROLLBAR -> aria(n, role);
            case SEPARATOR -> page.focusable(n) ? aria(n, role) : Range.NONE; // 動かせる仕切りだけが値を持つ（ARIA §5.4）
            default -> Range.NONE;
        };
    }

    private static Range control(HtmlNode input) {
        NumberRange r = NumberRange.of(input);
        BigDecimal now = HtmlNumbers.parse(input.definition().control() == ControlKind.RANGE ? r.text() : TextControls.value(input));
        return new Range(number(now), number(r.min()), number(r.max()));
    }

    /** {@code progress}・{@code meter}（HTML §4.10.13・§4.10.14）。値の無い {@code progress} は不定。 */
    private static Range gauge(HtmlNode n, double min) {
        double max = number(n, "max", 1);
        if (max < min || max <= 0 && n.is(ElementRole.PROGRESS)) max = n.is(ElementRole.PROGRESS) ? 1 : min;
        double now = number(n, "value", n.is(ElementRole.PROGRESS) ? Double.NaN : 0);
        return new Range(Double.isNaN(now) ? now : Math.clamp(now, min, max), min, max);
    }

    /** {@code aria-valuenow}・{@code aria-valuemin}・{@code aria-valuemax}。役割ごとの既定は ARIA 1.2 の表（つまみは範囲の中央、進み具合は不定）。 */
    private static Range aria(HtmlNode n, AccessibilityRole role) {
        boolean open = role == AccessibilityRole.SPINBUTTON; // 範囲の既定が無い
        double min = number(n, "aria-valuemin", open ? Double.NaN : 0), max = number(n, "aria-valuemax", open ? Double.NaN : 100);
        double now = number(n, "aria-valuenow", switch (role) {
            case SLIDER, SCROLLBAR, SEPARATOR -> max < min ? min : min + (max - min) / 2;
            case METER -> min;
            default -> Double.NaN;
        });
        return new Range(now, min, max);
    }

    private static double number(HtmlNode n, String attribute, double fallback) {
        BigDecimal v = HtmlNumbers.parse(n.getAttribute(attribute));
        return v == null ? fallback : v.doubleValue();
    }

    private static double number(@Nullable BigDecimal v) {
        return v == null ? Double.NaN : v.doubleValue();
    }
}
