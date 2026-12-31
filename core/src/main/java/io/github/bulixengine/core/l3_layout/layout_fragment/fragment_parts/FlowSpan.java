package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/** 塊にまとめた子の範囲と、その中の流れに入らない子（箱の塊は同一性で比べる）。 */
public record FlowSpan(BoxChunk[] chunks, int[] from, int[] to, BoxChunk[] outer, BoxNode skip) {
    public int sources() {
        return chunks.length;
    }

    public BoxChunk source(int i) {
        return chunks[i];
    }

    /** 範囲の子を文書の順に訪ねる。 */
    public void forEach(java.util.function.Consumer<BoxNode> v) {
        for (int p = 0; p < chunks.length; p++) for (int i = from[p]; i < to[p]; i++) v.accept(chunks[p].get(i));
    }

    /** 範囲の最初の子。 */
    public BoxNode head() {
        return chunks[0].get(from[0]);
    }
}
