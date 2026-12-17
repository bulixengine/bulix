package com.nishiyu.enderframelib.core.kernel.memory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Off-Heap の SoA 列の確保。標準 JDK 21 のダイレクト {@link ByteBuffer} だけで作る（Panama FFM のプレビュー API も JVM フラグも要らない）。
 * 列そのものは {@link OffHeapFloatColumn}・{@link OffHeapIntColumn} で、読み書きは {@code byteBufferViewVarHandle} の static final の
 * VarHandle（C2 は単発のロード/ストアに展開する）。
 *
 * <p>先頭は 64 バイト境界（キャッシュライン）に揃え、0 クリアされる。以前はここにも入れ子の {@code float} 列があり、バインディングの直接書き込みの
 * 列（{@code BindingPatchTable}）だけが使っていた。{@link OffHeapFloatColumn} と確保・読み書き・一括の写し・境界検査が重なるので、M6a-7 B6 で
 * 1 つにした。</p>
 */
public final class OffHeapColumns {
    public static final int ALIGNMENT = 64;

    private OffHeapColumns() {}

    /** 64 バイト境界に揃ったダイレクトバッファ（0 クリア済み、ネイティブ順序）。 */
    static ByteBuffer allocateAligned(long bytes) {
        if (bytes < 0 || bytes > Integer.MAX_VALUE - ALIGNMENT) throw new IllegalArgumentException("size: " + bytes);
        ByteBuffer raw = ByteBuffer.allocateDirect((int) bytes + ALIGNMENT);
        int offset = (ALIGNMENT - raw.alignmentOffset(0, ALIGNMENT)) & (ALIGNMENT - 1); // 境界まで進める量（alignedSlice は末尾も切り詰めるので使わない）
        return raw.slice(offset, (int) bytes).order(ByteOrder.nativeOrder());
    }
}
