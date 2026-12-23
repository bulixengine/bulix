package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 4×4 の行列（列ベクトルへ左から掛ける）。書き換えられる入れ物で、演算は自分を書き換えて自分を返す。 */
@ApiStatus.AvailableSince("2.0")
public final class Matrix4 {
    /** 列優先。 */
    private final double[] m = new double[16];

    /** 単位行列。 */
    public Matrix4() {
        identity();
    }

    public Matrix4 identity() {
        for (int i = 0; i < 16; i++) m[i] = i % 5 == 0 ? 1 : 0;
        return this;
    }

    /** {@code row} 行 {@code column} 列の値（0〜3）。 */
    public double get(int row, int column) { return m[index(row, column)]; }

    public Matrix4 set(int row, int column, double value) {
        m[index(row, column)] = value;
        return this;
    }

    private static int index(int row, int column) {
        if ((row | column) < 0 || row > 3 || column > 3) throw new IndexOutOfBoundsException("(" + row + ", " + column + ")");
        return column * 4 + row;
    }

    public Matrix4 set(Matrix4 o) {
        System.arraycopy(o.m, 0, m, 0, 16);
        return this;
    }

    public Matrix4 copy() { return new Matrix4().set(this); }

    /** 自分 · {@code o}（{@code o} の後に自分を掛ける）。 */
    public Matrix4 multiply(Matrix4 o) { return product(this, o); }

    /** {@code o} · 自分。 */
    public Matrix4 premultiply(Matrix4 o) { return product(o, this); }

    private Matrix4 product(Matrix4 a, Matrix4 b) {
        double[] out = new double[16];
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                double s = 0;
                for (int k = 0; k < 4; k++) s += a.m[k * 4 + r] * b.m[c * 4 + k];
                out[c * 4 + r] = s;
            }
        }
        System.arraycopy(out, 0, m, 0, 16);
        return this;
    }

    /** 拡大 → 回転 → 移動の順に掛ける行列にする。 */
    public Matrix4 compose(Vector3 position, Quaternion rotation, Vector3 scale) {
        double x = rotation.x(), y = rotation.y(), z = rotation.z(), w = rotation.w();
        double sx = scale.x(), sy = scale.y(), sz = scale.z();
        double[] v = {(1 - 2 * (y * y + z * z)) * sx, 2 * (x * y + w * z) * sx, 2 * (x * z - w * y) * sx, 0,
                2 * (x * y - w * z) * sy, (1 - 2 * (x * x + z * z)) * sy, 2 * (y * z + w * x) * sy, 0,
                2 * (x * z + w * y) * sz, 2 * (y * z - w * x) * sz, (1 - 2 * (x * x + y * y)) * sz, 0,
                position.x(), position.y(), position.z(), 1};
        System.arraycopy(v, 0, m, 0, 16);
        return this;
    }

    public double determinant() {
        double[] a = m.clone();
        double det = 1;
        for (int c = 0; c < 4; c++) {
            int p = pivot(a, c);
            if (a[c * 4 + p] == 0) return 0;
            if (p != c) {
                swapRows(a, p, c);
                det = -det;
            }
            det *= a[c * 4 + c];
            for (int r = c + 1; r < 4; r++) {
                double f = a[c * 4 + r] / a[c * 4 + c];
                for (int k = c; k < 4; k++) a[k * 4 + r] -= f * a[k * 4 + c];
            }
        }
        return det;
    }

    /**
     * 逆行列にする。
     *
     * @throws ArithmeticException 逆行列が無い（自分は変わらない）
     */
    public Matrix4 invert() {
        double[] a = m.clone(), out = new Matrix4().m;
        for (int c = 0; c < 4; c++) { // ガウス・ジョルダン（列ごとに絶対値の最大を軸にする）
            int p = pivot(a, c);
            if (a[c * 4 + p] == 0) throw new ArithmeticException("singular matrix");
            swapRows(a, p, c);
            swapRows(out, p, c);
            double d = 1 / a[c * 4 + c];
            for (int k = 0; k < 4; k++) {
                a[k * 4 + c] *= d;
                out[k * 4 + c] *= d;
            }
            for (int r = 0; r < 4; r++) {
                double f = r == c ? 0 : a[c * 4 + r];
                if (f == 0) continue;
                for (int k = 0; k < 4; k++) {
                    a[k * 4 + r] -= f * a[k * 4 + c];
                    out[k * 4 + r] -= f * out[k * 4 + c];
                }
            }
        }
        System.arraycopy(out, 0, m, 0, 16);
        return this;
    }

    private static int pivot(double[] a, int c) {
        int p = c;
        for (int r = c + 1; r < 4; r++) if (Math.abs(a[c * 4 + r]) > Math.abs(a[c * 4 + p])) p = r;
        return p;
    }

    private static void swapRows(double[] a, int p, int q) {
        if (p == q) return;
        for (int k = 0; k < 4; k++) {
            double t = a[k * 4 + p];
            a[k * 4 + p] = a[k * 4 + q];
            a[k * 4 + q] = t;
        }
    }

    /** 同じ値の行列か（書き換えられるので、表の鍵には使わない）。 */
    @Override
    public boolean equals(Object o) { return o instanceof Matrix4 x && java.util.Arrays.equals(m, x.m); }

    @Override
    public int hashCode() { return java.util.Arrays.hashCode(m); }

    @Override
    public String toString() {
        StringBuilder s = new StringBuilder();
        for (int r = 0; r < 4; r++) {
            s.append(r == 0 ? "[" : "; ");
            for (int c = 0; c < 4; c++) s.append(c == 0 ? "" : " ").append(m[c * 4 + r]);
        }
        return s.append(']').toString();
    }
}
