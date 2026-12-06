package com.nishiyu.enderframelib.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import com.nishiyu.enderframelib.common.CursorShape;
import com.nishiyu.enderframelib.common.PlatformWindow;
import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.TextEditing;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.common.WindowState;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Wayland の窓 1 つ（FFM。計画書 §3.8 M6j）: {@code wl_surface} を {@code xdg_toplevel} の窓にし、コンポジタの大きさの求め
 * （{@code xdg_toplevel.configure} → {@code xdg_surface.configure} を受けて {@code ack_configure}）・閉じる求め・表示の状態（最大化・
 * 前面か）を窓の口の {@link WindowEvents} へ写す。大きさは面の座標（論理 px。CSS px と同じ）で、画素はそれに整数の倍率
 * （入っている画面の {@code wl_output.scale} の最大か、版 6 の {@code preferred_buffer_scale}）を掛けたもの（{@code set_buffer_scale}）。
 * 描画先は CPU の描画器の画素を {@code wl_shm} で渡す（{@link WaylandShm}）。
 *
 * <p>枠: コンポジタが {@code zxdg_decoration_manager_v1} を持てば、枠つきの窓はコンポジタの枠を、枠なし（{@link WindowSpec#decorated()}
 * が偽）は枠を描かないよう求める。持たないコンポジタ（GNOME・Weston）では枠を描かない（自前の枠は M6j の後の段）。見えない窓
 * （{@link WindowSpec#visible()} が偽）はバッファを渡さない（窓を出さない）。</p>
 *
 * <p>頁の求め（{@link #perform}）: 閉じるは閉じる求めの印、最小化は {@code set_minimized}（Wayland は最小化の状態を知らせないので
 * {@link WindowEvents#displayStateChanged} は来ない）、最大化と元に戻すは {@code set_maximized}・{@code unset_maximized}（結果は
 * {@code configure} の状態で届く）。窓の系のスレッドだけが触る。</p>
 */
final class WaylandWindow implements PlatformWindow {
    private static final String APP_ID = "enderframelib"; // M6a で改める

    private final WaylandWindowSystem system;
    private final WlConnection connection;
    private final WaylandGlobals globals;
    private final WindowSpec spec;
    private final WindowEvents events;
    private final long surface, xdgSurface, toplevel;
    private long decoration;
    private final WaylandShm shm;
    private PresentTarget target;
    private final List<Long> enteredOutputs = new ArrayList<>();
    private int preferredScale;
    private int width, height, scale, appliedScale = 1;
    /** 最大化していない間の大きさ（論理 px）。元に戻すときコンポジタは 0×0（クライアントが決める）を送るので、この大きさへ戻す。 */
    private int floatingW, floatingH;
    private int pendingW, pendingH;
    private boolean pendingMaximized, pendingActivated;
    private boolean configured, opened, closed, closeRequested, maximized, activated, serverDecorated;
    private CursorShape cursorShape = CursorShape.DEFAULT;
    private int[] hiddenPixels;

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
        if (spec.render() == WindowSpec.Render.GPU || spec.render() == WindowSpec.Render.VULKAN) {
            throw new UnsupportedOperationException("Wayland の窓は今は CPU で描く（GL と Vulkan の描画先は M6j の後の段）: " + spec.render());
        }
        this.shm = new WaylandShm(connection, globals.shm, (spec.clearColor() >>> 24) == 0xFF);
        long s = 0L, xs = 0L, tl = 0L;
        try {
            s = connection.req(globals.compositor, WlProtocol.WL_COMPOSITOR_CREATE_SURFACE).n()
                    .create(WlProtocol.WL_SURFACE, connection.version(globals.compositor), this::onSurface);
            xs = connection.req(globals.wmBase, WlProtocol.XDG_WM_BASE_GET_XDG_SURFACE).n().o(s)
                    .create(WlProtocol.XDG_SURFACE, connection.version(globals.wmBase), this::onXdgSurface);
            tl = connection.req(xs, WlProtocol.XDG_SURFACE_GET_TOPLEVEL).n()
                    .create(WlProtocol.XDG_TOPLEVEL, connection.version(xs), this::onToplevel);
        } catch (RuntimeException e) {
            if (xs != 0L) connection.req(xs, WlProtocol.XDG_SURFACE_DESTROY).destroy();
            if (s != 0L) connection.req(s, WlProtocol.WL_SURFACE_DESTROY).destroy();
            shm.close();
            throw e;
        }
        this.surface = s;
        this.xdgSurface = xs;
        this.toplevel = tl;
        try {
            connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_TITLE).s(spec.title()).send();
            connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_APP_ID).s(APP_ID).send();
            if (!spec.resizable()) {
                connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MIN_SIZE).i(width).i(height).send();
                connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_SET_MAX_SIZE).i(width).i(height).send();
            }
            if (globals.decorationManager != 0L) {
                decoration = connection.req(globals.decorationManager, WlProtocol.ZXDG_DECORATION_MANAGER_V1_GET_TOPLEVEL_DECORATION).n()
                        .o(toplevel).create(WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1, 1, (p, op, e) -> {
                            if (op == WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_EV_CONFIGURE) {
                                serverDecorated = e.i(0) == WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_SERVER_SIDE;
                            }
                        });
                connection.req(decoration, WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_SET_MODE).u(spec.decorated()
                        ? WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_SERVER_SIDE : WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_MODE_CLIENT_SIDE).send();
            }
            connection.req(surface, WlProtocol.WL_SURFACE_COMMIT).send(); // バッファの無い最初の commit で configure を求める
            for (int i = 0; i < 5 && !configured; i++) connection.roundtrip();
            if (!configured) throw new IllegalStateException("コンポジタが窓の大きさ（xdg_surface.configure）を送らない");
            this.target = PresentTarget.software(width, height, scale, spec, this::present);
        } catch (RuntimeException e) {
            close();
            throw e;
        }
        opened = true;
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
            default -> {
            }
        }
    }

    /** {@code xdg_surface.configure}: 受けたと答え、溜めた大きさと状態を写す（受け手は {@link WindowEvents#resized} の中で描いてよい）。 */
    private void onXdgSurface(long p, int opcode, WlEvent e) {
        if (opcode != WlProtocol.XDG_SURFACE_EV_CONFIGURE) return;
        connection.req(xdgSurface, WlProtocol.XDG_SURFACE_ACK_CONFIGURE).u(e.i(0)).send();
        configured = true;
        int w = pendingW, h = pendingH;
        if (w <= 0 || h <= 0) { // クライアントが決める: 最大化していなければ最大化の前の大きさ
            w = pendingMaximized ? width : floatingW;
            h = pendingMaximized ? height : floatingH;
        }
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
        if (resized && opened) events.resized(pixelWidth(), pixelHeight());
    }

    /** 入っている画面か求められた倍率が変わったら、画素を作り直させる。 */
    private void rescale() {
        int s = preferredScale > 0 ? preferredScale : enteredScale();
        if (s == scale) return;
        scale = s;
        if (!opened) return;
        events.scaleChanged(scale);
        system.seat().cursorChanged(this);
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

    /** ポインタが面の座標 {@code (sx, sy)} へ動いた（画素にして渡す）。 */
    void pointerMoved(double sx, double sy) {
        events.mouseMoved(sx * scale, sy * scale);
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

    CursorShape cursorShape() {
        return cursorShape;
    }

    /** コンポジタが枠を描いているか（{@code zxdg_toplevel_decoration_v1} の答え）。 */
    boolean serverDecorated() {
        return serverDecorated;
    }

    // ------------------------------------------------------------------ 描く

    /** 事前乗算の ARGB の画素（{@code width × height}。行は上から）を窓へ出す。 */
    private void present(int[] argb, int w, int h) {
        if (closed) return;
        if (!spec.visible()) {
            hiddenPixels = argb.clone();
            return;
        }
        long buffer = shm.write(argb, w, h);
        if (appliedScale != scale && connection.version(surface) >= 3) {
            connection.req(surface, WlProtocol.WL_SURFACE_SET_BUFFER_SCALE).i(scale).send();
            appliedScale = scale;
        }
        connection.req(surface, WlProtocol.WL_SURFACE_ATTACH).o(buffer).i(0).i(0).send();
        if (connection.version(surface) >= 4) connection.req(surface, WlProtocol.WL_SURFACE_DAMAGE_BUFFER).i(0).i(0).i(w).i(h).send();
        else connection.req(surface, WlProtocol.WL_SURFACE_DAMAGE).i(0).i(0).i(width).i(height).send();
        connection.req(surface, WlProtocol.WL_SURFACE_COMMIT).send();
    }

    /** 最後に窓へ出した画素（試験と診断用。見えない窓は出すはずだった画素）。 */
    int[] lastPixels() {
        return spec.visible() ? shm.lastPixels() : hiddenPixels;
    }

    /** コンポジタへ渡したバッファの倍率（{@code set_buffer_scale}。試験と診断用）。 */
    int appliedScale() {
        return appliedScale;
    }

    /** 最後に窓へ出した画素の幅（試験と診断用）。 */
    int lastWidth() {
        return shm.lastWidth();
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

    @Override
    public IntFunction<String> keyNames() {
        return system.seat().keyNames();
    }

    @Override
    public TextEditing.Clipboard clipboard() {
        return system.clipboard();
    }

    @Override
    public void cursor(CursorShape shape) {
        cursorShape = shape;
        system.seat().cursorChanged(this);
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
        closed = true;
        system.closed(this);
        try {
            if (target != null) target.close();
        } finally {
            target = null;
            shm.close();
            if (decoration != 0L) connection.req(decoration, WlProtocol.ZXDG_TOPLEVEL_DECORATION_V1_DESTROY).destroy();
            if (toplevel != 0L) connection.req(toplevel, WlProtocol.XDG_TOPLEVEL_DESTROY).destroy();
            if (xdgSurface != 0L) connection.req(xdgSurface, WlProtocol.XDG_SURFACE_DESTROY).destroy();
            if (surface != 0L) connection.req(surface, WlProtocol.WL_SURFACE_DESTROY).destroy();
            connection.dispatch();
        }
    }
}
