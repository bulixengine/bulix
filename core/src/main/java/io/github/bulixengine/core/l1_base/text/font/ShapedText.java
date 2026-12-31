package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.text.text_types.ZeroWidth;

/**
 * 成形した文字の並び（BX-308 ③）: 字形ごとの面・番号・元の文字列の位置（クラスタ）・送りの位置（px。並びの左端から）・マークのずれ。
 * 測る（{@link OutlineFontFace#advance}・{@link OutlineFontFace#positions}）と描く（字形の番号で）が同じ値を読む。不変（読むだけ）。
 */
public final class ShapedText {
    private final OutlineFontFace.GlyphFace[] faces;
    private final int[] glyphs, clusters;
    private final float[] x, dx, dy;
    private final boolean[] hidden;
    private final float advance;
    /** {@link #charPositions} の答え（初めて求めたときに置く。同じ並びの文字列は 1 つなので値は 1 つ。競って書いても同じ値）。 */
    private float[] chars;

    ShapedText(OutlineFontFace.GlyphFace[] faces, int[] glyphs, int[] clusters, float[] x, float[] dx, float[] dy,
               boolean[] hidden, float advance) {
        this.faces = faces;
        this.glyphs = glyphs;
        this.clusters = clusters;
        this.x = x;
        this.dx = dx;
        this.dy = dy;
        this.hidden = hidden;
        this.advance = advance;
    }

    public int length() {
        return glyphs.length;
    }

    public OutlineFontFace.GlyphFace face(int k) {
        return faces[k];
    }

    public int glyph(int k) {
        return glyphs[k];
    }

    /** 字形 {@code k} が来た元の文字列の char の位置。 */
    public int cluster(int k) {
        return clusters[k];
    }

    /** 字形 {@code k} の原点の x（px。送りの位置にマークのずれを足したもの）。 */
    public float x(int k) {
        return x[k] + dx[k];
    }

    /** 字形 {@code k} の縦のずれ（px。下が正）。 */
    public float dy(int k) {
        return dy[k];
    }

    /** 描かない字形（空白・幅 0 の書式文字のまま置き換わらなかったもの）。 */
    public boolean hidden(int k) {
        return hidden[k];
    }

    public float advance() {
        return advance;
    }

    /**
     * char ごとの送りの位置（{@link OutlineFontFace#positions} の形。長さ {@code text.length() + 1}）。合字の中の字はクラスタの幅を
     * 字の数で等分した位置（キャレット・ヒットテストの境目）、代用対の後半は前半と同じ値。幅 0 の字（SHY など。字形を置かない）は
     * 次の字の位置。
     */
    float[] charPositions(String text) {
        float[] c = chars;
        if (c == null) chars = c = computeCharPositions(text);
        return c;
    }

    private float[] computeCharPositions(String text) {
        int n = text.length();
        float[] out = new float[n + 1];
        java.util.Arrays.fill(out, Float.NaN);
        for (int k = 0; k < glyphs.length; k++) {
            int c = clusters[k];
            if (Float.isNaN(out[c]) || x[k] < out[c]) out[c] = x[k];
        }
        out[n] = advance;
        // クラスタの始まりの無い char（合字の中・代用対の後半・幅 0 の字）は、次のクラスタまでを等分する
        for (int i = 0; i < n; ) {
            int j = i + 1;
            while (j < n && Float.isNaN(out[j])) j++;
            if (j > i + 1) {
                float a = Float.isNaN(out[i]) ? 0f : out[i], b = out[j];
                int chars = 0;
                for (int k = i; k < j; k = text.offsetByCodePoints(k, 1)) {
                    if (!ZeroWidth.is(text.codePointAt(k))) chars++;
                }
                int idx = 0;
                for (int k = i; k < j; ) {
                    int cp = text.codePointAt(k);
                    int next = k + Character.charCount(cp);
                    float p = chars == 0 ? b : a + (b - a) * idx / chars;
                    for (int q = k; q < next; q++) out[q] = q == i && !Float.isNaN(out[i]) ? a : p;
                    if (!ZeroWidth.is(cp)) idx++;
                    k = next;
                }
            }
            i = j;
        }
        return out;
    }
}
