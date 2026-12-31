package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * OpenType の ItemVariationStore（HVAR・MVAR・GDEF が使う変化量の倉）と DeltaSetIndexMap。
 * 変化量は正規化座標（avar を通した -1〜1）での各領域の倍率を掛けて足す。
 */
final class ItemVariationStore {

    private final FontData store;
    private final float[] coords;
    /** 領域ごとの倍率（座標が決まれば決まるので、初めに 1 度だけ求める）。 */
    private final float[] regionScalars;

    ItemVariationStore(FontData store, float[] coords) {
        this.store = store;
        this.coords = coords;
        this.regionScalars = regionScalars();
    }

    private float[] regionScalars() {
        int listOff = store.u32(2);
        int axes = store.u16(listOff);
        int regions = store.u16(listOff + 2);
        if (regions > 65535 || !store.inRange(listOff + 4, regions * axes * 6)) throw new MalformedFontException("bad region list");
        float[] out = new float[regions];
        for (int r = 0; r < regions; r++) {
            float s = 1f;
            for (int a = 0; a < axes && s != 0f; a++) {
                int at = listOff + 4 + (r * axes + a) * 6;
                float start = store.f2dot14(at), peak = store.f2dot14(at + 2), end = store.f2dot14(at + 4);
                float c = a < coords.length ? coords[a] : 0f;
                s *= axisScalar(c, start, peak, end);
            }
            out[r] = s;
        }
        return out;
    }

    /** 1 軸の倍率（OpenType の「領域の倍率」の規則）。 */
    static float axisScalar(float c, float start, float peak, float end) {
        if (start > peak || peak > end) return 1f;
        if (start < 0 && end > 0 && peak != 0) return 1f;
        if (peak == 0 || c == peak) return 1f;
        if (c <= start || c >= end) return 0f;
        return c < peak ? (c - start) / (peak - start) : (end - c) / (end - peak);
    }

    /** {@code (outer, inner)} の変化量（設計単位）。範囲の外は 0。 */
    float delta(int outer, int inner) {
        int dataCount = store.u16(6);
        if (outer >= dataCount) return 0f;
        int dataOff = store.u32(8 + outer * 4);
        int itemCount = store.u16(dataOff);
        if (inner >= itemCount) return 0f;
        int wordField = store.u16(dataOff + 2);
        boolean longWords = (wordField & 0x8000) != 0;
        int wordCount = wordField & 0x7FFF;
        int regionCount = store.u16(dataOff + 4);
        int wordSize = longWords ? 4 : 2, shortSize = longWords ? 2 : 1;
        int rowSize = wordCount * wordSize + (regionCount - wordCount) * shortSize;
        int row = dataOff + 6 + regionCount * 2 + inner * rowSize;
        float sum = 0f;
        int at = row;
        for (int i = 0; i < regionCount; i++) {
            int region = store.u16(dataOff + 6 + i * 2);
            int d;
            if (i < wordCount) {
                d = longWords ? store.s32(at) : store.s16(at);
                at += wordSize;
            } else {
                d = longWords ? store.s16(at) : store.s8(at);
                at += shortSize;
            }
            if (region < regionScalars.length) sum += regionScalars[region] * d;
        }
        return sum;
    }

    /**
     * DeltaSetIndexMap で {@code index} を {@code (outer << 16) | inner} にする。{@code map} が null なら
     * {@code (0, index)}。表の外の番号は最後の項目を使う。
     */
    static int mapIndex(FontData map, int index) {
        if (map == null) return index & 0xFFFF;
        int format = map.u8(0);
        int entryFormat = map.u8(1);
        int count = format == 0 ? map.u16(2) : map.u32(2);
        int dataAt = format == 0 ? 4 : 6;
        if (count == 0) return index & 0xFFFF;
        if (index >= count) index = count - 1;
        int size = ((entryFormat >> 4) & 3) + 1;
        int innerBits = (entryFormat & 0xF) + 1;
        int at = dataAt + index * size;
        int v = 0;
        for (int i = 0; i < size; i++) v = (v << 8) | map.u8(at + i);
        int outer = v >>> innerBits;
        int inner = v & ((1 << innerBits) - 1);
        return (outer << 16) | (inner & 0xFFFF);
    }
}
