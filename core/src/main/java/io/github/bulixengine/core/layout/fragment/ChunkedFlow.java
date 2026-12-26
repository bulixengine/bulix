package io.github.bulixengine.core.layout.fragment;

/**
 * 子の断片の並び（Engine v3 M2a）。{@link FlowChunk} の列と、各チャンクの上端（内容ボックス基準の累積和）。不変。
 * 子の位置を確定する費用は {@code O(チャンク数 + 作り直したチャンクの中身)}（8,000 子でも 250 チャンク）。
 *
 * <p>流れの箱が始まる前の子（高さ 0 の素通しの箱・float。{@link FlowChunk#leadCount}）の位置は、親が先頭の余白を自分と
 * 相殺するかで決まるので、チャンク（親に依らず使い回す）ではなくここで解く（{@link #y}。CSS 2 §8.3.1）。</p>
 */
public final class ChunkedFlow {
    public final FlowChunk[] chunks;
    /** {@code chunks[k]} の中の位置に足す縦の位置（内容ボックス基準）。 */
    public final float[] chunkY;
    /** 最初に流れの箱が始まったチャンク（無ければ {@code chunks.length}）。 */
    private final int firstStarted;
    /** 親が先頭の余白を子と相殺するか。 */
    private final boolean collapseTop;
    /**
     * チャンクの最初の流れの箱より前の素通しの箱のうち、前のチャンク（流れの前なら親の先頭）の余白と相殺して位置が変わった箱の、親の内容ボックス
     * 基準の位置（チャンクごと。素通しでない子は NaN、無いチャンクは null。全て無ければ null。{@link StackedChunks}）。
     */
    private final float[][] carriedY;

    ChunkedFlow(FlowChunk[] chunks, float[] chunkY, int firstStarted, boolean collapseTop) {
        this(chunks, chunkY, firstStarted, collapseTop, null);
    }

    ChunkedFlow(FlowChunk[] chunks, float[] chunkY, int firstStarted, boolean collapseTop, float[][] carriedY) {
        this.chunks = chunks;
        this.chunkY = chunkY;
        this.firstStarted = firstStarted;
        this.collapseTop = collapseTop;
        this.carriedY = carriedY;
    }

    /**
     * {@code chunks[k]} の {@code i} 番目の子の border-box の上端（親の内容ボックス基準）。
     *
     * <p>流れの箱が始まる前の子は、余白の領域の上端（＝親の内容ボックスの上端）を基準に置いてある。親が先頭の余白を相殺しない
     * なら、その位置のまま（最初の流れの箱だけが相殺した余白の分下がる）。相殺するなら、素通しの箱の余白は親の余白と
     * 1 つになるので、素通しの箱の上端は親の上端（0）に来る。float は親の内容ボックスの上端から積んだ位置のまま。チャンクを跨いで余白と相殺した
     * 素通しの箱は {@link #carriedY} の位置。</p>
     */
    public float y(int k, int i) {
        FlowChunk c = chunks[k];
        boolean leading = k < firstStarted || (k == firstStarted && i < c.leadCount);
        if (leading && collapseTop && c.frags[i].collapseThrough) return 0;
        float[] carried = carriedY != null ? carriedY[k] : null;
        if (carried != null && i < carried.length && !Float.isNaN(carried[i])) return carried[i];
        return leading ? c.y[i] : chunkY[k] + c.y[i];
    }

    /** チャンク {@code k} が先頭の余白の相殺による補正を持たず、{@code chunkY[k] + chunks[k].y[i]} で一様に決まるか。 */
    public boolean isUniformChunk(int k) {
        FlowChunk c = chunks[k];
        return c.source != null && (k > firstStarted || (k == firstStarted && c.leadCount == 0)) && (carriedY == null || carriedY[k] == null);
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
     * レイアウト（{@link BlockFlow}）・描画用の木・編集が同じ規則で決める。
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
