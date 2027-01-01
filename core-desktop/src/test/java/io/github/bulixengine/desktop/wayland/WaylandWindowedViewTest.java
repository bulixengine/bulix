package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.desktop.wayland.keyboard.Xkb;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlInterface;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowState;
import io.github.bulixengine.platform.window.WindowSystem;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Wayland の窓を窓の口で通しで確かめる（BX-258 ①）: 描いたフレームが {@code wl_shm} のバッファで窓に出て、席の出来事がビューの入力になり
 * （クリック・文字・キーの DOM の名前）、頁の Java の口（{@code WindowControls}）の最大化がコンポジタの configure で描画先とビューの大きさに
 * なり、閉じる求めで回しが終わる。コンポジタは CI と ci-linux ではヘッドレスの Weston（{@code scripts/continuous-integration/wayland-headless.sh}）。
 */
@EnabledOnOs(OS.LINUX)
class WaylandWindowedViewTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<input id='field' type='text' style='position:absolute;left:0;top:50px;width:120px;height:20px'>"
            + "</body></html>";

    @BeforeEach
    void compositor() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
    }

    private static WindowSpec spec() {
        // 枠なし: 窓の面がそのまま中身（自前の枠は WaylandFrameTest）
        return WindowSpec.of("test", 160, 100).render(WindowSpec.Render.SOFTWARE).decorated(false);
    }

    @Test
    void theWaylandSystemIsChosenByNameAndGlfwStaysTheDefaultUntilTheLastStage() {
        assertEquals("wayland", WindowSystem.load("wayland").name());
        assertNotEquals("wayland", WindowSystem.load(null).name(), "既定の切り替えは自前の枠と GPU の描画先の後（BX-258 の最後の段）");
    }

    @Test
    void framesReachTheWindowAndInputReachesTheDocument() {
        WaylandWindowSystem system = new WaylandWindowSystem(null, new Clock.Manual()::nanos);
        try (WindowApp app = new WindowApp(system, new Clock.Manual()); Arena arena = Arena.ofConfined()) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            assertTrue(app.step(), "最初のフレームを描く");
            WaylandWindow w = (WaylandWindow) win.window();
            int s = w.bufferScale(), pw = w.pixelWidth();
            int[] px = w.lastPixels();
            assertNotNull(px, "共有の画素のバッファで窓に出した");
            assertEquals(pw * w.pixelHeight(), px.length);
            assertEquals(0xFF0000, px[10 * s * pw + 10 * s] & 0xFFFFFF, "赤い箱が窓に出る");
            assertEquals(0xFFFFFF, px[10 * s * pw + 100 * s] & 0xFFFFFF, "地は白");

            StandaloneHost view = win.view();
            List<String> keys = new ArrayList<>();
            view.document().addEventListener("keydown", e -> keys.add(((io.github.bulixengine.web.KeyboardEvent) e).getKey()));
            WaylandSeat seat = system.seat();
            seat.useKeymap(Xkb.fromLayout(WaylandHandles.SHARED, "us"));
            seat.onPointer(0L, WlProtocol.WL_POINTER_EV_ENTER, event(arena, WlProtocol.WL_POINTER, WlProtocol.WL_POINTER_EV_ENTER,
                    1, w.surface(), 10 * 256, 60 * 256));
            seat.onPointer(0L, WlProtocol.WL_POINTER_EV_BUTTON, event(arena, WlProtocol.WL_POINTER, WlProtocol.WL_POINTER_EV_BUTTON,
                    2, 0, WaylandSeat.BTN_LEFT, 1));
            seat.onPointer(0L, WlProtocol.WL_POINTER_EV_BUTTON, event(arena, WlProtocol.WL_POINTER, WlProtocol.WL_POINTER_EV_BUTTON,
                    3, 0, WaylandSeat.BTN_LEFT, 0));
            keyboard(seat, arena, WlProtocol.WL_KEYBOARD_EV_ENTER, 4, w.surface(), 0);
            for (int[] k : new int[][] {{35, 1}, {35, 0}, {23, 1}, {23, 0}, {105, 1}, {105, 0}}) { // h・i・←
                keyboard(seat, arena, WlProtocol.WL_KEYBOARD_EV_KEY, 5, 0, k[0], k[1]);
            }
            app.step();
            assertEquals("field", view.focusedId(), "クリックで入力欄にフォーカスが移る");
            assertEquals("hi", view.root().getNodeById("field").getAttribute("value"), "文字が入力欄に入る");
            assertEquals(List.of("h", "i", "ArrowLeft"), keys, "キーは DOM の名前で届く");
            system.connection().checkError();
        }
    }

    @Test
    void pageMaximizesAndRestoresThroughTheJavaApiAndCloses() {
        WaylandWindowSystem system = new WaylandWindowSystem(null, new Clock.Manual()::nanos);
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            StandaloneHost host = new StandaloneHost(PAGE, 160, 100);
            List<WindowState.DisplayState> states = new CopyOnWriteArrayList<>();
            host.windowControls().addStateListener(st -> states.add(st.displayState()));
            WindowedView win = app.open(spec(), host, null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            host.windowControls().maximize();
            until(app, () -> win.cssWidth() > 160);
            assertEquals(w.pixelWidth() / w.bufferScale(), win.view().width(), "ビューが最大化した窓の大きさを追う");
            assertEquals(w.pixelWidth(), w.lastWidth(), "最大化した大きさで描いて出した");
            host.windowControls().restore();
            until(app, () -> win.cssWidth() == 160 && win.cssHeight() == 100);
            assertEquals(160 * w.bufferScale(), w.lastWidth(), "元の大きさで描いて出した");
            until(app, () -> states.contains(WindowState.DisplayState.MAXIMIZED) && states.get(states.size() - 1) == WindowState.DisplayState.NORMAL);

            host.windowControls().close();
            app.run(); // 閉じる求めで窓を閉じ、最後の窓なので戻る
            assertTrue(app.windows().isEmpty());
            assertTrue(system.windows().isEmpty());
        }
    }

    /** 外のコンポジタの答えを待ちながら主ループを回す（出来事が来るまで眠る。回数で区切る）。 */
    private static void until(WindowApp app, BooleanSupplier done) {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            if (!app.step()) app.system().waitEvents(20);
        }
        assertTrue(done.getAsBoolean(), "コンポジタが答えない");
    }

    private static WlEvent event(Arena arena, WlInterface iface, int opcode, long... values) {
        MemorySegment s = arena.allocate(8L * Math.max(1, values.length), 8);
        for (int i = 0; i < values.length; i++) s.set(JAVA_LONG, 8L * i, values[i]);
        return new WlEvent().at(iface.event(opcode), s.address());
    }

    private static void keyboard(WaylandSeat seat, Arena arena, int opcode, long... values) {
        try {
            seat.onKeyboard(0L, opcode, event(arena, WlProtocol.WL_KEYBOARD, opcode, values));
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }
}
