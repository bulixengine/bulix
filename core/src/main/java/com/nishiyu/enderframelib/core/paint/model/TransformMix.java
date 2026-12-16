package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.TransformList;

/**
 * 変形の値の補間（CSS Transforms 1 §9〜§11。M9-4 ⑤）。関数の列を箱の大きさと要素の文脈で px・ラジアンの数に解いた「解いた列」
 * （{@code double[]}。関数 1 つが {@link #STRIDE} 欄）で補間し、{@link #affine} で行列にする。
 *
 * <p>規則（CSS Transforms 1 §9）: 短い方の列を長い方の関数の恒等の値で伸ばし、先頭から同じ原始の関数（{@code translateX} と
 * {@code translate} は同じ {@code translate}）の組を関数ごとに補間する。組が合わなくなった位置から後ろは、それぞれの残りを掛け合わせた行列を
 * 分解して補間する（§11。2D の分解は {@code T · R · せん断 · S}。回転は近い向きへ回る）。</p>
 *
 * <p>何が壊れていたか: 以前は補間の前に列を移動・回転・拡大・せん断の 6 つの数へ潰して数ごとに補間したので、{@code rotate(0→360deg)
 * translateX(100px)} の 50% が回らずに始点に残った（Chrome は反対側）。キーフレームはビューポートを 0・字の大きさを 16px に固定して解いた。</p>
 */
public final class TransformMix {
    private TransformMix() {}

    /** 解いた列の関数 1 つの欄の数: {@code {種類, 引数 6, 周回（ラジアン）}}。 */
    public static final int STRIDE = 8;
    /** 恒等（何も無い）の解いた列。 */
    public static final double[] EMPTY = new double[0];

    /** 解いた列の関数の種類（欄 0。{@link PoseScratch} も読む）。 */
    static final int TRANSLATE = 0, SCALE = 1, ROTATE = 2, ROTATE3D = 3, SKEW = 4, MATRIX = 5;

    /** 関数の列 {@code t}（null・{@code none} は恒等）を、文脈 {@code ctx}（箱の大きさ・ビューポート・字の大きさ）で解いた列にする。 */
    public static double[] resolve(TransformList t, Transforms.Context ctx) {
        if (TransformList.isNone(t) || t.size() == 0) return EMPTY;
        double[] out = new double[t.size() * STRIDE];
        for (int i = 0, n = t.size(); i < n; i++) {
            resolveFunction(t, i, ctx.boxW(), ctx.boxH(), ctx.rootW(), ctx.rootH(), ctx.fontSize(), ctx.rootFontSize(), out, i * STRIDE);
        }
        return out;
    }

    /** 関数の列 {@code t} の {@code i} 番目を、箱の大きさ・ビューポート・字の大きさで解いて {@code out} の位置 {@code o} へ書く（確保しない）。 */
    static void resolveFunction(TransformList t, int i, float boxW, float boxH, float rootW, float rootH, float fontSize, float rootFontSize,
                                double[] out, int o) {
        java.util.Arrays.fill(out, o, o + STRIDE, 0);
        switch (t.op(i)) {
            case TRANSLATE -> {
                out[o] = TRANSLATE;
                out[o + 1] = t.x(i, boxW, rootW, rootH, fontSize, rootFontSize);
                out[o + 2] = t.y(i, boxH, rootW, rootH, fontSize, rootFontSize);
            }
            case SCALE -> {
                out[o] = SCALE;
                out[o + 1] = t.number(i, 0);
                out[o + 2] = t.number(i, 1);
            }
            case ROTATE -> {
                out[o] = ROTATE;
                out[o + 1] = t.number(i, 0);
            }
            case ROTATE3D -> {
                out[o] = ROTATE3D;
                for (int k = 0; k < 4; k++) out[o + 1 + k] = t.number(i, k);
            }
            case SKEW -> {
                out[o] = SKEW;
                out[o + 1] = t.number(i, 0);
                out[o + 2] = t.number(i, 1);
            }
            case MATRIX -> {
                out[o] = MATRIX;
                for (int k = 0; k < 6; k++) out[o + 1 + k] = t.number(i, k);
            }
        }
    }

    /** 関数の列 {@code t} の関数の数（null・{@code none} は 0）。 */
    static int count(TransformList t) {
        return TransformList.isNone(t) ? 0 : t.size();
    }

    /** 拡大・回転・せん断・平行移動の姿勢（{@code M = T · R · skewX · S}。角度は度）の解いた列。 */
    public static double[] ofPose(double tx, double ty, double sx, double sy, double rotDeg, double skewDeg) {
        double[] out = new double[4 * STRIDE];
        set(out, 0, TRANSLATE, tx, ty);
        set(out, STRIDE, ROTATE, Math.toRadians(rotDeg));
        set(out, 2 * STRIDE, SKEW, Math.toRadians(skewDeg), 0);
        set(out, 3 * STRIDE, SCALE, sx, sy);
        return out;
    }

