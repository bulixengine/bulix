package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.FontSources;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.EngineRuntime;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.host.WindowOpening;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.media.AudioOutput;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 窓・ビュー・取得の口の寿命（BX-389）: 窓の系と窓の呼び出しを 1 つずつ失敗させ、どの位置で失敗しても、窓・文書・窓の系を 1 度ずつ閉じる。
 * 閉じた後の取得の口は、何も始めない。
 */
class HostFailureInjectionTest {
    private static final String PAGE = "<body style='margin:0'><div style='width:10px;height:10px;background:#f00'></div></body>";

    /** 失敗を注入できる窓の系（窓の中身は {@link FakeWindowSystem}）。{@code only} を渡すと、その名前の呼び出しの 1 度目だけを失敗させる。 */
    private static final class FaultyWindows implements WindowSystem {
        private final Faults faults;
        private final FakeWindowSystem real;
        private final int id;
        private String only;

        FaultyWindows(Faults faults, FakeWindowSystem real, String only) {
            this.faults = faults;
            this.real = real;
            this.only = only;
            this.id = faults.made("窓の系");
        }

        private void step(String call) {
            if (only == null) {
                if (faults.failAt >= 0) faults.step(call);
            } else if (only.equals(call)) {
                only = "";
                throw new Faults.Injected(call);
            }
        }

        @Override public String name() { return "faulty"; }

        @Override public boolean available() { return true; }

