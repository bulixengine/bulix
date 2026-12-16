package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.TransformList;

/**
 * {@code transform} と個別プロパティ（{@code translate} / {@code rotate} / {@code scale}）を、算出値の関数の列（{@link TransformList}。
 * 字句はスタイルを組むときに 1 回だけ読む。M9-3A）から宣言順どおりに 2D のアフィン行列へ合成する（CSS Transforms 2 §6・§13）。
 *
 * <p>値は {@code [a c e; b d f]} で、点は {@code (x, y) → (a x + c y + e, b x + d y + f)}。{@code matrix(a, b, c, d, e, f)} と同じ並び。
 * 関数は左から右へ座標系に積むので、{@code translate(10px) scale(2)} の行列は {@code T · S}（点にはまず {@code scale} が掛かる）、
 * {@code scale(2) translate(10px)} は {@code S · T} で平行移動が 20px になる。
 *
 * <p>補間は関数の列のまま {@link TransformMix} が行う（M9-4 ⑤）。描画項目が運ぶのは 平行移動・回転・せん断（skewX）・拡縮（{@link #toTrs}）。{@code skew*} と {@code matrix()} のせん断は
 * この 4 つに分解して描く。
 *
 * <p>LIMITATION(制約): 3D の関数は 2D へ正射影した近似で描く。{@code rotateX/Y/3d(θ)} は 3D 回転行列の x・y の面（左上 2×2）を使うので、
 * {@code rotateY} は横幅が cos θ 倍（θ が 90° を越えると裏返る）、{@code rotateX} は高さが cos θ 倍になる。
 * {@code perspective}・{@code translateZ} の奥行き（遠近）の成分は描かれない。README の "Not supported" に対応。
 */
public final class Transforms {
    private Transforms() {}

    /**
     * 2D アフィン行列。{@code spin} は {@code rotate()} に書かれた角度の和（ラジアン）。行列は 360° の回転と回転なしを区別できないので、
     * 回転の「何周したか」だけをここに持つ（{@link #toTrs} が使う）。{@code rotate(0deg) → rotate(360deg)} のアニメーションが
     * 一周するのに必要。
     */
    public record Affine(double a, double b, double c, double d, double e, double f, double spin) {
        public static final Affine IDENTITY = new Affine(1, 0, 0, 1, 0, 0);

        public Affine(double a, double b, double c, double d, double e, double f) {
            this(a, b, c, d, e, f, 0);
        }

        /** {@code this · other}（{@code other} を先に点へ掛ける）。 */
        public Affine then(Affine other) {
            return new Affine(
                    a * other.a + c * other.b, b * other.a + d * other.b,
                    a * other.c + c * other.d, b * other.c + d * other.d,
                    a * other.e + c * other.f + e, b * other.e + d * other.f + f,
                    spin + other.spin);
        }
    }

    /** 長さを px にするための文脈。{@code %} の基準は軸ごとに箱の幅・高さ。 */
    public record Context(float boxW, float boxH, float rootW, float rootH, float fontSize, float rootFontSize) {}

    /**
     * {@code translate} → {@code rotate} → {@code scale} → {@code transform} の順に合成する（個別プロパティが先、CSS Transforms 2 §6）。
     * null・{@code none} のものは飛ばす。値はスタイルを組むときに 1 回だけ読んだ {@link TransformList}（M9-3A）。
     */
    public static Affine compose(TransformList translate, TransformList rotate, TransformList scale, TransformList transform, Context ctx) {
        return then(then(then(then(Affine.IDENTITY, translate, ctx), rotate, ctx), scale, ctx), transform, ctx);
    }

    /** 関数の列を宣言順に合成する。 */
    public static Affine matrix(TransformList t, Context ctx) {
        return then(Affine.IDENTITY, t, ctx);
    }

    /** {@code m} の後に {@code t} の関数を宣言順に掛ける。null・{@code none} は {@code m} のまま（行列を作らない）。 */
    private static Affine then(Affine m, TransformList t, Context ctx) {
        if (t == null) return m;
        for (int i = 0, n = t.size(); i < n; i++) m = m.then(function(t, i, ctx));
        return m;
    }

    private static Affine function(TransformList t, int i, Context ctx) {
        return switch (t.op(i)) {
            case TRANSLATE -> translation(t.x(i, ctx.boxW(), ctx.rootW(), ctx.rootH(), ctx.fontSize(), ctx.rootFontSize()),
                    t.y(i, ctx.boxH(), ctx.rootW(), ctx.rootH(), ctx.fontSize(), ctx.rootFontSize()));
            case SCALE -> scaling(t.number(i, 0), t.number(i, 1));
            case ROTATE -> rotation(t.number(i, 0));
            case ROTATE3D -> rotation3d(t.number(i, 0), t.number(i, 1), t.number(i, 2), t.number(i, 3));
            case SKEW -> new Affine(1, Math.tan(t.number(i, 1)), Math.tan(t.number(i, 0)), 1, 0, 0);
            case MATRIX -> new Affine(t.number(i, 0), t.number(i, 1), t.number(i, 2), t.number(i, 3), t.number(i, 4), t.number(i, 5));
        };
    }

