package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import io.github.bulixengine.core.l2_document.dom.form_controls.AccessKeys;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * 全ての HTML の要素が持つ属性（HTML §3.2.6 グローバル属性）を {@link io.github.bulixengine.api.html.HTMLElement} のプロパティへ映す規則
 * （HTML §2.6.1 の反映。BX-361D）。列挙の属性は「既知の値に限る」反映（不正な値と無い値の既定は属性ごと）、真偽の属性は有無、整数は
 * HTML の整数の解析（先頭の空白と符号の後の数字。続く文字は無視）で読む。{@link HtmlElement} の公開の口から呼ぶ。状態は持たない。
 */
public final class GlobalAttributes {
    private GlobalAttributes() {}

    static final Set<String> INPUT_MODES = Set.of("none", "text", "tel", "url", "email", "numeric", "decimal", "search");
    static final Set<String> ENTER_KEY_HINTS = Set.of("enter", "done", "go", "next", "previous", "search", "send");

    static String string(HtmlElement el, String attribute) {
        String v = el.getAttribute(attribute);
        return v != null ? v : "";
    }

    static void setString(HtmlElement el, String attribute, @Nullable String value) {
        el.setAttribute(attribute, value == null ? "" : value);
    }

    static void setBoolean(HtmlElement el, String attribute, boolean on) {
        if (on) el.setAttribute(attribute, "");
        else el.removeAttribute(attribute);
    }

    /** 既知の値に限る列挙の反映: 属性の値（ASCII の大小を無視）が {@code known} にあればその小文字、無い・不正なら空。 */
    static String limitedToKnown(HtmlElement el, String attribute, Set<String> known) {
        String v = el.getAttribute(attribute);
        if (v == null) return "";
        String lower = v.toLowerCase(Locale.ROOT);
        return known.contains(lower) ? lower : "";
    }

    // ---- dir ----

    /** {@code dir}（ltr・rtl・auto に限る）。 */
    static String dir(HtmlElement el) {
        return limitedToKnown(el, "dir", Set.of("ltr", "rtl", "auto"));
    }

    // ---- hidden（HTML §6.1） ----

    /** {@code hidden} の IDL の値: {@code until-found} の状態なら文字列 {@code "until-found"}、隠していれば true、無ければ false。 */
    static Object hidden(HtmlElement el) {
        String v = el.getAttribute("hidden");
        if (v == null) return Boolean.FALSE;
        return v.equalsIgnoreCase("until-found") ? "until-found" : Boolean.TRUE;
    }

    /** 文字列で書く: {@code "until-found"}（大小を無視）はその状態、空は属性を外す、ほかは隠す（属性は空）。 */
    static void setHidden(HtmlElement el, @Nullable String value) {
        if (value == null || value.isEmpty()) {
            el.removeAttribute("hidden");
        } else if (value.equalsIgnoreCase("until-found")) {
            el.setAttribute("hidden", "until-found");
        } else {
            el.setAttribute("hidden", "");
        }
    }

    // ---- translate（§3.2.6.6。継承する） ----

    static boolean translate(HtmlElement el) {
        for (HtmlNode n = el; n != null; n = n.parent()) {
            if (!(n instanceof HtmlElement e)) break;
            String v = e.getAttribute("translate");
            if (v == null) continue;
            String lower = v.toLowerCase(Locale.ROOT);
            if (lower.equals("yes") || lower.isEmpty()) return true;
            if (lower.equals("no")) return false;
        }
        return true;
    }

    static void setTranslate(HtmlElement el, boolean on) {
        el.setAttribute("translate", on ? "yes" : "no");
    }

    // ---- spellcheck（§6.8.4。継承し、既定は真） ----

    static boolean spellcheck(HtmlElement el) {
        for (HtmlNode n = el; n != null; n = n.parent()) {
            if (!(n instanceof HtmlElement e)) break;
            String v = e.getAttribute("spellcheck");
            if (v == null) continue;
            String lower = v.toLowerCase(Locale.ROOT);
            if (lower.equals("true") || lower.isEmpty()) return true;
            if (lower.equals("false")) return false;
        }
        return true;
    }

    static void setSpellcheck(HtmlElement el, boolean on) {
        el.setAttribute("spellcheck", on ? "true" : "false");
    }

    // ---- autocapitalize（§6.8.6）・autocorrect（§6.8.7） ----

