package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.css.TransformList;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 変形の補間（CSS Transforms 1 §9〜§11。M9-4 ⑤）: 同じ原始の関数の組は関数ごとに、合わなくなった位置から後ろは分解した行列で補間する。
 * 期待値は Chrome の {@code getComputedStyle} の行列と同じ式で求めた値。
 */
class TransformMixTest {
    private static final Transforms.Context CTX = new Transforms.Context(200f, 100f, 800f, 600f, 20f, 16f);
    private static final double EPS = 1e-6;

    private static double[] r(String transform) {
        return TransformMix.resolve(TransformList.parse(transform), CTX);
    }

    private static Transforms.Affine mix(String a, String b, double t) {
        return TransformMix.affine(TransformMix.mix(r(a), r(b), t));
    }

    private static void assertAffine(Transforms.Affine m, double a, double b, double c, double d, double e, double f) {
        assertEquals(a, m.a(), 1e-6, "a");
        assertEquals(b, m.b(), 1e-6, "b");
        assertEquals(c, m.c(), 1e-6, "c");
        assertEquals(d, m.d(), 1e-6, "d");
        assertEquals(e, m.e(), 1e-6, "e");
        assertEquals(f, m.f(), 1e-6, "f");
    }

    /** 回転と平行移動の列は関数ごとに補間する: 一周の半分では反対側（以前は 6 つの数へ潰して始点のまま）。 */
    @Test
    void rotateThenTranslateInterpolatesPerFunction() {
        Transforms.Affine m = mix("rotate(0deg) translateX(100px)", "rotate(360deg) translateX(100px)", 0.5);
        assertAffine(m, -1, 0, 0, -1, -100, 0);
        assertEquals(Math.PI, m.spin(), EPS, "書いた角度の周回を持つ（toTrs が 180° を選ぶ）");
        Transforms.Affine q = mix("rotate(0deg) translateX(100px)", "rotate(360deg) translateX(100px)", 0.25);
        assertEquals(0, q.e(), 1e-9);
        assertEquals(100, q.f(), 1e-9);
    }

    /** {@code translateX} と {@code translate}・{@code scaleY} と {@code scale} は同じ原始の関数。単位の違う長さは px に解いてから補間する。 */
    @Test
    void derivedFunctionsShareAPrimitiveAndUnitsResolveFirst() {
        // 10vw = 80px、50% = 箱の幅 200 の半分 = 100px、2em = 40px
        assertAffine(mix("translateX(10vw)", "translate(50%, 2em)", 0.5), 1, 0, 0, 1, 90, 20);
        assertAffine(mix("scaleY(3)", "scale(2)", 0.5), 1.5, 0, 0, 2.5, 0, 0);
    }

    /** 短い方の列は、長い方の関数の恒等で伸ばす。{@code none} は空の列。 */
    @Test
    void shorterListIsPaddedWithIdentityFunctions() {
        assertAffine(mix("none", "translateX(100px) scale(3)", 0.5), 2, 0, 0, 2, 50, 0);
        assertAffine(mix("translateX(100px)", "translateX(0px) rotate(90deg)", 0.5), Math.cos(Math.PI / 4), Math.sin(Math.PI / 4),
                -Math.sin(Math.PI / 4), Math.cos(Math.PI / 4), 50, 0);
    }

    /** 関数が合わない位置から後ろは行列を分解して補間する（§11）。前の合う組は関数ごとのまま。 */
    @Test
    void mismatchFallsBackToMatrixDecompositionForTheRest() {
        // translateX(100px) と rotate(90deg): 平行移動は半分、角度は半分
        Transforms.Affine m = mix("translateX(100px)", "rotate(90deg)", 0.5);
        double c = Math.cos(Math.PI / 4), s = Math.sin(Math.PI / 4);
        assertAffine(m, c, s, -s, c, 50, 0);
        // 先頭の組（scale）は関数ごと、後ろ（translate と skew）は行列
        Transforms.Affine p = mix("scale(2) translateX(10px)", "scale(4) skewX(0deg)", 0.5);
        assertAffine(p, 3, 0, 0, 3, 15, 0);
    }

    /** 行列の補間は近い向きへ回り、2 軸の反転は回転に直す。 */
    @Test
    void matrixInterpolationTakesTheShortWayAround() {
        // matrix(-1,0,0,-1,0,0) は 180°、目標の 90° から近い向きで 135°
        Transforms.Affine m = mix("matrix(-1, 0, 0, -1, 0, 0)", "matrix(0, 1, -1, 0, 0, 0)", 0.5);
        assertEquals(Math.toRadians(135), Math.atan2(m.b(), m.a()), 1e-6);
        assertEquals(1, Math.hypot(m.a(), m.b()), 1e-6);
    }

    /** 分解と組み直しは同じ行列に戻る（せん断・反転を含む）。 */
    @Test
    void decomposeRoundTrips() {
        Transforms.Affine[] ms = {
                new Transforms.Affine(2, 0.5, -0.3, 1.5, 7, -3),
                new Transforms.Affine(-1, 0, 0, 1, 4, 5),
                new Transforms.Affine(0.2, -1.1, 0.9, 0.4, 0, 0)
        };
        for (Transforms.Affine m : ms) {
            Transforms.Affine back = TransformMix.recompose(TransformMix.decompose(m));
            assertAffine(back, m.a(), m.b(), m.c(), m.d(), m.e(), m.f());
        }
        assertNull(TransformMix.decompose(new Transforms.Affine(0, 0, 0, 1, 0, 0)), "潰れた行列は分解しない");
    }

