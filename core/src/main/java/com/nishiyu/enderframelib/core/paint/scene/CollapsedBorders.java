package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.layout.fragment.TableBorderPaint;
import com.nishiyu.enderframelib.core.layout.fragment.WritingModeConverter;

/**
 * 枠線を重ねる表の描く片（M8-9 ④）: レイアウトの論理の片（{@link TableBorderPaint}）を表の層の物理の枠へ写し、勝った枠線を持つ箱の今の
 * スタイルから色を読んだもの。表の層が持ち（{@link SceneLayer#tableBorders}）、子のブロックの段の後に描く（{@code WalkSupport#tableBorderOps}）。
 * 詰めた配列（決定 O・P）で持ち、行の帯ごとの包む矩形で見える帯だけを描く。
 */
public final class CollapsedBorders {
    /** 片 k の物理の矩形 {x, y, w, h}（表の border-box から）。 */
    private final float[] rects;
    private final int[] colors;
    /** 片の線種（{@link BorderStyle} の序数）と、色を出した辺の物理の辺（0 = 上・1 = 右・2 = 下・3 = 左。濃淡の向き）。 */
    private final byte[] styles, sides;
    private final int[] bandStart;
    /** 帯 b を包む物理の矩形 {x, y, w, h}。 */
    private final float[] bands;

    private CollapsedBorders(float[] rects, int[] colors, byte[] styles, byte[] sides, int[] bandStart, float[] bands) {
        this.rects = rects;
        this.colors = colors;
        this.styles = styles;
        this.sides = sides;
        this.bandStart = bandStart;
        this.bands = bands;
    }

    /** 論理の片 {@code p}（表の書字方向 {@code wm}、論理の大きさ {@code inline} × {@code block}）を写す。片が無ければ null。 */
    static CollapsedBorders of(TableBorderPaint p, int wm, float inline, float block) {
        if (p == null) return null;
        int n = p.size(), nb = p.bandCount();
        float[] rects = new float[n * 4], bands = new float[nb * 4];
        int[] colors = new int[n], bandStart = new int[nb + 1];
        byte[] styles = new byte[n], sides = new byte[n];
        for (int k = 0; k < n; k++) {
            float[] r = WritingModeConverter.rect(wm, p.rect(k, 0), p.rect(k, 1), p.rect(k, 2), p.rect(k, 3), inline, block);
            System.arraycopy(r, 0, rects, k * 4, 4);
            int side = physicalSide(wm, p.side(k));
            Style owner = p.owner(k);
            colors[k] = owner.borderColor(side, owner.inheritedPaint.color);
            styles[k] = (byte) p.style(k).ordinal();
            sides[k] = (byte) side;
        }
        for (int b = 0; b <= nb; b++) bandStart[b] = p.bandStart(b);
        for (int b = 0; b < nb; b++) {
            float x0 = Float.POSITIVE_INFINITY, y0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
            for (int k = bandStart[b]; k < bandStart[b + 1]; k++) {
                x0 = Math.min(x0, rects[k * 4]);
                y0 = Math.min(y0, rects[k * 4 + 1]);
                x1 = Math.max(x1, rects[k * 4] + rects[k * 4 + 2]);
                y1 = Math.max(y1, rects[k * 4 + 1] + rects[k * 4 + 3]);
            }
            if (x0 > x1) continue;
            bands[b * 4] = x0;
            bands[b * 4 + 1] = y0;
            bands[b * 4 + 2] = x1 - x0;
            bands[b * 4 + 3] = y1 - y0;
        }
        return new CollapsedBorders(rects, colors, styles, sides, bandStart, bands);
    }

    /** 論理の辺 {@code side} の物理の辺（{@link WritingModeConverter#physicalEdges} と同じ写し）。 */
    private static int physicalSide(int wm, int side) {
        float[] e = WritingModeConverter.physicalEdges(wm, side == 0 ? 1 : 0, side == 1 ? 1 : 0, side == 2 ? 1 : 0, side == 3 ? 1 : 0);
        for (int i = 0; i < 4; i++) if (e[i] == 1) return i;
        return side;
    }

    public int bandCount() { return bandStart.length - 1; }

    public int bandStart(int b) { return bandStart[b]; }

    /** 帯 b を包む矩形の値 {@code i}（0 = x・1 = y・2 = w・3 = h）。 */
    public float band(int b, int i) { return bands[b * 4 + i]; }

    /** 片 k の矩形の値 {@code i}（0 = x・1 = y・2 = w・3 = h）。 */
    public float rect(int k, int i) { return rects[k * 4 + i]; }

    public int color(int k) { return colors[k]; }

    public BorderStyle style(int k) { return BorderStyle.values()[styles[k]]; }

    public int side(int k) { return sides[k]; }
}
