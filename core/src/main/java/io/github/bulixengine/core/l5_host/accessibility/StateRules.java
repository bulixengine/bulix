package io.github.bulixengine.core.l5_host.accessibility;

import static io.github.bulixengine.api.accessibility.AccessibilityRole.*;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.ClickActivation;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.api.accessibility.AccessibilityNode.Live;
import io.github.bulixengine.api.accessibility.AccessibilityNode.Toggle;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.form.ValidityState;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 節の状態（BX-222A。WAI-ARIA 1.2 §6・HTML AAM 1.0 §3.6）: 部品の今の状態と、{@code aria-*} の属性。HTML の部品では部品の状態が勝ち、{@code aria-*} は、
 * HTML に無い状態だけを足す。
 */
final class StateRules {
    private static final Set<AccessibilityRole> CHECKABLE = EnumSet.of(CHECKBOX, RADIO, SWITCH, MENUITEMCHECKBOX, MENUITEMRADIO);
    private static final Set<AccessibilityRole> CHOICES = EnumSet.of(OPTION, TAB, TREEITEM);
    private static final Set<AccessibilityRole> SELECTABLE = EnumSet.of(OPTION, TAB, TREEITEM, ROW, GRIDCELL, COLUMNHEADER, ROWHEADER);
    /** {@code aria-haspopup} に書ける役割。 */
    private static final Set<AccessibilityRole> POPUPS = EnumSet.of(MENU, LISTBOX, TREE, GRID, DIALOG);

    private final PageFacts page;
    private final NameRules names;
    private final RoleRules roles;
    /** 選択の組 → その中に {@code aria-selected} を書いた項目があるか。 */
    private final Map<HtmlNode, Boolean> declares = new IdentityHashMap<>();

    StateRules(PageFacts page, NameRules names) {
        this.page = page;
        this.names = names;
        this.roles = names.roles;
    }

    /** 要素の状態。{@code dimmed} は、祖先に {@code aria-disabled=true} があるか。 */
    States of(HtmlNode n, AccessibilityRole role, boolean dimmed) {
        boolean focusable = page.focusable(n);
        int flags = 0;
        if (FormRules.isDisabled(n) && role != GROUP || is(n, "aria-disabled") || dimmed && focusable) flags |= States.DISABLED;
        if (n.hasAttribute("required") && FormRules.canBeRequired(n) || is(n, "aria-required")) flags |= States.REQUIRED;
        if (invalid(n)) flags |= States.INVALID;
        if (n.hasAttribute("readonly") && typed(n) || is(n, "aria-readonly")) flags |= States.READ_ONLY;
        if (focusable) flags |= States.FOCUSABLE;
        if (n == page.focused) flags |= States.FOCUSED;
        if (multiline(n, role)) flags |= States.MULTILINE;
        if (n.definition().secret()) flags |= States.PASSWORD;
        if (role == LISTBOX && n.hasAttribute("multiple") || is(n, "aria-multiselectable")) flags |= States.MULTISELECTABLE;
        if (role == DIALOG && page.state.isModal(n) || (role == DIALOG || role == ALERTDIALOG) && is(n, "aria-modal")) flags |= States.MODAL;
        if (is(n, "aria-busy")) flags |= States.BUSY;
        if (atomic(n, role)) flags |= States.ATOMIC;
        States s = new States(flags, checked(n, role), role == BUTTON ? toggle(n.getAttribute("aria-pressed")) : null, selected(n, role), expanded(n),
                level(n, role), names.values.range(n), popup(n, role), live(n, role), NameRules.collapse(n.getAttributeOr("aria-roledescription", "")));
        return s.equals(States.NONE) ? States.NONE : s;
    }

    private static boolean is(HtmlNode n, String attribute) {
        return "true".equalsIgnoreCase(n.getAttribute(attribute));
    }

    private static boolean typed(HtmlNode n) {
        return n.definition().textEntry();
    }

    private static boolean invalid(HtmlNode n) {
        String said = n.getAttributeOr("aria-invalid", "").strip().toLowerCase(Locale.ROOT);
        if (!said.isEmpty()) return !said.equals("false");
        if (!(n instanceof HtmlElement el) || !el.definition().valueControl() || el.definition().control() == ControlKind.COLOR) return false; // 色は、いつも正しい値に直して見せる
        ValidityState v = el.getValidity();
        return !v.isValid() && !(v.isValueMissing() && typed(n)); // まだ打っていない欄は、誤りと読まない
    }

    private static boolean multiline(HtmlNode n, AccessibilityRole role) {
        if (n.definition().control() == ControlKind.TEXTAREA) return true;
        if (role != TEXTBOX && role != SEARCHBOX || typed(n)) return false;
        return is(n, "aria-multiline") || EditableDom.isEditingHost(n) && !"false".equalsIgnoreCase(n.getAttribute("aria-multiline"));
    }

    // ---- チェックと選択 ----

    @Nullable
    private static Toggle checked(HtmlNode n, AccessibilityRole role) {
        ControlKind kind = n.definition().control();
        if (kind == ControlKind.CHECKBOX || kind == ControlKind.RADIO) {
            if (kind == ControlKind.CHECKBOX && n.hasAttribute("indeterminate")) return Toggle.MIXED;
            return n.hasAttribute("checked") ? Toggle.ON : Toggle.OFF;
        }
        if (!CHECKABLE.contains(role)) return null;
        Toggle t = toggle(n.getAttribute("aria-checked"));
        boolean two = role == SWITCH || role == RADIO || role == MENUITEMRADIO; // 一部だけの状態を持たない役割
        return t == null || t == Toggle.MIXED && two ? Toggle.OFF : t;
    }

