package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l1_base.raster.Pixmap;

import java.util.Arrays;

/**
 * 保つ層を描く間だけ借りる作業用の画素（BX-301 ①。計画書 §3.5d）: 保つ層の画素はタイルの面 {@code TileSurface} に持ち、中身を描き直すフレームだけ
 * 層の大きさの透明な画素を借りて描き、詰めてから透明へ戻して返す。返した画素は {@value #KEEP_FRAMES} フレームの間持ち越し、その間に同じ大きさの
 * 層を描けば使い回す（:hover の往復のように層の大きさが 2 つの値を行き来しても確保し直さない。以前の保つ層が前の大きさの画素を 1 枚持ち越した
 * のと同じ）。それより長く借りなかった画素は放す（毎フレーム中身の変わる層の大きさの画素だけが残る。補間の始めに全部の層を描いたフレームの
 * 画素は持ち続けない）。
 *
 * <p>描画は 1 スレッドで、スレッドセーフではない。</p>
 */
public final class LayerScratch {
    /** 返した画素を持ち越すフレームの数（返したフレームの後の、借りられるフレームの数）。 */
    static final int KEEP_FRAMES = 2;
    /** 返された画素と、返されてから過ぎたフレームの数（0 はこのフレーム）。 */
    private Pixmap[] kept = new Pixmap[8];
    private int[] age = new int[8];
    private int n;

    /** 透明な {@code w × h} の画素を借りる（返された同じ大きさのもの〈新しいものから〉か、新しく作る）。 */
    public Pixmap take(int w, int h) {
        int best = -1;
        for (int i = 0; i < n; i++) {
            Pixmap p = kept[i];
            if (p.width() == w && p.height() == h && (best < 0 || age[i] < age[best])) best = i;
        }
        if (best < 0) return new Pixmap(w, h);
        Pixmap p = kept[best];
        remove(best);
        return p;
    }

    /** 透明へ戻した画素を返す。 */
    public void give(Pixmap p) {
        if (n == kept.length) {
            kept = Arrays.copyOf(kept, n * 2);
            age = Arrays.copyOf(age, n * 2);
        }
        kept[n] = p;
        age[n++] = 0;
    }

    /** フレームの終わり: 返された画素を 1 フレーム古くし、返した後の {@link #KEEP_FRAMES} フレームの間に借りられなかったものを放す。 */
    public void endFrame() {
        for (int i = n - 1; i >= 0; i--) {
            if (++age[i] > KEEP_FRAMES) remove(i);
        }
    }

    private void remove(int i) {
        kept[i] = kept[--n];
        age[i] = age[n];
        kept[n] = null;
    }

    /** 全部を放す。 */
    public void drop() {
        Arrays.fill(kept, 0, n, null);
        n = 0;
    }

    /** 持っている画素のバイト（計測と上限）。 */
    public long bytes() {
        long b = 0;
        for (int i = 0; i < n; i++) b += 4L * kept[i].width() * kept[i].height();
        return b;
    }
}