    /** 端の値（0 と 1）はそれぞれの列そのもの。緩急の行き過ぎ（1 を越える）は外へ伸ばす。 */
    @Test
    void endpointsAndOvershoot() {
        assertAffine(mix("translateX(0px)", "translateX(100px)", 0), 1, 0, 0, 1, 0, 0);
        assertAffine(mix("translateX(0px)", "translateX(100px)", 1), 1, 0, 0, 1, 100, 0);
        assertAffine(mix("translateX(0px)", "translateX(100px)", 1.2), 1, 0, 0, 1, 120, 0);
    }

    /** 4 つのプロパティはプロパティごとに補間してから合成の順に掛ける。途中の値を端にしても箱の大きさで解く。 */
    @Test
    void transformValueMixesPerPropertyAndKeepsPercentagesUntilSampled() {
        TransformValue a = TransformValue.of(TransformList.translate("0px"), null, null, TransformList.parse("rotate(0deg)"), 16f, 16f, 800f, 600f);
        TransformValue b = TransformValue.of(TransformList.translate("50%"), null, null, TransformList.parse("rotate(180deg)"), 16f, 16f, 800f, 600f);
        Transforms.Affine m = TransformValue.mix(a, b, 0.5, 200f, 100f);
        // translate(50px) · rotate(90deg)
        assertAffine(m, 0, 1, -1, 0, 50, 0);
        TransformValue mid = TransformValue.between(a, b, 0.5);
        assertAffine(mid.matrix(400f, 100f), 0, 1, -1, 0, 100, 0);
        assertTrue(a.sameAs(TransformValue.of(TransformList.translate("0px"), null, null, TransformList.parse("rotate(0deg)"), 32f, 16f, 1f, 1f)),
                "px だけの列は文脈が違っても同じ値");
        assertFalse(TransformValue.of(null, null, null, TransformList.parse("translateX(1em)"), 16f, 16f, 0f, 0f)
                .sameAs(TransformValue.of(null, null, null, TransformList.parse("translateX(1em)"), 32f, 16f, 0f, 0f)), "em は字の大きさで違う");
    }

    private static TransformValue v(String translate, String transform, float fontSize) {
        return TransformValue.of(translate != null ? TransformList.translate(translate) : null, null, null,
                transform != null ? TransformList.parse(transform) : null, fontSize, 16f, 800f, 600f);
    }

    private static void assertSameTrs(Transforms.Affine expected, PoseScratch got, String what) {
        float[] e = Transforms.toTrs(expected), g = got.trs();
        for (int i = 0; i < 6; i++) assertEquals(e[i], g[i], 1e-3, what + " の " + i + " 番目");
    }

    /**
     * 描くフレームの読み手の確保しない経路（{@link PoseScratch}・{@link TransformValue#mixInto}・{@link TransformValue#applyTo}）は、値を作る
     * 経路（{@link TransformValue#mix}・{@link TransformValue#matrix}）と同じ姿勢を出す: 関数の並びが合う・合わない・{@code %}・{@code em}・
     * 遷移を途中で替えた値（関数ごとに解いた値と、並びの合わない途中の値）・{@code matrix()}・{@code rotate3d}。
     */
    @Test
    void theScratchPathMatchesTheAllocatingPath() {
        TransformValue[] values = {
                TransformValue.NONE,
                v("10px 50%", "rotate(30deg) scale(1.5)", 16f),
                v("-25%", "rotate(200deg) scale(0.5, 2)", 20f),
                v(null, "translateX(2em) skew(10deg, 5deg)", 20f),
                v(null, "scale(2) translateX(40px)", 16f),
                v(null, "matrix(1, 0.2, 0.3, 1, 5, 6) rotate3d(1, 1, 0, 40deg)", 16f),
                v(null, "rotate3d(1, 1, 0, 80deg)", 16f),
                TransformValue.pose(5f, 6f, 1.2f, 0.8f, 30f, 10f),
        };
        PoseScratch p = new PoseScratch();
        float w = 200f, h = 120f;
        for (TransformValue a : values) {
            assertSameTrs(a.matrix(w, h), a.applyTo(p.reset(), w, h), "値");
            for (TransformValue b : values) {
                for (double t : new double[]{0, 0.3, 0.5, 1, 1.25}) {
                    TransformValue.mixInto(a, b, t, w, h, p.reset());
                    assertSameTrs(TransformValue.mix(a, b, t, w, h), p, "補間 " + t);
                    TransformValue mid = TransformValue.between(a, b, t);
                    assertSameTrs(mid.matrix(w, h), mid.applyTo(p.reset(), w, h), "途中の値 " + t);
                    if (t > 0 && t < 1) {
                        // 途中の値を作ってから箱の大きさが変わっても、%は引くときの大きさで解く（作るときに数へ潰さない）
                        assertSameTrs(TransformValue.mix(a, b, t, 2 * w, h), mid.applyTo(p.reset(), 2 * w, h), "大きさの変わった途中の値");
                        TransformValue.mixInto(mid, values[1], 0.4, w, h, p.reset());
                        assertSameTrs(TransformValue.mix(mid, values[1], 0.4, w, h), p, "途中の値からの補間");
                    }
                }
            }
        }
        double[] x = r("rotate(0deg) translateX(100px)"), y = r("rotate(360deg) translateX(100px) scale(2)");
        for (double t : new double[]{0, 0.25, 0.5, 0.9}) {
            assertSameTrs(TransformMix.affine(TransformMix.mix(x, y, t)), p.reset().thenMix(x, y, t), "解いた列の補間 " + t);
        }
    }
}
