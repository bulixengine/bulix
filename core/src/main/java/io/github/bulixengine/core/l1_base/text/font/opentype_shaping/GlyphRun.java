package io.github.bulixengine.core.l1_base.text.font.opentype_shaping;

import java.util.Arrays;

/**
 * 成形の作業域（BX-308 ③）: 字形の番号と、それぞれが元の文字列のどこから来たか（クラスタ。char の位置）の並び。GSUB が置き換え・分け・
 * 合わせ、GPOS が位置を足す。1 回の成形の間だけ使う（呼び出しの外へは {@code OtShaper.Shaped} に写して渡す）。
 */
public final class GlyphRun {
    int[] glyphs;

    public int[] glyphs() { return glyphs; }
    int[] clusters;

    public int[] clusters() { return clusters; }
    /** 合字の中の何番目の部品の後ろか（マークを合字に付けるとき。0 は付いていない）。 */
    int[] component;
    int length;

    public int length() { return length; }

    public GlyphRun(int capacity) {
        glyphs = new int[Math.max(1, capacity)];
        clusters = new int[glyphs.length];
        component = new int[glyphs.length];
    }

    public void add(int glyph, int cluster) {
        ensure(length + 1);
        glyphs[length] = glyph;
        clusters[length] = cluster;
        component[length] = 0;
        length++;
    }

    /** 位置 {@code i} の 1 字を {@code out} の {@code n} 字に置き換える（1 → n。0 なら除く。クラスタは元の字のもの）。 */
    void replace(int i, int[] out, int n) {
        if (n == 0) {
            System.arraycopy(glyphs, i + 1, glyphs, i, length - i - 1);
            System.arraycopy(clusters, i + 1, clusters, i, length - i - 1);
            System.arraycopy(component, i + 1, component, i, length - i - 1);
            length--;
            return;
        }
        if (n == 1) {
            glyphs[i] = out[0];
            return;
        }
        ensure(length + n - 1);
        int cluster = clusters[i];
        System.arraycopy(glyphs, i + 1, glyphs, i + n, length - i - 1);
        System.arraycopy(clusters, i + 1, clusters, i + n, length - i - 1);
        System.arraycopy(component, i + 1, component, i + n, length - i - 1);
        for (int k = 0; k < n; k++) {
            glyphs[i + k] = out[k];
            clusters[i + k] = cluster;
            component[i + k] = 0;
        }
        length += n - 1;
    }

    /**
     * 位置 {@code at[0]} に合字 {@code lig} を置き、{@code at[1..n)} の部品を除く。部品の間で飛ばした字（マーク）は合字の後ろへ順に
     * 寄せ、どの部品の後ろにあったかを {@link #component} に記す。クラスタは部品の最小。
     */
    void ligate(int lig, int[] at, int n) {
        int first = at[0], last = at[n - 1];
        int cluster = clusters[first];
        for (int k = 1; k < n; k++) cluster = Math.min(cluster, clusters[at[k]]);
        int w = first + 1;
        int comp = 1;
        int next = 1;
        for (int r = first + 1; r <= last; r++) {
            if (next < n && r == at[next]) {
                comp++;
                next++;
                continue;
            }
            glyphs[w] = glyphs[r];
            clusters[w] = cluster;
            component[w] = comp;
            w++;
        }
        int removed = (last + 1) - w;
        System.arraycopy(glyphs, last + 1, glyphs, w, length - last - 1);
        System.arraycopy(clusters, last + 1, clusters, w, length - last - 1);
        System.arraycopy(component, last + 1, component, w, length - last - 1);
        length -= removed;
        glyphs[first] = lig;
        clusters[first] = cluster;
        component[first] = 0;
    }

    private void ensure(int n) {
        if (n <= glyphs.length) return;
        int c = Math.max(n, glyphs.length * 2);
        glyphs = Arrays.copyOf(glyphs, c);
        clusters = Arrays.copyOf(clusters, c);
        component = Arrays.copyOf(component, c);
    }
}
