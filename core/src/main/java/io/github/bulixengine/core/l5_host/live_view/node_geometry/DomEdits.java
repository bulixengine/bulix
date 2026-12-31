package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 1 つのビューの DOM の変更を次のフレームの予約へ写す口と、入力が欄の値とホバー / 押下 / フォーカスを書く口（BX-247A で {@code UiView} から
 * 分けた部品。{@code EngineView#edits()}）。どの経路（スクリプト・ホスト・状態の値・入力）から変えても DOM の変更は 1 つの口で届く（知らせずに DOM を
 * 書く口は無い。BX-382）。
 */
public final class DomEdits {
    private final ViewNodes view;
    private final InteractionState interaction;
    private long changes;

    public DomEdits(ViewNodes view, InteractionState interaction) {
        this.view = view;
        this.interaction = interaction;
    }

    /** 生きている文書が変わった（何が変わったかは変更台帳から読む）。次のフレームを頼む。 */
    public void changed() {
        changes++;
        view.requestRender();
    }

    /** 文書の変わった数（描く物の変わらない {@code aria-*} の属性や {@code setCustomValidity} も数える。論理の側）。 */
    public long changes() { return changes; }

    /** 押下中（:active）の要素を書く（null・文書に無い・inert なら外す）。変化があれば再スタイルを要求する。 */
    public void press(HtmlNode target) {
        HtmlNode node = inDocument(target);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setActiveNode(node)) view.requestRestyle();
    }

    /** ホバー中（:hover）の要素を書く（null なら外す）。変化があれば再スタイルを要求する。 */
    public void hover(HtmlNode target) {
        HtmlNode node = inDocument(target);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setHoveredNode(node)) view.requestRestyle();
    }

    /** フォーカス中（:focus / :focus-visible / :focus-within）の要素を書く（null なら外し、inert なら何もしない）。変化があれば再スタイルを要求する。 */
    public void focus(HtmlNode to, boolean focusVisible) {
        HtmlNode target = inDocument(to);
        if (target != null && interaction.isInert(target)) return;
        boolean changed = view.rootNode() instanceof HtmlDocument doc // 文書の activeElement は同じ状態から読むので、焦点イベントは文書に任せる
                ? doc.setFocusedElement(target instanceof HtmlElement el ? el : null, focusVisible)
                : interaction.setFocusedNode(target, focusVisible);
        if (changed) view.requestRestyle();
    }

    /** {@code node} がこの文書の木にあればそのまま、無ければ null。 */
    private HtmlNode inDocument(HtmlNode node) {
        HtmlNode root = view.rootNode();
        return node != null && root != null && root.contains(node) ? node : null;
    }

    /** 利用者が欄 {@code field} に入れた値を書く（今の値と同じなら何もしない。属性の変化ではない。{@link HtmlNode#enterValue}）。 */
    public void value(HtmlNode field, String newText) {
        String text = newText != null ? newText : "";
        if (!text.equals(field.getAttribute("value"))) field.enterValue(text);
    }
}
