package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

/**
 * 両方向を切る箱が子を切る形の角（パディングの箱の内側の角丸。BX-322 ⑥）: 描画（{@code WalkSupport#computeChildClipRect}）と当たり判定
 * （{@code SceneHitGeometry#withinChildClip}）が同じ式を使う。半径はシーンが 1 度だけ読んだ外側の角丸（{@link SceneLayer#corners}）から引く
 * （以前は描画が毎フレームスタイルから解き、当たり判定は矩形だけを見た）。状態を持たない。
 */
public final class InnerCorners {
    private InnerCorners() { }

    /**
     * 層 {@code l} の内側の角の半径を {@code out[0..3]}（横。左上・右上・右下・左下）と {@code out[4..7]}（縦）へ書き、楕円の角があるかを返す
     * （角丸が無ければ全部 0 で偽）。円の角は、外側の半径の小さい方から隣り合う枠の太い方を引いた 1 つの半径（負になりうる。使う側が 0 へ丸める）で、
     * 縦にも同じ値を書く。楕円の角は軸ごとに枠を引く。
     */
    public static boolean of(SceneLayer l, float[] out) {
        if (l.corners() == null) {
            java.util.Arrays.fill(out, 0, 8, 0f);
            return false;
        }
        float[] d = l.corners().data(); // [0, 0, w, h, rx×4, ry×4]
        boolean elliptical = false;
        for (int i = 0; i < 4; i++) elliptical |= Math.round(d[4 + i]) != Math.round(d[8 + i]);
        if (!elliptical) {
            out[0] = out[4] = Math.min(d[4], d[8]) - Math.max(l.bT(), l.bL());
            out[1] = out[5] = Math.min(d[5], d[9]) - Math.max(l.bT(), l.bR());
            out[2] = out[6] = Math.min(d[6], d[10]) - Math.max(l.bB(), l.bR());
            out[3] = out[7] = Math.min(d[7], d[11]) - Math.max(l.bB(), l.bL());
            return false;
        }
        out[0] = Math.max(0f, d[4] - l.bL());
        out[4] = Math.max(0f, d[8] - l.bT());
        out[1] = Math.max(0f, d[5] - l.bR());
        out[5] = Math.max(0f, d[9] - l.bT());
        out[2] = Math.max(0f, d[6] - l.bR());
        out[6] = Math.max(0f, d[10] - l.bB());
        out[3] = Math.max(0f, d[7] - l.bL());
        out[7] = Math.max(0f, d[11] - l.bB());
        return true;
    }

    /**
     * 層の左上を原点とする点 {@code (x, y)} が、パディングの箱の内側の角丸の外の角にあるか（矩形の外かは呼び手が見る）。半径は描画の切り抜きと
     * 同じく箱の半分へ丸め、片方の軸が 0 の角は角を落とさない。
     */
    public static boolean outsideCurve(SceneLayer l, double x, double y) {
        if (l.corners() == null) return false;
        float[] r = new float[8];
        boolean elliptical = of(l, r);
        float x0 = l.bL(), y0 = l.bT(), x1 = l.w - l.bR(), y1 = l.h - l.bB();
        float halfW = Math.max(0f, (x1 - x0) / 2f), halfH = Math.max(0f, (y1 - y0) / 2f);
        for (int i = 0; i < 4; i++) {
            float rx = elliptical ? Math.clamp(r[i], 0f, halfW) : Math.clamp(r[i], 0f, Math.min(halfW, halfH));
            float ry = elliptical ? Math.clamp(r[4 + i], 0f, halfH) : rx;
            if (rx <= 0f || ry <= 0f) continue;
            double cx = i == 0 || i == 3 ? x0 + rx : x1 - rx, cy = i < 2 ? y0 + ry : y1 - ry;
            boolean inCorner = (i == 0 || i == 3 ? x < cx : x > cx) && (i < 2 ? y < cy : y > cy);
            if (!inCorner) continue;
            double nx = (x - cx) / rx, ny = (y - cy) / ry;
            return nx * nx + ny * ny > 1.0;
        }
        return false;
    }
}
