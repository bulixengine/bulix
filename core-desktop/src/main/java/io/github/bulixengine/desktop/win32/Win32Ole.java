package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_CHAR_UNALIGNED;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Win32 OLE ドラッグ＆ドロップの共通定数・downcall・構造体補助（FFM。64 ビット Windows 専用。BX-361G）。
 */
final class Win32Ole {
    private Win32Ole() {}

    // ---- COM HRESULT
    static final int S_OK = 0;
    static final int S_FALSE = 1;
    static final int DRAGDROP_S_DROP = 0x00040100;
    static final int DRAGDROP_S_CANCEL = 0x00040101;
    static final int DRAGDROP_S_USEDEFAULTCURSORS = 0x00040102;
    static final int E_NOTIMPL = 0x80004001;
    static final int E_NOINTERFACE = 0x80004002;
    static final int E_INVALIDARG = 0x80070057;
    static final int E_OUTOFMEMORY = 0x8007000E;
    static final int OLE_E_ADVISENOTSUPPORTED = 0x80040003;
    static final int DV_E_FORMATETC = 0x80040064;
    static final int DV_E_TYMED = 0x80040069;

    // ---- ドロップ効果
    static final int DROPEFFECT_NONE = 0;
    static final int DROPEFFECT_COPY = 1;
    static final int DROPEFFECT_MOVE = 2;
    static final int DROPEFFECT_LINK = 4;

    // ---- 修飾キー（grfKeyState）
    static final int MK_LBUTTON = 0x0001;
    static final int MK_SHIFT = 0x0004;
    static final int MK_CONTROL = 0x0008;
    static final int MK_ALT = 0x0020;

    // ---- クリップボード形式・FORMATETC・STGMEDIUM
    static final int CF_UNICODETEXT = Win32.CF_UNICODETEXT;
    static final int CF_HDROP = 15;
    static final int DVASPECT_CONTENT = 1;
    static final int TYMED_HGLOBAL = 1;
    static final int DATADIR_GET = 1;
    static final int FORMATETC_SIZE = 32;
    static final int STGMEDIUM_SIZE = 24;
    static final int DROPFILES_HEADER_SIZE = 20;
    static final int MAX_CHARS = 16 << 20;

    // ---- よく使う COM IID（標準 IUnknown 派生）
    static final byte[] IID_IUNKNOWN = guid(0x00000000, 0x0000, 0x0000, 0xC000, 0x000000000046L);
    static final byte[] IID_IDROP_TARGET = guid(0x00000122, 0x0000, 0x0000, 0xC000, 0x000000000046L);
    static final byte[] IID_IDROP_SOURCE = guid(0x00000121, 0x0000, 0x0000, 0xC000, 0x000000000046L);
    static final byte[] IID_IDATA_OBJECT = guid(0x0000010E, 0x0000, 0x0000, 0xC000, 0x000000000046L);
    static final byte[] IID_IENUM_FORMATETC = guid(0x00000103, 0x0000, 0x0000, 0xC000, 0x000000000046L);

    private static final Linker LINKER = Linker.nativeLinker();
    private static final SymbolLookup OLE32 = SymbolLookup.libraryLookup("ole32", Arena.global());
    private static final SymbolLookup SHELL32 = SymbolLookup.libraryLookup("shell32", Arena.global());
    private static final SymbolLookup USER32 = SymbolLookup.libraryLookup("user32", Arena.global());

