package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;

/**
 * Win32 OLE の {@code IDropTarget} 実装（FFM upcall。M6f-3G）。
 *
 * <p>窓のスレッド専有の {@link Arena} に COM オブジェクトと 7 スロットの vtable を配置し、
 * {@code RegisterDragDrop} で窓へ登録する。{@code DragEnter} / {@code DragOver} では文字列・ファイルの
 * 実体を読まずメタデータだけを使い、{@code Drop} で初めて中身を読む。</p>
 */
final class Win32DropTarget implements AutoCloseable {
    private final Arena arena = Arena.ofConfined();
    private final long hwnd;
    private final WindowEvents events;
    private final Consumer<Throwable> onFailure;
    private final int urlFormatW;
    private final int urlFormatA;
    private final MemorySegment comObject;
    private final MemorySegment pointBuf;
    private int comRefs = 1;
    private int currentAllowed;
    private boolean registered;

    private Win32DropTarget(long hwnd, WindowEvents events, Consumer<Throwable> onFailure) {
        this.hwnd = hwnd;
        this.events = events;
        this.onFailure = onFailure;
        this.urlFormatW = Win32Ole.registerClipboardFormat("UniformResourceLocatorW");
        this.urlFormatA = Win32Ole.registerClipboardFormat("UniformResourceLocator");
        this.pointBuf = arena.allocate(8, 4);
        this.comObject = buildComObject();
    }

    static Win32DropTarget register(long hwnd, WindowEvents events, Consumer<Throwable> onFailure) {
        Win32DropTarget target = new Win32DropTarget(hwnd, events, onFailure);
        try {
            int hr = (int) Win32Ole.RegisterDragDrop.invokeExact(hwnd, target.comObject.address());
            if (hr == Win32Ole.S_OK) {
                target.registered = true;
            }
        } catch (Throwable t) {
            onFailure.accept(t);
        }
        return target;
    }

    long comPointer() {
        return comObject.address();
    }

    boolean isRegistered() {
        return registered;
    }

    private MemorySegment buildComObject() {
        MemorySegment vtbl = arena.allocate(8L * 7, 8);
        vtbl.set(JAVA_LONG, 0, Win32Ole.stubPPP(arena, this::queryInterface).address());
        vtbl.set(JAVA_LONG, 8, Win32Ole.stubP(arena, this::addRef).address());
        vtbl.set(JAVA_LONG, 16, Win32Ole.stubP(arena, this::release).address());
        vtbl.set(JAVA_LONG, 24, Win32Ole.stubPPILP(arena, this::dragEnter).address());
        vtbl.set(JAVA_LONG, 32, Win32Ole.stubPILP(arena, this::dragOver).address());
        vtbl.set(JAVA_LONG, 40, Win32Ole.stubP(arena, this::dragLeave).address());
        vtbl.set(JAVA_LONG, 48, Win32Ole.stubPPILP(arena, this::drop).address());
        MemorySegment obj = arena.allocate(8, 8);
        obj.set(JAVA_LONG, 0, vtbl.address());
        return obj;
    }

    private int queryInterface(long self, long riid, long ppv) {
        if (ppv == 0L) return Win32Ole.E_INVALIDARG;
        MemorySegment out = MemorySegment.ofAddress(ppv).reinterpret(8);
        if (Win32Ole.guidEquals(riid, Win32Ole.IID_IUNKNOWN) || Win32Ole.guidEquals(riid, Win32Ole.IID_IDROP_TARGET)) {
            comRefs++;
            out.set(JAVA_LONG, 0, self);
            return Win32Ole.S_OK;
        }
        out.set(JAVA_LONG, 0, 0L);
        return Win32Ole.E_NOINTERFACE;
    }

    private int addRef(long self) {
        return ++comRefs;
    }

    private int release(long self) {
        if (comRefs > 0) comRefs--;
        return comRefs;
    }

