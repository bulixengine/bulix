package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.TransformList;

/**
 * 補間の端になる変形の算出値（M9-4 ⑤）: {@code translate}・{@code rotate}・{@code scale}・{@code transform} の 4 つのプロパティの関数の列と、
 * 長さを絶対にする文脈（字の大きさ・根の字の大きさ・ビューポート。{@code em}・{@code rem}・{@code vw} は算出値の時点の値で解く）。
 * {@code %} だけは箱の大きさに対して残し、引くときに読み手が渡す箱の大きさで解く。
 *
 * <p>形は 3 つ: 宣言のままの列（{@link #of}）、解いた列（{@link #pose} と、関数ごとに補間できる 2 つの値の途中。平行移動の引数は
 * 「大きさ 0 の箱の値 + 箱の幅・高さへの傾き」で持ち、{@code %} を引くときに解く）、そして関数の並びが合わない 2 つの値の途中（行列の分解は
 * 箱の大きさに比例しないので、両端を持って引くときに解く。{@link #between}）。遷移の途中で目標が変わると、次の遷移はその時刻の値から始まる
 * （CSS Transitions 1 §3）。その値はほとんど関数ごとに補間できるので、作るときに 1 度だけ解いた列にし、引くたびに両端を解き直さない。</p>
 *
 * <p>描くフレームの読み手は {@link #applyTo}・{@link #mixInto} で作業域 {@link PoseScratch} へ掛ける（確保しない）。{@link #resolve}・
 * {@link #matrix}・{@link #mix} は値を作る口（作るときと試験）。</p>
 *
 * <p>何が壊れていたか: 以前は曲線が変形を移動・回転・拡大・せん断の 6 つの数（平行移動は箱の大きさ 3 通りで解いた 1 次式）へ潰して持ち、数ごとに
 * 補間した（関数ごとの補間にならない。§1.8）。</p>
 */
public final class TransformValue {
    /** 変形の無い値。 */
    public static final TransformValue NONE = new TransformValue(null, null, null, null, 16f, 16f, 0f, 0f, null, null, null, null, null, 0, 0);

    /** 4 つのプロパティの位置（合成の順。CSS Transforms 2 §6）。 */
    public static final int TRANSLATE = 0, ROTATE = 1, SCALE = 2, TRANSFORM = 3;

    /** 並びの合わない途中の値を入れ子にしてよい深さ（遷移を何度も替えても引く費用が際限なく増えないように。越えたら近い端に寄せる）。 */
    private static final int MAX_DEPTH = 6;

    private static final double[][] NO_LISTS = {TransformMix.EMPTY, TransformMix.EMPTY, TransformMix.EMPTY, TransformMix.EMPTY};

    /** 宣言のままの列（解いた列・途中の値なら null）。 */
    private final TransformList translate, rotate, scale, transform;
    private final float fontSize, rootFontSize, rootW, rootH;
    /**
     * 解いた列（宣言のままの値・並びの合わない途中の値なら null）: プロパティごとの大きさ 0 の箱で解いた列と、平行移動の関数の引数の箱の幅・高さ
     * への傾き（関数ごとに 1 つ。平行移動でない関数は 0。null は全て 0）。
     */
    private final double[][] base, slopeX, slopeY;
    /** 並びの合わない途中の値（{@link #between}）の両端と進み。そうでなければ null。 */
    private final TransformValue from, to;
    private final double t;
    private final int depth;

    private TransformValue(TransformList translate, TransformList rotate, TransformList scale, TransformList transform, float fontSize,
                           float rootFontSize, float rootW, float rootH, double[][] base, double[][] slopeX, double[][] slopeY,
                           TransformValue from, TransformValue to, double t, int depth) {
        this.translate = translate;
        this.rotate = rotate;
        this.scale = scale;
        this.transform = transform;
        this.fontSize = fontSize;
        this.rootFontSize = rootFontSize;
        this.rootW = rootW;
        this.rootH = rootH;
        this.base = base;
        this.slopeX = slopeX;
        this.slopeY = slopeY;
        this.from = from;
        this.to = to;
        this.t = t;
        this.depth = depth;
    }

