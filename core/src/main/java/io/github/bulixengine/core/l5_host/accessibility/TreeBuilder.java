package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.generated_content.GeneratedText;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.frame.ElementHandle;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * 今の頁から読み上げの木を作る（BX-222A。論理の側だけ。組み終えた頁を渡す）。DOM を読む順に 1 度辿り、描く要素だけを節にする。読むものの無い入れ物は節にせず、
 * 子を親へ上げる。文字は、同じ行の流れの中で続くものを 1 つの節にまとめ、行の頭と終わりの空白を落とす（描いたとおりに読む）。
 */
public final class TreeBuilder {
    private final PageFacts page;
    private final NameRules names;
    private final StateRules states;
    private final Function<HtmlNode, ElementHandle> handles;
    /** 開いたモーダルがあり、まだその中に入っていないか。 */
    private boolean behindModal;
    /** {@code aria-disabled=true} の要素の中か。 */
    private boolean dimmed;
    /** 箱を作らない中身（{@code <svg>}・{@code <canvas>} の中）を辿っているか。 */
    private boolean boxless;
    /** 作った節の数。 */
    private int size;

    private TreeBuilder(PageFacts page, Function<HtmlNode, ElementHandle> handles) {
        this.page = page;
        this.names = new NameRules(page);
        this.states = new StateRules(page, names);
        this.handles = handles;
        this.behindModal = page.state.hasActiveModal();
    }

    /**
     * {@code view} の今の頁の木（文書が無ければ null）。{@code openSelect} は一覧を開いている {@code <select>}（無ければ null）、{@code handles} は節のハンドルを作る口。
     */
    @Nullable
    public static AccessibleTree build(EngineView view, @Nullable HtmlNode openSelect, Function<HtmlNode, ElementHandle> handles) {
        if (!(view.domDocument() instanceof HtmlDocument doc) || !(doc.getDocumentElement() instanceof HtmlNode html)) return null;
        PageFacts page = new PageFacts(view, doc, view.v3().boxRoot(), openSelect);
        TreeBuilder b = new TreeBuilder(page, handles);
        Draft root = new Draft(AccessibilityRole.DOCUMENT, html);
        root.name = NameRules.collapse(doc.getTitle());
        Flow flow = new Flow();
        b.element(html, root.children, flow);
        flow.endLine();
        AccessibilityNode node = b.finish(root);
        HtmlNode current = page.focused == null ? null : page.referenced(page.focused, "aria-activedescendant").stream().findFirst().orElse(page.focused);
        return new AccessibleTree(node, b.size, current == null ? null : handles.apply(current), view.documentGeneration());
    }

    // ---- 作りかけの節 ----

    private static final class Draft {
        final AccessibilityRole role;
        HtmlNode element;
        String name = "", description = "";
        @Nullable String value;
        States states = States.NONE;
        final List<Draft> children = new ArrayList<>(0);
        /** 文字の節なら、その文字（続きを足していく）。 */
        @Nullable StringBuilder text;

        Draft(AccessibilityRole role, HtmlNode element) {
            this.role = role;
            this.element = element;
        }
    }

    /** 行の流れ 1 つ（ブロックか、行の中の原子の箱 1 つの中身）。 */
    private static final class Flow {
        /** 続きを足せる文字の節（間に別の節が入ったら null）。 */
        @Nullable Draft open;
        /** 行の頭か（空白を捨てる）。 */
        boolean start = true;
        /** 直前の文字が、行の終わりなら落とす空白か。その空白で終わる文字の節。 */
        @Nullable Draft spaced;

        /** 文字以外の物が入った。 */
        void interrupt() {
            open = null;
            spaced = null;
            start = false;
        }

        void endLine() {
            if (spaced != null) spaced.text.setLength(spaced.text.length() - 1);
            open = null;
            spaced = null;
            start = true;
        }
    }

    private AccessibilityNode finish(Draft d) {
        size++;
        List<AccessibilityNode> kids = new ArrayList<>(d.children.size());
        for (Draft c : d.children) if (c.text == null || !c.text.toString().isBlank()) kids.add(finish(c));
        String name = d.text != null ? d.text.toString() : d.name;
        return new AccessibleNode(d.role, name, d.description, d.value, d.states, handles.apply(d.element), List.copyOf(kids));
    }

