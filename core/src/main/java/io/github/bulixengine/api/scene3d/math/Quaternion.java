package io.github.bulixengine.api.scene3d.math;

import org.jetbrains.annotations.ApiStatus;

/** 回転（単位クォータニオン）。書き換えられる入れ物で、演算は自分を書き換えて自分を返す。角度はラジアン。 */
@ApiStatus.AvailableSince("2.0")
public final class Quaternion {
    private double x, y, z, w = 1;

    /** 回転なし。 */
    public Quaternion() {
    }

    public Quaternion(double x, double y, double z, double w) {
        set(x, y, z, w);
    }

    public double x() { return x; }

    public double y() { return y; }

    public double z() { return z; }

    public double w() { return w; }

    public Quaternion set(double x, double y, double z, double w) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.w = w;
        return this;
    }

    public Quaternion set(Quaternion q) { return set(q.x, q.y, q.z, q.w); }

    public Quaternion copy() { return new Quaternion(x, y, z, w); }

    /** 回転なしにする。 */
    public Quaternion identity() { return set(0, 0, 0, 1); }

    /** 向き {@code axis}（長さは問わない）のまわりの {@code angle} の回転にする。 */
    public Quaternion setFromAxisAngle(Vector3 axis, double angle) {
        double len = axis.length();
        if (!(len > 0)) return identity();
        double s = Math.sin(angle / 2) / len;
        return set(axis.x() * s, axis.y() * s, axis.z() * s, Math.cos(angle / 2));
    }

    /** X・Y・Z の固定の軸のまわりに、この順で回す回転にする（{@link io.github.bulixengine.api.scene3d.Object3D#setRotation Object3D#setRotation} と同じ順）。 */
    public Quaternion setFromRotation(double rx, double ry, double rz) {
        double sx = Math.sin(rx / 2), cx = Math.cos(rx / 2), sy = Math.sin(ry / 2), cy = Math.cos(ry / 2);
        double sz = Math.sin(rz / 2), cz = Math.cos(rz / 2);
        return set(cz * cy * sx - sz * sy * cx, cz * sy * cx + sz * cy * sx, sz * cy * cx - cz * sy * sx, cz * cy * cx + sz * sy * sx);
    }

    /** 向き {@code from} を {@code to} へ重ねる、いちばん短い回転にする（長さは問わない）。 */
    public Quaternion setFromUnitVectors(Vector3 from, Vector3 to) {
        Vector3 a = from.copy().normalize(), b = to.copy().normalize();
        double r = a.dot(b) + 1;
        if (r < 1e-9) { // 真逆: a に直交する軸で半回転
            return Math.abs(a.x()) > Math.abs(a.z()) ? set(-a.y(), a.x(), 0, 0).normalize() : set(0, -a.z(), a.y(), 0).normalize();
        }
        Vector3 c = a.copy().cross(b);
        return set(c.x(), c.y(), c.z(), r).normalize();
    }

    /** 自分 · {@code q}（{@code q} の後に自分を掛ける回転）。 */
    public Quaternion multiply(Quaternion q) { return product(this, q); }

    /** {@code q} · 自分。 */
    public Quaternion premultiply(Quaternion q) { return product(q, this); }

    private Quaternion product(Quaternion a, Quaternion b) {
        return set(a.w * b.x + a.x * b.w + a.y * b.z - a.z * b.y, a.w * b.y - a.x * b.z + a.y * b.w + a.z * b.x,
                a.w * b.z + a.x * b.y - a.y * b.x + a.z * b.w, a.w * b.w - a.x * b.x - a.y * b.y - a.z * b.z);
    }

    /** 逆向きの回転にする（単位のとき）。 */
    public Quaternion conjugate() { return set(-x, -y, -z, w); }

    public double dot(Quaternion q) { return x * q.x + y * q.y + z * q.z + w * q.w; }

    public double length() { return Math.sqrt(dot(this)); }

    /** 長さを 1 にする（長さ 0 なら回転なし）。 */
    public Quaternion normalize() {
        double len = length();
        return len > 0 ? set(x / len, y / len, z / len, w / len) : identity();
    }

    /** {@code q} へ {@code t}（0 = 自分、1 = {@code q}）だけ、近い方の弧に沿って回す。 */
    public Quaternion slerp(Quaternion q, double t) {
        double cos = dot(q), sign = cos < 0 ? -1 : 1;
        cos = Math.abs(cos);
        double a, b;
        if (cos > 0.9995) { // ほとんど同じ向き: 直線で足りる
            a = 1 - t;
            b = t;
        } else {
            double theta = Math.acos(cos), sin = Math.sin(theta);
            a = Math.sin((1 - t) * theta) / sin;
            b = Math.sin(t * theta) / sin;
        }
        b *= sign;
        return set(x * a + q.x * b, y * a + q.y * b, z * a + q.z * b, w * a + q.w * b).normalize();
    }

    /** 同じ数の組か（{@code q} と {@code -q} は同じ回転でも等しくない。書き換えられるので、表の鍵には使わない）。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof Quaternion q && Double.compare(x, q.x) == 0 && Double.compare(y, q.y) == 0 && Double.compare(z, q.z) == 0
                && Double.compare(w, q.w) == 0;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * Double.hashCode(x) + Double.hashCode(y)) + Double.hashCode(z)) + Double.hashCode(w);
    }

    @Override
    public String toString() { return "(" + x + ", " + y + ", " + z + ", " + w + ")"; }
}
