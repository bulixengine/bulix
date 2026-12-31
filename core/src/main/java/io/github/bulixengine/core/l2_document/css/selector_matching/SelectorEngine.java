package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code querySelector} / {@code querySelectorAll} の実体。
 *
 * 解いたセレクタの記憶は文書ごとの {@link SelectorQueryCache} が持つ（BX-330 ③。以前はプロセスに 1 つの static の表）。
 * {@code core/l2_document/dom} が {@code core/l2_document/css} の内部型を直接 new する循環もここで断っている。
 */
public final class SelectorEngine {

    private SelectorEngine() {}

    /**
     * セレクタリスト（{@code "a:link, a:visited"}）をパースする。無効なセレクタが 1 つでもあれば、または空なら null
     * （DOM の {@code querySelector}・{@code matches} は {@code SyntaxError} を投げる。BX-312A）。記憶しない（文書ごとの記憶は
     * {@link SelectorQueryCache}）。
     *
     * 何が壊れていたか: 以前はカンマを読み飛ばして 1 本のセレクタとして照合していた。その後も無効なリストを空のリストにして黙って
     * 何にも当てなかったので、書き損じに気づけなかった。
     */
    public static List<Selector> parse(String selector) {
        List<Selector> parsed = SelectorParser.parseList(selector == null ? "" : selector);
        // 正しいリストは空にならないので、空のリストを「無効」の印にする
        return parsed == null || parsed.isEmpty() ? null : List.copyOf(parsed);
    }

    /**
     * 疑似要素（{@code ::before} など）は要素ではないので、{@code querySelector} には当たらない。利用者の動作の擬似クラス（:hover・:focus など）は
     * {@code state}（文書の対話状態。スタイルが読むのと同じ値）で照合する。null なら属性だけの既定の状態（文書に結ばれていない節）。
     */
    private static boolean matchesAny(List<Selector> selectors, HtmlNode node, StateLookup state) {
        for (Selector s : selectors) {
            if (s.pseudoElement() == null && SelectorMatcher.matches(s, node, state)) return true;
        }
        return false;
    }

    /** 問いの間の照合の環境: 要素の状態と、{@code :scope} の指す節（問いを始めた {@code scopingRoot}。不具合 34）。 */
    private record Query(StateLookup state, HtmlNode scopingRoot) implements StateLookup {
        @Override public ElementState stateOf(HtmlNode node) { return state.stateOf(node); }

        static Query from(HtmlNode scopingRoot, StateLookup state) {
            return new Query(state != null ? state : SelectorMatcher.STATIC_ATTRIBUTES, scopingRoot);
        }
    }

    /** DOM の {@code matches}: {@code selectors} は {@link #parse} の結果。 */
    public static boolean matches(HtmlNode node, List<Selector> selectors, StateLookup state) {
        return matchesAny(selectors, node, Query.from(node, state));
    }

    /** DOM の {@code closest}: {@code node} から上の、最初に当たる要素（無ければ null）。祖先を照らす間も {@code :scope} は {@code node}。 */
    public static HtmlNode closest(HtmlNode node, List<Selector> selectors, StateLookup state) {
        Query query = Query.from(node, state);
        for (HtmlNode n = node; n != null; n = n.parent()) if (n.nodeType == NodeType.ELEMENT && matchesAny(selectors, n, query)) return n;
        return null;
    }

    /**
     * {@code selectors} は {@link #parse} の結果（無効なリストは呼び手が先に断る）。{@code state} は {@link #matchesAny} と同じ。
     * DOM §4.2.6: 当てるのは {@code root} の子孫の要素だけで、{@code root} 自身（文書・要素）と文字の節は含めない（以前は自分と文字の節も照合し、
     * {@code *} に文書の節と文字の節が当たった）。
     */
    public static HtmlNode querySelector(HtmlNode root, List<Selector> selectors, StateLookup state) {
        List<HtmlNode> found = new ArrayList<>(1);
        search(root, selectors, Query.from(root, state), found, true);
        return found.isEmpty() ? null : found.getFirst();
    }

    public static List<HtmlNode> querySelectorAll(HtmlNode root, List<Selector> selectors, StateLookup state) {
        List<HtmlNode> results = new ArrayList<>();
        search(root, selectors, Query.from(root, state), results, false);
        return results;
    }

    /**
     * {@code root} の子孫の当たる要素を文書順に {@code out} へ足す（{@code first} なら 1 つ目まで）。1 つのセレクタだけの問いが {@code #id} を持つ
     * なら、文書の id の索引から要素を引き（BX-370。以前は {@code #id} だけの問いも文書の全ての要素を照らした）、{@code #id} が主語ならその要素だけを、
     * そうでなければその要素の中（{@code #id + x}・{@code #id ~ x} なら親の中）だけを照らす。木につながっていない範囲は全てを照らす。
     */
    private static void search(HtmlNode root, List<Selector> selectors, StateLookup state, List<HtmlNode> out, boolean first) {
        Selector only = selectors.size() == 1 ? selectors.getFirst() : null;
        int at = only != null ? lastId(only) : -1;
        List<HtmlNode> named = at >= 0 ? root.elementsById(only.compounds().get(at).id) : null;
        if (named == null) {
            below(root, selectors, state, out, first);
        } else if (at == only.compounds().size() - 1) {
            for (HtmlNode n : named) {
                if (n != root && root.contains(n) && matchesAny(selectors, n, state)) out.add(n);
                if (first && !out.isEmpty()) return;
            }
        } else {
            char next = only.combinators().charAt(at);
            for (HtmlNode n : regions(root, named, next == '+' || next == '~')) if (below(n, selectors, state, out, first)) return;
        }
    }

    /** 右から見て最初の {@code #id} を持つ複合セレクタの位置（無ければ -1）。 */
    private static int lastId(Selector selector) {
        for (int i = selector.compounds().size() - 1; i >= 0; i--) if (selector.compounds().get(i).id != null) return i;
        return -1;
    }

    /** {@code named}（{@code siblings} ならその親）と {@code root} の、狭い方の部分木（文書順。重なる部分木は外側だけ）。 */
    private static List<HtmlNode> regions(HtmlNode root, List<HtmlNode> named, boolean siblings) {
        List<HtmlNode> out = new ArrayList<>(1);
        for (HtmlNode n : named) {
            HtmlNode region = siblings ? n.parent() : n;
            if (region == null) continue;
            if (region.contains(root)) return List.of(root);
            if (!root.contains(region) || out.stream().anyMatch(o -> o.contains(region))) continue;
            out.removeIf(region::contains);
            out.add(region);
        }
        return out;
    }

    /** {@code node} の子孫を照らす。{@code first} で 1 つ見つけたら true（打ち切る）。 */
    private static boolean below(HtmlNode node, List<Selector> selectors, StateLookup state, List<HtmlNode> out, boolean first) {
        for (HtmlNode child : node.children()) {
            if (child.nodeType == NodeType.ELEMENT && matchesAny(selectors, child, state)) { // 文字・注釈の節は要素ではない
                out.add(child);
                if (first) return true;
            }
            if (below(child, selectors, state, out, first)) return true;
        }
        return false;
    }
}
