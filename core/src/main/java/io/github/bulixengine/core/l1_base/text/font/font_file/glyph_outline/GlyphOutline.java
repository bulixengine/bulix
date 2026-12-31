package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import java.util.Arrays;

/**
 * 1 字の輪郭（FreeType の {@code FT_Outline} と同じ形）。点の座標・印（曲線の上か、2 次・3 次の制御点か）と、
 * 各輪郭の最後の点の番号を詰めた配列で持つ。座標は y が上向き。設計単位でも画素でもよい（使う側が決める）。
 *
 * <p>作るときは {@link #addPoint} と {@link #endContour} で積む。作った後は読むだけとして扱う（変形は新しい輪郭を返す）。</p>
 */
public final class GlyphOutline {

    /** 曲線の上の点。 */
    public static final byte ON = 1;
    /** 2 次の制御点（TrueType）。続く 2 つの制御点の間には曲線の上の中点が省かれている。 */
    public static final byte QUAD = 0;
    /** 3 次の制御点（CFF）。2 つ続く。 */
    public static final byte CUBIC = 2;

    /** 点の数の上限（壊れた書体で際限なく積まない）。 */
    public static final int MAX_POINTS = 1 << 20;

    float[] x = new float[16], y = new float[16];
    byte[] tags = new byte[16];
    int[] ends = new int[4];
    int points, contours;

    public int points() { return points; }
    /** 輪郭どうしが重なると書体が印を付けた字形（{@code OVERLAP_SIMPLE}・{@code OVERLAP_COMPOUND}）。細かい格子で塗る。 */
    boolean overlap;

    public boolean overlap() {
        return overlap;
    }

    public float x(int i) {
        return x[i];
    }

    public float y(int i) {
        return y[i];
    }

    public byte tag(int i) {
        return tags[i];
    }

    /** {@code c} 番目の輪郭の最後の点の番号。 */
    public boolean isEmpty() {
        return points == 0;
    }

    public void addPoint(float px, float py, byte tag) {
        if (points == x.length) {
            if (points >= MAX_POINTS) throw new MalformedFontException("too many outline points");
            int n = points * 2;
            x = Arrays.copyOf(x, n);
            y = Arrays.copyOf(y, n);
            tags = Arrays.copyOf(tags, n);
        }
        x[points] = px;
        y[points] = py;
        tags[points] = tag;
        points++;
    }

    /** 今までの点のうち、まだ輪郭に入っていない点を 1 本の輪郭として閉じる。点が無ければ何もしない。 */
    public void endContour() {
        int start = contours == 0 ? 0 : ends[contours - 1] + 1;
        if (points <= start) return;
        if (contours == ends.length) ends = Arrays.copyOf(ends, contours * 2);
        ends[contours++] = points - 1;
    }

    /** 最後の輪郭の最初の点の番号（輪郭がまだ無ければ 0）。 */
    int openContourStart() {
        return contours == 0 ? 0 : ends[contours - 1] + 1;
    }

    /** {@code other} の点と輪郭を後ろへ足す（合成字形）。 */
    void append(GlyphOutline other) {
        overlap |= other.overlap;
        int base = points;
        for (int i = 0; i < other.points; i++) addPoint(other.x[i], other.y[i], other.tags[i]);
        for (int c = 0; c < other.contours; c++) {
            if (contours == ends.length) ends = Arrays.copyOf(ends, contours * 2);
            ends[contours++] = base + other.ends[c];
        }
    }

    /** 点を {@code (a, b, c, d, e, f)} で写した新しい輪郭（{@code x' = a·x + c·y + e}、{@code y' = b·x + d·y + f}）。 */
    public GlyphOutline transformed(double a, double b, double c, double d, double e, double f) {
        GlyphOutline o = copy();
        for (int i = 0; i < points; i++) {
            double px = x[i], py = y[i];
            o.x[i] = (float) (a * px + c * py + e);
            o.y[i] = (float) (b * px + d * py + f);
        }
        return o;
    }

    public GlyphOutline copy() {
        GlyphOutline o = new GlyphOutline();
        o.x = Arrays.copyOf(x, Math.max(points, 1));
        o.y = Arrays.copyOf(y, Math.max(points, 1));
        o.tags = Arrays.copyOf(tags, Math.max(points, 1));
        o.ends = Arrays.copyOf(ends, Math.max(contours, 1));
        o.points = points;
        o.contours = contours;
        o.overlap = overlap;
        return o;
    }

    /** 制御点を含む外接矩形 {@code [xMin, yMin, xMax, yMax]}。空なら null。 */
    public float[] controlBox() {
        if (points == 0) return null;
        float x0 = Float.POSITIVE_INFINITY, y0 = Float.POSITIVE_INFINITY, x1 = Float.NEGATIVE_INFINITY, y1 = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < points; i++) {
            x0 = Math.min(x0, x[i]);
            y0 = Math.min(y0, y[i]);
            x1 = Math.max(x1, x[i]);
            y1 = Math.max(y1, y[i]);
        }
        return new float[]{x0, y0, x1, y1};
    }

    /** 輪郭を線分・曲線の命令として流す（TrueType の省かれた中点を補う）。 */
    public void emit(PathSink sink) {
        int first = 0;
        for (int c = 0; c < contours; c++) {
            int last = ends[c];
            if (last >= first) emitContour(sink, first, last);
            first = last + 1;
        }
    }

    private void emitContour(PathSink sink, int first, int last) {
        int n = last - first + 1;
        float sx, sy;
        int from, count;
        if (tags[first] == ON) {
            sx = x[first];
            sy = y[first];
            from = first + 1;
            count = n - 1;
        } else if (tags[last] == ON) {
            sx = x[last];
            sy = y[last];
            from = first;
            count = n - 1;
        } else {
            sx = (x[first] + x[last]) / 2;
            sy = (y[first] + y[last]) / 2;
            from = first;
            count = n;
        }
        sink.moveTo(sx, sy);
        boolean conic = false;
        float qx = 0, qy = 0;
        int cubicPending = 0;
        float c1x = 0, c1y = 0, c2x = 0, c2y = 0;
        for (int k = 0; k < count; k++) {
            int i = from + k;
            byte t = tags[i];
            if (t == ON) {
                if (cubicPending == 2) sink.cubicTo(c1x, c1y, c2x, c2y, x[i], y[i]);
                else if (conic) sink.quadTo(qx, qy, x[i], y[i]);
                else sink.lineTo(x[i], y[i]);
                cubicPending = 0;
                conic = false;
            } else if (t == CUBIC) {
                if (cubicPending == 0) {
                    c1x = x[i];
                    c1y = y[i];
                    cubicPending = 1;
                } else {
                    c2x = x[i];
                    c2y = y[i];
                    cubicPending = 2;
                }
            } else {
                if (conic) sink.quadTo(qx, qy, (qx + x[i]) / 2, (qy + y[i]) / 2);
                qx = x[i];
                qy = y[i];
                conic = true;
            }
        }
        if (cubicPending == 2) sink.cubicTo(c1x, c1y, c2x, c2y, sx, sy);
        else if (conic) sink.quadTo(qx, qy, sx, sy);
        sink.close();
    }

    /** 輪郭の命令の受け手。 */
    public interface PathSink {
        void moveTo(float x, float y);

        void lineTo(float x, float y);

        void quadTo(float cx, float cy, float x, float y);

        void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y);

        void close();
    }
}
