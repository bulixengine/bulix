package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

/**
 * フィルター（ぼかし・影）の作業用の画素（BX-302 ②。計画書 §1.20 決定 CO）。1 つの描画器（画面と保つ層の描画先）で分け合い、大きくなるときだけ
 * 確保し直す（以前は 1 回のぼかしに浮動小数点の作業面を 7 枚作り、900×600 で 1 フレーム約 60 MB を確保した）。画素は事前乗算の ARGB
 * の {@code int} を 1 画素 1 語で持つ。フィルターは描画のスレッドで 1 つずつかける（並列はその中の行だけ）ので、同期しない。
 */
public final class FilterScratch {
    /**
     * 格子（画面か、縮小した格子）の上の矩形 {@code [x0, x1) × [y0, y1)} の画素を、配列 {@code px} に行の幅 {@code stride}・原点
     * {@code (ox, oy)} で持つ面。格子の大きさは {@code gw × gh}。矩形の外は透明、格子の外は端の画素（ぼかしの縁の規則）。
     */
    static final class Plane {
        int[] px;
        int stride, ox, oy, gw, gh;
        int x0, y0, x1, y1;

        Plane on(int[] px, int stride, int ox, int oy, int gw, int gh) {
            this.px = px;
            this.stride = stride;
            this.ox = ox;
            this.oy = oy;
            this.gw = gw;
            this.gh = gh;
            return this;
        }

        Plane rect(int x0, int y0, int x1, int y1) {
            this.x0 = x0;
            this.y0 = y0;
            this.x1 = x1;
            this.y1 = y1;
            return this;
        }

        /** 行 {@code y} の x = 0 の画素の位置（矩形の中の {@code x} は {@code row(y) + x}）。 */
        int row(int y) {
            return (y - oy) * stride - ox;
        }

        int w() {
            return x1 - x0;
        }

        int h() {
            return y1 - y0;
        }

        boolean isEmpty() {
            return x1 <= x0 || y1 <= y0;
        }
    }

    /** 作業用の面の数（ぼかしの往復の 2 つと、影の形を持つ 1 つ）。 */
    static final int PLANES = 3;

    private final int[][] bufs = new int[PLANES][];
    private final Plane[] planes = {new Plane(), new Plane(), new Plane()};
    /** フィルターをかける画素（層の画素か画面）を包む面。 */
    final Plane target = new Plane();
    private int[] sums = new int[0], kernel = new int[0];

    /** 作業用の面 {@code k} を、格子 {@code gw × gh} の矩形に合わせて用意する（行の幅は矩形の幅。中身は不定で、使う側が全て書く）。 */
    Plane plane(int k, int x0, int y0, int x1, int y1, int gw, int gh) {
        int need = Math.max(0, (x1 - x0) * (y1 - y0));
        int[] b = bufs[k];
        if (b == null || b.length < need) bufs[k] = b = new int[need];
        return planes[k].on(b, Math.max(0, x1 - x0), x0, y0, gw, gh).rect(x0, y0, x1, y1);
    }

    /** 面 {@code a}・{@code b}（使っている面。null 可）のどちらでもない作業用の面の番号。 */
    int free(Plane a, Plane b) {
        for (int k = 0; k < PLANES; k++) if (planes[k] != a && planes[k] != b) return k;
        throw new IllegalStateException("作業用の面が足りない");
    }

    /** 列ごとの走る和（縦の通り。並列のまとまりは自分の列の分だけを使う）。 */
    int[] sums(int n) {
        if (sums.length < n) sums = new int[n];
        return sums;
    }

    /** ガウスの重みの表。 */
    int[] kernel(int n) {
        if (kernel.length < n) kernel = new int[n];
        return kernel;
    }

    /** 持っている作業用の画素のバイト（計測）。 */
    long bytes() {
        long n = 4L * (sums.length + kernel.length);
        for (int[] b : bufs) if (b != null) n += 4L * b.length;
        return n;
    }
}
