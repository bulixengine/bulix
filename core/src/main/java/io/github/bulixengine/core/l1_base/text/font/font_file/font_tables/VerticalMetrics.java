package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/**
 * 縦書きの計量（BX-307）: {@code vhea}・{@code vmtx}（字形ごとの縦の送り幅と上の余白。設計単位）と {@code VORG}（CFF の字形の縦の原点の y）。
 * 表の外の字形は最後の送り幅・余白 0（{@code hmtx} と同じ規約）。表が無ければ {@link #present()} が偽で、呼ぶ側は ascent + descent を使う。
 */
public final class VerticalMetrics {

    private final FontData vmtx, vorg;
    private final int longCount;
    private final int defaultOriginY, originCount;

    private VerticalMetrics(FontData vmtx, int numberOfLongVerMetrics, FontData vorg) {
        this.vmtx = vmtx;
        int fit = vmtx == null ? 0 : vmtx.length() / 4;
        this.longCount = Math.min(numberOfLongVerMetrics, fit);
        boolean vo = vorg != null && vorg.length() >= 8 && vorg.u16(0) == 1;
        this.vorg = vo ? vorg : null;
        this.defaultOriginY = vo ? vorg.s16(4) : 0;
        this.originCount = vo ? Math.min(vorg.u16(6), (vorg.length() - 8) / 4) : 0;
    }

    /** 面の {@code vhea}・{@code vmtx}・{@code VORG} を読む（どれも無ければ空の計量）。 */
    public static VerticalMetrics read(SfntFace face) {
        FontData vhea = face.table("vhea");
        int count = vhea != null && vhea.length() >= 36 ? vhea.u16(34) : 0;
        return new VerticalMetrics(count > 0 ? face.table("vmtx") : null, count, face.table("VORG"));
    }

    /** 縦の送り幅の表を持つか。 */
    public boolean present() {
        return longCount > 0;
    }

    /** 縦の送り幅（設計単位。表が無ければ -1）。 */
    public int advance(int gid) {
        if (longCount <= 0 || gid < 0) return -1;
        return vmtx.u16(Math.min(gid, longCount - 1) * 4);
    }

    /** 上の余白（設計単位。字形の縦の原点から字形の箱の上端まで。表が無ければ 0）。 */
    public int topSideBearing(int gid) {
        if (longCount <= 0 || gid < 0) return 0;
        if (gid < longCount) return vmtx.s16(gid * 4 + 2);
        int at = longCount * 4 + (gid - longCount) * 2;
        return vmtx.inRange(at, 2) ? vmtx.s16(at) : 0;
    }

    /** {@code VORG} の字形の縦の原点の y（設計単位。表が無ければ {@code Integer#MIN_VALUE}）。字形番号の昇順の表を二分探索する。 */
    public int originY(int gid) {
        if (vorg == null) return Integer.MIN_VALUE;
        int lo = 0, hi = originCount - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int g = vorg.u16(8 + mid * 4);
            if (g == gid) return vorg.s16(8 + mid * 4 + 2);
            if (g < gid) lo = mid + 1;
            else hi = mid - 1;
        }
        return defaultOriginY;
    }
}
