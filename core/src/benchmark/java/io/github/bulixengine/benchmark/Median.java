package io.github.bulixengine.benchmark;

import java.util.Arrays;
import java.util.Collection;

/** 中央値（偶数個は真ん中の 2 つの平均。空なら NaN）。揺れる計測の代表に使う。 */
public final class Median {
    private Median() { }

    public static double of(double... values) {
        double[] s = values.clone();
        Arrays.sort(s);
        int n = s.length;
        if (n == 0) return Double.NaN;
        return n % 2 == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2;
    }

    public static double of(Collection<Double> values) { return of(values.stream().mapToDouble(Double::doubleValue).toArray()); }
}