    /**
     * 4 つのプロパティの算出値（どれも null・{@code none} 可）と、長さを絶対にする文脈（字の大きさ {@code fontSize}・根の字の大きさ
     * {@code rootFontSize}・ビューポート {@code rootW × rootH}）の値。全て無ければ {@link #NONE}。
     */
    public static TransformValue of(TransformList translate, TransformList rotate, TransformList scale, TransformList transform,
                                    float fontSize, float rootFontSize, float rootW, float rootH) {
        if (TransformList.isNone(translate) && TransformList.isNone(rotate) && TransformList.isNone(scale) && TransformList.isNone(transform)) {
            return NONE;
        }
        return new TransformValue(translate, rotate, scale, transform, fontSize, rootFontSize, rootW, rootH, null, null, null, null, null, 0, 0);
    }

    /** 解いた姿勢（{@code M = T · R · skewX · S}。角度は度）の値（描く項目の値から曲線を作るテストの道具）。 */
    public static TransformValue pose(float tx, float ty, float sx, float sy, float rotDeg, float skewDeg) {
        if (tx == 0f && ty == 0f && sx == 1f && sy == 1f && rotDeg == 0f && skewDeg == 0f) return NONE;
        double[][] lists = NO_LISTS.clone();
        lists[TRANSFORM] = TransformMix.ofPose(tx, ty, sx, sy, rotDeg, skewDeg);
        return resolved(lists, null, null);
    }

    private static TransformValue resolved(double[][] base, double[][] slopeX, double[][] slopeY) {
        return new TransformValue(null, null, null, null, 16f, 16f, 0f, 0f, base, slopeX, slopeY, null, null, 0, 0);
    }

    /**
     * {@code a} から {@code b} へ {@code t} だけ進んだ途中の値。全てのプロパティの関数の並びが合えば、関数ごとに補間した解いた列にする（平行移動の
     * 傾きも補間する。{@code %} は引くときに解く）。合わなければ両端を持って引くときに解く。
     */
    public static TransformValue between(TransformValue a, TransformValue b, double t) {
        if (t <= 0 || a == b) return a;
        if (t >= 1) return b;
        if (a.from == null && b.from == null) {
            double[][] ba = a.base(), bb = b.base();
            boolean matches = true;
            for (int k = 0; k < 4 && matches; k++) matches = TransformMix.perFunction(ba[k], bb[k]);
            if (matches) {
                double[][] sxa = a.slopes(true), sya = a.slopes(false), sxb = b.slopes(true), syb = b.slopes(false);
                double[][] base = new double[4][], sx = new double[4][], sy = new double[4][];
                for (int k = 0; k < 4; k++) {
                    base[k] = TransformMix.mix(ba[k], bb[k], t);
                    sx[k] = lerpSlopes(sxa[k], sxb[k], t);
                    sy[k] = lerpSlopes(sya[k], syb[k], t);
                }
                return resolved(base, sx, sy);
            }
        }
        int depth = Math.max(a.depth, b.depth) + 1;
        if (depth > MAX_DEPTH) return t < 0.5 ? a : b;
        return new TransformValue(null, null, null, null, 16f, 16f, 0f, 0f, null, null, null, a, b, t, depth);
    }

    /** 大きさ 0 の箱で解いた 4 つの列（並びの合わない途中の値では呼ばない）。 */
    private double[][] base() {
        if (base != null) return base;
        double[][] out = new double[4][];
        Transforms.Context ctx = new Transforms.Context(0f, 0f, rootW, rootH, fontSize, rootFontSize);
        for (int k = 0; k < 4; k++) out[k] = TransformMix.resolve(list(k), ctx);
        return out;
    }

    /** 平行移動の引数の、箱の幅（{@code x}）か高さへの傾き（関数ごと。並びの合わない途中の値では呼ばない）。 */
    private double[][] slopes(boolean x) {
        if (base != null) {
            double[][] s = x ? slopeX : slopeY;
            if (s != null) return s;
            double[][] zero = new double[4][];
            for (int k = 0; k < 4; k++) zero[k] = new double[base[k].length / TransformMix.STRIDE];
            return zero;
        }
        double[][] out = new double[4][];
        for (int k = 0; k < 4; k++) {
            TransformList l = list(k);
            int n = TransformMix.count(l);
            out[k] = new double[n];
            for (int i = 0; i < n; i++) {
                if (l.op(i) != TransformList.Op.TRANSLATE) continue;
                out[k][i] = x ? l.x(i, 1f, rootW, rootH, fontSize, rootFontSize) - l.x(i, 0f, rootW, rootH, fontSize, rootFontSize)
                        : l.y(i, 1f, rootW, rootH, fontSize, rootFontSize) - l.y(i, 0f, rootW, rootH, fontSize, rootFontSize);
            }
        }
        return out;
    }

