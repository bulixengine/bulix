package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 計画書 §4.2・§4.5 の監査の負荷を本エンジンだけで再実行する形（BX-331）。各負荷は文書・入力・測る区間・反復の数をここに固定し、観測値と、
 * 正しい挙動が決まっているものはその期待値を {@link Observation} に返す。数値はこの開発機の初期値であり、上限には使わない（上限は各段の
 * 修正で決める）。CPU 描画の定常の表は {@link BenchScenarios} の CPU の行を {@code CompareRunMain core} で測る（JVM を
 * {@code -XX:ActiveProcessorCount=2 -Xmx512m} で絞る）。
 *
 * <p>時間はベンチの道具なので {@code System.nanoTime} で測る。ビューの時刻は 1 フレーム 16 ms で進める。
 */
public final class AuditLoads {
    private AuditLoads() { }

    /**
     * 1 つの負荷の 1 条件の観測。{@code expected} は正しい挙動が決まっている値（無ければ空）、{@code defect} は観測が期待と違うときに
     * 直す段（計画書の段の番号）。
     */
    public record Observation(String load, String condition, Map<String, Double> values, Map<String, Double> expected, String defect) {
        /** 期待値のある値がすべて期待どおりか。 */
        public boolean asExpected() {
            for (Map.Entry<String, Double> e : expected.entrySet()) {
                Double v = values.get(e.getKey());
                if (v == null || Math.abs(v - e.getValue()) > 0.5) return false;
            }
            return true;
        }
    }

    /** 負荷の大きさ（試験は小さく、計測は計画書の大きさで回す）。 */
    public record Scale(int[] oofSiblings, int[] gridChildren, int gridWarmup, int gridFrames, int hasElements, int hasWarmup, int hasFrames,
                        int damageFrames, int idleQueries) {
        /** 計画書 §4.2・§4.5 の大きさ。 */
        public static final Scale AUDIT = new Scale(new int[]{500, 1000, 2000, 4000}, new int[]{500, 1000, 2000}, 40, 35, 2000, 40, 35, 160, 100);
        /** 試験で回す大きさ（形と期待値だけを見る）。 */
        public static final Scale SMOKE = new Scale(new int[]{50}, new int[]{60}, 2, 3, 100, 2, 3, 6, 100);
    }

    /** 全部の負荷を回す。 */
    public static List<Observation> runAll(Scale scale) {
        List<Observation> out = new ArrayList<>();
        oofSiblings(scale.oofSiblings()[0], "1"); // 捨てる 1 回（クラスの初期化・最初の書体の表などの JVM の初回の確保を測る値に入れない）
        for (int n : scale.oofSiblings()) for (String op : List.of("1", ".5")) out.add(oofSiblings(n, op));
        for (int n : scale.gridChildren()) for (boolean dense : new boolean[]{false, true}) out.add(gridFlow(n, dense, scale.gridWarmup(), scale.gridFrames()));
        out.add(gridAutoFitEmptyTrack());
        for (String sel : List.of("i.active", "i:has(+ .active)", "i:has(~ .active)")) out.add(siblingHas(sel, scale.hasElements(), scale.hasWarmup(), scale.hasFrames()));
        for (boolean willChange : new boolean[]{true, false}) out.add(gpuWorkLayers(willChange));
        for (String where : List.of("none", "topleft", "offscreen")) out.add(cpuDamage(where, scale.damageFrames()));
        for (boolean worker : new boolean[]{false, true}) out.add(idleNeedsFrame(worker, scale.idleQueries()));
        return out;
    }

    // ---- §4.2 大量の OOF の確保量（BX-313B） ----

