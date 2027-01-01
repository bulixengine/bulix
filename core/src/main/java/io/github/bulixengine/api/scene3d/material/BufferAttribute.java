package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/**
 * 頂点ごとの値の並び（{@link BufferGeometry#setAttribute}）。渡した配列をそのまま持つ（写さない）。中身を書き換えたら
 * {@link BufferGeometry#update} で形へ取り込む。
 */
@ApiStatus.AvailableSince("2.0")
public final class BufferAttribute {
    private final float[] array;
    private final int itemSize;

    /**
     * @param itemSize 頂点 1 つの値の数（位置・法線は 3、uv と光は 2、色は 3 か 4、骨の番号と重みは 4）
     * @throws IllegalArgumentException 長さが {@code itemSize} の倍数でない
     */
    public BufferAttribute(float[] array, int itemSize) {
        if (itemSize < 1 || array.length % itemSize != 0) throw new IllegalArgumentException("length " + array.length + " is not a multiple of " + itemSize);
        this.array = array;
        this.itemSize = itemSize;
    }

    /** 値の配列（写しではない）。 */
    public float[] getArray() { return array; }

    public int getItemSize() { return itemSize; }

    /** 頂点の数。 */
    public int getCount() { return array.length / itemSize; }
}
