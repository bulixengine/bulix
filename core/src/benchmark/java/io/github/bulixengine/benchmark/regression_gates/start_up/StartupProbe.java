package io.github.bulixengine.benchmark.regression_gates.start_up;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.benchmark.regression_gates.StartupGateMain;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * {@link StartupGateMain} の子: 新しい JVM で文書を 1 つ開き、起動から初回フレームまでと、続く {@value #FRAMES} フレームの合計を測って 1 行に出す。
 *
 * <p>暖機はしない。ワーカーの数・書体（OS）・描画（ソフトウェア）は {@code BulixEngine.html(…).build()} の既定のまま。同じソースを
 * 基準の版の JAR の上でも動かすので（{@link ProbeForBase}）、公開 API だけを使う（内部のクラスや {@code testFixtures} を使わない）。</p>
 */
public final class StartupProbe {
    static final int FRAMES = 200;

    private StartupProbe() { }

    public static void main(String[] args) throws Exception {
        String html = Files.readString(Path.of(args[0]));
        View view = BulixEngine.html(html).size(800, 600).build();
        view.frame(0, true);
        long first = System.currentTimeMillis() - ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli();
        double firstCpu = cpuMs();
        Document document = view.window().getDocument();
        Element body = document.querySelector("body"), text = null; // text は、子要素を持たず文字のある最初の要素
        for (Node n : body.querySelectorAll("*")) {
            if (n instanceof Element e && e.getChildElementCount() == 0 && !e.getTextContent().isBlank()) {
                text = e;
                break;
            }
        }
        Objects.requireNonNull(text, "文字のある要素が無い");
        double[] parts = new double[4]; // ポインターの移動・ホイール・文字の書き換え・継承する色の変更を 50 フレームずつ
        int drawn = 0;
        for (int i = 0; i < FRAMES; i++) {
            int part = i * parts.length / FRAMES, k = i % (FRAMES / parts.length);
            long t0 = System.nanoTime();
            switch (part) {
                case 0 -> view.input().dispatch(HostInput.pointerMove(40 + k * 137 % 720, 30 + k * 89 % 540));
                case 1 -> view.input().dispatch(HostInput.wheel(0, k < 25 ? -1 : 1));
                case 2 -> text.setTextContent("Edited text " + k);
                default -> body.setAttribute("style", (k & 1) == 0 ? "color:#112233" : "color:#223344");
            }
            if (view.frame((i + 1) * 1000.0 / 60, false)) drawn++;
            parts[part] += (System.nanoTime() - t0) / 1e6;
        }
        System.out.printf(Locale.ROOT, "STARTUP first=%d firstCpu=%.0f frames=%.1f framesCpu=%.0f drawn=%d pointer=%.1f wheel=%.1f text=%.1f color=%.1f%n",
                first, firstCpu, parts[0] + parts[1] + parts[2] + parts[3], cpuMs() - firstCpu, drawn, parts[0], parts[1], parts[2], parts[3]);
        System.out.flush();
        Runtime.getRuntime().halt(0); // 後片付けは測らない
    }

    /** このプロセスが使った CPU 時間（全スレッドの合計。ms）。 */
    private static double cpuMs() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime() / 1e6;
    }
}
