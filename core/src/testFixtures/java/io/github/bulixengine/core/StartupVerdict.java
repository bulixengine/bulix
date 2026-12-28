package io.github.bulixengine.core;

import java.util.List;

/**
 * {@code :core:startupGate} の合否。基準の版と今の版を 1 組ずつ起動して得た時間の比（今 ÷ 基準）の並びから決める。
 *
 * <p>1 組の比は、同じ版どうしでも ±10〜30% 揺れる。{@value #STEP} 組ごとに中央値を見て、上限以下ならそこで合格にし、超えていれば
 * {@value #MAX_ROUNDS} 組まで足す。最後まで超えていても、遅くなったと言い切れる（比の中央値の {@link #lowerBound 99.5% の下限}が 1 を超える）
 * ときだけ不合格にする。言い切れなければ {@link State#UNSURE} で、機械を空けて測り直す。</p>
 */
public final class StartupVerdict {
    /** 判定する間隔と、最大の組の数。毎組見ると、遅い版がたまたま上限を下回った所で合格になりやすい。 */
    public static final int STEP = 8, MAX_ROUNDS = 24;

    public enum State { MORE, PASS, FAIL, UNSURE }

    private StartupVerdict() {}

    /** ここまでの比 {@code ratios} の判定。まだ決められなければ {@link State#MORE}。 */
    public static State judge(List<Double> ratios, double limit) {
        int n = ratios.size();
        if (n == 0 || n % STEP != 0) return State.MORE;
        if (median(ratios) <= limit) return State.PASS;
        if (n < MAX_ROUNDS) return State.MORE;
        return lowerBound(ratios) > 1 ? State.FAIL : State.UNSURE;
    }

    public static double median(List<Double> values) {
        List<Double> s = values.stream().sorted().toList();
        int n = s.size();
        return n % 2 == 1 ? s.get(n / 2) : (s.get(n / 2 - 1) + s.get(n / 2)) / 2;
    }

    /** 母集団の中央値が 99.5% の確かさでこれ以上と言える値（順序統計量。分布の形を仮定しない）。組が足りなければ 0。 */
    public static double lowerBound(List<Double> values) {
        int n = values.size(), below = 0;
        double p = Math.pow(0.5, n), cumulative = p; // 中央値より下の値が below 個以下になる確率
        while (cumulative <= 0.005) {
            below++;
            p = p * (n - below + 1) / below;
            cumulative += p;
        }
        return below == 0 ? 0 : values.stream().sorted().toList().get(below - 1);
    }
}
