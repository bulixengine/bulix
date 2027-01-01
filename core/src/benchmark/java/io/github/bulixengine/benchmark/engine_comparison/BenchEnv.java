package io.github.bulixengine.benchmark.engine_comparison;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

/** 試行の記録に書く環境の情報（計画書 BX-331。OS・CPU の型番・論理 CPU 数・JVM と最大ヒープ・日付）。機器の名前や利用者名は書かない。 */
public final class BenchEnv {
    private BenchEnv() { }

    public static void fill(TrialRecord.Env env) {
        env.os = System.getProperty("os.name") + " " + System.getProperty("os.version") + " " + System.getProperty("os.arch");
        env.cpu = cpuModel();
        env.logicalCpus = Runtime.getRuntime().availableProcessors();
        env.runtime = "java " + System.getProperty("java.vm.version") + " heap " + Runtime.getRuntime().maxMemory() / (1 << 20) + "MiB";
        env.date = LocalDate.now().toString();
        // 計測に効く JVM の指定だけ（-XX・-Xm・ワーカー数）。パスは書かない
        StringBuilder f = new StringBuilder();
        for (String a : java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (a.startsWith("-XX:") || a.startsWith("-Xm") || a.startsWith("-Dbulix.threads")) f.append(f.isEmpty() ? "" : " ").append(a);
        }
        env.flags = f.toString();
    }

    /** CPU の型番（Windows はレジストリ、Linux は /proc/cpuinfo。取れなければ環境変数か空）。 */
    static String cpuModel() {
        String m = "";
        try {
            if (System.getProperty("os.name").startsWith("Windows")) {
                Process p = new ProcessBuilder("reg", "query", "HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "/v", "ProcessorNameString")
                        .redirectErrorStream(true).start();
                String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                p.waitFor(5, TimeUnit.SECONDS);
                int i = out.indexOf("REG_SZ");
                if (i >= 0) m = out.substring(i + 6).trim();
            } else if (Files.exists(Path.of("/proc/cpuinfo"))) {
                for (String line : Files.readAllLines(Path.of("/proc/cpuinfo"))) {
                    if (line.startsWith("model name")) {
                        m = line.substring(line.indexOf(':') + 1).trim();
                        break;
                    }
                }
            }
        } catch (IOException e) {
            m = "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (m.isEmpty()) m = System.getenv().getOrDefault("PROCESSOR_IDENTIFIER", "");
        return m;
    }
}
