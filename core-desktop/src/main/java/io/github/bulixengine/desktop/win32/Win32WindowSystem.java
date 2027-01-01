package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowSystem;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

/**
 * Win32 の窓の系（FFM。計画書 §3.8 BX-259 ①②。{@code META-INF/services} に登録。64 ビットの Windows だけで使える）: 窓を開き、このスレッドの
 * メッセージを配る。描画は既定で GPU（窓の DC に作る WGL のコンテキストと FFM 版の {@code GlApi}。BX-259 ③）で、作れなければ CPU
 * （{@link WindowSpec.Render}）。Windows ではこの系が GLFW より先に選ばれる。
 *
 * <p>窓を開いたスレッドだけが触る（Win32 のメッセージの列はスレッドごと）。</p>
 */
public final class Win32WindowSystem implements WindowSystem {
    /** OS の側の物（OLE・メッセージの受け皿・起こす合図・窓）。最初の窓を開くときに作り、{@link #close} で消す（無ければ null）。 */
    private OwnedResources running;
    /** 開いている窓の物（{@link #running} より先に消す）。 */
    private OwnedResources opened;
    private MemorySegment msg;
    /** {@code MsgWaitForMultipleObjects} に渡す、起こす合図の配列（作れなければ null）。 */
    private MemorySegment wakeHandles;
    /** 起こす合図（自動で戻るイベントのハンドル。BX-338）。{@link #wakeUp} はどのスレッドからも呼ばれるので、消すのと同じ鍵で使う。 */
    private final Object waking = new Object();
    private long wakeEvent;
    private final List<Win32Window> windows = new ArrayList<>();
    private final Win32Window.GpuTargets gpu;
    private final Win32Handles handles;

    /** GPU の描画先を WGL で作る窓の系（{@code ServiceLoader} が使う）。 */
    public Win32WindowSystem() {
        this(Win32GlTarget::open);
    }

    /** GPU の描画先の作り方を差し替える（試験: 作れない環境での CPU への戻り）。 */
    Win32WindowSystem(Win32Window.GpuTargets gpu) {
        this(gpu, Win32Handles.SHARED);
    }

    Win32WindowSystem(Win32Window.GpuTargets gpu, Win32Handles handles) {
        this.gpu = gpu;
        this.handles = handles;
    }

    Win32Handles handles() {
        return handles;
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

    /** CPU で開いた窓は、後から WGL の面に替えられる（{@link Win32GlUpgrade}。BX-407C）。 */
    @Override
    public GpuUpgrade gpuUpgrade() {
        return gpu.later(handles);
    }

    @Override
    public Win32Window open(WindowSpec spec, WindowEvents events) {
        start();
        return new Win32Window(this, spec, events);
    }

    /** 開き終えた窓 {@code w} の物 {@code names} の持ち主になる。 */
    void opened(Win32Window w, OwnedResources names) {
        opened.own(names);
        windows.add(w);
    }

    /** 窓が閉じる（{@link Win32Window#close()} が呼ぶ）。 */
    void closed(Win32Window w, OwnedResources names) {
        windows.remove(w);
        if (opened != null) opened.release(names);
    }

    /** メッセージの受け皿と起こす合図を作る（窓を開いたスレッドで 1 回）。 */
    private void start() {
        if (running != null) return;
        OwnedResources r = new OwnedResources();
        try {
            if (handles.oleInitialize()) r.own(handles::oleUninitialize); // OLE（STA）はスレッドに付く OS の状態（BX-361G）
            Arena arena = r.own(handles.arena());
            MemorySegment message = arena.allocate(Win32.MSG_SIZE, 8);
            long ev = handles.createEvent();
            if (ev != 0L) {
                r.own(() -> stopWaking(ev));
                wakeHandles = arena.allocate(8, 8);
                wakeHandles.set(java.lang.foreign.ValueLayout.JAVA_LONG, 0, ev);
                synchronized (waking) {
                    wakeEvent = ev;
                }
            }
            msg = message;
            opened = r.own(new OwnedResources());
            running = r;
        } catch (RuntimeException | Error e) {
            r.closeAfter(e);
            throw e;
        }
    }

    private void stopWaking(long ev) {
        synchronized (waking) {
            wakeEvent = 0L;
            wakeHandles = null;
            handles.closeHandle(ev);
        }
    }

    @Override
    public void pollEvents() {
        start();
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
        start();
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
        synchronized (waking) {
            if (wakeEvent == 0L) return; // まだ窓を開いていない（待っている者もいない）
            try {
                int ok = (int) Win32.SetEvent.invokeExact(wakeEvent);
            } catch (Throwable t) {
                throw Win32.rethrow(t);
            }
        }
    }

    /** 開いている窓（試験と診断用）。 */
    List<? extends PlatformWindow> windows() {
        return List.copyOf(windows);
    }

    /** 残りの窓も閉じる（窓と同じく、開いたスレッドで。OS はほかのスレッドの窓を消さない）。この後に窓を開けば、また始める。 */
    @Override
    public void close() {
        if (running != null && !msg.isAccessibleBy(Thread.currentThread())) throw new WrongThreadException("窓の系は、窓を開いたスレッドで閉じる");
        OwnedResources r = running;
        running = null;
        opened = null;
        msg = null;
        windows.clear();
        if (r != null) r.close();
    }
}
