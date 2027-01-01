package io.github.bulixengine.desktop.wayland;
import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.desktop.wayland.drawn_frame.WaylandFrame;
import io.github.bulixengine.desktop.wayland.drawn_frame.WaylandTitleBar;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlEvent;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.api.input.Clipboard;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowState;
import io.github.bulixengine.desktop.wayland.WaylandGrabs.Grab;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Wayland の窓 1 つ（FFM。計画書 §3.8 BX-258）: {@code wl_surface} を {@code xdg_toplevel} の窓にし、コンポジタの大きさの求め
 * （{@code xdg_toplevel.configure} → {@code xdg_surface.configure} を受けて {@code ack_configure}）・閉じる求め・表示の状態（最大化・
 * 前面か）を窓の口の {@link WindowEvents} へ写す。大きさは面の座標（論理 px。CSS px と同じ）で、画素はそれに整数の倍率
 * （入っている画面の {@code wl_output.scale} の最大か、版 6 の {@code preferred_buffer_scale}）を掛けたもの（{@code set_buffer_scale}）。
 * 描画先は CPU（{@link WaylandShmTarget}。{@code wl_shm}）・GL（EGL）・Vulkan（{@link WaylandGpuTarget}。BX-258 ③）で、AUTO は GL を作れなければ
 * CPU。どれも表へ出す commit に倍率と {@code wl_surface.frame} の求めを載せ（{@link #beforeCommit()}）、その知らせが来るまで次のフレームを
 * 描かない（{@link #frameReady()}。隠れた窓は描かない）。
 *
 * <p>枠: コンポジタが {@code zxdg_decoration_manager_v1} を持てば、枠つきの窓はコンポジタの枠を、枠なし（{@link WindowSpec#decorated()}
 * が偽）は枠を描かないよう求める。持たないか描けと答えたコンポジタ（GNOME・Weston・WSLg）では、枠つきの窓に自前の枠
 * （{@link WaylandFrame}。BX-258 ②）を付ける: 窓の面は題の棒と中身を合成した 1 枚で、コンポジタの大きさ（{@code configure}）は題の棒を
 * 含み、中身はその分低い。題の棒・頁の {@code app-region: drag} を押すと窓を動かし（{@code xdg_toplevel.move}。二度押しで最大化・右で
 * 窓のメニュー）、窓の内側の縁（枠なしの窓も）は大きさを変える（{@code resize}）。その押下は頁へ渡さない。見えない窓
 * （{@link WindowSpec#visible()} が偽）はバッファを渡さない（窓を出さない）。</p>
 *
 * <p>頁の求め（{@link #perform}）: 閉じるは閉じる求めの印、最小化は {@code set_minimized}（Wayland は最小化の状態を知らせないので
 * {@link WindowEvents#displayStateChanged} は来ない）、最大化と元に戻すは {@code set_maximized}・{@code unset_maximized}（結果は
 * {@code configure} の状態で届く）。窓の系のスレッドだけが触る。</p>
 */
final class WaylandWindow implements PlatformWindow {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(WaylandWindow.class);
    private static final String APP_ID = "bulix";

    private final WaylandWindowSystem system;
    private final WlConnection connection;
    private final WaylandGlobals globals;
    private final WindowSpec spec;
    private final WindowEvents events;
    /** この窓の物（面・窓・枠・描画先）。逆順に壊し、最後に要求を送る。 */
    private final OwnedResources mine = new OwnedResources();
    private final long surface, xdgSurface, toplevel;
    private PresentTarget target;
    /** GPU の描画先に替えた窓の、前の描画先（そのバッファは、GPU の絵を 1 度出すまで画面にある）。 */
    private PresentTarget replaced;
    private final IntFunction<String> keyNames;
    private final List<Long> enteredOutputs = new ArrayList<>();
    private int preferredScale;
    private int width, height, scale, appliedScale = 1;
    /** 最大化していない間の大きさ（論理 px）。元に戻すときコンポジタは 0×0（クライアントが決める）を送るので、この大きさへ戻す。 */
    private int floatingW, floatingH;
    private int pendingW, pendingH;
    private boolean pendingMaximized, pendingActivated;
    private boolean configured, opened, closed, closeRequested, maximized, activated, serverDecorated;
    private CursorShape pageCursor = CursorShape.DEFAULT, shownCursor;
    /** 前に出した絵がまだ画面に出ていない（{@code wl_surface.frame} の知らせを待つ）間の求め（無ければ 0）。 */
    private long frameCallback;
    /** 自前の枠（コンポジタが枠を描かない枠つきの窓だけ。無ければ null）。 */
    private final WaylandFrame frame;
    /** コンポジタが使えると答えた操作（{@code wm_capabilities}。来なければ全て）。 */
    private boolean canMinimize = true, canMaximize = true, canMenu = true;
    private boolean presented;
    /** ポインタの居る所（面の外なら null）と面の座標。ボタンを押している間は押した所へ送り続ける（{@code heldPart}）。 */
    private WaylandFrame.Part pointerPart, heldPart;
    private int held;
    private double pointerX, pointerY;
    /** 窓が受け取って頁へ渡さなかった押下（ボタンの番号のビット。対の解放も渡さない）。 */
    private int swallowed;
    private final WaylandGrabs grabs;

    WaylandWindow(WaylandWindowSystem system, WindowSpec spec, WindowEvents events) {
        this.system = system;
        this.connection = system.connection();
        this.globals = system.globals();
        this.spec = spec;
        this.events = events;
        this.width = spec.width();
        this.height = spec.height();
        this.floatingW = width;
        this.floatingH = height;
        this.scale = globals.maxScale();
        this.keyNames = system.seat().keyNames();
        mine.own(connection::flush); // 壊す要求を送る
        try {
            this.surface = connection.owned(mine, connection.req(globals.compositor, WlProtocol.WL_COMPOSITOR_CREATE_SURFACE).n()
                    .create(WlProtocol.WL_SURFACE, connection.version(globals.compositor), this::onSurface), WlProtocol.WL_SURFACE_DESTROY);
            this.xdgSurface = connection.owned(mine, connection.req(globals.wmBase, WlProtocol.XDG_WM_BASE_GET_XDG_SURFACE).n().o(surface)
                    .create(WlProtocol.XDG_SURFACE, connection.version(globals.wmBase), this::onXdgSurface), WlProtocol.XDG_SURFACE_DESTROY);
            this.toplevel = connection.owned(mine, connection.req(xdgSurface, WlProtocol.XDG_SURFACE_GET_TOPLEVEL).n()
                    .create(WlProtocol.XDG_TOPLEVEL, connection.version(xdgSurface), this::onToplevel), WlProtocol.XDG_TOPLEVEL_DESTROY);
            this.grabs = new WaylandGrabs(connection, globals, toplevel, system.clock());
            connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_TITLE).s(spec.title()).send();
            connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_APP_ID).s(APP_ID).send();
            if (globals.decorationManager != 0L) askDecoration();
            connection.req(surface, WlProtocol.WL_SURFACE_COMMIT).send(); // バッファの無い最初の commit で configure を求める
            for (int i = 0; i < 5 && !configured; i++) connection.roundtrip();
            if (!configured) throw new IllegalStateException("コンポジタが窓の大きさ（xdg_surface.configure）を送らない");
            if (!spec.resizable()) { // 窓の大きさは題の棒を含む（最初のバッファの commit で効く）
                connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MIN_SIZE).i(width).i(height + titleHeight()).send();
                connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MAX_SIZE).i(width).i(height + titleHeight()).send();
            }
            mine.own(() -> stopWaiting(frameCallback));
            this.frame = clientDecorated() && spec.visible() ? mine.own(new WaylandFrame(spec.title(), spec.resizable(), width, scale,
                    system.clock(), titleActions())) : null;
            updateFrame();
            this.target = mine.own(openTarget());
            opened = true;
            system.opened(this, mine);
            mine.own(() -> closed = true);
        } catch (RuntimeException | Error e) {
            closed = true;
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 枠をコンポジタに描かせる（枠なしの窓は描かせない）求め。答えは最初の configure より先に来る。 */
    private void askDecoration() {
        long decoration = connection.owned(mine, connection.req(globals.decorationManager, WlProtocol.ZXDG_DECORATION_MANAGER_V1_GET_TOPLEVEL_DECORATION).n()
                .o(toplevel).create(WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1, 1, (p, op, e) -> {
                    if (op == WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_EV_CONFIGURE) {
                        serverDecorated = e.i(0) == WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_SERVER_SIDE;
                    }
                }), WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_DESTROY);
        connection.req(decoration, WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_SET_MODE).u(spec.decorated()
                ? WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_SERVER_SIDE : WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_CLIENT_SIDE).send();
    }

    private WaylandTitleBar.Actions titleActions() {
        return new WaylandTitleBar.Actions() {
            @Override public void minimize() { perform(Command.MINIMIZE); }
            @Override public void toggleMaximize() { WaylandWindow.this.toggleMaximize(); }
            @Override public void close() { perform(Command.CLOSE); }
        };
    }

    /** 描き方の描画先を作る（{@link WindowSpec.Render#AUTO} は GL を作れなければ CPU。GL・Vulkan と名指しなら作れなければ開かない）。 */
    private PresentTarget openTarget() {
        WindowSpec.Render render = spec.render();
        if (render == WindowSpec.Render.SOFTWARE) return new WaylandShmTarget(this, connection, globals.shm, spec);
        if (render == WindowSpec.Render.VULKAN) {
            return WaylandGpuTarget.vulkan(this, connection.display(), Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
        }
        try {
            return WaylandGpuTarget.gl(this, system.egl());
        } catch (RuntimeException | LinkageError e) {
            if (render == WindowSpec.Render.GPU) throw e;
            LOGGER.warn("GPU（OpenGL 3.2）で描けないので CPU で描く: {}", e.toString());
            return new WaylandShmTarget(this, connection, globals.shm, spec);
        }
    }

    // ------------------------------------------------------------------ 出来事

    private void onSurface(long p, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.WL_SURFACE_EV_ENTER -> {
                if (!enteredOutputs.contains(e.o(0))) enteredOutputs.add(e.o(0));
                rescale();
            }
            case WlProtocol.WL_SURFACE_EV_LEAVE -> {
                enteredOutputs.remove(e.o(0));
                rescale();
            }
            case WlProtocol.WL_SURFACE_EV_PREFERRED_BUFFER_SCALE -> {
                preferredScale = Math.max(1, e.i(0));
                rescale();
            }
            default -> {
            }
        }
    }

    private void onToplevel(long p, int opcode, WlEvent e) {
        switch (opcode) {
            case WlProtocol.XDG_TOPLEVEL_EV_CONFIGURE -> {
                pendingW = e.i(0);
                pendingH = e.i(1);
                pendingMaximized = pendingActivated = false;
                MemorySegment states = e.a(2);
                for (long at = 0; at + 4 <= states.byteSize(); at += 4) {
                    int st = states.get(JAVA_INT, at);
                    if (st == WlProtocol.XDG_TOPLEVEL_STATE_MAXIMIZED) pendingMaximized = true;
                    if (st == WlProtocol.XDG_TOPLEVEL_STATE_ACTIVATED) pendingActivated = true;
                }
            }
            case WlProtocol.XDG_TOPLEVEL_EV_CLOSE -> closeRequested = true;
            case WlProtocol.XDG_TOPLEVEL_EV_WM_CAPABILITIES -> { // 版 5: コンポジタが行える操作（次の configure で枠に出す）
                canMinimize = canMaximize = canMenu = false;
                MemorySegment caps = e.a(0);
                for (long at = 0; at + 4 <= caps.byteSize(); at += 4) {
                    switch (caps.get(JAVA_INT, at)) {
                        case WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_MINIMIZE -> canMinimize = true;
                        case WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_MAXIMIZE -> canMaximize = true;
                        case WlProtocol.XDG_TOPLEVEL_WM_CAPABILITIES_WINDOW_MENU -> canMenu = true;
                        default -> {
                        }
                    }
                }
            }
            default -> {
            }
        }
    }

    /** {@code xdg_surface.configure}: 受けたと答え、溜めた大きさと状態を写す（受け手は {@link WindowEvents#resized} の中で描いてよい）。 */
    private void onXdgSurface(long p, int opcode, WlEvent e) {
        if (opcode != WlProtocol.XDG_SURFACE_EV_CONFIGURE) return;
        connection.req(xdgSurface, WlProtocol.XDG_SURFACE_ACK_CONFIGURE).u(e.i(0)).send();
        configured = true;
        int w = pendingW, h = pendingH - titleHeight(); // コンポジタの大きさは題の棒を含む
        if (pendingW <= 0 || pendingH <= 0) { // クライアントが決める: 最大化していなければ最大化の前の大きさ
            w = pendingMaximized ? width : floatingW;
            h = pendingMaximized ? height : floatingH;
        }
        w = Math.max(1, w);
        h = Math.max(1, h);
        boolean resized = w != width || h != height;
        width = w;
        height = h;
        if (!pendingMaximized) {
            floatingW = width;
            floatingH = height;
        }
        if (pendingMaximized != maximized) {
            maximized = pendingMaximized;
            events.displayStateChanged(maximized ? WindowState.DisplayState.MAXIMIZED : WindowState.DisplayState.NORMAL);
        }
        if (pendingActivated != activated) events.focusChanged(activated = pendingActivated);
        boolean frameChanged = updateFrame();
        if (resized && opened) events.resized(pixelWidth(), pixelHeight()); // 中身を描き直して枠と合成して出す
        else if (frameChanged) represent();
    }

    /** コンポジタが枠を描かず、自前の枠を付ける窓か（{@code xdg-decoration} の答えは最初の configure より先に来る）。 */
    private boolean clientDecorated() {
        return spec.decorated() && !serverDecorated;
    }

    private int titleHeight() {
        return clientDecorated() ? WaylandTitleBar.HEIGHT : 0;
    }

    /** 枠を今の大きさ・倍率・状態に合わせる（窓の大きさは面の四角のまま: 題の棒を含む）。見た目が変わったか。 */
    private boolean updateFrame() {
        return frame != null && frame.layout(width, height, scale, maximized, activated, canMinimize, canMaximize);
    }

    /** 中身を描き替えずに、最後の中身と今の枠を出し直す（窓の面に一度絵を渡した後だけ。GPU は残っている中身を写し直す）。 */
    private void represent() {
        if (!presented || closed || target == null) return;
        if (target instanceof WaylandShmTarget shm) shm.represent();
        else if (target instanceof WaylandGpuTarget gpu) gpu.represent();
    }

    /** 入っている画面か求められた倍率が変わったら、画素を作り直させる。 */
    private void rescale() {
        int s = preferredScale > 0 ? preferredScale : enteredScale();
        if (s == scale) return;
        scale = s;
        if (!opened) return;
        updateFrame();
        events.scaleChanged(scale); // 中身を描き直して窓の面を commit する（枠もそこで出る）
        shownCursor = null;
        refreshCursor();
    }

    private int enteredScale() {
        if (enteredOutputs.isEmpty()) return globals.maxScale();
        int s = 1;
        for (long o : enteredOutputs) {
            WaylandGlobals.Output out = globals.output(o);
            if (out != null) s = Math.max(s, out.scale);
        }
        return s;
    }

    /** 画面の倍率が変わった（{@link WaylandGlobals} の知らせ）。 */
    void outputsChanged() {
        rescale();
    }

    // ------------------------------------------------------------------ ポインタ（席が渡す。座標は窓の面の論理 px）

    void pointerEntered(double sx, double sy, int mods) {
        shownCursor = null; // 入ったら形を渡し直す
        held = 0;
        pointerMotion(sx, sy, mods);
    }

    void pointerMotion(double sx, double sy, int mods) {
        pointerX = sx;
        pointerY = sy;
        WaylandFrame.Part part = held != 0 ? heldPart : partAt(sx, sy);
        if (part != pointerPart) leave(pointerPart);
        pointerPart = part;
        if (part == WaylandFrame.Part.CONTENT) {
            events.mouseMoved(sx * scale, (sy - contentY()) * scale, mods);
        } else if (part == WaylandFrame.Part.TITLE) {
            frame.title().mouseMoved(sx, sy);
            redrawFrame();
        }
        refreshCursor();
    }

    /** 捕捉しているポインタが面の座標で {@code (dx, dy)} だけ動いた。 */
    void pointerMovedBy(double dx, double dy, int mods) { events.mouseMovedBy(dx * scale, dy * scale, mods); }

    void pointerLeft() {
        leave(pointerPart);
        pointerPart = null;
        held = swallowed = 0;
    }

    private void leave(WaylandFrame.Part part) {
        if (part == WaylandFrame.Part.CONTENT) {
            events.mouseLeft();
        } else if (part == WaylandFrame.Part.TITLE) {
            frame.title().mouseLeft();
            redrawFrame();
        }
    }

    void wheel(double dx, double dy, int mods) {
        if (pointerPart == WaylandFrame.Part.CONTENT) events.wheel(dx, dy, mods);
    }

    /**
     * ボタン {@code button}（0 左・1 右・2 中）の押下と解放（{@code serial} は押下の番号。窓の移動・大きさの変更・メニューの求めに要る）:
     * 縁は大きさを変え、題の棒と頁の {@code app-region: drag} は窓を動かす（二度押しで最大化・右で窓のメニュー）。それ以外は頁か題の棒の
     * 文書へ渡す。窓が受け取った押下の対の解放は渡さない。
     */
    Grab pointerButton(int button, boolean down, int serial, int mods) {
        int bit = 1 << button;
        if (down) swallowed &= ~bit; // 前の押下の解放はコンポジタが握って届かなかった
        else if ((swallowed & bit) != 0) {
            swallowed &= ~bit;
            return Grab.of(Grab.Kind.NONE);
        }
        WaylandFrame.Part part = pointerPart;
        if (part == null) return Grab.of(Grab.Kind.NONE);
        double x = pointerX, y = pointerY;
        if (down && part == WaylandFrame.Part.EDGE) {
            return button == 0 ? swallow(bit, resize(serial, frame.edgesAt(x, y))) : Grab.of(Grab.Kind.NONE);
        }
        if (down && part == WaylandFrame.Part.CONTENT) {
            double cx = x, cy = y - contentY();
            int edges = contentEdges(cx, cy);
            if (edges != 0 && button == 0) return swallow(bit, resize(serial, edges));
            if (button <= 1 && events.regionAt(cx * scale, cy * scale) == WindowRegion.CAPTION) {
                return swallow(bit, button == 0 ? captionPress(serial, x, y) : menu(serial, x, y));
            }
        }
        if (down && part == WaylandFrame.Part.TITLE && button <= 1 && frame.title().caption(x, y)) {
            return swallow(bit, button == 0 ? captionPress(serial, x, y) : menu(serial, x, y));
        }
        if (down) {
            if (held == 0) heldPart = part;
            held |= bit;
        } else {
            held &= ~bit;
        }
        if (part == WaylandFrame.Part.CONTENT) {
            events.mouseButton(button, down, mods);
            return Grab.of(Grab.Kind.PAGE);
        }
        if (part != WaylandFrame.Part.TITLE) return Grab.of(Grab.Kind.NONE);
        frame.title().mouseButton(button, down);
        redrawFrame(); // 題の棒の文書がここで押下を処理し、ボタンの click で窓を操作する
        return Grab.of(Grab.Kind.TITLE);
    }

    private WaylandFrame.Part partAt(double sx, double sy) {
        return frame == null ? WaylandFrame.Part.CONTENT : frame.partAt(sx, sy);
    }

    /** 中身の上の端（窓の面の座標。枠が無ければ 0）。 */
    int contentY() {
        return frame == null ? 0 : frame.top();
    }

    private Grab swallow(int bit, Grab grab) {
        swallowed |= bit;
        return grab;
    }

    /** 題の棒の左の押下（続けて押すと最大化と元に戻す。最大化できない窓はしない）。 */
    private Grab captionPress(int serial, double x, double y) {
        return grabs.caption(serial, x, y, spec.resizable() && canMaximize ? this::toggleMaximize : null);
    }

    private void toggleMaximize() {
        perform(maximized ? Command.RESTORE : Command.MAXIMIZE);
    }

    private Grab resize(int serial, int edges) {
        return grabs.resize(serial, edges);
    }

    private Grab menu(int serial, double x, double y) {
        return grabs.menu(serial, x, y, canMenu);
    }

    /** 枠なしの大きさを変えられる窓の中身の縁の点（中身の座標）の辺（他は 0）。 */
    private int contentEdges(double x, double y) {
        if (spec.decorated() || serverDecorated || !spec.resizable() || maximized) return 0;
        return WaylandFrame.edges(x, y, width, height, WaylandFrame.EDGE, WaylandFrame.CORNER);
    }

    /** 題の棒の文書に変わった物があれば描いて、中身と合成し直して出す。 */
    private void redrawFrame() {
        if (frame != null && frame.title().draw(false)) represent();
    }

    /** 形が変わっていれば席に出し直させる。 */
    private void refreshCursor() {
        CursorShape s = cursorShape();
        if (s == shownCursor) return;
        shownCursor = s;
        system.seat().cursorChanged(this);
    }

    WindowEvents events() {
        return events;
    }

    long surface() {
        return surface;
    }

    int bufferScale() {
        return scale;
    }

    /** ポインタの下の形: 縁と中身の縁は大きさを変える形、題の棒は矢印、頁は頁の形。 */
    CursorShape cursorShape() {
        if (pointerPart == WaylandFrame.Part.EDGE) return WaylandFrame.cursor(frame.edgesAt(pointerX, pointerY));
        if (pointerPart != WaylandFrame.Part.CONTENT) return CursorShape.DEFAULT;
        int e = contentEdges(pointerX, pointerY - contentY());
        return e != 0 ? WaylandFrame.cursor(e) : pageCursor;
    }

    /** 窓の {@code xdg_toplevel}（試験がコンポジタの出来事を組み立てて渡す）。 */
    long toplevel() {
        return toplevel;
    }

    /** 自前の枠（試験と診断用。無ければ null）。 */
    WaylandFrame frame() {
        return frame;
    }

    /** コンポジタが枠を描いているか（{@code zxdg_toplevel_decoration_v1} の答え）。 */
    boolean serverDecorated() {
        return serverDecorated;
    }

    // ------------------------------------------------------------------ 描く

    /** 窓の面に絵を渡すか（見えない窓は渡さない: 渡すと窓が出る）。 */
    boolean shown() {
        return spec.visible() && !closed;
    }

    /** 窓の面の画素の大きさ（中身＋自前の枠の題の棒）。 */
    int bufferPixelWidth() {
        return width * scale;
    }

    int bufferPixelHeight() {
        return (height + titleHeight()) * scale;
    }

    /**
     * 描画先が窓の面へ絵を渡す commit の直前に呼ぶ: 倍率（{@code set_buffer_scale}）と、その絵が画面に出たら知らせる求め
     * （{@code wl_surface.frame}。知らせが来るまで次のフレームを描かない: {@link #frameReady()}）を同じ commit に載せる。
     */
    void beforeCommit() {
        if (appliedScale != scale && connection.version(surface) >= 3) {
            connection.req(surface, WlProtocol.WL_SURFACE_SET_BUFFER_SCALE).i(scale).send();
            appliedScale = scale;
        }
        if (frameCallback == 0L) {
            frameCallback = connection.req(surface, WlProtocol.WL_SURFACE_FRAME).n().create(WlProtocol.WL_CALLBACK, 1, (p, op, e) -> stopWaiting(p));
        }
        presented = true;
    }

    /** 絵が画面に出た知らせ {@code callback} を待つのをやめる。 */
    private void stopWaiting(long callback) {
        if (frameCallback == callback) frameCallback = 0L;
        connection.destroyProxy(callback);
    }

    /** 前に出した絵が画面に出たか（コンポジタの {@code wl_surface.frame} の知らせ。隠れた窓には来ないので、その間は描かない）。 */
    @Override
    public boolean frameReady() {
        return frameCallback == 0L;
    }

    /** 最後に窓へ出した画素（試験と診断用。見えない窓は出すはずだった画素。CPU の描画先だけ）。 */
    int[] lastPixels() {
        return target instanceof WaylandShmTarget shm ? shm.lastPixels() : null;
    }

    /** コンポジタへ渡したバッファの倍率（{@code set_buffer_scale}。試験と診断用）。 */
    int appliedScale() {
        return appliedScale;
    }

    /** 最後に窓へ出した画素の幅（試験と診断用。CPU の描画先だけ）。 */
    int lastWidth() {
        return target instanceof WaylandShmTarget shm ? shm.lastWidth() : 0;
    }

    // ------------------------------------------------------------------ 窓の口

    @Override
    public int pixelWidth() {
        return width * scale;
    }

    @Override
    public int pixelHeight() {
        return height * scale;
    }

    @Override
    public float contentScale() {
        return scale;
    }

    @Override
    public boolean closeRequested() {
        return closeRequested;
    }

    @Override
    public PresentTarget target() {
        return target;
    }

    /** この後は {@code next} が描く（{@link WaylandGlUpgrade}）。 */
    void drawnBy(WaylandGpuTarget next) {
        replaced = target;
        target = mine.own(next);
    }

    /** GPU の絵を窓へ出した: 前の描画先のバッファを消す。 */
    void drewOnGpu() {
        PresentTarget old = replaced;
        replaced = null;
        mine.release(old);
    }

    @Override
    public IntFunction<String> keyNames() {
        return keyNames;
    }

    @Override
    public Clipboard clipboard() {
        return system.clipboard();
    }

    @Override
    public void cursor(CursorShape shape) {
        if (closed) return;
        pageCursor = shape;
        refreshCursor();
    }

    @Override
    public boolean pointerLock(boolean on) {
        return !closed && system.seat().lockPointer(this, on);
    }

    @Override
    public boolean startDrag(DragData data, java.util.function.Consumer<DropEffect> onComplete) {
        return !closed && system.startDrag(this, data, onComplete);
    }

    @Override
    public void perform(Command command) {
        if (closed) return;
        switch (command) {
            case CLOSE -> closeRequested = true;
            case MINIMIZE -> connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MINIMIZED).send();
            case MAXIMIZE -> {
                if (spec.resizable()) connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MAXIMIZED).send();
            }
            case RESTORE -> connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_UNSET_MAXIMIZED).send();
        }
    }

    @Override
    public void close() {
        if (closed) return;
        connection.requireOwnThread();
        system.closed(mine);
    }
}
