package io.github.bulixengine.api.testing;

import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.DoubleFunction;
import java.util.stream.IntStream;

/**
 * 入力の時刻の掃引: 台本の中の 1 つの入力の時刻を変数にして、その値ごとに 2 つの版を比べ（{@link UiDiff}）、<b>どの時刻に入力が来ると
 * 版が違って見えるか</b>を答える。
 *
 * <p>動きの不具合には、入力が狭い窓に入ったときだけ現れるものがある（点けてすぐ消すと、取り消し忘れたタイマーが後から動かす、など）。
 * 手で押して確かめても、決まった時刻の台本 1 本で比べても、その窓を踏むとは限らない。時刻が入力なら窓は探せる: 入力の時刻ごとの
 * 比較は互いに独立で、同じ入力からは同じ結果が出るので、掃引の地図に揺れは混ざらない（同じ版どうしの掃引は必ず空になる）。</p>
 *
 * <pre>{@code
 * UiSweep sweep = UiSweep.between(before, after,
 *         offAt -> InputScript.empty().click(700, 120, 270).click(offAt, 120, 270),
 *         710, 1700, 10, Sampling.every(50, 2500));
 * sweep.assertNone(); // 違えば、違いが出る入力の時刻の範囲と、最初の例の層ごとの報告
 * }</pre>
 *
 * <p>比較は面ごとに独立なので、入力の時刻ごとに並列に流す（結果は時刻の順）。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public final class UiSweep {

    /** 入力の時刻 1 つの比較。 */
    public record Cell(double inputAtMs, UiDiff diff) {}

    /** 違いが出た入力の時刻の、連続した範囲（両端を含む）。 */
    public record Range(double fromMs, double toMs, int count) {}

    private final double fromMs;
    private final double toMs;
    private final double stepMs;
    private final List<Cell> cells;

    private UiSweep(double fromMs, double toMs, double stepMs, List<Cell> cells) {
        this.fromMs = fromMs;
        this.toMs = toMs;
        this.stepMs = stepMs;
        this.cells = cells;
    }

    /**
     * 入力の時刻を {@code fromMs} から {@code toMs} まで {@code stepMs} おきに変えて、{@code before} と {@code after} を比べる。
     *
     * @param script 掃引する入力の時刻から、その回の台本を作る（ほかの入力の時刻は固定）
     */
    public static UiSweep between(UiCase before, UiCase after, DoubleFunction<InputScript> script, double fromMs, double toMs, double stepMs, Sampling sampling) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(sampling, "sampling");
        if (!(stepMs > 0) || !(toMs >= fromMs)) throw new IllegalArgumentException("stepMs must be positive and toMs >= fromMs");
        int n = Sampling.steps(toMs - fromMs, stepMs) + 1;
        List<Cell> cells = IntStream.range(0, n).parallel().mapToObj(i -> {
            double at = fromMs + i * stepMs;
            return new Cell(at, UiDiff.between(before, after, script.apply(at), sampling));
        }).toList();
        return new UiSweep(fromMs, toMs, stepMs, cells);
    }

    /** 入力の時刻ごとの比較（時刻の順）。 */
    public List<Cell> cells() {
        return cells;
    }

    /** どの入力の時刻でも、どの層も違わなかったか。 */
    public boolean isEmpty() {
        for (Cell c : cells) if (!c.diff().isEmpty()) return false;
        return true;
    }

    /** {@code layers} のどれかが違った入力の時刻の範囲（層を渡さなければ全部の層）。 */
    public List<Range> ranges(UiDiff.Layer... layers) {
        List<Range> out = new ArrayList<>();
        double from = 0, to = 0;
        int count = 0;
        for (Cell c : cells) {
            if (differs(c.diff(), layers)) {
                if (count == 0) from = c.inputAtMs();
                to = c.inputAtMs();
                count++;
            } else if (count > 0) {
                out.add(new Range(from, to, count));
                count = 0;
            }
        }
        if (count > 0) out.add(new Range(from, to, count));
        return out;
    }

    private static boolean differs(UiDiff d, UiDiff.Layer[] layers) {
        if (layers.length == 0) return !d.isEmpty();
        for (UiDiff.Layer layer : layers) if (d.finding(layer).isPresent()) return true;
        return false;
    }

    /** 違いが出る入力の時刻の範囲と、最初の例の層ごとの報告。 */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("入力の時刻の掃引（").append(Sampling.text(fromMs)).append("〜").append(Sampling.text(toMs)).append(" ms・").append(Sampling.text(stepMs)).append(" ms おき、").append(cells.size()).append(" 通り）");
        List<Range> ranges = ranges();
        if (ranges.isEmpty()) return sb.append("\n- どの入力の時刻でも違いなし").toString();
        int differing = 0;
        sb.append("\n- 違いが出る入力の時刻:");
        for (Range r : ranges) {
            differing += r.count();
            sb.append(' ').append(Sampling.text(r.fromMs()));
            if (r.toMs() != r.fromMs()) sb.append("〜").append(Sampling.text(r.toMs()));
            sb.append(" ms（").append(r.count()).append(" 通り）");
        }
        sb.append("\n- 違いが出ない入力の時刻: ").append(cells.size() - differing).append(" 通り");
        for (Cell c : cells) {
            if (c.diff().isEmpty()) continue;
            sb.append("\n- 最初の例（入力の時刻 ").append(Sampling.text(c.inputAtMs())).append(" ms）:\n  ").append(c.diff().report().replace("\n", "\n  "));
            break;
        }
        return sb.toString();
    }

    /** どの入力の時刻でも違いが無いことを確かめる（違えば {@link #report} を持つ {@link AssertionError}）。 */
    public void assertNone() {
        if (!isEmpty()) throw new AssertionError(report());
    }

    /** 画素がどの入力の時刻でも同じことを確かめる。 */
    public void assertPixelsUnchanged() {
        if (!ranges(UiDiff.Layer.PIXELS).isEmpty()) throw new AssertionError(report());
    }

    @Override
    public String toString() {
        return report();
    }
}
