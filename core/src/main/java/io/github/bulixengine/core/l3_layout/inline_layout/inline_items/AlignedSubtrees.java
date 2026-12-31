package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import java.util.Arrays;

/**
 * 今の行の揃えの部分木（CSS 2.2 §10.8.1 の aligned subtree。BX-308 ②）。{@code vertical-align: top | bottom} の箱（インライン要素か原子）と、
 * その子孫のうち自分も top / bottom でないものは、1 つのまとまりとして行の上端・下端へ寄せる（以前は中の項目を 1 つずつ寄せ、大きさの違う字が
 * 自分のベースラインで揃わなかった）。部分木ごとに、根のベースラインから上と下の広がりの最大を覚える。1 行の間だけの作業域。
 */
public final class AlignedSubtrees {
    // 行を組む側が最初の部分木で作る（top / bottom の無い IFC は作らない）
    private float[] above = new float[2], below = new float[2];
    private boolean[] bottom = new boolean[2];
    private int n;

    /** 新しい部分木（広がりは空）の添字。{@code atBottom} は {@code vertical-align: bottom} の部分木。 */
    int add(boolean atBottom) {
        if (n == above.length) {
            above = Arrays.copyOf(above, n * 2);
            below = Arrays.copyOf(below, n * 2);
            bottom = Arrays.copyOf(bottom, n * 2);
        }
        above[n] = Float.NEGATIVE_INFINITY;
        below[n] = Float.NEGATIVE_INFINITY;
        bottom[n] = atBottom;
        return n++;
    }

    /**
     * ベースラインに揃えた中身（根のベースラインから上 {@code asc}・下 {@code desc}）の行の、部分木を入れた後の上端から根のベースラインまで。
     * 部分木を置いた順に、行より高い部分木は行を寄せる端の反対へ伸ばす: top は下へ、bottom は上へ（行の高さの増える分だけ根のベースラインが
     * 下がる。Blink・Gecko と同じ。BX-345 ⑭。以前は常に下へ伸ばし、bottom の高い箱の行でベースラインの中身が行の上端に寄った。WPT CSS2/linebox
     * の vertical-align-121）。行の高さは {@link #maxHeight} と同じく {@code asc + desc} と部分木の高さの最大。
     */
    float ascent(float asc, float desc) {
        float a = asc, h = asc + desc;
        for (int i = 0; i < n; i++) {
            float t = height(i);
            if (t <= h) continue;
            if (bottom[i]) a += t - h;
            h = t;
        }
        return a;
    }

    /** 部分木 {@code t} に、根のベースラインから上 {@code a}・下 {@code d} の項目を足す。 */
    void grow(int t, float a, float d) {
        above[t] = Math.max(above[t], a);
        below[t] = Math.max(below[t], d);
    }

    /** 部分木の上端から根のベースラインまで（項目が無ければ 0）。 */
    public float above(int t) {
        return above[t] == Float.NEGATIVE_INFINITY ? 0 : above[t];
    }

    /** 部分木の高さ（項目が無ければ 0）。 */
    public float height(int t) {
        return above[t] == Float.NEGATIVE_INFINITY ? 0 : above[t] + below[t];
    }

    /** 最も高い部分木の高さ（行の高さはこれを下回らない）。 */
    float maxHeight() {
        float m = 0;
        for (int i = 0; i < n; i++) m = Math.max(m, height(i));
        return m;
    }

    void clear() {
        n = 0;
    }
}
