package io.github.bulixengine.desktop.wayland;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;
import io.github.bulixengine.desktop.wayland.keyboard.Xkb;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.platform.window.KeyCodes;

import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowState;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Wayland の窓をコンポジタ（CI と ci-linux はヘッドレスの Weston。{@code scripts/continuous-integration/wayland-headless.sh}）に開き、窓の口の出来事への写し方を
 * 確かめる（BX-258 ①）。ヘッドレスの Weston には入力の機器が無い（席が無い）ので、ポインタとキーボードの出来事は引数の配列を組み立てて
 * 席の受け手へ渡す（キーボードの配列は名前 {@code us} から作る）。押しっぱなしの繰り返しは {@link Clock.Manual} で進める。
 */
@EnabledOnOs(OS.LINUX)
class WaylandWindowTest {
    private final Clock.Manual clock = new Clock.Manual();
    private WaylandWindowSystem system;
    private Arena arena;

    @BeforeEach
    void compositor() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
        system = new WaylandWindowSystem(null, clock::nanos);
        arena = Arena.ofConfined();
    }

    @AfterEach
    void close() {
        if (system != null) system.close();
        if (arena != null) arena.close();
    }

    /** 届いた出来事を文字にして溜める受け手。 */
    static final class Recorder implements WindowEvents {
        final List<String> log = new ArrayList<>();

        @Override public void mouseMoved(double x, double y, int mods) { log.add("move " + x + "," + y + held(mods)); }
        @Override public void mouseLeft() { log.add("leave"); }
        @Override public void mouseButton(int button, boolean down, int mods) { log.add("button " + button + (down ? " down" : " up") + held(mods)); }
        @Override public void wheel(double dx, double dy, int mods) { log.add("wheel " + dx + "," + dy + held(mods)); }
        /** 修飾キーを押していれば末尾に付ける。 */
        private static String held(int mods) { return mods == 0 ? "" : " mods=" + mods; }
        @Override public void key(int key, int mods, boolean down) { log.add("key " + key + " " + mods + (down ? " down" : " up")); }
        @Override public void character(int cp) { log.add("char " + new String(Character.toChars(cp))); }
        @Override public void resized(int w, int h) { log.add("resized " + w + "x" + h); }
        @Override public void scaleChanged(float s) { log.add("scale " + s); }
        @Override public void displayStateChanged(WindowState.DisplayState s) { log.add("state " + s); }
        @Override public void focusChanged(boolean f) { log.add("focus " + f); }
    }

    private static WindowSpec spec() {
        // 枠なし: 窓の面がそのまま中身（自前の枠は WaylandFrameTest）
        return WindowSpec.of("wayland-test", 160, 100).render(WindowSpec.Render.SOFTWARE).decorated(false);
    }

    /** {@code union wl_argument} の配列（整数・番地はそのまま、固定小数は {@link #fx}）。 */
    private MemorySegment args(long... values) {
        MemorySegment s = arena.allocate(8L * Math.max(1, values.length), 8);
        for (int i = 0; i < values.length; i++) s.set(JAVA_LONG, 8L * i, values[i]);
        return s;
    }

    private static long fx(double v) {
        return Math.round(v * 256.0);
    }

    private void pointer(int opcode, long... values) {
        system.seat().onPointer(0L, opcode, new WlEvent().at(WlProtocol.WL_POINTER.event(opcode), args(values).address()));
    }

    private void keyboard(int opcode, long... values) throws Throwable {
        system.seat().onKeyboard(0L, opcode, new WlEvent().at(WlProtocol.WL_KEYBOARD.event(opcode), args(values).address()));
    }

    @Test
    void opensAToplevelAndBindsTheGlobals() {
        WaylandWindow w = (WaylandWindow) system.open(spec(), new Recorder());
        assertTrue(system.globals().advertised.containsKey("xdg_wm_base"), system.globals().advertised.toString());
        int s = w.bufferScale();
        assertEquals(160 * s, w.pixelWidth(), "窓の中は CSS px × 倍率の画素");
        assertEquals(100 * s, w.pixelHeight());
        assertEquals(s, w.contentScale());
        assertFalse(w.closeRequested());
        system.connection().roundtrip();
        system.connection().checkError();
        w.close();
        assertTrue(system.windows().isEmpty());
        system.connection().roundtrip(); // 壊した物の後にも誤りが無い
        system.connection().checkError();
    }

    @Test
    void theLockedPointerSendsRelativeMotion() {
        List<String> moves = new ArrayList<>();
        WaylandWindow w = (WaylandWindow) system.open(spec(), new WindowEvents() {
            @Override public void mouseMovedBy(double dx, double dy, int mods) { moves.add(dx + "," + dy); }
            @Override public void mouseMoved(double x, double y, int mods) { moves.add("at " + x + "," + y); }
            @Override public void pointerLockLost() { moves.add("lost"); }
        });
        assertNotEquals(0L, system.globals().relativePointerManager, system.globals().advertised.toString());
        assertNotEquals(0L, system.globals().pointerConstraints);
        deliver(w.surface(), WlProtocol.WL_SURFACE_EV_PREFERRED_BUFFER_SCALE, 2);
        assertFalse(w.pointerLock(true), "ポインタが窓に無い");
        assumeTrue(system.globals().seat != 0L, "席が無い（ヘッドレスの Weston）。WSLg のコンポジタで回す");
        pointer(WlProtocol.WL_POINTER_EV_ENTER, 7, w.surface(), fx(10.5), fx(20));
        assertTrue(w.pointerLock(true));
        moves.clear();
        pointer(WlProtocol.WL_POINTER_EV_MOTION, 0, fx(30), fx(40)); // 留める前に届いた絶対の移動は、相対の移動と二重になる
        system.connection().roundtrip();
        system.connection().checkError(); // 要求の引数をコンポジタが受け取った
        system.seat().onRelative(0L, WlProtocol.ZWP_RELATIVE_POINTER_V1_EV_RELATIVE_MOTION, new WlEvent().at(
                WlProtocol.ZWP_RELATIVE_POINTER_V1.event(WlProtocol.ZWP_RELATIVE_POINTER_V1_EV_RELATIVE_MOTION),
                args(0, 0, fx(3.5), fx(-2), fx(3), fx(-2)).address()));
        assertEquals(List.of("7.0,-4.0"), moves);
        system.seat().onLocked(0L, WlProtocol.ZWP_LOCKED_POINTER_V1_EV_UNLOCKED, null); // コンポジタが解いた
        assertEquals(List.of("7.0,-4.0", "lost"), moves);
        assertFalse(w.pointerLock(false));
        assertTrue(w.pointerLock(true), "もう 1 度捕捉できる");
        pointer(WlProtocol.WL_POINTER_EV_LEAVE, 11, w.surface());
        assertEquals("lost", moves.getLast(), "留まらずに窓を出た");
        assertFalse(w.pointerLock(false));
        w.close();
        system.connection().roundtrip();
        system.connection().checkError();
    }

    @Test
    void pointerEventsBecomeWindowPixelsAndButtons() {
        Recorder r = new Recorder();
        WaylandWindow w = (WaylandWindow) system.open(spec(), r);
        deliver(w.surface(), WlProtocol.WL_SURFACE_EV_PREFERRED_BUFFER_SCALE, 2); // 倍率の掛かった画面（画素 = 面の座標 × 2）
        int s = w.bufferScale();
        assertEquals(2, s);
        r.log.clear();
        pointer(WlProtocol.WL_POINTER_EV_ENTER, 7, w.surface(), fx(10.5), fx(20));
        pointer(WlProtocol.WL_POINTER_EV_MOTION, 0, fx(30), fx(40.25));
        pointer(WlProtocol.WL_POINTER_EV_BUTTON, 8, 0, WaylandSeat.BTN_LEFT, 1);
        pointer(WlProtocol.WL_POINTER_EV_BUTTON, 9, 0, WaylandSeat.BTN_LEFT, 0);
        pointer(WlProtocol.WL_POINTER_EV_BUTTON, 10, 0, WaylandSeat.BTN_RIGHT, 1);
        pointer(WlProtocol.WL_POINTER_EV_AXIS_VALUE120, WlProtocol.WL_POINTER_AXIS_VERTICAL_SCROLL, 240); // 下へ 2 ノッチ
        pointer(WlProtocol.WL_POINTER_EV_AXIS, 0, WlProtocol.WL_POINTER_AXIS_VERTICAL_SCROLL, fx(30));
        pointer(WlProtocol.WL_POINTER_EV_FRAME);
        pointer(WlProtocol.WL_POINTER_EV_AXIS, 0, WlProtocol.WL_POINTER_AXIS_HORIZONTAL_SCROLL, fx(-15)); // ノッチの無い指の動き
        pointer(WlProtocol.WL_POINTER_EV_FRAME);
        pointer(WlProtocol.WL_POINTER_EV_LEAVE, 11, w.surface());
        assertEquals(List.of("move " + 10.5 * s + "," + 20.0 * s, "move " + 30.0 * s + "," + 40.25 * s, "button 0 down", "button 0 up",
                "button 1 down", "wheel -0.0,-2.0", "wheel 1.5,-0.0", "leave"), r.log);
        assertEquals(10, system.seat().buttonSerial(), "窓の移動に使う押下の番号（最後の押下）");
        pointer(WlProtocol.WL_POINTER_EV_MOTION, 0, fx(1), fx(1));
        assertEquals(8, r.log.size(), "窓の外へ出た後の移動は送らない");
    }

    /** ポインタの出来事は、その時に押している修飾キーを運ぶ（BX-373。Ctrl＋クリック・Ctrl＋ホイール）。 */
    @Test
    void pointerEventsCarryTheHeldModifiers() throws Throwable {
        Recorder r = new Recorder();
        WaylandWindow w = (WaylandWindow) system.open(spec(), r);
        int s = w.bufferScale();
        system.seat().useKeymap(Xkb.fromLayout(WaylandHandles.SHARED, "us"));
        keyboard(WlProtocol.WL_KEYBOARD_EV_ENTER, 1, w.surface(), 0L);
        keyboard(WlProtocol.WL_KEYBOARD_EV_MODIFIERS, 2, 4, 0, 0, 0); // Ctrl を押した
        r.log.clear();
        pointer(WlProtocol.WL_POINTER_EV_ENTER, 7, w.surface(), fx(10), fx(20));
        pointer(WlProtocol.WL_POINTER_EV_BUTTON, 8, 0, WaylandSeat.BTN_LEFT, 1);
        pointer(WlProtocol.WL_POINTER_EV_AXIS_VALUE120, WlProtocol.WL_POINTER_AXIS_VERTICAL_SCROLL, 120);
        pointer(WlProtocol.WL_POINTER_EV_FRAME);
        keyboard(WlProtocol.WL_KEYBOARD_EV_MODIFIERS, 9, 0, 0, 0, 0);
        pointer(WlProtocol.WL_POINTER_EV_BUTTON, 10, 0, WaylandSeat.BTN_LEFT, 0);
        assertEquals(List.of("move " + 10.0 * s + "," + 20.0 * s + " mods=2", "button 0 down mods=2", "wheel -0.0,-1.0 mods=2", "button 0 up"), r.log);
    }

    @Test
    void keysCharactersModifiersAndRepeat() throws Throwable {
        Recorder r = new Recorder();
        WaylandWindow w = (WaylandWindow) system.open(spec(), r);
        system.seat().useKeymap(Xkb.fromLayout(WaylandHandles.SHARED, "us"));
        assertEquals("a", w.keyNames().apply('A'), "印字キーの名前は配列から（修飾なし）");
        assertEquals("1", w.keyNames().apply('1'));
        assertNull(w.keyNames().apply(KeyCodes.ENTER));
        keyboard(WlProtocol.WL_KEYBOARD_EV_REPEAT_INFO, 25, 500);
        keyboard(WlProtocol.WL_KEYBOARD_EV_ENTER, 1, w.surface(), 0L);
        r.log.clear();
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 2, 0, 35, 1); // h
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 3, 0, 35, 0);
        keyboard(WlProtocol.WL_KEYBOARD_EV_MODIFIERS, 4, 1, 0, 0, 0); // Shift を押した
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 5, 0, 35, 1);
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 6, 0, 35, 0);
        keyboard(WlProtocol.WL_KEYBOARD_EV_MODIFIERS, 7, 0, 0, 0, 0);
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 8, 0, 28, 1); // Enter（文字は送らない）
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 9, 0, 28, 0);
        assertEquals(List.of("key 72 0 down", "char h", "key 72 0 up", "key 72 1 down", "char H", "key 72 1 up",
                "key 257 0 down", "key 257 0 up"), r.log);

        r.log.clear();
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 10, 0, 30, 1); // a を押したまま
        assertEquals(500, system.seat().untilRepeatMs(), "遅れの後に繰り返す");
        clock.advanceMillis(499);
        system.pollEvents();
        assertEquals(List.of("key 65 0 down", "char a"), r.log, "遅れの前は繰り返さない");
        clock.advanceMillis(1);
        system.pollEvents();
        clock.advanceMillis(40); // 25 回/秒
        system.pollEvents();
        assertEquals(List.of("key 65 0 down", "char a", "key 65 0 down", "char a", "key 65 0 down", "char a"), r.log);
        clock.advanceMillis(10_000); // 遅れて呼ばれても 1 度だけ
        system.pollEvents();
        assertEquals(8, r.log.size());
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 11, 0, 30, 0);
        clock.advanceMillis(1_000);
        system.pollEvents();
        assertEquals("key 65 0 up", r.log.get(r.log.size() - 1), "離したら繰り返さない");
        assertEquals(Long.MAX_VALUE, system.seat().untilRepeatMs());

        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 12, 0, 42, 1); // Shift は繰り返さない
        assertEquals(Long.MAX_VALUE, system.seat().untilRepeatMs());
        keyboard(WlProtocol.WL_KEYBOARD_EV_LEAVE, 13, w.surface());
        r.log.clear();
        keyboard(WlProtocol.WL_KEYBOARD_EV_KEY, 14, 0, 30, 1);
        assertTrue(r.log.isEmpty(), "フォーカスの無い間のキーは送らない");
    }

    @Test
    void maximizeAndRestoreFollowTheCompositor() {
        Recorder r = new Recorder();
        lastLog = r.log;
        WaylandWindow w = (WaylandWindow) system.open(spec(), r);
        int s = w.bufferScale();
        TestWindowRenderer.open(w.target(), 160, 100, s).present(); // バッファを渡して窓を出す（出ていない窓は最大化されない）
        w.perform(io.github.bulixengine.platform.window.PlatformWindow.Command.MAXIMIZE);
        waitFor(() -> r.log.contains("state MAXIMIZED"));
        assertTrue(w.pixelWidth() > 160 * s, "最大化で画面の大きさになる: " + w.pixelWidth());
        assertTrue(r.log.contains("resized " + w.pixelWidth() + "x" + w.pixelHeight()), r.log.toString());
        draw(w); // 受け手（WindowedView）は resized の中で新しい大きさを描いて commit する。コンポジタは次の configure をその後に送る
        w.perform(io.github.bulixengine.platform.window.PlatformWindow.Command.RESTORE);
        waitFor(() -> r.log.contains("state NORMAL"));
        waitFor(() -> w.pixelWidth() == 160 * s);
        draw(w);
        assertEquals(100 * s, w.pixelHeight(), "元の大きさに戻る");
        w.perform(io.github.bulixengine.platform.window.PlatformWindow.Command.CLOSE);
        assertTrue(w.closeRequested(), "閉じるは閉じる求めの印");
        system.connection().checkError();
    }

    @Test
    void preferredScaleRescalesTheBuffers() {
        Recorder r = new Recorder();
        WaylandWindow w = (WaylandWindow) system.open(spec(), r);
        r.log.clear();
        int before = w.bufferScale();
        int next = before + 1;
        system.connection().waitFor(0);
        deliver(w.surface(), WlProtocol.WL_SURFACE_EV_PREFERRED_BUFFER_SCALE, next);
        assertEquals(List.of("scale " + (float) next), r.log);
        assertEquals(160 * next, w.pixelWidth(), "CSS px は変わらず画素が増える");
        TestWindowRenderer renderer = TestWindowRenderer.open(w.target(), 160, 100, next); // 受け手（WindowedView）が倍率の知らせで行うこと
        assertEquals(160 * next, renderer.backend().pixmap().width());
        renderer.present();
        assertEquals(next, w.appliedScale(), "バッファの倍率をコンポジタへ渡した（渡さないと窓が倍の大きさに出る）");
        system.connection().roundtrip(); // バッファの大きさが倍率で割り切れ、set_buffer_scale を送った（誤りなら接続が切れる）
        system.connection().checkError();
    }


    /** 受け手がするように、窓の今の大きさで描画先を作り直して出す。 */
    private static void draw(WaylandWindow w) {
        int s = w.bufferScale();
        TestWindowRenderer.open(w.target(), w.pixelWidth() / s, w.pixelHeight() / s, s).present();
    }

    private void deliver(long proxy, int opcode, long... values) {
        try {
            system.connection().deliver(proxy, opcode, args(values).address());
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    /** コンポジタの答えを待つ（出来事が来るまで眠る。外のプロセスなので回数で区切る）。 */
    private List<String> lastLog = List.of();

    private void waitFor(java.util.function.BooleanSupplier done) {
        for (int i = 0; i < 100 && !done.getAsBoolean(); i++) system.waitEvents(50);
        assertTrue(done.getAsBoolean(), "コンポジタが答えない: " + lastLog);
    }

    /** BX-338: {@code wakeUp}（{@code eventfd}）はほかのスレッドから待ちを終わらせ、待つ前に呼んだ知らせも失わない。 */
    @Test
    void wakeUpEndsTheWaitFromAnotherThreadAndAnEarlyWakeIsNotLost() throws Exception {
        WaylandWindow w = (WaylandWindow) system.open(spec(), new Recorder());
        try {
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
        } finally {
            w.close();
        }
    }
}