    static final MethodHandle OleInitialize = Win32.fn(OLE32, "OleInitialize", FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    static final MethodHandle OleUninitialize = LINKER.downcallHandle(
            OLE32.find("OleUninitialize").orElseThrow(() -> new UnsatisfiedLinkError("OleUninitialize")),
            FunctionDescriptor.ofVoid());
    static final MethodHandle RegisterDragDrop = Win32.fn(OLE32, "RegisterDragDrop", FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle RevokeDragDrop = Win32.fn(OLE32, "RevokeDragDrop", FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    static final MethodHandle DoDragDrop = Win32.fn(OLE32, "DoDragDrop",
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG));
    static final MethodHandle ReleaseStgMedium = LINKER.downcallHandle(
            OLE32.find("ReleaseStgMedium").orElseThrow(() -> new UnsatisfiedLinkError("ReleaseStgMedium")),
            FunctionDescriptor.ofVoid(JAVA_LONG));
    static final MethodHandle DragQueryFileW = Win32.fn(SHELL32, "DragQueryFileW",
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT));
    static final MethodHandle RegisterClipboardFormatW = Win32.fn(USER32, "RegisterClipboardFormatW",
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG));

    // 汎用 COM vtable 呼び出しハンドル（先頭引数が関数アドレス）
    static final MethodHandle CALL_I_P_P_P = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    static final MethodHandle CALL_I_P_P = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle CALL_I_P = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    static final MethodHandle CALL_DROP_ENTER = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    static final MethodHandle CALL_DROP_OVER = LINKER.downcallHandle(
            FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));

    // ---- 型付き COM upcall スタブ補助（文字列リフレクションを避ける。BX-361G）
    @FunctionalInterface interface FnP { int call(long self); }
    @FunctionalInterface interface FnPP { int call(long self, long a); }
    @FunctionalInterface interface FnPI { int call(long self, int a); }
    @FunctionalInterface interface FnPPP { int call(long self, long a, long b); }
    @FunctionalInterface interface FnPIP { int call(long self, int a, long b); }
    @FunctionalInterface interface FnPPPI { int call(long self, long a, long b, int c); }
    @FunctionalInterface interface FnPII { int call(long self, int a, int b); }
    @FunctionalInterface interface FnPILP { int call(long self, int a, long b, long c); }
    @FunctionalInterface interface FnPPILP { int call(long self, long a, int b, long c, long d); }

    private static MemorySegment upcall(Arena a, Class<?> iface, Object fn, MethodType mt, FunctionDescriptor fd) {
        try {
            MethodHandle mh = MethodHandles.lookup().findVirtual(iface, "call", mt).bindTo(fn);
            return LINKER.upcallStub(mh, fd, a);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static MemorySegment stubP(Arena a, FnP fn) {
        return upcall(a, FnP.class, fn, MethodType.methodType(int.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    }
    static MemorySegment stubPP(Arena a, FnPP fn) {
        return upcall(a, FnPP.class, fn, MethodType.methodType(int.class, long.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    }
    static MemorySegment stubPI(Arena a, FnPI fn) {
        return upcall(a, FnPI.class, fn, MethodType.methodType(int.class, long.class, int.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT));
    }
    static MemorySegment stubPPP(Arena a, FnPPP fn) {
        return upcall(a, FnPPP.class, fn, MethodType.methodType(int.class, long.class, long.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    }
    static MemorySegment stubPIP(Arena a, FnPIP fn) {
        return upcall(a, FnPIP.class, fn, MethodType.methodType(int.class, long.class, int.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    }
    static MemorySegment stubPPPI(Arena a, FnPPPI fn) {
        return upcall(a, FnPPPI.class, fn, MethodType.methodType(int.class, long.class, long.class, long.class, int.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT));
    }
    static MemorySegment stubPII(Arena a, FnPII fn) {
        return upcall(a, FnPII.class, fn, MethodType.methodType(int.class, long.class, int.class, int.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT));
    }
    static MemorySegment stubPILP(Arena a, FnPILP fn) {
        return upcall(a, FnPILP.class, fn, MethodType.methodType(int.class, long.class, int.class, long.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    }
    static MemorySegment stubPPILP(Arena a, FnPPILP fn) {
        return upcall(a, FnPPILP.class, fn, MethodType.methodType(int.class, long.class, long.class, int.class, long.class, long.class),
                FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    }

    static int registerClipboardFormat(String name) {
        try (Arena a = Arena.ofConfined()) {
            return (int) RegisterClipboardFormatW.invokeExact(Win32.wide(a, name).address());
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    static MemorySegment vtableFn(long comPtr, int slot) {
        MemorySegment vtblPtr = MemorySegment.ofAddress(comPtr).reinterpret(8);
        long vtbl = vtblPtr.get(JAVA_LONG, 0);
        return MemorySegment.ofAddress(MemorySegment.ofAddress(vtbl).reinterpret(8L * (slot + 1)).get(JAVA_LONG, 8L * slot));
    }

    static boolean guidEquals(long riidPtr, byte[] expected) {
        if (riidPtr == 0L) return false;
        MemorySegment seg = MemorySegment.ofAddress(riidPtr).reinterpret(16);
        for (int i = 0; i < 16; i++) {
            if (seg.get(JAVA_BYTE, i) != expected[i]) return false;
        }
        return true;
    }

    static void fillFormatEtc(MemorySegment fmt, int cfFormat) {
        fmt.fill((byte) 0);
        fmt.set(JAVA_SHORT, 0, (short) cfFormat);
        fmt.set(JAVA_INT, 16, DVASPECT_CONTENT);
        fmt.set(JAVA_INT, 20, -1);
        fmt.set(JAVA_INT, 24, TYMED_HGLOBAL);
    }

    static int effectToWin32(DropEffect effect) {
        if (effect == null) return DROPEFFECT_NONE;
        return switch (effect) {
            case COPY -> DROPEFFECT_COPY;
            case MOVE -> DROPEFFECT_MOVE;
            case LINK -> DROPEFFECT_LINK;
            case NONE -> DROPEFFECT_NONE;
        };
    }

    static int effectsToWin32(Set<DropEffect> effects) {
        int mask = DROPEFFECT_NONE;
        for (DropEffect e : effects) mask |= effectToWin32(e);
        return mask;
    }

    static DropEffect win32ToEffect(int mask) {
        if ((mask & DROPEFFECT_COPY) != 0) return DropEffect.COPY;
        if ((mask & DROPEFFECT_MOVE) != 0) return DropEffect.MOVE;
        if ((mask & DROPEFFECT_LINK) != 0) return DropEffect.LINK;
        return DropEffect.NONE;
    }

    static Set<DropEffect> win32ToEffects(int mask) {
        EnumSet<DropEffect> set = EnumSet.noneOf(DropEffect.class);
        if ((mask & DROPEFFECT_COPY) != 0) set.add(DropEffect.COPY);
        if ((mask & DROPEFFECT_MOVE) != 0) set.add(DropEffect.MOVE);
        if ((mask & DROPEFFECT_LINK) != 0) set.add(DropEffect.LINK);
        return set;
    }

    static int keyStateToMods(int grfKeyState) {
        int mods = 0;
        if ((grfKeyState & MK_SHIFT) != 0) mods |= KeyCodes.MOD_SHIFT;
        if ((grfKeyState & MK_CONTROL) != 0) mods |= KeyCodes.MOD_CONTROL;
        if ((grfKeyState & MK_ALT) != 0) mods |= KeyCodes.MOD_ALT;
        return mods;
    }

    /** {@code IDataObject} から {@link DragData} を作る（{@code includeContent=false} では文字列実体とファイル中身を読まない）。 */
    static DragData readDataObject(long pDataObj, int allowedMask, boolean includeContent, int urlFormatW, int urlFormatA) {
        DragData.Builder builder = DragData.builder().allowedEffects(win32ToEffects(allowedMask));
        if (pDataObj == 0L) return builder.build();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment fmt = a.allocate(FORMATETC_SIZE, 8);
            MemorySegment med = a.allocate(STGMEDIUM_SIZE, 8);

            // CF_HDROP: パス一覧のみ取得し、中身は DragFile.ofPath で drop 時まで遅延
            fillFormatEtc(fmt, CF_HDROP);
            if (getData(pDataObj, fmt, med)) {
                try {
                    long hDrop = med.get(JAVA_LONG, 8);
                    for (String path : readHDropPaths(a, hDrop)) {
                        builder.file(DragFile.ofPath(Path.of(path)));
                    }
                } finally {
                    ReleaseStgMedium.invokeExact(med.address());
                }
            }

            // UniformResourceLocatorW / A -> text/uri-list
            if (urlFormatW != 0 && hasFormat(pDataObj, fmt, urlFormatW)) {
                if (includeContent) {
                    fillFormatEtc(fmt, urlFormatW);
                    if (getData(pDataObj, fmt, med)) {
                        try {
                            String url = readWideHGlobal(med.get(JAVA_LONG, 8));
                            if (!url.isEmpty()) builder.string("text/uri-list", url);
                        } finally {
                            ReleaseStgMedium.invokeExact(med.address());
                        }
                    }
                } else {
                    builder.lazyString("text/uri-list", () -> "");
                }
            } else if (urlFormatA != 0 && hasFormat(pDataObj, fmt, urlFormatA)) {
                if (includeContent) {
                    fillFormatEtc(fmt, urlFormatA);
                    if (getData(pDataObj, fmt, med)) {
                        try {
                            String url = readAnsiHGlobal(med.get(JAVA_LONG, 8));
                            if (!url.isEmpty()) builder.string("text/uri-list", url);
                        } finally {
                            ReleaseStgMedium.invokeExact(med.address());
                        }
                    }
                } else {
                    builder.lazyString("text/uri-list", () -> "");
                }
            }

            // CF_UNICODETEXT -> text/plain
            if (hasFormat(pDataObj, fmt, CF_UNICODETEXT)) {
                if (includeContent) {
                    fillFormatEtc(fmt, CF_UNICODETEXT);
                    if (getData(pDataObj, fmt, med)) {
                        try {
                            builder.string("text/plain", readWideHGlobal(med.get(JAVA_LONG, 8)));
                        } finally {
                            ReleaseStgMedium.invokeExact(med.address());
                        }
                    }
                } else {
                    builder.lazyString("text/plain", () -> "");
                }
            }
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
        return builder.build();
    }

    private static boolean hasFormat(long pDataObj, MemorySegment fmt, int cfFormat) throws Throwable {
        fillFormatEtc(fmt, cfFormat);
        MemorySegment fn = vtableFn(pDataObj, 5); // IDataObject::QueryGetData
        return (int) CALL_I_P_P.invokeExact(fn, pDataObj, fmt.address()) == S_OK;
    }

    private static boolean getData(long pDataObj, MemorySegment fmt, MemorySegment med) throws Throwable {
        med.fill((byte) 0);
        MemorySegment fn = vtableFn(pDataObj, 3); // IDataObject::GetData
        return (int) CALL_I_P_P_P.invokeExact(fn, pDataObj, fmt.address(), med.address()) == S_OK
                && med.get(JAVA_INT, 0) == TYMED_HGLOBAL
                && med.get(JAVA_LONG, 8) != 0L;
    }

    private static List<String> readHDropPaths(Arena a, long hDrop) throws Throwable {
        int count = (int) DragQueryFileW.invokeExact(hDrop, -1, 0L, 0);
        if (count <= 0) return List.of();
        List<String> paths = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int len = (int) DragQueryFileW.invokeExact(hDrop, i, 0L, 0);
            if (len <= 0) continue;
            MemorySegment buf = a.allocate(2L * (len + 1), 2);
            int got = (int) DragQueryFileW.invokeExact(hDrop, i, buf.address(), len + 1);
            if (got > 0) {
                byte[] b = new byte[2 * got];
                MemorySegment.copy(buf, JAVA_BYTE, 0, b, 0, b.length);
                paths.add(new String(b, StandardCharsets.UTF_16LE));
            }
        }
        return paths;
    }

    static String readWideHGlobal(long hGlobal) throws Throwable {
        long p = (long) Win32.GlobalLock.invokeExact(hGlobal);
        if (p == 0L) return "";
        try {
            MemorySegment seg = MemorySegment.ofAddress(p).reinterpret(2L * MAX_CHARS);
            int n = 0;
            while (n < MAX_CHARS && seg.get(JAVA_CHAR_UNALIGNED, 2L * n) != 0) n++;
            byte[] b = new byte[2 * n];
            MemorySegment.copy(seg, JAVA_BYTE, 0, b, 0, b.length);
            return new String(b, StandardCharsets.UTF_16LE);
        } finally {
            int u = (int) Win32.GlobalUnlock.invokeExact(hGlobal);
        }
    }

    private static String readAnsiHGlobal(long hGlobal) throws Throwable {
        long p = (long) Win32.GlobalLock.invokeExact(hGlobal);
        if (p == 0L) return "";
        try {
            MemorySegment seg = MemorySegment.ofAddress(p).reinterpret(MAX_CHARS);
            int n = 0;
            while (n < MAX_CHARS && seg.get(JAVA_BYTE, n) != 0) n++;
            byte[] b = new byte[n];
            MemorySegment.copy(seg, JAVA_BYTE, 0, b, 0, b.length);
            return new String(b, StandardCharsets.UTF_8);
        } finally {
            int u = (int) Win32.GlobalUnlock.invokeExact(hGlobal);
        }
    }

    /** {@code text}（終わりの 0 つき）を写した渡せるメモリ（取れなければ 0）。受け取った側が放す。 */
    static long allocWideHGlobal(Win32Handles handles, String text) {
        return allocHGlobal(handles, ((text != null ? text : "") + "\0").getBytes(StandardCharsets.UTF_16LE));
    }

    static long allocHGlobal(Win32Handles handles, byte[] bytes) {
        long h = handles.globalAlloc(bytes.length);
        if (h == 0L) return 0L;
        OwnedResources made = new OwnedResources();
        made.own(() -> handles.globalFree(h));
        try {
            long p = handles.globalLock(h);
            if (p == 0L) {
                made.close();
                return 0L;
            }
            MemorySegment.copy(bytes, 0, MemorySegment.ofAddress(p).reinterpret(bytes.length), JAVA_BYTE, 0, bytes.length);
            handles.globalUnlock(h);
            return h;
        } catch (RuntimeException | Error e) { // 渡せる形にできなければ残さない
            made.closeAfter(e);
            throw e;
        }
    }

    static long allocHDrop(Win32Handles handles, List<Path> paths) {
        StringBuilder sb = new StringBuilder();
        for (Path p : paths) {
            sb.append(p.toAbsolutePath()).append('\0');
        }
        sb.append('\0');
        byte[] wide = sb.toString().getBytes(StandardCharsets.UTF_16LE);
        byte[] total = new byte[DROPFILES_HEADER_SIZE + wide.length];
        total[0] = DROPFILES_HEADER_SIZE; // pFiles (LE)
        total[16] = 1; // fWide = TRUE
        System.arraycopy(wide, 0, total, DROPFILES_HEADER_SIZE, wide.length);
        return allocHGlobal(handles, total);
    }

    private static byte[] guid(int d1, int d2, int d3, int d4Hi, long d4Lo) {
        byte[] b = new byte[16];
        b[0] = (byte) d1;
        b[1] = (byte) (d1 >>> 8);
        b[2] = (byte) (d1 >>> 16);
        b[3] = (byte) (d1 >>> 24);
        b[4] = (byte) d2;
        b[5] = (byte) (d2 >>> 8);
        b[6] = (byte) d3;
        b[7] = (byte) (d3 >>> 8);
        b[8] = (byte) (d4Hi >>> 8);
        b[9] = (byte) d4Hi;
        for (int i = 0; i < 6; i++) {
            b[10 + i] = (byte) (d4Lo >>> ((5 - i) * 8));
        }
        return b;
    }
}