    /**
     * 共通の {@code position:relative} の下に兄弟 {@code n} 個（各兄弟が不透明度 {@code opacity}）、各兄弟に同じ位置の 2×2 の青い absolute。
     * ホストの生成から初回描画までの呼び出しスレッドの確保量（§4.2。不透明度 .5 の兄弟の数に対する二次の確保は BX-313B が直す）。
     */
    public static Observation oofSiblings(int n, String opacity) {
        StringBuilder html = new StringBuilder("<html><body style='margin:0'><div style='position:relative'>");
        for (int i = 0; i < n; i++) html.append("<div style='opacity:").append(opacity).append("'><div style='position:absolute;width:2px;height:2px;background:blue'></div></div>");
        html.append("</div></body></html>");
        long before = allocated();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 300);
             StandaloneHost h = new StandaloneHost(html.toString(), 400, 300, FontResolver.FALLBACK)) {
            h.frame(1000, be, true);
        }
        return obs("oof-siblings", "n=" + n + " opacity=" + opacity, Map.of("allocToFirstFrameMB", (allocated() - before) / 1e6), Map.of(), "");
    }

    // ---- §4.5 Grid と CSS ----

    /** 10 列の {@code repeat(10,1fr)}・行高 8px の grid に子 {@code n} 個（7 個ごとに 3 列に跨ぐ）。親の幅を 380 / 390px で交互に変え、レイアウトの p50 とフレームの確保量。 */
    public static Observation gridFlow(int n, boolean dense, int warmup, int frames) {
        StringBuilder html = new StringBuilder("<html><body style='margin:0'><div id=g style='display:grid;grid-template-columns:repeat(10,1fr);"
                + "grid-auto-rows:8px;grid-auto-flow:").append(dense ? "row dense" : "row").append(";width:380px'>");
        for (int i = 0; i < n; i++) html.append(i % 7 == 3 ? "<div style='grid-column:span 3;background:#9cf'></div>" : "<div style='background:#fc9'></div>");
        html.append("</div></body></html>");
        double[] layout = new double[frames];
        long alloc = 0;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 300);
             StandaloneHost h = new StandaloneHost(html.toString(), 400, 300, FontResolver.FALLBACK)) {
            StageProfiler profiler = h.ui().profiler();
            profiler.enable(true);
            long t = 1000;
            h.frame(t, be, true);
            Element g = h.document().getElementById("g");
            for (int k = -warmup; k < frames; k++) {
                g.setAttribute("style", g.getAttribute("style").replaceAll("width:3[89]0px", (k & 1) == 0 ? "width:390px" : "width:380px"));
                long l0 = profiler.totalNanos(PipelineStage.LAYOUT), a0 = allocated();
                h.frame(t += 16, be, false);
                if (k >= 0) {
                    layout[k] = (profiler.totalNanos(PipelineStage.LAYOUT) - l0) / 1e6;
                    alloc += allocated() - a0;
                }
            }
        }
        Map<String, Double> v = new LinkedHashMap<>();
        v.put("layoutP50ms", p50(layout));
        v.put("allocPerFrameMB", alloc / 1e6 / frames);
        return obs("grid-flow", "n=" + n + " " + (dense ? "row dense" : "row"), v, Map.of(), "");
    }

    /**
     * 全列が空の auto-fit は全部の列と隣の gap が潰れる（css-grid §7.2.3.2。絶対配置の子は列を使用中にしない）: 300px 幅の
     * {@code repeat(auto-fit,100px)} で {@code position:absolute;grid-column:2/3;left:0} の子の左端は 0px（Chrome も 0px。計画書 BX-333 の完了条件）。
     */
    public static Observation gridAutoFitEmptyTrack() {
        String html = "<html><body style='margin:0'><div style='position:relative;display:grid;grid-template-columns:repeat(auto-fit,100px);width:300px;height:50px'>"
                + "<div id=c style='position:absolute;grid-column:2/3;left:0;top:0;width:20px;height:20px;background:blue'></div></div></body></html>";
        double left;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 300);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            h.frame(1000, be, true);
            left = h.document().getElementById("c").getBoundingClientRect().getLeft();
        }
        return obs("grid-autofit-empty", "absolute grid-column:2/3", Map.of("childLeftPx", left), Map.of("childLeftPx", 0.0), "BX-333");
    }

    /** 中身の無い {@code n} 個の {@code <i>} の末尾の {@code active} を切り替え、属性の変更から {@code flushInvalidation()} の完了まで（シーンの更新を含む）。 */
    public static Observation siblingHas(String selector, int n, int warmup, int frames) {
        String html = "<html><head><style>" + selector + "{color:red}</style></head><body>" + "<i></i>".repeat(n) + "</body></html>";
        double[] ms = new double[frames];
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 300);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            long t = 1000;
            h.frame(t, be, true);
            var all = h.document().getElementsByTagName("i");
            Element last = (Element) all.item(all.getLength() - 1);
            for (int k = -warmup; k < frames; k++) {
                long t0 = System.nanoTime();
                if ((k & 1) == 0) last.setAttribute("class", "active");
                else last.removeAttribute("class");
                h.ui().flushInvalidation();
                if (k >= 0) ms[k] = (System.nanoTime() - t0) / 1e6;
                h.frame(t += 16, be, false);
            }
        }
        return obs("sibling-has", selector + " n=" + n, Map.of("flushP50ms", p50(ms)), Map.of(), "");
    }

    // ---- §4.5 GPU 作業層・背景効果・起床 ----

    /**
     * 高さ 110px の {@code filter:blur(3px)}（{@code will-change:transform} の有無）の要素の幅を 120〜151px へ 1 フレームずつ広げ、その後
     * 固定する。作業用の層の数を 1・8・16・24・32・40・48 フレーム目に数える（GPU の描画器の層の扱いを RHI の記録で見る。描く命令は GL と同じ）。
     * 幅が変わる間も物理寸法を刻みで切り上げた 3 枚を使い回し（BX-313H の前は {@code will-change} のとき 96 枚まで増えた）、幅が止まって
     * 描き直さなくなると空きの層を閉じて 0 枚になる（計画書 BX-313H）。
     */
    public static Observation gpuWorkLayers(boolean willChange) {
        String html = "<html><body style='margin:0;background:#fff'><div id=b style='margin:20px;height:110px;width:120px;background:#36c;"
                + "filter:blur(3px)" + (willChange ? ";will-change:transform" : "") + "'></div></body></html>";
        Map<String, Double> v = new LinkedHashMap<>();
        RecordingGpuDevice rec = new RecordingGpuDevice();
        try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 400, 300, 1f);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            Element b = h.document().getElementById("b");
            long t = 1000;
            for (int f = 1; f <= 48; f++) {
                int w = Math.min(151, 119 + f);
                b.setAttribute("style", b.getAttribute("style").replaceAll("width:\\d+px", "width:" + w + "px"));
                rec.clearLog();
                h.frame(t += 16, be, true);
                if (f == 1 || f % 8 == 0) v.put("layersAt" + f, (double) be.workLayers()[0]);
                if (f == 32) v.put("bytesAt32", (double) be.workLayers()[1]);
            }
        }
        return obs("gpu-work-layers", willChange ? "will-change:transform" : "no will-change", v, Map.of("layersAt32", 3.0, "layersAt48", 0.0), "BX-313H");
    }

    /**
     * 800×600 のグラデーションの背景で右下の 10×10 の色だけを変える。40×40 の {@code backdrop-filter:blur(5px)} を左上（{@code topleft}）
     * か画面外の y=900px（{@code offscreen}）に置く。全面を描き直した回数（変わった範囲と重ならない背景の効果は全面にしない）。
     */
    public static Observation cpuDamage(String where, int frames) {
        String fx = switch (where) {
            case "topleft" -> "<div style='position:absolute;left:0;top:0;width:40px;height:40px;backdrop-filter:blur(5px)'></div>";
            case "offscreen" -> "<div style='position:absolute;left:0;top:900px;width:40px;height:40px;backdrop-filter:blur(5px)'></div>";
            default -> "";
        };
        String html = "<html><body style='margin:0;height:600px;overflow:hidden;background:linear-gradient(45deg,#123,#9ab)'>" + fx
                + "<div id=d style='position:absolute;left:790px;top:590px;width:10px;height:10px;background:#f00'></div></body></html>";
        double[] ms = new double[frames];
        double full;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(800, 600);
             StandaloneHost h = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK)) {
            long t = 1000;
            h.frame(t, be, true);
            h.frame(t += 16, be, true);
            Element d = h.document().getElementById("d");
            long full0 = be.fullFrames();
            for (int k = 0; k < frames; k++) {
                d.setAttribute("style", d.getAttribute("style").replaceAll("background:#[0-9a-f]+", (k & 1) == 0 ? "background:#0f0" : "background:#f00"));
                long t0 = System.nanoTime();
                h.frame(t += 16, be, false);
                ms[k] = (System.nanoTime() - t0) / 1e6;
            }
            full = be.fullFrames() - full0;
        }
        Map<String, Double> v = new LinkedHashMap<>();
        v.put("fullRepaints", full);
        v.put("frames", (double) frames);
        v.put("p50ms", p50(ms));
        return obs("cpu-damage", "backdrop-filter " + where, v, Map.of("fullRepaints", 0.0), where.equals("none") ? "" : "BX-313I");
    }

    /**
     * アニメーションとタイマーの無い文書で、論理の側の仕事が終わるのを毎回待って {@code needsFrame()} を {@code queries} 回聞く。真の回数と
     * 照会で論理のスレッドに入った仕事は 0（静止した画面は起こさない。BX-338）。{@code worker} は論理のスレッドをワーカーにする。
     */
    public static Observation idleNeedsFrame(boolean worker, int queries) {
        String html = "<html><body><p>idle</p></body></html>";
        LogicLoop loop = worker ? LogicLoop.worker("audit-logic") : new LogicLoop(LogicLoop.CALLER);
        int trues = 0;
        long added = 0;
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 300);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK, loop)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) {
                h.frame(t += 16, be, i == 0);
                settle(loop);
            }
            long processed = loop.stats().processed();
            for (int i = 0; i < queries; i++) {
                if (h.needsFrame()) trues++;
                settle(loop);
            }
            added = loop.stats().processed() - processed;
        } finally {
            if (worker) loop.close(1000);
        }
        return obs("idle-needs-frame", worker ? "worker" : "caller",
                Map.of("trueAnswers", (double) trues, "addedTasks", (double) added, "queries", (double) queries),
                Map.of("trueAnswers", 0.0, "addedTasks", 0.0), "BX-338");
    }

    /** 論理の側の仕事が片付くのを待つ（ワーカーの完了。実時間で眠らず回して待つ）。 */
    private static void settle(LogicLoop loop) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (loop.busy()) {
            if (System.nanoTime() > deadline) throw new IllegalStateException("論理のスレッドが片付かない");
            Thread.onSpinWait();
        }
    }

    // ---- 表 ----

    /** 観測を Markdown の表にする（期待値のある行は期待どおりか・直す段を出す）。 */
    public static String markdown(List<Observation> obs, String env) {
        StringBuilder sb = new StringBuilder("# 監査の負荷（計画書 §4.2・§4.5。BX-331）\n\n").append(env).append("\n\n");
        sb.append("| 負荷 | 条件 | 観測 | 期待 | 判定 |\n| :-- | :-- | :-- | :-- | :-- |\n");
        for (Observation o : obs) {
            sb.append("| ").append(o.load()).append(" | ").append(o.condition()).append(" | ").append(fmt(o.values())).append(" | ")
              .append(o.expected().isEmpty() ? "—" : fmt(o.expected())).append(" | ")
              .append(o.expected().isEmpty() ? "記録" : o.asExpected() ? "期待どおり" : "欠陥（" + o.defect() + "）").append(" |\n");
        }
        return sb.toString();
    }

    private static String fmt(Map<String, Double> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Double> e : m.entrySet()) {
            if (!sb.isEmpty()) sb.append(" · ");
            double v = e.getValue();
            sb.append(e.getKey()).append('=').append(v == Math.rint(v) && Math.abs(v) < 1e9 ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.3f", v));
        }
        return sb.toString();
    }

    private static Observation obs(String load, String cond, Map<String, Double> v, Map<String, Double> expected, String defect) {
        return new Observation(load, cond, new LinkedHashMap<>(v), new LinkedHashMap<>(expected), defect);
    }

    private static double p50(double[] ms) {
        double[] c = ms.clone();
        Arrays.sort(c);
        return c.length == 0 ? Double.NaN : c[(int) Math.ceil(0.5 * c.length) - 1];
    }

    /** 呼び出しスレッドの累積の確保量（バイト）。 */
    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }
}
