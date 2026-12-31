package io.github.bulixengine.core.l1_base.scene3d.draw_batches;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LightDesc;

/**
 * 主ライト（指向性）の影を写すカメラを、場面と視点から決める。影を落とす物の全体が入る球と、視点から影の距離までの見える範囲が入る球の、小さい方を
 * 正方形の面いっぱいに写す（奥行きはいつも影を落とす物の全体）。
 *
 * <p>視点や物が動いても影の縁が揺れないよう、球の大きさは段（2 の 1/4 乗ずつ）に丸め、中心は面の 1 画素の升目に合わせる。</p>
 */
public final class ShadowCamera {
    /** 影の深さを書く面の 1 辺の画素数。 */
    public static final int SIZE = 2048;

    private final CameraSpec camera = new CameraSpec();
    private final float[] box = new float[6], ball = new float[4];
    private float texel, depth;

    /** 影のカメラ（{@link #fit} が真を返した後だけ）。 */
    public CameraSpec camera() { return camera; }

    /** 面の 1 画素に写るワールドの長さ。 */
    public float texel() { return texel; }

    /** 写す奥行きの長さ（ワールド）。 */
    public float depth() { return depth; }

    /** 写し {@code s} を {@code view} から見るときの影のカメラを決める。影が要らない（ライトが影を落とさない・落とす物が無い）なら偽。 */
    public boolean fit(Scene3DSnapshot s, CameraSpec view) {
        LightDesc light = s.light();
        if (!light.castShadow() || !light.sunny()) return false;
        for (int k = 0; k < 3; k++) {
            box[k] = Float.POSITIVE_INFINITY;
            box[k + 3] = Float.NEGATIVE_INFINITY;
        }
        boolean any = false;
        for (int i = s.next(0); i >= 0; i = s.next(i + 1)) {
            if (!s.castsShadow(i)) continue;
            any = true;
            for (int k = 0; k < 3; k++) {
                box[k] = Math.min(box[k], s.bound(i, k));
                box[k + 3] = Math.max(box[k + 3], s.bound(i, k + 3));
            }
        }
        if (!any) return false;
        float hx = (box[3] - box[0]) * 0.5f, hy = (box[4] - box[1]) * 0.5f, hz = (box[5] - box[2]) * 0.5f;
        float cx = box[0] + hx, cy = box[1] + hy, cz = box[2] + hz, radius = (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
        float dx = light.dirX(), dy = light.dirY(), dz = light.dirZ();
        float half = Math.abs(dx) * hx + Math.abs(dy) * hy + Math.abs(dz) * hz, middle = cx * dx + cy * dy + cz * dz;
        visible(view, light.shadowDistance());
        if (ball[3] < radius) {
            cx = ball[0];
            cy = ball[1];
            cz = ball[2];
            radius = ball[3];
        }
        radius = Math.max(1e-3f, radius) * (1f + 8f / SIZE); // 縁のぼかしと、中心を升目に合わせる分
        radius = (float) Math.pow(2.0, Math.ceil(4.0 * Math.log(radius) / Math.log(2.0)) / 4.0);
        texel = 2f * radius / SIZE;
        depth = 2f * half + 2f * texel;

        // ライトの向きを奥とする座標（上は、向きと平行でない軸）
        boolean steep = Math.abs(dy) > 0.99f;
        float ux = 0f, uy = steep ? 0f : 1f, uz = steep ? 1f : 0f;
        float rx = dy * uz - dz * uy, ry = dz * ux - dx * uz, rz = dx * uy - dy * ux;
        float rl = (float) Math.sqrt(rx * rx + ry * ry + rz * rz);
        rx /= rl;
        ry /= rl;
        rz /= rl;
        ux = ry * dz - rz * dy;
        uy = rz * dx - rx * dz;
        uz = rx * dy - ry * dx;
        float a = snap(cx * rx + cy * ry + cz * rz), b = snap(cx * ux + cy * uy + cz * uz), back = middle - half - 2f * texel;
        float ex = rx * a + ux * b + dx * back, ey = ry * a + uy * b + dy * back, ez = rz * a + uz * b + dz * back;
        camera.setOrthographic(2f * radius, 1f, texel, texel + depth);
        camera.lookAt(ex, ey, ez, ex + dx, ey + dy, ez + dz, ux, uy, uz);
        return true;
    }

    private float snap(float v) { return (float) Math.floor(v / texel + 0.5f) * texel; }

    /** 視点から {@code distance} までの見える範囲が入る球（中心 xyz と半径）を {@link #ball} へ。 */
    private void visible(CameraSpec view, float distance) {
        float fx = view.targetX() - view.eyeX(), fy = view.targetY() - view.eyeY(), fz = view.targetZ() - view.eyeZ();
        float fl = Math.max(1e-20f, (float) Math.sqrt(fx * fx + fy * fy + fz * fz));
        float near = view.nearZ(), far = Math.max(near, Math.min(view.farZ(), distance));
        float[] vp = view.viewProjMatrix();
        // 射影行列の対角（写す行の長さ）: 透視なら 1 / tan、正投影なら 1 / 半分の長さ
        float px = (float) Math.sqrt(vp[0] * vp[0] + vp[4] * vp[4] + vp[8] * vp[8]), py = (float) Math.sqrt(vp[1] * vp[1] + vp[5] * vp[5] + vp[9] * vp[9]);
        float k = 1f / (px * px) + 1f / (py * py), at, r;
        if (view.orthographic()) {
            at = (near + far) * 0.5f;
            r = (float) Math.sqrt(k + (far - near) * (far - near) * 0.25f);
        } else if (k >= (far - near) / (far + near)) {
            at = far;
            r = far * (float) Math.sqrt(k);
        } else {
            at = 0.5f * (far + near) * (1f + k);
            r = (float) Math.sqrt((far - at) * (far - at) + far * far * k);
        }
        ball[0] = view.eyeX() + fx / fl * at;
        ball[1] = view.eyeY() + fy / fl * at;
        ball[2] = view.eyeZ() + fz / fl * at;
        ball[3] = Float.isFinite(r) ? r : Float.POSITIVE_INFINITY;
    }
}
