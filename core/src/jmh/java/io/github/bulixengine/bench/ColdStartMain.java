package io.github.bulixengine.bench;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

/** 新しい JVM で文書を開き、解析・初回フレーム・最初の数フレームの時間を測る（コールド JVM）。1 JVM につき 1 行出力。 */
public class ColdStartMain {
    private static final class NullBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public io.github.bulixengine.core.l1_base.raster.Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    public static void main(String[] args) {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（エンジンの本体は読まない。BX-241）
        String doc = args.length > 0 ? args[0] : "showcase";
        // -Dcold.sample=1: メインスレッドのスタックを 1 ms ごとに採って、開く処理の中身（クラスロード・初期化を含む）を集計する
        final java.util.Map<String, Integer> incl = new java.util.TreeMap<>();
        final java.util.Map<String, Integer> top = new java.util.TreeMap<>();
        final int[] total = {0};
        Thread sampler = null;
        if (System.getProperty("cold.sample") != null) {
            final Thread main = Thread.currentThread();
            sampler = new Thread(() -> {
                while (!Thread.currentThread().isInterrupted()) {
                    StackTraceElement[] st = main.getStackTrace();
                    if (st.length > 0) {
                        total[0]++;
                        top.merge(st[0].getClassName() + "." + st[0].getMethodName(), 1, Integer::sum);
                        java.util.Set<String> seen = new java.util.HashSet<>();
                        for (StackTraceElement e : st) {
                            String k = e.getClassName() + "." + e.getMethodName();
                            if (e.getClassName().startsWith("com.nishiyu") && seen.add(k)) incl.merge(k, 1, Integer::sum);
                        }
                    }
                    try { Thread.sleep(1); } catch (InterruptedException e) { return; }
                }
            });
            sampler.setDaemon(true);
            sampler.start();
        }
        // -Dcold.prewarm=join: 温め（別スレッド）の完了を待ってから開く。=bg: 温めを始めてすぐ開く（並走）。計測値は open だけ
        String pw = System.getProperty("cold.prewarm");
        long pwStart = System.nanoTime();
        if (pw != null) {
            java.util.concurrent.CompletableFuture<Void> f = io.github.bulixengine.host.BulixEngine.prewarm();
            if (pw.equals("join")) f.join();
            System.out.printf("PREWARM %s %.1f ms%n", pw, (System.nanoTime() - pwStart) / 1e6);
        }
        // -Dcold.fonts=system: OS の書体で開く（既定の StandaloneHost と同じ。書体の目録があれば走査しない）。
        // =scan: 目録を消してから開く（初回起動・書体を足した直後と同じ全走査）。無指定は書体を使わない（FontResolver.FALLBACK）
        String fonts = System.getProperty("cold.fonts", "fallback");
        if (fonts.equals("scan")) {
            java.nio.file.Path catalog = io.github.bulixengine.core.l1_base.text.font.FontCatalog.defaultLocation();
            try {
                if (catalog != null) java.nio.file.Files.deleteIfExists(catalog);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        long t0 = System.nanoTime();
        String html = Workloads.html(doc);
        long t1 = System.nanoTime();
        FontResolver resolver = fonts.equals("fallback") ? FontResolver.FALLBACK
                : io.github.bulixengine.core.l1_base.text.font.SystemFonts.system();
        StandaloneHost v = new StandaloneHost(html, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, resolver);
        long t2 = System.nanoTime();
        NullBackend b = new NullBackend();
        double[] f = new double[10];
        for (int i = 0; i < f.length; i++) {
            long s = System.nanoTime();
            v.frame(1000 + i * 16, b, true);
            f[i] = (System.nanoTime() - s) / 1e6;
        }
        System.out.printf("COLD fonts=" + fonts + " doc=%s html=%.1f open=%.1f first=%.1f f2=%.1f f3=%.1f f10=%.1f total(open+first)=%.1f ms%n",
                doc, (t1 - t0) / 1e6, (t2 - t1) / 1e6, f[0], f[1], f[2], f[9], (t2 - t1) / 1e6 + f[0]);
        // BX-090①: プロセス起動（OS がプロセスを作った時刻）→ 初回フレーム完了。Chrome の「プロセス起動 → 初回描画」（cold.js）と同じ範囲
        long started = ProcessHandle.current().info().startInstant().map(java.time.Instant::toEpochMilli).orElse(-1L);
        if (started > 0) System.out.printf("COLDPROC doc=%s processToFirstFrame=%d ms (JVM 起動 + クラスロード + 開く + 初回フレーム)%n", doc, System.currentTimeMillis() - started);
        if (sampler != null) {
            sampler.interrupt();
            System.out.println("SAMPLES " + total[0]);
            incl.entrySet().stream().sorted((a, b2) -> b2.getValue() - a.getValue()).limit(Integer.getInteger("cold.n", 45))
                    .forEach(e -> System.out.println("INCL " + e.getValue() + " " + e.getKey()));
            top.entrySet().stream().sorted((a, b2) -> b2.getValue() - a.getValue()).limit(15)
                    .forEach(e -> System.out.println("TOP " + e.getValue() + " " + e.getKey()));
        }
        v.close();
        // -Dcold.train=N: 計測の後に代表文書を N 回ずつ開いて描く（AOT キャッシュの訓練用。JDK 25 はメソッドのプロファイルも
        // キャッシュに残すので、1 回開くだけより厚い訓練の方が初回から最適化済みに近い。計測の数値には入らない）
        int train = Integer.getInteger("cold.train", 0);
        for (int r = 0; r < train; r++) {
            for (String d : new String[] {Workloads.SHOWCASE, Workloads.GUIDEBOOK, Workloads.LARGE_LIST, "varied-list-200"}) {
                try (StandaloneHost t = new StandaloneHost(Workloads.html(d), Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, resolver)) {
                    for (int i = 0; i < 3; i++) t.frame(1000 + i * 16, b, true);
                }
            }
        }
    }
}
