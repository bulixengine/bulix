package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.DocumentFragment;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.ParentNode;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * 入れ物へ描いた部分木と、その購読の持ち主（{@link UI#render} が返す）。購読は次のどれかで外れる:
 * <ul>
 *   <li>{@link #render} で同じ入れ物へ描き直す（その場で）</li>
 *   <li>{@link #close}（その場で。描いた節も入れ物から外す）</li>
 *   <li>描いた節が全て、外から文書の木から外された（{@code MutationObserver} の知らせ、つまり文書のマイクロタスクの checkpoint で判定する。
 *   それまでに木のどこかへ付け直されていれば外さない）</li>
 *   <li>文書が終わる（ビューを閉じる・別の文書を読み込むと、ホストが前の {@code Window} へ {@code pagehide} を送る）</li>
 * </ul>
 * {@link UI#dynamic} が入れ替えた子の購読は、その場で外れる。UI はホスト（ビュー）を参照しない。
 */
@ApiStatus.AvailableSince("2.0")
public final class Mount implements AutoCloseable {

    private final Node container;
    private final Document doc;
    private final @Nullable Window window;
    private final @Nullable MutationObserver observer;
    private final @Nullable EventListener onPageHide;
    /** 見張る木の根（描いたときの入れ物の根。文書に入っていれば文書）。 */
    private final Node observedRoot;
    private Scope scope;
    private Placed placed;
    private boolean closed;

    Mount(VNode vnode, Node container) {
        this.container = Objects.requireNonNull(container, "container");
        if (!(container instanceof ParentNode)) throw new IllegalArgumentException("子を持てない節には描けない: " + container);
        this.doc = container instanceof Document d ? d : container.getOwnerDocument();
        if (doc == null) throw new IllegalArgumentException("文書に属さない入れ物: " + container);
        this.window = doc.getDefaultView();
        this.observedRoot = container.getRootNode();
        if (window != null) {
            onPageHide = e -> dispose();
            window.addEventListener("pagehide", onPageHide);
            observer = window.newMutationObserver((records, o) -> checkStillAttached());
            observer.observe(observedRoot, MutationObserverInit.builder().childList(true).subtree(true).build());
        } else {
            onPageHide = null;
            observer = null;
        }
        try {
            draw(Objects.requireNonNull(vnode, "vnode"));
        } catch (RuntimeException | Error e) {
            dispose();
            throw e;
        }
    }

    /**
     * 同じ入れ物へ描き直す（前の購読はその場で外し、入れ物の子を入れ替える）。{@code vnode} を描く途中で例外が投げられたら、前に描いた中身と
     * 購読をそのまま残して投げる（{@code vnode} に渡した DOM の節は、もう前の場所から動いていることがある）。
     */
    public void render(VNode vnode) {
        Objects.requireNonNull(vnode, "vnode");
        if (closed) throw new IllegalStateException("閉じた Mount には描けない");
        draw(vnode);
    }

    private void draw(VNode vnode) {
        Scope next = new Scope(null);
        DocumentFragment frag = doc.createDocumentFragment();
        Placed drawn;
        try {
            drawn = vnode.mount(doc, next, frag);
        } catch (RuntimeException | Error e) {
            next.close();
            throw e;
        }
        if (scope != null) scope.close();
        scope = next;
        placed = drawn;
        ((ParentNode) container).replaceChildren(frag);
    }

    /** 描いた節が見張る木から全て外れていれば購読を外す（どこかへ付け直されていれば何もしない）。 */
    private void checkStillAttached() {
        if (closed) return;
        List<Node> nodes = placed.nodes();
        for (Node n : nodes) if (observedRoot.contains(n)) return;
        if (!nodes.isEmpty()) dispose();
    }

    /** 購読を外し、描いた節を入れ物から外す（利用者が入れ物に足した節は、描いた節の間にあっても残る）。何度呼んでもよい。 */
    @Override
    public void close() {
        if (closed) return;
        dispose();
        for (Node n : placed.nodes()) if (n.getParentNode() == container) container.removeChild(n);
    }

    /** 購読だけを外す（節はそのまま）。 */
    private void dispose() {
        if (closed) return;
        closed = true;
        if (scope != null) scope.close();
        if (observer != null) observer.disconnect();
        if (window != null) window.removeEventListener("pagehide", onPageHide);
    }

    public boolean isClosed() {
        return closed;
    }

    /** 持っている購読の数（子の範囲を含む。試験が積もりを数える）。 */
    int ownedCount() {
        return closed || scope == null ? 0 : scope.size();
    }
}
