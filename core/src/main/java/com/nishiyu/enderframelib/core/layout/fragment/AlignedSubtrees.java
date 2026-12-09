package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.Arrays;

/**
 * 今の行の揃えの部分木（CSS 2.2 §10.8.1 の aligned subtree。M8-6 ②）。{@code vertical-align: top | bottom} の箱（インライン要素か原子）と、
 * その子孫のうち自分も top / bottom でないものは、1 つのまとまりとして行の上端・下端へ寄せる（以前は中の項目を 1 つずつ寄せ、大きさの違う字が
 * 自分のベースラインで揃わなかった）。部分木ごとに、根のベースラインから上と下の広がりの最大を覚える。1 行の間だけの作業域。
 */
final class AlignedSubtrees {
    // 行を組む側が最初の部分木で作る（top / bottom の無い IFC は作らない）
    private float[] above = new float[2], below = new float[2];
    private int n;

    /** 新しい部分木（広がりは空）の添字。 */
    int add() {
        if (n == above.length) {
            above = Arrays.copyOf(above, n * 2);
            below = Arrays.copyOf(below, n * 2);
        }
        above[n] = Float.NEGATIVE_INFINITY;
        below[n] = Float.NEGATIVE_INFINITY;
        return n++;
    }

    /** 部分木 {@code t} に、根のベースラインから上 {@code a}・下 {@code d} の項目を足す。 */
    void grow(int t, float a, float d) {
        above[t] = Math.max(above[t], a);
        below[t] = Math.max(below[t], d);
    }

    /** 部分木の上端から根のベースラインまで（項目が無ければ 0）。 */
    float above(int t) {
        return above[t] == Float.NEGATIVE_INFINITY ? 0 : above[t];
    }

    /** 部分木の高さ（項目が無ければ 0）。 */
    float height(int t) {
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
