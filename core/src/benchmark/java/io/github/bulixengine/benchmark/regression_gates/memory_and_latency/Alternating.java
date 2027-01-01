package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.Median;

/** 2 つの側を交互に測った 1 フレームの時間（ms）。機械の速さの揺れは両方に同じだけ掛かるので、比べるのは中央値の比だけにする。 */
record Alternating(double[] baseMs, double[] currentMs) {
    static final int ROUNDS = 3;

    /** 1 回ぶんの計測。 */
    interface Side {
        double ms() throws Exception;
    }

    /** 先に測った側だけが得や損をしないよう、ラウンドごとに順を入れ替えて {@value #ROUNDS} 回ずつ測る。 */
    static Alternating measure(Side base, Side current) throws Exception {
        double[] b = new double[ROUNDS], c = new double[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            if (round % 2 == 0) b[round] = base.ms();
            c[round] = current.ms();
            if (round % 2 == 1) b[round] = base.ms();
        }
        return new Alternating(b, c);
    }

    double base() { return Median.of(baseMs); }

    double current() { return Median.of(currentMs); }

    double ratio() { return current() / base(); }
}
