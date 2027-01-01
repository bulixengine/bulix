package io.github.bulixengine.core.l5_host.accessibility;

import static io.github.bulixengine.api.accessibility.AccessibilityRole.*;

import io.github.bulixengine.core.l2_document.dom.focus_and_activation.ClickActivation;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.form.HTMLInputElement;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 要素の役割（BX-222A）: {@code role} 属性の正しい最初の値（WAI-ARIA 1.2 §7。親の決まりを満たさない役割と、消せない {@code none} は捨てる）、無ければ
 * 要素の決まり（ARIA in HTML・HTML AAM 1.0）。迷う所は Chrome に合わせる（{@code AccessibilityChromeParityTest}）。
 */
final class RoleRules {
    /** {@code role} 属性に書ける語 → 役割。 */
    private static final Map<String, AccessibilityRole> BY_NAME = byName();
    /** 属性と置き場所に依らない、要素の役割（HTML AAM 1.0 §3.5）。 */
    private static final Map<String, AccessibilityRole> PLAIN = Map.ofEntries(Map.entry("address", GROUP), Map.entry("article", ARTICLE), Map.entry("audio", AUDIO),
            Map.entry("blockquote", BLOCKQUOTE), Map.entry("button", BUTTON), Map.entry("canvas", CANVAS), Map.entry("code", CODE), Map.entry("dd", DEFINITION),
            Map.entry("del", DELETION), Map.entry("details", GROUP), Map.entry("dfn", TERM), Map.entry("dialog", DIALOG), Map.entry("dir", LIST), Map.entry("dt", TERM),
            Map.entry("em", EMPHASIS), Map.entry("fieldset", GROUP), Map.entry("figure", FIGURE), Map.entry("form", FORM), Map.entry("h1", HEADING),
            Map.entry("h2", HEADING), Map.entry("h3", HEADING), Map.entry("h4", HEADING), Map.entry("h5", HEADING), Map.entry("h6", HEADING),
            Map.entry("hgroup", GROUP), Map.entry("hr", SEPARATOR), Map.entry("ins", INSERTION), Map.entry("main", MAIN), Map.entry("mark", MARK),
            Map.entry("math", MATH), Map.entry("menu", LIST), Map.entry("meter", METER), Map.entry("nav", NAVIGATION), Map.entry("ol", LIST),
            Map.entry("optgroup", GROUP), Map.entry("option", OPTION), Map.entry("output", STATUS), Map.entry("p", PARAGRAPH), Map.entry("progress", PROGRESSBAR),
            Map.entry("s", DELETION), Map.entry("search", SEARCH), Map.entry("strong", STRONG), Map.entry("sub", SUBSCRIPT), Map.entry("sup", SUPERSCRIPT),
            Map.entry("table", TABLE), Map.entry("textarea", TEXTBOX), Map.entry("time", TIME), Map.entry("ul", LIST), Map.entry("video", VIDEO));
    /** 役割を消す語。 */
    private static final Set<String> PRESENTATION = Set.of("none", "presentation");
    /** 付いていれば {@code role=none} の効かない、どの要素にも書ける属性（ARIA §5.3.3・§7.2。{@code aria-hidden} は、読むものを増やさないので除く）。 */
    private static final List<String> GLOBAL = List.of("aria-label", "aria-labelledby", "aria-describedby", "aria-description", "aria-live", "aria-atomic",
            "aria-busy", "aria-controls", "aria-current", "aria-details", "aria-flowto", "aria-keyshortcuts", "aria-owns", "aria-relevant", "aria-roledescription");
    /** 中の {@code header}・{@code footer} が、頁全体のものでなくなる要素と役割。 */
    private static final Set<String> SECTIONS = Set.of("article", "aside", "main", "nav", "section");
    private static final Set<AccessibilityRole> SECTION_ROLES = Set.of(ARTICLE, COMPLEMENTARY, MAIN, NAVIGATION, REGION);

    private static final Set<String> LISTS = Set.of("dir", "menu", "ol", "ul");

    private final PageFacts page;
    /** 作者が名前を付けたか（{@code section} などは、名前が無ければ役割を持たない）。 */
    private final Predicate<HtmlNode> named;
    private final Map<HtmlNode, AccessibilityRole> known = new IdentityHashMap<>();

    RoleRules(PageFacts page, Predicate<HtmlNode> named) {
        this.page = page;
        this.named = named;
    }

