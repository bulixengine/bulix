package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

/**
 * 輪郭を太らせる（合成太字）。各点を、前後の辺の外向きの法線の二等分線の向きへ動かし、全体を {@code strength / 2}
 * だけ右上へずらす（FreeType の {@code FT_Outline_EmboldenXY} と同じ考え方。字は右と上へ {@code strength} 太る）。
 * 160° を超えて折り返す角は動かさず、短い辺が潰れないよう動く量を辺の長さで抑える。
 */
public final class OutlineEmbolden {

    private OutlineEmbolden() {}

    /** 輪郭の向き: 正なら反時計回り（PostScript）、負なら時計回り（TrueType）、0 は決まらない。 */
    static int orientation(GlyphOutline o) {
        double area = 0;
        int first = 0;
        for (int c = 0; c < o.contours; c++) {
            int last = o.ends[c];
            if (last < first) continue;
            float px = o.x[last], py = o.y[last];
            for (int i = first; i <= last; i++) {
                area += (double) (o.y[i] - py) * (o.x[i] + px);
                px = o.x[i];
                py = o.y[i];
            }
            first = last + 1;
        }
        return area > 0 ? 1 : area < 0 ? -1 : 0;
    }

    /** {@code strength}（輪郭と同じ単位）だけ太らせた新しい輪郭。向きが決まらなければそのまま。 */
    public static GlyphOutline embolden(GlyphOutline src, float strength) {
        float s = strength / 2f;
        if (s == 0f) return src;
        int orient = orientation(src);
        if (orient == 0) return src;
        boolean trueType = orient < 0;
        GlyphOutline o = src.copy();
        float[] x = o.x, y = o.y;
        int first = 0;
        for (int c = 0; c < o.contours; c++) {
            int last = o.ends[c];
            float inX = 0, inY = 0, lIn = 0, anchorX = 0, anchorY = 0, lAnchor = 0;
            // j は点を巡る。i は点を動かしたときだけ進む。k は最初に動かした点の印
            for (int i = last, j = first, k = -1; j != i && i != k; j = j < last ? j + 1 : first) {
                float outX, outY, lOut;
                if (j != k) {
                    outX = x[j] - x[i];
                    outY = y[j] - y[i];
                    lOut = (float) Math.hypot(outX, outY);
                    if (lOut == 0f) continue;
                    outX /= lOut;
                    outY /= lOut;
                } else {
                    outX = anchorX;
                    outY = anchorY;
                    lOut = lAnchor;
                }
                if (inX != 0f || inY != 0f) {
                    if (k < 0) {
                        k = i;
                        anchorX = inX;
                        anchorY = inY;
                        lAnchor = lIn;
                    }
                    float shiftX, shiftY;
                    float d = inX * outX + inY * outY;
                    if (d > -0.9375f) {
                        d += 1f;
                        shiftX = inY + outY;
                        shiftY = inX + outX;
                        if (trueType) shiftX = -shiftX;
                        else shiftY = -shiftY;
                        float q = outX * inY - outY * inX;
                        if (trueType) q = -q;
                        float l = Math.min(lIn, lOut);
                        shiftX = s * q <= l * d ? shiftX * s / d : shiftX * l / q;
                        shiftY = s * q <= l * d ? shiftY * s / d : shiftY * l / q;
                    } else {
                        shiftX = shiftY = 0f;
                    }
                    for (; i != j; i = i < last ? i + 1 : first) {
                        x[i] += s + shiftX;
                        y[i] += s + shiftY;
                    }
                } else {
                    i = j;
                }
                inX = outX;
                inY = outY;
                lIn = lOut;
            }
            first = last + 1;
        }
        return o;
    }
}