    private static double[] lerpSlopes(double[] a, double[] b, double t) {
        double[] out = new double[Math.max(a.length, b.length)];
        for (int i = 0; i < out.length; i++) {
            double from = i < a.length ? a[i] : 0, to = i < b.length ? b[i] : 0;
            out[i] = from + (to - from) * t;
        }
        return out;
    }

    /** 変形の無い値か。 */
    public boolean isNone() {
        return this == NONE;
    }

    /**
     * 大きさ {@code w × h} の箱で解いた 4 つの列（{@link #TRANSLATE}〜{@link #TRANSFORM} の順。{@link TransformMix} の解いた列。値を作る）。
     */
    public double[][] resolve(float w, float h) {
        double[][] out = new double[4][];
        if (from != null) {
            double[][] a = from.resolve(w, h), b = to.resolve(w, h);
            for (int k = 0; k < 4; k++) out[k] = TransformMix.mix(a[k], b[k], t);
            return out;
        }
        if (base != null) {
            for (int k = 0; k < 4; k++) {
                out[k] = base[k].clone();
                for (int i = 0, o = 0; o < out[k].length; i++, o += TransformMix.STRIDE) {
                    if ((int) out[k][o] != TransformMix.TRANSLATE) continue;
                    out[k][o + 1] += slope(slopeX, k, i) * w;
                    out[k][o + 2] += slope(slopeY, k, i) * h;
                }
            }
            return out;
        }
        Transforms.Context ctx = new Transforms.Context(w, h, rootW, rootH, fontSize, rootFontSize);
        for (int k = 0; k < 4; k++) out[k] = TransformMix.resolve(list(k), ctx);
        return out;
    }

    private static double slope(double[][] s, int k, int i) {
        return s == null || i >= s[k].length ? 0 : s[k][i];
    }

    /** 大きさ {@code w × h} の箱でのこの値の行列（値を作る）。 */
    public Transforms.Affine matrix(float w, float h) {
        return compose(resolve(w, h));
    }

    /** {@code a} から {@code b} へ {@code t} だけ進んだ値の、大きさ {@code w × h} の箱での行列（プロパティごとに補間して合成する。値を作る）。 */
    public static Transforms.Affine mix(TransformValue a, TransformValue b, double t, float w, float h) {
        double[][] ra = a.resolve(w, h), rb = b.resolve(w, h);
        double[][] out = new double[4][];
        for (int k = 0; k < 4; k++) out[k] = TransformMix.mix(ra[k], rb[k], t);
        return compose(out);
    }

    /**
     * この値の大きさ {@code w × h} の箱での行列を {@code p} に右から掛けて {@code p} を返す（{@link #matrix} と同じ値。並びの合わない途中の値の
     * ほかは確保しない）。
     */
    public PoseScratch applyTo(PoseScratch p, float w, float h) {
        if (from != null) return p.then(matrix(w, h));
        for (int k = 0; k < 4; k++) {
            for (int i = 0, n = count(k); i < n; i++) {
                double[] r = functionAt(k, i, w, h, base != null ? null : p.fa());
                p.step(r, offset(i), dx(k, i, w), dy(k, i, h), null, 0, 0, 0, 0);
            }
        }
        return p;
    }

