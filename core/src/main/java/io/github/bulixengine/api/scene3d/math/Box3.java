package io.github.bulixengine.api.scene3d.math;

import org.jetbrains.annotations.ApiStatus;

/**
 * 軸にそろった箱（{@link #min} から {@link #max} まで。空の箱は点を 1 つも含まない）。書き換えられる入れ物で、演算は自分を書き換えて自分を返す。
 * 物の大きさ（{@link io.github.bulixengine.api.scene3d.Object3D#getBoundingBox Object3D#getBoundingBox}）を測る、範囲で選ぶ、ぶつかりを粗く確かめるのに使う。
 */
@ApiStatus.AvailableSince("2.0")
public final class Box3 {
    private double x0 = Double.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = Double.NEGATIVE_INFINITY, y1 = x1, z1 = x1;

    /** 空の箱。 */
    public Box3() {
    }

    public Box3(Vector3 min, Vector3 max) {
        set(min, max);
    }

    /** {@code min} のどれかの成分が {@code max} より大きければ空の箱になる。 */
    public Box3 set(Vector3 min, Vector3 max) {
        return set(min.x(), min.y(), min.z(), max.x(), max.y(), max.z());
    }

    private Box3 set(double x0, double y0, double z0, double x1, double y1, double z1) {
        if (!(x0 <= x1 && y0 <= y1 && z0 <= z1)) return makeEmpty();
        this.x0 = x0;
        this.y0 = y0;
        this.z0 = z0;
        this.x1 = x1;
        this.y1 = y1;
        this.z1 = z1;
        return this;
    }

    public Box3 set(Box3 o) {
        x0 = o.x0;
        y0 = o.y0;
        z0 = o.z0;
        x1 = o.x1;
        y1 = o.y1;
        z1 = o.z1;
        return this;
    }

    public Box3 copy() { return new Box3().set(this); }

    public Box3 makeEmpty() {
        x0 = y0 = z0 = Double.POSITIVE_INFINITY;
        x1 = y1 = z1 = Double.NEGATIVE_INFINITY;
        return this;
    }

    public boolean isEmpty() { return !(x0 <= x1); }

    /** 小さい方の隅（空なら全て正の無限大）。 */
    public Vector3 getMin(Vector3 target) { return target.set(x0, y0, z0); }

    /** 大きい方の隅（空なら全て負の無限大）。 */
    public Vector3 getMax(Vector3 target) { return target.set(x1, y1, z1); }

    /** 中心（空なら (0, 0, 0)）。 */
    public Vector3 getCenter(Vector3 target) { return isEmpty() ? target.set(0, 0, 0) : target.set((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2); }

    /** 幅・高さ・奥行き（空なら (0, 0, 0)）。 */
    public Vector3 getSize(Vector3 target) { return isEmpty() ? target.set(0, 0, 0) : target.set(x1 - x0, y1 - y0, z1 - z0); }

    /** 点が入るまで広げる。 */
    public Box3 expandByPoint(Vector3 p) { return include(p.x(), p.y(), p.z(), p.x(), p.y(), p.z()); }

    /** {@code o} も入るまで広げる。 */
    public Box3 union(Box3 o) { return include(o.x0, o.y0, o.z0, o.x1, o.y1, o.z1); }

    private Box3 include(double ax, double ay, double az, double bx, double by, double bz) {
        x0 = Math.min(x0, ax);
        y0 = Math.min(y0, ay);
        z0 = Math.min(z0, az);
        x1 = Math.max(x1, bx);
        y1 = Math.max(y1, by);
        z1 = Math.max(z1, bz);
        return this;
    }

    /** 点が箱の中か面の上にあるか。 */
    public boolean containsPoint(Vector3 p) {
        return p.x() >= x0 && p.x() <= x1 && p.y() >= y0 && p.y() <= y1 && p.z() >= z0 && p.z() <= z1;
    }

    /** 2 つの箱が重なるか（面が触れるだけでも真）。 */
    public boolean intersectsBox(Box3 o) {
        return o.x0 <= x1 && o.x1 >= x0 && o.y0 <= y1 && o.y1 >= y0 && o.z0 <= z1 && o.z1 >= z0;
    }

    /** 行列（最後の行が 0, 0, 0, 1）を掛けた 8 つの隅が入る箱にする。空の箱は空のまま。 */
    public Box3 applyMatrix4(Matrix4 m) {
        if (isEmpty()) return this;
        double[] from = {x0, y0, z0}, to = {x1, y1, z1}, lo = new double[3], hi = new double[3];
        for (int r = 0; r < 3; r++) {
            lo[r] = hi[r] = m.get(r, 3);
            for (int c = 0; c < 3; c++) {
                double a = m.get(r, c) * from[c], b = m.get(r, c) * to[c];
                lo[r] += Math.min(a, b);
                hi[r] += Math.max(a, b);
            }
        }
        return set(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** 同じ箱か（書き換えられるので、表の鍵には使わない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof Box3 b && x0 == b.x0 && y0 == b.y0 && z0 == b.z0 && x1 == b.x1 && y1 == b.y1 && z1 == b.z1;
    }

    @Override
    public int hashCode() { return java.util.Arrays.hashCode(new double[] {x0 + 0.0, y0 + 0.0, z0 + 0.0, x1 + 0.0, y1 + 0.0, z1 + 0.0}); }

    @Override
    public String toString() { return isEmpty() ? "[empty]" : "[" + x0 + ", " + y0 + ", " + z0 + " .. " + x1 + ", " + y1 + ", " + z1 + "]"; }
}