    /** {@code autocapitalize}: 要素自身（無ければ部品の form）の値を none・sentences・words・characters に写す。既定・不明は空。 */
    static String autocapitalize(HtmlElement el) {
        String v = el.getAttribute("autocapitalize");
        if (v == null && isFormControl(el) && FormRules.formOf(el) instanceof HtmlElement f) v = f.getAttribute("autocapitalize");
        if (v == null) return "";
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "off", "none" -> "none";
            case "on", "sentences" -> "sentences";
            case "words" -> "words";
            case "characters" -> "characters";
            default -> "sentences"; // 不正な値の既定は sentences
        };
    }

    /** {@code autocorrect}: off なら偽、on・空・不正は真。無ければ部品の form、なお無ければ真。 */
    static boolean autocorrect(HtmlElement el) {
        String v = el.getAttribute("autocorrect");
        if (v == null && isFormControl(el) && FormRules.formOf(el) instanceof HtmlElement f) v = f.getAttribute("autocorrect");
        return v == null || !v.equalsIgnoreCase("off");
    }

    static void setAutocorrect(HtmlElement el, boolean on) {
        el.setAttribute("autocorrect", on ? "on" : "off");
    }

    private static boolean isFormControl(HtmlElement el) {
        return el.is(ElementRole.INPUT) || el.is(ElementRole.TEXTAREA) || el.is(ElementRole.SELECT) || el.is(ElementRole.BUTTON);
    }

    // ---- popover（§6.12） ----

    /** {@code popover}: 無ければ null、空と auto は auto、manual・hint はそのまま、不正な値は manual。 */
    @Nullable
    static String popover(HtmlElement el) {
        String v = el.getAttribute("popover");
        if (v == null) return null;
        String lower = v.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "", "auto" -> "auto";
            case "hint" -> "hint";
            default -> "manual";
        };
    }

    static void setPopover(HtmlElement el, @Nullable String value) {
        if (value == null) el.removeAttribute("popover");
        else el.setAttribute("popover", value);
    }

    // ---- tabindex（§6.6.3） ----

    /** {@code tabIndex}: 属性が整数ならその値、無い・不正なら既定でフォーカスを受ける要素は 0、ほかは -1。 */
    static int tabIndex(HtmlElement el) {
        Integer parsed = parseInteger(el.getAttribute("tabindex"));
        if (parsed != null) return parsed;
        return el.definition().naturallyFocusable(el.hasAttribute("href")) || isEditingHost(el) ? 0 : -1;
    }

    /** 編集の根（{@code contenteditable} が true・空・plaintext-only で、親が編集できない要素。HTML §6.6.1。BX-361E）。 */
    static boolean isEditingHost(HtmlElement el) {
        return EditableDom.isEditingHost(el);
    }

    // ---- draggable（HTML §6.11.4。BX-361F） ----

    /** {@code draggable}: ASCII の大小を無視して {@code true}/{@code false} を判定し、省略・不正値（auto）は {@code img} と {@code href} 付き {@code a} が真。 */
    static boolean draggable(HtmlElement el) {
        String v = el.getAttribute("draggable");
        if (v != null) {
            if (equalsAsciiIgnoreCase(v, "true")) return true;
            if (equalsAsciiIgnoreCase(v, "false")) return false;
        }
        return el.is(ElementRole.IMG) || (el.is(ElementRole.LINK) && el.hasAttribute("href"));
    }

    static void setDraggable(HtmlElement el, boolean on) {
        el.setAttribute("draggable", on ? "true" : "false");
    }

    /** ASCII 文字（A-Z / a-z）だけを区別しない一致判定（HTML §2.3）。 */
    static boolean equalsAsciiIgnoreCase(String a, String b) {
        int n = a.length();
        if (n != b.length()) return false;
        for (int i = 0; i < n; i++) {
            char ca = a.charAt(i), cb = b.charAt(i);
            if (ca == cb) continue;
            if (ca >= 'A' && ca <= 'Z') ca = (char) (ca + 32);
            if (cb >= 'A' && cb <= 'Z') cb = (char) (cb + 32);
            if (ca != cb) return false;
        }
        return true;
    }

    /**
     * HTML の整数の解析（§2.3.4.1）: 先頭の ASCII の空白を飛ばし、符号の後に 1 桁以上の数字。続く文字は無視する。int の外・数字が無ければ null。
     */
    @Nullable
    static Integer parseInteger(@Nullable String raw) {
        if (raw == null) return null;
        int i = 0, n = raw.length();
        while (i < n && AsciiWhitespace.is(raw.charAt(i))) i++;
        boolean negative = false;
        if (i < n && (raw.charAt(i) == '-' || raw.charAt(i) == '+')) {
            negative = raw.charAt(i) == '-';
            i++;
        }
        int start = i;
        long value = 0;
        while (i < n && raw.charAt(i) >= '0' && raw.charAt(i) <= '9') {
            value = value * 10 + (raw.charAt(i) - '0');
            if (value > (long) Integer.MAX_VALUE + 1) return null;
            i++;
        }
        if (i == start) return null;
        value = negative ? -value : value;
        return value < Integer.MIN_VALUE || value > Integer.MAX_VALUE ? null : (int) value;
    }

    // ---- accesskey（§6.7） ----

    /** {@code accessKeyLabel}: 属性の最初の 1 文字のキーに割り当てた組み合わせ（{@code Alt+S}）。割り当てが無ければ空。 */
    static String accessKeyLabel(HtmlElement el) {
        int key = AccessKeys.assignedKey(el);
        return key < 0 ? "" : AccessKeys.MODIFIER_LABEL + "+" + new String(Character.toChars(Character.toUpperCase(key)));
    }

    /**
     * 見つけるまで隠した祖先を見せる（HTML §6.1 の ancestor revealing algorithm。BX-361D）: 自分と祖先のうち {@code hidden=until-found} の要素へ
     * 根に近い順に {@code beforematch}（泡立つ）を送り、{@code hidden} を外す。受け手が祖先を外すか、自分で見せるか隠し直すかしたら、そこで終わる。見せたものがあれば true。
     */
    public static boolean revealUntilFound(HtmlNode node) {
        java.util.ArrayDeque<HtmlNode> hidden = new java.util.ArrayDeque<>();
        for (HtmlNode n = node; n != null; n = n.parent()) if (hiddenUntilFound(n)) hidden.addFirst(n);
        EventScope scope = EventScope.of(node);
        boolean revealed = false;
        for (HtmlNode n : hidden) {
            if (!hiddenUntilFound(n)) break;
            CoreEvent event = CoreEvent.trusted("beforematch", true, false);
            if (!scope.send(n, event) || !hiddenUntilFound(n)) break;
            n.removeAttribute("hidden");
            revealed = true;
        }
        return revealed;
    }

    private static boolean hiddenUntilFound(HtmlNode n) {
        return "until-found".equalsIgnoreCase(n.getAttribute("hidden"));
    }
}