    private static void set(double[] out, int o, int op, double... args) {
        out[o] = op;
        System.arraycopy(args, 0, out, o + 1, args.length);
        if (op == MATRIX && args.length == 6) out[o + 7] = 0;
    }

    /** 解いた列 {@code a} から {@code b} へ {@code t}（0〜1。緩急の行き過ぎで外へ出てよい）だけ進んだ解いた列（§9）。 */
    public static double[] mix(double[] a, double[] b, double t) {
        if (a == b) return a;
        int na = a.length / STRIDE, nb = b.length / STRIDE, n = Math.max(na, nb);
        if (n == 0) return EMPTY;
        double[] out = new double[n * STRIDE];
        int i = 0;
        for (; i < n; i++) {
            int o = i * STRIDE;
            double[] fa = i < na ? a : identityLike(b, o), fb = i < nb ? b : identityLike(a, o);
            int oa = i < na ? o : 0, ob = i < nb ? o : 0;
            if (!samePrimitive(fa, oa, fb, ob)) break;
            mixFunction(fa, oa, fb, ob, t, out, o);
        }
        if (i == n) return out;
        double[] cut = java.util.Arrays.copyOf(out, (i + 1) * STRIDE);
        System.arraycopy(mixRemainder(a, b, i, t), 0, cut, i * STRIDE, STRIDE);
        return cut;
    }

    /** 解いた列 {@code a}・{@code b} の位置 {@code i} から後ろを、それぞれ掛け合わせた行列の補間の関数 1 つ（§9 の 4・§11）。 */
    static double[] mixRemainder(double[] a, double[] b, int i, double t) {
        Transforms.Affine ma = Transforms.Affine.IDENTITY, mb = Transforms.Affine.IDENTITY;
        for (int k = i, na = a.length / STRIDE; k < na; k++) ma = ma.then(function(a, k * STRIDE));
        for (int k = i, nb = b.length / STRIDE; k < nb; k++) mb = mb.then(function(b, k * STRIDE));
        return mixMatrices(ma, mb, t);
    }

    /** 列 {@code src} の位置 {@code o} の関数と同じ種類の恒等の関数（{@code src} を書き換えない新しい 1 関数の列）。 */
    private static double[] identityLike(double[] src, int o) {
        double[] f = new double[STRIDE];
        identityInto(src, o, f);
        return f;
    }

    private static void identityInto(double[] src, int o, double[] f) {
        int op = (int) src[o];
        double x = src[o + 1], y = src[o + 2], z = src[o + 3];
        java.util.Arrays.fill(f, 0, STRIDE, 0);
        f[0] = op;
        switch (op) {
            case SCALE -> { f[1] = 1; f[2] = 1; }
            case ROTATE3D -> { f[1] = x; f[2] = y; f[3] = z; }
            case MATRIX -> { f[1] = 1; f[4] = 1; }
            default -> { }
        }
    }

    /**
     * 解いた列 {@code a} と {@code b} が先頭から最後まで関数ごとに補間できるか（短い方を恒等で埋めた全ての位置で同じ原始の関数。行列の分解に
     * 落ちる所が無い）。
     */
    static boolean perFunction(double[] a, double[] b) {
        for (int o = 0, n = Math.min(a.length, b.length); o < n; o += STRIDE) if (!samePrimitive(a, o, b, o)) return false;
        return true;
    }

    /** 列 {@code x} の位置 {@code ox} から列 {@code y} の位置 {@code oy} への {@code matrix()} の関数の補間（null は恒等の行列）。 */
    static double[] mixMatrixFunction(double[] x, int ox, double[] y, int oy, double t) {
        return mixMatrices(x != null ? function(x, ox) : Transforms.Affine.IDENTITY, y != null ? function(y, oy) : Transforms.Affine.IDENTITY, t);
    }

    /** 2 つの関数が同じ原始の関数か（{@code rotate3d} は軸の向きも同じ。§10）。 */
    static boolean samePrimitive(double[] a, int oa, double[] b, int ob) {
        int op = (int) a[oa];
        if (op != (int) b[ob]) return false;
        if (op != ROTATE3D) return true;
        double la = Math.sqrt(a[oa + 1] * a[oa + 1] + a[oa + 2] * a[oa + 2] + a[oa + 3] * a[oa + 3]);
        double lb = Math.sqrt(b[ob + 1] * b[ob + 1] + b[ob + 2] * b[ob + 2] + b[ob + 3] * b[ob + 3]);
        if (la == 0 || lb == 0) return la == lb;
        for (int k = 1; k <= 3; k++) if (Math.abs(a[oa + k] / la - b[ob + k] / lb) > 1e-9) return false;
        return true;
    }

    static void mixFunction(double[] a, int oa, double[] b, int ob, double t, double[] out, int o) {
        int op = (int) a[oa];
        if (op == MATRIX) {
            System.arraycopy(mixMatrices(function(a, oa), function(b, ob), t), 0, out, o, STRIDE);
            return;
        }
        out[o] = op;
        if (op == ROTATE3D) { // 軸は同じ向き（samePrimitive）。角度だけを補間する
            out[o + 1] = b[ob + 1];
            out[o + 2] = b[ob + 2];
            out[o + 3] = b[ob + 3];
            out[o + 4] = lerp(a[oa + 4], b[ob + 4], t);
            return;
        }
        for (int k = 1; k < STRIDE; k++) out[o + k] = lerp(a[oa + k], b[ob + k], t);
    }

