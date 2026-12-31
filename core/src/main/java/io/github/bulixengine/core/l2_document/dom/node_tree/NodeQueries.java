package io.github.bulixengine.core.l2_document.dom.node_tree;

import java.util.List;
import java.util.ServiceLoader;

/**
 * 節の木が上の層から借りる口: セレクタの照合と、解析と同じ深さの上限（どちらの実装も節より上の層にある）。{@code ServiceLoader} で見つかる。
 */
public interface NodeQueries {
    /** {@code root} の下で {@code selectors} に当たる最初の要素（無ければ null。解けなければ {@code SyntaxError}）。 */
    HtmlNode querySelector(HtmlNode root, String selectors);

    /** {@code root} の下で {@code selectors} に当たる要素の全て（文書順）。 */
    List<HtmlNode> querySelectorAll(HtmlNode root, String selectors);

    /** 要素の入れ子の深さの上限（解析と DOM の操作で同じ値）。 */
    int maxDepth();

    static NodeQueries get() { return Holder.INSTANCE; }

    /** 最初に使うときに 1 度だけ探す。 */
    final class Holder {
        private static final NodeQueries INSTANCE = load();

        private static NodeQueries load() {
            for (NodeQueries s : ServiceLoader.load(NodeQueries.class, NodeQueries.class.getClassLoader())) return s;
            throw new IllegalStateException("NodeQueries の実装（core.l2_document.dom.DomNodeServices）が見つかりません（META-INF/services を確認）");
        }

        private Holder() {}
    }
}