        @Override
        public PlatformWindow open(WindowSpec spec, WindowEvents events) {
            step("open");
            int window = faults.made("窓");
            PlatformWindow w = real.open(spec, events);
            return (PlatformWindow) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{PlatformWindow.class}, (proxy, method, args) -> {
                if (method.getName().equals("close")) {
                    faults.gone("窓", window);
                    w.close();
                    step("窓を閉じる");
                    return null;
                }
                step(method.getName());
                try {
                    return method.invoke(w, args);
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }

        @Override
        public void pollEvents() {
            step("pollEvents");
            real.pollEvents();
        }

        @Override
        public void waitEvents(long timeoutMs) {
            step("waitEvents");
            real.waitEvents(timeoutMs);
        }

        @Override
        public void close() {
            faults.gone("窓の系", id);
            step("系を閉じる");
        }
    }

    @Test
    void everyCallOfTheWindowsMayFail() {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private final Clock.Manual clock = new Clock.Manual();
            private final FakeWindowSystem real = new FakeWindowSystem(clock);
            private final WindowApp app = new WindowApp(new FaultyWindows(faults, real, null), clock);

            private StandaloneHost host() {
                StandaloneHost h = new StandaloneHost(PAGE, 40, 30);
                int document = faults.made("文書");
                h.onDocumentClosed(() -> faults.gone("文書", document));
                return h;
            }

            private WindowSpec spec() {
                return WindowSpec.of("faults", 40, 30).visible(false);
            }

            @Override
            protected void live() {
                app.open(spec(), host(), null);
                app.open(spec(), host(), null);
                app.step();
                real.opened.get(1).resizeTo(60, 40);
                app.step();
                real.opened.get(0).requestClose();
                app.step();
                assertEquals(1, app.windows().size());
                app.close();
            }

            @Override
            protected void after(String when) {
                try {
                    app.close();
                } catch (Faults.Injected later) { // 閉じる途中の失敗は、残りを閉じてから投げる
                    app.close();
                }
                app.close();
                assertEquals(0, app.windows().size());
                faults.failAt = -1; // 閉じた後の呼び出しは、失敗を混ぜずに見る
                assertThrows(IllegalStateException.class, () -> app.open(spec(), host(), null), "閉じた後は開かない（渡した物は閉じる）");
            }
        }) > 30);
    }

    /** 公開のビューを窓に出す口: 窓の系のどの呼び出しが投げても、窓・窓の系・ビューを 1 度ずつ閉じる。 */
    @Test
    void aFailingWindowSystemClosesTheViewItWasShowing() {
        for (String call : List.of("open", "pixelWidth", "keyNames", "clipboard", "pollEvents", "waitEvents", "窓を閉じる", "系を閉じる")) {
            Faults faults = new Faults();
            faults.failAt = -1; // 呼び出しの数では失敗させない
            FakeWindowSystem real = new FakeWindowSystem(new Clock.Manual());
            real.onWait = () -> {
                FakeWindowSystem.FakeWindow w = real.opened.get(0);
                if (w.presents() > 0) w.requestClose();
            };
            int view = faults.made("ビュー");
            Faults.Injected e = assertThrows(Faults.Injected.class, () -> WindowOpening.open(
                    BulixEngine.html(PAGE).size(40, 30).lifecycleListener(new ViewLifecycleListener() {
                        @Override public void onClosed() { faults.gone("ビュー", view); }
                    }), v -> { },
                    (engine, spec, setup) -> ViewWindow.open(new FaultyWindows(faults, real, call), real.clock, (EngineRuntime) engine, spec, setup)), call);
            assertEquals(call, e.getMessage());
            faults.assertNothingLeft(call);
        }
    }

    /** 音の出口の 1 つが閉じる途中で投げても、残りの動画と出口を閉じる。閉じた後は開き直さない。 */
    @Test
    void oneFailingAudioOutputDoesNotKeepTheOtherVideosOpen() {
        Faults faults = new Faults();
        ImageProvider.Web images = new ImageProvider.Web(false);
        images.videoSource(videos(faults), Runnable::run).audio(item -> () -> output(faults));
        StandaloneHost host = new StandaloneHost("<video src='http://a.test/1.mp4' style='width:8px;height:8px'></video>"
                + "<video src='http://a.test/2.mp4' style='width:8px;height:8px'></video>", 40, 30).images(images);
        SoftwareRenderBackend cpu = new SoftwareRenderBackend(40, 30, 1f).images(images);
        for (int i = 0; i < 3; i++) host.frame(16 * i, cpu, true);
        assertEquals(4, faults.left(), "流れ 2 つと出口 2 つ");
        assertThrows(IllegalStateException.class, images::close);
        faults.assertNothingLeft("画像の口を閉じた");
        images.close();
        host.frame(64, cpu, true);
        faults.assertNothingLeft("閉じた後に描いても開き直さない");
        host.close();
    }

    private static VideoSource videos(Faults faults) {
        return new VideoSource() {
            @Override
            public VideoFeed open(String src) {
                int id = faults.made("流れ");
                return new VideoFeed() {
                    @Override public int width() { return 4; }
                    @Override public int height() { return 4; }
                    @Override public boolean readFrame(int[] argb) { return true; }
                    @Override public boolean hasAudio() { return true; }
                    @Override public int audioSampleRate() { return 48000; }
                    @Override public int audioChannels() { return 2; }
                    @Override public int readAudio(ByteBuffer dst, int maxBytes) { return 0; }
                    @Override public void clearAudio() { }
                    @Override public void setLoop(boolean loop) { }
                    @Override public void close() { faults.gone("流れ", id); }
                };
            }

            @Override public boolean supported() { return true; }
        };
    }

    private static AudioOutput output(Faults faults) {
        int id = faults.made("出口");
        return new AudioOutput() {
            @Override public boolean open(int sampleRate, int channels) { return true; }
            @Override public int available() { return 0; }
            @Override public int write(byte[] pcm, int off, int len) { return len; }
            @Override public void pause(boolean paused) { }
            @Override public void flush() { }

            @Override
            public void close() {
                faults.gone("出口", id);
                throw new IllegalStateException("閉じられない");
            }
        };
    }

    /** 不具合: 閉じた取得の口に聞くと投げ、取得中の数が戻らなかった。 */
    @Test
    void aClosedImageFetcherStartsNothing() {
        ImageProvider.Web images = new ImageProvider.Web(true);
        images.close();
        images.close();
        for (int i = 0; i < 2; i++) {
            assertNull(images.load("http://127.0.0.1:1/a.png", 1, 1));
            assertNull(images.load("data:image/png;base64,AAAA", 1, 1));
        }
        assertEquals(0, images.fetcher().pending());
        assertTrue(images.fetcher().awaitLocal(), "復号も始めない（待つものが無い）");
    }

    /** 不具合: 閉じた書体の出所に聞くと、取得のスレッドの池を作り直して残した。 */
    @Test
    void aClosedFontSourceStartsNoThreads() throws Exception {
        FontSources fonts = new FontSources(new SafeHttpClient(NetworkPolicy.permissive()));
        fonts.close();
        fonts.close();
        assertNull(fonts.read("http://127.0.0.1:1/a.ttf"));
        assertEquals(0, fonts.pending());
        assertFalse(fonts.hasLoaded());
    }
}