    // ---- 辿る ----

    private void node(HtmlNode n, List<Draft> into, Flow flow) {
        if (n.nodeType == NodeType.ELEMENT) element(n, into, flow);
        else if (n.nodeType == NodeType.TEXT && !behindModal) text(n, into, flow);
    }

    private void text(HtmlNode n, List<Draft> into, Flow flow) {
        BoxNode box = page.box(n);
        if (box != null) {
            if (PageFacts.visible(box)) add(box.text, preserves(box), n.parent(), into, flow);
        } else if (boxless) {
            add(n.text(), false, n.parent(), into, flow);
        }
    }

    private static boolean preserves(BoxNode text) {
        return text.text.indexOf('\n') >= 0 || text.text.contains("  "); // 整えた後にも残る空白は、書いたとおりに描くもの
    }

    /** 文字 {@code s} を流れに足す。{@code keep} なら空白を保つ。 */
    private static void add(@Nullable String s, boolean keep, HtmlNode element, List<Draft> into, Flow flow) {
        if (s == null || s.isEmpty()) return;
        if (!keep) {
            if (flow.start || flow.spaced != null) s = s.stripLeading();
            if (s.isEmpty()) return;
        }
        Draft d = flow.open;
        if (d == null) {
            d = flow.open = new Draft(AccessibilityRole.TEXT, element);
            d.text = new StringBuilder();
            into.add(d);
        } else {
            while (d.element != element && !d.element.contains(element)) d.element = d.element.parent(); // 続く文字の全部を囲む要素
        }
        d.text.append(s);
        flow.start = false;
        flow.spaced = !keep && s.charAt(s.length() - 1) == ' ' ? d : null;
    }

    private void element(HtmlNode n, List<Draft> into, Flow flow) {
        BoxNode box = page.box(n);
        if (NameRules.skipped(n) || box == null && !boxless) return;
        boolean behind = behindModal;
        if (behind && !page.state.isInert(n)) behindModal = false;
        if (n.hasAttribute("inert") || page.ariaHidden(n)) {
            behindModal = behind;
            return;
        }
        if (n.is(ElementRole.BR)) {
            lineBreak(flow);
        } else if (behindModal) {
            for (HtmlNode c : page.children(n)) if (c.nodeType == NodeType.ELEMENT) element(c, into, flow);
        } else {
            shown(n, box, into, flow);
        }
        behindModal = behind;
    }

    /** 改行: 続く文字との間に入れる（行の終わりの空白は落とす）。 */
    private static void lineBreak(Flow flow) {
        Draft d = flow.open;
        flow.endLine();
        if (d == null) return;
        d.text.append('\n');
        flow.open = d;
    }

    private void shown(HtmlNode n, @Nullable BoxNode box, List<Draft> into, Flow flow) {
        boolean inline = box == null || PageFacts.inline(box), atom = !inline && atomic(box);
        if (!inline && !atom) flow.endLine();
        Flow inner = inline ? flow : new Flow();
        Draft d = box == null || PageFacts.visible(box) ? draft(n, inner) : null;
        boolean was = dimmed;
        dimmed |= "true".equalsIgnoreCase(n.getAttribute("aria-disabled"));
        if (d == null) {
            contents(n, box, into, inner);
        } else {
            into.add(d);
            if (inline) flow.open = null;
            contents(n, box, d.children, inner);
            if (inline) flow.open = null;
        }
        dimmed = was;
        if (inline && d != null && d.children.isEmpty()) flow.interrupt();
        else if (atom) flow.interrupt();
        if (!inline) inner.endLine();
    }

    /** 行の中に、1 文字のように置く箱か。 */
    private static boolean atomic(BoxNode box) {
        return switch (box.kind) {
            case INLINE_BLOCK, INLINE_FLEX, INLINE_GRID, INLINE_TABLE, INLINE, CONTENTS -> true;
            default -> false;
        };
    }

