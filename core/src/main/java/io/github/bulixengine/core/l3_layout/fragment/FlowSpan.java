package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxChunk;
import io.github.bulixengine.core.l2_document.box.BoxNode;

/** 塊にまとめた子の範囲と、その中の流れに入らない子（箱の塊は同一性で比べる）。 */
public record FlowSpan(BoxChunk[] chunks, int[] from, int[] to, BoxChunk[] outer, BoxNode skip) {
    int sources() {
        return chunks.length;
    }

    BoxChunk source(int i) {
        return chunks[i];
    }

    /** 範囲の子を文書の順に訪ねる。 */
    void forEach(java.util.function.Consumer<BoxNode> v) {
        for (int p = 0; p < chunks.length; p++) for (int i = from[p]; i < to[p]; i++) v.accept(chunks[p].get(i));
    }

    /** 範囲の最初の子。 */
    BoxNode head() {
        return chunks[0].get(from[0]);
    }
}
