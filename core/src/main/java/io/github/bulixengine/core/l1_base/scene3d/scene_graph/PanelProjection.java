package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;

/**
 * 文書の部分木を貼った板（{@link PanelFace}）の面の、文書の座標（板の左上から右下へ、CSS px）と描く範囲の座標（左上から右下へ）の対応。
 * 平面から平面への射影なので 3×3 の行列 1 つで往復できる。画面の点 → 板の点は当たり判定と入力、板の点 → 画面の点は IME の候補の位置と
 * 選択の一覧、{@link #density} は板の絵の解像度に使う。不変。
 */
public final class PanelProjection {
    /** 板の点 {@code (x, y, 1)} → 画面の {@code (x·w, y·w, w)}（行優先）と、その逆。 */
    private final double[] forward = new double[9], back = new double[9];
    private final PanelFace panel;
    private final Scene3DSnapshot world;
    private final int node;
    private final boolean flat;

    /** 写し {@code s} のノード {@code node}（板）を、カメラ {@code camera}（描く範囲の縦横比を入れたもの）で幅 {@code w}・高さ {@code h} の範囲へ写す対応。 */
    public PanelProjection(Scene3DSnapshot s, int node, CameraSpec camera, double w, double h) {
        this.panel = s.panel(node);
        this.world = s;
        this.node = node;
        float[] vp = camera.viewProjMatrix();
        double k = 1.0 / panel.pixelsPerUnit();
        for (int r = 0; r < 3; r++) { // 画面の x・y・w（クリップ座標の行 0・1・3 から）
            double[] c = new double[4];
            for (int col = 0; col < 4; col++) {
                double cx = 0, cy = 0, cw = 0;
                for (int m = 0; m < 4; m++) {
                    double v = s.matrix(node, col * 4 + m);
                    cx += vp[m * 4] * v;
                    cy += vp[m * 4 + 1] * v;
                    cw += vp[m * 4 + 3] * v;
                }
                c[col] = r == 0 ? 0.5 * w * (cx + cw) : r == 1 ? 0.5 * h * (cw - cy) : cw;
            }
            forward[r * 3] = c[0] * k;
            forward[r * 3 + 1] = -c[1] * k;
            forward[r * 3 + 2] = c[3] + (c[1] * panel.height() - c[0] * panel.width()) * 0.5 * k;
        }
        this.flat = !invert(forward, back);
    }

    private static boolean invert(double[] m, double[] out) {
        double a = m[4] * m[8] - m[5] * m[7], b = m[5] * m[6] - m[3] * m[8], c = m[3] * m[7] - m[4] * m[6];
        double det = m[0] * a + m[1] * b + m[2] * c;
        double inv = 1.0 / det;
        if (!Double.isFinite(inv)) return false;
        out[0] = a * inv;
        out[1] = (m[2] * m[7] - m[1] * m[8]) * inv;
        out[2] = (m[1] * m[5] - m[2] * m[4]) * inv;
        out[3] = b * inv;
        out[4] = (m[0] * m[8] - m[2] * m[6]) * inv;
        out[5] = (m[2] * m[3] - m[0] * m[5]) * inv;
        out[6] = c * inv;
        out[7] = (m[1] * m[6] - m[0] * m[7]) * inv;
        out[8] = (m[0] * m[4] - m[1] * m[3]) * inv;
        return true;
    }

    public PanelFace panel() { return panel; }

    /** 板の点 {@code (x, y)} の画面の位置を {@code out} へ。視点の後ろなら偽。 */
    public boolean toScreen(double x, double y, double[] out) {
        double w = forward[6] * x + forward[7] * y + forward[8];
        if (!(w > 1e-9)) return false;
        out[0] = (forward[0] * x + forward[1] * y + forward[2]) / w;
        out[1] = (forward[3] * x + forward[4] * y + forward[5]) / w;
        return true;
    }

    /** 画面の点 {@code (x, y)} の下の、板の面（板の外へも続く）の点を {@code out} へ。面が真横を向く・視点の後ろなら偽。 */
    public boolean toPanel(double x, double y, double[] out) {
        double w = back[6] * x + back[7] * y + back[8];
        if (flat || w == 0) return false;
        double px = (back[0] * x + back[1] * y + back[2]) / w, py = (back[3] * x + back[4] * y + back[5]) / w;
        if (!(forward[6] * px + forward[7] * py + forward[8] > 1e-9)) return false;
        out[0] = px;
        out[1] = py;
        return true;
    }

    /** 板の点 {@code (x, y)} の、レイ {@code ray}（始点 xyz・単位の向き xyz）の始点からの距離（レイが通る点を渡す。手前なら負）。 */
    public float along(double x, double y, float[] ray) {
        double lx = (x - panel.width() * 0.5) / panel.pixelsPerUnit(), ly = (panel.height() * 0.5 - y) / panel.pixelsPerUnit();
        double t = 0;
        for (int k = 0; k < 3; k++) t += (world.matrix(node, k) * lx + world.matrix(node, 4 + k) * ly + world.matrix(node, 12 + k) - ray[k]) * ray[3 + k];
        return (float) t;
    }

    /** 板の 1 CSS px に当たる画面の長さの最大（4 辺の、写した長さ ÷ 元の長さ）。視点の後ろへ回る隅があれば無限大。 */
    public double density() {
        double[] a = new double[2], b = new double[2];
        double most = 0;
        int w = panel.width(), h = panel.height();
        for (int i = 0; i < 4; i++) {
            if (!toScreen(i == 1 || i == 2 ? w : 0, i >= 2 ? h : 0, a)) return Double.POSITIVE_INFINITY;
            int j = i + 1 & 3;
            if (!toScreen(j == 1 || j == 2 ? w : 0, j >= 2 ? h : 0, b)) return Double.POSITIVE_INFINITY;
            most = Math.max(most, Math.hypot(b[0] - a[0], b[1] - a[1]) / ((i & 1) == 0 ? w : h));
        }
        return most;
    }
}
