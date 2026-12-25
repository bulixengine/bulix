package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.Event;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 1 つの操作が続けて送るイベントの、届いてよい範囲（M6a-15）。イベントの受け手は、的を外すことも、別の文書（別のビュー）へ移すこともできる。操作は始まった文書の
 * 中だけで続くので、入力も、要素の既定の動作も、続きは必ずここを通して送り、送った後に続けてよいかをここへ聞く（節の {@code dispatchEvent} を続けて呼ばない）。
 */
public final class EventScope {
    private final Supplier<? extends @Nullable HtmlNode> document;

    /** {@code document} は操作の始まった文書（ビューの入力なら、ビューの今の文書）。 */
    public EventScope(Supplier<? extends @Nullable HtmlNode> document) {
        this.document = document;
    }

    /** 要素の操作（送信・リセット・閉じる・フォーカスほか）の範囲: {@code node} の今の文書。 */
    static EventScope of(HtmlNode node) {
        HtmlNode document = documentOf(node);
        return new EventScope(() -> document);
    }

    /** 節の属する文書。どの文書のものでもなければ、木の根。 */
    private static HtmlNode documentOf(HtmlNode node) {
        HtmlDocument document = DocumentLink.find(node);
        return document != null ? document : TreeOps.root(node);
    }

    /** まだこの文書のものか（木から外しただけなら、まだこの文書のもの）。 */
    public boolean owns(@Nullable HtmlNode node) {
        HtmlNode doc = document.get();
        return node != null && doc != null && (documentOf(node) == doc || TreeOps.root(node) == doc);
    }

    /** この文書の木の中にあるか。 */
    public boolean shows(@Nullable HtmlNode node) {
        return node != null && TreeOps.root(node) == document.get();
    }

    /** 文書の木の中にある {@code target} へ送る。送って、まだ木の中にあるか。 */
    public boolean send(@Nullable HtmlNode target, Event event) {
        return send(target, event, null);
    }

    /** {@link #send(HtmlNode, Event)} の、既定の動作 {@code action} を添える形（受け手が的を別の文書へ移していれば、行わない）。 */
    public boolean send(@Nullable HtmlNode target, Event event, EventDispatcher.@Nullable DefaultActionHandler action) {
        if (!shows(target)) return false;
        if (action == null) target.dispatchEvent(event);
        else target.dispatchEvent(event, e -> {
            if (owns(target)) action.executeDefaultAction(e);
        });
        return shows(target);
    }

    /** もう起きたこと（{@code input}・{@code change}・{@code blur} ほか）を知らせる。受け手が木から外していても届く。知らせて、まだこの文書のものか。 */
    public boolean tell(@Nullable HtmlNode target, Event event) {
        if (!owns(target)) return false;
        target.dispatchEvent(event);
        return owns(target);
    }
}
