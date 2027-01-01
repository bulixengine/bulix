package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewClock;
import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowSystem;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l1_base.text.font.FontSources;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;

import java.io.PrintStream;
import java.nio.file.Path;

/**
 * Minecraft なしで HTML/CSS を窓に表示する単体ビューア。窓はクラスパスにある窓の系（{@link WindowSystem}）で開く: Windows は
 * {@code core-desktop} の Win32 の窓（FFM。GL は WGL で描き、作れなければ CPU）、他の OS は {@code core-lwjgl} の GLFW の窓（OpenGL）。
 * {@code --window win32|wayland|glfw} で窓の系を、{@code --render auto|software|gpu|vulkan} で描き方を選べる（vulkan は Win32 の窓と :core-vulkan。BX-259 ⑤）。
 *
 * <pre>
 * java -cp bulix-core.jar:bulix-lwjgl.jar:lwjgl-*.jar io.github.bulixengine.core.l5_host.native_window.StandaloneViewer page.html [幅 高さ]
 * java ... StandaloneViewer https://example.com/ 1024 768
 * java ... StandaloneViewer page.html 800 600 --png out.png [--after 5000]  (ウィンドウなしで CPU 描画して PNG に保存。--after はその ms 後の見た目)
 * java ... StandaloneViewer page.html 800 600 --window glfw                 (窓の系を選ぶ)
 * java ... StandaloneViewer page.html 800 600 --render software             (CPU で描く。gpu は GPU で描けなければ開かない)
 * java ... StandaloneViewer page.html 800 600 --close-after 1000            (最初のフレームの時刻を書き、その ms 後に閉じる。起動の訓練と計測)
 * </pre>
 *
 * ホバー・押下・クリック・ホイールスクロール・キー入力（Tab・フォーム）・タイマー・{@code transition} / {@code @keyframes} が動く。
 * 変化が無いあいだは描き直さない（CPU / GPU を使わない）。
 */
public final class StandaloneViewer {
    /** {@code --close-after} の無いとき: 人が閉じるまで開いておく。 */
    private static final long STAY_OPEN = -1;

    private StandaloneViewer() {}

    public static void main(String[] args) throws Exception {
        launch(args, view -> {});
    }

    /**
     * HTML ファイル／URL を使わず、空の文書（{@code about:blank}）から単体ビューアを起動する。
     * 先頭が {@code width height [resizable]} でなければ既定値（1280×800・リサイズ可）を補う。
     */
    public static void launchEmpty(String[] args, java.util.function.Consumer<StandaloneHost> setup) throws Exception {
        java.util.List<String> a = new java.util.ArrayList<>();
        a.add("about:blank");
        boolean sized = args.length >= 2 && args[0].matches("[0-9]+") && args[1].matches("[0-9]+");
        boolean hasResizable = sized
                ? (args.length >= 3 && ("true".equalsIgnoreCase(args[2]) || "false".equalsIgnoreCase(args[2])))
                : (args.length >= 1 && ("true".equalsIgnoreCase(args[0]) || "false".equalsIgnoreCase(args[0])));
        boolean resizable = !hasResizable || Boolean.parseBoolean(sized ? args[2] : args[0]);
        int pos = 0;
        if (sized) {
            a.add(args[0]);
            a.add(args[1]);
            pos = 2;
        } else {
            a.add("1280");
            a.add("800");
        }
        a.add(String.valueOf(resizable));
        if (hasResizable) pos++;
        for (int i = pos; i < args.length; i++) a.add(args[i]);
        launch(a.toArray(new String[0]), setup);
    }

