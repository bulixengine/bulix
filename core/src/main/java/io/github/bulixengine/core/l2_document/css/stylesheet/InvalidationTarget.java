package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.SelectorToken;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;

import java.util.ArrayList;
import java.util.List;

/**
 * 無効化の的の絞り込み（BX-312B。Blink の invalidation set の「特徴」）: 変化の届く範囲（子孫・後続の兄弟）の中で、スタイルが変わり得る要素
 * （規則の主語）が必ず持つ特徴の和。要素はどれか 1 つを持てば的になる。複合セレクタからは最も絞れる 1 つ（id・class・属性の名前・タグの順）
 * だけを取る。主語が特徴を持たない（{@code *}・状態だけ・{@code :not()} だけ）なら {@link #ANY}（範囲の要素を全て解き直す）。
 *
 * <p>不変。作るのはシートの無効化セットを組むときだけで、問い合わせは要素ごとに特徴を照らすだけ（確保しない）。class・id・タグは
 * 子孫の Bloom（{@link SelectorIndex#subtreeBloom}）で部分木ごと足切りできる。</p>
 */
public final class InvalidationTarget {

    private static final String[] NO_NAMES = new String[0];
    /** 範囲の要素を全て解き直す。 */
    public static final InvalidationTarget ANY = new InvalidationTarget(NO_NAMES, NO_NAMES, NO_NAMES, NO_NAMES);

    /** 特徴 1 つの的を作る口（シートの無効化セットを組む間、同じ特徴の的を 1 つに揃える。{@code kind} は {@code # . [ t}）。 */
    interface Interner {
        InvalidationTarget single(char kind, String name);
    }

    private final String[] ids, classes, attributes, tags;
    private final int[] classHashes;
    /** 特徴ごとの Bloom の和。属性の特徴があれば Bloom で足切りできない（{@link #prunable} が偽）。 */
    private final long[] blooms;
    private final boolean prunable;

    private InvalidationTarget(String[] ids, String[] classes, String[] attributes, String[] tags) {
        this.ids = ids;
        this.classes = classes;
        this.attributes = attributes;
        this.tags = tags;
        this.classHashes = new int[classes.length];
        for (int i = 0; i < classes.length; i++) classHashes[i] = classes[i].hashCode();
        this.blooms = new long[ids.length + classes.length + tags.length];
        int k = 0;
        for (String s : ids) blooms[k++] = SelectorIndex.nameBits(s);
        for (String s : classes) blooms[k++] = SelectorIndex.nameBits(s);
        for (String s : tags) blooms[k++] = SelectorIndex.nameBits(s);
        this.prunable = attributes.length == 0;
    }

    /** 全ての要素が的か。 */
    public boolean isAny() { return this == ANY; }

    /**
     * 複合セレクタ 1 つに一致する要素が必ず持つ特徴（無ければ null）。{@code :is()}・{@code :where()} は、どれかの組の選択肢が全て
     * 特徴を持つならその和（選択肢の主語はこの複合セレクタと同じ要素）。{@code :not()}・{@code of S}・{@code :has()} の中は見ない。
     */
    static InvalidationTarget featureOf(SelectorToken token, Interner interner) {
        if (token.id != null) return interner.single('#', token.id);
        if (!token.classes.isEmpty()) return interner.single('.', token.classes.getFirst());
        if (!token.attrMatchers.isEmpty()) return interner.single('[', token.attrMatchers.getFirst().name());
        if (!"*".equals(token.tag)) return interner.single('t', token.tag);
        for (List<Selector> group : token.anyOfSelectors) {
            InvalidationTarget union = null;
            for (Selector alternative : group) {
                InvalidationTarget t = featureOf(alternative.subject(), interner);
                if (t == null) { union = null; break; }
                union = union == null ? t : union.or(t);
            }
            if (union != null) return union;
        }
        return null;
    }

    /** 複合セレクタの特徴。持たなければ {@link #ANY}。 */
    static InvalidationTarget of(SelectorToken token, Interner interner) {
        InvalidationTarget t = featureOf(token, interner);
        return t != null ? t : ANY;
    }

