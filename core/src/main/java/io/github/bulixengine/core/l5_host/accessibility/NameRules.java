package io.github.bulixengine.core.l5_host.accessibility;

import static io.github.bulixengine.api.accessibility.AccessibilityRole.*;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.generated_content.GeneratedText;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.dom_types.AsciiWhitespace;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.form.HTMLInputElement;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 節の名前と説明（BX-222A。Accessible Name and Description Computation 1.2・HTML AAM 1.0 §4）。名前は {@code aria-labelledby} → {@code aria-label} → 要素の
 * 決まり（{@code <label>}・{@code alt}・{@code <caption>}・{@code <legend>} ほか）→ 中身の文字（許された役割だけ）→ {@code title} → {@code placeholder} の順で、
 * 初めの空でないもの。迷う所は Chrome に合わせる（{@code AccessibilityChromeParityTest}）。
 */
final class NameRules {
    /** 名前の出どころ（使った物を説明に繰り返さないために持つ）。 */
    enum From { NOTHING, ARIA, ELEMENT, CONTENT, TITLE, PLACEHOLDER }

    /** 名前と、その出どころ。 */
    record Name(String text, From from) {
        static final Name NONE = new Name("", From.NOTHING);
    }

    /** 中身の文字が名前になる役割（ARIA 1.2 §5.2.8.6。{@code math} は Chrome と同じ）。 */
    private static final Set<AccessibilityRole> FROM_CONTENT = EnumSet.of(BUTTON, CELL, CHECKBOX, COLUMNHEADER, GRIDCELL, HEADING, LINK, MATH, MENUITEM,
            MENUITEMCHECKBOX, MENUITEMRADIO, OPTION, RADIO, ROWHEADER, SWITCH, TAB, TERM, TOOLTIP, TREEITEM);
    /** 名前を付けない役割（ARIA 1.2 §5.2.8.5）。{@code title} は、名前でなく説明になる。 */
    private static final Set<AccessibilityRole> NAMELESS = EnumSet.of(CAPTION, CODE, DELETION, EMPHASIS, GENERIC, INSERTION, MARK, PARAGRAPH, STRONG, SUBSCRIPT,
            SUGGESTION, SUPERSCRIPT);

    private final PageFacts page;
    final RoleRules roles;
    final ControlValues values;

    NameRules(PageFacts page) {
        this.page = page;
        this.roles = new RoleRules(page, this::given);
        this.values = new ControlValues(page, roles, this::content);
    }

    /** 作者が名前を付けたか（{@code aria-labelledby}・{@code aria-label}・{@code title}）。 */
    private boolean given(HtmlNode n) {
        return !ariaName(n).isEmpty() || !collapse(n.getAttributeOr("title", "")).isEmpty();
    }

    private String ariaName(HtmlNode n) {
        String s = referenced(n, "aria-labelledby", null);
        return s.isEmpty() ? collapse(n.getAttributeOr("aria-label", "")) : s;
    }

    // ---- 名前 ----

    Name name(HtmlNode n) {
        AccessibilityRole role = roles.of(n);
        String s = ariaName(n);
        if (!s.isEmpty()) return new Name(s, From.ARIA);
        s = collapse(elementName(n, role));
        if (!s.isEmpty()) return new Name(s, From.ELEMENT);
        if (readsContent(n, role)) {
            s = content(n);
            if (!s.isEmpty()) return new Name(s, From.CONTENT);
        }
        if (!NAMELESS.contains(role) || namedByTitle(n)) {
            s = n.is(ElementRole.IMG) && n.hasAttribute("alt") ? "" : collapse(n.getAttributeOr("title", "")); // 空の alt は「名前は無い」の印
            if (!s.isEmpty()) return new Name(s, From.TITLE);
        }
        if (n.definition().textEntry()) {
            s = collapse(n.getAttributeOr("placeholder", ""));
            if (s.isEmpty()) s = collapse(n.getAttributeOr("aria-placeholder", ""));
            if (!s.isEmpty()) return new Name(s, From.PLACEHOLDER);
        }
        return Name.NONE;
    }

