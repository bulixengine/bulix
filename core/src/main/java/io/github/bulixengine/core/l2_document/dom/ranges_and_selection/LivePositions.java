package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import org.jetbrains.annotations.Nullable;
import java.util.Set;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 文書 1 つの、生きた位置（BX-393）: DOM の範囲 {@link HtmlRange} と、文字の印 {@link TextMark}。節の増減と文字の変更の
 * たびに、変わった所を渡して直す。どちらも弱く指し、使われなくなったものは集められる。
 */
public final class LivePositions implements NodeDocument.Positions {
    private final DocumentContext document;
    /** 文書の選択（初めて求められたときに作る）。 */
    @Nullable private HtmlSelection selection;
    private final List<WeakReference<HtmlRange>> ranges = new CopyOnWriteArrayList<>();
    private final List<WeakReference<TextMark>> marks = new CopyOnWriteArrayList<>();

    public LivePositions(DocumentContext document) { this.document = document; }

    /** 文書 {@code document} の生きた位置。 */
    public static LivePositions of(NodeDocument document) { return (LivePositions) document.positions(); }

    /** 文書の選択（{@code document.getSelection()}）。 */
    public HtmlSelection selection() { return selection != null ? selection : (selection = new HtmlSelection(document)); }

    void add(HtmlRange range) { add(ranges, range); }

    void add(TextMark mark) { add(marks, mark); }

    private static <T> void add(List<WeakReference<T>> to, T made) {
        to.removeIf(ref -> ref.get() == null);
        to.add(new WeakReference<>(made));
    }

    private static <T> void each(List<WeakReference<T>> of, Consumer<T> action) {
        if (of.isEmpty()) return;
        for (WeakReference<T> ref : of) {
            T t = ref.get();
            if (t != null) action.accept(t);
        }
    }

    @Override
    public void inserted(HtmlNode parent, int index, int count) {
        each(ranges, r -> r.onInsert(parent, index, count));
    }

    @Override
    public void removing(HtmlNode removed, HtmlNode parent, int index) {
        each(ranges, r -> r.onRemove(removed, parent, index));
    }

    @Override
    public void arranging(HtmlNode parent, List<HtmlNode> now, int from, int end, List<HtmlNode> next, int nextEnd, Set<HtmlNode> stay) {
        List<HtmlRange> inside = within(parent);
        if (inside.isEmpty()) return;
        ChildMoves moves = new ChildMoves(parent, now, from, end, next, nextEnd, stay);
        moves.choose(selection == null ? null : selection.range(), selection != null && selection.backward());
        for (HtmlRange r : inside) moves.move(r);
    }

    /** {@code parent} とその子孫に境界のある範囲（無ければ空）。 */
    List<HtmlRange> within(HtmlNode parent) {
        List<HtmlRange> out = new ArrayList<>(0);
        each(ranges, r -> {
            if (parent.contains(r.startNode) || parent.contains(r.endNode)) out.add(r);
        });
        return out;
    }

    /** 文字の節（か注釈）の文字が、{@code was} の {@code [from, to)} を {@code s} に替えたものになった。 */
    @Override
    public void replaced(HtmlNode node, String was, int from, int to, String s) {
        each(ranges, r -> r.onReplaceData(node, from, to - from, s.length()));
        rewritten(node, was, from, to, s);
    }

    /** {@link #replaced} の、文字の印だけのもの（欄の値。範囲は欄の値の中を指さない）。 */
    public void rewritten(HtmlNode holder, String was, int from, int to, String s) {
        each(marks, m -> m.replaced(holder, was, from, to, s));
    }

    @Override
    public void split(HtmlNode node, int offset, HtmlNode rest) {
        each(ranges, r -> r.onSplitText(node, offset, rest));
        moved(node, offset, rest, 0);
    }

    /** 節 {@code node} の {@code start} から後ろの文字が、そのまま節 {@code to} の {@code at} から後ろへ移る（元の所からは、この後で消える）。 */
    @Override
    public void moved(HtmlNode node, int start, HtmlNode to, int at) {
        each(marks, m -> m.moved(node, start, to, at));
    }

    /** 節 {@code node} の文字が全て、前の節 {@code to} の {@code at} から後ろへまとまった（{@code node} は、この後で外れる）。 */
    @Override
    public void joined(HtmlNode node, HtmlNode to, int at) {
        each(ranges, r -> r.onJoinText(node, to, at));
        moved(node, 0, to, at);
    }

    /** 節 {@code node} の {@code [from, to)} を、利用者がこれから消す。 */
    @Override
    public void taken(HtmlNode node, int from, int to) {
        each(marks, m -> m.taken(node, from, to));
    }

    /** 部分木 {@code subtree} を、利用者がこれから消す。 */
    @Override
    public void taken(HtmlNode subtree) {
        each(marks, m -> m.taken(subtree));
    }

    /** 節 {@code node} が別の文書の節になった（この文書の知らせは、もう届かない）。 */
    @Override
    public void left(HtmlNode node) {
        each(marks, m -> m.left(node));
    }
}