    @Nullable
    private static Toggle toggle(@Nullable String value) {
        if (value == null) return null;
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "true" -> Toggle.ON;
            case "false" -> Toggle.OFF;
            case "mixed" -> Toggle.MIXED;
            default -> null;
        };
    }

    @Nullable
    private Boolean selected(HtmlNode n, AccessibilityRole role) {
        if (!SELECTABLE.contains(role)) return null;
        HtmlNode select = n.is(ElementRole.OPTION) ? SelectOptions.selectOf(n) : null;
        if (select != null) return SelectOptions.isDisabled(n) || FormRules.isDisabled(select) ? null : (Boolean) SelectOptions.selected(select).contains(n);
        String said = n.getAttributeOr("aria-selected", "").strip().toLowerCase(Locale.ROOT);
        if (said.equals("true") || said.equals("false")) return said.equals("true");
        if (!CHOICES.contains(role)) return null;
        HtmlNode group = roles.owner(n, EnumSet.of(GROUP, TREEITEM));
        if (group == null) return role == TAB ? holds(n) : null;
        if (is(group, "aria-multiselectable") || declares.computeIfAbsent(group, StateRules::anySelected)) return null;
        return holds(n); // 1 つだけ選ぶ組では、選択はフォーカスに従う（ARIA §6.6 の aria-selected）
    }

    private boolean holds(HtmlNode n) {
        return page.focused == n || page.focused != null && page.referenced(page.focused, "aria-activedescendant").contains(n);
    }

    private static boolean anySelected(HtmlNode n) {
        for (HtmlNode c : n.children()) if (c.nodeType == NodeType.ELEMENT && (c.hasAttribute("aria-selected") || anySelected(c))) return true;
        return false;
    }

    // ---- 開け閉め ----

    @Nullable
    private Boolean expanded(HtmlNode n) {
        if (n.definition().control() == ControlKind.SELECT) return SelectOptions.isDropDown(n) ? (Boolean) (page.openSelect == n) : null;
        if (ClickActivation.isSummary(n)) return n.parent().hasAttribute("open");
        String said = n.getAttributeOr("aria-expanded", "").strip().toLowerCase(Locale.ROOT);
        if (!said.isEmpty() && !said.equals("undefined")) return !said.equals("false");
        String target = n.definition().formControl() ? n.getAttribute("popovertarget") : null;
        return target != null && page.document.getElementById(target.strip()) instanceof HtmlElement p && p.hasAttribute("popover")
                ? (Boolean) page.state.isPopoverOpen(p) : null;
    }

    @Nullable
    private static AccessibilityRole popup(HtmlNode n, AccessibilityRole role) {
        String said = n.getAttributeOr("aria-haspopup", "").strip().toLowerCase(Locale.ROOT);
        if (said.equals("true")) return MENU;
        for (AccessibilityRole r : POPUPS) if (r.ariaName().equals(said)) return r;
        if (role != COMBOBOX || said.equals("false")) return null;
        return n.definition().control() == ControlKind.SELECT ? MENU : LISTBOX;
    }

    // ---- 段 ----

    private int level(HtmlNode n, AccessibilityRole role) {
        String said = n.getAttribute("aria-level");
        return switch (role) {
            case HEADING -> said != null ? level(said, 1) : n.tag.length() == 2 && n.tag.charAt(0) == 'h' ? n.tag.charAt(1) - '0' : 2;
            case LISTITEM -> said != null ? level(said, 1) : Math.max(1, depth(n, LIST));
            case TREEITEM -> said != null ? level(said, 1) : depth(n, TREEITEM) + 1;
            case COMMENT -> said != null ? level(said, 1) : depth(n, COMMENT) + 1;
            case ROW -> said != null ? level(said, 0) : 0;
            default -> 0;
        };
    }

    private static int level(String said, int fallback) {
        try {
            return Math.max(fallback, Integer.parseInt(said.strip()));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** 役割 {@code of} の祖先の数。 */
    private int depth(HtmlNode n, AccessibilityRole of) {
        int depth = 0;
        for (HtmlNode a = page.parent(n); a != null; a = page.parent(a)) if (roles.of(a) == of) depth++;
        return depth;
    }

    // ---- 知らせ ----

    @Nullable
    private static Live live(HtmlNode n, AccessibilityRole role) {
        return switch (n.getAttributeOr("aria-live", "").strip().toLowerCase(Locale.ROOT)) {
            case "polite" -> Live.POLITE;
            case "assertive" -> Live.ASSERTIVE;
            case "off" -> null;
            default -> role == ALERT ? Live.ASSERTIVE : role == STATUS || role == LOG ? Live.POLITE : null;
        };
    }

    private static boolean atomic(HtmlNode n, AccessibilityRole role) {
        String said = n.getAttributeOr("aria-atomic", "").strip();
        return said.equalsIgnoreCase("true") || (role == ALERT || role == STATUS) && !said.equalsIgnoreCase("false");
    }
}