    private boolean readsContent(HtmlNode n, AccessibilityRole role) {
        if (FROM_CONTENT.contains(role)) return !n.definition().valueControl();
        if (role == ROW) {
            AccessibilityRole of = roles.closest(n, Set.of(ROWGROUP));
            return of == GRID || of == TREEGRID;
        }
        return role == GENERIC && n == page.focused && !EditableDom.isEditingHost(n); // 役割の無い要素へ移したフォーカスは、中身を読む
    }

    /** 役割は無くても、{@code title} が名前になる要素か。 */
    private static boolean namedByTitle(HtmlNode n) {
        return switch (n.tag) {
            case "abbr", "embed", "iframe", "label", "object" -> true;
            default -> false;
        };
    }

    /** 要素の決まりで付く名前（{@code title} の前まで。無ければ空）。 */
    private String elementName(HtmlNode n, AccessibilityRole role) {
        if (role == GENERIC && !n.is(ElementRole.SVG)) return "";
        String s = switch (n.tag) {
            case "button", "input", "meter", "output", "progress", "select", "textarea" -> labels(n, true);
            case "fieldset" -> firstChild(n, "legend");
            case "table" -> firstChild(n, "caption");
            default -> "";
        };
        return s.isEmpty() ? ownWords(n) : s;
    }

    /** 要素の属性などに書いてある、中身の代わりの文字（ラベルは含まない。無ければ空）。 */
    private String ownWords(HtmlNode n) {
        return switch (n.tag) {
            case "area", "img" -> n.getAttributeOr("alt", "");
            case "input" -> buttonWords(n);
            case "optgroup" -> n.getAttributeOr("label", "").isBlank() ? firstChild(n, "legend") : n.getAttribute("label");
            case "option" -> SelectOptions.label(n);
            case "svg" -> orEmpty(SvgText.child(n, "title"));
            case "table" -> n.getAttributeOr("summary", "");
            default -> SvgText.graphic(n) ? orEmpty(SvgText.child(n, "title")) : "";
        };
    }

    /** {@code <input>} のボタンの文字（ほかの種類は空）。 */
    private static String buttonWords(HtmlNode n) {
        String type = n instanceof HTMLInputElement i ? i.getType() : "";
        String value = n.getAttributeOr("value", "");
        return switch (type) {
            case "submit" -> n.hasAttribute("value") ? value : "Submit";
            case "reset" -> n.hasAttribute("value") ? value : "Reset";
            case "button" -> value;
            case "image" -> {
                String alt = n.getAttributeOr("alt", "");
                if (!alt.isBlank()) yield alt;
                if (!value.isBlank()) yield value;
                yield n.getAttributeOr("title", "").isBlank() ? "Submit" : "";
            }
            default -> "";
        };
    }

    /** 部品のラベルの文字（見えない物は除く）。{@code follow} なら、ラベルの中の {@code aria-labelledby} も辿る。 */
    private String labels(HtmlNode control, boolean follow) {
        StringBuilder out = new StringBuilder();
        for (HtmlNode label : page.labels(control)) if (!page.hidden(label)) add(out, alternative(label, control, follow));
        return out.toString();
    }

    /** 見えている最初の、{@code tag} の子の文字。 */
    private String firstChild(HtmlNode n, String tag) {
        for (HtmlNode c : n.children()) if (tag.equals(c.tag) && ("optgroup".equals(n.tag) || !page.hidden(c))) return alternative(c, n, true);
        return "";
    }

    // ---- 説明 ----

    /** 説明（{@code aria-describedby} → {@code aria-description} → 要素の決まり → 名前に使わなかった {@code title}）。 */
    String description(HtmlNode n, Name name) {
        String s = referenced(n, "aria-describedby", null);
        if (s.isEmpty()) s = collapse(n.getAttributeOr("aria-description", ""));
        if (s.isEmpty()) s = collapse(elementDescription(n, name));
        if (!s.isEmpty() || name.from == From.TITLE) return s;
        s = collapse(n.getAttributeOr("title", ""));
        return name.from == From.CONTENT && s.equals(name.text) ? "" : s;
    }

