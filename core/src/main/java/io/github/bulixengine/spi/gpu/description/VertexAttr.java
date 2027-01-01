package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/** 頂点の属性 1 つ（シェーダの入力の番号・名前・成分の数・頂点の中のバイト位置・成分の形）。 */
@ApiStatus.AvailableSince("2.0")
public record VertexAttr(int location, String name, int components, int offsetBytes, VertexFormat format) {
    public VertexAttr {
        if (components < 1 || components > 4) throw new IllegalArgumentException("components: " + components);
        java.util.Objects.requireNonNull(format, "format");
        if (format != VertexFormat.FLOAT32 && components % 2 != 0) throw new IllegalArgumentException(format + " components: " + components);
    }

    /** 成分が {@link VertexFormat#FLOAT32} の属性。 */
    public VertexAttr(int location, String name, int components, int offsetBytes) {
        this(location, name, components, offsetBytes, VertexFormat.FLOAT32);
    }
}
