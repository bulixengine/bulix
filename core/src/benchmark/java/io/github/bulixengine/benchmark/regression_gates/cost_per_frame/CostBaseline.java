package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code :core:costGate} の基準値の表と、測った値との比べ方。1 行は {@code <文書> <シナリオ>[ <バックエンド>] | 名前=値 …}。
 *
 * <p>経路の回数は完全一致で比べる。量（{@value #ALLOC} と {@value #CLASSES}）は増えたときだけ不合格にし、減ったときは合格にして基準値も
 * 同じだけ下げる（下げないと、次に増えたときに減った分だけ見逃す）。許容の内側のずれは基準値へ写さないので、積もっても許容を超えた所で止まる。</p>
 */
public final class CostBaseline {
    /** 1 フレームのヒープ確保（バイト）の項目名。 */
    public static final String ALLOC = "allocBytes";
    /** 新しい JVM で文書を開いて最初のフレームを組むまでに読み込んだクラスの数（ラムダと、JDK が実行時に作るクラスを含む）の項目名。 */
    public static final String CLASSES = "classes";
    /** 量の項目と、小さい値の余裕（割合だけでは、数百バイトの行が 1 オブジェクトの差で落ちる）。 */
    private static final Map<String, Long> AMOUNTS = Map.of(ALLOC, 64L, CLASSES, 10L);

    private final Map<String, Map<String, Long>> rows = new LinkedHashMap<>();

    /** 測った値を基準値と比べた結果。{@code lowered} は、許容を超えて減った行ごとの、減った量の項目と新しい値。 */
    public record Verdict(List<String> failures, Map<String, Map<String, Long>> lowered) {}

    /** 基準値のファイルの中身を読む。空行と {@code #} の行は飛ばす。 */
    public static CostBaseline parse(String text) {
        CostBaseline b = new CostBaseline();
        text.lines().forEach(line -> {
            int bar = line.indexOf('|');
            if (bar >= 0 && !line.startsWith("#")) b.rows.put(line.substring(0, bar).trim(), fields(line.substring(bar + 1)));
        });
        return b;
    }

    /** {@code 名前=値} の並びを読む。 */
    public static Map<String, Long> fields(String text) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String f : text.trim().split("\\s+")) {
            int eq = f.indexOf('=');
            if (eq > 0) out.put(f.substring(0, eq), Long.parseLong(f.substring(eq + 1)));
        }
        return out;
    }

    /** {@link #fields} の逆。 */
    public static String format(Map<String, Long> fields) {
        StringBuilder sb = new StringBuilder();
        fields.forEach((k, v) -> sb.append(sb.isEmpty() ? "" : " ").append(k).append('=').append(v));
        return sb.toString();
    }

    /**
     * 測った値を判定する。
     *
     * @param tolerance 量の許容（割合）
     * @param complete  全ての行を測ったか。測ったなら、基準値にあって測っていない行も不合格にする
     */
    public Verdict judge(Map<String, Map<String, Long>> measured, double tolerance, boolean complete) {
        List<String> failures = new ArrayList<>();
        Map<String, Map<String, Long>> lowered = new LinkedHashMap<>();
        measured.forEach((key, got) -> {
            Map<String, Long> want = rows.get(key);
            if (want == null) {
                failures.add(key + ": 基準値が無い（-Pcostgate.update で足す）");
                return;
            }
            int before = failures.size();
            Map<String, Long> less = new LinkedHashMap<>();
            got.forEach((name, value) -> {
                Long base = want.get(name), least = AMOUNTS.get(name);
                if (base == null) {
                    failures.add(key + ": " + name + " の基準値が無い（-Pcostgate.update で足す）");
                } else if (least == null) {
                    if (!value.equals(base)) failures.add(key + ": " + name + " " + base + " → " + value);
                } else {
                    double slack = Math.max(base * tolerance, least);
                    if (value - base > slack) {
                        failures.add(String.format("%s: %s %d → %d（%+.1f%%、許容 +%.0f）", key, name, base, value, base == 0 ? 0.0 : 100.0 * (value - base) / base, slack));
                    } else if (base - value > slack) {
                        less.put(name, value);
                    }
                }
            });
            // 不合格の項目がある行（経路の回数が違うなど）は、別の仕事を測った値かもしれないので下げない
            if (!less.isEmpty() && failures.size() == before) lowered.put(key, less);
        });
        if (complete) for (String key : rows.keySet()) if (!measured.containsKey(key)) failures.add(key + ": 基準値にあるが測っていない");
        return new Verdict(failures, lowered);
    }

    /** 基準値を取り直すときに書く値。許容の内側の行は今の基準値のまま残す（取り直すたびに小さな増えを写すと、積もった分を見逃す）。 */
    public Map<String, Long> updated(String key, Map<String, Long> got, double tolerance) {
        Verdict v = judge(Map.of(key, got), tolerance, false);
        return v.failures().isEmpty() && v.lowered().isEmpty() ? rows.get(key) : got;
    }

    /** 基準値のファイルの中身のうち、{@code lowered} の行の項目の値だけを書き換える。ほかの行・注釈・改行の形は変えない。 */
    public static String lower(String text, Map<String, Map<String, Long>> lowered) {
        String[] lines = text.split("(?<=\n)"); // 改行は行の末尾に残す
        lowered.forEach((key, fields) -> fields.forEach((name, value) -> {
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].startsWith(key + " | ")) continue;
                lines[i] = lines[i].replaceFirst("(?<= )" + name + "=\\d+", name + "=" + value);
                return;
            }
            throw new IllegalArgumentException("基準値の行が無い: " + key);
        }));
        return String.join("", lines);
    }
}