    private String elementDescription(HtmlNode n, Name name) {
        return switch (n.tag) {
            case "input" -> {
                String words = buttonWords(n);
                yield collapse(words).equals(name.text) || !n.hasAttribute("value") || imageButton(n) ? "" : words;
            }
            case "ruby" -> rubyText(n);
            case "svg" -> orEmpty(SvgText.child(n, "desc"));
            case "table" -> name.from == From.ARIA ? firstChild(n, "caption") : "";
            default -> "";
        };
    }

    /** 画像のボタンか（{@code value} を見せないので、説明にもしない）。 */
    private static boolean imageButton(HtmlNode input) {
        return "image".equalsIgnoreCase(input.getAttribute("type"));
    }

    private static String rubyText(HtmlNode ruby) {
        StringBuilder out = new StringBuilder();
        for (HtmlNode c : ruby.children()) if ("rt".equals(c.tag)) out.append(c.getTextContent());
        return out.toString();
    }

    // ---- 文字に直す（Accessible Name and Description Computation §4.3.2） ----

    /** 集めている途中の文字。 */
    private static final class Walk {
        final StringBuilder out = new StringBuilder();
        /** もう読んだ節（同じ節を 2 度は読まない）。 */
        final Set<HtmlNode> seen;
        /** 名前を求めている要素（自分の値は、自分の名前に入れない）。 */
        final HtmlNode subject;
        /** 隠した中身も読むか（指した先が、それ自体隠してあるとき）。 */
        boolean hiddenToo;
        /** {@code aria-labelledby}・{@code aria-describedby} が指した先か（その中の {@code aria-labelledby} は辿らない）。 */
        boolean referenced;
        /** 箱を作らない中身（{@code <svg>}・{@code <canvas>} の中）を読んでいるか。 */
        boolean boxless;
        /** 入れ子の項目の組（{@code role=group}）を飛ばすか（{@code treeitem} の名前は、自分の行だけ）。 */
        boolean row;

        Walk(HtmlNode subject, @Nullable Set<HtmlNode> seen) {
            this.subject = subject;
            this.seen = seen != null ? seen : Collections.newSetFromMap(new IdentityHashMap<>());
        }

        void space() {
            out.append(' ');
        }
    }

    /** 属性 {@code attribute} の指す要素の文字をつないだもの。{@code seen} は、別の名前を集めている途中なら、そこでもう読んだ節（でなければ null）。 */
    private String referenced(HtmlNode n, String attribute, @Nullable Set<HtmlNode> seen) {
        StringBuilder out = new StringBuilder();
        for (HtmlNode target : page.referenced(n, attribute)) {
            if (seen != null) seen.remove(n); // 自分も指せる
            Walk w = new Walk(n, seen);
            w.referenced = true;
            w.hiddenToo = page.hidden(target);
            element(target, w, true);
            add(out, collapse(w.out.toString()));
        }
        return out.toString();
    }

    /** ラベルや見出しになる要素 {@code n} の文字（{@code subject} の名前のために読む）。 */
    private String alternative(HtmlNode n, HtmlNode subject, boolean follow) {
        Walk w = new Walk(subject, null);
        w.seen.add(subject);
        w.referenced = !follow;
        w.boxless = page.box(n) == null; // 選択肢の組の凡例は、箱を持たない
        element(n, w, true);
        return collapse(w.out.toString());
    }

    /** 要素の中身の文字。 */
    String content(HtmlNode n) {
        Walk w = new Walk(n, null);
        w.seen.add(n);
        w.seen.addAll(page.referenced(n, "aria-actions")); // 添えた操作は、別の節として読む（ARIA 1.3 の草案）
        w.row = roles.of(n) == TREEITEM;
        children(n, w);
        return collapse(w.out.toString());
    }

    private void node(HtmlNode n, Walk w) {
        if (n.nodeType == NodeType.ELEMENT) {
            element(n, w, false);
        } else if (n.nodeType == NodeType.TEXT) {
            BoxNode box = page.box(n);
            if (box != null && box.kind == BoxKind.TEXT && (w.hiddenToo || PageFacts.visible(box))) w.out.append(box.text);
            else if (w.hiddenToo || w.boxless) w.out.append(n.text());
        }
    }

