package io.github.bulixengine.core.dom.node;

/**
 * 文書のポインタの捕捉（W3C Pointer Lock 2.0。機能拡張の P6c）: 捕捉した要素を 1 つだけ持つ。捕捉している間、ポインタの移動は位置を変えずに
 * 相対の量（{@code movementX}・{@code movementY}）として、ボタンとホイールと一緒にこの要素へ届く。カーソルを隠して窓に閉じ込めるのはホストで、
 * 入力の振り分け（{@code InputRouter}）と一緒に {@link #element} を読む。知らせ（{@code pointerlockchange}）は今の仕事の後に送る。
 */
public final class PointerLock {
    private final HtmlDocument document;
    private HtmlNode element;

    PointerLock(HtmlDocument document) { this.document = document; }

    /** 捕捉している要素（無ければ null）。文書から外れた要素の捕捉は、ここで放す。 */
    public HtmlNode element() {
        if (element != null && !element.isConnected()) release();
        return element;
    }

    void request(HtmlNode e) {
        if (!e.isConnected()) {
            fire("pointerlockerror");
        } else if (element != e) {
            element = e;
            fire("pointerlockchange");
        }
    }

    /** 捕捉を放す（{@code exitPointerLock}・{@code Esc}・窓が前面でなくなった）。 */
    public void release() {
        if (element == null) return;
        element = null;
        fire("pointerlockchange");
    }

    /** ホストが捕捉できなかった: 放して {@code pointerlockerror} を送る。 */
    public void refused() {
        if (element == null) return;
        element = null;
        fire("pointerlockerror");
    }

    private void fire(String type) {
        document.window().queueMicrotask(() -> {
            CoreEvent e = new CoreEvent(type, true, false);
            e.markTrusted(false);
            document.dispatchEvent(e);
        });
    }
}
