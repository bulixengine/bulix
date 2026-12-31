package io.github.bulixengine.core.l1_base.scene3d.geometry;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.IntFunction;

/**
 * 形の頂点（か添字、骨の番号と重み）を置く 1 枚の直接バッファ。描画器はページごとに同じ大きさの GPU のバッファを持ち、変わった形の区間だけを同じ位置へ写す
 * （世界の形の全部を 1 本に詰めると、育つたびに全部を送り直し、離れた 2 か所の変更が間の全部を汚す）。
 */
public final class GeometryPage {
    private final int stride;
    private final ByteBuffer data;
    final FreeRanges ranges;

    /**
     * @param stride 1 件のバイト数（置く物の種類も決める）
     * @param memory 中身のメモリの出所（バイト数 → バッファ）
     */
    GeometryPage(int stride, int capacity, IntFunction<ByteBuffer> memory) {
        this.stride = stride;
        this.ranges = new FreeRanges(capacity);
        this.data = memory.apply(Math.multiplyExact(capacity, stride)).order(ByteOrder.nativeOrder());
    }

    /** 頂点のページか。 */
    public boolean isVertices() { return stride == GeometryPool.VERTEX_STRIDE_BYTES; }

    /** 骨の番号と重みのページか（{@link SkinRange}。シェーダが記録として読む）。 */
    public boolean isSkin() { return stride == SkinRange.STRIDE_BYTES; }

    /** 1 件のバイト数。 */
    public int stride() { return stride; }

    public int sizeBytes() { return data.capacity(); }

    /** 中身。読むのは {@link MeshBuffers#pin} の間だけで、位置を動かさずに絶対位置で読む。 */
    public ByteBuffer data() { return data; }
}