    private void element(HtmlNode n, Walk w, boolean root) {
        if (!w.seen.add(n)) return;
        BoxNode box = page.box(n);
        if (n.is(ElementRole.BR)) {
            w.space();
            return;
        }
        if (skipped(n) || w.row && roles.of(n) == GROUP || !root && !w.hiddenToo && (box == null && !w.boxless || page.ariaHidden(n))) return;
        boolean apart = !w.boxless && (box == null || !PageFacts.inline(box));
        if (apart) w.space();
        int at = w.out.length();
        String own = own(n, w, root);
        if (own != null) {
            w.out.append(own);
        } else {
            children(n, w);
            if (w.out.substring(at).isBlank() && (!NAMELESS.contains(roles.of(n)) || namedByTitle(n))) w.out.append(n.getAttributeOr("title", ""));
        }
        if (apart) w.space();
    }

    /** 中身を読まずに、要素の代わりになる文字（中身を読むなら null）。 */
    @Nullable
    private String own(HtmlNode n, Walk w, boolean root) {
        AccessibilityRole role = roles.of(n);
        if (n != w.subject && holdsValue(role)) return orEmpty(values.text(n)); // ほかの部品の名前の中にある部品は、値を読む（§4.3.2 の 2C）
        String s = root || w.referenced ? "" : referenced(n, "aria-labelledby", w.seen);
        if (s.isEmpty()) s = collapse(n.getAttributeOr("aria-label", ""));
        if (s.isEmpty() && root && w.referenced && n.definition().formControl()) s = labels(n, false);
        if (s.isEmpty() && (role != GENERIC || n.is(ElementRole.SVG))) s = ownWords(n);
        return s.isBlank() ? null : s;
    }

    private static boolean holdsValue(AccessibilityRole role) {
        return switch (role) {
            case COLOR_WELL, COMBOBOX, LISTBOX, METER, PROGRESSBAR, SCROLLBAR, SEARCHBOX, SLIDER, SPINBUTTON, TEXTBOX -> true;
            default -> false;
        };
    }

    private void children(HtmlNode n, Walk w) {
        boolean was = w.boxless;
        if (boxless(n)) w.boxless = true;
        BoxNode box = page.box(n);
        if (box != null) generated(GeneratedText.before(box), w);
        for (HtmlNode c : page.children(n)) node(c, w);
        if (box != null) generated(GeneratedText.after(box), w);
        w.boxless = was;
    }

    /** 中身に箱を作らないが、読むものがある要素か。 */
    static boolean boxless(HtmlNode n) {
        return n.is(ElementRole.SVG) || n.is(ElementRole.CANVAS);
    }

    /** 文字を持っていても、名前に入れない要素か。 */
    static boolean skipped(HtmlNode n) {
        return switch (n.tag) {
            case "datalist", "noscript", "rp", "rt", "script", "style", "template" -> true;
            default -> SvgText.unseen(n);
        };
    }

    /** {@code ::before}・{@code ::after} の文字（代わりの文字があればそれ）。 */
    private void generated(@Nullable BoxNode pseudo, Walk w) {
        if (pseudo == null || !w.hiddenToo && !PageFacts.visible(pseudo)) return;
        String alt = GeneratedText.alternative(pseudo);
        boolean apart = alt != null || !PageFacts.inline(pseudo);
        if (apart) w.space();
        w.out.append(alt != null ? alt : GeneratedText.of(pseudo));
        if (apart) w.space();
    }

    // ---- 文字列 ----

    private static void add(StringBuilder out, String s) {
        if (s.isEmpty()) return;
        if (!out.isEmpty()) out.append(' ');
        out.append(s);
    }

    private static String orEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }

    /** 前後の空白を落とし、続く空白を 1 つにする。 */
    static String collapse(String s) {
        return AsciiWhitespace.stripAndCollapse(s);
    }
}
