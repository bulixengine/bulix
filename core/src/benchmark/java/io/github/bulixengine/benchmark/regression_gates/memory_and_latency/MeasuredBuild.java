package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.ChildJvm;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 子 JVM で測るエンジンの版 1 つ。
 *
 * @param classpath その版のクラスパス
 * @param entry     子の入口の型の名前と、その先頭に付ける引数
 */
record MeasuredBuild(String classpath, List<String> entry) {
    private static final List<String> PASSED_ON = List.of("gate.stages", "gate.categories", "gate.backend");

    /** 今の版（この JVM と同じクラスパス）。 */
    static MeasuredBuild current() { return new MeasuredBuild(System.getProperty("java.class.path"), List.of(GateChild.class.getName())); }

    /** 保持ヒープ（MB）。 */
    double heapMb(GateRun run) throws IOException, InterruptedException {
        String line = ChildJvm.result(child(run.kind().label, run.doc(), run.scenario()), "HEAP ");
        return Double.parseDouble(ChildJvm.fields(line).get("mb"));
    }

    /** 場面を 1 回通した時間。{@code full} なら毎フレーム全てを作り直す。 */
    LatencySample latency(GateRun run, boolean full) throws IOException, InterruptedException {
        List<String> notes = new ArrayList<>();
        String line = ChildJvm.result(new ProcessBuilder(child("latency", run.doc(), run.scenario(), full ? "full" : "inc",
                String.valueOf(run.warmup()), String.valueOf(run.frames()))), "LATENCY ", other -> {
            if (other.startsWith("STAGES ") || other.startsWith("CATEGORIES ") || other.startsWith("  CAT ")) notes.add(other.strip());
        });
        return LatencySample.parse(line, notes);
    }

    private List<String> child(String... args) {
        List<String> jvm = new ArrayList<>(List.of("-Dbulix.threads=1", "-Xmx1g"));
        for (String key : PASSED_ON) if (System.getProperty(key) != null) jvm.add("-D" + key + "=" + System.getProperty(key));
        List<String> all = new ArrayList<>(entry.subList(1, entry.size()));
        all.addAll(List.of(args));
        return ChildJvm.command(ChildJvm.currentJava(), jvm, classpath, entry.get(0), all.toArray(String[]::new));
    }
}
