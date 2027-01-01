package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/**
 * 矩形（CSSOM View の {@code getBoundingClientRect()}・{@code getClientRects()}、観測者の矩形。Geometry Interfaces §2 DOMRect）。
 *
 * <p>照会のたびに新しい値を返す不変の値で、{@code DOMRectReadOnly} の読み取り（{@code x}・{@code y}・{@code width}・{@code height}・
 * {@code top}・{@code right}・{@code bottom}・{@code left}）だけを持つ（Web IDL との対応表 {@code web-idl-mapping.txt} の「Java の表記差」）。
 * 幅・高さが負の矩形の {@code top}・{@code left} は小さい方の辺。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class DOMRect {

    private final double x;
    private final double y;
    private final double width;
    private final double height;

    /** {@code new DOMRect()}: 全て 0 の矩形。 */
    public DOMRect() {
        this(0, 0, 0, 0);
    }

    /** {@code new DOMRect(x, y, width, height)}。 */
    public DOMRect(double x, double y, double width, double height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getWidth() {
        return width;
    }

    public double getHeight() {
        return height;
    }

    public double getTop() {
        return Math.min(y, y + height);
    }

    public double getRight() {
        return Math.max(x, x + width);
    }

    public double getBottom() {
        return Math.max(y, y + height);
    }

    public double getLeft() {
        return Math.min(x, x + width);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DOMRect r && Double.compare(x, r.x) == 0 && Double.compare(y, r.y) == 0
                && Double.compare(width, r.width) == 0 && Double.compare(height, r.height) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(x) * 31 * 31 * 31 + Double.hashCode(y) * 31 * 31 + Double.hashCode(width) * 31 + Double.hashCode(height);
    }

    @Override
    public String toString() {
        return "DOMRect[x=" + x + ", y=" + y + ", width=" + width + ", height=" + height + "]";
    }
}
