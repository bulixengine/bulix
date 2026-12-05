package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;
import com.nishiyu.enderframelib.core.css.CssParser;
import com.nishiyu.enderframelib.core.net.HttpPolicy;
import com.nishiyu.enderframelib.core.net.SafeHttpClient;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.text.font.FontFaceRules;
import com.nishiyu.enderframelib.core.text.font.FontSources;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import org.lwjgl.glfw.GLFW;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Minecraft なしで HTML/CSS を GLFW のウィンドウ（純 LWJGL の OpenGL）に表示する単体ビューア。
 *
 * <pre>
 * java -cp enderframelib-core.jar:lwjgl-*.jar com.nishiyu.enderframelib.common.StandaloneViewer page.html [幅 高さ]
 * java ... StandaloneViewer https://example.com/ 1024 768
 * java ... StandaloneViewer page.html 800 600 --png out.png [--after 5000]  (ウィンドウなしで CPU 描画して PNG に保存。--after はその ms 後の見た目)
 * </pre>
 *
 * ホバー・押下・クリック・ホイールスクロール・キー入力（Tab・フォーム）・タイマー・{@code transition} / {@code @keyframes} が動く。
 * 変化が無いあいだは描き直さない（CPU / GPU を使わない）。
 */
public final class StandaloneViewer {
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
            System.err.println("usage: StandaloneViewer <file|url> [width height [resizable]] [--png out.png] [--after ms] [--resizable]");
            System.exit(2);
        }
        String source = args[0];
        int w = 1024, h = 768;
        String png = null;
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
        long after = 0;
        for (int i = pos; i < args.length; i++) {
            if ("--png".equals(args[i]) && i + 1 < args.length) {
                png = args[++i];
            } else if ("--after".equals(args[i]) && i + 1 < args.length) {
                after = Long.parseLong(args[++i]);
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

        String html = load(source);
        FontSources fonts = installFonts(source);
        ImageProvider.Web images = imagesFor(source);
        if (png != null) {
            StandaloneHost view = new StandaloneHost(html, w, h);
            setup.accept(view);
            try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
                cpu.images(images); // <scene-3d> はフレームの値の写しから描く（GPU 無しはソフトウェアのラスタライザ）
                long t0 = System.currentTimeMillis();
                view.frame(t0, cpu, true);
                // http の @font-face は取れてから描き直す（最大 5 秒待つ）
                long wait = System.currentTimeMillis() + 5000;
                while (fonts.pending() > 0 && System.currentTimeMillis() < wait) Thread.sleep(20);
                if (fonts.consumeLoaded()) {
                    FontFaceRules.reloadOutlineFonts();
                    view.fontsChanged();
                    view.frame(t0, cpu, true);
                }
                // アニメーション（フェードインなど）が終わった後の見た目。ブラウザの --virtual-time-budget と同じ
                if (after > 0) view.frame(t0 + after, cpu, true);
                cpu.writePng(Path.of(png));
            }
            System.out.println("wrote " + png);
            return;
        }
        run(html, w, h, resizable, fonts, images, setup);
    }

    /** HTML 文字列を窓に表示する（閉じるまで戻らない）。{@code setup} は文書を読み込んだ直後に 1 度呼ばれる。 */
    public static void show(String html, int w, int h, java.util.function.Consumer<StandaloneHost> setup) {
        show(html, w, h, false, setup);
    }

    /** HTML 文字列を窓に表示する（閉じるまで戻らない）。{@code resizable} で可変ウィンドウ（最大化・枠ドラッグリサイズ）を制御する。 */
    public static void show(String html, int w, int h, boolean resizable, java.util.function.Consumer<StandaloneHost> setup) {
        run(html, w, h, resizable, installFonts(""), ImageProvider.web(), setup);
    }

    /**
     * {@code @font-face} を窓でも効かせる: CSS の解析から登録へつなぎ、書体の出所（ファイル・HTTP・data:）を引く。
     * 文書を作る前に呼ぶ。
     */
    static FontSources installFonts(String source) {
        FontSources fonts = new FontSources(new SafeHttpClient(HttpPolicy.publicOnly())).setBase(source);
        com.nishiyu.enderframelib.core.EngineContext.current().updateHost(h -> h.withFontReader(fonts));
        CssParser.fontFaceCallback = css -> FontFaceRules.extractAndRegister(css, null);
        return fonts;
    }

    /**
     * {@code <video>} を再生する: クラスパスにある復号の口（デスクトップのモジュールの Java の分離器と OS のデコーダ。無ければ
     * 「再生できない」と描く）で開き、音は JDK の {@code javax.sound.sampled}（{@link JavaSoundSink}）で鳴らし、ページの
     * {@code Element#play}・{@code #pause} ほかの操作をビューの表から写す（M6i）。
     */
    static void playVideos(ImageProvider.Web images, StandaloneHost view) {
        images.videoSource(VideoDecoderBridge.adapt(VideoDecoderBridge.installed()))
                .audio(JavaSoundSink::new)
                .mediaControls(view.ui().interactionState().media());
    }

    /**
     * 画像の読み方。開いたのがローカルの HTML なら、そのディレクトリの下のファイルの画像を読む（相対パスはそこからの相対）。
     * それ以外はローカルのファイルを読まない（M6g ⑥・決定 BO）。
     */
    static ImageProvider.Web imagesFor(String source) {
        if (source.isEmpty() || "about:blank".equalsIgnoreCase(source) || source.startsWith("http://") || source.startsWith("https://")) {
            return ImageProvider.web();
        }
        Path dir = Path.of(source).toAbsolutePath().getParent();
        return dir == null ? ImageProvider.web() : ImageProvider.web(dir);
    }

    static String load(String source) throws Exception {
        if ("about:blank".equalsIgnoreCase(source) || source.isEmpty()) {
            return "";
        }
        if (source.startsWith("http://") || source.startsWith("https://")) {
            HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(10)).build();
            HttpResponse<String> res = client.send(HttpRequest.newBuilder(URI.create(source))
                            .timeout(Duration.ofSeconds(20)).header("User-Agent", "EnderFrameLib").GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return res.body();
        }
        return Files.readString(Path.of(source), StandardCharsets.UTF_8);
    }

    /**
     * 印字キーの表示名の不変の表（GLFW の {@code glfwGetKeyName}。キーボードの配列に依る）。GLFW はメインのスレッドでしか呼べないので、
     * 窓のスレッドで 1 度だけ引いて表にし、論理のスレッドはその表を読む（計画書 §3.8 M6c ①。旧 {@code Keys.nameProvider} の static をやめた）。
     */
    static java.util.function.IntFunction<String> glfwKeyNames() {
        String[] names = new String[GLFW.GLFW_KEY_LAST + 1];
        for (int k = GLFW.GLFW_KEY_SPACE; k <= GLFW.GLFW_KEY_LAST; k++) names[k] = GLFW.glfwGetKeyName(k, 0);
        return code -> code >= 0 && code < names.length ? names[code] : null;
    }

    private static void run(String html, int w, int h, boolean resizable, FontSources fonts, ImageProvider.Web images,
                            java.util.function.Consumer<StandaloneHost> setup) {
        try (GlRenderBackend gl = LwjglGl.backend(w, h, 1f, true, "EnderFrameLib", resizable)) {
            // 論理の側（DOM・入力・レイアウト・シーン）はワーカーで動かし、この窓のスレッドは確定したフレームを描くだけ（M3f-6。計画書 §3.5c）
            StandaloneHost view = new StandaloneHost(html, w, h, com.nishiyu.enderframelib.core.text.font.SystemFonts.system(),
                    LogicLoop.worker("enderframe-logic")).images(images);
            gl.images(images).clearColor(0xFFFFFFFF);
            playVideos(images, view);
            view.post(() -> setup.accept(view));
            long window = gl.windowHandle();
            view.input().keyNames(glfwKeyNames()); // 印字キーの表示名は GLFW（配列依存）に聞く。この窓のビューだけの表
            view.setClipboard(new TextEditing.Clipboard() {
                @Override
                public String get() {
                    String text = GLFW.glfwGetClipboardString(window);
                    return text != null ? text : "";
                }

                @Override
                public void set(String text) {
                    GLFW.glfwSetClipboardString(window, text);
                }
            });

            GLFW.glfwSetFramebufferSizeCallback(window, (win, fbW, fbH) -> {
                if (fbW > 0 && fbH > 0) {
                    gl.resize(fbW, fbH);
                    view.resize(fbW, fbH);
                    if (view.frame(System.currentTimeMillis(), gl, true)) {
                        gl.present();
                    }
                }
            });

            // Windows は窓の移動・リサイズ中、メッセージループを OS が握り glfwPollEvents から戻らない。メイン側の描画ループが
            // 止まって見える（アニメーションが固まる）ので、移動・再描画要求のコールバックの中でも 1 フレーム進めて描く。
            // 動かしている間はマウスの動きのたびに呼ばれる（止めたままにすると、OS が戻すまで止まる）
            long[] lastDragFrame = {0};
            Runnable drawNow = () -> {
                long now = System.currentTimeMillis();
                if (now - lastDragFrame[0] < 8) return;
                lastDragFrame[0] = now;
                if (view.frame(now, gl, true)) gl.present();
            };
            GLFW.glfwSetWindowPosCallback(window, (win, x, y) -> drawNow.run());
            GLFW.glfwSetWindowRefreshCallback(window, win -> drawNow.run());

            GLFW.glfwSetCursorPosCallback(window, (win, x, y) -> {
                int[] ww = new int[1], wh = new int[1];
                GLFW.glfwGetWindowSize(win, ww, wh);
                int curW = view.width();
                int curH = view.height();
                view.mouseMove(x * curW / Math.max(1, ww[0]), y * curH / Math.max(1, wh[0]));
            });
            GLFW.glfwSetCursorEnterCallback(window, (win, entered) -> {
                if (!entered) view.mouseLeave();
            });
            GLFW.glfwSetMouseButtonCallback(window, (win, button, action, mods) -> {
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) view.mouseButton(action == GLFW.GLFW_PRESS);
            });
            GLFW.glfwSetScrollCallback(window, (win, dx, dy) -> view.scroll(dx, dy));
            GLFW.glfwSetKeyCallback(window, (win, key, scancode, action, mods) -> {
                if (action == GLFW.GLFW_RELEASE) view.keyUp(key, mods);
                else view.keyDown(key, mods); // 押下と、押しっぱなしの繰り返し
            });
            GLFW.glfwSetCharCallback(window, (win, codePoint) -> view.charTyped(codePoint));

            int seenImages = -1;
            boolean first = true;
            while (!gl.shouldClose()) {
                gl.pollEvents();
                int done = images.fetcher().completedCount();
                if (done != seenImages || images.hasAnimation()) {
                    seenImages = done;
                    view.invalidate();
                }
                if (fonts.consumeLoaded()) {
                    view.post(FontFaceRules::reloadOutlineFonts); // 書体の登録はレイアウトが読むので論理のスレッドで替える
                    view.fontsChanged();
                }
                if (view.frame(System.currentTimeMillis(), gl, first) || first) {
                    gl.present();
                    first = false;
                } else {
                    try {
                        Thread.sleep(8);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            view.close(); // 文書を閉じ、論理のワーカーを止める
        } finally {
            images.close();
            fonts.close();
        }
    }
}
