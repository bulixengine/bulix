package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms;

/**
 * 変形の関数を確保なしで掛け合わせる作業域（BX-329 ⑤）: 補間の曲線が 1 フレームに何度も引く変形（キーフレームの段の補間・遷移の今の値と目標・
 * 保つ層の動く範囲の見積もり）を、関数ごとに補間しながら 1 つの行列へ右から掛け、描く項目の姿勢（{@link Transforms#toTrs}）にする。曲線は
 * 不変で描画と論理のスレッドが一緒に読むので、作業域は呼び手（走査の受け手 {@code AnimatedValues}・走査器・当たり判定の作業域）が 1 つずつ持ち、
 * スレッドをまたいで共有しない。
 *
 * <p>関数の並びが合わない所から先（行列の分解）と、{@code matrix()} の関数どうしの補間だけは値を作る（{@link TransformMix} の確保する経路。
 * まれ）。算出値の関数の列（{@link TransformValue} の宣言のままの値）を解く作業域は、初めて要るときに作る。</p>
 */
public final class PoseScratch {
    /** 掛けた行列（{@link Transforms.Affine} と同じ並び）と周回。 */
    private double a = 1, b, c, d = 1, e, f, spin;
    /** 関数の列を 1 つずつ解く作業域（補間の 2 つの端。初めて要るときに作る）。 */
    private double[] fa, fb;
    private float[] trs;

    /** 恒等に戻す。 */
    public PoseScratch reset() {
        a = d = 1;
        b = c = e = f = spin = 0;
        return this;
    }

    double[] fa() {
        if (fa == null) fa = new double[TransformMix.STRIDE];
        return fa;
    }

    double[] fb() {
        if (fb == null) fb = new double[TransformMix.STRIDE];
        return fb;
    }

    /** 解いた列 {@code r} の全ての関数を宣言の順に右から掛ける。 */
    public PoseScratch then(double[] r) {
        for (int o = 0; o < r.length; o += TransformMix.STRIDE) step(r, o, 0, 0, null, 0, 0, 0, 0);
        return this;
    }

    /** 解いた列 {@code x} から {@code y} へ {@code t} だけ進んだ列（{@link TransformMix#mix}）を右から掛ける。 */
    public PoseScratch thenMix(double[] x, double[] y, double t) {
        if (x == y) return then(x);
        int nx = x.length / TransformMix.STRIDE, ny = y.length / TransformMix.STRIDE;
        for (int i = 0, n = Math.max(nx, ny); i < n; i++) {
            int o = i * TransformMix.STRIDE;
            if (!step(i < nx ? x : null, o, 0, 0, i < ny ? y : null, o, 0, 0, t)) {
                remainder(x, y, i, t);
                break;
            }
        }
        return this;
    }

    /**
     * 関数 1 つ（列 {@code x} の位置 {@code ox} から列 {@code y} の位置 {@code oy} へ {@code t} だけ進んだ関数）を右から掛ける。どちらかの列が
     * null なら、他方と同じ種類の恒等の関数（§9 の短い列の埋め）。平行移動には {@code (xdx, xdy)}・{@code (ydx, ydy)} を足す（箱の大きさに
     * 比例する {@code %} の分。{@link TransformValue} の解いた値）。2 つが同じ原始の関数でなければ掛けずに偽（呼び手は残りを {@link #remainder}
     * で掛ける）。
     */
    boolean step(double[] x, int ox, double xdx, double xdy, double[] y, int oy, double ydx, double ydy, double t) {
        if (x != null && y != null && !TransformMix.samePrimitive(x, ox, y, oy)) return false;
        double[] r = x != null ? x : y;
        int ro = x != null ? ox : oy;
        switch ((int) r[ro]) {
            case TransformMix.TRANSLATE -> mul(1, 0, 0, 1, lerp(arg(x, ox, 1, 0) + (x != null ? xdx : 0), arg(y, oy, 1, 0) + (y != null ? ydx : 0), t),
                    lerp(arg(x, ox, 2, 0) + (x != null ? xdy : 0), arg(y, oy, 2, 0) + (y != null ? ydy : 0), t), 0);
            case TransformMix.SCALE -> mul(lerp(arg(x, ox, 1, 1), arg(y, oy, 1, 1), t), 0, 0, lerp(arg(x, ox, 2, 1), arg(y, oy, 2, 1), t), 0, 0, 0);
            case TransformMix.ROTATE -> rotate(lerp(arg(x, ox, 1, 0), arg(y, oy, 1, 0), t));
            case TransformMix.ROTATE3D -> { // 軸は同じ向き（samePrimitive）。到着の側の軸で、角度だけを補間する
                double[] axis = y != null ? y : x;
                int ao = y != null ? oy : ox;
                rotate3d(axis[ao + 1], axis[ao + 2], axis[ao + 3], lerp(arg(x, ox, 4, 0), arg(y, oy, 4, 0), t));
            }
            case TransformMix.SKEW -> mul(1, Math.tan(lerp(arg(x, ox, 2, 0), arg(y, oy, 2, 0), t)), Math.tan(lerp(arg(x, ox, 1, 0), arg(y, oy, 1, 0), t)),
                    1, 0, 0, 0);
            default -> {
                double[] m = TransformMix.mixMatrixFunction(x, ox, y, oy, t);
                mul(m[1], m[2], m[3], m[4], m[5], m[6], m[7]);
            }
        }
        return true;
    }

