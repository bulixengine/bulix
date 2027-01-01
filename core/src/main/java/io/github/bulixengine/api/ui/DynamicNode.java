package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Comment;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.Signals;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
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
    Placed mount(Document doc, Scope scope, Node parent) {
        Region region = new Region(doc, scope);
        parent.appendChild(region.start);
        parent.appendChild(region.end);
        scope.own(Signals.effect(source, v -> region.update(render.apply(v))));
        return region;
    }

    /** 1 つの子: 自分の範囲と、置いた節。 */
    private record Child(@Nullable Object key, Scope scope, Placed placed) {}

    private static final class Region implements Placed {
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

        @Override
        public void addTo(List<Node> out) {
            out.add(start);
            for (Child c : current) c.placed().addTo(out);
            out.add(end);
        }

        /** 子を {@code output} に替える。新しい子を全て作り終えてから木に触れるので、途中で投げたら前の子がそのまま残る（BX-374）。 */
        void update(Object output) {
            Node parent = end.getParentNode();
            if (parent == null || start.getParentNode() != parent) return; // 描いた所を利用者が空にした（購読は Mount の見張りが外す）
            List<VNode> next = Children.nodes(output);
            requireUniqueKeys(next);
            List<Child> placed = build(next);
            Set<Child> kept = Collections.newSetFromMap(new IdentityHashMap<>());
            List<Node> order = new ArrayList<>(placed.size());
            for (Child c : placed) {
                kept.add(c);
                c.placed().addTo(order);
            }
            Set<Node> ours = Collections.newSetFromMap(new IdentityHashMap<>(order.size() * 2));
            ours.addAll(order);
            for (Child c : current) {
                if (kept.contains(c)) continue;
                c.scope().close();
                for (Node n : c.placed().nodes()) {
                    if (!ours.contains(n) && n.getParentNode() != null) n.getParentNode().removeChild(n);
                }
            }
            current = placed;
            Node cursor = start.getNextSibling();
            for (Node n : order) {
                while (cursor != null && cursor != end && !ours.contains(cursor)) cursor = cursor.getNextSibling(); // 利用者が足した節
                if (n == cursor) cursor = cursor.getNextSibling();
                else parent.insertBefore(n, cursor);
            }
        }

        private static void requireUniqueKeys(List<VNode> next) {
            Set<Object> keys = new HashSet<>();
            for (VNode v : next) {
                Object key = keyOf(v);
                if (key != null && !keys.add(key)) throw new IllegalArgumentException("同じ key の子が 2 つある: " + key);
            }
        }

        /** 次の子の並び（前と同じ key の子は使い回し、ほかは木の外で作る）。途中で投げたら、作った分の購読を外す。 */
        private List<Child> build(List<VNode> next) {
            Map<Object, Child> byKey = new HashMap<>();
            for (Child c : current) if (c.key() != null) byKey.put(c.key(), c);
            List<Child> placed = new ArrayList<>(next.size());
            List<Scope> fresh = new ArrayList<>();
            try {
                for (VNode v : next) {
                    Object key = keyOf(v);
                    Child old = key != null ? byKey.get(key) : null;
                    if (old != null) {
                        placed.add(old);
                        continue;
                    }
                    Scope childScope = scope.child();
                    fresh.add(childScope);
                    placed.add(new Child(key, childScope, v.mount(doc, childScope, doc.createDocumentFragment())));
                }
            } catch (RuntimeException | Error e) {
                for (Scope s : fresh) s.close();
                throw e;
            }
            return placed;
        }

        @Nullable
        private static Object keyOf(VNode v) {
            return v instanceof ElementNode e ? e.key : null;
        }
    }
}
