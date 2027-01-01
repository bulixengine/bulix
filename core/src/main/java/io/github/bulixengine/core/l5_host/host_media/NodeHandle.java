package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.lang.ref.WeakReference;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公開の {@link ElementHandle} の実装（計画書 §2.5 の BX-362）: ビューの印・文書の世代・節の番号と、節への弱い参照。番号は文書の中で
 * 再利用されるので、等しさは番号に加えて節の実体で決める（番号を再利用した新しい要素と取り違えない）。節は不透明な参照で、フレームの照会は
 * 層の節と {@code ==} で照らすだけ（中身は読まない）。要素へ戻すのは論理の側（{@code EngineSurface} の {@code elements()}）だけ。
 *
 * @param view     ビューの印（{@code EngineSurface} が 1 つ持つ。ビューそのものは指さない）
 * @param document 文書の世代
 * @param number   節の番号（作ったときの番号。外した要素が戻れば同じ番号に戻る。外している間にその番号がほかの要素へ渡っていれば別の番号になり、
 *                 このハンドルは何も指さない。BX-386）
 */
@ApiStatus.Internal
public final class NodeHandle implements ElementHandle {
    private final Object view;
    private final long document;
    private final int number;
    private final WeakReference<HtmlNode> node;

    public NodeHandle(Object view, long document, int number, HtmlNode node) {
        this.view = view;
        this.document = document;
        this.number = number;
        this.node = new WeakReference<>(node);
    }

    public Object view() { return view; }
    public int number() { return number; }

    /** 節（捨てられていれば null）。 */
    public HtmlNode node() { return node.get(); }

    @Override public long documentGeneration() { return document; }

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
