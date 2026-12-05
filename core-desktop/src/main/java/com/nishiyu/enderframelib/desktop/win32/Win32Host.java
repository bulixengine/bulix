package com.nishiyu.enderframelib.desktop.win32;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.function.LongSupplier;

/**
 * 1 つのビューを Win32 の窓に出すホスト（FFM。計画書 §3.8 M6c ②）: 窓の出来事をビューの入力へ写し、確定したフレームを CPU の描画器で
 * 描いて窓へ出す。LWJGL も GL も使わない（GPU の描画は M6c ③ の FFM 版の {@code GlApi} の後）。等倍（窓の画素 = CSS px）。
 *
 * <p>窓を作ったスレッドだけが触る。窓の大きさの変更・移動の間は OS がメッセージの回しを握るので、大きさの変更の出来事の中で描き直す。</p>
 */
public final class Win32Host implements Win32Window.Events, AutoCloseable {
    private final StandaloneHost view;
    private final ImageProvider images;
    private final LongSupplier nowMs;
    private final Win32Window window;
    private SoftwareRenderBackend cpu;

    /**
     * ビュー {@code view}（大きさは窓の中の大きさになる）の窓を作る。{@code nowMs} はフレームの時刻（窓の大きさの変更の中で描くときに使う）。
     * 印字キーの名前（今のキーボードの配列）とクリップボードをこの窓のものにする。
     */
    public Win32Host(StandaloneHost view, ImageProvider images, String title, boolean resizable, boolean visible, LongSupplier nowMs) {
        this.view = view;
        this.images = images;
        this.nowMs = nowMs;
        this.cpu = backend(view.width(), view.height());
        try {
            this.window = new Win32Window(title, view.width(), view.height(), resizable, visible, this);
        } catch (RuntimeException e) {
            cpu.close();
            throw e;
        }
        view.input().keyNames(Win32Keys.printableNames());
        view.setClipboard(new Win32Clipboard(window.handle()));
        int[] size = new int[2];
        window.clientSize(size); // OS が画面に合わせて縮めた窓は、その大きさで描く
        if (size[0] > 0 && size[1] > 0) resized(size[0], size[1]);
    }

    private SoftwareRenderBackend backend(int w, int h) {
        return new SoftwareRenderBackend(w, h, 1f).clearColor(0xFFFFFFFF).images(images);
    }

    /** 窓。 */
    public Win32Window window() {
        return window;
    }

    /** 描画先（試験と診断用）。 */
    public SoftwareRenderBackend backend() {
        return cpu;
    }

    /** 1 フレーム進めて、描いたら窓へ出す。描いたか。 */
    public boolean frame(long now, boolean force) {
        if (!view.frame(now, cpu, force)) return false;
        Pixmap pm = cpu.pixmap();
        window.present(pm.pixels(), pm.width(), pm.height());
        return true;
    }

    @Override
    public void mouseMoved(int x, int y) {
        view.mouseMove(x, y);
    }

    @Override
    public void mouseLeft() {
        view.mouseLeave();
    }

    @Override
    public void mouseButton(int button, boolean down) {
        view.mouseButton(down, button);
    }

    @Override
    public void wheel(double dx, double dy) {
        view.scroll(dx, dy);
    }

    @Override
    public void key(int key, int mods, boolean down) {
        if (down) view.keyDown(key, mods);
        else view.keyUp(key, mods);
    }

    @Override
    public void character(int codePoint) {
        view.charTyped(codePoint);
    }

    @Override
    public void resized(int width, int height) {
        if (window == null || (width == cpu.pixmap().width() && height == cpu.pixmap().height())) return; // 窓を作る途中の出来事は飛ばす
        SoftwareRenderBackend old = cpu;
        cpu = backend(width, height);
        old.close();
        view.resize(width, height);
        frame(nowMs.getAsLong(), true);
    }

    @Override
    public void close() {
        try {
            window.close();
        } finally {
            cpu.close();
        }
    }
}
