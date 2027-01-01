package io.github.bulixengine.benchmark.app_start;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 単体ビューアの起動を、形（素の {@code java}・配る形）ごとに交互に測る（BX-407A）: プロセスを起こしてから、見える窓が出るまでと、中身の入った最初の
 * フレームを出すまで。窓は OS に尋ねて外から見る（Windows だけ。ほかの OS では中身だけを測る）。中身の時刻は、ビューアが {@code --close-after} で書く
 * {@code first-frame <壁時計の ms>} を読む。CPU で開いた窓が GPU に替わった時刻（{@code gpu-frame}。BX-407C）も、書く版なら読む。
 *
 * <p>形を 1 回ずつ回して 1 巡とし、最初の 1 巡（ディスクの読み込みが混ざる）は捨てて、残りの中央値を出す。絶対の値はその日の PC の混み具合でずれるので、
 * 同じ回の形どうしで比べる。</p>
 *
 * <pre>PackagedStartMain &lt;形の一覧&gt; [巡の数]      一覧は 1 行に 1 つの形（名前と、起動の命令の語をタブで区切る）</pre>
 */
public final class PackagedStartMain {
    private static final String FIRST_FRAME = "first-frame ", GPU_FRAME = "gpu-frame ";
    private static final long GIVE_UP_MS = 30_000;

    private PackagedStartMain() { }

    /** 1 回の起動: 窓が出る・中身が出る・GPU で描き始めるまで（ms。窓を見られない OS では窓は NaN、GPU で描かない起動とその行を書かない版では gpu は NaN）。 */
    record Start(double window, double content, double gpu) { }

    public static void main(String[] args) throws Exception {
        Map<String, List<String>> forms = new LinkedHashMap<>();
        for (String line : Files.readAllLines(Path.of(args[0]), StandardCharsets.UTF_8)) {
            List<String> words = Arrays.asList(line.split("\t"));
            if (words.size() > 1) forms.put(words.get(0), words.subList(1, words.size()));
        }
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 7;
        Map<String, List<Start>> measured = new LinkedHashMap<>();
        forms.keySet().forEach(name -> measured.put(name, new ArrayList<>()));
        for (int round = 0; round <= rounds; round++) {
            for (Map.Entry<String, List<String>> form : forms.entrySet()) {
                Start s = start(form.getValue());
                if (round > 0) measured.get(form.getKey()).add(s);
                System.out.printf("%-7s %-18s window=%5.0f content=%5.0f gpu=%5.0f ms%n", round == 0 ? "warm-up" : "round " + round, form.getKey(), s.window(), s.content(), s.gpu());
            }
        }
        measured.forEach((name, all) -> System.out.printf("START %-18s median window=%5.0f content=%5.0f gpu=%5.0f ms%n", name,
                median(all.stream().mapToDouble(Start::window).toArray()), median(all.stream().mapToDouble(Start::content).toArray()),
                median(all.stream().mapToDouble(Start::gpu).toArray())));
    }

    /** {@code command} を 1 度起動し、自分で閉じるまで待つ。 */
    private static Start start(List<String> command) throws IOException, InterruptedException {
        Path out = Files.createTempFile("packaged-start", ".log");
        try {
            long began = System.currentTimeMillis();
            Process app = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(out.toFile()).start();
            double window = VisibleWindow.canLook() ? untilVisible(app, began) : Double.NaN;
            if (!app.waitFor(GIVE_UP_MS, TimeUnit.MILLISECONDS)) {
                app.descendants().forEach(ProcessHandle::destroyForcibly);
                app.destroyForcibly();
            }
            String text = Files.readString(out, StandardCharsets.ISO_8859_1); // ログの行は OS の文字コードで来る。読む行は ASCII だけ
            double content = written(text, FIRST_FRAME, began);
            if (Double.isNaN(content)) throw new IllegalStateException("最初のフレームが出なかった: " + command + "\n" + text);
            return new Start(window, content, written(text, GPU_FRAME, began));
        } finally {
            Files.deleteIfExists(out);
        }
    }

    /** アプリが {@code name} の行に書いた時刻（{@code began} から。無ければ NaN）。 */
    private static double written(String text, String name, long began) {
        return text.lines().filter(l -> l.startsWith(name)).findFirst().map(l -> (double) (Long.parseLong(l.substring(name.length()).trim()) - began)).orElse(Double.NaN);
    }

    /** {@code app}（配る形では、起動役が起こした子も）の見える窓が出るまでの時間。1 ms ごとに尋ねる。 */
    private static double untilVisible(Process app, long began) throws InterruptedException {
        while (app.isAlive() && System.currentTimeMillis() - began < GIVE_UP_MS) {
            long owner = VisibleWindow.owner("Bulix");
            if (owner != 0 && (owner == app.pid() || app.descendants().anyMatch(child -> child.pid() == owner))) return System.currentTimeMillis() - began;
            Thread.sleep(1);
        }
        return Double.NaN;
    }

    private static double median(double[] values) {
        Arrays.sort(values);
        int middle = values.length / 2;
        return values.length % 2 == 1 ? values[middle] : (values[middle - 1] + values[middle]) / 2;
    }
}
