package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 文書のポインタの捕捉（W3C Pointer Lock 2.0。BX-213J）: 捕捉した要素を 1 つだけ持つ。捕捉している間、ポインタの移動は位置を変えずに
 * 相対の量（{@code movementX}・{@code movementY}）として、ボタンとホイールと一緒にこの要素へ届く。カーソルを隠して窓に閉じ込めるのはホストで、
 * 入力の振り分け（{@code InputRouter}）と一緒に {@link #element} を読む。捕捉した要素が文書から外れたら、その場で放す（{@link #removed}。戻しても、別の文書へ
 * 移しても、捕捉は続かない。BX-386）。知らせ（{@code pointerlockchange}）は今の仕事の後に送る。
 */
public final class PointerLock {
    private final DocumentContext document;
    private HtmlNode element;
    private int turns;

    public PointerLock(DocumentContext document) { this.document = document; }

    /** 捕捉している要素（無ければ null）。 */
    public HtmlNode element() { return element; }

    /** 捕捉が始まった・終わった・替わった回数。 */
    public int turns() { return turns; }

    /** 部分木 {@code subtree} がこの文書から外れた。 */
    public void removed(HtmlNode subtree) {
        if (subtree.contains(element)) release();
    }

    public void request(HtmlNode e) {
        if (!e.isConnected()) {
            fire("pointerlockerror");
        } else if (element != e) {
            set(e);
            fire("pointerlockchange");
        }
    }

    /** 捕捉を放す（{@code exitPointerLock}・{@code Esc}・窓が前面でなくなった）。 */
    public void release() {
        if (element == null) return;
        set(null);
        fire("pointerlockchange");
    }

    /** ホストが捕捉できなかった: 放して {@code pointerlockerror} を送る。 */
    public void refused() {
        if (element == null) return;
        set(null);
        fire("pointerlockerror");
    }

    private void set(HtmlNode e) {
        element = e;
        turns++;
    }

    private void fire(String type) {
        document.microtasks().queue(() -> document.events().tell(document.asNode(), CoreEvent.trusted(type, true, false)));
    }
}
