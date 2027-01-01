package io.github.bulixengine.desktop.wayland;

import io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame;
import io.github.bulixengine.desktop.wayland.drawn_frame.WaylandTitleBar;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.desktop.wayland.WaylandGrabs.Grab;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame.BOTTOM;
import static io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame.LEFT;
import static io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame.RIGHT;
import static io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame.TOP;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 自前の枠（BX-258 ②）: コンポジタが枠を描かない（ヘッドレスの Weston・GNOME・WSLg）とき、枠つきの窓の面は題の棒と中身を合成した 1 枚に
 * なり、題の棒のボタン・題の棒と頁の {@code app-region: drag} の押下・縁の押下が窓の操作になる。ヘッドレスの Weston には
 * 席が無いので、ポインタは窓の口（{@link WaylandWindow#pointerEntered} ほか。座標は窓の面）へ直に渡し、窓が行ったこと（{@link Grab}）を
 * 見る（席があれば {@code xdg_toplevel.move/resize/show_window_menu} を送る）。
 */
class WaylandFrameTest {
    private static final String PAGE = "<html><body style='margin:0;background:#fff'>"
            + "<div id='head' style='position:absolute;left:0;top:0;right:0;height:30px;background:#36c;app-region:drag'></div>"
            + "<div id='rest' style='position:absolute;left:0;top:30px;right:0;bottom:0'></div>"
            + "</body></html>";
    private static final int T = WaylandTitleBar.HEIGHT;

    private static WindowSpec spec() {
        return WindowSpec.of("frame", 160, 100).render(WindowSpec.Render.SOFTWARE);
    }

    private static void compositor() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
    }

    /** コンポジタが枠を描く（xdg-decoration で枠をコンポジタに任せた）なら自前の枠は付かない。 */
    private static WaylandFrame frameOf(WaylandWindow w) {
        assumeTrue(!w.serverDecorated(), "このコンポジタは枠を描く");
        assertNotNull(w.frame(), "枠を描かないコンポジタでは自前の枠を付ける");
        return w.frame();
    }

    @Test
    void edgesCoverSidesAndCornersAndPickTheResizeCursor() {
        // 100×80 の四角の縁から 8 以内・角から 24 以内
        assertEquals(TOP | LEFT, WaylandFrame.edges(2, 2, 100, 80, 8, 24));
        assertEquals(TOP | LEFT, WaylandFrame.edges(20, 3, 100, 80, 8, 24), "上の縁でも角から 24 以内は角");
        assertEquals(TOP, WaylandFrame.edges(50, 3, 100, 80, 8, 24));
        assertEquals(RIGHT, WaylandFrame.edges(97, 40, 100, 80, 8, 24));
        assertEquals(BOTTOM | RIGHT, WaylandFrame.edges(97, 70, 100, 80, 8, 24), "右の縁でも下の角から 24 以内は角");
        assertEquals(BOTTOM | LEFT, WaylandFrame.edges(1, 79, 100, 80, 8, 24));
        assertEquals(0, WaylandFrame.edges(50, 40, 100, 80, 8, 24), "縁から離れていれば辺は無い");
        assertEquals(CursorShape.NWSE_RESIZE, WaylandFrame.cursor(TOP | LEFT));
        assertEquals(CursorShape.NWSE_RESIZE, WaylandFrame.cursor(BOTTOM | RIGHT));
        assertEquals(CursorShape.NESW_RESIZE, WaylandFrame.cursor(TOP | RIGHT));
        assertEquals(CursorShape.NESW_RESIZE, WaylandFrame.cursor(BOTTOM | LEFT));
        assertEquals(CursorShape.EW_RESIZE, WaylandFrame.cursor(RIGHT));
        assertEquals(CursorShape.NS_RESIZE, WaylandFrame.cursor(BOTTOM));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void decoratedWindowsComposeTheTitleBarAndContentIntoOneSurfaceAndResizeFromItsEdges() {
        compositor();
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            WaylandFrame f = frameOf(w);
            int s = w.bufferScale();
            assertEquals(100 * s, w.pixelHeight(), "中身は求めた大きさのまま（題の棒はその上）");
            int bw = 160 * s;
            assertEquals(bw, w.lastWidth(), "面は窓の大きさ（窓の外に透けた縁を持たない）");
            int[] px = w.lastPixels();
            assertEquals(bw * (100 + T) * s, px.length, "面は題の棒と中身");
            assertEquals(0xFF, px[0] >>> 24, "角も透けない（透けた所を黒くするコンポジタがある）");
            int ground = px[16 * s * bw + 40 * s] & 0xFFFFFF;
            assertTrue(ground == 0xEBEBEB || ground == 0xF6F6F6, "題の棒の地（前面か否か）: " + Integer.toHexString(ground));
            assertNotEquals(ground, px[16 * s * bw + (160 - WaylandTitleBar.CLOSE_X) * s] & 0xFFFFFF, "閉じるボタンは地と違う色");
            assertEquals(0x3366CC, px[(T + 10) * s * bw + 10 * s] & 0xFFFFFF, "中身は題の棒の下");
            assertTrue(f.edgeResize(), "大きさを変えられる窓は縁から大きさを変える");

            // 窓の内側の縁: 左上の角・右・下・右下の角（面の座標）
            w.pointerEntered(2, 2, 0);
            assertEquals(CursorShape.NWSE_RESIZE, w.cursorShape());
            assertEquals(new Grab(Grab.Kind.RESIZE, TOP | LEFT), w.pointerButton(0, true, 1, 0));
            w.pointerButton(0, false, 2, 0);
            w.pointerMotion(157, T + 50, 0);
            assertEquals(CursorShape.EW_RESIZE, w.cursorShape());
            assertEquals(new Grab(Grab.Kind.RESIZE, RIGHT), w.pointerButton(0, true, 3, 0));
            w.pointerButton(0, false, 4, 0);
            w.pointerMotion(80, T + 97, 0);
            assertEquals(CursorShape.NS_RESIZE, w.cursorShape());
            assertEquals(new Grab(Grab.Kind.RESIZE, BOTTOM), w.pointerButton(0, true, 5, 0));
            w.pointerButton(0, false, 6, 0);
            w.pointerMotion(158, T + 90, 0);
            assertEquals(new Grab(Grab.Kind.RESIZE, BOTTOM | RIGHT), w.pointerButton(0, true, 7, 0), "右の縁でも下の角の近くは角");
            w.pointerButton(0, false, 8, 0);
            w.pointerMotion(80, T + 50, 0);
            assertEquals(CursorShape.DEFAULT, w.cursorShape(), "中身の上は頁の形");
            w.pointerLeft();
            system(app).connection().checkError();
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void titleButtonsMaximizeRestoreAndCloseAndTheContentLeavesRoomForTheBar() {
        compositor();
        int framelessMaxHeight;
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual())) {
            WindowedView win = app.open(spec().decorated(false), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            assertNull(((WaylandWindow) win.window()).frame(), "枠なしの窓に枠は付かない");
            win.view().windowControls().maximize();
            until(app, () -> win.cssWidth() > 160);
            framelessMaxHeight = win.cssHeight();
        }
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual())) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            WaylandFrame f = frameOf(w);
            assertEquals(Grab.Kind.TITLE, click(w, 160 - WaylandTitleBar.MAXIMIZE_X, 16).kind());
            until(app, () -> win.cssWidth() > 160);
            assertEquals(framelessMaxHeight - T, win.cssHeight(), "最大化した中身は題の棒の分だけ低い（コンポジタの大きさは題の棒を含む）");
            assertFalse(f.edgeResize(), "最大化している間は縁から大きさを変えない");
            assertEquals(w.pixelWidth(), w.lastWidth(), "最大化した幅で題の棒と中身を出す");
            w.pointerEntered(2, 2, 0);
            assertEquals(Grab.Kind.MOVE, w.pointerButton(0, true, 3, 0).kind(), "最大化の間は角も題の棒");
            w.pointerButton(0, false, 4, 0);
            w.pointerLeft();
            assertEquals(Grab.Kind.TITLE, click(w, win.cssWidth() - WaylandTitleBar.MAXIMIZE_X, 16).kind());
            until(app, () -> win.cssWidth() == 160 && win.cssHeight() == 100);
            assertTrue(f.edgeResize(), "元に戻すと縁から大きさを変える");
            click(w, 160 - WaylandTitleBar.CLOSE_X, 16);
            assertTrue(w.closeRequested(), "閉じるボタンで閉じる求め");
            app.run();
            assertTrue(app.windows().isEmpty());
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void theCaptionMovesTheWindowDoubleClickMaximizesAndRightClickOpensTheMenu() {
        compositor();
        Clock.Manual clock = new Clock.Manual();
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, clock::nanos), clock)) {
            WindowedView win = app.open(spec(), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            frameOf(w);
            List<String> page = new ArrayList<>();
            win.view().document().addEventListener("mousedown", e -> page.add("down"));
            w.pointerEntered(30, 16, 0);
            assertEquals(Grab.Kind.MOVE, w.pointerButton(0, true, 1, 0).kind(), "題の棒を押すと窓を動かす");
            assertEquals(Grab.Kind.NONE, w.pointerButton(0, false, 2, 0).kind(), "対の解放も窓が受ける");
            clock.advanceMillis(1000);
            assertEquals(Grab.Kind.MOVE, w.pointerButton(0, true, 3, 0).kind(), "間が空けば二度押しではない");
            w.pointerButton(0, false, 4, 0);
            clock.advanceMillis(200);
            assertEquals(Grab.Kind.MAXIMIZE, w.pointerButton(0, true, 5, 0).kind(), "続けて押すと最大化");
            w.pointerButton(0, false, 6, 0);
            until(app, () -> win.cssWidth() > 160);

            // 右は窓のメニュー（コンポジタが wm_capabilities で使えると答えたときだけ）
            w.pointerMotion(30, 16, 0);
            capabilities(app, w, WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_WINDOW_MENU, WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_MAXIMIZE);
            assertEquals(Grab.Kind.MENU, w.pointerButton(1, true, 7, 0).kind(), "右で窓のメニュー");
            w.pointerButton(1, false, 8, 0);
            capabilities(app, w, WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_MAXIMIZE);
            assertEquals(Grab.Kind.NONE, w.pointerButton(1, true, 9, 0).kind(), "メニューの無いコンポジタには求めない");
            w.pointerButton(1, false, 10, 0);

            // 頁の app-region: drag も同じ（押下は頁へ渡さない）
            w.pointerMotion(60, T + 10, 0);
            clock.advanceMillis(1000);
            assertEquals(Grab.Kind.MOVE, w.pointerButton(0, true, 11, 0).kind());
            w.pointerButton(0, false, 12, 0);
            w.pointerMotion(60, T + 60, 0);
            assertEquals(Grab.Kind.PAGE, w.pointerButton(0, true, 13, 0).kind());
            w.pointerButton(0, false, 14, 0);
            app.step();
            assertEquals(List.of("down"), page, "頁には題の棒の外の押下だけが届く");
            system(app).connection().checkError();
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void framelessResizableWindowsResizeFromTheirOwnEdges() {
        compositor();
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual())) {
            WindowedView win = app.open(spec().decorated(false), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            assumeTrue(!w.serverDecorated(), "このコンポジタは枠を描く");
            w.pointerEntered(2, 60, 0);
            assertEquals(CursorShape.EW_RESIZE, w.cursorShape(), "中身の左の縁は大きさを変える形");
            assertEquals(new Grab(Grab.Kind.RESIZE, LEFT), w.pointerButton(0, true, 1, 0));
            w.pointerButton(0, false, 2, 0);
            w.pointerMotion(158, 98, 0);
            assertEquals(new Grab(Grab.Kind.RESIZE, BOTTOM | RIGHT), w.pointerButton(0, true, 3, 0));
            w.pointerButton(0, false, 4, 0);
            w.pointerMotion(80, 60, 0);
            assertEquals(CursorShape.DEFAULT, w.cursorShape(), "縁から離れれば頁の形");
            assertEquals(Grab.Kind.PAGE, w.pointerButton(0, true, 5, 0).kind());
            system(app).connection().checkError();
        }
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void fixedSizeWindowsHaveNoEdgesAndNoMaximizeButton() {
        compositor();
        Clock.Manual clock = new Clock.Manual();
        try (WindowApp app = new WindowApp(new WaylandWindowSystem(null, clock::nanos), clock)) {
            WindowedView win = app.open(spec().resizable(false), new StandaloneHost(PAGE, 160, 100), null);
            app.step();
            WaylandWindow w = (WaylandWindow) win.window();
            WaylandFrame f = frameOf(w);
            assertFalse(f.edgeResize(), "大きさを変えられない窓は縁から大きさを変えない");
            int s = w.bufferScale(), bw = 160 * s;
            assertEquals(bw, w.lastWidth());
            int[] px = w.lastPixels();
            int ground = px[16 * s * bw + 40 * s];
            assertEquals(ground, px[16 * s * bw + (160 - WaylandTitleBar.MAXIMIZE_X) * s], "最大化のボタンを出さない");
            assertNotEquals(ground, px[16 * s * bw + (160 - WaylandTitleBar.MINIMIZE_X) * s], "最小化のボタンは出す");
            w.pointerEntered(2, 2, 0);
            assertEquals(CursorShape.DEFAULT, w.cursorShape(), "角も大きさを変える形にしない");
            assertEquals(Grab.Kind.MOVE, w.pointerButton(0, true, 1, 0).kind(), "角も題の棒");
            w.pointerButton(0, false, 2, 0);
            assertEquals(Grab.Kind.NONE, w.pointerButton(0, true, 3, 0).kind(), "二度押しで最大化しない");
            system(app).connection().checkError();
        }
    }

    /** コンポジタの {@code xdg_toplevel.wm_capabilities}（行える操作の一覧）を組み立てて渡す。 */
    private static void capabilities(WindowApp app, WaylandWindow w, int... caps) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment data = arena.allocate(4L * Math.max(1, caps.length), 4);
            for (int i = 0; i < caps.length; i++) data.set(JAVA_INT, 4L * i, caps[i]);
            MemorySegment array = arena.allocate(24, 8); // struct wl_array { size_t size, alloc; void *data; }
            array.set(JAVA_LONG, 0, 4L * caps.length);
            array.set(JAVA_LONG, 8, 4L * caps.length);
            array.set(JAVA_LONG, 16, data.address());
            MemorySegment args = arena.allocate(8, 8);
            args.set(JAVA_LONG, 0, array.address());
            system(app).connection().deliver(w.toplevel(), WlProtocol.XDG_TOPLEVEL_EV_WM_CAPABILITIES, args.address());
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    /** 窓の面の点 {@code (x, y)} を左で押して離す。 */
    private static Grab click(WaylandWindow w, double x, double y) {
        w.pointerEntered(x, y, 0);
        w.pointerButton(0, true, 1, 0);
        Grab g = w.pointerButton(0, false, 2, 0);
        w.pointerLeft();
        return g;
    }

    private static WaylandWindowSystem system(WindowApp app) {
        return (WaylandWindowSystem) app.system();
    }

    private static void until(WindowApp app, BooleanSupplier done) {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            if (!app.step()) app.system().waitEvents(20);
        }
        assertTrue(done.getAsBoolean(), "コンポジタが答えない");
    }
}
