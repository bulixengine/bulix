package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.model.FontFace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Chrome との交互の比較の本エンジン側の入口（計画書 M6g-0。{@code run-matrix.sh pair} が呼ぶ）。
 *
 * <pre>
 * CompareRunMain export &lt;dir&gt;                       場面の定義と文書の本文を Chrome 側へ写す（scenarios.json と *.html）
 * CompareRunMain core &lt;場面&gt; &lt;反復&gt; &lt;先手 0|1&gt;    本エンジンで 1 回試行し、TRIAL で始まる 1 行の JSON を出す
 * CompareRunMain summary &lt;pair.jsonl&gt; [&lt;out.md&gt;]   組にして比べ、Markdown にする
 * CompareRunMain list                               場面の名前を 1 行ずつ
 * CompareRunMain audit [&lt;out.md&gt;]                   計画書 §4.2・§4.5 の監査の負荷（本エンジンだけ。{@link AuditLoads}）を計画書の大きさで回す
 * </pre>
 * 1 回の試行は新しい JVM で行う（プロセスで最初に開く回をコールドとして記録するため）。
 */
public final class CompareRunMain {
    private CompareRunMain() { }

    /** 試行の行の接頭辞（同じ出力に混じる他の行と分ける）。 */
    static final String PREFIX = "TRIAL ";

    public static void main(String[] args) throws IOException {
        com.nishiyu.enderframelib.core.MeasureEntry.applyWorkerThreads();
        switch (args.length > 0 ? args[0] : "") {
            case "export" -> BenchScenarios.exportJson(Path.of(args[1]));
            case "list" -> BenchScenarios.all().forEach(s -> System.out.println(s.id()));
            case "core" -> runCore(BenchScenarios.byId(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            case "summary" -> {
                List<TrialRecord> records = new ArrayList<>();
                for (String line : Files.readAllLines(Path.of(args[1]), StandardCharsets.UTF_8)) {
                    String l = line.startsWith(PREFIX) ? line.substring(PREFIX.length()) : line;
                    if (l.startsWith("{")) records.add(TrialRecord.parse(l));
                }
                String md = PairSummary.markdown(PairSummary.summarize(records, BenchScenarios.all()));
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
                System.err.println("使い方: CompareRunMain export <dir> | core <場面> <反復> <先手> | summary <pair.jsonl> [<out.md>] | list | audit [<out.md>]");
                System.exit(2);
            }
        }
    }

    private static void runCore(BenchScenario s, int rep, int order) {
        SystemFonts fonts = SystemFonts.system();
        FontFace face = fonts.resolve(BenchScenarios.FONT);
        String resolved = face == null ? "none" : face.getClass().getSimpleName();
        boolean gpuTimed = false;
        RenderBackend backend;
        if (s.backend() == BenchScenario.Backend.CPU) {
            backend = new SoftwareRenderBackend(s.width(), s.height(), s.dpr()).fonts(fonts);
        } else {
            var gl = com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl.backend(s.width(), s.height(), s.dpr());
            gl.fonts(fonts);
            gpuTimed = gl.enableGpuTiming();
            backend = gl;
        }
        TrialRecord r;
        try (RenderBackend b = backend) {
            r = CoreTrial.run(s, fonts, resolved, b, gpuTimed, rep, order);
            if (b instanceof com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend g) r.env.gpu = g.gpuBackend().getClass().getSimpleName();
        }
        System.out.println(PREFIX + r.toJson());
    }
}
