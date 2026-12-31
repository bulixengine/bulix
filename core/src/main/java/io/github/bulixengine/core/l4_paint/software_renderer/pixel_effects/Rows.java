package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l3_layout.LayoutTaskPool;

import java.util.function.IntConsumer;

/**
 * 行の範囲を、互いに独立な画素の塗りのために並列で処理する小さな道具。
 * 小さな面は並列にしても得にならないので、その場で順に処理する。
 *
 * <p>CPU の描画器の並列は {@link #lanes} 本まで（BX-302 ④。計画書 §1.20 決定 CO）。画素の塗りはメモリの帯域で頭打ちになり、24 コアの
 * ワーカーを全て起こすと、仕事の無いワーカーの待ちの空回りが CPU の時間の約半分になった（900×600 の合成のスパイクで 4〜6 本が実時間と
 * CPU の時間の釣り合いの最適）。上限はホストが決めたワーカー数（{@link LayoutTaskPool#setWorkerThreads}）より大きくしない。</p>
 */
public final class Rows {
    private Rows() {}

    /** 画素数がこれ未満の塗りは呼び出しスレッドだけで行う（並列化の手間のほうが大きい）。 */
    public static final long PARALLEL_MIN_PIXELS = 60_000;
    /** 1 つのまとまりの行数の下限。 */
    private static final int MIN_ROWS = 8;
    /** CPU の描画器の並列の数の上限（呼び出しスレッドを含む）。 */
    public static final int MAX_LANES = 6;

    @FunctionalInterface
    public interface Body {
        void run(int yFrom, int yTo);
    }

    /** 画素の塗りに使う並列の数（呼び出しスレッドを含む。1 なら直列）。 */
    public static int lanes() {
        return Math.min(MAX_LANES, LayoutTaskPool.workerCount());
    }

    /** {@code [y0, y1)} を行のまとまりに割り、{@code body} を呼ぶ。まとまり同士は互いに触れない前提。 */
    public static void forEach(int y0, int y1, long pixels, Body body) {
        int rows = y1 - y0;
        int lanes = lanes();
        if (rows < 2 * MIN_ROWS || lanes < 2 || pixels < PARALLEL_MIN_PIXELS) {
            body.run(y0, y1);
            return;
        }
        int chunks = Math.min(lanes * 2, rows / MIN_ROWS);
        forEachIndex(chunks, k -> body.run(y0 + (int) ((long) rows * k / chunks), y0 + (int) ((long) rows * (k + 1) / chunks)));
    }

    /** {@code [0, count)} の独立な仕事を、{@link #lanes} 本までのスレッドで分け合う。 */
    public static void forEachIndex(int count, IntConsumer task) {
        LayoutTaskPool.forEachIndex(count, lanes(), task);
    }
}
