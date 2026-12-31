package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code element.dataset}（HTML §3.2.6.6 の {@code DOMStringMap}）。中身を持たず、読むたびに要素の {@code data-*} 属性を見る。
 * キーは {@code data-} を外し、ハイフンの次の ASCII 小文字を大文字にした名前（{@code data-max-value} → {@code maxValue}）。
 * 書き込みと削除は逆の変換で属性へ通す（{@code NodeAttributes#set} / {@code NodeAttributes#remove}。MutationObserver と文書への知らせも同じ）。
 */
final class DatasetMap extends AbstractMap<String, String> {
    private static final String PREFIX = "data-";
    private final HtmlNode node;

    DatasetMap(HtmlNode node) {
        this.node = node;
    }

    @Override
    public String get(Object key) {
        String attr = matching(key);
        return attr != null ? node.getAttribute(attr) : null;
    }

    @Override
    public boolean containsKey(Object key) {
        return matching(key) != null;
    }

    /** キーが今の組の名前に当たる属性の名前（無ければ null。{@code max-value} は {@code maxValue} の組に当たらない）。 */
    private String matching(Object key) {
        if (!(key instanceof String name)) return null;
        String attr = attributeName(name);
        return node.hasAttribute(attr) && !hasUpper(attr) && propertyName(attr).equals(name) ? attr : null;
    }

    /** 名前に「ハイフンと ASCII 小文字」の並びがあれば {@code SyntaxError}（{@code IllegalArgumentException}）。 */
    @Override
    public String put(String key, String value) {
        for (int i = 0; i + 1 < key.length(); i++) {
            if (key.charAt(i) == '-' && isLower(key.charAt(i + 1))) {
                throw new IllegalArgumentException("SyntaxError: dataset の名前 '" + key + "' にハイフンと小文字の並びがある");
            }
        }
        String attr = attributeName(key);
        String old = node.getAttribute(attr);
        node.setAttribute(attr, value);
        return old;
    }

    @Override
    public String remove(Object key) {
        if (!(key instanceof String name)) return null;
        String attr = attributeName(name);
        String old = node.getAttribute(attr);
        node.removeAttribute(attr);
        return old;
    }

    @Override
    public Set<Map.Entry<String, String>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Map.Entry<String, String>> iterator() {
                Iterator<Map.Entry<String, String>> it = pairs().iterator();
                return new Iterator<>() {
                    private Map.Entry<String, String> last;

                    @Override
                    public boolean hasNext() {
                        return it.hasNext();
                    }

                    @Override
                    public Map.Entry<String, String> next() {
                        return last = it.next();
                    }

                    @Override
                    public void remove() {
                        if (last == null) throw new IllegalStateException();
                        DatasetMap.this.remove(last.getKey());
                        last = null;
                    }
                };
            }

            @Override
            public int size() {
                return pairs().size();
            }
        };
    }

    /** 今の属性から作る名前と値の組（属性の順。大文字を含む属性名は外す）。 */
    private List<Map.Entry<String, String>> pairs() {
        List<Map.Entry<String, String>> out = new ArrayList<>();
        for (int i = 0, n = node.attributeCount(); i < n; i++) {
            String name = node.attributeName(i);
            if (name.startsWith(PREFIX) && !hasUpper(name)) out.add(new SimpleImmutableEntry<>(propertyName(name), node.attributeValue(i)));
        }
        return out;
    }

    /** {@code data-max-value} → {@code maxValue}。 */
    static String propertyName(String attribute) {
        StringBuilder sb = new StringBuilder(attribute.length());
        for (int i = PREFIX.length(); i < attribute.length(); i++) {
            char c = attribute.charAt(i);
            if (c == '-' && i + 1 < attribute.length() && isLower(attribute.charAt(i + 1))) {
                sb.append((char) (attribute.charAt(++i) - 32));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** {@code maxValue} → {@code data-max-value}。 */
    static String attributeName(String property) {
        StringBuilder sb = new StringBuilder(PREFIX.length() + property.length() + 4).append(PREFIX);
        for (int i = 0; i < property.length(); i++) {
            char c = property.charAt(i);
            if (c >= 'A' && c <= 'Z') sb.append('-').append((char) (c + 32));
            else sb.append(c);
        }
        return sb.toString();
    }

    private static boolean isLower(char c) {
        return c >= 'a' && c <= 'z';
    }

    private static boolean hasUpper(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') return true;
        }
        return false;
    }
}
