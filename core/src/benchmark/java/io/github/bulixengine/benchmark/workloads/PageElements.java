package io.github.bulixengine.benchmark.workloads;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;

/** 計測の場面が触る節を、文書の順に探す。 */
public final class PageElements {
    private PageElements() { }

    /** {@code n} とその下で最初の {@code tag} の要素（無ければ null）。 */
    public static HtmlNode first(HtmlNode n, String tag) { return next(n, tag, null); }

    /** 文書の順で {@code after} より後ろにある最初の {@code tag} の要素（無ければ null）。{@code after} が null なら先頭から。 */
    public static HtmlNode next(HtmlNode n, String tag, HtmlNode after) { return search(n, tag, after, new boolean[]{after == null}); }

    private static HtmlNode search(HtmlNode n, String tag, HtmlNode after, boolean[] passed) {
        if (n == after) passed[0] = true;
        else if (passed[0] && tag.equals(n.tag)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode found = search(c, tag, after, passed);
            if (found != null) return found;
        }
        return null;
    }

    /** {@code n} の下で最初の、空白だけでない文字（無ければ null）。 */
    public static HtmlText firstText(HtmlNode n) {
        for (HtmlNode c : n.children()) {
            if (c instanceof HtmlText t && !t.getData().isBlank()) return t;
            HtmlText found = firstText(c);
            if (found != null) return found;
        }
        return null;
    }
}
