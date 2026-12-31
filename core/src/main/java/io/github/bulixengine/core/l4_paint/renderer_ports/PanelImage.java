package io.github.bulixengine.core.l4_paint.renderer_ports;

import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * 3D の板に貼る文書の絵（事前乗算の sRGB の画素。大きさは板の大きさ × 解像度）。中身は持ち主が書き換え、書き換えるたびに番号 {@link #version} を
 * 進めて、その回に変わった範囲を残す: 読み手は前に読んだ番号の次なら範囲だけを、そうでなければ全部を読み直す。
 */
public final class PanelImage {
    /** 透明な 1 画素。 */
    public static final PanelImage EMPTY = new PanelImage(new Pixmap(1, 1));

    private final Pixmap pixels;
    private long version;
    private int x0, y0, x1, y1;

    public PanelImage(Pixmap pixels) {
        this.pixels = pixels;
        this.x1 = pixels.width();
        this.y1 = pixels.height();
    }

    /** 範囲 {@code (x0, y0)〜(x1, y1)} を書き換えた。 */
    public void changed(int x0, int y0, int x1, int y1) {
        this.x0 = Math.max(0, x0);
        this.y0 = Math.max(0, y0);
        this.x1 = Math.min(pixels.width(), x1);
        this.y1 = Math.min(pixels.height(), y1);
        version++;
    }

    public Pixmap pixels() { return pixels; }
    public long version() { return version; }
    public int x0() { return x0; }
    public int y0() { return y0; }
    public int x1() { return x1; }
    public int y1() { return y1; }
}