    private static Map<String, AccessibilityRole> byName() {
        Map<String, AccessibilityRole> m = new HashMap<>();
        for (AccessibilityRole r : AccessibilityRole.values()) if (!r.ariaName().isEmpty()) m.put(r.ariaName(), r);
        m.put("img", IMAGE); // ARIA 1.2 までの名前
        m.put("directory", LIST); // ARIA 1.2 でやめた役割
        return Map.copyOf(m);
    }

    /** 要素の役割（役割が無ければ {@link AccessibilityRole#GENERIC}）。 */
    AccessibilityRole of(HtmlNode n) {
        if (n.nodeType != NodeType.ELEMENT) return GENERIC;
        AccessibilityRole r = known.get(n);
        if (r == null) {
            r = resolve(n);
            known.put(n, r);
        }
        return r;
    }

    private AccessibilityRole resolve(HtmlNode n) {
        String given = n.getAttribute("role");
        if (given != null) {
            for (String word : given.strip().toLowerCase(Locale.ROOT).split("\\s+")) {
                if (PRESENTATION.contains(word)) {
                    if (mustSpeak(n)) break;
                    return GENERIC;
                }
                AccessibilityRole r = BY_NAME.get(word);
                if (r != null && fits(n, r)) return r; // 名乗れない役割は飛ばし、次の候補へ
            }
        }
        return ofElement(n);
    }

    /** {@code role=none} でも役割を消せない要素か（フォーカスを受ける・どの要素にも書ける ARIA の属性が付いている）。 */
    private boolean mustSpeak(HtmlNode n) {
        for (String a : GLOBAL) if (!n.getAttributeOr(a, "").isBlank()) return true;
        return page.focusable(n);
    }

    /** 役割 {@code r} を名乗れる所に居るか（要る親・名前が無ければ名乗れない）。 */
    private boolean fits(HtmlNode n, AccessibilityRole r) {
        return switch (r) {
            case OPTION -> closest(n, Set.of(GROUP)) == LISTBOX;
            case LISTITEM -> closest(n, Set.of()) == LIST;
            case TREEITEM -> closest(n, Set.of(GROUP, TREEITEM)) == TREE;
            case REGION, FORM -> named.test(n);
            default -> true;
        };
    }

    /** {@code n} を囲む、役割のある最も近い要素の役割（役割の無い入れ物と {@code through} は通り抜ける）。 */
    AccessibilityRole closest(HtmlNode n, Set<AccessibilityRole> through) {
        HtmlNode owner = owner(n, through);
        return owner == null ? DOCUMENT : of(owner);
    }

    /** {@link #closest} の要素（無ければ null）。 */
    @Nullable
    HtmlNode owner(HtmlNode n, Set<AccessibilityRole> through) {
        for (HtmlNode a = page.parent(n); a != null && a.nodeType == NodeType.ELEMENT; a = page.parent(a)) {
            AccessibilityRole r = of(a);
            if (r != GENERIC && !through.contains(r)) return a;
        }
        return null;
    }

    // ---- 要素の決まり ----

    private AccessibilityRole ofElement(HtmlNode n) {
        AccessibilityRole plain = PLAIN.get(n.tag), r = plain != null ? plain : switch (n.tag) {
            case "a", "area" -> n.hasAttribute("href") ? LINK : GENERIC;
            case "aside" -> inside(n, Set.of("article", "aside", "nav", "section")) && !named.test(n) ? GENERIC : COMPLEMENTARY;
            case "caption" -> tableRole(n) == GENERIC ? GENERIC : CAPTION;
            case "footer" -> ofPage(n) ? CONTENTINFO : SECTIONFOOTER;
            case "header" -> ofPage(n) ? BANNER : SECTIONHEADER;
            case "img" -> decorative(n) ? GENERIC : IMAGE;
            case "input" -> input(n);
            case "li" -> listItem(n);
            case "section" -> named.test(n) ? REGION : GENERIC;
            case "select" -> SelectOptions.isDropDown(n) ? COMBOBOX : LISTBOX;
            case "summary" -> ClickActivation.isSummary(n) ? BUTTON : GENERIC;
            case "svg" -> SvgText.speaks(n) ? GENERIC : IMAGE;
            case "tbody", "tfoot", "thead" -> tableRole(n) == GENERIC ? GENERIC : ROWGROUP;
            case "td" -> tableRole(n) == GENERIC ? GENERIC : tableRole(n) == TABLE ? CELL : GRIDCELL;
            case "th" -> tableRole(n) == GENERIC ? GENERIC : headsRow(n) ? ROWHEADER : COLUMNHEADER;
            case "tr" -> tableRole(n) == GENERIC ? GENERIC : ROW;
            default -> !SvgText.graphic(n) || !named.test(n) && SvgText.child(n, "title") == null ? GENERIC : "g".equals(n.tag) ? GROUP : IMAGE;
        };
        return r == GENERIC && n.hasAttribute("popover") ? GROUP : r; // 名前の無いポップオーバーも、1 つのまとまり
    }

