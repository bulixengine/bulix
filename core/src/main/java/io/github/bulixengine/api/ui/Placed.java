package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Node;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link VNode} を描いて親に置いた節（子孫は含まない）。外す・並べ直すときは、最初から最後までの兄弟でなくこの節だけを動かすので、利用者が間に
 * 足した節に触れない（BX-374）。{@link UI#dynamic} の場所は中身が替わるので、聞くたびに今の節を答える。
 */
@FunctionalInterface
interface Placed {

    /** 今の節を文書の順に {@code out} へ足す。 */
    void addTo(List<Node> out);

    static Placed one(Node node) {
        return out -> out.add(node);
    }

    default List<Node> nodes() {
        List<Node> out = new ArrayList<>();
        addTo(out);
        return out;
    }
}
