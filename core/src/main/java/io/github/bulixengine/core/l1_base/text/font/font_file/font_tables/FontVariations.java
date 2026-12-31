package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.util.ArrayList;
import java.util.List;

/**
 * 可変書体の軸（{@code fvar}）・名前付きインスタンス・座標の正規化（{@code avar}）と、決めた座標での
 * 送り幅（{@code HVAR}）・縦の寸法（{@code MVAR}）の変化量。字形の輪郭の変化量は {@code GlyphVariations}。
 */
public final class FontVariations {

    static final int WGHT = FontData.tag("wght");
    static final int ITAL = FontData.tag("ital");

    /** 1 本の軸。値は利用者の単位（{@code wght} なら 100〜900）。 */
    public record Axis(int tag, float min, float def, float max) {}

    /** 名前付きインスタンス。{@code coords} は軸の順の利用者の単位。 */
    public record Instance(int subfamilyNameId, float[] coords) {}

    private FontVariations() {}

    /** {@code fvar} の軸。可変でなければ空。 */
    public static List<Axis> axes(SfntFace face) {
        FontData fvar = face.table("fvar");
        if (fvar == null) return List.of();
        try {
            int axesAt = fvar.u16(4);
            int count = fvar.u16(8);
            int size = fvar.u16(10);
            if (size < 20 || count > 64) return List.of();
            List<Axis> out = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int a = axesAt + i * size;
                out.add(new Axis(fvar.tagAt(a), (float) fvar.fixed(a + 4), (float) fvar.fixed(a + 8), (float) fvar.fixed(a + 12)));
            }
            return out;
        } catch (MalformedFontException e) {
            return List.of();
        }
    }

    /** {@code fvar} の名前付きインスタンス。 */
    public static List<Instance> instances(SfntFace face) {
        FontData fvar = face.table("fvar");
        if (fvar == null) return List.of();
        try {
            int axesAt = fvar.u16(4);
            int axisCount = fvar.u16(8);
            int axisSize = fvar.u16(10);
            int count = fvar.u16(12);
            int size = fvar.u16(14);
            if (axisCount > 64 || count > 4096 || size < 4 + axisCount * 4) return List.of();
            int at = axesAt + axisCount * axisSize;
            List<Instance> out = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int rec = at + i * size;
                float[] coords = new float[axisCount];
                for (int a = 0; a < axisCount; a++) coords[a] = (float) fvar.fixed(rec + 4 + a * 4);
                out.add(new Instance(fvar.u16(rec), coords));
            }
            return out;
        } catch (MalformedFontException e) {
            return List.of();
        }
    }

    /** 利用者の単位の座標を正規化する（-1〜1。{@code avar} があれば区分線形で写す）。 */
    public static float[] normalize(SfntFace face, List<Axis> axes, float[] user) {
        float[] out = new float[axes.size()];
        for (int i = 0; i < out.length; i++) {
            Axis a = axes.get(i);
            float v = Math.clamp(i < user.length ? user[i] : a.def(), Math.min(a.min(), a.def()), Math.max(a.max(), a.def()));
            float n;
            if (v < a.def()) n = a.def() == a.min() ? 0f : (v - a.def()) / (a.def() - a.min());
            else if (v > a.def()) n = a.max() == a.def() ? 0f : (v - a.def()) / (a.max() - a.def());
            else n = 0f;
            out[i] = n;
        }
        FontData avar = face.table("avar");
        if (avar != null) {
            try {
                applyAvar(avar, out);
            } catch (MalformedFontException e) {
                // 壊れた avar は無いものとして扱う
            }
        }
        for (int i = 0; i < out.length; i++) out[i] = Math.round(out[i] * 16384f) / 16384f; // F2DOT14 に丸める
        return out;
    }

    private static void applyAvar(FontData avar, float[] coords) {
        int count = avar.u16(6);
        int at = 8;
        for (int a = 0; a < count; a++) {
            int pairs = avar.u16(at);
            if (a < coords.length && pairs >= 2) {
                float c = coords[a];
                float prevFrom = avar.f2dot14(at + 2), prevTo = avar.f2dot14(at + 4);
                if (c <= prevFrom) {
                    coords[a] = prevTo;
                } else {
                    float mapped = Float.NaN;
                    for (int p = 1; p < pairs; p++) {
                        float from = avar.f2dot14(at + 2 + p * 4), to = avar.f2dot14(at + 4 + p * 4);
                        if (c <= from) {
                            mapped = from == prevFrom ? to : prevTo + (c - prevFrom) * (to - prevTo) / (from - prevFrom);
                            break;
                        }
                        prevFrom = from;
                        prevTo = to;
                    }
                    coords[a] = Float.isNaN(mapped) ? prevTo : mapped;
                }
            }
            at += 2 + pairs * 4;
        }
    }

    /** 決めた座標での送り幅の変化量（{@code HVAR}）。{@code HVAR} が無ければ null（輪郭の幻の点で求める）。 */
    public static AdvanceDeltas advanceDeltas(SfntFace face, float[] coords) {
        FontData hvar = face.table("HVAR");
        if (hvar == null) return null;
        try {
            int storeOff = hvar.u32(4);
            int mapOff = hvar.u32(8);
            ItemVariationStore store = new ItemVariationStore(hvar.sliceFrom(storeOff), coords);
            FontData map = mapOff != 0 ? hvar.sliceFrom(mapOff) : null;
            return new AdvanceDeltas(store, map);
        } catch (MalformedFontException e) {
            return null;
        }
    }

    /** {@code HVAR} の送り幅の変化量。 */
    public record AdvanceDeltas(ItemVariationStore store, FontData map) {
        public float delta(int glyph) {
            try {
                int idx = ItemVariationStore.mapIndex(map, glyph);
                return store.delta(idx >>> 16, idx & 0xFFFF);
            } catch (MalformedFontException e) {
                return 0f;
            }
        }
    }

    /** {@code MVAR} の {@code tag}（{@code hasc} など）の変化量。無ければ 0。 */
    static float metricDelta(SfntFace face, float[] coords, int tag) {
        FontData mvar = face.table("MVAR");
        if (mvar == null) return 0f;
        try {
            int recSize = mvar.u16(6);
            int count = mvar.u16(8);
            int storeOff = mvar.u16(10);
            if (recSize < 8 || storeOff == 0) return 0f;
            for (int i = 0; i < count; i++) {
                int rec = 12 + i * recSize;
                if (mvar.tagAt(rec) == tag) {
                    ItemVariationStore store = new ItemVariationStore(mvar.sliceFrom(storeOff), coords);
                    return store.delta(mvar.u16(rec + 4), mvar.u16(rec + 6));
                }
            }
        } catch (MalformedFontException e) {
            return 0f;
        }
        return 0f;
    }
}
