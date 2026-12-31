package io.github.bulixengine.desktop.wayland.drawn_frame;

import io.github.bulixengine.platform.window.CursorShape;
import java.util.function.LongSupplier;

/**
 * 自前の枠（計画書 §3.8 BX-258 ②）: コンポジタが枠を描かない（{@code xdg-decoration} が無い・クライアントが描けと答えた）とき、枠つきの窓の
 * 画素を題の棒（{@link WaylandTitleBar}。上に {@link WaylandTitleBar#HEIGHT}）と中身の順に窓の面 1 枚へ合成する。子の面も窓の外の透明な縁も
 * 使わない: 窓の面の四角だけを写すコンポジタ（WSLg は子の面を出さず、窓の大きさ {@code set_window_geometry} を見ずに透けた所を黒くする）
 * でも同じに出る。大きさは窓の内側の縁 {@link #EDGE} から変える（Win32 の枠なしの窓と同じ。最大化している間と大きさを変えられない窓は
 * しない）。面の点がどこか（{@link #partAt}）と、縁の点の辺（{@code xdg_toplevel.resize} の辺）とその形も答える。窓の系のスレッドだけが触る。
 */
public final class WaylandFrame implements AutoCloseable {
    /** 大きさを変えられる内側の縁の幅（論理 px）。 */
    public static final int EDGE = 6;
    /** 角として掴める長さ（論理 px）。 */
    public static final int CORNER = 16;
    /** {@code xdg_toplevel.resize_edge} の辺の印（上 1・下 2・左 4・右 8 の和）。 */
    public static final int TOP = 1, BOTTOM = 2, LEFT = 4, RIGHT = 8;

    /** 面の点の役。 */
    public enum Part { CONTENT, TITLE, EDGE }

    private final WaylandTitleBar title;
    private final boolean resizable;
    private int width, height, scale = 1;
    private boolean edgeResize;
    private int[] composed = new int[0];

    public WaylandFrame(String text, boolean resizable, int width, int scale, LongSupplier clock, WaylandTitleBar.Actions actions) {
        this.resizable = resizable;
        this.title = new WaylandTitleBar(text, width, scale, clock, actions);
    }

    /** 中身の大きさ {@code width × height}（論理 px）・倍率・状態に合わせる（題の棒を描き直す）。見た目か置き方が変わったか。 */
    public boolean layout(int width, int height, int scale, boolean maximized, boolean activated, boolean canMinimize, boolean canMaximize) {
        boolean changed = title.layout(width, scale, maximized, activated, canMinimize, resizable && canMaximize)
                | width != this.width | height != this.height | scale != this.scale;
        edgeResize = resizable && !maximized;
        this.width = width;
        this.height = height;
        this.scale = scale;
        return changed;
    }

    /** 中身の上の端（面の座標。題の棒の下）。 */
    public int top() {
        return WaylandTitleBar.HEIGHT;
    }

    /** 面の点 {@code (sx, sy)}（論理 px）の役。 */
    public Part partAt(double sx, double sy) {
        if (edgesAt(sx, sy) != 0) return Part.EDGE;
        return sy < top() ? Part.TITLE : Part.CONTENT;
    }

    /** 面の点が大きさを変える縁の上ならその辺（他は 0）。 */
    public int edgesAt(double sx, double sy) {
        if (!edgeResize) return 0;
        return edges(sx, sy, width, height + WaylandTitleBar.HEIGHT, EDGE, CORNER);
    }

    /**
     * 大きさ {@code w × h} の四角の縁から {@code band} 以内の点 {@code (x, y)} の辺（{@code xdg_toplevel.resize_edge}）。角から
     * {@code corner} 以内なら隣の辺も足す（角を掴みやすくする）。縁から離れていれば 0。
     */
    public static int edges(double x, double y, double w, double h, double band, double corner) {
        boolean nearL = x < band, nearR = x >= w - band, nearT = y < band, nearB = y >= h - band;
        if (!(nearL || nearR || nearT || nearB)) return 0;
        boolean side = nearL || nearR, cap = nearT || nearB;
        int e = 0;
        if (nearT || (side && y < corner)) e |= TOP;
        if (nearB || (side && y >= h - corner)) e |= BOTTOM;
        if (nearL || (cap && x < corner)) e |= LEFT;
        if (nearR || (cap && x >= w - corner)) e |= RIGHT;
        return e;
    }

    /** 辺 {@code edges} の上のポインタの形。 */
    public static CursorShape cursor(int edges) {
        return switch (edges) {
            case TOP, BOTTOM -> CursorShape.NS_RESIZE;
            case LEFT, RIGHT -> CursorShape.EW_RESIZE;
            case TOP | LEFT, BOTTOM | RIGHT -> CursorShape.NWSE_RESIZE;
            case TOP | RIGHT, BOTTOM | LEFT -> CursorShape.NESW_RESIZE;
            default -> CursorShape.DEFAULT;
        };
    }

    /**
     * 中身の画素 {@code content}（{@code cw × ch}。行は上から）と題の棒を、面の画素（{@link #bufferWidth()} × {@link #bufferHeight()}）へ
     * 合成して返す（次の合成まで使ってよい）。中身が今の大きさと違えば（大きさの変わり目）重なる所だけ写す。
     */
    public int[] compose(int[] content, int cw, int ch) {
        int bw = bufferWidth(), bh = bufferHeight();
        if (composed.length != bw * bh) composed = new int[bw * bh];
        int[] bar = title.pixels();
        if (bar != null) {
            int tw = Math.min(title.pixelWidth(), bw);
            for (int y = 0; y < title.pixelHeight() && y < bh; y++) System.arraycopy(bar, y * title.pixelWidth(), composed, y * bw, tw);
        }
        int cy = top() * scale, w = Math.min(cw, bw), rows = Math.min(ch, bh - cy);
        for (int y = 0; y < rows; y++) System.arraycopy(content, y * cw, composed, (cy + y) * bw, w);
        return composed;
    }

    public int bufferWidth() {
        return width * scale;
    }

    public int bufferHeight() {
        return (height + WaylandTitleBar.HEIGHT) * scale;
    }

    public WaylandTitleBar title() {
        return title;
    }

    /** 縁から大きさを変えられるか（最大化していない・大きさを変えられる窓）。 */
    public boolean edgeResize() {
        return edgeResize;
    }

    @Override
    public void close() {
        title.close();
    }
}
