package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import java.util.List;
import java.util.Map;

/** 費用の検査の結果の知らせ。 */
public final class CostReport {
    private CostReport() { }

    public static void passed(int scenarios) { System.out.println("COSTGATE OK (" + scenarios + " scenarios)"); }

    /** 量が減った行。{@code written} は基準値を下げたか。 */
    public static void lowered(Map<String, Map<String, Long>> lowered, boolean written) {
        if (lowered.isEmpty()) return;
        System.out.println(written ? "量が減ったので基準値を下げた（" + CostBaselineFile.PATH + "。変更と一緒にコミットする）:" : "量が基準値より少ない行（基準値は書き換えていない）:");
        lowered.forEach((key, less) -> System.out.println("  " + key + ": " + CostBaseline.format(less)));
    }

    public static void failed(List<String> failures) {
        System.out.println("COSTGATE FAILED (" + failures.size() + ")");
        for (String f : failures) System.out.println("  " + f);
        // GitHub Actions では、ログを開かなくても（認証なしの annotations API でも）読めるよう、失敗の一覧を 1 つの注記にする
        if ("true".equals(System.getenv("GITHUB_ACTIONS"))) {
            StringBuilder ann = new StringBuilder("::error title=costGate FAILED (" + failures.size() + ")::");
            for (String f : failures) ann.append(f.replace("%", "%25").replace("\r", "").replace("\n", " ")).append("%0A");
            System.out.println(ann);
        }
        System.out.println("増えた分を削る。測る場面を足した・変えたときだけ ./gradlew :core:costGate -Pcostgate.update で、外れた行の基準値を取り直す。");
    }
}
