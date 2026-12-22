package io.github.bulixengine.common.host;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.host.ElementHandle;
import java.lang.ref.WeakReference;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公開の {@link ElementHandle} の実装（PUBLIC_API_DESIGN の M6f-4）: ビューの印・文書の世代・節の番号と、節への弱い参照。番号は文書の中で
 * 再利用されるので、等しさは番号に加えて節の実体で決める（番号を再利用した新しい要素と取り違えない）。節は不透明な参照で、フレームの照会は
 * 層の節と {@code ==} で照らすだけ（中身は読まない）。要素へ戻すのは論理の側（{@link EngineSurface} の {@code elements()}）だけ。
 *
 * @param view     ビューの印（{@link EngineSurface} が 1 つ持つ。ビューそのものは指さない）
 * @param document 文書の世代
 * @param number   節の番号（作ったときの番号。要素を外して入れ直し、番号が変わればこのハンドルは何も指さない）
 */
@ApiStatus.Internal
final class NodeHandle implements ElementHandle {
    private final Object view;
    private final long document;
    private final int number;
    private final WeakReference<HtmlNode> node;

    NodeHandle(Object view, long document, int number, HtmlNode node) {
        this.view = view;
        this.document = document;
        this.number = number;
        this.node = new WeakReference<>(node);
    }

    Object view() { return view; }
    int number() { return number; }

    /** 節（捨てられていれば null）。 */
    HtmlNode node() { return node.get(); }

    @Override public long documentGeneration() { return document; }

    /**
     * ビュー {@code view} の文書の世代 {@code document} の要素のハンドル {@code handles} の節（公開の {@code View#render} の描かない要素。
     * M6f-7B）。他のビューのハンドルは {@link IllegalArgumentException}、前の世代のハンドルは無視する。無ければ null。
     */
    static ExcludedNodes nodes(Object view, long document, java.util.Collection<? extends ElementHandle> handles) {
        Objects.requireNonNull(handles, "hidden");
        if (handles.isEmpty()) return null;
        int[] ids = new int[handles.size()];
        int n = 0;
        for (ElementHandle e : handles) {
            if (!(e instanceof NodeHandle h) || h.view != view) throw new IllegalArgumentException("他のビューの要素のハンドル");
            if (h.document == document) ids[n++] = h.number;
        }
        return ExcludedNodes.of(n == ids.length ? ids : java.util.Arrays.copyOf(ids, n));
    }

    @Override
    public boolean equals(Object o) {
        if (o == this) return true;
        if (!(o instanceof NodeHandle h) || h.view != view || h.document != document || h.number != number) return false;
        HtmlNode n = node.get();
        return n != null && n == h.node.get();
    }

    @Override
    public int hashCode() {
        return Objects.hash(System.identityHashCode(view), document, number);
    }

    @Override
    public String toString() {
        return "ElementHandle[document=" + document + ", node=" + number + "]";
    }
}
