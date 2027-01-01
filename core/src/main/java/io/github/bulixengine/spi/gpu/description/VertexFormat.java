package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/** 頂点の属性の成分 1 つの形。シェーダではどれも {@code float} で読む。 */
@ApiStatus.AvailableSince("2.0")
public enum VertexFormat {
    /** 32 ビットの浮動小数点。 */
    FLOAT32(4),
    /** 符号なしの 1 バイト（0〜255 を 0〜1 として読む）。成分の数は 2 か 4。 */
    UNORM8(1),
    /** 符号なしの 2 バイト（0〜65535 を 0〜1 として読む）。成分の数は 2 か 4。 */
    UNORM16(2);

    public final int bytesPerComponent;

    VertexFormat(int bytesPerComponent) {
        this.bytesPerComponent = bytesPerComponent;
    }
}