    /** 特徴 1 つの的（{@code kind} は {@code #}・{@code .}・{@code [}・{@code t}〔タグ〕）。 */
    static InvalidationTarget single(char kind, String name) {
        String[] one = {name};
        return switch (kind) {
            case '#' -> new InvalidationTarget(one, NO_NAMES, NO_NAMES, NO_NAMES);
            case '.' -> new InvalidationTarget(NO_NAMES, one, NO_NAMES, NO_NAMES);
            case '[' -> new InvalidationTarget(NO_NAMES, NO_NAMES, one, NO_NAMES);
            default -> new InvalidationTarget(NO_NAMES, NO_NAMES, NO_NAMES, one);
        };
    }

    /** 和（どちらかの的なら的）。{@link #ANY} を含めば {@link #ANY}。null は空として扱う。 */
    static InvalidationTarget or(InvalidationTarget a, InvalidationTarget b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.or(b);
    }

    private InvalidationTarget or(InvalidationTarget o) {
        if (this == ANY || o == ANY) return ANY;
        if (covers(this, o)) return this;
        if (covers(o, this)) return o;
        String[] i = merge(ids, o.ids), c = merge(classes, o.classes), a = merge(attributes, o.attributes), t = merge(tags, o.tags);
        if (i == ids && c == classes && a == attributes && t == tags) return this;
        return new InvalidationTarget(i, c, a, t);
    }

    /** {@code a} が {@code b} の的を全て含むか（null は空。確保しない）。 */
    static boolean covers(InvalidationTarget a, InvalidationTarget b) {
        if (b == null || a == b || a == ANY) return true;
        if (a == null || b == ANY) return false;
        return contains(a.ids, b.ids) && contains(a.classes, b.classes) && contains(a.attributes, b.attributes) && contains(a.tags, b.tags);
    }

    private static boolean contains(String[] a, String[] b) {
        for (String s : b) {
            boolean seen = false;
            for (String x : a) if (x.equals(s)) { seen = true; break; }
            if (!seen) return false;
        }
        return true;
    }

    private static String[] merge(String[] a, String[] b) {
        List<String> out = null;
        for (String s : b) {
            boolean seen = false;
            for (String x : a) if (x.equals(s)) { seen = true; break; }
            if (seen) continue;
            if (out == null) out = new ArrayList<>(List.of(a));
            if (!out.contains(s)) out.add(s);
        }
        return out == null ? a : out.toArray(new String[0]);
    }

    /** 要素 {@code node} が的か（照合と同じ比べ方: id・タグは文字列の一致、class は語、属性は値の有無）。 */
    public boolean matches(HtmlNode node) {
        if (this == ANY) return node.nodeType == NodeType.ELEMENT;
        if (node.nodeType != NodeType.ELEMENT) return false;
        for (String id : ids) if (id.equals(node.getId())) return true;
        for (int i = 0; i < classes.length; i++) if (SelectorIndex.hasClass(node, classes[i], classHashes[i])) return true;
        for (String tag : tags) if (tag.equals(node.tag)) return true;
        for (String a : attributes) if (node.getAttribute(a) != null) return true;
        return false;
    }

    /** {@code node} の部分木（自身を含む）に的が確実に無いか（子孫の Bloom の足切り。属性の特徴があれば足切りしない）。 */
    public boolean rejectsSubtree(HtmlNode node) {
        if (this == ANY || !prunable) return false;
        long bloom = SelectorIndex.subtreeBloom(node);
        for (long need : blooms) if (SelectorIndex.mayContain(bloom, need)) return false;
        return true;
    }

    @Override
    public String toString() {
        if (this == ANY) return "*";
        StringBuilder sb = new StringBuilder();
        for (String s : ids) sb.append(sb.isEmpty() ? "" : ",").append('#').append(s);
        for (String s : classes) sb.append(sb.isEmpty() ? "" : ",").append('.').append(s);
        for (String s : attributes) sb.append(sb.isEmpty() ? "" : ",").append('[').append(s).append(']');
        for (String s : tags) sb.append(sb.isEmpty() ? "" : ",").append(s);
        return sb.toString();
    }
}
