package io.github.bulixengine.demo.uiwatch;

import io.github.bulixengine.api.testing.UiDiff;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 保存ごとの前後の比較（監視モード。BX-384D）。フォルダの HTML・CSS・台本を見張り、保存するたびに起動時の版（比べる元）と比べて
 * 報告を書き直す。報告の {@code index.html} をブラウザで開いておくと、2 秒ごとに読み直して最新の結果を見せる。
 * Enter で今の版を比べる元にし、{@code q} で終わる。エンジンの外の開発用の道具で、アプリの実行には関わらない。
 * <pre>
 *   ./gradlew :core-demo:runUiWatch -PuiWatch.args="core-demo/src/main/resources/uiwatch card.html card.script build/ui-watch"
 *   .\gradlew.bat :core-demo:runUiWatch "-PuiWatch.args=core-demo/src/main/resources/uiwatch card.html card.script build/ui-watch"   # PowerShell
 * </pre>
 * PowerShell は引用の外の {@code -P名前.名前} を点で切るので、{@code -P} から全体を引用する。
 */
public final class UiWatchApp {
    private UiWatchApp() {}

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** 保存が続く間は待つ（エディタは 1 回の保存で何度も書くことがある）。 */
    private static final long QUIET_MS = 150;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.out.println("使い方: UiWatchApp <フォルダ> <頁.html> <台本.script> [報告のフォルダ]");
            return;
        }
        Path dir = Path.of(args[0]).toAbsolutePath();
        Path out = Path.of(args.length > 3 ? args[3] : "build/ui-watch").toAbsolutePath();
        UiWatch watch = new UiWatch(dir, args[1], args[2], out, 2);
        System.out.println("見張るフォルダ: " + dir);
        System.out.println("報告: " + watch.report().toUri() + "（ブラウザで開いておく）");
        System.out.println("Enter: 今の版を比べる元にする / q: 終わる");
        run(watch, "起動");

        AtomicBoolean rebase = new AtomicBoolean();
        AtomicBoolean quit = new AtomicBoolean();
        Thread console = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null; ) {
                    if (line.strip().equalsIgnoreCase("q")) {
                        quit.set(true);
                        return;
                    }
                    rebase.set(true);
                }
            } catch (Exception ignored) {
                // 標準入力が無い（パイプが閉じた）ときは、監視だけを続ける
            }
        }, "ui-watch-console");
        console.setDaemon(true);
        console.start();

        try (WatchService ws = FileSystems.getDefault().newWatchService()) {
            dir.register(ws, StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_CREATE);
            while (!quit.get()) {
                if (rebase.getAndSet(false)) {
                    watch.rebase();
                    run(watch, "比べる元を今の版にした");
                }
                WatchKey key = ws.poll(200, TimeUnit.MILLISECONDS);
                if (key == null) continue;
                boolean relevant = false;
                do { // 保存が続く間は待って、1 回にまとめる
                    for (var e : key.pollEvents()) relevant |= e.context() instanceof Path p && watch.watches(p.getFileName().toString());
                    key.reset();
                    key = ws.poll(QUIET_MS, TimeUnit.MILLISECONDS);
                } while (key != null);
                if (relevant) run(watch, "保存を検出");
            }
        }
    }

    private static void run(UiWatch watch, String why) {
        long t0 = System.nanoTime();
        try {
            UiDiff d = watch.check();
            double s = (System.nanoTime() - t0) / 1e9;
            String summary = d.isEmpty() ? "違いなし" : String.join(" ", d.summary());
            System.out.printf("[%s] %s → %.1f 秒: %s%n", LocalTime.now().format(CLOCK), why, s, summary);
        } catch (Exception e) {
            System.out.printf("[%s] %s → 比べられない: %s%n", LocalTime.now().format(CLOCK), why, e.getMessage());
        }
    }
}
