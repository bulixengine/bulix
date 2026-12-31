package io.github.bulixengine.desktop.win32;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;

import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓（FFM。BX-259 ①②）を確かめる: 窓へ積んだメッセージが窓の口の出来事に写ること（座標・ボタン・ホイールの向き・キー・
 * サロゲートの組・大きさ）と閉じる求めの印、出した画素が窓に出ること（窓の描き直しの経路で写す）、描画先が CPU であること、
 * クリップボードの往復、窓の系が配る・投げ直すこと、OS がループを握る間（窓の移動・メニュー）も拍が全ての窓へ届くこと。見えない窓で行う。
 */
class Win32WindowTest {
    private Win32WindowSystem system;

    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
        system = new Win32WindowSystem();
    }

    @AfterEach
    void closeSystem() {
        if (system != null) system.close();
    }

    private Win32Window open(int w, int h, boolean resizable, WindowEvents events) {
        // 窓のメッセージの写しを見る試験なので CPU の描画先（GL のコンテキストを作らない。GPU の描画先は Win32GlTest）
        return system.open(WindowSpec.of("test", w, h).resizable(resizable).visible(false).render(WindowSpec.Render.SOFTWARE), events);
    }

    /** 届いた出来事を文字にして並べる（ポインタが窓の外に居ることによる「出た」は除く）。 */
    private static final class Recorder implements WindowEvents {
        final List<String> log = new ArrayList<>();
        @Override public void mouseMoved(double x, double y, int mods) { log.add("move " + (int) x + "," + (int) y); }
        @Override public void mouseButton(int button, boolean down, int mods) { log.add((down ? "down " : "up ") + button); }
        @Override public void wheel(double dx, double dy, int mods) { log.add("wheel " + dx + "," + dy); }
        @Override public void key(int key, int mods, boolean down) { log.add((down ? "key " : "keyup ") + key); }
        @Override public void character(int cp) { log.add("char " + Integer.toHexString(cp)); }
        @Override public void resized(int w, int h) { log.add("size " + w + "x" + h); }
        @Override public void refresh() { log.add("refresh"); }
        @Override public void pulse() { log.add("pulse"); }
    }

    @Test
    void aWindowInTheBackgroundDoesNotTakeThePointer() {
        Recorder r = new Recorder();
        try (Win32Window w = open(200, 100, true, r)) {
            assertFalse(w.pointerLock(true), "前面でない窓は利用者のカーソルを奪わない");
            r.log.clear();
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(30, 40));
            system.pollEvents();
            assertTrue(r.log.contains("move 30,40"), r.log.toString());
        }
    }

    /** 本物のカーソルを動かすので、利用者の机では回さない（CI の windows だけ。手元では環境変数 {@code CI} を置いて回す）。 */
    @Test
    void aLockedPointerReportsItsDistanceFromTheCenterAndComesBack() throws Throwable {
        assumeTrue(System.getenv("CI") != null, "カーソルを動かす試験");
        List<String> moves = new ArrayList<>();
        WindowEvents events = new WindowEvents() {
            @Override public void mouseMovedBy(double dx, double dy, int mods) { moves.add((int) dx + "," + (int) dy); }
        };
        try (Win32Window w = open(200, 100, true, events); java.lang.foreign.Arena arena = java.lang.foreign.Arena.ofConfined()) {
            var at = arena.allocate(8, 4);
            assumeTrue((int) Win32.GetCursorPos.invokeExact(at.address()) != 0, "カーソルが無い");
            int homeX = at.get(java.lang.foreign.ValueLayout.JAVA_INT, 0), homeY = at.get(java.lang.foreign.ValueLayout.JAVA_INT, 4);
            Win32PointerLock lock = new Win32PointerLock(Win32Handles.SHARED, arena); // 裏のプロセスの窓は前面に出せないので、窓を通さずに部品を確かめる
            int[] size = new int[2];
            w.clientSize(size);
            assertTrue(lock.set(w.handle(), size, true));
            int midX, midY;
            try {
                int ok = (int) Win32.GetCursorPos.invokeExact(at.address());
                midX = at.get(java.lang.foreign.ValueLayout.JAVA_INT, 0);
                midY = at.get(java.lang.foreign.ValueLayout.JAVA_INT, 4);
                assertTrue(lock.moved(size[0] / 2, size[1] / 2, 0, events), "中央へ戻した知らせは飲み込む");
                assertTrue(lock.moved(size[0] / 2 + 7, size[1] / 2 - 4, 0, events));
                assertEquals(List.of("7,-4"), moves);
            } finally {
                assertFalse(lock.set(w.handle(), size, false));
            }
            int ok = (int) Win32.ScreenToClient.invokeExact(w.handle(), at.address());
            assertEquals(size[0] / 2, at.get(java.lang.foreign.ValueLayout.JAVA_INT, 0), "捕捉の間、カーソルは窓の中央（画面の " + midX + "," + midY + "）");
            assertEquals(size[1] / 2, at.get(java.lang.foreign.ValueLayout.JAVA_INT, 4));
            ok = (int) Win32.GetCursorPos.invokeExact(at.address());
            assertEquals(homeX, at.get(java.lang.foreign.ValueLayout.JAVA_INT, 0), 2, "カーソルは元の所へ戻る");
            assertEquals(homeY, at.get(java.lang.foreign.ValueLayout.JAVA_INT, 4), 2);
            assertFalse(lock.moved(3, 3, 0, events));
        }
    }

    @Test
    void postedMessagesBecomeEvents() {
        Recorder r = new Recorder();
        try (Win32Window w = open(200, 100, true, r)) {
            system.pollEvents();
            r.log.clear();
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_MOUSEMOVE, 0, Win32Capture.point(-5, 7));
            w.post(Win32.WM_LBUTTONDOWN, 1, Win32Capture.point(30, 40));
            w.post(Win32.WM_LBUTTONUP, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_RBUTTONDOWN, 2, Win32Capture.point(30, 40));
            w.post(Win32.WM_RBUTTONUP, 0, Win32Capture.point(30, 40));
            w.post(Win32.WM_MOUSEWHEEL, (long) (120 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_MOUSEWHEEL, (long) (-240 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_MOUSEHWHEEL, (long) (120 & 0xFFFF) << 16, 0);
            w.post(Win32.WM_KEYDOWN, 0x25, 1); // ←（文字にならないキー。TranslateMessage が文字を足さない）
            w.post(Win32.WM_KEYUP, 0x25, 0xC000_0001L);
            w.post(Win32.WM_KEYDOWN, 0xFF, 1); // 写せないキーは送らない
            w.post(Win32.WM_CHAR, 'x', 1);
            w.post(Win32.WM_CHAR, 0xD83D, 1); // 😀 のサロゲートの組
            w.post(Win32.WM_CHAR, 0xDE00, 1);
            w.post(Win32.WM_CHAR, 0x08, 1); // 制御文字は送らない
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(320, 240));
            w.post(Win32.WM_SIZE, 0, 0); // 最小化の 0 は送らない
            w.post(Win32.WM_MOVE, 0, 0); // 移動だけでは描かない（握る間の動きは拍が進める）
            assertFalse(w.closeRequested());
            w.post(Win32.WM_CLOSE, 0, 0);
            system.pollEvents();
            assertEquals(List.of("move 30,40", "move -5,7", "down 0", "up 0", "down 1", "up 1",
                    "wheel 0.0,1.0", "wheel 0.0,-2.0", "wheel -1.0,0.0", "key 263", "keyup 263",
                    "char 78", "char 1f600", "size 320x240"), r.log);
            assertTrue(w.closeRequested(), "閉じる求めは窓を壊さず印だけ付ける");
            assertNotEquals(0, w.handle());
        }
    }

    @Test
    void clientSizeIsTheRequestedCssSizeTimesTheScreenScale() {
        try (Win32Window w = open(321, 123, false, new WindowEvents() {})) {
            float scale = w.contentScale();
            assertEquals(Win32WindowChromeTest.dpiOf(w) / 96f, scale, "倍率は窓のある画面の DPI ÷ 96（Per-Monitor DPI v2）");
            assertEquals(Math.round(321 * scale), w.pixelWidth(), "枠を除いた窓の中が求めた CSS px に倍率を掛けた大きさ");
            assertEquals(Math.round(123 * scale), w.pixelHeight());
            assertEquals(PresentTarget.Kind.SOFTWARE, w.target().kind(), "求めた描画先は CPU");
        }
    }

    @Test
    void presentedPixelsReachTheWindow() {
        int width = 64, height = 32;
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) argb[y * width + x] = 0xFF000000 | (x < 32 ? 0xFF0000 : 0x0000FF) | (y < 16 ? 0 : 0x00FF00);
        }
        try (Win32Window w = open(width, height, false, new WindowEvents() {})) {
            w.present(argb, width, height);
            int[] got = Win32Capture.client(w, width, height);
            assertEquals(0xFF0000, got[0], "左上");
            assertEquals(0x0000FF, got[40], "右上");
            assertEquals(0xFFFF00, got[20 * width + 5], "左下（上下が逆にならない）");
            assertEquals(0x00FFFF, got[height * width - 1], "右下");
            w.present(new int[] {0xFF123456}, 1, 1);
            assertEquals(0x123456, Win32Capture.client(w, 1, 1)[0], "最後に出した画素で描き直す");
        }
    }

    @Test
    void clipboardRoundTripsUnicodeText() {
        try (Win32Window w = open(10, 10, false, new WindowEvents() {})) {
            var clip = w.clipboard();
            String before = clip.get();
            try {
                clip.set("クリップ😀 board");
                assertEquals("クリップ😀 board", clip.get());
                clip.set("");
                assertEquals("", clip.get());
            } finally {
                clip.set(before); // 作者のクリップボードを戻す
            }
        }
    }

    @Test
    void failuresInTheWindowProcedureAreRethrownByPoll() {
        WindowEvents throwing = new WindowEvents() {
            @Override public void character(int cp) { throw new IllegalStateException("from-callback"); }
        };
        try (Win32Window w = open(10, 10, false, throwing)) {
            w.post(Win32.WM_CHAR, 'q', 1);
            IllegalStateException e = assertThrows(IllegalStateException.class, system::pollEvents);
            assertEquals("from-callback", e.getMessage(), "upcall の中の例外は JVM を落とさず、配る側が投げ直す");
            system.pollEvents(); // 一度だけ投げる
        }
    }

    @Test
    void theSystemDispatchesToEveryWindowAndForgetsClosedOnes() {
        Recorder a = new Recorder(), b = new Recorder();
        Win32Window wa = open(50, 50, false, a), wb = open(60, 60, false, b);
        system.pollEvents();
        a.log.clear();
        b.log.clear();
        wa.post(Win32.WM_CHAR, 'a', 1);
        wb.post(Win32.WM_CHAR, 'b', 1);
        system.pollEvents();
        assertEquals(List.of("char 61"), a.log, "1 度の配りで窓ごとの出来事へ届く");
        assertEquals(List.of("char 62"), b.log);
        assertEquals(2, system.windows().size());
        wa.close();
        assertEquals(List.of(wb), system.windows(), "閉じた窓は系から外れる");
        wa.close(); // 二度閉じてよい
        system.close();
        assertTrue(system.windows().isEmpty(), "系を閉じると残りの窓も閉じる");
    }

    /** 拍が {@code n} 回届くまで配る（OS のタイマーを待つ。届かなければ落とす）。 */
    private void pollUntilPulses(Recorder r, int n) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (r.log.stream().filter("pulse"::equals).count() < n) {
            assertTrue(System.nanoTime() < deadline, "拍が届かない: " + r.log);
            system.waitEvents(50);
            system.pollEvents();
        }
    }

    @Test
    void pulsesReachEveryWindowOnlyWhileTheOsHoldsTheLoop() {
        Recorder a = new Recorder(), b = new Recorder();
        try (Win32Window wa = open(50, 50, true, a); Win32Window wb = open(60, 60, true, b)) {
            system.pollEvents();
            a.log.clear();
            b.log.clear();
            wa.post(Win32.WM_ENTERSIZEMOVE, 0, 0);
            pollUntilPulses(a, 2);
            pollUntilPulses(b, 2); // 動かしている窓の他の窓の動きも止めない
            wa.post(Win32.WM_EXITSIZEMOVE, 0, 0);
            system.pollEvents();
            a.log.clear();
            b.log.clear();
            for (int i = 0; i < 3; i++) {
                system.waitEvents(30);
                system.pollEvents();
            }
            assertEquals(List.of(), a.log, "ループを出たら拍を止める（主ループが回る）");
            assertEquals(List.of(), b.log);
        }
    }

    @Test
    void pulsesKeepComingInsideTheOsModalLoop() {
        // 窓のメニューのループ（Alt を離したときの SC_KEYMENU）を本当に回す。DefWindowProc が返るまで主ループは回らない
        int[] pulses = new int[1];
        Win32Window[] self = new Win32Window[1];
        WindowEvents events = new WindowEvents() {
            @Override public void pulse() {
                if (++pulses[0] == 3) self[0].post(Win32.WM_KEYDOWN, Win32.VK_ESCAPE, 1); // ループを抜ける
            }
        };
        // 見えない窓はループに入らないので、この試験だけ小さな窓を見せる
        try (Win32Window w = system.open(WindowSpec.of("test", 80, 40).visible(true).render(WindowSpec.Render.SOFTWARE), events)) {
            self[0] = w;
            system.pollEvents();
            // メニューのループは手前の窓でだけ動く（手前に無い窓へ SC_KEYMENU を送ると、拍の来ないまま押されるまで待つ）。Windows は裏の
            // プロセス（Gradle の試験の JVM）が窓を手前に出すのを断ることがあるので、出せなければ前提が満たせないとして飛ばす
            assumeTrue(bringToFront(w.handle()), "窓を手前に出せない（裏のプロセスからは OS が断る。手前で回す環境でだけ確かめる）");
            long start = System.nanoTime();
            w.post(Win32.WM_SYSCOMMAND, Win32.SC_KEYMENU, 0);
            system.pollEvents();
            assertTrue(pulses[0] >= 3, "OS が握るループの中でも拍が届く: " + pulses[0]);
            assertTrue(System.nanoTime() - start < 5_000_000_000L);
            int after = pulses[0];
            for (int i = 0; i < 3; i++) {
                system.waitEvents(30);
                system.pollEvents();
            }
            assertEquals(after, pulses[0], "ループを出たら拍を止める");
        }
    }

    /**
     * user32 の手前の窓の関数（試験だけ）。初めて使うときに読む: 試験のクラスの static の欄で読むと、Windows でない OS ではクラスの初期化が
     * 失敗し、{@code assumeTrue} で飛ばす前に全ての試験が落ちる。
     */
    private static final class Foreground {
        static final java.lang.foreign.SymbolLookup USER32 =
                java.lang.foreign.SymbolLookup.libraryLookup("user32", java.lang.foreign.Arena.global());
        static final java.lang.invoke.MethodHandle SET = java.lang.foreign.Linker.nativeLinker().downcallHandle(
                USER32.find("SetForegroundWindow").orElseThrow(),
                java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_LONG));
        static final java.lang.invoke.MethodHandle GET = java.lang.foreign.Linker.nativeLinker().downcallHandle(
                USER32.find("GetForegroundWindow").orElseThrow(), java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_LONG));
    }

    /** 窓を手前に出すよう頼み、手前に来たか（試験だけ）。 */
    private static boolean bringToFront(long hwnd) {
        try {
            int ignored = (int) Foreground.SET.invokeExact(hwnd);
            return (long) Foreground.GET.invokeExact() == hwnd;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /**
     * BX-338: {@code wakeUp} はほかのスレッドから待ちを終わらせ、待つ前に呼んだ知らせも失わない（論理のスレッドが仕事を片付けた・画像が
     * 届いた知らせで、眠っている窓を起こす）。待ちの上限は 30 秒で、知らせで戻れば上限よりずっと早い。
     */
    @Test
    void wakeUpEndsTheWaitFromAnotherThreadAndAnEarlyWakeIsNotLost() throws Exception {
        try (Win32Window w = open(80, 60, false, new Recorder())) {
            system.pollEvents();
            system.wakeUp(); // 待つ前の知らせ: 次の待ちがすぐ戻る
            long t0 = System.nanoTime();
            system.waitEvents(30_000);
            assertTrue((System.nanoTime() - t0) / 1_000_000 < 20_000, "待つ前の知らせで待ちが戻る");
            system.pollEvents();
            Thread waker = new Thread(system::wakeUp, "wake-test");
            long t1 = System.nanoTime();
            waker.start();
            system.waitEvents(30_000);
            waker.join();
            assertTrue((System.nanoTime() - t1) / 1_000_000 < 20_000, "ほかのスレッドの知らせで待ちが戻る");
        }
    }
}
