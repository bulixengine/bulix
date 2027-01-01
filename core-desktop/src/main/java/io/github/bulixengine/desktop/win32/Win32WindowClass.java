package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * 窓 1 つの種類（{@code WNDCLASSEX}）と、窓の手続きの受け口、その窓（BX-389 で {@link Win32Window} から分けた）。受け口は、OS が窓を消し終えるまで
 * 呼ばれるので、窓 → 種類 → 受け口の順に消す。窓を消せなかったら受け口は残す（消すと、次のメッセージで JVM が落ちる）。
 */
final class Win32WindowClass implements AutoCloseable {
    /** 窓の手続きの形（upcall の的）。 */
    @FunctionalInterface
    interface Procedure {
        long call(long hWnd, int message, long wParam, long lParam);
    }

    private final Win32Handles handles;
    private final OwnedResources mine = new OwnedResources();
    private final Arena arena;
    private final MemorySegment name;
    final long instance;
    private long window;

    Win32WindowClass(Win32Handles handles, Procedure procedure) {
        this.handles = handles;
        this.arena = handles.arena();
        mine.own(this::closeArena);
        try {
            this.name = Win32.wide(arena, "BulixWin32@" + Integer.toHexString(System.identityHashCode(this)));
            this.instance = (long) Win32.GetModuleHandleW.invokeExact(0L);
            MethodHandle target = MethodHandles.lookup().findVirtual(Procedure.class, "call",
                    MethodType.methodType(long.class, long.class, int.class, long.class, long.class)).bindTo(procedure);
            MemorySegment proc = Linker.nativeLinker().upcallStub(target,
                    FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG), arena);
            MemorySegment wc = arena.allocate(Win32.WNDCLASSEXW_SIZE, 8);
            wc.set(JAVA_INT, 0, Win32.WNDCLASSEXW_SIZE);
            wc.set(JAVA_INT, 4, Win32.CS_HREDRAW | Win32.CS_VREDRAW | Win32.CS_OWNDC);
            wc.set(JAVA_LONG, 8, proc.address());
            wc.set(JAVA_LONG, 24, instance);
            wc.set(JAVA_LONG, 40, (long) Win32.LoadCursorW.invokeExact(0L, Win32.IDC_ARROW));
            wc.set(JAVA_LONG, 64, name.address());
            if (!handles.registerClass(wc.address())) throw new IllegalStateException("窓の種類を登録できない");
            mine.own(() -> handles.unregisterClass(name.address(), instance));
        } catch (Throwable t) {
            mine.closeAfter(t);
            throw Win32.rethrow(t);
        }
    }

    /** この種類の窓を 1 つ作り、番号を返す（{@link #close} が消す）。 */
    long open(String title, int style, int width, int height) {
        long hwnd = handles.createWindow(name.address(), Win32.wide(arena, title).address(), style, width, height, instance);
        if (hwnd == 0L) throw new IllegalStateException("窓を作れない");
        window = hwnd;
        mine.own(this::destroyWindow);
        return hwnd;
    }

    private void destroyWindow() {
        try {
            handles.destroyWindow(window);
        } finally {
            if (!handles.isWindow(window)) window = 0L;
        }
    }

    private void closeArena() {
        if (window == 0L) arena.close();
    }

    @Override
    public void close() {
        mine.close();
    }
}
