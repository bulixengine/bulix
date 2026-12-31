package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;

/**
 * 行・帯ごとに区切る組み方（flex・grid）の塊の鍵（{@code FlowChunk#input}）が答える、子の来た箱の塊の並び。1 つの区画の行は箱の塊の境を
 * またぐので、塊は 1 つとは限らない（{@code FlowChunk#source} はその最初）。
 */
public interface ChunkInput {
    /** 触れた箱の塊の数。 */
    int runCount();

    /** 触れた {@code i} 番目の箱の塊。 */
    BoxChunk source(int i);

    /**
     * 触れた箱の塊を中に持つ {@code display: contents} の箱が並ぶ塊の数（ブロックの流れだけ。BX-369）。{@link #source} の塊が最新の木で変わったかは、
     * これらを外から順にたどってから分かる。
     */
    default int outerCount() {
        return 0;
    }

    /** {@code display: contents} の箱が並ぶ、外から {@code i} 番目の塊。 */
    default BoxChunk outer(int i) {
        throw new IndexOutOfBoundsException(i);
    }
}
