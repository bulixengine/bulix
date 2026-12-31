package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.HTMLCollection;
import io.github.bulixengine.web.NodeList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Concrete implementations of {@link HTMLCollection} and {@code NodeList}.
 */
public final class HtmlCollections {

    private HtmlCollections() {}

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
            for (HtmlNode child : parent.children()) {
                if (child instanceof Element el) {
                    elements.add(el);
                }
            }
            return elements;
        });
    }

    /** {@code getElementsByTagName}: 子孫の要素をタグ名（ASCII の大文字・小文字を区別しない。{@code *} は全て）で絞るライブなコレクション。 */
    public static LiveHTMLCollection byTagName(HtmlNode root, String qualifiedName) {
        String query = qualifiedName != null ? qualifiedName.trim() : "";
        boolean all = "*".equals(query);
        return forDescendants(root, el -> all || query.equalsIgnoreCase(el.getTagName()));
    }

    /** {@code getElementsByClassName}: 空白で区切った全てのクラスを持つ子孫の要素のライブなコレクション（空の指定は常に空）。 */
    public static LiveHTMLCollection byClassName(HtmlNode root, String classNames) {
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
        for (HtmlNode child : current.children()) {
            if (child instanceof Element el) {
                if (predicate.test(el)) {
                    out.add(el);
                }
            }
            collectDescendants(child, predicate, out);
        }
    }
}
