package com.nishiyu.enderframelib.desktop.wayland;

import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.core.paint.RenderBackend;

/**
 * Wayland の窓の CPU の描画先（計画書 §3.8 M6j ①②）: CPU の描画器の画素を {@code wl_shm} のバッファ（{@link WaylandShm}）に書いて窓の面へ
 * 渡す。自前の枠があれば題の棒と中身を 1 枚に合成する（{@link WaylandFrame#compose}）。見えない窓は渡さず、出すはずだった画素を持つ。
 * 窓と一緒に閉じる。
 */
final class WaylandShmTarget implements PresentTarget {
    private final WaylandWindow window;
    private final WlConnection connection;
    private final WaylandShm shm;
    private final PresentTarget software;
    private int[] hiddenPixels;
    /** 最後に描いた中身の画素（描画器の画素の配列。次に描くまで変わらない）。枠だけ変わったときに合成し直す。 */
    private int[] lastContent;
    private int lastContentW, lastContentH;

    WaylandShmTarget(WaylandWindow window, WlConnection connection, long shmGlobal, WindowSpec spec, int cssW, int cssH, float scale) {
        this.window = window;
        this.connection = connection;
        this.shm = new WaylandShm(connection, shmGlobal, (spec.clearColor() >>> 24) == 0xFF);
        this.software = PresentTarget.software(cssW, cssH, scale, spec, this::present);
    }

    /** 事前乗算の ARGB の画素（{@code width × height}。行は上から）を窓へ出す。 */
    private void present(int[] argb, int w, int h) {
        if (!window.shown()) {
            hiddenPixels = argb.clone();
            return;
        }
        lastContent = argb;
        lastContentW = w;
        lastContentH = h;
        attach(argb, w, h);
    }

    private void attach(int[] argb, int w, int h) {
        WaylandFrame frame = window.frame();
        if (frame != null) { // 題の棒と中身を窓の面 1 枚に
            argb = frame.compose(argb, w, h);
            w = frame.bufferWidth();
            h = frame.bufferHeight();
        }
        long buffer = shm.write(argb, w, h);
        long surface = window.surface();
        connection.req(surface, WlProtocol.WL_SURFACE_ATTACH).o(buffer).i(0).i(0).send();
        if (connection.version(surface) >= 4) connection.req(surface, WlProtocol.WL_SURFACE_DAMAGE_BUFFER).i(0).i(0).i(w).i(h).send();
        else connection.req(surface, WlProtocol.WL_SURFACE_DAMAGE).i(0).i(0).i(Integer.MAX_VALUE).i(Integer.MAX_VALUE).send();
        window.beforeCommit();
        connection.req(surface, WlProtocol.WL_SURFACE_COMMIT).send();
    }

    /** 中身を描き替えずに、最後の中身の画素と今の枠を合成し直して出す。 */
    void represent() {
        if (lastContent != null) attach(lastContent, lastContentW, lastContentH);
    }

    /** 最後に窓へ出した画素（試験と診断用。見えない窓は出すはずだった画素）。 */
    int[] lastPixels() {
        return window.shown() ? shm.lastPixels() : hiddenPixels;
    }

    /** 最後に窓へ出した画素の幅（試験と診断用）。 */
    int lastWidth() {
        return shm.lastWidth();
    }

    @Override
    public Kind kind() {
        return Kind.SOFTWARE;
    }

    @Override
    public RenderBackend backend() {
        return software.backend();
    }

    @Override
    public void resize(int cssW, int cssH, float scale) {
        software.resize(cssW, cssH, scale);
    }

    @Override
    public void present() {
        software.present();
    }

    @Override
    public void close() {
        try {
            software.close();
        } finally {
            shm.close();
        }
    }
}
