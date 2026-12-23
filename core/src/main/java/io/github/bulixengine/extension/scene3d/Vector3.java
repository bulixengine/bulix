package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 3 つの数の組（点・向き・拡大）。書き換えられる入れ物で、演算は自分を書き換えて自分を返す（別の値が要るなら {@link #copy}）。 */
@ApiStatus.AvailableSince("2.0")
public final class Vector3 {
    private double x, y, z;

    /** (0, 0, 0)。 */
    public Vector3() {
    }

    public Vector3(double x, double y, double z) {
        set(x, y, z);
    }

    public double x() { return x; }

    public double y() { return y; }

    public double z() { return z; }

    public Vector3 set(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    public Vector3 set(Vector3 v) { return set(v.x, v.y, v.z); }

    public Vector3 copy() { return new Vector3(x, y, z); }

    public Vector3 add(Vector3 v) { return set(x + v.x, y + v.y, z + v.z); }

    public Vector3 sub(Vector3 v) { return set(x - v.x, y - v.y, z - v.z); }

    public Vector3 multiply(double s) { return set(x * s, y * s, z * s); }

    public double dot(Vector3 v) { return x * v.x + y * v.y + z * v.z; }

    /** 自分 × {@code v}。 */
    public Vector3 cross(Vector3 v) { return set(y * v.z - z * v.y, z * v.x - x * v.z, x * v.y - y * v.x); }

    public double length() { return Math.sqrt(dot(this)); }

    public double distanceTo(Vector3 v) {
        double dx = x - v.x, dy = y - v.y, dz = z - v.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** 長さを 1 にする（長さ 0 ならそのまま）。 */
    public Vector3 normalize() {
        double len = length();
        return len > 0 ? multiply(1 / len) : this;
    }

    /** {@code v} へ {@code t}（0 = 自分、1 = {@code v}）だけ寄せる。 */
    public Vector3 lerp(Vector3 v, double t) { return set(x + (v.x - x) * t, y + (v.y - y) * t, z + (v.z - z) * t); }

    /** 回転を掛ける。 */
    public Vector3 applyQuaternion(Quaternion q) {
        double qx = q.x(), qy = q.y(), qz = q.z(), qw = q.w();
        double tx = 2 * (qy * z - qz * y), ty = 2 * (qz * x - qx * z), tz = 2 * (qx * y - qy * x);
        return set(x + qw * tx + qy * tz - qz * ty, y + qw * ty + qz * tx - qx * tz, z + qw * tz + qx * ty - qy * tx);
    }

    /** 点として行列を掛ける（w で割る）。 */
    public Vector3 applyMatrix4(Matrix4 m) {
        double w = m.get(3, 0) * x + m.get(3, 1) * y + m.get(3, 2) * z + m.get(3, 3);
        return set((m.get(0, 0) * x + m.get(0, 1) * y + m.get(0, 2) * z + m.get(0, 3)) / w,
                (m.get(1, 0) * x + m.get(1, 1) * y + m.get(1, 2) * z + m.get(1, 3)) / w,
                (m.get(2, 0) * x + m.get(2, 1) * y + m.get(2, 2) * z + m.get(2, 3)) / w);
    }

    /** 同じ数の組か（書き換えられるので、表の鍵には使わない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof Vector3 v && Double.compare(x, v.x) == 0 && Double.compare(y, v.y) == 0 && Double.compare(z, v.z) == 0;
    }

    @Override
    public int hashCode() { return 31 * (31 * Double.hashCode(x) + Double.hashCode(y)) + Double.hashCode(z); }

    @Override
    public String toString() { return "(" + x + ", " + y + ", " + z + ")"; }
}
