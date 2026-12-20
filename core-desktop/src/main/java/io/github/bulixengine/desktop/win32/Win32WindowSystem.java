package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

/**
 * Win32 の窓の系（FFM。計画書 §3.8 M6c ①②。{@code META-INF/services} に登録。64 ビットの Windows だけで使える）: 窓を開き、このスレッドの
 * メッセージを配る。描画は既定で GPU（窓の DC に作る WGL のコンテキストと FFM 版の {@code GlApi}。M6c ③）で、作れなければ CPU
 * （{@link WindowSpec.Render}）。Windows ではこの系が GLFW より先に選ばれる。
 *
 * <p>窓を開いたスレッドだけが触る（Win32 のメッセージの列はスレッドごと）。</p>
 */
public final class Win32WindowSystem implements WindowSystem {
    private Arena arena;
    private MemorySegment msg;
    /**
     * 起こす合図（自動で戻るイベントのハンドル。M6a-1）と、{@code MsgWaitForMultipleObjects} に渡すその配列。最初の窓を開くときに作る
     * （{@link #wakeUp} はどのスレッドからも呼ばれる）。
     */
    private volatile long wakeEvent;
    private MemorySegment wakeHandles;
    private final List<Win32Window> windows = new ArrayList<>();
    private final Win32Window.GpuTargets gpu;
    /** OLE（STA）はスレッドに付く OS の状態なので、窓スレッド専有のインスタンス欄で開閉する（M6f-3G）。 */
    private boolean oleInitialized;

    /** GPU の描画先を WGL で作る窓の系（{@code ServiceLoader} が使う）。 */
    public Win32WindowSystem() {
        this(Win32GlTarget::open);
    }

    /** GPU の描画先の作り方を差し替える（試験: 作れない環境での CPU への戻り）。 */
    Win32WindowSystem(Win32Window.GpuTargets gpu) {
        this.gpu = gpu;
    }

    /** GPU の描画先の作り方。 */
    Win32Window.GpuTargets gpuTargets() {
        return gpu;
    }

    @Override
    public String name() {
        return "win32";
    }

    @Override
    public boolean available() {
        return Win32Window.available();
    }

    @Override
    public int priority() {
        return 10;
    }

    @Override
    public Win32Window open(WindowSpec spec, WindowEvents events) {
        ensureBuffers();
        Win32Window w = new Win32Window(this, spec, events);
        windows.add(w);
        return w;
    }

    /** 窓が閉じた（{@link Win32Window#close()} が呼ぶ）。 */
    void closed(Win32Window w) {
        windows.remove(w);
    }

    /** メッセージの受け皿と起こす合図を作る（窓を開いたスレッドで 1 回）。 */
    private void ensureBuffers() {
        if (msg != null) return;
        arena = Arena.ofConfined();
        msg = arena.allocate(Win32.MSG_SIZE, 8);
        try {
            int hr = (int) Win32Ole.OleInitialize.invokeExact(0L);
            if (hr == Win32Ole.S_OK || hr == Win32Ole.S_FALSE) oleInitialized = true;
            long ev = (long) Win32.CreateEventW.invokeExact(0L, 0, 0, 0L); // 自動で戻る・初めは立っていない
            if (ev != 0L) {
                wakeHandles = arena.allocate(8, 8);
                wakeHandles.set(java.lang.foreign.ValueLayout.JAVA_LONG, 0, ev);
                wakeEvent = ev;
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public void pollEvents() {
        ensureBuffers();
        try {
            while ((int) Win32.PeekMessageW.invokeExact(msg.address(), 0L, 0, 0, Win32.PM_REMOVE) != 0) {
                int t = (int) Win32.TranslateMessage.invokeExact(msg.address());
                long r = (long) Win32.DispatchMessageW.invokeExact(msg.address());
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        for (Win32Window w : List.copyOf(windows)) w.rethrowFailure();
    }

    /**
     * OS がメッセージの回しを握っている間の拍（どれかの窓のタイマーが {@code WM_TIMER} で呼ぶ）: 全ての窓へ送る（1 つの窓を動かしている間も、
     * 他の窓の動きも止めない）。
     */
    void pulse() {
        for (Win32Window w : List.copyOf(windows)) w.pulse();
    }

    @Override
    public void waitEvents(long timeoutMs) {
        ensureBuffers();
        int ms = (int) Math.max(0, Math.min(Integer.MAX_VALUE, timeoutMs));
        try {
            // 起こす合図（wakeUp）かメッセージが来るまで待つ。合図は自動で戻る（待つ前に立てた合図も残っていて、すぐ戻る）
            int r = wakeHandles != null
                    ? (int) Win32.MsgWaitForMultipleObjects.invokeExact(1, wakeHandles.address(), 0, ms, Win32.QS_ALLINPUT)
                    : (int) Win32.MsgWaitForMultipleObjects.invokeExact(0, 0L, 0, ms, Win32.QS_ALLINPUT);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    @Override
    public void wakeUp() {
        long ev = wakeEvent;
        if (ev == 0L) return; // まだ窓を開いていない（待っている者もいない）
        try {
            int ok = (int) Win32.SetEvent.invokeExact(ev);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** 開いている窓（試験と診断用）。 */
    List<? extends PlatformWindow> windows() {
        return List.copyOf(windows);
    }

    @Override
    public void close() {
        for (Win32Window w : List.copyOf(windows)) w.close();
        long ev = wakeEvent;
        wakeEvent = 0L;
        if (ev != 0L) {
            try {
                int ok = (int) Win32.CloseHandle.invokeExact(ev);
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
        }
        wakeHandles = null;
        if (arena != null) {
            arena.close();
            arena = null;
            msg = null;
        }
        if (oleInitialized) {
            oleInitialized = false;
            try {
                Win32Ole.OleUninitialize.invokeExact();
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
        }
    }
}
