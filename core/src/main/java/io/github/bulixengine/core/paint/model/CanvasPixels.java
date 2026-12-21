package io.github.bulixengine.core.paint.model;

import io.github.bulixengine.core.raster.Pixmap;

/**
 * {@code <canvas>} の確定した画素（M6f-7G-2）。論理の側が箱を組み立てるときに描いた画素を写した不変の値で、描画の側は {@link #pixmap()} で
 * 要素ごとに 1 つの画素の器（{@link Presenter}）へ書き移して読む（同じ大きさなら同じ器のまま版を進め、GPU は同じテクスチャへ上げ直す）。
 * 同じ中身は同じ参照（描いていなければ写し直さない）。同一性で比べる（箱の写しと描く命令の照合は参照の違いを中身の違いとみる）。
 */
public final class CanvasPixels {
    private final int width, height;
    /** 事前乗算の ARGB（写し。書き換えない）。 */
    private final int[] premultiplied;
    private final Presenter presenter;

    public CanvasPixels(int width, int height, int[] premultiplied, Presenter presenter) {
        if (premultiplied.length != width * height) throw new IllegalArgumentException("画素の数が大きさと合わない");
        this.width = width;
        this.height = height;
        this.premultiplied = premultiplied;
        this.presenter = presenter;
    }

    public int width() { return width; }

    public int height() { return height; }

    /** 描画の側の画素（要素の器へ書き移したもの。この値が最後に書き移したものなら写さない）。 */
    public Pixmap pixmap() {
        return presenter.present(this);
    }

    /** 要素ごとの画素の器（描画の側が使う。描画のスレッドは 1 本だが、念のため排他する）。 */
    public static final class Presenter {
        private Pixmap shown;
        private CanvasPixels last;

        synchronized Pixmap present(CanvasPixels p) {
            if (p == last) return shown;
            if (shown == null || shown.width() != p.width || shown.height() != p.height) {
                shown = new Pixmap(p.width, p.height);
            }
            System.arraycopy(p.premultiplied, 0, shown.pixels(), 0, p.premultiplied.length);
            shown.markChanged();
            last = p;
            return shown;
        }
    }
}