    // ---- 行列の作り方 ----

    private static Affine translation(double x, double y) {
        return new Affine(1, 0, 0, 1, x, y);
    }

    private static Affine scaling(double sx, double sy) {
        return new Affine(sx, 0, 0, sy, 0, 0);
    }

    static Affine rotation(double radians) {
        double cos = Math.cos(radians), sin = Math.sin(radians);
        // 90° の倍数での丸め誤差（cos(π/2) ≈ 6e-17）が、軸平行かの判定を崩さないようにする
        if (Math.abs(cos) < 1e-12) cos = 0;
        if (Math.abs(sin) < 1e-12) sin = 0;
        return new Affine(cos, sin, -sin, cos, 0, 0, radians);
    }

    /**
     * 軸 {@code (x, y, z)} まわりの 3D 回転（ロドリゲスの式）の x・y の面を取った 2D 行列（正射影）。z 軸まわりは普通の 2D 回転。
     * 90° 付近で行列が潰れて描けなくなるのを避けるため、対角成分の大きさの下限を小さく持たせる。
     */
    static Affine rotation3d(double x, double y, double z, double radians) {
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len == 0) return Affine.IDENTITY;
        x /= len;
        y /= len;
        z /= len;
        if (x == 0 && y == 0) return rotation(radians * Math.signum(z));
        double c = Math.cos(radians), s = Math.sin(radians), t = 1 - c;
        double r11 = t * x * x + c, r12 = t * x * y - s * z;
        double r21 = t * x * y + s * z, r22 = t * y * y + c;
        return new Affine(minMagnitude(r11), r21, r12, minMagnitude(r22), 0, 0);
    }

    static double minMagnitude(double v) {
        if (Math.abs(v) >= 1e-3) return v;
        return v < 0 ? -1e-3 : 1e-3;
    }

    // ---- 描画項目へ ----

    /**
     * 行列を、描画項目が運べる 平行移動・拡縮・回転 に分ける（{@code M = T · R · S}。せん断は捨てる）。
     *
     * @return {@code {translateX, translateY, scaleX, scaleY, rotate(度), skewX(度)}}。{@code M = T · R · skewX · S}
     *         （CSS Transforms 2 の 2D 行列の分解）。軸平行なら skewX は 0
     */
    public static float[] toTrs(Affine m) {
        float[] out = new float[6];
        toTrs(m.a(), m.b(), m.c(), m.d(), m.e(), m.f(), m.spin(), out);
        return out;
    }

    /** {@link #toTrs(Affine)} の行列の成分を渡して {@code out}（長さ 6 以上）へ書く形（確保しない。{@link PoseScratch}）。 */
    static void toTrs(double ma, double mb, double mc, double md, double me, double mf, double mspin, float[] out) {
        double sx, sy, rot, skewDeg = 0;
        double spinDeg = Math.toDegrees(mspin);
        if (mb == 0 && mc == 0) {
            // 軸平行（負の拡大は反転のまま。回転 180° に化けさせない）
            sx = ma;
            sy = md;
            // 回転が 360° の倍数なら、行列は回転なしと同じ。書かれた角度の周回数だけ戻す
            rot = sx > 0 && sy > 0 ? 360.0 * Math.round(spinDeg / 360.0) : 0;
        } else {
            sx = Math.hypot(ma, mb);
            rot = Math.toDegrees(Math.atan2(mb, ma));
            // atan2 は (-180°, 180°]。書かれた角度に最も近い周回へ寄せる（回転の連続性を保つ）
            rot += 360.0 * Math.round((spinDeg - rot) / 360.0);
            double det = ma * md - mb * mc;
            sy = sx == 0 ? Math.hypot(mc, md) : det / sx;
            // 2 列目の、1 列目の向きへの成分が せん断（k·sy）
            if (sx != 0 && sy != 0) {
                double ux = ma / sx, uy = mb / sx;
                skewDeg = Math.toDegrees(Math.atan((mc * ux + md * uy) / sy));
            }
        }
        out[0] = (float) me;
        out[1] = (float) mf;
        out[2] = (float) sx;
        out[3] = (float) sy;
        out[4] = (float) rot;
        out[5] = (float) skewDeg;
    }
}
