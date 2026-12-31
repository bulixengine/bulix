package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

/**
 * 1 フレームの、スクロールの中身の層になりうるコンテナ（{@link io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering#eligible}）ごとの、中身の
 * 違いの範囲（BX-313K）: シーンの違い（{@link SceneDamage}）が、前と今の中身を今のスクロール量で並べて比べた矩形（CSS px のビューポートの座標）を、
 * コンテナの枠より {@link #MARGIN} だけ広い窓の中まで書く（中身の層は枠の外の窓の画素も持つ）。走査器は中身の層の錨で層の画素の座標へ写して
 * 層の範囲（{@link LayerDamage}）へ足す（以前は中身が変われば層の全部を描き直した。Chrome がスクロールの中身の層の変わった所だけを描き直すのと同じ）。
 * 比べられなかったコンテナ（コンテナ自身が動いた・中で範囲が全面になった）は覚えない（層の全部を描き直す）。
 *
 * <p>フレームをまたいで値を持たない（{@link #clear}）。範囲の入れ物は使い回す。スレッドセーフではない。</p>
 */
public final class ScrolledContent {
    /** 中身を比べる窓の、コンテナの枠からの広げ幅（CSS px）: 中身の層の窓（枠の見える所を含む 64 画素のタイルの格子で、タイル 1 つ大きい）を含む。 */
    static final float MARGIN = 2f * 64f;

    private SceneLayer[] keys = new SceneLayer[2];
    private SceneDamage.Rects[] rects = new SceneDamage.Rects[2];
    private int n;

    ScrolledContent() {
    }

    void clear() {
        for (int i = 0; i < n; i++) keys[i] = null;
        n = 0;
    }

    /** コンテナ {@code c}（今のシーンの層の実体）の範囲を書き始める（空の入れ物）。 */
    SceneDamage.Rects begin(SceneLayer c) {
        if (n == keys.length) {
            keys = java.util.Arrays.copyOf(keys, n * 2);
            rects = java.util.Arrays.copyOf(rects, n * 2);
        }
        if (rects[n] == null) rects[n] = new SceneDamage.Rects();
        SceneDamage.Rects r = rects[n];
        r.clear();
        keys[n++] = c;
        return r;
    }

    /** 書き始めたコンテナを忘れる（比べられなかった。最後に書き始めたものだけ）。 */
    void drop(SceneLayer c) {
        if (n > 0 && keys[n - 1] == c) keys[--n] = null;
    }

    /** コンテナ {@code c} の中身の違いの範囲（全面でない。比べなかったなら null）。 */
    public SceneDamage.Rects of(SceneLayer c) {
        for (int i = 0; i < n; i++) if (keys[i] == c) return rects[i].full() ? null : rects[i];
        return null;
    }

    /** {@code window}（{@code {x0, y0, x1, y1}}）を {@link #MARGIN} だけ広げた窓。 */
    static float[] grown(float[] window) {
        return new float[]{window[0] - MARGIN, window[1] - MARGIN, window[2] + MARGIN, window[3] + MARGIN};
    }
}
