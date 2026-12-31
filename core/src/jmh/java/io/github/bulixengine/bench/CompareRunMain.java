package io.github.bulixengine.bench;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.model.FontFace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Chrome との交互の比較の本エンジン側の入口（計画書 BX-331。{@code run-matrix.sh pair} が呼ぶ）。
 *
 * <pre>
 * CompareRunMain export &lt;dir&gt;                       場面の定義と文書の本文を Chrome 側へ写す（scenarios.json と *.html）
 * CompareRunMain core &lt;場面&gt; &lt;反復&gt; &lt;先手 0|1&gt;    本エンジンで 1 回試行し、TRIAL で始まる 1 行の JSON を出す
 * CompareRunMain check &lt;場面&gt; [&lt;png の先&gt;]          表示の照合を 1 回走らせ、CHECK で始まる 1 行の JSON を出す（BX-353。時間は測らない）
 * CompareRunMain summary &lt;pair.jsonl&gt; [&lt;out.md&gt;]   組にして比べ、Markdown にする（TRIAL と CHECK の行を読む）
 * CompareRunMain list                               場面の名前を 1 行ずつ
 * CompareRunMain audit [&lt;out.md&gt;]                   計画書 §4.2・§4.5 の監査の負荷（本エンジンだけ。{@link AuditLoads}）を計画書の大きさで回す
 * </pre>
 * {@code core} は {@code -Dpair.warmup=N} で暖機のフレーム数を替えられる（{@link BenchScenario#warmedUp}。既定は場面の値。{@code run-matrix.sh} へは
 * {@code CORE_JVM} で渡す）。1 回の試行は新しい JVM で行う（プロセスで最初に開く回をコールドとして記録するため）。
 */
public final class CompareRunMain {
    private CompareRunMain() { }

    /** 試行の行の接頭辞（同じ出力に混じる他の行と分ける）。 */
    static final String PREFIX = "TRIAL ";
    /** 照合の行の接頭辞。 */
    static final String CHECK_PREFIX = "CHECK ";

    public static void main(String[] args) throws IOException {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads();
        // PAIR_CPU=all: GL の場面に CPU 描画の写しを足す（低性能 PC で CPU・GPU の両方を測る。BX-353）
        List<BenchScenario> catalog = BenchScenarios.catalog("all".equals(System.getenv("PAIR_CPU")));
        switch (args.length > 0 ? args[0] : "") {
            case "export" -> BenchScenarios.exportJson(Path.of(args[1]), catalog);
            case "list" -> catalog.forEach(s -> System.out.println(s.id()));
            case "core" -> runCore(warmed(BenchScenarios.byId(args[1])), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            case "check" -> runCheck(BenchScenarios.byId(args[1]), args.length > 2 ? Path.of(args[2]) : null);
            case "summary" -> {
                List<TrialRecord> records = new ArrayList<>();
                List<CheckRecord> checks = new ArrayList<>();
                for (String line : Files.readAllLines(Path.of(args[1]), StandardCharsets.UTF_8)) {
                    if (line.startsWith(CHECK_PREFIX)) checks.add(CheckRecord.parse(line.substring(CHECK_PREFIX.length())));
                    else if (line.startsWith(PREFIX)) records.add(TrialRecord.parse(line.substring(PREFIX.length())));
                    else if (line.startsWith("{")) records.add(TrialRecord.parse(line));
                }
                String md = PairSummary.markdown(PairSummary.summarize(records, checks, catalog));
                if (args.length > 2) Files.writeString(Path.of(args[2]), md, StandardCharsets.UTF_8);
                System.out.print(md);
            }
            case "audit" -> {
                TrialRecord.Env env = new TrialRecord.Env();
                BenchEnv.fill(env);
                String md = AuditLoads.markdown(AuditLoads.runAll(AuditLoads.Scale.AUDIT),
                        env.os + "・" + env.cpu + "・論理 CPU " + env.logicalCpus + "・" + env.runtime + "・" + env.date);
                if (args.length > 1) Files.writeString(Path.of(args[1]), md, StandardCharsets.UTF_8);
                System.out.print(md);
            }
            default -> {
                System.err.println("使い方: CompareRunMain export <dir> | core <場面> <反復> <先手> | check <場面> [<png の先>] | summary <pair.jsonl> [<out.md>] | list | audit [<out.md>]");
                System.exit(2);
            }
        }
    }

    private static BenchScenario warmed(BenchScenario s) {
        Integer frames = Integer.getInteger("pair.warmup");
        return frames == null ? s : s.warmedUp(frames);
    }

    private static void runCore(BenchScenario s, int rep, int order) {
        SystemFonts fonts = SystemFonts.system();
        FontFace face = fonts.resolve(BenchScenarios.FONT);
        String resolved = face == null ? "none" : face.getClass().getSimpleName();
        TrialRecord r;
        boolean[] gpuTimed = new boolean[1];
        try (RenderBackend b = backend(s, fonts, gpuTimed)) {
            r = CoreTrial.run(s, fonts, resolved, b, gpuTimed[0], rep, order);
            r.env.gpu = gpuName(b);
        }
        System.out.println(PREFIX + r.toJson());
    }

    private static void runCheck(BenchScenario s, Path pngDir) throws IOException {
        SystemFonts fonts = SystemFonts.system();
        if (pngDir != null) Files.createDirectories(pngDir);
        CheckRecord c;
        try (RenderBackend b = backend(s, fonts, null)) {
            c = CoreCheck.run(s, fonts, b, pngDir);
            c.env.gpu = gpuName(b);
        }
        System.out.println(CHECK_PREFIX + c.toJson());
    }

    /** 場面の描画器（CPU か GL。{@code gpuTimed} を渡せば GL の GPU のタイマークエリを点け、点いたかを [0] に書く）。 */
    private static RenderBackend backend(BenchScenario s, SystemFonts fonts, boolean[] gpuTimed) {
        if (s.backend() == BenchScenario.Backend.CPU) return new SoftwareRenderBackend(s.width(), s.height(), s.dpr()).fonts(fonts);
        var gl = io.github.bulixengine.core.l4_paint.gpu.GpuBackends.gl(s.width(), s.height(), s.dpr());
        gl.fonts(fonts);
        if (gpuTimed != null) gpuTimed[0] = gl.surface().enableGpuTiming();
        return gl;
    }

    private static String gpuName(RenderBackend b) {
        return b instanceof io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend g ? g.getClass().getSimpleName() : "";
    }
}