    /**
     * {@code a} から {@code b} へ {@code t} だけ進んだ値の行列を {@code p} に右から掛ける（{@link #mix} と同じ値。関数を 1 つずつ解いて補間し、
     * 関数の並びが合わない所から先と、並びの合わない途中の値だけ値を作る）。
     */
    public static void mixInto(TransformValue a, TransformValue b, double t, float w, float h, PoseScratch p) {
        if (a.from != null || b.from != null) {
            p.then(mix(a, b, t, w, h));
            return;
        }
        for (int k = 0; k < 4; k++) {
            int na = a.count(k), nb = b.count(k);
            for (int i = 0, n = Math.max(na, nb); i < n; i++) {
                boolean hasA = i < na, hasB = i < nb;
                double[] x = hasA ? a.functionAt(k, i, w, h, a.base != null ? null : p.fa()) : null;
                double[] y = hasB ? b.functionAt(k, i, w, h, b.base != null ? null : p.fb()) : null;
                if (!p.step(x, a.offset(i), hasA ? a.dx(k, i, w) : 0, hasA ? a.dy(k, i, h) : 0,
                        y, b.offset(i), hasB ? b.dx(k, i, w) : 0, hasB ? b.dy(k, i, h) : 0, t)) {
                    p.remainder(a.resolve(w, h)[k], b.resolve(w, h)[k], i, t);
                    break;
                }
            }
        }
    }

    /** 位置 {@code k} のプロパティの関数の数（並びの合わない途中の値では呼ばない）。 */
    private int count(int k) {
        return base != null ? base[k].length / TransformMix.STRIDE : TransformMix.count(list(k));
    }

    /** {@link #functionAt} が返す列の中の {@code i} 番目の関数の位置（解いた値は列の中の位置、宣言のままの値は作業域の先頭）。 */
    private int offset(int i) {
        return base != null ? i * TransformMix.STRIDE : 0;
    }

    /**
     * 位置 {@code k} のプロパティの {@code i} 番目の関数を読む列: 解いた値ならその列（位置は {@link #offset}。平行移動の {@code %} の分は
     * {@link #dx}・{@link #dy}）、宣言のままの値なら作業域 {@code scratch} の位置 0 に解いて書いた列。
     */
    private double[] functionAt(int k, int i, float w, float h, double[] scratch) {
        if (base != null) return base[k];
        TransformMix.resolveFunction(list(k), i, w, h, rootW, rootH, fontSize, rootFontSize, scratch, 0);
        return scratch;
    }

    /** 解いた値の平行移動の関数 {@code (k, i)} に足す箱の幅の分（宣言のままの値は解いた列が含むので 0）。 */
    private double dx(int k, int i, float w) {
        return base != null ? slope(slopeX, k, i) * w : 0;
    }

    private double dy(int k, int i, float h) {
        return base != null ? slope(slopeY, k, i) * h : 0;
    }

    /** 位置 {@code k}（{@link #TRANSLATE}〜{@link #TRANSFORM}）のプロパティの宣言のままの列。 */
    private TransformList list(int k) {
        return switch (k) {
            case TRANSLATE -> translate;
            case ROTATE -> rotate;
            case SCALE -> scale;
            default -> transform;
        };
    }

    /** 4 つの解いた列を合成の順に掛けた行列。 */
    public static Transforms.Affine compose(double[][] lists) {
        Transforms.Affine m = Transforms.Affine.IDENTITY;
        for (double[] l : lists) if (l.length > 0) m = m.then(TransformMix.affine(l));
        return m;
    }

    /**
     * 同じ値か（補間しても動かない）。同じ書き方の列なら、文脈の違い（字の大きさ・ビューポート）は箱の大きさに依らない項にだけ効くので、
     * 大きさ 0 の箱で解いた数を比べれば足りる。解いた値は列と傾きが同じとき、並びの合わない途中の値は同じ実体のときだけ同じ。
     */
    public boolean sameAs(TransformValue o) {
        if (this == o) return true;
        if (o == null || from != null || o.from != null || this == NONE || o == NONE) return false;
        if ((base != null) != (o.base != null)) return false;
        if (base != null) {
            return java.util.Arrays.deepEquals(base, o.base) && java.util.Arrays.deepEquals(slopes(true), o.slopes(true))
                    && java.util.Arrays.deepEquals(slopes(false), o.slopes(false));
        }
        if (!java.util.Objects.equals(translate, o.translate) || !java.util.Objects.equals(rotate, o.rotate)
                || !java.util.Objects.equals(scale, o.scale) || !java.util.Objects.equals(transform, o.transform)) return false;
        return java.util.Arrays.deepEquals(base(), o.base());
    }

    /** 拡大率の絶対値の大きい方（大きさ 0 の箱で解いた行列の列の長さ。層を画素にする倍率の見積もり）。 */
    public float maxScale() {
        return applyTo(new PoseScratch(), 0f, 0f).maxScale();
    }
}
