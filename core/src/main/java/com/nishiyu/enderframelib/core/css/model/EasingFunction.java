package com.nishiyu.enderframelib.core.css.model;


import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CSS のイージング関数（{@code transition-timing-function} / {@code animation-timing-function}）の評価器。
 *
 * <p>{@code cubic-bezier(x1, y1, x2, y2)} の任意制御点と標準プリセット
 * （{@code ease}, {@code linear}, {@code ease-in}, {@code ease-out}, {@code ease-in-out}）をサポートし、
 * CSS 仕様に従い既定値を {@code ease}（{@code cubic-bezier(0.25, 0.1, 0.25, 1.0)}）とする。
 */
public final class EasingFunction {

    private static final Pattern CUBIC_BEZIER_PATTERN = Pattern.compile(
            "cubic-bezier\\(\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*,\\s*(-?[0-9.]+)\\s*\\)",
            Pattern.CASE_INSENSITIVE
    );

    /** CSS 既定のイージング関数名。 */
    public static final String DEFAULT_EASING = "ease";

    private EasingFunction() {}

    /**
     * 進行度 {@code t}（0.0〜1.0）に対してイージング関数を適用した出力値を返す。
     */
    public static float apply(float t, String easingSpec) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        return applyPoints(t, controlPoints(easingSpec));
    }

    /** {@link #controlPoints} で 1 度だけ読んだ制御点 {@code cp}（null は {@code linear}）で、進行度 {@code t} に緩急を掛ける。 */
    public static float applyPoints(float t, float[] cp) {
        if (t <= 0.0f) return 0.0f;
        if (t >= 1.0f) return 1.0f;
        return cp == null ? t : cubicBezier(t, cp[0], cp[1], cp[2], cp[3]);
    }

    private static final float[] EASE = {0.25f, 0.1f, 0.25f, 1.0f}, EASE_IN = {0.42f, 0.0f, 1.0f, 1.0f}, EASE_OUT = {0.0f, 0.0f, 0.58f, 1.0f},
            EASE_IN_OUT = {0.42f, 0.0f, 0.58f, 1.0f};

    /**
     * 緩急の指定の 3 次ベジェの制御点 {@code {x1, y1, x2, y2}}（{@code linear} は null。キーワードは共有の配列で、書き換えない。読めない指定は
     * {@code ease}）。1 フレームに同じ指定で何度も緩急を掛ける読み手（変形のキーフレームのプロパティごとの区間）は、これで 1 度だけ読む。
     */
    public static float[] controlPoints(String easingSpec) {
        String spec = (easingSpec == null || easingSpec.isBlank())
                ? DEFAULT_EASING
                : easingSpec.trim().toLowerCase(Locale.ROOT);
        return switch (spec) {
            case "linear" -> null;
            case "ease" -> EASE;
            case "ease-in" -> EASE_IN;
            case "ease-out" -> EASE_OUT;
            case "ease-in-out" -> EASE_IN_OUT;
            default -> {
                Matcher m = CUBIC_BEZIER_PATTERN.matcher(spec);
                if (m.find()) {
                    try {
                        yield new float[]{Float.parseFloat(m.group(1)), Float.parseFloat(m.group(2)), Float.parseFloat(m.group(3)),
                                Float.parseFloat(m.group(4))};
                    } catch (NumberFormatException ignored) {
                    }
                }
                yield EASE;
            }
        };
    }

    /** 行き過ぎない緩急の出力の範囲（{@link #outputRange} が返す共有の値。書き換えない）。 */
    private static final float[] UNIT = {0f, 1f};

    /**
     * 緩急の出力が {@code t} ∈ [0, 1] で取りうる範囲 {@code {lo ≤ 0, hi ≥ 1}}（{@code cubic-bezier} の y が 0〜1 を出る行き過ぎ。M3g-5）。
     * 制御点の y が 0〜1 にあれば曲線は凸包の中にあるので {@code {0, 1}}（共有の配列。書き換えない）。出る曲線は y(u) の導関数の根で
     * 極値を求め、1% の余裕を足す。毎フレーム呼んでよい（行き過ぎない緩急は確保しない）。
     */
    public static float[] outputRange(String easingSpec) {
        if (easingSpec == null || !containsIgnoreCase(easingSpec, "cubic-bezier(")) return UNIT; // キーワードと既定は 0〜1 を出ない
        Matcher m = CUBIC_BEZIER_PATTERN.matcher(easingSpec);
        if (!m.find()) return UNIT; // apply は ease にする
        float x1, y1, x2, y2;
        try {
            x1 = Float.parseFloat(m.group(1));
            y1 = Float.parseFloat(m.group(2));
            x2 = Float.parseFloat(m.group(3));
            y2 = Float.parseFloat(m.group(4));
        } catch (NumberFormatException e) {
            return UNIT;
        }
        if (y1 >= 0f && y1 <= 1f && y2 >= 0f && y2 <= 1f) return UNIT;
        float lo = 0f, hi = 1f;
        if (x1 < 0f || x1 > 1f || x2 < 0f || x2 > 1f) {
            // x が単調でない（仕様の外）: apply と同じ解き方で引く
            for (int i = 1; i < 64; i++) {
                float y = cubicBezier(i / 64f, x1, y1, x2, y2);
                if (Float.isFinite(y)) {
                    lo = Math.min(lo, y);
                    hi = Math.max(hi, y);
                }
            }
        } else {
            // y(u) = ((ay·u + by)·u + cy)·u の極値: y'(u) = 3ay·u² + 2by·u + cy = 0 の (0, 1) の根
            float cy = 3f * y1, by = 3f * (y2 - y1) - cy, ay = 1f - cy - by;
            double a = 3.0 * ay, b = 2.0 * by, c = cy;
            double r1 = Double.NaN, r2 = Double.NaN;
            if (Math.abs(a) < 1e-9) {
                if (Math.abs(b) > 1e-12) r1 = -c / b;
            } else {
                double disc = b * b - 4 * a * c;
                if (disc >= 0) {
                    double sq = Math.sqrt(disc);
                    r1 = (-b - sq) / (2 * a);
                    r2 = (-b + sq) / (2 * a);
                }
            }
            for (double r : new double[]{r1, r2}) {
                if (!(r > 0 && r < 1)) continue;
                float y = sampleCurve(ay, by, cy, (float) r);
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
        }
        float pad = 0.01f * (hi - lo);
        return new float[]{lo < 0f ? lo - pad : 0f, hi > 1f ? hi + pad : 1f};
    }

    /**
     * 宣言文字列からイージング指定（{@code cubic-bezier(...)} またはキーワード）を抽出する。
     * 見つからなければ {@link #DEFAULT_EASING} を返す。
     */
    public static String extractFromShorthand(String shorthand) {
        if (shorthand == null || shorthand.isBlank()) return DEFAULT_EASING;
        if (containsIgnoreCase(shorthand, "cubic-bezier(")) {
            Matcher m = CUBIC_BEZIER_PATTERN.matcher(shorthand);
            if (m.find()) {
                return m.group(0).replaceAll("\\s+", "");
            }
        }
        if (containsIgnoreCase(shorthand, "ease-in-out")) return "ease-in-out";
        if (containsIgnoreCase(shorthand, "ease-out")) return "ease-out";
        if (containsIgnoreCase(shorthand, "ease-in")) return "ease-in";
        if (containsIgnoreCase(shorthand, "linear")) return "linear";
        if (containsIgnoreCase(shorthand, "ease")) return "ease";
        return DEFAULT_EASING;
    }

    private static boolean containsIgnoreCase(String s, String needle) {
        int n = needle.length(), lim = s.length() - n;
        for (int i = 0; i <= lim; i++) {
            if (s.regionMatches(true, i, needle, 0, n)) return true;
        }
        return false;
    }

    /**
     * 3 次ベジェ曲線 P0=(0,0), P1=(x1,y1), P2=(x2,y2), P3=(1,1) について、
     * X(u) = x となるパラメータ u を Newton-Raphson 法＋二分法で解き、Y(u) を返す。
     */
    public static float cubicBezier(float x, float x1, float y1, float x2, float y2) {
        if (x <= 0.0f) return 0.0f;
        if (x >= 1.0f) return 1.0f;
        if (x1 == y1 && x2 == y2) return x;

        float cx = 3.0f * x1;
        float bx = 3.0f * (x2 - x1) - cx;
        float ax = 1.0f - cx - bx;

        float cy = 3.0f * y1;
        float by = 3.0f * (y2 - y1) - cy;
        float ay = 1.0f - cy - by;

        // 1. Newton-Raphson 法で u を高速に求める
        float u = x;
        for (int i = 0; i < 8; i++) {
            float xEst = sampleCurve(ax, bx, cx, u) - x;
            if (Math.abs(xEst) < 1e-6f) {
                return sampleCurve(ay, by, cy, u);
            }
            float d = sampleCurveDerivative(ax, bx, cx, u);
            if (Math.abs(d) < 1e-6f) break;
            u -= xEst / d;
        }

        // 2. 導関数が 0 に近い領域では二分法にフォールバックして確実に収束させる
        float u0 = 0.0f;
        float u1 = 1.0f;
        u = Math.clamp(u, 0.0f, 1.0f);
        for (int i = 0; i < 12; i++) {
            float xEst = sampleCurve(ax, bx, cx, u);
            if (Math.abs(xEst - x) < 1e-6f) break;
            if (x > xEst) {
                u0 = u;
            } else {
                u1 = u;
            }
            u = (u0 + u1) * 0.5f;
        }

        return sampleCurve(ay, by, cy, u);
    }

    private static float sampleCurve(float a, float b, float c, float u) {
        return ((a * u + b) * u + c) * u;
    }

    private static float sampleCurveDerivative(float a, float b, float c, float u) {
        return (3.0f * a * u + 2.0f * b) * u + c;
    }
}