    /** 解いた列を行列にする（関数を宣言の順に掛ける。回転は周回を {@link Transforms.Affine#spin} に積む）。 */
    public static Transforms.Affine affine(double[] r) {
        Transforms.Affine m = Transforms.Affine.IDENTITY;
        for (int o = 0; o < r.length; o += STRIDE) m = m.then(function(r, o));
        return m;
    }

    private static Transforms.Affine function(double[] r, int o) {
        return switch ((int) r[o]) {
            case TRANSLATE -> new Transforms.Affine(1, 0, 0, 1, r[o + 1], r[o + 2]);
            case SCALE -> new Transforms.Affine(r[o + 1], 0, 0, r[o + 2], 0, 0);
            case ROTATE -> Transforms.rotation(r[o + 1]);
            case ROTATE3D -> Transforms.rotation3d(r[o + 1], r[o + 2], r[o + 3], r[o + 4]);
            case SKEW -> new Transforms.Affine(1, Math.tan(r[o + 2]), Math.tan(r[o + 1]), 1, 0, 0);
            default -> new Transforms.Affine(r[o + 1], r[o + 2], r[o + 3], r[o + 4], r[o + 5], r[o + 6], r[o + 7]);
        };
    }

    // ---- 行列の補間（CSS Transforms 1 §11。2D の分解は Chromium の DecomposeTransform2d と同じ T · R · せん断 · S） ----

    /** 行列 {@code a} から {@code b} へ {@code t} だけ進んだ行列の関数 1 つ（{@link #STRIDE} 欄）。 */
    private static double[] mixMatrices(Transforms.Affine a, Transforms.Affine b, double t) {
        double[] da = decompose(a), db = decompose(b);
        if (da == null || db == null) { // 潰れた行列は分解できない: 半分で切り替える（§11 の離散の補間）
            Transforms.Affine m = t < 0.5 ? a : b;
            return new double[]{MATRIX, m.a(), m.b(), m.c(), m.d(), m.e(), m.f(), m.spin()};
        }
        // 一方の x 軸と他方の y 軸が反転していれば、反転の無い回転に直す（§11.2）
        if ((da[2] < 0 && db[3] < 0) || (da[3] < 0 && db[2] < 0)) {
            da[2] = -da[2];
            da[3] = -da[3];
            da[4] += da[4] < 0 ? Math.PI : -Math.PI;
        }
        // 遠回りしない（書かれた周回は行列に無いので、近い向きへ回る）
        if (Math.abs(da[4] - db[4]) > Math.PI) {
            if (da[4] > db[4]) da[4] -= 2 * Math.PI;
            else db[4] -= 2 * Math.PI;
        }
        double[] d = new double[6];
        for (int k = 0; k < 6; k++) d[k] = lerp(da[k], db[k], t);
        Transforms.Affine m = recompose(d);
        return new double[]{MATRIX, m.a(), m.b(), m.c(), m.d(), m.e(), m.f(), d[4]};
    }

    /**
     * 行列を {@code {tx, ty, sx, sy, 角度（ラジアン）, せん断}}（{@code M = T · R · [1 k; 0 1] · S}）に分ける。潰れた行列は null。
     */
    static double[] decompose(Transforms.Affine m) {
        double m11 = m.a(), m12 = m.b(), m21 = m.c(), m22 = m.d();
        double det = m11 * m22 - m12 * m21;
        if (det == 0 || !Double.isFinite(det)) return null;
        double sx = 1, sy = 1;
        if (det < 0) { // 1 つの軸が反転している。反転させるのは小さい方の軸
            if (m11 < m22) sx = -1;
            else sy = -1;
        }
        sx *= Math.sqrt(m11 * m11 + m12 * m12);
        m11 /= sx;
        m12 /= sx;
        double shear = m11 * m21 + m12 * m22;
        m21 -= m11 * shear;
        m22 -= m12 * shear;
        sy *= Math.sqrt(m21 * m21 + m22 * m22);
        return new double[]{m.e(), m.f(), sx, sy, Math.atan2(m12, m11), shear / sy};
    }

    /** {@link #decompose} の逆（周回は角度のまま {@link Transforms.Affine#spin} に持つ）。 */
    static Transforms.Affine recompose(double[] d) {
        double cos = Math.cos(d[4]), sin = Math.sin(d[4]), sx = d[2], sy = d[3], k = d[5];
        // R · [1 k; 0 1] · S
        double a = cos * sx, b = sin * sx;
        double c = (cos * k - sin) * sy, dd = (sin * k + cos) * sy;
        return new Transforms.Affine(a, b, c, dd, d[0], d[1], d[4]);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