    /**
     * {@link #main} と同じ。文書を読み込んだ直後に {@code setup} を 1 度呼ぶので、Java から DOM・タイマー・イベントを仕込める
     * （窓でも {@code --png} でも呼ばれる）。
     */
    public static void launch(String[] args, java.util.function.Consumer<StandaloneHost> setup) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: StandaloneViewer <file|url> [width height [resizable]] [--png out.png] [--after ms] [--resizable] [--window win32|wayland|glfw] [--render auto|software|gpu|vulkan] [--frameless] [--close-after ms]");
            System.exit(2);
        }
        String source = args[0];
        int w = 1024, h = 768;
        String png = null;
        String windowSystem = null;
        WindowSpec.Render render = WindowSpec.Render.AUTO;
        int pos = 1;
        if (args.length >= 3 && args[1].matches("\\d+") && args[2].matches("\\d+")) {
            w = Integer.parseInt(args[1]);
            h = Integer.parseInt(args[2]);
            pos = 3;
        }
        boolean resizable = false;
        if (pos == 3 && args.length > 3 && (args[3].equalsIgnoreCase("true") || args[3].equalsIgnoreCase("false"))) {
            resizable = Boolean.parseBoolean(args[3]);
            pos = 4;
        }
        long after = 0, closeAfter = STAY_OPEN;
        boolean decorated = true;
        for (int i = pos; i < args.length; i++) {
            if ("--png".equals(args[i]) && i + 1 < args.length) {
                png = args[++i];
            } else if ("--window".equals(args[i]) && i + 1 < args.length) {
                windowSystem = args[++i];
            } else if ("--render".equals(args[i]) && i + 1 < args.length) {
                render = WindowSpec.Render.valueOf(args[++i].toUpperCase(java.util.Locale.ROOT));
            } else if ("--frameless".equals(args[i])) {
                decorated = false; // OS の枠と題の棒なし（頁が app-region: drag で題の棒を描く。BX-259 ②）
            } else if ("--after".equals(args[i]) && i + 1 < args.length) {
                after = Long.parseLong(args[++i]);
            } else if ("--close-after".equals(args[i]) && i + 1 < args.length) {
                closeAfter = Long.parseLong(args[++i]);
            } else if ("--resizable".equals(args[i])) {
                if (i + 1 < args.length && (args[i + 1].equalsIgnoreCase("true") || args[i + 1].equalsIgnoreCase("false"))) {
                    resizable = Boolean.parseBoolean(args[++i]);
                } else {
                    resizable = true;
                }
            } else if ("true".equalsIgnoreCase(args[i]) || "false".equalsIgnoreCase(args[i])) {
                resizable = Boolean.parseBoolean(args[i]);
            }
        }

        String html = ViewerPage.load(source); // 読めない文書では、窓を開く前に投げる
        if (png != null) {
            savePng(source, html, w, h, Path.of(png), after, setup);
            if (closeAfter == STAY_OPEN) return; // --close-after も付けば、続けて窓を開く（訓練が CPU で描くクラスも必ず覚えるように。BX-407C）
        }
        run(source, html, WindowSpec.of("Bulix", w, h).resizable(resizable).decorated(decorated).render(render), windowSystem, closeAfter, setup);
    }

    private static void savePng(String source, String html, int w, int h, Path png, long after, java.util.function.Consumer<StandaloneHost> setup) throws Exception {
        try (OwnedResources mine = new OwnedResources()) {
            FontSources fonts = ViewerPage.installFonts(source);
            mine.own(fonts::close);
            ImageProvider.Web images = ViewerPage.imagesFor(source);
            mine.own(images::close);
            writePng(html, w, h, png, after, fonts, images, setup);
            System.out.println("wrote " + png);
        }
    }

    /** 窓を開かずに 1 枚描いて {@code png} へ書く（{@code after} が正なら、その時間だけ後の見た目）。 */
    private static void writePng(String html, int w, int h, Path png, long after, FontSources fonts, ImageProvider.Web images,
                                 java.util.function.Consumer<StandaloneHost> setup) throws Exception {
        // 窓と同じく、ビューにも頁のフォルダの画像の読み方を渡す（<img> の固有の大きさと inline の SVG の画像は箱の組み立てがビューから引く）
        try (StandaloneHost view = new StandaloneHost(html, w, h).images(images);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
            setup.accept(view);
            cpu.images(images); // <viewport-3d> はフレームの値の写しから描く（GPU 無しはソフトウェアのラスタライザ）
            long t0 = Clock.SYSTEM.millis();
            draw(view, cpu, t0);
            // http の @font-face は取れてから描き直す（最大 5 秒待つ）
            double wait = Clock.SYSTEM.millis() + 5000;
            while (fonts.pending() > 0 && Clock.SYSTEM.millis() < wait) Thread.sleep(20);
            if (fonts.consumeLoaded()) {
                FontFaceRules.reloadOutlineFonts();
                view.fontsChanged();
                draw(view, cpu, t0);
            }
            // アニメーション（フェードインなど）が終わった後の見た目。ブラウザの --virtual-time-budget と同じ
            if (after > 0) draw(view, cpu, t0 + after);
            cpu.writePng(png);
        }
    }

    /** 時刻 {@code t} の絵を、頁のローカルの画像が揃うまで描く（画像は背景で読む。BX-396）。 */
    private static void draw(StandaloneHost view, SoftwareRenderBackend cpu, double t) {
        view.frame(t, cpu, true);
        for (int i = 0; i < 16 && view.settleImages(); i++) view.frame(t, cpu, true); // load のたびに src を替える頁でも終わる
    }

    /** 窓に出す頁（窓が受け取るまでの持ち主）。 */
    private record Page(StandaloneHost view, FontSources fonts, OwnedResources all) implements AutoCloseable {
        /** 文書 {@code html}（{@code source} から読んだもの）の書体・画像・動画の読み方とビューを作る。論理の側はワーカー。 */
        static Page make(String source, String html, int w, int h) {
            OwnedResources all = new OwnedResources();
            try {
                FontSources fonts = ViewerPage.installFonts(source);
                all.own(fonts::close);
                ImageProvider.Web images = ViewerPage.imagesFor(source);
                all.own(images::close);
                StandaloneHost view = all.own(new StandaloneHost(html, w, h, SystemFonts.system(), LogicLoop.worker("bulix-logic")));
                view.images(images);
                ViewerPage.playVideos(images);
                return new Page(view, fonts, all);
            } catch (RuntimeException | Error e) {
                all.closeAfter(e);
                throw e;
            }
        }

        @Override
        public void close() {
            all.close();
        }
    }

    /**
     * 窓の系 {@code windowSystem}（{@code null} ならこの OS の既定）の窓 {@code spec} を開いて、閉じるまで回す。窓を開く間に、別のスレッドが頁を
     * 用意する（BX-407B）。論理の側（DOM・入力・レイアウト・シーン）はワーカーで動かし、窓のスレッドは確定したフレームを描いて出すだけ（BX-273。
     * 計画書 §3.5c）。
     */
    private static void run(String source, String html, WindowSpec spec, String windowSystem, long closeAfterMs,
                            java.util.function.Consumer<StandaloneHost> setup) {
        WindowSystem system = WindowSystem.load(windowSystem);
        try (OwnedResources mine = new OwnedResources()) { // 窓の系は頁より先に閉じる
            Preparation<Page> preparing = mine.own(Preparation.making("bulix-open", () -> Page.make(source, html, spec.width(), spec.height()), system::wakeUp));
            WindowApp app = mine.own(new WindowApp(system, Clock.SYSTEM));
            app.open(spec, () -> {
                if (!preparing.isDone()) return null;
                Page page = preparing.take();
                return WindowContent.owned(page.view, page.fonts, () -> page.view.post(() -> setup.accept(page.view)));
            });
            if (closeAfterMs == STAY_OPEN) app.run();
            else runThenClose(app, Clock.SYSTEM, closeAfterMs, System.out);
        }
    }

    /**
     * 人の手なしで終わる起動（配布物の起動用の保存ファイルの訓練と、起動の計測。BX-407A）: 最初のフレームを出したら {@code first-frame <壁時計の ms>} を、
     * GPU で描いた最初のフレームを出したら {@code gpu-frame <壁時計の ms>} を {@code out} へ書き、描き方が決まってから（{@link WindowedView#settled()}。
     * 訓練が GPU のクラスも覚えるように）{@code closeAfterMs} 後に、頁の「閉じる」と同じ道で全ての窓を閉じる。
     */
    static void runThenClose(WindowApp app, Clock clock, long closeAfterMs, PrintStream out) {
        boolean shown = false, onGpu = false;
        double closeAt = Double.POSITIVE_INFINITY;
        while (!app.windows().isEmpty()) {
            boolean drew = app.step();
            if (drew && !shown) {
                out.println("first-frame " + clock.millis());
                shown = true;
            }
            if (drew && !onGpu && app.windows().stream().anyMatch(WindowedView::onGpu)) {
                out.println("gpu-frame " + clock.millis());
                onGpu = true;
            }
            if (shown && closeAt == Double.POSITIVE_INFINITY && app.windows().stream().allMatch(WindowedView::settled)) closeAt = clock.now() + closeAfterMs;
            double left = closeAt - clock.now();
            if (left <= 0) app.windows().forEach(w -> w.view().windowControls().close());
            else if (!drew && !app.windows().isEmpty()) app.system().waitEvents(Math.min(app.idleWaitMs(), ViewClock.sleepMs(left)));
        }
    }
}