    /** 列 {@code r}（null は恒等）の位置 {@code o} の関数の引数 {@code k}（恒等なら {@code identity}）。 */
    private static double arg(double[] r, int o, int k, double identity) {
        return r != null ? r[o + k] : identity;
    }

    /** 解いた列 {@code x}・{@code y} の位置 {@code i} から後ろを、それぞれ掛け合わせた行列の補間（§11）として右から掛ける。 */
    void remainder(double[] x, double[] y, int i, double t) {
        double[] m = TransformMix.mixRemainder(x, y, i, t);
        mul(m[1], m[2], m[3], m[4], m[5], m[6], m[7]);
    }

    /** 行列 {@code m} を右から掛ける（確保する経路の値を合わせるとき）。 */
    public PoseScratch then(Transforms.Affine m) {
        mul(m.a(), m.b(), m.c(), m.d(), m.e(), m.f(), m.spin());
        return this;
    }

    /** {@link Transforms#rotation} と同じ行列。 */
    private void rotate(double radians) {
        double cos = Math.cos(radians), sin = Math.sin(radians);
        if (Math.abs(cos) < 1e-12) cos = 0;
        if (Math.abs(sin) < 1e-12) sin = 0;
        mul(cos, sin, -sin, cos, 0, 0, radians);
    }

    /** {@link Transforms#rotation3d} と同じ行列。 */
    private void rotate3d(double x, double y, double z, double radians) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len == 0) return;
        x /= len;
        y /= len;
        z /= len;
        if (x == 0 && y == 0) {
            rotate(radians * Math.signum(z));
            return;
        }
        double cs = Math.cos(radians), sn = Math.sin(radians), k = 1 - cs;
        double r11 = k * x * x + cs, r12 = k * x * y - sn * z;
        double r21 = k * x * y + sn * z, r22 = k * y * y + cs;
        mul(Transforms.minMagnitude(r11), r21, r12, Transforms.minMagnitude(r22), 0, 0, 0);
    }

    /** {@code this · m}（{@link Transforms.Affine#then}）。 */
    private void mul(double ma, double mb, double mc, double md, double me, double mf, double mspin) {
        double na = a * ma + c * mb, nb = b * ma + d * mb;
        double nc = a * mc + c * md, nd = b * mc + d * md;
        double ne = a * me + c * mf + e, nf = b * me + d * mf + f;
        a = na;
        b = nb;
        c = nc;
        d = nd;
        e = ne;
        f = nf;
        spin += mspin;
    }

    private static double lerp(double from, double to, double t) {
        return from + (to - from) * t;
    }

    /**
     * 掛けた行列の姿勢 {@code {tx, ty, sx, sy, 回転（度）, skewX（度）}}（{@link Transforms#toTrs}）。返す配列はこの作業域のもので、次に引くまで
     * 有効。
     */
    public float[] trs() {
        if (trs == null) trs = new float[6];
        Transforms.toTrs(a, b, c, d, e, f, spin, trs);
        return trs;
    }

    /** 掛けた行列の拡大率の絶対値の大きい方（列の長さ。層を画素にする倍率の見積もり）。 */
    public float maxScale() {
        return (float) Math.max(Math.hypot(a, b), Math.hypot(c, d));
    }
}
