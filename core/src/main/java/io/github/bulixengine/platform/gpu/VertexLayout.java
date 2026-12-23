package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

/**
 * 頂点の並び（1 頂点のバイト数と属性の並び）。
 *
 * <p><b>配列と比べ方</b>: 作るときに属性の配列を写し、{@link #attrs()} は写しを返す（公開の定数 {@link #SCENE3D} も外から書き換えられない）。
 * {@link #equals} と {@link #hashCode} は配列の中身で比べる。</p>
 */
@ApiStatus.AvailableSince("2.0")
public record VertexLayout(int strideBytes, VertexAttr... attrs) {
    public static final VertexLayout NONE = new VertexLayout(0);
    /** 3D の頂点: 位置・法線・uv と、色（sRGB）・光（空・ブロック）。 */
    public static final VertexLayout SCENE3D = new VertexLayout(40,
            new VertexAttr(0, "aPos", 3, 0),
            new VertexAttr(1, "aNorm", 3, 12),
            new VertexAttr(2, "aUv", 2, 24),
            new VertexAttr(3, "aColor", 4, 32, VertexFormat.UNORM8),
            new VertexAttr(4, "aLight", 2, 36, VertexFormat.UNORM8));

    public VertexLayout {
        if (strideBytes < 0) throw new IllegalArgumentException("strideBytes must not be negative: " + strideBytes);
        attrs = attrs.clone();
        for (VertexAttr a : attrs) java.util.Objects.requireNonNull(a, "attrs");
    }

    /** 属性の並び（写し。書き換えても元の値は変わらない）。 */
    @Override
    public VertexAttr[] attrs() {
        return attrs.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof VertexLayout v && v.strideBytes == strideBytes && java.util.Arrays.equals(v.attrs, attrs);
    }

    @Override
    public int hashCode() {
        return 31 * strideBytes + java.util.Arrays.hashCode(attrs);
    }

    @Override
    public String toString() {
        return "VertexLayout[strideBytes=" + strideBytes + ", attrs=" + java.util.Arrays.toString(attrs) + "]";
    }
}
