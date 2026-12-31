package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Win32 OLE の {@link Win32DropTarget}・{@link Win32DragSource} の vtable 直接呼び出し試験（BX-361G）。
 */
class Win32DragAndDropTest {
    private Win32WindowSystem system;

    @BeforeEach
    void windowsOnly() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
        system = new Win32WindowSystem();
    }

    @AfterEach
    void closeSystem() {
        if (system != null) system.close();
    }

    private static long packPointL(int x, int y) {
        return (x & 0xFFFFFFFFL) | ((long) y << 32);
    }

    private static MemorySegment allocGuid(Arena a, byte[] bytes) {
        MemorySegment seg = a.allocate(16, 4);
        MemorySegment.copy(bytes, 0, seg, JAVA_BYTE, 0, 16);
        return seg;
    }

    @Test
    void dropTargetVtableHandlesQueryInterfaceFilesTextAndUri(@TempDir Path dir) throws Throwable {
        Path tmp = dir.resolve("sample.txt");
        byte[] content = "win32 ole payload".getBytes(StandardCharsets.UTF_8);
        Files.write(tmp, content);

        List<String> log = new ArrayList<>();
        List<byte[]> droppedBytes = new ArrayList<>();
        WindowEvents events = new WindowEvents() {
            @Override
            public DropEffect dragEnter(double x, double y, int mods, DragData data) {
                log.add("enter:formats=" + String.join(",", data.formats())
                        + ":files=" + data.files().size()
                        + ":mods=" + mods
                        + ":text=" + data.readString("text/plain"));
                return DropEffect.COPY;
            }

            @Override
            public DropEffect dragOver(double x, double y, int mods, DragData data) {
                log.add("over:mods=" + mods);
                return DropEffect.MOVE;
            }

            @Override
            public void dragLeave() {
                log.add("leave");
            }

            @Override
            public DropEffect dragDrop(double x, double y, int mods, DragData data) {
                log.add("drop:text=" + data.readString("text/plain")
                        + ":uri=" + data.readString("text/uri-list")
                        + ":file=" + data.files().get(0).name());
                droppedBytes.add(read(data.files().get(0)));
                return DropEffect.COPY;
            }
        };

        try (Win32Window w = system.open(
                WindowSpec.of("ole-test", 200, 120).visible(false).render(WindowSpec.Render.SOFTWARE), events);
             Arena a = Arena.ofConfined()) {
            Win32DropTarget target = w.dropTarget();
            assertTrue(target.isRegistered(), "RegisterDragDrop が成功している");
            long pTarget = target.comPointer();

            // QueryInterface / AddRef / Release（RegisterDragDrop も AddRef するので差分で確かめる）
            MemorySegment ppv = a.allocate(JAVA_LONG);
            MemorySegment iidDrop = allocGuid(a, Win32Ole.IID_IDROP_TARGET);
            int beforeRef = (int) Win32Ole.CALL_I_P.invokeExact(Win32Ole.vtableFn(pTarget, 1), pTarget);
            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_I_P_P_P.invokeExact(
                    Win32Ole.vtableFn(pTarget, 0), pTarget, iidDrop.address(), ppv.address()));
            assertEquals(pTarget, ppv.get(JAVA_LONG, 0));
            int afterRelease = (int) Win32Ole.CALL_I_P.invokeExact(Win32Ole.vtableFn(pTarget, 2), pTarget);
            assertEquals(beforeRef, afterRelease);
            int afterBalance = (int) Win32Ole.CALL_I_P.invokeExact(Win32Ole.vtableFn(pTarget, 2), pTarget);
            assertEquals(beforeRef - 1, afterBalance);

            int urlFmtW = Win32Ole.registerClipboardFormat("UniformResourceLocatorW");
            DragData srcData = DragData.builder()
                    .allowedEffects(EnumSet.of(DropEffect.COPY, DropEffect.MOVE))
                    .string("text/plain", "hello win32")
                    .string("text/uri-list", "https://example.test/ole")
                    .file(DragFile.ofPath(tmp))
                    .build();
            long pDataObj = Win32DragSource.createDataObject(a, srcData, urlFmtW);

            MemorySegment pdwEffect = a.allocate(JAVA_INT);
            pdwEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_COPY | Win32Ole.DROPEFFECT_MOVE);
            long pt = packPointL(50, 40);

            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_DROP_ENTER.invokeExact(
                    Win32Ole.vtableFn(pTarget, 3), pTarget, pDataObj, Win32Ole.MK_CONTROL, pt, pdwEffect.address()));
            assertEquals(Win32Ole.DROPEFFECT_COPY, pdwEffect.get(JAVA_INT, 0));

            pdwEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_COPY | Win32Ole.DROPEFFECT_MOVE);
            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_DROP_OVER.invokeExact(
                    Win32Ole.vtableFn(pTarget, 4), pTarget, Win32Ole.MK_SHIFT, pt, pdwEffect.address()));
            assertEquals(Win32Ole.DROPEFFECT_MOVE, pdwEffect.get(JAVA_INT, 0));

            // 許可されない効果（LINK）を返したときは 0 にマスクされる
            pdwEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_LINK);
            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_DROP_OVER.invokeExact(
                    Win32Ole.vtableFn(pTarget, 4), pTarget, 0, pt, pdwEffect.address()));
            assertEquals(Win32Ole.DROPEFFECT_NONE, pdwEffect.get(JAVA_INT, 0));

            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_I_P.invokeExact(Win32Ole.vtableFn(pTarget, 5), pTarget));

            pdwEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_COPY | Win32Ole.DROPEFFECT_MOVE);
            assertEquals(Win32Ole.S_OK, (int) Win32Ole.CALL_DROP_ENTER.invokeExact(
                    Win32Ole.vtableFn(pTarget, 6), pTarget, pDataObj, 0, pt, pdwEffect.address()));
            assertEquals(Win32Ole.DROPEFFECT_COPY, pdwEffect.get(JAVA_INT, 0));

            assertEquals(5, log.size(), log.toString());
            assertTrue(log.get(0).contains(":text="), "DragEnter では文字列実体を読まない: " + log.get(0));
            assertTrue(log.get(0).contains("files=1"), log.get(0));
            assertTrue(log.get(0).contains("text/uri-list"), log.get(0));
            assertTrue(log.get(0).contains("text/plain"), log.get(0));
            assertEquals("leave", log.get(3));
            assertEquals("drop:text=hello win32:uri=https://example.test/ole:file=sample.txt", log.get(4));
            assertArrayEquals(content, droppedBytes.get(0));
        }
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    void liveOleDoDragDropRunsAndReturnsNoneWhenCancelled() throws Throwable {
        try (Win32Window w = system.open(
                WindowSpec.of("ole-live", 100, 100).visible(false).render(WindowSpec.Render.SOFTWARE),
                new WindowEvents() {});
             Arena a = Arena.ofConfined()) {
            assertTrue(w.dropTarget().isRegistered());
            int urlFmtW = Win32Ole.registerClipboardFormat("UniformResourceLocatorW");
            long pDataObj = Win32DragSource.createDataObject(a, DragData.ofText("live ole"), urlFmtW);

            // 即時に DRAGDROP_S_CANCEL を返す実 IDropSource を組み立て、実機の ole32!DoDragDrop を通す
            int[] refs = {1};
            int[] continueCalls = {0};
            MemorySegment vtbl = a.allocate(8L * 5, 8);
            vtbl.set(JAVA_LONG, 0, Win32Ole.stubPPP(a, (long s, long riid, long ppv) -> {
                MemorySegment out = MemorySegment.ofAddress(ppv).reinterpret(8);
                if (Win32Ole.guidEquals(riid, Win32Ole.IID_IUNKNOWN) || Win32Ole.guidEquals(riid, Win32Ole.IID_IDROP_SOURCE)) {
                    refs[0]++;
                    out.set(JAVA_LONG, 0, s);
                    return Win32Ole.S_OK;
                }
                out.set(JAVA_LONG, 0, 0L);
                return Win32Ole.E_NOINTERFACE;
            }).address());
            vtbl.set(JAVA_LONG, 8, Win32Ole.stubP(a, (long s) -> ++refs[0]).address());
            vtbl.set(JAVA_LONG, 16, Win32Ole.stubP(a, (long s) -> refs[0] > 0 ? --refs[0] : 0).address());
            vtbl.set(JAVA_LONG, 24, Win32Ole.stubPII(a, (long s, int esc, int ks) -> {
                continueCalls[0]++;
                return Win32Ole.DRAGDROP_S_CANCEL;
            }).address());
            vtbl.set(JAVA_LONG, 32, Win32Ole.stubPI(a, (long s, int eff) -> Win32Ole.DRAGDROP_S_USEDEFAULTCURSORS).address());
            MemorySegment dropSrc = a.allocate(8, 8);
            dropSrc.set(JAVA_LONG, 0, vtbl.address());

            // ole32!DoDragDrop のモーダルループが待機しないよう WM_KEYDOWN(VK_ESCAPE) と WM_LBUTTONUP を積む
            w.post(Win32.WM_KEYDOWN, Win32.VK_ESCAPE, 0);
            w.post(Win32.WM_LBUTTONUP, 0, 0);

            MemorySegment outEffect = a.allocate(JAVA_INT);
            outEffect.set(JAVA_INT, 0, Win32Ole.DROPEFFECT_NONE);
            int hr = (int) Win32Ole.DoDragDrop.invokeExact(
                    pDataObj, dropSrc.address(), Win32Ole.DROPEFFECT_COPY, outEffect.address());
            assertEquals(Win32Ole.DRAGDROP_S_CANCEL, hr, "実機 ole32!DoDragDrop が IDropSource から cancel を受け取る");
            assertTrue(continueCalls[0] >= 1);
            assertEquals(Win32Ole.DROPEFFECT_NONE, outEffect.get(JAVA_INT, 0));
        }
    }

    private static byte[] read(io.github.bulixengine.platform.window.DragFile file) {
        try {
            return file.readBytes();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
