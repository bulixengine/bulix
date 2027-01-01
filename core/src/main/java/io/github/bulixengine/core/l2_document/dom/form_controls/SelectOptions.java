package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.api.form.HTMLSelectElement;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code <select>} の選択肢と、選ばれている選択肢（HTML §4.10.7。BX-388）。{@code value} の IDL・開く一覧・描く文字・幅・検証・送信のどれも、
 * ここだけに聞く（以前は別々に求め、{@code selected} 属性や無効な選択肢の扱いが食い違っていた）。
 *
 * <p>このエンジンは、利用者か {@code value} の IDL が選んだ値を {@code select} の {@code value} 属性に持つ。あればその値の最初の選択肢、無ければ
 * {@code selected} 属性の付いた選択肢（単一選択では最後の 1 つ）が選ばれている。どれも選ばれない単一選択のドロップダウンでは、無効でない最初の
 * 選択肢が選ばれる。</p>
 */
public final class SelectOptions {
    private SelectOptions() {}

    /** 選択肢の並び（{@code optgroup} などの中も。入れ子の {@code select}・{@code datalist}・{@code optgroup} の中の {@code optgroup} には入らない）。 */
    public static List<HtmlNode> of(HtmlNode select) {
        List<HtmlNode> out = new ArrayList<>();
        collect(select, false, out);
        return out;
    }

    private static void collect(HtmlNode parent, boolean inGroup, List<HtmlNode> out) {
        for (HtmlNode c : parent.children()) {
            if (c.is(ElementRole.OPTION)) {
                out.add(c);
                continue;
            }
            boolean group = "optgroup".equals(c.tag);
            if (group && inGroup || c instanceof HTMLSelectElement || "datalist".equals(c.tag)) continue;
            if (!c.children().isEmpty()) collect(c, inGroup || group, out);
        }
    }

    /** 選択肢の値（{@code value} 属性、無ければ文字）。 */
    public static String value(HtmlNode option) {
        String v = option.getAttribute("value");
        return v != null ? v : text(option);
    }

    /** 選択肢の見せる文字（空でない {@code label} 属性、無ければ文字、それも無ければ値）。 */
    public static String label(HtmlNode option) {
        String label = option.getAttribute("label");
        if (label == null || label.isEmpty()) label = text(option);
        return label.isEmpty() ? value(option) : label;
    }

    private static String text(HtmlNode option) {
        String text = option.getTextContent();
        return text == null ? "" : AsciiWhitespace.stripAndCollapse(text);
    }

    /** 選べない選択肢か（自分か直近の {@code optgroup} が無効）。 */
    public static boolean isDisabled(HtmlNode option) {
        return FormRules.isOptionDisabled(option);
    }

    /** 1 行のドロップダウンか（{@code multiple} が無く、表示の行数 {@code size} が 1 以下か不正。そうでなければ行の並ぶ一覧）。 */
    public static boolean isDropDown(HtmlNode select) {
        if (select.hasAttribute("multiple")) return false;
        String size = select.getAttributeOr("size", "").trim();
        if (size.isEmpty() || size.length() > 9 || !size.chars().allMatch(c -> c >= '0' && c <= '9')) return true;
        return Integer.parseInt(size) <= 1;
    }

    /** 選ばれている選択肢（木の順。{@code multiple} でなければ 1 つ以下）。 */
    public static List<HtmlNode> selected(HtmlNode select) {
        List<HtmlNode> options = of(select), out = new ArrayList<>();
        String chosen = select.getAttribute("value");
        boolean multiple = select.hasAttribute("multiple");
        for (HtmlNode o : options) {
            if (chosen != null ? !chosen.equals(value(o)) : !o.hasAttribute("selected")) continue;
            if (!multiple) out.clear();
            out.add(o);
            if (chosen != null) break; // 値の設定は、その値の最初の選択肢だけを選ぶ
        }
        if (out.isEmpty() && isDropDown(select)) {
            for (HtmlNode o : options) {
                if (isDisabled(o)) continue;
                out.add(o);
                break;
            }
        }
        return out;
    }

    /** 選ばれている最初の選択肢（無ければ null）。 */
    @Nullable
    public static HtmlNode current(HtmlNode select) {
        List<HtmlNode> selected = selected(select);
        return selected.isEmpty() ? null : selected.getFirst();
    }

    /** {@code select} の値: 選ばれている最初の選択肢の値（無ければ空）。 */
    public static String valueOf(HtmlNode select) {
        HtmlNode current = current(select);
        return current == null ? "" : value(current);
    }

    /** {@code select} の箱に描く文字: 選ばれている最初の選択肢。何も選ばれていない一覧では、先頭の行の選択肢。 */
    public static String shownLabel(HtmlNode select) {
        HtmlNode shown = current(select);
        if (shown == null && !isDropDown(select)) shown = of(select).stream().findFirst().orElse(null);
        return shown == null ? "" : label(shown);
    }

    /** {@code required} を満たさないか: 何も選ばれていないか、見出しの選択肢（ドロップダウンの直の子で、値が空の最初の選択肢）だけが選ばれている。 */
    static boolean isValueMissing(HtmlNode select) {
        HtmlNode current = current(select);
        return current == null || isDropDown(select) && current.parent() == select && value(current).isEmpty() && of(select).getFirst() == current;
    }

    /** {@code node} か、それを囲む {@code select}（無ければ null）。 */
    @Nullable
    public static HtmlNode selectOf(HtmlNode node) {
        HtmlNode a = node;
        while (a != null && !(a instanceof HTMLSelectElement)) a = a.parent();
        return a;
    }
}
