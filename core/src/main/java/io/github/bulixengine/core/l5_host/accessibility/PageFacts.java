package io.github.bulixengine.core.l5_host.accessibility;

import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.UiFocus;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.Visibility;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 読み上げの木を 1 つ作る間だけの、頁の見方（BX-222A）: 節の箱（描くか・見えるか・整えた文字）、{@code aria-owns} を当てた親子、部品のラベル、フォーカス。
 * 作り終えたら捨てる（ビューに控えを置かない）。
 */
final class PageFacts {
    final HtmlDocument document;
    final InteractionState state;
    /** フォーカスのある節（無ければ null）。 */
    @Nullable final HtmlNode focused;
    /** 一覧を開いている {@code <select>}（無ければ null）。 */
    @Nullable final HtmlNode openSelect;

    private final Map<HtmlNode, BoxNode> boxes = new IdentityHashMap<>();
    /** {@code aria-owns} で引き取った子（引き取った親 → 子、子 → 引き取った親）。 */
    private final Map<HtmlNode, List<HtmlNode>> adopted = new IdentityHashMap<>();
    private final Map<HtmlNode, HtmlNode> adopters = new IdentityHashMap<>();
    /** 部品 → そのラベル（文書の順。初めて尋ねたときに作る）。 */
    @Nullable private Map<HtmlNode, List<HtmlNode>> labels;

    PageFacts(EngineView view, HtmlDocument document, @Nullable BoxNode root, @Nullable HtmlNode openSelect) {
        this.document = document;
        this.state = view.interactionState();
        this.focused = state.focusedNode();
        this.openSelect = openSelect;
        if (root != null) index(root);
        adopt(document);
    }

    private void index(BoxNode b) {
        if (b.kind == BoxKind.NONE) return;
        if (b.node != null && !b.generated()) boxes.put(b.node, b);
        for (int i = 0, n = b.children.chunkCount(); i < n; i++) {
            var chunk = b.children.chunk(i);
            for (int j = 0; j < chunk.size(); j++) index(chunk.get(j));
        }
    }

    // ---- 箱 ----

    /** 節の箱（描かない節は null）。 */
    @Nullable
    BoxNode box(HtmlNode node) {
        return boxes.get(node);
    }

    /** {@code visibility} が見える箱か。 */
    static boolean visible(BoxNode box) {
        Visibility v = box.style.inherited.visibility;
        return v == null || v == Visibility.VISIBLE;
    }

    /** 中身を描かない箱か（{@code content-visibility: hidden}）。 */
    static boolean contentHidden(BoxNode box) {
        return box.style.rare.contentVisibility == CssKeywords.ContentVisibility.HIDDEN;
    }

    /** 行の流れの中の箱か（ブロック・原子の箱は、前後の文字と語が続かない）。 */
    static boolean inline(BoxNode box) {
        if (box.generated() && box.style.box.display == null) return box.kind == BoxKind.INLINE || box.kind == BoxKind.INLINE_BLOCK; // ボタンの疑似要素は、箱では原子
        return (box.kind == BoxKind.INLINE || box.kind == BoxKind.CONTENTS) && !box.def.atomic();
    }

    // ---- 親子 ----

    /** {@code node} の下の {@code aria-owns} を読む。描いていないか、支援技術から隠した要素は引き取れず、描いていない要素は引き取られない（ARIA 1.3 §6.6）。 */
    private void adopt(HtmlNode node) {
        if (node.nodeType == NodeType.ELEMENT) {
            if (box(node) == null || ariaHidden(node)) return;
            for (HtmlNode child : referenced(node, "aria-owns")) {
                if (box(child) == null || adopters.containsKey(child) || encloses(child, node)) continue; // 先に書いた親が勝つ。祖先は引き取れない
                adopters.put(child, node);
                adopted.computeIfAbsent(node, k -> new ArrayList<>()).add(child);
            }
        }
        for (HtmlNode c : node.children()) adopt(c);
    }

    /** 今までの引き取りも含めて、{@code outer} が {@code inner} か、その祖先か。 */
    private boolean encloses(HtmlNode outer, HtmlNode inner) {
        for (HtmlNode a = inner; a != null; a = parent(a)) if (a == outer) return true;
        return false;
    }

    /** 読む順の子（{@code aria-owns} で引き取った子は後ろに足し、引き取られた子は除く）。 */
    List<HtmlNode> children(HtmlNode node) {
        if (adopters.isEmpty()) return node.children();
        List<HtmlNode> out = new ArrayList<>(node.children());
        out.removeIf(c -> adopters.containsKey(c) && adopters.get(c) != node);
        for (HtmlNode c : adopted.getOrDefault(node, List.of())) if (!out.contains(c)) out.add(c);
        return out;
    }

    /** 読み上げの木の上の親（引き取られていれば、引き取った親）。 */
    @Nullable
    HtmlNode parent(HtmlNode node) {
        HtmlNode by = adopters.isEmpty() ? null : adopters.get(node);
        return by != null ? by : node.parent();
    }

    /** 属性 {@code name}（id の並び）が指す要素（無い id は飛ばす）。 */
    List<HtmlNode> referenced(HtmlNode node, String name) {
        String ids = node.getAttribute(name);
        if (ids == null || ids.isBlank()) return List.of();
        List<HtmlNode> out = new ArrayList<>(1);
        for (String id : ids.strip().split("\\s+")) if (document.getElementById(id) instanceof HtmlElement el) out.add(el);
        return out;
    }

    // ---- 部品 ----

    /** 部品 {@code control} のラベル（文書の順）。 */
    List<HtmlNode> labels(HtmlNode control) {
        if (labels == null) {
            labels = new IdentityHashMap<>();
            collectLabels(document);
        }
        return labels.getOrDefault(control, List.of());
    }

    private void collectLabels(HtmlNode node) {
        if (node.is(ElementRole.LABEL)) {
            HtmlNode control = FormRules.labeledControl(node);
            if (control != null) labels.computeIfAbsent(control, k -> new ArrayList<>(1)).add(node);
        }
        for (HtmlNode c : node.children()) collectLabels(c);
    }

    /** フォーカスを受けられる要素か（描かれていて、使えるもの）。 */
    boolean focusable(HtmlNode node) {
        BoxNode box = box(node);
        return box != null && box.kind != BoxKind.CONTENTS && visible(box) && UiFocus.acceptsFocus(node);
    }

    /** フォーカスのある節か、それを含む要素か。 */
    boolean holdsFocus(HtmlNode node) {
        return focused != null && node.contains(focused);
    }

    // ---- 隠した節 ----

    /** 支援技術から隠した要素か（{@code aria-hidden=true}。フォーカスを含む要素では効かない。ARIA §6.6）。 */
    boolean ariaHidden(HtmlNode node) {
        return "true".equalsIgnoreCase(node.getAttribute("aria-hidden")) && !holdsFocus(node);
    }

    /** 読み上げの対象でない節か（描かない・見えない・支援技術から隠した。祖先も見る）。 */
    boolean hidden(HtmlNode node) {
        BoxNode box = box(node);
        if (box == null || !visible(box)) return true;
        for (HtmlNode a = node; a != null; a = parent(a)) if (a.nodeType == NodeType.ELEMENT && ariaHidden(a)) return true;
        return false;
    }
}
