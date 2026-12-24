package io.github.bulixengine.desktop.wayland;

import static io.github.bulixengine.gl.Gl.*;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.gl.GlPlatform;
import io.github.bulixengine.desktop.gl.FfmGlApi;
import io.github.bulixengine.desktop.gl.GlFunctions;

import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の Wayland 版（EGL。計画書 §3.8 M6j ③）: 窓の面に {@code wl_egl_window} を付け、接続の
 * EGL の画面（{@link Egl}）の上に OpenGL 3.2 core（前方互換）のコンテキストと窓の面を作る。GL の関数は {@link GlFunctions}（生成物）を
 * {@code eglGetProcAddress} で引いて {@link FfmGlApi} で呼ぶ。LWJGL を使わない。
 *
 * <p>描画器が描く先の大きさ（{@link #framebufferSize}）は中身の画素で、窓の面（{@code wl_egl_window}）はその上に自前の枠の題の棒を足した
 * 大きさ。GL の既定の framebuffer は下が原点なので、描画器が中身を下に写した後、表へ出す前（{@link #swapBuffers}）に題の棒の画素を上の帯へ
 * 写す。表へ出すのは {@code eglSwapBuffers}（間隔 0: 待たない。描く拍は窓が {@code wl_surface.frame} で合わせる）で、その commit に窓の
 * 倍率と拍の求めを載せる（{@link WaylandWindow#beforeCommit()}）。窓の系のスレッドだけが触る。窓 1 つにこのコンテキストは 1 つ。</p>
 */
final class EglPlatform implements GlPlatform {
    private final WaylandWindow window;
    private final Egl egl;
    private final WaylandHandles handles;
    private final OwnedResources mine = new OwnedResources();
    private final long eglWindow, surface, context;
    private final GlApi gl;
    private int windowW, windowH;
    /** 題の棒の帯の写し（テクスチャと読む framebuffer・送った画素とその描いた回）。コンテキストの中の物で、コンテキストと一緒に消える。 */
    private int bandTexture, bandFramebuffer, bandW, bandH;
    private long bandDrawn = -1;
    private ByteBuffer bandBytes;
    /** 試験: 次に表へ出す面を読むか・読んだ画素（ARGB・行は上から）。 */
    private boolean capture;
    private int[] captured;

    /** 窓 {@code window} の面にコンテキストを作って現在にする（作れなければ、作りかけの物を消して投げる。前のコンテキストへ戻すのは {@link WaylandGpuTarget#gl}）。 */
    EglPlatform(WaylandWindow window, Egl egl) {
        this.window = window;
        this.egl = egl;
        this.handles = egl.handles;
        try {
            windowW = window.bufferPixelWidth();
            windowH = window.bufferPixelHeight();
            long w = eglWindow = handles.createEglWindow(window.surface(), windowW, windowH);
            if (w == 0L) throw new IllegalStateException("wl_egl_window を作れない");
            mine.own(() -> handles.destroyEglWindow(w));
            long c = context = handles.createContext(egl.display, egl.config);
            if (c == 0L) throw new IllegalStateException("OpenGL 3.2 core のコンテキストを作れない: " + handles.eglError());
            mine.own(() -> handles.destroyContext(egl.display, c));
            long s = surface = handles.createSurface(egl.display, egl.config, w);
            if (s == 0L) throw new IllegalStateException("EGL の窓の面を作れない: " + handles.eglError());
            mine.own(() -> handles.destroySurface(egl.display, s));
            mine.own(this::leave);
            makeCurrent();
            handles.swapInterval(egl.display, 0);
            this.gl = handles.gl().open(mine.own(handles.arena()));
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 現在のコンテキストの GL の口を開く所（試験が差し替える。{@link WaylandHandles#gl}）。 */
    @FunctionalInterface
    interface GlOpener {
        GlApi open(Arena arena);
    }

    /** 現在のコンテキストの GL の口（受け渡しの面は {@code arena} に取る）。OpenGL 3.2 に満たなければ投げる。 */
    static GlApi openGl(Arena arena) {
        GlFunctions functions = new GlFunctions(WaylandHandles::proc);
        if (!functions.has("glBlitFramebuffer")) throw new IllegalStateException("OpenGL 3.2 の関数が無い: " + functions.missing());
        FfmGlApi gl = new FfmGlApi(functions, arena);
        if (!gl.version(3, 2)) throw new IllegalStateException("OpenGL 3.2 に満たない: " + gl.describe());
        return gl;
    }

    private void makeCurrent() {
        if (!handles.makeCurrent(egl.display, surface, context)) {
            throw new IllegalStateException("GL のコンテキストを現在にできない: " + handles.eglError());
        }
    }

    /** このコンテキストが現在なら外す（ほかの窓のコンテキストが現在なら触らない）。 */
    private void leave() {
        if (handles.currentContext() == context && !handles.makeCurrent(egl.display, 0L, 0L)) {
            throw new IllegalStateException("GL のコンテキストを外せない: " + handles.eglError());
        }
    }

    @Override
    public GlApi gl() {
        return gl;
    }

    @Override
    public boolean hostManaged() {
        return false;
    }

    @Override
    public void enter() {
        if (handles.currentContext() != context) makeCurrent();
    }

    @Override
    public void exit() {
        // 自分の窓のコンテキストは現在のまま置く（次に描く窓が enter で切り替える）
    }

    /** 中身の画素の大きさ（窓の面は題の棒の分だけ高い。面の大きさが変わっていれば {@code wl_egl_window} を合わせる）。 */
    @Override
    public void framebufferSize(int[] out) {
        int w = window.bufferPixelWidth(), h = window.bufferPixelHeight();
        if (w != windowW || h != windowH) {
            handles.resizeEglWindow(eglWindow, w, h); // 次に描く裏の面から新しい大きさ
            windowW = w;
            windowH = h;
        }
        out[0] = window.pixelWidth();
        out[1] = window.pixelHeight();
    }

    @Override
    public void swapBuffers() {
        WaylandFrame frame = window.frame();
        if (frame != null) drawBand(frame.title());
        if (capture) {
            captured = readWindow();
            capture = false;
        }
        window.beforeCommit();
        handles.swapBuffers(egl.display, surface);
    }

    /**
     * 題の棒の画素を窓の面の上の帯へ写す（変わったときだけ送り直す）。フレームの外の状態は {@link io.github.bulixengine.gl.GlSurface} と同じ決まり
     * （窓の描画先・鋏なし・結んだテクスチャなし・画素の転送は既定）: 問い合わせずに使い、そこへ戻す。
     */
    private void drawBand(WaylandTitleBar title) {
        int[] px = title.pixels();
        if (px == null) return;
        int w = title.pixelWidth(), h = title.pixelHeight();
        if (bandTexture == 0) bandTexture = gl.glGenTextures();
        if (bandFramebuffer == 0) bandFramebuffer = gl.glGenFramebuffers();
        if (title.drawn() != bandDrawn || w != bandW || h != bandH) upload(px, w, h, title.drawn());
        try {
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, bandFramebuffer);
            gl.glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, bandTexture, 0);
            int top = windowH; // 画素の行 0（題の棒の上の端）を面の上の端へ: 下が原点なので上下を返して写す
            gl.glBlitFramebuffer(0, 0, w, h, 0, top, w, top - h, GL_COLOR_BUFFER_BIT, GL_NEAREST);
        } finally {
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
        }
    }

    private void upload(int[] px, int w, int h, long drawn) {
        int bytes = w * h * 4;
        if (bandBytes == null || bandBytes.capacity() < bytes) bandBytes = ByteBuffer.allocateDirect(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0, n = w * h; i < n; i++) { // ARGB の int を R・G・B・A のバイトへ
            int p = px[i];
            bandBytes.putInt(i * 4, (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16));
        }
        bandBytes.position(0).limit(bytes);
        try {
            gl.glBindTexture(GL_TEXTURE_2D, bandTexture);
            if (w != bandW || h != bandH) {
                gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                gl.glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                gl.glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, bandBytes);
            } else {
                gl.glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bandBytes);
            }
        } finally {
            gl.glBindTexture(GL_TEXTURE_2D, 0);
        }
        bandW = w;
        bandH = h;
        bandDrawn = drawn;
    }

    /** 試験と診断用: 次に表へ出す窓の面（中身と題の棒を写した後）を読む。読んだ画素は {@link #captured()}。 */
    void captureNextSwap() {
        capture = true;
        captured = null;
    }

    /** 試験と診断用: {@link #captureNextSwap()} の後に表へ出した面の画素（ARGB・面の画素の大きさ・行は上から）。 */
    int[] captured() {
        return captured;
    }

    private int[] readWindow() {
        int w = windowW, h = windowH;
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        gl.glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, b); // 窓の描画先が結んである
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) { // 下が原点の行を上からへ・R・G・B・A のバイトを ARGB へ
            for (int x = 0; x < w; x++) {
                int p = b.getInt(((h - 1 - y) * w + x) * 4);
                out[y * w + x] = (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
            }
        }
        return out;
    }

    @Override
    public boolean shouldClose() {
        return window.closeRequested();
    }

    @Override
    public void pollEvents() {
        // 窓の出来事は WaylandWindowSystem が回す
    }

    @Override
    public long windowHandle() {
        return window.surface();
    }

    @Override
    public void close() {
        mine.close();
    }
}
