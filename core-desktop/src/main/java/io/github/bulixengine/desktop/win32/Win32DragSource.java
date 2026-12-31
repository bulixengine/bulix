package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Win32 OLE の {@code IDataObject}・{@code IEnumFORMATETC}・{@code IDropSource} と {@code DoDragDrop} 実装（FFM。BX-361G）。
 */
final class Win32DragSource {
    private Win32DragSource() {}

    /** {@link DragData} から {@code DoDragDrop} を同期実行し、結果の効果を返す。 */
    static DropEffect doDragDrop(DragData data) {
        int urlFormatW = Win32Ole.registerClipboardFormat("UniformResourceLocatorW");
        int okEffects = Win32Ole.effectsToWin32(data.allowedEffects());
        if (okEffects == Win32Ole.DROPEFFECT_NONE) return DropEffect.NONE;
        try (Arena arena = Arena.ofConfined()) {
            long dataObj = createDataObject(arena, data, urlFormatW);
            DropSource dropSrc = new DropSource(arena);
            MemorySegment outEffect = arena.allocate(JAVA_INT);
            outEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_NONE);
            int hr = (int) Win32Ole.DoDragDrop.invokeExact(
                    dataObj, dropSrc.comPointer(), okEffects, outEffect.address());
            if (hr == Win32Ole.DRAGDROP_S_DROP) {
                return Win32Ole.win32ToEffect(outEffect.get(JAVA_INT, 0) & okEffects);
            }
            return DropEffect.NONE;
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        }
    }

    /** テスト・本番共通の {@code IDataObject} 構築口。 */
    static long createDataObject(Arena arena, DragData data, int urlFormatW) {
        return new DataObject(arena, data, urlFormatW).comPointer();
    }

    /** {@code IDataObject}（12 スロット）。 */
    static final class DataObject {
        private final Arena arena;
        private final DragData data;
        private final int urlFormatW;
        private final int[] formats;
        private final List<Path> filePaths;
        private final MemorySegment comObject;
        private int comRefs = 1;

        DataObject(Arena arena, DragData data, int urlFormatW) {
            this.arena = arena;
            this.data = data;
            this.urlFormatW = urlFormatW;
            List<Integer> list = new ArrayList<>();
            if (data.hasFormat("text/plain")) list.add(Win32Ole.CF_UNICODETEXT);
            if (urlFormatW != 0 && data.hasFormat("text/uri-list")) list.add(urlFormatW);
            List<Path> paths = new ArrayList<>();
            for (DragFile f : data.files()) {
                if (f.path() != null) paths.add(f.path());
            }
            this.filePaths = paths;
            if (!paths.isEmpty()) list.add(Win32Ole.CF_HDROP);
            this.formats = list.stream().mapToInt(Integer::intValue).toArray();
            this.comObject = build();
        }

        long comPointer() { return comObject.address(); }

        private MemorySegment build() {
            MemorySegment vtbl = arena.allocate(8L * 12, 8);
            vtbl.set(JAVA_LONG, 0, Win32Ole.stubPPP(arena, this::queryInterface).address());
            vtbl.set(JAVA_LONG, 8, Win32Ole.stubP(arena, this::addRef).address());
            vtbl.set(JAVA_LONG, 16, Win32Ole.stubP(arena, this::release).address());
            vtbl.set(JAVA_LONG, 24, Win32Ole.stubPPP(arena, this::getData).address());
            vtbl.set(JAVA_LONG, 32, Win32Ole.stubPPP(arena, (long s, long a, long b) -> Win32Ole.E_NOTIMPL).address());
            vtbl.set(JAVA_LONG, 40, Win32Ole.stubPP(arena, this::queryGetData).address());
            vtbl.set(JAVA_LONG, 48, Win32Ole.stubPPP(arena, this::getCanonicalFormatEtc).address());
            vtbl.set(JAVA_LONG, 56, Win32Ole.stubPPPI(arena, (long s, long a, long b, int c) -> Win32Ole.E_NOTIMPL).address());
            vtbl.set(JAVA_LONG, 64, Win32Ole.stubPIP(arena, this::enumFormatEtc).address());
            vtbl.set(JAVA_LONG, 72, Win32Ole.stubPPILP(arena, (long s, long a, int b, long c, long d) -> Win32Ole.OLE_E_ADVISENOTSUPPORTED).address());
            vtbl.set(JAVA_LONG, 80, Win32Ole.stubPI(arena, (long s, int a) -> Win32Ole.OLE_E_ADVISENOTSUPPORTED).address());
            vtbl.set(JAVA_LONG, 88, Win32Ole.stubPP(arena, (long s, long a) -> Win32Ole.OLE_E_ADVISENOTSUPPORTED).address());
            MemorySegment obj = arena.allocate(8, 8);
            obj.set(JAVA_LONG, 0, vtbl.address());
            return obj;
        }

        private int queryInterface(long self, long riid, long ppv) {
            if (ppv == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment out = MemorySegment.ofAddress(ppv).reinterpret(8);
            if (Win32Ole.guidEquals(riid, Win32Ole.IID_IUNKNOWN) || Win32Ole.guidEquals(riid, Win32Ole.IID_IDATA_OBJECT)) {
                comRefs++;
                out.set(JAVA_LONG, 0, self);
                return Win32Ole.S_OK;
            }
            out.set(JAVA_LONG, 0, 0L);
            return Win32Ole.E_NOINTERFACE;
        }

        private int addRef(long self) { return ++comRefs; }
        private int release(long self) { return comRefs > 0 ? --comRefs : 0; }

        private int getCanonicalFormatEtc(long self, long inPtr, long outPtr) {
            if (outPtr == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment.ofAddress(outPtr).reinterpret(Win32Ole.FORMATETC_SIZE).fill((byte) 0);
            return 0x00040130; // DATA_S_SAMEFORMATETC
        }

        private boolean supports(int cf) {
            for (int f : formats) if (f == cf) return true;
            return false;
        }

        private int queryGetData(long self, long fmtPtr) {
            if (fmtPtr == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment fmt = MemorySegment.ofAddress(fmtPtr).reinterpret(Win32Ole.FORMATETC_SIZE);
            int cf = Short.toUnsignedInt(fmt.get(JAVA_SHORT, 0));
            int tymed = fmt.get(JAVA_INT, 24);
            if (!supports(cf)) return Win32Ole.DV_E_FORMATETC;
            if ((tymed & Win32Ole.TYMED_HGLOBAL) == 0) return Win32Ole.DV_E_TYMED;
            return Win32Ole.S_OK;
        }

        private int getData(long self, long fmtPtr, long medPtr) {
            int q = queryGetData(self, fmtPtr);
            if (q != Win32Ole.S_OK) return q;
            if (medPtr == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment fmt = MemorySegment.ofAddress(fmtPtr).reinterpret(Win32Ole.FORMATETC_SIZE);
            int cf = Short.toUnsignedInt(fmt.get(JAVA_SHORT, 0));
            try {
                long hGlobal = 0L;
                if (cf == Win32Ole.CF_UNICODETEXT) {
                    hGlobal = Win32Ole.allocWideHGlobal(Win32Handles.SHARED, data.readString("text/plain"));
                } else if (urlFormatW != 0 && cf == urlFormatW) {
                    hGlobal = Win32Ole.allocWideHGlobal(Win32Handles.SHARED, firstUri(data.readString("text/uri-list")));
                } else if (cf == Win32Ole.CF_HDROP) {
                    hGlobal = Win32Ole.allocHDrop(Win32Handles.SHARED, filePaths);
                }
                if (hGlobal == 0L) return Win32Ole.E_OUTOFMEMORY;
                MemorySegment med = MemorySegment.ofAddress(medPtr).reinterpret(Win32Ole.STGMEDIUM_SIZE);
                med.fill((byte) 0);
                med.set(JAVA_INT, 0, Win32Ole.TYMED_HGLOBAL);
                med.set(JAVA_LONG, 8, hGlobal);
                return Win32Ole.S_OK;
            } catch (Throwable t) {
                return Win32Ole.E_OUTOFMEMORY;
            }
        }

        private int enumFormatEtc(long self, int direction, long ppEnum) {
            if (ppEnum == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment out = MemorySegment.ofAddress(ppEnum).reinterpret(8);
            if (direction != Win32Ole.DATADIR_GET) {
                out.set(JAVA_LONG, 0, 0L);
                return Win32Ole.E_NOTIMPL;
            }
            EnumFormatEtc e = new EnumFormatEtc(arena, formats, 0);
            out.set(JAVA_LONG, 0, e.comPointer());
            return Win32Ole.S_OK;
        }

        private static String firstUri(String uriList) {
            if (uriList == null) return "";
            for (String line : uriList.replace("\r\n", "\n").split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) return trimmed;
            }
            return "";
        }
    }

    /** {@code IEnumFORMATETC}（7 スロット）。 */
    static final class EnumFormatEtc {
        private final Arena arena;
        private final int[] formats;
        private int index;
        private int comRefs = 1;
        private final MemorySegment comObject;

        EnumFormatEtc(Arena arena, int[] formats, int index) {
            this.arena = arena;
            this.formats = formats;
            this.index = index;
            this.comObject = build();
        }

        long comPointer() { return comObject.address(); }

        private MemorySegment build() {
            MemorySegment vtbl = arena.allocate(8L * 7, 8);
            vtbl.set(JAVA_LONG, 0, Win32Ole.stubPPP(arena, this::queryInterface).address());
            vtbl.set(JAVA_LONG, 8, Win32Ole.stubP(arena, this::addRef).address());
            vtbl.set(JAVA_LONG, 16, Win32Ole.stubP(arena, this::release).address());
            vtbl.set(JAVA_LONG, 24, Win32Ole.stubPILP(arena, this::next).address());
            vtbl.set(JAVA_LONG, 32, Win32Ole.stubPI(arena, this::skip).address());
            vtbl.set(JAVA_LONG, 40, Win32Ole.stubP(arena, this::reset).address());
            vtbl.set(JAVA_LONG, 48, Win32Ole.stubPP(arena, this::cloneEnum).address());
            MemorySegment obj = arena.allocate(8, 8);
            obj.set(JAVA_LONG, 0, vtbl.address());
            return obj;
        }

        private int queryInterface(long self, long riid, long ppv) {
            if (ppv == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment out = MemorySegment.ofAddress(ppv).reinterpret(8);
            if (Win32Ole.guidEquals(riid, Win32Ole.IID_IUNKNOWN) || Win32Ole.guidEquals(riid, Win32Ole.IID_IENUM_FORMATETC)) {
                comRefs++;
                out.set(JAVA_LONG, 0, self);
                return Win32Ole.S_OK;
            }
            out.set(JAVA_LONG, 0, 0L);
            return Win32Ole.E_NOINTERFACE;
        }

        private int addRef(long self) { return ++comRefs; }
        private int release(long self) { return comRefs > 0 ? --comRefs : 0; }

        private int next(long self, int celt, long rgelt, long pceltFetched) {
            if (rgelt == 0L) return Win32Ole.E_INVALIDARG;
            int copied = 0;
            while (copied < celt && index < formats.length) {
                MemorySegment slot = MemorySegment.ofAddress(rgelt + (long) copied * Win32Ole.FORMATETC_SIZE)
                        .reinterpret(Win32Ole.FORMATETC_SIZE);
                Win32Ole.fillFormatEtc(slot, formats[index++]);
                copied++;
            }
            if (pceltFetched != 0L) MemorySegment.ofAddress(pceltFetched).reinterpret(4).set(JAVA_INT, 0, copied);
            return copied == celt ? Win32Ole.S_OK : Win32Ole.S_FALSE;
        }

        private int skip(long self, int celt) {
            index = Math.min(formats.length, index + Math.max(0, celt));
            return index < formats.length ? Win32Ole.S_OK : Win32Ole.S_FALSE;
        }

        private int reset(long self) {
            index = 0;
            return Win32Ole.S_OK;
        }

        private int cloneEnum(long self, long ppEnum) {
            if (ppEnum == 0L) return Win32Ole.E_INVALIDARG;
            EnumFormatEtc copy = new EnumFormatEtc(arena, formats, index);
            MemorySegment.ofAddress(ppEnum).reinterpret(8).set(JAVA_LONG, 0, copy.comPointer());
            return Win32Ole.S_OK;
        }
    }

    /** {@code IDropSource}（5 スロット）。 */
    static final class DropSource {
        private final Arena arena;
        private final MemorySegment comObject;
        private int comRefs = 1;

        DropSource(Arena arena) {
            this.arena = arena;
            this.comObject = build();
        }

        long comPointer() { return comObject.address(); }

        private MemorySegment build() {
            MemorySegment vtbl = arena.allocate(8L * 5, 8);
            vtbl.set(JAVA_LONG, 0, Win32Ole.stubPPP(arena, this::queryInterface).address());
            vtbl.set(JAVA_LONG, 8, Win32Ole.stubP(arena, this::addRef).address());
            vtbl.set(JAVA_LONG, 16, Win32Ole.stubP(arena, this::release).address());
            vtbl.set(JAVA_LONG, 24, Win32Ole.stubPII(arena, this::queryContinueDrag).address());
            vtbl.set(JAVA_LONG, 32, Win32Ole.stubPI(arena, this::giveFeedback).address());
            MemorySegment obj = arena.allocate(8, 8);
            obj.set(JAVA_LONG, 0, vtbl.address());
            return obj;
        }

        private int queryInterface(long self, long riid, long ppv) {
            if (ppv == 0L) return Win32Ole.E_INVALIDARG;
            MemorySegment out = MemorySegment.ofAddress(ppv).reinterpret(8);
            if (Win32Ole.guidEquals(riid, Win32Ole.IID_IUNKNOWN) || Win32Ole.guidEquals(riid, Win32Ole.IID_IDROP_SOURCE)) {
                comRefs++;
                out.set(JAVA_LONG, 0, self);
                return Win32Ole.S_OK;
            }
            out.set(JAVA_LONG, 0, 0L);
            return Win32Ole.E_NOINTERFACE;
        }

        private int addRef(long self) { return ++comRefs; }
        private int release(long self) { return comRefs > 0 ? --comRefs : 0; }

        private int queryContinueDrag(long self, int fEscapePressed, int grfKeyState) {
            if (fEscapePressed != 0) return Win32Ole.DRAGDROP_S_CANCEL;
            if ((grfKeyState & Win32Ole.MK_LBUTTON) == 0) return Win32Ole.DRAGDROP_S_DROP;
            return Win32Ole.S_OK;
        }

        private int giveFeedback(long self, int dwEffect) {
            return Win32Ole.DRAGDROP_S_USEDEFAULTCURSORS;
        }
    }
}
