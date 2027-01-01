package io.github.bulixengine.api.testing;

import io.github.bulixengine.api.View;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * UI の変更の前後の比較。2 つの版（{@link UiCase}）を、同じ入力の台本（{@link InputScript}）と同じ時刻の列（{@link Sampling}）で
 * 同時に流し、標本ごとに 5 つの層 — DOM の形と文字・スタイルシートの規則・計算済みスタイル・位置と大きさ・画素 — を比べて、層ごとに「何標本で違ったか」と
 * 「最初に違った時刻とその中身」を返す。面は時刻を注入する面なので、同じ入力なら何度流しても同じ結果になる（揺れない）。
 *
 * <p>規則の層は、要素の計算済みスタイルに現れない変更（{@code @keyframes} の中のキーフレーム・まだ使われていない規則）を名指しする:
 * 縮む区間だけを動かした版は {@code @keyframes reflex { 15% { … } → 40% { … } }} が時刻 0 から違い、位置と画素はアニメーションが
 * 動く標本で初めて違う。</p>
 *
 * <p>層を分けるのは、画素の差の理由を読めるようにするため: 遷移の長さだけを変えた版は、計算済みスタイルの
 * {@code transition-duration} が時刻 0 から違い、画素は遷移が動く標本で初めて違う。見た目を変えないつもりのリファクタリングは
 * {@link #assertPixelsUnchanged} で、画素が 1 つも動かないことを確かめる。</p>
 *
 * <pre>{@code
 * UiDiff d = UiDiff.between(UiCase.of(oldHtml), UiCase.of(newHtml),
 *         InputScript.empty().move(200, 140, 100), Sampling.every(50, 1000));
 * d.assertNone(); // 違えば、層ごとの最初の差を並べた AssertionError
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public final class UiDiff {

    /** 比べる層（上ほど原因に近い）。 */
    public enum Layer {
        DOM("DOM の形と文字"),
        RULES("スタイルシートの規則"),
        STYLE("計算済みスタイル"),
        GEOMETRY("位置と大きさ"),
        PIXELS("画素");

        private final String title;

        Layer(String title) {
            this.title = title;
        }

        /** 報告に出す名前。 */
        public String title() {
            return title;
        }
    }

    /**
     * 1 つの層の差。
     *
     * @param layer      層
     * @param firstAtMs  最初に違った標本の時刻
     * @param samples    違った標本の数
     * @param details    最初に違った標本での差（1 行ずつ。文書の順）
     * @param lastInput  最初に違った標本より前に渡した最後の入力（無ければ null）
     */
    public record Finding(Layer layer, double firstAtMs, int samples, List<String> details, @Nullable String lastInput) {}

    /** 報告に出す差の行数の上限（層ごと）。 */
    private static final int REPORT_LINES = 12;

    private final Sampling sampling;
    private final Map<Layer, Finding> findings;
    private final Map<Layer, List<Double>> times;

    private UiDiff(Sampling sampling, Map<Layer, Finding> findings, Map<Layer, List<Double>> times) {
        this.sampling = sampling;
        this.findings = findings;
        this.times = times;
    }

    /** {@code before} と {@code after} を同じ台本で流して比べる。 */
    public static UiDiff between(UiCase before, UiCase after, InputScript script, Sampling sampling) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(sampling, "sampling");
        Map<Layer, Finding> first = new EnumMap<>(Layer.class);
        Map<Layer, List<Double>> times = new EnumMap<>(Layer.class);
        int[] counts = new int[Layer.values().length];
        try (View a = before.open(); View b = after.open()) {
            UiReplay.drive(new View[] {a, b}, script, sampling, true,
                    (t, snaps, last, surfaces) -> mark(times, t, compare(snaps[0], snaps[1], t, first, counts, last)));
        }
        return result(sampling, first, counts, times);
    }

    /**
     * 基準のファイル（前の版。{@link UiBaseline}）と、今の版 {@code after} を比べる（コミットをまたぐ比較）。台本と標本の時刻は基準と
     * 同じでなければならない（違えば {@link IllegalArgumentException}）。基準は画素を持たないので、画素の層はハッシュで比べる。
     */
    public static UiDiff against(UiBaseline before, UiCase after, InputScript script) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        String fp = UiReplay.fingerprint(script);
        if (!fp.equals(before.script())) throw new IllegalArgumentException("台本が基準と違う: 基準 [" + before.script() + "]・今 [" + fp + "]");
        Sampling sampling = before.sampling();
        List<UiSnapshot> base = before.samples();
        Map<Layer, Finding> first = new EnumMap<>(Layer.class);
        Map<Layer, List<Double>> times = new EnumMap<>(Layer.class);
        int[] counts = new int[Layer.values().length];
        try (View b = after.open()) {
            int[] i = {0};
            UiReplay.drive(new View[] {b}, script, sampling, false,
                    (t, snaps, last, surfaces) -> mark(times, t, compare(base.get(i[0]++), snaps[0], t, first, counts, last)));
        }
        return result(sampling, first, counts, times);
    }

    /** 標本 1 つの層ごとの差から、違った層にその標本の時刻を積む。 */
    static void mark(Map<Layer, List<Double>> times, double t, Map<Layer, List<String>> at) {
        for (var e : at.entrySet()) if (!e.getValue().isEmpty()) times.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(t);
    }

    static UiDiff result(Sampling sampling, Map<Layer, Finding> first, int[] counts, Map<Layer, List<Double>> times) {
        Map<Layer, Finding> out = new EnumMap<>(Layer.class);
        for (var e : first.entrySet()) {
            Finding f = e.getValue();
            out.put(e.getKey(), new Finding(f.layer(), f.firstAtMs(), counts[e.getKey().ordinal()], f.details(), f.lastInput()));
        }
        return new UiDiff(sampling, out, times);
    }

    /** 標本 1 つの層ごとの差を数え、層ごとに最初の差を覚える。その標本の層ごとの差（違わない層は空）を返す（報告が使う）。 */
    static Map<Layer, List<String>> compare(UiSnapshot a, UiSnapshot b, double t, Map<Layer, Finding> first, int[] counts, String lastInput) {
        Map<Layer, List<String>> at = new EnumMap<>(Layer.class);
        for (Layer layer : Layer.values()) {
            List<String> d = switch (layer) {
                case DOM -> UiSnapshot.domDiff(a, b);
                case RULES -> UiRules.diff(a.rules, b.rules);
                case STYLE -> UiSnapshot.styleDiff(a, b);
                case GEOMETRY -> UiSnapshot.geometryDiff(a, b);
                case PIXELS -> UiSnapshot.pixelDiff(a, b);
            };
            at.put(layer, d);
            if (d.isEmpty()) continue;
            counts[layer.ordinal()]++;
            first.putIfAbsent(layer, new Finding(layer, t, 0, List.copyOf(d), lastInput));
        }
        return at;
    }

    /** どの層も違わなかったか。 */
    public boolean isEmpty() {
        return findings.isEmpty();
    }

    /** その層の差（違わなければ空）。 */
    public Optional<Finding> finding(Layer layer) {
        return Optional.ofNullable(findings.get(layer));
    }

    /** その層が違った標本の時刻（ms。昇順。違わなければ空）。 */
    public List<Double> differingAtMs(Layer layer) {
        List<Double> t = times.get(layer);
        return t == null ? List.of() : List.copyOf(t);
    }

    /** 標本の取り方。 */
    public Sampling sampling() {
        return sampling;
    }

    /** 層ごとの差を読める形で並べた報告。 */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append("UI の前後の比較（").append(sampling.count()).append(" 標本: 0〜").append(Sampling.text(sampling.endMs()))
                .append(" ms・").append(Sampling.text(sampling.stepMs())).append(" ms おき）");
        for (Layer layer : Layer.values()) {
            Finding f = findings.get(layer);
            sb.append("\n- ").append(layer.title()).append(": ");
            if (f == null) {
                sb.append("違いなし");
                continue;
            }
            sb.append(f.samples()).append(" 標本で違う。最初は ").append(Sampling.text(f.firstAtMs())).append(" ms");
            if (f.lastInput() != null) sb.append("（直前の入力: ").append(f.lastInput()).append("）");
            sb.append(':');
            List<String> d = f.details();
            for (int i = 0; i < Math.min(d.size(), REPORT_LINES); i++) sb.append("\n    ").append(d.get(i));
            if (d.size() > REPORT_LINES) sb.append("\n    … ほか ").append(d.size() - REPORT_LINES).append(" 件");
        }
        return sb.toString();
    }

    /** どの層にも違いが無いことを確かめる（違えば {@link #report} を持つ {@link AssertionError}）。 */
    public void assertNone() {
        if (!isEmpty()) throw new AssertionError(report());
    }

    /** 画素が全標本で同じことを確かめる（見た目を変えないリファクタリング。スタイルや DOM の差は許す）。 */
    public void assertPixelsUnchanged() {
        if (findings.containsKey(Layer.PIXELS)) throw new AssertionError(report());
    }

    /**
     * 選んだ層だけが全標本で同じことを確かめる。OS をまたぐ CI で、面に書体を渡さずに基準と比べるときは
     * {@code assertUnchanged(Layer.DOM, Layer.STYLE, Layer.GEOMETRY)}（画素は書体と OS に依る）。
     */
    public void assertUnchanged(Layer... layers) {
        for (Layer layer : layers) if (findings.containsKey(layer)) throw new AssertionError(report());
    }

    @Override
    public String toString() {
        return report();
    }

    /** 層ごとの最初の時刻だけの短い要約（ログ向け）。 */
    public List<String> summary() {
        List<String> out = new ArrayList<>();
        for (var f : findings.values()) out.add(f.layer().name() + "@" + Sampling.text(f.firstAtMs()) + "ms×" + f.samples());
        return out;
    }
}
