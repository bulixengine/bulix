package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.InteractionState;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;

/**
 * 1 つのビューの DOM の変更を次のフレームの予約へ写す口と、入力が欄の値とホバー / 押下 / フォーカスを書く口（M4-4a で {@code UiView} から
 * 分けた部品。{@link EngineView#edits()}）。どの経路（スクリプト・ホスト・状態の値・入力）から変えても DOM の変更は 1 つの口で届く（知らせずに DOM を
 * 書く口は無い。M6a-10）。
 */
public final class DomEdits {
    private final ViewNodes view;
    private final InteractionState interaction;

    DomEdits(ViewNodes view, InteractionState interaction) {
        this.view = view;
        this.interaction = interaction;
    }

    /** 生きている文書が変わった（何が変わったかは変更台帳から読む）。次のフレームを頼む。 */
    void changed() {
        view.requestRender();
    }

    /** 押下中（:active）の要素を ID で書く（擬似要素は持ち主の要素へ。inert なら外す）。変化があれば再スタイルを要求する。 */
    public void press(String id) {
        HtmlNode node = view.findInteractiveNode(id);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setActiveNode(node)) view.requestRestyle();
    }

    /** ホバー中（:hover）の要素を ID で書く（空なら外す）。変化があれば再スタイルを要求する。 */
    public void hover(String baseId) {
        HtmlNode node = view.findInteractiveNode(baseId);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setHoveredNode(node)) view.requestRestyle();
    }

    /** フォーカス中（:focus / :focus-visible / :focus-within）の要素を ID で書く（inert なら何もしない）。変化があれば再スタイルを要求する。 */
    public void focus(String baseId, boolean focusVisible) {
        HtmlNode target = view.findInteractiveNode(baseId);
        if (target != null && interaction.isInert(target)) return;
        boolean changed = view.rootNode() instanceof HtmlDocument doc // 文書の activeElement は同じ状態から読むので、焦点イベントは文書に任せる
                ? doc.setFocusedElement(target instanceof HtmlElement el ? el : null, focusVisible)
                : interaction.setFocusedNode(target, focusVisible);
        if (changed) view.requestRestyle();
    }

    /** 利用者が欄 {@code field} に入れた値を書く（今の値と同じなら何もしない。属性の変化ではない。{@link HtmlNode#enterValue}）。 */
    public void value(HtmlNode field, String newText) {
        String text = newText != null ? newText : "";
        if (!text.equals(field.getAttribute("value"))) field.enterValue(text);
    }
}