    private int dragEnter(long self, long pDataObj, int grfKeyState, long ptPacked, long pdwEffect) {
        try {
            int allowed = readEffect(pdwEffect);
            currentAllowed = allowed;
            toClient(ptPacked);
            DragData meta = Win32Ole.readDataObject(pDataObj, allowed, false, urlFormatW, urlFormatA);
            DropEffect effect = events.dragEnter(pointBuf.get(JAVA_INT, 0), pointBuf.get(JAVA_INT, 4),
                    Win32Ole.keyStateToMods(grfKeyState), meta);
            writeEffect(pdwEffect, Win32Ole.effectToWin32(effect) & allowed);
            return Win32Ole.S_OK;
        } catch (Throwable t) {
            onFailure.accept(t);
            writeEffect(pdwEffect, Win32Ole.DROPEFFECT_NONE);
            return Win32Ole.S_OK;
        }
    }

    private int dragOver(long self, int grfKeyState, long ptPacked, long pdwEffect) {
        try {
            int allowed = readEffect(pdwEffect);
            currentAllowed = allowed;
            toClient(ptPacked);
            DragData emptyMeta = DragData.builder().allowedEffects(Win32Ole.win32ToEffects(allowed)).build();
            DropEffect effect = events.dragOver(pointBuf.get(JAVA_INT, 0), pointBuf.get(JAVA_INT, 4),
                    Win32Ole.keyStateToMods(grfKeyState), emptyMeta);
            writeEffect(pdwEffect, Win32Ole.effectToWin32(effect) & allowed);
            return Win32Ole.S_OK;
        } catch (Throwable t) {
            onFailure.accept(t);
            writeEffect(pdwEffect, Win32Ole.DROPEFFECT_NONE);
            return Win32Ole.S_OK;
        }
    }

    private int dragLeave(long self) {
        try {
            events.dragLeave();
        } catch (Throwable t) {
            onFailure.accept(t);
        }
        return Win32Ole.S_OK;
    }

    private int drop(long self, long pDataObj, int grfKeyState, long ptPacked, long pdwEffect) {
        try {
            int allowed = readEffect(pdwEffect);
            if (allowed == 0) allowed = currentAllowed;
            toClient(ptPacked);
            DragData data = Win32Ole.readDataObject(pDataObj, allowed, true, urlFormatW, urlFormatA);
            DropEffect effect = events.dragDrop(pointBuf.get(JAVA_INT, 0), pointBuf.get(JAVA_INT, 4),
                    Win32Ole.keyStateToMods(grfKeyState), data);
            writeEffect(pdwEffect, Win32Ole.effectToWin32(effect) & allowed);
            return Win32Ole.S_OK;
        } catch (Throwable t) {
            onFailure.accept(t);
            writeEffect(pdwEffect, Win32Ole.DROPEFFECT_NONE);
            return Win32Ole.S_OK;
        }
    }

    private void toClient(long ptPacked) throws Throwable {
        pointBuf.set(JAVA_INT, 0, (int) ptPacked);
        pointBuf.set(JAVA_INT, 4, (int) (ptPacked >>> 32));
        int ok = (int) Win32.ScreenToClient.invokeExact(hwnd, pointBuf.address());
    }

    private static int readEffect(long pdwEffect) {
        if (pdwEffect == 0L) return Win32Ole.DROPEFFECT_NONE;
        return MemorySegment.ofAddress(pdwEffect).reinterpret(4).get(JAVA_INT, 0);
    }

    private static void writeEffect(long pdwEffect, int effect) {
        if (pdwEffect == 0L) return;
        MemorySegment.ofAddress(pdwEffect).reinterpret(4).set(JAVA_INT, 0, effect);
    }

    @Override
    public void close() {
        if (registered) {
            registered = false;
            try {
                int hr = (int) Win32Ole.RevokeDragDrop.invokeExact(hwnd);
            } catch (Throwable t) {
                onFailure.accept(t);
            }
        }
        if (arena.scope().isAlive()) arena.close();
    }
}
