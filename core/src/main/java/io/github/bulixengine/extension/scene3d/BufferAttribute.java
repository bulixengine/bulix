package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 頂点ごとの値の並び（{@link BufferGeometry#setAttribute}）。作るときに配列を写し、後から変わらない。 */
@ApiStatus.AvailableSince("2.0")
public final class BufferAttribute {
    private final float[] values;
    private final int itemSize;

    /**
     * @param itemSize 頂点 1 つの値の数（位置・法線は 3、uv は 2、接線は 4）
     * @throws IllegalArgumentException 長さが {@code itemSize} の倍数でない・有限でない値がある
     */
    public BufferAttribute(float[] values, int itemSize) {
        if (itemSize < 1 || values.length % itemSize != 0) throw new IllegalArgumentException("length " + values.length + " is not a multiple of " + itemSize);
        for (float v : values) if (!Float.isFinite(v)) throw new IllegalArgumentException("not finite: " + v);
        this.values = values.clone();
        this.itemSize = itemSize;
    }

    public int getItemSize() { return itemSize; }

    /** 頂点の数。 */
    public int getCount() { return values.length / itemSize; }

    /** 頂点 {@code index} の {@code component} 番目の値。 */
    public float get(int index, int component) {
        if (component < 0 || component >= itemSize) throw new IndexOutOfBoundsException(component);
        return values[index * itemSize + component];
    }

    /** 値の並びの写し。 */
    public float[] toArray() { return values.clone(); }
}
