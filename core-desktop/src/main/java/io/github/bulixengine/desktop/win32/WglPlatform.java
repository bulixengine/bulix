package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.gl.GlPlatform;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.desktop.gl.FfmGlApi;
import io.github.bulixengine.desktop.gl.GlFunctions;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * GL のコンテキストと窓の口 {@link GlPlatform} の WGL 版（FFM。計画書 §3.8 BX-259 ③）: Win32 の窓の DC に画素の形を決め、仮の
 * コンテキストで {@code wglCreateContextAttribsARB} を引いて OpenGL 3.2 core（前方互換）のコンテキストを作る（仮のものは消す。
 * 見えない窓を使わない）。表示は {@code SwapBuffers}（垂直同期 1）。GL の関数は {@link GlFunctions}（生成物）と {@link FfmGlApi} で呼ぶ。
 *
 * <p>窓のスレッドだけが触る。窓のメッセージは窓の系が回すので、{@link #pollEvents()} は何もしない。窓の画素の形は 1 度しか
 * 決められないので、窓 1 つにこのコンテキストは 1 つ。</p>
 *
 * <p>コンテキストは窓より先に、別のスレッドでも作れる（BX-407C。{@link Win32GlUpgrade}）: そのスレッドの見えない窓の DC に作り、窓につなぐ
 * （{@link #moveTo}）までは {@link #enter()} と {@link #exit()} の間だけ現在にする（現在のままだと、窓のスレッドが受け取れない）。同じ画素の形の
 * DC なら、どの窓の DC でも現在にできる。</p>
 */
final class WglPlatform implements GlPlatform {
    private final Win32Handles handles;
    private final OwnedResources mine = new OwnedResources();
    /** 出す窓とその番号（つなぐまでは無い）。 */
    private Win32Window window;
    private long hwnd;
    /** 描く DC（つなぐまでは見えない窓のもの。それを返すのは作った側）。 */
    private long dc;
    private final long context;
    private final FfmGlApi gl;

    /** {@code window} にコンテキストを作って現在にする（作れなければ、作りかけの物を消して投げる。前のコンテキストへ戻すのは {@link Win32GlTarget#open}）。 */
    WglPlatform(Win32Window window) {
        this(window.handles(), window, 0L);
    }

    /** 見えない窓の DC {@code hidden} にコンテキストを作って現在にする（窓には {@link #moveTo} でつなぐ）。DC はこれを閉じた後に返すこと。 */
    WglPlatform(Win32Handles handles, long hidden) {
        this(handles, null, hidden);
    }

    private WglPlatform(Win32Handles handles, Win32Window window, long hidden) {
        this.handles = handles;
        try {
            mine.own(this::leaveWindow);
            if (window != null) enterWindow(window);
            else dc = hidden;
            choosePixelFormat(dc);
            long c = context = createCoreContext();
            mine.own(() -> handles.deleteContext(c));
            mine.own(this::leave);
            makeCurrent(context);
            if (window != null) waitForTheScreen();
            this.gl = FfmGlApi.open(Wgl::proc, mine.own(window != null ? handles.arena() : handles.sharedArena()));
        } catch (Throwable t) {
            mine.closeAfter(t);
            throw Win32.rethrow(t);
        }
    }

    /** 窓の DC を取り、そこへ描くことにする。 */
    private void enterWindow(Win32Window w) {
        long h = w.handle(), d = handles.getDC(h);
        if (d == 0L) throw new IllegalStateException("窓の DC を取れない");
        window = w;
        hwnd = h;
        dc = d;
    }

    private void leaveWindow() {
        if (window != null) handles.releaseDC(hwnd, dc);
    }

    /**
     * 窓なしで作ったコンテキストを {@code w} につないで現在にする（BX-407C。窓のスレッドで呼ぶ。ほかのスレッドで現在でないこと）。つなげなければ、
     * 前の DC のまま投げる。
     */
    void moveTo(Win32Window w) {
        long before = dc;
        enterWindow(w);
        try {
            choosePixelFormat(dc);
            makeCurrent(context);
            waitForTheScreen();
        } catch (Throwable t) {
            OwnedResources undo = new OwnedResources();
            undo.own(this::leaveWindow);
            undo.own(this::leave);
            undo.closeAfter(t);
            window = null;
            hwnd = 0L;
            dc = before;
            throw Win32.rethrow(t);
        }
    }

    /** 表へ出すのを垂直同期に合わせる（今のコンテキストと窓に効く）。 */
    private static void waitForTheScreen() throws Throwable {
        MemorySegment swapInterval = Wgl.proc("wglSwapIntervalEXT");
        if (swapInterval.address() != 0L) {
            int ok = (int) Wgl.bind(swapInterval, Wgl.SWAP_INTERVAL).invokeExact(1);
        }
    }

    /** このコンテキストが現在なら外す（ほかの窓のコンテキストが現在なら触らない）。 */
    private void leave() {
        if (handles.currentContext() == context) release();
    }

    private void release() {
        if (!handles.makeCurrent(0L, 0L)) throw new IllegalStateException("GL のコンテキストを外せない");
    }

    private static void choosePixelFormat(long dc) throws Throwable {
        try (Arena temp = Arena.ofConfined()) {
            MemorySegment pfd = temp.allocate(Wgl.PFD_SIZE, 8);
            Wgl.windowPixelFormat(pfd);
            int format = (int) Win32.ChoosePixelFormat.invokeExact(dc, pfd.address());
            if (format == 0) throw new IllegalStateException("GL の画素の形が無い");
            if ((int) Win32.SetPixelFormat.invokeExact(dc, format, pfd.address()) == 0) {
                throw new IllegalStateException("窓に GL の画素の形を決められない");
            }
        }
    }

    /** 仮のコンテキストで {@code wglCreateContextAttribsARB} を引き、3.2 core のコンテキストを作る。 */
    private long createCoreContext() {
        long legacy = handles.createContext(dc);
        if (legacy == 0L) throw new IllegalStateException("GL のコンテキストを作れない（GL の無い環境かもしれない）");
        OwnedResources temporary = new OwnedResources(), made = new OwnedResources(); // 仮のものは必ず、作った物は失敗したときだけ消す
        temporary.own(() -> handles.deleteContext(legacy));
        temporary.own(this::release);
        try {
            Arena temp = temporary.own(handles.arena());
            makeCurrent(legacy);
            MemorySegment create = Wgl.proc("wglCreateContextAttribsARB");
            if (create.address() == 0L) throw new IllegalStateException("wglCreateContextAttribsARB が無い（OpenGL 3.2 core を作れない）");
            int[] attribs = {Wgl.WGL_CONTEXT_MAJOR_VERSION_ARB, 3, Wgl.WGL_CONTEXT_MINOR_VERSION_ARB, 2,
                    Wgl.WGL_CONTEXT_PROFILE_MASK_ARB, Wgl.WGL_CONTEXT_CORE_PROFILE_BIT_ARB,
                    Wgl.WGL_CONTEXT_FLAGS_ARB, Wgl.WGL_CONTEXT_FORWARD_COMPATIBLE_BIT_ARB, 0};
            long core = handles.createContext(create, dc, temp.allocateFrom(JAVA_INT, attribs).address());
            if (core == 0L) throw new IllegalStateException("OpenGL 3.2 core のコンテキストを作れない");
            made.own(() -> handles.deleteContext(core));
            temporary.close();
            return core;
        } catch (RuntimeException | Error e) {
            temporary.closeAfter(e);
            made.closeAfter(e);
            throw e;
        }
    }

    private void makeCurrent(long rc) {
        if (!handles.makeCurrent(dc, rc)) throw new IllegalStateException("GL のコンテキストを現在にできない");
    }

    @Override
    public GlApi gl() {
        return gl;
    }

    @Override
    public void enter() {
        if (handles.currentContext() != context) makeCurrent(context);
    }

    @Override
    public void exit() {
        if (window == null) leave(); // 自分の窓のコンテキストは現在のまま置く（次に描く窓が enter で切り替える）
    }

    @Override
    public void framebufferSize(int[] out) {
        if (window == null) throw new IllegalStateException("まだ窓につないでいない");
        window.clientSize(out);
    }

    @Override
    public void swapBuffers() {
        try {
            int ok = (int) Win32.SwapBuffers.invokeExact(dc);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        window.drewOnGpu();
    }

    @Override
    public boolean shouldClose() {
        return window != null && window.closeRequested();
    }

    @Override
    public void pollEvents() {
        // 窓のメッセージは Win32WindowSystem が回す
    }

    @Override
    public long windowHandle() {
        return hwnd;
    }

    @Override
    public void close() {
        mine.close();
    }
}
