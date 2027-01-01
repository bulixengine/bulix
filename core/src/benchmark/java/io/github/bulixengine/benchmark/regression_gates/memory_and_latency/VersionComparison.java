package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** {@code -Pgate.base=<コミット>}: そのコミットを一時の作業ツリーで組み立て、今の版と {@link GateRun#LATENCY} の場面を交互に測る。 */
public final class VersionComparison {
    private static final double MAX_RATIO = 1.10;
    /** 古い版の子 JVM が知らない場面と文書（比べない）。 */
    private static final Set<String> NEW_SCENARIOS = Set.of("scroll", "scrolllive", "fragment", "inherited", "animate", "glyphsize");
    private static final List<String> NEW_DOCUMENTS = List.of("sibling-list-", "class-list-", "multicol-");
    /** BX-419F より前の版の子の入口（テストのクラスにあり、先頭の引数が child）。 */
    private static final List<String> ENTRY_BEFORE_BX_419F = List.of("io.github.bulixengine.core.MemoryAndLatencyGate", "child");

    private VersionComparison() { }

    /** 比べて、1 割を超えて遅い場面で投げる。 */
    public static void run(String commit, String only) throws Exception {
        Path tree = Files.createTempDirectory("bulix-gate-base-");
        Files.delete(tree);
        try {
            command(Path.of("."), "git", "worktree", "add", "--detach", tree.toString(), commit);
            MeasuredBuild base = build(tree), current = MeasuredBuild.current();
            for (GateRun r : GateRun.matching(GateRun.LATENCY, only)) {
                if (isNew(r)) continue;
                Alternating ab = Alternating.measure(() -> base.latency(r, false).meanMs(), () -> current.latency(r, false).meanMs());
                System.out.printf(Locale.ROOT, "GIT-AB %-32s base=%.4f ms  cur=%.4f ms%n", r.key(), ab.base(), ab.current());
                String slower = GateVerdict.slower(r.key(), ab, MAX_RATIO);
                if (slower != null) throw new IllegalStateException(slower);
            }
        } finally {
            try {
                command(Path.of("."), "git", "worktree", "remove", "--force", tree.toString());
            } catch (IOException | IllegalStateException e) {
                System.err.println("一時の作業ツリーを消せなかった: " + tree + "（" + e.getMessage() + "）");
            }
        }
    }

    private static boolean isNew(GateRun r) { return NEW_SCENARIOS.contains(r.scenario()) || NEW_DOCUMENTS.stream().anyMatch(r.doc()::startsWith); }

    private static MeasuredBuild build(Path tree) throws IOException, InterruptedException {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        command(tree, tree.resolve(windows ? "gradlew.bat" : "gradlew").toString(), ":core:testClasses", ":core:profileClasspath", "-q");
        String classpath = String.join(File.pathSeparator, Files.readAllLines(tree.resolve("core/build/profile-classpath.txt"), StandardCharsets.UTF_8));
        if (Files.exists(tree.resolve("core/src/benchmark"))) return new MeasuredBuild(classpath, List.of(GateChild.class.getName()));
        return new MeasuredBuild(classpath + File.pathSeparator + tree.resolve("core/build/classes/java/test"), ENTRY_BEFORE_BX_419F);
    }

    private static void command(Path dir, String... command) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException("コマンド失敗: " + List.of(command) + "\n" + out);
    }
}
