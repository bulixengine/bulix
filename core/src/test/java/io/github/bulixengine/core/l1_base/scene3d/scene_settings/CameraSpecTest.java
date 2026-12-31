package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * カメラの点とレイ（{@link CameraSpec#project}・{@link CameraSpec#unproject}・{@link CameraSpec#ray}）が、同じ見え方を倍精度で組んだものと合うこと。
 * 視点が原点から遠い・近い面が遠い面に比べてずっと近い・上の向きが視線と平行なカメラでも成り立つ（描くための行列の逆では、どれも失われていた）。
 */
class CameraSpecTest {
    private static double[] unit(double x, double y, double z) {
        double n = Math.sqrt(x * x + y * y + z * z);
        return new double[] {x / n, y / n, z / n};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] point(double[] eye, double[] forward, double depth, double[] side, double right, double[] up, double above) {
        double[] p = new double[3];
        for (int i = 0; i < 3; i++) p[i] = eye[i] + forward[i] * depth + side[i] * right + up[i] * above;
        return p;
    }

    private static double distance(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }

    @Test
    void pointsAndRaysAgreeForEveryCamera() {
        Random r = new Random(3);
        double[] nears = {1e-4, 1e-3, 0.1, 5}, ranges = {10, 1e3, 1e5, 1e8}, reaches = {0, 10, 1e3, 1e5};
        for (int i = 0; i < 4000; i++) {
            double reach = reaches[r.nextInt(4)], near = nears[r.nextInt(4)], far = near + ranges[r.nextInt(4)], aspect = 0.3 + 3 * r.nextDouble();
            double[] eye = {(float) (reach * (r.nextDouble() - 0.5)), (float) (reach * (r.nextDouble() - 0.5)), (float) (reach * (r.nextDouble() - 0.5))};
            double[] forward = unit(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()), hint = unit(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
            if (distance(forward, hint) < 0.1 || distance(forward, hint) > 1.9) continue;
            double[] side = cross(forward, hint);
            side = unit(side[0], side[1], side[2]);
            double[] up = cross(side, forward);
            boolean orthographic = r.nextInt(3) == 0;
            double size = orthographic ? 0.1 + 20 * r.nextDouble() : Math.toRadians(5 + 120 * r.nextDouble());
            CameraSpec c = new CameraSpec();
            // 注視点は視線の先の遠くに置く（原点から遠い視点では、近くの注視点が float に丸まって向きが変わる）
            double[] target = point(eye, forward, 1e6, side, 0, up, 0);
            c.lookAt((float) eye[0], (float) eye[1], (float) eye[2], (float) target[0], (float) target[1], (float) target[2], (float) hint[0], (float) hint[1], (float) hint[2]);
            if (orthographic) c.setOrthographic((float) size, (float) aspect, (float) near, (float) far);
            else c.setPerspective((float) size, (float) aspect, (float) near, (float) far);

            double x = 2 * r.nextDouble() - 1, y = 2 * r.nextDouble() - 1, depth = near * Math.pow(far / near, r.nextDouble());
            double half = orthographic ? size / 2 : Math.tan(size / 2) * depth, wide = half * Math.max(1, aspect);
            double[] p = point(eye, forward, depth, side, x * half * aspect, up, y * half), at = p.clone();
            String what = "camera " + i + " near=" + near + " far=" + far + " reach=" + reach + " depth=" + depth + (orthographic ? " orthographic" : "");
            double error = 2e-6 * (depth + wide); // 軸と画角は float（向きの相対誤差 1e-7 ほど）
            c.project(at);
            assertEquals(x, at[0], error / half / aspect + 1e-9, what);
            assertEquals(y, at[1], error / half + 1e-9, what);
            assertTrue(at[2] >= -1 - 1e-6 && at[2] <= 1 + 1e-6, what + ": 奥行き " + at[2]);
            c.unproject(at);
            double coarse = orthographic ? 1e-15 * far : 4e-16 * depth * depth / near; // 奥行きの値そのものの刻み（透視投影は遠いほど粗い）
            assertTrue(distance(p, at) <= 1e-6 * (depth + wide + reach) + coarse, what + ": 戻した点のずれ " + distance(p, at));

            float[] ray = new float[6];
            float length = c.ray(x, y, ray);
            double[] from = {ray[0], ray[1], ray[2]}, dir = {ray[3], ray[4], ray[5]};
            double t = (p[0] - from[0]) * dir[0] + (p[1] - from[1]) * dir[1] + (p[2] - from[2]) * dir[2], off = distance(p, point(from, dir, t, side, 0, up, 0));
            assertTrue(off <= error + 1e-7 * reach, what + ": レイからのずれ " + off);
            assertTrue(t >= -error - 1e-7 * reach && t <= length + error + 1e-6 * length, what + ": レイの長さ " + length + " の外の " + t);
            double slope = orthographic ? 1 : Math.sqrt(1 + (x * x * aspect * aspect + y * y) * Math.tan(size / 2) * Math.tan(size / 2));
            assertEquals((far - near) * slope, length, 1e-5 * length + 1e-4, what + ": 近い面から遠い面まで");
        }
    }

    /** 上の向きが視線と平行でも、横と縦の軸は直交する（真上・真下・真横を見る、上の向きを直していないカメラ）。 */
    @Test
    void theAxesStandEvenWhenUpIsTheViewDirection() {
        double[][] directions = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0.6, 0.8, 0}, {0, 0.6, 0.8}, {0.36, 0.48, 0.8}};
        for (double[] d : directions) {
            for (int sign = -1; sign <= 1; sign += 2) {
                CameraSpec c = new CameraSpec();
                c.lookAt(1, 2, 3, (float) (1 + 5 * d[0]), (float) (2 + 5 * d[1]), (float) (3 + 5 * d[2]), (float) (sign * d[0]), (float) (sign * d[1]), (float) (sign * d[2]));
                c.setPerspective((float) Math.toRadians(90), 1, 1, 10);
                double[][] corner = {{0, 0, -1}, {1, 0, -1}, {0, 1, -1}};
                for (double[] p : corner) c.unproject(p);
                double[] right = {corner[1][0] - corner[0][0], corner[1][1] - corner[0][1], corner[1][2] - corner[0][2]};
                double[] up = {corner[2][0] - corner[0][0], corner[2][1] - corner[0][1], corner[2][2] - corner[0][2]}, normal = cross(right, up);
                assertEquals(1, distance(right, new double[3]), 1e-5, "画角 90° の近い面の半分");
                assertEquals(1, distance(up, new double[3]), 1e-5);
                for (int i = 0; i < 3; i++) assertEquals(-d[i], normal[i], 1e-5, "右 × 上 は視線の逆");
            }
        }
    }
}
