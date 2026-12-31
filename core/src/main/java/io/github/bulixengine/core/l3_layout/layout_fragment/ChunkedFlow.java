package io.github.bulixengine.core.l3_layout.layout_fragment;

/**
 * 子の断片の並び（Engine v3 BX-170）。{@link FlowChunk} の列と、各塊の原点（内容ボックス基準）。不変。
 * 子の位置を確定する費用は {@code O(塊の数 + 作り直した塊の中身)}（8,000 子でも 250 塊）。
 */
public final class ChunkedFlow {
    public final FlowChunk[] chunks;
    /** {@code chunks[k]} の中の位置に足す縦の位置（内容ボックス基準）。 */
    public final float[] chunkY;

    public ChunkedFlow(FlowChunk[] chunks, float[] chunkY) {
        this.chunks = chunks;
        this.chunkY = chunkY;
    }

    /** {@code chunks[k]} の {@code i} 番目の子の border-box の上端（親の内容ボックス基準）。 */
    public float y(int k, int i) {
        return chunkY[k] + chunks[k].y[i];
    }

    /** 塊 {@code k} が使い回しの鍵を持つか（シーンが塊ごとに組み、使い回し、窓の外なら組まない）。 */
    public boolean isKeyed(int k) {
        return chunks[k].source != null;
    }

    /** 子の断片を順に訪ねる。{@code x}, {@code y} は親の内容ボックス基準の border-box の左上。 */
    public interface Visitor {
        void visit(LayoutFragment child, float x, float y);
    }

    public void forEach(Visitor v) {
        for (int k = 0; k < chunks.length; k++) {
            FlowChunk c = chunks[k];
            for (int i = 0; i < c.frags.length; i++) v.visit(c.frags[i], c.x[i], y(k, i));
        }
    }

    /**
     * 箱の最初の行を持つ匿名の行の塊（混在の流れ。前に流れの中のブロックがあれば最初の行はその中で、null）。{@code ::first-line} の掛かる行の塊を
     * レイアウト（{@code BlockFlow}）・描画用の木・編集が同じ規則で決める。
     */
    public LayoutFragment firstLines() {
        for (FlowChunk c : chunks) {
            for (LayoutFragment f : c.frags) {
                if (f.box == null) {
                    if (f.lines != null) return f;
                } else if (!f.box.style.facts.floating) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 子の断片の総数。 */
    public int size() {
        int n = 0;
        for (FlowChunk c : chunks) n += c.frags.length;
        return n;
    }
}
