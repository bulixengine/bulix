package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

/** {@code hmtx}: 字形ごとの送り幅と左の余白（設計単位）。表の外の字形は最後の送り幅・余白 0。 */
public final class HorizontalMetrics {

    private final FontData hmtx;
    private final int longCount;

    public HorizontalMetrics(FontData hmtx, int numberOfHMetrics) {
        this.hmtx = hmtx;
        int fit = hmtx == null ? 0 : hmtx.length() / 4;
        this.longCount = Math.min(numberOfHMetrics, fit);
    }

    public int advance(int gid) {
        if (longCount <= 0 || gid < 0) return 0;
        return hmtx.u16(Math.min(gid, longCount - 1) * 4);
    }

    public int leftSideBearing(int gid) {
        if (longCount <= 0 || gid < 0) return 0;
        if (gid < longCount) return hmtx.s16(gid * 4 + 2);
        int at = longCount * 4 + (gid - longCount) * 2;
        return hmtx.inRange(at, 2) ? hmtx.s16(at) : 0;
    }
}
