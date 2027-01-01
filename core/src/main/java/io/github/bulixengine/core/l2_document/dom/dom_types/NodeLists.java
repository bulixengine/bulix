package io.github.bulixengine.core.l2_document.dom.dom_types;

import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/** {@link NodeList} の 2 つの形: 作ったときのままの並びと、読むたびに今の子を見る生きた並び。 */
public final class NodeLists {
    private NodeLists() {}

    /**
     * An immutable snapshot NodeList wrapping a fixed list of nodes.
     */
    public static final class StaticNodeList implements NodeList {
        private final List<Node> nodes;

        public StaticNodeList(List<? extends Node> nodes) {
            this.nodes = nodes == null || nodes.isEmpty() ? Collections.emptyList() : new ArrayList<>(nodes);
        }

        @Override
        public int getLength() {
            return nodes.size();
        }

        @Nullable
        @Override
        public Node item(int index) {
            if (index < 0 || index >= nodes.size()) return null;
            return nodes.get(index);
        }

        @Override
        public Iterator<Node> iterator() {
            return nodes.iterator();
        }
    }

    /**
     * A live NodeList reflecting a supplier of child nodes.
     */
    public static final class LiveChildNodeList implements NodeList {
        private final Supplier<List<? extends Node>> supplier;

        public LiveChildNodeList(Supplier<List<? extends Node>> supplier) {
            this.supplier = supplier;
        }

        @Override
        public int getLength() {
            List<? extends Node> list = supplier.get();
            return list != null ? list.size() : 0;
        }

        @Nullable
        @Override
        public Node item(int index) {
            List<? extends Node> list = supplier.get();
            if (list == null || index < 0 || index >= list.size()) return null;
            return list.get(index);
        }

        @Override
        public Iterator<Node> iterator() {
            List<? extends Node> list = supplier.get();
            if (list == null) return Collections.emptyIterator();
            return new ArrayList<Node>(list).iterator();
        }
    }
}
