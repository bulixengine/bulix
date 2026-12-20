package io.github.bulixengine.ui;

import io.github.bulixengine.web.Comment;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.Node;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 値から子を作る場所（{@link UI#dynamic}。条件と繰り返し）。2 つの空の注釈（{@link Comment}）の間に子を置き、値が変わるたびに関数を呼んで
 * 子を並べ直す。前と同じ {@link UI#key} の子は節と購読をそのまま使い、key の無い子と消えた key の子はその場で購読を外して節を外す
 * （包む要素を足さないので、{@code ul > li} などのセレクタはそのまま当たる）。
 */
final class DynamicNode<T> extends VNode {

    private final Signal<T> source;
    private final Function<? super T, ?> render;

    DynamicNode(Signal<T> source, Function<? super T, ?> render) {
        this.source = source;
        this.render = render;
    }

    @Override
    void mount(Document doc, Scope scope, Node parent) {
        Region region = new Region(doc, scope);
        parent.appendChild(region.start);
        parent.appendChild(region.end);
        scope.own(Signals.effect(source, v -> region.update(render.apply(v))));
    }

    /** 1 つの子: 自分の範囲と、DOM の上の最初と最後の節（入れ子の場所なら注釈。中身が変わっても端は動かない）。 */
    private record Child(@Nullable Object key, Scope scope, @Nullable Node first, @Nullable Node last) {}

    private static final class Region {
        final Document doc;
        final Scope scope;
        final Comment start;
        final Comment end;
        List<Child> current = List.of();

        Region(Document doc, Scope scope) {
            this.doc = doc;
            this.scope = scope;
            this.start = doc.createComment("");
            this.end = doc.createComment("");
        }

        void update(Object output) {
            List<VNode> next = Children.nodes(output);
            Map<Object, Child> byKey = new HashMap<>();
            for (Child c : current) if (c.key() != null) byKey.put(c.key(), c);
            Set<Object> keys = new HashSet<>();
            List<Child> placed = new ArrayList<>(next.size());
            Set<Child> kept = new HashSet<>();
            for (VNode v : next) {
                Object key = v instanceof ElementNode e ? e.key : null;
                if (key != null) {
                    if (!keys.add(key)) throw new IllegalArgumentException("同じ key の子が 2 つある: " + key);
                    Child old = byKey.get(key);
                    if (old != null) {
                        placed.add(old);
                        kept.add(old);
                        continue;
                    }
                }
                Scope childScope = scope.child();
                DocumentFragment frag = doc.createDocumentFragment();
                v.mount(doc, childScope, frag);
                placed.add(new Child(key, childScope, frag.getFirstChild(), frag.getLastChild()));
                if (frag.getFirstChild() != null) end.getParentNode().insertBefore(frag, end); // 並べ替えの前に一旦終わりへ
            }
            for (Child c : current) {
                if (kept.contains(c)) continue;
                c.scope().close();
                for (Node n : range(c)) if (n.getParentNode() != null) n.getParentNode().removeChild(n);
            }
            Node parent = end.getParentNode();
            Node cursor = start.getNextSibling();
            for (Child c : placed) {
                if (c.first() == null) continue;
                if (c.first() == cursor) {
                    cursor = c.last().getNextSibling();
                    continue;
                }
                for (Node n : range(c)) parent.insertBefore(n, cursor);
            }
            current = placed;
        }

        /** 子の節（最初から最後まで。動かす前に写す）。 */
        private static List<Node> range(Child c) {
            List<Node> out = new ArrayList<>();
            if (c.first() == null) return out;
            for (Node n = c.first(); n != null; n = n.getNextSibling()) {
                out.add(n);
                if (n == c.last()) break;
            }
            return out;
        }
    }
}