    private AccessibilityRole input(HtmlNode n) {
        String type = n instanceof HTMLInputElement i ? i.getType() : "text";
        return switch (type) {
            case "button", "submit", "reset", "image", "file" -> BUTTON;
            case "checkbox" -> CHECKBOX;
            case "radio" -> RADIO;
            case "range" -> SLIDER;
            case "number" -> SPINBUTTON;
            case "color" -> COLOR_WELL;
            case "hidden" -> GENERIC;
            case "search" -> suggests(n) ? COMBOBOX : SEARCHBOX;
            case "text", "email", "tel", "url" -> suggests(n) ? COMBOBOX : TEXTBOX;
            default -> TEXTBOX;
        };
    }

    /** 候補の一覧（{@code list} 属性の {@code <datalist>}）を持つ欄か。 */
    private boolean suggests(HtmlNode input) {
        String id = input.getAttribute("list");
        return id != null && page.document.getElementById(id) instanceof HtmlNode l && "datalist".equals(l.tag);
    }

    /** 飾りの画像か（{@code alt} が空で、名前も説明もほかに無い）。 */
    private boolean decorative(HtmlNode img) {
        return img.hasAttribute("alt") && img.getAttribute("alt").isEmpty() && !named.test(img) && !mustSpeak(img);
    }

    /** {@code li} の役割: 一覧の中か、一覧の外にひとつだけあれば項目。一覧でない役割を付けた {@code ul} の中では、役割を持たない。 */
    private AccessibilityRole listItem(HtmlNode li) {
        for (HtmlNode a = page.parent(li); a != null && a.nodeType == NodeType.ELEMENT; a = page.parent(a)) {
            AccessibilityRole r = of(a);
            if (r == LIST) return LISTITEM;
            if (LISTS.contains(a.tag)) return GENERIC;
            if (r != GENERIC) return LISTITEM;
        }
        return LISTITEM;
    }

    /** 表の部品 {@code n} を囲む表の役割（{@code TABLE}・{@code GRID}・{@code TREEGRID}。表でない役割を付けた表と、表の外なら {@code GENERIC}）。 */
    private AccessibilityRole tableRole(HtmlNode n) {
        for (HtmlNode a = n.parent(); a != null; a = a.parent()) {
            if (!"table".equals(a.tag)) continue;
            AccessibilityRole r = of(a);
            return r == TABLE || r == GRID || r == TREEGRID ? r : GENERIC;
        }
        return GENERIC;
    }

    /** {@code th} が行の見出しか（{@code scope}。無ければ、同じ行に見出しでないセルがあるか）。 */
    private static boolean headsRow(HtmlNode th) {
        switch (th.getAttributeOr("scope", "").strip().toLowerCase(Locale.ROOT)) {
            case "row", "rowgroup" -> {
                return true;
            }
            case "col", "colgroup" -> {
                return false;
            }
            default -> { }
        }
        if (th.parent() == null) return false;
        for (HtmlNode c : th.parent().children()) if ("td".equals(c.tag)) return true;
        return false;
    }

    /** {@code header}・{@code footer} が頁全体のものか（章や本文の中でない）。 */
    private boolean ofPage(HtmlNode n) {
        for (HtmlNode a = page.parent(n); a != null && a.nodeType == NodeType.ELEMENT; a = page.parent(a)) {
            if (SECTIONS.contains(a.tag) || SECTION_ROLES.contains(of(a))) return false;
        }
        return true;
    }

    private static boolean inside(HtmlNode n, Set<String> tags) {
        for (HtmlNode a = n.parent(); a != null; a = a.parent()) if (tags.contains(a.tag)) return true;
        return false;
    }
}
