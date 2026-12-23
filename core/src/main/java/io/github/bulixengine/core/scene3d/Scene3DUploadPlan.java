package io.github.bulixengine.core.scene3d;

import java.util.Arrays;

/**
 * 1 フレーム分のカリング・並べ替え・まとめ描きの結果（描画器が使い回す作業用。数は詰めた配列で持ち、大きさが足りている間は確保しない）。
 * まとめ描き 1 つ = 同じメッシュ・合成・両面・画像のノードの 1 ドロー（1 ドローで読む画像は 1 枚）。
 */
public final class Scene3DUploadPlan {
    private static final int STRIDE = 3, MESH = 0, FIRST = 1, COUNT = 2;

    private int[] sortedNodes = new int[256];
    private int instanceCount;
    private int culledCount;
    private int totalRenderableCount;
    private int[] batches = new int[16 * STRIDE];
    /** まとめ描きの合成・両面・画像（どれも最初のノードの材質から読む）。 */
    private MaterialDesc[] looks = new MaterialDesc[16];
    private int batchCount;

    void reset(int requiredCapacity) {
        Arrays.fill(looks, 0, batchCount, null); // 前のフレームの材質（画像）を手放す
        batchCount = 0;
        if (sortedNodes.length < requiredCapacity) {
            sortedNodes = new int[Math.max(requiredCapacity, sortedNodes.length * 2)];
        }
        instanceCount = 0;
        culledCount = 0;
        totalRenderableCount = 0;
    }

    void setCounts(int instanceCount, int culledCount, int totalRenderableCount) {
        this.instanceCount = instanceCount;
        this.culledCount = culledCount;
        this.totalRenderableCount = totalRenderableCount;
    }

    int[] sortedNodesArray() {
        return sortedNodes;
    }

    void addBatch(int meshId, int first, int count, MaterialDesc look) {
        if (batchCount == looks.length) {
            looks = Arrays.copyOf(looks, batchCount * 2);
            batches = Arrays.copyOf(batches, batches.length * 2);
        }
        int o = batchCount * STRIDE;
        batches[o + MESH] = meshId;
        batches[o + FIRST] = first;
        batches[o + COUNT] = count;
        looks[batchCount++] = look;
    }

    public int batchCount() {
        return batchCount;
    }

    /** まとめ描き {@code b} のメッシュの番号。 */
    public int batchMesh(int b) { return batches[b * STRIDE + MESH]; }

    /** まとめ描き {@code b} の、並べたノードの中の最初の位置。 */
    public int batchFirst(int b) { return batches[b * STRIDE + FIRST]; }

    /** まとめ描き {@code b} のノードの数。 */
    public int batchSize(int b) { return batches[b * STRIDE + COUNT]; }

    public BlendMode3D batchBlend(int b) { return looks[b].blendMode(); }

    public boolean batchDoubleSided(int b) { return looks[b].doubleSided(); }

    /** まとめ描き {@code b} のベースカラー画像（無ければ null）。 */
    public Texture3D batchTexture(int b) { return looks[b].baseColorMap(); }

    /** 描く順の {@code i} 番目のノード（写しの番号）。 */
    public int instance(int i) { return sortedNodes[i]; }

    public int instanceCount() {
        return instanceCount;
    }

    public int culledCount() {
        return culledCount;
    }

    public int totalRenderableCount() {
        return totalRenderableCount;
    }
}
