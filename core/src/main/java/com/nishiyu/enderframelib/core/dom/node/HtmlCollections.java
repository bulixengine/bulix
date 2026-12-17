package com.nishiyu.enderframelib.core.dom.node;


import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.api.dom.DOMCollections.HTMLCollection;
import com.nishiyu.enderframelib.api.dom.Node;
import com.nishiyu.enderframelib.api.dom.DOMCollections.NodeList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Concrete implementations of {@link HTMLCollection} and {@link NodeList}.
 */
public final class HtmlCollections {

    private HtmlCollections() {}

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

    /**
     * A live HTMLCollection reflecting elements filtered from a node or tree.
     */
    public static final class LiveHTMLCollection implements HTMLCollection {
        private final Supplier<List<Element>> elementSupplier;

        public LiveHTMLCollection(Supplier<List<Element>> elementSupplier) {
            this.elementSupplier = elementSupplier;
        }

        @Override
        public int getLength() {
            return elementSupplier.get().size();
        }

        @Nullable
        @Override
        public Element item(int index) {
            List<Element> list = elementSupplier.get();
            if (index < 0 || index >= list.size()) return null;
            return list.get(index);
        }

        @Nullable
        @Override
        public Element namedItem(String name) {
            if (name == null || name.isEmpty()) return null;
            for (Element el : elementSupplier.get()) {
                if (name.equals(el.getId()) || name.equals(el.getAttribute("name"))) {
                    return el;
                }
            }
            return null;
        }

        @Override
        public Iterator<Element> iterator() {
            return elementSupplier.get().iterator();
        }
    }

    /**
     * A live HTMLCollection filtering child elements of a specific parent node.
     */
    public static LiveHTMLCollection forChildren(HtmlNode parent) {
        return new LiveHTMLCollection(() -> {
            List<Element> elements = new ArrayList<>();
            for (HtmlNode child : parent.children) {
                if (child instanceof Element el) {
                    elements.add(el);
                }
            }
            return elements;
        });
    }

    /** {@code getElementsByTagName}: 子孫の要素をタグ名（ASCII の大文字・小文字を区別しない。{@code *} は全て）で絞るライブなコレクション。 */
    static LiveHTMLCollection byTagName(HtmlNode root, String qualifiedName) {
        String query = qualifiedName != null ? qualifiedName.trim() : "";
        boolean all = "*".equals(query);
        return forDescendants(root, el -> all || query.equalsIgnoreCase(el.getTagName()));
    }

    /** {@code getElementsByClassName}: 空白で区切った全てのクラスを持つ子孫の要素のライブなコレクション（空の指定は常に空）。 */
    static LiveHTMLCollection byClassName(HtmlNode root, String classNames) {
        if (classNames == null || classNames.trim().isEmpty()) {
            return new LiveHTMLCollection(ArrayList::new);
        }
        String[] targets = classNames.trim().split("\\s+");
        return forDescendants(root, el -> {
            for (String t : targets) {
                if (!el.getClassList().contains(t)) return false;
            }
            return true;
        });
    }

    /** {@code querySelector}: 文書順で最初に合う子孫の要素（無ければ null）。 */
    static HtmlElement querySelector(HtmlNode root, String selectors) {
        return NodeServices.get().querySelector(root, selectors) instanceof HtmlElement he ? he : null;
    }

    /** {@code querySelectorAll}: 検索した時点の一覧（ライブでない。後の変更を映さない）。 */
    static StaticNodeList querySelectorAll(HtmlNode root, String selectors) {
        return new StaticNodeList(NodeServices.get().querySelectorAll(root, selectors));
    }

    /**
     * A live HTMLCollection matching elements by predicate across descendants.
     */
    public static LiveHTMLCollection forDescendants(HtmlNode root, Predicate<Element> predicate) {
        return new LiveHTMLCollection(() -> {
            List<Element> result = new ArrayList<>();
            collectDescendants(root, predicate, result);
            return result;
        });
    }

    private static void collectDescendants(HtmlNode current, Predicate<Element> predicate, List<Element> out) {
        for (HtmlNode child : current.children) {
            if (child instanceof Element el) {
                if (predicate.test(el)) {
                    out.add(el);
                }
            }
            collectDescendants(child, predicate, out);
        }
    }
}
