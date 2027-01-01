package io.github.bulixengine.benchmark;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 計測の子 JVM。前に動いた場面の JIT とヒープを持ち越さないよう、新しい JVM で入口の型を動かし、出力から結果の行を読む。 */
public final class ChildJvm {
    private static final int TAIL_LINES = 60;

    private ChildJvm() { }

    /** この JVM と同じ java の実行ファイル。 */
    public static String currentJava() { return Path.of(System.getProperty("java.home"), "bin", "java").toString(); }

    /** この JVM と同じ java で、{@code main} の型を動かす命令。 */
    public static List<String> command(List<String> jvmArgs, String classpath, Class<?> main, String... args) {
        return command(currentJava(), jvmArgs, classpath, main.getName(), args);
    }

    /** {@code java} の JVM で、名前が {@code main} の型を動かす命令。 */
    public static List<String> command(String java, List<String> jvmArgs, String classpath, String main, String... args) {
        List<String> cmd = new ArrayList<>(List.of(java, "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8"));
        cmd.addAll(jvmArgs);
        cmd.addAll(List.of("-cp", classpath, main));
        cmd.addAll(List.of(args));
        return cmd;
    }

    /** 命令を動かして、{@code prefix} で始まる最後の行の、{@code prefix} の後を返す。失敗するか行が無ければ、出力の終わりを付けて投げる。 */
    public static String result(List<String> command, String prefix) throws IOException, InterruptedException {
        return result(new ProcessBuilder(command), prefix, line -> { });
    }

    /** {@link #result(List, String)} と同じ。ほかの行は {@code others} へ渡す。 */
    public static String result(ProcessBuilder child, String prefix, Consumer<String> others) throws IOException, InterruptedException {
        Process p = child.redirectErrorStream(true).start();
        String found = null;
        Deque<String> tail = new ArrayDeque<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith(prefix)) {
                    found = line.substring(prefix.length());
                    continue;
                }
                others.accept(line);
                tail.addLast(line);
                if (tail.size() > TAIL_LINES) tail.removeFirst();
            }
        }
        int exit = p.waitFor();
        if (exit != 0 || found == null) {
            throw new IllegalStateException("子 JVM が失敗した（終了コード " + exit + "、" + prefix.strip() + " の行は" + (found == null ? "無い" : "ある") + "）: "
                    + child.command() + "\n" + String.join("\n", tail));
        }
        return found;
    }

    /** 空白で区切った {@code 名前=値} の並びを読む。ほかの語は飛ばす。 */
    public static Map<String, String> fields(String line) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String f : line.trim().split("\\s+")) {
            int eq = f.indexOf('=');
            if (eq > 0) out.put(f.substring(0, eq), f.substring(eq + 1));
        }
        return out;
    }
}
