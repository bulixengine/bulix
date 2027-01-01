package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import java.util.Locale;

/**
 * {@code -Pgate.stages}: latency の場面の 1 フレームを段に分けて出す（BX-173A の測り直し）。
 *
 * <p>段は {@link StageProfiler} が測る 4 つ（箱の木〔再スタイルを含む〕・断片のレイアウト・シーンの生成・描画器の {@code render}）と、
 * 1 フレームの平均からそれらを引いた残り（DOM の変更・無効化の伝搬・描画器の準備 {@code prepare}・ビューの後始末）。
 * 値は測ったフレームあたりの平均（段が走らなかったフレームも分母に入る）。判定には使わない。
 */
final class GateStages {

    private static final PipelineStage[] STAGES = {
            PipelineStage.BOX_TREE, PipelineStage.LAYOUT, PipelineStage.PAINT_TREE, PipelineStage.PAINT};

    static final boolean WANTED = Boolean.getBoolean("gate.stages");
    /** 測るビューに渡す計測器（BX-362C で計測器がビューごとになった。開き直す場面は新しいビューにも渡す）。 */
    static final StageProfiler PROFILER = new StageProfiler();

    private GateStages() { }

    static void start() {
        PROFILER.reset();
        PROFILER.enable(true);
    }

    static void stop() {
        PROFILER.enable(false);
    }

    /** 測ったフレームあたりの段の平均（ms）と残り。{@code meanMs} は同じフレームの 1 フレームの平均。 */
    static String line(String key, int frames, double meanMs) {
        StringBuilder sb = new StringBuilder("STAGES ").append(key);
        double staged = 0;
        java.util.List<StageProfiler.StageStats> all = PROFILER.snapshot();
        for (PipelineStage s : STAGES) {
            double total = 0;
            long count = 0;
            for (StageProfiler.StageStats st : all) {
                if (st.stage() == s) {
                    total = st.totalMs();
                    count = st.count();
                }
            }
            double perFrame = total / frames;
            staged += perFrame;
            sb.append(String.format(Locale.ROOT, " %s=%.4f(n=%d)", s.label(), perFrame, count));
        }
        sb.append(String.format(Locale.ROOT, " other=%.4f frame=%.4f", meanMs - staged, meanMs));
        return sb.toString();
    }
}
