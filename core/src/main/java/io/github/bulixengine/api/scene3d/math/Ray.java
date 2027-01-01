package io.github.bulixengine.api.scene3d.math;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 始点と向きの半直線（向きは長さ 1 にそろえる）。書き換えられる入れ物。物に当てるのは {@link io.github.bulixengine.api.scene3d.Raycaster Raycaster} で、こちらは、窓の点の下の地面の位置
 * （{@link io.github.bulixengine.api.scene3d.Raycaster#getRay Raycaster#getRay} と {@link #intersectPlane}）のように、物の無い面や箱との交わりを求めるのに使う。
 */
@ApiStatus.AvailableSince("2.0")
public final class Ray {
    private double ox, oy, oz, dx, dy, dz = -1;

    /** 原点から -Z へ。 */
    public Ray() {
    }

    public Ray(Vector3 origin, Vector3 direction) {
        set(origin, direction);
    }

    /** @throws IllegalArgumentException 向きの長さが 0 か有限でない */
    public Ray set(Vector3 origin, Vector3 direction) {
        double len = direction.length();
        if (!(len > 0) || Double.isInfinite(len)) throw new IllegalArgumentException("direction: " + direction);
        ox = origin.x();
        oy = origin.y();
        oz = origin.z();
        dx = direction.x() / len;
        dy = direction.y() / len;
        dz = direction.z() / len;
        return this;
    }

    public Vector3 getOrigin(Vector3 target) { return target.set(ox, oy, oz); }

    public Vector3 getDirection(Vector3 target) { return target.set(dx, dy, dz); }

    /** 始点から {@code distance} だけ進んだ点。 */
    public Vector3 at(double distance, Vector3 target) { return target.set(ox + dx * distance, oy + dy * distance, oz + dz * distance); }

    /**
     * 点 {@code p} が {@code normal · p = constant} を満たす平面との交点を {@code target} へ（高さ 0 の地面なら {@code normal} が (0, 1, 0)、
     * {@code constant} が 0）。平行か、平面が始点の後ろなら {@code null}（{@code target} は変わらない）。
     */
    @Nullable
    public Vector3 intersectPlane(Vector3 normal, double constant, Vector3 target) {
        double along = normal.x() * dx + normal.y() * dy + normal.z() * dz;
        double t = (constant - (normal.x() * ox + normal.y() * oy + normal.z() * oz)) / along;
        return t >= 0 && t < Double.POSITIVE_INFINITY ? at(t, target) : null;
    }

    /** 箱に入る点を {@code target} へ（始点が箱の中なら始点）。当たらなければ {@code null}（{@code target} は変わらない）。 */
    @Nullable
    public Vector3 intersectBox(Box3 box, Vector3 target) {
        if (box.isEmpty()) return null;
        Vector3 min = box.getMin(new Vector3()), max = box.getMax(new Vector3());
        double[] o = {ox, oy, oz}, d = {dx, dy, dz}, a = {min.x(), min.y(), min.z()}, b = {max.x(), max.y(), max.z()};
        double from = 0, to = Double.POSITIVE_INFINITY;
        for (int k = 0; k < 3; k++) {
            if (d[k] == 0) {
                if (o[k] < a[k] || o[k] > b[k]) return null;
                continue;
            }
            double t0 = (a[k] - o[k]) / d[k], t1 = (b[k] - o[k]) / d[k];
            from = Math.max(from, Math.min(t0, t1));
            to = Math.min(to, Math.max(t0, t1));
        }
        return from <= to ? at(from, target) : null;
    }

    @Override
    public String toString() { return "(" + ox + ", " + oy + ", " + oz + ") -> (" + dx + ", " + dy + ", " + dz + ")"; }
}