    /** 要素の節（読むものの無い入れ物なら null）。 */
    @Nullable
    private Draft draft(HtmlNode n, Flow inner) {
        AccessibilityRole role = names.roles.of(n);
        NameRules.Name name = names.name(n);
        States s = states.of(n, role, dimmed);
        String description = names.description(n, name);
        if ((role == AccessibilityRole.GENERIC || role == AccessibilityRole.ROWGROUP && "tbody".equals(n.tag)) && name.text().isEmpty() && description.isEmpty()
                && !speaks(s)) return null;
        Draft d = new Draft(role, n);
        d.name = name.text();
        d.description = description;
        d.value = names.values.of(n);
        d.states = s;
        return d;
    }

    /** 役割も名前も無くても、節にして読む状態か。 */
    private static boolean speaks(States s) {
        return s.live() != null || s.has(States.FOCUSABLE | States.FOCUSED | States.BUSY);
    }

    private void contents(HtmlNode n, @Nullable BoxNode box, List<Draft> into, Flow flow) {
        if (n.is(ElementRole.SELECT)) {
            options(n, into);
            return;
        }
        if (box != null && PageFacts.contentHidden(box) || leaf(n)) return;
        boolean was = boxless;
        if (NameRules.boxless(n)) {
            if (n.is(ElementRole.SVG) && names.roles.of(n) == AccessibilityRole.IMAGE) return; // 1 枚の絵
            boxless = true;
        }
        boolean told = toldByControl(n);
        if (box != null && !told) {
            marker(box.marker(), n, into, flow);
            generated(GeneratedText.before(box), n, into, flow);
        }
        for (HtmlNode c : page.children(n)) if (!told || c.nodeType == NodeType.ELEMENT) node(c, into, flow);
        if (box != null && !told) generated(GeneratedText.after(box), n, into, flow);
        boxless = was;
    }

    /** チェックボックスかラジオボタンの、文字だけのラベルか。同じ文字を、部品の名前として読む（Chrome と同じ）。 */
    private boolean toldByControl(HtmlNode n) {
        if (!n.is(ElementRole.LABEL)) return false;
        HtmlNode control = FormRules.labeledControl(n);
        if (control == null || !control.definition().checkable()) return false;
        BoxNode box = page.box(control);
        if (box == null || !PageFacts.visible(box) || names.name(control).from() != NameRules.From.ELEMENT) return false;
        for (HtmlNode c : n.children()) if (c.nodeType == NodeType.ELEMENT && c != control) return false;
        return true;
    }

    /** 中身を読まない部品か（値が中身を表す・描かない）。 */
    private static boolean leaf(HtmlNode n) {
        return n.definition().valueControl() || n.is(ElementRole.IMG) || n.is(ElementRole.METER) || n.is(ElementRole.PROGRESS)
                || n.is(ElementRole.VIDEO) || n.is(ElementRole.AUDIO) || n.is(ElementRole.IFRAME);
    }

    private void options(HtmlNode parent, List<Draft> into) {
        for (HtmlNode c : parent.children()) {
            if (c.nodeType != NodeType.ELEMENT) continue;
            boolean group = "optgroup".equals(c.tag);
            if (!group && !c.is(ElementRole.OPTION)) {
                options(c, into);
                continue;
            }
            if (page.ariaHidden(c) || c.hasAttribute("hidden")) continue;
            Draft d = draft(c, null);
            if (d == null) continue;
            into.add(d);
            if (group) options(c, d.children);
        }
    }

    private static void marker(@Nullable BoxNode marker, HtmlNode item, List<Draft> into, Flow flow) {
        if (marker == null || !PageFacts.visible(marker) || String.valueOf(marker.style.inherited.listStyleType).startsWith("disclosure-")) return; // 開け閉めの印は、状態で読む
        String alt = GeneratedText.alternative(marker);
        add(alt != null ? alt : GeneratedText.of(marker), false, item, into, flow);
        flow.endLine();
    }

    private static void generated(@Nullable BoxNode pseudo, HtmlNode owner, List<Draft> into, Flow flow) {
        if (pseudo == null || !PageFacts.visible(pseudo)) return;
        String alt = GeneratedText.alternative(pseudo);
        String s = alt != null ? alt : GeneratedText.of(pseudo);
        boolean inline = PageFacts.inline(pseudo);
        if (!inline) flow.endLine();
        add(s, s.indexOf('\n') >= 0, owner, into, flow);
        if (alt != null) flow.open = null;
        if (!inline) flow.endLine();
    }
}
